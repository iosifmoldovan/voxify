package ro.voxify.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** The language of the app itself; books are read in their own. */
enum class AppLanguage { SYSTEM, ROMANIAN, ENGLISH }

/** The language the texts of the app are in now. Screens that show texts follow it at once. */
object Texts {
    var english by mutableStateOf(false)
        private set
    val locale: Locale get() = Locale.forLanguageTag(if (english) "en-US" else "ro-RO")

    /** With [AppLanguage.SYSTEM], Romanian phones get Romanian and all others English. */
    fun use(language: AppLanguage, phone: Locale = Locale.getDefault()) {
        english = when (language) {
            AppLanguage.ROMANIAN -> false
            AppLanguage.ENGLISH -> true
            AppLanguage.SYSTEM -> phone.language != "ro"
        }
    }
}

/** A text in both languages of the app, side by side so that neither can be forgotten. Read it when it is shown, and never keep it in a constant. */
fun tr(romanian: String, english: String): String = if (Texts.english) english else romanian
