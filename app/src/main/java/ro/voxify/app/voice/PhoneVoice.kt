package ro.voxify.app.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ro.voxify.app.tr
import ro.voxify.core.Lang

/** No voice can read this book; retrying will not help until the reader changes something. */
class NoVoiceException(message: String) : IOException(message)

interface OfflineVoice {
    suspend fun wav(text: String, lang: Lang): ByteArray
}

class PhoneVoice(private val context: Context) : OfflineVoice {
    private val lock = Mutex()
    private var engine: TextToSpeech? = null
    private var ready: Lang? = null

    override suspend fun wav(text: String, lang: Lang): ByteArray = lock.withLock {
        if (text.length > TextToSpeech.getMaxSpeechInputLength()) throw NoVoiceException(tr("Acest pasaj este prea lung pentru vocea telefonului. Sari peste el și apasă play.", "This passage is too long for the phone's voice. Skip it and press play."))
        // Starting takes a while, so a skip meanwhile leaves the engine ready for the next passage.
        val tts = engine ?: withContext(NonCancellable) { start().also { engine = it } }
        if (ready != lang) {
            choose(tts, lang)
            ready = lang
        }
        val file = File.createTempFile("voice", ".wav", context.cacheDir)
        try {
            // An engine that dies in the middle of a passage never says so.
            withTimeoutOrNull(SPEAK_TIMEOUT_MS) { speak(tts, text, file) } ?: throw IOException("Voice engine went silent")
            withContext(Dispatchers.IO) { file.readBytes() }
        } catch (e: IOException) {
            // A crashed engine never recovers on the same connection.
            tts.shutdown()
            engine = null
            ready = null
            throw e
        } finally {
            file.delete()
        }
    }

    private suspend fun start(): TextToSpeech {
        val started = CompletableDeferred<Int>()
        val tts = withContext(Dispatchers.Main) { TextToSpeech(context) { started.complete(it) } }
        val status = withTimeoutOrNull(START_TIMEOUT_MS) { started.await() }
        if (status != TextToSpeech.SUCCESS) {
            tts.shutdown()
            throw NoVoiceException(tr("Telefonul nu are un motor de voce pornit. Instalează „Speech Services by Google” din Play Store.", "The phone has no speech engine turned on. Install “Speech Services by Google” from the Play Store."))
        }
        return tts
    }

    private fun choose(tts: TextToSpeech, lang: Lang) {
        val locale = java.util.Locale.forLanguageTag(lang.tag)
        if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            throw NoVoiceException(
                if (lang == Lang.RO) tr("Vocea în română nu este instalată pe telefon. O poți descărca din Setări → Vocea telefonului.", "The Romanian voice is not installed on this phone. You can download it from Settings → Phone voice.")
                else tr("Vocea în engleză nu este instalată pe telefon. O poți descărca din Setări → Vocea telefonului.", "The English voice is not installed on this phone. You can download it from Settings → Phone voice."),
            )
        }
        runCatching { tts.voices }.getOrNull().orEmpty()
            .filter { it.locale.language == locale.language && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .maxWithOrNull(compareBy<Voice> { it.quality }.thenBy { it.locale.country == locale.country })
            ?.let { tts.voice = it }
    }

    private suspend fun speak(tts: TextToSpeech, text: String, file: File) = suspendCancellableCoroutine { waiting ->
        val id = UUID.randomUUID().toString()
        fun fail(reason: String) { if (waiting.isActive) waiting.resumeWithException(IOException(reason)) }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { if (utteranceId == id && waiting.isActive) waiting.resume(Unit) }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { if (utteranceId == id) fail("Voice engine error") }
            override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id) fail("Voice engine error $errorCode") }
        })
        waiting.invokeOnCancellation { tts.stop() }
        if (tts.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) fail("Voice engine refused the text")
    }

    private companion object {
        const val START_TIMEOUT_MS = 60_000L
        const val SPEAK_TIMEOUT_MS = 60_000L
    }
}
