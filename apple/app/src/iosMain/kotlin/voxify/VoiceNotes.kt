package ro.voxify.app.data

import android.content.Context
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVLinearPCMBitDepthKey
import platform.AVFAudio.AVLinearPCMIsFloatKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.Foundation.NSLocale
import platform.Foundation.NSURL
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.Speech.SFSpeechURLRecognitionRequest
import ro.voxify.app.apple.Sound
import ro.voxify.app.tr

/** Notes that are spoken: the recording is kept, and its words are written down by the speech service of the system. */
class VoiceNotes(private val context: Context) {
    private val folder get() = File(context.filesDir, "voice-notes").apply { mkdirs() }
    fun file(name: String) = File(folder, name.substringAfterLast('/').ifBlank { "none" })
    /** Removes the recordings of notes that are gone, such as those of a deleted book. */
    fun keepOnly(names: Set<String>) { folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() } }

    private val _level = MutableStateFlow(0f)
    /** How loud it is right now, from 0 to 1. */
    val level: StateFlow<Float> = _level

    /** Records until it is stopped or [MOST_SECONDS] have passed. Returns null when the microphone cannot be used. */
    suspend fun record(stop: () -> Boolean): String? = withContext(Dispatchers.Main) {
        Sound.record()
        val name = "${UUID.randomUUID()}.wav"
        val file = file(name)
        val form = mapOf<Any?, Any>(AVFormatIDKey to kAudioFormatLinearPCM.toInt(), AVSampleRateKey to 16_000.0, AVNumberOfChannelsKey to 1, AVLinearPCMBitDepthKey to 16, AVLinearPCMIsFloatKey to false)
        val recorder = AVAudioRecorder(NSURL.fileURLWithPath(file.path), form, null)
        recorder.meteringEnabled = true
        var whole = false
        try {
            if (!recorder.record()) return@withContext null
            while (isActive && !stop() && recorder.currentTime < MOST_SECONDS) {
                recorder.updateMeters()
                // From decibels under the loudest to a share of it.
                _level.value = 10f.pow(recorder.averagePowerForChannel(0u) / 20f).times(3f).coerceIn(0f, 1f)
                delay(100)
            }
            whole = isActive && recorder.currentTime > 0.5
        } finally {
            recorder.stop()
            _level.value = 0f
            Sound.begin()
            if (!whole) file.delete()
        }
        name.takeIf { whole }
    }

    /** The words of a recording, or null when they cannot be told. */
    suspend fun words(name: String): String? {
        val file = file(name)
        if (!file.exists()) return null
        val allowed = suspendCancellableCoroutine { go -> SFSpeechRecognizer.requestAuthorization { if (go.isActive) go.resume(it == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) } }
        if (!allowed) return null
        return withContext(Dispatchers.Main) {
            val reader = SFSpeechRecognizer(locale = NSLocale(localeIdentifier = tr("ro-RO", "en-US")))
            if (!reader.isAvailable()) return@withContext null
            val request = SFSpeechURLRecognitionRequest(uRL = NSURL.fileURLWithPath(file.path)).apply { shouldReportPartialResults = false; requiresOnDeviceRecognition = reader.supportsOnDeviceRecognition; addsPunctuation = true }
            withTimeoutOrNull(120_000) {
                suspendCancellableCoroutine { go ->
                    val task = reader.recognitionTaskWithRequest(request) { result, error ->
                        if (!go.isActive) return@recognitionTaskWithRequest
                        if (error != null) go.resume(null) else if (result?.isFinal() == true) go.resume(result.bestTranscription.formattedString.trim().ifEmpty { null })
                    }
                    go.invokeOnCancellation { task.cancel() }
                }
            }
        }
    }

    companion object { const val MOST_SECONDS = 300 }
}
