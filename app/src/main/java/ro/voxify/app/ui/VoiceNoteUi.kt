package ro.voxify.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ro.voxify.app.app
import ro.voxify.app.data.Note
import ro.voxify.app.tr

/** Plays a note that was spoken in an older version of the app; new ones are written. */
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
                if (player == null) message(tr("Înregistrarea nu mai este pe telefon.", "The recording is no longer on this phone."))
            }
        }) { Icon(if (player != null) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null); Text(if (player != null) tr("Oprește", "Stop") else tr("Ascultă notița", "Play the note"), Modifier.padding(start = 6.dp)) }
    }
}
