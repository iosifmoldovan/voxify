package ro.voxify.app

import java.io.File
import java.security.MessageDigest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.ModelException
import ro.voxify.app.voice.ModelFile
import ro.voxify.app.voice.VoiceFiles

@RunWith(RobolectricTestRunner::class)
class VoiceFilesTest {
    private val world = World()
    private val server = MockWebServer()
    private val folder = File(context.filesDir, "voices/liana-high")
    private val voice = ByteArray(3_000_000) { (it * 31 / 7).toByte() }
    private val how = "{}".toByteArray()
    private lateinit var model: VoiceFiles
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun answer(bytes: ByteArray, code: Int = 200) = MockResponse.Builder().code(code).body(Buffer().write(bytes)).build()

    @Before fun start() {
        folder.deleteRecursively()
        server.start()
        val files = listOf(ModelFile("v.onnx.json", server.url("/how").toString(), how.size.toLong(), sha(how)), ModelFile("v.onnx", server.url("/voice").toString(), voice.size.toLong(), sha(voice)))
        model = VoiceFiles(context, HdVoice.LIANA, files, OkHttpClient())
    }

    @After fun stop() { server.close(); folder.deleteRecursively() }

    private fun fetch(): Pair<Throwable?, List<Long>> {
        val told = ArrayList<Long>()
        return world.run { runCatching { model.fetch { done, _ -> told += done } }.exceptionOrNull() } to told
    }

    @Test fun `downloads once, says how far it is and does not ask again`() {
        server.enqueue(answer(how)); server.enqueue(answer(voice))
        val (problem, told) = fetch()
        assertEquals(null, problem)
        assertTrue(model.isReady)
        assertTrue(told.size >= 4 && told == told.sorted())
        assertEquals(null, fetch().first)
        assertEquals(2, server.requestCount)
        assertTrue(VoiceFiles(context, HdVoice.LIANA, listOf(ModelFile("v.onnx", "", voice.size.toLong(), "")), OkHttpClient()).isReady)
    }

    @Test fun `goes on from where the connection was lost`() {
        server.dispatcher = object : Dispatcher() {
            var first = true
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath == "/how") return answer(how)
                val from = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                if (first) { first = false; return MockResponse.Builder().body(Buffer().write(voice)).onResponseBody(SocketEffect.CloseSocket()).build() }
                return answer(voice.copyOfRange(from, voice.size), if (from > 0) 206 else 200)
            }
        }
        assertTrue(fetch().first is java.io.IOException)
        assertFalse(model.isReady)
        val have = File(folder, "v.onnx.part").length()
        assertEquals(null, fetch().first)
        assertTrue(model.isReady)
        assertTrue(File(folder, "v.onnx").readBytes().contentEquals(voice))
        repeat(2) { server.takeRequest() }
        val again = server.takeRequest()
        if (have > 0) assertEquals("bytes=$have-", again.headers["Range"])
    }

    @Test fun `a server that starts over does not spoil the file`() {
        folder.mkdirs()
        File(folder, "v.onnx.json").writeBytes(how)
        File(folder, "v.onnx.part").writeBytes(ByteArray(1000) { 9 })
        server.enqueue(answer(voice))
        assertEquals(null, fetch().first)
        assertTrue(File(folder, "v.onnx").readBytes().contentEquals(voice))
    }

    @Test fun `a damaged file is thrown away and can be fetched again`() {
        server.enqueue(answer(how)); server.enqueue(answer(voice.copyOf().also { it[5000] = (it[5000] + 1).toByte() }))
        assertTrue(fetch().first is ModelException)
        assertFalse(model.isReady)
        assertFalse(File(folder, "v.onnx.part").exists())
        server.enqueue(answer(voice))
        assertEquals(null, fetch().first)
        assertTrue(model.isReady)
    }

    @Test fun `a voice taken off the net is explained, and deleting frees the space`() {
        server.enqueue(answer(how)); server.enqueue(MockResponse(code = 404))
        assertTrue(fetch().first is ModelException)
        world.run { model.delete() }
        assertFalse(folder.exists())
        server.enqueue(answer(how)); server.enqueue(answer(voice))
        assertEquals(null, fetch().first)
        assertTrue(model.isReady)
    }
}
