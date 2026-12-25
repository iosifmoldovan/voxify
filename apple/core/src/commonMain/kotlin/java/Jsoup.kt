package org.jsoup

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.parser.Parser
import java.io.InputStream

/** The same library, carried over to Kotlin. */
object Jsoup {
    fun parse(html: String): Document = Ksoup.parse(html)
    fun parse(html: String, baseUri: String): Document = Ksoup.parse(html, baseUri)
    fun parse(html: String, baseUri: String, parser: Parser): Document = Ksoup.parse(html, parser, baseUri)
    fun parseBodyFragment(html: String): Document = Ksoup.parseBodyFragment(html)
    fun parse(input: InputStream, charset: String, baseUri: String, parser: Parser): Document = Ksoup.parse(String(input.readBytes(), charset(charset)).removePrefix("\uFEFF"), parser, baseUri)
}
