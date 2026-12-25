package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookQuestionTest {
    private val content = BookContent("Cartea", "Autor", Lang.RO, List(60) { c ->
        Chapter("Capitolul ${c + 1}", List(40) { b -> Block(BlockKind.PARAGRAPH, if (c == 41 && b == 7) "Corabia lui Ștefan a plecat din port dimineața." else "Un paragraf obișnuit despre vreme și drumuri, numărul $b, fără nimic deosebit în el.") } + Block(BlockKind.PARAGRAPH, "Nota 5", skip = SkipReason.FOOTNOTE))
    })

    @Test fun `a question about a long book takes the passages that matter`() {
        val q = BookQuestion.ask(content, Position(2, 3), "Când a plecat corăbiei lui Ștefan?")
        assertTrue("Corabia lui Ștefan" in q.prompt)
        assertTrue(q.prompt.length < 90_000)
        val number = Regex("\\[(\\d+)] Corabia").find(q.prompt)!!.groupValues[1].toInt()
        assertEquals(Position(41, 7), q.places[number - 1])
        assertTrue(Position(2, 3) in q.places)
    }

    @Test fun `a summary is made of its chapter alone`() {
        val q = BookQuestion.summary(content, 41)
        assertEquals(40, q.places.size); assertTrue(q.places.all { it.chapter == 41 }); assertFalse("Nota 5" in q.prompt)
    }

    @Test fun `a passage is explained among its neighbours`() {
        val q = BookQuestion.explain(content, Position(41, 7, 0), Position(41, 7, 7))
        assertTrue(q.prompt.endsWith("„Corabia”")); assertEquals(11, q.places.size)
    }

    @Test fun `sources are read out of an answer`() = assertEquals(listOf(3, 12), BookQuestion.sources("A plecat [3] dimineața [12][3]."))
}
