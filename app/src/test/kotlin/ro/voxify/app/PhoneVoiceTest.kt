package ro.voxify.app

import android.os.Looper
import android.speech.tts.TextToSpeech
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowTextToSpeech
import ro.voxify.app.voice.NoVoiceException
import ro.voxify.app.voice.PhoneVoice
import ro.voxify.core.Lang

/** The simulated engine never answers a request unless it is told how. */
@RunWith(RobolectricTestRunner::class)
class PhoneVoiceTest {
    private val world = World()
    private val voice = PhoneVoice(context)
    private val engine: TextToSpeech? get() = ShadowTextToSpeech.getLastTextToSpeechInstance()

    @Before fun start() { ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("ro-RO")) }

    private fun ask(text: String) = world.scope.async { runCatching { voice.wav(text, Lang.RO) } }

    /** Waits until the engine has been given [text], starting it if needed. */
    private fun waitForRequest(text: String, after: TextToSpeech? = null) {
        waitUntil("an engine") { engine != null && engine !== after }
        shadowOf(engine).onInitListener.onInit(TextToSpeech.SUCCESS)
        waitUntil("the request") { shadowOf(engine).lastSynthesizeToFileText == text }
    }

    @Test fun `an engine that goes silent is given up and replaced`() {
        val first = ask("Prima.")
        waitForRequest("Prima.")
        val dead = engine
        waitUntil("the time-out", 40) { first.isCompleted }
        assertTrue(world.run { first.await() }.exceptionOrNull() is IOException)
        assertTrue(shadowOf(dead).isShutdown)

        val second = ask("A doua.")
        waitForRequest("A doua.", after = dead)
        assertNotSame(dead, engine)
        second.cancel()
    }

    @Test fun `skipping a passage keeps the engine for the next one`() {
        val first = ask("Prima.")
        waitForRequest("Prima.")
        val started = engine
        first.cancel()
        assertTrue(shadowOf(started).isStopped)
        shadowOf(started).simulateSynthesizeToFileResult(TextToSpeech.SUCCESS)
        assertTrue(world.run { voice.wav("A doua.", Lang.RO) }.isNotEmpty())
        assertSame(started, engine)
        assertFalse(shadowOf(started).isShutdown)
    }

    @Test fun `a passage that is too long is explained at once`() {
        val result = world.run { runCatching { voice.wav("a".repeat(5_000), Lang.RO) } }
        assertTrue(result.exceptionOrNull() is NoVoiceException)
    }
}
