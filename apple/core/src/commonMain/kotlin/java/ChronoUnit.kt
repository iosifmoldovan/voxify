package java.time.temporal

import java.time.LocalDate

enum class ChronoUnit { DAYS; fun between(a: LocalDate, b: LocalDate): Long = b.toEpochDay() - a.toEpochDay() }
