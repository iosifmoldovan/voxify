package ro.voxify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import ro.voxify.app.app
import ro.voxify.app.data.ShelfHit
import ro.voxify.app.tr
import ro.voxify.core.Found
import ro.voxify.core.ShelfText

/** A note or a sheet with the words looked for, and the way to it. */
class NoteHit(val key: String, val text: String, val from: String, val route: (NavHostController) -> Unit)

class ShelfResult(val books: List<ShelfHit>, val notes: List<NoteHit>, val busy: Boolean)

/** Looks for [query] in the text of all books and in everything the reader has written. Null while there is too little to look for. */
@Composable
fun shelfSearch(query: String): ShelfResult? {
    val app = LocalContext.current.app
    val result by produceState<ShelfResult?>(null, query) {
        val wanted = ShelfText.wanted(query)
        if (wanted == null) { value = null; return@produceState }
        value = ShelfResult(value?.books.orEmpty(), value?.notes.orEmpty(), true)
        delay(350)
        val titles = app.library.books.first().associate { it.id to it.title }
        val notes = app.library.notes.first().filter { ShelfText.holds(it.text, wanted) || ShelfText.holds(it.quote, wanted) }
            .map { n -> NoteHit("n${n.id}", if (ShelfText.holds(n.text, wanted)) n.text else n.quote, titles[n.bookId].orEmpty()) { it.reader(n.bookId, n.position) } }
        val pages = app.db.ink().written().first().filter { ShelfText.holds(it.words, wanted) }
            .map { w -> NoteHit("p${w.bookId}.${w.page}", w.words, tr("Scris de mână · ${titles[w.bookId].orEmpty()}", "Handwriting · ${titles[w.bookId].orEmpty()}")) { it.pages(w.bookId, w.page) } }
        val names = app.db.ink().notebooks().first().associate { it.id to it.title }
        val sheets = app.db.ink().sheets().first().filter { ShelfText.holds(it.words, wanted) }
            .map { s -> NoteHit("s${s.id}", s.words, tr("Caiet · ${names[s.notebookId].orEmpty()}", "Notebook · ${names[s.notebookId].orEmpty()}")) { it.navigate("notebook/${s.notebookId}?sheet=${s.id}") } }
        val mine = notes + pages + sheets
        var last = emptyList<ShelfHit>()
        app.library.search(wanted).collect { last = it; value = ShelfResult(it, mine, true) }
        value = ShelfResult(last, mine, false)
    }
    return result
}

private const val FEW = 3

/** The passages under the books that match by name: the reader's own notes first, then each book with its first few. */
fun LazyGridScope.passages(found: ShelfResult, wanted: String, more: MutableList<String>, nav: NavHostController) {
    fun full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
    if (found.notes.isNotEmpty()) {
        full("notes") { SectionTitle(tr("În notițele tale", "In your notes")) }
        val shown = if ("notes" in more) found.notes else found.notes.take(FEW)
        shown.forEach { n -> full(n.key) { Passage(ShelfText.around(n.text, wanted), n.from) { n.route(nav) } } }
        if (found.notes.size > shown.size) full("more-notes") { TextButton({ more += "notes" }) { Text(tr("Încă ${found.notes.size - shown.size}", "${found.notes.size - shown.size} more")) } }
    }
    for (hit in found.books) {
        full("b${hit.book.id}") {
            Row(Modifier.padding(top = 6.dp)) {
                Text(hit.book.title, Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(count(hit.all.toLong(), tr("pasaj", "passage"), tr("pasaje", "passages")), Modifier.padding(start = 12.dp).alignByBaseline(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val shown = if (hit.book.id in more) hit.passages else hit.passages.take(FEW)
        shown.forEach { p -> full("${hit.book.id}.${p.found.at.chapter}.${p.found.at.block}") { Passage(p.found, p.place) { nav.reader(hit.book.id, p.found.at) } } }
        if (hit.passages.size > shown.size) full("more-${hit.book.id}") { TextButton({ more += hit.book.id }) { Text(tr("Arată mai multe din carte", "Show more from this book")) } }
    }
    full("end") {
        val text = when {
            found.busy -> tr("Caut în cărți…", "Searching the books…")
            found.books.isEmpty() && found.notes.isEmpty() -> tr("Niciun pasaj cu aceste cuvinte.", "No passages with these words.")
            else -> return@full
        }
        Text(text, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Passage(found: Found, place: String, onOpen: () -> Unit) = Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onOpen).padding(vertical = 4.dp)) {
    Text(
        buildAnnotatedString {
            append(found.snippet)
            if (!found.hit.isEmpty()) addStyle(SpanStyle(fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.tertiaryContainer, color = MaterialTheme.colorScheme.onTertiaryContainer), found.hit.first, found.hit.last + 1)
        },
        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata),
    )
    if (place.isNotBlank()) Text(place, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
