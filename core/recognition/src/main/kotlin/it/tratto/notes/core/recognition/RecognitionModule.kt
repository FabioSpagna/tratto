package it.tratto.notes.core.recognition

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class RecognitionModule {
    @Binds
    abstract fun recognizer(impl: MlKitHandwritingRecognizer): HandwritingRecognizer

    @Binds
    abstract fun indexScheduler(impl: PageIndexer): IndexScheduler

    @Binds
    abstract fun corrector(impl: SystemSpellCorrector): TextCorrector
}
