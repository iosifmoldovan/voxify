package ro.voxify.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the reader made, without the books themselves. A book is recognised by the [BackupBook.fingerprint] of its file. */
@Serializable
data class Backup(
    val app: String, val version: Int, val createdAt: Long, val books: List<BackupBook>,
    val notebooks: List<BackupNotebook> = emptyList(),
    /** What was deleted, so that another device does not bring it back. */
    val gone: List<BackupGone> = emptyList(),
    /** The pictures on the sheets, by file name, in Base64. */
    val pictures: Map<String, String> = emptyMap(),
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    /** This device may not have every book; what [other] knows about the rest is kept. */
    fun keeping(other: Backup): Backup {
        val mine = books.map { it.fingerprint }.toSet()
        return copy(books = books + other.books.filter { it.fingerprint !in mine })
    }

    companion object {
        const val APP = "voxify"
        const val VERSION = 2
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Null when [text] is not a backup that this version understands. */
        fun decode(text: String): Backup? = try {
            json.decodeFromString(serializer(), text).takeIf { it.app == APP && it.version <= VERSION }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@Serializable
data class BackupBook(
    val fingerprint: String,
    val title: String,
    val author: String = "",
    val position: Position = Position(),
    val openedAt: Long? = null,
    val finishedAt: Long? = null,
    /** A position in a scanned book is a page, not a paragraph. */
    val hasText: Boolean = true,
    val goalDeadline: Long? = null,
    val goalMinutes: Int? = null,
    val favorite: Boolean = false,
    val speed: Float? = null,
    val collections: List<String> = emptyList(),
    val notes: List<BackupNote> = emptyList(),
    val days: List<BackupDay> = emptyList(),
    val ink: List<BackupPageInk> = emptyList(),
)

@Serializable
data class BackupNote(
    val kind: String, val chapter: Int, val block: Int, val start: Int, val endBlock: Int, val end: Int,
    val quote: String, val text: String = "", val color: Int = 0, val createdAt: Long,
    val uid: String = "", val style: Int = 0, val tags: String = "", val updatedAt: Long = 0,
)

/** What was written by hand on a page of a book. */
@Serializable
data class BackupPageInk(val page: Int, val ink: String, val words: String = "", val updatedAt: Long)

@Serializable
data class BackupNotebook(val uid: String, val title: String, val book: String? = null, val createdAt: Long, val updatedAt: Long, val sheets: List<BackupSheet> = emptyList())

@Serializable
data class BackupSheet(val uid: String, val place: Int, val paper: Int = 0, val ink: String = "", val words: String = "", val updatedAt: Long)

@Serializable
data class BackupGone(val uid: String, val at: Long)

@Serializable
data class BackupDay(val day: Long, val read: Long = 0, val heard: Long = 0)
