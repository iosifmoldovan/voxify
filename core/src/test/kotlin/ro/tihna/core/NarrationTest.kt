package ro.tihna.core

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

    @Test fun indexRoundTrips() {
        val index = BookIndex(content)
        assertEquals(0f, index.progress(Position()), 0f)
        assertEquals(1f, index.progress(Position(1, 0, 6)), 0f)
        for (c in 0..index.total) assertEquals(c, index.charsBefore(index.positionAt(c)))
    }
}
