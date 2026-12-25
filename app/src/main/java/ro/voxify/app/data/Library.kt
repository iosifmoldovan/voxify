package ro.voxify.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ro.voxify.core.Backup
import ro.voxify.core.BackupBook
import ro.voxify.core.BackupDay
import ro.voxify.core.BackupNote
import ro.voxify.core.Block
import ro.voxify.core.BlockKind
import ro.voxify.core.BookContent
import ro.voxify.core.BookIndex
import ro.voxify.core.Chapter
import ro.voxify.core.Chunk
import ro.voxify.core.DocxParser
import ro.voxify.core.EpubParser
import ro.voxify.core.Language
import ro.voxify.core.Lang
import ro.voxify.core.Narration
import ro.voxify.core.OcrPage
import ro.voxify.core.OcrPages
import ro.voxify.core.PdfCleaner
import ro.voxify.core.PdfOutlineItem
import ro.voxify.core.Position
import ro.voxify.core.ProtectedBookException
import ro.voxify.core.ReadingPlan
import ro.voxify.core.Relocation
import ro.voxify.core.TextEdit
import ro.voxify.core.TxtParser
import ro.voxify.core.UnreadableBookException

/** A book opened for reading or listening. */
class OpenBook(val id: String, val content: BookContent, private val words: Map<String, String> = emptyMap()) {
    val index = BookIndex(content)
    private val chunks = HashMap<Int, List<Chunk>>()

    @Synchronized
    fun chunks(chapter: Int): List<Chunk> = chunks.getOrPut(chapter) { Narration.chunks(content, chapter, MAX_CHUNK, words) }

    private companion object { const val MAX_CHUNK = 800 }
}

data class ImportProgress(val name: String, val progress: Float?)

sealed interface ImportResult {
    data class Done(val bookId: String, val note: String?) : ImportResult
    data class Failed(val message: String) : ImportResult
}

enum class Source { EYES, EARS }

/** [missing] are books that are in the backup but not in the library. */
class RestoreResult(val books: Int, val notes: Int, val missing: List<String>)

class Library(
    private val context: Context,
    private val db: VoxifyDb,
    private val scope: CoroutineScope,
    /** How the reader wants certain words to be said. */
    private val words: suspend () -> Map<String, String> = { emptyMap() },
    /** Called with every new book that is only pictures of pages. */
    private val onScanned: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val root = File(context.filesDir, "books")
    private val loadLock = Mutex()
    private val moveLock = Mutex()
    private val editLock = Mutex()
    /** The book being heard and the one being looked at, so that neither is read from disk again and again. */
    private val opened = object : LinkedHashMap<String, OpenBook>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OpenBook>) = size > 2
    }
    private val backupLock = Mutex()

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
    /** Text recognised on pictures of pages, one file for each page. */
    fun recognised(id: String) = File(dir(id), "ocr")
    private fun pictures(id: String) = File(dir(id), "pictures.txt")
    /** The pages of [book] whose text is still to be recognised. */
    fun toRecognise(book: Book, pageCount: Int): List<Int> =
        if (!book.hasText) (0 until pageCount).toList()
        else pictures(book.id).takeIf { it.exists() }?.readText()?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty().filter { it < pageCount }
    fun image(id: String, name: String) = File(dir(id), "images/$name")

    suspend fun open(id: String): OpenBook? = loadLock.withLock {
        opened[id] ?: withContext(Dispatchers.IO) {
            val file = File(dir(id), "content.json")
            if (!file.exists()) null else OpenBook(id, json.decodeFromString<BookContent>(file.readText()), words())
        }?.also { opened[id] = it }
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

    /** Text shared from another app becomes a book of its own. */
    fun importText(title: String?, text: String) = scope.launch {
        val clean = text.trim()
        if (clean.isEmpty() || clean.none { it.isWhitespace() } && "://" in clean) {
            results.send(ImportResult.Failed("Am primit doar un link, nu un text. Partajează textul articolului sau un fișier."))
            return@launch
        }
        val name = (title?.takeIf { it.isNotBlank() } ?: clean.lineSequence().first()).replace(Regex("[^\\p{L}\\p{N} ,_-]+"), " ").trim().take(60).trim().ifEmpty { "Text partajat" }
        tidying.join()
        val folder = File(context.cacheDir, "shared-${UUID.randomUUID()}")
        try {
            val file = withContext(Dispatchers.IO) { folder.mkdirs(); File(folder, "$name.txt").apply { writeText(clean) } }
            importOne(Uri.fromFile(file))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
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
                ImportResult.Done(id, if (book.hasText) null else "PDF-ul conține poze ale paginilor. Recunosc textul acum; între timp îl poți citi, iar la final îl poți și asculta.")
            } catch (e: Throwable) {
                dir.deleteRecursively()
                if (e is kotlinx.coroutines.CancellationException) throw e
                ImportResult.Failed("$name: ${explain(e)}")
            }
        }
        _import.value = null
        if (result is ImportResult.Done && db.books().get(result.bookId)?.let { !it.hasText || it.picturePages > 0 } == true) onScanned(result.bookId)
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
        var picturePages = 0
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
                if (hasText && raw.pictures.isNotEmpty()) {
                    picturePages = raw.pictures.size
                    pictures(id).writeText(raw.pictures.joinToString(","))
                }
                val lang = Language.detect(cleaner.sample)
                val chapters = if (hasText) cleaner.clean(lang)
                else listOf(Chapter("Pagini", raw.pages.indices.map { Block(BlockKind.IMAGE, "", page = it) }))
                val title = raw.title.takeIf { it.length > 2 && !it.contains("Microsoft Word", true) && !Regex("\\.(docx?|indd|qxd|pdf|rtf)$", RegexOption.IGNORE_CASE).containsMatchIn(it) && it != "untitled" }
                ro.voxify.core.ParsedBook(BookContent(title ?: fallback, raw.author, lang, chapters), null)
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
            hasCover = picture != null, hasText = hasText, totalChars = total, addedAt = System.currentTimeMillis(), picturePages = picturePages,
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
            head.count { it == 0.toByte() } > head.size / 4 && !isUtf16(head) -> throw UnreadableBookException("Binary file")
            else -> BookFormat.TXT
        }
    }

    private fun isUtf16(head: ByteArray) = head.size > 1 &&
        (head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() || head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte())

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Carte"

    /** Saves the shared position; small steps forward count towards the reading plan, jumps do not. */
    suspend fun moveTo(id: String, position: Position, source: Source, hasText: Boolean? = null) = moveLock.withLock {
        val book = db.books().get(id) ?: return@withLock
        // A page noted just before the text was recognised would now mean a paragraph.
        if (hasText != null && hasText != book.hasText) return@withLock
        val done = place(book, position, System.currentTimeMillis()) ?: return@withLock
        val step = done - book.doneChars
        if (step in 1..MAX_STEP) {
            db.days().add(LocalDate.now().toEpochDay(), id, if (source == Source.EYES) step else 0, if (source == Source.EARS) step else 0)
        }
        if (book.finishedAt == null && done >= book.totalChars && done > 0) db.books().finish(id, System.currentTimeMillis())
    }

    /** Call with [moveLock] held. Returns how much of the book lies before [position]; null when the book cannot be opened. */
    private suspend fun place(book: Book, position: Position, now: Long): Long? {
        val done = if (book.hasText) (open(book.id) ?: return null).index.charsBefore(position)
        else position.block * ReadingPlan.CHARS_PER_PAGE
        db.books().move(book.id, position.chapter, position.block, position.offset, done, now)
        return done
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
        val fresh = OpenBook(id, content, words())
        loadLock.withLock { opened[id] = fresh }
        db.books().get(id)?.takeIf { it.hasText }?.let { db.books().resize(id, fresh.index.total, fresh.index.charsBefore(it.position)) }
        revision.value++
    }

    /** Pronunciations have changed; open books say them the new way from here on. */
    suspend fun respell() {
        loadLock.withLock { opened.clear() }
        revision.value++
    }

    /** Gives a scanned book the text recognised on its [pages]. False when they hold too little of it. */
    suspend fun addText(id: String, pages: List<OcrPage>, outline: List<PdfOutlineItem> = emptyList()): Boolean = editLock.withLock {
        val book = db.books().get(id) ?: return@withLock false
        if (book.hasText) return@withLock true
        val content = withContext(Dispatchers.Default) {
            val cleaner = PdfCleaner(OcrPages.toPdf(pages), outline)
            if (!cleaner.hasText) return@withContext null
            val lang = Language.detect(cleaner.sample)
            BookContent(book.title, book.author, lang, cleaner.clean(lang)).takeIf { BookIndex(it).total > 0 }
        } ?: return@withLock false
        store(id, content)
        moveLock.withLock {
            val now = db.books().get(id) ?: return@withLock
            val index = BookIndex(content)
            val at = if (now.block == 0) Position() else firstOn(content, now.block)
            db.books().gainText(id, content.lang, index.total, index.charsBefore(at), at.chapter, at.block)
        }
        true
    }

    /**
     * Builds a printed PDF again with the text recognised on its [scanned] pages. The reading place, notes and corrections
     * of what the voice reads stay on their words. False when the pictures held no text worth reading.
     */
    suspend fun addPages(id: String, scanned: Map<Int, OcrPage>): Boolean = editLock.withLock {
        val book = db.books().get(id) ?: return@withLock false
        val old = open(id)?.content ?: return@withLock false
        val raw = withContext(Dispatchers.IO) { PdfExtractor.read(context, source(book)) }
        val pages = withContext(Dispatchers.Default) { OcrPages.merge(raw.pages, scanned) }
        if (pages === raw.pages) {
            db.books().picturesRead(id)
            return@withLock false
        }
        val (content, places) = withContext(Dispatchers.Default) {
            val built = PdfCleaner(pages, raw.outline).clean(old.lang).map { c -> c.copy(blocks = c.blocks.toMutableList()) }
            val places = Relocation(old, old.copy(chapters = built))
            old.chapters.forEachIndexed { c, chapter ->
                chapter.blocks.forEachIndexed { b, block ->
                    if (block.readAloud != null) places.exact(Position(c, b))?.let { p ->
                        (built[p.chapter].blocks as MutableList<Block>).let { it[p.block] = it[p.block].copy(readAloud = block.readAloud) }
                    }
                }
            }
            old.copy(chapters = built) to places
        }
        for (note in db.notes().of(id).first()) {
            val from = places.exact(note.position)
            val to = places.exact(Position(note.chapter, note.endBlock, note.end))
            db.notes().update(
                if (from != null && to != null && from.chapter == to.chapter && from <= to) note.copy(chapter = from.chapter, block = from.block, start = from.offset, endBlock = to.block, end = to.offset)
                else places.near(note.position).let { note.copy(chapter = it.chapter, block = it.block, start = it.offset, endBlock = it.block, end = it.offset) },
            )
        }
        store(id, content)
        moveLock.withLock {
            val now = db.books().get(id) ?: return@withLock
            val index = BookIndex(content)
            val at = places.near(now.position)
            db.books().rebuilt(id, index.total, index.charsBefore(at), at.chapter, at.block, at.offset)
        }
        true
    }

    /** Replaces the text of one paragraph; highlights and the reading place stay on their words. */
    suspend fun correct(id: String, chapter: Int, block: Int, text: String) = editLock.withLock {
        val clean = text.trim()
        val current = open(id)?.content ?: return@withLock
        val old = current.chapters.getOrNull(chapter)?.blocks?.getOrNull(block)?.text ?: return@withLock
        if (clean.isEmpty() || clean == old) return@withLock
        val edit = TextEdit(old, clean)
        for (note in db.notes().of(id).first()) {
            if (note.chapter != chapter || block !in setOf(note.block, note.endBlock)) continue
            db.notes().update(
                note.copy(start = if (note.block == block) edit.moved(note.start) else note.start, end = if (note.endBlock == block) edit.moved(note.end) else note.end),
            )
        }
        moveLock.withLock { db.books().get(id)?.let { if (it.chapter == chapter && it.block == block) db.books().shift(id, edit.moved(it.offset)) } }
        store(
            id,
            current.copy(chapters = current.chapters.mapIndexed { c, ch -> if (c != chapter) ch else ch.copy(blocks = ch.blocks.mapIndexed { b, bl -> if (b == block) bl.copy(text = clean) else bl }) }),
        )
    }

    private fun firstOn(content: BookContent, page: Int): Position {
        content.chapters.forEachIndexed { c, chapter ->
            val b = chapter.blocks.indexOfFirst { (it.page ?: -1) >= page }
            if (b >= 0) return Position(c, b)
        }
        return Position(content.chapters.lastIndex, content.chapters.last().blocks.lastIndex)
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
        loadLock.withLock { opened.remove(book.id) }
        withContext(Dispatchers.IO) { dir(book.id).deleteRecursively() }
    }

    suspend fun addNote(note: Note) = db.notes().insert(note)
    suspend fun updateNote(note: Note) = db.notes().update(note)
    suspend fun deleteNote(note: Note) = db.notes().delete(note)

    // region Backup

    suspend fun backup(): Backup {
        val notes = db.notes().all().first().groupBy { it.bookId }
        val days = db.days().all().first().groupBy { it.bookId }
        return Backup(
            Backup.APP, Backup.VERSION, System.currentTimeMillis(),
            db.books().all().first().map { b ->
                BackupBook(
                    b.fingerprint, b.title, b.author, b.position, b.openedAt, b.finishedAt, b.hasText, b.goalDeadline, b.goalMinutes,
                    notes[b.id].orEmpty().map { BackupNote(it.kind.name, it.chapter, it.block, it.start, it.endBlock, it.end, it.quote, it.text, it.color, it.createdAt) },
                    days[b.id].orEmpty().map { BackupDay(it.day, it.readChars, it.heardChars) },
                )
            },
        )
    }

    /** Adds what is missing and never takes anything away, so the same backup can be brought back twice. */
    suspend fun restore(backup: Backup): RestoreResult = backupLock.withLock {
        var notes = 0
        val missing = ArrayList<String>()
        for (saved in backup.books) {
            val book = db.books().byFingerprint(saved.fingerprint)
            if (book == null) { missing += saved.title; continue }
            val present = db.notes().of(book.id).first().map { it.copy(id = 0) }.toSet()
            for (n in saved.notes) {
                val kind = NoteKind.entries.firstOrNull { it.name == n.kind } ?: continue
                val note = Note(0, book.id, kind, n.chapter, n.block, n.start, n.endBlock, n.end, n.quote, n.text, n.color, n.createdAt)
                if (note !in present) { db.notes().insert(note); notes++ }
            }
            for (d in saved.days) {
                db.days().begin(DayLog(d.day, book.id))
                db.days().raise(d.day, book.id, d.read, d.heard)
            }
            if (book.goal == null) db.books().setGoal(book.id, saved.goalDeadline, saved.goalMinutes)
            if (book.finishedAt == null && saved.finishedAt != null) db.books().finish(book.id, saved.finishedAt)
            val at = saved.openedAt
            if (at != null && at > (book.openedAt ?: 0) && saved.hasText == book.hasText) moveLock.withLock { place(book, saved.position, at) }
        }
        RestoreResult(backup.books.size - missing.size, notes, missing)
    }

    suspend fun writeBackup(uri: Uri) {
        val text = backup().encode()
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")
            out.use { it.write(text.toByteArray()) }
        }
    }

    /** Null when the file is not a backup. */
    suspend fun readBackup(uri: Uri): RestoreResult? {
        val text = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No stream")
            input.use { it.readBytes().decodeToString() }
        }
        return Backup.decode(text)?.let { restore(it) }
    }

    // endregion

    private companion object { const val MAX_STEP = 5_000L }
}
