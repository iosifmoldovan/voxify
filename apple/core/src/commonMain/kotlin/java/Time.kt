@file:Suppress("unused")
@file:OptIn(kotlin.time.ExperimentalTime::class)

package java.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

private fun now() = kotlin.time.Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

class DayOfWeek internal constructor(val value: Int)

class LocalDate internal constructor(internal val d: kotlinx.datetime.LocalDate) : Comparable<LocalDate> {
    val year get() = d.year
    val monthValue get() = d.month.number
    val dayOfMonth get() = d.day
    val dayOfWeek get() = DayOfWeek(d.dayOfWeek.isoDayNumber)
    fun toEpochDay(): Long = d.toEpochDays().toLong()
    fun plusDays(n: Long) = LocalDate(d.plus(n, DateTimeUnit.DAY))
    fun minusDays(n: Long) = plusDays(-n)
    fun isBefore(o: LocalDate) = d < o.d
    fun isAfter(o: LocalDate) = d > o.d
    fun atTime(t: LocalTime) = LocalDateTime(d, t.t)
    fun atStartOfDay(z: ZoneId) = ZonedDateTime(LocalDateTime(d, kotlinx.datetime.LocalTime(0, 0)), z)
    fun format(f: java.time.format.DateTimeFormatter) = f.write(this)
    override fun compareTo(other: LocalDate) = d.compareTo(other.d)
    override fun equals(other: Any?) = other is LocalDate && other.d == d
    override fun hashCode() = d.hashCode()
    override fun toString() = d.toString()
    companion object {
        fun now() = LocalDate(java.time.now().date)
        fun of(y: Int, m: Int, day: Int) = LocalDate(kotlinx.datetime.LocalDate(y, m, day))
        fun ofEpochDay(n: Long) = LocalDate(kotlinx.datetime.LocalDate.fromEpochDays(n))
    }
}

class LocalTime internal constructor(internal val t: kotlinx.datetime.LocalTime) {
    val hour get() = t.hour
    val minute get() = t.minute
    companion object { fun now() = LocalTime(java.time.now().time); fun of(h: Int, m: Int) = LocalTime(kotlinx.datetime.LocalTime(h, m)) }
}

class LocalDateTime internal constructor(internal val date: kotlinx.datetime.LocalDate, internal val time: kotlinx.datetime.LocalTime) {
    internal val whole get() = kotlinx.datetime.LocalDateTime(date, time)
    fun toLocalDate() = LocalDate(date)
    companion object { fun now() = java.time.now().let { LocalDateTime(it.date, it.time) } }
}

class YearMonth private constructor(private val y: Int, private val m: Int) {
    override fun toString() = "$y-${m.toString().padStart(2, '0')}"
    companion object { fun now() = java.time.now().let { YearMonth(it.year, it.month.number) } }
}

open class ZoneId internal constructor(internal val z: TimeZone) { companion object { fun systemDefault() = ZoneId(TimeZone.currentSystemDefault()) } }
class ZoneOffset private constructor() : ZoneId(TimeZone.UTC) { companion object { val UTC = ZoneOffset() } }

class ZonedDateTime internal constructor(private val at: LocalDateTime, private val zone: ZoneId) {
    fun toLocalDate() = at.toLocalDate()
    fun toInstant() = Instant(at.whole.toInstant(zone.z).toEpochMilliseconds())
}

class Instant internal constructor(private val ms: Long) {
    fun toEpochMilli() = ms
    fun atZone(z: ZoneId) = kotlin.time.Instant.fromEpochMilliseconds(ms).toLocalDateTime(z.z).let { ZonedDateTime(LocalDateTime(it.date, it.time), z) }
    companion object { fun ofEpochMilli(ms: Long) = Instant(ms); fun now() = Instant(System.currentTimeMillis()) }
}
