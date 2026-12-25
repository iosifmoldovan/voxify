@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.Texts
import ro.voxify.app.VoxifyApp
import ro.voxify.app.ai.AiException
import ro.voxify.app.ai.AiService
import ro.voxify.app.ai.Assistant
import ro.voxify.app.app
import ro.voxify.app.data.Book
import ro.voxify.app.data.OpenBook
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.core.BookQuestion
import ro.voxify.core.Position

/** A question and its answer. They stay while the book is open, so that going to a passage and coming back costs nothing. */
class Asking(private val app: VoxifyApp, private val scope: CoroutineScope) {
    var title by mutableStateOf(""); private set
    var answer by mutableStateOf(""); private set
    var question by mutableStateOf<BookQuestion?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    private var job: Job? = null

    private fun ask(name: String, settings: Settings, make: () -> BookQuestion) {
        job?.cancel()
        title = name; answer = ""; problem = null; busy = true; question = null
        job = scope.launch {
            try {
                val q = withContext(Dispatchers.Default) { make() }
                question = q
                if (settings.ai == AiService.CLAUDE_APP) { if (!Assistant.openClaude(app, q)) problem = tr("Aplicația Claude nu este instalată pe telefon.", "The Claude app is not installed on this phone.") }
                else answer = app.assistant.answer(q) { answer = it }
            } catch (e: AiException) { problem = e.message }
            busy = false
        }
    }
    fun summary(open: OpenBook, chapter: Int, settings: Settings) = ask(tr("Rezumat: ${open.content.chapters[chapter].title}", "Summary: ${open.content.chapters[chapter].title}"), settings) { BookQuestion.summary(open.content, chapter, Texts.english) }
    fun explain(open: OpenBook, passage: Selection, settings: Settings) = ask(tr("Pasajul explicat", "The passage explained"), settings) { BookQuestion.explain(open.content, passage.from, passage.to, Texts.english) }
    fun about(open: OpenBook, at: Position, words: String, settings: Settings) = ask(words, settings) { BookQuestion.ask(open.content, at, words, Texts.english) }
}

@Composable
fun rememberAsking(bookId: String): Asking {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    return remember(bookId) { Asking(app, scope) }
}

/** Asks about a book: a summary of the chapter, a passage explained, or any question. Every answer leads back to its passages. */
@Composable
fun AskSheet(asking: Asking, book: Book, open: OpenBook, at: Position, settings: Settings, onClose: () -> Unit, onGo: (Position) -> Unit) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    var typed by rememberSaveable { mutableStateOf("") }
    val title = asking.title; val answer = asking.answer; val busy = asking.busy
    fun question() { val q = typed.trim(); if (q.isNotEmpty()) { asking.about(open, at, q, settings); typed = "" } }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (title.isEmpty()) tr("Întreabă despre carte", "Ask about the book") else title, style = MaterialTheme.typography.titleMedium, maxLines = 3)
            if (busy && answer.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            asking.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (answer.isNotEmpty()) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SelectionContainer { Text(answer, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.5.em)) }
                val places = asking.question?.places.orEmpty()
                val sources = BookQuestion.sources(answer).filter { it in 1..places.size }
                if (sources.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sources.take(24).forEach { n -> AssistChip({ onGo(places[n - 1]) }, { Text("[$n] ${open.content.chapters[places[n - 1].chapter].title.take(22)}") }) }
                }
                if (!busy) Row {
                    TextButton({
                        app.clip(book, "$title\n\n${answer.replace(Regex(" ?\\[\\d+]"), "")}", sources.firstOrNull()?.let { places[it - 1] } ?: at) { message(tr("Pus în caietul cărții.", "Added to the book's notebook.")) }
                        onClose()
                    }) { Text(tr("Pune în caiet", "Add to notebook")) }
                }
                Text(tr("Răspuns scris de AI. Verifică-l în pasajele de mai sus.", "Written by AI. Check it against the passages above."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SuggestionChip({ asking.summary(open, at.chapter, settings) }, { Text(tr("Rezumă capitolul", "Summarise the chapter")) }) }
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("De exemplu: unde se vorbește despre…?", "For example: where does it talk about…?")) }, maxLines = 4, shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { question() }),
                trailingIcon = { IconButton({ question() }, enabled = typed.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, tr("Întreabă", "Ask")) } },
            )
            Text(tr("Pasajele potrivite din carte sunt trimise la ${if (settings.ai == AiService.CLAUDE_KEY || settings.ai == AiService.CLAUDE_APP) "Claude" else "OpenAI"}, cu contul tău.", "The relevant passages of the book are sent to ${if (settings.ai == AiService.CLAUDE_KEY || settings.ai == AiService.CLAUDE_APP) "Claude" else "OpenAI"}, using your account."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
