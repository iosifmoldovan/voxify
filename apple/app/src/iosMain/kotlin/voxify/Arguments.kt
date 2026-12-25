package ro.voxify.app.ui

import androidx.savedstate.SavedState
import androidx.savedstate.read

/** Reads what an address of a screen carries, as on Android. */
internal fun SavedState.getString(key: String): String? = read { getStringOrNull(key) }

internal fun android.graphics.Canvas.clipRect(left: Float, top: Float, right: Float, bottom: Float) = clipRect(left, top, right, bottom, org.jetbrains.skia.ClipMode.INTERSECT, true)
