package ro.voxify.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.voxify.app.tr

/** What happens to the reader's data. The same text stands in store/privacy.html; change both together. */
private val policy get() = listOf(
    tr("Pe scurt", "In short") to
        tr("Voxify este o bibliotecă personală. Nu are cont propriu, reclame, urmărire sau un server al dezvoltatorului. Tot ce adaugi și scrii rămâne pe dispozitivul tău, în afară de cazurile de mai jos, pe care le pornești tu.", "Voxify is a personal library. It has no account of its own, no ads, no tracking and no server run by the developer. Everything you add and write stays on your device, except in the cases below, which you start yourself."),
    tr("Ce se păstrează pe dispozitiv", "What is kept on the device") to
        tr("Cărțile, textul lor, notițele, scrisul de mână, notițele vocale, planul de citit și setările. Cheile și conturile pe care le adaugi sunt criptate. Toate se șterg când ștergi datele aplicației sau o dezinstalezi.", "Books, their text, notes, handwriting, spoken notes, the reading plan and settings. Keys and accounts you add are encrypted. All of it is deleted when you clear the app's data or uninstall it."),
    tr("Vocea naturală", "The natural voice") to
        tr("Dacă adaugi cheia ta Google, pasajele pe care le asculți sunt trimise la Google Cloud Text-to-Speech, care le transformă în sunet. Fără cheie citește vocea dispozitivului sau, dacă le descarci, vocile HD: fișierele lor vin o singură dată de la Hugging Face, iar textul cărților nu pleacă de pe dispozitiv.", "If you add your own Google key, the passages you listen to are sent to Google Cloud Text-to-Speech, which turns them into sound. Without a key, the voice of the device reads or, if you download them, the HD voices: their files come once from Hugging Face, and the text of your books does not leave the device."),
    tr("Microfonul", "The microphone") to
        tr("Este folosit doar cât înregistrezi o notiță vocală. Înregistrarea rămâne pe dispozitiv. Pentru a o scrie ca text, este dată serviciului de vorbire al dispozitivului, de obicei al Google, care o poate prelucra pe serverele lui.", "It is used only while you record a spoken note. The recording stays on the device. To write it down as text, it is given to the speech service of the device, usually Google's, which may process it on its servers."),
    tr("Întrebări cu AI", "Questions with AI") to
        tr("Funcția este oprită până alegi un serviciu și intri cu contul sau cheia ta. Atunci întrebarea ta și pasajele din carte necesare răspunsului sunt trimise la OpenAI sau la Anthropic, după alegerea ta, și se aplică regulile acelui serviciu.", "This is off until you choose a service and use your own account or key. Your question and the passages of the book needed to answer it are then sent to OpenAI or Anthropic, as you chose, and that service's rules apply."),
    tr("Recunoașterea textului, a scrisului și traducerea", "Recognising text and handwriting, and translating") to
        tr("Se fac pe dispozitiv, cu Google ML Kit. Pagina, scrisul și textul tradus nu sunt trimise. ML Kit descarcă modelele de la Google și îi trimite date tehnice: modelul dispozitivului, versiunea aplicației, identificatori ai instalării, limbile alese și date despre performanță și erori. Paginile de hârtie sunt fotografiate cu scanerul Serviciilor Google Play.", "This happens on the device, with Google ML Kit. Pages, handwriting and translated text are not sent. ML Kit downloads its models from Google and sends it technical data: the model of the device, the version of the app, identifiers of the installation, the chosen languages, and performance and error data. Pages of paper are photographed with the scanner of Google Play services."),
    tr("Internet și alte aplicații", "The internet and other apps") to
        tr("Când adaugi un articol, pagina lui este descărcată de la adresa dată. Dicționarele se deschid în browser. Copia de siguranță și fișierul de sincronizare sunt puse unde alegi tu, de exemplu în Google Drive. Când trimiți un fișier, îl primește aplicația aleasă de tine.", "When you add an article, its page is downloaded from the address you give. Dictionaries open in the browser. The backup and the sync file are put where you choose, for example in Google Drive. When you share a file, it goes to the app you choose."),
    tr("Copii", "Children") to
        tr("Aplicația nu este făcută pentru copii sub 13 ani.", "The app is not made for children under 13."),
    tr("Schimbări și contact", "Changes and contact") to
        tr("Dacă politica se schimbă, versiunea nouă apare aici și la adresa din Google Play. Pentru întrebări, folosește adresa de contact a dezvoltatorului din pagina aplicației din Google Play.", "If this policy changes, the new version appears here and at the address given in Google Play. For questions, use the developer contact on the app's Google Play page."),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySheet(onClose: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 36.dp)) {
        Text(tr("Politica de confidențialitate", "Privacy policy"), style = MaterialTheme.typography.titleLarge)
        policy.forEach { (title, text) ->
            Text(title, Modifier.padding(top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
