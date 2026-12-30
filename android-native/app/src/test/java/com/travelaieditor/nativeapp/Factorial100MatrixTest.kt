package com.travelaieditor.nativeapp

import android.content.Context
import android.net.Uri
import com.travelaieditor.nativeapp.engine.AnalysisCacheStore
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
import kotlin.math.abs

/**
 * 100-Cell Full Factorial Interaction Benchmark:
 * 4 Durations (30s / 60s / 120s / 240s) x 5 Scenery Ratios (20 / 40 / 60 / 80 / 100%) x 5 Narrative Order Biases (20 / 40 / 60 / 80 / 100%)
 * Runs ONLY when system property -DrunFactorial100=true is passed (so normal CI stays fast!).
 */
class Factorial100MatrixTest {

    @Test
    fun run100CellFullFactorialMatrix() = runBlocking {
        if (System.getenv("RUN_FACTORIAL_100") != "true") return@runBlocking

        val cacheDir = File("C:/Users/admin/.gemini/antigravity/brain/1e1d9bfc-1508-4023-b054-dc5c66b6a7ad/scratch/real_cache/v7_analysis_cache")
        if (!cacheDir.exists()) return@runBlocking

        val mockCtx = Mockito.mock(Context::class.java)
        Mockito.`when`(mockCtx.filesDir).thenReturn(cacheDir.parentFile)
        val dummyUri = Mockito.mock(Uri::class.java)

        val allSelects = mutableListOf<SelectClip>()
        var realSong: MusicItem? = null
        cacheDir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            when {
                f.name.startsWith("music_") && f.name.endsWith(".json") -> {
                    val fp = f.name.removePrefix("music_").removeSuffix(".json")
                    AnalysisCacheStore.loadMusicCache(mockCtx, fp, dummyUri, "怪獣の花唄_Vaundy.mp3", allowLegacySchema = true)?.let { realSong = it }
                }
                f.name.startsWith("video_") && f.name.endsWith(".json") -> {
                    val fp = f.name.removePrefix("video_").removeSuffix(".json")
                    AnalysisCacheStore.loadVideoCache(mockCtx, fp, dummyUri, "vid_${fp.take(6)}.mp4", allowLegacySchema = true)?.let { allSelects.addAll(it.second) }
                }
            }
        }
        val song = realSong ?: return@runBlocking

        val durations = listOf(30, 60, 120, 240)
        val sceneryPcts = listOf(20, 40, 60, 80, 100) // peopleFocusBias = (100 - sceneryPct) / 100f
        val orderPcts = listOf(20, 40, 60, 80, 100)   // highlightOrderBias = orderPct / 100f

        val outCsv = File("C:/Users/admin/.gemini/antigravity/brain/1e1d9bfc-1508-4023-b054-dc5c66b6a7ad/scratch/factorial_100_results.csv")
        val sb = StringBuilder()
        sb.appendLine("durSec,sceneryTgtPct,orderPct,score,rounds,clips,playSec,durDiffSec,sCuts,aCuts,bCuts,avgErrMs,maxErrMs,dup,aba,cleanPct,seamPct,actualSceneryPct,sceneryDriftPct,defects,chronoTeleports,stopReason")

        var idx = 0
        for (dur in durations) {
            for (scPct in sceneryPcts) {
                val peopleBias = (100 - scPct) / 100f
                for (ordPct in orderPcts) {
                    idx++
                    val orderBias = ordPct / 100f
                    val hook = if (ordPct >= 80) HookStyle.MONTAGE_TEASER else HookStyle.CHRONOLOGICAL
                    val initDoc = TimelineDoc(
                        targetDurationSec = dur,
                        aspectRatio = AspectRatioMode.LANDSCAPE_16_9,
                        theme = ContentTheme.TRAVEL_VLOG,
                        hookStyle = hook,
                        peopleFocusBias = peopleBias,
                        highlightOrderBias = orderBias,
                        pacingDensity = PacingDensity.BALANCED,
                        beatCutMode = BeatCutMode.DYNAMIC_STUTTER,
                        musicPlan = MusicPlan(musicItem = song, startOffsetSec = 8.8f)
                    )
                    val out = EditorBrain.runSixStageDirectorPipeline(
                        context = null,
                        current = initDoc,
                        selects = allSelects,
                        musicList = listOf(song),
                        onStage = {}
                    )
                    val diag = out.diagnosticReport!!
                    val audit = SelfReviewEngineV7.auditFullFilmAt050s(out)
                    val sCuts = out.clips.count { it.matchedCueTier.startsWith("S_") }
                    val aCuts = out.clips.count { it.matchedCueTier.startsWith("A_") }
                    val bCuts = out.clips.count { it.matchedCueTier.startsWith("B_") }
                    val maxErr = out.clips.maxOfOrNull { it.cutErrorMs } ?: 0
                    val aba = SelfReviewEngineV7.countAbaPingPong(out.clips)
                    val actualSceneryPct = 100 - audit.timeWeightedPeoplePct
                    val sceneryDrift = actualSceneryPct - scPct
                    // Count day/sceneGroup backward jumps (chrono teleports)
                    var teleports = 0
                    for (k in 1 until out.clips.size) {
                        val a = out.clips[k - 1]; val b = out.clips[k]
                        if (b.dayIndex < a.dayIndex || (b.dayIndex == a.dayIndex && b.sceneGroupId < a.sceneGroupId)) teleports++
                    }
                    val reasonClean = diag.stopReason.replace(",", ";").replace("\n", " ")
                    sb.appendLine(
                        "$dur,$scPct,$ordPct,${out.reviewScore},${out.reviewRounds},${out.clips.size}," +
                            "${"%.1f".format(out.totalPlaySec)},${"%.1f".format(out.totalPlaySec - dur)}," +
                            "$sCuts,$aCuts,$bCuts,${diag.avgCutErrorMs},$maxErr,${diag.adjSemanticDupCount},$aba," +
                            "${audit.cleanFramePct},${audit.seamSmoothPct},$actualSceneryPct,$sceneryDrift," +
                            "${audit.defectClipIndices.size},$teleports,\"$reasonClean\""
                    )
                }
            }
        }
        outCsv.writeText(sb.toString(), Charsets.UTF_8)
        println("FACTORIAL_100_DONE: wrote $idx cells to ${outCsv.absolutePath}")
    }
}
