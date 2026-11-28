package it.tratto.notes.core.sync

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import it.tratto.notes.core.data.ApplicationScope
import it.tratto.notes.core.format.Library
import java.io.File
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Why sync did not work, in terms the user can act on (shown localized). */
enum class SyncError { OFFLINE, UNREACHABLE, CERTIFICATE, NOT_WEBDAV, ACCESS_DENIED, ACCESS_LOST, NO_SPACE, FOLDER_UNSUITABLE, OTHER }

/** What the settings screen shows about sync. */
data class SyncStatus(
    val destination: SyncDestination? = null,
    val running: Boolean = false,
    val lastSyncMillis: Long = 0L,
    val lastReport: FolderSyncReport? = null,
    val error: SyncError? = null,
    /** The trial of a folder being connected, when it failed. */
    val failedTrial: List<ProbeStep> = emptyList(),
    /** Synology sign-in in progress: the NAS asks for the two-step code. */
    val synologyNeedsCode: Boolean = false,
    /** Synology sign-in in progress: the NAS certificate is not trusted; its fingerprint, for the user to accept. */
    val untrustedCertificate: String? = null,
)

/**
 * Runs sync for the whole app: when the app comes to the foreground, when it goes to the background, every
 * [PERIOD_MILLIS] while it is in use, and on request. One sync at a time; offline it simply waits for the next.
 */
@Singleton
class SyncManager @Inject internal constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val library: Library,
    private val googleAuth: GoogleDriveAuth,
) {
    private val destinations = SyncDestinationStore(context)
    private val bases = FileBaseStore(File(context.noBackupFilesDir, "sync-base"))
    private val mutex = Mutex()
    private var periodic: Job? = null

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Call once from Application.onCreate. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            _status.update { it.copy(destination = destinations.load(), lastSyncMillis = destinations.lastSyncMillis) }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                syncNow()
                periodic = scope.launch {
                    while (isActive) {
                        delay(PERIOD_MILLIS)
                        syncNow()
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                periodic?.cancel()
                syncNow()
            }
        })
    }

    /** Google authorized Drive access ([result] from [GoogleDriveAuth]): finds the account, tries the folder, connects. */
    fun connectGoogleDrive(result: com.google.android.gms.auth.api.identity.AuthorizationResult) {
        val first = result.accessToken ?: return _status.update { it.copy(error = SyncError.ACCESS_DENIED) }
        scope.launch {
            val account = withContext(Dispatchers.IO) { runCatching { GoogleDriveTransport({ first }).accountEmail() } }
                .getOrElse { e ->
                    Log.w(TAG, "Drive account not read", e)
                    return@launch _status.update { it.copy(error = errorOf(e) ?: SyncError.OTHER) }
                }
            connect(SyncDestination.GoogleDrive(account), password = null) { GoogleDriveTransport({ googleAuth.token(account) }) }
        }
    }

    /**
     * Signs in to a Synology NAS (with [code] when it asked for the two-step code, trusting [certificate] when the
     * user accepted its fingerprint), then tries the folder and connects.
     */
    fun connectSynology(address: String, user: String, password: String, folder: String, code: String?, certificate: String?) {
        val destination = SyncDestination.Synology(address.trim(), user.trim(), folder.trim().ifEmpty { DEFAULT_SYNOLOGY_FOLDER }, certificate)
        scope.launch {
            _status.update { it.copy(running = true, error = null, synologyNeedsCode = false, untrustedCertificate = null) }
            var token: String? = null
            val transport = SynologyTransport(destination.address, destination.user, password, destination.folder, null, certificate) { token = it }
            val signedIn = withContext(Dispatchers.IO) { runCatching { transport.signIn(code?.trim()?.ifEmpty { null }) } }
            signedIn.exceptionOrNull()?.let { e ->
                Log.w(TAG, "Synology sign-in: ${e.message}")
                _status.update {
                    when (e) {
                        is SynologyCodeNeeded -> it.copy(running = false, synologyNeedsCode = true)
                        is UntrustedCertificate -> it.copy(running = false, untrustedCertificate = e.fingerprint)
                        else -> it.copy(running = false, error = errorOf(e) ?: SyncError.OTHER)
                    }
                }
                return@launch
            }
            connect(destination, password, afterSave = { token?.let(destinations::setDeviceToken) }) { transport }
        }
    }

    /** Google sign-in could not start or was refused (logged; shown as an access problem). */
    fun googleSignInFailed(e: Throwable?) {
        Log.w(TAG, "Google sign-in failed", e)
        _status.update { it.copy(running = false, error = SyncError.ACCESS_DENIED) }
    }

    fun connectWebDav(url: String, user: String, password: String) {
        scope.launch { connect(SyncDestination.WebDav(url.trim(), user.trim()), password) { WebDavTransport(url.trim(), user.trim(), password) } }
    }

    /**
     * Tries the destination with the folder trial and, when sync can use it, saves it (with [password], then
     * [afterSave] for other secrets) and syncs.
     */
    private suspend fun connect(destination: SyncDestination, password: String?, afterSave: () -> Unit = {}, transport: () -> SyncTransport) {
        run {
            mutex.withLock {
                _status.update { it.copy(running = true, error = null, failedTrial = emptyList()) }
                val trial = withContext(Dispatchers.IO) { runCatching { TransportProbe.run(transport()) } }
                val steps = trial.getOrNull()
                if (steps == null || steps.any { !it.ok }) {
                    Log.w(TAG, "destination refused: ${steps ?: trial.exceptionOrNull()}")
                    val error = errorOf(trial.exceptionOrNull()) ?: steps.orEmpty().firstOrNull { !it.ok }?.let { errorOfDetail(it.detail) } ?: SyncError.FOLDER_UNSUITABLE
                    _status.update { it.copy(running = false, error = error, failedTrial = steps.orEmpty()) }
                    return
                }
                withContext(Dispatchers.IO) {
                    destinations.save(destination, password)
                    afterSave()
                    bases.clear() // a new destination starts from nothing agreed
                }
                _status.update { it.copy(destination = destination, running = false, lastSyncMillis = 0L, lastReport = null) }
            }
            syncNow()
        }
    }

    /** Stops syncing (what is in the folder stays there; nothing is deleted on either side). */
    fun disconnect() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                destinations.clear()
                bases.clear()
                _status.value = SyncStatus()
            }
        }
    }

    fun syncNow() {
        scope.launch {
            if (!mutex.tryLock()) return@launch // one at a time: a sync is already running
            try {
                val transport = transport() ?: return@launch
                _status.update { it.copy(running = true, error = null) }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        FolderSync(library, transport, bases).sync()
                    }
                }
                result.onSuccess { report ->
                    val now = System.currentTimeMillis()
                    destinations.lastSyncMillis = now
                    Log.i(TAG, "sync: $report")
                    _status.update { it.copy(running = false, lastSyncMillis = now, lastReport = report) }
                }.onFailure { e ->
                    Log.w(TAG, "sync failed", e)
                    _status.update { it.copy(running = false, error = errorOf(e) ?: SyncError.OTHER) }
                }
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun transport(): SyncTransport? = when (val d = destinations.load()) {
        is SyncDestination.WebDav -> destinations.password()?.let { WebDavTransport(d.url, d.user, it) }
        is SyncDestination.GoogleDrive -> GoogleDriveTransport({ googleAuth.token(d.account) })
        is SyncDestination.Synology -> destinations.password()?.let { password ->
            SynologyTransport(d.address, d.user, password, d.folder, destinations.deviceToken(), d.certificate) { destinations.setDeviceToken(it) }
        }
        null -> null
    }

    /** The trial reports failures as text: recognize the ones the user can fix. */
    private fun errorOfDetail(detail: String): SyncError? = when {
        listOf("SSL", "Certificate", "certificate", "Trust anchor").any { it in detail } -> SyncError.CERTIFICATE
        listOf("UnknownHost", "Unable to resolve", "failed to connect", "Connection refused", "timeout").any { it in detail } -> SyncError.UNREACHABLE
        "access denied" in detail -> SyncError.ACCESS_DENIED
        "HTTP 405" in detail || "HTTP 404" in detail -> SyncError.NOT_WEBDAV
        "no space" in detail -> SyncError.NO_SPACE
        else -> null
    }

    private fun errorOf(e: Throwable?): SyncError? = when {
        e == null -> null
        e is AuthorizationNeeded || e.cause is AuthorizationNeeded -> SyncError.ACCESS_LOST
        e is SynologyCodeNeeded || e.cause is SynologyCodeNeeded -> SyncError.ACCESS_LOST
        e is UntrustedCertificate || e.cause is UntrustedCertificate -> SyncError.CERTIFICATE
        e is javax.net.ssl.SSLException || e.cause is javax.net.ssl.SSLException -> SyncError.CERTIFICATE
        e is SecurityException || e.cause is SecurityException -> SyncError.ACCESS_LOST
        e is TransportException && (e.httpCode == 401 || e.httpCode == 403) -> SyncError.ACCESS_DENIED
        e is TransportException && e.httpCode == 507 -> SyncError.NO_SPACE
        e.cause is UnknownHostException || e.cause is java.net.ConnectException || e.cause is java.net.SocketTimeoutException -> SyncError.OFFLINE
        else -> SyncError.OTHER
    }

    private companion object {
        const val TAG = "TrattoSync"
        const val PERIOD_MILLIS = 15 * 60 * 1000L
        const val DEFAULT_SYNOLOGY_FOLDER = "/home/Tratto"
    }
}
