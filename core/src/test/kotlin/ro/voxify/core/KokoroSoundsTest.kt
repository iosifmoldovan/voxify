package ro.voxify.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KokoroSoundsTest {
    private val sounds = KokoroSounds.read("""{"model":{"vocab":{"$":0,",":3,".":4," ":16,"a":43,"b":44,"xy":9}}}""")

    @Test fun `the voice gets a number for each sound it knows`() {
        assertArrayEquals(longArrayOf(0, 43, 16, 44, 4, 0), sounds.input("a Жb."))
        assertEquals(KokoroSounds.MOST + 2, sounds.input("a".repeat(900)).size)
    }

    @Test fun `a very long sentence is cut at a pause and nothing is lost`() {
        val long = List(30) { "aaaa bbbb aaaa bbbb" }.joinToString(", ") + "."
        val parts = sounds.fitting(long)
        assertTrue(parts.size > 1 && parts.all { it.length <= 382 && (it.endsWith(",") || it.endsWith(".")) })
        assertEquals(long, parts.joinToString(" "))
        assertEquals(listOf("a b."), sounds.fitting("a b."))
    }

    @Test fun `silence around a sentence is shortened`() {
        val sound = FloatArray(24_000).also { for (i in 12_000 until 14_000) it[i] = 0.5f }
        assertEquals(2_000 + 24 * (60 + 220), KokoroSounds.trimmed(sound, 24_000).size)
        assertEquals(0, KokoroSounds.trimmed(FloatArray(100), 24_000).size)
    }
}
