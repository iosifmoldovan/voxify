@file:Suppress("unused")

package android.os

import platform.Foundation.NSProcessInfo

object SystemClock {
    fun elapsedRealtime(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()
    fun uptimeMillis() = elapsedRealtime()
}
object Build { object VERSION { const val SDK_INT = 30 } }
object Process { private val start = SystemClock.elapsedRealtime(); fun getStartElapsedRealtime() = start }
class Looper private constructor() { companion object { private val main = Looper(); fun getMainLooper() = main } }
