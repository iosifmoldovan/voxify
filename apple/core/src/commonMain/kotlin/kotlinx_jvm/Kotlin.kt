@file:Suppress("unused")

package kotlin

import kotlin.math.pow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

// Everything here is seen without an import on Java.
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
annotation class Synchronized
typealias Volatile = kotlin.concurrent.Volatile

object Math {
    fun round(v: Float): Int = kotlin.math.floor(v + 0.5f).toInt()
    fun round(v: Double): Long = kotlin.math.floor(v + 0.5).toLong()
    fun pow(a: Double, b: Double): Double = a.pow(b)
}

object Integer {
    fun highestOneBit(n: Int): Int = n.takeHighestOneBit()
}

object System {
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
    private val start = kotlin.time.TimeSource.Monotonic.markNow()
    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
}

class InterruptedException : Exception()

fun Throwable.initCause(cause: Throwable): Throwable = also { it.addSuppressed(cause) }

/** Tests name classes the way Java does. */
val <T : Any> kotlin.reflect.KClass<T>.java: kotlin.reflect.KClass<T> get() = this

private val outside = Dispatchers.Default.limitedParallelism(4)
/** Apple has no pool for waiting threads; a share of the usual one does the same. */
val Dispatchers.IO: CoroutineDispatcher get() = outside

fun String.toBigIntegerOrNull(): BigNumber? = if (isNotEmpty() && all { it.isDigit() }) BigNumber(trimStart('0')) else null
/** A whole number of any length, for putting names of files in order. */
class BigNumber(private val digits: String) : Comparable<BigNumber> {
    override fun compareTo(other: BigNumber) = compareValuesBy(this, other, { it.digits.length }, { it.digits })
}
