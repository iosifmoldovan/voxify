@file:Suppress("unused")

package android.net

import java.io.File
import java.net.URLDecoder

class Uri private constructor(private val text: String) {
    private val rest = text.substringAfter(':')
    private val bare = rest.substringBefore('#').substringBefore('?')
    val scheme get() = text.substringBefore(':')
    val host: String? get() = bare.takeIf { it.startsWith("//") }?.drop(2)?.substringBefore('/')?.substringBefore(':')?.ifEmpty { null }
    val path: String? get() = decode(if (bare.startsWith("//")) bare.drop(2).let { if ('/' in it) "/" + it.substringAfter('/') else "" } else bare)
    val pathSegments: List<String> get() = path.orEmpty().split('/').filter { it.isNotEmpty() }
    /** A file chosen outside of the app has its name after the mark. */
    val lastPathSegment: String? get() = if (scheme == "bookmark") decode(text.substringAfter('#')) else pathSegments.lastOrNull()
    fun getQueryParameter(key: String): String? = text.substringBefore('#').substringAfter('?', "").split('&').firstOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")?.let { URLDecoder.decode(it, "UTF-8") }
    fun buildUpon() = Builder(text)
    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()

    class Builder(private var text: String) {
        fun appendQueryParameter(key: String, value: String) = apply { text += (if ('?' in text) "&" else "?") + encode(key) + "=" + encode(value) }
        fun build() = Uri(text)
    }

    companion object {
        fun parse(text: String) = Uri(text)
        fun fromFile(file: File) = Uri("file://" + file.path.split('/').joinToString("/") { encode(it) })
        fun encode(s: String): String = buildString { for (b in s.encodeToByteArray()) { val c = (b.toInt() and 0xFF).toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~!*'()") append(c) else append('%').append(c.code.toString(16).uppercase().padStart(2, '0')) } }
        private fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
    }
}
