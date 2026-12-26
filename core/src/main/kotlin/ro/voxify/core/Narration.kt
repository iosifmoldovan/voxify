package ro.voxify.core

import java.security.MessageDigest

object Sentences {
    private val abbreviations = setOf(
        "dl", "dna", "dra", "dr", "prof", "ing", "acad", "arh", "sf", "str", "bd", "ex", "cca", "lt", "col", "cpt", "mr", "op", "cit", "ed", "trad", "coord",
        "cf", "hr", "cr", "î", "d", "e", "n", "ș", "gen", "tel", "mrs", "ms", "st", "vs", "jr", "sr", "capt", "sgt", "rev", "hon", "messrs", "i", "g",
    )
    /** Only abbreviations in front of a number: "cap. 3", but "a dat din cap. Apoi…". */
    private val numbered = setOf(
        "nr", "no", "sec", "pag", "p", "pp", "cap", "vol", "art", "alin", "fig", "tab", "bl", "sc", "ap", "et", "ch",
        "ian", "feb", "febr", "mart", "apr", "iun", "iul", "aug", "sept", "oct", "nov", "dec", "jan", "mar", "sep",
        // Books of the Bible: "Rom. 8:28".
        "lev", "deut", "ps", "prov", "ier", "mat", "mt", "mc", "lc", "rom", "cor", "gal", "ef", "filip", "tes", "tim", "evr", "iac", "petr", "apoc",
    )
    /** Words that open a sentence far more often than they follow an initial. */
    private val openers = setOf(
        "a", "au", "am", "era", "erau", "este", "e", "în", "la", "pe", "cu", "din", "de", "după", "când", "nu", "dar", "și", "iar", "el", "ea", "ei", "se", "s",
        "apoi", "atunci", "acest", "această", "un", "o", "the", "he", "she", "it", "in", "on", "at", "his", "her", "but", "and", "when", "then", "they", "this", "after",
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
                    c == '.' && end == i + 1 && isAbbreviation(text, i, next) -> false
                    // "– Stai! – strigă el." is one sentence.
                    text[next] in "–—-" -> text.getOrNull(skipSpace(text, next + 1))?.isLowerCase() != true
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

    private fun isAbbreviation(text: String, dot: Int, next: Int): Boolean {
        var s = dot
        while (s > 0 && text[s - 1].isLetter()) s--
        val word = text.substring(s, dot)
        if (word.isEmpty()) return false
        // "I. L. Caragiale", but not "Carol I."
        if (word.length == 1 && word[0].isUpperCase()) return !followsRuler(text, s, next)
        val lower = word.lowercase()
        if (lower in numbered) return text[next].isDigit() || Numbers.roman(wordAt(text, next)) != null
        return lower in abbreviations
    }

    /** "Domnea Carol I. Era pace." ends a sentence; "Alexandru I. Cuza" does not. */
    private fun followsRuler(text: String, s: Int, next: Int): Boolean {
        if (s == 0 || text[s - 1] != ' ' || text[s] !in "IVX") return false
        var from = s - 1
        while (from > 0 && text[from - 1].isLetter()) from--
        val name = text.substring(from, s - 1)
        if (name !in Names.regnal) return false
        return name !in Names.given || wordAt(text, next).lowercase() in openers
    }

    private fun wordAt(text: String, from: Int): String {
        var to = from
        while (to < text.length && text[to].isLetter()) to++
        return text.substring(from, to)
    }

    private fun skipSpace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }
}

/** One sentence as it sits on the page, with the size of its share of the recorded chunk and the length of what is said for it. */
data class Segment(val block: Int, val start: Int, val end: Int, val weight: Int, val said: Int = weight)

/** How long the pieces sent to a voice are. A voice that takes its time to answer wants short ones. */
class ChunkSize(/** Never more than this in one piece. */ val max: Int, /** Sentences are gathered up to here; one sentence may be longer. */ val target: Int = max, /** The same for the first two pieces of a chapter. */ val opening: Int = 400, val sentencePause: Int = Narration.PAUSE_SENTENCE)

/** The unit that is sent to a voice and cached as one audio file. */
data class Chunk(val chapter: Int, val segments: List<Segment>, val spoken: String, val pauseMs: Int, /** The length of a finished recording. */ val audioMs: Long? = null) {
    private val totalWeight = segments.sumOf { it.weight }.coerceAtLeast(1)
    val start: Position get() = segments.first().let { Position(chapter, it.block, it.start) }

    /** What is said for each of [segments], with the silence that follows it inside the chunk. */
    fun parts(sentencePause: Int): List<Pair<String, Int>> {
        var at = 0
        return segments.map { s ->
            val end = (at + s.said).coerceAtMost(spoken.length)
            val text = spoken.substring(at.coerceAtMost(end), end)
            at = end + 1
            text to when (spoken.getOrNull(end)) { null -> 0; '\n' -> Narration.PAUSE_PARAGRAPH; else -> sentencePause }
        }
    }

    private val keys = HashMap<String, String>()

    /** Names the recording of this chunk made by [voice]. Kept, because the player asks for it several times a second. */
    @Synchronized
    fun key(voice: String): String = keys.getOrPut(voice) {
        MessageDigest.getInstance("SHA-1").digest("$voice|$pauseMs|$spoken".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun estimatedMs(charsPerSecond: Float = CHARS_PER_SECOND): Long = audioMs ?: (spoken.length / charsPerSecond * 1000).toLong() + pauseMs

    fun segmentAt(fraction: Float): Segment {
        val target = fraction.coerceIn(0f, 1f) * totalWeight
        var sum = 0
        for (s in segments) {
            sum += s.weight
            if (target < sum) return s
        }
        return segments.last()
    }

    /** The sentence that [position] lies in, or the next one; -1 past the end. */
    fun indexOf(position: Position): Int = segments.indexOfFirst { position.block < it.block || (position.block == it.block && position.offset < it.end) }

    fun fractionOf(position: Position): Float = segments.take(indexOf(position).coerceAtLeast(0)).sumOf { it.weight }.toFloat() / totalWeight

    companion object {
        const val CHARS_PER_SECOND = 14.5f
    }
}

object Narration {
    /** A recorded chapter, in steps of five seconds that take the part of sentences: the place is kept to the step. */
    fun recording(chapter: Int, durationMs: Long): List<Chunk> {
        val end = durationMs.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        val segments = (0 until end step STEP_MS).map { Segment(0, it, minOf(it + STEP_MS, end), minOf(STEP_MS, end - it)) }
        return listOf(Chunk(chapter, segments, "", 0, durationMs))
    }

    /** No chunk says more than [maxChars] characters, because voices refuse longer requests. */
    fun chunks(content: BookContent, chapter: Int, maxChars: Int, words: Map<String, String> = emptyMap()): List<Chunk> = chunks(content, chapter, ChunkSize(maxChars), words)

    fun chunks(content: BookContent, chapter: Int, size: ChunkSize, words: Map<String, String> = emptyMap()): List<Chunk> {
        val maxChars = size.max
        val blocks = content.chapters[chapter].blocks
        val speech = SpeechText(content.lang, words)
        val out = ArrayList<Chunk>()
        var segments = ArrayList<Segment>()
        val spoken = StringBuilder()
        // A long passage has a better melody but takes longer to make, so a chapter opens with short ones.
        fun limit() = if (out.size < 2) minOf(size.target, size.opening) else size.target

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
                    val whole = listOf(block.text.indices)
                    // Badly made books put whole paragraphs inside heading tags.
                    val parts = if (block.text.length <= maxChars) whole else Sentences.split(block.text)
                    for ((range, text) in parts.flatMap { speakable(speech, block.text, it, maxChars, heading = true) }) {
                        if (spoken.isNotEmpty() && spoken.length + text.length + 1 > maxChars) flush(size.sentencePause)
                        if (spoken.isNotEmpty()) spoken.append(' ')
                        spoken.append(text)
                        segments += Segment(b, range.first, range.last + 1, text.length)
                    }
                    flush(PAUSE_AFTER_HEADING)
                    return@forEachIndexed
                }
                else -> Unit
            }
            var firstInBlock = true
            for ((range, text) in Sentences.split(block.text).mapNotNull { r -> (maxOf(r.first, block.opening)..r.last).takeIf { !it.isEmpty() } }.flatMap { speakable(speech, block.text, it, maxChars) }) {
                if (spoken.isNotEmpty() && spoken.length + text.length + 1 > limit()) flush(if (firstInBlock) PAUSE_PARAGRAPH else size.sentencePause)
                if (spoken.isNotEmpty()) spoken.append(if (firstInBlock) '\n' else ' ')
                spoken.append(text)
                segments += Segment(b, range.first, range.last + 1, text.length + if (firstInBlock) 6 else 0, text.length)
                firstInBlock = false
            }
            // Past this size a paragraph end is a good place to breathe, and keeps the first sound quick.
            if (spoken.length > limit() * 0.55) flush(PAUSE_PARAGRAPH)
        }
        flush(PAUSE_CHAPTER)
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(pauseMs = PAUSE_CHAPTER)
        return out
    }

    /** Cuts [range] until every piece fits, also after "12 km" has grown into "doisprezece kilometri". */
    private fun speakable(speech: SpeechText, text: String, range: IntRange, max: Int, heading: Boolean = false, limit: Int = max): List<Pair<IntRange, String>> =
        breakLong(text, range, limit).flatMap { piece ->
            // Only the end of a heading gets a full stop of its own.
            val closes = piece.last == range.last || text[piece.last] in ".!?…"
            val spoken = speech.spoken(text.substring(piece.first, piece.last + 1), heading && closes)
            val length = piece.last - piece.first + 1
            when {
                spoken.isEmpty() -> emptyList()
                spoken.length <= max || length == 1 -> listOf(piece to spoken.take(max))
                else -> speakable(speech, text, piece, max, heading && closes, (minOf(limit, length) / 2).coerceAtLeast(1))
            }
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

    private const val STEP_MS = 5_000
    const val PAUSE_SENTENCE = 120
    const val PAUSE_PARAGRAPH = 450
    const val PAUSE_BEFORE_HEADING = 900
    const val PAUSE_AFTER_HEADING = 800
    const val PAUSE_SCENE = 1300
    const val PAUSE_CHAPTER = 1600
}
