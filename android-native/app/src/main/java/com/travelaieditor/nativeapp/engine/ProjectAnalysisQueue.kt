package com.travelaieditor.nativeapp.engine

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * CORE #1: Multi-Project Visible Background Analysis Queue (v24.0)
 * - 50ms optimistic project registration so Draft #2 NEVER appears empty/frozen while Draft #1 runs.
 * - Single-consumer sequential execution protecting Dimensity 9400 NPU & RAM.
 * - Supports Prioritize (move queued draft to head), Stop single project, and global live banner state.
 */
data class QueuedProjectTask(
    val projectId: String,
    val projectName: String,
    val uris: List<Uri>,
    val forceRecompute: Boolean = false,
    val replaceExisting: Boolean = false,
    val enqueuedAtMs: Long = System.currentTimeMillis()
)

data class QueueUiSnapshot(
    val runningProjectId: String = "",
    val runningProjectName: String = "",
    val doneCount: Int = 0,
    val totalCount: Int = 0,
    val statusDetail: String = "",
    val pendingTasks: List<QueuedProjectTask> = emptyList(),
    val thermalBadge: String = ""
) {
    val isActive: Boolean get() = runningProjectId.isNotBlank() || pendingTasks.isNotEmpty()
    val pendingCount: Int get() = pendingTasks.size
}

object ProjectAnalysisQueue {
    private val lock = Any()
    private val pending = ArrayDeque<QueuedProjectTask>()
    private var running: QueuedProjectTask? = null
    private val cancelledProjectIds = ConcurrentHashMap.newKeySet<String>()

    private val _snapshot = MutableStateFlow(QueueUiSnapshot())
    val snapshot: StateFlow<QueueUiSnapshot> = _snapshot.asStateFlow()

    fun enqueue(task: QueuedProjectTask): QueueUiSnapshot = synchronized(lock) {
        cancelledProjectIds.remove(task.projectId)
        // Merge if already queued for the same project
        val existingIdx = pending.indexOfFirst { it.projectId == task.projectId }
        if (existingIdx >= 0) {
            val prev = pending[existingIdx]
            val merged = prev.copy(
                uris = (prev.uris + task.uris).distinct(),
                forceRecompute = prev.forceRecompute || task.forceRecompute,
                replaceExisting = prev.replaceExisting || task.replaceExisting
            )
            pending[existingIdx] = merged
        } else {
            pending.addLast(task)
        }
        DecisionTelemetryEngine.recordEvent(
            "QUEUE",
            "enqueue(${task.projectName}, ${task.uris.size} clips) pending=${pending.size}"
        )
        publishLocked()
    }

    fun pollNext(): QueuedProjectTask? = synchronized(lock) {
        while (pending.isNotEmpty()) {
            val next = pending.removeFirst()
            if (next.projectId in cancelledProjectIds) {
                cancelledProjectIds.remove(next.projectId)
                continue
            }
            running = next
            publishLocked(done = 0, total = next.uris.size, detail = "啟動 6 階段全片精審...")
            return next
        }
        running = null
        publishLocked(done = 0, total = 0, detail = "")
        return null
    }

    fun updateProgress(projectId: String, done: Int, total: Int, detail: String) {
        synchronized(lock) {
            if (running?.projectId != projectId) return
            publishLocked(done = done, total = total, detail = detail)
        }
    }

    fun markFinished(projectId: String) = synchronized(lock) {
        if (running?.projectId == projectId) {
            running = null
        }
        cancelledProjectIds.remove(projectId)
        publishLocked(done = 0, total = 0, detail = "")
    }

    fun prioritize(projectId: String): Boolean = synchronized(lock) {
        val idx = pending.indexOfFirst { it.projectId == projectId }
        if (idx <= 0) return false
        val item = pending.removeAt(idx)
        pending.addFirst(item)
        DecisionTelemetryEngine.recordEvent("QUEUE", "prioritize(${item.projectName})")
        publishLocked()
        return true
    }

    fun cancelProject(projectId: String): Boolean = synchronized(lock) {
        cancelledProjectIds.add(projectId)
        val removedPending = pending.removeAll { it.projectId == projectId }
        val isRunning = running?.projectId == projectId
        DecisionTelemetryEngine.recordEvent("QUEUE", "cancelProject($projectId) running=$isRunning")
        publishLocked()
        return isRunning || removedPending
    }

    fun isCancelled(projectId: String): Boolean = projectId in cancelledProjectIds

    fun clearAll() = synchronized(lock) {
        running?.let { cancelledProjectIds.add(it.projectId) }
        pending.clear()
        running = null
        publishLocked(done = 0, total = 0, detail = "")
    }

    private fun publishLocked(
        done: Int = _snapshot.value.doneCount,
        total: Int = _snapshot.value.totalCount,
        detail: String = _snapshot.value.statusDetail
    ): QueueUiSnapshot {
        val r = running
        val thermal = ThermalMemoryWatchdog.currentLevel()
        val snap = QueueUiSnapshot(
            runningProjectId = r?.projectId.orEmpty(),
            runningProjectName = r?.projectName.orEmpty(),
            doneCount = if (r != null) done else 0,
            totalCount = if (r != null) total.coerceAtLeast(r.uris.size) else 0,
            statusDetail = if (r != null) detail else "",
            pendingTasks = pending.toList(),
            thermalBadge = if (thermal != ThermalMemoryWatchdog.ThrottleLevel.NORMAL) thermal.labelZh else ""
        )
        _snapshot.value = snap
        return snap
    }
}
