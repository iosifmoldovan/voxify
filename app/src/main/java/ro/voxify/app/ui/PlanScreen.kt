@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.DayLog
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.app.work.Reminder
import ro.voxify.core.Goal
import ro.voxify.core.ReadingPlan

@Composable
fun PlanScreen(nav: NavHostController, settings: Settings, padding: PaddingValues, askNotifications: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val books = app.library.books.collectAsStateWithLifecycle(null).value ?: return
    val days = app.library.days.collectAsStateWithLifecycle(null).value ?: return
    val today = LocalDate.now()
    val planned = books.filter { it.goal != null && !it.isFinished }
    val free = books.filter { it.goal == null && !it.isFinished }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var clockOpen by rememberSaveable { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { ScreenTitle(tr("Planul de citit", "Reading plan")); Spacer(Modifier.height(14.dp)) }
        if (books.isEmpty()) item { EmptyState(Icons.AutoMirrored.Rounded.EventNote, tr("Întâi o carte", "First, a book"), tr("După ce adaugi o carte în bibliotecă, îi poți pune aici un termen sau un timp pe zi.", "Once you add a book to your library, you can give it a deadline or a daily time here.")) }
        items(planned, key = { it.id }) { book ->
            val done = days.filter { it.bookId == book.id && it.day == today.toEpochDay() }.sumOf { it.total }
            TodayCard(book, done, today, { editingId = book.id }, { nav.reader(book.id) }) { app.player.play(book); nav.navigate("player") { launchSingleTop = true } }
            Spacer(Modifier.height(12.dp))
        }
        if (free.isNotEmpty()) item {
            if (planned.isEmpty()) Text(tr("Alege o carte și spune până când vrei să o termini sau cât timp ai pe zi. Aplicația calculează porția zilnică, iar cititul și ascultatul se adună împreună.", "Choose a book and say when you want to finish it, or how much time you have each day. The app works out the daily share, and reading and listening both count."), Modifier.padding(bottom = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (planned.isEmpty()) Button({ picking = true }) { Text(tr("Fă un plan", "Make a plan")) } else OutlinedButton({ picking = true }) { Text(tr("Planifică altă carte", "Plan another book")) }
        }
        if (books.isNotEmpty()) {
            item { SectionTitle(tr("Ultimele 7 zile", "Last 7 days")); WeekChart(days, today) }
            item {
                SectionTitle(tr("Memento zilnic", "Daily reminder"))
                ReminderRow(settings, notifications, { clockOpen = true }, { on ->
                    if (on) { askNotifications(); clockOpen = true } else scope.launch { app.settings.update { it.copy(reminderAt = null) }; Reminder.schedule(context, null) }
                }) {
                    context.startActivity(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }
        }
    }

    editingId?.let { id -> books.firstOrNull { it.id == id } }?.let { GoalDialog(it) { editingId = null } }
    if (picking) AlertDialog(
        { picking = false }, title = { Text(tr("Ce carte planifici?", "Which book are you planning?")) }, confirmButton = { TextButton({ picking = false }) { Text(tr("Renunță", "Cancel")) } },
        text = {
            LazyColumn { items(free, key = { it.id }) { b -> Text(b.title, Modifier.fillMaxWidth().clickable { picking = false; editingId = b.id }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
        },
    )
    if (clockOpen) {
        val start = settings.reminderAt ?: (20 * 60 + 30)
        val time = rememberTimePickerState(start / 60, start % 60, true)
        AlertDialog(
            { clockOpen = false }, text = { TimePicker(time) },
            confirmButton = { TextButton({ clockOpen = false; val at = time.hour * 60 + time.minute; scope.launch { app.settings.update { it.copy(reminderAt = at) }; Reminder.schedule(context, at) } }) { Text(tr("Salvează", "Save")) } },
            dismissButton = { TextButton({ clockOpen = false }) { Text(tr("Renunță", "Cancel")) } },
        )
    }
}

@Composable
private fun ReminderRow(settings: Settings, notifications: Boolean, onTime: () -> Unit, onToggle: (Boolean) -> Unit, onOpenSettings: () -> Unit) {
    val on = settings.reminderAt != null
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = on, onClick = onTime), verticalArrangement = Arrangement.Center) {
                Text(settings.reminderAt?.let { tr("În jur de %d:%02d", "Around %d:%02d").format(it / 60, it % 60) } ?: tr("Oprit", "Off"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Apare doar dacă nu ai terminat porția zilei.", "Shown only if you haven't finished the day's share."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(on, onToggle, Modifier.semantics { contentDescription = tr("Memento zilnic", "Daily reminder") })
        }
        if (on && !notifications) {
            Text(tr("Notificările sunt oprite, deci mementoul nu poate apărea.", "Notifications are off, so the reminder can't be shown."), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(onOpenSettings) { Text(tr("Deschide setările", "Open settings")) }
        }
    }
}

@Composable
private fun TodayCard(book: Book, done: Long, today: LocalDate, onEdit: () -> Unit, onRead: () -> Unit, onListen: () -> Unit) {
    val plan = ReadingPlan.today(book.goal!!, book.totalChars, book.doneChars, done, today)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp)) {
            Row {
                Cover(book, 58.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(deadlineText(book.goal!!, plan), style = MaterialTheme.typography.bodySmall, color = if (plan.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onEdit) { Text(tr("Schimbă", "Change")) }
            }
            Spacer(Modifier.height(14.dp))
            if (plan.isDone) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
                Text(tr("Gata pe azi", "Done for today"), style = MaterialTheme.typography.titleSmall)
            } else Text(todayText(plan, book.isAudio), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            ProgressLine(plan.fraction, height = 8.dp)
            ReadListenButtons(book, onRead, onListen, Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun WeekChart(days: List<DayLog>, today: LocalDate) {
    val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val read = week.map { d -> days.filter { it.day == d.toEpochDay() }.sumOf { it.readChars } }
    val heard = week.map { d -> days.filter { it.day == d.toEpochDay() }.sumOf { it.heardChars } }
    val top = week.indices.maxOf { read[it] + heard[it] }.coerceAtLeast(20 * ReadingPlan.CHARS_PER_MINUTE)
    val streak = ReadingPlan.streak(days.filter { it.total > 0 }.map { LocalDate.ofEpochDay(it.day) }.toSet(), today)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(if (streak == 0) tr("Începe azi o serie de zile", "Start a streak today") else count(streak.toLong(), tr("zi la rând", "day in a row"), tr("zile la rând", "days in a row")), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                week.forEachIndexed { i, day ->
                    val r = minutesOf(read[i]); val h = minutesOf(heard[i])
                    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = dayText(day, r, h) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (r + h > 0) "${r + h}" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.width(26.dp).height(96.dp), verticalArrangement = Arrangement.Bottom) {
                            Bar(96f * heard[i] / top, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            Bar(96f * read[i] / top, MaterialTheme.colorScheme.primary, if (heard[i] == 0L) RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp) else RoundedCornerShape(0.dp))
                            if (r + h == 0L) Bar(3f, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp))
                        }
                        Text("LMMJVSD"[day.dayOfWeek.value - 1].toString(), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Legend(MaterialTheme.colorScheme.primary, tr("citit", "read")); Legend(MaterialTheme.colorScheme.tertiary, tr("ascultat", "listened")); Text(tr("în minute", "in minutes"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun Bar(height: Float, color: Color, shape: RoundedCornerShape) { if (height > 0) Box(Modifier.fillMaxWidth().height(height.dp).clip(shape).background(color)) }

@Composable
private fun Legend(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(6.dp)); Text(label, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun GoalDialog(book: Book, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val today = LocalDate.now()
    val old = book.goal
    var byDate by rememberSaveable { mutableStateOf(old !is Goal.PerDay) }
    var minutes by rememberSaveable { mutableFloatStateOf(((old as? Goal.PerDay)?.minutes ?: 20).toFloat()) }
    var deadline by rememberSaveable { mutableStateOf((old as? Goal.ByDate)?.deadline?.takeIf { it > today } ?: today.plusDays(13)) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    val goal = if (byDate) Goal.ByDate(deadline) else Goal.PerDay(minutes.toInt())
    val plan = ReadingPlan.today(goal, book.totalChars, book.doneChars, 0, today)
    fun save(d: LocalDate?, m: Int?) { app.scope.launch { app.library.setGoal(book.id, d, m) }; onClose() }

    AlertDialog(
        onClose, title = { Text(tr("Plan pentru „${book.title}”", "Plan for “${book.title}”"), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(byDate, { byDate = true }, { Text(tr("Până la o dată", "By a date")) })
                    FilterChip(!byDate, { byDate = false }, { Text(tr("Timp pe zi", "Time per day")) })
                }
                Spacer(Modifier.height(10.dp))
                if (byDate) OutlinedButton({ calendar = true }) { Text(deadline.pretty()) }
                else {
                    Text(count(minutes.toLong(), tr("minut pe zi", "minute a day"), tr("minute pe zi", "minutes a day")), style = MaterialTheme.typography.titleMedium)
                    StepSlider(tr("Minute pe zi", "Minutes a day"), minutes, 5f..120f, 22) { minutes = it }
                }
                Spacer(Modifier.height(10.dp))
                Text(previewText(goal, plan, book.isAudio), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ if (byDate) save(deadline, null) else save(null, minutes.toInt()) }) { Text(tr("Salvează", "Save")) } },
        dismissButton = { if (old != null) TextButton({ save(null, null) }) { Text(tr("Scoate planul", "Remove the plan")) }; TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
    )
    if (calendar) {
        val state = rememberDatePickerState(
            deadline.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() },
        )
        DatePickerDialog(
            { calendar = false },
            { TextButton({ state.selectedDateMillis?.let { deadline = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; calendar = false }) { Text(tr("Alege", "Choose")) } },
            dismissButton = { TextButton({ calendar = false }) { Text(tr("Renunță", "Cancel")) } },
        ) { DatePicker(state, Modifier.verticalScroll(rememberScrollState())) }
    }
}
