package ro.voxify.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import java.io.File
import kotlin.random.Random
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
import ro.voxify.app.tr
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkPicture
import ro.voxify.core.InkPoints
import ro.voxify.core.InkShape
import ro.voxify.core.InkStroke
import ro.voxify.core.InkText
import ro.voxify.core.Pen

enum class SheetPaper(private val ro: String, private val en: String) {
    BLANK("Goală", "Blank"), LINES("Linii", "Lined"), GRID("Pătrățele", "Squared"), DOTS("Puncte", "Dotted");
    val label get() = tr(ro, en)
}

/** Draws ink on the screen and in pictures, just as the Android version does. The canvas is scaled so that a page is [Ink.PAGE] wide. */
class InkPainter(internal val picture: (String) -> File, private val flat: Boolean = false) {
    /** One for work in the background; brushes cannot be shared between threads. */
    fun another() = InkPainter(picture)
    private val pictures = object : LruCache<String, Bitmap>(48 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    private val fill = Paint().apply { isAntiAlias = true }
    private val line = Paint().apply { isAntiAlias = true; mode = PaintMode.STROKE; strokeJoin = PaintStrokeJoin.ROUND }
    private val grain by lazy {
        val noise = Random(7)
        val dots = ByteArray(96 * 96 * 4) { if (it % 4 == 3) (90 + noise.nextInt(150)).toByte() else -1 }
        Image.makeRaster(ImageInfo(96, 96, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), dots, 96 * 4).makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT)
    }

    fun paper(canvas: Canvas, paper: SheetPaper, height: Float) {
        canvas.clear(-1)
        line.blendMode = BlendMode.SRC_OVER; line.color = 0xFFCBD6E2.toInt(); line.strokeWidth = 1.4f
        val step = 44f
        when (paper) {
            SheetPaper.BLANK -> {}
            SheetPaper.LINES -> { var y = 110f; while (y < height - 30) { canvas.drawLine(40f, y, Ink.PAGE - 40, y, line); y += step } }
            SheetPaper.GRID -> {
                var y = 0f; while (y < height) { canvas.drawLine(0f, y, Ink.PAGE, y, line); y += step }
                var x = 0f; while (x < Ink.PAGE) { canvas.drawLine(x, 0f, x, height, line); x += step }
            }
            SheetPaper.DOTS -> { plain(0xFFA9B7C6.toInt()); var y = step; while (y < height) { var x = step; while (x < Ink.PAGE) { canvas.drawCircle(x, y, 2.2f, fill); x += step }; y += step } }
        }
    }
    private fun plain(color: Int) { fill.shader = null; fill.colorFilter = null; fill.color = color }

    /** Markers go under everything else, as if the words had been written over them. */
    fun draw(canvas: Canvas, items: List<InkItem>) {
        for (i in items) if (i is InkPicture) picture(canvas, i)
        for (i in items) if (i is InkStroke && i.pen == Pen.MARKER) stroke(canvas, i)
        for (i in items) when {
            i is InkStroke && i.pen != Pen.MARKER -> stroke(canvas, i)
            i is InkText -> text(canvas, i)
        }
    }

    fun stroke(canvas: Canvas, s: InkStroke) {
        val path = s.drawn as? Path ?: path(s).also { s.drawn = it }
        if (s.pen == Pen.MARKER) {
            line.color = if (flat) s.color else light(s.color); line.blendMode = if (flat) BlendMode.SRC_OVER else BlendMode.MULTIPLY; line.strokeWidth = s.width; line.strokeCap = PaintStrokeCap.SQUARE
            canvas.drawPath(path, line)
        } else {
            if (s.pen == Pen.PENCIL) { fill.color = -1; fill.shader = grain; fill.colorFilter = ColorFilter.makeBlend(s.color, BlendMode.SRC_IN) } else plain(s.color)
            canvas.drawPath(path, fill)
            fill.shader = null; fill.colorFilter = null
        }
    }

    fun text(canvas: Canvas, t: InkText) {
        val layout = t.drawn as? Paragraph ?: layout(t.text, t.size, t.w, t.color, t.quote).also { t.drawn = it }
        if (t.quote) { plain(QUOTE_BAR); canvas.drawRRect(RRect.makeLTRB(t.x, t.y + 4f, t.x + 7f, t.y + t.h - 4, 3f), fill) }
        layout.paint(canvas, t.x + if (t.quote) QUOTE_INDENT else 0f, t.y)
    }

    private fun picture(canvas: Canvas, p: InkPicture) {
        val place = Rect.makeXYWH(p.x, p.y, p.w, p.h)
        val bitmap = pictures.get(p.file) ?: runCatching { BitmapFactory.decodeFile(picture(p.file).path) }.getOrNull()?.also { pictures.put(p.file, it) }
        plain(if (bitmap == null) 0xFFE3E7EA.toInt() else -1)
        if (bitmap == null) canvas.drawRect(place, fill) else canvas.drawImageRect(Image.makeFromBitmap(bitmap.skia), Rect.makeWH(bitmap.width.toFloat(), bitmap.height.toFloat()), place, SamplingMode.MITCHELL, fill, true)
    }

    companion object {
        internal const val QUOTE_BAR = 0xFFF2BC4B.toInt()
        internal const val QUOTE_INDENT = 26f
        private const val MARKER = 120
        private val fonts by lazy { FontCollection().setDefaultFontManager(FontMgr.default) }

        /** What a see-through marker leaves on white paper. */
        private fun light(c: Int): Int {
            fun part(v: Int) = 255 - (255 - v) * MARKER / 255
            return (0xFF shl 24) or (part(c shr 16 and 0xFF) shl 16) or (part(c shr 8 and 0xFF) shl 8) or part(c and 0xFF)
        }

        fun path(s: InkStroke): Path = PathBuilder().apply {
            if (s.pen == Pen.MARKER) {
                val p = InkShape.curve(s.points)
                for (i in 0 until p.size) if (i == 0) moveTo(p.x(0), p.y(0)) else lineTo(p.x(i), p.y(i))
                if (p.size == 1) lineTo(p.x(0) + 0.1f, p.y(0))
                return@apply
            }
            val o = InkShape.outline(s.points, s.width)
            for (i in o.edge.indices step 2) if (i == 0) moveTo(o.edge[0], o.edge[1]) else lineTo(o.edge[i], o.edge[i + 1])
            if (o.edge.isNotEmpty()) closePath()
            for (i in o.dots.indices step 3) addCircle(o.dots[i], o.dots[i + 1], o.dots[i + 2])
        }.detach()

        private fun layout(text: String, size: Float, width: Float, color: Int, quote: Boolean): Paragraph {
            val style = TextStyle().apply {
                this.color = color; fontSize = size; height = 1.35f
                fontFamilies = if (quote) arrayOf("Georgia", "Times New Roman") else arrayOf("Helvetica Neue", "Helvetica")
                if (quote) fontStyle = FontStyle.ITALIC
            }
            return ParagraphBuilder(ParagraphStyle(), fonts).pushStyle(style).addText(text).build().layout((width - if (quote) QUOTE_INDENT else 0f).coerceAtLeast(20f))
        }

        /** Text laid out in a box [width] wide, and as high as it needs. */
        fun box(x: Float, y: Float, width: Float, text: String, color: Int, size: Float, quote: Boolean = false, link: ro.voxify.core.BookLink? = null): InkText {
            val layout = layout(text, size, width, color, quote)
            return InkText(x = x, y = y, w = width, h = layout.height, text = text, color = color, size = size, quote = quote, link = link).also { it.drawn = layout }
        }

        fun live(points: FloatArray, count: Int) = InkPoints(points.copyOf(count))
    }
}
