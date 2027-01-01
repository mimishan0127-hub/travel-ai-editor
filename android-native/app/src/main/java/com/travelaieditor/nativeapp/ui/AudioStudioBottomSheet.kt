package com.travelaieditor.nativeapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.core.content.ContextCompat
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine
import com.travelaieditor.nativeapp.engine.MediaAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v11.0 Standalone Audio Studio Sheet:
 * Batch-import up to 10 songs -> AI BPM/Energy DJ Sort -> Trim & Crossfade -> Export genuine .mp3!
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioStudioBottomSheet(
    onDismiss: () -> Unit,
    onApplyMergedMp3ToProject: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showMusicPicker by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<List<AudioMixerStudioEngine.MixTrackClip>>(emptyList()) }
    var perTrackSec by remember { mutableStateOf(22f) }
    var crossfadeSec by remember { mutableStateOf(1.5f) }
    var outputName by remember { mutableStateOf("TravelAI_串燒配樂") }
    var statusMsg by remember { mutableStateOf("") }
    var busyProgress by remember { mutableStateOf(-1f) }
    var exportedUri by remember { mutableStateOf<Uri?>(null) }
    var exportedInfo by remember { mutableStateOf("") }

    fun handlePickedAudioUris(uris: List<Uri>) {
        val picked = uris.take(10)
        if (picked.isEmpty()) return
        scope.launch {
            busyProgress = 0.05f
            val analyzed = mutableListOf<com.travelaieditor.nativeapp.model.MusicItem>()
            picked.forEachIndexed { idx, uri ->
                statusMsg = "AI 分析第 ${idx + 1}/${picked.size} 首節拍與能量..."
                busyProgress = (idx + 1).toFloat() / (picked.size + 1)
                val item = withContext(Dispatchers.Default) {
                    runCatching { MediaAnalyzer.analyzeMusic(context, uri) }.getOrNull()
                }
                if (item != null) analyzed.add(item)
            }
            tracks = AudioMixerStudioEngine.autoArrangeMedley(analyzed, perTrackSec)
            busyProgress = -1f
            statusMsg = "✨ 已完成 ${tracks.size} 首 AI 能量排序與副歌截取"
        }
    }

    val systemAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        handlePickedAudioUris(uris)
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showMusicPicker = true
        else systemAudioPicker.launch(arrayOf("audio/*"))
    }

    fun launchAudioImport() {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
            showMusicPicker = true
        } else {
            audioPermLauncher.launch(perm)
        }
    }

    if (showMusicPicker) {
        NativeMusicLibraryDialog(
            onConfirm = { uri ->
                showMusicPicker = false
                handlePickedAudioUris(listOf(uri))
            },
            onFallbackSystemPicker = {
                showMusicPicker = false
                systemAudioPicker.launch(arrayOf("audio/*"))
            },
            onDismiss = { showMusicPicker = false },
            maxSelect = 10,
            onConfirmMulti = { uris ->
                showMusicPicker = false
                handlePickedAudioUris(uris)
            }
        )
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
                .heightIn(max = 660.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🎧 獨立音訊工坊（10首 AI 串燒 MP3）", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TealAccent)
                Button(
                    onClick = { launchAudioImport() },
                    colors = ButtonDefaults.buttonColors(containerColor = BlueAccent, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("+ 匯入最多10首", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (busyProgress >= 0f) {
                LinearProgressIndicator(
                    progress = busyProgress.coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    color = TealAccent,
                    trackColor = BorderCol
                )
            }
            if (statusMsg.isNotBlank()) {
                Text(statusMsg, fontSize = 11.sp, color = AmberAccent)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("每首擷取 ${perTrackSec.toInt()}s", fontSize = 11.sp, color = MutedText)
                    Slider(
                        value = perTrackSec,
                        onValueChange = { perTrackSec = it },
                        valueRange = 10f..45f,
                        onValueChangeFinished = {
                            if (tracks.isNotEmpty()) {
                                tracks = tracks.map { t ->
                                    val dur = t.musicItem.durationSec.coerceAtLeast(1f)
                                    val span = perTrackSec.coerceIn(minOf(5f, dur), dur)
                                    val newEnd = (t.startSec + span).coerceAtMost(dur)
                                    val newStart = (newEnd - span).coerceAtLeast(0f)
                                    t.copy(startSec = newStart, endSec = newEnd)
                                }
                                exportedUri = null
                                exportedInfo = ""
                            }
                        }
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("無縫淡接 ${"%.1f".format(crossfadeSec)}s", fontSize = 11.sp, color = MutedText)
                    Slider(
                        value = crossfadeSec,
                        onValueChange = { crossfadeSec = it },
                        valueRange = 0.5f..3.5f
                    )
                }
            }

            if (tracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E1525))
                        .border(1.dp, BorderCol, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("點右上角「+ 匯入最多10首」自動分析 BPM 並智慧排序串燒", fontSize = 12.sp, color = MutedText)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { idx, tr ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0F172A))
                                .border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("#${idx + 1}", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealAccent)
                            Column(Modifier.weight(1f)) {
                                Text(tr.musicItem.displayName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${tr.roleTag} · ${tr.musicItem.bpm.toInt()} BPM · ${"%.1f".format(tr.startSec)}s → ${"%.1f".format(tr.endSec)}s",
                                    fontSize = 10.sp,
                                    color = MutedText
                                )
                            }
                            if (idx > 0) {
                                TextButton(
                                    onClick = {
                                        val m = tracks.toMutableList()
                                        val tmp = m[idx - 1]; m[idx - 1] = m[idx]; m[idx] = tmp
                                        tracks = m
                                    },
                                    contentPadding = PaddingValues(4.dp)
                                ) { Text("↑", fontSize = 13.sp) }
                            }
                            TextButton(
                                onClick = { tracks = tracks.filterNot { it.id == tr.id } },
                                contentPadding = PaddingValues(4.dp)
                            ) { Text("✕", fontSize = 12.sp, color = DangerRed) }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = outputName,
                onValueChange = { outputName = it },
                label = { Text("輸出 MP3 檔名", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (tracks.isEmpty() || busyProgress >= 0f) return@Button
                        scope.launch {
                            busyProgress = 0.05f
                            val res = AudioMixerStudioEngine.mergeAndExportMp3(
                                context = context,
                                tracks = tracks,
                                crossfadeSec = crossfadeSec,
                                outputTitle = outputName,
                                onProgress = { p, msg ->
                                    busyProgress = p
                                    statusMsg = msg
                                }
                            )
                            busyProgress = -1f
                            if (res.success && res.outputUri != null) {
                                exportedUri = res.outputUri
                                exportedInfo = "✅ 已存至 Music/TravelAIStudio/${res.displayName}（${"%.1f".format(res.totalDurationSec)}s · ${res.sizeKb} KB）"
                                statusMsg = exportedInfo
                            } else {
                                statusMsg = "⚠️ ${res.error}"
                            }
                        }
                    },
                    enabled = tracks.isNotEmpty() && busyProgress < 0f,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = TealAccent, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("💿 合併並輸出標準 MP3", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                if (exportedUri != null) {
                    Button(
                        onClick = {
                            exportedUri?.let { onApplyMergedMp3ToProject(it) }
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("套用配樂", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
