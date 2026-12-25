package ro.voxify.core

import kotlinx.serialization.Serializable

enum class Lang(val tag: String) { RO("ro-RO"), EN("en-US") }

enum class BlockKind { HEADING, PARAGRAPH, QUOTE, LIST_ITEM, SCENE_BREAK, IMAGE }

/** Why the narrator leaves a block out. */
enum class SkipReason { PAGE_NUMBER, HEADER_FOOTER, FOOTNOTE, TOC, BIBLIOGRAPHY, FRONT_MATTER, TABLE }

@Serializable
data class Block(
    val kind: BlockKind,
    val text: String,
    val page: Int? = null,
    val skip: SkipReason? = null,
    val image: String? = null,
    /** The reader's own choice; wins over [skip] when set. */
    val readAloud: Boolean? = null,
    /** In a Bible, the number of the verse, which also opens [text]. */
    val verse: Int? = null,
) {
    /** Where the words begin after the number of a verse. */
    val opening: Int get() = if (verse == null) 0 else text.indexOf(' ') + 1

    val isSpoken: Boolean get() = kind != BlockKind.IMAGE && (readAloud ?: (skip == null))

    /** Page furniture is noise for the eye as well, unless the reader asked for it back. */
    val isVisible: Boolean
        get() = readAloud == true || (skip != SkipReason.PAGE_NUMBER && skip != SkipReason.HEADER_FOOTER)
}

@Serializable
data class Chapter(val title: String, val blocks: List<Block>)

@Serializable
data class BookContent(
    val title: String,
    val author: String,
    val lang: Lang,
    val chapters: List<Chapter>,
    /** For a recorded audiobook, the recording of each chapter. Such a chapter has one empty paragraph. */
    val audio: List<AudioTrack>? = null,
    /** In a Bible, the first chapter of each of its 66 books. */
    val bible: List<Int>? = null,
)

/** A part of a recording; [endMs] is where the chapter ends in [file]. */
@Serializable
data class AudioTrack(val file: String, val startMs: Long, val endMs: Long) {
    val durationMs get() = (endMs - startMs).coerceAtLeast(1)

    companion object {
        /** Recordings are measured in the characters that would take as long to read, so that plans treat all books alike. */
        const val MS_PER_CHAR = 60_000 / ReadingPlan.CHARS_PER_MINUTE
    }
}

/** A place in the book, shared by reading and listening. In a recording [offset] is the time in milliseconds. */
@Serializable
data class Position(val chapter: Int = 0, val block: Int = 0, val offset: Int = 0) : Comparable<Position> {
    override fun compareTo(other: Position): Int =
        compareValuesBy(this, other, { it.chapter }, { it.block }, { it.offset })
}

/** Converts between [Position] and a running character count over the text that belongs to the story. */
class BookIndex(private val content: BookContent) {
    private val blockStarts: List<LongArray>
    val chapterStarts: LongArray
    val total: Long

    init {
        var sum = 0L
        chapterStarts = LongArray(content.chapters.size)
        blockStarts = content.chapters.mapIndexed { c, chapter ->
            chapterStarts[c] = sum
            LongArray(chapter.blocks.size) { b ->
                val start = sum
                sum += weight(c, b)
                start
            }
        }
        total = sum
    }

    private fun weight(c: Int, b: Int): Long {
        content.audio?.let { return it[c].durationMs / AudioTrack.MS_PER_CHAR }
        return content.chapters[c].blocks[b].let { if (it.isSpoken) it.text.length.toLong() else 0 }
    }

    fun chapterLength(chapter: Int): Long =
        (chapterStarts.getOrNull(chapter + 1) ?: total) - chapterStarts[chapter]

    fun charsBefore(position: Position): Long {
        val chapter = position.chapter
        if (chapter !in blockStarts.indices) return if (chapter < 0) 0 else total
        val starts = blockStarts[chapter]
        if (position.block !in starts.indices) return chapterStarts.getOrNull(chapter + 1) ?: total
        val offset = if (content.audio != null) position.offset / AudioTrack.MS_PER_CHAR else position.offset.toLong()
        return starts[position.block] + offset.coerceIn(0, weight(chapter, position.block))
    }

    fun progress(position: Position): Float =
        if (total == 0L) 0f else (charsBefore(position).toFloat() / total).coerceIn(0f, 1f)

    fun positionAt(chars: Long): Position {
        val target = chars.coerceIn(0, total)
        val chapter = chapterStarts.indexOfLast { it <= target }.coerceAtLeast(0)
        val starts = blockStarts.getOrNull(chapter) ?: return Position()
        var block = starts.indexOfLast { it <= target }.coerceAtLeast(0)
        while (block > 0 && !content.chapters[chapter].blocks[block].isSpoken) block--
        return Position(chapter, block, (target - (starts.getOrNull(block) ?: 0)).toInt().coerceAtLeast(0))
    }
}
