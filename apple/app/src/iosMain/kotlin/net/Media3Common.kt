@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.media3.common

import android.net.Uri
import com.google.common.util.concurrent.ListenableFuture

/** The words in which the player of Voxify speaks to a system. On Apple devices [ro.voxify.app.apple.LockScreen] listens to them. */
object C { const val USAGE_MEDIA = 1; const val AUDIO_CONTENT_TYPE_SPEECH = 1; const val WAKE_MODE_NETWORK = 2; const val TIME_UNSET = Long.MIN_VALUE + 1; const val INDEX_UNSET = -1 }

class AudioAttributes private constructor() { class Builder { fun setUsage(n: Int) = this; fun setContentType(n: Int) = this; fun build() = AudioAttributes() } }
class PlaybackParameters(val speed: Float)
class PlaybackException(cause: Throwable?) : Exception(cause?.message, cause)

class MediaItem internal constructor(val mediaId: String, val uri: Uri?, val metadata: MediaMetadata?) {
    class Builder { private var id = ""; private var data: MediaMetadata? = null; fun setMediaId(s: String) = apply { id = s }; fun setMediaMetadata(m: MediaMetadata) = apply { data = m }; fun build() = MediaItem(id, null, data) }
    companion object { fun fromUri(uri: String) = MediaItem("", Uri.parse(uri), null) }
}

class MediaMetadata private constructor(val title: String, val artist: String, val album: String, val art: Uri?) {
    class Builder {
        private var title = ""; private var artist = ""; private var album = ""; private var art: Uri? = null
        fun setTitle(s: String) = apply { title = s }
        fun setArtist(s: String) = apply { artist = s }
        fun setAlbumTitle(s: String) = apply { album = s }
        fun setAlbumArtist(s: String) = this
        fun setArtworkUri(u: Uri?) = apply { art = u }
        fun setTrackNumber(n: Int) = this
        fun setMediaType(n: Int) = this
        fun build() = MediaMetadata(title, artist, album, art)
    }
    companion object { const val MEDIA_TYPE_AUDIO_BOOK_CHAPTER = 1 }
}

interface Player {
    class Events
    interface Listener {
        fun onEvents(p: Player, events: Events) {}
        fun onPlaybackStateChanged(state: Int) {}
        fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {}
        fun onPlayerError(error: PlaybackException) {}
    }
    class Commands private constructor(private val all: Set<Int>) {
        fun buildUpon() = Builder().addAll(*all.toIntArray())
        class Builder { private val all = HashSet<Int>(); fun addAll(vararg n: Int) = apply { n.forEach { all += it } }; fun build() = Commands(all) }
    }
    companion object {
        const val STATE_IDLE = 1; const val STATE_BUFFERING = 2; const val STATE_READY = 3; const val STATE_ENDED = 4
        const val PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST = 1
        const val COMMAND_PLAY_PAUSE = 1; const val COMMAND_PREPARE = 2; const val COMMAND_STOP = 3; const val COMMAND_SEEK_TO_DEFAULT_POSITION = 4; const val COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM = 5
        const val COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM = 6; const val COMMAND_SEEK_TO_PREVIOUS = 7; const val COMMAND_SEEK_TO_NEXT_MEDIA_ITEM = 8; const val COMMAND_SEEK_TO_NEXT = 9; const val COMMAND_SEEK_TO_MEDIA_ITEM = 10
        const val COMMAND_SEEK_BACK = 11; const val COMMAND_SEEK_FORWARD = 12; const val COMMAND_SET_SPEED_AND_PITCH = 13; const val COMMAND_GET_CURRENT_MEDIA_ITEM = 16; const val COMMAND_GET_TIMELINE = 17
        const val COMMAND_GET_METADATA = 18; const val COMMAND_CHANGE_MEDIA_ITEMS = 20; const val COMMAND_GET_AUDIO_ATTRIBUTES = 21; const val COMMAND_SET_MEDIA_ITEM = 31; const val COMMAND_RELEASE = 32
    }
}

abstract class SimpleBasePlayer(looper: android.os.Looper) : Player {
    class MediaItemData private constructor(val metadata: MediaMetadata?, val durationMs: Long) {
        class Builder(uid: Any) {
            private var data: MediaMetadata? = null; private var us = 0L
            fun setMediaItem(i: MediaItem) = this
            fun setMediaMetadata(m: MediaMetadata) = apply { data = m }
            fun setDurationUs(n: Long) = apply { us = n }
            fun setIsSeekable(b: Boolean) = this
            fun build() = MediaItemData(data, us / 1000)
        }
    }
    class State private constructor(val items: List<MediaItemData>, val index: Int, val wants: Boolean, val state: Int, val position: () -> Long, val speed: Float, val back: Long, val forward: Long) {
        class Builder {
            private var items = emptyList<MediaItemData>(); private var index = 0; private var wants = false; private var state = Player.STATE_IDLE; private var position: () -> Long = { 0 }; private var speed = 1f; private var back = 15_000L; private var forward = 15_000L
            fun setAvailableCommands(c: Player.Commands) = this
            fun setPlayWhenReady(b: Boolean, reason: Int) = apply { wants = b }
            fun setPlaybackState(n: Int) = apply { state = n }
            fun setPlaybackSuppressionReason(n: Int) = this
            fun setPlaylist(l: List<MediaItemData>) = apply { items = l }
            fun setCurrentMediaItemIndex(n: Int) = apply { index = n }
            fun setContentPositionMs(at: () -> Long) = apply { position = at }
            fun setPlaybackParameters(p: PlaybackParameters) = apply { speed = p.speed }
            fun setAudioAttributes(a: AudioAttributes) = this
            fun setSeekBackIncrementMs(n: Long) = apply { back = n }
            fun setSeekForwardIncrementMs(n: Long) = apply { forward = n }
            fun build() = State(items, index, wants, state, position, speed, back, forward)
        }
    }

    protected abstract fun getState(): State
    protected abstract fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*>
    protected abstract fun handlePrepare(): ListenableFuture<*>
    protected abstract fun handleStop(): ListenableFuture<*>
    protected abstract fun handleSetPlaybackParameters(parameters: PlaybackParameters): ListenableFuture<*>
    protected abstract fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*>
    protected abstract fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*>
    protected abstract fun handleRelease(): ListenableFuture<*>

    /** Told of every change, as the lock screen has to be. */
    var onState: ((State) -> Unit)? = null
    protected fun invalidateState() { onState?.invoke(getState()) }
    val isPlaying: Boolean get() = getState().let { it.wants && it.state == Player.STATE_READY }
    fun play() { handleSetPlayWhenReady(true) }
    fun pause() { handleSetPlayWhenReady(false) }
    fun seek(command: Int, ms: Long = C.TIME_UNSET) { handleSeek(C.INDEX_UNSET, ms, command) }
}
