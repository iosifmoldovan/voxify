package ro.tihna.core

object Language {
    private val ro = setOf("și", "si", "în", "să", "nu", "la", "de", "cu", "pe", "că", "este", "o", "un", "din", "care", "mai", "au", "fost", "lui", "sa")
    private val en = setOf("the", "and", "of", "to", "in", "is", "that", "it", "was", "he", "for", "with", "as", "his", "on", "be", "had", "at", "you", "not")

    fun detect(text: String): Lang {
        var roScore = 0
        var enScore = 0
        Regex("[\\p{L}]+").findAll(fixDiacritics(text.take(60_000)).lowercase()).forEach {
            if (it.value in ro) roScore++
            if (it.value in en) enScore++
        }
        return if (enScore > roScore) Lang.EN else Lang.RO
    }

    /** Old Romanian documents use the Turkish cedilla letters, which voices mispronounce. */
    fun fixDiacritics(text: String): String =
        if (text.none { it in "şţŞŢ" }) text
        else text.replace('ş', 'ș').replace('ţ', 'ț').replace('Ş', 'Ș').replace('Ţ', 'Ț')
}
