package ro.voxify.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything between the page and the offline voice: how words sound, how sentences are cut, and what the voice is asked. */
class OfflineVoiceTest {
    private fun sounds(text: String) = RomanianSounds.instance.sentences(text)
    private fun spoken(text: String) = sounds(SpeechText(Lang.RO).spoken(text, false)).joinToString(" | ")

    @Test fun `letters sound as they do in Romanian`() {
        assertEquals(listOf("tʃˈine tʃˈeɾe ɡˈeatsə ʃi dʒˈem."), sounds("Cine cere gheață și gem."))
        assertEquals(listOf("ʃˈase ʒˌukəɾˈiɪ."), sounds("Șase jucării."))
        // The old letters with a cedilla are still in many files.
        assertEquals(sounds("Știință și țară"), sounds("Ştiinţă şi ţară"))
    }

    @Test fun `stress falls where Romanians put it`() {
        for ((word, stressed) in listOf(
            "masă" to "mˈasə", "copil" to "kopˈil", "frumoasă" to "fɾumˈɔasə", "Dumnezeu" to "dˌumnezˈeʊ", "credință" to "kɾedˈintsə", "binecuvântare" to "bˌinekˌuvɨntˈaɾe",
        )) assertEquals(listOf("$stressed."), sounds(word))
    }

    @Test fun `numbers, dates and Bible references become words`() {
        assertTrue(spoken("Ioan 3:16"), "tɾˈeɪ" in spoken("Ioan 3:16") && "ʃˈaɪspɾezˌetʃe" in spoken("Ioan 3:16"))
        for (text in listOf("Pe 12.03.1994 au venit 2.500 de oameni.", "Costă 12,5% din 3.000.000.", "Cap. IV, pag. 23", "Tel. 0721", "a 2-a oară, 5 km, ora 14:30"))
            assertFalse("$text → ${spoken(text)}", spoken(text).any { it.isDigit() })
        assertEquals("un milion două sute de mii", RomanianSounds.numbersAsWords("1200000"))
        assertEquals("trei milioane cinci", RomanianSounds.numbersAsWords("3000005"))
    }

    @Test fun `sentences end where they should and pauses stay`() {
        assertEquals(2, sounds("A plecat. S-a întors!").size)
        assertTrue(sounds("Vii și tu?").single().endsWith("?"))
        assertTrue(sounds("Când a venit, ploua.").single().contains(", "))
        assertEquals(1, sounds("Stătea… și privea.").size)
        assertEquals(1, sounds("— Bună, spuse el — și plecă.").size)
        assertTrue(sounds("Când a venit acasă,").single().endsWith(","))
        assertEquals(emptyList<String>(), sounds("* * *"))
        assertEquals(emptyList<String>(), sounds(""))
    }

    @Test fun `joined words are said together and letters of names one by one`() {
        assertEquals(1, sounds("s-a").single().split(' ').size)
        assertEquals(2, sounds("nord-vest").single().split(' ').size)
        assertEquals(listOf("teveˈa."), sounds("TVA"))
    }

    @Test fun `any text gives only sounds the voice knows`() {
        val known = " ,.;:?!ˈˌaɨeəiuobɡkdfhʒjɪlmnŋprɾsʃtvwʊyzʲɔ".toSet()
        val odd = sounds("Æthelred, Łódź, Žižek, naïve; Ångström! Москва 日本 α ½ № e-mail@x.ro http://a.b/c?d=1 Qyx wzrk XII A.B.C. ß ÎÂĂȘȚ") + sounds("Zbrrr pfft iiieeeaaa ăăă oooo ea oa ieie uau")
        for (s in odd) assertTrue(s, s.all { it in known })
    }

    @Test fun `the voice is asked with a gap after every sound`() {
        val how = PiperSettings.read("""{"audio":{"sample_rate":22050},"inference":{"noise_scale":0.5,"length_scale":1.1,"noise_w":0.7},"phoneme_id_map":{"_":[0],"^":[1],"$":[2],"a":[14],"b":[15],"aɪ":[99]}}""")
        assertEquals(22050, how.hz)
        assertArrayEquals(floatArrayOf(0.5f, 1.1f, 0.7f), how.scales, 0f)
        assertArrayEquals(longArrayOf(1, 0, 14, 0, 15, 0, 2), how.input("aЖb"))
    }

    private val size = ChunkSize(max = 500, target = 240, opening = 100, sentencePause = 200)
    private fun book(vararg paragraphs: String) = BookContent("", "", Lang.RO, listOf(Chapter("", paragraphs.map { Block(BlockKind.PARAGRAPH, it) })))

    @Test fun `short pieces keep whole sentences and lose nothing`() {
        val sentence = "Aceasta este o propoziție destul de lungă încât să nu încapă multe într-o bucată, dar care se termină frumos."
        val text = List(30) { "$sentence Alta mică." }.joinToString(" ")
        val content = book(text, "Scurt.", text)
        val chunks = Narration.chunks(content, 0, size)
        assertEquals(Narration.chunks(content, 0, 800).joinToString(" ") { it.spoken }.replace('\n', ' '), chunks.joinToString(" ") { it.spoken }.replace('\n', ' '))
        assertTrue(chunks.all { it.spoken.last() in ".!?" && it.spoken.length <= 500 })
        assertTrue(chunks.drop(2).map { it.spoken.length }.average() > 120)
        // A sentence longer than the target but not than the limit is never cut.
        val long = "Cuvânt " + List(50) { "vorbe" }.joinToString(" ") + "."
        assertEquals(listOf(long), Narration.chunks(book(long), 0, size).map { it.spoken })
    }

    @Test fun `each sentence of a piece knows its words and the silence after it`() {
        val chunk = Narration.chunks(book("Unu doi. Trei patru.", "Cinci dl. Popescu."), 0, size).single()
        assertEquals(listOf("Unu doi." to 200, "Trei patru." to Narration.PAUSE_PARAGRAPH, "Cinci domnul Popescu." to 0), chunk.parts(200))
        assertEquals(1, chunk.indexOf(Position(0, 0, 10)))
        assertEquals(2, chunk.indexOf(Position(0, 1, 0)))
        assertEquals(-1, chunk.indexOf(Position(0, 5, 0)))
    }

    @Test fun `samples become a file the player can read`() {
        val made = AudioBytes.wavWithPause(AudioBytes.wav(ShortArray(22050) { it.toShort() }, 22050), 500)
        assertEquals(1500, made.durationMs)
    }
}
