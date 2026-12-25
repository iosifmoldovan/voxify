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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import ro.voxify.app.MainActivity
import ro.voxify.app.app
import ro.voxify.app.Texts
import ro.voxify.app.tr

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var labels: Job? = null

    override fun onCreate() {
        super.onCreate()
        val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        session = MediaSession.Builder(this, app.player)
            .setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setMediaButtonPreferences(skips(app.player.settings.skipSeconds))
            .setCallback(object : MediaSession.Callback {
                override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                    app.scope.future {
                        val book = app.db.books().lastOpened() ?: throw UnsupportedOperationException("No book yet")
                        MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId(book.id).build()), 0, 0)
                    }
            })
            .build()
        labels = app.scope.launch { app.settings.flow.map { it.skipSeconds to it.language }.distinctUntilChanged().collect { (seconds, language) ->
            Texts.use(language)
            session?.setMediaButtonPreferences(skips(seconds))
        } }
    }

    private fun skips(seconds: Int): List<CommandButton> {
        val (back, forward) = when (seconds) {
            10 -> CommandButton.ICON_SKIP_BACK_10 to CommandButton.ICON_SKIP_FORWARD_10
            30 -> CommandButton.ICON_SKIP_BACK_30 to CommandButton.ICON_SKIP_FORWARD_30
            else -> CommandButton.ICON_SKIP_BACK_15 to CommandButton.ICON_SKIP_FORWARD_15
        }
        return listOf(
            CommandButton.Builder(back).setDisplayName(tr("Înapoi $seconds secunde", "Back $seconds seconds")).setPlayerCommand(Player.COMMAND_SEEK_BACK).build(),
            CommandButton.Builder(forward).setDisplayName(tr("Înainte $seconds secunde", "Forward $seconds seconds")).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).build(),
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!app.player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        labels?.cancel()
        app.player.pause()
        session?.release()
        session = null
        super.onDestroy()
    }
}
