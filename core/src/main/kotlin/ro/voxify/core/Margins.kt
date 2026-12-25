package ro.voxify.core

import kotlin.math.abs

/** The part of a page that is shown; all edges are fractions of the page. */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width get() = right - left
    val height get() = bottom - top
    operator fun plus(o: Crop) = Crop(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
}

/** Finds the white edges of printed pages, so that the text can be larger on a small screen. */
object Margins {
    /** The part of a page of [pixels] (ARGB) that has something on it, or null for an empty page. */
    fun content(pixels: IntArray, width: Int, height: Int): Crop? {
        fun light(p: Int) = ((p shr 16 and 0xff) * 3 + (p shr 8 and 0xff) * 6 + (p and 0xff)) / 10
        // The paper of a scan is grey or yellow: whatever is most common is paper.
        val counts = IntArray(256)
        pixels.forEach { counts[light(it)]++ }
        val paper = (128..255).maxBy { counts[it] }
        fun ink(x: Int, y: Int) = abs(light(pixels[y * width + x]) - paper) > 60
        val columns = IntArray(width); val rows = IntArray(height)
        for (y in 0 until height) for (x in 0 until width) if (ink(x, y)) { columns[x]++; rows[y]++ }
        // A speck of dust is not text.
        val l = columns.indexOfFirst { it >= 2 }; val r = columns.indexOfLast { it >= 2 }
        val t = rows.indexOfFirst { it >= 2 }; val b = rows.indexOfLast { it >= 2 }
        if (l < 0 || t < 0) return null
        return Crop(l.toFloat() / width, t.toFloat() / height, (r + 1f) / width, (b + 1f) / height)
    }

    /**
     * One size for the whole book, so that the letters keep theirs from page to page. Printed books leave more white on the side
     * where they are bound, right on one page and left on the next, so each of the two kinds of pages is centred on its own text.
     */
    fun common(pages: Map<Int, Crop>): Trim {
        if (pages.isEmpty()) return Trim()
        // A few pages with something in the margin do not decide for the others.
        fun edge(values: List<Float>) = values.sorted()[(values.size * 0.15f).toInt()]
        val top = (edge(pages.values.map { it.top }) - AIR).coerceIn(0f, 0.3f)
        val bottom = 1 - (edge(pages.values.map { 1 - it.bottom }) - AIR).coerceIn(0f, 0.3f)
        val kinds = List(2) { kind -> pages.filterKeys { it % 2 == kind }.values.takeIf { it.size > 1 } ?: pages.values }
        val sides = kinds.map { k -> (edge(k.map { it.left }) - AIR).coerceIn(0f, 0.3f) to 1 - (edge(k.map { 1 - it.right }) - AIR).coerceIn(0f, 0.3f) }
        val width = sides.maxOf { (l, r) -> r - l }
        if (width > 0.96f && bottom - top > 0.96f) return Trim()
        val (even, odd) = sides.map { (l, r) -> ((l + r - width) / 2).coerceIn(0f, 1 - width).let { Crop(it, top, it + width, bottom) } }
        return Trim(even, odd)
    }

    /** The crop of one page: nothing printed on it is ever cut off, and what is added is added on both sides. */
    fun of(trim: Trim, page: Int, content: Crop?): Crop {
        val c = trim.of(page)
        if (content == null) return c
        val more = maxOf(c.left - content.left, content.right - c.right, 0f)
        return Crop((c.left - more).coerceAtLeast(0f), minOf(c.top, content.top), (c.right + more).coerceAtMost(1f), maxOf(c.bottom, content.bottom))
    }

    private const val AIR = 0.02f
}

/** What is shown of the pages of a book, counted from zero: the even ones and the odd ones. */
data class Trim(val even: Crop = Crop(), val odd: Crop = Crop()) { fun of(page: Int) = if (page % 2 == 0) even else odd }
