package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishSoundsTest {
    private val speech = SpeechText(Lang.EN)
    private fun us(text: String) = EnglishSounds.american.sentences(speech.spoken(text))
    private fun gb(text: String) = EnglishSounds.english.sentences(speech.spoken(text))
    private fun words(text: String) = EnglishSounds.numbersAsWords(speech.spoken(text))

    @Test fun `words come from the dictionary and lean on their neighbours`() {
        assertEquals(listOf("ði ˈOld mˈæn klˈOzd ðə dˈɔɹ kwˈIətli."), us("The old man closed the door quietly."))
        assertEquals(listOf("ði ˈQld mˈan klˈQzd ðə dˈɔː kwˈIətli."), gb("The old man closed the door quietly."))
        assertTrue(us("I want to eat").single().contains("tʊ ˈit"))
        assertTrue(us("I want to go").single().contains("tə ɡ"))
    }

    @Test fun `words with two ways of saying are chosen by the sentence`() {
        assertEquals(listOf("ˌI ɹˈɛd ɪt jˈɛstəɹdˌA.", "dˈɪd ju ɹˈid ɪt?"), us("I read it yesterday. Did you read it?"))
        assertEquals(listOf("ðˌA lˈɪv nˌɪɹ ðə lˈIv mjˈuzɪk."), us("They live near the live music."))
        assertEquals(listOf("wˌi əbʤˈɛkt tə ðɪs ˈɑbʤəkt."), us("We object to this object."))
    }

    @Test fun `numbers are read the way people say them`() {
        assertEquals("in nineteen eighty-four", words("in 1984"))
        assertEquals("John three sixteen", words("John 3:16"))
        assertEquals("the nineteen sixties", words("the 1960s"))
        assertEquals("two dollars and fifty cents", words("$2.50"))
        assertEquals("one million two hundred thousand and three point one four", words("1,200,000 and 3.14"))
        assertEquals("on the twenty-first at nine oh five", words("on the 21st at 9:05"))
        for (t in listOf("3% of 007", "£1", "€3 million", "A4, B12", "1st-2nd", "5–7", "1994-1998", "999999999999999")) assertFalse(words(t), words(t).any { it.isDigit() })
    }

    @Test fun `initials do not end the sentence`() {
        assertEquals(1, us("J. R. R. Tolkien met C. S. Lewis in the U.S. at 5 p.m. on a Monday.").size)
        assertEquals(2, us("He came at 5 p.m. She left.").size)
        assertEquals(2, us("No! Yes, (perhaps) tomorrow.").size)
        assertTrue(us("When he came,").single().endsWith(","))
        assertTrue(us("Is it?").single().endsWith("?"))
        assertEquals(emptyList<String>(), us("* * *"))
    }

    @Test fun `names and new words are read by their letters`() {
        assertEquals(listOf("hˌɛzəkˈIə ænd ʤˈOæb."), us("Hezekiah and Joab."))
        assertEquals(us("color, gray"), us("colour, grey"))
        for (w in listOf("Voxify", "Zbrodnik", "Tolkienesque", "Brrr", "Qxz", "Łódź", "naïvely", "unfriendlyish", "moonboat")) assertTrue(w, us(w).single().any { it == 'ˈ' })
    }

    @Test fun `any text gives only sounds the voice knows`() {
        val known = " ,.;:?!—…ˈˌAIOQWYabdfhijklmnpstuvwzæðŋɐɑɒɔəɛɜɡɪɹɾʃʊʌʒʤʧθᵊᵻː".toSet()
        val odd = "Æthelred, Žižek, naïve; Ångström! Москва 日本 α ½ № e-mail@x.ro http://a.b/c?d=1 Qyx wzrk XII A.B.C. ß 'tis rock'n'roll o' -- the ''quoted'' (word) [note] {x} aaaaaa eee-iii"
        for (s in us(odd) + gb(odd)) assertTrue(s, s.isNotBlank() && s.all { it in known })
    }
}
