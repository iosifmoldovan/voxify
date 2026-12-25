package ro.voxify.app

import android.net.Uri
import android.util.Base64
import java.net.URL
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.voxify.app.ai.AiException
import ro.voxify.app.ai.AiService
import ro.voxify.app.ai.Assistant
import ro.voxify.app.ai.ChatGptAccount
import ro.voxify.core.BookQuestion

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class AssistantTest {
    private val server = MockWebServer()
    private val settings = freshSettings()
    private val question = BookQuestion("Reguli", "Întrebare", emptyList())
    @Before fun start() = server.start()
    @After fun stop() = server.close()
    private fun json(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    // The main looper of the test is this very thread, so the answer is awaited from another.
    private fun <T> wait(block: suspend () -> T): T {
        var result: Result<T>? = null
        val t = thread { result = runCatching { runBlocking { block() } } }
        while (t.isAlive) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        return result!!.getOrThrow()
    }

    @Test fun `signing in keeps the account and renews it`() {
        val account = ChatGptAccount(settings, server.url("/api/accounts").toString())
        wait { account.signOut() }
        var asked: Uri? = null
        val who = wait {
            account.signIn { page ->
                asked = page
                val claims = Base64.encodeToString("""{"nonce":"${page.getQueryParameter("nonce")}","email":"eu@exemplu.ro"}""".toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                json("""{"access_token":"a1","refresh_token":"r1","expires_in":30,"id_token":"h.$claims.s","scope":"openid chatgpt.tokens.use.direct"}""")
                thread { URL("${page.getQueryParameter("redirect_uri")}?code=c1&client_id=oaiapp_1&state=${page.getQueryParameter("state")}").readText() }
                true
            }
        }
        assertEquals("eu@exemplu.ro", who)
        assertEquals("dynamic_agent_client", asked!!.getQueryParameter("client_id"))
        assertTrue(Regex("urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(asked!!.getQueryParameter("ext_agent_host_id")!!))
        assertTrue(asked!!.getQueryParameter("redirect_uri")!!.startsWith("http://127.0.0.1:"))
        val sent = server.takeRequest().body!!.utf8()
        assertTrue("client_id=oaiapp_1" in sent && "code_verifier=" in sent)
        // It runs out in thirty seconds, so it is renewed before it is used, and the new refresh token takes the place of the old.
        json("""{"access_token":"a2","refresh_token":"r2","expires_in":3600}""")
        assertEquals("a2", wait { account.token() })
        assertTrue("refresh_token=r1" in server.takeRequest().body!!.utf8())
        assertEquals("a2", wait { account.token() })
        assertTrue("r2" in wait { settings.secret(ChatGptAccount.ACCOUNT) }!!)
        wait { account.signOut() }
        assertNull(wait { account.token() })
    }

    @Test fun `an answer with the wrong state is refused`() {
        val account = ChatGptAccount(settings, server.url("/api/accounts").toString())
        wait { account.signOut() }
        try {
            wait { account.signIn { page -> thread { URL("${page.getQueryParameter("redirect_uri")}?code=c1&client_id=oaiapp_1&state=altul").readText() }; true } }
            fail("signed in")
        } catch (_: AiException) {}
        assertEquals(0, server.requestCount)
        assertNull(wait { account.token() })
    }

    @Test fun `answers come word by word and errors are explained`() {
        val assistant = Assistant(settings, ChatGptAccount(settings), openAi = server.url("/v1").toString())
        wait { settings.setSecret(Assistant.OPENAI, "k"); settings.update { it.copy(ai = AiService.OPENAI_KEY, aiModel = "") } }
        assertTrue(wait { settings.now() }.hasAi)
        json("""{"data":[{"id":"gpt-4o-audio","created":9},{"id":"gpt-old","created":1},{"id":"gpt-new","created":5},{"id":"whisper","created":7}]}""")
        json("data: {\"type\":\"response.output_text.delta\",\"delta\":\"Bună\"}\n\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\" ziua\"}\n\ndata: {\"type\":\"response.completed\",\"response\":{}}\n\n")
        val seen = ArrayList<String>()
        assertEquals("Bună ziua", wait { assistant.answer(question) { seen += it } })
        assertTrue("Bună" in seen)
        server.takeRequest()
        val sent = server.takeRequest()
        assertEquals("Bearer k", sent.headers["Authorization"])
        assertTrue("\"model\":\"gpt-new\"" in sent.body!!.utf8())
        wait { settings.update { it.copy(aiModel = "gpt-new") } }
        json("""{"error":{"code":"insufficient_quota"}}""", 429)
        assertTrue("credit" in runCatching { wait { assistant.answer(question) {} } }.exceptionOrNull()!!.message!!)
        // An answer that breaks off is not passed for a whole one.
        json("data: {\"type\":\"response.output_text.delta\",\"delta\":\"Bună\"}\n\n")
        assertTrue("întrerupt" in runCatching { wait { assistant.answer(question) {} } }.exceptionOrNull()!!.message!!)
        wait { settings.setSecret(Assistant.OPENAI, null) }
        assertFalse(wait { settings.now() }.hasAi)
    }

    @Test fun `long answers are cut between sentences`() {
        val text = "O propoziție întreagă. ".repeat(120).trim()
        val parts = ro.voxify.app.ui.pieces(text)
        assertTrue(parts.all { it.length <= 1101 && it.endsWith(".") })
        assertEquals(text, parts.joinToString(" "))
    }
}
