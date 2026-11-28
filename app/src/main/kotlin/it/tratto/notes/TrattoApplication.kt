package it.tratto.notes

import android.app.Application
import android.os.StrictMode
import dagger.hilt.android.HiltAndroidApp
import it.tratto.notes.core.data.PendingRestore
import it.tratto.notes.core.sync.SyncManager
import javax.inject.Inject

@HiltAndroidApp
class TrattoApplication : Application() {
    @Inject
    lateinit var sync: SyncManager

    override fun onCreate() {
        // Before Hilt creates the database and settings: a restored backup takes the place of the live files.
        PendingRestore.applyIfStaged(this)
        if (BuildConfig.DEBUG) enableStrictMode()
        super.onCreate()
        sync.start()
    }

    /**
     * Debug only: surfaces any disk/network access on the main thread and leaked resources in logcat.
     * Log only (no penaltyDeath): Lenovo ZUI framework code triggers disk-read violations at every launch.
     */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build(),
        )
    }
}
