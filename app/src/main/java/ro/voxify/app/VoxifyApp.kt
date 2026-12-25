package ro.voxify.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import ro.voxify.app.data.Library
import ro.voxify.app.data.SettingsStore
import ro.voxify.app.data.VoxifyDb
import ro.voxify.app.player.BookPlayer
import ro.voxify.app.voice.GoogleVoice
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.PhoneVoice
import ro.voxify.app.work.Downloads
import ro.voxify.app.work.TextScan

val Context.app: VoxifyApp get() = applicationContext as VoxifyApp

class VoxifyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { Room.databaseBuilder(this, VoxifyDb::class.java, "voxify.db").build() }
    val settings by lazy { SettingsStore(this) }
    val library by lazy { Library(this, db, scope, { settings.now().pronunciations }) { TextScan.start(this, it) } }
    val narrator by lazy { Narrator(this, settings, GoogleVoice(), PhoneVoice(this), scope, library::dir) }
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
}
