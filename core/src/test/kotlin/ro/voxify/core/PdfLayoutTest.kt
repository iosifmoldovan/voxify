package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Page layouts taken from real books, written as the lines a PDF gives. */
class PdfLayoutTest {
    private class PageBuilder {
        val lines = ArrayList<PdfLine>()
        var y = 80f
        fun line(text: String, x: Float = 60f, right: Float = 360f, size: Float = 11f, bold: Boolean = false, step: Float = 15f) {
            lines += PdfLine(text, x, right, y, size, bold)
            y += step
        }
        fun full(vararg text: String) = text.forEach { line(it) }
        fun para(vararg text: String) = text.forEachIndexed { i, t -> line(t, if (i == 0) 78f else 60f, if (i == text.lastIndex) 200f else 360f) }
        fun filler(n: Int, seed: Int = 0) = repeat(n) {
            val word = WORDS[(it + seed) % WORDS.size]
            when (it) {
                0 -> line("Lumina se pierdea încet peste dealurile vechi numărul $word și", 78f)
                n - 1 -> line("apoi s-a făcut noapte.", right = 200f)
                else -> line("lumina se pierdea încet peste dealurile vechi numărul $word și")
            }
        }
        fun title(text: String, size: Float = 16f, step: Float = 20f) = line(text, 150f, 280f, size, step = step)
        fun number(n: Any) { lines += PdfLine("$n", 200f, 215f, 570f, 9f) }
        fun header(text: String) { lines.add(0, PdfLine(text, 150f, 270f, 40f, 9f)) }
        fun gap(points: Float) { y += points }
    }

    private fun page(block: PageBuilder.() -> Unit) = PdfPage(420f, 600f, PageBuilder().apply(block).lines)
    private fun clean(pages: List<PdfPage>, lang: Lang = Lang.RO) = PdfCleaner(pages).clean(lang)
    private fun List<Chapter>.spoken() = flatMap { it.blocks }.filter { it.isSpoken }.map { it.text }
    private fun List<Chapter>.skipped(reason: SkipReason) = flatMap { it.blocks }.filter { it.skip == reason }.map { it.text }
    private fun fillers(from: Int, to: Int) = (from..to).map { p -> page { filler(30, p); number(p) } }

    @Test fun twoColumns() {
        fun columns(n: Int) = page {
            for (x in listOf(40f, 220f)) {
                y = 80f
                line("Primul paragraf din coloană începe", x + 10, x + 160)
                line("aici și merge până la capăt. Apoi", x, x + 160)
                line("Ion a plecat spre casa lui din", x, x + 160)
                line("deal.", x, x + 25)
                line("Al doilea paragraf vine după el", x + 10, x + 160)
                repeat(20) { line("și continuă fără nicio întrerupere", x, x + 160) }
                line("pana la capat.", x, x + 80)
                if (x > 200) { gap(30f); line("1 O notă în coloana din dreapta.", x, x + 150, 8f) }
            }
            number(n)
        }
        val chapters = clean((1..4).map(::columns))
        assertTrue(chapters.spoken().toString(), chapters.spoken().count { it == "Primul paragraf din coloană începe aici și merge până la capăt. Apoi Ion a plecat spre casa lui din deal." } == 8)
        assertEquals(4, chapters.skipped(SkipReason.FOOTNOTE).size)
        assertFalse(chapters.spoken().any { '\n' in it })
    }

    @Test fun dialogueStaysInParagraphs() {
        val pages = fillers(1, 3) + page {
            para("Bătrânul se opri în mijlocul drumului și îl privi pe", "băiat.")
            para("– Unde mergi la ora asta, măi băiete, îl întrebă el pe", "copil.")
            para("— Acasă – răspunse băiatul – dacă mă lași.")
            para("– Bine.")
            para("– Dar tu?")
            number(4)
        }
        assertEquals(
            listOf(
                "Bătrânul se opri în mijlocul drumului și îl privi pe băiat.", "– Unde mergi la ora asta, măi băiete, îl întrebă el pe copil.",
                "— Acasă – răspunse băiatul – dacă mă lași.", "– Bine.", "– Dar tu?",
            ),
            clean(pages).spoken().takeLast(5),
        )
    }

    @Test fun shortLinesRepeatedAtTheTopOfPagesAreNotHeaders() {
        val pages = (1..12).map { p -> page { if (p % 3 == 0) { y = 70f; para("– Da.") }; filler(28, p); number(p) } }
        assertEquals(4, clean(pages).spoken().count { it == "– Da." })
    }

    @Test fun hyphenation() {
        val pages = fillers(1, 2) + page {
            line("Au devenit prieteni buni și tată-său a venit cu", 78f)
            full("ei, iar oamenii au de-", "venit mai buni, au am-", "biții mari, mergeau într-", "o căruță spre Cluj-", "Napoca, spunându-", "și povești. A văzut pagina 11-", "a și tată-", "său a plecat către munte și a rămas cu cei-")
            number(3)
        } + page { full("lalți până seara."); number(4) }
        assertEquals(
            "Au devenit prieteni buni și tată-său a venit cu ei, iar oamenii au devenit mai buni, au ambiții mari, mergeau într-o căruță spre Cluj-Napoca, " +
                "spunându-și povești. A văzut pagina 11-a și tată-său a plecat către munte și a rămas cu ceilalți până seara.",
            clean(pages).spoken().last(),
        )
    }

    @Test fun chapterTitlesOverSeveralLines() {
        val pages = fillers(1, 2) + page {
            gap(60f)
            title("Capitolul VI. Călătoriile noastre la"); title("Viena și Italia", step = 50f)
            filler(20)
        } + page {
            gap(60f)
            title("CAPITOLUL AL DOILEA"); title("Despre dragoste,", 18f); title("moarte și alte lucruri", 18f, 50f)
            filler(20)
        }
        assertEquals(listOf("Capitolul VI. Călătoriile noastre la Viena și Italia", "CAPITOLUL AL DOILEA. Despre dragoste, moarte și alte lucruri"), clean(pages).map { it.title }.drop(1))
    }

    @Test fun numberedChaptersWithoutTheWord() {
        fun book(title: (Int) -> String, size: Float) = (1..4).flatMap { c ->
            listOf(page { gap(60f); line(title(c), 190f, 230f, size, step = 40f); filler(20, c); number(c * 2 - 1) }, page { filler(30, c + 3); number(c * 2) })
        }
        val romans = listOf("I", "II", "III", "IV")
        assertEquals(romans, clean(book({ romans[it - 1] }, 11f)).map { it.title })
        assertEquals(listOf("1", "2", "3", "4"), clean(book({ "$it" }, 13f)).map { it.title })
        assertEquals(listOf("1. Plecarea", "2. Drumul", "3. Muntele", "4. Marea"), clean(book({ "$it. " + listOf("Plecarea", "Drumul", "Muntele", "Marea")[it - 1] }, 13f)).map { it.title })
    }

    @Test fun chapterNumeralsAtTheTopAreNotPageNumbers() {
        val romans = listOf("I", "II", "III", "IV", "V")
        val pages = romans.flatMapIndexed { c, r ->
            listOf(page { y = 70f; line(r, 200f, 215f, 11f, step = 40f); filler(22, c); number(c * 2 + 1) }, page { filler(30, c + 3); number(c * 2 + 2) })
        }
        assertEquals(romans, clean(pages).map { it.title })
    }

    @Test fun plainTitlesWithSpaceAboveOpenChapters() {
        val names = listOf("Plecarea", "Drumul", "Întoarcerea")
        val pages = names.flatMapIndexed { c, name -> listOf(page { gap(70f); line(name, 170f, 250f, 13f, step = 40f); filler(20, c) }, page { filler(30, c + 4) }) }
        assertEquals(names, clean(pages).map { it.title })
    }

    @Test fun footnotesWithoutTheirNumber() {
        // The raised number is dropped when the text is read out of the PDF.
        val pages = fillers(1, 2) + page {
            filler(26)
            line("Apoi cuvântul se rupe la sfârșitul paginii și", 60f)
            y = 535f
            line("Vezi Istoria satului, vol. II, unde se spune mai", 66f, 360f, 8f, step = 10f); line("mult despre asta.", 60f, 130f, 8f)
            number(3)
        } + page { full("merge mai departe."); filler(28); number(4) }
        val chapters = clean(pages)
        assertEquals(listOf("Vezi Istoria satului, vol. II, unde se spune mai mult despre asta."), chapters.skipped(SkipReason.FOOTNOTE))
        assertTrue(chapters.spoken().any { it.endsWith("la sfârșitul paginii și merge mai departe.") })
    }

    @Test fun footnotesContinuedFromThePageBefore() {
        val pages = fillers(1, 2) + page {
            filler(28)
            y = 515f
            line("continuarea notei de pe pagina dinainte.", 60f, 300f, 8f, step = 10f); line("2 Alta notă, tot aici.", 60f, 200f, 8f)
            number(3)
        }
        assertEquals("continuarea notei de pe pagina dinainte. 2 Alta notă, tot aici.", clean(pages).skipped(SkipReason.FOOTNOTE).joinToString(" "))
    }

    @Test fun lettersInSmallerTypeAreRead() {
        val pages = fillers(1, 2) + page {
            filler(15)
            gap(15f)
            line("12 martie 1918. Dragă mamă, îți scriu de pe front", 80f, 340f, 9f, step = 12f)
            repeat(10) { line("și nu știu când mai ajung acasă la voi, dar", 80f, 340f, 9f, step = 12f) }
            line("sper. Al tău, Ion.", 80f, 160f, 9f)
            number(3)
        } + page {
            filler(27); gap(12f)
            line("Altă scrisoare a venit peste o lună și spunea că", 60f, 360f, 9.5f, step = 12f); line("1918 a fost un an greu pentru toți cei de", 60f, 360f, 9.5f, step = 12f); number(4)
        } + page { line("acasă și de pe front.", 60f, 200f, 9.5f, step = 30f); filler(25); number(5) }
        val chapters = clean(pages)
        assertEquals(emptyList<String>(), chapters.skipped(SkipReason.FOOTNOTE))
        assertTrue(chapters.spoken().any { it.startsWith("12 martie 1918. Dragă mamă") })
    }

    @Test fun contentsOverSeveralPages() {
        val pages = listOf(
            page { title("Amintiri", 26f) },
            page { title("CUPRINS", step = 40f); (1..25).forEach { line("Capitolul $it. Titlu ........ ${it * 7}") } },
            page { (26..40).forEach { line("Capitolul $it. Un titlu lung care trece pe", right = 340f); line("rândul următor ........ ${it * 7}") } },
            page { line("Capitolul 41. Ultimul ........ 290"); line("Epilog ........ 300"); gap(40f); title("Prefață", step = 40f); filler(20) },
        ) + fillers(5, 8)
        val chapters = clean(pages)
        assertFalse(chapters.spoken().any { "...." in it || "titlu lung" in it })
        assertEquals("Prefață", chapters.last().title)
        assertEquals(1, chapters.spoken().count { it.startsWith("Prefață") })
    }

    @Test fun storyBelowAShortContentsListIsRead() {
        val pages = listOf(page {
            title("Cuprins", step = 40f)
            full("Plecarea 1", "Drumul 5", "Întoarcerea 9")
            gap(40f)
            title("Plecarea", step = 40f)
            filler(15)
        }) + fillers(2, 6)
        val spoken = clean(pages).spoken()
        assertTrue(spoken.toString(), "Plecarea" in spoken && spoken.any { it.startsWith("Lumina se pierdea") })
        assertFalse(spoken.any { "Drumul 5" in it })
    }

    @Test fun booksWithoutChapters() {
        val chapters = clean(fillers(1, 60))
        assertTrue(chapters.size > 1)
        assertTrue(chapters.all { c -> c.blocks.sumOf { it.text.length } < 60_000 })
    }

    @Test fun verseKeepsItsLines() {
        val pages = fillers(1, 2) + page {
            line("A fost odată ca-n povești,", 100f, 230f); line("A fost ca niciodată,", 100f, 200f); line("Din rude mari împărătești,", 100f, 230f); line("O prea frumoasă fată.", 100f, 205f)
            gap(15f)
            line("Și era una la părinți", 100f, 200f); line("Și mândră-n toate cele,", 100f, 215f); line("Cum e Fecioara între sfinți", 100f, 230f); line("Și luna între stele.", 100f, 195f)
        }
        assertEquals(
            listOf("A fost odată ca-n povești,\nA fost ca niciodată,\nDin rude mari împărătești,\nO prea frumoasă fată.", "Și era una la părinți\nȘi mândră-n toate cele,\nCum e Fecioara între sfinți\nȘi luna între stele."),
            clean(pages).spoken().takeLast(2),
        )
    }

    @Test fun epigraphsAreRead() {
        val pages = fillers(1, 2) + page {
            gap(60f)
            title("Capitolul 3", step = 40f)
            line("Nu credeam să-nvăț a muri vreodată", 200f, 360f, 9f); line("— Mihai Eminescu", 270f, 360f, 9f, step = 40f)
            filler(20)
        }
        val spoken = clean(pages).last().blocks.filter { it.isSpoken }.map { it.text }
        assertEquals(listOf("Capitolul 3", "Nu credeam să-nvăț a muri vreodată", "— Mihai Eminescu"), spoken.take(3).flatMap { it.split('\n') })
    }

    @Test fun dropCapsBelongToTheirWord() {
        fun opening(cap: String, first: String) = page {
            gap(50f)
            title("Capitolul 1", step = 40f)
            lines += PdfLine(cap, 60f, 85f, y + 28, 40f)
            line(first, 90f); line("mai spre prânz, când satul era", 90f); line("gol.", 60f, 90f); filler(20)
        }
        fun first(cap: String, line: String) = clean(fillers(1, 2) + opening(cap, line)).last().blocks.first { it.kind == BlockKind.PARAGRAPH }.text
        assertEquals("Într-o dimineață de toamnă, mai spre prânz, când satul era gol.", first("Î", "ntr-o dimineață de toamnă,"))
        assertEquals("A numărul stins al serii vechi, mai spre prânz, când satul era gol.", first("A", "numărul stins al serii vechi,"))
    }

    @Test fun storyThatMentionsCopyrightIsRead() {
        val pages = listOf(page { title("Amintiri", 26f) }, page { full("Editura Exemplu", "© 2020 Ion Popa") }, page { filler(12); line("a vorbit despre copyright și despre cărți vechi"); filler(15) }) + fillers(4, 6)
        val chapters = clean(pages)
        assertTrue(chapters.spoken().any { "copyright" in it })
        assertEquals(1, chapters.skipped(SkipReason.FRONT_MATTER).size)
    }

    private companion object {
        val WORDS = listOf("unu", "alb", "verde", "stins", "mare", "blând", "rece")
    }
}
