# Core engine replacement · 0.3.0 debug

**Acceptance remains open.** Paddle substantially increased exact recognition on the original pages. The phone still takes several seconds in accuracy mode. Handwritten text, merged or fragmented speech, and Arabic meaning remain material failures.

## A–B · Detection, grouping and recognition

The [frozen corpus](docs/OCR_BENCHMARK.md) has 20 real browser frames, 104 reference lettering regions, 4,296 characters and 693 words. Identical images were analyzed locally on Xiaomi 22011119UY (Android 11 ARM64) and Android 16 x86_64. This is a two-artist French comic benchmark. The user's failed manhwa frames were unavailable.

| Xiaomi | CER / WER | Exact | Missed | One-to-one | Merge / split | Extra | Order inversions | Cold / warm ms | Peak MiB |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| ML Kit 16.0.1 | 6.54 / 11.11% | 47 | 1 | 73 | 7 / 18 | 74 | 26/385 | 690 / 465 | unmeasured |
| PP-OCRv6 Small, delivered default | 2.30 / 4.47% | 78 | 3 | 85 | 4 / 8 | 35 | 21/368 | 7821 / 6848 | 630 |
| Small, 1600 trial | 2.65 / 4.62% | 69 | 4 | 77 | 9 / 7 | 46 | 17/356 | 7368 / 4305 | 546 |
| Tiny, 1600 speed option | 3.56 / 7.36% | 59 | 4 | 81 | 5 / 9 | 54 | 16/367 | 2724 / 1717 | 419 |

Cold means the first OCR request including initialization. Warm is the median of 19 subsequent requests. Capture, file decode and display are excluded. Debug.getPss was sampled approximately every 100 ms plus sampling overhead. The delivered Small model loaded in 741 ms. Calls ranged from 5.54 to 10.58 s. An earlier phone pass had a 20.65 s outlier, 9.12 s cold, 7.30 s warm and 609 MiB peak. The phone had 3.64 GiB RAM, 1.02 GiB available initially and a 512 MiB configured Java heap ceiling. Native memory contributes to total process PSS. No long-session survival guarantee follows from these runs.

Character and word accuracy with Small reached **97.70% and 95.53%**. The 12 small regions had 10 character and two word edits, compared with 12 and five for phone ML Kit, and 24 and four for Tiny. Small missed three entire regions. Handwriting accounted for 61 of 99 character edits. ML Kit and Small differ in recognition and the grouping path. On the same emulator Paddle lines the previous grouper scored 79 one-to-one, seven merges and eight splits. The new path scored **85/104 (81.7%)**, below 95%. It also had more order inversions than the previous grouper on the same Paddle lines (21 versus 14).

[Scoring](tools/quality/group_score.py) assigns each line by geometric overlap against the frozen annotations. One-to-one requires exactly one visible card covering that reference and no other reference. Merges count mixed cards, splits count fragmented references, extra cards have no matched dialogue, and order uses the first match per reference. Extras include artwork marks and unannotated effects. Reference lettering is a proxy for bubble boundaries. No mask accuracy is claimed.

**Held out** were the first three original [Chat & tartine debunked panels by Gee](https://grisebouille.net/chat-et-tartine-debunked/) with 12 manually transcribed regions, including a deliberately shrinking aside. Its illegible tail has no dependable reference. The readable portion was scored and stray recognized text was retained. Xiaomi Small had 56/514 character edits, 14/90 word edits, 10 exact and 10 one-to-one, zero missed or merged, two splits, four extras and zero inversions. ML Kit had 47/514, 30/90, two exact and 11 one-to-one. Tiny had 53/514, 22/90 and four exact. Small regressed on character edits despite more exact regions. These three unscaled panels are a limited generalization check.

**Selection.** For the three matched Paddle trials, quality was the mean of character, word, exact and one-to-one rates. Performance was min(1, 2000 / warm ms) and resource efficiency was lowest sampled peak / candidate peak. With 50/25/25 weighting the initial phone passes scored 67.8/100 Small, 72.4 capped Small and 90.5 Tiny. This is an engineering preference index, sensitive to the latency target. Tiny wins on efficiency and is available explicitly. Small remains the accuracy default because Tiny loses 19 exact regions and misses the word target. Capped Small lost nine exact regions without reaching two seconds. ML Kit remains a labeled failure fallback.

**Emulator only.** Delivered Small produced the same error and grouping counts, 3290 / 1885 ms and 641 MiB. Prior emulator ML Kit achieved 93.67% character and 87.88% word accuracy. With visible Android consent, Chrome displayed the real page, the Small panel hid three out of 12, All text restored all 12, the editor opened and translation and speech ran. Small scans took 4354 and 4164 ms including capture on a test build. Final Tiny scans took 2214 and 1405 ms. Stopping left no projection. Device-side phone tests used the identical images directly. No live Xiaomi projection time was measured.

## C–E · Reconstruction and translation

The raw visual lines, reconstructed card and user edit remain distinct. Both action inputs are asserted across correction and restore. NFC and explicit soft breaks are supported. A visible printed hyphen stays unless the user corrects it. The Android pipeline passed a real three-line OCR card as one complete sentence to the downstream tests.

[46-case phone outputs and latencies](docs/core-translation.csv) and [full references and other engine outputs](docs/translation-comparison.csv) cover the clean comparison. One engineering review accepted plausible paraphrases. Identical outputs retained their previous reviews. Seven phone outputs differed from emulator ML Kit. The Xiaomi had 25 flagged cases versus 29 on emulator, with first / warm calls of 1114 / 198 ms and 273 / 85 ms respectively. Both returned **لا يمكن كسر ذلك مع قوة عادية.** for the mandatory accented sentence. Both still invented California twice with missing cedillas. On the correctly reconstructed comic line, the phone introduced a swarm and changed going to bed to going away. The real OCR and translations are in the private chain.json.

HY-MT was blocked at license review. The cached direct OPUS checkpoint was rerun on desktop CPU, with 21/46 issues and 87 / 91 ms first / warm excluding load. Peak Python process working set was 762 MiB and weights were 306.8 MB. It matched the previous 46 outputs, handled the real sentence better but repeated the isolated word three times and duplicated the sentence about arriving men. It still failed the uppercase action. NLLB's previous 18/46 issues, restrictions and size remain documented in the [quality report](docs/QUALITY_BENCHMARK.md). No direct replacement cleared mobile validation. ML Kit Translation 17.0.3 remains. Its installed model revision is opaque.

## F–G · French audio and combined use

Nine WAVs per device cover seven specified sentences, a word and the actual reconstructed OCR line. The final Xiaomi WAVs were listened to. Both cases of “Il est solide.” sounded like a continuous French phrase without separately pronounced S or T. Subjective acceptance on the phone speaker remains open. First PCM is time to generated audio, not measured acoustic onset.

| SIWIS medium, 22,050 Hz | Init ms | First PCM cold / warm ms | Warm total ms | Warm median real-time factor |
|---|---:|---:|---:|---:|
| Xiaomi delivery | 4318 | 5005 / 592 | 600 | 0.447 |
| Android 16 emulator | 1158 | 1294 / 139 | 141 | 0.108 |

Warm medians cover eight subsequent files. The phone's longer force and comic inputs took 1242 and 1348 ms to first PCM. The first phone trial took 6334 ms cold. Both models release sessions after 30 seconds idle. A scan stops speech. OCR and translation share a mutex and voice synthesis uses a separate serialized Android service. Already-running native calls can finish after cancellation. A paired dumpsys sample during phone synthesis reached 398 MiB combined with 197 MiB for the voice service. This is sampled usage while both processes existed. The larger OCR peak is reported above.

## Delivery and reproduction

[Component pins, implementation checks and licensing](docs/CORE_COMPONENTS.md) · [Preparation](README.md) · [Voice service](voice/README.md). Local APKs under dist/ are ManhwaLens-0.3.0-{universal,arm64}-debug.apk and SIWIS-1.0-{universal,arm64}-debug.apk. The SIWIS service is optional and separately built. Both ARM64 APKs are installed on the Xiaomi. The app ID and native WEBTOON secure window limitation are unchanged.

Run RealPageBenchmarkTest with realPageBenchmark=true and engine=production. Optional arguments are tiny=true, side=1600, or held=true. The test reads private files/ocr-lab/input/full or files/held/input/full. Run CorePipelineTest with core=true and a same-signed SIWIS engine. It skips translation if models are absent. Both test devices had the models. Local raw comparisons, WAVs and hashes remain in dist/core/. No samples, audio, APKs or weights are tracked.
