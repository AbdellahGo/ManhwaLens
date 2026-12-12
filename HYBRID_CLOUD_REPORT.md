# Manhwa Lens 0.4.0 · hybrid engines

Development branch `feature/hybrid-cloud-engines` from `3a7d609`. Both cloud permissions start off. For reading accuracy use **Paddle Small + DeepL**. For lower phone load and fewer seconds waiting on OCR, try **OCR.space 2 + DeepL**. Cloud scan latency on Android remains unmeasured.

## Translation

One desktop [DeepL API](https://developers.deepl.com/api-reference/translate) request returned 50 French → Arabic translations in 380 ms total. This batch timing does not predict one Android request. Three usage reads showed 0 initially, 0 immediately after, then **1,591 used, 998,409 remaining of 1,000,000**, matching billed characters. [Developer allowance](https://support.deepl.com/hc/en-us/articles/360021200939-DeepL-API-plans) has no assumed reset.

On the 46 established cases I flagged **7 DeepL outputs** vs 25 in the [historical Xiaomi ML Kit review](docs/core-translation.csv). This is a qualitative review accepting paraphrases. Five potential meaning errors included inventing an age, reversing the target of revenge and interpreting pulling as shooting. Two further flags concern gender. [Side-by-side outputs and judgments](docs/hybrid-translation.csv) include three extra probes. The force regression returned من المستحيل كسر هذا باستخدام القوة العادية. Both unaccented CA variants avoided California. The idiom “Si ça vous chante” and simulated OCR error “Si ga vous chante” yielded compatible meanings. Separately, one actual reconstructed Paddle dialogue about falling asleep without closing a window preserved that meaning in Arabic. One example cannot establish robustness to OCR errors.

## Recognition and cards

Desktop [OCR.space](https://ocr.space/ocrapi) used auto language with overlays, upright JPEG 94 at the labeled artwork size, without system or browser UI. The 20 public Pepper & Carrot and Gee pages have 104 labeled dialogues. Historical [phone baselines](CORE_ENGINE_REPORT.md) include frame context. Replayed word unions used the app clusterer, reading order and classification without margin pixel sampling. One-to-one means a single visible card maps to just one label, and that label occurs in no other visible card. CER and WER use the existing spatial scorer, so misplacement also costs edits.

| Engine | CER / WER | Exact | Missed | One-to-one | Merge / split | Extra | Order inversions |
|---|---|---|---|---|---|---|---|
| Small | 2.30 / 4.47% | 78 | 3 | 85 | 4 / 8 | 35 | 21/368 |
| Tiny | 3.56 / 7.36% | 59 | 4 | 81 | 5 / 9 | 54 | 16/367 |
| Engine 2 | 4.89 / 7.36% | 78 | 3 | 79 | 8 / 6 | 31 | 19/380 |
| Engine 3, six pages only | 9.39 / 8.83% | 45/60 | 3 | 36/60 | 10 / 0 | 7 | 11/291 |

- Engine 2 completed 20/20, median 680 ms desktop HTTP. Reusing Paddle spacing split 54 labels. Cloud-specific spacing reduced that to six on the same tuning pages. No held-out claim. Small lettering had 8 edits in 222 characters and 3 in 37 words. Handwriting accounted for 168 of 210 character edits. There were 10 accent edits overall.
- A separate generated image with six regular and italic lines at 16, 22 and 32 px reproduced the reported ç and œ challenges. All six were exact in 670 ms. The real labels lack œ. The reported ça → ga and inconsistent cœur failures remain open for local OCR.
- Engine 3 took a median 14.86 s over six responses. A seventh timed out after 35 s and testing stopped. Coordinates misplaced complete lines even when present in raw text, including the end of the window dialogue. Some neighboring sentences shared one box. No confirmed invention or reliable proof against silent correction. Excluded from the app.
- 21 Engine 2 and seven Engine 3 attempts, including the timeout. No authoritative OCR usage counter. Local artifacts remain in ignored `dist/hybrid`. Scripts in `tools/quality/cloud_*.py` support cached scoring, JVM replay and Android response replay.

## Runtime and privacy

Android uses platform HTTPS and JSON, fixed hosts, header authentication, no redirects, 4 s connect, 9 s read and 13 s operation timeout. No automatic replay. Provider-specific cooldowns handle throttling and failures. Engine 2 uses one request, cropped before encoding when an area exists. JPEG steps down to 82 without reducing resolution. Oversize images, missing geometry and errors take the labeled local path or show an error when fallback is off. Imports, sharing, enhanced comparison and speech remain local.

Automatic prioritizes enabled providers. Selecting local bypasses cloud. Selecting cloud never grants consent. DeepL receives one requested word or reconstructed/edited dialogue without context. The in-memory cache can be disabled or cleared. [Usage checks](https://developers.deepl.com/api-reference/usage-and-quota/check-usage-and-limits) occur on key validation or Test connection, with subsequent billed counts tracked separately. Quota errors block use independently. OCR counts attempts including probes and failures over rolling 24-hour and 31-day windows against 500/day/IP and 25,000/month. Other clients sharing the IP can consume allowance. Engine 3 has a separate 1,000/month limit. Changing keys does not reset OCR counts.

Desktop secrets stay in ignored untracked `.env`. Android keys are entered separately in a secure dialog, validated before replacement and AES-GCM encrypted with Android Keystore. Backup and transfer exclude the store. No new permissions or HTTP dependency. Removing a key turns off that provider. No protected capture changes.

## Verification and delivery

- Gradle debug, Android test build and lint succeeded with 0 errors and 33 warnings. 32 JVM tests passed including geometry replay. Android 16 x86_64 emulator-5580 reported 19 tests, 16 executed successfully and three opt-in historical benchmarks skipped. Eight hybrid tests covered Keystore replacement/removal, disabled fallback, quota, cancellation, timeout, malformed responses, caching, crop coordinates and replay of all 20 real Engine 2 responses.
- Updated emulator from 0.3.0 with install -r, confirmed 0.4.0 code 5. Verified secure API dialog, empty input, engine persistence across force-stop, both consents restored off, synthetic external reader, visible MediaProjection consent, repeated scan, fallback translation and projection release. Core tests produced French WAVs. No new subjective audio assessment.
- No desktop keys copied to Android. Live desktop requests and emulator mocks/replay are separate. Missing-key emulator fallback scans took 1,744 and 1,545 ms including capture. App PSS after rescan was 267,456 KiB, a snapshot only. No live Android cloud timing or Xiaomi measurements.
- [ARM64 debug](dist/ManhwaLens-0.4.0-arm64-debug.apk) and [universal debug](dist/ManhwaLens-0.4.0-universal-debug.apk) have the same signer as 0.3.0. SIWIS was untouched. On Xiaomi, update in place, enter keys in API Management, enable desired providers, verify a real browser crop and Arabic result, compare total scan time and PSS, then confirm local fallback and voice playback.
