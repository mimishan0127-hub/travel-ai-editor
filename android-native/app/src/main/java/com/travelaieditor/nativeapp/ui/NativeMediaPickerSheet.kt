package com.travelaieditor.nativeapp.ui

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DeviceVideoEntry(
    val id: Long,
    val uri: Uri,
    val name: String,
    val bucket: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long
)

data class DeviceAudioEntry(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val folder: String,
    val durationMs: Long
)

private suspend fun queryDeviceVideos(context: Context): List<DeviceVideoEntry> = withContext(Dispatchers.IO) {
    val out = mutableListOf<DeviceVideoEntry>()
    val cols = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.WIDTH,
        MediaStore.Video.Media.HEIGHT,
        MediaStore.Video.Media.DATE_ADDED
    )
    try {
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            cols,
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val iBucket = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val iDur = c.getColumnIndex(MediaStore.Video.Media.DURATION)
            val iW = c.getColumnIndex(MediaStore.Video.Media.WIDTH)
            val iH = c.getColumnIndex(MediaStore.Video.Media.HEIGHT)
            val iDate = c.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
            while (c.moveToNext() && out.size < 600) {
                val id = c.getLong(iId)
                val dur = if (iDur >= 0) c.getLong(iDur) else 0L
                if (dur < 800L) continue
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                out.add(
                    DeviceVideoEntry(
                        id = id,
                        uri = uri,
                        name = c.getString(iName) ?: "video.mp4",
                        bucket = (if (iBucket >= 0) c.getString(iBucket) else null) ?: "未分類",
                        durationMs = dur,
                        width = if (iW >= 0) c.getInt(iW) else 0,
                        height = if (iH >= 0) c.getInt(iH) else 0,
                        dateAddedSec = if (iDate >= 0) c.getLong(iDate) else 0L
                    )
                )
            }
        }
    } catch (_: Exception) {}
    out
}

private suspend fun queryDeviceAudios(context: Context): List<DeviceAudioEntry> = withContext(Dispatchers.IO) {
    val out = mutableListOf<DeviceAudioEntry>()
    val cols = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATA
    )
    try {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            cols,
            "${MediaStore.Audio.Media.DURATION} >= ?",
            arrayOf("5000"),
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val iDur = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            while (c.moveToNext() && out.size < 500) {
                val id = c.getLong(iId)
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                val path = if (iData >= 0) c.getString(iData) ?: "" else ""
                val folder = path.substringBeforeLast("/", "").substringAfterLast("/", "本機音樂").ifBlank { "本機音樂" }
                val artistRaw = if (iArtist >= 0) c.getString(iArtist) ?: "" else ""
                val artist = if (artistRaw == "<unknown>" || artistRaw.isBlank()) "未知歌手" else artistRaw
                out.add(
                    DeviceAudioEntry(
                        id = id,
                        uri = uri,
                        title = (if (iTitle >= 0) c.getString(iTitle) else null) ?: "music.mp3",
                        artist = artist,
                        folder = folder,
                        durationMs = if (iDur >= 0) c.getLong(iDur) else 0L
                    )
                )
            }
        }
    } catch (_: Exception) {}
    out
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/**
 * v8.0 Native On-Device Video Gallery Picker (MediaStore):
 * Works across ALL Android brands (OPPO, Samsung, Pixel, Xiaomi, vivo) — zero Google Photos hijack!
 * Groups videos by the exact album folders on the user's phone with multi-select & system fallback.
 */
@Composable
fun NativeVideoGalleryDialog(
    title: String = "📱 手機本機圖片庫（依相簿資料夾）",
    singleSelect: Boolean = false,
    onConfirm: (List<Uri>) -> Unit,
    onFallbackSystemPicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var videos by remember { mutableStateOf<List<DeviceVideoEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var activeBucket by remember { mutableStateOf("全部") }
    val selectedUris = remember { mutableStateListOf<Uri>() }
    val thumbCache = remember { mutableStateMapOf<Long, Bitmap?>() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            thumbCache.values.forEach { b -> if (b != null && !b.isRecycled) runCatching { b.recycle() } }
            thumbCache.clear()
        }
    }

    DisposableEffect(Unit) {
        onDispose { thumbCache.clear() }
    }

    LaunchedEffect(Unit) {
        videos = queryDeviceVideos(ctx)
        loading = false
    }

    val buckets = remember(videos) {
        val counts = videos.groupingBy { it.bucket }.eachCount().entries.sortedByDescending { it.value }
        listOf("全部" to videos.size) + counts.map { it.key to it.value }
    }
    val filtered = remember(videos, activeBucket) {
        if (activeBucket == "全部") videos else videos.filter { it.bucket == activeBucket }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(18.dp))
                .background(BgDeep)
                .border(1.dp, BorderCol, RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(label = "📂 系統相簿", selected = false, onClick = { onDismiss(); onFallbackSystemPicker() }, accentColor = AmberAccent)
                    StudioPill(label = "✕", selected = false, onClick = onDismiss)
                }
            }

            // Album folder tabs (Camera, Travel, LINE, Downloads, etc.)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                buckets.forEach { (bName, cnt) ->
                    StudioPill(
                        label = "$bName ($cnt)",
                        selected = activeBucket == bName,
                        onClick = { activeBucket = bName },
                        accentColor = TealAccent
                    )
                }
            }

            if (!singleSelect && filtered.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(
                        label = "📅 勾選近3天",
                        selected = false,
                        onClick = {
                            val cutoff = System.currentTimeMillis() / 1000L - 3 * 86400L
                            filtered.filter { it.dateAddedSec >= cutoff }.forEach { v ->
                                if (v.uri !in selectedUris) selectedUris.add(v.uri)
                            }
                        },
                        accentColor = TealAccent
                    )
                    if (selectedUris.isNotEmpty()) {
                        StudioPill(label = "清除已選 (${selectedUris.size})", selected = false, onClick = { selectedUris.clear() })
                    }
                }
            }

            if (loading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("正在讀取手機本機圖片庫...", fontSize = 13.sp, color = MutedText)
                }
            } else if (filtered.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("此相簿尚無影片，或尚未授權讀取手機影片權限", fontSize = 12.sp, color = MutedText)
                        StudioPill(label = "📂 改用系統相簿挑選", selected = true, onClick = { onDismiss(); onFallbackSystemPicker() }, accentColor = TealAccent)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filtered, key = { it.id }) { v ->
                        val selIdx = selectedUris.indexOf(v.uri)
                        val isSel = selIdx >= 0
                        LaunchedEffect(v.id) {
                            if (!thumbCache.containsKey(v.id)) {
                                thumbCache[v.id] = withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                            ctx.contentResolver.loadThumbnail(v.uri, Size(240, 240), null)
                                        } else null
                                    }.getOrNull()
                                }
                            }
                        }
                        val bmp = thumbCache[v.id]
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black)
                                .border(if (isSel) 2.5.dp else 1.dp, if (isSel) TealAccent else BorderCol, RoundedCornerShape(10.dp))
                                .clickable {
                                    if (singleSelect) {
                                        onConfirm(listOf(v.uri))
                                        onDismiss()
                                    } else {
                                        if (isSel) selectedUris.remove(v.uri) else selectedUris.add(v.uri)
                                    }
                                }
                        ) {
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = v.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            if (v.width >= 3800 || v.height >= 3800) {
                                Box(
                                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp)).background(Color(0xCC090B10)).padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text("4K", fontSize = 9.sp, color = AmberAccent, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (isSel) {
                                Box(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp)
                                        .clip(CircleShape).background(TealAccent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("${selIdx + 1}", fontSize = 11.sp, color = Color(0xFF041418), fontWeight = FontWeight.ExtraBold)
                                }
                            }
                            Box(
                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp)).background(Color(0xCC090B10)).padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(formatMs(v.durationMs), fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (!singleSelect) {
                StudioGradientButton(
                    text = if (selectedUris.isEmpty()) "請點選要匯入的影片" else "✓ 確認匯入 ${selectedUris.size} 支影片",
                    onClick = {
                        if (selectedUris.isNotEmpty()) {
                            onConfirm(selectedUris.toList())
                            onDismiss()
                        }
                    },
                    isTeal = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * v8.0 Native On-Device Music Library Picker with Live 1-Tap Audio Audition (MediaStore):
 * Lists ALL local music files on the phone (grouped by folder + searchable) and lets the user
 * preview/listen right inside the picker before choosing!
 */
@Composable
fun NativeMusicLibraryDialog(
    onConfirm: (Uri) -> Unit,
    onFallbackSystemPicker: () -> Unit,
    onDismiss: () -> Unit,
    maxSelect: Int = 1,
    onConfirmMulti: ((List<Uri>) -> Unit)? = null
) {
    val ctx = LocalContext.current
    var tracks by remember { mutableStateOf<List<DeviceAudioEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var activeFolder by remember { mutableStateOf("全部音樂") }
    var playingId by remember { mutableStateOf(-1L) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    val selectedUris = remember { mutableStateListOf<Uri>() }
    val isMulti = maxSelect > 1 && onConfirmMulti != null

    DisposableEffect(Unit) {
        onDispose {
            runCatching { mediaPlayer?.stop() }; runCatching { mediaPlayer?.release() }
            mediaPlayer = null
        }
    }

    LaunchedEffect(Unit) {
        tracks = queryDeviceAudios(ctx)
        loading = false
    }

    val folders = remember(tracks) {
        val counts = tracks.groupingBy { it.folder }.eachCount().entries.sortedByDescending { it.value }
        listOf("全部音樂" to tracks.size) + counts.map { it.key to it.value }
    }
    val filtered = remember(tracks, activeFolder, query) {
        val q = query.trim().lowercase()
        tracks.filter { tr ->
            (activeFolder == "全部音樂" || tr.folder == activeFolder) &&
                (q.isBlank() || tr.title.lowercase().contains(q) || tr.artist.lowercase().contains(q))
        }
    }

    fun toggleAudition(entry: DeviceAudioEntry) {
        if (playingId == entry.id) {
            runCatching { mediaPlayer?.stop() }; runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            playingId = -1L
            return
        }
        runCatching { mediaPlayer?.stop() }; runCatching { mediaPlayer?.release() }
        mediaPlayer = runCatching {
            MediaPlayer().apply {
                setDataSource(ctx, entry.uri)
                setOnPreparedListener { it.start() }
                setOnCompletionListener { playingId = -1L }
                prepareAsync()
            }
        }.getOrNull()
        playingId = if (mediaPlayer != null) entry.id else -1L
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(18.dp))
                .background(BgDeep)
                .border(1.dp, BorderCol, RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("🎵 手機本機音樂庫（可點擊試聽）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioPill(label = "📂 檔案管理", selected = false, onClick = { onDismiss(); onFallbackSystemPicker() }, accentColor = AmberAccent)
                    StudioPill(label = "✕", selected = false, onClick = onDismiss)
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("搜尋歌名或歌手...", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                folders.forEach { (fName, cnt) ->
                    StudioPill(
                        label = "$fName ($cnt)",
                        selected = activeFolder == fName,
                        onClick = { activeFolder = fName },
                        accentColor = TealAccent
                    )
                }
            }

            if (loading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("正在掃描手機本機音樂庫...", fontSize = 13.sp, color = MutedText)
                }
            } else if (filtered.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("找不到本機音樂，請確認已授權音樂讀取權限", fontSize = 12.sp, color = MutedText)
                        StudioPill(label = "📂 改用系統檔案挑選", selected = true, onClick = { onDismiss(); onFallbackSystemPicker() }, accentColor = TealAccent)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.id }) { tr ->
                        val isPlaying = playingId == tr.id
                        val selIdx = selectedUris.indexOf(tr.uri)
                        val isSel = selIdx >= 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) Color(0xFF14303D) else if (isPlaying) Color(0xFF102A33) else CardBottom)
                                .border(1.dp, if (isSel || isPlaying) TealAccent else BorderCol, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioPill(
                                label = if (isPlaying) "⏹" else "▶",
                                selected = isPlaying,
                                onClick = { toggleAudition(tr) },
                                accentColor = AmberAccent
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tr.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${tr.artist} · ${formatMs(tr.durationMs)} · 📁${tr.folder}", fontSize = 10.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (isMulti) {
                                StudioPill(
                                    label = if (isSel) "✓ #${selIdx + 1}" else "＋選",
                                    selected = isSel,
                                    onClick = {
                                        if (isSel) selectedUris.remove(tr.uri)
                                        else if (selectedUris.size < maxSelect) selectedUris.add(tr.uri)
                                    },
                                    accentColor = if (isSel) TealAccent else BlueAccent
                                )
                            } else {
                                StudioPill(
                                    label = "選用",
                                    selected = true,
                                    onClick = {
                                        runCatching { mediaPlayer?.stop() }; runCatching { mediaPlayer?.release() }
                                        mediaPlayer = null
                                        onConfirm(tr.uri)
                                        onDismiss()
                                    },
                                    accentColor = TealAccent
                                )
                            }
                        }
                    }
                }
                if (isMulti) {
                    StudioGradientButton(
                        text = if (selectedUris.isEmpty()) "請點選最多 $maxSelect 首配樂" else "✓ 確認匯入 ${selectedUris.size} 首並 AI 排序",
                        onClick = {
                            if (selectedUris.isNotEmpty()) {
                                runCatching { mediaPlayer?.stop() }; runCatching { mediaPlayer?.release() }
                                mediaPlayer = null
                                onConfirmMulti?.invoke(selectedUris.toList())
                                onDismiss()
                            }
                        },
                        isTeal = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
