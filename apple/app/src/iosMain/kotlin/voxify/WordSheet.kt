package ro.voxify.app.ui

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import ro.voxify.app.tr
import ro.voxify.core.Lang

/** Where a word is explained. The dictionaries keep their own pages; nothing of theirs is copied into the app. */
fun dictionary(word: String, lang: Lang): Uri =
    if (lang == Lang.EN) "https://en.wiktionary.org/wiki/${Uri.encode(word.lowercase())}#English".toUri() else "https://dexonline.ro/definitie/${Uri.encode(word.lowercase())}".toUri()
private fun translation(text: String, lang: Lang): Uri = "https://translate.google.com/?sl=${if (lang == Lang.EN) "en&tl=ro" else "ro&tl=en"}&op=translate&text=${Uri.encode(text.take(1500))}".toUri()

/** What a word or a passage means, on pages of the web that open over the book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(text: String, lang: Lang, onClose: () -> Unit) {
    val context = LocalContext.current
    val single = text.length < 40 && text.none { it.isWhitespace() }
    fun show(page: Uri) { onClose(); CustomTabsIntent.Builder().build().launchUrl(context, page) }
    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text, style = if (single) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (single) Button({ show(dictionary(text, lang)) }) { Text(if (lang == Lang.EN) tr("Definiția în Wiktionary", "Definition in Wiktionary") else tr("Definiția în dexonline", "Definition in dexonline")) }
                OutlinedButton({ show(translation(text, lang)) }) { Text(if (lang == Lang.EN) tr("Tradu în română", "Translate into Romanian") else tr("Tradu în engleză", "Translate into English")) }
            }
            Text(tr("Traducerea se deschide în Google Translate, căruia îi este trimis textul ales.", "The translation opens in Google Translate, which is sent the chosen text."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
