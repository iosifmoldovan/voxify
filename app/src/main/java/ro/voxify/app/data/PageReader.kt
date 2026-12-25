package ro.voxify.app.data

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import ro.voxify.core.OcrLine

/** Recognises printed text on the phone itself; nothing is sent anywhere. */
class PageReader {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Lines in pixels of [picture]. The picture must stay alive until this returns, also after a cancellation. */
    suspend fun read(picture: Bitmap): List<OcrLine> = suspendCancellableCoroutine { waiting ->
        client.process(InputImage.fromBitmap(picture, 0))
            .addOnSuccessListener { found ->
                val lines = found.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                    line.boundingBox?.let { OcrLine(line.text, it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
                }
                if (waiting.isActive) waiting.resume(lines)
            }
            .addOnFailureListener { if (waiting.isActive) waiting.resumeWithException(it) }
    }
}
