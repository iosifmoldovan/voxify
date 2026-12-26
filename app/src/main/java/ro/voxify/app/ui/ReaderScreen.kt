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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.produceState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.roundToInt
import ro.voxify.app.VoxifyApp
import ro.voxify.app.data.MarkStyle
import ro.voxify.app.data.PageTurn
import ro.voxify.core.BookLink
import ro.voxify.core.ReadingPlan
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
import ro.voxify.app.tr
import ro.voxify.core.Block
import ro.voxify.core.Passage
import ro.voxify.core.Citation
import ro.voxify.core.Position
import ro.voxify.core.Relocation

@Composable
fun ReaderScreen(id: String, at: Position?, nav: NavHostController, settings: Settings, page: Int? = null) {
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
        ReaderWait(nav, if (books != null && book == null) tr("Cartea nu mai este în bibliotecă.", "This book is no longer in your library.") else if (opened != null) tr("Cartea nu poate fi deschisă. Șterge-o și adaug-o din nou.", "This book can't be opened. Delete it and add it again.") else null)
        return
    }
    var asPages by rememberSaveable { mutableStateOf(!book.hasText || page != null || (book.format == BookFormat.PDF && open.content.bible == null && settings.pdfAsPages)) }
    // A PDF opens the way the last one was left.
    fun show(pages: Boolean) { asPages = pages; if (open.content.bible == null) app.scope.launch { app.settings.update { it.copy(pdfAsPages = pages) } } }
    var goTo by remember { mutableStateOf<Visit?>(null) }
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    /** The notebook open beside the book, on screens with room for both. */
    var beside by rememberSaveable { mutableStateOf<Long?>(null) }
    fun notebook() { app.scope.launch { val id = app.notebooks.of(book); if (!wide) nav.notebook(id) else beside = if (beside == null) id else null } }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            // Once the text of a scan is recognised, a place means a paragraph and no longer a page.
            key(book.hasText) {
                val place = rememberPlace(book, at ?: page?.let { positionOf(open.content, book.hasText, it) })
                val shown = remember { arrayOf(open) }
                if (shown[0] !== open) {
                    place.relocate(remember(open) { Relocation(shown[0].content, open.content) })
                    shown[0] = open
                }
                if (asPages) PagesReader(book, open, place, nav, settings, goTo, ::notebook, onText = { show(false) }.takeIf { book.hasText })
                else TextReader(book, open, place, followed = at == null, nav, settings, goTo, ::notebook) { show(true) }
            }
        }
        beside?.takeIf { wide }?.let { id ->
            VerticalDivider()
            NotebookPane(id, null, settings, Modifier.weight(1f).fillMaxHeight(), bar = { content ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().windowInsetsPadding(safe(WindowInsetsSides.Top + WindowInsetsSides.End)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        content()
                        IconButton({ beside = null }) { Icon(Icons.Rounded.Close, tr("Închide caietul", "Close the notebook")) }
                    }
                }
            }) { link, bookId -> if (bookId == book.id) goTo = Visit(link.position) else nav.reader(bookId, link.position) }
        }
    }
}

/** A wish to see a place. Two wishes for the same place are two visits. */
class Visit(val to: Position)

/** The voice on this book, without the clock, so that the text is not drawn again several times a second. */
@Composable
fun voiceOn(bookId: String): NowPlaying? {
    val now = LocalContext.current.app.player.now
    fun still(n: NowPlaying?) = n?.takeIf { it.bookId == bookId }?.copy(elapsedMs = 0, chapterMs = 0)
    return remember(bookId) { now.map(::still).distinctUntilChanged() }.collectAsStateWithLifecycle(still(now.value)).value
}

/** Where a highlight or a note sits in one paragraph. */
fun Note.selection() = Selection(position, Position(chapter, endBlock, end))
private fun Note.rangeIn(block: Block, index: Int) = selection().rangeIn(index, block.text.length)

@Composable
private fun TextReader(book: Book, open: OpenBook, place: Place, followed: Boolean, nav: NavHostController, settings: Settings, goTo: Visit?, onNotebook: () -> Unit, onPages: () -> Unit) {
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
    val style = remember(settings, colors) { TextStyle(fontFamily = settings.font.family(), fontSize = settings.textSize.sp, lineHeight = settings.lineSpacing.em, color = colors.ink) }
    val spots = remember(open, chapter) { Spots() }
    val voice = voiceOn(book.id)
    BoxWithConstraints {
    val paged = settings.turn == PageTurn.PAGES
    val columns = if (maxWidth >= 840.dp && maxWidth > maxHeight) 2 else 1
    val columnWidth = minOf(640.dp, maxWidth / columns - 44.dp)
    val density = LocalDensity.current
    val insets = safe(WindowInsetsSides.Vertical).asPaddingValues()
    // The bars never cover the page: above it there is room for the title, below for the button or the small player.
    val foot = if (voice != null) 92.dp else 66.dp
    val pageRoom = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding() - 58.dp - foot
    val measurer = rememberTextMeasurer(0)
    var turns by remember { mutableIntStateOf(1) }
    val pager = rememberPagerState(0) { turns }
    val scrolled = remember(open, chapter, settings.textSize, settings.lineSpacing, settings.font) { ChapterPane(chapter, chapters[chapter].blocks, list, readingLine) }
    val divided by produceState<PagedPane?>(null, paged, open, chapter, style.fontSize, style.lineHeight, style.fontFamily, columns, columnWidth, pageRoom) {
        value = null
        if (paged) value = with(density) {
            PagedPane(chapter, chapters[chapter].blocks, paginate(scrolled.blocks, measurer, style, colors, density, columnWidth.roundToPx(), pageRoom.roundToPx()) { app.library.image(book.id, it) }, columns, pager).also { turns = it.openings + 1 }
        }
    }
    val waiting = remember(open, chapter) { PagedPane(chapter, chapters[chapter].blocks, emptyList(), columns, pager) }
    val pane: Pane = if (paged) divided?.takeIf { it.chapter == chapter } ?: waiting else scrolled
    val voiceActive by rememberUpdatedState(voice?.isActive == true)
    val notes by remember(book.id) { app.db.notes().of(book.id) }.collectAsStateWithLifecycle(emptyList())
    val here = remember(notes, chapter) { notes.filter { it.chapter == chapter } }
    var jumps by remember { mutableIntStateOf(0) }
    var follow by rememberSaveable { mutableStateOf(followed) }
    var selection by remember(chapter) { mutableStateOf<Selection?>(null) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val asking = rememberAsking(book.id)
    var meaning by rememberSaveable { mutableStateOf<String?>(null) }
    var passage by remember { mutableStateOf<Passage?>(null) }
    val hasBible = app.library.bibleId.collectAsStateWithLifecycle().value != null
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
        launch { snapshotFlow { pane.isScrolling && !pane.isMoving }.filter { it }.collect { pane.byHand = true; if (voiceActive) follow = false } }
        launch { snapshotFlow { if (pane.byHand && !pane.isMoving) pane.reading() else null }.filterNotNull().collect { place.put(it, kept = !voiceActive) } }
        snapshotFlow { Triple(place.position, place.kept, pane.atEnd) }.debounce(600).collect { save() }
    }
    FollowVoice(voice, place, pane, follow && selection == null)
    var wasActive by rememberSaveable { mutableStateOf(voiceActive) }
    LaunchedEffect(voiceActive) {
        if (voiceActive) { place.handToVoice(); if (!wasActive) follow = true }
        wasActive = voiceActive
    }
    LaunchedEffect(goTo) { goTo?.let { jump(it.to) } }
    KeepScreenOn(Triple(list.firstVisibleItemIndex, pager.currentPage, chapter))
    val saveNow by rememberUpdatedState(::save)
    DisposableEffect(Unit) { onDispose { saveNow() } }
    BackHandler(selection != null) { selection = null }

    val latest by rememberUpdatedState(here)
    fun noteAt(p: Position) = latest.firstOrNull { n -> n.selection().let { p >= it.from && p < it.to } }
    fun quoteOf(chosen: Selection): String {
        val blocks = chapters[chapter].blocks
        return (chosen.from.block..chosen.to.block).filter { blocks[it].isVisible }.mapNotNull { b -> chosen.rangeIn(b, blocks[b].text.length)?.let { blocks[b].text.substring(it) } }.joinToString("\n")
    }
    fun note(chosen: Selection, kind: NoteKind, color: Int, style: MarkStyle) = Note(
        bookId = book.id, kind = kind, chapter = chapter, block = chosen.from.block, start = chosen.from.offset, endBlock = chosen.to.block, end = chosen.to.offset,
        quote = quoteOf(chosen), color = color, createdAt = System.currentTimeMillis(), style = style.ordinal,
    )
    fun turnPage(by: Int) {
        chrome = false
        val now = pane as? PagedPane ?: return
        val next = pager.currentPage + by
        when {
            next < 0 -> if (chapter > 0) turn(chapters[chapter - 1].blocks.let { Position(chapter - 1, it.lastIndex.coerceAtLeast(0), it.lastOrNull()?.text?.length ?: 0) })
            next >= now.openings -> if (chapter < chapters.lastIndex) turn(Position(chapter + 1)) else scope.launch { pager.animateScrollToPage(now.openings) }
            else -> scope.launch { pager.animateScrollToPage(next) }
        }
    }
    val lastMark by rememberUpdatedState(settings.lastColor to MarkStyle.entries.getOrElse(settings.lastMark) { MarkStyle.MARKER })
    val panes by rememberUpdatedState(pane)
    val surface = remember(spots) { arrayOf(0) }
    val host = SelectHost(
        at = { spots.at(it, chapter) }, text = { chapters[it.chapter].blocks[it.block].text },
        selection = { selection }, onSelect = { found = null; selection = it },
        ends = { spots.moves; selection?.let { s -> spots.foot(s.from.block, s.from.offset, false) to spots.foot(s.to.block, s.to.offset, true) } ?: (null to null) },
        onTap = { p ->
            found = null
            val width = surface[0]
            val at = spots.at(p, chapter)
            val note = at?.let(::noteAt)
            val reference = if (hasBible && selection == null) at?.let { passageAt(open.content, it) } else null
            when {
                selection != null -> selection = null
                note != null -> noting = note
                reference != null -> passage = reference
                panes is PagedPane && width > 0 && p.x < width * 0.24f -> turnPage(-1)
                panes is PagedPane && width > 0 && p.x > width * 0.76f -> turnPage(1)
                else -> chrome = !chrome
            }
        },
        scrollBy = { panes.scrollBy(it) },
        onPen = { chosen -> lastMark.let { (color, style) -> app.scope.launch { app.library.addNote(note(chosen, NoteKind.HIGHLIGHT, color, style)) } } },
        onPenErase = { p -> noteAt(p)?.takeIf { it.text.isBlank() && it.audio.isEmpty() }?.let { n -> app.scope.launch { app.library.deleteNote(n) } } },
    )
    val hostNow by rememberUpdatedState(host)
    fun actionsOf(index: Int, block: Block): BlockActions = BlockActions(
        onLayout = { scrolled.layouts[index] = it },
        onOpen = { val n = here.firstOrNull { it.rangeIn(block, index) != null }; if (selection != null) selection = null else if (n != null) noting = n else chrome = !chrome },
        onSelect = { selection = Selection(Position(chapter, index), Position(chapter, index, block.text.length)) },
        onPlaced = { spots.put(index, it) },
    )
    // The small references under the verses of a Bible are easy to tell as they are; in other books they are underlined.
    val referred = remember(open, chapter, hasBible) { HashMap<Int, List<Mark>>() }
    fun referencesIn(index: Int, block: Block) = if (!hasBible || (open.content.bible != null && block.skip != null)) emptyList() else referred.getOrPut(index) { references(open.content, chapter, index).map { Mark(it.range, colors.faint.copy(alpha = 0.6f), MarkStyle.UNDERLINE) } }
    fun marksIn(index: Int, block: Block) = referencesIn(index, block) + here.mapNotNull { n -> n.rangeIn(block, index)?.let { Mark(it, highlightColors[n.color.coerceIn(highlightColors.indices)], n.mark) } }
    fun activeIn(index: Int) = voice?.takeIf { it.isActive && it.chapter == chapter && it.segment.block == index }?.let { it.segment.start until it.segment.end }
    fun chosenIn(index: Int, block: Block) = (selection ?: found?.takeIf { it.from.chapter == chapter })?.rangeIn(index, block.text.length)

    val barShown = chrome || selection != null
    SystemBars(lightTop = if (barShown) lightApp else colors.isLight, lightBottom = if (voice != null || selection != null) lightApp else colors.isLight)

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { spots.root = it; surface[0] = it.size.width }.selectText(spots) { hostNow }) {
            if (pane is PagedPane) PagedText(
                pane, spots, style, colors, ::marksIn, ::activeIn, ::chosenIn, ::actionsOf, { app.library.image(book.id, it) }, columnWidth,
                Modifier.fillMaxSize().padding(insets).padding(top = 58.dp, bottom = foot),
            ) { ChapterEnd(chapters.getOrNull(chapter + 1)?.title, colors) { turn(Position(chapter + 1)) } }
            else LazyColumn(Modifier.navigationBarsPadding().fillMaxSize().windowInsetsPadding(safe(WindowInsetsSides.Horizontal)), list, contentPadding = PaddingValues(top = 84.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                item {
                    if (chapter > 0) TextButton({ jump(Position(chapter - 1)) }) { Text(tr("Capitolul anterior", "Previous chapter"), color = colors.faint) }
                }
                itemsIndexed(pane.blocks, key = { _, b -> scrolled.key(b.index) }) { _, (index, block) ->
                    DisposableEffect(index) { onDispose { spots.forget(index) } }
                    BlockView(block, index, style, colors, { app.library.image(book.id, it) }, marksIn(index, block), activeIn(index), chosenIn(index, block), actionsOf(index, block))
                }
                item { ChapterEnd(chapters.getOrNull(chapter + 1)?.title, colors) { turn(Position(chapter + 1)) } }
            }
            if (pane is PagedPane && !barShown) Text(chapters[chapter].title, Modifier.align(Alignment.TopCenter).padding(insets).padding(top = 20.dp, start = 40.dp, end = 40.dp), color = colors.faint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (pane is PagedPane && !chrome && selection == null && voice == null && pager.currentPage < pane.openings) Text(tr("${pager.currentPage + 1} din ${pane.openings}", "${pager.currentPage + 1} of ${pane.openings}"), Modifier.align(Alignment.BottomCenter).padding(insets).padding(bottom = 22.dp), color = colors.faint, style = MaterialTheme.typography.bodySmall)
            if (selection != null) SelectionKnobs(MaterialTheme.colorScheme.primary) { hostNow.ends() }
        }

        AnimatedVisibility(barShown, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
            ReaderBar(nav) {
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = tr("Alege capitolul", "Choose a chapter")) { sheet = "chapters" }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                    Text(chapters[chapter].title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(left(open, place.position, percent(book.progress)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val tight = settings.hasAi && book.format == BookFormat.PDF && LocalConfiguration.current.screenWidthDp < 600
                if (book.format == BookFormat.PDF && !tight) IconButton(onPages) { Icon(Icons.Rounded.PictureAsPdf, tr("Pagina originală", "Original page")) }
                IconButton(onNotebook) { Icon(Icons.Rounded.Draw, tr("Caietul cărții", "The book's notebook")) }
                if (settings.hasAi) IconButton({ sheet = "ask" }) { Icon(Icons.Rounded.AutoAwesome, tr("Întreabă despre carte", "Ask about the book")) }
                IconButton({ sheet = "search" }) { Icon(Icons.Rounded.Search, tr("Caută în carte", "Search in the book")) }
                if (tight) MoreMenu(tr("Pagina originală", "Original page") to onPages, tr("Aspectul textului", "Text appearance") to { sheet = "text" })
                else IconButton({ sheet = "text" }) { Icon(Icons.Rounded.FormatSize, tr("Aspectul textului", "Text appearance")) }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            val chosen = selection
            val back = place.back
            if (chosen == null && voice?.isActive == true && !follow) Button(
                { follow = true }, Modifier.padding(bottom = 10.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary),
            ) { Text(tr("Revino la voce", "Back to the voice")) }
            else if (chosen == null && back != null && chrome) Button({ turn(back) }, Modifier.padding(bottom = 10.dp)) { Text(tr("Revino unde ai rămas (${percent(open.index.progress(back))})", "Back to where you were (${percent(open.index.progress(back))})")) }
            when {
                chosen != null -> {
                    val blocks = chapters[chapter].blocks
                    val indexes = (chosen.from.block..chosen.to.block).filter { blocks[it].isVisible }
                    val quote = quoteOf(chosen)
                    val spoken = blocks[chosen.from.block].isSpoken
                    fun done(action: () -> Unit) = { action(); selection = null }
                    SelectionBar(
                        settings, silenced = !spoken,
                        SelectionActions(
                            onClose = done {},
                            onColor = { c, style -> app.scope.launch { app.library.addNote(note(chosen, NoteKind.HIGHLIGHT, c, style)) }; selection = null },
                            onNote = done { noting = note(chosen, NoteKind.NOTE, settings.lastColor, MarkStyle.MARKER) },
                            onClip = done { app.clip(book, quote, chosen.from) { message(tr("Pus în caietul cărții.", "Added to the book's notebook.")) } },
                            onCorrect = done { correcting = chosen.from.block }.takeIf { chosen.from.block == chosen.to.block },
                            onCopy = done { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(tr("Citat", "Quote"), Citation.of(open.content, quote, chosen.from, chosen.to)))) } },
                            onListen = done { app.player.play(book, chosen.from) },
                            onMeaning = { meaning = quote; selection = null },
                            onExplain = done { asking.explain(open, chosen, settings); sheet = "ask" }.takeIf { settings.hasAi },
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
        "ask" -> AskSheet(asking, book, open, place.position, settings, { sheet = null }) { sheet = null; jump(it) }
        "text" -> TextSheet(settings, pages = false) { sheet = null }
        "chapters" -> ChapterSheet(open, chapter, { sheet = null }) { sheet = null; jump(it) }
        "search" -> SearchSheet(open, { sheet = null }) { hit -> sheet = null; found = Selection(hit.at, hit.at.copy(offset = hit.end)); jump(hit.at) }
    }
    correcting?.let { index ->
        val block = chapters[chapter].blocks.getOrNull(index)
        if (block == null) correcting = null
        else CorrectionDialog(block.text, { correcting = null }) { text -> correcting = null; app.scope.launch { app.library.correct(book.id, chapter, index, text) }; message(tr("Am corectat textul. Vocea îl citește de acum așa.", "The text is corrected. The voice reads it this way from now on.")) }
    }
    passage?.let { PassageSheet(it, book, nav, { passage = null }, if (open.content.bible != null) ::jump else null) }
    meaning?.let { WordSheet(it, book.lang) { meaning = null } }
    noting?.let { note -> NoteDialog(note, settings) { noting = null } }
    }
}

/** How far the book is, and how long the chapter still takes. */
private fun left(open: OpenBook, at: Position, done: String): String {
    val end = open.index.chapterStarts[at.chapter] + open.index.chapterLength(at.chapter)
    val minutes = ((end - open.index.charsBefore(at)).toFloat() / ReadingPlan.CHARS_PER_MINUTE).roundToInt()
    return "$done · " + if (minutes < 1) tr("Capitole", "Chapters") else tr("încă $minutes min în capitol", "$minutes min left in chapter")
}

/** Long texts cut at the ends of lines or sentences, so that each piece fits on a sheet. */
internal fun pieces(text: String, most: Int = 1100): List<String> = buildList {
    var rest = text.trim()
    while (rest.length > most) {
        val cut = listOf("\n", ". ", " ").map { rest.lastIndexOf(it, most) }.firstOrNull { it > most / 2 } ?: (most - 1)
        add(rest.take(cut + 1).trim())
        rest = rest.drop(cut + 1).trim()
    }
    add(rest)
}

/** Puts words from a book into its notebook, with the way back to them. */
fun VoxifyApp.clip(book: Book, quote: String, from: Position, into: Book = book, done: () -> Unit) = scope.launch {
    val notebook = notebooks.of(into)
    for (part in pieces(quote)) {
        val box = InkPainter.box(0f, 0f, 880f, part, 0xFF1B2520.toInt(), 30f, quote = true, link = BookLink(book.fingerprint, from, book.title))
        notebooks.clip(notebook, box.h) { x, y -> box.copy(x = x, y = y) }
    }
    done()
}

/** Keeps the sentence being spoken a third of the way down the screen. */
@Composable
private fun FollowVoice(voice: NowPlaying?, place: Place, pane: Pane, follow: Boolean) =
    LaunchedEffect(voice?.position, voice?.playing, follow, pane) {
        if (voice == null || !voice.playing || !follow) return@LaunchedEffect
        // Another chapter needs another pane, which then shows the place by itself.
        place.put(voice.position, kept = false)
        if (voice.chapter == pane.chapter) pane.show(voice.position, animate = true)
    }

@Composable
private fun ChapterEnd(next: String?, colors: Page, onNext: () -> Unit) = Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    if (next != null) Button(onNext) { Text(next, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    else Text(tr("Ai ajuns la final.", "You've reached the end."), color = colors.ink, fontFamily = Literata, fontSize = 20.sp)
}

@Composable
fun ReaderPlayer(bookId: String, skipSeconds: Int, onOpen: () -> Unit, onToggle: () -> Unit) {
    val now by LocalContext.current.app.player.now.collectAsStateWithLifecycle()
    now?.takeIf { it.bookId == bookId }?.let { MiniPlayer(it, skipSeconds, onOpen, onToggle, bottomInset = true) }
}

@Composable
fun ListenButton(modifier: Modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp), onClick: () -> Unit) = Button(
    onClick, modifier,
    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
) { Icon(Icons.Rounded.Headphones, null, Modifier.size(20.dp)); Text(tr("Ascultă de aici", "Listen from here"), Modifier.padding(start = 8.dp)) }
