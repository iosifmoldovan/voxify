@file:Suppress("unused", "UNUSED_PARAMETER")

package android.view

import platform.UIKit.UIApplication

class View(val context: android.content.Context) {
    var keepScreenOn: Boolean
        get() = UIApplication.sharedApplication.idleTimerDisabled
        set(value) { UIApplication.sharedApplication.idleTimerDisabled = value }
    fun requestUnbufferedDispatch(source: Int) {}
}

/** The Apple Pencil makes itself known with its first touch. */
class InputDevice private constructor() {
    fun supportsSource(source: Int) = false
    companion object { const val SOURCE_STYLUS = 1; const val SOURCE_CLASS_NONE = 0; fun getDeviceIds() = IntArray(0); fun getDevice(id: Int): InputDevice? = null }
}
