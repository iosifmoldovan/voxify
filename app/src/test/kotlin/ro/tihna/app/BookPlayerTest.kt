@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.tihna.app

import androidx.media3.common.Player
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.tihna.app.data.Book
import ro.tihna.app.player.BookPlayer
import ro.tihna.app.player.SleepTimer
import ro.tihna.app.voice.GoogleVoice
import ro.tihna.app.voice.Narrator
import ro.tihna.app.voice.NoVoiceException
import ro.tihna.core.Position

@RunWith(RobolectricTestRunner::class)
class BookPlayerTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val world = World()
    private val voice = FakeVoice()
    private lateinit var player: BookPlayer
    private lateinit var book: Book

    @Before fun start() {
        val narrator = Narrator(context, freshSettings(), GoogleVoice("http://localhost:1/"), voice, world.library::dir)
        player = BookPlayer(context, world.library, narrator, world.scope, world.db.books()::get, world.db.books()::lastOpened, TestExoPlayerBuilder(context).build())
        fun part(name: String) = List(4) { "Paragraful ${listOf("întâi", "doi", "trei", "patru")[it]} din $name merge liniștit înainte. ".repeat(6) }.joinToString("\n\n")
        book = world.book(world.text("p.txt", "Capitolul 1\n\n${part("prima parte")}\n\nCapitolul 2\n\n${part("a doua parte")}\n\nCapitolul 3\n\n${part("a treia parte")}"))
    }

    @After fun stop() { player.release() }

    private fun saved() = world.run { world.db.books().get(book.id)!! }

    @Test fun `plays through the chapters in order and finishes the book`() {
        player.play(book)
        waitUntil("the end", 60) { saved().isFinished }
        val text = voice.said.joinToString(" ")
        val order = listOf("prima parte", "a doua parte", "a treia parte").map { text.indexOf(it) }
        assertEquals(order.sorted(), order)
        assertTrue(order.all { it >= 0 })
        assertEquals(voice.said.distinct().size, voice.said.size)
        assertFalse(player.playWhenReady)
    }

    @Test fun `starts where reading stopped`() {
        player.play(book, Position(1, 3, 0))
        waitUntil("chapter two") { player.now.value?.chapter == 1 && player.isPlaying }
        assertTrue(voice.said.none { "prima parte" in it })
        assertTrue(player.now.value!!.segment.block >= 3)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(3, player.mediaItemCount)
    }

    @Test fun `sleeping at the end of a chapter stops before the next one`() {
        player.sleep.value = SleepTimer.EndOfChapter
        player.play(book)
        waitUntil("the pause", 60) { player.now.value?.chapter == 1 }
        assertFalse(player.playWhenReady)
        assertNull(player.sleep.value)
        waitUntil("the saved place") { saved().chapter == 0 && saved().doneChars > 0 || saved().chapter == 1 }
        assertFalse(saved().isFinished)
    }

    @Test fun `headset buttons skip fifteen seconds or a chapter`() {
        player.play(book, Position(1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        player.pause()
        player.seekToDefaultPosition(1)
        waitUntil("the start of the chapter") { player.now.value!!.elapsedMs < 200 }
        player.seekToNext()
        waitUntil("fifteen seconds") { player.now.value!!.elapsedMs in 14_000..16_000 }
        assertEquals(1, player.now.value!!.chapter)
        player.settings = player.settings.copy(headsetSkipsChapter = true)
        player.seekToNext()
        waitUntil("the next chapter") { player.now.value!!.chapter == 2 }
    }

    @Test fun `going back crosses into the previous chapter`() {
        player.play(book, Position(1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        player.pause()
        player.jump(-player.now.value!!.elapsedMs - 5_000)
        waitUntil("the previous chapter") { player.now.value!!.chapter == 0 }
        val now = player.now.value!!
        assertTrue("${now.elapsedMs} of ${now.chapterMs}", now.chapterMs - now.elapsedMs in 4_000..6_000)
    }

    @Test fun `a missing voice is explained and play tries again`() {
        voice.failure = NoVoiceException("Vocea lipsește")
        player.play(book)
        waitUntil("the explanation") { player.now.value?.error != null }
        assertEquals("Vocea lipsește", player.now.value!!.error)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        voice.failure = null
        player.play()
        waitUntil("playing") { player.isPlaying }
        assertNull(player.now.value!!.error)
    }
}
