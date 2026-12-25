package ro.voxify.app.ui

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ro.voxify.app.ai.AiException
import ro.voxify.app.ai.AiModel
import ro.voxify.app.ai.AiService
import ro.voxify.app.ai.Assistant
import ro.voxify.app.app
import ro.voxify.app.data.Settings
import ro.voxify.app.tr

/** Which of the reader's own accounts answers questions about books. */
@Composable
fun AiSettings(settings: Settings) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val links = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var signing by remember { mutableStateOf<Job?>(null) }
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    Text(tr("Rezumate, explicații și întrebări despre cărți, cu contul tău. Fără cont, butoanele nu apar în aplicație.", "Summaries, explanations and questions about your books, using your own account. Without an account, the buttons don't appear in the app."), color = muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AiService.entries.forEach { s -> FilterChip(settings.ai == s, { set { it.copy(ai = s, aiModel = "") } }, { Text(s.label) }) }
    }
    when (val service = settings.ai) {
        AiService.NONE -> {}
        AiService.CLAUDE_APP -> Text(tr("Întrebarea și pasajele se deschid în aplicația Claude, unde folosești abonamentul tău. Claude nu permite altor aplicații să se conecteze direct la abonament.", "The question and the passages open in the Claude app, where you use your own subscription. Claude doesn't let other apps connect to a subscription directly."), style = MaterialTheme.typography.bodySmall, color = muted)
        AiService.CHATGPT -> {
            if (settings.hasAi) TextButton({ app.scope.launch { app.chatGpt.signOut() } }) { Text(tr("Deconectează contul", "Disconnect the account"), color = MaterialTheme.colorScheme.error) }
            else if (signing?.isActive == true) {
                Text(tr("Conectează-te în pagina ChatGPT care s-a deschis, apoi întoarce-te aici.", "Sign in on the ChatGPT page that opened, then come back here."), color = muted)
                TextButton({ signing?.cancel(); signing = null }) { Text(tr("Renunță", "Cancel")) }
            } else Button({
                signing = app.scope.launch {
                    try {
                        val who = app.chatGpt.signIn { page -> browse(context, page) }
                        message(tr("Conectat${if (who.isEmpty()) "" else " ca $who"}.", "Connected${if (who.isEmpty()) "" else " as $who"}."))
                    } catch (e: CancellationException) { throw e } catch (e: AiException) { message(e.message!!) } catch (_: java.io.IOException) { message(tr("Conectarea nu a reușit. Încearcă din nou.", "The sign-in failed. Try again.")) }
                    signing = null
                }
            }) { Text(tr("Continuă cu ChatGPT", "Continue with ChatGPT")) }
            Text(tr("Te conectezi pe pagina OpenAI; Voxify nu vede parola. Întrebările se scad din planul tău, iar limita pentru Voxify o alegi în ChatGPT.", "You sign in on OpenAI's page; Voxify never sees your password. Questions count towards your plan, and you set the limit for Voxify in ChatGPT."), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        AiService.OPENAI_KEY, AiService.CLAUDE_KEY -> {
            val name = if (service == AiService.CLAUDE_KEY) Assistant.CLAUDE else Assistant.OPENAI
            if (settings.hasAi) TextButton({ app.scope.launch { app.settings.setSecret(name, null) } }) { Text(tr("Șterge cheia de pe telefon", "Delete the key from this phone"), color = MaterialTheme.colorScheme.error) }
            else key(service) {
                val typed = rememberTextFieldState()
                OutlinedButton({ links.openUri(if (service == AiService.CLAUDE_KEY) "https://platform.claude.com/settings/keys" else "https://platform.openai.com/api-keys") }) { Text(tr("Creează o cheie", "Create a key")) }
                OutlinedSecureTextField(typed, Modifier.fillMaxWidth(), label = { Text(tr("Cheia API", "API key")) })
                Button({ val k = typed.text.toString(); typed.clearText(); app.scope.launch { app.settings.setSecret(name, k) } }, enabled = typed.text.isNotBlank()) { Text(tr("Salvează", "Save")) }
            }
            Text(tr("Cheia rămâne criptată pe telefon. Folosirea ei se plătește separat de abonament.", "The key stays encrypted on your phone. Its use is billed separately from any subscription."), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    if (settings.ai.answers && settings.hasAi) {
        var trouble by remember { mutableStateOf<String?>(null) }
        val models by produceState<List<AiModel>?>(null, settings.ai) { trouble = null; value = try { app.assistant.models() } catch (e: AiException) { trouble = e.message; emptyList() } }
        Text(tr("Modelul", "Model"), style = MaterialTheme.typography.titleSmall)
        if (models == null) Text(tr("Caut modelele contului…", "Looking up the account's models…"), color = muted)
        trouble?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            models.orEmpty().take(8).forEachIndexed { i, m -> FilterChip(settings.aiModel == m.id || (settings.aiModel.isEmpty() && i == 0), { set { it.copy(aiModel = m.id) } }, { Text(m.label) }) }
        }
    }
}

private fun browse(context: android.content.Context, page: Uri): Boolean = try {
    CustomTabsIntent.Builder().build().launchUrl(context, page)
    true
} catch (_: android.content.ActivityNotFoundException) { false }
