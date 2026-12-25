package ro.voxify.app

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import org.junit.Assert.assertTrue
import ro.voxify.app.data.PageTurn
import ro.voxify.app.data.PdfExtractor
import ro.voxify.app.ui.annotatedPdf
import ro.voxify.app.ui.positionOf
import ro.voxify.core.Ink
import ro.voxify.core.InkStroke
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
import androidx.compose.ui.test.hasAnyDescendant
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

    @org.junit.After fun ownPages() { PdfExtractor.instead = null }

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

    private fun shot(name: String, showing: String? = null) {
        repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() }
        val folder = File("build/screens").apply { mkdirs() }
        val picture = (if (showing == null) compose.onAllNodes(isRoot()).onLast() else compose.onAllNodes(isRoot() and hasAnyDescendant(hasText(showing))).onFirst()).captureToImage().asAndroidBitmap()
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

    /** Draws with a pen as Android reports it, through places given as parts of the node. */
    private fun pen(node: SemanticsNodeInteraction, vararg at: Pair<Float, Float>, button: Boolean = false, tool: Int = MotionEvent.TOOL_TYPE_STYLUS) {
        val n = node.fetchSemanticsNode()
        val view = (n.root as ViewRootForTest).view
        val box = n.boundsInRoot
        val down = SystemClock.uptimeMillis()
        val path = at.toList().zipWithNext().flatMap { (a, b) -> (0 until 12).map { a.first + (b.first - a.first) * it / 12 to a.second + (b.second - a.second) * it / 12 } } + at.last()
        fun send(action: Int, i: Int) {
            val (x, y) = path[i]
            val event = MotionEvent.obtain(
                down, down + i * 8L, action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }),
                arrayOf(MotionEvent.PointerCoords().apply { this.x = box.left + x * box.width; this.y = box.top + y * box.height; pressure = 0.3f + 0.5f * i / path.size; size = 1f }),
                0, if (button) MotionEvent.BUTTON_STYLUS_PRIMARY else 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            compose.runOnUiThread { view.dispatchTouchEvent(event) }
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0)
        for (i in 1 until path.size) send(MotionEvent.ACTION_MOVE, i)
        send(MotionEvent.ACTION_UP, path.lastIndex)
        repeat(3) { waitABit() }
    }

    private fun wave(x: Float, y: Float, n: Int = 9, w: Float = 0.022f, h: Float = 0.018f) = Array(n) { x + it * w to y + if (it % 2 == 0) 0f else -h }

    @Test fun `a sheet is written on with a pen`() {
        start(dark = false)
        open { first(hasTestTag("tab-notes")).performClick() }
        open { text("Caiete").performClick() }
        shot("41-notebooks-empty")
        open { text("Foaie nouă").performClick() }
        val sheet = first(hasTestTag("sheet"))
        waitABit()
        pen(sheet, *wave(0.1f, 0.2f)); pen(sheet, *wave(0.4f, 0.2f, 13)); pen(sheet, *wave(0.1f, 0.26f, 19))
        open { first(hasContentDescription("Marker")).performClick() }
        pen(sheet, 0.09f to 0.19f, 0.62f to 0.19f)
        fun ink() = run { app.db.ink().sheetsOf(app.db.ink().notebooks().first().single().id) }.first().let { Ink.decode(it.ink)!! }
        waitUntil("four strokes, there are ${ink().size}") { ink().size == 4 }
        assertTrue((ink()[0] as InkStroke).points.let { p -> p.pressure(p.size - 1) > p.pressure(0) + 0.2f })
        shot("42-sheet")
        // The button on the pen rubs out, whatever the tool.
        pen(sheet, 0.3f to 0.22f, 0.3f to 0.28f, button = true)
        waitUntil("the third line to be gone") { ink().size == 3 }
        open { first(hasContentDescription("Anulează")).performClick() }
        waitUntil("undo") { ink().size == 4 }
        open { first(hasContentDescription("Selectează")).performClick() }
        pen(sheet, 0.05f to 0.14f, 0.36f to 0.14f, 0.36f to 0.22f, 0.05f to 0.22f, 0.05f to 0.14f)
        open { first(hasContentDescription("Schimbă culoarea")).assertExists() }
        shot("43-chosen")
        open { first(hasContentDescription("Șterge")).performClick() }
        waitUntil("the chosen words to be gone") { ink().size == 3 }
        open { first(hasContentDescription("Stilou")).performClick() }
        open { first(hasContentDescription("Stilou")).performClick() }
        open { text("Linii drepte").assertExists() }
        shot("44-pen-settings", "Linii drepte")
    }

    private fun importPdf(): String {
        PDFBoxResourceLoader.init(context)
        PdfExtractor.instead = object : PdfExtractor.Pages {
            override fun count(file: File) = PDDocument.load(file).use { it.numberOfPages }
            override fun render(file: File, page: Int, width: Int) = PDDocument.load(file).use { d -> PDFRenderer(d).renderImage(page, width / d.getPage(page).cropBox.width) }
        }
        app.library.importAll(listOf(Uri.fromFile(File(javaClass.getResource("/amintiri.pdf")!!.toURI()))))
        return (run { app.library.importResults.first() } as ImportResult.Done).bookId
    }

    @Test fun `a printed page is marked and written on`() {
        val id = importPdf()
        run { app.library.moveTo(id, positionOf(app.library.open(id)!!.content, true, 5), Source.EYES) }
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        open { first(hasContentDescription("Pagina originală")).performClick() }
        repeat(20) { waitABit() }
        shot("50-pages")
        val page = first(hasContentDescription("Pagina 6"))
        repeat(150) { waitABit() }
        shot("51-page")
        pen(page, *wave(0.45f, 0.9f))
        waitUntil("ink on the page") { run { app.db.ink().pagesOf(id) }.any { it.ink.isNotEmpty() } }
        open { first(hasContentDescription("Marker")).performClick() }
        pen(page, 0.15f to 0.415f, 0.8f to 0.415f)
        waitUntil("a highlight of printed words") { run { app.db.notes().of(id).first() }.isNotEmpty() }
        assertTrue(run { app.db.notes().of(id).first() }.single().quote.length > 15)
        shot("52-page-written")
        open { first(hasContentDescription("Ascunde uneltele")).performClick() }
        page.performTouchInput { longClick(percentOffset(0.5f, 0.55f)) }
        open { first(hasContentDescription("Pune în caiet")).assertExists() }
        shot("53-page-selection")
        open { first(hasContentDescription("Pune în caiet")).performClick() }
        waitUntil("the clipping") { run { app.db.ink().notebooks().first() }.singleOrNull()?.let { n -> run { app.db.ink().sheetsOf(n.id) }.any { it.ink.isNotEmpty() } } == true }
        val copy = run { annotatedPdf(context, app.db.books().get(id)!!) }
        assertTrue(copy.length() > 10_000)
        PDDocument.load(copy).use { assertTrue(it.numberOfPages == 49) }
        File("build/screens").mkdirs()
        run { val p = app.db.ink().pagesOf(id).single().page; PdfExtractor.render(copy, p, 700) }.let { b -> File("build/screens/54-export.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
    }

    @Test fun `words are marked with a pen and pages are turned`() {
        fill()
        run { app.settings.update { it.copy(turn = PageTurn.PAGES) } }
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        val paragraph = first(hasClickLabel("Deschide notița sau arată barele"))
        repeat(10) { waitABit() }
        val before = run { app.db.notes().all().first() }.size
        pen(compose.onAllNodes(isRoot()).onFirst(), 0.2f to 0.4f, 0.7f to 0.4f)
        waitUntil("a highlight") { run { app.db.notes().all().first() }.size == before + 1 }
        val quote = run { app.db.notes().all().first() }.first().quote
        assertTrue(quote, quote.length > 5 && !quote.startsWith(" ") && !quote.endsWith(" "))
        paragraph.assertExists()
        shot("61-paged")
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { longClick(percentOffset(0.5f, 0.5f)) }
        shot("62-selection")
        assertTrue(compose.onAllNodes(hasContentDescription("Scrie o notiță")).fetchSemanticsNodes().isNotEmpty())
        open { first(hasContentDescription("Scrie o notiță")).performClick() }
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun `a tablet shows the book and the notebook side by side`() {
        fill()
        run { app.settings.update { it.copy(turn = PageTurn.PAGES) } }
        start(dark = false)
        shot("71-tablet-home")
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        repeat(10) { waitABit() }
        shot("72-tablet-spread")
        open { first(hasContentDescription("Caietul cărții")).performClick() }
        val sheet = first(hasTestTag("sheet"))
        pen(sheet, *wave(0.3f, 0.2f)); pen(sheet, *wave(0.3f, 0.3f, 15))
        shot("73-tablet-side")
    }
}
