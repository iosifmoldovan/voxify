package ro.voxify.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the reader made, without the books themselves. A book is recognised by the [BackupBook.fingerprint] of its file. */
@Serializable
data class Backup(val app: String, val version: Int, val createdAt: Long, val books: List<BackupBook>) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val APP = "voxify"
        const val VERSION = 1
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
)

@Serializable
data class BackupNote(
    val kind: String, val chapter: Int, val block: Int, val start: Int, val endBlock: Int, val end: Int,
    val quote: String, val text: String = "", val color: Int = 0, val createdAt: Long,
)

@Serializable
data class BackupDay(val day: Long, val read: Long = 0, val heard: Long = 0)
