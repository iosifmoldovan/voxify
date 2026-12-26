package ro.voxify.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Recording(val bytes: ByteArray, val durationMs: Long)

/** Adds the pause after a passage directly to its recording, so any player keeps the rhythm. */
object AudioBytes {
    fun mp3WithPause(source: ByteArray, pauseMs: Int): Recording {
        val out = ByteArrayOutputStream(source.size + 4096)
        var i = 0
        var micros = 0.0
        var last: Frame? = null
        var first = true
        while (i + 4 <= source.size) {
            val frame = Frame.read(source, i)
            if (frame == null || i + frame.length > source.size) { i++; continue }
            // The optional Xing/Info frame states a length that would hide the added silence.
            val info = first && isInfoFrame(source, i, frame.length)
            if (!info) {
                out.write(source, i, frame.length)
                micros += frame.micros
                last = frame
            }
            first = false
            i += frame.length
        }
        val frame = last ?: return Recording(source, 0)
        repeat((pauseMs * 1000 / frame.micros).toInt()) {
            val silent = ByteArray(frame.silentLength)
            frame.silentHeader.copyInto(silent)
            out.write(silent)
            micros += frame.micros
        }
        return Recording(out.toByteArray(), (micros / 1000).toLong())
    }

    private fun isInfoFrame(b: ByteArray, at: Int, length: Int): Boolean {
        val head = String(b, at, minOf(length, 64), Charsets.ISO_8859_1)
        return "Xing" in head || "Info" in head
    }

    private class Frame(val length: Int, val micros: Double, val silentLength: Int, val silentHeader: ByteArray) {
        companion object {
            private val v1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
            private val v2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
            private val rates = intArrayOf(44100, 48000, 32000)

            fun read(b: ByteArray, i: Int): Frame? {
                val b1 = b[i + 1].toInt() and 0xFF
                val b2 = b[i + 2].toInt() and 0xFF
                if (b[i] != 0xFF.toByte() || b1 and 0xE0 != 0xE0 || b1 and 0x06 != 0x02) return null
                val version = b1 shr 3 and 3
                val bitrate = b2 shr 4
                val rate = b2 shr 2 and 3
                if (version == 1 || bitrate == 0 || bitrate == 15 || rate == 3) return null
                val mpeg1 = version == 3
                val hz = rates[rate] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
                val kbps = (if (mpeg1) v1 else v2)[bitrate]
                val base = (if (mpeg1) 144 else 72) * kbps * 1000 / hz
                val header = byteArrayOf(b[i], (b1 or 1).toByte(), (b2 and 0xFD).toByte(), b[i + 3])
                return Frame(base + (b2 shr 1 and 1), (if (mpeg1) 1152 else 576) * 1_000_000.0 / hz, base, header)
            }
        }
    }

    /** Samples of one channel as a WAV file. */
    fun wav(samples: ShortArray, hz: Int): ByteArray {
        val length = samples.size * 2
        val out = ByteBuffer.allocate(44 + length).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + length).put("WAVEfmt ".toByteArray()).putInt(16)
        out.putShort(1).putShort(1).putInt(hz).putInt(hz * 2).putShort(2).putShort(16)
        out.put("data".toByteArray()).putInt(length).asShortBuffer().put(samples)
        return out.array()
    }

    /** Engines often write a WAV header with a wrong or zero length, so it is rebuilt from the data itself. */
    fun wavWithPause(source: ByteArray, pauseMs: Int): Recording {
        val buffer = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN)
        require(source.size > 44 && String(source, 0, 4, Charsets.US_ASCII) == "RIFF") { "Not a WAV file" }
        var at = 12
        var channels = 1
        var hz = 22050
        var bits = 16
        while (at + 8 <= source.size) {
            val id = String(source, at, 4, Charsets.US_ASCII)
            val size = buffer.getInt(at + 4)
            if (id == "fmt ") {
                channels = buffer.getShort(at + 10).toInt()
                hz = buffer.getInt(at + 12)
                bits = buffer.getShort(at + 22).toInt()
            }
            if (id == "data") {
                at += 8
                val available = source.size - at
                val length = (if (size in 1..available) size else available) / 2 * 2
                val bytesPerSecond = hz * channels * bits / 8
                val silence = (pauseMs * hz / 1000) * channels * bits / 8
                val out = ByteBuffer.allocate(44 + length + silence).order(ByteOrder.LITTLE_ENDIAN)
                out.put("RIFF".toByteArray()).putInt(36 + length + silence).put("WAVEfmt ".toByteArray()).putInt(16)
                out.putShort(1).putShort(channels.toShort()).putInt(hz).putInt(bytesPerSecond)
                out.putShort((channels * bits / 8).toShort()).putShort(bits.toShort())
                out.put("data".toByteArray()).putInt(length + silence).put(source, at, length)
                return Recording(out.array(), (length + silence) * 1000L / bytesPerSecond)
            }
            at += 8 + size.coerceAtLeast(0) + (size and 1)
        }
        throw IllegalArgumentException("WAV without data")
    }
}
