package ro.voxify.app

import androidx.compose.runtime.LaunchedEffect
import androidx.annotation.RequiresApi
import android.os.LocaleList
import android.app.LocaleManager
import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import ro.voxify.app.player.PlaybackService
import ro.voxify.app.ui.PenButton
import ro.voxify.app.ui.VoxifyRoot

class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null
    private val openPlayer = mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle(null)
            // Texts made by Android itself, such as calendars, follow the language of the app where Android can do that.
            settings?.language?.let { language -> LaunchedEffect(language) { if (Build.VERSION.SDK_INT >= 33) tellSystem(language) } }
            settings?.let { VoxifyRoot(it, openPlayer, ::requestNotifications) }
        }
    }

    @RequiresApi(33)
    private fun tellSystem(language: AppLanguage) {
        val wanted = when (language) { AppLanguage.SYSTEM -> LocaleList.getEmptyLocaleList(); AppLanguage.ROMANIAN -> LocaleList.forLanguageTags("ro-RO"); AppLanguage.ENGLISH -> LocaleList.forLanguageTags("en-US") }
        getSystemService(LocaleManager::class.java)?.let { if (it.applicationLocales != wanted) it.applicationLocales = wanted }
    }

    /** With their side button held, Samsung pens report touches under numbers of their own. Here they become ordinary ones. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val usual = when (event.action) {
            211 -> MotionEvent.ACTION_DOWN
            212 -> MotionEvent.ACTION_UP
            213 -> MotionEvent.ACTION_MOVE
            214 -> MotionEvent.ACTION_CANCEL
            else -> { PenButton.held = false; return super.dispatchTouchEvent(event) }
        }
        PenButton.held = true
        val copy = MotionEvent.obtain(event).apply { action = usual }
        return try { super.dispatchTouchEvent(copy) } finally { copy.recycle() }
    }

    override fun onStart() {
        super.onStart()
        app.scope.launch { app.sync.now() }
        // Staying connected keeps the playback service alive while the app is on screen.
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        controller?.let(MediaController::releaseFuture)
        controller = null
        app.scope.launch { app.sync.now() }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.getBooleanExtra(OPEN_PLAYER, false)) openPlayer.value = true
        val files: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (files.isNotEmpty()) app.library.importAll(files)
        else if (intent.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { app.library.importText(intent.getStringExtra(Intent.EXTRA_SUBJECT), it.toString()) }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    companion object { const val OPEN_PLAYER = "open_player" }
}
