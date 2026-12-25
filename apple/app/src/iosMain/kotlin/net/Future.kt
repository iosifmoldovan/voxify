package com.google.common.util.concurrent

interface ListenableFuture<T>
private object Done : ListenableFuture<Any?>
object Futures { fun immediateVoidFuture(): ListenableFuture<*> = Done }
