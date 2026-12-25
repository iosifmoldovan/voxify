package ro.voxify.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportNote(val chapter: String, val quote: String, val text: String, /** RRGGBB */ val color: String, val label: String, val tags: List<String>)
class ExportBook(val title: String, val author: String, val notes: List<ExportNote>)

/** Highlights and notes as files for other programs. */
object NotesExport {
    fun markdown(books: List<ExportBook>): String = buildString {
        for (book in books) {
            append("# ${book.title}\n\n")
            if (book.author.isNotBlank()) append("*${book.author}*\n\n")
            var chapter: String? = null
            for (n in book.notes) {
                if (n.chapter != chapter) { chapter = n.chapter; append("## ${n.chapter}\n\n") }
                append("> ${n.quote.replace("\n", "\n> ")}\n\n")
                if (n.text.isNotBlank()) append("${n.text}\n\n")
                append("*${n.label}*${n.tags.joinToString("") { " #" + it.replace(' ', '-') }}\n\n")
            }
        }
    }.trim() + "\n"

    /** A Word document with real headings, and quotes marked in the colour they have in the book. */
    fun word(books: List<ExportBook>): ByteArray {
        val body = StringBuilder()
        fun run(text: String, format: String = "") =
            text.split('\n').joinToString("<w:br/>") { "<w:t xml:space=\"preserve\">${escape(it)}</w:t>" }.let { "<w:r><w:rPr>$format</w:rPr>$it</w:r>" }
        fun paragraph(style: String?, content: String, format: String = "") {
            body.append("<w:p><w:pPr>").append(if (style != null) "<w:pStyle w:val=\"$style\"/>" else "").append(format).append("</w:pPr>").append(content).append("</w:p>")
        }
        for (book in books) {
            paragraph("Heading1", run(book.title))
            if (book.author.isNotBlank()) paragraph(null, run(book.author, "<w:i/>"))
            var chapter: String? = null
            for (n in book.notes) {
                if (n.chapter != chapter) { chapter = n.chapter; paragraph("Heading2", run(n.chapter)) }
                paragraph(null, run(n.quote), "<w:pBdr><w:left w:val=\"single\" w:sz=\"24\" w:space=\"8\" w:color=\"${n.color}\"/></w:pBdr><w:spacing w:before=\"160\" w:after=\"60\"/><w:ind w:left=\"200\"/>")
                if (n.text.isNotBlank()) paragraph(null, run(n.text))
                paragraph(null, run((listOf(n.label) + n.tags.map { "#$it" }).joinToString("  "), "<w:color w:val=\"6B6B6B\"/><w:sz w:val=\"18\"/>"))
            }
        }
        val main = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        fun heading(id: String, name: String, level: Int, size: Int) =
            "<w:style w:type=\"paragraph\" w:styleId=\"$id\"><w:name w:val=\"$name\"/><w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"320\" w:after=\"120\"/><w:outlineLvl w:val=\"$level\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"$size\"/></w:rPr></w:style>"
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val files = linkedMapOf(
            "[Content_Types].xml" to "$head<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/></Types>",
            "_rels/.rels" to "$head<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/_rels/document.xml.rels" to "$head<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>",
            "word/styles.xml" to "$head<w:styles xmlns:w=\"$main\"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>${heading("Heading1", "heading 1", 0, 36)}${heading("Heading2", "heading 2", 1, 26)}</w:styles>",
            "word/document.xml" to "$head<w:document xmlns:w=\"$main\"><w:body>$body<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>",
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
        return out.toByteArray()
    }

    private fun escape(text: String) = buildString {
        for (c in text) when {
            c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;")
            c < ' ' && c != '\t' -> append(' ')
            else -> append(c)
        }
    }
}
