package ro.voxify.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import ro.voxify.app.MainActivity
import ro.voxify.app.R
import ro.voxify.app.app
import ro.voxify.app.Texts
import ro.voxify.app.tr
import ro.voxify.core.ReadingPlan

class Reminder(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val settings = app.settings.now()
        val at = settings.reminderAt ?: return Result.success()
        Texts.use(settings.language)
        val today = LocalDate.now()
        val days = app.library.days.first().filter { it.day == today.toEpochDay() }
        val open = app.library.books.first().filter { it.goal != null && !it.isFinished }.mapNotNull { book ->
            val done = days.filter { it.bookId == book.id }.sumOf { it.total }
            val plan = ReadingPlan.today(book.goal!!, book.totalChars, book.doneChars, done, today)
            if (plan.isDone) null else book to plan
        }
        open.firstOrNull()?.let { (book, plan) ->
            val minutes = (plan.remainingChars / ReadingPlan.CHARS_PER_MINUTE).coerceAtLeast(1)
            show(tr("„${book.title}”", "“${book.title}”"), tr("Mai ai cam $minutes min pentru azi. Poți să citești sau să asculți.", "About $minutes min left for today. You can read or listen."))
        }
        schedule(applicationContext, at)
        return Result.success()
    }

    private fun show(title: String, text: String) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("Planul de citit", "Reading plan"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(7, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }

    companion object {
        private const val CHANNEL = "plan"
        private const val NAME = "reminder"

        fun schedule(context: Context, minuteOfDay: Int?) {
            val work = WorkManager.getInstance(context)
            if (minuteOfDay == null) { work.cancelUniqueWork(NAME); return }
            val now = LocalDateTime.now()
            var next = LocalDate.now().atTime(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
            if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1)
            val request = OneTimeWorkRequestBuilder<Reminder>().setInitialDelay(Duration.between(now, next)).build()
            // APPEND would wait for this very worker when it reschedules itself.
            work.enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
