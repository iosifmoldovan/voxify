package ro.voxify.app.player

import android.media.audiofx.LoudnessEnhancer

/** Makes quiet recordings louder than the volume of the phone goes, without cutting off the loud parts. */
class Boost {
    private var effect: LoudnessEnhancer? = null
    private var session = 0

    fun set(audioSession: Int, on: Boolean) {
        if (!on || audioSession != session) { runCatching { effect?.release() }; effect = null }
        session = audioSession
        if (on && effect == null && audioSession > 0) effect = runCatching { LoudnessEnhancer(audioSession).apply { setTargetGain(GAIN); enabled = true } }.getOrNull()
    }

    fun release() = set(0, false)

    /** In hundredths of a decibel; this sounds about twice as loud. */
    private companion object { const val GAIN = 900 }
}
