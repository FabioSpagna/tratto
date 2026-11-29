package it.tratto.notes.core.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where this device syncs to. Stored on the device only (never in backups: each device sets its own). */
sealed interface SyncDestination {
    /**
     * A Synology NAS through DSM's own API: [address] (host:port), [user], [folder] on the NAS; the password and
     * the device token (two-step verification) are kept encrypted; [certificate] = fingerprint the user trusted.
     */
    data class Synology(val address: String, val user: String, val folder: String, val certificate: String?) : SyncDestination {
        val label: String get() = address.substringAfter("://").substringBefore('/').substringBefore(':')
    }

    /**
     * One sync file (zip of the notebook folders) picked like a backup file in a cloud app (Google Drive, DS file,
     * Synology Drive…; the app is already signed in, Tratto needs no account of its own); [label] names the app.
     */
    data class File(val uri: String, val label: String) : SyncDestination

    /** A WebDAV folder; the password is kept encrypted by [SyncDestinationStore]. */
    data class WebDav(val url: String, val user: String) : SyncDestination {
        val label: String get() = url.substringAfter("://").substringBefore('/')
    }
}

/** Saves the destination; a WebDAV password is encrypted with a key that never leaves the Android Keystore. */
internal class SyncDestinationStore(context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun load(): SyncDestination? = when (prefs.getString(KEY_KIND, null)) {
        KIND_WEBDAV -> SyncDestination.WebDav(prefs.getString(KEY_URL, "").orEmpty(), prefs.getString(KEY_USER, "").orEmpty())
        KIND_FILE -> SyncDestination.File(prefs.getString(KEY_URI, "").orEmpty(), prefs.getString(KEY_LABEL, "").orEmpty())
        KIND_SYNOLOGY -> SyncDestination.Synology(
            prefs.getString(KEY_URL, "").orEmpty(), prefs.getString(KEY_USER, "").orEmpty(),
            prefs.getString(KEY_FOLDER, "").orEmpty(), prefs.getString(KEY_CERTIFICATE, null),
        )
        else -> null
    }

    fun password(): String? = prefs.getString(KEY_PASSWORD, null)?.let(::decrypt)

    /** The Synology device token that spares the two-step code. */
    fun deviceToken(): String? = prefs.getString(KEY_DEVICE_TOKEN, null)?.let(::decrypt)

    fun setDeviceToken(token: String) = prefs.edit { putString(KEY_DEVICE_TOKEN, encrypt(token)) }

    fun save(destination: SyncDestination, password: String? = null) = prefs.edit {
        clear()
        when (destination) {
            is SyncDestination.Synology -> {
                putString(KEY_KIND, KIND_SYNOLOGY)
                putString(KEY_URL, destination.address)
                putString(KEY_USER, destination.user)
                putString(KEY_FOLDER, destination.folder)
                destination.certificate?.let { putString(KEY_CERTIFICATE, it) }
                password?.let { putString(KEY_PASSWORD, encrypt(it)) }
            }
            is SyncDestination.File -> {
                putString(KEY_KIND, KIND_FILE)
                putString(KEY_URI, destination.uri)
                putString(KEY_LABEL, destination.label)
            }
            is SyncDestination.WebDav -> {
                putString(KEY_KIND, KIND_WEBDAV)
                putString(KEY_URL, destination.url)
                putString(KEY_USER, destination.user)
                password?.let { putString(KEY_PASSWORD, encrypt(it)) }
            }
        }
    }

    fun clear() = prefs.edit { clear() }

    var lastSyncMillis: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_SYNC, value) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = runCatching {
        val sealed = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        }
        String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val PREFS = "sync"
        const val KEY_KIND = "kind"
        const val KEY_URL = "url"
        const val KEY_USER = "user"
        const val KEY_PASSWORD = "password"
        const val KEY_LAST_SYNC = "last_sync"
        const val KIND_WEBDAV = "webdav"
        const val KIND_FILE = "file"
        const val KEY_URI = "file_uri"
        const val KEY_LABEL = "label"
        const val KIND_SYNOLOGY = "synology"
        const val KEY_FOLDER = "folder"
        const val KEY_CERTIFICATE = "certificate"
        const val KEY_DEVICE_TOKEN = "device_token"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tratto_sync"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
