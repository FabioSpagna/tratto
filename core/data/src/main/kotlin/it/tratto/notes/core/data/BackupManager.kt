package it.tratto.notes.core.data

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import it.tratto.notes.core.database.TrattoDatabase
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Why a backup could not be written or a file could not be restored (shown localized). */
enum class BackupError { NOT_A_BACKUP, DAMAGED, TOO_NEW, IO }

/**
 * Local backup to a file the user picks (any folder, USB, a cloud app's folder via the system picker): all
 * notebooks, settings and personal words. Nothing leaves the tablet unless the user puts the file somewhere.
 */
interface BackupManager {
    /** Writes a backup to [target]; null when done. */
    suspend fun backup(target: Uri, appVersion: String): BackupError?

    /**
     * Checks [source] (format, version, checksums, database integrity) and, when it is sound, replaces everything
     * with it and restarts the app (never returns then). The current data is kept aside first.
     */
    suspend fun restore(source: Uri): BackupError
}

@Singleton
internal class FileBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: TrattoDatabase,
    private val content: NotebookContentRepository,
) : BackupManager {

    override suspend fun backup(target: Uri, appVersion: String): BackupError? = withContext(Dispatchers.IO) {
        val snapshot = File(context.cacheDir, SNAPSHOT).apply { delete() }
        try {
            content.flush()
            snapshotDatabase(snapshot)
            val files = mapOf(DB_ENTRY to snapshot) + preferenceFiles().mapKeys { PREFS_DIR + it.key }
            val manifest = BackupManifest(BackupManifest.FORMAT, schemaVersion(), appVersion, System.currentTimeMillis(), files.mapValues { sha256(it.value) })
            val out = context.contentResolver.openOutputStream(target, "wt") ?: return@withContext BackupError.IO
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.encode().toByteArray())
                files.forEach { (name, file) ->
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                }
            }
            Log.i(TAG, "backup written: ${files.keys}")
            null
        } catch (e: IOException) {
            Log.w(TAG, "backup failed", e)
            BackupError.IO
        } catch (e: SecurityException) {
            Log.w(TAG, "backup failed", e)
            BackupError.IO
        } finally {
            snapshot.delete()
        }
    }

    override suspend fun restore(source: Uri): BackupError = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, RESTORE_DIR).apply { deleteRecursively(); mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(source) ?: return@withContext BackupError.IO
            ZipInputStream(input.buffered()).use { zip -> unzipKnownEntries(zip, dir) }
            val manifest = File(dir, MANIFEST).takeIf { it.exists() }?.readText()?.let(BackupManifest::decode)
                ?: return@withContext BackupError.NOT_A_BACKUP
            if (manifest.format != BackupManifest.FORMAT || DB_ENTRY !in manifest.checksums) return@withContext BackupError.NOT_A_BACKUP
            if (manifest.schema > schemaVersion()) return@withContext BackupError.TOO_NEW
            val sound = manifest.checksums.all { (name, sha) -> File(dir, name).let { it.exists() && sha256(it) == sha } }
            if (!sound || !databaseIsSound(File(dir, DB_ENTRY), manifest.schema)) return@withContext BackupError.DAMAGED
            content.flush()
            stage(dir, manifest)
            restartApp()
            BackupError.IO // not reached: the process ends
        } catch (e: IOException) {
            Log.w(TAG, "restore failed", e)
            BackupError.IO
        } catch (e: SecurityException) {
            Log.w(TAG, "restore failed", e)
            BackupError.IO
        } finally {
            dir.deleteRecursively()
        }
    }

    /** A consistent copy of the live database without closing it. */
    private fun snapshotDatabase(target: File) {
        database.openHelper.writableDatabase.execSQL("VACUUM INTO '${target.path.replace("'", "''")}'")
    }

    private fun schemaVersion(): Int = database.openHelper.readableDatabase.version

    /**
     * Only the entries Tratto writes, flat, by their known names, each once: nothing can land outside [dir], and
     * no more than half the free space is used.
     */
    private fun unzipKnownEntries(zip: ZipInputStream, dir: File) {
        val allowed = setOf(MANIFEST, DB_ENTRY) + PREFERENCE_FILES.map { "$PREFS_DIR$it.xml" }
        val limit = minOf(MAX_RESTORE_BYTES, dir.usableSpace / 2)
        val seen = HashSet<String>()
        var total = 0L
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory || entry.name !in allowed || !seen.add(entry.name)) continue
            val file = File(dir, entry.name).apply { parentFile?.mkdirs() }
            file.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > limit) throw IOException("backup too large")
                    out.write(buffer, 0, n)
                }
            }
        }
    }

    private fun databaseIsSound(file: File, schema: Int): Boolean = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val integrity = db.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
            integrity && db.version == schema
        }
    }.getOrDefault(false)

    /**
     * The verified backup (only entries the manifest vouches for) is put next to the live data, and a copy of the
     * current notebooks aside; the swap itself happens at the next start, before anything opens the database
     * ([PendingRestore]). Nothing live is touched while the app runs.
     */
    private fun stage(dir: File, manifest: BackupManifest) {
        val staging = PendingRestore.stagingDir(context).apply { deleteRecursively(); mkdirs() }
        snapshotDatabase(PendingRestore.asideFile(context).apply { delete() })
        File(dir, DB_ENTRY).copyTo(File(staging, DB_ENTRY), overwrite = true)
        PREFERENCE_FILES.map { "$PREFS_DIR$it.xml" }.filter { it in manifest.checksums }.forEach { entry ->
            File(dir, entry).copyTo(File(staging, entry), overwrite = true)
        }
        File(staging, PendingRestore.READY).writeText(manifest.appVersion) // written last: the staging is complete
        Log.i(TAG, "backup staged, restarting")
    }

    /** Starts the app again from its first screen in a new process, so nothing keeps the old data in memory. */
    private fun restartApp() {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    private fun preferenceFiles(): Map<String, File> =
        PREFERENCE_FILES.associate { "$it.xml" to File(prefsDir(), "$it.xml") }.filterValues { it.exists() }

    private fun prefsDir() = File(context.dataDir, "shared_prefs")

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "TrattoBackup"
        const val MANIFEST = "manifest.txt"
        const val DB_ENTRY = PendingRestore.DB_ENTRY
        const val PREFS_DIR = PendingRestore.PREFS_DIR
        const val SNAPSHOT = "backup-snapshot.db"
        const val RESTORE_DIR = "restore"
        const val BUFFER = 64 * 1024
        const val MAX_RESTORE_BYTES = 4L * 1024 * 1024 * 1024

        val PREFERENCE_FILES = PendingRestore.PREFERENCE_FILES
    }
}
