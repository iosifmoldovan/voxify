package ro.voxify.core

/** Finds a pattern in a text. Every find is its start and end, and those of its groups (-1 for a group that is not there). */
internal interface PatternEngine {
    fun all(text: String, from: Int): List<IntArray>
    fun first(text: String, from: Int): IntArray?
}
internal expect fun patternEngine(pattern: String, ignoreCase: Boolean): PatternEngine

/**
 * Stands before Kotlin's own class of this name in the files of the core. The patterns of Kotlin are read by Kotlin code outside
 * Android, and take seconds for a chapter; the engine of the system takes a small part of that.
 */
class Regex(private val pattern: String, private val options: Set<RegexOption> = emptySet()) {
    constructor(pattern: String, option: RegexOption) : this(pattern, setOf(option))
    private val engine by lazy { patternEngine(pattern, RegexOption.IGNORE_CASE in options) }
    private val whole by lazy { patternEngine("\\A(?:$pattern)\\z", RegexOption.IGNORE_CASE in options) }

    fun find(text: CharSequence, startIndex: Int = 0): MatchResult? = text.toString().let { t -> engine.first(t, startIndex)?.let { Found(t, it) } }
    fun findAll(text: CharSequence, startIndex: Int = 0): Sequence<MatchResult> = text.toString().let { t -> engine.all(t, startIndex).asSequence().map { Found(t, it) } }
    fun containsMatchIn(text: CharSequence) = engine.first(text.toString(), 0) != null
    fun matchEntire(text: CharSequence): MatchResult? = text.toString().let { t -> whole.first(t, 0)?.let { Found(t, it) } }
    infix fun matches(text: CharSequence) = whole.first(text.toString(), 0) != null

    fun replace(text: CharSequence, transform: (MatchResult) -> CharSequence): String {
        val t = text.toString()
        val all = engine.all(t, 0)
        if (all.isEmpty()) return t
        val out = StringBuilder(t.length)
        var at = 0
        for (m in all) { out.append(t, at, m[0]).append(transform(Found(t, m))); at = m[1] }
        return out.append(t, at, t.length).toString()
    }
    fun replace(text: CharSequence, replacement: String) = replace(text) { expand(replacement, it) }
    fun replaceFirst(text: CharSequence, replacement: String): String = find(text)?.let { text.substring(0, it.range.first) + expand(replacement, it) + text.substring(it.range.last + 1) } ?: text.toString()
    fun split(text: CharSequence, limit: Int = 0): List<String> {
        val out = ArrayList<String>()
        var at = 0
        for (m in findAll(text)) { if (limit > 0 && out.size == limit - 1) break; out += text.substring(at, m.range.first); at = m.range.last + 1 }
        return out.apply { add(text.substring(at)) }
    }

    /** "$1" is the first group, and what follows a backslash is meant as it is. */
    private fun expand(s: String, m: MatchResult): String {
        if ('$' !in s && '\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) when {
            s[i] == '\\' && i + 1 < s.length -> { out.append(s[i + 1]); i += 2 }
            s[i] == '$' && s.getOrNull(i + 1)?.isDigit() == true -> { out.append(m.groupValues[s[i + 1] - '0']); i += 2 }
            else -> out.append(s[i++])
        }
        return out.toString()
    }

    override fun toString() = pattern

    private inner class Found(private val text: String, private val at: IntArray) : MatchResult {
        private fun part(n: Int) = if (at[2 * n] < 0) null else text.substring(at[2 * n], at[2 * n + 1])
        override val range get() = at[0] until at[1]
        override val value get() = part(0)!!
        override val groupValues: List<String> by lazy { List(at.size / 2) { part(it).orEmpty() } }
        override val groups: MatchGroupCollection = object : AbstractCollection<MatchGroup?>(), MatchGroupCollection {
            override val size get() = at.size / 2
            override fun get(index: Int) = part(index)?.let { MatchGroup(it, at[2 * index] until at[2 * index + 1]) }
            override fun iterator(): Iterator<MatchGroup?> = indices.asSequence().map { get(it) }.iterator()
        }
        override fun next(): MatchResult? = (if (at[1] > at[0]) at[1] else at[1] + 1).takeIf { it <= text.length }?.let { from -> engine.first(text, from)?.let { Found(text, it) } }
    }

    companion object { fun escape(s: String) = buildString { for (c in s) { if (c in "\\^$.|?*+()[]{}#&~- ") append('\\'); append(c) } } }
}

internal fun String.replace(regex: Regex, replacement: String) = regex.replace(this, replacement)
internal fun String.replace(regex: Regex, transform: (MatchResult) -> CharSequence) = regex.replace(this, transform)
internal fun CharSequence.split(regex: Regex, limit: Int = 0) = regex.split(this, limit)
internal fun CharSequence.contains(regex: Regex) = regex.containsMatchIn(this)
internal infix fun CharSequence.matches(regex: Regex) = regex.matches(this)
internal fun String.toRegex() = Regex(this)
