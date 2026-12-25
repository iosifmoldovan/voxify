@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.voxify.app.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.guava.future
import ro.voxify.app.MainActivity
import ro.voxify.app.app

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        fun skip(icon: Int, label: String, command: Int) =
            CommandButton.Builder(icon).setDisplayName(label).setPlayerCommand(command).build()
        session = MediaSession.Builder(this, app.player)
            .setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setMediaButtonPreferences(
                listOf(
                    skip(CommandButton.ICON_SKIP_BACK_15, "Înapoi 15 secunde", Player.COMMAND_SEEK_BACK),
                    skip(CommandButton.ICON_SKIP_FORWARD_15, "Înainte 15 secunde", Player.COMMAND_SEEK_FORWARD),
                ),
            )
            .setCallback(object : MediaSession.Callback {
                override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                    app.scope.future {
                        val book = app.db.books().lastOpened() ?: throw UnsupportedOperationException("No book yet")
                        MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId(book.id).build()), 0, 0)
                    }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!app.player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        app.player.pause()
        session?.release()
        session = null
        super.onDestroy()
    }
}
