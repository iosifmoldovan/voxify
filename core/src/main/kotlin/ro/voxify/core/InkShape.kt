package ro.voxify.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The edge of a stroke whose thickness follows the pen: one closed line, and round [dots] at its ends and sharp turns. */
class StrokeOutline(val edge: FloatArray, val dots: FloatArray)

object InkShape {
    /** How thick a pen stroke is at a point, as a part of its width. */
    fun thickness(pressure: Float) = 0.35f + 0.95f * pressure.coerceIn(0f, 1f)

    fun outline(points: InkPoints, width: Float): StrokeOutline {
        val p = curve(points)
        val n = p.size
        val dots = ArrayList<Float>()
        fun dot(i: Int) { dots += p.x(i); dots += p.y(i); dots += width / 2 * thickness(p.pressure(i)) }
        if (n == 0) return StrokeOutline(FloatArray(0), FloatArray(0))
        dot(0)
        if (n == 1) return StrokeOutline(FloatArray(0), dots.toFloatArray())
        dot(n - 1)
        val edge = FloatArray(n * 4)
        for (i in 0 until n) {
            val a = (i - 1).coerceAtLeast(0); val b = (i + 1).coerceAtMost(n - 1)
            var dx = p.x(b) - p.x(a); var dy = p.y(b) - p.y(a)
            if (i in 1 until n - 1) {
                val ux = p.x(i) - p.x(a); val uy = p.y(i) - p.y(a); val vx = p.x(b) - p.x(i); val vy = p.y(b) - p.y(i)
                if (ux * vx + uy * vy < 0.5f * hypot(ux, uy) * hypot(vx, vy)) { dot(i); dx = vx; dy = vy }
            }
            val length = hypot(dx, dy).coerceAtLeast(1e-4f)
            val r = width / 2 * thickness(p.pressure(i))
            val nx = dy / length * r; val ny = -dx / length * r
            edge[i * 2] = p.x(i) + nx; edge[i * 2 + 1] = p.y(i) + ny
            val back = (2 * n - 1 - i) * 2
            edge[back] = p.x(i) - nx; edge[back + 1] = p.y(i) - ny
        }
        return StrokeOutline(edge, dots.toFloatArray())
    }

    /** Rounds the way between points (Catmull–Rom), but leaves real corners sharp. */
    fun curve(p: InkPoints): InkPoints {
        if (p.size < 3) return p
        val out = ArrayList<Float>(p.size * 9)
        fun corner(i: Int): Boolean {
            if (i <= 0 || i >= p.size - 1) return true
            val ux = p.x(i) - p.x(i - 1); val uy = p.y(i) - p.y(i - 1); val vx = p.x(i + 1) - p.x(i); val vy = p.y(i + 1) - p.y(i)
            return ux * vx + uy * vy < 0.35f * hypot(ux, uy) * hypot(vx, vy)
        }
        for (i in 0 until p.size - 1) {
            for (c in 0..2) out += p.raw[i * 3 + c]
            val gap = hypot(p.x(i + 1) - p.x(i), p.y(i + 1) - p.y(i))
            val steps = (gap / 2.5f).toInt().coerceIn(0, 12)
            val a = if (corner(i)) i else i - 1
            val b = if (corner(i + 1)) i + 1 else i + 2
            for (k in 1..steps) {
                val t = k / (steps + 1f)
                for (c in 0..1) {
                    val p0 = p.raw[a * 3 + c]; val p1 = p.raw[i * 3 + c]; val p2 = p.raw[(i + 1) * 3 + c]; val p3 = p.raw[b * 3 + c]
                    out += 0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t)
                }
                out += p.pressure(i) + (p.pressure(i + 1) - p.pressure(i)) * t
            }
        }
        for (c in 0..2) out += p.raw[(p.size - 1) * 3 + c]
        return InkPoints(out.toFloatArray())
    }

    /** A straight line between two places, level or upright when it nearly is. */
    fun ruled(ax: Float, ay: Float, bx: Float, by: Float): InkPoints {
        val length = hypot(bx - ax, by - ay)
        val angle = atan2(by - ay, bx - ax)
        val step = (PI / 4).toFloat()
        val near = Math.round(angle / step) * step
        val turn = if (abs(angle - near) < 0.06f) near else angle
        return InkPoints(floatArrayOf(ax, ay, 0.6f, ax + length * cos(turn), ay + length * sin(turn), 0.6f))
    }

    /** What the hand meant to draw: a line, a triangle, a rectangle or an ellipse. Null when it is none of these. */
    fun straighten(p: InkPoints): InkPoints? {
        if (p.size < 4) return null
        var length = 0f
        for (i in 1 until p.size) length += hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
        if (length < 40f) return null
        val gap = hypot(p.x(p.size - 1) - p.x(0), p.y(p.size - 1) - p.y(0))
        if (gap > length * 0.9f) return ruled(p.x(0), p.y(0), p.x(p.size - 1), p.y(p.size - 1))
        if (gap > length * 0.2f) {
            // Open, with a few clear corners: an angle or a bracket.
            val at = Ink.corners(p, length * 0.05f)
            return if (at.size in 3..5) polygon(at.map { p.x(it) to p.y(it) }, closed = false) else null
        }
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until p.size) { l = minOf(l, p.x(i)); r = maxOf(r, p.x(i)); t = minOf(t, p.y(i)); b = maxOf(b, p.y(i)) }
        val cx = (l + r) / 2; val cy = (t + b) / 2; val rx = ((r - l) / 2).coerceAtLeast(1f); val ry = ((b - t) / 2).coerceAtLeast(1f)
        val round = (0 until p.size).sumOf { abs(hypot((p.x(it) - cx) / rx, (p.y(it) - cy) / ry) - 1).toDouble() } / p.size
        val square = (0 until p.size).sumOf { i -> minOf(p.x(i) - l, r - p.x(i), p.y(i) - t, b - p.y(i)).toDouble() } / p.size / minOf(rx, ry)
        if (square < 0.08 && square < round) return polygon(listOf(l to t, r to t, r to b, l to b), closed = true)
        if (round < 0.09) return InkPoints(FloatArray(49 * 3) { i ->
            val a = i / 3 * 2 * PI.toFloat() / 48
            when (i % 3) { 0 -> cx + rx * cos(a); 1 -> cy + ry * sin(a); else -> 0.6f }
        })
        val far = (0 until p.size).maxBy { hypot(p.x(it) - p.x(0), p.y(it) - p.y(0)) }
        if (far < 2 || far > p.size - 3) return null
        val at = (Ink.corners(p.part(0, far + 1), length * 0.04f) + Ink.corners(p.part(far, p.size), length * 0.04f).map { it + far }).distinct().dropLast(1)
        val points = at.map { p.x(it) to p.y(it) }.toMutableList()
        // The pen may have started in the middle of a side.
        var i = 0
        while (points.size > 3 && i < points.size) {
            val (ax, ay) = points[(i + points.size - 1) % points.size]; val (bx, by) = points[(i + 1) % points.size]; val (x, y) = points[i]
            if (Ink.toSegment(x, y, ax, ay, bx, by) < length * 0.035f) points.removeAt(i) else i++
        }
        return if (points.size in 3..6) polygon(points, closed = true) else null
    }

    private fun polygon(corners: List<Pair<Float, Float>>, closed: Boolean) =
        InkPoints((if (closed) corners + corners.first() else corners).flatMap { listOf(it.first, it.second, 0.6f) }.toFloatArray())
}

/** Puts handwriting in the order it is read, one line after another. */
object InkLines {
    fun of(strokes: List<InkStroke>): List<List<InkStroke>> {
        val written = strokes.filter { it.pen != Pen.MARKER && it.points.size > 0 }
        if (written.isEmpty()) return emptyList()
        val heights = written.map { it.bounds.height }.sorted()
        val usual = heights[heights.size / 2].coerceAtLeast(8f)
        class Line(var area: Area) { val strokes = ArrayList<InkStroke>() }
        val lines = ArrayList<Line>()
        // Tall letters decide where the lines are; dots, commas and accents then join the nearest.
        val (tall, small) = written.partition { it.bounds.height >= usual * 0.45f }
        for (s in tall) {
            val b = s.bounds
            val line = lines.maxByOrNull { shared(it.area, b) }?.takeIf { shared(it.area, b) >= 0.45f * minOf(it.area.height, b.height) }
                ?: Line(b).also { lines += it }
            line.strokes += s
            // A long tail must not pull the line below into this one.
            line.area = if (b.height > usual * 2.2f) line.area else Area(minOf(line.area.left, b.left), minOf(line.area.top, b.top), maxOf(line.area.right, b.right), maxOf(line.area.bottom, b.bottom))
        }
        for (s in small) {
            val y = (s.bounds.top + s.bounds.bottom) / 2
            val line = lines.minByOrNull { if (y in it.area.top..it.area.bottom) 0f else minOf(abs(y - it.area.top), abs(y - it.area.bottom)) } ?: Line(s.bounds).also { lines += it }
            line.strokes += s
        }
        return lines.sortedBy { (it.area.top + it.area.bottom) / 2 }.map { l -> l.strokes.sortedBy { it.bounds.left } }
    }

    private fun shared(a: Area, b: Area) = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
}
