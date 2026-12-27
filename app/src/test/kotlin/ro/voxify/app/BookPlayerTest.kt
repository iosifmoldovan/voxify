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
import android.net.Uri
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import ro.voxify.app.data.AudioTags
import ro.voxify.app.data.Book
import ro.voxify.app.data.ImportResult
import ro.voxify.app.data.Library
import ro.voxify.app.data.Slept
import ro.voxify.core.BookContent
import ro.voxify.core.Lang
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
    private val liana = FakeHdVoice()
    private val kokoro = FakeHdVoice()
    private val store = freshSettings()
    private lateinit var inner: ExoPlayer
    private lateinit var player: BookPlayer
    private lateinit var book: Book

    @Before fun start() {
        val narrator = Narrator(context, store, GoogleVoice("http://localhost:1/"), voice, world.scope, world.library::dir, mapOf(Lang.RO to liana, Lang.EN to kokoro))
        inner = TestExoPlayerBuilder(context).build()
        player = BookPlayer(context, world.library, narrator, world.scope, world.db.books()::get, world.db.books()::lastOpened, inner)
        fun part(name: String) = List(4) { "Paragraful ${listOf("întâi", "doi", "trei", "patru")[it]} din $name merge liniștit înainte. ".repeat(6) }.joinToString("\n\n")
        book = world.book(world.text("p.txt", "Capitolul 1\n\n${part("prima parte")}\n\nCapitolul 2\n\n${part("a doua parte")}\n\nCapitolul 3\n\n${part("a treia parte")}"))
    }

    @After fun stop() { player.release(); world.run { store.update { it.copy(naturalVoice = true, hdVoices = false) } } }

    private fun useLiana() {
        world.run { store.update { it.copy(naturalVoice = false, hdVoices = true) } }
        player.settings = world.run { store.now() }
    }

    @Test fun `liana reads to the end without saying anything twice`() {
        useLiana()
        player.play(book)
        waitUntil("the end", 90) { saved().isFinished }
        assertTrue(voice.said.isEmpty())
        val text = liana.said.joinToString(" ")
        assertEquals(listOf("prima parte", "a doua parte", "a treia parte").map { text.indexOf(it) }.sorted(), listOf("prima parte", "a doua parte", "a treia parte").map { text.indexOf(it) })
        // Nothing is left out, and passages that are word for word the same share a recording.
        val open = world.run { world.library.open(book.id)!! }
        val chunks = open.content.chapters.indices.flatMap { open.chunks(it, short = true) }.distinctBy { it.key("") }
        assertEquals(chunks.sumOf { it.segments.size }, liana.said.size)
    }

    @Test fun `the marked sentence is the one being heard`() {
        useLiana()
        player.play(book, Position(1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying && player.currentPosition > 500 }
        player.pause()
        val open = world.run { world.library.open(book.id)!! }
        val chunks = open.chunks(1, short = true)
        // The first pieces are made; every sentence in them starts exactly after the one before.
        var before = 0L
        for (chunk in chunks.take(3)) {
            var at = before
            for ((segment, part) in chunk.segments.zip(chunk.parts(Narrator.SENTENCE_PAUSE))) {
                val length = part.first.length * 100L + part.second
                player.seekInChapter(at + 30)
                waitUntil("sentence at $at") { player.now.value?.segment == segment }
                player.seekInChapter(at + length - 60)
                waitUntil("the end of the sentence at $at") { player.now.value?.segment == segment }
                at += length
            }
            before = at + chunk.pauseMs
        }
        // And the other way: choosing a sentence starts at its first word.
        val second = chunks[1].segments.last()
        player.goTo(Position(1, second.block, second.start))
        waitUntil("the chosen sentence") { player.now.value?.segment == second }
    }

    @Test fun `changing the voice in the middle keeps the place`() {
        player.play(book, Position(1, 3, 0))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        val at = player.now.value!!.position
        useLiana()
        waitUntil("liana") { liana.said.isNotEmpty() && player.isPlaying }
        // The voice may have gone on by a paragraph meanwhile.
        assertTrue(player.now.value!!.position.block in at.block..at.block + 1)
        assertEquals(1, player.now.value!!.chapter)
        val phoneSaid = voice.said.size
        waitUntil("more of liana") { liana.said.size > 2 }
        assertEquals(phoneSaid, voice.said.size)
        world.run { store.update { it.copy(hdVoices = false) } }
        player.settings = world.run { store.now() }
        waitUntil("the phone again") { player.isPlaying && player.now.value!!.position >= at }
    }

    @Test fun `quick jumps end at the last place asked for`() {
        useLiana()
        player.play(book)
        for (i in 0 until 12) { player.goToChapter(i % 3); if (i % 3 == 1) player.jump(20_000) }
        player.goTo(Position(2, 2, 0))
        waitUntil("the last place") { player.isPlaying && player.now.value?.chapter == 2 && player.now.value!!.segment.block >= 2 }
        assertNull(player.now.value!!.error)
    }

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
        player.jump(-player.skipMs)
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
        player.jump(player.skipMs)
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

    @Test fun `each book keeps its own speed`() {
        player.play(book)
        waitUntil("playing") { player.isPlaying }
        player.setSpeed(1.5f)
        waitUntil("the saved speed") { saved().speed == 1.5f }
        player.settings = player.settings.copy(speed = 1.25f)
        assertEquals(1.5f, inner.playbackParameters.speed)
        val other = world.book(world.text("q.txt", "O altă carte, care se ascultă cu viteza obișnuită a tuturor cărților."))
        player.play(other)
        waitUntil("the other book") { player.now.value?.bookId == other.id }
        assertEquals(1.25f, player.now.value!!.speed)
        player.play(saved())
        waitUntil("the first book") { player.now.value?.bookId == book.id }
        assertEquals(1.5f, inner.playbackParameters.speed)
    }

    @Test fun `after the sleep timer the listener can go back to where it was set`() {
        player.play(book, Position(1, 1))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        val from = player.now.value!!.position
        player.setSleep(SleepTimer.At(SystemClock.elapsedRealtime() + 3_000))
        player.moreSleep(0)
        waitUntil("the timer") { !player.playWhenReady }
        assertEquals(Slept(book.id, from).bookId, player.slept.value!!.bookId)
        assertTrue(player.slept.value!!.from >= from)
        player.goTo(player.slept.value!!.from)
        waitUntil("the place") { player.now.value!!.position == player.slept.value!!.from }
        player.setSleep(null)
        assertNull(player.slept.value)
    }

    /** The clock of these tests runs hours ahead while a voice is made, so every pause here is a long one. */
    @Test fun `after a long pause the voice starts a little earlier, unless told not to`() {
        player.settings = player.settings.copy(rewind = false)
        player.play(book, Position(1, 3))
        waitUntil("playing") { player.now.value?.chapter == 1 && player.isPlaying }
        fun again(): Pair<Position, Position> {
            player.pause()
            idle()
            val left = player.now.value!!.position
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(2))
            player.play()
            waitUntil("playing") { player.isPlaying }
            return left to player.now.value!!.position
        }
        again().let { (left, now) -> assertTrue("$now after $left", now >= left) }
        player.settings = player.settings.copy(rewind = true)
        again().let { (left, now) -> assertTrue("$now after $left", now < left) }
        assertEquals(1, player.now.value!!.chapter)
    }

    @Test fun `after a jump the listener can go back to where he was`() {
        player.play(book, Position(0, 2))
        waitUntil("playing") { player.now.value?.chapter == 0 && player.isPlaying }
        player.pause()
        idle()
        val at = player.now.value!!.position
        assertNull(player.cameFrom.value)
        player.jump(5_000)
        assertNull(player.cameFrom.value)
        val left = player.now.value!!.position
        player.goToChapter(1)
        waitUntil("chapter two") { player.now.value!!.chapter == 1 }
        player.goToChapter(2)
        waitUntil("chapter three") { player.now.value!!.chapter == 2 }
        assertTrue(player.cameFrom.value!!.from in at..left)
        player.goBack()
        waitUntil("the old place") { player.now.value!!.chapter == 0 }
        assertTrue(player.now.value!!.position in at..left)
        assertNull(player.cameFrom.value)
    }

    @Test fun `a recorded book plays its chapters, also two from one file`() {
        fun wav(name: String, seconds: Int) = File(context.cacheDir, name).apply { writeBytes(world.run { FakeVoice().wav("x".repeat(seconds * 20), Lang.RO) }) }
        val tags = mapOf("2.wav" to AudioTags(album = "Povești", author = "Un autor", durationMs = 20_000), "10.wav" to AudioTags(album = "Povești", title = "Finalul", durationMs = 12_000))
        val library = Library(context, world.db, world.scope, probe = { tags.getValue(it.lastPathSegment!!) })
        library.importAll(listOf("10.wav" to 12, "2.wav" to 20).map { (n, s) -> Uri.fromFile(wav(n, s)) })
        val id = (world.run { library.importResults.first() } as ImportResult.Done).bookId
        val audio = world.run { world.db.books().get(id)!! }
        assertEquals("Povești", audio.title)
        assertEquals("Un autor", audio.author)
        assertTrue(audio.totalChars in 530..533)
        // As if the first file had a chapter mark in the middle.
        val file = File(library.dir(id), "content.json")
        val content = Json.decodeFromString<BookContent>(file.readText())
        assertEquals(listOf("2", "Finalul"), content.chapters.map { it.title })
        file.writeText(
            Json.encodeToString(
                content.copy(
                    chapters = listOf(content.chapters[0], content.chapters[0].copy(title = "2 b"), content.chapters[1]),
                    audio = listOf(content.audio!![0].copy(endMs = 8_000), content.audio!![0].copy(startMs = 8_000), content.audio!![1]),
                ),
            ),
        )
        val own = Library(context, world.db, world.scope)
        val recorded = BookPlayer(context, own, Narrator(context, freshSettings(), GoogleVoice("http://localhost:1/"), voice, world.scope, own::dir), world.scope, world.db.books()::get, world.db.books()::lastOpened, TestExoPlayerBuilder(context).build())
        recorded.play(audio, Position(0, 0, 5_000))
        waitUntil("playing") { recorded.isPlaying }
        assertTrue(recorded.now.value!!.recorded)
        assertEquals(8_000L, recorded.now.value!!.chapterMs)
        assertTrue(recorded.now.value!!.elapsedMs >= 5_000)
        waitUntil("the second part of the file") { recorded.now.value!!.chapter == 1 && recorded.isPlaying }
        assertEquals(12_000L, recorded.now.value!!.chapterMs)
        waitUntil("the end", 60) { world.run { world.db.books().get(id)!! }.isFinished }
        assertTrue(voice.said.isEmpty())
        recorded.release()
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
