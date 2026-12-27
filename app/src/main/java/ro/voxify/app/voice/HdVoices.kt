package ro.voxify.app.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlinx.coroutines.CoroutineScope
import ro.voxify.app.tr
import ro.voxify.core.EnglishSounds
import ro.voxify.core.KokoroSounds
import ro.voxify.core.PiperSettings
import ro.voxify.core.RomanianSounds

private fun OrtEnvironment.numbers(ids: LongArray, vararg shape: Long) = OnnxTensor.createTensor(this, LongBuffer.wrap(ids), shape)
private fun OrtEnvironment.floats(values: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(this, FloatBuffer.wrap(values), shape)

/** Liana High, for Romanian. */
class LianaVoice(files: VoiceFiles, scope: CoroutineScope) : NeuralVoice(files, scope) {
    override fun engine(open: (File) -> OrtSession): Engine {
        val how = PiperSettings.read(files[".json"].readText())
        return object : Engine(open(files[".onnx"]), how.hz, gain = 1.5f) {
            override fun sentences(text: String, who: String) = RomanianSounds.instance.sentences(text)
            override fun ask(env: OrtEnvironment, sounds: String, who: String): Map<String, OnnxTensor> {
                val ids = how.input(sounds)
                return mapOf("input" to env.numbers(ids, 1, ids.size.toLong()), "input_lengths" to env.numbers(longArrayOf(ids.size.toLong()), 1), "scales" to env.floats(how.scales, 3))
            }
        }
    }
}

/** The speakers of Kokoro that were judged best, for books. */
enum class Speaker(val id: String, val label: String, private val ro: String, private val en: String) {
    HEART("af_heart", "Heart", "femeie, americană", "woman, American"),
    MICHAEL("am_michael", "Michael", "bărbat, american", "man, American"),
    EMMA("bf_emma", "Emma", "femeie, britanică", "woman, British"),
    GEORGE("bm_george", "George", "bărbat, britanic", "man, British");
    val about get() = tr(ro, en)
    val british get() = id.startsWith("b")

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: HEART }
}

/** Kokoro, for English. */
class KokoroVoice(files: VoiceFiles, scope: CoroutineScope) : NeuralVoice(files, scope) {
    override fun engine(open: (File) -> OrtSession): Engine {
        val sounds = KokoroSounds.read(files["tokenizer.json"].readText())
        val styles = HashMap<Speaker, FloatArray>()
        // The way of speaking is chosen by the length of the sentence, one row for each.
        fun style(who: Speaker) = styles.getOrPut(who) { ByteBuffer.wrap(files["${who.id}.bin"].readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { b -> FloatArray(b.remaining()).also(b::get) } }
        return object : Engine(open(files[".onnx"]), 24_000, gain = 1.5f) {
            override fun sentences(text: String, who: String) = (if (Speaker.of(who).british) EnglishSounds.english else EnglishSounds.american).sentences(text).flatMap(sounds::fitting)
            override fun ask(env: OrtEnvironment, sounds: String, who: String): Map<String, OnnxTensor> {
                val ids = input(sounds)
                val row = (ids.size - 2).coerceIn(0, KokoroSounds.MOST) * STYLE
                return mapOf("input_ids" to env.numbers(ids, 1, ids.size.toLong()), "style" to env.floats(style(Speaker.of(who)).copyOfRange(row, row + STYLE), 1, STYLE.toLong()), "speed" to env.floats(floatArrayOf(1f), 1))
            }
            private fun input(text: String) = sounds.input(text)
            // It leaves half a second after each sentence, more than a narrator would.
            override fun finish(sound: FloatArray) = KokoroSounds.trimmed(sound, 24_000)
        }
    }

    private companion object { const val STYLE = 256 }
}
