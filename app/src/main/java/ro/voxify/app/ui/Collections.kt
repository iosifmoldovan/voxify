package ro.voxify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Collection
import ro.voxify.app.data.CollectionBook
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
        { add(); onClose() }, title = { Text(tr("Categorii", "Categories")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (all.isEmpty()) Text(tr("O categorie adună cărțile care merg împreună, de exemplu „De vacanță” sau „Teologie”.", "A category gathers books that belong together, such as “Holiday” or “Theology”."), Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text(tr("Categorie nouă", "New category")) }, singleLine = true,
                    trailingIcon = { IconButton(::add, enabled = name.isNotBlank()) { Icon(Icons.Rounded.Add, tr("Creează categoria", "Create the category")) } },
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
        onClose, title = { Text(tr("Editează categoria", "Edit the category")) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("Nume", "Name")) }, singleLine = true)
                Text(tr("Dacă ștergi categoria, cărțile din ea rămân în bibliotecă.", "If you delete the category, its books stay in your library."), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ app.scope.launch { app.library.rename(collection, name) }; onClose() }, enabled = name.isNotBlank()) { Text(tr("Salvează", "Save")) } },
        dismissButton = {
            TextButton({ app.scope.launch { app.library.delete(collection) }; onClose() }) { Text(tr("Șterge", "Delete"), color = MaterialTheme.colorScheme.error) }
            TextButton(onClose) { Text(tr("Renunță", "Cancel")) }
        },
    )
}

/** All categories: open one, change it, or make a new one and then choose its books. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesSheet(all: List<Collection>, books: List<CollectionBook>, onClose: () -> Unit, onEdit: (Collection) -> Unit, onOpen: (Long) -> Unit, onMade: (Long) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true)) {
    val app = LocalContext.current.app
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 16.dp, bottom = 24.dp)) {
        Text(tr("Categorii", "Categories"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Cărțile noi intră singure în categoria care li se potrivește. Ca să le muți, ține apăsat pe o carte în bibliotecă.", "New books go to the category that suits them by themselves. To move them, press and hold a book in the library."), Modifier.padding(top = 4.dp, bottom = 8.dp, end = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NewCategory { name -> app.scope.launch { onMade(app.library.collection(name)) } }
        all.forEach { c ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onOpen(c.id) }, verticalAlignment = Alignment.CenterVertically) {
                CategoryLine(c, books, Modifier.weight(1f))
                IconButton({ onEdit(c) }) { Icon(Icons.Rounded.Edit, tr("Editează „${c.name}”", "Edit “${c.name}”"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** Where the chosen books go: an existing category by its id, a new one by its name, or neither for none. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(all: List<Collection>, books: List<CollectionBook>, n: Int, onClose: () -> Unit, onMove: (Long?, String?) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true)) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 16.dp, bottom = 24.dp)) {
        Text(tr("Mută ${count(n.toLong(), "carte", "cărți")} în", "Move ${count(n.toLong(), "book", "books")} to"), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        NewCategory { onMove(null, it) }
        all.forEach { c -> CategoryLine(c, books, Modifier.fillMaxWidth().clickable { onMove(c.id, c.name) }.padding(vertical = 14.dp)) }
        if (all.isNotEmpty()) Text(tr("Fără categorie", "No category"), Modifier.fillMaxWidth().clickable { onMove(null, null) }.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CategoryLine(c: Collection, books: List<CollectionBook>, modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Text(books.count { it.collectionId == c.id }.toString(), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NewCategory(onMake: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    fun make() { if (name.isNotBlank()) { onMake(name.trim()); name = "" } }
    OutlinedTextField(
        name, { name = it }, Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 8.dp), placeholder = { Text(tr("Categorie nouă", "New category")) }, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { make() }),
        trailingIcon = { IconButton(::make, enabled = name.isNotBlank()) { Icon(Icons.Rounded.Add, tr("Creează categoria", "Create the category")) } },
    )
}
