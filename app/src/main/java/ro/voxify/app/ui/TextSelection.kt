package ro.voxify.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ro.voxify.core.Position
import ro.voxify.core.Words

/** What a reading surface tells about its words, whether it shows text or printed pages. Places are in its own pixels. */
class SelectHost(
    /** The character nearest to a place, or null where there is no text. */
    val at: (Offset) -> Position?,
    val text: (Position) -> String,
    val selection: () -> Selection?,
    val onSelect: (Selection?) -> Unit,
    /** Where the two ends of the selection are, for those that can be seen. */
    val ends: () -> Pair<Offset?, Offset?>,
    val onTap: (Offset) -> Unit,
    val scrollBy: (Float) -> Unit,
    /** Marks what the pen was drawn over at once. Null where the pen writes instead. */
    val onPen: ((Selection) -> Unit)? = null,
    val onPenErase: (Position) -> Unit = {},
    val fingerSelects: () -> Boolean = { true },
)

private fun SelectHost.word(p: Position) = Words.around(text(p), p.offset).let { (a, b) -> Selection(p.copy(offset = a), p.copy(offset = b)) }
/** From one whole word to another, in whichever order; only within a chapter. */
private fun joined(a: Selection, b: Selection) = if (a.from.chapter != b.from.chapter) a else Selection(minOf(a.from, b.from), maxOf(a.to, b.to))

fun Modifier.selectText(key: Any?, host: () -> SelectHost) = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val h = host()
        if (down.isPen && h.onPen != null) { penSelects(down, h, currentEvent.erases(down)); return@awaitEachGesture }
        val chosen = h.selection()
        val reach = 30.dp.toPx()
        if (chosen != null) {
            val (a, b) = h.ends()
            // The knobs hang below their line; the finger holds them there while the words above are meant.
            val hang = 12.dp.toPx()
            fun near(end: Offset?) = end != null && (down.position - end - Offset(0f, hang)).getDistance() < reach
            val first = near(a) && (!near(b) || (down.position - a!!).getDistance() < (down.position - b!!).getDistance())
            if (first || near(b)) {
                val grip = (if (first) a!! else b!!) - down.position - Offset(0f, 10.dp.toPx())
                down.consume()
                val still = if (first) chosen.to else chosen.from
                drag(down, h, grip) { p ->
                    if (p.chapter == still.chapter) {
                        val end = if (first) p else p.copy(offset = p.offset + 1)
                        if (end < still) h.onSelect(Selection(end, still)) else if (end > still) h.onSelect(Selection(still, end))
                    }
                }
                return@awaitEachGesture
            }
        }
        // Buttons, scrolling and the pen on a printed page come first: they have consumed what is theirs by the last pass.
        val lifted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                if (!change.pressed) return@withTimeoutOrNull !change.isConsumed && !down.isConsumed
                if (change.isConsumed || event.changes.size > 1 || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        if (lifted == true) h.onTap(down.position)
        if (lifted != null || down.isConsumed || !h.fingerSelects()) return@awaitEachGesture
        val word = h.at(down.position)?.let(h::word) ?: return@awaitEachGesture
        h.onSelect(word)
        drag(down, h, Offset.Zero) { h.onSelect(joined(word, h.word(it))) }
    }
}

private suspend fun AwaitPointerEventScope.penSelects(down: PointerInputChange, h: SelectHost, erases: Boolean) {
    down.consume()
    val start = h.at(down.position)
    var moved = false
    var marked: Selection? = null
    if (erases) start?.let(h.onPenErase)
    val before = h.selection()
    val finished = drag(down, h, Offset.Zero, onMove = { if ((it - down.position).getDistance() > viewConfiguration.touchSlop / 2) moved = true }) { p ->
        if (erases) h.onPenErase(p)
        else if (moved && start != null) joined(h.word(start), h.word(p)).let { marked = it; h.onSelect(it) }
    }
    when {
        !finished -> h.onSelect(before)
        erases -> {}
        !moved -> h.onTap(down.position)
        else -> { h.onSelect(null); marked?.let { h.onPen?.invoke(it) } }
    }
}

/** Follows a finger or pen that selects, scrolling when it comes near an edge. False when the gesture was taken away. */
private suspend fun AwaitPointerEventScope.drag(down: PointerInputChange, h: SelectHost, grip: Offset, onMove: (Offset) -> Unit = {}, onWord: (Position) -> Unit): Boolean {
    var at = down.position
    while (true) {
        val event = withTimeoutOrNull(16) { awaitPointerEvent(PointerEventPass.Initial) }
        if (event != null) {
            val change = event.changes.firstOrNull { it.id == down.id } ?: return false
            at = change.position
            event.changes.forEach { it.consume() }
            onMove(at)
            if (!change.pressed) return true
        }
        val edge = 90.dp.toPx()
        val push = when { at.y < edge -> at.y - edge; at.y > size.height - edge -> at.y - (size.height - edge); else -> 0f }
        if (push != 0f) h.scrollBy(push * 0.12f)
        if (event != null || push != 0f) h.at(at + grip)?.let(onWord)
    }
}

/** The two knobs with which a selection is made longer or shorter. */
@Composable
fun SelectionKnobs(color: Color, ends: () -> Pair<Offset?, Offset?>) {
    for (first in listOf(true, false)) androidx.compose.foundation.Canvas(
        Modifier.offset { (ends().let { if (first) it.first else it.second } ?: Offset(-999f, -999f)).let { IntOffset((it.x - 11.dp.toPx()).roundToInt(), it.y.roundToInt()) } }.size(22.dp),
    ) {
        drawCircle(color)
        drawRect(color, Offset(if (first) size.width / 2 else 0f, 0f), androidx.compose.ui.geometry.Size(size.width / 2, size.height / 2))
    }
}
