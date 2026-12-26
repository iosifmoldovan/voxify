package ro.voxify.core

/** After a pause the voice starts a little earlier, so that the thread is found again. */
object Rewind {
    /** How many seconds to go back after a silence of [pauseMs]. */
    fun seconds(pauseMs: Long): Int = when {
        pauseMs < 60_000 -> 0
        pauseMs < 10 * 60_000 -> 5
        pauseMs < 60 * 60_000 -> 10
        else -> 20
    }

    /** The beginning of the sentence said about [seconds] before [at], within the same chapter. */
    fun from(chunks: List<Chunk>, at: Position, seconds: Int, recorded: Boolean): Position {
        if (seconds <= 0) return at
        if (recorded) return at.copy(offset = (at.offset - seconds * 1000).coerceAtLeast(0))
        val before = chunks.flatMap { it.segments }.filter { Position(at.chapter, it.block, it.start) <= at }
        if (before.isEmpty()) return at
        var left = seconds * Chunk.CHARS_PER_SECOND
        for (s in before.asReversed()) {
            val end = if (s.block == at.block) minOf(s.end, at.offset) else s.end
            left -= (end - s.start).coerceAtLeast(0)
            if (left <= 0) return Position(at.chapter, s.block, s.start)
        }
        return before.first().let { Position(at.chapter, it.block, it.start) }
    }
}
