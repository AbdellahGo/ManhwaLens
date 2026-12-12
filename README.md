# Manhwa Lens

Manhwa Lens is a native Android app for learning French while reading comics. It runs PaddleOCR PP-OCRv6 on-device and offers French-to-Arabic translation, French speech, and manual corrections from the floating results.

## Hybrid engines · 0.4.0

Open **Learning settings → API Management** to add and test a DeepL Developer/Free key or an OCR.space key. OCR tests upload a generated image. Enable each cloud permission separately. **Automatic** uses the enabled provider first. Local selections stay local. Disable automatic fallback to see provider failures directly.

DeepL gets just the requested dialogue or word. OCR.space Engine 2 gets the selected reading area or the visible reader frame on Scan. To limit the very first upload, select a reading area while cloud OCR is off. Rotation and a new projection clear the area. Import and sharing stay local. Desktop benchmark keys in ignored `.env` never configure the APK. See [measurements and limitations](HYBRID_CLOUD_REPORT.md).

## Engine setup

The signed Manhwa Lens app includes Small (default, best measured recognition) and Tiny (faster, more misses). Switch in **Learning settings**. The result names the engine. A native initialization or inference failure uses a labeled ML Kit fallback. All three engines work offline.

For French neural speech, install the locally built SIWIS companion APK signed with the same key. Android exposes it as a separate offline TTS service. Manhwa Lens selects it directly without changing your default. Without it, install or choose an offline French voice. Offline Arabic translation uses ML Kit. See [measurements and remaining failures](CORE_ENGINE_REPORT.md).

## Scan a page

1. In Manhwa Lens, tap **Allow floating button**, enable it in Android Settings, and return to tap **Enable scanner**.
2. Open a reading app and tap **Scan**. The first scan in a session opens Android’s screen-share dialog. Share the reading app or the screen when Android offers the choice.
3. **Dialogue only** opens by default. **All text** restores hidden cards in reading order. Use **Copy** on a card or **Close** to return to the floating button. Drag the button to move it. **Stop scanner** ends the session and removes the overlay.
4. **Select region** offers **Scan region** for a one-off crop and **Use reading area** to filter subsequent scans in the current projection. **Clear area** resets it, and display changes discard it. For a small scanned crop, **Compare enhanced OCR** shows the original and the optional contrast-enhanced attempt separately.

## Study a dialogue

- Each card has **Translate**, **Speak**, **Edit**, and **Copy** controls. Tap a word to translate, speak, or copy it separately.
- Open **Learning settings** to download the French and Arabic models before reading. You can also download them on the first translation request. Android keeps the models for offline use across app restarts and ordinary updates. French remains visible with the Arabic result.
- Use **Learning settings** to preview or choose an installed offline French voice. Install a French voice or change the preferred engine in Android's text-to-speech settings. Tap the overlay speech rate to cycle through 0.70×, 0.85×, and 1.00×.
- **Edit** keeps the original OCR available. **Restore OCR** returns to the reconstructed dialogue. The editor shows the untouched visual lines. Translation, speech and copying use the saved correction.

For content Android cannot capture, use an accessible browser edition, choose an image, or share a single image to **Manhwa Lens**. Imported images show the original OCR text, dialogue groups, blocks, lines, coordinate boxes, and recognition time.

## Run locally

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK. You can also set `sdk.dir` in the ignored `local.properties`. The app supports Android 9 (API 28) and later.

On Windows, prepare the pinned OCR assets once before building. The command downloads the verified SDK libraries and model files. If you have the local benchmark cache, pass -BenchmarkCache .gradle/ocr-lab/android-bench to reuse it. Model weights stay under ignored engine-cache/. For the independent voice build see [voice setup and licensing](voice/README.md).

Run the following commands with only the intended test device connected or use the explicit serial workflow below.

```powershell
.\tools\prepare-ocr.ps1
.\gradlew.bat :app:assembleDebug :app:lintDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
adb -s emulator-5580 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5580 install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5580 shell am instrument -w com.abdellahgo.manhwalens.test/androidx.test.runner.AndroidJUnitRunner
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. For routine development, boot the existing AVD and choose its serial from `adb devices`. Use `adb -s emulator-5580 install -r app/build/outputs/apk/debug/app-debug.apk` if it is running as `emulator-5580`. Use Android's visible consent dialog for the capture tests. On macOS or Linux, use `sh ./gradlew`.

Scan images and results are held in memory while the panel is open. Standard imports retain the 3,200-pixel side limit. Long strips can use up to 9,600 pixels on the longer side within a roughly five-megapixel budget. Displayed coordinates refer to the decoded, upright image.

See [PROJECT_STATE.md](PROJECT_STATE.md) for device validation and [the M2.1 quality benchmark](docs/QUALITY_BENCHMARK.md) for the translation and speech comparison.
