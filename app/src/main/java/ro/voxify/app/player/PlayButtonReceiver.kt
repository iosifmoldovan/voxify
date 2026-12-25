@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.voxify.app.player

import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaButtonReceiver
import kotlinx.coroutines.runBlocking
import ro.voxify.app.app

/** Play pressed on a headset while the app is closed. Android crashes a service that is started for it and then plays nothing. */
class PlayButtonReceiver : MediaButtonReceiver() {
    public override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean =
        runBlocking { context.app.db.books().lastOpened() } != null
}
