package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTidyTest {
    private fun page(vararg lines: Pair<String, Float>) = PdfPage(400f, 600f, lines.mapIndexed { i, (t, s) -> PdfLine(t, 40f, 360f, 60f + i * 40f, s) })
    private fun body(header: String, text: String) = PdfPage(400f, 600f, listOf(PdfLine(header, 100f, 300f, 30f, 8f), PdfLine(text, 40f, 360f, 120f, 11f), PdfLine(text, 40f, 360f, 140f, 11f)))

    @Test fun `the title and the author are read from the cover`() {
        val named = TitlePage(
            listOf(
                page("John MacArthur" to 20f, "P E N T R U" to 34f, "OILE" to 52f, "MELE" to 52f, "Doctrina ispășirii reale" to 14f),
                page("PENTRU OILE MELE" to 24f, "Doctrina ispășirii reale" to 14f, "John MacArthur" to 14f, "Editura Magna Gratia" to 10f),
                page("Copyright © 2015 John MacArthur" to 9f, "Traducere: Florin Vidu" to 9f, "Toate drepturile rezervate." to 9f),
            ),
            List(6) { body("PENTRU OILE MELE", "și le spune acestor oile mele că ispășirea este reală") }, "114-pentru-oile-mele-macarthur-web",
        ).find()
        assertEquals(Named("Pentru oile mele", "John MacArthur"), named)
    }

    @Test fun `running headers tell what a cover made of a picture does not`() {
        val question = "CE AR TREBUI SĂ FACEM CU MEMBRII CARE NU VIN LA ÎNTÂLNIRILE BISERICII?"
        val named = TitlePage(
            listOf(page(), page("Ce ar trebui să facem cu membrii care" to 20f, "nu vin la întâlnirile bisericii?" to 20f, "Alex Duke" to 13f), page("Traducere:" to 9f, "Ion Popescu" to 9f)),
            List(10) { body(if (it % 2 == 0) "ALEX DUKE" else question, "despre biserica lui Dumnezeu și despre membrii ei") }, "275-ce-ar-trebui-sa-facem-cu-membrii-web",
        ).find()
        assertEquals("Alex Duke", named.author)
        assertEquals("Ce ar trebui să facem cu membrii care nu vin la întâlnirile bisericii?", named.title)
    }

    @Test fun `names of God keep their capitals`() {
        val named = TitlePage(listOf(page("CASA LUI DUMNEZEU" to 30f, "MARK DEVER ȘI PAUL ALEXANDER" to 14f), page("CASA LUI DUMNEZEU" to 20f, "Mark Dever și Paul Alexander" to 12f)), List(4) { body("casa", "în care locuiește Dumnezeu cu poporul") }, "casa-lui-dumnezeu").find()
        assertEquals(Named("Casa lui Dumnezeu", "Mark Dever, Paul Alexander"), named)
    }

    @Test fun `what is not sure is left out`() {
        assertEquals(Named("", ""), TitlePage(listOf(page("Raport anual" to 12f, "Text obișnuit care merge mai departe pe rând" to 12f)), emptyList(), "scan0001").find())
        assertEquals("", TitlePage(listOf(page("Biserica Sfânta Treime" to 20f), page("Traducere: Florin Vidu" to 9f)), emptyList(), "x").find().author)
    }

    @Test fun `file names become titles only when they look like file names`() {
        assertEquals("Pentru oile mele macarthur", FileName.title("114-pentru-oile-mele-macarthur-web"))
        assertEquals("Moara cu noroc", FileName.title("Moara cu noroc"))
        assertEquals("1984", FileName.title("1984"))
        assertEquals("Romeo-Julieta", FileName.title("Romeo-Julieta"))
        assertTrue(FileName.isRaw("carte_noua_v2"))
    }

    @Test fun `one author is one author however written`() {
        val group = Authors.group(listOf("John MacArthur", "MacArthur, John", "JOHN MACARTHUR", "John F. MacArthur", "Mark Dever, Paul Alexander", "Mark Dever"))
        assertEquals(mapOf("John MacArthur" to 4, "Mark Dever" to 2, "Paul Alexander" to 1), group.values.toMap())
    }

    private val printed = BookContent("Pentru oile mele", "John MacArthur", Lang.RO, listOf(Chapter("Unu", (0..9).flatMap { p ->
        listOf(Block(BlockKind.PARAGRAPH, "Pagina a $p-a vorbește despre harul Domnului și despre oi.", page = p + 4), Block(BlockKind.PARAGRAPH, "${p + 11}", page = p + 4, skip = SkipReason.PAGE_NUMBER))
    })))

    @Test fun `a quote tells the printed page`() {
        assertEquals("„harul Domnului și despre oi”\n— John MacArthur, Pentru oile mele, p. 13", Citation.of(printed, "harul Domnului și despre oi", Position(0, 4)))
        assertEquals("John MacArthur, Pentru oile mele, pp. 13-14", Citation.source(printed, Position(0, 4), Position(0, 6)))
        assertEquals("harul", Citation.of(printed, "harul", Position(0, 4)))
        val epub = printed.copy(chapters = listOf(Chapter("Capitolul 3", listOf(Block(BlockKind.PARAGRAPH, "Text")))), author = "")
        assertEquals("Pentru oile mele, Capitolul 3", Citation.source(epub, Position()))
        val bible = BookContent("Biblia", "", Lang.RO, listOf(Chapter("Romani 8", (1..5).map { Block(BlockKind.PARAGRAPH, "$it text", verse = it) })), bible = listOf(0))
        assertEquals("Romani 8:2-4", Citation.source(bible, Position(0, 1), Position(0, 3)))
    }

    @Test fun `a passage is found in the text of a shelf`() {
        val (some, all) = ShelfText.find(ShelfText.write(printed).lineSequence(), ShelfText.wanted("HARUL domnului")!!, 3)
        assertEquals(10, all); assertEquals(3, some.size)
        assertEquals("p. 12", some[1].place)
        assertEquals("harul Domnului", some[1].found.snippet.substring(some[1].found.hit))
        assertEquals(Position(0, 2, printed.chapters[0].blocks[2].text.indexOf("harul")), some[1].found.at)
        assertEquals(null, ShelfText.wanted("ha"))
    }

    @Test fun `after a pause the voice goes back to the start of a sentence`() {
        val content = BookContent("", "", Lang.RO, listOf(Chapter("", List(6) { Block(BlockKind.PARAGRAPH, "Propoziția aceasta are cam cincizeci de litere în ea. Iar aceasta este a doua din același paragraf.") })))
        val chunks = Narration.chunks(content, 0, 800)
        val at = chunks.flatMap { it.segments }.first { it.block == 4 }.let { Position(0, it.block, it.start) }
        assertEquals(at, Rewind.from(chunks, at, 0, false))
        val back = Rewind.from(chunks, at, 5, false)
        assertTrue("$back", back < at && back >= Position(0, 2))
        assertTrue(chunks.flatMap { it.segments }.any { it.block == back.block && it.start == back.offset })
        assertEquals(Position(0), Rewind.from(chunks, Position(0), 20, false))
        assertEquals(Position(2, 0, 50_000), Rewind.from(emptyList(), Position(2, 0, 70_000), 20, true))
    }
}
