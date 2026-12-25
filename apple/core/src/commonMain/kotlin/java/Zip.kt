@file:Suppress("unused")

package java.util.zip

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile

open class ZipException(message: String) : IOException(message)

class ZipEntry(val name: String) {
    var method = DEFLATED
    var size = -1L
    var crc = 0L
    var time = 0L
    var compressedSize = -1L
    internal var from = 0L
    val isDirectory get() = name.endsWith('/')
    companion object { const val STORED = 0; const val DEFLATED = 8 }
}

class CRC32 {
    private var c = -1
    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) c = table[(c xor b[i].toInt()) and 0xFF] xor (c ushr 8) }
    val value: Long get() = c.inv().toLong() and 0xFFFFFFFFL
    private companion object { val table = IntArray(256) { n -> var v = n; repeat(8) { v = if (v and 1 != 0) (v ushr 1) xor 0xEDB88320.toInt() else v ushr 1 }; v } }
}

private class Bytes(private val d: ByteArray, var at: Int = 0) {
    fun u16() = (d[at].toInt() and 0xFF) or (d[at + 1].toInt() and 0xFF shl 8).also { at += 2 }
    fun u32() = u16().toLong() or (u16().toLong() shl 16)
    fun u64() = u32() or (u32() shl 32)
    fun take(n: Int) = d.copyOfRange(at, at + n).also { at += n }
}

/** Reads archives by their list of contents, which stands at the end of the file. */
class ZipFile(file: File) : AutoCloseable {
    private val f = RandomAccessFile(file, "r")
    private val all = LinkedHashMap<String, ZipEntry>()

    init {
        try { readList() } catch (e: Throwable) { f.close(); throw if (e is IOException) e else ZipException("Not an archive") }
    }

    private fun bytes(at: Long, n: Int): ByteArray { if (at < 0 || n < 0 || at + n > f.length()) throw ZipException("Cut short"); f.seek(at); return ByteArray(n).also { f.readFully(it) } }

    private fun readList() {
        val length = f.length()
        val tail = bytes((length - 65_557).coerceAtLeast(0), minOf(length, 65_557L).toInt())
        var e = tail.size - 22
        while (e >= 0 && !(tail[e] == 0x50.toByte() && tail[e + 1] == 0x4b.toByte() && tail[e + 2] == 5.toByte() && tail[e + 3] == 6.toByte())) e--
        if (e < 0) throw ZipException("Not an archive")
        val end = Bytes(tail, e + 10)
        var count = end.u16().toLong(); var size = end.u32(); var from = end.u32()
        if (from == 0xFFFFFFFFL || count == 0xFFFFL) {
            // Larger archives keep their numbers in a second record.
            val where = Bytes(tail, e - 20 + 8).u64()
            Bytes(bytes(where, 56), 32).let { count = it.u64(); size = it.u64(); from = it.u64() }
        }
        val list = Bytes(bytes(from, size.toInt()))
        for (i in 0 until count) {
            if (list.u32() != 0x02014b50L) throw ZipException("Broken list")
            list.at += 4
            val flags = list.u16(); val method = list.u16()
            list.at += 4
            val crc = list.u32(); var packed = list.u32(); var full = list.u32()
            val n = list.u16(); val extra = list.u16(); val comment = list.u16()
            list.at += 8
            var at = list.u32()
            val raw = list.take(n)
            val more = Bytes(list.take(extra))
            while (more.at + 4 <= extra) {
                val id = more.u16(); val len = more.u16(); val next = more.at + len
                if (id == 1) { if (full == 0xFFFFFFFFL) full = more.u64(); if (packed == 0xFFFFFFFFL) packed = more.u64(); if (at == 0xFFFFFFFFL) at = more.u64() }
                more.at = next
            }
            list.at += comment
            val name = if (flags and 0x800 != 0 || raw.all { it >= 0 }) raw.decodeToString() else runCatching { raw.decodeToString(throwOnInvalidSequence = true) }.getOrElse { String(raw, Charsets.ISO_8859_1) }
            all[name] = ZipEntry(name).also { it.method = method; it.crc = crc; it.compressedSize = packed; it.size = full; it.from = at }
        }
    }

    fun entries(): Iterator<ZipEntry> = all.values.iterator()
    fun getEntry(name: String): ZipEntry? = all[name]
    fun getInputStream(of: ZipEntry?): InputStream {
        val entry = of ?: throw ZipException("No entry")
        val head = Bytes(bytes(entry.from, 30))
        if (head.u32() != 0x04034b50L) throw ZipException("Broken entry")
        head.at = 26
        val skip = head.u16() + head.u16()
        val packed = bytes(entry.from + 30 + skip, entry.compressedSize.toInt())
        return ByteArrayInputStream(when (entry.method) { ZipEntry.STORED -> packed; ZipEntry.DEFLATED -> Inflate(packed, entry.size.toInt()).run(); else -> throw ZipException("Unknown packing") })
    }
    override fun close() = f.close()
}
fun Iterator<ZipEntry>.asSequence(): Sequence<ZipEntry> = Sequence { this }

/** Unpacks "deflate" (RFC 1951). */
internal class Inflate(private val d: ByteArray, size: Int) {
    private var at = 0
    private var bits = 0
    private var held = 0
    private var out = ByteArray(size.coerceAtLeast(64))
    private var n = 0

    private fun need(k: Int): Int {
        while (held < k) { if (at >= d.size) throw ZipException("Cut short"); bits = bits or (d[at++].toInt() and 0xFF shl held); held += 8 }
        val v = bits and ((1 shl k) - 1)
        bits = bits ushr k; held -= k
        return v
    }

    private class Codes(lengths: IntArray, from: Int, count: Int) {
        val counts = IntArray(16); val symbols = IntArray(count)
        /** The first nine bits lead straight to a symbol; only rare codes are longer. */
        val quick = IntArray(512)
        init {
            for (i in 0 until count) counts[lengths[from + i]]++
            counts[0] = 0
            val starts = IntArray(16)
            for (i in 1 until 15) starts[i + 1] = starts[i] + counts[i]
            for (i in 0 until count) lengths[from + i].let { if (it != 0) symbols[starts[it]++] = i }
            var code = 0; var index = 0
            for (len in 1..9) {
                for (k in 0 until counts[len]) {
                    var back = 0
                    for (b in 0 until len) if (code + k and (1 shl b) != 0) back = back or (1 shl (len - 1 - b))
                    var slot = back
                    while (slot < 512) { quick[slot] = symbols[index + k] shl 4 or len; slot += 1 shl len }
                }
                index += counts[len]
                code = code + counts[len] shl 1
            }
        }
    }

    private fun symbol(c: Codes): Int {
        while (held < 15 && at < d.size) { bits = bits or (d[at++].toInt() and 0xFF shl held); held += 8 }
        val q = c.quick[bits and 511]
        if (q != 0 && (q and 15) <= held) { val len = q and 15; bits = bits ushr len; held -= len; return q shr 4 }
        var code = 0; var first = 0; var index = 0
        for (len in 1..15) {
            code = code or need(1)
            val count = c.counts[len]
            if (code - count < first) return c.symbols[index + (code - first)]
            index += count; first = first + count shl 1; code = code shl 1
        }
        throw ZipException("Broken data")
    }

    private fun room(k: Int) { if (n + k > out.size) out = out.copyOf(maxOf(out.size * 2, n + k)) }

    fun run(): ByteArray {
        do {
            val last = need(1)
            when (need(2)) {
                0 -> {
                    bits = 0
                    at -= held / 8; held = 0
                    if (at + 4 > d.size) throw ZipException("Cut short")
                    val len = (d[at].toInt() and 0xFF) or (d[at + 1].toInt() and 0xFF shl 8)
                    at += 4
                    if (at + len > d.size) throw ZipException("Cut short")
                    room(len); d.copyInto(out, n, at, at + len); n += len; at += len
                }
                1 -> codes(fixedLengths, fixedDistances)
                2 -> {
                    val nLen = need(5) + 257; val nDist = need(5) + 1; val nCode = need(4) + 4
                    val lengths = IntArray(320)
                    for (i in 0 until nCode) lengths[order[i]] = need(3)
                    val names = Codes(lengths, 0, 19)
                    lengths.fill(0)
                    var i = 0
                    while (i < nLen + nDist) {
                        val s = symbol(names)
                        if (s < 16) lengths[i++] = s
                        else {
                            val value = if (s == 16) { if (i == 0) throw ZipException("Broken data"); lengths[i - 1] } else 0
                            var times = when (s) { 16 -> 3 + need(2); 17 -> 3 + need(3); else -> 11 + need(7) }
                            if (i + times > nLen + nDist) throw ZipException("Broken data")
                            while (times-- > 0) lengths[i++] = value
                        }
                    }
                    codes(Codes(lengths, 0, nLen), Codes(lengths, nLen, nDist))
                }
                else -> throw ZipException("Broken data")
            }
        } while (last == 0)
        return if (n == out.size) out else out.copyOf(n)
    }

    private fun codes(lens: Codes, dists: Codes) {
        while (true) {
            val s = symbol(lens)
            if (s < 256) { room(1); out[n++] = s.toByte(); continue }
            if (s == 256) return
            val k = s - 257
            if (k > 28) throw ZipException("Broken data")
            val len = lengthBase[k] + need(lengthMore[k])
            val m = symbol(dists)
            if (m > 29) throw ZipException("Broken data")
            val back = distBase[m] + need(distMore[m])
            if (back > n) throw ZipException("Broken data")
            room(len)
            for (i in 0 until len) { out[n] = out[n - back]; n++ }
        }
    }

    private companion object {
        val order = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
        val lengthBase = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
        val lengthMore = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
        val distBase = intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
        val distMore = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)
        val fixedLengths = Codes(IntArray(288) { if (it < 144) 8 else if (it < 256) 9 else if (it < 280) 7 else 8 }, 0, 288)
        val fixedDistances = Codes(IntArray(30) { 5 }, 0, 30)
    }
}

/** Writes archives without packing them, which every reader accepts. */
class ZipOutputStream(private val out: OutputStream) : OutputStream() {
    private class Done(val name: ByteArray, val crc: Long, val size: Int, val from: Int)
    private val done = ArrayList<Done>()
    private var at = 0
    private var entry: ZipEntry? = null
    private var data = java.io.ByteArrayOutputStream()

    fun putNextEntry(e: ZipEntry) { closeEntry(); entry = e; data = java.io.ByteArrayOutputStream() }
    override fun write(b: Int) = data.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = data.write(b, off, len)
    fun closeEntry() {
        val e = entry ?: return
        val body = data.toByteArray(); val name = e.name.encodeToByteArray()
        val crc = CRC32().apply { update(body) }.value
        done += Done(name, crc, body.size, at)
        put32(0x04034b50); common(crc, body.size, name.size); put16(0)
        raw(name); raw(body)
        entry = null
    }
    private fun common(crc: Long, size: Int, name: Int) { put16(20); put16(0x800); put16(0); put16(0); put16(0x21); put32(crc.toInt()); put32(size); put32(size); put16(name) }
    private fun raw(b: ByteArray) { out.write(b, 0, b.size); at += b.size }
    private fun put16(v: Int) = raw(byteArrayOf(v.toByte(), (v shr 8).toByte()))
    private fun put32(v: Int) { put16(v); put16(v ushr 16) }
    override fun close() {
        closeEntry()
        val from = at
        for (d in done) { put32(0x02014b50); put16(20); common(d.crc, d.size, d.name.size); put16(0); put16(0); put16(0); put16(0); put32(0); put32(d.from); raw(d.name) }
        val size = at - from
        put32(0x06054b50); put16(0); put16(0); put16(done.size); put16(done.size); put32(size); put32(from); put16(0)
        out.close()
    }
}

/** Goes through the entries in the order they were written. */
class ZipInputStream(input: InputStream) : InputStream() {
    private val f = File.createTempFile("voxify", ".zip").also { t -> t.writeBytes(input.readBytes()) }
    private val zip = ZipFile(f)
    private val left = zip.entries()
    private var now: InputStream? = null
    val nextEntry: ZipEntry? get() = if (left.hasNext()) left.next().also { now = zip.getInputStream(it) } else null
    override fun read() = now?.read() ?: -1
    override fun read(b: ByteArray, off: Int, len: Int) = now?.read(b, off, len) ?: -1
    override fun close() { zip.close(); f.delete() }
}
