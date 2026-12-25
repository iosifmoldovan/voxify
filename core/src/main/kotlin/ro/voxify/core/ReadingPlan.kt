package ro.voxify.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

sealed interface Goal {
    data class ByDate(val deadline: LocalDate) : Goal
    data class PerDay(val minutes: Int) : Goal
}

/** @property targetChars what today asks for; @property doneChars what was already covered today. */
data class TodayPlan(val targetChars: Long, val doneChars: Long, val finishDate: LocalDate?, val overdue: Boolean) {
    val fraction: Float get() = if (targetChars <= 0) 1f else (doneChars.toFloat() / targetChars).coerceIn(0f, 1f)
    val isDone: Boolean get() = doneChars >= targetChars
    val remainingChars: Long get() = (targetChars - doneChars).coerceAtLeast(0)
}

object ReadingPlan {
    /** About 200 words a minute, close to the pace of the narrator at normal speed. */
    const val CHARS_PER_MINUTE = 1000L
    const val CHARS_PER_PAGE = 1800L

    fun today(goal: Goal, total: Long, current: Long, doneToday: Long, today: LocalDate): TodayPlan {
        val leftThisMorning = (total - current + doneToday).coerceAtLeast(0)
        return when (goal) {
            is Goal.ByDate -> {
                val days = ChronoUnit.DAYS.between(today, goal.deadline) + 1
                val target = if (days <= 1) leftThisMorning else ceil(leftThisMorning.toDouble() / days).toLong()
                TodayPlan(target, doneToday, goal.deadline, overdue = days < 1 && leftThisMorning > doneToday)
            }
            is Goal.PerDay -> {
                val daily = goal.minutes * CHARS_PER_MINUTE
                val target = minOf(daily, leftThisMorning)
                val days = if (daily == 0L) null else ceil(leftThisMorning.toDouble() / daily).toLong()
                TodayPlan(target, doneToday, days?.let { today.plusDays((it - 1).coerceAtLeast(0)) }, overdue = false)
            }
        }
    }

    /** Consecutive days with reading; a day that has only just begun does not break the streak. */
    fun streak(days: Set<LocalDate>, today: LocalDate): Int {
        var day = if (today in days) today else today.minusDays(1)
        var count = 0
        while (day in days) {
            count++
            day = day.minusDays(1)
        }
        return count
    }
}
