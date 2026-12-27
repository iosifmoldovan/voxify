package ro.voxify.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import ro.voxify.app.ai.Assistant
import ro.voxify.app.ai.ChatGptAccount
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
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.KokoroVoice
import ro.voxify.app.voice.LianaVoice
import ro.voxify.app.voice.NeuralVoice
import ro.voxify.app.voice.VoiceFiles
import ro.voxify.core.Lang
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.PhoneVoice
import ro.voxify.app.work.Downloads
import ro.voxify.app.work.TextScan

val Context.app: VoxifyApp get() = applicationContext as VoxifyApp

class VoxifyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { Room.databaseBuilder(this, VoxifyDb::class.java, "voxify.db").build() }
    val settings by lazy { SettingsStore(this) }
    val library by lazy { Library(this, db, scope, { settings.now().pronunciations }, onScanned = { TextScan.start(this, it) }, settings = settings) }
    val chatGpt by lazy { ChatGptAccount(settings) }
    private val ownAssistant by lazy { Assistant(settings, chatGpt) }
    /** Stands in for the services in tests. */
    internal var otherAssistant: Assistant? = null
    val assistant get() = otherAssistant ?: ownAssistant
    val translator by lazy { Translator() }
    val handwriting by lazy { Handwriting() }
    val notebooks by lazy { Notebooks(this, db, library, handwriting, scope) }
    val sync by lazy { Sync(this, settings, library) }
    val painter by lazy { InkPainter(library::sheetPicture) }
    /** Book ids to the fingerprints of their files, for links that hold on every device. */
    @Volatile var fingerprints: Map<String, String> = emptyMap()
        private set
    val narrator by lazy { Narrator(this, settings, GoogleVoice(), PhoneVoice(this), scope, library::dir, hdVoices) }
    val voiceFiles by lazy { HdVoice.entries.associateWith { VoiceFiles(this, it) } }
    val hdVoices: Map<Lang, NeuralVoice> by lazy { mapOf(Lang.RO to LianaVoice(voiceFiles.getValue(HdVoice.LIANA), scope), Lang.EN to KokoroVoice(voiceFiles.getValue(HdVoice.KOKORO), scope)) }
    val downloads by lazy { Downloads(this) }
    val player by lazy {
        BookPlayer(this, library, narrator, scope, db.books()::get, db.books()::lastOpened).also { p ->
            scope.launch { settings.flow.collect { p.settings = it } }
            scope.launch { library.revision.drop(1).collect { p.reload() } }
            scope.launch {
                p.slept.value = settings.now().slept
                p.slept.drop(1).collect { slept -> settings.update { it.copy(slept = slept) } }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scope.launch { Texts.use(settings.now().language) }
    }

    override fun onCreate() {
        super.onCreate()
        Texts.use(AppLanguage.SYSTEM)
        scope.launch { settings.flow.collect { Texts.use(it.language) } }
        scope.launch { runCatching { SelfTest(this@VoxifyApp).run() }.onFailure { android.util.Log.e("SELFTEST", "BROKEN", it) } }
        scope.launch { library.books.collect { all -> fingerprints = all.associate { it.id to it.fingerprint } } }
    }
}
