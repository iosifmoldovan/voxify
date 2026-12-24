package ro.tihna.core

import java.io.File
import java.net.URLDecoder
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
        val toc = navItem?.let { readNav(path(it)) }.orEmpty().ifEmpty { ncxItem?.let { readNcx(path(it)) }.orEmpty() }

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

    private fun xml(path: String): Document? = bytes(path)?.let { Jsoup.parse(it.inputStream(), null, "", Parser.xmlParser()) }
    private fun html(path: String): Document? = bytes(path)?.let {
        // HTML rules swallow everything after a self-closed <title/> or <a/>, both legal in XHTML.
        Jsoup.parse(openSelfClosed(it.toString(Charsets.UTF_8)))
    }

    private fun text(opf: Document, tag: String) = opf.getElementsByTag(tag).firstOrNull()?.text()?.trim().orEmpty()

    private fun resolve(base: String, href: String): String {
        val clean = URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8")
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

    private fun readNav(path: String): List<TocEntry> {
        val doc = html(path) ?: return emptyList()
        val nav = doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" } ?: doc.selectFirst("nav") ?: return emptyList()
        return nav.select("a[href]").filter { a -> a.parents().count { it.normalName() == "ol" } <= 2 }
            .mapNotNull { entry(path, it.attr("href"), it.text()) }
    }

    private fun readNcx(path: String): List<TocEntry> {
        val doc = xml(path) ?: return emptyList()
        return doc.getElementsByTag("navPoint").filter { p -> p.parents().count { it.tagName() == "navPoint" } < 2 }.mapNotNull { p ->
            val label = p.children().firstOrNull { it.tagName() == "navLabel" }?.text().orEmpty()
            val src = p.children().firstOrNull { it.tagName() == "content" }?.attr("src").orEmpty()
            entry(path, src, label)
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
        private var fragments = emptyMap<String, String>()

        fun build(documents: List<Pair<String, Document>>): List<Chapter> {
            for ((file, doc) in documents) {
                path = file
                val entries = byFile[file].orEmpty()
                fragments = entries.filter { it.fragment != null }.associate { it.fragment!! to it.title }
                val whole = entries.firstOrNull { it.fragment == null }
                if (whole != null) open(whole.title) else if (!hasToc) open(null)
                skip = documentSkip(doc)
                walk(doc.body(), BlockKind.PARAGRAPH)
                flush(BlockKind.PARAGRAPH)
                skip = null
            }
            close()
            return chapters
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
            if (kind == BlockKind.HEADING && Headings.isReferences(text)) sectionSkip = SkipReason.BIBLIOGRAPHY
            blocks += Block(kind, if (kind == BlockKind.HEADING) text.replace('\n', ' ') else text, skip = skip ?: sectionSkip)
        }

        private fun walk(node: Node, kind: BlockKind) {
            for (child in node.childNodes()) when (child) {
                is TextNode -> inline.append(child.wholeText.replace('\n', ' '))
                is Element -> element(child, kind)
            }
        }

        private fun element(el: Element, kind: BlockKind) {
            val type = el.attr("epub:type") + " " + el.attr("role").removePrefix("doc-")
            fragments[el.id()]?.let { if (blocks.any { b -> b.text.isNotEmpty() } || title != it) open(it) }
            when {
                "pagebreak" in type || el.hasClass("pagenum") || el.hasClass("pagebreak") -> return
                "noteref" in type -> return
                el.normalName() == "sup" && noteMark.matches(el.text().trim()) -> return
            }
            val name = el.normalName()
            val types = type.split(' ')
            val special = when {
                types.any { it in noteTypes } -> SkipReason.FOOTNOTE
                "bibliography" in types || "index" in types -> SkipReason.BIBLIOGRAPHY
                "toc" in types -> SkipReason.TOC
                "copyright-page" in types -> SkipReason.FRONT_MATTER
                name == "table" -> SkipReason.TABLE
                else -> null
            }
            when (name) {
                "script", "style", "head", "nav" -> return
                "br" -> { inline.append('\n'); return }
                "hr" -> { flush(kind); blocks += Block(BlockKind.SCENE_BREAK, "* * *"); return }
                "img", "image" -> { image(el, kind); return }
            }
            if (!isBlock(el)) {
                walk(el, kind)
                return
            }
            flush(kind)
            val outer = skip
            if (special != null) skip = skip ?: special
            val inner = when (name) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> BlockKind.HEADING
                "blockquote" -> BlockKind.QUOTE
                "li" -> BlockKind.LIST_ITEM
                else -> kind
            }
            if (name == "tr") inline.append(el.children().joinToString(" · ") { it.text() }) else walk(el, inner)
            flush(inner)
            skip = outer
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
        val noteTypes = setOf("footnote", "footnotes", "endnote", "endnotes", "rearnote", "rearnotes")
        val blockNames = setOf("section", "article", "aside", "header", "footer", "main", "figure", "figcaption", "table", "tr", "tbody", "dt", "dd", "body")
        val selfClosing = setOf("title", "a", "script", "style", "div", "p", "span", "i", "b", "em")

        /** One pass over the whole file: `<a id="x"/>` becomes `<a id="x"></a>`. */
        fun openSelfClosed(html: String): String {
            val out = StringBuilder(html.length + 64)
            var copied = 0
            var end = html.indexOf("/>")
            while (end >= 0) {
                val start = html.lastIndexOf('<', end)
                val name = if (start < copied) "" else html.substring(start + 1, end).takeWhile { !it.isWhitespace() }
                if (name in selfClosing && html.indexOf('>', start) == end + 1) {
                    out.append(html, copied, end).append("></").append(name).append('>')
                    copied = end + 2
                }
                end = html.indexOf("/>", end + 2)
            }
            return out.append(html, copied, html.length).toString()
        }
    }
}
