package ro.voxify.app.data

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import ro.voxify.app.tr
import ro.voxify.core.Article

/** Fetches what is behind an address: an article, made into an EPUB, or a file that is a book already. */
class WebPages {
    class NoArticle : Exception()
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

    /** Puts the book in [folder] and returns its file. */
    suspend fun fetch(url: String, folder: File): File = coroutineScope {
        // Android lets no app fetch pages that are not encrypted.
        val (bytes, type, charset, at) = page(if (url.startsWith("http://") && "://localhost" !in url && "://127." !in url) "https" + url.drop(4) else url)
        if ("pdf" in type || "epub" in type) return@coroutineScope File(folder, name(at.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.')) + if ("pdf" in type) ".pdf" else ".epub").apply { writeBytes(bytes) }
        if ("html" !in type && "xml" !in type) throw NoArticle()
        val declared = charset ?: Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val article = Article.from(String(bytes, runCatching { charset(declared ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)), at) ?: throw NoArticle()
        // An article without one of its pictures is still worth reading.
        val pictures = article.images.take(PICTURES).map { image -> async { image to try { download(image, 4L shl 20).first } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null } } }.awaitAll()
        File(folder, name(article.title) + ".epub").apply { writeBytes(article.epub(pictures.mapNotNull { (a, b) -> b?.let { a to it } }.toMap())) }
    }

    private data class Page(val bytes: ByteArray, val type: String, val charset: String?, val at: String)

    private suspend fun page(url: String): Page = download(url, 60L shl 20).let { (bytes, kind, at) -> Page(bytes, kind.substringBefore(';').lowercase(), kind.substringAfter("charset=", "").trim('"', ' ').ifEmpty { null }, at) }

    private suspend fun download(url: String, most: Long): Triple<ByteArray, String, String> = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36 Voxify").header("Accept-Language", "ro,en;q=0.7").build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val source = r.body.source()
            if (source.request(most + 1)) throw IOException("Too large")
            Triple(source.readByteArray(), r.header("Content-Type").orEmpty(), r.request.url.toString())
        }
    }

    private fun name(title: String) = title.replace(Regex("[^\\p{L}\\p{N} ,_-]+"), " ").replace(Regex(" +"), " ").trim().take(60).trim().ifEmpty { tr("Articol", "Article") }

    private companion object { const val PICTURES = 24 }
}
