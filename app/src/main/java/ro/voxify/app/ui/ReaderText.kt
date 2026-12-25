package ro.voxify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ro.voxify.app.data.Paper
import ro.voxify.app.data.ReaderFont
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

    /** Grows to take in what was touched, or gives up when that was already selected. */
    fun touched(a: Position, b: Position): Selection? = if (a >= from && b <= to) null else Selection(minOf(a, from), maxOf(b, to))
}

/** One chapter as laid out in the list at one text size. Knows which line is being read and how to bring a line there. */
class ChapterPane(val chapter: Int, private val all: List<Block>, private val list: LazyListState, private val readingLine: Int) {
    val blocks = all.withIndex().filter { it.value.isVisible }
    val layouts = mutableStateMapOf<Int, TextLayoutResult>()

    private var moves by mutableIntStateOf(0)
    /** True while the pane scrolls by itself, which says nothing about where the reader is. */
    val isMoving get() = moves > 0
    /** True once somebody has scrolled since the pane last moved by itself. */
    var byHand by mutableStateOf(false)

    fun key(block: Int) = "$chapter.$block"
    private fun find(block: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key(block) }

    val atEnd get() = !list.canScrollForward && (blocks.isEmpty() || find(blocks.last().index) != null)

    fun reading(): Position? {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index in 1..blocks.size && it.offset + it.size > readingLine && it.key == key(blocks[it.index - 1].index) } ?: return null
        val block = blocks[row.index - 1]
        val layout = layouts[block.index]
        val offset = if (layout == null || row.offset >= readingLine) 0 else layout.getLineStart(layout.getLineForVerticalPosition((readingLine - row.offset + 1).toFloat()))
        return Position(chapter, block.index, offset)
    }

    /** A place saved as "all read" is on no line in particular. */
    fun isPastEnd(p: Position) = p.block > all.lastIndex || (p.block == all.lastIndex && p.offset >= all[p.block].text.length)

    suspend fun show(position: Position, animate: Boolean) {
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

/** What can be done with a paragraph. Offsets are characters in its text. */
class BlockActions(val onLayout: (TextLayoutResult) -> Unit, val onTap: (Int) -> Unit, val onHold: (Int) -> Unit, val onOpen: () -> Unit, val onSelect: () -> Unit)

@Composable
fun BlockView(block: Block, base: TextStyle, colors: Page, image: (String) -> File, marks: List<Pair<IntRange, Color>>, active: IntRange?, selected: IntRange?, actions: BlockActions) {
    val frame = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)
    when (block.kind) {
        BlockKind.IMAGE -> block.image?.let { AsyncImage(image(it), "Ilustrație", frame.padding(vertical = 14.dp).clickable(null, null) { actions.onOpen() }, contentScale = ContentScale.FillWidth) }
        BlockKind.SCENE_BREAK -> Text("⁂", frame.padding(vertical = 18.dp), style = base, textAlign = TextAlign.Center)
        else -> TextBlock(block, blockStyle(block, base, colors), colors, frame.then(blockSpace(block.kind)), marks, active, selected, actions)
    }
}

private fun blockStyle(block: Block, base: TextStyle, colors: Page): TextStyle {
    val style = when (block.kind) {
        BlockKind.HEADING -> base.copy(fontSize = base.fontSize * 1.35f, lineHeight = 1.3.em, fontWeight = FontWeight.SemiBold)
        BlockKind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
        else -> base
    }
    return if (block.isSpoken) style else style.copy(color = colors.faint, fontSize = base.fontSize * 0.86f)
}

private fun blockSpace(kind: BlockKind) = when (kind) {
    BlockKind.HEADING -> Modifier.padding(top = 26.dp, bottom = 14.dp)
    BlockKind.QUOTE, BlockKind.LIST_ITEM -> Modifier.padding(start = 18.dp, top = 5.dp, bottom = 5.dp)
    else -> Modifier.padding(vertical = 6.dp)
}

@Composable
private fun TextBlock(block: Block, style: TextStyle, colors: Page, modifier: Modifier, marks: List<Pair<IntRange, Color>>, active: IntRange?, selected: IntRange?, actions: BlockActions) {
    val text = remember(block.text, marks, active, selected, colors) { painted(block.text, marks.map { (range, color) -> range to color.copy(alpha = 0.38f) } + listOfNotNull(active?.to(colors.voice), selected?.to(colors.chosen))) }
    var layout by remember(style.fontSize, style.lineHeight, style.fontFamily) { mutableStateOf<TextLayoutResult?>(null) }
    val latest by rememberUpdatedState(actions)
    // The pane may be new while the text stayed the same and is not laid out again.
    SideEffect { layout?.let(actions.onLayout) }
    Text(
        text,
        modifier.semantics {
            if (selected != null) this.selected = true
            onClick("Deschide notița sau arată barele") { latest.onOpen(); true }
            onLongClick("Selectează paragraful") { latest.onSelect(); true }
        }.pointerInput(Unit) {
            detectTapGestures(onLongPress = { p -> layout?.let { latest.onHold(it.getOffsetForPosition(p)) } }) { p -> layout?.let { latest.onTap(it.getOffsetForPosition(p)) } }
        },
        style = style, onTextLayout = { layout = it; latest.onLayout(it) },
    )
}

private fun painted(text: String, ranges: List<Pair<IntRange, Color>>) = AnnotatedString.Builder(text).apply {
    ranges.forEach { (range, color) -> addStyle(SpanStyle(background = color), range.first.coerceIn(0, text.length), (range.last + 1).coerceIn(0, text.length)) }
}.toAnnotatedString()
