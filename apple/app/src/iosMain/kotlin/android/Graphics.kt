@file:Suppress("unused", "UNUSED_PARAMETER")

package android.graphics

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

typealias Canvas = org.jetbrains.skia.Canvas

/** A picture in memory, held by Skia, which draws the whole app. */
class Bitmap(val skia: org.jetbrains.skia.Bitmap) {
    val width get() = skia.width
    val height get() = skia.height
    val byteCount get() = width * height * 4
    fun getPixel(x: Int, y: Int): Int = skia.getColor(x, y)
    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val raw = skia.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL), w * 4, x, y) ?: return
        for (row in 0 until h) for (col in 0 until w) { val i = (row * w + col) * 4; out[offset + row * stride + col] = (raw[i].toInt() and 0xFF) or (raw[i + 1].toInt() and 0xFF shl 8) or (raw[i + 2].toInt() and 0xFF shl 16) or (raw[i + 3].toInt() shl 24) }
    }
    fun eraseColor(color: Int) = skia.erase(color)
    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val data = Image.makeFromBitmap(skia).encodeToData(if (format == CompressFormat.PNG) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, quality) ?: return false
        out.write(data.bytes)
        return true
    }

    enum class Config { ARGB_8888 }
    enum class CompressFormat { JPEG, PNG }

    companion object {
        fun createBitmap(width: Int, height: Int, config: Config) = Bitmap(org.jetbrains.skia.Bitmap().apply { allocN32Pixels(width, height); erase(0) })
        fun createBitmap(from: Bitmap, x: Int, y: Int, width: Int, height: Int) = cut(from, Rect.makeXYWH(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat()), width, height)
        /** Pictures are turned upright when they are chosen, so there is nothing left to do here. */
        fun createBitmap(from: Bitmap, x: Int, y: Int, width: Int, height: Int, m: Matrix?, filter: Boolean) = createBitmap(from, x, y, width, height)
        fun createScaledBitmap(from: Bitmap?, width: Int, height: Int, filter: Boolean) = cut(from!!, Rect.makeWH(from.width.toFloat(), from.height.toFloat()), width, height)
        internal fun cut(from: Bitmap, part: Rect, width: Int, height: Int) = cut(Image.makeFromBitmap(from.skia), part, width, height)
        internal fun cut(from: Image, part: Rect, width: Int, height: Int) = createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Config.ARGB_8888).also {
            Canvas(it.skia).drawImageRect(from, part, Rect.makeWH(it.width.toFloat(), it.height.toFloat()), SamplingMode.MITCHELL, null, true)
        }
    }
}
fun Canvas(on: Bitmap) = Canvas(on.skia)

class Matrix { fun postRotate(degrees: Float) {} }

object BitmapFactory {
    class Options { var inJustDecodeBounds = false; var inSampleSize = 1; var outWidth = 0; var outHeight = 0 }
    fun decodeByteArray(b: ByteArray, off: Int, len: Int, o: Options? = null): Bitmap? {
        val image = runCatching { Image.makeFromEncoded(b.copyOfRange(off, off + len)) }.getOrNull() ?: return null
        if (o != null) { o.outWidth = image.width; o.outHeight = image.height; if (o.inJustDecodeBounds) return null }
        val by = (o?.inSampleSize ?: 1).coerceAtLeast(1)
        return Bitmap.cut(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), image.width / by, image.height / by)
    }
    fun decodeFile(path: String, o: Options? = null): Bitmap? = File(path).takeIf { it.exists() }?.readBytes()?.let { decodeByteArray(it, 0, it.size, o) }
    fun decodeStream(s: InputStream, padding: Any?, o: Options? = null): Bitmap? = s.readBytes().let { decodeByteArray(it, 0, it.size, o) }
}

object Color {
    const val WHITE = -1; const val BLACK = 0xFF000000.toInt()
    fun colorToHSV(c: Int, hsv: FloatArray) {
        val r = (c shr 16 and 0xFF) / 255f; val g = (c shr 8 and 0xFF) / 255f; val b = (c and 0xFF) / 255f
        val most = maxOf(r, g, b); val span = most - minOf(r, g, b)
        hsv[0] = (if (span == 0f) 0f else when (most) { r -> 60 * (((g - b) / span) % 6); g -> 60 * ((b - r) / span + 2); else -> 60 * ((r - g) / span + 4) }).let { if (it < 0) it + 360 else it }
        hsv[1] = if (most == 0f) 0f else span / most
        hsv[2] = most
    }
}
