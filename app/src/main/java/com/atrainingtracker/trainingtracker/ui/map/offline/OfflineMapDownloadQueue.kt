/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.work.WorkInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persisted FIFO download queue item for [OfflineMapDownloadWorker] (`REQ-MAP-072.2`, `ATT-9773`).
 */
data class QueuedOfflineMapDownload(
    val regionId: String,
    val downloadUrl: String,
    val fileName: String,
    val expectedBytes: Long,
    val wifiOnly: Boolean,
    val enqueuedAtMs: Long,
    val workId: String = "",
    val activatedAtMs: Long = enqueuedAtMs,
    val displayName: String = ""
) {
    /** Epoch ms when this item became active (never earlier than [enqueuedAtMs]). */
    val effectiveActivatedAtMs: Long
        get() = if (activatedAtMs > 0L) maxOf(activatedAtMs, enqueuedAtMs) else enqueuedAtMs
}

/** Immutable snapshot of the serialized regional offline-map download queue (`ATT-9773`). */
data class OfflineMapDownloadQueueSnapshot(
    val active: QueuedOfflineMapDownload? = null,
    val pending: List<QueuedOfflineMapDownload> = emptyList()
)

/** Persistent, thread-safe 1-at-a-time FIFO queue coordinator for [OfflineMapDownloadWorker] (`REQ-MAP-072.2`). */
object OfflineMapDownloadQueue {
    const val PREFS_NAME = "offline_map_download_queue"
    private const val KEY_QUEUE_STATE_JSON = "queue_state_json"
    internal const val MISSING_ACTIVE_WORK_GRACE_MS = 10_000L

    sealed interface EnqueueOutcome {
        data class Started(val item: QueuedOfflineMapDownload) : EnqueueOutcome
        data class Queued(val item: QueuedOfflineMapDownload) : EnqueueOutcome
        data class AlreadyTracked(val item: QueuedOfflineMapDownload) : EnqueueOutcome
        data object Failed : EnqueueOutcome
    }

    sealed interface CancelOutcome {
        data class CancelledActive(
            val cancelled: QueuedOfflineMapDownload,
            val promoted: QueuedOfflineMapDownload?
        ) : CancelOutcome
        data class RemovedPending(val removed: QueuedOfflineMapDownload) : CancelOutcome
        data object NotInQueue : CancelOutcome
    }

    private val _queueFlow = MutableStateFlow(OfflineMapDownloadQueueSnapshot())

    @Volatile
    private var hydratedFromDisk = false

    private var claimGenerationCounter: Long = 0L
    private var inFlightActiveClaim: ClaimedStart? = null

    private data class ClaimedStart(val generation: Long, val item: QueuedOfflineMapDownload, val isPromotion: Boolean)

    private sealed interface EnqueuePhase1Result {
        data class Done(val outcome: EnqueueOutcome) : EnqueuePhase1Result
        data class StartClaim(val claim: ClaimedStart) : EnqueuePhase1Result
        data class QueuedWithPromote(
            val queued: QueuedOfflineMapDownload,
            val claim: ClaimedStart
        ) : EnqueuePhase1Result
    }

    @Volatile
    @VisibleForTesting
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    internal fun currentTimeMs(): Long = clockMs()

    fun observeQueue(context: Context?): StateFlow<OfflineMapDownloadQueueSnapshot> =
        _queueFlow.asStateFlow().also { ensureHydrated(context) }

    fun getSnapshot(context: Context?): OfflineMapDownloadQueueSnapshot {
        ensureHydrated(context)
        return _queueFlow.value
    }

    internal fun enqueueOrQueue(
        context: Context?,
        request: QueuedOfflineMapDownload,
        nowMs: Long = clockMs(),
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNow: (QueuedOfflineMapDownload) -> String?
    ): EnqueueOutcome = when (val phase1 = synchronized(this) { enqueuePhase1Locked(context, request, nowMs) }) {
        is EnqueuePhase1Result.Done -> phase1.outcome
        is EnqueuePhase1Result.StartClaim -> {
            val started = finalizeClaimedStart(context, phase1.claim, onStartNow, onCancelOrphan)
            if (started != null) EnqueueOutcome.Started(started) else EnqueueOutcome.Failed
        }
        is EnqueuePhase1Result.QueuedWithPromote -> {
            finalizeClaimedStart(context, phase1.claim, onStartNow, onCancelOrphan)
            EnqueueOutcome.Queued(phase1.queued)
        }
    }

    private fun enqueuePhase1Locked(
        context: Context?,
        request: QueuedOfflineMapDownload,
        nowMs: Long
    ): EnqueuePhase1Result {
        ensureHydratedLocked(context)
        val current = _queueFlow.value
        val existingPending = current.pending.firstOrNull { it.regionId == request.regionId }
        return when {
            current.active?.regionId == request.regionId ->
                EnqueuePhase1Result.Done(EnqueueOutcome.AlreadyTracked(current.active))
            existingPending != null ->
                EnqueuePhase1Result.Done(EnqueueOutcome.AlreadyTracked(existingPending))
            current.active == null && current.pending.isEmpty() -> {
                val activating = request.copy(workId = "", activatedAtMs = maxOf(request.enqueuedAtMs, nowMs))
                val claim = ClaimedStart(++claimGenerationCounter, activating, isPromotion = false)
                inFlightActiveClaim = claim
                _queueFlow.value = OfflineMapDownloadQueueSnapshot(active = activating, pending = emptyList())
                EnqueuePhase1Result.StartClaim(claim)
            }
            current.active == null -> {
                val queuedItem = request.copy(workId = "", activatedAtMs = 0L)
                val claim = claimHeadPendingLocked(context, current.pending + queuedItem, nowMs)!!
                EnqueuePhase1Result.QueuedWithPromote(queuedItem, claim)
            }
            else -> {
                val queuedItem = request.copy(workId = "", activatedAtMs = 0L)
                persistAndEmitLocked(context, current.copy(pending = current.pending + queuedItem))
                EnqueuePhase1Result.Done(EnqueueOutcome.Queued(queuedItem))
            }
        }
    }

    internal fun cancelRegion(
        context: Context?,
        regionId: String,
        nowMs: Long = clockMs(),
        onCancelActive: (QueuedOfflineMapDownload) -> Unit = {},
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): CancelOutcome {
        var cancelledActive: QueuedOfflineMapDownload? = null
        val immediateOutcome: CancelOutcome? = synchronized(this) {
            ensureHydratedLocked(context)
            val current = _queueFlow.value
            when {
                current.active?.regionId == regionId -> {
                    cancelledActive = current.active
                    inFlightActiveClaim = null
                    persistAndEmitLocked(context, OfflineMapDownloadQueueSnapshot(null, current.pending))
                    null
                }
                else -> current.pending.firstOrNull { it.regionId == regionId }?.let { removed ->
                    val updated = current.copy(pending = current.pending.filterNot { it.regionId == regionId })
                    persistAndEmitLocked(context, updated)
                    CancelOutcome.RemovedPending(removed)
                } ?: CancelOutcome.NotInQueue
            }
        }
        return immediateOutcome ?: run {
            val cancelled = cancelledActive!!
            onCancelActive(cancelled)
            val promoted = tryPromoteHeadPending(context, nowMs, onStartNext, onCancelOrphan)
            CancelOutcome.CancelledActive(cancelled, promoted)
        }
    }

    internal fun completeActiveAndPromoteNext(
        context: Context?,
        regionId: String,
        workId: String?,
        nowMs: Long = clockMs(),
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): QueuedOfflineMapDownload? {
        val claim: ClaimedStart? = synchronized(this) {
            ensureHydratedLocked(context)
            val current = _queueFlow.value
            val active = current.active
            val matches = active != null &&
                active.regionId == regionId &&
                (workId.isNullOrBlank() || active.workId.isBlank() || active.workId == workId)
            if (!matches) {
                null
            } else {
                inFlightActiveClaim = null
                claimHeadPendingLocked(context, current.pending, nowMs)
            }
        }
        return claim?.let { finalizeClaimedStart(context, it, onStartNext, onCancelOrphan) }
    }

    /** Self-heals finished/missing active items or promotes idle pending items (`ATT-9773`, `ATT-10232`). */
    internal fun reconcileWithWorkInfos(
        context: Context?,
        workInfos: List<WorkInfo>,
        nowMs: Long = clockMs(),
        onHealedActive: (QueuedOfflineMapDownload) -> Unit = {},
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): Boolean {
        var idleClaim: ClaimedStart? = null
        var deadActive: QueuedOfflineMapDownload? = null
        synchronized(this) {
            ensureHydratedLocked(context)
            val current = _queueFlow.value
            val active = current.active
            if (active == null && current.pending.isNotEmpty()) {
                idleClaim = claimHeadPendingLocked(context, current.pending, nowMs)
            } else if (active != null && shouldHealActiveLocked(active, workInfos, nowMs)) {
                inFlightActiveClaim = null
                persistAndEmitLocked(context, OfflineMapDownloadQueueSnapshot(null, current.pending))
                deadActive = active
            }
        }
        return when {
            idleClaim != null -> finalizeClaimedStart(context, idleClaim, onStartNext, onCancelOrphan) != null
            deadActive != null -> {
                onHealedActive(deadActive)
                tryPromoteHeadPending(context, nowMs, onStartNext, onCancelOrphan)
                true
            }
            else -> false
        }
    }

    private fun shouldHealActiveLocked(
        active: QueuedOfflineMapDownload,
        workInfos: List<WorkInfo>,
        nowMs: Long
    ): Boolean = if (active.workId.isBlank()) {
        inFlightActiveClaim == null
    } else {
        val activeTs = active.effectiveActivatedAtMs
        val matching = workInfos.firstOrNull { it.id.toString() == active.workId }
        if (matching != null) {
            matching.state.isFinished
        } else {
            val regionTag = OfflineMapDownloadWorker.regionTag(active.regionId)
            val hasNewer = workInfos.any { info ->
                info.tags.contains(regionTag) &&
                    (info.tags.firstOrNull { it.startsWith(OfflineMapDownloadWorker.TIMESTAMP_TAG_PREFIX) }
                        ?.removePrefix(OfflineMapDownloadWorker.TIMESTAMP_TAG_PREFIX)
                        ?.toLongOrNull() ?: 0L) > activeTs
            }
            hasNewer || (activeTs > 0L && (nowMs - activeTs) >= MISSING_ACTIVE_WORK_GRACE_MS)
        }
    }

    private fun tryPromoteHeadPending(
        context: Context?,
        nowMs: Long,
        onStartNext: (QueuedOfflineMapDownload) -> String?,
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit
    ): QueuedOfflineMapDownload? {
        val claim = synchronized(this) {
            val current = _queueFlow.value
            if (current.active != null || current.pending.isEmpty()) null
            else claimHeadPendingLocked(context, current.pending, nowMs)
        }
        return claim?.let { finalizeClaimedStart(context, it, onStartNext, onCancelOrphan) }
    }

    private fun claimHeadPendingLocked(
        context: Context?,
        pendingList: List<QueuedOfflineMapDownload>,
        nowMs: Long
    ): ClaimedStart? = if (pendingList.isEmpty()) {
        persistAndEmitLocked(context, OfflineMapDownloadQueueSnapshot(null, emptyList()))
        null
    } else {
        val candidate = pendingList.first()
        val activating = candidate.copy(workId = "", activatedAtMs = maxOf(candidate.enqueuedAtMs, nowMs))
        val claim = ClaimedStart(++claimGenerationCounter, activating, isPromotion = true)
        inFlightActiveClaim = claim
        // Keep candidate at head of pending on disk until Phase 2 commits real workId
        persistSnapshotToDiskLocked(context, OfflineMapDownloadQueueSnapshot(null, pendingList))
        _queueFlow.value = OfflineMapDownloadQueueSnapshot(activating, pendingList.drop(1))
        claim
    }

    @Suppress("TooGenericExceptionCaught")
    private fun finalizeClaimedStart(
        context: Context?,
        claim: ClaimedStart,
        onStart: (QueuedOfflineMapDownload) -> String?,
        onCancelOrphan: (QueuedOfflineMapDownload) -> Unit
    ): QueuedOfflineMapDownload? {
        var startedWorkId: String? = null
        var caughtError: Throwable? = null
        try {
            startedWorkId = onStart(claim.item)
        } catch (t: Throwable) {
            caughtError = t
        }
        var orphanToCancel: QueuedOfflineMapDownload? = null
        val committed = synchronized(this) {
            val current = _queueFlow.value
            val stillOwnsClaim = inFlightActiveClaim?.generation == claim.generation &&
                current.active?.regionId == claim.item.regionId &&
                current.active.workId.isBlank()
            if (stillOwnsClaim) {
                inFlightActiveClaim = null
                commitOrRestoreLocked(context, claim, startedWorkId, current.pending)
            } else {
                if (!startedWorkId.isNullOrBlank()) orphanToCancel = claim.item.copy(workId = startedWorkId)
                null
            }
        }
        orphanToCancel?.let(onCancelOrphan)
        if (caughtError is CancellationException || caughtError is Error) throw caughtError
        return committed
    }

    private fun commitOrRestoreLocked(
        context: Context?,
        claim: ClaimedStart,
        startedWorkId: String?,
        currentPending: List<QueuedOfflineMapDownload>
    ): QueuedOfflineMapDownload? = if (!startedWorkId.isNullOrBlank()) {
        val activeItem = claim.item.copy(workId = startedWorkId)
        persistAndEmitLocked(context, OfflineMapDownloadQueueSnapshot(activeItem, currentPending))
        activeItem
    } else {
        val restoreHead = claim.isPromotion && currentPending.none { it.regionId == claim.item.regionId }
        val restored = if (restoreHead) listOf(claim.item.copy(workId = "", activatedAtMs = 0L)) + currentPending
        else currentPending
        persistAndEmitLocked(context, OfflineMapDownloadQueueSnapshot(null, restored))
        null
    }

    private fun ensureHydrated(context: Context?) {
        if (!hydratedFromDisk && context != null) synchronized(this) { ensureHydratedLocked(context) }
    }

    private fun ensureHydratedLocked(context: Context?) {
        if (hydratedFromDisk || context == null) return
        val prefs = safePrefs(context) ?: return
        val raw = try { prefs.getString(KEY_QUEUE_STATE_JSON, null) } catch (_: Exception) { null }
        _queueFlow.value = deserializeSnapshot(raw)
        hydratedFromDisk = true
    }

    private fun persistSnapshotToDiskLocked(context: Context?, snapshot: OfflineMapDownloadQueueSnapshot) {
        val diskSnapshot = sanitizeSnapshotForDiskLocked(snapshot)
        safePrefs(context)?.let { prefs ->
            try { prefs.edit().putString(KEY_QUEUE_STATE_JSON, serializeSnapshot(diskSnapshot)).apply() }
            catch (_: Exception) { /* Defensive guard for mocked/JVM test contexts */ }
        }
        hydratedFromDisk = true
    }

    private fun sanitizeSnapshotForDiskLocked(
        snapshot: OfflineMapDownloadQueueSnapshot
    ): OfflineMapDownloadQueueSnapshot {
        val active = snapshot.active
        val claim = inFlightActiveClaim
        return if (active == null || active.workId.isNotBlank()) {
            snapshot
        } else {
            val restPending = snapshot.pending.filterNot { it.regionId == active.regionId }
            val keepPromoted = claim != null && claim.isPromotion && claim.item.regionId == active.regionId
            val diskPending = if (keepPromoted) listOf(active.copy(workId = "", activatedAtMs = 0L)) + restPending
            else restPending
            OfflineMapDownloadQueueSnapshot(active = null, pending = diskPending)
        }
    }

    private fun persistAndEmitLocked(context: Context?, snapshot: OfflineMapDownloadQueueSnapshot) {
        persistSnapshotToDiskLocked(context, snapshot)
        _queueFlow.value = snapshot
    }

    private fun serializeSnapshot(snapshot: OfflineMapDownloadQueueSnapshot): String = JSONObject().apply {
        snapshot.active?.let { put("active", serializeItem(it)) }
        put("pending", JSONArray().apply { snapshot.pending.forEach { put(serializeItem(it)) } })
    }.toString()

    private fun deserializeSnapshot(raw: String?): OfflineMapDownloadQueueSnapshot {
        if (raw.isNullOrBlank()) return OfflineMapDownloadQueueSnapshot()
        return try {
            val root = JSONObject(raw)
            val activeObj = root.optJSONObject("active")
            val active = activeObj?.let(::deserializeItem)
            val pendingArray = root.optJSONArray("pending")
            val pending = buildList {
                if (pendingArray != null) {
                    for (i in 0 until pendingArray.length()) {
                        val obj = pendingArray.optJSONObject(i) ?: continue
                        deserializeItem(obj)?.let(::add)
                    }
                }
            }
            OfflineMapDownloadQueueSnapshot(active = active, pending = pending)
        } catch (_: Throwable) {
            OfflineMapDownloadQueueSnapshot()
        }
    }

    private fun serializeItem(item: QueuedOfflineMapDownload): JSONObject = JSONObject().apply {
        put("regionId", item.regionId)
        put("downloadUrl", item.downloadUrl)
        put("fileName", item.fileName)
        put("expectedBytes", item.expectedBytes)
        put("wifiOnly", item.wifiOnly)
        put("enqueuedAtMs", item.enqueuedAtMs)
        put("activatedAtMs", item.activatedAtMs)
        put("workId", item.workId)
        put("displayName", item.displayName)
    }

    private fun deserializeItem(obj: JSONObject): QueuedOfflineMapDownload? {
        val regionId = obj.optString("regionId", "").trim()
        val downloadUrl = obj.optString("downloadUrl", "").trim()
        val fileName = obj.optString("fileName", "").trim()
        if (regionId.isEmpty() || downloadUrl.isEmpty() || fileName.isEmpty()) return null
        val enqueuedAtMs = obj.optLong("enqueuedAtMs", 0L).coerceAtLeast(0L)
        val activatedAtMs = if (obj.has("activatedAtMs")) {
            obj.optLong("activatedAtMs", enqueuedAtMs).coerceAtLeast(0L)
        } else {
            enqueuedAtMs
        }
        return QueuedOfflineMapDownload(
            regionId = regionId,
            downloadUrl = downloadUrl,
            fileName = fileName,
            expectedBytes = obj.optLong("expectedBytes", 0L).coerceAtLeast(0L),
            wifiOnly = obj.optBoolean("wifiOnly", OfflineMapPreferences.DEFAULT_DOWNLOAD_WIFI_ONLY),
            enqueuedAtMs = enqueuedAtMs,
            workId = obj.optString("workId", ""),
            activatedAtMs = activatedAtMs,
            displayName = obj.optString("displayName", "")
        )
    }

    private fun safePrefs(context: Context?): SharedPreferences? {
        if (context == null) return null
        return try {
            val appCtx = context.applicationContext ?: context
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Throwable) {
            null
        }
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context? = null) {
        synchronized(this) {
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().clear().commit()
                } catch (_: Throwable) {
                    // Ignore in mocked contexts
                }
            }
            clockMs = { System.currentTimeMillis() }
            hydratedFromDisk = false
            claimGenerationCounter = 0L
            inFlightActiveClaim = null
            _queueFlow.value = OfflineMapDownloadQueueSnapshot()
        }
    }
}
