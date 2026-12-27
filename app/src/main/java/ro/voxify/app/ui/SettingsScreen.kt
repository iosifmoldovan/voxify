package ro.voxify.app.ui

import android.content.Intent
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.launch
import ro.voxify.app.AppLanguage
import ro.voxify.app.BuildConfig
import ro.voxify.app.ai.AiService
import ro.voxify.app.app
import ro.voxify.app.data.Appearance
import ro.voxify.app.data.Settings
import ro.voxify.app.tr
import ro.voxify.app.voice.CloudException
import ro.voxify.app.voice.HdVoice
import ro.voxify.app.voice.ModelStatus
import ro.voxify.app.voice.Narrator
import ro.voxify.app.voice.naturalVoices
import ro.voxify.core.Lang

/** The parts of the settings. The first screen only names them and says how each is set now. */
enum class SettingsPage(val route: String, val icon: ImageVector, private val ro: String, private val en: String) {
    VOICE("voice", Icons.Rounded.RecordVoiceOver, "Vocea care citește", "Reading voice"),
    PLAYBACK("playback", Icons.Rounded.Headphones, "Redare", "Playback"),
    WORDS("words", Icons.Rounded.Spellcheck, "Pronunție", "Pronunciation"),
    LOOK("look", Icons.Rounded.Palette, "Aspect și limbă", "Appearance and language"),
    AI("ai", Icons.Rounded.AutoAwesome, "Rezumate și întrebări cu AI", "AI summaries and questions"),
    DATA("data", Icons.Rounded.CloudSync, "Copie și sincronizare", "Backup and sync");
    val title get() = tr(ro, en)
}

@Composable
fun SettingsScreen(nav: NavHostController, settings: Settings, padding: PaddingValues) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    var privacy by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Line(page: SettingsPage, now: String) = LinkRow(page.icon, page.title, now) { nav.navigate("settings/${page.route}") { launchSingleTop = true } }

    SettingsFrame(tr("Setări", "Settings"), nav, padding) {
        RowGroup(tr("Ascultare", "Listening")) {
            Line(SettingsPage.VOICE, voiceSummary(settings))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Line(SettingsPage.PLAYBACK, tr("Viteza ${speedLabel(settings.speed)} · salt de ${settings.skipSeconds} secunde", "Speed ${speedLabel(settings.speed)} · skips ${settings.skipSeconds} seconds"))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Line(SettingsPage.WORDS, settings.pronunciations.size.let { n -> if (n == 0) tr("Nume și cuvinte pe care vocea le spune greșit", "Names and words the voice says wrong") else tr(count(n.toLong(), "cuvânt", "cuvinte"), count(n.toLong(), "word", "words")) })
        }
        RowGroup(tr("Aplicație", "App")) {
            Line(SettingsPage.LOOK, appearances.first { it.first == settings.appearance }.second + " · " + languages.first { it.first == settings.language }.second)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Line(SettingsPage.AI, if (settings.ai == AiService.NONE) tr("Oprite", "Off") else settings.ai.label)
        }
        RowGroup(tr("Datele tale", "Your data")) {
            Line(SettingsPage.DATA, if (settings.syncFile != null) tr("Sincronizarea este pornită", "Sync is on") else tr("Notițele sunt doar pe acest dispozitiv", "Your notes are only on this device"))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LinkRow(Icons.Rounded.Lock, tr("Confidențialitate", "Privacy"), tr("Fără cont, reclame sau server propriu", "No account, ads or server of its own")) { privacy = true }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LinkRow(Icons.Rounded.SystemUpdate, tr("Versiunea $version", "Version $version"), if (BuildConfig.PLAY) tr("Vezi în Google Play", "See in Google Play") else tr("Descarcă ultima versiune", "Download the latest version")) { links.openUri(if (BuildConfig.PLAY) STORE else LATEST) }
        }
    }
    if (privacy) PrivacySheet { privacy = false }
}

@Composable
fun SettingsPageScreen(page: SettingsPage, nav: NavHostController, settings: Settings, padding: PaddingValues) = SettingsFrame(page.title, nav, padding) {
    when (page) {
        SettingsPage.VOICE -> VoicePage(nav, settings)
        SettingsPage.PLAYBACK -> PlaybackPage(settings)
        SettingsPage.WORDS -> WordsPage(settings)
        SettingsPage.LOOK -> LookPage(settings)
        SettingsPage.AI -> Card(Modifier.padding(top = 16.dp)) { AiSettings(settings) }
        SettingsPage.DATA -> DataPage(settings)
    }
}

@Composable
private fun SettingsFrame(title: String, nav: NavHostController, padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Column {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = padding.calculateTopPadding() + 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(nav)
        Text(title, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.headlineSmall)
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = padding.calculateBottomPadding() + 24.dp), content = content)
}

/** Rows that belong together, under a small name. */
@Composable
private fun RowGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) { Column(content = content) }
}

private val appearances get() = listOf(Appearance.SYSTEM to tr("Ca telefonul", "Same as phone"), Appearance.LIGHT to tr("Luminos", "Light"), Appearance.DARK to tr("Întunecat", "Dark"))
private val languages get() = listOf(AppLanguage.SYSTEM to tr("Ca telefonul", "Same as phone"), AppLanguage.ROMANIAN to "Română", AppLanguage.ENGLISH to "English")

private fun voiceSummary(s: Settings) = when {
    s.naturalVoice && s.hasGoogleKey -> "Google · ${s.voice}"
    s.naturalVoice -> tr("Vocea telefonului · Google cere o cheie", "Phone voice · Google needs a key")
    s.hdVoices -> hdName
    else -> tr("Vocea telefonului", "Phone voice")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoicePage(nav: NavHostController, settings: Settings) {
    val context = LocalContext.current
    val app = context.app
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val key = rememberTextFieldState()
    var guide by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val sound = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    val hd = HdVoice.entries.associateWith { hdStatus(it) }
    var hdOpen by rememberSaveable { mutableStateOf(false) }

    fun test(lang: Lang, natural: Boolean, hdVoice: Boolean = false) {
        testing = true
        scope.launch {
            try {
                val file = if (hdVoice) app.narrator.preview(app.narrator.sampleText(lang), lang, Narrator.HD + if (lang == Lang.EN) settings.speaker else "") else app.narrator.sample(lang, natural)
                app.player.pause()
                sound.reset(); sound.setDataSource(file.path); sound.prepare(); sound.start()
            } catch (e: IOException) {
                message((e as? CloudException)?.problem?.message?.substringBefore(tr(" Citesc", " Using")) ?: e.message ?: tr("Vocea nu răspunde. Încearcă din nou.", "The voice isn't responding. Try again."))
            } finally { testing = false }
        }
    }

    Card(Modifier.padding(top = 16.dp)) {
        val someReady = hd.values.any { it == ModelStatus.Ready }
        Choice(hdName, hdText, settings.readsHd) { if (someReady) set { it.copy(naturalVoice = false, hdVoices = true) } else hdOpen = !hdOpen }
        Choice(tr("Vocea naturală Google", "Google natural voice"), tr("Cea mai apropiată de o carte audio · Cu internet și cheie", "The closest to an audiobook · Needs internet and a key"), settings.naturalVoice) { hdOpen = false; set { it.copy(naturalVoice = true) } }
        Choice(tr("Vocea telefonului", "Phone voice"), tr("Gratuită și fără internet, dar mai robotică", "Free and offline, but more robotic"), !settings.naturalVoice && !settings.hdVoices) { hdOpen = false; set { it.copy(naturalVoice = false, hdVoices = false) } }
        TextButton({ nav.navigate("voices") { launchSingleTop = true } }, Modifier.padding(start = 36.dp)) { Text(tr("Compară vocile", "Compare voices")) }
    }

    // The language of the app first: most books will be in it.
    if (settings.readsHd || hdOpen || hd.values.any { it is ModelStatus.Loading || it is ModelStatus.Stopped }) hd.entries.sortedBy { !it.key.lang.tag.startsWith(tr("ro", "en")) }.forEach { (voice, status) ->
        Card(Modifier.padding(top = 16.dp)) { HdVoicePanel(voice, status, settings, { test(voice.lang, false, hdVoice = true) }, testing) }
    }
    if (settings.naturalVoice) Card(Modifier.padding(top = 16.dp)) {
        if (!settings.hasGoogleKey) {
            Text(tr("Ai nevoie de o cheie de la Google. Se face o singură dată.", "You need a key from Google. You only do this once."), style = MaterialTheme.typography.titleSmall)
            TextButton({ guide = !guide }, contentPadding = PaddingValues(0.dp)) { Text(if (guide) tr("Ascunde pașii", "Hide the steps") else tr("Arată-mi pașii", "Show me the steps")) }
            if (guide) {
                Step(1, tr("Intră în Google Cloud cu contul tău și creează un proiect.", "Sign in to Google Cloud with your account and create a project."))
                Step(2, tr("Activează facturarea. Google cere un card chiar dacă rămâi în partea gratuită.", "Turn on billing. Google asks for a card even if you stay within the free part."))
                Step(3, tr("Activează serviciul „Cloud Text-to-Speech API”.", "Turn on “Cloud Text-to-Speech API”."))
                Step(4, tr("La „Credentials”, creează un „API key” și limitează-l la Cloud Text-to-Speech API.", "Under “Credentials”, create an “API key” and restrict it to Cloud Text-to-Speech API."))
                Step(5, tr("Copiază cheia și lipește-o mai jos.", "Copy the key and paste it below."))
                OutlinedButton({ links.openUri("https://console.cloud.google.com/apis/library/texttospeech.googleapis.com") }) { Text(tr("Deschide Google Cloud", "Open Google Cloud")) }
            }
            OutlinedSecureTextField(key, Modifier.fillMaxWidth(), label = { Text(tr("Cheia API", "API key")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Button({
                val typed = key.text.toString()
                scope.launch { app.settings.setGoogleKey(typed); key.clearText(); app.narrator.retryNow(); test(Lang.RO, true) }
            }, enabled = key.text.isNotBlank()) { Text(tr("Salvează și testează", "Save and test")) }
            Text(tr("Cheia rămâne criptată pe telefonul tău. Textul cărților pe care le asculți cu această voce este trimis la Google.", "The key stays encrypted on your phone. The text of the books you listen to with this voice is sent to Google."), style = MaterialTheme.typography.bodySmall, color = muted)
        } else {
            Text(tr("Vocea aleasă: ${naturalVoices.firstOrNull { it.id == settings.voice }?.label ?: settings.voice}", "Chosen voice: ${naturalVoices.firstOrNull { it.id == settings.voice }?.label ?: settings.voice}"), style = MaterialTheme.typography.titleSmall)
            Text(tr("Dacă schimbi vocea, capitolele deja descărcate se înregistrează din nou și consumă iar din limită.", "If you change the voice, chapters already downloaded are recorded again and count towards the limit again."), style = MaterialTheme.typography.bodySmall, color = muted)
            TestRow(testing) { test(it, true) }
            Text(tr("Folosit luna aceasta", "Used this month"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
            ProgressLine(settings.usedThisMonth.toFloat() / settings.monthlyLimit, color = MaterialTheme.colorScheme.tertiary, height = 8.dp)
            Text(tr("${thousands(settings.usedThisMonth)} din ${characters(settings.monthlyLimit)}", "${thousands(settings.usedThisMonth)} of ${characters(settings.monthlyLimit)}"), style = MaterialTheme.typography.bodySmall, color = muted)
            Text(tr("Limita lunară", "Monthly limit"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(950_000L to tr("Doar gratuit", "Free only"), 2_000_000L to tr("2 milioane", "2 million"), 4_000_000L to tr("4 milioane", "4 million")).forEach { (n, label) -> FilterChip(settings.monthlyLimit == n, { set { it.copy(monthlyLimit = n) }; app.narrator.retryNow() }, { Text(label) }) }
            }
            Text(tr("Google oferă gratuit primul milion de caractere pe lună, cam două cărți. Peste, costă în jur de 30 $ pe milion. La limită, aplicația trece singură pe vocea telefonului. Contorul numără doar ce folosește această aplicație.", "Google gives the first million characters each month for free, about two books. Beyond that it costs around $30 per million. At the limit, the app switches to the phone's voice by itself. The counter covers only what this app uses."), style = MaterialTheme.typography.bodySmall, color = muted)
            TextButton({ app.scope.launch { app.settings.setGoogleKey(null) } }, contentPadding = PaddingValues(0.dp)) { Text(tr("Șterge cheia de pe telefon", "Delete the key from this phone"), color = MaterialTheme.colorScheme.error) }
        }
    }

    SectionTitle(tr("Vocea telefonului", "Phone voice"))
    Card {
        Text(tr("Este rezerva pentru drumuri fără internet. Verifică să ai instalată vocea în română.", "It takes over when you have no internet. Make sure the voice for your books' language is installed."), color = muted)
        FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                val opened = listOf(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), Intent("com.android.settings.TTS_SETTINGS")).any { runCatching { context.startActivity(it) }.isSuccess }
                if (!opened) message(tr("Caută „Text în vorbire” în setările telefonului.", "Look for “Text-to-speech” in your phone's settings."))
            }) { Text(tr("Descarcă voci", "Download voices")) }
            OutlinedButton({ test(Lang.RO, false) }, enabled = !testing) { Text(tr("Testează în română", "Test in Romanian")) }
            OutlinedButton({ test(Lang.EN, false) }, enabled = !testing) { Text(tr("Testează în engleză", "Test in English")) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackPage(settings: Settings) {
    val app = LocalContext.current.app
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    Spacer(Modifier.height(16.dp))
    Card {
        Text(tr("Viteza obișnuită. Din player poți pune alta pentru fiecare carte.", "The usual speed. You can set another one for each book in the player."), color = muted)
        FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            speeds.forEach { v -> FilterChip(settings.speed == v, { set { it.copy(speed = v) } }, { Text(speedLabel(v)) }) }
        }
        Text(tr("Cât sar butoanele înapoi și înainte", "How far the back and forward buttons skip"), Modifier.padding(top = 12.dp), color = muted)
        FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(10, 15, 30).forEach { n -> FilterChip(settings.skipSeconds == n, { set { it.copy(skipSeconds = n) } }, { Text(tr("$n secunde", "$n seconds")) }) }
        }
        SwitchRow(settings.rewind, { on -> set { it.copy(rewind = on) } }) { Text(tr("După o pauză, pornește puțin mai din urmă", "After a pause, start a little earlier")) }
    }

    SectionTitle(tr("Căști și mașină", "Headphones and car"))
    Card {
        Text(tr("Ce fac butoanele înainte și înapoi", "What the forward and back buttons do"), color = muted)
        FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!settings.headsetSkipsChapter, { set { it.copy(headsetSkipsChapter = false) } }, { Text(tr("Sar ${settings.skipSeconds} secunde", "Skip ${settings.skipSeconds} seconds")) })
            FilterChip(settings.headsetSkipsChapter, { set { it.copy(headsetSkipsChapter = true) } }, { Text(tr("Schimbă capitolul", "Change chapter")) })
        }
    }
}

@Composable
private fun WordsPage(settings: Settings) {
    val app = LocalContext.current.app
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var spelling by rememberSaveable { mutableStateOf(false) }
    fun respell(change: (Map<String, String>) -> Map<String, String>) {
        app.scope.launch { app.settings.update { it.copy(pronunciations = change(it.pronunciations)) }; app.library.respell() }
    }
    Spacer(Modifier.height(16.dp))
    Card {
        Text(tr("Dacă vocea spune greșit un nume sau un cuvânt, scrie aici cum să-l citească. Pasajele deja înregistrate care îl conțin se înregistrează din nou.", "If the voice says a name or a word wrong, write here how to read it. Passages already recorded that contain it are recorded again."), color = muted)
        settings.pronunciations.entries.sortedBy { it.key.lowercase() }.forEach { (written, said) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$written → $said", Modifier.weight(1f))
                IconButton({ respell { it - written } }) { Icon(Icons.Rounded.Close, tr("Șterge pronunția pentru $written", "Delete the pronunciation of $written")) }
            }
        }
        OutlinedButton({ spelling = true }, Modifier.padding(top = 8.dp)) { Text(tr("Adaugă un cuvânt", "Add a word")) }
        if (spelling) SpellingDialog({ spelling = false }) { written, said -> spelling = false; respell { it + (written to said) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookPage(settings: Settings) {
    val app = LocalContext.current.app
    fun set(change: (Settings) -> Settings) { app.scope.launch { app.settings.update(change) } }
    Card(Modifier.padding(top = 16.dp)) {
        Text(tr("Culori", "Colours"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            appearances.forEach { (a, label) -> FilterChip(settings.appearance == a, { set { it.copy(appearance = a) } }, { Text(label) }) }
        }
        // Both words, to be found by someone who does not read the language it is in now.
        Text("Limba · Language", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languages.forEach { (l, label) -> FilterChip(settings.language == l, { set { it.copy(language = l) } }, { Text(label) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataPage(settings: Settings) {
    val app = LocalContext.current.app
    val message = LocalMessage.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // In the scope of the app, so that leaving the screen does not cut the file short.
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.scope.launch {
            message(try { app.library.writeBackup(uri); tr("Copia este salvată.", "The copy is saved.") } catch (_: Exception) { tr("Nu am putut salva copia. Alege alt loc și încearcă din nou.", "The copy couldn't be saved. Choose another place and try again.") })
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.scope.launch {
            message(try { app.library.readBackup(uri)?.let(::restoredText) ?: tr("Fișierul acesta nu este o copie Voxify.", "This file is not a Voxify copy.") } catch (_: Exception) { tr("Nu am putut citi copia.", "The copy couldn't be read.") })
        }
    }

    val syncProblem by app.sync.problem.collectAsStateWithLifecycle()
    fun useFile(uri: android.net.Uri?) { if (uri != null) app.scope.launch { message(if (app.sync.use(uri)) tr("Sincronizarea este pornită.", "Sync is on.") else tr("Fișierul nu a putut fi folosit. Încearcă altul.", "The file couldn't be used. Try another one.")) } }
    val newSync = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::useFile)
    val oldSync = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::useFile)

    SectionTitle(tr("Copie de siguranță", "Backup"))
    Card {
        Text(tr("Notițele, caietele, progresul și planurile sunt doar pe acest dispozitiv. Salvează-le din când în când într-un fișier, de exemplu în Google Drive. Cărțile și înregistrările nu intră în copie.", "Notes, notebooks, progress and plans are only on this device. Save them to a file from time to time, for example in Google Drive. Books and recordings are not included."), color = muted)
        FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ saveBackup.launch("voxify-${LocalDate.now()}.json") }) { Text(tr("Salvează o copie", "Save a copy")) }
            OutlinedButton({ openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text(tr("Adu înapoi o copie", "Restore a copy")) }
        }
    }

    SectionTitle(tr("Telefon și tabletă", "Phone and tablet"))
    Card {
        if (settings.syncFile == null) {
            Text(tr("Notițele, caietele, scrisul de pe pagini și progresul pot fi aceleași pe mai multe dispozitive, printr-un fișier din Google Drive. Pe primul dispozitiv creezi fișierul, pe celelalte îl alegi. Cărțile se adaugă separat pe fiecare.", "Notes, notebooks, writing on pages and progress can be the same on several devices, through a file in Google Drive. Create the file on the first device and choose it on the others. Books are added separately on each."), color = muted)
            FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ newSync.launch(tr("voxify-sincronizare.json", "voxify-sync.json")) }) { Text(tr("Creează fișierul", "Create the file")) }
                OutlinedButton({ oldSync.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text(tr("Alege fișierul", "Choose the file")) }
            }
        } else {
            Text(syncProblem ?: if (settings.syncedAt == 0L) tr("Sincronizez…", "Syncing…") else tr("Sincronizat ultima dată: ", "Last synced: ") + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, java.util.Locale.forLanguageTag("ro")).format(java.util.Date(settings.syncedAt)), color = if (syncProblem != null) MaterialTheme.colorScheme.error else muted)
            FlowRow(Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ app.scope.launch { app.sync.now() } }) { Text(tr("Sincronizează acum", "Sync now")) }
                TextButton({ app.scope.launch { app.sync.stop() } }) { Text(tr("Oprește", "Stop")) }
            }
        }
    }
}

/** Always the newest signed version; the repository is private, so the browser must be signed in to GitHub. */
private const val STORE = "https://play.google.com/store/apps/details?id=ro.voxify.app"
private const val LATEST = "https://github.com/iosifmoldovan/voxify/releases/latest/download/voxify.apk"

@Composable
private fun SpellingDialog(onClose: () -> Unit, onSave: (String, String) -> Unit) {
    var written by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onClose, title = { Text(tr("Cum se citește", "How it is read")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(written, { written = it }, label = { Text(tr("Cum e scris în carte", "As written in the book")) }, placeholder = { Text("Spurgeon") }, singleLine = true)
                OutlinedTextField(said, { said = it }, label = { Text(tr("Cum să se audă", "How it should sound")) }, placeholder = { Text("Spărgin") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onSave(written.trim(), said.trim()) }, enabled = written.isNotBlank() && said.isNotBlank()) { Text(tr("Salvează", "Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Renunță", "Cancel")) } },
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
    OutlinedButton({ onTest(Lang.RO) }, enabled = !testing) { Text(tr("Ascultă în română", "Listen in Romanian")) }
    OutlinedButton({ onTest(Lang.EN) }, enabled = !testing) { Text(tr("În engleză", "In English")) }
}
