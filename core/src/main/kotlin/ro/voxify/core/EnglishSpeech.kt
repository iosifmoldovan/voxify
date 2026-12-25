package ro.voxify.core

/** English voices read most numbers well by themselves; these are the cases they do not. */
internal object EnglishSpeech {
    private val units = mapOf(
        "km" to "kilometer", "kg" to "kilogram", "cm" to "centimeter", "mm" to "millimeter", "m" to "meter", "lb" to "pound", "lbs" to "pound",
    )
    private val titles = mapOf(
        "Mr" to "Mister", "Mrs" to "Missus", "Ms" to "Miz", "Dr" to "Doctor", "Prof" to "Professor", "St" to "Saint", "Capt" to "Captain", "Col" to "Colonel",
        "Lt" to "Lieutenant", "Sgt" to "Sergeant", "Gen" to "General", "Rev" to "Reverend", "Hon" to "Honorable",
    )
    private val months = listOf("January", "February", "March", "April", "August", "September", "October", "November", "December")
    private const val DIVISION =
        "chapter|part|book|volume|act|scene|section|canto|psalm|article|appendix|figure|table|plate|phase|stage|type|mark|class|world war"

    val rules = listOf(
        Rule("(?<=\\d),(?=\\d{3}\\b)", Rule.digits) { "" },
        Rule("£\\s+(?=\\d)", Rule.has("£")) { "£" },
        Rule("(?<![\\d.:/–—-])(\\d+(?:\\.\\d+)?)\\s*[–—-]\\s*(\\d+(?:\\.\\d+)?)(?![\\d:/]|\\s*[–—-]\\s*\\d)", Rule.digits) {
            "${it.groupValues[1]} to ${it.groupValues[2]}"
        },
        Rule("(?<=\\d)\\s*%", Rule.has("%")) { " percent" },
        Rule("\\b[Vv]ol\\.\\s*(?=\\d|[IVXLC]+\\b)", Rule.innerDot) { "volume " },
        Rule("\\b[Cc]h\\.\\s*(?=\\d|[IVXLC]+\\b)", Rule.innerDot) { "chapter " },
        // "the part I played" has a pronoun in it, "Part I" a number.
        Rule("\\b($DIVISION)\\s+([IVXLCDM]+)\\b(?=(\\s+\\p{Ll})?)", Rule.numerals, ignoreCase = true) { m ->
            val (word, number, lowercaseNext) = m.destructured
            val pronoun = number == "I" && word.lowercase() != "world war" && (word[0].isLowerCase() || (lowercaseNext.isNotEmpty() && word != "Chapter"))
            numeral(number)?.takeIf { !pronoun }?.let { "$word ${Numbers.en(it)}" } ?: m.value
        },
        Rule("\\b((?:King|Queen|Pope|Emperor|Empress|Tsar|Czar|Kaiser)\\s+\\p{Lu}\\p{Ll}+)\\s+I\\b", Rule.contains(" I")) { "${it.groupValues[1]} the first" },
        Rule("\\b(\\p{Lu}\\p{Ll}{3,})\\s+([IVX]{1,6})(?=[\\s,;:!?)”’]|\\.(?!\\s+\\p{Lu})|$)", Rule.numerals) { m ->
            val (name, number) = m.destructured
            val n = Numbers.roman(number)
            if (n == null || n == 1 || (number.length < 2 && name !in Names.regnal)) m.value else "$name the ${Numbers.enOrdinal(n)}"
        },
        Rule("\\be\\.\\s*g\\.,?", Rule.innerDot) { "for example," },
        Rule("\\bi\\.\\s*e\\.,?", Rule.innerDot) { "that is," },
        Rule("\\betc\\.(?=\\s+\\p{Lu}|\\s*$)", Rule.contains("etc")) { "et cetera." },
        Rule("\\betc\\.", Rule.contains("etc")) { "et cetera" },
        Rule("\\bvs\\.", Rule.contains("vs.")) { "versus" },
        Rule("\\b(Mrs?|Ms|Prof)\\.", Rule.innerDot) { titles.getValue(it.groupValues[1]) },
        Rule("\\b(Dr|St|Capt|Col|Lt|Sgt|Gen|Rev|Hon)\\.(?=\\s+\\p{Lu})", Rule.innerDot) { titles.getValue(it.groupValues[1]) },
        Rule("\\b(Jan|Feb|Mar|Apr|Aug|Sept?|Oct|Nov|Dec)\\.(?=\\s+\\d)", Rule.innerDot) { m -> months.first { it.startsWith(m.groupValues[1]) } },
        Rule("\\bNo\\.\\s*(?=\\d)", Rule.innerDot) { "number " },
        Rule("\\bpp\\.\\s*(?=\\d)", Rule.innerDot) { "pages " },
        Rule("\\bp\\.\\s*(?=\\d)", Rule.innerDot) { "page " },
        Rule("\\b[Ff]ig\\.\\s*(?=\\d)", Rule.innerDot) { "figure " },
        Rule("(?<![\\d\\p{L}$€£.,])(\\d+(?:\\.\\d+)?)\\s*(km|kg|cm|mm|m|lbs?)(?![\\p{L}\\d²³/-])", Rule.digits) { m ->
            "${m.groupValues[1]} ${units.getValue(m.groupValues[2])}" + if (m.groupValues[1] == "1") "" else "s"
        },
        Rule("\\s&\\s", Rule.has("&")) { " and " },
    )
}
