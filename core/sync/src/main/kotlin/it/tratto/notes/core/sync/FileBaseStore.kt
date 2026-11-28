package it.tratto.notes.core.sync

import java.io.File
import org.json.JSONObject

/**
 * The last agreed version of each notebook's folder, one JSON file per notebook in the app's private storage
 * (never in backups or in the cloud). Cleared when the destination changes.
 */
internal class FileBaseStore(private val dir: File) : BaseStore {

    override fun ids(): Set<String> = dir.listFiles { f -> f.name.endsWith(EXT) }?.mapTo(HashSet()) { it.name.removeSuffix(EXT) }.orEmpty()

    override fun load(id: String): BaseNotebook? {
        val file = fileOf(id).takeIf { it.exists() } ?: return null
        return runCatching {
            val json = JSONObject(file.readText())
            BaseNotebook(json.getString("folder"), json.getJSONObject("files").toMap(), json.getJSONObject("versions").toMap())
        }.getOrNull()
    }

    override fun save(id: String, base: BaseNotebook) {
        dir.mkdirs()
        val json = JSONObject().put("folder", base.folder).put("files", JSONObject(base.files)).put("versions", JSONObject(base.versions))
        val tmp = File(dir, "$id$EXT.tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(fileOf(id)) // whole or not at all
    }

    override fun delete(id: String) {
        fileOf(id).delete()
    }

    fun clear() {
        dir.deleteRecursively()
    }

    private fun fileOf(id: String) = File(dir, "${id.filter { it.isLetterOrDigit() || it == '-' }}$EXT")

    private fun JSONObject.toMap(): Map<String, String> = keys().asSequence().associateWith { getString(it) }

    private companion object {
        const val EXT = ".json"
    }
}
