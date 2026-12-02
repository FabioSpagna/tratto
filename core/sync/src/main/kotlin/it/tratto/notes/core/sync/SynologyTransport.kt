package it.tratto.notes.core.sync

import android.annotation.SuppressLint
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.FormBody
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

/** The NAS wants the two-step verification code (first sign-in on this device, or the device was forgotten). */
class SynologyCodeNeeded : IOException("Synology two-step code needed")

/** The NAS certificate is not trusted by Android (self-signed): [fingerprint] (SHA-256) to show the user. */
class UntrustedCertificate(val fingerprint: String) : IOException("untrusted certificate $fingerprint")

/** What a successful sign-in gives back to keep: the device token that skips the code next time. */
data class SynologySession(val sid: String, val deviceToken: String?)

/**
 * A Synology NAS through its own API (File Station, as DS file does): address and port of DSM (e.g.
 * "192.168.1.10:5001" or "name.synology.me:5001"), the user's account, and a folder (default /home/Tratto). Works
 * with two-step verification: the code is asked once, then the device is remembered. A self-signed certificate
 * can be trusted by its fingerprint ([pinnedCertificate]), as DS file asks.
 */
class SynologyTransport(
    address: String,
    private val user: String,
    private val password: String,
    private val folder: String,
    private var deviceToken: String?,
    private val pinnedCertificate: String?,
    private val onDeviceToken: (String) -> Unit = {},
) : SyncTransport {
    private val base: HttpUrl = (if ("://" in address) address else "https://$address").trimEnd('/').toHttpUrl()
    private val client = clientFor(pinnedCertificate)
    private var sid: String? = null

    /** Signs in (with [otp] the first time on accounts with two-step verification). */
    fun signIn(otp: String? = null): SynologySession {
        val version = authVersion()
        val form = FormBody.Builder()
            .add("api", "SYNO.API.Auth").add("version", version.toString()).add("method", "login")
            .add("account", user).add("passwd", password).add("session", "FileStation").add("format", "sid")
            .add("device_name", DEVICE_NAME)
        if (otp != null) form.add("otp_code", otp).add("enable_device_token", "yes")
        else deviceToken?.let { form.add("device_id", it) }
        val data = call(Request.Builder().url(api("auth.cgi")).post(form.build()), "sign in")
        val session = SynologySession(data.getString("sid"), data.optString("device_id").ifEmpty { data.optString("did") }.ifEmpty { null })
        sid = session.sid
        session.deviceToken?.let { token ->
            deviceToken = token
            onDeviceToken(token)
        }
        return session
    }

    override fun list(dir: String): List<RemoteFile> {
        val data = try {
            fileStation(mapOf("api" to "SYNO.FileStation.List", "version" to "2", "method" to "list", "folder_path" to pathOf(dir), "additional" to """["size","time"]"""), "list $dir")
        } catch (e: TransportException) {
            if (e.httpCode == NOT_FOUND) return emptyList()
            throw e
        }
        val files = data.optJSONArray("files") ?: JSONArray()
        return (0 until files.length()).map { i ->
            val f = files.getJSONObject(i)
            val extra = f.optJSONObject("additional")
            RemoteFile(
                f.getString("name"),
                extra?.optLong("size") ?: 0L,
                (extra?.optJSONObject("time")?.optLong("mtime") ?: 0L) * 1000,
                f.optBoolean("isdir"),
            )
        }
    }

    override fun read(path: String): ByteArray? {
        ensureSignedIn()
        val url = api("entry.cgi").newBuilder()
            .addQueryParameter("api", "SYNO.FileStation.Download").addQueryParameter("version", "2").addQueryParameter("method", "download")
            .addQueryParameter("path", JSONArray().put(pathOf(path)).toString()).addQueryParameter("mode", "download")
            .addQueryParameter("_sid", sid).build()
        return send(Request.Builder().url(url).get(), "read $path").use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            // Errors come back as JSON instead of the file.
            if (response.header("Content-Type").orEmpty().startsWith("application/json")) {
                val code = JSONObject(bytes.decodeToString()).optJSONObject("error")?.optInt("code")
                if (code == FILE_NOT_FOUND) return null
                throw TransportException("read $path: Synology error $code", httpCode = code)
            }
            bytes
        }
    }

    override fun write(path: String, bytes: ByteArray) {
        ensureSignedIn()
        val parent = pathOf(path.substringBeforeLast('/', ""))
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("api", "SYNO.FileStation.Upload").addFormDataPart("version", "2").addFormDataPart("method", "upload")
            .addFormDataPart("path", parent).addFormDataPart("create_parents", "true").addFormDataPart("overwrite", "true")
            .addFormDataPart("file", path.substringAfterLast('/'), bytes.toRequestBody(BINARY)) // the file must be last
            .build()
        val url = api("entry.cgi").newBuilder().addQueryParameter("_sid", sid).build()
        call(Request.Builder().url(url).post(body), "write $path")
    }

    override fun delete(path: String) {
        try {
            fileStation(mapOf("api" to "SYNO.FileStation.Delete", "version" to "2", "method" to "delete", "path" to JSONArray().put(pathOf(path)).toString(), "recursive" to "true"), "delete $path")
        } catch (e: TransportException) {
            if (e.httpCode != NOT_FOUND && e.httpCode != FILE_NOT_FOUND) throw e
        }
    }

    private fun pathOf(relative: String) = (folder.trimEnd('/') + "/" + relative.trim('/')).trimEnd('/')

    /** A File Station call; an expired session is renewed once with the device token. */
    private fun fileStation(params: Map<String, String>, what: String): JSONObject {
        ensureSignedIn()
        repeat(2) { attempt ->
            val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.add("_sid", sid.orEmpty()).build()
            try {
                return call(Request.Builder().url(api("entry.cgi")).post(form), what)
            } catch (e: TransportException) {
                if (attempt == 0 && e.httpCode in SESSION_EXPIRED) signIn() else throw e
            }
        }
        error("unreachable")
    }

    private fun ensureSignedIn() {
        if (sid == null) signIn()
    }

    private fun authVersion(): Int = runCatching {
        val url = api("query.cgi").newBuilder().addQueryParameter("api", "SYNO.API.Info").addQueryParameter("version", "1")
            .addQueryParameter("method", "query").addQueryParameter("query", "SYNO.API.Auth").build()
        call(Request.Builder().url(url).get(), "info").getJSONObject("SYNO.API.Auth").getInt("maxVersion").coerceAtMost(MAX_AUTH)
    }.getOrDefault(MIN_AUTH)

    /** A DSM call answering {"success":…,"data":…,"error":{"code":…}}. */
    private fun call(builder: Request.Builder, what: String): JSONObject = send(builder, what).use { response ->
        val json = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrElse {
            throw TransportException("$what: not a Synology answer (HTTP ${response.code})", httpCode = response.code)
        }
        if (json.optBoolean("success")) return json.optJSONObject("data") ?: JSONObject()
        val code = json.optJSONObject("error")?.optInt("code") ?: 0
        if (code in CODE_NEEDED) throw SynologyCodeNeeded()
        throw TransportException("$what: Synology error $code", httpCode = if (code in WRONG_ACCOUNT) 401 else code)
    }

    private fun send(builder: Request.Builder, what: String): Response = try {
        client.newCall(builder.build()).execute()
    } catch (e: javax.net.ssl.SSLException) {
        throw certificateProblem() ?: TransportException("$what: ${e.message}", e)
    } catch (e: IOException) {
        throw TransportException("$what: ${e.message}", e)
    }

    /**
     * The server's certificate fingerprint when Android does not trust it, so the user can decide. The trust
     * manager below only records the certificate and then rejects it, so the handshake always fails and no
     * request is ever sent over this connection (Google Play rejects trust managers that accept everything).
     */
    @SuppressLint("CustomX509TrustManager") // records the certificate, then always rejects it
    private fun certificateProblem(): IOException? {
        val chain = arrayOfNulls<X509Certificate>(1)
        val record = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>, a: String) =
                throw CertificateException("client certificates are not accepted")
            override fun checkServerTrusted(c: Array<out X509Certificate>, a: String) {
                chain[0] = c.firstOrNull()
                throw CertificateException("certificate recorded for the user to review")
            }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        runCatching {
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(record), null) }
            OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, record)
                .connectTimeout(10, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(api("query.cgi")).head().build()).execute().close()
        }
        return chain[0]?.let { UntrustedCertificate(fingerprint(it)) }
    }

    private fun api(script: String): HttpUrl = base.newBuilder().addPathSegment("webapi").addPathSegment(script).build()

    companion object {
        private const val DEVICE_NAME = "Tratto"
        private const val MIN_AUTH = 6
        private const val MAX_AUTH = 7
        private const val NOT_FOUND = 408 // File Station: no such file or folder
        private const val FILE_NOT_FOUND = 1800
        private val SESSION_EXPIRED = setOf(106, 107, 119)
        private val CODE_NEEDED = setOf(403, 404, 406)
        private val WRONG_ACCOUNT = setOf(400, 401, 402, 407)
        private val BINARY = "application/octet-stream".toMediaType()

        fun fingerprint(cert: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

        /**
         * Android's trust as usual, plus, when the user accepted it, exactly the certificate with [pinned]
         * fingerprint (a self-signed NAS certificate), for this NAS only.
         */
        @SuppressLint("CustomX509TrustManager") // the system's checks, plus the one certificate the user accepted
        private fun clientFor(pinned: String?): OkHttpClient {
            val builder = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS)
            if (pinned == null) return builder.build()
            val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as java.security.KeyStore?) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
            val trust = object : X509TrustManager {
                override fun checkClientTrusted(c: Array<out X509Certificate>, a: String) = system.checkClientTrusted(c, a)
                override fun checkServerTrusted(c: Array<out X509Certificate>, a: String) {
                    if (fingerprint(c.first()) == pinned) return
                    system.checkServerTrusted(c, a)
                }
                override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return builder.sslSocketFactory(ssl.socketFactory, trust)
                .hostnameVerifier { host, session ->
                    val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                    (leaf != null && fingerprint(leaf) == pinned) || javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
                }
                .build()
        }
    }
}
