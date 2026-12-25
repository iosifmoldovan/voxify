package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words here are made up: a real Bible belongs to its publisher and is only on the phones of its readers. */
class BibleTest {
    private val headings = listOf(
        "GENEZA", "EXODUL", "LEVITICUL", "NUMERI", "DEUTERONOMUL", "IOSUA", "JUDECĂTORII", "RUT", "CARTEA ÎNTÂI A LUI SAMUEL", "A DOUA CARTE A LUI SAMUEL", "ÎNTÂI ÎMPĂRAŢILOR", "A DOUA A ÎMPĂRAŢILOR", "ÎNTÂI CRONICILOR", "A DOUA A CRONICILOR",
        "EZRA", "NEEMIA", "ESTERA", "IOV", "PSALMII", "PROVERBELE", "ECLESIASTUL", "CÂNTAREA CÂNTĂRILOR", "ISAIA", "IEREMIA", "PLÂNGERILE", "EZECHIEL", "DANIEL", "OSEA", "IOEL", "AMOS", "OBADIA", "IONA", "MICA", "NAUM", "HABACUC", "ŢEFANIA", "HAGAI", "ZAHARIA", "MALEAHI",
        "MATEI", "MARCU", "LUCA", "IOAN", "FAPTELE", "ROMANI", "CORINTENI", "CORINTENI", "GALATENI", "EFESENI", "FILIPENI", "COLOSENI", "TESALONICENI", "TESALONICENI", "TIMOTEI", "TIMOTEI", "TIT", "FILIMON", "EVREI", "IACOV", "PETRU", "PETRU", "IOAN", "IOAN", "IOAN", "IUDA", "APOCALIPSA",
    )

    private fun pages(): List<PdfPage> {
        val pages = ArrayList<PdfPage>()
        fun page(vararg l: PdfLine) { pages += PdfPage(400f, 600f, l.toList()) }
        page(PdfLine("BIBLIA", 150f, 250f, 100f, 40f), PdfLine("VECHIUL ŞI NOUL TESTAMENT", 80f, 320f, 150f, 20f))
        headings.forEachIndexed { b, h ->
            for (c in 1..Bible.chapters[b]) {
                val lines = ArrayList<PdfLine>()
                // The right column comes first in the file.
                lines += PdfLine("3. A treia vorbă vine* aici.", 210f, 380f, 80f, 9f)
                lines += PdfLine("*Mat. 5.3,4; 6.1. Cap. 2.1. Vers. 2.", 230f, 380f, 90f, 6f)
                lines += PdfLine("fost bună. *1 Ioan 1.1.", 210f, 300f, 70f, 6f, tail = 10)
                if (c == 1) lines += PdfLine(h, 100f, 300f, 45f, 18f, true)
                if (b == 18) lines += PdfLine("PSALMUL $c", 60f, 140f, 50f, 9f, true)
                if (b == 18) lines += PdfLine("1. Vorba $c dintâi se îm-", 30f, 190f, 70f, 9f) else lines += PdfLine("${c}1. Vorba dintâi se îm-", 30f, 190f, 70f, 9f, tail = "$c".length)
                lines += PdfLine("parte¹ în două.", 30f, 100f, 80f, 9f)
                lines += PdfLine("Un titlu mic", 92f, 140f, 95f, 8f)
                lines += PdfLine("2. A doua vorbă a", 30f, 190f, 110f, 9f)
                lines += PdfLine("1.Sau: altceva", 40f, 120f, 560f, 6f)
                lines += PdfLine("$h $c. 12", 100f, 380f, 30f, 9f)
                page(*lines.toTypedArray())
            }
        }
        page(PdfLine("Tipărit undeva.", 100f, 300f, 300f, 9f))
        return pages
    }

    private val bible by lazy { Bible.read(pages(), "Biblia", "")!! }

    @Test fun `verses are read out of the columns`() {
        assertTrue(Bible.isBible(pages()))
        assertEquals(emptyList<Passage>(), bible.missing)
        val content = bible.content
        assertEquals(1189, content.chapters.size); assertEquals("Exodul 2", content.chapters[51].title); assertEquals("Psalmul 1", content.chapters[content.bible!![18]].title)
        assertEquals(
            listOf("1 Vorba dintâi se împarte în două.", "Un titlu mic", "2 A doua vorbă a fost bună.", "1 Ioan 1.1.", "3 A treia vorbă vine aici.", "Mat. 5.3,4; 6.1. Cap. 2.1. Vers. 2."),
            content.chapters[1].blocks.map { it.text },
        )
        assertFalse(content.chapters.last().blocks.any { "Tipărit" in it.text })
        assertEquals(listOf("2 A doua vorbă a fost bună.", "3 A treia vorbă vine aici."), Bible.verses(content, Passage(42, 3, 2, 3)))
        assertEquals(42 to 3, Bible.placeOf(content, Bible.find(content, Passage(42, 3))!!.chapter))
        assertNull(Bible.find(content, Passage(42, 40)))
        assertNull(Bible.read(pages().dropLast(30), "Biblia", ""))
    }

    @Test fun `the voice leaves out numbers and references`() {
        val spoken = Narration.chunks(bible.content, 1, 1000).joinToString(" ") { it.spoken }
        assertTrue(spoken, "Vorba dintâi" in spoken && "Ioan" !in spoken && spoken.none { it.isDigit() })
    }

    private fun found(text: String, book: Int? = null, chapter: Int? = null) = BibleReferences.passages(text, book, chapter).map { it.passage }

    @Test fun `references are found as books print them`() {
        assertEquals(listOf(Passage(42, 3, 16)), found("Citim în Ioan 3:16 că așa este."))
        assertEquals(listOf(Passage(61, 1, 9), Passage(44, 8, 28, 30)), found("(1 Ioan 1:9; vezi și Rom. 8:28-30)"))
        assertEquals(listOf(Passage(39, 5, 3), Passage(39, 5, 4), Passage(39, 6, 1), Passage(0, 2, 1), Passage(0, 7, 2)), found("Mat. 5.3,4; 6.1. Cap. 2.1. Vers. 2.", 0, 7))
        assertEquals(listOf(Passage(45, 13, 4, 7)), found("I Corinteni 13:4-7"))
        assertEquals(listOf(Passage(18, 23, 1)), found("Psalmul 23:1"))
        assertEquals(listOf(Passage(64, 1, 3)), found("Iuda 3"))
        assertEquals(emptyList<Passage>(), found("Ioan are 3 mere, iar Luca 3,5 kg. În cap. 3.5 și la ora 12:30, Marcu 40:2."))
        val text = "Vezi Evrei 4:12."
        assertEquals("Evrei 4:12", text.substring(BibleReferences.passages(text).single().range))
    }
}
