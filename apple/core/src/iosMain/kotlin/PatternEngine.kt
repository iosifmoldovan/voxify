@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package ro.voxify.core

import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.useContents
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMatchingWithTransparentBounds
import platform.Foundation.NSMatchingWithoutAnchoringBounds
import platform.Foundation.NSRegularExpression
import platform.Foundation.NSRegularExpressionCaseInsensitive
import platform.Foundation.NSTextCheckingResult
import platform.Foundation.firstMatchInString
import platform.Foundation.matchesInString
import platform.Foundation.numberOfRanges
import platform.Foundation.rangeAtIndex

internal actual fun patternEngine(pattern: String, ignoreCase: Boolean): PatternEngine = object : PatternEngine {
    private val regex = NSRegularExpression.regularExpressionWithPattern(pattern, if (ignoreCase) NSRegularExpressionCaseInsensitive else 0u, null) ?: throw IllegalArgumentException("Not a pattern: $pattern")
    // What stands before the place where the search starts still counts for the pattern.
    private val seeing = NSMatchingWithTransparentBounds or NSMatchingWithoutAnchoringBounds

    override fun all(text: String, from: Int): List<IntArray> = if (from > text.length) emptyList() else autoreleasepool {
        regex.matchesInString(text, seeing, NSMakeRange(from.toULong(), (text.length - from).toULong())).map { parts(it as NSTextCheckingResult) }
    }
    override fun first(text: String, from: Int): IntArray? = if (from > text.length) null else autoreleasepool {
        regex.firstMatchInString(text, seeing, NSMakeRange(from.toULong(), (text.length - from).toULong()))?.let(::parts)
    }
    private fun parts(m: NSTextCheckingResult): IntArray {
        val out = IntArray(m.numberOfRanges.toInt() * 2)
        for (n in 0 until out.size / 2) m.rangeAtIndex(n.toULong()).useContents { if (location > Int.MAX_VALUE.toULong()) { out[2 * n] = -1; out[2 * n + 1] = -1 } else { out[2 * n] = location.toInt(); out[2 * n + 1] = (location + length).toInt() } }
        return out
    }
}
