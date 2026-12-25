package java.util.concurrent

enum class TimeUnit(private val s: Long) { SECONDS(1), MINUTES(60); fun toSeconds(n: Long) = n * s }
