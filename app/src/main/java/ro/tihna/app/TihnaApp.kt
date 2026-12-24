package ro.tihna.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import ro.tihna.app.data.Library
import ro.tihna.app.data.SettingsStore
import ro.tihna.app.data.TihnaDb
import ro.tihna.app.player.BookPlayer
import ro.tihna.app.voice.GoogleVoice
import ro.tihna.app.voice.Narrator
import ro.tihna.app.voice.PhoneVoice
import ro.tihna.app.work.Downloads

val Context.app: TihnaApp get() = applicationContext as TihnaApp

class TihnaApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { Room.databaseBuilder(this, TihnaDb::class.java, "tihna.db").build() }
    val settings by lazy { SettingsStore(this) }
    val library by lazy { Library(this, db, scope) }
    val narrator by lazy { Narrator(this, settings, GoogleVoice(), PhoneVoice(this), scope, library::dir) }
    val downloads by lazy { Downloads(this) }
    val player by lazy {
        BookPlayer(this, library, narrator, scope, db.books()::get, db.books()::lastOpened).also { p ->
            scope.launch { settings.flow.collect { p.settings = it } }
            scope.launch { library.revision.drop(1).collect { p.reload() } }
        }
    }
}
