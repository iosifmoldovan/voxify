package ro.voxify.app.data

import android.content.Bookmarks
import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import java.io.File
import kotlinx.cinterop.useContents
import okhttp3.toBytes
import okhttp3.toData
import platform.AVFoundation.metadataItemsFromArray
import platform.AVFoundation.AVMetadataCommonIdentifierAlbumName
import platform.AVFoundation.AVMetadataCommonIdentifierArtist
import platform.AVFoundation.AVMetadataCommonIdentifierArtwork
import platform.AVFoundation.AVMetadataCommonIdentifierTitle
import platform.AVFoundation.AVMetadataItem
import platform.AVFoundation.AVMetadataIdentifierID3MetadataPartOfASet
import platform.AVFoundation.AVMetadataIdentifierID3MetadataTrackNumber
import platform.AVFoundation.AVMetadataIdentifieriTunesMetadataDiscNumber
import platform.AVFoundation.AVMetadataIdentifieriTunesMetadataTrackNumber
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.dataValue
import platform.AVFoundation.duration
import platform.AVFoundation.metadata
import platform.AVFoundation.stringValue
import platform.CoreMedia.CMTimeGetSeconds
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate
import ro.voxify.app.ui.InkPainter
import ro.voxify.core.InkLines
import ro.voxify.core.InkStroke
import ro.voxify.core.OcrLine

/** Keeps the order in which its entries were used and drops the one unused for longest, as the map of that name in Java does. */
internal open class LinkedHashMap<K, V>(@Suppress("UNUSED_PARAMETER") size: Int, @Suppress("UNUSED_PARAMETER") load: Float, @Suppress("UNUSED_PARAMETER") byUse: Boolean) {
    private val map = kotlin.collections.LinkedHashMap<K, V>()
    val size get() = map.size
    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = false
    operator fun get(key: K): V? = map.remove(key)?.also { map[key] = it }
    operator fun set(key: K, value: V) { map.remove(key); map[key] = value; val first = map.entries.first(); if (removeEldestEntry(first)) map.remove(first.key) }
    fun remove(key: K) = map.remove(key)
    fun clear() = map.clear()
}

class AudioTags(
    val title: String? = null, val album: String? = null, val author: String? = null,
    val disc: Int = 0, val track: Int = 0, val durationMs: Long = 0, val cover: ByteArray? = null,
)

/** What a recording says about itself. */
fun interface AudioProbe { fun read(uri: Uri): AudioTags }

class PhoneAudioProbe(@Suppress("UNUSED_PARAMETER") context: Context) : AudioProbe {
    override fun read(uri: Uri): AudioTags {
        val url = Bookmarks.resolve(uri) ?: return AudioTags()
        val outside = url.startAccessingSecurityScopedResource()
        try {
            val asset = AVURLAsset(url, mapOf<Any?, Any>(AVURLAssetPreferPreciseDurationAndTimingKey to true))
            val all = asset.metadata.filterIsInstance<AVMetadataItem>()
            fun item(vararg ids: String?) = ids.firstNotNullOfOrNull { id -> all.firstOrNull { it.identifier == id } }
            fun common(id: String?) = AVMetadataItem.metadataItemsFromArray(all, filteredByIdentifier = id).filterIsInstance<AVMetadataItem>().firstOrNull()
            // "3/20" is the third of twenty; iTunes keeps it as four small numbers.
            fun number(i: AVMetadataItem?) = i?.stringValue?.takeWhile { it.isDigit() }?.toIntOrNull() ?: i?.dataValue?.toBytes()?.getOrNull(3)?.toInt() ?: 0
            fun text(i: AVMetadataItem?) = i?.stringValue?.trim()?.takeIf { it.isNotEmpty() }
            return AudioTags(
                title = text(common(AVMetadataCommonIdentifierTitle)), album = text(common(AVMetadataCommonIdentifierAlbumName)), author = text(common(AVMetadataCommonIdentifierArtist)),
                disc = number(item(AVMetadataIdentifierID3MetadataPartOfASet, AVMetadataIdentifieriTunesMetadataDiscNumber)), track = number(item(AVMetadataIdentifierID3MetadataTrackNumber, AVMetadataIdentifieriTunesMetadataTrackNumber)),
                durationMs = (CMTimeGetSeconds(asset.duration) * 1000).let { if (it.isNaN()) 0 else it.toLong() }, cover = common(AVMetadataCommonIdentifierArtwork)?.dataValue?.toBytes(),
            )
        } finally { if (outside) url.stopAccessingSecurityScopedResource() }
    }
}

private var told: List<String>? = null

/** Finds text in a picture with the reading eye of the system. */
internal fun readPicture(png: ByteArray, width: Int, height: Int): List<OcrLine> {
    val request = VNRecognizeTextRequest().apply {
        recognitionLevel = VNRequestTextRecognitionLevelAccurate
        // Where the system knows no Romanian, its letters are still read, but no word is guessed.
        val known = runCatching { supportedRecognitionLanguagesAndReturnError(null) }.getOrNull().orEmpty().map { it.toString() }
        if (known != told) { told = known; platform.Foundation.NSLog("Voxify reads pictures in: ${known.joinToString()}") }
        val wanted = listOf("ro-RO", "en-US").filter { it in known }
        if (wanted.isNotEmpty()) recognitionLanguages = wanted
        usesLanguageCorrection = "ro-RO" in wanted
    }
    VNImageRequestHandler(data = png.toData(), options = emptyMap<Any?, Any>()).performRequests(listOf(request), null)
    return request.results.orEmpty().filterIsInstance<VNRecognizedTextObservation>().mapNotNull { o ->
        val text = (o.topCandidates(1u).firstOrNull() as? VNRecognizedText)?.string?.replace('ã', 'ă')?.replace('Ã', 'Ă') ?: return@mapNotNull null
        o.boundingBox.useContents { OcrLine(text, (origin.x * width).toFloat(), ((1 - origin.y - size.height) * height).toFloat(), ((origin.x + size.width) * width).toFloat(), ((1 - origin.y) * height).toFloat()) }
    }
}
internal fun Bitmap.png(): ByteArray = java.io.ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

/** Recognises printed text on the device itself; nothing is sent anywhere. */
class PageReader { fun read(picture: Bitmap): List<OcrLine> = readPicture(picture.png(), picture.width, picture.height) }

/** Reads handwriting on the device itself. Nothing has to be downloaded for it. */
class Handwriting {
    fun isReady() = true
    fun download() = true
    /** The words of [strokes], line by line, or null when they cannot be read. */
    suspend fun read(strokes: List<InkStroke>): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        runCatching {
            val painter = InkPainter({ File("") }, flat = true)
            InkLines.of(strokes).map { line ->
                val left = line.minOf { it.bounds.left } - 20; val top = line.minOf { it.bounds.top } - 20
                val wide = line.maxOf { it.bounds.right } + 20 - left; val high = line.maxOf { it.bounds.bottom } + 20 - top
                val scale = (120f / high).coerceIn(1f, 3f)
                val picture = Bitmap.createBitmap((wide * scale).toInt(), (high * scale).toInt(), Bitmap.Config.ARGB_8888)
                picture.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(picture).apply { scale(scale, scale); translate(-left, -top); line.forEach { painter.stroke(this, it.copy(color = android.graphics.Color.BLACK, pen = ro.voxify.core.Pen.PEN)) } }
                readPicture(picture.png(), picture.width, picture.height).sortedBy { it.left }.joinToString(" ") { it.text }
            }.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }
        }.getOrNull()
    }
}

/** Apple translates no Romanian, so passages are translated on a page of the web instead, see [ro.voxify.app.ui.WordSheet]. */
class Translator
