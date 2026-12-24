package ro.tihna.app.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.tihna.app.app
import ro.tihna.app.data.Book
import ro.tihna.app.data.OpenBook
import ro.tihna.app.data.PdfExtractor
import ro.tihna.app.data.Source
import ro.tihna.core.Position

private class PageCache(private val file: File) {
    private val lock = Mutex()
    private val cache = object : LruCache<String, Bitmap>(64 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    suspend fun get(page: Int, width: Int): Bitmap? = cache.get("$page.$width") ?: lock.withLock {
        withContext(Dispatchers.IO) { runCatching { PdfExtractor.render(file, page, width) }.getOrNull()?.also { cache.put("$page.$width", it) } }
    }
}

/** The PDF exactly as printed. */
@OptIn(FlowPreview::class)
@Composable
fun PagesReader(book: Book, open: OpenBook, start: Position, nav: NavHostController, onText: (() -> Unit)?) {
    val app = LocalContext.current.app
    val file = remember { app.library.source(book) }
    val cache = remember { PageCache(file) }
    val count = produceState(0) { value = withContext(Dispatchers.IO) { runCatching { PdfExtractor.pageCount(file) }.getOrDefault(0) } }.value
    if (count == 0) return
    fun pageOf(p: Position) = if (!book.hasText) p.block else open.content.chapters.getOrNull(p.chapter)?.blocks?.let { b -> b.getOrNull(p.block) ?: b.lastOrNull() }?.page ?: 0
    fun positionOf(page: Int): Position? {
        if (!book.hasText) return Position(0, page)
        open.content.chapters.forEachIndexed { c, chapter -> chapter.blocks.forEachIndexed { b, block -> if ((block.page ?: -1) >= page) return Position(c, b) } }
        return null
    }
    val list = rememberLazyListState(pageOf(start).coerceIn(0, count - 1))
    val page by remember { derivedStateOf { list.layoutInfo.let { i -> i.visibleItemsInfo.lastOrNull { it.offset < i.viewportSize.height / 2 }?.index } ?: list.firstVisibleItemIndex } }
    var zoom by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(Unit) {
        snapshotFlow { page }.drop(1).debounce(700).collect { p ->
            if (app.player.now.value?.let { it.bookId == book.id && it.playing } != true) positionOf(p)?.let { app.library.moveTo(book.id, it, Source.EYES); app.player.follow(it) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF3A413D)).pointerInput(Unit) {
        awaitEachGesture {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 3f)
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }) {
        val width = maxWidth * zoom
        val pixels = with(LocalDensity.current) { (maxWidth * if (zoom > 1.4f) 2f else 1f).roundToPx() }.coerceAtMost(2400)
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(width), list, contentPadding = PaddingValues(top = 84.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(count) { i ->
                    val image = produceState<Bitmap?>(null, i, pixels) { value = cache.get(i, pixels) ?: value }.value
                    if (image == null) Box(Modifier.fillMaxWidth().aspectRatio(0.7f).background(Color.White))
                    else Image(image.asImageBitmap(), "Pagina ${i + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Înapoi") }
                Text("Pagina ${page + 1} din $count", Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.titleSmall)
                onText?.let { IconButton({ app.scope.launch { positionOf(page)?.let { p -> if (pageOf(book.position) != page) app.library.moveTo(book.id, p, Source.EYES) }; it() } }) { Icon(Icons.AutoMirrored.Rounded.Article, "Vezi ca text") } }
            }
        }
    }
}
