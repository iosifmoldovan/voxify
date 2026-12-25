package android.content

import android.net.Uri
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkCreationMinimalBookmark
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create

/** Apple lets an app come back to a file outside of it only through a mark made while the file was chosen. Such an address begins with "bookmark:". */
object Bookmarks {
    private const val HEAD = "bookmark:"

    fun of(url: NSURL): Uri {
        val outside = url.startAccessingSecurityScopedResource()
        try {
            val data = url.bookmarkDataWithOptions(NSURLBookmarkCreationMinimalBookmark, null, null, null)
            return if (data == null) Uri.parse(url.absoluteString!!) else Uri.parse(HEAD + data.base64EncodedStringWithOptions(0u) + "#" + url.lastPathComponent)
        } finally { if (outside) url.stopAccessingSecurityScopedResource() }
    }

    fun resolve(uri: Uri): NSURL? {
        val text = uri.toString()
        if (!text.startsWith(HEAD)) return if (text.startsWith("file:")) NSURL.fileURLWithPath(uri.path!!) else NSURL(string = text)
        val data = NSData.create(base64EncodedString = text.removePrefix(HEAD).substringBefore('#'), options = 0u) ?: return null
        return memScoped {
            val stale = alloc<BooleanVar>()
            val fail = alloc<ObjCObjectVar<NSError?>>()
            NSURL.URLByResolvingBookmarkData(data, 0u, null, stale.ptr, fail.ptr)
        }
    }
}
