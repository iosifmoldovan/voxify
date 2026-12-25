package ro.voxify.app.apple

import kotlinx.cinterop.useContents
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.setActive
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController

/** "iPad" or "iPhone", for texts that speak of it. */
val DEVICE: String = platform.UIKit.UIDevice.currentDevice.model

/** The one window of the app, for the windows of the system that come over it. */
object Screen {
    var controller: UIViewController? = null
    /** Set by the screens: a dark clock belongs on light paper. */
    var darkClock = true
        set(value) { if (field != value) { field = value; controller?.setNeedsStatusBarAppearanceUpdate() } }

    fun show(window: UIViewController) {
        var top = controller ?: return
        while (true) top = top.presentedViewController?.takeIf { !it.isBeingDismissed() } ?: break
        // On an iPad, windows for sharing need a place to come out of.
        window.popoverPresentationController?.let { p ->
            p.sourceView = top.view
            p.sourceRect = top.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, 1.0, 1.0) }
            p.permittedArrowDirections = 0u
        }
        top.presentViewController(window, true, null)
    }
}

/** The sound of the app goes on with the screen locked and with the switch for silence on, as for any audiobook. */
object Sound {
    fun begin() {
        val s = AVAudioSession.sharedInstance()
        s.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeSpokenAudio, 0u, null)
        s.setActive(true, null)
    }
    fun record() {
        val s = AVAudioSession.sharedInstance()
        s.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeDefault, AVAudioSessionCategoryOptionDefaultToSpeaker, null)
        s.setActive(true, null)
    }
}
