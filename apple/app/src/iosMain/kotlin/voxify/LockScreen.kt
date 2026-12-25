package ro.voxify.app.apple

import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import platform.Foundation.NSNumber
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyAlbumTitle
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.UIKit.UIImage

/** Shows the book on the lock screen, in the car and on the headphones, and passes their buttons to the player. */
class LockScreen(private val player: SimpleBasePlayer) {
    private var artOf: String? = null
    private var art: MPMediaItemArtwork? = null
    private var skip = 0L

    init {
        val c = MPRemoteCommandCenter.sharedCommandCenter()
        fun on(command: MPRemoteCommand, action: () -> Unit) { command.enabled = true; command.addTargetWithHandler { action(); MPRemoteCommandHandlerStatusSuccess } }
        on(c.playCommand) { player.play() }
        on(c.pauseCommand) { player.pause() }
        on(c.togglePlayPauseCommand) { if (player.isPlaying) player.pause() else player.play() }
        on(c.skipBackwardCommand) { player.seek(Player.COMMAND_SEEK_BACK) }
        on(c.skipForwardCommand) { player.seek(Player.COMMAND_SEEK_FORWARD) }
        on(c.nextTrackCommand) { player.seek(Player.COMMAND_SEEK_TO_NEXT) }
        on(c.previousTrackCommand) { player.seek(Player.COMMAND_SEEK_TO_PREVIOUS) }
        c.changePlaybackPositionCommand.addTargetWithHandler { e ->
            (e as? MPChangePlaybackPositionCommandEvent)?.let { player.seek(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, (it.positionTime * 1000).toLong()) }
            MPRemoteCommandHandlerStatusSuccess
        }
        player.onState = ::show
    }

    private fun show(s: SimpleBasePlayer.State) {
        val center = MPNowPlayingInfoCenter.defaultCenter()
        val item = s.items.getOrNull(s.index) ?: run { center.nowPlayingInfo = null; return }
        if (skip != s.back) {
            skip = s.back
            val c = MPRemoteCommandCenter.sharedCommandCenter()
            c.skipBackwardCommand.preferredIntervals = listOf(NSNumber(double = s.back / 1000.0))
            c.skipForwardCommand.preferredIntervals = listOf(NSNumber(double = s.forward / 1000.0))
        }
        val cover = item.metadata?.art?.path
        if (cover != artOf) { artOf = cover; art = cover?.let { UIImage.imageWithContentsOfFile(it) }?.let { image -> MPMediaItemArtwork(boundsSize = image.size) { _ -> image } } }
        val going = s.wants && s.state == Player.STATE_READY
        center.nowPlayingInfo = buildMap<Any?, Any> {
            put(MPMediaItemPropertyTitle, item.metadata?.title.orEmpty())
            put(MPMediaItemPropertyArtist, item.metadata?.artist.orEmpty())
            put(MPMediaItemPropertyAlbumTitle, item.metadata?.album.orEmpty())
            put(MPMediaItemPropertyPlaybackDuration, item.durationMs / 1000.0)
            put(MPNowPlayingInfoPropertyElapsedPlaybackTime, s.position() / 1000.0)
            put(MPNowPlayingInfoPropertyPlaybackRate, if (going) s.speed.toDouble() else 0.0)
            art?.let { put(MPMediaItemPropertyArtwork, it) }
        }
    }
}
