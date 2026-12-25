package ro.voxify.core

// These run for every line or paragraph of a book. They are written by hand because each use of a regex on Android
// hands a copy of the text to native code.

private const val BREAK_MARKS = "*⁂•~·#–—-"

/** "* * *", "—", "###" and the like: up to seven ornaments and nothing else. */
internal fun isSceneBreak(text: String): Boolean {
    var marks = 0
    for (c in text) {
        if (c.isWhitespace()) continue
        if (c !in BREAK_MARKS || ++marks > 7) return false
    }
    return marks > 0
}

/** Runs of blanks become one space; line breaks stay, without blanks around them. */
internal fun squeeze(text: String, keepLines: Boolean = false): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        when {
            keepLines && c == '\n' -> {
                if (out.endsWith(' ')) out.setLength(out.length - 1)
                out.append('\n')
            }
            c.isWhitespace() || c == '\u00A0' -> if (out.isNotEmpty() && out.last() != ' ' && !(keepLines && out.last() == '\n')) out.append(' ')
            else -> out.append(c)
        }
    }
    return out.trimEnd().trim('\n', ' ').toString()
}

/** "Plecarea 12": the text ends in a number of up to four digits and is more than that number. */
internal fun endsInNumber(text: String): Boolean {
    val end = text.trimEnd()
    val digits = end.length - end.trimEnd { it.isDigit() }.length
    return digits in 1..4 && digits < end.length
}
