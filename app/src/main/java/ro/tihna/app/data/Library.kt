package ro.tihna.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ro.tihna.core.Block
import ro.tihna.core.BlockKind
import ro.tihna.core.BookContent
import ro.tihna.core.BookIndex
import ro.tihna.core.Chapter
import ro.tihna.core.Chunk
import ro.tihna.core.DocxParser
import ro.tihna.core.EpubParser
import ro.tihna.core.Language
import ro.tihna.core.Lang
import ro.tihna.core.Narration
import ro.tihna.core.PdfCleaner
import ro.tihna.core.Position
import ro.tihna.core.ProtectedBookException
import ro.tihna.core.ReadingPlan
import ro.tihna.core.TxtParser
import ro.tihna.core.UnreadableBookException

/** A book opened for reading or listening. */
class OpenBook(val id: String, val content: BookContent) {
    val index = BookIndex(content)
    private val chunks = HashMap<Int, List<Chunk>>()

    @Synchronized
    fun chunks(chapter: Int): List<Chunk> = chunks.getOrPut(chapter) { Narration.chunks(content, chapter, MAX_CHUNK) }

    private companion object { const val MAX_CHUNK = 480 }
}

data class ImportProgress(val name: String, val progress: Float?)

sealed interface ImportResult {
    data class Done(val bookId: String, val note: String?) : ImportResult
    data class Failed(val message: String) : ImportResult
}

enum class Source { EYES, EARS }

class Library(private val context: Context, private val db: TihnaDb, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val root = File(context.filesDir, "books")
    private val loadLock = Mutex()
    private val moveLock = Mutex()
    private val editLock = Mutex()
    private var opened: OpenBook? = null

    val books = db.books().all()
    val notes = db.notes().all()
    val days = db.days().all()

    private val _import = MutableStateFlow<ImportProgress?>(null)
    val import: StateFlow<ImportProgress?> = _import
    private val results = Channel<ImportResult>(Channel.UNLIMITED)
    /** One result for every file, so a failure is not lost when the next file starts. */
    val importResults: Flow<ImportResult> = results.receiveAsFlow()

    /** Counts edits to book content, so open screens know to reload it. */
    val revision = MutableStateFlow(0)

    fun dir(id: String) = File(root, id)
    fun source(book: Book) = File(dir(book.id), "source")
    fun cover(book: Book) = File(dir(book.id), "cover.jpg").takeIf { book.hasCover }
    fun image(id: String, name: String) = File(dir(id), "images/$name")

    suspend fun open(id: String): OpenBook? = loadLock.withLock {
        opened?.takeIf { it.id == id } ?: withContext(Dispatchers.IO) {
            val file = File(dir(id), "content.json")
            if (!file.exists()) null else OpenBook(id, json.decodeFromString<BookContent>(file.readText()))
        }?.also { opened = it }
    }

    /** Removes what an import left behind when Android stopped the app in the middle of it. */
    private val tidying = scope.launch(Dispatchers.IO) {
        val folders = root.listFiles() ?: return@launch
        val known = db.books().ids().toSet()
        folders.filter { it.name !in known }.forEach { it.deleteRecursively() }
    }

    fun importAll(uris: List<Uri>) = scope.launch {
        tidying.join()
        uris.forEach { importOne(it) }
    }

    private suspend fun importOne(uri: Uri) {
        val name = displayName(uri)
        _import.value = ImportProgress(name, null)
        val id = UUID.randomUUID().toString()
        val dir = dir(id)
        val result = withContext(Dispatchers.IO) {
            try {
                dir.mkdirs()
                val file = File(dir, "source")
                val digest = MessageDigest.getInstance("SHA-256")
                val input = context.contentResolver.openInputStream(uri) ?: throw UnreadableBookException("No stream")
                input.use { i ->
                    file.outputStream().use { o ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = i.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                            o.write(buffer, 0, n)
                        }
                    }
                }
                val fingerprint = digest.digest().joinToString("") { "%02x".format(it) }
                db.books().byFingerprint(fingerprint)?.let {
                    dir.deleteRecursively()
                    return@withContext ImportResult.Done(it.id, "„${it.title}” este deja în bibliotecă.")
                }
                val book = parse(id, file, name, fingerprint)
                db.books().insert(book)
                ImportResult.Done(id, if (book.hasText) null else "PDF-ul conține doar poze ale paginilor. Îl poți citi, dar deocamdată nu îl poți asculta.")
            } catch (e: Throwable) {
                dir.deleteRecursively()
                if (e is kotlinx.coroutines.CancellationException) throw e
                ImportResult.Failed("$name: ${explain(e)}")
            }
        }
        _import.value = null
        results.send(result)
    }

    private fun explain(e: Throwable) = when (e) {
        is ProtectedBookException -> "cartea este protejată (DRM) și nu poate fi deschisă în altă aplicație."
        is InvalidPasswordException -> "PDF-ul are parolă. Salvează o copie fără parolă și încearcă din nou."
        is MobiException -> "formatul Kindle/MOBI nu este acceptat. Convertește cartea în EPUB, de exemplu cu programul Calibre."
        is OutOfMemoryError -> "fișierul este prea mare pentru memoria telefonului."
        else -> "nu am putut citi fișierul. Aplicația acceptă EPUB, PDF, DOCX și TXT."
    }

    private class MobiException : Exception()

    private fun parse(id: String, file: File, name: String, fingerprint: String): Book {
        val dir = dir(id)
        val fallback = name.substringBeforeLast('.').replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { "Carte fără titlu" }
        val format = detect(file, name)
        var hasText = true
        val parsed = when (format) {
            BookFormat.EPUB -> EpubParser(file) { image, bytes ->
                File(dir, "images").mkdirs()
                File(dir, "images/$image").writeBytes(bytes)
                image
            }.parse()
            BookFormat.DOCX -> DocxParser.parse(file, fallback)
            BookFormat.TXT -> TxtParser.parse(file, fallback)
            BookFormat.PDF -> {
                val raw = PdfExtractor.read(context, file) { _import.value = ImportProgress(name, it) }
                val cleaner = PdfCleaner(raw.pages, raw.outline)
                hasText = cleaner.hasText
                val lang = Language.detect(cleaner.sample)
                val chapters = if (hasText) cleaner.clean(lang)
                else listOf(Chapter("Pagini", raw.pages.indices.map { Block(BlockKind.IMAGE, "", page = it) }))
                val title = raw.title.takeIf { it.length > 2 && !it.contains("Microsoft Word", true) && !Regex("\\.(docx?|indd|qxd|pdf|rtf)$", RegexOption.IGNORE_CASE).containsMatchIn(it) && it != "untitled" }
                ro.tihna.core.ParsedBook(BookContent(title ?: fallback, raw.author, lang, chapters), null)
            }
        }
        val content = parsed.content.copy(title = parsed.content.title.ifBlank { fallback })
        File(dir, "content.json").writeText(json.encodeToString(BookContent.serializer(), content))

        val picture = parsed.cover?.let(::decodeCover)
            ?: if (format == BookFormat.PDF) runCatching { PdfExtractor.render(file, 0, 480) }.getOrNull() else null
        picture?.let { bmp -> File(dir, "cover.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) } }

        val total = if (hasText) BookIndex(content).total else content.chapters[0].blocks.size * ReadingPlan.CHARS_PER_PAGE
        return Book(
            id = id, title = content.title, author = content.author, lang = content.lang, format = format, fingerprint = fingerprint,
            hasCover = picture != null, hasText = hasText, totalChars = total, addedAt = System.currentTimeMillis(),
        )
    }

    private fun decodeCover(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sample = Integer.highestOneBit((bounds.outWidth / 600).coerceAtLeast(1))
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun detect(file: File, name: String): BookFormat {
        val head = file.inputStream().use { s -> ByteArray(1024).let { it.copyOf(s.read(it).coerceAtLeast(0)) } }
        val text = String(head, Charsets.ISO_8859_1)
        return when {
            "%PDF-" in text -> BookFormat.PDF
            text.startsWith("PK") -> ZipFile(file).use { zip ->
                when {
                    zip.getEntry("word/document.xml") != null -> BookFormat.DOCX
                    zip.getEntry("META-INF/container.xml") != null -> BookFormat.EPUB
                    else -> throw UnreadableBookException("Unknown archive")
                }
            }
            "BOOKMOBI" in text || Regex("\\.(mobi|azw3?|kfx)$", RegexOption.IGNORE_CASE).containsMatchIn(name) -> throw MobiException()
            head.count { it == 0.toByte() } > head.size / 4 && !(head.size > 1 && head[0] == 0xFF.toByte()) -> throw UnreadableBookException("Binary file")
            else -> BookFormat.TXT
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Carte"

    /** Saves the shared position; small steps forward count towards the reading plan, jumps do not. */
    suspend fun moveTo(id: String, position: Position, source: Source) = moveLock.withLock {
        val book = db.books().get(id) ?: return@withLock
        val done = if (book.hasText) (open(id) ?: return@withLock).index.charsBefore(position)
        else position.block * ReadingPlan.CHARS_PER_PAGE
        db.books().move(id, position.chapter, position.block, position.offset, done, System.currentTimeMillis())
        val step = done - book.doneChars
        if (step in 1..MAX_STEP) {
            db.days().add(LocalDate.now().toEpochDay(), id, if (source == Source.EYES) step else 0, if (source == Source.EARS) step else 0)
        }
        if (book.finishedAt == null && done >= book.totalChars && done > 0) db.books().finish(id, System.currentTimeMillis())
    }

    /** Corrects what the narrator reads. [indexes] are the blocks of [chapter] that change. */
    suspend fun setReadAloud(id: String, blocks: Map<Int, Set<Int>>, read: Boolean?) = editLock.withLock {
        val current = open(id) ?: return@withLock
        val content = current.content.copy(
            chapters = current.content.chapters.mapIndexed { c, chapter ->
                val changed = blocks[c] ?: return@mapIndexed chapter
                chapter.copy(blocks = chapter.blocks.mapIndexed { b, block -> if (b in changed) block.copy(readAloud = read) else block })
            },
        )
        store(id, content)
    }

    /** Call with [editLock] held: a change starts from the content that the one before it stored. */
    private suspend fun store(id: String, content: BookContent) {
        withContext(Dispatchers.IO) {
            val target = File(dir(id), "content.json")
            val temp = File(dir(id), "content.tmp")
            temp.writeText(json.encodeToString(BookContent.serializer(), content))
            temp.renameTo(target)
        }
        val fresh = OpenBook(id, content)
        loadLock.withLock { opened = fresh }
        db.books().get(id)?.takeIf { it.hasText }?.let { db.books().resize(id, fresh.index.total, fresh.index.charsBefore(it.position)) }
        revision.value++
    }

    suspend fun describe(book: Book, title: String, author: String, lang: Lang) = editLock.withLock {
        db.books().describe(book.id, title.trim().ifEmpty { book.title }, author.trim(), lang)
        val content = open(book.id)?.content ?: return@withLock
        if (content.lang != lang || content.title != title.trim() || content.author != author.trim()) store(book.id, content.copy(title = title.trim().ifEmpty { book.title }, author = author.trim(), lang = lang))
    }

    suspend fun setFinished(id: String, finished: Boolean) {
        db.books().finish(id, if (finished) System.currentTimeMillis() else null)
        // Left at the end, the book would count as finished again as soon as it is opened.
        if (!finished) moveTo(id, Position(), Source.EYES)
    }
    suspend fun setGoal(id: String, deadline: LocalDate?, minutes: Int?) = db.books().setGoal(id, deadline?.toEpochDay(), minutes)

    suspend fun delete(book: Book) {
        db.books().delete(book)
        loadLock.withLock { if (opened?.id == book.id) opened = null }
        withContext(Dispatchers.IO) { dir(book.id).deleteRecursively() }
    }

    suspend fun addNote(note: Note) = db.notes().insert(note)
    suspend fun updateNote(note: Note) = db.notes().update(note)
    suspend fun deleteNote(note: Note) = db.notes().delete(note)

    private companion object { const val MAX_STEP = 5_000L }
}
