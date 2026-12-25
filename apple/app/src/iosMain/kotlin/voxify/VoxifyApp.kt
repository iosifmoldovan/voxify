package ro.voxify.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import ro.voxify.app.ai.Assistant
import ro.voxify.app.ai.ChatGptAccount
import ro.voxify.app.apple.LockScreen
import ro.voxify.app.data.Handwriting
import ro.voxify.app.data.Library
import ro.voxify.app.data.Notebooks
import ro.voxify.app.data.SettingsStore
import ro.voxify.app.data.Sync
import ro.voxify.app.data.Translator
import ro.voxify.app.data.VoxifyDb
import ro.voxify.app.player.BookPlayer
import ro.voxify.app.ui.InkPainter
import ro.voxify.app.voice.GoogleVoice
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.PhoneVoice
import ro.voxify.app.work.Downloads
import ro.voxify.app.work.Reminder
import ro.voxify.app.work.TextScan

val Context.app: VoxifyApp get() = applicationContext as VoxifyApp

/** Everything the app is made of, as in the Android version. */
class VoxifyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { Room.databaseBuilder<VoxifyDb>(File(filesDir, "voxify.db").path).setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.Default).build() }
    val settings by lazy { SettingsStore(this) }
    val library by lazy { Library(this, db, scope, { settings.now().pronunciations }) { TextScan.start(this, it) } }
    val chatGpt by lazy { ChatGptAccount(settings) }
    val assistant by lazy { Assistant(settings, chatGpt) }
    val translator by lazy { Translator() }
    val handwriting by lazy { Handwriting() }
    val notebooks by lazy { Notebooks(this, db, library, handwriting, scope) }
    val sync by lazy { Sync(this, settings, library) }
    val painter by lazy { InkPainter(library::sheetPicture) }
    /** Book ids to the fingerprints of their files, for links that hold on every device. */
    var fingerprints: Map<String, String> = emptyMap()
        private set
    val narrator by lazy { Narrator(this, settings, GoogleVoice(), PhoneVoice(this), scope, library::dir) }
    val downloads by lazy { Downloads(this) }
    private var lockScreen: LockScreen? = null
    val player by lazy {
        BookPlayer(this, library, narrator, scope, db.books()::get, db.books()::lastOpened).also { p ->
            lockScreen = LockScreen(p)
            scope.launch { settings.flow.collect { p.settings = it } }
            scope.launch { library.revision.drop(1).collect { p.reload() } }
            scope.launch {
                p.slept.value = settings.now().slept
                p.slept.drop(1).collect { slept -> settings.update { it.copy(slept = slept) } }
            }
        }
    }

    fun start() {
        Texts.use(AppLanguage.SYSTEM)
        scope.launch { settings.flow.collect { Texts.use(it.language) } }
        scope.launch { library.books.collect { all -> fingerprints = all.associate { it.id to it.fingerprint } } }
        scope.launch { TextScan.resume(this@VoxifyApp) }
    }

    /** Files and links given to Voxify by other apps. */
    fun open(files: List<Uri>) { library.importAll(files) }
    fun openText(text: String) { library.importText(null, text) }

    fun onForeground() { scope.launch { sync.now() } }
    fun onBackground() { scope.launch { Reminder.refresh(this@VoxifyApp); sync.now() } }
}
