# Manhwa Lens

Manhwa Lens is a native Android app for learning French while reading comics. M0 recognizes text in an image using the bundled ML Kit Latin model. Results include selectable original text, OCR blocks and lines, pixel bounds, and recognition time.

## Run locally

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK. You can also set `sdk.dir` in the ignored `local.properties`. The app supports Android 9 (API 28) and later.

On Windows, run:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with Android Studio or run `adb install -r app/build/outputs/apk/debug/app-debug.apk` with an authorized device attached. On macOS or Linux, use `sh ./gradlew`.

In the app, tap **Choose image** or share a single image from another Android app to **Manhwa Lens**. OCR runs on-device. Images and recognized text are held in memory during the session. Large images are downscaled to a maximum of 3,200 pixels on the longest side. The displayed coordinates refer to the decoded, upright image.

See [PROJECT_STATE.md](PROJECT_STATE.md) for validation results and the screen-scanning plan.
