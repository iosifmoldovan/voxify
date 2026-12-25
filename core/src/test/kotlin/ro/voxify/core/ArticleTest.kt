package ro.voxify.core

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleTest {
    private val long = "Propoziția aceasta este destul de lungă, are virgule, și seamănă cu un paragraf adevărat dintr-un ziar. ".repeat(3)
    private val page = """<html lang="ro-RO"><head><title>Un titlu bun | Ziarul</title><meta property="og:title" content="Un titlu bun | Ziarul"><meta property="og:site_name" content="Ziarul"><meta name="author" content="Ana Pop"></head><body>
        <nav><ul><li><a href="/a">Politică</a></li><li><a href="/b">Sport</a></li></ul></nav>
        <div class="cookie-banner"><p>$long Acceptă modulele cookie.</p></div>
        <main><h1>Un titlu bun</h1><div class="article-body">
          <section><p>Primul & cel dintâi: $long</p><img data-src="/poza.jpg" src="data:image/gif;base64,AA"><p>Al doilea <b>paragraf</b> cu <a href="/x">legătură</a>. $long</p></section>
          <section><h2>Un subtitlu</h2><p>Al treilea. $long</p><ul><li>unu</li><li>doi</li></ul>
          <div class="related-posts"><p>Citește și: $long</p></div><blockquote>Un citat.</blockquote></section>
        </div></main><footer><p>© Ziarul $long</p></footer></body></html>"""

    @Test fun `only the article is kept`() {
        val a = Article.from(page, "https://ziar.ro/stiri/1")!!
        assertEquals("Un titlu bun", a.title); assertEquals("Ana Pop", a.author); assertEquals("ro", a.lang)
        assertEquals(listOf("https://ziar.ro/poza.jpg"), a.images)
        for (wanted in listOf("Primul &amp; cel dintâi", "Al doilea paragraf cu legătură.", "<h2>Un subtitlu</h2>", "<li>unu</li>", "Un citat.")) assertTrue(wanted, wanted in a.html)
        for (other in listOf("cookie", "Citește și", "©", "Sport", "<h1>")) assertFalse(other, other in a.html)
    }

    @Test fun `an article opens like a book`() {
        val a = Article.from(page, "https://ziar.ro/stiri/1")!!
        val picture = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(6000) { it.toByte() }
        val file = File.createTempFile("article", ".epub").apply { deleteOnExit(); writeBytes(a.epub(mapOf(a.images[0] to picture))) }
        val saved = ArrayList<ByteArray>()
        val book = EpubParser(file) { name, bytes -> saved += bytes; name }.parse().content
        assertEquals("Un titlu bun", book.title); assertEquals("Ana Pop, Ziarul", book.author); assertEquals(Lang.RO, book.lang)
        val blocks = book.chapters.flatMap { it.blocks }
        assertTrue(blocks.any { it.text.startsWith("Primul & cel dintâi") })
        assertTrue(blocks.any { it.kind == BlockKind.IMAGE }); assertArrayEquals(picture, saved.single())
        assertArrayEquals(a.epub(emptyMap()), a.epub(emptyMap()))
    }

    @Test fun `a page without an article is not a book`() {
        assertNull(Article.from("<html><body><p>Abonează-te ca să citești.</p></body></html>", "https://ziar.ro/1"))
        assertNotNull(Article.from("<html><body><div><p>$long</p><p>$long</p></div></body></html>", "https://ziar.ro/1"))
    }

    @Test fun `an address is told from a text`() {
        assertEquals("https://a.ro/x?y=1", Article.link("Titlul știrii https://a.ro/x?y=1"))
        assertNull(Article.link("Un text fără adresă."))
        assertNull(Article.link("Un text lung. ".repeat(40) + "https://a.ro"))
    }
}
