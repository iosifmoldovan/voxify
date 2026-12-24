package ro.tihna.app

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import ro.tihna.app.data.Book
import ro.tihna.app.data.ImportState
import ro.tihna.app.data.Library
import ro.tihna.app.data.SettingsStore
import ro.tihna.app.data.TihnaDb
import ro.tihna.app.data.Vault
import ro.tihna.app.voice.OfflineVoice
import ro.tihna.core.Lang

val context: Context get() = ApplicationProvider.getApplicationContext()

/** Lets the main thread work until [ready] is true. */
fun waitUntil(what: String, seconds: Int = 20, ready: () -> Boolean) {
    val end = System.nanoTime() + seconds * 1_000_000_000L
    while (!ready()) {
        if (System.nanoTime() > end) throw AssertionError("Timed out waiting for: $what")
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
        Thread.sleep(5)
    }
}

class World {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db = Room.inMemoryDatabaseBuilder(context, TihnaDb::class.java).build()
    val library = Library(context, db, scope)

    fun <T> run(block: suspend () -> T): T {
        val result = scope.async { block() }
        waitUntil("background work") { result.isCompleted }
        return runBlocking { result.await() }
    }

    fun import(file: File): ImportState {
        library.importSeen()
        library.importAll(listOf(Uri.fromFile(file)))
        waitUntil("import") { library.import.value.let { it is ImportState.Done || it is ImportState.Failed } }
        return library.import.value
    }

    fun book(file: File): Book = (import(file) as ImportState.Done).let { done -> run { db.books().get(done.bookId)!! } }

    fun text(name: String, content: String) = File(context.cacheDir, name).apply { writeText(content) }
}

/** Speaks at twenty characters per second and remembers what it was asked to say. */
class FakeVoice : OfflineVoice {
    val said = java.util.Collections.synchronizedList(ArrayList<String>())
    @Volatile var failure: Exception? = null

    override suspend fun wav(text: String, lang: Lang): ByteArray {
        failure?.let { throw it }
        said += text
        val data = 8000 * 2 * text.length / 20 / 2 * 2
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(data).array()
    }
}

class PlainVault : Vault {
    override fun seal(text: String) = text
    override fun open(sealed: String) = sealed
}

fun freshSettings() = SettingsStore(context, PlainVault())
