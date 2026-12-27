package ro.voxify.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.KeyStore
import java.time.YearMonth
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import ro.voxify.app.AppLanguage
import ro.voxify.app.ai.AiService
import ro.voxify.app.ai.Assistant
import ro.voxify.app.ai.ChatGptAccount
import ro.voxify.core.Position

enum class Appearance { SYSTEM, LIGHT, DARK }
enum class Paper { AUTO, WHITE, SEPIA, NIGHT }
enum class BookSort { RECENT, ADDED, TITLE, AUTHOR, PROGRESS }
/** What the library is divided by. */
enum class Grouping { CATEGORY, AUTHOR, NONE }
/** The voice was stopped by the sleep timer; [from] is where the timer was set, the last place surely heard. */
data class Slept(val bookId: String, val from: Position)
enum class PageTurn { SCROLL, PAGES }
enum class ReaderFont { LITERATA, ATKINSON, SYSTEM }

data class Settings(
    val naturalVoice: Boolean = true,
    /** Without the Google voice: the downloaded voices that run on the phone, instead of the phone's own voice. */
    val hdVoices: Boolean = false,
    /** Which of the English speakers, see [ro.voxify.app.voice.Speaker]. */
    val speaker: String = "af_heart",
    val hasGoogleKey: Boolean = false,
    val voice: String = "Charon",
    val monthlyLimit: Long = 950_000,
    val usedThisMonth: Long = 0,
    val speed: Float = 1f,
    /** Next and previous on a headset or in the car: 15 seconds, or a whole chapter. */
    val headsetSkipsChapter: Boolean = false,
    val appearance: Appearance = Appearance.SYSTEM,
    val paper: Paper = Paper.AUTO,
    val font: ReaderFont = ReaderFont.LITERATA,
    val textSize: Int = 19,
    val lineSpacing: Float = 1.55f,
    /** Minutes after midnight. */
    val reminderAt: Int? = null,
    /** Words as written, and as they should be said. */
    val pronunciations: Map<String, String> = emptyMap(),
    val skipSeconds: Int = 15,
    val sort: BookSort = BookSort.RECENT,
    val grouping: Grouping = Grouping.CATEGORY,
    /** The category that stands for each [ro.voxify.core.BookTopic], by its id: it may have been given another name since. */
    val topics: Map<String, Long> = emptyMap(),
    val slept: Slept? = null,
    val turn: PageTurn = PageTurn.SCROLL,
    /** Printed pages are shown without their white edges. */
    /** How the printed pages of a PDF follow each other, and whether a PDF opens with them or as text. */
    val pdfTurn: PageTurn = PageTurn.PAGES,
    val pdfAsPages: Boolean = true,
    val trimPages: Boolean = true,
    /** What the reader calls each colour, empty for its own name. */
    val colorNames: List<String> = emptyList(),
    /** The marker used last; the pen on text marks with it. */
    val lastColor: Int = 0,
    val lastMark: Int = 0,
    /** The drawing tools as they were left, see [ro.voxify.app.ui.InkTools]. */
    val tools: String = "",
    /** The file in which devices meet, for example in Google Drive. */
    val syncFile: String? = null,
    val syncedAt: Long = 0,
    val language: AppLanguage = AppLanguage.SYSTEM,
    /** After a pause the voice begins a little earlier. */
    val rewind: Boolean = true,
    /** For recorded audiobooks: louder than they were made, and with shorter silences. */
    val louder: Boolean = false,
    val shortPauses: Boolean = false,
    /** Whose account answers questions about books, and with which model; empty for the first of the account. */
    val ai: AiService = AiService.NONE,
    val aiModel: String = "",
    /** Which secrets are kept, by name. */
    val secrets: Set<String> = emptySet(),
) {
    val readsHd get() = !naturalVoice && hdVoices

    /** True when questions can be asked. */
    val hasAi get() = when (ai) { AiService.NONE -> false; AiService.CLAUDE_APP -> true; AiService.CHATGPT -> ChatGptAccount.ACCOUNT in secrets; AiService.OPENAI_KEY -> Assistant.OPENAI in secrets; AiService.CLAUDE_KEY -> Assistant.CLAUDE in secrets }
}

private val Context.store by preferencesDataStore("settings")

interface Vault {
    fun seal(text: String): String
    fun open(sealed: String): String?
}

class SettingsStore(private val context: Context, private val vault: Vault = KeyVault) {
    private object K {
        val natural = booleanPreferencesKey("natural")
        val hd = booleanPreferencesKey("liana")
        val speaker = stringPreferencesKey("speaker")
        val key = stringPreferencesKey("google_key")
        val voice = stringPreferencesKey("voice")
        val limit = longPreferencesKey("limit")
        val month = stringPreferencesKey("usage_month")
        val used = longPreferencesKey("usage_chars")
        val speed = floatPreferencesKey("speed")
        val headset = booleanPreferencesKey("headset_chapter")
        val appearance = stringPreferencesKey("appearance")
        val paper = stringPreferencesKey("paper")
        val font = stringPreferencesKey("font")
        val size = intPreferencesKey("size")
        val spacing = floatPreferencesKey("spacing")
        val reminder = intPreferencesKey("reminder")
        val words = stringPreferencesKey("pronunciations")
        val skip = intPreferencesKey("skip_seconds")
        val sort = stringPreferencesKey("sort")
        val grouping = stringPreferencesKey("grouping")
        val topics = stringPreferencesKey("topics")
        val slept = stringPreferencesKey("slept")
        val turn = stringPreferencesKey("page_turn")
        val pdfTurn = stringPreferencesKey("pdf_turn")
        val pdfAsPages = booleanPreferencesKey("pdf_as_pages")
        val trim = booleanPreferencesKey("trim_pages")
        val colors = stringPreferencesKey("color_names")
        val lastColor = intPreferencesKey("last_color")
        val lastMark = intPreferencesKey("last_mark")
        val tools = stringPreferencesKey("ink_tools")
        val sync = stringPreferencesKey("sync_file")
        val synced = longPreferencesKey("synced_at")
        val language = stringPreferencesKey("app_language")
        val rewind = booleanPreferencesKey("rewind")
        val louder = booleanPreferencesKey("louder")
        val shortPauses = booleanPreferencesKey("short_pauses")
        val ai = stringPreferencesKey("ai_service")
        val aiModel = stringPreferencesKey("ai_model")
        fun secret(name: String) = stringPreferencesKey("secret_$name")
    }

    val flow: Flow<Settings> = context.store.data.map(::read)
    suspend fun now(): Settings = flow.first()

    private val wordList = MapSerializer(String.serializer(), String.serializer())
    private fun month() = YearMonth.now().toString()

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            naturalVoice = p[K.natural] ?: d.naturalVoice,
            hdVoices = p[K.hd] ?: d.hdVoices,
            speaker = p[K.speaker] ?: d.speaker,
            hasGoogleKey = !p[K.key].isNullOrEmpty(),
            voice = p[K.voice] ?: d.voice,
            monthlyLimit = p[K.limit] ?: d.monthlyLimit,
            usedThisMonth = if (p[K.month] == month()) p[K.used] ?: 0 else 0,
            speed = p[K.speed] ?: d.speed,
            headsetSkipsChapter = p[K.headset] ?: d.headsetSkipsChapter,
            appearance = p[K.appearance]?.let(Appearance::valueOf) ?: d.appearance,
            paper = p[K.paper]?.let(Paper::valueOf) ?: d.paper,
            font = p[K.font]?.let(ReaderFont::valueOf) ?: d.font,
            textSize = p[K.size] ?: d.textSize,
            lineSpacing = p[K.spacing] ?: d.lineSpacing,
            reminderAt = p[K.reminder],
            pronunciations = p[K.words]?.let { runCatching { Json.decodeFromString(wordList, it) }.getOrNull() } ?: d.pronunciations,
            skipSeconds = p[K.skip] ?: d.skipSeconds,
            sort = p[K.sort]?.let(BookSort::valueOf) ?: d.sort,
            grouping = Grouping.entries.firstOrNull { it.name == p[K.grouping] } ?: d.grouping,
            topics = p[K.topics].orEmpty().split(',').mapNotNull { t -> t.substringAfter('=', "").toLongOrNull()?.let { t.substringBefore('=') to it } }.toMap(),
            slept = p[K.slept]?.split('|')?.takeIf { it.size == 4 }?.let { Slept(it[0], Position(it[1].toInt(), it[2].toInt(), it[3].toInt())) },
            turn = p[K.turn]?.let(PageTurn::valueOf) ?: d.turn,
            pdfTurn = p[K.pdfTurn]?.let(PageTurn::valueOf) ?: d.pdfTurn,
            pdfAsPages = p[K.pdfAsPages] ?: d.pdfAsPages,
            trimPages = p[K.trim] ?: d.trimPages,
            colorNames = p[K.colors]?.split('\n') ?: d.colorNames,
            lastColor = p[K.lastColor] ?: d.lastColor,
            lastMark = p[K.lastMark] ?: d.lastMark,
            tools = p[K.tools] ?: d.tools,
            syncFile = p[K.sync],
            syncedAt = p[K.synced] ?: d.syncedAt,
            language = AppLanguage.entries.firstOrNull { it.name == p[K.language] } ?: d.language,
            rewind = p[K.rewind] ?: d.rewind,
            louder = p[K.louder] ?: d.louder,
            shortPauses = p[K.shortPauses] ?: d.shortPauses,
            ai = AiService.entries.firstOrNull { it.name == p[K.ai] } ?: d.ai,
            aiModel = p[K.aiModel] ?: d.aiModel,
            secrets = listOf(ChatGptAccount.ACCOUNT, Assistant.OPENAI, Assistant.CLAUDE).filter { !p[K.secret(it)].isNullOrEmpty() }.toSet(),
        )
    }

    suspend fun update(change: (Settings) -> Settings) {
        context.store.edit { p ->
            val s = change(read(p))
            p[K.natural] = s.naturalVoice
            p[K.hd] = s.hdVoices
            p[K.speaker] = s.speaker
            p[K.voice] = s.voice
            p[K.limit] = s.monthlyLimit
            p[K.speed] = s.speed
            p[K.headset] = s.headsetSkipsChapter
            p[K.rewind] = s.rewind
            p[K.louder] = s.louder
            p[K.shortPauses] = s.shortPauses
            p[K.appearance] = s.appearance.name
            p[K.paper] = s.paper.name
            p[K.font] = s.font.name
            p[K.size] = s.textSize
            p[K.spacing] = s.lineSpacing
            p[K.skip] = s.skipSeconds
            p[K.sort] = s.sort.name
            p[K.grouping] = s.grouping.name
            p[K.topics] = s.topics.entries.joinToString(",") { "${it.key}=${it.value}" }
            p[K.turn] = s.turn.name
            p[K.pdfTurn] = s.pdfTurn.name
            p[K.pdfAsPages] = s.pdfAsPages
            p[K.trim] = s.trimPages
            p[K.colors] = s.colorNames.joinToString("\n") { it.replace('\n', ' ') }
            p[K.lastColor] = s.lastColor
            p[K.lastMark] = s.lastMark
            p[K.tools] = s.tools
            s.syncFile.let { if (it == null) p.remove(K.sync) else p[K.sync] = it }
            p[K.synced] = s.syncedAt
            p[K.language] = s.language.name
            p[K.ai] = s.ai.name
            p[K.aiModel] = s.aiModel
            s.slept.let { if (it == null) p.remove(K.slept) else p[K.slept] = "${it.bookId}|${it.from.chapter}|${it.from.block}|${it.from.offset}" }
            p[K.words] = Json.encodeToString(wordList, s.pronunciations)
            if (s.reminderAt == null) p.remove(K.reminder) else p[K.reminder] = s.reminderAt
        }
    }

    /** Counts [chars] before they are sent, so that requests in parallel cannot pass the monthly limit. False when they do not fit. */
    suspend fun reserve(chars: Int): Boolean {
        var fits = false
        context.store.edit { p ->
            val s = read(p)
            fits = s.usedThisMonth + chars <= s.monthlyLimit
            if (fits) { p[K.month] = month(); p[K.used] = s.usedThisMonth + chars }
        }
        return fits
    }

    /** Gives back a reservation that Google did not charge for. */
    suspend fun refund(chars: Int) {
        context.store.edit { p -> p[K.used] = (read(p).usedThisMonth - chars).coerceAtLeast(0) }
    }

    suspend fun setGoogleKey(value: String?) {
        context.store.edit { p ->
            if (value.isNullOrBlank()) p.remove(K.key) else p[K.key] = vault.seal(value.trim())
        }
    }

    /** Keys and tokens of the reader's own accounts, encrypted like the Google key. They are never part of a backup. */
    suspend fun setSecret(name: String, value: String?) { context.store.edit { p -> if (value.isNullOrBlank()) p.remove(K.secret(name)) else p[K.secret(name)] = vault.seal(value.trim()) } }
    suspend fun secret(name: String): String? = context.store.data.first()[K.secret(name)]?.let(vault::open)

    suspend fun googleKey(): String? = context.store.data.first()[K.key]?.let(vault::open)
}

/** Keeps the API key readable only by this app on this phone. */
object KeyVault : Vault {
    private const val ALIAS = "voxify-google-key"
    private const val MODE = "AES/GCM/NoPadding"

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    override fun seal(text: String): String {
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, secret()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = try {
        val data = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, data, 0, 12)) }
        String(cipher.doFinal(data, 12, data.size - 12))
    } catch (_: Exception) {
        null
    }
}
