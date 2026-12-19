package com.autonovel.collector.collector

import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class ExtractedChapter(
    val chapterNumber: Int,
    val chapterTitle: String,
    val chapterText: String,
    val nextChapterUrl: String?
)

/** Fetches only user-owned, public-domain, or explicitly authorized chapter endpoints. */
class ChapterNavigationHelper(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    fun buildCandidateChapterUrls(baseNovelUrl: String, chapterNumber: Int): List<String> {
        require(chapterNumber > 0) { "chapterNumber must be positive" }
        val trimmed = baseNovelUrl.trim()
        val parsed = Uri.parse(trimmed)
        val cleanNoQuery = buildString {
            parsed.scheme?.let { append("$it://") }
            parsed.authority?.let { append(it) }
            parsed.path?.let { path ->
                append(path.replace(Regex("/chapter[-_/]?\\d+/?$", RegexOption.IGNORE_CASE), ""))
            }
        }.trimEnd('/')

        val candidates = linkedSetOf<String>()
        if (trimmed.contains("{chapter}", ignoreCase = true)) {
            candidates.add(trimmed.replace("{chapter}", chapterNumber.toString(), ignoreCase = true))
        }
        if (trimmed.contains("chapter=", ignoreCase = true)) {
            candidates.add(trimmed.replace(Regex("chapter=\\d+", RegexOption.IGNORE_CASE), "chapter=$chapterNumber"))
        }
        candidates.add("$cleanNoQuery/chapter-$chapterNumber")
        candidates.add("$cleanNoQuery/chapter/$chapterNumber")
        candidates.add("$cleanNoQuery?chapter=$chapterNumber")
        return candidates.filter { it.startsWith("https://") }
    }

    fun fetchPermittedChapter(
        baseNovelUrl: String,
        chapterNumber: Int,
        providedHtmlOrJson: String? = null,
        sessionCookie: String? = null,
        refererUrl: String? = null
    ): ExtractedChapter? {
        if (!providedHtmlOrJson.isNullOrBlank()) {
            return parseChapterPayload(providedHtmlOrJson, chapterNumber)
        }

        for (url in buildCandidateChapterUrls(baseNovelUrl, chapterNumber)) {
            try {
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                if (!sessionCookie.isNullOrBlank()) requestBuilder.header("Cookie", sessionCookie)
                if (!refererUrl.isNullOrBlank()) requestBuilder.header("Referer", refererUrl)
                val request = requestBuilder.build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        val parsed = parseChapterPayload(body, chapterNumber)
                        if (parsed != null && parsed.chapterText.isNotBlank()) return parsed
                    }
                }
            } catch (_: Exception) {
                // A failed candidate is skipped; access controls are never bypassed.
            }
        }
        return null
    }

    fun fetchPermittedChapterUrl(url: String, chapterNumber: Int, sessionCookie: String? = null, refererUrl: String? = null): ExtractedChapter? {
        if (!url.startsWith("https://")) return null
        return try {
            val builder = Request.Builder().url(url)
                .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            if (!sessionCookie.isNullOrBlank()) builder.header("Cookie", sessionCookie)
            if (!refererUrl.isNullOrBlank()) builder.header("Referer", refererUrl)
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()?.let { parseChapterPayload(it, chapterNumber) }
            }
        } catch (_: Exception) { null }
    }

    fun parseChapterPayload(rawPayload: String, chapterNumber: Int): ExtractedChapter? {
        val trimmed = rawPayload.trim()
        if (trimmed.startsWith("{")) {
            return try {
                val json = JSONObject(trimmed)
                val title = json.optString("title").ifBlank {
                    json.optString("chapterTitle").ifBlank { "Chapter $chapterNumber" }
                }
                val content = json.optString("content").ifBlank {
                    json.optString("text").ifBlank { json.optString("body") }
                }
                val nextUrl = json.optString("nextUrl").takeIf { it.isNotBlank() }
                val cleanText = stripHtmlToCleanText(content)
                if (cleanText.isBlank()) null else ExtractedChapter(chapterNumber, title, cleanText, nextUrl)
            } catch (_: Exception) {
                null
            }
        }

        val lower = trimmed.lowercase()
        if ((lower.contains("cloudflare") && lower.contains("challenge")) ||
            lower.contains("paywall") || lower.contains("subscribe to unlock") ||
            lower.contains("sign in to continue")
        ) return null

        val title = extractTitleFromHtml(trimmed) ?: "Chapter $chapterNumber"
        val body = extractBodyTextFromHtml(trimmed)
        if (body.isBlank()) return null
        return ExtractedChapter(chapterNumber, title.trim(), body.trim(), null)
    }

    private fun extractTitleFromHtml(html: String): String? {
        val patterns = listOf(
            "<h1[^>]*>(.*?)</h1>",
            "<title[^>]*>(.*?)</title>"
        )
        for (pattern in patterns) {
            val matcher = Pattern.compile(pattern, Pattern.DOTALL or Pattern.CASE_INSENSITIVE).matcher(html)
            if (matcher.find()) {
                val value = stripHtmlToCleanText(matcher.group(1).orEmpty())
                if (value.isNotBlank()) return value.take(140)
            }
        }
        return null
    }

    private fun extractBodyTextFromHtml(html: String): String {
        var content = html
            .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<nav[^>]*>.*?</nav>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<footer[^>]*>.*?</footer>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")

        val article = Pattern.compile("<article[^>]*>(.*?)</article>", Pattern.DOTALL or Pattern.CASE_INSENSITIVE)
            .matcher(content)
        if (article.find()) content = article.group(1) ?: content

        content = content
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n\n")
            .replace(Regex("</h[1-6]\\s*>", RegexOption.IGNORE_CASE), "\n\n")
        return stripHtmlToCleanText(content)
    }

    private fun stripHtmlToCleanText(htmlFragment: String): String = htmlFragment
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}
