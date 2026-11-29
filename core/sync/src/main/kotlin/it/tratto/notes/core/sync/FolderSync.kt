package it.tratto.notes.core.sync

import it.tratto.notes.core.format.Library
import it.tratto.notes.core.format.NotebookJson
import it.tratto.notes.core.format.NotebookState
import it.tratto.notes.core.format.PageState
import it.tratto.notes.core.format.NotebookMerge
import it.tratto.notes.core.format.NotebookMeta
import it.tratto.notes.core.format.PageEntry
import it.tratto.notes.core.format.PageMarkdown
import it.tratto.notes.core.format.PageSvg
import it.tratto.notes.core.model.PageId
import java.util.UUID

/** What a notebook's folder held the last time both sides agreed: its files, folder name and remote versions. */
data class BaseNotebook(val folder: String, val files: Map<String, String>, val versions: Map<String, String>)

interface BaseStore {
    fun ids(): Set<String>
    fun load(id: String): BaseNotebook?
    fun save(id: String, base: BaseNotebook)
    fun delete(id: String)
}

/** What a sync did, for the status line. */
data class FolderSyncReport(val uploaded: Int, val downloaded: Int, val merged: Int)

/**
 * Sync with a cloud folder holding the notebooks in the open format (docs/SYNC.md): one folder per notebook,
 * notebook.json and an SVG + Markdown pair per page. Each notebook is compared three ways (last agreed version,
 * this device, the cloud) and only what changed is written on either side. Files edited or added by hand in the
 * cloud are read like any other.
 */
class FolderSync(private val library: Library, private val transport: SyncTransport, private val base: BaseStore) {
    private var uploaded = 0
    private var downloaded = 0
    private var merged = 0

    suspend fun sync(): FolderSyncReport {
        val local = library.notebooks().associateBy { it.id }
        val remote = readRemote()
        val taken = HashMap<String, String>() // folder name → notebook id
        remote.values.forEach { taken[it.folder] = it.state.id }
        for (id in (local.keys + remote.keys + base.ids()).sorted()) {
            syncNotebook(id, local[id], remote[id], base.load(id), taken)
        }
        return FolderSyncReport(uploaded, downloaded, merged)
    }

    private suspend fun syncNotebook(id: String, l: NotebookState?, r: RemoteNotebook?, b: BaseNotebook?, taken: MutableMap<String, String>) {
        val localFiles = l?.let(::encode)
        when {
            l == null && r == null -> base.delete(id)
            l == null -> if (b != null && r!!.files == b.files) {
                transport.delete(r.folder) // deleted here, unchanged there: delete there too
                base.delete(id)
            } else {
                download(r!!)
            }
            r == null -> if (b != null && localFiles == b.files) {
                library.delete(id) // deleted in the cloud, unchanged here
                base.delete(id)
            } else {
                upload(l, localFiles!!, previous = null, taken)
            }
            localFiles == r.files -> base.save(id, BaseNotebook(r.folder, r.files, r.versions))
            b != null && localFiles == b.files -> download(r)
            b != null && r.files == b.files -> upload(l, localFiles!!, previous = r, taken)
            else -> mergeBoth(l, r, b, taken)
        }
    }

    private suspend fun download(r: RemoteNotebook) {
        library.save(r.state)
        // A notebook made by hand gets its files in the full format once (ids, positions), so devices agree on it.
        val rewritten = r.files.filter { (name, text) -> r.raw[name] != text }
        rewritten.forEach { (name, text) -> transport.write("${r.folder}/$name", text.toByteArray()) }
        val versions = if (rewritten.isEmpty()) r.versions else transport.list(r.folder).associate { it.name to versionOf(it) }
        base.save(r.state.id, BaseNotebook(r.folder, r.files, versions))
        downloaded++
    }

    /** Writes the files that differ from [previous] (all when it is null), in the notebook's folder. */
    private fun upload(l: NotebookState, files: Map<String, String>, previous: RemoteNotebook?, taken: MutableMap<String, String>) {
        val folder = folderFor(l, previous?.folder, taken)
        val moved = previous != null && previous.folder != folder
        files.forEach { (name, text) -> if (moved || previous?.files?.get(name) != text) transport.write("$folder/$name", text.toByteArray()) }
        previous?.files?.keys?.filter { it !in files }?.forEach { transport.delete("${previous.folder}/$it") }
        if (moved) transport.delete(previous!!.folder)
        val versions = transport.list(folder).associate { it.name to versionOf(it) }
        base.save(l.id, BaseNotebook(folder, files, versions))
        uploaded++
    }

    private suspend fun mergeBoth(l: NotebookState, r: RemoteNotebook, b: BaseNotebook?, taken: MutableMap<String, String>) {
        val baseState = b?.let { decode(it.files, it.folder, l.id) }
        val meta = NotebookMerge.meta(baseState?.meta, l.meta, r.state.meta)
        val pages = meta.pages.associate { entry ->
            val bp = baseState?.pages?.get(entry.file)
            val lp = l.pages[entry.file]
            val rp = r.state.pages[entry.file]
            entry.file to PageState(
                NotebookMerge.strokes(bp?.strokes.orEmpty(), lp?.strokes ?: rp?.strokes.orEmpty(), rp?.strokes ?: lp?.strokes.orEmpty()),
                NotebookMerge.boxes(bp?.boxes.orEmpty(), lp?.boxes ?: rp?.boxes.orEmpty(), rp?.boxes ?: lp?.boxes.orEmpty()),
            )
        }
        val state = NotebookState(meta, pages)
        library.save(state)
        upload(state, encode(state), previous = r, taken)
        merged++
        uploaded--
    }

    /** The notebook's folder: its title made safe for every storage, made unique among the other notebooks. */
    private fun folderFor(state: NotebookState, current: String?, taken: MutableMap<String, String>): String {
        val wanted = safeName(state.meta.title)
        if (current != null && (current == wanted || current.startsWith("$wanted ("))) return current
        var name = wanted
        var n = 2
        while (taken[name].let { it != null && it != state.id }) name = "$wanted (${n++})"
        current?.let { taken.remove(it) }
        taken[name] = state.id
        return name
    }

    /** A notebook folder in the cloud: its files as found ([raw]) and as Tratto writes them ([files]). */
    private class RemoteNotebook(
        val folder: String,
        val raw: Map<String, String>,
        val files: Map<String, String>,
        val versions: Map<String, String>,
        val state: NotebookState,
    )

    /** Every notebook folder in the cloud (hidden ".…" folders are Tratto's own state, not notebooks). */
    private fun readRemote(): Map<String, RemoteNotebook> {
        val bases = base.ids().mapNotNull { id -> base.load(id)?.let { it.folder to it } }.toMap()
        return transport.list("").filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull { dir ->
            val listing = transport.list(dir.name).filter { !it.isDirectory }
            val known = bases[dir.name]
            val files = listing.filter { it.name == NOTEBOOK_JSON || it.name.endsWith(".svg") || it.name.endsWith(".md") }.associate { file ->
                val version = versionOf(file)
                val cached = known?.takeIf { it.versions[file.name] == version && version.isNotEmpty() }?.files?.get(file.name)
                file.name to (cached ?: transport.read("${dir.name}/${file.name}")?.decodeToString().orEmpty())
            }
            if (files.isEmpty()) return@mapNotNull null
            val state = decode(files, dir.name, idHint = null)
            state.id to RemoteNotebook(dir.name, files, normalized(files, state), listing.associate { it.name to versionOf(it) }, state)
        }.toMap()
    }

    /**
     * The files as Tratto would write them for [state], when they came from elsewhere without Tratto's data: a
     * notebook made by hand is written back once in the full format, then compared like any other.
     */
    private fun normalized(files: Map<String, String>, state: NotebookState): Map<String, String> =
        if (NotebookJson.decode(files[NOTEBOOK_JSON].orEmpty())?.id != null) files else encode(state)

    /** Model objects from a folder's files; a folder made by hand gets ids derived from its names. */
    private fun decode(files: Map<String, String>, folder: String, idHint: String?): NotebookState {
        val json = files[NOTEBOOK_JSON]?.let(NotebookJson::decode)
        val id = json?.id ?: idHint ?: UUID.nameUUIDFromBytes("folder/$folder".toByteArray()).toString()
        val listed = json?.pages.orEmpty()
        // Pages added by hand: .md or .svg files not in notebook.json, after the listed ones, by name.
        val extra = files.keys.filter { it.endsWith(".svg") || it.endsWith(".md") }.map { it.substringBeforeLast('.') }
            .distinct().filter { name -> listed.none { it.file == name } }.sorted()
            .map { PageEntry(id = UUID.nameUUIDFromBytes("$id/$it".toByteArray()).toString(), file = it) }
        val meta = (json ?: NotebookMeta(title = folder)).copy(id = id, pages = (listed + extra).map { entry ->
            entry.copy(id = entry.id ?: UUID.nameUUIDFromBytes("$id/${entry.file}".toByteArray()).toString())
        })
        val pages = meta.pages.associate { entry ->
            val pageId = PageId(UUID.fromString(entry.id))
            entry.file to PageState(
                files["${entry.file}.svg"]?.let { runCatching { PageSvg.decode(it, pageId) }.getOrDefault(emptyList()) }.orEmpty(),
                files["${entry.file}.md"]?.let { PageMarkdown.decode(it, pageId, entry.width) }.orEmpty(),
            )
        }
        return NotebookState(meta, pages)
    }

    private fun encode(state: NotebookState): Map<String, String> = buildMap {
        put(NOTEBOOK_JSON, NotebookJson.encode(state.meta))
        state.meta.pages.forEach { entry ->
            val page = state.pages[entry.file] ?: PageState(emptyList(), emptyList())
            put("${entry.file}.svg", PageSvg.encode(entry.width, entry.height, page.strokes))
            put("${entry.file}.md", PageMarkdown.encode(page.boxes))
        }
    }

    private fun versionOf(file: RemoteFile) = if (file.modifiedMillis > 0) "${file.size}:${file.modifiedMillis}" else ""

    companion object {
        const val NOTEBOOK_JSON = "notebook.json"
        private val UNSAFE = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

        /** A title as a folder name on every storage (Windows, Synology, Drive): no reserved characters, not empty. */
        fun safeName(title: String): String = title.replace(UNSAFE, " ").trim().trimEnd('.').take(80).ifEmpty { "Tratto" }
    }
}
