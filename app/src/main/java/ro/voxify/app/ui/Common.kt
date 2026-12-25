package ro.voxify.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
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

/** Shows a short message at the bottom of the screen, from anywhere. */
val LocalMessage = staticCompositionLocalOf<(String) -> Unit> { {} }

private val coverTones = listOf(0xFF1C5A47, 0xFF7A3B2E, 0xFF2F4B73, 0xFF6A4C8C, 0xFF8A5B00, 0xFF37474F, 0xFF7B2F4F).map { Color(it) }

@Composable
fun Cover(book: Book, width: Dp, modifier: Modifier = Modifier) {
    val file = LocalContext.current.app.library.cover(book)
    val shape = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)
    Box(modifier.width(width).aspectRatio(0.68f).clip(shape).background(coverTones[(book.title.hashCode() % coverTones.size).absoluteValue])) {
        if (file != null) AsyncImage(file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else {
            Box(Modifier.fillMaxHeight().width(width * 0.06f).background(Color.Black.copy(alpha = 0.18f)))
            Column(Modifier.fillMaxSize().padding(start = width * 0.14f, end = width * 0.09f, top = width * 0.14f, bottom = width * 0.1f), verticalArrangement = Arrangement.SpaceBetween) {
                Text(book.title, color = Color.White, fontFamily = Literata, fontWeight = FontWeight.SemiBold, fontSize = (width.value * 0.115f).sp, lineHeight = (width.value * 0.145f).sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Text(book.author, color = Color.White.copy(alpha = 0.8f), fontFamily = Figtree, fontSize = (width.value * 0.08f).coerceAtLeast(8f).sp, lineHeight = (width.value * 0.1f).coerceAtLeast(10f).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
fun BackButton(nav: NavHostController, icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack, label: String = "Înapoi") {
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
