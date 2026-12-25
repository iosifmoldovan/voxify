package ro.voxify.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkStroke
import ro.voxify.core.InkText

/** What was copied from a page or a sheet, for any other one. */
object InkClipboard { var items: List<InkItem> = emptyList() }

/** Typed text on a page: a new one at [at], or [old] to change. */
class TextEditing(val at: Offset, val old: InkText? = null)

@Composable
fun TextBoxDialog(editing: TextEditing, tools: InkTools, board: InkBoard, onClose: () -> Unit) {
    val old = editing.old
    var text by rememberSaveable { mutableStateOf(old?.text.orEmpty()) }
    var size by rememberSaveable { mutableStateOf(old?.size ?: 30f) }
    AlertDialog(
        onClose, title = { Text(if (old == null) "Text pe pagină" else "Schimbă textul") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3)
                Text("Mărime", Modifier.padding(top = 10.dp))
                StepSlider("Mărimea textului", size, 18f..72f, 17) { size = it }
            }
        },
        confirmButton = {
            TextButton({
                val clean = text.trim()
                if (old != null) board.commit(board.items.mapNotNull { if (it.id != old.id) it else if (clean.isEmpty()) null else InkPainter.box(old.x, old.y, old.w, clean, old.color, size, old.quote, old.link).copy(id = old.id) })
                else if (clean.isNotEmpty()) board.add(InkPainter.box(editing.at.x, editing.at.y, (Ink.PAGE - 40 - editing.at.x).coerceIn(160f, 620f), clean, tools.pen.color, size))
                onClose()
            }) { Text("Gata") }
        },
        dismissButton = { TextButton(onClose) { Text("Renunță") } },
    )
}

/** Turns chosen handwriting into typed text in the same place, after fetching what is needed to read it. */
@Composable
fun rememberInkReader(): (InkBoard) -> Unit {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) HandwritingDialog { asking = false }
    return { board ->
        app.scope.launch {
            if (!app.handwriting.isReady()) { asking = true; return@launch }
            val strokes = board.selection.filterIsInstance<InkStroke>()
            val words = app.handwriting.read(strokes)?.takeIf { it.isNotBlank() }
            val area = Ink.bounds(strokes)
            if (words == null || area == null) { message("Nu am putut citi scrisul. Încearcă să selectezi mai puțin."); return@launch }
            val ids = strokes.map { it.id }.toSet()
            val lines = words.lines().size
            board.commit(board.items.filter { it.id !in ids } + InkPainter.box(area.left, area.top, (area.width * 1.25f).coerceIn(200f, (Ink.PAGE - area.left).coerceAtLeast(200f)), words, strokes.first().color, (area.height / lines * 0.62f).coerceIn(22f, 60f)))
            board.chosen = emptySet()
        }
    }
}

/** Asks before anything is downloaded. */
@Composable
fun HandwritingDialog(onClose: () -> Unit) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    AlertDialog(
        onClose, title = { Text("Citirea scrisului de mână") },
        text = { Text("Telefonul are nevoie o singură dată de un fișier de aproximativ 20 MB pentru limba română. După aceea scrisul este citit doar pe telefon, și fără internet.") },
        confirmButton = {
            TextButton({
                onClose()
                message("Descarc fișierul pentru scrisul de mână…")
                app.scope.launch {
                    val worked = app.handwriting.download()
                    message(if (worked) "Gata. Acum poți căuta în ce ai scris de mână." else "Descărcarea nu a reușit. Verifică internetul și încearcă din nou.")
                    if (worked) app.notebooks.readAll()
                }
            }) { Text("Descarcă") }
        },
        dismissButton = { TextButton(onClose) { Text("Nu acum") } },
    )
}
