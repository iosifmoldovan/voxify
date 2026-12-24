package ro.tihna.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
import ro.tihna.app.app
import ro.tihna.app.data.Book
import ro.tihna.core.ReadingPlan

/** Shows a short message at the bottom of the screen, from anywhere. */
val LocalMessage = staticCompositionLocalOf<(String) -> Unit> { {} }

private val coverTones = listOf(0xFF1C5A47, 0xFF7A3B2E, 0xFF2F4B73, 0xFF6A4C8C, 0xFF8A5B00, 0xFF37474F, 0xFF7B2F4F).map { Color(it) }

@Composable
fun Cover(book: Book, width: Dp, modifier: Modifier = Modifier) {
    val file = LocalContext.current.app.library.cover(book)
    val shape = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)
    Box(modifier.width(width).aspectRatio(0.68f).clip(shape).background(coverTones[(book.title.hashCode() % coverTones.size).absoluteValue])) {
        if (file != null) AsyncImage(file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else {
            Box(Modifier.fillMaxHeight().width(width * 0.06f).background(Color.Black.copy(alpha = 0.18f)))
            Column(Modifier.fillMaxSize().padding(start = width * 0.14f, end = width * 0.09f, top = width * 0.14f, bottom = width * 0.1f), verticalArrangement = Arrangement.SpaceBetween) {
                Text(book.title, color = Color.White, fontFamily = Literata, fontWeight = FontWeight.SemiBold, fontSize = (width.value * 0.115f).sp, lineHeight = (width.value * 0.145f).sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Text(book.author, color = Color.White.copy(alpha = 0.8f), fontFamily = Figtree, fontSize = (width.value * 0.08f).coerceAtLeast(8f).sp, lineHeight = (width.value * 0.1f).coerceAtLeast(10f).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 5.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        action()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 24.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)

private val romanian = Locale.forLanguageTag("ro-RO")
fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern(if (year == LocalDate.now().year) "d MMMM" else "d MMMM yyyy", romanian))
fun Long.prettyDate(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate().pretty()

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Romanian puts "de" between the number and the noun from 20 on, except after 1–19 endings. */
fun count(n: Long, one: String, many: String): String = when {
    n == 1L -> "1 $one"
    n == 0L || n % 100 in 1..19 -> "$n $many"
    else -> "$n de $many"
}

fun minutesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_MINUTE - 1) / ReadingPlan.CHARS_PER_MINUTE
fun pagesOf(chars: Long): Long = (chars + ReadingPlan.CHARS_PER_PAGE - 1) / ReadingPlan.CHARS_PER_PAGE
fun duration(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h" + if (minutes % 60 == 0L) "" else " ${minutes % 60} min"
fun percent(f: Float): String = "${(f * 100).toInt()}%"
fun megabytes(bytes: Long): String = "${(bytes / 1_000_000.0).let { if (it < 10) "%.1f".format(romanian, it) else it.toInt().toString() }} MB"
