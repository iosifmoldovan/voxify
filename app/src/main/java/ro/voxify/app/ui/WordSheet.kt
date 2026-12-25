@file:OptIn(ExperimentalMaterial3Api::class)

package ro.voxify.app.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.tr
import ro.voxify.core.Lang

/** Where a word is explained. The dictionaries keep their own pages; nothing of theirs is copied into the app. */
fun dictionary(word: String, lang: Lang): Uri =
    if (lang == Lang.EN) "https://en.wiktionary.org/wiki/${Uri.encode(word.lowercase())}#English".toUri() else "https://dexonline.ro/definitie/${Uri.encode(word.lowercase())}".toUri()

/** A window over the lower part of the screen, so that the book stays in sight. */
private class HalfWindow(private val context: Context) {
    private var session: CustomTabsSession? = null
    private val connection = object : CustomTabsServiceConnection() {
        override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) { client.warmup(0); session = client.newSession(null) }
        override fun onServiceDisconnected(name: ComponentName) { session = null }
    }
    private val bound = CustomTabsClient.getPackageName(context, null)?.let { runCatching { CustomTabsClient.bindCustomTabsService(context, it, connection) }.getOrDefault(false) } == true

    fun open(page: Uri): Boolean = try {
        val height = (context.resources.displayMetrics.heightPixels * 0.62f).toInt()
        CustomTabsIntent.Builder(session).setInitialActivityHeightPx(height).setShowTitle(true).build().apply { intent.addFlags(if (session == null) Intent.FLAG_ACTIVITY_NEW_TASK else 0) }.launchUrl(context, page)
        true
    } catch (_: ActivityNotFoundException) { false }
    fun close() { if (bound) runCatching { context.unbindService(connection) } }
}

/** What a word or a passage means: its translation here, its definition in a dictionary. */
@Composable
fun WordSheet(text: String, lang: Lang, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val window = remember { HalfWindow(context) }
    DisposableEffect(window) { onDispose { window.close() } }
    var fetched by remember { mutableStateOf(0) }
    var fetching by remember { mutableStateOf(false) }
    val ready by produceState<Boolean?>(null, fetched) { value = app.translator.isReady() }
    val translated by produceState<String?>(null, ready, text) { if (ready == true) value = app.translator.translate(text, lang) ?: tr("Traducerea nu a reușit.", "The translation failed.") }
    val single = text.length < 40 && text.none { it.isWhitespace() }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = if (single) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
            Text(if (lang == Lang.EN) tr("În română", "In Romanian") else tr("În engleză", "In English"), style = MaterialTheme.typography.titleSmall, color = quiet)
            when {
                ready == null || (ready == true && translated == null) -> Text("…", color = quiet)
                ready == true -> SelectionContainer { Text(translated!!, style = MaterialTheme.typography.bodyLarge) }
                fetching -> Text(tr("Descarc fișierul pentru traducere…", "Downloading the translation file…"), color = quiet)
                else -> {
                    Text(tr("Traducerea se face pe telefon, după o singură descărcare de aproximativ 30 MB.", "Translation happens on your phone, after a single download of about 30 MB."), color = quiet)
                    OutlinedButton({
                        fetching = true
                        app.scope.launch { if (!app.translator.download()) message(tr("Descărcarea nu a reușit. Verifică internetul și încearcă din nou.", "The download failed. Check your internet connection and try again.")); fetching = false; fetched++ }
                    }) { Text(tr("Descarcă traducerea", "Download translation")) }
                }
            }
            if (single) Button({ if (!window.open(dictionary(text, lang))) message(tr("Nu am găsit un browser pe telefon.", "No browser was found on this phone.")) }) { Text(if (lang == Lang.EN) tr("Definiția în Wiktionary", "Definition in Wiktionary") else tr("Definiția în dexonline", "Definition in dexonline")) }
        }
    }
}
