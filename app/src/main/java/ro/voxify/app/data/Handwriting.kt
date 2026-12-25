package ro.voxify.app.data

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink as DigitalInk
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import ro.voxify.core.InkLines
import ro.voxify.core.InkStroke

/** Reads handwriting on the phone itself. The model for a language is downloaded once, about 20 MB. */
class Handwriting(private val tag: String = "ro") {
    private val model by lazy { DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)?.let { DigitalInkRecognitionModel.builder(it).build() } }
    private val reader by lazy { model?.let { DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(it).build()) } }
    private var ready = false

    suspend fun isReady(): Boolean = ready || runCatching { model?.let { RemoteModelManager.getInstance().isModelDownloaded(it).result() } == true }.getOrDefault(false).also { ready = it }

    suspend fun download(): Boolean = runCatching { RemoteModelManager.getInstance().download(model!!, DownloadConditions.Builder().build()).result() }.isSuccess && isReady()

    /** The words of [strokes], line by line, or null when they cannot be read. */
    suspend fun read(strokes: List<InkStroke>): String? = runCatching {
        val client = reader ?: return null
        var before = ""
        InkLines.of(strokes).map { line ->
            val left = line.minOf { it.bounds.left }; val top = line.minOf { it.bounds.top }
            val ink = DigitalInk.builder().apply {
                line.forEach { s -> addStroke(DigitalInk.Stroke.builder().apply { for (i in 0 until s.points.size) addPoint(DigitalInk.Point.create(s.points.x(i) - left, s.points.y(i) - top)) }.build()) }
            }.build()
            val around = RecognitionContext.builder().setPreContext(before.takeLast(20))
                .setWritingArea(WritingArea((line.maxOf { it.bounds.right } - left).coerceAtLeast(1f), (line.maxOf { it.bounds.bottom } - top).coerceAtLeast(1f))).build()
            client.recognize(ink, around).result().candidates.firstOrNull()?.text.orEmpty().also { before = it }
        }.filter { it.isNotBlank() }.joinToString("\n")
    }.getOrNull()
}

internal suspend fun <T> Task<T>.result(): T = suspendCancellableCoroutine { go ->
    addOnSuccessListener { go.resume(it) }
    addOnFailureListener { go.resumeWithException(it) }
    addOnCanceledListener { go.cancel() }
}
