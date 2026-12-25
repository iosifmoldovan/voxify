package ro.voxify.app.work

import android.content.Context
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import platform.Foundation.NSDateComponents
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_get_main_queue
import ro.voxify.app.app
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.PageReader
import ro.voxify.app.data.PdfExtractor
import ro.voxify.app.tr
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.CloudProblem
import ro.voxify.core.Chunk
import ro.voxify.core.OcrPage
import ro.voxify.core.ReadingPlan

/** Whether there is internet, and whether it is Wi-Fi. */
internal object Net {
    val online = MutableStateFlow(true)
    val wifi = MutableStateFlow(true)
    private val monitor = nw_path_monitor_create().also { m ->
        nw_path_monitor_set_queue(m, dispatch_get_main_queue())
        nw_path_monitor_set_update_handler(m) { path -> online.value = nw_path_get_status(path) == nw_path_status_satisfied; wifi.value = online.value && nw_path_uses_interface_type(path, nw_interface_type_wifi) }
        nw_path_monitor_start(m)
    }
    fun begin() = monitor
}

/** Asks for the few minutes that an app may go on after it is left. What is not done by then goes on when it is opened again. */
private suspend fun <T> goingOn(block: suspend () -> T): T {
    var task = UIBackgroundTaskInvalid
    val app = UIApplication.sharedApplication
    task = app.beginBackgroundTaskWithExpirationHandler { app.endBackgroundTask(task); task = UIBackgroundTaskInvalid }
    try { return block() } finally { if (task != UIBackgroundTaskInvalid) app.endBackgroundTask(task) }
}

data class DownloadStatus(val left: Int, val waiting: Boolean, val error: String?)

/** Records chapters with the natural voice, so that they play without internet. */
class Downloads(private val context: Context) {
    private val jobs = HashMap<String, Job>()
    private val all = MutableStateFlow<Map<String, DownloadStatus>>(emptyMap())
    private fun set(id: String, s: DownloadStatus) = all.update { it + (id to s) }

    fun start(bookId: String, chapters: List<Int>, wifiOnly: Boolean) {
        cancel(bookId)
        if (chapters.isEmpty()) return
        Net.begin()
        jobs[bookId] = context.app.scope.launch {
            goingOn {
                val book = context.app.library.open(bookId) ?: return@goingOn
                chapters.forEachIndexed { n, chapter ->
                    while (true) {
                        val net = if (wifiOnly) Net.wifi else Net.online
                        if (!net.value) { set(bookId, DownloadStatus(chapters.size - n, true, null)); net.first { it } }
                        set(bookId, DownloadStatus(chapters.size - n, false, null))
                        try {
                            book.chunks(chapter).chunked(4).forEach { group -> coroutineScope { group.map { async { record(book, it) } }.awaitAll() } }
                            break
                        } catch (e: CloudException) {
                            if (e.problem != CloudProblem.OFFLINE && e.problem != CloudProblem.BUSY) { set(bookId, DownloadStatus(0, false, e.problem.message.substringBefore(tr(" Citesc", " Using")))); return@goingOn }
                            set(bookId, DownloadStatus(chapters.size - n, true, null))
                            delay(30_000)
                        }
                    }
                }
                set(bookId, DownloadStatus(0, false, null))
            }
        }
    }

    /** A passage Google will not read is left for the voice of the device; the others are still worth having. */
    private suspend fun record(book: OpenBook, chunk: Chunk) {
        try { context.app.narrator.natural(book, chunk) ?: throw CloudException(CloudProblem.BAD_KEY) } catch (e: CloudException) { if (e.problem != CloudProblem.REFUSED) throw e }
    }

    fun cancel(bookId: String) { jobs.remove(bookId)?.cancel(); all.update { it - bookId } }
    fun status(bookId: String): Flow<DownloadStatus> = all.map { it[bookId] ?: DownloadStatus(0, false, null) }
}

data class ScanStatus(val running: Boolean, val done: Int, val pages: Int, val failed: Boolean, val empty: Boolean)

/** Recognises the text of scanned pages. Every page is kept as soon as it is read, and the next run goes on from there. */
object TextScan {
    private val jobs = HashMap<String, Job>()
    private val all = MutableStateFlow<Map<String, ScanStatus>>(emptyMap())
    private fun set(id: String, s: ScanStatus) = all.update { it + (id to s) }

    fun start(context: Context, bookId: String) {
        if (jobs[bookId]?.isActive == true) return
        val app = context.app
        set(bookId, ScanStatus(true, 0, 0, false, false))
        jobs[bookId] = app.scope.launch {
            goingOn {
                try {
                    val book = app.db.books().get(bookId) ?: return@goingOn
                    if (book.hasText && book.picturePages == 0) { set(bookId, ScanStatus(false, 0, 0, false, false)); return@goingOn }
                    val found = withContext(Dispatchers.Default) {
                        val source = app.library.source(book)
                        val folder = app.library.recognised(book.id).apply { mkdir() }
                        val wanted = app.library.toRecognise(book, PdfExtractor.pageCount(source))
                        val pages = wanted.mapIndexed { n, i ->
                            val saved = File(folder, "$i.json")
                            val page = if (saved.exists()) Json.decodeFromString(OcrPage.serializer(), saved.readText()) else read(source, i).also { saved.writeText(Json.encodeToString(OcrPage.serializer(), it)) }
                            set(bookId, ScanStatus(true, n + 1, wanted.size, false, false))
                            kotlinx.coroutines.yield()
                            page
                        }
                        if (book.hasText) app.library.addPages(book.id, wanted.zip(pages).toMap()) else app.library.addText(book.id, pages, PdfExtractor.outline(context, source))
                    }
                    set(bookId, ScanStatus(false, 0, 0, false, !found))
                } catch (e: CancellationException) { throw e } catch (_: Exception) { set(bookId, ScanStatus(false, 0, 0, true, false)) }
            }
        }
    }

    private fun read(source: File, i: Int): OcrPage = kotlinx.cinterop.autoreleasepool {
        val (width, height) = PdfExtractor.pageSize(source, i)
        // About 250 dots per inch: small print stays legible and the picture fits in memory.
        val picture = PdfExtractor.render(source, i, (width / 72f * 250).toInt().coerceIn(1200, 2400))
        val scale = width.toFloat() / picture.width
        OcrPage(width.toFloat(), height.toFloat(), PageReader().read(picture).map { it.copy(left = it.left * scale, top = it.top * scale, right = it.right * scale, bottom = it.bottom * scale) })
    }

    /** Goes on with what the system stopped. */
    suspend fun resume(context: Context) {
        context.app.library.books.first().filter { !it.isAudio && (!it.hasText || it.picturePages > 0) && context.app.library.recognised(it.id).exists() }.forEach { start(context, it.id) }
    }

    @Suppress("UNUSED_PARAMETER") fun cancel(context: Context, bookId: String) { jobs.remove(bookId)?.cancel(); all.update { it - bookId } }
    /** Null when the text of this book was not looked for lately. */
    @Suppress("UNUSED_PARAMETER") fun status(context: Context, bookId: String): Flow<ScanStatus?> = all.map { it[bookId] }
}

/** Reminds of the reading of the day. Apple wakes no app for it, so the reminders of the next days are set ahead, and set again whenever the app is left. */
object Reminder {
    /** Whether the system lets reminders be shown; asked again whenever the app comes to the front. */
    var allowed = true
        private set
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    private fun ask() = center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { yes, _ -> allowed = yes }
    fun look() = center.getNotificationSettingsWithCompletionHandler { s -> allowed = s?.authorizationStatus != UNAuthorizationStatusDenied }

    @Suppress("UNUSED_PARAMETER")
    fun schedule(context: Context, minuteOfDay: Int?) { if (minuteOfDay != null) ask(); context.app.scope.launch { set(context, minuteOfDay) } }
    suspend fun refresh(context: Context) = set(context, context.app.settings.now().reminderAt)

    private suspend fun set(context: Context, minute: Int?) {
        center.removeAllPendingNotificationRequests()
        if (minute == null) return
        val app = context.app
        val today = LocalDate.now()
        val days = app.library.days.first()
        val books = app.library.books.first().filter { it.goal != null && !it.isFinished }
        for (n in 0L..6L) {
            val day = today.plusDays(n)
            // Of the days to come, only today's share can be begun already.
            val (book, plan) = books.map { b -> b to ReadingPlan.today(b.goal!!, b.totalChars, b.doneChars, if (n == 0L) days.filter { it.bookId == b.id && it.day == today.toEpochDay() }.sumOf { it.total } else 0, day) }.firstOrNull { !it.second.isDone } ?: continue
            val minutes = (plan.remainingChars / ReadingPlan.CHARS_PER_MINUTE).coerceAtLeast(1)
            val content = UNMutableNotificationContent().apply {
                setTitle(tr("„${book.title}”", "“${book.title}”"))
                setBody(tr("Mai ai cam $minutes min pentru azi. Poți să citești sau să asculți.", "About $minutes min left for today. You can read or listen."))
            }
            val at = NSDateComponents().apply { year = day.year.toLong(); month = day.monthValue.toLong(); setDay(day.dayOfMonth.toLong()); hour = (minute / 60).toLong(); setMinute((minute % 60).toLong()) }
            center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("plan-$n", content, UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(at, false)), null)
        }
    }
}
