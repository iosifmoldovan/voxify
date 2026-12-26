@file:OptIn(FlowPreview::class)

package ro.voxify.app.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedVisibility
import ro.voxify.app.data.Paper
import ro.voxify.app.data.PageTurn
import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.IconToggleButton
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import ro.voxify.app.VoxifyApp
import ro.voxify.app.data.MarkStyle
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.core.Area
import ro.voxify.core.BookContent
import ro.voxify.core.BookLink
import ro.voxify.core.Crop
import ro.voxify.core.Ink
import ro.voxify.core.InkStroke
import ro.voxify.core.InkText
import ro.voxify.core.Margins
import ro.voxify.core.Trim
import ro.voxify.core.Passage
import ro.voxify.core.PageWords
import ro.voxify.core.Words
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
import ro.voxify.app.data.PrintedPages
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.core.Found
import ro.voxify.core.PageBox
import ro.voxify.core.PageMatch
import ro.voxify.core.Citation
import ro.voxify.core.Position

private class PageCache(private val file: File) {
    private val lock = Mutex()
    private val cache = object : LruCache<String, Bitmap>(96 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    private val contents = HashMap<Int, Crop?>()
    suspend fun get(page: Int, width: Int): Bitmap? = cache.get("$page.$width") ?: lock.withLock {
        withContext(Dispatchers.IO) { runCatching { PdfExtractor.render(file, page, width) }.getOrNull()?.also { cache.put("$page.$width", it) } }
    }

    /** The part of a page that has something printed on it. */
    suspend fun content(page: Int): Crop? = lock.withLock {
        if (page in contents) contents[page] else withContext(Dispatchers.IO) {
            runCatching {
                val small = PdfExtractor.render(file, page, 200)
                val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
                Margins.content(pixels, small.width, small.height)
            }.getOrDefault(Crop())
        }.also { contents[page] = it }
    }
}

/** What is written on the pages of one book. A page is taken from the database once, when the book is opened. */
@Stable
class PageBoards(private val bookId: String, private val app: VoxifyApp) {
    private var stored by mutableStateOf<Map<Int, String>?>(null)
    private val boards = HashMap<Int, InkBoard>()
    private val savers = HashMap<Int, InkSaver>()
    /** The page written on last, which is where undo belongs. */
    var last by mutableStateOf<InkBoard?>(null)
        private set

    suspend fun load() { stored = app.db.ink().pagesOf(bookId).associate { it.page to it.ink } }

    /** Null until the ink is known, and for a page whose ink cannot be read. */
    fun of(page: Int): InkBoard? = boards[page] ?: stored?.let { all ->
        Ink.decode(all[page].orEmpty())?.let { items ->
            InkBoard(items) { b ->
                last = b
                savers.getOrPut(page) { InkSaver(app.scope) { app.notebooks.writePage(bookId, page, it) } }.save(b.items)
            }.also { boards[page] = it }
        }
    }
    fun chosen(): InkBoard? = boards.values.firstOrNull { it.chosen.isNotEmpty() }
    fun close() = savers.values.forEach { it.close() }
}

/** Where the words of [part] are printed. */
suspend fun boxesOf(content: BookContent, printed: PrintedPages, part: Selection): List<PageBox> = withContext(Dispatchers.Default) {
    val blocks = content.chapters.getOrNull(part.from.chapter)?.blocks ?: return@withContext emptyList()
    (part.from.block..minOf(part.to.block, blocks.lastIndex)).flatMap { b ->
        val block = blocks[b]
        val range = part.rangeIn(b, block.text.length)
        val first = block.page
        if (range == null || first == null || !block.isVisible) emptyList() else PageMatch.locate(first, block.text, range.first, range.last + 1, printed::text)
    }
}

/** The PDF exactly as printed, with highlights, handwriting and the sentence being spoken on it. */
@Composable
fun PagesReader(book: Book, open: OpenBook, place: Place, nav: NavHostController, settings: Settings, goTo: Visit?, onNotebook: () -> Unit, onText: (() -> Unit)?) {
    val app = LocalContext.current.app
    val file = remember { app.library.source(book) }
    val cache = remember { PageCache(file) }
    val count by produceState<Int?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { PdfExtractor.pageCount(file) }.getOrDefault(0) } }
    when (val pages = count) {
        null -> ReaderWait(nav, null)
        0 -> ReaderWait(nav, tr("Paginile nu pot fi deschise.", "The pages can't be opened.")) {
            onText?.let { TextButton(it) { Text(tr("Vezi ca text", "View as text")) } }
        }
        else -> BoxWithConstraints { PagesBody(book, open, place, nav, settings, goTo, onNotebook, onText, cache, pages, if (maxWidth >= 840.dp && maxWidth > maxHeight) 2 else 1) }
    }
}

/** Keeps an enlarged page from being pushed off the screen. */
private fun kept(moved: Offset, zoom: Float, size: IntSize): Offset {
    val x = size.width * (zoom - 1f) / 2; val y = size.height * (zoom - 1f) / 2
    return Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
}

/** Colours the page and everything on it at once, so that marks and ink stay readable on any paper. */
private fun Modifier.inPaper(filter: ColorFilter?) = if (filter == null) this else drawWithContent {
    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = filter }) }
    drawContent()
    drawIntoCanvas { it.restore() }
}

private class PageMark(val box: PageBox, val note: Note)

/** Where a printed page stands on the screen, and how it is cut. */
private class Shown(val page: Int, val coordinates: LayoutCoordinates, val crop: Crop)

@Composable
private fun PagesBody(book: Book, open: OpenBook, place: Place, nav: NavHostController, settings: Settings, goTo: Visit?, onNotebook: () -> Unit, onText: (() -> Unit)?, cache: PageCache, count: Int, across: Int) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val clipboard = LocalClipboard.current
    val lightApp = MaterialTheme.colorScheme.background.luminance() > 0.5f
    /** The page seen last, for when the way of turning them changes. */
    val latest = remember { intArrayOf(-1) }
    val list = remember(across, settings.pdfTurn) { LazyListState((if (latest[0] >= 0) latest[0] else pageOf(open.content, book.hasText, place.position)).coerceIn(0, count - 1) / across) }
    /** One page at a time, turned with a swipe or a touch at the edge, or a long roll of them. */
    val paged = settings.pdfTurn == PageTurn.PAGES
    val rows = (count + across - 1) / across
    val pager = remember(across, paged) { PagerState((if (latest[0] >= 0) latest[0] else pageOf(open.content, book.hasText, place.position)).coerceIn(0, count - 1) / across) { rows } }
    /** Whether the bars are shown; only turned pages can be seen without them. */
    var bars by rememberSaveable { mutableStateOf(true) }
    val page by remember(list, pager, paged) { derivedStateOf { (if (paged) pager.currentPage else list.layoutInfo.let { i -> i.visibleItemsInfo.lastOrNull { it.offset < i.viewportSize.height / 2 }?.index } ?: list.firstVisibleItemIndex) * across } }
    latest[0] = page
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var left by remember { mutableFloatStateOf(0f) }
    /** How far an enlarged page has been moved, when pages are turned. */
    var moved by remember { mutableStateOf(Offset.Zero) }
    var byHand by remember { mutableStateOf(false) }
    /** True while the list scrolls by itself. */
    var moving by remember { mutableStateOf(false) }
    val voice = voiceOn(book.id)
    val voiceActive = voice?.isActive == true
    val voiceNow by rememberUpdatedState(voiceActive)
    var follow by rememberSaveable { mutableStateOf(true) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val asking = rememberAsking(book.id)
    var hit by remember { mutableStateOf<Found?>(null) }
    val scope = rememberCoroutineScope()

    val tools = rememberInkTools(settings)
    /** With the tools out, a finger may write as well; put away, a finger selects words. The pen always writes. */
    var writing by rememberSaveable { mutableStateOf(false) }
    val boards = remember(book.id) { PageBoards(book.id, app) }
    LaunchedEffect(boards) { boards.load() }
    DisposableEffect(boards) { onDispose { boards.close() } }
    // The tools come by themselves with the first stroke of the pen; once put away, the pen writes again and does not erase.
    LaunchedEffect(boards.last?.items) { if (boards.last != null && !tools.finger) writing = true }
    LaunchedEffect(writing) { if (!writing && tools.tool != Tool.MARKER) tools.tool = Tool.PEN }
    var editing by remember { mutableStateOf<Pair<InkBoard, TextEditing>?>(null) }
    val readInk = rememberInkReader()

    var selection by remember { mutableStateOf<Selection?>(null) }
    var meaning by rememberSaveable { mutableStateOf<String?>(null) }
    var passage by remember { mutableStateOf<Passage?>(null) }
    val hasBible = app.library.bibleId.collectAsStateWithLifecycle().value != null
    var noting by rememberSaveable(stateSaver = NoteSaver) { mutableStateOf<Note?>(null) }
    val notes by remember(book.id) { app.db.notes().of(book.id) }.collectAsStateWithLifecycle(emptyList())
    BackHandler(selection != null || writing) { if (selection != null) selection = null else writing = false }

    val printed = remember(book.id) { PrintedPages(app, app.library.source(book), app.library.recognised(book.id)) }
    DisposableEffect(printed) { onDispose { app.scope.launch { printed.close() } } }
    suspend fun boxesOf(at: Position, end: Int): List<PageBox> = boxesOf(open.content, printed, Selection(at, at.copy(offset = end)))
    val spoken by produceState(emptyList<PageBox>(), voice?.position, voiceActive, open) {
        value = if (voice != null && voiceActive) boxesOf(voice.position, voice.segment.end) else emptyList()
    }
    val matched by produceState(emptyList<PageBox>(), hit, open) { value = hit?.let { boxesOf(it.at, it.end) }.orEmpty() }
    val chosen by produceState(emptyList<PageBox>(), selection, open) { value = selection?.let { boxesOf(open.content, printed, it) }.orEmpty() }
    val known = remember(open) { HashMap<String, List<PageBox>>() }
    val marks by produceState(emptyMap<Int, List<PageMark>>(), notes, open) {
        if (!book.hasText) return@produceState
        val found = ArrayList<PageMark>()
        val near = pageOf(open.content, true, place.position)
        // The pages being looked at first, then the rest of the book.
        for (n in notes.filter { it.kind != NoteKind.BOOKMARK }.sortedBy { abs(pageOf(open.content, true, it.position) - near) }) {
            val key = "${n.uid}.${n.position}.${n.endBlock}.${n.end}"
            val old = known[key]
            found += (old ?: boxesOf(open.content, printed, n.selection()).also { known[key] = it }).map { PageMark(it, n) }
            if (old == null) value = found.groupBy { it.box.page }
        }
        value = found.groupBy { it.box.page }
    }
    val words = remember(open) { mutableStateMapOf<Int, PageWords>() }
    val common by produceState(Trim(), settings.trimPages, cache) {
        value = Trim()
        // A sample from all over the book, without its cover: every time a page and the one facing it.
        if (settings.trimPages) value = Margins.common((1..8).flatMap { n -> ((count - 1L) * n / 8).toInt().let { listOf(it - 1, it) } }.filter { it > 0 || count < 4 && it == 0 }.distinct().mapNotNull { i -> cache.content(i)?.let { i to it } }.toMap())
    }
    val shown = remember { HashMap<Int, Shown>() }
    val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var placed by remember { mutableIntStateOf(0) }

    /** Brings a place on a page to the upper third of the screen, unless it is in good view already. */
    suspend fun bring(target: Int, top: Float) {
        moving = true
        try {
            val row = (target / across).coerceIn(0, (count - 1) / across)
            if (paged) { if (abs(pager.currentPage - row) == 1) pager.animateScrollToPage(row) else if (pager.currentPage != row) pager.scrollToPage(row); return }
            if (list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == row } ?: return
            val screen = list.layoutInfo.viewportSize.height
            val y = item.offset + item.size * top
            if (y < screen * 0.12f || y > screen * 0.62f) list.animateScrollBy(y - screen * 0.3f)
        } finally {
            moving = false
        }
    }
    LaunchedEffect(spoken, voice?.position, follow) {
        if (voice == null || !voiceActive || !follow || writing) return@LaunchedEffect
        place.put(voice.position, kept = false)
        spoken.firstOrNull()?.let { bring(it.page, it.top) }
    }
    LaunchedEffect(matched) { matched.firstOrNull()?.let { bring(it.page, it.top) } }
    LaunchedEffect(goTo) { goTo?.to?.let { follow = false; place.jump(it, remember = !voiceNow); bring(pageOf(open.content, book.hasText, it), 0f) } }

    fun save() = app.keep(book, place, endOf(open.content, book.hasText).takeIf { page + across > count - 1 })
    fun showText() {
        if (page != pageOf(open.content, book.hasText, place.position) / across * across) place.put(positionOf(open.content, book.hasText, page), kept = !voiceNow)
        save()
        onText?.invoke()
    }

    LaunchedEffect(pager.currentPage, paged) { if (paged) { zoom = 1f; moved = Offset.Zero } }
    LaunchedEffect(list, pager) {
        launch { snapshotFlow { (if (paged) pager.isScrollInProgress else list.isScrollInProgress) && !moving }.filter { it }.collect { byHand = true; bars = false; if (voiceNow) follow = false } }
        launch {
            snapshotFlow { if (byHand && !moving) page else null }.filter { it != null }.debounce(700).collect { p ->
                place.put(positionOf(open.content, book.hasText, p!!), kept = !voiceNow)
            }
        }
        snapshotFlow { Triple(place.position, place.kept, page) }.debounce(600).collect { save() }
    }
    KeepScreenOn(page to boards.last?.items)
    val saveNow by rememberUpdatedState(::save)
    DisposableEffect(Unit) { onDispose { saveNow() } }
    val paper = printedPaper(settings.paper)
    val filter = remember(settings.paper) { paperFilter(settings.paper) }
    val barsShown = !paged || bars || writing
    SystemBars(lightTop = if (barsShown) lightApp else paper.isLight, lightBottom = if (!paged) voice != null && lightApp else if (barsShown) lightApp else paper.isLight)
    fun turnPage(by: Int) { bars = false; val next = (pager.targetPage + by).coerceIn(0, rows - 1); if (next != pager.targetPage) scope.launch { pager.animateScrollToPage(next) } }

    // Places on the screen and on the paper.
    fun pageAt(p: Offset): Shown? {
        val from = root[0]?.takeIf { it.isAttached } ?: return null
        return shown.values.filter { it.coordinates.isAttached }.minByOrNull { s -> s.coordinates.localPositionOf(from, p).let { l -> maxOf(-l.y, l.y - s.coordinates.size.height, 0f) + maxOf(-l.x, l.x - s.coordinates.size.width, 0f) } }
    }
    fun wordAt(p: Offset): Position? {
        val s = pageAt(p) ?: return null
        val local = s.coordinates.localPositionOf(root[0]!!, p)
        return words[s.page]?.at(s.crop.left + local.x / s.coordinates.size.width * s.crop.width, s.crop.top + local.y / s.coordinates.size.height * s.crop.height)
    }
    fun footOf(box: PageBox?, end: Boolean): Offset? {
        val s = shown[box?.page ?: return null]?.takeIf { it.coordinates.isAttached } ?: return null
        val x = ((if (end) box.right else box.left) - s.crop.left) / s.crop.width * s.coordinates.size.width
        return root[0]?.takeIf { it.isAttached }?.localPositionOf(s.coordinates, Offset(x, (box.bottom - s.crop.top) / s.crop.height * s.coordinates.size.height))
    }
    fun quoteOf(part: Selection) = open.content.chapters[part.from.chapter].blocks.let { blocks ->
        (part.from.block..part.to.block).filter { blocks[it].isVisible }.mapNotNull { b -> part.rangeIn(b, blocks[b].text.length)?.let { blocks[b].text.substring(it) } }.joinToString("\n")
    }
    fun note(part: Selection, kind: NoteKind, color: Int, style: MarkStyle) = Note(
        bookId = book.id, kind = kind, chapter = part.from.chapter, block = part.from.block, start = part.from.offset, endBlock = part.to.block, end = part.to.offset,
        quote = quoteOf(part), color = color, createdAt = System.currentTimeMillis(), style = style.ordinal,
    )
    /** A marker drawn along printed words marks exactly those; elsewhere it stays a stroke. */
    fun marked(stroke: InkStroke, board: InkBoard, onPage: Int, ratio: Float) {
        val p = stroke.points
        fun at(i: Int) = words[onPage]?.at(p.x(i) / Ink.PAGE, p.y(i) / Ink.PAGE / ratio)
        val steep = stroke.bounds.height > 160 && stroke.bounds.width < stroke.bounds.height / 3
        val a = at(0); val b = at(p.size - 1)
        if (a == null || b == null || a.chapter != b.chapter || steep || stroke.bounds.width < 12) { board.add(stroke); return }
        fun word(q: Position) = Words.around(open.content.chapters[q.chapter].blocks[q.block].text, q.offset).let { (s, e) -> Selection(q.copy(offset = s), q.copy(offset = e)) }
        val (first, second) = if (a <= b) word(a) to word(b) else word(b) to word(a)
        val color = highlightColors.indices.minBy { i -> highlightColors[i].let { c -> val m = Color(stroke.color); abs(c.red - m.red) + abs(c.green - m.green) + abs(c.blue - m.blue) } }
        app.scope.launch { app.library.addNote(note(Selection(first.from, second.to), NoteKind.HIGHLIGHT, color, MarkStyle.MARKER)) }
    }
    val marksNow by rememberUpdatedState(marks)
    val chosenNow by rememberUpdatedState(chosen)
    val select = SelectHost(
        at = ::wordAt, text = { open.content.chapters[it.chapter].blocks[it.block].text }, selection = { selection }, onSelect = { hit = null; selection = it },
        ends = { placed; list.firstVisibleItemScrollOffset; pager.currentPageOffsetFraction; zoom; moved; footOf(chosenNow.firstOrNull(), false) to footOf(chosenNow.lastOrNull(), true) },
        onTap = { p ->
            val s = pageAt(p)
            val local = s?.coordinates?.localPositionOf(root[0]!!, p)
            val mark = if (s == null || local == null) null else {
                val x = s.crop.left + local.x / s.coordinates.size.width * s.crop.width; val y = s.crop.top + local.y / s.coordinates.size.height * s.crop.height
                marksNow[s.page]?.firstOrNull { x in it.box.left..it.box.right && y in it.box.top..it.box.bottom }
            }
            hit = null
            val reference = if (hasBible && selection == null && mark == null) wordAt(p)?.let { passageAt(open.content, it) } else null
            val wide = root[0]?.size?.width ?: 0
            when {
                selection != null -> selection = null
                mark != null -> noting = mark.note
                reference != null -> passage = reference
                !paged || writing -> {}
                p.x < wide * 0.24f -> turnPage(-1)
                p.x > wide * 0.76f -> turnPage(1)
                else -> bars = !bars
            }
        },
        scrollBy = { if (!paged) list.dispatchRawDelta(it) }, fingerSelects = { !(writing && tools.finger) && book.hasText },
    )
    val selectNow by rememberUpdatedState(select)
    fun openLink(link: BookLink) { if (link.book == book.fingerprint) scope.launch { bring(pageOf(open.content, book.hasText, link.position), 0f) } else scope.launch { app.db.books().byFingerprint(link.book)?.let { nav.reader(it.id, link.position) } ?: message(tr("„${link.title}” nu este pe acest dispozitiv.", "“${link.title}” is not on this device.")) } }
    fun crop(area: Area, onPage: Int) = app.scope.launch {
        tools.tool = Tool.PEN
        val picture = withContext(Dispatchers.IO) { runCatching { PdfExtractor.render(app.library.source(book), onPage, 1800) }.getOrNull() } ?: return@launch
        val scale = picture.width / Ink.PAGE
        val x = (area.left * scale).toInt().coerceIn(0, picture.width - 2); val y = (area.top * scale).toInt().coerceIn(0, picture.height - 2)
        val part = Bitmap.createBitmap(picture, x, y, (area.width * scale).toInt().coerceIn(1, picture.width - x), (area.height * scale).toInt().coerceIn(1, picture.height - y))
        app.notebooks.clipPicture(app.notebooks.of(book), part, BookLink(book.fingerprint, positionOf(open.content, book.hasText, onPage), book.title))
        message(tr("Decupajul este în caietul cărții.", "The clipping is in the book's notebook."))
    }

    val voiceColor = Color(0xFFF2BC4B).copy(alpha = 0.6f)
    val hitColor = Color(0xFF6FBF9B).copy(alpha = 0.6f)
    val chosenColor = Color(0xFF7FB2E5).copy(alpha = 0.6f)
    val accent = Color(0xFF1C5A47)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(if (paged) paper.background else Color(0xFF3A413D)),
    ) {
        val width = if (paged) maxWidth else maxWidth * zoom
        val side = maxWidth > 700.dp
        val pixels = with(LocalDensity.current) { (maxWidth / across * if (zoom > 1.4f) 2f else 1f).roundToPx() }.coerceAtMost(2600)
        val viewport = constraints.maxWidth.toFloat()
        val maxLeft = (viewport * zoom - viewport).coerceAtLeast(0f)
        val pan = rememberScrollableState { delta ->
            val next = (left - delta).coerceIn(0f, maxLeft)
            val consumed = left - next
            left = next
            consumed
        }

        @Composable
        fun PrintedPage(i: Int, modifier: Modifier) {
            val image = produceState<Bitmap?>(null, i, pixels) { value = cache.get(i, pixels) ?: value }.value
            val crop by produceState(common.of(i), i, common) { value = if (common == Trim()) Crop() else Margins.of(common, i, cache.content(i)) }
            if (image == null) { Box(modifier.aspectRatio(0.7f).background(Color.White)); return }
            LaunchedEffect(i, open) { if (book.hasText && i !in words) withContext(Dispatchers.Default) { PageMatch.words(open.content, i, printed::text) }?.let { words[i] = it } }
            val board = boards.of(i)
            DisposableEffect(i) { onDispose { shown.remove(i) } }
            val ratio = image.height.toFloat() / image.width
            val picture = remember(image) { image.asImageBitmap() }
            val size = remember { arrayOf(IntSize.Zero) }
            val cut by rememberUpdatedState(crop)
            fun unit() = size[0].width / cut.width / Ink.PAGE
            val input = if (board == null) Modifier else {
                val host = remember(board) {
                    InkHost(
                        tools, board, unit = ::unit, toPage = { p -> Offset(p.x / unit() + cut.left * Ink.PAGE, p.y / unit() + cut.top * Ink.PAGE * ratio) }, link = { app.heardNow() },
                        fingerAllowed = { writing }, onText = { p -> editing = board to TextEditing(p, Ink.at(board.items, p.x, p.y, 0f) as? InkText) },
                        onMark = { stroke -> marked(stroke, board, i, ratio) }, onCrop = { area -> crop(area, i) },
                    )
                }
                Modifier.inkInput(host)
            }
            Box(
                modifier.aspectRatio(crop.width / (crop.height * ratio)).clipToBounds().onSizeChanged { size[0] = it }
                    .onGloballyPositioned { shown[i] = Shown(i, it, crop); placed++ }.then(input)
                    .semantics { contentDescription = tr("Pagina ${i + 1}", "Page ${i + 1}") }.inPaper(filter).drawBehind {
                        val wide = this.size.width / crop.width
                        val high = this.size.height / crop.height
                        val x = -crop.left * wide; val y = -crop.top * high
                        drawImage(picture, dstOffset = IntOffset(x.roundToInt(), y.roundToInt()), dstSize = IntSize(wide.roundToInt(), high.roundToInt()), filterQuality = FilterQuality.Medium)
                        fun area(box: PageBox) = Offset(x + box.left * wide, y + box.top * high) to Size((box.right - box.left) * wide, (box.bottom - box.top) * high)
                        // Like a highlighter pen: the letters stay dark under the colour.
                        fun mark(box: PageBox, color: Color) = area(box).let { (at, s) -> drawRect(color, at, s, blendMode = BlendMode.Multiply) }
                        marks[i]?.forEach { m ->
                            val color = highlightColors[m.note.color.coerceIn(highlightColors.indices)]
                            if (m.note.mark == MarkStyle.MARKER) mark(m.box, color.copy(alpha = 0.6f))
                            else area(m.box).let { (at, s) -> drawRect(color, at + Offset(0f, s.height * if (m.note.mark == MarkStyle.UNDERLINE) 0.94f else 0.5f), Size(s.width, (s.height * 0.09f).coerceAtLeast(2f))) }
                        }
                        matched.forEach { if (it.page == i) mark(it, hitColor) }
                        spoken.forEach { if (it.page == i) mark(it, voiceColor) }
                        chosen.forEach { if (it.page == i) mark(it, chosenColor) }
                        if (board != null) {
                            onPage(x, y, wide / Ink.PAGE) { app.painter.draw(it, board.items) }
                            drawAtWork(board, app.painter, x, y, wide / Ink.PAGE, accent)
                        }
                    },
            )
        }

        // Only the pages: the bars above and below them must answer even right after the pen.
        Box(
            Modifier.fillMaxSize().onGloballyPositioned { root[0] = it }.palmGuard(tools).pointerInput(list, paged) {
            awaitEachGesture {
                var previous: Offset? = null
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed && it.type == PointerType.Touch && !it.isConsumed } > 1) {
                        val now = event.calculateCentroid(useCurrent = true)
                        val before = previous ?: now
                        val next = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                        val factor = if (zoom == 0f) 1f else next / zoom
                        val viewport = size.width.toFloat()
                        if (paged) {
                            val middle = Offset(size.width / 2f, size.height / 2f)
                            moved = kept(now - middle - (before - middle - moved) * factor, next, size)
                            zoom = next
                            previous = now
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        left = zoomed(left, before.x, now.x, factor).coerceIn(0f, (viewport * next - viewport).coerceAtLeast(0f))
                        val top = 84.dp.toPx()
                        val under = list.layoutInfo.visibleItemsInfo.firstOrNull { before.y - top >= it.offset && before.y - top < it.offset + it.size }
                        if (under != null) {
                            val yInItem = before.y - top - under.offset
                            list.requestScrollToItem(under.index, (yInItem * factor - (now.y - top)).roundToInt())
                        }
                        zoom = next
                        previous = now
                        event.changes.forEach { it.consume() }
                    } else previous = null
                } while (event.changes.any { it.pressed })
            }
        }.selectText(open) { selectNow }.then(
            if (!paged) Modifier.navigationBarsPadding().scrollable(pan, Orientation.Horizontal)
            else Modifier.pointerInput(zoom > 1f) { if (zoom > 1f) detectDragGestures { change, by -> change.consume(); moved = kept(moved + by, zoom, size) } },
        ),
        ) {
            if (paged) HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, userScrollEnabled = zoom <= 1f, key = { it }) { row ->
                Row(
                    Modifier.fillMaxSize().graphicsLayer { if (row == pager.currentPage) { scaleX = zoom; scaleY = zoom; translationX = moved.x; translationY = moved.y } }.windowInsetsPadding(safe(WindowInsetsSides.Vertical)),
                    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                ) { for (i in row * across until minOf((row + 1) * across, count)) key(i) { PrintedPage(i, Modifier.weight(1f, fill = false)) } }
            } else LazyColumn(
                Modifier.width(width).offset { IntOffset(-left.roundToInt(), 0) }, list,
                contentPadding = PaddingValues(top = 84.dp, bottom = if (book.hasText || writing) 130.dp else 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(rows) { row ->
                    if (across == 1) PrintedPage(row, Modifier.fillMaxWidth())
                    else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in row * across until (row + 1) * across) if (i < count) key(i) { PrintedPage(i, Modifier.weight(1f)) } else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (selection != null) SelectionKnobs(accent) { selectNow.ends() }
        AnimatedVisibility(barsShown, enter = slideInVertically { -it }, exit = slideOutVertically { -it }) { ReaderBar(nav) {
            Text(tr("${page + 1} din $count", "${page + 1} of $count"), Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            IconToggleButton(writing, { writing = it }) { Icon(Icons.Rounded.Edit, tr("Scrie pe pagină", "Write on the page")) }
            IconButton(onNotebook) { Icon(Icons.Rounded.Draw, tr("Caietul cărții", "The book's notebook")) }
            if (book.hasText && settings.hasAi) IconButton({ sheet = "ask" }) { Icon(Icons.Rounded.AutoAwesome, tr("Întreabă despre carte", "Ask about the book")) }
            if (book.hasText) IconButton({ sheet = "search" }) { Icon(Icons.Rounded.Search, tr("Caută în carte", "Search in the book")) }
            if (book.hasText && settings.hasAi && onText != null && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) MoreMenu(tr("Aspectul paginilor", "Page layout") to { sheet = "pages" }, tr("Vezi ca text", "View as text") to { showText() })
            else {
                IconButton({ sheet = "pages" }) { Icon(Icons.Rounded.Crop, tr("Aspectul paginilor", "Page layout")) }
                onText?.let { IconButton({ showText() }) { Icon(Icons.AutoMirrored.Rounded.Article, tr("Vezi ca text", "View as text")) } }
            }
        } }
        val picked = boards.of(page)?.takeIf { it.chosen.isNotEmpty() } ?: boards.chosen()
        if (picked != null) {
            val things = picked.selection
            val link = things.firstNotNullOfOrNull { it.link }
            ChosenBar(
                tools, picked, Modifier.align(Alignment.TopCenter).padding(top = 100.dp), onCopy = { InkClipboard.items = things; message(tr("Copiat. Îl poți lipi pe orice foaie sau pagină.", "Copied. You can paste it on any sheet or page.")) },
                onRead = { readInk(picked) }.takeIf { things.any { it is InkStroke } }, onEdit = (things.singleOrNull() as? InkText)?.let { t -> { editing = picked to TextEditing(Offset(t.x, t.y), t) } },
                onListen = link?.let { l -> { scope.launch { app.db.books().byFingerprint(l.book)?.let { app.player.play(it, l.position) } }; Unit } }, onOpen = link?.takeIf { it.book != book.fingerprint }?.let { l -> { openLink(l) } },
            )
        }
        val part = selection
        if (writing && part == null) InkBar(
            tools, boards.last ?: boards.of(page), side,
            listOfNotNull(
                InkExtra(tr("Decupează în caiet", "Clip to notebook"), Icons.Rounded.Crop) { tools.tool = Tool.CROP; message(tr("Trage un dreptunghi peste ce vrei să decupezi.", "Draw a rectangle over what you want to clip.")) },
                InkExtra(tr("Lipește ce ai copiat", "Paste what you copied"), Icons.Rounded.ContentPaste) {
                    boards.of(page)?.let { b -> val copies = Ink.freshCopy(InkClipboard.items, 30f, 30f); b.commit(b.items + copies); tools.tool = Tool.LASSO; b.chosen = copies.map { it.id }.toSet() }
                }.takeIf { InkClipboard.items.isNotEmpty() },
            ),
            Modifier.align(if (side) Alignment.CenterEnd else Alignment.BottomCenter).navigationBarsPadding().padding(10.dp).padding(bottom = if (voice != null && !side) 76.dp else 0.dp), onClose = { writing = false },
        )
        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            if (part != null) {
                fun done(action: () -> Unit) = { action(); selection = null }
                SelectionBar(
                    settings, silenced = false,
                    SelectionActions(
                        onClose = done {}, onColor = { c, style -> app.scope.launch { app.library.addNote(note(part, NoteKind.HIGHLIGHT, c, style)) }; selection = null },
                        onNote = done { noting = note(part, NoteKind.NOTE, settings.lastColor, MarkStyle.MARKER) }, onClip = done { app.clip(book, quoteOf(part), part.from) { message(tr("Pus în caietul cărții.", "Added to the book's notebook.")) } }, onCorrect = null,
                        onCopy = done { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(tr("Citat", "Quote"), Citation.of(open.content, quoteOf(part), part.from, part.to)))) } }, onListen = done { follow = true; app.player.play(book, part.from) }, onSilence = null,
                        onMeaning = { meaning = quoteOf(part); selection = null },
                        onExplain = done { asking.explain(open, part, settings); sheet = "ask" }.takeIf { settings.hasAi },
                    ),
                )
            } else {
                if (book.hasText && voiceActive && !follow && !writing) Button(
                    { follow = true }, Modifier.padding(bottom = 10.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary),
                ) { Text(tr("Revino la voce", "Back to the voice")) }
                AnimatedVisibility(barsShown, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (book.hasText && voice == null && !writing) ListenButton(Modifier.padding(bottom = 14.dp).then(if (paged) Modifier else Modifier.navigationBarsPadding())) {
                            follow = true
                            val here = place.position
                            app.player.play(book, if (pageOf(open.content, true, here) == page) here else positionOf(open.content, true, page))
                        }
                        if (paged && !writing) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                            Box(if (voice == null) Modifier.navigationBarsPadding() else Modifier) {
                                PageStrip(page, count, { cache.get(it, 220) }, { sheet = "chapters" }.takeIf { book.hasText }) { to -> follow = false; byHand = true; scope.launch { bring(to, 0f) } }
                            }
                        }
                        if (voice != null) ReaderPlayer(book.id, settings.skipSeconds, { nav.navigate("player") { launchSingleTop = true } }) { save(); follow = true; app.player.toggle() }
                    }
                }
            }
        }
    }
    when (sheet) {
        "search" -> SearchSheet(open, { sheet = null }) { found ->
            sheet = null
            follow = false
            hit = found
            place.jump(found.at, remember = !voiceNow)
            scope.launch { bring(pageOf(open.content, true, found.at).coerceIn(0, count - 1), 0f) }
        }
        "ask" -> AskSheet(asking, book, open, positionOf(open.content, true, page), settings, { sheet = null }) { at ->
            sheet = null
            follow = false
            place.jump(at, remember = !voiceNow)
            scope.launch { bring(pageOf(open.content, true, at).coerceIn(0, count - 1), 0f) }
        }
        "chapters" -> ChapterSheet(open, place.position.chapter, { sheet = null }) { at ->
            sheet = null
            follow = false
            place.jump(at, remember = !voiceNow)
            scope.launch { bring(pageOf(open.content, true, at).coerceIn(0, count - 1), 0f) }
        }
        "pages" -> TextSheet(settings, pages = true) { sheet = null }
    }
    passage?.let { p -> PassageSheet(p, book, nav, { passage = null }, if (open.content.bible == null) null else { at -> follow = false; place.jump(at, remember = !voiceNow); scope.launch { bring(pageOf(open.content, true, at), 0f) } }) }
    meaning?.let { WordSheet(it, book.lang) { meaning = null } }
    noting?.let { n -> NoteDialog(n, settings) { noting = null } }
    editing?.let { (board, e) -> TextBoxDialog(e, tools, board) { editing = null } }
}
