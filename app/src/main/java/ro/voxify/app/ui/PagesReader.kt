@file:OptIn(FlowPreview::class)

package ro.voxify.app.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.PdfExtractor

private class PageCache(private val file: File) {
    private val lock = Mutex()
    private val cache = object : LruCache<String, Bitmap>(64 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    suspend fun get(page: Int, width: Int): Bitmap? = cache.get("$page.$width") ?: lock.withLock {
        withContext(Dispatchers.IO) { runCatching { PdfExtractor.render(file, page, width) }.getOrNull()?.also { cache.put("$page.$width", it) } }
    }
}

/** The PDF exactly as printed. */
@Composable
fun PagesReader(book: Book, open: OpenBook, place: Place, nav: NavHostController, onText: (() -> Unit)?) {
    val app = LocalContext.current.app
    val file = remember { app.library.source(book) }
    val cache = remember { PageCache(file) }
    val count by produceState<Int?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { PdfExtractor.pageCount(file) }.getOrDefault(0) } }
    when (val pages = count) {
        null -> ReaderWait(nav, null)
        0 -> ReaderWait(nav, "Paginile nu pot fi deschise.") {
            onText?.let { TextButton(it) { Text("Vezi ca text") } }
        }
        else -> PagesBody(book, open, place, nav, onText, cache, pages)
    }
}

@Composable
private fun PagesBody(book: Book, open: OpenBook, place: Place, nav: NavHostController, onText: (() -> Unit)?, cache: PageCache, count: Int) {
    val app = LocalContext.current.app
    val lightApp = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val start = pageOf(open.content, book.hasText, place.position).coerceIn(0, count - 1)
    val list = remember { LazyListState(start) }
    val page by remember { derivedStateOf { list.layoutInfo.let { i -> i.visibleItemsInfo.lastOrNull { it.offset < i.viewportSize.height / 2 }?.index } ?: list.firstVisibleItemIndex } }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var left by remember { mutableFloatStateOf(0f) }
    var byHand by remember { mutableStateOf(false) }
    val voiceActive = app.player.now.collectAsStateWithLifecycle().value?.takeIf { it.bookId == book.id }?.isActive == true
    val voiceNow by rememberUpdatedState(voiceActive)

    fun save() = app.keep(book, place, endOf(open.content, book.hasText).takeIf { page >= count - 1 })
    fun showText() {
        if (page != pageOf(open.content, book.hasText, place.position)) place.put(positionOf(open.content, book.hasText, page), kept = !voiceNow)
        save()
        onText?.invoke()
    }

    LaunchedEffect(list) {
        launch { snapshotFlow { list.isScrollInProgress }.filter { it }.collect { byHand = true } }
        launch {
            snapshotFlow { if (byHand) page else null }.filter { it != null }.debounce(700).collect { p ->
                place.put(positionOf(open.content, book.hasText, p!!), kept = !voiceNow)
            }
        }
        snapshotFlow { Triple(place.position, place.kept, page) }.debounce(600).collect { save() }
    }
    KeepScreenOn(page)
    val saveNow by rememberUpdatedState(::save)
    DisposableEffect(Unit) { onDispose { saveNow() } }
    SystemBars(lightTop = lightApp, lightBottom = false)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(0xFF3A413D)).pointerInput(Unit) {
            awaitEachGesture {
                var previous: Offset? = null
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } > 1) {
                        val now = event.calculateCentroid(useCurrent = true)
                        val before = previous ?: now
                        val next = (zoom * event.calculateZoom()).coerceIn(1f, 3f)
                        val factor = if (zoom == 0f) 1f else next / zoom
                        val viewport = size.width.toFloat()
                        left = zoomed(left, before.x, now.x, factor).coerceIn(0f, (viewport * next - viewport).coerceAtLeast(0f))
                        val top = 84.dp.toPx()
                        val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { before.y >= it.offset && before.y < it.offset + it.size }
                        if (hit != null && factor != 1f) {
                            val yInItem = before.y - hit.offset
                            list.requestScrollToItem(hit.index, (yInItem * factor - (now.y - top)).roundToInt())
                        }
                        zoom = next
                        previous = now
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        val width = maxWidth * zoom
        val pixels = with(LocalDensity.current) { (maxWidth * if (zoom > 1.4f) 2f else 1f).roundToPx() }.coerceAtMost(2400)
        val viewport = constraints.maxWidth.toFloat()
        val maxLeft = (viewport * zoom - viewport).coerceAtLeast(0f)
        val pan = rememberScrollableState { delta ->
            val next = (left - delta).coerceIn(0f, maxLeft)
            val consumed = left - next
            left = next
            consumed
        }
        Box(Modifier.fillMaxSize().navigationBarsPadding().scrollable(pan, Orientation.Horizontal)) {
            LazyColumn(
                Modifier.width(width).offset { IntOffset(-left.roundToInt(), 0) }, list,
                contentPadding = PaddingValues(top = 84.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(count) { i ->
                    val image = produceState<Bitmap?>(null, i, pixels) { value = cache.get(i, pixels) ?: value }.value
                    if (image == null) Box(Modifier.fillMaxWidth().aspectRatio(0.7f).background(Color.White))
                    else Image(image.asImageBitmap(), "Pagina ${i + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                }
            }
        }
        ReaderBar(nav) {
            Text("Pagina ${page + 1} din $count", Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.titleSmall)
            onText?.let { IconButton({ showText() }) { Icon(Icons.AutoMirrored.Rounded.Article, "Vezi ca text") } }
        }
    }
}
