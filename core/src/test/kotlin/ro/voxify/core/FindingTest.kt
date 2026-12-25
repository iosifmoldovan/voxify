package ro.voxify.core

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding words in the text, on the printed page and after a change. */
class FindingTest {
    private fun book(vararg blocks: Block) = BookContent("T", "", Lang.RO, listOf(Chapter("Unu", blocks.toList())))
    private fun p(text: String, page: Int? = null) = Block(BlockKind.PARAGRAPH, text, page)

    /** Runs a suspend function that never really waits. */
    internal fun <T> now(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }

    @Test fun accentsAndCapitalsDoNotMatter() {
        val content = book(p("Știința nu îmbătrânește niciodată."), p("Despre STIINTA și țară"), Block(BlockKind.PARAGRAPH, "stiinta 12", skip = SkipReason.HEADER_FOOTER))
        val found = BookSearch.find(content, " știință ")
        assertEquals(listOf(Position(0, 1, 7)), BookSearch.find(content, "stiinta și").map { it.at })
        assertEquals(listOf(Position(0, 0, 0), Position(0, 1, 7)), found.map { it.at })
        assertEquals("STIINTA", found[1].snippet.substring(found[1].hit))
        assertTrue(BookSearch.find(content, "a").isEmpty())
    }

    @Test fun snippetsKeepWholeWords() {
        val text = "cuvinte la rând ".repeat(20) + "comoara " + "și apoi altele ".repeat(20)
        val found = BookSearch.find(book(p(text)), "comoara").single()
        assertEquals("comoara", found.snippet.substring(found.hit))
        assertTrue(found.snippet, found.snippet.startsWith("…") && found.snippet.endsWith("…") && found.snippet.length < 150)
        assertTrue(found.snippet.trim('…').split(' ').all { it.isEmpty() || it in text.split(' ') })
        assertEquals(3, BookSearch.find(book(p(text)), "rând", limit = 3).size)
    }

    @Test fun placesStayOnTheirWordsAfterACorrection() {
        val edit = TextEdit("A mers pe drnmul lung.", "A mers pe drumul foarte lung.")
        assertEquals(2, edit.moved(2))
        assertEquals("lung", "A mers pe drumul foarte lung.".substring(edit.moved(17), edit.moved(21)))
        assertEquals(3, TextEdit("abc", "abc").moved(3))
        assertEquals(2, TextEdit("aaaa", "aa").moved(4))
        assertEquals(0, TextEdit("abc", "x").moved(0))
    }

    @Test fun placesAreFoundAgainInABookWithMorePages() {
        val before = book(p("Prima.", 0), p("* * *", 0), p("A doua.", 3), p("* * *", 3))
        val after = BookContent("T", "", Lang.RO, listOf(Chapter("a", listOf(p("Prima.", 0), p("* * *", 0), p("Nouă.", 1))), Chapter("b", listOf(p("A doua, altfel.", 3), p("* * *", 3)))))
        val places = Relocation(before, after)
        assertEquals(Position(0, 0, 4), places.exact(Position(0, 0, 4)))
        assertEquals(Position(1, 1), places.exact(Position(0, 3)))
        assertNull(places.exact(Position(0, 2, 5)))
        assertEquals(Position(1, 0), places.near(Position(0, 2, 5)))
        // Only a word was corrected: every place keeps its number, also without pages.
        val epub = book(p("Unu."), p("* * *"), p("Doi."), p("* * *"))
        val corrected = Relocation(epub, book(p("Unu."), p("* * *"), p("Două."), p("* * *")))
        assertEquals(listOf(Position(0, 2, 3), Position(0, 3)), listOf(Position(0, 2, 3), Position(0, 3)).map(corrected::near))
    }

    private fun printed(vararg lines: String) = PageText(PdfPage(400f, 600f, lines.mapIndexed { i, l -> PdfLine(l, 50f, 50f + l.length * 5, 100f + i * 15, 10f) }))

    @Test fun aSentenceIsFoundOnItsPages() {
        val pages = listOf(
            printed("ANTET", "– Da. Atunci băiatul a plecat de aca-", "să. – Da. Apoi a mers mult pe", "12"),
            printed("ANTET", "drumul de lângă pădure. Gata.", "13"),
        )
        val block = "– Da. Atunci băiatul a plecat de acasă. – Da. Apoi a mers mult pe drumul de lângă pădure. Gata."
        fun boxes(sentence: String, after: Int = 0) = block.indexOf(sentence, after).let { s -> now { PageMatch.locate(0, block, s, s + sentence.length) { pages.getOrNull(it) } } }

        val split = boxes("Atunci băiatul a plecat de acasă.")
        assertEquals(listOf(0, 0), split.map { it.page })
        assertEquals((50f + 6 * 5) / 400, split[0].left, 0.001f)
        assertTrue(split[1].top > split[0].top && split[1].right < split[0].right)
        assertEquals(split[1].top, boxes("– Da.", after = 10).single().top, 0.001f)
        assertEquals(listOf(0, 1), boxes("Apoi a mers mult pe drumul de lângă pădure.").map { it.page })
        assertEquals(1, boxes("Gata.").single().page)
    }

    @Test fun aCorrectedParagraphDoesNotHideTheOtherSentences() {
        val page = printed("Un cuvnt greșit la început aici.", "Propoziția următoare este neschimbată.")
        val block = "Un cuvânt greșit la început aici. Propoziția următoare este neschimbată."
        val s = block.indexOf("Propoziția")
        assertEquals(1, now { PageMatch.locate(0, block, s, block.length) { if (it == 0) page else null } }.size)
        assertTrue(now { PageMatch.locate(0, "Altceva cu totul.", 0, 10) { if (it == 0) page else null } }.isEmpty())
    }

    @Test fun scannedPagesJoinThePrintedOnes() {
        fun print(p: Int) = PdfPage(420f, 600f, List(20) { PdfLine("Rândul tipărit numărul $it de pe pagina $p merge.", 50f, 350f, 90f + it * 15, 10f) })
        val scan = OcrPage(420f, 600f, List(20) { OcrLine("Rândul scanat numărul $it merge și el mai departe.", 50f, 80f + it * 15, 350f, 93f + it * 15) })
        val stamp = OcrPage(420f, 600f, listOf(OcrLine("BIBLIOTECA", 50f, 80f, 100f, 93f)))
        val merged = OcrPages.merge(listOf(print(0), PdfPage(420f, 600f, emptyList()), PdfPage(420f, 600f, emptyList())), mapOf(1 to scan, 2 to stamp))
        assertEquals(20, merged[1].lines.size)
        assertEquals(10f, merged[1].lines[0].size, 0.01f)
        assertTrue(merged[2].lines.isEmpty())
    }
}
