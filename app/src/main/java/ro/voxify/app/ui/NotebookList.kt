package ro.voxify.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.app
import ro.voxify.app.data.Notebook
import ro.voxify.app.tr

fun NavHostController.notebook(id: Long, sheet: Long? = null) = navigate("notebook/$id" + (sheet?.let { "?sheet=$it" } ?: "")) { launchSingleTop = true }

/** All notebooks, each with a look at its first sheet. A new one opens on an empty sheet at once. */
@Composable
fun NotebookList(nav: NavHostController, padding: PaddingValues) {
    val app = LocalContext.current.app
    val notebooks = remember { app.notebooks.all }.collectAsStateWithLifecycle(null).value ?: return
    val sheets by remember { app.notebooks.sheets }.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Notebook?>(null) }
    var fetching by rememberSaveable { mutableStateOf(false) }
    val canRead by produceState<Boolean?>(null, fetching) { value = app.handwriting.isReady() }
    val hits = if (query.length < 2) emptyMap() else sheets.filter { it.words.contains(query, true) }.groupBy { it.notebookId }
    val shown = if (query.isBlank()) notebooks else notebooks.filter { it.title.contains(query, true) || it.id in hits }

    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (notebooks.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("Caută și în scrisul de mână", "Search, handwriting included")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp))
                if (query.isNotEmpty() && canRead == false) TextButton({ fetching = true }) { Text(tr("Pornește căutarea în scrisul de mână", "Turn on handwriting search")) }
            }
        }
        if (query.isBlank()) item {
            Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) {
                app.scope.launch {
                    val id = app.notebooks.create(tr("Schițe, ", "Sketches, ") + LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM", ro.voxify.app.Texts.locale)))
                    nav.notebook(id)
                }
            }) {
                Surface(
                    Modifier.fillMaxWidth().aspectRatio(0.707f), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer,
                ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(40.dp)) } }
                Text(tr("Foaie nouă", "New sheet"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
        items(shown, key = { it.id }) { n ->
            val mine = sheets.filter { it.notebookId == n.id }
            val first = hits[n.id]?.firstOrNull() ?: mine.firstOrNull()
            val look by produceState<ImageBitmap?>(null, first?.id, n.updatedAt) {
                value = first?.let { app.db.ink().sheet(it.id) }?.let { s -> withContext(Dispatchers.Default) { app.painter.another().render(s, 320).asImageBitmap() } }
            }
            Column(Modifier.clip(MaterialTheme.shapes.medium).combinedClickable(onLongClickLabel = tr("Schimbă numele sau șterge", "Rename or delete"), onLongClick = { renaming = n }) { nav.notebook(n.id, hits[n.id]?.firstOrNull()?.id) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(0.707f).clip(MaterialTheme.shapes.medium).background(Color.White)) { look?.let { Image(it, null, Modifier.fillMaxSize()) } }
                Text(n.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (mine.size == 1) tr("O foaie", "1 sheet") else tr("${mine.size} foi", "${mine.size} sheets"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    renaming?.let { n -> NotebookDialog(n) { renaming = null } }
    if (fetching) HandwritingDialog { fetching = false }
}

@Composable
private fun NotebookDialog(notebook: Notebook, onClose: () -> Unit) {
    val app = LocalContext.current.app
    var title by rememberSaveable { mutableStateOf(notebook.title) }
    var sure by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onClose, title = { Text(if (sure) tr("Ștergi caietul?", "Delete the notebook?") else tr("Caiet", "Notebook")) },
        text = { if (sure) Text(tr("„${notebook.title}” și toate foile lui se șterg definitiv.", "“${notebook.title}” and all its sheets are deleted for good.")) else OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(tr("Nume", "Name")) }) },
        confirmButton = {
            if (sure) TextButton({ app.scope.launch { app.notebooks.delete(notebook) }; onClose() }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
            else TextButton({ app.scope.launch { app.notebooks.rename(notebook, title) }; onClose() }) { Text(tr("Salvează", "Save")) }
        },
        dismissButton = { if (!sure) TextButton({ sure = true }) { Text(tr("Șterge caietul", "Delete the notebook"), color = MaterialTheme.colorScheme.error) }; TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
}
