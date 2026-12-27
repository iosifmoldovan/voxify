package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookTopicTest {
    private fun book(title: String, lang: Lang, text: String, times: Int = 6) =
        BookContent(title, "", lang, listOf(Chapter("", List(times) { text.trimIndent().split('\n').filter(String::isNotBlank).map { Block(BlockKind.PARAGRAPH, it) } }.flatten())))

    @Test fun `romanian books find their place`() {
        assertEquals(BookTopic.FAITH, BookTopic.of(book("Har și adevăr", Lang.RO, """
            Apostolul Pavel scrie bisericii din Efes despre harul lui Dumnezeu. Mântuirea este prin credință în Isus Hristos, nu prin fapte.
            Rugăciunea și Scriptura îl întăresc pe credincios. Evanghelia ne arată păcatul și ne duce la cruce.""")))
        assertEquals(BookTopic.FICTION, BookTopic.of(book("Drumul", Lang.RO, """
            Bătrânul se opri lângă poartă și privi lung spre câmp.
            – Vii cu mine? întrebă el.
            – Vin, zise băiatul, dar numai până la râu.
            Femeia oftă și închise ușa. Afară începuse să plouă.""")))
        assertEquals(BookTopic.GROWTH, BookTopic.of(book("Puterea obiceiurilor", Lang.RO, """
            Un obicei bun se formează încet, prin pași mici. Motivația vine și pleacă, dar disciplina rămâne.
            Scrie-ți obiectivele și urmărește progresul. Emoțiile și gândurile tale îți schimbă comportamentul, iar succesul urmează.""")))
        assertEquals(BookTopic.HISTORY, BookTopic.of(book("Țările Române în evul mediu", Lang.RO, """
            În secolul al XV-lea, voievodul a strâns armata împotriva Imperiului Otoman. Tratatul de pace a fost încălcat după câțiva ani.
            Războiul s-a purtat la hotarele regatului, iar domnitorul a pierdut bătălia.""")))
    }

    @Test fun `english books find their place`() {
        assertEquals(BookTopic.BUSINESS, BookTopic.of(book("Starting Up", Lang.EN, """
            A company needs customers before it needs investors. Marketing brings people in, and the product keeps them.
            Watch your budget: profit is an opinion, but money in the bank is a fact. Sales grow when managers listen.""")))
        assertEquals(BookTopic.TECH, BookTopic.of(book("Clean Services", Lang.EN, """
            The server reads data from the database and returns it through an API. Each function in the code does one thing.
            Software is written for people first and for the computer second. A good algorithm saves the network from the user.""")))
        assertEquals(BookTopic.FICTION, BookTopic.of(book("The Lighthouse", Lang.EN, """
            "Who is there?" she asked.
            "Only me," said the old man, and he put the lamp on the table.
            She looked at him for a long time. Then she laughed.""")))
    }

    @Test fun `a book that says too little is left alone`() {
        assertNull(BookTopic.of(book("Document 3", Lang.RO, "Text scurt, fără nimic deosebit în el.", 1)))
        assertNull(BookTopic.of(BookContent("", "", Lang.EN, emptyList())))
    }
}
