package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import ro.voxify.app.voice.LianaModel.Companion.megabytes
import ro.voxify.app.voice.ModelStatus

const val LIANA_NAME = "Liana HD"
val lianaText get() = tr("Voce AI naturală · Offline · Gratuit", "Natural AI voice · Offline · Free")

@Composable
fun lianaStatus(): ModelStatus? = LocalContext.current.app.liana.status.collectAsStateWithLifecycle(null).value

/** Everything about the files of Liana: getting them, how far they are, and taking them off the phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LianaPanel(status: ModelStatus?, chosen: Boolean, onListen: (() -> Unit)?, listening: Boolean = false) {
    val app = LocalContext.current.app
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (status) {
            null -> Unit
            ModelStatus.Absent -> {
                Text(tr("Se descarcă o singură dată, 115 MB, apoi citește fără internet și fără cont. Doar cărțile în română; celelalte rămân la vocea telefonului.", "Downloaded once, 115 MB, then it reads without internet or an account. Romanian books only; the others stay with the phone's voice."), style = MaterialTheme.typography.bodySmall, color = muted)
                Button({ app.liana.start() }) { Text(tr("Descarcă vocea", "Download the voice")) }
            }
            is ModelStatus.Loading -> {
                ProgressLine(status.done.toFloat() / status.total, color = MaterialTheme.colorScheme.tertiary, height = 8.dp)
                Text((if (status.waiting) tr("Aștept internetul", "Waiting for the internet") else tr("Se descarcă", "Downloading")) + " · " + share(status.done, status.total), style = MaterialTheme.typography.bodySmall, color = muted)
                OutlinedButton({ app.liana.stop() }) { Text(tr("Oprește", "Stop")) }
            }
            is ModelStatus.Stopped -> {
                Text(status.error ?: tr("Descărcarea este oprită. Continuă de unde a rămas.", "The download is stopped. It goes on from where it was."), style = MaterialTheme.typography.bodySmall, color = if (status.error != null) MaterialTheme.colorScheme.error else muted)
                if (status.done > 0) Text(share(status.done, status.total), style = MaterialTheme.typography.bodySmall, color = muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ app.liana.start() }) { Text(if (status.done > 0) tr("Continuă", "Go on") else tr("Încearcă din nou", "Try again")) }
                    if (status.done > 0) TextButton({ app.scope.launch { app.liana.delete() } }) { Text(tr("Renunță", "Give up")) }
                }
            }
            ModelStatus.Ready -> {
                Text(tr("Instalată pe telefon · 115 MB", "Installed on this phone · 115 MB"), style = MaterialTheme.typography.bodySmall, color = muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onListen != null) OutlinedButton(onListen, enabled = !listening) { Text(if (listening) tr("Pregătesc…", "Preparing…") else tr("Ascultă", "Listen")) }
                    if (!chosen) Button({ app.scope.launch { app.settings.update { it.copy(naturalVoice = false, liana = true) } } }) { Text(tr("Folosește", "Use it")) }
                    TextButton({ deleting = true }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        Text(
            buildAnnotatedString {
                append(tr("Voce publicată de eduardem: ", "Voice published by eduardem: "))
                withLink(LinkAnnotation.Url("https://huggingface.co/eduardem/piper-liana-romanian", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append("Liana High") }
                append(", CC BY-NC 4.0")
            },
            style = MaterialTheme.typography.labelSmall, color = muted,
        )
    }
    if (deleting) AlertDialog(
        { deleting = false }, title = { Text(tr("Ștergi vocea Liana?", "Delete the Liana voice?")) },
        text = { Text(tr("Eliberezi 115 MB. Cărțile și locul în care ai rămas nu se schimbă; mai departe citește vocea telefonului. O poți descărca din nou oricând.", "This frees 115 MB. Your books and your place in them do not change; the phone's voice reads from now on. You can download it again at any time.")) },
        confirmButton = {
            TextButton({
                deleting = false
                app.scope.launch { app.settings.update { it.copy(liana = false) }; app.lianaVoice.release(); app.liana.delete() }
            }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ deleting = false }) { Text(tr("Renunță", "Cancel")) } },
    )
}

private fun share(done: Long, total: Long) = tr("${megabytes(done)} din ${megabytes(total)} MB · ${done * 100 / total}%", "${megabytes(done)} of ${megabytes(total)} MB · ${done * 100 / total}%")
