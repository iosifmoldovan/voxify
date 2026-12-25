package ro.voxify.core

import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities

/** How pages are written into books. The version for Apple devices has its own copy of this file, for the library of that name there. */
internal fun xhtml(): Document.OutputSettings = Document.OutputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
