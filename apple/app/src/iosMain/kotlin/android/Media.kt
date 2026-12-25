@file:Suppress("unused", "UNUSED_PARAMETER")

package android.media

import java.io.InputStream
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioPlayerDelegateProtocol
import platform.Foundation.NSURL
import platform.darwin.NSObject
import ro.voxify.app.apple.Sound

/** Plays one short file, such as a sample of a voice. */
class MediaPlayer {
    private var player: AVAudioPlayer? = null
    private var path = ""
    private var onEnd: ((MediaPlayer) -> Unit)? = null
    private val ended = object : NSObject(), AVAudioPlayerDelegateProtocol {
        override fun audioPlayerDidFinishPlaying(player: AVAudioPlayer, successfully: Boolean) { onEnd?.invoke(this@MediaPlayer) }
    }
    fun setDataSource(path: String) { this.path = path }
    fun setOnCompletionListener(listener: (MediaPlayer) -> Unit) { onEnd = listener }
    fun prepare() { player = AVAudioPlayer(NSURL.fileURLWithPath(path), null).also { it.delegate = ended; if (!it.prepareToPlay()) throw java.io.IOException("Cannot play") } }
    fun start() { Sound.begin(); player?.play() }
    fun pause() { player?.pause() }
    fun reset() { player?.stop(); player = null }
    fun release() = reset()
}

/** Pictures come from the photo library already upright. */
class ExifInterface(from: InputStream) { fun getAttributeInt(tag: String, otherwise: Int) = otherwise; companion object { const val TAG_ORIENTATION = "Orientation" } }
