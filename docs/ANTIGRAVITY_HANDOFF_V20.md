# Travel AI Editor — v20.0 Architecture & Google Antigravity Handoff Specification

> **Document Purpose**: Authoritative engineering handoff for **Google Antigravity** (and future maintainers) summarizing the v20.0 deep audit, architecture hardening, precision beat-sync upgrade, taxonomy/model utilization alignment, and non-negotiable product invariants.
> **Base Version**: v19.1.0 (`ec9b6d5`) → **Upgraded Version**: **v20.0**
> **Target Device Profile**: **OPPO Find X8** (MediaTek Dimensity 9400, `arm64-v8a`, Arm Mali Immortalis-G925 GPU, 12–16 GB RAM, Android 15 / ColorOS 15).

---

## 1. Non-Negotiable Product Invariants (DO NOT REGRESS)

1. **6-Stage 100% Full-Watch Footage Analysis (`StudioViewModel.runSixStageVideoReview` + `MediaAnalyzer`)**
   - Every imported clip MUST continue to pass through **all 6 full-watch stages** (Stage 1 pre-scan → Stage 2 trip/geo clustering → Stage 3-4 dense 0.25s + 0.1s + 20-frame MobileCLIP2 inspection → Stage 5-6 missed-window rescue & 10-axis scarcity verification).
   - **NEVER** skip stages, downsample away full-watch coverage, or replace multi-round watching with single-pass heuristics.
   - `CancellationException` MUST always be rethrown in Stage 1, Stage 3-4, and Stage 5-6 coroutines, and `importVideos` / `reanalyzeAllVideos` MUST await `prevJob?.join()` before starting a new run so `finally { OnDeviceNeuralSuite.releaseAll() }` from a canceled job never tears down an active run's ONNX sessions.

2. **Preserve Existing UI Buttons & Options**
   - All existing Compose controls, sliders, pills, and modals are intentionally preserved.
   - When modifying clip properties in `StudioModals.kt`, ALWAYS keep `locked` and `lockLevel` synchronized (`ClipLockLevel.HARD_USER` / `ClipLockLevel.NONE`), and keep `bold` and `fontWeight` (`700` / `400`) synchronized on `TextOverlay`.

3. **Precision Beat-Sync & `userAnchors` Priority**
   - `MusicAnalyzerV7`, `BeatCutPlannerV7`, `EditorBrain`, `SelfReviewEngineV7`, and `VideoExporter` share **one unified timing truth**: `VideoExporter.effectiveExportDurationSec(clip, doc, safeMode = false)`.
   - `userAnchors` (user-tapped beat pins) MUST project cleanly across both single-track and multi-segment BGM plans, receive priority weight `1.50f`, and be protected from 40ms cue deduplication loss.
   - All clip `inSec`/`outSec` beat snaps use millisecond-accurate `round3` rounding (0.001s), NOT coarse 0.1s truncation, and `SelfReviewEngineV7` mutations (including `trim_` mutations) MUST re-snap onto the beat grid rather than drifting off-beat.

4. **Deepened Fine-Grained Travel Taxonomy & 100% Model Utilization**
   - **NEVER** overwrite fine-grained MobileCLIP2 `topSubTag` (164 semantic concepts + 16 `AESTHETIC_CRITIC_POS` + 12 `AESTHETIC_CRITIC_NEG` in `clip_concepts.tsv`) with coarse 5-Root fallback tags.
   - Token matching in `RootTaxonomyEngine` and `VisionTaxonomyCatalog` MUST use word-boundary matching (`hasWord` / `hasBoundWord`) to prevent false-positive substring matches (`"street"→"tree"`, `"sandwich"→"sand"`, `"seat"→"sea"`, `"carpet"→"car"`, `"party"→"art"`, `"bowl"→"owl"`, `"cathedral"→"cat"`, `"water"→"wat"`).
   - `RootTaxonomyEngine.root4Climate` constants MUST strictly match `MediaAnalyzer` (`SNOW_POLAR_HIGHKEY`, `NEON_URBAN_NIGHT`, `WARM_COZY_INDOOR`, `MIST_FOG_STEAM`).

---

## 2. OPPO Find X8 (Dimensity 9400 / Mali Immortalis-G925 / Android 15) Engineering Rules

- **Arm Mali GLSL Compliance (`CinematicMotionTransitionGlEffect.kt`, `LutGlEffect.kt`)**:
  - Mali GPUs exhibit undefined behavior (black/corrupted frames) when `smoothstep(edge0, edge1, x)` is called with `edge0 >= edge1`. Always write `1.0 - smoothstep(lo, hi, x)` where `lo < hi`.
  - Always clamp `s_curve` inputs to `[0.0, 1.0]` before cubic Hermite evaluation to prevent 10-bit/HDR highlight inversion.
  - Never recycle caller-owned `prevTailBitmap` inside `GlShaderProgram.release()`; isolate each GL delete call in its own `runCatching` block.
- **Android 15 Foreground Service & Permissions (`AndroidManifest.xml`, `ExportForegroundService.kt`)**:
  - `ExportForegroundService` implements `onTimeout(startId, fgsType)` to gracefully cancel export, release WakeLock, and call `stopSelf()` before Android 15's `dataSync` timeout throws `RemoteServiceException`.
  - `AndroidManifest.xml` declares `READ_MEDIA_IMAGES` (for custom photo/cover imports) and `android:largeHeap="true"` (for 4K + multi-ONNX concurrent workloads on 12–16 GB RAM).
  - `VideoExporter.saveToGallery()` runs strictly on `Dispatchers.IO` (never main thread) and cleans up orphaned `IS_PENDING = 1` MediaStore entries on failure.

---

## 3. Core Subsystem Map (v20.0 State)

| Subsystem | Key Files | v20.0 Upgraded Behavior |
|---|---|---|
| **Media & 6-Stage Vision** | `MediaAnalyzer.kt`, `OnDeviceVisionAI.kt`, `OnDeviceNeuralSuite.kt`, `FastSequentialFrameDecoder.kt` | Per-detector mutexes (`faceMutex`/`labelMutex`/`objectMutex`/`ocrMutex`/`poseMutex`); stateful continuous Silero VAD (`scanContinuousSpeechVad`); `ANIMAL_PET` priority fix; Thai/Vietnamese OCR support; precompiled CJK repeat regex; `SessionOptions.use{}` & `finally` tensor/image cleanup. |
| **Taxonomy & Geo** | `RootTaxonomyEngine.kt`, `VisionTaxonomyCatalog.kt`, `OfflineGeoLocator.kt` | Word-boundary matching; all 12 `AESTHETIC_CRITIC_NEG` penalties wired; `root3` catch-all changed to `URBAN_GENERAL_STREET`; `(0.0, 0.0)`/NaN GPS guards; coastal/city `"山"` false-mountain exclusions (釜山/舊金山/檀香山/岡山/富山); fine MobileCLIP2 tags preserved through `assignDynamicTwelveSubClusters`. |
| **Audio & Beat Engine** | `MusicAnalyzerV7.kt`, `OnDeviceAudioAI.kt`, `BeatCutPlannerV7.kt`, `AudioMixerStudioEngine.kt` | Stereo L+R downmix; removed `firstPtsSec` offset; median-interval + dampened ±2 frame phase-lock; 0.78 double-time guard for slow ballads; exact fractional `dsPhaseStep = sampleRate / 16000.0` (fixing 22.05 kHz YAMNet pitch shift); DSP state reset on `seekTo`; multi-segment `userAnchors` projection; hard-lock `effectiveExportDurationSec`. |
| **Dual-Brain & Self-Review** | `EditorBrain.kt`, `ChapterStoryPlanner.kt`, `SelfReviewEngineV7.kt`, `AestheticMemory.kt`, `LocalStoryEngine.kt` | Clamped `computePeakCenteredWindow`; `allMusic` wired into `snapTimelineToBeats` (auto & manual); removed locked+mustInclude duplicate bug; honest `energyCorrPct` cap; strict dual-convergence requiring `zeroHardDefects`; beat-realigned `trim_` mutations; NaN guards in `AestheticMemory`; thread-safe `AtomicInteger` & dynamic year in `LocalStoryEngine`. |
| **Export, Persistence & UI** | `VideoExporter.kt`, `DraftStore.kt`, `AnalysisCacheStore.kt`, `BackupManager.kt`, `TextOverlayRenderer.kt`, `StudioViewModel.kt`, `StudioInspector.kt`, `AudioStudioBottomSheet.kt`, `StudioModals.kt`, `MainActivity.kt` | Atomic `Files.move(..., REPLACE_EXISTING)` for drafts & analysis caches; typed SharedPreferences backup/restore; Unicode code-point emoji typewriter slicing; `ConcurrentHashMap` typeface cache; `currentDraftId` guard in `runAiDirector`; manual track order preserved in `AudioStudioBottomSheet`. |

---

## 4. Guidance for Future Antigravity Sessions

1. **Before editing beat-sync or export duration logic**: Always route duration math through `VideoExporter.effectiveExportDurationSec(clip, doc, safeMode = false)`. Never mix raw `(outSec - inSec) / speed` with `effectiveExportDurationSec` in the same timeline pass.
2. **Before editing `MediaAnalyzer` or `RootTaxonomyEngine`**: Verify any new scene keywords against `android-native/app/src/main/assets/models/clip_concepts.tsv` (192 lines) and always use `hasWord` / `hasBoundWord` instead of raw `.contains(...)`.
3. **CI/CD Build Pipeline**: Pushing to `main` automatically triggers `.github/workflows/build-android-apk.yml` (verified green on Run #1, ~4m30s, producing `travel-ai-editor-debug-apk`).

---

## 5. v21.0 Final Additions (5-Round Carpet-Scan & Full Module Wiring)

- **Version & Cache Schema**: `versionCode = 210`, `versionName = "21.0.0"`, `AnalysisCacheStore.CACHE_SCHEMA_VERSION = 210`, UI header `Travel AI Studio v21.0`.
- **Previously Unwired Signals Now Live**:
  - `MusicItem.drumCurve` & `MusicItem.pitchTensionCurve` → wired into `BeatCutPlannerV7.buildTimelineCues()` cue strength.
  - `TimelineDoc.threeSecShieldEnabled` (`⚡前3秒吸睛護盾`) → wired from `StudioInspector` → `EditorBrain` → `ChapterStoryPlanner.planNarrative()`.
  - `SelectClip.visualClutter` → wired into `ChapterStoryPlanner.seededScore()`.
  - `SelectClip.isWhipPan` → wired into `EditorBrain` `whip_left`/`whip_right` transitions & `whip_in_out` speed ramps.
  - `TimelineDoc.tripRegionOverride` & `MusicItem.musicGenreHint` → persisted/restored in `DraftStore`.
- **Manual Trim Beat-Snap Unified Truth**: `MainActivity.kt` `ClipTrimBottomSheet` now computes `clipStartInTl` via `VideoExporter.effectiveExportDurationSec` and obtains cues via `BeatCutPlannerV7.buildTimelineCues(doc, state.musicList, ...)` with 1ms `roundToInt() / 1000f` precision in `StudioModals.kt`.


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


---

## Wave J — v23.0.0 (2027-01-01): 10 Deep Bug Fixes + 6-Layer Top-1 Sovereignty + Dual-Session Parallel CLIP + Obsidian Cinema Pro UI + Wave 1 Unified Clip DNA

- **Version**: `versionCode = 230`, `versionName = "23.0.0"`, `CACHE_SCHEMA_VERSION = 230` (auto-invalidates v22.2 cache on upgrade; `android:allowBackup="false"` prevents Android Auto Backup from restoring stale cache across uninstalls).
- **10 Code-Verified Deep Bugs Fixed**:
  1. `RootTaxonomyEngine.kt` + `MediaAnalyzer.kt`: Added `clipTopDescZh` Top-1 Sovereignty + Top-1/Top-2 margin check so weak #2/#3 labels in `top3Summary` (e.g., hidden `串炸` or 46% `御守`) can never hijack a 99% `日本商店街入口鐵牌樓` or 72% `神社雙手合十虔誠參拜`.
  2. `StudioModals.kt`: Fixed `0% / 100%` human ratio display by fusing `faceAreaRatio` with `root0Subject` / `faceCount` continuous evidence.
  3. `AndroidManifest.xml`: `android:allowBackup="false"` to stop OS cloud backup from restoring pre-uninstall cache.
  4. `MediaAnalyzer.kt` (`RAIN_STORMY_WET`) + `ChapterStoryPlanner.kt` (English `moodTone` matching: `CALM_HEALING`, `EPIC_SCENIC`, `WARM_JOY`, `HIGH_CLIMAX`).
  5. `FastSequentialFrameDecoder.kt`, `AudioMixerStudioEngine.kt`, `MusicAnalyzerV7.kt`: Proper `kotlinx.coroutines.CancellationException` rethrow in all suspend catch blocks.
  6. `RootTaxonomyEngine.labelZh()`: Added all 9 missing `cameraGrammarTag` / `REJECTED` Chinese labels.
  7. `OnDeviceNeuralSuite.kt`: Replaced `masksOpt.get().last()` with safe `lastOrNull()`.
  8. `SelfReviewEngineV7.kt`: Added duration-balance guard to Candidate W and strict `capturedAtMs` chronology guard to Candidate X.
  9. `OnDeviceNeuralSuite.kt`: Activated `clipDualExec` 2-thread daemon executor to run all 19 temporal MobileCLIP2 frames in parallel across `clipSession` & `clipSession2` (zero frame skipping, 100% full-watch preserved, ~35–45% faster CLIP).
  10. `MainActivity.kt`: Added `key = { it.id }` to `LazyVerticalGrid` `items(filtered)` for 120Hz scrolling stability.
- **Wave 1 Unified Clip DNA Modules**:
  - `EditorBrain.pickTopCoverCandidates()` (Module #6: Cover/Thumbnail ranking from unified Clip DNA).
  - `StudioViewModel.quickGenerateVariant(targetDurationSec)` (Module #9: 15s/30s/60s cache-based variants).
  - `BeatCutPlannerV7.nudgeClipCutByBeat()` + `StudioViewModel.nudgeClipByBeat()` (Module #10: ±1 beat micro-nudge).
- **Obsidian Cinema Pro UI Redesign**:
  - Neutral Carbon OLED palette (`#08080A` / `#101014` / `#16161C` / `#1C1C23`) with `0.6dp` hairline borders, converged calm 6D capsules, and Obsidian Floating Dock — 100% of existing buttons/options preserved.
- **Next Planned Wave (v23.1.0)**: Wave 2 Export GPU/Audio modules (#1 Hard-Cut Micro-Punch, #2 Auto Horizon Leveler, #3 Scene-Boundary Pre-Lap Audio, #4 Cross-Clip Exposure/WB Bridge, #7 Smooth Auto-Reframe 16:9↔9:16, #8 Adaptive Voice Isolation & De-Wind DSP).


---

## Wave K — v23.1.0 (2027-01-01): Director Soul Brain + Anti-False-Kill Grading + 8 Deep Bug Fixes + Minimalist Director Desk & Hidden Field Guide

- **Version**: `versionCode = 231`, `versionName = "23.1.0"`, `CACHE_SCHEMA_VERSION = 231`.
- **Director Soul Brain & Anti-False-Kill Grading**:
  - `ChapterStoryPlanner.kt`: Removed Rule-of-Thirds `focusX` edge-crop penalty (`faceCroppedRatio >= 0.50f` only), removed `MASK_WALK` & walking-vlog false-kill from `hasNegativePersonBehavior()`, relaxed `harshSideYaw` (`32°→52°`) & `isOversizedBigHead` (`0.11→0.22`). Added `computeCognitiveReadSec()` (Visual Cognitive Load Budget) and `isUnbrokenMagicMoment()` (Unbroken Magic Moment Lock).
  - `SelfReviewEngineV7.kt`: Fixed `DUP 0/10` root cause by adding Cinematic Coverage Exemption (`shotScale` or `subjectType` shift across different video files is no longer penalized as duplicate); added `buildHumanDirectorNote()` for human-readable 3-Soul Director Commentary.
  - `BeatCutPlannerV7.kt`: Lowered long-edit stretch threshold from `110s` to `80s` to cleanly support 90s films.
  - `RootTaxonomyEngine.kt`: Landmark > Arcade > Road sovereignty (`鐵牌樓/通天閣/新世界鐵塔` → `ARCHITECTURE_LANDMARK`) and Back-View Single Source of Truth (`hasBackViewPose` → `PROTAGONIST_BACK_TRACK`).
  - `AnalysisCacheStore.kt`: Persisted `mustInclude`, `isMemoryLocked`, `dayIndex`, `sceneGroupId`.
  - `MediaAnalyzer.kt`: Clean-frame thumbnail picker from `microSamples` avoids blurry/cropped frames.
- **Minimalist Director Desk + Hidden Field Guide**:
  - `StudioInspector.kt`: Symmetrical 4-column quick duration bar (`30s/60s/90s/2分`), equal-width `Auto-Remix` & `20ms 重算對拍`, symmetrical 2-column Pro Toggle Grid, zero truncated labels (`嚴格順敘 / 智慧順敘 / 極致高光`).
  - `StudioModals.kt` + `StudioViewModel.kt` + `MainActivity.kt`: Added `DirectorFieldGuideSheet` (`📖 說明書` button with 3 one-tap Golden Recipes: 招牌日本旅拍 / 30s 高燃 Reels / 90s 療癒電影 + full glossary + SABCTX cheat sheet), wired `👑 封面` (`pickTopCoverCandidates`) and `🥁 ±1 拍` (`nudgeClipByBeat`), aligned top bar `↩/↪` to `32.dp`, upgraded sticky action bar to Obsidian Carbon Glass with `104.dp` bottom scroll clearance.

### v24.0.0 Handoff Status (versionCode = 240)
- All 20 Core Architectural Pillars are live in `V24CoreArchitectures.kt`, `ProjectAnalysisQueue.kt`, `RootTaxonomyEngine.kt`, `ChapterStoryPlanner.kt`, `AnalysisCacheStore.kt`, `OnDeviceNeuralSuite.kt`, `ExportForegroundService.kt`, `StudioViewModel.kt`, `StudioModals.kt`, and `MainActivity.kt`.
- CI runs `CoreBrainRegressionTest` (`./gradlew testDebugUnitTest`) automatically before `assembleDebug`.
- 6-Stage 100% Full-Watch analysis and 20-round Self-Review remain 100% intact.

## v25.0.0 (`versionCode = 250`) — 24-Layer Cognitive Reasoning Brain
- Full architecture spec: `docs/V25_COGNITIVE_BRAIN_SPEC.md`
- New core engine: `engine/CognitiveReasoningEngine.kt` (12 Physical Trunks × 12 Branches = 144 universal de-localized themes, Stage 0 Hygiene Gate, Hypothesis Courtroom with 6 Physical Vetoes, 1-Shot User Prototype Bank, On-Device Weight Adapter, Trip-Wide Visual-Graph Episode Self-Correction, Recurring Protagonist Lock, Anonymized Diagnostic JSON).
- Upgraded `OnDeviceNeuralSuite.kt`: Fixed `NO_SUBJECT_DEFECT` leak into `clipTopSummary`, added Layer 15 Auto Letterbox Crop + Layer 19 DJI D-Log M / 10-bit HDR Auto Tone-Stretch on AI analysis tensors only, and Layer 22 Flagship Backbone Hot-Swap (`siglip2_base_vision.onnx` / `mobileclip_s2_vision.onnx` in `filesDir/models/` with fallback to bundled `mobileclip_s0_vision.onnx`).
- De-localized all 28 hardcoded proper nouns in `assets/models/clip_concepts.tsv` (exact 192-line alignment with `clip_concepts.bin`).
- Added 5 OPPO Find X8 real-world adversarial regression tests in `CoreBrainRegressionTest.kt`.
