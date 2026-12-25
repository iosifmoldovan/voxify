package ro.voxify.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A printed line; [y] is the baseline measured from the top of the page. */
data class PdfLine(
    val text: String, val x: Float, val right: Float, val y: Float, val size: Float, val bold: Boolean = false,
    /** Where every letter and digit begins and ends, when the page tells. */
    val edges: FloatArray? = null,
    /** Where much smaller print begins that goes on to the end of the line, such as a reference beside the last words of a verse. */
    val tail: Int? = null,
)
data class PdfPage(val width: Float, val height: Float, val lines: List<PdfLine>)
data class PdfOutlineItem(val title: String, val page: Int)

/** Rebuilds chapters and paragraphs from positioned PDF lines and marks everything that is not the story. */
class PdfCleaner(private val pages: List<PdfPage>, private val outline: List<PdfOutlineItem> = emptyList()) {
    private class Line(val src: PdfLine, val page: Int) {
        var text = src.text.trim()
        var x = src.x
        var skip: SkipReason? = null
        var heading = false
        var opensChapter = false
        var column = 0
        /** Edges of the text in the column this line belongs to. */
        var left = 0f
        var right = 0f
    }

    private val lines: List<MutableList<Line>> = pages.mapIndexed { p, page ->
        page.lines.filter { it.text.isNotBlank() }.mapTo(ArrayList()) { Line(it.copy(text = Language.fixDiacritics(it.text)), p) }
    }
    private val bodySize: Float
    private val pitch: Float
    private val joiner = LineJoiner(lines.asSequence().flatten().map { it.text })

    init {
        val sizes = HashMap<Int, Int>()
        lines.flatten().forEach { sizes.merge((it.src.size * 2).roundToInt(), it.text.length, Int::plus) }
        bodySize = (sizes.maxByOrNull { it.value }?.key ?: 24) / 2f
        val gaps = lines.flatMap { page ->
            page.zipWithNext { a, b -> b.src.y - a.src.y }.filter { it > bodySize * 0.8f && it < bodySize * 3 }
        }.sorted()
        pitch = gaps.getOrNull(gaps.size / 2) ?: (bodySize * 1.3f)
    }

    val hasText: Boolean = pages.isNotEmpty() && lines.sumOf { page -> page.sumOf { it.text.length } } / pages.size >= 40
    val sample: String get() = lines.asSequence().drop(lines.size / 5).flatten().take(1200).joinToString(" ") { it.text }

    fun clean(lang: Lang): List<Chapter> {
        joinDropCaps()
        markFurniture()
        markFrontMatter()
        markContents()
        findColumns()
        markFootnotes()
        markHeadings()
        return splitLongChapters(build(lang), lang)
    }

    private fun edgeLines(page: List<Line>): List<Line> {
        val sorted = page.sortedBy { it.src.y }
        return (sorted.take(2) + sorted.takeLast(2)).distinct()
    }

    private fun isTop(line: Line) = line.src.y < pages[line.page].height * 0.13f
    private fun isBottom(line: Line) = line.src.y > pages[line.page].height * 0.87f

    /** A tall first letter is a line of its own in the file: "Î" + "ntr-o dimineață". */
    private fun joinDropCaps() {
        for (page in lines) {
            val i = page.indexOfFirst { it.text.length == 1 && it.text[0].isUpperCase() && it.src.size >= bodySize * 1.8f }
            val cap = page.getOrNull(i) ?: continue
            val next = page.getOrNull(i + 1) ?: continue
            if (next.src.size > bodySize * 1.2f || !next.text[0].isLetter() || abs(next.src.y - cap.src.y) > cap.src.size * 1.2f) continue
            val word = next.text.takeWhile { it.isLetter() || it == '-' }
            val apart = cap.text in "AEIO" && !joiner.knows(cap.text + word) && joiner.count(word) > 1
            next.text = cap.text + (if (apart) " " else "") + next.text
            val beside = next.x
            page.drop(i + 1).takeWhile { abs(it.x - beside) < 2f && it.src.y < cap.src.y + pitch * 0.5f }.forEach { it.x = cap.x }
            page.removeAt(i)
        }
    }

    /** Footers printed above the page number may still turn out to be footnotes. */
    private val footers = ArrayList<Line>()

    private fun markFurniture() {
        val edges = lines.flatMap { page -> edgeLines(page).filter { isTop(it) || isBottom(it) } }
        fun band(line: Line) = (line.src.y / 8).roundToInt()
        fun key(line: Line) = "${line.text.lowercase().replace(digits, "#")}|${band(line)}"
        fun apart(line: Line) = lines[line.page].none { it !== line && it.skip == null && abs(it.src.y - line.src.y) < pitch * 1.25f }

        val keys = edges.associateWith(::key)
        val counts = keys.values.groupingBy { it }.eachCount()
        val numeric = edges.filter { it.text.length < 24 && it.src.size <= bodySize * 1.2f && pageNumber.matches(it.text) }
        // Page numbers grow with the pages; chapters numbered "I", "II", "III" do not.
        val shifts = numeric.associateWith { line -> printedNumber(line.text)?.let { (it - line.page) to line.text.any(Char::isDigit) } }
        val steady = shifts.values.filterNotNull().groupingBy { it }.eachCount().filter { it.value >= 3 }.keys
        for (line in numeric) {
            val lowest = isBottom(line) && numeric.none { it.page == line.page && it.src.y > line.src.y }
            if (lowest || shifts[line] in steady) line.skip = SkipReason.PAGE_NUMBER
        }
        // A short reply such as "– Da." can open several pages too, but it stands close to the text below it.
        val repeated = edges.filter { line ->
            val count = counts[keys[line]] ?: 0
            line.skip == null && count >= 3 && (apart(line) || line.src.size <= bodySize * 0.95f || count >= max(6, pages.size / 6))
        }
        // A running header names the current chapter, so short chapters never repeat it often enough on their own.
        val bands = repeated.groupingBy(::band).eachCount().filter { it.value >= max(4, pages.size * 2 / 5) }.keys
        val similar = edges.filter { it.skip == null && band(it) in bands && it.src.size <= bodySize * 1.1f && it.text.length < 90 && it !in repeated && apart(it) }
        for (line in repeated + similar) {
            if (isBottom(line) && lines[line.page].any { it.skip == SkipReason.PAGE_NUMBER && it.src.y > line.src.y + 1 }) footers += line
            else line.skip = SkipReason.HEADER_FOOTER
        }
    }

    private fun printedNumber(text: String): Int? {
        val number = text.dropWhile { !it.isDigit() }.takeWhile { it.isDigit() }
        return number.toIntOrNull() ?: Numbers.roman(text.filter { it.isLetter() }.uppercase())
    }

    private fun markFrontMatter() {
        val candidates = lines.indices.filter { it < 8 || it >= lines.size - 3 }
        for (p in candidates) {
            val text = lines[p].joinToString("\n") { it.text }
            if (text.length < 3500 && Headings.isImprint(text)) lines[p].forEach { it.skip = it.skip ?: SkipReason.FRONT_MATTER }
        }
    }

    private fun hasLeader(text: String) = text.count { it in ".…·_" } >= 4 && leader.containsMatchIn(text)

    private fun isContentsLine(line: Line) = hasLeader(line.text) ||
        endsInNumber(line.text) && line.text.trimEnd().takeLastWhile { it.isDigit() }.toInt() <= pages.size * 2 + 60

    private fun markContents() {
        var inContents = false
        for ((p, page) in lines.withIndex()) {
            val open = page.filter { it.skip == null }
            if (open.isEmpty()) continue
            val title = open.indexOfFirst { Headings.isContents(it.text) }
            val nearEdge = p < max(20, lines.size / 5) || p > lines.size * 0.9
            val leaders = open.count { hasLeader(it.text) }
            val titled = title >= 0 && nearEdge
            if (!titled && !inContents && !(leaders >= 4 && leaders > open.size * 0.5)) continue

            // Titles may wrap, but the story can begin on the same page, so only follow entries that stand close together.
            val from = if (titled) title + 1 else 0
            var end = from
            var entries = 0
            for (i in from until open.size) {
                if (i - end >= 3) break
                if (isContentsLine(open[i])) {
                    entries++
                    end = i + 1
                }
            }
            val found = entries >= 2 && entries >= (end - from) * 0.3f || entries == 1 && end == open.size
            if (found) open.subList(if (titled) title else 0, end).forEach { it.skip = SkipReason.TOC }
            inContents = found && end == open.size
        }
    }

    /** On a page set in two columns each one has its own edges and its own footnotes. */
    private fun findColumns() {
        for (page in lines) {
            val open = page.filter { it.skip == null }
            if (open.size < 10) continue
            val middle = (open.minOf { it.x } + open.maxOf { it.src.right }) / 2
            val first = open.filter { it.src.right <= middle + bodySize }
            val second = open.filter { it.x >= middle - bodySize }
            if (first.size < 5 || second.size < 5 || first.size + second.size < open.size * 0.75f) continue
            if (second.minOf { it.src.y } > first.maxOf { it.src.y }) continue
            second.forEach { it.column = 1 }
        }
    }

    private fun markFootnotes() {
        val bottoms = lines.mapNotNull { page -> page.filter { it.skip == null }.maxOfOrNull { it.src.y } }.sorted()
        val bottom = bottoms.getOrNull(bottoms.size * 9 / 10) ?: return
        for ((p, page) in lines.withIndex()) {
            for (column in page.filter { it.skip == null }.groupBy { it.column }.values) {
                val open = column.sortedBy { it.src.y }
                val small = open.takeLastWhile { it.src.size <= bodySize * 0.93f }
                if (small.isEmpty() || small.size == open.size) continue
                val body = open.dropLast(small.size)
                val start = if (isUnnumberedNote(small, body, bottom)) 0 else small.indices.firstOrNull { startsNote(small, it) } ?: continue
                if (small[start].src.y < pages[p].height * 0.35f) continue
                small.drop(start).forEach { it.skip = SkipReason.FOOTNOTE }
            }
        }
        footers.filter { it.skip == null }.forEach { it.skip = SkipReason.HEADER_FOOTER }
    }

    private fun startsNote(small: List<Line>, i: Int): Boolean {
        val text = small[i].text
        if (!noteStart.containsMatchIn(text) || isSceneBreak(text)) return false
        // "12 martie 1918" opens a letter, not a note.
        if (text.dropWhile { it.isDigit() }.trimStart().takeWhile { it.isLetter() }.lowercase() in months) return false
        // Inside a passage in small type a line may begin with a number by chance.
        return i == 0 || small[i - 1].text.last() in ".!?…)”\"" || small[i].src.y - small[i - 1].src.y > pitch * 1.2f
    }

    /**
     * The raised number is not part of the text we are given, and a long note goes on over the page without one.
     * What remains is small type, set off from the text, standing at the very bottom.
     */
    private fun isUnnumberedNote(small: List<Line>, body: List<Line>, bottom: Float): Boolean {
        val first = small.first()
        if (first.src.size > bodySize * 0.9f || small.last().src.y < bottom - pitch * 1.6f) return false
        if (first.src.y - body.last().src.y < pitch * 1.2f || small.minOf { it.x } > leftEdge(body) + bodySize * 2) return false
        // A letter or a quotation in small type carries on at the top of the next page; a note never does.
        val next = lines.getOrNull(first.page + 1)?.filter { it.skip == null }.orEmpty()
        return next.isEmpty() || next.first().src.size > bodySize * 0.93f || next.all { it.src.size <= bodySize * 0.93f }
    }

    private fun markHeadings() {
        val numbers = ArrayList<Pair<Line, Int>>()
        val at = ArrayList<Int>()
        var chars = 0
        for (page in lines) {
            val open = page.filter { it.skip == null }
            open.forEachIndexed { i, line ->
                val next = open.getOrNull(i + 1)
                // Moving up the page means a new column, so there is nothing right above or below.
                val before = open.getOrNull(i - 1)?.let { line.src.y - it.src.y }?.takeIf { it >= 0 } ?: Float.MAX_VALUE
                val after = next?.let { it.src.y - line.src.y }?.takeIf { it >= 0 } ?: Float.MAX_VALUE
                val isolated = before > pitch * 1.35f && after > pitch * 1.2f
                val short = line.text.length < 110 && line.text.any { it.isLetterOrDigit() }
                val large = line.src.size >= bodySize * 1.15f
                val sentence = when (line.text.last()) {
                    '.' -> line.src.size < bodySize * 1.3f && !Headings.isChapter(line.text) && Headings.number(line.text) == null
                    ',', ';' -> !(large && next != null && next.src.size >= bodySize * 1.15f)
                    else -> false
                }
                line.heading = short && !sentence && (
                    large ||
                        (isolated && Headings.isChapter(line.text)) ||
                        (isolated && line.src.bold && line.text.length < 80) ||
                        (isolated && Headings.isReferences(line.text))
                    )
                if (line.heading || (isolated && chapterNumber.matches(line.text))) {
                    Headings.number(line.text, loose = line.heading)?.let { numbers += line to it; at += chars }
                }
                chars += line.text.length
            }
        }
        if (lines.sumOf { page -> page.count { it.heading && Headings.isChapter(it.text) } } >= 2) return
        for (i in chapterRun(numbers.map { it.second }, at)) numbers[i].first.let {
            it.heading = true
            it.opensChapter = true
        }
    }

    private fun build(lang: Lang): List<Chapter> {
        val marks = outline.filter { it.page in pages.indices && it.title.isNotBlank() }
            .distinctBy { it.page to it.title }.takeIf { it.size >= 2 }.orEmpty()
        val chapters = ArrayList<Chapter>()
        var title = if (lang == Lang.RO) "Început" else "Opening"
        var blocks = ArrayList<Block>()
        var pending = ArrayList<Block>()
        var references = false

        val paragraph = StringBuilder()
        var paragraphPage = 0
        var paragraphKind = BlockKind.PARAGRAPH
        var last: Line? = null

        fun closeParagraph() {
            val text = paragraph.toString().trim()
            if (text.isNotEmpty()) {
                val kind = if (isSceneBreak(text)) BlockKind.SCENE_BREAK else paragraphKind
                blocks += Block(kind, text, paragraphPage, if (references) SkipReason.BIBLIOGRAPHY else null)
            }
            paragraph.clear()
            blocks += pending
            pending = ArrayList()
            last = null
            paragraphKind = BlockKind.PARAGRAPH
        }

        fun openChapter(name: String) {
            closeParagraph()
            val size = blocks.sumOf { if (it.isSpoken) it.text.length else 0 }
            // A title page is not a chapter of its own; it leads into whatever follows.
            val carry = chapters.isEmpty() && size < 400 && blocks.none { it.kind == BlockKind.HEADING && Headings.isChapter(it.text) }
            if (blocks.isNotEmpty() && !carry) {
                chapters += Chapter(title, blocks)
                blocks = ArrayList()
            }
            title = name
            references = Headings.isReferences(name)
        }

        fun addSkipped(line: Line) {
            val previous = pending.lastOrNull()
            val merge = previous != null && previous.skip == line.skip && previous.page == line.page &&
                line.skip != SkipReason.PAGE_NUMBER && line.skip != SkipReason.HEADER_FOOTER &&
                !(line.skip == SkipReason.FOOTNOTE && startsNote(listOf(line), 0))
            if (merge) {
                val glue = if (line.skip == SkipReason.FOOTNOTE) " " else "\n"
                pending[pending.lastIndex] = previous.copy(text = previous.text + glue + line.text)
            } else pending += Block(BlockKind.PARAGRAPH, line.text, line.page, line.skip)
        }

        setEdges()
        val indents = usesIndents()
        val tops = lines.mapNotNull { page -> page.firstOrNull { it.skip == null }?.src?.y }.sorted()
        val top = tops.getOrNull(tops.size / 4) ?: 0f
        for ((p, page) in lines.withIndex()) {
            val open = page.filter { it.skip == null }
            val due = marks.filter { it.page == p }.toMutableList()
            var bodySeen = false
            // An outline entry whose title is not printed on its page still starts a chapter at the top of it.
            due.removeAll { mark ->
                val found = open.any { it.heading && sameTitle(it.text, mark.title) } || headingRun(open).any { sameTitle(it, mark.title) }
                if (!found) openChapter(mark.title.trim())
                !found
            }

            var i = 0
            while (i < page.size) {
                val line = page[i]
                if (line.skip != null) {
                    addSkipped(line)
                    i++
                    continue
                }
                if (line.heading) {
                    val run = arrayListOf(line)
                    while (i + run.size < page.size) {
                        val next = page[i + run.size]
                        val previous = run.last()
                        val close = next.src.y - previous.src.y < max(previous.src.size, next.src.size) * 2.3f
                        val alike = abs(next.src.size - previous.src.size) < 0.6f || Headings.isLabel(previous.text)
                        if (next.skip == null && next.heading && close && alike) run += next else break
                    }
                    var text = run.map { it.text }.reduce { a, b ->
                        if (Headings.isLabel(a)) a + (if (a.last() in ".:!?") " " else ". ") + b else joiner.join(a, b)
                    }
                    text = squeeze(text)
                    val mark = due.firstOrNull { m -> sameTitle(text, m.title) || run.any { sameTitle(it.text, m.title) } }
                    val lowered = line.src.y > top + pitch * 1.5f
                    val prominent = !bodySeen && (line.src.size >= bodySize * 1.3f || lowered) && line.src.y < pages[p].height * 0.5f
                    val starts = when {
                        mark != null -> true
                        Headings.isReferences(text) -> p > lines.size * 0.6
                        marks.isNotEmpty() -> false
                        else -> run.any { it.opensChapter } || Headings.isChapter(text) || prominent
                    }
                    if (starts) {
                        openChapter(text)
                        due.remove(mark)
                    } else closeParagraph()
                    blocks += Block(BlockKind.HEADING, text, p, if (references) SkipReason.BIBLIOGRAPHY else null)
                    i += run.size
                    continue
                }

                bodySeen = true
                val previous = last
                if (previous == null || startsParagraph(previous, line, indents)) {
                    closeParagraph()
                    paragraphPage = p
                    if (line.text[0] in BULLETS) paragraphKind = BlockKind.LIST_ITEM
                    paragraph.append(line.text)
                } else {
                    val verse = previous.page == line.page && previous.src.right < previous.right - (previous.right - previous.left) * 0.25f &&
                        line.text.first().isUpperCase() && !previous.text.endsWith("-")
                    if (verse) paragraph.append('\n').append(line.text) else joiner.append(paragraph, line.text)
                }
                last = line
                i++
            }
        }
        closeParagraph()
        if (blocks.isNotEmpty()) chapters += Chapter(title, blocks)
        return chapters
    }

    private fun headingRun(open: List<Line>): List<String> =
        open.filter { it.heading }.map { it.text }.let { h -> listOf(h.joinToString(" ")) + h.zipWithNext { a, b -> "$a $b" } }

    private fun leftEdge(page: List<Line>): Float {
        val body = page.filter { !it.heading && abs(it.src.size - bodySize) < 1f }
        val counts = body.groupingBy { (it.x / 2).roundToInt() }.eachCount()
        val common = counts.filter { it.value >= max(2, body.size / 6) }.keys.minOrNull() ?: counts.keys.minOrNull() ?: return 0f
        return common * 2f
    }

    private fun setEdges() {
        val columns = lines.flatMap { page -> page.filter { it.skip == null }.groupBy { it.column }.values }
        for (column in columns) {
            val left = leftEdge(column)
            val right = column.filter { !it.heading }.maxOfOrNull { it.src.right } ?: 0f
            column.forEach { it.left = left; it.right = right }
        }
        // A page of verse has no full line to measure by, so it borrows the width of the others.
        val widths = columns.map { it[0].right - it[0].left }.sorted()
        val usual = widths.getOrNull(widths.size / 2) ?: return
        for (column in columns) if (column[0].right - column[0].left < usual * 0.8f) column.forEach { it.right = it.left + usual }
    }

    private fun usesIndents(): Boolean {
        val open = lines.flatten().filter { it.skip == null && !it.heading }
        return open.count(::isIndented) > open.size * 0.03
    }

    private fun isIndented(line: Line) = line.x - line.left > bodySize * 0.8f && line.x - line.left < bodySize * 5

    private fun startsParagraph(previous: Line, line: Line, indents: Boolean): Boolean {
        val ended = previous.text.trimEnd('”', '"', '»', '’', ')', ' ').lastOrNull()?.let { it in ".!?…:" } ?: true
        // Jumping back up the page means a new column, which reads like a new page.
        val samePage = previous.page == line.page && line.src.y > previous.src.y - pitch
        val gap = samePage && line.src.y - previous.src.y > pitch * 1.45f
        val shortBefore = samePage && previous.src.right < previous.right - (previous.right - previous.left) * 0.1f
        val continues = line.text.first().isLowerCase()
        val dash = line.text[0] in DASHES && line.text.length > 1
        if (line.text[0] in BULLETS && (ended || samePage)) return true
        // Also the name under an epigraph: "— Mihai Eminescu", far to the right.
        if (dash && (ended || samePage && line.x - previous.x > bodySize * 2)) return true
        if (isSceneBreak(line.text) || isSceneBreak(previous.text)) return true
        if (continues && !ended) return false
        if (gap) return true
        if (indents && isIndented(line) && !isIndented(previous)) return true
        if (indents && isIndented(line) && ended) return true
        if (!samePage) return ended && !indents
        return ended && shortBefore
    }

    private fun sameTitle(a: String, b: String): Boolean {
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || (minOf(x.length, y.length) >= 6 && (x.contains(y) || y.contains(x)))
    }

    private companion object {
        val digits = Regex("\\d+")
        val pageNumber = Regex("^[-–—~|\\s]*(?:(?:pagina|pag\\.|page)\\s*)?(?:\\d{1,4}|[ivxl]{1,7})(?:\\s*(?:/|din|of)\\s*\\d{1,4})?[-–—~|\\s]*$", RegexOption.IGNORE_CASE)
        val leader = Regex("(?:\\s?[.…·_]){4,}\\s*(?:\\d{1,4}|[ivxl]+)\\s*$")
        val noteStart = Regex("^(?:\\d{1,3}(?![\\d,:/%-])|\\*{1,3}|[†‡])[\\s.)]*\\S")
        val chapterNumber = Regex("^(?:\\d{1,3}|[IVXLC]{1,7})\\.?$")
        const val BULLETS = "•▪◦●"
        const val DASHES = "–—-"
        val months = setOf(
            "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie", "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
            "january", "february", "march", "april", "may", "june", "july", "september", "october", "november", "december",
        )
    }
}
