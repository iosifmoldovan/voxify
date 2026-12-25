package ro.voxify.app.data

import android.content.Context
import android.util.LruCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ro.voxify.core.OcrPage
import ro.voxify.core.OcrPages
import ro.voxify.core.PageText

/** Where the words stand on the pages of a PDF, whether they were printed there or recognised in a picture. */
class PrintedPages(private val context: Context, private val file: File, private val recognised: File) {
    private val lock = Mutex()
    private val cache = LruCache<Int, PageText>(12)
    private var pdf: PdfLines? = null
    private var closed = false

    suspend fun text(page: Int): PageText? = cache.get(page) ?: lock.withLock {
        if (closed) return@withLock null
        withContext(Dispatchers.IO) {
            runCatching {
                val scan = File(recognised, "$page.json")
                if (scan.exists()) OcrPages.toPdf(listOf(Json.decodeFromString(OcrPage.serializer(), scan.readText()))).single()
                else (pdf ?: PdfLines(context, file).also { pdf = it }).let { if (page < it.doc.numberOfPages) it.page(page) else null }
            }.getOrNull()?.let(::PageText)?.also { cache.put(page, it) }
        }
    }

    suspend fun close() = lock.withLock {
        closed = true
        withContext(Dispatchers.IO) { runCatching { pdf?.close() } }
        pdf = null
    }
}
