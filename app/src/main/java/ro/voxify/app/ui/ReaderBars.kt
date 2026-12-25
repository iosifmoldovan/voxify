@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Paper
import ro.voxify.app.data.ReaderFont
import ro.voxify.app.data.Settings

/** The bar at the top of the text and of the original pages. */
@Composable
fun ReaderBar(nav: NavHostController, content: @Composable RowScope.() -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    Row(Modifier.fillMaxWidth().windowInsetsPadding(safe(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(nav)
        content()
    }
}

/** Stands in for the book while it opens, or says why it cannot. There is always a way back. */
@Composable
fun ReaderWait(nav: NavHostController, problem: String?, action: @Composable () -> Unit = {}) = Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    SystemBars(MaterialTheme.colorScheme.background.luminance() > 0.5f)
    ReaderBar(nav) {}
    // Most books open at once; a spinner that only flashes would look like a fault.
    val slow by produceState(false) { delay(400); value = true }
    Column(Modifier.fillMaxSize().padding(36.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        if (problem != null) { Text(problem, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge); action() }
        else if (slow) { CircularProgressIndicator(); Text("Deschid cartea…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

class SelectionActions(val onClose: () -> Unit, val onColor: (Int) -> Unit, val onNote: () -> Unit, val onCopy: () -> Unit, val onListen: () -> Unit, val onSilence: () -> Unit)

@Composable
fun SelectionBar(silenced: Boolean, actions: SelectionActions) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(safe(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("galben", "verde", "roșu").forEachIndexed { i, name -> ColorButton(i, "Subliniază cu $name") { actions.onColor(i) } }
                Spacer(Modifier.weight(1f))
                IconButton(actions.onNote) { Icon(Icons.Rounded.EditNote, "Scrie o notiță") }
                IconButton(actions.onCopy) { Icon(Icons.Rounded.ContentCopy, "Copiază") }
                IconButton(actions.onClose) { Icon(Icons.Rounded.Close, "Închide selecția") }
            }
            Text("Atinge altă frază ca să extinzi selecția.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(actions.onListen) { Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp)); Text("Ascultă de aici", Modifier.padding(start = 6.dp)) }
                OutlinedButton(actions.onSilence) { Icon(Icons.Rounded.VoiceOverOff, null, Modifier.size(18.dp)); Text(if (silenced) "Citește cu voce" else "Sari la ascultare", Modifier.padding(start = 6.dp)) }
            }
        }
    }

@Composable
private fun ColorButton(index: Int, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(highlightColors[index]))
    }

@Composable
fun ChapterSheet(open: OpenBook, current: Int, onClose: () -> Unit, onPick: (Int) -> Unit) = ModalBottomSheet(onClose) {
    LazyColumn(state = rememberLazyListState((current - 2).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(open.content.chapters) { i, c ->
            Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                Text(c.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (i == current) FontWeight.Bold else null, color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(open.index.chapterLength(i).let { if (it == 0L) "sărit" else duration(minutesOf(it)) }, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val fonts = listOf(ReaderFont.LITERATA to "Literata", ReaderFont.ATKINSON to "Atkinson", ReaderFont.SYSTEM to "Sistem")
private val papers = listOf(Paper.AUTO to "Automat", Paper.WHITE to "Albă", Paper.SEPIA to "Sepia", Paper.NIGHT to "Noapte")

@Composable
fun TextSheet(settings: Settings, onClose: () -> Unit) {
    val app = LocalContext.current.app
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mărimea textului", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A", fontSize = 14.sp)
                StepSlider("Mărimea textului", settings.textSize.toFloat(), 14f..34f, 19, Modifier.weight(1f).padding(horizontal = 12.dp)) { v -> set { it.copy(textSize = v.roundToInt()) } }
                Text("A", fontSize = 26.sp)
            }
            Text("Spațiul dintre rânduri", style = MaterialTheme.typography.titleSmall)
            StepSlider("Spațiul dintre rânduri", settings.lineSpacing, 1.25f..2.05f, 7) { v -> set { it.copy(lineSpacing = v) } }
            Text("Font", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fonts.forEach { (f, label) -> FilterChip(settings.font == f, { set { it.copy(font = f) } }, { Text(label, fontFamily = f.family()) }) }
            }
            Text("Hârtie", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                papers.forEach { (p, label) -> FilterChip(settings.paper == p, { set { it.copy(paper = p) } }, { Text(label) }) }
            }
        }
    }
}
