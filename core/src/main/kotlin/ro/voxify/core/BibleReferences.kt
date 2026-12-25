package ro.voxify.core

/** "Ioan 3:16" is a chapter and a verse, although it looks like a time of day. */
object BibleReferences {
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

    internal val rule = Rule("\\b(?:(I{1,3})\\s+)?($BOOKS|(?:${short.keys.joinToString("|")})\\.?)\\s+($PLACE(?:\\s*;\\s*$PLACE)*|$COMMA_PLACE(?:\\s*;\\s*$COMMA_PLACE)*)", Rule.has(":,")) { m ->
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

    /** A reference in a text, and where it stands there. */
    class Found(val range: IntRange, val passage: Passage)

    /** Beginnings of the names of the books, without diacritics; the longest that fits wins. Numbers in front are apart. */
    private val stems: List<Pair<String, IntArray>> = listOf(
        "gen" to 0, "fac" to 0, "ex" to 1, "exod" to 1, "ies" to 1, "lev" to 2, "num" to 3, "deut" to 4, "ios" to 5, "judec" to 6, "judc" to 6, "jud" to 6, "rut" to 7, "ezra" to 14, "neem" to 15, "est" to 16, "iov" to 17,
        "ps" to 18, "psalm" to 18, "prov" to 19, "pild" to 19, "ecl" to 20, "eccl" to 20, "cant" to 21, "cantarea cantarilor" to 21, "isa" to 22, "is" to 22, "ier" to 23, "plan" to 24, "plang" to 24, "plangerile lui ieremia" to 24, "ezec" to 25, "iez" to 25, "ez" to 25, "dan" to 26,
        "osea" to 27, "os" to 27, "ioel" to 28, "amos" to 29, "am" to 29, "obad" to 30, "ob" to 30, "iona" to 31, "mica" to 32, "naum" to 33, "hab" to 34, "tef" to 35, "hag" to 36, "zah" to 37, "mal" to 38, "mat" to 39, "mt" to 39, "marc" to 40, "mc" to 40, "luc" to 41, "lc" to 41, "ioan" to 42, "in" to 42,
        "fapt" to 43, "faptele apostolilor" to 43, "fap" to 43, "rom" to 44, "gal" to 47, "efes" to 48, "ef" to 48, "filip" to 49, "filp" to 49, "flip" to 49, "col" to 50, "tit" to 55, "film" to 56, "filim" to 56, "evr" to 57, "iac" to 58, "iuda" to 64, "apoc" to 65, "ap" to 65,
    ).map { it.first to intArrayOf(it.second) } + listOf(
        "sam" to intArrayOf(8, 9), "imp" to intArrayOf(10, 11), "regi" to intArrayOf(10, 11), "cron" to intArrayOf(12, 13), "paral" to intArrayOf(12, 13), "cor" to intArrayOf(45, 46), "tes" to intArrayOf(51, 52),
        "tim" to intArrayOf(53, 54), "pet" to intArrayOf(59, 60), "petr" to intArrayOf(59, 60), "ioan" to intArrayOf(61, 62, 63),
    )
    /** What may follow a beginning: "Mat", "Matei", but not "Mateias". */
    private val full = (Bible.names.map { it.trimStart('1', '2', '3', ' ') } + BOOKS.split('|') + listOf("Samuel", "Exod", "Ieşirea", "Facerea", "Marcu", "Luca", "Regilor", "Împăraților", "Cronicilor")).map { bare(it) }.toSet()
    private fun bare(s: String) = s.map { fold(it) }.joinToString("").lowercase()

    private val books = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private fun bookOf(name: String, number: Int, dotted: Boolean): Int? = books.getOrPut("$number$name$dotted") { search(name, number, dotted) ?: -1 }.takeIf { it >= 0 }
    private fun search(name: String, number: Int, dotted: Boolean): Int? {
        val n = bare(name).trim()
        val whole = n in full
        val hits = stems.filter { (stem, books) -> (n == stem && (dotted || whole || stem.length > 2)) || (whole && n.startsWith(stem)) && (books.size > 1) == (number > 0) }
        return hits.filter { (_, books) -> (books.size > 1) == (number > 0) && number <= books.size }.maxByOrNull { it.first.length }?.second?.let { it[(number - 1).coerceAtLeast(0)] }
    }

    private const val NAME = "(?:Cântarea\\s+[Cc]ântărilor|Plângerile lui Ieremia|Faptele\\s+[Aa]postolilor|\\p{Lu}\\p{Ll}{1,14})"
    private const val VERSES = "\\d{1,3}\\s?[.:,]\\s?\\d{1,3}(?:\\s?[–—-]\\s?\\d{1,3}|,\\s?\\d{1,3}(?![.:\\d]))*"
    private val place = Regex("(?:\\b([123]|I{1,3})\\s+)?\\b($NAME)(\\.?)\\s+(?:v\\.\\s*)?($VERSES(?:\\s?;\\s?$VERSES)*|\\d{1,3}(?:\\s?[,;–—-]\\s?\\d{1,3})*)(?!\\d|$QUANTITY)")
    private val one = Regex("(\\d{1,3})\\s?[.:,]\\s?(\\d{1,3})(?:\\s?[–—-]\\s?(\\d{1,3}))?")
    private val more = Regex("(?<=,)\\s?(\\d{1,3})(?:\\s?[–—-]\\s?(\\d{1,3}))?")

    /**
     * Every reference in [text]. Inside a Bible, "Cap. 3.5" and "Vers. 4" mean the book and chapter they stand in,
     * which are given as [book] and [chapter].
     */
    fun passages(text: String, book: Int? = null, chapter: Int? = null): List<Found> {
        if (text.none { it.isDigit() }) return emptyList()
        val out = ArrayList<Found>()
        for (m in place.findAll(text)) {
            val (number, name, dot, printed) = m.destructured
            val from = m.groups[4]!!.range.first
            val plain = bare(name)
            if (plain == "vers" || plain == "v") {
                if (book != null && chapter != null) Regex("(\\d{1,3})(?:\\s?[–—-]\\s?(\\d{1,3}))?").findAll(printed).forEachIndexed { i, v ->
                    val verse = v.groupValues[1].toInt()
                    out += Found((if (i == 0) m.range.first else from + v.range.first)..from + v.range.last, Passage(book, chapter, verse, v.groupValues[2].toIntOrNull()?.coerceAtLeast(verse) ?: verse))
                }
                continue
            }
            val b = if (plain == "cap") book ?: continue else bookOf(name, number.toIntOrNull() ?: number.length, dot.isNotEmpty()) ?: continue
            var first = true
            fun add(range: IntRange, c: Int, v: Int, last: Int?) {
                if (c !in 1..Bible.chapters[b] || v !in 1..176) return
                out += Found((if (first) m.range.first else from + range.first)..from + range.last, Passage(b, c, v, last?.coerceAtLeast(v) ?: v))
                first = false
            }
            // Books of one chapter are often cited by the verse alone.
            if (one.find(printed) == null) { if (Bible.chapters[b] == 1) printed.takeWhile { it.isDigit() }.let { add(0 until it.length, 1, it.toInt(), null) }; continue }
            var at = 0
            for (part in printed.split(';')) {
                val o = one.find(part)
                if (o != null) {
                    val c = o.groupValues[1].toInt()
                    add(at + o.range.first..at + o.range.last, c, o.groupValues[2].toInt(), o.groupValues[3].toIntOrNull())
                    more.findAll(part, o.range.last + 1).forEach { v -> val gap = v.value.length - v.value.trimStart().length; add(at + v.range.first + gap..at + v.range.last, c, v.groupValues[1].toInt(), v.groupValues[2].toIntOrNull()) }
                }
                at += part.length + 1
            }
        }
        return out
    }
}
