package kotlinx.coroutines.guava

import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

fun CoroutineScope.future(block: suspend CoroutineScope.() -> Unit): ListenableFuture<*> { launch(block = block); return Futures.immediateVoidFuture() }
