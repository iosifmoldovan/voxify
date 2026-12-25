package ro.voxify.core

import java.util.Base64
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/** A place in a book, written so that it means the same on another device: [book] is the fingerprint of its file. */
@Serializable
data class BookLink(val book: String, val position: Position, val title: String = "")

enum class Pen { PEN, PENCIL, MARKER }

data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun grown(by: Float) = Area(left - by, top - by, right + by, bottom + by)
    fun meets(o: Area) = left <= o.right && right >= o.left && top <= o.bottom && bottom >= o.top
    operator fun plus(o: Area) = Area(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
}

/** The points of a stroke: x, y and pressure from 0 to 1. A page is always [Ink.PAGE] wide, whatever the screen. */
@Serializable(InkPoints.Packed::class)
class InkPoints(val raw: FloatArray) {
    val size get() = raw.size / 3
    fun x(i: Int) = raw[i * 3]
    fun y(i: Int) = raw[i * 3 + 1]
    fun pressure(i: Int) = raw[i * 3 + 2]

    fun map(change: (Float, Float) -> Pair<Float, Float>) = InkPoints(FloatArray(raw.size).also { out ->
        for (i in 0 until size) { val (x, y) = change(x(i), y(i)); out[i * 3] = x; out[i * 3 + 1] = y; out[i * 3 + 2] = pressure(i) }
    })
    fun part(from: Int, to: Int) = InkPoints(raw.copyOfRange(from * 3, to * 3))
    override fun equals(other: Any?) = other is InkPoints && raw.contentEquals(other.raw)
    override fun hashCode() = raw.contentHashCode()

    /** Steps between points in tenths of a unit, a byte or two each, so that a page full of writing stays small. */
    object Packed : KSerializer<InkPoints> {
        override val descriptor = PrimitiveSerialDescriptor("ro.voxify.InkPoints", PrimitiveKind.STRING)
        override fun serialize(encoder: Encoder, value: InkPoints) {
            val out = java.io.ByteArrayOutputStream()
            fun put(n: Int) { var z = (n shl 1) xor (n shr 31); while (z and 0x7f.inv() != 0) { out.write(z and 0x7f or 0x80); z = z ushr 7 }; out.write(z) }
            var px = 0; var py = 0
            for (i in 0 until value.size) {
                val x = (value.x(i) * 10).roundToInt(); val y = (value.y(i) * 10).roundToInt()
                put(x - px); put(y - py); out.write((value.pressure(i) * 255).roundToInt().coerceIn(0, 255))
                px = x; py = y
            }
            encoder.encodeString(Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray()))
        }
        override fun deserialize(decoder: Decoder): InkPoints {
            val bytes = Base64.getDecoder().decode(decoder.decodeString())
            val out = ArrayList<Float>(bytes.size)
            var at = 0
            fun byte(): Int { if (at >= bytes.size) throw IllegalArgumentException("Cut short"); return bytes[at++].toInt() and 0xff }
            fun number(): Int { var z = 0; var shift = 0; while (true) { val b = byte(); z = z or ((b and 0x7f) shl shift); if (b < 0x80) break; shift += 7; if (shift > 28) throw IllegalArgumentException("Too long") }; return (z ushr 1) xor -(z and 1) }
            var x = 0; var y = 0
            while (at < bytes.size) { x += number(); y += number(); out += x / 10f; out += y / 10f; out += byte() / 255f }
            return InkPoints(out.toFloatArray())
        }
    }
}

@Serializable
sealed interface InkItem {
    val id: String
    val bounds: Area
    /** What this was taken from, or what the voice was reading while it was written. */
    val link: BookLink?
    fun moved(dx: Float, dy: Float): InkItem
    /** Grows by [factor] away from ([x], [y]). */
    fun scaled(x: Float, y: Float, factor: Float): InkItem
    fun renamed(id: String): InkItem
    /** What a screen worked out to draw this, kept with it because items never change. */
    var drawn: Any?
}

@Serializable @SerialName("stroke")
data class InkStroke(override val id: String = newId(), val pen: Pen, val color: Int, val width: Float, val points: InkPoints, override val link: BookLink? = null) : InkItem {
    @Transient override var drawn: Any? = null
    override val bounds: Area by lazy {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until points.size) { l = minOf(l, points.x(i)); r = maxOf(r, points.x(i)); t = minOf(t, points.y(i)); b = maxOf(b, points.y(i)) }
        if (points.size == 0) Area(0f, 0f, 0f, 0f) else Area(l, t, r, b).grown(width / 2)
    }
    override fun moved(dx: Float, dy: Float) = copy(points = points.map { x, y -> x + dx to y + dy })
    override fun scaled(x: Float, y: Float, factor: Float) = copy(width = width * factor, points = points.map { px, py -> x + (px - x) * factor to y + (py - y) * factor })
    override fun renamed(id: String) = copy(id = id)
}

@Serializable @SerialName("text")
data class InkText(override val id: String = newId(), val x: Float, val y: Float, val w: Float, val h: Float, val text: String, val color: Int, val size: Float = 30f, val quote: Boolean = false, override val link: BookLink? = null) : InkItem {
    @Transient override var drawn: Any? = null
    override val bounds get() = Area(x, y, x + w, y + h)
    override fun moved(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy)
    override fun scaled(x: Float, y: Float, factor: Float) = copy(x = x + (this.x - x) * factor, y = y + (this.y - y) * factor, w = w * factor, h = h * factor, size = size * factor)
    override fun renamed(id: String) = copy(id = id)
}

@Serializable @SerialName("picture")
data class InkPicture(override val id: String = newId(), val x: Float, val y: Float, val w: Float, val h: Float, val file: String, override val link: BookLink? = null) : InkItem {
    @Transient override var drawn: Any? = null
    override val bounds get() = Area(x, y, x + w, y + h)
    override fun moved(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy)
    override fun scaled(x: Float, y: Float, factor: Float) = copy(x = x + (this.x - x) * factor, y = y + (this.y - y) * factor, w = w * factor, h = h * factor)
    override fun renamed(id: String) = copy(id = id)
}

private fun newId() = UUID.randomUUID().toString().take(13)

@Serializable
private class InkFile(val v: Int = 1, val items: List<InkItem>)

/** What can be done with the things on a page, apart from any screen. */
object Ink {
    /** The width of every page, in the units of its ink. */
    const val PAGE = 1000f
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encode(items: List<InkItem>): String = if (items.isEmpty()) "" else json.encodeToString(InkFile.serializer(), InkFile(items = items))

    /** Null when the ink cannot be read, so that nobody writes an empty page over it. */
    fun decode(text: String): List<InkItem>? = if (text.isEmpty()) emptyList() else try { json.decodeFromString(InkFile.serializer(), text).items } catch (_: IllegalArgumentException) { null }

    fun freshCopy(items: List<InkItem>, dx: Float, dy: Float) = items.map { it.moved(dx, dy).renamed(newId()) }

    /** Takes the shake out of a line and drops points that add nothing to it. */
    fun tidy(points: InkPoints, closeness: Float = 0.35f): InkPoints {
        if (points.size < 3) return points
        val raw = points.raw.copyOf()
        for (i in 1 until points.size - 1) for (k in 0..2) raw[i * 3 + k] = (points.raw[(i - 1) * 3 + k] + 2 * points.raw[i * 3 + k] + points.raw[(i + 1) * 3 + k]) / 4
        val smooth = InkPoints(raw)
        val keep = corners(smooth, closeness, pressure = 0.06f)
        return InkPoints(FloatArray(keep.size * 3) { smooth.raw[keep[it / 3] * 3 + it % 3] })
    }

    /** Douglas–Peucker without recursion: the points that hold the line within [closeness], and its thickness too. */
    internal fun corners(p: InkPoints, closeness: Float, pressure: Float = Float.MAX_VALUE): List<Int> {
        val keep = BooleanArray(p.size)
        keep[0] = true; keep[p.size - 1] = true
        val todo = ArrayDeque(listOf(0 to p.size - 1))
        while (todo.isNotEmpty()) {
            val (a, b) = todo.removeLast()
            var worst = 1f; var at = -1
            for (i in a + 1 until b) {
                val off = toSegment(p.x(i), p.y(i), p.x(a), p.y(a), p.x(b), p.y(b)) / closeness
                val part = (i - a).toFloat() / (b - a)
                val thin = abs(p.pressure(i) - (p.pressure(a) + (p.pressure(b) - p.pressure(a)) * part)) / pressure
                val score = maxOf(off, thin)
                if (score > worst) { worst = score; at = i }
            }
            if (at > 0) { keep[at] = true; todo += a to at; todo += at to b }
        }
        return keep.indices.filter { keep[it] }
    }

    internal fun toSegment(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
        return hypot(x - ax - t * dx, y - ay - t * dy)
    }

    private fun touches(s: InkStroke, x: Float, y: Float, radius: Float): Boolean {
        val reach = radius + s.width / 2
        if (!s.bounds.grown(radius).contains(x, y)) return false
        if (s.points.size == 1) return hypot(s.points.x(0) - x, s.points.y(0) - y) <= reach
        return (1 until s.points.size).any { toSegment(x, y, s.points.x(it - 1), s.points.y(it - 1), s.points.x(it), s.points.y(it)) <= reach }
    }

    /** Takes away every stroke the eraser touches. Text and pictures are only removed on purpose. */
    fun eraseWhole(items: List<InkItem>, x: Float, y: Float, radius: Float): List<InkItem> =
        items.filterNot { it is InkStroke && touches(it, x, y, radius) }.let { if (it.size == items.size) items else it }

    /** Rubs out only what is under the eraser; what is left of a stroke becomes strokes of their own. */
    fun erasePart(items: List<InkItem>, x: Float, y: Float, radius: Float): List<InkItem> {
        if (items.none { it is InkStroke && touches(it, x, y, radius) }) return items
        return items.flatMap { s ->
            if (s !is InkStroke || !touches(s, x, y, radius)) return@flatMap listOf(s)
            val p = dense(s.points, (radius / 3).coerceAtLeast(1f))
            val reach = radius + s.width / 4
            val out = ArrayList<InkItem>()
            var from = -1
            for (i in 0..p.size) {
                val stays = i < p.size && hypot(p.x(i) - x, p.y(i) - y) > reach
                if (stays && from < 0) from = i
                if (!stays && from >= 0) { if (i - from > 1) out += s.copy(id = newId(), points = p.part(from, i)); from = -1 }
            }
            out
        }
    }

    /** The same line with no two points further apart than [step]. */
    private fun dense(p: InkPoints, step: Float): InkPoints {
        val out = ArrayList<Float>()
        for (i in 0 until p.size) {
            if (i > 0) {
                val n = (hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1)) / step).toInt()
                for (k in 1..n) for (c in 0..2) { val a = p.raw[(i - 1) * 3 + c]; out += a + (p.raw[i * 3 + c] - a) * k / (n + 1) }
            }
            for (c in 0..2) out += p.raw[i * 3 + c]
        }
        return InkPoints(out.toFloatArray())
    }

    /** What a loop drawn around things takes in: more than half of a stroke, or the middle of anything else. */
    fun inside(items: List<InkItem>, loop: List<Pair<Float, Float>>): Set<String> {
        if (loop.size < 3) return emptySet()
        fun within(x: Float, y: Float): Boolean {
            var odd = false
            var j = loop.size - 1
            for (i in loop.indices) {
                val (xi, yi) = loop[i]; val (xj, yj) = loop[j]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) odd = !odd
                j = i
            }
            return odd
        }
        return items.filter { item ->
            if (item is InkStroke) dense(item.points, 12f).let { p -> (0 until p.size).count { within(p.x(it), p.y(it)) } * 2 > p.size }
            else within((item.bounds.left + item.bounds.right) / 2, (item.bounds.top + item.bounds.bottom) / 2)
        }.map { it.id }.toSet()
    }

    /** The topmost thing at a place. */
    fun at(items: List<InkItem>, x: Float, y: Float, near: Float): InkItem? =
        items.lastOrNull { if (it is InkStroke) touches(it, x, y, near) else it.bounds.contains(x, y) }

    fun bounds(items: List<InkItem>): Area? = items.map { it.bounds }.reduceOrNull(Area::plus)
}

/** Undo and redo over whole lists; the items themselves are shared, so a step costs next to nothing. */
class InkHistory(start: List<InkItem>, private val limit: Int = 100) {
    private val past = ArrayDeque<List<InkItem>>()
    private val future = ArrayDeque<List<InkItem>>()
    var now = start
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun put(items: List<InkItem>): Boolean {
        if (items === now || items == now) return false
        past.addLast(now)
        if (past.size > limit) past.removeFirst()
        future.clear()
        now = items
        return true
    }
    fun undo(): List<InkItem> { past.removeLastOrNull()?.let { future.addLast(now); now = it }; return now }
    fun redo(): List<InkItem> { future.removeLastOrNull()?.let { past.addLast(now); now = it }; return now }
}
