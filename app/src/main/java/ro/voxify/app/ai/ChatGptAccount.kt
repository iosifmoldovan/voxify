package ro.voxify.app.ai

import android.net.Uri
import android.util.Base64
import androidx.core.net.toUri
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import ro.voxify.app.data.SettingsStore
import ro.voxify.app.tr

/**
 * "Sign in with ChatGPT": the reader signs in on OpenAI's own page in the browser and lets this app use the plan they pay for.
 * The app never sees a password. See https://developers.openai.com/siwc/token-sharing-open-source
 */
class ChatGptAccount(private val settings: SettingsStore, private val base: String = "https://auth.openai.com/api/accounts") {
    @Serializable
    private data class Saved(val client: String, val access: String, val refresh: String, val until: Long, val email: String = "")

    private val http = OkHttpClient.Builder().callTimeout(40, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private fun random() = Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, FLAGS)

    /** Opens the browser through [browse] and waits until the reader comes back from it. Returns the address of the account. */
    suspend fun signIn(browse: (Uri) -> Boolean): String = withContext(Dispatchers.IO) {
        val verifier = random(); val state = random(); val nonce = random()
        val before = read()
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val back = "http://127.0.0.1:${server.localPort}/auth/callback"
            val page = "$base/authorize".toUri().buildUpon()
                .appendQueryParameter("client_id", before?.client ?: NEW_CLIENT).apply { if (before == null) appendQueryParameter("agent_name_hint", "Voxify") }
                .appendQueryParameter("ext_agent_host_id", host())
                .appendQueryParameter("response_type", "code").appendQueryParameter("redirect_uri", back).appendQueryParameter("scope", SCOPES).appendQueryParameter("resource", RESOURCE)
                .appendQueryParameter("state", state).appendQueryParameter("nonce", nonce).appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), FLAGS)).build()
            if (!withContext(Dispatchers.Main) { browse(page) }) throw AiException(tr("Nu am găsit un browser pe telefon.", "No browser was found on this phone."))
            val answer = listen(server)
            // Something else on the phone could call this address too.
            if (answer.getQueryParameter("state") != state) throw AiException(tr("Conectarea nu a putut fi verificată. Încearcă din nou.", "The sign-in couldn't be verified. Try again."))
            val code = answer.getQueryParameter("code") ?: throw AiException(tr("Conectarea a fost oprită.", "The sign-in was stopped."))
            val client = answer.getQueryParameter("client_id") ?: before?.client ?: throw AiException(tr("Conectarea nu s-a încheiat. Încearcă din nou.", "The sign-in wasn't completed. Try again."))
            if (client == NEW_CLIENT || (before != null && client != before.client)) throw AiException(tr("Conectarea nu a putut fi verificată. Încearcă din nou.", "The sign-in couldn't be verified. Try again."))
            val tokens = post("grant_type" to "authorization_code", "client_id" to client, "code" to code, "code_verifier" to verifier, "redirect_uri" to back, "resource" to RESOURCE)
            val who = tokens.text("id_token")?.split('.')?.getOrNull(1)?.let { json.parseToJsonElement(String(Base64.decode(it, Base64.URL_SAFE))).jsonObject }
            if (who == null || who.text("nonce") != nonce) throw AiException(tr("Conectarea nu a putut fi verificată. Încearcă din nou.", "The sign-in couldn't be verified. Try again."))
            if (tokens.text("scope")?.split(' ')?.contains(USE) == false) throw AiException(tr("Nu ai permis folosirea planului ChatGPT. Conectează din nou și acceptă permisiunea.", "You didn't allow the use of your ChatGPT plan. Connect again and accept the permission."))
            save(client, tokens, who.text("email").orEmpty(), null)
            who.text("email").orEmpty()
        }
    }

    /** The name of this phone for OpenAI: made once, saying nothing about its owner. It is accepted only as a URN. */
    private suspend fun host(): String = settings.secret(HOST)?.takeIf { it.startsWith("urn:uuid:") } ?: "urn:uuid:${UUID.randomUUID()}".also { settings.setSecret(HOST, it) }

    private suspend fun listen(server: ServerSocket): Uri {
        server.soTimeout = 1000
        val end = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < end) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
            val asked = socket.use { s ->
                s.soTimeout = 5000
                val path = try { s.getInputStream().bufferedReader().readLine()?.split(' ')?.getOrNull(1) } catch (_: IOException) { null } ?: return@use null
                val ours = path.startsWith("/auth/callback")
                val body = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><body style='font:18px sans-serif;padding:3em 1.5em;text-align:center'>${if (ours) tr("Gata. Închide pagina și întoarce-te în Voxify.", "Done. Close this page and go back to Voxify.") else "Voxify"}</body>".toByteArray()
                s.getOutputStream().apply { write("HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                path.takeIf { ours }
            }
            if (asked != null) return "http://127.0.0.1$asked".toUri()
        }
        throw AiException(tr("Conectarea a durat prea mult. Încearcă din nou.", "The sign-in took too long. Try again."))
    }

    /** A token that still works; it is renewed when it is about to run out. Null when no account is connected. */
    suspend fun token(): String? = lock.withLock {
        val saved = read() ?: return@withLock null
        if (saved.until > System.currentTimeMillis() + 60_000) return@withLock saved.access
        val fresh = withContext(Dispatchers.IO) { post("grant_type" to "refresh_token", "client_id" to saved.client, "refresh_token" to saved.refresh, "resource" to RESOURCE) }
        save(saved.client, fresh, saved.email, saved.refresh)
        fresh.text("access_token")
    }

    suspend fun signOut() = settings.setSecret(ACCOUNT, null)

    private suspend fun read() = settings.secret(ACCOUNT)?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() }
    private suspend fun save(client: String, tokens: JsonObject, email: String, oldRefresh: String?) {
        val saved = Saved(client, tokens.text("access_token") ?: throw AiException(tr("Conectarea nu s-a încheiat. Încearcă din nou.", "The sign-in wasn't completed. Try again.")), tokens.text("refresh_token") ?: oldRefresh.orEmpty(), System.currentTimeMillis() + (tokens["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600) * 1000, email)
        settings.setSecret(ACCOUNT, json.encodeToString(Saved.serializer(), saved))
    }

    private fun post(vararg form: Pair<String, String>): JsonObject = try {
        http.newCall(Request.Builder().url("$base/oauth/token").post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()).build()).execute().use { r ->
            if (!r.isSuccessful) throw AiException(tr("Conectarea la ChatGPT a expirat sau a fost refuzată. Conectează din nou contul, în Setări.", "The ChatGPT sign-in expired or was refused. Connect the account again in Settings."))
            json.parseToJsonElement(r.body.string()).jsonObject
        }
    } catch (_: IOException) { throw AiException(tr("Nu am ajuns la ChatGPT. Verifică internetul și încearcă din nou.", "Couldn't reach ChatGPT. Check your internet connection and try again.")) }

    companion object {
        const val ACCOUNT = "chatgpt_account"
        private const val HOST = "chatgpt_host"
        private const val NEW_CLIENT = "dynamic_agent_client"
        private const val USE = "chatgpt.tokens.use.direct"
        private const val SCOPES = "openid profile email offline_access resource.invoke $USE"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val FLAGS = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        private const val WAIT_MS = 5 * 60_000L
    }
}
