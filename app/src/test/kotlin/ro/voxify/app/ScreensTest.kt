package ro.voxify.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.work.Configuration
import androidx.work.WorkManager
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ro.voxify.app.data.Appearance
import ro.voxify.app.data.ImportResult
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.Settings
import ro.voxify.app.data.Source
import ro.voxify.app.ui.VoxifyRoot
import ro.voxify.core.Position

/** Opens every screen with a believable library. The pictures land in build/screens, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = VoxifyApp::class, qualifiers = "w393dp-h851dp-xhdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = context.app
    private val ids = HashMap<String, String>()

    private fun <T> run(block: suspend () -> T): T {
        val result = app.scope.async { block() }
        waitUntil("background work", 60) { result.isCompleted }
        return runBlocking { result.await() }
    }

    private val sentence = "Stau câteodată și-mi aduc aminte ce vremi și ce oameni mai erau în părțile noastre pe când începusem și eu a mă ridica băiețaș la casa părinților mei. "

    private fun add(title: String, author: String, chapters: Int, tone: Int?) {
        val text = (1..chapters).joinToString("\n\n") { c -> "Capitolul $c\n\n" + List(12) { "Paragraful $it. " + sentence.repeat(3) }.joinToString("\n\n") }
        app.library.importAll(listOf(Uri.fromFile(File(context.cacheDir, "$title.txt").apply { writeText("$title\n\n$text") })))
        val id = (run { app.library.importResults.first() } as ImportResult.Done).bookId
        ids[title] = id
        run {
            val book = app.db.books().get(id)!!
            app.library.describe(book, title, author, book.lang)
            if (tone != null) {
                val picture = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
                Canvas(picture).apply {
                    drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 400f, 600f, tone, Color.BLACK, Shader.TileMode.CLAMP) })
                    drawText(title.take(16), 30f, 300f, Paint().apply { color = Color.WHITE; textSize = 44f; isAntiAlias = true })
                }
                File(app.library.dir(id), "cover.jpg").outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                app.db.openHelper.writableDatabase.execSQL("UPDATE books SET hasCover = 1 WHERE id = ?", arrayOf(id))
            }
        }
    }

    @Before fun phoneVoice() {
        // The start-up provider that does this on a phone does not run here.
        runCatching { WorkManager.initialize(context, Configuration.Builder().build()) }
        run { app.settings.update { Settings(naturalVoice = false) } }
    }

    private fun fill() {
        run { app.settings.update { Settings(naturalVoice = false) } }
        val titles = listOf(
            Triple("Amintiri din copilărie", "Ion Creangă", 0xFF2E7D6B.toInt()), Triple("Pădurea spânzuraților", "Liviu Rebreanu", 0xFF7A3B2E.toInt()), Triple("Baltagul", "Mihail Sadoveanu", null),
            Triple("Enigma Otiliei", "George Călinescu", 0xFF6A4C8C.toInt()), Triple("Călătoria pelerinului", "John Bunyan", 0xFF2F4B73.toInt()), Triple("Moara cu noroc", "Ioan Slavici", null),
            Triple("Ultima noapte de dragoste, întâia noapte de război", "Camil Petrescu", 0xFF8A5B00.toInt()), Triple("Ion", "Liviu Rebreanu", 0xFF37474F.toInt()), Triple("Hanu Ancuței", "Mihail Sadoveanu", 0xFF7B2F4F.toInt()),
        )
        titles.forEach { (t, a, tone) -> add(t, a, 6, tone) }
        run {
            val first = ids.getValue("Amintiri din copilărie")
            for ((title, chapter) in listOf("Ion" to 1, "Enigma Otiliei" to 4, "Pădurea spânzuraților" to 2)) app.library.moveTo(ids.getValue(title), Position(chapter, 3), Source.EYES)
            app.library.setFinished(ids.getValue("Baltagul"), true)
            app.library.setFavorite(first, true)
            app.library.setFavorite(ids.getValue("Ion"), true)
            app.library.setInCollection(app.library.collection("Clasici români"), first, true)
            app.library.setGoal(first, LocalDate.now().plusDays(9), null)
            app.library.setGoal(ids.getValue("Ion"), null, 20)
            val today = LocalDate.now().toEpochDay()
            listOf(12_000L to 4_000L, 0L to 21_000L, 8_000L to 9_000L, 0L to 0L, 15_000L to 0L, 6_000L to 14_000L).forEachIndexed { i, (r, h) -> app.db.days().add(today - i, first, r, h) }
            app.library.moveTo(first, Position(2, 4), Source.EARS)
            app.library.addNote(Note(bookId = first, kind = NoteKind.HIGHLIGHT, chapter = 2, block = 4, start = 14, endBlock = 4, end = 120, quote = sentence.trim(), createdAt = System.currentTimeMillis()))
            app.library.addNote(Note(bookId = ids.getValue("Ion"), kind = NoteKind.NOTE, chapter = 1, block = 2, start = 0, endBlock = 2, end = 40, quote = sentence.take(70), text = "De citat la întâlnirea de vineri.", color = 1, createdAt = System.currentTimeMillis()))
        }
    }

    private fun shot(name: String) {
        repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() }
        val folder = File("build/screens").apply { mkdirs() }
        val picture = compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        val small = Bitmap.createScaledBitmap(picture.copy(Bitmap.Config.ARGB_8888, false), picture.width * 3 / 4, picture.height * 3 / 4, true)
        File(folder, "$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 72, it) }
    }

    private fun waitABit() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        Thread.sleep(15)
    }

    private fun open(what: () -> Unit) { what(); repeat(4) { waitABit() } }
    /** The first match, once it is there: screens slide in at their own pace. */
    private fun first(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        repeat(200) {
            if (compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()) return compose.onAllNodes(matcher).onFirst()
            compose.mainClock.advanceTimeBy(50)
            waitABit()
        }
        throw AssertionError("Not on the screen: ${matcher.description}")
    }
    private fun text(label: String) = first(hasText(label))

    private fun start(dark: Boolean) {
        run { app.settings.update { it.copy(appearance = if (dark) Appearance.DARK else Appearance.LIGHT) } }
        val openPlayer = mutableStateOf(false)
        compose.setContent {
            val settings by app.settings.flow.collectAsState(null)
            settings?.let { VoxifyRoot(it, openPlayer) {} }
        }
        repeat(6) { waitABit() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("tab-library")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `every screen opens in light colours`() {
        fill()
        start(dark = false)
        shot("01-home")
        open { first(hasTestTag("tab-library")).performClick() }
        shot("01b-library")
        open { first(hasTestTag("tab-plan")).performClick() }
        shot("02-plan")
        open { first(hasTestTag("tab-notes")).performClick() }
        shot("03-notes")
        open { first(hasTestTag("tab-home")).performClick() }
        open { first(hasContentDescription("Setări")).performClick() }
        shot("04-settings")
        open { first(hasText("Pronunție")).performScrollTo() }
        shot("05-settings-end")
        open { first(hasContentDescription("Înapoi")).performClick() }
        open { first(hasText("Amintiri din copilărie")).performClick() }
        shot("06-book")
        open { text("Plan de citit").performClick() }
        shot("07-goal")
        open { text("Renunță").performClick() }
        open { text("Citește").performClick() }
        shot("08-reader")
        open { first(hasContentDescription("Caută în carte")).performClick() }
        open { first(hasSetTextAction()).performTextInput("baietas") }
        shot("09-search")
        open { first(hasText("rezultate", substring = true)).assertExists() }
    }

    @Test fun `the player opens in dark colours`() {
        fill()
        start(dark = true)
        shot("11-home-dark")
        open { first(hasText("Ascultă")).performClick() }
        compose.waitUntil(20_000) { waitABit(); app.player.now.value != null }
        shot("12-player-dark")
        open { first(hasContentDescription("Somn")).performClick() }
        shot("13-sleep")
        open { text("30 min").performClick() }
        shot("14-player-timer")
        open { first(hasContentDescription("Închide")).performClick() }
        shot("15-mini-player")
        open { compose.onAllNodes(hasText("Capitolul 2")).onLast().performClick() }
        open { first(hasClickLabel("Arată textul care se citește")).performClick() }
        shot("16-player-text")
    }

    @Test fun `a new reader is told what to do`() {
        run { app.settings.update { Settings() } }
        start(dark = false)
        shot("21-first-start")
    }

    @Test fun `large letters still fit`() {
        RuntimeEnvironment.setFontScale(1.5f)
        fill()
        start(dark = false)
        shot("31-large-home")
        open { first(hasText("Ascultă")).performClick() }
        compose.waitUntil(20_000) { waitABit(); app.player.now.value != null }
        shot("32-large-player")
    }

    private fun hasClickLabel(label: String) = SemanticsMatcher("click label $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
}
