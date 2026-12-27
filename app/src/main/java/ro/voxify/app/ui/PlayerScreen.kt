@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.material.icons.rounded.DirectionsCar
import ro.voxify.app.VoxifyApp
import ro.voxify.app.Texts
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.Settings
import ro.voxify.app.player.NowPlaying
import ro.voxify.app.player.SleepTimer
import ro.voxify.app.tr
import ro.voxify.core.Lang

val speeds = listOf(0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f)
fun speedLabel(s: Float) = "%.2f".format(s).trimEnd('0').trimEnd('.', ',').replace(',', '.').let { if (Texts.english) it else it.replace('.', ',') } + "×"

@Composable
fun PlayerScreen(nav: NavHostController, settings: Settings) {
    val app = LocalContext.current.app
    val now = app.player.now.collectAsStateWithLifecycle().value
    val problem by app.narrator.problem.collectAsStateWithLifecycle()
    val hdProblem by app.narrator.hdProblem.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var car by rememberSaveable { mutableStateOf(false) }
    val message = LocalMessage.current
    var failed by remember { mutableStateOf(false) }
    val books by app.library.books.collectAsStateWithLifecycle(null)
    val book = books?.firstOrNull { it.id == now?.bookId }
    val bornIn = rememberSaveable { Process.getStartElapsedRealtime() }
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SystemBars(light)

    LaunchedEffect(Unit) {
        if (bornIn != Process.getStartElapsedRealtime() && app.player.now.value == null) failed = !app.player.reopenLast()
    }
    LaunchedEffect(now == null, failed) {
        if (now != null || failed) return@LaunchedEffect
        delay(10_000)
        if (app.player.now.value == null) failed = true
    }

    val page = MaterialTheme.colorScheme.background
    val glow = lerp(page, coverColor(book) ?: page, if (light) 0.28f else 0.5f)
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.62f to page)).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        PlayerBar(nav, now?.title.orEmpty(), now?.author.orEmpty(), now != null, { car = true }) { sheet = "chapters" }
        when {
            now != null -> PlayerBody(now, book, settings, problem?.message ?: hdProblem, onSheet = { sheet = it }, onRead = dropUnlessResumed { nav.popBackStack(); nav.reader(now.bookId) })
            failed -> Box(Modifier.weight(1f).padding(36.dp), contentAlignment = Alignment.Center) {
                Text(tr("Nu am putut pregăti cartea. Închide și încearcă din nou.", "The book couldn't be prepared. Close and try again."), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(tr("Pregătesc cartea…", "Preparing the book…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }

    if (now != null && car) CarMode(now, book, settings.skipSeconds, { message(app.mark(now)) }) { car = false }
    if (now != null) when (sheet) {
        "chapters" -> openBook(now.bookId)?.let { ChapterSheet(it, now.chapter, { sheet = null }) { at -> sheet = null; if (at.block == 0) app.player.goToChapter(at.chapter) else app.scope.launch { app.db.books().get(now.bookId)?.let { app.player.play(it, at) } } } }
        "speed" -> Choices(
            tr("Viteza acestei cărți", "Speed of this book"), speeds.map { it to speedLabel(it) }, now.speed, { sheet = null },
            footer = {
                if (now.recorded) {
                    SwitchRow(settings.louder, { on -> app.scope.launch { app.settings.update { it.copy(louder = on) } } }, Modifier.padding(top = 8.dp)) { Text(tr("Volum mai mare", "Louder")) }
                    SwitchRow(settings.shortPauses, { on -> app.scope.launch { app.settings.update { it.copy(shortPauses = on) } } }) { Text(tr("Scurtează pauzele naratorului", "Shorten the narrator's pauses")) }
                }
                if (now.speed != settings.speed) TextButton({ sheet = null; app.scope.launch { app.settings.update { it.copy(speed = now.speed) }; app.player.setSpeed(null) } }) { Text(tr("Folosește ${speedLabel(now.speed)} la toate cărțile", "Use ${speedLabel(now.speed)} for all books")) }
            },
        ) { v -> app.player.setSpeed(v.takeIf { it != settings.speed }) }
        "voice" -> VoiceSheet(book?.lang ?: Lang.RO, settings, { sheet = null }) { sheet = null; nav.navigate("settings/voice") { launchSingleTop = true } }
        "sleep" -> {
            val sleep by app.player.sleep.collectAsStateWithLifecycle()
            Choices(
                tr("Oprește după", "Stop after"), listOf(null to tr("Niciodată", "Never"), 10 to "10 min", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to tr("1 oră", "1 hour"), -1 to tr("La finalul capitolului", "At the end of the chapter")),
                when (sleep) { null -> null; SleepTimer.EndOfChapter -> -1; else -> 0 }, { sheet = null },
            ) { m -> app.player.setSleep(when (m) { null -> null; -1 -> SleepTimer.EndOfChapter; else -> SleepTimer.At(SystemClock.elapsedRealtime() + m * 60_000L) }) }
        }
    }
}

/** Keeps the place being heard. Returns what to tell the listener. */
private fun VoxifyApp.mark(now: NowPlaying): String {
    scope.launch { library.addNote(Note(bookId = now.bookId, kind = NoteKind.BOOKMARK, chapter = now.chapter, block = now.segment.block, start = now.segment.start, endBlock = now.segment.block, end = now.segment.end, quote = now.sentence.ifBlank { tr("${now.chapterTitle}, la ${clock(now.elapsedMs)}", "${now.chapterTitle}, at ${clock(now.elapsedMs)}") }, createdAt = System.currentTimeMillis())) }
    return if (now.recorded) tr("Am pus un semn aici. Îl găsești în Notițe.", "Marked. You'll find it in Notes.") else tr("Am salvat fraza în Notițe.", "The sentence is saved in Notes.")
}

@Composable
private fun PlayerBar(nav: NavHostController, title: String, author: String, chapters: Boolean, onCar: () -> Unit, onChapters: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(nav, Icons.Rounded.KeyboardArrowDown, tr("Închide", "Close"))
        IconButton(onCar, enabled = chapters) { Icon(Icons.Rounded.DirectionsCar, tr("Mod mașină", "Car mode")) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onChapters, enabled = chapters) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, tr("Capitole", "Chapters")) }
    }

@Composable
private fun PlayerBody(now: NowPlaying, book: Book?, settings: Settings, problem: String?, onSheet: (String) -> Unit, onRead: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight && maxHeight < 480.dp
        if (wide) Row(Modifier.fillMaxSize()) {
            CoverOrText(now, book, Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                PlayerControls(now, book, settings, problem, onSheet, onRead, Modifier.verticalScroll(rememberScrollState()), compact = true)
            }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            CoverOrText(now, book, Modifier.weight(1f).fillMaxWidth())
            PlayerControls(now, book, settings, problem, onSheet, onRead, Modifier.widthIn(max = 640.dp))
        }
    }
}

@Composable
private fun PlayerCover(book: Book, width: Dp) = Cover(book, width, Modifier.shadow(18.dp, RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)))

/** The mean colour of the cover, for the light behind it. */
@Composable
private fun coverColor(book: Book?): Color? {
    val library = LocalContext.current.app.library
    return produceState(book?.let(::toneOf), book?.id) {
        val file = book?.let(library::cover)
        value = if (file == null) book?.let(::toneOf) else withContext(Dispatchers.IO) {
            runCatching {
                val small = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 16 })
                Color(Bitmap.createScaledBitmap(small, 1, 1, true).getPixel(0, 0))
            }.getOrNull()
        } ?: book.let(::toneOf)
    }.value
}

/** The cover, as on any audiobook; a touch turns it into the sentence being read, and back. */
@Composable
private fun CoverOrText(now: NowPlaying, book: Book?, modifier: Modifier) {
    var asText by rememberSaveable { mutableStateOf(false) }
    if (now.recorded) {
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) { if (book != null) PlayerCover(book, minOf(maxWidth * 0.66f, maxHeight * 0.61f, 300.dp)) }
        return
    }
    val label = if (asText) tr("Arată coperta", "Show the cover") else tr("Arată textul care se citește", "Show the text being read")
    BoxWithConstraints(modifier.clickable(onClickLabel = label) { asText = !asText }, contentAlignment = Alignment.Center) {
        if (asText || book == null) Sentence(now, Modifier.fillMaxSize())
        else PlayerCover(book, minOf(maxWidth * 0.66f, maxHeight * 0.61f, 300.dp))
        Icon(
            if (asText) Icons.Rounded.Image else Icons.AutoMirrored.Rounded.Notes, null,
            Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)).padding(9.dp).size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Sentence(now: NowPlaying, modifier: Modifier) =
    Box(modifier.widthIn(max = 640.dp).padding(horizontal = 28.dp), contentAlignment = Alignment.CenterStart) {
        Text(now.sentence, Modifier.verticalScroll(rememberScrollState()), fontFamily = Literata, fontSize = if (now.sentence.length < 130) 28.sp else if (now.sentence.length < 260) 23.sp else 19.sp, lineHeight = if (now.sentence.length < 130) 40.sp else if (now.sentence.length < 260) 34.sp else 28.sp)
    }

@Composable
private fun PlayerControls(now: NowPlaying, book: Book?, settings: Settings, problem: String?, onSheet: (String) -> Unit, onRead: () -> Unit, modifier: Modifier, /** For a phone on its side, where everything has to fit in half the height. */ compact: Boolean = false) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val sleep by app.player.sleep.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val ear = MaterialTheme.colorScheme.tertiary
    val progress = dragging ?: if (now.chapterMs == 0L) 0f else (now.elapsedMs.toFloat() / now.chapterMs).coerceIn(0f, 1f)
    Column(modifier.padding(horizontal = 20.dp)) {
        val notice = now.error ?: problem.takeIf { !now.recorded } ?: tr("Atinge aici ca să alegi o voce mai naturală, gratuită și fără internet.", "Tap here to choose a more natural voice, free and offline.").takeIf { settings.naturalVoice && !settings.hasGoogleKey && !now.natural }.takeIf { !now.recorded }
        if (notice != null) Surface({ onSheet("voice") }, Modifier.fillMaxWidth().padding(bottom = 14.dp), enabled = !now.recorded, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(notice, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (now.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SleepCard(now)
        BackCard(now)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(now.chapterTitle, style = MaterialTheme.typography.titleMedium, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        tr("${now.chapter + 1} din ${now.chapterCount}", "${now.chapter + 1} of ${now.chapterCount}").takeIf { now.chapterCount > 1 },
                        book?.let { tr("încă ${duration(minutesOf(((it.totalChars - it.doneChars).coerceAtLeast(0) / now.speed).toLong()))} din carte", "${duration(minutesOf(((it.totalChars - it.doneChars).coerceAtLeast(0) / now.speed).toLong()))} left in the book") },
                    ).joinToString(" · "),
                    Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!now.recorded) VoicePill(voiceName(settings, book?.lang ?: Lang.RO, now.natural)) { onSheet("voice") }
        }
        StepSlider(
            tr("Poziția în capitol", "Position in the chapter"), progress, 0f..1f, 0,
            colors = SliderDefaults.colors(thumbColor = ear, activeTrackColor = ear, inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant),
            onFinished = { dragging?.let { app.player.seekInChapter((it * now.chapterMs).toLong()) }; dragging = null },
        ) { dragging = it }
        Row {
            val shown = dragging?.let { (it * now.chapterMs).toLong() } ?: now.elapsedMs
            Text(clock(shown), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("−" + clock(((now.chapterMs - shown).coerceAtLeast(0) / now.speed).toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ app.player.goToChapter(if (now.elapsedMs > 4000 || now.chapter == 0) now.chapter else now.chapter - 1) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.SkipPrevious, tr("Capitolul anterior", "Previous chapter"), Modifier.size(30.dp)) }
            SkipButton(Icons.Rounded.FastRewind, tr("Înapoi", "Back"), settings.skipSeconds) { app.player.jump(-app.player.skipMs) }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) { PlayButton(now, app.player::toggle, Modifier.size(if (compact) 64.dp else 88.dp), if (compact) 36 else 48) }
            SkipButton(Icons.Rounded.FastForward, tr("Înainte", "Forward"), settings.skipSeconds) { app.player.jump(app.player.skipMs) }
            IconButton({ app.player.goToChapter(now.chapter + 1) }, Modifier.size(48.dp), enabled = now.chapter < now.chapterCount - 1) { Icon(Icons.Rounded.SkipNext, tr("Capitolul următor", "Next chapter"), Modifier.size(30.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Tool(Icons.Rounded.Speed, speedLabel(now.speed), active = now.speed != settings.speed, description = tr("Viteza ${speedLabel(now.speed)}", "Speed ${speedLabel(now.speed)}")) { onSheet("speed") }
            Tool(Icons.Rounded.Bedtime, when (val s = sleep) { null -> tr("Somn", "Sleep"); is SleepTimer.At -> "${((s.elapsedRealtime - SystemClock.elapsedRealtime()) / 60_000 + 1).coerceAtLeast(1)} min"; SleepTimer.EndOfChapter -> tr("Capitol", "Chapter") }, active = sleep != null) { onSheet("sleep") }
            Tool(Icons.Rounded.BookmarkAdd, tr("Semn", "Mark")) {
                message(app.mark(now))
            }
            if (!now.recorded) Tool(Icons.AutoMirrored.Rounded.MenuBook, tr("Citește", "Read"), onClick = onRead)
        }
    }
}

/** Who is reading, and the way to choose somebody else. */
@Composable
private fun VoicePill(name: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.padding(start = 12.dp).semantics { contentDescription = tr("Vocea: $name. Atinge ca să o schimbi.", "Voice: $name. Tap to change it.") }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.RecordVoiceOver, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(name, Modifier.padding(start = 8.dp).widthIn(max = 120.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

/** After a jump: the way back to where the listener was. */
@Composable
private fun BackCard(now: NowPlaying) {
    val player = LocalContext.current.app.player
    if (player.cameFrom.collectAsStateWithLifecycle().value?.bookId != now.bookId) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(player::goBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(end = 12.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Înapoi unde eram", "Back to where I was"))
        }
        Spacer(Modifier.weight(1f))
        IconButton({ player.cameFrom.value = null }) { Icon(Icons.Rounded.Close, tr("Rămân aici", "Stay here"), Modifier.size(20.dp)) }
    }
}

/** While the timer runs: how to get more time. After it has run out: how to get back to what was last heard awake. */
@Composable
private fun SleepCard(now: NowPlaying) {
    val player = LocalContext.current.app.player
    val sleep by player.sleep.collectAsStateWithLifecycle()
    val slept = player.slept.collectAsStateWithLifecycle().value?.takeIf { it.bookId == now.bookId }
    val timer = sleep as? SleepTimer.At
    if (timer == null && slept == null) return
    Surface(Modifier.fillMaxWidth().padding(bottom = 14.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (timer != null) Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Mă opresc în ${count(((timer.elapsedRealtime - SystemClock.elapsedRealtime()) / 60_000 + 1).coerceAtLeast(1), "minut", "minute")}", "Stopping in ${count(((timer.elapsedRealtime - SystemClock.elapsedRealtime()) / 60_000 + 1).coerceAtLeast(1), "minute", "minutes")}"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton({ player.moreSleep(10) }) { Text(tr("Încă 10 minute", "10 more minutes")) }
        } else if (slept != null) Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Ai adormit ascultând?", "Did you fall asleep listening?"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton({ player.slept.value = null }) { Icon(Icons.Rounded.Close, tr("Nu, continui de aici", "No, continue from here")) }
            }
            Row {
                TextButton({ player.slept.value = null; player.jump(-5 * 60_000L) }) { Text(tr("5 minute înapoi", "5 minutes back")) }
                TextButton({ player.slept.value = null; player.goTo(slept.from) }) { Text(tr("De la pornirea temporizatorului", "From when the timer was set")) }
            }
        }
    }
}

@Composable
private fun SkipButton(icon: ImageVector, label: String, seconds: Int, onClick: () -> Unit) = Column(
    Modifier.clip(CircleShape).clickable(onClickLabel = label, onClick = onClick).size(68.dp).semantics(mergeDescendants = true) { contentDescription = tr("$label $seconds secunde", "$label $seconds seconds") },
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) { Icon(icon, null, Modifier.size(34.dp)); Text("$seconds s", style = MaterialTheme.typography.labelMedium) }

@Composable
private fun RowScope.Tool(icon: ImageVector, label: String, active: Boolean = false, description: String = label, onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = description },
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val color = if (active) MaterialTheme.colorScheme.tertiary else LocalContentColor.current
    Icon(icon, null, tint = color); Spacer(Modifier.height(4.dp)); Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(title: String, options: List<Pair<T, String>>, current: T, onClose: () -> Unit, footer: @Composable () -> Unit = {}, onPick: (T) -> Unit) = ModalBottomSheet(onClose) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 36.dp).verticalScroll(rememberScrollState())) {
        Text(title, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleLarge)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { (value, label) -> FilterChip(value == current, { onPick(value); onClose() }, { Text(label, Modifier.padding(vertical = 10.dp)) }) }
        }
        footer()
    }
}
