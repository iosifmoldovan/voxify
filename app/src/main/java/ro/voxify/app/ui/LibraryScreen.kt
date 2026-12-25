@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.ImportProgress

private enum class Shelf(val label: String) { ALL("Toate"), READING("În curs"), NEW("De citit"), DONE("Terminate") }

private fun Book.on(shelf: Shelf) = when (shelf) {
    Shelf.ALL -> true
    Shelf.READING -> isStarted && !isFinished
    Shelf.NEW -> !isStarted && !isFinished
    Shelf.DONE -> isFinished
}

private val bookTypes = arrayOf(
    "application/epub+zip", "application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain",
    // Many file managers report EPUBs only as generic files.
    "application/octet-stream", "application/zip",
)

@Composable
fun LibraryScreen(nav: NavHostController, padding: PaddingValues) {
    val app = LocalContext.current.app
    val books by app.library.books.collectAsStateWithLifecycle(null)
    val import by app.library.import.collectAsStateWithLifecycle()
    var shelf by rememberSaveable { mutableStateOf(Shelf.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) app.library.importAll(it) }

    val all = books ?: return
    val shown = all.filter { it.on(shelf) && (query.isBlank() || it.title.contains(query, true) || it.author.contains(query, true)) }
    val current = all.firstOrNull { it.isStarted && !it.isFinished }

    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        fun full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }
        full {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Biblioteca mea", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                if (all.isNotEmpty()) Button({ picker.launch(bookTypes) }, contentPadding = PaddingValues(start = 14.dp, end = 18.dp)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Adaugă")
                }
            }
        }
        import?.let { state -> full { ImportCard(state) } }
        if (all.isEmpty()) {
            if (import == null) full {
                EmptyState(Icons.Rounded.AutoStories, "Raftul te așteaptă", "Adaugă cărțile tale în format EPUB, PDF, DOCX sau TXT. Le poți citi sau asculta, iar aplicația ține minte unde ai rămas.") {
                    Button({ picker.launch(bookTypes) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Adaugă prima carte") }
                }
            }
            return@LazyVerticalGrid
        }
        if (current != null && query.isBlank() && shelf == Shelf.ALL) full {
            ContinueCard(current, { nav.navigate("book/${current.id}") }, { nav.reader(current.id) }) {
                app.player.play(current)
                nav.navigate("player") { launchSingleTop = true }
            }
        }
        if (all.size > 6) full {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Caută după titlu sau autor") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        // With a few books everything is in view anyway.
        if (all.size > 6 && query.isBlank() && shelf == Shelf.ALL) {
            val reading = all.filter { it.on(Shelf.READING) && it.id != current?.id }
            if (reading.isNotEmpty()) full { BookRow("Începute", reading.take(12)) { nav.navigate("book/${it.id}") } }
            val added = all.filter { it.on(Shelf.NEW) }.sortedByDescending { it.addedAt }
            if (added.isNotEmpty()) full { BookRow("Adăugate recent", added.take(12)) { nav.navigate("book/${it.id}") } }
            full { SectionTitle("Toate cărțile") }
        }
        full {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Shelf.entries) { s -> FilterChip(shelf == s, { shelf = s }, { Text("${s.label} · ${all.count { it.on(s) }}") }) }
            }
        }
        if (shown.isEmpty()) full { Text(if (query.isNotBlank()) "Nicio carte nu se potrivește căutării." else "Nicio carte aici deocamdată.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { book ->
            BookTile(book) { nav.navigate("book/${book.id}") }
        }
    }
}

@Composable
private fun BookRow(title: String, books: List<Book>, onOpen: (Book) -> Unit) = Column {
    SectionTitle(title)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(books, key = { it.id }) { book -> BookTile(book, Modifier.width(104.dp)) { onOpen(book) } }
    }
}

@Composable
private fun BookTile(book: Book, modifier: Modifier = Modifier, onOpen: () -> Unit) =
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onOpen)) {
        Cover(book, 104.dp)
        Spacer(Modifier.height(8.dp))
        Text(book.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            when { book.isFinished -> "Terminată"; book.isStarted -> percent(book.progress); else -> book.author.ifBlank { book.format.name } },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }

@Composable
private fun ImportCard(state: ImportProgress) = Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.fillMaxWidth().padding(18.dp)) {
        Text("Pregătesc „${state.name}”", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Caut capitolele și separ textul de numere de pagină, antete și note.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        state.progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun ContinueCard(book: Book, onOpen: () -> Unit, onRead: () -> Unit, onListen: () -> Unit) =
    Surface(onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row {
                Cover(book, 92.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    ProgressLine(book.progress)
                    Text("${percent(book.progress)} · încă ${duration(minutesOf(book.totalChars - book.doneChars))}", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ReadListenButtons(book, onRead, onListen, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }

@Composable
fun ReadListenButtons(book: Book, onRead: () -> Unit, onListen: () -> Unit, modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val inner = PaddingValues(horizontal = 10.dp)
    Button(onRead, Modifier.weight(1f), contentPadding = inner) { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Citește", maxLines = 1) }
    if (book.hasText) Button(
        onListen, Modifier.weight(1f), contentPadding = inner,
        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
    ) { Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Ascultă", maxLines = 1) }
}
