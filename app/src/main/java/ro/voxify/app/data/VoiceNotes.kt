package ro.voxify.app.data

import android.content.Context
import java.io.File

/** The recordings of notes that were spoken in older versions of the app. They can still be heard, until their note is deleted. */
class VoiceNotes(private val context: Context) {
    private val folder get() = File(context.filesDir, "voice-notes")
    fun file(name: String) = File(folder, name.substringAfterLast('/').ifBlank { "none" })

    /** Removes the recordings of notes that are gone, such as those of a deleted book. */
    fun keepOnly(names: Set<String>) { folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() } }
}
