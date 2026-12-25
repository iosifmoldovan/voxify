package ro.voxify.core

import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Entities
import com.fleeksoft.ksoup.nodes.TextNode

internal fun xhtml(): Document.OutputSettings = Document.OutputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)

// Functions here, but read like properties in Java.
internal val TextNode.wholeText: String get() = getWholeText()
internal val Element.isBlock: Boolean get() = isBlock()
