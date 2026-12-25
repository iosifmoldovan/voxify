package ro.voxify.app.data

import androidx.annotation.VisibleForTesting
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.font.PDSimpleFont
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Closeable
import java.io.File
import java.io.Writer
import ro.voxify.core.PdfLine
import ro.voxify.core.PdfOutlineItem
import ro.voxify.core.PdfPage

/** [pictures] are pages without text that hold a picture, which may be the picture of a text. */
class RawPdf(val pages: List<PdfPage>, val outline: List<PdfOutlineItem>, val title: String, val author: String, val pictures: List<Int>)

/** The printed lines of a PDF, one page at a time. */
class PdfLines(context: Context, file: File) : Closeable {
    val doc: PDDocument
    private val stripper: PdfExtractor.LineStripper

    init {
        PDFBoxResourceLoader.init(context)
        doc = PDDocument.load(file, MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir))
        stripper = PdfExtractor.LineStripper()
    }

    fun page(i: Int): PdfPage {
        val box = doc.getPage(i).cropBox
        val sideways = doc.getPage(i).rotation % 180 != 0
        val lines = try { stripper.lines(doc, i + 1) } catch (_: RuntimeException) { emptyList() }
        return PdfPage(if (sideways) box.height else box.width, if (sideways) box.width else box.height, lines)
    }

    fun hasPicture(i: Int): Boolean = try {
        doc.getPage(i).resources?.let { r -> r.xObjectNames.any { r.isImageXObject(it) } } == true
    } catch (_: Exception) {
        false
    }

    override fun close() = doc.close()
}

object PdfExtractor {
    fun read(context: Context, file: File, onProgress: (Float) -> Unit = {}): RawPdf {
        PdfLines(context, file).use { pdf ->
            val count = pdf.doc.numberOfPages
            val pages = List(count) { i ->
                onProgress(i.toFloat() / count)
                pdf.page(i)
            }
            // The cover is a picture too, but nobody wants to hear it.
            val pictures = (1 until count).filter { i -> pages[i].lines.sumOf { it.text.length } < 20 && pdf.hasPicture(i) }
            val info = pdf.doc.documentInformation
            return RawPdf(pages, outline(pdf.doc), info?.title.orEmpty().trim(), info?.author.orEmpty().trim(), pictures)
        }
    }

    fun outline(context: Context, file: File): List<PdfOutlineItem> = try {
        PdfLines(context, file).use { outline(it.doc) }
    } catch (_: Exception) {
        emptyList()
    }

    /** Width and height in points, 72 to the inch. */
    fun pageSize(file: File, page: Int): Pair<Int, Int> = open(file) { r -> r.openPage(page).use { it.width to it.height } }

    /** Draws pages in place of Android where its PDF renderer is missing, which is only in tests. */
    interface Pages { fun count(file: File): Int; fun render(file: File, page: Int, width: Int): Bitmap }
    @VisibleForTesting var instead: Pages? = null

    fun pageCount(file: File): Int = instead?.count(file) ?: open(file) { it.pageCount }

    fun render(file: File, page: Int, width: Int): Bitmap = instead?.render(file, page, width) ?: open(file) { renderer ->
        renderer.openPage(page).use { p ->
            val bitmap = Bitmap.createBitmap(width, (width.toLong() * p.height / p.width).toInt().coerceIn(1, 8000), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    private fun <T> open(file: File, block: (PdfRenderer) -> T): T =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use(block) }

    private fun outline(doc: PDDocument): List<PdfOutlineItem> = try {
        fun items(list: Iterable<PDOutlineItem>) = list.mapNotNull { item ->
            val page = item.findDestinationPage(doc) ?: return@mapNotNull null
            PdfOutlineItem(item.title.orEmpty(), doc.pages.indexOf(page))
        }
        val top = doc.documentCatalog.documentOutline?.children()?.toList().orEmpty()
        val source = if (top.size < 3) top.flatMap { listOf(it) + it.children() } else top
        items(source).filter { it.page >= 0 }
    } catch (_: Exception) {
        emptyList()
    }

    internal class LineStripper : PDFTextStripper() {
        private val out = ArrayList<PdfLine>()
        private val glyphs = ArrayList<TextPosition?>()

        fun lines(doc: PDDocument, page: Int): List<PdfLine> {
            out.clear()
            glyphs.clear()
            startPage = page
            endPage = page
            writeText(doc, object : Writer() {
                override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
                override fun flush() = Unit
                override fun close() = Unit
            })
            flushLine()
            return out.toList()
        }

        override fun processPage(page: PDPage) = super.processPage(QuickPage(page))
        override fun writeString(text: String, positions: List<TextPosition>) {
            // Where a word may be divided some programs leave a space that the next letter is printed over.
            positions.forEachIndexed { i, g ->
                val next = positions.getOrNull(i + 1)
                if (g.unicode != " " || next == null || next.xDirAdj - g.xDirAdj > g.widthDirAdj * 0.3f || next.xDirAdj < g.xDirAdj - g.widthDirAdj) glyphs += g
            }
        }
        override fun writeWordSeparator() { glyphs += null }
        override fun writeLineSeparator() = flushLine()
        override fun writeParagraphSeparator() = flushLine()

        /** Letters that a font has under a name of its own, such as "uni021B" for ț, arrive as control characters. */
        private fun letter(g: TextPosition): String {
            if (g.unicode.length != 1 || g.unicode[0] >= ' ') return g.unicode
            val name = (g.font as? PDSimpleFont)?.encoding?.getName(g.characterCodes.firstOrNull() ?: return g.unicode).orEmpty()
            return name.removePrefix("uni").takeIf { name.startsWith("uni") && it.length in 3..4 }?.toIntOrNull(16)?.toChar()?.toString() ?: g.unicode
        }

        private fun flushLine() {
            val real = glyphs.filterNotNull().filter { !it.unicode.isNullOrBlank() }
            if (real.isNotEmpty()) {
                val size = real.groupingBy { (it.fontSizeInPt * 2).toInt() }.eachCount().maxBy { it.value }.key / 2f
                val y = real.filter { it.fontSizeInPt >= size - 0.6f }.maxOf { it.yDirAdj }
                // Raised small digits are note references, not part of the sentence.
                fun isNoteMark(p: TextPosition) = p.fontSizeInPt < size * 0.8f && p.yDirAdj < y - size * 0.12f && p.unicode.all { it.isDigit() || it in "*†‡,"  }
                val text = buildString { glyphs.forEach { if (it == null) append(' ') else if (!isNoteMark(it)) append(letter(it)) } }
                val bold = real.groupingBy { it.font }.eachCount().entries.sumOf { (font, n) -> if (font?.name.orEmpty().contains("bold", ignoreCase = true)) n else 0 } > real.size / 2
                if (text.isNotBlank()) {
                    out += PdfLine(text.replace(space, " ").trim(), real.minOf { it.xDirAdj }, real.maxOf { it.xDirAdj + it.widthDirAdj }, y, size, bold, edges(real.filter { !isNoteMark(it) }), tail(size, ::isNoteMark))
                }
            }
            glyphs.clear()
        }

        private fun tail(size: Float, isNoteMark: (TextPosition) -> Boolean): Int? {
            // Beside a large number the words themselves are the smaller print.
            val largest = glyphs.firstOrNull { it != null && !it.unicode.isNullOrBlank() }?.fontSizeInPt?.coerceAtLeast(size) ?: size
            var from = glyphs.size
            while (from > 0 && glyphs[from - 1].let { it == null || it.unicode.isNullOrBlank() || it.fontSizeInPt < largest * 0.8f }) from--
            val small = glyphs.drop(from).filterNotNull().filter { !it.unicode.isNullOrBlank() && !isNoteMark(it) }
            if (from == 0 || small.size < 4) return null
            val before = buildString { glyphs.take(from).forEach { if (it == null) append(' ') else if (!isNoteMark(it)) append(letter(it)) } }
            return before.replace(space, " ").trim().length
        }

        /** One glyph may stand for several letters, such as "fi". */
        private fun edges(glyphs: List<TextPosition>): FloatArray = glyphs.flatMap { g ->
            val each = g.widthDirAdj / g.unicode.length
            g.unicode.indices.filter { g.unicode[it].isLetterOrDigit() }.flatMap { listOf(g.xDirAdj + it * each, g.xDirAdj + (it + 1) * each) }
        }.toFloatArray()
    }

    /** The library asks for the page size at every letter, and works it out again each time with arithmetic that is very slow on Android. */
    private class QuickPage(private val page: PDPage) : PDPage(page.cosObject) {
        private val box = page.cropBox.let { QuickBox(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY) }
        override fun getCropBox(): PDRectangle = box
        // The original page shares its fonts with the rest of the document.
        override fun getResources(): PDResources? = page.resources
    }

    private class QuickBox(private val left: Float, private val bottom: Float, private val right: Float, private val top: Float) : PDRectangle(left, bottom, right - left, top - bottom) {
        override fun getLowerLeftX() = left
        override fun getLowerLeftY() = bottom
        override fun getUpperRightX() = right
        override fun getUpperRightY() = top
        override fun getWidth() = right - left
        override fun getHeight() = top - bottom
    }

    private val space = Regex("\\s+")
}
