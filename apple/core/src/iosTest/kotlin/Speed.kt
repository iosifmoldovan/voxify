package ro.voxify.core

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class SpeedTest {
    /** A long chapter has to be ready before anyone notices that it is being made. */
    @Test fun aLongChapterIsReadyQuickly() {
        val text = "În 1990, la ora 7:30, dl. Popescu a plecat – fără grabă – spre „Casa Mare” (vezi p. 12), unde îl așteptau 21 de prieteni. " +
            "Nu știa ce o să-i spună. Apoi, după cap. III, a citit din Rom. 8:28 și a tăcut multă vreme, privind pe fereastră cum se lasă seara peste sat."
        val blocks = List(120) { Block(BlockKind.PARAGRAPH, "$text $text") }
        val (chunks, time) = measureTimedValue { Narration.chunks(BookContent("", "", Lang.RO, listOf(Chapter("", blocks))), 0, 800) }
        println("A chapter of ${blocks.sumOf { it.text.length }} characters: ${chunks.size} passages in $time")
        assertTrue(time < 3.seconds, "$time")
    }
}
