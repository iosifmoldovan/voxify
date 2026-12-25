@file:Suppress("unused")
@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, kotlin.io.encoding.ExperimentalEncodingApi::class)

package java.util

class UUID private constructor(private val id: kotlin.uuid.Uuid) {
    override fun toString() = id.toString()
    override fun equals(other: Any?) = other is UUID && other.id == id
    override fun hashCode() = id.hashCode()
    companion object { fun randomUUID() = UUID(kotlin.uuid.Uuid.random()) }
}

object Base64 {
    class Encoder internal constructor(private val with: kotlin.io.encoding.Base64) {
        fun withoutPadding() = Encoder(with.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT))
        fun encodeToString(b: ByteArray) = with.encode(b)
    }
    class Decoder internal constructor(private val with: kotlin.io.encoding.Base64) {
        fun decode(s: String): ByteArray = with.decode(s)
    }
    fun getEncoder() = Encoder(kotlin.io.encoding.Base64.Default)
    fun getUrlEncoder() = Encoder(kotlin.io.encoding.Base64.UrlSafe)
    fun getDecoder() = Decoder(kotlin.io.encoding.Base64.Default.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL))
    fun getUrlDecoder() = Decoder(kotlin.io.encoding.Base64.UrlSafe.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL))
}

class Locale private constructor(val tag: String) {
    val language: String get() = tag.substringBefore('-')
    fun toLanguageTag() = tag
    override fun equals(other: Any?) = other is Locale && other.tag == tag
    override fun hashCode() = tag.hashCode()
    companion object {
        /** Set by the app from the settings of the device. */
        var device = Locale("ro-RO")
        val ROOT = Locale("und"); val US = Locale("en-US"); val ENGLISH = Locale("en")
        fun forLanguageTag(tag: String) = Locale(tag)
        fun getDefault() = device
    }
}
