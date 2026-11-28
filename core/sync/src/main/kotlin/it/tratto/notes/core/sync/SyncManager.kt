package it.tratto.notes.core.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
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

    /** Tries the folder picked with the system picker and, if sync can use it, makes it the destination. */
    fun connectFolder(tree: Uri, label: String) = connect(SyncDestination.Folder(tree.toString(), label), password = null) {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        SafFolderTransport(context.contentResolver, tree)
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

    /** Google sign-in could not start or was refused (logged; shown as an access problem). */
    fun googleSignInFailed(e: Throwable?) {
        Log.w(TAG, "Google sign-in failed", e)
        _status.update { it.copy(running = false, error = SyncError.ACCESS_DENIED) }
    }

    fun connectWebDav(url: String, user: String, password: String) =
        connect(SyncDestination.WebDav(url.trim(), user.trim()), password) { WebDavTransport(url.trim(), user.trim(), password) }

    private fun connect(destination: SyncDestination, password: String?, transport: () -> SyncTransport) {
        scope.launch {
            mutex.withLock {
                _status.update { it.copy(running = true, error = null, failedTrial = emptyList()) }
                val trial = withContext(Dispatchers.IO) { runCatching { TransportProbe.run(transport()) } }
                val steps = trial.getOrNull()
                // Sync never replaces files, so a provider that lists replaced files late is fine.
                if (steps == null || steps.any { !it.ok && it.step != ProbeStep.Step.OVERWRITE }) {
                    Log.w(TAG, "destination refused: ${steps ?: trial.exceptionOrNull()}")
                    val error = errorOf(trial.exceptionOrNull()) ?: steps.orEmpty().firstOrNull { !it.ok }?.let { errorOfDetail(it.detail) } ?: SyncError.FOLDER_UNSUITABLE
                    _status.update { it.copy(running = false, error = error, failedTrial = steps.orEmpty()) }
                    return@withLock
                }
                withContext(Dispatchers.IO) {
                    destinations.save(destination, password)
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
                (destinations.load() as? SyncDestination.Folder)?.let { folder ->
                    runCatching {
                        context.contentResolver.releasePersistableUriPermission(
                            folder.treeUri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                }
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
        is SyncDestination.Folder -> SafFolderTransport(context.contentResolver, d.treeUri.toUri())
        is SyncDestination.WebDav -> destinations.password()?.let { WebDavTransport(d.url, d.user, it) }
        is SyncDestination.GoogleDrive -> GoogleDriveTransport({ googleAuth.token(d.account) })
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
    }
}
