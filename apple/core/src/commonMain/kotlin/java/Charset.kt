@file:Suppress("unused")

package java.nio.charset

import java.nio.ByteBuffer

class CharacterCodingException : java.io.IOException("Not in this alphabet")
class UnsupportedCharsetException(name: String) : IllegalArgumentException(name)
class CodingErrorAction private constructor() { companion object { val REPORT = CodingErrorAction(); val REPLACE = CodingErrorAction() } }

class Charset private constructor(val name: String, private val kind: Int, private val upper: String = "") {
    fun name() = name

    fun decode(b: ByteArray): String = when (kind) {
        0 -> b.decodeToString()
        1 -> wide(b, 0, little = false)
        2 -> wide(b, 0, little = true)
        3 -> if (b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) wide(b, 2, true) else if (b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) wide(b, 2, false) else wide(b, 0, false)
        else -> CharArray(b.size) { i -> (b[i].toInt() and 0xFF).let { if (it < 0x80 || upper.isEmpty()) it.toChar() else upper[it - 0x80] } }.concatToString()
    }
    fun encode(s: String): ByteArray = when (kind) {
        0 -> s.encodeToByteArray()
        1, 3 -> ByteArray(s.length * 2) { (if (it % 2 == 0) s[it / 2].code shr 8 else s[it / 2].code).toByte() }
        2 -> ByteArray(s.length * 2) { (if (it % 2 == 1) s[it / 2].code shr 8 else s[it / 2].code).toByte() }
        else -> ByteArray(s.length) { i -> s[i].let { c -> if (c.code < 0x80 || upper.isEmpty() && c.code < 0x100) c.code else upper.indexOf(c).let { if (it < 0) 63 else it + 0x80 } }.toByte() }
    }
    private fun wide(b: ByteArray, from: Int, little: Boolean) = CharArray((b.size - from) / 2) { i ->
        val x = b[from + i * 2].toInt() and 0xFF; val y = b[from + i * 2 + 1].toInt() and 0xFF
        (if (little) y shl 8 or x else x shl 8 or y).toChar()
    }.concatToString()

    fun newDecoder() = Decoder(this)
    class Decoder(private val set: Charset) {
        private var strict = false
        fun onMalformedInput(a: CodingErrorAction) = apply { strict = a === CodingErrorAction.REPORT }
        fun decode(b: ByteBuffer): String = b.array().let { if (strict && set.kind == 0) try { it.decodeToString(throwOnInvalidSequence = true) } catch (_: kotlin.text.CharacterCodingException) { throw CharacterCodingException() } else set.decode(it) }
    }

    companion object {
        private const val EUROPE = "€\u0081‚\u0083„…†‡\u0088‰Š‹ŚŤŽŹ\u0090‘’“”•–—\u0098™š›śťžź\u00A0ˇ˘Ł¤Ą¦§¨©Ş«¬\u00AD®Ż°±˛ł´µ¶·¸ąş»Ľ˝ľżŔÁÂĂÄĹĆÇČÉĘËĚÍÎĎĐŃŇÓÔŐÖ×ŘŮÚŰÜÝŢßŕáâăäĺćçčéęëěíîďđńňóôőö÷řůúűüýţ˙"
        private const val WEST = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"
        private const val LATIN2 = "\u00A0Ą˘Ł¤ĽŚ§¨ŠŞŤŹ\u00ADŽŻ°ą˛ł´ľśˇ¸šşťź˝žżŔÁÂĂÄĹĆÇČÉĘËĚÍÎĎĐŃŇÓÔŐÖ×ŘŮÚŰÜÝŢßŕáâăäĺćçčéęëěíîďđńňóôőö÷řůúűüýţ˙"
        private const val LATIN10 = "\u00A0ĄąŁ€„Š§š©Ș«Ź\u00ADźŻ°±ČłŽ”¶·žčș»ŒœŸżÀÁÂĂÄĆÆÇÈÉÊËÌÍÎÏĐŃÒÓÔŐÖŚŰÙÚÛÜĘȚßàáâăäćæçèéêëìíîïđńòóôőöśűùúûüęțÿ"
        private val low = CharArray(32) { (0x80 + it).toChar() }.concatToString()
        private val high = CharArray(96) { (0xA0 + it).toChar() }.concatToString()
        private val all by lazy {
            mapOf(
                "utf-8" to Charset("UTF-8", 0), "utf-16be" to Charset("UTF-16BE", 1), "utf-16le" to Charset("UTF-16LE", 2), "utf-16" to Charset("UTF-16", 3),
                "iso-8859-1" to Charset("ISO-8859-1", 4), "us-ascii" to Charset("US-ASCII", 4), "windows-1250" to Charset("windows-1250", 4, EUROPE),
                "windows-1252" to Charset("windows-1252", 4, WEST + high), "iso-8859-2" to Charset("ISO-8859-2", 4, low + LATIN2), "iso-8859-16" to Charset("ISO-8859-16", 4, low + LATIN10),
            )
        }
        private val others = mapOf("utf8" to "utf-8", "latin1" to "iso-8859-1", "ascii" to "us-ascii", "cp1250" to "windows-1250", "cp1252" to "windows-1252", "latin2" to "iso-8859-2", "iso8859-1" to "iso-8859-1", "utf-16 " to "utf-16")
        fun forName(name: String): Charset = name.trim().lowercase().let { all[it] ?: all[others[it]] } ?: throw UnsupportedCharsetException(name)
    }
}
