package ro.voxify.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** A chapter of a recording, as marked inside the file. */
data class AudioMark(val title: String, val startMs: Long)

/** Reads the chapter marks of audiobooks: M4B and M4A (chapter track or Nero list) and MP3 (ID3 chapters). */
object AudioChapters {
    /** Empty when the file has no marks or they cannot be understood; the recording itself may still be fine. */
    fun read(file: File): List<AudioMark> = try {
        RandomAccessFile(file, "r").use { f ->
            val head = ByteArray(12).also { f.read(it) }
            when {
                String(head, 0, 3, Charsets.ISO_8859_1) == "ID3" -> Id3(f).chapters()
                String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> Mp4(f).chapters()
                else -> emptyList()
            }
        }.sortedBy { it.startMs }.distinctBy { it.startMs }
    } catch (_: IOException) {
        emptyList()
    } catch (_: IndexOutOfBoundsException) {
        emptyList()
    }

    /** Broken files claim enormous sizes; no list of chapters needs more than this. */
    private const val MOST = 8L * 1024 * 1024

    private fun RandomAccessFile.bytes(at: Long, size: Long): ByteArray {
        if (size !in 0..MOST || at < 0 || at + size > length()) throw IOException("Bad size")
        seek(at)
        return ByteArray(size.toInt()).also { readFully(it) }
    }

    private class Reader(private val data: ByteArray, var at: Int = 0) {
        val left get() = data.size - at
        fun u8() = data[at++].toInt() and 0xFF
        fun u16() = u8() shl 8 or u8()
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
        fun u64(): Long = (u32() shl 32) or u32()
        /** How many entries of [each] bytes follow, but never more than there is room for. */
        fun count(each: Int) = u32().coerceAtMost((left / each).toLong()).toInt()
        fun take(n: Int) = data.copyOfRange(at, at + n).also { at += n }
    }

    private class Mp4(private val f: RandomAccessFile) {
        private class Box(val type: String, val from: Long, val to: Long)
        private class Track(val id: Long, val chapters: List<Long>, val media: Box)

        private fun boxes(from: Long, to: Long): List<Box> {
            val out = ArrayList<Box>()
            var at = from
            while (at + 8 <= to && out.size < 10_000) {
                val head = Reader(f.bytes(at, 8))
                var size = head.u32()
                val type = String(head.take(4), Charsets.ISO_8859_1)
                var start = at + 8
                if (size == 1L) { size = Reader(f.bytes(start, 8)).u64(); start += 8 }
                if (size == 0L) size = to - at
                if (size < start - at || at + size > to) break
                out += Box(type, start, at + size)
                at += size
            }
            return out
        }
        private fun Box.children(type: String) = boxes(from, to).filter { it.type == type }
        private fun Box.child(vararg path: String): Box? = path.fold(this as Box?) { box, type -> box?.children(type)?.firstOrNull() }
        private fun Box.reader() = Reader(f.bytes(from, to - from))

        fun chapters(): List<AudioMark> {
            val movie = boxes(0, f.length()).firstOrNull { it.type == "moov" } ?: return emptyList()
            val tracks = movie.children("trak").mapNotNull(::track)
            val wanted = tracks.flatMap { it.chapters }.toSet()
            return tracks.firstOrNull { it.id in wanted }?.let { titles(it.media) }?.takeIf { it.isNotEmpty() }
                ?: movie.child("udta", "chpl")?.let(::nero).orEmpty()
        }

        private fun track(box: Box): Track? {
            val head = box.child("tkhd")?.reader() ?: return null
            val long = head.u8() == 1
            head.at = if (long) 20 else 12
            val id = head.u32()
            val list = box.child("tref", "chap")?.reader()
            val chapters = ArrayList<Long>()
            while (list != null && list.left >= 4) chapters += list.u32()
            return Track(id, chapters, box.child("mdia") ?: return null)
        }

        /** Every sample of the chapter track is a title that lasts as long as its chapter. */
        private fun titles(media: Box): List<AudioMark> {
            val head = media.child("mdhd")?.reader() ?: return emptyList()
            head.at = if (head.u8() == 1) 20 else 12
            val scale = head.u32().coerceAtLeast(1)
            val table = media.child("minf", "stbl") ?: return emptyList()
            val lengths = ArrayList<Long>()
            table.child("stts")?.reader()?.run { at = 4; repeat(count(8)) { val n = u32(); val d = u32(); for (i in 0 until n) { if (lengths.size > 10_000) break; lengths += d } } }
            val sizes = table.child("stsz")?.reader()?.run { at = 4; val all = u32(); val n = if (all > 0) u32().coerceIn(0, 10_000).toInt() else count(4); List(n) { if (all > 0) all else u32() } }.orEmpty()
            val offsets = table.child("stco")?.reader()?.run { at = 4; List(count(4)) { u32() } }
                ?: table.child("co64")?.reader()?.run { at = 4; List(count(8)) { u64() } } ?: return emptyList()
            val runs = table.child("stsc")?.reader()?.run { at = 4; List(count(12)) { val first = u32(); val n = u32(); u32(); first to n } }.orEmpty()

            val out = ArrayList<AudioMark>()
            var sample = 0
            var time = 0L
            offsets.forEachIndexed { c, offset ->
                var at = offset
                val inChunk = runs.lastOrNull { it.first <= c + 1 }?.second ?: 1
                for (i in 0 until inChunk) {
                    if (out.size > 10_000) return out
                    val size = sizes.getOrNull(sample) ?: return out
                    out += AudioMark(title(f.bytes(at, size)), time * 1000 / scale)
                    time += lengths.getOrElse(sample) { 0 }
                    at += size
                    sample++
                }
            }
            return out
        }

        private fun title(data: ByteArray): String {
            val r = Reader(data)
            if (r.left < 2) return ""
            val text = r.take(r.u16().coerceAtMost(r.left))
            val wide = text.size > 1 && (text[0] == 0xFE.toByte() && text[1] == 0xFF.toByte() || text[0] == 0xFF.toByte() && text[1] == 0xFE.toByte())
            return String(text, if (wide) Charsets.UTF_16 else Charsets.UTF_8).trim()
        }

        private fun nero(box: Box): List<AudioMark> = box.reader().run {
            val version = u8()
            at = if (version == 0) 4 else 8
            List(u8()) { val start = u64(); AudioMark(String(take(u8()), Charsets.UTF_8).trim(), start / 10_000) }
        }
    }

    private class Id3(private val f: RandomAccessFile) {
        fun chapters(): List<AudioMark> {
            val head = Reader(f.bytes(0, 10), 3)
            val version = head.u8()
            head.at = 6
            val size = safe(head.u32())
            // Only the frames are read, not the cover that may stand among them.
            val out = ArrayList<AudioMark>()
            var at = 10L
            while (at + 10 < 10 + size) {
                val frame = Reader(f.bytes(at, 10))
                val id = String(frame.take(4), Charsets.ISO_8859_1)
                if (id[0] == '\u0000') break
                val length = frame.u32().let { if (version >= 4) safe(it) else it }
                if (id == "CHAP") chapter(f.bytes(at + 10, length), version)?.let { out += it }
                at += 10 + length
            }
            return out
        }

        private fun chapter(data: ByteArray, version: Int): AudioMark? {
            val r = Reader(data)
            while (r.u8() != 0) Unit
            val start = r.u32()
            r.at += 12
            while (r.left > 10) {
                val id = String(r.take(4), Charsets.ISO_8859_1)
                val length = r.u32().let { if (version >= 4) safe(it) else it }.toInt()
                r.at += 2
                val content = r.take(length)
                if (id == "TIT2") return AudioMark(text(content), start)
            }
            return AudioMark("", start)
        }

        private fun text(data: ByteArray): String {
            val set = when (data.firstOrNull()?.toInt()) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }
            return String(data, 1, data.size - 1, set).trim('\u0000', ' ')
        }

        /** Sizes leave out the top bit of every byte. */
        private fun safe(n: Long) = (n and 0x7F) or (n shr 1 and 0x3F80) or (n shr 2 and 0x1FC000) or (n shr 3 and 0xFE00000)
    }
}

/** "2.mp3" before "10.mp3", as people number their files. */
object NaturalOrder : Comparator<String> {
    private val parts = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = parts.findAll(a.lowercase()).map { it.value }.toList()
        val y = parts.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val n = x[i].toBigIntegerOrNull()
            val m = y[i].toBigIntegerOrNull()
            val c = if (n != null && m != null) n.compareTo(m) else x[i].compareTo(y[i])
            if (c != 0) return c
        }
        return x.size - y.size
    }
}
