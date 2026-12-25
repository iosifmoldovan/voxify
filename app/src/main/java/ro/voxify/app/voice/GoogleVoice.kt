package ro.voxify.app.voice

import android.util.Base64
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import ro.voxify.app.tr
import ro.voxify.core.Lang

enum class CloudProblem(private val ro: String, private val en: String) {
    OFFLINE("Fără internet: citesc cu vocea telefonului.", "No internet: using the phone's voice."),
    BAD_KEY("Cheia Google nu este validă. Citesc cu vocea telefonului.", "The Google key is not valid. Using the phone's voice."),
    NOT_ENABLED("Contul Google nu are activat serviciul Text-to-Speech sau facturarea. Citesc cu vocea telefonului.", "Text-to-Speech or billing is not turned on in the Google account. Using the phone's voice."),
    BUSY("Google este ocupat momentan. Citesc cu vocea telefonului.", "Google is busy right now. Using the phone's voice."),
    LIMIT("Ai atins limita lunară setată pentru vocea naturală. Citesc cu vocea telefonului.", "You've reached the monthly limit set for the natural voice. Using the phone's voice."),
    REFUSED("Google nu a acceptat acest pasaj. Citesc cu vocea telefonului.", "Google didn't accept this passage. Using the phone's voice."),
    STORAGE("Telefonul nu mai are loc pentru vocea naturală. Citesc cu vocea telefonului.", "The phone has no more room for the natural voice. Using the phone's voice."),
    OTHER("Vocea Google nu răspunde corect. Citesc cu vocea telefonului.", "The Google voice isn't responding properly. Using the phone's voice.");

    val message get() = tr(ro, en)
}

/** [maybePaid] when Google may have done the work even though its answer never arrived. */
class CloudException(val problem: CloudProblem, cause: Throwable? = null, val maybePaid: Boolean = false) : IOException(problem.message, cause)

data class NaturalVoice(val id: String, val woman: Boolean) {
    val label get() = tr("$id · ${if (woman) "femeie" else "bărbat"}", "$id · ${if (woman) "woman" else "man"}")
}

/** Google offers the same speakers in Romanian and in English. */
val naturalVoices = listOf(
    NaturalVoice("Charon", false),
    NaturalVoice("Iapetus", false),
    NaturalVoice("Orus", false),
    NaturalVoice("Rasalgethi", false),
    NaturalVoice("Kore", true),
    NaturalVoice("Aoede", true),
    NaturalVoice("Leda", true),
    NaturalVoice("Despina", true),
    NaturalVoice("Algieba", false),
    NaturalVoice("Alnilam", false),
    NaturalVoice("Enceladus", false),
    NaturalVoice("Sadaltager", false),
    NaturalVoice("Schedar", false),
    NaturalVoice("Umbriel", false),
    NaturalVoice("Achird", false),
    NaturalVoice("Algenib", false),
    NaturalVoice("Fenrir", false),
    NaturalVoice("Puck", false),
    NaturalVoice("Sadachbia", false),
    NaturalVoice("Zubenelgenubi", false),
    NaturalVoice("Gacrux", true),
    NaturalVoice("Sulafat", true),
    NaturalVoice("Vindemiatrix", true),
    NaturalVoice("Achernar", true),
    NaturalVoice("Autonoe", true),
    NaturalVoice("Callirrhoe", true),
    NaturalVoice("Erinome", true),
    NaturalVoice("Laomedeia", true),
    NaturalVoice("Pulcherrima", true),
    NaturalVoice("Zephyr", true),
)

class GoogleVoice(private val endpoint: String = "https://texttospeech.googleapis.com/v1/text:synthesize") {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).callTimeout(50, TimeUnit.SECONDS).build()

    suspend fun mp3(text: String, lang: Lang, voice: String, key: String): ByteArray {
        // Anything else cannot even be put in a request.
        if (key.any { it !in '!'..'~' }) throw CloudException(CloudProblem.BAD_KEY)
        val json = buildJsonObject {
            putJsonObject("input") { put("text", text) }
            putJsonObject("voice") {
                put("languageCode", lang.tag)
                put("name", "${lang.tag}-Chirp3-HD-$voice")
            }
            putJsonObject("audioConfig") { put("audioEncoding", "MP3") }
        }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        var sent = false
        val body = object : RequestBody() {
            override fun contentType() = json.contentType()
            override fun contentLength() = json.contentLength()
            override fun writeTo(sink: BufferedSink) { sent = true; json.writeTo(sink) }
        }
        val request = Request.Builder().url(endpoint).header("X-Goog-Api-Key", key).post(body).build()
        val (code, answer) = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            throw CloudException(CloudProblem.OFFLINE, e, maybePaid = sent)
        }
        if (code != 200) {
            throw CloudException(
                when {
                    "API_KEY_INVALID" in answer || code == 401 -> CloudProblem.BAD_KEY
                    code == 403 -> CloudProblem.NOT_ENABLED
                    code == 429 || code >= 500 -> CloudProblem.BUSY
                    code == 400 -> CloudProblem.REFUSED
                    else -> CloudProblem.OTHER
                },
            )
        }
        return try {
            Base64.decode(Json.parseToJsonElement(answer).jsonObject.getValue("audioContent").jsonPrimitive.content, Base64.DEFAULT)
        } catch (e: Exception) {
            throw CloudException(CloudProblem.OTHER, e, maybePaid = true)
        }
    }

    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { it.code to it.body.string() }
                    if (waiting.isActive) waiting.resume(result)
                } catch (e: IOException) {
                    if (waiting.isActive) waiting.resumeWithException(e)
                }
            }
        })
    }
}
