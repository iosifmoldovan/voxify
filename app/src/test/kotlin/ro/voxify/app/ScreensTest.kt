package ro.voxify.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import kotlinx.serialization.json.Json
import ro.voxify.app.data.Book
import ro.voxify.app.data.BookFormat
import ro.voxify.core.Bible
import ro.voxify.core.Block
import ro.voxify.core.BlockKind
import ro.voxify.core.BookContent
import ro.voxify.core.Chapter
import ro.voxify.core.Lang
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
import androidx.compose.ui.test.swipe
import ro.voxify.app.data.Paper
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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.work.Configuration
import androidx.work.WorkManager
import java.io.File
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
import ro.voxify.app.ai.AiService
import ro.voxify.app.ai.Assistant
import ro.voxify.app.data.Appearance
import ro.voxify.app.data.ImportResult
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.Settings
import ro.voxify.app.data.Source
import ro.voxify.app.data.VoiceNotes
import ro.voxify.app.ui.VoxifyRoot
import ro.voxify.core.Position

/** Opens every screen with a believable library. The pictures land in build/screens, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = VoxifyApp::class, qualifiers = "ro-rRO-w393dp-h851dp-xhdpi")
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
        run { app.settings.update { Settings(naturalVoice = false, pdfTurn = PageTurn.SCROLL, pdfAsPages = false) } }
    }

    private fun fill() {
        run { app.settings.update { Settings(naturalVoice = false, pdfTurn = PageTurn.SCROLL, pdfAsPages = false) } }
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
            back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            val settings by app.settings.flow.collectAsState(null)
            settings?.let { VoxifyRoot(it, openPlayer) {} }
        }
        repeat(6) { waitABit() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("tab-library")).fetchSemanticsNodes().isNotEmpty() }
    }

    private lateinit var back: androidx.activity.OnBackPressedDispatcher
    private fun drag(progress: Float) = androidx.activity.BackEventCompat(0f, 400f, progress, androidx.activity.BackEventCompat.EDGE_RIGHT)

    /** Two screens seen through each other, one of them shrinking, looked like a flash. */
    @Test fun `going back with a finger never shows two screens at once`() {
        fill()
        start(dark = true)
        for ((opener, there) in listOf(hasText("Amintiri din copilărie") to "Plan de citit", hasContentDescription("Setări") to "Vocea care citește")) {
            open { first(opener).performClick() }
            repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() }
            val wide = text(there).fetchSemanticsNode().boundsInRoot.width
            compose.runOnUiThread { back.dispatchOnBackStarted(drag(0f)) }
            for (progress in listOf(0.1f, 0.2f, 0.5f)) {
                compose.runOnUiThread { back.dispatchOnBackProgressed(drag(progress)) }
                compose.mainClock.advanceTimeBy(50); waitABit()
                org.junit.Assert.assertEquals("The screen shrinks", wide, text(there).fetchSemanticsNode().boundsInRoot.width, 1f)
                val picture = wholeScreen()
                File("build/screens").apply { mkdirs() }.let { File(it, "95-back-${there.take(4)}-${(progress * 10).toInt()}.jpg").outputStream().use { o -> picture.compress(Bitmap.CompressFormat.JPEG, 60, o) } }
            }
            compose.runOnUiThread { back.onBackPressed() }
            compose.mainClock.advanceTimeBy(120); waitABit()
            shot("96-back-done-${there.take(4)}")
            first(hasTestTag("tab-home")).assertExists()
            org.junit.Assert.assertTrue(compose.onAllNodes(hasText(there)).fetchSemanticsNodes().isEmpty())
        }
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

    private fun importPdf(name: String = "/amintiri.pdf"): String {
        PDFBoxResourceLoader.init(context)
        PdfExtractor.instead = object : PdfExtractor.Pages {
            override fun count(file: File) = PDDocument.load(file).use { it.numberOfPages }
            override fun render(file: File, page: Int, width: Int) = PDDocument.load(file).use { d -> PDFRenderer(d).renderImage(page, width / d.getPage(page).cropBox.width) }
        }
        app.library.importAll(listOf(Uri.fromFile(File(javaClass.getResource(name)!!.toURI()))))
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

    @Test fun `the pages of a PDF are turned one by one`() {
        val id = importPdf()
        run { app.settings.update { it.copy(pdfTurn = PageTurn.PAGES, pdfAsPages = true) }; app.library.moveTo(id, positionOf(app.library.open(id)!!.content, true, 5), Source.EYES) }
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        fun at(page: Int) { repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() }; first(hasText("$page / 49")).assertExists() }
        fun tap(x: Float) { open { compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(percentOffset(x, 0.45f)) } }; repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() } }
        at(6)
        repeat(100) { waitABit() }
        shot("90-turned-bars")
        tap(0.92f)
        assertTrue("bars went away", compose.onAllNodes(hasText("7 / 49")).fetchSemanticsNodes().isEmpty())
        repeat(100) { waitABit() }
        shot("91-turned")
        tap(0.5f); at(7)
        tap(0.08f); tap(0.5f); at(6)
        open { compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipe(percentOffset(0.8f, 0.45f), percentOffset(0.15f, 0.45f), 200) } }
        repeat(8) { compose.mainClock.advanceTimeBy(300); waitABit() }
        tap(0.5f); at(7)
        run { app.settings.update { it.copy(paper = Paper.NIGHT) } }
        repeat(100) { waitABit() }
        shot("92-turned-night")
        waitUntil("the place kept") { run { app.db.books().get(id)!! }.position == run { positionOf(app.library.open(id)!!.content, true, 6) } }
    }

    @Test fun `the car mode has only big buttons`() {
        fill()
        start(dark = false)
        open { first(hasText("Ascultă")).performClick() }
        compose.waitUntil(20_000) { waitABit(); app.player.now.value != null }
        val before = run { app.db.notes().all().first() }.size
        open { first(hasContentDescription("Mod mașină")).performClick() }
        shot("93-car")
        open { first(hasContentDescription("Pune un semn")).performClick() }
        waitUntil("the mark") { run { app.db.notes().all().first() }.size == before + 1 }
        open { first(hasContentDescription("Ieși din modul mașină")).performClick() }
        assertTrue(compose.onAllNodes(hasContentDescription("Pune un semn")).fetchSemanticsNodes().isEmpty())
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

    @Test @Config(qualifiers = "ro-rRO-w1280dp-h800dp-land-mdpi") fun `a tablet shows the book and the notebook side by side`() {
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

    /** On its side a phone is lower than the player was made for. */
    @Test @Config(qualifiers = "ro-rRO-w851dp-h345dp-land-xhdpi") fun `a phone on its side shows whole buttons`() {
        fill()
        start(dark = true)
        shot("80-side-home")
        open { first(hasText("Amintiri din copilărie")).performClick() }
        shot("81-side-book")
        open { first(hasText("Ascultă")).performClick() }
        waitUntil("the player") { app.player.now.value != null }
        for (label in listOf("Somn", "Semn", "Notiță", "Citește")) {
            val node = first(hasText(label) or hasContentDescription(label)).fetchSemanticsNode()
            org.junit.Assert.assertEquals("$label is cut", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        }
        shot("82-side-player")
        compose.runOnUiThread { app.player.goToChapter(4) }
        shot("83-side-player-back")
        first(hasText("Înapoi unde eram")).assertExists()
        open { first(hasContentDescription("Mod mașină")).performClick() }
        val mark = first(hasContentDescription("Pune un semn")).fetchSemanticsNode()
        org.junit.Assert.assertEquals(mark.size.height.toFloat(), mark.boundsInRoot.height, 1f)
        shot("84-side-car")
        open { first(hasContentDescription("Ieși din modul mașină")).performClick() }
        open { first(hasText("Citește") or hasContentDescription("Citește")).performClick() }
        repeat(10) { waitABit() }
        shot("85-side-reader")
    }

    @Test fun `one search goes through books and notes`() {
        fill()
        start(dark = false)
        open { first(hasTestTag("tab-library")).performClick() }
        open { first(hasSetTextAction()).performTextInput("vremi și ce oameni") }
        first(hasText("În notițele tale")).assertExists()
        shot("86-shelf-search")
        first(hasSetTextAction()).performTextReplacement("Liviu")
        shot("87-shelf-author")
        first(hasSetTextAction()).performTextReplacement("")
        open { first(hasText("Autor")).performClick() }
        shot("88-authors", "Liviu Rebreanu")
    }

    // region Pictures for Google Play, made only when a commit asks for them with [store]

    private val storeRo = listOf(
        "Stau câteodată și-mi aduc aminte ce vremi și ce oameni mai erau în părțile noastre, pe când începusem și eu, drăgăliță-Doamne, a mă ridica băiețaș la casa părinților mei, în satul Humulești, din târg drept peste apa Neamțului.",
        "Nu știu alții cum sunt, dar eu, când mă gândesc la locul nașterii mele, la casa părintească din Humulești, parcă-mi saltă și acum inima de bucurie!",
        "Și, Doamne, frumos era pe atunci, căci și părinții, și frații, și surorile îmi erau sănătoși, și casa ne era îndestulată, și copiii și copilele megieșilor erau de-a pururea în petrecere cu noi.",
    )
    private val storeEn = listOf(
        "I went to the woods because I wished to live deliberately, to front only the essential facts of life, and see if I could not learn what it had to teach, and not, when I came to die, discover that I had not lived.",
        "Our life is frittered away by detail. An honest man has hardly need to count more than his ten fingers, or in extreme cases he may add his ten toes, and lump the rest.",
        "Time is but the stream I go a-fishing in. I drink at it; but while I drink I see the sandy bottom and detect how shallow it is. Its thin current slides away, but eternity remains.",
    )

    private fun storeBook(title: String, author: String, text: List<String>, chapter: String, tone: Int, light: Int) {
        val file = File(context.cacheDir, "$title.txt").apply { writeText((1..8).joinToString("\n\n") { c -> "$chapter $c\n\n" + List(14) { text[(it + c - 1) % text.size] }.joinToString("\n\n") }) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        val id = (run { app.library.importResults.first() } as ImportResult.Done).bookId
        ids[title] = id
        run { app.library.describe(app.db.books().get(id)!!, title, author, if (Texts.english) ro.voxify.core.Lang.EN else ro.voxify.core.Lang.RO) }
        val cover = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888)
        Canvas(cover).apply {
            drawColor(tone)
            val ink = Paint().apply { isAntiAlias = true; color = light; style = Paint.Style.STROKE; strokeWidth = 5f }
            drawRect(34f, 34f, 566f, 866f, ink)
            // Hills under a sun, a little different for every book.
            val shift = title.length % 7 * 22f
            drawCircle(300f + shift - 60, 590f, 70f, Paint().apply { isAntiAlias = true; color = light })
            for (i in 0..5) drawPath(android.graphics.Path().apply { moveTo(34f, 660f + i * 34); cubicTo(180f + shift, 590f + i * 40, 380f - shift, 740f + i * 26, 566f, 640f + i * 38) }, ink)
            fun write(words: String, size: Float, top: Float, font: Int) {
                val paint = android.text.TextPaint().apply { isAntiAlias = true; color = light; textSize = size; typeface = context.resources.getFont(font) }
                save(); translate(70f, top)
                android.text.StaticLayout.Builder.obtain(words, 0, words.length, paint, 460).setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setHyphenationFrequency(0).build().draw(this)
                restore()
            }
            write(title, if (title.length > 14) 62f else 76f, 110f, R.font.literata)
            write(author, 44f, 400f, R.font.figtree)
        }
        File(app.library.dir(id), "cover.jpg").outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        app.db.openHelper.writableDatabase.execSQL("UPDATE books SET hasCover = 1 WHERE id = ?", arrayOf(id))
    }

    /** The app with whatever sheet is open over it: each sheet is a window of its own. */
    private fun wholeScreen(): Bitmap {
        val roots = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
        val views = roots.map { (it.root as ViewRootForTest).view }
        fun activity(v: android.view.View): android.app.Activity? { var c: android.content.Context? = v.context; while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }; return null }
        val base = views.indexOfFirst { it.rootView === activity(it)?.window?.decorView }.coerceAtLeast(0)
        val picture = compose.onAllNodes(isRoot())[base].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        println("ROOTS ${views.size} base $base " + views.map { "${it.width}x${it.height}" })
        compose.runOnUiThread { views.forEachIndexed { i, v -> if (i != base) { val at = IntArray(2); v.getLocationOnScreen(at); Canvas(picture).apply { translate(at[0].toFloat(), at[1].toFloat()); v.draw(this) } } } }
        return picture
    }
    private fun closeSheet() {
        compose.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as? androidx.activity.ComponentDialog)?.onBackPressedDispatcher?.onBackPressed() }
        repeat(20) { compose.mainClock.advanceTimeBy(100); waitABit() }
    }

    private fun picture(name: String) {
        repeat(12) { compose.mainClock.advanceTimeBy(300); waitABit() }
        val made = wholeScreen()
        File("build/screens").apply { mkdirs() }.let { File(it, "store-${if (Texts.english) "en" else "ro"}-$name.jpg").outputStream().use { o -> made.compress(Bitmap.CompressFormat.JPEG, 90, o) } }
    }

    private fun store(english: Boolean, tablet: Boolean) {
        org.junit.Assume.assumeTrue(System.getenv("STORE_PICTURES") == "true")
        run { app.settings.update { Settings(naturalVoice = false, language = if (english) AppLanguage.ENGLISH else AppLanguage.ROMANIAN) } }
        waitUntil("the language") { Texts.english == english }
        val tones = listOf(0xFF1E5C48 to 0xFFF2E6C4, 0xFF7A2E2A to 0xFFF6D9A8, 0xFF22405F to 0xFFE9E2CF, 0xFFE2B04A to 0xFF2A2417, 0xFF3D2F55 to 0xFFF0D9C0, 0xFFD9CDB4 to 0xFF36453C, 0xFF5B3A1E to 0xFFF3D693, 0xFF2D5A63 to 0xFFF4E9D8, 0xFF8C4A2F to 0xFFFBE7C6)
        val shelf = if (english) listOf("Walden" to "Henry David Thoreau", "The Pilgrim's Progress" to "John Bunyan", "Great Expectations" to "Charles Dickens", "Confessions" to "Augustine", "Treasure Island" to "Robert Louis Stevenson", "Pride and Prejudice" to "Jane Austen", "Moby-Dick" to "Herman Melville", "Middlemarch" to "George Eliot", "Jane Eyre" to "Charlotte Brontë")
        else listOf("Amintiri din copilărie" to "Ion Creangă", "Călătoria pelerinului" to "John Bunyan", "Moara cu noroc" to "Ioan Slavici", "Confesiuni" to "Augustin", "Ion" to "Liviu Rebreanu", "Poezii" to "Mihai Eminescu", "Momente și schițe" to "I. L. Caragiale", "Mara" to "Ioan Slavici", "Hagi-Tudose" to "Barbu Delavrancea")
        // Known lines, so that a search has something true to find.
        val said = mapOf(
            "Confesiuni" to "Ne-ai făcut pentru Tine, Doamne, și neliniștită este inima noastră până când se va odihni în Tine.",
            "Confessions" to "Thou madest us for Thyself, and our heart is restless, until it repose in Thee.",
            "Great Expectations" to "Heaven knows we need never be ashamed of our tears, for they are rain upon the blinding dust of earth, overlying our hard hearts.",
            "Jane Eyre" to "I am no bird; and no net ensnares me: I am a free human being with an independent will.",
            "Moby-Dick" to "Call me Ishmael.",
        )
        shelf.forEachIndexed { i, (t, a) -> storeBook(t, a, if (i == 0) (if (english) storeEn else storeRo) else listOf(said[t] ?: t), if (english) "Chapter" else "Capitolul", tones[i].first.toInt(), tones[i].second.toInt()) }
        val name = shelf[0].first
        val first = ids.getValue(name)
        val text = if (english) storeEn else storeRo
        run {
            for ((n, chapter) in listOf(3 to 5, 2 to 1, 1 to 3)) app.library.moveTo(ids.getValue(shelf[n].first), Position(chapter, 3), Source.EYES)
            app.library.setFavorite(first, true)
            app.library.setGoal(first, LocalDate.now().plusDays(12), null)
            app.library.setInCollection(app.library.collection(if (english) "Classics" else "Clasici"), first, true)
            val today = LocalDate.now().toEpochDay()
            listOf(9_000L to 6_000L, 4_000L to 12_000L, 8_000L to 9_000L, 0L to 16_000L, 15_000L to 0L, 6_000L to 14_000L).forEachIndexed { i, (r, h) -> app.db.days().add(today - i, first, r, h) }
            app.library.moveTo(first, Position(2, 0), Source.EARS)
            val blocks = app.library.open(first)!!.content.chapters[2].blocks
            fun mark(block: Int, part: String, color: Int, kind: NoteKind = NoteKind.HIGHLIGHT, words: String = "") = blocks[block].text.indexOf(part).takeIf { it >= 0 }?.let { Note(bookId = first, kind = kind, chapter = 2, block = block, start = it, endBlock = block, end = it + part.length, quote = part, text = words, color = color, createdAt = System.currentTimeMillis()) }
            for (b in blocks.indices.take(5)) {
                (if (english) listOf("to live deliberately" to 0, "eternity remains" to 2, "Our life is frittered away by detail" to 1) else listOf("casa părintească" to 0, "inima de bucurie" to 2, "frumos era pe atunci" to 1)).forEach { (part, color) -> mark(b, part, color)?.let { app.library.addNote(it) } }
            }
        }
        val kind = if (tablet) "tablet" else "phone"
        start(dark = false)
        picture("$kind-home")
        open { first(hasTestTag("tab-library")).performClick() }
        picture("$kind-library")
        if (!tablet) {
            open { first(hasSetTextAction()).performTextInput(if (english) "heart" else "inima") }
            picture("$kind-search")
            first(hasSetTextAction()).performTextReplacement("")
        }
        open { first(hasTestTag("tab-home")).performClick() }
        open { first(hasText(name)).performClick() }
        if (tablet) run { app.settings.update { it.copy(turn = PageTurn.PAGES) } }
        open { text(ro.voxify.app.tr("Citește", "Read")).performClick() }
        repeat(30) { waitABit() }
        picture("$kind-reader")
        open { compose.runOnUiThread { back.onBackPressed() } }
        open { first(hasText(ro.voxify.app.tr("Ascultă", "Listen"))).performClick() }
        waitUntil("the player") { app.player.now.value != null }
        compose.runOnUiThread { app.player.pause(); app.player.seekInChapter(64_000) }
        picture("$kind-player")
        if (!tablet) {
            open { first(hasContentDescription(ro.voxify.app.tr("Mod mașină", "Car mode"))).performClick() }
            picture("$kind-car")
        }
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `store pictures, phone, Romanian`() = store(english = false, tablet = false)
    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `store pictures, phone, English`() = store(english = true, tablet = false)
    @Test @Config(qualifiers = "ro-rRO-w1280dp-h800dp-land-hdpi") fun `store pictures, tablet, Romanian`() = store(english = false, tablet = true)
    @Test @Config(qualifiers = "ro-rRO-w1280dp-h800dp-land-hdpi") fun `store pictures, tablet, English`() = store(english = true, tablet = true)

    private fun storePage(english: Boolean) {
        org.junit.Assume.assumeTrue(System.getenv("STORE_PICTURES") == "true")
        val id = importPdf(if (english) "/walden.pdf" else "/amintiri.pdf")
        run { app.settings.update { it.copy(language = if (english) AppLanguage.ENGLISH else AppLanguage.ROMANIAN, pdfTurn = PageTurn.PAGES, pdfAsPages = true) }; app.library.moveTo(id, positionOf(app.library.open(id)!!.content, true, 5), Source.EYES) }
        start(dark = false)
        open { first(hasText(if (english) "Walden" else "Amintiri din copilărie")).performClick() }
        open { text(ro.voxify.app.tr("Citește", "Read")).performClick() }
        repeat(150) { waitABit() }
        open { first(hasContentDescription(ro.voxify.app.tr("Scrie pe pagină", "Write on the page"))).performClick() }
        repeat(40) { waitABit() }
        val page = first(hasContentDescription(ro.voxify.app.tr("Pagina 6", "Page 6")))
        val under = if (english) 0.277f else 0.318f
        // A line under some words and a marker over a row.
        pen(page, 0.1f to under, 0.55f to under + 0.002f)
        open { first(hasContentDescription(ro.voxify.app.tr("Marker", "Highlighter"))).performClick() }
        pen(page, 0.15f to 0.5f, 0.84f to 0.5f)
        repeat(20) { waitABit() }
        picture("phone-page")
    }
    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `store pictures, page, Romanian`() = storePage(english = false)
    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `store pictures, page, English`() = storePage(english = true)

    /** Frames for the promotional film: the app itself, at moments a phone would show. */
    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `film`() {
        org.junit.Assume.assumeTrue(System.getenv("STORE_PICTURES") == "true")
        val id = importPdf("/creanga.pdf")
        val tones = listOf(0xFF7A2E2A to 0xFFF6D9A8, 0xFF22406B to 0xFFE9DFC8, 0xFFE0AE45 to 0xFF2A2419, 0xFF8C4A2F to 0xFFF4DDBB, 0xFF2C5B66 to 0xFFEFE2C4, 0xFF5B3A1E to 0xFFF0C56A, 0xFFD9CDB4 to 0xFF3B3A33, 0xFF3E2A5C to 0xFFE8D7B0)
        listOf("Călătoria pelerinului" to "John Bunyan", "Moara cu noroc" to "Ioan Slavici", "Confesiuni" to "Augustin", "Hagi-Tudose" to "Barbu Delavrancea", "Mara" to "Ioan Slavici", "Momente și schițe" to "I. L. Caragiale", "Poezii" to "Mihai Eminescu", "Ion" to "Liviu Rebreanu")
            .forEachIndexed { i, (t, a) -> storeBook(t, a, listOf("$t. Era o zi frumoasă de vară."), "Capitolul", tones[i].first.toInt(), tones[i].second.toInt()) }
        val at = run { app.settings.update { it.copy(pdfTurn = PageTurn.PAGES, pdfAsPages = true, language = AppLanguage.ROMANIAN) }; positionOf(app.library.open(id)!!.content, true, 23).also { p -> app.library.moveTo(id, p, Source.EYES) } }
        start(dark = false)
        picture("film-home")
        val book = run { app.db.books().get(id)!! }
        @Suppress("UNCHECKED_CAST") val live = app.player.javaClass.getDeclaredField("_now").apply { isAccessible = true }.get(app.player) as kotlinx.coroutines.flow.MutableStateFlow<ro.voxify.app.player.NowPlaying?>
        // No voice speaks here, so the player is shown as if one did.
        fun speaking(name: String, ms: Long) {
            fun set() = compose.runOnUiThread { live.value = live.value?.copy(playing = true, preparing = false, error = null, natural = true, elapsedMs = ms, chapterMs = 252_000) }
            repeat(14) { set(); compose.mainClock.advanceTimeBy(100); waitABit() }
            set(); compose.mainClock.advanceTimeByFrame()
            val made = wholeScreen()
            File("build/screens").apply { mkdirs() }.let { f -> File(f, "store-ro-$name.jpg").outputStream().use { o -> made.compress(Bitmap.CompressFormat.JPEG, 90, o) } }
        }
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { first(hasText("Ascultă")).performClick() }
        waitUntil("the player") { app.player.now.value != null }
        val places = ArrayList<Position>()
        val blocks = run { app.library.open(id)!!.content.chapters[at.chapter].blocks }
        for (b in blocks.indices) if (b > at.block && blocks[b].text.length > 30) places += Position(at.chapter, b, 0)
        println("FILM $at ${blocks.map { it.text.take(40) }} $places")
        compose.runOnUiThread { app.player.goTo(places[0]) }
        speaking("film-player-1", 64_000)
        speaking("film-player-2", 67_000)
        open { first(hasContentDescription("Mod mașină")).performClick() }
        speaking("film-car", 67_000)
        open { compose.runOnUiThread { back.onBackPressed() } }
        speaking("film-player-3", 70_000)
        open { first(hasText("Citește")).performClick() }
        repeat(150) { waitABit() }
        for (i in places.indices.take(3)) { compose.runOnUiThread { app.player.goTo(places[i]) }; speaking("film-read-$i", 64_000L + i * 6_000) }
        compose.runOnUiThread { app.player.close() }
        run { app.library.moveTo(id, places[0], Source.EYES) }
        repeat(40) { waitABit() }
        picture("film-page")
        open { first(hasContentDescription("Scrie pe pagină")).performClick() }
        repeat(40) { waitABit() }
        val page = first(hasContentDescription("Pagina 24"))
        open { first(hasContentDescription("Marker")).performClick() }
        picture("film-write-0")
        pen(page, 0.09f to 0.409f, 0.78f to 0.411f)
        repeat(20) { waitABit() }
        picture("film-write-1")
        open { first(hasContentDescription("Stilou")).performClick() }
        pen(page, 0.024f to 0.506f, 0.12f to 0.508f, 0.23f to 0.506f, 0.345f to 0.507f)
        for (line in listOf(
            arrayOf(0.2032f to 0.7788f, 0.2095f to 0.7768f, 0.2126f to 0.7749f, 0.2158f to 0.7709f, 0.2158f to 0.7670f, 0.2126f to 0.7650f, 0.2095f to 0.7650f, 0.2032f to 0.7670f, 0.2000f to 0.7709f, 0.2000f to 0.7768f, 0.2032f to 0.7808f, 0.2095f to 0.7828f, 0.2158f to 0.7828f, 0.2221f to 0.7808f, 0.2253f to 0.7788f, 0.2316f to 0.7729f),
            arrayOf(0.2316f to 0.7729f, 0.2379f to 0.7670f, 0.2442f to 0.7650f, 0.2505f to 0.7650f, 0.2537f to 0.7670f, 0.2537f to 0.7808f, 0.2568f to 0.7828f, 0.2663f to 0.7828f, 0.2758f to 0.7788f, 0.2821f to 0.7729f),
            arrayOf(0.2726f to 0.7670f, 0.2695f to 0.7650f, 0.2632f to 0.7650f, 0.2600f to 0.7670f, 0.2474f to 0.7808f, 0.2442f to 0.7828f, 0.2379f to 0.7828f, 0.2347f to 0.7808f),
            arrayOf(0.3105f to 0.7709f, 0.3074f to 0.7670f, 0.3011f to 0.7650f, 0.2947f to 0.7650f, 0.2884f to 0.7670f, 0.2853f to 0.7689f, 0.2821f to 0.7729f, 0.2821f to 0.7768f, 0.2853f to 0.7808f, 0.2916f to 0.7828f, 0.2979f to 0.7828f, 0.3042f to 0.7808f, 0.3074f to 0.7768f, 0.3137f to 0.7650f, 0.3105f to 0.7749f, 0.3105f to 0.7808f, 0.3137f to 0.7828f, 0.3168f to 0.7828f, 0.3232f to 0.7808f, 0.3263f to 0.7788f, 0.3326f to 0.7729f),
            arrayOf(0.3547f to 0.7689f, 0.3547f to 0.7670f, 0.3516f to 0.7650f, 0.3453f to 0.7650f, 0.3389f to 0.7670f, 0.3358f to 0.7689f, 0.3326f to 0.7729f, 0.3326f to 0.7768f, 0.3358f to 0.7808f, 0.3421f to 0.7828f, 0.3516f to 0.7828f, 0.3611f to 0.7788f, 0.3674f to 0.7729f),
            arrayOf(0.3674f to 0.7729f, 0.3737f to 0.7670f, 0.3800f to 0.7591f),
            arrayOf(0.3895f to 0.7413f, 0.3705f to 0.7768f, 0.3705f to 0.7808f, 0.3737f to 0.7828f, 0.3800f to 0.7828f, 0.3863f to 0.7808f, 0.3895f to 0.7788f, 0.3958f to 0.7729f),
            arrayOf(0.3705f to 0.7571f, 0.3926f to 0.7571f),
            arrayOf(0.4684f to 0.7689f, 0.4684f to 0.7670f, 0.4653f to 0.7650f, 0.4589f to 0.7650f, 0.4526f to 0.7670f, 0.4495f to 0.7689f, 0.4463f to 0.7729f, 0.4463f to 0.7768f, 0.4495f to 0.7808f, 0.4558f to 0.7828f, 0.4653f to 0.7828f, 0.4747f to 0.7788f, 0.4811f to 0.7729f),
            arrayOf(0.5095f to 0.7709f, 0.5063f to 0.7670f, 0.5000f to 0.7650f, 0.4937f to 0.7650f, 0.4874f to 0.7670f, 0.4842f to 0.7689f, 0.4811f to 0.7729f, 0.4811f to 0.7768f, 0.4842f to 0.7808f, 0.4905f to 0.7828f, 0.4968f to 0.7828f, 0.5032f to 0.7808f, 0.5063f to 0.7768f, 0.5126f to 0.7650f, 0.5095f to 0.7749f, 0.5095f to 0.7808f, 0.5126f to 0.7828f, 0.5158f to 0.7828f, 0.5221f to 0.7808f, 0.5253f to 0.7788f, 0.5316f to 0.7729f),
            arrayOf(0.5821f to 0.7729f, 0.5884f to 0.7670f, 0.5947f to 0.7650f, 0.5979f to 0.7670f, 0.5979f to 0.7689f, 0.5947f to 0.7768f, 0.5916f to 0.7828f),
            arrayOf(0.5947f to 0.7768f, 0.5979f to 0.7729f, 0.6042f to 0.7670f, 0.6105f to 0.7650f, 0.6168f to 0.7650f, 0.6200f to 0.7670f, 0.6200f to 0.7689f, 0.6168f to 0.7768f, 0.6137f to 0.7828f),
            arrayOf(0.6168f to 0.7768f, 0.6200f to 0.7729f, 0.6263f to 0.7670f, 0.6326f to 0.7650f, 0.6389f to 0.7650f, 0.6421f to 0.7670f, 0.6421f to 0.7709f, 0.6389f to 0.7768f, 0.6389f to 0.7808f, 0.6421f to 0.7828f, 0.6453f to 0.7828f, 0.6516f to 0.7808f, 0.6547f to 0.7788f, 0.6611f to 0.7729f),
            arrayOf(0.6705f to 0.7551f, 0.6705f to 0.7571f, 0.6737f to 0.7571f, 0.6737f to 0.7551f, 0.6705f to 0.7551f),
            arrayOf(0.6611f to 0.7729f, 0.6674f to 0.7650f, 0.6611f to 0.7768f, 0.6611f to 0.7808f, 0.6642f to 0.7828f, 0.6674f to 0.7828f, 0.6737f to 0.7808f, 0.6768f to 0.7788f, 0.6832f to 0.7729f),
            arrayOf(0.6832f to 0.7729f, 0.6895f to 0.7670f, 0.6958f to 0.7650f, 0.6989f to 0.7670f, 0.6989f to 0.7689f, 0.6958f to 0.7768f, 0.6926f to 0.7828f),
            arrayOf(0.6958f to 0.7768f, 0.6989f to 0.7729f, 0.7053f to 0.7670f, 0.7116f to 0.7650f, 0.7179f to 0.7650f, 0.7211f to 0.7670f, 0.7211f to 0.7709f, 0.7179f to 0.7768f, 0.7179f to 0.7808f, 0.7211f to 0.7828f, 0.7242f to 0.7828f, 0.7305f to 0.7808f, 0.7337f to 0.7788f, 0.7400f to 0.7729f),
            arrayOf(0.7432f to 0.7788f, 0.7495f to 0.7768f, 0.7526f to 0.7749f, 0.7558f to 0.7709f, 0.7558f to 0.7670f, 0.7526f to 0.7650f, 0.7495f to 0.7650f, 0.7432f to 0.7670f, 0.7400f to 0.7709f, 0.7400f to 0.7768f, 0.7432f to 0.7808f, 0.7495f to 0.7828f, 0.7558f to 0.7828f, 0.7621f to 0.7808f, 0.7653f to 0.7788f, 0.7716f to 0.7729f),
            arrayOf(0.7968f to 0.7413f, 0.7937f to 0.7433f, 0.7874f to 0.7670f),
            arrayOf(0.7968f to 0.7433f, 0.7874f to 0.7670f),
            arrayOf(0.7968f to 0.7413f, 0.8000f to 0.7433f, 0.7874f to 0.7670f),
            arrayOf(0.7811f to 0.7788f, 0.7779f to 0.7808f, 0.7811f to 0.7828f, 0.7842f to 0.7808f, 0.7811f to 0.7788f))) pen(page, *line)
        repeat(20) { waitABit() }
        picture("film-write-2")
        open { compose.runOnUiThread { back.onBackPressed() } }
        repeat(3) { if (compose.onAllNodes(hasTestTag("tab-library")).fetchSemanticsNodes().isEmpty()) open { compose.runOnUiThread { back.onBackPressed() } } }
        run {
            val b = blocks[places[0].block].text
            val s = b.indexOf("vesel")
            app.library.addNote(Note(bookId = id, kind = NoteKind.NOTE, chapter = at.chapter, block = places[0].block, start = s, endBlock = places[0].block, end = b.length, quote = b.substring(s), text = "De povestit copiilor diseară.", color = 1, createdAt = System.currentTimeMillis()))
            val c = blocks[places[2].block].text
            app.library.addNote(Note(bookId = id, kind = NoteKind.HIGHLIGHT, chapter = at.chapter, block = places[2].block, start = 0, endBlock = places[2].block, end = c.indexOf(",") , quote = c.substringBefore(","), color = 2, createdAt = System.currentTimeMillis()))
        }
        open { first(hasTestTag("tab-notes")).performClick() }
        picture("film-notes")
        open { first(hasTestTag("tab-library")).performClick() }
        picture("film-library")
        open { first(hasSetTextAction()).performTextInput("vesel") }
        picture("film-search")
    }

    // endregion

    // region Frames for the long film

    private fun pdfShelf(): String {
        val id = importPdf("/creanga.pdf")
        val tones = listOf(0xFF7A2E2A to 0xFFF6D9A8, 0xFF22406B to 0xFFE9DFC8, 0xFFE0AE45 to 0xFF2A2419, 0xFF8C4A2F to 0xFFF4DDBB, 0xFF2C5B66 to 0xFFEFE2C4, 0xFF5B3A1E to 0xFFF0C56A, 0xFFD9CDB4 to 0xFF3B3A33, 0xFF3E2A5C to 0xFFE8D7B0)
        listOf("Călătoria pelerinului" to "John Bunyan", "Moara cu noroc" to "Ioan Slavici", "Confesiuni" to "Augustin", "Hagi-Tudose" to "Barbu Delavrancea", "Mara" to "Ioan Slavici", "Momente și schițe" to "I. L. Caragiale", "Poezii" to "Mihai Eminescu", "Ion" to "Liviu Rebreanu")
            .forEachIndexed { i, (t, a) -> storeBook(t, a, listOf("$t. Era o zi frumoasă de vară."), "Capitolul", tones[i].first.toInt(), tones[i].second.toInt()) }
        run {
            app.settings.update { it.copy(pdfTurn = PageTurn.PAGES, pdfAsPages = true, language = AppLanguage.ROMANIAN) }
            app.library.moveTo(id, positionOf(app.library.open(id)!!.content, true, 23), Source.EYES)
            app.library.setGoal(id, LocalDate.now().plusDays(9), null)
            app.library.setGoal(ids.getValue("Moara cu noroc"), null, 20)
            val today = LocalDate.now().toEpochDay()
            listOf(9_000L to 6_000L, 4_000L to 12_000L, 8_000L to 9_000L, 0L to 16_000L, 15_000L to 0L, 6_000L to 14_000L).forEachIndexed { i, (r, h) -> app.db.days().add(today - i, id, r, h) }
        }
        return id
    }
    private fun films() = org.junit.Assume.assumeTrue(System.getenv("STORE_PICTURES") == "true")
    private fun text2(id: String) = run { app.library.open(id)!!.content }.let { c -> c.chapters.indices.first { "II" in c.chapters[it].title }.let { n -> n to c.chapters[n].blocks } }

    @Suppress("UNCHECKED_CAST") private fun live(name: String, ms: Long = 64_000) {
        val state = app.player.javaClass.getDeclaredField("_now").apply { isAccessible = true }.get(app.player) as kotlinx.coroutines.flow.MutableStateFlow<ro.voxify.app.player.NowPlaying?>
        fun set() = compose.runOnUiThread { state.value = state.value?.copy(playing = true, preparing = false, error = null, natural = true, elapsedMs = ms, chapterMs = 252_000) }
        repeat(14) { set(); compose.mainClock.advanceTimeBy(100); waitABit() }
        set(); compose.mainClock.advanceTimeByFrame()
        val made = wholeScreen()
        File("build/screens").apply { mkdirs() }.let { f -> File(f, "store-ro-$name.jpg").outputStream().use { o -> made.compress(Bitmap.CompressFormat.JPEG, 90, o) } }
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, listening`() {
        films()
        pdfShelf()
        start(dark = false)
        open { first(hasTestTag("tab-library")).performClick() }
        picture("demo-library")
        open { first(hasText("Autor")).performClick() }
        picture("demo-authors")
        closeSheet()
        open { first(hasTestTag("tab-plan")).performClick() }
        picture("demo-plan")
        open { first(hasTestTag("tab-home")).performClick() }
        open { first(hasText("Amintiri din copilărie")).performClick() }
        picture("demo-book")
        open { first(hasText("Ascultă")).performClick() }
        waitUntil("the player") { app.player.now.value != null }
        for ((label, name) in listOf("Viteza 1×" to "speed", "Somn" to "sleep", "Capitole" to "chapters")) {
            live("demo-player")
            open { first(hasContentDescription(label)).performClick() }
            live("demo-$name")
            closeSheet()
            repeat(10) { waitABit() }
        }
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, voices`() {
        films()
        val id = pdfShelf()
        System.setProperty("demo.key", "1"); run { app.settings.update { it.copy(naturalVoice = true) } }
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { first(hasText("Compară vocile")).performScrollTo().performClick() }
        picture("demo-voices")
        assertTrue(id.isNotEmpty())
        System.clearProperty("demo.key")
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, text and its meaning`() {
        films()
        val id = pdfShelf()
        val (n, blocks) = text2(id)
        val at = blocks.indexOfFirst { "vesel" in it.text }
        run { app.settings.update { it.copy(pdfAsPages = false) }; app.library.moveTo(id, Position(n, 0), Source.EYES) }
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        repeat(30) { waitABit() }
        picture("demo-text")
        open { first(hasContentDescription("Aspectul textului")).performClick() }
        picture("demo-look")
        closeSheet()
        for ((paper, name) in listOf(Paper.SEPIA to "sepia", Paper.NIGHT to "night", Paper.WHITE to "white")) { run { app.settings.update { it.copy(paper = paper) } }; picture("demo-$name") }
        val line = first(hasText(blocks[at].text.take(20), substring = true))
        line.performTouchInput { longClick(Offset(300f, 40f)) }
        picture("demo-selected")
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, a translation`() {
        films()
        val file = File(context.cacheDir, "The Quiet Garden.txt").apply { writeText("The child reads a beautiful book in the garden.\n\nNobody calls him in, and the afternoon goes by slowly, as it does in the best summers.\n\nWhen the light grows thin he turns the page, moves a little closer to the wall, and reads on.\n\n" + "There were other gardens in the town, but none of them had a wall so warm. ".repeat(8)) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        val id = (run { app.library.importResults.first() } as ImportResult.Done).bookId
        run { app.library.describe(app.db.books().get(id)!!, "The Quiet Garden", "", ro.voxify.core.Lang.EN); app.settings.update { it.copy(language = AppLanguage.ROMANIAN) } }
        start(dark = false)
        open { first(hasText("The Quiet Garden")).performClick() }
        open { text("Citește").performClick() }
        first(hasText("The child reads", substring = true)).performSemanticsAction(SemanticsActions.OnLongClick)
        picture("demo-chosen")
        // What ML Kit answers on a phone.
        app.translator.instead = { "Copilul citește o carte frumoasă în grădină." }
        open { first(hasContentDescription("Definiție și traducere")).performClick() }
        picture("demo-meaning")
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, notes and export`() {
        films()
        val id = pdfShelf()
        val (n, blocks) = text2(id)
        val at = blocks.indexOfFirst { "vesel" in it.text }
        File(app.filesDir, "voice-notes").mkdirs()
        app.library.voice.file("a.wav").writeBytes(VoiceNotes.header(0))
        run {
            fun note(b: Int, part: String, kind: NoteKind, words: String, color: Int, audio: String = "") = blocks[b].text.let { t -> Note(bookId = id, kind = kind, chapter = n, block = b, start = t.indexOf(part), endBlock = b, end = t.indexOf(part) + part.length, quote = part, text = words, color = color, createdAt = System.currentTimeMillis(), audio = audio) }
            app.db.notes().insert(note(at + 1, "călare pe un cal de cei mai strașnici", NoteKind.HIGHLIGHT, "", 0))
            app.db.notes().insert(note(at, "vesel ca vremea cea bună și copilăros ca vântul", NoteKind.NOTE, "De povestit copiilor diseară.", 1))
            app.db.notes().insert(note(at + 2, "Așa eram eu la vârsta cea fericită", NoteKind.NOTE, "Exact așa eram și eu la bunici. De scris amintirea asta.", 0, "a.wav"))
        }
        start(dark = false)
        open { first(hasTestTag("tab-notes")).performClick() }
        picture("demo-notes")
        open { first(hasContentDescription("Exportă notițele afișate")).performClick() }
        picture("demo-export")
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, questions`() {
        films()
        val id = pdfShelf()
        val content = run { app.library.open(id)!!.content }
        val (n, blocks) = text2(id)
        val b = blocks.indexOfFirst { "vesel" in it.text }
        fun ro.voxify.core.BookQuestion.at(block: Int) = places.indexOf(Position(n, block)) + 1
        val sum = ro.voxify.core.BookQuestion.summary(content, n)
        val ask = ro.voxify.core.BookQuestion.ask(content, Position(n, b), "Ce înseamnă bățul pentru copil?")
        MockWebServer().use { server ->
            fun answer(words: String) = server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body("data: " + kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("content_block_delta")); put("delta", kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("text_delta")); put("text", kotlinx.serialization.json.JsonPrimitive(words)) }) } + "\n\ndata: {\"type\":\"message_stop\"}\n\n").build())
            answer("Povestitorul își amintește copilăria ca pe o vreme fără griji. Era vesel și neastâmpărat, „copilăros ca vântul” [${sum.at(b + 0)}]. În joacă, un simplu băț devenea un cal strașnic [${sum.at(b + 1)}]. Crede că toți copiii, de când lumea, au fost la fel [${sum.at(b + 2)}].\n\nIdeile principale:\n- copilăria este vârsta fericirii [${sum.at(b + 2)}]\n- imaginația schimbă lumea din jur [${sum.at(b + 1)}]\n- bucuria vine din lucruri mici [${sum.at(b + 0)}]")
            answer("Pentru el, bățul este un cal adevărat, „de cei mai strașnici” [${ask.at(b + 1)}]. Joaca nu are nevoie de jucării, ci de imaginație.")
            server.start()
            val store = freshSettings()
            run { store.setSecret(Assistant.CLAUDE, "test"); store.update { it.copy(ai = AiService.CLAUDE_KEY, aiModel = "claude-sonnet-5-6") } }
            app.otherAssistant = Assistant(store, app.chatGpt, claude = server.url("/v1").toString())
            start(dark = false)
            open { first(hasText("Citește")).performClick() }
            repeat(150) { waitABit() }
            open { first(hasContentDescription("Întreabă despre carte") or hasContentDescription("Mai multe")).performClick() }
            picture("demo-ask")
            open { text("Rezumă capitolul").performClick() }
            open { first(hasText("Povestitorul își amintește", substring = true)).assertExists() }
            picture("demo-summary")
            println("ASKED " + server.takeRequest().body!!.utf8().take(1500))
            open { first(hasSetTextAction()).performTextInput("Ce înseamnă bățul pentru copil?") }
            picture("demo-typed")
            open { first(hasContentDescription("Întreabă") and hasClickAction()).performClick() }
            open { first(hasText("Pentru el, bățul", substring = true)).assertExists() }
            picture("demo-answer")
            println("ASKED2 " + server.takeRequest().body!!.utf8().let { b -> Regex("\\[(\\d+)] Copilul").findAll(b).map { it.value }.toList().take(5) })
        }
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, a verse`() {
        films()
        val chapters = Bible.names.flatMapIndexed { b, name -> List(Bible.chapters[b]) { c -> Chapter("$name ${c + 1}", (1..20).map { v -> Block(BlockKind.PARAGRAPH, if (b == 0 && c == 0 && v == 1) "1 Întru început a făcut Dumnezeu cerul și pământul." else "$v …", verse = v) }) } }
        val content = BookContent("Biblia", "", Lang.RO, chapters, bible = Bible.chapters.scan(0) { a, n -> a + n }.dropLast(1))
        app.library.dir("biblie").mkdirs()
        File(app.library.dir("biblie"), "content.json").writeText(Json.encodeToString(BookContent.serializer(), content))
        File(app.library.dir("biblie"), "bible.txt").writeText("")
        run { app.db.books().insert(Book(id = "biblie", title = "Biblia", author = "", lang = Lang.RO, format = BookFormat.PDF, fingerprint = "b", hasCover = false, hasText = true, totalChars = 100_000, addedAt = 1)) }
        val file = File(context.cacheDir, "Studiu despre creație.txt").apply { writeText("Geneza 1:1 deschide toată Scriptura cu o singură propoziție. Înainte de orice explicație, textul ne spune cine a început totul.\n\nAceeași idee apare și în Psalmul 33:6, unde cuvântul rostit este cel care dă ființă cerurilor.\n\nEvanghelia o reia în Ioan 1:3, iar scrisoarea către evrei, în Evrei 11:3. Citite împreună, aceste locuri arată cât de des se întoarce Scriptura la începutul ei.\n\n" + "Pentru fiecare trimitere, oprește-te și citește versetul în contextul lui. ".repeat(8)) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        run { app.library.importResults.first() }
        waitUntil("the Bible to be known") { app.library.bibleId.value == "biblie" }
        run { app.settings.update { it.copy(language = AppLanguage.ROMANIAN) } }
        start(dark = false)
        open { first(hasText("Studiu despre creație")).performClick() }
        open { text("Citește").performClick() }
        val line = first(hasText("Geneza 1:1 deschide", substring = true))
        repeat(5) { waitABit() }
        picture("demo-study")
        line.performTouchInput { click(Offset(100f, 45f)) }
        open { first(hasText("Întru început", substring = true)).assertExists() }
        picture("demo-verse")
    }

    @Test @Config(qualifiers = "ro-rRO-w360dp-h720dp-xxhdpi") fun `demo, a notebook`() {
        films()
        pdfShelf()
        start(dark = false)
        open { first(hasTestTag("tab-notes")).performClick() }
        open { text("Caiete").performClick() }
        open { text("Foaie nouă").performClick() }
        val sheet = first(hasTestTag("sheet"))
        repeat(10) { waitABit() }
        picture("demo-sheet-0")
        for (line in listOf(
            arrayOf(0.1226f to 0.2380f, 0.1161f to 0.2398f, 0.1128f to 0.2435f, 0.1095f to 0.2508f, 0.1062f to 0.2618f, 0.1030f to 0.2673f, 0.0997f to 0.2710f, 0.0931f to 0.2747f, 0.0866f to 0.2765f, 0.0800f to 0.2765f, 0.0767f to 0.2747f, 0.0767f to 0.2710f, 0.0800f to 0.2692f, 0.0866f to 0.2692f, 0.0931f to 0.2710f, 0.0997f to 0.2747f, 0.1095f to 0.2765f, 0.1193f to 0.2765f, 0.1292f to 0.2747f, 0.1357f to 0.2710f, 0.1423f to 0.2637f, 0.1456f to 0.2545f, 0.1456f to 0.2471f, 0.1423f to 0.2416f, 0.1390f to 0.2398f, 0.1325f to 0.2380f, 0.1226f to 0.2380f, 0.1161f to 0.2416f, 0.1161f to 0.2453f, 0.1193f to 0.2508f, 0.1259f to 0.2563f, 0.1325f to 0.2600f, 0.1423f to 0.2637f, 0.1489f to 0.2655f),
            arrayOf(0.1587f to 0.2729f, 0.1652f to 0.2710f, 0.1685f to 0.2692f, 0.1718f to 0.2655f, 0.1718f to 0.2618f, 0.1685f to 0.2600f, 0.1652f to 0.2600f, 0.1587f to 0.2618f, 0.1554f to 0.2655f, 0.1554f to 0.2710f, 0.1587f to 0.2747f, 0.1652f to 0.2765f, 0.1718f to 0.2765f, 0.1784f to 0.2747f, 0.1816f to 0.2729f, 0.1882f to 0.2673f),
            arrayOf(0.2407f to 0.2673f, 0.2472f to 0.2618f, 0.2505f to 0.2582f, 0.2472f to 0.2655f, 0.2275f to 0.2986f),
            arrayOf(0.2472f to 0.2655f, 0.2505f to 0.2618f, 0.2570f to 0.2600f, 0.2636f to 0.2600f, 0.2702f to 0.2618f, 0.2734f to 0.2655f, 0.2734f to 0.2692f, 0.2702f to 0.2729f, 0.2669f to 0.2747f, 0.2603f to 0.2765f),
            arrayOf(0.2472f to 0.2747f, 0.2538f to 0.2765f, 0.2636f to 0.2765f, 0.2734f to 0.2747f, 0.2800f to 0.2729f, 0.2898f to 0.2673f),
            arrayOf(0.3095f to 0.2600f, 0.3030f to 0.2600f, 0.2964f to 0.2618f, 0.2931f to 0.2637f, 0.2898f to 0.2673f, 0.2898f to 0.2710f, 0.2931f to 0.2747f, 0.2997f to 0.2765f, 0.3062f to 0.2765f, 0.3128f to 0.2747f, 0.3161f to 0.2729f, 0.3193f to 0.2692f, 0.3193f to 0.2655f, 0.3161f to 0.2618f, 0.3095f to 0.2600f, 0.3062f to 0.2618f, 0.3062f to 0.2655f, 0.3095f to 0.2692f, 0.3161f to 0.2710f, 0.3259f to 0.2710f, 0.3325f to 0.2692f, 0.3357f to 0.2673f),
            arrayOf(0.3357f to 0.2673f, 0.3423f to 0.2600f, 0.3390f to 0.2692f, 0.3390f to 0.2747f, 0.3423f to 0.2765f, 0.3456f to 0.2765f, 0.3554f to 0.2747f, 0.3620f to 0.2710f, 0.3652f to 0.2655f, 0.3652f to 0.2600f),
            arrayOf(0.3652f to 0.2600f, 0.3685f to 0.2673f, 0.3718f to 0.2692f, 0.3784f to 0.2692f, 0.3849f to 0.2673f),
            arrayOf(0.3882f to 0.2729f, 0.3948f to 0.2710f, 0.3980f to 0.2692f, 0.4013f to 0.2655f, 0.4013f to 0.2618f, 0.3980f to 0.2600f, 0.3948f to 0.2600f, 0.3882f to 0.2618f, 0.3849f to 0.2655f, 0.3849f to 0.2710f, 0.3882f to 0.2747f, 0.3948f to 0.2765f, 0.4013f to 0.2765f, 0.4079f to 0.2747f, 0.4111f to 0.2729f, 0.4177f to 0.2673f),
            arrayOf(0.4177f to 0.2673f, 0.4243f to 0.2618f, 0.4275f to 0.2582f, 0.4275f to 0.2618f, 0.4341f to 0.2673f, 0.4374f to 0.2710f, 0.4374f to 0.2747f, 0.4308f to 0.2765f),
            arrayOf(0.4177f to 0.2747f, 0.4243f to 0.2765f, 0.4374f to 0.2765f, 0.4439f to 0.2747f, 0.4472f to 0.2729f, 0.4538f to 0.2673f),
            arrayOf(0.4538f to 0.2673f, 0.4603f to 0.2618f, 0.4669f to 0.2545f),
            arrayOf(0.4767f to 0.2380f, 0.4570f to 0.2710f, 0.4570f to 0.2747f, 0.4603f to 0.2765f, 0.4669f to 0.2765f, 0.4734f to 0.2747f, 0.4767f to 0.2729f, 0.4833f to 0.2673f),
            arrayOf(0.4570f to 0.2527f, 0.4800f to 0.2527f),
            arrayOf(0.4931f to 0.2508f, 0.4931f to 0.2527f, 0.4964f to 0.2527f, 0.4964f to 0.2508f, 0.4931f to 0.2508f),
            arrayOf(0.4833f to 0.2673f, 0.4898f to 0.2600f, 0.4833f to 0.2710f, 0.4833f to 0.2747f, 0.4866f to 0.2765f, 0.4898f to 0.2765f, 0.4964f to 0.2747f, 0.4997f to 0.2729f, 0.5062f to 0.2673f),
            arrayOf(0.5062f to 0.2673f, 0.5128f to 0.2618f, 0.5193f to 0.2545f),
            arrayOf(0.5292f to 0.2380f, 0.5095f to 0.2710f, 0.5095f to 0.2747f, 0.5128f to 0.2765f, 0.5193f to 0.2765f, 0.5259f to 0.2747f, 0.5292f to 0.2729f, 0.5357f to 0.2673f),
            arrayOf(0.5095f to 0.2527f, 0.5325f to 0.2527f),
            arrayOf(0.6111f to 0.2637f, 0.6111f to 0.2618f, 0.6079f to 0.2600f, 0.6013f to 0.2600f, 0.5948f to 0.2618f, 0.5915f to 0.2637f, 0.5882f to 0.2673f, 0.5882f to 0.2710f, 0.5915f to 0.2747f, 0.5980f to 0.2765f, 0.6079f to 0.2765f, 0.6177f to 0.2729f, 0.6243f to 0.2673f),
            arrayOf(0.6439f to 0.2600f, 0.6374f to 0.2600f, 0.6308f to 0.2618f, 0.6275f to 0.2637f, 0.6243f to 0.2673f, 0.6243f to 0.2710f, 0.6275f to 0.2747f, 0.6341f to 0.2765f, 0.6407f to 0.2765f, 0.6472f to 0.2747f, 0.6505f to 0.2729f, 0.6538f to 0.2692f, 0.6538f to 0.2655f, 0.6505f to 0.2618f, 0.6439f to 0.2600f, 0.6407f to 0.2618f, 0.6407f to 0.2655f, 0.6439f to 0.2692f, 0.6505f to 0.2710f, 0.6603f to 0.2710f, 0.6669f to 0.2692f, 0.6702f to 0.2673f),
            arrayOf(0.6702f to 0.2673f, 0.6767f to 0.2618f, 0.6800f to 0.2582f, 0.6767f to 0.2655f, 0.6570f to 0.2986f),
            arrayOf(0.6767f to 0.2655f, 0.6800f to 0.2618f, 0.6866f to 0.2600f, 0.6931f to 0.2600f, 0.6997f to 0.2618f, 0.7030f to 0.2655f, 0.7030f to 0.2692f, 0.6997f to 0.2729f, 0.6964f to 0.2747f, 0.6898f to 0.2765f),
            arrayOf(0.6767f to 0.2747f, 0.6833f to 0.2765f, 0.6931f to 0.2765f, 0.7030f to 0.2747f, 0.7095f to 0.2729f, 0.7193f to 0.2673f),
            arrayOf(0.7292f to 0.2508f, 0.7292f to 0.2527f, 0.7325f to 0.2527f, 0.7325f to 0.2508f, 0.7292f to 0.2508f),
            arrayOf(0.7193f to 0.2673f, 0.7259f to 0.2600f, 0.7193f to 0.2710f, 0.7193f to 0.2747f, 0.7226f to 0.2765f, 0.7259f to 0.2765f, 0.7325f to 0.2747f, 0.7357f to 0.2729f, 0.7423f to 0.2673f),
            arrayOf(0.7521f to 0.2508f, 0.7521f to 0.2527f, 0.7554f to 0.2527f, 0.7554f to 0.2508f, 0.7521f to 0.2508f),
            arrayOf(0.7423f to 0.2673f, 0.7489f to 0.2600f, 0.7423f to 0.2710f, 0.7423f to 0.2747f, 0.7456f to 0.2765f, 0.7489f to 0.2765f, 0.7554f to 0.2747f, 0.7587f to 0.2729f, 0.7652f to 0.2673f),
            arrayOf(0.7652f to 0.2673f, 0.7718f to 0.2618f, 0.7816f to 0.2527f, 0.7849f to 0.2490f, 0.7882f to 0.2435f, 0.7882f to 0.2398f, 0.7849f to 0.2380f, 0.7784f to 0.2398f, 0.7751f to 0.2435f, 0.7718f to 0.2508f, 0.7685f to 0.2637f, 0.7685f to 0.2747f, 0.7718f to 0.2765f, 0.7751f to 0.2765f, 0.7816f to 0.2747f, 0.7849f to 0.2729f, 0.7915f to 0.2673f),
            arrayOf(0.8111f to 0.2600f, 0.8046f to 0.2600f, 0.7980f to 0.2618f, 0.7948f to 0.2637f, 0.7915f to 0.2673f, 0.7915f to 0.2710f, 0.7948f to 0.2747f, 0.8013f to 0.2765f, 0.8079f to 0.2765f, 0.8144f to 0.2747f, 0.8177f to 0.2729f, 0.8210f to 0.2692f, 0.8210f to 0.2655f, 0.8177f to 0.2618f, 0.8111f to 0.2600f, 0.8079f to 0.2618f, 0.8079f to 0.2655f, 0.8111f to 0.2692f, 0.8177f to 0.2710f, 0.8275f to 0.2710f, 0.8341f to 0.2692f, 0.8374f to 0.2673f),
            arrayOf(0.8374f to 0.2673f, 0.8439f to 0.2618f, 0.8472f to 0.2582f, 0.8472f to 0.2618f, 0.8570f to 0.2618f, 0.8603f to 0.2637f, 0.8603f to 0.2673f, 0.8570f to 0.2729f, 0.8570f to 0.2747f, 0.8603f to 0.2765f, 0.8636f to 0.2765f, 0.8702f to 0.2747f, 0.8734f to 0.2729f, 0.8800f to 0.2673f),
            arrayOf(0.1308f to 0.3685f, 0.1179f to 0.3929f),
            arrayOf(0.1359f to 0.3628f, 0.1205f to 0.3929f),
            arrayOf(0.1359f to 0.3628f, 0.1282f to 0.3671f, 0.1205f to 0.3699f, 0.1154f to 0.3714f),
            arrayOf(0.1333f to 0.3671f, 0.1231f to 0.3699f, 0.1154f to 0.3714f),
            arrayOf(0.1667f to 0.3901f, 0.1641f to 0.3915f, 0.1667f to 0.3929f, 0.1692f to 0.3915f, 0.1667f to 0.3901f),
            arrayOf(0.2385f to 0.3829f, 0.2385f to 0.3814f, 0.2359f to 0.3800f, 0.2308f to 0.3800f, 0.2256f to 0.3814f, 0.2231f to 0.3829f, 0.2205f to 0.3857f, 0.2205f to 0.3886f, 0.2231f to 0.3915f, 0.2282f to 0.3929f, 0.2359f to 0.3929f, 0.2436f to 0.3901f, 0.2487f to 0.3857f),
            arrayOf(0.2718f to 0.3843f, 0.2692f to 0.3814f, 0.2641f to 0.3800f, 0.2590f to 0.3800f, 0.2538f to 0.3814f, 0.2513f to 0.3829f, 0.2487f to 0.3857f, 0.2487f to 0.3886f, 0.2513f to 0.3915f, 0.2564f to 0.3929f, 0.2615f to 0.3929f, 0.2667f to 0.3915f, 0.2692f to 0.3886f, 0.2744f to 0.3800f, 0.2718f to 0.3872f, 0.2718f to 0.3915f, 0.2744f to 0.3929f, 0.2769f to 0.3929f, 0.2821f to 0.3915f, 0.2846f to 0.3901f, 0.2897f to 0.3857f),
            arrayOf(0.2897f to 0.3857f, 0.2949f to 0.3814f, 0.3026f to 0.3743f, 0.3051f to 0.3714f, 0.3077f to 0.3671f, 0.3077f to 0.3642f, 0.3051f to 0.3628f, 0.3000f to 0.3642f, 0.2974f to 0.3671f, 0.2949f to 0.3728f, 0.2923f to 0.3829f, 0.2923f to 0.3915f, 0.2949f to 0.3929f, 0.2974f to 0.3929f, 0.3026f to 0.3915f, 0.3051f to 0.3901f, 0.3103f to 0.3857f),
            arrayOf(0.3103f to 0.3857f, 0.3154f to 0.3800f, 0.3103f to 0.3886f, 0.3103f to 0.3915f, 0.3128f to 0.3929f, 0.3179f to 0.3929f, 0.3231f to 0.3915f, 0.3282f to 0.3886f, 0.3333f to 0.3843f),
            arrayOf(0.3359f to 0.3800f, 0.3308f to 0.3886f, 0.3308f to 0.3915f, 0.3333f to 0.3929f, 0.3359f to 0.3929f, 0.3410f to 0.3915f, 0.3436f to 0.3901f, 0.3487f to 0.3857f),
            arrayOf(0.3487f to 0.3857f, 0.3538f to 0.3814f, 0.3615f to 0.3743f, 0.3641f to 0.3714f, 0.3667f to 0.3671f, 0.3667f to 0.3642f, 0.3641f to 0.3628f, 0.3590f to 0.3642f, 0.3564f to 0.3671f, 0.3538f to 0.3728f, 0.3513f to 0.3829f, 0.3513f to 0.3915f, 0.3538f to 0.3929f, 0.3564f to 0.3929f, 0.3615f to 0.3915f, 0.3641f to 0.3901f, 0.3692f to 0.3857f),
            arrayOf(0.4333f to 0.3843f, 0.4308f to 0.3814f, 0.4256f to 0.3800f, 0.4205f to 0.3800f, 0.4154f to 0.3814f, 0.4128f to 0.3829f, 0.4103f to 0.3857f, 0.4103f to 0.3886f, 0.4128f to 0.3915f, 0.4179f to 0.3929f, 0.4231f to 0.3929f, 0.4282f to 0.3915f, 0.4308f to 0.3886f, 0.4462f to 0.3628f),
            arrayOf(0.4359f to 0.3800f, 0.4333f to 0.3872f, 0.4333f to 0.3915f, 0.4359f to 0.3929f, 0.4385f to 0.3929f, 0.4436f to 0.3915f, 0.4462f to 0.3901f, 0.4513f to 0.3857f),
            arrayOf(0.4590f to 0.3728f, 0.4590f to 0.3743f, 0.4615f to 0.3743f, 0.4615f to 0.3728f, 0.4590f to 0.3728f),
            arrayOf(0.4513f to 0.3857f, 0.4564f to 0.3800f, 0.4513f to 0.3886f, 0.4513f to 0.3915f, 0.4538f to 0.3929f, 0.4564f to 0.3929f, 0.4615f to 0.3915f, 0.4641f to 0.3901f, 0.4692f to 0.3857f),
            arrayOf(0.4692f to 0.3857f, 0.4744f to 0.3814f, 0.4795f to 0.3800f, 0.4821f to 0.3814f, 0.4821f to 0.3829f, 0.4795f to 0.3886f, 0.4769f to 0.3929f),
            arrayOf(0.4795f to 0.3886f, 0.4821f to 0.3857f, 0.4872f to 0.3814f, 0.4923f to 0.3800f, 0.4974f to 0.3800f, 0.5000f to 0.3814f, 0.5000f to 0.3843f, 0.4974f to 0.3886f, 0.4974f to 0.3915f, 0.5000f to 0.3929f, 0.5026f to 0.3929f, 0.5077f to 0.3915f, 0.5103f to 0.3901f, 0.5154f to 0.3857f),
            arrayOf(0.5564f to 0.3857f, 0.5615f to 0.3814f, 0.5667f to 0.3800f, 0.5692f to 0.3814f, 0.5692f to 0.3829f, 0.5667f to 0.3886f, 0.5641f to 0.3929f),
            arrayOf(0.5667f to 0.3886f, 0.5692f to 0.3857f, 0.5744f to 0.3814f, 0.5795f to 0.3800f, 0.5846f to 0.3800f, 0.5872f to 0.3814f, 0.5872f to 0.3843f, 0.5846f to 0.3886f, 0.5846f to 0.3915f, 0.5872f to 0.3929f, 0.5897f to 0.3929f, 0.5949f to 0.3915f, 0.5974f to 0.3901f, 0.6026f to 0.3857f),
            arrayOf(0.6026f to 0.3857f, 0.6077f to 0.3800f, 0.6026f to 0.3886f, 0.6026f to 0.3915f, 0.6051f to 0.3929f, 0.6103f to 0.3929f, 0.6154f to 0.3915f, 0.6205f to 0.3886f, 0.6256f to 0.3843f),
            arrayOf(0.6282f to 0.3800f, 0.6231f to 0.3886f, 0.6231f to 0.3915f, 0.6256f to 0.3929f, 0.6282f to 0.3929f, 0.6333f to 0.3915f, 0.6359f to 0.3901f, 0.6410f to 0.3857f),
            arrayOf(0.6487f to 0.3728f, 0.6487f to 0.3743f, 0.6513f to 0.3743f, 0.6513f to 0.3728f, 0.6487f to 0.3728f),
            arrayOf(0.6410f to 0.3857f, 0.6462f to 0.3800f, 0.6410f to 0.3886f, 0.6410f to 0.3915f, 0.6436f to 0.3929f, 0.6462f to 0.3929f, 0.6513f to 0.3915f, 0.6538f to 0.3901f, 0.6590f to 0.3857f),
            arrayOf(0.6821f to 0.3843f, 0.6795f to 0.3814f, 0.6744f to 0.3800f, 0.6692f to 0.3800f, 0.6641f to 0.3814f, 0.6615f to 0.3829f, 0.6590f to 0.3857f, 0.6590f to 0.3886f, 0.6615f to 0.3915f, 0.6667f to 0.3929f, 0.6718f to 0.3929f, 0.6769f to 0.3915f, 0.6795f to 0.3886f, 0.6846f to 0.3800f, 0.6821f to 0.3872f, 0.6821f to 0.3915f, 0.6846f to 0.3929f, 0.6872f to 0.3929f, 0.6923f to 0.3915f, 0.6949f to 0.3901f, 0.7000f to 0.3857f),
            arrayOf(0.1214f to 0.4563f, 0.1245f to 0.4580f, 0.1214f to 0.4597f, 0.1184f to 0.4580f, 0.1184f to 0.4563f, 0.1214f to 0.4529f, 0.1245f to 0.4511f, 0.1337f to 0.4494f, 0.1428f to 0.4494f, 0.1520f to 0.4511f, 0.1551f to 0.4546f, 0.1551f to 0.4580f, 0.1520f to 0.4614f, 0.1459f to 0.4649f, 0.1367f to 0.4683f, 0.1245f to 0.4717f, 0.1153f to 0.4751f, 0.1092f to 0.4786f, 0.1031f to 0.4854f),
            arrayOf(0.1428f to 0.4494f, 0.1490f to 0.4511f, 0.1520f to 0.4546f, 0.1520f to 0.4580f, 0.1490f to 0.4614f, 0.1428f to 0.4649f, 0.1245f to 0.4717f),
            arrayOf(0.1061f to 0.4820f, 0.1092f to 0.4803f, 0.1153f to 0.4803f, 0.1306f to 0.4837f, 0.1398f to 0.4837f, 0.1459f to 0.4820f, 0.1490f to 0.4786f),
            arrayOf(0.1153f to 0.4803f, 0.1306f to 0.4854f, 0.1398f to 0.4854f, 0.1459f to 0.4837f, 0.1490f to 0.4786f),
            arrayOf(0.1796f to 0.4820f, 0.1765f to 0.4837f, 0.1796f to 0.4854f, 0.1826f to 0.4837f, 0.1796f to 0.4820f),
            arrayOf(0.2530f to 0.4614f, 0.2530f to 0.4631f, 0.2561f to 0.4631f, 0.2561f to 0.4614f, 0.2530f to 0.4614f),
            arrayOf(0.2438f to 0.4769f, 0.2499f to 0.4700f, 0.2316f to 0.5008f, 0.2285f to 0.5043f, 0.2224f to 0.5060f, 0.2193f to 0.5043f, 0.2193f to 0.5008f, 0.2224f to 0.4957f, 0.2316f to 0.4906f, 0.2408f to 0.4871f, 0.2469f to 0.4854f, 0.2561f to 0.4820f, 0.2652f to 0.4769f),
            arrayOf(0.2836f to 0.4700f, 0.2775f to 0.4700f, 0.2714f to 0.4717f, 0.2683f to 0.4734f, 0.2652f to 0.4769f, 0.2652f to 0.4803f, 0.2683f to 0.4837f, 0.2744f to 0.4854f, 0.2805f to 0.4854f, 0.2867f to 0.4837f, 0.2897f to 0.4820f, 0.2928f to 0.4786f, 0.2928f to 0.4751f, 0.2897f to 0.4717f, 0.2836f to 0.4700f, 0.2805f to 0.4717f, 0.2805f to 0.4751f, 0.2836f to 0.4786f, 0.2897f to 0.4803f, 0.2989f to 0.4803f, 0.3050f to 0.4786f, 0.3081f to 0.4769f),
            arrayOf(0.3295f to 0.4734f, 0.3295f to 0.4717f, 0.3264f to 0.4700f, 0.3203f to 0.4700f, 0.3142f to 0.4717f, 0.3111f to 0.4734f, 0.3081f to 0.4769f, 0.3081f to 0.4803f, 0.3111f to 0.4837f, 0.3173f to 0.4854f, 0.3264f to 0.4854f, 0.3356f to 0.4820f, 0.3417f to 0.4769f),
            arrayOf(0.3417f to 0.4769f, 0.3479f to 0.4700f, 0.3417f to 0.4803f, 0.3417f to 0.4837f, 0.3448f to 0.4854f, 0.3509f to 0.4854f, 0.3570f to 0.4837f, 0.3632f to 0.4803f, 0.3693f to 0.4751f),
            arrayOf(0.3723f to 0.4700f, 0.3662f to 0.4803f, 0.3662f to 0.4837f, 0.3693f to 0.4854f, 0.3723f to 0.4854f, 0.3785f to 0.4837f, 0.3815f to 0.4820f, 0.3877f to 0.4769f),
            arrayOf(0.3877f to 0.4769f, 0.3938f to 0.4717f, 0.4030f to 0.4631f, 0.4060f to 0.4597f, 0.4091f to 0.4546f, 0.4091f to 0.4511f, 0.4060f to 0.4494f, 0.3999f to 0.4511f, 0.3968f to 0.4546f, 0.3938f to 0.4614f, 0.3907f to 0.4734f, 0.3907f to 0.4837f, 0.3938f to 0.4854f, 0.3968f to 0.4854f, 0.4030f to 0.4837f, 0.4060f to 0.4820f, 0.4121f to 0.4769f),
            arrayOf(0.4611f to 0.4769f, 0.4733f to 0.4683f, 0.4795f to 0.4631f, 0.4825f to 0.4597f, 0.4856f to 0.4546f, 0.4856f to 0.4511f, 0.4825f to 0.4494f, 0.4764f to 0.4511f, 0.4733f to 0.4546f, 0.4672f to 0.4683f, 0.4580f to 0.4837f, 0.4489f to 0.4957f, 0.4458f to 0.5008f, 0.4458f to 0.5043f, 0.4489f to 0.5060f, 0.4550f to 0.5043f, 0.4580f to 0.4991f, 0.4611f to 0.4837f, 0.4642f to 0.4854f, 0.4703f to 0.4854f, 0.4764f to 0.4837f, 0.4795f to 0.4820f, 0.4856f to 0.4769f),
            arrayOf(0.4886f to 0.4820f, 0.4948f to 0.4803f, 0.4978f to 0.4786f, 0.5009f to 0.4751f, 0.5009f to 0.4717f, 0.4978f to 0.4700f, 0.4948f to 0.4700f, 0.4886f to 0.4717f, 0.4856f to 0.4751f, 0.4856f to 0.4803f, 0.4886f to 0.4837f, 0.4948f to 0.4854f, 0.5009f to 0.4854f, 0.5070f to 0.4837f, 0.5101f to 0.4820f, 0.5162f to 0.4769f),
            arrayOf(0.5162f to 0.4769f, 0.5223f to 0.4717f, 0.5254f to 0.4683f, 0.5254f to 0.4717f, 0.5345f to 0.4717f, 0.5376f to 0.4734f, 0.5376f to 0.4769f, 0.5345f to 0.4820f, 0.5345f to 0.4837f, 0.5376f to 0.4854f, 0.5407f to 0.4854f, 0.5468f to 0.4837f, 0.5498f to 0.4820f, 0.5560f to 0.4769f),
            arrayOf(0.5651f to 0.4614f, 0.5651f to 0.4631f, 0.5682f to 0.4631f, 0.5682f to 0.4614f, 0.5651f to 0.4614f),
            arrayOf(0.5560f to 0.4769f, 0.5621f to 0.4700f, 0.5560f to 0.4803f, 0.5560f to 0.4837f, 0.5590f to 0.4854f, 0.5621f to 0.4854f, 0.5682f to 0.4837f, 0.5713f to 0.4820f, 0.5774f to 0.4769f),
            arrayOf(0.5988f to 0.4734f, 0.5988f to 0.4717f, 0.5957f to 0.4700f, 0.5896f to 0.4700f, 0.5835f to 0.4717f, 0.5804f to 0.4734f, 0.5774f to 0.4769f, 0.5774f to 0.4803f, 0.5804f to 0.4837f, 0.5866f to 0.4854f, 0.5957f to 0.4854f, 0.6049f to 0.4820f, 0.6110f to 0.4769f),
            arrayOf(0.6202f to 0.4614f, 0.6202f to 0.4631f, 0.6233f to 0.4631f, 0.6233f to 0.4614f, 0.6202f to 0.4614f),
            arrayOf(0.6110f to 0.4769f, 0.6172f to 0.4700f, 0.6110f to 0.4803f, 0.6110f to 0.4837f, 0.6141f to 0.4854f, 0.6172f to 0.4854f, 0.6233f to 0.4837f, 0.6263f to 0.4820f, 0.6325f to 0.4769f),
            arrayOf(0.6325f to 0.4769f, 0.6386f to 0.4717f, 0.6447f to 0.4649f),
            arrayOf(0.6539f to 0.4494f, 0.6355f to 0.4803f, 0.6355f to 0.4837f, 0.6386f to 0.4854f, 0.6447f to 0.4854f, 0.6508f to 0.4837f, 0.6539f to 0.4820f, 0.6600f to 0.4769f),
            arrayOf(0.6355f to 0.4631f, 0.6569f to 0.4631f),
            arrayOf(0.1239f to 0.6045f, 0.1213f to 0.6015f, 0.1160f to 0.6000f, 0.1106f to 0.6000f, 0.1053f to 0.6015f, 0.1027f to 0.6030f, 0.1000f to 0.6060f, 0.1000f to 0.6089f, 0.1027f to 0.6119f, 0.1080f to 0.6134f, 0.1133f to 0.6134f, 0.1186f to 0.6119f, 0.1213f to 0.6089f, 0.1373f to 0.5821f),
            arrayOf(0.1266f to 0.6000f, 0.1239f to 0.6075f, 0.1239f to 0.6119f, 0.1266f to 0.6134f, 0.1293f to 0.6134f, 0.1346f to 0.6119f, 0.1373f to 0.6104f, 0.1426f to 0.6060f),
            arrayOf(0.1426f to 0.6060f, 0.1479f to 0.6000f, 0.1426f to 0.6089f, 0.1426f to 0.6119f, 0.1452f to 0.6134f, 0.1506f to 0.6134f, 0.1559f to 0.6119f, 0.1612f to 0.6089f, 0.1665f to 0.6045f),
            arrayOf(0.1692f to 0.6000f, 0.1639f to 0.6089f, 0.1639f to 0.6119f, 0.1665f to 0.6134f, 0.1692f to 0.6134f, 0.1745f to 0.6119f, 0.1772f to 0.6104f, 0.1825f to 0.6060f),
            arrayOf(0.1825f to 0.6060f, 0.1878f to 0.6015f, 0.1931f to 0.6000f, 0.1958f to 0.6015f, 0.1958f to 0.6030f, 0.1931f to 0.6089f, 0.1905f to 0.6134f),
            arrayOf(0.1931f to 0.6089f, 0.1958f to 0.6060f, 0.2011f to 0.6015f, 0.2064f to 0.6000f, 0.2118f to 0.6000f, 0.2144f to 0.6015f, 0.2144f to 0.6030f, 0.2118f to 0.6089f, 0.2091f to 0.6134f),
            arrayOf(0.2118f to 0.6089f, 0.2144f to 0.6060f, 0.2197f to 0.6015f, 0.2251f to 0.6000f, 0.2304f to 0.6000f, 0.2330f to 0.6015f, 0.2330f to 0.6045f, 0.2304f to 0.6089f, 0.2304f to 0.6119f, 0.2330f to 0.6134f, 0.2357f to 0.6134f, 0.2410f to 0.6119f, 0.2437f to 0.6104f, 0.2490f to 0.6060f),
            arrayOf(0.2570f to 0.5925f, 0.2570f to 0.5940f, 0.2597f to 0.5940f, 0.2597f to 0.5925f, 0.2570f to 0.5925f),
            arrayOf(0.2490f to 0.6060f, 0.2543f to 0.6000f, 0.2490f to 0.6089f, 0.2490f to 0.6119f, 0.2517f to 0.6134f, 0.2543f to 0.6134f, 0.2597f to 0.6119f, 0.2623f to 0.6104f, 0.2676f to 0.6060f),
            arrayOf(0.2676f to 0.6060f, 0.2730f to 0.6015f, 0.2783f to 0.6000f, 0.2809f to 0.6015f, 0.2809f to 0.6030f, 0.2783f to 0.6089f, 0.2756f to 0.6134f),
            arrayOf(0.2783f to 0.6089f, 0.2809f to 0.6060f, 0.2863f to 0.6015f, 0.2916f to 0.6000f, 0.2969f to 0.6000f, 0.2996f to 0.6015f, 0.2996f to 0.6045f, 0.2969f to 0.6089f, 0.2969f to 0.6119f, 0.2996f to 0.6134f, 0.3022f to 0.6134f, 0.3076f to 0.6119f, 0.3102f to 0.6104f, 0.3155f to 0.6060f),
            arrayOf(0.3235f to 0.5925f, 0.3235f to 0.5940f, 0.3262f to 0.5940f, 0.3262f to 0.5925f, 0.3235f to 0.5925f),
            arrayOf(0.3155f to 0.6060f, 0.3209f to 0.6000f, 0.3155f to 0.6089f, 0.3155f to 0.6119f, 0.3182f to 0.6134f, 0.3209f to 0.6134f, 0.3262f to 0.6119f, 0.3288f to 0.6104f, 0.3342f to 0.6060f),
            arrayOf(0.3528f to 0.6030f, 0.3528f to 0.6015f, 0.3501f to 0.6000f, 0.3448f to 0.6000f, 0.3395f to 0.6015f, 0.3368f to 0.6030f, 0.3342f to 0.6060f, 0.3342f to 0.6089f, 0.3368f to 0.6119f, 0.3421f to 0.6134f, 0.3501f to 0.6134f, 0.3581f to 0.6104f, 0.3634f to 0.6060f),
            arrayOf(0.3874f to 0.6045f, 0.3847f to 0.6015f, 0.3794f to 0.6000f, 0.3741f to 0.6000f, 0.3688f to 0.6015f, 0.3661f to 0.6030f, 0.3634f to 0.6060f, 0.3634f to 0.6089f, 0.3661f to 0.6119f, 0.3714f to 0.6134f, 0.3767f to 0.6134f, 0.3821f to 0.6119f, 0.3847f to 0.6089f, 0.3900f to 0.6000f, 0.3874f to 0.6075f, 0.3874f to 0.6119f, 0.3900f to 0.6134f, 0.3927f to 0.6134f, 0.3980f to 0.6119f, 0.4007f to 0.6104f, 0.4060f to 0.6060f),
            arrayOf(0.4140f to 0.6134f, 0.4113f to 0.6119f, 0.4140f to 0.6104f, 0.4167f to 0.6119f, 0.4167f to 0.6134f, 0.4140f to 0.6164f, 0.4087f to 0.6194f),
            arrayOf(0.4779f to 0.6060f, 0.4832f to 0.6015f, 0.4912f to 0.5940f, 0.4938f to 0.5911f, 0.4965f to 0.5866f, 0.4965f to 0.5836f, 0.4938f to 0.5821f, 0.4885f to 0.5836f, 0.4858f to 0.5866f, 0.4832f to 0.5925f, 0.4805f to 0.6030f, 0.4805f to 0.6119f, 0.4832f to 0.6134f, 0.4858f to 0.6134f, 0.4912f to 0.6119f, 0.4938f to 0.6104f, 0.4991f to 0.6060f),
            arrayOf(0.5231f to 0.6045f, 0.5204f to 0.6015f, 0.5151f to 0.6000f, 0.5098f to 0.6000f, 0.5045f to 0.6015f, 0.5018f to 0.6030f, 0.4991f to 0.6060f, 0.4991f to 0.6089f, 0.5018f to 0.6119f, 0.5071f to 0.6134f, 0.5124f to 0.6134f, 0.5178f to 0.6119f, 0.5204f to 0.6089f, 0.5258f to 0.6000f, 0.5231f to 0.6075f, 0.5231f to 0.6119f, 0.5258f to 0.6134f, 0.5284f to 0.6134f, 0.5337f to 0.6119f, 0.5364f to 0.6104f, 0.5417f to 0.6060f),
            arrayOf(0.6162f to 0.5881f, 0.6029f to 0.6134f),
            arrayOf(0.6215f to 0.5821f, 0.6056f to 0.6134f),
            arrayOf(0.6215f to 0.5821f, 0.6136f to 0.5866f, 0.6056f to 0.5896f, 0.6003f to 0.5911f),
            arrayOf(0.6189f to 0.5866f, 0.6082f to 0.5896f, 0.6003f to 0.5911f),
            arrayOf(0.6721f to 0.5881f, 0.6588f to 0.6134f),
            arrayOf(0.6774f to 0.5821f, 0.6615f to 0.6134f),
            arrayOf(0.6774f to 0.5821f, 0.6694f to 0.5866f, 0.6615f to 0.5896f, 0.6561f to 0.5911f),
            arrayOf(0.6748f to 0.5866f, 0.6641f to 0.5896f, 0.6561f to 0.5911f),
            arrayOf(0.7173f to 0.5821f, 0.7147f to 0.5836f, 0.7094f to 0.6015f),
            arrayOf(0.7173f to 0.5836f, 0.7094f to 0.6015f),
            arrayOf(0.7173f to 0.5821f, 0.7200f to 0.5836f, 0.7094f to 0.6015f),
            arrayOf(0.7040f to 0.6104f, 0.7014f to 0.6119f, 0.7040f to 0.6134f, 0.7067f to 0.6119f, 0.7040f to 0.6104f))) pen(sheet, *line)
        picture("demo-sheet-1")
        open { first(hasContentDescription("Marker")).performClick() }
        pen(sheet, 0.07f to 0.262f, 0.9f to 0.262f)
        picture("demo-sheet-2")
        println("SHEET " + sheet.fetchSemanticsNode().boundsInRoot)
    }

    @Test @Config(qualifiers = "ro-rRO-w1280dp-h800dp-land-hdpi") fun `demo, a tablet`() {
        films()
        pdfShelf()
        start(dark = false)
        open { first(hasText("Amintiri din copilărie")).performClick() }
        open { text("Citește").performClick() }
        repeat(150) { waitABit() }
        picture("demo-tablet-pages")
        open { first(hasContentDescription("Caietul cărții")).performClick() }
        repeat(60) { waitABit() }
        val sheet = first(hasTestTag("sheet"))
        for (line in listOf(
            arrayOf(0.1226f to 0.0722f, 0.1161f to 0.0745f, 0.1128f to 0.0791f, 0.1095f to 0.0884f, 0.1062f to 0.1023f, 0.1030f to 0.1093f, 0.0997f to 0.1139f, 0.0931f to 0.1185f, 0.0866f to 0.1209f, 0.0800f to 0.1209f, 0.0767f to 0.1185f, 0.0767f to 0.1139f, 0.0800f to 0.1116f, 0.0866f to 0.1116f, 0.0931f to 0.1139f, 0.0997f to 0.1185f, 0.1095f to 0.1209f, 0.1193f to 0.1209f, 0.1292f to 0.1185f, 0.1357f to 0.1139f, 0.1423f to 0.1046f, 0.1456f to 0.0930f, 0.1456f to 0.0838f, 0.1423f to 0.0768f, 0.1390f to 0.0745f, 0.1325f to 0.0722f, 0.1226f to 0.0722f, 0.1161f to 0.0768f, 0.1161f to 0.0815f, 0.1193f to 0.0884f, 0.1259f to 0.0954f, 0.1325f to 0.1000f, 0.1423f to 0.1046f, 0.1489f to 0.1070f),
            arrayOf(0.1587f to 0.1162f, 0.1652f to 0.1139f, 0.1685f to 0.1116f, 0.1718f to 0.1070f, 0.1718f to 0.1023f, 0.1685f to 0.1000f, 0.1652f to 0.1000f, 0.1587f to 0.1023f, 0.1554f to 0.1070f, 0.1554f to 0.1139f, 0.1587f to 0.1185f, 0.1652f to 0.1209f, 0.1718f to 0.1209f, 0.1784f to 0.1185f, 0.1816f to 0.1162f, 0.1882f to 0.1093f),
            arrayOf(0.2407f to 0.1093f, 0.2472f to 0.1023f, 0.2505f to 0.0977f, 0.2472f to 0.1070f, 0.2275f to 0.1487f),
            arrayOf(0.2472f to 0.1070f, 0.2505f to 0.1023f, 0.2570f to 0.1000f, 0.2636f to 0.1000f, 0.2702f to 0.1023f, 0.2734f to 0.1070f, 0.2734f to 0.1116f, 0.2702f to 0.1162f, 0.2669f to 0.1185f, 0.2603f to 0.1209f),
            arrayOf(0.2472f to 0.1185f, 0.2538f to 0.1209f, 0.2636f to 0.1209f, 0.2734f to 0.1185f, 0.2800f to 0.1162f, 0.2898f to 0.1093f),
            arrayOf(0.3095f to 0.1000f, 0.3030f to 0.1000f, 0.2964f to 0.1023f, 0.2931f to 0.1046f, 0.2898f to 0.1093f, 0.2898f to 0.1139f, 0.2931f to 0.1185f, 0.2997f to 0.1209f, 0.3062f to 0.1209f, 0.3128f to 0.1185f, 0.3161f to 0.1162f, 0.3193f to 0.1116f, 0.3193f to 0.1070f, 0.3161f to 0.1023f, 0.3095f to 0.1000f, 0.3062f to 0.1023f, 0.3062f to 0.1070f, 0.3095f to 0.1116f, 0.3161f to 0.1139f, 0.3259f to 0.1139f, 0.3325f to 0.1116f, 0.3357f to 0.1093f),
            arrayOf(0.3357f to 0.1093f, 0.3423f to 0.1000f, 0.3390f to 0.1116f, 0.3390f to 0.1185f, 0.3423f to 0.1209f, 0.3456f to 0.1209f, 0.3554f to 0.1185f, 0.3620f to 0.1139f, 0.3652f to 0.1070f, 0.3652f to 0.1000f),
            arrayOf(0.3652f to 0.1000f, 0.3685f to 0.1093f, 0.3718f to 0.1116f, 0.3784f to 0.1116f, 0.3849f to 0.1093f),
            arrayOf(0.3882f to 0.1162f, 0.3948f to 0.1139f, 0.3980f to 0.1116f, 0.4013f to 0.1070f, 0.4013f to 0.1023f, 0.3980f to 0.1000f, 0.3948f to 0.1000f, 0.3882f to 0.1023f, 0.3849f to 0.1070f, 0.3849f to 0.1139f, 0.3882f to 0.1185f, 0.3948f to 0.1209f, 0.4013f to 0.1209f, 0.4079f to 0.1185f, 0.4111f to 0.1162f, 0.4177f to 0.1093f),
            arrayOf(0.4177f to 0.1093f, 0.4243f to 0.1023f, 0.4275f to 0.0977f, 0.4275f to 0.1023f, 0.4341f to 0.1093f, 0.4374f to 0.1139f, 0.4374f to 0.1185f, 0.4308f to 0.1209f),
            arrayOf(0.4177f to 0.1185f, 0.4243f to 0.1209f, 0.4374f to 0.1209f, 0.4439f to 0.1185f, 0.4472f to 0.1162f, 0.4538f to 0.1093f),
            arrayOf(0.4538f to 0.1093f, 0.4603f to 0.1023f, 0.4669f to 0.0930f),
            arrayOf(0.4767f to 0.0722f, 0.4570f to 0.1139f, 0.4570f to 0.1185f, 0.4603f to 0.1209f, 0.4669f to 0.1209f, 0.4734f to 0.1185f, 0.4767f to 0.1162f, 0.4833f to 0.1093f),
            arrayOf(0.4570f to 0.0907f, 0.4800f to 0.0907f),
            arrayOf(0.4931f to 0.0884f, 0.4931f to 0.0907f, 0.4964f to 0.0907f, 0.4964f to 0.0884f, 0.4931f to 0.0884f),
            arrayOf(0.4833f to 0.1093f, 0.4898f to 0.1000f, 0.4833f to 0.1139f, 0.4833f to 0.1185f, 0.4866f to 0.1209f, 0.4898f to 0.1209f, 0.4964f to 0.1185f, 0.4997f to 0.1162f, 0.5062f to 0.1093f),
            arrayOf(0.5062f to 0.1093f, 0.5128f to 0.1023f, 0.5193f to 0.0930f),
            arrayOf(0.5292f to 0.0722f, 0.5095f to 0.1139f, 0.5095f to 0.1185f, 0.5128f to 0.1209f, 0.5193f to 0.1209f, 0.5259f to 0.1185f, 0.5292f to 0.1162f, 0.5357f to 0.1093f),
            arrayOf(0.5095f to 0.0907f, 0.5325f to 0.0907f),
            arrayOf(0.6111f to 0.1046f, 0.6111f to 0.1023f, 0.6079f to 0.1000f, 0.6013f to 0.1000f, 0.5948f to 0.1023f, 0.5915f to 0.1046f, 0.5882f to 0.1093f, 0.5882f to 0.1139f, 0.5915f to 0.1185f, 0.5980f to 0.1209f, 0.6079f to 0.1209f, 0.6177f to 0.1162f, 0.6243f to 0.1093f),
            arrayOf(0.6439f to 0.1000f, 0.6374f to 0.1000f, 0.6308f to 0.1023f, 0.6275f to 0.1046f, 0.6243f to 0.1093f, 0.6243f to 0.1139f, 0.6275f to 0.1185f, 0.6341f to 0.1209f, 0.6407f to 0.1209f, 0.6472f to 0.1185f, 0.6505f to 0.1162f, 0.6538f to 0.1116f, 0.6538f to 0.1070f, 0.6505f to 0.1023f, 0.6439f to 0.1000f, 0.6407f to 0.1023f, 0.6407f to 0.1070f, 0.6439f to 0.1116f, 0.6505f to 0.1139f, 0.6603f to 0.1139f, 0.6669f to 0.1116f, 0.6702f to 0.1093f),
            arrayOf(0.6702f to 0.1093f, 0.6767f to 0.1023f, 0.6800f to 0.0977f, 0.6767f to 0.1070f, 0.6570f to 0.1487f),
            arrayOf(0.6767f to 0.1070f, 0.6800f to 0.1023f, 0.6866f to 0.1000f, 0.6931f to 0.1000f, 0.6997f to 0.1023f, 0.7030f to 0.1070f, 0.7030f to 0.1116f, 0.6997f to 0.1162f, 0.6964f to 0.1185f, 0.6898f to 0.1209f),
            arrayOf(0.6767f to 0.1185f, 0.6833f to 0.1209f, 0.6931f to 0.1209f, 0.7030f to 0.1185f, 0.7095f to 0.1162f, 0.7193f to 0.1093f),
            arrayOf(0.7292f to 0.0884f, 0.7292f to 0.0907f, 0.7325f to 0.0907f, 0.7325f to 0.0884f, 0.7292f to 0.0884f),
            arrayOf(0.7193f to 0.1093f, 0.7259f to 0.1000f, 0.7193f to 0.1139f, 0.7193f to 0.1185f, 0.7226f to 0.1209f, 0.7259f to 0.1209f, 0.7325f to 0.1185f, 0.7357f to 0.1162f, 0.7423f to 0.1093f),
            arrayOf(0.7521f to 0.0884f, 0.7521f to 0.0907f, 0.7554f to 0.0907f, 0.7554f to 0.0884f, 0.7521f to 0.0884f),
            arrayOf(0.7423f to 0.1093f, 0.7489f to 0.1000f, 0.7423f to 0.1139f, 0.7423f to 0.1185f, 0.7456f to 0.1209f, 0.7489f to 0.1209f, 0.7554f to 0.1185f, 0.7587f to 0.1162f, 0.7652f to 0.1093f),
            arrayOf(0.7652f to 0.1093f, 0.7718f to 0.1023f, 0.7816f to 0.0907f, 0.7849f to 0.0861f, 0.7882f to 0.0791f, 0.7882f to 0.0745f, 0.7849f to 0.0722f, 0.7784f to 0.0745f, 0.7751f to 0.0791f, 0.7718f to 0.0884f, 0.7685f to 0.1046f, 0.7685f to 0.1185f, 0.7718f to 0.1209f, 0.7751f to 0.1209f, 0.7816f to 0.1185f, 0.7849f to 0.1162f, 0.7915f to 0.1093f),
            arrayOf(0.8111f to 0.1000f, 0.8046f to 0.1000f, 0.7980f to 0.1023f, 0.7948f to 0.1046f, 0.7915f to 0.1093f, 0.7915f to 0.1139f, 0.7948f to 0.1185f, 0.8013f to 0.1209f, 0.8079f to 0.1209f, 0.8144f to 0.1185f, 0.8177f to 0.1162f, 0.8210f to 0.1116f, 0.8210f to 0.1070f, 0.8177f to 0.1023f, 0.8111f to 0.1000f, 0.8079f to 0.1023f, 0.8079f to 0.1070f, 0.8111f to 0.1116f, 0.8177f to 0.1139f, 0.8275f to 0.1139f, 0.8341f to 0.1116f, 0.8374f to 0.1093f),
            arrayOf(0.8374f to 0.1093f, 0.8439f to 0.1023f, 0.8472f to 0.0977f, 0.8472f to 0.1023f, 0.8570f to 0.1023f, 0.8603f to 0.1046f, 0.8603f to 0.1093f, 0.8570f to 0.1162f, 0.8570f to 0.1185f, 0.8603f to 0.1209f, 0.8636f to 0.1209f, 0.8702f to 0.1185f, 0.8734f to 0.1162f, 0.8800f to 0.1093f),
            arrayOf(0.1308f to 0.1955f, 0.1179f to 0.2263f),
            arrayOf(0.1359f to 0.1882f, 0.1205f to 0.2263f),
            arrayOf(0.1359f to 0.1882f, 0.1282f to 0.1937f, 0.1205f to 0.1973f, 0.1154f to 0.1991f),
            arrayOf(0.1333f to 0.1937f, 0.1231f to 0.1973f, 0.1154f to 0.1991f),
            arrayOf(0.1667f to 0.2227f, 0.1641f to 0.2245f, 0.1667f to 0.2263f, 0.1692f to 0.2245f, 0.1667f to 0.2227f),
            arrayOf(0.2385f to 0.2136f, 0.2385f to 0.2118f, 0.2359f to 0.2100f, 0.2308f to 0.2100f, 0.2256f to 0.2118f, 0.2231f to 0.2136f, 0.2205f to 0.2173f, 0.2205f to 0.2209f, 0.2231f to 0.2245f, 0.2282f to 0.2263f, 0.2359f to 0.2263f, 0.2436f to 0.2227f, 0.2487f to 0.2173f),
            arrayOf(0.2718f to 0.2154f, 0.2692f to 0.2118f, 0.2641f to 0.2100f, 0.2590f to 0.2100f, 0.2538f to 0.2118f, 0.2513f to 0.2136f, 0.2487f to 0.2173f, 0.2487f to 0.2209f, 0.2513f to 0.2245f, 0.2564f to 0.2263f, 0.2615f to 0.2263f, 0.2667f to 0.2245f, 0.2692f to 0.2209f, 0.2744f to 0.2100f, 0.2718f to 0.2191f, 0.2718f to 0.2245f, 0.2744f to 0.2263f, 0.2769f to 0.2263f, 0.2821f to 0.2245f, 0.2846f to 0.2227f, 0.2897f to 0.2173f),
            arrayOf(0.2897f to 0.2173f, 0.2949f to 0.2118f, 0.3026f to 0.2027f, 0.3051f to 0.1991f, 0.3077f to 0.1937f, 0.3077f to 0.1901f, 0.3051f to 0.1882f, 0.3000f to 0.1901f, 0.2974f to 0.1937f, 0.2949f to 0.2009f, 0.2923f to 0.2136f, 0.2923f to 0.2245f, 0.2949f to 0.2263f, 0.2974f to 0.2263f, 0.3026f to 0.2245f, 0.3051f to 0.2227f, 0.3103f to 0.2173f),
            arrayOf(0.3103f to 0.2173f, 0.3154f to 0.2100f, 0.3103f to 0.2209f, 0.3103f to 0.2245f, 0.3128f to 0.2263f, 0.3179f to 0.2263f, 0.3231f to 0.2245f, 0.3282f to 0.2209f, 0.3333f to 0.2154f),
            arrayOf(0.3359f to 0.2100f, 0.3308f to 0.2209f, 0.3308f to 0.2245f, 0.3333f to 0.2263f, 0.3359f to 0.2263f, 0.3410f to 0.2245f, 0.3436f to 0.2227f, 0.3487f to 0.2173f),
            arrayOf(0.3487f to 0.2173f, 0.3538f to 0.2118f, 0.3615f to 0.2027f, 0.3641f to 0.1991f, 0.3667f to 0.1937f, 0.3667f to 0.1901f, 0.3641f to 0.1882f, 0.3590f to 0.1901f, 0.3564f to 0.1937f, 0.3538f to 0.2009f, 0.3513f to 0.2136f, 0.3513f to 0.2245f, 0.3538f to 0.2263f, 0.3564f to 0.2263f, 0.3615f to 0.2245f, 0.3641f to 0.2227f, 0.3692f to 0.2173f),
            arrayOf(0.4333f to 0.2154f, 0.4308f to 0.2118f, 0.4256f to 0.2100f, 0.4205f to 0.2100f, 0.4154f to 0.2118f, 0.4128f to 0.2136f, 0.4103f to 0.2173f, 0.4103f to 0.2209f, 0.4128f to 0.2245f, 0.4179f to 0.2263f, 0.4231f to 0.2263f, 0.4282f to 0.2245f, 0.4308f to 0.2209f, 0.4462f to 0.1882f),
            arrayOf(0.4359f to 0.2100f, 0.4333f to 0.2191f, 0.4333f to 0.2245f, 0.4359f to 0.2263f, 0.4385f to 0.2263f, 0.4436f to 0.2245f, 0.4462f to 0.2227f, 0.4513f to 0.2173f),
            arrayOf(0.4590f to 0.2009f, 0.4590f to 0.2027f, 0.4615f to 0.2027f, 0.4615f to 0.2009f, 0.4590f to 0.2009f),
            arrayOf(0.4513f to 0.2173f, 0.4564f to 0.2100f, 0.4513f to 0.2209f, 0.4513f to 0.2245f, 0.4538f to 0.2263f, 0.4564f to 0.2263f, 0.4615f to 0.2245f, 0.4641f to 0.2227f, 0.4692f to 0.2173f),
            arrayOf(0.4692f to 0.2173f, 0.4744f to 0.2118f, 0.4795f to 0.2100f, 0.4821f to 0.2118f, 0.4821f to 0.2136f, 0.4795f to 0.2209f, 0.4769f to 0.2263f),
            arrayOf(0.4795f to 0.2209f, 0.4821f to 0.2173f, 0.4872f to 0.2118f, 0.4923f to 0.2100f, 0.4974f to 0.2100f, 0.5000f to 0.2118f, 0.5000f to 0.2154f, 0.4974f to 0.2209f, 0.4974f to 0.2245f, 0.5000f to 0.2263f, 0.5026f to 0.2263f, 0.5077f to 0.2245f, 0.5103f to 0.2227f, 0.5154f to 0.2173f),
            arrayOf(0.5564f to 0.2173f, 0.5615f to 0.2118f, 0.5667f to 0.2100f, 0.5692f to 0.2118f, 0.5692f to 0.2136f, 0.5667f to 0.2209f, 0.5641f to 0.2263f),
            arrayOf(0.5667f to 0.2209f, 0.5692f to 0.2173f, 0.5744f to 0.2118f, 0.5795f to 0.2100f, 0.5846f to 0.2100f, 0.5872f to 0.2118f, 0.5872f to 0.2154f, 0.5846f to 0.2209f, 0.5846f to 0.2245f, 0.5872f to 0.2263f, 0.5897f to 0.2263f, 0.5949f to 0.2245f, 0.5974f to 0.2227f, 0.6026f to 0.2173f),
            arrayOf(0.6026f to 0.2173f, 0.6077f to 0.2100f, 0.6026f to 0.2209f, 0.6026f to 0.2245f, 0.6051f to 0.2263f, 0.6103f to 0.2263f, 0.6154f to 0.2245f, 0.6205f to 0.2209f, 0.6256f to 0.2154f),
            arrayOf(0.6282f to 0.2100f, 0.6231f to 0.2209f, 0.6231f to 0.2245f, 0.6256f to 0.2263f, 0.6282f to 0.2263f, 0.6333f to 0.2245f, 0.6359f to 0.2227f, 0.6410f to 0.2173f),
            arrayOf(0.6487f to 0.2009f, 0.6487f to 0.2027f, 0.6513f to 0.2027f, 0.6513f to 0.2009f, 0.6487f to 0.2009f),
            arrayOf(0.6410f to 0.2173f, 0.6462f to 0.2100f, 0.6410f to 0.2209f, 0.6410f to 0.2245f, 0.6436f to 0.2263f, 0.6462f to 0.2263f, 0.6513f to 0.2245f, 0.6538f to 0.2227f, 0.6590f to 0.2173f),
            arrayOf(0.6821f to 0.2154f, 0.6795f to 0.2118f, 0.6744f to 0.2100f, 0.6692f to 0.2100f, 0.6641f to 0.2118f, 0.6615f to 0.2136f, 0.6590f to 0.2173f, 0.6590f to 0.2209f, 0.6615f to 0.2245f, 0.6667f to 0.2263f, 0.6718f to 0.2263f, 0.6769f to 0.2245f, 0.6795f to 0.2209f, 0.6846f to 0.2100f, 0.6821f to 0.2191f, 0.6821f to 0.2245f, 0.6846f to 0.2263f, 0.6872f to 0.2263f, 0.6923f to 0.2245f, 0.6949f to 0.2227f, 0.7000f to 0.2173f),
            arrayOf(0.1214f to 0.2827f, 0.1245f to 0.2849f, 0.1214f to 0.2870f, 0.1184f to 0.2849f, 0.1184f to 0.2827f, 0.1214f to 0.2784f, 0.1245f to 0.2762f, 0.1337f to 0.2740f, 0.1428f to 0.2740f, 0.1520f to 0.2762f, 0.1551f to 0.2805f, 0.1551f to 0.2849f, 0.1520f to 0.2892f, 0.1459f to 0.2935f, 0.1367f to 0.2978f, 0.1245f to 0.3022f, 0.1153f to 0.3065f, 0.1092f to 0.3108f, 0.1031f to 0.3195f),
            arrayOf(0.1428f to 0.2740f, 0.1490f to 0.2762f, 0.1520f to 0.2805f, 0.1520f to 0.2849f, 0.1490f to 0.2892f, 0.1428f to 0.2935f, 0.1245f to 0.3022f),
            arrayOf(0.1061f to 0.3151f, 0.1092f to 0.3130f, 0.1153f to 0.3130f, 0.1306f to 0.3173f, 0.1398f to 0.3173f, 0.1459f to 0.3151f, 0.1490f to 0.3108f),
            arrayOf(0.1153f to 0.3130f, 0.1306f to 0.3195f, 0.1398f to 0.3195f, 0.1459f to 0.3173f, 0.1490f to 0.3108f),
            arrayOf(0.1796f to 0.3151f, 0.1765f to 0.3173f, 0.1796f to 0.3195f, 0.1826f to 0.3173f, 0.1796f to 0.3151f),
            arrayOf(0.2530f to 0.2892f, 0.2530f to 0.2913f, 0.2561f to 0.2913f, 0.2561f to 0.2892f, 0.2530f to 0.2892f),
            arrayOf(0.2438f to 0.3087f, 0.2499f to 0.3000f, 0.2316f to 0.3389f, 0.2285f to 0.3433f, 0.2224f to 0.3454f, 0.2193f to 0.3433f, 0.2193f to 0.3389f, 0.2224f to 0.3325f, 0.2316f to 0.3260f, 0.2408f to 0.3216f, 0.2469f to 0.3195f, 0.2561f to 0.3151f, 0.2652f to 0.3087f),
            arrayOf(0.2836f to 0.3000f, 0.2775f to 0.3000f, 0.2714f to 0.3022f, 0.2683f to 0.3043f, 0.2652f to 0.3087f, 0.2652f to 0.3130f, 0.2683f to 0.3173f, 0.2744f to 0.3195f, 0.2805f to 0.3195f, 0.2867f to 0.3173f, 0.2897f to 0.3151f, 0.2928f to 0.3108f, 0.2928f to 0.3065f, 0.2897f to 0.3022f, 0.2836f to 0.3000f, 0.2805f to 0.3022f, 0.2805f to 0.3065f, 0.2836f to 0.3108f, 0.2897f to 0.3130f, 0.2989f to 0.3130f, 0.3050f to 0.3108f, 0.3081f to 0.3087f),
            arrayOf(0.3295f to 0.3043f, 0.3295f to 0.3022f, 0.3264f to 0.3000f, 0.3203f to 0.3000f, 0.3142f to 0.3022f, 0.3111f to 0.3043f, 0.3081f to 0.3087f, 0.3081f to 0.3130f, 0.3111f to 0.3173f, 0.3173f to 0.3195f, 0.3264f to 0.3195f, 0.3356f to 0.3151f, 0.3417f to 0.3087f),
            arrayOf(0.3417f to 0.3087f, 0.3479f to 0.3000f, 0.3417f to 0.3130f, 0.3417f to 0.3173f, 0.3448f to 0.3195f, 0.3509f to 0.3195f, 0.3570f to 0.3173f, 0.3632f to 0.3130f, 0.3693f to 0.3065f),
            arrayOf(0.3723f to 0.3000f, 0.3662f to 0.3130f, 0.3662f to 0.3173f, 0.3693f to 0.3195f, 0.3723f to 0.3195f, 0.3785f to 0.3173f, 0.3815f to 0.3151f, 0.3877f to 0.3087f),
            arrayOf(0.3877f to 0.3087f, 0.3938f to 0.3022f, 0.4030f to 0.2913f, 0.4060f to 0.2870f, 0.4091f to 0.2805f, 0.4091f to 0.2762f, 0.4060f to 0.2740f, 0.3999f to 0.2762f, 0.3968f to 0.2805f, 0.3938f to 0.2892f, 0.3907f to 0.3043f, 0.3907f to 0.3173f, 0.3938f to 0.3195f, 0.3968f to 0.3195f, 0.4030f to 0.3173f, 0.4060f to 0.3151f, 0.4121f to 0.3087f),
            arrayOf(0.4611f to 0.3087f, 0.4733f to 0.2978f, 0.4795f to 0.2913f, 0.4825f to 0.2870f, 0.4856f to 0.2805f, 0.4856f to 0.2762f, 0.4825f to 0.2740f, 0.4764f to 0.2762f, 0.4733f to 0.2805f, 0.4672f to 0.2978f, 0.4580f to 0.3173f, 0.4489f to 0.3325f, 0.4458f to 0.3389f, 0.4458f to 0.3433f, 0.4489f to 0.3454f, 0.4550f to 0.3433f, 0.4580f to 0.3368f, 0.4611f to 0.3173f, 0.4642f to 0.3195f, 0.4703f to 0.3195f, 0.4764f to 0.3173f, 0.4795f to 0.3151f, 0.4856f to 0.3087f),
            arrayOf(0.4886f to 0.3151f, 0.4948f to 0.3130f, 0.4978f to 0.3108f, 0.5009f to 0.3065f, 0.5009f to 0.3022f, 0.4978f to 0.3000f, 0.4948f to 0.3000f, 0.4886f to 0.3022f, 0.4856f to 0.3065f, 0.4856f to 0.3130f, 0.4886f to 0.3173f, 0.4948f to 0.3195f, 0.5009f to 0.3195f, 0.5070f to 0.3173f, 0.5101f to 0.3151f, 0.5162f to 0.3087f),
            arrayOf(0.5162f to 0.3087f, 0.5223f to 0.3022f, 0.5254f to 0.2978f, 0.5254f to 0.3022f, 0.5345f to 0.3022f, 0.5376f to 0.3043f, 0.5376f to 0.3087f, 0.5345f to 0.3151f, 0.5345f to 0.3173f, 0.5376f to 0.3195f, 0.5407f to 0.3195f, 0.5468f to 0.3173f, 0.5498f to 0.3151f, 0.5560f to 0.3087f),
            arrayOf(0.5651f to 0.2892f, 0.5651f to 0.2913f, 0.5682f to 0.2913f, 0.5682f to 0.2892f, 0.5651f to 0.2892f),
            arrayOf(0.5560f to 0.3087f, 0.5621f to 0.3000f, 0.5560f to 0.3130f, 0.5560f to 0.3173f, 0.5590f to 0.3195f, 0.5621f to 0.3195f, 0.5682f to 0.3173f, 0.5713f to 0.3151f, 0.5774f to 0.3087f),
            arrayOf(0.5988f to 0.3043f, 0.5988f to 0.3022f, 0.5957f to 0.3000f, 0.5896f to 0.3000f, 0.5835f to 0.3022f, 0.5804f to 0.3043f, 0.5774f to 0.3087f, 0.5774f to 0.3130f, 0.5804f to 0.3173f, 0.5866f to 0.3195f, 0.5957f to 0.3195f, 0.6049f to 0.3151f, 0.6110f to 0.3087f),
            arrayOf(0.6202f to 0.2892f, 0.6202f to 0.2913f, 0.6233f to 0.2913f, 0.6233f to 0.2892f, 0.6202f to 0.2892f),
            arrayOf(0.6110f to 0.3087f, 0.6172f to 0.3000f, 0.6110f to 0.3130f, 0.6110f to 0.3173f, 0.6141f to 0.3195f, 0.6172f to 0.3195f, 0.6233f to 0.3173f, 0.6263f to 0.3151f, 0.6325f to 0.3087f),
            arrayOf(0.6325f to 0.3087f, 0.6386f to 0.3022f, 0.6447f to 0.2935f),
            arrayOf(0.6539f to 0.2740f, 0.6355f to 0.3130f, 0.6355f to 0.3173f, 0.6386f to 0.3195f, 0.6447f to 0.3195f, 0.6508f to 0.3173f, 0.6539f to 0.3151f, 0.6600f to 0.3087f),
            arrayOf(0.6355f to 0.2913f, 0.6569f to 0.2913f),
            arrayOf(0.1239f to 0.4256f, 0.1213f to 0.4219f, 0.1160f to 0.4200f, 0.1106f to 0.4200f, 0.1053f to 0.4219f, 0.1027f to 0.4238f, 0.1000f to 0.4275f, 0.1000f to 0.4313f, 0.1027f to 0.4351f, 0.1080f to 0.4369f, 0.1133f to 0.4369f, 0.1186f to 0.4351f, 0.1213f to 0.4313f, 0.1373f to 0.3974f),
            arrayOf(0.1266f to 0.4200f, 0.1239f to 0.4294f, 0.1239f to 0.4351f, 0.1266f to 0.4369f, 0.1293f to 0.4369f, 0.1346f to 0.4351f, 0.1373f to 0.4332f, 0.1426f to 0.4275f),
            arrayOf(0.1426f to 0.4275f, 0.1479f to 0.4200f, 0.1426f to 0.4313f, 0.1426f to 0.4351f, 0.1452f to 0.4369f, 0.1506f to 0.4369f, 0.1559f to 0.4351f, 0.1612f to 0.4313f, 0.1665f to 0.4256f),
            arrayOf(0.1692f to 0.4200f, 0.1639f to 0.4313f, 0.1639f to 0.4351f, 0.1665f to 0.4369f, 0.1692f to 0.4369f, 0.1745f to 0.4351f, 0.1772f to 0.4332f, 0.1825f to 0.4275f),
            arrayOf(0.1825f to 0.4275f, 0.1878f to 0.4219f, 0.1931f to 0.4200f, 0.1958f to 0.4219f, 0.1958f to 0.4238f, 0.1931f to 0.4313f, 0.1905f to 0.4369f),
            arrayOf(0.1931f to 0.4313f, 0.1958f to 0.4275f, 0.2011f to 0.4219f, 0.2064f to 0.4200f, 0.2118f to 0.4200f, 0.2144f to 0.4219f, 0.2144f to 0.4238f, 0.2118f to 0.4313f, 0.2091f to 0.4369f),
            arrayOf(0.2118f to 0.4313f, 0.2144f to 0.4275f, 0.2197f to 0.4219f, 0.2251f to 0.4200f, 0.2304f to 0.4200f, 0.2330f to 0.4219f, 0.2330f to 0.4256f, 0.2304f to 0.4313f, 0.2304f to 0.4351f, 0.2330f to 0.4369f, 0.2357f to 0.4369f, 0.2410f to 0.4351f, 0.2437f to 0.4332f, 0.2490f to 0.4275f),
            arrayOf(0.2570f to 0.4106f, 0.2570f to 0.4125f, 0.2597f to 0.4125f, 0.2597f to 0.4106f, 0.2570f to 0.4106f),
            arrayOf(0.2490f to 0.4275f, 0.2543f to 0.4200f, 0.2490f to 0.4313f, 0.2490f to 0.4351f, 0.2517f to 0.4369f, 0.2543f to 0.4369f, 0.2597f to 0.4351f, 0.2623f to 0.4332f, 0.2676f to 0.4275f),
            arrayOf(0.2676f to 0.4275f, 0.2730f to 0.4219f, 0.2783f to 0.4200f, 0.2809f to 0.4219f, 0.2809f to 0.4238f, 0.2783f to 0.4313f, 0.2756f to 0.4369f),
            arrayOf(0.2783f to 0.4313f, 0.2809f to 0.4275f, 0.2863f to 0.4219f, 0.2916f to 0.4200f, 0.2969f to 0.4200f, 0.2996f to 0.4219f, 0.2996f to 0.4256f, 0.2969f to 0.4313f, 0.2969f to 0.4351f, 0.2996f to 0.4369f, 0.3022f to 0.4369f, 0.3076f to 0.4351f, 0.3102f to 0.4332f, 0.3155f to 0.4275f),
            arrayOf(0.3235f to 0.4106f, 0.3235f to 0.4125f, 0.3262f to 0.4125f, 0.3262f to 0.4106f, 0.3235f to 0.4106f),
            arrayOf(0.3155f to 0.4275f, 0.3209f to 0.4200f, 0.3155f to 0.4313f, 0.3155f to 0.4351f, 0.3182f to 0.4369f, 0.3209f to 0.4369f, 0.3262f to 0.4351f, 0.3288f to 0.4332f, 0.3342f to 0.4275f),
            arrayOf(0.3528f to 0.4238f, 0.3528f to 0.4219f, 0.3501f to 0.4200f, 0.3448f to 0.4200f, 0.3395f to 0.4219f, 0.3368f to 0.4238f, 0.3342f to 0.4275f, 0.3342f to 0.4313f, 0.3368f to 0.4351f, 0.3421f to 0.4369f, 0.3501f to 0.4369f, 0.3581f to 0.4332f, 0.3634f to 0.4275f),
            arrayOf(0.3874f to 0.4256f, 0.3847f to 0.4219f, 0.3794f to 0.4200f, 0.3741f to 0.4200f, 0.3688f to 0.4219f, 0.3661f to 0.4238f, 0.3634f to 0.4275f, 0.3634f to 0.4313f, 0.3661f to 0.4351f, 0.3714f to 0.4369f, 0.3767f to 0.4369f, 0.3821f to 0.4351f, 0.3847f to 0.4313f, 0.3900f to 0.4200f, 0.3874f to 0.4294f, 0.3874f to 0.4351f, 0.3900f to 0.4369f, 0.3927f to 0.4369f, 0.3980f to 0.4351f, 0.4007f to 0.4332f, 0.4060f to 0.4275f),
            arrayOf(0.4140f to 0.4369f, 0.4113f to 0.4351f, 0.4140f to 0.4332f, 0.4167f to 0.4351f, 0.4167f to 0.4369f, 0.4140f to 0.4407f, 0.4087f to 0.4445f),
            arrayOf(0.4779f to 0.4275f, 0.4832f to 0.4219f, 0.4912f to 0.4125f, 0.4938f to 0.4087f, 0.4965f to 0.4031f, 0.4965f to 0.3993f, 0.4938f to 0.3974f, 0.4885f to 0.3993f, 0.4858f to 0.4031f, 0.4832f to 0.4106f, 0.4805f to 0.4238f, 0.4805f to 0.4351f, 0.4832f to 0.4369f, 0.4858f to 0.4369f, 0.4912f to 0.4351f, 0.4938f to 0.4332f, 0.4991f to 0.4275f),
            arrayOf(0.5231f to 0.4256f, 0.5204f to 0.4219f, 0.5151f to 0.4200f, 0.5098f to 0.4200f, 0.5045f to 0.4219f, 0.5018f to 0.4238f, 0.4991f to 0.4275f, 0.4991f to 0.4313f, 0.5018f to 0.4351f, 0.5071f to 0.4369f, 0.5124f to 0.4369f, 0.5178f to 0.4351f, 0.5204f to 0.4313f, 0.5258f to 0.4200f, 0.5231f to 0.4294f, 0.5231f to 0.4351f, 0.5258f to 0.4369f, 0.5284f to 0.4369f, 0.5337f to 0.4351f, 0.5364f to 0.4332f, 0.5417f to 0.4275f),
            arrayOf(0.6162f to 0.4049f, 0.6029f to 0.4369f),
            arrayOf(0.6215f to 0.3974f, 0.6056f to 0.4369f),
            arrayOf(0.6215f to 0.3974f, 0.6136f to 0.4031f, 0.6056f to 0.4068f, 0.6003f to 0.4087f),
            arrayOf(0.6189f to 0.4031f, 0.6082f to 0.4068f, 0.6003f to 0.4087f),
            arrayOf(0.6721f to 0.4049f, 0.6588f to 0.4369f),
            arrayOf(0.6774f to 0.3974f, 0.6615f to 0.4369f),
            arrayOf(0.6774f to 0.3974f, 0.6694f to 0.4031f, 0.6615f to 0.4068f, 0.6561f to 0.4087f),
            arrayOf(0.6748f to 0.4031f, 0.6641f to 0.4068f, 0.6561f to 0.4087f),
            arrayOf(0.7173f to 0.3974f, 0.7147f to 0.3993f, 0.7094f to 0.4219f),
            arrayOf(0.7173f to 0.3993f, 0.7094f to 0.4219f),
            arrayOf(0.7173f to 0.3974f, 0.7200f to 0.3993f, 0.7094f to 0.4219f),
            arrayOf(0.7040f to 0.4332f, 0.7014f to 0.4351f, 0.7040f to 0.4369f, 0.7067f to 0.4351f, 0.7040f to 0.4332f))) pen(sheet, *line)
        picture("demo-tablet-side")
    }
    // endregion

    @Test fun `the whole app changes to English`() {
        val file = File(context.cacheDir, "A Quiet Book.txt").apply { writeText((1..4).joinToString("\n\n") { "Chapter $it\n\n" + List(8) { "The road went on over the hills, and nobody was in a hurry that day. ".repeat(4) }.joinToString("\n\n") }) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        run { app.library.importResults.first() }
        start(dark = false)
        // With the language of the phone, which is Romanian here.
        open { first(hasContentDescription("Setări")).performClick() }
        open { first(hasText("English") and hasClickAction()).performScrollTo().performClick() }
        waitUntil("English") { Texts.english }
        /** Everything on the screen is in English, seen or spoken. */
        fun english(place: String) {
            repeat(4) { compose.mainClock.advanceTimeBy(300); waitABit() }
            val words = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { n ->
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).orEmpty()
            }
            // The last one is said by Android, in the language of the phone here.
            val romanian = words.filter { w -> w != "Română" && w != "Închide foaia" && (w.any { it in "ăâîșțĂÂÎȘȚ„" } || Regex("\\b(carte|pagini|din|citit|pentru|toate|minute pe|Caiet|Gata|Nume)\\b").containsMatchIn(w)) }
            assertTrue("$place: $romanian", romanian.isEmpty() && words.isNotEmpty())
        }
        first(hasText("Reading voice")).assertExists()
        english("settings")
        shot("86-english-settings")
        open { first(hasContentDescription("Back")).performClick() }
        english("home")
        shot("87-english-home")
        for (tab in listOf("tab-plan", "tab-notes", "tab-library")) { open { first(hasTestTag(tab)).performClick() }; english(tab) }
        open { first(hasText("A Quiet Book")).performClick() }
        english("book")
        shot("88-english-book")
        open { first(hasText("Read")).performClick() }
        english("reader")
        open { first(hasContentDescription("Text appearance")).performClick() }
        english("text")
    }

    @Test fun `a chapter is chosen from the list in the player`() {
        fill()
        start(dark = false)
        open { first(hasText("Ascultă")).performClick() }
        compose.waitUntil(20_000) { waitABit(); app.player.now.value != null }
        val before = app.player.now.value!!.chapter
        for (target in listOf(4, 0, 5)) {
            open { first(hasContentDescription("Capitole")).performClick() }
            repeat(6) { compose.mainClock.advanceTimeBy(300); waitABit() }
            val title = run { app.library.open(app.player.now.value!!.bookId)!! }.content.chapters[target].title
            println("CHAPTER $before -> $target '$title' rows " + compose.onAllNodes(hasText(title)).fetchSemanticsNodes().size)
            compose.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToIndex(target)
            compose.onAllNodes(hasText(title) and hasClickAction()).onLast().performClick()
            waitUntil("chapter $target, it is ${app.player.now.value?.chapter}") { app.player.now.value?.chapter == target }
        }
    }

    @Test fun `a question about the book is answered with its places`() {
        fill()
        MockWebServer().use { server ->
            val first = "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Povestitorul își amintește de casa părinților [2]. \"}}\n\n"
            val rest = "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Vremile erau altele [5].\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n"
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(first + rest).build())
            server.start()
            val store = freshSettings()
            run { store.setSecret(Assistant.CLAUDE, "test"); store.update { it.copy(ai = AiService.CLAUDE_KEY, aiModel = "claude-sonnet-5-6") } }
            app.otherAssistant = Assistant(store, app.chatGpt, claude = server.url("/v1").toString())
            start(dark = false)
            open { first(hasText("Citește")).performClick() }
            open { first(hasContentDescription("Întreabă despre carte")).performClick() }
            shot("83-ask")
            open { text("Rezumă capitolul").performClick() }
            open { first(hasText("Povestitorul își amintește", substring = true)).assertExists() }
            shot("84-answer")
            assertTrue("sentence" !in server.takeRequest().body!!.utf8())
            open { first(hasText("[5]", substring = true) and hasClickAction()).performClick() }
            // The answer is still there after going to its place.
            open { first(hasContentDescription("Întreabă despre carte")).performClick() }
            open { text("Pune în caiet").performClick() }
            waitUntil("the answer in the notebook") { run { app.db.ink().notebooks().first() }.any { n -> run { app.db.ink().sheetsOf(n.id) }.any { "Vremile erau altele" in it.ink } } }
        }
    }

    @Test fun `a spoken note shows in the notes and is removed with its recording`() {
        fill()
        val book = ids.values.first()
        File(app.filesDir, "voice-notes").mkdirs()
        app.library.voice.file("a.wav").writeBytes(VoiceNotes.header(0))
        run { app.db.notes().insert(Note(bookId = book, kind = NoteKind.NOTE, chapter = 0, block = 1, start = 0, endBlock = 1, end = 20, quote = "Paragraful 0.", createdAt = 1, audio = "a.wav")) }
        val note = run { app.db.notes().of(book).first() }.first { it.audio == "a.wav" }
        run { app.db.notes().fill(note.id, "Un gând spus", 5); app.db.notes().fill(note.id, "Altceva", 6) }
        assertTrue(run { app.db.notes().of(book).first() }.any { it.text == "Un gând spus" })
        start(dark = false)
        open { first(hasText("Notițe") and hasClickAction()).performClick() }
        open { first(hasText("Ascultă notița")).assertExists() }
        shot("85-spoken")
        run { app.library.deleteNote(note) }
        assertTrue(!app.library.voice.file("a.wav").exists())
    }

    @Test fun `a reference shows its verse and the Bible opens at a verse`() {
        // Made-up verses in the shape of a Bible.
        val chapters = Bible.names.flatMapIndexed { b, name -> List(Bible.chapters[b]) { c -> Chapter("$name ${c + 1}", (1..20).map { v -> Block(BlockKind.PARAGRAPH, "$v Vorba $v din $name ${c + 1} este scrisă aici.", verse = v) }) } }
        val content = BookContent("Biblia", "", Lang.RO, chapters, bible = Bible.chapters.scan(0) { a, n -> a + n }.dropLast(1))
        app.library.dir("biblie").mkdirs()
        File(app.library.dir("biblie"), "content.json").writeText(Json.encodeToString(BookContent.serializer(), content))
        File(app.library.dir("biblie"), "bible.txt").writeText("")
        run { app.db.books().insert(Book(id = "biblie", title = "Biblia", author = "", lang = Lang.RO, format = BookFormat.PDF, fingerprint = "b", hasCover = false, hasText = true, totalChars = 100_000, addedAt = 1)) }
        val file = File(context.cacheDir, "Studiu.txt").apply { writeText("Ioan 3:16 este un verset cunoscut, pe care îl citim aici.\n\n" + "Un paragraf oarecare, fără nicio trimitere în el. ".repeat(20)) }
        app.library.importAll(listOf(Uri.fromFile(file)))
        val study = (run { app.library.importResults.first() } as ImportResult.Done).bookId
        waitUntil("the Bible to be known") { app.library.bibleId.value == "biblie" }
        start(dark = false)
        open { first(hasText("Studiu")).performClick() }
        open { text("Citește").performClick() }
        val line = first(hasText("Ioan 3:16 este un verset", substring = true))
        repeat(5) { waitABit() }
        shot("81-reference")
        line.performTouchInput { click(Offset(40f, 20f)) }
        open { first(hasText("Vorba 16 din Ioan 3", substring = true)).assertExists() }
        open { text("Pune în caiet").performClick() }
        waitUntil("the verse in the notebook") { run { app.db.ink().notebooks().first() }.singleOrNull()?.let { n -> run { app.db.ink().sheetsOf(n.id) }.any { "Vorba 16" in it.ink } } == true }
        line.performTouchInput { click(Offset(40f, 20f)) }
        open { text("Deschide capitolul").performClick() }
        open { first(hasText("16 Vorba 16 din Ioan 3", substring = true)).assertExists() }
        shot("82-bible")
        open { first(hasClickLabel("Alege capitolul")).performClick() }
        open { text("Rut").performClick() }
        open { text("4").performClick() }
        open { text("Tot capitolul").performClick() }
        open { first(hasText("1 Vorba 1 din Rut 4", substring = true)).assertExists() }
        assertTrue(study.isNotEmpty())
    }
}
