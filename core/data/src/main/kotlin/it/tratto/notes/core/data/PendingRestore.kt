package it.tratto.notes.core.data

import android.content.Context
import android.util.Log
import it.tratto.notes.core.database.TrattoDatabase
import java.io.File
import java.io.IOException

/**
 * The second half of a restore: at start-up, before the database or the settings are opened, a staged backup
 * replaces the live files. If anything fails, the copy of the previous notebooks taken when the backup was staged
 * is put back, so the user is never left without data. Call it first thing in Application.onCreate.
 */
object PendingRestore {
    internal const val DB_ENTRY = "tratto.db"
    internal const val PREFS_DIR = "prefs/"
    internal const val READY = "ready"

    /** Settings, pen setup and personal words (the local AI's state is per device and is not included). */
    internal val PREFERENCE_FILES = listOf("settings", "pen", "personal_dictionary")

    internal fun stagingDir(context: Context) = File(context.noBackupFilesDir, "restore-staged")

    /** The notebooks as they were before the last restore (kept until the next one). */
    internal fun asideFile(context: Context) = File(context.noBackupFilesDir, "before-restore.db")

    fun applyIfStaged(context: Context) {
        val staging = stagingDir(context)
        if (!File(staging, READY).exists()) {
            if (staging.exists()) staging.deleteRecursively() // an interrupted staging: ignore it
            return
        }
        try {
            replaceDatabase(context, File(staging, DB_ENTRY))
            // Nothing is "agreed" with the cloud any more: the next sync merges both sides as new, so an older
            // backup never deletes notebooks that are newer in the cloud.
            File(context.noBackupFilesDir, "sync-base").deleteRecursively()
            PREFERENCE_FILES.forEach { name ->
                val restored = File(staging, "$PREFS_DIR$name.xml")
                val live = File(context.dataDir, "shared_prefs/$name.xml")
                if (restored.exists()) restored.copyTo(live, overwrite = true) else live.delete()
            }
            Log.i(TAG, "backup restored")
        } catch (e: IOException) {
            Log.e(TAG, "restore failed, previous notebooks put back", e)
            asideFile(context).takeIf { it.exists() }?.let { replaceDatabase(context, it) }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun replaceDatabase(context: Context, with: File) {
        context.deleteDatabase(TrattoDatabase.NAME) // the file with its -wal, -shm and journal
        val live = context.getDatabasePath(TrattoDatabase.NAME)
        live.parentFile?.mkdirs()
        with.copyTo(live, overwrite = true)
    }

    private const val TAG = "TrattoBackup"
}
