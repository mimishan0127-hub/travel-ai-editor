package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.SubjectType
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v18.0 Director Feasibility Radar (導演級素材承載力四色雷達):
 * Real-time (<1ms) pure-Kotlin capacity engine that evaluates EVERY duration chip (15s..5m)
 * dynamically against the user's current Scenery/People ratio, Narrative Order (0/50/100),
 * Pacing Density, and Music Duration!
 */
object DirectorFeasibilityEngine {

    enum class SupplyLight(val labelZh: String, val icon: String, val colorHex: Long) {
        GREEN("充裕神作區", "🟢", 0xFF10B981),
        YELLOW("剛好平衡區", "🟡", 0xFFF59E0B),
        ORANGE("吃緊需備援", "🟠", 0xFFF97316),
        RED("素材不足", "🔴", 0xFFEF4444)
    }

    data class SupplyInventory(
        val cleanSceneryHeroSec: Float,
        val cleanPeopleHeroSec: Float,
        val remineScenerySec: Float,
        val reminePeopleSec: Float,
        val uniqueSceneryVids: Int,
        val uniquePeopleVids: Int,
        val musicDurSec: Float
    ) {
        val totalHeroSec: Float get() = cleanSceneryHeroSec + cleanPeopleHeroSec
        val totalWithRemineSec: Float get() = totalHeroSec + remineScenerySec + reminePeopleSec
    }

    data class DurationFeasibility(
        val targetSec: Int,
        val light: SupplyLight,
        val supplyRatio: Float,
        val estScoreRange: String,
        val headlineZh: String,
        val detailZh: String,
        val canOneTapFix: Boolean,
        val fixLabelZh: String = "",
        val suggestedDurSec: Int = targetSec,
        val suggestedPeopleBias: Float = 0.5f,
        val suggestedOrderBias: Float = 0.5f,
        val inventory: SupplyInventory
    )

    data class GoldenPlanCard(
        val title: String,
        val subtitle: String,
        val light: SupplyLight,
        val targetSec: Int,
        val peopleBias: Float,
        val orderBias: Float
    )

    fun computeInventory(selects: List<SelectClip>, musicItem: MusicItem?): SupplyInventory {
        val usable = selects.filter {
            !it.excluded && it.subjectType != SubjectType.NO_SUBJECT_DEFECT &&
                !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                !it.isAwkwardExpr && !it.faceExpressionLabel.contains("閉眼")
        }
        val byVid = usable.groupBy { it.videoId }
        var scHero = 0f; var pplHero = 0f
        var scRemine = 0f; var pplRemine = 0f
        var scVids = 0; var pplVids = 0

        byVid.values.forEach { slices ->
            val best = slices.maxByOrNull { it.highlightScore * 0.6f + it.aestheticScore * 0.4f } ?: return@forEach
            val isP = best.isTruePersonShot()
            val isTransit = ChapterStoryPlanner.isTransitBroll(best)
            val safeSpan = (best.stableOutSec - best.stableInSec).coerceIn(1.5f, if (isTransit) 2.1f else 5.2f)
            if (isP) {
                pplVids++
                pplHero += safeSpan
                // Long takes (>=10s) can cleanly yield a non-overlapping secondary slice
                if (best.sourceDurationSec >= 10f && !isTransit) {
                    pplRemine += min(4.2f, (best.sourceDurationSec - safeSpan) * 0.45f).coerceAtLeast(0f)
                }
            } else {
                scVids++
                scHero += safeSpan
                if (best.sourceDurationSec >= 10f && !isTransit) {
                    scRemine += min(5.0f, (best.sourceDurationSec - safeSpan) * 0.50f).coerceAtLeast(0f)
                }
            }
        }
        return SupplyInventory(
            cleanSceneryHeroSec = scHero,
            cleanPeopleHeroSec = pplHero,
            remineScenerySec = scRemine,
            reminePeopleSec = pplRemine,
            uniqueSceneryVids = scVids,
            uniquePeopleVids = pplVids,
            musicDurSec = musicItem?.durationSec ?: 0f
        )
    }

    fun evaluateDuration(
        selects: List<SelectClip>,
        targetSec: Int,
        peopleFocusBias: Float,
        highlightOrderBias: Float,
        pacingDensity: PacingDensity = PacingDensity.BALANCED,
        musicItem: MusicItem? = null,
        precomputedInv: SupplyInventory? = null
    ): DurationFeasibility {
        val inv = precomputedInv ?: computeInventory(selects, musicItem)
        val t = targetSec.toFloat().coerceAtLeast(10f)
        val pplFrac = peopleFocusBias.coerceIn(0f, 1f)
        val scFrac = 1f - pplFrac

        val reqSc = t * scFrac
        val reqPpl = t * pplFrac

        // Dual bottleneck ratio: Hero-only ratio (for Green/Yellow) & Total+Remine ratio (for Orange/Red)
        val scHeroRatio = if (reqSc <= 1f) 2.0f else inv.cleanSceneryHeroSec / reqSc
        val pplHeroRatio = if (reqPpl <= 1f) 2.0f else inv.cleanPeopleHeroSec / reqPpl
        val minHeroRatio = min(scHeroRatio, pplHeroRatio)

        val scTotalRatio = if (reqSc <= 1f) 2.0f else (inv.cleanSceneryHeroSec + inv.remineScenerySec) / reqSc
        val pplTotalRatio = if (reqPpl <= 1f) 2.0f else (inv.cleanPeopleHeroSec + inv.reminePeopleSec) / reqPpl
        val minTotalRatio = min(scTotalRatio, pplTotalRatio)

        // Strict chrono (0) requires ~15% extra cushion to avoid small-chapter repeats
        val chronoFactor = if (highlightOrderBias <= 0.25f && targetSec >= 120) 0.86f else 1.0f
        val pacingFactor = when (pacingDensity) {
            PacingDensity.MUSIC_DRIVEN -> 0.88f
            PacingDensity.DYNAMIC -> 0.94f
            else -> 1.0f
        }
        val effHeroRatio = minHeroRatio * chronoFactor * pacingFactor
        val effTotalRatio = minTotalRatio * chronoFactor * pacingFactor

        val bottleneckSide = when {
            scTotalRatio < pplTotalRatio - 0.15f && reqSc > 2f -> "純風景"
            pplTotalRatio < scTotalRatio - 0.15f && reqPpl > 2f -> "乾淨人物"
            else -> "整體素材"
        }

        val light = when {
            inv.totalHeroSec < 5f -> SupplyLight.RED
            effHeroRatio >= 1.22f -> SupplyLight.GREEN
            effHeroRatio >= 0.90f || (effTotalRatio >= 1.10f && effHeroRatio >= 0.72f) -> SupplyLight.YELLOW
            effTotalRatio >= 0.72f -> SupplyLight.ORANGE
            else -> SupplyLight.RED
        }

        val musicShortNote = if (inv.musicDurSec > 5f && inv.musicDurSec < t - 5f) {
            " · 🎵配樂僅 ${inv.musicDurSec.toInt()}s"
        } else ""

        val estScore = when (light) {
            SupplyLight.GREEN -> "預估 90–95+ 分 · 零重複"
            SupplyLight.YELLOW -> "預估 83–92 分 · 極低重複"
            SupplyLight.ORANGE -> "預估 72–85 分 · 需啟用備援"
            SupplyLight.RED -> "預估 <70 分 · 會少秒或重複"
        }

        // Compute smart 1-tap recommendation when ORANGE or RED
        val balancedPeopleBias = if (inv.totalHeroSec > 1f) {
            val rawStep = ((inv.cleanPeopleHeroSec / inv.totalHeroSec) * 10f).roundToInt()
            val clamped = when {
                inv.cleanPeopleHeroSec <= 0.5f -> 0
                inv.cleanSceneryHeroSec <= 0.5f -> 10
                else -> rawStep.coerceIn(1, 9)
            }
            clamped / 10f
        } else 0.5f
        val bestOrder = if (targetSec >= 120 && highlightOrderBias < 0.5f) 0.5f else highlightOrderBias
        val safeMaxDur = listOf(15, 30, 60, 90, 120, 180, 240, 300)
            .lastOrNull { cand -> inv.totalWithRemineSec * 0.92f >= cand } ?: 30

        val headline = when (light) {
            SupplyLight.GREEN -> "🟢 ${formatDur(targetSec)} 素材充裕（$estScore）$musicShortNote"
            SupplyLight.YELLOW -> "🟡 ${formatDur(targetSec)} 素材剛好（$estScore）$musicShortNote"
            SupplyLight.ORANGE -> "🟠 ${formatDur(targetSec)}「$bottleneckSide」吃緊（$estScore）$musicShortNote"
            SupplyLight.RED -> "🔴 ${formatDur(targetSec)}「$bottleneckSide」物理不足（$estScore）$musicShortNote"
        }

        val detail = "🏔️純風景 ${inv.cleanSceneryHeroSec.toInt()}s(${inv.uniqueSceneryVids}支) · 🥰人物 ${inv.cleanPeopleHeroSec.toInt()}s(${inv.uniquePeopleVids}支) · 🎞️可再挖 +${(inv.remineScenerySec + inv.reminePeopleSec).toInt()}s"

        val canFix = light == SupplyLight.ORANGE || light == SupplyLight.RED
        val fixLabel = when {
            light == SupplyLight.RED && safeMaxDur < targetSec ->
                "✨ 一鍵改選 ${formatDur(safeMaxDur)}（最佳黃金區）"
            bottleneckSide != "整體素材" ->
                "✨ 一鍵調至安全配比（風景${((1f - balancedPeopleBias) * 100).toInt()}%·智慧順敘）"
            else ->
                "✨ 一鍵切至 50 智慧順敘"
        }

        return DurationFeasibility(
            targetSec = targetSec,
            light = light,
            supplyRatio = effTotalRatio,
            estScoreRange = estScore,
            headlineZh = headline,
            detailZh = detail,
            canOneTapFix = canFix,
            fixLabelZh = fixLabel,
            suggestedDurSec = if (light == SupplyLight.RED && safeMaxDur < targetSec) safeMaxDur else targetSec,
            suggestedPeopleBias = balancedPeopleBias,
            suggestedOrderBias = bestOrder,
            inventory = inv
        )
    }

    fun evaluateAllDurations(
        selects: List<SelectClip>,
        durations: List<Int>,
        peopleFocusBias: Float,
        highlightOrderBias: Float,
        pacingDensity: PacingDensity = PacingDensity.BALANCED,
        musicItem: MusicItem? = null
    ): Map<Int, DurationFeasibility> {
        val sharedInv = computeInventory(selects, musicItem)
        return durations.associateWith { d ->
            evaluateDuration(selects, d, peopleFocusBias, highlightOrderBias, pacingDensity, musicItem, precomputedInv = sharedInv)
        }
    }

    fun recommendThreeGoldenPlans(selects: List<SelectClip>, musicItem: MusicItem?): List<GoldenPlanCard> {
        val inv = computeInventory(selects, musicItem)
        val natPpl = if (inv.totalHeroSec > 1f) {
            val rawStep = ((inv.cleanPeopleHeroSec / inv.totalHeroSec) * 10f).roundToInt()
            when {
                inv.cleanPeopleHeroSec <= 0.5f -> 0f
                inv.cleanSceneryHeroSec <= 0.5f -> 1f
                else -> rawStep.coerceIn(1, 9) / 10f
            }
        } else 0.5f
        val shortDur = if (inv.totalHeroSec >= 40f) 30 else 15
        val medDur = when {
            inv.totalHeroSec >= 115f -> 120
            inv.totalHeroSec >= 60f -> 60
            shortDur < 30 -> 30
            else -> 45
        }
        val longDur = when {
            inv.totalWithRemineSec >= 175f -> 180
            inv.totalWithRemineSec >= 115f && medDur < 120 -> 120
            medDur < 60 -> 60
            medDur < 90 -> 90
            else -> 180
        }
        val shortEval = evaluateDuration(selects, shortDur, natPpl, 1.0f, PacingDensity.BALANCED, musicItem, precomputedInv = inv)
        val medEval = evaluateDuration(selects, medDur, natPpl, 0.5f, PacingDensity.BALANCED, musicItem, precomputedInv = inv)
        val longEval = evaluateDuration(selects, longDur, natPpl, 0.5f, PacingDensity.BALANCED, musicItem, precomputedInv = inv)
        return listOf(
            GoldenPlanCard("${shortEval.light.icon} ${formatDur(shortDur)} 精華爆款", "100% 一軍神畫面・${shortEval.light.labelZh}", shortEval.light, shortDur, natPpl, 1.0f),
            GoldenPlanCard("${medEval.light.icon} ${formatDur(medDur)} 完整故事", "智慧順敘・風景${((1f - natPpl) * 100).toInt()}%", medEval.light, medDur, natPpl, 0.5f),
            GoldenPlanCard("${longEval.light.icon} ${formatDur(longDur)} 深度長片", "${longEval.light.labelZh}・智慧順敘", longEval.light, longDur, natPpl, 0.5f)
        )
    }

    private fun formatDur(sec: Int): String = when {
        sec < 60 -> "${sec}秒"
        sec % 60 == 0 -> "${sec / 60}分"
        else -> "${sec}s"
    }
}
