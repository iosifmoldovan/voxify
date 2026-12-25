package androidx.compose.ui.text.font

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import ro.voxify.app.R

/** The fonts of the app lie in its bundle, under the names they have in Android. */
fun Font(resId: Int, weight: FontWeight, style: FontStyle, variationSettings: FontVariation.Settings): Font {
    val name = R.font.names[resId]
    return androidx.compose.ui.text.platform.Font("$name-${weight.weight}", { load(name) }, weight, style, variationSettings)
}

private val loaded = HashMap<String, ByteArray>()
private fun load(name: String): ByteArray = loaded.getOrPut(name) {
    val data = NSData.dataWithContentsOfFile(NSBundle.mainBundle.pathForResource(name, "ttf")!!)!!
    ByteArray(data.length.toInt()).also { out -> out.usePinned { platform.posix.memcpy(it.addressOf(0), data.bytes, data.length) } }
}
