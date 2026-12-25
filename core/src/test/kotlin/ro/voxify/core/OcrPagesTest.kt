package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPagesTest {
    /** Boxes as a recogniser gives them: a little taller or lower than the type, in no particular order. */
    private fun line(text: String, y: Float, x: Float = 60f, height: Float = 11f, i: Int = 0) =
        OcrLine(text, x, y + i % 3, x + text.length * 5f, y + height - i % 2)

    private val words = "drumul cobora printre dealuri spre satul vechi unde oamenii".split(' ')
    private fun prose(page: Int, row: Int) = (0..8).joinToString(" ") { words[(page * 5 + row * 3 + it) % words.size] }

    @Test fun aScannedBookIsCleanedLikeAPrintedOne() {
        val pages = List(8) { p ->
            val lines = ArrayList<OcrLine>()
            lines += line("ION POPESCU", 30f, 170f, 9f)
            if (p == 0) lines += line("Capitolul 1", 90f, 150f, 18f)
            for (r in 0 until 24) lines += line(prose(p, r) + if (r == 23) "." else "", 130f + r * 16, i = r)
            lines += line("${p + 11}", 570f, 205f)
            OcrPage(420f, 600f, lines.shuffled(java.util.Random(p.toLong())))
        }
        val cleaner = PdfCleaner(OcrPages.toPdf(pages))
        assertTrue(cleaner.hasText)
        val blocks = cleaner.clean(Lang.RO).flatMap { it.blocks }
        val said = blocks.filter { it.isSpoken }.joinToString(" ") { it.text }
        assertTrue(said, said.startsWith("Capitolul 1 " + prose(0, 0) + " " + prose(0, 1)))
        assertTrue("ION POPESCU" !in said)
        assertTrue(said.none { it.isDigit() && it != '1' })
        assertEquals(8, blocks.count { it.skip == SkipReason.PAGE_NUMBER })
    }

    @Test fun piecesOfALineAreJoined() {
        val row = listOf(line("spre sat.", 101f, 200f), line("Drumul cobora", 100f, 60f), line("Alt rând.", 116f))
        assertEquals(listOf("Drumul cobora spre sat.", "Alt rând."), OcrPages.toPdf(listOf(OcrPage(420f, 600f, row)))[0].lines.map { it.text })
    }

    @Test fun columnsAreReadOneAfterTheOther() {
        val lines = (0 until 12).flatMap { r -> listOf(OcrLine("stânga $r", 40f, 100f + r * 16, 195f, 111f + r * 16), OcrLine("dreapta $r", 220f, 100f + r * 16, 380f, 111f + r * 16)) }
        val title = OcrLine("Un titlu peste ambele coloane", 80f, 60f, 340f, 72f)
        val read = OcrPages.toPdf(listOf(OcrPage(420f, 600f, lines + title)))[0].lines.map { it.text }
        assertEquals(listOf(title.text) + List(12) { "stânga $it" } + List(12) { "dreapta $it" }, read)
    }

    @Test fun contentsKeepTheirPageNumbers() {
        val lines = (1..12).flatMap { r -> listOf(OcrLine("Capitolul $r", 40f, 100f + r * 16, 120f, 111f + r * 16), OcrLine("${r * 9}", 360f, 100f + r * 16, 380f, 111f + r * 16)) }
        assertEquals("Capitolul 1 9", OcrPages.toPdf(listOf(OcrPage(420f, 600f, lines)))[0].lines.first().text)
    }

    @Test fun emptyPagesAreFine() = assertEquals(listOf(PdfPage(1f, 1f, emptyList())), OcrPages.toPdf(listOf(OcrPage(1f, 1f, emptyList()))))
}
