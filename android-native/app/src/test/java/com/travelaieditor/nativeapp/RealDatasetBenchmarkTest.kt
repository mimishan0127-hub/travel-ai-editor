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
                    val m = AnalysisCacheStore.loadMusicCache(mockCtx, fp, dummyUri, "怪獣の花唄_Vaundy.mp3", allowLegacySchema = true)
                    if (m != null) realSong = m
                }
                f.name.startsWith("video_") && f.name.endsWith(".json") -> {
                    val fp = f.name.removePrefix("video_").removeSuffix(".json")
                    val pair = AnalysisCacheStore.loadVideoCache(mockCtx, fp, dummyUri, "vid_${fp.take(6)}.mp4", allowLegacySchema = true)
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

        data class Scenario(
            val name: String,
            val durSec: Int,
            val peopleBias: Float,
            val mode: BeatCutMode,
            val theme: ContentTheme = ContentTheme.TRAVEL_VLOG,
            val hook: HookStyle = HookStyle.CHRONOLOGICAL,
            val aspect: AspectRatioMode = AspectRatioMode.LANDSCAPE_16_9,
            val useMusic: Boolean = true
        )
        val scenarios = listOf(
            Scenario("15s_0p_Attraction_9x16", 15, 0.00f, BeatCutMode.DRUM_HITS, ContentTheme.ATTRACTION_GUIDE, HookStyle.VISUAL, AspectRatioMode.PORTRAIT_9_16),
            Scenario("30s_25p_Stutter", 30, 0.25f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("30s_70p_Stutter", 30, 0.70f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("30s_50p_NoMusic_Diegetic", 30, 0.50f, BeatCutMode.SMOOTH, ContentTheme.FOOD_EXPLORE, HookStyle.CHRONOLOGICAL, AspectRatioMode.PORTRAIT_9_16, useMusic = false),
            Scenario("45s_85p_Friends_MV", 45, 0.85f, BeatCutMode.RAPID_BURST, ContentTheme.FRIENDS_HANGOUT, HookStyle.MONTAGE_TEASER, AspectRatioMode.PORTRAIT_9_16),
            Scenario("60s_25p_Stutter", 60, 0.25f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("60s_50p_Stutter", 60, 0.50f, BeatCutMode.DYNAMIC_STUTTER),
            Scenario("60s_75p_Event_Visual", 60, 0.75f, BeatCutMode.DYNAMIC_STUTTER, ContentTheme.EVENT_RECORD, HookStyle.VISUAL),
            Scenario("120s_30p_Drum", 120, 0.30f, BeatCutMode.DRUM_HITS),
            Scenario("180s_49p_Drum_StrictChrono", 180, 0.49f, BeatCutMode.DRUM_HITS),
            Scenario("240s_45p_Stutter", 240, 0.45f, BeatCutMode.DYNAMIC_STUTTER)
        )

        val musicOffset = 8.8f
        for (sc in scenarios) {
            val initDoc = TimelineDoc(
                targetDurationSec = sc.durSec,
                aspectRatio = sc.aspect,
                theme = sc.theme,
                hookStyle = sc.hook,
                peopleFocusBias = sc.peopleBias,
                highlightOrderBias = if (sc.hook == HookStyle.MONTAGE_TEASER) 0.80f else 0.20f,
                pacingDensity = PacingDensity.BALANCED,
                beatCutMode = sc.mode,
                musicPlan = if (sc.useMusic) MusicPlan(musicItem = song, startOffsetSec = musicOffset) else MusicPlan()
            )
            val out = EditorBrain.runSixStageDirectorPipeline(
                context = null,
                current = initDoc,
                selects = allSelects,
                musicList = if (sc.useMusic) listOf(song) else emptyList(),
                onStage = {}
            )
            val diag = out.diagnosticReport!!
            val sCuts = out.clips.count { it.matchedCueTier.startsWith("S_") }
            val aCuts = out.clips.count { it.matchedCueTier.startsWith("A_") }
            val bCuts = out.clips.count { it.matchedCueTier.startsWith("B_") }
            val maxErr = out.clips.maxOfOrNull { it.cutErrorMs } ?: 0
            val audit050 = SelfReviewEngineV7.auditFullFilmAt050s(out)
            org.junit.Assert.assertTrue("${sc.name}: must produce valid clips", out.clips.size >= 3)
            org.junit.Assert.assertTrue("${sc.name}: all clip durations must be positive", out.clips.all { it.playDurationSec >= 0.45f })
            if (sc.useMusic) {
                org.junit.Assert.assertTrue("${sc.name}: avgCutErrorMs=${diag.avgCutErrorMs} must be <= 45ms", diag.avgCutErrorMs <= 45)
            }
            val abaCnt = SelfReviewEngineV7.countAbaPingPong(out.clips)
            println("[${sc.name}] SCORE=${out.reviewScore}/100 (r=${out.reviewRounds}) | clips=${out.clips.size} | play=${"%.1f".format(out.totalPlaySec)}s | S=$sCuts A=$aCuts B=$bCuts | err=${diag.avgCutErrorMs}ms(max $maxErr) | dup=${diag.adjSemanticDupCount} aba=$abaCnt | clean=${audit050.cleanFramePct}% seam=${audit050.seamSmoothPct}% ppl=${audit050.timeWeightedPeoplePct}%(tgt ${(sc.peopleBias * 100).toInt()}%) def=${audit050.defectClipIndices}")
        }
        println("=====================================================")
    }
}
