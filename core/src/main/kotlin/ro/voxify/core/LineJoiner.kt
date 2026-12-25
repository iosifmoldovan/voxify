package ro.voxify.core

/** Puts printed lines back together, using the book's own words to tell "deve-nit" from "într-o". */
internal class LineJoiner(lines: Sequence<String>) {
    private val vocabulary = HashMap<String, Int>()

    init {
        var broken = false
        val words = ArrayList<String>()
        for (line in lines) {
            words.clear()
            Language.words(line.lowercase(), hyphenated = true) { words += it }
            if (words.isEmpty()) continue
            // Halves of a word split between lines are not words of their own.
            val from = if (broken) 1 else 0
            broken = endsBroken(line)
            for (i in from until words.size - if (broken) 1 else 0) vocabulary.merge(words[i], 1, Int::plus)
        }
    }

    fun knows(word: String) = (vocabulary[word.lowercase()] ?: 0) > 0

    fun count(word: String) = vocabulary[word.lowercase()] ?: 0

    fun join(a: String, b: String): String = StringBuilder(a).also { append(it, b) }.toString()

    /** Adds [next] to the text in [out], mending a word that was split between them. */
    fun append(out: StringBuilder, next: String) {
        while (out.isNotEmpty() && out.last().isWhitespace()) out.setLength(out.length - 1)
        if (out.isEmpty() || next.isEmpty()) {
            out.append(next)
            return
        }
        when {
            out.last() == '\u00AD' -> out.setLength(out.length - 1)
            // "11-" + "a", "1914-" + "1918"
            out.last() == '-' && out.length > 1 && out[out.length - 2].isDigit() && next[0].isLetterOrDigit() -> Unit
            endsBroken(out) && next[0].isLetter() -> if (!keepsHyphen(out, next)) out.setLength(out.length - 1)
            else -> out.append(' ')
        }
        out.append(next)
    }

    private fun keepsHyphen(out: CharSequence, next: String): Boolean {
        if (!next[0].isLowerCase()) return true
        var start = out.length - 1
        while (start > 0 && (out[start - 1].isLetter() || out[start - 1] == '-')) start--
        val printed = out.substring(start, out.length - 1)
        val head = printed.lowercase()
        val tail = next.takeWhile { it.isLetter() }.lowercase()
        // Typesetters never leave a single letter behind: "a-" + "i", "combătut-" + "o".
        if (head.length == 1 || tail.length == 1) return true
        val whole = count(head + tail)
        val hyphened = count("$head-$tail")
        if (whole != hyphened) return hyphened > whole
        return when {
            head in elided || tail in endings -> true
            tail == "lea" -> Numbers.roman(printed) != null
            // "spunându-" + "și"
            tail in enclitics -> head.endsWith("ndu") || knows(head)
            // "drumul-" + "de-fier"
            next.getOrNull(tail.length) == '-' && knows(head) && knows(tail) -> true
            else -> head.length >= 4 && tail.length >= 4 && knows(head) && knows(tail)
        }
    }

    private companion object {
        fun endsBroken(line: CharSequence) = line.length > 1 && line.last() == '-' && line[line.length - 2].isLetter()

        val elided = setOf("într", "dintr", "printr")
        val endings = setOf("ul", "ului", "uri", "urile")
        val enclitics = setOf(
            "l", "i", "o", "le", "mi", "ți", "se", "ne", "vă", "mă", "te", "și", "s", "n", "lui", "a", "am", "ai", "ar", "au", "ați", "aș", "un",
            "meu", "mea", "tău", "ta", "său", "sa",
        )
    }
}
