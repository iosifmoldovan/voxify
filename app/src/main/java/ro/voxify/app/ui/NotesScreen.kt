@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.first
import ro.voxify.app.VoxifyApp
import ro.voxify.app.data.BookFormat
import ro.voxify.app.data.Export
import ro.voxify.app.data.MarkStyle
import ro.voxify.app.data.PageWritten
import ro.voxify.app.data.PrintedPages
import ro.voxify.app.data.Settings
import ro.voxify.core.ExportBook
import ro.voxify.core.ExportNote
import ro.voxify.core.Ink
import ro.voxify.core.NotesExport
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.tr

val highlightColors = listOf(Color(0xFFF2BC4B), Color(0xFF6FBF9B), Color(0xFFE58A7B), Color(0xFF7FB2E5), Color(0xFFB79AE0), Color(0xFFF0965A))
private val usualNames get() = listOf(tr("Galben", "Yellow"), tr("Verde", "Green"), tr("Roșu", "Red"), tr("Albastru", "Blue"), tr("Mov", "Purple"), tr("Portocaliu", "Orange"))

/** The reader's own name for a highlight colour, or the usual one. */
fun Settings.colorName(index: Int) = this.colorNames.getOrNull(index)?.takeIf { it.isNotBlank() } ?: usualNames[index]
fun MarkStyle.label() = when (this) { MarkStyle.MARKER -> tr("Marker", "Highlighter"); MarkStyle.UNDERLINE -> tr("Subliniere", "Underline"); MarkStyle.STRIKE -> tr("Tăiere cu linie", "Strikethrough") }

val NoteSaver = listSaver<Note?, Any>(
    save = { n -> if (n == null) emptyList() else listOf(n.id, n.bookId, n.kind.name, n.chapter, n.block, n.start, n.endBlock, n.end, n.quote, n.text, n.color, n.createdAt, n.uid, n.style, n.tags, n.updatedAt, n.audio) },
    restore = { saved ->
        if (saved.isEmpty()) null
        else Note(
            id = saved[0] as Long, bookId = saved[1] as String, kind = NoteKind.valueOf(saved[2] as String),
            chapter = saved[3] as Int, block = saved[4] as Int, start = saved[5] as Int, endBlock = saved[6] as Int, end = saved[7] as Int,
            quote = saved[8] as String, text = saved[9] as String, color = saved[10] as Int, createdAt = saved[11] as Long,
            uid = saved[12] as String, style = saved[13] as Int, tags = saved[14] as String, updatedAt = saved[15] as Long, audio = saved[16] as String,
        )
    },
)

private fun NoteKind.label() = when (this) { NoteKind.HIGHLIGHT -> tr("Subliniere", "Highlight"); NoteKind.NOTE -> tr("Notiță", "Note"); NoteKind.BOOKMARK -> tr("Semn de carte", "Bookmark") }

/** Notes with the names of their chapters, in the order of the book. */
suspend fun exported(notes: List<Note>, books: List<Book>, app: VoxifyApp, settings: Settings): List<ExportBook> = notes.groupBy { it.bookId }.mapNotNull { (id, list) ->
    val book = books.firstOrNull { it.id == id } ?: return@mapNotNull null
    val chapters = app.library.open(id)?.content?.chapters.orEmpty()
    ExportBook(book.title, book.author, list.sortedBy { it.position }.map { n ->
        ExportNote(
            chapters.getOrNull(n.chapter)?.title?.takeIf { it.isNotBlank() } ?: tr("Capitolul ${n.chapter + 1}", "Chapter ${n.chapter + 1}"), n.quote, n.text,
            "%06X".format(highlightColors[n.color.coerceIn(highlightColors.indices)].toArgb() and 0xFFFFFF), if (n.kind == NoteKind.BOOKMARK) n.kind.label() else settings.colorName(n.color.coerceIn(highlightColors.indices)), n.tagList,
        )
    })
}

@Composable
fun NotesScreen(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    var part by rememberSaveable { mutableStateOf(0) }
    val top = Modifier.padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp)
    Column {
        SingleChoiceSegmentedButtonRow(top.fillMaxWidth()) {
            listOf(tr("Din cărți", "From books"), tr("Caiete", "Notebooks")).forEachIndexed { i, label -> SegmentedButton(part == i, { part = i }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) } }
        }
        val rest = PaddingValues(bottom = padding.calculateBottomPadding())
        if (part == 0) BookNotes(nav, settings, rest) else NotebookList(nav, rest)
    }
}

@Composable
private fun BookNotes(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val books = app.library.books.collectAsStateWithLifecycle(null).value ?: return
    val notes = app.library.notes.collectAsStateWithLifecycle(null).value ?: return
    val written by remember { app.notebooks.written }.collectAsStateWithLifecycle(emptyList())
    var bookId by rememberSaveable { mutableStateOf<String?>(null) }
    var color by rememberSaveable { mutableStateOf<Int?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var sending by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(stateSaver = NoteSaver) { mutableStateOf<Note?>(null) }
    val filter = bookId?.takeIf { id -> notes.any { it.bookId == id } }
    val tags = remember(notes) { notes.flatMap { it.tagList }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shown = notes.filter { n ->
        (filter == null || n.bookId == filter) && (color == null || n.color == color) && (tag == null || tag !in tags || tag in n.tagList) &&
            (query.isBlank() || n.quote.contains(query, true) || n.text.contains(query, true) || n.tags.contains(query, true))
    }
    // What was written by hand on printed pages is found by its words too.
    val byHand = if (query.length < 2) emptyList() else written.filter { (filter == null || it.bookId == filter) && it.words.contains(query, true) }

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (notes.isEmpty() && written.isEmpty()) {
            item { EmptyState(Icons.Rounded.EditNote, tr("Încă nicio notiță", "No notes yet"), tr("Când citești, trage cu creionul peste cuvinte sau ține degetul apăsat pe un cuvânt. Când asculți, apasă „Semn” și fraza se salvează aici.", "While reading, draw over words with the pen or press and hold a word. While listening, tap “Mark” and the sentence is saved here.")) }
            return@LazyColumn
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), placeholder = { Text(tr("Caută în notițe", "Search your notes")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp))
                if (shown.isNotEmpty() || written.isNotEmpty()) IconButton({ sending = true }) { Icon(Icons.Rounded.IosShare, tr("Exportă notițele afișate", "Export the notes shown")) }
            }
        }
        val withNotes = books.filter { b -> notes.any { it.bookId == b.id } }
        if (withNotes.size > 1) item {
            LazyRow(Modifier.bleed(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                item { FilterChip(filter == null, { bookId = null }, { Text(tr("Toate cărțile", "All books")) }) }
                items(withNotes, key = { it.id }) { b -> FilterChip(filter == b.id, { bookId = b.id }, { Text(b.title.take(28)) }) }
            }
        }
        item {
            LazyRow(Modifier.bleed(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                items(notes.map { it.color.coerceIn(highlightColors.indices) }.distinct().sorted()) { c ->
                    FilterChip(color == c, { color = if (color == c) null else c }, { Text(settings.colorName(c)) }, leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(highlightColors[c])) })
                }
                items(tags) { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, { Text("#$t") }) }
                item { TextButton({ naming = true }) { Text(tr("Numele culorilor", "Color names")) } }
            }
        }
        items(byHand, key = { "${it.bookId}.${it.page}" }) { w ->
            Surface({ nav.pages(w.bookId, w.page) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(w.words, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(tr("Scris de mână · ${books.firstOrNull { it.id == w.bookId }?.title.orEmpty()} · pagina ${w.page + 1}", "Handwriting · ${books.firstOrNull { it.id == w.bookId }?.title.orEmpty()} · page ${w.page + 1}"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (shown.isEmpty() && byHand.isEmpty() && notes.isNotEmpty()) item { Text(tr("Nimic nu se potrivește căutării.", "Nothing matches your search."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { note ->
            NoteCard(note, books.firstOrNull { it.id == note.bookId }?.title.orEmpty(), { nav.reader(note.bookId, note.position) }) { editing = note }
        }
    }
    editing?.let { NoteDialog(it, settings) { editing = null } }
    if (naming) ColorNames(settings) { naming = false }
    if (sending) {
        fun send(type: String, make: suspend () -> java.io.File) {
            sending = false
            message(tr("Pregătesc fișierul…", "Preparing the file…"))
            app.scope.launch { try { Export.share(context, make(), type) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { message(tr("Fișierul nu a putut fi pregătit.", "The file couldn't be prepared.")) } }
        }
        val name = books.firstOrNull { it.id == filter }?.title?.let { tr("$it - notițe", "$it - notes") } ?: tr("Notițele mele", "My notes")
        val printed = books.firstOrNull { it.id == (filter ?: withInk(notes, written).singleOrNull()) && it.format == BookFormat.PDF }
        ModalBottomSheet({ sending = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Text(tr("Trimite notițele afișate", "Share the notes shown"), style = MaterialTheme.typography.titleMedium)
                TextButton({ send("application/vnd.openxmlformats-officedocument.wordprocessingml.document") { val data = NotesExport.word(exported(shown, books, app, settings)); Export.file(context, name, "docx").apply { writeBytes(data) } } }) { Text(tr("Document Word", "Word document")) }
                TextButton({ send("text/markdown") { val data = NotesExport.markdown(exported(shown, books, app, settings)); Export.file(context, name, "md").apply { writeText(data) } } }) { Text(tr("Markdown, pentru Obsidian sau Notion", "Markdown, for Obsidian or Notion")) }
                if (printed != null) TextButton({ send("application/pdf") { annotatedPdf(context, printed) } }) { Text(tr("PDF-ul cărții, cu sublinieri și scris", "The book's PDF, with highlights and writing")) }
                else Text(tr("Pentru PDF-ul cu sublinieri, alege mai sus o singură carte PDF.", "For a PDF with highlights, choose a single PDF book above."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun withInk(notes: List<Note>, written: List<PageWritten>) = (notes.map { it.bookId } + written.map { it.bookId }).distinct()

/** The book's own PDF with everything marked and written on it. */
suspend fun annotatedPdf(context: android.content.Context, book: Book): java.io.File {
    val app = context.app
    val content = app.library.open(book.id)!!.content
    val printed = PrintedPages(context, app.library.source(book), app.library.recognised(book.id))
    val marks = try {
        app.db.notes().of(book.id).first().filter { it.kind != NoteKind.BOOKMARK }.map { n -> Export.Mark(boxesOf(content, printed, n.selection()), highlightColors[n.color.coerceIn(highlightColors.indices)].toArgb(), n.mark, n.text) }
    } finally { printed.close() }
    val ink = app.db.ink().pagesOf(book.id).associate { it.page to Ink.decode(it.ink).orEmpty() }.filterValues { it.isNotEmpty() }
    return Export.annotated(context, app.library.source(book), book.title, marks, ink, app.painter)
}

@Composable
private fun ColorNames(settings: Settings, onClose: () -> Unit) {
    val app = LocalContext.current.app
    var names by rememberSaveable { mutableStateOf(List(highlightColors.size) { settings.colorNames.getOrNull(it).orEmpty() }) }
    AlertDialog(
        onClose, title = { Text(tr("Ce înseamnă culorile", "What the colors mean")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                highlightColors.forEachIndexed { i, c ->
                    OutlinedTextField(names[i], { v -> names = names.toMutableList().also { it[i] = v.take(24) } }, singleLine = true, placeholder = { Text(usualNames[i]) }, leadingIcon = { Box(Modifier.size(18.dp).clip(CircleShape).background(c)) })
                }
            }
        },
        confirmButton = { TextButton({ app.scope.launch { app.settings.update { it.copy(colorNames = names) } }; onClose() }) { Text(tr("Salvează", "Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
}

@Composable
private fun NoteCard(note: Note, title: String, onOpen: () -> Unit, onEdit: () -> Unit) = Surface(onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 16.dp, top = 14.dp, bottom = 6.dp, end = 8.dp)) {
        Spacer(Modifier.width(4.dp).fillMaxHeight().padding(bottom = 8.dp).clip(RoundedCornerShape(2.dp)).background(highlightColors[note.color.coerceIn(highlightColors.indices)]))
        Column(Modifier.padding(start = 14.dp)) {
            Text(note.quote, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata), fontStyle = if (note.kind == NoteKind.NOTE) FontStyle.Italic else null, maxLines = 6, overflow = TextOverflow.Ellipsis)
            if (note.text.isNotBlank()) Text(note.text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            if (note.audio.isNotEmpty()) SpokenNote(note)
            if (note.tagList.isNotEmpty()) Text(note.tagList.joinToString(" ") { "#$it" }, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$title · ${note.createdAt.prettyDate()}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onEdit) { Text(tr("Editează", "Edit")) }
            }
        }
    }
}

@Composable
fun NoteDialog(note: Note, settings: Settings, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val isNew = note.id == 0L
    var text by rememberSaveable { mutableStateOf(note.text) }
    var tags by rememberSaveable { mutableStateOf(note.tags) }
    var color by rememberSaveable { mutableStateOf(note.color.coerceIn(highlightColors.indices)) }
    var style by rememberSaveable { mutableStateOf(note.style) }
    AlertDialog(
        onClose, title = { Text(if (isNew) tr("Notiță nouă", "New note") else tr("Notiță", "Note")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(note.quote, Modifier.padding(bottom = 12.dp), fontFamily = Literata, fontStyle = FontStyle.Italic, maxLines = 5, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("Ce vrei să ții minte?", "What do you want to remember?")) }, minLines = 3)
                if (note.kind != NoteKind.BOOKMARK) {
                    FlowRow(Modifier.padding(top = 8.dp)) {
                        highlightColors.forEachIndexed { i, c -> ColorDot(c.toArgb(), settings.colorName(i), i == color) { color = i } }
                        MarkStyle.entries.forEach { m -> StyleButton(m, m.ordinal == style) { style = m.ordinal } }
                    }
                }
                OutlinedTextField(tags, { tags = it.replace("#", "") }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(tr("Etichete, cu virgulă", "Tags, separated by commas")) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton({
                val saved = note.copy(text = text.trim(), tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(","), color = color, style = style, kind = if (text.isNotBlank()) NoteKind.NOTE else if (note.kind == NoteKind.NOTE) NoteKind.HIGHLIGHT else note.kind)
                app.scope.launch { if (isNew) app.library.addNote(saved) else app.library.updateNote(saved) }
                onClose()
            }) { Text(tr("Salvează", "Save")) }
        },
        dismissButton = {
            if (!isNew) TextButton({ app.scope.launch { app.library.deleteNote(note) }; onClose() }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClose) { Text(tr("Renunță", "Cancel")) }
        },
    )
}
