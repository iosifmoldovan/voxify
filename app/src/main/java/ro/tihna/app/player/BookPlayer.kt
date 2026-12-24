@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.tihna.app.player

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ro.tihna.app.data.Book
import ro.tihna.app.data.Library
import ro.tihna.app.data.OpenBook
import ro.tihna.app.data.Settings
import ro.tihna.app.data.Source
import ro.tihna.app.voice.Narrator
import ro.tihna.app.voice.NoVoiceException
import ro.tihna.core.Chunk
import ro.tihna.core.Position
import ro.tihna.core.Segment

data class NowPlaying(
    val bookId: String,
    val title: String,
    val author: String,
    val chapter: Int,
    val chapterTitle: String,
    val chapterCount: Int,
    val segment: Segment,
    val sentence: String,
    val elapsedMs: Long,
    val chapterMs: Long,
    val playing: Boolean,
    val preparing: Boolean,
    val natural: Boolean,
    val error: String?,
) {
    val position get() = Position(chapter, segment.block, segment.start)
}

sealed interface SleepTimer {
    data class At(val elapsedRealtime: Long) : SleepTimer
    data object EndOfChapter : SleepTimer
}

/**
 * Presents a book to Android as a playlist of chapters, while an inner player goes through the short
 * recordings each chapter is made of. Recordings that do not exist yet are made as they are needed.
 */
class BookPlayer(
    context: Context,
    private val library: Library,
    private val narrator: Narrator,
    private val scope: CoroutineScope,
    private val bookById: suspend (String) -> Book?,
    private val lastBook: suspend () -> Book?,
    inner: ExoPlayer? = null,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    private class Loaded(val book: Book, val open: OpenBook)

    private val player: ExoPlayer = inner ?: ExoPlayer.Builder(context)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 180_000, 250, 600).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private var loaded: Loaded? = null
    private var chapter = 0
    private var chunks: List<Chunk> = emptyList()
    private var changing = false
    private var wantsToPlay = false
    private var failure: String? = null
    private var loading: Job? = null
    private var ticker: Job? = null
    private var sinceSaved = 0
    var settings = Settings()
        set(value) {
            val voiceChanged = value.naturalVoice != field.naturalVoice || value.voice != field.voice || value.hasGoogleKey != field.hasGoogleKey
            field = value
            if (player.playbackParameters.speed != value.speed) player.setPlaybackSpeed(value.speed)
            // Recordings already queued belong to the old voice.
            if (voiceChanged) loaded?.let { l -> currentPosition()?.let { showChapter(l, it) } }
        }

    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now
    val sleep = MutableStateFlow<SleepTimer?>(null)

    private val sources = ProgressiveMediaSource.Factory(
        DataSource.Factory { ChunkSource() },
        DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
    ).setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (info.exception is NoVoiceException) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    })

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = refresh()
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) chapterEnded() }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Losing audio focus or unplugging headphones pauses the inner player directly.
                if (!changing) wantsToPlay = playWhenReady
                if (!playWhenReady) save()
            }
            override fun onPlayerError(error: PlaybackException) {
                val cause = generateSequence<Throwable>(error) { it.cause }.firstOrNull { it is NoVoiceException }
                failure = cause?.message ?: "Nu am putut pregăti acest pasaj. Apasă play ca să încerci din nou."
                wantsToPlay = false
            }
        })
    }

    // region Commands from the app

    fun play(book: Book, at: Position = book.position) = openAt(book, at, play = true)

    /** Brings back the last book, paused, after Android has closed the app. False when there is none. */
    suspend fun reopenLast(): Boolean {
        if (loaded != null) return true
        openAt(lastBook() ?: return false, play = false)
        loading?.join()
        return loaded != null
    }

    private fun openAt(book: Book, at: Position = book.position, play: Boolean) {
        loading?.cancel()
        save()
        wantsToPlay = play
        loading = scope.launch {
            val open = library.open(book.id) ?: return@launch
            val target = if (open.index.total > 0 && open.index.charsBefore(at) >= open.index.total) Position() else at
            prepareText(open, target.chapter)
            showChapter(Loaded(book, open), target)
        }
    }

    /** Working out what to say takes a moment for a long chapter, so it stays off the main thread. */
    private suspend fun prepareText(open: OpenBook, index: Int) = withContext(Dispatchers.Default) {
        if (index in open.content.chapters.indices) open.chunks(index)
    }

    fun toggle() { if (isPlaying || (wantsToPlay && failure == null)) pause() else play() }

    fun goTo(position: Position) {
        val target = loaded ?: return
        loading?.cancel()
        loading = scope.launch {
            prepareText(target.open, position.chapter)
            if (loaded === target) { showChapter(target, position); save() }
        }
    }
    /** Moves a paused voice to where reading stopped, without counting it as listening. */
    fun follow(position: Position) {
        val target = loaded ?: return
        if (!wantsToPlay && currentPosition() != position) scope.launch {
            prepareText(target.open, position.chapter)
            if (loaded === target && !wantsToPlay) showChapter(target, position)
        }
    }
    fun goToChapter(index: Int) { if (index in chapterRange()) goTo(Position(index)) }
    fun seekInChapter(ms: Long) { seekWithin(ms); save() }

    fun jump(ms: Long) {
        val target = elapsed() + ms
        val length = chapterLength()
        when {
            target < 0 && chapter > 0 -> loaded?.let { l ->
                showChapter(l, Position(chapter - 1))
                seekWithin((chapterLength() + target).coerceAtLeast(0))
            }
            target >= length && chapter < chapterRange().last -> goToChapter(chapter + 1)
            else -> seekWithin(target.coerceIn(0, length))
        }
        save()
    }

    fun close(bookId: String? = null) {
        if (bookId != null && loaded?.book?.id != bookId) return
        loading?.cancel()
        wantsToPlay = false
        loaded = null
        chunks = emptyList()
        failure = null
        sleep.value = null
        player.stop()
        player.clearMediaItems()
        refresh()
    }

    /** Text corrections change what each recording contains. */
    fun reload() {
        val current = loaded ?: return
        val at = currentPosition() ?: return
        scope.launch { library.open(current.book.id)?.let { if (loaded === current && it !== current.open) showChapter(Loaded(current.book, it), at) } }
    }

    fun isLoaded(bookId: String) = loaded?.book?.id == bookId

    // endregion

    private fun chapterRange() = loaded?.open?.content?.chapters?.indices ?: IntRange.EMPTY

    private fun showChapter(target: Loaded, at: Position) {
        var index = at.chapter
        // Contents pages and similar chapters have nothing to say.
        while (target.open.chunks(index).isEmpty() && index < target.open.content.chapters.lastIndex) index++
        val position = if (index == at.chapter) at else Position(index)
        loaded = target
        chapter = index
        chunks = target.open.chunks(index)
        failure = null
        changing = true
        val first = chunks.indexOfLast { it.start <= position }.coerceAtLeast(0)
        val offset = chunks.getOrNull(first)?.let { (lengthOf(it) * it.fractionOf(position)).toLong() } ?: 0
        player.setMediaSources(
            chunks.indices.map { i -> sources.createMediaSource(MediaItem.fromUri("tihna://${target.book.id}/$index/$i")) },
            first, offset,
        )
        player.setPlaybackSpeed(settings.speed)
        player.playWhenReady = wantsToPlay
        if (chunks.isNotEmpty()) player.prepare()
        changing = false
        refresh()
        scope.launch { prepareText(target.open, index + 1); prepareText(target.open, index - 1) }
    }

    private fun chapterEnded() {
        if (changing || chunks.isEmpty()) return
        val l = loaded ?: return
        val last = chapter >= l.open.content.chapters.lastIndex || (chapter + 1..l.open.content.chapters.lastIndex).none { l.open.chunks(it).isNotEmpty() }
        val end = chunks.last().segments.last()
        val finish = Position(chapter, end.block, end.end)
        if (last) {
            scope.launch { library.moveTo(l.book.id, Position(chapter, Int.MAX_VALUE), Source.EARS) }
            wantsToPlay = false
            changing = true
            player.playWhenReady = false
            changing = false
            return
        }
        scope.launch { library.moveTo(l.book.id, finish, Source.EARS) }
        if (sleep.value == SleepTimer.EndOfChapter) {
            sleep.value = null
            wantsToPlay = false
        }
        showChapter(l, Position(chapter + 1))
    }

    private fun lengthOf(chunk: Chunk): Long = loaded?.let { narrator.known(it.open, chunk, settings) }?.durationMs ?: chunk.estimatedMs()
    private fun chapterLength(): Long = chunks.sumOf(::lengthOf)

    private fun elapsed(): Long {
        val i = player.currentMediaItemIndex
        val current = chunks.getOrNull(i) ?: return 0
        return chunks.subList(0, i).sumOf(::lengthOf) + player.currentPosition.coerceIn(0, lengthOf(current))
    }

    private fun seekWithin(ms: Long) {
        var rest = ms.coerceAtLeast(0)
        chunks.forEachIndexed { i, chunk ->
            val length = lengthOf(chunk)
            if (rest < length || i == chunks.lastIndex) {
                failure = null
                player.seekTo(i, rest.coerceAtMost((length - 50).coerceAtLeast(0)))
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                refresh()
                return
            }
            rest -= length
        }
    }

    private fun currentSegment(): Segment? {
        val chunk = chunks.getOrNull(player.currentMediaItemIndex) ?: return null
        val spoken = (lengthOf(chunk) - chunk.pauseMs).coerceAtLeast(1)
        return chunk.segmentAt(player.currentPosition.toFloat() / spoken)
    }

    private fun currentPosition(): Position? = currentSegment()?.let { Position(chapter, it.block, it.start) }

    private fun save() {
        val l = loaded ?: return
        val at = currentPosition() ?: return
        sinceSaved = 0
        scope.launch { library.moveTo(l.book.id, at, Source.EARS) }
    }

    private fun refresh() {
        invalidateState()
        publish()
        if (player.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive && player.isPlaying) {
                    publish()
                    checkSleep()
                    if (++sinceSaved >= 10) save()
                    delay(400)
                }
            }
        }
    }

    private fun checkSleep() {
        val at = (sleep.value as? SleepTimer.At)?.elapsedRealtime ?: run { if (player.volume != 1f) player.volume = 1f; return }
        val left = at - SystemClock.elapsedRealtime()
        player.volume = (left / FADE_MS).coerceIn(0f, 1f)
        if (left <= 0) {
            sleep.value = null
            pause()
            player.volume = 1f
        }
    }

    private fun publish() {
        val l = loaded
        val segment = currentSegment()
        if (l == null || segment == null) { _now.value = null; return }
        val content = l.open.content
        val text = content.chapters[chapter].blocks[segment.block].text
        val chunk = chunks[player.currentMediaItemIndex]
        _now.value = NowPlaying(
            bookId = l.book.id, title = content.title, author = content.author, chapter = chapter,
            chapterTitle = content.chapters[chapter].title, chapterCount = content.chapters.size, segment = segment,
            sentence = text.substring(segment.start.coerceAtMost(text.length), segment.end.coerceAtMost(text.length)),
            elapsedMs = elapsed(), chapterMs = chapterLength(), playing = player.isPlaying,
            preparing = wantsToPlay && failure == null && !player.isPlaying,
            natural = narrator.known(l.open, chunk, settings)?.natural == true, error = failure,
        )
    }

    // region Commands from the lock screen, headphones and car

    override fun getState(): State {
        val l = loaded ?: return State.Builder().setAvailableCommands(IDLE_COMMANDS).build()
        val art = library.cover(l.book)?.let(Uri::fromFile)
        val items = l.open.content.chapters.mapIndexed { i, c ->
            val ms = if (i == chapter) chapterLength() else (l.open.index.chapterLength(i) / Chunk.CHARS_PER_SECOND * 1000).toLong()
            val metadata = MediaMetadata.Builder().setTitle(c.title).setArtist(l.open.content.title).setAlbumTitle(l.open.content.title)
                .setAlbumArtist(l.open.content.author).setArtworkUri(art).setTrackNumber(i + 1).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build()
            MediaItemData.Builder(i).setMediaItem(MediaItem.Builder().setMediaId(l.book.id).setMediaMetadata(metadata).build())
                .setMediaMetadata(metadata).setDurationUs(ms.coerceAtLeast(1) * 1000).setIsSeekable(true).build()
        }
        val state = when {
            failure != null -> Player.STATE_IDLE
            chunks.isEmpty() -> Player.STATE_ENDED
            player.playbackState == Player.STATE_ENDED && wantsToPlay -> Player.STATE_BUFFERING
            else -> player.playbackState
        }
        return State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(wantsToPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(state)
            .setPlaybackSuppressionReason(player.playbackSuppressionReason)
            .setPlaylist(items).setCurrentMediaItemIndex(chapter)
            .setContentPositionMs { elapsed() }
            .setPlaybackParameters(player.playbackParameters)
            .setAudioAttributes(player.audioAttributes)
            .setSeekBackIncrementMs(SKIP_MS).setSeekForwardIncrementMs(SKIP_MS)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        wantsToPlay = playWhenReady
        if (playWhenReady && (failure != null || player.playbackState == Player.STATE_IDLE)) {
            failure = null
            narrator.retryNow()
            if (chunks.isNotEmpty()) player.prepare()
        }
        if (playWhenReady && player.playbackState == Player.STATE_ENDED) loaded?.let { showChapter(it, Position()) }
        player.playWhenReady = playWhenReady
        refresh()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (chunks.isNotEmpty() && player.playbackState == Player.STATE_IDLE) { failure = null; player.prepare() }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        wantsToPlay = false
        save()
        player.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(parameters: PlaybackParameters): ListenableFuture<*> {
        player.playbackParameters = parameters
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_BACK -> jump(-SKIP_MS)
            Player.COMMAND_SEEK_FORWARD -> jump(SKIP_MS)
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> if (settings.headsetSkipsChapter) goToChapter(chapter + 1) else jump(SKIP_MS)
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                if (!settings.headsetSkipsChapter) jump(-SKIP_MS) else goToChapter(if (elapsed() > 4_000) chapter else (chapter - 1).coerceAtLeast(0))
            else -> {
                if (mediaItemIndex != C.INDEX_UNSET && mediaItemIndex != chapter) goToChapter(mediaItemIndex)
                else seekInChapter(if (positionMs == C.TIME_UNSET) 0 else positionMs)
            }
        }
        return Futures.immediateVoidFuture()
    }

    /** Used when the phone asks to resume the last book after the app was closed. */
    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> = scope.future {
        val id = mediaItems.firstOrNull()?.mediaId ?: return@future
        if (loaded?.book?.id != id) bookById(id)?.let { openAt(it, it.position, play = wantsToPlay); loading?.join() }
    }

    override fun handleRelease(): ListenableFuture<*> {
        player.release()
        return Futures.immediateVoidFuture()
    }

    // endregion

    /** Makes the recording on the loading thread, then reads it like any file. */
    private inner class ChunkSource : DataSource {
        private val file = FileDataSource()
        private var uri: Uri? = null

        override fun addTransferListener(listener: TransferListener) = file.addTransferListener(listener)

        override fun open(spec: DataSpec): Long {
            uri = spec.uri
            val (chapter, index) = spec.uri.pathSegments.map { it.toInt() }
            val audio = try {
                runBlocking {
                    val open = library.open(spec.uri.host!!) ?: throw IOException("Book is gone")
                    narrator.audio(open, open.chunks(chapter).getOrNull(index) ?: throw IOException("Text changed"))
                }
            } catch (e: InterruptedException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException(e)
            }
            return file.open(spec.buildUpon().setUri(Uri.fromFile(audio.file)).build())
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int) = file.read(buffer, offset, length)
        override fun getUri() = uri
        override fun close() = file.close()
    }

    companion object {
        const val SKIP_MS = 15_000L
        private const val FADE_MS = 12_000f

        private val IDLE_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_RELEASE)
            .build()
        private val COMMANDS: Player.Commands = IDLE_COMMANDS.buildUpon()
            .addAll(
                Player.COMMAND_STOP, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_GET_AUDIO_ATTRIBUTES,
            ).build()
    }
}
