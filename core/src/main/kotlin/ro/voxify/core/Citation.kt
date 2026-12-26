package ro.voxify.core

/** Tells where words come from: the author, the title, and the page as it is printed or else the chapter. */
object Citation {
    /** Fewer words than this are copied to look something up, not to quote. */
    private const val A_QUOTE = 4

    fun of(content: BookContent, quote: String, from: Position, to: Position = from): String {
        if (quote.split(Regex("\\s+")).count { it.isNotBlank() } < A_QUOTE) return quote
        val source = source(content, from, to)
        val (open, close) = if (content.lang == Lang.EN) "“" to "”" else "„" to "”"
        // Quotes already around the words are enough.
        val said = if (quote.first() in "„“\"«") quote else "$open$quote$close"
        return if (source.isEmpty()) quote else "$said\n— $source"
    }

    fun source(content: BookContent, from: Position, to: Position = from): String {
        val chapter = content.chapters.getOrNull(from.chapter)
        if (content.bible != null && chapter != null) {
            fun verse(at: Position) = content.chapters.getOrNull(at.chapter)?.blocks?.take(at.block + 1)?.lastOrNull { it.verse != null }?.verse
            val (a, b) = verse(from) to verse(to)
            return chapter.title + if (a == null) "" else if (b == null || b <= a) ":$a" else ":$a-$b"
        }
        val pages = PrintedPages(content)
        fun page(at: Position) = content.chapters.getOrNull(at.chapter)?.blocks?.getOrNull(at.block)?.page?.let(pages::label)
        val (a, b) = page(from) to page(to)
        val place = when {
            a == null -> chapter?.title?.trim().orEmpty()
            b != null && b != a -> "pp. $a-$b"
            else -> "p. $a"
        }
        return listOf(content.author.trim(), content.title.trim(), place).filter { it.isNotEmpty() }.joinToString(", ")
    }
}

/** The numbers printed on the pages, which seldom start with the first page of the file. */
class PrintedPages(content: BookContent) {
    /** How far the printed number is from the place of the page in the file, as most pages tell. */
    private val shift: Int?
    private val count: Int

    init {
        val shifts = ArrayList<Int>()
        var last = 0
        for (chapter in content.chapters) for (b in chapter.blocks) {
            val page = b.page ?: continue
            if (page > last) last = page
            if (b.skip == SkipReason.PAGE_NUMBER) b.text.trim().toIntOrNull()?.let { shifts += it - page }
        }
        count = last + 1
        shift = shifts.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 3 && it.value * 2 > shifts.size }?.key
    }

    /** What is printed on a page of the file, counted from zero. The pages before the numbers begin have only their place. */
    fun label(page: Int): Int = (page + (shift ?: 1)).takeIf { it > 0 } ?: (page + 1)
}
