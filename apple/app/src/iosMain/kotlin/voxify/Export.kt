package ro.voxify.app.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGContextAddArc
import platform.CoreGraphics.CGContextAddLineToPoint
import platform.CoreGraphics.CGContextBeginPath
import platform.CoreGraphics.CGContextClosePath
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextFillPath
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextMoveToPoint
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetAlpha
import platform.CoreGraphics.CGContextSetBlendMode
import platform.CoreGraphics.CGContextSetLineCap
import platform.CoreGraphics.CGContextSetLineJoin
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetRGBStrokeColor
import platform.CoreGraphics.CGContextStrokePath
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGBlendMode
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGPDFPageGetDrawingTransform
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGPDFCropBox
import platform.Foundation.NSAttributedString
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.NSStringDrawingUsesLineFragmentOrigin
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsBeginPDFContextToFile
import platform.UIKit.UIGraphicsBeginPDFPageWithInfo
import platform.UIKit.UIGraphicsEndPDFContext
import platform.UIKit.UIGraphicsGetCurrentContext
import platform.UIKit.UIImage
import platform.UIKit.drawWithRect
import ro.voxify.app.apple.Screen
import ro.voxify.app.tr
import ro.voxify.app.ui.InkPainter
import ro.voxify.app.ui.SheetPaper
import ro.voxify.app.ui.render
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkPicture
import ro.voxify.core.InkShape
import ro.voxify.core.InkStroke
import ro.voxify.core.InkText
import ro.voxify.core.PageBox
import ro.voxify.core.Pen

/** Files made for other programs. They are kept only until the next ones are made. */
object Export {
    class Mark(val boxes: List<PageBox>, val color: Int, val style: MarkStyle, val text: String)

    fun file(context: Context, name: String, extension: String): File {
        val folder = File(context.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        return File(folder, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex(" +"), " ").trim().take(80).ifEmpty { "Voxify" } + ".$extension")
    }

    @Suppress("UNUSED_PARAMETER")
    fun share(context: Context, file: File, type: String) = Screen.show(UIActivityViewController(listOf(NSURL.fileURLWithPath(file.path)), null))

    /** A whole notebook; the lines stay sharp at any size. */
    suspend fun sheetsPdf(context: Context, title: String, sheets: List<Sheet>, painter: InkPainter): File = withContext(Dispatchers.Main) {
        val out = file(context, title, "pdf")
        // A4 in points.
        UIGraphicsBeginPDFContextToFile(out.path, CGRectMake(0.0, 0.0, 595.0, 842.0), null)
        for (sheet in sheets) {
            UIGraphicsBeginPDFPageWithInfo(CGRectMake(0.0, 0.0, 595.0, 842.0), null)
            val c = UIGraphicsGetCurrentContext()!!
            CGContextScaleCTM(c, 595.0 / Ink.PAGE, 595.0 / Ink.PAGE)
            paper(c, SheetPaper.entries.getOrElse(sheet.paper) { SheetPaper.BLANK })
            ink(c, Ink.decode(sheet.ink).orEmpty(), painter)
        }
        UIGraphicsEndPDFContext()
        out
    }

    suspend fun sheetPicture(context: Context, title: String, sheet: Sheet, painter: InkPainter): File = withContext(Dispatchers.Default) {
        file(context, title, "png").also { f -> f.outputStream().use { painter.another().render(sheet, 2000).compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** A copy of a book's PDF with highlights, handwriting and notes on its pages. The book itself is not touched. */
    suspend fun annotated(context: Context, source: File, title: String, marks: List<Mark>, ink: Map<Int, List<InkItem>>, painter: InkPainter): File = withContext(Dispatchers.Main) {
        val out = file(context, tr("$title - cu sublinieri", "$title - with highlights"), "pdf")
        val doc = PdfExtractor.open(source)
        UIGraphicsBeginPDFContextToFile(out.path, CGRectMake(0.0, 0.0, 595.0, 842.0), null)
        for (p in 0 until doc.pageCount.toInt()) {
            val page = doc.pageAtIndex(p.toULong()) ?: continue
            val (w, h) = PdfExtractor.sizeOf(page).let { (a, b) -> a.toDouble() to b.toDouble() }
            UIGraphicsBeginPDFPageWithInfo(CGRectMake(0.0, 0.0, w, h), null)
            val c = UIGraphicsGetCurrentContext()!!
            CGContextSaveGState(c)
            // Pages of a PDF count from below.
            CGContextTranslateCTM(c, 0.0, h); CGContextScaleCTM(c, 1.0, -1.0)
            CGContextConcatCTM(c, CGPDFPageGetDrawingTransform(page.pageRef, kCGPDFCropBox, CGRectMake(0.0, 0.0, w, h), 0, true))
            CGContextDrawPDFPage(c, page.pageRef)
            CGContextRestoreGState(c)
            marks.forEach { m -> m.boxes.filter { it.page == p }.forEach { b ->
                val x = b.left * w; val y = b.top * h; val bw = (b.right - b.left) * w; val bh = (b.bottom - b.top) * h
                CGContextSaveGState(c)
                fill(c, m.color)
                if (m.style == MarkStyle.MARKER) { CGContextSetAlpha(c, 0.45); CGContextSetBlendMode(c, CGBlendMode.kCGBlendModeMultiply) }
                CGContextFillRect(c, when (m.style) { MarkStyle.MARKER -> CGRectMake(x, y, bw, bh); MarkStyle.UNDERLINE -> CGRectMake(x, y + bh * 0.92, bw, bh * 0.08); MarkStyle.STRIKE -> CGRectMake(x, y + bh * 0.5, bw, bh * 0.08) })
                CGContextRestoreGState(c)
            } }
            // What was noted about a passage stands small in the margin beside it.
            marks.filter { m -> m.text.isNotBlank() && m.boxes.firstOrNull()?.page == p }.forEach { m -> m.boxes.first().let { b -> text(m.text, 0xFF7A5200.toInt(), 6.0, false, w * 0.012, b.top * h, (b.left * w - w * 0.02).coerceAtLeast(w * 0.1), h * 0.2) } }
            ink[p]?.let { CGContextScaleCTM(c, w / Ink.PAGE, w / Ink.PAGE); ink(c, it, painter) }
        }
        UIGraphicsEndPDFContext()
        out
    }

    private fun part(c: Int, shift: Int) = (c shr shift and 0xFF) / 255.0
    private fun fill(c: CGContextRef, color: Int) = CGContextSetRGBFillColor(c, part(color, 16), part(color, 8), part(color, 0), 1.0)

    private fun paper(c: CGContextRef, paper: SheetPaper) {
        val high = Notebooks.SHEET_HEIGHT.toDouble(); val wide = Ink.PAGE.toDouble(); val step = 44.0
        fill(c, 0xFFCBD6E2.toInt())
        when (paper) {
            SheetPaper.BLANK -> {}
            SheetPaper.LINES -> { var y = 110.0; while (y < high - 30) { CGContextFillRect(c, CGRectMake(40.0, y, wide - 80, 1.4)); y += step } }
            SheetPaper.GRID -> { var y = 0.0; while (y < high) { CGContextFillRect(c, CGRectMake(0.0, y, wide, 1.4)); y += step }; var x = 0.0; while (x < wide) { CGContextFillRect(c, CGRectMake(x, 0.0, 1.4, high)); x += step } }
            SheetPaper.DOTS -> { var y = step; while (y < high) { var x = step; while (x < wide) { CGContextFillRect(c, CGRectMake(x - 2, y - 2, 4.0, 4.0)); x += step }; y += step } }
        }
    }

    private fun ink(c: CGContextRef, items: List<InkItem>, painter: InkPainter) {
        items.filterIsInstance<InkPicture>().forEach { p -> UIImage.imageWithContentsOfFile(painter.picture(p.file).path)?.drawInRect(CGRectMake(p.x.toDouble(), p.y.toDouble(), p.w.toDouble(), p.h.toDouble())) }
        items.filterIsInstance<InkStroke>().sortedBy { it.pen != Pen.MARKER }.forEach { s ->
            CGContextSaveGState(c)
            CGContextBeginPath(c)
            if (s.pen == Pen.MARKER) {
                val p = InkShape.curve(s.points)
                CGContextSetAlpha(c, 0.45); CGContextSetBlendMode(c, CGBlendMode.kCGBlendModeMultiply)
                CGContextSetRGBStrokeColor(c, part(s.color, 16), part(s.color, 8), part(s.color, 0), 1.0)
                CGContextSetLineWidth(c, s.width.toDouble()); CGContextSetLineCap(c, CGLineCap.kCGLineCapSquare); CGContextSetLineJoin(c, CGLineJoin.kCGLineJoinRound)
                for (i in 0 until p.size) if (i == 0) CGContextMoveToPoint(c, p.x(0).toDouble(), p.y(0).toDouble()) else CGContextAddLineToPoint(c, p.x(i).toDouble(), p.y(i).toDouble())
                CGContextStrokePath(c)
            } else {
                val o = InkShape.outline(s.points, s.width)
                fill(c, s.color)
                for (i in o.edge.indices step 2) if (i == 0) CGContextMoveToPoint(c, o.edge[0].toDouble(), o.edge[1].toDouble()) else CGContextAddLineToPoint(c, o.edge[i].toDouble(), o.edge[i + 1].toDouble())
                if (o.edge.isNotEmpty()) CGContextClosePath(c)
                for (i in o.dots.indices step 3) { CGContextMoveToPoint(c, o.dots[i].toDouble() + o.dots[i + 2], o.dots[i + 1].toDouble()); CGContextAddArc(c, o.dots[i].toDouble(), o.dots[i + 1].toDouble(), o.dots[i + 2].toDouble(), 0.0, 6.2832, 0) }
                CGContextFillPath(c)
            }
            CGContextRestoreGState(c)
        }
        items.filterIsInstance<InkText>().forEach { t ->
            if (t.quote) { fill(c, InkPainter.QUOTE_BAR); CGContextFillRect(c, CGRectMake(t.x.toDouble(), t.y + 4.0, 7.0, t.h - 8.0)) }
            val indent = if (t.quote) InkPainter.QUOTE_INDENT else 0f
            text(t.text, t.color, t.size.toDouble(), t.quote, (t.x + indent).toDouble(), t.y.toDouble(), (t.w - indent).toDouble(), t.h * 1.5)
        }
    }

    private fun text(s: String, color: Int, size: Double, quote: Boolean, x: Double, y: Double, w: Double, h: Double) {
        val font = (if (quote) UIFont.fontWithName("Georgia-Italic", size) else null) ?: UIFont.systemFontOfSize(size)
        NSAttributedString.create(string = s, attributes = mapOf<Any?, Any>(NSFontAttributeName to font, NSForegroundColorAttributeName to UIColor(red = part(color, 16), green = part(color, 8), blue = part(color, 0), alpha = 1.0)))
            .drawWithRect(CGRectMake(x, y, w, h), NSStringDrawingUsesLineFragmentOrigin, null)
    }
}
