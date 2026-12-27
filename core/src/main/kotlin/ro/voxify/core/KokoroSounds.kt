package ro.voxify.core

import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What Kokoro is asked with: the number of each sound, from the file that comes with the voice. */
class KokoroSounds(private val ids: Map<Char, Int>) {
    fun input(sounds: String): LongArray {
        val known = sounds.mapNotNull { ids[it]?.toLong() }.take(MOST)
        // It wants an empty sound at both ends.
        return LongArray(known.size + 2).also { all -> known.forEachIndexed { i, id -> all[i + 1] = id } }
    }

    /** A sentence that is too long for the voice in pieces, cut at a pause or else between words. */
    fun fitting(sounds: String): List<String> {
        if (sounds.length <= COMFORTABLE) return listOf(sounds)
        val half = sounds.length / 2
        val cut = sounds.indices.filter { sounds[it] == ' ' && it > 20 && it < sounds.length - 20 }.minByOrNull { abs(it - half) - if (sounds[it - 1] in ",;:—") half / 2 else 0 } ?: return listOf(sounds)
        val first = sounds.substring(0, cut)
        return fitting(if (first.last() in ",;:—") first else "$first,") + fitting(sounds.substring(cut + 1))
    }

    companion object {
        /** More sounds than this it cannot take. */
        const val MOST = 509
        /** With many more it begins to hurry. */
        private const val COMFORTABLE = 380

        fun read(tokenizer: String) = KokoroSounds(
            Json.parseToJsonElement(tokenizer).jsonObject.getValue("model").jsonObject.getValue("vocab").jsonObject.entries.filter { it.key.length == 1 }.associate { it.key[0] to it.value.jsonPrimitive.int },
        )

        /** Without most of the silence at the ends, but never so close that the first or the last sound is cut. */
        fun trimmed(sound: FloatArray, hz: Int, before: Int = 60, after: Int = 220): FloatArray {
            val from = sound.indexOfFirst { abs(it) > QUIET }
            if (from < 0) return FloatArray(0)
            val to = sound.indexOfLast { abs(it) > QUIET }
            return sound.copyOfRange((from - hz * before / 1000).coerceAtLeast(0), (to + 1 + hz * after / 1000).coerceAtMost(sound.size))
        }
        private const val QUIET = 0.006f
    }
}
