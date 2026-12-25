@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.media3.exoplayer

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.cinterop.CValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerActionAtItemEndPause
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.actionAtItemEnd
import platform.AVFoundation.audioTimePitchAlgorithm
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.forwardPlaybackEndTime
import platform.AVFoundation.pause
import platform.AVFoundation.playImmediatelyAtRate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.volume
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFoundation.AVAudioTimePitchAlgorithmTimeDomain
import platform.AVFoundation.automaticallyWaitsToMinimizeStalling
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import ro.voxify.app.apple.Sound

class DefaultLoadControl { class Builder { fun setBufferDurationsMs(a: Int, b: Int, c: Int, d: Int) = this; fun build() = DefaultLoadControl() } }

/** Plays a row of recordings one after another with the player of the system, and has the next ones made while one is heard. */
class ExoPlayer private constructor() : Player {
    class Builder(context: android.content.Context) {
        fun setLoadControl(c: DefaultLoadControl) = this
        fun setAudioAttributes(a: AudioAttributes, focus: Boolean) = this
        fun setHandleAudioBecomingNoisy(on: Boolean) = this
        fun setWakeMode(n: Int) = this
        fun build() = ExoPlayer()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sound = AVPlayer().apply { actionAtItemEnd = AVPlayerActionAtItemEndPause; automaticallyWaitsToMinimizeStalling = false }
    private val listeners = ArrayList<Player.Listener>()
    private var row: List<MediaSource> = emptyList()
    private val files = HashMap<Int, AVPlayerItem>()
    private var loading: Job? = null
    private var ahead: Job? = null
    /** Where to begin once the recording is there. */
    private var waiting: Long? = 0
    private var prepared = false

    val playbackSuppressionReason = 0
    val audioAttributes = AudioAttributes.Builder().build()
    var playbackParameters = PlaybackParameters(1f)
        private set
    var currentMediaItemIndex = 0
        private set
    var playbackState = Player.STATE_IDLE
        private set(value) { if (field == value) return; field = value; listeners.toList().forEach { it.onPlaybackStateChanged(value) }; changed() }
    var playWhenReady = false
        set(value) {
            if (field == value) return
            field = value
            if (value) Sound.begin()
            drive()
            listeners.toList().forEach { it.onPlayWhenReadyChanged(value, 1) }
            changed()
        }
    var volume: Float get() = sound.volume; set(value) { sound.volume = value }
    val isPlaying get() = playWhenReady && playbackState == Player.STATE_READY
    val currentPosition: Long get() = waiting ?: ((CMTimeGetSeconds(sound.currentTime()) * 1000).let { if (it.isNaN()) 0.0 else it }.toLong() - (row.getOrNull(currentMediaItemIndex)?.fromMs ?: 0)).coerceAtLeast(0)

    init {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { n -> if (n?.`object` == sound.currentItem) ended() }
        center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { n -> if (n?.`object` == sound.currentItem) failed(java.io.IOException("Cannot play")) }
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, NSOperationQueue.mainQueue) { n ->
            // A call, or another app that begins to play.
            if ((n?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedIntegerValue == AVAudioSessionInterruptionTypeBegan) playWhenReady = false
        }
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, NSOperationQueue.mainQueue) { n ->
            // The headphones were taken out.
            if ((n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedIntegerValue == AVAudioSessionRouteChangeReasonOldDeviceUnavailable) playWhenReady = false
        }
    }

    private fun changed() = listeners.toList().forEach { it.onEvents(this, Player.Events()) }
    fun addListener(l: Player.Listener) { listeners += l }
    fun setPlaybackSpeed(speed: Float) { if (playbackParameters.speed == speed) return; playbackParameters = PlaybackParameters(speed); drive(); changed() }

    fun setMediaSources(sources: List<MediaSource>, index: Int, ms: Long) {
        clear()
        row = sources
        currentMediaItemIndex = index
        waiting = ms
        if (prepared) load()
    }
    fun clearMediaItems() { clear(); row = emptyList(); currentMediaItemIndex = 0; waiting = 0 }
    private fun clear() { loading?.cancel(); ahead?.cancel(); files.clear(); sound.replaceCurrentItemWithPlayerItem(null) }

    fun prepare() { if (prepared && playbackState != Player.STATE_IDLE) return; prepared = true; if (row.isNotEmpty()) load() }
    fun stop() {
        if (waiting == null) waiting = currentPosition
        prepared = false
        loading?.cancel(); ahead?.cancel()
        sound.pause()
        sound.replaceCurrentItemWithPlayerItem(null)
        playbackState = Player.STATE_IDLE
    }
    fun pause() { playWhenReady = false }
    fun release() { stop() }

    fun seekTo(index: Int, ms: Long) {
        if (index !in row.indices) return
        val same = index == currentMediaItemIndex && waiting == null && sound.currentItem != null
        currentMediaItemIndex = index
        if (same) {
            sound.seekToTime(time(row[index].fromMs + ms), zero, zero)
            if (playbackState == Player.STATE_ENDED) playbackState = Player.STATE_READY
            drive(); changed()
        } else { waiting = ms; if (prepared) load() }
    }

    private suspend fun item(index: Int): AVPlayerItem = files[index] ?: run {
        val source = row[index]
        var attempt = 0
        while (true) {
            try {
                val spec = DataSpec(source.uri)
                withContext(Dispatchers.IO) { source.data.createDataSource().let { it.open(spec); it.close() } }
                val asset = AVURLAsset(NSURL.fileURLWithPath(spec.found!!.path!!), mapOf<Any?, Any>(AVURLAssetPreferPreciseDurationAndTimingKey to true))
                return@run AVPlayerItem(asset).apply { audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmTimeDomain; source.toMs?.let { forwardPlaybackEndTime = time(it) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                val wait = source.policy.getRetryDelayMsFor(LoadErrorHandlingPolicy.LoadErrorInfo(e, ++attempt))
                if (wait == C.TIME_UNSET) throw e
                delay(wait)
            }
        }
        @Suppress("UNREACHABLE_CODE") error("")
    }.also { files[index] = it }

    /** [on] when the voice only goes on to a recording that is there already, which nobody should notice. */
    private fun load(on: Boolean = false) {
        loading?.cancel(); ahead?.cancel()
        sound.pause()
        if (!on || currentMediaItemIndex !in files) playbackState = Player.STATE_BUFFERING
        val index = currentMediaItemIndex
        loading = scope.launch {
            try {
                val item = item(index)
                files.remove(index)
                sound.replaceCurrentItemWithPlayerItem(item)
                while (item.status != AVPlayerItemStatusReadyToPlay) { if (item.status == AVPlayerItemStatusFailed) throw java.io.IOException(item.error?.localizedDescription ?: "Cannot play"); delay(15) }
                val at = waiting ?: 0
                val from = row[index].fromMs + at
                if (from > 0) sound.seekToTime(time(from), zero, zero)
                waiting = null
                playbackState = Player.STATE_READY
                drive()
                // The next three are made while this one is heard.
                ahead = scope.launch { for (i in index + 1..minOf(index + 3, row.lastIndex)) try { item(i) } catch (e: CancellationException) { throw e } catch (_: Exception) { break } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
        }
    }

    private fun failed(e: Exception) {
        if (waiting == null) waiting = currentPosition
        prepared = false
        sound.pause()
        listeners.toList().forEach { it.onPlayerError(PlaybackException(e)) }
        playbackState = Player.STATE_IDLE
    }

    private fun ended() {
        if (currentMediaItemIndex < row.lastIndex) { currentMediaItemIndex++; waiting = 0; load(on = true); changed() }
        else playbackState = Player.STATE_ENDED
    }

    private fun drive() {
        if (playbackState != Player.STATE_READY) return
        if (playWhenReady) sound.playImmediatelyAtRate(playbackParameters.speed) else sound.pause()
    }

    private fun time(ms: Long): CValue<CMTime> = CMTimeMake(ms, 1000)
    private val zero get() = CMTimeMake(0, 1000)
}
