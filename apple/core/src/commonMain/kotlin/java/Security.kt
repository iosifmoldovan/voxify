package java.security

import okio.Buffer
import okio.HashingSink
import okio.blackholeSink

class MessageDigest private constructor(private val name: String) {
    private val data = Buffer()
    private var sink = fresh()
    private fun fresh() = if (name == "SHA-1") HashingSink.sha1(blackholeSink()) else HashingSink.sha256(blackholeSink())
    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) { data.write(b, off, len); sink.write(data, len.toLong()) }
    fun digest(): ByteArray = sink.hash.toByteArray().also { sink = fresh() }
    fun digest(b: ByteArray): ByteArray { update(b); return digest() }
    companion object { fun getInstance(name: String) = MessageDigest(name) }
}
