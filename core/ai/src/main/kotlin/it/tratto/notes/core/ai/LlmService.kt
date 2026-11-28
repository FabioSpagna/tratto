package it.tratto.notes.core.ai

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log

/** llama.cpp entry points (libtratto_llm.so). Used only inside [LlmService]. */
internal object LlamaNative {
    external fun init(backendDir: String)
    external fun load(path: String, threads: Int, contextSize: Int): Long
    external fun complete(handle: Long, prompt: String, maxTokens: Int): ByteArray?
    external fun free(handle: Long)
}

/**
 * Runs the local AI in an isolated process (manifest: isolatedProcess, no permissions): it cannot reach the
 * network or the app's files. The model arrives as a read-only file descriptor; text in, text out.
 * One request at a time (binder calls are serialized here).
 */
class LlmService : Service() {
    private var handle = 0L
    private var model: ParcelFileDescriptor? = null

    private val binder = object : ILlmService.Stub() {
        override fun load(descriptor: ParcelFileDescriptor, threads: Int): Boolean = synchronized(this@LlmService) {
            if (handle != 0L) return true
            val own = descriptor.dup() // our own copy: the binder may close the received one after this call
            model = own
            handle = LlamaNative.load("/proc/self/fd/${own.fd}", threads, CONTEXT_SIZE)
            handle != 0L
        }

        override fun complete(prompt: String, maxTokens: Int): String? = synchronized(this@LlmService) {
            if (handle == 0L) return null
            LlamaNative.complete(handle, prompt, maxTokens)?.toString(Charsets.UTF_8)
        }
    }

    override fun onCreate() {
        super.onCreate()
        System.loadLibrary("tratto_llm")
        LlamaNative.init(applicationInfo.nativeLibraryDir)
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        synchronized(this) {
            if (handle != 0L) LlamaNative.free(handle)
            handle = 0L
            runCatching { model?.close() }.onFailure { Log.w(TAG, "close model", it) }
        }
        super.onDestroy()
    }

    private companion object {
        const val TAG = "TrattoLlm"
        const val CONTEXT_SIZE = 1024
    }
}
