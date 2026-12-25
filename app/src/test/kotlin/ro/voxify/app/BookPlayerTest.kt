@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.voxify.app

import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import java.time.Duration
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
import org.robolectric.Shadows.shadowOf
import ro.voxify.app.data.Book
import ro.voxify.app.data.Source
import ro.voxify.app.player.BookPlayer
import ro.voxify.app.player.SleepTimer
import ro.voxify.app.voice.GoogleVoice
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.NoVoiceException
import ro.voxify.core.Position

@RunWith(RobolectricTestRunner::class)
class BookPlayerTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val world = World()
    private val voice = FakeVoice()
    private lateinit var inner: ExoPlayer
    private lateinit var player: BookPlayer
    private lateinit var book: Book

    @Before fun start() {
        val narrator = Narrator(context, freshSettings(), GoogleVoice("http://localhost:1/"), voice, world.scope, world.library::dir)
        inner = TestExoPlayerBuilder(context).build()
        player = BookPlayer(context, world.library, narrator, world.scope, world.db.books()::get, world.db.books()::lastOpened, inner)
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

    @Test fun `going back from the first words stays at the beginning when only a cover comes before`() {
        silence(0)
        player.play(book, Position(1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        player.pause()
        player.seekInChapter(5_000)
        player.jump(-BookPlayer.SKIP_MS)
        waitUntil("the beginning") { player.now.value!!.elapsedMs == 0L }
        assertEquals(1, player.now.value!!.chapter)
        waitUntil("the saved place") { saved().chapter == 1 && saved().offset == 0 }
    }

    @Test fun `going back and to the previous chapter pass over a silent one`() {
        silence(1)
        player.play(book, Position(2))
        waitUntil("playing") { player.now.value?.chapter == 2 && player.isPlaying }
        player.pause()
        player.jump(-player.now.value!!.elapsedMs - 5_000)
        val now = player.now.value!!
        assertEquals(0, now.chapter)
        assertTrue("${now.elapsedMs} of ${now.chapterMs}", now.chapterMs - now.elapsedMs in 4_000..6_000)
        player.goToChapter(2)
        waitUntil("the last chapter") { player.now.value!!.chapter == 2 }
        player.goToChapter(1)
        waitUntil("the first chapter") { player.now.value!!.chapter == 0 }
        player.jump(player.now.value!!.chapterMs + 1_000)
        assertEquals(2, player.now.value!!.chapter)
    }

    @Test fun `skipping past the last words keeps the place and finishes the book`() {
        silence(2)
        player.play(book, Position(1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        player.pause()
        player.seekInChapter(player.now.value!!.chapterMs - 5_000)
        player.jump(BookPlayer.SKIP_MS)
        player.goToChapter(2)
        waitUntil("the saved place") { saved().chapter == 1 && saved().block == 4 }
        assertEquals(1, player.now.value!!.chapter)
        player.play()
        waitUntil("the end") { saved().isFinished }
        assertEquals(saved().totalChars, saved().doneChars)
    }

    @Test fun `a finished book is saved at its end and starts over`() {
        player.play(book, Position(2, 4))
        waitUntil("the end", 60) { saved().isFinished && !player.playWhenReady }
        idle()
        assertEquals(saved().totalChars, saved().doneChars)
        player.play(saved())
        waitUntil("the beginning") { player.isPlaying }
        assertEquals(0, player.now.value!!.chapter)
    }

    @Test fun `following the eyes makes no recordings until play, which starts right there`() {
        player.play(book)
        waitUntil("playing") { player.isPlaying }
        player.pause()
        idle()
        val before = voice.said.size
        val fifthSentence = Position(2, 1, 4 * "Paragraful întâi din a treia parte merge liniștit înainte. ".length)
        player.follow(Position(1, 2))
        player.follow(fifthSentence)
        waitUntil("the followed place") { player.now.value!!.position == fifthSentence }
        assertEquals(Player.STATE_READY, player.playbackState)
        idle()
        assertEquals(before, voice.said.size)
        assertEquals(0, saved().chapter)

        player.play()
        waitUntil("playing") { player.isPlaying }
        assertEquals(fifthSentence, player.now.value!!.position)
        assertTrue("a treia parte" in voice.said[before])
    }

    @Test fun `reopening the last book makes no recordings`() {
        world.run { world.library.moveTo(book.id, Position(1, 2), Source.EYES) }
        assertTrue(world.run { player.reopenLast() })
        idle()
        assertEquals(Position(1, 2), player.now.value!!.position)
        assertTrue(voice.said.isEmpty())
    }

    @Test fun `skipping after an error stays silent until play`() {
        voice.failure = NoVoiceException("Vocea lipsește")
        player.play(book)
        waitUntil("the explanation") { player.now.value?.error != null }
        voice.failure = null
        player.seekForward()
        idle()
        assertFalse(player.playWhenReady)
        assertFalse(inner.isPlaying || inner.playWhenReady)
        assertTrue(voice.said.isEmpty())
        player.play()
        waitUntil("playing") { player.isPlaying && inner.isPlaying }
    }

    @Test fun `a sleep timer that ran out while paused does not stop the next listening`() {
        player.play(book)
        waitUntil("playing") { player.isPlaying }
        player.sleep.value = SleepTimer.At(SystemClock.elapsedRealtime() + 1_000)
        player.pause()
        idle()
        player.play()
        assertNull(player.sleep.value)
        waitUntil("playing") { player.isPlaying }
        assertTrue(player.playWhenReady)
    }

    private fun silence(chapter: Int) {
        world.run { world.library.setReadAloud(book.id, mapOf(chapter to (0..4).toSet()), false) }
        book = saved()
    }

    /** Gives anything that should not happen the time to happen. */
    private fun idle() = repeat(60) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        Thread.sleep(5)
    }
}
