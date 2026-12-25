package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCleanerTest {
    private val left = 60f
    private val right = 360f

    private class PageBuilder(val left: Float, val right: Float) {
        val lines = ArrayList<PdfLine>()
        var y = 90f
        fun at(text: String, y: Float, size: Float = 9f) { lines += PdfLine(text, 200f, 220f, y, size) }
        fun body(text: String, indent: Boolean = false, short: Boolean = false) {
            lines += PdfLine(text, if (indent) left + 18 else left, if (short) left + 120 else right, y, 11f)
            y += 15
        }
        fun heading(text: String, size: Float = 18f) { y += 20; lines += PdfLine(text, 150f, 280f, y, size); y += 40 }
        fun note(text: String) { lines += PdfLine(text, left, right, y, 8f); y += 10 }
        fun build() = PdfPage(420f, 600f, lines)
    }

    private fun page(block: PageBuilder.() -> Unit) = PageBuilder(left, right).apply(block).build()

    private val book: List<PdfPage> = buildList {
        add(page { heading("Drumul", 26f); at("Ion Popa", 300f, 12f) })
        add(page { body("Editura Exemplu, 2020"); body("ISBN 978-606-000-000-0") })
        add(page {
            heading("Cuprins")
            body("Capitolul 1. Plecarea ........ 4"); body("Capitolul 2. Întoarcerea ........ 7"); body("Epilog ........ 10")
        })
        add(page {
            heading("Capitolul 1", 16f)
            lines += PdfLine("Plecarea", 150f, 280f, y - 14, 16f)
            y += 20
            body("Într-o dimineață de toamnă băiatul a ple-", true); body("cat de acasă fără să spună nimănui, dintr-")
            body("un motiv pe care nu-l știa nici el prea bine.", short = true)
            body("Pe drum a întâlnit un bătrân care căra", true); body("un sac. Băiatul s-a oprit și l-a privit, iar")
            at("4", 570f)
        })
        for (p in 5..6) add(page {
            at("$p ION POPA", 40f)
            body("bătrânul a zâmbit fără să spună nimic atunci."); body("– Unde mergi? l-a întrebat bătrânul pe băiat.", true)
            body("– Departe, a răspuns.", true, short = true)
            body("Au mers împreună până seara, când satul a", true); body("rămas în urmă, iar câmpul s-a făcut mare și")
            repeat(14) { body("lumina se pierdea încet peste dealurile vechi și") }
            note("1 Vezi Istoria satului, ed. a II-a."); note("continuarea notei pe rândul următor.")
            at("$p", 570f)
        })
        add(page {
            heading("Capitolul 2", 16f)
            body("Când s-a întors, nimic nu mai era la fel ca", true); body("înainte.", short = true)
            at("7", 570f)
        })
        for (p in 8..9) add(page {
            at("$p ION POPA", 40f)
            repeat(16) { body("și drumul se întindea mai departe peste câmp și") }
            at("$p", 570f)
        })
        add(page { heading("Bibliografie", 16f); body("Popescu, I., Istoria satului, 1990.", short = true); at("10", 570f) })
    }

    private val chapters = PdfCleaner(book).clean(Lang.RO)
    private val all = chapters.flatMap { it.blocks }

    @Test fun findsChapters() =
        assertEquals(listOf("Capitolul 1. Plecarea", "Capitolul 2", "Bibliografie"), chapters.map { it.title }.takeLast(3))

    @Test fun rebuildsParagraphs() {
        val texts = all.filter { it.isSpoken }.map { it.text }
        assertTrue(texts.toString(), "Într-o dimineață de toamnă băiatul a plecat de acasă fără să spună nimănui, dintr-un motiv pe care nu-l știa nici el prea bine." in texts)
        assertTrue(texts.any { it.startsWith("Pe drum a întâlnit") && it.endsWith("iar bătrânul a zâmbit fără să spună nimic atunci.") })
        assertTrue("– Departe, a răspuns." in texts)
    }

    @Test fun noiseIsMarked() {
        fun of(reason: SkipReason) = all.filter { it.skip == reason }.map { it.text }
        assertEquals(listOf("4", "5", "6", "7", "8", "9", "10"), of(SkipReason.PAGE_NUMBER))
        assertEquals(4, of(SkipReason.HEADER_FOOTER).size)
        assertEquals("1 Vezi Istoria satului, ed. a II-a. continuarea notei pe rândul următor.", of(SkipReason.FOOTNOTE).first())
        assertEquals(1, of(SkipReason.TOC).size)
        assertTrue(of(SkipReason.FRONT_MATTER).single().contains("ISBN"))
        assertTrue(of(SkipReason.BIBLIOGRAPHY).any { it.startsWith("Popescu") })
        assertFalse(all.filter { it.isSpoken }.any { "ISBN" in it.text || "........" in it.text })
    }

    @Test fun outlineWins() {
        val chapters = PdfCleaner(book, listOf(PdfOutlineItem("Plecarea", 3), PdfOutlineItem("Întoarcerea acasă", 6))).clean(Lang.RO)
        assertTrue(chapters.map { it.title }.toString(), chapters.any { it.title == "Întoarcerea acasă" })
    }

    @Test fun scannedPagesHaveNoText() = assertFalse(PdfCleaner(List(5) { PdfPage(400f, 600f, emptyList()) }).hasText)
}
