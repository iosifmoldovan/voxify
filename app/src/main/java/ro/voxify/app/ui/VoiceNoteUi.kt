package ro.voxify.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.VoiceNotes
import ro.voxify.app.player.NowPlaying

/** Says a thought while listening: the book waits, the note keeps its place, and the book goes on. */
@Composable
fun VoiceNoteTool(now: NowPlaying, tool: @Composable (label: String, onClick: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    /** What was being read when the button was touched, and whether the book was playing. */
    var at by remember { mutableStateOf<Pair<NowPlaying, Boolean>?>(null) }
    fun start() { at = now to now.playing; if (now.playing) app.player.pause() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) start() else message("Pentru notițe vocale, permite microfonul în setările telefonului.") }
    tool("Notiță") { if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start() else ask.launch(Manifest.permission.RECORD_AUDIO) }
    at?.let { (place, played) ->
        Recording(onDone = { name ->
            at = null
            if (played) app.player.play()
            app.scope.launch {
                val note = Note(
                    bookId = place.bookId, kind = NoteKind.NOTE, chapter = place.chapter, block = place.segment.block, start = place.segment.start, endBlock = place.segment.block, end = place.segment.end,
                    quote = place.sentence.ifBlank { "${place.chapterTitle}, la ${clock(place.elapsedMs)}" }, createdAt = System.currentTimeMillis(), audio = name,
                )
                message("Notița vocală este salvată.")
                if (!app.library.addSpoken(note)) message("Înregistrarea este salvată, dar telefonul nu a putut scrie textul ei.")
            }
        }, onFailed = { at = null; if (played) app.player.play(); message("Microfonul nu poate fi folosit acum.") }, onCancel = { at = null; if (played) app.player.play() })
    }
}

@Composable
private fun Recording(onDone: (String) -> Unit, onFailed: () -> Unit, onCancel: () -> Unit) {
    val app = LocalContext.current.app
    val voice = app.library.voice
    val view = androidx.compose.ui.platform.LocalView.current
    var job by remember { mutableStateOf<Job?>(null) }
    val stop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val level by voice.level.collectAsStateWithLifecycle()
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    // What was said is kept also when the screen turns or another app comes in front, where the microphone would go silent.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stop.set(true) }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        job = app.scope.launch {
            val name = voice.record { stop.get() }
            if (name != null) onDone(name) else if (stop.get()) onCancel() else onFailed()
        }
        onDispose { stop.set(true); view.keepScreenOn = false }
    }
    AlertDialog(
        onDismissRequest = {}, title = { Text("Spune notița") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size((64 + 56 * level).dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer))
                    Icon(Icons.Rounded.Mic, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
                }
                Text(clock(seconds * 1000L) + if (seconds > VoiceNotes.MOST_SECONDS - 30) " din ${clock(VoiceNotes.MOST_SECONDS * 1000L)}" else "", style = MaterialTheme.typography.titleMedium)
                Text("Textul este scris de serviciul de vorbire al telefonului. Dacă acesta nu știe româna fără internet, înregistrarea este trimisă la el, de obicei la Google.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ stop.set(true) }) { Text("Gata") } }, dismissButton = { TextButton({ job?.cancel(); onCancel() }) { Text("Renunță") } },
    )
}

/** Plays a spoken note, and writes down its words if that has not worked before. */
@Composable
fun SpokenNote(note: Note) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    fun quiet() { player?.release(); player = null }
    DisposableEffect(note.audio) { onDispose { quiet() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({
            if (player != null) quiet()
            else {
                if (app.player.now.value?.playing == true) app.player.pause()
                player = runCatching { MediaPlayer().apply { setDataSource(app.library.voice.file(note.audio).path); setOnCompletionListener { quiet() }; prepare(); start() } }.getOrNull()
                if (player == null) message("Înregistrarea nu mai este pe telefon.")
            }
        }) { Icon(if (player != null) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null); Text(if (player != null) "Oprește" else "Ascultă notița", Modifier.padding(start = 6.dp)) }
        if (note.text.isBlank()) TextButton({
            app.scope.launch {
                val words = app.library.voice.words(note.audio)
                if (words == null) message("Telefonul nu a putut scrie textul. Verifică internetul și încearcă din nou.") else app.db.notes().fill(note.id, words.replaceFirstChar { it.uppercase() }, System.currentTimeMillis())
            }
        }) { Text("Scrie textul") }
    }
}
