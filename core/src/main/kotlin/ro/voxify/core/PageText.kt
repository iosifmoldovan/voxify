package ro.voxify.core

/** A part of a printed page; all edges are fractions of its width and height. */
data class PageBox(val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The letters of a printed page, each with its line, for finding on it what was cleaned out of it. */
class PageText(page: PdfPage) {
    private val width = page.width.coerceAtLeast(1f)
    private val height = page.height.coerceAtLeast(1f)
    private val lines = page.lines
    private val lineOf: IntArray
    private val charOf: IntArray
    internal val letters: String

    init {
        val text = StringBuilder()
        val line = ArrayList<Int>()
        val char = ArrayList<Int>()
        lines.forEachIndexed { l, printed ->
            printed.text.forEachIndexed { i, c ->
                if (c.isLetterOrDigit()) { text.append(fold(c)); line += l; char += i }
            }
        }
        letters = text.toString()
        lineOf = line.toIntArray()
        charOf = char.toIntArray()
    }

    /** One box for every line that [length] letters from [start] stand on. Letters are taken to be equally wide. */
    internal fun boxes(page: Int, start: Int, length: Int): List<PageBox> {
        if (length <= 0) return emptyList()
        return (start until start + length).groupBy { lineOf[it] }.map { (l, at) ->
            val line = lines[l]
            val each = (line.right - line.x) / line.text.length.coerceAtLeast(1)
            PageBox(
                page, (line.x + charOf[at.first()] * each) / width, (line.y - line.size * 0.95f) / height,
                (line.x + (charOf[at.last()] + 1) * each) / width, (line.y + line.size * 0.3f) / height,
            )
        }
    }
}

/** Finds a sentence of a paragraph on the printed pages. */
object PageMatch {
    private const val ENOUGH = 6
    private const val PAGES = 8

    /** [block] begins on page [first]; its sentence is [start] until [end]. Empty when the text was changed or is not there. */
    suspend fun locate(first: Int, block: String, start: Int, end: Int, pageText: suspend (Int) -> PageText?): List<PageBox> {
        val all = letters(block)
        val from = letters(block.take(start)).length
        val to = letters(block.take(end)).length
        if (to <= from) return emptyList()
        val out = ArrayList<PageBox>()
        // The whole paragraph is followed from its beginning, so that a short reply is not taken for the same words elsewhere.
        var i = 0
        for (p in first until first + PAGES) {
            val page = pageText(p) ?: break
            val rest = all.substring(i)
            val (at, length) = longest(page.letters, rest)
            if (length < minOf(ENOUGH, rest.length)) break
            val a = maxOf(from, i)
            val b = minOf(to, i + length)
            if (b > a) out += page.boxes(p, at + a - i, b - a)
            i += length
            if (i >= to) return out
        }
        // A corrected word breaks the thread; a sentence long enough is found by itself.
        val sentence = all.substring(from, to)
        if (sentence.length >= 20) for (p in first until first + PAGES) {
            val page = pageText(p) ?: break
            val at = page.letters.indexOf(sentence)
            if (at >= 0) return page.boxes(p, at, sentence.length)
        }
        return out
    }

    private fun letters(text: String) = buildString { for (c in text) if (c.isLetterOrDigit()) append(fold(c)) }

    /** The longest beginning of [wanted] that is on the page, and where. */
    private fun longest(page: String, wanted: String): Pair<Int, Int> {
        var low = 0
        var high = minOf(wanted.length, page.length)
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (page.contains(wanted.substring(0, middle))) low = middle else high = middle - 1
        }
        return (if (low == 0) 0 else page.indexOf(wanted.substring(0, low))) to low
    }
}
