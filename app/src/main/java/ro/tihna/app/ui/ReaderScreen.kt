@file:OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)

package ro.tihna.app.ui

import android.app.Activity
import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ro.tihna.app.app
import ro.tihna.app.data.Book
import ro.tihna.app.data.BookFormat
import ro.tihna.app.data.Note
import ro.tihna.app.data.NoteKind
import ro.tihna.app.data.OpenBook
import ro.tihna.app.data.Paper
import ro.tihna.app.data.ReaderFont
import ro.tihna.app.data.Settings
import ro.tihna.app.data.Source
import ro.tihna.core.Block
import ro.tihna.core.BlockKind
import ro.tihna.core.Position
import ro.tihna.core.Sentences

private class Page(val background: Color, val ink: Color)

@Composable
private fun page(paper: Paper): Page = when (paper) {
    Paper.AUTO -> if (MaterialTheme.colorScheme.background.luminance() > 0.5f) Page(Color(0xFFFAFBF7), Color(0xFF1B2520)) else Page(Color(0xFF111815), Color(0xFFD3DCD6))
    Paper.WHITE -> Page(Color.White, Color(0xFF151515))
    Paper.SEPIA -> Page(Color(0xFFF2E6CE), Color(0xFF3D3020))
    Paper.NIGHT -> Page(Color.Black, Color(0xFFABB3AE))
}

private fun ReaderFont.family(): FontFamily = when (this) { ReaderFont.LITERATA -> Literata; ReaderFont.ATKINSON -> Atkinson; ReaderFont.SYSTEM -> FontFamily.Default }

private data class Selection(val from: Position, val to: Position) {
    fun rangeIn(block: Int, length: Int): IntRange? {
        if (block < from.block || block > to.block) return null
        val start = if (block == from.block) from.offset else 0
        val end = if (block == to.block) to.offset else length
        return if (start < end) start until end.coerceAtMost(length) else null
    }
}

@Composable
fun SystemBars(lightBackground: Boolean) {
    val view = LocalView.current
    DisposableEffect(lightBackground) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = lightBackground
        bars?.isAppearanceLightNavigationBars = lightBackground
        onDispose { if (before != null) { bars.isAppearanceLightStatusBars = before; bars.isAppearanceLightNavigationBars = before } }
    }
}

@Composable
fun ReaderScreen(id: String, at: Position?, nav: NavHostController, settings: Settings) {
    val app = LocalContext.current.app
    val book = app.library.books.collectAsStateWithLifecycle(null).value?.firstOrNull { it.id == id } ?: return
    val open = openBook(id) ?: return
    val colors = page(settings.paper)
    SystemBars(colors.background.luminance() > 0.5f)
    val start = remember { at ?: app.player.now.value?.takeIf { it.bookId == id }?.position ?: book.position }
    var asPages by rememberSaveable { mutableStateOf(!book.hasText) }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (asPages) PagesReader(book, open, if (at != null) start else book.position, nav, onText = { asPages = false }.takeIf { book.hasText })
        else TextReader(book, open, start, jumped = at != null, nav, settings, colors) { asPages = true }
    }
}

@Composable
private fun TextReader(book: Book, open: OpenBook, start: Position, jumped: Boolean, nav: NavHostController, settings: Settings, colors: Page, onPages: () -> Unit) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val view = LocalView.current
    val chapters = open.content.chapters
    var chapter by rememberSaveable { mutableStateOf(start.chapter.coerceIn(chapters.indices)) }
    var target by remember { mutableStateOf<Position?>(start) }
    val list = rememberLazyListState()
    val layouts = remember(chapter) { mutableStateMapOf<Int, TextLayoutResult>() }
    val blocks = remember(open, chapter) { chapters[chapter].blocks.withIndex().filter { it.value.isVisible } }
    val now = app.player.now.collectAsStateWithLifecycle().value?.takeIf { it.bookId == book.id }
    val notes by remember(book.id) { app.db.notes().of(book.id) }.collectAsStateWithLifecycle(emptyList())
    var selection by remember(chapter) { mutableStateOf<Selection?>(null) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var follow by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var noting by remember { mutableStateOf<Pair<Note, Boolean>?>(null) }
    val left = remember { book.position }
    var canReturn by remember { mutableStateOf(jumped && book.isStarted && left != start) }
    var moved by remember { mutableStateOf(!jumped) }

    fun rowOf(block: Int) = (blocks.indexOfLast { it.index <= block }.coerceAtLeast(0)) + 1

    fun here(): Position {
        if (!list.canScrollForward && list.layoutInfo.totalItemsCount > 0 && list.canScrollBackward) {
            val last = chapters[chapter].blocks.lastIndex
            return Position(chapter, last, chapters[chapter].blocks[last].text.length)
        }
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index in 1..blocks.size && it.offset + it.size > 24 } ?: return Position(chapter)
        val block = blocks[row.index - 1]
        val layout = layouts[block.index]
        val offset = if (layout == null || row.offset >= 0) 0 else layout.getLineStart(layout.getLineForVerticalPosition(-row.offset.toFloat()))
        return Position(chapter, block.index, offset)
    }

    suspend fun show(position: Position, animate: Boolean) {
        val row = rowOf(position.block)
        if (list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
        val layout = layouts[position.block]
        val line = layout?.let { it.getLineTop(it.getLineForOffset(position.offset.coerceIn(0, it.layoutInput.text.length))) } ?: 0f
        val lead = if (animate) list.layoutInfo.viewportSize.height / 3 else 90
        val offset = line.toInt() - lead
        if (animate) list.animateScrollToItem(row, offset) else list.scrollToItem(row, offset)
    }

    fun go(position: Position) { moved = true; chapter = position.chapter; target = position }

    LaunchedEffect(target, chapter) {
        target?.let {
            show(it, animate = false)
            // The first pass lays the text out; the second can aim at the exact line.
            snapshotFlow { layouts[it.block] != null || chapters[chapter].blocks.getOrNull(it.block)?.isVisible != true }.filter { ready -> ready }.let { ready -> kotlinx.coroutines.withTimeoutOrNull(400) { ready.first() } }
            show(it, animate = false)
            target = null
        }
    }

    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) { moved = true; if (now?.playing == true) follow = false } }
    LaunchedEffect(now?.segment, now?.chapter, now?.playing, follow) {
        if (now == null || !now.playing || !follow || selection != null) return@LaunchedEffect
        if (chapter != now.chapter) go(now.position) else if (target == null) show(now.position, animate = true)
    }
    LaunchedEffect(now?.playing) { if (now?.playing == true) follow = true }

    val playing by rememberUpdatedState(now?.playing == true || now?.preparing == true)
    fun save() {
        if (playing || !moved || target != null) return
        val position = here()
        app.scope.launch {
            app.library.moveTo(book.id, position, Source.EYES)
            // The voice picks up from where the eyes stopped.
            if (app.player.isLoaded(book.id)) app.player.follow(position)
        }
    }
    LaunchedEffect(chapter, open) {
        snapshotFlow { Triple(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, target == null) }.debounce(600).collect { save() }
    }
    LaunchedEffect(list.firstVisibleItemIndex, chapter) {
        view.keepScreenOn = true
        delay(5 * 60_000)
        view.keepScreenOn = false
    }
    DisposableEffect(Unit) { onDispose { view.keepScreenOn = false; save() } }

    fun sentenceAt(block: Int, offset: Int): IntRange? {
        val text = chapters[chapter].blocks[block].text
        val all = Sentences.split(text)
        return all.lastOrNull { it.first <= offset } ?: all.firstOrNull()
    }
    fun quote(s: Selection) = (s.from.block..s.to.block).mapNotNull { b ->
        val block = chapters[chapter].blocks[b]
        if (!block.isVisible) null else s.rangeIn(b, block.text.length)?.let { block.text.substring(it.first, it.last + 1) }
    }.joinToString("\n")
    fun noteFrom(s: Selection, kind: NoteKind, color: Int) = Note(
        bookId = book.id, kind = kind, chapter = chapter, block = s.from.block, start = s.from.offset, endBlock = s.to.block, end = s.to.offset,
        quote = quote(s), color = color, createdAt = System.currentTimeMillis(),
    )

    val style = TextStyle(fontFamily = settings.font.family(), fontSize = settings.textSize.sp, lineHeight = settings.lineSpacing.em, color = colors.ink)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 84.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                if (chapter > 0) TextButton({ go(Position(chapter - 1)) }) { Text("Capitolul anterior", color = colors.ink.copy(alpha = 0.7f)) }
            }
            itemsIndexed(blocks, key = { _, b -> "$chapter.${b.index}" }) { _, (index, block) ->
                val marks = notes.filter { it.chapter == chapter && index in it.block..it.endBlock }
                BlockView(
                    block, style, colors, imageFile = { app.library.image(book.id, it) },
                    marks = marks.mapNotNull { n -> Selection(n.position, Position(chapter, n.endBlock, n.end)).rangeIn(index, block.text.length)?.let { it to highlightColors[n.color.coerceIn(highlightColors.indices)] } },
                    active = now?.takeIf { it.chapter == chapter && it.segment.block == index && (it.playing || it.preparing) }?.let { it.segment.start until it.segment.end },
                    selected = selection?.rangeIn(index, block.text.length),
                    onLayout = { layouts[index] = it },
                    onTap = { offset ->
                        val s = selection
                        val sentence = sentenceAt(index, offset)
                        when {
                            s != null && sentence != null -> {
                                val a = Position(chapter, index, sentence.first)
                                val b = Position(chapter, index, sentence.last + 1)
                                selection = if (a >= s.from && b <= s.to) null else Selection(minOf(a, s.from), maxOf(b, s.to))
                            }
                            else -> marks.firstOrNull { n -> Selection(n.position, Position(chapter, n.endBlock, n.end)).rangeIn(index, block.text.length)?.contains(offset) == true }
                                ?.let { noting = it to false } ?: run { chrome = !chrome }
                        }
                    },
                    onLongPress = { offset -> sentenceAt(index, offset)?.let { selection = Selection(Position(chapter, index, it.first), Position(chapter, index, it.last + 1)) } },
                )
            }
            item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (chapter < chapters.lastIndex) Button({ save(); go(Position(chapter + 1)) }) { Text(chapters[chapter + 1].title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    else Text("Ai ajuns la final.", color = colors.ink, fontFamily = Literata, fontSize = 20.sp)
                }
            }
        }

        AnimatedVisibility(chrome || selection != null, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Înapoi") }
                    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { sheet = "chapters" }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                        Text(chapters[chapter].title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${percent(book.progress)} · Capitole", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (book.format == BookFormat.PDF) IconButton(onPages) { Icon(Icons.Rounded.PictureAsPdf, "Pagina originală") }
                    IconButton({ sheet = "text" }) { Icon(Icons.Rounded.FormatSize, "Aspectul textului") }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            if (canReturn && selection == null) Button({ canReturn = false; go(left) }, Modifier.padding(bottom = 10.dp)) { Text("Revino unde ai rămas (${percent(open.index.progress(left))})") }
            if (now?.playing == true && !follow && selection == null) Button(
                { follow = true }, Modifier.padding(bottom = 10.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary),
            ) { Text("Revino la voce") }
            val s = selection
            when {
                s != null -> SelectionBar(
                    onClose = { selection = null },
                    onColor = { c -> app.scope.launch { app.library.addNote(noteFrom(s, NoteKind.HIGHLIGHT, c)) }; selection = null },
                    onNote = { noting = noteFrom(s, NoteKind.NOTE, 0) to true; selection = null },
                    onCopy = { val text = quote(s); scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Citat", text))) }; selection = null },
                    onListen = { app.player.play(book, s.from); selection = null }.takeIf { book.hasText },
                    onSilence = {
                        val chosen = (s.from.block..s.to.block).toSet()
                        val spoken = chapters[chapter].blocks[s.from.block].isSpoken
                        val back = chapters[chapter].blocks[s.from.block].let { if (it.skip == null) null else true }
                        app.scope.launch { app.library.setReadAloud(book.id, mapOf(chapter to chosen), if (spoken) false else back) }
                        message(if (spoken) "Vocea va sări peste acest paragraf." else "Vocea va citi acest paragraf.")
                        selection = null
                    },
                    silenced = !chapters[chapter].blocks[s.from.block].isSpoken,
                )
                now != null -> MiniPlayer(now, { nav.navigate("player") { launchSingleTop = true } }, app.player::toggle, bottomInset = true)
                else -> AnimatedVisibility(chrome, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    Button(
                        { app.player.play(book, here()) }, Modifier.navigationBarsPadding().padding(bottom = 14.dp),
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
                    ) { Icon(Icons.Rounded.Headphones, null, Modifier.size(20.dp)); Text("Ascultă de aici", Modifier.padding(start = 8.dp)) }
                }
            }
        }
    }

    when (sheet) {
        "text" -> TextSheet(settings) { sheet = null }
        "chapters" -> ChapterSheet(open, chapter, { sheet = null }) { sheet = null; go(Position(it)) }
    }
    noting?.let { (note, new) -> NoteDialog(note, new) { noting = null } }
}

@Composable
private fun BlockView(
    block: Block, base: TextStyle, colors: Page, imageFile: (String) -> java.io.File, marks: List<Pair<IntRange, Color>>, active: IntRange?, selected: IntRange?,
    onLayout: (TextLayoutResult) -> Unit, onTap: (Int) -> Unit, onLongPress: (Int) -> Unit,
) {
    val frame = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)
    when {
        block.kind == BlockKind.IMAGE -> { block.image?.let { AsyncImage(imageFile(it), null, frame.padding(vertical = 14.dp), contentScale = ContentScale.FillWidth) }; return }
        block.kind == BlockKind.SCENE_BREAK -> { Text("⁂", frame.padding(vertical = 18.dp), style = base, textAlign = TextAlign.Center); return }
    }
    val voice = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.32f)
    val chosen = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
    val text = remember(block.text, marks, active, selected, voice, chosen) {
        AnnotatedString.Builder(block.text).apply {
            fun paint(range: IntRange, color: Color) = addStyle(SpanStyle(background = color), range.first.coerceIn(0, block.text.length), (range.last + 1).coerceIn(0, block.text.length))
            marks.forEach { (range, color) -> paint(range, color.copy(alpha = 0.38f)) }
            active?.let { paint(it, voice) }
            selected?.let { paint(it, chosen) }
        }.toAnnotatedString()
    }
    val style = when (block.kind) {
        BlockKind.HEADING -> base.copy(fontSize = base.fontSize * 1.35f, lineHeight = 1.3.em, fontWeight = FontWeight.SemiBold)
        BlockKind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
        else -> base
    }.let { if (block.isSpoken) it else it.copy(color = colors.ink.copy(alpha = 0.55f), fontSize = base.fontSize * 0.86f) }
    val space = when (block.kind) {
        BlockKind.HEADING -> Modifier.padding(top = 26.dp, bottom = 14.dp)
        BlockKind.QUOTE, BlockKind.LIST_ITEM -> Modifier.padding(start = 18.dp, top = 5.dp, bottom = 5.dp)
        else -> Modifier.padding(vertical = 6.dp)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onLongPress)
    Text(
        text, frame.then(space).pointerInput(Unit) {
            detectTapGestures(onLongPress = { p -> layout?.let { hold(it.getOffsetForPosition(p)) } }) { p -> layout?.let { tap(it.getOffsetForPosition(p)) } }
        },
        style = style, onTextLayout = { layout = it; onLayout(it) },
    )
}

@Composable
private fun SelectionBar(onClose: () -> Unit, onColor: (Int) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onListen: (() -> Unit)?, onSilence: () -> Unit, silenced: Boolean) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp), bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp))) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("galben", "verde", "roșu").forEachIndexed { i, name ->
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Subliniază cu $name") { onColor(i) }, contentAlignment = Alignment.Center) { Box(Modifier.size(30.dp).clip(CircleShape).background(highlightColors[i])) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onNote) { Icon(Icons.Rounded.EditNote, "Scrie o notiță") }
                IconButton(onCopy) { Icon(Icons.Rounded.ContentCopy, "Copiază") }
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Închide selecția") }
            }
            Text("Atinge altă frază ca să extinzi selecția.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onListen?.let { OutlinedButton(it) { Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp)); Text("Ascultă de aici", Modifier.padding(start = 6.dp)) } }
                OutlinedButton(onSilence) { Icon(Icons.Rounded.VoiceOverOff, null, Modifier.size(18.dp)); Text(if (silenced) "Citește cu voce" else "Sari la ascultare", Modifier.padding(start = 6.dp)) }
            }
        }
    }

@Composable
fun ChapterSheet(open: OpenBook, current: Int, onClose: () -> Unit, onPick: (Int) -> Unit) = ModalBottomSheet(onClose) {
    LazyColumn(state = rememberLazyListState((current - 2).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(open.content.chapters) { i, c ->
            Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                Text(c.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (i == current) FontWeight.Bold else null, color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(open.index.chapterLength(i).let { if (it == 0L) "sărit" else duration(minutesOf(it)) }, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TextSheet(settings: Settings, onClose: () -> Unit) {
    val app = LocalContext.current.app
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    ModalBottomSheet(onClose) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mărimea textului", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A", fontSize = 14.sp); Slider(settings.textSize.toFloat(), { v -> set { it.copy(textSize = v.toInt()) } }, Modifier.weight(1f).padding(horizontal = 12.dp), valueRange = 14f..34f, steps = 19); Text("A", fontSize = 26.sp)
            }
            Text("Spațiul dintre rânduri", style = MaterialTheme.typography.titleSmall)
            Slider(settings.lineSpacing, { v -> set { it.copy(lineSpacing = v) } }, valueRange = 1.25f..2.05f, steps = 7)
            Text("Font", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ReaderFont.LITERATA to "Literata", ReaderFont.ATKINSON to "Atkinson", ReaderFont.SYSTEM to "Sistem").forEach { (f, label) -> FilterChip(settings.font == f, { set { it.copy(font = f) } }, { Text(label, fontFamily = f.family()) }) }
            }
            Text("Hârtie", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Paper.AUTO to "Automat", Paper.WHITE to "Albă", Paper.SEPIA to "Sepia", Paper.NIGHT to "Noapte").forEach { (p, label) -> FilterChip(settings.paper == p, { set { it.copy(paper = p) } }, { Text(label) }) }
            }
        }
    }
}
