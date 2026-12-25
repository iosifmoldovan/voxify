package ro.voxify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ro.voxify.app.data.MarkStyle
import ro.voxify.app.data.Paper
import ro.voxify.app.data.ReaderFont
import ro.voxify.app.tr
import ro.voxify.core.Block
import ro.voxify.core.BlockKind
import ro.voxify.core.Position

/** The colours of the paper. The app around it may be light while the paper is dark, so the highlights belong to the paper. */
class Page(val background: Color, val ink: Color, dark: Boolean) {
    val isLight = !dark
    /** Notes and other text the voice leaves out. */
    val faint = ink.copy(alpha = 0.76f)
    val voice = if (dark) Color(0xFFF2BC4B).copy(alpha = 0.36f) else Color(0xFFE09A00).copy(alpha = 0.50f)
    val chosen = if (dark) Color(0xFF93D2B7).copy(alpha = 0.34f) else Color(0xFF1C5A47).copy(alpha = 0.34f)
}

/** WCAG contrast of two opaque colours, used to keep paper and ink readable. */
fun contrastRatio(a: Color, b: Color): Float {
    fun channel(c: Float) = if (c <= 0.03928f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    fun lum(c: Color) = 0.2126f * channel(c.red) + 0.7152f * channel(c.green) + 0.0722f * channel(c.blue)
    val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
    return (hi + 0.05f) / (lo + 0.05f)
}

fun page(paper: Paper, darkApp: Boolean): Page = when (paper) {
    Paper.AUTO -> if (darkApp) Page(Color(0xFF111815), Color(0xFFD3DCD6), dark = true) else Page(Color(0xFFFAFBF7), Color(0xFF1B2520), dark = false)
    Paper.WHITE -> Page(Color.White, Color(0xFF151515), dark = false)
    Paper.SEPIA -> Page(Color(0xFFF2E6CE), Color(0xFF3D3020), dark = false)
    Paper.NIGHT -> Page(Color.Black, Color(0xFFABB3AE), dark = true)
}

fun ReaderFont.family(): FontFamily = when (this) { ReaderFont.LITERATA -> Literata; ReaderFont.ATKINSON -> Atkinson; ReaderFont.SYSTEM -> FontFamily.Default }

data class Selection(val from: Position, val to: Position) {
    fun rangeIn(block: Int, length: Int): IntRange? {
        if (block < from.block || block > to.block) return null
        val start = if (block == from.block) from.offset else 0
        val end = if (block == to.block) to.offset else length
        return if (start < end) start until end.coerceAtMost(length) else null
    }

    fun meets(o: Selection) = from < o.to && o.from < to
}

/** A paragraph, or the part of it that is on one page, where it stands on the screen. */
class Placed(val block: Int, val layout: TextLayoutResult, val coordinates: LayoutCoordinates, val top: Float, val bottom: Float)

/** Finds words by their place on the screen and places by their words. */
class Spots {
    private val placed = HashMap<Any, Placed>()
    lateinit var root: LayoutCoordinates
    /** Counts moves, for what has to stay beside a word. */
    var moves by mutableIntStateOf(0)
        private set

    fun put(key: Any, spot: Placed) { placed[key] = spot; moves++ }
    fun forget(key: Any) { placed.remove(key) }
    private val live get() = placed.values.filter { it.coordinates.isAttached }

    fun at(p: Offset, chapter: Int): Position? {
        if (!::root.isInitialized || !root.isAttached) return null
        fun off(v: Float, a: Float, b: Float) = maxOf(a - v, v - b, 0f)
        val spots = live.map { it to it.coordinates.localPositionOf(root, p) }
        val (spot, local) = spots.minByOrNull { (s, l) -> off(l.y, s.top, s.bottom) + 3 * off(l.x, 0f, s.coordinates.size.width.toFloat()) } ?: return null
        if (off(local.y, spot.top, spot.bottom) > 400f) return null
        val offset = spot.layout.getOffsetForPosition(Offset(local.x, local.y.coerceIn(spot.top, (spot.bottom - 1).coerceAtLeast(spot.top))))
        return Position(chapter, spot.block, offset)
    }

    /** The foot of the line on which [offset] stands. The end of a selection belongs to the character before it. */
    fun foot(block: Int, offset: Int, end: Boolean): Offset? {
        if (!::root.isInitialized || !root.isAttached) return null
        for (s in live) if (s.block == block) {
            val length = s.layout.layoutInput.text.length
            if (length == 0) continue
            val char = (if (end) offset - 1 else offset).coerceIn(0, length - 1)
            val line = s.layout.getLineForOffset(char)
            val middle = (s.layout.getLineTop(line) + s.layout.getLineBottom(line)) / 2
            if (middle < s.top || middle > s.bottom) continue
            val box = s.layout.getBoundingBox(char)
            return root.localPositionOf(s.coordinates, Offset(if (end) box.right else box.left, s.layout.getLineBottom(line)))
        }
        return null
    }
}

/** Text to be marked in a paragraph. */
data class Mark(val range: IntRange, val color: Color, val style: MarkStyle)

/** One chapter on the screen, scrolled or in pages. Knows which line is being read and how to bring a line there. */
interface Pane {
    val chapter: Int
    val blocks: List<IndexedValue<Block>>
    /** True while the pane moves by itself, which says nothing about where the reader is. */
    val isMoving: Boolean
    /** True once somebody has moved it since. */
    var byHand: Boolean
    val isScrolling: Boolean
    val atEnd: Boolean
    fun reading(): Position?
    /** A place saved as "all read" is on no line in particular. */
    fun isPastEnd(p: Position): Boolean
    suspend fun show(position: Position, animate: Boolean)
    fun scrollBy(pixels: Float)
}

/** One chapter as laid out in the list at one text size. Knows which line is being read and how to bring a line there. */
class ChapterPane(override val chapter: Int, private val all: List<Block>, private val list: LazyListState, private val readingLine: Int) : Pane {
    override val blocks = all.withIndex().filter { it.value.isVisible }
    val layouts = mutableStateMapOf<Int, TextLayoutResult>()

    private var moves by mutableIntStateOf(0)
    override val isMoving get() = moves > 0
    override val isScrolling get() = list.isScrollInProgress
    override fun scrollBy(pixels: Float) { list.dispatchRawDelta(pixels) }
    override var byHand by mutableStateOf(false)

    fun key(block: Int) = "$chapter.$block"
    private fun find(block: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key(block) }

    override val atEnd get() = !list.canScrollForward && (blocks.isEmpty() || find(blocks.last().index) != null)

    override fun reading(): Position? {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index in 1..blocks.size && it.offset + it.size > readingLine && it.key == key(blocks[it.index - 1].index) } ?: return null
        val block = blocks[row.index - 1]
        val layout = layouts[block.index]
        val offset = if (layout == null || row.offset >= readingLine) 0 else layout.getLineStart(layout.getLineForVerticalPosition((readingLine - row.offset + 1).toFloat()))
        return Position(chapter, block.index, offset)
    }

    override fun isPastEnd(p: Position) = p.block > all.lastIndex || (p.block == all.lastIndex && p.offset >= all[p.block].text.length)

    override suspend fun show(position: Position, animate: Boolean) {
        moves++
        byHand = false
        try {
            val i = blocks.indexOfLast { it.index <= position.block }.coerceAtLeast(0)
            val block = blocks.getOrNull(i) ?: return
            val row = i + 1
            if (find(block.index) == null) list.scrollToItem(row)
            // The first pass lays the text out; the second can aim at the exact line.
            val layout = if (block.value.text.isEmpty()) null else withTimeoutOrNull(400) { snapshotFlow { layouts[block.index] }.filterNotNull().first() }
            val line = if (block.index != position.block) 0f else layout?.let { it.getLineTop(it.getLineForOffset(position.offset.coerceIn(0, it.layoutInput.text.length))) } ?: 0f
            if (animate) list.animateScrollToItem(row, line.toInt() - list.layoutInfo.viewportSize.height / 3) else list.scrollToItem(row, line.toInt() - readingLine)
        } finally {
            moves--
        }
    }
}

/** What can be done with a paragraph without touching its words, for those who use a screen reader. */
class BlockActions(val onLayout: (TextLayoutResult) -> Unit, val onOpen: () -> Unit, val onSelect: () -> Unit, val onPlaced: (Placed) -> Unit)

@Composable
fun BlockView(block: Block, index: Int, base: TextStyle, colors: Page, image: (String) -> File, marks: List<Mark>, active: IntRange?, selected: IntRange?, actions: BlockActions) {
    val frame = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)
    when (block.kind) {
        BlockKind.IMAGE -> block.image?.let { AsyncImage(image(it), tr("Ilustrație", "Illustration"), frame.padding(vertical = 14.dp).clickable(null, null) { actions.onOpen() }, contentScale = ContentScale.FillWidth) }
        BlockKind.SCENE_BREAK -> Text("⁂", frame.padding(vertical = 18.dp), style = base, textAlign = TextAlign.Center)
        else -> TextBlock(block, index, blockStyle(block, base, colors), colors, frame.then(blockSpace(block.kind)), null, marks, active, selected, actions)
    }
}

fun blockStyle(block: Block, base: TextStyle, colors: Page): TextStyle {
    val style = when (block.kind) {
        BlockKind.HEADING -> base.copy(fontSize = base.fontSize * 1.35f, lineHeight = 1.3.em, fontWeight = FontWeight.SemiBold)
        BlockKind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
        else -> base
    }
    return if (block.isSpoken) style else style.copy(color = colors.faint, fontSize = base.fontSize * 0.86f)
}

/** The room around a paragraph: start, top, bottom. */
fun blockEdges(kind: BlockKind): Triple<Dp, Dp, Dp> = when (kind) {
    BlockKind.HEADING -> Triple(0.dp, 26.dp, 14.dp)
    BlockKind.QUOTE, BlockKind.LIST_ITEM -> Triple(18.dp, 5.dp, 5.dp)
    else -> Triple(0.dp, 6.dp, 6.dp)
}
private fun blockSpace(kind: BlockKind) = blockEdges(kind).let { (start, top, bottom) -> Modifier.padding(start = start, top = top, bottom = bottom) }

/** A paragraph; with [slice] only the part of it from one height to another. */
@Composable
fun TextBlock(block: Block, index: Int, style: TextStyle, colors: Page, modifier: Modifier, slice: ClosedFloatingPointRange<Float>?, marks: List<Mark>, active: IntRange?, selected: IntRange?, actions: BlockActions) {
    val text = remember(block.text, marks, active, selected, colors) {
        painted(block.text, marks.filter { it.style == MarkStyle.MARKER }.map { it.range to it.color.copy(alpha = 0.42f) } + listOfNotNull(active?.to(colors.voice), selected?.to(colors.chosen)))
    }
    val lines = marks.filter { it.style != MarkStyle.MARKER }
    var layout by remember(style.fontSize, style.lineHeight, style.fontFamily) { mutableStateOf<TextLayoutResult?>(null) }
    val latest by rememberUpdatedState(actions)
    // The pane may be new while the text stayed the same and is not laid out again.
    SideEffect { layout?.let(actions.onLayout) }
    Text(
        text,
        modifier.then(if (slice == null) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
            val whole = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(whole.width, (slice.endInclusive - slice.start).roundToInt()) { whole.place(0, -slice.start.roundToInt()) }
        }).semantics {
            if (selected != null) this.selected = true
            onClick(tr("Deschide notița sau arată barele", "Open the note or show the bars")) { latest.onOpen(); true }
            onLongClick(tr("Selectează paragraful", "Select the paragraph")) { latest.onSelect(); true }
        }.onGloballyPositioned { c -> layout?.let { latest.onPlaced(Placed(index, it, c, slice?.start ?: 0f, slice?.endInclusive ?: c.size.height.toFloat())) } }
            .drawBehind { layout?.let { l -> lines.forEach { line(l, it) } } },
        style = style, onTextLayout = { layout = it; latest.onLayout(it) },
    )
}

/** A line under the words, or through them, in the colour of the mark. */
private fun DrawScope.line(layout: TextLayoutResult, mark: Mark) {
    val length = layout.layoutInput.text.length
    val start = mark.range.first.coerceIn(0, length)
    val end = (mark.range.last + 1).coerceIn(start, length)
    if (start == end) return
    for (i in layout.getLineForOffset(start)..layout.getLineForOffset(end - 1)) {
        val a = maxOf(start, layout.getLineStart(i)); val b = minOf(end, layout.getLineEnd(i, visibleEnd = true))
        if (b <= a) continue
        val foot = layout.getLineBaseline(i)
        val y = if (mark.style == MarkStyle.UNDERLINE) foot + 4.dp.toPx() else foot - 5.dp.toPx()
        drawLine(mark.color, Offset(layout.getBoundingBox(a).left, y), Offset(layout.getBoundingBox(b - 1).right, y), 2.5.dp.toPx())
    }
}

private fun painted(text: String, ranges: List<Pair<IntRange, Color>>) = AnnotatedString.Builder(text).apply {
    ranges.forEach { (range, color) -> addStyle(SpanStyle(background = color), range.first.coerceIn(0, text.length), (range.last + 1).coerceIn(0, text.length)) }
}.toAnnotatedString()
