@file:Suppress("unused")

package androidx.compose.ui.platform

import android.content.ClipData
import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalContext = staticCompositionLocalOf<Context> { error("No context") }
val LocalView = staticCompositionLocalOf<View> { error("No view") }

class Configuration(val screenWidthDp: Int, val screenHeightDp: Int)
val LocalConfiguration = staticCompositionLocalOf { Configuration(400, 800) }

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun ClipEntry(data: ClipData): ClipEntry = ClipEntry.withPlainText(data.text)
