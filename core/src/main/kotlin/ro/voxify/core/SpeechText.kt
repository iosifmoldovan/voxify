package ro.voxify.core

private const val EDGE = "(?:(?<=[\\p{L}\\p{N}_])(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])(?=[\\p{L}\\p{N}_]))"

/** `\b` treats "î" as a letter on Android but not on a desktop JVM, so word edges are spelled out. */
internal fun wordRegex(pattern: String, ignoreCase: Boolean = false): Regex {
    val explicit = pattern.replace("\\b", EDGE)
    return if (ignoreCase) Regex(explicit, RegexOption.IGNORE_CASE) else Regex(explicit)
}

/** [gate] is a cheap test for something the pattern cannot match without; most sentences never reach the regex. */
internal class Rule(pattern: String, val gate: (String) -> Boolean, ignoreCase: Boolean = false, val replace: (MatchResult) -> String) {
    private val regex = wordRegex(pattern, ignoreCase)

    fun apply(s: String) = if (gate(s)) regex.replace(s, replace) else s

    companion object {
        val always = { _: String -> true }
        val digits = { s: String -> s.any { it in '0'..'9' } }
        val numerals = { s: String -> s.any { it in "IVXLCDM" } }
        /** A full stop that does not just end the sentence. */
        val innerDot = { s: String -> s.indexOf('.') in 0 until s.length - 1 }
        fun has(chars: String) = { s: String -> s.any { it in chars } }
        fun contains(vararg parts: String) = { s: String -> parts.any { it in s } }
    }
}

/** Rewrites printed text the way a narrator would say it. */
class SpeechText(private val lang: Lang, words: Map<String, String> = emptyMap()) {
    /** The reader's own pronunciations, such as "Yahweh" said "Iahve". Longer entries win over the words inside them. */
    private val own = words.entries.filter { it.key.isNotBlank() }.associate { Language.fixDiacritics(it.key.trim()).lowercase() to it.value.trim() }
    private val ownWords = if (own.isEmpty()) null
    else Regex("(?<![\\p{L}\\p{N}_])(?:${own.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)

    fun spoken(raw: String, heading: Boolean = false): String {
        var s = Language.fixDiacritics(raw)
        if (ownWords != null) s = ownWords.replace(s) { own[it.value.lowercase()] ?: it.value }
        if (heading) s = headingNumber(headingCase(s))
        for (rule in common) s = rule.apply(s)
        for (rule in if (lang == Lang.RO) RomanianSpeech.rules else EnglishSpeech.rules) s = rule.apply(s)
        for (rule in cleanup) s = rule.apply(s)
        s = s.trim()
        if (s.none { it.isLetterOrDigit() }) return ""
        if (heading && s.last() !in ".!?…:") s += "."
        return s
    }

    /** Voices spell out all-caps words, so shouted headings are lowered first. */
    private fun headingCase(s: String): String {
        val letters = s.filter { it.isLetter() }
        if (letters.length < 4 || letters.any { it.isLowerCase() }) return s
        var first = true
        return s.split(' ').joinToString(" ") { word ->
            val bare = word.trim { !it.isLetterOrDigit() }
            val lowered = when {
                // "MI", "DI" and "MIX" are valid numerals too, but in a title they are words.
                Numbers.roman(bare) != null && (bare.all { it in "IVX" } || (bare.length > 2 && bare[0] in "XL")) -> word
                first -> word.lowercase().replaceFirstChar { it.titlecase() }
                else -> word.lowercase()
            }
            first = word.lastOrNull() in setOf('.', '!', '?', ':')
            lowered
        }
    }

    /** "IV" and "IV. Drumul" open with a number; "I. L. Caragiale" does not. */
    private fun headingNumber(s: String): String {
        val end = s.indexOfFirst { it !in "IVXL" }.let { if (it < 0) s.length else it }
        val n = Numbers.roman(s.substring(0, end))?.takeIf { it != 50 } ?: return s
        val rest = s.substring(end)
        val name = rest.trimStart('.', ' ')
        val initials = name.length > 1 && name[0].isUpperCase() && name[1] == '.'
        if (rest.isNotEmpty() && rest[0] !in ".:)" || initials) return s
        return (if (lang == Lang.RO) Numbers.ro(n) else Numbers.en(n)).replaceFirstChar { it.titlecase() } + rest.replaceFirst(')', '.')
    }

    private companion object {
        // Built once: compiling these takes longer than reading a chapter through them.
        val common = listOf(
            Rule("\u00AD|\u200B|\uFEFF", Rule.has("\u00AD\u200B\uFEFF")) { "" },
            Rule("[\u00A0\u2009\u202F]", Rule.has("\u00A0\u2009\u202F")) { " " },
            Rule("[\u2010\u2011]", Rule.has("\u2010\u2011")) { "-" },
            Rule("(?:https?://|www\\.)\\S+", Rule.contains("://", "www.")) { m -> m.value.takeLastWhile { it in ".,;:!?)]”\"»’" } },
            // Emphasis in plain text files: "_the_ woman".
            Rule("(?<![\\p{L}\\p{N}])_+|_+(?![\\p{L}\\p{N}])", Rule.has("_")) { "" },
            Rule("\\[\\s*(?:\\.{3}|…)\\s*\\]", Rule.has("[")) { "…" },
            Rule("\\.(?:\\s\\.){2,}", Rule.contains(". .")) { "…" },
            Rule("\\[\\d{1,3}(?:\\s*[,;–-]\\s*\\d{1,3})*\\]", Rule.has("[")) { "" },
            // A note number stuck to a word or to the end of a sentence: "război.12 Apoi", "război12 și".
            Rule("(\\p{L}+)([.!?,;]?[”\"»)]?)(\\d{1,3})(?=[\\s,.;:!?)”»]|$)", Rule.digits) { m ->
                val (word, stop) = m.destructured
                if (isNoteAfter(word, stop)) word + stop else m.value
            },
            Rule("(?<=\\p{Ll}{3}[.!?,;]?[”\"»)]?)[¹²³⁰⁴⁵⁶⁷⁸⁹]+", Rule.has("¹²³⁰⁴⁵⁶⁷⁸⁹")) { "" },
            // Author-year citations: "(Popescu, 2004, p. 12; Ionescu 1998)".
            Rule("\\s*\\((?:(?:vezi|cf\\.|see|apud)\\s+)?\\p{Lu}[^()]{1,120}?,?\\s(?:1[5-9]|20)\\d{2}[a-z]?(?:\\s*[,:;][^()]{0,120})?\\)", Rule.has("(")) { m ->
                if (isCitation(m.value)) "" else m.value
            },
            Rule("^\\s*(?:[–—-]+\\s+|[–—]+(?=[\\p{L}„“\"«])|-+(?=[\\p{Lu}„“\"«]))", Rule.has("–—-")) { "" },
            Rule("^\\s*[•▪◦·*]\\s+", Rule.has("•▪◦·*")) { "" },
            Rule("\\b([IVXLC]+|\\d+)\\s+[–—-]\\s+(?=(?:[IVXLC]+|\\d+)\\b)", Rule.has("–—-")) { "${it.groupValues[1]}–" },
            Rule("\\s+[–—]\\s*,", Rule.has("–—")) { "," },
            Rule("(?<=[.!?…,;:])\\s+[–—]\\s+", Rule.has("–—")) { " " },
            Rule("\\s+[–—]\\s+|\\s+[–—](?=\\p{L})|(?<=\\p{L})[–—]\\s+", Rule.has("–—")) { ", " },
            Rule("(?<=\\p{L})\\s+-\\s+(?=\\p{L})", Rule.contains(" - ")) { ", " },
            Rule("(?<=\\p{L})—(?=[\\p{L}\\d])|(?<=\\d)—(?=\\p{L})", Rule.has("—")) { ", " },
        )

        val cleanup = listOf(
            Rule("\\(\\s*\\)", Rule.has("(")) { "" },
            Rule("\\s+\\)", Rule.has(")")) { ")" },
            Rule("\\.{4,}", Rule.contains("....")) { "…" },
            Rule("\\s+([,.;:!?…])", Rule.always) { it.groupValues[1] },
            Rule(",\\s*,", Rule.has(",")) { "," },
            // What is left where a web address stood: "visit: www.gutenberg.org."
            Rule("(?<=\\p{L})[:,;]\\.(?=\\s|$)", Rule.contains(":.", ",.", ";.")) { "." },
            Rule("[ \\t\\r\\n]+", Rule.always) { " " },
        )

        /** Words that a number belongs to even when the space between them was lost. */
        val numbered = setOf(
            "nr", "no", "pag", "pp", "art", "alin", "fig", "tab", "cap", "vol", "sec", "bl", "sc", "ap", "et", "str", "tel", "ch", "ed", "op",
            "covid", "pagina", "capitolul", "etajul", "numărul", "volumul", "partea", "page", "chapter", "part", "number", "section",
        )

        fun isNoteAfter(word: String, stop: String): Boolean = when {
            word.lowercase() in numbered -> false
            stop.isNotEmpty() -> word.length > 1
            // "Airbus320" may well be a name; an ordinary word with a number stuck to it is not.
            else -> word.length > 3 && word.all { it.isLowerCase() }
        }

        fun startsWithYear(s: String) =
            s.length >= 4 && s.take(4).all { it in '0'..'9' } && (s[0] == '1' && s[1] in '5'..'9' || s.startsWith("20"))

        val scholarly = setOf("al.", "al.,", "&", "apud", "cf.", "vezi", "see")
        val connectors = scholarly + setOf("și", "and", "et", "de", "von", "van")

        /** Asks for more than a name and a year: "(Paris, 1848)" is part of the story. */
        fun isCitation(s: String): Boolean {
            val words = s.trim().trim('(', ')').split(' ', '\n').filter { it.isNotEmpty() }
            // A dated aside such as "(Mama a plecat în 1989)" has lowercase verbs before the year; citations do not.
            val beforeYear = words.takeWhile { !startsWithYear(it) }
            val afterYear = words.drop(beforeYear.size + 1)
            return beforeYear.isNotEmpty() && beforeYear.all { it in connectors || it.first().isUpperCase() } && (
                beforeYear.any { it in scholarly } ||
                    words.getOrNull(beforeYear.size)?.contains(':') == true ||
                    afterYear.any { it == "p." || it == "pp." || startsWithYear(it) }
                )
        }
    }
}

/** First names that are followed by a ruler's number. */
internal object Names {
    /** Also ordinary first names, so an "I." after them is usually an initial. */
    val given = setOf(
        "Mihai", "Petru", "Ștefan", "Alexandru", "Nicolae", "Iosif", "Filip", "Charles", "Henry", "Elizabeth", "George", "Edward", "William", "James", "Philip",
        "Alexander", "Richard", "Peter", "Nicholas", "Francis", "Paul", "John", "Joseph", "Victor", "Albert", "Robert", "David", "Catherine", "Mary", "Frederick",
    )
    val regnal = given + setOf(
        "Carol", "Ferdinand", "Napoleon", "Francisc", "Wilhelm", "Henric", "Frederic", "Ludovic", "Elisabeta", "Ecaterina", "Louis", "Pius", "Leopold",
    )
}

/** Letters such as "Anexa C" are labels, not a hundred. */
internal fun numeral(s: String): Int? = if (s.length == 1 && s[0] in "CDLM") null else Numbers.roman(s)
