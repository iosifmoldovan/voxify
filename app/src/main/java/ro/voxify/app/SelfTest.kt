package ro.voxify.app
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.voxify.app.data.Settings
import ro.voxify.app.voice.ModelStatus
import ro.voxify.core.Lang
import ro.voxify.core.Position

class SelfTest(private val app: VoxifyApp) {
    private fun say(t: String) { Log.i("SELFTEST", t) }
    private val clock get() = SystemClock.elapsedRealtime()
    private fun memory(): String { val i = Debug.MemoryInfo(); Debug.getMemoryInfo(i); return "${i.totalPss / 1024} MB (native ${i.nativePss / 1024})" }
    private suspend fun until(what: String, seconds: Int = 60, ready: suspend () -> Boolean): Long {
        val from = clock
        while (!ready()) { if (clock - from > seconds * 1000) throw Exception("TIMEOUT $what: ${app.player.now.value} ${app.narrator.hdProblem.value}"); delay(20) }
        return clock - from
    }
    private suspend fun signal(name: String) { say("ASK $name"); until("signal $name", 180) { delay(300); Runtime.getRuntime().exec(arrayOf("getprop", "debug.$name")).inputStream.bufferedReader().readText().trim() == "1" } }
    private val lines = listOf("Și eu eram vesel ca vremea cea bună și copilăros ca vântul în tulburarea sa.",
        "Copilul, încălecat pe bățul său, gândește că se află călare pe un cal de cei mai strașnici.",
        "Bătrânul închise încet ușa, își scoase pălăria udă de ploaie și se așeză lângă sobă fără să spună nimic.",
        "Dimineața, când soarele abia se ridica peste dealuri, femeile plecau la câmp cu coșurile pline de pâine și brânză.",
        "Nu știa dacă trebuie să râdă sau să plângă, așa că rămase nemișcat în mijlocul curții.",
        "Credința este o încredere neclintită în lucrurile nădăjduite, o puternică încredințare despre lucrurile care nu se văd.",
        "De ce ai venit atât de târziu? întrebă mama, privindu-l cu îngrijorare.",
        "Într-o seară de toamnă, s-a dus la prietenul său și i-a povestit tot ce i se întâmplase în ultimele trei săptămâni.",
        "Orașul era liniștit, iar luminile caselor se stingeau una câte una, ca niște stele obosite.",
        "Cercetătorii au descoperit că somnul îmbunătățește memoria și ajută creierul să elimine substanțele toxice.",
        "Generalul le ceru soldaților să treacă râul înainte de răsărit, deși apa era rece ca gheața.",
        "Dragostea este îndelung răbdătoare, este plină de bunătate și nu pizmuiește.",
        "Fetița ținea în mână o păpușă veche, cu rochia ruptă și părul încâlcit.",
        "Economia țării a crescut în ultimul deceniu, însă diferențele dintre orașe și sate au rămas foarte mari.",
        "Ultimele cuvinte ale regelui au fost scrise de un călugăr tânăr, care nu înțelegea importanța lor.",
        "Am citit cartea într-o singură noapte și, când am terminat, mi-a părut rău că nu mai are niciun capitol.")
    private fun chapter(n: Int, times: Int) = "Capitolul $n\n\n" + (0 until times).joinToString("\n\n") { k -> (0 until 4).joinToString(" ") { lines[(n * 5 + k * 4 + it) % lines.size] } + " Pasajul ${k + 1} din capitolul $n." }

    suspend fun run() {
        delay(3000)
        app.settings.update { it.copy(language = ro.voxify.app.AppLanguage.ROMANIAN) }
        val file = File(app.cacheDir, "carte.txt").apply { writeText((1..4).joinToString("\n\n") { chapter(it, 12) }) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        until("import", 60) { app.library.books.first().orEmpty().isNotEmpty() }; delay(1500)
        val id = app.library.books.first()!!.first().id
        app.library.describe(app.db.books().get(id)!!, "Carte de probă", "Test", Lang.RO); delay(500)
        app.player.play(app.db.books().get(id)!!, Position(1, 3, 0)); delay(6000)
        signal("sheet")
        val files = app.voiceFiles.getValue(ro.voxify.app.voice.HdVoice.LIANA)
        files.start(); say("downloaded after ${until("download", 600) { files.status.first() == ModelStatus.Ready }} ms")
        signal("liana")
        until("liana chosen", 30) { app.settings.now().readsHd }
        say("liana heard after ${until("liana", 180) { app.player.now.value?.playing == true }} ms, at ${app.player.now.value!!.position}")
        delay(9000); val at = app.player.now.value!!
        say("before the change ${at.position} ${at.sentence}")
        signal("phone")
        until("phone chosen", 30) { !app.settings.now().readsHd }; delay(4000)
        say("after the phone voice ${app.player.now.value!!.position} ${app.player.now.value!!.sentence} error=${app.player.now.value!!.error}")
        signal("back")
        until("liana back", 30) { app.settings.now().readsHd }
        until("liana", 180) { app.player.now.value?.playing == true }
        say("liana again at ${app.player.now.value!!.position} ${app.player.now.value!!.sentence}")
        say("ROUND ONE DONE")
    }
}
