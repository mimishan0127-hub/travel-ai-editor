package com.travelaieditor.nativeapp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.travelaieditor.nativeapp.engine.AestheticMemory
import com.travelaieditor.nativeapp.engine.VideoExporter
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.ui.AddClipBottomSheet
import com.travelaieditor.nativeapp.ui.AmberAccent
import com.travelaieditor.nativeapp.ui.BgDeep
import com.travelaieditor.nativeapp.ui.BgElev
import com.travelaieditor.nativeapp.ui.BlueAccent
import com.travelaieditor.nativeapp.ui.BorderCol
import com.travelaieditor.nativeapp.ui.BorderStrong
import com.travelaieditor.nativeapp.ui.CardBg
import com.travelaieditor.nativeapp.ui.CardBottom
import com.travelaieditor.nativeapp.ui.ClipTrimBottomSheet
import com.travelaieditor.nativeapp.ui.DangerRed
import com.travelaieditor.nativeapp.ui.ElevBg
import com.travelaieditor.nativeapp.ui.FullSequencePreviewDialog
import com.travelaieditor.nativeapp.ui.MutedText
import com.travelaieditor.nativeapp.ui.SelectPeekBottomSheet
import com.travelaieditor.nativeapp.ui.SettingsBoostBottomSheet
import com.travelaieditor.nativeapp.ui.SkyAccent
import com.travelaieditor.nativeapp.ui.StudioBadge
import com.travelaieditor.nativeapp.ui.StudioCard
import com.travelaieditor.nativeapp.ui.StudioGradientButton
import com.travelaieditor.nativeapp.ui.StudioInspectorPanel
import com.travelaieditor.nativeapp.ui.StudioPill
import com.travelaieditor.nativeapp.ui.StudioUiState
import com.travelaieditor.nativeapp.ui.StudioViewModel
import com.travelaieditor.nativeapp.ui.TealAccent
import com.travelaieditor.nativeapp.ui.TealGradient
import com.travelaieditor.nativeapp.ui.TextPrimary
import com.travelaieditor.nativeapp.ui.TransitionPickerSheet
import com.travelaieditor.nativeapp.ui.lutPreviewColorFilter
import kotlin.math.roundToInt

private val StudioDarkColors = darkColorScheme(
    primary = TealAccent,
    secondary = BlueAccent,
    background = BgDeep,
    surface = CardBg,
    onPrimary = Color(0xFF051318),
    onBackground = TextPrimary,
    onSurface = TextPrimary
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = StudioDarkColors) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDeep) {
                    TravelAIStudioNativeApp()
                }
            }
        }
    }
}

@Composable
fun TravelAIStudioNativeApp(vm: StudioViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) } // 0: Import, 1: Selects, 2: Workbench
    var settingsOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.toast) {
        if (state.toast.isNotBlank()) {
            snackbarHostState.showSnackbar(state.toast)
            vm.clearToast()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        if (uris.isNotEmpty()) vm.importVideos(uris)
    }

    val musicPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.importMusic(uris)
    }

    Scaffold(
        containerColor = BgDeep,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF101522), BgDeep))
                    )
                    .border(0.5.dp, BorderCol)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(TealGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✦", color = Color(0xFF061318), fontWeight = FontWeight.Black, fontSize = 16.sp)
                    }
                    Column {
                        Text(
                            "Travel AI Studio",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                        Text(
                            state.timeline.projectName.ifBlank { "旅剪大腦 Pro · 獨立單機版" },
                            fontSize = 10.sp,
                            color = MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    val topCtx = LocalContext.current
                    val lvl = remember(state.aestheticSummary) { AestheticMemory.getGrowthProfile(topCtx).level }
                    StudioBadge(
                        text = "Lv.$lvl",
                        color = AmberAccent,
                        bgColor = BgElev
                    )
                    StudioBadge(
                        text = if (state.onlineBoostEnabled) "🌐 聯網增強" else "⚡ 離線加速",
                        color = TealAccent,
                        bgColor = BgElev
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElevBg)
                            .border(1.dp, BorderStrong, RoundedCornerShape(10.dp))
                            .clickable { settingsOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⚙️", fontSize = 14.sp)
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0E1320),
                tonalElevation = 0.dp
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = TealAccent,
                    selectedTextColor = TealAccent,
                    indicatorColor = Color(0xFF1A2A38),
                    unselectedIconColor = MutedText,
                    unselectedTextColor = MutedText
                )
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Text("📁", fontSize = 18.sp) },
                    label = { Text("1. 素材匯入", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Text("🎞️", fontSize = 18.sp) },
                    label = { Text("2. 精選 (${state.selects.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Text("🎬", fontSize = 18.sp) },
                    label = { Text("3. 剪輯輸出", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
            }
        }
    ) { pad ->
        Box(modifier = Modifier.fillMaxSize().padding(pad)) {
            when (activeTab) {
                0 -> ImportScreen(
                    state = state,
                    onPickVideos = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    onPickMusic = { musicPicker.launch(arrayOf("audio/*")) },
                    onRemoveVideo = vm::removeVideo,
                    onGoWorkbench = {
                        if (state.timeline.clips.isEmpty() && state.selects.isNotEmpty()) {
                            vm.runAiDirector()
                        }
                        activeTab = 2
                    },
                    onRenameProject = { name -> vm.updateTimeline { it.copy(projectName = name) } },
                    onNewDraft = { vm.createNewDraft("旅遊草稿 #${state.drafts.size + 1}") },
                    onSelectDraft = { id -> vm.loadDraft(id) },
                    onDeleteDraft = { id -> vm.deleteDraft(id) }
                )
                1 -> SelectsScreen(
                    state = state,
                    onToggleMust = vm::toggleSelectMustInclude,
                    onToggleExclude = vm::toggleSelectExcluded,
                    onAppendToTimeline = { sel ->
                        vm.appendSelectToTimeline(sel)
                        activeTab = 2
                    }
                )
                2 -> WorkbenchScreen(state = state, vm = vm)
            }
        }
    }

    if (settingsOpen) {
        SettingsBoostBottomSheet(
            state = state,
            onSaveOnlineConfig = { en, key -> vm.updateOnlineBoost(en, key) },
            onRunLocalCopywriter = { vm.generateLocalCopywriter() },
            onRunCloudCopywriter = { vm.runCloudAiCopywriter() },
            onExportDna = {
                vm.notify("📤 已複製個人剪輯 DNA 風格包至剪貼簿")
                vm.exportDnaBackup()
            },
            onImportDna = { json -> vm.importDnaBackup(json) },
            onResetMemory = { vm.resetAestheticMemory() },
            onDismiss = { settingsOpen = false }
        )
    }
}

@Composable
private fun ImportScreen(
    state: StudioUiState,
    onPickVideos: () -> Unit,
    onPickMusic: () -> Unit,
    onRemoveVideo: (String) -> Unit,
    onGoWorkbench: () -> Unit,
    onRenameProject: (String) -> Unit,
    onNewDraft: () -> Unit,
    onSelectDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Multi-Project Auto-Save Draft Box
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📂 多專案草稿箱（自動存檔）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                StudioPill(label = "＋ 新專案", selected = true, onClick = onNewDraft, accentColor = TealAccent)
            }
            if (state.drafts.isEmpty()) {
                Text("目前草稿會自動儲存，下次開啟 APP 直接接續剪輯。", fontSize = 11.sp, color = MutedText)
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.drafts.forEach { d ->
                        val isCur = d.id == state.currentDraftId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (isCur) BlueAccent else BgElev)
                                .border(1.dp, if (isCur) BlueAccent else BorderCol, RoundedCornerShape(99.dp))
                                .clickable { if (!isCur) onSelectDraft(d.id) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "${d.name.take(10)} (${d.clipCount}鏡)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isCur) Color.White else MutedText
                            )
                            if (state.drafts.size > 1) {
                                Text(
                                    "✕",
                                    fontSize = 10.sp,
                                    color = if (isCur) Color(0xFFFFD4D4) else DangerRed,
                                    modifier = Modifier.clickable { onDeleteDraft(d.id) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Project & Import Card
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("建立旅遊專案與匯入素材", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                StudioBadge(text = "100% 手機單機", color = TealAccent)
            }
            OutlinedTextField(
                value = state.timeline.projectName,
                onValueChange = onRenameProject,
                label = { Text("專案名稱（例如：2026 大阪勝尾寺一日慢旅）", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StudioGradientButton(
                    text = "＋ 選取相簿影片",
                    onClick = onPickVideos,
                    modifier = Modifier.weight(1f),
                    isTeal = false
                )
                StudioGradientButton(
                    text = "🎵 選取配樂音檔",
                    onClick = onPickMusic,
                    modifier = Modifier.weight(1f),
                    isTeal = true
                )
            }
            if (state.analyzingMsg.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                        color = TealAccent,
                        trackColor = BgElev
                    )
                    Text(state.analyzingMsg, fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (state.musicList.isNotEmpty()) {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已匯入配樂（${state.musicList.size} 首）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    StudioBadge(text = "已偵測 BPM & 高潮點", color = AmberAccent)
                }
                state.musicList.forEach { m ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("🎵 ${m.displayName}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("長度 ${m.durationSec.toInt()}s · ${m.bpm.toInt()} BPM · 副歌高潮 ${m.dropSec.toInt()}s", fontSize = 11.sp, color = MutedText)
                        }
                    }
                }
            }
        }

        if (state.videos.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("已匯入毛片（${state.videos.size} 支 · ${state.selects.size} 段精選）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                StudioGradientButton(
                    text = "前往剪輯台 →",
                    onClick = onGoWorkbench,
                    isTeal = true
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 480.dp)
            ) {
                items(state.videos) { v ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardBottom)
                            .border(1.dp, BorderCol, RoundedCornerShape(14.dp))
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(98.dp).background(Color.Black)) {
                            if (v.thumbnail != null) {
                                Image(
                                    bitmap = v.thumbnail.asImageBitmap(),
                                    contentDescription = v.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xBB090B10))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("${(v.qualityScore * 100).toInt()}分", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(v.displayName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${v.width}×${v.height} · ${"%.1f".format(v.durationSec)}s", fontSize = 11.sp, color = MutedText)
                            StudioPill(
                                label = "🗑️ 移除",
                                selected = false,
                                onClick = { onRemoveVideo(v.id) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        } else {
            StudioCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("🎬", fontSize = 34.sp)
                    Text("直接從手機相簿選取 4K 旅遊影片", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        "免上傳雲端、免連電腦，本機 AI 自動拆解四色精選、套用 20 種電影濾鏡、30 種轉場與 9 款字體，硬體加速直出至手機相簿。",
                        fontSize = 12.sp,
                        color = MutedText,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectsScreen(
    state: StudioUiState,
    onToggleMust: (String) -> Unit,
    onToggleExclude: (String) -> Unit,
    onAppendToTimeline: (SelectClip) -> Unit
) {
    var colorFilter by remember { mutableStateOf<ColorTag?>(null) }
    var highScoreOnly by remember { mutableStateOf(false) }
    var sortByScore by remember { mutableStateOf(false) }
    var peekSelectId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(state.selects, colorFilter, highScoreOnly, sortByScore) {
        state.selects
            .filter { colorFilter == null || it.colorTag == colorFilter }
            .filter { !highScoreOnly || it.qualityScore >= 0.70f }
            .let { list -> if (sortByScore) list.sortedByDescending { it.qualityScore } else list }
    }

    val peekSelect = state.selects.firstOrNull { it.id == peekSelectId }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("四色精選帶（${filtered.size} / ${state.selects.size} 段）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("點擊卡片可預覽", fontSize = 11.sp, color = TealAccent)
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioPill(label = "全部", selected = colorFilter == null, onClick = { colorFilter = null })
            ColorTag.entries.forEach { tag ->
                StudioPill(
                    label = tag.label,
                    selected = colorFilter == tag,
                    onClick = { colorFilter = tag },
                    accentColor = Color(tag.hex)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StudioPill(
                label = "⭐ 只看高分 (≥70分)",
                selected = highScoreOnly,
                onClick = { highScoreOnly = !highScoreOnly },
                accentColor = AmberAccent
            )
            StudioPill(
                label = if (sortByScore) "排序：高分優先" else "排序：預設順序",
                selected = sortByScore,
                onClick = { sortByScore = !sortByScore },
                accentColor = TealAccent
            )
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("尚無符合條件的精選片段", color = MutedText, fontSize = 13.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered) { s ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (s.excluded) Color(0xFF0E1119) else CardBottom)
                            .border(
                                width = if (s.mustInclude) 1.6.dp else 1.dp,
                                color = if (s.mustInclude) AmberAccent else BorderCol,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { peekSelectId = s.id }
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(102.dp).background(Color.Black)) {
                            if (s.thumbnail != null) {
                                Image(
                                    bitmap = s.thumbnail.asImageBitmap(),
                                    contentDescription = s.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xCC090B10))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text("${s.rollType}-Roll", fontSize = 9.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xCC090B10))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text("${(s.qualityScore * 100).toInt()}分", fontSize = 9.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xCC090B10))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("▶ 預覽", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(s.colorTag.hex)))
                                Text("${"%.1f".format(s.inSec)}s–${"%.1f".format(s.outSec)}s", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Text(s.summary, fontSize = 11.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(
                                    label = if (s.mustInclude) "★必用" else "☆必用",
                                    selected = s.mustInclude,
                                    onClick = { onToggleMust(s.id) },
                                    accentColor = AmberAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StudioPill(
                                    label = if (s.excluded) "恢復" else "排除",
                                    selected = s.excluded,
                                    onClick = { onToggleExclude(s.id) },
                                    accentColor = DangerRed,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (peekSelect != null) {
        SelectPeekBottomSheet(
            select = peekSelect,
            onToggleMust = { onToggleMust(peekSelect.id) },
            onToggleExclude = { onToggleExclude(peekSelect.id) },
            onAppendToTimeline = { onAppendToTimeline(peekSelect) },
            onDismiss = { peekSelectId = null }
        )
    }
}

@Composable
private fun WorkbenchScreen(state: StudioUiState, vm: StudioViewModel) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val doc = state.timeline
    var export4K by remember { mutableStateOf(false) }
    var showExportQuality by remember { mutableStateOf(false) }
    var showSafeZone by remember { mutableStateOf(true) }
    var compareMode by remember { mutableIntStateOf(0) } // 0: LUT, 1: 50/50 Split, 2: Original
    var showAiNotes by remember { mutableStateOf(false) }
    var fullPreviewOpen by remember { mutableStateOf(false) }
    var snapLineXPct by remember { mutableStateOf<Float?>(null) } // 6f (left), 50f (center), 94f (right)
    var snapLineYPct by remember { mutableStateOf<Float?>(null) } // 8f (top), 50f (center), 78f/92f (bottom)
    var snapHudText by remember { mutableStateOf("") }
    val overlaySizes = remember { mutableStateMapOf<String, IntSize>() }
    var trimModalClipIdx by remember { mutableStateOf<Int?>(null) }
    var transPickerTarget by remember { mutableStateOf<String?>(null) } // "intro", "outro", or clip index
    var addClipOpen by remember { mutableStateOf(false) }
    var stageSize by remember { mutableStateOf(IntSize(1, 1)) }

    val activeClip = doc.clips.getOrNull(state.selectedClipIdx) ?: doc.clips.firstOrNull()
    val activeLutFilter = remember(
        doc.lutId,
        doc.lutIntensity,
        activeClip?.exposure,
        activeClip?.contrast,
        activeClip?.warmth
    ) {
        lutPreviewColorFilter(
            lutId = doc.lutId,
            intensity = doc.lutIntensity,
            exposure = activeClip?.exposure ?: 0f,
            contrast = activeClip?.contrast ?: 0f,
            warmth = activeClip?.warmth ?: 0f
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. LIVE STUDIO MONITOR & UNIFIED EXPORT BAR
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "🎬 構圖與色彩監視器",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = TextPrimary
                    )
                    Text(
                        "${doc.clips.size} 顆鏡頭 · 總長 ${"%.1f".format(doc.totalPlaySec)}s · ${StudioCatalogs.lutById(doc.lutId).name}",
                        fontSize = 11.sp,
                        color = MutedText
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (state.canUndo) {
                        StudioPill(label = "↩", selected = false, onClick = { vm.undoTimeline() })
                    }
                    if (state.canRedo) {
                        StudioPill(label = "↪", selected = false, onClick = { vm.redoTimeline() })
                    }
                    if (doc.clips.isNotEmpty()) {
                        StudioPill(
                            label = "▶ 全片",
                            selected = true,
                            onClick = { fullPreviewOpen = true },
                            accentColor = TealAccent
                        )
                    }
                    val compareLabel = when (compareMode) {
                        0 -> "🎨"
                        1 -> "◧"
                        else -> "👁️"
                    }
                    StudioPill(
                        label = compareLabel,
                        selected = compareMode != 2,
                        onClick = { compareMode = (compareMode + 1) % 3 },
                        accentColor = BlueAccent
                    )
                    StudioPill(
                        label = "📐",
                        selected = showSafeZone,
                        onClick = { showSafeZone = !showSafeZone },
                        accentColor = BlueAccent
                    )
                }
            }

            // Live Aspect-Ratio Stage with 50/50 LUT Split + Finger-Draggable Reels Overlays
            val isVert = doc.aspectRatio == AspectRatioMode.PORTRAIT_9_16
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF06080D))
                    .border(1.dp, BorderCol, RoundedCornerShape(14.dp))
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .then(
                            if (isVert) Modifier.height(320.dp).aspectRatio(9f / 16f)
                            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color.Black)
                        .border(1.dp, BorderStrong, RoundedCornerShape(11.dp))
                        .onSizeChanged { stageSize = it }
                ) {
                    if (activeClip?.thumbnail != null) {
                        val bmp = activeClip.thumbnail.asImageBitmap()
                        val z = activeClip.cropZoom.coerceIn(1f, 2f)
                        val zoomMod = Modifier.graphicsLayer(
                            scaleX = z,
                            scaleY = z,
                            translationX = activeClip.cropPanX * stageSize.width * z,
                            translationY = activeClip.cropPanY * stageSize.height * z
                        )
                        when (compareMode) {
                            0 -> {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = activeClip.displayName,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = activeLutFilter,
                                    modifier = Modifier.fillMaxSize().then(zoomMod)
                                )
                            }
                            1 -> {
                                // Left half: Original, Right half: LUT Graded
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "LUT",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = activeLutFilter,
                                    modifier = Modifier.fillMaxSize().then(zoomMod)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(0.5f)
                                        .align(Alignment.CenterStart)
                                        .clipToBounds()
                                ) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "Original",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(2f)
                                    )
                                }
                                // Split divider line
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(TealAccent)
                                )
                                Text(
                                    "原片",
                                    fontSize = 9.sp,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xAA000000))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                                Text(
                                    "濾鏡",
                                    fontSize = 9.sp,
                                    color = TealAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xAA000000))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            else -> {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = activeClip.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "點下方「✨ 啟動 AI 專業剪輯大腦」\n自動精選排程並即時預覽濾鏡",
                                color = MutedText,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // IG Reels Safe-Zone Guides
                    if (showSafeZone && isVert) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(68.dp)
                                .background(Color(0x18F87171))
                                .border(1.dp, Color(0x55F87171))
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(34.dp)
                                .height(130.dp)
                                .background(Color(0x14F87171))
                                .border(0.5.dp, Color(0x44F87171))
                        )
                    }

                    // Opening Title preview
                    if (doc.subtitleMode != SubtitleMode.OFF && doc.openingTitle.isNotBlank()) {
                        Text(
                            text = doc.openingTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = (14f * doc.subtitleScale).sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 24.dp, start = 10.dp, end = 10.dp)
                        )
                    }

                    // Single-clip Subtitle preview
                    if (doc.subtitleMode == SubtitleMode.FULL && !activeClip?.subtitleText.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 26.dp, start = 10.dp, end = 10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xAA000000))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = activeClip?.subtitleText ?: "",
                                color = Color.White,
                                fontSize = (11f * doc.subtitleScale).sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // Precision 6-Edge & Center Magnetic Snap Guide Lines
                    snapLineXPct?.let { xPct ->
                        val lineX = (stageSize.width * (xPct / 100f)).roundToInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(lineX, 0) }
                                .width(1.5.dp)
                                .fillMaxHeight()
                                .background(if (xPct == 50f) TealAccent else SkyAccent)
                        )
                    }
                    snapLineYPct?.let { yPct ->
                        val lineY = (stageSize.height * (yPct / 100f)).roundToInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(0, lineY) }
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(if (yPct == 50f) TealAccent else SkyAccent)
                        )
                    }
                    if (snapHudText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xCC061318))
                                .border(1.dp, TealAccent, RoundedCornerShape(99.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(snapHudText, fontSize = 9.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 60fps Silky-Smooth Draggable Reels Overlays with True Edge & Center Magnetic Snapping!
                    val bottomEdgeTarget = if (showSafeZone && isVert) 78f else 92f
                    doc.overlays.filter { it.enabled && it.text.isNotBlank() }.forEach { ov ->
                        val boxSz = overlaySizes[ov.id] ?: IntSize(120, 36)
                        val pxX = (stageSize.width * (ov.posXPct / 100f)).roundToInt()
                        val pxY = (stageSize.height * (ov.posYPct / 100f)).roundToInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(pxX - boxSz.width / 2, pxY - boxSz.height / 2) }
                                .onSizeChanged { overlaySizes[ov.id] = it }
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when (ov.bgStyle) {
                                        "pill_dark" -> Color(0x99000000)
                                        "pill_light" -> Color(0xCCFFFFFF)
                                        else -> Color.Transparent
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (state.selectedOverlayId == ov.id) TealAccent else Color.Transparent,
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .pointerInput(ov.id, stageSize, bottomEdgeTarget) {
                                    var rawX = ov.posXPct
                                    var rawY = ov.posYPct
                                    var rawSize = ov.fontSizePct
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        vm.selectOverlay(ov.id)
                                        if (stageSize.width > 0 && stageSize.height > 0) {
                                            val curSz = overlaySizes[ov.id] ?: IntSize(120, 36)
                                            val halfWPct = (curSz.width / 2f / stageSize.width) * 100f
                                            val halfHPct = (curSz.height / 2f / stageSize.height) * 100f

                                            if (kotlin.math.abs(zoom - 1f) > 0.004f) {
                                                rawSize = (rawSize * zoom).coerceIn(50f, 220f)
                                            }

                                            rawX = (rawX + (pan.x / stageSize.width) * 100f)
                                                .coerceIn(halfWPct + 2f, 98f - halfWPct)
                                            rawY = (rawY + (pan.y / stageSize.height) * 100f)
                                                .coerceIn(halfHPct + 2f, 98f - halfHPct)

                                            val snapTh = 2.4f
                                            val leftEdge = rawX - halfWPct
                                            val rightEdge = rawX + halfWPct
                                            val topEdge = rawY - halfHPct
                                            val bottomEdge = rawY + halfHPct

                                            var finalX = rawX
                                            var newSnapX: Float? = null
                                            var hudX = ""
                                            when {
                                                kotlin.math.abs(rawX - 50f) <= snapTh -> {
                                                    finalX = 50f; newSnapX = 50f; hudX = "水平置中"
                                                }
                                                kotlin.math.abs(leftEdge - 6f) <= snapTh -> {
                                                    finalX = 6f + halfWPct; newSnapX = 6f; hudX = "左緣貼齊"
                                                }
                                                kotlin.math.abs(rightEdge - 94f) <= snapTh -> {
                                                    finalX = 94f - halfWPct; newSnapX = 94f; hudX = "右緣貼齊"
                                                }
                                            }

                                            var finalY = rawY
                                            var newSnapY: Float? = null
                                            var hudY = ""
                                            when {
                                                kotlin.math.abs(rawY - 50f) <= snapTh -> {
                                                    finalY = 50f; newSnapY = 50f; hudY = "垂直置中"
                                                }
                                                kotlin.math.abs(topEdge - 8f) <= snapTh -> {
                                                    finalY = 8f + halfHPct; newSnapY = 8f; hudY = "頂緣貼齊"
                                                }
                                                kotlin.math.abs(bottomEdge - bottomEdgeTarget) <= snapTh -> {
                                                    finalY = bottomEdgeTarget - halfHPct; newSnapY = bottomEdgeTarget; hudY = "底緣貼齊"
                                                }
                                            }

                                            if ((newSnapX != null && newSnapX != snapLineXPct) ||
                                                (newSnapY != null && newSnapY != snapLineYPct)
                                            ) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            snapLineXPct = newSnapX
                                            snapLineYPct = newSnapY
                                            snapHudText = if (kotlin.math.abs(zoom - 1f) > 0.01f) {
                                                "✌️ 縮放 ${rawSize.toInt()}%"
                                            } else {
                                                listOf(hudX, hudY).filter { it.isNotBlank() }.joinToString(" · ")
                                                    .let { if (it.isNotBlank()) "🧲 $it" else "" }
                                            }

                                            vm.updateTimelineSilent { cur ->
                                                cur.copy(overlays = cur.overlays.map { item ->
                                                    if (item.id == ov.id) item.copy(
                                                        posXPct = finalX,
                                                        posYPct = finalY,
                                                        fontSizePct = rawSize
                                                    ) else item
                                                })
                                            }
                                        }
                                    }
                                }
                        ) {
                            Text(
                                text = ov.text,
                                color = Color(ov.colorHex),
                                fontSize = (13f * (ov.fontSizePct / 100f)).coerceIn(9f, 22f).sp,
                                fontWeight = if (ov.bold) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // LUT HUD pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xBB090B10))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "${StudioCatalogs.lutById(doc.lutId).name} ${(doc.lutIntensity * 100).toInt()}%",
                            fontSize = 10.sp,
                            color = TealAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Unified Export Bar: Resolution + Quality/Bitrate Drawer + Export CTA + Auto Cover Picker
            val estMbps = VideoExporter.estimateBitrateMbps(export4K, doc.exportBitrateQuality, doc.exportFps)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioPill(
                    label = if (export4K) "4K" else "1080p",
                    selected = export4K,
                    onClick = { export4K = !export4K },
                    accentColor = BlueAccent
                )
                StudioPill(
                    label = "⚙️ ${doc.exportFps}p·${estMbps}M",
                    selected = showExportQuality,
                    onClick = { showExportQuality = !showExportQuality },
                    accentColor = BlueAccent
                )
                StudioGradientButton(
                    text = if (state.isExporting) "⏳ 算圖中..." else "🎬 獨立匯出",
                    onClick = { vm.startHardwareExport(export4K) },
                    enabled = doc.clips.isNotEmpty() && !state.isExporting,
                    modifier = Modifier.weight(1f),
                    isTeal = true
                )
                StudioPill(
                    label = "🖼️ 封面",
                    selected = false,
                    onClick = { vm.generateCovers() }
                )
            }

            if (showExportQuality) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgElev)
                        .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("輸出幀率 & 位元率品質", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                        Text("約 $estMbps Mbps（品質 ${doc.exportBitrateQuality}/100）", fontSize = 11.sp, color = MutedText)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioPill(
                            label = "30 fps（電影感）",
                            selected = doc.exportFps == 30,
                            onClick = { vm.updateTimeline { it.copy(exportFps = 30) } },
                            modifier = Modifier.weight(1f)
                        )
                        StudioPill(
                            label = "60 fps（絲滑流暢）",
                            selected = doc.exportFps == 60,
                            onClick = { vm.updateTimeline { it.copy(exportFps = 60) } },
                            accentColor = BlueAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Slider(
                        value = doc.exportBitrateQuality.toFloat(),
                        onValueChange = { v -> vm.updateTimeline { it.copy(exportBitrateQuality = v.toInt()) } },
                        valueRange = 30f..100f,
                        colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                    )
                    StudioPill(
                        label = if (doc.exportCleanCopy) "✓ 匯出時同時另存「無字純淨版」" else "匯出時同時另存「無字純淨版」",
                        selected = doc.exportCleanCopy,
                        onClick = { vm.updateTimeline { it.copy(exportCleanCopy = !it.exportCleanCopy) } },
                        accentColor = TealAccent,
                        modifier = Modifier.fillMaxWidth()
                    )
                    StudioPill(
                        label = if (doc.exportDualAspect) "✓ 一鍵同時匯出「9:16 直式 + 16:9 橫式」雙比例" else "一鍵同時匯出「9:16 直式 + 16:9 橫式」雙比例",
                        selected = doc.exportDualAspect,
                        onClick = { vm.updateTimeline { it.copy(exportDualAspect = !it.exportDualAspect) } },
                        accentColor = BlueAccent,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (state.isExporting || state.exportStatus.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.exportStatus, fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                    if (state.isExporting) {
                        LinearProgressIndicator(
                            progress = { state.exportProgress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                            color = TealAccent,
                            trackColor = BgElev
                        )
                    }
                    if (state.exportedUri != null) {
                        StudioGradientButton(
                            text = "▶ 立即播放成片 / 分享 Reels",
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(state.exportedUri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                try { context.startActivity(intent) } catch (_: Exception) {}
                            },
                            modifier = Modifier.fillMaxWidth(),
                            isTeal = false
                        )
                    }
                }
            }
        }

        // 2. FULL-FEATURED 3-TAB STUDIO INSPECTOR
        StudioInspectorPanel(state = state, vm = vm)

        // 3. INTERACTIVE VISUAL FILMSTRIP TIMELINE
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🎞️ 視覺化膠片時間軸", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (doc.directorNote.isNotBlank()) {
                        StudioPill(
                            label = if (showAiNotes) "收起筆記" else "✨ AI 筆記",
                            selected = showAiNotes,
                            onClick = { showAiNotes = !showAiNotes },
                            accentColor = TealAccent
                        )
                    }
                    StudioPill(
                        label = "＋ 補鏡頭",
                        selected = true,
                        onClick = { addClipOpen = true },
                        accentColor = BlueAccent
                    )
                }
            }

            if (showAiNotes && doc.directorNote.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgElev)
                        .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(doc.directorNote, fontSize = 11.sp, color = TealAccent)
                }
            } else {
                Text("點擊任一鏡頭即可開窗預覽與微調長短；點擊轉場膠囊可自訂 30 種轉場。", fontSize = 11.sp, color = MutedText)
            }

            if (doc.clips.isEmpty()) {
                Text("時間軸尚無鏡頭，請點「✨ 啟動 AI 專業剪輯大腦」或「＋ 補鏡頭」。", fontSize = 12.sp, color = MutedText)
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Intro Transition Chip
                    item {
                        TransitionChip(
                            label = "片頭\n${StudioCatalogs.transitionById(doc.introTransition).name.take(4)}",
                            active = doc.introTransition != "hard_cut",
                            onClick = { transPickerTarget = "intro" }
                        )
                    }

                    itemsIndexed(doc.clips) { idx, clip ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (idx > 0) {
                                TransitionChip(
                                    label = StudioCatalogs.transitionById(clip.transitionIn).name.take(4),
                                    active = clip.transitionIn != "hard_cut",
                                    onClick = { transPickerTarget = idx.toString() }
                                )
                            }
                            val isSelected = idx == state.selectedClipIdx
                            Column(
                                modifier = Modifier
                                    .width(126.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) Color(0xFF152936) else BgElev)
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) TealAccent else BorderCol,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        vm.selectClip(idx)
                                        trimModalClipIdx = idx
                                    }
                            ) {
                                Box(modifier = Modifier.fillMaxWidth().height(76.dp).background(Color.Black)) {
                                    if (clip.thumbnail != null) {
                                        Image(
                                            bitmap = clip.thumbnail.asImageBitmap(),
                                            contentDescription = clip.displayName,
                                            contentScale = ContentScale.Crop,
                                            colorFilter = activeLutFilter,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color(0xCC090B10))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            "#${idx + 1}${if (clip.locked) " 🔒" else ""}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color(0xCC090B10))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text("${"%.1f".format(clip.playDurationSec)}s", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Column(Modifier.padding(7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color(clip.colorTag.hex)))
                                        Text("${clip.lightingMood.icon}${clip.shotScale.label}", fontSize = 10.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        if (clip.speedRamp != "none") {
                                            Text("⚡", fontSize = 10.sp)
                                        } else if (clip.speed != 1.0f) {
                                            Text("${clip.speed}x", fontSize = 10.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(
                                        if (clip.actLabel.isNotBlank()) clip.actLabel else clip.displayName,
                                        fontSize = 10.sp,
                                        color = if (clip.actLabel.isNotBlank()) TealAccent else MutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Outro Transition Chip
                    item {
                        TransitionChip(
                            label = "片尾\n${StudioCatalogs.transitionById(doc.outroTransition).name.take(4)}",
                            active = doc.outroTransition != "hard_cut",
                            onClick = { transPickerTarget = "outro" }
                        )
                    }
                }
            }
        }
    }

    // MODALS
    val editingIdx = trimModalClipIdx
    if (editingIdx != null && editingIdx in doc.clips.indices) {
        val editingClip = doc.clips[editingIdx]
        ClipTrimBottomSheet(
            clip = editingClip,
            clipIdx = editingIdx,
            totalClips = doc.clips.size,
            sameSceneAltCount = vm.getSameSceneAlternates(editingClip).size,
            onDismiss = { trimModalClipIdx = null },
            onUpdateClip = { updated ->
                vm.updateTimeline { cur ->
                    cur.copy(clips = cur.clips.mapIndexed { i, c -> if (i == editingIdx) updated else c })
                }
            },
            onSwapAlternate = { vm.swapClipWithAlternate(editingIdx) },
            onSyncColorToScene = { vm.applyColorToSameScene(editingIdx) },
            onMovePrev = {
                if (editingIdx > 0) {
                    vm.updateTimeline { cur ->
                        val mut = cur.clips.toMutableList()
                        val item = mut.removeAt(editingIdx)
                        mut.add(editingIdx - 1, item)
                        cur.copy(clips = mut)
                    }
                    trimModalClipIdx = editingIdx - 1
                    vm.selectClip(editingIdx - 1)
                }
            },
            onMoveNext = {
                if (editingIdx < doc.clips.lastIndex) {
                    vm.updateTimeline { cur ->
                        val mut = cur.clips.toMutableList()
                        val item = mut.removeAt(editingIdx)
                        mut.add(editingIdx + 1, item)
                        cur.copy(clips = mut)
                    }
                    trimModalClipIdx = editingIdx + 1
                    vm.selectClip(editingIdx + 1)
                }
            },
            onRemove = {
                vm.updateTimeline { cur -> cur.copy(clips = cur.clips.filterIndexed { i, _ -> i != editingIdx }) }
                trimModalClipIdx = null
            }
        )
    }

    if (transPickerTarget != null) {
        val target = transPickerTarget!!
        val currentTransId = when (target) {
            "intro" -> doc.introTransition
            "outro" -> doc.outroTransition
            else -> doc.clips.getOrNull(target.toIntOrNull() ?: -1)?.transitionIn ?: "hard_cut"
        }
        val sheetTitle = when (target) {
            "intro" -> "選擇片頭進場轉場"
            "outro" -> "選擇片尾退場轉場"
            else -> "選擇鏡頭 #${(target.toIntOrNull() ?: 0) + 1} 轉場特效"
        }
        TransitionPickerSheet(
            title = sheetTitle,
            currentId = currentTransId,
            onPick = { pickedId ->
                vm.updateTimeline { cur ->
                    when (target) {
                        "intro" -> cur.copy(introTransition = pickedId)
                        "outro" -> cur.copy(outroTransition = pickedId)
                        else -> {
                            val idx = target.toIntOrNull() ?: -1
                            cur.copy(clips = cur.clips.mapIndexed { i, c ->
                                if (i == idx) c.copy(transitionIn = pickedId, locked = true) else c
                            })
                        }
                    }
                }
                transPickerTarget = null
            },
            onDismiss = { transPickerTarget = null }
        )
    }

    if (addClipOpen) {
        AddClipBottomSheet(
            selects = state.selects,
            onPick = { sel ->
                vm.appendSelectToTimeline(sel)
                addClipOpen = false
            },
            onDismiss = { addClipOpen = false }
        )
    }

    if (fullPreviewOpen && doc.clips.isNotEmpty()) {
        FullSequencePreviewDialog(
            doc = doc,
            onDismiss = { fullPreviewOpen = false }
        )
    }
}

@Composable
private fun TransitionChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color(0xFF172C3D) else BgElev)
            .border(1.dp, if (active) BlueAccent else BorderCol, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (active) TealAccent else MutedText,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}
