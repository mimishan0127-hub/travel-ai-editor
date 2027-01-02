# Travel AI Editor — v20.0 Full Changelog (from v19.1.0 `ec9b6d5`)

**Total Modified / Added Files**: 33 files (30 Kotlin files + `AndroidManifest.xml` + 2 Antigravity docs).
**Target Device Optimization**: OPPO Find X8 (Dimensity 9400 / Mali Immortalis-G925 / Android 15).

---

## Wave A — Stability, GPU Shaders, Export Pipeline & Data Integrity (10 Files)

1. **`android-native/app/src/main/AndroidManifest.xml`**
   - Added `android.permission.READ_MEDIA_IMAGES` for Android 13–15 custom image/cover imports.
   - Added `android:largeHeap="true"` to support concurrent 4K export and on-device ONNX inference.
2. **`engine/ExportForegroundService.kt`**
   - Implemented Android 15 `onTimeout(startId, fgsType)` to gracefully cancel active export, release WakeLock, and stop service cleanly.
   - Updated `stop()` to invoke `context.stopService(...)`.
   - Released WakeLock in `startForeground()` error path and enabled `setOnlyAlertOnce(true)` on progress notifications.
3. **`engine/BackupManager.kt`**
   - Replaced untyped SharedPreferences serialization with typed JSON entries (`type` + `value`) to eliminate `Float`→`Int` `ClassCastException` on restore, while remaining backwards-compatible with legacy backups.
   - Switched large file backup copy to buffered streaming.
4. **`engine/TextOverlayRenderer.kt`**
   - Replaced unsynchronized `typefaceCache` with `ConcurrentHashMap`.
   - Switched typewriter text slicing to Unicode `codePointCount` / `offsetByCodePoints` so multi-byte emojis never corrupt into ``.
   - Fixed `neon_glow` alpha blending and added zero-dimension/recycled Bitmap guards.
5. **`engine/AiRuntimeTelemetry.kt`**
   - Replaced non-atomic map read-modify-write with `computeIfPresent` and clamped negative/outlier latency values.
6. **`engine/CinematicMotionTransitionGlEffect.kt`**
   - Fixed all 7 Arm Mali GPU undefined-behavior `smoothstep(edge0 > edge1, ...)` calls to valid `1.0 - smoothstep(lo, hi, ...)`.
   - Prevented `release()` from recycling caller-owned `prevTailBitmap` and isolated GL resource deletes.
   - Added `mode == uInMode` guard so outgoing transitions do not erroneously blend `uPrevTex`.
7. **`engine/LutGlEffect.kt`**
   - Clamped `s_curve` shader input to `[0.0, 1.0]` to stop bright highlight inversion.
   - Isolated GL shader/texture deletion in `release()`.
8. **`engine/VideoExporter.kt`**
   - Moved `saveToGallery()` off the main thread (`Dispatchers.IO`) to eliminate 4K export ANR.
   - Added `IS_PENDING` MediaStore orphan cleanup on write failure.
   - Checked `cancelRequested` inside progress poller, recycled temporary `overlayBmp`, used `OPTION_CLOSEST` + `finally { mmr.release() }` in `extractTailFrameForBlend`, and included `CUSTOM_MEDIA` images in `effectiveExportDurationSec`.
9. **`engine/DraftStore.kt`**
   - Switched draft writes to atomic `Files.move(..., REPLACE_EXISTING)` with sanitized `draftId`.
   - Fixed `gpsLat`/`gpsLng` deserialization with `!o.isNull(...)` and `isFinite()` guards against `NaN`.
10. **`engine/AnalysisCacheStore.kt`**
    - Switched video and Stage-1 cache writes to atomic `Files.move(..., REPLACE_EXISTING)`.
    - Fixed `gpsLat`/`gpsLng` `NaN` serialization/deserialization guards.

---

## Wave B — 6-Stage Full-Watch Vision, Audio DSP & Deepened Taxonomy (8 Files)

11. **`engine/OnDeviceVisionAI.kt`**
    - Added per-detector coroutine mutexes (`faceMutex`, `labelMutex`, `objectMutex`, `ocrMutex`, `poseMutex`) to prevent ML Kit concurrent-call corruption.
    - Fixed `ANIMAL_PET` priority above architecture/nature so pet close-ups aren't misclassified.
    - Expanded signage OCR character filter to allow Thai and Vietnamese scripts.
    - Fixed missing capturing group in CJK repeat regex with precompiled regex constants.
12. **`engine/OnDeviceNeuralSuite.kt`**
    - Wrapped ONNX `SessionOptions` in `.use {}` and guaranteed tensor cleanup in `finally`.
    - Implemented stateful continuous `scanContinuousSpeechVad` preserving Silero VAD v5 `state` / v4 `h, c` hidden states across sequential chunks.
    - Fixed `isOpenScene` check (`SHRINE_TEMPLE`, `WATER_RIVER`, `NATURE_MOUNTAIN`) and removed over-penalization of `烤肉`/`夜市` under region priors.
13. **`engine/FastSequentialFrameDecoder.kt`**
    - Guaranteed `img.close()` inside `finally`, split `codec?.stop()` and `codec?.release()` into independent `runCatching` blocks, and rethrew `CancellationException`.
14. **`engine/OnDeviceAudioAI.kt`**
    - Replaced integer downsampling step with exact fractional `dsPhaseStep = sampleRate / 16000.0` (fixing 22.05 kHz pitch/tempo distortion into YAMNet/VAD).
    - Reset DSP filter/chunk state after `seekTo` + `flush` and split codec `stop()`/`release()`.
15. **`engine/RootTaxonomyEngine.kt`**
    - Added word-boundary matcher `hasWord` to eliminate substring false positives (`street→tree`, `sandwich→sand`, `seat→sea`, `carpet→car`, `party→art`).
    - Expanded `root2` food/landmark terms to cover `clip_concepts.tsv` and wired all 12 `AESTHETIC_CRITIC_NEG` concepts into `criticPen`.
    - Changed `root3` catch-all fallback from `OLD_TOWN_COBBLESTONE` to `URBAN_GENERAL_STREET`.
16. **`engine/VisionTaxonomyCatalog.kt`**
    - Added word-boundary `matchToken`/`hasBoundWord` eliminating `bowl→owl`, `cathedral→cat`, `water→wat`.
    - Removed duplicate 0.5x `learnedPenaltyFn` application and enforced `parentMatches` before tower/castle early returns.
17. **`engine/OfflineGeoLocator.kt`**
    - Added `(0.0, 0.0)`, `NaN`, and coordinate bounds guards.
    - Excluded coastal/urban `"山"` city names (`釜山`, `舊金山`, `檀香山`, `岡山`, `富山`) from `NATURE_MOUNTAIN` tagging.
18. **`engine/MediaAnalyzer.kt`**
    - Fixed 4 misspelled `root4Climate` constants (`SNOW_POLAR_HIGHKEY`, `NEON_URBAN_NIGHT`, `WARM_COZY_INDOOR`, `MIST_FOG_STEAM`).
    - Preserved fine-grained MobileCLIP2 `topSubTag` instead of overwriting with coarse 16 tags, and allowed coarse fallback tags to refine in `assignDynamicTwelveSubClusters`.

---

## Wave C — Precision Beat-Sync, Dual-Brain Editor, 20-Round Self-Review & UI Wiring (13 Files)

19. **`engine/MusicAnalyzerV7.kt`**
    - Mixed stereo L+R channels instead of reading left channel only.
    - Removed `firstPtsSec` offset shift so beat timestamps match true playback time.
    - Improved beat tracking with median interval + dampened ±2 frame phase lock, raised slow-song double-time threshold to `0.78`, and split codec `stop()`/`release()`.
20. **`engine/BeatCutPlannerV7.kt`**
    - Projected `userAnchors` across multi-segment BGM with `1.50f` priority and 40ms cue deduplication protection.
    - Aligned hard-locked clip duration accounting to `VideoExporter.effectiveExportDurationSec`.
    - Clamped `speed` to `0.5f..2.0f` and switched beat-snapped trim points to millisecond-accurate `round3`.
21. **`engine/ChapterStoryPlanner.kt`**
    - Fixed `min(3, usable.size)` crash on small clip pools and hoisted `usedVideoIds` to a `HashSet` for `O(1)` lookup.
22. **`engine/EditorBrain.kt`**
    - Clamped `computePeakCenteredWindow` within valid clip bounds.
    - Added `allMusic` parameter to `snapTimelineToBeats` for multi-segment BGM awareness.
    - Removed duplicate clip insertion when a clip is both `locked` and `mustInclude`, and added non-inverted interval guards on 0.1s micro-samples.
23. **`engine/SelfReviewEngineV7.kt`**
    - Replaced inflated `energyCorrPct` with honest capped correlation scoring.
    - Enforced strict dual-convergence requiring `zeroHardDefects`.
    - Re-aligned `trim_` mutations onto the beat grid and speed-converted transit duration donations.
24. **`engine/AestheticMemory.kt`**
    - Added `isFinite()` guards to prevent `NaN` poisoning of learned user preferences.
25. **`engine/LocalStoryEngine.kt`**
    - Replaced non-thread-safe counter with `AtomicInteger`, switched hardcoded year to dynamic `Calendar.getInstance().get(Calendar.YEAR)`, and sanitized generated hashtags.
26. **`engine/AudioMixerStudioEngine.kt`**
    - Split codec `stop()` and `release()` into independent cleanup blocks.
27. **`MainActivity.kt`**
    - Guarded `transPickerTarget?.let` against null-race crashes and surfaced Play/Share intent errors via `vm.notify(...)`.
28. **`ui/StudioViewModel.kt`**
    - Tracked `flushCurrentDraftAsync` in `saveJob`.
    - Rethrew `CancellationException` in Stage 1, Stage 3-4, and Stage 5-6 coroutines.
    - Awaited `prevJob?.join()` in `importVideos` and `reanalyzeAllVideos` to prevent ONNX session teardown races.
    - Added `currentDraftId` guard in `runAiDirector` so switching drafts mid-review cannot overwrite the wrong project.
    - Passed `allMusic = _state.value.musicList` into manual `snapTimelineToBeats`.
29. **`ui/StudioInspector.kt`**
    - Added `doc.targetDurationSec` to `feasibilityMap` `remember` keys.
    - Computed `actualPeoplePct` using `playDurationSec` so speed-ramped clips reflect real exported time.
    - Cleared stale `segments = emptyList()` when switching BGM tracks.
30. **`ui/AudioStudioBottomSheet.kt`**
    - Preserved manual track order when adjusting the `perTrackSec` slider and invalidated stale `exportedUri`.
31. **`ui/StudioModals.kt`**
    - Synchronized `lockLevel = ClipLockLevel.HARD_USER` / `NONE` across all 15 manual clip edit & lock-toggle actions.
    - Synchronized `fontWeight = 700 / 400` on the bold toggle button.

---

## Documentation Added (2 Files)

32. **`docs/ANTIGRAVITY_HANDOFF_V20.md`** — Full architecture spec, non-negotiable invariants, OPPO Find X8 rules, and subsystem map for Google Antigravity.
33. **`docs/CHANGELOG_V20.md`** — Complete file-by-file v20.0 upgrade log.

---

## Wave D (v21.0) — 5-Round Full-Codebase Carpet-Scan Deep Hardening (14 Files)

- **`engine/OnDeviceVisionAI.kt`**: Added missing `kotlinx.coroutines.sync.withLock` import for per-detector ML Kit mutexes.
- **`engine/EnvelopeAudioProcessor.kt`**: Enforced complete multi-channel PCM frame alignment, clamped `gain` (`0f..4f`), guarded inverted/NaN sidechain ducking windows, and added `NaN`/`Infinity` protection before the soft-knee limiter.
- **`engine/CloudAiDirector.kt`**: Added `!bmp.isRecycled` guard, moved Gemini API key from query string to `x-goog-api-key` header, guaranteed `conn.disconnect()` in `finally`, replaced unsafe JSON calls with `opt*` + clear error message, and replaced hardcoded `2026` with dynamic current year.
- **`engine/DirectorFeasibilityEngine.kt`**: Cached `computeInventory()` once per `evaluateAllDurations()` / `recommendThreeGoldenPlans()` call (10× faster UI recomposition), enabled `0%`/`100%` people bias in 1-tap fix for pure-scenery or pure-people trips, and enforced strictly distinct `short < med < long` golden plan cards.
- **`engine/DraftStore.kt`**: Persisted and restored `TimelineDoc.tripRegionOverride` and `MusicItem.musicGenreHint` across app restarts.
- **`engine/VideoExporter.kt`**: Tracked and recycled all per-clip `prevTailBmp` (up to 33 MB each at 4K) and `subBmp` Bitmaps plus temporary `card_*.png` cache files inside `releaseOwnedExportAssets()` on export completion or error.
- **`engine/AudioMixerStudioEngine.kt`**: Cleaned up orphaned `IS_PENDING = 1` MediaStore entries if MP3 write fails.
- **`ui/NativeMediaPickerSheet.kt`**: Recycled `thumbCache` Bitmaps on `DisposableEffect` dispose to eliminate gallery-scroll OOM and split `mediaPlayer?.stop()` / `mediaPlayer?.release()` into independent `runCatching` blocks.
- **`MainActivity.kt`, `engine/BeatCutPlannerV7.kt`, `engine/EditorBrain.kt`, `ui/StudioInspector.kt`, `ui/AudioStudioBottomSheet.kt`, `ui/StudioModals.kt`**: Eliminated 9 runtime `IllegalArgumentException` empty-range `coerceIn` crash sites (including text overlay zoom-drag, `startPct > 0.95f` music bar, short `<5s` audio clips, and short video trims) and upgraded manual beat-snap trim rounding in `StudioModals.kt` from 100ms truncation to 1ms exact precision (`roundToInt() / 1000f`).

---

## Wave E (v21.0 Final) — Full Module Utilization, UI Polish & Version Bump (38 Files Total)

- **`android-native/app/build.gradle.kts`, `MainActivity.kt`, `EditorBrain.kt`, `StudioModals.kt`, `StudioViewModel.kt`**: Bumped app version to **`21.0.0` (`versionCode = 210`)** and updated all visible in-app headers, AI Director stage titles, forensics panels, and analysis toasts from `v19.0`/`v19.1` to **`v21.0`**.
- **`engine/AnalysisCacheStore.kt`**: Bumped `CACHE_SCHEMA_VERSION` from `191` to **`210`** so v21.0 Silero VAD, YAMNet 22.05kHz resampling, word-boundary taxonomy, MobileCLIP2 fine tags, and stereo L+R music analysis never get shadowed by stale v19.1 caches.
- **`engine/BeatCutPlannerV7.kt`**: Wired `MusicItem.drumCurve` (percussion hit energy) and `MusicItem.pitchTensionCurve` (vocal/melody climax tension) into `buildTimelineCues()` cue strength scoring.
- **`MainActivity.kt`**:
  - Fixed `"⚡ 近72h連拍"` pill label clipping on OPPO Find X8 → `"⚡ 近72h"`.
  - Unified manual clip-trim beat-snap cues (`ClipTrimBottomSheet`) to use `VideoExporter.effectiveExportDurationSec` + `BeatCutPlannerV7.buildTimelineCues(doc, state.musicList, ...)` so manual beat-snapping works accurately across multi-segment BGM, speed ramps, drum hits, pitch peaks, and `userAnchors`.
  - Fixed export summary card to show multi-segment BGM count when `doc.musicPlan.segments` is active.
- **`engine/EditorBrain.kt` & `engine/ChapterStoryPlanner.kt`**:
  - Wired previously unwired UI toggle `TimelineDoc.threeSecShieldEnabled` (`⚡前3秒吸睛護盾`) into `ChapterStoryPlanner.planNarrative(...)`.
  - Wired `SelectClip.visualClutter` into editorial scoring (rewarding clean low-clutter frames and penalizing messy backgrounds).
  - Wired `SelectClip.isWhipPan` into `EditorBrain` transition (`whip_left`/`whip_right`) and speed-ramp (`whip_in_out`) assignment.


---

## Wave F — v21.1.0 (Human-Breathing Musicality + Strict-Chrono Polish + Real-World Screenshot Micro-Fixes)
**Version**: `versionCode = 211`, `versionName = "21.1.0"`, `CACHE_SCHEMA_VERSION = 211`

### 1. Human-Editor Musicality & Unmistakable Dynamic/Percussion Hard-Cuts
- **`MusicAnalyzerV7.kt`**:
  - Tightened `pauseStutterPoints` cooldown (`4.5f` → `2.8f`) to catch closer emotional breath-dips & stutter-returns in 1-minute edits.
  - Lowered `dynamicShiftScored` sudden loud↔soft LUFS threshold (`0.24f` → `0.17f`, cooldown `2.5f` → `2.0f`) so human-audible volume shifts are consistently promoted to `dynamic_shift` cues.
  - Lowered `stdBigHit` contrast (`1.90x` → `1.62x`, `curImp >= 0.30f`), added a dedicated `percussionFillHit` ("咚咚咚" kick/tom/snare burst) branch (`kickNorm >= 0.42f || snareNorm >= 0.46f`, `drumPulse >= 1.50x` local baseline), and lowered `bigHit` cooldown (`1.4f` → `0.95f`).
- **`BeatCutPlannerV7.kt`**:
  - Added strength-weighted `cueReward(cue)` (`strMul = 0.72f + 0.48f * cue.strength`) and boosted `dynamic_shift` + `big_hit` rewards across `SMOOTH`, `DRUM_HITS`, `DYNAMIC_STUTTER`, and `RAPID_BURST` so unmistakable accents dominate steady beats.
  - Replaced mechanical `i % 2` alternating `roleBreathMul` with an **Emotion-Driven Breathing Curve** (quiet verse `musicTension <= 0.38f` → `1.28f` linger/breathe; high-energy chorus `>= 0.68f` → `0.78f`; rapid drum fill → `0.70f`).
  - Relaxed `durErr` multiplier (`1.15f` → `0.58f`) whenever a cut lands dead-on a prime musical accent (`S_CLIMAX`, `user_anchor`, `stutter_return`, `big_hit`, `dynamic_shift`, `drop`, `vocal_surge`), allowing shots to breathe naturally until the exact musical hit.
  - Upgraded `breathBonus` (`+1.45f`) for strong human-rhythm contrast (long breathing shot `>= 3.0s` → crisp accent `<= 2.3s`, or vice versa).

### 2. Strict Chronological (`highlightOrderBias <= 0.45f`) 1-Minute Polish
- **`ChapterStoryPlanner.kt`**:
  - Preserves **100% strict Day 1 → Day 2 → Day 3 chronological order (zero cross-chapter teleportation)**.
  - **Chapter 0 Opening Hero Polish**: Promotes a clean hero/wide establishing clip inside Chapter 0 if index `0` is a weak transit/filler clip.
  - **Intra-Chapter Chorus/Drop Climax Lock**: Aligns the song's primary Chorus/Drop slot with the highest-impact non-transit clip within `±2` slots **inside the same chapter**.

### 3. Real-World OPPO Find X8 Screenshot Micro-Bug Fixes
- **`RootTaxonomyEngine.kt`**:
  - Added missing `"URBAN_GENERAL_STREET" -> "城市街景"` mapping in `labelZh()`.
  - Added scenic/landmark veto on `hasAnimalLbl` / `hasMarineLbl` so night river reflections (`河畔步道`, e.g. Kyoto Kamogawa) are never mislabeled `🐾動物萌寵`.
  - Added street-archway/landmark veto on generic ML Kit `isFoodStreet` so shopping-street entrances (`日本商店街入口`, e.g. Osaka Tsutenkaku) are never mislabeled `🍜美食特寫`.
  - Added walking-vlog hair-graze exemption (`headCutLimit = 0.72f` when protagonist/couple face is intact and expression is natural) so clean couple walking shots aren't falsely killed as `⛔修邊後仍嚴重切頭/半臉紅線淘汰`.


---

## Wave G — v22.0.0 (Universal Daily-Life × Global-Travel 6D Taxonomy + Human-Editor Brain Choreography)
**Version**: `versionCode = 220`, `versionName = "22.0.0"`, `CACHE_SCHEMA_VERSION = 220`
**Highest Invariant Preserved**: 100% 6-Stage Full-Watch Footage Analysis (zero frame skipping) + 20-Round Full-Timeline Dual-Brain Self-Review.

### 1. Universal 6-Dimensional Taxonomy & Dual-Label Semantics (`StudioModels.kt`, `RootTaxonomyEngine.kt`, `MediaAnalyzer.kt`)
- Added backward-compatible fields `secondarySubjectType`, `root6NarrativeRole`, and `cameraGrammarTag` to `SelectClip`, `TimelineClip`, `AnalysisCacheStore`, and `DraftStore`.
- Expanded `RootTaxonomyEngine` to cover both **Daily Life** (`FAMILY_KIDS_PLAY`, `PET_DAILY_COMPANION`, `HANDS_POV_CRAFT`, `OBJECT_HERO_MACRO`, `COOKING_BAKING`, `WORK_STUDY_DESK`, `UNBOXING_HAUL`, `FITNESS_SPORT`, `CAMPING_PICNIC`, `CELEBRATION_PARTY`, `HOME_KITCHEN_LIVING`, `GYM_COURT_STUDIO`, `PARK_NEIGHBORHOOD`) and **Global Travel** (`THEME_PARK_RIDE`, `WATER_SPORT_DIVE`, `WINTER_SNOW_PLAY`, `EURO_PLAZA_CATHEDRAL`).
- Added extreme-scene exemptions: Snow/Glacier (`isSnowAlpine`), Aurora/Night Sky (`isAuroraNightSky`), Steam/Mist Food/Onsen (`isSteamMistFood`), Ticket/Sign Bridge (`isTicketOrSignBridge`), and lively Kids/Pets framing tolerance (`isVividKidsOrPet`).
- Added **Dimension 5 Camera Grammar** (`PUSH_REVEAL`, `PAN_ORBIT`, `POV_INSERT`, `STATIC_BREATHE`, `ESTABLISHING_WIDE`, `CLOSE_UP_DETAIL`, `FOLLOW_WALK`, `MEDIUM_ACTION`) and **Dimension 6 Narrative Role** (`HOOK_MAGNET`, `ESTABLISHER`, `CORE_EXPERIENCE`, `DETAIL_INSERT`, `BREATHING_VISTA`, `TRANSIT_CONNECTOR`, `CHAPTER_BRIDGE_INSERT`, `CLOSER_ECHO`) with full Traditional Chinese `labelZh()` mappings.

### 2. Extreme-Genre Adaptive Musicality & Perceptual Hard-Cut Sync (`MusicAnalyzerV7.kt`, `BeatCutPlannerV7.kt`)
- Added **Loudness-War Adaptive Percentile `dynamicShift`** fallback (Top 12% energy + spectral transitions) for compressed EDM/K-Pop tracks.
- Elevated top `chord_attack` cues to `S_CLIMAX` on drumless acoustic/piano/string tracks (`isMelodicAcoustic`).
- Wired **Root-6 Narrative Role × Musical Tension** choreography into `BeatCutPlannerV7` (`BREATHING_VISTA` lingers `1.34x` in quiet verses; `DETAIL_INSERT` & `CHAPTER_BRIDGE_INSERT` stay crisp on rapid drum fills / chapter opens; `CLOSER_ECHO` holds on outro).
- Added **-35ms Perceptual Visual Lead-in** on hard-cut `big_hit`/`stutter_return`/`drop` cues, **Scale-Contrast Hard-Cut Bonus**, and **Speech Word Protection** (`clip.hasSpeech && d < 1.85f` penalty).

### 3. Strict-Chrono Shot Grammar & Human Feel Index (`ChapterStoryPlanner.kt`, `SelfReviewEngineV7.kt`, `EditorBrain.kt`)
- **Intra-Chapter Ticket/Sign Bridge Front-Placement** + **Anti-Jump-Cut Interleaver** (separates consecutive identical-scale close-up selfies using same-chapter `DETAIL_INSERT` / scenery while keeping 100% strict Day 1 → Day 2 → Day 3 chronological order).
- **Human Feel Index** in `SelfReviewEngineV7`: penalizes monotone equal-length pacing (requires both breathing holds `>= 3.0s` and crisp accents `<= 2.0s` in 8+ clip timelines) and abrupt short outros.
## Wave H — v22.1.0 Classification Root Reform + Wave 1 P0 + Wave 2 Full Module Utilization (versionCode 221, CACHE_SCHEMA_VERSION 221)

### 1. Classification Root Reform (`RootTaxonomyEngine.kt`) — 6 Real-World Field Bugs Eliminated
- Moved word-boundary tokenizer `lblTokens` / `hasWord()` to the top of `classify5D()` and replaced all substring `.contains()` matches on ML Kit labels, eliminating false matches (`"cat"` in `"vacation"`, `"pet"` in `"carpet"`, `"ice"` in `"rice"`, `"star"` in `"restaurant"`, `"spa"` in `"space"`, `"ski"` in `"skin/skirt"`).
- Removed bare Chinese characters `"鳥"` (matched `千本鳥居`) and `"馬"` (matched `繪馬`/`馬路`) from `clipHasAnimalConcept`, using explicit animal terms while excluding `招財貓`.
- Added `clipIsIconicLandmarkOrWater`, `clipIsSouvenirOrDaruma`, and `clipIsExplicitTransit` semantic guards so background passing cars in front of Heian Shrine Torii or Kamogawa never hijack to `TRANSPORT_RIDE`, souvenir/Daruma counters never misclassify as `FOOD_SHOP` or `PROTAGONIST_BACK_TRACK`, and fast indoor/Torii pans never trigger `OUTDOOR_ADVENTURE`.
- Reordered `deriveSubjectType()` so `NATURE_WATER` precedes `CRAFT_SOUVENIR` / `POV_HAND_OBJECT`, moved `RELIGIOUS_SACRED_SITE` & `OLD_TOWN_COBBLESTONE` ahead of `ALPINE_MOUNTAIN_GLACIER`, and split non-snow hills into `MOUNTAIN_HILL_TRAIL` (`山林步道`).

### 2. Wave 1 (P0) — Golden Core Plateau, Zero Dropped Fields, 3 Self-Review Scalpels & Zero `!!`
- **0.10s Contiguous Plateau Golden Core (`MediaAnalyzer.kt`)**: Upgraded `coreStartSec`/`coreEndSec` from fixed symmetric offsets to contiguous clean high-appeal `microSamples` plateau expansion around `peakSec`.
- **`actionStartSec` Propagation (`StudioModels.kt`, `EditorBrain.kt`, `DraftStore.kt`, `SelfReviewEngineV7.kt`)**: Added `actionStartSec` to `TimelineClip` and persisted all 6D fields + `actionStartSec` in `DraftStore`.
- **Zero Dropped Fields in `SelfReviewEngineV7.replaceClipWithSelect`**: Restored all 11 previously dropped fields (`secondarySubjectType`, `root6NarrativeRole`, `cameraGrammarTag`, `capturedAtMs`, `panX`, `endsWithSettle`, `audioSceneTag`, `lufsNormGain`, `detectedSignText`, `hasActionPose`, `actionStartSec`).
- **3 New Self-Review Scalpel Mutations (`SelfReviewEngineV7.kt`)**: Added Candidate V (`mutateInjectBreathingContrast`), Candidate W (`mutateExtendOutroHold`), and Candidate X (`mutateFixIntentMismatch`).
- **Zero `!!` Force-Unwraps**: Replaced all 6 remaining `!!` calls across `AudioMixerStudioEngine.kt`, `FastSequentialFrameDecoder.kt`, and `OnDeviceNeuralSuite.kt` with null-safe early exits/guards.

### 3. Wave 2 (P1) — 100% Module Utilization (`ChapterStoryPlanner.kt`, `BeatCutPlannerV7.kt`)
- Wired `SelectClip.centerPop`, `SelectClip.isSilentTimelapse`, `SelectClip.secondarySubjectType`, and `MusicItem.moodLabel × SelectClip.moodTone` synergy directly into `ChapterStoryPlanner.seededScore()`.
- Wired `MusicItem.introEndSec` (`1.18x` breathing intro) and `MusicItem.outroStartSec` (`1.28x` lingering outro) into `BeatCutPlannerV7` DP pacing.
## Wave I — v22.2.0 4-Layer Weighted Evidence-Fusion & Semantic Authority Architecture (versionCode 222, CACHE_SCHEMA_VERSION 222)

### 1. Layer 1 — CLIP Visual-Semantic Authority (`RootTaxonomyEngine.kt`, `MediaAnalyzer.kt`)
- Passed `clipTopSubjectName`, `clipTopConfidence`, and `personSegAreaRatio` into `RootTaxonomyEngine.Signals` (backward-compatible defaults).
- Established **CLIP High-Confidence Sovereignty** (`clipTopConfidence >= 0.72f`): when 20-frame averaged MobileCLIP strongly identifies a landmark, river, scenery, shop, or souvenir, single-sensor noisy ML Kit words (`grill`, `food`, `car`, `cat`) can no longer override the primary category without CLIP corroboration.
- Removed bare `hasWord("grill")` from `isFoodGrill` (fixed Osaka Shinsekai iron-lattice archway being misclassified as `FOOD_GRILL_STEAK_BBQ` / `燒烤牛排`).

### 2. Layer 2 — Multi-Sensor Human Fusion (`RootTaxonomyEngine.kt`)
- Added `hasOccludedHumanHero` fusing `FaceDetector` + `BodyPose` + `PersonSegmenter` + `CLIP Selfie` signals so protagonists wearing hats, masks, or side profiles (`faceAreaRatio < 2%`) are accurately classified as `PROTAGONIST_SOLO`/`PROTAGONIST_COUPLE` instead of falling through to `HANDS_POV_CRAFT` / `POV_HAND_OBJECT` (`🎁文創小物`).

### 3. Layer 3 — Same-Video Cross-Slice Temporal Consensus (`MediaAnalyzer.kt`)
- Added a post-selection temporal consensus pass per video: when `>= 66%` of non-people slices in the same video agree on a dominant landmark/water/scenery/souvenir subject, single-slice outlier glitches (`FOOD_SHOP`/`TRANSPORT_RIDE` lacking CLIP confirmation) are smoothed to the video's consensus subject.

### 4. Layer 4 — Single Source of Truth UI Badge (`MainActivity.kt`)
- Removed the legacy `s.detectedSignText.isNotBlank() -> "🪧地標"` override on card thumbnails so the top-right badge always matches `s.subjectType` (eliminating upper-right `🪧地標` vs bottom `🎁文創小物` / `🥰主角互動` contradictions).


## v23.0.0 (versionCode 230)
- **Fix (Deep Audit x10)**: Top-1 CLIP Sovereignty (`clipTopDescZh`) prevents weak #2/#3 labels from hijacking high-confidence #1 scenes; effective multi-sensor human ratio display; `allowBackup="false"`; `RAIN_STORMY_WET` & English `moodTone` matching; `CancellationException` rethrow in 3 suspend engines; 9 missing `cameraGrammarTag`/`REJECTED` Chinese labels; safe `lastOrNull()` on segmentation masks; Self-Review Candidate W/X guards; `LazyVerticalGrid` `key = { it.id }` 120Hz scrolling.
- **Perf (100% Full-Watch Preserved)**: Dual-Session Parallel MobileCLIP2 (`clipDualExec`) splits even/odd temporal frames across `clipSession` & `clipSession2` with zero frame skipping (~35–45% faster CLIP).
- **Feature (Wave 1 Unified Clip DNA)**: `EditorBrain.pickTopCoverCandidates()`, `StudioViewModel.quickGenerateVariant()`, `BeatCutPlannerV7.nudgeClipCutByBeat()`.
- **UI (Obsidian Cinema Pro)**: Neutral Carbon OLED palette (`#08080A` / `#111116`), `0.6dp` hairline borders, calm 6D capsules, Obsidian Floating Dock — 100% existing controls preserved.


## v23.1.0 (versionCode 231)
- **Director Soul Brain & Anti-False-Kill Grading**: Eliminated winter mask (`MASK_WALK`), Rule-of-Thirds `focusX`, and natural vlog false-kills; added Cinematic Coverage Exemption fixing `DUP 0/10` 78-point stall; added Cognitive Read Budget, Unbroken Magic Moment Lock, 90s long-edit pacing stretch, and Human-Readable 3-Soul Director Commentary.
- **Deep Bug Fixes**: Landmark > Arcade > Road sovereignty (Shinsekai archway), Back-View Single Source of Truth, `AnalysisCacheStore` persistence of `mustInclude`/`isMemoryLocked`/`dayIndex`/`sceneGroupId`, clean-frame thumbnail selection from `microSamples`, removed stale `v22.0` strings.
- **Minimalist Director Desk & Hidden Field Guide**: Added `📖 說明書` Obsidian sheet with 3 one-tap Golden Recipes (招牌日本旅拍 / 30s 高燃 Reels / 90s 療癒電影), 2-column symmetrical Pro Toggle Grid, 4-column quick duration bar (`30s/60s/90s/2分`), wired `👑 封面` and `🥁 ±1 拍` controls, fixed `↩/↪` alignment and bottom sticky bar overlap.

## Wave M — v24.0.0 (20-Core Global Documentary Architecture)
- **Core #1 (`ProjectAnalysisQueue.kt` + `MainActivity.kt` + `ExportForegroundService.kt`)**: Non-blocking 50ms optimistic multi-project queue with persistent global top banner, Prioritize/Stop controls, and foreground notification queue counter.
- **Core #2 (`RootTaxonomyEngine.kt` + `StudioModals.kt`)**: `< 78%` CLIP abstention + `>= 8%` margin gate, physical anti-hallucination gates for Café/Train, type-safe `Root3Const` fixing Shinsekai Archway (`MODERN_SKYLINE_TOWER`), unified `computeUnifiedHumanRatio()` single source of truth, and clean `customTagInput`.
- **Core #3 (`ChapterStoryPlanner.kt`)**: Batch-level time-block station consensus, circadian `04:00 AM` day boundary, and 45-second Take clustering (`siblingGroupId`).
- **Core #4 (`StudioViewModel.kt`)**: One-tap Same-Space Batch Category Override (`batchApplyStationCategory`).
- **Core #5–#20 (`V24CoreArchitectures.kt` + `AnalysisCacheStore.kt` + `OnDeviceNeuralSuite.kt` + `CoreBrainRegressionTest.kt`)**: Thermal/Memory Watchdog, CI-gated Golden Regression Unit Tests, strict microsecond `TimecodeContract` with action-completion guard, Non-Destructive A/B/C Timeline Snapshots & Director Intent Vector, Android 15 URI Health Audit, Per-5-Clip Atomic Checkpoint + Poison-Pill guard, Heterogeneous 4-Tier Timestamp Recovery, Offline Semantic Search & Swap Alternative, Privacy/Cringe Safety Gate, 3-Tier WebP Thumbnail Cache, White-Box Decision Trace & Diagnostic JSON Export, Feature vs. Rule Cache Separation (`FEATURE_SCHEMA_VERSION = 240`, 0.2s rule-only recompute), Incremental Content Fingerprinting, Ref-Counted ONNX Model Lifecycle, Storage Quota GC, and Portable `.taiproj` / Standard FCPXML 1.9 / CMX 3600 EDL Export.

## Wave N — v24.1.0 (14-Point Full-System Audit & Hardening)
- Retired 26KB orphan `FastSequentialFrameDecoder.kt`.
- Wired `ThermalMemoryWatchdog` into `OnDeviceNeuralSuite` dual-session CLIP gate & converted `maybeCooldown()` to non-blocking `suspend delay()`.
- Added `< 78%` physical evidence gate for Transit Hubs in `RootTaxonomyEngine.kt`; unified Stage 2 & Stage 5-6 to `04:00 AM` circadian day boundary (`MediaNormalizer.circadianDayKey`).
- Wired `MusicItem.lufsCurve` & `tempoDensityCurve` breathing multiplier + `TimecodeContract.snapOutWithActionGuard()` into `BeatCutPlannerV7.kt`; added `isProtectedGoldenBeatCue()` shield (`hits`, `dynamicShiftPoints`, `pauseStutterPoints`, `strongDownbeats`) + safe `firstOrNull()`/`lastOrNull()` into `SelfReviewEngineV7.kt` & `ChapterStoryPlanner.kt`.
- Hardened `StudioViewModel.kt`: independent non-cancellable `flushCurrentDraftAsync()`, routed `reanalyzeAllVideos()` through `ProjectAnalysisQueue`, synced `cancelAnalysis()`, added Stage 3-4 queue progress + per-5-clip `AtomicCheckpointEngine` persistence, auto-executed `applyV24BatchConsensusAndTakeClusters()` at Stage 6, refreshed `timelineSnapshots` on `loadDraft()`, released unused URI permissions on `deleteDraft()`, and added pre-export 2.5x `StorageQuotaGC` check.
- Hardened `DraftStore` per-draft lock + atomic writes, `AnalysisCacheStore.saveMusicCache` atomic write, and removed `doc.aspectRatio` from `ExoPlayer` `remember` key in `StudioModals.kt` for 0ms aspect switch.


## v25.0.0 (versionCode = 250) — 24-Layer Cognitive Reasoning Brain & 12×12 Universal Taxonomy
- **24-Layer Cognitive Brain (`engine/CognitiveReasoningEngine.kt`)**:
  - Stage 0 Physical Hygiene Gate + Stage A 12 Mutually Exclusive Physical Trunks + Stage B 12 De-Localized Branches per Trunk (144 Universal Themes) with Z-Score (`z >= 1.85σ`) & Margin (`>= 0.08`) honest abstention.
  - 6 Hard Physical Vetoes: 3D Depth Flat-Plane + Price-Tag OCR (`¥/$/€`), Rigid-vs-Living Optical Flow, Back-View Vista Sovereignty, Real-Animal 3-Lock Gate, Sky-Infinity Outdoor vs Ceiling-Close Indoor Gate, and Zero Critic Leak (`NO_SUBJECT_DEFECT` strictly excluded from `clipTopSummary`).
  - Layer 15 Auto Letterbox Black-Bar Crop + Layer 19 DJI D-Log M / 10-bit HDR Auto Tone-Stretch on AI analysis tensors only (`OnDeviceNeuralSuite.kt`).
  - Layer 22 Flagship Backbone Hot-Swap Loader (`siglip2_base_vision.onnx` / `mobileclip_s2_vision.onnx` in `filesDir/models/` with automatic fallback to bundled `mobileclip_s0_vision.onnx`).
  - Layer 9 + 24: 1-Shot User Visual Prototype Bank + On-Device Weight Calibration Adapter hooked into `StudioViewModel.overrideSelectSubject()`.
  - Trip-Wide Visual-Graph Episode Self-Correction + Recurring Protagonist Face Lock wired at Stage 6 (`ChapterStoryPlanner.applyV24BatchConsensusAndTakeClusters()`).
- **De-Localized `clip_concepts.tsv`**: All 28 hardcoded Kyoto/Osaka/Tokyo/Thailand/Taiwan/Korea/Vietnam proper nouns replaced with universal physical descriptions (exact 192-line alignment preserved).
- **UI & Regression Tests**: Added 1-line `💡 思考推論` inside Inspector card (`StudioModals.kt`), active backbone display in v25 Settings Toolbox (100% of existing buttons preserved), and 5 adversarial OPPO Find X8 golden regression tests in `CoreBrainRegressionTest.kt`.
- **Full Spec Archived**: `docs/V25_COGNITIVE_BRAIN_SPEC.md`.
