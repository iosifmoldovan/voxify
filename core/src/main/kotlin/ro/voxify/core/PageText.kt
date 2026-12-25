package ro.voxify.core

/** A part of a printed page; all edges are fractions of its width and height. */
data class PageBox(val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The letters of a printed page, each with its line, for finding on it what was cleaned out of it. */
class PageText(page: PdfPage) {
    private val width = page.width.coerceAtLeast(1f)
    private val height = page.height.coerceAtLeast(1f)
    private val lines = page.lines
    private val lineOf: IntArray
    private val startOf: FloatArray
    private val endOf: FloatArray
    internal val letters: String

    init {
        val text = StringBuilder()
        val line = ArrayList<Int>()
        val starts = ArrayList<Float>()
        val ends = ArrayList<Float>()
        lines.forEachIndexed { l, printed ->
            // Without better knowledge, letters are taken to be equally wide.
            val each = (printed.right - printed.x) / printed.text.length.coerceAtLeast(1)
            val edges = printed.edges?.takeIf { e -> e.size == 2 * printed.text.count { it.isLetterOrDigit() } }
            var n = 0
            printed.text.forEachIndexed { i, c ->
                if (c.isLetterOrDigit()) {
                    text.append(fold(c)); line += l
                    starts += edges?.get(2 * n) ?: (printed.x + i * each); ends += edges?.get(2 * n + 1) ?: (printed.x + (i + 1) * each)
                    n++
                }
            }
        }
        letters = text.toString()
        lineOf = line.toIntArray()
        startOf = starts.toFloatArray()
        endOf = ends.toFloatArray()
    }

    /** One box for every line that [length] letters from [start] stand on. */
    internal fun boxes(page: Int, start: Int, length: Int): List<PageBox> {
        if (length <= 0) return emptyList()
        return (start until start + length).groupBy { lineOf[it] }.map { (l, at) ->
            val line = lines[l]
            PageBox(
                page, startOf[at.first()] / width, (line.y - line.size * 0.95f) / height,
                endOf[at.last()] / width, (line.y + line.size * 0.3f) / height,
            )
        }
    }

    /** The letter nearest to a place on the page, given in fractions of it. Null far from any line. */
    internal fun letterAt(x: Float, y: Float): Int? {
        val px = x * width; val py = y * height
        val near = lineOf.toSet().minByOrNull { away(lines[it], px, py) } ?: return null
        if (away(lines[near], px, py) > lines[near].size * 2.5f) return null
        return lineOf.indices.filter { lineOf[it] == near }.minByOrNull { i -> kotlin.math.abs((startOf[i] + endOf[i]) / 2 - px) }
    }

    internal fun sameLine(a: Int, b: Int) = lineOf[a] == lineOf[b]

    private fun away(line: PdfLine, x: Float, y: Float): Float {
        val dy = maxOf(line.y - line.size * 0.95f - y, y - line.y - line.size * 0.3f, 0f)
        val dx = maxOf(line.x - x, x - line.right, 0f)
        return dy + dx * 0.15f
    }
}

/** [length] letters of a paragraph, from its letter [from], printed on [page] from the letter [at] of that page. */
internal class PageRun(val page: Int, val at: Int, val from: Int, val length: Int)

/** Tells which words of the book stand at a place on one printed page. */
class PageWords internal constructor(private val text: PageText, private val runs: List<Pair<Position, PageRun>>, private val content: BookContent) {
    /** The character nearest to a place on the page, given in fractions of it. */
    fun at(x: Float, y: Float): Position? {
        val letter = text.letterAt(x, y) ?: return null
        val (block, run) = runs.minByOrNull { (_, r) -> maxOf(r.at - letter, letter - (r.at + r.length - 1), 0) } ?: return null
        // Only a letter or two on the same line may be missing from the text; anything else is a page number or a header.
        val nearest = letter.coerceIn(run.at, run.at + run.length - 1)
        if (kotlin.math.abs(letter - nearest) > 3 || !text.sameLine(letter, nearest)) return null
        val wanted = run.from + nearest - run.at
        val words = content.chapters[block.chapter].blocks[block.block].text
        var seen = -1
        words.forEachIndexed { i, c -> if (c.isLetterOrDigit() && ++seen == wanted) return block.copy(offset = i) }
        return null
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
        for (run in runs(first, all, to, pageText)) {
            val a = maxOf(from, run.from)
            val b = minOf(to, run.from + run.length)
            if (b > a) out += pageText(run.page)!!.boxes(run.page, run.at + a - run.from, b - a)
            if (run.from + run.length >= to) return out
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

    /** Everything of the book that is printed on [page]. */
    suspend fun words(content: BookContent, page: Int, pageText: suspend (Int) -> PageText?): PageWords? {
        val text = pageText(page) ?: return null
        val runs = ArrayList<Pair<Position, PageRun>>()
        content.chapters.forEachIndexed { c, chapter ->
            chapter.blocks.forEachIndexed { b, block ->
                val first = block.page
                if (first != null && first <= page && first > page - PAGES && block.isVisible && block.text.isNotEmpty()) {
                    // A paragraph that follows another on the page is looked for after it.
                    val after = runs.lastOrNull()?.second?.let { it.at + it.length } ?: 0
                    val all = letters(block.text)
                    runs(first, all, all.length, pageText, if (first == page) after else 0).filter { it.page == page }.forEach { runs += Position(c, b) to it }
                }
            }
        }
        return PageWords(text, runs, content)
    }

    private suspend fun runs(first: Int, all: String, to: Int, pageText: suspend (Int) -> PageText?, after: Int = 0): List<PageRun> {
        val out = ArrayList<PageRun>()
        var i = 0
        for (p in first until first + PAGES) {
            val page = pageText(p) ?: break
            val rest = all.substring(i)
            var found = longest(page.letters, rest, if (p == first) after else 0)
            if (after > 0 && p == first && found.second < minOf(ENOUGH, rest.length)) found = longest(page.letters, rest, 0)
            val (at, length) = found
            if (length == 0 || length < minOf(ENOUGH, rest.length)) break
            out += PageRun(p, at, i, length)
            i += length
            if (i >= to) break
        }
        return out
    }

    private fun letters(text: String) = buildString { for (c in text) if (c.isLetterOrDigit()) append(fold(c)) }

    /** The longest beginning of [wanted] that is on the page after [start], and where. */
    private fun longest(page: String, wanted: String, start: Int): Pair<Int, Int> {
        var low = 0
        var high = minOf(wanted.length, page.length)
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (page.indexOf(wanted.substring(0, middle), start) >= 0) low = middle else high = middle - 1
        }
        return (if (low == 0) 0 else page.indexOf(wanted.substring(0, low), start)) to low
    }
}

object Words {
    private fun part(c: Char) = c.isLetterOrDigit() || c == '-' || c == '’' || c == '\''

    /** The word at [offset], or the character alone when there is none. The end is not part of it. */
    fun around(text: String, offset: Int): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        var at = offset.coerceIn(0, text.length - 1)
        if (!part(text[at]) && at > 0 && part(text[at - 1])) at--
        if (!part(text[at])) return at to at + 1
        var a = at; var b = at + 1
        while (a > 0 && part(text[a - 1])) a--
        while (b < text.length && part(text[b])) b++
        while (a < b - 1 && !text[a].isLetterOrDigit()) a++
        while (b > a + 1 && !text[b - 1].isLetterOrDigit()) b--
        return a to b
    }
}
