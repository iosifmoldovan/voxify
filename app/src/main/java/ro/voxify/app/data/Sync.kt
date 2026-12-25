package ro.voxify.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ro.voxify.app.tr

/**
 * Keeps notes, notebooks and progress the same on several devices through one file that the reader keeps where all of them
 * reach it, such as Google Drive. The books themselves are not in it.
 */
class Sync(private val context: Context, private val settings: SettingsStore, private val library: Library) {
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem

    /** Starts using [uri]. False when the file belongs to something else. */
    suspend fun use(uri: Uri): Boolean {
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, both) }
        settings.update { it.copy(syncFile = uri.toString(), syncedAt = 0) }
        return now().also { if (!it) settings.update { s -> s.copy(syncFile = null) } }
    }

    suspend fun stop() { _problem.value = null; settings.update { it.copy(syncFile = null) } }

    suspend fun now(): Boolean {
        val uri = settings.now().syncFile?.toUri() ?: return false
        return try {
            val worked = library.share(uri)
            _problem.value = if (worked) null else tr("Fișierul ales nu este al aplicației Voxify.", "The chosen file doesn't belong to Voxify.")
            if (worked) settings.update { it.copy(syncedAt = System.currentTimeMillis()) }
            worked
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _problem.value = tr("Nu am ajuns la fișier. Verifică internetul sau alege-l din nou.", "Couldn't reach the file. Check your internet connection or choose it again.")
            false
        }
    }
}
