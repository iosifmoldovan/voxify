package ro.voxify.app.voice

import android.content.Context
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechUtterance
import ro.voxify.app.tr
import ro.voxify.core.Lang

/** No voice can read this book; retrying will not help until the reader changes something. */
class NoVoiceException(message: String) : IOException(message)

interface OfflineVoice { suspend fun wav(text: String, lang: Lang): ByteArray }

/** The voices of iPadOS. Better ones can be downloaded in the settings of the system, and the best one there is used. */
class PhoneVoice(@Suppress("UNUSED_PARAMETER") context: Context) : OfflineVoice {
    private val lock = Mutex()
    private val speaker by lazy { AVSpeechSynthesizer() }

    private fun best(lang: Lang) = AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>().filter { it.language.startsWith(lang.tag.take(2)) }
        .maxWithOrNull(compareBy<AVSpeechSynthesisVoice> { it.quality.toLong() }.thenBy { it.language == lang.tag })

    override suspend fun wav(text: String, lang: Lang): ByteArray = lock.withLock {
        withContext(Dispatchers.Main) {
            val voice = best(lang) ?: throw NoVoiceException(
                if (lang == Lang.RO) tr("Vocea în română nu este instalată. O poți descărca din setările iPad-ului: Accesibilitate → Conținut citit → Voci.", "The Romanian voice is not installed. You can download it in the settings of your iPad: Accessibility → Spoken Content → Voices.")
                else tr("Vocea în engleză nu este instalată. O poți descărca din setările iPad-ului: Accesibilitate → Conținut citit → Voci.", "The English voice is not installed. You can download it in the settings of your iPad: Accessibility → Spoken Content → Voices."),
            )
            withTimeoutOrNull(90_000) { speak(text, voice) } ?: run { speaker.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate); throw IOException("Voice engine went silent") }
        }
    }

    private suspend fun speak(text: String, voice: AVSpeechSynthesisVoice): ByteArray = suspendCancellableCoroutine { waiting ->
        val sound = java.io.ByteArrayOutputStream()
        var rate = 22050
        waiting.invokeOnCancellation { speaker.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) }
        speaker.writeUtterance(AVSpeechUtterance(string = text).also { it.voice = voice }) { buffer ->
            val b = buffer as? AVAudioPCMBuffer ?: return@writeUtterance
            val n = b.frameLength.toInt()
            // An empty part says that all has been spoken.
            if (n == 0) { if (waiting.isActive) { if (sound.size() == 0) waiting.resumeWithException(IOException("Nothing was spoken")) else waiting.resume(pack(sound.toByteArray(), rate)) }; return@writeUtterance }
            rate = b.format.sampleRate.toInt()
            val out = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
            val whole = b.int16ChannelData?.get(0); val parts = b.floatChannelData?.get(0)
            for (i in 0 until n) out.putShort(whole?.get(i) ?: ((parts?.get(i) ?: 0f).coerceIn(-1f, 1f) * 32767).toInt().toShort())
            sound.write(out.array())
        }
    }

    private fun pack(data: ByteArray, rate: Int): ByteArray = ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".encodeToByteArray()).putInt(36 + data.size).put("WAVEfmt ".encodeToByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        .put("data".encodeToByteArray()).putInt(data.size).put(data).array()
}
