package ro.voxify.core

object Numbers {
    private val romanPattern = Regex("M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})")

    private val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)

    fun roman(text: String): Int? {
        if (text.isEmpty() || text.any { it !in values } || !romanPattern.matches(text)) return null
        var sum = 0
        for (i in text.indices) {
            val v = values.getValue(text[i])
            sum += if (i + 1 < text.length && values.getValue(text[i + 1]) > v) -v else v
        }
        return sum
    }

    private val roUnits = listOf("zero", "unu", "doi", "trei", "patru", "cinci", "șase", "șapte", "opt", "nouă")
    private val roTeens = listOf(
        "zece", "unsprezece", "doisprezece", "treisprezece", "paisprezece",
        "cincisprezece", "șaisprezece", "șaptesprezece", "optsprezece", "nouăsprezece",
    )
    private val roTens = listOf("", "", "douăzeci", "treizeci", "patruzeci", "cincizeci", "șaizeci", "șaptezeci", "optzeci", "nouăzeci")

    fun ro(n: Int, feminine: Boolean = false): String {
        fun unit(d: Int) = if (feminine && d == 1) "una" else if (feminine && d == 2) "două" else roUnits[d]
        return when {
            n < 10 -> unit(n)
            n == 12 && feminine -> "douăsprezece"
            n < 20 -> roTeens[n - 10]
            n < 100 -> roTens[n / 10] + if (n % 10 == 0) "" else " și " + unit(n % 10)
            n < 1000 -> {
                val h = when (n / 100) { 1 -> "o sută"; 2 -> "două sute"; else -> roUnits[n / 100] + " sute" }
                h + if (n % 100 == 0) "" else " " + ro(n % 100, feminine)
            }
            n < 1_000_000 -> {
                val k = n / 1000
                val thousands = when {
                    k == 1 -> "o mie"
                    k < 20 -> ro(k, true) + " mii"
                    k % 100 in 1..19 -> ro(k, true) + " mii"
                    else -> ro(k, true) + " de mii"
                }
                thousands + if (n % 1000 == 0) "" else " " + ro(n % 1000, feminine)
            }
            else -> n.toString()
        }
    }

    /** The part after "al"/"a": "doilea", "nouăsprezecelea", "douăzecea". */
    fun roOrdinal(n: Int, feminine: Boolean): String {
        if (n == 1) return if (feminine) "întâia" else "întâi"
        val words = ro(n, feminine)
        val head = words.substringBeforeLast(' ', "")
        val last = words.substringAfterLast(' ')
        val ordinal = if (!feminine) {
            when (last) {
                "patru", "opt", "unu" -> last.removeSuffix("u") + "ulea"
                "sută" -> "sutălea"
                else -> last + "lea"
            }
        } else {
            when (last) {
                "două" -> "doua"
                "trei" -> "treia"
                "patru" -> "patra"
                "cinci" -> "cincea"
                "opt" -> "opta"
                "nouă" -> "noua"
                "una" -> "una"
                "sută" -> "suta"
                else -> when {
                    last.endsWith("zeci") -> last.removeSuffix("i") + "ea"
                    last.endsWith("e") -> last + "a"
                    else -> last + "a"
                }
            }
        }
        return if (head.isEmpty()) ordinal else "$head $ordinal"
    }

    private val enUnits = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val enTens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun en(n: Int): String = when {
        n < 20 -> enUnits[n]
        n < 100 -> enTens[n / 10] + if (n % 10 == 0) "" else "-" + enUnits[n % 10]
        n < 1000 -> enUnits[n / 100] + " hundred" + if (n % 100 == 0) "" else " " + en(n % 100)
        else -> n.toString()
    }

    fun enOrdinal(n: Int): String {
        val words = en(n)
        val cut = words.indexOfLast { it == '-' || it == ' ' } + 1
        val last = words.substring(cut)
        val ordinal = when (last) {
            "one" -> "first"
            "two" -> "second"
            "three" -> "third"
            "five" -> "fifth"
            "eight" -> "eighth"
            "nine" -> "ninth"
            "twelve" -> "twelfth"
            else -> if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        }
        return words.substring(0, cut) + ordinal
    }
}
