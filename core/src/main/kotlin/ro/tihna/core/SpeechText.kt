package ro.tihna.core

private const val EDGE = "(?:(?<=[\\p{L}\\p{N}_])(?![\\p{L}\\p{N}_])|(?<![\\p{L}\\p{N}_])(?=[\\p{L}\\p{N}_]))"

/** `\b` treats "î" as a letter on Android but not on a desktop JVM, so word edges are spelled out. */
internal fun wordRegex(pattern: String, ignoreCase: Boolean = false): Regex {
    val explicit = pattern.replace("\\b", EDGE)
    return if (ignoreCase) Regex(explicit, RegexOption.IGNORE_CASE) else Regex(explicit)
}

/** Rewrites printed text the way a narrator would say it. */
class SpeechText(private val lang: Lang) {
    private class Rule(pattern: String, ignoreCase: Boolean = false, val replace: (MatchResult) -> String) {
        val regex = wordRegex(pattern, ignoreCase)
    }

    fun spoken(raw: String, heading: Boolean = false): String {
        var s = Language.fixDiacritics(raw)
        if (heading) s = headingCase(s)
        for (rule in common) s = rule.regex.replace(s, rule.replace)
        for (rule in if (lang == Lang.RO) romanian else english) s = rule.regex.replace(s, rule.replace)
        for (rule in cleanup) s = rule.regex.replace(s, rule.replace)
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
                Numbers.roman(bare) != null -> word
                first -> word.lowercase().replaceFirstChar { it.titlecase() }
                else -> word.lowercase()
            }
            first = word.lastOrNull() in setOf('.', '!', '?', ':')
            lowered
        }
    }

    private companion object {
        val regnal = setOf(
            "Carol", "Mihai", "Ferdinand", "Petru", "Ștefan", "Napoleon", "Alexandru", "Nicolae", "Francisc", "Iosif",
            "Wilhelm", "Henric", "Frederic", "Ludovic", "Elisabeta", "Ecaterina", "Filip", "Charles", "Henry", "Elizabeth",
            "George", "Edward", "William", "James", "Louis", "Philip",
        )
        val connectors = setOf("și", "and", "et", "al.", "al.,", "&", "apud", "cf.", "vezi", "see", "de", "von", "van")

        // Built once: compiling these takes longer than reading a chapter through them.
        val common = listOf(
            Rule("\u00AD|\u200B|\uFEFF") { "" },
            Rule("[\u00A0\u2009\u202F]") { " " },
            Rule("(?:https?://|www\\.)\\S+") { "" },
            Rule("\\[\\d{1,3}(?:\\s*[,;–-]\\s*\\d{1,3})*\\]") { "" },
            // A note number stuck to the end of a sentence: "război.12 Apoi".
            Rule("(?<=\\p{L}{2}[.!?,;”\"»])\\d{1,3}(?=\\s|$)") { "" },
            Rule("(?<=\\p{Ll}{3}[.!?]?)[¹²³⁰⁴⁵⁶⁷⁸⁹]+") { "" },
            // Author-year citations: "(Popescu, 2004, p. 12; Ionescu 1998)".
            Rule("\\s*\\((?:(?:vezi|cf\\.|see|apud)\\s+)?\\p{Lu}[^()]{1,120}?,?\\s(?:1[5-9]|20)\\d{2}[a-z]?(?:\\s*[,:;][^()]{0,120})?\\)") { m ->
                if (looksLikeCitation(m.value)) "" else m.value
            },
            Rule("^\\s*[–—-]+\\s+") { "" },
            Rule("^\\s*[•▪◦·*]\\s+") { "" },
            Rule("\\s+[–—]\\s*,") { "," },
            Rule("\\s+[–—]\\s+") { ", " },
            Rule("(?<=\\p{L})—(?=\\p{L})") { ", " },
        )

        val monthNames = listOf(
            "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
            "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
        )

        val feminineNouns =
            "ore|minute|secunde|zile|săptămâni|luni|cărți|pagini|persoane|femei|fete|case|părți|surse|tone|grade|sute|mii|milioane|miliarde|procente"

        val romanian by lazy { listOf(
            Rule("\\b(\\d{1,2})\\.(0?[1-9]|1[0-2])\\.((?:1[0-9]|20)\\d{2})\\b") { m ->
                "${m.groupValues[1].toInt()} ${monthNames[m.groupValues[2].toInt() - 1]} ${m.groupValues[3]}"
            },
            Rule("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b") { m ->
                val minutes = m.groupValues[2].toInt()
                m.groupValues[1].toInt().toString() + if (minutes == 0) "" else " și $minutes"
            },
            Rule("(?<![\\d.])\\d{1,3}(?:\\.\\d{3})+(?![\\d.]?\\d)") { it.value.replace(".", "") },
            Rule("(?<!\\d)(\\d+),(\\d{1,3})(?!\\d)") { "${it.groupValues[1]} virgulă ${it.groupValues[2]}" },
            Rule("(?<=\\d)\\s*[–-]\\s*(?=\\d)") { " până la " },
            Rule("(?<=\\d)\\s*%") { " la sută" },
            Rule("\\bî\\.\\s*(?:Hr|Cr)\\.") { "înainte de Hristos" },
            Rule("\\bd\\.\\s*(?:Hr|Cr)\\.") { "după Hristos" },
            Rule("\\bî\\.\\s*e\\.\\s*n\\.") { "înaintea erei noastre" },
            Rule("(?<!\\p{L}\\.)\\be\\.\\s*n\\.") { "era noastră" },
            Rule("\\ba\\s+(\\d{1,3})-a\\b") { "a ${Numbers.roOrdinal(it.groupValues[1].toInt(), true)}" },
            Rule("\\bal\\s+(\\d{1,3})-lea\\b") { "al ${Numbers.roOrdinal(it.groupValues[1].toInt(), false)}" },
            Rule("\\bal\\s+([IVXLCDM]+)\\s*-\\s*lea\\b") { m ->
                Numbers.roman(m.groupValues[1])?.let { "al ${Numbers.roOrdinal(it, false)}" } ?: m.value
            },
            Rule("\\ba\\s+([IVXLCDM]+)\\s*-\\s*a\\b") { m ->
                Numbers.roman(m.groupValues[1])?.let { "a ${Numbers.roOrdinal(it, true)}" } ?: m.value
            },
            Rule("\\bsec\\.\\s*(?=[IVXLCDM\\d])", ignoreCase = true) { "secolul " },
            Rule("\\bsecolele\\s+([IVXLCDM]+)\\s*(?:[–-]|și)\\s*([IVXLCDM]+)\\b", ignoreCase = true) { m ->
                val a = Numbers.roman(m.groupValues[1])
                val b = Numbers.roman(m.groupValues[2])
                if (a == null || b == null) m.value else "secolele ${Numbers.ro(a)} și ${Numbers.ro(b)}"
            },
            Rule("\\b(secolul|veacul|capitolul|volumul|titlul|tomul|actul|războiul mondial|cap\\.|vol\\.)\\s+([IVXLCDM]+)\\b", ignoreCase = true) { m ->
                Numbers.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${Numbers.ro(it)}" } ?: m.value
            },
            Rule("\\b(partea|cartea|scena|secțiunea|anexa)\\s+([IVXLCDM]+)\\b", ignoreCase = true) { m ->
                Numbers.roman(m.groupValues[2])?.let {
                    "${m.groupValues[1]} " + if (it == 1) "întâi" else Numbers.ro(it, true)
                } ?: m.value
            },
            // Rulers: "Carol I" is "întâi", "Ludovic XIV" keeps the plain number.
            Rule("\\b(\\p{Lu}\\p{Ll}{3,})\\s+(I|II|III|IV|VI{0,3}|IX|X[IVX]{0,4})(?=[\\s,.;:!?)”]|$)") { m ->
                when {
                    m.groupValues[1] in regnal && m.groupValues[2] == "I" -> "${m.groupValues[1]} întâi"
                    m.groupValues[2].length > 1 -> "${m.groupValues[1]} ${Numbers.ro(Numbers.roman(m.groupValues[2])!!)}"
                    else -> m.value
                }
            },
            Rule("(?<![\\d.,])(\\d{1,2})(?=\\s+(?:de\\s+)?(?:$feminineNouns)\\b)") { Numbers.ro(it.groupValues[1].toInt(), true) },
            Rule("\\bde ex\\.", ignoreCase = true) { "de exemplu" },
            Rule("\\bș\\.\\s*a\\.\\s*m\\.\\s*d\\.") { "și așa mai departe" },
            Rule("\\bș\\.\\s*a\\.") { "și altele" },
            Rule("\\betc\\.(?=\\s+\\p{Lu}|\\s*$)") { "et cetera." },
            Rule("\\betc\\.?") { "et cetera" },
            Rule("\\bdl\\.\\s", ignoreCase = true) { "domnul " },
            Rule("\\bd-l(ui)?\\b", ignoreCase = true) { if (it.groupValues[1].isEmpty()) "domnul" else "domnului" },
            Rule("\\bd-(?:na|ra)\\b", ignoreCase = true) { if (it.value.endsWith("na")) "doamna" else "domnișoara" },
            Rule("\\bdna\\.?\\s", ignoreCase = true) { "doamna " },
            Rule("\\b[Dd]r\\.\\s") { "doctor " },
            Rule("\\b[Pp]rof\\.\\s") { "profesor " },
            Rule("\\b[Ii]ng\\.\\s") { "inginer " },
            Rule("\\b[Aa]cad\\.\\s") { "academician " },
            Rule("\\b[Gg]en\\.\\s(?=\\p{Lu})") { "general " },
            Rule("\\b[Ss]f\\.\\s") { "sfântul " },
            Rule("\\b[Nn]r\\.\\s*(?=\\d)") { "numărul " },
            Rule("\\bpp?\\.\\s*(?=\\d)|\\bpag\\.\\s*(?=\\d)") { "pagina " },
            Rule("\\b[Cc]ap\\.\\s*(?=[\\dA-Za-z])") { "capitolul " },
            Rule("\\b[Vv]ol\\.\\s*(?=[\\dA-Za-z])") { "volumul " },
            Rule("\\b[Aa]rt\\.\\s*(?=\\d)") { "articolul " },
            Rule("\\b[Aa]lin\\.\\s*(?=[(\\d])") { "alineatul " },
            Rule("\\b[Ff]ig\\.\\s*(?=\\d)") { "figura " },
            Rule("\\b[Ss]tr\\.\\s(?=\\p{Lu})") { "strada " },
            Rule("\\b[Bb]d\\.\\s(?=\\p{Lu})|\\b[Bb]-dul\\s") { "bulevardul " },
            Rule("(?<=\\d)\\s*km/h\\b") { " de kilometri pe oră" },
            Rule("(?<=\\d)\\s*km\\b") { " kilometri" },
            Rule("(?<=\\d)\\s*kg\\b") { " kilograme" },
            Rule("(?<=\\d)\\s*cm\\b") { " centimetri" },
            Rule("(?<=\\d)\\s*mm\\b") { " milimetri" },
            Rule("(?<=\\d)\\s*m\\b(?!\\.)") { " metri" },
            Rule("(?<=\\d)\\s*°\\s*C\\b") { " grade Celsius" },
            Rule("(?<=\\d)\\s*€|€\\s*(\\d[\\d ]*)") { if (it.groupValues[1].isEmpty()) " euro" else it.groupValues[1].trim() + " euro" },
            Rule("\\$\\s*(\\d+)|(?<=\\d)\\s*\\$") { if (it.groupValues[1].isEmpty()) " dolari" else it.groupValues[1] + " dolari" },
            Rule("(?<=\\d)\\s*RON\\b") { " lei" },
            Rule("\\s&\\s") { " și " },
            Rule("§\\s*") { "paragraful " },
        ) }

        val english by lazy { listOf(
            Rule("(?<=\\d),(?=\\d{3}\\b)") { "" },
            Rule("(?<=\\d)\\s*[–-]\\s*(?=\\d)") { " to " },
            Rule("(?<=\\d)\\s*%") { " percent" },
            Rule("\\b(chapter|part|book|volume|act|scene|section|vol\\.|ch\\.|world war)\\s+([IVXLCDM]+)\\b", ignoreCase = true) { m ->
                Numbers.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${Numbers.en(it)}" } ?: m.value
            },
            Rule("\\b(\\p{Lu}\\p{Ll}{3,})\\s+(II|III|IV|VI{0,3}|IX|X[IVX]{0,4})(?=[\\s,.;:!?)”]|$)") { m ->
                if (m.groupValues[2].length < 2 && m.groupValues[1] !in regnal) m.value
                else "${m.groupValues[1]} the ${Numbers.enOrdinal(Numbers.roman(m.groupValues[2])!!)}"
            },
            Rule("\\be\\.\\s*g\\.,?") { "for example," },
            Rule("\\bi\\.\\s*e\\.,?") { "that is," },
            Rule("\\betc\\.(?=\\s+\\p{Lu}|\\s*$)") { "et cetera." },
            Rule("\\betc\\.") { "et cetera" },
            Rule("\\bvs\\.") { "versus" },
            Rule("\\bMr\\.") { "Mister" },
            Rule("\\bMrs\\.") { "Missus" },
            Rule("\\bMs\\.") { "Miz" },
            Rule("\\bDr\\.(?=\\s+\\p{Lu})") { "Doctor" },
            Rule("\\bProf\\.") { "Professor" },
            Rule("\\bSt\\.(?=\\s+\\p{Lu})") { "Saint" },
            Rule("\\bNo\\.\\s*(?=\\d)") { "number " },
            Rule("\\bpp?\\.\\s*(?=\\d)") { "page " },
            Rule("\\b[Ff]ig\\.\\s*(?=\\d)") { "figure " },
            Rule("\\b[Vv]ol\\.\\s*(?=\\w)") { "volume " },
            Rule("\\b[Cc]h\\.\\s*(?=\\w)") { "chapter " },
            Rule("(?<=\\d)\\s*km\\b") { " kilometers" },
            Rule("(?<=\\d)\\s*kg\\b") { " kilograms" },
            Rule("\\s&\\s") { " and " },
        ) }

        val cleanup = listOf(
            Rule("\\(\\s*\\)") { "" },
            Rule("\\.{4,}") { "…" },
            Rule("\\s+([,.;:!?…])") { it.groupValues[1] },
            Rule(",\\s*,") { "," },
            Rule("[ \\t\\r\\n]+") { " " },
        )

        fun startsWithYear(s: String) =
            s.length >= 4 && s.take(4).all { it in '0'..'9' } && (s[0] == '1' && s[1] in '5'..'9' || s.startsWith("20"))

        fun looksLikeCitation(s: String): Boolean {
            val words = s.trim().trim('(', ')').split(' ', '\n').filter { it.isNotEmpty() }
            // A dated aside such as "(Mama a plecat în 1989)" has lowercase verbs before the year; citations do not.
            val beforeYear = words.takeWhile { !startsWithYear(it) }
            return beforeYear.isNotEmpty() && beforeYear.all { it in connectors || it.first().isUpperCase() || it == "&" } &&
                (s.contains(',') || beforeYear.size <= 3)
        }
    }
}
