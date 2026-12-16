# Jarvis Native

Pure Java Android app. No WebView, no Capacitor.

Build: `gradle assembleRelease` (AGP 8.2.2, Gradle 8.2.1, Java 17). Output APK is debug-signed for direct install on Hadi's Huawei P30 (Android 10).

Models download on demand inside the app (Hugging Face pinned files, custom HF repo/file, custom URL, or local file import). RAM tier recommendation configures model size, threads and context; every value is editable in the Models page.
