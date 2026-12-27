package ro.voxify.app.ui

import android.app.Activity
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.tr

/** Shows a short message at the bottom of the screen, from anywhere. */
val LocalMessage = staticCompositionLocalOf<(String) -> Unit> { {} }

private val coverTones = listOf(0xFF1C5A47, 0xFF7A3B2E, 0xFF2F4B73, 0xFF6A4C8C, 0xFF8A5B00, 0xFF37474F, 0xFF7B2F4F).map { Color(it) }

/** The colour of a book without a cover, and of the light around the player. */
fun toneOf(book: Book): Color = coverTones[(book.title.hashCode() % coverTones.size).absoluteValue]

/** Lets a row of covers run to the edges of the screen inside a list that has margins. */
fun Modifier.bleed(margin: Dp) = layout { measurable, constraints ->
    val extra = margin.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** The big title of a tab, with its few actions on the right. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
        actions()
    }

/** A group of settings or links that belong together. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

/** With [status] the cover also tells how far the book is and whether it is a recording. */
@Composable
fun Cover(book: Book, width: Dp, modifier: Modifier = Modifier, status: Boolean = false) {
    val file = LocalContext.current.app.library.cover(book)
    val shape = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)
    Box(modifier.width(width).aspectRatio(0.68f).clip(shape).background(toneOf(book))) {
        if (file != null) AsyncImage(file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else {
            Box(Modifier.fillMaxHeight().width(width * 0.06f).background(Color.Black.copy(alpha = 0.18f)))
            Column(Modifier.fillMaxSize().padding(start = width * 0.14f, end = width * 0.09f, top = width * 0.14f, bottom = width * 0.1f), verticalArrangement = Arrangement.SpaceBetween) {
                Text(book.title, color = Color.White, fontFamily = Literata, fontWeight = FontWeight.SemiBold, fontSize = (width.value * 0.115f).sp, lineHeight = (width.value * 0.145f).sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Text(book.author, color = Color.White.copy(alpha = 0.8f), fontFamily = Figtree, fontSize = (width.value * 0.08f).coerceAtLeast(8f).sp, lineHeight = (width.value * 0.1f).coerceAtLeast(10f).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (status) {
            if (book.isAudio) Icon(Icons.Rounded.Headphones, "Audiobook", Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(5.dp).size(14.dp), tint = Color.White)
            if (book.isFinished) Icon(Icons.Rounded.Check, tr("Terminată", "Finished"), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
            else if (book.doneChars > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.55f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(book.progress.coerceAtLeast(0.02f)).background(Color(0xFFF2BC4B)))
            }
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 5.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        action()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 24.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)

@Composable
fun BackButton(nav: NavHostController, icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack, label: String = tr("Înapoi", "Back")) {
    // A second tap during the closing animation would close the next screen as well.
    val back = dropUnlessResumed { nav.popBackStack() }
    IconButton(back) { Icon(icon, label, Modifier.size(if (icon == Icons.AutoMirrored.Rounded.ArrowBack) 24.dp else 32.dp)) }
}

/** The part of the screen's edges taken by system bars and the camera. */
@Composable
fun safe(sides: WindowInsetsSides): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(sides)

/** Makes the system icons readable on what is behind them. */
@Composable
fun SystemBars(lightTop: Boolean, lightBottom: Boolean = lightTop) {
    val view = LocalView.current
    DisposableEffect(lightTop, lightBottom) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) } ?: return@DisposableEffect onDispose {}
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = lightTop
        bars.isAppearanceLightNavigationBars = lightBottom
        onDispose { bars.isAppearanceLightStatusBars = before.first; bars.isAppearanceLightNavigationBars = before.second }
    }
}

/** Keeps the screen lit while someone is reading: until [progress] has stood still for five minutes. */
@Composable
fun KeepScreenOn(progress: Any?) {
    val view = LocalView.current
    LaunchedEffect(progress) {
        view.keepScreenOn = true
        delay(5 * 60_000)
        view.keepScreenOn = false
    }
    DisposableEffect(Unit) { onDispose { view.keepScreenOn = false } }
}

/** A slider that stops at [steps] places between the ends and reports only real changes. */
@Composable
fun StepSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, modifier: Modifier = Modifier,
    colors: SliderColors = SliderDefaults.colors(), onFinished: (() -> Unit)? = null, onChange: (Float) -> Unit,
) {
    val state = rememberSliderState(value, steps, range)
    LaunchedEffect(value) { if (state.value != value) state.value = value }
    Slider(
        state, { v -> if (v != state.value) { state.value = v; onChange(v) } },
        modifier.semantics { contentDescription = label },
        onValueChangeFinished = onFinished, colors = colors,
    )
}

/** A whole row that works as one switch, so that it is easy to hit and says what it is for. */
@Composable
fun SwitchRow(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, text: @Composable ColumnScope.() -> Unit) =
    Row(modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), content = text)
        Switch(on, null)
    }

/** A line that opens another screen. */
@Composable
fun LinkRow(icon: ImageVector, title: String, text: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
