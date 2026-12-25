@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.OpenBook
import ro.voxify.app.tr
import ro.voxify.core.Bible
import ro.voxify.core.BibleReferences
import ro.voxify.core.BookContent
import ro.voxify.core.Passage
import ro.voxify.core.Position

/** The reference at a place in a book, if there is one. "Cap. 3.5" is understood only inside a Bible. */
fun passageAt(content: BookContent, p: Position): Passage? = references(content, p.chapter, p.block).firstOrNull { p.offset in it.range }?.passage

fun references(content: BookContent, chapter: Int, block: Int): List<BibleReferences.Found> {
    val here = Bible.placeOf(content, chapter)
    return BibleReferences.passages(content.chapters[chapter].blocks[block].text, here?.first, here?.second)
}

/** The verses behind a reference, without leaving the book. */
@Composable
fun PassageSheet(passage: Passage, from: Book, nav: NavHostController, onClose: () -> Unit, onJump: ((Position) -> Unit)?) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val bible by produceState<OpenBook?>(null) { value = app.library.bibleId.value?.let { app.library.open(it) } }
    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(passage.label, style = MaterialTheme.typography.titleLarge)
            val open = bible
            val verses = open?.let { Bible.verses(it.content, passage) }
            when {
                open == null -> Text(tr("Deschid Biblia…", "Opening the Bible…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                verses.isNullOrEmpty() -> Text(tr("Versetul acesta nu este în Biblia din bibliotecă. Trimiterea poate avea o greșeală de tipar.", "This verse is not in the Bible in your library. The reference may have a misprint."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(
                        buildAnnotatedString {
                            verses.forEachIndexed { i, v ->
                                if (i > 0) append('\n')
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 0.75.em)) { append(v.substringBefore(' ')) }
                                append(' ' + v.substringAfter(' '))
                            }
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata, lineHeight = 1.55.em),
                    )
                }
            }
            val at = open?.let { Bible.find(it.content, passage) }
            if (open != null && at != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onClose(); if (onJump != null) onJump(at) else nav.reader(open.id, at) }) { Text(tr("Deschide capitolul", "Open the chapter")) }
                OutlinedButton({ onClose(); app.scope.launch { app.db.books().get(open.id)?.let { app.player.play(it, at) } } }) { Text(tr("Ascultă", "Listen")) }
                OutlinedButton({
                    onClose()
                    app.scope.launch {
                        val book = app.db.books().get(open.id) ?: return@launch
                        app.clip(book, verses.orEmpty().joinToString("\n") + "\n" + passage.label, at, into = from) { message(tr("Pus în caietul cărții.", "Added to the book's notebook.")) }
                    }
                }) { Text(tr("Pune în caiet", "Add to notebook")) }
            }
        }
    }
}

/** Finds a place in the Bible in three touches: book, chapter, verse. */
@Composable
fun BibleSheet(content: BookContent, current: Int, onClose: () -> Unit, onPick: (Position) -> Unit) {
    val here = Bible.placeOf(content, current) ?: (0 to 1)
    var book by rememberSaveable { mutableStateOf<Int?>(null) }
    var chapter by rememberSaveable { mutableStateOf<Int?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val b = book
        val c = chapter
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b != null) IconButton({ if (c != null) chapter = null else book = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Înapoi", "Back")) }
            Text(if (b == null) tr("Alege cartea", "Choose a book") else if (c == null) Bible.names[b] else "${Bible.names[b]} $c", Modifier.padding(horizontal = 12.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
        }
        LazyVerticalGrid(
            GridCells.Adaptive(if (b == null) 108.dp else 56.dp), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fun title(text: String) = item(span = { GridItemSpan(maxLineSpan) }) { Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (b == null) {
                title(tr("Vechiul Testament", "Old Testament"))
                items(Bible.NEW) { i -> Cell(Bible.names[i], i == here.first) { if (Bible.chapters[i] == 1) chapter = 1; book = i } }
                title(tr("Noul Testament", "New Testament"))
                items(66 - Bible.NEW) { n -> (n + Bible.NEW).let { i -> Cell(Bible.names[i], i == here.first) { if (Bible.chapters[i] == 1) chapter = 1; book = i } } }
            } else if (c == null) {
                title(tr("Capitolul", "Chapter"))
                items(Bible.chapters[b]) { i -> Cell("${i + 1}", b == here.first && i + 1 == here.second) { chapter = i + 1 } }
            } else {
                val at = content.bible!![b] + c - 1
                val verses = content.chapters[at].blocks.mapIndexedNotNull { i, block -> block.verse?.let { it to i } }
                item(span = { GridItemSpan(maxLineSpan) }) { Button({ onPick(Position(at)) }, Modifier.fillMaxWidth()) { Text(tr("Tot capitolul", "Whole chapter")) } }
                title(tr("Versetul", "Verse"))
                items(verses.size) { i -> Cell("${verses[i].first}", false) { onPick(Position(at, verses[i].second)) } }
            }
        }
    }
}

@Composable
private fun Cell(text: String, on: Boolean, onClick: () -> Unit) = Surface(
    onClick, shape = MaterialTheme.shapes.small, color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
) { Text(text, Modifier.padding(horizontal = 6.dp, vertical = 13.dp), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
