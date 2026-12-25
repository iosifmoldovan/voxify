package ro.voxify.core

/** Keeps highlights and the reading place on their words when a paragraph is corrected. */
class TextEdit(private val before: String, private val after: String) {
    private val head = before.commonPrefixWith(after).length
    private val tail = before.commonSuffixWith(after).length.coerceAtMost(minOf(before.length, after.length) - head)

    /** Where [offset] in the old text is now. */
    fun moved(offset: Int): Int = when {
        offset <= head -> offset
        offset >= before.length - tail -> offset + after.length - before.length
        // Inside the words that changed: as far from their beginning as before, while they last.
        else -> offset.coerceAtMost(after.length - tail)
    }
}

/** Finds places again after a book was built anew with more text in it: the same words, or else the same page. */
class Relocation(private val before: BookContent, private val after: BookContent) {
    private val sameShape = before.chapters.map { it.blocks.size } == after.chapters.map { it.blocks.size }
    private val places = HashMap<String, ArrayList<Position>>()
    private val pages = ArrayList<Pair<Int, Position>>()

    init {
        after.chapters.forEachIndexed { c, chapter ->
            chapter.blocks.forEachIndexed { b, block ->
                if (block.text.isNotEmpty()) places.getOrPut(block.text) { ArrayList() } += Position(c, b)
                block.page?.let { pages += it to Position(c, b) }
            }
        }
    }

    /** The exact paragraph, or null when it is no longer there word for word. */
    fun exact(at: Position): Position? {
        val block = before.chapters.getOrNull(at.chapter)?.blocks?.getOrNull(at.block) ?: return null
        if (sameShape && after.chapters[at.chapter].blocks[at.block].text == block.text) return at
        val same = places[block.text] ?: return null
        // A line such as "* * *" is there many times; the one printed on the same page is meant.
        val nth = same.firstOrNull { p -> pages.any { it.second == p && it.first == block.page } } ?: same.first()
        return nth.copy(offset = at.offset)
    }

    fun near(at: Position): Position {
        if (sameShape) return at
        exact(at)?.let { return it }
        val page = before.chapters.getOrNull(at.chapter)?.blocks?.let { it.getOrNull(at.block) ?: it.lastOrNull() }?.page ?: 0
        return (pages.firstOrNull { it.first >= page } ?: pages.lastOrNull())?.second ?: Position()
    }
}
