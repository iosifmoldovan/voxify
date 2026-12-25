@file:OptIn(FlowPreview::class)

package ro.voxify.app.ui

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PictureAsPdf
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.BookFormat
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.player.NowPlaying
import ro.voxify.core.Block
import ro.voxify.core.Position
import ro.voxify.core.Relocation
import ro.voxify.core.Sentences

@Composable
fun ReaderScreen(id: String, at: Position?, nav: NavHostController, settings: Settings) {
    val books = LocalContext.current.app.library.books.collectAsStateWithLifecycle(null).value
    val book = books?.firstOrNull { it.id == id }
    val app = LocalContext.current.app
    if (book?.isAudio == true) {
        // There is nothing to read in a recording, so a note or a chapter leads to its sound.
        LaunchedEffect(Unit) {
            if (at != null || !app.player.isLoaded(id)) app.player.play(book, at ?: book.position)
            nav.popBackStack()
            nav.navigate("player") { launchSingleTop = true }
        }
        return
    }
    val opened = openedBook(id)
    val open = opened?.getOrNull()
    if (book == null || open == null) {
        ReaderWait(nav, if (books != null && book == null) "Cartea nu mai este în bibliotecă." else if (opened != null) "Cartea nu poate fi deschisă. Șterge-o și adaug-o din nou." else null)
        return
    }
    var asPages by rememberSaveable { mutableStateOf(!book.hasText) }
    // Once the text of a scan is recognised, a place means a paragraph and no longer a page.
    key(book.hasText) {
        val place = rememberPlace(book, at)
        val shown = remember { arrayOf(open) }
        if (shown[0] !== open) {
            place.relocate(remember(open) { Relocation(shown[0].content, open.content) })
            shown[0] = open
        }
        if (asPages) PagesReader(book, open, place, nav, settings, onText = { asPages = false }.takeIf { book.hasText })
        else TextReader(book, open, place, followed = at == null, nav, settings) { asPages = true }
    }
}

/** The voice on this book, without the clock, so that the text is not drawn again several times a second. */
@Composable
fun voiceOn(bookId: String): NowPlaying? {
    val now = LocalContext.current.app.player.now
    fun still(n: NowPlaying?) = n?.takeIf { it.bookId == bookId }?.copy(elapsedMs = 0, chapterMs = 0)
    return remember(bookId) { now.map(::still).distinctUntilChanged() }.collectAsStateWithLifecycle(still(now.value)).value
}

/** Where a highlight or a note sits in one paragraph. */
private fun Note.rangeIn(block: Block, index: Int) = Selection(position, Position(chapter, endBlock, end)).rangeIn(index, block.text.length)

@Composable
private fun TextReader(book: Book, open: OpenBook, place: Place, followed: Boolean, nav: NavHostController, settings: Settings, onPages: () -> Unit) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val lightApp = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val colors = remember(settings.paper, lightApp) { page(settings.paper, !lightApp) }
    val chapters = open.content.chapters
    val chapter by remember(place, chapters) { derivedStateOf { place.position.chapter.coerceIn(chapters.indices) } }
    val list = rememberLazyListState()
    val readingLine = with(LocalDensity.current) { 24.dp.roundToPx() }
    val pane = remember(open, chapter, settings.textSize, settings.lineSpacing, settings.font) { ChapterPane(chapter, chapters[chapter].blocks, list, readingLine) }
    val voice = voiceOn(book.id)
    val voiceActive by rememberUpdatedState(voice?.isActive == true)
    val notes by remember(book.id) { app.db.notes().of(book.id) }.collectAsStateWithLifecycle(emptyList())
    val here = remember(notes, chapter) { notes.filter { it.chapter == chapter } }
    var jumps by remember { mutableIntStateOf(0) }
    var follow by rememberSaveable { mutableStateOf(followed) }
    var selection by remember(chapter) { mutableStateOf<Selection?>(null) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var noting by rememberSaveable(stateSaver = NoteSaver) { mutableStateOf<Note?>(null) }
    var correcting by rememberSaveable { mutableStateOf<Int?>(null) }
    var found by remember { mutableStateOf<Selection?>(null) }

    fun save() = app.keep(book, place, endOf(open.content, true).takeIf { pane.chapter == chapters.lastIndex && pane.atEnd })
    fun jump(to: Position) {
        if (voiceActive) follow = false
        place.jump(to, remember = !voiceActive)
        chrome = true
        jumps++
    }
    fun turn(to: Position) {
        if (voiceActive) follow = false
        place.turn(to, kept = !voiceActive)
        jumps++
    }

    LaunchedEffect(pane, jumps) {
        pane.show(place.position, animate = false)
        if (pane.isPastEnd(place.position)) pane.reading()?.let { place.put(it, place.kept) }
    }
    LaunchedEffect(pane) {
        launch { snapshotFlow { list.isScrollInProgress && !pane.isMoving }.filter { it }.collect { pane.byHand = true; if (voiceActive) follow = false } }
        launch { snapshotFlow { if (pane.byHand && !pane.isMoving) pane.reading() else null }.filterNotNull().collect { place.put(it, kept = !voiceActive) } }
        snapshotFlow { Triple(place.position, place.kept, pane.atEnd) }.debounce(600).collect { save() }
    }
    FollowVoice(voice, place, pane, follow && selection == null)
    var wasActive by rememberSaveable { mutableStateOf(voiceActive) }
    LaunchedEffect(voiceActive) {
        if (voiceActive) { place.handToVoice(); if (!wasActive) follow = true }
        wasActive = voiceActive
    }
    KeepScreenOn(list.firstVisibleItemIndex to chapter)
    val saveNow by rememberUpdatedState(::save)
    DisposableEffect(Unit) { onDispose { saveNow() } }
    BackHandler(selection != null) { selection = null }

    fun sentenceAt(block: Int, offset: Int): Selection? {
        val all = Sentences.split(chapters[chapter].blocks[block].text)
        return (all.lastOrNull { it.first <= offset } ?: all.firstOrNull())?.let { Selection(Position(chapter, block, it.first), Position(chapter, block, it.last + 1)) }
    }
    fun touch(part: Selection?) { if (part != null) selection = selection?.touched(part.from, part.to) }
    fun actionsOf(index: Int, block: Block): BlockActions {
        val whole = Selection(Position(chapter, index), Position(chapter, index, block.text.length))
        fun open(note: Note?) { if (note != null) noting = note else chrome = !chrome }
        return BlockActions(
            onLayout = { pane.layouts[index] = it },
            onTap = { offset -> found = null; if (selection != null) touch(sentenceAt(index, offset)) else open(here.firstOrNull { it.rangeIn(block, index)?.contains(offset) == true }) },
            onHold = { offset -> sentenceAt(index, offset)?.let { selection = it } },
            onOpen = { if (selection != null) touch(whole) else open(here.firstOrNull { it.rangeIn(block, index) != null }) },
            onSelect = { selection = whole },
        )
    }

    val style = remember(settings, colors) { TextStyle(fontFamily = settings.font.family(), fontSize = settings.textSize.sp, lineHeight = settings.lineSpacing.em, color = colors.ink) }
    val barShown = chrome || selection != null
    SystemBars(lightTop = if (barShown) lightApp else colors.isLight, lightBottom = if (voice != null || selection != null) lightApp else colors.isLight)

    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(Modifier.navigationBarsPadding().fillMaxSize().windowInsetsPadding(safe(WindowInsetsSides.Horizontal)), list, contentPadding = PaddingValues(top = 84.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                if (chapter > 0) TextButton({ jump(Position(chapter - 1)) }) { Text("Capitolul anterior", color = colors.faint) }
            }
            itemsIndexed(pane.blocks, key = { _, b -> pane.key(b.index) }) { _, (index, block) ->
                BlockView(
                    block, style, colors, image = { app.library.image(book.id, it) },
                    marks = here.mapNotNull { n -> n.rangeIn(block, index)?.let { it to highlightColors[n.color.coerceIn(highlightColors.indices)] } },
                    active = voice?.takeIf { it.isActive && it.chapter == chapter && it.segment.block == index }?.let { it.segment.start until it.segment.end },
                    selected = (selection ?: found?.takeIf { it.from.chapter == chapter })?.rangeIn(index, block.text.length),
                    actions = actionsOf(index, block),
                )
            }
            item { ChapterEnd(chapters.getOrNull(chapter + 1)?.title, colors) { turn(Position(chapter + 1)) } }
        }

        AnimatedVisibility(barShown, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
            ReaderBar(nav) {
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Alege capitolul") { sheet = "chapters" }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                    Text(chapters[chapter].title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${percent(book.progress)} · Capitole", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (book.format == BookFormat.PDF) IconButton(onPages) { Icon(Icons.Rounded.PictureAsPdf, "Pagina originală") }
                IconButton({ sheet = "search" }) { Icon(Icons.Rounded.Search, "Caută în carte") }
                IconButton({ sheet = "text" }) { Icon(Icons.Rounded.FormatSize, "Aspectul textului") }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            val chosen = selection
            val back = place.back
            if (chosen == null && voice?.isActive == true && !follow) Button(
                { follow = true }, Modifier.padding(bottom = 10.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary),
            ) { Text("Revino la voce") }
            else if (chosen == null && back != null && chrome) Button({ turn(back) }, Modifier.padding(bottom = 10.dp)) { Text("Revino unde ai rămas (${percent(open.index.progress(back))})") }
            when {
                chosen != null -> {
                    val blocks = chapters[chapter].blocks
                    val indexes = (chosen.from.block..chosen.to.block).filter { blocks[it].isVisible }
                    val quote = indexes.mapNotNull { b -> chosen.rangeIn(b, blocks[b].text.length)?.let { blocks[b].text.substring(it) } }.joinToString("\n")
                    val spoken = blocks[chosen.from.block].isSpoken
                    fun note(kind: NoteKind, color: Int) = Note(
                        bookId = book.id, kind = kind, chapter = chapter, block = chosen.from.block, start = chosen.from.offset, endBlock = chosen.to.block, end = chosen.to.offset,
                        quote = quote, color = color, createdAt = System.currentTimeMillis(),
                    )
                    fun done(action: () -> Unit) = { action(); selection = null }
                    SelectionBar(
                        silenced = !spoken,
                        SelectionActions(
                            onClose = done {},
                            onColor = { c -> app.scope.launch { app.library.addNote(note(NoteKind.HIGHLIGHT, c)) }; selection = null },
                            onNote = done { noting = note(NoteKind.NOTE, 0) },
                            onCorrect = done { correcting = chosen.from.block }.takeIf { chosen.from.block == chosen.to.block },
                            onCopy = done { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Citat", quote))) } },
                            onListen = done { app.player.play(book, chosen.from) },
                            onSilence = done {
                                // Text that is spoken by default goes back to the default; text that is skipped needs a clear yes.
                                val changes = indexes.groupBy { if (spoken) false else if (blocks[it].skip == null) null else true }
                                app.scope.launch { changes.forEach { (read, some) -> app.library.setReadAloud(book.id, mapOf(chapter to some.toSet()), read) } }
                                message(silenceText(indexes.size, spoken))
                            },
                        ),
                    )
                }
                voice != null -> ReaderPlayer(book.id, settings.skipSeconds, { nav.navigate("player") { launchSingleTop = true } }) { save(); app.player.toggle() }
                else -> AnimatedVisibility(chrome, enter = slideInVertically { it }, exit = slideOutVertically { it }) { ListenButton { app.player.play(book, place.position) } }
            }
        }
    }

    when (sheet) {
        "text" -> TextSheet(settings) { sheet = null }
        "chapters" -> ChapterSheet(open, chapter, { sheet = null }) { sheet = null; jump(Position(it)) }
        "search" -> SearchSheet(open, { sheet = null }) { hit -> sheet = null; found = Selection(hit.at, hit.at.copy(offset = hit.end)); jump(hit.at) }
    }
    correcting?.let { index ->
        val block = chapters[chapter].blocks.getOrNull(index)
        if (block == null) correcting = null
        else CorrectionDialog(block.text, { correcting = null }) { text -> correcting = null; app.scope.launch { app.library.correct(book.id, chapter, index, text) }; message("Am corectat textul. Vocea îl citește de acum așa.") }
    }
    noting?.let { note -> NoteDialog(note) { noting = null } }
}

/** Keeps the sentence being spoken a third of the way down the screen. */
@Composable
private fun FollowVoice(voice: NowPlaying?, place: Place, pane: ChapterPane, follow: Boolean) =
    LaunchedEffect(voice?.position, voice?.playing, follow, pane) {
        if (voice == null || !voice.playing || !follow) return@LaunchedEffect
        // Another chapter needs another pane, which then shows the place by itself.
        place.put(voice.position, kept = false)
        if (voice.chapter == pane.chapter) pane.show(voice.position, animate = true)
    }

@Composable
private fun ChapterEnd(next: String?, colors: Page, onNext: () -> Unit) = Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    if (next != null) Button(onNext) { Text(next, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    else Text("Ai ajuns la final.", color = colors.ink, fontFamily = Literata, fontSize = 20.sp)
}

@Composable
fun ReaderPlayer(bookId: String, skipSeconds: Int, onOpen: () -> Unit, onToggle: () -> Unit) {
    val now by LocalContext.current.app.player.now.collectAsStateWithLifecycle()
    now?.takeIf { it.bookId == bookId }?.let { MiniPlayer(it, skipSeconds, onOpen, onToggle, bottomInset = true) }
}

@Composable
fun ListenButton(onClick: () -> Unit) = Button(
    onClick, Modifier.navigationBarsPadding().padding(bottom = 14.dp),
    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
) { Icon(Icons.Rounded.Headphones, null, Modifier.size(20.dp)); Text("Ascultă de aici", Modifier.padding(start = 8.dp)) }
