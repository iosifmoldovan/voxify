package ro.voxify.app.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.os.SystemClock
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.voxify.core.AudioBytes

/** What was made of several sentences, and when each of them, with the silence after it, is over. */
class Spoken(val wav: ByteArray, val endsMs: List<Long>)

/** A voice that says sentence after sentence, so that the time of each is known exactly. */
interface SentenceVoice {
    /** False while its files are not on the phone. */
    val isReady: Boolean
    /** True when the phone needs longer to make the sound than to play it, so that silences are to be expected. */
    val isSlow: Boolean get() = false
    /** Each part is the text of a sentence and the milliseconds of silence after it. */
    suspend fun speak(parts: List<Pair<String, Int>>, who: String = ""): Spoken
}

/**
 * A neural voice that runs on the phone. The model is loaded for the first sentence and stays in memory while a book is being read;
 * it says one passage at a time, because two would only slow each other down.
 */
abstract class NeuralVoice(protected val files: VoiceFiles, private val scope: CoroutineScope) : SentenceVoice {
    /** The loaded model and what has to be known to ask it. */
    protected abstract class Engine(val session: OrtSession, val hz: Int, /** How much louder than the model makes it, so that all voices are about the same. */ val gain: Float) {
        /** The sentences of [text] as sounds, for the speaker [who]. */
        abstract fun sentences(text: String, who: String): List<String>
        /** What the model is given for one sentence. Closed by whoever asked. */
        abstract fun ask(env: OrtEnvironment, sounds: String, who: String): Map<String, OnnxTensor>
        /** What is made of the sound, such as cutting the silence around it. */
        open fun finish(sound: FloatArray): FloatArray = sound
    }

    protected abstract fun engine(open: (File) -> OrtSession): Engine

    private val turn = Mutex()
    private var engine: Engine? = null
    private var rest: Job? = null

    override val isReady get() = files.isReady

    /** Time spent for each second of sound, evened out over the last passages. */
    @Volatile private var effort = 0f
    private var passages = 0
    override val isSlow get() = passages >= 4 && effort > 0.95f

    override suspend fun speak(parts: List<Pair<String, Int>>, who: String): Spoken = turn.withLock {
        rest?.cancel()
        try {
            withContext(Dispatchers.Default) {
                val voice = engine ?: engine(::open).also { engine = it }
                val from = SystemClock.elapsedRealtime()
                val said = ArrayList<FloatArray>()
                val ends = ArrayList<Long>()
                var samples = 0L
                fun add(piece: FloatArray) { said += piece; samples += piece.size }
                fun silence(ms: Int) = add(FloatArray(voice.hz * ms / 1000))
                for ((text, pause) in parts) {
                    voice.sentences(text, who).forEachIndexed { i, sounds ->
                        if (i > 0) silence(BREATH_MS)
                        add(voice.finish(say(voice, sounds, who)))
                    }
                    silence(pause)
                    ends += samples * 1000 / voice.hz
                }
                // A passage of signs alone still has to last a moment for the player.
                if (samples == 0L) silence(50)
                else {
                    val now = (SystemClock.elapsedRealtime() - from).toFloat() * voice.hz / (samples * 1000)
                    effort = if (passages++ == 0) now else effort * 0.7f + now * 0.3f
                }
                Spoken(AudioBytes.wav(even(said, samples.toInt(), voice.gain), voice.hz), ends)
            }
        } catch (e: OrtException) {
            // It may have run out of memory; the next passage begins with a fresh one.
            close()
            throw IOException("The offline voice failed", e)
        } finally {
            rest = scope.launch { delay(IDLE_MS); release() }
        }
    }

    private fun open(model: File): OrtSession =
        OrtSession.SessionOptions().use { o ->
            // The fast cores of a phone; more threads would wait for the slow ones and warm the phone.
            o.setIntraOpNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
            o.setInterOpNumThreads(1)
            // Sentences differ in length, so memory kept for the longest one would never be given back.
            o.setMemoryPatternOptimization(false)
            o.addConfigEntry("session.intra_op.allow_spinning", "0")
            // Small shares of the work, because the cores of a phone are not equally fast.
            o.addConfigEntry("session.dynamic_block_base", "4")
            OrtEnvironment.getEnvironment().createSession(model.path, o)
        }

    /** Stops in the middle of a sentence when nobody waits for it any more, as after a jump to another chapter. */
    private suspend fun say(voice: Engine, sounds: String, who: String): FloatArray = coroutineScope {
        ensureActive()
        OrtSession.RunOptions().use { options ->
            options.addRunConfigEntry("memory.enable_memory_arena_shrinkage", "cpu:0")
            // Kept as a result, or a sentence stopped on purpose would look like a voice that failed.
            val work = async { runCatching { run(voice, sounds, who, options) } }
            try {
                work.await().getOrThrow()
            } finally {
                // The model may only be let go of when it has really stopped: closing what it still uses ends the whole app.
                withContext(NonCancellable) {
                    if (work.isActive || work.isCancelled) options.setTerminate(true)
                    work.join()
                }
            }
        }
    }

    private fun run(voice: Engine, sounds: String, who: String, options: OrtSession.RunOptions): FloatArray {
        val asked = voice.ask(OrtEnvironment.getEnvironment(), sounds, who)
        try {
            voice.session.run(asked, options).use { result ->
                val sound = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(sound.remaining()).also(sound::get)
            }
        } finally {
            asked.values.forEach { it.close() }
        }
    }

    /** The same loudness for every passage; only one that would crackle is made softer. */
    private fun even(said: List<FloatArray>, size: Int, louder: Float): ShortArray {
        val out = ShortArray(size)
        val loudest = said.maxOf { piece -> piece.maxOfOrNull { abs(it) } ?: 0f }
        val gain = minOf(louder, 0.98f / loudest.coerceAtLeast(0.01f)) * Short.MAX_VALUE
        var at = 0
        for (piece in said) for (x in piece) out[at++] = (x * gain).toInt().toShort()
        return out
    }

    private fun close() {
        engine?.session?.close()
        engine = null
    }

    /** Gives the memory back; the next sentence loads the voice again. */
    suspend fun release() = turn.withLock { withContext(Dispatchers.IO) { close() } }

    private companion object {
        const val BREATH_MS = 200
        /** Longer than the player can go on from what is already made. */
        const val IDLE_MS = 5 * 60_000L
    }
}
