package com.travelaieditor.nativeapp.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.travelaieditor.nativeapp.engine.TextOverlayRenderer
import com.travelaieditor.nativeapp.engine.VideoExporter
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.TextOverlayLayer
import com.travelaieditor.nativeapp.model.VideoCodecMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val CapCutBg = Color(0xFF0A0B0F)
private val CapCutTimelineBg = Color(0xFF11131A)
private val CapCutTrackIdle = Color(0xFF1E212B)
private val CapCutCyan = Color(0xFF00D4E5)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapCutWorkspaceScreen(
    state: StudioUiState,
    vm: StudioViewModel,
    onOpenMediaHub: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickVideos: () -> Unit,
    onPickMusic: () -> Unit,
    onOpenFullPreview: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val doc = state.timeline

    // Playhead & Playback state
    var playheadSec by remember { mutableFloatStateOf(0f) }
    var isPlaying by remember { mutableStateOf(false) }
    var exportIs4K by remember { mutableStateOf(true) }

    // Active BottomSheet state ("none", "ai", "music", "text", "lut", "subtitle", "export")
    var activeSheet by remember { mutableStateOf("none") }
    var trimModalClipIdx by remember { mutableStateOf<Int?>(null) }
    var transPickerTarget by remember { mutableStateOf<String?>(null) }
    var addClipOpen by remember { mutableStateOf(false) }
    var quickEditOverlayId by remember { mutableStateOf<String?>(null) }

    // Canvas drag-snap state for live Text Overlays right on the preview!
    var stageSize by remember { mutableStateOf(IntSize(1, 1)) }
    val overlaySizes = remember { mutableStateMapOf<String, IntSize>() }
    var snapLineXPct by remember { mutableStateOf<Float?>(null) }
    var snapLineYPct by remember { mutableStateOf<Float?>(null) }
    var lastGestureMs by remember { mutableStateOf(0L) }

    LaunchedEffect(lastGestureMs) {
        if (lastGestureMs > 0L) {
            delay(450L)
            snapLineXPct = null
            snapLineYPct = null
            vm.commitDraftSave()
        }
    }

    val totalDurSec = max(1f, doc.totalPlaySec)
    val dpPerSec = 54.dp
    val pxPerSec = with(density) { dpPerSec.toPx() }
    val timelineScroll = rememberScrollState()

    // Compute which clip is under the current playhead
    val clipAtPlayhead: Pair<Int, Float> = remember(doc.clips, playheadSec) {
        var cursor = 0f
        var foundIdx = 0
        var localOff = 0f
        for (i in doc.clips.indices) {
            val d = doc.clips[i].playDurationSec
            if (playheadSec >= cursor && playheadSec <= cursor + d) {
                foundIdx = i
                localOff = playheadSec - cursor
                break
            }
            cursor += d
            foundIdx = i
        }
        foundIdx to localOff
    }
    val activeClipIdx = clipAtPlayhead.first.coerceIn(0, max(0, doc.clips.lastIndex))
    val activeClip = doc.clips.getOrNull(activeClipIdx)

    // Sync timeline scroll -> playheadSec when user drags timeline while paused
    LaunchedEffect(timelineScroll.value, isPlaying, totalDurSec) {
        if (!isPlaying && pxPerSec > 0f) {
            val sec = (timelineScroll.value / pxPerSec).coerceIn(0f, totalDurSec)
            playheadSec = sec
        }
    }

    // In-place lightweight ExoPlayer for live playback right inside the CapCut canvas
    val videoPlayer = remember { ExoPlayer.Builder(context).build() }
    val musicPlayer = remember { ExoPlayer.Builder(context).build() }

    DisposableEffect(Unit) {
        onDispose {
            videoPlayer.release()
            musicPlayer.release()
        }
    }

    // Prepare ExoPlayer playlist when clips or mute change
    LaunchedEffect(doc.clips, doc.muteAllOriginalAudio, doc.musicPlan.musicItem?.uri, doc.musicPlan.musicGain) {
        isPlaying = false
        videoPlayer.stop()
        musicPlayer.stop()
        if (doc.clips.isNotEmpty()) {
            val items = doc.clips.map { c ->
                MediaItem.Builder()
                    .setUri(c.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs((c.inSec * 1000f).toLong().coerceAtLeast(0L))
                            .setEndPositionMs((c.outSec * 1000f).toLong().coerceAtLeast(500L))
                            .setStartsAtKeyFrame(true)
                            .build()
                    )
                    .build()
            }
            videoPlayer.setMediaItems(items)
            videoPlayer.volume = if (doc.muteAllOriginalAudio) 0f else 0.75f
            videoPlayer.prepare()
        }
        val m = doc.musicPlan.musicItem
        if (m != null) {
            musicPlayer.setMediaItem(MediaItem.fromUri(m.uri))
            musicPlayer.volume = doc.musicPlan.musicGain.coerceIn(0f, 1f)
            musicPlayer.prepare()
        }
    }

    // Playback progress ticker: updates playheadSec & scrolls timeline smoothly!
    LaunchedEffect(isPlaying, doc.clips) {
        if (!isPlaying || doc.clips.isEmpty()) return@LaunchedEffect
        while (isPlaying) {
            val idx = videoPlayer.currentMediaItemIndex.coerceIn(0, doc.clips.lastIndex)
            var base = 0f
            for (k in 0 until idx) base += doc.clips[k].playDurationSec
            val curPos = (videoPlayer.currentPosition.coerceAtLeast(0L) / 1000f)
            val newSec = (base + curPos).coerceIn(0f, totalDurSec)
            playheadSec = newSec
            timelineScroll.scrollTo((newSec * pxPerSec).roundToInt())

            if (videoPlayer.playbackState == Player.STATE_ENDED) {
                isPlaying = false
                musicPlayer.pause()
                break
            }
            delay(45L)
        }
    }

    fun togglePlayback() {
        if (doc.clips.isEmpty()) {
            vm.notify("請先匯入影片或啟動 AI 剪輯")
            return
        }
        if (isPlaying) {
            isPlaying = false
            videoPlayer.pause()
            musicPlayer.pause()
        } else {
            val targetIdx = activeClipIdx
            val localMs = (clipAtPlayhead.second * 1000f).toLong().coerceAtLeast(0L)
            videoPlayer.seekTo(targetIdx, localMs)
            videoPlayer.playWhenReady = true
            if (doc.musicPlan.musicItem != null) {
                val mSeek = ((doc.musicPlan.startOffsetSec + playheadSec) * 1000f).toLong().coerceAtLeast(0L)
                musicPlayer.seekTo(mSeek)
                musicPlayer.playWhenReady = true
            }
            isPlaying = true
        }
    }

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
            .background(CapCutBg)
    ) {
        // ====================================================================
        // 1. TOP BAR (CapCut Style: ✕  ⚙️        [4K 60fps ▾]  [ 匯出 ])
        // ====================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CapCutBg)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1A1D26))
                        .clickable {
                            isPlaying = false
                            videoPlayer.pause()
                            musicPlayer.pause()
                            onOpenMediaHub()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", fontSize = 15.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1A1D26))
                        .clickable { onOpenSettings() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("⚙️", fontSize = 14.sp)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Resolution / FPS / Bitrate Selector Pill (like "AI UHD ▾")
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF22252F))
                        .clickable { activeSheet = "export" }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "${if (exportIs4K) "4K" else "1080P"} ${doc.exportFps}fps ▾",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                // Bright Cyan CapCut Export Button!
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.isExporting) Color(0xFF1E4E5A) else CapCutCyan)
                        .clickable(enabled = !state.isExporting) {
                            isPlaying = false
                            videoPlayer.pause()
                            musicPlayer.pause()
                            if (doc.clips.isEmpty()) {
                                vm.notify("請先加入或生成鏡頭再匯出")
                            } else {
                                vm.startHardwareExport(is4K = exportIs4K)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (state.isExporting) "${(state.exportProgress * 100).toInt()}%" else "匯出",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF041318)
                    )
                }
            }
        }

        // Compact Status Banner (Analyzing / Exporting / 6-Stage Review)
        if (state.analyzingMsg.isNotBlank() || state.isExporting || state.isReviewingDirector) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101D26))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val msg = when {
                    state.isExporting -> state.exportStatus
                    state.isReviewingDirector -> "✨ ${state.reviewTitle}（第${state.reviewRound}輪 · ${state.reviewStage}/6）"
                    else -> state.analyzingMsg
                }
                Text(msg, fontSize = 11.sp, color = CapCutCyan, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.isExporting) {
                    LinearProgressIndicator(
                        progress = state.exportProgress.coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)),
                        color = CapCutCyan,
                        trackColor = Color(0xFF1F2A38)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(99.dp)),
                        color = CapCutCyan,
                        trackColor = Color(0xFF1F2A38)
                    )
                }
            }
        } else if (state.exportedUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E2623))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("✅ 已存相簿：${state.exportedName.take(22)}", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                StudioPill(
                    label = "📤 分享",
                    selected = true,
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(Intent.EXTRA_STREAM, state.exportedUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "分享旅遊成片"))
                    },
                    accentColor = TealAccent
                )
            }
        }

        // ====================================================================
        // 2. LIVE PREVIEW CANVAS STAGE (Center 9:16 or 16:9 + Draggable Text)
        // ====================================================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.08f)
                .background(Color(0xFF07080B))
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val isPortrait = doc.aspectRatio == AspectRatioMode.PORTRAIT_9_16
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(if (isPortrait) 9f / 16f else 16f / 9f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black)
                    .clipToBounds()
                    .onSizeChanged { stageSize = it }
            ) {
                if (doc.clips.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable {
                                if (state.selects.isEmpty()) onPickVideos() else activeSheet = "ai"
                            }
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(if (state.selects.isEmpty()) "🎬" else "✨", fontSize = 32.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (state.selects.isEmpty()) "點此匯入旅遊影片" else "已有 ${state.selects.size} 段精選\n點此啟動 AI 剪輯",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    if (isPlaying) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    player = videoPlayer
                                }
                            },
                            update = { it.player = videoPlayer },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (activeClip?.thumbnail != null) {
                        Image(
                            bitmap = activeClip.thumbnail.asImageBitmap(),
                            contentDescription = activeClip.displayName,
                            contentScale = ContentScale.Crop,
                            colorFilter = activeLutFilter,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = activeClip.cropZoom.coerceIn(1f, 3f),
                                    scaleY = activeClip.cropZoom.coerceIn(1f, 3f),
                                    translationX = activeClip.cropPanX * stageSize.width * 0.45f,
                                    translationY = activeClip.cropPanY * stageSize.height * 0.45f
                                )
                        )
                    }

                    // 6-Way Magnetic Snap Guide Lines while dragging Text Overlays
                    if (snapLineXPct != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(1.2.dp)
                                .offset { IntOffset((stageSize.width * (snapLineXPct!! / 100f)).toInt(), 0) }
                                .background(CapCutCyan)
                        )
                    }
                    if (snapLineYPct != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.2.dp)
                                .offset { IntOffset(0, (stageSize.height * (snapLineYPct!! / 100f)).toInt()) }
                                .background(CapCutCyan)
                        )
                    }

                    // Live Draggable & Pinchable Text Overlays directly on Preview Canvas!
                    doc.overlays.filter { it.enabled && it.text.isNotBlank() }.forEach { ov ->
                        val latestOv by rememberUpdatedState(ov)
                        val isSel = ov.id == state.selectedOverlayId
                        val ovTf = remember(ov.fontId, ov.bold) { TextOverlayRenderer.resolveTypeface(context, ov.fontId, ov.bold) }
                        val ovFontFam = remember(ovTf) { FontFamily(ovTf) }
                        val boxSz = overlaySizes[ov.id] ?: IntSize(120, 36)
                        val pxX = (stageSize.width * (ov.posXPct / 100f)).toInt()
                        val pxY = (stageSize.height * (ov.posYPct / 100f)).toInt()

                        Text(
                            text = ov.text,
                            color = Color(ov.colorHex),
                            fontFamily = ovFontFam,
                            fontSize = (14f * (ov.fontSizePct / 100f)).coerceIn(9f, 28f).sp,
                            fontWeight = if (ov.bold) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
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
                                    width = if (isSel && !isPlaying) 1.2.dp else 0.dp,
                                    color = if (isSel && !isPlaying) CapCutCyan else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable {
                                    vm.selectOverlay(ov.id)
                                    quickEditOverlayId = ov.id
                                }
                                .pointerInput(ov.id, stageSize) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        if (stageSize.width <= 1 || stageSize.height <= 1) return@detectTransformGestures
                                        val cur = latestOv
                                        val curBox = overlaySizes[cur.id] ?: IntSize(120, 36)
                                        val halfWPct = (curBox.width / 2f / stageSize.width) * 100f
                                        val halfHPct = (curBox.height / 2f / stageSize.height) * 100f
                                        val rawX = (cur.posXPct + (pan.x / stageSize.width) * 100f).coerceIn(halfWPct + 2f, 98f - halfWPct)
                                        val rawY = (cur.posYPct + (pan.y / stageSize.height) * 100f).coerceIn(halfHPct + 2f, 98f - halfHPct)

                                        var nx = rawX
                                        var ny = rawY
                                        var sx: Float? = null
                                        var sy: Float? = null
                                        when {
                                            abs(rawX - 50f) < 3.0f -> { nx = 50f; sx = 50f }
                                            abs((rawX - halfWPct) - 6f) < 3.0f -> { nx = 6f + halfWPct; sx = 6f }
                                            abs((rawX + halfWPct) - 94f) < 3.0f -> { nx = 94f - halfWPct; sx = 94f }
                                        }
                                        when {
                                            abs(rawY - 50f) < 3.0f -> { ny = 50f; sy = 50f }
                                            abs((rawY - halfHPct) - 8f) < 3.0f -> { ny = 8f + halfHPct; sy = 8f }
                                            abs((rawY + halfHPct) - 92f) < 3.0f -> { ny = 92f - halfHPct; sy = 92f }
                                        }
                                        if ((sx != null && snapLineXPct != sx) || (sy != null && snapLineYPct != sy)) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        snapLineXPct = sx
                                        snapLineYPct = sy
                                        val newSize = (cur.fontSizePct * zoom).coerceIn(50f, 220f)
                                        vm.updateTimelineSilent { tDoc ->
                                            tDoc.copy(overlays = tDoc.overlays.map { item ->
                                                if (item.id == cur.id) item.copy(posXPct = nx, posYPct = ny, fontSizePct = newSize) else item
                                            })
                                        }
                                        lastGestureMs = System.currentTimeMillis()
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    // Active Clip Subtitle Preview
                    val curSub = activeClip?.subtitleText.orEmpty()
                    if (doc.subtitleMode == SubtitleMode.FULL && curSub.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp, start = 10.dp, end = 10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xAA000000))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(curSub, color = Color.White, fontSize = (11f * doc.subtitleScale).sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }

        // ====================================================================
        // 3. TRANSPORT BAR (⛶  [9:16]        ▶        🔇  ↶  ↷)
        // ====================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CapCutBg)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "⛶",
                    fontSize = 18.sp,
                    color = Color.White,
                    modifier = Modifier.clickable {
                        isPlaying = false
                        videoPlayer.pause()
                        musicPlayer.pause()
                        onOpenFullPreview()
                    }
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF1D202B))
                        .clickable {
                            vm.updateTimeline { cur ->
                                cur.copy(
                                    aspectRatio = if (cur.aspectRatio == AspectRatioMode.PORTRAIT_9_16)
                                        AspectRatioMode.LANDSCAPE_16_9 else AspectRatioMode.PORTRAIT_9_16
                                )
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        if (doc.aspectRatio == AspectRatioMode.PORTRAIT_9_16) "9:16" else "16:9",
                        fontSize = 10.sp,
                        color = MutedText,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Center Play / Pause Button
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1D202B))
                    .clickable { togglePlayback() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (isPlaying) "⏸" else "▶",
                    fontSize = 16.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }

            // Right: Mute Original Audio + Undo + Redo
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (doc.muteAllOriginalAudio) "🔇" else "🔊",
                    fontSize = 16.sp,
                    modifier = Modifier.clickable {
                        vm.updateTimeline { it.copy(muteAllOriginalAudio = !it.muteAllOriginalAudio) }
                        vm.notify(if (!doc.muteAllOriginalAudio) "🔇 已全片靜音原聲" else "🔊 已恢復原片聲音")
                    }
                )
                Text(
                    "↶",
                    fontSize = 20.sp,
                    color = if (state.canUndo) Color.White else Color(0xFF475063),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(enabled = state.canUndo) { vm.undoTimeline() }
                )
                Text(
                    "↷",
                    fontSize = 20.sp,
                    color = if (state.canRedo) Color.White else Color(0xFF475063),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(enabled = state.canRedo) { vm.redoTimeline() }
                )
            }
        }

        // ====================================================================
        // 4. CAPCUT-STYLE MULTI-TRACK TIMELINE WITH CENTER WHITE PLAYHEAD
        // ====================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.86f)
                .background(CapCutTimelineBg)
        ) {
            // Timecode Header Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTimecode(playheadSec), fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("/ ${formatTimecode(doc.totalPlaySec)}", fontSize = 11.sp, color = MutedText)
                }
                if (doc.ratioReport.isNotBlank()) {
                    Text(
                        "✨ ${doc.clips.size}鏡 · 審片${doc.reviewScore}分",
                        fontSize = 10.sp,
                        color = CapCutCyan,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { vm.notify(doc.ratioReport) }
                    )
                }
            }

            // Scrollable Multi-Track Canvas with Fixed Center White Playhead Line!
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val halfW = maxWidth / 2
                val totalTickCount = max(6, totalDurSec.roundToInt() + 2)

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(timelineScroll)
                ) {
                    Spacer(Modifier.width(halfW))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        // Track 0: Timecode Ruler (00:00 · 00:01 · 00:02 ...)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            for (sec in 0..totalTickCount) {
                                Box(modifier = Modifier.width(dpPerSec)) {
                                    Text(
                                        formatTimecode(sec.toFloat()),
                                        fontSize = 9.sp,
                                        color = Color(0xFF6B7280)
                                    )
                                }
                            }
                        }

                        // Track 1: 🎬 Video Filmstrip Track + Transition Square Buttons + White [＋] Button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(54.dp)
                        ) {
                            if (doc.clips.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .width(190.dp)
                                        .height(50.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CapCutTrackIdle)
                                        .border(1.dp, BorderCol, RoundedCornerShape(8.dp))
                                        .clickable { activeSheet = "ai" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("＋ 點此啟動 AI 剪輯或補鏡", fontSize = 11.sp, color = MutedText)
                                }
                            } else {
                                doc.clips.forEachIndexed { idx, clip ->
                                    if (idx > 0) {
                                        val hasTrans = clip.transitionIn != "hard_cut"
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (hasTrans) CapCutCyan else Color(0xFF262A36))
                                                .border(1.dp, Color(0xFF0A0B0F), RoundedCornerShape(5.dp))
                                                .clickable { transPickerTarget = idx.toString() },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                if (hasTrans) "✦" else "◫",
                                                fontSize = 10.sp,
                                                color = if (hasTrans) Color.Black else Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    val clipW = (dpPerSec * clip.playDurationSec).coerceAtLeast(48.dp)
                                    val isSel = idx == activeClipIdx
                                    Box(
                                        modifier = Modifier
                                            .width(clipW)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black)
                                            .border(
                                                width = if (isSel) 2.dp else 0.8.dp,
                                                color = if (isSel) Color.White else Color(0xFF2D3342),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                vm.selectClip(idx)
                                                trimModalClipIdx = idx
                                            }
                                    ) {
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
                                                .padding(3.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xBB000000))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text("#${idx + 1}", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(3.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xBB000000))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text("${"%.1f".format(clip.playDurationSec)}s", fontSize = 9.sp, color = CapCutCyan, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.width(8.dp))
                            // Iconic CapCut Bright White [＋] Button at end of video track!
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White)
                                    .clickable {
                                        if (state.selects.isEmpty()) onPickVideos() else addClipOpen = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("＋", fontSize = 20.sp, color = Color.Black, fontWeight = FontWeight.Black)
                            }
                        }

                        // Track 2: 🎵 Audio Track Bar
                        val activeMusic = doc.musicPlan.musicItem
                        val audioBarW = if (activeMusic != null) {
                            (dpPerSec * totalDurSec).coerceAtLeast(180.dp)
                        } else 210.dp
                        Row(
                            modifier = Modifier
                                .width(audioBarW)
                                .height(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (activeMusic != null) Color(0xFF0E353E) else CapCutTrackIdle)
                                .border(
                                    1.dp,
                                    if (activeMusic != null) CapCutCyan.copy(alpha = 0.7f) else Color(0xFF282C38),
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { activeSheet = "music" }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                if (activeMusic != null) {
                                    val aCnt = doc.musicPlan.userAnchors.size
                                    "🎵 ${activeMusic.displayName.take(18)} · ${activeMusic.bpm.toInt()} BPM" + if (aCnt > 0) " · 📍${aCnt}錨點" else ""
                                } else "＋ 新增音訊",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (activeMusic != null) CapCutCyan else Color(0xFF9CA3AF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Track 3: T Text Overlay Track Bars
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(34.dp)
                        ) {
                            if (doc.overlays.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .width(210.dp)
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(CapCutTrackIdle)
                                        .border(1.dp, Color(0xFF282C38), RoundedCornerShape(6.dp))
                                        .clickable {
                                            val newLayer = TextOverlayLayer(text = "旅途美好瞬間", posXPct = 50f, posYPct = 76f)
                                            vm.updateTimeline { cur -> cur.copy(overlays = cur.overlays + newLayer) }
                                            vm.selectOverlay(newLayer.id)
                                            quickEditOverlayId = newLayer.id
                                        }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text("＋ 新增文字", fontSize = 11.sp, color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                doc.overlays.forEach { ov ->
                                    Row(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF332345))
                                            .border(1.dp, AmberAccent.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                                            .clickable {
                                                vm.selectOverlay(ov.id)
                                                quickEditOverlayId = ov.id
                                            }
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color(ov.colorHex)))
                                        Text(
                                            ov.text.replace("\n", " ").take(12).ifBlank { "字卡" },
                                            fontSize = 11.sp,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(CapCutTrackIdle)
                                        .clickable {
                                            val newLayer = TextOverlayLayer(text = "新字卡", posXPct = 50f, posYPct = 50f)
                                            vm.updateTimeline { cur -> cur.copy(overlays = cur.overlays + newLayer) }
                                            vm.selectOverlay(newLayer.id)
                                            quickEditOverlayId = newLayer.id
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("＋", fontSize = 14.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(halfW))
                }

                // Left Pinned Track Action Column (like CapCut's [AI 剪輯] / [🎵] / [T] left icons!)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .width(46.dp)
                            .height(50.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE6141923))
                            .border(1.dp, CapCutCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                            .clickable { activeSheet = "ai" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("✨", fontSize = 14.sp)
                        Text("AI 剪輯", fontSize = 9.sp, color = CapCutCyan, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE6181C26))
                            .clickable { activeSheet = "music" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("🎵", fontSize = 13.sp)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE6181C26))
                            .clickable { activeSheet = "text" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("T", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }

                // FIXED CENTER WHITE PLAYHEAD LINE (Exact CapCut signature!)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(Color.White)
                )
            }
        }

        // ====================================================================
        // 5. BOTTOM CAPCUT ICON TOOL DOCK (編輯 | 分割 | AI導演 | 音樂 | 文字 | 濾鏡 | 字幕 | 素材)
        // ====================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CapCutBg)
                .border(0.5.dp, Color(0xFF1F2430))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CapCutDockItem("✂️", "剪輯") {
                if (doc.clips.isEmpty()) vm.notify("尚無鏡頭可編輯")
                else {
                    vm.selectClip(activeClipIdx)
                    trimModalClipIdx = activeClipIdx
                }
            }
            CapCutDockItem("⚡", "分割") {
                isPlaying = false
                videoPlayer.pause()
                musicPlayer.pause()
                vm.splitClipAtPlayhead(playheadSec)
            }
            CapCutDockItem("🤖", "AI導演", highlight = true) { activeSheet = "ai" }
            CapCutDockItem("🎵", "音樂") { activeSheet = "music" }
            CapCutDockItem("T", "文字") { activeSheet = "text" }
            CapCutDockItem("🎨", "濾鏡") { activeSheet = "lut" }
            CapCutDockItem("💬", "字幕") { activeSheet = "subtitle" }
            CapCutDockItem("📁", "素材") {
                isPlaying = false
                videoPlayer.pause()
                musicPlayer.pause()
                onOpenMediaHub()
            }
        }
    }

    // ========================================================================
    // BOTTOM SHEETS (Clean CapCut Drawers for Every Pro Tool)
    // ========================================================================
    if (activeSheet != "none") {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeSheet = "none" },
            sheetState = sheetState,
            containerColor = CardBottom,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (activeSheet) {
                    "ai" -> {
                        DirectorAndMusicPanel(state = state, vm = vm, onPickMusic = onPickMusic)
                    }
                    "music" -> {
                        Text("🎵 音軌與節奏錨點微調", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = CapCutCyan)
                        MusicOnlySheetContent(state = state, vm = vm, onPickMusic = onPickMusic)
                    }
                    "text" -> {
                        Text("✨ 文字字卡與 33 款繁中字體", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AmberAccent)
                        ColorAndTextPanel(state = state, vm = vm, initialTab = 1)
                    }
                    "lut" -> {
                        Text("🎨 20 款電影級 LUT 濾鏡調色", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TealAccent)
                        ColorAndTextPanel(state = state, vm = vm, initialTab = 0)
                    }
                    "subtitle" -> {
                        Text("💬 字幕與片頭大標題", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = BlueAccent)
                        ColorAndTextPanel(state = state, vm = vm, initialTab = 2)
                    }
                    "export" -> {
                        CapCutExportSettingsSheet(
                            state = state,
                            vm = vm,
                            is4K = exportIs4K,
                            onChange4K = { exportIs4K = it },
                            onStartExport = {
                                activeSheet = "none"
                                scope.launch {
                                    vm.startHardwareExport(is4K = exportIs4K)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Clip Trim / Zoom / Speed / Color / Reorder / Delete Sheet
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

    // Transition Picker Sheet (50 Transitions + 0.5–5.0s duration)
    if (transPickerTarget != null) {
        val target = transPickerTarget!!
        val idx = target.toIntOrNull() ?: -1
        val currentTransId = doc.clips.getOrNull(idx)?.transitionIn ?: "hard_cut"
        val currentTransDur = doc.clips.getOrNull(idx)?.transitionDurSec ?: 0.60f
        TransitionPickerSheet(
            title = "選擇鏡頭 #${idx + 1} 轉場特效與時長",
            currentId = currentTransId,
            currentDurSec = currentTransDur,
            onPick = { pickedId, pickedDur ->
                vm.updateTimeline { cur ->
                    cur.copy(clips = cur.clips.mapIndexed { i, c ->
                        if (i == idx) c.copy(transitionIn = pickedId, transitionDurSec = pickedDur, locked = true) else c
                    })
                }
                transPickerTarget = null
            },
            onDismiss = { transPickerTarget = null }
        )
    }

    // Add Clip from Selects Sheet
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

    // Quick Overlay Edit Sheet (tap any text bar or text on canvas!)
    val editingOv = doc.overlays.firstOrNull { it.id == quickEditOverlayId }
    if (editingOv != null) {
        QuickOverlayEditBottomSheet(
            overlay = editingOv,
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
                vm.notify("直接在上方預覽畫面單指拖曳／雙指捏合縮放即可！")
            },
            onDismiss = { quickEditOverlayId = null }
        )
    }
}

@Composable
private fun CapCutDockItem(
    icon: String,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(icon, fontSize = 18.sp, color = if (highlight) CapCutCyan else Color.White, fontWeight = FontWeight.Bold)
        Text(
            label,
            fontSize = 10.sp,
            color = if (highlight) CapCutCyan else Color(0xFFD1D5DB),
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun CapCutExportSettingsSheet(
    state: StudioUiState,
    vm: StudioViewModel,
    is4K: Boolean,
    onChange4K: (Boolean) -> Unit,
    onStartExport: () -> Unit
) {
    val doc = state.timeline
    Text("🚀 匯出畫質與編碼設定", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = CapCutCyan)

    Text("解析度", fontSize = 12.sp, color = MutedText)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        StudioPill(label = "1080P Full HD", selected = !is4K, onClick = { onChange4K(false) }, modifier = Modifier.weight(1f))
        StudioPill(label = "4K Ultra HD", selected = is4K, onClick = { onChange4K(true) }, accentColor = CapCutCyan, modifier = Modifier.weight(1f))
    }

    Text("幀率 (FPS)", fontSize = 12.sp, color = MutedText)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(30, 60).forEach { fps ->
            StudioPill(
                label = "${fps} fps",
                selected = doc.exportFps == fps,
                onClick = { vm.updateTimeline { it.copy(exportFps = fps) } },
                modifier = Modifier.weight(1f)
            )
        }
    }

    val estMbps = VideoExporter.estimateBitrateMbps(is4K, doc.exportBitrateQuality, doc.exportFps)
    val tierLabel = when {
        estMbps >= 60 -> "🔥 旗艦母帶"
        estMbps >= 28 -> "✨ 高畫質"
        else -> "📱 標準分享"
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("位元率品質（4K 最高 100M）", fontSize = 12.sp, color = MutedText)
        Text("約 $estMbps Mbps · $tierLabel", fontSize = 12.sp, color = CapCutCyan, fontWeight = FontWeight.Bold)
    }
    Slider(
        value = doc.exportBitrateQuality.toFloat().coerceIn(30f, 100f),
        onValueChange = { v -> vm.updateTimeline { it.copy(exportBitrateQuality = v.roundToInt()) } },
        valueRange = 30f..100f,
        colors = SliderDefaults.colors(thumbColor = CapCutCyan, activeTrackColor = CapCutCyan)
    )

    Text("視訊編碼", fontSize = 12.sp, color = MutedText)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        VideoCodecMode.entries.forEach { codec ->
            StudioPill(
                label = codec.label,
                selected = doc.videoCodec == codec,
                onClick = { vm.updateTimeline { it.copy(videoCodec = codec) } },
                accentColor = if (codec == VideoCodecMode.H265) AmberAccent else CapCutCyan,
                modifier = Modifier.weight(1f)
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        StudioPill(
            label = if (doc.exportCleanCopy) "✓ 加出無字純淨版" else "加出無字純淨版",
            selected = doc.exportCleanCopy,
            onClick = { vm.updateTimeline { it.copy(exportCleanCopy = !it.exportCleanCopy) } },
            accentColor = TealAccent,
            modifier = Modifier.weight(1f)
        )
        StudioPill(
            label = if (doc.exportDualAspect) "✓ 雙比例輸出" else "雙比例輸出",
            selected = doc.exportDualAspect,
            onClick = { vm.updateTimeline { it.copy(exportDualAspect = !it.exportDualAspect) } },
            accentColor = BlueAccent,
            modifier = Modifier.weight(1f)
        )
    }

    StudioGradientButton(
        text = "🚀 立即匯出 ${if (is4K) "4K" else "1080P"} · ${doc.exportFps}fps · 約${estMbps}Mbps",
        onClick = onStartExport,
        modifier = Modifier.fillMaxWidth(),
        isTeal = true
    )
}

private fun formatTimecode(sec: Float): String {
    val s = sec.toInt().coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}
