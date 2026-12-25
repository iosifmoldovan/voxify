@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.core.view

import android.view.View
import ro.voxify.app.apple.Screen

/** Only the clock and the battery at the top can be made light or dark on Apple devices. */
object WindowCompat { fun getInsetsController(window: Any, view: View) = Bars }
object Bars {
    var isAppearanceLightStatusBars: Boolean by Screen::darkClock
    var isAppearanceLightNavigationBars = true
}
