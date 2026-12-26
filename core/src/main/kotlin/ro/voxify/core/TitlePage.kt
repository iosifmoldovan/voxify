package ro.voxify.core

/** What a book calls itself. An empty string stands for what was not found. */
data class Named(val title: String, val author: String)

/**
 * Finds the title and the author on the first pages of a printed book, for files that say nothing about themselves or say
 * the name of the file. The name of the file helps, and so do the headers repeated over the pages.
 */
class TitlePage(private val first: List<PdfPage>, private val later: List<PdfPage>, private val file: String) {
    private class Line(val text: String, val size: Float, val at: Int, /** At the foot of the page, where the publisher stands. */ val foot: Boolean)

    private val pages: List<List<Line>> = first.map { page -> page.lines.filter { l -> l.text.any { it.isLetter() } }.mapIndexed { i, l -> Line(tidy(l.text), l.size, i, l.y > page.height * 0.8f) } }
    private val hints = FileName.words(file).map(::plain).filter { it.length > 1 && it.any(Char::isLetter) }

    /** How each word is written where it is not in capitals. */
    private val written: Map<String, String> by lazy {
        val forms = HashMap<String, HashMap<String, Int>>()
        for (page in first + later) for (line in page.lines) {
            val words = line.text.split(notLetters).filter { it.length > 1 }
            if (words.all { it == it.uppercase() }) continue
            // The first word of a line may owe its capital to its place.
            words.drop(1).forEach { w -> if (w != w.uppercase()) forms.getOrPut(w.lowercase()) { HashMap() }.merge(w) }
        }
        forms.mapValues { (_, f) -> f.maxByOrNull { it.value }!!.key }
    }
    private fun HashMap<String, Int>.merge(w: String) { this[w] = (this[w] ?: 0) + 1 }

    /** Short lines at the top of many pages: the author on one side and the title on the other. */
    private val headers: Map<String, String> by lazy {
        later.mapNotNull { p -> p.lines.filter { it.y < p.height * 0.14f && it.text.any(Char::isLetter) }.minByOrNull { it.y }?.let { tidy(it.text).replace(Regex("^\\d+\\s+|\\s+\\d+$"), "") } }
            .filter { it.length in 3..110 }.groupBy(::plain).filterValues { it.size >= 3 }.mapValues { it.value[0] }
    }

    fun find(): Named {
        val author = author()
        val title = title(author)
        return Named(title, author)
    }

    // region The author

    private fun author(): String {
        val scores = LinkedHashMap<String, Double>()
        val names = HashMap<String, String>()
        fun add(name: String, points: Double) {
            val key = Authors.key(name)
            scores[key] = (scores[key] ?: 0.0) + points
            if (names[key]?.any { it.isLowerCase() } != true) names[key] = name
        }
        for (page in pages) {
            val seen = HashSet<String>()
            val big = page.maxOfOrNull { it.size } ?: continue
            page.forEachIndexed { i, line ->
                val before = page.getOrNull(i - 1)?.text.orEmpty()
                if (others.containsMatchIn(line.text) || (others.containsMatchIn(before) && before.length < 40)) return@forEachIndexed
                val marked = claimed.find(line.text)?.groupValues?.get(1)?.trim()?.trimEnd('.', ',')
                val people = people(marked ?: line.text) ?: return@forEachIndexed
                val name = people.joinToString(", ")
                if (!seen.add(Authors.key(name))) return@forEachIndexed
                var points = if (marked != null) 3.0 else 1.0
                // On a cover or a title page there are few lines, and the name is one of the larger ones.
                if (page.size <= 14 && !(line.foot && i == page.lastIndex) && line.size >= big * 0.3f) points += 1.0
                if (page.size <= 14 && !(line.foot && i == page.lastIndex) && (i == 0 || page.getOrNull(i + 1) == null || page.getOrNull(i + 1)!!.size >= big * 0.8f || page.getOrNull(i - 1)!!.size >= big * 0.6f)) points += 0.5
                if (people.any { p -> plain(p).split(' ').last() in hints }) points += 2.0
                add(name, points)
            }
        }
        // Chapters have headers too, so a header alone is not enough.
        for (h in headers.values) people(h)?.let { p -> add(p.joinToString(", "), 2.5) }
        val best = scores.maxByOrNull { it.value }?.takeIf { it.value >= 3.0 } ?: return ""
        return people(names.getValue(best.key))!!.joinToString(", ") { p -> p.split(' ').joinToString(" ") { person(it) } }
    }

    private fun person(word: String): String {
        if (word.any { it.isLowerCase() } || word.length < 2 || '.' in word) return word
        return written[word.lowercase()]?.takeIf { it.first().isUpperCase() } ?: word.split('-').joinToString("-") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }
    }

    /** The people named on a line that holds nothing else, or null. */
    private fun people(line: String): List<String>? {
        if (line.length !in 5..80 || line.any { it.isDigit() || it in ":?!„”“\"()@/" }) return null
        val parts = line.split(Regex("\\s*(?:,|;|&|\\s(?:și|şi|and|ȘI|ŞI|AND)\\s)\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.takeIf { it.size in 1..4 && it.all(::isPerson) }
    }

    private fun isPerson(s: String): Boolean {
        val words = s.split(' ').filter { it.isNotEmpty() }
        if (words.size !in 2..4) return false
        val real = words.filterNot { it.lowercase() in particles && it != words[0] }
        return real.size >= 2 && real.last().length > 1 && real.last().last() != '.' && real.all { w ->
            w.first().isUpperCase() && w.all { it.isLetter() || it in ".-'’" } && plain(w) !in notNames && (w.length > 1 || w == w.uppercase())
        } && (real.all { w -> w.length <= 2 || w == w.uppercase() } || real.none { w -> w.length > 3 && w == w.uppercase() && '.' !in w } || real.count { w -> w.any(Char::isLowerCase) } == 1 || real.last() == real.last().uppercase())
    }

    // endregion

    // region The title

    private fun title(author: String): String {
        val who = Authors.split(author).map(Authors::key)
        val scores = LinkedHashMap<String, Double>()
        val texts = HashMap<String, String>()
        for (page in pages) {
            val lines = page.filterNot { l -> people(l.text)?.any { Authors.key(it) in who } == true || notTitles.containsMatchIn(plain(l.text)) }
            val big = lines.maxOfOrNull { it.size } ?: continue
            for (group in groups(lines)) {
                val text = group.joinToString(" ") { it.text }.replace(Regex("(\\p{L})- (?=\\p{Ll})"), "$1").trim()
                if (text.length !in 3..120 || (text.length > 60 && text.trimEnd().endsWith('.'))) continue
                val words = plain(text).split(' ').filter { it.length > 1 }
                if (words.isEmpty()) continue
                val told = hints.filterNot { h -> who.any { h in it.split(' ') } }
                val shared = words.count { it in told }
                var points = 0.0
                if (told.size >= 2 && shared >= 2) points += 5.0 * shared / maxOf(words.size, minOf(told.size, words.size + 2))
                else if (told.size == 1 && shared == 1 && words.size <= 2) points += 3.0
                if (group.maxOf { it.size } >= big * 0.98f && page.size <= 16) points += 1.0
                val key = plain(text)
                if (key in headers) points += 3.0
                if (points == 0.0) continue
                scores[key] = (scores[key] ?: 0.0) + points
                if (texts[key]?.any { it.isLowerCase() } != true) texts[key] = text
            }
        }
        val best = scores.maxByOrNull { it.value }?.takeIf { it.value >= 3.0 } ?: return ""
        return cased(texts.getValue(best.key))
    }

    /** Lines printed alike, one under the other. A cover often stretches each of them to the same width. */
    private fun groups(lines: List<Line>): List<List<Line>> {
        val out = ArrayList<MutableList<Line>>()
        for (l in lines) {
            val last = out.lastOrNull()?.last()
            val capitals = l.text.none { it.isLowerCase() }
            if (last != null && l.at == last.at + 1 && minOf(l.size, last.size) >= maxOf(l.size, last.size) * (if (capitals) 0.6f else 0.85f) && capitals == last.text.none { it.isLowerCase() }) out.last() += l
            else out += mutableListOf(l)
        }
        return out
    }

    /** Capitals are for covers; a list of books reads better without them. */
    private fun cased(title: String): String {
        if (title.any { it.isLowerCase() }) return title
        return title.split(' ').mapIndexed { i, word ->
            val small = word.lowercase()
            val bare = small.trim { !it.isLetter() }
            val form = written[bare]?.let { small.replace(bare, it) } ?: small
            if (i == 0) form.replaceFirstChar { it.uppercase() } else form
        }.joinToString(" ")
    }

    // endregion

    companion object {
        private val notLetters = Regex("[^\\p{L}'’-]+")
        internal fun plain(s: String) = s.map(::fold).joinToString("").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

        /** "P E N T R U" is a word with room between its letters. */
        internal fun tidy(s: String): String {
            val t = s.trim().replace(Regex("\\s+"), " ")
            val parts = t.split(' ')
            return if (parts.size >= 3 && parts.all { it.length == 1 && it[0].isLetter() }) parts.joinToString("") else t
        }

        private val particles = setOf("de", "van", "von", "der", "den", "la", "du", "da", "di", "al", "ten", "le")
        /** Said of the author. */
        private val claimed = Regex("^(?:(?:de|by|autor|author|scris de|written by)\\s*:?\\s+|(?:copyright\\s*)?(?:©|\\(c\\))\\s*(?:\\d{4}[\\s,–-]*)*(?:de|by)?\\s*)(\\p{Lu}.*)$", RegexOption.IGNORE_CASE)
        /** Said of somebody else who worked on the book. */
        private val others = Regex("(?:tradu|translat|editor|edit(?:at|ed)|redact|corect|copert|cover|design|prefa|cuv[aâ]nt|foreword|tehnored|ilustra|illustrat|coordonat|consilier|director|tip[aă]r|print|revizu|revis|dedic)", RegexOption.IGNORE_CASE)
        private val notTitles = Regex("^(?:editura|edition|editia|copyright|isbn|cuprins|contents|table of contents|traducere|www|http|toate drepturile|all rights|capitolul|chapter|introducere|introduction|prefata|preface|cuvant inainte|foreword|seria|series|volumul|volume)\\b|\\b(?:isbn|www|http|com|org)\\b")
        private val notNames = setOf(
            "editura", "press", "books", "book", "publishing", "publishers", "ministries", "ministry", "biserica", "church", "doctrina", "traducere", "capitolul", "chapter", "introducere", "introduction",
            "copyright", "cuprins", "contents", "prefata", "preface", "partea", "part", "biblia", "bible", "sfanta", "scriptura", "scripture", "evanghelia", "gospel", "dumnezeu", "god", "isus", "iisus", "jesus", "hristos",
            "cristos", "christ", "duhul", "spirit", "domnul", "lord", "romania", "bucuresti", "cluj", "napoca", "oradea", "timisoara", "wheaton", "illinois", "london", "new", "york", "grand", "rapids", "michigan", "united", "states",
            "editia", "edition", "seria", "series", "volumul", "volume", "studiu", "study", "ghid", "guide", "the", "and", "of", "for", "to", "in", "on", "with", "a", "an", "what", "why", "how", "is", "si", "sau", "pentru", "din",
            "despre", "cu", "pe", "ce", "cum", "cine", "noul", "vechiul", "testament", "all", "rights", "reserved", "toate", "drepturile", "rezervate", "house", "media", "group", "international", "society", "societatea", "asociatia", "fundatia", "foundation", "university", "universitatea", "institute", "institutul",
        )
    }
}

/** What can be made of the name of a file when a book does not tell its own. */
object FileName {
    private val ends = setOf("web", "final", "print", "tipar", "bt", "ebook", "pdf", "epub", "site", "online", "interior", "corectat", "low", "hq", "hd")
    private val parts = Regex("[-_+.\\s]+")

    /** True for "114-pentru-oile-mele-macarthur-web", which no one would write as a title. */
    fun isRaw(title: String): Boolean = title.isNotBlank() && (('_' in title) || (' ' !in title.trim() && title.count { it == '-' } >= 2) || Regex("(?i)\\.(pdf|docx?|indd|qxd|epub|rtf)$").containsMatchIn(title) || Regex("^\\d+[-_ ]\\p{Ll}+[-_ ]\\p{Ll}+.*").matches(title))

    fun words(name: String): List<String> {
        val all = name.replace(Regex("(?i)\\.(pdf|docx?|indd|qxd|epub|rtf|txt)$"), "").replace(Regex("\\(\\d+\\)"), " ").split(parts).filter { it.isNotEmpty() }
        return all.dropLastWhile { it.lowercase() in ends || Regex("(?i)v?\\d{1,2}").matches(it) && all.size > 3 }.let { if (it.size > 2 && it[0].all(Char::isDigit)) it.drop(1) else it }.ifEmpty { all }
    }

    /** "Pentru oile mele macarthur" out of "114-pentru-oile-mele-macarthur-web"; a name written for people stays. */
    fun title(name: String): String = if (isRaw(name)) words(name).joinToString(" ").replaceFirstChar { it.uppercase() } else name
}
