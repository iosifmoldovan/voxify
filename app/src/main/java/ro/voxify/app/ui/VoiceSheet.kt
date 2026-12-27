package ro.voxify.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.ModelStatus
import ro.voxify.app.voice.Speaker
import ro.voxify.app.voice.naturalVoices
import ro.voxify.core.Lang

/** The short name of the voice that reads books in [lang] now. [natural] when the passage being heard was made by Google. */
@Composable
fun voiceName(settings: Settings, lang: Lang, natural: Boolean): String {
    val ready = hdStatus(HdVoice.of(lang)) == ModelStatus.Ready
    return when {
        natural -> settings.voice
        settings.readsHd && ready -> if (lang == Lang.RO) "Liana" else Speaker.of(settings.speaker).label
        else -> tr("Telefon", "Phone")
    }
}

/** Another voice for the book that is playing. It goes on from the same sentence, so the voices can be tried one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSheet(lang: Lang, settings: Settings, onClose: () -> Unit, onSettings: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true)) {
    val app = LocalContext.current.app
    val hd = HdVoice.of(lang)
    val status = hdStatus(hd)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var all by rememberSaveable { mutableStateOf(false) }
    fun choose(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change); app.narrator.retryNow() } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp)) {
        Text(tr("Cine citește", "Who reads"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Continuă de la aceeași frază. Alegerea rămâne pentru toate cărțile.", "It goes on from the same sentence. Your choice stays for all books."), Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = muted)
        if (status == ModelStatus.Ready) {
            if (hd == HdVoice.LIANA) Reader("Liana", tr("HD offline · femeie", "HD offline · woman"), settings.readsHd) { choose { it.copy(naturalVoice = false, hdVoices = true) } }
            else Speaker.entries.forEach { who -> Reader(who.label, "HD offline · ${who.about}", settings.readsHd && settings.speaker == who.id) { choose { it.copy(naturalVoice = false, hdVoices = true, speaker = who.id) } } }
        }
        Reader(tr("Vocea telefonului", "Phone voice"), tr("Fără internet, mai robotică", "Offline, more robotic"), !(settings.naturalVoice && settings.hasGoogleKey) && !(settings.readsHd && status == ModelStatus.Ready)) { choose { it.copy(naturalVoice = false, hdVoices = false) } }
        if (settings.hasGoogleKey) {
            // The one in use is always there; the others only when asked for.
            val shown = if (all) naturalVoices else naturalVoices.filter { it.id == settings.voice }.ifEmpty { naturalVoices.take(1) }
            shown.forEach { v -> Reader(v.label, tr("Google · cu internet, din limita lunară", "Google · online, from the monthly limit"), settings.naturalVoice && settings.voice == v.id) { choose { it.copy(naturalVoice = true, voice = v.id) } } }
            if (!all) TextButton({ all = true }) { Text(tr("Toate vocile Google", "All Google voices")) }
        }
        if (status != null && status != ModelStatus.Ready) {
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            HdVoicePanel(hd, status, settings, null)
        }
        TextButton(onSettings, Modifier.padding(top = 6.dp)) { Text(tr("Toate setările vocii", "All voice settings")) }
    }
}

@Composable
private fun Reader(name: String, about: String, chosen: Boolean, onChoose: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).selectable(chosen, role = Role.RadioButton, onClick = onChoose), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(chosen, null)
        Column(Modifier.padding(start = 14.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
