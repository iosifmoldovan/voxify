@file:Suppress("unused")

package kotlin.io

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.SinkStream
import java.io.SourceStream
import java.nio.charset.Charset
import okio.FileSystem
import okio.SYSTEM
import okio.buffer
import okio.use

// The helpers for files that Kotlin has only on Java.
fun File.readBytes(): ByteArray = FileSystem.SYSTEM.read(at) { readByteArray() }
fun File.readText(charset: Charset = kotlin.text.Charsets.UTF_8): String = if (charset === kotlin.text.Charsets.UTF_8) FileSystem.SYSTEM.read(at) { readUtf8() } else charset.decode(readBytes())
fun File.writeBytes(data: ByteArray) { FileSystem.SYSTEM.write(at) { write(data) } }
fun File.writeText(text: String) { FileSystem.SYSTEM.write(at) { writeUtf8(text) } }
fun File.inputStream(): InputStream = SourceStream(FileSystem.SYSTEM.source(at).buffer())
fun File.outputStream(): OutputStream = SinkStream(FileSystem.SYSTEM.sink(at).buffer())
fun File.deleteRecursively(): Boolean = runCatching { FileSystem.SYSTEM.deleteRecursively(at) }.isSuccess
fun File.copyTo(target: File, overwrite: Boolean = false): File {
    if (target.exists() && !overwrite) throw java.io.IOException("$target is there already")
    target.parentFile?.mkdirs()
    FileSystem.SYSTEM.copy(at, target.at)
    return target
}
val File.nameWithoutExtension: String get() = name.substringBeforeLast('.')
val File.extension: String get() = name.substringAfterLast('.', "")
fun File.resolve(relative: String) = File(this, relative)

class BufferedReader(private val from: InputStream) : AutoCloseable {
    fun readLine(): String? {
        val out = okio.Buffer()
        while (true) { val c = from.read(); if (c < 0) { if (out.size == 0L) return null; break }; if (c == 10) break; out.writeByte(c) }
        return out.readUtf8().removeSuffix("\r")
    }
    override fun close() = from.close()
}
fun InputStream.bufferedReader() = BufferedReader(this)

fun ByteArray.inputStream() = ByteArrayInputStream(this)
fun InputStream.readBytes(): ByteArray = okio.Buffer().also { out ->
    val part = ByteArray(16 * 1024)
    while (true) { val n = read(part); if (n < 0) break; out.write(part, 0, n) }
}.readByteArray()
fun InputStream.copyTo(out: OutputStream, bufferSize: Int = 16 * 1024): Long {
    val part = ByteArray(bufferSize); var all = 0L
    while (true) { val n = read(part); if (n < 0) break; out.write(part, 0, n); all += n }
    return all
}
