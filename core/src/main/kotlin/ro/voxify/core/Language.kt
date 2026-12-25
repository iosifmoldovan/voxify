package ro.voxify.core

object Language {
    private val ro = setOf("și", "si", "în", "să", "nu", "la", "de", "cu", "pe", "că", "este", "o", "un", "din", "care", "mai", "au", "fost", "lui", "sa")
    private val en = setOf("the", "and", "of", "to", "in", "is", "that", "it", "was", "he", "for", "with", "as", "his", "on", "be", "had", "at", "you", "not")

    fun detect(text: String): Lang {
        var roScore = 0
        var enScore = 0
        words(fixDiacritics(text.take(60_000)).lowercase()) {
            if (it in ro) roScore++
            if (it in en) enScore++
        }
        return if (enScore > roScore) Lang.EN else Lang.RO
    }

    /** Hand-written because Android's regex engine copies the whole text again for every match. */
    fun words(text: String, hyphenated: Boolean = false, each: (String) -> Unit) {
        var i = 0
        while (i < text.length) {
            if (!text[i].isLetter()) { i++; continue }
            val start = i
            while (i < text.length && (text[i].isLetter() || (hyphenated && text[i] == '-' && i + 1 < text.length && text[i + 1].isLetter()))) i++
            each(text.substring(start, i))
        }
    }

    /** Old Romanian documents use the Turkish cedilla letters, which voices mispronounce. */
    fun fixDiacritics(text: String): String =
        if (text.none { it in "şţŞŢ" }) text
        else text.replace('ş', 'ș').replace('ţ', 'ț').replace('Ş', 'Ș').replace('Ţ', 'Ț')
}
