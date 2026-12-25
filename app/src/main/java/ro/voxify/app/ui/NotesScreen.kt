package ro.voxify.app.ui

import android.content.Intent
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

val highlightColors = listOf(Color(0xFFF2BC4B), Color(0xFF6FBF9B), Color(0xFFE58A7B))

val NoteSaver = listSaver<Note?, Any>(
    save = { n -> if (n == null) emptyList() else listOf(n.id, n.bookId, n.kind.name, n.chapter, n.block, n.start, n.endBlock, n.end, n.quote, n.text, n.color, n.createdAt) },
    restore = { saved ->
        if (saved.isEmpty()) null
        else Note(
            id = saved[0] as Long, bookId = saved[1] as String, kind = NoteKind.valueOf(saved[2] as String),
            chapter = saved[3] as Int, block = saved[4] as Int, start = saved[5] as Int, endBlock = saved[6] as Int, end = saved[7] as Int,
            quote = saved[8] as String, text = saved[9] as String, color = saved[10] as Int, createdAt = saved[11] as Long,
        )
    },
)

private fun NoteKind.label() = when (this) { NoteKind.HIGHLIGHT -> "Subliniere"; NoteKind.NOTE -> "Notiță"; NoteKind.BOOKMARK -> "Semn de carte" }

fun exportNotes(notes: List<Note>, books: List<Book>): String = buildString {
    notes.groupBy { it.bookId }.forEach { (id, list) ->
        val book = books.firstOrNull { it.id == id } ?: return@forEach
        append("# ${book.title}\n")
        if (book.author.isNotBlank()) append("${book.author}\n")
        append('\n')
        list.sortedBy { it.position }.forEach { n ->
            append("> ${n.quote.replace("\n", "\n> ")}\n")
            if (n.text.isNotBlank()) append("\n${n.text}\n")
            append("\n${n.kind.label()}, ${n.createdAt.prettyDate()}\n\n")
        }
    }
}.trim()

@Composable
fun NotesScreen(nav: NavHostController, padding: PaddingValues) {
    val context = LocalContext.current
    val app = context.app
    val books = app.library.books.collectAsStateWithLifecycle(null).value ?: return
    val notes = app.library.notes.collectAsStateWithLifecycle(null).value ?: return
    var bookId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable(stateSaver = NoteSaver) { mutableStateOf<Note?>(null) }
    val filter = bookId?.takeIf { id -> notes.any { it.bookId == id } }
    val shown = notes.filter { (filter == null || it.bookId == filter) && (query.isBlank() || it.quote.contains(query, true) || it.text.contains(query, true)) }

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenTitle("Notițe") {
                if (shown.isNotEmpty()) IconButton({
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Notițele mele").putExtra(Intent.EXTRA_TEXT, exportNotes(shown, books)), "Trimite notițele"))
                }) { Icon(Icons.Rounded.IosShare, "Exportă notițele afișate") }
            }
        }
        if (notes.isEmpty()) {
            item { EmptyState(Icons.Rounded.EditNote, "Încă nicio notiță", "În timp ce citești, ține apăsat pe o frază ca să o subliniezi sau să scrii ceva lângă ea. În timp ce asculți, apasă „Semn” și fraza se salvează aici.") }
            return@LazyColumn
        }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Caută în notițe") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp)) }
        val withNotes = books.filter { b -> notes.any { it.bookId == b.id } }
        if (withNotes.size > 1) item {
            LazyRow(Modifier.bleed(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                item { FilterChip(filter == null, { bookId = null }, { Text("Toate cărțile") }) }
                items(withNotes, key = { it.id }) { b -> FilterChip(filter == b.id, { bookId = b.id }, { Text(b.title.take(28)) }) }
            }
        }
        if (shown.isEmpty()) item { Text("Nimic nu se potrivește căutării.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { note ->
            NoteCard(note, books.firstOrNull { it.id == note.bookId }?.title.orEmpty(), { nav.reader(note.bookId, note.position) }) { editing = note }
        }
    }
    editing?.let { NoteDialog(it) { editing = null } }
}

@Composable
private fun NoteCard(note: Note, title: String, onOpen: () -> Unit, onEdit: () -> Unit) = Surface(onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 16.dp, top = 14.dp, bottom = 6.dp, end = 8.dp)) {
        Spacer(Modifier.width(4.dp).fillMaxHeight().padding(bottom = 8.dp).clip(RoundedCornerShape(2.dp)).background(highlightColors[note.color.coerceIn(highlightColors.indices)]))
        Column(Modifier.padding(start = 14.dp)) {
            Text(note.quote, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata), fontStyle = if (note.kind == NoteKind.NOTE) FontStyle.Italic else null, maxLines = 6, overflow = TextOverflow.Ellipsis)
            if (note.text.isNotBlank()) Text(note.text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$title · ${note.createdAt.prettyDate()}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onEdit) { Text("Editează") }
            }
        }
    }
}

@Composable
fun NoteDialog(note: Note, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val isNew = note.id == 0L
    var text by rememberSaveable { mutableStateOf(note.text) }
    AlertDialog(
        onClose, title = { Text(if (isNew) "Notiță nouă" else "Notiță") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(note.quote, Modifier.padding(bottom = 12.dp), fontFamily = Literata, fontStyle = FontStyle.Italic, maxLines = 5, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Ce vrei să ții minte?") }, minLines = 3)
            }
        },
        confirmButton = {
            TextButton({
                val saved = note.copy(text = text.trim(), kind = if (text.isNotBlank()) NoteKind.NOTE else if (note.kind == NoteKind.NOTE) NoteKind.HIGHLIGHT else note.kind)
                app.scope.launch { if (isNew) app.library.addNote(saved) else app.library.updateNote(saved) }
                onClose()
            }) { Text("Salvează") }
        },
        dismissButton = {
            if (!isNew) TextButton({ app.scope.launch { app.library.deleteNote(note) }; onClose() }) { Text("Șterge", color = MaterialTheme.colorScheme.error) }
            TextButton(onClose) { Text("Renunță") }
        },
    )
}
