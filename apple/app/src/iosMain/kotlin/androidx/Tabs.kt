@file:Suppress("unused")

package androidx.browser.customtabs

import android.content.Context
import android.net.Uri
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import ro.voxify.app.apple.Screen

/** A page of the web in a window of its own over the app. */
class CustomTabsIntent private constructor() {
    class Builder { fun build() = CustomTabsIntent() }
    @Suppress("UNUSED_PARAMETER")
    fun launchUrl(context: Context, page: Uri) = Screen.show(SFSafariViewController(NSURL(string = page.toString())))
}
