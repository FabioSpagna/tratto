package it.tratto.notes.core.ai

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.util.Log
import androidx.core.content.edit
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** State of the optional local AI. */
sealed interface LocalAiState {
    /** This tablet cannot run the model (too little memory or not ARM64). */
    data class Unsupported(val reason: Reason) : LocalAiState {
        enum class Reason { MEMORY, PROCESSOR }
    }
    data object NotDownloaded : LocalAiState
    data class Downloading(val progress: Float) : LocalAiState
    data object Verifying : LocalAiState
    data object Ready : LocalAiState
    data class Failed(val reason: Reason) : LocalAiState {
        enum class Reason { NETWORK, STORAGE, FINGERPRINT }
    }
}

/** Optional local AI that rereads a handwritten line and fixes it (settings + correction). */
interface LocalAi {
    val state: StateFlow<LocalAiState>
    /** The user wants it used (only effective when [state] is Ready). */
    val enabled: StateFlow<Boolean>
    fun setEnabled(enabled: Boolean)
    fun download()
    fun cancelDownload()
    fun delete()

    /** The corrected line, or null (AI off/not ready, too slow, or an answer that strays from the readings). */
    suspend fun refine(context: String, candidates: List<String>, personal: Collection<String>, language: String): String?

    /**
     * Rereads [page] (the text written so far) and picks, for each doubtful word, the option the writer meant.
     * One answer per question, null where the AI gave no valid option; null overall when the AI is off or failed.
     */
    suspend fun review(page: String, questions: List<WordQuestion>, language: String): List<String?>?
}

/** A doubtful [word] seen in [snippet] (a few words around it); [options] = the word first, then its other readings. */
data class WordQuestion(val word: String, val snippet: String, val options: List<String>)

@Singleton
internal class LlamaLocalAi @Inject constructor(@ApplicationContext private val context: Context) : LocalAi {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val dir get() = File(context.noBackupFilesDir, "ai")
    private val modelFile get() = File(dir, PinnedModel.FILE)
    private val partFile get() = File(dir, PinnedModel.FILE + ".part")

    private val _state = MutableStateFlow<LocalAiState>(LocalAiState.NotDownloaded)
    override val state: StateFlow<LocalAiState> = _state.asStateFlow()
    private val _enabled = MutableStateFlow(false)
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var downloadJob: Job? = null
    private val serviceLock = Mutex()
    private var connection: Connection? = null
    private var idleJob: Job? = null

    init {
        scope.launch {
            _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
            _state.value = unsupportedReason()?.let { LocalAiState.Unsupported(it) }
                ?: if (prefs.getBoolean(KEY_VERIFIED, false) && modelFile.length() == PinnedModel.SIZE_BYTES) LocalAiState.Ready
                else LocalAiState.NotDownloaded
        }
    }

    override fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        scope.launch { prefs.edit { putBoolean(KEY_ENABLED, enabled) } }
        if (!enabled) scope.launch { release() }
    }

    override fun download() {
        if (_state.value is LocalAiState.Unsupported || downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            _state.value = try {
                fetch()
                _state.value = LocalAiState.Verifying
                if (sha256(partFile) != PinnedModel.SHA256) {
                    partFile.delete() // never opened: a different file is discarded
                    LocalAiState.Failed(LocalAiState.Failed.Reason.FINGERPRINT)
                } else {
                    check(partFile.renameTo(modelFile))
                    prefs.edit { putBoolean(KEY_VERIFIED, true) }
                    setEnabled(true)
                    LocalAiState.Ready
                }
            } catch (e: NotEnoughSpace) {
                LocalAiState.Failed(LocalAiState.Failed.Reason.STORAGE)
            } catch (e: IOException) {
                Log.w(TAG, "download failed", e)
                LocalAiState.Failed(LocalAiState.Failed.Reason.NETWORK)
            }
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel() // the partial file is kept: the next download resumes from there
        _state.value = LocalAiState.NotDownloaded
    }

    override fun delete() {
        downloadJob?.cancel()
        scope.launch {
            release()
            prefs.edit { putBoolean(KEY_VERIFIED, false) }
            dir.deleteRecursively()
            _enabled.value = false
            prefs.edit { putBoolean(KEY_ENABLED, false) }
            _state.value = LocalAiState.NotDownloaded
        }
    }

    override suspend fun refine(context: String, candidates: List<String>, personal: Collection<String>, language: String): String? {
        if (!_enabled.value || _state.value != LocalAiState.Ready || candidates.isEmpty()) return null
        val prompt = SentencePrompt.build(context, candidates.take(MAX_READINGS), personal, language)
        val answer = complete(prompt, MAX_TOKENS)
        return AnswerGuard.accept(answer, candidates, personal)
            .also { Log.d(TAG, "refine answer='${answer?.trim()}' accepted='$it'") }
    }

    override suspend fun review(page: String, questions: List<WordQuestion>, language: String): List<String?>? {
        if (!_enabled.value || _state.value != LocalAiState.Ready || questions.isEmpty()) return null
        val asked = questions.take(MAX_QUESTIONS)
        val answer = complete(ReviewPrompt.build(page, asked, language), REVIEW_TOKENS_PER_QUESTION * asked.size) ?: return null
        return ReviewPrompt.parse(answer, asked)
            .also { Log.d(TAG, "review answer='${answer.trim()}' picked=$it") }
    }

    private suspend fun complete(prompt: String, maxTokens: Int): String? {
        val answer = withTimeoutOrNull(TIMEOUT_MS) {
            serviceLock.withLock {
                val service = connect() ?: return@withLock null
                withContext(Dispatchers.IO) { runCatching { service.complete(prompt, maxTokens) }.getOrNull() }
            }
        }
        scheduleRelease()
        return answer
    }

    /** Binds the isolated service and loads the model (kept loaded while the user writes). */
    private suspend fun connect(): ILlmService? {
        connection?.service?.let { return it }
        val conn = Connection()
        val bound = context.bindService(Intent(context, LlmService::class.java), conn, Context.BIND_AUTO_CREATE)
        if (!bound) return null
        val service = withTimeoutOrNull(BIND_TIMEOUT_MS) { conn.awaitService() } ?: run {
            context.unbindService(conn)
            return null
        }
        val loaded = withContext(Dispatchers.IO) {
            ParcelFileDescriptor.open(modelFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                runCatching { service.load(fd, THREADS) }.getOrDefault(false)
            }
        }
        if (!loaded) {
            context.unbindService(conn)
            return null
        }
        connection = conn
        return service
    }

    /** Frees the ~3 GB of memory a while after the last line was corrected. */
    private fun scheduleRelease() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_RELEASE_MS)
            release()
        }
    }

    private suspend fun release() = serviceLock.withLock {
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
    }

    /** Resumable download (HTTP Range) into a .part file. */
    private suspend fun fetch() {
        dir.mkdirs()
        if (StatFs(dir.path).availableBytes < PinnedModel.SIZE_BYTES - partFile.length() + SPACE_MARGIN) throw NotEnoughSpace()
        var offset = partFile.length()
        if (offset == PinnedModel.SIZE_BYTES) return // complete but not verified yet (e.g. app closed while verifying)
        val connection = (URL(PinnedModel.URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = NET_TIMEOUT_MS
            readTimeout = NET_TIMEOUT_MS
            instanceFollowRedirects = true
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) offset = 0 // server ignored the range: start over
            else if (code != HttpURLConnection.HTTP_PARTIAL) throw IOException("HTTP $code")
            RandomAccessFile(partFile, "rw").use { out ->
                out.setLength(offset)
                out.seek(offset)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER)
                    var written = offset
                    var lastPercent = -1
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        written += n
                        val percent = (written * 100 / PinnedModel.SIZE_BYTES).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            _state.value = LocalAiState.Downloading(percent / 100f)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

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

    private fun unsupportedReason(): LocalAiState.Unsupported.Reason? {
        if ("arm64-v8a" !in Build.SUPPORTED_ABIS) return LocalAiState.Unsupported.Reason.PROCESSOR
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return if (memory.totalMem < MIN_MEMORY_BYTES) LocalAiState.Unsupported.Reason.MEMORY else null
    }

    private class NotEnoughSpace : IOException()

    private class Connection : ServiceConnection {
        @Volatile var service: ILlmService? = null
        private var waiter: ((ILlmService) -> Unit)? = null

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = ILlmService.Stub.asInterface(binder)
            service = s
            waiter?.invoke(s)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null // the isolated process died: reconnect on the next request
        }

        suspend fun awaitService(): ILlmService = service ?: suspendCancellableCoroutine { cont ->
            waiter = { if (cont.isActive) cont.resume(it) }
        }
    }

    private companion object {
        const val TAG = "TrattoAi"
        const val PREFS = "local_ai"
        const val KEY_ENABLED = "enabled"
        const val KEY_VERIFIED = "verified"
        /** 8 GB tablets report a bit less than 8 GiB. */
        const val MIN_MEMORY_BYTES = 7_000_000_000L
        const val SPACE_MARGIN = 300_000_000L
        const val THREADS = 4
        const val MAX_READINGS = 5
        const val MAX_TOKENS = 48
        const val MAX_QUESTIONS = 8
        const val REVIEW_TOKENS_PER_QUESTION = 8
        const val TIMEOUT_MS = 20_000L
        const val BIND_TIMEOUT_MS = 5_000L
        const val IDLE_RELEASE_MS = 120_000L
        const val NET_TIMEOUT_MS = 30_000
        const val BUFFER = 1 shl 16
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LocalAiModule {
    @Binds
    abstract fun localAi(impl: LlamaLocalAi): LocalAi
}
