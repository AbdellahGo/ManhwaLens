# Manhwa Lens

Manhwa Lens is a native Android app for learning French while reading comics. It runs the bundled ML Kit Latin OCR model on-device and groups recognized lines into dialogue cards.

## Scan a page

1. In Manhwa Lens, tap **Allow floating button**, enable it in Android Settings, and return to tap **Enable scanner**.
2. Open a reading app and tap **Scan**. The first scan in a session opens Android’s screen-share dialog. Share the reading app or the screen when Android offers the choice.
3. **Dialogue only** opens by default. **All text** restores hidden cards in reading order. Use **Copy** on a card or **Close** to return to the floating button. Drag the button to move it. **Stop scanner** ends the session and removes the overlay.
4. **Select region** offers **Scan region** for a one-off crop and **Use reading area** to filter subsequent scans in the current projection. **Clear area** resets it, and display changes discard it. For a small scanned crop, **Compare enhanced OCR** shows the original and the optional contrast-enhanced attempt separately.

For content Android cannot capture, use an accessible image with **Choose image** or share a single image to **Manhwa Lens**. Imported images show the original OCR text, dialogue groups, blocks, lines, coordinate boxes, and recognition time.

## Run locally

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK. You can also set `sdk.dir` in the ignored `local.properties`. The app supports Android 9 (API 28) and later.

On Windows, run:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with Android Studio or run `adb install -r app/build/outputs/apk/debug/app-debug.apk` with an authorized device attached. On macOS or Linux, use `sh ./gradlew`.

Scan images and results are held in memory while the panel is open. Standard imports retain the 3,200-pixel side limit. Long strips can use up to 9,600 pixels on the longer side within a roughly five-megapixel budget. Displayed coordinates refer to the decoded, upright image.

See [PROJECT_STATE.md](PROJECT_STATE.md) for device validation and accuracy measurements.
