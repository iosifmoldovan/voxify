package android.content.pm

import platform.Foundation.NSBundle

object PackageManager {
    const val PERMISSION_GRANTED = 0
    const val PERMISSION_DENIED = -1
    class PackageInfo(val versionName: String?)
    @Suppress("UNUSED_PARAMETER")
    fun getPackageInfo(name: String, flags: Int) = PackageInfo(NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String)
}
