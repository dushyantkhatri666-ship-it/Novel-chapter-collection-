package com.autonovel.collector.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.autonovel.collector.AutoNovelApp
import com.autonovel.collector.collector.ChapterNavigationHelper
import com.autonovel.collector.data.CollectedChapterEntity
import com.autonovel.collector.data.CollectionJobEntity
import com.autonovel.collector.data.JobStatus
import com.autonovel.collector.export.TxtExporter
import com.autonovel.collector.security.SecureSettingsManager
import com.autonovel.collector.translation.HindiTranslationService
import com.autonovel.collector.translation.TranslationResult
import com.autonovel.collector.worker.NovelCollectionWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.security.MessageDigest

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AutoNovelApp
    private val dao = app.database.novelDao()
    private val settings = SecureSettingsManager(application)
    private val navigationHelper = ChapterNavigationHelper()
    private val translationService = HindiTranslationService()

    private val _activeJobId = MutableStateFlow(
        generateJobId("", 1, 1)
    )
    val activeJobId: StateFlow<String> = _activeJobId.asStateFlow()

    val activeJob: StateFlow<CollectionJobEntity?> = _activeJobId
        .flatMapLatest { id -> dao.observeJobById(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val savedChapterCount: StateFlow<Int> = _activeJobId
        .flatMapLatest { id -> dao.observeChapterCount(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val savedChapters: StateFlow<List<CollectedChapterEntity>> = _activeJobId
        .flatMapLatest { id -> dao.observeChaptersForJob(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _statusBanner = MutableStateFlow(
        "तैयार। केवल अपनी, Public Domain या स्पष्ट अनुमति प्राप्त सामग्री के लिए Auto Collection सक्षम करें।"
    )
    val statusBanner: StateFlow<String> = _statusBanner.asStateFlow()

    init {
        // Restore the most recently updated job when the app process is recreated.
        viewModelScope.launch {
            dao.observeAllJobs().collect { jobs ->
                if (jobs.isNotEmpty() && dao.getJobById(_activeJobId.value) == null) {
                    _activeJobId.value = jobs.first().jobId
                }
            }
        }
    }

    fun getSavedApiKey(): String = settings.getApiKey()
    fun hasApiKey(): Boolean = settings.hasApiKey()
    fun isAuthConfirmed(): Boolean = settings.isAuthConfirmed()

    fun saveApiKey(apiKey: String) {
        settings.saveApiKey(apiKey)
        _statusBanner.value = if (apiKey.isNotBlank()) {
            "Google Cloud Translation API Key सुरक्षित रूप से सेव हो गई।"
        } else {
            "API Key हटा दी गई। बिना API Key के Google Translate वेब विकल्प उपलब्ध रहेगा।"
        }
    }

    fun setAuthConfirmed(confirmed: Boolean) {
        settings.setAuthConfirmed(confirmed)
        viewModelScope.launch {
            val current = dao.getJobById(_activeJobId.value)
            if (current != null) {
                dao.updateJob(current.copy(authorizationConfirmed = confirmed))
            }
        }
    }

    fun startAllChapters(
        novelTitle: String,
        sourceUrl: String,
        startChapter: Int,
        endChapter: Int,
        authConfirmed: Boolean
    ) {
        val cleanTitle = novelTitle.trim().ifBlank { "Untitled Novel" }
        val cleanUrl = sourceUrl.trim()
        val safeStart = startChapter.coerceAtLeast(1)
        val safeEnd = endChapter.coerceAtLeast(safeStart)

        settings.setAuthConfirmed(authConfirmed)
        if (!authConfirmed) {
            _statusBanner.value =
                "कृपया पहले पुष्टि करें कि आपके पास इस सामग्री के लिए अनुमति/अधिकार है (अपनी या Public Domain / Authorized सामग्री)।"
            return
        }
        if (!cleanUrl.startsWith("https://")) {
            _statusBanner.value = "कृपया अनुमति प्राप्त स्रोत का वैध HTTPS URL दर्ज करें।"
            return
        }

        val jobId = generateJobId(cleanUrl, safeStart, safeEnd)
        _activeJobId.value = jobId

        viewModelScope.launch {
            val existing = dao.getJobById(jobId)
            val resumeChapter = existing?.currentChapter?.coerceIn(safeStart, safeEnd) ?: safeStart
            val jobEntity = CollectionJobEntity(
                jobId = jobId,
                novelTitle = cleanTitle,
                sourceUrl = cleanUrl,
                startChapter = safeStart,
                endChapter = safeEnd,
                currentChapter = resumeChapter,
                status = JobStatus.RUNNING,
                authorizationConfirmed = true,
                lastMessage = "Chapter $resumeChapter से लगातार प्रोसेसिंग शुरू की जा रही है..."
            )
            dao.upsertJob(jobEntity)
            NovelCollectionWorker.enqueueJob(getApplication(), jobId)
            _statusBanner.value = if (settings.hasApiKey()) {
                "Auto Collection शुरू हो गया (Chapter $resumeChapter से $safeEnd)।"
            } else {
                "Job सेव हो गया। स्वचालित अनुवाद के लिए Cloud Translation API Key जोड़ें; API के बिना केवल मूल English टेक्स्ट सेव होगा।"
            }
        }
    }

    fun pauseCollection() {
        val jobId = _activeJobId.value
        NovelCollectionWorker.cancelJobWork(getApplication(), jobId)
        viewModelScope.launch {
            val current = dao.getJobById(jobId) ?: return@launch
            dao.updateJob(
                current.copy(
                    status = JobStatus.PAUSED,
                    lastMessage = "प्रक्रिया रोकी गई (Paused) — Chapter ${current.currentChapter} पर सुरक्षित।"
                )
            )
            _statusBanner.value = "प्रक्रिया Pause कर दी गई है। Resume दबाकर वहीं से जारी रखें।"
        }
    }

    fun resumeCollection() {
        val jobId = _activeJobId.value
        viewModelScope.launch {
            val current = dao.getJobById(jobId)
            if (current == null) {
                _statusBanner.value = "कोई सक्रिय Job नहीं मिला। पहले Start All Chapters दबाएं।"
                return@launch
            }
            if (!current.authorizationConfirmed) {
                _statusBanner.value = "अनुमति Checkboxtick करें।"
                return@launch
            }
            dao.updateJob(
                current.copy(
                    status = JobStatus.RUNNING,
                    lastMessage = "Chapter ${current.currentChapter} से Resume किया जा रहा है..."
                )
            )
            NovelCollectionWorker.enqueueJob(getApplication(), jobId)
            _statusBanner.value = if (settings.hasApiKey()) {
                "Chapter ${current.currentChapter} से Collection और Hindi Translation Resume हो गया।"
            } else {
                "Chapter ${current.currentChapter} से Collection Resume हो गया। API Key नहीं है, इसलिए मूल टेक्स्ट सेव होगा।"
            }
        }
    }

    /**
     * Extracts text currently visible in the WebView (for user-authorized / permitted pages),
     * translates to Hindi via Cloud Translation API if key is set, and saves without duplicates.
     */
    fun extractAndSaveCurrentWebViewContent(
        chapterNumber: Int,
        rawHtmlOrText: String
    ) {
        val jobId = _activeJobId.value
        viewModelScope.launch {
            val job = dao.getJobById(jobId)
            if (job == null) {
                _statusBanner.value = "पहले Novel विवरण सेव करें या Start दबाएं।"
                return@launch
            }
            if (!job.authorizationConfirmed) {
                _statusBanner.value = "केवल अपनी, Public Domain या अधिकृत सामग्री सेव करने की अनुमति सक्रिय करें।"
                return@launch
            }
            if (dao.chapterExists(jobId, chapterNumber)) {
                _statusBanner.value = "Chapter $chapterNumber पहले से सेव है (Duplicate Prevention सक्रिय)।"
                return@launch
            }

            val extracted = navigationHelper.parseChapterPayload(rawHtmlOrText, chapterNumber)
            if (extracted == null || extracted.chapterText.isBlank()) {
                _statusBanner.value = "पेज से Chapter $chapterNumber का टेक्स्ट नहीं मिल सका।"
                return@launch
            }

            val apiKey = settings.getApiKey()
            val (hindiText, sourceLabel) = if (apiKey.isNotBlank()) {
                when (val res = translationService.translateEnglishToHindi(extracted.chapterText, apiKey)) {
                    is TranslationResult.Success -> res.translatedText to res.sourceLabel
                    is TranslationResult.Error -> {
                        _statusBanner.value = res.message
                        return@launch
                    }
                    is TranslationResult.NoApiKeyFallbackRequired -> {
                        _statusBanner.value = res.message
                        return@launch
                    }
                }
            } else {
                // If no API key, save raw English text marked for manual Google Translate Web fallback
                extracted.chapterText to "Original English — not translated"
            }

            val entity = CollectedChapterEntity(
                jobId = jobId,
                chapterNumber = chapterNumber,
                chapterTitle = extracted.chapterTitle,
                originalText = extracted.chapterText,
                hindiTranslation = hindiText,
                translationSource = sourceLabel
            )
            val insertedId = dao.insertChapterIfNotExists(entity)
            if (insertedId != -1L) {
                val nextCh = (chapterNumber + 1).coerceAtMost(job.endChapter)
                dao.updateJob(
                    job.copy(
                        currentChapter = nextCh,
                        lastMessage = "WebView से Chapter $chapterNumber सेव हो गया।"
                    )
                )
                _statusBanner.value = "Chapter $chapterNumber (${extracted.chapterTitle}) सुरक्षित रूप से सेव हो गया।"
            } else {
                _statusBanner.value = "Chapter $chapterNumber पहले से मौजूद है।"
            }
        }
    }

    fun saveManualHindiTranslation(
        chapterNumber: Int,
        rawHtmlOrText: String,
        hindiTranslation: String
    ) {
        val jobId = _activeJobId.value
        viewModelScope.launch {
            val job = dao.getJobById(jobId)
            if (job == null || !job.authorizationConfirmed) {
                _statusBanner.value = "पहले अधिकृत Novel Job शुरू करें।"
                return@launch
            }
            if (hindiTranslation.isBlank()) {
                _statusBanner.value = "हिंदी अनुवाद खाली है।"
                return@launch
            }
            val extracted = navigationHelper.parseChapterPayload(rawHtmlOrText, chapterNumber)
            if (extracted == null || extracted.chapterText.isBlank()) {
                _statusBanner.value = "पेज से Chapter $chapterNumber का मूल टेक्स्ट नहीं मिला।"
                return@launch
            }
            val updated = dao.updateChapterTranslation(
                jobId,
                chapterNumber,
                hindiTranslation.trim(),
                "Manual Hindi translation (Google Translate Web)"
            )
            val saved = if (updated > 0) {
                true
            } else {
                dao.insertChapterIfNotExists(
                    CollectedChapterEntity(
                        jobId = jobId,
                        chapterNumber = chapterNumber,
                        chapterTitle = extracted.chapterTitle,
                        originalText = extracted.chapterText,
                        hindiTranslation = hindiTranslation.trim(),
                        translationSource = "Manual Hindi translation (Google Translate Web)"
                    )
                ) != -1L
            }
            if (saved) {
                val nextChapter = (chapterNumber + 1).coerceAtMost(job.endChapter)
                dao.updateJob(job.copy(currentChapter = nextChapter, lastMessage = "Chapter $chapterNumber हिंदी अनुवाद सहित सेव हो गया।"))
                _statusBanner.value = "Chapter $chapterNumber का हिंदी अनुवाद सेव हो गया।"
            } else {
                _statusBanner.value = "Chapter $chapterNumber सेव नहीं हो सका। दोबारा कोशिश करें।"
            }
        }
    }

    fun exportToTxt(uri: Uri) {
        val jobId = _activeJobId.value
        viewModelScope.launch {
            val job = dao.getJobById(jobId)
            if (job == null) {
                _statusBanner.value = "एक्सपोर्ट करने के लिए कोई Novel Job नहीं मिला।"
                return@launch
            }
            val chapters = dao.getChaptersForJob(jobId)
            if (chapters.isEmpty()) {
                _statusBanner.value = "अभी तक कोई Chapter सेव नहीं हुआ है।"
                return@launch
            }
            val result = TxtExporter.exportChaptersToUri(getApplication(), uri, job, chapters)
            _statusBanner.value = result.fold(
                onSuccess = { count -> "$count Chapters एक TXT फाइल में सफलतापूर्वक सेव हो गए!" },
                onFailure = { err -> "TXT एक्सपोर्ट त्रुटि: ${err.localizedMessage}" }
            )
        }
    }

    private fun generateJobId(url: String, start: Int, end: Int): String {
        val raw = "${url.trim()}|$start|$end"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}
