package ro.voxify.app.ai

import android.content.Context
import android.content.Intent
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import ro.voxify.app.data.SettingsStore
import ro.voxify.app.tr
import ro.voxify.core.BookQuestion

/** Whose account answers questions about books. It is always the reader's own. */
enum class AiService(private val ro: String, private val en: String) {
    NONE("Fără AI", "No AI"), CHATGPT("Contul ChatGPT", "ChatGPT account"), OPENAI_KEY("Cheie OpenAI", "OpenAI key"), CLAUDE_KEY("Cheie Claude", "Claude key"), CLAUDE_APP("Aplicația Claude", "Claude app");
    val label get() = tr(ro, en)
    /** Answers here; the others open another app. */
    val answers get() = this == CHATGPT || this == OPENAI_KEY || this == CLAUDE_KEY
    val needsKey get() = this == OPENAI_KEY || this == CLAUDE_KEY
}

class AiModel(val id: String, val label: String)
class AiException(message: String) : Exception(message)

/** Sends questions to the service the reader has chosen, with the reader's own account or key. */
class Assistant(private val settings: SettingsStore, private val account: ChatGptAccount, private val openAi: String = "https://api.openai.com/v1", private val claude: String = "https://api.anthropic.com/v1") {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    /** Calls [onText] with the whole answer so far. */
    suspend fun answer(question: BookQuestion, onText: (String) -> Unit): String {
        val now = settings.now()
        val service = now.ai
        val model = now.aiModel.ifEmpty { models().firstOrNull()?.id ?: throw AiException(tr("Contul nu are niciun model disponibil.", "This account has no models available.")) }
        val request = if (service == AiService.CLAUDE_KEY) claude("messages").post(buildJsonObject {
            put("model", model); put("max_tokens", 4000); put("stream", true); put("system", question.system)
            putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", question.prompt) } }
        }.toString().toRequestBody(JSON)).build()
        else openAi("responses").post(buildJsonObject {
            put("model", model); put("store", false); put("stream", true); put("instructions", question.system)
            putJsonArray("input") { addJsonObject { put("role", "user"); put("content", question.prompt) } }
        }.toString().toRequestBody(JSON)).build()
        val answer = StringBuilder()
        var complete = false
        withContext(Dispatchers.IO) {
            val call = http.newCall(request)
            // Reading waits without listening to coroutines, so stopping the question closes the connection.
            val stop = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) throw AiException(explain(service, r.code, r.body.string()))
                    val lines = r.body.source()
                    while (!complete) {
                        ensureActive()
                        val line = lines.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val event = runCatching { json.parseToJsonElement(line.drop(5).trim()).jsonObject }.getOrNull() ?: continue
                        when (event.text("type")) {
                            "response.output_text.delta" -> event.text("delta")?.let(answer::append)
                            "content_block_delta" -> event["delta"]?.jsonObject?.text("text")?.let(answer::append)
                            "response.completed", "message_stop" -> complete = true
                            "response.incomplete" -> { answer.append("…"); complete = true }
                            "response.failed", "error" -> throw AiException(explain(service, 0, line))
                            else -> continue
                        }
                        val soFar = answer.toString()
                        withContext(Dispatchers.Main) { onText(soFar) }
                    }
                }
            } catch (e: IOException) {
                ensureActive()
                throw AiException(tr("Nu am ajuns la serviciul AI. Verifică internetul și încearcă din nou.", "Couldn't reach the AI service. Check your internet connection and try again."))
            } finally { stop.cancel() }
        }
        if (!complete || answer.isBlank()) throw AiException(tr("Răspunsul s-a întrerupt. Încearcă din nou.", "The answer was cut off. Try again."))
        return answer.toString()
    }

    /** The models of the account, the most suitable first. */
    suspend fun models(): List<AiModel> {
        val service = settings.now().ai
        if (!service.answers) return emptyList()
        val request = (if (service == AiService.CLAUDE_KEY) claude("models?limit=50") else openAi("models")).build()
        val root = try {
            runInterruptible(Dispatchers.IO) { http.newCall(request).execute().use { r -> r.body.string().let { if (r.isSuccessful) json.parseToJsonElement(it).jsonObject else throw AiException(explain(service, r.code, it)) } } }
        } catch (_: IOException) { throw AiException(tr("Nu am ajuns la serviciul AI. Verifică internetul și încearcă din nou.", "Couldn't reach the AI service. Check your internet connection and try again.")) }
        val all = (root["data"] ?: root["models"])?.jsonArray.orEmpty().map { it.jsonObject }
        return when (service) {
            AiService.CLAUDE_KEY -> all.mapNotNull { m -> m.text("id")?.let { AiModel(it, m.text("display_name") ?: it) } }.sortedBy { if ("sonnet" in it.id) 0 else if ("haiku" in it.id) 1 else 2 }
            AiService.CHATGPT -> all.filter { it.text("visibility").let { v -> v == null || v == "list" } }.mapNotNull { m -> (m.text("slug") ?: m.text("id"))?.let { AiModel(it, m.text("display_name") ?: it) } }
            else -> all.filter { m -> m.text("id").orEmpty().let { it.startsWith("gpt-") && notForText.none { n -> n in it } } }.sortedByDescending { it["created"]?.jsonPrimitive?.longOrNull ?: 0 }.map { AiModel(it.text("id")!!, it.text("id")!!) }
        }
    }

    private suspend fun openAi(path: String): Request.Builder {
        val token = if (settings.now().ai == AiService.CHATGPT) account.token() else settings.secret(OPENAI)
        return Request.Builder().url("$openAi/$path").header("Authorization", "Bearer ${token ?: throw AiException(tr("Conectează întâi contul, în Setări.", "Connect your account in Settings first."))}")
    }
    private suspend fun claude(path: String) = Request.Builder().url("$claude/$path").header("x-api-key", settings.secret(CLAUDE) ?: throw AiException(tr("Adaugă întâi cheia Claude, în Setări.", "Add your Claude key in Settings first."))).header("anthropic-version", "2023-06-01")

    private fun explain(service: AiService, code: Int, body: String) = when {
        "subscription_sharing" in body -> tr("Planul ChatGPT a ajuns la limita de folosire pentru alte aplicații. Încearcă mai târziu.", "Your ChatGPT plan has reached its limit for other apps. Try again later.")
        "insufficient_quota" in body || "credit balance" in body -> tr("Contul de pe care se plătește cheia nu mai are credit.", "The account that pays for this key is out of credit.")
        code == 401 || code == 403 -> if (service == AiService.CHATGPT) tr("Conectarea la ChatGPT a expirat. Conectează din nou contul, în Setări.", "Your ChatGPT sign-in has expired. Connect the account again in Settings.") else tr("Cheia nu este acceptată. Verifică-o în Setări.", "The key was not accepted. Check it in Settings.")
        code == 404 -> tr("Modelul ales nu mai este disponibil. Alege altul în Setări.", "The chosen model is no longer available. Pick another one in Settings.")
        code == 429 -> tr("Prea multe cereri într-un timp scurt. Mai așteaptă puțin.", "Too many requests in a short time. Wait a moment.")
        "context" in body && "length" in body -> tr("Textul este prea lung pentru modelul ales.", "The text is too long for the chosen model.")
        else -> tr("Serviciul AI nu a putut răspunde acum. Încearcă din nou.", "The AI service couldn't answer right now. Try again.")
    }

    companion object {
        const val OPENAI = "openai_key"
        const val CLAUDE = "claude_key"
        private const val CLAUDE_PACKAGE = "com.anthropic.claude"
        private val JSON = "application/json".toMediaType()
        private val notForText = listOf("audio", "realtime", "image", "transcribe", "tts", "search", "codex", "instruct")

        /** Opens the Claude app with the question, where the reader's subscription answers it. False when it is not installed. */
        fun openClaude(context: Context, question: BookQuestion): Boolean {
            // Android does not hand over texts that are very long.
            val text = "${question.system}\n\n${if (question.prompt.length > 90_000) question.prompt.take(80_000) + "\n[…]\n" + question.prompt.takeLast(4_000) else question.prompt}"
            return try {
                context.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(CLAUDE_PACKAGE).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: android.content.ActivityNotFoundException) { false }
        }
    }
}

internal fun JsonObject.text(name: String) = this[name]?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.contentOrNull
