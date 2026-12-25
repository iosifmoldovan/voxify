package ro.voxify.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Files as they come from publishers, converters and people. */
class BookFilesTest {
    private fun zip(files: Map<String, ByteArray>): File = File.createTempFile("book", ".zip").apply {
        deleteOnExit()
        ZipOutputStream(outputStream()).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    private fun epub(toc: String?, vararg texts: String, charset: String = "UTF-8", prolog: String = ""): List<Chapter> {
        val ids = texts.indices.map { "f$it" }
        val files = linkedMapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""".toByteArray(),
            "book.opf" to """<package><metadata><dc:title>T</dc:title><dc:language>ro</dc:language></metadata><manifest>${
                ids.joinToString("") { """<item id="$it" href="$it.xhtml"/>""" }
            }${if (toc != null) """<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""" else ""}</manifest><spine toc="ncx">${
                ids.joinToString("") { """<itemref idref="$it"/>""" }
            }</spine></package>""".toByteArray(),
        )
        if (toc != null) files["toc.ncx"] = "<ncx><navMap>$toc</navMap></ncx>".toByteArray()
        texts.forEachIndexed { i, t -> files["f$i.xhtml"] = "$prolog<html><head><title/></head><body>$t</body></html>".toByteArray(charset(charset)) }
        return EpubParser(zip(files)).parse().content.chapters
    }

    private fun point(title: String, src: String, inner: String = "") =
        """<navPoint><navLabel><text>$title</text></navLabel><content src="$src"/>$inner</navPoint>"""

    private fun List<Chapter>.spoken() = flatMap { it.blocks }.filter { it.isSpoken && it.kind != BlockKind.SCENE_BREAK }.map { it.text }
    private fun List<Chapter>.titles() = map { it.title }

    @Test fun nestedNavigationWithSeveralChaptersInOneFile() {
        val toc = point("Partea I", "f0.xhtml", point("Capitolul 1", "f0.xhtml#c1", point("Capitolul 2", "f0.xhtml#c2") + point("O secțiune", "f0.xhtml#s"))) + point("Partea a II-a", "f1.xhtml#p2")
        val chapters = epub(
            toc,
            """<h1>Partea I</h1><h2>Capitolul 1<a id="c1"></a></h2><p>Unu.</p><h2 id="c2">Capitolul 2</h2><p>Doi.</p><h3 id="s">O secțiune</h3><p>Trei.</p>""",
            """<div><p>Fără țintă în pagină.</p></div>""",
        )
        assertEquals(listOf("Capitolul 1", "Capitolul 2", "Partea a II-a"), chapters.titles())
        assertEquals(listOf("Partea I", "Capitolul 1", "Unu."), chapters[0].blocks.map { it.text })
        assertEquals(listOf("Doi.", "O secțiune", "Trei."), chapters[1].blocks.drop(1).map { it.text })
    }

    @Test fun titleWithANumberBelowItIsOneChapter() {
        val toc = point("I. Un scandal", "f0.xhtml#a", point("I.", "f0.xhtml#a1") + point("II.", "f0.xhtml#a2"))
        val chapters = epub(toc, """<h2 id="a">I. Un scandal</h2><h3 id="a1">I.</h3><p>Text.</p><h3 id="a2">II.</h3><p>Alt text.</p>""")
        assertEquals(listOf("I. Un scandal", "II."), chapters.titles())
    }

    @Test fun booksWithoutNavigationUseTheirHeadings() {
        val chapters = epub(null, "<h1>Pădurea</h1><h2>Plecarea</h2><p>Unu.</p><h2>Drumul</h2><p>Doi.</p><h2>Întoarcerea</h2><p>Trei.</p>")
        assertEquals(listOf("Plecarea", "Drumul", "Întoarcerea"), chapters.titles())
        assertEquals(listOf("Pădurea", "Plecarea", "Unu.", "Drumul", "Doi.", "Întoarcerea", "Trei."), chapters.spoken())
        // A navigation list that only says "Start" is as good as none.
        assertEquals(listOf("Capitolul 1", "Capitolul 2"), epub(point("Start", "f0.xhtml"), "<h1>Capitolul 1</h1><p>A.</p>", "<h1>Capitolul 2</h1><p>B.</p>").titles())
    }

    @Test fun raisedLettersAreNotAllNotes() {
        val chapters = epub(
            null,
            """<p>M<sup>r</sup> Pop are 20 m<sup>2</sup> și n-a spus nimic<sup>3</sup>. Apoi<a href="#n4">4</a> a plecat<sup><a href="#n">a</a></sup> la capitolul <a href="#c">5</a>.</p>""",
        )
        assertEquals(listOf("Mr Pop are 20 m² și n-a spus nimic. Apoi a plecat la capitolul 5."), chapters.spoken())
    }

    @Test fun storyAfterNotesIsRead() {
        val chapters = epub(null, "<h2>Capitolul 1</h2><p>Unu.</p><h3>Note</h3><p>1. Vezi.</p><h2>Drumul</h2><p>Doi.</p>")
        assertEquals(listOf("Capitolul 1", "Unu.", "Drumul", "Doi."), chapters.spoken())
    }

    @Test fun oldEncodingsAreRespected() {
        val chapters = epub(null, "<p>Şi ţara dormea.</p>", charset = "windows-1250", prolog = """<?xml version="1.0" encoding="windows-1250"?>""")
        assertEquals(listOf("Și țara dormea."), chapters.spoken())
    }

    @Test fun layoutTablesAreTextAndGutenbergNoticesAreNot() {
        val chapters = epub(
            null,
            """<section class="pg-boilerplate pgheader"><p>This ebook is for the use of anyone.</p></section><table><tr><td><p>Povestea întreagă.</p></td></tr></table><table><tr><td>1</td><td>2</td></tr></table>""",
        )
        assertEquals(listOf("Povestea întreagă."), chapters.spoken())
    }

    private fun docx(body: String, styles: String = ""): List<Chapter> = DocxParser.parse(
        zip(mapOf("word/document.xml" to "<w:document><w:body>$body</w:body></w:document>".toByteArray(), "word/styles.xml" to "<w:styles>$styles</w:styles>".toByteArray())), "T",
    ).content.chapters

    private fun p(text: String, style: String? = null) = "<w:p>${style?.let { """<w:pPr><w:pStyle w:val="$it"/></w:pPr>""" }.orEmpty()}<w:r><w:t>$text</w:t></w:r></w:p>"
    private fun style(id: String, name: String) = """<w:style w:styleId="$id"><w:name w:val="$name"/></w:style>"""

    @Test fun docxContentsAreSkipped() {
        val chapters = docx(
            p("Cuprins", "Titlucuprins") + p("Capitolul 1\t3", "Cuprins1") + p("Capitolul 2\t9", "Cuprins1") + p("Capitolul 1", "Titlu1") + p("Unu.") + p("Capitolul 2", "Titlu1") + p("Doi."),
            style("Titlu1", "heading 1") + style("Cuprins1", "toc 1") + style("Titlucuprins", "TOC Heading"),
        )
        assertEquals(listOf("Capitolul 1", "Unu.", "Capitolul 2", "Doi."), chapters.spoken())
        assertEquals(listOf("Capitolul 1", "Capitolul 2"), chapters.titles().takeLast(2))
    }

    @Test fun docxTextBoxesAreReadOnce() {
        val box = "<w:p><w:r><w:t>Înainte </w:t></w:r><w:r><mc:AlternateContent><mc:Choice><w:txbxContent>${p("În casetă.")}</w:txbxContent></mc:Choice><mc:Fallback><w:txbxContent>${p("În casetă.")}</w:txbxContent></mc:Fallback></mc:AlternateContent></w:r><w:r><w:t>și după.</w:t></w:r></w:p>"
        assertEquals(listOf("Înainte și după.", "În casetă."), docx(box).spoken())
        assertEquals(listOf("într-o zi"), docx("<w:p><w:r><w:t>într</w:t><w:noBreakHyphen/><w:t>o zi</w:t></w:r></w:p>").spoken())
    }

    @Test fun namesWithAPercentSignDoNotStopTheBook() {
        assertEquals(listOf("Unu."), epub(null, """<p>Unu.<img src="reducere 50%.jpg"/></p>""").spoken())
    }

    @Test fun docxTablesInsideTablesAreReadOnce() {
        fun table(content: String) = "<w:tbl><w:tr><w:tc>$content</w:tc></w:tr></w:tbl>"
        val texts = docx(p("Afară.") + table(p("Celulă.") + table(p("Interior.")))).flatMap { it.blocks }.map { it.text }
        assertEquals(listOf("Afară.", "Celulă.", "Interior."), texts)
    }

    @Test fun docxStoryAfterNotesAndNumberedChapters() {
        val long = "Text lung despre drum. ".repeat(40)
        val headings = style("H1", "heading 1") + style("H2", "heading 2")
        assertEquals(listOf("Unu", "A.", "Drumul", "B."), docx(p("Unu", "H1") + p("A.") + p("Note", "H1") + p("1. Vezi.") + p("Drumul", "H1") + p("B."), headings).spoken())
        assertEquals(listOf("I", "II", "III"), docx(listOf("I", "II", "III").joinToString("") { p(it) + p(long) }).titles())
    }

    private fun txt(text: String): BookContent =
        TxtParser.parse(File.createTempFile("text", ".txt").apply { deleteOnExit(); writeText(text) }, "T").content

    private val wrapped = "Într-o dimineață de toamnă băiatul a plecat de acasă fără să\nspună nimănui, iar drumul se întindea lung printre dealuri până la mun-\nte. A mers până seara."

    @Test fun txtWrappedLinesAreJoined() {
        val joined = "Într-o dimineață de toamnă băiatul a plecat de acasă fără să spună nimănui, iar drumul se întindea lung printre dealuri până la munte. A mers până seara."
        assertEquals(listOf(joined, joined, joined, joined), txt(List(4) { wrapped }.joinToString("\n\n")).chapters.spoken())
        // Without blank lines between paragraphs, indents mark them.
        assertEquals(listOf(joined, joined, joined), txt(List(3) { "    $wrapped" }.joinToString("\n")).chapters.spoken())
    }

    @Test fun txtDialogueAndLongLinesKeepTheirParagraphs() {
        val long = "Un paragraf întreg pe un singur rând, așa cum îl salvează orice editor de text din ziua de azi, fără să îl rupă la o anumită lățime."
        val text = "Capitolul 1\n\n$long\n– Unde mergi?\n– Acasă.\n\nCapitolul 2\n\n$long\n$long\n\nCapitolul 3\n\nGata."
        assertEquals(listOf("Capitolul 1", long, "– Unde mergi?", "– Acasă.", "Capitolul 2", long, long, "Capitolul 3", "Gata."), txt(text).chapters.spoken())
        val dialogue = "$wrapped\n– Unde mergi?\n– Acasă.\n\n"
        assertEquals(listOf("– Unde mergi?", "– Acasă."), txt(dialogue.repeat(4)).chapters.spoken().subList(1, 3))
    }

    @Test fun txtVerseKeepsItsLines() {
        val verse = "A fost odată ca-n povești,\nA fost ca niciodată,\nDin rude mari împărătești,\nO prea frumoasă fată."
        assertTrue(verse in txt("$wrapped\n\n$wrapped\n\n$verse\n\n$wrapped\n\n$wrapped").chapters.spoken())
    }

    @Test fun txtContentsAndNumberedChapters() {
        val story = List(8) { wrapped }.joinToString("\n\n")
        val named = txt("CUPRINS\n\nCapitolul 1\n\nCapitolul 2\n\nCapitolul 1\n\n$story\n\nCapitolul 2\n\n$story")
        assertEquals(listOf("Capitolul 1", "Capitolul 2"), named.chapters.titles().takeLast(2))
        assertEquals(1, named.chapters.spoken().count { it == "Capitolul 2" })
        assertEquals(listOf("I. PLECAREA", "II. DRUMUL", "III. MUNTELE"), txt(listOf("I. PLECAREA", "II. DRUMUL", "III. MUNTELE").joinToString("\n\n") { "$it\n\n$story" }).chapters.titles())
        assertEquals(1, txt("$story\n\n1. mere\n\n2. pere\n\n3. prune\n\n$story").chapters.size)
    }

    @Test fun txtSentencesThatStartLikeChaptersAreNot() {
        val book = txt("$wrapped\n\nCartea era pe masă!\n\nPartea cea mai grea?\n\nCapitolul acesta l-a obosit!\n\n$wrapped")
        assertEquals(1, book.chapters.size)
        assertTrue(book.chapters[0].blocks.none { it.kind == BlockKind.HEADING })
    }

    @Test fun txtGutenbergNoticesAreSkipped() {
        val spoken = txt("The Project Gutenberg eBook of X\n\nYou may copy it.\n\n*** START OF THE PROJECT GUTENBERG EBOOK X ***\n\nThe story was short.\n\n*** END OF THE PROJECT GUTENBERG EBOOK X ***\n\nThe full license.").chapters.spoken()
        assertEquals(listOf("The story was short."), spoken)
    }

    @Test fun txtEndlessLinesAreCut() {
        val book = txt("O frază obișnuită din carte. ".repeat(6000))
        assertTrue(book.chapters.size > 1)
        assertFalse(book.chapters.any { c -> c.blocks.any { it.text.length > 5000 } })
        assertEquals(6000 * 24, book.chapters.sumOf { c -> c.blocks.sumOf { b -> b.text.count { !it.isWhitespace() } } } - 0)
    }

    @Test fun txtBigEndianUnicode() {
        val file = File.createTempFile("text", ".txt").apply { deleteOnExit(); writeBytes("\uFEFFȘi țara.".toByteArray(Charsets.UTF_16BE)) }
        assertEquals("Și țara.", TxtParser.parse(file, "T").content.chapters[0].blocks[0].text)
    }
}
