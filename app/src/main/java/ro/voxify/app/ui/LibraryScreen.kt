@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.BookSort
import ro.voxify.app.data.Collection
import ro.voxify.app.data.ImportProgress
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.core.Authors
import ro.voxify.core.ShelfText

private enum class Shelf(private val ro: String, private val en: String) {
    ALL("Toate", "All"), READING("În curs", "In progress"), NEW("Neîncepute", "Not started"), FAVORITE("Favorite", "Favorites"), DONE("Terminate", "Finished");
    val label get() = tr(ro, en)
}

private fun Book.on(shelf: Shelf) = when (shelf) {
    Shelf.ALL -> true
    Shelf.READING -> isStarted && !isFinished
    Shelf.NEW -> !isStarted && !isFinished
    Shelf.FAVORITE -> favorite
    Shelf.DONE -> isFinished
}

private val bookTypes = arrayOf(
    "application/epub+zip", "application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain",
    // Many file managers report EPUBs only as generic files.
    "application/octet-stream", "application/zip", "audio/*",
)

@Composable
fun LibraryScreen(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val app = LocalContext.current.app
    val books by app.library.books.collectAsStateWithLifecycle(null)
    val import by app.library.import.collectAsStateWithLifecycle()
    val collections by app.library.collections.collectAsStateWithLifecycle(emptyList())
    val inCollections by app.library.collectionBooks.collectAsStateWithLifecycle(emptyList())
    var shelf by rememberSaveable { mutableStateOf(Shelf.ALL) }
    var collectionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var author by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Collection?>(null) }
    var menu by remember { mutableStateOf(false) }
    var authors by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val add = addBooks()
    val photograph = photographPages()
    val found = shelfSearch(query)
    val more = remember(query) { mutableStateListOf<String>() }

    val all = books ?: return
    val collection = collections.firstOrNull { it.id == collectionId }
    val chosen = remember(collection, inCollections) { collection?.let { c -> inCollections.filter { it.collectionId == c.id }.map { it.bookId }.toSet() } }
    val byAuthor = author?.takeIf { a -> all.any { it.isBy(a) } }
    val shown = all.filter { it.on(shelf) && (chosen == null || it.id in chosen) && (byAuthor == null || it.isBy(byAuthor)) && matches(it, query) }.sortedWith(settings.sort.order())

    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        fun full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }
        full {
            ScreenTitle(tr("Bibliotecă", "Library")) {
                IconButton(photograph) { Icon(Icons.Rounded.PhotoCamera, tr("Fotografiază pagini", "Photograph pages")) }
                if (all.isNotEmpty()) AddButton(add)
            }
        }
        import?.let { state -> full { ImportCard(state) } }
        if (all.isEmpty()) {
            if (import == null) full { FirstBook(add) }
            return@LazyVerticalGrid
        }
        full {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("Caută cărți și pasaje", "Search books and passages")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, tr("Șterge căutarea", "Clear the search")) } }, singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        full {
            LazyRow(Modifier.bleed(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                item {
                    Box {
                        AssistChip({ menu = true }, { Text(sorts.first { it.first == settings.sort }.second) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, tr("Ordinea cărților", "Sort order"), Modifier.size(18.dp)) })
                        DropdownMenu(menu, { menu = false }) {
                            sorts.forEach { (sort, label) ->
                                DropdownMenuItem({ Text(label) }, { menu = false; app.scope.launch { app.settings.update { it.copy(sort = sort) } } }, trailingIcon = { if (sort == settings.sort) Icon(Icons.Rounded.Check, tr("Aleasă", "Chosen")) })
                            }
                        }
                    }
                }
                if (byAuthor != null) item { FilterChip(true, { author = null }, { Text(authorNames(all)[byAuthor]?.first ?: tr("Fără autor", "No author")) }, trailingIcon = { Icon(Icons.Rounded.Close, tr("Arată toți autorii", "Show all authors"), Modifier.size(18.dp)) }) }
                else if (authorNames(all).let { it.size > 1 || it.isNotEmpty() && all.any { b -> b.isBy(NO_AUTHOR) } }) item { FilterChip(false, { authors = true }, { Text(tr("Autor", "Author")) }) }
                items(Shelf.entries.filter { s -> s == Shelf.ALL || all.any { it.on(s) } }) { s ->
                    FilterChip(shelf == s && chosen == null, { shelf = s; collectionId = null }, { Text("${s.label} · ${all.count { it.on(s) }}") })
                }
                items(collections, key = { "c${it.id}" }) { c ->
                    FilterChip(
                        c.id == collection?.id, { shelf = Shelf.ALL; collectionId = if (c.id == collectionId) null else c.id }, { Text(c.name) },
                        trailingIcon = { if (c.id == collection?.id) Icon(Icons.Rounded.Edit, tr("Editează colecția", "Edit the collection"), Modifier.size(18.dp).clickable { editing = c }) },
                    )
                }
            }
        }
        if (shown.isEmpty() && found == null) full { Text(if (query.isNotBlank()) tr("Nicio carte nu se potrivește căutării.", "No books match your search.") else if (chosen != null) tr("Colecția e goală. Pune cărți în ea din meniul fiecărei cărți.", "This collection is empty. Add books to it from each book's menu.") else tr("Nicio carte aici deocamdată.", "No books here yet."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { book ->
            BookTile(book) { nav.navigate("book/${book.id}") }
        }
        if (found != null) passages(found, ShelfText.wanted(query).orEmpty(), more, nav)
    }
    editing?.let { EditCollectionDialog(it) { editing = null } }
    if (authors) AuthorsSheet(all, { authors = false }) { authors = false; author = it }
}

private val sorts get() = listOf(BookSort.RECENT to tr("Deschise recent", "Recently opened"), BookSort.ADDED to tr("Adăugate recent", "Recently added"), BookSort.TITLE to tr("Titlu", "Title"), BookSort.AUTHOR to tr("Autor", "Author"), BookSort.PROGRESS to tr("Progres", "Progress"))

private fun BookSort.order(): Comparator<Book> {
    val words = java.text.Collator.getInstance(ro.voxify.app.Texts.locale)
    return when (this) {
        BookSort.RECENT -> compareByDescending { it.openedAt ?: it.addedAt }
        BookSort.ADDED -> compareByDescending { it.addedAt }
        BookSort.TITLE -> compareBy(words) { it.title }
        // Books without an author come last.
        BookSort.AUTHOR -> compareBy<Book> { it.author.isBlank() }.thenBy(words) { it.author }.thenBy(words) { it.title }
        BookSort.PROGRESS -> compareByDescending<Book> { !it.isFinished }.thenByDescending { it.progress }
    }
}

/** Authors by the same name for each way of writing it, see [Authors.key]. */
private fun authorNames(books: List<Book>) = Authors.group(books.map { it.author })
private const val NO_AUTHOR = ""
private fun Book.isBy(key: String) = Authors.split(author).let { names -> if (key == NO_AUTHOR) names.isEmpty() else names.any { Authors.key(it) == key } }

private fun matches(book: Book, query: String) = query.isBlank() || book.title.contains(query.trim(), true) || book.author.contains(query.trim(), true)

@Composable
private fun AuthorsSheet(books: List<Book>, onClose: () -> Unit, onPick: (String) -> Unit) = ModalBottomSheet(onClose) {
    val words = remember(ro.voxify.app.Texts.locale) { java.text.Collator.getInstance(ro.voxify.app.Texts.locale) }
    val list = remember(books) { authorNames(books).toList().sortedWith(compareBy(words) { it.second.first }) }
    val nobody = remember(books) { books.count { it.isBy(NO_AUTHOR) } }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        items(if (nobody == 0) list else list + (NO_AUTHOR to (tr("Fără autor", "No author") to nobody))) { (key, named) ->
            val (name, n) = named
            Row(Modifier.fillMaxWidth().clickable { onPick(key) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(count(n.toLong(), tr("carte", "book"), tr("cărți", "books")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Opens the phone's file picker and adds what was picked. */
@Composable
fun addBooks(): () -> Unit {
    val app = LocalContext.current.app
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) app.library.importAll(it) }
    return { picker.launch(bookTypes) }
}

@Composable
fun AddButton(onClick: () -> Unit) = Button(onClick, contentPadding = PaddingValues(start = 14.dp, end = 18.dp)) {
    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Adaugă", "Add"))
}

@Composable
fun FirstBook(onAdd: () -> Unit) =
    EmptyState(Icons.Rounded.AutoStories, tr("Raftul te așteaptă", "Your shelf is waiting"), tr("Adaugă cărți EPUB, PDF, DOCX sau TXT, ori audiobook-uri MP3 și M4B. Le poți citi sau asculta, iar aplicația ține minte unde ai rămas.", "Add EPUB, PDF, DOCX or TXT books, or MP3 and M4B audiobooks. Read them or listen to them; the app remembers where you left off.")) {
        Button(onAdd) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(tr("Adaugă prima carte", "Add your first book")) }
    }

/** A shelf that slides sideways, edge to edge. */
@Composable
fun BookRow(title: String, books: List<Book>, onOpen: (Book) -> Unit) = Column {
    SectionTitle(title, Modifier.padding(horizontal = 20.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
        items(books, key = { it.id }) { book -> BookTile(book, Modifier.width(124.dp), 124.dp) { onOpen(book) } }
    }
}

@Composable
private fun BookTile(book: Book, modifier: Modifier = Modifier, width: Dp = 104.dp, onOpen: () -> Unit) =
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onOpen)) {
        Cover(book, width, status = true)
        Spacer(Modifier.height(8.dp))
        Text(book.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            book.author.ifBlank { formatName(book) },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }

@Composable
fun ImportCard(state: ImportProgress) = Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.fillMaxWidth().padding(18.dp)) {
        Text(tr("Pregătesc „${state.name}”", "Preparing “${state.name}”"), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(tr("Caut capitolele și separ textul de numere de pagină, antete și note.", "Finding the chapters and separating the text from page numbers, headers and notes."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        state.progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
fun ContinueCard(book: Book, onOpen: () -> Unit, onRead: () -> Unit, onListen: () -> Unit) =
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
                    Text(tr("${percent(book.progress)} · încă ${duration(minutesOf(book.totalChars - book.doneChars))}", "${percent(book.progress)} · ${duration(minutesOf(book.totalChars - book.doneChars))} left"), Modifier.padding(top = 5.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ReadListenButtons(book, onRead, onListen, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }

@Composable
fun ReadListenButtons(book: Book, onRead: () -> Unit, onListen: () -> Unit, modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val inner = PaddingValues(horizontal = 10.dp)
    if (!book.isAudio) Button(onRead, Modifier.weight(1f), contentPadding = inner) { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Citește", "Read"), maxLines = 1) }
    if (book.hasText) Button(
        onListen, Modifier.weight(1f), contentPadding = inner,
        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
    ) { Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Ascultă", "Listen"), maxLines = 1) }
}
