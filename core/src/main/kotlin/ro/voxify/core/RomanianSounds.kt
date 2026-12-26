package ro.voxify.core

import java.text.Normalizer

/**
 * Turns Romanian text into the sounds that offline voices of the Piper family were trained on: IPA, with the marks of stress before the vowel.
 * Written for Voxify, so that no speech library with a licence of its own has to come with the app.
 *
 * Letters nearly always sound the same in Romanian; what cannot be read off the page is the stress. It comes from a table of word endings that gives
 * the right place for every one of the 269 000 word forms it was made from, and a good guess for the others. See tools/pronunciation.
 */
class RomanianSounds private constructor(
    /** An ending, with "^" for the start of the word, to how far from the end the stressed letter is. The longest that fits wins. */
    private val stress: Map<String, Int>,
    /** Groups of vowels to how they sound, the most usual first. */
    private val vowels: Map<String, List<String>>,
    /** Small words that lean on their neighbours. */
    private val weak: Map<String, String>,
) {
    private val longest = stress.keys.maxOf { it.length }

    /** One string for each sentence of [text], which has to be free of digits and abbreviations: see [SpeechText]. */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        val now = StringBuilder()
        /** The last word, which is stressed before a pause even when it is a small one. */
        var last = ""
        fun close(mark: String) {
            if (last.isNotEmpty()) { now.append(stressed(last)); last = "" }
            if (now.isNotEmpty() && now.last() !in ",;:. ") now.append(mark)
        }
        fun end(mark: String) {
            close(mark)
            if (now.any { it.isLetter() }) out += now.toString().trim().trimEnd(',', ';', ':').let { if (it.last() in ".?!") it else "$it$mark" }
            now.clear()
        }
        for (m in token.findAll(numbersAsWords(text))) {
            val t = m.value
            when {
                t[0].isLetter() -> for (part in t.split(camel).flatMap(::parts)) {
                    val sounds = word(part)
                    if (sounds.isEmpty()) continue
                    if (last.isNotEmpty()) now.append(last).append(' ')
                    else if (now.isNotEmpty() && now.last() != ' ') now.append(' ')
                    last = sounds
                }
                '?' in t -> end("?")
                '!' in t -> end("!")
                t[0] == '.' && t.length == 1 -> end(".")
                // Three dots in the middle of a sentence are a hesitation.
                t[0] in ".…" -> if (startsLower(text, m)) close(",") else end(".")
                t[0] == '\n' -> end(".")
                t[0] == ':' || t[0] == ';' -> close(t.take(1))
                else -> close(",")
            }
        }
        // A piece of a long sentence must not sound finished.
        end(if (text.trimEnd().lastOrNull()?.let { it in ",;:" } == true) "," else ".")
        return out
    }

    private fun startsLower(text: String, m: MatchResult) = m.next()?.value?.first()?.isLowerCase() == true

    /** "s-a", "într-un" and "spune-mi" are said as one word; "nord-vest" is two. */
    private fun parts(t: String): List<String> {
        val pieces = t.split('-').filter { it.isNotEmpty() }
        return when {
            pieces.size < 2 -> pieces
            pieces.all { it.length > 3 } || pieces.any { acronym(it) } -> pieces
            else -> listOf(pieces.joinToString("-"))
        }
    }

    private fun acronym(w: String) = w.length > 1 && w.all { it.isUpperCase() }

    private fun word(raw: String): String {
        if (acronym(raw) && !raw.contains('-') && !readable(raw)) {
            val spelled = raw.lowercase().mapNotNull { names[it] }
            // Letter by letter, or "TVA" would end in the "ea" of "avea".
            return spelled.mapIndexed { k, name -> sounds(name, if (k == spelled.lastIndex) name.indexOfFirst { it in LETTERS } else -1) }.joinToString("")
        }
        val w = plain(raw.lowercase())
        if (w.isEmpty()) return ""
        weak[w]?.let { return it }
        if ('-' !in w) return sounds(w, stressOf(w))
        // Only the main part of a joined word is stressed, where it would be on its own.
        val pieces = w.split('-')
        val main = pieces.indices.filter { pieces[it] !in weak && pieces[it].count { c -> c in LETTERS } > 0 && pieces[it].length > 2 }.maxByOrNull { pieces[it].length }
        val whole = pieces.joinToString("")
        if (main == null) return sounds(whole, -1)
        return sounds(whole, pieces.take(main).sumOf { it.length } + stressOf(pieces[main]))
    }

    /** "NATO" and "ONU" are said as words, "TVA" and "CFR" letter by letter. */
    private fun readable(w: String): Boolean {
        val v = w.map { it.lowercaseChar() in LETTERS }
        return w.length >= 3 && v.count { it } * 5 >= w.length * 2 && v.zipWithNext().none { (a, b) -> !a && !b && w.length < 5 } || v.all { it } && w.length > 2
    }

    /** Foreign letters and doubled ones, as a Romanian reader would say them. */
    private fun plain(w: String): String {
        val s = StringBuilder()
        for (c in w) {
            if (c in "ăâîșț-" || c in 'a'..'z') s.append(c)
            else when (c) {
                'ş' -> s.append('ș'); 'ţ' -> s.append('ț'); 'ß' -> s.append('s'); 'ł' -> s.append('l'); 'ø' -> s.append('o'); 'æ', 'œ' -> s.append('e'); 'đ' -> s.append('d')
                'ç', 'č', 'ć' -> s.append(if (c == 'ç') "s" else "ci"); 'š' -> s.append('ș'); 'ž' -> s.append('j'); 'ñ' -> s.append("ni"); 'ö' -> s.append('o'); 'ü' -> s.append('i')
                else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().let { if (it in 'a'..'z') s.append(it) }
            }
        }
        return s.toString().replace("sh", "ș").replace("ph", "f").replace("th", "t").replace("ck", "k").replace(doubled) { if (it.value == "cc" && w.getOrNull(it.range.last + 1)?.let { n -> n in "ei" } == true) "cc" else it.value.take(1) }.replace(yBeforeVowel, "i").replace('y', 'i')
    }

    private fun stressOf(w: String): Int {
        val s = "^$w"
        for (from in maxOf(0, s.length - longest)..s.length) stress[s.substring(from)]?.let { back ->
            val at = w.length - back
            if (w.getOrNull(at)?.let { it in LETTERS } == true) return at
        }
        return w.indexOfLast { it in LETTERS }
    }

    /** [stressed] is the letter that carries the stress, or -1. */
    private fun sounds(w: String, stressed: Int): String {
        val out = StringBuilder()
        var i = 0
        while (i < w.length) {
            var to = i
            val vowel = w[i] in LETTERS
            while (to < w.length && (w[to] in LETTERS) == vowel) to++
            if (vowel) out.append(vowelGroup(w, i, to, if (stressed in i until to) stressed - i else -1)) else consonants(w, i, to, out)
            i = to
        }
        return lesserStress(out.toString(), w)
    }

    private fun consonants(w: String, from: Int, to: Int, out: StringBuilder) {
        val next = w.getOrNull(to)
        val soft = next == 'e' || next == 'i'
        var i = from
        while (i < to) {
            val last = i == to - 1
            val x = if (last) null else w[i + 1]
            when (val c = w[i]) {
                'c' -> if (x == 'h') { out.append('k'); i++ } else out.append(if (last && soft) "tʃ" else "k")
                'g' -> if (x == 'h' && i + 2 == to && soft) { out.append('ɡ'); i++ } else out.append(if (last && soft) "dʒ" else "ɡ")
                'ș' -> out.append('ʃ')
                'ț' -> out.append("ts")
                'j' -> out.append('ʒ')
                'q' -> out.append('k')
                'x' -> out.append(if (last && next != null && from == 1 && w[0] == 'e') "ɡz" else "ks")
                'n' -> out.append(if (x == 'g') 'ŋ' else 'n')
                'r' -> out.append(if (last && next != null && out.isNotEmpty() && !firm(w, i)) 'ɾ' else 'r')
                else -> out.append(c)
            }
            i++
        }
    }

    /** The "r" that closes a noun stays as it is before an ending: "autorul", "lucruri". */
    private fun firm(w: String, r: Int): Boolean {
        val rest = w.substring(r)
        return rest in firmEndings || (rest == "ri" || rest == "rile" || rest == "rilor") && w.getOrNull(r - 1) == 'u' || w == "fără" || w == "oră"
    }

    private fun vowelGroup(w: String, from: Int, to: Int, stressed: Int): String {
        val group = w.substring(from, to)
        val before = w.getOrNull(from - 1)
        val end = to == w.length
        if (group.length == 1) return single(w, group[0], from, end, stressed == 0)
        // After "c" and "g" an "i" or "e" may only be there to soften them.
        val soft = if (before != null && before in "cg" && group[0] in "ei") "s" else ""
        val edge = if (from == 0) "^" else ""
        val known = listOf("$edge$group${if (end) "$" else ""}$soft", "$group${if (end) "$" else ""}$soft", "$group$soft", "$group${if (end) "$" else ""}", group).firstNotNullOfOrNull { vowels[it] }
        if (known != null) {
            // A word of one syllable leaves no choice.
            if (stressed >= 0 && w.indices.none { it !in from until to && w[it] in LETTERS }) known.firstOrNull { STRESS in it }?.let { return it }
            if (stressed < 0) known.firstOrNull { STRESS !in it }?.let { return it }
            else known.firstOrNull { carries(it, group, stressed) }?.let { return it }
            if (stressed < 0) return known.first().replace(STRESS.toString(), "")
            known.firstOrNull { STRESS !in it }?.let { plain -> mark(plain, group, stressed)?.let { return it } }
        }
        return group.indices.joinToString("") { k ->
            val c = group[k]
            val glide = k != stressed && (c == 'i' && k > 0 || c == 'u' && k > 0)
            if (glide) (if (c == 'i') "ɪ" else "ʊ") else (if (k == stressed) STRESS.toString() else "") + plainVowel(c)
        }
    }

    private fun single(w: String, c: Char, at: Int, end: Boolean, stressed: Boolean): String {
        val sound = plainVowel(c)
        val before = w.getOrNull(at - 1)
        if (c != 'i' || before == null) return if (stressed) "$STRESS$sound" else sound
        val hard = before in "cgh"
        if (!end) {
            val plural = w.length - at in 3..4 && (w.endsWith("ile") || w.endsWith("ilor")) && !hard && !(before == 'r' && w.getOrNull(at - 2) == 'u') && at > 2
            return (if (plural) "ʲ" else "") + (if (stressed) STRESS.toString() else "") + "i"
        }
        val cluster = before in "lr" && w.getOrNull(at - 2)?.let { it !in LETTERS && it !in "lr" } == true
        return when {
            stressed -> if (hard || before == 's' || before == 'r' && w[at - 2] == 'u' || w.count { it in LETTERS } == 1) "${STRESS}i" else "ʲ${STRESS}i"
            cluster || w.length < 3 -> "i"
            hard || before == 'r' && w.getOrNull(at - 2) == 'u' -> "ʲ"
            else -> "ʲʲ"
        }
    }

    /** Whether the mark in [sounds] stands where letter [stressed] of [group] is heard. "ea" and "oa" are one syllable, so either letter will do. */
    private fun carries(sounds: String, group: String, stressed: Int): Boolean {
        val at = sounds.indexOf(STRESS)
        if (at < 0) return false
        val letter = letterAt(sounds.replace(STRESS.toString(), ""), group, at)
        return letter == stressed || group.getOrNull(letter) in listOf('e', 'o') && group.getOrNull(letter + 1) == 'a' && stressed == letter + 1
    }

    /** Which letter of [group] makes the sound at [at]. */
    private fun letterAt(sounds: String, group: String, at: Int): Int {
        var letter = -1
        for (k in 0..at.coerceAtMost(sounds.lastIndex)) {
            val s = sounds[k]
            // "ʲ" after "i" belongs to it.
            if (s == 'ʲ' || s == 'j' && letter in group.indices && group[letter] == 'i' && k > 0 && sounds[k - 1] in "iɪ") continue
            letter++
        }
        // Letters that only soften the consonant before them are silent.
        val silent = (group.length - sounds.count { it != 'ʲ' }).coerceAtLeast(0)
        return letter + if (silent > 0 && sounds.firstOrNull() !in listOf('i', 'j', 'e')) silent else 0
    }

    private fun mark(sounds: String, group: String, stressed: Int): String? {
        val at = sounds.indices.firstOrNull { sounds[it] in NUCLEI && letterAt(sounds, group, it) == stressed } ?: return null
        return sounds.substring(0, at) + STRESS + sounds.substring(at)
    }

    private fun plainVowel(c: Char) = when (c) { 'ă' -> "ə"; 'â', 'î' -> "ɨ"; else -> c.toString() }

    /** Long words have a lighter beat besides the main one. */
    private fun lesserStress(sounds: String, w: String): String {
        val main = sounds.indexOf(STRESS)
        if (main < 0) return sounds
        // "ea" and "oa" are one beat.
        val places = sounds.indices.filter { sounds[it] in NUCLEI && !(sounds[it] == 'a' && it > 0 && sounds[it - 1] in "eɔ") }
        val strong = places.indexOfFirst { it > main }
        val marks = ArrayList<Int>()
        // "re" is said lightly, as a prefix or not.
        if (strong >= 2 && !w.startsWith("re")) marks += places[0]
        if (strong >= 4) marks += places[2]
        val after = places.size - strong - 1
        if (after == 2 && places.last() >= sounds.length - 2 && sounds.last() in "aəeoɪ" && sounds[places.last() - 1].let { it !in NUCLEI && it !in "jwʊɪʲ" }) marks += places.last()
        if (after == 3) marks += places[strong + 2]
        val out = StringBuilder(sounds)
        for (at in marks.distinct().sortedDescending()) out.insert(at, LESSER)
        if (after == 1 && w.endsWith('i') && out.endsWith("ʲʲ")) out.insert(out.length - 1, LESSER)
        return out.toString()
    }

    private fun stressed(sounds: String): String {
        if (STRESS in sounds) return sounds
        if (LESSER in sounds) return sounds.replaceFirst(LESSER, STRESS)
        val at = sounds.indexOfFirst { it in NUCLEI }
        return if (at < 0) sounds else sounds.substring(0, at) + STRESS + sounds.substring(at)
    }

    companion object {
        private const val LETTERS = "aăâîeiou"
        private const val NUCLEI = "aəɨeiouyɔ"
        private const val STRESS = 'ˈ'
        private const val LESSER = 'ˌ'
        private val firmEndings = setOf("rul", "rului")
        private val doubled = Regex("([bcdfgjklmnprstvzșț])\\1")
        private val yBeforeVowel = Regex("y(?=[aeiou])")
        private val token = Regex("[\\p{L}\\p{M}]+(?:[-'’][\\p{L}\\p{M}]+)*|[.!?…]+|\\n|[,;:]|\\s[–—-]+\\s|[()\\[\\]]")
        private val names = mapOf(
            'a' to "a", 'ă' to "ă", 'â' to "â", 'b' to "be", 'c' to "ce", 'd' to "de", 'e' to "e", 'f' to "ef", 'g' to "ge", 'h' to "haș", 'i' to "i", 'î' to "î", 'j' to "je",
            'k' to "ka", 'l' to "el", 'm' to "em", 'n' to "en", 'o' to "o", 'p' to "pe", 'q' to "chiu", 'r' to "er", 's' to "es", 'ș' to "șe", 't' to "te", 'ț' to "țe",
            'u' to "u", 'v' to "ve", 'w' to "dublu ve", 'x' to "ics", 'y' to "igrec", 'z' to "ze",
        )
        /** "ChatGPT", "eMag". */
        private val camel = Regex("(?<=\\p{Ll})(?=\\p{Lu})")
        private val digits = Regex("\\d+")
        private val letterDigit = Regex("(?<=\\p{L})(?=\\d)|(?<=\\d)(?=\\p{L})")

        /** Read once, from files that come with the app. */
        val instance: RomanianSounds by lazy {
            fun lines(name: String) = RomanianSounds::class.java.getResourceAsStream("/ro/voxify/core/$name")!!.bufferedReader().readLines().filter { it.isNotEmpty() }
            RomanianSounds(
                lines("ro-stress.txt").associate { it.substringBefore(' ') to it.substringAfter(' ').toInt() },
                lines("ro-vowels.txt").associate { l -> l.split(' ').let { it[0] to it.drop(1) } },
                lines("ro-weak.txt").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            )
        }

        /** What [SpeechText] leaves in digits, because other voices read those by themselves. */
        fun numbersAsWords(text: String): String =
            if (text.none { it in '0'..'9' }) text
            else digits.replace(letterDigit.replace(text, " ")) { m ->
                val n = m.value
                when {
                    n.length > 12 || n.length > 1 && n[0] == '0' -> n.map { Numbers.ro(it - '0') }.joinToString(" ")
                    else -> large(n.toLong())
                }
            }

        private fun large(n: Long): String {
            fun group(count: Long, one: String, many: String) = when {
                count == 0L -> ""
                count == 1L -> "un $one"
                else -> Numbers.ro(count.toInt(), true) + (if (count >= 20 && count % 100 !in 1..19) " de " else " ") + many
            }
            if (n < 1_000_000) return Numbers.ro(n.toInt())
            val rest = (n % 1_000_000).toInt()
            return listOf(group(n / 1_000_000_000, "miliard", "miliarde"), group(n / 1_000_000 % 1000, "milion", "milioane"), if (rest == 0) "" else Numbers.ro(rest)).filter { it.isNotEmpty() }.joinToString(" ")
        }
    }
}
