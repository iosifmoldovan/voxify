package java.net

object URLDecoder {
    fun decode(s: String, @Suppress("UNUSED_PARAMETER") charset: String): String {
        if ('%' !in s && '+' !in s) return s
        val out = okio.Buffer()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' -> { out.writeByte(s.substring(i + 1, (i + 3).also { if (it > s.length) throw IllegalArgumentException("Cut short") }).toIntOrNull(16) ?: throw IllegalArgumentException("Not a code")); i += 2 }
                c == '+' -> out.writeByte(' '.code)
                else -> if (c.isHighSurrogate() && i + 1 < s.length) { out.writeUtf8(s.substring(i, i + 2)); i++ } else out.writeUtf8(c.toString())
            }
            i++
        }
        return out.readUtf8()
    }
}
object URLEncoder {
    fun encode(s: String, @Suppress("UNUSED_PARAMETER") charset: String): String = buildString { for (b in s.encodeToByteArray()) { val c = (b.toInt() and 0xFF).toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.*") append(c) else if (c == ' ') append('+') else append('%').append(c.code.toString(16).uppercase().padStart(2, '0')) } }
}
