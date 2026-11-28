package it.tratto.notes.core.recognition

import android.util.Log
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.data.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Google ML Kit Digital Ink (skill mlkit-recognition). Runs off the main thread; one recognizer per process. */
@Singleton
internal class MlKitHandwritingRecognizer @Inject constructor(
    private val settings: AppSettings,
    @ApplicationScope scope: CoroutineScope,
) : HandwritingRecognizer {

    /** The model of the chosen language; replaced (with its client) when the user picks another language. */
    private class LanguageModel(val language: String) {
        val model = runCatching { DigitalInkRecognitionModelIdentifier.fromLanguageTag(language) }.getOrNull()
            ?.let { DigitalInkRecognitionModel.builder(it).build() }
        var client: DigitalInkRecognizer? = null
    }

    @Volatile
    private var current = LanguageModel(settings.recognitionLanguage.value)
    override val language: String get() = current.language
    private val model get() = current.model
    private val models = RemoteModelManager.getInstance()
    private val mutex = Mutex()

    private val _state = MutableStateFlow(initialState())
    override val modelState: StateFlow<ModelState> = _state.asStateFlow()

    init {
        scope.launch {
            settings.recognitionLanguage.collect { tag ->
                if (tag == current.language) return@collect
                mutex.withLock {
                    current.client?.close()
                    current = LanguageModel(tag)
                }
                Log.d(TAG, "recognition language -> $tag")
                _state.value = initialState()
                checkModel()
            }
        }
    }

    private fun initialState(): ModelState =
        if (model == null) ModelState.Failed(ModelState.Reason.UNSUPPORTED_LANGUAGE) else ModelState.Unknown

    override suspend fun checkModel() {
        val lm = current
        val m = lm.model ?: return
        val present = runCatching { models.isModelDownloaded(m).await() }.getOrDefault(false)
        if (_state.value !is ModelState.Downloading) report(lm, if (present) ModelState.Ready else ModelState.Absent)
    }

    override suspend fun downloadModel() {
        val lm = current
        val m = lm.model ?: return
        _state.value = ModelState.Downloading
        val result = try {
            models.download(m, DownloadConditions.Builder().build()).await()
            ModelState.Ready
        } catch (e: MlKitException) {
            Log.w(TAG, "Model download failed", e)
            ModelState.Failed(if (e.errorCode == MlKitException.UNAVAILABLE) ModelState.Reason.NO_NETWORK else ModelState.Reason.OTHER)
        } catch (e: Exception) {
            Log.w(TAG, "Model download failed", e)
            ModelState.Failed(ModelState.Reason.NO_NETWORK)
        }
        if (!report(lm, result)) checkModel() // the language changed meanwhile: tell the state of the new one
    }

    /** Sets the state only if [lm] is still the language in use (a result for the previous language is dropped). */
    private fun report(lm: LanguageModel, state: ModelState): Boolean {
        if (current !== lm) return false
        _state.value = state
        return true
    }

    override suspend fun recognize(strokes: List<Stroke>, preContext: String): String? = candidates(strokes, preContext).firstOrNull()

    override suspend fun candidates(strokes: List<Stroke>, preContext: String): List<String> = withContext(Dispatchers.Default) {
        if (strokes.isEmpty() || _state.value != ModelState.Ready) return@withContext emptyList()
        val bounds = SelectionGeometry.boundsOf(strokes)
        val ink = Ink.builder().apply {
            strokes.sortedBy { it.createdAtMillis }.forEach { stroke ->
                val builder = Ink.Stroke.builder()
                val p = stroke.points
                for (i in 0 until p.size) {
                    builder.addPoint(Ink.Point.create(p.xs[i] - bounds.minX, p.ys[i] - bounds.minY, stroke.createdAtMillis + p.timesMillis[i]))
                }
                addStroke(builder.build())
            }
        }.build()
        val context = RecognitionContext.builder()
            .setPreContext(preContext.takeLast(PRE_CONTEXT_CHARS))
            .setWritingArea(WritingArea(bounds.maxX - bounds.minX, bounds.maxY - bounds.minY))
            .build()
        mutex.withLock {
            val lm = current
            val m = lm.model ?: return@withLock emptyList()
            val client = lm.client ?: DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build())
                .also { lm.client = it }
            val result = runCatching { client.recognize(ink, context).await() }
                .onFailure { Log.w(TAG, "Recognition failed", it) }
                .getOrNull()
            Log.d(
                TAG,
                "recognize strokes=${strokes.size} area=${(bounds.maxX - bounds.minX).toInt()}x${(bounds.maxY - bounds.minY).toInt()} " +
                    "preContext='${preContext.takeLast(PRE_CONTEXT_CHARS)}' candidates=" +
                    result?.candidates?.joinToString { "'${it.text}'(${it.score})" },
            )
            result?.candidates?.map { it.text }?.filter { it.isNotBlank() }.orEmpty()
        }
    }

    private companion object {
        const val TAG = "TrattoRecognition"
        const val PRE_CONTEXT_CHARS = 20
    }
}
