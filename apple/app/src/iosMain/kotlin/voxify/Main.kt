@file:Suppress("unused", "FunctionName")

package ro.voxify.app.apple

import android.content.Bookmarks
import android.view.View
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.uikit.ComposeUIViewControllerDelegate
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.request.Options
import java.io.File
import java.util.Locale
import platform.Foundation.NSLocale
import platform.Foundation.NSURL
import platform.Foundation.preferredLanguages
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIViewController
import ro.voxify.app.VoxifyApp
import ro.voxify.app.ui.VoxifyRoot
import ro.voxify.app.work.Reminder

/** What the Swift side of the app holds on to. */
object Voxify {
    private val app by lazy { VoxifyApp() }

    fun start() {
        (NSLocale.preferredLanguages.firstOrNull() as? String)?.let { Locale.device = Locale.forLanguageTag(it) }
        SingletonImageLoader.setSafe { ImageLoader.Builder(PlatformContext.INSTANCE).components { add(FilePictures) }.build() }
        app.start()
    }

    fun foreground() { Reminder.look(); app.onForeground() }
    fun background() = app.onBackground()

    /** A file or an address given to Voxify by another app. */
    fun open(url: NSURL) { if (url.isFileURL()) app.open(listOf(Bookmarks.of(url))) else url.absoluteString?.let(app::openText) }
    fun openText(text: String) = app.openText(text)

    fun controller(): UIViewController = ComposeUIViewController(configure = {
        delegate = object : ComposeUIViewControllerDelegate { override val preferredStatusBarStyle: UIStatusBarStyle? get() = if (Screen.darkClock) UIStatusBarStyleDarkContent else UIStatusBarStyleLightContent }
    }) {
        val settings by app.settings.flow.collectAsStateWithLifecycle(null)
        val openPlayer = remember { mutableStateOf(false) }
        val view = remember { View(app) }
        BoxWithConstraints {
            CompositionLocalProvider(LocalContext provides app, LocalView provides view, LocalConfiguration provides Configuration(maxWidth.value.toInt(), maxHeight.value.toInt())) {
                settings?.let { VoxifyRoot(it, openPlayer) { Reminder.ask() } }
            }
        }
    }.also { Screen.controller = it }
}

/** Covers and pictures are files of the app. */
private object FilePictures : Mapper<File, okio.Path> { override fun map(data: File, options: Options): okio.Path = with(okio.Path.Companion) { data.path.toPath() } }
