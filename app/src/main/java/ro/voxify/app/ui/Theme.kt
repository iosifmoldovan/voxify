package ro.voxify.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.voxify.app.R
import ro.voxify.app.data.Appearance

@OptIn(ExperimentalTextApi::class)
private fun face(id: Int, weight: Int, style: FontStyle = FontStyle.Normal) =
    Font(id, FontWeight(weight), style, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Literata = FontFamily(
    face(R.font.literata, 400), face(R.font.literata, 600), face(R.font.literata, 700),
    face(R.font.literata_italic, 400, FontStyle.Italic),
)
val Figtree = FontFamily(face(R.font.figtree, 400), face(R.font.figtree, 500), face(R.font.figtree, 600), face(R.font.figtree, 700))
val Atkinson = FontFamily(face(R.font.atkinson, 400), face(R.font.atkinson, 700))

/** Primary is reading with the eyes; tertiary is listening. The pair means the same thing on every screen. */
private val Light = lightColorScheme(
    primary = Color(0xFF1C5A47), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE6DA), onPrimaryContainer = Color(0xFF0B3528),
    secondary = Color(0xFF4F6158), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE7DF), onSecondaryContainer = Color(0xFF1B2D25),
    tertiary = Color(0xFF8A5B00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD98A), onTertiaryContainer = Color(0xFF3A2600),
    background = Color(0xFFF1F4EE), onBackground = Color(0xFF17211C),
    surface = Color(0xFFF1F4EE), onSurface = Color(0xFF17211C),
    surfaceVariant = Color(0xFFDFE6DD), onSurfaceVariant = Color(0xFF48574F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFBF8),
    surfaceContainer = Color(0xFFE9EEE6), surfaceContainerHigh = Color(0xFFE3E9E0), surfaceContainerHighest = Color(0xFFDCE3D9),
    outline = Color(0xFF75847B), outlineVariant = Color(0xFFC5D0C7), error = Color(0xFFA8341F),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF93D2B7), onPrimary = Color(0xFF07382A),
    primaryContainer = Color(0xFF1C4C3C), onPrimaryContainer = Color(0xFFCFE6DA),
    secondary = Color(0xFFB4C7BC), onSecondary = Color(0xFF20332A),
    secondaryContainer = Color(0xFF2A3B33), onSecondaryContainer = Color(0xFFD5E3DA),
    tertiary = Color(0xFFF2BC4B), onTertiary = Color(0xFF402B00),
    tertiaryContainer = Color(0xFFF2BC4B), onTertiaryContainer = Color(0xFF2E1E00),
    background = Color(0xFF0F1613), onBackground = Color(0xFFDFE7E1),
    surface = Color(0xFF0F1613), onSurface = Color(0xFFDFE7E1),
    surfaceVariant = Color(0xFF2C3832), onSurfaceVariant = Color(0xFFAFBEB5),
    // Cards use the "lowest" surface: white on the light page, a little raised on the dark one.
    surfaceContainerLowest = Color(0xFF18211C), surfaceContainerLow = Color(0xFF17201B),
    surfaceContainer = Color(0xFF1A241F), surfaceContainerHigh = Color(0xFF222D27), surfaceContainerHighest = Color(0xFF2B3731),
    outline = Color(0xFF84948A), outlineVariant = Color(0xFF3A4841), error = Color(0xFFFFB4A3),
)

private fun ui(size: Int, line: Int, weight: Int = 400) = TextStyle(fontFamily = Figtree, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))
private fun title(size: Int, line: Int) = TextStyle(fontFamily = Literata, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(600))

private val Type = Typography(
    displaySmall = title(34, 42), headlineLarge = title(30, 38), headlineMedium = title(26, 33), headlineSmall = title(22, 29),
    titleLarge = title(20, 27), titleMedium = title(17, 23), titleSmall = ui(15, 20, 600),
    bodyLarge = ui(16, 24), bodyMedium = ui(15, 21), bodySmall = ui(13, 18),
    labelLarge = ui(15, 20, 600), labelMedium = ui(13, 17, 500), labelSmall = ui(12, 16, 500),
)

@Composable
fun isDark(appearance: Appearance) = when (appearance) {
    Appearance.SYSTEM -> isSystemInDarkTheme()
    Appearance.LIGHT -> false
    Appearance.DARK -> true
}

@Composable
fun VoxifyTheme(dark: Boolean, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) Dark else Light, typography = Type,
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(18.dp)), content = content,
)
