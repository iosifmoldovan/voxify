package ro.voxify.core

internal object Headings {
    private val named = setOf(
        "prolog", "prologue", "epilog", "epilogue", "introducere", "introduction", "prefață", "preface", "foreword", "încheiere", "concluzii", "conclusion",
        "postfață", "afterword",
    )
    private val numbered = setOf("capitolul", "chapter")
    /** Everyday words as well, so they only count with a number: "Partea a doua", but not "Partea cea mai grea". */
    private val numberedOnly = setOf("partea", "cartea", "part", "book", "cap")
    private val numberWords = setOf(
        "a", "al", "și", "întâi", "întîi", "întâia", "unu", "una", "doi", "două", "doilea", "doua", "trei", "treilea", "treia", "patru", "patrulea", "patra", "cinci", "cincilea",
        "cincea", "șase", "șaselea", "șasea", "șapte", "șaptelea", "șaptea", "opt", "optulea", "opta", "nouă", "nouălea", "noua", "zece", "zecelea", "zecea",
        "the", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "twenty", "thirty", "forty", "fifty",
        "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
    )
    private val references = setOf(
        "bibliografie", "bibliografie selectivă", "bibliography", "references", "referințe", "referințe bibliografice", "works cited",
        "index", "indice", "indice de nume", "note", "note bibliografice", "notes", "endnotes", "note de final",
    )
    private val contents = setOf("cuprins", "cuprinsul", "contents", "table of contents", "tabla de materii", "sumar")

    fun isChapter(text: String): Boolean {
        val line = text.trim()
        if (line.length !in 3..89 || '\n' in line || !line[0].isLetter()) return false
        val first = wordAt(line, 0)
        if (first in named) return true
        val next = wordAt(line, line.length.coerceAtMost(first.length + line.drop(first.length).indexOfFirst { it.isLetterOrDigit() }.coerceAtLeast(0)))
        return when (first) {
            "cuvânt", "cuvînt" -> next == "înainte"
            in numbered -> isNumber(next) || line.substring(first.length).trimStart().firstOrNull()?.isLowerCase() != true
            in numberedOnly -> isNumber(next) && next != "the"
            else -> false
        }
    }

    /** "Capitolul 2", "PARTEA A DOUA", "Epilog", "IV.": a title that goes on may follow on the next line. */
    fun isLabel(text: String): Boolean {
        val words = text.trim().lowercase().split(' ', '-').map { it.trim('.', ':') }.filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        return if (words.size == 1) words[0] in named || number(text) != null else isChapter(text) && (words.drop(1).all(::isNumber) || words == listOf("cuvânt", "înainte"))
    }

    /** The number a title opens with: "3", "IV.", "2. Drumul"; with [loose] also "2 Drumul". */
    fun number(text: String, loose: Boolean = false): Int? {
        val line = text.trim()
        val end = line.indexOfFirst { !it.isLetterOrDigit() }.let { if (it < 0) line.length else it }
        val number = if (end in 1..3 && line.take(end).all { it.isDigit() }) line.take(end).toInt() else numeral(line.take(end)) ?: return null
        val rest = line.substring(end)
        val titled = rest.isEmpty() || rest[0] in ".)" && !rest.trimStart('.', ')').firstOrNull().let { it?.isDigit() == true } || loose && rest[0] == ' ' && line[0].isDigit()
        return number.takeIf { titled && line.length < 90 && line.last() !in ",;" }
    }

    private fun wordAt(text: String, from: Int): String {
        var to = from
        while (to < text.length && text[to].isLetterOrDigit()) to++
        return text.substring(from, to).lowercase()
    }

    private fun isNumber(word: String) =
        word.isNotEmpty() && (word.all { it.isDigit() } || word in numberWords || Numbers.roman(word.uppercase()) != null ||
            word.endsWith("sprezece") || word.endsWith("sprezecelea") || word.endsWith("sprezecea") || word.endsWith("zeci") || word.endsWith("teen"))

    fun isReferences(text: String) = text.length < 90 && clean(text) in references
    fun isContents(text: String) = text.length < 90 && clean(text) in contents

    /** A page of prose may mention a copyright; an imprint is short or says several of these things. */
    fun isImprint(text: String): Boolean {
        val lower = text.lowercase()
        val marks = imprint.count { it in lower }
        return marks >= 2 || marks == 1 && text.length < 1500
    }

    private val imprint = listOf("isbn", "©", "copyright (c)", "copyright by", "descrierea cip", "all rights reserved", "toate drepturile")

    /** Drops the numbering in "IV. Bibliografie" and the full stop or colon after a title. */
    private fun clean(text: String): String {
        val bare = text.trim().trim('.', ':', ' ')
        val number = bare.takeWhile { it.isDigit() || it in "IVX" }.length
        return (if (number in 1 until bare.length && bare[number] in ".)") bare.substring(number + 1).trimStart() else bare).lowercase()
    }
}

/**
 * Picks the titles that count up from one: "I", "II", "III" or "1. Plecarea", "2. Drumul".
 * [at] is where each stands in the text; the entries of a numbered list are too close together to be chapters.
 */
internal fun chapterRun(numbers: List<Int>, at: List<Int>): Set<Int> {
    val found = LinkedHashSet<Int>()
    var run = ArrayList<Int>()
    fun close() { if (run.size >= 3) found += run; run = ArrayList() }
    for (i in numbers.indices) {
        val far = run.isEmpty() || at[i] - at[run.last()] >= 600
        when {
            numbers[i] == run.size + 1 && far -> run += i
            numbers[i] == 1 -> { close(); run += i }
        }
    }
    close()
    return found
}

/** Books without usable chapters are cut into parts so that navigation still works. */
internal fun splitLongChapters(chapters: List<Chapter>, lang: Lang, limit: Int = 60_000, part: Int = 25_000): List<Chapter> =
    chapters.map { if (it.blocks.any { b -> b.text.length > part }) it.copy(blocks = it.blocks.flatMap(::splitBlock)) else it }.flatMap { chapter ->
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

/** Files without line breaks come as one endless paragraph. */
private fun splitBlock(block: Block, limit: Int = 2_000): List<Block> {
    if (block.text.length <= limit * 2) return listOf(block)
    val out = ArrayList<Block>()
    var start = 0
    for (sentence in Sentences.split(block.text)) {
        if (sentence.last + 1 - start < limit) continue
        out += block.copy(text = block.text.substring(start, sentence.last + 1).trim())
        start = sentence.last + 1
    }
    val rest = block.text.substring(start).trim()
    if (rest.isNotEmpty()) out += block.copy(text = rest)
    return out
}
