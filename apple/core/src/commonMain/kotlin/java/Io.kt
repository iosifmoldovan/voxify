@file:Suppress("unused")

package java.io

import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer

typealias IOException = okio.IOException
fun IOException(cause: Throwable): IOException = IOException(cause.message, cause)
typealias Closeable = AutoCloseable
open class InterruptedIOException(message: String? = null) : IOException(message)
open class FileNotFoundException(message: String? = null) : IOException(message)

abstract class InputStream : AutoCloseable {
    abstract fun read(): Int
    open fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) { val c = read(); if (c < 0) break; b[off + n++] = c.toByte() }
        return if (n == 0) -1 else n
    }
    open fun available(): Int = 0
    override fun close() {}
}

class ByteArrayInputStream(private val data: ByteArray) : InputStream() {
    private var at = 0
    override fun read(): Int = if (at < data.size) data[at++].toInt() and 0xFF else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (at >= data.size) return -1
        val n = minOf(len, data.size - at)
        data.copyInto(b, off, at, at + n)
        at += n
        return n
    }
    override fun available() = data.size - at
}

internal class SourceStream(private val source: BufferedSource) : InputStream() {
    override fun read(): Int = if (source.exhausted()) -1 else source.readByte().toInt() and 0xFF
    override fun read(b: ByteArray, off: Int, len: Int): Int = if (len == 0) 0 else source.read(b, off, len)
    override fun close() = source.close()
}

abstract class OutputStream : AutoCloseable {
    abstract fun write(b: Int)
    open fun write(b: ByteArray) = write(b, 0, b.size)
    open fun write(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) write(b[i].toInt()) }
    open fun flush() {}
    override fun close() {}
}

class ByteArrayOutputStream(@Suppress("UNUSED_PARAMETER") size: Int = 32) : OutputStream() {
    private val buffer = Buffer()
    override fun write(b: Int) { buffer.writeByte(b) }
    override fun write(b: ByteArray, off: Int, len: Int) { buffer.write(b, off, len) }
    fun size() = buffer.size.toInt()
    fun toByteArray(): ByteArray = buffer.copy().readByteArray()
    fun reset() = buffer.clear()
}

internal class SinkStream(private val sink: BufferedSink) : OutputStream() {
    override fun write(b: Int) { sink.writeByte(b) }
    override fun write(b: ByteArray, off: Int, len: Int) { sink.write(b, off, len) }
    override fun flush() = sink.flush()
    override fun close() = sink.close()
}

private val disk = FileSystem.SYSTEM

class File(path: String) : Comparable<File> {
    constructor(parent: File, child: String) : this(if (parent.path.isEmpty()) child else "${parent.path.trimEnd('/')}/${child.trimStart('/')}")
    constructor(parent: String, child: String) : this(File(parent), child)

    val path: String = if (path.length > 1) path.trimEnd('/') else path
    internal val at: Path get() = path.toPath()
    val name: String get() = path.substringAfterLast('/')
    val absolutePath: String get() = path
    val parentFile: File? get() = path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let(::File)
    val isDirectory: Boolean get() = disk.metadataOrNull(at)?.isDirectory == true
    val isFile: Boolean get() = disk.metadataOrNull(at)?.isRegularFile == true

    fun exists() = disk.exists(at)
    fun length(): Long = disk.metadataOrNull(at)?.size ?: 0
    fun lastModified(): Long = disk.metadataOrNull(at)?.lastModifiedAtMillis ?: 0
    fun mkdirs(): Boolean { if (exists()) return false; return runCatching { disk.createDirectories(at) }.isSuccess }
    fun mkdir() = mkdirs()
    fun delete(): Boolean = exists() && runCatching { disk.delete(at) }.isSuccess
    fun renameTo(to: File): Boolean = runCatching { disk.atomicMove(at, to.at) }.isSuccess
    fun listFiles(): Array<File>? = disk.listOrNull(at)?.map { File(this, it.name) }?.toTypedArray()
    /** Apple clears the folder for passing files by itself. */
    fun deleteOnExit() {}
    fun list(): Array<String>? = disk.listOrNull(at)?.map { it.name }?.toTypedArray()

    override fun compareTo(other: File) = path.compareTo(other.path)
    override fun equals(other: Any?) = other is File && other.path == path
    override fun hashCode() = path.hashCode()
    override fun toString() = path

    companion object {
        fun createTempFile(prefix: String, suffix: String?, directory: File? = null): File =
            File(directory ?: File(FileSystem.SYSTEM_TEMPORARY_DIRECTORY.toString()), prefix + kotlin.random.Random.nextLong().toULong().toString(36) + (suffix ?: ".tmp")).also { disk.write(it.at) {} }
    }
}

class RandomAccessFile(file: File, mode: String) : AutoCloseable {
    private val handle: FileHandle = if ('w' in mode) disk.openReadWrite(file.at) else disk.openReadOnly(file.at)
    private var at = 0L
    fun length(): Long = handle.size()
    fun seek(to: Long) { at = to }
    fun read(b: ByteArray): Int = read(b, 0, b.size)
    fun read(b: ByteArray, off: Int, len: Int): Int = handle.read(at, b, off, len).also { if (it > 0) at += it }
    fun readFully(b: ByteArray) {
        var n = 0
        while (n < b.size) { val r = read(b, n, b.size - n); if (r < 0) throw IOException("End of file"); n += r }
    }
    fun write(b: ByteArray) = write(b, 0, b.size)
    fun write(b: ByteArray, off: Int, len: Int) { handle.write(at, b, off, len); at += len }
    fun setLength(n: Long) = handle.resize(n)
    override fun close() = handle.close()
}
