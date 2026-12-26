package ro.voxify.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the file next to a Piper voice says about it: how it wants to be asked, and the number of each sound. */
class PiperSettings(val hz: Int, /** Noise, length and noise of the length, in the order the voice takes them. */ val scales: FloatArray, private val ids: Map<Char, Int>) {
    /** Every sound is followed by a gap, which is how these voices were trained. Sounds the voice does not know are left out. */
    fun input(sounds: String): LongArray {
        val gap = ids.getValue('_').toLong()
        val out = ArrayList<Long>(sounds.length * 2 + 2)
        out += ids.getValue('^').toLong()
        out += gap
        for (c in sounds) ids[c]?.let { out += it.toLong(); out += gap }
        out += ids.getValue('$').toLong()
        return out.toLongArray()
    }

    companion object {
        fun read(json: String): PiperSettings {
            val all = Json.parseToJsonElement(json).jsonObject
            val how = all["inference"]?.jsonObject ?: JsonObject(emptyMap())
            fun scale(name: String, usual: Float) = how[name]?.jsonPrimitive?.float ?: usual
            return PiperSettings(
                hz = all.getValue("audio").jsonObject.getValue("sample_rate").jsonPrimitive.int,
                scales = floatArrayOf(scale("noise_scale", 0.667f), scale("length_scale", 1f), scale("noise_w", 0.8f)),
                ids = all.getValue("phoneme_id_map").jsonObject.filterKeys { it.length == 1 }.entries.associate { it.key[0] to it.value.jsonArray[0].jsonPrimitive.int },
            )
        }
    }
}
