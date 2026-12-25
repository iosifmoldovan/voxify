@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content

import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSError
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileCoordinatorReadingWithoutChanges
import platform.Foundation.NSFileCoordinatorWritingForReplacing
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import ro.voxify.app.apple.Screen

/** What the screens and the library of Voxify ask of Android, answered by iPadOS. There is only one. */
open class Context {
    open val applicationContext: Context get() = this
    val filesDir: File by lazy { File(NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String).apply { mkdirs() } }
    val cacheDir: File by lazy { File(NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String).apply { mkdirs() } }
    val contentResolver = ContentResolver()
    val packageName: String get() = NSBundle.mainBundle.bundleIdentifier ?: "ro.voxify.app"
    val packageManager = android.content.pm.PackageManager

    fun startActivity(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.extras[Intent.EXTRA_TEXT] ?: throw ActivityNotFoundException()
                Screen.show(UIActivityViewController(listOf(text), null))
            }
            // The voices have no page that an app may open; the reader is told where they are.
            else -> if ("TTS" in intent.action) throw ActivityNotFoundException() else UIApplication.sharedApplication.openURL(NSURL(string = UIApplicationOpenSettingsURLString), emptyMap<Any?, Any>(), null)
        }
    }
}

class ActivityNotFoundException : RuntimeException()

class Intent(val action: String) {
    val extras = HashMap<String, String>()
    fun setType(type: String) = this
    fun setPackage(name: String) = this
    fun addFlags(flags: Int) = this
    fun putExtra(key: String, value: String) = apply { extras[key] = value }
    companion object {
        const val ACTION_SEND = "send"; const val EXTRA_TEXT = "text"
        const val FLAG_ACTIVITY_NEW_TASK = 1; const val FLAG_GRANT_READ_URI_PERMISSION = 2; const val FLAG_GRANT_WRITE_URI_PERMISSION = 4
    }
}

class ClipData private constructor(val text: String) { companion object { fun newPlainText(label: String, text: String) = ClipData(text) } }

/** Files that the reader has chosen, wherever they lie: in the app, in iCloud Drive or in the folder of another app. */
class ContentResolver {
    fun getType(uri: Uri): String? = null
    /** Never tells more than the address does. */
    fun query(uri: Uri, columns: Array<String>, a: String?, b: Array<String>?, c: String?): Cursor? = null
    fun takePersistableUriPermission(uri: Uri, flags: Int) {}

    fun openInputStream(uri: Uri): InputStream? = within(uri) { url ->
        var bytes: ByteArray? = null
        coordinated { fail -> NSFileCoordinator(null).coordinateReadingItemAtURL(url, NSFileCoordinatorReadingWithoutChanges, fail) { at -> bytes = File(at!!.path!!).readBytes() } }
        bytes?.let { java.io.ByteArrayInputStream(it) }
    }

    fun openOutputStream(uri: Uri, mode: String): OutputStream? = object : OutputStream() {
        private val held = java.io.ByteArrayOutputStream()
        override fun write(b: Int) = held.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = held.write(b, off, len)
        override fun close() {
            val data = held.toByteArray()
            within(uri) { url -> coordinated { fail -> NSFileCoordinator(null).coordinateWritingItemAtURL(url, NSFileCoordinatorWritingForReplacing, fail) { at -> File(at!!.path!!).writeBytes(data) } } }
        }
    }

    private fun coordinated(run: (kotlinx.cinterop.CPointer<ObjCObjectVar<NSError?>>) -> Unit) = memScoped {
        val fail = alloc<ObjCObjectVar<NSError?>>()
        run(fail.ptr)
        fail.value?.let { throw java.io.IOException(it.localizedDescription) }
    }


    private fun <T> within(uri: Uri, block: (NSURL) -> T): T {
        val url = Bookmarks.resolve(uri) ?: throw java.io.IOException("No file")
        val outside = url.startAccessingSecurityScopedResource()
        try { return block(url) } finally { if (outside) url.stopAccessingSecurityScopedResource() }
    }
}

interface Cursor : AutoCloseable { fun moveToFirst(): Boolean; fun getString(i: Int): String }
