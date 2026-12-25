package ro.voxify.app.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ro.voxify.app.app
import ro.voxify.app.data.OpenBook
import ro.voxify.app.tr
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.CloudProblem
import ro.voxify.core.Chunk

/** Records one chapter with the natural voice, so that it plays without internet. */
class ChapterDownload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val book = app.library.open(inputData.getString(BOOK)!!) ?: return Result.success()
        val chunks = book.chunks(inputData.getInt(CHAPTER, 0))
        return try {
            chunks.chunked(4).forEach { group -> coroutineScope { group.map { async { record(book, it) } }.awaitAll() } }
            Result.success()
        } catch (e: CloudException) {
            when (e.problem) {
                CloudProblem.OFFLINE, CloudProblem.BUSY -> Result.retry()
                else -> Result.failure(workDataOf(ERROR to e.problem.message.substringBefore(tr(" Citesc", " Using"))))
            }
        }
    }

    /** A passage Google will not read is left for the phone's voice; the others are still worth having. */
    private suspend fun record(book: OpenBook, chunk: Chunk) {
        try {
            applicationContext.app.narrator.natural(book, chunk) ?: throw CloudException(CloudProblem.BAD_KEY)
        } catch (e: CloudException) {
            if (e.problem != CloudProblem.REFUSED) throw e
        }
    }

    companion object {
        const val BOOK = "book"
        const val CHAPTER = "chapter"
        const val ERROR = "error"
    }
}

data class DownloadStatus(val left: Int, val waiting: Boolean, val error: String?)

class Downloads(private val context: Context) {
    private val work get() = WorkManager.getInstance(context)
    private fun name(bookId: String) = "download-$bookId"

    fun start(bookId: String, chapters: List<Int>, wifiOnly: Boolean) {
        val network = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        // One job per chapter keeps each well under Android's ten-minute limit.
        val jobs = chapters.map { chapter ->
            OneTimeWorkRequestBuilder<ChapterDownload>()
                .setInputData(workDataOf(ChapterDownload.BOOK to bookId, ChapterDownload.CHAPTER to chapter))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
        }
        if (jobs.isEmpty()) return
        var chain = work.beginUniqueWork(name(bookId), ExistingWorkPolicy.REPLACE, jobs.first())
        jobs.drop(1).forEach { chain = chain.then(it) }
        chain.enqueue()
    }

    fun cancel(bookId: String) { work.cancelUniqueWork(name(bookId)) }

    fun status(bookId: String): Flow<DownloadStatus> = work.getWorkInfosForUniqueWorkFlow(name(bookId)).map { jobs ->
        val open = jobs.count { !it.state.isFinished }
        DownloadStatus(
            left = open,
            waiting = open > 0 && jobs.none { it.state == WorkInfo.State.RUNNING },
            error = jobs.firstNotNullOfOrNull { it.outputData.getString(ChapterDownload.ERROR) },
        )
    }
}
