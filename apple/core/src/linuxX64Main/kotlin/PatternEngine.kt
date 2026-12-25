package ro.voxify.core

/** Only for the tests on the build server. */
internal actual fun patternEngine(pattern: String, ignoreCase: Boolean): PatternEngine = object : PatternEngine {
    private val regex = if (ignoreCase) kotlin.text.Regex(pattern, RegexOption.IGNORE_CASE) else kotlin.text.Regex(pattern)
    private fun parts(m: MatchResult) = m.groups.flatMap { g -> listOf(g?.range?.first ?: -1, g?.range?.let { it.last + 1 } ?: -1) }.toIntArray()
    override fun all(text: String, from: Int) = if (from > text.length) emptyList() else regex.findAll(text, from).map(::parts).toList()
    override fun first(text: String, from: Int) = if (from > text.length) null else regex.find(text, from)?.let(::parts)
}
