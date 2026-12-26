package ro.voxify.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.player.NowPlaying
import ro.voxify.app.tr

/** The player for the road: three big buttons that are found without looking for them, and nothing else that can be touched. */
@Composable
fun CarMode(now: NowPlaying, book: Book?, skipSeconds: Int, onMark: () -> Unit, onClose: () -> Unit) {
    val player = LocalContext.current.app.player
    val view = LocalView.current
    BackHandler(onBack = onClose)
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    @Composable
    fun About(modifier: Modifier) = Column(modifier, Arrangement.Center, Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f, fill = false).padding(bottom = 16.dp), contentAlignment = Alignment.Center) { if (book != null) Cover(book, minOf(maxWidth * 0.5f, maxHeight * 0.66f, 220.dp)) }
        Text(now.chapterTitle, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

    @Composable
    fun Buttons(modifier: Modifier, low: Boolean = false) = Column(modifier.padding(horizontal = 24.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) { PlayButton(now, player::toggle, Modifier.size(if (low) 100.dp else 136.dp), if (low) 60 else 76) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("−" + clock(((now.chapterMs - now.elapsedMs).coerceAtLeast(0) / now.speed).toLong()), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            ProgressLine(if (now.chapterMs == 0L) 0f else now.elapsedMs.toFloat() / now.chapterMs, Modifier.padding(top = if (low) 6.dp else 14.dp), MaterialTheme.colorScheme.tertiary, 10.dp)
        }
        Row(Modifier.fillMaxWidth().height(if (low) 88.dp else 120.dp), verticalAlignment = Alignment.CenterVertically) {
            Big(Icons.Rounded.Replay, "$skipSeconds s", tr("Înapoi $skipSeconds secunde", "Back $skipSeconds seconds"), Modifier.weight(1f), low) { player.jump(-player.skipMs) }
            VerticalDivider(Modifier.height(72.dp))
            Big(Icons.Rounded.BookmarkAdd, tr("Semn", "Mark"), tr("Pune un semn", "Add a mark"), Modifier.weight(1f), low, onMark)
        }
    }

    // Covers the player whole, so that a touch beside a button does nothing.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(interactionSource = null, indication = null) {}.systemBarsPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize().padding(top = 8.dp)) { About(Modifier.weight(1f).fillMaxHeight().padding(vertical = 24.dp)); Buttons(Modifier.weight(1f).fillMaxHeight(), low = this@BoxWithConstraints.maxHeight < 400.dp) }
            else Column(Modifier.fillMaxSize().padding(top = 72.dp, bottom = 12.dp)) { About(Modifier.weight(0.75f).fillMaxWidth()); Buttons(Modifier.weight(1f).fillMaxWidth()) }
        }
        IconButton(onClose, Modifier.padding(8.dp).size(64.dp)) { Icon(Icons.Rounded.Close, tr("Ieși din modul mașină", "Leave car mode"), Modifier.size(36.dp)) }
    }
}

@Composable
private fun Big(icon: ImageVector, label: String, spoken: String, modifier: Modifier, low: Boolean, onClick: () -> Unit) = Column(
    modifier.fillMaxHeight().clip(MaterialTheme.shapes.large).clickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = spoken }, Arrangement.Center, Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(if (low) 44.dp else 60.dp))
    Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
}
