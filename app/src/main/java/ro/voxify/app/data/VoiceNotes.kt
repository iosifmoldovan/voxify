package ro.voxify.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ro.voxify.app.tr

/** Notes that are spoken: the recording is kept, and its words are written down by the speech service of the phone. */
class VoiceNotes(private val context: Context) {
    private val folder get() = File(context.filesDir, "voice-notes").apply { mkdirs() }
    fun file(name: String) = File(folder, name.substringAfterLast('/').ifBlank { "none" })

    /** Removes the recordings of notes that are gone, such as those of a deleted book. */
    fun keepOnly(names: Set<String>) { folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() } }

    private val _level = MutableStateFlow(0f)
    /** How loud it is right now, from 0 to 1. */
    val level: StateFlow<Float> = _level

    /** Records until it is cancelled or [MOST_SECONDS] have passed. Returns null when the microphone cannot be used. */
    @SuppressLint("MissingPermission")
    suspend fun record(stop: () -> Boolean): String? = withContext(Dispatchers.IO) {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) return@withContext null
        val microphone = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE)) }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return@withContext null
        val name = "${UUID.randomUUID()}.wav"
        val file = file(name)
        var length = 0
        var whole = false
        try {
            RandomAccessFile(file, "rw").use { out ->
                out.write(ByteArray(HEADER))
                microphone.startRecording()
                val buffer = ByteArray(RATE / 5)
                while (isActive && !stop() && length < MOST_SECONDS * RATE * 2) {
                    val n = microphone.read(buffer, 0, buffer.size)
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                    length += n
                    _level.value = loudness(buffer, n)
                }
                out.seek(0)
                out.write(header(length))
            }
            whole = isActive && length > RATE / 2
        } finally {
            _level.value = 0f
            runCatching { microphone.stop() }
            microphone.release()
            if (!whole) file.delete()
        }
        name.takeIf { whole }
    }

    private fun loudness(bytes: ByteArray, n: Int): Float {
        val samples = ByteBuffer.wrap(bytes, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var most = 0
        while (samples.hasRemaining()) most = maxOf(most, kotlin.math.abs(samples.get().toInt()))
        return (most / 12_000f).coerceIn(0f, 1f)
    }

    private val one = Mutex()
    /** The words of a recording, or null when the phone cannot tell them. Needs Android 13, which first took recordings instead of the microphone. */
    suspend fun words(name: String): String? {
        val file = file(name)
        if (Build.VERSION.SDK_INT < 33 || !file.exists()) return null
        return one.withLock {
            withContext(Dispatchers.Main) {
                (if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) listen(file, here = true) else null) ?: (if (SpeechRecognizer.isRecognitionAvailable(context)) listen(file, here = false) else null)
            }
        }
    }

    private suspend fun listen(file: File, here: Boolean): String? = withTimeoutOrNull(90_000) {
        val audio = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val recognizer = if (here) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        try {
            android.system.Os.lseek(audio.fileDescriptor, HEADER.toLong(), android.system.OsConstants.SEEK_SET)
            suspendCancellableCoroutine { go ->
                val parts = ArrayList<String>()
                fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
                fun end() { if (go.isActive) go.resume(parts.joinToString(" ").trim().ifEmpty { null }) }
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(results: Bundle?) { best(results)?.let { parts += it }; end() }
                    override fun onSegmentResults(results: Bundle) { best(results)?.let { parts += it } }
                    override fun onEndOfSegmentedSession() = end()
                    override fun onError(error: Int) = end()
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                recognizer.startListening(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, tr("ro-RO", "en-US"))
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE).putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                        .putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY),
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { null } finally {
            recognizer.destroy()
            runCatching { audio.close() }
        }
    }

    companion object {
        private const val RATE = 16_000
        const val HEADER = 44
        const val MOST_SECONDS = 300

        fun header(length: Int): ByteArray = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + length); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16); put("data".toByteArray()); putInt(length)
        }.array()
    }
}
