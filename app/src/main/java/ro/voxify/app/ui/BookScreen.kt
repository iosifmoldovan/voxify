@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.app.work.TextScan
import ro.voxify.core.BlockKind
import ro.voxify.core.Lang
import ro.voxify.core.Position
import ro.voxify.core.SkipReason

/** Null while the book is opening; a failure when it is missing or unreadable. */
@Composable
fun openedBook(id: String): Result<OpenBook>? {
    val app = LocalContext.current.app
    val revision by app.library.revision.collectAsStateWithLifecycle()
    return produceState<Result<OpenBook>?>(null, id, revision) {
        value = try {
            app.library.open(id)?.let { Result.success(it) } ?: Result.failure(IllegalStateException("missing"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }.value
}

@Composable
fun openBook(id: String): OpenBook? = openedBook(id)?.getOrNull()

@Composable
fun BookScreen(id: String, nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val books = remember(id) { app.library.books }.collectAsStateWithLifecycle(null).value
    val book = books?.firstOrNull { it.id == id }
    if (book == null) {
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { BackButton(nav) }
            if (books != null) Text(tr("Cartea nu mai este în bibliotecă.", "This book is no longer in your library."), Modifier.padding(36.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val open = openBook(id)
    var menu by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var downloading by rememberSaveable { mutableStateOf(false) }
    var planning by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    fun listen(at: Position = book.position) { app.player.play(book, at); nav.navigate("player") { launchSingleTop = true } }

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
        item {
            Row(Modifier.bleed(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                BackButton(nav)
                Row {
                    IconButton({ scope.launch { app.library.setFavorite(id, !book.favorite) } }) {
                        if (book.favorite) Icon(Icons.Rounded.Favorite, tr("Scoate de la favorite", "Remove from favorites"), tint = MaterialTheme.colorScheme.error) else Icon(Icons.Rounded.FavoriteBorder, tr("Adaugă la favorite", "Add to favorites"))
                    }
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Mai multe", "More")) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(tr("Pune în colecții", "Add to collections")) }, { menu = false; sorting = true })
                        DropdownMenuItem({ Text(tr("Editează detaliile", "Edit the details")) }, { menu = false; editing = true })
                        DropdownMenuItem({ Text(if (book.isFinished) tr("Marchează ca necitită", "Mark as unread") else tr("Marchează ca terminată", "Mark as finished")) }, { menu = false; scope.launch { app.library.setFinished(id, !book.isFinished) } })
                        DropdownMenuItem({ Text(tr("Șterge cartea", "Delete the book"), color = MaterialTheme.colorScheme.error) }, { menu = false; deleting = true })
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp)) {
                Cover(book, 124.dp)
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(book.title, style = MaterialTheme.typography.headlineSmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank()) Text(book.author, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        listOfNotNull(formatName(book), count(pagesOf(book.totalChars), tr("pagină", "page"), tr("pagini", "pages")).takeIf { !book.isAudio }, if (book.hasText) duration(minutesOf(book.totalChars)) + (if (book.isAudio) "" else " audio") else tr("scanată", "scanned")).joinToString(" · "),
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            ProgressLine(book.progress)
            Text(
                if (book.isFinished) tr("Terminată pe ${book.finishedAt!!.prettyDate()}", "Finished on ${book.finishedAt!!.prettyDate()}") else tr("${percent(book.progress)} parcurs · încă ${duration(minutesOf(book.totalChars - book.doneChars))}", "${percent(book.progress)} done · ${duration(minutesOf(book.totalChars - book.doneChars))} left"),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ReadListenButtons(book, { nav.reader(id) }, { listen() }, Modifier.padding(top = 16.dp))
            Spacer(Modifier.height(16.dp))
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column {
                    LinkRow(Icons.AutoMirrored.Rounded.EventNote, tr("Plan de citit", "Reading plan"), goalText(book.goal)) { planning = true }
                    if (book.hasText && !book.isAudio) {
                        if (book.picturePages > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ScanRow(id, book.picturePages)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        LinkRow(Icons.Rounded.Search, tr("Caută în carte", "Search in the book"), tr("Un cuvânt, un nume sau o frază", "A word, a name or a phrase")) { searching = true }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        // A voice that works on the phone has nothing to download for each book.
                        if (!settings.readsWithLiana(book.lang)) {
                            DownloadRow(book, open, settings) { downloading = true }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        LinkRow(Icons.Rounded.RecordVoiceOver, tr("Ce sare vocea", "What the voice skips"), tr("Verifică și corectează", "Check and correct")) { nav.navigate("skipped/$id") }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        LinkRow(Icons.Rounded.GraphicEq, tr("Compară vocile", "Compare voices"), tr("Pe un pasaj din această carte", "On a passage from this book")) { nav.navigate("voices?book=$id") { launchSingleTop = true } }
                    } else if (!book.hasText) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ScanRow(id, 0)
                    }
                }
            }
            if (book.hasText) SectionTitle(tr("Capitole", "Chapters"))
        }
        if (book.hasText) itemsIndexed(open?.content?.chapters.orEmpty()) { i, chapter ->
            val here = i == book.chapter && book.isStarted
            Row(Modifier.fillMaxWidth().clickable { if (book.isAudio) listen(Position(i)) else nav.reader(id, Position(i)) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chapter.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (here) FontWeight.Bold else null, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(12.dp))
                Text(open!!.index.chapterLength(i).let { if (it == 0L) tr("sărit", "skipped") else duration(minutesOf(it)) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }

    if (searching && open != null) SearchSheet(open, { searching = false }) { searching = false; nav.reader(id, it.at) }
    if (sorting) CollectionsDialog(id) { sorting = false }
    if (planning) GoalDialog(book) { planning = false }
    if (editing) EditDialog(book, { editing = false }) { t, a, l -> editing = false; scope.launch { app.library.describe(book, t, a, l) } }
    if (downloading && open != null) DownloadDialog(book, open, settings) { downloading = false }
    if (deleting) AlertDialog(
        { deleting = false }, title = { Text(tr("Ștergi „${book.title}”?", "Delete “${book.title}”?")) },
        text = { Text(if (book.isAudio) tr("Se șterg și notițele, și copia înregistrării din aplicație. Fișierul original de pe telefon rămâne neatins.", "Its notes and the app's copy of the recording are deleted too. The original file on your phone is not touched.") else tr("Se șterg și notițele, și înregistrările audio ale acestei cărți. Fișierul original de pe telefon rămâne neatins.", "Its notes and audio recordings are deleted too. The original file on your phone is not touched.")) },
        confirmButton = { TextButton({ deleting = false; app.downloads.cancel(id); TextScan.cancel(app, id); app.player.close(id); nav.popBackStack(); app.scope.launch { app.library.delete(book) } }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = false }) { Text(tr("Renunță", "Cancel")) } },
    )
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, text: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** A scanned book becomes one to listen to once its text is recognised. */
@Composable
private fun ScanRow(id: String, pictures: Int) {
    val app = LocalContext.current.app
    val status by remember(id) { TextScan.status(app, id) }.collectAsStateWithLifecycle(null)
    val s = status
    val text = when {
        s == null -> if (pictures > 0) tr("${count(pictures.toLong(), "pagină este scanată", "pagini sunt scanate")} și vocea le-ar sări", "${count(pictures.toLong(), "page is scanned", "pages are scanned")}, so the voice would skip ${if (pictures == 1) "it" else "them"}") else tr("Ca să o poți și asculta", "So that you can listen to it too")
        s.running -> if (s.pages > 0) tr("Pagina ${s.done} din ${s.pages}. Poți închide aplicația.", "Page ${s.done} of ${s.pages}. You can close the app.") else tr("Începe în curând", "Starting soon")
        s.empty -> tr("Nu am găsit destul text pe pagini", "Not enough text was found on the pages")
        s.failed -> tr("Nu a mers. Atinge ca să încerci din nou.", "That didn't work. Tap to try again.")
        else -> tr("Gata", "Done")
    }
    LinkRow(Icons.Rounded.DocumentScanner, if (s?.running == true) tr("Recunosc textul", "Recognising the text") else tr("Recunoaște textul", "Recognise the text"), text) { if (s?.running != true) TextScan.start(app, id) }
}

@Composable
private fun DownloadRow(book: Book, open: OpenBook?, settings: Settings, onClick: () -> Unit) {
    val app = LocalContext.current.app
    val recorded by app.narrator.recorded.collectAsStateWithLifecycle()
    val status by remember(book.id) { app.downloads.status(book.id) }.collectAsStateWithLifecycle(null)
    val saved by produceState<Int?>(null, open, recorded, settings.voice) {
        value = open?.let { o -> withContext(Dispatchers.Default) { o.content.chapters.indices.count { o.chunks(it).isNotEmpty() && app.narrator.savedShare(o, it, settings.voice) >= 1f } } }
    }
    val text = when {
        !settings.naturalVoice -> tr("Activează vocea naturală în Setări", "Turn on the natural voice in Settings")
        !settings.hasGoogleKey -> tr("Adaugă cheia Google în Setări", "Add your Google key in Settings")
        status?.error != null -> status!!.error!!
        (status?.left ?: 0) > 0 -> (if (status!!.waiting) tr("Aștept conexiunea", "Waiting for a connection") else tr("Se descarcă", "Downloading")) + tr(" · ${count(status!!.left.toLong(), "capitol rămas", "capitole rămase")}", " · ${count(status!!.left.toLong(), "chapter left", "chapters left")}")
        (saved ?: 0) > 0 -> tr("${count(saved!!.toLong(), "capitol", "capitole")} pe telefon", "${count(saved!!.toLong(), "chapter", "chapters")} on this phone")
        else -> tr("Pentru drumuri fără internet", "For trips without internet")
    }
    val finished = open != null && saved != null && saved!! > 0 && saved == open.content.chapters.indices.count { open.index.chapterLength(it) > 0 }
    LinkRow(if (finished) Icons.Rounded.DownloadDone else Icons.Rounded.Download, tr("Descarcă audio", "Download audio"), text, onClick)
}

@Composable
private fun DownloadDialog(book: Book, open: OpenBook, settings: Settings, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val status by remember(book.id) { app.downloads.status(book.id) }.collectAsStateWithLifecycle(null)
    var wifi by rememberSaveable { mutableStateOf(true) }
    val ready = settings.naturalVoice && settings.hasGoogleKey
    val from = book.chapter.coerceIn(open.content.chapters.indices)
    // Counts only what Google has not recorded yet, since that is what uses up the monthly allowance.
    val missing by produceState<Map<Int, Int>?>(null, open, settings.voice) {
        value = withContext(Dispatchers.Default) {
            open.content.chapters.indices.associateWith { c -> open.chunks(c).filter { app.narrator.saved(open, it, settings.voice) == null }.sumOf { it.spoken.length } }.filterValues { it > 0 }
        }
    }
    val rest = missing.orEmpty().filterKeys { it >= from }
    val next = rest.entries.take(3)
    fun start(chapters: List<Int>) { app.narrator.retryNow(); app.downloads.start(book.id, chapters, wifi); onClose() }

    AlertDialog(
        onClose, title = { Text(tr("Descarcă audio", "Download audio")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    !ready -> Text(tr("Descărcarea folosește vocea naturală Google. Adaugă întâi cheia în Setări. Vocea telefonului merge fără internet și fără descărcare.", "Downloads use Google's natural voice. Add your key in Settings first. The phone's voice works without internet and needs no download."))
                    missing == null -> Text(tr("Calculez…", "Working it out…"))
                    rest.isEmpty() -> Text(tr("Tot ce urmează este deja pe telefon.", "Everything ahead is already on this phone."))
                    else -> {
                        Text(tr("${nextChapters(next.size)}: ${characters(next.sumOf { it.value }.toLong())}\nTot restul cărții: ${characters(rest.values.sum().toLong())}", "${nextChapters(next.size)}: ${characters(next.sumOf { it.value }.toLong())}\nThe rest of the book: ${characters(rest.values.sum().toLong())}"))
                        Text(tr("Luna aceasta mai ai ${characters((settings.monthlyLimit - settings.usedThisMonth).coerceAtLeast(0))} până la limita din Setări. Când o atingi, descărcarea se oprește.", "You have ${characters((settings.monthlyLimit - settings.usedThisMonth).coerceAtLeast(0))} left this month before the limit in Settings. The download stops when you reach it."), style = MaterialTheme.typography.bodySmall)
                        SwitchRow(wifi, { wifi = it }) { Text(tr("Doar pe Wi-Fi", "Only on Wi-Fi")) }
                    }
                }
            }
        },
        confirmButton = {
            if (ready && rest.isNotEmpty()) {
                if (rest.size > next.size) TextButton({ start(rest.keys.toList()) }) { Text(tr("Tot restul", "All the rest")) }
                TextButton({ start(next.map { it.key }) }) { Text(nextChapters(next.size)) }
            } else TextButton(onClose) { Text(tr("Închide", "Close")) }
        },
        dismissButton = { if ((status?.left ?: 0) > 0) TextButton({ app.downloads.cancel(book.id); onClose() }) { Text(tr("Oprește", "Stop")) } },
    )
}

@Composable
private fun EditDialog(book: Book, onClose: () -> Unit, onSave: (String, String, Lang) -> Unit) {
    var title by rememberSaveable { mutableStateOf(book.title) }
    var author by rememberSaveable { mutableStateOf(book.author) }
    var lang by rememberSaveable { mutableStateOf(book.lang) }
    AlertDialog(
        onClose, title = { Text(tr("Detaliile cărții", "Book details")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(tr("Titlu", "Title")) })
                OutlinedTextField(author, { author = it }, label = { Text(tr("Autor", "Author")) })
                if (!book.isAudio) Text(tr("Limba în care se citește cu voce", "Language it is read aloud in"), style = MaterialTheme.typography.bodySmall)
                if (!book.isAudio) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lang == Lang.RO, { lang = Lang.RO }, { Text(tr("Română", "Romanian")) })
                    FilterChip(lang == Lang.EN, { lang = Lang.EN }, { Text(tr("Engleză", "English")) })
                }
            }
        },
        confirmButton = { TextButton({ onSave(title, author, lang) }) { Text(tr("Salvează", "Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
}

private fun SkipReason.label() = when (this) {
    SkipReason.PAGE_NUMBER -> tr("Numere de pagină", "Page numbers")
    SkipReason.HEADER_FOOTER -> tr("Antete și subsoluri", "Headers and footers")
    SkipReason.FOOTNOTE -> tr("Note de subsol", "Footnotes")
    SkipReason.TOC -> tr("Cuprins", "Contents")
    SkipReason.BIBLIOGRAPHY -> tr("Bibliografie, note și index", "Bibliography, notes and index")
    SkipReason.FRONT_MATTER -> tr("Pagini editoriale", "Imprint pages")
    SkipReason.TABLE -> tr("Tabele", "Tables")
}

private class SkippedItem(val text: String, val blocks: Map<Int, Set<Int>>, val count: Int, val read: Boolean)

@Composable
fun SkippedScreen(id: String, nav: NavHostController) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val open = openBook(id)
    val groups = remember(open) {
        val rows = ArrayList<Triple<SkipReason?, String, Pair<Int, Int>>>()
        open?.content?.chapters?.forEachIndexed { c, chapter ->
            chapter.blocks.forEachIndexed { b, block ->
                if (block.kind != BlockKind.IMAGE && (block.skip != null || block.readAloud == false)) {
                    val key = if (block.skip == SkipReason.PAGE_NUMBER) tr("Toate numerele", "All the numbers") else block.text.replace(Regex("\\d+"), "").trim().take(60).let { k -> if (block.skip == SkipReason.HEADER_FOOTER) k else "$c.$b" }
                    rows += Triple(block.skip, key, c to b)
                }
            }
        }
        rows.groupBy { it.first }.toSortedMap(compareBy { it?.ordinal ?: -1 }).map { (reason, list) ->
            reason to list.groupBy { it.second }.map { (key, same) ->
                val first = same.first().third
                val block = open!!.content.chapters[first.first].blocks[first.second]
                SkippedItem(if (reason == SkipReason.PAGE_NUMBER) key else block.text, same.groupBy({ it.third.first }, { it.third.second }).mapValues { it.value.toSet() }, same.size, block.isSpoken)
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar({ Text(tr("Ce sare vocea", "What the voice skips")) }, navigationIcon = { BackButton(nav) })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { Text(if (open != null && groups.isEmpty()) tr("Vocea citește tot textul acestei cărți.", "The voice reads all the text of this book.") else tr("Pornește comutatorul la pasajele pe care vrei totuși să le auzi. Ca să sari peste un paragraf anume, ține apăsat pe el în timp ce citești.", "Turn on the passages you still want to hear. To skip a paragraph, press and hold it while reading."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            groups.forEach { (reason, items) ->
                item { SectionTitle(reason?.label() ?: tr("Sărite de tine", "Skipped by you")) }
                items(items.size) { i ->
                    val item = items[i]
                    SwitchRow(item.read, { on -> scope.launch { app.library.setReadAloud(id, item.blocks, if (reason == null) null else if (on) true else null) } }, Modifier.padding(vertical = 8.dp)) {
                        Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (item.count > 1) Text(times(item.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
