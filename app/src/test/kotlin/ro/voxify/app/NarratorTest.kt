package ro.voxify.app

import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.CloudProblem
import ro.voxify.app.voice.GoogleVoice
import ro.voxify.app.voice.Narrator
import ro.voxify.core.Lang

@RunWith(RobolectricTestRunner::class)
class NarratorTest {
    private val world = World()
    private val server = MockWebServer()
    private val phone = FakeVoice()
    private val liana = FakeHdVoice()
    private val kokoro = FakeHdVoice()
    private val settings = freshSettings()
    private lateinit var narrator: Narrator
    private lateinit var open: OpenBook
    private var usedBefore = 0L
    private fun used() = world.run { settings.now() }.usedThisMonth

    /** 24 kHz, 64 kbps MPEG-2 frames of 24 ms each. */
    private val mp3 = ByteArray(192 * 50).also { for (i in 0 until 50) byteArrayOf(-1, 0xF3.toByte(), 0x84.toByte(), 0xC4.toByte()).copyInto(it, i * 192) }
    private fun spoken() = MockResponse(body = """{"audioContent":"${Base64.getEncoder().encodeToString(mp3)}"}""")

    private fun slowly() = spoken().newBuilder().headersDelay(500, TimeUnit.MILLISECONDS).build()

    @Before fun start() {
        server.start()
        narrator = Narrator(context, settings, GoogleVoice(server.url("/v1/text:synthesize").toString()), phone, world.scope, world.library::dir, mapOf(Lang.RO to liana, Lang.EN to kokoro))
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

    @Test fun `voices are compared on the same text and paid for once`() {
        repeat(2) { server.enqueue(spoken()) }
        val text = "Un pasaj de încercat."
        world.run { narrator.preview(text, Lang.RO, "Kore"); narrator.preview(text, Lang.RO, "Kore"); narrator.preview(text, Lang.RO, "Puck") }
        assertEquals(2, server.requestCount)
        assertEquals(2L * text.length, used() - usedBefore)
        assertTrue("Chirp3-HD-Kore" in server.takeRequest().body!!.utf8())
        assertTrue(world.run { narrator.preview(text, Lang.RO, null) }.length() > 0)
    }

    private fun useLiana() = world.run { settings.update { it.copy(naturalVoice = false, hdVoices = true) } }

    @Test fun `liana reads on the phone, once for each passage, and the times survive a restart`() {
        useLiana()
        val chunk = open.chunks(0, short = true)[0]
        val both = world.run { listOf(world.scope.async { narrator.audio(open, chunk) }, world.scope.async { narrator.audio(open, chunk) }).awaitAll() }
        assertEquals(both[0].file, both[1].file)
        assertEquals(chunk.segments.size, liana.said.size)
        assertEquals(chunk.segments.size, both[0].endsMs.size)
        assertEquals(both[0].durationMs, both[0].endsMs.last() + chunk.pauseMs)
        val again = Narrator(context, settings, GoogleVoice("http://localhost:1/"), phone, world.scope, world.library::dir, mapOf(Lang.RO to liana, Lang.EN to kokoro))
        assertEquals(both[0].endsMs, again.known(open, chunk, world.run { settings.now() })!!.endsMs)
        assertEquals(0, server.requestCount)
        assertTrue(phone.said.isEmpty())
        assertEquals(usedBefore, used())
    }

    @Test fun `each language has its own offline voice, and each speaker its own recordings`() {
        useLiana()
        val added = world.book(world.text("e.txt", "The old man closed the door quietly and sat down.\n\nIt was a quiet winter evening in the village, and nobody said a word."))
        val english = world.run { world.library.open(added.id)!! }
        val chunk = english.chunks(0, short = true)[0]
        val first = world.run { narrator.audio(english, chunk) }
        assertTrue(liana.said.isEmpty())
        assertEquals("af_heart", kokoro.who)
        world.run { settings.update { it.copy(speaker = "bm_george") } }
        assertTrue(world.run { narrator.audio(english, chunk) }.file != first.file)
        assertEquals("bm_george", kokoro.who)
        // Not downloaded: the phone reads and the reader is told what to do.
        kokoro.isReady = false
        world.run { narrator.audio(english, chunk.copy(spoken = "Another passage.")) }
        assertEquals("Another passage.", phone.said.last())
        assertTrue("Kokoro HD" in narrator.hdProblem.value!!)
        assertEquals(0, server.requestCount)
    }

    @Test fun `when liana cannot read the phone does, and never google`() {
        useLiana()
        val chunk = open.chunks(0, short = true)[0].copy(spoken = "Un pasaj nou.")
        liana.failure = java.io.IOException("no memory")
        assertFalse(world.run { narrator.audio(open, chunk) }.natural)
        assertTrue(narrator.hdProblem.value != null)
        assertEquals(listOf("Un pasaj nou."), phone.said)
        assertEquals(0, server.requestCount)
        liana.failure = null
        narrator.retryNow()
        world.run { narrator.audio(open, chunk) }
        assertNull(narrator.hdProblem.value)
        assertTrue(liana.said.isNotEmpty())
        // Deleted while it was chosen.
        liana.isReady = false
        world.run { narrator.audio(open, chunk.copy(spoken = "Alt pasaj.")) }
        assertEquals("Alt pasaj.", phone.said.last())
        assertEquals(0, server.requestCount)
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

    @Test fun `a recording asked for is kept even if the listener skips on`() {
        server.enqueue(slowly())
        val chunk = open.chunks(0)[0]
        val listener = world.scope.launch { narrator.audio(open, chunk) }
        waitUntil("the request") { server.requestCount == 1 }
        listener.cancel()
        assertTrue(world.run { narrator.audio(open, chunk) }.natural)
        assertEquals(1, server.requestCount)
        assertEquals(chunk.spoken.length.toLong(), used() - usedBefore)
        assertTrue(phone.said.isEmpty())
    }

    @Test fun `requests in parallel do not pass the monthly limit`() {
        repeat(4) { server.enqueue(slowly()) }
        val chunk = open.chunks(0)[0]
        world.run { settings.update { it.copy(monthlyLimit = usedBefore + chunk.spoken.length + 5) } }
        val texts = listOf("a", "b", "c", "d").map { chunk.copy(spoken = chunk.spoken.dropLast(1) + it) }
        val results = world.run { texts.map { world.scope.async { runCatching { narrator.natural(open, it) } } }.awaitAll() }
        assertEquals(1, results.count { it.isSuccess })
        assertTrue(results.mapNotNull { it.exceptionOrNull() }.all { (it as CloudException).problem == CloudProblem.LIMIT })
        assertEquals(1, server.requestCount)
        assertEquals(chunk.spoken.length.toLong(), used() - usedBefore)
    }

    @Test fun `a recording that cannot be saved is not bought again and again`() {
        server.enqueue(spoken())
        File(world.library.dir(open.id), "audio").writeText("in the way")
        repeat(3) { assertFalse(world.run { narrator.audio(open, open.chunks(0)[0]) }.natural) }
        assertEquals(CloudProblem.STORAGE, narrator.problem.value)
        assertEquals(1, server.requestCount)
    }

    @Test fun `an answer lost on the way still counts, because google may charge for it`() {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
        val chunk = open.chunks(0)[0]
        assertFalse(world.run { narrator.audio(open, chunk) }.natural)
        assertEquals(CloudProblem.OFFLINE, narrator.problem.value)
        assertEquals(chunk.spoken.length.toLong(), used() - usedBefore)
    }

    @Test fun `a server error is temporary and costs nothing`() {
        server.enqueue(MockResponse(code = 503))
        assertFalse(world.run { narrator.audio(open, open.chunks(0)[0]) }.natural)
        assertEquals(CloudProblem.BUSY, narrator.problem.value)
        assertEquals(usedBefore, used())
    }

    @Test fun `a refused passage goes to the phone and the next one back to google`() {
        server.enqueue(MockResponse(code = 400, body = """{"error":{"code":400,"status":"INVALID_ARGUMENT"}}"""))
        server.enqueue(spoken())
        val chunk = open.chunks(0)[0]
        assertFalse(world.run { narrator.audio(open, chunk) }.natural)
        assertEquals(CloudProblem.REFUSED, narrator.problem.value)
        assertTrue(world.run { narrator.audio(open, chunk.copy(spoken = "Altceva.")) }.natural)
        assertNull(narrator.problem.value)
    }
}
