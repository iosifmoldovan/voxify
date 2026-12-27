package ro.voxify.app.voice

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.data.SettingsStore
import ro.voxify.app.tr
import ro.voxify.core.AudioBytes
import ro.voxify.core.Chunk
import ro.voxify.core.Lang
import ro.voxify.core.Recording
import ro.voxify.core.Sentences

class AudioFile(val file: File, val durationMs: Long, val natural: Boolean, /** When each sentence is over, where the voice knows it. */ val endsMs: List<Long> = emptyList())

/**
 * Turns chunks into audio files. Paid recordings are kept with the book forever;
 * phone recordings are large and free to redo, so they live in a small rolling cache.
 */
class Narrator(
    private val context: Context,
    private val settings: SettingsStore,
    private val google: GoogleVoice,
    private val phone: OfflineVoice,
    private val scope: CoroutineScope,
    private val bookDir: (String) -> File,
    private val hd: Map<Lang, SentenceVoice> = emptyMap(),
) {
    /** Why the natural voice is not being used right now, if it was asked for. */
    val problem = MutableStateFlow<CloudProblem?>(null)
    /** Why the phone's voice reads although an offline voice was asked for. */
    val hdProblem = MutableStateFlow<String?>(null)
    /** Grows whenever a natural recording is saved. */
    val recorded = MutableStateFlow(0)

    private val shelves = ConcurrentHashMap<File, ConcurrentHashMap<String, AudioFile>>()
    private val buying = ConcurrentHashMap<File, Deferred<AudioFile>>()
    @Volatile private var pausedUntil = 0L
    @Volatile private var hdRestsUntil = 0L
    /** One passage at a time; whoever waited finds the recording that was made meanwhile. */
    private val hdTurn = Mutex()

    private fun audioDir(bookId: String) = File(bookDir(bookId), "audio")
    private val rolling = File(context.cacheDir, "voice")

    private fun shelf(dir: File, natural: Boolean) = shelves.computeIfAbsent(dir) {
        ConcurrentHashMap<String, AudioFile>().apply {
            dir.listFiles().orEmpty().forEach { f ->
                val parts = f.name.substringBefore('.').split('_')
                val duration = parts.getOrNull(1)?.toLongOrNull()
                if (parts.size in 2..3 && duration != null) put(parts[0], AudioFile(f, duration, natural, parts.getOrNull(2)?.split('-')?.mapNotNull { it.toLongOrNull() }.orEmpty())) else f.delete()
            }
        }
    }

    private fun naturalKey(chunk: Chunk, lang: Lang, voice: String) = chunk.key("google|${lang.tag}|$voice")
    private fun phoneKey(chunk: Chunk, lang: Lang) = chunk.key("phone|${lang.tag}")

    private fun hdKey(chunk: Chunk, lang: Lang, s: Settings) = chunk.key(if (lang == Lang.RO) LIANA_VERSION else "$KOKORO_VERSION|${s.speaker}")

    fun saved(book: OpenBook, chunk: Chunk, voice: String): AudioFile? =
        shelf(audioDir(book.id), true)[naturalKey(chunk, book.content.lang, voice)]?.takeIf { it.file.exists() }

    /** For the clock of the player, which asks about a whole chapter at once: does not look whether the file is still there. */
    fun known(book: OpenBook, chunk: Chunk, s: Settings): AudioFile? =
        (if (s.naturalVoice) shelf(audioDir(book.id), true)[naturalKey(chunk, book.content.lang, s.voice)] else null)
            ?: (if (s.readsHd) shelf(rolling, false)[hdKey(chunk, book.content.lang, s)] else null)
            ?: shelf(rolling, false)[phoneKey(chunk, book.content.lang)]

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
                    pausedUntil = SystemClock.elapsedRealtime() + when (e.problem) {
                        CloudProblem.REFUSED -> 0
                        CloudProblem.OFFLINE, CloudProblem.BUSY -> 45_000
                        else -> 300_000
                    }
                }
            }
        } else problem.value = null
        if (s.readsHd) byHd(chunk, book.content.lang, s)?.let { return it } else hdProblem.value = null
        return byPhone(book, chunk)
    }

    /** Null when the offline voice cannot read now. The phone's own voice goes on then, never one that costs money. */
    private suspend fun byHd(chunk: Chunk, lang: Lang, s: Settings): AudioFile? {
        val voice = hd[lang]
        val key = hdKey(chunk, lang, s)
        val name = HdVoice.of(lang).label
        val problem = when {
            voice?.isReady != true -> if (lang == Lang.RO) tr("Pentru cărțile în română descarcă $name din Setări. Până atunci citește vocea telefonului.", "For Romanian books, download $name in Settings. Until then, the phone's voice reads.") else tr("Pentru cărțile în engleză descarcă $name din Setări. Până atunci citește vocea telefonului.", "For English books, download $name in Settings. Until then, the phone's voice reads.")
            SystemClock.elapsedRealtime() < hdRestsUntil -> return null
            else -> try {
                return hdTurn.withLock {
                    kept(key) ?: voice.speak(chunk.parts(SENTENCE_PAUSE), s.speaker).let { said ->
                        withContext(Dispatchers.IO) {
                            trim()
                            rolling.mkdirs()
                            keep(File(rolling, key), AudioBytes.wavWithPause(said.wav, chunk.pauseMs), "wav", natural = false, said.endsMs)
                        }
                    }
                }.also {
                    hdProblem.value = if (!voice.isSlow) null
                        else tr("Telefonul pregătește vocea $name mai încet decât o citește, așa că pot apărea pauze.", "This phone makes the $name voice more slowly than it reads, so there may be silences.")
                }
            } catch (e: IOException) {
                tr("Vocea $name nu a putut citi. Continui cu vocea telefonului.", "The $name voice could not read. Using the phone's voice.")
            }
        }
        hdRestsUntil = SystemClock.elapsedRealtime() + 30_000
        hdProblem.value = problem
        return null
    }

    private suspend fun kept(key: String): AudioFile? = withContext(Dispatchers.IO) {
        // The least recently played recordings are dropped first.
        shelf(rolling, false)[key]?.takeIf { it.file.exists() }?.also { it.file.setLastModified(System.currentTimeMillis()) }
    }

    /**
     * Returns null when no key is set; throws [CloudException] when Google cannot be used.
     * Once asked for, a recording is finished and kept even if the listener skips on, because it is paid for.
     */
    suspend fun natural(book: OpenBook, chunk: Chunk): AudioFile? {
        val voice = settings.now().voice
        saved(book, chunk, voice)?.let { return it }
        val key = settings.googleKey() ?: return null
        val name = File(audioDir(book.id), naturalKey(chunk, book.content.lang, voice))
        return buying.computeIfAbsent(name) {
            scope.async(Dispatchers.IO, CoroutineStart.LAZY) { saved(book, chunk, voice) ?: buy(name, chunk, book.content.lang, voice, key) }
                .apply { invokeOnCompletion { buying.remove(name) } }
        }.await()
    }

    private suspend fun buy(name: File, chunk: Chunk, lang: Lang, voice: String, key: String): AudioFile {
        // Not mkdirs: a book deleted in the meantime must not come back as an empty folder.
        val dir = name.parentFile!!.apply { mkdir() }
        if (dir.usableSpace < SPACE_NEEDED) throw CloudException(CloudProblem.STORAGE)
        val bytes = speak(chunk.spoken, lang, voice, key)
        val file = try {
            keep(name, AudioBytes.mp3WithPause(bytes, chunk.pauseMs), "mp3", natural = true)
        } catch (e: IOException) {
            throw CloudException(CloudProblem.STORAGE, e)
        }
        recorded.update { it + 1 }
        return file
    }

    private suspend fun speak(text: String, lang: Lang, voice: String, key: String): ByteArray {
        if (!settings.reserve(text.length)) throw CloudException(CloudProblem.LIMIT)
        return try {
            google.mp3(text, lang, voice, key)
        } catch (e: CloudException) {
            if (!e.maybePaid) settings.refund(text.length)
            throw e
        }
    }

    private suspend fun byPhone(book: OpenBook, chunk: Chunk): AudioFile = withContext(Dispatchers.IO) {
        val key = phoneKey(chunk, book.content.lang)
        val ready = kept(key)
        trim()
        ready ?: AudioBytes.wavWithPause(phone.wav(chunk.spoken, book.content.lang), chunk.pauseMs).let {
            rolling.mkdirs()
            keep(File(rolling, key), it, "wav", natural = false)
        }
    }

    private fun keep(name: File, made: Recording, ext: String, natural: Boolean, endsMs: List<Long> = emptyList()): AudioFile {
        val temp = File("$name.tmp")
        // A name can only be so long; without the times the place in the passage is worked out from its length.
        val ends = endsMs.takeIf { it.size <= 24 }.orEmpty()
        val file = File("${name}_${made.durationMs}${if (ends.isEmpty()) "" else ends.joinToString("-", "_")}.$ext")
        try {
            temp.writeBytes(made.bytes)
            if (!temp.renameTo(file)) throw IOException("Could not keep the recording")
        } finally {
            temp.delete()
        }
        return AudioFile(file, made.durationMs, natural, ends).also { shelf(name.parentFile!!, natural)[name.name] = it }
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
        hdRestsUntil = 0
        hdProblem.value = null
    }

    fun savedShare(book: OpenBook, chapter: Int, voice: String): Float {
        val chunks = book.chunks(chapter)
        return if (chunks.isEmpty()) 1f else chunks.count { saved(book, it, voice) != null }.toFloat() / chunks.size
    }

    suspend fun sample(lang: Lang, natural: Boolean): File {
        val text = sampleText(lang)
        val file = File(context.cacheDir, if (natural) "sample.mp3" else "sample.wav")
        val bytes = if (natural) {
            val key = settings.googleKey() ?: throw CloudException(CloudProblem.BAD_KEY)
            speak(text, lang, settings.now().voice, key)
        } else phone.wav(text, lang)
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        return file
    }

    fun sampleText(lang: Lang) =
        if (lang == Lang.RO) "Într-o seară liniștită de iarnă, am deschis cartea și am început să citesc. Dincolo de fereastră, ningea ca în povești."
        else "On a quiet winter evening, I opened the book and began to read. Beyond the window, it was snowing."

    /** [text] in one voice, for comparing them; null is the voice of the phone; one that starts with [HD] was downloaded, with the speaker after it. The same text is paid for once. */
    suspend fun preview(text: String, lang: Lang, voice: String?): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "previews").apply { mkdirs() }
        val file = File(folder, "${voice ?: "phone"}-${lang.tag}-${text.hashCode()}.${if (voice == null || voice.startsWith(HD)) "wav" else "mp3"}")
        if (!file.exists()) {
            val bytes = if (voice == null) phone.wav(text, lang)
            else if (voice.startsWith(HD)) (hd[lang] ?: throw IOException()).speak(Sentences.split(text).map { text.substring(it) to SENTENCE_PAUSE }, voice.removePrefix(HD)).wav
            else speak(text, lang, voice, settings.googleKey() ?: throw CloudException(CloudProblem.BAD_KEY))
            val temp = File("$file.tmp")
            temp.writeBytes(bytes)
            temp.renameTo(file)
        }
        file
    }

    companion object {
        const val HD = "hd-"
        /** Counted up when the voice or the way it is asked changes, so that old recordings are not mixed with new ones. */
        private const val LIANA_VERSION = "liana1"
        private const val KOKORO_VERSION = "kokoro1"
        const val SENTENCE_PAUSE = 200
        private const val ROLLING_LIMIT = 250L * 1024 * 1024
        private const val SPACE_NEEDED = 20L * 1024 * 1024
    }
}
