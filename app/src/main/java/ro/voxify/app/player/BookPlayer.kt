@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.voxify.app.player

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
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.abs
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
import ro.voxify.app.data.Book
import ro.voxify.app.data.Library
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.data.Slept
import ro.voxify.app.data.Source
import ro.voxify.app.tr
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.NoVoiceException
import ro.voxify.core.Chunk
import ro.voxify.core.Position
import ro.voxify.core.Relocation
import ro.voxify.core.Rewind
import ro.voxify.core.Segment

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
    val speed: Float,
    /** A finished recording, without sentences to show. */
    val recorded: Boolean,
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

    /** One recording of the chapter, and a time within it. */
    private class Spot(val chunk: Int, val ms: Long)

    private val player: ExoPlayer = inner ?: ExoPlayer.Builder(context)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 180_000, 250, 600).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private var loaded: Loaded? = null
    private var chapter = 0
    private var chunks: List<Chunk> = emptyList()
    /** Where to begin once the recording exists; until then its length, and so the time to start at, is a guess. */
    private var startAt: Position? = null
    private var wantsToPlay = false
    private var failure: String? = null
    private var loading: Job? = null
    private var ticker: Job? = null
    private var sinceSaved = 0
    var settings = Settings()
        set(value) {
            val voiceChanged = value.naturalVoice != field.naturalVoice || value.voice != field.voice || value.hasGoogleKey != field.hasGoogleKey || value.hdVoices != field.hdVoices || value.speaker != field.speaker
            field = value
            applySpeed()
            applySound()
            // Recordings already queued belong to the old voice.
            if (voiceChanged) loaded?.takeIf { it.open.content.audio == null }?.let { l -> currentPosition()?.let { show(l, it) } }
        }

    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now
    val sleep = MutableStateFlow<SleepTimer?>(null)
    /** Set when the timer has stopped the voice, until the listener has found the place again. */
    val slept = MutableStateFlow<Slept?>(null)
    private var sleepSetAt: Slept? = null
    private var heardSince = 0
    /** Where the listener was before going somewhere else in the book, until the new place has been listened to for a while. */
    val cameFrom = MutableStateFlow<Slept?>(null)
    private var heardHere = 0
    /** When the voice fell silent; forgotten once the listener chooses a place. */
    private var silentSince: Long? = null
    private val boost = Boost()

    /** The speed of this book, or null when it follows the usual one. */
    private var ownSpeed: Float? = null
    private val speed get() = ownSpeed ?: settings.speed
    val skipMs get() = settings.skipSeconds * 1000L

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
            override fun onAudioSessionIdChanged(audioSessionId: Int) = applySound()
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) correctStart()
                if (state == Player.STATE_ENDED) chapterEnded()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Losing audio focus or unplugging headphones pauses the inner player directly.
                wantsToPlay = playWhenReady
                if (!playWhenReady) { silentSince = SystemClock.elapsedRealtime(); save() }
            }
            override fun onPlayerError(error: PlaybackException) {
                val cause = generateSequence<Throwable>(error) { it.cause }.firstOrNull { it is NoVoiceException }
                failure = cause?.message ?: tr("Nu am putut pregăti acest pasaj. Apasă play ca să încerci din nou.", "This passage couldn't be prepared. Press play to try again.")
                // Both, or the next skip would make sound while Android still shows a paused book.
                wantsToPlay = false
                player.playWhenReady = false
            }
        })
    }

    // region Commands from the app

    fun play(book: Book, at: Position = book.position) {
        if (loaded?.book?.id == book.id && isFar(at)) leave()
        openAt(book, at, play = true)
    }

    private fun isFar(to: Position): Boolean {
        val index = loaded?.open?.index ?: return false
        return abs(index.charsBefore(to) - index.charsBefore(currentPosition() ?: return false)) > FAR_MS / 1000 * Chunk.CHARS_PER_SECOND
    }

    /** Several steps in a row, as when looking for a place, still lead back to where they began. */
    private fun leave() {
        val l = loaded ?: return
        if (cameFrom.value?.bookId != l.book.id || heardHere > 50) cameFrom.value = currentPosition()?.let { Slept(l.book.id, it) }
        heardHere = 0
    }

    fun goBack() {
        val to = cameFrom.value?.takeIf { it.bookId == loaded?.book?.id }?.from
        cameFrom.value = null
        if (to != null) travel(to)
    }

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
        if (play) dropExpiredSleep()
        loading = scope.launch {
            val open = library.open(book.id) ?: return@launch close()
            val atEnd = open.index.total > 0 && open.index.charsBefore(at) >= open.index.total
            // Going on with a book from where it was left.
            val away = book.openedAt?.takeIf { at == book.position }?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) } ?: 0
            val place = withContext(Dispatchers.Default) { (if (atEnd) null else open.placeFor(at)?.let { if (play && it == at) open.earlier(it, away) else it }) ?: open.placeFor(Position()) }
            silentSince = if (play) null else SystemClock.elapsedRealtime() - away
            ownSpeed = book.speed
            if (place == null) close() else show(Loaded(book, open), place)
        }
    }

    private fun OpenBook.earlier(at: Position, silentMs: Long) = if (settings.rewind) Rewind.from(pieces(at.chapter), at, Rewind.seconds(silentMs), content.audio != null) else at

    /** Both are only for recordings: a voice made here is already as loud and as quick as it should be. */
    private fun applySound() {
        val recorded = loaded?.open?.content?.audio != null
        if (player.skipSilenceEnabled != (recorded && settings.shortPauses)) player.skipSilenceEnabled = recorded && settings.shortPauses
        boost.set(player.audioSessionId, recorded && settings.louder)
    }

    fun setSpeed(value: Float?) {
        val l = loaded ?: return
        ownSpeed = value
        applySpeed()
        refresh()
        scope.launch { library.setSpeed(l.book.id, value) }
    }

    private fun applySpeed() { if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed) }

    fun setSleep(timer: SleepTimer?) {
        sleep.value = timer
        slept.value = null
        sleepSetAt = if (timer == null) null else loaded?.let { l -> currentPosition()?.let { Slept(l.book.id, it) } }
        if (player.volume != 1f) player.volume = 1f
    }

    /** Whoever asks for more time is still awake, so the timer counts from here. */
    fun moreSleep(minutes: Int) {
        val now = SystemClock.elapsedRealtime()
        val left = ((sleep.value as? SleepTimer.At)?.elapsedRealtime ?: now).coerceAtLeast(now)
        setSleep(SleepTimer.At(left + minutes * 60_000L))
    }

    fun toggle() { if (isPlaying || (wantsToPlay && failure == null)) pause() else play() }

    fun goTo(position: Position) { if (isFar(position)) leave(); travel(position) }

    /** Moves a paused voice to where reading stopped, without counting it as listening. */
    fun follow(position: Position) { if (!wantsToPlay) travel(position, heard = false) }

    fun goToChapter(index: Int) { if (index in chapterRange() && (index != chapter || elapsed() > FAR_MS)) leave(); if (index in chapterRange()) travel(Position(index), back = index == chapter - 1) }

    /** Finding a chapter with something to say can take a moment, so it stays off the main thread. */
    private fun travel(position: Position, back: Boolean = false, heard: Boolean = true) {
        val target = loaded ?: return
        loading?.cancel()
        loading = scope.launch {
            val place = withContext(Dispatchers.Default) { target.open.placeFor(position, back) }
            if (place == null || loaded !== target) return@launch
            silentSince = null
            show(target, place)
            if (heard) save()
        }
    }

    fun seekInChapter(ms: Long) { if (abs(ms - elapsed()) > FAR_MS) leave(); seekWithin(ms); save() }

    fun jump(ms: Long) {
        val l = loaded ?: return
        val target = elapsed() + ms
        val length = chapterLength()
        val previous = if (target < 0) l.open.spoken(chapter - 1, -1) else null
        val next = if (target >= length) l.open.spoken(chapter + 1, 1) else null
        when {
            previous != null -> showChapter(l, previous) { spotAt(chapterLength() + target) }
            next != null -> show(l, Position(next))
            else -> seekWithin(target.coerceIn(0, length))
        }
        save()
    }

    /** The reader is done with this book for now: nothing stays on the screen, and it goes on from here next time. */
    fun putAway() { save(); close() }

    fun close(bookId: String? = null) {
        if (bookId != null && loaded?.book?.id != bookId) return
        loading?.cancel()
        wantsToPlay = false
        loaded = null
        chunks = emptyList()
        startAt = null
        failure = null
        cameFrom.value = null
        sleep.value = null
        player.stop()
        player.clearMediaItems()
        refresh()
    }

    /** Text corrections change what each recording contains. */
    fun reload() {
        val current = loaded ?: return
        scope.launch {
            val open = library.open(current.book.id) ?: return@launch
            if (loaded !== current || open === current.open) return@launch
            val at = currentPosition() ?: return@launch close()
            val place = withContext(Dispatchers.Default) { open.placeFor(Relocation(current.open.content, open.content).near(at)) }
            if (loaded !== current) return@launch
            if (place == null) close() else show(Loaded(current.book, open), place)
        }
    }

    fun isLoaded(bookId: String) = loaded?.book?.id == bookId

    // endregion

    private fun chapterRange() = loaded?.open?.content?.chapters?.indices ?: IntRange.EMPTY

    /** Shorter for a voice that works on the phone. */
    private fun OpenBook.pieces(chapter: Int) = chunks(chapter, short = settings.readsHd)

    /** The nearest chapter with something to say. Covers, contents pages and pictures have nothing. */
    private fun OpenBook.spoken(from: Int, step: Int): Int? =
        generateSequence(from) { it + step }.takeWhile { it in content.chapters.indices }.firstOrNull { pieces(it).isNotEmpty() }

    /** Where the voice can start for [at]; null when nothing is left to say from there on. */
    private fun OpenBook.placeFor(at: Position, back: Boolean = false): Position? {
        val index = (if (back) spoken(at.chapter, -1) else null) ?: spoken(at.chapter, 1) ?: return null
        return if (index == at.chapter) at else Position(index)
    }

    private fun show(target: Loaded, at: Position) {
        showChapter(target, at.chapter) { spotOf(at) }
        startAt = at
    }

    private fun showChapter(target: Loaded, index: Int, start: () -> Spot) {
        loaded = target
        chapter = index
        chunks = target.open.pieces(index)
        val short = settings.readsHd
        val spot = start()
        move {
            player.setMediaSources(
                chunks.indices.map { i -> part(target, index, sources.createMediaSource(MediaItem.fromUri("voxify://${target.book.id}/$index/$i/${if (short) 1 else 0}"))) },
                spot.chunk, spot.ms,
            )
            player.setPlaybackSpeed(speed)
        }
        applySound()
        scope.launch(Dispatchers.Default) { target.open.spoken(index + 1, 1); target.open.spoken(index - 1, -1) }
    }

    /** Several chapters may share one file; each plays only its own part. */
    private fun part(target: Loaded, index: Int, source: MediaSource): MediaSource {
        val all = target.open.content.audio ?: return source
        val track = all[index]
        val last = all.getOrNull(index + 1)?.file != track.file
        if (last && track.startMs == 0L) return source
        return ClippingMediaSource.Builder(source).setStartPositionMs(track.startMs).apply { if (!last) setEndPositionMs(track.endMs) }.build()
    }

    /** Recordings cost money, so a paused book only remembers its new place and makes them on play. */
    private fun move(change: () -> Unit) {
        failure = null
        startAt = null
        if (!wantsToPlay) player.stop()
        player.playWhenReady = wantsToPlay
        change()
        if (wantsToPlay) player.prepare()
        refresh()
    }

    private fun correctStart() {
        val spot = spotOf(startAt ?: return)
        startAt = null
        if (spot.chunk != player.currentMediaItemIndex || abs(spot.ms - player.currentPosition) > 300) player.seekTo(spot.chunk, spot.ms)
    }

    private fun chapterEnded() {
        val l = loaded ?: return
        val next = l.open.spoken(chapter + 1, 1)
        if (sleep.value == SleepTimer.EndOfChapter) {
            sleep.value = null
            slept.value = sleepSetAt
            heardSince = 0
            wantsToPlay = false
        }
        val end = if (next == null) Position(chapter, Int.MAX_VALUE) else chunks.last().segments.last().let { Position(chapter, it.block, it.end) }
        scope.launch { library.moveTo(l.book.id, end, Source.EARS) }
        if (next != null) show(l, Position(next))
        else {
            wantsToPlay = false
            player.playWhenReady = false
        }
    }

    private fun lengthOf(chunk: Chunk): Long = chunk.audioMs ?: loaded?.let { narrator.known(it.open, chunk, settings) }?.durationMs ?: chunk.estimatedMs()
    private fun spokenMs(chunk: Chunk): Long = (lengthOf(chunk) - chunk.pauseMs).coerceAtLeast(1)
    /** When each sentence is over, from a voice that knows it; the others are judged by the length of the text. */
    private fun endsOf(chunk: Chunk): List<Long>? = loaded?.let { narrator.known(it.open, chunk, settings) }?.endsMs?.takeIf { it.isNotEmpty() && it.size == chunk.segments.size }
    private fun chapterLength(): Long = chunks.sumOf(::lengthOf)

    private fun elapsed(): Long {
        val i = player.currentMediaItemIndex
        val current = chunks.getOrNull(i) ?: return 0
        return chunks.subList(0, i).sumOf(::lengthOf) + player.currentPosition.coerceIn(0, lengthOf(current))
    }

    private fun spotOf(position: Position): Spot {
        val index = chunks.indexOfLast { it.start <= position }.coerceAtLeast(0)
        val ends = endsOf(chunks[index])
        if (ends != null) return Spot(index, chunks[index].indexOf(position).let { if (it <= 0) 0 else ends[it - 1] + 1 })
        val fraction = chunks[index].fractionOf(position)
        // Rounded up, or it would land at the end of the sentence before.
        return Spot(index, if (fraction == 0f) 0 else (spokenMs(chunks[index]) * fraction).toLong() + 1)
    }

    private fun spotAt(ms: Long): Spot {
        var rest = ms.coerceAtLeast(0)
        chunks.forEachIndexed { i, chunk ->
            val length = lengthOf(chunk)
            if (rest < length) return Spot(i, rest.coerceAtMost((length - 50).coerceAtLeast(0)))
            rest -= length
        }
        return Spot(chunks.lastIndex, (lengthOf(chunks.last()) - 50).coerceAtLeast(0))
    }

    private fun seekWithin(ms: Long) {
        silentSince = null
        if (loaded != null) spotAt(ms).let { move { player.seekTo(it.chunk, it.ms) } }
    }

    private fun currentSegment(): Segment? {
        val chunk = chunks.getOrNull(player.currentMediaItemIndex) ?: return null
        endsOf(chunk)?.let { ends -> return chunk.segments[ends.indexOfFirst { player.currentPosition < it }.let { if (it < 0) ends.lastIndex else it }] }
        return chunk.segmentAt(player.currentPosition.toFloat() / spokenMs(chunk))
    }

    private fun currentPosition(): Position? = currentSegment()?.let { Position(chapter, it.block, it.start) }

    private fun save() {
        val l = loaded ?: return
        // The end of the last chapter is already saved, and is further than the start of its last sentence.
        if (player.playbackState == Player.STATE_ENDED) return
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
                    // Listening on for a while means that the place was found.
                    if (slept.value != null && ++heardSince > 150) slept.value = null
                    if (++heardHere > 450) cameFrom.value = null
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
            slept.value = sleepSetAt
            heardSince = 0
            pause()
            player.volume = 1f
        }
    }

    /** A timer that ran out while paused was meant for that evening, not for the next time. */
    private fun dropExpiredSleep() {
        if ((sleep.value as? SleepTimer.At)?.let { it.elapsedRealtime <= SystemClock.elapsedRealtime() } == true) sleep.value = null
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
            natural = chunk.audioMs == null && narrator.known(l.open, chunk, settings)?.natural == true, error = failure,
            speed = speed, recorded = chunk.audioMs != null,
        )
    }

    // region Commands from the lock screen, headphones and car

    override fun getState(): State {
        val l = loaded ?: return State.Builder().setAvailableCommands(IDLE_COMMANDS).build()
        val art = library.cover(l.book)?.let(Uri::fromFile)
        val items = l.open.content.chapters.mapIndexed { i, c ->
            val ms = if (i == chapter) chapterLength() else l.open.estimatedMs(i)
            val metadata = MediaMetadata.Builder().setTitle(c.title).setArtist(l.open.content.title).setAlbumTitle(l.open.content.title)
                .setAlbumArtist(l.open.content.author).setArtworkUri(art).setTrackNumber(i + 1).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build()
            MediaItemData.Builder(i).setMediaItem(MediaItem.Builder().setMediaId(l.book.id).setMediaMetadata(metadata).build())
                .setMediaMetadata(metadata).setDurationUs(ms.coerceAtLeast(1) * 1000).setIsSeekable(true).build()
        }
        val state = when {
            failure != null -> Player.STATE_IDLE
            wantsToPlay && (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) -> Player.STATE_BUFFERING
            // Paused at a new place; for Android that is a book ready to play, with its notification.
            player.playbackState == Player.STATE_IDLE -> Player.STATE_READY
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
            .setSeekBackIncrementMs(skipMs).setSeekForwardIncrementMs(skipMs)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        wantsToPlay = playWhenReady
        if (playWhenReady) {
            dropExpiredSleep()
            if (failure != null) narrator.retryNow()
            failure = null
            loaded?.let { l ->
                if (player.playbackState == Player.STATE_ENDED) l.open.placeFor(Position())?.let { show(l, it) }
                else {
                    val at = currentPosition()
                    val from = if (at == null) null else l.open.earlier(at, silentSince?.let { SystemClock.elapsedRealtime() - it } ?: 0)
                    if (from != null && from != at) show(l, from) else player.prepare()
                }
                silentSince = null
            }
        }
        player.playWhenReady = playWhenReady
        refresh()
        return Futures.immediateVoidFuture()
    }

    /** Playing prepares by itself; doing it earlier would pay for speech nobody has asked to hear. */
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        wantsToPlay = false
        save()
        player.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(parameters: PlaybackParameters): ListenableFuture<*> {
        setSpeed(parameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_BACK -> jump(-skipMs)
            Player.COMMAND_SEEK_FORWARD -> jump(skipMs)
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> if (settings.headsetSkipsChapter) goToChapter(chapter + 1) else jump(skipMs)
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                if (!settings.headsetSkipsChapter) jump(-skipMs) else goToChapter(if (elapsed() > 4_000) chapter else (chapter - 1).coerceAtLeast(0))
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
        boost.release()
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
            val (chapter, index, short) = spec.uri.pathSegments.map { it.toInt() }
            val sound = try {
                runBlocking {
                    val open = library.open(spec.uri.host!!) ?: throw IOException("Book is gone")
                    val track = open.content.audio?.getOrNull(chapter)
                    if (track != null) library.recording(open.id, track.file)
                    else narrator.audio(open, open.chunks(chapter, short == 1).getOrNull(index) ?: throw IOException("Text changed")).file
                }
            } catch (e: InterruptedException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException(e)
            }
            return file.open(spec.buildUpon().setUri(Uri.fromFile(sound)).build())
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int) = file.read(buffer, offset, length)
        override fun getUri() = uri
        override fun close() = file.close()
    }

    companion object {
        private const val FADE_MS = 12_000f
        /** A move longer than this is a jump one may want to take back. */
        private const val FAR_MS = 45_000L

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
