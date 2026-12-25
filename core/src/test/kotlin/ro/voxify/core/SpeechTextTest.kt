package ro.voxify.core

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
        assertEquals("de exemplu, în anul 44 înainte de Hristos.", ro("de ex., în anul 44 î.Hr."))
        assertEquals("domnul Goe și doamna Popescu", ro("d-l Goe și d-na Popescu"))
        assertEquals("vezi pagina 12 și capitolul 3", ro("vezi p. 12 și cap. 3"))
    }

    @Test fun romanianNumbers() {
        assertEquals("1500000 de lei", ro("1.500.000 de lei"))
        assertEquals("3 virgulă 5 la sută", ro("3,5%"))
        assertEquals("între 1990 și 1995", ro("între 1990–1995"))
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

    @Test fun keepsNumbersThatBelongToTheStory() {
        assertEquals("Stă la numărul 12, vezi pagina 5.", ro("Stă la nr.12, vezi pag.5."))
        assertEquals("A scris-o acasă (Paris, 1848).", ro("A scris-o acasă (Paris, 1848)."))
        assertEquals("Covid19 și B12 și Airbus320", ro("Covid19 și B12 și Airbus320"))
        assertEquals("Era război și „Da.” Apoi pace.", ro("Era război12 și „Da.”7 Apoi pace."))
    }

    @Test fun ordinaryWordsAreNotAbbreviations() {
        assertEquals("A dat din cap.", ro("A dat din cap."))
        assertEquals("La 5 m-am trezit, la 6 l-am văzut.", ro("La 5 m-am trezit, la 6 l-am văzut."))
        assertEquals("Nu-mi place de acest gen. Apoi", ro("Nu-mi place de acest gen. Apoi"))
        assertEquals("generalul și general Averescu", ro("generalul și gen. Averescu"))
        assertEquals("DNA a anunțat", ro("DNA a anunțat"))
        assertEquals("domnul Pop, doamna Pop și dumneavoastră", ro("dl Pop, dna Pop și dvs."). removeSuffix("."))
    }

    @Test fun romanianAgreement() {
        assertEquals("25 de lei, 101 lei, 1200 de lei, 5 lei", ro("25 lei, 101 lei, 1200 lei, 5 lei"))
        assertEquals("două kilograme, douăsprezece ore, o oră, un an, de două ori", ro("2 kg, 12 ore, 1 oră, 1 an, de 2 ori"))
        assertEquals("o sută douăzeci și două de pagini", ro("122 de pagini"))
        assertEquals("două-trei zile", ro("2-3 zile"))
        assertEquals("între două și 5 ore", ro("între 2–5 ore"))
        assertEquals("În 1990 oameni au murit", ro("În 1990 oameni au murit"))
        assertEquals("25 de kilometri și 100 de metri.", ro("25 km și 100 m."))
        assertEquals("3 virgulă 5 kilometri și două virgulă 5 kilograme", ro("3,5 km și 2,5 kg"))
        assertEquals("minus 5 grade Celsius", ro("-5 °C"))
        assertEquals("80000 de galbeni", ro("80 000 de galbeni"))
    }

    @Test fun romanianMoneyDatesAndTimes() {
        assertEquals("1 virgulă 5 milioane de dolari, 25 de euro, un milion de euro", ro("$1,5 milioane, €25, 1 milion €"))
        assertEquals("5 decembrie 1918 și 1 decembrie 1918", ro("5 dec. 1918 și 1/12/1918"))
        assertEquals("ora două, la două și 30, ora 14 și 30", ro("ora 2, la 2:30, ora 14.30"))
        assertEquals("1859 până la 1860, 1990 până la 1995, 1914 până la 1918", ro("1859—1860, 1990 – 1995, 1914–18"))
        assertEquals("tel. 021-312-45-67", ro("tel. 021-312-45-67"))
        assertEquals("1,2,3 și 0 virgulă zero 5", ro("1,2,3 și 0,05"))
    }

    @Test fun ownPronunciationsAreUsed() {
        val speech = SpeechText(Lang.RO, mapOf("Yahweh" to "Iahve", "Spurgeon" to "Spărgin", "Charles Spurgeon" to "Cearls Spărgin", "șt." to "ștefan", " " to "x"))
        assertEquals("Iahve este viu.", speech.spoken("YAHWEH este viu."))
        assertEquals("Cearls Spărgin și Spărgin, nu Spurgeonian", speech.spoken("Charles Spurgeon și Spurgeon, nu Spurgeonian"))
    }

    @Test fun bibleReferencesAreNotTimes() {
        assertEquals("Citim în Ioan capitolul 3, versetul 16 despre iubire.", ro("Citim în Ioan 3:16 despre iubire."))
        assertEquals("Romani capitolul 8, versetele 28 până la 30", ro("Rom. 8:28-30"))
        assertEquals("Matei capitolul 5, versetele 14, 16", ro("Matei 5:14, 16"))
        assertEquals("1 Corinteni capitolul 13, versetul 12; capitolul 14, versetul 1", ro("I Corinteni 13:12; 14:1"))
        assertEquals("Ioan capitolul 3, versetul 16, până la capitolul 4, versetul 2", ro("Ioan 3:16-4:2"))
        assertEquals("Psalmul 119, versetul 105", ro("Psalmul 119:105"))
        assertEquals("În Ioan capitolul 3, versetul 16, 5 oameni", ro("În Ioan 3:16, 5 oameni"))
        assertEquals("Trenul de la două și 30", ro("Trenul de la 2:30"))
        assertEquals("Ioan capitolul 3, versetul 16.", ro("Ioan 3,16."))
        assertEquals("Romani capitolul 8, versetele 28 până la 30; capitolul 9, versetul 1", ro("Romani 8,28-30; 9,1"))
        assertEquals("Matei capitolul 5, versetele 3, 8, 11", ro("Matei 5,3.8.11"))
        assertEquals("Luca 3 virgulă 5 kilograme", ro("Luca 3,5 kg"))
        assertEquals(1, Sentences.split("Vezi și Rom. 8:28 pentru asta.").size)
    }

    @Test fun romanNumeralsAndLetters() {
        assertEquals("secolul al nouăsprezecelea, secolului douăzeci, secolele nouăsprezece și douăzeci", ro("sec. al XIX-lea, secolului XX, sec. XIX–XX"))
        assertEquals("Anexa C, partea D, vitamina C și DVD", ro("Anexa C, partea D, vitamina C și DVD"))
        assertEquals("Alexandru I. Cuza și Carol întâi", ro("Alexandru I. Cuza și Carol I"))
        assertEquals("Ioana XIIII", ro("Ioana XIIII"))
        assertEquals("A doua zi", ro("A 2-a zi"))
        assertEquals("Patru.", ro("IV", true))
        assertEquals("Ce mi s-a întâmplat.", ro("CE MI S-A ÎNTÂMPLAT", true))
        assertEquals("I. L. Caragiale.", ro("I. L. CARAGIALE", true))
    }

    @Test fun saints() = assertEquals("sfânta Maria, sfântul Gheorghe, sfântul Toma", ro("Sf. Maria, Sf. Gheorghe, Sf. Toma"))

    @Test fun dashesAndEllipses() {
        assertEquals("Stai! strigă el.", ro("– Stai! – strigă el."))
        assertEquals("El, zise ea, vine… poate.", ro("El - zise ea – vine ... poate.").replace("...", "…"))
        assertEquals("A spus… și a tăcut…", ro("A spus [...] și a tăcut . . ."))
        assertEquals("(see) and more.", en("(see http://a.b/c) and more (www.x.org)."))
    }

    @Test fun englishCases() {
        assertEquals("The part I played in the book I read.", en("The part I played in the book I read."))
        assertEquals("Part one. World War one was long.", en("Part I. World War I was long."))
        assertEquals("King Charles the first and Louis the fourteenth", en("King Charles I and Louis XIV"))
        assertEquals("On October 4, 1890, Captain Smith ran 5 kilometers.", en("On Oct. 4, 1890, Capt. Smith ran 5 km."))
        assertEquals("It was March, 1888, I was there for £4 a week.", en("It was March, 1888—I was there for £\u20094 a week."))
        assertEquals("One. A scandal in bohemia.", en("I. A SCANDAL IN BOHEMIA", true))
        assertEquals("the woman, 555-123-4567", en("_the_ woman, 555-123-4567"))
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
