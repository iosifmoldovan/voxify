package ro.tihna.app.voice

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.tihna.app.data.OpenBook
import ro.tihna.app.data.Settings
import ro.tihna.app.data.SettingsStore
import ro.tihna.core.AudioBytes
import ro.tihna.core.Chunk
import ro.tihna.core.Lang
import ro.tihna.core.Recording

class AudioFile(val file: File, val durationMs: Long, val natural: Boolean)

/**
 * Turns chunks into audio files. Paid recordings are kept with the book forever;
 * phone recordings are large and free to redo, so they live in a small rolling cache.
 */
class Narrator(
    private val context: Context,
    private val settings: SettingsStore,
    private val google: GoogleVoice,
    private val phone: OfflineVoice,
    private val bookDir: (String) -> File,
) {
    /** Why the natural voice is not being used right now, if it was asked for. */
    val problem = MutableStateFlow<CloudProblem?>(null)
    /** Grows whenever a natural recording is saved. */
    val recorded = MutableStateFlow(0)

    private val shelves = ConcurrentHashMap<File, ConcurrentHashMap<String, AudioFile>>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    @Volatile private var pausedUntil = 0L

    private fun audioDir(bookId: String) = File(bookDir(bookId), "audio")
    private val rolling = File(context.cacheDir, "voice")

    private fun shelf(dir: File, natural: Boolean) = shelves.getOrPut(dir) {
        ConcurrentHashMap<String, AudioFile>().apply {
            dir.listFiles().orEmpty().forEach { f ->
                val parts = f.name.substringBefore('.').split('_')
                val duration = parts.getOrNull(1)?.toLongOrNull()
                if (parts.size == 2 && duration != null) put(parts[0], AudioFile(f, duration, natural)) else f.delete()
            }
        }
    }

    private fun hash(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun naturalKey(chunk: Chunk, lang: Lang, voice: String) = hash("google|${lang.tag}|$voice|${chunk.pauseMs}|${chunk.spoken}")
    private fun phoneKey(chunk: Chunk, lang: Lang) = hash("phone|${lang.tag}|${chunk.pauseMs}|${chunk.spoken}")

    fun saved(book: OpenBook, chunk: Chunk, voice: String): AudioFile? = shelf(audioDir(book.id), true)[naturalKey(chunk, book.content.lang, voice)]

    fun known(book: OpenBook, chunk: Chunk, s: Settings): AudioFile? =
        (if (s.naturalVoice) saved(book, chunk, s.voice) else null) ?: shelf(rolling, false)[phoneKey(chunk, book.content.lang)]

    suspend fun audio(book: OpenBook, chunk: Chunk): AudioFile {
        val s = settings.now()
        if (s.naturalVoice) {
            saved(book, chunk, s.voice)?.let { problem.value = null; return it }
            if (SystemClock.elapsedRealtime() >= pausedUntil) {
                try {
                    natural(book, chunk)?.let { problem.value = null; return it }
                } catch (e: CloudException) {
                    problem.value = e.problem
                    // Waiting out a timeout before every paragraph would make the fallback useless.
                    pausedUntil = SystemClock.elapsedRealtime() + if (e.problem == CloudProblem.OFFLINE || e.problem == CloudProblem.BUSY) 45_000 else 300_000
                }
            }
        } else problem.value = null
        return byPhone(book, chunk)
    }

    /** Returns null when no key is set; throws [CloudException] when Google cannot be used. */
    suspend fun natural(book: OpenBook, chunk: Chunk): AudioFile? {
        val s = settings.now()
        val key = settings.googleKey() ?: return null
        val shelf = shelf(audioDir(book.id), true)
        return once(shelf, naturalKey(chunk, book.content.lang, s.voice), audioDir(book.id), "mp3", true) {
            if (settings.now().usedThisMonth + chunk.spoken.length > s.monthlyLimit) throw CloudException(CloudProblem.LIMIT)
            val bytes = google.mp3(chunk.spoken, book.content.lang, s.voice, key)
            settings.addUsage(chunk.spoken.length)
            AudioBytes.mp3WithPause(bytes, chunk.pauseMs)
        }.also { recorded.value++ }
    }

    private suspend fun byPhone(book: OpenBook, chunk: Chunk): AudioFile {
        trim()
        return once(shelf(rolling, false), phoneKey(chunk, book.content.lang), rolling, "wav", false) {
            AudioBytes.wavWithPause(phone.wav(chunk.spoken, book.content.lang), chunk.pauseMs)
        }
    }

    private suspend fun once(shelf: ConcurrentHashMap<String, AudioFile>, key: String, dir: File, ext: String, natural: Boolean, make: suspend () -> Recording): AudioFile {
        shelf[key]?.takeIf { it.file.exists() }?.let {
            // The rolling cache drops the least recently played recordings first.
            if (!natural) it.file.setLastModified(System.currentTimeMillis())
            return it
        }
        return locks.getOrPut(key) { Mutex() }.withLock {
            shelf[key]?.takeIf { it.file.exists() } ?: withContext(Dispatchers.IO) {
                val made = make()
                dir.mkdirs()
                val temp = File(dir, "$key.tmp").apply { writeBytes(made.bytes) }
                val file = File(dir, "${key}_${made.durationMs}.$ext")
                temp.renameTo(file)
                AudioFile(file, made.durationMs, natural).also { shelf[key] = it }
            }
        }.also { locks.remove(key) }
    }

    private fun trim() {
        val shelf = shelf(rolling, false)
        val files = shelf.entries.sortedByDescending { it.value.file.lastModified() }
        var size = 0L
        for (e in files) {
            size += e.value.file.length()
            if (size > ROLLING_LIMIT) {
                shelf.remove(e.key)
                e.value.file.delete()
            }
        }
    }

    /** Lets a new key or limit take effect at once instead of after the cool-down. */
    fun retryNow() {
        pausedUntil = 0
        problem.value = null
    }

    fun savedShare(book: OpenBook, chapter: Int, voice: String): Float {
        val chunks = book.chunks(chapter)
        return if (chunks.isEmpty()) 1f else chunks.count { saved(book, it, voice) != null }.toFloat() / chunks.size
    }

    fun savedBytes(bookId: String): Long = shelf(audioDir(bookId), true).values.sumOf { it.file.length() }

    fun forget(bookId: String) {
        shelves.remove(audioDir(bookId))
        audioDir(bookId).deleteRecursively()
        recorded.value++
    }

    suspend fun sample(lang: Lang, natural: Boolean): File {
        val text = if (lang == Lang.RO) "Într-o seară liniștită de iarnă, am deschis cartea și am început să citesc. Dincolo de fereastră, ningea ca în povești."
        else "On a quiet winter evening, I opened the book and began to read. Beyond the window, it was snowing."
        val s = settings.now()
        val file = File(context.cacheDir, if (natural) "sample.mp3" else "sample.wav")
        val bytes = if (natural) {
            val key = settings.googleKey() ?: throw CloudException(CloudProblem.BAD_KEY)
            google.mp3(text, lang, s.voice, key).also { settings.addUsage(text.length) }
        } else phone.wav(text, lang)
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        return file
    }

    private companion object { const val ROLLING_LIMIT = 250L * 1024 * 1024 }
}
