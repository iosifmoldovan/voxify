@file:Suppress("unused")

package kotlin.text

import java.nio.charset.Charset

object Charsets {
    val UTF_8: Charset = Charset.forName("UTF-8")
    val UTF_16: Charset = Charset.forName("UTF-16")
    val UTF_16BE: Charset = Charset.forName("UTF-16BE")
    val UTF_16LE: Charset = Charset.forName("UTF-16LE")
    val US_ASCII: Charset = Charset.forName("US-ASCII")
    val ISO_8859_1: Charset = Charset.forName("ISO-8859-1")
}

fun charset(name: String): Charset = Charset.forName(name)
fun String(bytes: ByteArray, charset: Charset = Charsets.UTF_8): String = charset.decode(bytes)
fun String(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String = charset.decode(bytes.copyOfRange(offset, offset + length))
fun String(chars: CharArray): String = chars.concatToString()
fun ByteArray.toString(charset: Charset): String = charset.decode(this)
fun String.toByteArray(charset: Charset = Charsets.UTF_8): ByteArray = if (charset === Charsets.UTF_8) encodeToByteArray() else charset.encode(this)

fun String.format(vararg args: Any?): String = formatted(this, args)
fun String.format(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale?, vararg args: Any?): String = formatted(this, args)

private val rule = Regex("%([-0, +]*)(\\d*)(?:\\.(\\d+))?([dsfxX%])")

/** The forms used in Voxify: whole numbers with zeros or commas, decimals, hexadecimals and texts. */
private fun formatted(pattern: String, args: Array<out Any?>): String {
    var next = 0
    return rule.replace(pattern) { m ->
        val (flags, width, precision, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val value = args[next++]
        var text = when (kind) {
            "d" -> value.toString().let { n -> if (',' in flags) grouped(n) else n }
            "x", "X" -> (when (value) { is Byte -> (value.toInt() and 0xFF).toString(16); is Int -> value.toUInt().toString(16); is Long -> value.toULong().toString(16); else -> value.toString() }).let { if (kind == "X") it.uppercase() else it }
            "f" -> decimal((value as Number).toDouble(), precision.toIntOrNull() ?: 6)
            else -> value.toString()
        }
        val wide = width.toIntOrNull() ?: 0
        if (text.length < wide) text = if ('-' in flags) text.padEnd(wide) else if ('0' in flags) (if (text.startsWith('-')) "-" + text.drop(1).padStart(wide - 1, '0') else text.padStart(wide, '0')) else text.padStart(wide)
        text
    }
}
private fun grouped(n: String): String { val sign = if (n.startsWith('-')) "-" else ""; return sign + n.removePrefix("-").reversed().chunked(3).joinToString(",").reversed() }
private fun decimal(v: Double, places: Int): String {
    var scale = 1L
    repeat(places) { scale *= 10 }
    val all = kotlin.math.round(kotlin.math.abs(v) * scale).toLong()
    val sign = if (v < 0 && all != 0L) "-" else ""
    return sign + (all / scale) + if (places == 0) "" else "." + (all % scale).toString().padStart(places, '0')
}
