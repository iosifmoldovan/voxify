package ro.voxify.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Test
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals

class AudioBytesTest {
    private fun wav(data: ByteArray, declared: Int = data.size) = ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + declared).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16).put("data".toByteArray()).putInt(declared).put(data).array()

    @Test fun `wav gets its pause and a correct length`() {
        val made = AudioBytes.wavWithPause(wav(ByteArray(32000) { 7 }), 500)
        assertEquals(1500, made.durationMs)
        assertEquals(44 + 48000, made.bytes.size)
        assertEquals(48000, ByteBuffer.wrap(made.bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(40))
        assertEquals(0, made.bytes.last().toInt())
    }

    @Test fun `wav with an unknown length still plays whole`() {
        assertEquals(1000, AudioBytes.wavWithPause(wav(ByteArray(32000), declared = 0), 0).durationMs)
        assertEquals(1000, AudioBytes.wavWithPause(wav(ByteArray(32000), declared = -1), 0).durationMs)
    }

    @Test fun `mp3 gets silent frames of the same kind and loses the info frame`() {
        val header = byteArrayOf(-1, 0xF3.toByte(), 0x84.toByte(), 0xC4.toByte())
        fun frame(fill: Byte) = ByteArray(192) { fill }.also { header.copyInto(it) }
        val info = frame(0).also { "Info".toByteArray().copyInto(it, 13) }
        val made = AudioBytes.mp3WithPause(info + frame(5) + frame(6), 240)
        assertEquals((2 + 10) * 24L, made.durationMs)
        assertEquals(12 * 192, made.bytes.size)
        assertArrayEquals(frame(5), made.bytes.copyOf(192))
        assertEquals(0, made.bytes.last().toInt())
    }
}
