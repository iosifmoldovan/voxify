package ro.voxify.core

/** "Ioan 3:16" is a chapter and a verse, although it looks like a time of day. */
internal object BibleReferences {
    private val short = mapOf(
        "Gen" to "Geneza", "Ex" to "Exodul", "Lev" to "Leviticul", "Deut" to "Deuteronomul", "Ps" to "Psalmul", "Prov" to "Proverbele", "Ier" to "Ieremia",
        "Mat" to "Matei", "Mt" to "Matei", "Mc" to "Marcu", "Lc" to "Luca", "Rom" to "Romani", "Cor" to "Corinteni", "Gal" to "Galateni", "Ef" to "Efeseni",
        "Filip" to "Filipeni", "Col" to "Coloseni", "Tes" to "Tesaloniceni", "Tim" to "Timotei", "Evr" to "Evrei", "Iac" to "Iacov", "Petr" to "Petru", "Apoc" to "Apocalipsa",
    )
    private const val BOOKS = "Geneza|Facerea|Exodul|Exod|Ieșirea|Leviticul|Levitic|Numerii|Numeri|Deuteronomul|Deuteronom|Iosua|Judecătorii|Judecători|Rut|Samuel|" +
        "Împărați|Regi|Cronici|Paralipomena|Ezra|Neemia|Estera|Iov|Psalmii|Psalmul|Psalmi|Psalm|Proverbele|Proverbe|Pildele|Pilde|Eclesiastul|Ecclesiastul|" +
        "Cântarea Cântărilor|Isaia|Ieremia|Plângerile lui Ieremia|Plângerile|Plângeri|Ezechiel|Iezechiel|Daniel|Osea|Ioel|Amos|Obadia|Iona|Mica|Naum|Habacuc|" +
        "Țefania|Hagai|Zaharia|Maleahi|Matei|Marcu|Luca|Ioan|Faptele Apostolilor|Faptele|Fapte|Romani|Corinteni|Galateni|Efeseni|Filipeni|Coloseni|" +
        "Tesaloniceni|Timotei|Tit|Filimon|Evrei|Iacov|Petru|Iuda|Apocalipsa"

    /** "-18", "-4:2" or ", 18, 20"; a number that counts something ("Ioan 3:16, 5 oameni") is not a verse. */
    private const val MORE = "(?:\\s*[–—-]\\s*(?:\\d{1,3}:)?\\d{1,3}(?![\\d:])|(?:,\\s?\\d{1,3}(?![\\d:]|\\s+\\p{Ll}))+)?"
    private const val PLACE = "\\d{1,3}:\\d{1,3}(?!\\d)$MORE"

    /** Also "Ioan 3,16-18" and "Matei 5,3.8", as many Romanian books print it, but not "Luca 3,5 kg". */
    private const val QUANTITY = "\\s*(?:%|(?:kg|g|km|m|cm|mm|l|ml|lei|euro|dolari|ani|ori|ore|milioane|miliarde|mii|la sută)\\b)"
    private const val COMMA_PLACE = "\\d{1,3},\\d{1,3}(?!\\d|,\\d)(?:\\s*[–—-]\\s*\\d{1,3}(?![\\d,])|(?:\\.\\d{1,3}(?!\\d))+)?(?!$QUANTITY)"

    val rule = Rule("\\b(?:(I{1,3})\\s+)?($BOOKS|(?:${short.keys.joinToString("|")})\\.?)\\s+($PLACE(?:\\s*;\\s*$PLACE)*|$COMMA_PLACE(?:\\s*;\\s*$COMMA_PLACE)*)", Rule.has(":,")) { m ->
        val (roman, name, printed) = m.destructured
        val places = if (':' in printed) printed else printed.replace(',', ':').replace('.', ',')
        val book = short[name.removeSuffix(".")] ?: name
        val number = if (roman.isEmpty()) "" else "${roman.length} "
        "$number$book " + places.split(';').joinToString("; ") { say(it.trim(), psalm = book.startsWith("Psalm")) }
    }

    private fun say(place: String, psalm: Boolean): String {
        val chapter = place.substringBefore(':')
        val verses = place.substringAfter(':')
        val first = verses.takeWhile { it.isDigit() }
        val more = verses.drop(first.length).trim()
        val rest = more.trimStart('–', '—', '-', ',', ' ')
        val word = if (psalm) "" else "capitolul "
        return "$word$chapter, " + when {
            more.isEmpty() -> "versetul $first"
            more[0] == ',' -> "versetele $first, " + rest.split(',').joinToString(", ") { it.trim() }
            ':' in rest -> "versetul $first, până la $word${rest.substringBefore(':')}, versetul ${rest.substringAfter(':')}"
            else -> "versetele $first până la $rest"
        }
    }
}
