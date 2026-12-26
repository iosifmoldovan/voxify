package ro.voxify.app.data

import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import ro.voxify.core.Lang

/** Translates between English and Romanian on the phone itself, after one download. */
class Translator {
    var instead: ((String) -> String)? = null
    private fun code(lang: Lang) = if (lang == Lang.EN) TranslateLanguage.ENGLISH else TranslateLanguage.ROMANIAN
    /** English comes with the library. */
    private val model by lazy { TranslateRemoteModel.Builder(TranslateLanguage.ROMANIAN).build() }

    suspend fun isReady() = instead != null || runCatching { RemoteModelManager.getInstance().isModelDownloaded(model).result() }.getOrDefault(false)
    suspend fun download() = runCatching { RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build()).result() }.onFailure { Log.w("Voxify", "The translation did not download", it) }.isSuccess

    suspend fun translate(text: String, from: Lang): String? = instead?.invoke(text) ?: runCatching {
        val to = if (from == Lang.EN) Lang.RO else Lang.EN
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(code(from)).setTargetLanguage(code(to)).build()).use { it.translate(text).result() }
    }.getOrNull()
}
