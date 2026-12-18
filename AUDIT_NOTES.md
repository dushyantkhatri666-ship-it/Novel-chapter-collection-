# Static audit notes

This source archive was unpacked and statically reviewed. The following corrections were applied:

- Repaired malformed multiline Kotlin string and character literals in TXT export, chapter parsing, translation, and JavaScript-string decoding code.
- Corrected regex escaping for chapter-number and HTML whitespace patterns.
- Replaced missing launcher mipmap references with a platform-provided icon so resource linking does not fail on those absent files.
- Removed the explicit `org.json` dependency because Android provides `org.json` in the platform API.
- Removed the prefilled third-party novel URL/title and 861-chapter range. The app now starts with blank source/title fields and a one-chapter range; only user-owned, public-domain, or explicitly authorized HTTPS sources should be used.
- Allowed a job record to be created without a Cloud Translation key so manual WebView capture can still be saved; automated translation still requires the Cloud Translation API key.
- TXT export now labels the per-chapter translation status rather than claiming every saved item is Hindi.
- Added a GitHub Actions workflow that installs Gradle 8.9 and Android SDK 35 and runs `:app:assembleDebug` after the project is pushed to GitHub.

## Not verified

- A full Android Gradle build was **not run** in this environment: Android SDK is not installed and no Gradle executable or Gradle Wrapper is present in the supplied archive.
- Kotlin compiler invocation was used only as a syntax screen; it cannot resolve Android/AndroidX/OkHttp/Room APIs without the Android and Gradle dependency classpath. It reported unresolved platform references, so this is not a successful compile.
- Runtime behavior, WorkManager execution, API credentials, and device UI have not been tested.

The supplied project still needs a Gradle Wrapper generated/added or Gradle 8.9 configured in Android Studio. The GitHub Actions workflow will provide a remote build check once the files are pushed to a repository.
- Added restoration of the latest saved job into the UI after the app process is recreated, and re-checks the authorization flag during worker processing.
