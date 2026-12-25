package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Collection
import ro.voxify.app.tr

/** The collections one book is in. A book can be in several. */
@Composable
fun CollectionsDialog(bookId: String, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val all by app.library.collections.collectAsStateWithLifecycle(emptyList())
    val books by app.library.collectionBooks.collectAsStateWithLifecycle(emptyList())
    var name by rememberSaveable { mutableStateOf("") }
    fun add() {
        val wanted = name.trim()
        if (wanted.isEmpty()) return
        name = ""
        app.scope.launch { app.library.setInCollection(app.library.collection(wanted), bookId, true) }
    }
    AlertDialog(
        { add(); onClose() }, title = { Text(tr("Colecții", "Collections")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (all.isEmpty()) Text(tr("O colecție adună cărțile care merg împreună, de exemplu „De vacanță” sau „Teologie”.", "A collection gathers books that belong together, such as “Holiday” or “Theology”."), Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                all.forEach { c ->
                    val inside = books.any { it.collectionId == c.id && it.bookId == bookId }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(inside, role = Role.Checkbox) { on -> app.scope.launch { app.library.setInCollection(c.id, bookId, on) } },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(inside, null)
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text(tr("Colecție nouă", "New collection")) }, singleLine = true,
                    trailingIcon = { IconButton(::add, enabled = name.isNotBlank()) { Icon(Icons.Rounded.Add, tr("Creează colecția", "Create the collection")) } },
                )
            }
        },
        confirmButton = { TextButton({ add(); onClose() }) { Text(tr("Gata", "Done")) } },
    )
}

@Composable
fun EditCollectionDialog(collection: Collection, onClose: () -> Unit) {
    val app = LocalContext.current.app
    var name by rememberSaveable(collection.id) { mutableStateOf(collection.name) }
    AlertDialog(
        onClose, title = { Text(tr("Editează colecția", "Edit the collection")) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("Nume", "Name")) }, singleLine = true)
                Text(tr("Dacă ștergi colecția, cărțile din ea rămân în bibliotecă.", "If you delete the collection, its books stay in your library."), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ app.scope.launch { app.library.rename(collection, name) }; onClose() }, enabled = name.isNotBlank()) { Text(tr("Salvează", "Save")) } },
        dismissButton = {
            TextButton({ app.scope.launch { app.library.delete(collection) }; onClose() }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClose) { Text(tr("Renunță", "Cancel")) }
        },
    )
}
