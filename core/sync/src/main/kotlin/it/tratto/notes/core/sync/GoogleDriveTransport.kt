package it.tratto.notes.core.sync

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * Google Drive through its REST API (v3), inside a "Tratto" folder of My Drive that Tratto creates. With the
 * drive.file permission Tratto sees only the files it created itself, on any device signed in to the same
 * account. [token] returns a valid access token (blocking; Google Play services refreshes it when needed).
 */
class GoogleDriveTransport(
    private val token: () -> String,
    private val client: OkHttpClient = defaultClient,
) : SyncTransport {
    /** Folder ids by path ("" = the Tratto folder), filled as paths are resolved. */
    private val folders = HashMap<String, String>()

    /** The Google account the token belongs to (Drive "about"; allowed with drive.file). */
    fun accountEmail(): String = execute(
        Request.Builder().url(api("about").newBuilder().addQueryParameter("fields", "user(emailAddress)").build()).get(),
        "account",
    ) { JSONObject(it.body?.string().orEmpty()).getJSONObject("user").getString("emailAddress") }

    override fun list(dir: String): List<RemoteFile> {
        val id = folder(dir, create = false) ?: return emptyList()
        return children(id).map { it.file }
    }

    override fun read(path: String): ByteArray? {
        val parent = folder(path.substringBeforeLast('/', ""), create = false) ?: return null
        val file = children(parent).firstOrNull { it.file.name == path.substringAfterLast('/') && !it.file.isDirectory } ?: return null
        return execute(Request.Builder().url(api("files/${file.id}").newBuilder().addQueryParameter("alt", "media").build()).get(), "read $path") {
            it.body?.bytes() ?: ByteArray(0)
        }
    }

    override fun write(path: String, bytes: ByteArray) {
        val parent = folder(path.substringBeforeLast('/', ""), create = true) ?: throw TransportException("cannot create folder for $path")
        val name = path.substringAfterLast('/')
        val existing = children(parent).firstOrNull { it.file.name == name && !it.file.isDirectory }
        if (existing != null) {
            val url = upload("files/${existing.id}").newBuilder().addQueryParameter("uploadType", "media").build()
            execute(Request.Builder().url(url).patch(bytes.toRequestBody(BINARY)), "write $path") {}
            return
        }
        val metadata = JSONObject().put("name", name).put("parents", JSONArray().put(parent)).toString()
        val body = MultipartBody.Builder().setType(RELATED)
            .addPart(metadata.toRequestBody(JSON))
            .addPart(bytes.toRequestBody(BINARY))
            .build()
        val url = upload("files").newBuilder().addQueryParameter("uploadType", "multipart").build()
        execute(Request.Builder().url(url).post(body), "write $path") {}
    }

    override fun delete(path: String) {
        val parent = folder(path.substringBeforeLast('/', ""), create = false) ?: return
        val target = children(parent).firstOrNull { it.file.name == path.substringAfterLast('/') } ?: return
        execute(Request.Builder().url(api("files/${target.id}")).delete(), "delete $path") {}
        folders.keys.removeAll { it == path || it.startsWith("$path/") }
    }

    /** The id of the folder at [path] under the Tratto folder, creating what is missing when [create]. */
    private fun folder(path: String, create: Boolean): String? {
        folders[path]?.let { return it }
        val id = if (path.isEmpty()) {
            // The oldest "Tratto" folder Tratto made, so that every device settles on the same one.
            findChild(ROOT, ROOT_NAME, folder = true) ?: if (create) createFolder(ROOT, ROOT_NAME) else return null
        } else {
            val parent = folder(path.substringBeforeLast('/', ""), create) ?: return null
            val name = path.substringAfterLast('/')
            children(parent).firstOrNull { it.file.name == name && it.file.isDirectory }?.id
                ?: if (create) createFolder(parent, name) else return null
        }
        folders[path] = id
        return id
    }

    private class Child(val id: String, val file: RemoteFile)

    private fun findChild(parent: String, name: String, folder: Boolean): String? {
        val q = "'$parent' in parents and name = '${name.replace("\\", "\\\\").replace("'", "\\'")}' and trashed = false" +
            if (folder) " and mimeType = '$FOLDER'" else ""
        return query(q, orderBy = "createdTime").firstOrNull()?.id
    }

    private fun children(parent: String): List<Child> = query("'$parent' in parents and trashed = false", orderBy = "name")

    private fun query(q: String, orderBy: String): List<Child> {
        val out = mutableListOf<Child>()
        var page: String? = null
        do {
            val url = api("files").newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter("orderBy", orderBy)
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,modifiedTime)")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val json = execute(Request.Builder().url(url).get(), "list") { JSONObject(it.body?.string().orEmpty()) }
            val files = json.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val directory = f.optString("mimeType") == FOLDER
                val modified = runCatching { java.time.Instant.parse(f.optString("modifiedTime")).toEpochMilli() }.getOrDefault(0L)
                out += Child(f.getString("id"), RemoteFile(f.getString("name"), f.optString("size").toLongOrNull() ?: 0L, modified, directory))
            }
            page = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (page != null)
        return out
    }

    private fun createFolder(parent: String, name: String): String {
        val body = JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", JSONArray().put(parent)).toString()
        return execute(Request.Builder().url(api("files")).post(body.toRequestBody(JSON)), "create folder $name") {
            JSONObject(it.body?.string().orEmpty()).getString("id")
        }
    }

    /** Runs a call with the access token; a token refused as expired is asked for again once. */
    private fun <T> execute(builder: Request.Builder, what: String, read: (Response) -> T): T {
        var refresh = false
        while (true) {
            val request = builder.header("Authorization", "Bearer ${token()}").build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: java.io.IOException) {
                throw TransportException("$what: ${e.message}", e)
            }
            response.use {
                if (it.code == 401 && !refresh) {
                    refresh = true
                    return@use
                }
                if (!it.isSuccessful) {
                    val reason = when (it.code) {
                        401, 403 -> "access denied"
                        507 -> "no space left"
                        else -> "HTTP ${it.code}"
                    }
                    throw TransportException("$what: $reason", httpCode = if (it.code == 403 && it.body?.string().orEmpty().contains("storageQuotaExceeded")) 507 else it.code)
                }
                return read(it)
            }
        }
    }

    private fun api(path: String): HttpUrl = "https://www.googleapis.com/drive/v3/$path".toHttpUrl()
    private fun upload(path: String): HttpUrl = "https://www.googleapis.com/upload/drive/v3/$path".toHttpUrl()

    companion object {
        /** OAuth scope: only the files this app created or the user opened with it. */
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val ROOT = "root"
        private const val ROOT_NAME = "Tratto"
        private const val FOLDER = "application/vnd.google-apps.folder"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val BINARY = "application/octet-stream".toMediaType()
        private val RELATED = "multipart/related".toMediaType()

        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
