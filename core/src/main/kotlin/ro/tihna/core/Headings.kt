package ro.tihna.core

internal object Headings {
    private val chapter = wordRegex(
        "^(capitolul|cap\\.|partea|cartea|chapter|part|book|prolog|prologue|epilog|epilogue|introducere|introduction|prefață|preface|cuvânt înainte|foreword|încheiere|concluzii|conclusion|postfață|afterword)\\b.*",
        ignoreCase = true,
    )
    private val references = setOf(
        "bibliografie", "bibliografie selectivă", "bibliography", "references", "referințe", "referințe bibliografice", "works cited",
        "index", "indice", "indice de nume", "note", "note bibliografice", "notes", "endnotes", "note de final",
    )
    private val contents = setOf("cuprins", "cuprinsul", "contents", "table of contents", "tabla de materii", "sumar")
    private val imprint = Regex("\\bISBN\\b|©|\\bcopyright\\b|Descrierea CIP|All rights reserved|Toate drepturile", RegexOption.IGNORE_CASE)

    fun isChapter(text: String) = text.length < 90 && text.trimStart().let { it.isNotEmpty() && it[0] in "cpbeifCPBEIFîÎ" } && chapter.matches(text.trim())
    fun isReferences(text: String) = text.length < 90 && clean(text) in references
    fun isContents(text: String) = text.length < 90 && clean(text) in contents
    fun isImprint(text: String) = imprint.containsMatchIn(text)

    /** Drops the numbering in "IV. Bibliografie" and the full stop or colon after a title. */
    private fun clean(text: String): String {
        val bare = text.trim().trim('.', ':', ' ')
        val number = bare.takeWhile { it.isDigit() || it in "IVX" }.length
        return (if (number in 1 until bare.length && bare[number] in ".)") bare.substring(number + 1).trimStart() else bare).lowercase()
    }
}

/** Books without usable chapters are cut into parts so that navigation still works. */
internal fun splitLongChapters(chapters: List<Chapter>, lang: Lang, limit: Int = 60_000, part: Int = 25_000): List<Chapter> =
    chapters.flatMap { chapter ->
        if (chapter.blocks.sumOf { it.text.length } <= limit) return@flatMap listOf(chapter)
        val pieces = ArrayList<List<Block>>()
        var current = ArrayList<Block>()
        var size = 0
        for (block in chapter.blocks) {
            if (size >= part && block.kind != BlockKind.SCENE_BREAK) {
                pieces += current
                current = ArrayList()
                size = 0
            }
            current += block
            size += block.text.length
        }
        if (current.isNotEmpty()) pieces += current
        val word = if (lang == Lang.RO) "partea" else "part"
        pieces.mapIndexed { i, blocks -> Chapter("${chapter.title} · $word ${i + 1}", blocks) }
    }
