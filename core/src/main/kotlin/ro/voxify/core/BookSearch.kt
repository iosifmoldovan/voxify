package ro.voxify.core

/** Where [snippet] comes from, and which part of it was looked for. */
data class Found(val at: Position, val end: Int, val snippet: String, val hit: IntRange)

object BookSearch {
    const val LIMIT = 200
    private const val AROUND = 60

    /** Places where [query] is written, in the order of the book. Accents and capitals do not matter. */
    fun find(content: BookContent, query: String, limit: Int = LIMIT): List<Found> {
        val wanted = squeeze(query).map(::fold).joinToString("")
        if (wanted.length < 2) return emptyList()
        val out = ArrayList<Found>()
        content.chapters.forEachIndexed { c, chapter ->
            chapter.blocks.forEachIndexed { b, block ->
                if (!block.isVisible) return@forEachIndexed
                val text = String(CharArray(block.text.length) { fold(block.text[it]) })
                var i = text.indexOf(wanted)
                while (i >= 0) {
                    out += found(block.text, Position(c, b, i), i + wanted.length)
                    if (out.size == limit) return out
                    i = text.indexOf(wanted, i + wanted.length)
                }
            }
        }
        return out
    }

    private fun found(text: String, at: Position, end: Int): Found {
        var from = (at.offset - AROUND).coerceAtLeast(0)
        var to = (end + AROUND).coerceAtMost(text.length)
        // Whole words at both ends.
        while (from in 1 until at.offset && !text[from - 1].isWhitespace()) from++
        while (to in end + 1 until text.length && !text[to].isWhitespace()) to--
        val before = if (from > 0) "…" else ""
        val shift = before.length - from
        return Found(at, end, before + text.substring(from, to).replace('\n', ' ') + if (to < text.length) "…" else "", at.offset + shift until end + shift)
    }
}
