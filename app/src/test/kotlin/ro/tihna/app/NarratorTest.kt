package ro.tihna.app

import java.util.Base64
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.tihna.app.data.OpenBook
import ro.tihna.app.data.Settings
import ro.tihna.app.voice.CloudProblem
import ro.tihna.app.voice.GoogleVoice
import ro.tihna.app.voice.Narrator

@RunWith(RobolectricTestRunner::class)
class NarratorTest {
    private val world = World()
    private val server = MockWebServer()
    private val phone = FakeVoice()
    private val settings = freshSettings()
    private lateinit var narrator: Narrator
    private lateinit var open: OpenBook
    private var usedBefore = 0L
    private fun used() = world.run { settings.now() }.usedThisMonth

    /** 24 kHz, 64 kbps MPEG-2 frames of 24 ms each. */
    private val mp3 = ByteArray(192 * 50).also { for (i in 0 until 50) byteArrayOf(-1, 0xF3.toByte(), 0x84.toByte(), 0xC4.toByte()).copyInto(it, i * 192) }
    private fun spoken() = MockResponse(body = """{"audioContent":"${Base64.getEncoder().encodeToString(mp3)}"}""")

    @Before fun start() {
        server.start()
        narrator = Narrator(context, settings, GoogleVoice(server.url("/v1/text:synthesize").toString()), phone, world.library::dir)
        val book = world.book(world.text("n.txt", "Pe la 1848, dl. Popescu locuia la Iași.\n\nEra o seară liniștită de toamnă."))
        open = world.run { world.library.open(book.id)!! }
        world.run {
            settings.update { Settings() }
            settings.setGoogleKey("cheie")
        }
        usedBefore = used()
    }

    @After fun stop() = server.close()

    @Test fun `asks google for the right voice and pays only once`() {
        server.enqueue(spoken())
        val chunk = open.chunks(0).first()
        val audio = world.run { narrator.audio(open, chunk) }
        assertTrue(audio.natural)
        assertTrue(audio.durationMs >= 1200)
        val request = server.takeRequest()
        val body = request.body!!.utf8()
        assertEquals("cheie", request.headers["X-Goog-Api-Key"])
        assertTrue(body, "ro-RO-Chirp3-HD-Charon" in body)
        assertTrue(body, "domnul Popescu" in body)
        assertEquals(chunk.spoken.length.toLong(), used() - usedBefore)

        world.run { narrator.audio(open, chunk) }
        assertEquals(1, server.requestCount)
        assertTrue(phone.said.isEmpty())
    }

    @Test fun `a bad key falls back to the phone without asking again for every passage`() {
        server.enqueue(MockResponse(code = 400, body = """{"error":{"code":400,"details":[{"reason":"API_KEY_INVALID"}]}}"""))
        val audio = world.run { narrator.audio(open, open.chunks(0)[0]) }
        assertFalse(audio.natural)
        assertEquals(CloudProblem.BAD_KEY, narrator.problem.value)
        world.run { narrator.audio(open, open.chunks(0).last()) }
        assertEquals(1, server.requestCount)
        assertEquals(usedBefore, used())

        narrator.retryNow()
        server.enqueue(spoken())
        assertTrue(world.run { narrator.audio(open, open.chunks(0)[0]) }.natural)
        assertNull(narrator.problem.value)
    }

    @Test fun `no internet falls back to the phone`() {
        server.close()
        assertFalse(world.run { narrator.audio(open, open.chunks(0)[0]) }.natural)
        assertEquals(CloudProblem.OFFLINE, narrator.problem.value)
    }

    @Test fun `the monthly limit stops spending before the request`() {
        world.run { settings.update { it.copy(monthlyLimit = 10) } }
        assertFalse(world.run { narrator.audio(open, open.chunks(0)[0]) }.natural)
        assertEquals(CloudProblem.LIMIT, narrator.problem.value)
        assertEquals(0, server.requestCount)
    }
}
