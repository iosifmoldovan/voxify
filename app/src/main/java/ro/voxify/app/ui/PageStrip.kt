package ro.voxify.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import ro.voxify.app.data.Paper
import ro.voxify.app.tr

/** Where the reader is among the pages, and a quick way to another: the page is shown small while the finger looks for it. */
@Composable
fun PageStrip(page: Int, total: Int, picture: suspend (Int) -> Bitmap?, onChapters: (() -> Unit)?, onPage: (Int) -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    var sought by remember { mutableStateOf<Int?>(null) }
    val shown = sought ?: page
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val small by produceState<Bitmap?>(null, sought) { if (sought == null) value = null else { delay(80); value = picture(shown) ?: value } }
        if (sought != null) small?.let { Image(it.asImageBitmap(), null, Modifier.padding(top = 10.dp).height(150.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) }
        val left = total - 1 - shown
        Text(
            if (sought != null) tr("Pagina ${shown + 1}", "Page ${shown + 1}") else if (left == 0) tr("Ultima pagină", "Last page") else tr("${count(left.toLong(), "pagină rămasă", "pagini rămase")}", "${count(left.toLong(), "page left", "pages left")}"),
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            onChapters?.let { IconButton(it) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, tr("Capitole", "Chapters")) } }
            StepSlider(tr("Pagina", "Page"), shown.toFloat(), 0f..(total - 1).coerceAtLeast(1).toFloat(), 0, Modifier.weight(1f).padding(horizontal = 8.dp), onFinished = { sought?.let(onPage); sought = null }) { sought = it.roundToInt().coerceIn(0, total - 1) }
            Text("${shown + 1} / $total", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The paper around printed pages; without a choice it is white, as they are. */
fun printedPaper(paper: Paper): Page = page(if (paper == Paper.AUTO) Paper.WHITE else paper, false)

/** Gives printed pages the colour of the paper that was chosen. Null leaves them as they were printed. */
fun paperFilter(paper: Paper): ColorFilter? = when (paper) {
    Paper.AUTO, Paper.WHITE -> null
    Paper.SEPIA -> page(paper, false).background.let { p -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(p.red, 0f, 0f, 0f, 0f, 0f, p.green, 0f, 0f, 0f, 0f, 0f, p.blue, 0f, 0f, 0f, 0f, 0f, 1f, 0f))) }
    // Light and dark change places while colours keep their hue: white becomes black, and a yellow marker stays yellow.
    Paper.NIGHT -> 0.82f.let { s ->
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(0.574f * s, -1.430f * s, -0.144f * s, 0f, 255f * s, -0.426f * s, -0.430f * s, -0.144f * s, 0f, 255f * s, -0.426f * s, -1.430f * s, 0.856f * s, 0f, 255f * s, 0f, 0f, 0f, 1f, 0f)))
    }
}
