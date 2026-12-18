# Auto Novel Collector (Android Studio Project — Kotlin)

## मुख्य उद्देश्य (Overview)
**Auto Novel Collector** एक पूरा Android Studio प्रोजेक्ट है जो **Kotlin**, **Room Database**, **WorkManager**, **WebView**, **EncryptedSharedPreferences**, **Google Cloud Translation API**, और **Storage Access Framework (SAF)** का उपयोग करके अनुमति प्राप्त Novel Chapters को क्रम से प्रोसेस करता है, **English से Hindi** में अनुवाद करता है, और सभी Chapters को एक **UTF-8 TXT** फाइल में सेव करता है।

## प्रारंभिक सेटिंग
- Novel URL और शीर्षक खाली छोड़े जाते हैं; उपयोगकर्ता अपनी अनुमति प्राप्त सामग्री का स्रोत स्वयं दर्ज करता है।
- Chapter range का शुरुआती मान `1` है।
- अनुवाद: English -> Hindi (`en` -> `hi`), Google Cloud Translation API के माध्यम से।
- Output: `.txt` (Android Storage Access Framework के माध्यम से)।

## मुख्य फीचर्स (Key Features)
1. **Start All Chapters:** एक बार क्लिक करने पर लगातार Chapter-by-Chapter प्रोसेसिंग।
2. **Automatic Chapter Navigation:** Candidate chapter URLs और authorized/public chapter endpoints के माध्यम से क्रमशः आगे बढ़ना।
3. **Chapter Text Extraction:** HTML/JSON payloads और WebView कंटेंट से शीर्षक व साफ टेक्स्ट निकालना।
4. **Google Cloud Translation API:** `EncryptedSharedPreferences` में सुरक्षित API Key के साथ English से Hindi अनुवाद (`v2/translate`)।
5. **Google Translate Web Fallback:** API Key न होने या मैन्युअल अनुवाद के लिए सीधे Google Translate वेबसाइट (`translate.google.com`) खोलने का विकल्प।
6. **Automatic Save & Persistence:** हर Chapter तुरंत **Room Database** में सेव होता है ताकि ऐप बंद होने पर भी डेटा सुरक्षित रहे।
7. **Duplicate Chapter Prevention:** `collected_chapters` टेबल में `(jobId, chapterNumber)` पर Unique Index और `OnConflictStrategy.IGNORE`।
8. **Pause और Resume:** WorkManager कार्य को रोकना और वहीं से फिर शुरू करना।
9. **Offline / Network Drop Resilience:** `NetworkType.CONNECTED` constraints और `Result.retry()` के साथ इंटरनेट बंद होने पर प्रगति सुरक्षित रखना।
10. **Progress Bar & Current Chapter:** वास्तविक समय में Current Chapter और कुल Saved Chapters दिखाना।
11. **Single TXT Export:** Storage Access Framework (`CreateDocument("text/plain")`) के माध्यम से सभी Chapters (Chapter Number, Title और Hindi Translation सहित) एक TXT फाइल में सेव करना।

## Android Studio में कैसे चलाएं (Installation Instructions)
1. ZIP फाइल को एक्सट्रैक्ट करें और `AutoNovelCollector` फ़ोल्डर को **Android Studio** में **Open** करें।
2. Gradle Sync पूरा होने दें (Gradle 8.9, Android Gradle Plugin 8.7.2, Android SDK 35, Kotlin 2.0.21, Room 2.6.1, WorkManager 2.9.1)। इस ZIP में Gradle Wrapper शामिल नहीं है; Android Studio में Gradle 8.9 उपलब्ध/कॉन्फ़िगर होना चाहिए।
3. Emulator या Android Device पर **Run** (`Shift + F10`) दबाएं।
4. ऐप में **API Key / Settings** पर जाकर अपनी **Google Cloud Translation API Key** सेव करें (या बिना API Key के **Google Translate Web** विकल्प का उपयोग करें)।
5. केवल अपनी, Public Domain या स्पष्ट अनुमति प्राप्त सामग्री का HTTPS स्रोत दर्ज करें, अनुमति Checkbox टिक करें और **Start All Chapters** दबाएं।

**महत्वपूर्ण:** Google Translate Web बटन केवल वेबसाइट खोलता है; यह ऐप के अंदर स्वतः अनुवाद नहीं करता। स्वचालित अनुवाद के लिए Google Cloud Translation API Key आवश्यक है। वेबसाइट के अपने नियमों, paywall, DRM, login या anti-copy/anti-bot नियंत्रणों को bypass करने की सुविधा इस ऐप में नहीं है।

## महत्वपूर्ण नियम व अनुपालन (Compliance & Responsible Use)
- यह ऐप **Paywall, DRM या Anti-copy/Anti-bot सुरक्षा को bypass नहीं करता**।
- केवल अपनी स्वयं की, **Public Domain**, या **स्पष्ट अनुमति/अधिकृत API प्राप्त सामग्री** के लिए Automatic Collection सक्षम करें।
- यदि किसी वेबसाइट (जैसे तृतीय-पक्ष साइट) पर स्पष्ट अनुमति, सार्वजनिक एक्सेस या अधिकृत API उपलब्ध नहीं है, तो ऐप स्वचालित रूप से कोई अनधिकृत एक्सेस/बायपास नहीं करेगा और स्थिति स्पष्ट रूप से दिखाएगा।
