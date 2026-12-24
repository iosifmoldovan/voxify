package ro.tihna.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTextTest {
    private fun ro(s: String, heading: Boolean = false) = SpeechText(Lang.RO).spoken(s, heading)
    private fun en(s: String, heading: Boolean = false) = SpeechText(Lang.EN).spoken(s, heading)

    @Test fun romanianCenturiesAndOrdinals() {
        assertEquals("În secolul nouăsprezece totul era altfel.", ro("În sec. XIX totul era altfel."))
        assertEquals("secolul al nouăsprezecelea", ro("secolul al XIX-lea"))
        assertEquals("a doua zi și a douăzecea noapte", ro("a 2-a zi și a XX-a noapte"))
        assertEquals("Carol întâi și Carol al doilea", ro("Carol I și Carol al II-lea"))
        assertEquals("secolele optsprezece și nouăsprezece", ro("secolele XVIII–XIX"))
        assertEquals("Partea întâi.", ro("PARTEA I", true))
        assertEquals("Capitolul patru. Drumul spre casă.", ro("CAPITOLUL IV. DRUMUL SPRE CASĂ", true))
    }

    @Test fun romanianAbbreviations() {
        assertEquals("domnul Popescu și doctor Ionescu, et cetera.", ro("dl. Popescu și dr. Ionescu, etc."))
        assertEquals("de exemplu, în anul 44 înainte de Hristos", ro("de ex., în anul 44 î.Hr."))
        assertEquals("domnul Goe și doamna Popescu", ro("d-l Goe și d-na Popescu"))
        assertEquals("vezi pagina 12 și capitolul 3", ro("vezi p. 12 și cap. 3"))
    }

    @Test fun romanianNumbers() {
        assertEquals("1500000 de lei", ro("1.500.000 de lei"))
        assertEquals("3 virgulă 5 la sută", ro("3,5%"))
        assertEquals("între 1990 până la 1995", ro("între 1990–1995"))
        assertEquals("pe 1 decembrie 1918", ro("pe 1.12.1918"))
        assertEquals("două cărți și douăzeci și una de zile", ro("2 cărți și 21 de zile"))
        assertEquals("la 14 și 30", ro("la 14:30"))
    }

    @Test fun dropsWhatANarratorWouldNotSay() {
        assertEquals("A venit războiul. Apoi liniștea.", ro("A venit războiul.12 Apoi liniștea."))
        assertEquals("Teoria e veche.", ro("Teoria e veche (Popescu, 2004, p. 12)."))
        assertEquals("Teoria e veche.", ro("Teoria e veche [3, 4]."))
        assertEquals("El a plecat (Mama a plecat în 1989) și gata.", ro("El a plecat (Mama a plecat în 1989) și gata."))
        assertEquals("Bună ziua, spuse el.", ro("— Bună ziua, spuse el."))
        assertEquals("Vezi", ro("Vezi https://exemplu.ro/pagina"))
        assertEquals("", ro("* * *"))
    }

    @Test fun fixesOldDiacritics() = assertEquals("și țara", ro("şi ţara"))

    @Test fun plainRomanianIsLeftAlone() {
        val s = "Într-o dimineață de mai, mama ieși în curte și privi cerul. Nu spuse nimic; oftă doar."
        assertEquals(s, ro(s))
    }

    @Test fun english() {
        assertEquals("Chapter four", en("Chapter IV"))
        assertEquals("Henry the eighth had, for example, six wives.", en("Henry VIII had, e.g., six wives."))
        assertEquals("World War two", en("World War II"))
        assertEquals("Mister Smith paid 1200 dollars, or 5 percent.", en("Mr. Smith paid 1,200 dollars, or 5%."))
        assertEquals("I am here and I stay.", en("I am here and I stay."))
    }

    @Test fun numberWords() {
        assertEquals("o mie nouă sute optzeci și nouă", Numbers.ro(1989))
        assertEquals("douăzeci și două de mii", Numbers.ro(22000))
        assertEquals("patrulea", Numbers.roOrdinal(4, false))
        assertEquals("optulea", Numbers.roOrdinal(8, false))
        assertEquals("twenty-first", Numbers.enOrdinal(21))
        assertEquals(null, Numbers.roman("IIII"))
    }
}
