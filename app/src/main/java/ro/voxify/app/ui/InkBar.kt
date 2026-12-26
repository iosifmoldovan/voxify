@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ro.voxify.app.tr
import ro.voxify.core.InkStroke
import ro.voxify.core.Pen

val inkColors = listOf(0xFF1B2520, 0xFF6B7280, 0xFFC62828, 0xFFE07A1F, 0xFFF2BC4B, 0xFF2E7D32, 0xFF1D4ED8, 0xFF7B3FA0, 0xFF8A5B2B).map { it.toInt() }

/** A line in the menu behind the three dots. */
class InkExtra(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * The drawing tools. Only the few used all the time are in sight; touching the tool in use opens its settings.
 * [upright] puts them along the side of a wide screen.
 */
@Composable
fun InkBar(tools: InkTools, board: InkBoard?, upright: Boolean, extras: List<InkExtra>, modifier: Modifier = Modifier, onUndo: () -> Unit = { board?.undo() }, onRedo: () -> Unit = { board?.redo() }, onClose: (() -> Unit)? = null) {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    fun pick(tool: Tool, settings: String) { if (tools.tool == tool) sheet = settings else tools.tool = tool }
    // All of them fit across a phone, also across a narrow one.
    val small = Modifier.size(toolSize())
    @Composable fun buttons() {
        ToolButton(if (tools.pen.pen == Pen.PENCIL) Icons.Rounded.Create else Icons.Rounded.Edit, if (tools.pen.pen == Pen.PENCIL) tr("Creion", "Pencil") else tr("Stilou", "Pen"), tools.tool == Tool.PEN, Color(tools.pen.color)) { pick(Tool.PEN, "pen") }
        ToolButton(Icons.Rounded.BorderColor, tr("Marker", "Highlighter"), tools.tool == Tool.MARKER, Color(tools.marker.color)) { pick(Tool.MARKER, "marker") }
        ToolButton(Icons.Rounded.AutoFixNormal, tr("Radieră", "Eraser"), tools.tool == Tool.ERASER) { pick(Tool.ERASER, "eraser") }
        ToolButton(Icons.Rounded.Gesture, tr("Selectează", "Select"), tools.tool == Tool.LASSO) { tools.tool = Tool.LASSO }
        IconButton(onUndo, small, enabled = board?.canUndo == true) { Icon(Icons.AutoMirrored.Rounded.Undo, tr("Anulează", "Undo")) }
        IconButton(onRedo, small, enabled = board?.canRedo == true) { Icon(Icons.AutoMirrored.Rounded.Redo, tr("Refă", "Redo")) }
        IconButton({ sheet = "more" }, small) { Icon(Icons.Rounded.MoreHoriz, tr("Mai multe unelte", "More tools")) }
        onClose?.let { IconButton(it, small) { Icon(Icons.Rounded.Close, tr("Ascunde uneltele", "Hide the tools")) } }
    }
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        if (upright) Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) { buttons() }
        else Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), verticalAlignment = Alignment.CenterVertically) { buttons() }
    }
    when (sheet) {
        "pen" -> PenSheet(tools, tools.pen, { tools.pen = it }) { sheet = null }
        "marker" -> PenSheet(tools, tools.marker, { tools.marker = it }) { sheet = null }
        "eraser" -> EraserSheet(tools, onClear = board?.let { b -> { b.commit(b.items.filter { it !is InkStroke }) } }) { sheet = null }
        "more" -> ModalBottomSheet({ sheet = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Line(Icons.Rounded.TextFields, tr("Scrie text cu tastatura", "Type text")) { tools.tool = Tool.TEXT; sheet = null }
                extras.forEach { e -> Line(e.icon, e.label) { sheet = null; e.onClick() } }
                SwitchRow(tools.finger, { tools.finger = it }, Modifier.padding(top = 8.dp)) {
                    Text(tr("Scrie și cu degetul", "Write with a finger too"))
                    Text(if (tools.finger) tr("Muți pagina cu două degete.", "Move the page with two fingers.") else tr("Creionul scrie, degetul mută pagina.", "The pen writes, a finger moves the page."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Line(icon: ImageVector, label: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Text(label, Modifier.padding(start = 16.dp))
    }

@Composable
private fun toolSize() = if (LocalConfiguration.current.screenWidthDp < 384) 40.dp else 44.dp

@Composable
private fun ToolButton(icon: ImageVector, label: String, on: Boolean, color: Color? = null, onClick: () -> Unit) =
    Box(
        Modifier.size(toolSize()).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = if (on) tr("Setări pentru $label", "Settings for $label") else null, onClick = onClick).semantics { contentDescription = label; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        if (color != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(18.dp, 4.dp).clip(CircleShape).background(color))
    }

@Composable
fun ColorDot(color: Int, label: String, on: Boolean, onHold: (() -> Unit)? = null, onClick: () -> Unit) =
    Box(
        Modifier.size(46.dp).clip(CircleShape).combinedClickable(role = Role.Button, onLongClickLabel = if (onHold != null) tr("Scoate", "Remove") else null, onLongClick = onHold, onClick = onClick)
            .then(if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier).semantics { contentDescription = label; selected = on },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(32.dp).clip(CircleShape).background(Color(color)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) }

/** The usual colours, the reader's own, and any other. */
@Composable
fun ColorPicker(tools: InkTools, base: List<Int>, color: Int, onPick: (Int) -> Unit) {
    var mixing by rememberSaveable { mutableStateOf(false) }
    FlowRow {
        (base + tools.colors.filter { it !in base }).forEachIndexed { i, c -> ColorDot(c, tr("Culoarea ${i + 1}", "Color ${i + 1}"), c == color, onHold = { tools.colors -= c }.takeIf { c in tools.colors }) { onPick(c) } }
        IconButton({ mixing = true }) { Icon(Icons.Rounded.Palette, tr("Altă culoare", "Another color")) }
    }
    if (mixing) MixDialog(color, { mixing = false }) { mixing = false; if (it !in base) tools.colors = (tools.colors - it + it).takeLast(12); onPick(it) }
}

@Composable
private fun MixDialog(start: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start, it) } }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var full by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var light by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(hue.coerceIn(0f, 360f), full.coerceIn(0f, 1f), light.coerceIn(0f, 1f))
    AlertDialog(
        onClose, title = { Text(tr("Altă culoare", "Another color")) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.medium).background(color))
                Text(tr("Nuanța", "Hue"), Modifier.padding(top = 12.dp)); StepSlider(tr("Nuanța", "Hue"), hue, 0f..360f, 71) { hue = it }
                Text(tr("Intensitatea", "Saturation")); StepSlider(tr("Intensitatea", "Saturation"), full, 0f..1f, 19) { full = it }
                Text(tr("Luminozitatea", "Brightness")); StepSlider(tr("Luminozitatea", "Brightness"), light, 0f..1f, 19) { light = it }
            }
        },
        confirmButton = { TextButton({ onPick(color.toArgb()) }) { Text(tr("Folosește", "Use")) } }, dismissButton = { TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
}

@Composable
private fun PenSheet(tools: InkTools, style: PenStyle, set: (PenStyle) -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose) {
    val marker = style.pen == Pen.MARKER
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!marker) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(style.pen == Pen.PEN, { set(style.copy(pen = Pen.PEN)) }, { Text(tr("Stilou", "Pen")) })
            FilterChip(style.pen == Pen.PENCIL, { set(style.copy(pen = Pen.PENCIL)) }, { Text(tr("Creion", "Pencil")) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Grosime", "Thickness"), style = MaterialTheme.typography.titleSmall)
            Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Box(Modifier.width(90.dp).height((style.width * if (marker) 0.6f else 1f).dp).clip(CircleShape).background(Color(style.color).copy(alpha = if (marker) 0.5f else 1f))) }
        }
        StepSlider(tr("Grosime", "Thickness"), style.width, if (marker) 10f..60f else 1.5f..16f, if (marker) 9 else 28) { set(style.copy(width = it)) }
        Text(tr("Culoare", "Color"), style = MaterialTheme.typography.titleSmall)
        ColorPicker(tools, if (marker) highlightColors.map { it.toArgb() } else inkColors, style.color) { set(style.copy(color = it)) }
        SwitchRow(tools.ruler, { tools.ruler = it }) { Text(tr("Linii drepte", "Straight lines")) }
        if (marker) SwitchRow(tools.snap, { tools.snap = it }) {
            Text(tr("Urmează rândurile din carte", "Follow the lines of the book"))
            Text(tr("Peste text tipărit, markerul sublinează exact cuvintele.", "Over printed text, the highlighter marks exactly the words."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(tr("Preferate", "Favorites"), style = MaterialTheme.typography.titleSmall)
            FlowRow(verticalArrangement = Arrangement.Center) {
                tools.favourites.forEach { f ->
                    ColorDot(f.color, (if (f.pen == Pen.PENCIL) tr("Creion", "Pencil") else tr("Stilou", "Pen")) + " ${(f.width * 10).roundToInt() / 10f}", f == style, onHold = { tools.favourites -= f }) { set(f) }
                }
                IconButton({ tools.favourites = (tools.favourites - style + style).takeLast(12) }) { Icon(Icons.Rounded.Add, tr("Păstrează unealta de acum", "Keep the current tool")) }
            }
            Text(tr("Ține capătul liniei pe loc o clipă și forma se îndreaptă singură.", "Hold still at the end of a line for a moment and the shape straightens itself."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EraserSheet(tools: InkTools, onClear: (() -> Unit)?, onClose: () -> Unit) = ModalBottomSheet(onClose) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(tools.eraserWhole, { tools.eraserWhole = true }, { Text(tr("Toată linia", "Whole stroke")) })
            FilterChip(!tools.eraserWhole, { tools.eraserWhole = false }, { Text(tr("Doar unde ating", "Only where I touch")) })
        }
        Text(tr("Mărime", "Size"), style = MaterialTheme.typography.titleSmall)
        StepSlider(tr("Mărimea radierei", "Eraser size"), tools.eraser, 4f..60f, 13) { tools.eraser = it }
        if (onClear != null) TextButton({ onClear(); onClose() }) { Text(tr("Șterge tot scrisul de pe pagină", "Erase all writing on the page"), color = MaterialTheme.colorScheme.error) }
        Text(tr("Butonul de pe creion ținut apăsat șterge oricând.", "Holding the pen's button erases at any time."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What can be done with things chosen on the page. */
@Composable
fun ChosenBar(
    tools: InkTools, board: InkBoard, modifier: Modifier = Modifier, onCopy: () -> Unit, onRead: (() -> Unit)?, onEdit: (() -> Unit)?,
    onListen: (() -> Unit)?, onOpen: (() -> Unit)?,
) {
    var coloring by remember { mutableStateOf(false) }
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 6.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            onEdit?.let { IconButton(it) { Icon(Icons.Rounded.Edit, tr("Editează textul", "Edit the text")) } }
            IconButton({ coloring = true }) { Icon(Icons.Rounded.Palette, tr("Schimbă culoarea", "Change the color")) }
            IconButton(onCopy) { Icon(Icons.Rounded.ContentCopy, tr("Copiază", "Copy")) }
            onRead?.let { IconButton(it) { Icon(Icons.Rounded.TextFields, tr("Transformă în text", "Turn into text")) } }
            onListen?.let { IconButton(it) { Icon(Icons.Rounded.Headphones, tr("Ascultă ce se citea atunci", "Hear what was being read then")) } }
            onOpen?.let { IconButton(it) { Icon(Icons.Rounded.MenuBook, tr("Deschide locul din carte", "Open the place in the book")) } }
            IconButton({ board.commit(board.items.filter { it.id !in board.chosen }); board.chosen = emptySet() }) { Icon(Icons.Rounded.Delete, tr("Șterge", "Delete")) }
            IconButton({ board.chosen = emptySet() }) { Icon(Icons.Rounded.Close, tr("Închide selecția", "Close the selection")) }
        }
    }
    if (coloring) ModalBottomSheet({ coloring = false }) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            ColorPicker(tools, inkColors, 0) { c ->
                board.change { if (it is InkStroke) it.copy(color = c) else if (it is ro.voxify.core.InkText) it.copy(color = c) else it }
                coloring = false
            }
        }
    }
}
