@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.ModelStatus
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.Speaker
import ro.voxify.app.voice.naturalVoices
import ro.voxify.core.Lang
import ro.voxify.core.Position
import ro.voxify.core.Sentences

private class Passage(val text: String, val lang: Lang)

/** A few whole sentences from where reading stopped: enough to judge a voice, not enough to cost much. */
fun passageToTry(open: OpenBook, at: Position, max: Int = 320): String? {
    val after = open.content.chapters.indices.drop(at.chapter.coerceAtLeast(0)).asSequence().flatMap { open.chunks(it) }.dropWhile { it.segments.last().let { s -> Position(it.chapter, s.block, s.end) } <= at }
    val spoken = after.take(20).firstOrNull { it.spoken.length >= 120 }?.spoken ?: return null
    var end = 0
    for (sentence in Sentences.split(spoken)) if (end == 0 || sentence.last < max) end = sentence.last + 1 else break
    return spoken.take(end)
}

/** The same passage in every voice, one tap apart. */
@Composable
fun VoicesScreen(bookId: String?, nav: NavHostController, settings: Settings) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    val sound = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    var playing by remember { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val hd = HdVoice.entries.associateWith { hdStatus(it) }
    val passage by produceState<Passage?>(null, bookId) {
        val book = (if (bookId != null) app.db.books().get(bookId) else app.db.books().lastOpened())?.takeIf { it.hasText }
        val open = book?.let { b -> try { app.library.open(b.id) } catch (_: IOException) { null } }
        val text = open?.let { o -> withContext(Dispatchers.Default) { passageToTry(o, book.position) } }
        value = if (text != null) Passage(text, open!!.content.lang) else Passage(app.narrator.sampleText(Lang.RO), Lang.RO)
    }

    fun stop() {
        job?.cancel()
        sound.reset()
        playing = null
        preparing = null
    }
    fun play(id: String, voice: String?) {
        val p = passage ?: return
        val again = playing == id
        stop()
        if (again) return
        app.player.pause()
        preparing = id
        job = scope.launch {
            try {
                val file = app.narrator.preview(p.text, p.lang, voice)
                sound.setDataSource(file.path)
                sound.setOnCompletionListener { playing = null }
                sound.prepare()
                sound.start()
                preparing = null
                playing = id
            } catch (e: IOException) {
                preparing = null
                message((e as? CloudException)?.problem?.message?.substringBefore(tr(" Citesc", " Using")) ?: e.message ?: tr("Vocea nu răspunde. Încearcă din nou.", "The voice isn't responding. Try again."))
            }
        }
    }

    Scaffold(topBar = { TopAppBar({ Text(tr("Compară vocile", "Compare voices")) }, navigationIcon = { BackButton(nav) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item {
                val p = passage
                if (p != null) {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Text(p.text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata))
                    }
                    Text(
                        if (!settings.hasGoogleKey) tr("Atinge play ca să auzi pasajul și alege vocea care îți place.", "Tap play to hear the passage and choose the voice you like.")
                        else tr("Atinge play ca să auzi pasajul și alege vocea care îți place. Prima ascultare a fiecărei voci Google consumă ${characters(p.text.length.toLong())} din limita lunară.", "Tap play to hear the passage and choose the voice you like. The first listen of each Google voice uses ${characters(p.text.length.toLong())} of the monthly limit."),
                        Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                VoiceRow(tr("Vocea telefonului", "Phone voice"), !(settings.naturalVoice && settings.hasGoogleKey) && !settings.readsHd, playing == PHONE, preparing == PHONE, { play(PHONE, null) }) {
                    app.scope.launch { app.settings.update { it.copy(naturalVoice = false, hdVoices = false) } }
                }
            }
            val voice = passage?.let { HdVoice.of(it.lang) }
            if (voice != null && hd[voice] != ModelStatus.Ready) item {
                Column(Modifier.padding(vertical = 14.dp)) { HdVoicePanel(voice, hd[voice], settings, null) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            } else if (voice == HdVoice.LIANA) item {
                VoiceRow("${voice.label} · " + tr("femeie", "woman"), settings.readsHd, playing == Narrator.HD, preparing == Narrator.HD, { play(Narrator.HD, Narrator.HD) }) {
                    app.scope.launch { app.settings.update { it.copy(naturalVoice = false, hdVoices = true) } }
                }
            } else if (voice == HdVoice.KOKORO) items(Speaker.entries, key = { it.id }) { who ->
                val id = Narrator.HD + who.id
                VoiceRow("${voice.label} · ${who.label}, ${who.about}", settings.readsHd && settings.speaker == who.id, playing == id, preparing == id, { play(id, id) }) {
                    app.scope.launch { app.settings.update { it.copy(naturalVoice = false, hdVoices = true, speaker = who.id) } }
                }
            }
            if (!settings.hasGoogleKey) item { Text(tr("Pentru vocile Google adaugă întâi cheia în Setări.", "For the Google voices, add your key in Settings first."), Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else items(naturalVoices, key = { it.id }) { v ->
                VoiceRow(v.label, settings.naturalVoice && settings.voice == v.id, playing == v.id, preparing == v.id, { play(v.id, v.id) }) {
                    app.scope.launch { app.settings.update { it.copy(naturalVoice = true, voice = v.id) } }
                }
            }
        }
    }
}

private const val PHONE = "phone"

@Composable
private fun VoiceRow(label: String, chosen: Boolean, playing: Boolean, preparing: Boolean, onPlay: () -> Unit, onChoose: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).selectable(chosen, role = Role.RadioButton, onClick = onChoose).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(chosen, null)
            Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onPlay) {
            when {
                preparing -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                playing -> Icon(Icons.Rounded.Stop, tr("Oprește $label", "Stop $label"))
                else -> Icon(Icons.Rounded.PlayArrow, tr("Ascultă $label", "Listen to $label"))
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
