package it.tratto.notes.core.data

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import it.tratto.notes.core.model.HybridClock
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Scope that outlives screens: used for writes that must complete after the UI is gone. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds
    abstract fun notebooks(impl: OfflineNotebookRepository): NotebookRepository

    @Binds
    abstract fun content(impl: OfflineNotebookContentRepository): NotebookContentRepository

    @Binds
    abstract fun index(impl: OfflineRecognitionIndexRepository): RecognitionIndexRepository

    @Binds
    abstract fun pen(impl: SharedPenPreferences): PenPreferences

    @Binds
    abstract fun settings(impl: SharedAppSettings): AppSettings

    @Binds
    abstract fun backup(impl: FileBackupManager): BackupManager

    @Binds
    abstract fun library(impl: RoomLibrary): it.tratto.notes.core.format.Library

    companion object {
        @Provides
        @Singleton
        fun clock(): HybridClock = HybridClock()

        @Provides
        @Singleton
        @ApplicationScope
        fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
