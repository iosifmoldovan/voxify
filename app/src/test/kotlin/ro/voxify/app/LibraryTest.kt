package ro.voxify.app

import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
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
import ro.voxify.app.data.Source
import ro.voxify.core.Backup
import ro.voxify.core.Lang
import ro.voxify.core.Position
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

    @Test fun `shared text becomes a book and a lone link does not`() {
        world.library.importText("Un articol: bun?", "Prima propoziție a articolului.\n\nA doua propoziție vine după ea.")
        val done = world.run { world.library.importResults.first() } as ImportResult.Done
        assertEquals("Un articol bun", world.run { world.db.books().get(done.bookId)!! }.title)
        world.library.importText(null, "https://exemplu.ro/articol")
        assertTrue(world.run { world.library.importResults.first() } is ImportResult.Failed)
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

    @Test fun `folders left by an interrupted import are removed at the next start`() {
        val book = world.book(world.text("e.txt", "O carte care rămâne în bibliotecă și după repornire."))
        val leftover = world.library.dir("intrerupta").apply { mkdirs() }
        File(leftover, "source").writeText("copie")
        Library(context, world.db, world.scope)
        waitUntil("the clean-up") { !leftover.exists() }
        assertTrue(world.library.source(book).exists())
    }
}
