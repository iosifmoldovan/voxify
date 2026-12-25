package ro.voxify.core

import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    private fun zip(vararg files: Pair<String, String>): File = File.createTempFile("book", ".zip").apply {
        deleteOnExit()
        ZipOutputStream(outputStream()).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }

    private val container = "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>"""
    private val opf = "OPS/book.opf" to """<package><metadata><dc:title>Pădurea</dc:title><dc:creator>Ana Pop</dc:creator><dc:language>ro</dc:language></metadata>
        <manifest><item id="nav" href="nav.xhtml" properties="nav"/><item id="a" href="text/a.xhtml"/><item id="b" href="text/b%20b.xhtml"/></manifest>
        <spine><itemref idref="nav"/><itemref idref="a"/><itemref idref="b"/></spine></package>"""
    private val nav = "OPS/nav.xhtml" to """<html><body><nav epub:type="toc"><ol><li><a href="text/a.xhtml">Unu</a></li><li><a href="text/a.xhtml#doi">Doi</a></li><li><a href="text/b%20b.xhtml">Trei</a></li></ol></nav></body></html>"""
    private val a = "OPS/text/a.xhtml" to """<html><head><title/></head><body><h1>Unu</h1><p>Prima<sup><a epub:type="noteref" href="#n1">1</a></sup> frază <i>lungă</i>.</p><hr/><p>A doua.</p>
        <aside epub:type="footnote" id="n1"><p>1. Notă.</p></aside><h1 id="doi">Doi</h1><blockquote><p>Citat.</p></blockquote><table><tr><td>1</td><td>2</td></tr></table></body></html>"""
    private val b = "OPS/text/b b.xhtml" to """<html><body><div>Text direct<br/>pe două rânduri</div></body></html>"""

    @Test fun epub() {
        val book = EpubParser(zip(container, opf, nav, a, b)).parse().content
        assertEquals("Pădurea", book.title)
        assertEquals("Ana Pop", book.author)
        assertEquals(listOf("Unu", "Doi", "Trei"), book.chapters.map { it.title })
        assertEquals(listOf("Unu", "Prima frază lungă.", "* * *", "A doua.", "1. Notă."), book.chapters[0].blocks.map { it.text })
        assertEquals(SkipReason.FOOTNOTE, book.chapters[0].blocks.last().skip)
        assertEquals(BlockKind.QUOTE, book.chapters[1].blocks[1].kind)
        assertEquals(SkipReason.TABLE, book.chapters[1].blocks[2].skip)
        assertEquals("Text direct\npe două rânduri", book.chapters[2].blocks[0].text)
    }

    @Test fun protectedEpubIsRefused() {
        val drm = "META-INF/encryption.xml" to """<encryption><enc:EncryptedData><enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></enc:EncryptedData></encryption>"""
        assertThrows(ProtectedBookException::class.java) { EpubParser(zip(container, opf, nav, a, b, drm)).parse() }
    }

    @Test fun docx() {
        val doc = "word/document.xml" to """<w:document><w:body><w:p><w:pPr><w:pStyle w:val="Titlu1"/></w:pPr><w:r><w:t>Capitolul 1</w:t></w:r></w:p><w:p><w:r><w:t xml:space="preserve">Salut </w:t></w:r><w:r><w:t>lume.</w:t></w:r></w:p></w:body></w:document>"""
        val styles = "word/styles.xml" to """<w:styles><w:style w:styleId="Titlu1"><w:name w:val="heading 1"/></w:style></w:styles>"""
        val book = DocxParser.parse(zip(doc, styles), "Fișier").content
        assertEquals("Fișier", book.title)
        assertEquals(listOf(BlockKind.HEADING to "Capitolul 1", BlockKind.PARAGRAPH to "Salut lume."), book.chapters[0].blocks.map { it.kind to it.text })
    }

    @Test fun txtInOldEncoding() {
        val file = File.createTempFile("text", ".txt").apply { deleteOnExit(); writeBytes("Capitolul 1\n\nŞi a fost seară.\n\nŢara dormea.\n\nCapitolul 2\n\nDimineaţă.".toByteArray(charset("windows-1250"))) }
        val book = TxtParser.parse(file, "T").content
        assertEquals(listOf("Capitolul 1", "Capitolul 2"), book.chapters.map { it.title })
        assertEquals("Și a fost seară.", book.chapters[0].blocks[1].text)
        assertEquals(Lang.RO, book.lang)
    }

    @Test fun plans() {
        val today = LocalDate.of(2027, 1, 1)
        val byDate = ReadingPlan.today(Goal.ByDate(today.plusDays(9)), total = 100_000, current = 5_000, doneToday = 5_000, today = today)
        assertEquals(10_000, byDate.targetChars)
        assertEquals(0.5f, byDate.fraction, 0f)
        assertTrue(ReadingPlan.today(Goal.ByDate(today.minusDays(1)), 1000, 0, 0, today).overdue)
        val perDay = ReadingPlan.today(Goal.PerDay(20), 100_000, 0, 0, today)
        assertEquals(today.plusDays(4), perDay.finishDate)
        assertEquals(3, ReadingPlan.streak(setOf(today.minusDays(1), today.minusDays(2), today.minusDays(3)), today))
        assertEquals(0, ReadingPlan.streak(setOf(today.minusDays(2)), today))
    }
}
