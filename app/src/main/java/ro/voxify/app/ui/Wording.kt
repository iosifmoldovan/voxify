package ro.voxify.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import ro.voxify.app.Texts
import ro.voxify.app.data.Book
import ro.voxify.app.data.RestoreResult
import ro.voxify.app.tr
import ro.voxify.core.Goal
import ro.voxify.core.ReadingPlan
import ro.voxify.core.TodayPlan

/** Romanian puts "de" between the number and the noun from 20 on, except after 1–19 endings. */
private fun needsDe(n: Long) = !Texts.english && n >= 20 && n % 100 !in 1..19

fun count(n: Long, one: String, many: String): String = if (n == 1L) "1 $one" else if (needsDe(n)) "$n de $many" else "$n $many"

fun thousands(n: Long): String = "%,d".format(Locale.US, n).let { if (Texts.english) it else it.replace(',', '.') }
fun characters(n: Long): String = if (n == 1L) tr("1 caracter", "1 character") else thousands(n) + (if (needsDe(n)) " de" else "") + tr(" caractere", " characters")

fun nextChapters(n: Int): String = if (n == 1) tr("Următorul capitol", "The next chapter") else tr("Următoarele ${count(n.toLong(), "capitol", "capitole")}", "The next ${count(n.toLong(), "chapter", "chapters")}")

fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern(if (year == LocalDate.now().year) tr("d MMMM", "MMMM d") else tr("d MMMM yyyy", "MMMM d, yyyy"), Texts.locale))
fun Long.prettyDate(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate().pretty()

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun minutesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_MINUTE - 1) / ReadingPlan.CHARS_PER_MINUTE
fun pagesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_PAGE - 1) / ReadingPlan.CHARS_PER_PAGE
fun duration(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h" + if (minutes % 60 == 0L) "" else " ${minutes % 60} min"
fun percent(f: Float): String = "${(f * 100).toInt()}%"

private fun amount(chars: Long, joint: String, audio: Boolean) = if (audio) duration(minutesOf(chars)) else tr("${count(pagesOf(chars), "pagină", "pagini")}$joint${duration(minutesOf(chars))}", "${count(pagesOf(chars), "page", "pages")}$joint${duration(minutesOf(chars))}")

fun goalText(goal: Goal?): String = when (goal) {
    null -> tr("Alege un termen sau un timp pe zi", "Choose a deadline or a daily time")
    is Goal.ByDate -> tr("Până pe ${goal.deadline.pretty()}", "By ${goal.deadline.pretty()}")
    is Goal.PerDay -> tr("${count(goal.minutes.toLong(), "minut", "minute")} pe zi", "${count(goal.minutes.toLong(), "minute", "minutes")} a day")
}

/** What a goal means in practice, before it is saved. */
fun previewText(goal: Goal, plan: TodayPlan, audio: Boolean = false): String =
    if (goal is Goal.ByDate) tr("Înseamnă cam ${amount(plan.targetChars, " sau ", audio)} pe zi.", "That's about ${amount(plan.targetChars, " or ", audio)} a day.") else tr("O termini în jur de ${plan.finishDate?.pretty()}.", "You'll finish around ${plan.finishDate?.pretty()}.")

fun deadlineText(goal: Goal, plan: TodayPlan): String = when {
    plan.overdue -> tr("Termenul a trecut. Alege altă dată.", "The deadline has passed. Choose another date.")
    goal is Goal.PerDay -> tr("O termini în jur de ${plan.finishDate?.pretty()}", "You'll finish around ${plan.finishDate?.pretty()}")
    else -> tr("Termen: ${plan.finishDate?.pretty()}", "Deadline: ${plan.finishDate?.pretty()}")
}

fun todayText(plan: TodayPlan, audio: Boolean = false): String = tr("Azi: ${amount(plan.remainingChars, ", cam ", audio)}", "Today: ${amount(plan.remainingChars, ", about ", audio)}")

/** One bar of the week, for people who hear the chart instead of seeing it. */
fun dayText(day: LocalDate, read: Long, heard: Long): String =
    if (read + heard == 0L) tr("${day.pretty()}: nimic", "${day.pretty()}: nothing") else tr("${day.pretty()}: ${count(read, "minut citit", "minute citite")}, ${count(heard, "minut ascultat", "minute ascultate")}", "${day.pretty()}: ${count(read, "minute read", "minutes read")}, ${count(heard, "minute listened", "minutes listened")}")

fun restoredText(r: RestoreResult): String {
    val back = tr("Am adus înapoi ${count(r.notes.toLong(), "notiță", "notițe")} și progresul pentru ${count(r.books.toLong(), "carte", "cărți")}.", "Restored ${count(r.notes.toLong(), "note", "notes")} and the progress of ${count(r.books.toLong(), "book", "books")}.")
    return if (r.missing.isEmpty()) back
    else tr("$back Lipsesc din bibliotecă: ${r.missing.take(3).joinToString(", ") { "„$it”" }}${if (r.missing.size > 3) " și altele" else ""}. Adaugă-le și adu copia din nou.", "$back Missing from your library: ${r.missing.take(3).joinToString(", ") { "“$it”" }}${if (r.missing.size > 3) " and others" else ""}. Add them and restore the copy again.")
}

fun formatName(book: Book): String = if (book.isAudio) "Audiobook" else book.format.name

fun times(n: Int): String = if (needsDe(n.toLong())) tr("de $n de ori", "$n times") else tr("de $n ori", "$n times")

fun silenceText(paragraphs: Int, skip: Boolean): String = when {
    skip -> if (paragraphs == 1) tr("Vocea va sări peste acest paragraf.", "The voice will skip this paragraph.") else tr("Vocea va sări peste paragrafele alese.", "The voice will skip the chosen paragraphs.")
    else -> if (paragraphs == 1) tr("Vocea va citi acest paragraf.", "The voice will read this paragraph.") else tr("Vocea va citi paragrafele alese.", "The voice will read the chosen paragraphs.")
}
