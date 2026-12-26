package ro.voxify.app

import java.time.LocalDate
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ro.voxify.app.ui.characters
import ro.voxify.app.ui.count
import ro.voxify.app.ui.pretty
import ro.voxify.app.voice.CloudProblem

@RunWith(RobolectricTestRunner::class)
class TextsTest {
    @After fun back() = Texts.use(AppLanguage.ROMANIAN)

    @Test fun `the phone decides unless a language is chosen`() {
        Texts.use(AppLanguage.SYSTEM, Locale.forLanguageTag("ro-MD")); assertFalse(Texts.english)
        Texts.use(AppLanguage.SYSTEM, Locale.GERMANY); assertTrue(Texts.english)
        Texts.use(AppLanguage.ROMANIAN, Locale.US); assertFalse(Texts.english)
    }

    @Test fun `numbers and dates follow the language`() {
        val day = LocalDate.of(2020, 3, 5)
        Texts.use(AppLanguage.ROMANIAN)
        assertEquals("21 de zile", count(21, "zi", "zile")); assertEquals("1.200.000 de caractere", characters(1_200_000)); assertEquals("5 martie 2020", day.pretty())
        Texts.use(AppLanguage.ENGLISH)
        assertEquals("21 days", count(21, "day", "days")); assertEquals("1,200,000 characters", characters(1_200_000)); assertEquals("March 5, 2020", day.pretty())
    }

    @Test fun `the short form of a voice problem loses its last sentence in both languages`() {
        for (language in listOf(AppLanguage.ROMANIAN, AppLanguage.ENGLISH)) {
            Texts.use(language)
            for (p in CloudProblem.entries.filter { it != CloudProblem.OFFLINE }) assertTrue(p.message, p.message.substringBefore(tr(" Citesc", " Using")).let { it.endsWith(".") && it.length < p.message.length })
        }
    }

    @org.junit.Test fun `a passage chosen across printed lines is one line again`() {
        org.junit.Assert.assertEquals("pentru publicarea acestei cărți! Toate drepturile rezervate.", ro.voxify.app.ui.onOneLine("pentru publicarea acestei\ncărți! Toate dreptu-\nrile rezervate."))
    }
}
