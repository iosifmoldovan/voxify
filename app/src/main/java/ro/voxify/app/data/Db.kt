package ro.voxify.app.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID
import ro.voxify.core.Goal
import ro.voxify.core.Lang
import ro.voxify.core.Position

enum class BookFormat { PDF, EPUB, DOCX, TXT, /** A finished recording, with nothing to read. */ AUDIO }

@Entity(tableName = "books")
data class Book(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val lang: Lang,
    val format: BookFormat,
    val fingerprint: String,
    val hasCover: Boolean,
    /** False for scanned PDFs until their text is recognised. */
    val hasText: Boolean,
    val totalChars: Long,
    val doneChars: Long = 0,
    val chapter: Int = 0,
    val block: Int = 0,
    val offset: Int = 0,
    val addedAt: Long,
    val openedAt: Long? = null,
    val finishedAt: Long? = null,
    val goalDeadline: Long? = null,
    val goalMinutes: Int? = null,
    /** Pages of a printed PDF that are pictures and whose text is still to be recognised. */
    @ColumnInfo(defaultValue = "0") val picturePages: Int = 0,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    /** Null for the usual speed. */
    val speed: Float? = null,
) {
    val position get() = Position(chapter, block, offset)
    val progress: Float get() = if (totalChars == 0L) 0f else (doneChars.toFloat() / totalChars).coerceIn(0f, 1f)
    val isFinished get() = finishedAt != null
    val isAudio get() = format == BookFormat.AUDIO
    val isStarted get() = doneChars > 0 || openedAt != null
    val goal: Goal? get() = goalDeadline?.let { Goal.ByDate(LocalDate.ofEpochDay(it)) } ?: goalMinutes?.let { Goal.PerDay(it) }
}

enum class NoteKind { HIGHLIGHT, NOTE, BOOKMARK }
/** How a passage is marked. Stored by its place in this list, so new ones go last. */
enum class MarkStyle { MARKER, UNDERLINE, STRIKE }

@Entity(
    tableName = "notes",
    foreignKeys = [ForeignKey(Book::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")],
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val kind: NoteKind,
    val chapter: Int,
    val block: Int,
    val start: Int,
    val endBlock: Int,
    val end: Int,
    val quote: String,
    val text: String = "",
    val color: Int = 0,
    val createdAt: Long,
    /** The same on every device this note is on. */
    @ColumnInfo(defaultValue = "") val uid: String = UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "0") val style: Int = 0,
    /** Separated by commas. */
    @ColumnInfo(defaultValue = "") val tags: String = "",
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = createdAt,
    /** The recording of a spoken note, on this device only. */
    @ColumnInfo(defaultValue = "") val audio: String = "",
) {
    val position get() = Position(chapter, block, start)
    val mark get() = MarkStyle.entries.getOrElse(style) { MarkStyle.MARKER }
    val tagList get() = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

/** What was written by hand over a printed page. An erased page stays as an empty one, so that other devices learn of it. */
@Entity(tableName = "page_ink", primaryKeys = ["bookId", "page"], foreignKeys = [ForeignKey(Book::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)])
data class PageInk(val bookId: String, val page: Int, val ink: String, /** The handwriting as text, for searching. */ val words: String = "", val updatedAt: Long)

@Entity(tableName = "notebooks", indices = [Index("uid", unique = true)])
data class Notebook(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String = UUID.randomUUID().toString(),
    val title: String,
    /** The fingerprint of the book it belongs to. */
    val book: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "sheets", foreignKeys = [ForeignKey(Notebook::class, ["id"], ["notebookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("notebookId"), Index("uid", unique = true)],
)
data class Sheet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String = UUID.randomUUID().toString(),
    val notebookId: Long,
    val place: Int,
    /** Which [ro.voxify.app.ui.SheetPaper]. */
    val paper: Int = 0,
    val ink: String = "",
    val words: String = "",
    val updatedAt: Long,
)

/** Something deleted here, so that a shared copy does not bring it back. */
@Entity(tableName = "gone")
data class Gone(@PrimaryKey val uid: String, val at: Long)

class SheetInfo(val id: Long, val notebookId: Long, val place: Int, val words: String)
class PageWritten(val bookId: String, val page: Int, val words: String)

@Entity(tableName = "collections")
data class Collection(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "collection_books", primaryKeys = ["collectionId", "bookId"],
    foreignKeys = [
        ForeignKey(Collection::class, ["id"], ["collectionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Book::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("bookId")],
)
data class CollectionBook(val collectionId: Long, val bookId: String)

/** Reading done on one day; kept when a book is deleted so that the streak survives. */
@Entity(tableName = "days", primaryKeys = ["day", "bookId"])
data class DayLog(val day: Long, val bookId: String, val readChars: Long = 0, val heardChars: Long = 0) {
    val total get() = readChars + heardChars
}

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY COALESCE(openedAt, addedAt) DESC") fun all(): Flow<List<Book>>
    @Query("SELECT id FROM books") suspend fun ids(): List<String>
    @Query("SELECT * FROM books WHERE id = :id") suspend fun get(id: String): Book?
    @Query("SELECT * FROM books WHERE fingerprint = :fingerprint LIMIT 1") suspend fun byFingerprint(fingerprint: String): Book?
    @Query("SELECT * FROM books WHERE hasText = 1 AND openedAt IS NOT NULL ORDER BY openedAt DESC LIMIT 1") suspend fun lastOpened(): Book?
    @Insert suspend fun insert(book: Book)
    @Delete suspend fun delete(book: Book)
    @Query("UPDATE books SET chapter = :chapter, block = :block, `offset` = :offset, doneChars = :done, openedAt = :now WHERE id = :id")
    suspend fun move(id: String, chapter: Int, block: Int, offset: Int, done: Long, now: Long)
    @Query("UPDATE books SET totalChars = :total, doneChars = :done WHERE id = :id") suspend fun resize(id: String, total: Long, done: Long)
    @Query("UPDATE books SET hasText = 1, lang = :lang, totalChars = :total, doneChars = :done, chapter = :chapter, block = :block, `offset` = 0 WHERE id = :id")
    suspend fun gainText(id: String, lang: Lang, total: Long, done: Long, chapter: Int, block: Int)
    @Query("UPDATE books SET picturePages = 0, totalChars = :total, doneChars = :done, chapter = :chapter, block = :block, `offset` = :offset WHERE id = :id")
    suspend fun rebuilt(id: String, total: Long, done: Long, chapter: Int, block: Int, offset: Int)
    @Query("UPDATE books SET picturePages = 0 WHERE id = :id") suspend fun picturesRead(id: String)
    @Query("UPDATE books SET `offset` = :offset WHERE id = :id") suspend fun shift(id: String, offset: Int)
    @Query("UPDATE books SET favorite = :favorite WHERE id = :id") suspend fun setFavorite(id: String, favorite: Boolean)
    @Query("UPDATE books SET speed = :speed WHERE id = :id") suspend fun setSpeed(id: String, speed: Float?)
    @Query("UPDATE books SET finishedAt = :at WHERE id = :id") suspend fun finish(id: String, at: Long?)
    @Query("UPDATE books SET title = :title, author = :author, lang = :lang WHERE id = :id") suspend fun describe(id: String, title: String, author: String, lang: Lang)
    @Query("UPDATE books SET goalDeadline = :deadline, goalMinutes = :minutes WHERE id = :id") suspend fun setGoal(id: String, deadline: Long?, minutes: Int?)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY createdAt DESC") fun all(): Flow<List<Note>>
    @Query("SELECT * FROM notes WHERE bookId = :bookId ORDER BY chapter, block, start") fun of(bookId: String): Flow<List<Note>>
    @Insert suspend fun insert(note: Note): Long
    @Update suspend fun update(note: Note)
    @Delete suspend fun delete(note: Note)
    /** Writes down a spoken note, unless somebody has written something there meanwhile. */
    @Query("UPDATE notes SET text = :text, updatedAt = :at WHERE id = :id AND text = ''") suspend fun fill(id: Long, text: String, at: Long)
    @Query("SELECT audio FROM notes WHERE audio != ''") suspend fun recordings(): List<String>
    /** Notes from before they had a name of their own get one that comes out the same on every device. */
    @Query("UPDATE notes SET uid = (SELECT fingerprint FROM books WHERE books.id = notes.bookId) || '-' || createdAt || '-' || start || '-' || end, updatedAt = createdAt WHERE uid = ''")
    suspend fun nameOld()
}

@Dao
interface InkDao {
    @Query("SELECT * FROM page_ink") suspend fun pages(): List<PageInk>
    @Query("SELECT * FROM page_ink WHERE bookId = :bookId") suspend fun pagesOf(bookId: String): List<PageInk>
    @Query("SELECT bookId, page, words FROM page_ink WHERE ink != ''") fun written(): Flow<List<PageWritten>>
    @Query("SELECT * FROM page_ink WHERE bookId = :bookId AND page = :page") suspend fun page(bookId: String, page: Int): PageInk?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(ink: PageInk)
    @Query("UPDATE page_ink SET words = :words WHERE bookId = :bookId AND page = :page AND updatedAt = :of") suspend fun pageWords(bookId: String, page: Int, of: Long, words: String)

    @Query("SELECT * FROM notebooks ORDER BY updatedAt DESC") fun notebooks(): Flow<List<Notebook>>
    @Query("SELECT * FROM notebooks WHERE id = :id") suspend fun notebook(id: Long): Notebook?
    @Query("SELECT * FROM notebooks WHERE uid = :uid") suspend fun notebook(uid: String): Notebook?
    @Insert suspend fun insert(notebook: Notebook): Long
    @Update suspend fun update(notebook: Notebook)
    @Query("UPDATE notebooks SET updatedAt = :at WHERE id = :id") suspend fun touch(id: Long, at: Long)
    @Delete suspend fun delete(notebook: Notebook)

    @Query("SELECT id, notebookId, place, words FROM sheets ORDER BY place, id") fun sheets(): Flow<List<SheetInfo>>
    @Query("SELECT * FROM sheets WHERE notebookId = :notebookId ORDER BY place, id") suspend fun sheetsOf(notebookId: Long): List<Sheet>
    @Query("SELECT * FROM sheets WHERE id = :id") suspend fun sheet(id: Long): Sheet?
    @Query("SELECT * FROM sheets WHERE id = :id") fun watch(id: Long): Flow<Sheet?>
    @Query("SELECT * FROM sheets WHERE uid = :uid") suspend fun sheet(uid: String): Sheet?
    @Insert suspend fun insert(sheet: Sheet): Long
    @Update suspend fun update(sheet: Sheet)
    @Query("UPDATE sheets SET ink = :ink, words = '', updatedAt = :at WHERE id = :id") suspend fun write(id: Long, ink: String, at: Long)
    @Query("UPDATE sheets SET words = :words WHERE id = :id AND updatedAt = :of") suspend fun sheetWords(id: Long, of: Long, words: String)
    @Delete suspend fun delete(sheet: Sheet)

    @Query("SELECT * FROM gone") suspend fun gone(): List<Gone>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(gone: Gone)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY name COLLATE NOCASE") fun all(): Flow<List<Collection>>
    @Query("SELECT * FROM collection_books") fun books(): Flow<List<CollectionBook>>
    @Insert suspend fun insert(collection: Collection): Long
    @Update suspend fun update(collection: Collection)
    @Delete suspend fun delete(collection: Collection)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(book: CollectionBook)
    @Delete suspend fun remove(book: CollectionBook)
}

@Dao
interface DayDao {
    @Query("SELECT * FROM days") fun all(): Flow<List<DayLog>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun begin(log: DayLog)
    @Query("UPDATE days SET readChars = readChars + :read, heardChars = heardChars + :heard WHERE day = :day AND bookId = :bookId")
    suspend fun increase(day: Long, bookId: String, read: Long, heard: Long)

    @Query("UPDATE days SET readChars = MAX(readChars, :read), heardChars = MAX(heardChars, :heard) WHERE day = :day AND bookId = :bookId")
    suspend fun raise(day: Long, bookId: String, read: Long, heard: Long)

    /** Two steps, because SQLite on Android 10 and older has no upsert. */
    @Transaction
    suspend fun add(day: Long, bookId: String, read: Long, heard: Long) {
        begin(DayLog(day, bookId))
        increase(day, bookId, read, heard)
    }
}

@Database(
    entities = [Book::class, Note::class, DayLog::class, Collection::class, CollectionBook::class, PageInk::class, Notebook::class, Sheet::class, Gone::class], version = 4,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4)],
)
abstract class VoxifyDb : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun notes(): NoteDao
    abstract fun days(): DayDao
    abstract fun collections(): CollectionDao
    abstract fun ink(): InkDao
}
