package ro.voxify.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities

/** The part of a web page that is worth reading. [html] holds only simple tags; pictures keep their web address in `src`. */
class Article(val title: String, val author: String, val site: String, val lang: String, val url: String, val html: String, val images: List<String>) {

    /** An EPUB of the article, so that it is read, heard and marked like any other book. [pictures] are those that could be fetched. */
    fun epub(pictures: Map<String, ByteArray>): ByteArray {
        val body = Jsoup.parseBodyFragment(html).body()
        val files = LinkedHashMap<String, ByteArray>()
        body.select("img").forEach { img ->
            val data = pictures[img.attr("src")]
            val type = data?.let(::pictureType)
            if (type == null) img.remove() else {
                val name = "p${images.indexOf(img.attr("src"))}.$type"
                files["OEBPS/$name"] = data
                img.attr("src", name)
            }
        }
        val out = Document.OutputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
        body.ownerDocument()!!.outputSettings(out)
        fun x(s: String) = Entities.escape(s, out)
        val by = listOf(author, site).filter { it.isNotBlank() }.distinct().joinToString(", ")
        val text = """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${x(title)}</title></head><body><h1>${x(title)}</h1>${body.html()}</body></html>"""
        val items = files.keys.joinToString("") { f -> f.removePrefix("OEBPS/").let { """<item id="${it.substringBefore('.')}" href="$it" media-type="image/${it.substringAfter('.').replace("jpg", "jpeg")}"/>""" } }
        val opf = """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">${x(url)}</dc:identifier><dc:title>${x(title)}</dc:title><dc:creator>${x(by)}</dc:creator><dc:language>${x(lang.ifBlank { "ro" })}</dc:language><dc:source>${x(url)}</dc:source></metadata><manifest><item id="text" href="text.xhtml" media-type="application/xhtml+xml"/>$items</manifest><spine><itemref idref="text"/></spine></package>"""
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun put(name: String, data: ByteArray, stored: Boolean = false) {
                // The same page gives the same file, and so the same book.
                val entry = ZipEntry(name).apply { time = 315_619_200_000 }
                if (stored) { entry.method = ZipEntry.STORED; entry.size = data.size.toLong(); entry.crc = CRC32().apply { update(data) }.value }
                zip.putNextEntry(entry); zip.write(data); zip.closeEntry()
            }
            put("mimetype", "application/epub+zip".toByteArray(), stored = true)
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray())
            put("OEBPS/content.opf", opf.toByteArray())
            put("OEBPS/text.xhtml", text.toByteArray())
            files.forEach { (name, data) -> put(name, data) }
        }
        return bytes.toByteArray()
    }

    companion object {
        private val address = Regex("https?://[^\\s<>\"]+")
        private val clutter = Regex("comment|share|sharing|social|related|newsletter|promo|cookie|consent|sidebar|advert|\\bads?\\b|banner|subscri|recommend|recomand|popup|modal|breadcrumb|pagination|\\btags?\\b|byline-photo|citeste-si|read-?more", RegexOption.IGNORE_CASE)
        private val body = Regex("article|content|body|main|post|entry|story", RegexOption.IGNORE_CASE)
        private const val ENOUGH = 250

        /** The address in something shared, when the address is what was meant and not a text that mentions one. */
        fun link(shared: String): String? {
            val found = address.find(shared) ?: return null
            return found.value.trimEnd('.', ',', ')', ';').takeIf { shared.length - found.value.length < 300 && address.findAll(shared).count() == 1 }
        }

        private fun pictureType(b: ByteArray): String? = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
            b.size > 8 && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "png"
            b.size > 12 && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            b.size > 6 && String(b, 0, 3, Charsets.ISO_8859_1) == "GIF" -> "gif"
            else -> null
        }

        private fun Element.linked(): Float = text().length.let { all -> if (all == 0) 1f else select("a").sumOf { it.text().length }.toFloat() / all }
        private fun meta(doc: Document, vararg names: String) = names.firstNotNullOfOrNull { n -> doc.selectFirst("meta[property=$n], meta[name=$n]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() } }

        /** Null when the page has no article, or shows only its beginning to those who have not paid. */
        fun from(page: String, url: String): Article? {
            val doc = Jsoup.parse(page, url)
            val site = meta(doc, "og:site_name") ?: Regex("https?://(?:www\\.)?([^/:]+)").find(url)?.groupValues?.get(1).orEmpty()
            val heading = doc.selectFirst("article h1, main h1, h1")?.text()?.trim().orEmpty()
            val title = (meta(doc, "og:title", "twitter:title") ?: heading.ifEmpty { doc.title() }).let { t ->
                // "Title | Newspaper"
                listOf(" | ", " - ", " – ", " — ").firstNotNullOfOrNull { s -> t.substringBeforeLast(s).takeIf { it != t && t.substringAfterLast(s).trim().equals(site, true) } } ?: t
            }.trim().ifEmpty { site }
            val author = meta(doc, "author")?.takeIf { "://" !in it } ?: doc.selectFirst("[rel=author], [itemprop=author] [itemprop=name]")?.text()?.trim().orEmpty()

            doc.select("script, style, noscript, template, nav, aside, footer, form, iframe, button, input, select, svg, video, audio, object, [hidden], [aria-hidden=true], [role=navigation], [role=dialog], [role=complementary]").remove()
            doc.select("div, section, ul, ol, p, span, header").toList().filter { e ->
                val name = e.className() + " " + e.id()
                clutter.containsMatchIn(name) && !(body.containsMatchIn(name) && e.text().length > 1500)
            }.forEach { it.remove() }

            val root = find(doc) ?: return null
            val images = LinkedHashSet<String>()
            val html = StringBuilder()
            write(root, title, heading, html, images)
            if (Jsoup.parseBodyFragment(html.toString()).text().length < ENOUGH) return null
            return Article(title, author.take(80), site, doc.selectFirst("html")?.attr("lang").orEmpty().take(2).lowercase(), url, html.toString(), images.toList())
        }

        private fun find(doc: Document): Element? {
            doc.select("[itemprop=articleBody]").maxByOrNull { it.text().length }?.takeIf { it.text().length > ENOUGH * 2 }?.let { return it }
            val score = HashMap<Element, Float>()
            for (p in doc.select("p, pre, blockquote, li")) {
                val text = p.text()
                if (text.length < 25) continue
                val worth = (1 + text.count { it == ',' } + minOf(text.length / 100f, 4f)) * (1 - p.linked())
                val above: Element = p.parent() ?: continue
                score[above] = (score[above] ?: 0f) + worth
                val higher: Element = above.parent() ?: continue
                score[higher] = (score[higher] ?: 0f) + worth / 2
            }
            var best = score.maxByOrNull { (e, s) -> s * (1 - e.linked()) }?.key ?: return null
            // An article cut into sections has its paragraphs in several of them.
            while (true) {
                val up = best.parent() ?: break
                if (up.tagName() == "body" || up.tagName() == "html" || up.linked() > 0.35f) break
                val here = best.select("p").sumOf { it.text().length }
                if (up.select("p").sumOf { it.text().length } < here * 1.2f && !up.tagName().equals("article", true)) break
                best = up
            }
            return best
        }

        private val inline = setOf("em", "i", "strong", "b", "sub", "sup", "a", "span", "br", "code", "mark", "u", "small", "time", "abbr", "q", "cite", "font", "ins", "s", "del", "label", "wbr")

        private fun write(e: Element, title: String, heading: String, out: StringBuilder, images: MutableSet<String>) {
            fun x(s: String) = Entities.escape(s)
            fun paragraph(tag: String, text: String) { if (text.isNotBlank()) out.append("<$tag>").append(x(text.trim())).append("</$tag>") }
            val loose = StringBuilder()
            fun flush() { paragraph("p", loose.toString().replace(Regex("\\s+"), " ")); loose.clear() }
            for (node in e.childNodes()) {
                if (node is org.jsoup.nodes.TextNode) { loose.append(node.text()); continue }
                val c = node as? Element ?: continue
                val tag = c.tagName().lowercase()
                if (tag in inline && c.selectFirst("img, p, div") == null) { loose.append(if (tag == "br") "\n" else c.wholeText()); continue }
                flush()
                when (tag) {
                    "img" -> source(c)?.let { images += it; out.append("<img src=\"").append(x(it)).append("\"/>") }
                    "h1", "h2", "h3", "h4", "h5", "h6" -> c.text().let { if (it != title && it != heading) paragraph(if (tag == "h1") "h2" else tag, it) }
                    "p", "pre", "figcaption", "dt", "dd" -> { c.select("img").forEach { i -> source(i)?.let { images += it; out.append("<img src=\"").append(x(it)).append("\"/>") } }; paragraph("p", c.text()) }
                    "blockquote" -> { out.append("<blockquote>"); if (c.selectFirst("p") == null) paragraph("p", c.text()) else c.select("p").forEach { paragraph("p", it.text()) }; out.append("</blockquote>") }
                    // Lists of links are "read also", not part of the text.
                    "ul", "ol" -> if (c.linked() < 0.6f) { out.append("<$tag>"); c.children().forEach { paragraph("li", it.text()) }; out.append("</$tag>") }
                    "table" -> c.select("tr").forEach { r -> paragraph("p", r.children().joinToString("; ") { it.text() }) }
                    else -> if (c.linked() < 0.7f || c.selectFirst("img") != null) write(c, title, heading, out, images)
                }
            }
            flush()
        }

        /** Pages often load pictures only when they come into view, and keep the real address elsewhere. */
        private fun source(img: Element): String? {
            if (img.attr("width").toIntOrNull()?.let { it < 80 } == true) return null
            for (key in listOf("data-src", "data-lazy-src", "data-original", "src")) img.absUrl(key).takeIf { it.startsWith("http") }?.let { return it }
            return img.attr("srcset").ifEmpty { img.attr("data-srcset") }.split(',').lastOrNull()?.trim()?.substringBefore(' ')?.takeIf { it.startsWith("http") }
        }
    }
}
