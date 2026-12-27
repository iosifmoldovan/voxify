package ro.voxify.app

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import ro.voxify.app.data.Notebook
import ro.voxify.app.data.PageInk
import ro.voxify.app.data.Sheet
import ro.voxify.core.Ink
import ro.voxify.core.InkPoints
import ro.voxify.core.InkStroke
import ro.voxify.core.Pen
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.voxify.app.data.ImportResult
import ro.voxify.app.data.Library
import ro.voxify.app.data.Note
import ro.voxify.app.data.NoteKind
import ro.voxify.app.data.PdfExtractor
import ro.voxify.app.data.PrintedPages
import ro.voxify.app.data.Source
import kotlinx.coroutines.flow.last
import ro.voxify.app.data.VoxifyDb
import ro.voxify.core.Backup
import ro.voxify.core.Lang
import ro.voxify.core.OcrLine
import ro.voxify.core.OcrPage
import ro.voxify.core.PageMatch
import ro.voxify.core.Position
import ro.voxify.core.Sentences
import ro.voxify.core.SkipReason

@RunWith(RobolectricTestRunner::class)
class LibraryTest {
    private val world = World()
    private val pdf = File(javaClass.getResource("/amintiri.pdf")!!.toURI())

    @Test fun `a real pdf becomes chapters without page furniture`() {
        val book = world.book(pdf)
        val open = world.run { world.library.open(book.id)!! }
        val heard = open.content.chapters.indices.flatMap { open.chunks(it) }.joinToString(" ") { it.spoken }
        assertEquals("Amintiri din copilărie", book.title)
        assertEquals("Radu Rosetti", book.author)
        assertEquals(listOf("Capitolul II. Mama", "Capitolul III. Ce știu despre unire"), open.content.chapters.take(2).map { it.title })
        assertTrue("Mama era fiica lui Grigore Ghica" in heard)
        listOf("RADU ROSETTI", "ISBN", "Cuprins", "Vezi documentele familiei", ". . .").forEach { assertFalse(it, it in heard) }
        val skipped = open.content.chapters.flatMap { it.blocks }.mapNotNull { it.skip }.toSet()
        assertTrue(skipped.containsAll(listOf(SkipReason.PAGE_NUMBER, SkipReason.HEADER_FOOTER, SkipReason.TOC, SkipReason.FRONT_MATTER, SkipReason.BIBLIOGRAPHY)))
        assertEquals(Lang.RO, book.lang)
    }

    @Test fun `an old book gets the name on its cover, unless somebody has named it`() {
        val file = File(context.cacheDir, "12-amintiri-din-copilarie-web.pdf").apply { writeBytes(pdf.readBytes()) }
        val book = world.book(file)
        fun again() {
            File(world.library.dir(book.id), "named").delete()
            Library(context, world.db, world.scope)
            waitUntil("the names", 60) { File(world.library.dir(book.id), "named").exists() }
        }
        world.run { world.db.books().describe(book.id, "12-amintiri-din-copilarie-web", "", Lang.RO) }
        again()
        world.run { world.db.books().get(book.id)!! }.let { assertEquals("Amintiri din copilărie", it.title); assertEquals("Radu Rosetti", it.author) }
        world.run { world.db.books().describe(book.id, "Cartea bunicului", "", Lang.RO) }
        again()
        world.run { world.db.books().get(book.id)!! }.let { assertEquals("Cartea bunicului", it.title); assertEquals("Radu Rosetti", it.author) }
    }

    @Test fun `words are found in all books, also after a correction`() {
        val a = world.book(world.text("a.txt", "Capitolul 1\n\nHarul Domnului este nou în fiecare dimineață.\n\nAlt rând despre altceva."))
        val b = world.book(world.text("b.txt", "Capitolul 1\n\nNimic aici.\n\nDoar harul domnului la sfârșit."))
        fun find(query: String) = world.run { world.library.search(ro.voxify.core.ShelfText.wanted(query)!!).last() }
        val hits = find("harul DOMNULUI")
        assertEquals(setOf(a.id, b.id), hits.map { it.book.id }.toSet())
        assertEquals(listOf(1, 1), hits.map { it.all })
        val at = hits.first { it.book.id == b.id }.passages.single().found.at
        world.run { world.library.correct(b.id, at.chapter, at.block, "Doar mila lui la sfârșit.") }
        assertEquals(listOf(a.id), find("harul domnului").map { it.book.id })
        assertEquals(listOf(b.id), find("mila lui").map { it.book.id })
    }

    @Test fun `the same file is not added twice`() {
        val file = world.text("a.txt", "Capitolul 1\n\nA fost odată ca niciodată un împărat care avea trei feciori.\n")
        val first = world.import(file) as ImportResult.Done
        val second = world.import(file) as ImportResult.Done
        assertNull(first.note)
        assertEquals(first.bookId, second.bookId)
        assertTrue(second.note!!.contains("deja"))
    }

    @Test fun `broken files are explained and leave nothing behind`() {
        val result = world.import(File(context.cacheDir, "stricat.epub").apply { writeBytes(ByteArray(4000)) })
        assertTrue(result is ImportResult.Failed)
        assertTrue(world.run { world.library.books.first() }.isEmpty())
        assertTrue(File(context.filesDir, "books").listFiles().orEmpty().isEmpty())
    }

    @Test fun `steps count towards today and jumps do not`() {
        val paragraph = "Aceasta este o propoziție obișnuită, repetată ca să umple cartea. ".repeat(10)
        val book = world.book(world.text("b.txt", List(40) { paragraph }.joinToString("\n\n")))
        world.run {
            world.library.moveTo(book.id, Position(0, 1), Source.EYES)
            world.library.moveTo(book.id, Position(0, 2), Source.EARS)
            world.library.moveTo(book.id, Position(0, 30), Source.EYES)
        }
        val day = world.run { world.library.days.first() }.single()
        assertEquals(LocalDate.now().toEpochDay(), day.day)
        assertEquals(day.readChars, day.heardChars)
        assertTrue(day.readChars in 500..800)
    }

    @Test fun `finishing and correcting what is read aloud`() {
        val book = world.book(world.text("c.txt", "Prima propoziție a cărții este aceasta.\n\nA doua propoziție vine imediat după ea."))
        world.run { world.library.setReadAloud(book.id, mapOf(0 to setOf(0)), false) }
        val open = world.run { world.library.open(book.id)!! }
        assertFalse(open.chunks(0).any { "Prima" in it.spoken })
        assertTrue(open.chunks(0).any { "A doua" in it.spoken })
        world.run { world.library.moveTo(book.id, Position(0, Int.MAX_VALUE), Source.EYES) }
        assertTrue(world.run { world.db.books().get(book.id)!! }.isFinished)
    }

    @Test fun `two corrections at the same time are both kept`() {
        val book = world.book(world.text("d.txt", "Prima propoziție a cărții este aceasta.\n\nA doua propoziție vine imediat după ea."))
        world.run { listOf(0, 1).map { world.scope.async { world.library.setReadAloud(book.id, mapOf(0 to setOf(it)), false) } }.awaitAll() }
        assertTrue(world.run { world.library.open(book.id)!! }.content.chapters[0].blocks.all { it.readAloud == false })
    }

    @Test fun `shared text and the article behind a link become books`() {
        world.library.importText("Un articol: bun?", "Prima propoziție a articolului.\n\nA doua propoziție vine după ea.")
        val done = world.run { world.library.importResults.first() } as ImportResult.Done
        assertEquals("Un articol bun", world.run { world.db.books().get(done.bookId)!! }.title)
        val sentence = "Acesta este un paragraf dintr-un articol, destul de lung, cu virgule și cu diacritice. "
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html; charset=utf-8").body("<html lang=ro><head><title>Știrea zilei</title></head><body><article><h1>Știrea zilei</h1><p>${sentence.repeat(4)}</p><p>${sentence.repeat(4)}</p></article></body></html>").build())
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html").body("<html><body><p>Intră în cont.</p></body></html>").build())
            server.start()
            world.library.importText("Știrea zilei", server.url("/stire").toString())
            val article = world.run { world.library.importResults.first() } as ImportResult.Done
            assertEquals("Știrea zilei", world.run { world.db.books().get(article.bookId)!! }.title)
            world.library.importText(null, server.url("/cont").toString())
            assertTrue(world.run { world.library.importResults.first() } is ImportResult.Failed)
        }
    }

    @Test fun `big endian text is not taken for a binary file`() {
        val file = File(context.cacheDir, "be.txt").apply { writeBytes(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Prima propoziție a cărții este aceasta.".toByteArray(Charsets.UTF_16BE)) }
        assertTrue(world.import(file) is ImportResult.Done)
    }

    @Test fun `a backup brings notes and progress back to a new library, once`() {
        val file = world.text("f.txt", "Prima propoziție a cărții este aceasta.\n\nA doua propoziție vine imediat după ea.")
        val book = world.book(file)
        world.run {
            world.library.addNote(Note(bookId = book.id, kind = NoteKind.NOTE, chapter = 0, block = 0, start = 0, endBlock = 0, end = 5, quote = "Prima", text = "gând", createdAt = 7))
            world.library.moveTo(book.id, Position(0, 1), Source.EYES)
        }
        val copy = Backup.decode(world.run { world.library.backup() }.encode())!!

        val other = World()
        assertEquals(listOf(book.title), other.run { other.library.restore(copy) }.missing)
        val again = other.book(file)
        assertEquals(1, other.run { other.library.restore(copy) }.notes)
        assertEquals(0, other.run { other.library.restore(copy) }.notes)
        assertEquals("gând", other.run { other.library.notes.first() }.single().text)
        assertEquals(Position(0, 1), other.run { other.db.books().get(again.id)!! }.position)
        assertEquals(world.run { world.library.days.first() }.single().readChars, other.run { other.library.days.first() }.single().readChars)
    }

    @Test fun `a scanned book can be listened to once its text is recognised`() {
        PDFBoxResourceLoader.init(context)
        val file = File(context.cacheDir, "scan.pdf")
        PDDocument().use { doc -> repeat(3) { doc.addPage(PDPage()) }; doc.save(file) }
        val scanned = ArrayList<String>()
        val library = Library(context, world.db, world.scope, onScanned = { scanned += it })
        library.importAll(listOf(Uri.fromFile(file)))
        val id = (world.run { library.importResults.first() } as ImportResult.Done).bookId
        assertEquals(listOf(id), scanned)
        world.run { library.moveTo(id, Position(0, 1), Source.EYES, hasText = false) }

        val pages = List(3) { p -> OcrPage(612f, 792f, List(20) { r -> OcrLine("Pagina are aici rândul acesta cu destul text ${"abcdefghijklmnopqrst"[r]}$p.", 70f, 100f + r * 16, 400f, 111f + r * 16) }) }
        assertFalse(world.run { library.addText(id, List(3) { OcrPage(612f, 792f, emptyList()) }) })
        assertTrue(world.run { library.addText(id, pages) })
        val book = world.run { world.db.books().get(id)!! }
        val open = world.run { library.open(id)!! }
        assertTrue(book.hasText)
        assertEquals(open.index.total, book.totalChars)
        assertEquals(1, open.content.chapters[book.chapter].blocks[book.block].page)
        assertTrue(open.chunks(0).isNotEmpty())
        // The pages screen may still save its last page.
        world.run { library.moveTo(id, Position(0, 2), Source.EYES, hasText = false) }
        assertEquals(book.position, world.run { world.db.books().get(id)!! }.position)
    }

    @Test fun `a corrected paragraph keeps its notes and the reading place`() {
        val book = world.book(world.text("h.txt", "Băiatul a plecat pe drnmul lung.\n\nA doua propoziție vine imediat după ea."))
        world.run {
            world.library.addNote(Note(bookId = book.id, kind = NoteKind.HIGHLIGHT, chapter = 0, block = 0, start = 27, endBlock = 0, end = 31, quote = "lung", createdAt = 1))
            world.library.moveTo(book.id, Position(0, 0, 27), Source.EYES)
            world.library.correct(book.id, 0, 0, "Băiatul cel mic a plecat pe drumul lung.")
        }
        val text = world.run { world.library.open(book.id)!! }.content.chapters[0].blocks[0].text
        val note = world.run { world.library.notes.first() }.single()
        assertEquals("lung", text.substring(note.start, note.end))
        assertEquals("lung.", text.substring(world.run { world.db.books().get(book.id)!! }.offset))
    }

    @Test fun `recognised pages join a printed book and nothing loses its place`() {
        val book = world.book(pdf)
        val old = world.run { world.library.open(book.id)!! }.content
        val last = Position(old.chapters.lastIndex, 0)
        val quote = old.chapters.last().blocks[0].text.take(10)
        world.run {
            world.library.addNote(Note(bookId = book.id, kind = NoteKind.HIGHLIGHT, chapter = last.chapter, block = 0, start = 0, endBlock = 0, end = quote.length, quote = quote, createdAt = 1))
            world.library.moveTo(book.id, last, Source.EYES)
        }
        assertFalse(world.run { world.library.addPages(book.id, emptyMap()) })
        val empty = PdfExtractor.read(context, pdf).pages.indexOfFirst { p -> p.lines.sumOf { it.text.length } > 800 }
        val scan = OcrPage(420f, 600f, List(20) { r -> OcrLine("Rândul scanat ${"abcdefghijklmnopqrst"[r]} merge și el mai departe până la capăt.", 50f, 100f + r * 16, 350f, 113f + r * 16) })
        assertTrue(world.run { world.library.addPages(book.id, mapOf(empty to scan)) })
        val now = world.run { world.db.books().get(book.id)!! }
        val open = world.run { world.library.open(book.id)!! }
        assertTrue(open.content.chapters.flatMap { it.blocks }.any { "Rândul scanat" in it.text })
        val note = world.run { world.library.notes.first() }.single()
        assertEquals(quote, open.content.chapters[note.chapter].blocks[note.block].text.substring(note.start, note.end))
        assertEquals(note.position, now.position)
        assertEquals(open.index.total, now.totalChars)
    }

    @Test fun `spoken sentences are found on the printed page`() {
        val book = world.book(pdf)
        val content = world.run { world.library.open(book.id)!! }.content
        val printed = PrintedPages(context, world.library.source(book), world.library.recognised(book.id))
        val sentences = content.chapters.flatMap { it.blocks }.filter { it.isSpoken && it.text.length > 60 }.take(30).flatMap { b -> Sentences.split(b.text).map { b to it } }
        val found = sentences.count { (b, s) -> world.run { PageMatch.locate(b.page!!, b.text, s.first, s.last + 1, printed::text) }.isNotEmpty() }
        assertTrue("$found of ${sentences.size}", found >= sentences.size * 0.95)
        world.run { printed.close() }
    }

    @Test fun `a library from the first version keeps its books`() {
        val name = "old.db"
        context.deleteDatabase(name)
        val schema = Json.parseToJsonElement(File("schemas/ro.voxify.app.data.VoxifyDb/1.json").readText()).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile!!.mkdirs() }, null).use { db ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                db.execSQL(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach { db.execSQL(it.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL("INSERT INTO books (id, title, author, lang, format, fingerprint, hasCover, hasText, totalChars, doneChars, chapter, block, `offset`, addedAt) VALUES ('a', 'Titlu', '', 'RO', 'PDF', 'f', 0, 1, 10, 5, 0, 1, 2, 3)")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, VoxifyDb::class.java, name).build()
        val book = world.run { db.books().get("a")!! }
        assertEquals(Position(0, 1, 2), book.position)
        assertFalse(book.favorite)
        assertNull(book.speed)
        db.close()
    }

    @Test fun `own pronunciations are heard as soon as they change`() {
        var words = emptyMap<String, String>()
        val book = world.book(world.text("g.txt", "Spurgeon a predicat la Londra în fața multor oameni."))
        val library = Library(context, world.db, world.scope, { words })
        assertTrue("Spurgeon" in world.run { library.open(book.id)!! }.chunks(0)[0].spoken)
        words = mapOf("Spurgeon" to "Spărgin")
        world.run { library.respell() }
        assertTrue("Spărgin" in world.run { library.open(book.id)!! }.chunks(0)[0].spoken)
    }

    @Test fun `a new book goes to its category, even after the category was renamed`() {
        val story = List(8) { "– Vii cu mine? întrebă el pe drumul $it.\n\n– Vin, zise băiatul, dar numai până la râu.\n\nFemeia oftă și închise ușa, iar afară începuse să plouă peste sat." }.joinToString("\n\n")
        val store = freshSettings()
        world.run { store.update { it.copy(topics = emptyMap()) } }
        val library = Library(context, world.db, world.scope, settings = store)
        fun added(name: String, text: String): String = world.run {
            library.importAll(listOf(android.net.Uri.fromFile(world.text(name, text))))
            (library.importResults.first() as ImportResult.Done).bookId
        }
        fun categoryOf(id: String) = world.run { val c = library.collectionBooks.first().firstOrNull { it.bookId == id }?.collectionId; library.collections.first().firstOrNull { it.id == c } }
        val first = added("povestea.txt", story)
        val novels = categoryOf(first)!!
        assertEquals("Romane și povestiri", novels.name)
        world.run { library.rename(novels, "Beletristică") }
        assertEquals(novels.id, categoryOf(added("alta.txt", story.replace("râu", "pod")))!!.id)
        // Moved by hand, it stays where it was put.
        world.run { val own = library.collection("De seară"); library.moveToCategory(listOf(first), own); library.placeAll() }
        assertEquals("De seară", categoryOf(first)!!.name)
        // A text that says nothing about itself is left for the reader.
        assertNull(categoryOf(added("nota.txt", "Lista de cumpărături pentru sâmbătă, cu pâine, lapte și mere.")))
    }

    @Test fun `favorites, speed and collections come back with a backup`() {
        val file = world.text("i.txt", "Prima propoziție a cărții este aceasta.")
        val book = world.book(file)
        world.run {
            world.library.setFavorite(book.id, true)
            world.library.setSpeed(book.id, 1.25f)
            world.library.setInCollection(world.library.collection("Teologie"), book.id, true)
        }
        assertEquals(world.run { world.library.collection(" teologie ") }, world.run { world.library.collections.first() }.single().id)
        val copy = world.run { world.library.backup() }
        val other = World()
        val again = other.book(file)
        repeat(2) { other.run { other.library.restore(copy) } }
        val restored = other.run { other.db.books().get(again.id)!! }
        assertTrue(restored.favorite)
        assertEquals(1.25f, restored.speed)
        assertEquals("Teologie", other.run { other.library.collections.first() }.single().name)
        assertEquals(again.id, other.run { other.library.collectionBooks.first() }.single().bookId)
        other.run { other.library.delete(again) }
        assertTrue(other.run { other.library.collectionBooks.first() }.isEmpty())
    }

    @Test fun `folders left by an interrupted import are removed at the next start`() {
        val book = world.book(world.text("e.txt", "O carte care rămâne în bibliotecă și după repornire."))
        val leftover = world.library.dir("intrerupta").apply { mkdirs() }
        File(leftover, "source").writeText("copie")
        Library(context, world.db, world.scope)
        waitUntil("the clean-up") { !leftover.exists() }
        assertTrue(world.library.source(book).exists())
    }

    @Test fun `two devices share one file`() {
        val text = "Prima propoziție a cărții este aceasta.\n\nA doua propoziție vine imediat după ea."
        val meeting = Uri.fromFile(File(context.cacheDir, "sync.json").apply { writeText("") })
        val phone = World(); val tablet = World()
        val a = phone.book(phone.text("s.txt", text)); val b = tablet.book(tablet.text("s.txt", text))
        fun note(id: String, quote: String) = Note(bookId = id, kind = NoteKind.HIGHLIGHT, chapter = 0, block = 0, start = 0, endBlock = 0, end = 5, quote = quote, createdAt = System.currentTimeMillis())
        fun World.meet() = assertTrue(run { library.share(meeting) })
        fun World.quotes() = run { library.notes.first() }.map { it.quote }.toSet()
        fun stroke() = InkStroke(pen = Pen.PEN, color = 1, width = 3f, points = InkPoints(floatArrayOf(1f, 1f, 0.5f, 9f, 9f, 0.5f)))
        val book = phone.run { phone.db.ink().insert(Notebook(title = "Schițe", createdAt = 5, updatedAt = 5)) }
        phone.run {
            phone.library.addNote(note(a.id, "telefon"))
            phone.db.ink().insert(Sheet(notebookId = book, place = 0, ink = Ink.encode(listOf(stroke())), updatedAt = 5))
            phone.db.ink().put(PageInk(a.id, 3, Ink.encode(listOf(stroke())), "cuvinte", 5))
        }
        tablet.run { tablet.library.addNote(note(b.id, "tableta")) }
        phone.meet(); tablet.meet(); phone.meet()
        assertEquals(setOf("telefon", "tableta"), phone.quotes())
        assertEquals(phone.quotes(), tablet.quotes())
        assertEquals("cuvinte", tablet.run { tablet.db.ink().page(b.id, 3) }!!.words)
        val copy = tablet.run { tablet.db.ink().notebooks().first() }.single()
        assertEquals(1, Ink.decode(tablet.run { tablet.db.ink().sheetsOf(copy.id) }.single().ink)!!.size)

        // What one deletes or changes, the other does too, and nothing comes back.
        Thread.sleep(5)
        tablet.run { tablet.library.deleteNote(tablet.library.notes.first().first { it.quote == "telefon" }); tablet.library.updateNote(tablet.library.notes.first().single().copy(text = "schimbat")) }
        tablet.meet(); phone.meet(); tablet.meet()
        assertEquals(setOf("tableta"), phone.quotes())
        assertEquals("schimbat", phone.run { phone.library.notes.first() }.single().text)
        assertEquals(setOf("tableta"), tablet.quotes())
        // A file of something else is left alone.
        val other = File(context.cacheDir, "alt.json").apply { writeText("{\"a\":1}") }
        assertFalse(phone.run { phone.library.share(Uri.fromFile(other)) })
        assertEquals("{\"a\":1}", other.readText())
    }
}
