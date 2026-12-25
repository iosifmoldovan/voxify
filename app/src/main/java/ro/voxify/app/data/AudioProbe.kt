package ro.voxify.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

class AudioTags(
    val title: String? = null, val album: String? = null, val author: String? = null,
    val disc: Int = 0, val track: Int = 0, val durationMs: Long = 0, val cover: ByteArray? = null,
)

/** What a recording says about itself. */
fun interface AudioProbe {
    fun read(uri: Uri): AudioTags
}

class PhoneAudioProbe(private val context: Context) : AudioProbe {
    override fun read(uri: Uri): AudioTags {
        val media = MediaMetadataRetriever()
        try {
            media.setDataSource(context, uri)
            fun text(key: Int) = media.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            // "3/20" is the third of twenty.
            fun number(key: Int) = text(key)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            return AudioTags(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE), album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                author = text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: text(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
                disc = number(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER), track = number(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                durationMs = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0, cover = media.embeddedPicture,
            )
        } catch (_: RuntimeException) {
            return AudioTags()
        } finally {
            runCatching { media.release() }
        }
    }
}
