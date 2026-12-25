package ro.voxify.app.ui

import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ro.voxify.app.app
import ro.voxify.app.data.Settings
import ro.voxify.core.Area
import ro.voxify.core.BookLink
import ro.voxify.core.Ink
import ro.voxify.core.InkHistory
import ro.voxify.core.InkItem
import ro.voxify.core.InkPoints
import ro.voxify.core.InkShape
import ro.voxify.core.InkStroke
import ro.voxify.core.Pen

enum class Tool { PEN, MARKER, ERASER, LASSO, TEXT, CROP, HAND }

@Serializable
data class PenStyle(val pen: Pen, val color: Int, val width: Float)

@Serializable
private data class ToolsFile(
    val pen: PenStyle = PenStyle(Pen.PEN, 0xFF1B2520.toInt(), 3.5f), val marker: PenStyle = PenStyle(Pen.MARKER, 0xFFF2BC4B.toInt(), 26f),
    val eraserWhole: Boolean = true, val eraser: Float = 14f, val finger: Boolean? = null, val snap: Boolean = true,
    val favourites: List<PenStyle> = listOf(PenStyle(Pen.PEN, 0xFF1D4ED8.toInt(), 3.5f), PenStyle(Pen.PEN, 0xFFC62828.toInt(), 3.5f), PenStyle(Pen.PENCIL, 0xFF4A4A4A.toInt(), 4f)),
    val colors: List<Int> = emptyList(),
)

/** The pens and the eraser as the reader set them, the same on every page and sheet. */
@Stable
class InkTools(saved: String, hasStylus: Boolean) {
    private val file = runCatching { json.decodeFromString(ToolsFile.serializer(), saved) }.getOrDefault(ToolsFile())
    var tool by mutableStateOf(Tool.PEN)
    var pen by mutableStateOf(file.pen)
    var marker by mutableStateOf(file.marker)
    var eraserWhole by mutableStateOf(file.eraserWhole)
    var eraser by mutableStateOf(file.eraser)
    private var fingerChoice by mutableStateOf(file.finger)
    /** True once there is a pen to write with. */
    private var hasPen by mutableStateOf(hasStylus)
    /** Whether a finger writes too. Unless the reader says otherwise, only where there is no pen. */
    var finger: Boolean
        get() = fingerChoice ?: !hasPen
        set(value) { fingerChoice = value }
    /** The marker follows the printed lines and makes a highlight of the words. */
    var snap by mutableStateOf(file.snap)
    var ruler by mutableStateOf(false)
    var favourites by mutableStateOf(file.favourites)
    var colors by mutableStateOf(file.colors)

    /** When the pen last touched the screen or hovered over it; a hand resting beside it is not meant. */
    internal var penAt = 0L
        set(value) { field = value; if (!hasPen) hasPen = true }
    val penNear get() = SystemClock.uptimeMillis() - penAt < 450

    fun encode() = json.encodeToString(ToolsFile.serializer(), ToolsFile(pen, marker, eraserWhole, eraser, fingerChoice, snap, favourites, colors))

    companion object { private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true } }
}

/** True while the button on the side of the pen is held, for pens that report it in a way of their own. */
object PenButton { @Volatile var held = false }

private fun hasStylus() = InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.supportsSource(InputDevice.SOURCE_STYLUS) == true }

@kotlin.OptIn(FlowPreview::class)
@Composable
fun rememberInkTools(settings: Settings): InkTools {
    val app = LocalContext.current.app
    val tools = remember { InkTools(settings.tools, hasStylus()) }
    LaunchedEffect(tools) { snapshotFlow { tools.encode() }.drop(1).debounce(500).collect { text -> app.settings.update { it.copy(tools = text) } } }
    val view = LocalView.current
    // Every position of the pen as it is measured, instead of once for each picture on the screen.
    DisposableEffect(view) {
        if (Build.VERSION.SDK_INT >= 31) view.requestUnbufferedDispatch(InputDevice.SOURCE_STYLUS)
        onDispose { if (Build.VERSION.SDK_INT >= 31) view.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_NONE) }
    }
    return tools
}

/** One page being written on. */
@Stable
class InkBoard(start: List<InkItem>, private val onChange: (InkBoard) -> Unit) {
    private val history = InkHistory(start)
    var items by mutableStateOf(start)
        private set
    var live by mutableStateOf<InkStroke?>(null)
    var loop by mutableStateOf<List<Offset>>(emptyList())
    var chosen by mutableStateOf<Set<String>>(emptySet())
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    val selection: List<InkItem> get() = items.filter { it.id in chosen }

    /** Shows a change that is still going on, such as something being dragged. */
    fun preview(next: List<InkItem>) { items = next }
    fun commit(next: List<InkItem> = items) { if (history.put(next)) changed() else items = history.now }
    fun drop() { items = history.now; live = null; loop = emptyList() }
    fun add(item: InkItem) = commit(items + item)
    fun undo() { history.undo(); chosen = emptySet(); changed() }
    fun redo() { history.redo(); chosen = emptySet(); changed() }
    fun change(what: (InkItem) -> InkItem) = commit(items.map { if (it.id in chosen) what(it) else it })
    private fun changed() { items = history.now; canUndo = history.canUndo; canRedo = history.canRedo; onChange(this) }
}

/** What a page or a sheet tells the pen, and what it wants to hear from it. Places are in the units of the page. */
class InkHost(
    val tools: InkTools,
    val board: InkBoard,
    /** Pixels for one unit. */
    val unit: () -> Float,
    val toPage: (Offset) -> Offset,
    val link: () -> BookLink? = { null },
    val onPan: ((centre: Offset, pan: Offset, zoom: Float) -> Unit)? = null,
    val fingerAllowed: () -> Boolean = { true },
    val onTap: (Offset) -> Unit = {},
    val onText: (Offset) -> Unit = {},
    /** Turns a marker stroke over printed words into a highlight. False when there are none. */
    val onMark: ((InkStroke) -> Unit)? = null,
    val onCrop: (Area) -> Unit = {},
)

/** Keeps a resting hand from moving the page while the pen is at work. Goes on the whole screen, before anything else. */
fun Modifier.palmGuard(tools: InkTools) = pointerInput(tools) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.any { it.isPen }) tools.penAt = SystemClock.uptimeMillis()
            if (tools.penNear) event.changes.forEach { if (it.type == PointerType.Touch && it.pressed) it.consume() }
        }
    }
}

val PointerInputChange.isPen get() = type == PointerType.Stylus || type == PointerType.Eraser
fun PointerEvent.erases(change: PointerInputChange) = change.type == PointerType.Eraser || (change.type == PointerType.Stylus && (buttons.isPrimaryPressed || buttons.isSecondaryPressed || PenButton.held))

/** Writing, erasing, choosing and moving with a pen or a finger; one finger moves the page and two resize it. */
fun Modifier.inkInput(host: InkHost) = pointerInput(host.board, host.tools, host.onPan == null) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.isConsumed) return@awaitEachGesture
        val tools = host.tools
        val writes = tools.tool != Tool.HAND && (down.isPen || (tools.finger && host.fingerAllowed()))
        if (!writes) { if (host.onPan != null) moveAround(down, host) else tapped(down, host); return@awaitEachGesture }
        down.consume()
        val board = host.board
        var done = false
        try {
            done = write(down, if (currentEvent.erases(down)) Tool.ERASER else tools.tool, host)
        } finally {
            if (!done) board.drop() else { board.live = null; board.loop = emptyList() }
        }
        // A second finger took over: the rest of the gesture moves the page.
        if (!done && host.onPan != null && !down.isPen) moveAround(down, host)
    }
}

private suspend fun AwaitPointerEventScope.tapped(down: PointerInputChange, host: InkHost) {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return
        if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return
        if (!change.pressed) { host.onTap(host.toPage(change.position)); return }
    }
}

private suspend fun AwaitPointerEventScope.moveAround(down: PointerInputChange, host: InkHost) {
    var moved = false
    var total = Offset.Zero
    var event: PointerEvent
    do {
        event = awaitPointerEvent()
        if (event.changes.any { it.isConsumed }) return
        val pan = event.calculatePan()
        total += pan
        if (event.changes.count { it.pressed } > 1 || total.getDistance() > viewConfiguration.touchSlop) moved = true
        if (moved && event.changes.any { it.pressed && it.previousPressed }) {
            host.onPan?.invoke(event.calculateCentroid(useCurrent = false), pan, event.calculateZoom())
            event.changes.forEach { it.consume() }
        }
    } while (event.changes.any { it.pressed })
    if (!moved) host.onTap(host.toPage(down.position))
}

/** Follows one pointer until it is lifted. False when something else took over. */
private suspend fun AwaitPointerEventScope.follow(down: PointerInputChange, onStill: () -> Unit = {}, onMove: (Offset, Float) -> Unit): Boolean {
    var last = down
    var still = down.position
    var stillAt = down.uptimeMillis
    while (true) {
        val event = withTimeoutOrNull(80) { awaitPointerEvent() }
        if (event == null) { if (SystemClock.uptimeMillis() - stillAt > 550) onStill(); continue }
        val change = event.changes.firstOrNull { it.id == down.id } ?: return false
        if (change.isConsumed) return false
        if (!down.isPen && event.changes.count { it.pressed } > 1) return false
        if (!change.pressed) { change.consume(); return true }
        for (h in change.historical) {
            val part = if (change.uptimeMillis == last.uptimeMillis) 1f else ((h.uptimeMillis - last.uptimeMillis).toFloat() / (change.uptimeMillis - last.uptimeMillis)).coerceIn(0f, 1f)
            onMove(h.position, last.pressure + (change.pressure - last.pressure) * part)
        }
        onMove(change.position, change.pressure)
        if ((change.position - still).getDistance() > 9f) { still = change.position; stillAt = change.uptimeMillis }
        else if (change.uptimeMillis - stillAt > 550) onStill()
        event.changes.forEach { it.consume() }
        last = change
    }
}

private suspend fun AwaitPointerEventScope.write(down: PointerInputChange, tool: Tool, host: InkHost): Boolean {
    val board = host.board
    val tools = host.tools
    val start = host.toPage(down.position)
    if (tool != Tool.LASSO) board.chosen = emptySet()
    when (tool) {
        Tool.PEN, Tool.MARKER -> {
            val style = if (tool == Tool.PEN) tools.pen else tools.marker
            fun force(p: Float) = if (down.isPen && style.pen != Pen.MARKER) p.coerceIn(0.02f, 1f) else 0.5f
            var raw = FloatArray(384)
            var n = 0
            fun put(at: Offset, p: Float) {
                if (n > 0 && (at - Offset(raw[n - 3], raw[n - 2])).getDistance() * host.unit() < 0.7f) return
                if (n + 3 > raw.size) raw = raw.copyOf(raw.size * 2)
                raw[n++] = at.x; raw[n++] = at.y; raw[n++] = force(p)
            }
            put(start, down.pressure)
            var straight: InkPoints? = null
            val base = InkStroke(pen = style.pen, color = style.color, width = style.width, points = InkPainter.live(raw, n), link = host.link())
            board.live = base
            val finished = follow(down, onStill = {
                if (straight == null && !tools.ruler) InkShape.straighten(InkPainter.live(raw, n))?.let { straight = it; board.live = base.copy(points = it) }
            }) { at, pressure ->
                val p = host.toPage(at)
                if (tools.ruler) board.live = base.copy(points = InkShape.ruled(start.x, start.y, p.x, p.y))
                else if (straight == null) { put(p, pressure); board.live = base.copy(points = InkPainter.live(raw, n)) }
            }
            if (!finished) return false
            val stroke = board.live!!.let { if (tools.ruler || straight != null) it else it.copy(points = Ink.tidy(it.points)) }
            if (tool == Tool.MARKER && tools.snap && host.onMark != null) host.onMark.invoke(stroke) else board.add(stroke)
        }
        Tool.ERASER -> {
            val radius = tools.eraser
            fun rub(p: Offset) = board.preview(if (tools.eraserWhole) Ink.eraseWhole(board.items, p.x, p.y, radius) else Ink.erasePart(board.items, p.x, p.y, radius))
            rub(start)
            var from = start
            if (!follow(down) { at, _ ->
                    val to = host.toPage(at)
                    val steps = ((to - from).getDistance() / radius).toInt().coerceIn(1, 60)
                    for (i in 1..steps) rub(from + (to - from) * (i.toFloat() / steps))
                    from = to
                }) return false
            board.commit()
        }
        Tool.LASSO -> {
            val chosen = board.selection
            val area = Ink.bounds(chosen)
            val reach = 26.dp.toPx() / host.unit()
            val before = board.items
            if (area != null && (start - Offset(area.right, area.bottom)).getDistance() < reach) {
                val size = Offset(area.width, area.height).getDistance().coerceAtLeast(1f)
                if (!follow(down) { at, _ ->
                        val p = host.toPage(at)
                        val factor = ((p - Offset(area.left, area.top)).getDistance() / size).coerceIn(0.1f, 10f)
                        board.preview(before.map { if (it.id in board.chosen) it.scaled(area.left, area.top, factor) else it })
                    }) return false
                board.commit()
            } else if (area != null && area.grown(reach / 3).contains(start.x, start.y)) {
                if (!follow(down) { at, _ -> val d = host.toPage(at) - start; board.preview(before.map { if (it.id in board.chosen) it.moved(d.x, d.y) else it }) }) return false
                board.commit()
            } else {
                board.chosen = emptySet()
                val loop = arrayListOf(start)
                if (!follow(down) { at, _ -> loop += host.toPage(at); board.loop = loop.toList() }) return false
                val far = loop.maxOf { (it - start).getDistance() } * host.unit()
                board.chosen = if (far < viewConfiguration.touchSlop) setOfNotNull(Ink.at(board.items, start.x, start.y, reach / 3)?.id) else Ink.inside(board.items, loop.map { it.x to it.y })
            }
        }
        Tool.CROP -> {
            fun box(a: Offset, b: Offset) = listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y), a)
            var end = start
            if (!follow(down) { at, _ -> end = host.toPage(at); board.loop = box(start, end) }) return false
            val area = Area(minOf(start.x, end.x), minOf(start.y, end.y), maxOf(start.x, end.x), maxOf(start.y, end.y))
            if (area.width > 20 && area.height > 20) host.onCrop(area)
        }
        Tool.TEXT -> { if (!follow(down) { _, _ -> }) return false; host.onText(start) }
        Tool.HAND -> return false
    }
    return true
}

/** Draws in the units of the page; [scale] is how many pixels one of them takes. */
inline fun DrawScope.onPage(left: Float, top: Float, scale: Float, crossinline draw: (android.graphics.Canvas) -> Unit) = drawIntoCanvas {
    val canvas = it.nativeCanvas
    canvas.save()
    canvas.translate(left, top)
    canvas.scale(scale, scale)
    draw(canvas)
    canvas.restore()
}

/** The stroke under the pen, the loop around things and the frame of what is chosen. */
fun DrawScope.drawAtWork(board: InkBoard, painter: InkPainter, left: Float, top: Float, scale: Float, accent: Color) {
    board.live?.let { live -> onPage(left, top, scale) { painter.stroke(it, live) } }
    fun at(x: Float, y: Float) = Offset(left + x * scale, top + y * scale)
    val dashes = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
    if (board.loop.size > 1) drawPath(Path().apply { board.loop.forEachIndexed { i, p -> at(p.x, p.y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }, accent, style = dashes)
    Ink.bounds(board.selection)?.grown(6f)?.let { a ->
        drawRect(accent.copy(alpha = 0.08f), at(a.left, a.top), Size(a.width * scale, a.height * scale))
        drawRect(accent, at(a.left, a.top), Size(a.width * scale, a.height * scale), style = dashes)
        drawCircle(Color.White, 9.dp.toPx(), at(a.right, a.bottom))
        drawCircle(accent, 7.dp.toPx(), at(a.right, a.bottom))
    }
}
