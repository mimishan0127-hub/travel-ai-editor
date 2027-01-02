package com.travelaieditor.nativeapp

import com.travelaieditor.nativeapp.engine.ModelLifecycleManager
import com.travelaieditor.nativeapp.engine.MediaNormalizer
import com.travelaieditor.nativeapp.engine.PortableProjectExporter
import com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue
import com.travelaieditor.nativeapp.engine.QueuedProjectTask
import com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine
import com.travelaieditor.nativeapp.engine.RootTaxonomyEngine
import com.travelaieditor.nativeapp.engine.TimecodeContract
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.TimelineDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * v24.0 Core #6: Golden Regression Unit Test Suite.
 * Runs in CI right before assembleDebug so fixed OPPO Find X8 & global edge cases NEVER regress!
 */
class CoreBrainRegressionTest {

    private fun baseSignals(
        rawLabels: List<String> = emptyList(),
        clipTopSummary: String = "",
        clipTopDescZh: String = "",
        clipTopConfidence: Float = 0.62f,
        faceAreaRatio: Float = 0f,
        foregroundFaceCount: Int = 0,
        lightingMood: LightingMood = LightingMood.DAYLIGHT
    ) = RootTaxonomyEngine.Signals(
        rawLabels = rawLabels,
        clipTopSummary = clipTopSummary,
        clipCriticNote = "",
        ocrText = "",
        faceAreaRatio = faceAreaRatio,
        foregroundFaceCount = foregroundFaceCount,
        hasBodyPose = foregroundFaceCount > 0,
        isBackViewPose = false,
        isSilhouetteHuman = false,
        hasHandAction = false,
        objectAreaRatio = 0.2f,
        isSmiling = foregroundFaceCount > 0,
        isLaughingAudio = false,
        isAwkwardExpr = false,
        motionScore = 0.25f,
        panX = 0f,
        endsWithSettle = true,
        isRevealArc = false,
        meanLuma = 0.55f,
        lumaSpan = 0.4f,
        saturation = 0.35f,
        warmth = 0.05f,
        centerPop = 0.5f,
        blownHighlightPct = 0.02f,
        roiSharpness = 0.7f,
        captureHourOfDay = 15,
        captureFps = 30f,
        isSilentTimelapse = false,
        shotScale = ShotScale.MEDIUM,
        lightingMood = lightingMood,
        headCutRatioPostTrim = 0f,
        faceCroppedRatioPostTrim = 0f,
        halfFaceCutRatioPostTrim = 0f,
        hasGenuineVocal = false,
        audioSceneTag = "clean",
        clipTopConfidence = clipTopConfidence,
        clipTopDescZh = clipTopDescZh
    )

    @Test
    fun testTsutenkakuWeakCafeAbstention() {
        val sig = baseSignals(
            rawLabels = listOf("window", "sky", "city"),
            clipTopSummary = "咖啡廳窗邊文青側拍(62%) · 主角開心微笑看鏡頭(62%)",
            clipTopDescZh = "咖啡廳窗邊文青側拍",
            clipTopConfidence = 0.62f,
            faceAreaRatio = 0.28f,
            foregroundFaceCount = 2
        )
        val res = RootTaxonomyEngine.classify5D(sig)
        assertNotEquals(
            "Weak 62% CLIP without food/cup evidence MUST NOT hallucinate DINING_CAFE_AMBIENCE!",
            RootTaxonomyEngine.Root3Const.DINING_CAFE_AMBIENCE,
            res.root3Place
        )
        assertEquals(SubjectType.PEOPLE_INTERACTION, res.canonicalSubject)
    }

    @Test
    fun testShinsekaiArchwayIsLandmarkNotAmbient() {
        val sig = baseSignals(
            rawLabels = listOf("building", "street", "arch"),
            clipTopSummary = "日本商店街入口鐵牌樓(95%)",
            clipTopDescZh = "日本商店街入口鐵牌樓",
            clipTopConfidence = 0.95f
        )
        val res = RootTaxonomyEngine.classify5D(sig)
        assertEquals(RootTaxonomyEngine.Root3Const.MODERN_SKYLINE_TOWER, res.root3Place)
        assertEquals(SubjectType.ARCHITECTURE_LANDMARK, res.canonicalSubject)
    }

    @Test
    fun testUnifiedHumanRatioNeverContradictsNonHumanPure() {
        val ratio = RootTaxonomyEngine.computeUnifiedHumanRatio(
            root1Entity = "NON_HUMAN_PURE",
            faceAreaRatio = 0.12f,
            foregroundFaceCount = 1,
            hasBackViewPose = false
        )
        assertEquals("NON_HUMAN_PURE must always yield 0f human ratio!", 0f, ratio, 0.0001f)
    }

    @Test
    fun testCircadianDayBoundaryKeepsMidnightActivitySameDay() {
        val cal1 = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 1, 23, 40, 0) }
        val cal2 = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 2, 1, 30, 0) }
        val cal3 = Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 2, 9, 15, 0) }
        assertEquals(
            "23:40 and 01:30 next morning must stay in the same circadian day!",
            MediaNormalizer.circadianDayKey(cal1.timeInMillis),
            MediaNormalizer.circadianDayKey(cal2.timeInMillis)
        )
        assertNotEquals(
            "09:15 next morning must start a new circadian day!",
            MediaNormalizer.circadianDayKey(cal1.timeInMillis),
            MediaNormalizer.circadianDayKey(cal3.timeInMillis)
        )
    }

    @Test
    fun testFilenameTimestampRecoveryAndDownloadClusterAnomaly() {
        val parsed = MediaNormalizer.parseTimestampFromFilename("dji_mimo_20250122_152842_0_video.mp4")
        assertNotNull("DJI filename timestamp should parse cleanly", parsed)

        val sameMinute = List(8) { 1_738_000_020_000L + it * 1000L }
        assertTrue(MediaNormalizer.hasDownloadTimestampClusterAnomaly(sameMinute))

        val spreadOut = List(8) { 1_738_000_000_000L + it * 600_000L }
        assertFalse(MediaNormalizer.hasDownloadTimestampClusterAnomaly(spreadOut))
    }

    @Test
    fun testTimecodeContractActionGuardAndExports() {
        val guarded = TimecodeContract.snapOutWithActionGuard(
            proposedOutUs = 2_000_000L,
            actionPeakUs = 1_900_000L,
            minOutUs = 1_000_000L,
            maxOutUs = 4_000_000L
        )
        assertTrue("Action peak + 0.30s tail must be protected", guarded >= 2_200_000L)
        assertEquals("00:01:05:15", TimecodeContract.toSmpte30(65.5f))

        val doc = TimelineDoc(projectName = "Osaka_V24", targetDurationSec = 90)
        val xml = PortableProjectExporter.buildFcpxml19(doc)
        assertTrue(xml.contains("""<fcpxml version="1.9">"""))
        val edl = PortableProjectExporter.buildCmx3600Edl(doc)
        assertTrue(edl.contains("TITLE: Osaka_V24"))
    }

    @Test
    fun testMultiProjectQueuePrioritizeAndCancel() {
        ProjectAnalysisQueue.clearAll()
        ProjectAnalysisQueue.enqueue(QueuedProjectTask("p1", "草稿 #1", emptyList()))
        ProjectAnalysisQueue.enqueue(QueuedProjectTask("p2", "草稿 #2", emptyList()))
        ProjectAnalysisQueue.enqueue(QueuedProjectTask("p3", "草稿 #3", emptyList()))
        assertTrue(ProjectAnalysisQueue.prioritize("p3"))
        val first = ProjectAnalysisQueue.pollNext()
        assertEquals("p3", first?.projectId)
        ProjectAnalysisQueue.cancelProject("p2")
        val second = ProjectAnalysisQueue.pollNext()
        assertEquals("p1", second?.projectId)
        ProjectAnalysisQueue.clearAll()
    }

    @Test
    fun testModelLifecycleRefCountProtection() {
        ModelLifecycleManager.acquire("test_job")
        assertFalse("Must not release models while active ref > 0", ModelLifecycleManager.canSafelyReleaseModels(force = true))
        ModelLifecycleManager.release("test_job")
        assertTrue("Force release allowed once ref == 0", ModelLifecycleManager.canSafelyReleaseModels(force = true))
    }

    @Test
    fun testV25MtFujiBackViewNeverHijackedByAnimal() {
        CognitiveReasoningEngine.clearMemoryForTest()
        val ev = CognitiveReasoningEngine.SensoryEvidence(
            clipTopSummary = "雪頂高峰與壯麗山岳全景(62%) · 旅人背影走進壯麗風景(33%)",
            clipTopDesc = "雪頂高峰與壯麗山岳全景",
            clipTopSubjectName = "NATURE_SCENERY",
            clipTopConf = 0.62f,
            labels = listOf("mountain", "lake", "bird", "person"),
            faceAreaRatio = 0.18f,
            hasBackViewPose = true,
            shotScale = ShotScale.WIDE,
            topSkyRatio = 0.30f,
            topThirdDepth = 0.95f
        )
        val verdict = CognitiveReasoningEngine.adjudicateClip(ev)
        assertNotEquals(SubjectType.ANIMAL_PET, verdict.canonicalSubject)
        assertNotEquals(SubjectType.PEOPLE_INTERACTION, verdict.canonicalSubject)
        assertEquals(CognitiveReasoningEngine.PhysicalTrunk.LAND_NATURE, verdict.primaryTrunk)
    }

    @Test
    fun testV25CharrGallery2DFlatArtShieldsCartoonFaceAndAnimal() {
        CognitiveReasoningEngine.clearMemoryForTest()
        val ev = CognitiveReasoningEngine.SensoryEvidence(
            clipTopSummary = "現代美術館與展覽廳(48%)",
            clipTopDesc = "現代美術館與展覽廳",
            clipTopSubjectName = "CRAFT_SOUVENIR",
            clipTopConf = 0.48f,
            labels = listOf("dog", "cartoon", "painting", "person"),
            ocrText = "CHARR ¥22,000 ¥44,000 ヌードルドラゴン",
            faceAreaRatio = 0.12f,
            foregroundFaceCount = 1,
            depthFlatnessAroundSubject = 0.95f,
            internalMotionDelta = 0.01f
        )
        val verdict = CognitiveReasoningEngine.adjudicateClip(ev)
        assertEquals(CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION, verdict.primaryTrunk)
        assertNotEquals(SubjectType.ANIMAL_PET, verdict.canonicalSubject)
        assertNotEquals(SubjectType.PEOPLE_INTERACTION, verdict.canonicalSubject)
    }

    @Test
    fun testV25OutdoorStorefrontSkyGateBlocksFoodMisclassification() {
        CognitiveReasoningEngine.clearMemoryForTest()
        val ev = CognitiveReasoningEngine.SensoryEvidence(
            clipTopSummary = "酥脆炸物與鐵板街頭小吃(45%)",
            clipTopDesc = "酥脆炸物與鐵板街頭小吃",
            clipTopSubjectName = "FOOD_SHOP",
            clipTopConf = 0.45f,
            labels = listOf("building", "street", "sign"),
            ocrText = "Aqua",
            shotScale = ShotScale.WIDE,
            topSkyRatio = 0.32f,
            topThirdDepth = 0.94f
        )
        val verdict = CognitiveReasoningEngine.adjudicateClip(ev)
        assertEquals(CognitiveReasoningEngine.PhysicalTrunk.CITY_ARCH, verdict.primaryTrunk)
        assertNotEquals(SubjectType.FOOD_SHOP, verdict.canonicalSubject)
    }

    @Test
    fun testV25FrostWindshieldAtHighwaySpeedLocksTransit() {
        CognitiveReasoningEngine.clearMemoryForTest()
        val ev = CognitiveReasoningEngine.SensoryEvidence(
            clipTopSummary = "銀白雪景與冬日(52%)",
            clipTopDesc = "銀白雪景與冬日",
            clipTopSubjectName = "NATURE_SCENERY",
            clipTopConf = 0.52f,
            labels = listOf("windshield", "car", "snow"),
            gpsSpeedKmh = 48f
        )
        val verdict = CognitiveReasoningEngine.adjudicateClip(ev)
        assertEquals(CognitiveReasoningEngine.PhysicalTrunk.TRANSIT_JOURNEY, verdict.primaryTrunk)
    }

    @Test
    fun testV25OneShotPrototypeMemorySnapsSimilarClip() {
        CognitiveReasoningEngine.clearMemoryForTest()
        val protoVec = List(32) { i -> if (i % 2 == 0) 0.25f else 0.05f }
        CognitiveReasoningEngine.recordOneShotCorrection(
            context = null,
            clip64 = protoVec,
            correctedTrunk = CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION,
            correctedBranch = "美術館畫作"
        )
        val ev = CognitiveReasoningEngine.SensoryEvidence(
            clipTopConf = 0.35f,
            clip64 = protoVec,
            labels = listOf("wall")
        )
        val verdict = CognitiveReasoningEngine.adjudicateClip(ev)
        assertEquals(CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION, verdict.primaryTrunk)
        assertTrue(verdict.cognitiveReason.contains("1-Shot"))
        CognitiveReasoningEngine.clearMemoryForTest()
    }
}
