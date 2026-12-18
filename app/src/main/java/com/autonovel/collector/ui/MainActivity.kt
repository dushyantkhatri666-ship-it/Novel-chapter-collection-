package com.autonovel.collector.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.autonovel.collector.R
import com.autonovel.collector.data.JobStatus
import com.autonovel.collector.databinding.ActivityMainBinding
import com.autonovel.collector.translation.HindiTranslationService
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val createTxtFileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToTxt(uri)
        } else {
            Toast.makeText(this, "TXT फाइल चयन रद्द किया गया।", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupDefaultTestValues()
        setupWebView()
        setupListeners()
        observeState()
    }

    private fun setupDefaultTestValues() {
        binding.etNovelTitle.setText("")
        binding.etNovelUrl.setText("")
        binding.etStartChapter.setText("1")
        binding.etEndChapter.setText("1")
        binding.cbAuthorization.isChecked = viewModel.isAuthConfirmed()
        updateApiKeyBadge()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        binding.webView.settings.javaScriptEnabled = true
        binding.webView.settings.domStorageEnabled = true
        binding.webView.webViewClient = WebViewClient()
        binding.webView.webChromeClient = WebChromeClient()

        val initialUrl = binding.etNovelUrl.text?.toString()?.trim().orEmpty()
        if (initialUrl.isNotEmpty()) {
            binding.webView.loadUrl(initialUrl)
        }
    }

    private fun setupListeners() {
        binding.btnSettingsApiKey.setOnClickListener {
            showApiKeyDialog()
        }

        binding.btnLoadUrl.setOnClickListener {
            val url = binding.etNovelUrl.text?.toString()?.trim().orEmpty()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                binding.webView.loadUrl(url)
            } else {
                Toast.makeText(this, "कृपया मान्य URL (https://...) दर्ज करें।", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnStartAll.setOnClickListener {
            val title = binding.etNovelTitle.text?.toString().orEmpty()
            val url = binding.etNovelUrl.text?.toString().orEmpty()
            val startCh = binding.etStartChapter.text?.toString()?.toIntOrNull() ?: 1
            val endCh = binding.etEndChapter.text?.toString()?.toIntOrNull() ?: 1
            val authConfirmed = binding.cbAuthorization.isChecked

            viewModel.startAllChapters(title, url, startCh, endCh, authConfirmed)
        }

        binding.btnPause.setOnClickListener {
            viewModel.pauseCollection()
        }

        binding.btnResume.setOnClickListener {
            viewModel.resumeCollection()
        }

        binding.btnSaveWebViewChapter.setOnClickListener {
            val currentCh = viewModel.activeJob.value?.currentChapter
                ?: binding.etStartChapter.text?.toString()?.toIntOrNull()
                ?: 1

            binding.webView.evaluateJavascript(
                "(function() { return document.body ? document.body.innerText : ''; })();"
            ) { rawResult ->
                val pageText = unescapeJsString(rawResult ?: "")
                if (pageText.isBlank()) {
                    Toast.makeText(this, "WebView में अभी कोई टेक्स्ट नहीं मिला।", Toast.LENGTH_SHORT).show()
                } else if (viewModel.hasApiKey()) {
                    viewModel.extractAndSaveCurrentWebViewContent(currentCh, pageText)
                } else {
                    showManualTranslationDialog(currentCh, pageText)
                }
            }
        }

        binding.btnGoogleTranslateWeb.setOnClickListener {
            binding.webView.evaluateJavascript(
                "(function() { return document.body ? document.body.innerText : ''; })();"
            ) { rawResult ->
                val pageText = unescapeJsString(rawResult ?: "")
                HindiTranslationService.openGoogleTranslateWeb(this, pageText)
            }
        }

        binding.btnExportTxt.setOnClickListener {
            val titleSlug = (binding.etNovelTitle.text?.toString() ?: "Novel")
                .take(35)
                .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                .trim('_')
                .ifBlank { "AutoNovel" }
            createTxtFileLauncher.launch("${titleSlug}_Hindi.txt")
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.statusBanner.collect { msg ->
                        binding.tvStatusBanner.text = msg
                    }
                }

                launch {
                    viewModel.savedChapterCount.collect { count ->
                        binding.tvSavedCount.text = getString(R.string.label_saved_chapters, count)
                        binding.btnExportTxt.isEnabled = count > 0
                    }
                }

                launch {
                    viewModel.activeJob.collect { job ->
                        if (job == null) {
                            binding.progressBar.max = 1
                            binding.progressBar.progress = 0
                            binding.tvCurrentChapter.text = getString(R.string.label_current_chapter, 1, 1)
                            binding.tvJobDetail.text = getString(R.string.status_idle)
                            binding.btnPause.isEnabled = false
                            binding.btnResume.isEnabled = false
                            return@collect
                        }

                        val totalChapters = (job.endChapter - job.startChapter + 1).coerceAtLeast(1)
                        val completedSteps = if (job.status == JobStatus.COMPLETED) {
                            totalChapters
                        } else {
                            (job.currentChapter - job.startChapter).coerceIn(0, totalChapters)
                        }
                        binding.progressBar.max = totalChapters
                        binding.progressBar.progress = completedSteps

                        binding.tvCurrentChapter.text = getString(
                            R.string.label_current_chapter,
                            job.currentChapter,
                            job.endChapter
                        )
                        binding.tvJobDetail.text = "[${job.status.name}] ${job.lastMessage}"

                        val isRunning = job.status == JobStatus.RUNNING || job.status == JobStatus.WAITING_NETWORK
                        binding.btnPause.isEnabled = isRunning
                        binding.btnResume.isEnabled = !isRunning && job.status != JobStatus.COMPLETED

                        // Show manual Google Translate fallback button prominently when API Key is missing
                        binding.btnGoogleTranslateWeb.visibility =
                            if (viewModel.hasApiKey()) View.VISIBLE else View.VISIBLE
                    }
                }
            }
        }
    }

    private fun showManualTranslationDialog(chapterNumber: Int, sourceText: String) {
        val input = EditText(this).apply {
            hint = "यहाँ Google Translate से मिला हिंदी अनुवाद पेस्ट करें"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(false)
            minLines = 5
            maxLines = 12
            gravity = android.view.Gravity.TOP
        }
        AlertDialog.Builder(this)
            .setTitle("Chapter $chapterNumber — हिंदी अनुवाद")
            .setMessage("Google Translate Web में अनुवाद करें, फिर हिंदी टेक्स्ट यहाँ पेस्ट करके सेव करें।")
            .setView(input)
            .setPositiveButton("हिंदी अनुवाद सेव करें") { _, _ ->
                viewModel.saveManualHindiTranslation(chapterNumber, sourceText, input.text?.toString().orEmpty())
            }
            .setNegativeButton(getString(R.string.action_cancel), null)
            .show()
    }

    private fun showApiKeyDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_api_key)
            setText(viewModel.getSavedApiKey())
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.title_api_key_dialog))
            .setMessage(getString(R.string.msg_api_key_dialog))
            .setView(input)
            .setPositiveButton(getString(R.string.action_save)) { _, _ ->
                viewModel.saveApiKey(input.text?.toString().orEmpty())
                updateApiKeyBadge()
            }
            .setNeutralButton(getString(R.string.action_google_translate_web)) { _, _ ->
                HindiTranslationService.openGoogleTranslateWeb(this)
            }
            .setNegativeButton(getString(R.string.action_cancel), null)
            .show()
    }

    private fun updateApiKeyBadge() {
        binding.tvApiKeyStatus.text = if (viewModel.hasApiKey()) {
            getString(R.string.api_key_configured)
        } else {
            getString(R.string.api_key_missing_fallback)
        }
    }

    private fun unescapeJsString(raw: String): String {
        if (raw == "null" || raw.isBlank()) return ""
        return try {
            org.json.JSONArray("[$raw]").optString(0, "")
        } catch (_: Exception) {
            raw.trim().removeSurrounding("\"")
        }
    }
}
