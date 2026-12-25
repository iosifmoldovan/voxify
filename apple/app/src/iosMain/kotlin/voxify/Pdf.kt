package ro.voxify.app.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.Foundation.attribute
import platform.Foundation.length
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGPDFDictionaryGetCount
import platform.CoreGraphics.CGPDFDictionaryGetDictionary
import platform.CoreGraphics.CGPDFDictionaryRefVar
import platform.CoreGraphics.CGPDFPageGetDictionary
import platform.CoreGraphics.CGPDFPageGetDrawingTransform
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGInterpolationHigh
import platform.CoreGraphics.kCGPDFCropBox
import platform.Foundation.NSURL
import platform.PDFKit.PDFDocument
import platform.PDFKit.PDFDocumentAuthorAttribute
import platform.PDFKit.PDFDocumentTitleAttribute
import platform.PDFKit.PDFOutline
import platform.PDFKit.PDFPage
import platform.PDFKit.kPDFDisplayBoxCropBox
import platform.UIKit.NSFontAttributeName
import platform.UIKit.UIFont
import platform.UIKit.UIFontDescriptorTraitBold
import ro.voxify.core.PdfLine
import ro.voxify.core.PdfOutlineItem
import ro.voxify.core.PdfPage

/** [pictures] are pages without text that hold a picture, which may be the picture of a text. */
class RawPdf(val pages: List<PdfPage>, val outline: List<PdfOutlineItem>, val title: String, val author: String, val pictures: List<Int>)

/** The printed lines of a PDF, one page at a time. */
class PdfLines(@Suppress("UNUSED_PARAMETER") context: Context, file: File) : AutoCloseable {
    class Doc internal constructor(internal val pdf: PDFDocument) { val numberOfPages get() = pdf.pageCount.toInt() }
    val doc = Doc(PdfExtractor.open(file))

    private class Glyph(val c: Char, val left: Float, val right: Float, val base: Float, val size: Float, val bold: Boolean)

    fun page(i: Int): PdfPage {
        val page = doc.pdf.pageAtIndex(i.toULong()) ?: return PdfPage(595f, 842f, emptyList())
        val (width, height) = PdfExtractor.sizeOf(page)
        val lines = try { linesOf(page, height) } catch (_: Exception) { emptyList() }
        return PdfPage(width, height, lines)
    }

    /** From the page as it is stored to the page as it is seen, with zero in its upper left corner. */
    private fun linesOf(page: PDFPage, height: Float): List<PdfLine> {
        val text = page.string ?: return emptyList()
        val styled = page.attributedString
        val box = page.boundsForBox(kPDFDisplayBoxCropBox).useContents { floatArrayOf(origin.x.toFloat(), origin.y.toFloat(), size.width.toFloat(), size.height.toFloat()) }
        val turn = ((page.rotation.toInt() % 360) + 360) % 360
        val out = ArrayList<PdfLine>()
        val line = ArrayList<Glyph?>()
        var font: UIFont? = null
        var until = -1
        var bold = false
        for (n in text.indices) {
            val c = text[n]
            if (c == '\n' || c == '\r' || c == '\u2028') { flush(line, out); continue }
            if (n > until && styled != null && n < styled.length.toInt()) kotlinx.cinterop.memScoped {
                val run = alloc<platform.Foundation.NSRange>()
                font = styled.attribute(NSFontAttributeName, n.toULong(), run.ptr) as? UIFont
                until = (run.location + run.length).toInt() - 1
                bold = font?.let { it.fontDescriptor.symbolicTraits and UIFontDescriptorTraitBold != 0u || it.fontName.contains("bold", true) } == true
            }
            if (c.isWhitespace()) { line += null; continue }
            val at = page.characterBoundsAtIndex(n.toLong()).useContents { floatArrayOf(origin.x.toFloat() - box[0], origin.y.toFloat() - box[1], size.width.toFloat(), size.height.toFloat()) }
            if (at[2] <= 0f && at[3] <= 0f) continue
            val seen = when (turn) {
                90 -> floatArrayOf(at[1], at[0], at[1] + at[3], at[0] + at[2])
                180 -> floatArrayOf(box[2] - at[0] - at[2], at[1], box[2] - at[0], at[1] + at[3])
                270 -> floatArrayOf(box[3] - at[1] - at[3], box[2] - at[0] - at[2], box[3] - at[1], box[2] - at[0])
                else -> floatArrayOf(at[0], height - at[1] - at[3], at[0] + at[2], height - at[1])
            }
            val size = font?.pointSize?.toFloat()?.takeIf { it > 1 } ?: (seen[3] - seen[1])
            // The box of a letter goes down to the lowest part of its font, about a fifth of its size under the line.
            line += Glyph(c, seen[0], seen[2], seen[3] - ((seen[3] - seen[1]) * 0.21f), size, bold)
        }
        flush(line, out)
        return out
    }

    private fun flush(glyphs: ArrayList<Glyph?>, out: ArrayList<PdfLine>) {
        val real = glyphs.filterNotNull()
        if (real.isNotEmpty()) {
            val size = real.groupingBy { (it.size * 2).toInt() }.eachCount().maxBy { it.value }.key / 2f
            val y = real.filter { it.size >= size - 0.6f }.map { it.base }.sorted().let { it[it.size / 2] }
            // Raised small digits are note references, not part of the sentence.
            fun isNoteMark(g: Glyph) = g.size < size * 0.8f && g.base < y - size * 0.12f && (g.c.isDigit() || g.c in "*†‡,")
            val text = buildString { glyphs.forEach { if (it == null) append(' ') else if (!isNoteMark(it)) append(it.c) } }
            if (text.isNotBlank()) {
                val kept = real.filter { !isNoteMark(it) && it.c.isLetterOrDigit() }
                val edges = FloatArray(kept.size * 2) { i -> kept[i / 2].let { if (i % 2 == 0) it.left else it.right } }
                out += PdfLine(text.replace(space, " ").trim(), real.minOf { it.left }, real.maxOf { it.right }, y, size, real.count { it.bold } > real.size / 2, edges, tail(glyphs, size, ::isNoteMark))
            }
        }
        glyphs.clear()
    }

    private fun tail(glyphs: List<Glyph?>, size: Float, isNoteMark: (Glyph) -> Boolean): Int? {
        // Beside a large number the words themselves are the smaller print.
        val largest = glyphs.firstOrNull { it != null }?.size?.coerceAtLeast(size) ?: size
        var from = glyphs.size
        while (from > 0 && glyphs[from - 1].let { it == null || it.size < largest * 0.8f }) from--
        val small = glyphs.drop(from).filterNotNull().filter { !isNoteMark(it) }
        if (from == 0 || small.size < 4) return null
        return buildString { glyphs.take(from).forEach { if (it == null) append(' ') else if (!isNoteMark(it)) append(it.c) } }.replace(space, " ").trim().length
    }

    fun hasPicture(i: Int): Boolean = kotlinx.cinterop.memScoped {
        val page = doc.pdf.pageAtIndex(i.toULong())?.pageRef ?: return@memScoped false
        val resources = alloc<CGPDFDictionaryRefVar>()
        val pictures = alloc<CGPDFDictionaryRefVar>()
        CGPDFDictionaryGetDictionary(CGPDFPageGetDictionary(page), "Resources", resources.ptr) && CGPDFDictionaryGetDictionary(resources.value, "XObject", pictures.ptr) && CGPDFDictionaryGetCount(pictures.value) > 0u
    }

    override fun close() {}
    private companion object { val space = Regex("\\s+") }
}

object PdfExtractor {
    internal fun open(file: File): PDFDocument {
        // Books are kept without an ending to their name, which PDFKit does not mind.
        val doc = PDFDocument(uRL = NSURL.fileURLWithPath(file.path)) ?: throw java.io.IOException("Not a PDF")
        if (doc.isLocked()) throw com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException()
        return doc
    }
    internal fun sizeOf(page: PDFPage): Pair<Float, Float> = page.boundsForBox(kPDFDisplayBoxCropBox).useContents { size.width.toFloat() to size.height.toFloat() }.let { (w, h) -> if (page.rotation.toInt() % 180 != 0) h to w else w to h }

    fun read(context: Context, file: File, onProgress: (Float) -> Unit = {}): RawPdf {
        val pdf = PdfLines(context, file)
        val count = pdf.doc.numberOfPages
        val pages = List(count) { i -> onProgress(i.toFloat() / count); kotlinx.cinterop.autoreleasepool { pdf.page(i) } }
        // The cover is a picture too, but nobody wants to hear it.
        val pictures = (1 until count).filter { i -> pages[i].lines.sumOf { it.text.length } < 20 && pdf.hasPicture(i) }
        val info = pdf.doc.pdf.documentAttributes
        return RawPdf(pages, outline(pdf.doc.pdf), (info?.get(PDFDocumentTitleAttribute) as? String).orEmpty().trim(), (info?.get(PDFDocumentAuthorAttribute) as? String).orEmpty().trim(), pictures)
    }

    fun outline(context: Context, file: File): List<PdfOutlineItem> = try { outline(PdfLines(context, file).doc.pdf) } catch (_: Exception) { emptyList() }

    private fun outline(doc: PDFDocument): List<PdfOutlineItem> {
        fun PDFOutline.items() = (0 until numberOfChildren.toInt()).mapNotNull { childAtIndex(it.toULong()) }
        val top = doc.outlineRoot?.items().orEmpty()
        val source = if (top.size < 3) top.flatMap { listOf(it) + it.items() } else top
        return source.mapNotNull { o -> o.destination?.page?.let { PdfOutlineItem(o.label.orEmpty(), doc.indexForPage(it).toInt()) } }.filter { it.page in 0 until doc.pageCount.toInt() }
    }

    fun pageCount(file: File): Int = open(file).pageCount.toInt()
    /** Width and height in points, 72 to the inch. */
    fun pageSize(file: File, page: Int): Pair<Int, Int> = open(file).pageAtIndex(page.toULong())!!.let(::sizeOf).let { (w, h) -> w.toInt() to h.toInt() }

    /** A file stays open while its pages are being looked at one after another. */
    private var last: Pair<String, PDFDocument>? = null
    private fun held(file: File) = last?.takeIf { it.first == file.path }?.second ?: open(file).also { last = file.path to it }

    fun render(file: File, page: Int, width: Int): Bitmap = kotlinx.cinterop.autoreleasepool {
        val p = held(file).pageAtIndex(page.toULong()) ?: throw java.io.IOException("No page")
        val (w, h) = sizeOf(p)
        val height = (width * h / w).toInt().coerceIn(1, 8000)
        val pixels = ByteArray(width * height * 4)
        pixels.usePinned { pin ->
            val space = CGColorSpaceCreateDeviceRGB()
            val c = CGBitmapContextCreate(pin.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little) ?: throw java.io.IOException("No memory")
            CGContextSetRGBFillColor(c, 1.0, 1.0, 1.0, 1.0)
            CGContextFillRect(c, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
            CGContextSetInterpolationQuality(c, kCGInterpolationHigh)
            CGContextScaleCTM(c, width / w.toDouble(), height / h.toDouble())
            CGContextConcatCTM(c, CGPDFPageGetDrawingTransform(p.pageRef, kCGPDFCropBox, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), 0, true))
            CGContextDrawPDFPage(c, p.pageRef)
            CGContextRelease(c); CGColorSpaceRelease(space)
        }
        Bitmap(org.jetbrains.skia.Bitmap().apply { val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL); allocPixels(info); installPixels(info, pixels, width * 4) })
    }
}
