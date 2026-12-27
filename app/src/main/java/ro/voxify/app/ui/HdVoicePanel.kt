package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.tr
import ro.voxify.app.data.Settings
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.ModelStatus
import ro.voxify.app.voice.Speaker
import ro.voxify.app.voice.VoiceFiles.Companion.megabytes
import ro.voxify.core.Lang

val hdName get() = tr("Voci HD offline", "HD offline voices")
val hdText get() = tr("Voci AI naturale · Offline · Gratuit", "Natural AI voices · Offline · Free")

@Composable
fun hdStatus(voice: HdVoice): ModelStatus? {
    val files = LocalContext.current.app.voiceFiles.getValue(voice)
    return files.status.collectAsStateWithLifecycle(null).value
}

/** Everything about the files of one offline voice: getting them, how far they are, trying the voice, and taking it off the phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HdVoicePanel(voice: HdVoice, status: ModelStatus?, settings: Settings, onListen: (() -> Unit)?, listening: Boolean = false) {
    val app = LocalContext.current.app
    val files = app.voiceFiles.getValue(voice)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val size = "${megabytes(voice.bytes)} MB"
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text((if (voice.lang == Lang.RO) tr("Cărți în română", "Romanian books") else tr("Cărți în engleză", "English books")) + " · ${voice.label}", style = MaterialTheme.typography.titleSmall)
        when (status) {
            null -> Unit
            ModelStatus.Absent -> {
                Text(tr("Se descarcă o singură dată, $size, apoi citește fără internet și fără cont.", "Downloaded once, $size, then it reads without internet or an account."), style = MaterialTheme.typography.bodySmall, color = muted)
                Button({ files.start() }) { Text(tr("Descarcă ${voice.label}", "Download ${voice.label}")) }
            }
            is ModelStatus.Loading -> {
                ProgressLine(status.done.toFloat() / status.total, color = MaterialTheme.colorScheme.tertiary, height = 8.dp)
                Text((if (status.waiting) tr("Aștept internetul", "Waiting for the internet") else tr("Se descarcă", "Downloading")) + " · " + share(status.done, status.total), style = MaterialTheme.typography.bodySmall, color = muted)
                OutlinedButton({ files.stop() }) { Text(tr("Oprește", "Stop")) }
            }
            is ModelStatus.Stopped -> {
                Text(status.error ?: tr("Descărcarea este oprită. Continuă de unde a rămas.", "The download is stopped. It goes on from where it was."), style = MaterialTheme.typography.bodySmall, color = if (status.error != null) MaterialTheme.colorScheme.error else muted)
                if (status.done > 0) Text(share(status.done, status.total), style = MaterialTheme.typography.bodySmall, color = muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ files.start() }) { Text(if (status.done > 0) tr("Continuă", "Go on") else tr("Încearcă din nou", "Try again")) }
                    if (status.done > 0) TextButton({ app.scope.launch { files.delete() } }) { Text(tr("Renunță", "Give up")) }
                }
            }
            ModelStatus.Ready -> {
                Text(tr("Instalată pe telefon · $size", "Installed on this phone · $size"), style = MaterialTheme.typography.bodySmall, color = muted)
                if (voice == HdVoice.KOKORO) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Speaker.entries.forEach { who ->
                        FilterChip(settings.speaker == who.id, { app.scope.launch { app.settings.update { it.copy(speaker = who.id) } } }, { Text(who.label) }, Modifier.semantics { contentDescription = "${who.label}, ${who.about}" })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onListen != null) OutlinedButton(onListen, enabled = !listening) { Text(if (listening) tr("Pregătesc…", "Preparing…") else tr("Ascultă", "Listen")) }
                    if (!settings.readsHd) Button({ app.scope.launch { app.settings.update { it.copy(naturalVoice = false, hdVoices = true) } } }) { Text(tr("Folosește", "Use it")) }
                    TextButton({ deleting = true }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        Text(
            buildAnnotatedString {
                append(tr("Voce publicată de ${voice.author}: ", "Voice published by ${voice.author}: "))
                withLink(LinkAnnotation.Url(voice.page, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(voice.original) }
                append(", ${voice.licence}")
            },
            style = MaterialTheme.typography.labelSmall, color = muted,
        )
    }
    if (deleting) AlertDialog(
        { deleting = false }, title = { Text(tr("Ștergi vocea ${voice.label}?", "Delete ${voice.label}?")) },
        text = { Text(tr("Eliberezi $size. Cărțile și locul în care ai rămas nu se schimbă; mai departe citește vocea telefonului. O poți descărca din nou oricând.", "This frees $size. Your books and your place in them do not change; the phone's voice reads from now on. You can download it again at any time.")) },
        confirmButton = {
            TextButton({
                deleting = false
                app.scope.launch {
                    app.hdVoices.getValue(voice.lang).release()
                    files.delete()
                    // Without any of them there is nothing left to choose.
                    if (app.voiceFiles.values.none { it.isReady }) app.settings.update { it.copy(hdVoices = false) }
                }
            }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ deleting = false }) { Text(tr("Renunță", "Cancel")) } },
    )
}

private fun share(done: Long, total: Long) = tr("${megabytes(done)} din ${megabytes(total)} MB · ${done * 100 / total}%", "${megabytes(done)} of ${megabytes(total)} MB · ${done * 100 / total}%")
