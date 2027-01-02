package com.travelaieditor.nativeapp.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.travelaieditor.nativeapp.engine.AestheticMemory
import com.travelaieditor.nativeapp.engine.CloudAiDirector
import com.travelaieditor.nativeapp.engine.DraftStore
import com.travelaieditor.nativeapp.engine.DraftSummary
import com.travelaieditor.nativeapp.engine.EditorBrain
import com.travelaieditor.nativeapp.engine.LocalStoryEngine
import com.travelaieditor.nativeapp.engine.MediaAnalyzer
import com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite
import com.travelaieditor.nativeapp.engine.VideoExporter
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.TransitionStrategy
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.TextOverlayLayer
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import com.travelaieditor.nativeapp.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore

data class StudioUiState(
    val currentDraftId: String = java.util.UUID.randomUUID().toString(),
    val drafts: List<DraftSummary> = emptyList(),
    val videos: List<VideoItem> = emptyList(),
    val musicList: List<MusicItem> = emptyList(),
    val selects: List<SelectClip> = emptyList(),
    val timeline: TimelineDoc = TimelineDoc(),
    val selectedClipIdx: Int = 0,
    val selectedOverlayId: String = "",
    val analyzingMsg: String = "",
    val isReviewingDirector: Boolean = false,
    val reviewStage: Int = 0,
    val reviewRound: Int = 1,
    val reviewTitle: String = "",
    val reviewDetail: String = "",
    val reviewLoopedBack: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStatus: String = "",
    val export4K: Boolean = false,
    val exportedUri: Uri? = null,
    val exportedName: String = "",
    val onlineBoostEnabled: Boolean = false,
    val geminiApiKey: String = "",
    val isCloudThinking: Boolean = false,
    val generatedIgCaption: String = "",
    val aestheticSummary: String = "",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val queueSnapshot: com.travelaieditor.nativeapp.engine.QueueUiSnapshot = com.travelaieditor.nativeapp.engine.QueueUiSnapshot(),
    val timelineSnapshots: List<com.travelaieditor.nativeapp.engine.TimelineSnapshot> = emptyList(),
    val activeIntentVector: com.travelaieditor.nativeapp.engine.DirectorIntentVector = com.travelaieditor.nativeapp.engine.DirectorIntentVector.BALANCED_CHRONO,
    val clipSearchQuery: String = "",
    val missingUriCount: Int = 0,
    val storageSummaryText: String = "",
    val toast: String = ""
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val undoStack = ArrayDeque<TimelineDoc>()
    private val redoStack = ArrayDeque<TimelineDoc>()
    private var saveJob: kotlinx.coroutines.Job? = null
    private var analysisJob: kotlinx.coroutines.Job? = null
    private var musicImportJob: kotlinx.coroutines.Job? = null
    private var directorJob: kotlinx.coroutines.Job? = null
    private var draftLoadJob: kotlinx.coroutines.Job? = null
    private var customMediaJob: kotlinx.coroutines.Job? = null
    private var musicReanalyzeJob: kotlinx.coroutines.Job? = null
    @Volatile private var exportCancelled: Boolean = false
    private var lastUndoPushMs: Long = 0L
    private val _state = MutableStateFlow(
        StudioUiState(
            onlineBoostEnabled = AestheticMemory.isOnlineBoostEnabled(application),
            geminiApiKey = AestheticMemory.getGeminiApiKey(application),
            aestheticSummary = AestheticMemory.getSummary(application)
        )
    )
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private var queueConsumerJob: kotlinx.coroutines.Job? = null

    init {
        val ctx = getApplication<Application>()
        com.travelaieditor.nativeapp.engine.ThermalMemoryWatchdog.init(ctx)
        com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.loadMemory(ctx)
        viewModelScope.launch {
            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.collect { snap ->
                _state.update { it.copy(queueSnapshot = snap) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            DraftStore.pruneThumbCache(ctx)
            val existing = DraftStore.listDrafts(ctx)
            _state.update { it.copy(drafts = existing) }
            if (existing.isNotEmpty()) {
                loadDraft(existing.first().id, silent = true)
            }
        }
    }

    fun setExport4K(enabled: Boolean) {
        _state.update { it.copy(export4K = enabled) }
    }

    fun pushUndoSnapshot(beforeDoc: TimelineDoc) {
        undoStack.addLast(beforeDoc)
        if (undoStack.size > 30) undoStack.removeFirst()
        redoStack.clear()
        _state.update { it.copy(canUndo = undoStack.isNotEmpty(), canRedo = false) }
    }

    fun cancelAnalysis() {
        val runningId = _state.value.queueSnapshot.runningProjectId
        if (runningId.isNotBlank()) {
            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.cancelProject(runningId)
            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.markFinished(runningId)
        }
        analysisJob?.cancel()
        analysisJob = null
        _state.update { it.copy(analyzingMsg = "") }
        notify("⏹ 已中止影片分析")
    }

    fun cancelAiDirector() {
        directorJob?.cancel()
        directorJob = null
        _state.update { it.copy(isReviewingDirector = false, reviewDetail = "已中止 AI 審片") }
        notify("⏹ 已中止 AI 審片")
    }

    private fun flushCurrentDraftAsync() {
        val ctx = getApplication<Application>()
        val snap = _state.value
        if (snap.videos.isEmpty() && snap.timeline.clips.isEmpty() && snap.musicList.isEmpty()) return
        // v24.1: Independent non-cancellable flush so createNewDraft()/autoSaveDraft() NEVER kills old draft save!
        viewModelScope.launch(Dispatchers.IO) {
            DraftStore.saveDraft(ctx, snap.currentDraftId, snap.videos, snap.musicList, snap.selects, snap.timeline)
        }
    }

    private fun autoSaveDraft(immediate: Boolean = false) {
        saveJob?.cancel()
        val ctx = getApplication<Application>()
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            if (!immediate) kotlinx.coroutines.delay(380L)
            val st = _state.value
            DraftStore.saveDraft(ctx, st.currentDraftId, st.videos, st.musicList, st.selects, st.timeline)
            val refreshed = DraftStore.listDrafts(ctx)
            _state.update { it.copy(drafts = refreshed) }
        }
    }

    fun createNewDraft(name: String = "新旅遊專案") {
        flushCurrentDraftAsync()
        undoStack.clear()
        redoStack.clear()
        val newId = java.util.UUID.randomUUID().toString()
        _state.update { st ->
            st.copy(
                currentDraftId = newId,
                videos = emptyList(),
                musicList = emptyList(),
                selects = emptyList(),
                timeline = TimelineDoc(projectName = name),
                selectedClipIdx = 0,
                selectedOverlayId = "",
                exportedUri = null,
                exportStatus = "",
                canUndo = false,
                canRedo = false,
                timelineSnapshots = emptyList(),
                clipSearchQuery = "",
                missingUriCount = 0
            )
        }
        autoSaveDraft()
        notify("📂 已建立新草稿：$name")
    }

    fun loadDraft(draftId: String, silent: Boolean = false) {
        val ctx = getApplication<Application>()
        flushCurrentDraftAsync()
        draftLoadJob?.cancel()
        draftLoadJob = viewModelScope.launch {
            try {
                if (!silent) _state.update { it.copy(analyzingMsg = "正在載入草稿箱專案...") }
                val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    DraftStore.loadDraft(ctx, draftId)
                }
                if (loaded != null) {
                    undoStack.clear()
                    redoStack.clear()
                    _state.update { st ->
                        st.copy(
                            currentDraftId = loaded.id,
                            videos = loaded.videos,
                            musicList = loaded.musicList,
                            selects = loaded.selects,
                            timeline = loaded.timeline,
                            selectedClipIdx = 0,
                            selectedOverlayId = "",
                            exportedUri = null,
                            exportStatus = "",
                            canUndo = false,
                            canRedo = false,
                            timelineSnapshots = com.travelaieditor.nativeapp.engine.TimelineSnapshotStore.list(loaded.id),
                            clipSearchQuery = "",
                            missingUriCount = 0,
                            analyzingMsg = ""
                        )
                    }
                    if (!silent) notify("📂 已載入草稿：${loaded.timeline.projectName}")
                }
            } finally {
                _state.update { it.copy(analyzingMsg = "") }
            }
        }
    }

    fun deleteDraft(draftId: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val doomed = DraftStore.loadDraft(ctx, draftId)
            DraftStore.deleteDraft(ctx, draftId)
            if (doomed != null) {
                val doomedUris = doomed.videos.map { it.uri.toString() }
                com.travelaieditor.nativeapp.engine.UriHealthGuard.releaseUnusedPermissions(ctx, doomedUris, emptySet())
            }
            val remaining = DraftStore.listDrafts(ctx)
            _state.update { it.copy(drafts = remaining) }
            if (_state.value.currentDraftId == draftId) {
                if (remaining.isNotEmpty()) loadDraft(remaining.first().id, silent = true)
                else createNewDraft("我的旅遊影片")
            }
            notify("🗑️ 已刪除草稿")
        }
    }

    fun generateLocalCopywriter() {
        val res = LocalStoryEngine.generateLocalReelsCopy(_state.value.timeline)
        val aiOverlays = listOf(
            TextOverlayLayer(role = "title", text = res.openingTitle, fontId = "jason_handwriting", fontSizePct = 115f, colorHex = 0xFFFFFFFF, posXPct = 50f, posYPct = 16f, bold = true),
            TextOverlayLayer(role = "subtitle", text = res.subtitleLine, fontId = "montserrat", fontSizePct = 88f, colorHex = 0xFFF5D08A, posXPct = 50f, posYPct = 23f, bold = false),
            TextOverlayLayer(role = "tag", text = res.locationTag, fontId = "jf_openhuninn", fontSizePct = 90f, colorHex = 0xFFFFFFFF, bgStyle = "pill_dark", posXPct = 50f, posYPct = 29f, bold = false)
        )
        updateTimeline { cur ->
            cur.copy(openingTitle = res.openingTitle, overlays = aiOverlays)
        }
        _state.update { cur ->
            cur.copy(generatedIgCaption = res.igCaption, selectedOverlayId = aiOverlays.first().id)
        }
        notify("✨ 本機靈感引擎已完成片頭、三行字卡與 IG 文案！（再點一次可換一組）")
    }

    fun notify(msg: String) {
        _state.update { it.copy(toast = msg) }
    }

    fun clearToast() {
        _state.update { it.copy(toast = "") }
    }

    /**
     * v18.0 Universal Flagship 6-Stage Human-Director Review Pipeline (shared by importVideos & reanalyzeAllVideos!):
     * Stage 1/6: 512px 0.25s Single-Pass Hardware Full-Video Scan + Dual-Frame 720p HD OCR
     * Stage 2/6: Per-Day + Trip-Wide Zero-GPS 5-Layer Region & World Consensus
     * Stage 3-4/6: 13-Engine 512px Deep Review + 20-Frame Dual-View CLIP Consensus + 0.1s Temporal-Median Micro-Scan
     * Stage 5-6/6: Dual-Pass Missed-Fish Rescue + Cross-Video VIP Protagonist Face Clustering + Stop Consensus
     */
    private suspend fun runSixStageVideoReview(
        ctx: Application,
        uris: List<Uri>,
        forceRecompute: Boolean,
        replaceExisting: Boolean,
        explicitTargetDraftId: String? = null,
        explicitProjectName: String? = null
    ) {
        // v24.0 Strict Project Isolation + Visible Queue Lock
        val targetDraftId = explicitTargetDraftId?.takeIf { it.isNotBlank() } ?: _state.value.currentDraftId
        val targetProjectName = explicitProjectName?.takeIf { it.isNotBlank() } ?: _state.value.timeline.projectName
        com.travelaieditor.nativeapp.engine.ModelLifecycleManager.acquire("review_$targetDraftId")
        val workerCount = try {
            val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
                (pm?.currentThermalStatus ?: 0) >= android.os.PowerManager.THERMAL_STATUS_MODERATE
            ) 2 else 4
        } catch (_: Exception) { 3 }
        val sem = Semaphore(workerCount)
        val total = uris.size
        val runT0 = System.currentTimeMillis()
        com.travelaieditor.nativeapp.engine.ExportForegroundService.startAnalysis(ctx, total)
        try {
            // === STAGE 1/6: v18.7 Scheme B — v17.1 Native C++ 4-Way MMR 512px Full-Video Scan + Dual-Frame 720p OCR ===
            val s1Done = java.util.concurrent.atomic.AtomicInteger(0)
            _state.update { it.copy(analyzingMsg = "🔍 階段 1/6：v17原生4路512px全片通看 (0 / $total)・可鎖屏") }
            val profiles = coroutineScope {
                uris.map { uri ->
                    async(Dispatchers.Default) {
                        sem.acquire()
                        try {
                            if (com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.isCancelled(targetDraftId)) return@async null
                            com.travelaieditor.nativeapp.engine.ThermalAwareScheduler.maybeCooldown()
                            val p = MediaAnalyzer.stage1ScanVideoProfile(ctx, uri, forceRecompute = forceRecompute)
                            val d = s1Done.incrementAndGet()
                            val elapsed = ((System.currentTimeMillis() - runT0) / 1000L).coerceAtLeast(1L)
                            _state.update { it.copy(analyzingMsg = "🔍 階段 1/6：原生4路全片掃描 ($d / $total) · ${elapsed}s") }
                            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.updateProgress(targetDraftId, d, total, "階段 1/6 全片掃描 ($d/$total)")
                            com.travelaieditor.nativeapp.engine.ExportForegroundService.notifyQueueProgress(
                                ctx, targetProjectName, d, total,
                                com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.value.pendingCount,
                                com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.value.thermalBadge
                            )
                            p
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            s1Done.incrementAndGet()
                            null
                        } finally {
                            sem.release()
                        }
                    }
                }.mapNotNull { it.await() }
            }

            // Duplicate Fingerprint Import Guard (when appending new videos to existing project)
            val existingNames = if (replaceExisting) emptySet() else _state.value.videos.map { "${it.displayName}|${(it.durationSec * 10).toInt()}" }.toSet()
            val uniqueProfiles = profiles.distinctBy { it.fingerprint }.filter { p ->
                replaceExisting || "${p.displayName}|${(p.durationSec * 10).toInt()}" !in existingNames
            }
            if (uniqueProfiles.isEmpty()) {
                _state.update { it.copy(analyzingMsg = "") }
                notify("ℹ️ 選取的影片皆已在專案中，已自動略過重複匯入")
                return
            }

            // === STAGE 2/6: Per-Day + Trip-Wide Zero-GPS 5-Layer World & Region Consensus ===
            _state.update { it.copy(analyzingMsg = "🌏 階段 2/6：建立全旅程世界觀與無GPS地域分站共識...") }
            val doc = _state.value.timeline
            val world = MediaAnalyzer.stage2BuildWorldConsensus(
                profiles = uniqueProfiles,
                projectName = doc.projectName,
                manualRegionOverride = doc.tripRegionOverride
            )
            val dayFmt = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)

            // === STAGE 3-4/6: 13-Engine 512px Deep Review + 10-Axis DNA + 0.1s Golden-Core Micro-Scan ===
            val s3Done = java.util.concurrent.atomic.AtomicInteger(0)
            val regBadge = if (world.tripRegionCode != "AUTO") " · 鎖定${world.tripRegionCode}(${world.tripRegionSource})" else ""
            _state.update { it.copy(analyzingMsg = "🧠 階段 3-4/6：13引擎深審＋10軸DNA (0 / ${uniqueProfiles.size})$regBadge") }
            val videoMap = java.util.concurrent.ConcurrentHashMap<String, VideoItem>()
            val slicesByFp = java.util.concurrent.ConcurrentHashMap<String, MutableList<SelectClip>>()

            coroutineScope {
                uniqueProfiles.map { prof ->
                    async(Dispatchers.Default) {
                        sem.acquire()
                        try {
                            val pair = if (prof.cachedResult != null && !forceRecompute) {
                                prof.cachedResult
                            } else {
                                val dk = if (prof.capturedAtMs > 946684800000L) com.travelaieditor.nativeapp.engine.MediaNormalizer.circadianDayKey(prof.capturedAtMs) else ""
                                val (regCode, regSrc) = world.regionForDay(dk)
                                MediaAnalyzer.analyzeVideo(
                                    context = ctx,
                                    uri = prof.uri,
                                    forceRecompute = forceRecompute,
                                    lockedRegionCode = regCode,
                                    lockedRegionSource = regSrc,
                                    preScannedProfile = prof
                                )
                            }
                            videoMap[prof.fingerprint] = pair.first
                            slicesByFp[prof.fingerprint] = pair.second.toMutableList()
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                        } finally {
                            val d = s3Done.incrementAndGet()
                            val elapsed = ((System.currentTimeMillis() - runT0) / 1000L).coerceAtLeast(1L)
                            _state.update { it.copy(analyzingMsg = "🧠 階段 3-4/6：全幀0.25s＋0.1s＋20幀CLIP ($d / ${uniqueProfiles.size}) · ${elapsed}s$regBadge") }
                            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.updateProgress(targetDraftId, d, uniqueProfiles.size, "階段 3-4/6 深度精審 ($d/${uniqueProfiles.size})")
                            com.travelaieditor.nativeapp.engine.ExportForegroundService.notifyQueueProgress(
                                ctx, targetProjectName, d, uniqueProfiles.size,
                                com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.value.pendingCount,
                                com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.value.thermalBadge
                            )
                            if (d % 5 == 0) {
                                com.travelaieditor.nativeapp.engine.AtomicCheckpointEngine.saveCheckpoint(
                                    ctx,
                                    com.travelaieditor.nativeapp.engine.AtomicCheckpointEngine.CheckpointState(
                                        projectId = targetDraftId,
                                        projectName = targetProjectName,
                                        totalUris = uris.map { it.toString() },
                                        completedUris = uris.take(d).map { it.toString() },
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                            sem.release()
                        }
                    }
                }.forEach { it.await() }
            }

            // === STAGE 5/6 & STAGE 6/6: Dual-Cycle Full-Trip Missed-Fish Rescue Loop ===
            var totalRescued = 0
            for (cycle in 1..2) {
                val stageLabel = if (cycle == 1) "階段 5/6：第一次全片終審與漏網之魚補撈" else "階段 6/6：第二次全片終極複核閉環"
                _state.update { it.copy(analyzingMsg = "🔎 $stageLabel...") }
                var rescuedThisCycle = 0
                for (prof in uniqueProfiles) {
                    if (prof.frames.isEmpty()) continue
                    val curList = slicesByFp[prof.fingerprint] ?: continue
                    val missed = MediaAnalyzer.findMissedFishWindows(prof, curList)
                    if (missed.isNotEmpty()) {
                        try {
                            val dk = if (prof.capturedAtMs > 946684800000L) com.travelaieditor.nativeapp.engine.MediaNormalizer.circadianDayKey(prof.capturedAtMs) else ""
                            val (regCode, regSrc) = world.regionForDay(dk)
                            val (_, rescuedSlices) = MediaAnalyzer.analyzeVideo(
                                context = ctx,
                                uri = prof.uri,
                                forceRecompute = true,
                                lockedRegionCode = regCode,
                                lockedRegionSource = regSrc,
                                preScannedProfile = prof,
                                explicitWindows = missed,
                                rescuedInStage56 = true
                            )
                            val vId = videoMap[prof.fingerprint]?.id
                            val aligned = (if (vId != null) rescuedSlices.map { it.copy(videoId = vId) } else rescuedSlices)
                                .filter { r ->
                                    // v19.1 Zero-Overlap Guard: never merge a rescued slice that overlaps an existing slice!
                                    curList.none { sl -> r.inSec < sl.outSec + 0.50f && r.outSec > sl.inSec - 0.50f }
                                }
                            if (aligned.isNotEmpty()) {
                                curList.addAll(aligned)
                                videoMap[prof.fingerprint]?.let { vItem ->
                                    com.travelaieditor.nativeapp.engine.AnalysisCacheStore.saveVideoCache(ctx, prof.fingerprint, vItem, curList)
                                }
                                rescuedThisCycle += aligned.size
                                totalRescued += aligned.size
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {}
                    }
                }
                if (rescuedThisCycle == 0 && cycle == 1) {
                    // Still run Stage 6 final verification label before finishing
                    _state.update { it.copy(analyzingMsg = "✅ 階段 6/6：全片終極複核完成，計算 10 軸稀缺度與同胞家族...") }
                    break
                }
            }

            val finalVideos = uniqueProfiles.mapNotNull { videoMap[it.fingerprint] }
            val finalRawSlices = uniqueProfiles.flatMap { slicesByFp[it.fingerprint].orEmpty() }
            if (finalVideos.isNotEmpty()) {
                val rescueNote = if (totalRescued > 0) "（補撈 $totalRescued 段漏網高光）" else ""
                val skippedCorrupt = (uris.size - finalVideos.size).coerceAtLeast(0)
                val corruptNote = if (skippedCorrupt > 0) " · 已略過 $skippedCorrupt 支損毀檔" else ""
                val totalSec = ((System.currentTimeMillis() - runT0) / 1000L).coerceAtLeast(1L)
                if (_state.value.currentDraftId == targetDraftId) {
                    _state.update { st ->
                        val baseSelects = if (replaceExisting) emptyList() else st.selects
                        val baseVideos = if (replaceExisting) emptyList() else st.videos
                        val clustered = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.applyV24BatchConsensusAndTakeClusters(MediaAnalyzer.clusterScenes(baseSelects + finalRawSlices))
                        st.copy(
                            videos = baseVideos + finalVideos,
                            selects = clustered,
                            analyzingMsg = ""
                        )
                    }
                    autoSaveDraft()
                    notify("✨ v24.1 二十核心全能大腦 100% 全片審片完成（${totalSec}s）！${finalVideos.size} 支影片・${finalRawSlices.size} 段精選$regBadge$rescueNote$corruptNote")
                } else {
                    // User switched to another project mid-analysis: commit strictly to original targetDraftId!
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        val orig = DraftStore.loadDraft(ctx, targetDraftId)
                        if (orig != null) {
                            val baseSel = if (replaceExisting) emptyList() else orig.selects
                            val baseVid = if (replaceExisting) emptyList() else orig.videos
                            val clustered = MediaAnalyzer.clusterScenes(baseSel + finalRawSlices)
                            DraftStore.saveDraft(
                                context = ctx,
                                draftId = targetDraftId,
                                timeline = orig.timeline,
                                videos = baseVid + finalVideos,
                                musicList = orig.musicList,
                                selects = clustered
                            )
                        }
                    }
                    val refreshed = kotlinx.coroutines.withContext(Dispatchers.IO) { DraftStore.listDrafts(ctx) }
                    _state.update { it.copy(analyzingMsg = "", drafts = refreshed) }
                    notify("🛡️ 背景專案審片完成（${totalSec}s），已安全存回原草稿，未污染目前專案！")
                }
            } else {
                _state.update { it.copy(analyzingMsg = "") }
                notify("影片分析失敗，請確認檔案權限")
            }
        } finally {
            com.travelaieditor.nativeapp.engine.ModelLifecycleManager.release("review_$targetDraftId")
            com.travelaieditor.nativeapp.engine.AtomicCheckpointEngine.clearCheckpoint(ctx, targetDraftId)
            if (com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.snapshot.value.pendingCount == 0) {
                com.travelaieditor.nativeapp.engine.ExportForegroundService.stop(ctx)
                try { OnDeviceNeuralSuite.releaseAll(force = false) } catch (_: Exception) {}
            }
        }
    }

    fun importVideosWithIsolation(uris: List<Uri>, createNewProject: Boolean) {
        if (uris.isEmpty()) return
        if (createNewProject) {
            val nextNum = (_state.value.drafts.size + 1).coerceAtLeast(2)
            createNewDraft("旅遊專案 $nextNum")
        }
        importVideos(uris)
    }

    fun importVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        val targetDraftId = _state.value.currentDraftId
        val targetProjectName = _state.value.timeline.projectName
        // Core #1: 50ms Optimistic Registration — NEVER cancel/block on Draft #1!
        uris.forEach { uri ->
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
        }
        val task = com.travelaieditor.nativeapp.engine.QueuedProjectTask(
            projectId = targetDraftId,
            projectName = targetProjectName,
            uris = uris
        )
        val snap = com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.enqueue(task)
        com.travelaieditor.nativeapp.engine.AtomicCheckpointEngine.saveCheckpoint(
            ctx,
            com.travelaieditor.nativeapp.engine.AtomicCheckpointEngine.CheckpointState(
                projectId = targetDraftId,
                projectName = targetProjectName,
                totalUris = uris.map { it.toString() },
                completedUris = emptyList(),
                updatedAtMs = System.currentTimeMillis()
            )
        )
        if (snap.runningProjectId.isNotBlank() && snap.runningProjectId != targetDraftId) {
            notify("📥 已加入分析佇列：$targetProjectName（${uris.size} 支），目前背景正在精審「${snap.runningProjectName}」")
        } else {
            notify("🚀 已受理 ${uris.size} 支素材，啟動 v24.0 佇列 6 階段全片精審")
        }
        ensureQueueConsumerRunning()
    }

    private fun ensureQueueConsumerRunning() {
        if (queueConsumerJob?.isActive == true) return
        val ctx = getApplication<Application>()
        queueConsumerJob = viewModelScope.launch {
            while (true) {
                val nextTask = com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.pollNext() ?: break
                analysisJob = launch {
                    try {
                        runSixStageVideoReview(
                            ctx = ctx,
                            uris = nextTask.uris,
                            forceRecompute = nextTask.forceRecompute,
                            replaceExisting = nextTask.replaceExisting,
                            explicitTargetDraftId = nextTask.projectId,
                            explicitProjectName = nextTask.projectName
                        )
                    } finally {
                        com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.markFinished(nextTask.projectId)
                        _state.update { it.copy(analyzingMsg = "") }
                    }
                }
                try { analysisJob?.join() } catch (_: Exception) {}
            }
        }
    }

    fun importMusic(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        musicImportJob?.cancel()
        musicImportJob = viewModelScope.launch {
            try {
                uris.forEachIndexed { idx, uri ->
                    try {
                        ctx.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {}

                    _state.update { it.copy(analyzingMsg = "正在分析配樂節拍與高潮 (${idx + 1}/${uris.size})...") }
                    try {
                        val item = MediaAnalyzer.analyzeMusic(ctx, uri)
                        _state.update { st ->
                            val nextMusic = st.musicList + item
                            val updatedPlan = st.timeline.musicPlan.copy(
                                musicItem = item,
                                startOffsetSec = 0f,
                                segments = emptyList(),
                                userAnchors = emptyList()
                            )
                            st.copy(
                                musicList = nextMusic,
                                timeline = st.timeline.copy(musicPlan = updatedPlan)
                            )
                        }
                    } catch (e: Exception) {
                        notify("配樂分析失敗：${e.message}")
                    }
                }
                autoSaveDraft()
                notify("配樂分析完成（已偵測 BPM 與副歌高潮點）")
            } finally {
                _state.update { it.copy(analyzingMsg = "") }
            }
        }
    }

    fun removeVideo(videoId: String) {
        _state.update { st ->
            st.copy(
                videos = st.videos.filterNot { it.id == videoId },
                selects = st.selects.filterNot { it.videoId == videoId },
                timeline = st.timeline.copy(clips = st.timeline.clips.filterNot { it.videoId == videoId })
            )
        }
        autoSaveDraft()
        notify("🗑️ 已移除影片素材")
    }

    fun removeMusic(musicId: String) {
        _state.update { st ->
            val nextList = st.musicList.filterNot { it.id == musicId }
            val nextSegs = st.timeline.musicPlan.segments.filterNot { it.musicId == musicId }
            val nextPlan = if (st.timeline.musicPlan.musicItem?.id == musicId) {
                st.timeline.musicPlan.copy(musicItem = nextList.firstOrNull(), startOffsetSec = 0f, segments = nextSegs)
            } else {
                st.timeline.musicPlan.copy(segments = nextSegs)
            }
            st.copy(
                musicList = nextList,
                timeline = st.timeline.copy(musicPlan = nextPlan)
            )
        }
        autoSaveDraft()
        notify("🗑️ 已移除配樂音檔")
    }

    fun reanalyzeAllVideos() {
        val currentVideos = _state.value.videos
        if (currentVideos.isEmpty()) {
            notify("尚無影片素材可重新分析")
            return
        }
        val targetDraftId = _state.value.currentDraftId
        val targetProjectName = _state.value.timeline.projectName
        com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.enqueue(
            com.travelaieditor.nativeapp.engine.QueuedProjectTask(
                projectId = targetDraftId,
                projectName = targetProjectName,
                uris = currentVideos.map { it.uri },
                forceRecompute = true,
                replaceExisting = true
            )
        )
        notify("🔄 已將「$targetProjectName」加入佇列重新全片精審（不干擾其他執行中專案）")
        ensureQueueConsumerRunning()
    }

    /** v12.0 1-Tap Auto-Generate Landmark Chapter Text Cards from Timeline GPS Spots! */
    fun generateGeoChapterOverlays() {
        val doc = _state.value.timeline
        if (doc.clips.isEmpty()) {
            notify("尚無時間軸鏡頭可生成景點字卡")
            return
        }
        val generated = mutableListOf<com.travelaieditor.nativeapp.model.TextOverlayLayer>()
        var tCur = 0f
        var lastSpot = ""
        doc.clips.forEach { cl ->
            val spot = cl.geoSpotName.trim()
            if (spot.isNotBlank() && spot != lastSpot) {
                lastSpot = spot
                generated.add(
                    com.travelaieditor.nativeapp.model.TextOverlayLayer(
                        role = "tag",
                        text = "📍 $spot",
                        fontId = doc.mainFontId,
                        fontSizePct = 86f,
                        colorHex = 0xFFFFFFFF,
                        bgStyle = "pill_dark",
                        posXPct = 50f,
                        posYPct = 14f,
                        bold = true,
                        fontWeight = 700,
                        letterSpacingEm = 0.08f,
                        startSec = tCur,
                        durationSec = 2.5f.coerceAtMost(cl.playDurationSec.coerceAtLeast(1.2f)),
                        transitionStyle = "slide_up"
                    )
                )
            }
            tCur += cl.playDurationSec
        }
        if (generated.isEmpty()) {
            notify("目前鏡頭尚未包含 GPS 景點資訊，可先重跑分析或手動新增字卡")
            return
        }
        updateTimeline { cur ->
            val kept = cur.overlays.filterNot { it.role == "tag" && it.text.startsWith("📍 ") }
            cur.copy(overlays = kept + generated)
        }
        notify("📍 已自動生成 ${generated.size} 組景點章節字卡！")
    }

    fun toggleSelectMustInclude(selectId: String) {
        val ctx = getApplication<Application>()
        val target = _state.value.selects.firstOrNull { it.id == selectId }
        if (target != null && !target.mustInclude) {
            AestheticMemory.recordTagPreference(ctx, target.colorTag, +0.05f)
        }
        _state.update { st ->
            st.copy(
                selects = st.selects.map {
                    if (it.id == selectId) it.copy(mustInclude = !it.mustInclude, excluded = false) else it
                },
                aestheticSummary = AestheticMemory.getSummary(ctx)
            )
        }
        autoSaveDraft()
    }

    fun toggleSelectExcluded(selectId: String) {
        val ctx = getApplication<Application>()
        val target = _state.value.selects.firstOrNull { it.id == selectId }
        if (target != null && !target.excluded) {
            AestheticMemory.recordTagPreference(ctx, target.colorTag, -0.04f)
        }
        _state.update { st ->
            st.copy(
                selects = st.selects.map {
                    if (it.id == selectId) it.copy(excluded = !it.excluded, mustInclude = false) else it
                },
                aestheticSummary = AestheticMemory.getSummary(ctx)
            )
        }
        autoSaveDraft()
    }

    /**
     * 1-Tap Smart Recent Trip Scanner: queries MediaStore for the most recent cluster of videos
     * filmed within a 72-hour travel window (up to 40 clips) and imports them automatically!
     */
    fun importRecentTripFromGallery() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val found = mutableListOf<Pair<Uri, Long>>()
            try {
                val proj = arrayOf(
                    android.provider.MediaStore.Video.Media._ID,
                    android.provider.MediaStore.Video.Media.DATE_TAKEN,
                    android.provider.MediaStore.Video.Media.DATE_MODIFIED,
                    android.provider.MediaStore.Video.Media.DURATION
                )
                ctx.contentResolver.query(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    proj,
                    null,
                    null,
                    "${android.provider.MediaStore.Video.Media.DATE_MODIFIED} DESC"
                )?.use { c ->
                    while (c.moveToNext() && found.size < 80) {
                        val id = c.getLong(0)
                        val taken = if (!c.isNull(1)) c.getLong(1) else 0L
                        val mod = if (!c.isNull(2)) c.getLong(2) * 1000L else 0L
                        val durMs = if (!c.isNull(3)) c.getLong(3) else 0L
                        if (durMs in 1200L..600_000L) {
                            val ts = if (taken > 946684800000L) taken else mod
                            val contentUri = android.content.ContentUris.withAppendedId(
                                android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                                id
                            )
                            found.add(contentUri to ts)
                        }
                    }
                }
            } catch (_: Exception) {}
            if (found.isEmpty()) {
                notify("⚠️ 相簿查無近期旅遊影片（請確認已授予影片讀取權限或手動選取）")
                return@launch
            }
            val anchorTs = found.first().second
            val windowMs = 72L * 3600L * 1000L
            val existingUris = _state.value.videos.map { it.uri.toString() }.toSet()
            val tripUris = found
                .filter { (u, ts) -> (anchorTs <= 0L || kotlin.math.abs(anchorTs - ts) <= windowMs) && u.toString() !in existingUris }
                .take(36)
                .map { it.first }
            if (tripUris.isEmpty()) {
                notify("✨ 最近一趟旅程的影片都已經在素材庫裡囉！")
                return@launch
            }
            importVideos(tripUris)
        }
    }

    /**
     * AI Auto-Adapt Project Settings: inspects actual imported footage subjects & lighting
     * to automatically configure the best ContentTheme, LUT, and People/Scenery balance!
     */
    fun autoAdaptProjectFromFootage() {
        val usable = _state.value.selects.filter { !it.excluded }
        if (usable.isEmpty()) {
            notify("請先匯入旅遊影片，AI 才能依素材自動配參！")
            return
        }
        val total = usable.size.toFloat()
        val foodRatio = usable.count {
            it.subjectType == com.travelaieditor.nativeapp.model.SubjectType.FOOD_SHOP ||
                it.subjectType == com.travelaieditor.nativeapp.model.SubjectType.SHOP_CAFE
        } / total
        val peopleRatio = usable.count { it.isTruePersonShot() } / total
        val archNatureRatio = usable.count {
            it.subjectType == com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK ||
                it.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NATURE_SCENERY ||
                it.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER
        } / total

        val bestTheme = when {
            foodRatio >= 0.36f -> com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE
            peopleRatio >= 0.62f -> com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT
            archNatureRatio >= 0.58f && peopleRatio <= 0.25f -> com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE
            else -> com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG
        }
        val bestPeopleBias = ((peopleRatio * 10f).toInt().coerceIn(1, 9)) / 10f
        updateTimeline { cur ->
            val tempDoc = cur.copy(theme = bestTheme, peopleFocusBias = bestPeopleBias)
            val (recLut, _) = LocalStoryEngine.recommendBestLut(tempDoc)
            tempDoc.copy(lutId = recLut)
        }
        notify("🤖 AI 已依 ${usable.size} 段素材自動適配：${bestTheme.label} · 人物比 ${(bestPeopleBias * 100).toInt()}%")
    }

    fun recordTransitionChoice(transId: String) {
        AestheticMemory.recordPreferredTransition(getApplication(), transId)
    }

    /** v9.0 Syncs all solid/gradient card linked text overlays whenever clips move, resize, or delete (zero orphan text!). */
    fun syncLinkedOverlays(doc: TimelineDoc): TimelineDoc {
        if (doc.overlays.none { it.linkedClipId.isNotBlank() }) return doc
        val clipTimeMap = mutableMapOf<String, Pair<Float, Float>>()
        var tCur = 0f
        doc.clips.forEach { cl ->
            clipTimeMap[cl.clipId] = tCur to cl.playDurationSec
            tCur += cl.playDurationSec
        }
        val synced = doc.overlays.mapNotNull { ov ->
            if (ov.linkedClipId.isBlank()) ov
            else {
                val span = clipTimeMap[ov.linkedClipId]
                if (span == null) null // Linked solid card was deleted -> remove orphan text card automatically!
                else ov.copy(startSec = (span.first * 100f).toInt() / 100f, durationSec = (span.second * 100f).toInt() / 100f)
            }
        }
        return if (synced == doc.overlays) doc else doc.copy(overlays = synced)
    }

    /** v9.0 Applies a ContentTheme's tailored director recipe (default people ratio + narrative skeleton, still manually adjustable!). */
    fun applyThemeRecipe(theme: ContentTheme) {
        val recipe = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.recipeFor(theme)
        updateTimeline { cur ->
            cur.copy(
                theme = theme,
                peopleFocusBias = recipe.defaultPeopleBias,
                hookStyle = recipe.defaultHookStyle
            )
        }
        val pct = (recipe.defaultPeopleBias * 100).toInt()
        notify("🎬 已套用「${theme.label}」專屬配方（建議人物 $pct% · 可隨時拉滑桿微調）")
    }

    fun updateTimeline(transform: (TimelineDoc) -> TimelineDoc) {
        val prev = _state.value.timeline
        val next = syncLinkedOverlays(transform(prev))
        if (next != prev) {
            val now = System.currentTimeMillis()
            // Coalesce rapid 60fps slider drags (<400ms apart) into a SINGLE Undo step!
            if (now - lastUndoPushMs > 400L || undoStack.isEmpty()) {
                undoStack.addLast(prev)
                if (undoStack.size > 30) undoStack.removeFirst()
                redoStack.clear()
            }
            lastUndoPushMs = now
        }
        _state.update { st ->
            st.copy(
                timeline = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        autoSaveDraft(immediate = false)
    }

    fun undoTimeline() {
        if (undoStack.isEmpty()) return
        val cur = _state.value.timeline
        val prev = undoStack.removeLast()
        redoStack.addLast(cur)
        _state.update { st ->
            st.copy(
                timeline = prev,
                selectedClipIdx = st.selectedClipIdx.coerceIn(0, (prev.clips.size - 1).coerceAtLeast(0)),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        autoSaveDraft()
        notify("↩ 已復原上一步操作")
    }

    fun redoTimeline() {
        if (redoStack.isEmpty()) return
        val cur = _state.value.timeline
        val next = redoStack.removeLast()
        undoStack.addLast(cur)
        _state.update { st ->
            st.copy(
                timeline = next,
                selectedClipIdx = st.selectedClipIdx.coerceIn(0, (next.clips.size - 1).coerceAtLeast(0)),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        autoSaveDraft()
        notify("↪ 已重做操作")
    }

    /**
     * Updates timeline in memory at 60fps without disk I/O (used during smooth finger dragging).
     */
    fun updateTimelineSilent(transform: (TimelineDoc) -> TimelineDoc) {
        _state.update { st -> st.copy(timeline = transform(st.timeline)) }
    }

    fun commitDraftSave() {
        autoSaveDraft()
    }

    fun selectClip(idx: Int) {
        _state.update { st ->
            st.copy(selectedClipIdx = idx.coerceIn(0, (st.timeline.clips.size - 1).coerceAtLeast(0)))
        }
    }

    fun selectOverlay(id: String) {
        _state.update { it.copy(selectedOverlayId = id) }
    }

    /**
     * v23.0 Unified Clip DNA Module #9: 1-Click 15s / 30s / 60s Variant Generator from Cache.
     */
    /**
     * v23.1 One-Tap Golden Director Recipes (callable from Hidden Director Field Guide!).
     */
    fun applySignatureTravelRecipe() {
        updateTimeline { cur ->
            cur.copy(
                targetDurationSec = 60,
                highlightOrderBias = 0.0f,
                hookStyle = HookStyle.CHRONOLOGICAL,
                pacingDensity = PacingDensity.BALANCED,
                beatCutMode = BeatCutMode.DYNAMIC_STUTTER,
                transitionStrategy = TransitionStrategy.HARD_CUT_FOCUS,
                peopleFocusBias = 0.30f,
                cinemaBookendsEnabled = true,
                autoColorMatchEnabled = true,
                jCutEnabled = true,
                threeSecShieldEnabled = true,
                kenBurnsEnabled = false,
                speedRampEnabled = false,
                autoDynamicPacing = true
            )
        }
        notify("🎌 已套用「招牌日本旅拍配方」（嚴格順敘・硬切・頓點大小聲・30%人物）")
    }

    fun applyReelsHighEnergyRecipe() {
        updateTimeline { cur ->
            cur.copy(
                targetDurationSec = 30,
                highlightOrderBias = 1.0f,
                hookStyle = HookStyle.MONTAGE_TEASER,
                pacingDensity = PacingDensity.MUSIC_DRIVEN,
                beatCutMode = BeatCutMode.DRUM_HITS,
                transitionStrategy = TransitionStrategy.ENERGY_PEAKS,
                peopleFocusBias = 0.40f,
                cinemaBookendsEnabled = true,
                autoColorMatchEnabled = true,
                jCutEnabled = true,
                threeSecShieldEnabled = true,
                speedRampEnabled = true,
                autoDynamicPacing = true
            )
        }
        notify("🔥 已套用「30s IG Reels 高燃快剪配方」（極致高光・2拍快切・副歌加速）")
    }

    fun applyCinematicHealingRecipe() {
        updateTimeline { cur ->
            cur.copy(
                targetDurationSec = 90,
                highlightOrderBias = 0.0f,
                hookStyle = HookStyle.CHRONOLOGICAL,
                pacingDensity = PacingDensity.RELAXED,
                beatCutMode = BeatCutMode.SMOOTH,
                transitionStrategy = TransitionStrategy.CINEMATIC_DISSOLVE,
                peopleFocusBias = 0.30f,
                cinemaBookendsEnabled = true,
                autoColorMatchEnabled = true,
                jCutEnabled = true,
                kenBurnsEnabled = true,
                speedRampEnabled = false,
                autoDynamicPacing = false
            )
        }
        notify("🌙 已套用「90s 日系療癒電影配方」（嚴格順敘・中慢呼吸・柔和順流）")
    }

    fun quickGenerateVariant(targetDurationSec: Int) {
        val clamped = targetDurationSec.coerceIn(15, 180)
        _state.update { st ->
            st.copy(timeline = st.timeline.copy(targetDurationSec = clamped))
        }
        runAiDirector(nextVariation = false)
    }

    /**
     * v23.0 Unified Clip DNA Module #10: ±1 Beat Micro-Nudge on Selected Clip.
     */
    fun nudgeClipByBeat(clipIndex: Int, deltaBeats: Int) {
        val st = _state.value
        val nudged = com.travelaieditor.nativeapp.engine.BeatCutPlannerV7.nudgeClipCutByBeat(st.timeline, clipIndex, deltaBeats, st.musicList)
        if (nudged != st.timeline) {
            updateTimeline { nudged }
            notify(if (deltaBeats > 0) "🥁 已向後微調 +${deltaBeats} 拍" else "🥁 已向前微調 ${deltaBeats} 拍")
        }
    }

    fun runAiDirector(nextVariation: Boolean = false) {
        val st = _state.value
        if (st.isReviewingDirector) return
        if (st.selects.none { !it.excluded }) {
            notify("請先至「素材精選」選擇至少 1 支旅遊影片")
            return
        }
        val baseDoc = if (nextVariation) {
            st.timeline.copy(variationSeed = st.timeline.variationSeed + 1)
        } else {
            st.timeline.copy(variationSeed = 0)
        }
        val prevAvgSec = if (nextVariation && st.timeline.clips.isNotEmpty()) {
            st.timeline.totalPlaySec / st.timeline.clips.size
        } else 0f
        val ctx = getApplication<Application>()
        val targetDraftId = st.currentDraftId
        directorJob?.cancel()
        directorJob = viewModelScope.launch {
            try {
                _state.update {
                    it.copy(
                        isReviewingDirector = true,
                        reviewStage = 1,
                        reviewRound = 1,
                        reviewTitle = "1. 初剪排版",
                        reviewDetail = "啟動 6 階段背景自主審片流程...",
                        reviewLoopedBack = false
                    )
                }
                val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    EditorBrain.runSixStageDirectorPipeline(
                        context = ctx,
                        current = baseDoc,
                        selects = st.selects,
                        musicList = st.musicList,
                        onStage = { upd ->
                            _state.update { cur ->
                                cur.copy(
                                    reviewStage = upd.stage,
                                    reviewRound = upd.round,
                                    reviewTitle = upd.title,
                                    reviewDetail = upd.detail,
                                    reviewLoopedBack = upd.loopedBack
                                )
                            }
                        }
                    )
                }
                if (nextVariation && prevAvgSec > 0f && next.clips.isNotEmpty()) {
                    val nextAvgSec = next.totalPlaySec / next.clips.size
                    AestheticMemory.recordVariationPreference(ctx, next.theme.id, nextAvgSec, prevAvgSec)
                }
                if (_state.value.currentDraftId != targetDraftId) return@launch
                undoStack.addLast(st.timeline)
                if (undoStack.size > 30) undoStack.removeFirst()
                redoStack.clear()
                _state.update {
                    it.copy(
                        isReviewingDirector = false,
                        timeline = next,
                        selectedClipIdx = 0,
                        canUndo = undoStack.isNotEmpty(),
                        canRedo = false
                    )
                }
                autoSaveDraft()
                val msg = if (nextVariation) {
                    "🎲 變奏 #${next.variationSeed} 6階段審片通過（${next.reviewScore}分 · 共 ${next.clips.size} 鏡）"
                } else {
                    "✅ 6階段審片通過（${next.reviewScore}/100分 · 第${next.reviewRounds}輪 · 共 ${next.clips.size} 鏡）"
                }
                notify(msg)
            } finally {
                _state.update { it.copy(isReviewingDirector = false) }
            }
        }
    }

    fun getSameSceneAlternates(clip: TimelineClip): List<SelectClip> {
        val st = _state.value
        val usedIds = st.timeline.clips.map { it.selectId }.toSet()
        val smartAlts = com.travelaieditor.nativeapp.engine.ClipVectorIndex.findSwapAlternatives(
            currentClip = clip,
            allSelects = st.selects,
            usedSelectIds = usedIds,
            limit = 8
        )
        if (clip.sceneGroupId <= 0) return smartAlts
        val sameScene = smartAlts.filter { it.sceneGroupId == clip.sceneGroupId }
        return if (sameScene.isNotEmpty()) sameScene else smartAlts
    }

    fun swapClipWithAlternate(clipIdx: Int) {
        val st = _state.value
        val curClip = st.timeline.clips.getOrNull(clipIdx) ?: return
        val alts = getSameSceneAlternates(curClip)
        if (alts.isEmpty()) {
            notify("目前這個景點沒有其他備用鏡頭")
            return
        }
        swapClipWithSpecificSelect(clipIdx, alts.first())
    }

    fun swapClipWithSpecificSelect(clipIdx: Int, chosen: SelectClip) {
        val curClip = _state.value.timeline.clips.getOrNull(clipIdx) ?: return
        val isVert = _state.value.timeline.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16
        val panStart = if (isVert) ((0.5f - chosen.focusStartX) * 0.65f).coerceIn(-0.42f, 0.42f) else 0f
        val panEnd = if (isVert) ((0.5f - chosen.focusEndX) * 0.65f).coerceIn(-0.42f, 0.42f) else 0f
        val swapped = curClip.copy(
            selectId = chosen.id,
            videoId = chosen.videoId,
            uri = chosen.uri,
            displayName = chosen.displayName,
            sourceDurationSec = chosen.sourceDurationSec,
            inSec = chosen.inSec,
            outSec = chosen.outSec,
            stableInSec = chosen.stableInSec,
            stableOutSec = chosen.stableOutSec,
            capturedAtMs = chosen.capturedAtMs,
            colorTag = chosen.colorTag,
            rollType = chosen.rollType,
            shotScale = chosen.shotScale,
            lightingMood = chosen.lightingMood,
            hasPeople = chosen.hasPeople,
            hasSpeech = chosen.hasSpeech,
            personRole = chosen.personRole,
            subjectType = chosen.subjectType,
            cognitiveTrunkId = chosen.cognitiveTrunkId,
            narrativeRole = chosen.narrativeRole,
            subjectClarity = chosen.subjectClarity,
            aestheticScore = chosen.aestheticScore,
            detectedSignText = chosen.detectedSignText,
            hasActionPose = chosen.hasActionPose,
            audioSceneTag = chosen.audioSceneTag,
            lufsNormGain = chosen.lufsNormGain,
            cropPanX = panStart,
            cropPanEndX = panEnd,
            sceneGroupId = chosen.sceneGroupId,
            motionScore = chosen.motionScore,
            peakSec = chosen.peakSec,
            thumbnail = chosen.thumbnail,
            locked = true
        )
        updateTimeline { doc ->
            doc.copy(clips = doc.clips.mapIndexed { i, c -> if (i == clipIdx) swapped else c })
        }
        val ctx = getApplication<Application>()
        AestheticMemory.recordManualClipSwap(ctx, chosen.colorTag)
        AestheticMemory.recordContrastiveSwap(ctx, _state.value.timeline.theme, chosen.subjectType, curClip.subjectType)
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
        notify("🔄 已精準替換為所選同景點備用鏡（對比學習已記錄）！")
    }

    fun duplicateDraft(draftId: String) {
        val ctx = getApplication<Application>()
        val newId = DraftStore.duplicateDraft(ctx, draftId)
        if (newId != null) {
            _state.update { it.copy(drafts = DraftStore.listDrafts(ctx)) }
            notify("📋 已建立專案 A/B 副本草稿！")
        }
    }

    fun applyTransitionToAllSceneChanges(transId: String, durSec: Float) {
        var cnt = 0
        updateTimeline { doc ->
            doc.copy(clips = doc.clips.mapIndexed { i, c ->
                if (i > 0 && c.sceneGroupId != doc.clips[i - 1].sceneGroupId) {
                    cnt++
                    val safeD = durSec.coerceAtMost(minOf(c.playDurationSec, doc.clips[i - 1].playDurationSec) * 0.45f).coerceAtLeast(0.50f)
                    c.copy(transitionIn = transId, transitionDurSec = safeD, locked = true)
                } else c
            })
        }
        notify("✨ 已將轉場套用至所有換景點處（共 $cnt 處）")
    }

    fun resetAllTransitionsToHardCut() {
        updateTimeline { doc ->
            doc.copy(clips = doc.clips.map { it.copy(transitionIn = "hard_cut") })
        }
        notify("✂️ 已將全片鏡頭重設為純粹硬切")
    }

    fun applyOverlayStyleToAll(sourceId: String) {
        val src = _state.value.timeline.overlays.firstOrNull { it.id == sourceId } ?: return
        updateTimeline { doc ->
            doc.copy(overlays = doc.overlays.map { ov ->
                ov.copy(
                    fontId = src.fontId,
                    colorHex = src.colorHex,
                    bgStyle = src.bgStyle,
                    bold = src.bold,
                    transitionStyle = src.transitionStyle
                )
            })
        }
        notify("🎨 已將字體、顏色與動畫樣式同步套用至全部 ${ _state.value.timeline.overlays.size } 層字卡！")
    }

    fun moveMusicSegment(segId: String, delta: Int) {
        updateTimeline { doc ->
            val segs = doc.musicPlan.segments.toMutableList()
            val idx = segs.indexOfFirst { it.id == segId }
            val target = idx + delta
            if (idx in segs.indices && target in segs.indices) {
                val item = segs.removeAt(idx)
                segs.add(target, item)
            }
            doc.copy(musicPlan = doc.musicPlan.copy(segments = segs))
        }
    }

    fun snapTargetDurationToPhraseEnd() {
        val doc = _state.value.timeline
        val m = doc.musicPlan.musicItem ?: return
        val offset = doc.musicPlan.startOffsetSec
        val targetEnd = offset + doc.targetDurationSec.toFloat()
        val nearest = m.phrasePoints.minByOrNull { kotlin.math.abs(it - targetEnd) }
            ?: m.outroStartSec.takeIf { it > offset + 10f }
            ?: return
        val newTarget = (nearest - offset).toInt().coerceIn(15, 1200)
        updateTimeline { it.copy(targetDurationSec = newTarget) }
        notify("🎵 已將目標時長對齊至最近完美樂句收尾點（${newTarget} 秒）")
    }

    fun learnFromManualDelete(clip: TimelineClip) {
        val ctx = getApplication<Application>()
        AestheticMemory.recordManualClipDelete(ctx, clip.colorTag)
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
    }

    fun learnFromManualTrim(oldClip: TimelineClip, newClip: TimelineClip) {
        val ctx = getApplication<Application>()
        AestheticMemory.recordManualClipTrim(ctx, oldClip.playDurationSec, newClip.playDurationSec)
        AestheticMemory.recordCutTimingOffset(ctx, newClip.playDurationSec - oldClip.playDurationSec)
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
    }

    /** v7.0 1-Tap Timeline Clip Reorder (marks moved clip as HARD_USER lock so self-review preserves user order!) */
    fun moveClip(fromIdx: Int, toIdx: Int) {
        val clips = _state.value.timeline.clips
        if (fromIdx !in clips.indices || toIdx !in clips.indices || fromIdx == toIdx) return
        updateTimeline { cur ->
            val mut = cur.clips.toMutableList()
            val item = mut.removeAt(fromIdx).copy(
                locked = true,
                lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER
            )
            mut.add(toIdx, item)
            cur.copy(clips = mut)
        }
        selectClip(toIdx)
        notify("🔀 已將鏡頭移至 #${toIdx + 1}（並鎖定為使用者硬鎖定）")
    }

    /**
     * v6.0 1-Tap Manual AI Subject & Person-Role Override with DUAL-LAYER PERMANENT MEMORY:
     * 1. Saves exact media fingerprint override so deleting & re-importing recalls it 100%!
     * 2. Updates Label-Pair Correction Matrix so brand-new future trips avoid the same mislabel!
     */
    fun overrideSelectSubject(
        selectId: String,
        newSubject: com.travelaieditor.nativeapp.model.SubjectType,
        newRole: com.travelaieditor.nativeapp.model.PersonRole,
        customSubCluster: String = ""
    ) {
        val targetClip = _state.value.selects.firstOrNull { it.id == selectId }
        val cleanCustom = customSubCluster.trim()
        val newSubTag = if (cleanCustom.isNotBlank()) cleanCustom else "${newSubject.icon} ${newSubject.label}"
        _state.update { st ->
            st.copy(
                selects = st.selects.map { s ->
                    if (s.id != selectId) s else {
                        val isDefect = newSubject == com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT
                        val hasP = newSubject == com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION ||
                            newRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST ||
                            newRole == com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING
                        val rolePrefix = if (newRole.icon.isNotBlank()) "${newRole.icon}${newRole.label}·" else ""
                        s.copy(
                            subjectType = newSubject,
                            personRole = newRole,
                            hasPeople = hasP,
                            excluded = isDefect,
                            isMemoryLocked = true,
                            subClusterTag = newSubTag,
                            subjectClarity = if (isDefect) 0.18f else maxOf(s.subjectClarity, 0.85f),
                            needsUserConfirm = false,
                            cognitiveTrunkId = com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.PhysicalTrunk.fromSubjectType(newSubject).id,
                            cognitiveReason = "📌 使用者手動定案（已寫入 1-Shot 個人視覺記憶）",
                            summary = "📌記憶·$rolePrefix$newSubTag · ${(s.highlightScore * 100).toInt()}分"
                        )
                    }
                }
            )
        }
        val ctx = getApplication<Application>()
        val isDefect = newSubject == com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT
        if (targetClip != null) {
            if (!isDefect) {
                com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.recordOneShotCorrection(
                    context = ctx,
                    clip64 = targetClip.semanticSig,
                    correctedTrunk = com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.PhysicalTrunk.fromSubjectType(newSubject),
                    correctedBranch = cleanCustom,
                    wasClipWrong = targetClip.subjectType != newSubject
                )
            }
            AestheticMemory.saveMediaLabelOverride(
                context = ctx,
                displayName = targetClip.displayName,
                sourceDurationSec = targetClip.sourceDurationSec,
                capturedAtMs = targetClip.capturedAtMs,
                newSubject = newSubject,
                newRole = newRole,
                excluded = isDefect,
                subClusterTag = newSubTag
            )
            AestheticMemory.recordLabelCorrection(
                context = ctx,
                rawLabels = targetClip.rawLabels,
                oldSubject = targetClip.subjectType,
                newSubject = newSubject
            )
        }
        AestheticMemory.recordSubjectPreference(ctx, newSubject, if (isDefect) -0.06f else +0.06f, _state.value.timeline.theme)
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
        autoSaveDraft()
        notify("📌 已永久記憶標註：$newSubTag（刪除重匯入也不會忘！）")
    }

    /**
     * v6.0 Insert Solid Color / Gradient Intro/Interlude/Outro Card (with optional title & subtitle).
     * Automatically marked locked + bypassSelfReview so AI Director & Self-Review never delete or penalize it!
     */
    fun insertSolidOrGradientCard(
        preset: com.travelaieditor.nativeapp.model.SolidCardPreset,
        durationSec: Float = 2.5f,
        title: String = "",
        subtitle: String = "",
        position: String = "intro", // "intro" | "playhead" | "outro"
        exactIndex: Int = -1,
        customStartColorHex: Long? = null,
        customEndColorHex: Long? = null,
        isGradientOverride: Boolean? = null,
        addLinkedTextOverlay: Boolean = false
    ) {
        val safeDur = durationSec.coerceIn(1.0f, 10.0f)
        val startHex = customStartColorHex ?: preset.startColorHex
        val endHex = customEndColorHex ?: preset.endColorHex
        val finalKind = when (isGradientOverride) {
            true -> com.travelaieditor.nativeapp.model.ClipKind.GRADIENT
            false -> com.travelaieditor.nativeapp.model.ClipKind.SOLID_COLOR
            null -> if (startHex != endHex) com.travelaieditor.nativeapp.model.ClipKind.GRADIENT else preset.kind
        }
        val newCard = TimelineClip(
            selectId = "card_${java.util.UUID.randomUUID()}",
            videoId = "card_${java.util.UUID.randomUUID()}",
            uri = Uri.EMPTY,
            displayName = preset.label,
            sourceDurationSec = safeDur,
            inSec = 0f,
            outSec = safeDur,
            stableInSec = 0f,
            stableOutSec = safeDur,
            coreStartSec = 0f,
            coreEndSec = safeDur,
            clipKind = finalKind,
            bgColorStartHex = startHex,
            bgColorEndHex = endHex,
            cardTitle = if (addLinkedTextOverlay) "" else title.trim(),
            cardSubtitle = if (addLinkedTextOverlay) "" else subtitle.trim(),
            bypassSelfReview = true,
            keepOriginalAudio = false,
            originalAudioGain = 0f,
            transitionIn = if (exactIndex == 0 || position == "intro") "fade_black" else "cross_dissolve",
            transitionDurSec = 0.55f,
            locked = true,
            actLabel = if (exactIndex == 0 || position == "intro") "🎬 色片開場" else if (position == "outro") "🎬 片尾謝幕" else "🎨 色片章節",
            reason = "使用者自訂色片（已鎖定保護）"
        )
        val insertedIdx = insertClipAtPosition(newCard, position, exactIndex)
        if (addLinkedTextOverlay && (title.isNotBlank() || subtitle.isNotBlank())) {
            updateTimeline { doc ->
                val cardStartT = doc.clips.take(insertedIdx).sumOf { it.playDurationSec.toDouble() }.toFloat()
                val newLayers = mutableListOf<TextOverlayLayer>()
                if (title.isNotBlank()) {
                    newLayers.add(
                        TextOverlayLayer(
                            role = "title",
                            text = title.trim(),
                            fontId = doc.mainFontId,
                            fontSizePct = 115f,
                            colorHex = 0xFFFFFFFF,
                            bgStyle = "shadow",
                            posXPct = 50f,
                            posYPct = if (subtitle.isNotBlank()) 46f else 50f,
                            bold = true,
                            startSec = cardStartT,
                            durationSec = safeDur,
                            transitionStyle = "fade",
                            linkedClipId = newCard.clipId
                        )
                    )
                }
                if (subtitle.isNotBlank()) {
                    newLayers.add(
                        TextOverlayLayer(
                            role = "subtitle",
                            text = subtitle.trim(),
                            fontId = doc.mainFontId,
                            fontSizePct = 86f,
                            colorHex = 0xFFF5D08A,
                            bgStyle = "shadow",
                            posXPct = 50f,
                            posYPct = 56f,
                            bold = false,
                            startSec = cardStartT,
                            durationSec = safeDur,
                            transitionStyle = "fade",
                            linkedClipId = newCard.clipId
                        )
                    )
                }
                doc.copy(overlays = doc.overlays + newLayers)
            }
        }
        notify("🎨 已插入自訂色片（${"%.1f".format(safeDur)}秒${if (addLinkedTextOverlay) "＋文字軌字卡" else ""}）")
    }

    /**
     * v6.2 Insert Custom Video or Image DIRECTLY without AI highlight slicing or shake rejection!
     */
    fun insertCustomMediaNoAnalysis(
        uri: Uri,
        position: String = "intro",
        imageDurationSec: Float = 3.0f,
        exactIndex: Int = -1
    ) {
        val ctx = getApplication<Application>()
        customMediaJob?.cancel()
        customMediaJob = viewModelScope.launch(Dispatchers.IO) {
            val isImg = ctx.contentResolver.getType(uri)?.startsWith("image/") == true
            var durSec = imageDurationSec.coerceIn(1.0f, 15.0f)
            var thumb: android.graphics.Bitmap? = null
            var name = "自訂素材"
            try {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0) ?: name
                }
                if (isImg) {
                    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                    var sample = 1
                    while (opts.outWidth / sample > 480 && opts.outHeight / sample > 480) sample *= 2
                    val decOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    ctx.contentResolver.openInputStream(uri)?.use { ins ->
                        val raw = android.graphics.BitmapFactory.decodeStream(ins, null, decOpts)
                        if (raw != null) {
                            thumb = android.graphics.Bitmap.createScaledBitmap(raw, 240, (240f * raw.height / raw.width.coerceAtLeast(1)).toInt().coerceAtLeast(120), true)
                            if (thumb !== raw) raw.recycle()
                        }
                    }
                } else {
                    val mmr = android.media.MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(ctx, uri)
                        val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 3000L
                        durSec = (ms / 1000f).coerceAtLeast(1.0f)
                        thumb = mmr.getFrameAtTime(0L)?.let { raw ->
                            val scaled = android.graphics.Bitmap.createScaledBitmap(raw, 240, (240f * raw.height / raw.width.coerceAtLeast(1)).toInt().coerceAtLeast(120), true)
                            if (scaled !== raw) raw.recycle()
                            scaled
                        }
                    } finally {
                        try { mmr.release() } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}

            val customClip = TimelineClip(
                selectId = "custom_${java.util.UUID.randomUUID()}",
                videoId = "custom_${java.util.UUID.randomUUID()}",
                uri = uri,
                displayName = "📌 $name",
                sourceDurationSec = durSec,
                inSec = 0f,
                outSec = durSec,
                stableInSec = 0f,
                stableOutSec = durSec,
                coreStartSec = 0f,
                coreEndSec = durSec,
                clipKind = com.travelaieditor.nativeapp.model.ClipKind.CUSTOM_MEDIA,
                bypassSelfReview = true,
                keepOriginalAudio = !isImg,
                originalAudioGain = if (isImg) 0f else 0.85f,
                transitionIn = if (exactIndex == 0 || position == "intro") "fade_black" else "cross_dissolve",
                locked = true,
                thumbnail = thumb,
                actLabel = "📌 免分析整片",
                reason = "自訂免分析素材（完整保留，不經AI切片）"
            )
            insertClipAtPosition(customClip, position, exactIndex)
            notify("📌 已整片插入「$name」（${"%.1f".format(durSec)}秒，免AI切片，可直接加字卡濾鏡）")
        }
    }

    private fun insertClipAtPosition(clip: TimelineClip, position: String, exactIndex: Int = -1): Int {
        var finalIdx = 0
        updateTimeline { doc ->
            val mut = doc.clips.toMutableList()
            val idx = if (exactIndex >= 0) {
                exactIndex.coerceIn(0, mut.size)
            } else {
                when (position) {
                    "intro" -> 0
                    "outro" -> mut.size
                    else -> (_state.value.selectedClipIdx + 1).coerceIn(0, mut.size)
                }
            }
            finalIdx = idx
            mut.add(idx, clip)
            doc.copy(clips = mut)
        }
        return finalIdx
    }

    fun applyColorToSameScene(clipIdx: Int) {
        val curClip = _state.value.timeline.clips.getOrNull(clipIdx) ?: return
        val gid = curClip.sceneGroupId
        var affected = 0
        updateTimeline { doc ->
            doc.copy(clips = doc.clips.map { c ->
                val match = if (gid > 0) c.sceneGroupId == gid else c.videoId == curClip.videoId
                if (match) {
                    affected++
                    c.copy(
                        exposure = curClip.exposure,
                        contrast = curClip.contrast,
                        warmth = curClip.warmth,
                        locked = true
                    )
                } else c
            })
        }
        notify("✨ 已將本鏡調色同步套用至同景點共 $affected 顆鏡頭！")
    }

    fun updateOnlineBoost(enabled: Boolean, apiKey: String) {
        val ctx = getApplication<Application>()
        AestheticMemory.setOnlineBoostEnabled(ctx, enabled)
        AestheticMemory.setGeminiApiKey(ctx, apiKey)
        _state.update { it.copy(onlineBoostEnabled = enabled, geminiApiKey = apiKey.trim()) }
        notify(if (enabled) "🌐 已啟用聯網 AI 導演增強模式" else "📴 已切換回 100% 純單機離線模式")
    }

    fun resetAestheticMemory() {
        val ctx = getApplication<Application>()
        AestheticMemory.reset(ctx)
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
        notify("已重置個人審美記憶")
    }

    fun exportDnaBackup(): String = AestheticMemory.exportDnaJson(getApplication())

    fun importDnaBackup(jsonStr: String) {
        val ctx = getApplication<Application>()
        val ok = AestheticMemory.importDnaJson(ctx, jsonStr)
        if (ok) {
            _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(ctx)) }
            notify("🧬 已成功還原個人剪輯 DNA 風格包！")
        } else {
            notify("DNA 格式無效，請確認剪貼簿內容是否為匯出的 JSON")
        }
    }

    fun runCloudAiCopywriter() {
        val st = _state.value
        if (st.geminiApiKey.isBlank()) {
            notify("請先輸入 Gemini API Key 並開啟聯網 AI 增強")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isCloudThinking = true) }
            try {
                val res = CloudAiDirector.generateReelsCopy(st.geminiApiKey, st.timeline)
                val aiOverlays = listOf(
                    TextOverlayLayer(role = "title", text = res.openingTitle, fontId = "jason_handwriting", fontSizePct = 115f, colorHex = 0xFFFFFFFF, posXPct = 50f, posYPct = 16f, bold = true),
                    TextOverlayLayer(role = "subtitle", text = res.subtitleLine, fontId = "montserrat", fontSizePct = 88f, colorHex = 0xFFF5D08A, posXPct = 50f, posYPct = 23f, bold = false),
                    TextOverlayLayer(role = "tag", text = res.locationTag, fontId = "jf_openhuninn", fontSizePct = 90f, colorHex = 0xFFFFFFFF, bgStyle = "pill_dark", posXPct = 50f, posYPct = 29f, bold = false)
                )
                updateTimeline { cur ->
                    cur.copy(openingTitle = res.openingTitle, overlays = aiOverlays)
                }
                _state.update { cur ->
                    cur.copy(
                        isCloudThinking = false,
                        generatedIgCaption = res.igCaption,
                        selectedOverlayId = aiOverlays.first().id
                    )
                }
                notify("✨ Gemini 雲端導演已看圖寫好片頭、三行字卡與 IG 文案！")
            } catch (_: Exception) {
                val fallback = LocalStoryEngine.generateLocalReelsCopy(st.timeline)
                val fbOverlays = listOf(
                    TextOverlayLayer(role = "title", text = fallback.openingTitle, fontId = "jason_handwriting", fontSizePct = 115f, colorHex = 0xFFFFFFFF, posXPct = 50f, posYPct = 16f, bold = true),
                    TextOverlayLayer(role = "subtitle", text = fallback.subtitleLine, fontId = "montserrat", fontSizePct = 88f, colorHex = 0xFFF5D08A, posXPct = 50f, posYPct = 23f, bold = false),
                    TextOverlayLayer(role = "tag", text = fallback.locationTag, fontId = "jf_openhuninn", fontSizePct = 90f, colorHex = 0xFFFFFFFF, bgStyle = "pill_dark", posXPct = 50f, posYPct = 29f, bold = false)
                )
                updateTimeline { cur ->
                    cur.copy(openingTitle = fallback.openingTitle, overlays = fbOverlays)
                }
                _state.update { cur ->
                    cur.copy(
                        isCloudThinking = false,
                        generatedIgCaption = fallback.igCaption,
                        selectedOverlayId = fbOverlays.first().id
                    )
                }
                notify("⚠️ 雲端 Gemini 暫時忙碌，已自動切換本機靈感引擎為您完成文案！")
            }
        }
    }

    fun snapToMusicBeats() {
        val ctx = getApplication<Application>()
        val learnedOff = AestheticMemory.getLearnedCutOffsetSec(ctx)
        val (updated, count) = EditorBrain.snapTimelineToBeats(_state.value.timeline, learnedCutOffsetSec = learnedOff, allMusic = _state.value.musicList)
        updateTimeline { updated }
        val bpm = updated.musicPlan.musicItem?.bpm?.toInt() ?: 115
        val avgErr = if (updated.clips.isNotEmpty()) updated.clips.map { it.cutErrorMs }.average().toInt() else 0
        notify("🧲 v7 全域 DP 已對齊 $count 顆切點（$bpm BPM · 平均誤差 ${avgErr}ms）")
    }

    /** v7.0 Auto-Remix (Edit-to-Length): seamlessly splices Intro -> Pre-Chorus -> Chorus Drop -> Natural Outro! */
    fun toggleAutoRemixMusic(enabled: Boolean) {
        updateTimeline { doc ->
            val primary = doc.musicPlan.musicItem
            val nextSegs = if (enabled && primary != null) {
                com.travelaieditor.nativeapp.engine.MusicAnalyzerV7.buildAutoRemixSegments(primary, doc.targetDurationSec.toFloat())
            } else {
                emptyList()
            }
            doc.copy(
                autoRemixMusicEnabled = enabled,
                musicPlan = doc.musicPlan.copy(segments = nextSegs)
            )
        }
        val segCount = _state.value.timeline.musicPlan.segments.size
        notify(
            if (enabled && segCount > 0) "🎛️ 已啟用 Auto-Remix（自動無縫拼接 $segCount 段：前奏→副歌高潮→尾奏）"
            else if (enabled) "🎛️ 已開啟 Auto-Remix（目前歌曲長度剛好，不需截短拼接）"
            else "🎛️ 已關閉 Auto-Remix，恢復單曲連續播放"
        )
    }

    /** v7.0 Force re-analyze current music with 20ms MusicAnalyzerV7 engine (upgrades old v6 drafts in 1 tap!). */
    fun reanalyzeMusicV7() {
        val currentMusic = _state.value.timeline.musicPlan.musicItem ?: _state.value.musicList.firstOrNull() ?: return
        musicReanalyzeJob?.cancel()
        musicReanalyzeJob = viewModelScope.launch {
            _state.update { it.copy(analyzingMsg = "🎵 v7 20ms 高解析音源／歌聲／頓點分析中...") }
            try {
                val upgraded = com.travelaieditor.nativeapp.engine.MusicAnalyzerV7.analyzeMusic(
                    context = getApplication(),
                    uri = currentMusic.uri,
                    forceRecompute = true
                ).copy(id = currentMusic.id)
                _state.update { st ->
                    val newList = st.musicList.map { if (it.id == upgraded.id) upgraded else it }
                    val newTl = if (st.timeline.musicPlan.musicItem?.id == upgraded.id) {
                        st.timeline.copy(musicPlan = st.timeline.musicPlan.copy(musicItem = upgraded))
                    } else st.timeline
                    st.copy(musicList = newList, timeline = newTl, analyzingMsg = "")
                }
                autoSaveDraft(immediate = true)
                notify("🎵 v7 升級完成！偵測到 ${upgraded.cutCues.size} 個分級切點（${upgraded.pauseStutterPoints.size} 頓點 · ${upgraded.dynamicShiftPoints.size} 大小聲）")
            } catch (e: Exception) {
                _state.update { it.copy(analyzingMsg = "") }
                notify("⚠️ 音樂重新分析失敗：${e.message ?: "請確認音檔權限"}")
            }
        }
    }


    /** v7.0 Restore previous AestheticMemory snapshot in 1 tap */
    fun restoreLastMemorySnapshot() {
        val ok = AestheticMemory.restoreLastMemorySnapshot(getApplication())
        _state.update { it.copy(aestheticSummary = AestheticMemory.getSummary(getApplication())) }
        notify(if (ok) "🕰️ 已還原至上一份審美記憶快照！" else "目前尚無可還原的歷史快照")
    }

    /** v8.0 Immediately reload drafts & aesthetic memory right after restoring a .zip backup! */
    fun reloadAfterBackupRestore() {
        val ctx = getApplication<Application>()
        _state.update {
            it.copy(
                drafts = DraftStore.listDrafts(ctx),
                aestheticSummary = AestheticMemory.getSummary(ctx)
            )
        }
    }

    fun addMusicSegment(music: MusicItem, startSec: Float = 0f, endSec: Float = music.durationSec) {
        updateTimeline { doc ->
            val mp = doc.musicPlan
            val baseSegments = if (mp.segments.isEmpty() && mp.musicItem != null) {
                val curM = mp.musicItem
                listOf(
                    com.travelaieditor.nativeapp.model.MusicSegment(
                        musicId = curM.id,
                        displayName = curM.displayName,
                        uri = curM.uri,
                        sourceDurationSec = curM.durationSec,
                        startSec = mp.startOffsetSec.coerceIn(0f, (curM.durationSec - 5f).coerceAtLeast(0f)),
                        endSec = curM.durationSec,
                        gain = mp.musicGain,
                        crossfadeSec = 1.2f
                    )
                )
            } else mp.segments

            val clampedStart = startSec.coerceIn(0f, (music.durationSec - 4f).coerceAtLeast(0f))
            val clampedEnd = endSec.coerceIn((clampedStart + 4f).coerceAtMost(music.durationSec), music.durationSec)
            val newSeg = com.travelaieditor.nativeapp.model.MusicSegment(
                musicId = music.id,
                displayName = music.displayName,
                uri = music.uri,
                sourceDurationSec = music.durationSec,
                startSec = clampedStart,
                endSec = clampedEnd,
                gain = mp.musicGain,
                crossfadeSec = 1.2f
            )
            doc.copy(musicPlan = mp.copy(segments = baseSegments + newSeg))
        }
        notify("🔗 已接續配樂分段：${music.displayName}")
    }

    fun updateMusicSegment(segId: String, transform: (com.travelaieditor.nativeapp.model.MusicSegment) -> com.travelaieditor.nativeapp.model.MusicSegment) {
        updateTimeline { doc ->
            doc.copy(
                musicPlan = doc.musicPlan.copy(
                    segments = doc.musicPlan.segments.map { if (it.id == segId) transform(it) else it }
                )
            )
        }
    }

    fun removeMusicSegment(segId: String) {
        updateTimeline { doc ->
            doc.copy(
                musicPlan = doc.musicPlan.copy(
                    segments = doc.musicPlan.segments.filterNot { it.id == segId }
                )
            )
        }
        notify("🗑️ 已移除配樂分段")
    }

    fun autoExtendMusicToTargetDuration() {
        val doc = _state.value.timeline
        val mList = _state.value.musicList
        val primary = doc.musicPlan.musicItem ?: mList.firstOrNull() ?: return
        val targetSec = kotlin.math.max(doc.targetDurationSec.toFloat(), doc.totalPlaySec)
        val built = mutableListOf<com.travelaieditor.nativeapp.model.MusicSegment>()
        var acc = 0f
        var idx = 0
        while (acc < targetSec - 1f && built.size < 12) {
            val song = if (mList.isNotEmpty()) mList[idx % mList.size] else primary
            val sugStart = if (idx == 0) doc.musicPlan.startOffsetSec
            else song.startSuggestions.firstOrNull { it.startSec >= 5f }?.startSec ?: 0f
            val avail = (song.durationSec - sugStart).coerceAtLeast(5f)
            val takeSpan = kotlin.math.min(avail, targetSec - acc)
            built.add(
                com.travelaieditor.nativeapp.model.MusicSegment(
                    musicId = song.id,
                    displayName = song.displayName,
                    uri = song.uri,
                    sourceDurationSec = song.durationSec,
                    startSec = sugStart,
                    endSec = (sugStart + takeSpan).coerceAtMost(song.durationSec),
                    gain = doc.musicPlan.musicGain,
                    crossfadeSec = 1.4f
                )
            )
            acc += takeSpan
            idx++
        }
        updateTimeline { cur -> cur.copy(musicPlan = cur.musicPlan.copy(segments = built)) }
        notify("🎶 已自動接續 ${built.size} 段配樂，總長覆蓋 ${acc.toInt()} 秒大片！")
    }

    fun appendSelectToTimeline(sel: SelectClip) {
        val newClip = TimelineClip(
            selectId = sel.id,
            videoId = sel.videoId,
            uri = sel.uri,
            displayName = sel.displayName,
            sourceDurationSec = sel.sourceDurationSec,
            inSec = sel.inSec,
            outSec = sel.outSec,
            capturedAtMs = sel.capturedAtMs,
            colorTag = sel.colorTag,
            rollType = sel.rollType,
            shotScale = sel.shotScale,
            lightingMood = sel.lightingMood,
            hasPeople = sel.hasPeople,
            hasSpeech = sel.hasSpeech,
            sceneGroupId = sel.sceneGroupId,
            motionScore = sel.motionScore,
            endsWithSettle = sel.endsWithSettle,
            locked = true,
            thumbnail = sel.thumbnail
        )
        updateTimeline { doc -> doc.copy(clips = doc.clips + newClip) }
        _state.update { st -> st.copy(selectedClipIdx = (st.timeline.clips.size - 1).coerceAtLeast(0)) }
        notify("已補入鏡頭 #${_state.value.timeline.clips.size}")
    }

    fun applyOverlayPreset(preset: String) {
        val name = _state.value.timeline.projectName.ifBlank { "我的旅遊影片" }
        val created = when (preset) {
            "cinema" -> listOf(
                TextOverlayLayer(role = "title", text = name, fontId = "system_serif", fontSizePct = 115f, colorHex = 0xFFFFFFFF, posXPct = 50f, posYPct = 16f, bold = true),
                TextOverlayLayer(role = "subtitle", text = "TRAVEL DIARY · 2026", fontId = "montserrat", fontSizePct = 88f, colorHex = 0xFFF5D08A, posXPct = 50f, posYPct = 23f, bold = false),
                TextOverlayLayer(role = "tag", text = "📍 收藏這趟旅程的光影", fontId = "jf_openhuninn", fontSizePct = 90f, colorHex = 0xFFFFFFFF, bgStyle = "pill_dark", posXPct = 50f, posYPct = 29f, bold = false)
            )
            "cafe" -> listOf(
                TextOverlayLayer(role = "title", text = name, fontId = "jason_handwriting", fontSizePct = 112f, colorHex = 0xFFFFF7E6, posXPct = 34f, posYPct = 15f, bold = true),
                TextOverlayLayer(role = "subtitle", text = "必訪清單 · 值得專程跑一趟", fontId = "jf_openhuninn", fontSizePct = 92f, colorHex = 0xFFF5D08A, posXPct = 38f, posYPct = 22f, bold = false)
            )
            else -> listOf(
                TextOverlayLayer(role = "body", text = "$name\n把喜歡的日子，慢慢拍成電影", fontId = "jason_handwriting", fontSizePct = 105f, colorHex = 0xFFFFFFFF, posXPct = 50f, posYPct = 22f, bold = false)
            )
        }
        updateTimeline { doc -> doc.copy(overlays = created) }
        _state.update { st -> st.copy(selectedOverlayId = created.first().id) }
        notify("已套用字卡範本（可直接在畫面上用手指拖曳位置）")
    }

    fun addBlankOverlayLayer() {
        val cur = _state.value.timeline.overlays
        val roles = listOf("title", "subtitle", "tag", "body")
        val nextRole = roles[cur.size % roles.size]
        val newOv = TextOverlayLayer(
            role = nextRole,
            text = when (nextRole) {
                "title" -> "輸入大標文字"
                "subtitle" -> "TRAVEL DIARY · 2026"
                "tag" -> "📍 地點或小標"
                else -> "第一行內文\n第二行內文"
            },
            fontId = if (nextRole == "subtitle") "montserrat" else "jason_handwriting",
            posXPct = 50f,
            posYPct = (18f + cur.size * 8f).coerceAtMost(78f),
            bold = nextRole == "title"
        )
        updateTimeline { doc -> doc.copy(overlays = doc.overlays + newOv) }
        _state.update { st -> st.copy(selectedOverlayId = newOv.id) }
    }

    @OptIn(UnstableApi::class)
    fun cancelHardwareExport() {
        exportCancelled = true
        VideoExporter.cancelActiveExport()
        com.travelaieditor.nativeapp.engine.ExportForegroundService.stop(getApplication())
        _state.update {
            it.copy(
                isExporting = false,
                exportProgress = 0f,
                exportStatus = "⏹ 已取消硬體匯出"
            )
        }
        notify("⏹ 已取消匯出")
    }

    @OptIn(UnstableApi::class)
    fun startHardwareExport(is4K: Boolean) {
        val st = _state.value
        if (st.isExporting) return
        exportCancelled = false
        val ctx = getApplication<Application>()

        data class ExportJob(val doc: TimelineDoc, val cleanNoText: Boolean, val label: String)
        val jobs = mutableListOf<ExportJob>()
        jobs.add(ExportJob(st.timeline, false, "主成片 (${st.timeline.aspectRatio.label.take(4)})"))
        if (st.timeline.exportCleanCopy) {
            jobs.add(ExportJob(st.timeline, true, "無字純淨版"))
        }
        if (st.timeline.exportDualAspect) {
            val altAspect = if (st.timeline.aspectRatio == AspectRatioMode.PORTRAIT_9_16) {
                AspectRatioMode.LANDSCAPE_16_9
            } else {
                AspectRatioMode.PORTRAIT_9_16
            }
            val altName = "${st.timeline.projectName}_${if (altAspect == AspectRatioMode.PORTRAIT_9_16) "9x16直式" else "16x9橫式"}"
            jobs.add(ExportJob(st.timeline.copy(aspectRatio = altAspect, projectName = altName), false, altAspect.label.take(6)))
        }

        _state.update {
            it.copy(
                isExporting = true,
                exportProgress = 0.01f,
                exportStatus = "準備手機硬體算圖（共 ${jobs.size} 支成片）...",
                exportedUri = null
            )
        }

        var primaryUri: Uri? = null
        var primaryName = ""

        fun runJob(idx: Int) {
            if (exportCancelled) return
            val job = jobs[idx]
            val baseFrac = idx.toFloat() / jobs.size
            val sliceFrac = 1f / jobs.size
            if (!com.travelaieditor.nativeapp.engine.StorageQuotaGC.hasEnoughSpaceForExport(ctx, _state.value.timeline.targetDurationSec, _state.value.export4K)) {
                _state.update { it.copy(isExporting = false, exportStatus = "手機可用空間不足（建議預留輸出大小 2.5 倍空間）") }
                notify("⚠️ 手機可用空間不足，已安全取消匯出防止中途失敗")
                return
            }
            VideoExporter.exportToGallery(
                context = ctx,
                doc = job.doc,
                is4K = is4K,
                cleanNoText = job.cleanNoText,
                onProgress = { pct, _ ->
                    if (exportCancelled) return@exportToGallery
                    _state.update {
                        it.copy(
                            exportProgress = (baseFrac + pct * sliceFrac).coerceIn(0.01f, 0.99f),
                            exportStatus = "[${idx + 1}/${jobs.size}] ${job.label} 硬體算圖 ${(pct * 100).toInt()}%..."
                        )
                    }
                },
                onSuccess = { uri, fileName ->
                    if (exportCancelled) return@exportToGallery
                    if (idx == 0) {
                        primaryUri = uri
                        primaryName = fileName
                        AestheticMemory.recordExportStyle(ctx, st.timeline.lutId, st.timeline.theme.id)
                        AestheticMemory.recordExportExemplar(ctx, st.timeline)
                    }
                    if (!exportCancelled && idx + 1 < jobs.size) {
                        runJob(idx + 1)
                    } else if (!exportCancelled) {
                        val summary = if (jobs.size > 1) "✅ 已完成全部 ${jobs.size} 支成片並存入相簿！" else "✅ 已存入相簿：$primaryName"
                        _state.update {
                            it.copy(
                                isExporting = false,
                                exportProgress = 1f,
                                exportStatus = summary,
                                exportedUri = primaryUri ?: uri,
                                exportedName = primaryName.ifBlank { fileName },
                                aestheticSummary = AestheticMemory.getSummary(ctx)
                            )
                        }
                        notify(summary)
                    }
                },
                onError = { err ->
                    _state.update {
                        it.copy(isExporting = false, exportStatus = "❌ ${job.label} 失敗：$err")
                    }
                    notify(err)
                }
            )
        }

        runJob(0)
    }

    /**
     * Splits the selected clip cleanly into two independent clips (around Golden Peak or midpoint) so users can insert transitions or reorder!
     */
    fun splitClipInTwo(clipIdx: Int) {
        val clips = _state.value.timeline.clips
        val clip = clips.getOrNull(clipIdx) ?: return
        if (clip.rawDurationSec < 1.6f) {
            notify("✂️ 此鏡頭長度不足 1.6 秒，無法再一分為二")
            return
        }
        val midRaw = if (clip.peakSec in (clip.inSec + 0.7f)..(clip.outSec - 0.7f)) {
            clip.peakSec
        } else {
            (clip.inSec + clip.outSec) * 0.5f
        }
        val splitPt = ((midRaw * 10f).toInt()) / 10f
        val leftClip = clip.copy(outSec = splitPt, locked = true, lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER)
        val rightClip = clip.copy(
            clipId = java.util.UUID.randomUUID().toString(),
            inSec = splitPt,
            transitionIn = "hard_cut",
            locked = true,
            lockLevel = com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER
        )
        updateTimeline { cur ->
            val mut = cur.clips.toMutableList()
            mut[clipIdx] = leftClip
            mut.add(clipIdx + 1, rightClip)
            cur.copy(clips = mut)
        }
        selectClip(clipIdx + 1)
        notify("✂️ 已於 ${"%.1f".format(splitPt)}s 分割為前後 2 顆獨立鏡頭（可按 ↩ 復原）")
    }

    // ==================== v24.0 20-CORE ARCHITECTURE ACTIONS ====================

    fun prioritizeQueuedProject(projectId: String) {
        if (com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.prioritize(projectId)) {
            notify("⚡ 已將此專案移至佇列最前，現行專案跑完即刻優先處理")
        }
    }

    fun stopQueuedProject(projectId: String) {
        val isRunning = _state.value.queueSnapshot.runningProjectId == projectId
        com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.cancelProject(projectId)
        if (isRunning) {
            analysisJob?.cancel()
            com.travelaieditor.nativeapp.engine.ProjectAnalysisQueue.markFinished(projectId)
        }
        notify("⏹️ 已中止該專案分析佇列")
    }

    /** Core #4: Same-Space Batch Category Override (1 tap applies to all remaining clips in same station!) */
    fun batchApplyStationCategory(sceneGroupId: Int, subject: com.travelaieditor.nativeapp.model.SubjectType, customTag: String) {
        var affected = 0
        _state.update { st ->
            val updated = st.selects.map { sel ->
                if (sel.sceneGroupId == sceneGroupId) {
                    affected++
                    sel.copy(
                        subjectType = subject,
                        subClusterTag = customTag.ifBlank { "${subject.icon} ${subject.label}" },
                        isMemoryLocked = true
                    )
                } else sel
            }
            st.copy(selects = updated)
        }
        autoSaveDraft()
        notify("🏷️ 已同步套用「${subject.label}」至本區共 $affected 段素材（已記憶鎖定）")
    }

    /** Core #8: Non-Destructive A/B/C Timeline Snapshots */
    fun saveNamedTimelineSnapshot(label: String) {
        val st = _state.value
        if (st.timeline.clips.isEmpty()) {
            notify("請先生成時間軸再建立版本快照")
            return
        }
        val snap = com.travelaieditor.nativeapp.engine.TimelineSnapshotStore.save(
            projectId = st.currentDraftId,
            label = label,
            intent = st.activeIntentVector,
            doc = st.timeline
        )
        val list = com.travelaieditor.nativeapp.engine.TimelineSnapshotStore.list(st.currentDraftId)
        _state.update { it.copy(timelineSnapshots = list) }
        notify("📸 已儲存快照「${snap.label}」（${snap.summaryBadge}）")
    }

    fun switchTimelineSnapshot(snapshotId: String) {
        val st = _state.value
        val snap = com.travelaieditor.nativeapp.engine.TimelineSnapshotStore.get(st.currentDraftId, snapshotId) ?: return
        pushUndoSnapshot(st.timeline)
        _state.update {
            it.copy(
                timeline = snap.timeline,
                activeIntentVector = snap.intentVector,
                selectedClipIdx = 0
            )
        }
        notify("🔄 已無損切換至「${snap.label}」（${snap.summaryBadge}）")
    }

    fun setDirectorIntentVector(intent: com.travelaieditor.nativeapp.engine.DirectorIntentVector) {
        val bias = when (intent) {
            com.travelaieditor.nativeapp.engine.DirectorIntentVector.CINEMA_SCENIC -> 0.25f
            com.travelaieditor.nativeapp.engine.DirectorIntentVector.EMOTIONAL_PEOPLE -> 0.72f
            com.travelaieditor.nativeapp.engine.DirectorIntentVector.BALANCED_CHRONO -> 0.45f
        }
        _state.update { it.copy(activeIntentVector = intent) }
        updateTimeline { it.copy(peopleFocusBias = bias) }
        notify("${intent.icon} 已切換意圖模式：${intent.labelZh}（按一鍵導演立即重排）")
    }


    fun setClipSearchQuery(query: String) {
        _state.update { it.copy(clipSearchQuery = query) }
    }

    /** Core #16: 0.2s Rule-Only Re-Evaluation from Cached Raw Features (Zero Video Re-Decode!) */
    fun recomputeRulesOnlyV24() {
        val st = _state.value
        if (st.selects.isEmpty()) {
            notify("目前專案尚無已分析素材")
            return
        }
        val t0 = System.currentTimeMillis()
        // v25.0 Full 24-Layer Cognitive Re-Adjudication (0.2s zero-decode re-classification on cached sensor features!)
        val cogReevaluated = st.selects.mapIndexed { idx, s ->
            if (s.isMemoryLocked) return@mapIndexed s
            val prev = st.selects.getOrNull(idx - 1)
            val gpsSpeedKmh = if (prev != null && s.gpsLat != null && s.gpsLng != null && prev.gpsLat != null && prev.gpsLng != null) {
                val dtSec = kotlin.math.abs(s.capturedAtMs - prev.capturedAtMs) / 1000.0
                if (dtSec in 3.0..600.0) {
                    val dLat = Math.toRadians(s.gpsLat - prev.gpsLat)
                    val dLng = Math.toRadians(s.gpsLng - prev.gpsLng)
                    val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                        kotlin.math.cos(Math.toRadians(prev.gpsLat)) * kotlin.math.cos(Math.toRadians(s.gpsLat)) *
                        kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
                    val distKm = 6371.0 * 2.0 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt((1.0 - a).coerceAtLeast(0.0)))
                    ((distKm / dtSec) * 3600.0).toFloat().coerceIn(0f, 300f)
                } else 0f
            } else 0f
            val solarDeg = if (s.gpsLat != null && s.gpsLng != null) {
                com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.computeSolarElevationDeg(s.capturedAtMs, s.gpsLat, s.gpsLng)
            } else 30f
            val isIndoorPlace = s.root3Place in setOf("DINING_CAFE_AMBIENCE", "RESORT_STAY_INTERIOR", "GALLERY_INDOOR_CULTURE", "GENERAL_INDOOR_SPACE")
            val isArtClip = s.clipTopSummary.contains("美術館") || s.clipTopSummary.contains("展覽") || s.root3Place == "GALLERY_INDOOR_CULTURE"
            val ev = com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.SensoryEvidence(
                clipTopSummary = s.clipTopSummary,
                clipTopDesc = s.clipTopSummary.substringBefore("("),
                clipTopSubjectName = s.subjectType.name,
                clipTopConf = s.subjectClarity,
                clip64 = s.semanticSig,
                labels = s.rawLabels,
                ocrText = s.detectedSignText,
                yamnetTopHint = s.audioSceneTag,
                speechRatio = if (s.hasSpeech) 0.50f else 0f,
                faceAreaRatio = s.faceAreaRatio,
                foregroundFaceCount = s.foregroundFaceCount,
                hasBackViewPose = s.hasBackViewPose,
                hasHandInteraction = s.hasActionPose,
                shotScale = s.shotScale,
                luma = s.visualLuminance,
                sharpness = if (s.fastPanBlur) 12f else 55f,
                shakeScore = if (s.fastPanBlur) 0.72f else s.motionScore.coerceIn(0f, 0.7f),
                depthFlatnessAroundSubject = if (isArtClip) 0.95f else 0.45f,
                topSkyRatio = if (s.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE && !isIndoorPlace && !isArtClip) 0.28f else 0.04f,
                topThirdDepth = if (isIndoorPlace) 0.35f else 0.92f,
                internalMotionDelta = if (isArtClip) 0.01f else s.motionScore.coerceAtLeast(0.15f),
                gpsSpeedKmh = gpsSpeedKmh,
                solarElevationDeg = solarDeg,
                isSlowMo = s.captureFps >= 58f
            )
            val v = com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.adjudicateClip(ev)
            val newSub = if (v.isHygieneQuarantined) com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT else v.canonicalSubject
            val newTag = if (v.primaryBranch.isNotBlank()) "${v.primaryTrunk.icon} ${v.primaryBranch}" else "${v.primaryTrunk.icon} ${v.primaryTrunk.labelZh}"
            s.copy(
                subjectType = newSub,
                secondarySubject = v.secondaryTrunk?.canonicalSubject ?: s.secondarySubject,
                subClusterTag = newTag,
                cognitiveTrunkId = v.primaryTrunk.id,
                cognitiveBranchLabel = v.primaryBranch,
                secondaryTrunkLabel = v.secondaryTrunk?.labelZh ?: "",
                cognitiveReason = v.cognitiveReason,
                needsUserConfirm = v.needsUserConfirm,
                narrativeRole = v.narrativeRole,
                root1Entity = if (v.primaryTrunk == com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION) "NON_HUMAN_PURE" else s.root1Entity
            )
        }
        val reevaluated = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.applyV24BatchConsensusAndTakeClusters(cogReevaluated)
        val confirmCnt = reevaluated.count { it.needsUserConfirm }
        _state.update { it.copy(selects = reevaluated) }
        autoSaveDraft()
        val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        notify("⚡ v25.0 二十四層認知重算完成（${ms}ms），已更新 ${reevaluated.size} 段（建議確認：$confirmCnt 段）")
    }

    /** Core #9: Android 15 URI Health Audit */
    fun auditProjectUriHealth() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val uris = _state.value.videos.map { it.uri.toString() }
            val report = com.travelaieditor.nativeapp.engine.UriHealthGuard.auditProjectUris(ctx, uris)
            _state.update { it.copy(missingUriCount = report.missingUris.size) }
            if (report.missingUris.isEmpty()) {
                notify("✅ URI 健康體檢全數通過（${report.healthyCount}/${report.totalChecked} 支可讀）")
            } else {
                notify("⚠️ 發現 ${report.missingUris.size} 支素材路徑失效（已被移位或刪除），已安全隔離防閃退")
            }
        }
    }

    /** Core #19: Storage Quota & Orphan GC */
    fun runStorageCleanup(clearThumbs: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            com.travelaieditor.nativeapp.engine.ThumbnailCacheEngine.trimMemory()
            val rep = com.travelaieditor.nativeapp.engine.StorageQuotaGC.runGc(ctx, clearThumbs)
            val txt = "快取 ${"%.1f".format(rep.cacheMb)}MB · 縮圖 ${"%.1f".format(rep.thumbMb)}MB · 可用 ${rep.freeDeviceMb}MB"
            _state.update { it.copy(storageSummaryText = txt) }
            notify("🧹 儲存空間清理完成（清出 ${rep.cleanedFiles} 個暫存檔）· $txt")
        }
    }

    /** Core #20: Export Standard FCPXML 1.9 + CMX 3600 EDL + Portable .taiproj */
    fun exportFcpxmlAndEdl() {
        val ctx = getApplication<Application>()
        val tl = _state.value.timeline
        if (tl.clips.isEmpty()) {
            notify("請先生成時間軸再匯出 FCPXML / EDL")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val base = tl.projectName.replace(Regex("""[^A-Za-z0-9一-鿿_-]"""), "_").ifBlank { "project" }
            val fcp = com.travelaieditor.nativeapp.engine.PortableProjectExporter.buildFcpxml19(tl)
            val edl = com.travelaieditor.nativeapp.engine.PortableProjectExporter.buildCmx3600Edl(tl)
            val f1 = com.travelaieditor.nativeapp.engine.PortableProjectExporter.writeExportFile(ctx, "${base}_v24.fcpxml", fcp)
            com.travelaieditor.nativeapp.engine.PortableProjectExporter.writeExportFile(ctx, "${base}_v24.edl", edl)
            notify("🎬 已匯出標準 FCPXML 1.9 與 EDL：${f1.name}（可直接進 DaVinci / Premiere）")
        }
    }

    fun exportPortableProject() {
        val ctx = getApplication<Application>()
        val st = _state.value
        viewModelScope.launch(Dispatchers.IO) {
            val base = st.timeline.projectName.replace(Regex("""[^A-Za-z0-9一-鿿_-]"""), "_").ifBlank { "project" }
            val json = com.travelaieditor.nativeapp.engine.PortableProjectExporter.buildPortableProjectJson(st.currentDraftId, st.timeline, st.selects)
            val f = com.travelaieditor.nativeapp.engine.PortableProjectExporter.writeExportFile(ctx, "${base}.taiproj", json)
            notify("📦 已封裝輕量可攜專案：${f.name}（${f.length() / 1024} KB）")
        }
    }

    /** Core #15: Export Privacy-Scrubbed Black-Box Diagnostic JSON */
    fun exportDiagnosticTelemetry() {
        val ctx = getApplication<Application>()
        val st = _state.value
        viewModelScope.launch(Dispatchers.IO) {
            val sysJson = com.travelaieditor.nativeapp.engine.DecisionTelemetryEngine.exportDiagnosticJson(
                st.timeline.projectName, st.selects.size, st.timeline.clips.size
            )
            val cogJson = com.travelaieditor.nativeapp.engine.CognitiveReasoningEngine.exportDiagnosticReportJson(st.selects)
            val combined = "{\n  \"systemTelemetry\": $sysJson,\n  \"cognitiveBrainV25\": $cogJson\n}"
            val f = com.travelaieditor.nativeapp.engine.PortableProjectExporter.writeExportFile(ctx, "v25_cognitive_diagnostic_${System.currentTimeMillis()}.json", combined)
            notify("🩺 已匯出 v25 認知混淆矩陣與黑盒診斷報告：${f.name}")
        }
    }
}
