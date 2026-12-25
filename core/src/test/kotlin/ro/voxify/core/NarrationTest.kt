package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationTest {
    private fun split(s: String) = Sentences.split(s).map { s.substring(it.first, it.last + 1) }

    @Test fun sentencesRespectAbbreviationsAndInitials() {
        assertEquals(listOf("I. L. Caragiale a scris mult.", "Dl. Goe a râs."), split("I. L. Caragiale a scris mult. Dl. Goe a râs."))
        assertEquals(listOf("„Vii?”", "„Da!”", "Au plecat…", "Apoi tăcere."), split("„Vii?” „Da!” Au plecat… Apoi tăcere."))
        assertEquals(listOf("A costat 3.5 lei."), split("A costat 3.5 lei."))
        assertEquals(listOf("Domnea Carol I.", "Era pace."), split("Domnea Carol I. Era pace."))
        assertEquals(listOf("Vers unu", "Vers doi"), split("Vers unu\nVers doi"))
        assertEquals(listOf("A dat din cap.", "Apoi a plecat.", "Vezi cap. 3 și cap. IV."), split("A dat din cap. Apoi a plecat. Vezi cap. 3 și cap. IV."))
        assertEquals(listOf("Alexandru I. Cuza a venit pe 5 dec. 1859."), split("Alexandru I. Cuza a venit pe 5 dec. 1859."))
        assertEquals(listOf("– Stai! – strigă el.", "– Nu!"), split("– Stai! – strigă el. – Nu!"))
        assertEquals(listOf("He said no.", "Then he left."), split("He said no. Then he left."))
    }

    private val content = BookContent(
        "T", "A", Lang.RO,
        listOf(
            Chapter("Unu", listOf(
                Block(BlockKind.HEADING, "Capitolul I"),
                Block(BlockKind.PARAGRAPH, "Prima propoziție. A doua propoziție."),
                Block(BlockKind.PARAGRAPH, "12", skip = SkipReason.PAGE_NUMBER),
                Block(BlockKind.PARAGRAPH, "Alt paragraf mai lung decât primul."),
            )),
            Chapter("Doi", listOf(Block(BlockKind.PARAGRAPH, "Final."))),
        ),
    )

    @Test fun chunksSkipNoiseAndKeepSourceRanges() {
        val chunks = Narration.chunks(content, 0, 600)
        assertEquals("Capitolul unu.", chunks[0].spoken)
        assertEquals("Prima propoziție. A doua propoziție.\nAlt paragraf mai lung decât primul.", chunks[1].spoken)
        assertEquals(listOf(1, 1, 3), chunks[1].segments.map { it.block })
        assertEquals(Narration.PAUSE_CHAPTER, chunks.last().pauseMs)
        val middle = chunks[1].fractionOf(Position(0, 1, 20))
        assertEquals(18, chunks[1].segmentAt(middle + 0.01f).start)
    }

    @Test fun userOverridesDecide() {
        val blocks = content.chapters[0].blocks.toMutableList()
        blocks[2] = blocks[2].copy(readAloud = true)
        blocks[3] = blocks[3].copy(readAloud = false)
        val chunks = Narration.chunks(content.copy(chapters = listOf(Chapter("Unu", blocks))), 0, 600)
        assertTrue(chunks.last().spoken.endsWith("12"))
    }

    @Test fun longSentencesAreBroken() {
        val long = "Cuvinte multe, " .repeat(80).trim()
        val chunks = Narration.chunks(BookContent("", "", Lang.RO, listOf(Chapter("", listOf(Block(BlockKind.PARAGRAPH, long))))), 0, 300)
        assertTrue(chunks.all { it.spoken.length <= 300 })
        assertEquals(long.length, chunks.last().segments.last().end)
    }

    private fun check(blocks: List<Block>, max: Int): List<Chunk> {
        val chunks = Narration.chunks(BookContent("", "", Lang.RO, listOf(Chapter("", blocks))), 0, max)
        chunks.forEach { assertTrue("${it.spoken.length}: ${it.spoken}", it.spoken.length <= max) }
        // Every word of the source is inside some segment, in order.
        blocks.forEachIndexed { b, block ->
            val parts = chunks.flatMap { it.segments }.filter { it.block == b }
            assertEquals(block.text.filter { !it.isWhitespace() }, parts.joinToString("") { block.text.substring(it.start, it.end) }.filter { !it.isWhitespace() })
        }
        return chunks
    }

    @Test fun headingsHoldingWholeParagraphsAreBroken() {
        val chunks = check(listOf(Block(BlockKind.HEADING, "O frază întreagă pusă greșit în titlu, cu virgulă. ".repeat(200).trim())), 480)
        assertTrue(chunks.size > 15)
        assertTrue(chunks.none { ",." in it.spoken })
        assertEquals(Narration.PAUSE_SENTENCE, chunks[0].pauseMs)
        check(listOf(Block(BlockKind.HEADING, "FĂRĂ PUNCT ȘI FĂRĂ SFÂRȘIT ".repeat(100).trim())), 480)
        check(listOf(Block(BlockKind.HEADING, "x".repeat(3000))), 480)
    }

    @Test fun chunksStayWithinTheLimitAfterExpansion() {
        val dense = listOf("2 km² 2 m² 22222 kg ", "§", "222222 de pagini, ", "etc. ș.a.m.d. î.e.n. ", "nr. 2 bl. 2 sc. 2 ap. 2 ")
        for (piece in dense) for (kind in listOf(BlockKind.PARAGRAPH, BlockKind.HEADING)) for (max in listOf(80, 480)) {
            check(listOf(Block(kind, piece.repeat(150).trim())), max)
        }
    }

    @Test fun chaptersOpenWithShortPassagesAndGoOnWithLongOnes() {
        val blocks = List(20) { Block(BlockKind.PARAGRAPH, "Aceasta este o propoziție obișnuită. ".repeat(5).trim()) }
        val sizes = Narration.chunks(BookContent("", "", Lang.RO, listOf(Chapter("", blocks))), 0, 800).map { it.spoken.length }
        assertTrue(sizes.toString(), sizes.take(2).all { it <= 400 })
        assertTrue(sizes.toString(), sizes.drop(2).dropLast(1).all { it in 441..800 })
    }

    @Test fun indexRoundTrips() {
        val index = BookIndex(content)
        assertEquals(0f, index.progress(Position()), 0f)
        assertEquals(1f, index.progress(Position(1, 0, 6)), 0f)
        for (c in 0..index.total) assertEquals(c, index.charsBefore(index.positionAt(c)))
    }
}
