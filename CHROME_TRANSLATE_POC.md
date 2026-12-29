# Chrome Translate Accessibility proof of concept

This is an experimental one-chapter device-test bridge, not the finished batch collector.

It watches Chrome only, attempts to activate a visible Chrome Translate item and choose Hindi, then copies text exposed by Chrome's accessibility tree after a short wait. It does not call a translation API, inject scripts, or bypass site access controls.

## One-chapter phone test
1. Install the debug APK from this branch's GitHub Actions artifact.
2. Android Settings → Accessibility → Installed apps → Auto Novel Collector → enable.
3. Open Chrome to a chapter you own, are authorized to copy, or that is public domain.
4. Open Chrome menu and tap Translate if needed. If Chrome exposes a Hindi option in its accessibility tree, the service attempts to select it.
5. When a toast appears, paste into a text editor and verify the entire chapter is present in Hindi, with no browser controls, ads, comments, or unrelated page text.

## Batch-mode acceptance gate
Do not add automatic 50-chapter processing until full chapter extraction, Hindi confirmation, clean text, duplicate prevention, and partial-failure reporting are verified on the target phone. Chrome versions and websites expose different accessibility trees; a partial viewport must never be treated as a complete chapter.
