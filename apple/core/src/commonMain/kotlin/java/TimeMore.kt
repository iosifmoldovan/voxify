package java.time.format

import java.time.LocalDate
import java.util.Locale

class DateTimeFormatter private constructor(private val pattern: String, private val locale: Locale) {
    internal fun write(d: LocalDate): String {
        val names = if (locale.language == "ro") listOf("ianuarie", "februarie", "martie", "aprilie", "mai", "iunie", "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie")
        else listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        return pattern.replace("yyyy", d.year.toString()).replace(Regex("\\bd\\b"), d.dayOfMonth.toString()).replace("MMMM", names[d.monthValue - 1])
    }
    companion object { fun ofPattern(pattern: String, locale: Locale = Locale.getDefault()) = DateTimeFormatter(pattern, locale) }
}
