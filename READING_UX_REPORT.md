# Manhwa Lens 0.5.0 · reading and speech

Built on `c51edf1` on `feature/reading-ux-instant-speech`. Main and the hybrid branch remain unchanged.

## Reading workflow

Tap the floating lens to open a horizontal toolbar. Drag the collapsed lens to reposition it. The crop corners open a local picker after Android consent. Back discards the frame, undo resets the rectangle, check scans once and save scans and remembers the area for this projection. The crop icon scans that saved area. Scan all ignores it. A changed capture geometry invalidates the saved area. Rescan takes a new frame and reopens the picker for one-time crops.

Results shrink to fit short cards. The filter switches dialogue/all text, the information icon expands scan details and the eye restores minimized results. French and Arabic retain independent directions. Quick settings reuse the existing preferences. The launch icon opens the main app for advanced settings including secure API management. Stop scanner ends sharing and releases speech. The icons use [Google Material Icons 4.0.0](https://github.com/google/material-design-icons/tree/4.0.0) paths converted to Android vectors, Apache 2.0.

| Menu | Before OCR | One card |
|---|---|---|
| ![Toolbar](docs/reading/menu.png) | ![Selection](docs/reading/region.png) | ![Result](docs/reading/results.png) |

[Main](docs/reading/home.png) · [Full results](docs/reading/full.png) · [Quick settings](docs/reading/quick.png) · [Advanced](docs/reading/advanced.png). Android 16 emulator, original synthetic comic and local translation.

## Speech on Xiaomi Android 11 ARM64

Previously the first synthesis loaded the model, with a 30 s idle release. The [historical run](CORE_ENGINE_REPORT.md) measured 4,318 ms initialization and 5,005 ms cold first PCM. SIWIS 1.1 uses a signature-protected bound service to prepare Piper on a worker without synthesizing audio. A loaded model with a valid sample rate signals readiness. The scanner owns the binding independently of the Activity. Outside reading sessions the existing idle policy remains.

Two actual scanner starts reached native readiness in **4,576 and 3,670 ms**, including native loads of 4,259 and 3,603 ms. Timing starts inside scanner activation. Speaking during preparation can still wait. The following measurements are individual trials at the saved 0.70× rate after prewarming.

| Request | First PCM, paired run / final run (ms) | Final client request to Android onStart (ms) |
|---|---|---|
| solide | 628 / 487 | 16 |
| repeated word | cached / cached | 8 |
| Il est solide. | 705 / 581 | 35 |
| repeated sentence | cached / cached | 7 |
| Impossible de briser ça avec une force normale. | 1,424 / 1,442 | 14 |
| After three simulated cloud scans | 463 / 404 | 7 |
| After actual Paddle fallback on generated input | cached / cached | 8 |

Android onStart can precede PCM. **Acoustic onset was not measured.** The 500 ms word target was inconsistent. Long input exceeded one second. A rapid replacement reached onStart after 777 ms in the final run. An already-running native call can still delay its replacement.

- The private 3 MiB LRU stores only completed streamed PCM up to 512 KiB per clip, valid for 180 s. Keys include exact input, SIWIS voice, model revision and rate. Repeated word WAVs matched byte for byte. New rates and text produced different WAVs. Cache hits skipped native generation.
- Initial pressure handling discarded a fresh model and the first word took 4,828 ms. The initial test process ended during the companion update. The revised service evicts cache on running-low signals and unloads on critical or actual low memory. The completed idle test measured 407 ms after 31 s and 553 ms after 61 s. Android issued trim level 15 before the 181 s check, which reloaded in 3,728 ms and took **4,074 ms to first PCM**. Stop logged model and cache release.
- In the paired scanner test, sequential dumpsys samples showed roughly 72,000 KiB app plus 186,000–213,000 KiB voice in steady use. Highest combined sample was 340,127 KiB. This is a sampled maximum on a small fixture, not a full-page memory bound.

## Validation and delivery

- Both debug builds, 32 JVM tests and lint passed. Lint reported 38 app and four voice warnings, zero errors. Emulator instrumentation ran 17 successful tests of 21 reported, with four optional cases skipped. A separate menu test passed on both devices. Xiaomi also passed the two final speech tests and the extended idle run.
- [Emulator smoke test](tools/reading_smoke.py) verified a horizontal menu, no recognition before confirmation or on cancellation, region → full → saved, translation and edit retention, Back and Stop. Observed one card at 1041 × 292, six visible cards for a 1080 × 2400 capture, then one card at the original crop. The picker crops before provider routing. Both providers receive identical selected pixels on fallback. No protected capture changes.
- Cloud protocol regression used existing mocked responses and cached OCR replay. No new live API requests or private page uploads. Xiaomi reported both keys configured and both modes automatic. SHA-256 comparisons of the three private preference files matched before and after the updates. No secret values were printed. MIUI blocked external ADB taps. App-owned window controls were exercised via instrumentation. Real chapter reading, live provider behavior and perceived playback onset remain user acceptance checks.
- Updated both devices in place. Package manager verified Manhwa Lens **0.5.0** and SIWIS **1.1**. APK version codes 6 and 2, original IDs and matching signer. [ARM64 app](dist/ManhwaLens-0.5.0-arm64-debug.apk) · [ARM64 voice](dist/SIWIS-1.1-arm64-debug.apk) · [Universal app](dist/ManhwaLens-0.5.0-universal-debug.apk) · [Universal voice](dist/SIWIS-1.1-universal-debug.apk). Binaries stay local.
