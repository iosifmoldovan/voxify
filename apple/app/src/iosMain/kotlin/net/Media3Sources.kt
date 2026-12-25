@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.media3.exoplayer.source

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory

class MediaSource internal constructor(internal val uri: Uri, internal val data: DataSource.Factory, internal val policy: DefaultLoadErrorHandlingPolicy, internal val fromMs: Long = 0, internal val toMs: Long? = null)

object ProgressiveMediaSource {
    class Factory(private val data: DataSource.Factory, extractors: DefaultExtractorsFactory) {
        private var policy = DefaultLoadErrorHandlingPolicy()
        fun setLoadErrorHandlingPolicy(p: DefaultLoadErrorHandlingPolicy) = apply { policy = p }
        fun createMediaSource(item: MediaItem) = MediaSource(item.uri!!, data, policy)
    }
}

object ClippingMediaSource {
    class Builder(private val of: MediaSource) {
        private var from = 0L; private var to: Long? = null
        fun setStartPositionMs(ms: Long) = apply { from = ms }
        fun setEndPositionMs(ms: Long) = apply { to = ms }
        fun build() = MediaSource(of.uri, of.data, of.policy, from, to)
    }
}
