package ro.voxify.app.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ro.voxify.app.app
import ro.voxify.app.data.PageReader
import ro.voxify.app.data.PdfExtractor
import ro.voxify.core.OcrPage

data class ScanStatus(val running: Boolean, val done: Int, val pages: Int, val failed: Boolean, val empty: Boolean)

/**
 * Recognises the text of a scanned book, or of the pages that are only pictures in a printed one. Android stops a job after ten minutes, so every page is kept as soon as it
 * is read, and the next run goes on from there.
 */
class TextScan(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext.app
        val book = app.db.books().get(inputData.getString(BOOK)!!) ?: return@withContext Result.success()
        if (book.hasText && book.picturePages == 0) return@withContext Result.success()
        val source = app.library.source(book)
        val folder = app.library.recognised(book.id).apply { mkdir() }
        try {
            val wanted = app.library.toRecognise(book, PdfExtractor.pageCount(source))
            val reader = PageReader()
            val pages = wanted.mapIndexed { n, i ->
                val saved = File(folder, "$i.json")
                val page = if (saved.exists()) Json.decodeFromString(OcrPage.serializer(), saved.readText())
                else read(reader, source, i).also { keep(saved, it) }
                setProgress(workDataOf(DONE to n + 1, PAGES to wanted.size))
                page
            }
            val found = if (book.hasText) app.library.addPages(book.id, wanted.zip(pages).toMap())
            else app.library.addText(book.id, pages, PdfExtractor.outline(applicationContext, source))
            Result.success(workDataOf(EMPTY to !found))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    private suspend fun read(reader: PageReader, source: File, i: Int): OcrPage {
        val (width, height) = PdfExtractor.pageSize(source, i)
        // About 250 dots per inch: small print stays legible and the picture fits in memory.
        val picture = PdfExtractor.render(source, i, (width / 72f * 250).toInt().coerceIn(1200, 2400))
        val scale = width.toFloat() / picture.width
        return OcrPage(
            width.toFloat(), height.toFloat(),
            reader.read(picture).map { it.copy(left = it.left * scale, top = it.top * scale, right = it.right * scale, bottom = it.bottom * scale) },
        )
    }

    private fun keep(file: File, page: OcrPage) {
        val temp = File("$file.tmp")
        temp.writeText(Json.encodeToString(OcrPage.serializer(), page))
        temp.renameTo(file)
    }

    companion object {
        private const val BOOK = "book"
        private const val DONE = "done"
        private const val PAGES = "pages"
        private const val EMPTY = "empty"
        private fun name(bookId: String) = "scan-$bookId"

        fun start(context: Context, bookId: String) {
            val job = OneTimeWorkRequestBuilder<TextScan>().setInputData(workDataOf(BOOK to bookId))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(bookId), ExistingWorkPolicy.KEEP, job)
        }

        fun cancel(context: Context, bookId: String) { WorkManager.getInstance(context).cancelUniqueWork(name(bookId)) }

        /** Null when the text of this book was not looked for lately. */
        fun status(context: Context, bookId: String): Flow<ScanStatus?> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name(bookId)).map { jobs ->
                jobs.lastOrNull()?.let { job ->
                    ScanStatus(
                        running = !job.state.isFinished, done = job.progress.getInt(DONE, 0), pages = job.progress.getInt(PAGES, 0),
                        failed = job.state == WorkInfo.State.FAILED, empty = job.outputData.getBoolean(EMPTY, false),
                    )
                }
            }
    }
}
