package com.travelaieditor.nativeapp

import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.travelaieditor.nativeapp.engine.AestheticMemory
import com.travelaieditor.nativeapp.engine.TextOverlayRenderer
import com.travelaieditor.nativeapp.engine.VideoExporter
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.VideoCodecMode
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
import com.travelaieditor.nativeapp.ui.ColorAndTextPanel
import com.travelaieditor.nativeapp.ui.DangerRed
import com.travelaieditor.nativeapp.ui.DirectorAndMusicPanel
import com.travelaieditor.nativeapp.ui.ElevBg
import com.travelaieditor.nativeapp.ui.FullSequencePreviewDialog
import com.travelaieditor.nativeapp.ui.MutedText
import com.travelaieditor.nativeapp.ui.QuickOverlayEditBottomSheet
import com.travelaieditor.nativeapp.ui.SelectPeekBottomSheet
import com.travelaieditor.nativeapp.ui.SettingsBoostBottomSheet
import com.travelaieditor.nativeapp.ui.SkyAccent
import com.travelaieditor.nativeapp.ui.StudioBadge
import com.travelaieditor.nativeapp.ui.StudioCard
import com.travelaieditor.nativeapp.ui.StudioGradientButton
import com.travelaieditor.nativeapp.ui.StudioPill
import com.travelaieditor.nativeapp.ui.StudioSegmentedTabs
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
        // v14.3 Fullscreen Immersive Cinema Mode: hides top Android status bar for clean edge-to-edge workspace!
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5201)
            }
        }
        setContent {
            MaterialTheme(colorScheme = StudioDarkColors) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDeep) {
                    TravelAIStudioNativeApp()
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            com.travelaieditor.nativeapp.engine.ThumbnailCacheEngine.trimMemory()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            }
        }
    }
}

@Composable
fun TravelAIStudioNativeApp(vm: StudioViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    // Clean 4-Tab Pro Cinema Flow: 0=素材精選, 1=導演剪輯, 2=調色字卡, 3=預覽匯出
    var activeTab by remember { mutableIntStateOf(0) }
    var mediaSubTab by remember { mutableIntStateOf(0) } // 0: 匯入, 1: 四色精選
    var settingsOpen by remember { mutableStateOf(false) }
    var fullPreviewOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.toast) {
        if (state.toast.isNotBlank()) {
            snackbarHostState.showSnackbar(state.toast)
            vm.clearToast()
        }
    }

    // v6.2 Native System Gallery & Music Library Picker (Lets OPPO ColorOS open native Gallery / Files / Music instead of forcing Google Photos!)
    var pendingImportUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    fun handlePickedVideos(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        if (state.videos.isNotEmpty()) {
            pendingImportUris = uris
        } else {
            vm.importVideos(uris)
        }
    }

    val nativeVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data ?: return@rememberLauncherForActivityResult
        val picked = mutableListOf<android.net.Uri>()
        val clipData = data.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i)?.uri?.let { picked.add(it) }
            }
        } else {
            data.data?.let { picked.add(it) }
        }
        if (picked.isNotEmpty()) handlePickedVideos(picked)
    }

    val directFullVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val uri = res.data?.data ?: res.data?.clipData?.getItemAt(0)?.uri ?: return@rememberLauncherForActivityResult
        vm.insertCustomMediaNoAnalysis(uri, "outro")
        activeTab = 1
    }

    val nativeMusicPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data ?: return@rememberLauncherForActivityResult
        val picked = mutableListOf<android.net.Uri>()
        val clipData = data.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i)?.uri?.let { picked.add(it) }
            }
        } else {
            data.data?.let { picked.add(it) }
        }
        if (picked.isNotEmpty()) vm.importMusic(picked)
    }

    // v8.0 Native MediaStore Gallery & Auditionable Music Library state + Runtime Permissions + ZIP Backup
    val appCtx = LocalContext.current
    var showVideoGallery by remember { mutableStateOf(false) }
    var videoGallerySingle by remember { mutableStateOf(false) }
    var showMusicLibrary by remember { mutableStateOf(false) }
    var pendingPickerAction by remember { mutableStateOf("") } // "video" | "video_direct" | "music"
    var showAudioStudio by remember { mutableStateOf(false) }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val anyGranted = result.values.any { it }
        if (anyGranted) {
            when (pendingPickerAction) {
                "video" -> { videoGallerySingle = false; showVideoGallery = true }
                "video_direct" -> { videoGallerySingle = true; showVideoGallery = true }
                "music" -> { showMusicLibrary = true }
            }
        } else {
            vm.notify("⚠️ 未授權媒體權限，改用系統檔案挑選器")
            when (pendingPickerAction) {
                "video" -> nativeVideoPicker.launch(
                    Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "video/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                )
                "video_direct" -> directFullVideoPicker.launch(
                    Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*"))
                    }
                )
                "music" -> nativeMusicPicker.launch(
                    Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "audio/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                )
            }
        }
        pendingPickerAction = ""
    }

    fun openNativeVideoGallery(singleDirect: Boolean) {
        val hasFull = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            appCtx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            appCtx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        val hasPartial = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            appCtx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (hasFull || hasPartial) {
            videoGallerySingle = singleDirect
            showVideoGallery = true
        } else {
            val perms = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                arrayOf(android.Manifest.permission.READ_MEDIA_VIDEO, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                arrayOf(android.Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            pendingPickerAction = if (singleDirect) "video_direct" else "video"
            mediaPermLauncher.launch(perms)
        }
    }

    fun openNativeMusicLibrary() {
        val perms = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            arrayOf(android.Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val granted = perms.all { appCtx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (granted) {
            showMusicLibrary = true
        } else {
            pendingPickerAction = "music"
            mediaPermLauncher.launch(perms)
        }
    }

    val ioScope = rememberCoroutineScope()
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            ioScope.launch {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.travelaieditor.nativeapp.engine.BackupManager.exportToUri(appCtx, uri)
                }
                vm.notify(res.fold(onSuccess = { "📦 已匯出備份檔（共 $it 筆草稿與審美記憶）！" }, onFailure = { "⚠️ 匯出失敗：${it.message}" }))
            }
        }
    }

    val restoreZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            ioScope.launch {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.travelaieditor.nativeapp.engine.BackupManager.restoreFromUri(appCtx, uri)
                }
                if (res.isSuccess) vm.reloadAfterBackupRestore()
                vm.notify(res.fold(onSuccess = { "📥 已還原 $it 筆草稿與審美記憶並立即重新載入！" }, onFailure = { "⚠️ 還原失敗：${it.message}" }))
            }
        }
    }

    Scaffold(
        containerColor = BgDeep,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF111829), BgDeep)))
                    .displayCutoutPadding()
                    .border(0.5.dp, BorderCol)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        Text("Travel AI Studio v25.0", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextPrimary)
                        Text(
                            state.timeline.projectName.ifBlank { "旅剪大腦 Pro" },
                            fontSize = 10.sp,
                            color = MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.canUndo) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElevBg)
                                .border(0.6.dp, BorderCol, RoundedCornerShape(10.dp))
                                .clickable { vm.undoTimeline() },
                            contentAlignment = Alignment.Center
                        ) { Text("↩", fontSize = 14.sp, color = TextPrimary) }
                    }
                    if (state.canRedo) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElevBg)
                                .border(0.6.dp, BorderCol, RoundedCornerShape(10.dp))
                                .clickable { vm.redoTimeline() },
                            contentAlignment = Alignment.Center
                        ) { Text("↪", fontSize = 14.sp, color = TextPrimary) }
                    }
                    val topCtx = LocalContext.current
                    val lvl = remember(state.aestheticSummary) { AestheticMemory.getGrowthProfile(topCtx).level }
                    StudioBadge(text = "Lv.$lvl", color = AmberAccent, bgColor = BgElev)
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
                modifier = Modifier.border(0.6.dp, BorderCol),
                containerColor = Color(0xFF101015),
                tonalElevation = 0.dp
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = TealAccent,
                    selectedTextColor = TealAccent,
                    indicatorColor = Color(0xFF1A2A2D),
                    unselectedIconColor = MutedText,
                    unselectedTextColor = MutedText
                )
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Text("📁", fontSize = 17.sp) },
                    label = { Text("素材精選", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Text("🎬", fontSize = 17.sp) },
                    label = { Text("導演剪輯", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Text("🎨", fontSize = 17.sp) },
                    label = { Text("調色字卡", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = activeTab == 3,
                    onClick = { activeTab = 3 },
                    icon = { Text("🚀", fontSize = 17.sp) },
                    label = { Text("預覽匯出", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                    colors = navColors
                )
            }
        }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad)) {
            // v24.0 Core #1: Persistent Global Multi-Project Queue Banner (visible across ALL drafts & tabs!)
            val qSnap = state.queueSnapshot
            if (qSnap.isActive) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF141822),
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, TealAccent.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "🧠 佇列精審：${qSnap.runningProjectName.ifBlank { "準備中" }} (${qSnap.doneCount}/${qSnap.totalCount})" +
                                    if (qSnap.pendingCount > 0) " · 排隊 +${qSnap.pendingCount} 案" else "",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TealAccent,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            if (qSnap.runningProjectId.isNotBlank()) {
                                Text(
                                    text = "⏹️ 停止",
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFF87171),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF2B181A))
                                        .clickable { vm.stopQueuedProject(qSnap.runningProjectId) }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (qSnap.totalCount > 0) {
                            LinearProgressIndicator(
                                progress = (qSnap.doneCount.toFloat() / qSnap.totalCount.toFloat()).coerceIn(0f, 1f),
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                color = TealAccent,
                                trackColor = Color(0xFF232A38)
                            )
                        }
                        if (qSnap.thermalBadge.isNotBlank()) {
                            Text("🌡️ ${qSnap.thermalBadge}", fontSize = 10.sp, color = AmberAccent)
                        }
                        qSnap.pendingTasks.take(2).forEach { pending ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "⏳ 排隊中：${pending.projectName}（${pending.uris.size} 支）",
                                    fontSize = 10.5.sp,
                                    color = MutedText,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "⚡ 優先",
                                        fontSize = 10.sp,
                                        color = AmberAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF262015))
                                            .clickable { vm.prioritizeQueuedProject(pending.projectId) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    Text(
                                        text = "✕",
                                        fontSize = 10.sp,
                                        color = MutedText,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF1F232C))
                                            .clickable { vm.stopQueuedProject(pending.projectId) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                0 -> MediaHubScreen(
                    state = state,
                    subTab = mediaSubTab,
                    onChangeSubTab = { mediaSubTab = it },
                    onPickVideos = { openNativeVideoGallery(singleDirect = false) },
                    onPickDirectFullVideo = { openNativeVideoGallery(singleDirect = true) },
                    onImportRecentTrip = vm::importRecentTripFromGallery,
                    onCancelAnalysis = vm::cancelAnalysis,
                    onPickMusic = { openNativeMusicLibrary() },
                    onOpenAudioStudio = { showAudioStudio = true },
                    onRemoveVideo = vm::removeVideo,
                    onRemoveMusic = vm::removeMusic,
                    onReanalyzeVideos = vm::reanalyzeAllVideos,
                    onGoDirector = {
                        if (state.timeline.clips.isEmpty() && state.selects.isNotEmpty()) {
                            vm.runAiDirector()
                        }
                        activeTab = 1
                    },
                    onRenameProject = { name -> vm.updateTimeline { it.copy(projectName = name) } },
                    onNewDraft = { vm.createNewDraft("旅遊草稿 #${state.drafts.size + 1}") },
                    onSelectDraft = { id -> vm.loadDraft(id) },
                    onDuplicateDraft = { id -> vm.duplicateDraft(id) },
                    onDeleteDraft = { id -> vm.deleteDraft(id) },
                    onToggleMust = vm::toggleSelectMustInclude,
                    onToggleExclude = vm::toggleSelectExcluded,
                    onOverrideSubject = vm::overrideSelectSubject,
                    onAppendToTimeline = { sel ->
                        vm.appendSelectToTimeline(sel)
                        activeTab = 1
                    }
                )
                1 -> DirectorTimelineScreen(
                    state = state,
                    vm = vm,
                    onPickMusic = { openNativeMusicLibrary() },
                    onOpenFullPreview = { fullPreviewOpen = true },
                    onGoGrading = { activeTab = 2 }
                )
                2 -> ColorAndTextStudioScreen(
                    state = state,
                    vm = vm,
                    onOpenFullPreview = { fullPreviewOpen = true }
                )
                3 -> ExportStudioScreen(
                    state = state,
                    vm = vm,
                    onOpenFullPreview = { fullPreviewOpen = true }
                )
            }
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
            onExportBackupZip = { exportZipLauncher.launch("TravelAIStudio_Backup.zip") },
            onRestoreBackupZip = { restoreZipLauncher.launch(arrayOf("application/zip", "*/*")) },
            onRestoreMemorySnapshot = { vm.restoreLastMemorySnapshot() },
            onRecomputeRulesV24 = { vm.recomputeRulesOnlyV24() },
            onAuditUriHealth = { vm.auditProjectUriHealth() },
            onRunStorageGc = { vm.runStorageCleanup(clearThumbs = false) },
            onExportFcpxmlEdl = { vm.exportFcpxmlAndEdl() },
            onExportPortableProject = { vm.exportPortableProject() },
            onExportTelemetryJson = { vm.exportDiagnosticTelemetry() },
            onDismiss = { settingsOpen = false }
        )
    }

    if (showVideoGallery) {
        com.travelaieditor.nativeapp.ui.NativeVideoGalleryDialog(
            title = if (videoGallerySingle) "🎬 選取免分析完整影片（本機圖片庫）" else "📱 手機本機圖片庫（依相簿資料夾）",
            singleSelect = videoGallerySingle,
            onConfirm = { uris ->
                if (videoGallerySingle) {
                    uris.firstOrNull()?.let {
                        vm.insertCustomMediaNoAnalysis(it, "outro")
                        activeTab = 1
                    }
                } else {
                    handlePickedVideos(uris)
                }
            },
            onFallbackSystemPicker = {
                val intent = Intent(Intent.ACTION_PICK, android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI).apply {
                    type = "video/*"
                    if (!videoGallerySingle) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                if (videoGallerySingle) {
                    directFullVideoPicker.launch(Intent.createChooser(intent, "選擇手機系統相簿"))
                } else {
                    nativeVideoPicker.launch(Intent.createChooser(intent, "選擇手機系統相簿"))
                }
            },
            onDismiss = { showVideoGallery = false }
        )
    }

    if (pendingImportUris.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingImportUris = emptyList() },
            containerColor = CardBg,
            titleContentColor = TextPrimary,
            textContentColor = MutedText,
            title = { Text("🛡️ 專案隔離防混入提醒", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "目前專案「${state.timeline.projectName.ifBlank { "我的旅遊影片" }}」已有 ${state.videos.size} 支影片。\n" +
                        "您剛選取了 ${pendingImportUris.size} 支新素材，為避免不同趟旅程混在一起，建議建立獨立新專案！"
                )
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = {
                        val uris = pendingImportUris
                        pendingImportUris = emptyList()
                        vm.importVideosWithIsolation(uris, createNewProject = true)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = TealAccent, contentColor = Color(0xFF061318))
                ) {
                    Text("🆕 建立獨立新專案（推薦）", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val uris = pendingImportUris
                        pendingImportUris = emptyList()
                        vm.importVideosWithIsolation(uris, createNewProject = false)
                    }
                ) {
                    Text("➕ 併入目前專案", color = MutedText)
                }
            }
        )
    }

    if (showMusicLibrary) {
        com.travelaieditor.nativeapp.ui.NativeMusicLibraryDialog(
            onConfirm = { uri -> vm.importMusic(listOf(uri)) },
            onFallbackSystemPicker = {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "audio/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }
                nativeMusicPicker.launch(Intent.createChooser(intent, "選擇本機音檔"))
            },
            onDismiss = { showMusicLibrary = false }
        )
    }

    if (showAudioStudio) {
        com.travelaieditor.nativeapp.ui.AudioStudioBottomSheet(
            onDismiss = { showAudioStudio = false },
            onApplyMergedMp3ToProject = { uri ->
                vm.importMusic(listOf(uri))
                showAudioStudio = false
            }
        )
    }

    if (fullPreviewOpen && state.timeline.clips.isNotEmpty()) {
        FullSequencePreviewDialog(
            doc = state.timeline,
            onDismiss = { fullPreviewOpen = false }
        )
    }
}

// ============================================================================
// TAB 1: 素材精選 (Clean 2-subtab Hub: 匯入素材 | 四色精選)
// ============================================================================
@Composable
private fun MediaHubScreen(
    state: StudioUiState,
    subTab: Int,
    onChangeSubTab: (Int) -> Unit,
    onPickVideos: () -> Unit,
    onPickDirectFullVideo: () -> Unit,
    onImportRecentTrip: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onPickMusic: () -> Unit,
    onOpenAudioStudio: () -> Unit,
    onRemoveVideo: (String) -> Unit,
    onRemoveMusic: (String) -> Unit,
    onReanalyzeVideos: () -> Unit,
    onGoDirector: () -> Unit,
    onRenameProject: (String) -> Unit,
    onNewDraft: () -> Unit,
    onSelectDraft: (String) -> Unit,
    onDuplicateDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onToggleMust: (String) -> Unit,
    onToggleExclude: (String) -> Unit,
    onOverrideSubject: (String, com.travelaieditor.nativeapp.model.SubjectType, com.travelaieditor.nativeapp.model.PersonRole, String) -> Unit,
    onAppendToTimeline: (SelectClip) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            StudioSegmentedTabs(
                tabs = listOf("📥 匯入素材 (${state.videos.size})", "🎞️ 四色精選 (${state.selects.size})"),
                selectedIndex = subTab,
                onSelect = onChangeSubTab
            )
        }
        if (subTab == 0) {
            ImportSubScreen(
                state = state,
                onPickVideos = onPickVideos,
                onPickDirectFullVideo = onPickDirectFullVideo,
                onImportRecentTrip = onImportRecentTrip,
                onCancelAnalysis = onCancelAnalysis,
                onPickMusic = onPickMusic,
                onOpenAudioStudio = onOpenAudioStudio,
                onRemoveVideo = onRemoveVideo,
                onRemoveMusic = onRemoveMusic,
                onReanalyzeVideos = onReanalyzeVideos,
                onGoDirector = onGoDirector,
                onRenameProject = onRenameProject,
                onNewDraft = onNewDraft,
                onSelectDraft = onSelectDraft,
                onDuplicateDraft = onDuplicateDraft,
                onDeleteDraft = onDeleteDraft
            )
        } else {
            SelectsSubScreen(
                state = state,
                onToggleMust = onToggleMust,
                onToggleExclude = onToggleExclude,
                onOverrideSubject = onOverrideSubject,
                onAppendToTimeline = onAppendToTimeline
            )
        }
    }
}

@Composable
private fun ImportSubScreen(
    state: StudioUiState,
    onPickVideos: () -> Unit,
    onPickDirectFullVideo: () -> Unit,
    onImportRecentTrip: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onPickMusic: () -> Unit,
    onOpenAudioStudio: () -> Unit,
    onRemoveVideo: (String) -> Unit,
    onRemoveMusic: (String) -> Unit,
    onReanalyzeVideos: () -> Unit,
    onGoDirector: () -> Unit,
    onRenameProject: (String) -> Unit,
    onNewDraft: () -> Unit,
    onSelectDraft: (String) -> Unit,
    onDuplicateDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📂 多專案草稿箱（自動存檔）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                StudioPill(label = "＋ 新專案", selected = true, onClick = onNewDraft, accentColor = TealAccent)
            }
            if (state.drafts.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.drafts.forEach { d ->
                        val isCur = d.id == state.currentDraftId
                        val coverBmp = remember(d.coverThumbPath) {
                            d.coverThumbPath?.let { p -> try { android.graphics.BitmapFactory.decodeFile(p) } catch (_: Exception) { null } }
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCur) Color(0xFF19304C) else ElevBg)
                                .border(1.2.dp, if (isCur) BlueAccent else BorderCol, RoundedCornerShape(12.dp))
                                .clickable { if (!isCur) onSelectDraft(d.id) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (coverBmp != null) {
                                Image(
                                    bitmap = coverBmp.asImageBitmap(),
                                    contentDescription = d.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(30.dp).clip(RoundedCornerShape(6.dp))
                                )
                            }
                            Column {
                                Text(
                                    d.name.take(12),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCur) Color.White else TextPrimary
                                )
                                Text(
                                    "${d.clipCount}鏡 · ${d.totalPlaySec.toInt()}s",
                                    fontSize = 9.5.sp,
                                    color = if (isCur) TealAccent else MutedText
                                )
                            }
                            Text(
                                "📋",
                                fontSize = 11.sp,
                                modifier = Modifier.clickable { onDuplicateDraft(d.id) }
                            )
                            Text(
                                "✕",
                                fontSize = 11.sp,
                                color = if (isCur) Color(0xFFFFD4D4) else DangerRed,
                                modifier = Modifier.clickable { onDeleteDraft(d.id) }
                            )
                        }
                    }
                }
            }
        }

        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("匯入素材", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                StudioBadge(
                    text = "${state.videos.size} 支影片 · ${state.musicList.size} 首配樂",
                    color = TealAccent
                )
            }
            OutlinedTextField(
                value = state.timeline.projectName,
                onValueChange = onRenameProject,
                label = { Text("專案名稱", fontSize = 11.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            // v18.8 Clean 2-Hero Primary Actions + 3-Chip Aligned Utility Bar
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StudioGradientButton(text = "＋ 匯入旅遊影片", onClick = onPickVideos, modifier = Modifier.weight(1f), isTeal = false)
                StudioGradientButton(text = "🎵 選擇配樂", onClick = onPickMusic, modifier = Modifier.weight(1f), isTeal = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                StudioPill(
                    label = "⚡ 近72h",
                    selected = false,
                    onClick = onImportRecentTrip,
                    accentColor = AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = "🎬 直傳全片",
                    selected = false,
                    onClick = onPickDirectFullVideo,
                    accentColor = TealAccent,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = "🎧 音訊工坊",
                    selected = false,
                    onClick = onOpenAudioStudio,
                    accentColor = BlueAccent,
                    modifier = Modifier.weight(1f)
                )
            }
            if (state.analyzingMsg.isNotBlank()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)), color = TealAccent, trackColor = BgElev)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(state.analyzingMsg, fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    StudioPill(label = "⏹ 中止", selected = false, onClick = onCancelAnalysis, accentColor = DangerRed)
                }
            }
        }

        if (state.musicList.isNotEmpty()) {
            StudioCard {
                Text("配樂（${state.musicList.size} 首）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                state.musicList.forEach { m ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🎵 ${m.displayName}（${m.durationSec.toInt()}s · ${m.bpm.toInt()} BPM · 高潮 ${m.dropSec.toInt()}s）",
                            fontSize = 12.sp,
                            color = MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "🗑️",
                            fontSize = 13.sp,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clickable { onRemoveMusic(m.id) }
                        )
                    }
                }
            }
        }

        if (state.videos.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("已匯入毛片（${state.videos.size} 支）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    StudioPill(label = "🔄 重跑分析", selected = false, onClick = onReanalyzeVideos, accentColor = TealAccent)
                }
                StudioGradientButton(text = "AI 導演剪輯 →", onClick = onGoDirector, isTeal = true)
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 460.dp)
            ) {
                items(state.videos) { v ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardBottom)
                            .border(1.dp, BorderCol, RoundedCornerShape(14.dp))
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(94.dp).background(Color.Black)) {
                            if (v.thumbnail != null) {
                                Image(bitmap = v.thumbnail.asImageBitmap(), contentDescription = v.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xBB090B10))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                val vidQualityTag = when {
                                    v.qualityScore >= 0.72f -> "✨ 畫質佳"
                                    v.qualityScore >= 0.52f -> "👌 良好"
                                    else -> "⚠️ 偏弱"
                                }
                                Text(vidQualityTag, fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(v.displayName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${v.width}×${v.height} · ${"%.1f".format(v.durationSec)}s", fontSize = 11.sp, color = MutedText)
                            StudioPill(label = "🗑️ 移除", selected = false, onClick = { onRemoveVideo(v.id) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectsSubScreen(
    state: StudioUiState,
    onToggleMust: (String) -> Unit,
    onToggleExclude: (String) -> Unit,
    onOverrideSubject: (String, com.travelaieditor.nativeapp.model.SubjectType, com.travelaieditor.nativeapp.model.PersonRole, String) -> Unit,
    onAppendToTimeline: (SelectClip) -> Unit
) {
    var colorFilter by remember { mutableStateOf<ColorTag?>(null) }
    var aiQuickFilter by remember { mutableStateOf("all") } // all | protag | food | scenery | sign | audio
    var dynamicClusterFilter by remember { mutableStateOf("all") }
    var dayFilter by remember { mutableIntStateOf(0) }
    var highScoreOnly by remember { mutableStateOf(false) }
    var gradeFilter by remember { mutableStateOf<com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade?>(null) }
    var hideExcluded by remember { mutableStateOf(false) }
    var confirmOnly by remember { mutableStateOf(false) }
    val confirmNeedCount = remember(state.selects) { state.selects.count { it.needsUserConfirm && !it.excluded } }
    var sortByScore by remember { mutableStateOf(false) }
    var peekSelectId by remember { mutableStateOf<String?>(null) }

    val availableDays = remember(state.selects) {
        state.selects.map { it.dayIndex }.distinct().sorted()
    }
    val dynamicClusters = remember(state.selects) {
        state.selects
            .map { it.subClusterTag }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(12)
    }
    val gradeMap = remember(state.selects) {
        com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.computeStratifiedGrades(state.selects)
    }
    val filtered = remember(state.selects, gradeMap, colorFilter, aiQuickFilter, dynamicClusterFilter, dayFilter, highScoreOnly, gradeFilter, hideExcluded, confirmOnly, sortByScore) {
        state.selects
            .filter { colorFilter == null || it.colorTag == colorFilter }
            .filter { dynamicClusterFilter == "all" || it.subClusterTag == dynamicClusterFilter }
            .filter { s ->
                when (aiQuickFilter) {
                    "protag" -> s.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST ||
                        s.personRole == com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING ||
                        s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION
                    "food" -> s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.FOOD_SHOP ||
                        s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.SHOP_CAFE
                    "scenery" -> s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK ||
                        s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NATURE_SCENERY ||
                        s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER
                    "sign" -> s.detectedSignText.isNotBlank()
                    "audio" -> s.audioSceneTag == "laughter" || s.hasSpeech || s.audioSceneTag == "nature"
                    else -> true
                }
            }
            .filter { dayFilter == 0 || it.dayIndex == dayFilter }
            .filter { s -> gradeFilter == null || gradeMap[s.id] == gradeFilter }
            .filter { s ->
                if (!highScoreOnly) true else {
                    val g = gradeMap[s.id]
                    g == com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN ||
                        g == com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE
                }
            }
            .filter { !hideExcluded || !it.excluded }
            .filter { !confirmOnly || it.needsUserConfirm }
            .let { list ->
                if (sortByScore) list.sortedWith(
                    compareBy<SelectClip> { gradeMap[it.id]?.tierRank ?: 3 }
                        .thenByDescending { it.highlightScore }
                ) else list
            }
    }
    val peekSelect = state.selects.firstOrNull { it.id == peekSelectId }
    var filtersExpanded by remember { mutableStateOf(false) }
    val activeFilterCount = (if (colorFilter != null) 1 else 0) +
        (if (aiQuickFilter != "all") 1 else 0) +
        (if (dynamicClusterFilter != "all") 1 else 0) +
        (if (dayFilter != 0) 1 else 0) +
        (if (gradeFilter != null) 1 else 0) +
        (if (highScoreOnly) 1 else 0) +
        (if (hideExcluded) 1 else 0) +
        (if (confirmOnly) 1 else 0)

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // v14.3 Clean Collapsible Category Filter Header (collapsed by default for cleaner selects grid!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                StudioPill(
                    label = if (filtersExpanded) "🏷️ 收合分類篩選 ▴" else if (activeFilterCount > 0) "🏷️ 分類篩選 ($activeFilterCount) ▾" else "🏷️ 分類篩選 ▾",
                    selected = filtersExpanded || activeFilterCount > 0,
                    onClick = { filtersExpanded = !filtersExpanded },
                    accentColor = TealAccent
                )
                if (confirmNeedCount > 0) {
                    StudioPill(
                        label = "❓ 建議確認 ($confirmNeedCount)",
                        selected = confirmOnly,
                        onClick = { confirmOnly = !confirmOnly },
                        accentColor = AmberAccent
                    )
                }
                if (activeFilterCount > 0) {
                    StudioPill(
                        label = "✕ 清除",
                        selected = false,
                        onClick = {
                            colorFilter = null
                            aiQuickFilter = "all"
                            dynamicClusterFilter = "all"
                            dayFilter = 0
                            gradeFilter = null
                            highScoreOnly = false
                            hideExcluded = false
                            confirmOnly = false
                        },
                        accentColor = DangerRed
                    )
                }
            }
            Text(
                "顯示 ${filtered.size} / ${state.selects.size} 段",
                fontSize = 11.sp,
                color = MutedText,
                fontWeight = FontWeight.Medium
            )
        }
        if (filtersExpanded) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioPill(label = "全部 (${state.selects.size})", selected = colorFilter == null, onClick = { colorFilter = null })
                ColorTag.entries.forEach { tag ->
                    StudioPill(label = tag.label, selected = colorFilter == tag, onClick = { colorFilter = tag }, accentColor = Color(tag.hex))
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "all" to "🧠全部主體",
                    "protag" to "⭐只看主角",
                    "food" to "🍜美食探店",
                    "scenery" to "🏯風景建築",
                    "sign" to "🪧含招牌字",
                    "audio" to "😄歡笑人聲"
                ).forEach { (id, lbl) ->
                    StudioPill(
                        label = lbl,
                        selected = aiQuickFilter == id,
                        onClick = { aiQuickFilter = id },
                        accentColor = if (id == "protag") AmberAccent else TealAccent
                    )
                }
            }
            if (dynamicClusters.isNotEmpty()) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(
                        label = "🏷️ 本趟${dynamicClusters.size}子類",
                        selected = dynamicClusterFilter == "all",
                        onClick = { dynamicClusterFilter = "all" },
                        accentColor = BlueAccent
                    )
                    dynamicClusters.forEach { (tagName, cnt) ->
                        StudioPill(
                            label = "$tagName ($cnt)",
                            selected = dynamicClusterFilter == tagName,
                            onClick = { dynamicClusterFilter = if (dynamicClusterFilter == tagName) "all" else tagName },
                            accentColor = TealAccent
                        )
                    }
                }
            }
            // 6-Grade Quick Filter Row (細分池×拍攝日雙維分級快速篩選)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioPill(label = "全部等級", selected = gradeFilter == null && !highScoreOnly, onClick = { gradeFilter = null; highScoreOnly = false }, accentColor = TealAccent)
                listOf(
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN to ("👑S極好" to AmberAccent),
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE to ("🔥A很好" to TealAccent),
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT to ("✨B好" to BlueAccent),
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.C_RESERVE to ("👌C尚可" to Color(0xFFD1D5DB)),
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.T_TRANSIT to ("🚶T過場" to MutedText),
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.X_REJECT to ("⛔X不可用" to DangerRed)
                ).forEach { (g, pair) ->
                    val cnt = gradeMap.values.count { it == g }
                    StudioPill(
                        label = "${pair.first} ($cnt)",
                        selected = gradeFilter == g,
                        onClick = {
                            highScoreOnly = false
                            gradeFilter = if (gradeFilter == g) null else g
                        },
                        accentColor = pair.second
                    )
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioPill(
                    label = "👑 只看 S/A 級",
                    selected = highScoreOnly,
                    onClick = {
                        val next = !highScoreOnly
                        highScoreOnly = next
                        if (next) gradeFilter = null
                    },
                    accentColor = AmberAccent
                )
                StudioPill(label = if (hideExcluded) "✓ 隱藏廢片" else "隱藏廢片", selected = hideExcluded, onClick = { hideExcluded = !hideExcluded }, accentColor = DangerRed)
                StudioPill(label = if (sortByScore) "排序：分級優先" else "排序：時間", selected = sortByScore, onClick = { sortByScore = !sortByScore }, accentColor = TealAccent)
                if (availableDays.size > 1) {
                    StudioPill(label = "全部天數", selected = dayFilter == 0, onClick = { dayFilter = 0 })
                    availableDays.forEach { d ->
                        StudioPill(label = "Day $d", selected = dayFilter == d, onClick = { dayFilter = d }, accentColor = BlueAccent)
                    }
                }
            }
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
                items(filtered, key = { it.id }) { s ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (s.excluded) Color(0xFF0B0B0E) else CardBottom)
                            .border(if (s.mustInclude) 1.4.dp else 0.6.dp, if (s.mustInclude) AmberAccent else BorderCol, RoundedCornerShape(14.dp))
                            .clickable { peekSelectId = s.id }
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(108.dp).background(Color.Black)) {
                            if (s.thumbnail != null) {
                                Image(bitmap = s.thumbnail.asImageBitmap(), contentDescription = s.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            // Top-Left v16.2 Project-Relative 6-Grade Pyramid Badge (S極好 / A很好 / B好 / C尚可 / T過場 / X不可用)
                            val grade = gradeMap[s.id] ?: com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT
                            val (gradeBadgeTxt, gradeBadgeCol) = when (grade) {
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN -> "👑 S極好" to AmberAccent
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE -> "🔥 A很好" to TealAccent
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT -> "✨ B好" to BlueAccent
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.C_RESERVE -> "👌 C尚可" to Color(0xFFD1D5DB)
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.T_TRANSIT -> "🚶 T過場" to MutedText
                                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.X_REJECT -> "⛔ X不可用" to DangerRed
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color(0xCC090C12))
                                    .border(0.8.dp, gradeBadgeCol.copy(alpha = 0.75f), RoundedCornerShape(99.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(gradeBadgeTxt, fontSize = 9.5.sp, color = gradeBadgeCol, fontWeight = FontWeight.Bold)
                            }
                            // v22.2 Layer 4: Single Source of Truth AI Identity / Subject Badge (NEVER let OCR text override subjectType!)
                            val aiBadgeText = when {
                                s.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST -> "⭐主角"
                                else -> "${s.subjectType.icon}${s.subjectType.label.take(2)}"
                            }
                            val aiBadgeCol = when {
                                s.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT -> DangerRed
                                s.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST -> AmberAccent
                                else -> TealAccent
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color(0xCC090C12))
                                    .border(0.8.dp, aiBadgeCol.copy(alpha = 0.7f), RoundedCornerShape(99.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(aiBadgeText, fontSize = 9.sp, color = aiBadgeCol, fontWeight = FontWeight.Bold)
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
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(s.colorTag.hex)))
                                Text("${"%.1f".format(s.inSec)}s–${"%.1f".format(s.outSec)}s", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Text(s.summary, fontSize = 11.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioPill(label = if (s.mustInclude) "★必用" else "☆必用", selected = s.mustInclude, onClick = { onToggleMust(s.id) }, accentColor = AmberAccent, modifier = Modifier.weight(1f))
                                StudioPill(label = if (s.excluded) "恢復" else "排除", selected = s.excluded, onClick = { onToggleExclude(s.id) }, accentColor = DangerRed, modifier = Modifier.weight(1f))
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
            editorialGrade = gradeMap[peekSelect.id] ?: com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT,
            onToggleMust = { onToggleMust(peekSelect.id) },
            onToggleExclude = { onToggleExclude(peekSelect.id) },
            onAppendToTimeline = { onAppendToTimeline(peekSelect) },
            onOverrideSubject = { st, pr, customSub -> onOverrideSubject(peekSelect.id, st, pr, customSub) },
            onDismiss = { peekSelectId = null }
        )
    }
}

// ============================================================================
// TAB 2: 導演剪輯 (Spacious Story + Music + Filmstrip Timeline + Transitions)
// ============================================================================
@Composable
private fun DirectorTimelineScreen(
    state: StudioUiState,
    vm: StudioViewModel,
    onPickMusic: () -> Unit,
    onOpenFullPreview: () -> Unit,
    onGoGrading: () -> Unit
) {
    val doc = state.timeline
    var showAiNotes by remember { mutableStateOf(false) }
    var showAuditLog by remember { mutableStateOf(false) }
    var customCardOpen by remember { mutableStateOf(false) }
    var customInsertPos by remember { mutableStateOf("intro") }
    var customInsertExactIdx by remember { mutableIntStateOf(-1) }
    var trimModalClipIdx by remember { mutableStateOf<Int?>(null) }
    var transPickerTarget by remember { mutableStateOf<String?>(null) }
    var addClipOpen by remember { mutableStateOf(false) }
    var quickEditOverlayId by remember { mutableStateOf<String?>(null) }
    val activeLutFilter = remember(doc.lutId, doc.lutIntensity) { lutPreviewColorFilter(doc.lutId, doc.lutIntensity) }
    val customMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.insertCustomMediaNoAnalysis(uri, customInsertPos, exactIndex = customInsertExactIdx)
            customCardOpen = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 78.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
        // Quick Action Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("🎬 導演排程與時間軸", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                Text(
                    "${doc.clips.size} 顆鏡頭 · 總長 ${"%.1f".format(doc.totalPlaySec)}s · ${if (doc.muteAllOriginalAudio) "🔇 純配樂" else "🔊 含原音"}",
                    fontSize = 11.sp,
                    color = MutedText
                )
            }
            var guideOpen by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioPill(label = "📖 說明書", selected = false, onClick = { guideOpen = true }, accentColor = AmberAccent)
                if (doc.clips.isNotEmpty()) {
                    StudioPill(label = "🎨 調色 →", selected = false, onClick = onGoGrading)
                }
            }
            if (guideOpen) {
                com.travelaieditor.nativeapp.ui.DirectorFieldGuideSheet(
                    onApplySignature = { vm.applySignatureTravelRecipe() },
                    onApplyReels = { vm.applyReelsHighEnergyRecipe() },
                    onApplyHealing = { vm.applyCinematicHealingRecipe() },
                    onDismiss = { guideOpen = false }
                )
            }
        }

        // Step 1 (Music + Beat Anchors) & Step 2 (AI Director + 6-Stage Review)
        DirectorAndMusicPanel(state = state, vm = vm, onPickMusic = onPickMusic)

        // CapCut-Style 3-Track Visual Timeline Card (🎬 Video + 🎵 Audio + ✨ Text)
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🎞️ 時間軸", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    StudioPill(
                        label = "👑 封面",
                        selected = false,
                        onClick = {
                            val topCovers = com.travelaieditor.nativeapp.engine.EditorBrain.pickTopCoverCandidates(state.selects, 3)
                            if (topCovers.isEmpty()) {
                                vm.notify("請先匯入並分析素材")
                            } else {
                                val names = topCovers.mapIndexed { idx, s -> "#${idx + 1} ${s.subClusterTag.ifBlank { s.displayName.take(10) }} (NIMA ${"%.1f".format(s.nimaScore10)})" }.joinToString(" · ")
                                vm.notify("👑 推薦封面 Top 3：$names")
                            }
                        },
                        accentColor = AmberAccent
                    )
                    StudioPill(label = "＋色片", selected = false, onClick = { customCardOpen = true }, accentColor = AmberAccent)
                    StudioPill(label = "＋補鏡", selected = true, onClick = { addClipOpen = true }, accentColor = BlueAccent)
                    if (doc.directorNote.isNotBlank()) {
                        StudioPill(label = if (showAiNotes) "收起" else "筆記", selected = showAiNotes, onClick = { showAiNotes = !showAiNotes }, accentColor = TealAccent)
                    }
                }
            }

            if (doc.ratioReport.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0E1B24))
                        .border(1.dp, Color(0xFF1F4E5F), RoundedCornerShape(10.dp))
                        .clickable { if (doc.reviewAuditLog.isNotEmpty()) showAuditLog = !showAuditLog }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(doc.ratioReport, fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (doc.reviewAuditLog.isNotEmpty()) {
                            Text(if (showAuditLog) "▲ 履歷" else "▼ 履歷", fontSize = 10.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showAuditLog && doc.reviewAuditLog.isNotEmpty()) {
                        HorizontalDivider(color = Color(0xFF1F4E5F), thickness = 0.7.dp)
                        doc.reviewAuditLog.forEach { logLine ->
                            Text(logLine, fontSize = 10.sp, color = TextPrimary)
                        }
                    }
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
            }

            if (doc.clips.isEmpty()) {
                Text("尚無時間軸鏡頭，請點上方「✨ 啟動 AI 專業剪輯大腦」自動排程。", fontSize = 12.sp, color = MutedText)
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TransitionChip(
                                label = "片頭\n${StudioCatalogs.transitionById(doc.introTransition).name.take(4)}" +
                                    if (doc.introTransition != "hard_cut") "\n${"%.1f".format(doc.introTransitionDurSec)}s" else "",
                                active = doc.introTransition != "hard_cut",
                                onClick = { transPickerTarget = "intro" }
                            )
                            StudioPill(
                                label = "＋色片",
                                selected = false,
                                onClick = {
                                    customInsertPos = "intro"
                                    customInsertExactIdx = 0
                                    customCardOpen = true
                                },
                                accentColor = AmberAccent
                            )
                        }
                    }

                    itemsIndexed(doc.clips) { idx, clip ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (idx > 0) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TransitionChip(
                                        label = StudioCatalogs.transitionById(clip.transitionIn).name.take(4) +
                                            if (clip.transitionIn != "hard_cut") "\n${"%.1f".format(clip.transitionDurSec)}s" else "",
                                        active = clip.transitionIn != "hard_cut",
                                        onClick = { transPickerTarget = idx.toString() }
                                    )
                                    StudioPill(
                                        label = "＋",
                                        selected = false,
                                        onClick = {
                                            customInsertPos = "playhead"
                                            customInsertExactIdx = idx
                                            customCardOpen = true
                                        },
                                        accentColor = AmberAccent
                                    )
                                }
                            }
                            val isSelected = idx == state.selectedClipIdx
                            Column(
                                modifier = Modifier
                                    .width(132.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(if (isSelected) Color(0xFF152936) else BgElev)
                                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) TealAccent else BorderCol, RoundedCornerShape(13.dp))
                                    .clickable {
                                        vm.selectClip(idx)
                                        trimModalClipIdx = idx
                                    }
                            ) {
                                Box(modifier = Modifier.fillMaxWidth().height(80.dp).background(Color.Black)) {
                                    if (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.SOLID_COLOR ||
                                        clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(Color(clip.bgColorStartHex), Color(clip.bgColorEndHex))
                                                    )
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                clip.cardTitle.ifBlank { clip.displayName },
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 2
                                            )
                                        }
                                    } else if (clip.thumbnail != null) {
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
                                        Text("#${idx + 1}${if (clip.locked) " 🔒" else ""}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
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
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color(clip.colorTag.hex)))
                                        Text("${clip.lightingMood.icon}${clip.shotScale.label}", fontSize = 10.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        if (clip.speedRamp != "none") Text("⚡", fontSize = 10.sp)
                                        else if (clip.speed != 1.0f) Text("${clip.speed}x", fontSize = 10.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                                    }
                                    Text(
                                        if (clip.actLabel.isNotBlank()) clip.actLabel else clip.displayName,
                                        fontSize = 10.sp,
                                        color = if (clip.actLabel.isNotBlank()) TealAccent else MutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (clip.matchedCueTier.isNotBlank()) {
                                        val tierShort = when {
                                            clip.matchedCueTier.startsWith("S_") -> "🔥S級"
                                            clip.matchedCueTier.startsWith("A_") -> "🎯A級"
                                            else -> "🥁B級"
                                        }
                                        Text(
                                            "$tierShort · ±${clip.cutErrorMs}ms",
                                            fontSize = 9.sp,
                                            color = if (clip.cutErrorMs <= 80) TealAccent else AmberAccent,
                                            maxLines = 1
                                        )
                                    }
                                    if (idx == state.selectedClipIdx) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "⬅",
                                                fontSize = 11.sp,
                                                color = if (idx > 0) TealAccent else MutedText,
                                                modifier = Modifier.clickable(enabled = idx > 0) { vm.moveClip(idx, idx - 1) }.padding(horizontal = 4.dp)
                                            )
                                            Text(
                                                if (clip.locked) "🔒" else "軟鏡",
                                                fontSize = 9.sp,
                                                color = if (clip.locked) AmberAccent else MutedText
                                            )
                                            Text(
                                                "➡",
                                                fontSize = 11.sp,
                                                color = if (idx < doc.clips.lastIndex) TealAccent else MutedText,
                                                modifier = Modifier.clickable(enabled = idx < doc.clips.lastIndex) { vm.moveClip(idx, idx + 1) }.padding(horizontal = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TransitionChip(
                                label = "片尾\n${StudioCatalogs.transitionById(doc.outroTransition).name.take(4)}" +
                                    if (doc.outroTransition != "hard_cut") "\n${"%.1f".format(doc.outroTransitionDurSec)}s" else "",
                                active = doc.outroTransition != "hard_cut",
                                onClick = { transPickerTarget = "outro" }
                            )
                            StudioPill(
                                label = "＋色片",
                                selected = false,
                                onClick = {
                                    customInsertPos = "outro"
                                    customInsertExactIdx = doc.clips.size
                                    customCardOpen = true
                                },
                                accentColor = AmberAccent
                            )
                        }
                    }
                }
            }

            // ===== TRACK 2: 🎵 AUDIO TRACK (CapCut-Style) =====
            val activeMusic = doc.musicPlan.musicItem
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xFF0D2026))
                    .border(1.dp, Color(0xFF1B4D59), RoundedCornerShape(11.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (doc.musicPlan.segments.isNotEmpty()) {
                            "🎵 音軌：🔗 ${doc.musicPlan.segments.size} 段串接配樂"
                        } else if (activeMusic != null) {
                            val aCnt = doc.musicPlan.userAnchors.size
                            "🎵 音軌：${activeMusic.displayName.take(14)}" + if (aCnt > 0) " · 📍${aCnt}錨" else ""
                        } else "🎵 音軌：尚未加入配樂",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                // v8.1 High-Res Audio Waveform for ACTIVE Selected Segment (shows true red S-tier / gold A-tier / teal normal!)
                if (activeMusic != null && (activeMusic.lufsCurve.isNotEmpty() || activeMusic.energyCurve.isNotEmpty())) {
                    val segStart = doc.musicPlan.startOffsetSec.coerceIn(0f, activeMusic.durationSec)
                    val segDur = doc.totalPlaySec.coerceIn(10f, (activeMusic.durationSec - segStart).coerceAtLeast(10f))
                    val segEnd = (segStart + segDur).coerceAtMost(activeMusic.durationSec)
                    val bars = remember(activeMusic.id, activeMusic.lufsCurve.size, segStart, segEnd) {
                        val src = if (activeMusic.lufsCurve.size >= 16) activeMusic.lufsCurve else activeMusic.energyCurve
                        val hz = if (activeMusic.lufsCurve.size >= 16) 4f else 1f
                        val iStart = (segStart * hz).toInt().coerceIn(0, src.lastIndex)
                        val iEnd = (segEnd * hz).toInt().coerceIn(iStart, src.lastIndex)
                        val span = (iEnd - iStart + 1).coerceAtLeast(1)
                        List(48) { b ->
                            val idx = (iStart + (b * span) / 48).coerceIn(0, src.lastIndex)
                            src[idx].coerceIn(0.10f, 1f)
                        }
                    }
                    val cuesInWindow = remember(activeMusic.id, activeMusic.cutCues.size, segStart, segEnd) {
                        activeMusic.cutCues.filter { it.timeSec in segStart..segEnd }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(22.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        val barStepSec = segDur / 48f
                        bars.forEachIndexed { bIdx, hVal ->
                            val barSec = segStart + bIdx * barStepSec
                            val nearS = cuesInWindow.any { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.S_CLIMAX && kotlin.math.abs(it.timeSec - barSec) <= barStepSec * 0.65f }
                            val nearA = cuesInWindow.any { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.A_PHRASE && kotlin.math.abs(it.timeSec - barSec) <= barStepSec * 0.45f }
                            val barColor = when {
                                nearS -> Color(0xFFFF5C72) // Red/Coral = S-tier Drop/Stutter/Climax
                                nearA -> AmberAccent       // Gold = A-tier Bar-1 Downbeat / Vocal Phrase
                                else -> TealAccent.copy(alpha = 0.68f)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(hVal)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(barColor)
                            )
                        }
                    }
                    Text(
                        "🔴 S級高潮/頓點(${cuesInWindow.count { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.S_CLIMAX }}) · 🟡 A級重拍(${cuesInWindow.count { it.tier == com.travelaieditor.nativeapp.model.CutCueTier.A_PHRASE }}) · 本段 ${"%.0f".format(segStart)}s→${"%.0f".format(segEnd)}s",
                        fontSize = 9.sp,
                        color = MutedText
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "",
                        fontSize = 1.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        StudioPill(
                            label = if (doc.muteAllOriginalAudio) "🔇原音關" else "🔊原音開",
                            selected = doc.muteAllOriginalAudio,
                            onClick = { vm.updateTimeline { it.copy(muteAllOriginalAudio = !it.muteAllOriginalAudio) } },
                            accentColor = DangerRed
                        )
                        StudioPill(
                            label = if (activeMusic == null) "＋ 配樂" else "換歌",
                            selected = activeMusic == null,
                            onClick = onPickMusic,
                            accentColor = TealAccent
                        )
                        if (activeMusic != null) {
                            StudioPill(
                                label = "✕",
                                selected = false,
                                onClick = {
                                    vm.updateTimeline { it.copy(musicPlan = it.musicPlan.copy(musicItem = null, segments = emptyList(), userAnchors = emptyList())) }
                                },
                                accentColor = DangerRed
                            )
                        }
                    }
                }
                if (activeMusic != null) {
                    val mStart = doc.musicPlan.startOffsetSec
                    val mEnd = (mStart + kotlin.math.max(5f, doc.totalPlaySec)).coerceAtMost(activeMusic.durationSec)
                    Text(
                        "區段 %d:%02d → %d:%02d · %d BPM · 音量 %d%%".format(
                            mStart.toInt() / 60, mStart.toInt() % 60,
                            mEnd.toInt() / 60, mEnd.toInt() % 60,
                            activeMusic.bpm.toInt(),
                            (doc.musicPlan.musicGain * 100).toInt()
                        ),
                        fontSize = 10.sp,
                        color = MutedText
                    )
                }
            }

            // ===== TRACK 3: ✨ TEXT OVERLAY TRACK (CapCut-Style) =====
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xFF1F162A))
                    .border(1.dp, Color(0xFF4C3370), RoundedCornerShape(11.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "✨ 文字軌（${doc.overlays.size} 層字卡）",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AmberAccent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        StudioPill(
                            label = "＋ 新增字卡",
                            selected = true,
                            onClick = {
                                val newLayer = com.travelaieditor.nativeapp.model.TextOverlayLayer(
                                    text = "旅途美好瞬間",
                                    posXPct = 50f,
                                    posYPct = 76f
                                )
                                vm.updateTimeline { cur -> cur.copy(overlays = cur.overlays + newLayer) }
                                vm.selectOverlay(newLayer.id)
                                quickEditOverlayId = newLayer.id
                            },
                            accentColor = AmberAccent
                        )
                        StudioPill(
                            label = "🎨 畫布",
                            selected = false,
                            onClick = onGoGrading
                        )
                    }
                }
                if (doc.overlays.isEmpty()) {
                    Text("點「＋ 新增字卡」可直接修改文字、大小、字型、顏色與位置！", fontSize = 10.sp, color = MutedText)
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        doc.overlays.forEach { ov ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF2B2040))
                                    .border(1.dp, if (ov.enabled) AmberAccent else BorderCol, RoundedCornerShape(8.dp))
                                    .clickable {
                                        vm.selectOverlay(ov.id)
                                        quickEditOverlayId = ov.id
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(ov.colorHex)))
                                Text(
                                    ov.text.replace("\n", " ").take(10).ifBlank { "空白字卡" } +
                                        if (ov.durationSec > 0.05f) " (${"%.0f".format(ov.durationSec)}s)" else "",
                                    fontSize = 11.sp,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "✕",
                                    fontSize = 11.sp,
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
            }
        }
        if (state.selectedClipIdx in doc.clips.indices) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioPill(
                    label = "🥁 選中鏡 -1 拍",
                    selected = false,
                    onClick = { vm.nudgeClipByBeat(state.selectedClipIdx, -1) },
                    accentColor = BlueAccent,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = "🥁 選中鏡 +1 拍",
                    selected = false,
                    onClick = { vm.nudgeClipByBeat(state.selectedClipIdx, 1) },
                    accentColor = TealAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(104.dp))
        }

        // v23.1 Sticky Obsidian Frosted Action Bar (No Overlap + Carbon Glass!)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xEE0D0D12))
                .border(0.6.dp, BorderStrong, RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioGradientButton(
                text = if (state.isReviewingDirector) "🧠 AI 審片中..." else "🧠 AI 審片",
                onClick = { vm.runAiDirector(nextVariation = false) },
                enabled = !state.isReviewingDirector,
                modifier = Modifier.weight(1.3f),
                isTeal = true
            )
            StudioPill(
                label = "🎲 變奏",
                selected = false,
                onClick = { if (!state.isReviewingDirector) vm.runAiDirector(nextVariation = true) },
                accentColor = BlueAccent,
                modifier = Modifier.weight(0.85f)
            )
            StudioPill(
                label = "▶ 預覽",
                selected = doc.clips.isNotEmpty(),
                onClick = { if (doc.clips.isNotEmpty()) onOpenFullPreview() },
                accentColor = BlueAccent,
                modifier = Modifier.weight(0.85f)
            )
        }
    }

    val editingIdx = trimModalClipIdx
    if (editingIdx != null && editingIdx in doc.clips.indices) {
        val editingClip = doc.clips[editingIdx]
        val alts = vm.getSameSceneAlternates(editingClip)
        val clipStartInTl = remember(doc, editingIdx) {
            doc.clips.take(editingIdx).sumOf {
                com.travelaieditor.nativeapp.engine.VideoExporter.effectiveExportDurationSec(it, doc, safeMode = false).toDouble()
            }.toFloat()
        }
        val beatCues = remember(doc.musicPlan, state.musicList, doc.targetDurationSec, doc.totalPlaySec) {
            val spanSec = kotlin.math.max(doc.totalPlaySec, doc.targetDurationSec.toFloat()) + 10f
            val unified = com.travelaieditor.nativeapp.engine.BeatCutPlannerV7.buildTimelineCues(doc, state.musicList, spanSec)
            unified.map { c ->
                val lbl = when (c.kind) {
                    "user_anchor" -> "📍錨點"
                    "pause_stutter", "stutter_return" -> "🎯頓點"
                    "dynamic_shift", "drop_impact", "section_splice" -> "📈轉折"
                    "downbeat", "strong_downbeat" -> "🥁重拍"
                    else -> "🎵節拍"
                }
                c.timeSec to lbl
            }
        }
        ClipTrimBottomSheet(
            clip = editingClip,
            clipIdx = editingIdx,
            totalClips = doc.clips.size,
            sameSceneAltCount = alts.size,
            sameSceneAlts = alts,
            clipStartInTimelineSec = clipStartInTl,
            musicBeatCues = beatCues,
            onDismiss = { trimModalClipIdx = null },
            onUpdateClip = { updated ->
                vm.learnFromManualTrim(editingClip, updated)
                vm.updateTimeline { cur ->
                    cur.copy(clips = cur.clips.mapIndexed { i, c -> if (i == editingIdx) updated else c })
                }
            },
            onSwapAlternate = { vm.swapClipWithAlternate(editingIdx) },
            onPickSpecificAlternate = { chosen ->
                vm.swapClipWithSpecificSelect(editingIdx, chosen)
                trimModalClipIdx = null
            },
            onSplitClip = {
                vm.splitClipInTwo(editingIdx)
                trimModalClipIdx = null
            },
            onSyncColorToScene = { vm.applyColorToSameScene(editingIdx) },
            onMovePrev = {
                if (editingIdx > 0) {
                    vm.moveClip(editingIdx, editingIdx - 1)
                    trimModalClipIdx = editingIdx - 1
                    vm.selectClip(editingIdx - 1)
                }
            },
            onMoveNext = {
                if (editingIdx < doc.clips.lastIndex) {
                    vm.moveClip(editingIdx, editingIdx + 1)
                    trimModalClipIdx = editingIdx + 1
                    vm.selectClip(editingIdx + 1)
                }
            },
            onRemove = {
                vm.learnFromManualDelete(editingClip)
                vm.updateTimeline { cur -> cur.copy(clips = cur.clips.filterIndexed { i, _ -> i != editingIdx }) }
                trimModalClipIdx = null
            }
        )
    }

    // v6.2 Solid Color / Gradient (with Custom HSV Color Picker + Linked Text Track!) / Custom Media Dialog
    if (customCardOpen) {
        var selectedPreset by remember { mutableStateOf(StudioCatalogs.SOLID_CARD_PRESETS.first()) }
        var useCustomColor by remember { mutableStateOf(false) }
        var isGradientMode by remember { mutableStateOf(false) }
        var hue1 by remember { mutableFloatStateOf(215f) }
        var sat1 by remember { mutableFloatStateOf(0.55f) }
        var val1 by remember { mutableFloatStateOf(0.18f) }
        var hue2 by remember { mutableFloatStateOf(28f) }
        var sat2 by remember { mutableFloatStateOf(0.65f) }
        var val2 by remember { mutableFloatStateOf(0.42f) }
        var cardDurSec by remember { mutableFloatStateOf(2.5f) }
        var cardTitle by remember { mutableStateOf(doc.openingTitle.ifBlank { doc.projectName }) }
        var cardSub by remember { mutableStateOf("") }
        var linkTextTrack by remember { mutableStateOf(true) }

        val customStartHex = android.graphics.Color.HSVToColor(floatArrayOf(hue1, sat1, val1)).toLong() and 0xFFFFFFFFL
        val customEndHex = if (isGradientMode) {
            android.graphics.Color.HSVToColor(floatArrayOf(hue2, sat2, val2)).toLong() and 0xFFFFFFFFL
        } else customStartHex
        val previewStart = if (useCustomColor) customStartHex else selectedPreset.startColorHex
        val previewEnd = if (useCustomColor) customEndHex else selectedPreset.endColorHex

        AlertDialog(
            onDismissRequest = { customCardOpen = false },
            containerColor = CardBottom,
            title = { Text("🎨 插入純色／漸層幕或自訂免分析片", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Live Color / Gradient Preview Box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(Color(previewStart), Color(previewEnd))))
                            .border(1.dp, BorderStrong, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (cardTitle.isNotBlank()) Text(cardTitle, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            if (cardSub.isNotBlank()) Text(cardSub, fontSize = 10.sp, color = Color(0xFFE2E8F0))
                        }
                    }

                    Text(
                        if (customInsertExactIdx >= 0) "插入位置：第 #${customInsertExactIdx + 1} 鏡位置" else "插入位置",
                        fontSize = 11.sp,
                        color = TealAccent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("intro" to "🎬 片頭", "playhead" to "✂️ 播放頭後", "outro" to "🏁 片尾").forEach { (k, lbl) ->
                            StudioPill(
                                label = lbl,
                                selected = customInsertExactIdx < 0 && customInsertPos == k,
                                onClick = {
                                    customInsertPos = k
                                    customInsertExactIdx = -1
                                },
                                accentColor = TealAccent
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioPill(label = "預設質感幕", selected = !useCustomColor, onClick = { useCustomColor = false }, accentColor = AmberAccent)
                        StudioPill(label = "🎨 自訂色輪調色", selected = useCustomColor, onClick = { useCustomColor = true }, accentColor = TealAccent)
                    }

                    if (!useCustomColor) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StudioCatalogs.SOLID_CARD_PRESETS.forEach { preset ->
                                StudioPill(
                                    label = preset.label,
                                    selected = selectedPreset.id == preset.id,
                                    onClick = { selectedPreset = preset },
                                    accentColor = AmberAccent
                                )
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StudioPill(label = "純色幕", selected = !isGradientMode, onClick = { isGradientMode = false }, accentColor = BlueAccent)
                            StudioPill(label = "雙色漸層幕", selected = isGradientMode, onClick = { isGradientMode = true }, accentColor = AmberAccent)
                        }
                        Text("主色 色相 ${hue1.toInt()}° · 飽和 ${(sat1 * 100).toInt()}% · 亮度 ${(val1 * 100).toInt()}%", fontSize = 10.sp, color = MutedText)
                        Slider(value = hue1, onValueChange = { hue1 = it }, valueRange = 0f..360f)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Slider(value = sat1, onValueChange = { sat1 = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f))
                            Slider(value = val1, onValueChange = { val1 = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f))
                        }
                        if (isGradientMode) {
                            Text("漸層尾色 色相 ${hue2.toInt()}° · 飽和 ${(sat2 * 100).toInt()}% · 亮度 ${(val2 * 100).toInt()}%", fontSize = 10.sp, color = MutedText)
                            Slider(value = hue2, onValueChange = { hue2 = it }, valueRange = 0f..360f)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Slider(value = sat2, onValueChange = { sat2 = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f))
                                Slider(value = val2, onValueChange = { val2 = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    Text("停留秒數：${"%.1f".format(cardDurSec)} 秒", fontSize = 11.sp, color = TextPrimary)
                    Slider(
                        value = cardDurSec,
                        onValueChange = { cardDurSec = (it * 2f).toInt() / 2f },
                        valueRange = 1.0f..8.0f
                    )

                    OutlinedTextField(
                        value = cardTitle,
                        onValueChange = { cardTitle = it },
                        label = { Text("色片大標（可留空）", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cardSub,
                        onValueChange = { cardSub = it },
                        label = { Text("色片副標／日期地點（可留空）", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    StudioPill(
                        label = if (linkTextTrack) "✓ 同步加入文字軌字卡（可在畫布自由拖曳改字型）" else "直接燒錄在色片中央",
                        selected = linkTextTrack,
                        onClick = { linkTextTrack = !linkTextTrack },
                        accentColor = TealAccent,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider(color = BorderCol)
                    StudioGradientButton(
                        text = "📌 或選取自訂圖片／影片（免分析整片直插）",
                        onClick = { customMediaPicker.launch(arrayOf("video/*", "image/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        isTeal = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.insertSolidOrGradientCard(
                            preset = selectedPreset,
                            durationSec = cardDurSec,
                            title = cardTitle,
                            subtitle = cardSub,
                            position = customInsertPos,
                            exactIndex = customInsertExactIdx,
                            customStartColorHex = if (useCustomColor) customStartHex else null,
                            customEndColorHex = if (useCustomColor) customEndHex else null,
                            isGradientOverride = if (useCustomColor) isGradientMode else null,
                            addLinkedTextOverlay = linkTextTrack
                        )
                        customInsertExactIdx = -1
                        customCardOpen = false
                    }
                ) {
                    Text("✓ 插入色片", color = TealAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    customInsertExactIdx = -1
                    customCardOpen = false
                }) {
                    Text("取消", color = MutedText)
                }
            }
        )
    }

    transPickerTarget?.let { target ->
        val currentTransId = when (target) {
            "intro" -> doc.introTransition
            "outro" -> doc.outroTransition
            else -> doc.clips.getOrNull(target.toIntOrNull() ?: -1)?.transitionIn ?: "hard_cut"
        }
        val currentTransDur = when (target) {
            "intro" -> doc.introTransitionDurSec
            "outro" -> doc.outroTransitionDurSec
            else -> doc.clips.getOrNull(target.toIntOrNull() ?: -1)?.transitionDurSec ?: 0.60f
        }
        val sheetTitle = when (target) {
            "intro" -> "選擇片頭進場轉場與時長"
            "outro" -> "選擇片尾退場轉場與時長"
            else -> "選擇鏡頭 #${(target.toIntOrNull() ?: 0) + 1} 轉場特效與時長"
        }
        TransitionPickerSheet(
            title = sheetTitle,
            currentId = currentTransId,
            currentDurSec = currentTransDur,
            onPick = { pickedId, pickedDur ->
                vm.recordTransitionChoice(pickedId)
                vm.updateTimeline { cur ->
                    when (target) {
                        "intro" -> cur.copy(introTransition = pickedId, introTransitionDurSec = pickedDur)
                        "outro" -> cur.copy(outroTransition = pickedId, outroTransitionDurSec = pickedDur)
                        else -> {
                            val idx = target.toIntOrNull() ?: -1
                            cur.copy(clips = cur.clips.mapIndexed { i, c ->
                                if (i == idx) c.copy(transitionIn = pickedId, transitionDurSec = pickedDur, locked = true) else c
                            })
                        }
                    }
                }
                transPickerTarget = null
            },
            onApplyToAllSceneChanges = { pickedId, pickedDur ->
                vm.recordTransitionChoice(pickedId)
                vm.applyTransitionToAllSceneChanges(pickedId, pickedDur)
                transPickerTarget = null
            },
            onResetAllHardCut = {
                vm.resetAllTransitionsToHardCut()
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

    val editingOv = doc.overlays.firstOrNull { it.id == quickEditOverlayId }
    if (editingOv != null) {
        QuickOverlayEditBottomSheet(
            overlay = editingOv,
            maxFilmSec = doc.totalPlaySec.coerceAtLeast(15f),
            onUpdate = { updated ->
                vm.updateTimeline { cur ->
                    cur.copy(overlays = cur.overlays.map { if (it.id == updated.id) updated else it })
                }
            },
            onDelete = {
                vm.updateTimeline { cur -> cur.copy(overlays = cur.overlays.filterNot { it.id == editingOv.id }) }
                quickEditOverlayId = null
            },
            onOpenLargeCanvas = {
                quickEditOverlayId = null
                onGoGrading()
            },
            onDismiss = { quickEditOverlayId = null }
        )
    }
}

// ============================================================================
// TAB 3: 調色字卡 (DEDICATED Large Live Monitor + 20 LUTs + 33 Fonts Overlays!)
// ============================================================================
@Composable
private fun ColorAndTextStudioScreen(
    state: StudioUiState,
    vm: StudioViewModel,
    onOpenFullPreview: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val doc = state.timeline
    var showSafeZone by remember { mutableStateOf(true) }
    var compareMode by remember { mutableIntStateOf(0) } // 0: LUT, 1: 50/50 Split, 2: Original
    var snapLineXPct by remember { mutableStateOf<Float?>(null) }
    var snapLineYPct by remember { mutableStateOf<Float?>(null) }
    var snapHudText by remember { mutableStateOf("") }
    var lastOverlayGestureMs by remember { mutableStateOf(0L) }
    val overlaySizes = remember { mutableStateMapOf<String, IntSize>() }
    var stageSize by remember { mutableStateOf(IntSize(1, 1)) }

    // Auto-clear magnetic guide lines & commit draft save cleanly 450ms after finger gesture ends
    LaunchedEffect(lastOverlayGestureMs) {
        if (lastOverlayGestureMs > 0L) {
            kotlinx.coroutines.delay(450L)
            snapLineXPct = null
            snapLineYPct = null
            snapHudText = ""
            vm.commitDraftSave()
        }
    }

    val activeClip = doc.clips.getOrNull(state.selectedClipIdx) ?: doc.clips.firstOrNull()
    val activeLutFilter = remember(
        doc.lutId, doc.lutIntensity, activeClip?.exposure, activeClip?.contrast, activeClip?.warmth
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
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // LARGE DEDICATED MONITOR FOR COLOR GRADING & DRAGGABLE/PINCHABLE OVERLAYS
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("🎨 色彩與字卡構圖台", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Text("單指拖曳六向磁吸 · 雙指捏合縮放字卡", fontSize = 10.sp, color = MutedText)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val compareLabel = when (compareMode) {
                        0 -> "🎨 濾鏡"
                        1 -> "◧ 對比"
                        else -> "👁️ 原片"
                    }
                    StudioPill(label = compareLabel, selected = compareMode != 2, onClick = { compareMode = (compareMode + 1) % 3 }, accentColor = TealAccent)
                    StudioPill(label = "📐", selected = showSafeZone, onClick = { showSafeZone = !showSafeZone }, accentColor = BlueAccent)
                    if (doc.clips.isNotEmpty()) {
                        StudioPill(label = "▶", selected = true, onClick = onOpenFullPreview, accentColor = BlueAccent)
                    }
                }
            }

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
                            if (isVert) Modifier.height(340.dp).aspectRatio(9f / 16f)
                            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(1.dp, BorderStrong, RoundedCornerShape(12.dp))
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
                            0 -> Image(bitmap = bmp, contentDescription = activeClip.displayName, contentScale = ContentScale.Crop, colorFilter = activeLutFilter, modifier = Modifier.fillMaxSize().then(zoomMod))
                            1 -> {
                                Image(bitmap = bmp, contentDescription = "LUT", contentScale = ContentScale.Crop, colorFilter = activeLutFilter, modifier = Modifier.fillMaxSize().then(zoomMod))
                                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(0.5f).align(Alignment.CenterStart).clipToBounds()) {
                                    Image(bitmap = bmp, contentDescription = "Orig", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxHeight().fillMaxWidth(2f).then(zoomMod))
                                }
                                Box(modifier = Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(TealAccent))
                                Text("原片", fontSize = 9.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xAA000000)).padding(horizontal = 5.dp, vertical = 2.dp))
                                Text("濾鏡", fontSize = 9.sp, color = TealAccent, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xAA000000)).padding(horizontal = 5.dp, vertical = 2.dp))
                            }
                            else -> Image(bitmap = bmp, contentDescription = activeClip.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(zoomMod))
                        }
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("請先至「🎬 導演剪輯」啟動 AI 排程", color = MutedText, fontSize = 12.sp, textAlign = TextAlign.Center)
                        }
                    }

                    if (showSafeZone && isVert) {
                        Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp).background(Color(0x18F87171)).border(1.dp, Color(0x55F87171)))
                        Box(modifier = Modifier.align(Alignment.CenterEnd).width(34.dp).height(130.dp).background(Color(0x14F87171)).border(0.5.dp, Color(0x44F87171)))
                    }

                    if (doc.subtitleMode != SubtitleMode.OFF && doc.openingTitle.isNotBlank()) {
                        val titleFontFam = remember(doc.mainFontId) {
                            FontFamily(TextOverlayRenderer.resolveTypeface(context, doc.mainFontId, true))
                        }
                        Text(
                            text = doc.openingTitle,
                            color = Color.White,
                            fontFamily = titleFontFam,
                            fontWeight = FontWeight.Bold,
                            fontSize = (14f * doc.subtitleScale).sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp, start = 10.dp, end = 10.dp)
                        )
                    }

                    snapLineXPct?.let { xPct ->
                        val lineX = (stageSize.width * (xPct / 100f)).roundToInt()
                        Box(modifier = Modifier.offset { IntOffset(lineX, 0) }.width(1.5.dp).fillMaxHeight().background(if (xPct == 50f) TealAccent else SkyAccent))
                    }
                    snapLineYPct?.let { yPct ->
                        val lineY = (stageSize.height * (yPct / 100f)).roundToInt()
                        Box(modifier = Modifier.offset { IntOffset(0, lineY) }.fillMaxWidth().height(1.5.dp).background(if (yPct == 50f) TealAccent else SkyAccent))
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

                    val bottomEdgeTarget = if (showSafeZone && isVert) 78f else 92f
                    doc.overlays.filter { it.enabled && it.text.isNotBlank() }.forEach { ov ->
                        val latestOv by rememberUpdatedState(ov)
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
                                .border(1.dp, if (state.selectedOverlayId == ov.id) TealAccent else Color.Transparent, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .pointerInput(ov.id, stageSize, bottomEdgeTarget) {
                                    var rawX = latestOv.posXPct
                                    var rawY = latestOv.posYPct
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        vm.selectOverlay(ov.id)
                                        val now = System.currentTimeMillis()
                                        if (now - lastOverlayGestureMs > 300L) {
                                            rawX = latestOv.posXPct
                                            rawY = latestOv.posYPct
                                        }
                                        if (stageSize.width > 0 && stageSize.height > 0) {
                                            val curSz = overlaySizes[ov.id] ?: IntSize(120, 36)
                                            val halfWPct = (curSz.width / 2f / stageSize.width) * 100f
                                            val halfHPct = (curSz.height / 2f / stageSize.height) * 100f

                                            val nextSize = if (kotlin.math.abs(zoom - 1f) > 0.004f) {
                                                (latestOv.fontSizePct * zoom).coerceIn(50f, 220f)
                                            } else latestOv.fontSizePct

                                            val minX = (halfWPct + 2f).coerceAtMost(48f)
                                            val maxX = (98f - halfWPct).coerceAtLeast(minX)
                                            val minY = (halfHPct + 2f).coerceAtMost(48f)
                                            val maxY = (98f - halfHPct).coerceAtLeast(minY)
                                            rawX = (rawX + (pan.x / stageSize.width) * 100f).coerceIn(minX, maxX)
                                            rawY = (rawY + (pan.y / stageSize.height) * 100f).coerceIn(minY, maxY)

                                            val snapTh = 2.4f
                                            var finalX = rawX
                                            var newSnapX: Float? = null
                                            var hudX = ""
                                            when {
                                                kotlin.math.abs(rawX - 50f) <= snapTh -> { finalX = 50f; newSnapX = 50f; hudX = "水平置中" }
                                                kotlin.math.abs((rawX - halfWPct) - 6f) <= snapTh -> { finalX = 6f + halfWPct; newSnapX = 6f; hudX = "左緣貼齊" }
                                                kotlin.math.abs((rawX + halfWPct) - 94f) <= snapTh -> { finalX = 94f - halfWPct; newSnapX = 94f; hudX = "右緣貼齊" }
                                            }
                                            var finalY = rawY
                                            var newSnapY: Float? = null
                                            var hudY = ""
                                            when {
                                                kotlin.math.abs(rawY - 50f) <= snapTh -> { finalY = 50f; newSnapY = 50f; hudY = "垂直置中" }
                                                kotlin.math.abs((rawY - halfHPct) - 8f) <= snapTh -> { finalY = 8f + halfHPct; newSnapY = 8f; hudY = "頂緣貼齊" }
                                                kotlin.math.abs((rawY + halfHPct) - bottomEdgeTarget) <= snapTh -> { finalY = bottomEdgeTarget - halfHPct; newSnapY = bottomEdgeTarget; hudY = "底緣貼齊" }
                                            }
                                            if ((newSnapX != null && newSnapX != snapLineXPct) || (newSnapY != null && newSnapY != snapLineYPct)) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            snapLineXPct = newSnapX
                                            snapLineYPct = newSnapY
                                            snapHudText = if (kotlin.math.abs(zoom - 1f) > 0.01f) {
                                                "✌️ 縮放 ${nextSize.toInt()}%"
                                            } else {
                                                listOf(hudX, hudY).filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isNotBlank()) "🧲 $it" else "" }
                                            }
                                            lastOverlayGestureMs = now
                                            vm.updateTimelineSilent { cur ->
                                                cur.copy(overlays = cur.overlays.map { item ->
                                                    if (item.id == ov.id) item.copy(posXPct = finalX, posYPct = finalY, fontSizePct = nextSize) else item
                                                })
                                            }
                                        }
                                    }
                                }
                        ) {
                            val ovFontFam = remember(ov.fontId, ov.bold) {
                                FontFamily(TextOverlayRenderer.resolveTypeface(context, ov.fontId, ov.bold))
                            }
                            val ovWeight = when {
                                ov.fontWeight >= 800 -> FontWeight.Black
                                ov.fontWeight >= 700 || ov.bold -> FontWeight.Bold
                                ov.fontWeight >= 500 -> FontWeight.Medium
                                ov.fontWeight <= 300 -> FontWeight.Light
                                else -> FontWeight.Normal
                            }
                            val ovShadow = when (ov.bgStyle) {
                                "neon_glow" -> androidx.compose.ui.graphics.Shadow(color = Color(ov.colorHex), blurRadius = 14f)
                                "outline" -> androidx.compose.ui.graphics.Shadow(color = Color.Black, offset = androidx.compose.ui.geometry.Offset(2f, 2f), blurRadius = 4f)
                                else -> androidx.compose.ui.graphics.Shadow(color = Color(0xAA000000), offset = androidx.compose.ui.geometry.Offset(1f, 2f), blurRadius = 4f)
                            }
                            val ovStyle = androidx.compose.ui.text.TextStyle(
                                fontFamily = ovFontFam,
                                fontSize = (13f * (ov.fontSizePct / 100f)).coerceIn(9f, 24f).sp,
                                fontWeight = ovWeight,
                                fontStyle = if (ov.italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                                letterSpacing = (ov.letterSpacingEm * 12f).sp,
                                shadow = ovShadow,
                                color = if (ov.bgStyle == "gold_gradient") Color(0xFFF5C14F) else Color(ov.colorHex)
                            )
                            Text(
                                text = ov.text,
                                style = ovStyle,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xBB090B10))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("${StudioCatalogs.lutById(doc.lutId).name} ${(doc.lutIntensity * 100).toInt()}%", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Compact Clip Switcher inside Color/Text Tab so you can check LUT on any shot!
            if (doc.clips.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioPill(label = "◀ 上一鏡", selected = false, onClick = { vm.selectClip((state.selectedClipIdx - 1).coerceAtLeast(0)) })
                    Text("預覽鏡頭 #${state.selectedClipIdx + 1} / ${doc.clips.size}", fontSize = 11.sp, color = MutedText)
                    StudioPill(label = "下一鏡 ▶", selected = false, onClick = { vm.selectClip((state.selectedClipIdx + 1).coerceAtMost(doc.clips.lastIndex)) })
                }
            }
        }

        // Dedicated 20 LUTs + 33-Font Overlays + Subtitles Controls
        ColorAndTextPanel(state = state, vm = vm)
    }
}

// ============================================================================
// TAB 4: 預覽匯出 (Calm, Focused Final Review + Bitrate/FPS/Clean/Dual Export)
// ============================================================================
@Composable
private fun ExportStudioScreen(
    state: StudioUiState,
    vm: StudioViewModel,
    onOpenFullPreview: () -> Unit
) {
    val context = LocalContext.current
    val doc = state.timeline
    val export4K = state.export4K
    val estMbps = VideoExporter.estimateBitrateMbps(export4K, doc.exportBitrateQuality, doc.exportFps)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cinema Full Preview Card
        StudioCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("🎬 成片總覽與全片預覽", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                StudioBadge(text = "${doc.clips.size} 鏡 · ${"%.1f".format(doc.totalPlaySec)}s", color = TealAccent)
            }
            // Visual 4-Tile Export Spec Dashboard (Resolution / FPS / Bitrate / Estimated File Size)
            val estFileMb = ((estMbps.toFloat() / 8f) * doc.totalPlaySec.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "解析度" to (if (export4K) "4K UHD" else "1080p"),
                    "幀率" to "${doc.exportFps} fps",
                    "位元率" to "${estMbps}M",
                    "預估大小" to "≈${estFileMb}MB"
                ).forEach { (k, v) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElevBg)
                            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(10.dp))
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(k, fontSize = 9.5.sp, color = MutedText)
                        Text(v, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealAccent, maxLines = 1)
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgElev)
                    .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text("• 畫面比例：${doc.aspectRatio.label}", fontSize = 12.sp, color = TextPrimary)
                Text("• 電影濾鏡：${StudioCatalogs.lutById(doc.lutId).name}（強度 ${(doc.lutIntensity * 100).toInt()}%）", fontSize = 12.sp, color = TextPrimary)
                Text("• 聲音設定：${if (doc.muteAllOriginalAudio) "🔇 全片關閉原片聲音（純配樂）" else "🔊 保留原片音軌"} · ${if (doc.musicPlan.segments.isNotEmpty()) "🔗 ${doc.musicPlan.segments.size} 段串接配樂" else doc.musicPlan.musicItem?.displayName ?: "無背景配樂"}", fontSize = 12.sp, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("• 字卡圖層：${doc.overlays.count { it.enabled }} 層常駐字卡", fontSize = 12.sp, color = TextPrimary)
            }
            StudioGradientButton(
                text = "▶ 開啟全片影院預覽（含配樂與過渡節奏）",
                onClick = onOpenFullPreview,
                enabled = doc.clips.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                isTeal = false
            )
            Text(
                "💡 即時預覽採極速播放模式（會模擬轉場節奏與字卡位置）；最終 20 種 GPU 精準調色與雙鏡像素融合會在下方硬體匯出時完整算入成片。",
                fontSize = 11.sp,
                color = MutedText
            )
        }

        // Dedicated Hardware Export Settings Card
        StudioCard {
            Text("🚀 手機硬體加速匯出設定", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)

            Text("輸出解析度", fontSize = 12.sp, color = MutedText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioPill(label = "1080p Full HD", selected = !export4K, onClick = { vm.setExport4K(false) }, accentColor = BlueAccent, modifier = Modifier.weight(1f))
                StudioPill(label = "4K Ultra HD", selected = export4K, onClick = { vm.setExport4K(true) }, accentColor = TealAccent, modifier = Modifier.weight(1f))
            }

            Text("輸出幀率", fontSize = 12.sp, color = MutedText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioPill(label = "30 fps（電影感）", selected = doc.exportFps == 30, onClick = { vm.updateTimeline { it.copy(exportFps = 30) } }, modifier = Modifier.weight(1f))
                StudioPill(label = "60 fps（絲滑流暢）", selected = doc.exportFps == 60, onClick = { vm.updateTimeline { it.copy(exportFps = 60) } }, accentColor = BlueAccent, modifier = Modifier.weight(1f))
            }

            Text("影片編碼格式", fontSize = 12.sp, color = MutedText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoCodecMode.entries.forEach { codec ->
                    StudioPill(
                        label = codec.label,
                        selected = doc.videoCodec == codec,
                        onClick = { vm.updateTimeline { it.copy(videoCodec = codec) } },
                        accentColor = if (codec == VideoCodecMode.H265) TealAccent else BlueAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val tierLabel = when {
                estMbps >= 60 -> "🔥 旗艦母帶"
                estMbps >= 28 -> "✨ 高畫質"
                else -> "📱 標準分享"
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("位元率品質微調（4K 最高 100M）", fontSize = 12.sp, color = MutedText)
                Text("約 $estMbps Mbps · $tierLabel", fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = doc.exportBitrateQuality.toFloat(),
                onValueChange = { v -> vm.updateTimeline { it.copy(exportBitrateQuality = v.toInt()) } },
                valueRange = 30f..100f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )

            StudioPill(
                label = if (doc.windNoiseFilterEnabled) "✓ 🌬️ 自動抗風噪 DSP（120Hz 高通濾波＋風聲壓低）" else "🌬️ 自動抗風噪 DSP（保留原始風聲）",
                selected = doc.windNoiseFilterEnabled,
                onClick = { vm.updateTimeline { it.copy(windNoiseFilterEnabled = !it.windNoiseFilterEnabled) } },
                accentColor = TealAccent,
                modifier = Modifier.fillMaxWidth()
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

            Spacer(Modifier.height(4.dp))
            StudioGradientButton(
                text = if (state.isExporting) "⏳ 手機硬體算圖中..." else "🎬 開始獨立匯出成片至相簿",
                onClick = { vm.startHardwareExport(export4K) },
                enabled = doc.clips.isNotEmpty() && !state.isExporting,
                modifier = Modifier.fillMaxWidth(),
                isTeal = true
            )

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
                        StudioPill(
                            label = "⏹ 取消硬體匯出",
                            selected = true,
                            onClick = { vm.cancelHardwareExport() },
                            accentColor = DangerRed,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.exportedUri != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioGradientButton(
                                text = "▶ 播放成片",
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(state.exportedUri, "video/mp4")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    try { context.startActivity(intent) } catch (_: Exception) { vm.notify("找不到可用的影片播放器") }
                                },
                                modifier = Modifier.weight(1f),
                                isTeal = false
                            )
                            StudioGradientButton(
                                text = "📤 分享 IG / LINE",
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, state.exportedUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    try {
                                        context.startActivity(Intent.createChooser(shareIntent, "分享旅剪成片"))
                                    } catch (_: Exception) { vm.notify("無法開啟分享選單，請直接從相簿分享") }
                                },
                                modifier = Modifier.weight(1f),
                                isTeal = true
                            )
                        }
                    }
                }
            }
        }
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
