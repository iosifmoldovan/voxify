package ro.voxify.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import ro.voxify.app.tr
import ro.voxify.core.Block
import ro.voxify.core.BlockKind
import ro.voxify.core.Position

/** A paragraph or a part of it on one page. [from] and [to] are heights in its text; [offset] is its first character there. */
class Slice(val index: Int, val block: Block, val from: Float, val to: Float, val offset: Int, val gapBefore: Int, val gapAfter: Int, val whole: Boolean)

/** Divides a chapter into pages of a given size, never through the middle of a line. */
suspend fun paginate(
    blocks: List<IndexedValue<Block>>, measurer: TextMeasurer, base: TextStyle, colors: Page, density: Density, width: Int, height: Int, image: (String) -> File,
): List<List<Slice>> = withContext(Dispatchers.Default) {
    with(density) {
        val pages = ArrayList<List<Slice>>()
        var page = ArrayList<Slice>()
        var used = 0
        fun turn() { if (page.isNotEmpty()) pages += page; page = ArrayList(); used = 0 }
        for ((index, block) in blocks) {
            ensureActive()
            if (block.kind == BlockKind.IMAGE || block.kind == BlockKind.SCENE_BREAK) {
                val tall = if (block.kind == BlockKind.SCENE_BREAK) 70.dp.roundToPx() else {
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    block.image?.let { BitmapFactory.decodeFile(image(it).path, size) }
                    if (size.outWidth <= 0) continue
                    (width.toFloat() * size.outHeight / size.outWidth).roundToInt().coerceAtMost(height - 20.dp.roundToPx())
                }
                if (used + tall > height) turn()
                page += Slice(index, block, 0f, tall.toFloat(), 0, 0, 14.dp.roundToPx(), true)
                used += tall + 14.dp.roundToPx()
                continue
            }
            val (start, top, bottom) = blockEdges(block.kind)
            val layout = measurer.measure(block.text, blockStyle(block, base, colors), constraints = Constraints(maxWidth = (width - start.roundToPx()).coerceAtLeast(1)))
            // A heading stays with what follows it.
            if (block.kind == BlockKind.HEADING && used + layout.size.height + 160.dp.roundToPx() > height) turn()
            var line = 0
            while (line < layout.lineCount) {
                val gap = if (line == 0 && page.isNotEmpty()) top.roundToPx() else 0
                val from = layout.getLineTop(line)
                var last = line
                while (last < layout.lineCount && used + gap + layout.getLineBottom(last) - from <= height) last++
                if (last == line) { if (page.isEmpty()) last++ else { turn(); continue } }
                // One line alone at the foot of a page looks lost.
                if (last == 1 && line == 0 && layout.lineCount > 2 && page.isNotEmpty()) { turn(); continue }
                val to = layout.getLineBottom(last - 1)
                val done = last == layout.lineCount
                val after = if (done) bottom.roundToPx() else 0
                page += Slice(index, block, from, to, layout.getLineStart(line), gap, after, line == 0 && done)
                used += gap + (to - from).roundToInt() + after
                line = last
                if (!done) turn()
            }
        }
        turn()
        pages
    }
}

/** A chapter in pages that are turned. With two [columns] an open book is seen. */
class PagedPane(override val chapter: Int, private val all: List<Block>, val pages: List<List<Slice>>, val columns: Int, val pager: PagerState) : Pane {
    override val blocks = all.withIndex().filter { it.value.isVisible }
    private var moves by mutableIntStateOf(0)
    override val isMoving get() = moves > 0
    override var byHand by mutableStateOf(false)
    override val isScrolling get() = pager.isScrollInProgress
    /** Openings of the book; one more follows, for going on to the next chapter. */
    val openings = (pages.size + columns - 1) / columns
    override val atEnd get() = pages.isNotEmpty() && pager.currentPage >= openings - 1
    override fun reading(): Position? = pages.getOrNull(pager.settledPage * columns)?.firstOrNull()?.let { Position(chapter, it.index, it.offset) }
    override fun isPastEnd(p: Position) = p.block > all.lastIndex || (p.block == all.lastIndex && p.offset >= all[p.block].text.length)
    private fun pageOf(p: Position) = pages.indexOfLast { page -> page.firstOrNull()?.let { Position(chapter, it.index, it.offset) <= p } == true }.coerceAtLeast(0) / columns
    override suspend fun show(position: Position, animate: Boolean) {
        val target = pageOf(position)
        if (target == pager.currentPage && !pager.isScrollInProgress) { byHand = false; return }
        moves++
        byHand = false
        try { if (animate) pager.animateScrollToPage(target) else pager.scrollToPage(target) } finally { moves-- }
    }
    override fun scrollBy(pixels: Float) {}
}

@Composable
fun PagedText(pane: PagedPane, spots: Spots, style: TextStyle, colors: Page, marks: (Int, Block) -> List<Mark>, active: (Int) -> IntRange?, selected: (Int, Block) -> IntRange?, actions: (Int, Block) -> BlockActions, image: (String) -> File, columnWidth: androidx.compose.ui.unit.Dp, modifier: Modifier, end: @Composable () -> Unit) {
    if (pane.pages.isEmpty()) return
    HorizontalPager(pane.pager, modifier) { opening ->
        if (opening >= pane.openings) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { end() }; return@HorizontalPager }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (c in 0 until pane.columns) Column(Modifier.width(columnWidth).fillMaxHeight()) {
                val number = opening * pane.columns + c
                pane.pages.getOrNull(number)?.forEach { slice ->
                    val height = with(androidx.compose.ui.platform.LocalDensity.current) { (slice.to - slice.from).toDp() }
                    val gaps = with(androidx.compose.ui.platform.LocalDensity.current) { slice.gapBefore.toDp() to slice.gapAfter.toDp() }
                    val room = Modifier.padding(top = gaps.first, bottom = gaps.second)
                    when (slice.block.kind) {
                        BlockKind.IMAGE -> slice.block.image?.let { AsyncImage(image(it), tr("Ilustrație", "Illustration"), room.fillMaxWidth().height(height), contentScale = ContentScale.Fit) }
                        BlockKind.SCENE_BREAK -> Text("⁂", room.fillMaxWidth().height(height), style = style, textAlign = TextAlign.Center)
                        else -> {
                            val key = Pair(number, slice.index)
                            DisposableEffect(key) { onDispose { spots.forget(key) } }
                            val own = actions(slice.index, slice.block)
                            TextBlock(
                                slice.block, slice.index, blockStyle(slice.block, style, colors), colors, room.padding(start = blockEdges(slice.block.kind).first).fillMaxWidth(), slice.from..slice.to,
                                marks(slice.index, slice.block), active(slice.index), selected(slice.index, slice.block), BlockActions(own.onLayout, own.onOpen, own.onSelect) { spots.put(key, it) },
                            )
                        }
                    }
                }
            }
        }
    }
}
