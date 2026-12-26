package ro.voxify.core

/** Names of authors, so that books by the same person stand together however the name is written. */
object Authors {
    /** "MacArthur, John" is one person, and "Mark Dever, Paul Alexander" are two. */
    fun split(author: String): List<String> = author.split(';', '&', '/').flatMap { part ->
        val names = part.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (names.size == 2 && ' ' !in names[0] && names[1].split(' ').size <= 2 && !titles.matches(names[1])) listOf("${names[1]} ${names[0]}") else names.filterNot { titles.matches(it) }
    }.flatMap { it.split(Regex("\\s+(?:și|şi|and)\\s+")) }.map { it.trim() }.filter { it.isNotEmpty() }
    private val titles = Regex("(?i)(jr|sr|ph\\.?\\s?d|dr|th\\.?\\s?[dm]|md|ii|iii)\\.?")

    /** The same for "John MacArthur", "JOHN MACARTHUR" and "John F. MacArthur". */
    fun key(name: String): String {
        val words = name.map(::fold).joinToString("").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && !titles.matches(it) }
        return words.filter { it.length > 1 }.let { if (it.size < 2) words else it }.sorted().joinToString(" ")
    }

    /** The authors of [books], each by the way the name is written best, with the number of books. */
    fun group(books: List<String>): Map<String, Pair<String, Int>> =
        books.flatMap { b -> split(b).distinctBy(::key) }.groupBy(::key).mapValues { (_, names) ->
            names.groupingBy { it }.eachCount().entries.sortedWith(compareBy<Map.Entry<String, Int>> { it.key.none { c -> c.isLowerCase() } }.thenByDescending { it.value }).first().key to names.size
        }
}
