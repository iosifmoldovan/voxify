package ro.voxify.app.voice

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
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import ro.voxify.app.app
import ro.voxify.app.tr
import ro.voxify.core.Lang

/** Why the voice could not be downloaded; asking again would end the same way. */
class ModelException(message: String) : Exception(message)

sealed interface ModelStatus {
    data object Absent : ModelStatus
    /** [waiting] when there is no internet right now. */
    data class Loading(val done: Long, val total: Long, val waiting: Boolean) : ModelStatus
    /** Stopped on the way; the part that has arrived is kept. */
    data class Stopped(val done: Long, val total: Long, val error: String?) : ModelStatus
    data object Ready : ModelStatus
}

/** One file of the voice, as it was when the app was made. */
class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)

/** The voices that are downloaded once and then read without internet: one for each language. */
enum class HdVoice(
    val lang: Lang, val label: String, val folder: String, val files: List<ModelFile>,
    /** Whom to thank, and on what terms: shown wherever the voice is offered. */
    val author: String, val original: String, val page: String, val licence: String,
) {
    LIANA(
        Lang.RO, "Liana HD", "liana-high",
        // Tied to one version, so that what arrives is what was tried with this app.
        "https://huggingface.co/eduardem/piper-liana-romanian/resolve/acfc14ae87bb4c124947f0cb7ee0023ffceb0005/voices/liana-high".let { home ->
            listOf(
                ModelFile("ro_RO-liana-high.onnx.json", "$home/ro_RO-liana-high.onnx.json", 4855, "bb70ba2e0181a3d98050020ea3531a279f96afd72cc86d571cf5de0920383f46"),
                ModelFile("ro_RO-liana-high.onnx", "$home/ro_RO-liana-high.onnx", 114_204_023, "d8837c0920785d883b584af5af64abac5f528a9914b02f549698786355eada26"),
            )
        },
        "eduardem", "Liana High", "https://huggingface.co/eduardem/piper-liana-romanian", "CC BY-NC 4.0",
    ),
    KOKORO(
        Lang.EN, "Kokoro HD", "kokoro",
        "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/1939ad2a8e416c0acfeecc08a694d14ef25f2231".let { home ->
            listOf(
                ModelFile("tokenizer.json", "$home/tokenizer.json", 3497, "77a02c8e164413299b4b4c403b14f8e0e1c1b727db4d46a09d6327b861060a34"),
                ModelFile("af_heart.bin", "$home/voices/af_heart.bin", 522_240, "d583ccff3cdca2f7fae535cb998ac07e9fcb90f09737b9a41fa2734ec44a8f0b"),
                ModelFile("am_michael.bin", "$home/voices/am_michael.bin", 522_240, "1d1f21dd8da39c30705cd4c75d039d265e9bc4a2a93ed09bc9e1b1225eb95ba1"),
                ModelFile("bf_emma.bin", "$home/voices/bf_emma.bin", 522_240, "669fe0647f9dd04fcab92f1439a40eeb4c8b4ab1f82e4996fe3d918ce4a63b73"),
                ModelFile("bm_george.bin", "$home/voices/bm_george.bin", 522_240, "c4b235a4c1f2cd3b939fed08b899ce9385638b763f7b73a59616c4fc9bd6c9bc"),
                ModelFile("model_quantized.onnx", "$home/onnx/model_quantized.onnx", 92_361_116, "fbae9257e1e05ffc727e951ef9b9c98418e6d79f1c9b6b13bd59f5c9028a1478"),
            )
        },
        "hexgrad", "Kokoro-82M", "https://huggingface.co/hexgrad/Kokoro-82M", "Apache 2.0",
    );

    val bytes = files.sumOf { it.bytes }

    companion object { fun of(lang: Lang) = entries.first { it.lang == lang } }
}

/**
 * The files of an offline voice: downloaded once, when the reader asks for them, checked, and kept until the reader deletes them.
 * They are in a folder of their own that Android neither clears nor copies to the cloud.
 */
class VoiceFiles(private val context: Context, private val voice: HdVoice, private val files: List<ModelFile> = voice.files, private val http: OkHttpClient = client) {
    private val folder = File(context.filesDir, "voices/${voice.folder}")
    private val name = "voice-${voice.folder}"
    private val turn = Mutex()
    /** Grows when files come or go. */
    private val changes = MutableStateFlow(0)
    private val total = files.sumOf { it.bytes }

    /** The first file whose name ends like this. */
    operator fun get(end: String) = File(folder, files.first { it.name.endsWith(end) }.name)

    /** A file gets its name only after it was checked, so its size is enough to look at later. */
    val isReady get() = files.all { File(folder, it.name).length() == it.bytes }

    private fun part(f: ModelFile) = File(folder, f.name + ".part")
    private fun arrived() = files.sumOf { f -> File(folder, f.name).length().takeIf { it == f.bytes } ?: part(f).length() }

    /** Fetches what is missing, going on from where an earlier attempt stopped. */
    suspend fun fetch(onProgress: suspend (Long, Long) -> Unit) = turn.withLock {
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            for (f in files) if (File(folder, f.name).length() != f.bytes) {
                if (folder.usableSpace < total - arrived() + SPARE) throw ModelException(tr("Telefonul nu are destul spațiu. Eliberează cel puțin ${megabytes(total - arrived() + SPARE)} MB și încearcă din nou.", "The phone is short of space. Free at least ${megabytes(total - arrived() + SPARE)} MB and try again."))
                fetch(f, onProgress)
                // A damaged file would only fail later, in the middle of a book.
                if (hash(part(f)) != f.sha256) {
                    part(f).delete()
                    throw ModelException(tr("Fișierul vocii a ajuns deteriorat și l-am șters. Încearcă din nou.", "The voice file arrived damaged, so it was deleted. Try again."))
                }
                if (!part(f).renameTo(File(folder, f.name))) throw IOException("Could not keep the voice")
            }
        }
        changes.value++
    }

    private suspend fun fetch(f: ModelFile, onProgress: suspend (Long, Long) -> Unit) {
        val part = part(f)
        if (part.length() > f.bytes) part.delete()
        if (part.length() == f.bytes) return
        val have = part.length()
        val request = Request.Builder().url(f.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(request).execute().use { answer ->
            if (answer.code == 404 || answer.code == 401 || answer.code == 403 || answer.code == 410) throw ModelException(tr("Vocea nu mai poate fi descărcată de la autor. Caută o versiune nouă a aplicației.", "The voice can no longer be downloaded from its author. Look for a new version of the app."))
            if (answer.code == 416) part.delete()
            if (!answer.isSuccessful) throw IOException("Download answered ${answer.code}")
            // Some servers send everything again.
            val goesOn = answer.code == 206 && have > 0
            val before = arrived() - part.length()
            FileOutputStream(part, goesOn).use { out ->
                val from = answer.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var size = if (goesOn) have else 0L
                var told = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = from.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    size += n
                    if (size > f.bytes) throw ModelException(tr("Fișierul vocii nu este cel așteptat. Caută o versiune nouă a aplicației.", "The voice file is not the expected one. Look for a new version of the app.")).also { part.delete() }
                    if (size - told > 512 * 1024) { told = size; onProgress(before + size, total) }
                }
            }
            if (part.length() < f.bytes) throw IOException("The connection was closed early")
        }
    }

    private suspend fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = from.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun delete() {
        runCatching { stop() }
        turn.withLock { withContext(Dispatchers.IO) { folder.deleteRecursively() } }
        changes.value++
    }

    private val work get() = WorkManager.getInstance(context)

    fun start(wifiOnly: Boolean = false) {
        val job = OneTimeWorkRequestBuilder<VoiceDownload>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setInputData(workDataOf(VOICE to voice.name))
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
        // A second tap must not start over.
        work.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, job)
    }

    fun stop() { work.cancelUniqueWork(name) }

    val status: Flow<ModelStatus> by lazy { combine(changes, work.getWorkInfosForUniqueWorkFlow(name)) { _, jobs ->
        val job = jobs.firstOrNull()
        withContext(Dispatchers.IO) {
            val here = arrived()
            when {
                isReady -> ModelStatus.Ready
                job != null && !job.state.isFinished -> ModelStatus.Loading(maxOf(job.progress.getLong(DONE, 0), here), total, waiting = job.state != WorkInfo.State.RUNNING)
                here > 0 || job?.outputData?.getString(ERROR) != null -> ModelStatus.Stopped(here, total, job?.outputData?.getString(ERROR))
                else -> ModelStatus.Absent
            }
        }
    } }

    companion object {
        const val DONE = "done"
        const val ERROR = "error"
        const val VOICE = "voice"
        private const val SPARE = 40L * 1024 * 1024
        private val client by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }
        fun megabytes(bytes: Long) = (bytes + 999_999) / 1_000_000
    }
}

/** Goes on after the app is closed, waits for the internet to come back, and starts again from where it was. */
class VoiceDownload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        applicationContext.app.voiceFiles.getValue(HdVoice.entries.first { it.name == inputData.getString(VoiceFiles.VOICE) }).fetch { done, _ -> setProgress(workDataOf(VoiceFiles.DONE to done)) }
        Result.success()
    } catch (e: ModelException) {
        Result.failure(workDataOf(VoiceFiles.ERROR to e.message))
    } catch (_: IOException) {
        if (runAttemptCount < 30) Result.retry() else Result.failure(workDataOf(VoiceFiles.ERROR to tr("Descărcarea s-a întrerupt. Poți continua de unde a rămas.", "The download was interrupted. You can go on from where it stopped.")))
    }
}
