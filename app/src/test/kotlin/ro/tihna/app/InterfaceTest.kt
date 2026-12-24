package ro.tihna.app

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.tihna.app.data.Paper
import ro.tihna.app.ui.Place
import ro.tihna.app.ui.characters
import ro.tihna.app.ui.contrastRatio
import ro.tihna.app.ui.count
import ro.tihna.app.ui.dayText
import ro.tihna.app.ui.deadlineText
import ro.tihna.app.ui.endOf
import ro.tihna.app.ui.goalText
import ro.tihna.app.ui.nextChapters
import ro.tihna.app.ui.page
import ro.tihna.app.ui.pretty
import ro.tihna.app.ui.pageOf
import ro.tihna.app.ui.positionOf
import ro.tihna.app.ui.previewText
import ro.tihna.app.ui.silenceText
import ro.tihna.app.ui.times
import ro.tihna.app.ui.todayText
import ro.tihna.app.ui.zoomed
import ro.tihna.core.Block
import ro.tihna.core.BlockKind
import ro.tihna.core.BookContent
import ro.tihna.core.Chapter
import ro.tihna.core.Goal
import ro.tihna.core.Lang
import ro.tihna.core.Position
import ro.tihna.core.ReadingPlan
import ro.tihna.core.TodayPlan

@RunWith(RobolectricTestRunner::class)
class InterfaceTest {
    private val book = BookContent(
        "Carte", "Autor", Lang.RO,
        listOf(
            Chapter("Unu", listOf(block("Prima pagină.", 0), block("Tot prima.", 0), block("A doua pagină.", 1))),
            Chapter("Doi", listOf(block("Ultimul capitol.", 2))),
        ),
    )
    private val scanned = BookContent("Scan", "", Lang.RO, listOf(Chapter("Pagini", List(4) { Block(BlockKind.IMAGE, "", page = it) })))

    @Test fun `opening keeps one place and a way back`() {
        val stored = Position(0, 1)
        val plain = Place.opening(null, stored, started = true, voice = null)
        assertEquals(stored, plain.position)
        assertTrue(plain.kept)
        assertNull(plain.back)

        val listening = Place.opening(null, stored, started = true, voice = Position(1, 0))
        assertEquals(Position(1, 0), listening.position)
        assertFalse(listening.kept)

        val jump = Place.opening(Position(1, 0), stored, started = true, voice = null)
        assertEquals(Position(1, 0), jump.position)
        assertFalse(jump.kept)
        assertEquals(stored, jump.back)
    }

    @Test fun `a jump remembers the place and a turn clears it`() {
        val place = Place(Position(0, 1), kept = true)
        place.jump(Position(1, 0), remember = true)
        assertEquals(Position(1, 0), place.position)
        assertEquals(Position(0, 1), place.back)
        assertFalse(place.kept)
        place.jump(Position(0, 0), remember = true)
        assertEquals(Position(0, 1), place.back)
        place.turn(place.back!!, kept = true)
        assertEquals(Position(0, 1), place.position)
        assertNull(place.back)
        assertTrue(place.kept)
    }

    @Test fun `after a restore the newer place wins`() {
        val place = Place(Position(0, 1))
        place.wrote(Position(0, 1))
        val saved = SaverScope { true }.let { scope -> with(Place.Saver) { scope.save(place) } }!!
        val restored = Place.Saver.restore(saved)!!
        restored.catchUp(Position(1, 0), storedAt = System.currentTimeMillis() + 5_000, voiceActive = false)
        assertEquals(Position(1, 0), restored.position)
        assertTrue(restored.kept)

        val again = Place.Saver.restore(saved)!!
        again.catchUp(Position(0, 1), storedAt = 0, voiceActive = true)
        assertFalse(again.kept)
        assertEquals(Position(0, 1), again.position)
    }

    @Test fun `the end of a book and the printed page`() {
        assertEquals(Position(1, 0, "Ultimul capitol.".length), endOf(book, hasText = true))
        assertEquals(Position(0, 4), endOf(scanned, hasText = false))
        assertEquals(1, pageOf(book, true, Position(0, 2)))
        assertEquals(2, pageOf(book, true, Position(1, 0)))
        assertEquals(3, pageOf(scanned, false, Position(0, 3)))
        assertEquals(Position(0, 2), positionOf(book, true, 1))
        assertEquals(Position(1, 0), positionOf(book, true, 2))
        assertEquals(Position(0, 2), positionOf(scanned, false, 2))
        assertEquals(30f, zoomed(10f, 20f, 30f, 2f))
    }

    @Test fun `romanian plurals and plan wording`() {
        assertEquals("1 minut", count(1, "minut", "minute"))
        assertEquals("2 minute", count(2, "minut", "minute"))
        assertEquals("20 de minute", count(20, "minut", "minute"))
        assertEquals("101 minute", count(101, "minut", "minute"))
        assertEquals("1 caracter", characters(1))
        assertEquals("19 caractere", characters(19))
        assertEquals("20 de caractere", characters(20))
        assertEquals("1.000 de caractere", characters(1000))
        assertEquals("Următorul capitol", nextChapters(1))
        assertEquals("Următoarele 3 capitole", nextChapters(3))
        assertEquals("de 20 de ori", times(20))
        assertEquals("de 2 ori", times(2))
        assertEquals("Vocea va sări peste paragrafele alese.", silenceText(2, skip = true))
        assertEquals("Vocea va citi acest paragraf.", silenceText(1, skip = false))

        val day = LocalDate.of(2026, 12, 24)
        assertEquals("${day.prettyRo()}: nimic", dayText(day, 0, 0))
        assertEquals("${day.prettyRo()}: 1 minut citit, 2 minute ascultate", dayText(day, 1, 2))
        assertEquals("Până pe ${day.prettyRo()}", goalText(Goal.ByDate(day)))
        assertEquals("20 de minute pe zi", goalText(Goal.PerDay(20)))

        val plan = ReadingPlan.today(Goal.ByDate(day.plusDays(2)), 10_000, 1_000, 0, day)
        assertTrue(previewText(Goal.ByDate(day.plusDays(2)), plan).startsWith("Înseamnă cam "))
        assertEquals("Termen: ${day.plusDays(2).prettyRo()}", deadlineText(Goal.ByDate(day.plusDays(2)), plan))
        assertTrue(todayText(plan).startsWith("Azi: "))
        assertEquals("Termenul a trecut. Alege altă dată.", deadlineText(Goal.ByDate(day.minusDays(1)), TodayPlan(100, 0, day.minusDays(1), overdue = true)))
    }

    @Test fun `paper and ink stay readable`() {
        listOf(Paper.AUTO to false, Paper.AUTO to true, Paper.WHITE to false, Paper.SEPIA to false, Paper.NIGHT to true).forEach { (paper, dark) ->
            val colors = page(paper, dark)
            assertTrue("$paper ink", contrastRatio(colors.ink, colors.background) >= 4.5f)
            assertTrue("$paper faint", contrastRatio(colors.faint.copy(alpha = 1f).composite(colors.faint.alpha, colors.background), colors.background) >= 3f)
        }
    }

    private fun block(text: String, page: Int) = Block(BlockKind.PARAGRAPH, text, page)
}

private fun LocalDate.prettyRo() = pretty()

private fun Color.composite(alpha: Float, behind: Color) = Color(
    red = red * alpha + behind.red * (1 - alpha),
    green = green * alpha + behind.green * (1 - alpha),
    blue = blue * alpha + behind.blue * (1 - alpha),
)
