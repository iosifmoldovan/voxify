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

    internal fun found(text: String, at: Position, end: Int): Found {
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

/** A passage found in one of many books, with the page printed on it or the title of its chapter. */
data class ShelfPassage(val found: Found, val place: String)

/** The text of a book as one line for each paragraph, so that a whole library can be looked through without opening every book. */
object ShelfText {
    fun write(content: BookContent): String = buildString {
        val pages = PrintedPages(content)
        content.chapters.forEachIndexed { c, chapter ->
            chapter.blocks.forEachIndexed { b, block ->
                if (!block.isVisible || block.text.isBlank()) return@forEachIndexed
                val place = block.page?.let { "p. ${pages.label(it)}" } ?: chapter.title
                append(c).append('\t').append(b).append('\t').append(place.replace('\t', ' ').replace('\n', ' ')).append('\t').append(block.text.replace('\n', ' ').replace('\r', ' ')).append('\n')
            }
        }
    }

    /** What to look for, or null when there is too little of it. */
    fun wanted(query: String): String? = squeeze(query).map(::fold).joinToString("").takeIf { it.length >= 3 }

    fun holds(text: String, wanted: String) = wanted.isNotEmpty() && indexOf(text, wanted, 0) >= 0

    /** The part of a note around the words looked for. */
    fun around(text: String, wanted: String): Found {
        val i = if (wanted.isEmpty()) -1 else indexOf(text, wanted, 0)
        return if (i < 0) Found(Position(), 0, text.take(160), IntRange.EMPTY) else BookSearch.found(text, Position(0, 0, i), i + wanted.length)
    }

    /** The first [limit] passages of a book with [wanted] in them, one for each paragraph, and how many there are in all. */
    fun find(lines: Sequence<String>, wanted: String, limit: Int): Pair<List<ShelfPassage>, Int> {
        val out = ArrayList<ShelfPassage>()
        var all = 0
        for (line in lines) {
            val c = line.indexOf('\t'); val b = line.indexOf('\t', c + 1); val p = line.indexOf('\t', b + 1)
            if (p < 0) continue
            val i = indexOf(line, wanted, p + 1)
            if (i < 0) continue
            all++
            if (out.size < limit) {
                val text = line.substring(p + 1)
                val at = Position(line.substring(0, c).toInt(), line.substring(c + 1, b).toInt(), i - p - 1)
                out += ShelfPassage(BookSearch.found(text, at, at.offset + wanted.length), line.substring(b + 1, p))
            }
        }
        return out to all
    }

    /** Letters are compared one by one, because making a second copy of every book takes longer than looking. */
    private fun indexOf(line: String, wanted: String, from: Int): Int {
        val first = wanted[0]
        for (i in from..line.length - wanted.length) {
            if (fold(line[i]) != first) continue
            var n = 1
            while (n < wanted.length && fold(line[i + n]) == wanted[n]) n++
            if (n == wanted.length) return i
        }
        return -1
    }
}
