package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.DayLog
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.core.ReadingPlan

/** Where one goes on: the book in hand, what is planned for today, and a few shelves to choose from. */
@Composable
fun HomeScreen(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val app = LocalContext.current.app
    val all = app.library.books.collectAsStateWithLifecycle(null).value ?: return
    val days by app.library.days.collectAsStateWithLifecycle(emptyList())
    val import by app.library.import.collectAsStateWithLifecycle()
    val collections by app.library.collections.collectAsStateWithLifecycle(emptyList())
    val inCollections by app.library.collectionBooks.collectAsStateWithLifecycle(emptyList())
    val add = addBooks()
    val current = all.firstOrNull { it.isStarted && !it.isFinished }
    val today = LocalDate.now()
    fun open(book: Book) = nav.navigate("book/${book.id}")

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
        item {
            ScreenTitle(greeting(LocalTime.now().hour), Modifier.padding(start = 20.dp, end = 8.dp)) {
                if (all.isNotEmpty()) FilledTonalIconButton(add) { Icon(Icons.Rounded.Add, tr("Adaugă cărți", "Add books")) }
                IconButton({ nav.navigate("settings") { launchSingleTop = true } }) { Icon(Icons.Rounded.Settings, tr("Setări", "Settings")) }
            }
        }
        import?.let { state -> item { Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) { ImportCard(state) } } }
        if (all.isEmpty()) {
            if (import == null) item { FirstBook(add) }
            return@LazyColumn
        }
        if (current != null) item {
            Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                ContinueCard(current, { open(current) }, { nav.reader(current.id) }) { app.player.play(current); nav.navigate("player") { launchSingleTop = true } }
            }
        }
        if (settings.naturalVoice && !settings.hasGoogleKey && all.any { it.hasText && !it.isAudio }) item {
            VoiceCard({ nav.navigate("settings/voice") { launchSingleTop = true } }) { app.scope.launch { app.settings.update { it.copy(naturalVoice = false) } } }
        }
        val planned = all.filter { it.goal != null && !it.isFinished }
        if (planned.isNotEmpty()) item { TodayStrip(planned, days, today) { nav.navigate("plan") { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } } }

        val reading = all.filter { it.isStarted && !it.isFinished && it.id != current?.id }
        if (reading.isNotEmpty()) item { BookRow(tr("Continuă și cu", "Also continue with"), reading.take(12), ::open) }
        val fresh = all.filter { !it.isStarted && !it.isFinished }.sortedByDescending { it.addedAt }
        if (fresh.isNotEmpty()) item { BookRow(if (current == null) tr("Alege prima carte", "Choose your first book") else tr("Adăugate recent", "Recently added"), fresh.take(12), ::open) }
        val favorites = all.filter { it.favorite }
        if (favorites.isNotEmpty()) item { BookRow(tr("Favorite", "Favorites"), favorites.take(12), ::open) }
        // Only the categories in use lately; all of them are in the library.
        val shelves = collections.map { c -> inCollections.filter { it.collectionId == c.id }.map { it.bookId }.toSet().let { inside -> c to all.filter { it.id in inside } } }
        shelves.filter { it.second.isNotEmpty() }.sortedByDescending { (_, books) -> books.maxOf { it.openedAt ?: 0 } }.take(3).forEach { (c, books) -> item(key = "c${c.id}") { BookRow(c.name, books.take(12), ::open) } }
    }
}

fun greeting(hour: Int): String = when (hour) {
    in 5..10 -> tr("Bună dimineața", "Good morning")
    in 11..17 -> tr("Bună ziua", "Good afternoon")
    else -> tr("Bună seara", "Good evening")
}

@Composable
private fun VoiceCard(onSettings: () -> Unit, onPhone: () -> Unit) = Card(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
    Text(tr("Vrei o voce ca de audiobook?", "Want an audiobook voice?"), style = MaterialTheme.typography.titleMedium)
    Text(tr("Vocile HD sunt gratuite și citesc în română și engleză fără internet, după o descărcare. Vocile Google cer o cheie. Până alegi, citește vocea telefonului.", "The HD voices are free and read Romanian and English without internet, after a download. The Google voices need a key. Until you choose, the phone's voice reads."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onSettings) { Text(tr("Alege vocea", "Choose a voice")) }
        TextButton(onPhone) { Text(tr("Nu, mulțumesc", "No, thanks")) }
    }
}

@Composable
private fun TodayStrip(planned: List<Book>, days: List<DayLog>, today: LocalDate, onOpen: () -> Unit) {
    val plans = planned.map { b -> ReadingPlan.today(b.goal!!, b.totalChars, b.doneChars, days.filter { it.bookId == b.id && it.day == today.toEpochDay() }.sumOf { it.total }, today) }
    val target = plans.sumOf { it.targetChars }
    val done = plans.sumOf { minOf(it.doneChars, it.targetChars) }
    Surface(onOpen, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (done >= target) tr("Planul de azi e gata", "Today's plan is done") else tr("Azi: ${minutesOf(done)} din ${count(minutesOf(target), "minut", "minute")}", "Today: ${minutesOf(done)} of ${count(minutesOf(target), "minute", "minutes")}"), style = MaterialTheme.typography.titleSmall)
                ProgressLine(if (target <= 0) 1f else done.toFloat() / target, height = 7.dp)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, tr("Deschide planul", "Open the plan"), Modifier.padding(start = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
