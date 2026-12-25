@file:Suppress("unused")

package androidx.media3.exoplayer.upstream

interface LoadErrorHandlingPolicy { class LoadErrorInfo(val exception: Exception, val errorCount: Int) }
open class DefaultLoadErrorHandlingPolicy : LoadErrorHandlingPolicy {
    /** A second and more, longer each time; after three attempts it is given up. */
    open fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long = if (info.errorCount > 3) androidx.media3.common.C.TIME_UNSET else info.errorCount * 1000L
}
