package com.travelaieditor.nativeapp

import android.content.Context
import android.net.Uri
import com.travelaieditor.nativeapp.engine.AnalysisCacheStore
import com.travelaieditor.nativeapp.engine.BeatCutPlannerV7
import com.travelaieditor.nativeapp.engine.ChapterStoryPlanner
import com.travelaieditor.nativeapp.engine.EditorBrain
import com.travelaieditor.nativeapp.engine.SelfReviewEngineV7
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicPlan
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.mockito.Mockito
import java.io.File

/**
 * Local Real-Dataset Forensic Benchmark (skips automatically if scratch real_cache is absent).
 * Runs the EXACT production EditorBrain + ChapterStoryPlanner + BeatCutPlannerV7 + SelfReviewEngineV7
 * against the user's real 53 Kyoto/Osaka videos + real Vaundy song cache pulled from OPPO Find X8!
 */
class RealDatasetBenchmarkTest {

    @Test
    fun runFullRealDatasetBenchmark() = runBlocking {
        val cacheParent = File("C:/Users/admin/.gemini/antigravity/brain/1e1d9bfc-1508-4023-b054-dc5c66b6a7ad/scratch/real_cache")
        val cacheDir = File(cacheParent, "v7_analysis_cache")
        if (!cacheDir.exists()) return@runBlocking

        val mockCtx = Mockito.mock(Context::class.java)
        Mockito.`when`(mockCtx.filesDir).thenReturn(cacheParent)
        val dummyUri = Mockito.mock(Uri::class.java)

        val allSelects = mutableListOf<SelectClip>()
        var realSong: MusicItem? = null

        cacheDir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            when {
                f.name.startsWith("music_") && f.name.endsWith(".json") -> {
                    val fp = f.name.removePrefix("music_").removeSuffix(".json")
                    val m = AnalysisCacheStore.loadMusicCache(mockCtx, fp, dummyUri, "怪獣の花唄_Vaundy.mp3")
                    if (m != null) realSong = m
                }
                f.name.startsWith("video_") && f.name.endsWith(".json") -> {
                    val fp = f.name.removePrefix("video_").removeSuffix(".json")
                    val pair = AnalysisCacheStore.loadVideoCache(mockCtx, fp, dummyUri, "vid_${fp.take(6)}.mp4")
                    if (pair != null) allSelects.addAll(pair.second)
                }
            }
        }

        val song = realSong ?: error("Real song cache not loaded!")
        val grades = ChapterStoryPlanner.computeStratifiedGrades(allSelects)

        println("================ REAL DATASET LOADED ================")
        println("Videos loaded: ${allSelects.map { it.videoId }.distinct().size}, Total slices: ${allSelects.size}")
        println("Grade breakdown: " + ChapterStoryPlanner.EditorialGrade.entries.joinToString(" | ") { g -> "${g.labelZh}=${grades.values.count { v -> v == g }}" })
        println("Song: ${song.displayName} | dur=${song.durationSec}s | BPM=${song.bpm} | cues=${song.cutCues.size} (S=${song.cutCues.count { it.tier.name == "S_CLIMAX" }}, A=${song.cutCues.count { it.tier.name == "A_PHRASE" }}, B=${song.cutCues.count { it.tier.name == "B_BEAT" }})")
        println("First 15 S_CLIMAX cues: " + song.cutCues.filter { it.tier.name == "S_CLIMAX" }.take(15).joinToString { "${"%.2f".format(it.timeSec)}s(${it.kind})" })

        data class Scenario(val name: String, val durSec: Int, val peopleBias: Float, val mode: BeatCutMode)
        val scenarios = listOf(
            Scenario("30s_25p_Stutter", 30, 0.25f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("30s_70p_Stutter", 30, 0.70f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("60s_25p_Stutter", 60, 0.25f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("60s_50p_Stutter", 60, 0.50f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("60s_75p_Stutter", 60, 0.75f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("120s_30p_Drum", 120, 0.30f, BeatCutMode.DRUM_HITS),
            Scenario("240s_45p_Stutter", 240, 0.45f, BeatCutMode.DYNAMIC_STUTTER)
        )

        val musicOffset = 8.8f
        for (sc in scenarios) {
            val initDoc = TimelineDoc(
                targetDurationSec = sc.durSec,
                aspectRatio = AspectRatioMode.LANDSCAPE_16_9,
                theme = ContentTheme.TRAVEL_VLOG,
                hookStyle = HookStyle.CHRONOLOGICAL,
                peopleFocusBias = sc.peopleBias,
                highlightOrderBias = 0.20f,
                pacingDensity = PacingDensity.BALANCED,
                beatCutMode = sc.mode,
                musicPlan = MusicPlan(musicItem = song, startOffsetSec = musicOffset)
            )
            val out = EditorBrain.runSixStageDirectorPipeline(
                context = null,
                current = initDoc,
                selects = allSelects,
                musicList = listOf(song),
                onStage = {}
            )
            val diag = out.diagnosticReport!!
            val sCuts = out.clips.count { it.matchedCueTier.startsWith("S_") }
            val aCuts = out.clips.count { it.matchedCueTier.startsWith("A_") }
            val bCuts = out.clips.count { it.matchedCueTier.startsWith("B_") }
            val maxErr = out.clips.maxOfOrNull { it.cutErrorMs } ?: 0
            val audit050 = SelfReviewEngineV7.auditFullFilmAt050s(out)
            println("-----------------------------------------------------")
            println("[${sc.name}] SCORE=${out.reviewScore}/100 (rounds=${out.reviewRounds}) | clips=${out.clips.size} | totalPlay=${"%.1f".format(out.totalPlaySec)}s")
            println("  Cuts: S=$sCuts A=$aCuts B=$bCuts | avgErr=${diag.avgCutErrorMs}ms maxErr=${maxErr}ms | S-hit=${diag.sTierHitRatePct}% | adjDup=${diag.adjSemanticDupCount}")
            println("  0.5sAudit: clean=${audit050.cleanFramePct}% seam=${audit050.seamSmoothPct}% realPeople=${audit050.timeWeightedPeoplePct}% (target ${(sc.peopleBias * 100).toInt()}%) defects=${audit050.defectClipIndices}")
            println("  Breakdown: ${diag.stopReason}")
        }
        println("=====================================================")
    }
}
