package kotlinx.coroutines

import kotlin.coroutines.CoroutineContext

/** Threads cannot be interrupted here; the work goes on to its end and its result is dropped. */
suspend fun <T> runInterruptible(context: CoroutineContext, block: () -> T): T = withContext(context) { block() }
