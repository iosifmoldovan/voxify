package ro.voxify.app.ui

import android.content.Intent
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.Appearance
import ro.voxify.app.data.Settings
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.naturalVoices
import ro.voxify.core.Lang

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val key = rememberTextFieldState()
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    var guide by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val sound = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }

    var spelling by rememberSaveable { mutableStateOf(false) }
    fun respell(change: (Map<String, String>) -> Map<String, String>) {
        app.scope.launch { app.settings.update { it.copy(pronunciations = change(it.pronunciations)) }; app.library.respell() }
    }

    // In the scope of the app, so that leaving the screen does not cut the file short.
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.scope.launch {
            message(try { app.library.writeBackup(uri); "Copia este salvată." } catch (_: Exception) { "Nu am putut salva copia. Alege alt loc și încearcă din nou." })
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.scope.launch {
            message(try { app.library.readBackup(uri)?.let(::restoredText) ?: "Fișierul acesta nu este o copie Voxify." } catch (_: Exception) { "Nu am putut citi copia." })
        }
    }

    val syncProblem by app.sync.problem.collectAsStateWithLifecycle()
    fun useFile(uri: android.net.Uri?) { if (uri != null) app.scope.launch { message(if (app.sync.use(uri)) "Sincronizarea este pornită." else "Fișierul nu a putut fi folosit. Încearcă altul.") } }
    val newSync = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::useFile)
    val oldSync = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::useFile)

    fun test(lang: Lang, natural: Boolean) {
        testing = true
        scope.launch {
            try {
                val file = app.narrator.sample(lang, natural)
                app.player.pause()
                sound.reset(); sound.setDataSource(file.path); sound.prepare(); sound.start()
            } catch (e: IOException) {
                message((e as? CloudException)?.problem?.message?.substringBefore(" Citesc") ?: e.message ?: "Vocea nu răspunde. Încearcă din nou.")
            } finally { testing = false }
        }
    }

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = padding.calculateTopPadding() + 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(nav)
            Text("Setări", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
            SectionTitle("Vocea care citește")
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choice("Vocea naturală Google", "Cea mai apropiată de o carte audio. Fără internet, continuă cu vocea telefonului.", settings.naturalVoice) { set { it.copy(naturalVoice = true) } }
                    Choice("Vocea telefonului", "Gratuită și fără internet, dar mai robotică.", !settings.naturalVoice) { set { it.copy(naturalVoice = false) } }

                    if (settings.naturalVoice && !settings.hasGoogleKey) {
                        Text("Ai nevoie de o cheie de la Google. Se face o singură dată.", style = MaterialTheme.typography.titleSmall)
                        TextButton({ guide = !guide }, contentPadding = PaddingValues(0.dp)) { Text(if (guide) "Ascunde pașii" else "Arată-mi pașii") }
                        if (guide) {
                            Step(1, "Intră în Google Cloud cu contul tău și creează un proiect.")
                            Step(2, "Activează facturarea. Google cere un card chiar dacă rămâi în partea gratuită.")
                            Step(3, "Activează serviciul „Cloud Text-to-Speech API”.")
                            Step(4, "La „Credentials”, creează un „API key” și limitează-l la Cloud Text-to-Speech API.")
                            Step(5, "Copiază cheia și lipește-o mai jos.")
                            OutlinedButton({ links.openUri("https://console.cloud.google.com/apis/library/texttospeech.googleapis.com") }) { Text("Deschide Google Cloud") }
                        }
                        OutlinedSecureTextField(key, Modifier.fillMaxWidth(), label = { Text("Cheia API") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        Button({
                            val typed = key.text.toString()
                            scope.launch { app.settings.setGoogleKey(typed); key.clearText(); app.narrator.retryNow(); test(Lang.RO, true) }
                        }, enabled = key.text.isNotBlank()) { Text("Salvează și testează") }
                        Text("Cheia rămâne criptată pe telefonul tău. Textul cărților pe care le asculți cu această voce este trimis la Google.", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    if (settings.naturalVoice && settings.hasGoogleKey) {
                        Text("Vocea aleasă: ${naturalVoices.firstOrNull { it.id == settings.voice }?.label ?: settings.voice}", style = MaterialTheme.typography.titleSmall)
                        Button({ nav.navigate("voices") { launchSingleTop = true } }) { Text("Compară vocile") }
                        Text("Dacă schimbi vocea, capitolele deja descărcate se înregistrează din nou și consumă iar din limită.", style = MaterialTheme.typography.bodySmall, color = muted)
                        TestRow(testing) { test(it, true) }
                        Text("Folosit luna aceasta", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
                        ProgressLine(settings.usedThisMonth.toFloat() / settings.monthlyLimit, color = MaterialTheme.colorScheme.tertiary, height = 8.dp)
                        Text("${thousands(settings.usedThisMonth)} din ${characters(settings.monthlyLimit)}", style = MaterialTheme.typography.bodySmall, color = muted)
                        Text("Limita lunară", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(950_000L to "Doar gratuit", 2_000_000L to "2 milioane", 4_000_000L to "4 milioane").forEach { (n, label) -> FilterChip(settings.monthlyLimit == n, { set { it.copy(monthlyLimit = n) }; app.narrator.retryNow() }, { Text(label) }) }
                        }
                        Text("Google oferă gratuit primul milion de caractere pe lună, cam două cărți. Peste, costă în jur de 30 $ pe milion. La limită, aplicația trece singură pe vocea telefonului. Contorul numără doar ce folosește această aplicație.", style = MaterialTheme.typography.bodySmall, color = muted)
                        TextButton({ app.scope.launch { app.settings.setGoogleKey(null) } }, contentPadding = PaddingValues(0.dp)) { Text("Șterge cheia de pe telefon", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            SectionTitle("Redare")
            Card {
                Text("Viteza obișnuită. Din player poți pune alta pentru fiecare carte.", color = muted)
                FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    speeds.forEach { v -> FilterChip(settings.speed == v, { set { it.copy(speed = v) } }, { Text(speedLabel(v)) }) }
                }
                Text("Cât sar butoanele înapoi și înainte", Modifier.padding(top = 12.dp), color = muted)
                FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 30).forEach { n -> FilterChip(settings.skipSeconds == n, { set { it.copy(skipSeconds = n) } }, { Text("$n secunde") }) }
                }
            }

            SectionTitle("Căști și mașină")
            Card {
                Text("Ce fac butoanele înainte și înapoi", color = muted)
                FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!settings.headsetSkipsChapter, { set { it.copy(headsetSkipsChapter = false) } }, { Text("Sar ${settings.skipSeconds} secunde") })
                    FilterChip(settings.headsetSkipsChapter, { set { it.copy(headsetSkipsChapter = true) } }, { Text("Schimbă capitolul") })
                }
            }

            SectionTitle("Aspect")
            Card {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Appearance.SYSTEM to "Ca telefonul", Appearance.LIGHT to "Luminos", Appearance.DARK to "Întunecat").forEach { (a, label) -> FilterChip(settings.appearance == a, { set { it.copy(appearance = a) } }, { Text(label) }) }
                }
            }

            SectionTitle("Pronunție")
            Card {
                Text("Dacă vocea spune greșit un nume sau un cuvânt, scrie aici cum să-l citească. Pasajele deja înregistrate care îl conțin se înregistrează din nou.", color = muted)
                settings.pronunciations.entries.sortedBy { it.key.lowercase() }.forEach { (written, said) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$written → $said", Modifier.weight(1f))
                        IconButton({ respell { it - written } }) { Icon(Icons.Rounded.Close, "Șterge pronunția pentru $written") }
                    }
                }
                OutlinedButton({ spelling = true }, Modifier.padding(top = 8.dp)) { Text("Adaugă un cuvânt") }
                if (spelling) SpellingDialog({ spelling = false }) { written, said -> spelling = false; respell { it + (written to said) } }
            }

            SectionTitle("Vocea telefonului")
            Card {
                Text("Este rezerva pentru drumuri fără internet. Verifică să ai instalată vocea în română.", color = muted)
                FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        val opened = listOf(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), Intent("com.android.settings.TTS_SETTINGS")).any { runCatching { context.startActivity(it) }.isSuccess }
                        if (!opened) message("Caută „Text în vorbire” în setările telefonului.")
                    }) { Text("Descarcă voci") }
                    OutlinedButton({ test(Lang.RO, false) }, enabled = !testing) { Text("Testează în română") }
                    OutlinedButton({ test(Lang.EN, false) }, enabled = !testing) { Text("Testează în engleză") }
                }
            }

            SectionTitle("Rezumate și întrebări cu AI")
            Card { AiSettings(settings) }

            SectionTitle("Telefon și tabletă")
            Card {
                if (settings.syncFile == null) {
                    Text("Notițele, caietele, scrisul de pe pagini și progresul pot fi aceleași pe mai multe dispozitive, printr-un fișier din Google Drive. Pe primul dispozitiv creezi fișierul, pe celelalte îl alegi. Cărțile se adaugă separat pe fiecare.", color = muted)
                    FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ newSync.launch("voxify-sincronizare.json") }) { Text("Creează fișierul") }
                        OutlinedButton({ oldSync.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Alege fișierul") }
                    }
                } else {
                    Text(syncProblem ?: if (settings.syncedAt == 0L) "Sincronizez…" else "Sincronizat ultima dată: " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, java.util.Locale.forLanguageTag("ro")).format(java.util.Date(settings.syncedAt)), color = if (syncProblem != null) MaterialTheme.colorScheme.error else muted)
                    FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ app.scope.launch { app.sync.now() } }) { Text("Sincronizează acum") }
                        TextButton({ app.scope.launch { app.sync.stop() } }) { Text("Oprește") }
                    }
                }
            }

            SectionTitle("Copie de siguranță")
            Card {
                Text("Notițele, caietele, progresul și planurile sunt doar pe acest dispozitiv. Salvează-le din când în când într-un fișier, de exemplu în Google Drive. Cărțile și înregistrările nu intră în copie.", color = muted)
                FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ saveBackup.launch("voxify-${LocalDate.now()}.json") }) { Text("Salvează o copie") }
                    OutlinedButton({ openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Adu înapoi o copie") }
                }
            }

            SectionTitle("Versiune")
            Card {
                Text("Voxify $version. Versiunea nouă se instalează peste aceasta, iar cărțile și notițele rămân.", color = muted)
                OutlinedButton({ links.openUri(LATEST) }, Modifier.padding(top = 8.dp)) { Text("Descarcă ultima versiune") }
            }

        }
    }
}

/** Always the newest signed version; the repository is private, so the browser must be signed in to GitHub. */
private const val LATEST = "https://github.com/iosifmoldovan/voxify/releases/latest/download/voxify.apk"

@Composable
private fun SpellingDialog(onClose: () -> Unit, onSave: (String, String) -> Unit) {
    var written by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onClose, title = { Text("Cum se citește") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(written, { written = it }, label = { Text("Cum e scris în carte") }, placeholder = { Text("Spurgeon") }, singleLine = true)
                OutlinedTextField(said, { said = it }, label = { Text("Cum să se audă") }, placeholder = { Text("Spărgin") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onSave(written.trim(), said.trim()) }, enabled = written.isNotBlank() && said.isNotBlank()) { Text("Salvează") } },
        dismissButton = { TextButton(onClose) { Text("Renunță") } },
    )
}

@Composable
private fun Choice(title: String, text: String, selected: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(selected, onClick)
    Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Step(n: Int, text: String) = Row { Text("$n.", Modifier.padding(end = 10.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); Text(text, style = MaterialTheme.typography.bodyMedium) }

@Composable
private fun TestRow(testing: Boolean, onTest: (Lang) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton({ onTest(Lang.RO) }, enabled = !testing) { Text("Ascultă în română") }
    OutlinedButton({ onTest(Lang.EN) }, enabled = !testing) { Text("În engleză") }
}
