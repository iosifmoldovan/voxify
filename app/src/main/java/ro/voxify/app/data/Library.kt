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
import java.util.Base64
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ro.voxify.app.tr
import ro.voxify.core.Article
import ro.voxify.core.AudioChapters
import ro.voxify.core.AudioMark
import ro.voxify.core.AudioTrack
import ro.voxify.core.Backup
import ro.voxify.core.BackupBook
import ro.voxify.core.BackupDay
import ro.voxify.core.BackupGone
import ro.voxify.core.BackupNote
import ro.voxify.core.BackupNotebook
import ro.voxify.core.BackupPageInk
import ro.voxify.core.BackupSheet
import ro.voxify.core.Ink
import ro.voxify.core.InkPicture
import ro.voxify.core.Bible
import ro.voxify.core.Block
import ro.voxify.core.BlockKind
import ro.voxify.core.BookContent
import ro.voxify.core.BookIndex
import ro.voxify.core.Chapter
import ro.voxify.core.Chunk
import ro.voxify.core.DocxParser
import ro.voxify.core.EpubParser
import ro.voxify.core.FileName
import ro.voxify.core.Named
import ro.voxify.core.PdfPage
import ro.voxify.core.ShelfPassage
import ro.voxify.core.ShelfText
import ro.voxify.core.TitlePage
import ro.voxify.core.BookTopic
import ro.voxify.core.Language
import ro.voxify.core.Lang
import ro.voxify.core.Narration
import ro.voxify.core.ChunkSize
import ro.voxify.app.voice.Narrator
import ro.voxify.core.NaturalOrder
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
    private val chunks = HashMap<Pair<Int, Boolean>, List<Chunk>>()

    /** [short] pieces are for a voice that works on the phone: the first sentence must not wait for a whole page. */
    @Synchronized
    fun chunks(chapter: Int, short: Boolean = false): List<Chunk> = chunks.getOrPut(chapter to short) {
        content.audio?.let { Narration.recording(chapter, it[chapter].durationMs) } ?: Narration.chunks(content, chapter, if (short) SHORT else LONG, words)
    }

    /** How long a chapter takes at normal speed, before all of it is recorded. */
    fun estimatedMs(chapter: Int): Long =
        content.audio?.let { it[chapter].durationMs } ?: (index.chapterLength(chapter) / Chunk.CHARS_PER_SECOND * 1000).toLong()

    private companion object {
        val LONG = ChunkSize(800)
        val SHORT = ChunkSize(max = 400, target = 140, opening = 90, sentencePause = Narrator.SENTENCE_PAUSE)
    }
}

data class ImportProgress(val name: String, val progress: Float?)

sealed interface ImportResult {
    data class Done(val bookId: String, val note: String?) : ImportResult
    data class Failed(val message: String) : ImportResult
}

/** What was found in one book; [all] may be more than the [passages] that are kept. */
class ShelfHit(val book: Book, val passages: List<ShelfPassage>, val all: Int)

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
    private val probe: AudioProbe = PhoneAudioProbe(context),
    private val onScanned: (String) -> Unit = {},
    /** Remembers which category stands for which topic. */
    private val settings: SettingsStore? = null,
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
    private val pages = WebPages()
    val voice = VoiceNotes(context)
    private val shareLock = Mutex()

    val books = db.books().all()
    val notes = db.notes().all()
    val days = db.days().all()
    val collections = db.collections().all()
    val collectionBooks = db.collections().books()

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
    fun recording(id: String, name: String) = File(dir(id), "tracks/$name")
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
        val (recordings, texts) = uris.partition(::isRecording)
        texts.forEach { importOne(it) }
        if (recordings.isNotEmpty()) importRecordings(recordings)
    }

    private fun isRecording(uri: Uri) =
        runCatching { context.contentResolver.getType(uri) }.getOrNull()?.startsWith("audio/") == true || recordingName.containsMatchIn(displayName(uri))

    private class Recorded(val uri: Uri, val name: String, val tags: AudioTags)

    /** Files of the same album are the chapters of one book; a file with its own chapters is a book by itself. */
    private suspend fun importRecordings(uris: List<Uri>) {
        _import.value = ImportProgress(displayName(uris.first()), null)
        val files = withContext(Dispatchers.IO) { uris.map { Recorded(it, displayName(it), probe.read(it)) } }
        val order = compareBy<Recorded> { it.tags.disc }.thenBy { it.tags.track }.thenBy(NaturalOrder) { it.name }
        files.groupBy { f -> f.tags.album?.lowercase() ?: if (f.name.endsWith(".m4b", true) || f.tags.durationMs > WHOLE_BOOK_MS) f.name else "" }
            .values.forEach { importBook(it.sortedWith(order)) }
    }

    private suspend fun importBook(files: List<Recorded>) {
        val id = UUID.randomUUID().toString()
        val folder = dir(id)
        val name = files.first().name
        val result = withContext(Dispatchers.IO) {
            try {
                if (files.any { protectedName.containsMatchIn(it.name) }) throw ProtectedBookException()
                val tracks = File(folder, "tracks").apply { mkdirs() }
                val digest = MessageDigest.getInstance("SHA-256")
                val chapters = ArrayList<Chapter>()
                val audio = ArrayList<AudioTrack>()
                files.forEachIndexed { i, f ->
                    _import.value = ImportProgress(f.name, i.toFloat() / files.size)
                    if (f.tags.durationMs <= 0) throw UnreadableBookException("No length")
                    val file = File(tracks, "%03d.%s".format(java.util.Locale.ROOT, i, f.name.substringAfterLast('.', "audio").lowercase().take(5)))
                    copy(f.uri, file, digest)
                    for ((title, from, to) in chaptersOf(f, file, i, files.size)) {
                        chapters += Chapter(title, listOf(Block(BlockKind.PARAGRAPH, "")))
                        audio += AudioTrack(file.name, from, to)
                    }
                }
                val fingerprint = digest.digest().joinToString("") { "%02x".format(it) }
                db.books().byFingerprint(fingerprint)?.let {
                    folder.deleteRecursively()
                    return@withContext ImportResult.Done(it.id, tr("„${it.title}” este deja în bibliotecă.", "“${it.title}” is already in your library."))
                }
                val tags = files.first().tags
                val title = tags.album ?: tags.title.takeIf { files.size == 1 } ?: bookName(name)
                val content = BookContent(title, tags.author.orEmpty(), Lang.RO, chapters, audio)
                File(folder, "content.json").writeText(json.encodeToString(BookContent.serializer(), content))
                val picture = files.firstNotNullOfOrNull { it.tags.cover }?.let(::decodeCover)
                picture?.let { bmp -> File(folder, "cover.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
                db.books().insert(
                    Book(
                        id = id, title = content.title, author = content.author, lang = content.lang, format = BookFormat.AUDIO, fingerprint = fingerprint,
                        hasCover = picture != null, hasText = true, totalChars = BookIndex(content).total, addedAt = System.currentTimeMillis(),
                    ),
                )
                ImportResult.Done(id, null)
            } catch (e: Throwable) {
                folder.deleteRecursively()
                if (e is kotlinx.coroutines.CancellationException) throw e
                ImportResult.Failed("$name: ${explain(e)}")
            }
        }
        _import.value = null
        results.send(result)
    }

    private fun chaptersOf(f: Recorded, file: File, number: Int, count: Int): List<Triple<String, Long, Long>> {
        val marks = AudioChapters.read(file).filter { it.startMs < f.tags.durationMs - 500 }
        if (marks.size < 2) return listOf(Triple(f.tags.title.takeIf { count > 1 && it != f.tags.album } ?: if (count > 1) bookName(f.name) else tr("Înregistrarea", "Recording"), 0L, f.tags.durationMs))
        // What comes before the first mark must not be lost.
        val all = if (marks[0].startMs > 1_000) listOf(AudioMark(tr("Început", "Opening"), 0)) + marks else listOf(marks[0].copy(startMs = 0)) + marks.drop(1)
        return all.mapIndexed { i, m -> Triple(m.title.ifBlank { tr("Capitolul ${i + 1}", "Chapter ${i + 1}") }, m.startMs, all.getOrNull(i + 1)?.startMs ?: f.tags.durationMs) }
    }

    private fun copy(uri: Uri, file: File, digest: MessageDigest) {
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
    }

    private fun bookName(name: String) = name.substringBeforeLast('.').let { if (FileName.isRaw(it)) FileName.title(it) else it }.replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { tr("Carte fără titlu", "Untitled book") }

    /** Text shared from another app becomes a book of its own. */
    fun importText(title: String?, text: String) = scope.launch {
        val clean = text.trim()
        if (clean.isEmpty()) return@launch
        Article.link(clean)?.let { importPage(it); return@launch }
        val name = (title?.takeIf { it.isNotBlank() } ?: clean.lineSequence().first()).replace(Regex("[^\\p{L}\\p{N} ,_-]+"), " ").trim().take(60).trim().ifEmpty { tr("Text partajat", "Shared text") }
        tidying.join()
        val folder = File(context.cacheDir, "shared-${UUID.randomUUID()}")
        try {
            val file = withContext(Dispatchers.IO) { folder.mkdirs(); File(folder, "$name.txt").apply { writeText(clean) } }
            importOne(Uri.fromFile(file))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    /** An article from the web, or the file behind a link. */
    private suspend fun importPage(url: String) {
        tidying.join()
        _import.value = ImportProgress(tr("Articolul", "The article"), null)
        val folder = File(context.cacheDir, "page-${UUID.randomUUID()}")
        try {
            val file = withContext(Dispatchers.IO) { folder.mkdirs(); pages.fetch(url, folder) }
            importOne(Uri.fromFile(file), tr("Articolul este în bibliotecă.", "The article is in your library."))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            results.send(ImportResult.Failed(if (e is WebPages.NoArticle) tr("Nu am găsit un articol pe pagina aceasta. Poate cere abonament sau cont.", "No article was found on this page. It may need a subscription or an account.") else tr("Pagina nu a putut fi deschisă. Verifică internetul și încearcă din nou.", "The page couldn't be opened. Check your internet connection and try again.")))
        } finally {
            _import.value = null
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    /** The Bible among the books, if there is one. References in all books lead to it. */
    val bibleId = MutableStateFlow<String?>(null)
    private fun findBible() { bibleId.value = root.listFiles()?.filter { File(it, BIBLE).exists() && File(it, "content.json").exists() }?.maxByOrNull { it.lastModified() }?.name }
    init { scope.launch(Dispatchers.IO) { tidying.join(); findBible() } }

    /** Pages of paper, photographed one after the other into a PDF, become a book whose text is recognised. */
    fun importPhotos(uri: Uri) = scope.launch {
        tidying.join()
        val day = java.time.format.DateTimeFormatter.ofPattern("d MMM, HH.mm", ro.voxify.app.Texts.locale).format(java.time.LocalDateTime.now())
        importOne(uri, name = tr("Pagini fotografiate, $day", "Photographed pages, $day") + ".pdf", ownName = true)
    }

    /** With [ownName] the book is called [name] whatever the file says. */
    private suspend fun importOne(uri: Uri, done: String? = null, name: String = displayName(uri), ownName: Boolean = false) {
        _import.value = ImportProgress(name, null)
        val id = UUID.randomUUID().toString()
        val dir = dir(id)
        val result = withContext(Dispatchers.IO) {
            try {
                dir.mkdirs()
                val file = File(dir, "source")
                val digest = MessageDigest.getInstance("SHA-256")
                copy(uri, file, digest)
                val fingerprint = digest.digest().joinToString("") { "%02x".format(it) }
                db.books().byFingerprint(fingerprint)?.let {
                    dir.deleteRecursively()
                    return@withContext ImportResult.Done(it.id, tr("„${it.title}” este deja în bibliotecă.", "“${it.title}” is already in your library."))
                }
                val book = parse(id, file, name, fingerprint, ownName)
                db.books().insert(book)
                ImportResult.Done(id, if (File(dir, BIBLE).exists()) bibleNote(File(dir, BIBLE).readText()) else if (book.hasText) done else tr("PDF-ul conține poze ale paginilor. Recunosc textul acum; între timp îl poți citi, iar la final îl poți și asculta.", "This PDF is made of page pictures. Its text is being recognised now; you can read it meanwhile, and listen to it once that is done."))
            } catch (e: Throwable) {
                dir.deleteRecursively()
                if (e is kotlinx.coroutines.CancellationException) throw e
                ImportResult.Failed("$name: ${explain(e)}")
            }
        }
        _import.value = null
        if (result is ImportResult.Done) withContext(Dispatchers.IO) { findBible() }
        if (result is ImportResult.Done) place(result.bookId)
        if (result is ImportResult.Done && db.books().get(result.bookId)?.let { !it.hasText || it.picturePages > 0 } == true) onScanned(result.bookId)
        results.send(result)
    }

    private fun bibleNote(missing: String) = tr("Biblia este gata: 66 de cărți, pe versete. Trimiterile din toate cărțile duc acum la ea.", "The Bible is ready: 66 books, verse by verse. References in all your books now open it.") +
        if (missing.isEmpty()) "" else tr(" În PDF nu am găsit numărul pentru: ${missing.split(", ").let { if (it.size > 6) it.take(6).joinToString(", ") + " și încă ${it.size - 6}" else it.joinToString(", ") }}.", " These have no verse number in the PDF: ${missing.split(", ").let { if (it.size > 6) it.take(6).joinToString(", ") + " and ${it.size - 6} more" else it.joinToString(", ") }}.")

    private fun explain(e: Throwable) = if (e is IOException && context.filesDir.usableSpace < 50L * 1024 * 1024) tr("nu mai este loc pe telefon.", "the phone is out of space.") else when (e) {
        is ProtectedBookException -> tr("cartea este protejată (DRM) și nu poate fi deschisă în altă aplicație.", "the book is protected (DRM) and can't be opened in another app.")
        is InvalidPasswordException -> tr("PDF-ul are parolă. Salvează o copie fără parolă și încearcă din nou.", "the PDF has a password. Save a copy without it and try again.")
        is MobiException -> tr("formatul Kindle/MOBI nu este acceptat. Convertește cartea în EPUB, de exemplu cu programul Calibre.", "Kindle/MOBI files are not supported. Convert the book to EPUB, for example with Calibre.")
        is OutOfMemoryError -> tr("fișierul este prea mare pentru memoria telefonului.", "the file is too large for the phone's memory.")
        else -> tr("nu am putut citi fișierul. Aplicația acceptă EPUB, PDF, DOCX, TXT, MP3 și M4B.", "the file couldn't be read. The app accepts EPUB, PDF, DOCX, TXT, MP3 and M4B.")
    }

    private class MobiException : Exception()

    private fun parse(id: String, file: File, name: String, fingerprint: String, ownName: Boolean = false): Book {
        val dir = dir(id)
        val fallback = if (ownName) name.substringBeforeLast('.') else bookName(name)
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
            BookFormat.AUDIO -> throw UnreadableBookException("A recording has no text")
            BookFormat.PDF -> run {
                val raw = PdfExtractor.read(context, file) { _import.value = ImportProgress(name, it) }
                val bible = if (Bible.isBible(raw.pages)) Bible.read(raw.pages, "Biblia", if (raw.pages.take(4).any { p -> p.lines.any { "Cornilescu" in it.text } }) "Dumitru Cornilescu" else raw.author) else null
                if (bible != null) {
                    File(dir, BIBLE).writeText(bible.missing.joinToString(", ") { it.label })
                    return@run ro.voxify.core.ParsedBook(bible.content, null)
                }
                val cleaner = PdfCleaner(raw.pages, raw.outline)
                hasText = cleaner.hasText
                if (hasText && raw.pictures.isNotEmpty()) {
                    picturePages = raw.pictures.size
                    pictures(id).writeText(raw.pictures.joinToString(","))
                }
                val lang = Language.detect(cleaner.sample)
                val chapters = if (hasText) cleaner.clean(lang)
                else listOf(Chapter(tr("Pagini", "Pages"), raw.pages.indices.map { Block(BlockKind.IMAGE, "", page = it) }))
                val named = if (ownName) Named(fallback, "") else name(raw.pages, name)
                val title = raw.title.takeIf { !ownName && it.length > 2 && !it.contains("Microsoft Word", true) && !FileName.isRaw(it) && it.lowercase() != "untitled" } ?: named.title.ifEmpty { fallback }
                // Whoever set the pages is often written down as the author, so a name on the cover comes first.
                val author = named.author.ifEmpty { raw.author.takeUnless { ownName || it.lowercase() in nobody }.orEmpty() }
                // Pictures of pages tell their name once they are read.
                if (hasText || ownName) File(dir, NAMED).createNewFile()
                ro.voxify.core.ParsedBook(BookContent(title, author, lang, chapters), null)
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

    /** What the first pages say, helped by the name of the [file] and by the headers of some of the other pages. */
    private fun name(pages: List<PdfPage>, file: String): Named =
        runCatching { TitlePage(pages.take(FRONT), pages.drop(FRONT).let { rest -> rest.filterIndexed { i, _ -> i % (rest.size / 40 + 1) == 0 } }, file.substringBeforeLast('.')).find() }.getOrDefault(Named("", ""))

    /** Books added before the app looked at their first pages. A title that somebody wrote stays, and so does an author. */
    private val renaming = scope.launch(Dispatchers.IO) {
        tidying.join()
        for (book in db.books().all().first()) {
            val mark = File(dir(book.id), NAMED)
            if (book.format != BookFormat.PDF || !book.hasText || mark.exists() || File(dir(book.id), BIBLE).exists()) continue
            if (book.author.isBlank() || FileName.isRaw(book.title)) runCatching {
                val scans = recognised(book.id)
                val pages = if (scans.exists() && book.picturePages == 0) OcrPages.toPdf(scans.listFiles().orEmpty().filter { it.name.endsWith(".json") }.sortedBy { it.name.substringBefore('.').toIntOrNull() ?: 0 }.map { json.decodeFromString(OcrPage.serializer(), it.readText()) })
                else PdfLines(context, source(book)).use { pdf -> (0 until pdf.doc.numberOfPages).let { all -> all.filter { it < FRONT || it % (all.last / 40 + 1) == 0 } }.map(pdf::page) }
                rename(book.id, name(pages, book.title))
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            runCatching { mark.createNewFile() }
        }
    }

    private suspend fun rename(id: String, named: Named) {
        val book = db.books().get(id) ?: return
        val title = if (FileName.isRaw(book.title)) named.title.ifEmpty { FileName.title(book.title) } else book.title
        val author = book.author.ifBlank { named.author }
        if (title != book.title || author != book.author) describe(book, title, author, book.lang)
    }

    // region Searching all books

    /** Goes through the books, those opened last first, and tells after each what has been found so far. */
    fun search(wanted: String): Flow<List<ShelfHit>> = flow {
        val hits = ArrayList<ShelfHit>()
        for (book in db.books().all().first()) {
            if (book.isAudio || !book.hasText) continue
            val (some, all) = runCatching { shelfText(book.id)?.useLines { ShelfText.find(it, wanted, MOST_PASSAGES) } }.getOrNull() ?: continue
            if (all > 0) { hits += ShelfHit(book, some, all); emit(hits.toList()) }
            kotlinx.coroutines.yield()
        }
        emit(hits.toList())
    }.flowOn(Dispatchers.IO)

    /** The text of a book made ready for searching. It is made once, and again when the text changes. */
    private fun shelfText(id: String): File? {
        val file = File(dir(id), SHELF)
        if (file.exists()) return file
        val content = File(dir(id), "content.json").takeIf { it.exists() } ?: return null
        val temp = File(dir(id), "$SHELF.${UUID.randomUUID()}")
        temp.writeText(ShelfText.write(json.decodeFromString<BookContent>(content.readText())))
        temp.renameTo(file)
        return file
    }

    // endregion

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
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: tr("Carte", "Book")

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
            File(dir(id), SHELF).delete()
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
    }.also { found -> if (found && !File(dir(id), NAMED).exists()) { rename(id, withContext(Dispatchers.Default) { name(OcrPages.toPdf(pages), db.books().get(id)?.title.orEmpty()) }); withContext(Dispatchers.IO) { File(dir(id), NAMED).createNewFile() } } }.also { found -> if (found) place(id) }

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
        withContext(Dispatchers.IO) { dir(book.id).deleteRecursively(); findBible() }
    }

    suspend fun addNote(note: Note) = db.notes().insert(note)
    suspend fun updateNote(note: Note) = db.notes().update(note.copy(updatedAt = System.currentTimeMillis()))
    suspend fun deleteNote(note: Note) {
        db.ink().put(Gone(note.uid, System.currentTimeMillis()))
        db.notes().delete(note)
        if (note.audio.isNotEmpty()) withContext(Dispatchers.IO) { voice.file(note.audio).delete() }
    }
    /** Keeps a spoken note at once and writes down its words when they are known. Returns whether they are. */
    suspend fun addSpoken(note: Note): Boolean {
        val id = db.notes().insert(note)
        val words = voice.words(note.audio) ?: return false
        db.notes().fill(id, words.replaceFirstChar { it.uppercase() }, System.currentTimeMillis())
        return true
    }
    private val naming = scope.launch {
        db.notes().nameOld()
        withContext(Dispatchers.IO) { voice.keepOnly(db.notes().recordings().toSet()) }
    }

    // region Backup

    suspend fun backup(): Backup {
        naming.join()
        val written = db.ink().pages().groupBy { it.bookId }
        val notebooks = db.ink().notebooks().first().map { n ->
            BackupNotebook(n.uid, n.title, n.book, n.createdAt, n.updatedAt, db.ink().sheetsOf(n.id).map { BackupSheet(it.uid, it.place, it.paper, it.ink, it.words, it.updatedAt) })
        }
        val notes = db.notes().all().first().groupBy { it.bookId }
        val days = db.days().all().first().groupBy { it.bookId }
        val names = collections.first().associate { it.id to it.name }
        val shelves = collectionBooks.first().groupBy({ it.bookId }, { names[it.collectionId] })
        return Backup(
            Backup.APP, Backup.VERSION, System.currentTimeMillis(),
            db.books().all().first().map { b ->
                BackupBook(
                    b.fingerprint, b.title, b.author, b.position, b.openedAt, b.finishedAt, b.hasText, b.goalDeadline, b.goalMinutes,
                    b.favorite, b.speed, shelves[b.id].orEmpty().filterNotNull(),
                    notes[b.id].orEmpty().map { BackupNote(it.kind.name, it.chapter, it.block, it.start, it.endBlock, it.end, it.quote, it.text, it.color, it.createdAt, it.uid, it.style, it.tags, it.updatedAt) },
                    days[b.id].orEmpty().map { BackupDay(it.day, it.readChars, it.heardChars) },
                    written[b.id].orEmpty().map { BackupPageInk(it.page, it.ink, it.words, it.updatedAt) },
                )
            },
            notebooks, db.ink().gone().map { BackupGone(it.uid, it.at) },
            withContext(Dispatchers.IO) { notebooks.pictures().associateWith { name -> runCatching { Base64.getEncoder().encodeToString(sheetPicture(name).readBytes()) }.getOrNull() }.filterValues { it != null }.mapValues { it.value!! } },
        )
    }

    private fun List<BackupNotebook>.pictures(): Set<String> =
        flatMap { it.sheets }.flatMap { Ink.decode(it.ink).orEmpty() }.filterIsInstance<InkPicture>().map { it.file }.toSet()

    /** A picture placed on a sheet. The name comes from ink, perhaps from another device, so it may not lead elsewhere. */
    fun sheetPicture(name: String) = File(File(context.filesDir, "pictures").apply { mkdirs() }, name.substringAfterLast('/').ifBlank { "none" })

    /**
     * Adds what is missing and takes what is newer, so the same backup can be brought back twice and two devices can share
     * one. Only what was deleted after it was last changed is taken away.
     */
    suspend fun restore(backup: Backup): RestoreResult = backupLock.withLock {
        naming.join()
        var notes = 0
        val dao = db.ink()
        val gone = dao.gone().associate { it.uid to it.at }.toMutableMap()
        for (g in backup.gone) if (g.at > (gone[g.uid] ?: 0)) { gone[g.uid] = g.at; dao.put(Gone(g.uid, g.at)) }
        fun isGone(uid: String, changed: Long) = (gone[uid] ?: 0) > changed
        val missing = ArrayList<String>()
        for (saved in backup.books) {
            val book = db.books().byFingerprint(saved.fingerprint)
            if (book == null) { missing += saved.title; continue }
            val present = db.notes().of(book.id).first().associateBy { it.uid }
            present.values.filter { isGone(it.uid, it.updatedAt) }.forEach { db.notes().delete(it) }
            for (n in saved.notes) {
                val kind = NoteKind.entries.firstOrNull { it.name == n.kind } ?: continue
                val uid = n.uid.ifEmpty { "${book.fingerprint}-${n.createdAt}-${n.start}-${n.end}" }
                val changed = maxOf(n.updatedAt, n.createdAt)
                val old = present[uid]
                if (isGone(uid, changed) || (old != null && old.updatedAt >= changed)) continue
                val note = Note(old?.id ?: 0, book.id, kind, n.chapter, n.block, n.start, n.endBlock, n.end, n.quote, n.text, n.color, n.createdAt, uid, n.style, n.tags, changed, old?.audio.orEmpty())
                // The text may be divided differently here; the place of a note this device has stays as it is.
                if (old != null) db.notes().update(note.copy(chapter = old.chapter, block = old.block, start = old.start, endBlock = old.endBlock, end = old.end)) else { db.notes().insert(note); notes++ }
            }
            for (p in saved.ink) if (p.updatedAt > (dao.page(book.id, p.page)?.updatedAt ?: 0) && Ink.decode(p.ink) != null) dao.put(PageInk(book.id, p.page, p.ink, p.words, p.updatedAt))
            for (d in saved.days) {
                db.days().begin(DayLog(d.day, book.id))
                db.days().raise(d.day, book.id, d.read, d.heard)
            }
            if (saved.favorite) setFavorite(book.id, true)
            if (book.speed == null && saved.speed != null) setSpeed(book.id, saved.speed)
            saved.collections.filter { it.isNotBlank() }.forEach { setInCollection(collection(it), book.id, true) }
            if (book.goal == null) db.books().setGoal(book.id, saved.goalDeadline, saved.goalMinutes)
            if (book.finishedAt == null && saved.finishedAt != null) db.books().finish(book.id, saved.finishedAt)
            val at = saved.openedAt
            if (at != null && at > (book.openedAt ?: 0) && saved.hasText == book.hasText) moveLock.withLock { place(book, saved.position, at) }
        }
        withContext(Dispatchers.IO) {
            for ((name, data) in backup.pictures) sheetPicture(name).let { if (!it.exists()) runCatching { it.writeBytes(Base64.getDecoder().decode(data)) } }
        }
        for (n in dao.notebooks().first()) {
            if (isGone(n.uid, n.updatedAt)) { dao.delete(n); continue }
            for (sheet in dao.sheetsOf(n.id)) if (isGone(sheet.uid, sheet.updatedAt)) dao.delete(sheet)
        }
        for (n in backup.notebooks) {
            if (isGone(n.uid, n.updatedAt)) continue
            val old = dao.notebook(n.uid)
            val id = old?.id ?: dao.insert(Notebook(0, n.uid, n.title, n.book, n.createdAt, n.updatedAt))
            if (old != null && n.updatedAt > old.updatedAt) dao.update(old.copy(title = n.title, book = n.book, updatedAt = n.updatedAt))
            for (saved in n.sheets) {
                val mine = dao.sheet(saved.uid)
                if (isGone(saved.uid, saved.updatedAt) || (mine != null && mine.updatedAt >= saved.updatedAt) || Ink.decode(saved.ink) == null) continue
                val sheet = Sheet(mine?.id ?: 0, saved.uid, id, saved.place, saved.paper, saved.ink, saved.words, saved.updatedAt)
                if (mine == null) dao.insert(sheet) else dao.update(sheet)
            }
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

    /** Meets the other devices in one file: takes what is new in it and leaves in it everything known here. False when it is something else. */
    suspend fun share(uri: Uri): Boolean = shareLock.withLock {
        val text = withContext(Dispatchers.IO) { (context.contentResolver.openInputStream(uri) ?: throw IOException("No stream")).use { it.readBytes().decodeToString() } }
        // A file that was just made is empty.
        val other = if (text.isBlank()) null else Backup.decode(text) ?: return@withLock false
        if (other != null) restore(other)
        val mine = backup().let { if (other != null) it.keeping(other) else it }
        if (other == null || mine.copy(createdAt = other.createdAt, version = other.version) != other) withContext(Dispatchers.IO) {
            (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")).use { it.write(mine.encode().toByteArray()) }
        }
        true
    }

    // endregion

    // region Shelves

    suspend fun setFavorite(id: String, favorite: Boolean) = db.books().setFavorite(id, favorite)
    suspend fun setSpeed(id: String, speed: Float?) = db.books().setSpeed(id, speed)

    /** Makes a collection, or finds the one with the same name. */
    suspend fun collection(name: String): Long =
        db.collections().all().first().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.id ?: db.collections().insert(Collection(name = name.trim()))
    suspend fun rename(collection: Collection, name: String) = db.collections().update(collection.copy(name = name.trim()))
    suspend fun delete(collection: Collection) = db.collections().delete(collection)
    suspend fun setInCollection(collectionId: Long, bookId: String, inside: Boolean) =
        CollectionBook(collectionId, bookId).let { if (inside) db.collections().add(it) else db.collections().remove(it) }

    /** Puts these books in one category and takes them out of the others; null leaves them in none. */
    suspend fun moveToCategory(books: kotlin.collections.Collection<String>, category: Long?) {
        for (id in books) {
            collectionBooks.first().filter { it.bookId == id && it.collectionId != category }.forEach { db.collections().remove(it) }
            if (category != null) db.collections().add(CollectionBook(category, id))
        }
    }

    private val placing = Mutex()

    /** Puts a book that is in no category where it seems to belong. False when that cannot be told. */
    suspend fun place(id: String): Boolean = placing.withLock {
        if (collectionBooks.first().any { it.bookId == id }) return@withLock false
        val book = db.books().get(id) ?: return@withLock false
        val content = runCatching { withContext(Dispatchers.IO) { json.decodeFromString<BookContent>(File(dir(id), "content.json").readText()) } }.getOrNull() ?: return@withLock false
        val topic = withContext(Dispatchers.Default) { BookTopic.of(content.copy(title = book.title, author = book.author)) } ?: return@withLock false
        val known = settings?.now()?.topics?.get(topic.name)
        val category = known?.takeIf { k -> collections.first().any { it.id == k } }
            ?: collection(tr(topic.ro, topic.en)).also { made -> settings?.update { it.copy(topics = it.topics + (topic.name to made)) } }
        db.collections().add(CollectionBook(category, id))
        true
    }

    /** Places all books that are in no category yet, and says how many it could. */
    suspend fun placeAll(): Int {
        val placed = collectionBooks.first().map { it.bookId }.toSet()
        return db.books().all().first().filter { it.id !in placed }.count { place(it.id) }
    }

    // endregion

    private companion object {
        const val MAX_STEP = 5_000L
        /** Marks the folder of a Bible; it holds the verses that were not found. */
        const val BIBLE = "bible.txt"
        /** Marks a book whose first pages were already searched for its title and author. */
        const val NAMED = "named"
        const val SHELF = "shelf.txt"
        const val MOST_PASSAGES = 40
        /** The pages at the front, where a book tells its name. */
        const val FRONT = 8
        val nobody = setOf("", "admin", "administrator", "user", "utilizator", "owner", "pc", "windows user", "unknown", "author", "autor", "microsoft office user")
        /** A single file this long is a book rather than a chapter. */
        const val WHOLE_BOOK_MS = 90 * 60_000L
        val recordingName = Regex("\\.(mp3|m4a|m4b|aac|ogg|oga|opus|flac|wav|aax?)$", RegexOption.IGNORE_CASE)
        val protectedName = Regex("\\.aax?$", RegexOption.IGNORE_CASE)
    }
}
