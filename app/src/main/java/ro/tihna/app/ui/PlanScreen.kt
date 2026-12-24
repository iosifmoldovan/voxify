@file:OptIn(ExperimentalMaterial3Api::class)

package ro.tihna.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventNote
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
import androidx.compose.material3.Slider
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch
import ro.tihna.app.app
import ro.tihna.app.data.Book
import ro.tihna.app.data.DayLog
import ro.tihna.app.data.Settings
import ro.tihna.app.work.Reminder
import ro.tihna.core.Goal
import ro.tihna.core.ReadingPlan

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
    var editing by remember { mutableStateOf<Book?>(null) }
    var picking by remember { mutableStateOf(false) }
    var clockOpen by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { Text("Planul de citit", style = MaterialTheme.typography.headlineLarge); Spacer(Modifier.height(18.dp)) }
        if (books.isEmpty()) item { EmptyState(Icons.Rounded.EventNote, "Întâi o carte", "După ce adaugi o carte în bibliotecă, îi poți pune aici un termen sau un timp pe zi.") }
        items(planned, key = { it.id }) { book ->
            val done = days.filter { it.bookId == book.id && it.day == today.toEpochDay() }.sumOf { it.total }
            TodayCard(book, done, today, { editing = book }, { nav.reader(book.id) }) { app.player.play(book); nav.navigate("player") { launchSingleTop = true } }
            Spacer(Modifier.height(12.dp))
        }
        if (free.isNotEmpty()) item {
            if (planned.isEmpty()) Text("Alege o carte și spune până când vrei să o termini sau cât timp ai pe zi. Aplicația calculează porția zilnică, iar cititul și ascultatul se adună împreună.", Modifier.padding(bottom = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (planned.isEmpty()) Button({ picking = true }) { Text("Fă un plan") } else OutlinedButton({ picking = true }) { Text("Planifică altă carte") }
        }
        if (books.isNotEmpty()) {
            item { SectionTitle("Ultimele 7 zile"); WeekChart(days, today) }
            item {
                SectionTitle("Memento zilnic")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled = settings.reminderAt != null) { clockOpen = true }) {
                        Text(settings.reminderAt?.let { "În jur de %d:%02d".format(it / 60, it % 60) } ?: "Oprit", style = MaterialTheme.typography.titleMedium)
                        Text("Apare doar dacă nu ai terminat porția zilei.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(settings.reminderAt != null, { on ->
                        if (on) { askNotifications(); clockOpen = true } else scope.launch { app.settings.update { it.copy(reminderAt = null) }; Reminder.schedule(context, null) }
                    })
                }
            }
        }
    }

    editing?.let { GoalDialog(it) { editing = null } }
    if (picking) AlertDialog(
        { picking = false }, title = { Text("Ce carte planifici?") }, confirmButton = { TextButton({ picking = false }) { Text("Renunță") } },
        text = {
            LazyColumn { items(free, key = { it.id }) { b -> Text(b.title, Modifier.fillMaxWidth().clickable { picking = false; editing = b }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
        },
    )
    if (clockOpen) {
        val start = settings.reminderAt ?: (20 * 60 + 30)
        val time = rememberTimePickerState(start / 60, start % 60, true)
        AlertDialog(
            { clockOpen = false }, text = { TimePicker(time) },
            confirmButton = { TextButton({ clockOpen = false; val at = time.hour * 60 + time.minute; scope.launch { app.settings.update { it.copy(reminderAt = at) }; Reminder.schedule(context, at) } }) { Text("Salvează") } },
            dismissButton = { TextButton({ clockOpen = false }) { Text("Renunță") } },
        )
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
                    Text(
                        when {
                            plan.overdue -> "Termenul a trecut. Alege altă dată."
                            book.goal is Goal.PerDay -> "O termini în jur de ${plan.finishDate?.pretty()}"
                            else -> "Termen: ${plan.finishDate?.pretty()}"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (plan.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onEdit) { Text("Schimbă") }
            }
            Spacer(Modifier.height(14.dp))
            if (plan.isDone) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
                Text("Gata pe azi", style = MaterialTheme.typography.titleSmall)
            } else Text("Azi: ${count(pagesOf(plan.remainingChars), "pagină", "pagini")}, cam ${duration(minutesOf(plan.remainingChars))}", style = MaterialTheme.typography.titleSmall)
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
            Text(if (streak == 0) "Începe azi o serie de zile" else count(streak.toLong(), "zi la rând", "zile la rând"), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                week.forEachIndexed { i, day ->
                    val r = minutesOf(read[i]); val h = minutesOf(heard[i])
                    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${day.pretty()}: $r minute citite, $h minute ascultate" }, horizontalAlignment = Alignment.CenterHorizontally) {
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
                Legend(MaterialTheme.colorScheme.primary, "citit"); Legend(MaterialTheme.colorScheme.tertiary, "ascultat"); Text("în minute", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    var byDate by remember { mutableStateOf(old !is Goal.PerDay) }
    var minutes by remember { mutableFloatStateOf(((old as? Goal.PerDay)?.minutes ?: 20).toFloat()) }
    var deadline by remember { mutableStateOf((old as? Goal.ByDate)?.deadline?.takeIf { it > today } ?: today.plusDays(13)) }
    var calendar by remember { mutableStateOf(false) }
    val goal = if (byDate) Goal.ByDate(deadline) else Goal.PerDay(minutes.toInt())
    val plan = ReadingPlan.today(goal, book.totalChars, book.doneChars, 0, today)
    fun save(d: LocalDate?, m: Int?) { app.scope.launch { app.library.setGoal(book.id, d, m) }; onClose() }

    AlertDialog(
        onClose, title = { Text("Plan pentru „${book.title}”", maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(byDate, { byDate = true }, { Text("Până la o dată") })
                    FilterChip(!byDate, { byDate = false }, { Text("Timp pe zi") })
                }
                Spacer(Modifier.height(10.dp))
                if (byDate) OutlinedButton({ calendar = true }) { Text(deadline.pretty()) }
                else {
                    Text(count(minutes.toLong(), "minut pe zi", "minute pe zi"), style = MaterialTheme.typography.titleMedium)
                    Slider(minutes, { minutes = it }, valueRange = 5f..120f, steps = 22)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (byDate) "Înseamnă cam ${count(pagesOf(plan.targetChars), "pagină", "pagini")} sau ${duration(minutesOf(plan.targetChars))} pe zi."
                    else "O termini în jur de ${plan.finishDate?.pretty()}.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton({ if (byDate) save(deadline, null) else save(null, minutes.toInt()) }) { Text("Salvează") } },
        dismissButton = { Row { if (old != null) TextButton({ save(null, null) }) { Text("Scoate planul") }; TextButton(onClose) { Text("Renunță") } } },
    )
    if (calendar) {
        val state = rememberDatePickerState(
            deadline.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() },
        )
        DatePickerDialog({ calendar = false }, { TextButton({ state.selectedDateMillis?.let { deadline = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; calendar = false }) { Text("Alege") } }) { DatePicker(state) }
    }
}
