# Manhwa Lens · M1

## What changed

- Manhwa Lens offers a draggable **Scan** overlay, an explicit Android screen-share flow, and a scrollable panel with copyable French dialogue cards. Close returns to the floating button. Rescan requests one new frame. The panel and foreground notification provide **Stop scanner**.
- The scanner requests special overlay access in Settings. A user-enabled foreground service uses the `specialUse` type while waiting and switches to `mediaProjection` after consent. It keeps one virtual display per projection, detaches its output between scans, and attaches a fresh image reader after hiding the overlay. Capture honors window visibility, dimensions, and row stride. Pixels used for manual region selection stay in memory while results are open. [Android projection lifecycle](https://developer.android.com/media/grow/media-projection) · [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- Both the scanner and the original image import/share flow use `LatinTextRecognizer` and `groupDialogues`. OCR preserves raw text, word bounds and available confidence, source and processing dimensions, and timing. Requests share a recognition lock, and canceled callers wait for an in-flight ML Kit task to release its input.
- Grouping links nearby lines using horizontal overlap, alignment, vertical spacing, and relative height. It requires a mutual, unambiguous link and orders groups top-to-bottom, with near-level groups read left-to-right. **Select region** lets the reader rescan individual bubbles when geometry alone is ambiguous.
- Long strips use a 9,600-pixel side cap and an approximately five-megapixel decoded budget. Ordinary imports retain the previous 3,200-pixel side cap. The tested 640 × 6,400 strip now retains native resolution without tiling.

## Environment and build

- Reused the Windows SDK, JDK 17, Gradle Wrapper 8.13, AGP 8.12.0, Kotlin/Compose compiler 2.1.20, Compose BOM 2025.05.01, and ML Kit Latin OCR 16.0.1. Minimum API 28. Compile and target API 36. ML Kit Translation 17.0.3 remains declared for M2.
- `assembleDebug`, `assembleDebugAndroidTest`, `testDebugUnitTest`, and `lintDebug` passed. Unit tests passed 10/10. Lint reported 0 errors, 15 warnings and 1 hint. All three instrumentation tests passed on the Xiaomi.
- Signed debug APKs are [universal](app/build/outputs/apk/debug/app-debug.apk), 128.4 MiB, and [ARM64](app/build/outputs/apk/arm64/app-debug-arm64.apk), 55.6 MiB. Both signatures and ABI lists were checked. ARM64 packaging used a temporary Gradle override. The standard build still produces the universal APK.
- The test APK provides a separate synthetic reader Activity for ordinary and `FLAG_SECURE` capture checks. The app APK excludes the reader and fixtures.

## OCR and grouping measurements

The Xiaomi 22011119UY runs Android 11 (API 30) on ARM64. Instrumentation drew original synthetic bitmap fixtures locally. Character and word counts are Levenshtein edits over the ordered output, including OCR punctuation and spacing differences. Merge and split counts match each OCR line center to its labeled bubble region. Order counts are inversions among detected bubble IDs. The timings are individual OCR calls, measured from submission through recognition and conversion to the app model.

- Single, dark/multiline/colored, adjacent, and small/stylized/clipped fixtures contained nine labeled bubbles. The four images produced nine cards with zero measured merges, splits or reading-order inversions. They had 7 character edits across 149 expected characters, 7 word edits across 24 expected words, and OCR latency of 143–221 ms on the final physical run.
- The original apostrophe-heavy sample was restored using its original drawing coordinates and font. It had 1 character edit across 34 characters and 1 word edit across 7 words. ML Kit returned `lété`. Geometry merged the two nearby lines on the shared blank background. OCR took 126 ms.
- In the A/B strip test on the same handset, the legacy 320 × 3,200 image had 21 character and 15 word edits. Native 640 × 6,400 had 8 character and 7 word edits. Each had 183 expected characters, 32 words and eight bubbles. Both had zero measured merges, splits or order errors. OCR took 243 ms for the smaller image and 379 ms at native resolution.
- The labeled accuracy corpus is synthetic. The Chrome scan was a separate public-content smoke test.

## Device and reader validation

- **Xiaomi, Android 11.** Installed and launched the universal debug build. The user enabled the overlay and granted Android capture consent. The external test reader produced three cards, including one on a dark background, with 659 ms of OCR and 1,248 ms from approval through results. The measured scan interval excludes time spent in the consent dialog. After the reader checks, ADB force-stopped Manhwa Lens and confirmed removal of the service, projection, virtual display and overlay.
- **Chrome on Xiaomi.** Two scans of a publicly available French WEBTOON episode reused the projection session and produced 14 cards per scan. OCR times were 569 ms and 337 ms, with 1,125 ms and 781 ms end-to-end. The browser smoke test confirms visible capture and OCR. Dialogue-boundary accuracy on the browser page remains unmeasured. [Public episode](https://www.webtoons.com/fr/tiptoon/5-ans-de-webtoon/5-ans-de-webtoon-en-fran%C3%A7ais-/viewer?episode_no=1&title_no=7241)
- **Native WEBTOON on Xiaomi.** The episode viewer set `FLAG_SECURE`, confirmed through Android window diagnostics. The scan returned zero cards in 852 ms. This result applies to the tested native episode window. [Android secure windows](https://developer.android.com/security/fraud-prevention/activities#flag_secure)
- **Android 16 emulator.** Verified overlay permission through Settings, the cancellation and retry flow, full-screen and single-app sharing, draggable bounds, Close and Scan again without another prompt, and three expected dialogue cards with no scanner UI text. OCR/scan times were 560/1,060 ms for the initial full-screen scan, 201/538 ms for the repeated scan, and 707/1,290 ms for single-app sharing. Selecting one bubble produced one card in 136 ms. A landscape rescan produced three cards at 2,400 × 1,080 in 549 ms.
- **Protected capture and Stop on Android 16.** The controlled `FLAG_SECURE` reader returned zero cards and displayed the import fallback. The same ordinary dark reader returned three cards. The Stop notification removed the overlay, foreground service, projection, and virtual display. Screen sleep on the emulator did not revoke the projection, so system-initiated revocation remains unverified.
- **Image import regression on Android 16.** Importing the same generated PNG through the Sharesheet and system photo picker showed recognized text, dialogue groups, and OCR blocks in each case.

## Known limitations and next milestone

- Protected apps control whether they show third-party overlays and whether Android delivers their pixels. An empty capture may also be a genuinely blank page or unreadable lettering. The scanner offers image import/share and does not infer a site's protection policy from darkness.
- Geometry can join separate bubbles with nearly identical line spacing and alignment. The manual crop can isolate them. The current reading order covers common French layout and may need panel-aware ordering for complicated pages.
- No further setup is required for M1. Android overlay permission and projection consent are still required for normal scanning.
- M2 should add French-to-Arabic translation, French sentence and word playback, and corrections that retain the original OCR text.
