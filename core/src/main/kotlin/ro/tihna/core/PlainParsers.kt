package ro.tihna.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

private fun chaptersFrom(blocks: List<Block>, lang: Lang): List<Chapter> {
    val chapters = ArrayList<Chapter>()
    var title = if (lang == Lang.RO) "Început" else "Opening"
    var current = ArrayList<Block>()
    var references = false
    for (block in blocks) {
        if (block.kind == BlockKind.HEADING && (Headings.isChapter(block.text) || Headings.isReferences(block.text) || current.sumOf { it.text.length } > 1500)) {
            if (current.isNotEmpty()) chapters += Chapter(title, current)
            current = ArrayList()
            title = block.text
            references = Headings.isReferences(block.text)
        }
        current += if (references) block.copy(skip = SkipReason.BIBLIOGRAPHY) else block
    }
    if (current.isNotEmpty()) chapters += Chapter(title, current)
    return splitLongChapters(chapters, lang)
}

object DocxParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val zip = try { ZipFile(file) } catch (e: Exception) { throw UnreadableBookException("Not a DOCX archive", e) }
        zip.use {
            fun xml(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { Jsoup.parse(it, "UTF-8", "", Parser.xmlParser()) } }
            val document = xml("word/document.xml") ?: throw UnreadableBookException("Missing document.xml")
            val headingStyles = xml("word/styles.xml")?.getElementsByTag("w:style").orEmpty()
                .filter { s -> s.getElementsByTag("w:name").firstOrNull()?.attr("w:val")?.lowercase()?.let { it.startsWith("heading") || it == "title" } == true }
                .map { it.attr("w:styleId") }.toSet()
            val blocks = document.getElementsByTag("w:p").mapNotNull { p ->
                val text = buildString {
                    p.getAllElements().forEach { el ->
                        when (el.tagName()) {
                            "w:t" -> append(el.wholeText())
                            "w:tab" -> append(' ')
                            "w:br" -> append('\n')
                        }
                    }
                }.trim()
                if (text.isEmpty()) return@mapNotNull null
                val style = p.getElementsByTag("w:pStyle").firstOrNull()?.attr("w:val").orEmpty()
                val inTable = p.parents().any { it.tagName() == "w:tbl" }
                when {
                    style in headingStyles || (Headings.isChapter(text) && text.length < 60 && text.last() != '.') -> Block(BlockKind.HEADING, text)
                    style.startsWith("TOC") -> Block(BlockKind.PARAGRAPH, text, skip = SkipReason.TOC)
                    p.getElementsByTag("w:numPr").isNotEmpty() -> Block(BlockKind.LIST_ITEM, text)
                    else -> Block(BlockKind.PARAGRAPH, text, skip = if (inTable) SkipReason.TABLE else null)
                }
            }.map { it.copy(text = Language.fixDiacritics(it.text)) }
            if (blocks.isEmpty()) throw UnreadableBookException("Empty DOCX")
            val core = xml("docProps/core.xml")
            val title = core?.getElementsByTag("dc:title")?.firstOrNull()?.text().orEmpty().ifBlank { fallbackTitle }
            val author = core?.getElementsByTag("dc:creator")?.firstOrNull()?.text().orEmpty()
            val lang = Language.detect(blocks.joinToString(" ") { it.text })
            return ParsedBook(BookContent(title, author, lang, chaptersFrom(blocks, lang)), null)
        }
    }
}

object TxtParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val text = decode(file.readBytes()).replace("\r\n", "\n").replace('\r', '\n').trim('\uFEFF', ' ', '\n')
        if (text.isBlank()) throw UnreadableBookException("Empty text")
        val lines = text.lines()
        val gaps = lines.indices.count { it > 0 && lines[it].isBlank() && lines[it - 1].isNotBlank() }
        val paragraphs = if (gaps >= 3) groups(lines).map { it.joinToString(" ") { l -> l.trim() } } else lines
        val blocks = paragraphs.map { Language.fixDiacritics(it.trim()) }.filter { it.isNotEmpty() }.map {
            when {
                isSceneBreak(it) -> Block(BlockKind.SCENE_BREAK, it)
                Headings.isChapter(it) && it.length < 60 && it.last() !in ".,;" || Headings.isReferences(it) -> Block(BlockKind.HEADING, it)
                else -> Block(BlockKind.PARAGRAPH, it)
            }
        }
        val lang = Language.detect(text)
        return ParsedBook(BookContent(fallbackTitle, "", lang, chaptersFrom(blocks, lang)), null)
    }

    /** Runs of lines between blank ones. */
    private fun groups(lines: List<String>): List<List<String>> {
        val out = ArrayList<ArrayList<String>>()
        var open = false
        for (line in lines) {
            if (line.isBlank()) { open = false; continue }
            if (!open) out += ArrayList<String>()
            out.last() += line
            open = true
        }
        return out
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.size > 1 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return bytes.toString(Charsets.UTF_16)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            bytes.toString(Charset.forName("windows-1250"))
        }
    }
}
