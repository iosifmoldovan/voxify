package ro.tihna.core

object Sentences {
    private val abbreviations = setOf(
        "dl", "dna", "dr", "prof", "nr", "sec", "pag", "p", "pp", "cap", "vol", "art", "alin", "fig", "ing", "sf", "str", "bd",
        "ex", "etc", "cca", "acad", "gen", "lt", "col", "op", "cit", "ed", "trad", "coord", "cf", "hr", "cr", "î", "d", "e", "n", "ș",
        "mr", "mrs", "ms", "st", "vs", "no", "jr", "sr", "i", "g",
    )
    private const val CLOSERS = "\"”’»)]"
    private const val OPENERS = "\"„“«‘([—–-"

    /** Ranges of whole sentences, covering the text without gaps other than whitespace. */
    fun split(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = skipSpace(text, 0)
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (c == '\n' || c in ".!?…") {
                var end = i + 1
                while (end < text.length && (text[end] in ".!?…" || text[end] in CLOSERS)) end++
                val next = skipSpace(text, end)
                val boundary = when {
                    c == '\n' -> true
                    next >= text.length -> true
                    next == end -> false
                    c == '.' && end == i + 1 && isAbbreviation(text, i) -> false
                    else -> text[next].isUpperCase() || text[next].isDigit() || text[next] in OPENERS
                }
                if (boundary && end > start) {
                    out += start until (if (c == '\n') i else end)
                    start = next
                    i = next
                    continue
                }
                i = end
            } else i++
        }
        if (start < text.length) out += start until text.trimEnd().length.coerceAtLeast(start + 1)
        return out.filter { !it.isEmpty() }
    }

    private fun isAbbreviation(text: String, dot: Int): Boolean {
        var s = dot
        while (s > 0 && text[s - 1].isLetter()) s--
        val word = text.substring(s, dot)
        if (word.isEmpty()) return false
        // "I. L. Caragiale", but not "Carol I."
        if (word.length == 1 && word[0].isUpperCase()) return s == 0 || text[s - 1] != ' ' || !precededByName(text, s)
        return word.lowercase() in abbreviations && word.lowercase() != "etc"
    }

    private fun precededByName(text: String, s: Int): Boolean {
        val before = text.substring(0, s).trimEnd().takeLastWhile { it.isLetter() }
        return before.length > 2 && before[0].isUpperCase() && text[s] in "IVX"
    }

    private fun skipSpace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }
}

/** One sentence as it sits on the page, with the size of its share of the recorded chunk. */
data class Segment(val block: Int, val start: Int, val end: Int, val weight: Int)

/** The unit that is sent to a voice and cached as one audio file. */
data class Chunk(val chapter: Int, val segments: List<Segment>, val spoken: String, val pauseMs: Int) {
    private val totalWeight = segments.sumOf { it.weight }.coerceAtLeast(1)
    val start: Position get() = segments.first().let { Position(chapter, it.block, it.start) }

    fun estimatedMs(charsPerSecond: Float = CHARS_PER_SECOND): Long = (spoken.length / charsPerSecond * 1000).toLong() + pauseMs

    fun segmentAt(fraction: Float): Segment {
        val target = fraction.coerceIn(0f, 1f) * totalWeight
        var sum = 0
        for (s in segments) {
            sum += s.weight
            if (target < sum) return s
        }
        return segments.last()
    }

    fun fractionOf(position: Position): Float {
        var before = 0
        for (s in segments) {
            if (position.block < s.block || (position.block == s.block && position.offset < s.end)) return before.toFloat() / totalWeight
            before += s.weight
        }
        return 0f
    }

    companion object {
        const val CHARS_PER_SECOND = 14.5f
    }
}

object Narration {
    fun chunks(content: BookContent, chapter: Int, maxChars: Int): List<Chunk> {
        val blocks = content.chapters[chapter].blocks
        val speech = SpeechText(content.lang)
        val out = ArrayList<Chunk>()
        var segments = ArrayList<Segment>()
        val spoken = StringBuilder()

        fun flush(pause: Int) {
            if (segments.isNotEmpty()) out += Chunk(chapter, segments, spoken.toString(), pause)
            segments = ArrayList()
            spoken.clear()
        }

        blocks.forEachIndexed { b, block ->
            if (!block.isSpoken) return@forEachIndexed
            when (block.kind) {
                BlockKind.SCENE_BREAK -> {
                    flush(PAUSE_SCENE)
                    return@forEachIndexed
                }
                BlockKind.HEADING -> {
                    flush(PAUSE_BEFORE_HEADING)
                    val text = speech.spoken(block.text, heading = true)
                    if (text.isNotEmpty()) {
                        segments += Segment(b, 0, block.text.length, text.length)
                        spoken.append(text)
                        flush(PAUSE_AFTER_HEADING)
                    }
                    return@forEachIndexed
                }
                else -> Unit
            }
            var firstInBlock = true
            for (range in Sentences.split(block.text).flatMap { breakLong(block.text, it, maxChars) }) {
                val text = speech.spoken(block.text.substring(range.first, range.last + 1))
                if (text.isEmpty()) continue
                if (spoken.isNotEmpty() && spoken.length + text.length + 1 > maxChars) flush(if (firstInBlock) PAUSE_PARAGRAPH else PAUSE_SENTENCE)
                if (spoken.isNotEmpty()) spoken.append(if (firstInBlock) '\n' else ' ')
                spoken.append(text)
                segments += Segment(b, range.first, range.last + 1, text.length + if (firstInBlock) 6 else 0)
                firstInBlock = false
            }
            // Past this size a paragraph end is a good place to breathe, and keeps the first sound quick.
            if (spoken.length > maxChars * 0.55) flush(PAUSE_PARAGRAPH)
        }
        flush(PAUSE_CHAPTER)
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(pauseMs = PAUSE_CHAPTER)
        return out
    }

    private fun breakLong(text: String, range: IntRange, max: Int): List<IntRange> {
        if (range.last - range.first + 1 <= max) return listOf(range)
        val out = ArrayList<IntRange>()
        var start = range.first
        while (range.last - start + 1 > max) {
            val window = text.substring(start, start + max)
            val cut = listOf("; ", ": ", ", ", " ").firstNotNullOfOrNull { mark ->
                window.lastIndexOf(mark).takeIf { it > max / 3 }?.plus(mark.length)
            } ?: max
            out += start until start + cut
            start += cut
        }
        if (start <= range.last) out += start..range.last
        return out
    }

    const val PAUSE_SENTENCE = 120
    const val PAUSE_PARAGRAPH = 450
    const val PAUSE_BEFORE_HEADING = 900
    const val PAUSE_AFTER_HEADING = 800
    const val PAUSE_SCENE = 1300
    const val PAUSE_CHAPTER = 1600
}
