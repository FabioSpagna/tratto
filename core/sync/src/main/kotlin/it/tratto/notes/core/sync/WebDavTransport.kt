package it.tratto.notes.core.sync

import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * WebDAV (RFC 4918) folder: Synology NAS (WebDAV Server package), Nextcloud/ownCloud, Koofr, pCloud, Box and most
 * NAS. [baseUrl] is the folder to sync into (created when missing). Basic authentication over HTTPS.
 */
class WebDavTransport(
    baseUrl: String,
    private val user: String,
    private val password: String,
    private val client: OkHttpClient = defaultClient,
) : SyncTransport {
    private val base: HttpUrl = baseUrl.trimEnd('/').plus("/").toHttpUrl()

    override fun list(dir: String): List<RemoteFile> {
        val url = urlOf(dir, directory = true)
        val request = request(url).method("PROPFIND", PROPFIND_BODY.toRequestBody(XML)).header("Depth", "1").build()
        call(request).use { response ->
            if (response.code == 404) return emptyList()
            ensure(response, "list $dir")
            return parseMultistatus(response.body?.string().orEmpty()).filter { it.second.trimEnd('/') != url.encodedPath.trimEnd('/') }.map { it.first }
        }
    }

    override fun read(path: String): ByteArray? = call(request(urlOf(path)).get().build()).use { response ->
        if (response.code == 404) return null
        ensure(response, "read $path")
        response.body?.bytes() ?: ByteArray(0)
    }

    override fun write(path: String, bytes: ByteArray) {
        makeFolders(path.substringBeforeLast('/', ""))
        call(request(urlOf(path)).put(bytes.toRequestBody(BINARY)).build()).use { ensure(it, "write $path") }
    }

    override fun delete(path: String) {
        val directory = list(path.substringBeforeLast('/', "")).any { it.name == path.substringAfterLast('/') && it.isDirectory }
        call(request(urlOf(path, directory)).delete().build()).use { response ->
            if (response.code != 404) ensure(response, "delete $path")
        }
    }

    /** MKCOL for each missing folder of [dir], from the top (405 = it exists already). */
    private fun makeFolders(dir: String) {
        var current = ""
        for (segment in dir.split('/').filter { it.isNotEmpty() }) {
            current = if (current.isEmpty()) segment else "$current/$segment"
            call(request(urlOf(current, directory = true)).method("MKCOL", null).build()).use { response ->
                if (response.code != 405 && response.code != 301) ensure(response, "create folder $current")
            }
        }
    }

    private fun urlOf(path: String, directory: Boolean = false): HttpUrl {
        val builder = base.newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        if (directory) builder.addPathSegment("")
        return builder.build()
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url).header("Authorization", Credentials.basic(user, password, Charsets.UTF_8))

    private fun call(request: Request): Response = try {
        client.newCall(request).execute()
    } catch (e: java.io.IOException) {
        throw TransportException("${request.method} ${request.url.encodedPath}: ${e.message}", e)
    }

    private fun ensure(response: Response, what: String) {
        if (response.isSuccessful) return
        val reason = when (response.code) {
            401, 403 -> "access denied"
            507 -> "no space left"
            else -> "HTTP ${response.code}"
        }
        throw TransportException("$what: $reason", httpCode = response.code)
    }

    /** (file, href) for each response of a PROPFIND multistatus (javax DOM: the same parser on Android and the JVM). */
    private fun parseMultistatus(xml: String): List<Pair<RemoteFile, String>> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(InputSource(xml.reader()))
        val responses = document.getElementsByTagNameNS(DAV, "response")
        return (0 until responses.length).map { i ->
            val response = responses.item(i) as Element
            fun text(tag: String) = response.getElementsByTagNameNS(DAV, tag).item(0)?.textContent?.trim().orEmpty()
            val path = text("href").toHttpUrlOrPath()
            val name = URLDecoder.decode(path.trimEnd('/').substringAfterLast('/'), "UTF-8")
            val directory = response.getElementsByTagNameNS(DAV, "collection").length > 0
            val modified = runCatching { httpDate().parse(text("getlastmodified"))?.time }.getOrNull() ?: 0L
            RemoteFile(name, text("getcontentlength").toLongOrNull() ?: 0L, modified, directory) to path
        }
    }

    /** An href is a path or a full URL: keep its path, still percent-encoded. */
    private fun String.toHttpUrlOrPath(): String = if (startsWith("http")) toHttpUrl().encodedPath else this

    companion object {
        private const val DAV = "DAV:"
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val BINARY = "application/octet-stream".toMediaType()
        private const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""

        private fun httpDate() = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)

        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
