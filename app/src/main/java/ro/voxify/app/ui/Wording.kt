package ro.voxify.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import ro.voxify.app.data.Book
import ro.voxify.app.data.RestoreResult
import ro.voxify.core.Goal
import ro.voxify.core.ReadingPlan
import ro.voxify.core.TodayPlan

private val romanian = Locale.forLanguageTag("ro-RO")

/** Romanian puts "de" between the number and the noun from 20 on, except after 1–19 endings. */
private fun needsDe(n: Long) = n >= 20 && n % 100 !in 1..19

fun count(n: Long, one: String, many: String): String = if (n == 1L) "1 $one" else if (needsDe(n)) "$n de $many" else "$n $many"

fun thousands(n: Long): String = "%,d".format(Locale.US, n).replace(',', '.')
fun characters(n: Long): String = if (n == 1L) "1 caracter" else thousands(n) + (if (needsDe(n)) " de" else "") + " caractere"

fun nextChapters(n: Int): String = if (n == 1) "Următorul capitol" else "Următoarele ${count(n.toLong(), "capitol", "capitole")}"

fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern(if (year == LocalDate.now().year) "d MMMM" else "d MMMM yyyy", romanian))
fun Long.prettyDate(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate().pretty()

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun minutesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_MINUTE - 1) / ReadingPlan.CHARS_PER_MINUTE
fun pagesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_PAGE - 1) / ReadingPlan.CHARS_PER_PAGE
fun duration(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h" + if (minutes % 60 == 0L) "" else " ${minutes % 60} min"
fun percent(f: Float): String = "${(f * 100).toInt()}%"

private fun amount(chars: Long, joint: String, audio: Boolean) = if (audio) duration(minutesOf(chars)) else "${count(pagesOf(chars), "pagină", "pagini")}$joint${duration(minutesOf(chars))}"

fun goalText(goal: Goal?): String = when (goal) {
    null -> "Alege un termen sau un timp pe zi"
    is Goal.ByDate -> "Până pe ${goal.deadline.pretty()}"
    is Goal.PerDay -> "${count(goal.minutes.toLong(), "minut", "minute")} pe zi"
}

/** What a goal means in practice, before it is saved. */
fun previewText(goal: Goal, plan: TodayPlan, audio: Boolean = false): String =
    if (goal is Goal.ByDate) "Înseamnă cam ${amount(plan.targetChars, " sau ", audio)} pe zi." else "O termini în jur de ${plan.finishDate?.pretty()}."

fun deadlineText(goal: Goal, plan: TodayPlan): String = when {
    plan.overdue -> "Termenul a trecut. Alege altă dată."
    goal is Goal.PerDay -> "O termini în jur de ${plan.finishDate?.pretty()}"
    else -> "Termen: ${plan.finishDate?.pretty()}"
}

fun todayText(plan: TodayPlan, audio: Boolean = false): String = "Azi: ${amount(plan.remainingChars, ", cam ", audio)}"

/** One bar of the week, for people who hear the chart instead of seeing it. */
fun dayText(day: LocalDate, read: Long, heard: Long): String =
    if (read + heard == 0L) "${day.pretty()}: nimic" else "${day.pretty()}: ${count(read, "minut citit", "minute citite")}, ${count(heard, "minut ascultat", "minute ascultate")}"

fun restoredText(r: RestoreResult): String {
    val back = "Am adus înapoi ${count(r.notes.toLong(), "notiță", "notițe")} și progresul pentru ${count(r.books.toLong(), "carte", "cărți")}."
    return if (r.missing.isEmpty()) back
    else "$back Lipsesc din bibliotecă: ${r.missing.take(3).joinToString(", ") { "„$it”" }}${if (r.missing.size > 3) " și altele" else ""}. Adaugă-le și adu copia din nou."
}

fun formatName(book: Book): String = if (book.isAudio) "Audiobook" else book.format.name

fun times(n: Int): String = if (needsDe(n.toLong())) "de $n de ori" else "de $n ori"

fun silenceText(paragraphs: Int, skip: Boolean): String = when {
    skip -> if (paragraphs == 1) "Vocea va sări peste acest paragraf." else "Vocea va sări peste paragrafele alese."
    else -> if (paragraphs == 1) "Vocea va citi acest paragraf." else "Vocea va citi paragrafele alese."
}
