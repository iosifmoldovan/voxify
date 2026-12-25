package ro.voxify.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import java.io.File
import kotlin.random.Random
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

/** Draws ink on the screen, in pictures and in PDF files alike. The canvas is scaled so that a page is [Ink.PAGE] wide. */
class InkPainter(private val picture: (String) -> File, private val flat: Boolean = false) {
    /** One for work in the background; brushes cannot be shared between threads. Files know no blending, so its marker is see-through. */
    fun another() = InkPainter(picture, flat = true)
    private val pictures = object : LruCache<String, Bitmap>(48 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val multiply = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    private val grain by lazy {
        val noise = Random(7)
        val dots = IntArray(96 * 96) { Color.argb(90 + noise.nextInt(150), 255, 255, 255) }
        BitmapShader(Bitmap.createBitmap(dots, 96, 96, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun paper(canvas: Canvas, paper: SheetPaper, height: Float) {
        canvas.drawColor(Color.WHITE)
        line.xfermode = null; line.shader = null; line.color = 0xFFCBD6E2.toInt(); line.strokeWidth = 1.4f
        val step = 44f
        when (paper) {
            SheetPaper.BLANK -> {}
            SheetPaper.LINES -> { var y = 110f; while (y < height - 30) { canvas.drawLine(40f, y, Ink.PAGE - 40, y, line); y += step } }
            SheetPaper.GRID -> {
                var y = 0f; while (y < height) { canvas.drawLine(0f, y, Ink.PAGE, y, line); y += step }
                var x = 0f; while (x < Ink.PAGE) { canvas.drawLine(x, 0f, x, height, line); x += step }
            }
            SheetPaper.DOTS -> {
                fill.xfermode = null; fill.shader = null; fill.colorFilter = null; fill.color = 0xFFA9B7C6.toInt()
                var y = step; while (y < height) { var x = step; while (x < Ink.PAGE) { canvas.drawCircle(x, y, 2.2f, fill); x += step }; y += step }
            }
        }
    }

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
        if (canvas.quickReject(s.bounds.left, s.bounds.top, s.bounds.right + 1, s.bounds.bottom + 1)) return
        val path = s.drawn as? Path ?: path(s).also { s.drawn = it }
        if (s.pen == Pen.MARKER) {
            line.shader = null; line.color = if (flat) s.color else light(s.color); line.alpha = if (flat) MARKER else 255; line.xfermode = if (flat) null else multiply; line.strokeWidth = s.width; line.strokeCap = Paint.Cap.SQUARE
            canvas.drawPath(path, line)
        } else {
            fill.xfermode = null
            if (s.pen == Pen.PENCIL) { fill.color = Color.WHITE; fill.shader = grain; fill.colorFilter = PorterDuffColorFilter(s.color, PorterDuff.Mode.SRC_IN) }
            else { fill.shader = null; fill.colorFilter = null; fill.color = s.color }
            canvas.drawPath(path, fill)
            fill.shader = null; fill.colorFilter = null
        }
    }

    fun text(canvas: Canvas, t: InkText) {
        val layout = t.drawn as? StaticLayout ?: layout(t.text, t.size, t.w, t.color, t.quote).also { t.drawn = it }
        canvas.save()
        canvas.translate(t.x, t.y)
        if (t.quote) { fill.shader = null; fill.colorFilter = null; fill.xfermode = null; fill.color = QUOTE_BAR; canvas.drawRoundRect(0f, 4f, 7f, t.h - 4, 3f, 3f, fill); canvas.translate(QUOTE_INDENT, 0f) }
        layout.draw(canvas)
        canvas.restore()
    }

    private fun picture(canvas: Canvas, p: InkPicture) {
        val place = RectF(p.x, p.y, p.x + p.w, p.y + p.h)
        if (canvas.quickReject(place.left, place.top, place.right, place.bottom)) return
        val bitmap = pictures.get(p.file) ?: runCatching { BitmapFactory.decodeFile(picture(p.file).path) }.getOrNull()?.also { pictures.put(p.file, it) }
        fill.shader = null; fill.colorFilter = null; fill.xfermode = null; fill.color = if (bitmap == null) 0xFFE3E7EA.toInt() else Color.WHITE
        if (bitmap == null) canvas.drawRect(place, fill) else canvas.drawBitmap(bitmap, null, place, fill)
    }

    companion object {
        private const val QUOTE_BAR = 0xFFF2BC4B.toInt()
        private const val QUOTE_INDENT = 26f
        private const val MARKER = 120

        /** What a see-through marker leaves on white paper. Android multiplies colours without regard to how see-through they are. */
        private fun light(c: Int): Int {
            fun part(v: Int) = 255 - (255 - v) * MARKER / 255
            return Color.rgb(part(Color.red(c)), part(Color.green(c)), part(Color.blue(c)))
        }

        fun path(s: InkStroke): Path = Path().apply {
            if (s.pen == Pen.MARKER) {
                val p = InkShape.curve(s.points)
                for (i in 0 until p.size) if (i == 0) moveTo(p.x(0), p.y(0)) else lineTo(p.x(i), p.y(i))
                if (p.size == 1) lineTo(p.x(0) + 0.1f, p.y(0))
                return@apply
            }
            val o = InkShape.outline(s.points, s.width)
            for (i in o.edge.indices step 2) if (i == 0) moveTo(o.edge[0], o.edge[1]) else lineTo(o.edge[i], o.edge[i + 1])
            if (o.edge.isNotEmpty()) close()
            for (i in o.dots.indices step 3) addCircle(o.dots[i], o.dots[i + 1], o.dots[i + 2], Path.Direction.CW)
        }

        private fun layout(text: String, size: Float, width: Float, color: Int, quote: Boolean): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; if (quote) typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC) }
            val room = (width - if (quote) QUOTE_INDENT else 0f).toInt().coerceAtLeast(20)
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, room).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.2f).build()
        }

        /** Text laid out in a box [width] wide, and as high as it needs. */
        fun box(x: Float, y: Float, width: Float, text: String, color: Int, size: Float, quote: Boolean = false, link: ro.voxify.core.BookLink? = null): InkText {
            val layout = layout(text, size, width, color, quote)
            return InkText(x = x, y = y, w = width, h = layout.height.toFloat(), text = text, color = color, size = size, quote = quote, link = link).also { it.drawn = layout }
        }

        fun live(points: FloatArray, count: Int) = InkPoints(points.copyOf(count))
    }
}
