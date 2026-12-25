package androidx.core.content

import android.content.Context
import android.content.pm.PackageManager
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted

object ContextCompat {
    @Suppress("UNUSED_PARAMETER")
    fun checkSelfPermission(context: Context, permission: String): Int = if (AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
}
