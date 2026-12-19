package com.autonovel.collector.export

import android.content.Context
import android.net.Uri
import com.autonovel.collector.data.CollectedChapterEntity
import com.autonovel.collector.data.CollectionJobEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

object TxtExporter {
    suspend fun exportChaptersToUri(
        context: Context,
        uri: Uri,
        job: CollectionJobEntity,
        chapters: List<CollectedChapterEntity>
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val sorted = chapters.sortedBy { it.chapterNumber }
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext Result.failure(
                    IllegalStateException("आउटपुट फाइल स्ट्रीम नहीं खुल सकी।")
                )

            output.use { stream ->
                OutputStreamWriter(stream, StandardCharsets.UTF_8).use { writer ->
                    writer.appendLine("Novel: ${job.novelTitle}")
                    writer.appendLine("Source URL: ${job.sourceUrl}")
                    writer.appendLine("Range: Chapter ${job.startChapter} to ${job.endChapter}")
                    writer.appendLine("Total Saved Chapters: ${sorted.size}")
                    writer.appendLine("Language: Per-chapter status is shown in Translation Source")
                    writer.appendLine("============================================================")
                    writer.appendLine()

                    sorted.forEach { chapter ->
                        writer.appendLine("------------------------------------------------------------")
                        writer.appendLine("Chapter ${chapter.chapterNumber}: ${chapter.chapterTitle}")
                        writer.appendLine("Translation Status: ${chapter.translationSource}")
                        writer.appendLine("------------------------------------------------------------")
                        writer.appendLine()
                        writer.appendLine(chapter.hindiTranslation.ifBlank { "हिंदी अनुवाद उपलब्ध नहीं; मूल पाठ नीचे है।\n\n" + chapter.originalText })
                        writer.appendLine()
                        writer.appendLine()
                    }
                    writer.flush()
                }
            }
            Result.success(sorted.size)
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}
