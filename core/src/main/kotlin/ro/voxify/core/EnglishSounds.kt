package ro.voxify.core

import java.text.Normalizer

/**
 * Turns English text into the sounds that Kokoro was trained on. The words come from the dictionaries of misaki, the rules for their endings and
 * for how they lean on each other are written after it (both Apache 2.0); names and rare words that are in no dictionary are read by rules learned from
 * the ones that are. See tools/pronunciation.
 */
class EnglishSounds private constructor(private val british: Boolean) {
    private val words = Dictionary("en-${if (british) "gb" else "us"}.txt")
    private val letters: Map<String, String> = lines("en-${if (british) "gb" else "us"}-letters.txt").associate { it.substringBefore(' ') to it.substringAfter(' ') }
    private val schwaI = if (british) "ɪ" else "ᵻ"

    /** [spaced] when a space follows. */
    private class Token(val text: String, val spaced: Boolean) {
        var sounds: String? = null
        val isWord get() = text[0].isLetter() || text[0] == '\''
    }

    /** What the next word sounds like at its beginning: null at a pause or the end. */
    private class Next(val vowel: Boolean?, val isTo: Boolean)

    /** One string for each sentence of [text], which has been through [SpeechText]. */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        var now = ArrayList<Token>()
        fun end(mark: String) {
            say(now).trim().trimEnd(',', ';', ':', '—', ' ').takeIf { s -> s.any { it.isLetter() } }?.let { out += it + if (it.last() in ".?!…") "" else mark }
            now = ArrayList()
        }
        val plain = numbersAsWords(text.replace('’', '\'').replace('‘', '\''))
        val found = token.findAll(plain).toList()
        found.forEachIndexed { i, m ->
            val t = m.value
            val next = found.getOrNull(i + 1)
            when {
                // "U.S." and "p.m.", which may also end the sentence.
                t[0].isLetter() && '.' in t -> { now += Token(t, true); if (t.last() == '.' && t.length > 2 && (next == null || next.value == "\n" || t[0].isLowerCase() && next.value[0].isUpperCase())) end(".") }
                t[0].isLetter() -> {
                    val spaced = next == null || next.range.first > m.range.last + 1
                    val parts = t.split(inner).filter { it.isNotEmpty() }
                    parts.forEachIndexed { k, part -> now += Token(part, spaced && k == parts.lastIndex) }
                }
                '?' in t -> end(if (now.isEmpty()) "" else "?")
                '!' in t -> end("!")
                t == "." || t == "\n" -> end(".")
                t[0] in ".…" -> if (next?.value?.first()?.isLowerCase() == true) now += Token("…", true) else end("…")
                t == "\"" || t == "“" || t == "”" -> Unit
                t[0] in ",;:" -> now += Token(t, true)
                t.trim() == "-" || t.trim()[0] in "–—" -> now += Token("—", true)
                else -> now += Token(",", true)
            }
        }
        // A piece of a long sentence must not sound finished.
        end(if (plain.trimEnd().lastOrNull()?.let { it in ",;:" } == true) "," else ".")
        return out
    }

    private fun say(tokens: List<Token>): String {
        // From the end, because "the" and "to" depend on the sound that follows.
        var next = Next(null, false)
        val past = tokens.any { it.text.lowercase().let { w -> w in pastWords || w.length > 4 && w.endsWith("ed") } }
        var i = tokens.lastIndex
        while (i >= 0) {
            // Joined words such as "well-known" are said as one.
            var from = i
            while (from > 0 && !tokens[from - 1].spaced && tokens[from - 1].isWord && tokens[from].isWord) from--
            for (k in i downTo from) {
                val t = tokens[k]
                if (!t.isWord) { t.sounds = t.text; next = Next(null, false); continue }
                val ps = word(t.text, kind(tokens, k, past), next)
                t.sounds = ps
                next = Next(ps.firstOrNull { it in VOWELS || it in CONSONANTS }?.let { it in VOWELS } ?: next.vowel, t.text.lowercase() == "to")
            }
            if (from < i) lighten(tokens.subList(from, i + 1))
            i = from - 1
        }
        val out = StringBuilder()
        for (t in tokens) {
            if (!t.isWord) {
                if (out.trimEnd().let { it.isEmpty() || it.last() in PAUSES }) continue
                while (out.last() == ' ') out.setLength(out.length - 1)
            }
            out.append(t.sounds)
            if (t.spaced || !t.isWord) out.append(' ')
        }
        return out.toString()
    }

    /** Only one half of the parts of a joined word keep their full stress. */
    private fun lighten(parts: List<Token>) {
        val heard = parts.filter { !it.sounds.isNullOrEmpty() }
        if (heard.size == 2 && heard[0].text.length == 1) { heard[1].sounds = stress(heard[1].sounds!!, -0.5); return }
        if (heard.size < 2 || heard.count { MAIN in it.sounds!! } <= (heard.size + 1) / 2) return
        heard.sortedWith(compareBy({ MAIN in it.sounds!! }, { it.sounds!!.sumOf { c -> if (c in LONG) 2L else 1L } })).take(heard.size / 2).forEach { it.sounds = stress(it.sounds!!, -0.5) }
    }

    /** Whether a word that is said in two ways ("record", "live") is a thing, a doing or a quality here, from the words around it. */
    private fun kind(tokens: List<Token>, at: Int, past: Boolean): String {
        val w = tokens[at].text.lowercase()
        if ('|' !in (words[w] ?: words[w.removeSuffix("s")] ?: return "")) return ""
        val before = (at - 1 downTo 0).asSequence().map { tokens[it] }.takeWhile { it.isWord }.map { it.text.lowercase() }.take(3).toList()
        val p = before.firstOrNull().orEmpty()
        val after = tokens.getOrNull(at + 1)?.takeIf { it.isWord }?.text?.lowercase().orEmpty()
        if (w == "read" || w == "reread") return when {
            p in having || before.getOrNull(1) in having && p in adverbs -> "VBD"
            p in helpers || p == "to" || before.getOrNull(1) in helpers && (p in pronouns || p in adverbs) -> ""
            p in setOf("he", "she", "it") || p.isNotEmpty() && p !in pronouns && past -> "VBD"
            past -> "VBD"
            else -> ""
        }
        if (w == "wound") return if (p in pronouns || p == "and" || after in setOf("up", "round", "around", "its", "his", "her", "through", "down", "along")) "VBD" else ""
        return when {
            p == "to" -> if (before.getOrNull(1) in setOf("close", "due", "according", "next", "up", "back")) "NOUN" else "VERB"
            p in helpers || p in pronouns -> if (p in having) "ADJ" else "VERB"
            p in adverbs && (before.getOrNull(1) in helpers || before.getOrNull(1) in pronouns || before.getOrNull(1) == "to") -> "VERB"
            p in degrees || p in being -> "ADJ"
            p in determiners || p.endsWith("'s") -> if (after.isNotEmpty() && after !in small && w.endsWith("ate")) "ADJ" else "NOUN"
            p in prepositions -> "NOUN"
            // "They live", "men who object to it"
            after in determiners || after in setOf("him", "them", "me", "us", "it") -> "VERB"
            w.endsWith("s") && after in setOf("in", "with", "to", "on", "at") -> "VERB"
            p.endsWith("al") || p.endsWith("ous") || p.endsWith("ful") || p.endsWith("ive") -> "NOUN"
            else -> ""
        }
    }

    private fun word(raw: String, kind: String, next: Next): String {
        if ('.' in raw) return spelled(raw.lowercase().filter { it.isLetter() }).orEmpty()
        val lower = raw.lowercase()
        when (lower) {
            "a" -> if (raw == "a" || next.vowel != null) return "ɐ"
            "an" -> return "ɐn"
            "am" -> return if (next.vowel == null) words["am"]!!.substringBefore('|') else "ɐm"
            "i" -> return "${LESSER}I"
            "to" -> return when (next.vowel) { null -> words["to"]!!.substringBefore('|'); false -> "tə"; true -> "tʊ" }
            "the" -> return if (next.vowel == true) "ði" else "ðə"
            "used" -> return look("used", if (next.isTo) "VBD" else "", next)!!
        }
        val capitals = raw.length > 1 && raw.all { it.isUpperCase() || it == '\'' }
        val weight = if (raw == lower) null else if (capitals) 2.0 else 0.5
        if (capitals && (raw.length <= 5 && words[raw] == null && words[lower] == null || lower in initials)) spelled(lower)?.let { return it }
        words[raw]?.takeIf { raw != lower && raw.length > 1 }?.let { return stress(pick(it, kind, next), weight) }
        return known(lower, kind, next, weight) ?: stress(unknown(lower), weight)
    }

    private fun pick(entry: String, kind: String, next: Next): String {
        if ('|' !in entry) return entry
        val ways = entry.split('|')
        val wanted = if (next.vowel == null && ways.any { it.startsWith("None=") }) "None" else kind
        return ways.firstOrNull { it.startsWith("$wanted=") }?.substringAfter('=') ?: ways[0]
    }

    private fun look(w: String, kind: String, next: Next): String? = words[w]?.let { pick(it, kind, next) }

    /** A word from the dictionary, or one with a regular ending. */
    private fun known(w: String, kind: String, next: Next, weight: Double?): String? {
        look(w, kind, next)?.let { return stress(it, weight) }
        // "beginnings" has two endings; "closed" is made of the verb.
        fun stem(s: String, by: Double? = weight, way: String = kind) = if (s.length > 1) look(s, way, next)?.let { stress(it, by) } ?: if (s.endsWith("ing")) known(s, way, next, by) else null else null
        if (w.endsWith("s'") || w.endsWith("'")) known(w.dropLast(1), kind, next, weight)?.let { return it }
        if (w.endsWith("'s")) (known(w.dropLast(2), kind, next, weight))?.let { return plural(it) }
        if (w.length > 2 && w.endsWith("s") && !w.endsWith("ss")) stem(w.dropLast(1))?.let { return plural(it) }
        if (w.length > 4 && w.endsWith("ies")) stem(w.dropLast(3) + "y")?.let { return plural(it) }
        if (w.length > 4 && w.endsWith("es")) stem(w.dropLast(2))?.let { return plural(it) }
        if (w.endsWith("ed")) stem(w.dropLast(1), way = "VERB")?.let { return pastOf(it) }
        if (w.endsWith("ed") && !w.endsWith("eed")) stem(w.dropLast(2), way = "VERB")?.let { return pastOf(it) }
        if (w.length > 4 && w.endsWith("ied")) stem(w.dropLast(3) + "y")?.let { return pastOf(it) }
        if (w.endsWith("ed") && w.length > 5 && w[w.length - 3] == w[w.length - 4]) stem(w.dropLast(3))?.let { return pastOf(it) }
        if (w.endsWith("ing")) {
            val by = weight ?: 0.5
            (stem(w.dropLast(3), by, "VERB") ?: stem(w.dropLast(3) + "e", by, "VERB") ?: if (doubledIng.containsMatchIn(w)) stem(w.dropLast(4), by, "VERB") else null)?.let { s -> ing(s)?.let { return it } }
        }
        return null
    }

    private fun plural(s: String) = s + when (s.last()) { in "ptkfθ" -> "s"; in "szʃʒʧʤ" -> schwaI + "z"; else -> "z" }

    private fun pastOf(s: String) = when {
        s.last() in "pkfθʃsʧ" -> s + "t"
        s.last() == 'd' -> s + schwaI + "d"
        s.last() != 't' -> s + "d"
        british || s.length < 2 -> s + "ɪd"
        s[s.length - 2] in FLAPPING -> s.dropLast(1) + "ɾᵻd"
        else -> s + "ᵻd"
    }

    private fun ing(s: String): String? = when {
        british && s.last() in "əː" -> s + "ɹɪŋ"
        !british && s.length > 1 && s.last() == 't' && s[s.length - 2] in FLAPPING -> s.dropLast(1) + "ɾɪŋ"
        else -> s + "ɪŋ"
    }

    /** "FBI", with the weight on the last letter. */
    private fun spelled(w: String): String? {
        val each = w.filter { it != '\'' }.map { (words[it.uppercase()] ?: return null).substringBefore('|') }
        val light = stress(each.joinToString(""), 0.0)
        val at = light.lastIndexOf(LESSER)
        return if (at < 0) light else light.substring(0, at) + MAIN + light.substring(at + 1)
    }

    /** Names and rare words: first as a known word with something before or after it, then letter by letter. */
    private fun unknown(w: String): String {
        val none = Next(false, false)
        fun part(s: String) = if (s.length > 2) known(s, "", none, null) else null
        // The American dictionary has no "colour" and "grey".
        if (!british) for ((from, to) in spellings) from.replace(w, to).takeIf { it != w }?.let { s -> known(s, "", none, null)?.let { return it } }
        for ((end, sound) in endings) if (w.length > end.length + 2 && w.endsWith(end)) {
            val s = w.dropLast(end.length)
            (part(s) ?: part(s + "e") ?: if (s.endsWith("i")) part(s.dropLast(1) + "y") else null)?.let { return it + sound }
        }
        for ((start, sound) in beginnings) if (w.length > start.length + 3 && w.startsWith(start)) part(w.drop(start.length))?.let { return sound + it }
        // Two whole words, the longer the better: "moonboat".
        for (cut in w.length - 4 downTo 4) {
            val a = part(w.take(cut)) ?: continue
            val b = part(w.drop(cut)) ?: continue
            return a + stress(b, -0.5)
        }
        val plain = Normalizer.normalize(w, Normalizer.Form.NFD).mapNotNull { foreign[it] ?: it.takeIf { c -> c in 'a'..'z' }?.toString() }.joinToString("")
        if (plain.isEmpty()) return ""
        if (plain != w) known(plain, "", none, null)?.let { return it }
        if (plain.none { it in "aeiouy" }) spelled(plain)?.let { return it }
        return byLetters(plain)
    }

    /** The longest surroundings of a letter that were seen decide how it sounds. */
    private fun byLetters(w: String): String {
        val s = "^^^^^$w$$$$$"
        val out = StringBuilder()
        for (i in w.indices) {
            for ((l, r) in AROUND) {
                val sound = letters[s.substring(i + 5 - l, i + 5) + "." + s.substring(i + 5, i + 6 + r)] ?: continue
                out.append(sound)
                break
            }
        }
        for (k in out.length - 1 downTo 1) if (out[k] == out[k - 1] && out[k] in CONSONANTS) out.deleteCharAt(k)
        val first = out.indexOf(MAIN.toString())
        if (first >= 0) return out.substring(0, first + 1) + out.substring(first + 1).replace(MAIN, LESSER)
        if (LESSER in out) return out.toString().replaceFirst(LESSER, MAIN)
        val vowel = out.indexOfFirst { it in VOWELS && it != 'ə' }.takeIf { it >= 0 } ?: out.indexOfFirst { it in VOWELS }
        return if (vowel < 0) out.toString() else out.insert(vowel, MAIN).toString()
    }

    companion object {
        private const val MAIN = 'ˈ'
        private const val LESSER = 'ˌ'
        private const val LONG = "AIOQWYʤʧ"
        private const val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻɐ"
        private const val CONSONANTS = "bdfhjklmnpstvwzðŋɡɹɾʃʒʤʧθ"
        private const val FLAPPING = "AIOWYiuæɑəɛɪɹʊʌ"
        private const val PAUSES = ",;:.!?…—"
        private val AROUND = listOf(5 to 5, 4 to 4, 3 to 4, 3 to 3, 2 to 3, 2 to 2, 1 to 2, 1 to 1, 0 to 1, 0 to 0)

        private val token = Regex("(?<![\\p{L}'])\\p{L}(?:\\.\\s?\\p{L})+\\.(?!\\p{L})|(?<![\\p{L}'])(?!I\\.)\\p{Lu}\\.(?=\\s\\p{Lu}\\p{Ll})|[\\p{L}\\p{M}]+(?:'[\\p{L}\\p{M}]+)*(?:s'(?![\\p{L}]))?|[.!?…]+|\\n|[,;:]|\\s[–—-]+\\s|[–—]|--+|[()\\[\\]]|[\"“”]")
        /** Where one written word is two spoken ones: "McDonald" stays whole, "ChatGPT" does not. */
        private val inner = Regex("(?<=\\p{Ll}{2})(?=\\p{Lu}{2})")
        private val doubledIng = Regex("([bcdgklmnprstvxz])\\1ing$|cking$")

        private val pronouns = setOf("i", "you", "we", "they", "he", "she", "who", "that", "which", "people", "men")
        private val helpers = setOf("will", "would", "shall", "should", "can", "could", "may", "might", "must", "do", "does", "did", "not", "don't", "didn't", "doesn't", "won't", "can't", "couldn't", "wouldn't", "cannot", "let", "let's", "i'll", "you'll", "he'll", "she'll", "we'll", "they'll", "i'd", "we'd", "they'd", "he'd", "she'd", "please", "never", "shan't", "shouldn't", "mustn't")
        private val having = setOf("have", "has", "had", "having", "was", "were", "been", "be", "is", "are", "being", "i've", "you've", "we've", "they've", "hadn't", "haven't", "hasn't", "wasn't")
        private val being = setOf("is", "are", "was", "were", "be", "been", "being", "seem", "seemed", "looked", "became", "become", "am", "it's", "that's")
        private val adverbs = setOf("never", "always", "often", "just", "also", "once", "only", "now", "already", "then", "ever", "still", "even", "all", "both", "first", "again", "really", "simply", "soon", "sometimes", "hardly", "not")
        private val degrees = setOf("very", "so", "more", "most", "too", "quite", "rather", "less", "as", "how")
        private val determiners = setOf("a", "an", "the", "this", "these", "those", "my", "your", "his", "her", "its", "our", "their", "whose", "no", "some", "any", "every", "each", "another", "one", "two", "three", "many", "several", "few", "other", "own", "first", "last", "new", "old", "good", "great", "little", "same", "such")
        private val prepositions = setOf("of", "in", "for", "with", "by", "from", "on", "at", "into", "under", "without", "between", "upon", "against", "through", "after", "before")
        private val small = determiners + prepositions + pronouns + setOf("and", "or", "but", "to", "as", "is", "was", "are", "were", "has", "had", "have", "would", "will", "it", "him", "them", "than", "if", "when")
        private val pastWords = setOf("was", "were", "had", "said", "went", "came", "saw", "told", "took", "gave", "did", "didn't", "yesterday", "thought", "knew", "found", "got", "made", "wrote", "sat", "stood", "began", "felt")
        /** Said letter by letter in capitals although they look like words. */
        private val initials = setOf("us")
        private val spellings = listOf(Regex("our(?=$|s$|ed$|ing$|able$|ful|less|ite)") to "or", Regex("grey") to "gray", Regex("is(?=e$|es$|ed$|ing$|er$|ation)") to "iz", Regex("ys(?=e$|ed$|ing$)") to "yz", Regex("tre(?=$|s$)") to "ter", Regex("ll(?=ed$|ing$|er$|ers$)") to "l", Regex("ogue$") to "og", Regex("ae|oe") to "e", Regex("nce$") to "nse")
        private val endings = listOf("lessness" to "ləsnəs", "fulness" to "fᵊlnəs", "iness" to "inəs", "ingly" to "ɪŋli", "ness" to "nəs", "less" to "ləs", "like" to "lˌIk", "ment" to "mənt", "ship" to "ʃˌɪp", "ful" to "fᵊl", "ish" to "ɪʃ", "able" to "əbᵊl", "ly" to "li", "ism" to "ˌɪzəm", "er" to "əɹ", "ers" to "əɹz")
        private val beginnings = listOf("counter" to "kˌWntəɹ", "under" to "ˌʌndəɹ", "super" to "sˌupəɹ", "inter" to "ˌɪntəɹ", "over" to "ˌOvəɹ", "anti" to "ˌænti", "semi" to "sˌɛmi", "non" to "nˌɑn", "out" to "ˌWt", "mis" to "mɪs", "pre" to "pɹi", "un" to "ʌn", "re" to "ɹi")
        private val foreign = mapOf('ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "th", 'þ' to "th", 'ı' to "i")

        /** American and British; each is read when it is first needed. */
        val american by lazy { EnglishSounds(false) }
        val english by lazy { EnglishSounds(true) }

        private fun open(name: String) = EnglishSounds::class.java.getResourceAsStream("/ro/voxify/core/$name")!!
        private fun lines(name: String) = open(name).bufferedReader().readLines().filter { it.isNotEmpty() }

        /** Gives a word less stress (below 0) or makes sure it has some; what misaki calls apply_stress. */
        internal fun stress(ps: String, by: Double?): String {
            fun put(mark: Char): String {
                val at = ps.indexOfFirst { it in VOWELS }
                return if (at < 0) ps else ps.substring(0, at) + mark + ps.substring(at)
            }
            val none = MAIN !in ps && LESSER !in ps
            return when {
                by == null -> ps
                by == -1.0 || by <= 0.0 && MAIN in ps -> ps.replace(LESSER.toString(), "").replace(MAIN, LESSER)
                by in 0.0..1.0 && none -> put(LESSER)
                by >= 1.0 && MAIN !in ps && !none -> ps.replace(LESSER, MAIN)
                by > 1.0 && none -> put(MAIN)
                else -> ps
            }
        }

        private val money = Regex("([$£€])\\s?(\\d+)(?:\\.(\\d{2})(?!\\d))?(?:\\s(hundred|thousand|million|billion|trillion)\\b)?")
        private val moneyNames = mapOf("$" to ("dollar" to "cent"), "£" to ("pound" to "pence"), "€" to ("euro" to "cent"))
        private val clock = Regex("(?<![\\d:.])(\\d{1,3}):(\\d{1,3})(?![\\d:])")
        private val ordinal = Regex("(?<![\\d.])(\\d+)(?:st|nd|rd|th)\\b")
        private val decade = Regex("(?<!\\d)'?(\\d{2}|\\d{4})'?s\\b")
        private val decimal = Regex("(?<![\\d.])(\\d+)\\.(\\d+)(?![\\d]|\\.\\d)")
        private val whole = Regex("\\d+")
        private val letterDigit = Regex("(?<=\\p{L})-?(?=\\d)|(?<=\\d)-?(?=\\p{L})")
        private val signs = mapOf('%' to " percent", '&' to " and ", '+' to " plus ", '=' to " equals ", '@' to " at ", '°' to " degrees", '§' to " section ", '½' to " a half", '¼' to " a quarter", '¾' to " three quarters")

        /** Numbers the way they are read aloud: years in pairs, money with its name, "3:16" as two numbers. */
        fun numbersAsWords(text: String): String {
            var s = text
            if (s.any { it in signs }) s = buildString { for (c in s) append(signs[c] ?: c) }
            if (s.none { it in '0'..'9' }) return s
            s = money.replace(s) { m ->
                val (sign, amount, cents, size) = m.destructured
                val (one, part) = moneyNames.getValue(sign)
                val big = "${cardinal(amount)}${if (cents.isNotEmpty() && size.isNotEmpty()) " point " + digits(cents.trimEnd('0').ifEmpty { "0" }) else ""}${if (size.isNotEmpty()) " $size" else ""} $one${if (amount == "1" && size.isEmpty()) "" else "s"}"
                if (size.isNotEmpty() || cents.isEmpty() || cents.toInt() == 0) big
                else (if (amount.all { it == '0' }) "" else "$big and ") + "${cardinal(cents)} $part${if (cents.toInt() == 1 || part == "pence") "" else "s"}"
            }
            s = clock.replace(s) { m -> m.destructured.let { (a, b) -> cardinal(a) + when { b == "00" -> " o'clock"; b.length == 2 && b[0] == '0' -> " oh ${cardinal(b)}"; else -> " " + cardinal(b) } } }
            s = ordinal.replace(s) { m -> ordinalOf(m.groupValues[1]) }
            s = decade.replace(s) { m -> m.groupValues[1].let { n -> if (n.length == 4 || n[1] == '0') (if (n.length == 4) year(n.toInt()) else cardinal(n)).let { w -> if (w.endsWith("y")) w.dropLast(1) + "ies" else w + "s" } else m.value } }
            s = decimal.replace(s) { m -> "${cardinal(m.groupValues[1])} point ${digits(m.groupValues[2])}" }
            s = letterDigit.replace(s, " ")
            return whole.replace(s) { m ->
                val n = m.value
                when {
                    n.length > 12 || n.length > 1 && n[0] == '0' -> digits(n)
                    n.length == 4 && (n.toInt() in 1100..1999 || n.toInt() in 2010..2099) -> year(n.toInt())
                    else -> cardinal(n)
                }
            }
        }

        private fun digits(n: String) = n.map { if (it == '0') "zero" else Numbers.en(it - '0') }.joinToString(" ")
        private fun year(n: Int): String {
            if (n % 1000 < 10) return cardinal(n.toString())
            val rest = n % 100
            return Numbers.en(n / 100) + " " + when { rest == 0 -> "hundred"; rest < 10 -> "oh ${Numbers.en(rest)}"; else -> Numbers.en(rest) }
        }
        private fun cardinal(text: String): String {
            val n = text.toLongOrNull() ?: return digits(text)
            if (n < 1000) return Numbers.en(n.toInt())
            val parts = ArrayList<String>()
            for ((size, name) in listOf(1_000_000_000_000L to "trillion", 1_000_000_000L to "billion", 1_000_000L to "million", 1000L to "thousand")) (n / size % 1000).toInt().let { if (it > 0) parts += "${Numbers.en(it)} $name" }
            (n % 1000).toInt().let { if (it > 0) parts += Numbers.en(it) }
            return parts.joinToString(" ")
        }
        private fun ordinalOf(text: String): String {
            val n = text.toLongOrNull() ?: return digits(text)
            if (n < 1000) return Numbers.enOrdinal(n.toInt())
            val rest = (n % 1000).toInt()
            return if (rest == 0) cardinal(text) + "th" else cardinal((n - rest).toString()) + " " + Numbers.enOrdinal(rest)
        }

        /** A sorted list of words kept as the bytes it is read from; as a map it would take ten times the memory. */
        private class Dictionary(name: String) {
            private val bytes = open(name).use { it.readBytes() }
            private val found = HashMap<String, String?>()

            @Synchronized
            operator fun get(word: String): String? {
                if (found.size > 5000) found.clear()
                return found.getOrPut(word) { find(word.toByteArray()) }
            }

            private fun find(word: ByteArray): String? {
                var low = 0
                var high = bytes.size
                while (low < high) {
                    var from = (low + high) / 2
                    while (from > low && bytes[from - 1] != NEWLINE) from--
                    var k = 0
                    while (k < word.size && bytes[from + k] == word[k]) k++
                    val here = bytes[from + k]
                    val order = if (k == word.size) (if (here == SPACE) 0 else 1) else (here.toInt() and 255).compareTo(word[k].toInt() and 255).let { if (here == SPACE) -1 else it }
                    var to = from + k
                    while (bytes[to] != NEWLINE) to++
                    when {
                        order == 0 -> return String(bytes, from + k + 1, to - from - k - 1)
                        order < 0 -> low = to + 1
                        else -> high = from
                    }
                }
                return null
            }

            private companion object {
                const val NEWLINE = '\n'.code.toByte()
                const val SPACE = ' '.code.toByte()
            }
        }
    }
}
