package ro.voxify.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ro.voxify.app.tr
import ro.voxify.app.ui.InkPainter
import ro.voxify.app.ui.SheetPaper
import ro.voxify.app.ui.render
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkShape
import ro.voxify.core.InkStroke
import ro.voxify.core.PageBox
import ro.voxify.core.Pen

/** Files made for other programs. They are kept only until the next ones are made. */
object Export {
    class Mark(val boxes: List<PageBox>, val color: Int, val style: MarkStyle, val text: String)

    fun file(context: Context, name: String, extension: String): File {
        val folder = File(context.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        return File(folder, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex(" +"), " ").trim().take(80).ifEmpty { "Voxify" } + ".$extension")
    }

    fun share(context: Context, file: File, type: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        try { context.startActivity(Intent.createChooser(send, tr("Trimite", "Share")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
    }

    /** A whole notebook; the lines stay sharp at any size. */
    suspend fun sheetsPdf(context: Context, title: String, sheets: List<Sheet>, painter: InkPainter): File = withContext(Dispatchers.IO) {
        val out = file(context, title, "pdf")
        val pdf = PdfDocument()
        try {
            // A4 in points.
            sheets.forEachIndexed { i, sheet ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
                val scale = 595f / Ink.PAGE
                page.canvas.scale(scale, scale)
                // The screen's painter keeps its brushes to itself, so that a page being drawn meanwhile is not disturbed.
                painter.another().run { paper(page.canvas, SheetPaper.entries.getOrElse(sheet.paper) { SheetPaper.BLANK }, Notebooks.SHEET_HEIGHT); draw(page.canvas, Ink.decode(sheet.ink).orEmpty().map { it.renamed(it.id) }) }
                pdf.finishPage(page)
            }
            out.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        out
    }

    suspend fun sheetPicture(context: Context, title: String, sheet: Sheet, painter: InkPainter): File = withContext(Dispatchers.IO) {
        file(context, title, "png").also { f -> f.outputStream().use { painter.another().render(sheet, 2000).compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** A copy of a book's PDF with highlights, handwriting and notes on its pages. The book itself is not touched. */
    suspend fun annotated(context: Context, source: File, title: String, marks: List<Mark>, ink: Map<Int, List<InkItem>>, painter: InkPainter): File = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context)
        val out = file(context, tr("$title - cu sublinieri", "$title - with highlights"), "pdf")
        PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            val byPage = HashMap<Int, MutableList<Pair<PageBox, Mark>>>()
            marks.forEach { m -> m.boxes.forEach { byPage.getOrPut(it.page) { ArrayList() } += it to m } }
            for (p in (byPage.keys + ink.keys).filter { it < doc.numberOfPages }.sorted()) {
                val page = doc.getPage(p)
                val box = page.cropBox
                val turned = page.rotation % 180 != 0
                val w = if (turned) box.height else box.width
                val h = if (turned) box.width else box.height
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { s ->
                    s.transform(upright(page, box))
                    val see = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.45f; strokingAlphaConstant = 0.45f; blendMode = BlendMode.MULTIPLY }
                    val solid = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 1f; strokingAlphaConstant = 1f; blendMode = BlendMode.NORMAL }
                    byPage[p].orEmpty().forEach { (b, m) ->
                        val x = b.left * w; val bw = (b.right - b.left) * w; val y = h - b.bottom * h; val bh = (b.bottom - b.top) * h
                        s.setNonStrokingColor(red(m.color), green(m.color), blue(m.color))
                        s.setGraphicsStateParameters(if (m.style == MarkStyle.MARKER) see else solid)
                        when (m.style) { MarkStyle.MARKER -> s.addRect(x, y, bw, bh); MarkStyle.UNDERLINE -> s.addRect(x, y, bw, bh * 0.08f); MarkStyle.STRIKE -> s.addRect(x, y + bh * 0.42f, bw, bh * 0.08f) }
                        s.fill()
                    }
                    val scale = w / Ink.PAGE
                    val items = ink[p].orEmpty()
                    fun x(v: Float) = v * scale
                    fun y(v: Float) = h - v * scale
                    items.filterIsInstance<InkStroke>().sortedBy { it.pen != Pen.MARKER }.forEach { stroke ->
                        s.setNonStrokingColor(red(stroke.color), green(stroke.color), blue(stroke.color)); s.setStrokingColor(red(stroke.color), green(stroke.color), blue(stroke.color))
                        s.setGraphicsStateParameters(if (stroke.pen == Pen.MARKER) see else solid)
                        if (stroke.pen == Pen.MARKER) {
                            val c = InkShape.curve(stroke.points)
                            s.setLineWidth(stroke.width * scale); s.setLineCapStyle(2); s.setLineJoinStyle(1)
                            for (i in 0 until c.size) if (i == 0) s.moveTo(x(c.x(0)), y(c.y(0))) else s.lineTo(x(c.x(i)), y(c.y(i)))
                            if (c.size == 1) s.lineTo(x(c.x(0)) + 0.1f, y(c.y(0)))
                            s.stroke()
                        } else {
                            val o = InkShape.outline(stroke.points, stroke.width)
                            for (i in o.edge.indices step 2) if (i == 0) s.moveTo(x(o.edge[0]), y(o.edge[1])) else s.lineTo(x(o.edge[i]), y(o.edge[i + 1]))
                            if (o.edge.isNotEmpty()) s.closePath()
                            for (i in o.dots.indices step 3) s.circle(x(o.dots[i]), y(o.dots[i + 1]), o.dots[i + 2] * scale)
                            s.fill()
                        }
                    }
                    val rest = items.filter { it !is InkStroke }
                    if (rest.isNotEmpty()) {
                        val wide = 1600
                        val picture = Bitmap.createBitmap(wide, (wide * h / w).toInt().coerceIn(1, 6000), Bitmap.Config.ARGB_8888)
                        Canvas(picture).apply { scale(wide / Ink.PAGE, wide / Ink.PAGE); painter.another().draw(this, rest.map { it.renamed(it.id) }) }
                        s.setGraphicsStateParameters(solid)
                        s.drawImage(LosslessFactory.createFromImage(doc, picture), 0f, 0f, w, h)
                    }
                }
                byPage[p].orEmpty().distinctBy { it.second }.filter { it.second.text.isNotBlank() && !turned }.forEach { (b, m) ->
                    page.annotations = page.annotations + PDAnnotationText().apply {
                        contents = m.text
                        rectangle = PDRectangle(box.lowerLeftX + (b.left * w - 16).coerceAtLeast(0f), box.lowerLeftY + h - b.top * h - 14, 14f, 14f)
                    }
                }
            }
            doc.save(out)
        }
        out
    }

    /** From the page as it is seen, its lower left corner at zero, to the page as it is stored. */
    private fun upright(page: PDPage, box: PDRectangle): Matrix = when ((page.rotation % 360 + 360) % 360) {
        90 -> Matrix(0f, 1f, -1f, 0f, box.upperRightX, box.lowerLeftY)
        180 -> Matrix(-1f, 0f, 0f, -1f, box.upperRightX, box.upperRightY)
        270 -> Matrix(0f, -1f, 1f, 0f, box.lowerLeftX, box.upperRightY)
        else -> Matrix(1f, 0f, 0f, 1f, box.lowerLeftX, box.lowerLeftY)
    }

    private fun PDPageContentStream.circle(x: Float, y: Float, r: Float) {
        val k = r * 0.5523f
        // Turns the same way as the edge of the stroke once the page is upside up.
        moveTo(x - r, y)
        curveTo(x - r, y + k, x - k, y + r, x, y + r)
        curveTo(x + k, y + r, x + r, y + k, x + r, y)
        curveTo(x + r, y - k, x + k, y - r, x, y - r)
        curveTo(x - k, y - r, x - r, y - k, x - r, y)
        closePath()
    }

    private fun red(c: Int) = (c shr 16 and 0xff) / 255f
    private fun green(c: Int) = (c shr 8 and 0xff) / 255f
    private fun blue(c: Int) = (c and 0xff) / 255f
}
