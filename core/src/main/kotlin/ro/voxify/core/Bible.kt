package ro.voxify.core

/** One verse or a run of verses of a chapter. Books are counted from 0, in the order of the Bible. */
data class Passage(val book: Int, val chapter: Int, val verse: Int = 1, val last: Int = verse) {
    val label get() = "${Bible.names[book]} $chapter:$verse" + if (last > verse) "-$last" else ""
}

/**
 * A Bible that the reader has added: its text is read out of the reader's own PDF, verse by verse. The app has no text of its own.
 */
object Bible {
    val names = listOf(
        "Geneza", "Exodul", "Leviticul", "Numeri", "Deuteronomul", "Iosua", "Judecătorii", "Rut", "1 Samuel", "2 Samuel", "1 Împărați", "2 Împărați", "1 Cronici", "2 Cronici",
        "Ezra", "Neemia", "Estera", "Iov", "Psalmii", "Proverbele", "Eclesiastul", "Cântarea cântărilor", "Isaia", "Ieremia", "Plângerile", "Ezechiel", "Daniel", "Osea", "Ioel",
        "Amos", "Obadia", "Iona", "Mica", "Naum", "Habacuc", "Țefania", "Hagai", "Zaharia", "Maleahi",
        "Matei", "Marcu", "Luca", "Ioan", "Faptele apostolilor", "Romani", "1 Corinteni", "2 Corinteni", "Galateni", "Efeseni", "Filipeni", "Coloseni", "1 Tesaloniceni", "2 Tesaloniceni",
        "1 Timotei", "2 Timotei", "Tit", "Filimon", "Evrei", "Iacov", "1 Petru", "2 Petru", "1 Ioan", "2 Ioan", "3 Ioan", "Iuda", "Apocalipsa",
    )
    /** Where the New Testament begins. */
    const val NEW = 39
    /** How many chapters each book has, the same in every edition of these 66 books. */
    val chapters = intArrayOf(
        50, 40, 27, 36, 34, 24, 21, 4, 31, 24, 22, 25, 29, 36, 10, 13, 10, 42, 150, 31, 12, 8, 66, 52, 5, 48, 12, 14, 3, 9, 1, 4, 7, 3, 3, 3, 2, 14, 4,
        28, 16, 24, 21, 28, 16, 16, 13, 6, 6, 4, 4, 5, 3, 6, 4, 3, 1, 13, 5, 5, 3, 5, 1, 1, 1, 22,
    )
    /** A word of every title, as printed at the head of the book. */
    private val titles = listOf(
        "GENEZA", "EXOD", "LEVITIC", "NUMERI", "DEUTERONOM", "IOSUA", "JUDECATOR", "RUT", "SAMUEL", "SAMUEL", "IMPARAT", "IMPARAT", "CRONIC", "CRONIC", "EZRA", "NEEMIA", "ESTERA", "IOV", "PSALMI",
        "PROVERBE", "ECLESIAST", "CANTAREA", "ISAIA", "IEREMIA", "PLANGERI", "EZECHIEL", "DANIEL", "OSEA", "IOEL", "AMOS", "OBADIA", "IONA", "MICA", "NAUM", "HABACUC", "TEFANIA", "HAGAI", "ZAHARIA", "MALEAHI",
        "MATEI", "MARCU", "LUCA", "IOAN", "FAPTELE", "ROMANI", "CORINTENI", "CORINTENI", "GALATENI", "EFESENI", "FILIPENI", "COLOSENI", "TESALONICENI", "TESALONICENI", "TIMOTEI", "TIMOTEI", "TIT", "FILIMON", "EVREI",
        "IACOV", "PETRU", "PETRU", "IOAN", "IOAN", "IOAN", "IUDA", "APOCALIPSA",
    )

    private fun plain(s: String) = s.map { fold(it) }.joinToString("").uppercase()

    /** True when the first pages say that this is a whole Bible. */
    fun isBible(pages: List<PdfPage>): Boolean {
        val opening = plain(pages.take(8).flatMap { it.lines }.joinToString(" ") { it.text })
        return pages.size > 300 && "BIBLIA" in opening && "TESTAMENT" in opening
    }

    /** What could not be found, for telling the reader. */
    class Reading(val content: BookContent, val missing: List<Passage>)

    private class Verse(val number: Int, val page: Int) { val lines = ArrayList<String>(); val refs = StringBuilder(); /** The verse after this one was not found. */ var open = false }
    private sealed interface Part { class Title(val text: StringBuilder, val page: Int) : Part; class Words(val verse: Verse) : Part }

    private val verseStart = Regex("^(\\d{1,3})\\s?[.,]\\s*(?=\\D|$)")
    private val note = Regex("^\\d\\s?\\.\\s?(?=[\\p{L}„\"])")
    private val marks = Regex("[*†‡¹²³⁴⁵⁶⁷⁸⁹]+")

    /** Null when the 66 books are not there in their order. */
    fun read(pages: List<PdfPage>, title: String, author: String): Reading? {
        val sizes = HashMap<Float, Int>()
        pages.forEach { p -> p.lines.forEach { sizes.merge(it.size, it.text.length, Int::plus) } }
        val body = sizes.maxByOrNull { it.value }?.key ?: return null
        val out = Array(66) { b -> Array(chapters[b]) { ArrayList<Part>() } }
        var book = -1
        var chapter = 0
        var verse: Verse? = null
        // Small print goes on over several lines; what it is, its first line tells.
        var refs = false

        fun open(number: Int) {
            // A title just before the number of a chapter belongs to that chapter.
            val title = if (number > 1) out[book][number - 2].let { if (it.lastOrNull() is Part.Title) it.removeAt(it.lastIndex) else null } else null
            chapter = number; verse = null; refs = false
            if (title != null) out[book][number - 1].add(0, title)
        }
        for ((p, page) in pages.withIndex()) for (line in inOrder(page, body)) {
            var text = line.text.replace('\u2008', ' ').trim()
            var tail = line.tail
            if (line.y < page.height * 0.066f && text.lastOrNull()?.isDigit() == true || line.y < page.height * 0.066f && text.firstOrNull()?.isDigit() == true) continue
            if (line.size >= body * 1.4f && text.any { it.isLetter() } && tail == null) {
                val name = plain(text)
                if (book < 65 && titles[book + 1] in name) { book++; open(0) }
                continue
            }
            if (book < 0) continue
            val psalm = if (book == 18) Regex("^PSALMUL\\s+(\\d{1,3})").find(plain(text))?.groupValues?.get(1)?.toInt() else null
            if (psalm != null) { if (psalm == chapter + 1) open(psalm); continue }
            // The number of a chapter is printed large, in front of its first verse or alone.
            val big = tail?.let { t -> text.take(t).trim().toIntOrNull() } ?: text.toIntOrNull()?.takeIf { line.size > body * 1.4f }
            if (big != null && big <= chapters[book] && (big == chapter + 1 || big == chapter && verse == null)) {
                if (big != chapter) open(big)
                text = if (tail != null) text.substring(tail).trim() else ""
                tail = null
                if (text.isEmpty()) continue
                // A letter that looks like the number one.
                text = text.replace(Regex("^[lI](?=\\s?\\.)"), "1")
            }
            if (chapter == 0) { if (chapters[book] == 1 && verseStart.find(text)?.groupValues?.get(1) == "1") open(1) else if (line.size < body * 0.8f || verseStart.find(text) == null) continue else open(1) }
            if (chapter > chapters[book]) continue
            var parts = out[book][chapter - 1]
            fun small(s: String) {
                val first = s.firstOrNull() ?: return
                if (first in "*†‡") refs = true else if (note.containsMatchIn(s) && BibleReferences.passages(s, book, chapter).none { it.range.first < 4 }) refs = false
                if (refs) verse?.refs?.append(if (verse!!.refs.isEmpty()) "" else " ")?.append(s)
            }
            if (line.size < body * 0.8f && line.tail == null) { small(text); continue }
            val beside = tail?.let { text.substring(it).trim() }
            if (tail != null) text = text.take(tail).trim()
            val number = verseStart.find(text)
            var last = verse?.number ?: 0
            // The same number printed twice is a slip for the next.
            val n = number?.groupValues?.get(1)?.toInt()?.let { if (it == last && last > 0) it + 1 else it }
            // A chapter whose large number did not come through still begins again at one.
            if (n == 1 && last > 3 && chapter < chapters[book]) { open(chapter + 1); last = 0; parts = out[book][chapter - 1] }
            if (n != null && n > last && n <= last + 2) {
                if (n == last + 2) verse?.open = true
                verse = Verse(n, p).also { parts += Part.Words(it) }
                verse!!.lines += text.substring(number.value.length)
                refs = false
            } else if (line.size < body * 0.985f && line.tail == null && isTitle(line, page)) {
                val previous = parts.lastOrNull()
                if (previous is Part.Title && previous.page == p) previous.text.append(' ').append(text) else parts += Part.Title(StringBuilder(text), p)
            } else verse?.let { v ->
                // After the last words of the Bible only the pages of the publisher follow.
                if (book == 65 && chapter == 22 && p > v.page && page.lines.none { it.y < page.height * 0.066f && titles[65] in plain(it.text) }) return@let
                // A verse goes on after a title only in rare places; then the title belongs before it.
                v.lines += text
            }
            beside?.let(::small)
        }
        if (book != 65) return null

        val known = HashMap<String, Int>()
        out.forEach { b -> b.forEach { c -> c.forEach { part -> if (part is Part.Words) part.verse.lines.forEach { l -> word.findAll(l.trimEnd('-')).forEach { known.merge(it.value.lowercase(), 1, Int::plus) } } } } }
        val missing = ArrayList<Passage>()
        val starts = ArrayList<Int>()
        val all = ArrayList<Chapter>()
        out.forEachIndexed { b, cs ->
            starts += all.size
            cs.forEachIndexed { c, parts ->
                val name = if (b == 18) "Psalmul ${c + 1}" else "${names[b]} ${c + 1}"
                val blocks = ArrayList<Block>()
                var expected = 1
                parts.forEach { part ->
                    when (part) {
                        is Part.Title -> blocks += Block(BlockKind.HEADING, clean(part.text.toString()), part.page)
                        is Part.Words -> for (v in divided(part.verse, known, (c + 1).takeIf { b == 18 })) {
                            while (expected < v.number) missing += Passage(b, c + 1, expected++)
                            expected = v.number + 1
                            blocks += Block(BlockKind.PARAGRAPH, "${v.number} " + clean(v.lines.single()), v.page, verse = v.number)
                            if (v.refs.isNotEmpty()) blocks += Block(BlockKind.PARAGRAPH, clean(v.refs.toString()), v.page, SkipReason.FOOTNOTE)
                        }
                    }
                }
                if (expected == 1) missing += Passage(b, c + 1)
                all += Chapter(name, blocks.ifEmpty { listOf(Block(BlockKind.PARAGRAPH, "", null)) })
            }
        }
        return Reading(BookContent(title, author, Lang.RO, all, bible = starts), missing)
    }

    /** Between the titles of books a page has two columns; files do not always keep them in the order they are read. */
    private fun inOrder(page: PdfPage, body: Float): List<PdfLine> {
        val middle = page.width / 2
        val titles = page.lines.filter { it.size >= body * 1.4f && it.tail == null && it.x < middle && it.right > middle }.map { it.y }
        val sorted = page.lines.withIndex().sortedWith(compareBy<IndexedValue<PdfLine>> { l -> titles.count { it <= l.value.y } }.thenBy { if (it.value.x > middle - page.width * 0.03f) 1 else 0 }.thenBy { it.value.y }).toMutableList()
        // What stands on one line keeps the order of the file: the first verse, whose number reaches lower, and the second.
        var from = 0
        for (i in 1..sorted.size) if (i == sorted.size || kotlin.math.abs(sorted[i].value.y - sorted[i - 1].value.y) > 1.5f) {
            if (i - from > 1) sorted.subList(from, i).sortBy { it.index }
            from = i
        }
        return sorted.map { it.value }
    }

    /** Titles inside a chapter are printed in the middle of a column. */
    private fun isTitle(line: PdfLine, page: PdfPage): Boolean {
        val half = page.width / 2
        val middle = (line.x + line.right) / 2
        val column = if (middle < half) half * 0.58f else half * 1.42f
        return kotlin.math.abs(middle - column) < page.width * 0.04f && !line.text.trimEnd().endsWith("-")
    }

    private val word = Regex("[\\p{L}]+(?:-[\\p{L}]+)*")
    private val lastPart = Regex("([\\p{L}]+(?:-[\\p{L}]+)*)-$")
    private val firstPart = Regex("^[*†]*([\\p{L}]+(?:-[\\p{L}]+)*)")

    /** Joins the lines of a verse. Whether a hyphen at the end of one belongs to the word, the rest of the book tells. */
    private fun joined(lines: List<String>, known: Map<String, Int>): String {
        val out = StringBuilder()
        for (line in lines) {
            val end = lastPart.find(out)
            val start = firstPart.find(line)
            if (end != null && start != null) {
                val a = end.groupValues[1].lowercase(); val b = start.groupValues[1].lowercase()
                if ((known["$a-$b"] ?: 0) > (known[a + b] ?: 0)) out.append(line) else { out.setLength(out.length - 1); out.append(line) }
            } else if (out.endsWith("-") && out.length > 1 && out[out.length - 2].isLetter()) out.append(line)
            else { if (out.isNotEmpty()) out.append(' '); out.append(line) }
        }
        return out.toString()
    }

    /** A verse as one line. Where the next number is hidden in the middle of it, it is two. [psalm] has its large number printed among the words. */
    private fun divided(verse: Verse, known: Map<String, Int>, psalm: Int?): List<Verse> {
        val lines = if (psalm != null && verse.number == 1) verse.lines.map { it.replace(Regex("(?<!\\d)$psalm(?!\\d)"), " ").replace(Regex("(?<=\\p{L})-\\s+(?=\\p{Ll})"), "").trim() } else verse.lines
        val text = joined(lines, known)
        fun part(number: Int, text: String, refs: CharSequence) = Verse(number, verse.page).also { it.lines += text; it.refs.append(refs) }
        val next = verse.number + 1
        val split = if (!verse.open) null else Regex("(?<=[\\s.])\\p{L}?\\d?\\p{L}?\\.?$next\\.?\\s+(?=[\\p{L}„])").find(text)
        return if (split == null) listOf(part(verse.number, text, verse.refs))
        else listOf(part(verse.number, text.take(split.range.first).trim().replace("..", "."), ""), part(next, text.substring(split.range.last + 1), verse.refs))
    }

    private fun clean(s: String) = Language.fixDiacritics(s).replace(marks, "").replace(Regex("(?<=[\\p{L}-])1(?![\\d.:,])"), "l").replace(Regex("\\s+"), " ").replace(Regex(" +([,.;:!?”])"), "$1").replace(Regex("„ +"), "„").trim()

    /** The block where a passage begins, or null when it is not in this Bible. */
    fun find(content: BookContent, passage: Passage): Position? {
        val starts = content.bible ?: return null
        if (passage.chapter !in 1..chapters[passage.book]) return null
        val c = starts[passage.book] + passage.chapter - 1
        val b = content.chapters[c].blocks.indexOfFirst { (it.verse ?: 0) >= passage.verse }
        return if (b < 0) null else Position(c, b)
    }

    /** The verses of a passage, numbered. */
    fun verses(content: BookContent, passage: Passage): List<String> {
        val at = find(content, passage) ?: return emptyList()
        return content.chapters[at.chapter].blocks.filter { (it.verse ?: 0) in passage.verse..passage.last }.map { it.text }
    }

    /** Which book and chapter of the Bible a chapter of [content] is. */
    fun placeOf(content: BookContent, chapter: Int): Pair<Int, Int>? {
        val starts = content.bible ?: return null
        val b = starts.indexOfLast { it <= chapter }
        return if (b < 0) null else b to chapter - starts[b] + 1
    }
}
