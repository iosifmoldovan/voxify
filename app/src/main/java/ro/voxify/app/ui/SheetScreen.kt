@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.VoxifyApp
import ro.voxify.app.data.Export
import ro.voxify.app.data.Notebook
import ro.voxify.app.data.Notebooks
import ro.voxify.app.data.Settings
import ro.voxify.app.data.Sheet
import ro.voxify.app.tr
import ro.voxify.core.BookLink
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkPicture
import ro.voxify.core.InkText

/** Writes a page down after every change, one after another, even when the screen is already closed. */
class InkSaver(scope: CoroutineScope, private val write: suspend (List<InkItem>) -> Unit) {
    private val waiting = Channel<List<InkItem>>(Channel.CONFLATED)
    init { scope.launch { for (items in waiting) write(items) } }
    fun save(items: List<InkItem>) { waiting.trySend(items) }
    fun close() { waiting.close() }
}

/** What the voice is saying right now, to be kept with what is written meanwhile. */
fun VoxifyApp.heardNow(): BookLink? {
    val now = player.now.value?.takeIf { it.playing } ?: return null
    return fingerprints[now.bookId]?.let { BookLink(it, now.position, now.title) }
}

@Composable
fun SheetScreen(notebookId: Long, sheetId: Long?, nav: NavHostController, settings: Settings) {
    SystemBars(MaterialTheme.colorScheme.background.luminance() > 0.5f)
    NotebookPane(notebookId, sheetId, settings, Modifier.fillMaxSize(), bar = { content -> ReaderBar(nav, content) }) { link, bookId -> nav.reader(bookId, link.position) }
}

/** A notebook, one sheet at a time. Fills the screen, or half of it beside a book. */
@Composable
fun NotebookPane(notebookId: Long, firstSheet: Long?, settings: Settings, modifier: Modifier, bar: @Composable (@Composable RowScope.() -> Unit) -> Unit, onOpen: (BookLink, String) -> Unit) {
    val app = LocalContext.current.app
    val notebook by remember(notebookId) { app.db.ink().notebooks() }.collectAsStateWithLifecycle(null)
    val here = notebook?.firstOrNull { it.id == notebookId }
    val sheets = remember(notebookId) { app.notebooks.sheets }.collectAsStateWithLifecycle(null).value?.filter { it.notebookId == notebookId }
    var current by rememberSaveable(notebookId, firstSheet) { mutableStateOf(firstSheet) }
    val at = sheets?.indexOfFirst { it.id == current }?.takeIf { it >= 0 } ?: sheets?.lastIndex ?: -1
    val id = sheets?.getOrNull(at)?.id
    val tools = rememberInkTools(settings)
    var options by rememberSaveable { mutableStateOf(false) }

    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
        bar {
            Text(here?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ current = sheets!![at - 1].id }, enabled = at > 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, tr("Foaia dinainte", "Previous sheet")) }
            Text("${at + 1}/${sheets?.size ?: 0}", style = MaterialTheme.typography.bodyMedium)
            IconButton({ current = sheets!![at + 1].id }, enabled = sheets != null && at < sheets.lastIndex) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, tr("Foaia următoare", "Next sheet")) }
            IconButton({ app.scope.launch { val sheet = id?.let { app.db.ink().sheet(it) }; current = app.notebooks.addSheet(notebookId, sheet, sheet?.paper ?: 0) } }) { Icon(Icons.Rounded.NoteAdd, tr("Foaie nouă", "New sheet")) }
            IconButton({ options = true }) { Icon(Icons.Rounded.Description, tr("Foaia și trimiterea", "Sheet and sharing")) }
        }
        // A sheet that changed underneath, for example from another device, is opened anew.
        if (id != null) key(id) { SheetBody(id, notebookId, tools, onOpen) }
    }
    if (options && here != null && id != null) SheetOptions(here, id, sheets.size, { options = false }) { current = sheets.getOrNull(if (at > 0) at - 1 else 1)?.id }
}

@Composable
private fun SheetBody(id: Long, notebookId: Long, tools: InkTools, onOpen: (BookLink, String) -> Unit) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val stored by remember { app.db.ink().watch(id) }.collectAsStateWithLifecycle(null)
    val sheet = stored ?: return
    val saver = remember { InkSaver(app.scope) { app.notebooks.writeSheet(id, it) } }
    DisposableEffect(saver) { onDispose { saver.close() } }
    // Known by the ink that was last written from here; anything else came from outside.
    val mine = remember { arrayOf(sheet.ink) }
    var version by remember { mutableStateOf(0) }
    LaunchedEffect(sheet.ink) { if (sheet.ink != mine[0]) { mine[0] = sheet.ink; version++ } }
    val start = remember(version) { Ink.decode(sheet.ink) }
    if (start == null) { Text(tr("Foaia aceasta nu poate fi citită.", "This sheet can't be read."), Modifier.padding(24.dp)); return }
    val board = remember(version) { InkBoard(start) { b -> mine[0] = Ink.encode(b.items); saver.save(b.items) } }
    val painter = app.painter
    val height = Notebooks.SHEET_HEIGHT
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var left by rememberSaveable { mutableFloatStateOf(0f) }
    var top by rememberSaveable { mutableFloatStateOf(0f) }
    var editing by remember { mutableStateOf<TextEditing?>(null) }
    var tapped by remember { mutableStateOf<InkItem?>(null) }
    val read = rememberInkReader()
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) app.scope.launch {
            val (name, shape) = app.notebooks.importPicture(uri) ?: run { message(tr("Poza nu a putut fi deschisă.", "The picture couldn't be opened.")); return@launch }
            val w = minOf(600f, 900f / shape)
            val item = InkPicture(x = 200f, y = 200f, w = w, h = w * shape, file = name)
            board.add(item); tools.tool = Tool.LASSO; board.chosen = setOf(item.id)
        }
    }
    fun open(link: BookLink, listen: Boolean) = app.scope.launch {
        val book = app.db.books().byFingerprint(link.book)
        if (book == null) message(tr("„${link.title}” nu este pe acest dispozitiv.", "“${link.title}” is not on this device."))
        else if (listen) app.player.play(book, link.position)
        else onOpen(link, book.id)
    }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Color(0xFF3A413D))) {
        val wide = maxWidth > 700.dp
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        // Upright phones fill the width; on a low, wide screen the sheet may be larger than the window.
        val fit = minOf(w, h * 1.25f) / Ink.PAGE
        val scale = fit * zoom
        fun x() = if (Ink.PAGE * scale <= w) (w - Ink.PAGE * scale) / 2 else left.coerceIn(w - Ink.PAGE * scale, 0f)
        fun y() = if (height * scale <= h) (h - height * scale) / 2 else top.coerceIn(h - height * scale - 260f, 0f)
        val sx by rememberUpdatedState(::x); val sy by rememberUpdatedState(::y); val sc by rememberUpdatedState(scale); val base by rememberUpdatedState(fit)
        val host = remember(board) {
            InkHost(
                tools, board, unit = { sc }, toPage = { Offset((it.x - sx()) / sc, (it.y - sy()) / sc) }, link = { app.heardNow() },
                onPan = { centre, pan, by ->
                    val next = (zoom * by).coerceIn(0.6f, 6f)
                    val factor = next / zoom
                    val px = sx(); val py = sy()
                    left = centre.x + pan.x - (centre.x - px) * factor
                    top = centre.y + pan.y - (centre.y - py) * factor
                    zoom = next
                },
                onTap = { p ->
                    val item = Ink.at(board.items, p.x, p.y, 14f)
                    if (item == null) board.chosen = emptySet() else tapped = item
                },
                onText = { p -> val old = Ink.at(board.items, p.x, p.y, 0f) as? InkText; editing = TextEditing(p, old) },
            )
        }
        val accent = Color(0xFF1C5A47)
        val paper = SheetPaper.entries.getOrElse(sheet.paper) { SheetPaper.BLANK }
        Box(Modifier.fillMaxSize().palmGuard(tools).inkInput(host).testTag("sheet").semantics { contentDescription = tr("Foaie de scris", "Writing sheet") }) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                val items = board.items
                onPage(x(), y(), scale) { c -> c.clipRect(0f, 0f, Ink.PAGE, height); painter.paper(c, paper, height); painter.draw(c, items) }
            }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawAtWork(board, painter, x(), y(), scale, accent) }
        }
        val extras = listOfNotNull(
            InkExtra(tr("Pune o poză", "Add a picture"), Icons.Rounded.Image) { pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            InkExtra(tr("Lipește ce ai copiat", "Paste what you copied"), Icons.Rounded.ContentPaste) {
                val copies = Ink.freshCopy(InkClipboard.items, 30f, 30f)
                board.commit(board.items + copies); tools.tool = Tool.LASSO; board.chosen = copies.map { it.id }.toSet()
            }.takeIf { InkClipboard.items.isNotEmpty() },
        )
        if (board.chosen.isNotEmpty()) {
            val chosen = board.selection
            val link = chosen.firstNotNullOfOrNull { it.link }
            ChosenBar(
                tools, board, Modifier.align(Alignment.TopCenter).padding(12.dp),
                onCopy = { InkClipboard.items = chosen; message(tr("Copiat. Îl poți lipi pe orice foaie sau pagină.", "Copied. You can paste it on any sheet or page.")) },
                onRead = { read(board) }.takeIf { chosen.any { it is ro.voxify.core.InkStroke } },
                onEdit = (chosen.singleOrNull() as? InkText)?.let { t -> { editing = TextEditing(Offset(t.x, t.y), t) } },
                onListen = link?.let { { open(it, true); Unit } }, onOpen = link?.let { { open(it, false); Unit } },
            )
        }
        InkBar(tools, board, wide, extras, Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter).navigationBarsPadding().windowInsetsPadding(safe(WindowInsetsSides.Horizontal)).padding(10.dp))
    }
    editing?.let { e -> TextBoxDialog(e, tools, board) { editing = null } }
    tapped?.let { item ->
        val link = item.link
        if (link == null) { LaunchedEffect(item) { if (item is InkText) editing = TextEditing(Offset(item.x, item.y), item); tapped = null } }
        else LinkDialog(link, onClose = { tapped = null }, onOpen = { tapped = null; open(link, false) }) { tapped = null; open(link, true) }
    }
}

/** Where a clipping or a note came from. */
@Composable
fun LinkDialog(link: BookLink, onClose: () -> Unit, onOpen: () -> Unit, onListen: () -> Unit) = AlertDialog(
    onClose, title = { Text(link.title.ifEmpty { tr("Din carte", "From a book") }) }, text = { Text(tr("Mergi la locul din carte sau ascultă de acolo.", "Go to the place in the book, or listen from there.")) },
    confirmButton = { TextButton(onListen) { Text(tr("Ascultă", "Listen")) } }, dismissButton = { TextButton(onOpen) { Text(tr("Deschide în carte", "Open in the book")) } },
)

@Composable
private fun SheetOptions(notebook: Notebook, sheetId: Long, count: Int, onClose: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val sheet by remember(sheetId) { app.db.ink().watch(sheetId) }.collectAsStateWithLifecycle(null)
    val others by produceState(emptyList<Sheet>(), notebook.id) { value = app.db.ink().sheetsOf(notebook.id) }
    fun send(make: suspend () -> java.io.File, type: String) { onClose(); app.scope.launch { try { Export.share(context, make(), type) } catch (_: java.io.IOException) { message(tr("Fișierul nu a putut fi pregătit.", "The file couldn't be prepared.")) } } }
    ModalBottomSheet(onClose) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Hârtia", "Paper"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetPaper.entries.forEach { p -> FilterChip(sheet?.paper == p.ordinal, { app.scope.launch { app.notebooks.setPaper(sheetId, p.ordinal) } }, { Text(p.label) }) }
            }
            TextButton({ send({ Export.sheetsPdf(context, notebook.title, others.map { app.db.ink().sheet(it.id) ?: it }, app.painter) }, "application/pdf") }) { Icon(Icons.Rounded.PictureAsPdf, null); Text(tr("Trimite caietul ca PDF", "Share the notebook as PDF"), Modifier.padding(start = 10.dp)) }
            TextButton({ send({ Export.sheetPicture(context, notebook.title, sheet!!, app.painter) }, "image/png") }, enabled = sheet != null) { Icon(Icons.Rounded.IosShare, null); Text(tr("Trimite foaia ca imagine", "Share the sheet as an image"), Modifier.padding(start = 10.dp)) }
            if (count > 1) TextButton({ onClose(); onDeleted(); app.scope.launch { sheet?.let { app.notebooks.deleteSheet(it) } } }) { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error); Text(tr("Șterge foaia", "Delete the sheet"), Modifier.padding(start = 10.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** A sheet as a picture, [width] pixels wide. */
fun InkPainter.render(sheet: Sheet, width: Int): Bitmap {
    val scale = width / Ink.PAGE
    return Bitmap.createBitmap(width, (Notebooks.SHEET_HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).apply { scale(scale, scale); paper(this, SheetPaper.entries.getOrElse(sheet.paper) { SheetPaper.BLANK }, Notebooks.SHEET_HEIGHT); draw(this, Ink.decode(sheet.ink).orEmpty()) }
    }
}
