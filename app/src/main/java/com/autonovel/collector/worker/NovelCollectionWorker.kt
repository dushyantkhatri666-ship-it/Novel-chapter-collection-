package com.autonovel.collector.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.webkit.CookieManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.autonovel.collector.AutoNovelApp
import com.autonovel.collector.R
import com.autonovel.collector.collector.ChapterNavigationHelper
import com.autonovel.collector.data.CollectedChapterEntity
import com.autonovel.collector.data.JobStatus
import com.autonovel.collector.security.SecureSettingsManager
import com.autonovel.collector.translation.HindiTranslationService
import com.autonovel.collector.translation.TranslationResult
import kotlinx.coroutines.delay
import java.util.UUID

class NovelCollectionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val app = appContext as AutoNovelApp
    private val dao = app.database.novelDao()
    private val settings = SecureSettingsManager(appContext)
    private val navigationHelper = ChapterNavigationHelper()
    private val translationService = HindiTranslationService()

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val job = dao.getJobById(jobId) ?: return Result.failure()

        if (!job.authorizationConfirmed) {
            dao.updateJob(
                job.copy(
                    status = JobStatus.PAUSED,
                    lastMessage = "अनुमति पुष्टि आवश्यक है। केवल अपनी, Public Domain या अधिकृत सामग्री के लिए Auto Collection सक्षम है।"
                )
            )
            return Result.success()
        }

        // ML Kit downloads the Hindi language model on first use; no API key is required.
        val apiKey = ""

        setForegroundAsync(createForegroundInfo(job.novelTitle, job.currentChapter, job.endChapter))

        var current = job.currentChapter.coerceAtLeast(job.startChapter)
        dao.updateJob(
            job.copy(
                status = JobStatus.RUNNING,
                lastMessage = "Chapter $current से प्रोसेसिंग शुरू..."
            )
        )

        while (current <= job.endChapter) {
            if (isStopped) {
                val latest = dao.getJobById(jobId)
                if (latest != null && latest.status == JobStatus.RUNNING) {
                    dao.updateJob(
                        latest.copy(
                            currentChapter = current,
                            status = JobStatus.WAITING_NETWORK,
                            lastMessage = "इंटरनेट/बैकग्राउंड रुकावट — Chapter $current पर प्रगति सुरक्षित रखी गई।"
                        )
                    )
                }
                return Result.retry()
            }

            val latestJob = dao.getJobById(jobId) ?: return Result.failure()
            if (!latestJob.authorizationConfirmed || latestJob.status == JobStatus.PAUSED) {
                return Result.success()
            }

            // Duplicate prevention check before fetching/translating
            if (dao.chapterExists(jobId, current)) {
                val skippedChapter = current
                current++
                val completedAll = current > latestJob.endChapter
                dao.updateJob(
                    latestJob.copy(
                        currentChapter = if (completedAll) latestJob.endChapter else current,
                        status = if (completedAll) JobStatus.COMPLETED else JobStatus.RUNNING,
                        lastMessage = if (completedAll) {
                            "सभी Chapters पहले से सेव थे या पूरे हो चुके हैं। TXT एक्सपोर्ट करें।"
                        } else {
                            "Chapter $skippedChapter पहले से सेव है (Duplicate skipped)।"
                        }
                    )
                )
                continue
            }

            dao.updateJob(
                latestJob.copy(
                    currentChapter = current,
                    status = JobStatus.RUNNING,
                    lastMessage = "Chapter $current / ${latestJob.endChapter} लोड और एक्सट्रैक्ट हो रहा है..."
                )
            )
            updateNotification(latestJob.novelTitle, current, latestJob.endChapter)

            // Reuse only cookies already issued by the site to this app's WebView.
            // If the user completes a site's normal verification in WebView and resumes,
            // the refreshed session cookie is available to these ordinary HTTP requests.
            val webViewCookie = try {
                CookieManager.getInstance().getCookie(latestJob.sourceUrl)
            } catch (_: Exception) {
                null
            }
            val savedTocJson = applicationContext.getSharedPreferences("toc_links", Context.MODE_PRIVATE).getString(jobId, null)
            val tocUrls = savedTocJson?.let { raw ->
                runCatching {
                    val array = org.json.JSONArray(raw)
                    Array(array.length()) { index -> array.getString(index) }
                }.getOrNull()
            }
            val tocUrl = tocUrls?.getOrNull(current - latestJob.startChapter)
            val extracted = if (!tocUrl.isNullOrBlank()) {
                navigationHelper.fetchPermittedChapterUrl(tocUrl, current, webViewCookie, latestJob.sourceUrl)
            } else {
                navigationHelper.fetchPermittedChapter(latestJob.sourceUrl, current, sessionCookie=webViewCookie, refererUrl=latestJob.sourceUrl)
            }
            if (extracted == null) {
                dao.updateJob(
                    latestJob.copy(
                        currentChapter = current,
                        status = JobStatus.PAUSED,
                        lastMessage = "Chapter $current ऐप से लोड नहीं हो पाया। इसका अर्थ CAPTCHA/Verification होना जरूरी नहीं है। Chapter URL, पेज का लोड होना, नेटवर्क या साइट का JavaScript-आधारित पेज कारण हो सकता है। Chrome में पेज खुल रहा हो तो भी ऐप का HTTP fetch अलग होता है। प्रगति Chapter $current पर सुरक्षित है; URL/लोडिंग समस्या जाँचें।"
                    )
                )
                return Result.success()
            }

            val inserted = dao.insertChapterIfNotExists(
                CollectedChapterEntity(jobId=jobId, chapterNumber=current, chapterTitle=extracted.chapterTitle,
                    originalText=extracted.chapterText, hindiTranslation="", translationSource="मूल पाठ सुरक्षित; हिंदी अनुवाद बाकी")
            )
            if (inserted == -1L) { current++; continue }
            when (val transResult = translationService.translateEnglishToHindi(extracted.chapterText, apiKey)) {
                is TranslationResult.Success -> {
                    dao.updateChapterTranslation(jobId, current, transResult.translatedText, transResult.sourceLabel)
                    val nextChapter = current + 1
                    val completedAll = nextChapter > latestJob.endChapter
                    dao.updateJob(latestJob.copy(currentChapter=if (completedAll) latestJob.endChapter else nextChapter,
                        status=if (completedAll) JobStatus.COMPLETED else JobStatus.RUNNING,
                        lastMessage=if (completedAll) "सभी Chapters पूरे हुए! अब TXT एक्सपोर्ट करें।" else "Chapter $current हिंदी में सेव हो गया। अगले Chapter $nextChapter पर बढ़ रहे हैं..."))
                    current = nextChapter
                    delay(450L)
                }
                is TranslationResult.NoApiKeyFallbackRequired -> {
                    dao.updateJob(latestJob.copy(currentChapter=current, status=JobStatus.PAUSED, lastMessage="Chapter $current का मूल पाठ सुरक्षित है; अनुवाद बाकी: " + transResult.message))
                    return Result.success()
                }
                is TranslationResult.Error -> {
                    dao.updateJob(latestJob.copy(currentChapter=current, status=JobStatus.PAUSED, lastMessage="Chapter $current का मूल पाठ सुरक्षित है, अनुवाद विफल: " + transResult.message))
                    return Result.success()
                }
            }
        }

        return Result.success()
    }

    private fun createForegroundInfo(title: String, currentChapter: Int, endChapter: Int): ForegroundInfo {
        createChannelIfNeeded()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Auto Novel Collector")
            .setContentText("$title — Chapter $currentChapter / $endChapter")
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, currentChapter: Int, endChapter: Int) {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Auto Novel Collector")
            .setContentText("$title — Chapter $currentChapter / $endChapter")
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setOngoing(true)
            .build()
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Novel Collection Progress",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_JOB_ID = "key_job_id"
        private const val CHANNEL_ID = "auto_novel_collector_channel"
        private const val NOTIFICATION_ID = 43223

        fun uniqueWorkName(jobId: String): String = "novel_collection_work_$jobId"

        fun enqueueJob(context: Context, jobId: String, chapterUrls: Array<String>? = null): UUID {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()

            // Store the potentially large TOC URL list outside WorkManager Data (10 KB limit).
            if (!chapterUrls.isNullOrEmpty()) {
                val json = org.json.JSONArray().apply { chapterUrls.forEach { put(it) } }.toString()
                context.getSharedPreferences("toc_links", Context.MODE_PRIVATE)
                    .edit().putString(jobId, json).apply()
            }
            val data = androidx.work.Data.Builder().putString(KEY_JOB_ID, jobId).build()
            val request = androidx.work.OneTimeWorkRequestBuilder<NovelCollectionWorker>()
                .setInputData(data)
                .setConstraints(constraints)
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    15,
                    java.util.concurrent.TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(jobId),
                androidx.work.ExistingWorkPolicy.REPLACE,
                request
            )
            return request.id
        }

        fun cancelJobWork(context: Context, jobId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(jobId))
        }
    }
}
