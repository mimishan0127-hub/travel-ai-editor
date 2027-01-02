package com.travelaieditor.nativeapp.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.travelaieditor.nativeapp.engine.AestheticMemory
import com.travelaieditor.nativeapp.engine.TextOverlayRenderer
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.TimelineClip
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipTrimBottomSheet(
    clip: TimelineClip,
    clipIdx: Int,
    totalClips: Int,
    sameSceneAltCount: Int = 0,
    sameSceneAlts: List<SelectClip> = emptyList(),
    clipStartInTimelineSec: Float = 0f,
    musicBeatCues: List<Pair<Float, String>> = emptyList(),
    onDismiss: () -> Unit,
    onUpdateClip: (TimelineClip) -> Unit,
    onSwapAlternate: () -> Unit = {},
    onPickSpecificAlternate: (SelectClip) -> Unit = {},
    onSplitClip: (() -> Unit)? = null,
    onSyncColorToScene: () -> Unit = {},
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialClip = remember(clip.clipId) { clip }
    val hasChanges = clip != initialClip
    var showColorTuner by remember { mutableStateOf(false) }
    var showAltPicker by remember { mutableStateOf(false) }
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onUpdateClip(clip.copy(subtitleText = spoken))
            }
        }
    }
    val isPlayableVideoClip = (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.VIDEO ||
        (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.CUSTOM_MEDIA &&
            context.contentResolver.getType(clip.uri)?.startsWith("image/") != true)) &&
        clip.uri != android.net.Uri.EMPTY
    val exoPlayer = remember(clip.uri, isPlayableVideoClip) {
        if (!isPlayableVideoClip) null
        else ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }

    LaunchedEffect(clip.uri, clip.inSec, clip.outSec, clip.speed, isPlayableVideoClip) {
        val p = exoPlayer ?: return@LaunchedEffect
        val startMs = (clip.inSec * 1000f).toLong().coerceAtLeast(0L)
        val endMs = (clip.outSec * 1000f).toLong().coerceAtLeast(startMs + 400L)
        val item = MediaItem.Builder()
            .setUri(clip.uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            )
            .build()
        p.setMediaItem(item)
        p.setPlaybackSpeed(clip.speed)
        p.prepare()
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Color(clip.colorTag.hex)))
                        Text(
                            text = "鏡頭 #${clipIdx + 1} / $totalClips",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                        StudioBadge(text = "實播 ${"%.1f".format(clip.playDurationSec)}s", color = TealAccent)
                    }
                    Text(
                        text = if (clip.reason.isNotBlank()) clip.reason else clip.displayName,
                        fontSize = 11.sp,
                        color = if (clip.reason.isNotBlank()) TealAccent else MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (hasChanges) {
                        StudioPill(
                            label = "↺ 復原",
                            selected = true,
                            onClick = { onUpdateClip(initialClip) },
                            accentColor = AmberAccent
                        )
                    }
                    StudioPill(label = "←", selected = false, onClick = { if (clipIdx > 0) onMovePrev() })
                    StudioPill(label = "→", selected = false, onClick = { if (clipIdx < totalClips - 1) onMoveNext() })
                }
            }

            // Hardware-decoded ExoPlayer Preview (supports live 1.0x -> 2.0x crop zoom + finger Pan X/Y!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clipToBounds()
                    .background(Color.Black)
                    .border(1.dp, BorderCol, RoundedCornerShape(14.dp))
                    .pointerInput(clip.clipId, clip.cropZoom) {
                        if (clip.cropZoom > 1.02f) {
                            var px = clip.cropPanX
                            var py = clip.cropPanY
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val maxShift = minOf(0.18f, (0.5f - 0.5f / clip.cropZoom).coerceAtLeast(0.02f))
                                px = (px + dragAmount.x / size.width.coerceAtLeast(1)).coerceIn(-maxShift, maxShift)
                                py = (py + dragAmount.y / size.height.coerceAtLeast(1)).coerceIn(-maxShift, maxShift)
                                onUpdateClip(clip.copy(cropPanX = px, cropPanY = py, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                            }
                        }
                    }
            ) {
                val z = clip.cropZoom.coerceIn(1f, 2f)
                if (exoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(215.dp)
                            .graphicsLayer(
                                scaleX = z,
                                scaleY = z,
                                translationX = clip.cropPanX.coerceIn(-0.18f, 0.18f) * 360f * z,
                                translationY = clip.cropPanY.coerceIn(-0.18f, 0.18f) * 215f * z
                            )
                    )
                } else {
                    val cardBg = if (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT) {
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(clip.bgColorStartHex), Color(clip.bgColorEndHex)))
                    } else {
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(clip.bgColorStartHex), Color(clip.bgColorStartHex)))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(cardBg),
                        contentAlignment = Alignment.Center
                    ) {
                        val tb = clip.thumbnail?.takeIf { !it.isRecycled }
                        if (tb != null) {
                            Image(
                                bitmap = tb.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(clip.cardTitle.ifBlank { clip.displayName }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                if (clip.cardSubtitle.isNotBlank()) {
                                    Text(clip.cardSubtitle, color = Color(0xCCFFFFFF), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                if (z > 1.02f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC061318))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text("🖐️ ${"%.2f".format(z)}x（手指拖曳平移構圖）", fontSize = 10.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Single-Clip Scale / Crop Zoom (1.0x -> 2.0x beyond frame) + Reset Pan
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔍 畫面放大裁切：${"%.2f".format(clip.cropZoom)}x（放大後可拖曳平移構圖）", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                if (clip.cropZoom > 1.02f) {
                    Text(
                        "↺ 重置構圖",
                        fontSize = 11.sp,
                        color = MutedText,
                        modifier = Modifier.clickable { onUpdateClip(clip.copy(cropZoom = 1.0f, cropPanX = 0f, cropPanY = 0f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER)) }
                    )
                }
            }
            Slider(
                value = clip.cropZoom,
                onValueChange = { v ->
                    val nz = (v * 20f).toInt() / 20f
                    val maxS = (0.5f - 0.5f / nz.coerceAtLeast(1f)).coerceAtLeast(0f)
                    onUpdateClip(
                        clip.copy(
                            cropZoom = nz,
                            cropPanX = clip.cropPanX.coerceIn(-maxS, maxS),
                            cropPanY = clip.cropPanY.coerceIn(-maxS, maxS),
                            locked = true,
                            lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER
                        )
                    )
                },
                valueRange = 1.0f..2.0f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )

            // Visual In / Out Sliders + ±0.5s fine-nudge
            val maxDur = max(clip.sourceDurationSec, clip.outSec + 0.5f)
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "✂️ 精華段長短微調",
                        fontSize = 13.sp,
                        color = TealAccent,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${"%.1f".format(clip.inSec)}s → ${"%.1f".format(clip.outSec)}s（原長 ${"%.1f".format(maxDur)}s）",
                        fontSize = 11.sp,
                        color = MutedText
                    )
                }
                // Visual Golden Peak Center (peakSec) Bar inside Source Clip
                val peakFrac = (clip.peakSec / max(0.5f, maxDur)).coerceIn(0.05f, 0.95f)
                val inFrac = (clip.inSec / max(0.5f, maxDur)).coerceIn(0f, 0.95f)
                val outFrac = (clip.outSec / max(0.5f, maxDur)).coerceIn(inFrac + 0.04f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("⭐ AI 黃金核心點：${"%.1f".format(clip.peakSec)}s", fontSize = 10.sp, color = AmberAccent, fontWeight = FontWeight.SemiBold)
                        Text("選取區間 ${"%.1f".format(clip.inSec)}s – ${"%.1f".format(clip.outSec)}s", fontSize = 10.sp, color = MutedText)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xFF0A0F18))
                    ) {
                        Row(Modifier.fillMaxSize()) {
                            if (inFrac > 0.005f) Spacer(Modifier.weight(inFrac))
                            Box(
                                Modifier
                                    .weight((outFrac - inFrac).coerceAtLeast(0.03f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(TealAccent.copy(alpha = 0.55f))
                            )
                            val tailW = (1f - outFrac).coerceAtLeast(0f)
                            if (tailW > 0.005f) Spacer(Modifier.weight(tailW))
                        }
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(peakFrac))
                            Box(Modifier.size(8.dp).clip(CircleShape).background(AmberAccent))
                            Spacer(Modifier.weight((1f - peakFrac).coerceAtLeast(0.01f)))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("開頭 In：${"%.1f".format(clip.inSec)}s", fontSize = 12.sp, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioPill(label = "-0.5s", selected = false, onClick = {
                            val v = max(0f, clip.inSec - 0.5f)
                            onUpdateClip(clip.copy(inSec = (v * 10f).toInt() / 10f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                        })
                        StudioPill(label = "+0.5s", selected = false, onClick = {
                            val v = min(clip.outSec - 0.5f, clip.inSec + 0.5f)
                            onUpdateClip(clip.copy(inSec = (v * 10f).toInt() / 10f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                        })
                    }
                }
                val inMax = max(0.5f, clip.outSec - 0.5f)
                Slider(
                    value = clip.inSec.coerceIn(0f, inMax),
                    onValueChange = { v ->
                        val nextIn = min(clip.outSec - 0.5f, max(0f, v))
                        onUpdateClip(clip.copy(inSec = (nextIn * 10f).toInt() / 10f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                    },
                    valueRange = 0f..inMax,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("結尾 Out：${"%.1f".format(clip.outSec)}s", fontSize = 12.sp, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioPill(label = "-0.5s", selected = false, onClick = {
                            val v = max(clip.inSec + 0.5f, clip.outSec - 0.5f)
                            onUpdateClip(clip.copy(outSec = (v * 10f).toInt() / 10f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                        })
                        StudioPill(label = "+0.5s", selected = false, onClick = {
                            val v = min(maxDur, clip.outSec + 0.5f)
                            onUpdateClip(clip.copy(outSec = (v * 10f).toInt() / 10f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                        })
                    }
                }
                val outMin = clip.inSec + 0.5f
                val outMax = max(outMin + 0.5f, maxDur)
                var autoBeatSnap by remember { mutableStateOf(true) }
                val curEndTimeline = clipStartInTimelineSec + clip.playDurationSec
                val nearbyCues = remember(musicBeatCues, clipStartInTimelineSec, clip.inSec, maxDur, clip.speed) {
                    val minEndT = clipStartInTimelineSec + 0.5f / clip.speed.coerceAtLeast(0.5f)
                    val maxEndT = clipStartInTimelineSec + (maxDur - clip.inSec) / clip.speed.coerceAtLeast(0.5f)
                    musicBeatCues
                        .filter { (t, _) -> t in minEndT..maxEndT }
                        .sortedBy { (t, _) -> kotlin.math.abs(t - curEndTimeline) }
                        .take(4)
                        .sortedBy { it.first }
                }
                val nearestCue = nearbyCues.minByOrNull { kotlin.math.abs(it.first - curEndTimeline) }

                Slider(
                    value = clip.outSec.coerceIn(outMin, outMax),
                    onValueChange = { v ->
                        var nextOut = max(clip.inSec + 0.5f, min(maxDur, v))
                        if (autoBeatSnap && nearbyCues.isNotEmpty()) {
                            val candEndT = clipStartInTimelineSec + (nextOut - clip.inSec) / clip.speed.coerceAtLeast(0.5f)
                            val snapTarget = nearbyCues.minByOrNull { kotlin.math.abs(it.first - candEndT) }
                            if (snapTarget != null && kotlin.math.abs(snapTarget.first - candEndT) <= 0.22f) {
                                val snappedDur = (snapTarget.first - clipStartInTimelineSec) * clip.speed.coerceAtLeast(0.5f)
                                nextOut = (clip.inSec + snappedDur).coerceIn(min(clip.inSec + 0.5f, maxDur), maxDur)
                            }
                        }
                        val roundedOut = if (autoBeatSnap) (nextOut * 1000f).roundToInt() / 1000f else (nextOut * 10f).toInt() / 10f
                        onUpdateClip(clip.copy(outSec = roundedOut, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                    },
                    valueRange = outMin..outMax,
                    colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                )

                // v6.2 Nearest Music Beat / Stutter / Dynamic Shift Magnetic Snap Assistant!
                if (nearbyCues.isNotEmpty()) {
                    val deltaNearest = nearestCue?.let { it.first - curEndTimeline } ?: 99f
                    val isSnapped = kotlin.math.abs(deltaNearest) <= 0.14f
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0E1B24))
                            .border(1.dp, if (isSnapped) TealAccent else Color(0xFF1F4E5F), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (isSnapped) "✅ 已精準踩在「${nearestCue?.second}」(${"%.1f".format(nearestCue?.first ?: 0f)}s)！"
                                else "🎵 本鏡結尾 ${"%.1f".format(curEndTimeline)}s · 距「${nearestCue?.second}」${if (deltaNearest >= 0) "+" else ""}${"%.2f".format(deltaNearest)}s",
                                fontSize = 11.sp,
                                color = if (isSnapped) TealAccent else AmberAccent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            StudioPill(
                                label = if (autoBeatSnap) "🧲自動吸附:開" else "🧲自動吸附:關",
                                selected = autoBeatSnap,
                                onClick = { autoBeatSnap = !autoBeatSnap },
                                accentColor = TealAccent
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            nearbyCues.forEach { (cueT, cueLabel) ->
                                val active = kotlin.math.abs(cueT - curEndTimeline) <= 0.14f
                                StudioPill(
                                    label = "🧲 $cueLabel ${"%.1f".format(cueT)}s",
                                    selected = active,
                                    onClick = {
                                        val wantRaw = (cueT - clipStartInTimelineSec) * clip.speed.coerceAtLeast(0.5f)
                                        val snappedOut = (clip.inSec + wantRaw).coerceIn(min(clip.inSec + 0.5f, maxDur), maxDur)
                                        onUpdateClip(clip.copy(outSec = (snappedOut * 1000f).roundToInt() / 1000f, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                                    },
                                    accentColor = if (cueLabel.contains("頓點") || cueLabel.contains("轉折")) AmberAccent else TealAccent
                                )
                            }
                        }
                    }
                }
            }

            // Speed Selection + Speed Ramp Curves
            Text("播放速度與曲線變速（Speed Ramp）", fontSize = 12.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                    StudioPill(
                        label = "${spd}x",
                        selected = clip.speed == spd,
                        onClick = { onUpdateClip(clip.copy(speed = spd, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER)) },
                        accentColor = BlueAccent
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "none" to "等速播放",
                    "whip_in_out" to "⚡ 甩鏡進出加速",
                    "hero_slowmo" to "🎬 高光慢動作曲線"
                ).forEach { (id, lbl) ->
                    StudioPill(
                        label = lbl,
                        selected = clip.speedRamp == id,
                        onClick = { onUpdateClip(clip.copy(speedRamp = id, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER)) },
                        accentColor = AmberAccent
                    )
                }
            }

            // Collapsible Per-Clip Micro Color Grading (Exposure / Contrast / Warmth)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgElev)
                    .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                    .clickable { showColorTuner = !showColorTuner }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("☀️ 本鏡微調（曝光 / 對比 / 暖度救片）", fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                Text(if (showColorTuner) "▲" else "▼", fontSize = 11.sp, color = MutedText)
            }
            if (showColorTuner) {
                StudioCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("曝光 ${"%+.2f".format(clip.exposure)}", fontSize = 11.sp, color = MutedText)
                        Text(
                            "↺ 歸零",
                            fontSize = 11.sp,
                            color = TealAccent,
                            modifier = Modifier.clickable {
                                onUpdateClip(clip.copy(exposure = 0f, contrast = 0f, warmth = 0f))
                            }
                        )
                    }
                    Slider(
                        value = clip.exposure,
                        onValueChange = { onUpdateClip(clip.copy(exposure = it)) },
                        valueRange = -0.5f..0.5f,
                        colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                    )
                    Text("對比 ${"%+.2f".format(clip.contrast)}", fontSize = 11.sp, color = MutedText)
                    Slider(
                        value = clip.contrast,
                        onValueChange = { onUpdateClip(clip.copy(contrast = it)) },
                        valueRange = -0.4f..0.4f,
                        colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                    )
                    Text("暖度 ${"%+.2f".format(clip.warmth)}", fontSize = 11.sp, color = MutedText)
                    Slider(
                        value = clip.warmth,
                        onValueChange = { onUpdateClip(clip.copy(warmth = it)) },
                        valueRange = -0.4f..0.4f,
                        colors = SliderDefaults.colors(thumbColor = AmberAccent, activeTrackColor = AmberAccent)
                    )
                    StudioPill(
                        label = "✨ 一鍵同步此調色到同景點所有鏡頭",
                        selected = true,
                        onClick = onSyncColorToScene,
                        accentColor = TealAccent,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Single-clip Subtitle + 1-Tap Voice Speech-to-Text
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (clip.hasSpeech) {
                    StudioBadge(text = "🗣️ 已偵測人聲（匯出自動人聲優先）", color = AmberAccent)
                } else {
                    Text("本鏡字幕", fontSize = 12.sp, color = MutedText)
                }
                StudioPill(
                    label = "🎙️ 語音轉字幕",
                    selected = true,
                    onClick = {
                        try {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "請說出這顆鏡頭的字幕內容")
                            }
                            speechLauncher.launch(intent)
                        } catch (_: Exception) {}
                    },
                    accentColor = BlueAccent
                )
            }
            OutlinedTextField(
                value = clip.subtitleText,
                onValueChange = { onUpdateClip(clip.copy(subtitleText = it)) },
                label = { Text("本鏡單句字幕（留空保持呼吸感）", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Same-scene alternate visual thumbnail picker + swap button
            if (sameSceneAltCount > 0 || sameSceneAlts.isNotEmpty()) {
                val altCnt = max(sameSceneAltCount, sameSceneAlts.size)
                StudioGradientButton(
                    text = if (showAltPicker) "▲ 收起同景點備用鏡選單" else "🔄 挑選同景點備用鏡（還有 $altCnt 顆候選）",
                    onClick = {
                        if (sameSceneAlts.isNotEmpty()) showAltPicker = !showAltPicker
                        else onSwapAlternate()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    isTeal = false
                )
                if (showAltPicker && sameSceneAlts.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sameSceneAlts.forEach { alt ->
                            Column(
                                modifier = Modifier
                                    .width(124.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ElevBg)
                                    .border(1.dp, TealAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                    .clickable { onPickSpecificAlternate(alt) }
                            ) {
                                Box(Modifier.fillMaxWidth().height(72.dp).background(Color.Black)) {
                                    if (alt.thumbnail != null) {
                                        Image(
                                            bitmap = alt.thumbnail.asImageBitmap(),
                                            contentDescription = alt.displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    val altGrade = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.gradeClip(alt)
                                    val altGradeCol = when (altGrade) {
                                        com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN -> AmberAccent
                                        com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE -> TealAccent
                                        com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT -> BlueAccent
                                        com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.X_REJECT -> DangerRed
                                        else -> MutedText
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(Color(0xCC090C12))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(altGrade.labelZh, fontSize = 9.sp, color = altGradeCol, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Column(Modifier.padding(6.dp)) {
                                    val diffHint = when {
                                        alt.shotScale != clip.shotScale -> "景別：${alt.shotScale.label}"
                                        alt.motionScore < clip.motionScore - 0.12f -> "運鏡更沉穩"
                                        alt.highlightScore > 0.78f -> "👑 S級神畫面"
                                        else -> "${alt.subjectType.icon}${alt.subjectType.label}"
                                    }
                                    Text("${"%.1f".format(alt.inSec)}s–${"%.1f".format(alt.outSec)}s", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Text(diffHint, fontSize = 9.sp, color = TealAccent, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            if (onSplitClip != null && clip.rawDurationSec >= 1.6f) {
                StudioPill(
                    label = "✂️ 從黃金點一分為二（分割成 2 顆獨立鏡頭）",
                    selected = false,
                    onClick = onSplitClip,
                    accentColor = AmberAccent,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (clip.keepOriginalAudio) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🔊 本鏡原音音量：${(clip.originalAudioGain * 100).toInt()}%", fontSize = 11.sp, color = MutedText)
                    StudioPill(
                        label = if (clip.originalAudioGain >= 0.95f) "✓ 已放大原音" else "🗣️ 放大原音",
                        selected = clip.originalAudioGain >= 0.95f,
                        onClick = {
                            val nextG = if (clip.originalAudioGain >= 0.95f) 0.45f else 1.0f
                            onUpdateClip(clip.copy(originalAudioGain = nextG, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER))
                        },
                        accentColor = AmberAccent
                    )
                }
                Slider(
                    value = clip.originalAudioGain.coerceIn(0.1f, 1.0f),
                    onValueChange = { g -> onUpdateClip(clip.copy(originalAudioGain = g, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER)) },
                    valueRange = 0.1f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(
                        label = if (clip.keepOriginalAudio) "🔊 保留原音" else "🔇 靜音",
                        selected = clip.keepOriginalAudio,
                        onClick = { onUpdateClip(clip.copy(keepOriginalAudio = !clip.keepOriginalAudio)) },
                        accentColor = TealAccent
                    )
                    StudioPill(
                        label = if (clip.locked) "🔒 已鎖定" else "🔓 鎖定",
                        selected = clip.locked,
                        onClick = { val nextLock = !clip.locked; onUpdateClip(clip.copy(locked = nextLock, lockLevel = if (nextLock) com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER else com.travelaieditor.nativeapp.model.ClipLockLevel.NONE)) },
                        accentColor = AmberAccent
                    )
                }
                Button(
                    onClick = onRemove,
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("🗑️ 移除此鏡", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectPeekBottomSheet(
    select: SelectClip,
    editorialGrade: com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT,
    onToggleMust: () -> Unit,
    onToggleExclude: () -> Unit,
    onAppendToTimeline: () -> Unit,
    onOverrideSubject: (com.travelaieditor.nativeapp.model.SubjectType, com.travelaieditor.nativeapp.model.PersonRole, String) -> Unit = { _, _, _ -> },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val exoPlayer = remember(select.uri, select.id) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            val startMs = (select.inSec * 1000f).toLong().coerceAtLeast(0L)
            val endMs = (select.outSec * 1000f).toLong().coerceAtLeast(startMs + 500L)
            setMediaItem(
                MediaItem.Builder()
                    .setUri(select.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(startMs)
                            .setEndPositionMs(endMs)
                            .build()
                    )
                    .build()
            )
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(select.colorTag.hex)))
                Text(select.colorTag.label, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                StudioBadge(text = "${select.rollType}-Roll", color = TealAccent)
                val (gradeTxt, gradeCol) = when (editorialGrade) {
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN -> "👑 S極好" to AmberAccent
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE -> "🔥 A很好" to TealAccent
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.B_SUPPORT -> "✨ B好" to BlueAccent
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.C_RESERVE -> "👌 C尚可" to Color(0xFFD1D5DB)
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.T_TRANSIT -> "🚶 T過場" to MutedText
                    com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.X_REJECT -> "⛔ X不可用" to DangerRed
                }
                StudioBadge(text = gradeTxt, color = gradeCol)
            }
            Text(
                "${select.displayName}  ·  ${"%.1f".format(select.inSec)}s → ${"%.1f".format(select.outSec)}s",
                fontSize = 12.sp,
                color = MutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(1.dp, BorderCol, RoundedCornerShape(14.dp))
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            }

            // v23.0 Obsidian Cinema Pro Telemetry Dashboard + Effective Multi-Sensor Human Ratio (Bug #2 Fix)
            var showFullForensic by remember(select.id) { mutableStateOf(false) }
            // v24.0 Core #2: Unified Single Source of Truth (NEVER contradicts 純景純物!)
            val effectiveHumanRatio = com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.computeUnifiedHumanRatio(
                root1Entity = select.root1Entity,
                faceAreaRatio = select.faceAreaRatio,
                foregroundFaceCount = select.foregroundFaceCount,
                hasBackViewPose = select.hasBackViewPose
            )
            val v24SafetyVerdict = remember(select.id) { com.travelaieditor.nativeapp.engine.SafetyCringeGate.evaluate(select) }
            val v24DecisionTrace = remember(select.id) { com.travelaieditor.nativeapp.engine.DecisionTelemetryEngine.getClipDecision(select.id) }
            val fgPct = (effectiveHumanRatio * 100f).toInt().coerceIn(0, 100)
            val energyPct = (select.emotionalEnergy * 100f).toInt().coerceIn(0, 100)
            val nimaDisplay = if (select.nimaScore10 > 0f) "%.1f".format(select.nimaScore10) else "--"
            val framingOk = select.faceCroppedRatio < 0.45f && select.headCutRatio < 0.45f

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF111116))
                    .border(0.6.dp, BorderCol, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🔬 v25.0 二十四層認知鑑識儀表", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                    StudioBadge(
                        text = if (framingOk) "✅ 構圖居中正常" else "⚠️ 邊緣切臉風險",
                        color = if (framingOk) TealAccent else AmberAccent
                    )
                }

                // 3-Column Aligned Core Metrics Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(0.5.dp, BorderCol, RoundedCornerShape(10.dp))
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("${fgPct}% / ${100 - fgPct}%", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary)
                        Text("人物 / 景物", fontSize = 9.5.sp, color = MutedText)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(0.5.dp, BorderCol, RoundedCornerShape(10.dp))
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("${energyPct}%", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = AmberAccent)
                        Text("情感能量", fontSize = 9.5.sp, color = MutedText)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(0.5.dp, BorderCol, RoundedCornerShape(10.dp))
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("$nimaDisplay/10", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = TealAccent)
                        Text("NIMA 美學", fontSize = 9.5.sp, color = MutedText)
                    }
                }

                // Compact Summary Line (Chapter + Subject + Top Semantic)
                val secSubStr = select.secondarySubject?.let { " ＋ ${it.icon}${it.label}" } ?: ""
                val regStr = if (select.regionCode != "AUTO") " · 🌏${select.regionCode}" else ""
                Text(
                    "📍 Day ${select.dayIndex} 第 ${select.sceneGroupId} 站${if (select.geoSpotName.isNotBlank()) "（${select.geoSpotName}）" else ""}$regStr ｜ ${select.subjectType.icon}${select.subjectType.label}$secSubStr",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                if (select.clipTopSummary.isNotBlank()) {
                    Text(
                        "🧠 ${select.clipTopSummary.split(" · ").take(2).joinToString(" · ")}",
                        fontSize = 10.5.sp,
                        color = Color(0xFFC084FC),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (select.cognitiveReason.isNotBlank()) {
                    Text(
                        "💡 思考推論：${select.cognitiveReason}",
                        fontSize = 10.sp,
                        color = if (select.needsUserConfirm) AmberAccent else Color(0xFF38BDF8),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // v19.1 5-Root Orthogonal Taxonomy Capsule Row
                if (select.root1Entity.isNotBlank()) {
                    val capsules = listOf(
                        com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.labelZh(select.root1Entity) to Color(0xFF38BDF8),
                        com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.labelZh(select.root2Activity) to Color(0xFF34D399),
                        com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.labelZh(select.root3Place) to Color(0xFFA78BFA),
                        com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.labelZh(select.root4Climate) to Color(0xFFFBBF24),
                        com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.labelZh(select.root5Intent) to Color(0xFFF472B6)
                    ).filter { it.first.isNotBlank() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        capsules.forEach { (lbl, tint) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1A1A22))
                                    .border(0.6.dp, tint.copy(alpha = 0.34f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(lbl, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, color = TextPrimary.copy(alpha = 0.90f))
                            }
                        }
                    }
                } else {
                    Text(
                        "ℹ️ 舊版快取片段，重新分析即可啟用 v23.1 六維全能標籤",
                        fontSize = 9.5.sp,
                        color = MutedText
                    )
                }

                // Collapsible Full 13-Engine Technical Details Drawer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElevBg)
                        .clickable { showFullForensic = !showFullForensic }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (showFullForensic) "收合 13 引擎完整鑑識細節" else "展開 13 引擎完整鑑識紀錄（0.10s · OCR · 攝影指導）",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = SkyAccent
                    )
                    Text(if (showFullForensic) "▴" else "▾", fontSize = 12.sp, color = SkyAccent)
                }

                if (showFullForensic) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (select.forensicNotebook.isNotBlank()) {
                            Text("📝 ${select.forensicNotebook}", fontSize = 10.sp, color = AmberAccent)
                        }
                        val dnaLine = buildList {
                            add("🔥${select.moodTone}")
                            add("🎬${select.storyRole}")
                            add("💎稀缺 ${(select.tripUniqueness * 100).toInt()}%")
                            if (select.envProfile != "CLEAR") add("🛡️${select.envProfile}")
                            if (select.captureGrammar != "NORMAL") add("🎥${select.captureGrammar}")
                            if (select.isStepProgression) add("🔄步驟遞進")
                            if (select.rescuedInStage56) add("🔎階段5-6補撈")
                        }.joinToString(" · ")
                        Text("🧬 10 軸基因：$dnaLine", fontSize = 10.sp, color = Color(0xFF67E8F9))
                        val metaParts = buildList {
                            add("${select.captureFps.toInt()}fps")
                            if (select.isHdr10Bit) add("10-bit HDR")
                            if (select.isSilentTimelapse) add("靜音縮時")
                            if (select.captureHourOfDay >= 0) add("${select.captureHourOfDay}時拍攝")
                            if (select.albumBucketName.isNotBlank()) add("📁${select.albumBucketName}")
                        }
                        Text("🎞️ 規格：${metaParts.joinToString(" · ")}", fontSize = 10.sp, color = BlueAccent)
                        if (select.clipCriticNote.isNotBlank()) {
                            val poseExtra = buildList {
                                if (select.hasBackViewPose) add("🚶背影骨架")
                                if (select.isBacklitDarkSubject) add("☀️逆光補亮")
                                if (kotlin.math.abs(select.headYawDeg) >= 10f) add("Yaw ${select.headYawDeg.toInt()}°")
                            }.joinToString(" · ")
                            Text(
                                "🎬 攝影指導：${select.clipCriticNote}${if (poseExtra.isNotBlank()) " ｜ $poseExtra" else ""}",
                                fontSize = 10.sp,
                                color = AmberAccent
                            )
                        }
                        Text(
                            "👁️ ML Kit：${select.rawLabels.take(6).joinToString(" · ").ifBlank { "無原始標籤" }}",
                            fontSize = 10.sp,
                            color = MutedText
                        )
                        Text(
                            "🎭 微表情：${select.faceExpressionLabel.ifBlank { "無人臉" }} ｜ 📐 ${select.shotScale.label}（景深 ${(select.shallowDepthScore * 100).toInt()}% · 傾斜 ${"%.1f".format(select.horizonTiltDeg)}° · 動態 ${(select.motionScore * 100).toInt()}%）",
                            fontSize = 10.sp,
                            color = MutedText
                        )
                        Text(
                            "🎙️ 音訊：${select.audioSceneTag}（原音人聲：${if (select.hasSpeech) "有" else "無"}）｜ 🎯 黃金核：${"%.1f".format(select.coreStartSec)}s→${"%.1f".format(select.coreEndSec)}s（${editorialGrade.labelZh}）",
                            fontSize = 10.sp,
                            color = MutedText
                        )
                        if (select.detectedSignText.isNotBlank()) {
                            Text("🪧 OCR 看板：${select.detectedSignText}", fontSize = 10.sp, color = TealAccent)
                        }
                    }
                }
            }

            // 1-Tap Manual AI Subject & Custom Sub-Category + Person-Role Override!
            var customTagInput by remember(select.id) { mutableStateOf(if (select.isMemoryLocked) select.subClusterTag else "") }
            Text("🏷️ 手動校正主大類（1 秒永久記憶）", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                com.travelaieditor.nativeapp.model.SubjectType.entries.forEach { st ->
                    StudioPill(
                        label = "${st.icon}${st.label}",
                        selected = select.subjectType == st,
                        onClick = {
                            customTagInput = "${st.icon} ${st.label}"
                            onOverrideSubject(st, select.personRole, customTagInput)
                        },
                        accentColor = if (st == com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT) DangerRed else TealAccent
                    )
                }
            }
            Text("✨ 自訂／新增本趟專屬子分類（例：🦆 鴨川跳石、🎪 京都手作市集）", fontSize = 11.sp, color = AmberAccent, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customTagInput,
                    onValueChange = { customTagInput = it },
                    placeholder = { Text("輸入自訂子分類名稱", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = "✓ 套用",
                    selected = true,
                    onClick = { onOverrideSubject(select.subjectType, select.personRole, customTagInput) },
                    accentColor = AmberAccent
                )
            }
            Text("👥 人物角色權重", fontSize = 11.sp, color = MutedText)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                com.travelaieditor.nativeapp.model.PersonRole.entries.forEach { pr ->
                    StudioPill(
                        label = "${pr.icon}${pr.label}",
                        selected = select.personRole == pr,
                        onClick = { onOverrideSubject(select.subjectType, pr, customTagInput) },
                        accentColor = if (pr == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST) AmberAccent else BlueAccent
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioPill(
                    label = if (select.mustInclude) "★ 已設必用" else "☆ 標記必用",
                    selected = select.mustInclude,
                    onClick = onToggleMust,
                    accentColor = AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                StudioPill(
                    label = if (select.excluded) "↩ 恢復使用" else "✕ 排除此段",
                    selected = select.excluded,
                    onClick = onToggleExclude,
                    accentColor = DangerRed,
                    modifier = Modifier.weight(1f)
                )
            }

            StudioGradientButton(
                text = "＋ 直接加入剪輯時間軸",
                onClick = {
                    onAppendToTimeline()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                isTeal = true
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransitionPickerSheet(
    title: String,
    currentId: String,
    currentDurSec: Float = 0.60f,
    onPick: (String, Float) -> Unit,
    onApplyToAllSceneChanges: ((String, Float) -> Unit)? = null,
    onResetAllHardCut: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCat by remember { mutableStateOf("雙鏡融合") }
    var chosenId by remember(currentId) { mutableStateOf(currentId) }
    var durSec by remember(currentDurSec) { mutableStateOf(currentDurSec.coerceIn(0.50f, 5.00f)) }
    val categories = listOf("全部", "雙鏡融合", "電影基礎", "動感運鏡", "幾何遮罩", "風格光效")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                StudioBadge(text = "共 ${StudioCatalogs.TRANSITIONS.size} 種（含12種雙鏡融合）", color = TealAccent)
            }

            // Individual Transition Duration Fine-Tuner (0.2s - 1.5s)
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
                    Text("⏱️ 本處轉場時長（0.5 – 5.0 秒）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                    Text("${"%.1f".format(durSec)} 秒", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
                Slider(
                    value = durSec.coerceIn(0.50f, 5.00f),
                    onValueChange = { v -> durSec = (v * 10f).roundToInt() / 10f },
                    valueRange = 0.50f..5.00f,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0.5f to "0.5s", 1.0f to "1.0s", 2.0f to "2.0s", 3.5f to "3.5s", 5.0f to "5.0s").forEach { (sec, lbl) ->
                        StudioPill(
                            label = lbl,
                            selected = kotlin.math.abs(durSec - sec) < 0.08f,
                            onClick = { durSec = sec },
                            accentColor = TealAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                StudioGradientButton(
                    text = "✓ 套用「${StudioCatalogs.transitionById(chosenId).name}」(${"%.1f".format(durSec)}s)",
                    onClick = { onPick(chosenId, durSec) },
                    modifier = Modifier.fillMaxWidth(),
                    isTeal = true
                )
                if (onApplyToAllSceneChanges != null || onResetAllHardCut != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        if (onApplyToAllSceneChanges != null) {
                            StudioPill(
                                label = "✨ 套用所有換景處",
                                selected = false,
                                onClick = { onApplyToAllSceneChanges(chosenId, durSec) },
                                accentColor = BlueAccent,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (onResetAllHardCut != null) {
                            StudioPill(
                                label = "✂️ 全片重設硬切",
                                selected = false,
                                onClick = { onResetAllHardCut() },
                                accentColor = DangerRed,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    StudioPill(
                        label = if (cat == "雙鏡融合") "✨ 雙鏡融合" else cat,
                        selected = selectedCat == cat,
                        onClick = { selectedCat = cat },
                        accentColor = if (cat == "雙鏡融合") TealAccent else BlueAccent
                    )
                }
            }

            val visible = remember(selectedCat) {
                if (selectedCat == "全部") StudioCatalogs.TRANSITIONS
                else StudioCatalogs.TRANSITIONS.filter { it.category == selectedCat }
            }
            val grouped = visible.groupBy { it.category }
            grouped.forEach { (cat, list) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(cat, fontSize = 12.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        list.forEach { t ->
                            StudioPill(
                                label = t.name,
                                selected = t.id == chosenId,
                                onClick = { chosenId = t.id },
                                accentColor = if (t.category == "雙鏡融合") TealAccent else BlueAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddClipBottomSheet(
    selects: List<SelectClip>,
    onPick: (SelectClip) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text("＋ 從四色精選補入鏡頭", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 420.dp)
            ) {
                items(selects.filter { !it.excluded }) { s ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevBg)
                            .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
                            .clickable { onPick(s) }
                    ) {
                        if (s.thumbnail != null) {
                            Image(
                                bitmap = s.thumbnail.asImageBitmap(),
                                contentDescription = s.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(92.dp)
                            )
                        }
                        Column(Modifier.padding(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(Color(s.colorTag.hex)))
                                Text("${"%.1f".format(s.inSec)}s–${"%.1f".format(s.outSec)}s", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Text(s.summary, fontSize = 11.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBoostBottomSheet(
    state: StudioUiState,
    onSaveOnlineConfig: (Boolean, String) -> Unit,
    onRunLocalCopywriter: () -> Unit,
    onRunCloudCopywriter: () -> Unit,
    onExportDna: () -> String,
    onImportDna: (String) -> Unit,
    onResetMemory: () -> Unit,
    onExportBackupZip: () -> Unit = {},
    onRestoreBackupZip: () -> Unit = {},
    onRestoreMemorySnapshot: () -> Unit = {},
    onRecomputeRulesV24: () -> Unit = {},
    onAuditUriHealth: () -> Unit = {},
    onRunStorageGc: () -> Unit = {},
    onExportFcpxmlEdl: () -> Unit = {},
    onExportPortableProject: () -> Unit = {},
    onExportTelemetryJson: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var enabled by remember(state.onlineBoostEnabled) { mutableStateOf(state.onlineBoostEnabled) }
    var apiKey by remember(state.geminiApiKey) { mutableStateOf(state.geminiApiKey) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⚙️ 系統設定與可選聯網 AI 增強", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                StudioBadge(
                    text = if (state.onlineBoostEnabled) "🌐 聯網增強中" else "⚡ 純單機模式",
                    color = if (state.onlineBoostEnabled) TealAccent else AmberAccent
                )
            }

            // 100% Offline Zero-API Copywriter (Never fails!)
            StudioCard {
                Text("🎲 本機靈感文案引擎（免連網・永不失敗）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AmberAccent)
                Text(
                    "不依賴任何雲端 API！根據專案主題、情緒與偵測到的光影（日景／夕陽／夜景），瞬間產出電影感片頭、三行字卡與 IG Reels 貼文文案。",
                    fontSize = 11.sp,
                    color = MutedText
                )
                StudioGradientButton(
                    text = "🎲 一鍵生成 / 換一組本機靈感文案",
                    onClick = onRunLocalCopywriter,
                    modifier = Modifier.fillMaxWidth(),
                    isTeal = true
                )
            }

            StudioCard {
                Text("🔬 v23.1 離線 AI 引擎狀態（6 階段 100% 全看・雙執行緒並行 CLIP・導演靈魂大腦）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealAccent)
                Text("即時驗證每套打包在手機內的離線 AI 模型載入狀態、實際推論次數與耗時。", fontSize = 11.sp, color = MutedText)
                val telemetry = remember(state.selects.size, state.musicList.size, state.timeline.reviewRounds) {
                    com.travelaieditor.nativeapp.engine.AiRuntimeTelemetry.getAllStatuses()
                }
                telemetry.forEach { m ->
                    val badgeCol = when (m.state) {
                        "ACTIVE" -> TealAccent
                        "FALLBACK" -> AmberAccent
                        "ERROR" -> Color(0xFFFF5C72)
                        else -> MutedText
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(BgElev)
                            .border(0.5.dp, BorderCol, RoundedCornerShape(9.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.displayName, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text(
                                "${m.engine} · ${if (m.lastError.isNotBlank()) "⚠️ ${m.lastError}" else m.lastResultHint}",
                                fontSize = 9.sp,
                                color = MutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            if (m.inferenceCount > 0) "✅ ${m.inferenceCount}次 · ${m.avgLatencyMs}ms" else m.state,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeCol
                        )
                    }
                }
            }

            StudioCard {
                Text("💾 換手機跨裝置備份＆審美快照", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AmberAccent)
                Text("一鍵將所有草稿與個人審美記憶打包為 .zip，未來換任何高階 Android 手機都能無縫還原！", fontSize = 11.sp, color = MutedText)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPill(label = "📦 匯出 .zip 備份", selected = true, onClick = onExportBackupZip, accentColor = TealAccent, modifier = Modifier.weight(1f))
                    StudioPill(label = "📥 還原 .zip 備份", selected = false, onClick = onRestoreBackupZip, accentColor = BlueAccent, modifier = Modifier.weight(1f))
                }
                StudioPill(
                    label = "🕰️ 還原上一份審美記憶快照（防學歪一鍵回溯）",
                    selected = false,
                    onClick = onRestoreMemorySnapshot,
                    accentColor = AmberAccent,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // v24.0 20-Core Engine Toolbox Card
            StudioCard {
                Text("⚙️ v25.0 二十四層認知大腦工具箱", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealAccent)
                val backboneCtx = androidx.compose.ui.platform.LocalContext.current
                val activeBackbone = remember { com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite.activeClipBackboneName(backboneCtx) }
                Text("視覺底座：$activeBackbone · 含 12×12 萬用樹、1-Shot 記憶、0.2 秒規則重算與匿名診斷匯出。", fontSize = 11.sp, color = MutedText)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onRecomputeRulesV24, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("⚡ 0.2s 規則重算", fontSize = 10.5.sp, maxLines = 1)
                    }
                    OutlinedButton(onClick = onAuditUriHealth, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("🔗 URI 健康體檢", fontSize = 10.5.sp, maxLines = 1)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onExportFcpxmlEdl, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("🎬 匯出 FCPXML/EDL", fontSize = 10.5.sp, maxLines = 1)
                    }
                    OutlinedButton(onClick = onExportPortableProject, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("📦 封裝 .taiproj", fontSize = 10.5.sp, maxLines = 1)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onRunStorageGc, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("🧹 清理暫存快取", fontSize = 10.5.sp, maxLines = 1)
                    }
                    OutlinedButton(onClick = onExportTelemetryJson, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                        Text("🩺 黑盒診斷報告", fontSize = 10.5.sp, maxLines = 1)
                    }
                }
            }

            // Optional Online Gemini AI Director Boost
            StudioCard {
                Text("🌐 選配：Gemini 雲端導演看圖寫文案", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealAccent)
                Text(
                    "預設 100% 離線運作。若開啟聯網增強並填入免費 Gemini API Key，AI 會實際「看懂」你的旅遊畫面，一鍵產出電影感片頭、三行字卡與可直接發 IG Reels 的療癒文案！",
                    fontSize = 11.sp,
                    color = MutedText
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPill(
                        label = "⚡ 純單機離線",
                        selected = !enabled,
                        onClick = { enabled = false },
                        modifier = Modifier.weight(1f)
                    )
                    StudioPill(
                        label = "🌐 啟用聯網 AI 增強",
                        selected = enabled,
                        onClick = { enabled = true },
                        accentColor = TealAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (enabled) {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("Gemini API Key（安全存在本機）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioGradientButton(
                    text = "💾 儲存連線模式設定",
                    onClick = { onSaveOnlineConfig(enabled, apiKey) },
                    modifier = Modifier.fillMaxWidth(),
                    isTeal = false
                )
                if (state.onlineBoostEnabled && state.geminiApiKey.isNotBlank()) {
                    StudioGradientButton(
                        text = if (state.isCloudThinking) "⏳ Gemini 正在看圖寫文案..." else "✨ AI 看圖寫片頭字卡 & IG Reels 文案",
                        onClick = onRunCloudCopywriter,
                        enabled = !state.isCloudThinking,
                        modifier = Modifier.fillMaxWidth(),
                        isTeal = true
                    )
                }
                if (state.generatedIgCaption.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgElev)
                            .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("📝 已產出 IG Reels 貼文文案", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                        Text(state.generatedIgCaption, fontSize = 12.sp, color = TextPrimary)
                        StudioPill(
                            label = "📋 一鍵複製文案",
                            selected = true,
                            onClick = { clipboard.setText(AnnotatedString(state.generatedIgCaption)) },
                            accentColor = BlueAccent
                        )
                    }
                }
            }

            // Self-Evolving Director Growth System & Local Aesthetic Memory
            val growthCtx = LocalContext.current
            val profile = remember(state.aestheticSummary) { AestheticMemory.getGrowthProfile(growthCtx) }
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🧠 專屬剪輯大腦成長系統", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    StudioBadge(text = profile.title, color = AmberAccent)
                }
                LinearProgressIndicator(
                    progress = { (profile.xp.toFloat() / profile.nextLevelXp.coerceAtLeast(1)).coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                    color = TealAccent,
                    trackColor = BgElev
                )
                Text("${profile.xp} / ${profile.nextLevelXp} XP · ${profile.dnaSummary}", fontSize = 11.sp, color = MutedText)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPill(
                        label = "📤 複製備份 DNA",
                        selected = true,
                        onClick = {
                            clipboard.setText(AnnotatedString(onExportDna()))
                        },
                        accentColor = BlueAccent,
                        modifier = Modifier.weight(1f)
                    )
                    StudioPill(
                        label = "📥 貼上還原 DNA",
                        selected = false,
                        onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty()
                            onImportDna(pasted)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(onClick = onResetMemory, modifier = Modifier.fillMaxWidth()) {
                    Text("↺ 重置剪輯大腦成長與審美記憶", fontSize = 12.sp, color = DangerRed)
                }
            }

            // v12.0 Cache & Storage Dashboard (B8)
            var cacheBytes by remember {
                mutableStateOf(
                    com.travelaieditor.nativeapp.engine.AnalysisCacheStore.getTotalCacheBytes(growthCtx) +
                        com.travelaieditor.nativeapp.engine.DraftStore.getThumbCacheBytes(growthCtx)
                )
            }
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("💾 快取空間管理", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    StudioBadge(text = "${"%.1f".format(cacheBytes / (1024f * 1024f))} MB", color = TealAccent)
                }
                StudioPill(
                    label = "🧹 一鍵清快取（保留所有專案、AI 記憶與 DNA）",
                    selected = false,
                    onClick = {
                        com.travelaieditor.nativeapp.engine.AnalysisCacheStore.clearAllCache(growthCtx)
                        com.travelaieditor.nativeapp.engine.DraftStore.clearThumbCache(growthCtx)
                        cacheBytes = 0L
                    },
                    accentColor = AmberAccent,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * Full-Timeline Continuous Live Preview Cinema Dialog:
 * Plays all clipped timeline shots sequentially via ExoPlayer, synchronized with
 * background music from musicPlan.startOffsetSec, with live Reels overlays on top!
 * Zero waiting for export!
 */
@Composable
fun FullSequencePreviewDialog(
    doc: TimelineDoc,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentIdx by remember { mutableStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    val transAnim = remember { Animatable(1f) }
    val activeClip = doc.clips.getOrNull(currentIdx)
    val activeTransId = if (currentIdx == 0) doc.introTransition else (activeClip?.transitionIn ?: "hard_cut")
    val activeTransDurMs = ((if (currentIdx == 0) doc.introTransitionDurSec else (activeClip?.transitionDurSec ?: 0.60f)) * 1000f)
        .toInt()
        .coerceIn(500, 5000)

    LaunchedEffect(currentIdx) {
        if (activeTransId != "hard_cut") {
            transAnim.snapTo(0f)
            transAnim.animateTo(1f, animationSpec = tween(durationMillis = activeTransDurMs))
        } else {
            transAnim.snapTo(1f)
        }
    }

    var globalPlaySec by remember { mutableStateOf(0f) }
    val clipStartOffsets = remember(doc.clips) {
        FloatArray(doc.clips.size).also { arr ->
            var acc = 0f
            doc.clips.forEachIndexed { i, c ->
                arr[i] = acc
                acc += c.playDurationSec
            }
        }
    }

    val musicPlayer = remember(doc.musicPlan.musicItem?.uri, doc.musicPlan.startOffsetSec, doc.musicPlan.segments) {
        val segs = doc.musicPlan.segments
        val m = doc.musicPlan.musicItem
        if (segs.isNotEmpty()) {
            ExoPlayer.Builder(context).build().apply {
                val items = segs.map { seg ->
                    val sMs = (seg.startSec * 1000f).toLong().coerceAtLeast(0L)
                    val eMs = (seg.endSec * 1000f).toLong().coerceAtLeast(sMs + 500L)
                    MediaItem.Builder()
                        .setUri(seg.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(sMs)
                                .setEndPositionMs(eMs)
                                .build()
                        )
                        .build()
                }
                setMediaItems(items)
                volume = doc.musicPlan.musicGain.coerceIn(0f, 1f)
                repeatMode = Player.REPEAT_MODE_ALL
                prepare()
                playWhenReady = true
            }
        } else if (m == null) null
        else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(m.uri))
            volume = doc.musicPlan.musicGain.coerceIn(0f, 1f)
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            seekTo((doc.musicPlan.startOffsetSec * 1000f).toLong().coerceAtLeast(0L))
            playWhenReady = true
        }
    }

    // v15.0 CapCut-Grade Single-Decoder Zero-Freeze Preview + Untouched 1.0x Master Music Clock!
    // Uses ONE ExoPlayer (shared 4K hardware decoder, ZERO dual-codec freeze & ZERO SurfaceView overlap!)
    // with setStartsAtKeyFrame(true) + 1.5s safety tail on endPositionMs + audio track disabled when 原音關.
    // The 60fps Master Music Clock triggers instant keyframe switch (<15ms) at every exact beat boundary!
    fun previewVolFor(c: TimelineClip?): Float {
        if (c == null || doc.muteAllOriginalAudio || !c.keepOriginalAudio) return 0f
        val hasM = doc.musicPlan.segments.isNotEmpty() || doc.musicPlan.musicItem != null
        val duck = if (hasM && doc.musicPlan.duckingEnabled && !c.hasSpeech) 0.55f else 1f
        val wind = if (doc.windNoiseFilterEnabled && c.audioSceneTag == "wind_noise") 0.28f else 1f
        val voice = if (c.hasSpeech) 1.30f else 1f
        return (c.originalAudioGain * c.lufsNormGain.coerceIn(0.6f, 1.4f) * duck * wind * voice).coerceIn(0f, 1f)
    }

    val videoPlayer = remember(doc.clips, doc.muteAllOriginalAudio) {
        val fastLoadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 24_000, 150, 300)
            .build()
        ExoPlayer.Builder(context).setLoadControl(fastLoadControl).build().apply {
            setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            // Completely disable audio decoder when 原音關 so Video player NEVER touches Android AudioFlinger!
            if (doc.muteAllOriginalAudio) {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                    .build()
            }
            val items = doc.clips.map { c ->
                val isStaticCard = c.clipKind == com.travelaieditor.nativeapp.model.ClipKind.SOLID_COLOR ||
                    c.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT
                val isCustomImg = c.clipKind == com.travelaieditor.nativeapp.model.ClipKind.CUSTOM_MEDIA &&
                    (context.contentResolver.getType(c.uri)?.startsWith("image/") == true)
                val durMs = (c.playDurationSec * 1000f).toLong().coerceAtLeast(600L)
                if (isStaticCard) {
                    val pw = if (doc.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) 540 else 960
                    val ph = if (doc.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) 960 else 540
                    val cardFile = com.travelaieditor.nativeapp.engine.VideoExporter.renderSolidOrGradientCardPng(context, c, doc, pw, ph, false)
                    MediaItem.Builder().setUri(android.net.Uri.fromFile(cardFile)).setImageDurationMs(durMs + 1500L).build()
                } else if (isCustomImg) {
                    MediaItem.Builder().setUri(c.uri).setImageDurationMs(durMs + 1500L).build()
                } else {
                    val sMs = (c.inSec * 1000f).toLong().coerceAtLeast(0L)
                    val srcMaxMs = (c.sourceDurationSec * 1000f).toLong().coerceAtLeast(sMs + 600L)
                    // +1.5s safety tail guarantees keyframe-fast clip NEVER ends prematurely before music beat!
                    val eMs = ((c.outSec * 1000f).toLong() + 1500L).coerceIn(sMs + 600L, srcMaxMs)
                    MediaItem.Builder()
                        .setUri(c.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(sMs)
                                .setEndPositionMs(eMs)
                                .setStartsAtKeyFrame(true) // Eliminates 4K GOP pre-roll decode freeze!
                                .build()
                        )
                        .build()
                }
            }
            setMediaItems(items)
            val firstClip = doc.clips.firstOrNull()
            setPlaybackSpeed(firstClip?.speed ?: 1.0f)
            volume = previewVolFor(firstClip)
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = true
            prepare()
        }
    }

    var isScrubbing by remember { mutableStateOf(false) }

    // 60fps Untouched 1.0x Master Music Clock -> triggers instant <15ms keyframe switch at exact beat!
    LaunchedEffect(videoPlayer, musicPlayer, isPlaying, doc.clips) {
        var lastWallNs = System.nanoTime()
        val totalDur = doc.totalPlaySec.coerceAtLeast(1f)
        while (true) {
            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastWallNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastWallNs = nowNs

            if (isPlaying && !isScrubbing && doc.clips.isNotEmpty()) {
                val masterSec = if (musicPlayer != null) {
                    if (doc.musicPlan.segments.isNotEmpty()) {
                        val sIdx = musicPlayer.currentMediaItemIndex.coerceIn(0, doc.musicPlan.segments.lastIndex)
                        var acc = 0f
                        for (k in 0 until sIdx) acc += doc.musicPlan.segments[k].playDurationSec
                        acc + (musicPlayer.currentPosition / 1000f)
                    } else {
                        val mDur = doc.musicPlan.musicItem?.durationSec?.coerceAtLeast(1f) ?: 180f
                        val rawRel = (musicPlayer.currentPosition / 1000f) - doc.musicPlan.startOffsetSec
                        if (rawRel >= -0.05f) rawRel.coerceAtLeast(0f) else (rawRel + mDur)
                    }
                } else {
                    (globalPlaySec + dtSec) % totalDur
                }

                if (masterSec >= totalDur - 0.03f) {
                    globalPlaySec = 0f
                    currentIdx = 0
                    videoPlayer.seekTo(0, 0L)
                    val c0 = doc.clips.firstOrNull()
                    videoPlayer.setPlaybackSpeed(c0?.speed ?: 1.0f)
                    videoPlayer.volume = previewVolFor(c0)
                    if (doc.musicPlan.segments.isNotEmpty()) {
                        musicPlayer?.seekTo(0, 0L)
                    } else {
                        musicPlayer?.seekTo((doc.musicPlan.startOffsetSec * 1000f).toLong().coerceAtLeast(0L))
                    }
                } else {
                    globalPlaySec = masterSec.coerceIn(0f, totalDur)
                    // v16.8 Exact index lookup (prevents falling behind by 1 clip on rapid burst cuts!)
                    var targetIdx = doc.clips.lastIndex
                    for (i in doc.clips.indices) {
                        val st = clipStartOffsets.getOrElse(i) { 0f }
                        val en = st + doc.clips[i].playDurationSec
                        if (masterSec < en - 0.015f) {
                            targetIdx = i
                            break
                        }
                    }
                    if (targetIdx != currentIdx) {
                        currentIdx = targetIdx
                        val nextC = doc.clips.getOrNull(targetIdx)
                        val localMs = ((masterSec - clipStartOffsets.getOrElse(targetIdx) { 0f }).coerceAtLeast(0f) * (nextC?.speed ?: 1f) * 1000f).toLong()
                        videoPlayer.seekTo(targetIdx, localMs)
                        videoPlayer.setPlaybackSpeed(nextC?.speed ?: 1.0f)
                        videoPlayer.volume = previewVolFor(nextC)
                    }
                }
            }
            kotlinx.coroutines.delay(16L)
        }
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, videoPlayer, musicPlayer) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                isPlaying = false
                videoPlayer.pause()
                musicPlayer?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            videoPlayer.release()
            musicPlayer?.release()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF505070B))
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("🎬 全片免算圖即時預覽", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Text(
                        "鏡頭 #${(currentIdx + 1).coerceAtMost(doc.clips.size)} / ${doc.clips.size} · ${StudioCatalogs.lutById(doc.lutId).name}",
                        fontSize = 11.sp,
                        color = TealAccent
                    )
                }
                StudioPill(label = "✕ 關閉", selected = false, onClick = onDismiss)
            }

            val isVert = doc.aspectRatio == AspectRatioMode.PORTRAIT_9_16
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .then(
                            if (isVert) Modifier.aspectRatio(9f / 16f)
                            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .border(1.5.dp, BorderStrong, RoundedCornerShape(14.dp))
                ) {
                    var previewStageSize by remember { mutableStateOf(IntSize(1, 1)) }
                    val overlayBoxSizes = remember { androidx.compose.runtime.mutableStateMapOf<String, IntSize>() }
                    val tProg = transAnim.value
                    val invT = 1f - tProg
                    val isZoomTrans = activeTransId.contains("zoom")
                    val isWhipLeft = activeTransId.contains("left")
                    val isWhipRight = activeTransId.contains("right")
                    val isSlideUp = activeTransId.contains("up")
                    val isSlideDown = activeTransId.contains("down")
                    val isWhiteTrans = activeTransId.contains("white") || activeTransId.contains("flash") || activeTransId.contains("leak")
                    val zBase = activeClip?.cropZoom?.coerceIn(1f, 2f) ?: 1f
                    val animScale = zBase * if (isZoomTrans) (1.18f - 0.18f * tProg) else 1f
                    val transShiftX = when {
                        isWhipLeft -> invT * previewStageSize.width * 0.28f
                        isWhipRight -> -invT * previewStageSize.width * 0.28f
                        else -> 0f
                    }
                    val transShiftY = when {
                        isSlideUp -> invT * previewStageSize.height * 0.22f
                        isSlideDown -> -invT * previewStageSize.height * 0.22f
                        else -> 0f
                    }
                    val safePrevPanX = (activeClip?.cropPanX ?: 0f).coerceIn(-0.18f, 0.18f)
                    val safePrevPanY = (activeClip?.cropPanY ?: 0f).coerceIn(-0.18f, 0.18f)
                    val prevMinZoom = 1f + maxOf(kotlin.math.abs(safePrevPanX), kotlin.math.abs(safePrevPanY)) * 2.05f
                    val effAnimScale = maxOf(animScale, prevMinZoom)
                    val cropShiftX = safePrevPanX * previewStageSize.width * effAnimScale
                    val cropShiftY = safePrevPanY * previewStageSize.height * effAnimScale

                    val previewLutFilter = remember(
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
                    Box(modifier = Modifier.fillMaxSize().onSizeChanged { previewStageSize = it }) {
                        // Zero-Black-Flash Underlay with live LUT color grading & recycled-bitmap guard
                        activeClip?.thumbnail?.takeIf { !it.isRecycled }?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = previewLutFilter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = effAnimScale,
                                        scaleY = effAnimScale,
                                        translationX = cropShiftX + transShiftX,
                                        translationY = cropShiftY + transShiftY
                                    )
                            )
                        }
                        AndroidView(
                            factory = { ctx ->
                                // TextureView PlayerView: supports GPU graphicsLayer + Android 12+ RenderEffect live LUT!
                                (android.view.LayoutInflater.from(ctx).inflate(com.travelaieditor.nativeapp.R.layout.texture_player_view, null) as PlayerView).apply {
                                    player = videoPlayer
                                    useController = false
                                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                    setKeepContentOnPlayerReset(true)
                                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                }
                            },
                            update = { pv ->
                                if (pv.player !== videoPlayer) pv.player = videoPlayer
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                    val nativeFilter = previewLutFilter?.asAndroidColorFilter()
                                    pv.setRenderEffect(
                                        if (nativeFilter != null) android.graphics.RenderEffect.createColorFilterEffect(nativeFilter) else null
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = effAnimScale,
                                    scaleY = effAnimScale,
                                    translationX = cropShiftX + transShiftX,
                                    translationY = cropShiftY + transShiftY,
                                    alpha = if (activeTransId == "hard_cut") 1f else (0.15f + 0.85f * tProg)
                                )
                        )
                        if (isWhiteTrans && tProg < 0.95f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.White.copy(alpha = invT * 0.7f))
                            )
                        }

                        val mainFontFam = remember(doc.mainFontId) {
                            FontFamily(TextOverlayRenderer.resolveTypeface(context, doc.mainFontId, true))
                        }
                        if (doc.subtitleMode != SubtitleMode.OFF && doc.openingTitle.isNotBlank()) {
                            Text(
                                text = doc.openingTitle,
                                color = Color.White,
                                fontFamily = mainFontFam,
                                fontWeight = FontWeight.Bold,
                                fontSize = (16f * doc.subtitleScale).sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 24.dp, start = 14.dp, end = 14.dp)
                            )
                        }

                        // Live Timed & Animated Reels Overlays at their EXACT dragged (posXPct, posYPct) coordinates!
                        val totalFilmSec = doc.totalPlaySec.coerceAtLeast(1f)
                        doc.overlays.filter { it.enabled && it.text.isNotBlank() }.forEach { ov ->
                            val startS = ov.startSec.coerceAtLeast(0f)
                            val endS = if (ov.durationSec > 0.05f) startS + ov.durationSec else totalFilmSec + 2f
                            if (globalPlaySec < startS || globalPlaySec > endS) return@forEach

                            val transDur = kotlin.math.min(0.55f, ((endS - startS) * 0.30f).coerceAtLeast(0.15f))
                            val inP = if (ov.transitionStyle == "none") 1f else ((globalPlaySec - startS) / transDur).coerceIn(0f, 1f)
                            val outP = if (ov.transitionStyle == "none" || ov.durationSec <= 0.05f) 1f else ((endS - globalPlaySec) / transDur).coerceIn(0f, 1f)
                            val easeIn = 1f - (1f - inP) * (1f - inP) * (1f - inP)
                            val easeOut = 1f - (1f - outP) * (1f - outP)

                            var ovAlpha = (easeIn * easeOut).coerceIn(0f, 1f)
                            var ovDx = 0f
                            var ovDy = 0f
                            var ovScale = 1f
                            var visText = ov.text
                            when (ov.transitionStyle) {
                                "none" -> ovAlpha = 1f
                                "slide_up" -> ovDy = (1f - easeIn) * 34f - (1f - easeOut) * 18f
                                "slide_left" -> ovDx = (1f - easeIn) * 52f - (1f - easeOut) * 28f
                                "zoom_in" -> ovScale = 0.78f + 0.22f * easeIn
                                "typewriter" -> {
                                    val typeDur = kotlin.math.min(1.2f, (endS - startS) * 0.45f).coerceAtLeast(0.3f)
                                    val tp = ((globalPlaySec - startS) / typeDur).coerceIn(0f, 1f)
                                    val cnt = kotlin.math.max(1, (ov.text.length * tp).toInt().coerceAtMost(ov.text.length))
                                    visText = ov.text.substring(0, cnt)
                                    ovAlpha = easeOut
                                }
                            }

                            val ovFontFam = remember(ov.fontId, ov.bold) {
                                FontFamily(TextOverlayRenderer.resolveTypeface(context, ov.fontId, ov.bold))
                            }
                            val boxSz = overlayBoxSizes[ov.id] ?: IntSize(120, 36)
                            val pxX = (previewStageSize.width * (ov.posXPct / 100f)).roundToInt()
                            val pxY = (previewStageSize.height * (ov.posYPct / 100f)).roundToInt()
                            Text(
                                text = visText,
                                color = Color(ov.colorHex),
                                fontFamily = ovFontFam,
                                fontSize = (15f * (ov.fontSizePct / 100f)).coerceIn(10f, 26f).sp,
                                fontWeight = if (ov.bold) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .offset { IntOffset(pxX - boxSz.width / 2, pxY - boxSz.height / 2) }
                                    .graphicsLayer(
                                        alpha = ovAlpha,
                                        translationX = ovDx,
                                        translationY = ovDy,
                                        scaleX = ovScale,
                                        scaleY = ovScale
                                    )
                                    .onSizeChanged { overlayBoxSizes[ov.id] = it }
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when (ov.bgStyle) {
                                            "pill_dark" -> Color(0x99000000)
                                            "pill_light" -> Color(0xCCFFFFFF)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }

                        // Active clip subtitle if present (honors SubtitleMode.FULL & subtitlePosYPct!)
                        val curSub = doc.clips.getOrNull(currentIdx)?.subtitleText.orEmpty()
                        if (doc.subtitleMode == SubtitleMode.FULL && curSub.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = ((100f - doc.subtitlePosYPct).coerceIn(8f, 45f) * 2.2f).dp, start = 12.dp, end = 12.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xAA000000))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(curSub, color = Color.White, fontFamily = mainFontFam, fontSize = (13f * doc.subtitleScale).sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }

            // Full-Film Interactive Scrubber Seekbar (jump anywhere in 1m..20m films!)
            val totalDurPreview = doc.totalPlaySec.coerceAtLeast(1f)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val curM = globalPlaySec.toInt() / 60
                    val curS = globalPlaySec.toInt() % 60
                    val totM = totalDurPreview.toInt() / 60
                    val totS = totalDurPreview.toInt() % 60
                    Text("%d:%02d".format(curM, curS), fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                    Text("%d:%02d".format(totM, totS), fontSize = 11.sp, color = MutedText)
                }
                Slider(
                    value = globalPlaySec.coerceIn(0f, totalDurPreview),
                    onValueChange = { targetT ->
                        isScrubbing = true
                        globalPlaySec = targetT
                    },
                    onValueChangeFinished = {
                        val targetT = globalPlaySec
                        var targetClipIdx = doc.clips.lastIndex.coerceAtLeast(0)
                        var localSec = 0f
                        for (i in doc.clips.indices) {
                            val st = clipStartOffsets.getOrElse(i) { 0f }
                            val en = st + doc.clips[i].playDurationSec
                            if (targetT <= en || i == doc.clips.lastIndex) {
                                targetClipIdx = i
                                localSec = (targetT - st).coerceAtLeast(0f) * doc.clips[i].speed.coerceAtLeast(0.5f)
                                break
                            }
                        }
                        currentIdx = targetClipIdx
                        videoPlayer.seekTo(targetClipIdx, (localSec * 1000f).toLong())
                        val tc = doc.clips.getOrNull(targetClipIdx)
                        videoPlayer.setPlaybackSpeed(tc?.speed ?: 1.0f)
                        videoPlayer.volume = previewVolFor(tc)
                        if (doc.musicPlan.segments.isNotEmpty()) {
                            var rem = targetT
                            var sIdx = 0
                            for (k in doc.musicPlan.segments.indices) {
                                val sp = doc.musicPlan.segments[k].playDurationSec
                                if (rem <= sp || k == doc.musicPlan.segments.lastIndex) {
                                    sIdx = k
                                    break
                                }
                                rem -= sp
                            }
                            musicPlayer?.seekTo(sIdx, (rem.coerceAtLeast(0f) * 1000f).toLong())
                        } else if (doc.musicPlan.musicItem != null) {
                            val mDur = doc.musicPlan.musicItem.durationSec.coerceAtLeast(1f)
                            val mPos = (doc.musicPlan.startOffsetSec + targetT) % mDur
                            musicPlayer?.seekTo((mPos * 1000f).toLong())
                        }
                        isScrubbing = false
                    },
                    valueRange = 0f..totalDurPreview,
                    colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioPill(
                    label = "⏮ 從頭播放",
                    selected = false,
                    onClick = {
                        currentIdx = 0
                        globalPlaySec = 0f
                        videoPlayer.seekTo(0, 0L)
                        val c0 = doc.clips.firstOrNull()
                        videoPlayer.setPlaybackSpeed(c0?.speed ?: 1.0f)
                        videoPlayer.volume = previewVolFor(c0)
                        if (doc.musicPlan.segments.isNotEmpty()) {
                            musicPlayer?.seekTo(0, 0L)
                        } else {
                            musicPlayer?.seekTo((doc.musicPlan.startOffsetSec * 1000f).toLong().coerceAtLeast(0L))
                        }
                        videoPlayer.playWhenReady = true
                        musicPlayer?.playWhenReady = true
                        isPlaying = true
                    },
                    modifier = Modifier.weight(1f)
                )
                StudioGradientButton(
                    text = if (isPlaying) "⏸ 暫停" else "▶ 繼續播放",
                    onClick = {
                        isPlaying = !isPlaying
                        videoPlayer.playWhenReady = isPlaying
                        musicPlayer?.playWhenReady = isPlaying
                    },
                    modifier = Modifier.weight(1f),
                    isTeal = true
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickOverlayEditBottomSheet(
    overlay: com.travelaieditor.nativeapp.model.TextOverlayLayer,
    maxFilmSec: Float = 600f,
    onUpdate: (com.travelaieditor.nativeapp.model.TextOverlayLayer) -> Unit,
    onDelete: () -> Unit,
    onOpenLargeCanvas: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var fontCat by remember { mutableStateOf("手寫文青") }
    val fontCats = listOf("全部", "手寫文青", "明體宋體", "黑體圓體", "書法風格", "歐美英標")
    val visibleFonts = remember(fontCat) {
        if (fontCat == "全部") StudioCatalogs.FONTS else StudioCatalogs.FONTS.filter { it.category == fontCat }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardBottom,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("✨ 快速編輯文字軌圖層", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(label = "🎨 畫布拖曳", selected = true, onClick = onOpenLargeCanvas, accentColor = TealAccent)
                    StudioPill(label = "🗑️ 刪除", selected = false, onClick = onDelete, accentColor = DangerRed)
                }
            }

            OutlinedTextField(
                value = overlay.text,
                onValueChange = { onUpdate(overlay.copy(text = it)) },
                label = { Text("字卡文字內容（支援換行）", fontSize = 12.sp) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Text("快速對齊位置（目前 X:${overlay.posXPct.toInt()}% / Y:${overlay.posYPct.toInt()}%）", fontSize = 11.sp, color = MutedText)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("↖ 左上", 22f, 20f),
                    Triple("⬆ 頂中", 50f, 18f),
                    Triple("🎯 正中", 50f, 50f),
                    Triple("⬇ 下方", 50f, 78f),
                    Triple("↘ 右下", 78f, 80f)
                ).forEach { (lbl, px, py) ->
                    StudioPill(
                        label = lbl,
                        selected = kotlin.math.abs(overlay.posXPct - px) < 6f && kotlin.math.abs(overlay.posYPct - py) < 6f,
                        onClick = { onUpdate(overlay.copy(posXPct = px, posYPct = py)) },
                        accentColor = BlueAccent
                    )
                }
            }

            Text("字體大小：${overlay.fontSizePct.toInt()}%", fontSize = 11.sp, color = MutedText)
            Slider(
                value = overlay.fontSizePct.coerceIn(50f, 220f),
                onValueChange = { onUpdate(overlay.copy(fontSizePct = it)) },
                valueRange = 50f..220f,
                colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
            )

            Text("專屬字體庫（${StudioCatalogs.FONTS.size} 款）", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                fontCats.forEach { cat ->
                    StudioPill(label = cat, selected = fontCat == cat, onClick = { fontCat = cat }, accentColor = TealAccent)
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                visibleFonts.forEach { f ->
                    StudioPill(
                        label = f.name,
                        selected = overlay.fontId == f.id,
                        onClick = { onUpdate(overlay.copy(fontId = f.id)) },
                        accentColor = BlueAccent
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("文字色", fontSize = 11.sp, color = MutedText)
                listOf(
                    0xFFFFFFFF, 0xFFF5D08A, 0xFFFFE4E6, 0xFF2DD4BF, 0xFF60A5FA, 0xFFFFB4A2, 0xFF111827
                ).forEach { hex ->
                    val isCol = overlay.colorHex == hex
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .border(if (isCol) 2.5.dp else 1.dp, if (isCol) TealAccent else BorderStrong, CircleShape)
                            .clickable { onUpdate(overlay.copy(colorHex = hex)) }
                    )
                }
            }

            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("shadow" to "柔影", "pill_dark" to "黑膠囊", "pill_light" to "白膠囊", "outline" to "黑描邊", "none" to "無底").forEach { (id, lbl) ->
                    StudioPill(label = lbl, selected = overlay.bgStyle == id, onClick = { onUpdate(overlay.copy(bgStyle = id)) })
                }
                StudioPill(
                    label = if (overlay.bold) "B 粗體" else "細體",
                    selected = overlay.bold,
                    onClick = { val nextBold = !overlay.bold; onUpdate(overlay.copy(bold = nextBold, fontWeight = if (nextBold) 700 else 400)) },
                    accentColor = TealAccent
                )
            }

            // Duration & Entrance/Exit Transition Controls
            val durStr = if (overlay.durationSec <= 0.05f) "全片常駐" else "持續 ${"%.1f".format(overlay.durationSec)}s"
            val safeMaxSec = max(15f, maxFilmSec)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("出現秒數：${"%.1f".format(overlay.startSec)}s", fontSize = 11.sp, color = MutedText)
                    Slider(
                        value = overlay.startSec.coerceIn(0f, safeMaxSec),
                        onValueChange = { v -> onUpdate(overlay.copy(startSec = (v * 2f).roundToInt() / 2f)) },
                        valueRange = 0f..safeMaxSec,
                        colors = SliderDefaults.colors(thumbColor = BlueAccent, activeTrackColor = BlueAccent)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("持續時間：$durStr", fontSize = 11.sp, color = TealAccent, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = overlay.durationSec.coerceIn(0f, 15f),
                        onValueChange = { v ->
                            val snapped = if (v < 0.4f) 0f else (v * 2f).roundToInt() / 2f
                            onUpdate(overlay.copy(durationSec = snapped))
                        },
                        valueRange = 0f..15f,
                        colors = SliderDefaults.colors(thumbColor = TealAccent, activeTrackColor = TealAccent)
                    )
                }
            }
            Text("✨ 字卡轉場動畫", fontSize = 11.sp, color = AmberAccent, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioCatalogs.TEXT_TRANSITIONS.forEach { (id, lbl) ->
                    StudioPill(
                        label = lbl,
                        selected = overlay.transitionStyle == id,
                        onClick = { onUpdate(overlay.copy(transitionStyle = id)) },
                        accentColor = AmberAccent
                    )
                }
            }
        }
    }
}


/**
 * v23.1 Hidden Director Field Guide Sheet (剪輯台隱藏式實戰說明書 + 3 組一鍵黃金配方).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectorFieldGuideSheet(
    onApplySignature: () -> Unit,
    onApplyReels: () -> Unit,
    onApplyHealing: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF101015),
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("📖 剪輯台實戰說明書（黃金搭配手冊）", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TealAccent)
            Text("忘記哪顆按鈕幹嘛用？直接看這裡或點下方一鍵套用你的招牌組合。", fontSize = 11.5.sp, color = MutedText)

            // 1. One-Tap Golden Recipes
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg)
                    .border(0.6.dp, BorderCol, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("🏆 3 組黃金搭配配方（點一下直接套用）", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AmberAccent)
                StudioGradientButton(
                    text = "🎌 套用「招牌日本旅拍」（嚴格順敘・硬切・頓點大小聲）",
                    onClick = { onApplySignature(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    isTeal = true
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(
                        label = "🔥 30s 高燃 Reels",
                        selected = false,
                        onClick = { onApplyReels(); onDismiss() },
                        accentColor = AmberAccent,
                        modifier = Modifier.weight(1f)
                    )
                    StudioPill(
                        label = "🌙 90s 療癒電影",
                        selected = false,
                        onClick = { onApplyHealing(); onDismiss() },
                        accentColor = BlueAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 2. Plain-Language Button Glossary
            val glossary = listOf(
                "⏱️ 快速目標片長" to "直接設定 30s / 60s / 90s / 2分；90s 會自動開啟長片三幕呼吸，不硬湊重複鏡。",
                "🎵 音樂節奏密度" to "決定幾拍切一鏡：慢(8拍)適合療癒大景、中(4拍)最耐看、快(2拍)適合 Reels 連擊。",
                "🥁 聽歌卡點模式" to "「柔和順流」長呼吸；「真實鼓點」貼合節奏；「頓點大小聲」專抓突然收靜與爆發點（最推）。",
                "🎛️ Auto-Remix / 20ms" to "Auto-Remix 自動把長歌接成前奏→副歌→尾奏；20ms 重算可對齊最精準鼓點。",
                "📖 敘事模式（0/50/100）" to "嚴格順敘＝100% 照旅遊時間走；智慧順敘＝同日微調；極致高光＝打破時間做 MV。",
                "✂️ 轉場與視覺開關" to "純粹硬切最俐落；跨鏡對色拉齊日夜色溫；J-Cut 讓笑聲／環境音提早 0.3s 進場；前3秒護盾鎖死最炸開場。",
                "🏅 SABCTX 六級意義" to "👑S極好＝鎖定開場與副歌；🔥A很好＝各站主力；✨B好＝平衡人物天平；👌C尚可＝備案；🚶T過場＝≤1.8s 橋接；⛔X＝自動剔除。",
                "🎲 變奏（3 種靈魂）" to "每次點變奏輪流切換：經典敘事靈魂 → 節奏高燃靈魂 → 電影餘韻靈魂，直接吃快取免重算。"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg)
                    .border(0.6.dp, BorderCol, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("🎛️ 剪輯台功能白話速查", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                glossary.forEach { (title, desc) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                        Text(desc, fontSize = 11.sp, color = MutedText)
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
