@file:Suppress("unused")

package java.nio

class ByteOrder private constructor() { companion object { val LITTLE_ENDIAN = ByteOrder(); val BIG_ENDIAN = ByteOrder() } }

class ByteBuffer private constructor(private val data: ByteArray, private var at: Int, private var end: Int) {
    private var little = false
    fun order(o: ByteOrder) = apply { little = o === ByteOrder.LITTLE_ENDIAN }
    fun array() = data
    fun hasRemaining() = at < end
    fun remaining() = end - at
    fun position() = at
    fun position(n: Int) = apply { at = n }

    private fun place(i: Int, n: Int) = if (little) i * 8 else (n - 1 - i) * 8
    private fun number(from: Int, n: Int): Long { var v = 0L; for (i in 0 until n) v = v or ((data[from + i].toLong() and 0xFF) shl place(i, n)); return v }
    private fun number(v: Long, n: Int) = apply { for (i in 0 until n) data[at + i] = (v shr place(i, n)).toByte(); at += n }

    fun get(): Byte = data[at++]
    fun getInt(i: Int) = number(i, 4).toInt()
    fun getInt() = getInt(at).also { at += 4 }
    fun getShort(i: Int) = number(i, 2).toShort()
    fun getShort() = getShort(at).also { at += 2 }
    fun getLong(i: Int) = number(i, 8)
    fun put(b: Byte) = apply { data[at++] = b }
    fun put(b: ByteArray) = put(b, 0, b.size)
    fun put(b: ByteArray, off: Int, len: Int) = apply { b.copyInto(data, at, off, off + len); at += len }
    fun putInt(v: Int) = number(v.toLong(), 4)
    fun putShort(v: Short) = number(v.toLong(), 2)
    fun putLong(v: Long) = number(v, 8)
    fun asShortBuffer() = ShortBuffer(this)

    companion object {
        fun allocate(n: Int) = ByteBuffer(ByteArray(n), 0, n)
        fun wrap(b: ByteArray) = ByteBuffer(b, 0, b.size)
        fun wrap(b: ByteArray, off: Int, len: Int) = ByteBuffer(b, off, off + len)
    }
}
class ShortBuffer(private val b: ByteBuffer) {
    fun hasRemaining() = b.remaining() >= 2
    fun get() = b.getShort()
}
