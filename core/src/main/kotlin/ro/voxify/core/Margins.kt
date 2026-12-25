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

    /** One crop for the whole book, so that the letters keep their size from page to page. */
    fun common(pages: List<Crop>): Crop {
        if (pages.isEmpty()) return Crop()
        fun edge(values: List<Float>) = values.sorted()[(values.size * 0.15f).toInt()]
        val air = 0.02f
        val crop = Crop(
            (edge(pages.map { it.left }) - air).coerceIn(0f, 0.3f), (edge(pages.map { it.top }) - air).coerceIn(0f, 0.3f),
            1 - (edge(pages.map { 1 - it.right }) - air).coerceIn(0f, 0.3f), 1 - (edge(pages.map { 1 - it.bottom }) - air).coerceIn(0f, 0.3f),
        )
        return if (crop.width > 0.96f && crop.height > 0.96f) Crop() else crop
    }

    /** The crop of one page: nothing printed on it is ever cut off. */
    fun of(common: Crop, content: Crop?): Crop = if (content == null) common else common + content
}
