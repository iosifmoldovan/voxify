@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.MarkStyle
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.PageTurn
import ro.voxify.app.data.Paper
import ro.voxify.app.data.ReaderFont
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.core.Position
import ro.voxify.core.BookSearch
import ro.voxify.core.Found

/** The bar at the top of the text and of the original pages. */
@Composable
fun ReaderBar(nav: NavHostController, content: @Composable RowScope.() -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    Row(Modifier.fillMaxWidth().windowInsetsPadding(safe(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(nav)
        content()
    }
}

/** Stands in for the book while it opens, or says why it cannot. There is always a way back. */
@Composable
fun ReaderWait(nav: NavHostController, problem: String?, action: @Composable () -> Unit = {}) = Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    SystemBars(MaterialTheme.colorScheme.background.luminance() > 0.5f)
    ReaderBar(nav) {}
    // Most books open at once; a spinner that only flashes would look like a fault.
    val slow by produceState(false) { delay(400); value = true }
    Column(Modifier.fillMaxSize().padding(36.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (problem != null) { Text(problem, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge); action() }
        else if (slow) { CircularProgressIndicator(); Text(tr("Deschid cartea…", "Opening the book…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

class SelectionActions(
    val onClose: () -> Unit, val onColor: (Int, MarkStyle) -> Unit, val onNote: () -> Unit, val onClip: () -> Unit, val onCorrect: (() -> Unit)?, val onCopy: () -> Unit, val onListen: () -> Unit, val onSilence: (() -> Unit)?, val onMeaning: () -> Unit,
    /** Explains the passage with the reader's AI; null when none is chosen. */
    val onExplain: (() -> Unit)? = null,
)

@Composable
fun SelectionBar(settings: Settings, silenced: Boolean, actions: SelectionActions) {
    val app = LocalContext.current.app
    val style = MarkStyle.entries.getOrElse(settings.lastMark) { MarkStyle.MARKER }
    fun keep(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(safe(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                highlightColors.indices.forEach { i -> ColorButton(i, tr("Subliniază: ${settings.colorName(i)}", "Highlight: ${settings.colorName(i)}")) { keep { it.copy(lastColor = i) }; actions.onColor(i, style) } }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                MarkStyle.entries.forEach { m -> StyleButton(m, m == style) { keep { it.copy(lastMark = m.ordinal) } } }
                Spacer(Modifier.width(8.dp))
                IconButton(actions.onMeaning) { Icon(Icons.Rounded.Translate, tr("Definiție și traducere", "Definition and translation")) }
                actions.onExplain?.let { IconButton(it) { Icon(Icons.Rounded.AutoAwesome, tr("Explică pasajul", "Explain the passage")) } }
                IconButton(actions.onNote) { Icon(Icons.Rounded.EditNote, tr("Scrie o notiță", "Write a note")) }
                IconButton(actions.onClip) { Icon(Icons.Rounded.Draw, tr("Pune în caiet", "Add to notebook")) }
                IconButton(actions.onCopy) { Icon(Icons.Rounded.ContentCopy, tr("Copiază", "Copy")) }
                IconButton(actions.onListen) { Icon(Icons.Rounded.Headphones, tr("Ascultă de aici", "Listen from here")) }
                actions.onSilence?.let { IconButton(it) { Icon(if (silenced) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VoiceOverOff, if (silenced) tr("Citește cu voce", "Read aloud") else tr("Sari la ascultare", "Skip when listening")) } }
                actions.onCorrect?.let { IconButton(it) { Icon(Icons.Rounded.Spellcheck, tr("Corectează textul", "Correct the text")) } }
                IconButton(actions.onClose) { Icon(Icons.Rounded.Close, tr("Închide selecția", "Close the selection")) }
            }
        }
    }
}

@Composable
fun StyleButton(style: MarkStyle, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).clickable(role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = style.label(); selected = on },
    contentAlignment = Alignment.Center,
) {
    Text(
        "A", Modifier.background(if (style == MarkStyle.MARKER) highlightColors[0].copy(alpha = 0.55f) else Color.Transparent).padding(horizontal = 5.dp), fontWeight = FontWeight.SemiBold,
        textDecoration = when (style) { MarkStyle.MARKER -> null; MarkStyle.UNDERLINE -> TextDecoration.Underline; MarkStyle.STRIKE -> TextDecoration.LineThrough },
    )
}

@Composable
private fun ColorButton(index: Int, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(highlightColors[index]))
    }

@Composable
fun ChapterSheet(open: OpenBook, current: Int, onClose: () -> Unit, onPick: (Position) -> Unit) = if (open.content.bible != null) BibleSheet(open.content, current, onClose, onPick) else ModalBottomSheet(onClose) {
    LazyColumn(state = rememberLazyListState((current - 2).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(open.content.chapters) { i, c ->
            Row(Modifier.fillMaxWidth().clickable { onPick(Position(i)) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                Text(c.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (i == current) FontWeight.Bold else null, color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(open.index.chapterLength(i).let { if (it == 0L) tr("sărit", "skipped") else duration(minutesOf(it)) }, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Mostly for scanned books, where a letter is sometimes taken for another. */
@Composable
fun CorrectionDialog(text: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var corrected by rememberSaveable(text) { mutableStateOf(text) }
    AlertDialog(
        onClose, title = { Text(tr("Corectează textul", "Correct the text")) },
        text = { OutlinedTextField(corrected, { corrected = it }, Modifier.fillMaxWidth().heightIn(max = 360.dp), textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata)) },
        confirmButton = { TextButton({ onSave(corrected) }, enabled = corrected.isNotBlank() && corrected.trim() != text) { Text(tr("Salvează", "Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
}

@Composable
fun SearchSheet(open: OpenBook, onClose: () -> Unit, onPick: (Found) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // Null while searching, so that "nothing found" is not shown too early.
    val results by produceState<List<Found>?>(emptyList(), open, query) {
        value = null
        delay(250)
        value = withContext(Dispatchers.Default) { BookSearch.find(open.content, query) }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).focusRequester(focus), singleLine = true, shape = MaterialTheme.shapes.medium,
                placeholder = { Text(tr("Caută în carte", "Search in the book")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, tr("Șterge căutarea", "Clear the search")) } },
            )
            val list = results
            Text(
                when {
                    query.trim().length < 2 -> tr("Scrie cel puțin două litere. Diacriticele nu contează.", "Type at least two letters. Accents don't matter.")
                    list == null -> tr("Caut…", "Searching…")
                    list.isEmpty() -> tr("Nu am găsit „${query.trim()}”.", "“${query.trim()}” was not found.")
                    list.size == BookSearch.LIMIT -> tr("Primele ${BookSearch.LIMIT} de rezultate", "The first ${BookSearch.LIMIT} results")
                    else -> count(list.size.toLong(), tr("rezultat", "result"), tr("rezultate", "results"))
                },
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(list.orEmpty()) { hit ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(hit) }.padding(horizontal = 24.dp, vertical = 12.dp)) {
                        Text(open.content.chapters[hit.at.chapter].title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildAnnotatedString {
                                append(hit.snippet)
                                addStyle(SpanStyle(fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.tertiaryContainer, color = MaterialTheme.colorScheme.onTertiaryContainer), hit.hit.first, hit.hit.last + 1)
                            },
                            Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata),
                        )
                    }
                }
            }
        }
    }
}

private val fonts get() = listOf(ReaderFont.LITERATA to "Literata", ReaderFont.ATKINSON to "Atkinson", ReaderFont.SYSTEM to tr("Sistem", "System"))
private val papers get() = listOf(Paper.AUTO to tr("Automat", "Automatic"), Paper.WHITE to tr("Albă", "White"), Paper.SEPIA to "Sepia", Paper.NIGHT to tr("Noapte", "Night"))

@Composable
fun TextSheet(settings: Settings, pages: Boolean, onClose: () -> Unit) {
    val app = LocalContext.current.app
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pages) {
                Text(tr("Paginile", "Pages"), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(settings.pdfTurn == PageTurn.PAGES, { set { it.copy(pdfTurn = PageTurn.PAGES) } }, { Text(tr("Răsfoire", "Turn pages")) })
                    FilterChip(settings.pdfTurn == PageTurn.SCROLL, { set { it.copy(pdfTurn = PageTurn.SCROLL) } }, { Text(tr("Derulare", "Scroll")) })
                }
                Text(tr("Hârtie", "Paper"), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    papers.drop(1).forEach { (p, label) -> FilterChip(settings.paper == p || (p == Paper.WHITE && settings.paper == Paper.AUTO), { set { it.copy(paper = p) } }, { Text(label) }) }
                }
                SwitchRow(settings.trimPages, { on -> set { it.copy(trimPages = on) } }) {
                    Text(tr("Taie marginile albe", "Trim the white margins"))
                    Text(tr("Textul paginii se vede mai mare.", "The text of the page looks larger."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }
            Text(tr("Paginile", "Pages"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(settings.turn == PageTurn.SCROLL, { set { it.copy(turn = PageTurn.SCROLL) } }, { Text(tr("Derulare", "Scroll")) })
                FilterChip(settings.turn == PageTurn.PAGES, { set { it.copy(turn = PageTurn.PAGES) } }, { Text(tr("Răsfoire", "Turn pages")) })
            }
            Text(tr("Mărimea textului", "Text size"), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A", fontSize = 14.sp)
                StepSlider(tr("Mărimea textului", "Text size"), settings.textSize.toFloat(), 14f..34f, 19, Modifier.weight(1f).padding(horizontal = 12.dp)) { v -> set { it.copy(textSize = v.roundToInt()) } }
                Text("A", fontSize = 26.sp)
            }
            Text(tr("Spațiul dintre rânduri", "Line spacing"), style = MaterialTheme.typography.titleSmall)
            StepSlider(tr("Spațiul dintre rânduri", "Line spacing"), settings.lineSpacing, 1.25f..2.05f, 7) { v -> set { it.copy(lineSpacing = v) } }
            Text("Font", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fonts.forEach { (f, label) -> FilterChip(settings.font == f, { set { it.copy(font = f) } }, { Text(label, fontFamily = f.family()) }) }
            }
            Text(tr("Hârtie", "Paper"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                papers.forEach { (p, label) -> FilterChip(settings.paper == p, { set { it.copy(paper = p) } }, { Text(label) }) }
            }
        }
    }
}

/** The less used buttons of a bar, behind one, where all of them would leave no room for the title. */
@Composable
fun MoreMenu(vararg items: Pair<String, () -> Unit>) = Box {
    var shown by remember { mutableStateOf(false) }
    IconButton({ shown = true }) { Icon(Icons.Rounded.MoreVert, tr("Mai multe", "More")) }
    androidx.compose.material3.DropdownMenu(shown, { shown = false }) {
        items.forEach { (label, action) -> androidx.compose.material3.DropdownMenuItem({ Text(label) }, { shown = false; action() }) }
    }
}
