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
    /**
     * Timestamp (epoch ms) when this item became active and was scheduled in WorkManager.
     * Falls back to [enqueuedAtMs] for legacy persisted entries without an explicit
     * `activatedAtMs` field, and is never earlier than [enqueuedAtMs].
     */
    val effectiveActivatedAtMs: Long
        get() = if (activatedAtMs > 0L) maxOf(activatedAtMs, enqueuedAtMs) else enqueuedAtMs
}

/**
 * Immutable snapshot of the serialized regional offline-map download queue (`ATT-9773`).
 */
data class OfflineMapDownloadQueueSnapshot(
    val active: QueuedOfflineMapDownload? = null,
    val pending: List<QueuedOfflineMapDownload> = emptyList()
)

/**
 * Persistent, thread-safe 1-at-a-time FIFO queue coordinator for regional Mapsforge `.map`
 * downloads (`REQ-MAP-072.2`, `ATT-9773`).
 *
 * Ensures at most one [OfflineMapDownloadWorker] hits `download.mapsforge.org` at any time while
 * keeping per-region cancellation and failure handling strictly isolated (cancelling or failing the
 * active region promotes the next waiting FIFO region rather than cascading cancellation downstream
 * as raw `WorkManager` `APPEND_OR_REPLACE` chains do).
 */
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

    @Volatile
    @VisibleForTesting
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    internal fun currentTimeMs(): Long = clockMs()

    fun observeQueue(context: Context?): StateFlow<OfflineMapDownloadQueueSnapshot> {
        ensureHydrated(context)
        return _queueFlow.asStateFlow()
    }

    fun getSnapshot(context: Context?): OfflineMapDownloadQueueSnapshot {
        ensureHydrated(context)
        return _queueFlow.value
    }

    internal fun enqueueOrQueue(
        context: Context?,
        request: QueuedOfflineMapDownload,
        nowMs: Long = clockMs(),
        onStartNow: (QueuedOfflineMapDownload) -> String?
    ): EnqueueOutcome = synchronized(this) {
        ensureHydrated(context)
        val current = _queueFlow.value

        if (current.active?.regionId == request.regionId) {
            return@synchronized EnqueueOutcome.AlreadyTracked(current.active)
        }
        current.pending.firstOrNull { it.regionId == request.regionId }?.let { existing ->
            return@synchronized EnqueueOutcome.AlreadyTracked(existing)
        }

        if (current.active == null) {
            val activationTs = maxOf(request.enqueuedAtMs, nowMs)
            val activating = request.copy(activatedAtMs = activationTs)
            val workId = onStartNow(activating)
            if (workId.isNullOrBlank()) {
                return@synchronized EnqueueOutcome.Failed
            }
            val activeItem = activating.copy(workId = workId)
            persistAndEmitLocked(
                context,
                OfflineMapDownloadQueueSnapshot(active = activeItem, pending = current.pending)
            )
            EnqueueOutcome.Started(activeItem)
        } else {
            val queuedItem = request.copy(workId = "", activatedAtMs = 0L)
            persistAndEmitLocked(
                context,
                current.copy(pending = current.pending + queuedItem)
            )
            EnqueueOutcome.Queued(queuedItem)
        }
    }

    internal fun cancelRegion(
        context: Context?,
        regionId: String,
        nowMs: Long = clockMs(),
        onCancelActive: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): CancelOutcome = synchronized(this) {
        ensureHydrated(context)
        val current = _queueFlow.value

        if (current.active?.regionId == regionId) {
            val cancelled = current.active
            onCancelActive(cancelled)
            val (promoted, remaining) = promoteNextLocked(current.pending, nowMs, onStartNext)
            persistAndEmitLocked(
                context,
                OfflineMapDownloadQueueSnapshot(active = promoted, pending = remaining)
            )
            return@synchronized CancelOutcome.CancelledActive(cancelled, promoted)
        }

        val removed = current.pending.firstOrNull { it.regionId == regionId }
        if (removed != null) {
            persistAndEmitLocked(
                context,
                current.copy(pending = current.pending.filterNot { it.regionId == regionId })
            )
            return@synchronized CancelOutcome.RemovedPending(removed)
        }

        CancelOutcome.NotInQueue
    }

    internal fun completeActiveAndPromoteNext(
        context: Context?,
        regionId: String,
        workId: String?,
        nowMs: Long = clockMs(),
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): QueuedOfflineMapDownload? = synchronized(this) {
        ensureHydrated(context)
        val current = _queueFlow.value
        val active = current.active ?: return@synchronized null
        if (active.regionId != regionId) return@synchronized null
        if (!workId.isNullOrBlank() && active.workId.isNotBlank() && active.workId != workId) {
            return@synchronized null
        }

        val (promoted, remaining) = promoteNextLocked(current.pending, nowMs, onStartNext)
        persistAndEmitLocked(
            context,
            OfflineMapDownloadQueueSnapshot(active = promoted, pending = remaining)
        )
        promoted
    }

    /**
     * Self-healing reconciliation when `WorkManager` marks the active `workId` finished
     * (`SUCCEEDED`, `FAILED`, `CANCELLED`) outside an in-process `doWork()` `finally` block
     * (e.g., OS process death or direct `WorkManager` cancellation), or when a pruned/missing
     * `active.workId` ages past [MISSING_ACTIVE_WORK_GRACE_MS] from its activation timestamp
     * (`activatedAtMs`) or is superseded by a newer `WorkInfo` for the same region (`ATT-9773`).
     */
    internal fun reconcileWithWorkInfos(
        context: Context?,
        workInfos: List<WorkInfo>,
        nowMs: Long = clockMs(),
        onHealedActive: (QueuedOfflineMapDownload) -> Unit = {},
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): Boolean = synchronized(this) {
        ensureHydrated(context)
        val current = _queueFlow.value
        val active = current.active ?: return@synchronized false
        if (active.workId.isBlank()) return@synchronized false

        val activeTimestampMs = active.effectiveActivatedAtMs
        val matching = workInfos.firstOrNull { it.id.toString() == active.workId }
        val shouldHeal = when {
            matching != null -> matching.state.isFinished
            else -> {
                val regionTag = OfflineMapDownloadWorker.regionTag(active.regionId)
                val hasNewerWorkForRegion = workInfos.any { info ->
                    info.tags.contains(regionTag) &&
                        (info.tags
                            .firstOrNull { it.startsWith(OfflineMapDownloadWorker.TIMESTAMP_TAG_PREFIX) }
                            ?.removePrefix(OfflineMapDownloadWorker.TIMESTAMP_TAG_PREFIX)
                            ?.toLongOrNull() ?: 0L) > activeTimestampMs
                }
                val pastGraceWindow = activeTimestampMs > 0L &&
                    (nowMs - activeTimestampMs) >= MISSING_ACTIVE_WORK_GRACE_MS
                hasNewerWorkForRegion || pastGraceWindow
            }
        }
        if (!shouldHeal) return@synchronized false

        onHealedActive(active)
        val (promoted, remaining) = promoteNextLocked(current.pending, nowMs, onStartNext)
        persistAndEmitLocked(
            context,
            OfflineMapDownloadQueueSnapshot(active = promoted, pending = remaining)
        )
        true
    }

    private fun promoteNextLocked(
        pendingList: List<QueuedOfflineMapDownload>,
        nowMs: Long,
        onStartNext: (QueuedOfflineMapDownload) -> String?
    ): Pair<QueuedOfflineMapDownload?, List<QueuedOfflineMapDownload>> {
        for (idx in pendingList.indices) {
            val candidate = pendingList[idx]
            val activationTs = maxOf(candidate.enqueuedAtMs, nowMs)
            val activating = candidate.copy(activatedAtMs = activationTs)
            val workId = onStartNext(activating)
            if (!workId.isNullOrBlank()) {
                return activating.copy(workId = workId) to pendingList.drop(idx + 1)
            }
        }
        return null to emptyList()
    }

    private fun ensureHydrated(context: Context?) {
        if (hydratedFromDisk || context == null) return
        synchronized(this) {
            if (hydratedFromDisk) return
            val prefs = safePrefs(context) ?: return
            val raw = try {
                prefs.getString(KEY_QUEUE_STATE_JSON, null)
            } catch (_: Throwable) {
                null
            }
            _queueFlow.value = deserializeSnapshot(raw)
            hydratedFromDisk = true
        }
    }

    private fun persistAndEmitLocked(
        context: Context?,
        snapshot: OfflineMapDownloadQueueSnapshot
    ) {
        safePrefs(context)?.let { prefs ->
            try {
                prefs.edit().putString(KEY_QUEUE_STATE_JSON, serializeSnapshot(snapshot)).apply()
            } catch (_: Throwable) {
                // Defensive guard for mocked/JVM test contexts
            }
        }
        hydratedFromDisk = true
        _queueFlow.value = snapshot
    }

    private fun serializeSnapshot(snapshot: OfflineMapDownloadQueueSnapshot): String {
        val root = JSONObject()
        if (snapshot.active != null) {
            root.put("active", serializeItem(snapshot.active))
        }
        val pendingArray = JSONArray()
        for (item in snapshot.pending) {
            pendingArray.put(serializeItem(item))
        }
        root.put("pending", pendingArray)
        return root.toString()
    }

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
            _queueFlow.value = OfflineMapDownloadQueueSnapshot()
        }
    }
}
