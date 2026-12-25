package ro.voxify.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.voxify.core.BookLink
import ro.voxify.core.Ink
import ro.voxify.core.InkItem
import ro.voxify.core.InkPicture
import ro.voxify.core.InkStroke
import ro.voxify.core.InkText

/** Notebooks with their sheets, and what is written on the pages of books. */
class Notebooks(private val context: Context, private val db: VoxifyDb, private val library: Library, private val hand: Handwriting, private val scope: CoroutineScope) {
    private val dao get() = db.ink()
    val all get() = dao.notebooks()
    val sheets get() = dao.sheets()
    val written get() = dao.written()
    private val lock = Mutex()

    suspend fun create(title: String, book: Book? = null, paper: Int = 0): Long {
        val now = System.currentTimeMillis()
        val id = dao.insert(Notebook(title = title, book = book?.fingerprint, createdAt = now, updatedAt = now))
        dao.insert(Sheet(notebookId = id, place = 0, paper = paper, updatedAt = now))
        return id
    }

    /** The notebook of a book, made the first time it is needed. */
    suspend fun of(book: Book): Long = lock.withLock { all.first().firstOrNull { it.book == book.fingerprint }?.id ?: create(book.title, book) }

    suspend fun rename(notebook: Notebook, title: String) = dao.update(notebook.copy(title = title.trim().ifEmpty { notebook.title }, updatedAt = System.currentTimeMillis()))
    suspend fun delete(notebook: Notebook) { dao.put(Gone(notebook.uid, System.currentTimeMillis())); dao.delete(notebook) }

    /** A new empty sheet after [after], or at the end. */
    suspend fun addSheet(notebookId: Long, after: Sheet? = null, paper: Int = 0): Long = lock.withLock {
        val now = System.currentTimeMillis()
        val place = after?.let { it.place + 1 } ?: ((dao.sheetsOf(notebookId).maxOfOrNull { it.place } ?: -1) + 1)
        dao.sheetsOf(notebookId).filter { it.place >= place }.forEach { dao.update(it.copy(place = it.place + 1, updatedAt = now)) }
        dao.touch(notebookId, now)
        dao.insert(Sheet(notebookId = notebookId, place = place, paper = paper, updatedAt = now))
    }
    suspend fun deleteSheet(sheet: Sheet) { dao.put(Gone(sheet.uid, System.currentTimeMillis())); dao.delete(sheet) }
    suspend fun setPaper(id: Long, paper: Int) { dao.sheet(id)?.let { dao.update(it.copy(paper = paper, updatedAt = System.currentTimeMillis())) } }

    suspend fun writeSheet(id: Long, items: List<InkItem>) {
        val sheet = dao.sheet(id) ?: return
        val now = System.currentTimeMillis()
        val ink = withContext(Dispatchers.Default) { Ink.encode(items) }
        if (ink == sheet.ink) return
        dao.write(id, ink, now)
        dao.touch(sheet.notebookId, now)
        readLater("sheet$id", items) { dao.sheetWords(id, now, it) }
    }

    suspend fun writePage(bookId: String, page: Int, items: List<InkItem>) {
        val ink = withContext(Dispatchers.Default) { Ink.encode(items) }
        val old = dao.page(bookId, page)
        if (ink == old?.ink || (old == null && ink.isEmpty())) return
        val now = System.currentTimeMillis()
        // The book may have been deleted in the meantime.
        runCatching { dao.put(PageInk(bookId, page, ink, "", now)) }.onSuccess { readLater("$bookId.$page", items) { dao.pageWords(bookId, page, now, it) } }
    }

    private val reading = HashMap<String, Job>()
    /** Turns handwriting into words for searching, once the pen has rested. */
    private fun readLater(key: String, items: List<InkItem>, save: suspend (String) -> Unit) {
        reading.remove(key)?.cancel()
        reading[key] = scope.launch { delay(2500); save(wordsOn(items)); reading.remove(key) }
    }

    private suspend fun wordsOn(items: List<InkItem>): String {
        val typed = items.filterIsInstance<InkText>().map { it.text }
        val strokes = items.filterIsInstance<InkStroke>()
        val written = if (strokes.isEmpty() || !hand.isReady()) null else hand.read(strokes)
        return (typed + listOfNotNull(written)).joinToString("\n")
    }

    /** Reads everything written before the handwriting model was there. */
    suspend fun readAll() {
        for (n in all.first()) for (s in dao.sheetsOf(n.id)) if (s.ink.isNotEmpty()) dao.sheetWords(s.id, s.updatedAt, wordsOn(Ink.decode(s.ink).orEmpty()))
        for (p in dao.pages()) if (p.ink.isNotEmpty()) dao.pageWords(p.bookId, p.page, p.updatedAt, wordsOn(Ink.decode(p.ink).orEmpty()))
    }

    /** Puts something from a book on the last sheet of a notebook, below what is there, or on a new sheet when it is full. */
    suspend fun clip(notebookId: Long, height: Float, item: (x: Float, y: Float) -> InkItem) = lock.withLock {
        val last = dao.sheetsOf(notebookId).lastOrNull()
        val items = last?.let { Ink.decode(it.ink) }
        val top = items?.let(Ink::bounds)?.bottom?.plus(40f) ?: 60f
        if (items != null && top + height < SHEET_HEIGHT - 40f || items?.isEmpty() == true) writeSheet(last!!.id, items!! + item(60f, top)) to last.id
        else dao.insert(Sheet(notebookId = notebookId, place = (last?.place ?: -1) + 1, paper = last?.paper ?: 0, updatedAt = System.currentTimeMillis())).let { writeSheet(it, listOf(item(60f, 60f))) to it }
    }.second

    suspend fun clipPicture(notebookId: Long, picture: Bitmap, link: BookLink?): Long {
        val name = savePicture(picture)
        val w = 880f.coerceAtMost(picture.width * 1.2f)
        val h = (w * picture.height / picture.width)
        val fit = (1200f / h).coerceAtMost(1f)
        return clip(notebookId, h * fit) { x, y -> InkPicture(x = x, y = y, w = w * fit, h = h * fit, file = name, link = link) }
    }

    private suspend fun savePicture(picture: Bitmap): String = withContext(Dispatchers.IO) {
        "${UUID.randomUUID()}.jpg".also { name -> library.sheetPicture(name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
    }

    /** Copies a picture of the reader's own into the app, no larger than a sheet needs, and tells its shape. */
    suspend fun importPicture(uri: Uri): Pair<String, Float>? = withContext(Dispatchers.IO) {
        runCatching {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
            val options = BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 1600).coerceAtLeast(1).takeHighestOneBit() }
            val raw = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }!!
            val turned = context.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }
            val degrees = when (turned) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
            val picture = if (degrees == 0f) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
            savePicture(picture) to picture.height.toFloat() / picture.width
        }.getOrNull()
    }

    companion object {
        /** Sheets have the shape of A4. */
        const val SHEET_HEIGHT = 1414f
    }
}
