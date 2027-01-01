package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicSection
import com.travelaieditor.nativeapp.model.MusicSegment
import com.travelaieditor.nativeapp.model.MusicStartSuggestion
import com.travelaieditor.nativeapp.model.MusicTransient
import com.travelaieditor.nativeapp.model.MusicalCutCue
import com.travelaieditor.nativeapp.model.RapidBurstZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v7.0 High-Resolution Music Analysis Engine 2.0 (100% On-Device Offline DSP):
 * Replaces the legacy 1-second bucket analyzer with:
 * 1. 20ms (50 Hz) High-Resolution Multi-Band Frame Analysis (50x finer timing precision!)
 * 2. HPSS-inspired Percussive (Drums: Kick <160Hz + Snare 1.5-4kHz) vs Harmonic (Vocal 300-3400Hz) separation
 * 3. Perceptual Short-Term LUFS Loudness Curve (400ms K-weighted sliding window, 20ms hop)
 * 4. Vocal Activity (VAD) & F0 Pitch Tension (Autocorrelation vocal climax / soaring note detector)
 * 5. Ellis Dynamic Programming Beat & Bar-1 Downbeat Tracking + 4/8-Bar Musical Phrase Detection
 * 6. Sub-second (±0.02s) Silence Drop / Stutter Return & Dynamic Loud<->Soft Shift detection
 * 7. Section Segmentation (Intro / Verse / Pre-Chorus / Chorus / Bridge / Outro)
 * 8. Graded S / A / B / C Cut Cues + Auto-Remix (Edit-to-Length) Seamless Segment Planner
 */
object MusicAnalyzerV7 {

    const val FRAME_HOP_SEC = 0.02f // 20ms resolution (50 frames/sec)

    data class FrameFeatures(
        val timeSec: Float,
        val totalRms: Float,
        val lowBand: Float,    // <160 Hz (Kick + Sub-bass)
        val midBand: Float,    // 300..3400 Hz (Vocals + Melodic core)
        val highBand: Float,   // >3400 Hz (Snare snap + Hi-hats)
        val zcr: Float,        // Zero-crossing rate (helps distinguish vocal vs percussive noise)
        val pitchHint: Float   // Normalized F0 vocal pitch height (0..1)
    )

    data class CoreMusicAnalysis(
        val bpm: Float,
        val dropSec: Float,
        val beats: List<Float>,
        val energyCurve: List<Float>,
        val tempoDensityCurve: List<Float>,
        val tensionCurve: List<Float>,
        val vocalCurve: List<Float>,
        val drumCurve: List<Float>,
        val pitchTensionCurve: List<Float>,
        val lufsCurve: List<Float>,
        val transients: List<MusicTransient>,
        val rapidBursts: List<RapidBurstZone>,
        val phrasePoints: List<Float>,
        val preDropBreathSec: Float,
        val introEndSec: Float,
        val outroStartSec: Float,
        val strongDownbeats: List<Float>,
        val pauseStutterPoints: List<Float>,
        val dynamicShiftPoints: List<Float>,
        val cutCues: List<MusicalCutCue>,
        val sections: List<MusicSection>,
        val startSuggestions: List<MusicStartSuggestion>,
        val moodLabel: String
    )

    suspend fun analyzeMusic(context: Context, uri: Uri, forceRecompute: Boolean = false): MusicItem = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(context, uri)
        val retriever = MediaMetadataRetriever()
        val durSec: Float = try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 120_000L
            (durMs / 1000f).coerceAtLeast(10f)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            120f
        } finally {
            runCatching { retriever.release() }
        }

        val fingerprint = AnalysisCacheStore.computeFingerprint(context, uri, durSec)
        if (!forceRecompute) {
            val cached = AnalysisCacheStore.loadMusicCache(context, fingerprint, uri, displayName)
            if (cached != null && cached.cutCues.isNotEmpty() && cached.analysisVersion >= 7) {
                return@withContext cached
            }
        }

        val t0 = System.currentTimeMillis()
        val (frames, bgmSample16k) = decodePcmTo20msFrames(context, uri, durSec)
        // v13.0 Run YAMNet (BGM Genre Detection) + Silero VAD (Instrumental vs True Singing Voice Confirmation)!
        val bgmYamnet = if (bgmSample16k.size >= 3200) OnDeviceNeuralSuite.classifyAudioYamnet(context, bgmSample16k, 16000) else OnDeviceNeuralSuite.YamnetResult()
        val bgmVad = if (bgmSample16k.size >= 1024) OnDeviceNeuralSuite.scanContinuousSpeechVad(context, bgmSample16k) else OnDeviceNeuralSuite.VadScanResult()
        val isInstrumentalLikely = bgmSample16k.size >= 8000 && bgmVad.maxProb < 0.28f && bgmYamnet.musicGenreHint != "vocal_pop"
        val core = analyzeFrames(frames, durSec, suppressFalseInstrumentVocal = isInstrumentalLikely)
        val genreTag = bgmYamnet.musicGenreHint.ifBlank { if (isInstrumentalLikely) "instrumental" else "vocal_pop" }
        AiRuntimeTelemetry.recordSuccess(
            "music_v7",
            System.currentTimeMillis() - t0,
            "${core.bpm.toInt()}BPM · $genreTag · ${core.cutCues.size}切點"
        )

        val item = MusicItem(
            uri = uri,
            displayName = displayName,
            durationSec = durSec,
            bpm = core.bpm,
            dropSec = core.dropSec,
            beats = core.beats,
            energyCurve = core.energyCurve,
            tempoDensityCurve = core.tempoDensityCurve,
            tensionCurve = core.tensionCurve,
            transients = core.transients,
            rapidBursts = core.rapidBursts,
            phrasePoints = core.phrasePoints,
            preDropBreathSec = core.preDropBreathSec,
            introEndSec = core.introEndSec,
            outroStartSec = core.outroStartSec,
            strongDownbeats = core.strongDownbeats,
            pauseStutterPoints = core.pauseStutterPoints,
            dynamicShiftPoints = core.dynamicShiftPoints,
            startSuggestions = core.startSuggestions,
            moodLabel = core.moodLabel,
            vocalCurve = core.vocalCurve,
            drumCurve = core.drumCurve,
            pitchTensionCurve = core.pitchTensionCurve,
            lufsCurve = core.lufsCurve,
            cutCues = core.cutCues,
            sections = core.sections,
            musicGenreHint = genreTag,
            analysisVersion = AnalysisCacheStore.CACHE_SCHEMA_VERSION
        )
        AnalysisCacheStore.saveMusicCache(context, fingerprint, item)
        item
    }

    /**
     * Pure Kotlin DSP core — 100% JVM unit-testable without Android MediaCodec!
     */
    fun analyzeFrames(
        frames: List<FrameFeatures>,
        durationSec: Float,
        suppressFalseInstrumentVocal: Boolean = false
    ): CoreMusicAnalysis {
        val durSec = durationSec.coerceAtLeast(10f)
        if (frames.size < 50) {
            return buildFallbackAnalysis(durSec)
        }

        val n = frames.size
        // 1. HPSS-inspired separation: temporal median (9 frames = 180ms) extracts harmonic/sustained component;
        // positive residual above harmonic floor extracts sharp percussive drum hits!
        val lowHarmonic = FloatArray(n)
        val midHarmonic = FloatArray(n)
        val kickFlux = FloatArray(n)
        val snareFlux = FloatArray(n)
        val midFlux = FloatArray(n)
        val spectralShift = FloatArray(n)
        val vocalRaw = FloatArray(n)
        val pitchRaw = FloatArray(n)
        val lufsRaw = FloatArray(n)

        val winBufL = FloatArray(9)
        val winBufM = FloatArray(9)
        for (i in 0 until n) {
            var cnt = 0
            for (k in -4..4) {
                val idx = (i + k).coerceIn(0, n - 1)
                winBufL[cnt] = frames[idx].lowBand
                winBufM[cnt] = frames[idx].midBand
                cnt++
            }
            winBufL.sort()
            winBufM.sort()
            lowHarmonic[i] = winBufL[4]
            midHarmonic[i] = winBufM[4]

            val prevL = if (i > 0) frames[i - 1].lowBand else frames[i].lowBand
            val prevH = if (i > 0) frames[i - 1].highBand else frames[i].highBand
            val prevM = if (i > 0) frames[i - 1].midBand else frames[i].midBand

            // Kick = sharp low-band percussive onset above harmonic floor
            kickFlux[i] = max(0f, frames[i].lowBand - max(lowHarmonic[i] * 0.92f, prevL * 0.95f))
            // Snare = sharp mid+high percussive attack
            snareFlux[i] = max(0f, (frames[i].highBand - prevH * 0.92f) * 0.65f + (frames[i].midBand - prevM * 0.95f) * 0.35f)
            // v14.2 Mid-band harmonic attack (piano chord strikes, acoustic guitar strums, guzheng/shamisen plucks!)
            midFlux[i] = max(0f, frames[i].midBand - max(midHarmonic[i] * 0.90f, prevM * 0.94f))
            // v14.2 Spectral band-balance shift over 200ms (catches chord changes & instrument entries even at flat volume!)
            if (i >= 10) {
                val sumCur = (frames[i].lowBand + frames[i].midBand + frames[i].highBand).coerceAtLeast(1e-4f)
                val sumOld = (frames[i - 10].lowBand + frames[i - 10].midBand + frames[i - 10].highBand).coerceAtLeast(1e-4f)
                val dLow = abs(frames[i].lowBand / sumCur - frames[i - 10].lowBand / sumOld)
                val dMid = abs(frames[i].midBand / sumCur - frames[i - 10].midBand / sumOld)
                val dHigh = abs(frames[i].highBand / sumCur - frames[i - 10].highBand / sumOld)
                spectralShift[i] = (dLow + dMid + dHigh) * 0.5f * min(1f, sumCur * 6f)
            }

            // Vocal presence = sustained harmonic mid-band with human-voice ZCR range (0.02..0.18)
            val zcrVoiceWeight = when {
                frames[i].zcr in 0.02f..0.18f -> 1.0f
                frames[i].zcr in 0.01f..0.24f -> 0.65f
                else -> 0.25f
            }
            vocalRaw[i] = midHarmonic[i] * zcrVoiceWeight
            pitchRaw[i] = if (vocalRaw[i] > 0.01f) frames[i].pitchHint * vocalRaw[i] else 0f

            // K-weighted perceptual energy proxy (weights mid/high slightly higher like ITU-R BS.1770)
            val kEnergy = frames[i].lowBand * 0.55f + frames[i].midBand * 1.15f + frames[i].highBand * 1.25f
            lufsRaw[i] = kEnergy
        }

        // Smooth short-term LUFS over 400ms (20 frames) for perceptual loud<->soft shifts
        val lufsSmooth = FloatArray(n)
        var runSum = 0f
        val lufsWin = 20
        for (i in 0 until n) {
            runSum += lufsRaw[i]
            if (i >= lufsWin) runSum -= lufsRaw[i - lufsWin]
            val denom = min(i + 1, lufsWin)
            lufsSmooth[i] = runSum / denom
        }

        val maxKick = kickFlux.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxSnare = snareFlux.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxMidFlux = midFlux.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxSpecShift = spectralShift.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxVocal = vocalRaw.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxPitch = pitchRaw.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val maxLufs = lufsSmooth.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f

        // v14.2 Self-Adapting Percussive-to-Harmonic Ratio: auto-detects drum-driven vs piano/guitar/flute/strings!
        var drumSum = 0f
        var lufsSum = 0f
        for (i in 0 until n) {
            drumSum += (kickFlux[i] / maxKick) * 0.60f + (snareFlux[i] / maxSnare) * 0.40f
            lufsSum += (lufsSmooth[i] / maxLufs)
        }
        val percussiveRatio = (drumSum / lufsSum.coerceAtLeast(1f)).coerceIn(0f, 1.5f)
        val isMelodicAcoustic = percussiveRatio < 0.22f

        val onsetStrength = FloatArray(n) { i ->
            val kNorm = kickFlux[i] / maxKick
            val sNorm = snareFlux[i] / maxSnare
            val mNorm = midFlux[i] / maxMidFlux
            val spNorm = spectralShift[i] / maxSpecShift
            if (isMelodicAcoustic) {
                // Piano / Guitar / Flute / Strings: emphasize mid-band chord attacks & spectral shifts!
                (mNorm * 0.46f + spNorm * 0.26f + kNorm * 0.16f + sNorm * 0.12f).coerceIn(0f, 1f)
            } else {
                // Rock / Pop / EDM / Hip-Hop: emphasize kick + snare + supporting mid attack!
                (kNorm * 0.54f + sNorm * 0.34f + mNorm * 0.12f).coerceIn(0f, 1f)
            }
        }
        val normLufs = FloatArray(n) { i -> (lufsSmooth[i] / maxLufs).coerceIn(0f, 1f) }
        val vocalScale = if (suppressFalseInstrumentVocal) 0.42f else 1.0f
        val normVocal = FloatArray(n) { i -> ((vocalRaw[i] / maxVocal) * vocalScale).coerceIn(0f, 1f) }
        val normPitch = FloatArray(n) { i -> (pitchRaw[i] / maxPitch).coerceIn(0f, 1f) }

        // v14.2 Multi-Band Big Accent Impact (Crash Cymbal + Big Kick / Chord Slam / Timpani) vs Steady Background Pulse!
        val fullBandImpact = FloatArray(n) { i ->
            val kNorm = kickFlux[i] / maxKick
            val sNorm = snareFlux[i] / maxSnare
            val mNorm = midFlux[i] / maxMidFlux
            val spNorm = spectralShift[i] / maxSpecShift
            // Reward simultaneous multi-band bursts (big_hit), NOT steady single-band hi-hat/snare pulses!
            val multiBandSync = min(kNorm, sNorm) * 0.45f + (kNorm + mNorm + sNorm) * 0.22f + spNorm * 0.18f
            (multiBandSync * (0.55f + 0.45f * normLufs[i])).coerceIn(0f, 1f)
        }

        // 2. Real Transient Peak Picking (20ms precision, adaptive local threshold, 140ms refractory)
        val transients = mutableListOf<MusicTransient>()
        var lastTrTime = -1f
        for (i in 3 until n - 3) {
            val cur = onsetStrength[i]
            if (cur < 0.24f) continue
            if (cur < onsetStrength[i - 1] || cur < onsetStrength[i + 1] || cur < onsetStrength[i - 2] || cur < onsetStrength[i + 2]) continue
            var localMean = 0f
            val lo = max(0, i - 15)
            val hi = min(n - 1, i + 15)
            for (k in lo..hi) localMean += onsetStrength[k]
            localMean /= (hi - lo + 1)
            if (cur < localMean * 1.48f) continue
            val tSec = round2(frames[i].timeSec)
            if (tSec - lastTrTime < 0.14f) continue
            lastTrTime = tSec
            val band = if ((kickFlux[i] / maxKick) >= (snareFlux[i] / maxSnare) * 0.92f) "KICK" else "SNARE"
            transients.add(MusicTransient(tSec, cur.coerceIn(0.30f, 1.0f), band))
        }

        // 3. Multi-Lag Autocorrelation + IOI Cross-Validated BPM Estimation (68..196 BPM)
        val bpm = estimateBpmCrossValidated(onsetStrength, transients)
        val beatPeriodFrames = ((60f / bpm) / FRAME_HOP_SEC).roundToInt().coerceIn(14, 48)

        // 4. Ellis Dynamic Programming Beat Tracker + v14.2 Phase-Locked Bar-1 Grid Refinement!
        val rawTrackedBeatFrames = trackBeatsDP(onsetStrength, beatPeriodFrames)
        val trackedBeatFrames = refinePhaseLockedBeatGrid(rawTrackedBeatFrames, onsetStrength, beatPeriodFrames, n)
        val trackedBeats = trackedBeatFrames.map { round2(frames[it.coerceIn(0, n - 1)].timeSec) }

        // 5. Bar-1 Strong Downbeat Detection (evaluate phase 0..3 over 4-beat bars using Kick + LUFS accent)
        val bestBarPhase = (0..3).maxByOrNull { phase ->
            var score = 0f
            var idx = phase
            while (idx < trackedBeatFrames.size) {
                val fIdx = trackedBeatFrames[idx].coerceIn(0, n - 1)
                score += (kickFlux[fIdx] / maxKick) * 1.35f + normLufs[fIdx] * 0.45f
                idx += 4
            }
            score
        } ?: 0

        val strongDownbeats = mutableListOf<Float>()
        val phrasePoints = mutableListOf<Float>()
        for (bIdx in trackedBeatFrames.indices) {
            if ((bIdx - bestBarPhase) >= 0 && (bIdx - bestBarPhase) % 4 == 0) {
                val t = trackedBeats[bIdx]
                strongDownbeats.add(t)
                if (((bIdx - bestBarPhase) / 4) % 2 == 0 && t >= 2.0f) {
                    phrasePoints.add(t) // Every 2 bars (8 beats)
                }
            }
        }

        // 6. Sub-second (±0.02s) Silence Drop / Stutter Return Detector (v14.2: scores every event by real impact magnitude!)
        val pauseStutterPoints = mutableListOf<Float>()
        val stutterReturnScored = mutableListOf<Pair<Float, Float>>()
        var iScan = 40 // start after 0.8s
        while (iScan < n - 40) {
            val prevAvg = avgSlice(normLufs, iScan - 25, iScan - 5) // 0.5s..0.1s before
            val curVal = normLufs[iScan]
            if (prevAvg >= 0.28f && curVal <= prevAvg * 0.48f) {
                // Find the return explosion within 0.16s..1.45s (8..72 frames)
                var dipMinIdx = iScan
                var dipMinVal = curVal
                var returnIdx = -1
                val maxEnd = min(n - 5, iScan + 72)
                for (k in iScan + 1..maxEnd) {
                    if (normLufs[k] < dipMinVal) {
                        dipMinVal = normLufs[k]
                        dipMinIdx = k
                    }
                    if (k >= iScan + 7 && normLufs[k] >= dipMinVal * 1.65f && normLufs[k] >= prevAvg * 0.72f) {
                        returnIdx = k
                        break
                    }
                }
                if (returnIdx > 0) {
                    val dipTime = round2(frames[dipMinIdx].timeSec)
                    // Snap return instant to exact sharpest onset within ±120ms for razor-sharp visual drop!
                    val sharpIdx = (max(0, returnIdx - 6)..min(n - 1, returnIdx + 6)).maxByOrNull { onsetStrength[it] + fullBandImpact[it] * 0.5f } ?: returnIdx
                    val retTime = round2(frames[sharpIdx].timeSec)
                    val retMag = ((normLufs[sharpIdx] - dipMinVal) * 0.65f + fullBandImpact[sharpIdx] * 0.45f + onsetStrength[sharpIdx] * 0.30f).coerceIn(0.70f, 1.0f)
                    if (stutterReturnScored.isEmpty() || retTime - stutterReturnScored.last().first >= 2.8f) {
                        pauseStutterPoints.add(retTime)
                        stutterReturnScored.add(retTime to retMag)
                        if (retTime - dipTime >= 0.35f) {
                            pauseStutterPoints.add(dipTime)
                        }
                    }
                    iScan = sharpIdx + 45
                    continue
                }
            }
            iScan += 3
        }
        pauseStutterPoints.sort()

        // 7. Sub-second (±0.02s) LUFS Dynamic Loud<->Soft Shift Detector (scored by delta magnitude!)
        val dynamicShiftScored = mutableListOf<Pair<Float, Float>>()
        var dScan = 50 // after 1.0s
        while (dScan < n - 50) {
            val before = avgSlice(normLufs, dScan - 40, dScan - 4) // 0.8s window before
            val after = avgSlice(normLufs, dScan + 4, dScan + 40)  // 0.8s window after
            val delta = abs(after - before)
            // v21.1 Human-audible sudden loud<->soft volume shift (lowered from 0.24f to 0.17f, 2.0s cooldown)
            if (delta >= 0.17f) {
                val refined = (max(2, dScan - 12)..min(n - 3, dScan + 12)).maxByOrNull { k ->
                    abs(normLufs[k + 2] - normLufs[k - 2]) + onsetStrength[k] * 0.45f
                } ?: dScan
                val tSec = round2(frames[refined].timeSec)
                val mag = (delta * 1.65f + fullBandImpact[refined] * 0.32f).coerceIn(0.68f, 1.0f)
                if (dynamicShiftScored.isEmpty() || tSec - dynamicShiftScored.last().first >= 2.0f) {
                    dynamicShiftScored.add(tSec to mag)
                }
                dScan = refined + 64
                continue
            }
            dScan += 4
        }
        // v22.0 Loudness-War Adaptive Percentile Fallback: for compressed EDM/K-Pop tracks where fixed 0.17f finds < 3 shifts,
        // pick the track's own Top 12% sharpest 0.8s energy/spectral transitions so loud songs NEVER lose human dynamic cuts!
        if (dynamicShiftScored.size < 3 && n > 120) {
            val deltas = mutableListOf<Pair<Int, Float>>()
            var pScan = 50
            while (pScan < n - 50) {
                val before = avgSlice(normLufs, pScan - 40, pScan - 4)
                val after = avgSlice(normLufs, pScan + 4, pScan + 40)
                val specJump = spectralShift[pScan] / maxSpecShift
                deltas.add(pScan to (abs(after - before) + specJump * 0.25f))
                pScan += 12
            }
            val sortedD = deltas.map { it.second }.sorted()
            val p88 = if (sortedD.isNotEmpty()) sortedD[(sortedD.size * 0.88f).toInt().coerceIn(0, sortedD.lastIndex)] else 0.14f
            deltas.filter { it.second >= max(0.11f, p88) }.sortedByDescending { it.second }.forEach { (idx, score) ->
                val tSec = round2(frames[idx].timeSec)
                if (dynamicShiftScored.none { abs(it.first - tSec) < 2.2f } && dynamicShiftScored.size < 12) {
                    dynamicShiftScored.add(tSec to (0.68f + score * 0.45f).coerceIn(0.68f, 0.96f))
                }
            }
            dynamicShiftScored.sortBy { it.first }
        }
        val dynamicShiftPoints = dynamicShiftScored.map { it.first }

        // 7B. v14.2 Universal Multi-Instrument Big Accent Hit (Crash Cymbal + Kick / Chord Slam / Timpani)
        //     & Piano/Guitar Chord-Attack & Wind/String Melodic-Swell Detectors!
        val bigHitScored = mutableListOf<Pair<Float, Float>>()
        val chordAttackScored = mutableListOf<Pair<Float, Float>>()
        val melodicSwellScored = mutableListOf<Pair<Float, Float>>()
        var lastBigHitT = -2f
        var lastChordT = -2f
        var lastSwellT = -2f
        for (i in 20 until n - 15) {
            val tSec = round2(frames[i].timeSec)
            // Local 2-second baseline (100 frames) to separate SUDDEN big impacts from steady background pulse!
            val baseImpact = avgSlice(fullBandImpact, max(0, i - 50), min(n - 1, i + 50)).coerceAtLeast(0.05f)
            val curImp = fullBandImpact[i]
            val isLocalPeak = curImp >= fullBandImpact[i - 1] && curImp >= fullBandImpact[i + 1] &&
                curImp >= fullBandImpact[i - 2] && curImp >= fullBandImpact[i + 2]
            // Standard contrast big-hit (verse -> chorus / quiet -> loud explosion)
            // v21.1 Lowered contrast threshold (1.62x) + dedicated percussion fill ("咚咚咚") detector with 0.95s cooldown!
            val stdBigHit = curImp >= 0.30f && curImp >= baseImpact * 1.62f && isLocalPeak
            val kickNormI = kickFlux[i] / maxKick
            val snareNormI = snareFlux[i] / maxSnare
            val drumPulseI = kickNormI * 0.56f + snareNormI * 0.44f
            val localDrumBase = (avgSlice(kickFlux, max(0, i - 35), min(n - 1, i + 35)) / maxKick) * 0.56f +
                (avgSlice(snareFlux, max(0, i - 35), min(n - 1, i + 35)) / maxSnare) * 0.44f
            val percussionFillHit = !stdBigHit && isLocalPeak &&
                (kickNormI >= 0.42f || snareNormI >= 0.46f) &&
                drumPulseI >= max(0.36f, localDrumBase * 1.50f)
            // v14.3 Loud-Wall Accent Detector: inside continuously loud final choruses / outros (normLufs >= 0.62),
            // detects crash cymbals + strong kick accents (> 1.42x local high/low burst) so the 2nd half NEVER loses punch!
            val loudWallHit = if (!stdBigHit && !percussionFillHit && normLufs[i] >= 0.62f && isLocalPeak) {
                val crashBurst = snareNormI * 0.55f + kickNormI * 0.45f
                val localOnsetBase = avgSlice(onsetStrength, max(0, i - 35), min(n - 1, i + 35)).coerceAtLeast(0.08f)
                crashBurst >= 0.44f && onsetStrength[i] >= localOnsetBase * 1.42f
            } else false
            if ((stdBigHit || percussionFillHit || loudWallHit) && tSec - lastBigHitT >= 0.95f) {
                val ratioScore = when {
                    stdBigHit -> ((curImp / baseImpact - 1.35f) * 0.28f + curImp * 0.72f).coerceIn(0.72f, 1.0f)
                    percussionFillHit -> (0.74f + drumPulseI * 0.24f).coerceIn(0.74f, 0.98f)
                    else -> (0.76f + onsetStrength[i] * 0.22f).coerceIn(0.76f, 0.98f)
                }
                bigHitScored.add(tSec to ratioScore)
                lastBigHitT = tSec
            }
            // Mid-band chord strike / acoustic guitar strum / instrument switch (works with ZERO drums!)
            val mNorm = midFlux[i] / maxMidFlux
            val spNorm = spectralShift[i] / maxSpecShift
            val chordScore = mNorm * 0.62f + spNorm * 0.38f
            val baseChord = avgSlice(midFlux, max(0, i - 35), min(n - 1, i + 35)) / maxMidFlux
            if (chordScore >= 0.42f && mNorm >= max(0.30f, baseChord * 1.75f) &&
                midFlux[i] >= midFlux[i - 1] && midFlux[i] >= midFlux[i + 1] &&
                tSec - lastChordT >= 1.25f
            ) {
                chordAttackScored.add(tSec to chordScore.coerceIn(0.62f, 0.96f))
                lastChordT = tSec
            }
            // Melodic crescendo crest or soaring instrument pitch leap (flute / violin / cello / solo ballad)
            // Uses 1.2s lookback (60 frames) to catch BOTH sudden pitch leaps AND gradual 1.5-3.0s romantic crescendos!
            if (i >= 60 && tSec - lastSwellT >= 2.2f) {
                val lufsBefore = avgSlice(normLufs, i - 60, i - 15)
                val lufsNow = normLufs[i]
                val lufsAfter = avgSlice(normLufs, i + 4, min(n - 1, i + 16))
                val isCrescendoPeak = lufsNow >= 0.45f && (lufsNow - lufsBefore) >= 0.16f && lufsNow >= lufsAfter - 0.02f
                val isPitchLeap = normPitch[i] >= 0.60f && (normPitch[i] - avgSlice(normPitch, i - 55, i - 10)) >= 0.18f
                if (isCrescendoPeak || isPitchLeap) {
                    val swellMag = (max(lufsNow - lufsBefore, normPitch[i] * 0.55f) + lufsNow * 0.45f).coerceIn(0.64f, 0.95f)
                    melodicSwellScored.add(tSec to swellMag)
                    lastSwellT = tSec
                }
            }
        }

        // 8. v14.2 Dual-Window Vocal Belting (0.16s sudden attack + 0.56s sustained soaring chorus!) & Breath-Gap Detector!
        val vocalPhraseEntries = mutableListOf<Float>()
        val vocalClimaxScored = mutableListOf<Pair<Float, Float>>()
        val vocalSurgeScored = mutableListOf<Pair<Float, Float>>()
        val vocalGapPoints = mutableListOf<Float>()
        var inVocal = false
        var vocalDipStart = -1
        for (i in 30 until n - 10) {
            val vPrev = avgSlice(normVocal, i - 10, i - 1)
            val vShortPrev = avgSlice(normVocal, i - 8, i - 1)  // 0.16s short window
            val vMidPrev = avgSlice(normVocal, i - 28, i - 6)   // 0.56s sustained belting window
            val pMidPrev = avgSlice(normPitch, i - 28, i - 6)
            val vCur = normVocal[i]
            if (!inVocal && vCur >= 0.30f && vPrev < 0.19f) {
                inVocal = true
                val tSec = round2(frames[i].timeSec)
                if (vocalPhraseEntries.isEmpty() || tSec - vocalPhraseEntries.last() >= 2.2f) {
                    vocalPhraseEntries.add(tSec)
                }
                if (vocalDipStart > 0 && (i - vocalDipStart) in 7..36) {
                    val gapT = round2(frames[(vocalDipStart + i) / 2].timeSec)
                    if (vocalGapPoints.isEmpty() || gapT - vocalGapPoints.last() >= 2.0f) {
                        vocalGapPoints.add(gapT)
                    }
                }
                vocalDipStart = -1
            } else if (inVocal && vCur < 0.16f) {
                inVocal = false
                vocalDipStart = i
            }
            // Dual-Window Vocal Belting: catches BOTH sudden vocal shout AND 0.5s soaring chorus belt!
            val shortJump = vCur - vShortPrev
            val midJump = vCur - vMidPrev
            val pitchJump = normPitch[i] - pMidPrev
            val isSuddenBelt = vCur >= 0.50f && shortJump >= 0.22f
            val isSustainedSoar = vCur >= 0.60f && (midJump >= 0.20f || (normPitch[i] >= 0.66f && pitchJump >= 0.22f))
            if (isSuddenBelt || isSustainedSoar) {
                val tSec = round2(frames[i].timeSec)
                val mag = (vCur * 0.48f + max(shortJump, midJump).coerceAtLeast(0f) * 0.42f + normPitch[i] * 0.28f).coerceIn(0.68f, 1.0f)
                if (vocalSurgeScored.isEmpty() || tSec - vocalSurgeScored.last().first >= 2.6f) {
                    vocalSurgeScored.add(tSec to mag)
                } else if (mag > vocalSurgeScored.last().second) {
                    vocalSurgeScored[vocalSurgeScored.lastIndex] = tSec to mag
                }
            }
            // Soaring vocal pitch climax (loud vocal + high pitch peak)
            if (normPitch[i] >= 0.68f && normVocal[i] >= 0.54f && normPitch[i] > pMidPrev * 1.25f) {
                val tSec = round2(frames[i].timeSec)
                val mag = (normPitch[i] * 0.55f + normVocal[i] * 0.45f).coerceIn(0.68f, 1.0f)
                if (vocalClimaxScored.isEmpty() || tSec - vocalClimaxScored.last().first >= 3.2f) {
                    vocalClimaxScored.add(tSec to mag)
                }
            }
        }

        // 9. Rapid Burst Zones (3+ tight drum/strum hits <= 0.42s apart)
        val rapidBursts = mutableListOf<RapidBurstZone>()
        val strongHits = transients.filter { it.strength >= 0.50f }
        var rIdx = 0
        while (rIdx < strongHits.size - 2) {
            val cluster = mutableListOf(strongHits[rIdx].timeSec)
            var j = rIdx + 1
            while (j < strongHits.size && (strongHits[j].timeSec - cluster.last()) <= 0.42f && cluster.size < 4) {
                cluster.add(strongHits[j].timeSec)
                j++
            }
            if (cluster.size >= 3) {
                rapidBursts.add(RapidBurstZone(cluster.first(), cluster))
                rIdx = j
            } else {
                rIdx++
            }
        }

        // 10. Downsample curves for UI & Brain (1 Hz legacy curves + 4 Hz high-res v7 curves!)
        val secSlots = durSec.toInt().coerceAtLeast(10)
        val energyCurve = List(secSlots) { s ->
            val lo = ((s / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((s + 1) / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            avgSlice(normLufs, lo, hi)
        }
        val tempoDensityCurve = List(secSlots) { s ->
            val hits = transients.count { it.timeSec in (s - 1.5f)..(s + 1.5f) }
            (hits / 7.5f).coerceIn(0f, 1f)
        }
        val tensionCurve = List(secSlots) { s ->
            val lo = ((s / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((s + 1) / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            val e = energyCurve[s]
            val v = avgSlice(normVocal, lo, hi)
            val p = avgSlice(normPitch, lo, hi)
            val d = tempoDensityCurve[s]
            (e * 0.42f + d * 0.24f + v * 0.18f + p * 0.16f).coerceIn(0f, 1f)
        }

        // 4 Hz (0.25s) high-res curves for waveform + vocal + drum + pitch visualization & DP planner
        val qSlots = (durSec * 4f).toInt().coerceAtLeast(40)
        val vocalCurve4Hz = List(qSlots) { q ->
            val lo = ((q * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((q + 1) * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            avgSlice(normVocal, lo, hi)
        }
        val drumCurve4Hz = List(qSlots) { q ->
            val lo = ((q * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((q + 1) * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            avgSlice(onsetStrength, lo, hi)
        }
        val pitchCurve4Hz = List(qSlots) { q ->
            val lo = ((q * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((q + 1) * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            avgSlice(normPitch, lo, hi)
        }
        val lufsCurve4Hz = List(qSlots) { q ->
            val lo = ((q * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(0, n - 1)
            val hi = (((q + 1) * 0.25f / FRAME_HOP_SEC).toInt()).coerceIn(lo, n - 1)
            avgSlice(normLufs, lo, hi)
        }

        // 11. Chorus Drop, Pre-Drop Breath, Intro End, Outro Start & Section Segmentation
        val dropFrame = findPrimaryDropFrame(normLufs, onsetStrength, n)
        val dropSec = round2(frames[dropFrame].timeSec)

        var preDropBreathSec = -1f
        val preLo = max(10, dropFrame - 90) // 1.8s before drop
        val preHi = max(preLo + 1, dropFrame - 10)
        val minPreIdx = (preLo until preHi).minByOrNull { normLufs[it] }
        if (minPreIdx != null && normLufs[minPreIdx] <= normLufs[dropFrame] * 0.72f) {
            preDropBreathSec = round2(frames[minPreIdx].timeSec)
        }

        val peakE = energyCurve.maxOrNull()?.coerceAtLeast(0.2f) ?: 1f
        val firstHigh = energyCurve.indexOfFirst { it >= peakE * 0.56f }
        val introEndSec = if (firstHigh in 4..24) firstHigh.toFloat() else min(10f, durSec * 0.14f)
        val lastHigh = energyCurve.indexOfLast { it >= peakE * 0.48f }
        val outroStartSec = if (lastHigh in (secSlots * 0.68).toInt()..(secSlots - 3)) lastHigh.toFloat() else max(durSec * 0.84f, durSec - 14f)

        val sections = segmentMusicSections(energyCurve, vocalCurve4Hz, introEndSec, dropSec, outroStartSec, durSec)

        // 12. Build Unified Graded S / A / B / C Cut Cues (v14.2 Magnitude-Sorted S-Tier + Duration-Scaled Cap!)
        val rawCues = mutableListOf<MusicalCutCue>()
        val sCandidates = mutableListOf<MusicalCutCue>()
        val maxSTier = max(12, (durSec / 8.5f).roundToInt()).coerceAtMost(36)
        sCandidates.add(MusicalCutCue(dropSec, CutCueTier.S_CLIMAX, "drop", 1.0f))
        if (preDropBreathSec > 0.5f) {
            sCandidates.add(MusicalCutCue(preDropBreathSec, CutCueTier.S_CLIMAX, "stutter_return", 0.98f))
        }
        // Sort EVERY high-impact category by TRUE acoustic magnitude descending (fixes v14.1 chronological bias bug!)
        stutterReturnScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (idx < max(6, maxSTier / 3)) sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "stutter_return", mag))
            else rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "stutter_return", mag * 0.92f))
        }
        bigHitScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (idx < max(6, maxSTier / 3)) sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "big_hit", mag))
            else rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "big_hit", mag * 0.90f))
        }
        sections.forEach { sec ->
            if (sec.startSec >= 2f && (sec.label == "chorus" || sec.label == "bridge" || sec.label == "outro")) {
                sCandidates.add(MusicalCutCue(round2(sec.startSec), CutCueTier.S_CLIMAX, "section_${sec.label}", 0.90f))
            }
        }
        dynamicShiftScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (idx < max(4, maxSTier / 4)) sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "dynamic_shift", mag))
            else rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "dynamic_shift", mag * 0.90f))
        }
        vocalSurgeScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (idx < max(6, maxSTier / 3)) sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "vocal_surge", mag))
            else rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "vocal_surge", mag * 0.92f))
        }
        vocalClimaxScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (idx < max(4, maxSTier / 5)) sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "vocal_surge", mag))
            else rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "vocal_climax", mag * 0.90f))
        }
        // Piano / Guitar chord strikes & Flute / Violin melodic swells (v22.0: elevate top chord attacks to S_CLIMAX on drumless acoustic tracks!)
        chordAttackScored.sortedByDescending { it.second }.take(max(24, (durSec / 2.2f).roundToInt())).forEachIndexed { idx, (t, mag) ->
            if (isMelodicAcoustic && idx < max(4, maxSTier / 4)) {
                sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "chord_attack", max(mag, 0.93f)))
            } else {
                rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "chord_attack", mag))
            }
        }
        melodicSwellScored.sortedByDescending { it.second }.forEachIndexed { idx, (t, mag) ->
            if (isMelodicAcoustic && idx < max(6, maxSTier / 3)) {
                sCandidates.add(MusicalCutCue(t, CutCueTier.S_CLIMAX, "melodic_swell", max(mag, 0.96f)))
            } else {
                rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "melodic_swell", mag * 0.90f))
            }
        }
        vocalGapPoints.forEach { t ->
            rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "vocal_gap", 0.87f))
        }
        // Duration-scaled S-tier selection spaced >= 3.0s apart so full 3-4 min songs capture ALL real chorus/bridge climaxes!
        val keptS = mutableListOf<MusicalCutCue>()
        sCandidates.sortedByDescending { it.strength }.forEach { cand ->
            if (keptS.size < maxSTier && keptS.none { abs(it.timeSec - cand.timeSec) < 3.0f }) {
                keptS.add(cand)
            } else {
                rawCues.add(cand.copy(tier = CutCueTier.A_PHRASE))
            }
        }
        rawCues.addAll(keptS)

        strongDownbeats.forEach { t -> rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "downbeat", 0.86f)) }
        phrasePoints.forEach { t -> rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "phrase", 0.88f)) }
        vocalPhraseEntries.forEach { t -> rawCues.add(MusicalCutCue(t, CutCueTier.A_PHRASE, "vocal_phrase", 0.82f)) }
        trackedBeats.forEach { t -> rawCues.add(MusicalCutCue(t, CutCueTier.B_BEAT, "beat", 0.65f)) }
        transients.filter { it.band == "SNARE" && it.strength >= 0.52f }.forEach { tr ->
            rawCues.add(MusicalCutCue(tr.timeSec, CutCueTier.B_BEAT, "snare", tr.strength))
        }
        rapidBursts.forEach { rb ->
            rb.hits.forEach { h -> rawCues.add(MusicalCutCue(h, CutCueTier.C_SUBBEAT, "subbeat", 0.78f)) }
        }

        val cutCues = deduplicateCutCues(rawCues)

        // 13. Build AI-Recommended Song Start Suggestions + Mood Label
        val startSuggestions = buildStartSuggestions(durSec, introEndSec, dropSec, preDropBreathSec, dynamicShiftPoints, strongDownbeats, phrasePoints)
        val avgTension = tensionCurve.average().toFloat()
        val avgVocal = vocalCurve4Hz.average().toFloat()
        val moodLabel = when {
            bpm >= 122f && avgTension >= 0.56f -> "🥁 動感節拍・高能旅拍"
            avgVocal >= 0.42f && bpm in 86f..126f -> "🎤 人聲情緒・敘事感強"
            bpm <= 96f && avgTension <= 0.46f -> "🎹 溫柔抒情・電影呼吸感"
            else -> "🎸 輕快律動・Vlog 通用"
        }

        return CoreMusicAnalysis(
            bpm = bpm,
            dropSec = dropSec,
            beats = trackedBeats,
            energyCurve = energyCurve,
            tempoDensityCurve = tempoDensityCurve,
            tensionCurve = tensionCurve,
            vocalCurve = vocalCurve4Hz,
            drumCurve = drumCurve4Hz,
            pitchTensionCurve = pitchCurve4Hz,
            lufsCurve = lufsCurve4Hz,
            transients = transients,
            rapidBursts = rapidBursts,
            phrasePoints = phrasePoints,
            preDropBreathSec = preDropBreathSec,
            introEndSec = introEndSec,
            outroStartSec = outroStartSec,
            strongDownbeats = strongDownbeats,
            pauseStutterPoints = pauseStutterPoints,
            dynamicShiftPoints = dynamicShiftPoints,
            cutCues = cutCues,
            sections = sections,
            startSuggestions = startSuggestions,
            moodLabel = moodLabel
        )
    }

    /**
     * v7.0 Auto-Remix (Edit-to-Length):
     * When a 3-4 minute song is paired with a 30-75s Reels video, seamlessly splices:
     * Segment 1: Intro (gentle build, ~20% of target)
     * Segment 2: Pre-Chorus Build-up -> Chorus Drop (placed right at 55-75% climax zone!)
     * Segment 3: Natural Outro decay tail (last ~15% of target)
     * All splice boundaries are snapped to Bar-1 strong downbeats for seamless musical continuity!
     */
    fun buildAutoRemixSegments(music: MusicItem, targetSec: Float): List<MusicSegment> {
        if (music.durationSec <= targetSec + 14f || targetSec < 20f) {
            return emptyList() // Song fits naturally; no splice needed
        }
        fun snapToDownbeat(t: Float): Float {
            return music.strongDownbeats.minByOrNull { abs(it - t) }?.takeIf { abs(it - t) <= 2.0f } ?: t
        }

        // Auto-trim leading silence (e.g. 0..2.0s dead air in YouTube rips) before introStart!
        val peakE = music.energyCurve.maxOrNull()?.coerceAtLeast(0.2f) ?: 1f
        val firstAudibleSec = music.energyCurve.indexOfFirst { it >= peakE * 0.14f }.takeIf { it > 0 }?.toFloat() ?: 0f
        val introDur = (targetSec * 0.22f).coerceIn(5.0f, min(12.0f, music.introEndSec.coerceAtLeast(6f)))
        val introStart = snapToDownbeat(firstAudibleSec).coerceAtLeast(firstAudibleSec)
        val introEnd = (introStart + introDur).coerceAtMost(music.durationSec - 15f)

        val outroDur = (targetSec * 0.16f).coerceIn(4.5f, 10.0f)
        val chorusBudget = (targetSec - (introEnd - introStart) - outroDur).coerceAtLeast(10f)
        // Put dropSec right around 45% inside the chorus segment so overall drop lands at ~58-68% of total video!
        val chorusStartRaw = (music.dropSec - chorusBudget * 0.35f).coerceIn(introEnd + 2f, max(introEnd + 2f, music.durationSec - chorusBudget - 4f))
        val chorusStart = snapToDownbeat(chorusStartRaw)
        val chorusEnd = (chorusStart + chorusBudget).coerceAtMost(music.durationSec - 2f)

        val outroStartRaw = max(chorusEnd + 1f, min(music.outroStartSec, music.durationSec - outroDur))
        val outroStart = snapToDownbeat(outroStartRaw).coerceIn(0f, max(0f, music.durationSec - 4f))
        val outroEnd = (outroStart + outroDur).coerceAtMost(music.durationSec)

        val segs = mutableListOf(
            MusicSegment(
                musicId = music.id,
                displayName = "${music.displayName} (前奏)",
                uri = music.uri,
                sourceDurationSec = music.durationSec,
                startSec = round2(introStart),
                endSec = round2(introEnd),
                gain = 0.72f,
                crossfadeSec = 0.85f
            ),
            MusicSegment(
                musicId = music.id,
                displayName = "${music.displayName} (副歌高潮)",
                uri = music.uri,
                sourceDurationSec = music.durationSec,
                startSec = round2(chorusStart),
                endSec = round2(chorusEnd),
                gain = 0.78f,
                crossfadeSec = 0.85f
            )
        )
        if (outroEnd - outroStart >= 3.5f && outroStart >= chorusEnd + 1.0f) {
            segs.add(
                MusicSegment(
                    musicId = music.id,
                    displayName = "${music.displayName} (自然尾奏)",
                    uri = music.uri,
                    sourceDurationSec = music.durationSec,
                    startSec = round2(outroStart),
                    endSec = round2(outroEnd),
                    gain = 0.68f,
                    crossfadeSec = 1.0f
                )
            )
        }
        return segs
    }

    private fun estimateBpmCrossValidated(onset: FloatArray, transients: List<MusicTransient>): Float {
        val bins = FloatArray(129) // 68..196 BPM (supports J-Rock / Anime / DnB up to 196 BPM!)
        // Method 1: Onset envelope autocorrelation
        val maxSamples = min(onset.size, 4500) // up to 90s
        for (bpmInt in 68..196) {
            val lag = ((60f / bpmInt) / FRAME_HOP_SEC).roundToInt().coerceIn(14, 48)
            var corr = 0f
            var cnt = 0
            var i = 0
            while (i + lag < maxSamples) {
                corr += onset[i] * onset[i + lag]
                cnt++
                i += 2
            }
            if (cnt > 0) bins[bpmInt - 68] += (corr / cnt) * 45f
        }
        // Method 2: Inter-Onset Interval (IOI) histogram over strong transients
        val strong = transients.filter { it.strength >= 0.45f }.take(180)
        for (i in strong.indices) {
            for (j in i + 1 until min(strong.size, i + 8)) {
                val dt = strong[j].timeSec - strong[i].timeSec
                if (dt in 0.24f..1.80f) {
                    for (mult in listOf(1, 2)) {
                        val cand = (60f * mult) / dt
                        if (cand in 68f..196f) {
                            val idx = (cand - 68f).roundToInt().coerceIn(0, 128)
                            val w = (strong[i].strength * strong[j].strength) / mult.toFloat()
                            bins[idx] += w
                            if (idx > 0) bins[idx - 1] += w * 0.45f
                            if (idx < 128) bins[idx + 1] += w * 0.45f
                        }
                    }
                }
            }
        }
        var bestIdx = 48
        for (b in 0..128) if (bins[b] > bins[bestIdx]) bestIdx = b
        var est = 68f + bestIdx
        // Octave preference: lift sluggish <82 BPM if true double-time exists; preserve fast 160..192 BPM rock intact!
        // v20.0 Raised double-time threshold (0.52 -> 0.78) so slow 72-81 BPM songs aren't misread as 144-162 BPM
        if (est < 82f && est * 2f <= 188f && bins[(est * 2f - 68f).toInt().coerceIn(0, 128)] >= bins[bestIdx] * 0.78f) {
            est *= 2f
        }
        return est.coerceIn(72f, 194f)
    }

    /**
     * v14.3 Segmented Phase-Locked Beat Grid Refinement:
     * Prevents BOTH short-term guitar-wall jitter AND long-song (2-4 min) cumulative tempo drift!
     * Re-anchors local phase every 16 beats (4 bars) against real drum onsets within ±4 frames (±80ms),
     * then snaps each individual beat within ±2 frames (±40ms) to the sharpest real transient!
     */
    private fun refinePhaseLockedBeatGrid(
        dpBeats: List<Int>,
        onset: FloatArray,
        periodFrames: Int,
        n: Int
    ): List<Int> {
        if (dpBeats.size < 8 || periodFrames < 10) return dpBeats
        val intervals = (1 until dpBeats.size).map { (dpBeats[it] - dpBeats[it - 1]).toFloat() }.sorted()
        // v20.0 Use robust median interval (immune to DP outlier gaps) for rock-solid tempo lock
        val medianI = intervals[intervals.size / 2].coerceAtLeast(10f)
        val meanI = intervals.average().toFloat().coerceAtLeast(10f)
        val stdI = sqrt(intervals.map { (it - meanI) * (it - meanI) }.average().toFloat())
        if (stdI / meanI > 0.16f) return dpBeats
        val step = medianI.coerceIn(periodFrames * 0.94f, periodFrames * 1.06f)
        val phaseCount = step.roundToInt().coerceAtLeast(10)
        // Initial phase from the first ~32 beats
        val initHorizon = min(n, (step * 32f).roundToInt())
        var curPhase = (0 until phaseCount).maxByOrNull { ph ->
            var sum = 0f
            var f = ph.toFloat()
            while (f < initHorizon) {
                val idx = f.roundToInt().coerceIn(0, n - 1)
                val peak = max(onset[idx], max(onset[(idx - 1).coerceAtLeast(0)], onset[(idx + 1).coerceAtMost(n - 1)]))
                sum += peak
                f += step
            }
            sum
        }?.toFloat() ?: 0f

        val locked = mutableListOf<Int>()
        var f = curPhase
        var beatCount = 0
        while (f < n) {
            // Every 16 beats (4 bars), re-lock local phase over the next 16 beats to kill cumulative 3-4 min drift!
            if (beatCount > 0 && beatCount % 16 == 0) {
                val segEnd = min(n.toFloat(), f + step * 16f)
                // v20.0 Dampened ±2 frame (±40ms) phase tracking prevents syncopated bars from permanently shifting rest of song
                val bestShift = (-2..2).maxByOrNull { sh ->
                    var sum = 0f
                    var sf = f + sh
                    while (sf < segEnd) {
                        val idx = sf.roundToInt().coerceIn(0, n - 1)
                        sum += max(onset[idx], max(onset[(idx - 1).coerceAtLeast(0)], onset[(idx + 1).coerceAtMost(n - 1)]))
                        sf += step
                    }
                    sum
                } ?: 0
                f += (bestShift * 0.5f)
            }
            val center = f.roundToInt().coerceIn(0, n - 1)
            val lo = (center - 2).coerceAtLeast(0)
            val hi = (center + 2).coerceAtMost(n - 1)
            val snapped = (lo..hi).maxByOrNull { onset[it] } ?: center
            if (locked.isEmpty() || snapped > locked.last() + 4) {
                locked.add(snapped)
            }
            f += step
            beatCount++
        }
        return if (locked.size >= 4) locked else dpBeats
    }

    /**
     * Ellis Dynamic Programming Beat Tracking:
     * Finds the globally optimal sequence of beat frames maximizing onset alignment minus tempo-deviation penalty.
     */
    private fun trackBeatsDP(onset: FloatArray, periodFrames: Int): List<Int> {
        val n = onset.size
        if (n < periodFrames * 2) return emptyList()
        val score = FloatArray(n)
        val backlink = IntArray(n) { -1 }
        val minLag = max(8, (periodFrames * 0.55f).roundToInt())
        val maxLag = min(n - 1, (periodFrames * 1.65f).roundToInt())
        val tightness = 14.0f

        for (i in 0 until n) {
            var bestPrevScore = 0f
            var bestPrevIdx = -1
            val startP = max(0, i - maxLag)
            val endP = i - minLag
            if (endP >= startP) {
                for (p in startP..endP) {
                    val ratio = (i - p).toFloat() / periodFrames.toFloat()
                    val logErr = ln(ratio.coerceAtLeast(0.1f))
                    val transitionPenalty = -tightness * logErr * logErr
                    val cand = score[p] + transitionPenalty
                    if (bestPrevIdx == -1 || cand > bestPrevScore) {
                        bestPrevScore = cand
                        bestPrevIdx = p
                    }
                }
            }
            if (bestPrevScore > 0f && bestPrevIdx >= 0) {
                score[i] = onset[i] + bestPrevScore
                backlink[i] = bestPrevIdx
            } else {
                score[i] = onset[i]
                backlink[i] = -1
            }
        }

        // Backtrack from best ending beat in last 2 beat periods
        var cur = (max(0, n - periodFrames * 2) until n).maxByOrNull { score[it] } ?: (n - 1)
        val beats = mutableListOf<Int>()
        while (cur >= 0) {
            beats.add(cur)
            cur = backlink[cur]
        }
        beats.reverse()
        return beats
    }

    private fun findPrimaryDropFrame(normLufs: FloatArray, onset: FloatArray, n: Int): Int {
        val lo = (n * 0.10f).toInt().coerceAtLeast(50)
        val hi = (n * 0.72f).toInt().coerceAtMost(n - 50)
        if (hi <= lo) return n / 3
        var bestIdx = lo
        var bestVal = -1f
        for (i in lo..hi step 4) {
            val pre = avgSlice(normLufs, i - 45, i - 5)
            val post = avgSlice(normLufs, i, i + 45)
            // Mild early-chorus preference so 30s/60s edits hit Chorus 1 instead of a late 164s bridge drop!
            val posFrac = i.toFloat() / n.coerceAtLeast(1)
            val earlyChorusBoost = if (posFrac in 0.14f..0.46f && post >= 0.62f) 0.14f else 0f
            val jump = (post - pre).coerceAtLeast(0f) * 1.45f + post * 0.55f + onset[i] * 0.35f + earlyChorusBoost
            if (jump > bestVal) {
                bestVal = jump
                bestIdx = i
            }
        }
        // Refine to exact onset peak within ±0.2s
        return (max(0, bestIdx - 10)..min(n - 1, bestIdx + 10)).maxByOrNull { onset[it] } ?: bestIdx
    }

    private fun segmentMusicSections(
        energyCurve: List<Float>,
        vocal4Hz: List<Float>,
        introEnd: Float,
        dropSec: Float,
        outroStart: Float,
        durSec: Float
    ): List<MusicSection> {
        val out = mutableListOf<MusicSection>()
        fun addSec(label: String, s: Float, e: Float) {
            if (e - s < 2.5f) return
            val sI = s.toInt().coerceIn(0, energyCurve.lastIndex.coerceAtLeast(0))
            val eI = e.toInt().coerceIn(sI, energyCurve.lastIndex.coerceAtLeast(0))
            val avgE = if (energyCurve.isNotEmpty()) energyCurve.subList(sI, eI + 1).average().toFloat() else 0.5f
            val vLo = (s * 4f).toInt().coerceIn(0, vocal4Hz.lastIndex.coerceAtLeast(0))
            val vHi = (e * 4f).toInt().coerceIn(vLo, vocal4Hz.lastIndex.coerceAtLeast(0))
            val avgV = if (vocal4Hz.isNotEmpty()) vocal4Hz.subList(vLo, vHi + 1).average().toFloat() else 0.3f
            out.add(MusicSection(label, round2(s), round2(e), avgE, avgV))
        }
        val preChorusStart = max(introEnd + 2f, dropSec - 8f)
        val chorusEnd = min(outroStart, dropSec + max(18f, durSec * 0.22f))
        addSec("intro", 0f, introEnd)
        if (preChorusStart > introEnd + 3f) addSec("verse", introEnd, preChorusStart)
        if (dropSec > preChorusStart + 2f) addSec("pre_chorus", preChorusStart, dropSec)
        addSec("chorus", dropSec, chorusEnd)
        if (outroStart > chorusEnd + 4f) addSec("bridge", chorusEnd, outroStart)
        addSec("outro", outroStart, durSec)
        return out
    }

    private fun deduplicateCutCues(raw: List<MusicalCutCue>): List<MusicalCutCue> {
        val sorted = raw.filter { it.timeSec >= 0.35f }.sortedBy { it.timeSec }
        val merged = mutableListOf<MusicalCutCue>()
        for (cue in sorted) {
            val prev = merged.lastOrNull()
            if (prev != null && abs(cue.timeSec - prev.timeSec) <= 0.10f) {
                // Keep higher-priority tier (lower ordinal = S > A > B > C), or stronger cue in same tier
                if (cue.tier.ordinal < prev.tier.ordinal || (cue.tier == prev.tier && cue.strength > prev.strength)) {
                    merged[merged.lastIndex] = cue
                }
            } else {
                merged.add(cue)
            }
        }
        return merged
    }

    private fun buildStartSuggestions(
        durSec: Float,
        introEndSec: Float,
        dropSec: Float,
        preDropBreathSec: Float,
        dynamicShiftPoints: List<Float>,
        strongDownbeats: List<Float>,
        phrasePoints: List<Float>
    ): List<MusicStartSuggestion> {
        val out = mutableListOf<MusicStartSuggestion>()
        fun bestEndAfter(startS: Float): Float {
            val ideal = (startS + 45f).coerceAtMost(durSec)
            return phrasePoints.filter { it >= startS + 18f && it <= durSec }
                .minByOrNull { abs(it - ideal) } ?: ideal
        }
        out.add(MusicStartSuggestion(0f, bestEndAfter(0f), "🟢 完整前奏入場", "從 0:00 鋪陳進主歌，最適合順敘故事感", 0xFF34D399))
        val chorusLead = max(0f, (if (preDropBreathSec > 2f) preDropBreathSec - 3.5f else dropSec - 5f))
        if (chorusLead >= 4f && chorusLead < durSec - 12f) {
            out.add(MusicStartSuggestion(round2(chorusLead), bestEndAfter(chorusLead), "🔥 副歌前蓄力炸開", "先蓄力 3–5 秒立刻迎來副歌 Drop！", 0xFFFF5C72))
        }
        val shift = dynamicShiftPoints.firstOrNull { it in 6f..(durSec * 0.72f) }
        if (shift != null && abs(shift - chorusLead) >= 6f) {
            out.add(MusicStartSuggestion(round2(shift), bestEndAfter(shift), "🟡 大小聲轉折入場", "精準從音樂音量／情緒變化瞬間切入", 0xFFFBBF24))
        }
        val strongStart = strongDownbeats.firstOrNull { it >= introEndSec && it <= durSec * 0.72f }
        if (strongStart != null && out.none { abs(it.startSec - strongStart) < 6f }) {
            out.add(MusicStartSuggestion(round2(strongStart), bestEndAfter(strongStart), "🔵 小節第1拍起跳", "直接踩在紮實重拍上開剪，零拖沓", 0xFF4F8CFF))
        }
        return out
    }

    private fun decodePcmTo20msFrames(context: Context, uri: Uri, maxDurSec: Float): Pair<List<FrameFeatures>, FloatArray> {
        val frames = mutableListOf<FrameFeatures>()
        val bgm16k = FloatArray(16000 * 6)
        var bgm16kIdx = 0
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return frames to FloatArray(0)
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return frames to FloatArray(0)
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000) else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else 1
            // v16.7 Fractional Phase Accumulator for exact 16kHz downsampling (fixes 44.1kHz -> 22.05kHz pitch shift in YAMNet/VAD!)
            var dsPhaseStep = sampleRate.toDouble() / 16000.0
            var nextDsSample = 0.0
            val sampleWindowStart = (sampleRate * min(10f, maxDurSec * 0.25f)).toLong()

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var frameSamples = (sampleRate * FRAME_HOP_SEC).roundToInt().coerceAtLeast(256)
            var maxSamples = (sampleRate * min(maxDurSec, 300f)).toLong()
            var totalSamples = 0L

            // 1st-order IIR crossover filters for Low (<160Hz), Mid (160..3400Hz), High (>3400Hz)
            var alphaLow = (2f * Math.PI.toFloat() * 160f / sampleRate).coerceIn(0.005f, 0.25f)
            var alphaHigh = (2f * Math.PI.toFloat() * 3400f / sampleRate).coerceIn(0.15f, 0.75f)
            var lpLow = 0f
            var lpMid = 0f
            var prevSample = 0f

            var sumSq = 0.0
            var lowSq = 0.0
            var midSq = 0.0
            var highSq = 0.0
            var zc = 0
            var fCnt = 0
            // Downsampled ring buffer (every 4th sample) for fast YIN/autocorr pitch estimation
            val pitchBuf = FloatArray(128)
            var pIdx = 0

            val info = MediaCodec.BufferInfo()
            var eos = false
            var loops = 0
            var firstPtsSec = -1f // v14.2 PTS-anchored start eliminates MP3/AAC priming delay (21-50ms)!
            while (totalSamples < maxSamples && loops < 18000) {
                loops++
                if (!eos) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: break
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        dsPhaseStep = sampleRate.toDouble() / 16000.0
                        frameSamples = (sampleRate * FRAME_HOP_SEC).roundToInt().coerceAtLeast(256)
                        maxSamples = (sampleRate * min(maxDurSec, 300f)).toLong()
                        alphaLow = (2f * Math.PI.toFloat() * 160f / sampleRate).coerceIn(0.005f, 0.25f)
                        alphaHigh = (2f * Math.PI.toFloat() * 3400f / sampleRate).coerceIn(0.15f, 0.75f)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        if (firstPtsSec < 0f && info.presentationTimeUs >= 0L) {
                            firstPtsSec = (info.presentationTimeUs / 1_000_000f).coerceIn(0f, 0.20f)
                        }
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val step = 2 * channels.coerceAtLeast(1)
                        var p = info.offset
                        val end = info.offset + info.size
                        while (p + 1 < end && totalSamples < maxSamples) {
                            // v20.0 Mix L+R stereo channels so right-panned drums/percussion are never missed
                            val lo = outBuf.get(p).toInt() and 0xFF
                            val hi = outBuf.get(p + 1).toInt()
                            val left = ((hi shl 8) or lo) / 32768f
                            val s = if (channels >= 2 && p + 3 < end) {
                                val rLo = outBuf.get(p + 2).toInt() and 0xFF
                                val rHi = outBuf.get(p + 3).toInt()
                                val right = ((rHi shl 8) or rLo) / 32768f
                                (left + right) * 0.5f
                            } else left
                            if ((s >= 0f && prevSample < 0f) || (s < 0f && prevSample >= 0f)) zc++
                            prevSample = s

                            lpLow += alphaLow * (s - lpLow)
                            lpMid += alphaHigh * (s - lpMid)
                            val low = lpLow
                            val mid = lpMid - lpLow
                            val high = s - lpMid

                            sumSq += s * s
                            lowSq += low * low
                            midSq += mid * mid
                            highSq += high * high

                            if (totalSamples >= sampleWindowStart && bgm16kIdx < bgm16k.size) {
                                if (nextDsSample < sampleWindowStart.toDouble()) nextDsSample = sampleWindowStart.toDouble()
                                if (totalSamples.toDouble() >= nextDsSample) {
                                    bgm16k[bgm16kIdx++] = s
                                    nextDsSample += dsPhaseStep
                                }
                            }
                            if ((fCnt and 3) == 0 && pIdx < pitchBuf.size) {
                                pitchBuf[pIdx++] = mid
                            }
                            fCnt++
                            totalSamples++

                            if (fCnt >= frameSamples) {
                                // v20.0 Anchor beat timestamps to 0s decoded audio timeline (eliminates +0..200ms firstPtsSec phase offset!)
                                val tSec = (totalSamples.toFloat() / sampleRate) - FRAME_HOP_SEC * 0.5f
                                val pitchHint = estimateNormalizedPitch(pitchBuf, pIdx, sampleRate / 4)
                                frames.add(
                                    FrameFeatures(
                                        timeSec = max(0f, tSec),
                                        totalRms = sqrt((sumSq / fCnt).toFloat()),
                                        lowBand = sqrt((lowSq / fCnt).toFloat()),
                                        midBand = sqrt((midSq / fCnt).toFloat()),
                                        highBand = sqrt((highSq / fCnt).toFloat()),
                                        zcr = zc.toFloat() / fCnt,
                                        pitchHint = pitchHint
                                    )
                                )
                                sumSq = 0.0; lowSq = 0.0; midSq = 0.0; highSq = 0.0; zc = 0; fCnt = 0; pIdx = 0
                            }
                            p += step
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
        return frames to (if (bgm16kIdx > 0) bgm16k.copyOf(bgm16kIdx) else FloatArray(0))
    }

    /** Fast autocorrelation F0 proxy on downsampled mid-band (~11kHz) in human singing range 160Hz..700Hz */
    private fun estimateNormalizedPitch(buf: FloatArray, len: Int, sr: Int): Float {
        if (len < 48) return 0f
        val minLag = (sr / 700).coerceIn(10, len / 3)
        val maxLag = (sr / 160).coerceIn(minLag + 2, len / 2)
        var bestLag = maxLag
        var bestCorr = 0f
        var energy0 = 1e-6f
        for (i in 0 until len / 2) energy0 += buf[i] * buf[i]
        for (lag in minLag..maxLag) {
            var corr = 0f
            for (i in 0 until len / 2) corr += buf[i] * buf[i + lag]
            val norm = corr / energy0
            if (norm > bestCorr) {
                bestCorr = norm
                bestLag = lag
            }
        }
        if (bestCorr < 0.35f) return 0f
        val freq = sr.toFloat() / bestLag.toFloat()
        return ((freq - 180f) / 480f).coerceIn(0f, 1f)
    }

    private fun buildFallbackAnalysis(durSec: Float): CoreMusicAnalysis {
        val bpm = 116f
        val step = 60f / bpm
        val beats = mutableListOf<Float>()
        val downbeats = mutableListOf<Float>()
        val cues = mutableListOf<MusicalCutCue>()
        var t = 0.5f
        var idx = 0
        while (t < durSec - 0.5f) {
            val rt = round2(t)
            beats.add(rt)
            if (idx % 4 == 0) {
                downbeats.add(rt)
                cues.add(MusicalCutCue(rt, CutCueTier.A_PHRASE, "downbeat", 0.8f))
            } else {
                cues.add(MusicalCutCue(rt, CutCueTier.B_BEAT, "beat", 0.65f))
            }
            t += step
            idx++
        }
        val secCount = durSec.toInt().coerceAtLeast(10)
        return CoreMusicAnalysis(
            bpm = bpm,
            dropSec = min(20f, durSec * 0.35f),
            beats = beats,
            energyCurve = List(secCount) { 0.5f },
            tempoDensityCurve = List(secCount) { 0.5f },
            tensionCurve = List(secCount) { 0.5f },
            vocalCurve = List(secCount * 4) { 0.3f },
            drumCurve = List(secCount * 4) { 0.5f },
            pitchTensionCurve = List(secCount * 4) { 0.3f },
            lufsCurve = List(secCount * 4) { 0.5f },
            transients = emptyList(),
            rapidBursts = emptyList(),
            phrasePoints = downbeats.filterIndexed { i, _ -> i % 2 == 0 },
            preDropBreathSec = -1f,
            introEndSec = min(8f, durSec * 0.15f),
            outroStartSec = max(durSec * 0.82f, durSec - 12f),
            strongDownbeats = downbeats,
            pauseStutterPoints = emptyList(),
            dynamicShiftPoints = emptyList(),
            cutCues = cues,
            sections = listOf(MusicSection("verse", 0f, durSec, 0.5f, 0.3f)),
            startSuggestions = listOf(MusicStartSuggestion(0f, min(45f, durSec), "🟢 從頭開始", "標準順敘起點", 0xFF34D399)),
            moodLabel = "🎸 旅拍通用配樂"
        )
    }

    private fun avgSlice(arr: FloatArray, lo: Int, hi: Int): Float {
        if (arr.isEmpty()) return 0f
        val a = lo.coerceIn(0, arr.lastIndex)
        val b = hi.coerceIn(a, arr.lastIndex)
        var sum = 0f
        for (i in a..b) sum += arr[i]
        return sum / (b - a + 1)
    }

    private fun round2(v: Float): Float = (v * 100f).roundToInt() / 100f

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "music.mp3"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            uri.lastPathSegment ?: "music.mp3"
        }
    }
}
