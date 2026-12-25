package ro.voxify.core

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkTest {
    private fun points(vararg at: Pair<Float, Float>) = InkPoints(at.flatMap { listOf(it.first, it.second, 0.5f) }.toFloatArray())
    private fun stroke(vararg at: Pair<Float, Float>, pen: Pen = Pen.PEN) = InkStroke(pen = pen, color = -1, width = 4f, points = points(*at))
    private fun line(ax: Float, ay: Float, bx: Float, by: Float, n: Int = 20) = (0..n).map { ax + (bx - ax) * it / n to ay + (by - ay) * it / n }
    private fun shaky(all: List<Pair<Float, Float>>) = points(*all.mapIndexed { i, (x, y) -> x + (i % 3 - 1) * 1.5f to y + (i % 2) * 1.5f }.toTypedArray())

    @Test fun `ink survives being saved`() {
        val items = listOf(
            InkStroke("a", Pen.PEN, 0xFF112233.toInt(), 3.5f, InkPoints(floatArrayOf(0f, 0f, 0f, 1000f, 1414.2f, 1f, -5.5f, 3f, 0.2f))),
            InkText("b", 10f, 20f, 300f, 40f, "Șir \"citat\"", -1, quote = true, link = BookLink("f", Position(1, 2, 3), "T")),
            InkPicture("c", 1f, 2f, 3f, 4f, "x.jpg"),
        )
        val back = Ink.decode(Ink.encode(items))!!
        assertEquals(items.drop(1), back.drop(1))
        val (before, after) = (items[0] as InkStroke) to (back[0] as InkStroke)
        before.points.raw.zip(after.points.raw.toList()).forEach { (a, b) -> assertEquals(a, b, 0.06f) }
        assertEquals(emptyList<InkItem>(), Ink.decode(""))
        assertNull(Ink.decode("""{"items":[{"type":"stroke","id":"a","pen":"PEN","color":1,"width":1.0,"points":"/w"}]}"""))
        assertNull(Ink.decode("nonsense"))
    }

    @Test fun `a full page of writing stays small`() {
        val page = List(600) { s -> InkStroke(pen = Pen.PEN, color = 1, width = 3f, points = Ink.tidy(InkPoints(FloatArray(120 * 3) { i -> val t = i / 3; when (i % 3) { 0 -> s % 30 * 32f + t * 0.25f; 1 -> s / 30 * 60f + 12 * sin(t / 9f); else -> 0.5f } }))) }
        assertTrue(Ink.encode(page).length < 200_000)
    }

    @Test fun `the eraser takes a stroke or a part of it`() {
        val items = listOf(stroke(*line(0f, 0f, 100f, 0f).toTypedArray()), stroke(0f to 50f, 100f to 50f))
        assertEquals(1, Ink.eraseWhole(items, 50f, 1f, 5f).size)
        val left = Ink.erasePart(items, 50f, 51f, 8f)
        assertEquals(3, left.size)
        val pieces = left.drop(1).map { it.bounds }
        assertTrue(pieces[0].right < 48f && pieces[1].left > 52f)
        assertTrue(Ink.erasePart(items, 50f, 200f, 5f) === items)
    }

    @Test fun `a loop takes in what is mostly inside it`() {
        val inside = stroke(*line(10f, 10f, 50f, 10f).toTypedArray())
        val outside = stroke(200f to 10f, 300f to 10f)
        val text = InkText(x = 10f, y = 30f, w = 40f, h = 10f, text = "a", color = 1)
        assertEquals(setOf(inside.id, text.id), Ink.inside(listOf(inside, outside, text), listOf(0f to 0f, 100f to 0f, 100f to 100f, 0f to 100f)))
    }

    @Test fun `drawn shapes come out straight`() {
        assertEquals(2, InkShape.straighten(shaky(line(0f, 0f, 300f, 40f)))!!.size)
        val box = InkShape.straighten(shaky(line(0f, 0f, 200f, 0f) + line(200f, 0f, 200f, 120f) + line(200f, 120f, 0f, 120f) + line(0f, 120f, 0f, 4f)))!!
        assertEquals(5, box.size)
        assertEquals(box.y(0), box.y(1), 0f)
        assertEquals(4, InkShape.straighten(shaky(line(0f, 200f, 100f, 0f) + line(100f, 0f, 200f, 200f) + line(200f, 200f, 5f, 200f)))!!.size)
        assertEquals(49, InkShape.straighten(shaky((0..60).map { val a = it * 2 * PI.toFloat() / 60; 200 + 100 * cos(a) to 200 + 70 * sin(a) }))!!.size)
        assertNull(InkShape.straighten(points(*(0..80).map { it * 3f to 40 * sin(it / 4f) }.toTypedArray())))
    }

    @Test fun `the ruler is level when nearly level`() {
        assertEquals(10f, InkShape.ruled(0f, 10f, 200f, 14f).y(1), 0.01f)
        assertEquals(60f, InkShape.ruled(0f, 10f, 200f, 60f).y(1), 0.5f)
    }

    @Test fun `an outline is as thick as the pen was pressed`() {
        val o = InkShape.outline(InkPoints(floatArrayOf(0f, 0f, 0f, 100f, 0f, 1f)), 10f)
        assertEquals(8, o.edge.size)
        assertEquals(3.5f, o.edge[7] - o.edge[1], 0.01f)
        assertEquals(13f, o.edge[5] - o.edge[3], 0.01f)
        assertEquals(6, o.dots.size)
        assertEquals(3, InkShape.outline(points(5f to 5f), 4f).dots.size)
    }

    @Test fun `undo goes back and redo comes again`() {
        val h = InkHistory(emptyList())
        val a = stroke(0f to 0f, 1f to 1f); val b = stroke(2f to 2f, 3f to 3f)
        assertTrue(h.put(listOf(a))); assertTrue(h.put(listOf(a, b))); assertFalse(h.put(listOf(a, b)))
        assertEquals(listOf(a), h.undo()); assertEquals(emptyList<InkItem>(), h.undo()); assertFalse(h.canUndo)
        assertEquals(listOf(a), h.redo())
        h.put(listOf(b)); assertFalse(h.canRedo)
    }

    @Test fun `handwriting is read line by line`() {
        fun letter(x: Float, y: Float) = stroke(x to y, x + 10 to y + 30, x + 20 to y)
        val dot = stroke(45f to 92f, 46f to 93f)
        val written = listOf(letter(0f, 100f), letter(40f, 102f), letter(0f, 160f), letter(40f, 158f), dot)
        val lines = InkLines.of(written.reversed())
        assertEquals(listOf(3, 2), lines.map { it.size })
        assertTrue(dot in lines[0])
        assertEquals(0f, lines[1][0].points.x(0), 0f)
    }

    @Test fun `margins are found and nothing is cut`() {
        val w = 100; val h = 140
        val pixels = IntArray(w * h) { i -> val x = i % w; val y = i / w; if (x in 20..79 && y in 14..125 && (x + y) % 3 == 0) 0xFF202020.toInt() else 0xFFF4F0E4.toInt() }
        val content = Margins.content(pixels, w, h)!!
        assertEquals(0.2f, content.left, 0.02f); assertEquals(0.8f, content.right, 0.02f)
        val common = Margins.common((List(10) { content } + Crop()).withIndex().associate { it.index to it.value })
        assertEquals(0.18f, common.of(3).left, 0.02f)
        assertEquals(Crop(), Margins.of(common, 2, Crop()))
        assertNull(Margins.content(IntArray(w * h) { -1 }, w, h))
        assertEquals(Trim(), Margins.common(emptyMap()))
    }

    /** As in a book made for printing: the white for the binding is right on one page and left on the next. */
    @Test fun `facing pages have as much white on the left as on the right`() {
        val left = Crop(0.10f, 0.1f, 0.82f, 0.9f); val right = Crop(0.18f, 0.1f, 0.90f, 0.9f)
        val trim = Margins.common((1..16).associateWith { if (it % 2 == 0) left else right })
        for ((page, content) in listOf(4 to left, 5 to right, 6 to left.copy(left = 0.07f, right = 0.85f), 7 to right.copy(left = 0.3f))) {
            val crop = Margins.of(trim, page, content)
            val body = if (page % 2 == 0) left else right
            assertEquals("Page $page", body.left - crop.left, crop.right - body.right, 0.001f)
            assertTrue(crop.left <= content.left && crop.right >= content.right)
        }
        assertEquals(trim.even.width, trim.odd.width, 0.001f)
    }

    @Test fun `a word document can be opened`() {
        val note = ExportNote("Capitolul <1>", "Vremea & \"locul\"\nal doilea rând", "o notă", "F2BC4B", "Idee", listOf("de citat"))
        val zip = ZipInputStream(ByteArrayInputStream(NotesExport.word(listOf(ExportBook("Carte", "Autor", listOf(note))))))
        val names = ArrayList<String>()
        while (true) {
            val entry = zip.nextEntry ?: break
            names += entry.name
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(zip.readBytes()))
            if (entry.name == "word/document.xml") assertTrue(document.documentElement.textContent.contains("Vremea & \"locul\""))
        }
        assertEquals(5, names.size)
        assertTrue(NotesExport.markdown(listOf(ExportBook("Carte", "", listOf(note)))).contains("> al doilea rând\n\no notă\n\n*Idee* #de-citat"))
    }

    @Test fun `a touch on a printed page finds the word`() {
        val page = PdfPage(400f, 600f, listOf(PdfLine("Antet 12", 40f, 120f, 30f, 10f), PdfLine("Da. A venit toam-", 40f, 210f, 100f, 12f), PdfLine("na peste sat.", 40f, 170f, 116f, 12f), PdfLine("Da. A plecat iarna.", 40f, 230f, 140f, 12f)))
        val text = PageText(page)
        val content = BookContent("", "", Lang.RO, listOf(Chapter("", listOf(Block(BlockKind.PARAGRAPH, "Da. A venit toamna peste sat.", 0), Block(BlockKind.PARAGRAPH, "Da. A plecat iarna.", 0)))))
        val words = FindingTest().now { PageMatch.words(content, 0) { if (it == 0) text else null } }!!
        val at = words.at(45f / 400, 114f / 600)!!
        assertEquals("toamna", content.chapters[0].blocks[at.block].text.let { t -> Words.around(t, at.offset).let { (a, b) -> t.substring(a, b) } })
        assertEquals(Position(0, 1, 0), words.at(42f / 400, 137f / 600))
        assertNull(words.at(0.5f, 0.95f))
        assertNull(words.at(110f / 400, 28f / 600))
        assertNotNull(words.at(0.9f, 137f / 600))
    }

    @Test fun `a word is whole`() {
        val t = "Într-o zi, zise: „mergi!”"
        fun word(at: Int) = Words.around(t, at).let { (a, b) -> t.substring(a, b) }
        assertEquals("Într-o", word(2)); assertEquals("zi", word(9)); assertEquals("mergi", word(20)); assertEquals("”", t.last().toString().also { word(t.length + 5) })
    }

    @Test fun `books that are not here stay in the shared file`() {
        fun file(vararg names: String) = Backup(Backup.APP, 2, 0, names.map { BackupBook(it, it) })
        assertEquals(listOf("a", "b", "c"), file("a", "b").keeping(file("b", "c")).books.map { it.fingerprint })
    }
}
