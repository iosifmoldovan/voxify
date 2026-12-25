package ro.voxify.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioChaptersTest {
    private fun file(name: String) = File(javaClass.getResource("/$name")!!.toURI())
    private val marks = listOf(AudioMark("Început", 0), AudioMark("Capitolul 1. Țara", 1000), AudioMark("Capitolul 2", 2500))

    @Test fun chaptersOfAudiobooksAreRead() {
        assertEquals(marks, AudioChapters.read(file("capitole.m4b")))
        assertEquals(marks, AudioChapters.read(file("capitole-nero.m4b")))
        assertEquals(marks, AudioChapters.read(file("capitole.mp3")))
        assertTrue(AudioChapters.read(file("simplu.mp3")).isEmpty())
    }

    @Test fun neroListsAreReadWhenThereIsNoChapterTrack() {
        // The same file with the reference to the chapter track made unreadable.
        val bytes = file("capitole-nero.m4b").readBytes()
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("tref")
        assertTrue(at > 0)
        bytes[at] = 'x'.code.toByte()
        val copy = File.createTempFile("nero", ".m4b").apply { deleteOnExit(); writeBytes(bytes) }
        assertEquals(marks, AudioChapters.read(copy))
    }

    @Test fun damagedFilesHaveNoChaptersAndDoNoHarm() {
        val random = java.util.Random(7)
        for (name in listOf("capitole.m4b", "capitole-nero.m4b", "capitole.mp3")) {
            val whole = file(name).readBytes()
            repeat(300) {
                val bytes = whole.copyOf(if (it % 3 == 0) random.nextInt(whole.size) + 1 else whole.size)
                repeat(1 + it % 20) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
                val copy = File.createTempFile("rau", ".bin").apply { writeBytes(bytes) }
                AudioChapters.read(copy)
                copy.delete()
            }
        }
    }

    @Test fun filesAreOrderedAsPeopleNumberThem() =
        assertEquals(listOf("Cap 1.mp3", "cap 2.mp3", "Cap 10.mp3", "epilog.mp3"), listOf("Cap 10.mp3", "epilog.mp3", "cap 2.mp3", "Cap 1.mp3").sortedWith(NaturalOrder))

    @Test fun recordingsAreMeasuredInTime() {
        val content = BookContent("T", "", Lang.RO, List(2) { Chapter("$it", listOf(Block(BlockKind.PARAGRAPH, ""))) }, listOf(AudioTrack("a", 0, 600_000), AudioTrack("a", 600_000, 1_200_000)))
        val index = BookIndex(content)
        assertEquals(20 * ReadingPlan.CHARS_PER_MINUTE, index.total)
        assertEquals(15 * ReadingPlan.CHARS_PER_MINUTE, index.charsBefore(Position(1, 0, 300_000)))
        val chunk = Narration.recording(1, 600_000).single()
        assertEquals(600_000, chunk.estimatedMs())
        assertEquals(300_000, chunk.segmentAt(0.5001f).start)
        assertEquals(0.5f, chunk.fractionOf(Position(1, 0, 300_000)), 0.0001f)
        assertEquals(1, Narration.recording(0, 3).single().segments.size)
    }
}
