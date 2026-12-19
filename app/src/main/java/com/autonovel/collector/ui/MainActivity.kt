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
    // 0 = load novel URL, 1 = choose a chapter from TOC, 2 = save the open chapter
    private var guidedStep = 0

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
        binding.webView.settings.databaseEnabled = true
        binding.webView.settings.loadsImagesAutomatically = true
        binding.webView.settings.javaScriptCanOpenWindowsAutomatically = true
        binding.webView.settings.setSupportMultipleWindows(false)
        binding.webView.settings.useWideViewPort = true
        binding.webView.settings.loadWithOverviewMode = true
        binding.webView.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        binding.webView.isFocusable = true
        binding.webView.isFocusableInTouchMode = true
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webView, true)
        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                binding.tvStatusBanner.text = "वेबसाइट लोड हो रही है..."
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                binding.tvStatusBanner.text = "पेज खुल गया; वेबसाइट का चैप्टर कंटेंट तैयार होने की प्रतीक्षा करें..."
                // Many reading sites render chapter text after the initial page-finished callback.
                view?.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        binding.tvStatusBanner.text = "पेज तैयार है: ${url ?: "वेबसाइट"} — अब Chapter टेक्स्ट निकाल सकते हैं।"
                    }
                }, 1800)
            }
            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    binding.tvStatusBanner.text = "पेज लोड नहीं हुआ: ${error?.description ?: "नेटवर्क त्रुटि"}"
                }
            }
        }
        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress < 100) binding.tvStatusBanner.text = "वेबसाइट लोड हो रही है: $newProgress%"
                else binding.tvStatusBanner.text = "पेज लोड हो गया। Chapter खोलने के बाद Save Chapter दबाएँ।"
            }
        }

        val initialUrl = binding.etNovelUrl.text?.toString()?.trim().orEmpty()
        if (initialUrl.isNotEmpty()) {
            binding.webView.loadUrl(initialUrl)
        }
    }

    private fun setupListeners() {
        binding.btnGuidedUse.setOnClickListener {
            when (guidedStep) {
                0 -> {
                    val url = binding.etNovelUrl.text?.toString()?.trim().orEmpty()
                    if (!url.startsWith("https://")) {
                        Toast.makeText(this, "पहले Novel URL में https:// वाला लिंक डालें।", Toast.LENGTH_LONG).show()
                    } else {
                        binding.webView.loadUrl(url)
                        guidedStep = 1
                        binding.btnGuidedUse.text = "2. TOC से Chapter चुनें"
                        binding.tvStatusBanner.text = "वेबसाइट पूरी खुलने दें। फिर ऊपर वाला बटन दोबारा दबाएँ।"
                    }
                }
                1 -> {
                    binding.btnReadChapterList.performClick()
                }
                else -> {
                    binding.btnSaveWebViewChapter.performClick()
                    guidedStep = 1
                    binding.btnGuidedUse.text = "2. अगला Chapter चुनें"
                }
            }
        }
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
            val url = binding.etNovelUrl.text?.toString()?.trim().orEmpty()
            val count = binding.etEndChapter.text?.toString()?.toIntOrNull() ?: 0
            if (!url.startsWith("https://") || count !in 1..50) {
                Toast.makeText(this, "सही HTTPS TOC लिंक और 1 से 50 तक चैप्टर संख्या डालें।", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("सामग्री की अनुमति")
                .setMessage("क्या यह आपकी अपनी, Public Domain या स्पष्ट अनुमति प्राप्त सामग्री है?")
                .setPositiveButton("हाँ, शुरू करें") { _, _ ->
                    binding.cbAuthorization.isChecked = true
                    binding.tvStatusBanner.text = "TOC पेज खुल रहा है; वास्तविक Chapter लिंक खोजे जा रहे हैं..."
                    binding.webView.loadUrl(url)

                    // TOC pages often render links late or load more rows while scrolling.
                    // Poll the rendered DOM instead of assuming the page is ready after 6 seconds.
                    fun readTocLinks(attempt: Int) {
                        if (isFinishing || isDestroyed) return
                        binding.tvStatusBanner.text = "TOC के Chapter लिंक लोड हो रहे हैं... $attempt/30"
                        binding.webView.evaluateJavascript(chapterLinksExtractionScript()) { raw ->
                            try {
                                val links = org.json.JSONArray(unescapeJsString(raw ?: ""))
                                if (links.length() >= count) {
                                    val urls = Array(count) { i -> links.getJSONObject(i).optString("url") }
                                    if (urls.any { !it.startsWith("https://") }) {
                                        binding.tvStatusBanner.text = "TOC में सुरक्षित HTTPS Chapter लिंक नहीं मिले।"
                                        return@evaluateJavascript
                                    }
                                    viewModel.startAllChapters("", url, 1, count, true, urls)
                                } else if (attempt < 30) {
                                    binding.tvStatusBanner.text = "अभी ${links.length()} / $count लिंक मिले; बाकी TOC लोड हो रहा है..."
                                    binding.webView.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight); true", null)
                                    binding.webView.postDelayed({ readTocLinks(attempt + 1) }, 2000)
                                } else {
                                    binding.tvStatusBanner.text = "TOC में $count चैप्टर लिंक नहीं मिले; केवल ${links.length()} मिले। कोई अनुमानित लिंक सेव नहीं किया।"
                                    Toast.makeText(this, "TOC के सभी Chapter लिंक उपलब्ध नहीं हुए। पेज पूरा लोड होने दें और फिर कोशिश करें।", Toast.LENGTH_LONG).show()
                                }
                            } catch (_: Exception) {
                                if (attempt < 30) {
                                    binding.webView.postDelayed({ readTocLinks(attempt + 1) }, 2000)
                                } else {
                                    binding.tvStatusBanner.text = "TOC पढ़ा नहीं जा सका। पेज पूरा लोड नहीं हुआ या साइट ने लिंक नहीं दिए।"
                                }
                            }
                        }
                    }
                    binding.webView.postDelayed({ readTocLinks(1) }, 1200)
                }
                .setNegativeButton("रद्द करें", null)
                .show()
        }

        binding.btnPause.setOnClickListener {
            viewModel.pauseCollection()
        }

        binding.btnResume.setOnClickListener {
            viewModel.resumeCollection()
        }

        binding.btnReadChapterList.setOnClickListener {
            binding.webView.evaluateJavascript(chapterLinksExtractionScript()) { rawResult ->
                val json = unescapeJsString(rawResult ?: "")
                try {
                    val links = org.json.JSONArray(json)
                    if (links.length() == 0) {
                        Toast.makeText(this, "इस पेज पर Chapter लिंक नहीं मिले। पहले TOC पेज खोलें।", Toast.LENGTH_LONG).show()
                    } else {
                        val labels = Array(links.length()) { index ->
                            links.getJSONObject(index).optString("title").ifBlank { "Chapter " + (index + 1) }
                        }
                        AlertDialog.Builder(this)
                            .setTitle("एक Chapter चुनें")
                            .setItems(labels) { _, which ->
                                val item = links.getJSONObject(which)
                                val chapterUrl = item.optString("url")
                                val chapterNo = Regex("(?i)(?:chapter|ch\\.?)[^0-9]{0,8}(\\d+)").find(labels[which])
                                    ?.groupValues?.get(1)?.toIntOrNull()
                                if (chapterNo != null) binding.etStartChapter.setText(chapterNo.toString())
                                if (chapterUrl.startsWith("https://")) {
                                    binding.webView.loadUrl(chapterUrl)
                                    guidedStep = 2
                                    binding.btnGuidedUse.text = "3. खुला Chapter सेव करें"
                                    binding.tvStatusBanner.text = "चुना गया: " + labels[which] + " — Chapter पूरा खुलने दें, फिर ऊपर वाला बटन दबाएँ।"
                                } else {
                                    Toast.makeText(this, "यह HTTPS लिंक नहीं है।", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .setNegativeButton(getString(R.string.action_cancel), null)
                            .show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "Chapter सूची पढ़ने में समस्या हुई।", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnSaveWebViewChapter.setOnClickListener {
            val currentCh = viewModel.activeJob.value?.currentChapter
                ?: binding.etStartChapter.text?.toString()?.toIntOrNull()
                ?: 1

            // Wait for delayed JavaScript-rendered chapter text and require it to stabilize.
            var previousLength = -1
            var stablePasses = 0
            fun extractAfterRender(attempt: Int) {
                binding.tvStatusBanner.text = "Chapter का असली टेक्स्ट लोड हो रहा है... $attempt/20"
                binding.webView.evaluateJavascript(chapterExtractionScript()) { rawResult ->
                    val pageText = unescapeJsString(rawResult ?: "")
                    if (pageText.length >= 800 && pageText.length == previousLength) {
                        stablePasses++
                    } else {
                        stablePasses = 0
                    }
                    previousLength = pageText.length
                    if ((pageText.length < 800 || stablePasses < 2) && attempt < 20) {
                        binding.webView.postDelayed({ extractAfterRender(attempt + 1) }, 1500)
                    } else if (pageText.length < 800) {
                        binding.tvStatusBanner.text = "असली Chapter टेक्स्ट नहीं मिला। निकला टेक्स्ट केवल ${pageText.length} अक्षर है; इसे गलत तरीके से सेव नहीं किया।"
                        Toast.makeText(this, "Chapter का पूरा टेक्स्ट साइट से नहीं मिला।", Toast.LENGTH_LONG).show()
                    } else if (stablePasses < 2) {
                        binding.tvStatusBanner.text = "Chapter टेक्स्ट अभी बदल रहा है। थोड़ी देर बाद फिर कोशिश करें।"
                        Toast.makeText(this, "पेज अभी पूरा लोड नहीं हुआ।", Toast.LENGTH_LONG).show()
                    } else {
                        binding.tvStatusBanner.text = "स्थिर टेक्स्ट मिला: ${pageText.length} अक्षर। हिंदी अनुवाद शुरू..."
                        viewModel.extractAndSaveCurrentWebViewContent(currentCh, pageText)
                    }
                }
            }
            extractAfterRender(1)
        }

        binding.btnGoogleTranslateWeb.setOnClickListener {
            binding.webView.evaluateJavascript(
                chapterExtractionScript()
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
                        binding.btnExportTxt.isEnabled = true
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


    /** Lists only chapter links already visible in the current page's TOC. */
    /** Reads chapter links from the visible TOC. Kotlin raw strings need single JS escapes. */
    private fun chapterLinksExtractionScript(): String = """
        (function() {
          const current = new URL(location.href);
          const seen = new Set();
          const results = [];
          const visible = el => !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
          const chapterHref = /chapter|chap[-_]?\d|\/\d{1,6}(?:[/?#]|$)/i;
          for (const a of document.querySelectorAll('a[href]')) {
            if (!visible(a)) continue;
            const title = (a.innerText || a.textContent || '').replace(/\s+/g, ' ').trim();
            let url;
            try { url = new URL(a.getAttribute('href'), current.href); } catch (_) { continue; }
            if (url.protocol !== 'https:' || url.origin !== current.origin || seen.has(url.href) || url.href === current.href) continue;
            if (!title && !chapterHref.test(url.pathname + url.search)) continue;
            if (!/(chapter|chap\.?|第\s*\d+|บทที่|^\s*\d{1,6}\s*$)/i.test(title) &&
                !chapterHref.test(url.pathname + url.search)) continue;
            seen.add(url.href);
            results.push({title: (title || ('Chapter ' + (results.length + 1))).slice(0, 180), url: url.href});
            if (results.length >= 1000) break;
          }
          return JSON.stringify(results);
        })();
    """.trimIndent()

    /**
     * Extracts rendered chapter text, not page source. Prefer a focused reader container
     * with many paragraph nodes; avoid replacing a valid chapter with all site chrome.
     */
    private fun chapterExtractionScript(): String = """
        (function() {
          const ignored = 'script,style,noscript,nav,header,footer,aside,button,form,svg,iframe,[hidden],[aria-hidden="true"],[class*="advert"],[id*="advert"],[class*="banner"],[class*="toolbar"],[class*="navigation"],[class*="comment"],[class*="recommend"],[class*="related"]';
          const normalize = value => (value || '')
            .replace(/\u00a0/g, ' ')
            .replace(/[ \t]+/g, ' ')
            .replace(/ *\n */g, '\n')
            .replace(/\n{3,}/g, '\n\n')
            .trim();
          const visible = el => !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
          const textOf = el => {
            if (!el) return '';
            const clone = el.cloneNode(true);
            clone.querySelectorAll(ignored).forEach(node => node.remove());
            clone.querySelectorAll('br').forEach(node => node.replaceWith('\n'));
            clone.querySelectorAll('p,div,section,h1,h2,h3').forEach(node => {
              if (node.childElementCount === 0) node.append('\n');
            });
            return normalize(clone.innerText || clone.textContent || '');
          };
          const selectors = [
            '[class*="chapter-content"]','[id*="chapter-content"]',
            '[class*="chapter_content"]','[id*="chapter_content"]',
            '[class*="reading-content"]','[class*="read-content"]',
            '[class*="reader-content"]','[class*="chapter-body"]',
            '[class*="chapter_text"]','[id*="content"]',
            'article','main','[class*="reader"]','[class*="chapter"]'
          ];
          let best = '';
          let bestScore = 0;
          let bestName = '';
          for (const selector of selectors) {
            for (const el of document.querySelectorAll(selector)) {
              if (!visible(el)) continue;
              const candidate = textOf(el);
              if (candidate.length < 300) continue;
              const paragraphs = el.querySelectorAll('p').length;
              const score = candidate.length + Math.min(paragraphs, 100) * 80;
              if (score > bestScore) {
                best = candidate;
                bestScore = score;
                bestName = selector;
              }
            }
          }
          const body = textOf(document.body);
          // Body fallback only when no substantial reader container was found.
          if (best.length < 500 && body.length > best.length) {
            best = body;
            bestName = 'body-fallback';
          }
          return best;
        })();
    """.trimIndent()

    private fun unescapeJsString(raw: String): String {
        if (raw == "null" || raw.isBlank()) return ""
        return try {
            org.json.JSONArray("[$raw]").optString(0, "")
        } catch (_: Exception) {
            raw.trim().removeSurrounding("\"")
        }
    }
}
