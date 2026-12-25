package ro.voxify.app

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.voxify.app.data.Book
import ro.voxify.app.data.BookFormat
import ro.voxify.app.player.PlayButtonReceiver
import ro.voxify.core.Lang

@RunWith(RobolectricTestRunner::class)
@Config(application = VoxifyApp::class, qualifiers = "ro-rRO")
class PlayButtonReceiverTest {
    private val world = World()
    private val books = context.app.db.books()
    private val book = Book("a", "Titlu", "", Lang.RO, BookFormat.TXT, "x", hasCover = false, hasText = true, totalChars = 10, addedAt = 1)

    private fun starts() = PlayButtonReceiver().shouldStartForegroundService(context, Intent())

    @Test fun `the headset starts the service only when there is a book to go on with`() {
        assertFalse(starts())
        world.run { books.insert(book) }
        assertFalse(starts())
        world.run { books.move(book.id, 0, 0, 0, 0, now = 5) }
        assertTrue(starts())
        world.run { books.delete(book) }
        assertFalse(starts())
    }
}
