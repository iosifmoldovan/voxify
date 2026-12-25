package ro.voxify.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ro.voxify.app.VoxifyApp
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.Source
import ro.voxify.app.player.NowPlaying
import ro.voxify.core.BookContent
import ro.voxify.core.Position
import ro.voxify.core.Relocation

/**
 * The one place in the book that the text, the original pages and the voice share while the reader is open.
 * It is the line being read, never just what a screen happens to show after moving by itself.
 */
@Stable
class Place(position: Position, kept: Boolean = true, back: Position? = null, private var since: Long = System.currentTimeMillis()) {
    var position by mutableStateOf(position)
        private set

    /** False while only looking around or following the voice; such a place is not saved. */
    var kept by mutableStateOf(kept)
        private set

    /** Where reading stopped before a jump, so that it is one tap away. */
    var back by mutableStateOf(back)
        private set

    private var written: Position? = null
    private var restored = false

    fun put(to: Position, kept: Boolean) {
        position = to
        this.kept = kept
        since = System.currentTimeMillis()
    }

    /** Moves away to look at something, remembering where reading was. */
    fun jump(to: Position, remember: Boolean) {
        if (remember && back == null) back = position
        put(to, kept = false)
    }

    /** Goes on to the next chapter: from here on this is where reading is. */
    fun turn(to: Position, kept: Boolean) {
        back = null
        put(to, kept)
    }

    /** The book was built anew with more text; the same words may now have another number. */
    fun relocate(places: Relocation) {
        position = places.near(position)
        back = back?.let(places::near)
    }

    fun handToVoice() { kept = false }

    fun wrote(stored: Position) { written = stored }

    /** After a rotation, the player or a restart: the voice may have moved on in the meantime. */
    fun catchUp(stored: Position, storedAt: Long?, voiceActive: Boolean) {
        if (!restored) return
        restored = false
        if (voiceActive) handToVoice()
        else if ((storedAt ?: 0) > since && stored != written) put(stored, kept = true)
    }

    companion object {
        fun opening(at: Position?, stored: Position, started: Boolean, voice: Position?): Place =
            if (at == null) Place(voice ?: stored, kept = voice == null)
            else Place(at, kept = false, back = stored.takeIf { started && it != at })

        private fun pack(p: Position?) = if (p == null) emptyList() else listOf(p.chapter, p.block, p.offset)
        private fun unpack(list: List<Int>) = if (list.isEmpty()) null else Position(list[0], list[1], list[2])

        @Suppress("UNCHECKED_CAST")
        val Saver = Saver<Place, Any>(
            save = { arrayListOf(ArrayList(pack(it.position)), it.kept, ArrayList(pack(it.back)), it.since, ArrayList(pack(it.written))) },
            restore = { saved ->
                val (position, kept, back, since, written) = saved as List<Any>
                Place(unpack(position as List<Int>)!!, kept as Boolean, unpack(back as List<Int>), since as Long).apply {
                    this.written = unpack(written as List<Int>)
                    restored = true
                }
            },
        )
    }
}

val NowPlaying.isActive get() = playing || preparing

@Composable
fun rememberPlace(book: Book, at: Position?): Place {
    val player = LocalContext.current.app.player
    val voice = remember { player.now.value?.takeIf { it.bookId == book.id && it.isActive }?.position }
    val place = rememberSaveable(saver = Place.Saver) { Place.opening(at, book.position, book.isStarted, voice) }
    SideEffect { place.catchUp(book.position, book.openedAt, voice != null) }
    return place
}

/** Saves the place and lets a paused voice pick up from it. [end] is set when there is nothing left to read. */
fun VoxifyApp.keep(book: Book, place: Place, end: Position?) {
    val voice = player.now.value?.takeIf { it.bookId == book.id }
    if (!place.kept || voice?.isActive == true) return
    if (player.isLoaded(book.id)) player.follow(place.position)
    val stored = end ?: place.position
    place.wrote(stored)
    scope.launch { library.moveTo(book.id, stored, Source.EYES, book.hasText) }
}

/** The position that counts the whole book as read. A scanned book has pages instead of text. */
fun endOf(content: BookContent, hasText: Boolean): Position {
    val blocks = content.chapters.last().blocks
    return if (hasText) Position(content.chapters.lastIndex, blocks.lastIndex.coerceAtLeast(0), blocks.lastOrNull()?.text?.length ?: 0)
    else Position(0, blocks.size)
}

/** The original page on which [position] is printed. */
fun pageOf(content: BookContent, hasText: Boolean, position: Position): Int {
    if (!hasText) return position.block
    val blocks = content.chapters.getOrNull(position.chapter)?.blocks ?: return 0
    return (blocks.getOrNull(position.block) ?: blocks.lastOrNull())?.page ?: 0
}

/** The first text on [page] or after it. */
fun positionOf(content: BookContent, hasText: Boolean, page: Int): Position {
    if (!hasText) return Position(0, page)
    content.chapters.forEachIndexed { c, chapter ->
        val b = chapter.blocks.indexOfFirst { (it.page ?: -1) >= page }
        if (b >= 0) return Position(c, b)
    }
    return Position(content.chapters.lastIndex, content.chapters.last().blocks.lastIndex.coerceAtLeast(0))
}

/** The scroll offset that keeps what was under a finger at [from] under it at [to] while the page grows by [factor]. */
fun zoomed(offset: Float, from: Float, to: Float, factor: Float): Float = (offset + from) * factor - to
