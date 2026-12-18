package com.autonovel.collector.translation

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class TranslationResult {
    data class Success(val translatedText: String, val sourceLabel: String) : TranslationResult()
    data class NoApiKeyFallbackRequired(val message: String) : TranslationResult()
    data class Error(val message: String) : TranslationResult()
}

class HindiTranslationService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()
) {
    suspend fun translateEnglishToHindi(text: String, apiKey: String): TranslationResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext TranslationResult.NoApiKeyFallbackRequired(
                    "Google Cloud Translation API Key सेट नहीं है। Settings में API Key डालें।"
                )
            }
            if (text.isBlank()) {
                return@withContext TranslationResult.Error("अनुवाद के लिए Chapter Text खाली है।")
            }

            try {
                val translatedParts = ArrayList<String>()
                for (chunk in chunkText(text, maxChars = 3500)) {
                    val formBody = FormBody.Builder()
                        .add("q", chunk)
                        .add("source", "en")
                        .add("target", "hi")
                        .add("format", "text")
                        .build()
                    val url = "https://translation.googleapis.com/language/translate/v2?key=${Uri.encode(cleanKey)}"
                    val request = Request.Builder().url(url).post(formBody).build()
                    client.newCall(request).execute().use { response ->
                        val responseBody = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            val message = parseApiError(responseBody) ?: "HTTP ${response.code}"
                            return@withContext TranslationResult.Error("Translation API त्रुटि: $message")
                        }
                        val translations = JSONObject(responseBody)
                            .getJSONObject("data")
                            .getJSONArray("translations")
                        if (translations.length() == 0) {
                            return@withContext TranslationResult.Error("Translation API से कोई अनुवाद प्राप्त नहीं हुआ।")
                        }
                        translatedParts.add(unescapeHtmlEntities(translations.getJSONObject(0).optString("translatedText")))
                    }
                }
                TranslationResult.Success(
                    translatedText = translatedParts.joinToString("\n\n"),
                    sourceLabel = "Google Cloud Translation API (en -> hi)"
                )
            } catch (error: Exception) {
                TranslationResult.Error("अनुवाद विफल रहा: ${error.localizedMessage ?: error.javaClass.simpleName}")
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

    private fun parseApiError(jsonBody: String): String? = try {
        JSONObject(jsonBody).optJSONObject("error")?.optString("message")
    } catch (_: Exception) {
        null
    }

    private fun unescapeHtmlEntities(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    companion object {
        fun openGoogleTranslateWeb(context: Context, sampleText: String = "") {
            val snippet = Uri.encode(sampleText.take(1500))
            val uri = Uri.parse("https://translate.google.com/?sl=en&tl=hi&text=$snippet&op=translate")
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
