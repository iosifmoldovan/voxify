package ro.tihna.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A printed line; [y] is the baseline measured from the top of the page. */
data class PdfLine(val text: String, val x: Float, val right: Float, val y: Float, val size: Float, val bold: Boolean = false)
data class PdfPage(val width: Float, val height: Float, val lines: List<PdfLine>)
data class PdfOutlineItem(val title: String, val page: Int)

/** Rebuilds chapters and paragraphs from positioned PDF lines and marks everything that is not the story. */
class PdfCleaner(private val pages: List<PdfPage>, private val outline: List<PdfOutlineItem> = emptyList()) {
    private class Line(val src: PdfLine, val page: Int) {
        val text = src.text.trim()
        var skip: SkipReason? = null
        var heading = false
    }

    private val lines: List<List<Line>> = pages.mapIndexed { p, page ->
        page.lines.filter { it.text.isNotBlank() }.map { Line(it.copy(text = Language.fixDiacritics(it.text)), p) }
    }
    private val bodySize: Float
    private val pitch: Float
    private val vocabulary = HashMap<String, Int>()

    init {
        val sizes = HashMap<Int, Int>()
        lines.flatten().forEach { sizes.merge((it.src.size * 2).roundToInt(), it.text.length, Int::plus) }
        bodySize = (sizes.maxByOrNull { it.value }?.key ?: 24) / 2f
        val gaps = lines.flatMap { page ->
            page.zipWithNext { a, b -> b.src.y - a.src.y }.filter { it > bodySize * 0.8f && it < bodySize * 3 }
        }.sorted()
        pitch = gaps.getOrNull(gaps.size / 2) ?: (bodySize * 1.3f)
        lines.flatten().forEach { line ->
            Language.words(line.text.lowercase(), hyphenated = true) { vocabulary.merge(it, 1, Int::plus) }
        }
    }

    val hasText: Boolean = pages.isNotEmpty() && lines.sumOf { page -> page.sumOf { it.text.length } } / pages.size >= 40
    val sample: String get() = lines.asSequence().drop(lines.size / 5).flatten().take(1200).joinToString(" ") { it.text }

    fun clean(lang: Lang): List<Chapter> {
        markFurniture()
        markFrontMatter()
        markContents()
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

    private fun markFurniture() {
        val edges = lines.flatMap { page -> edgeLines(page).filter { isTop(it) || isBottom(it) } }
        fun key(line: Line) = "${line.text.lowercase().replace(digits, "#")}|${(line.src.y / 8).roundToInt()}"
        fun band(line: Line) = (line.src.y / 8).roundToInt()

        val keys = edges.associateWith(::key)
        val counts = keys.values.groupingBy { it }.eachCount()
        val numeric = edges.filter { pageNumber.matches(it.text) && it.src.size <= bodySize * 1.2f }
        val numericBands = numeric.groupingBy(::band).eachCount()
        for (line in numeric) {
            if (isBottom(line) || (numericBands[band(line)] ?: 0) >= 3) line.skip = SkipReason.PAGE_NUMBER
        }
        val repeated = edges.filter { it.skip == null && (counts[keys[it]] ?: 0) >= 3 }
        repeated.forEach { it.skip = SkipReason.HEADER_FOOTER }
        // A running header names the current chapter, so short chapters never repeat it often enough on their own.
        val bands = repeated.groupingBy(::band).eachCount().filter { it.value >= max(4, pages.size * 2 / 5) }.keys
        edges.filter { it.skip == null && band(it) in bands && it.src.size <= bodySize * 1.1f && it.text.length < 90 }
            .filter { line -> lines[line.page].none { it !== line && it.skip == null && abs(it.src.y - line.src.y) < pitch * 1.25f } }
            .forEach { it.skip = SkipReason.HEADER_FOOTER }
    }

    private fun markFrontMatter() {
        val candidates = lines.indices.filter { it < 8 || it >= lines.size - 3 }
        for (p in candidates) {
            val text = lines[p].joinToString("\n") { it.text }
            if (Headings.isImprint(text) && text.length < 3500) lines[p].forEach { it.skip = it.skip ?: SkipReason.FRONT_MATTER }
        }
    }

    private fun markContents() {
        var inContents = false
        for ((p, page) in lines.withIndex()) {
            val open = page.filter { it.skip == null }
            if (open.isEmpty()) continue
            val title = open.indexOfFirst { Headings.isContents(it.text) }
            val leaders = open.count { leader.containsMatchIn(it.text) }
            val numbered = open.count { endsInNumber.containsMatchIn(it.text) }
            val nearEdge = p < max(20, lines.size / 5) || p > lines.size * 0.9
            when {
                title >= 0 && nearEdge && (leaders >= 2 || numbered >= (open.size - title) * 0.4) -> {
                    open.drop(title).forEach { it.skip = SkipReason.TOC }
                    inContents = true
                }
                leaders >= 4 && leaders > open.size * 0.5 -> {
                    open.forEach { it.skip = SkipReason.TOC }
                    inContents = true
                }
                inContents && numbered > open.size * 0.5 -> open.forEach { it.skip = SkipReason.TOC }
                else -> inContents = false
            }
        }
    }

    private fun markFootnotes() {
        for ((p, page) in lines.withIndex()) {
            val open = page.filter { it.skip == null }.sortedBy { it.src.y }
            val small = open.takeLastWhile { it.src.size <= bodySize * 0.93f }
            if (small.isEmpty() || small.size == open.size) continue
            val start = small.indexOfFirst { noteStart.containsMatchIn(it.text) }
            if (start < 0 || small[start].src.y < pages[p].height * 0.35f) continue
            small.drop(start).forEach { it.skip = SkipReason.FOOTNOTE }
        }
    }

    private fun markHeadings() {
        for (page in lines) {
            val open = page.filter { it.skip == null }
            open.forEachIndexed { i, line ->
                val before = open.getOrNull(i - 1)?.let { line.src.y - it.src.y } ?: Float.MAX_VALUE
                val after = open.getOrNull(i + 1)?.let { it.src.y - line.src.y } ?: Float.MAX_VALUE
                val isolated = before > pitch * 1.35f && after > pitch * 1.2f
                val short = line.text.length < 110 && line.text.any { it.isLetterOrDigit() }
                val sentence = line.text.last() in ".,;" && !Headings.isChapter(line.text)
                line.heading = short && !sentence && (
                    line.src.size >= bodySize * 1.15f ||
                        (isolated && Headings.isChapter(line.text)) ||
                        (isolated && line.src.bold && line.text.length < 80) ||
                        (isolated && Headings.isReferences(line.text))
                    )
            }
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
                val kind = if (sceneBreak.matches(text)) BlockKind.SCENE_BREAK else paragraphKind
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
            val size = blocks.sumOf { it.text.length }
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
                !(line.skip == SkipReason.FOOTNOTE && noteStart.containsMatchIn(line.text))
            if (merge) {
                val glue = if (line.skip == SkipReason.FOOTNOTE) " " else "\n"
                pending[pending.lastIndex] = previous.copy(text = previous.text + glue + line.text)
            } else pending += Block(BlockKind.PARAGRAPH, line.text, line.page, line.skip)
        }

        val indents = usesIndents()
        for ((p, page) in lines.withIndex()) {
            val open = page.filter { it.skip == null }
            val left = leftEdge(open)
            val right = open.filter { !it.heading }.maxOfOrNull { it.src.right } ?: 0f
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
                        val alike = abs(next.src.size - previous.src.size) < 0.6f || Headings.isChapter(previous.text) || chapterNumber.matches(previous.text)
                        if (next.skip == null && next.heading && close && alike) run += next else break
                    }
                    var text = run.map { it.text }.reduce { a, b ->
                        if (Headings.isChapter(a) || chapterNumber.matches(a)) "$a. $b".replace(Regex("([.:!?])\\. "), "$1 ") else joinLines(a, b)
                    }
                    text = text.replace(Regex("\\s+"), " ")
                    val mark = due.firstOrNull { m -> sameTitle(text, m.title) || run.any { sameTitle(it.text, m.title) } }
                    val prominent = !bodySeen && line.src.size >= bodySize * 1.3f && line.src.y < pages[p].height * 0.5f
                    val starts = when {
                        mark != null -> true
                        Headings.isReferences(text) -> p > lines.size * 0.6
                        marks.isNotEmpty() -> false
                        else -> Headings.isChapter(text) || prominent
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
                if (previous == null || startsParagraph(previous, line, left, right, indents)) {
                    closeParagraph()
                    paragraphPage = p
                    if (bullet.containsMatchIn(line.text)) paragraphKind = BlockKind.LIST_ITEM
                    paragraph.append(line.text)
                } else {
                    val textWidth = right - left
                    val verse = previous.page == line.page && previous.src.right < right - textWidth * 0.25f &&
                        line.text.first().isUpperCase() && !previous.text.endsWith("-")
                    val joined = if (verse) "$paragraph\n${line.text}" else joinLines(paragraph.toString(), line.text)
                    paragraph.setLength(0)
                    paragraph.append(joined)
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
        val counts = body.groupingBy { (it.src.x / 2).roundToInt() }.eachCount()
        val common = counts.filter { it.value >= max(2, body.size / 6) }.keys.minOrNull() ?: counts.keys.minOrNull() ?: return 0f
        return common * 2f
    }

    private fun usesIndents(): Boolean {
        var indented = 0
        var total = 0
        for (page in lines) {
            val open = page.filter { it.skip == null && !it.heading }
            val left = leftEdge(open)
            total += open.size
            indented += open.count { isIndented(it, left) }
        }
        return total > 0 && indented > total * 0.03
    }

    private fun isIndented(line: Line, left: Float) = line.src.x - left > bodySize * 0.8f && line.src.x - left < bodySize * 5

    private fun startsParagraph(previous: Line, line: Line, left: Float, right: Float, indents: Boolean): Boolean {
        val ended = previous.text.trimEnd('”', '"', '»', '’', ')', ' ').lastOrNull()?.let { it in ".!?…:" } ?: true
        // Jumping back up the page means a new column, which reads like a new page.
        val samePage = previous.page == line.page && line.src.y > previous.src.y - pitch
        val gap = samePage && line.src.y - previous.src.y > pitch * 1.45f
        val shortBefore = samePage && previous.src.right < right - (right - left) * 0.1f
        val continues = line.text.first().isLowerCase()
        if (bullet.containsMatchIn(line.text) && (ended || samePage)) return true
        if (dialogue.containsMatchIn(line.text) && ended) return true
        if (sceneBreak.matches(line.text) || sceneBreak.matches(previous.text)) return true
        if (continues && !ended) return false
        if (gap) return true
        if (indents && isIndented(line, left) && !isIndented(previous, left)) return true
        if (indents && isIndented(line, left) && ended) return true
        if (!samePage) return ended && !indents
        return ended && shortBefore
    }

    private fun joinLines(a: String, b: String): String {
        val left = a.trimEnd()
        if (left.endsWith("\u00AD")) return left.dropLast(1) + b
        if (!left.endsWith("-") || left.length < 2 || !left[left.length - 2].isLetter() || b.isEmpty() || !b[0].isLetter()) return "$left $b"
        if (!b[0].isLowerCase()) return left + b
        val head = left.dropLast(1).takeLastWhile { it.isLetter() || it == '-' }.lowercase()
        val tail = b.takeWhile { it.isLetter() }.lowercase()
        val whole = vocabulary[head + tail] ?: 0
        val hyphened = vocabulary["$head-$tail"] ?: 0
        // "într-" + "o" is spelled with the hyphen; "deve-" + "nit" is only broken by the line.
        val keep = if (whole != hyphened) hyphened > whole else head in clitics || tail in enclitics
        return if (keep) left + b else left.dropLast(1) + b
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
        val endsInNumber = Regex("\\D\\s*\\d{1,4}\\s*$")
        val noteStart = Regex("^\\s*(?:\\d{1,3}|\\*{1,3}|[†‡])[\\s.)]*\\S")
        val chapterNumber = Regex("^(?:\\d{1,3}|[IVXLC]{1,7})\\.?$")
        val sceneBreak = Regex("^\\s*(?:[*⁂•~·#–—-]\\s*){1,7}$")
        val bullet = Regex("^\\s*[•▪◦●]\\s*")
        val dialogue = Regex("^\\s*[–—-]\\s*\\S")
        val clitics = setOf(
            "într", "dintr", "printr", "s", "n", "l", "m", "v", "i", "mi", "ți", "și", "ne", "le", "te", "se", "nu", "să", "de", "ce", "ca", "c", "d", "ș", "p", "ar", "am", "ați", "aș", "au", "a",
        )
        val enclitics = setOf("l", "i", "o", "le", "mi", "ți", "se", "ne", "vă", "lea", "ul", "lui", "urile", "uri")
    }
}
