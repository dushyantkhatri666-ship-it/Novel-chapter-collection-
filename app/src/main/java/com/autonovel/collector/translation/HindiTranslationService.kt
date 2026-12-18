package com.autonovel.collector.translation

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class TranslationResult {
    data class Success(val translatedText: String, val sourceLabel: String) : TranslationResult()
    data class NoApiKeyFallbackRequired(val message: String) : TranslationResult()
    data class Error(val message: String) : TranslationResult()
}

/** Offline-capable English to Hindi translation. The model downloads on first use. */
class HindiTranslationService {
    suspend fun translateEnglishToHindi(text: String, apiKey: String = ""): TranslationResult =
        withContext(Dispatchers.IO) {
            if (text.isBlank()) {
                return@withContext TranslationResult.Error("अनुवाद के लिए Chapter Text खाली है।")
            }

            val translator = Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.HINDI)
                    .build()
            )
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                val translatedParts = ArrayList<String>()
                for (chunk in chunkText(text, maxChars = 3500)) {
                    translatedParts.add(translator.translate(chunk).await())
                }
                TranslationResult.Success(
                    translatedText = translatedParts.joinToString("\n\n"),
                    sourceLabel = "Google ML Kit On-device Translation (English to Hindi)"
                )
            } catch (error: Exception) {
                TranslationResult.Error(
                    "हिंदी अनुवाद विफल: ${error.localizedMessage ?: error.javaClass.simpleName}. पहली बार भाषा मॉडल डाउनलोड करने के लिए इंटरनेट चालू रखें।"
                )
            } finally {
                translator.close()
            }
        }

    private fun chunkText(input: String, maxChars: Int): List<String> {
        if (input.length <= maxChars) return listOf(input)
        val result = mutableListOf<String>()
        var start = 0
        while (start < input.length) {
            var end = (start + maxChars).coerceAtMost(input.length)
            if (end < input.length) {
                val newlineIndex = input.lastIndexOf('\n', end)
                val spaceIndex = input.lastIndexOf(' ', end)
                end = when {
                    newlineIndex > start + maxChars / 2 -> newlineIndex + 1
                    spaceIndex > start + maxChars / 2 -> spaceIndex + 1
                    else -> end
                }
            }
            result.add(input.substring(start, end))
            start = end
        }
        return result
    }

    companion object {
        fun openGoogleTranslateWeb(context: Context, sampleText: String = "") {
            val snippet = Uri.encode(sampleText.take(1500))
            val uri = Uri.parse("https://translate.google.com/?sl=en&tl=hi&text=$snippet&op=translate")
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
