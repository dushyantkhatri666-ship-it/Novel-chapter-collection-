package com.autonovel.collector.accessibility
import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/** Experimental one-chapter bridge to Chrome's built-in Translate UI. */
class ChromeTranslateAccessibilityService : AccessibilityService() {
    private var lastActionAt = 0L
    private var hindiSelectedAt = 0L
    private var lastClipboardText = ""

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() !in CHROME_PACKAGES) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAt < 900L) return
        val root = rootInActiveWindow ?: return
        val visibleText = collectText(root).joinToString("\n")
        val lower = visibleText.lowercase()

        if (hindiSelectedAt == 0L && (lower.contains("translate page") || lower.contains("translate…") || lower.contains("translate to"))) {
            val node = findClickable(root) { it.equals("Translate", true) || it.startsWith("Translate page", true) || it.startsWith("Translate to", true) }
            if (node != null) { node.performAction(AccessibilityNodeInfo.ACTION_CLICK); lastActionAt = now; return }
        }
        if (hindiSelectedAt == 0L && lower.contains("hindi")) {
            val node = findClickable(root) { it.equals("Hindi", true) || it.startsWith("Hindi ", true) }
            if (node != null) { node.performAction(AccessibilityNodeInfo.ACTION_CLICK); hindiSelectedAt = now; lastActionAt = now; return }
        }
        if (hindiSelectedAt > 0L && now - hindiSelectedAt >= 3500L) {
            val text = collectText(root).filter { it.length >= 24 }.filterNot { isChromeUi(it) }.distinct().joinToString("\n\n").trim()
            val hindiCount = text.count { it in '\u0900'..'\u097F' }
            if (text.length >= 500 && hindiCount >= 80 && text != lastClipboardText) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Hindi chapter test", text))
                lastClipboardText = text
                Toast.makeText(this, "Chrome से " + text.length + " अक्षर का हिंदी टेक्स्ट कॉपी हुआ। Paste करके जाँचें।", Toast.LENGTH_LONG).show()
                hindiSelectedAt = 0L
                lastActionAt = now
            }
        }
    }

    override fun onInterrupt() = Unit

    private fun collectText(root: AccessibilityNodeInfo): List<String> {
        val out = mutableListOf<String>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotBlank()) out += t
            if (d.isNotBlank() && d != t) out += d
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(root)
        return out
    }

    private fun findClickable(root: AccessibilityNodeInfo, match: (String) -> Boolean): AccessibilityNodeInfo? {
        val t = root.text?.toString()?.trim().orEmpty()
        val d = root.contentDescription?.toString()?.trim().orEmpty()
        if (root.isClickable && (match(t) || match(d))) return root
        for (i in 0 until root.childCount) {
            val found = root.getChild(i)?.let { findClickable(it, match) }
            if (found != null) return found
        }
        return null
    }

    private fun isChromeUi(value: String): Boolean {
        val s = value.lowercase()
        return s in setOf("home","back","forward","reload","share","bookmark","translate","hindi","english","more options","close","done","cancel") || s.startsWith("https://") || s.startsWith("http://")
    }

    companion object {
        private val CHROME_PACKAGES = setOf("com.android.chrome","com.chrome.beta","com.chrome.dev")
    }
}
