package ro.voxify.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.parser.Parser

private fun chaptersFrom(blocks: List<Block>, lang: Lang): List<Chapter> {
    val chapters = ArrayList<Chapter>()
    var title = if (lang == Lang.RO) "Început" else "Opening"
    var current = ArrayList<Block>()
    var references = false
    for (block in blocks) {
        val heading = block.kind == BlockKind.HEADING
        if (heading && references && !Headings.isReferences(block.text)) references = false
        val opens = heading && (
            Headings.isChapter(block.text) || Headings.isReferences(block.text) || Headings.number(block.text) != null ||
                current.sumOf { it.text.length } > 1500
            )
        if (opens) {
            if (current.isNotEmpty()) chapters += Chapter(title, current)
            current = ArrayList()
            title = block.text
            references = Headings.isReferences(block.text)
        }
        current += if (references) block.copy(skip = block.skip ?: SkipReason.BIBLIOGRAPHY) else block
    }
    if (current.isNotEmpty()) chapters += Chapter(title, current)
    return splitLongChapters(chapters, lang)
}

/** Marks numbered titles that count up as chapters, and hides a contents list that only repeats them. */
private fun withNumberedChapters(blocks: List<Block>): List<Block> {
    val numbers = ArrayList<Int>()
    val at = ArrayList<Int>()
    var offset = 0
    val candidates = ArrayList<Int>()
    for (i in blocks.indices) {
        val text = blocks[i].text
        val n = Headings.number(text)
        if (n != null && text.length < 90 && blocks[i].kind != BlockKind.SCENE_BREAK) {
            candidates += i
            numbers += n
            at += offset
        }
        offset += text.length
    }
    val chosen = chapterRun(numbers, at)
    val chapterAt = chosen.map { candidates[it] }.toSet()
    val marked = blocks.mapIndexed { i, block ->
        if (i in chapterAt) block.copy(kind = BlockKind.HEADING, skip = null) else block
    }.toMutableList()
    var i = 0
    while (i < marked.size) {
        if (!Headings.isContents(marked[i].text)) { i++; continue }
        marked[i] = marked[i].copy(kind = BlockKind.HEADING, skip = SkipReason.TOC)
        var j = i + 1
        while (j < marked.size) {
            val title = marked[j].text.length < 90 && (
                Headings.isChapter(marked[j].text) || Headings.number(marked[j].text) != null || marked[j].kind == BlockKind.HEADING
                )
            if (!title) break
            val next = marked.getOrNull(j + 1)
            val nextTitle = next != null && next.text.length < 90 && (
                Headings.isChapter(next.text) || Headings.number(next.text) != null || next.kind == BlockKind.HEADING || Headings.isContents(next.text)
                )
            if (next != null && !nextTitle) break
            marked[j] = marked[j].copy(skip = SkipReason.TOC)
            j++
        }
        i = j
    }
    return marked
}

object DocxParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val zip = try { ZipFile(file) } catch (e: Exception) { throw UnreadableBookException("Not a DOCX archive", e) }
        zip.use {
            fun xml(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { Jsoup.parse(it, "UTF-8", "", Parser.xmlParser()) } }
            val document = xml("word/document.xml") ?: throw UnreadableBookException("Missing document.xml")
            val styles = xml("word/styles.xml")
            val headingStyles = styles?.getElementsByTag("w:style").orEmpty()
                .filter { s -> styleName(s).let { it.startsWith("heading") || it == "title" } }
                .map { it.attr("w:styleId") }.toSet()
            val tocStyles = styles?.getElementsByTag("w:style").orEmpty()
                .filter { s ->
                    val name = styleName(s)
                    val id = s.attr("w:styleId")
                    name.startsWith("toc") || name.contains("cuprins") || id.startsWith("TOC", true) || id.startsWith("Cuprins", true)
                }
                .map { it.attr("w:styleId") }.toSet()
            val blocks = ArrayList<Block>()
            val body = document.getElementsByTag("w:body").firstOrNull() ?: document
            collect(body, headingStyles, tocStyles, blocks)
            val numbered = withNumberedChapters(blocks.map { it.copy(text = Language.fixDiacritics(it.text)) })
            if (numbered.isEmpty()) throw UnreadableBookException("Empty DOCX")
            val core = xml("docProps/core.xml")
            val title = core?.getElementsByTag("dc:title")?.firstOrNull()?.text().orEmpty().ifBlank { fallbackTitle }
            val author = core?.getElementsByTag("dc:creator")?.firstOrNull()?.text().orEmpty()
            val lang = Language.detect(numbered.joinToString(" ") { it.text })
            return ParsedBook(BookContent(title, author, lang, chaptersFrom(numbered, lang)), null)
        }
    }

    private fun styleName(style: Element) = style.getElementsByTag("w:name").firstOrNull()?.attr("w:val")?.lowercase().orEmpty()

    private fun collect(node: Element, headingStyles: Set<String>, tocStyles: Set<String>, blocks: MutableList<Block>) {
        for (child in node.children()) {
            val tag = child.tagName().lowercase()
            when {
                tag == "mc:fallback" -> Unit
                tag == "w:tbl" -> table(child, headingStyles, tocStyles, blocks)
                tag == "w:p" -> paragraph(child, headingStyles, tocStyles, inTable = false, blocks)
                else -> collect(child, headingStyles, tocStyles, blocks)
            }
        }
    }

    private fun table(table: Element, headingStyles: Set<String>, tocStyles: Set<String>, blocks: MutableList<Block>) {
        val cells = table.getElementsByTag("w:tc")
        val layout = cells.size <= 1
        for (cell in cells) {
            // Tables and text boxes inside this cell come up by themselves.
            for (p in cell.getElementsByTag("w:p")) if (belongsTo(p, cell)) paragraph(p, headingStyles, tocStyles, inTable = !layout, blocks)
        }
    }

    private fun belongsTo(p: Element, cell: Element): Boolean {
        val container = p.parents().first { it === cell || it.tagName().lowercase() in setOf("w:tc", "w:p", "mc:fallback") }
        return container === cell
    }

    private fun paragraph(p: Element, headingStyles: Set<String>, tocStyles: Set<String>, inTable: Boolean, blocks: MutableList<Block>) {
        val boxes = ArrayList<Element>()
        val text = paragraphText(p, boxes).trim()
        if (text.isNotEmpty()) {
            val style = p.getElementsByTag("w:pStyle").firstOrNull()?.attr("w:val").orEmpty()
            blocks += when {
                style in tocStyles || Headings.isContents(text) -> Block(BlockKind.HEADING, text, skip = SkipReason.TOC)
                style in headingStyles || (Headings.isChapter(text) && text.length < 60 && text.last() != '.') -> Block(BlockKind.HEADING, text)
                p.getElementsByTag("w:numPr").isNotEmpty() -> Block(BlockKind.LIST_ITEM, text)
                else -> Block(BlockKind.PARAGRAPH, text, skip = if (inTable) SkipReason.TABLE else null)
            }
        }
        for (box in boxes) collect(box, headingStyles, tocStyles, blocks)
    }

    private fun paragraphText(p: Element, boxes: MutableList<Element>): String {
        val out = StringBuilder()
        fun walk(node: Node) {
            if (node !is Element) return
            when (node.tagName().lowercase()) {
                "mc:fallback" -> return
                "w:txbxcontent" -> { boxes.add(node); return }
                "w:t" -> out.append(node.wholeText())
                "w:tab" -> out.append(' ')
                "w:br" -> out.append('\n')
                "w:nobreakhyphen" -> out.append('-')
                else -> node.childNodes().forEach(::walk)
            }
        }
        p.childNodes().forEach(::walk)
        return out.toString()
    }
}

object TxtParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val text = decode(file.readBytes()).replace("\r\n", "\n").replace('\r', '\n').trim('\uFEFF', ' ', '\n')
        if (text.isBlank()) throw UnreadableBookException("Empty text")
        val lines = gutenberg(text.lines())
        val joiner = LineJoiner(lines.asSequence())
        val paragraphs = paragraphs(lines, joiner)
        val raw = paragraphs.map { Language.fixDiacritics(it.trim()) }.filter { it.isNotEmpty() }.map {
            when {
                isSceneBreak(it) -> Block(BlockKind.SCENE_BREAK, it)
                Headings.isContents(it) -> Block(BlockKind.HEADING, it, skip = SkipReason.TOC)
                isHeading(it) -> Block(BlockKind.HEADING, it)
                else -> Block(BlockKind.PARAGRAPH, it)
            }
        }
        val blocks = withNumberedChapters(raw)
        val lang = Language.detect(text)
        return ParsedBook(BookContent(fallbackTitle, "", lang, chaptersFrom(blocks, lang)), null)
    }

    private fun isHeading(text: String) =
        text.length < 60 && text.last() !in ".,;!?" && (Headings.isChapter(text) || Headings.isReferences(text) || Headings.isContents(text))

    private fun gutenberg(lines: List<String>): List<String> {
        val start = lines.indexOfFirst { gutenbergMark(it, "START") }
        val end = lines.indexOfFirst { gutenbergMark(it, "END") }
        if (start < 0 && end < 0) return lines
        val from = if (start >= 0) start + 1 else 0
        val to = if (end > from) end else lines.size
        return lines.subList(from, to)
    }

    private fun gutenbergMark(line: String, kind: String): Boolean {
        val t = line.trim()
        return t.startsWith("***") && t.contains("PROJECT GUTENBERG", ignoreCase = true) && t.contains(kind)
    }

    private fun paragraphs(lines: List<String>, joiner: LineJoiner): List<String> {
        val lengths = lines.filter { it.isNotBlank() }.map { it.trim().length }.sorted()
        if (lengths.isEmpty()) return emptyList()
        val median = lengths[lengths.size / 2]
        val wrap = lengths.filter { it >= 40 }.let { if (it.size < 3) median else it[it.size / 2] }
        val wrapped = wrap in 40..100 && median <= wrap
        return if (wrapped) wrappedParagraphs(lines, joiner, wrap) else plainParagraphs(lines, joiner)
    }

    private fun plainParagraphs(lines: List<String>, joiner: LineJoiner): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) { out += buf.toString(); buf.clear() }
        }
        for (line in lines) {
            if (line.isBlank()) { flush(); continue }
            val trimmed = line.trim()
            if (buf.isNotEmpty() && buf.last() == '-' && trimmed.firstOrNull()?.isLetter() == true) joiner.append(buf, trimmed)
            else {
                flush()
                buf.append(trimmed)
            }
        }
        flush()
        return out
    }

    private fun wrappedParagraphs(lines: List<String>, joiner: LineJoiner, wrap: Int): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) { out += buf.toString(); buf.clear() }
        }
        fun add(line: String) {
            if (buf.isEmpty()) buf.append(line) else joiner.append(buf, line)
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) { flush(); i++; continue }
            val trimmed = line.trim()
            if (isDialogue(trimmed) || isHeading(trimmed) || isSceneBreak(trimmed) || Headings.number(trimmed) != null && trimmed.length < 90) {
                flush()
                out += trimmed
                i++
                continue
            }
            if (verseStart(lines, i, wrap)) {
                flush()
                val verse = ArrayList<String>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].trim().length < wrap * 0.75 && !isDialogue(lines[i].trim())) {
                    verse += lines[i].trim()
                    i++
                }
                out += verse.joinToString("\n")
                continue
            }
            val indented = line.firstOrNull()?.isWhitespace() == true
            if (indented && buf.isNotEmpty()) flush()
            add(trimmed)
            i++
        }
        flush()
        return out
    }

    private fun verseStart(lines: List<String>, i: Int, wrap: Int): Boolean {
        var n = 0
        var j = i
        while (j < lines.size && lines[j].isNotBlank()) {
            val t = lines[j].trim()
            if (t.length >= wrap * 0.75 || isDialogue(t)) break
            n++
            j++
        }
        return n >= 3
    }

    private fun isDialogue(line: String): Boolean {
        val c = line.firstOrNull() ?: return false
        return c in "–—-„\"«"
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.size > 1 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return bytes.toString(Charsets.UTF_16BE)
        if (bytes.size > 1 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return bytes.toString(Charsets.UTF_16LE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            bytes.toString(Charset.forName("windows-1250"))
        }
    }
}
