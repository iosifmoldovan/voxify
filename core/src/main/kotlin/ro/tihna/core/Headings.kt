package ro.tihna.core

internal object Headings {
    private val chapter = wordRegex(
        "^(capitolul|cap\\.|partea|cartea|chapter|part|book|prolog|prologue|epilog|epilogue|introducere|introduction|prefață|preface|cuvânt înainte|foreword|încheiere|concluzii|conclusion|postfață|afterword)\\b.*",
        ignoreCase = true,
    )
    private val references = Regex(
        "^(bibliografie( selectivă)?|bibliography|references|referințe( bibliografice)?|works cited|index|indice( de nume)?|note( bibliografice)?|notes|endnotes|note de final)$",
        RegexOption.IGNORE_CASE,
    )
    private val contents = Regex("^(cuprins(ul)?|contents|table of contents|tabla de materii|sumar)$", RegexOption.IGNORE_CASE)
    private val imprint = Regex("\\bISBN\\b|©|\\bcopyright\\b|Descrierea CIP|All rights reserved|Toate drepturile", RegexOption.IGNORE_CASE)

    fun isChapter(text: String) = text.length < 90 && chapter.matches(text.trim())
    fun isReferences(text: String) = text.length < 90 && references.matches(clean(text))
    fun isContents(text: String) = text.length < 90 && contents.matches(clean(text))
    fun isImprint(text: String) = imprint.containsMatchIn(text)

    private val number = Regex("^[\\dIVX]+[.)]\\s*")

    private fun clean(text: String) = text.trim().trim('.', ':', ' ').replace(number, "")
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
