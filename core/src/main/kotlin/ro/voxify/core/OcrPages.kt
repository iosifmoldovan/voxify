package ro.voxify.core

import kotlin.math.abs
import kotlinx.serialization.Serializable

/** A line recognised in the picture of a page; edges in the same units as the size of the page. */
@Serializable
data class OcrLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val height get() = bottom - top
    val middle get() = (top + bottom) / 2
}

@Serializable
data class OcrPage(val width: Float, val height: Float, val lines: List<OcrLine>)

/** Turns recognised lines into the lines a printed PDF would have given, so that [PdfCleaner] can work on both. */
object OcrPages {
    /** [type] is the size of ordinary letters in the rest of the book, when the pages are part of a printed one. */
    fun toPdf(pages: List<OcrPage>, type: Float? = null): List<PdfPage> {
        val body = bodyHeight(pages.flatMap { it.lines })
        val scale = if (type == null) 1f else type / body
        return pages.map { page ->
            val lines = page.lines.filter { line -> line.text.any { it.isLetterOrDigit() } || isSceneBreak(line.text) }
            PdfPage(page.width, page.height, columns(lines, page.width, body).flatMap { rows(it, body) }.map { if (scale == 1f) it else it.copy(size = it.size * scale) })
        }
    }

    /**
     * Puts the recognised [scanned] pages in the place of those without text. A page with only a few words on it is a picture
     * with a caption or a stamp, not a page of the book.
     */
    fun merge(printed: List<PdfPage>, scanned: Map<Int, OcrPage>): List<PdfPage> {
        val useful = scanned.filterValues { page -> page.lines.sumOf { it.text.length } >= 150 }
        if (useful.isEmpty()) return printed
        val sizes = HashMap<Float, Int>()
        printed.forEach { page -> page.lines.forEach { sizes.merge(it.size, it.text.length, Int::plus) } }
        val order = useful.keys.sorted()
        val read = order.zip(toPdf(order.map(useful::getValue), sizes.maxByOrNull { it.value }?.key)).toMap()
        return printed.mapIndexed { i, page -> read[i] ?: page }
    }

    private fun bodyHeight(lines: List<OcrLine>): Float {
        val sorted = lines.sortedBy { it.height }
        var left = sorted.sumOf { it.text.length } / 2
        for (line in sorted) {
            left -= line.text.length
            if (left < 0) return line.height.coerceAtLeast(1f)
        }
        return 12f
    }

    /** The height of a box depends on its letters ("mama", "Țării"), so only clear differences count as another size. */
    private fun size(height: Float, body: Float) = if (height / body in 0.6f..1.35f) body else height

    /** Groups of lines that are read one after the other: the whole page, or what is above, left, right and below. */
    private fun columns(lines: List<OcrLine>, width: Float, body: Float): List<List<OcrLine>> {
        if (lines.size < 16) return listOf(lines)
        val middle = (lines.minOf { it.left } + lines.maxOf { it.right }) / 2
        val first = lines.filter { it.right <= middle + body / 2 }
        val second = lines.filter { it.left >= middle - body / 2 }
        // The page numbers of a contents list also stand in a column, but a narrow one.
        fun isText(column: List<OcrLine>) = column.size >= 8 && column.map { it.right - it.left }.sorted()[column.size / 2] > width * 0.2f
        val wide = lines - first.toSet() - second.toSet()
        if (!isText(first) || !isText(second) || wide.size > lines.size / 4) return listOf(lines)
        val top = minOf(first.minOf { it.middle }, second.minOf { it.middle })
        return listOf(wide.filter { it.middle <= top }, first, second, wide.filter { it.middle > top })
    }

    /** Puts back together a printed line that was recognised in pieces. */
    private fun rows(lines: List<OcrLine>, body: Float): List<PdfLine> {
        val rows = ArrayList<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.middle }) {
            val row = rows.lastOrNull()
            val same = row != null && abs(line.middle - row.first().middle) < body * 0.5f && row.none { line.left < it.right - body / 2 && line.right > it.left + body / 2 }
            if (same) row!! += line else rows += arrayListOf(line)
        }
        return rows.map { row ->
            val parts = row.sortedBy { it.left }
            val size = size(parts.maxBy { it.text.length }.height, body)
            PdfLine(parts.joinToString(" ") { it.text.trim() }, parts.first().left, parts.maxOf { it.right }, parts.map { it.middle }.average().toFloat() + size * 0.35f, size)
        }
    }
}
