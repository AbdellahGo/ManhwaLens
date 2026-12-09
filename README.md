# Manhwa Lens

Manhwa Lens is a native Android app for learning French while reading comics. It runs ML Kit OCR on-device and offers French-to-Arabic translation, French speech, and manual corrections from the floating results.

## Scan a page

1. In Manhwa Lens, tap **Allow floating button**, enable it in Android Settings, and return to tap **Enable scanner**.
2. Open a reading app and tap **Scan**. The first scan in a session opens Android’s screen-share dialog. Share the reading app or the screen when Android offers the choice.
3. **Dialogue only** opens by default. **All text** restores hidden cards in reading order. Use **Copy** on a card or **Close** to return to the floating button. Drag the button to move it. **Stop scanner** ends the session and removes the overlay.
4. **Select region** offers **Scan region** for a one-off crop and **Use reading area** to filter subsequent scans in the current projection. **Clear area** resets it, and display changes discard it. For a small scanned crop, **Compare enhanced OCR** shows the original and the optional contrast-enhanced attempt separately.

## Study a dialogue

- Each card has **Translate**, **Speak**, **Edit**, and **Copy** controls. Tap a word to translate, speak, or copy it separately.
- Open **Learning settings** to download the French and Arabic models before reading. You can also download them on the first translation request. Android keeps the models for offline use across app restarts and ordinary updates. French remains visible with the Arabic result.
- Use **Learning settings** to preview or choose an installed offline French voice. Install a French voice or change the preferred engine in Android's text-to-speech settings. Tap the overlay speech rate to cycle through 0.70×, 0.85×, and 1.00×.
- **Edit** keeps the original OCR available. **Restore OCR** returns to it. Translation, speech and copying use the saved correction.

For content Android cannot capture, use an accessible browser edition, choose an image, or share a single image to **Manhwa Lens**. Imported images show the original OCR text, dialogue groups, blocks, lines, coordinate boxes, and recognition time.

## Run locally

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK. You can also set `sdk.dir` in the ignored `local.properties`. The app supports Android 9 (API 28) and later.

On Windows, run:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. For routine development, boot the existing AVD and choose its serial from `adb devices`. Use `adb -s emulator-5580 install -r app/build/outputs/apk/debug/app-debug.apk` if it is running as `emulator-5580`. Use Android's visible consent dialog for the capture tests. On macOS or Linux, use `sh ./gradlew`.

Scan images and results are held in memory while the panel is open. Standard imports retain the 3,200-pixel side limit. Long strips can use up to 9,600 pixels on the longer side within a roughly five-megapixel budget. Displayed coordinates refer to the decoded, upright image.

See [PROJECT_STATE.md](PROJECT_STATE.md) for device validation and [the M2.1 quality benchmark](docs/QUALITY_BENCHMARK.md) for the translation and speech comparison.
