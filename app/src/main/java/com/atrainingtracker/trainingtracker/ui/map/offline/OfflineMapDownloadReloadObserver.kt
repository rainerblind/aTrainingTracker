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
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

/**
 * Single repository-level observer for offline map download completions (`REQ-MAP-089.1`,
 * `ATT-10949`).
 *
 * Tracks active (`ENQUEUED` / `RUNNING`) $\rightarrow$ `SUCCEEDED` transitions across all mounted
 * UI observers (`OfflineRouteCoverageBanner`, `OfflineRouteCoverageChip`, `RouteList`,
 * `RouteSelectorSheet`, `ActiveRouteOfflineCoveragePrompt`) and invokes
 * [OfflineMapTileProviderManager.reload] strictly **once** per completed download before bumping
 * [completionRefreshEpochFlow] so every mounted consumer refreshes installed `.map` headers without
 * duplicating global tile-provider reloads inside Compose `LaunchedEffect`s.
 */
internal object OfflineMapDownloadReloadObserver {
    private const val MAX_TRACKED_COMPLETION_KEYS = 256

    private val sessionMapLock = Any()

    @Volatile
    private var reloadExecutor: (Context) -> Unit = { appContext ->
        OfflineMapTileProviderManager.reload(appContext)
    }

    @Volatile
    private var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private var productionSession = DownloadReloadSession()
    private val overrideSessions = WeakHashMap<Flow<Map<String, OfflineMapDownloadState>>, DownloadReloadSession>()

    /**
     * Wraps [sourceFlowOverride] (or [OfflineMapDownloadWorker.observeDownloads] when `null`) with
     * deduplicated repository-level reload triggering on active $\rightarrow$ `SUCCEEDED`
     * transitions.
     */
    fun observeDownloads(
        context: Context,
        sourceFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
    ): Flow<Map<String, OfflineMapDownloadState>> {
        val appContext = context.applicationContext ?: context
        val session = resolveSession(sourceFlowOverride)
        val upstream = sourceFlowOverride ?: OfflineMapDownloadWorker.observeDownloads(appContext)
        return upstream.onEach { states ->
            session.handleDownloadSnapshot(appContext, states)
        }
    }

    /**
     * Monotonic counter incremented once after the repository-level reload finishes for each
     * newly completed regional download on the corresponding stream.
     */
    fun observeCompletionRefreshEpoch(
        sourceFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
    ): StateFlow<Int> = resolveSession(sourceFlowOverride).completionRefreshEpochFlow

    @VisibleForTesting
    internal fun setReloadExecutorForTesting(
        executor: ((Context) -> Unit)? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ) {
        reloadExecutor = executor ?: { appContext ->
            OfflineMapTileProviderManager.reload(appContext)
        }
        ioDispatcher = dispatcher
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        synchronized(sessionMapLock) {
            productionSession = DownloadReloadSession()
            overrideSessions.clear()
        }
        setReloadExecutorForTesting(executor = null, dispatcher = Dispatchers.IO)
    }

    private fun resolveSession(
        sourceFlowOverride: Flow<Map<String, OfflineMapDownloadState>>?
    ): DownloadReloadSession = synchronized(sessionMapLock) {
        if (sourceFlowOverride == null) {
            productionSession
        } else {
            overrideSessions.getOrPut(sourceFlowOverride) { DownloadReloadSession() }
        }
    }

    private class DownloadReloadSession {
        private val stateLock = Any()
        private val activeRegionIds = LinkedHashSet<String>()
        private val refreshedCompletionKeys = LinkedHashSet<String>()
        private val _completionRefreshEpochFlow = MutableStateFlow(0)
        val completionRefreshEpochFlow: StateFlow<Int> = _completionRefreshEpochFlow.asStateFlow()

        suspend fun handleDownloadSnapshot(
            appContext: Context,
            downloadStates: Map<String, OfflineMapDownloadState>
        ) {
            if (!recordAndDetectNewlySucceeded(downloadStates)) {
                return
            }
            withContext(NonCancellable + ioDispatcher) {
                reloadExecutor(appContext)
            }
            _completionRefreshEpochFlow.update { it + 1 }
        }

        private fun recordAndDetectNewlySucceeded(
            downloadStates: Map<String, OfflineMapDownloadState>
        ): Boolean = synchronized(stateLock) {
            var newlySucceeded = false
            for ((regionId, state) in downloadStates) {
                when (state.status) {
                    OfflineMapDownloadStatus.ENQUEUED,
                    OfflineMapDownloadStatus.RUNNING -> activeRegionIds.add(regionId)
                    OfflineMapDownloadStatus.SUCCEEDED -> {
                        val key = state.workId.ifBlank { "${regionId}_${state.enqueuedAtMs}" }
                        if (activeRegionIds.remove(regionId) && recordCompletionKeyLocked(key)) {
                            newlySucceeded = true
                        }
                    }
                    OfflineMapDownloadStatus.FAILED,
                    OfflineMapDownloadStatus.CANCELLED -> activeRegionIds.remove(regionId)
                }
            }
            newlySucceeded
        }

        private fun recordCompletionKeyLocked(key: String): Boolean {
            if (!refreshedCompletionKeys.add(key)) {
                return false
            }
            while (refreshedCompletionKeys.size > MAX_TRACKED_COMPLETION_KEYS) {
                val iterator = refreshedCompletionKeys.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            return true
        }
    }
}
