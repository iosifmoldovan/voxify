package ro.voxify.core

import java.io.File
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

class ProtectedBookException : Exception("Book is protected by DRM")
class UnreadableBookException(message: String, cause: Throwable? = null) : Exception(message, cause)

class ParsedBook(val content: BookContent, val cover: ByteArray?)

/** [saveImage] stores a picture and returns the name used to find it again. */
class EpubParser(file: File, private val saveImage: (String, ByteArray) -> String? = { _, _ -> null }) {
    private val zip = try { ZipFile(file) } catch (e: Exception) { throw UnreadableBookException("Not an EPUB archive", e) }
    private val names = zip.entries().asSequence().map { it.name }.toSet()

    private class TocEntry(val path: String, val fragment: String?, val title: String)

    fun parse(): ParsedBook = zip.use {
        checkProtection()
        val container = xml("META-INF/container.xml") ?: throw UnreadableBookException("Missing container.xml")
        val opfPath = container.getElementsByTag("rootfile").firstOrNull()?.attr("full-path")
            ?: throw UnreadableBookException("Missing package path")
        val opf = xml(opfPath) ?: throw UnreadableBookException("Missing package file")
        val base = opfPath.substringBeforeLast('/', "")

        val manifest = opf.select("manifest > item").associateBy { it.attr("id") }
        fun path(item: Element) = resolve(base, item.attr("href"))
        val title = text(opf, "dc:title")
        val author = opf.getElementsByTag("dc:creator").joinToString(", ") { it.text().trim() }

        val navItem = manifest.values.firstOrNull { "nav" in it.attr("properties").split(' ') }
        val ncxItem = manifest[opf.selectFirst("spine")?.attr("toc")]
            ?: manifest.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
        val listed = navItem?.let { readNav(path(it)) }.orEmpty().ifEmpty { ncxItem?.let { readNcx(path(it)) }.orEmpty() }
        // A navigation list with a single "Start" is as good as none.
        val toc = listed.takeIf { it.size >= 2 }.orEmpty()

        val spine = opf.select("spine > itemref").filter { it.attr("linear") != "no" }.mapNotNull { manifest[it.attr("idref")] }
            .filter { it !== navItem }.map(::path)
        val documents = spine.mapNotNull { p -> html(p)?.let { p to it } }
        val sample = documents.drop(documents.size / 3).take(4).joinToString(" ") { it.second.text() }
        val declared = text(opf, "dc:language").lowercase()
        val lang = if (sample.length > 400) Language.detect(sample) else if (declared.startsWith("en")) Lang.EN else Lang.RO

        val chapters = Builder(toc, lang).build(documents)
        if (chapters.sumOf { c -> c.blocks.sumOf { it.text.length } } == 0) throw UnreadableBookException("No text in EPUB")

        val coverItem = manifest.values.firstOrNull { "cover-image" in it.attr("properties").split(' ') }
            ?: opf.select("metadata > meta[name=cover]").firstOrNull()?.let { manifest[it.attr("content")] }
            ?: manifest.values.firstOrNull { it.attr("media-type").startsWith("image/") && it.attr("id").contains("cover", true) }
        val cover = coverItem?.takeIf { it.attr("media-type").let { m -> m.startsWith("image/") && !m.contains("svg") } }?.let { bytes(path(it)) }
        ParsedBook(BookContent(title, author, lang, splitLongChapters(chapters, lang)), cover)
    }

    private fun checkProtection() {
        val encryption = xml("META-INF/encryption.xml") ?: return
        val fontOnly = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
        if (encryption.getElementsByTag("enc:EncryptionMethod").plus(encryption.getElementsByTag("EncryptionMethod"))
                .any { it.attr("Algorithm") !in fontOnly }
        ) throw ProtectedBookException()
    }

    private fun bytes(path: String): ByteArray? {
        val name = if (path in names) path else names.firstOrNull { it.equals(path, true) } ?: return null
        return zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
    }

    private fun xml(path: String): Document? = bytes(path)?.let { Jsoup.parse(it.inputStream(), charsetOf(it), "", Parser.xmlParser()) }
    private fun html(path: String): Document? = bytes(path)?.let {
        // HTML rules swallow everything after a self-closed <title/> or <a/>, both legal in XHTML.
        Jsoup.parse(openSelfClosed(String(it, charset(charsetOf(it)))))
    }

    private fun text(opf: Document, tag: String) = opf.getElementsByTag(tag).firstOrNull()?.text()?.trim().orEmpty()

    private fun resolve(base: String, href: String): String {
        val raw = href.substringBefore('#')
        // "reducere 50%.jpg" is not a valid address, but it is still the name of a file.
        val clean = try { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { raw }
        val parts = ArrayList<String>()
        (if (base.isEmpty()) clean else "$base/$clean").split('/').forEach {
            when (it) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts += it
            }
        }
        return parts.joinToString("/")
    }

    private fun entry(source: String, href: String, title: String): TocEntry? {
        if (title.isBlank() || href.isBlank()) return null
        return TocEntry(resolve(source.substringBeforeLast('/', ""), href), href.substringAfter('#', "").ifEmpty { null }, title.trim())
    }

    private fun usable(title: String, depth: Int) =
        depth <= 1 || Headings.isChapter(title) || Headings.number(title) != null || Headings.isReferences(title) || Headings.isContents(title)

    private fun readNav(path: String): List<TocEntry> {
        val doc = html(path) ?: return emptyList()
        val nav = doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" } ?: doc.selectFirst("nav") ?: return emptyList()
        return nav.select("a[href]").mapNotNull { a ->
            val depth = a.parents().count { it.normalName() == "ol" } - 1
            val title = a.text()
            if (!usable(title, depth.coerceAtLeast(0))) null else entry(path, a.attr("href"), title)
        }
    }

    private fun readNcx(path: String): List<TocEntry> {
        val doc = xml(path) ?: return emptyList()
        return doc.getElementsByTag("navPoint").mapNotNull { p ->
            val depth = p.parents().count { it.tagName() == "navPoint" }
            val label = p.children().firstOrNull { it.tagName() == "navLabel" }?.text().orEmpty()
            val src = p.children().firstOrNull { it.tagName() == "content" }?.attr("src").orEmpty()
            if (!usable(label, depth)) null else entry(path, src, label)
        }
    }

    private inner class Builder(toc: List<TocEntry>, private val lang: Lang) {
        private val byFile = toc.groupBy { it.path }
        private val hasToc = toc.isNotEmpty()
        private val chapters = ArrayList<Chapter>()
        private var title: String? = null
        private var blocks = ArrayList<Block>()
        private val inline = StringBuilder()
        private var path = ""
        private var skip: SkipReason? = null
        private var sectionSkip: SkipReason? = null
        private var sectionLevel = 6
        private var fragments = emptyMap<String, String>()
        private var headingSplit = 2

        fun build(documents: List<Pair<String, Document>>): List<Chapter> {
            val levels = documents.flatMap { (_, doc) ->
                (1..6).filter { level -> doc.body().select("h$level").isNotEmpty() }
            }
            headingSplit = if (levels.any { it <= 2 }) 2 else levels.minOrNull() ?: 2
            for ((file, doc) in documents) {
                path = file
                val entries = byFile[file].orEmpty()
                fragments = entries.filter { it.fragment != null }.associate { it.fragment!! to it.title }
                val present = ids(doc)
                val missing = entries.filter { it.fragment != null && it.fragment !in present }
                val whole = entries.firstOrNull { it.fragment == null } ?: missing.firstOrNull()
                if (whole != null) open(whole.title) else if (!hasToc) open(null)
                skip = documentSkip(doc)
                fragments[anchor(doc.body())]?.let { open(it) }
                walk(doc.body(), BlockKind.PARAGRAPH)
                flush(BlockKind.PARAGRAPH)
                skip = null
                sectionSkip = null
            }
            close()
            return mergeThin(chapters)
        }

        private fun ids(doc: Document): Set<String> {
            val found = HashSet<String>()
            for (el in doc.getAllElements()) {
                val id = anchor(el)
                if (id.isNotEmpty()) found += id
            }
            return found
        }

        private fun documentSkip(doc: Document): SkipReason? {
            val text = doc.body().text()
            val linked = doc.body().select("a[href]").sumOf { it.text().length }
            return when {
                doc.body().select("a[href]").size >= 5 && linked > text.length * 0.6 -> SkipReason.TOC
                text.length < 4000 && Headings.isImprint(text) -> SkipReason.FRONT_MATTER
                else -> null
            }
        }

        private fun open(name: String?) {
            flush(BlockKind.PARAGRAPH)
            close()
            title = name
            sectionSkip = if (name != null && Headings.isReferences(name)) SkipReason.BIBLIOGRAPHY else null
            sectionLevel = 6
        }

        private fun close() {
            if (blocks.isEmpty()) return
            val fallback = blocks.firstOrNull { it.kind == BlockKind.HEADING }?.text
                ?: if (chapters.isEmpty()) (if (lang == Lang.RO) "Început" else "Opening") else (if (lang == Lang.RO) "Secțiunea " else "Section ") + (chapters.size + 1)
            chapters += Chapter(title ?: fallback, blocks)
            blocks = ArrayList()
        }

        private fun flush(kind: BlockKind) {
            val text = squeeze(Language.fixDiacritics(inline.toString()), keepLines = true)
            inline.clear()
            if (text.isEmpty()) return
            if (isSceneBreak(text)) {
                blocks += Block(BlockKind.SCENE_BREAK, text)
                return
            }
            val heading = if (kind == BlockKind.HEADING) text.replace('\n', ' ') else text
            if (kind == BlockKind.HEADING && Headings.isReferences(heading)) {
                sectionSkip = SkipReason.BIBLIOGRAPHY
            }
            val reason = when {
                skip != null -> skip
                sectionSkip != null -> sectionSkip
                kind == BlockKind.HEADING && Headings.isContents(heading) -> SkipReason.TOC
                else -> null
            }
            blocks += Block(kind, heading, skip = reason)
        }

        private fun walk(node: Node, kind: BlockKind) {
            for (child in node.childNodes()) when (child) {
                is TextNode -> inline.append(child.wholeText.replace('\n', ' '))
                is Element -> element(child, kind)
            }
        }

        private fun element(el: Element, kind: BlockKind) {
            val type = el.attr("epub:type") + " " + el.attr("role").removePrefix("doc-")
            val name = el.normalName()
            if (isBlock(el) || name in headingNames) fragments[anchor(el)]?.let { openIfNew(it) }
            else fragments[anchor(el)]?.let { title ->
                // An anchor after the heading text still belongs to that heading.
                if (inline.isNotEmpty() && kind == BlockKind.HEADING) {
                    val held = inline.toString()
                    inline.clear()
                    open(title)
                    inline.append(held)
                } else openIfNew(title)
            }
            when {
                "pagebreak" in type || el.hasClass("pagenum") || el.hasClass("pagebreak") -> return
                "noteref" in type -> return
                el.hasClass("pg-boilerplate") || el.id() in gutenbergIds -> return
                name == "sup" && isNoteSup(el) -> return
                name == "a" && isNoteLink(el) -> return
            }
            val types = type.split(' ')
            val cells = if (name == "table") el.select("td, th").size else 0
            val special = when {
                types.any { it in noteTypes } -> SkipReason.FOOTNOTE
                "bibliography" in types || "index" in types -> SkipReason.BIBLIOGRAPHY
                "toc" in types -> SkipReason.TOC
                "copyright-page" in types -> SkipReason.FRONT_MATTER
                name == "table" && cells > 1 -> SkipReason.TABLE
                else -> null
            }
            when (name) {
                "script", "style", "head", "nav" -> return
                "br" -> { inline.append('\n'); return }
                "hr" -> { flush(kind); blocks += Block(BlockKind.SCENE_BREAK, "* * *"); return }
                "img", "image" -> { image(el, kind); return }
                "sup" -> { inline.append(raised(el.text())); return }
            }
            if (!isBlock(el)) {
                walk(el, kind)
                return
            }
            flush(kind)
            val outer = skip
            if (special != null) skip = skip ?: special
            val inner = when (name) {
                in headingNames -> BlockKind.HEADING
                "blockquote" -> BlockKind.QUOTE
                "li" -> BlockKind.LIST_ITEM
                else -> kind
            }
            if (name in headingNames) {
                val level = name[1] - '0'
                if (sectionSkip == SkipReason.BIBLIOGRAPHY && level <= sectionLevel && !Headings.isReferences(el.text())) {
                    sectionSkip = null
                }
                if (Headings.isReferences(el.text())) sectionLevel = level
            }
            if (name == "table" && cells <= 1) walk(el, inner)
            else if (name == "tr") inline.append(el.children().joinToString(" · ") { it.text() })
            else walk(el, inner)
            flush(inner)
            skip = outer
            if (!hasToc && name in headingNames && (name[1] - '0') <= headingSplit) {
                val heading = blocks.lastOrNull()?.takeIf { it.kind == BlockKind.HEADING } ?: return
                blocks.removeAt(blocks.lastIndex)
                open(heading.text)
                blocks += heading
            }
        }

        private fun openIfNew(name: String) {
            if (blocks.any { it.text.isNotEmpty() } || title != name) open(name)
        }

        private fun isNoteSup(el: Element): Boolean {
            val mark = el.text().trim()
            if (el.select("a[href]").isNotEmpty() && noteMark.matches(mark)) return true
            if (noteSymbol.matches(mark)) return true
            if (!noteDigits.matches(mark)) return false
            val prev = inline.trimEnd()
            val word = prev.takeLastWhile { it.isLetter() }
            return word.length > 1
        }

        private fun isNoteLink(el: Element): Boolean {
            val mark = el.text().trim()
            if (!noteDigits.matches(mark) && !noteSymbol.matches(mark)) return false
            if ('#' !in el.attr("href") && "noteref" !in el.attr("epub:type")) return false
            val prev = inline.lastOrNull() ?: return false
            return !prev.isWhitespace()
        }

        private fun image(el: Element, kind: BlockKind) {
            val href = el.attr("src").ifEmpty { el.attr("xlink:href") }.ifEmpty { el.attr("href") }
            if (href.isEmpty() || href.startsWith("data:")) return
            val source = resolve(path.substringBeforeLast('/', ""), href)
            val data = bytes(source) ?: return
            if (data.size < 2_000) return
            val saved = saveImage(source.replace('/', '_'), data) ?: return
            flush(kind)
            blocks += Block(BlockKind.IMAGE, "", image = saved)
        }

        private fun isBlock(el: Element) = el.isBlock || el.normalName() in blockNames
    }

    private companion object {
        val noteMark = Regex("[\\[(]?(?:\\d{1,3}|[*†‡]+|[a-z])[\\])]?")
        val noteDigits = Regex("[\\[(]?\\d{1,3}[\\])]?")
        val noteSymbol = Regex("[\\[(]?[*†‡]+[\\])]?")
        val noteTypes = setOf("footnote", "footnotes", "endnote", "endnotes", "rearnote", "rearnotes")
        val headingNames = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        val blockNames = setOf("section", "article", "aside", "header", "footer", "main", "figure", "figcaption", "table", "tr", "tbody", "dt", "dd", "body")
        val gutenbergIds = setOf("pg-header", "pg-footer", "pg-start-separator", "pg-end-separator")
        val voidTags = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "image", "input", "link", "meta", "param", "source", "track", "wbr",
        )
        val raisedDigits = charArrayOf('⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹')

        fun raised(text: String) = buildString(text.length) {
            for (c in text) append(if (c in '0'..'9') raisedDigits[c - '0'] else c)
        }

        fun anchor(el: Element): String {
            val id = el.id()
            if (id.isNotEmpty()) return id
            return if (el.normalName() == "a") el.attr("name") else ""
        }

        fun charsetOf(data: ByteArray): String {
            val n = minOf(data.size, 400)
            val head = String(data, 0, n, Charsets.ISO_8859_1)
            declared(head, "encoding")?.let { return it }
            declared(head, "charset")?.let { return it }
            return "UTF-8"
        }

        fun declared(head: String, key: String): String? {
            val at = head.indexOf(key, ignoreCase = true)
            if (at < 0) return null
            var i = at + key.length
            while (i < head.length && (head[i] == ' ' || head[i] == '=' || head[i] == '"' || head[i] == '\'')) i++
            val start = i
            while (i < head.length && (head[i].isLetterOrDigit() || head[i] == '-' || head[i] == '_')) i++
            val name = head.substring(start, i)
            return name.takeIf { it.isNotEmpty() && runCatching { Charset.forName(it) }.isSuccess }
        }

        /** One pass over the whole file: `<a id="x"/>` becomes `<a id="x"></a>`. */
        fun openSelfClosed(html: String): String {
            val out = StringBuilder(html.length + 64)
            var copied = 0
            var end = html.indexOf("/>")
            while (end >= 0) {
                val start = html.lastIndexOf('<', end)
                val raw = if (start < copied) "" else html.substring(start + 1, end).takeWhile { !it.isWhitespace() && it != '/' }
                val name = raw.lowercase()
                if (name.isNotEmpty() && name[0].isLetter() && name !in voidTags && html.indexOf('>', start) == end + 1) {
                    out.append(html, copied, end).append("></").append(raw).append('>')
                    copied = end + 2
                }
                end = html.indexOf("/>", end + 2)
            }
            return out.append(html, copied, html.length).toString()
        }

        fun thin(chapter: Chapter): Boolean {
            val spoken = chapter.blocks.filter { it.isSpoken && it.kind != BlockKind.IMAGE && it.kind != BlockKind.SCENE_BREAK }
            return spoken.none { it.kind != BlockKind.HEADING } && spoken.size <= 1
        }

        fun labelOnly(title: String): Boolean {
            val bare = title.trim().trim('.', ':', ' ')
            return bare.length <= 4 && Headings.number(title) != null
        }

        fun mergeThin(chapters: List<Chapter>): List<Chapter> {
            if (chapters.size < 2) return chapters
            val out = ArrayList<Chapter>()
            var pending: Chapter? = null
            fun pick(a: String, b: String) = if (labelOnly(b) && !labelOnly(a)) a else b
            for (chapter in chapters) {
                val held = pending
                if (held != null) {
                    pending = Chapter(pick(held.title, chapter.title), held.blocks + chapter.blocks)
                    if (!thin(pending!!)) {
                        out += pending!!
                        pending = null
                    }
                } else if (thin(chapter) && chapter.blocks.any { it.text.isNotEmpty() || it.image != null }) {
                    pending = chapter
                } else out += chapter
            }
            pending?.let { leftover ->
                if (out.isEmpty()) out += leftover
                else {
                    val last = out.removeAt(out.lastIndex)
                    out += Chapter(pick(last.title, leftover.title), last.blocks + leftover.blocks)
                }
            }
            return out
        }
    }
}
