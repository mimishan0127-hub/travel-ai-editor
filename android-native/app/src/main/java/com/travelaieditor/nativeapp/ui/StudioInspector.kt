package com.travelaieditor.nativeapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.TransitionStrategy
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DirectorAndMusicPanel(
    state: StudioUiState,
    vm: StudioViewModel,
    onPickMusic: () -> Unit = {}
) {
    val doc = state.timeline
    val music = doc.musicPlan.musicItem
    var showMusicDrawer by remember { mutableStateOf(music != null && doc.clips.isEmpty()) }
    var showDirectorDrawer by remember { mutableStateOf(doc.clips.isEmpty()) }
    var showAdvancedDirector by remember { mutableStateOf(false) }

    val directorExpanded = showDirectorDrawer || doc.clips.isEmpty() || state.isReviewingDirector
    val durStr = if (doc.targetDurationSec >= 60 && doc.targetDurationSec % 60 == 0) "${doc.targetDurationSec / 60}分" else "${doc.targetDurationSec}s"
    val arStr = if (doc.aspectRatio == AspectRatioMode.PORTRAIT_9_16) "9:16" else "16:9"
    val musicPillLabel = if (music != null) "🎵 ${music.bpm.toInt()} BPM" else "🎵 選配樂"
    val directorPillLabel = "🤖 ${doc.theme.label.take(4)} · $arStr · $durStr"

    // v11.0 Ultra-Clean Compact 2-Pill Drawer Bar (replaces 2 tall stacked cards so Timeline stays front-and-center!)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StudioPill(
            label = if (showMusicDrawer) "$musicPillLabel ▲" else "$musicPillLabel ▼",
            selected = showMusicDrawer,
            onClick = {
                if (music == null && state.musicList.isEmpty()) onPickMusic()
                else {
                    showMusicDrawer = !showMusicDrawer
                    if (showMusicDrawer) showDirectorDrawer = false
                }
            },
            accentColor = TealAccent,
            modifier = Modifier.weight(1f)
        )
        StudioPill(
            label = if (directorExpanded) "$directorPillLabel ▲" else "$directorPillLabel ▼",
            selected = directorExpanded,
            onClick = {
                showDirectorDrawer = !showDirectorDrawer
                if (showDirectorDrawer) showMusicDrawer = false
            },
            accentColor = BlueAccent,
            modifier = Modifier.weight(1.35f)
        )
    }

    if (showMusicDrawer) {
        StudioCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgElev)
                    .border(
                        1.dp,
                        if (doc.muteAllOriginalAudio) DangerRed else BorderCol,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (doc.muteAllOriginalAudio) "🔇 純配樂（原音已關）" else "🔊 保留原片人聲／環境音",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (doc.muteAllOriginalAudio) Color(0xFFFCA5A5) else TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = if (doc.muteAllOriginalAudio) "已靜音" else "關原音",
                    selected = doc.muteAllOriginalAudio,
                    onClick = { vm.updateTimeline { it.copy(muteAllOriginalAudio = !it.muteAllOriginalAudio) } },
                    accentColor = DangerRed
                )
            }
            MusicFineTunePanel(state = state, vm = vm, onPickMusic = onPickMusic)
        }
    }

    if (directorExpanded) {
        StudioCard {
            AiDirectorSection(
                state = state,
                vm = vm,
                showAdvancedDirector = showAdvancedDirector,
                onToggleAdvanced = { showAdvancedDirector = !showAdvancedDirector }
            )
        }
    }
}

@Composable
fun ColorAndTextPanel(
    state: StudioUiState,
    vm: StudioViewModel
) {
    val doc = state.timeline
    var subTab by remember { mutableIntStateOf(0) } // 0: 20 LUTs, 1: Overlays, 2: Subtitles

    StudioCard {
        StudioSegmentedTabs(
            tabs = listOf("🎨 20 種濾鏡", "✨ 字卡 (${doc.overlays.size})", "💬 字幕標題"),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        when (subTab) {
            0 -> LutGallerySection(state = state, vm = vm)
            1 -> ReelsOverlaysPanel(state = state, vm = vm)
            2 -> SubtitlesTitlePanel(state = state, vm = vm)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiDirectorSection(
    state: StudioUiState,
    vm: StudioViewModel,
    showAdvancedDirector: Boolean,
    onToggleAdvanced: () -> Unit
) {
    val doc = state.timeline
                // Core AI Director Controls (Cleaned: removed redundant CoreEmotion & Daily Filter!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("影片題材公式", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                    if (state.selects.isNotEmpty()) {
                        StudioPill(
                            label = "🤖 AI 依素材自動配參",
                            selected = false,
                            onClick = { vm.autoAdaptProjectFromFootage() },
                            accentColor = TealAccent
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ContentTheme.entries.forEach { th ->
                        StudioPill(
                            label = th.label,
                            selected = doc.theme == th,
                            onClick = { vm.applyThemeRecipe(th) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectRatioMode.entries.forEach { ar ->
                        StudioPill(
                            label = ar.label,
                            selected = doc.aspectRatio == ar,
                            onClick = { vm.updateTimeline { it.copy(aspectRatio = ar) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                var showCustomDur by remember { mutableStateOf(doc.targetDurationSec > 300) }
                var showRadarDetails by remember { mutableStateOf(false) }
                val durationPresets = remember { listOf(15, 30, 45, 60, 90, 120, 180, 240, 300) }
                val musicItem = doc.musicPlan.musicItem
                val feasibilityMap = remember(
                    state.selects,
                    doc.targetDurationSec,
                    doc.peopleFocusBias,
                    doc.highlightOrderBias,
                    doc.pacingDensity,
                    musicItem?.id,
                    musicItem?.durationSec
                ) {
                    if (state.selects.isEmpty()) emptyMap()
                    else DirectorFeasibilityEngine.evaluateAllDurations(
                        selects = state.selects,
                        durations = (durationPresets + doc.targetDurationSec).distinct(),
                        peopleFocusBias = doc.peopleFocusBias,
                        highlightOrderBias = doc.highlightOrderBias,
                        pacingDensity = doc.pacingDensity,
                        musicItem = musicItem
                    )
                }
                val currentFeas = feasibilityMap[doc.targetDurationSec]
                val goldenPlans = remember(state.selects, musicItem?.id, musicItem?.durationSec) {
                    if (state.selects.isEmpty()) emptyList()
                    else DirectorFeasibilityEngine.recommendThreeGoldenPlans(
                        selects = state.selects,
                        musicItem = musicItem
                    )
                }

                fun supplyColor(light: DirectorFeasibilityEngine.SupplyLight): Color = Color(light.colorHex)

                val durDisplay = if (doc.targetDurationSec >= 60) {
                    val m = doc.targetDurationSec / 60
                    val s = doc.targetDurationSec % 60
                    if (s == 0) "${m} 分鐘（${doc.targetDurationSec} 秒）" else "${m} 分 ${s} 秒"
                } else "${doc.targetDurationSec} 秒"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("期望成片時長：$durDisplay", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                    if (currentFeas != null) {
                        Text(
                            "${currentFeas.light.icon} ${currentFeas.light.labelZh}・預估 ${currentFeas.estScoreRange}",
                            fontSize = 11.sp,
                            color = supplyColor(currentFeas.light),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    durationPresets.forEach { sec ->
                        val baseLbl = if (sec >= 60 && sec % 60 == 0) "${sec / 60}分" else "${sec}s"
                        val feas = feasibilityMap[sec]
                        val lbl = if (feas != null) "${feas.light.icon} $baseLbl" else baseLbl
                        val pillAccent = feas?.let { supplyColor(it.light) } ?: BlueAccent
                        StudioPill(
                            label = lbl,
                            selected = !showCustomDur && doc.targetDurationSec == sec,
                            onClick = {
                                showCustomDur = false
                                vm.updateTimeline { it.copy(targetDurationSec = sec) }
                            },
                            accentColor = pillAccent
                        )
                    }
                    StudioPill(
                        label = if (doc.targetDurationSec > 300) "⚙️ 自訂(${doc.targetDurationSec / 60}分)" else "⚙️ 自訂長片",
                        selected = showCustomDur || doc.targetDurationSec > 300,
                        onClick = { showCustomDur = !showCustomDur },
                        accentColor = AmberAccent
                    )
                }

                // v18.0 Director Feasibility Radar: Live 4-Color Wood-Barrel Supply Diagnostic + 1-Tap Fix + 3 Golden Plans
                if (currentFeas != null) {
                    val radarCol = supplyColor(currentFeas.light)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(radarCol.copy(alpha = 0.08f))
                            .border(1.dp, radarCol.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                            .clickable { showRadarDetails = !showRadarDetails }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${currentFeas.light.icon} ${currentFeas.headlineZh}",
                                fontSize = 11.sp,
                                color = radarCol,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (showRadarDetails) "收合明細 ▲" else "庫存明細 ▼",
                                fontSize = 10.sp,
                                color = MutedText
                            )
                        }
                        Text(
                            currentFeas.detailZh,
                            fontSize = 10.sp,
                            color = TextPrimary.copy(alpha = 0.88f),
                            lineHeight = 14.sp
                        )
                        if (currentFeas.canOneTapFix) {
                            StudioPill(
                                label = currentFeas.fixLabelZh.ifBlank { "✨ 一鍵套用安全配比" },
                                selected = false,
                                onClick = {
                                    vm.updateTimeline { cur ->
                                        cur.copy(
                                            targetDurationSec = currentFeas.suggestedDurSec,
                                            peopleFocusBias = currentFeas.suggestedPeopleBias,
                                            highlightOrderBias = currentFeas.suggestedOrderBias
                                        )
                                    }
                                },
                                accentColor = TealAccent
                            )
                        }
                        if (showRadarDetails) {
                            val inv = currentFeas.inventory
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("🏔️風景 ${inv.cleanSceneryHeroSec.roundToInt()}s (${inv.uniqueSceneryVids}支)", fontSize = 10.sp, color = TealAccent)
                                Text("🥰人物 ${inv.cleanPeopleHeroSec.roundToInt()}s (${inv.uniquePeopleVids}支)", fontSize = 10.sp, color = AmberAccent)
                                Text("🎞️含次精華 ${inv.totalWithRemineSec.roundToInt()}s", fontSize = 10.sp, color = BlueAccent)
                            }
                            if (goldenPlans.isNotEmpty()) {
                                Text("🏆 AI 依目前素材庫存推薦 3 套黃金方案（點擊套用）", fontSize = 10.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    goldenPlans.forEach { plan ->
                                        StudioPill(
                                            label = "${plan.title}（${plan.subtitle}）",
                                            selected = doc.targetDurationSec == plan.targetSec &&
                                                abs(doc.peopleFocusBias - plan.peopleBias) < 0.06f &&
                                                abs(doc.highlightOrderBias - plan.orderBias) < 0.1f,
                                            onClick = {
                                                showCustomDur = false
                                                vm.updateTimeline { cur ->
                                                    cur.copy(
                                                        targetDurationSec = plan.targetSec,
                                                        peopleFocusBias = plan.peopleBias,
                                                        highlightOrderBias = plan.orderBias
                                                    )
                                                }
                                            },
                                            accentColor = supplyColor(plan.light)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (showCustomDur) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(1.dp, AmberAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("🎬 自訂長片時長（15 秒 – 20 分鐘）", fontSize = 11.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                            Text(durDisplay, fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = doc.targetDurationSec.toFloat().coerceIn(15f, 1200f),
                            onValueChange = { v ->
                                val rounded = ((v / 5f).roundToInt() * 5).coerceIn(15, 1200)
                                vm.updateTimeline { it.copy(targetDurationSec = rounded) }
                            },
                            valueRange = 15f..1200f,
                            colors = SliderDefaults.colors(thumbColor = AmberAccent, activeTrackColor = AmberAccent)
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(360 to "6分", 480 to "8分", 600 to "10分大片", 900 to "15分紀錄", 1200 to "20分").forEach { (sec, lbl) ->
                                StudioPill(
                                    label = lbl,
                                    selected = doc.targetDurationSec == sec,
                                    onClick = { vm.updateTimeline { it.copy(targetDurationSec = sec) } },
                                    accentColor = AmberAccent
                                )
                            }
                        }
                    }
                }

                Text("🎵 音樂節奏密度", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PacingDensity.entries.forEach { pd ->
                        StudioPill(
                            label = "${pd.label}(${pd.beatsPerCut}拍)",
                            selected = doc.pacingDensity == pd,
                            onClick = { vm.updateTimeline { it.copy(pacingDensity = pd) } },
                            accentColor = BlueAccent
                        )
                    }
                }

                Text("🥁 聽歌卡點模式", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BeatCutMode.entries.forEach { bm ->
                        StudioPill(
                            label = bm.label,
                            selected = doc.beatCutMode == bm,
                            onClick = { vm.updateTimeline { it.copy(beatCutMode = bm) } },
                            accentColor = if (bm == BeatCutMode.RAPID_BURST || bm == BeatCutMode.DYNAMIC_STUTTER) AmberAccent else TealAccent
                        )
                    }
                }

                // v23.1 Quick Duration Switcher (30s / 60s / 90s / 120s) — 4-Column Symmetrical Bar!
                Text("⏱️ 快速目標片長（快取秒切）", fontSize = 11.5.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(30 to "30s", 60 to "60s", 90 to "90s", 120 to "2分").forEach { (sec, lbl) ->
                        StudioPill(
                            label = lbl,
                            selected = doc.targetDurationSec == sec,
                            onClick = { vm.updateTimeline { it.copy(targetDurationSec = sec) } },
                            accentColor = TealAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // v23.1 Equal-Width Auto-Remix + 20ms Re-Analyze Bar (Zero Text Truncation!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StudioPill(
                        label = if (doc.autoRemixMusicEnabled) "🎛️ Auto-Remix 已開" else "🎛️ Auto-Remix 剪接",
                        selected = doc.autoRemixMusicEnabled,
                        onClick = { vm.toggleAutoRemixMusic(!doc.autoRemixMusicEnabled) },
                        accentColor = TealAccent,
                        modifier = Modifier.weight(1f)
                    )
                    if (doc.musicPlan.musicItem != null) {
                        StudioPill(
                            label = "🔄 20ms 重算對拍",
                            selected = false,
                            onClick = { vm.reanalyzeMusicV7() },
                            accentColor = AmberAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Collapsible Advanced Director Drawer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgElev)
                        .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                        .clickable { onToggleAdvanced() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "⚙️ 進階導演設定（開場敘事 / 轉場策略 / 天平微調）",
                        fontSize = 12.sp,
                        color = TealAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(if (showAdvancedDirector) "▲" else "▼", fontSize = 11.sp, color = MutedText)
                }

                if (showAdvancedDirector) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(BgElev)
                            .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("敘事骨架（與上方 5 大題材自由混搭）", fontSize = 11.sp, color = MutedText)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                HookStyle.CHRONOLOGICAL to "📖 自然順敘（分站故事）",
                                HookStyle.VISUAL to "🔥 倒敘破題＋順敘",
                                HookStyle.MONTAGE_TEASER to "⚡ 高光氛圍 MV 流"
                            ).forEach { (hk, lbl) ->
                                StudioPill(
                                    label = lbl,
                                    selected = doc.hookStyle == hk,
                                    onClick = { vm.updateTimeline { it.copy(hookStyle = hk) } }
                                )
                            }
                        }

                        Text("音樂轉場策略（硬切 / 重拍雙鏡 / 全程柔化）", fontSize = 11.sp, color = MutedText)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TransitionStrategy.entries.forEach { ts ->
                                StudioPill(
                                    label = ts.label,
                                    selected = doc.transitionStrategy == ts,
                                    onClick = { vm.updateTimeline { it.copy(transitionStrategy = ts) } }
                                )
                            }
                        }

                        // v23.1 Symmetrical 2-Column Pro Toggle Grid (100% options preserved, zero messy wrapping!)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(
                                    label = if (doc.cinemaBookendsEnabled) "✓ 片頭尾淡出入" else "片頭尾淡出入",
                                    selected = doc.cinemaBookendsEnabled,
                                    onClick = { vm.updateTimeline { it.copy(cinemaBookendsEnabled = !it.cinemaBookendsEnabled) } },
                                    accentColor = TealAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StudioPill(
                                    label = if (doc.autoColorMatchEnabled) "✓ 跨鏡對色" else "跨鏡對色",
                                    selected = doc.autoColorMatchEnabled,
                                    onClick = { vm.updateTimeline { it.copy(autoColorMatchEnabled = !it.autoColorMatchEnabled) } },
                                    accentColor = TealAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(
                                    label = if (doc.jCutEnabled) "✓ J-Cut 音畫交錯" else "J-Cut 音畫交錯",
                                    selected = doc.jCutEnabled,
                                    onClick = { vm.updateTimeline { it.copy(jCutEnabled = !it.jCutEnabled) } },
                                    accentColor = BlueAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StudioPill(
                                    label = if (doc.threeSecShieldEnabled) "✓ 前3秒護盾" else "前3秒護盾",
                                    selected = doc.threeSecShieldEnabled,
                                    onClick = { vm.updateTimeline { it.copy(threeSecShieldEnabled = !it.threeSecShieldEnabled) } },
                                    accentColor = TealAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(
                                    label = if (doc.autoDynamicPacing) "✓ 副歌動態加速" else "副歌動態加速",
                                    selected = doc.autoDynamicPacing,
                                    onClick = { vm.updateTimeline { it.copy(autoDynamicPacing = !it.autoDynamicPacing) } },
                                    accentColor = BlueAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StudioPill(
                                    label = if (doc.speedRampEnabled) "✓ 曲線變速" else "曲線變速",
                                    selected = doc.speedRampEnabled,
                                    onClick = { vm.updateTimeline { it.copy(speedRampEnabled = !it.speedRampEnabled) } },
                                    accentColor = AmberAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(
                                    label = if (doc.kenBurnsEnabled) "✓ 電影微推進" else "電影微推進",
                                    selected = doc.kenBurnsEnabled,
                                    onClick = { vm.updateTimeline { it.copy(kenBurnsEnabled = !it.kenBurnsEnabled) } },
                                    accentColor = TealAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }

                        // v18.0 Simplified Precision Director Controls:
                        // 1. Scenery/People Slider with crisp 10% discrete snapping (0 / 10 / 20 / ... / 100%)
                        val videoClipsOnly = doc.clips.filter { it.clipKind == com.travelaieditor.nativeapp.model.ClipKind.VIDEO }
                        val actualPeoplePct = if (videoClipsOnly.isNotEmpty()) {
                            val totalDur = videoClipsOnly.sumOf { it.playDurationSec.coerceAtLeast(0.1f).toDouble() }.toFloat().coerceAtLeast(0.1f)
                            val peopleDur = videoClipsOnly.filter { it.isTruePersonShot() }.sumOf { it.playDurationSec.coerceAtLeast(0.1f).toDouble() }.toFloat()
                            ((peopleDur / totalDur) * 100f).roundToInt()
                        } else (doc.peopleFocusBias * 100).roundToInt()
                        val snappedPeoplePct = ((doc.peopleFocusBias * 10f).roundToInt() * 10).coerceIn(0, 100)
                        val snappedSceneryPct = 100 - snappedPeoplePct
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("🏔️ 風景 $snappedSceneryPct%", fontSize = 10.sp, color = MutedText)
                            Text("目標人物 $snappedPeoplePct% · 實測 $actualPeoplePct%", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                            Text("🥰 人物 $snappedPeoplePct%", fontSize = 10.sp, color = MutedText)
                        }
                        Slider(
                            value = snappedPeoplePct / 100f,
                            onValueChange = { v ->
                                val snapped = ((v * 10f).roundToInt() / 10f).coerceIn(0f, 1f)
                                vm.updateTimeline { it.copy(peopleFocusBias = snapped) }
                            },
                            valueRange = 0f..1f,
                            steps = 9,
                            colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                        )
                        // 2. Narrative Order simplified to 3 crisp, unmistakable modes: 0 / 50 / 100
                        val activeOrderTier = when {
                            doc.highlightOrderBias <= 0.25f -> 0
                            doc.highlightOrderBias >= 0.75f -> 100
                            else -> 50
                        }
                        val activeOrderDesc = when (activeOrderTier) {
                            0 -> "0 嚴格順敘（100% 依拍攝時間先後，絕不亂跳站）"
                            100 -> "100 極致高光（打破時間序，按音樂節奏與畫面張力組 MV）"
                            else -> "50 智慧順敘（按日分站順敘，同日鄰站彈性穿插）"
                        }
                        Text("📖 敘事模式：$activeOrderDesc", fontSize = 10.sp, color = BlueAccent, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple(0, 0.0f, "嚴格順敘"),
                                Triple(50, 0.50f, "智慧順敘"),
                                Triple(100, 1.0f, "極致高光")
                            ).forEach { (tier, biasVal, lbl) ->
                                StudioPill(
                                    label = lbl,
                                    selected = activeOrderTier == tier,
                                    onClick = { vm.updateTimeline { it.copy(highlightOrderBias = biasVal) } },
                                    accentColor = BlueAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // v17.0 Deduplicated Action Bar: single clean floating dock at bottom handles AI 審片 / 變奏 / 預覽!
                if (state.isReviewingDirector) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0C1824))
                            .border(
                                1.dp,
                                if (state.reviewLoopedBack) AmberAccent else TealAccent,
                                RoundedCornerShape(12.dp)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.reviewTitle.ifBlank { "6階段自主審片中..." },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (state.reviewLoopedBack) AmberAccent else TealAccent
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                StudioBadge(text = "第 ${state.reviewRound}/20 輪", color = BlueAccent)
                                StudioPill(label = "⏹ 中止", selected = false, onClick = { vm.cancelAiDirector() }, accentColor = DangerRed)
                            }
                        }
                        Text(state.reviewDetail, fontSize = 11.sp, color = MutedText)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            for (stIdx in 1..6) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(
                                            when {
                                                stIdx < state.reviewStage -> TealAccent
                                                stIdx == state.reviewStage -> if (state.reviewLoopedBack) AmberAccent else BlueAccent
                                                else -> BgElev
                                            }
                                        )
                                )
                            }
                        }
                    }
                }
}

@Composable
private fun LutGallerySection(
    state: StudioUiState,
    vm: StudioViewModel
) {
    val doc = state.timeline
    val activeClip = doc.clips.getOrNull(state.selectedClipIdx) ?: doc.clips.firstOrNull()
    var lutCategory by remember { mutableStateOf("全部") }
                // 20 LUTs Studio Panel with real-time thumbnail preview
                val categories = listOf("全部", "日系空氣", "底片復古", "電影質感", "美食探店")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        StudioPill(
                            label = cat,
                            selected = lutCategory == cat,
                            onClick = { lutCategory = cat }
                        )
                    }
                }

                // AI-Vision Recommended LUT Banner (1-tap apply without forcing override!)
                if (doc.clips.isNotEmpty()) {
                    val (recLutId, recReason) = remember(doc.clips, doc.theme) {
                        com.travelaieditor.nativeapp.engine.LocalStoryEngine.recommendBestLut(doc)
                    }
                    val recPreset = StudioCatalogs.lutById(recLutId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF10222E))
                            .border(1.dp, TealAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("✨ AI 依本片畫面推薦：${recPreset.name}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                            Text(recReason, fontSize = 10.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StudioPill(
                            label = if (doc.lutId == recLutId) "✓ 已套用" else "一鍵套用",
                            selected = doc.lutId == recLutId,
                            onClick = { vm.updateTimeline { it.copy(lutId = recLutId) } },
                            accentColor = TealAccent
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "目前套用：${StudioCatalogs.lutById(doc.lutId).name}",
                        fontSize = 12.sp,
                        color = TealAccent,
                        fontWeight = FontWeight.Bold
                    )
                    Text("強度 ${(doc.lutIntensity * 100).toInt()}%", fontSize = 12.sp, color = MutedText)
                }
                Slider(
                    value = doc.lutIntensity,
                    onValueChange = { v -> vm.updateTimeline { it.copy(lutIntensity = v) } },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )

                val visibleLuts = remember(lutCategory) {
                    if (lutCategory == "全部") StudioCatalogs.LUTS
                    else StudioCatalogs.LUTS.filter { it.category == lutCategory }
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.height(270.dp)
                ) {
                    items(visibleLuts) { lut ->
                        val active = doc.lutId == lut.id
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF132C33) else BgElev)
                                .border(
                                    width = if (active) 1.8.dp else 1.dp,
                                    color = if (active) TealAccent else BorderCol,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { vm.updateTimeline { it.copy(lutId = lut.id) } }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .background(Color(0xFF0A0D14))
                            ) {
                                if (activeClip?.thumbnail != null) {
                                    Image(
                                        bitmap = activeClip.thumbnail.asImageBitmap(),
                                        contentDescription = lut.name,
                                        contentScale = ContentScale.Crop,
                                        colorFilter = lutPreviewColorFilter(lut.id, 1f),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.linearGradient(listOf(Color(0xFF1F2937), Color(0xFF0F172A)))
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("🎨", fontSize = 16.sp)
                                    }
                                }
                                if (active) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(TealAccent)
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text("✓", fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color(0xFF051318))
                                    }
                                }
                            }
                            Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                                Text(
                                    lut.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) TealAccent else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(lut.category, fontSize = 9.sp, color = MutedText, maxLines = 1)
                            }
                        }
                    }
                }
}

@Composable
private fun MusicFineTunePanel(
    state: StudioUiState,
    vm: StudioViewModel,
    onPickMusic: () -> Unit = {}
) {
    val context = LocalContext.current
    val doc = state.timeline
    val plan = doc.musicPlan
    val music = plan.musicItem

    if (state.musicList.isEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "尚未匯入配樂音檔（支援 MP3 / M4A / WAV）",
                fontSize = 12.sp,
                color = MutedText,
                modifier = Modifier.weight(1f)
            )
            StudioPill(
                label = "＋ 匯入配樂",
                selected = true,
                onClick = onPickMusic,
                accentColor = TealAccent
            )
        }
        return
    }

    var isAuditioning by remember { mutableStateOf(false) }
    val auditionPlayer = remember { ExoPlayer.Builder(context).build() }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, auditionPlayer) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                isAuditioning = false
                auditionPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            auditionPlayer.release()
        }
    }

    // Song Selector
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("選擇本片配樂", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
        StudioPill(label = "＋ 匯入新歌", selected = false, onClick = onPickMusic, accentColor = BlueAccent)
    }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StudioPill(
            label = "🔇 無配樂",
            selected = music == null,
            onClick = {
                auditionPlayer.pause()
                isAuditioning = false
                vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(musicItem = null, segments = emptyList(), userAnchors = emptyList())) }
            }
        )
        state.musicList.forEach { m ->
            StudioPill(
                label = "🎵 ${m.displayName.take(14)}",
                selected = music?.id == m.id,
                onClick = {
                    auditionPlayer.pause()
                    isAuditioning = false
                    vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(musicItem = m, startOffsetSec = 0f, segments = emptyList(), userAnchors = emptyList())) }
                },
                accentColor = TealAccent
            )
        }
    }

    if (music == null) return

    // Visual Full-Track Span Bar with Highlighted [start -> end], Drop marker & Tappable User Beat Anchors!
    val totalDur = max(1f, music.durationSec)
    val startPct = (plan.startOffsetSec / totalDur).coerceIn(0f, 0.96f)
    val clipSpanSec = max(5f, if (doc.totalPlaySec > 0f) doc.totalPlaySec else doc.targetDurationSec.toFloat())
    val spanPct = (clipSpanSec / totalDur).coerceIn(0.04f, (1f - startPct).coerceAtLeast(0.04f))
    val dropPct = (music.dropSec / totalDur).coerceIn(0.02f, 0.98f)

    fun toggleAnchorAt(sec: Float) {
        val rounded = (sec * 10f).roundToInt() / 10f
        if (rounded < 0.5f || rounded > totalDur - 0.5f) return
        vm.updateTimeline { cur ->
            val existing = cur.musicPlan.userAnchors
            val near = existing.firstOrNull { abs(it - rounded) <= 1.2f }
            val updated = if (near != null) {
                existing.filterNot { it == near }
            } else {
                (existing + rounded).sorted()
            }
            cur.copy(musicPlan = cur.musicPlan.copy(userAnchors = updated))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BgElev)
            .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "截取區段：${formatSec(plan.startOffsetSec)} → ${formatSec((plan.startOffsetSec + clipSpanSec).coerceAtMost(totalDur))}",
                fontSize = 12.sp,
                color = TealAccent,
                fontWeight = FontWeight.Bold
            )
            val cueParts = buildList {
                if (music.moodLabel.isNotBlank()) add(music.moodLabel)
                add("${music.bpm.toInt()} BPM")
                if (music.strongDownbeats.isNotEmpty()) add("${music.strongDownbeats.size}重拍")
                if (music.pauseStutterPoints.isNotEmpty()) add("${music.pauseStutterPoints.size}卡頓")
                if (music.dynamicShiftPoints.isNotEmpty()) add("${music.dynamicShiftPoints.size}大小聲")
                if (music.rapidBursts.isNotEmpty()) add("${music.rapidBursts.size}連擊")
            }.joinToString(" · ")
            StudioBadge(text = cueParts, color = AmberAccent)
        }

        var waveZoom by remember { mutableIntStateOf(1) } // 1x | 2x | 4x scrollable waveform detail!
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("💡 點波形打錨點｜🔵錨點 🟣卡頓 🟢大小聲 🟡重拍 🔴連擊", fontSize = 9.5.sp, color = MutedText, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1, 2, 4).forEach { z ->
                    StudioPill(
                        label = "${z}x",
                        selected = waveZoom == z,
                        onClick = { waveZoom = z },
                        accentColor = BlueAccent
                    )
                }
            }
        }

        // Interactive Tappable Zoomable Waveform (1x = 44 bars, 2x = 88 bars, 4x = 160 bars!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0A0E17))
                .border(1.dp, BorderCol, RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            val barCount = when (waveZoom) {
                2 -> 88
                4 -> 160
                else -> 44
            }
            val curve = music.energyCurve
            val rowMod = if (waveZoom > 1) {
                Modifier.fillMaxHeight().horizontalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxSize()
            }
            Row(
                modifier = rowMod,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                for (b in 0 until barCount) {
                    val frac = b.toFloat() / barCount
                    val barSec = frac * totalDur
                    val barSpan = totalDur / barCount
                    val energy = if (curve.isNotEmpty()) {
                        curve[(frac * curve.lastIndex).toInt().coerceIn(0, curve.lastIndex)]
                    } else {
                        0.35f + 0.45f * kotlin.math.abs(kotlin.math.sin(b * 0.45)).toFloat()
                    }
                    val inWindow = frac >= startPct && frac <= (startPct + spanPct)
                    val isDropBar = abs(frac - dropPct) < (1.1f / barCount)
                    val isUserAnchorBar = plan.userAnchors.any { a -> abs(a - barSec) <= max(0.8f, barSpan * 0.65f) }
                    val isRapidBurstBar = music.rapidBursts.any { rb ->
                        abs(rb.startSec - barSec) <= barSpan * 0.65f
                    }
                    val isStutterBar = music.pauseStutterPoints.any { st ->
                        abs(st - barSec) <= max(0.75f, barSpan * 0.65f)
                    }
                    val isDynamicShiftBar = music.dynamicShiftPoints.any { ds ->
                        abs(ds - barSec) <= max(0.75f, barSpan * 0.65f)
                    }
                    val hasStrongDrum = music.transients.any { tr ->
                        tr.strength >= 0.65f && abs(tr.timeSec - barSec) <= barSpan * 0.55f
                    }
                    val sugMatch = music.startSuggestions.firstOrNull { sg ->
                        abs(sg.startSec - barSec) <= max(0.9f, barSpan * 0.65f)
                    }
                    // v10.0 Unified Cut-Cue Waveform Colors (Red=S-tier Drop/Stutter, Purple=Vocal Surge High-Note, Gold=A-tier Downbeat!)
                    val hasVocalSurge = music.cutCues.any { it.kind == "vocal_surge" && abs(it.timeSec - barSec) <= max(0.65f, barSpan * 0.65f) }
                    val hasSCue = music.cutCues.any { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.S_CLIMAX && it.kind != "vocal_surge" && abs(it.timeSec - barSec) <= max(0.65f, barSpan * 0.65f) }
                    val hasACue = music.cutCues.any { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.A_PHRASE && abs(it.timeSec - barSec) <= barSpan * 0.55f }
                    val barColor = when {
                        isUserAnchorBar -> Color(0xFF38BDF8)
                        sugMatch != null -> Color(sugMatch.colorHex)
                        hasVocalSurge -> Color(0xFFA855F7) // v10.0 Purple: Singer Vocal Surge / Soaring High-Note!
                        hasSCue || isRapidBurstBar -> Color(0xFFFF5C72) // Unified Red/Coral S-tier climax/stutter
                        isStutterBar -> Color(0xFFC084FC)
                        isDynamicShiftBar -> Color(0xFF4ADE80)
                        isDropBar || (inWindow && hasACue) -> AmberAccent // Unified Gold A-tier downbeat/phrase
                        inWindow && hasStrongDrum -> Color(0xFFFDE047)
                        inWindow -> TealAccent
                        else -> Color(0xFF28334A)
                    }
                    Box(
                        modifier = (if (waveZoom > 1) Modifier.width(6.dp) else Modifier.weight(1f))
                            .fillMaxHeight(if (isUserAnchorBar) 1f else energy.coerceIn(0.18f, 0.96f))
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(barColor)
                            .clickable {
                                toggleAnchorAt(barSec)
                                vm.notify("📍 已切換錨點：${formatSec(barSec)}")
                            }
                    )
                }
            }
        }

        if (music.startSuggestions.isNotEmpty()) {
            Text("🎨 AI 智慧推薦起點（點一下套用最佳起迄段落）", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                music.startSuggestions.forEach { sg ->
                    val isNear = abs(plan.startOffsetSec - sg.startSec) <= 1.2f
                    StudioPill(
                        label = "● ${sg.label} ${formatSec(sg.startSec)}→${formatSec(sg.suggestedEndSec)}",
                        selected = isNear,
                        onClick = {
                            vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(startOffsetSec = sg.startSec)) }
                            if (isAuditioning) auditionPlayer.seekTo((sg.startSec * 1000f).toLong())
                            vm.notify("🎵 已切換至「${sg.label}」(${formatSec(sg.startSec)})：${sg.reason}")
                        },
                        accentColor = Color(sg.colorHex)
                    )
                }
            }
        }

        if (plan.userAnchors.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                plan.userAnchors.forEach { aSec ->
                    StudioPill(
                        label = "📍 ${formatSec(aSec)} ✕",
                        selected = true,
                        onClick = { toggleAnchorAt(aSec) },
                        accentColor = Color(0xFF38BDF8)
                    )
                }
                StudioPill(
                    label = "🗑️ 清除錨點",
                    selected = false,
                    onClick = { vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(userAnchors = emptyList())) } },
                    accentColor = DangerRed
                )
            }
        }

        Slider(
            value = plan.startOffsetSec.coerceIn(0f, max(1f, totalDur - 5f)),
            onValueChange = { v ->
                vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(startOffsetSec = v)) }
                if (isAuditioning) {
                    auditionPlayer.seekTo((v * 1000f).toLong())
                }
            },
            valueRange = 0f..max(1f, totalDur - 5f),
            colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
        )

        // Audition, Live Anchor Tagging & Quick-jump buttons
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioPill(
                label = if (isAuditioning) "⏹ 停止試聽" else "▶ 從起點試聽",
                selected = isAuditioning,
                onClick = {
                    if (isAuditioning) {
                        auditionPlayer.pause()
                        isAuditioning = false
                    } else {
                        auditionPlayer.setMediaItem(MediaItem.fromUri(music.uri))
                        auditionPlayer.prepare()
                        auditionPlayer.seekTo((plan.startOffsetSec * 1000f).toLong())
                        auditionPlayer.playWhenReady = true
                        isAuditioning = true
                    }
                },
                accentColor = TealAccent
            )
            StudioPill(
                label = "📍 在此打錨點",
                selected = isAuditioning,
                onClick = {
                    val maxAnchorSec = (totalDur - 0.5f).coerceAtLeast(0.5f)
                    val curSec = if (isAuditioning) {
                        (auditionPlayer.currentPosition / 1000f).coerceIn(0.5f, maxAnchorSec)
                    } else {
                        (plan.startOffsetSec + 4f).coerceIn(0.5f, maxAnchorSec)
                    }
                    toggleAnchorAt(curSec)
                    vm.notify("📍 已在 ${formatSec(curSec)} 標記必切錨點！")
                },
                accentColor = Color(0xFF38BDF8)
            )
            StudioPill(
                label = "↺ 從頭 0:00",
                selected = false,
                onClick = {
                    vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(startOffsetSec = 0f)) }
                    if (isAuditioning) auditionPlayer.seekTo(0L)
                }
            )
            StudioPill(
                label = "🎯 跳至副歌高潮",
                selected = false,
                onClick = {
                    val drop = max(0f, music.dropSec - 2f)
                    vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(startOffsetSec = drop)) }
                    if (isAuditioning) auditionPlayer.seekTo((drop * 1000f).toLong())
                    vm.notify("已跳至副歌高潮（${formatSec(drop)}）")
                }
            )
            StudioPill(
                label = "🧲 對齊配樂重拍",
                selected = false,
                onClick = { vm.snapToMusicBeats() }
            )
            StudioPill(
                label = "🎯 總長對齊樂句收尾",
                selected = false,
                onClick = { vm.snapTargetDurationToPhraseEnd() },
                accentColor = AmberAccent
            )
        }
    }

    // Volume, Fade In, Fade Out, Ducking
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("配樂音量：${(plan.musicGain * 100).toInt()}%", fontSize = 12.sp, color = MutedText)
        StudioPill(
            label = if (plan.duckingEnabled) "✓ 人聲原音避讓" else "人聲原音避讓",
            selected = plan.duckingEnabled,
            onClick = { vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(duckingEnabled = !it.musicPlan.duckingEnabled)) } },
            accentColor = BlueAccent
        )
    }
    Slider(
        value = plan.musicGain,
        onValueChange = { v -> vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(musicGain = v)) } },
        valueRange = 0.1f..1.2f,
        colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
    )

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("淡入：${"%.1f".format(plan.fadeInSec)}s", fontSize = 11.sp, color = MutedText)
            Slider(
                value = plan.fadeInSec,
                onValueChange = { v -> vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(fadeInSec = v)) } },
                valueRange = 0f..3f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )
        }
        Column(Modifier.weight(1f)) {
            Text("淡出：${"%.1f".format(plan.fadeOutSec)}s", fontSize = 11.sp, color = MutedText)
            Slider(
                value = plan.fadeOutSec,
                onValueChange = { v -> vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(fadeOutSec = v)) } },
                valueRange = 0f..5f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )
        }
    }

    // Multi-Segment Chained Music Panel (for 3m..20m+ feature films!)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BgElev)
            .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        val segTotalSec = plan.segments.sumOf { it.playDurationSec.toDouble() }.toFloat()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (plan.segments.isEmpty()) "🔗 音樂接續與長片分段（目前單曲模式）"
                else "🔗 已接續 ${plan.segments.size} 段配樂（總長 ${formatSec(segTotalSec)}）",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = TealAccent
            )
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioPill(
                label = "➕ 接續本曲段落",
                selected = true,
                onClick = {
                    val nextStart = music.startSuggestions.firstOrNull { it.startSec > 8f }?.startSec ?: 0f
                    vm.addMusicSegment(music, startSec = nextStart, endSec = music.durationSec)
                },
                accentColor = TealAccent
            )
            if (state.musicList.size > 1) {
                state.musicList.filter { it.id != music.id }.take(3).forEach { other ->
                    StudioPill(
                        label = "➕ 接續 ${other.displayName.take(8)}",
                        selected = false,
                        onClick = { vm.addMusicSegment(other, startSec = 0f, endSec = other.durationSec) },
                        accentColor = BlueAccent
                    )
                }
            }
            StudioPill(
                label = "✨ 自動延伸覆蓋全片",
                selected = false,
                onClick = { vm.autoExtendMusicToTargetDuration() },
                accentColor = AmberAccent
            )
        }

        if (plan.segments.isNotEmpty()) {
            plan.segments.forEachIndexed { sIdx, seg ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(CardBottom)
                        .border(1.dp, BorderCol, RoundedCornerShape(9.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "#${sIdx + 1} ${seg.displayName.take(14)} · ${formatSec(seg.startSec)}→${formatSec(seg.endSec)} (${seg.playDurationSec.toInt()}s)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (sIdx > 0) {
                                Text("⬆", fontSize = 11.sp, color = TealAccent, modifier = Modifier.clickable { vm.moveMusicSegment(seg.id, -1) })
                            }
                            if (sIdx < plan.segments.lastIndex) {
                                Text("⬇", fontSize = 11.sp, color = TealAccent, modifier = Modifier.clickable { vm.moveMusicSegment(seg.id, +1) })
                            }
                            Text(
                                "✕ 移除",
                                fontSize = 10.sp,
                                color = DangerRed,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { vm.removeMusicSegment(seg.id) }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("起點 ${formatSec(seg.startSec)}", fontSize = 10.sp, color = MutedText)
                            Slider(
                                value = seg.startSec.coerceIn(0f, max(1f, seg.endSec - 3f)),
                                onValueChange = { v ->
                                    vm.updateMusicSegment(seg.id) { it.copy(startSec = v.coerceAtMost(it.endSec - 3f)) }
                                },
                                valueRange = 0f..max(1f, seg.sourceDurationSec - 3f),
                                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text("終點 ${formatSec(seg.endSec)}", fontSize = 10.sp, color = MutedText)
                            Slider(
                                value = seg.endSec.coerceIn(minOf(seg.sourceDurationSec, seg.startSec + 3f), seg.sourceDurationSec),
                                onValueChange = { v ->
                                    vm.updateMusicSegment(seg.id) { it.copy(endSec = v.coerceAtLeast(it.startSec + 3f)) }
                                },
                                valueRange = 3f..max(4f, seg.sourceDurationSec),
                                colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("交叉淡出入：${"%.1f".format(seg.crossfadeSec)}s", fontSize = 10.sp, color = MutedText)
                            Slider(
                                value = seg.crossfadeSec.coerceIn(0f, 3.5f),
                                onValueChange = { v ->
                                    vm.updateMusicSegment(seg.id) { it.copy(crossfadeSec = (v * 10f).roundToInt() / 10f) }
                                },
                                valueRange = 0f..3.5f,
                                colors = SliderDefaults.colors(thumbColor = AmberAccent, activeTrackColor = AmberAccent)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text("本段音量：${(seg.gain * 100).toInt()}%", fontSize = 10.sp, color = MutedText)
                            Slider(
                                value = seg.gain.coerceIn(0.1f, 1.2f),
                                onValueChange = { v ->
                                    vm.updateMusicSegment(seg.id) { it.copy(gain = v) }
                                },
                                valueRange = 0.1f..1.2f,
                                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReelsOverlaysPanel(state: StudioUiState, vm: StudioViewModel) {
    val doc = state.timeline
    val selectedOv = doc.overlays.firstOrNull { it.id == state.selectedOverlayId } ?: doc.overlays.firstOrNull()

    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StudioPill(label = "🎲 本機靈感字卡", selected = true, onClick = { vm.generateLocalCopywriter() }, accentColor = AmberAccent)
        StudioPill(label = "🎬 電影三行標", selected = false, onClick = { vm.applyOverlayPreset("cinema") })
        StudioPill(label = "☕ 探店卡", selected = false, onClick = { vm.applyOverlayPreset("cafe") })
        StudioPill(label = "✍️ 語錄", selected = false, onClick = { vm.applyOverlayPreset("quote") })
        StudioPill(label = "＋ 新增圖層", selected = true, onClick = { vm.addBlankOverlayLayer() }, accentColor = TealAccent)
    }

    if (doc.overlays.isEmpty()) {
        Text("點上方範本或「＋ 新增圖層」，即可在預覽畫面上用手指直接拖曳字卡位置！", fontSize = 12.sp, color = MutedText)
        return
    }

    // Layer List
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        doc.overlays.forEach { ov ->
            val isSel = ov.id == selectedOv?.id
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSel) Color(0xFF172738) else BgElev)
                    .border(1.dp, if (isSel) TealAccent else BorderCol, RoundedCornerShape(10.dp))
                    .clickable { vm.selectOverlay(ov.id) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color(ov.colorHex)))
                    Text(
                        ov.text.replace("\n", " / "),
                        fontSize = 12.sp,
                        color = if (ov.enabled) TextPrimary else MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ov.enabled) "👁️" else "🙈",
                        fontSize = 13.sp,
                        modifier = Modifier.clickable {
                            vm.updateTimeline { cur ->
                                cur.copy(overlays = cur.overlays.map { if (it.id == ov.id) it.copy(enabled = !it.enabled) else it })
                            }
                        }
                    )
                    Text(
                        "✕",
                        fontSize = 13.sp,
                        color = DangerRed,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            vm.updateTimeline { cur -> cur.copy(overlays = cur.overlays.filterNot { it.id == ov.id }) }
                        }
                    )
                }
            }
        }
    }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioPill(
                    label = "📍 一鍵生成景點章節字卡",
                    selected = false,
                    onClick = { vm.generateGeoChapterOverlays() },
                    accentColor = AmberAccent
                )
            }
            if (selectedOv != null) {
        OutlinedTextField(
            value = selectedOv.text,
            onValueChange = { txt ->
                vm.updateTimeline { cur ->
                    cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(text = txt) else it })
                }
            },
            label = { Text("字卡內容（支援換行，畫面上可拖曳位置）", fontSize = 11.sp) },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth()
        )

        // 33-Font Categorized Picker (Handwriting, Ming/Serif, Sans/Rounded, Calligraphy, English)
        var fontCat by remember { mutableStateOf("手寫文青") }
        val fontCats = listOf("全部", "手寫文青", "明體宋體", "黑體圓體", "書法風格", "歐美英標")
        Text("專屬字體庫（內建 ${StudioCatalogs.FONTS.size} 款繁中/歐美字體）", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            fontCats.forEach { cat ->
                StudioPill(label = cat, selected = fontCat == cat, onClick = { fontCat = cat }, accentColor = TealAccent)
            }
        }
        val visibleFonts = remember(fontCat) {
            if (fontCat == "全部") StudioCatalogs.FONTS else StudioCatalogs.FONTS.filter { it.category == fontCat }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            visibleFonts.forEach { f ->
                StudioPill(
                    label = f.name,
                    selected = selectedOv.fontId == f.id,
                    onClick = {
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(fontId = f.id) else it })
                        }
                    },
                    accentColor = BlueAccent
                )
            }
        }

        // v11.0 Background Style (with Neon Glow & Gold Gradient!)
        Text("質感樣式", fontSize = 11.sp, color = MutedText)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "shadow" to "柔影",
                "pill_dark" to "黑膠囊",
                "pill_light" to "白膠囊",
                "outline" to "黑描邊",
                "neon_glow" to "✨ 霓虹發光",
                "gold_gradient" to "👑 金色漸層",
                "none" to "無底"
            ).forEach { (id, lbl) ->
                StudioPill(
                    label = lbl,
                    selected = selectedOv.bgStyle == id,
                    onClick = {
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(bgStyle = id) else it })
                        }
                    },
                    accentColor = if (id == "gold_gradient" || id == "neon_glow") AmberAccent else TealAccent
                )
            }
        }

        // v11.0 5-Step Font Weight (細 / 標準 / 中 / 粗 / 特粗) + Italic
        Text("字重與斜體", fontSize = 11.sp, color = MutedText)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                300 to "細體",
                400 to "標準",
                500 to "中粗",
                700 to "粗體",
                900 to "特粗"
            ).forEach { (w, lbl) ->
                StudioPill(
                    label = lbl,
                    selected = selectedOv.fontWeight == w,
                    onClick = {
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map {
                                if (it.id == selectedOv.id) it.copy(fontWeight = w, bold = w >= 600) else it
                            })
                        }
                    },
                    accentColor = TealAccent
                )
            }
            StudioPill(
                label = if (selectedOv.italic) "I 斜體開" else "I 斜體",
                selected = selectedOv.italic,
                onClick = {
                    vm.updateTimeline { cur ->
                        cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(italic = !it.italic) else it })
                    }
                },
                accentColor = BlueAccent
            )
        }

        // 7 Color Swatches
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("文字色", fontSize = 11.sp, color = MutedText)
            listOf(
                0xFFFFFFFF,
                0xFFF5D08A,
                0xFFFFE4E6,
                0xFF2DD4BF,
                0xFF60A5FA,
                0xFFFFB4A2,
                0xFF111827
            ).forEach { hex ->
                val isCol = selectedOv.colorHex == hex
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(if (isCol) 2.5.dp else 1.dp, if (isCol) TealAccent else BorderStrong, CircleShape)
                        .clickable {
                            vm.updateTimeline { cur ->
                                cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(colorHex = hex) else it })
                            }
                        }
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("字體大小：${selectedOv.fontSizePct.toInt()}%", fontSize = 11.sp, color = MutedText)
                Slider(
                    value = selectedOv.fontSizePct.coerceIn(50f, 220f),
                    onValueChange = { sz ->
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(fontSizePct = sz) else it })
                        }
                    },
                    valueRange = 50f..220f,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )
            }
            Column(Modifier.weight(1f)) {
                Text("字距：${"%.2f".format(selectedOv.letterSpacingEm)}em", fontSize = 11.sp, color = MutedText)
                Slider(
                    value = selectedOv.letterSpacingEm.coerceIn(-0.04f, 0.35f),
                    onValueChange = { ls ->
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(letterSpacingEm = ls) else it })
                        }
                    },
                    valueRange = -0.04f..0.35f,
                    colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                )
            }
        }

        // v11.0 Quick-Apply Text Track Timing Pills + Fine Sliders
        val filmMax = max(10f, doc.totalPlaySec)
        val durLabel = if (selectedOv.durationSec <= 0.05f) "全片常駐" else "持續 ${"%.1f".format(selectedOv.durationSec)} 秒"
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioPill(
                label = "全片常駐",
                selected = selectedOv.startSec <= 0.05f && selectedOv.durationSec <= 0.05f,
                onClick = {
                    vm.updateTimeline { cur ->
                        cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(startSec = 0f, durationSec = 0f) else it })
                    }
                },
                accentColor = TealAccent
            )
            StudioPill(
                label = "片頭 3 秒",
                selected = selectedOv.startSec <= 0.05f && kotlin.math.abs(selectedOv.durationSec - 3f) < 0.2f,
                onClick = {
                    vm.updateTimeline { cur ->
                        cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(startSec = 0f, durationSec = 3f) else it })
                    }
                },
                accentColor = BlueAccent
            )
            StudioPill(
                label = "片尾 3 秒",
                selected = selectedOv.startSec >= max(0f, filmMax - 3.5f) && selectedOv.durationSec > 0.1f,
                onClick = {
                    val s = max(0f, filmMax - 3f)
                    vm.updateTimeline { cur ->
                        cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(startSec = s, durationSec = 3f) else it })
                    }
                },
                accentColor = AmberAccent
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("出現時間：${"%.1f".format(selectedOv.startSec)}s", fontSize = 11.sp, color = MutedText)
                Slider(
                    value = selectedOv.startSec.coerceIn(0f, filmMax),
                    onValueChange = { v ->
                        val snapped = (v * 2f).roundToInt() / 2f
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(startSec = snapped) else it })
                        }
                    },
                    valueRange = 0f..filmMax,
                    colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                )
            }
            Column(Modifier.weight(1f)) {
                Text("持續時間：$durLabel", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                Slider(
                    value = selectedOv.durationSec.coerceIn(0f, 15f),
                    onValueChange = { v ->
                        val snapped = if (v < 0.4f) 0f else (v * 2f).roundToInt() / 2f
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(durationSec = snapped) else it })
                        }
                    },
                    valueRange = 0f..15f,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )
            }
        }
        Text("✨ 字卡進出場轉場特效", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioCatalogs.TEXT_TRANSITIONS.forEach { (id, lbl) ->
                StudioPill(
                    label = lbl,
                    selected = selectedOv.transitionStyle == id,
                    onClick = {
                        vm.updateTimeline { cur ->
                            cur.copy(overlays = cur.overlays.map { if (it.id == selectedOv.id) it.copy(transitionStyle = id) else it })
                        }
                    },
                    accentColor = AmberAccent
                )
            }
        }
        if (doc.overlays.size > 1) {
            StudioPill(
                label = "🎨 同步字型／顏色／動畫至全部 ${doc.overlays.size} 層字卡",
                selected = false,
                onClick = { vm.applyOverlayStyleToAll(selectedOv.id) },
                accentColor = TealAccent,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SubtitlesTitlePanel(state: StudioUiState, vm: StudioViewModel) {
    val doc = state.timeline

    Text("字幕顯示模式", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SubtitleMode.entries.forEach { sm ->
            StudioPill(
                label = sm.label,
                selected = doc.subtitleMode == sm,
                onClick = { vm.updateTimeline { it.copy(subtitleMode = sm) } },
                accentColor = BlueAccent
            )
        }
    }

    OutlinedTextField(
        value = doc.openingTitle,
        onValueChange = { t -> vm.updateTimeline { it.copy(openingTitle = t) } },
        label = { Text("片頭大標題（留空則不顯示片頭字）", fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    var subFontCat by remember { mutableStateOf("手寫文青") }
    val subFontCats = listOf("全部", "手寫文青", "明體宋體", "黑體圓體", "書法風格", "歐美英標")
    Text("主字幕字體（${StudioCatalogs.FONTS.size} 款內建字體）", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        subFontCats.forEach { cat ->
            StudioPill(label = cat, selected = subFontCat == cat, onClick = { subFontCat = cat }, accentColor = TealAccent)
        }
    }
    val visibleSubFonts = remember(subFontCat) {
        if (subFontCat == "全部") StudioCatalogs.FONTS else StudioCatalogs.FONTS.filter { it.category == subFontCat }
    }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        visibleSubFonts.forEach { f ->
            StudioPill(
                label = f.name,
                selected = doc.mainFontId == f.id,
                onClick = { vm.updateTimeline { it.copy(mainFontId = f.id) } }
            )
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("字幕縮放：${(doc.subtitleScale * 100).toInt()}%", fontSize = 11.sp, color = MutedText)
            Slider(
                value = doc.subtitleScale,
                onValueChange = { v -> vm.updateTimeline { it.copy(subtitleScale = v) } },
                valueRange = 0.7f..1.5f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )
        }
        Column(Modifier.weight(1f)) {
            Text("垂直位置：${doc.subtitlePosYPct.toInt()}%", fontSize = 11.sp, color = MutedText)
            Slider(
                value = doc.subtitlePosYPct,
                onValueChange = { v -> vm.updateTimeline { it.copy(subtitlePosYPct = v) } },
                valueRange = 55f..90f,
                colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
            )
        }
    }
}

private fun formatSec(sec: Float): String {
    val s = sec.toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
