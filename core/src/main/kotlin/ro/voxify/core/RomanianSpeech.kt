package ro.voxify.core

/** Numbers, dates, units and abbreviations as they are said in Romanian. */
internal object RomanianSpeech {
    private val monthNames = listOf(
        "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
        "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
    )
    private val monthStems = listOf("ian", "feb", "mar", "apr", "mai", "iun", "iul", "aug", "sep", "oct", "no", "dec")

    // Neuter nouns count as feminine in the plural: "două trenuri".
    private const val FEMININE = "ore|minute|secunde|zile|nopți|săptămâni|luni|decenii|secole|veacuri|milenii|cărți|pagini|volume|capitole|rânduri|cuvinte|" +
        "persoane|femei|fete|surori|fiice|familii|generații|case|camere|etaje|sate|orașe|țări|părți|bucăți|perechi|surse|exemplare|scrisori|" +
        "grade|procente|sute|mii|milioane|miliarde|lire|tone|kilograme|grame|hectare|mașini|trenuri|scaune|mese|trepte|degete|lucruri|animale|locuri|" +
        "ouă|flori|poezii|povești|întrebări|probleme|limbi|leghe|verste|vieți|dăți|ori(?!\\s+\\d)"
    private const val METRIC = "lei|bani|euro|dolari|metri|kilometri|centimetri|milimetri|litri|mililitri"
    private const val MASCULINE =
        "$METRIC|ani|oameni|copii|bărbați|băieți|frați|prieteni|soldați|elevi|studenți|locuitori|membri|morți|martori|pași|galbeni|franci|cai"
    private val metric = METRIC.split('|').toSet()
    private val masculine = MASCULINE.split('|').toSet()
    private const val ONE_FEMININE = "oră|zi|noapte|săptămână|lună|carte|pagină|persoană|femeie|fată|casă|cameră|parte|bucată|pereche|tonă|liră|sută|mie|dată"
    private const val ONE_MASCULINE =
        "minut|an|deceniu|secol|leu|ban|dolar|euro|metru|kilometru|om|copil|bărbat|kilogram|gram|grad|milion|miliard|rând|cuvânt|pas"

    /** Where a number may start, so that parts of dates, codes and decimals are left alone. */
    private const val START = "(?<![\\d\\p{L}.,:/–-])"
    private const val AMOUNT = "(\\d+(?:,\\d+)?)"
    private const val SCALE = "(?:(\\s+(?:mii|milioane|miliarde|milion|miliard))(?:\\s+de)?)?"

    private class Measure(val one: String, val many: String, val feminine: Boolean = false)

    private val units = mapOf(
        "km/h" to Measure("un kilometru pe oră", "kilometri pe oră"),
        "km²" to Measure("un kilometru pătrat", "kilometri pătrați"),
        "km" to Measure("un kilometru", "kilometri"),
        "m²" to Measure("un metru pătrat", "metri pătrați"),
        "mp" to Measure("un metru pătrat", "metri pătrați"),
        "m" to Measure("un metru", "metri"),
        "cm" to Measure("un centimetru", "centimetri"),
        "mm" to Measure("un milimetru", "milimetri"),
        "kg" to Measure("un kilogram", "kilograme", true),
        "g" to Measure("un gram", "grame", true),
        "ha" to Measure("un hectar", "hectare", true),
        "l" to Measure("un litru", "litri"),
        "ml" to Measure("un mililitru", "mililitri"),
        "°C" to Measure("un grad Celsius", "grade Celsius", true),
        "°" to Measure("un grad", "grade", true),
    )
    private val euro = Measure("un euro", "euro")
    private val dollar = Measure("un dolar", "dolari")
    private val pound = Measure("o liră", "lire", true)
    private val money = mapOf("€" to euro, "EUR" to euro, "$" to dollar, "USD" to dollar, "£" to pound, "GBP" to pound, "RON" to Measure("un leu", "lei"))

    /** Spelled out only where the voice would get the gender wrong: "două", "21", "o sută două". */
    private fun count(n: Int, feminine: Boolean) = if (feminine && n % 10 in 1..2 && n % 100 != 11) Numbers.ro(n, true) else n.toString()

    /** From twenty on a noun is joined with "de", except after 101–119 and the like. */
    private fun link(n: Int) = if (n >= 20 && n % 100 !in 1..19) " de " else " "

    private fun decimal(whole: String, fraction: String, feminine: Boolean = false): String {
        val zeros = fraction.takeWhile { it == '0' }.map { "zero" }
        val rest = listOf(fraction.drop(zeros.size)).filter { it.isNotEmpty() }
        val head = whole.toIntOrNull()?.takeIf { it % 10 == 2 }?.let { count(it, feminine) } ?: whole
        return "$head virgulă " + (zeros + rest).joinToString(" ")
    }

    private fun amount(number: String, unit: Measure): String {
        val fraction = number.substringAfter(',', "")
        if (fraction.isNotEmpty()) return "${decimal(number.substringBefore(','), fraction, unit.feminine)} ${unit.many}"
        val n = number.toIntOrNull() ?: return "$number de ${unit.many}"
        return if (n == 1) unit.one else count(n, unit.feminine) + link(n) + unit.many
    }

    private fun price(number: String, scale: String, unit: Measure): String = when {
        scale.isEmpty() -> amount(number, unit)
        number == "1" -> "un $scale de ${unit.many}"
        else -> amount(number, Measure("", scale, true)) + " de ${unit.many}"
    }

    private fun clock(hour: String, minutes: String): String {
        val h = hour.toInt()
        val m = minutes.ifEmpty { "0" }.toInt()
        return (if (h % 10 == 2) Numbers.ro(h, true) else h.toString()) + if (m == 0) "" else " și $m"
    }

    private fun span(a: String, b: String): String {
        val from = a.toIntOrNull()
        val to = b.toIntOrNull()
        return when {
            from == null || to == null || from < to -> "$a până la $b"
            // "1914–18"
            from in 1000..2100 && b.length == 2 && to > from % 100 -> "$a până la ${from / 100 * 100 + to}"
            else -> "$a la $b"
        }
    }

    /** Abbreviations end in a full stop that sometimes also ends the sentence. */
    private fun stopped(words: String, m: MatchResult) = if (m.groups[1] == null) words else "$words. "
    private const val NEXT_SENTENCE = "(\\s+(?=\\p{Lu})|\\s*$)?"

    private val beforeNumber = mapOf(
        "nr" to "numărul", "no" to "numărul", "p" to "pagina", "pag" to "pagina", "pp" to "paginile", "art" to "articolul", "alin" to "alineatul",
        "fig" to "figura", "tab" to "tabelul", "cap" to "capitolul", "vol" to "volumul", "bl" to "blocul", "sc" to "scara", "ap" to "apartamentul", "et" to "etajul",
    )
    private val titles = mapOf(
        "dl" to "domnul", "dlui" to "domnului", "dna" to "doamna", "dnei" to "doamnei", "dra" to "domnișoara", "dr" to "doctor", "prof" to "profesor",
        "ing" to "inginer", "acad" to "academician", "arh" to "arhitect", "av" to "avocat",
    )
    private val beforeName = mapOf(
        "gen" to "general", "col" to "colonel", "mr" to "maior", "cpt" to "căpitan", "lt" to "locotenent", "str" to "strada", "bd" to "bulevardul",
    )
    private val polite = mapOf(
        "l" to "domnul", "lui" to "domnului", "lor" to "domnilor", "na" to "doamna", "nei" to "doamnei", "ra" to "domnișoara", "rei" to "domnișoarei",
        "voastră" to "dumneavoastră", "ta" to "dumneata", "tale" to "dumitale", "sa" to "dumneasa", "sale" to "dumisale",
    )
    private val saintMen = setOf("Toma", "Luca", "Sava", "Mina", "Nicola", "Iona", "Isaia", "Ilia", "Papa")
    private val saintThings = setOf("Vineri", "Treime", "Cruce", "Evanghelie", "Liturghie", "Mănăstire", "Carte", "Agnes", "Împărtășanie")
    private val saintPlural = setOf("Apostoli", "Arhangheli", "Împărați", "Voievozi", "Părinți", "Mucenici", "Martiri", "Trei")

    private fun saint(name: String) = when {
        name in saintPlural -> "sfinții"
        name in saintThings || (name.isNotEmpty() && name.last() in "aă" && name !in saintMen) -> "sfânta"
        else -> "sfântul"
    }

    private val numbers = listOf(
        BibleReferences.rule,
        Rule("\\b(\\d{1,2})([./])(0?[1-9]|1[0-2])\\2((?:1[0-9]|20)\\d{2})\\b", Rule.digits) { m ->
            val (day, _, month, year) = m.destructured
            if (day.toInt() in 1..31) "${day.toInt()} ${monthNames[month.toInt() - 1]} $year" else m.value
        },
        Rule("(?<=\\d\\s)(ian|febr?|mart?|apr|iun|iul|aug|sept?|oct|noi|nov|dec)(?:\\.|(?=\\s+\\d{4}))", Rule.digits) { m ->
            monthNames[monthStems.indexOfFirst { m.groupValues[1].startsWith(it) }]
        },
        Rule("(?<![\\d.])\\d{1,3}(?:\\.\\d{3})+(?![\\d.]?\\d)", Rule.digits) { it.value.replace(".", "") },
        Rule("(?<![\\d.,]|\\d\\s)\\d{1,3}(?: \\d{3})+(?![\\d.]?\\d| \\d)", Rule.digits) { it.value.replace(" ", "") },
        Rule("\\b(ora|orele|orei)\\s+([01]?\\d|2[0-3])(?:[.:]([0-5]\\d))?(?!\\d|[.,:/]\\d|\\s*[–—-]\\s*\\d)", Rule.digits, ignoreCase = true) { m ->
            "${m.groupValues[1]} ${clock(m.groupValues[2], m.groupValues[3])}"
        },
        Rule("(?<![\\d:])([01]?\\d|2[0-3]):([0-5]\\d)\\s*[–—-]\\s*([01]?\\d|2[0-3]):([0-5]\\d)(?![\\d:])", Rule.digits) { m ->
            "${clock(m.groupValues[1], m.groupValues[2])} până la ${clock(m.groupValues[3], m.groupValues[4])}"
        },
        Rule("(?<![\\d:])([01]?\\d|2[0-3]):([0-5]\\d)(?![\\d:])", Rule.digits) { clock(it.groupValues[1], it.groupValues[2]) },
        // "2-3 zile" is how people say "a few", so the two numbers stay side by side.
        Rule("(?<!\\b[Îî]ntre\\s)$START(\\d{1,2})\\s*[–—-]\\s*(\\d{1,2})(?=\\s+($FEMININE|$MASCULINE)\\b)", Rule.digits) { m ->
            val (a, b, noun) = m.destructured
            val feminine = noun !in masculine
            if (b.toInt() == a.toInt() + 1 && b.toInt() <= 10) "${Numbers.ro(a.toInt(), feminine)}-${Numbers.ro(b.toInt(), feminine)}" else span(a, b)
        },
        // Phone numbers and dates written with dashes are not ranges, so longer chains are left alone.
        Rule("(\\bîntre\\s+(?:anii\\s+|orele\\s+)?)?(?<![\\d.,:/–—-])$AMOUNT\\s*[–—-]\\s*$AMOUNT(?![\\d:/]|\\s*[–—-]\\s*\\d)", Rule.digits, ignoreCase = true) { m ->
            val (between, a, b) = m.destructured
            if (between.isEmpty()) span(a, b) else "$between$a și $b"
        },
        Rule("(€|\\$|£)\\s*$AMOUNT$SCALE(?![\\p{L}\\d])", Rule.has("€$£")) { m ->
            price(m.groupValues[2], m.groupValues[3].trim(), money.getValue(m.groupValues[1]))
        },
        Rule("$START$AMOUNT$SCALE\\s*(€|\\$|£|(?:EUR|USD|GBP|RON)\\b)", Rule.digits) { m ->
            price(m.groupValues[1], m.groupValues[2].trim(), money.getValue(m.groupValues[3]))
        },
        Rule("(?<![\\d\\p{L}])[-–−]\\s?(?=\\d+(?:,\\d+)?\\s*(?:°|de grade|grade))", Rule.has("-–−")) { "minus " },
        // "La 5 m-am trezit" is not a distance.
        Rule("$START$AMOUNT\\s*(?:de\\s+)?(km/h|km²|m²|km|kg|cm|mm|ml|mp|ha|m|g|l|°\\s*C|°)(?![\\p{L}\\d²³/-])(?:\\.(?=\\s*\\p{Ll}))?", Rule.digits) { m ->
            amount(m.groupValues[1], units.getValue(m.groupValues[2].filter { !it.isWhitespace() }))
        },
        Rule("(?<=\\d)\\s*%", Rule.has("%")) { " la sută" },
        Rule("(?<=\\d)\\s*‰", Rule.has("‰")) { " la mie" },
        Rule("${START}1\\s+($ONE_FEMININE)\\b", Rule.digits) { "o ${it.groupValues[1]}" },
        Rule("${START}1\\s+($ONE_MASCULINE)\\b", Rule.digits) { "un ${it.groupValues[1]}" },
        Rule("$START(\\d{1,6})(?=\\s+(?:până la|sau|ori|și)\\s+\\d{1,6}\\s+(?:de\\s+)?(?:$FEMININE)\\b)", Rule.digits) { count(it.groupValues[1].toInt(), true) },
        Rule("$START(\\d{1,6})\\s+(de\\s+)?($FEMININE|$MASCULINE)\\b", Rule.digits) { m ->
            val (number, de, noun) = m.destructured
            val n = number.toInt()
            // "În 1990 oameni…" may be a year followed by its subject.
            val year = de.isEmpty() && n in 1800..2100 && noun !in metric
            if (year) m.value else count(n, noun !in masculine) + (if (de.isEmpty()) link(n) else " de ") + noun
        },
        Rule("(?<![\\d,])(\\d+),(\\d{1,3})(?!\\d|,\\d)", Rule.digits) { decimal(it.groupValues[1], it.groupValues[2]) },
    )

    private val ordinals = listOf(
        Rule("\\b(a)\\s+(\\d{1,3})\\s*-\\s*a\\b", Rule.digits, ignoreCase = true) { "${it.groupValues[1]} ${Numbers.roOrdinal(it.groupValues[2].toInt(), true)}" },
        Rule("\\b(al)\\s+(\\d{1,3})\\s*-\\s*lea\\b", Rule.digits, ignoreCase = true) { "${it.groupValues[1]} ${Numbers.roOrdinal(it.groupValues[2].toInt(), false)}" },
        Rule("\\b([Aa]l)\\s+([IVXLCDM]+)\\s*-\\s*lea\\b", Rule.numerals) { m ->
            Numbers.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${Numbers.roOrdinal(it, false)}" } ?: m.value
        },
        Rule("\\b([Aa])\\s+([IVXLCDM]+)\\s*-\\s*a\\b", Rule.numerals) { m ->
            Numbers.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${Numbers.roOrdinal(it, true)}" } ?: m.value
        },
        Rule("\\b(?:sec\\.|secolul|secolele|veacurile)\\s*([IVXLCDM]+)\\s*(?:[–—-]|și)\\s*([IVXLCDM]+)\\b", Rule.numerals, ignoreCase = true) { m ->
            val a = Numbers.roman(m.groupValues[1])
            val b = Numbers.roman(m.groupValues[2])
            if (a == null || b == null) m.value else "secolele ${Numbers.ro(a)} și ${Numbers.ro(b)}"
        },
        Rule("\\b[Ss]ec\\.\\s*(?=[IVXLCDM\\d]|al\\b)", Rule.innerDot) { "secolul " },
        // "A dat din cap. I-a zis…" has a head in it, not a chapter.
        Rule("\\b((?i:${beforeNumber.keys.joinToString("|")}))\\.\\s*(?=\\(?\\d|[IVXLC]+\\b(?!-))", Rule.innerDot) {
            beforeNumber.getValue(it.groupValues[1].lowercase()) + " "
        },
        Rule(
            "\\b((?:secolul|veacul|capitolul|volumul|articolul|actul)(?:ui)?|titlul|tomul|gradul|etajul|episodul|cântul|psalmul|sonetul|războiul mondial)\\s+([IVXLCDM]+)\\b(?!-)",
            Rule.numerals, ignoreCase = true,
        ) { m -> numeral(m.groupValues[2])?.let { "${m.groupValues[1]} ${Numbers.ro(it)}" } ?: m.value },
        Rule(
            "\\b(partea|părții|cartea|cărții|scena|scenei|secțiunea|anexa|clasa|clasei|faza|etapa|grupa|lecția|strofa|figura|planșa)\\s+([IVXLCDM]+)\\b(?!-)",
            Rule.numerals, ignoreCase = true,
        ) { m -> numeral(m.groupValues[2])?.let { "${m.groupValues[1]} " + if (it == 1) "întâi" else Numbers.ro(it, true) } ?: m.value },
        // Rulers: "Carol I" is "întâi", "Ludovic XIV" keeps the plain number, "Alexandru I. Cuza" has an initial.
        Rule("\\b(\\p{Lu}\\p{Ll}{3,})\\s+([IVX]{1,6})(?=[\\s,;:!?)”]|\\.(?!\\s+\\p{Lu})|$)", Rule.numerals) { m ->
            val (name, number) = m.destructured
            val n = Numbers.roman(number)
            when {
                n == null -> m.value
                n == 1 && name in Names.regnal -> "$name întâi"
                number.length > 1 -> "$name ${Numbers.ro(n)}"
                else -> m.value
            }
        },
    )

    private val abbreviations = listOf(
        Rule("\\bî\\.\\s*(?:Hr|Cr)\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("înainte de Hristos", it) },
        Rule("\\bd\\.\\s*(?:Hr|Cr)\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("după Hristos", it) },
        Rule("\\bî\\.\\s*e\\.\\s*n\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("înaintea erei noastre", it) },
        Rule("(?<!\\p{L}\\.)\\be\\.\\s*n\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("era noastră", it) },
        Rule("\\bde ex\\.", Rule.innerDot, ignoreCase = true) { "de exemplu" },
        Rule("\\bș\\.\\s*a\\.\\s*m\\.\\s*d\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("și așa mai departe", it) },
        Rule("\\bș\\.\\s*a\\.$NEXT_SENTENCE", Rule.innerDot) { stopped("și altele", it) },
        Rule("\\betc\\.(?=\\s+\\p{Lu}|\\s*$)", Rule.contains("etc")) { "et cetera." },
        Rule("\\betc\\b\\.?", Rule.contains("etc")) { "et cetera" },
        Rule("\\b[Dd]-(${polite.keys.joinToString("|")})\\b", Rule.contains("d-", "D-")) { polite.getValue(it.groupValues[1]) },
        Rule("\\b[Dd]vs?\\b(?:\\.(?!\\s+\\p{Lu}|\\s*$))?", Rule.contains("dv", "Dv")) { "dumneavoastră" },
        Rule(
            "(?<!\\d\\s?)\\b([Dd]lui|[Dd]l|[Dd]nei|[Dd]na|[Dd]ra|[Dd]r|[Pp]rof|[Ii]ng|[Aa]cad|[Aa]rh|[Aa]v)(?:\\.\\s*(?=\\p{L})|\\s+(?=\\p{Lu}))",
            Rule.always,
        ) { titles.getValue(it.groupValues[1].lowercase()) + " " },
        // "de acest gen. Apoi…" is not about a general.
        Rule(
            "(?<!(?:acest|acel|același|alt|orice|un|ce|de|în|tot)\\s)\\b([Gg]en|[Cc]ol|[Mm]r|[Cc]pt|[Ll]t|[Ss]tr|[Bb]d)\\.\\s*(?=\\p{Lu})",
            Rule.innerDot,
        ) { beforeName.getValue(it.groupValues[1].lowercase()) + " " },
        Rule("\\b[Bb]-dul\\s", Rule.contains("-dul")) { "bulevardul " },
        Rule("\\b[Ss]f\\.\\s*(\\p{L}*)", Rule.innerDot) { "${saint(it.groupValues[1])} ${it.groupValues[1]}" },
        Rule("\\b[Cc]ca\\b\\.?", Rule.contains("cca", "Cca")) { "circa" },
        Rule("\\s&\\s", Rule.has("&")) { " și " },
        Rule("§\\s*", Rule.has("§")) { "paragraful " },
    )

    val rules = numbers + ordinals + abbreviations
}
