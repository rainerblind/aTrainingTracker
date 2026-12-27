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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val PERCENT_SCALE = 100f
private const val MAX_PERCENT = 100

/**
 * Deterministic semantics test tags for pre-ride offline route coverage indicators & banners
 * (`REQ-MAP-074.3`, `TST-MAP-077.3`, `ATT-9864`).
 */
object OfflineRouteCoverageTestTags {
    const val BANNER = "offline_route_coverage_banner"
    const val DOWNLOAD_BUTTON = "offline_route_coverage_download_button"
    const val MANAGE_BUTTON = "offline_route_coverage_manage_button"
    const val CANCEL_BUTTON = "offline_route_coverage_cancel_button"
    const val DISMISS_BUTTON = "offline_route_coverage_dismiss_button"
    const val QUEUED_STATUS = "offline_route_coverage_queued_status"
    const val DOWNLOADING_STATUS = "offline_route_coverage_downloading_status"
    const val DOWNLOAD_PROGRESS_BAR = "offline_route_coverage_progress_bar"
    const val FAILED_STATUS = "offline_route_coverage_failed_status"
    const val READY_CHIP = "offline_route_coverage_ready_chip"
    const val MISSING_CHIP = "offline_route_coverage_missing_chip"
}

/**
 * Optional CompositionLocal injecting a live download-state [Flow] for deterministic Compose UI
 * tests and `@Preview` composables (`REQ-MAP-074.3`, `ATT-9864`).
 *
 * When `null` (production default), [rememberOfflineMapDownloadStates] observes
 * [OfflineMapRepository.observeDownloads].
 */
val LocalOfflineMapDownloadsFlow =
    staticCompositionLocalOf<Flow<Map<String, OfflineMapDownloadState>>?> { null }

/**
 * Snapshot of the offline-coverage evaluation environment (`REQ-MAP-074.2`, `REQ-MAP-074.3`,
 * `ATT-9864`).
 *
 * When [shouldCheck] is `false` (online Google Maps mode), all route coverage UI stays silent.
 * When [installedMaps] is `null`, header metadata is still loading asynchronously on `Dispatchers.IO`
 * so no premature warning flashes on screen.
 */
@Immutable
data class OfflineCoverageEnvironment(
    val shouldCheck: Boolean,
    val installedMaps: List<InstalledOfflineMap>?,
    val downloadsByRegionId: Map<String, OfflineMapDownloadState> = emptyMap()
)

/**
 * Resolved UI presentation state for the missing regional `.map` downloads of a route
 * (`REQ-MAP-074.3`, `ATT-9864`).
 */
internal sealed interface OfflineRouteCoverageDownloadUiState {
    data object Idle : OfflineRouteCoverageDownloadUiState

    data class Queued(
        val regionIds: List<String>,
        val primaryRegion: OfflineMapRegion,
        val isWaitingBehindActive: Boolean
    ) : OfflineRouteCoverageDownloadUiState

    data class Running(
        val activeRegion: OfflineMapRegion,
        val state: OfflineMapDownloadState,
        val progressPercent: Int?,
        val progressFraction: Float?
    ) : OfflineRouteCoverageDownloadUiState

    data class Failed(
        val failedRegion: OfflineMapRegion,
        val errorCode: String?
    ) : OfflineRouteCoverageDownloadUiState
}

/**
 * Maps the missing catalog regions of a route and authoritative [OfflineMapDownloadWorker]
 * [downloadStates] into a deterministic [OfflineRouteCoverageDownloadUiState] (`ATT-9864`).
 */
internal fun resolveRouteCoverageDownloadUiState(
    missingRegions: List<OfflineMapRegion>,
    downloadStates: Map<String, OfflineMapDownloadState>,
    fallbackEnqueuedRegionIds: Set<String> = emptySet(),
    fallbackIsQueued: Boolean = false
): OfflineRouteCoverageDownloadUiState {
    if (missingRegions.isEmpty()) return OfflineRouteCoverageDownloadUiState.Idle
    return findRunningRegionState(missingRegions, downloadStates)
        ?: findQueuedRegionsState(missingRegions, downloadStates, fallbackEnqueuedRegionIds, fallbackIsQueued)
        ?: findFailedRegionState(missingRegions, downloadStates)
        ?: OfflineRouteCoverageDownloadUiState.Idle
}

private fun findRunningRegionState(
    missingRegions: List<OfflineMapRegion>,
    downloadStates: Map<String, OfflineMapDownloadState>
): OfflineRouteCoverageDownloadUiState.Running? {
    val match = missingRegions.firstNotNullOfOrNull { region ->
        val state = downloadStates[region.id]
        if (state?.status == OfflineMapDownloadStatus.RUNNING) region to state else null
    } ?: return null
    val (region, state) = match
    val hasTotal = state.totalBytes > 0L
    val fraction = if (hasTotal) state.progressFraction.coerceIn(0f, 1f) else null
    val percent = if (hasTotal) {
        (state.progressFraction * PERCENT_SCALE).toInt().coerceIn(0, MAX_PERCENT)
    } else {
        null
    }
    return OfflineRouteCoverageDownloadUiState.Running(
        activeRegion = region,
        state = state,
        progressPercent = percent,
        progressFraction = fraction
    )
}

private fun findQueuedRegionsState(
    missingRegions: List<OfflineMapRegion>,
    downloadStates: Map<String, OfflineMapDownloadState>,
    fallbackEnqueuedRegionIds: Set<String>,
    fallbackIsQueued: Boolean
): OfflineRouteCoverageDownloadUiState.Queued? {
    val queuedPairs = missingRegions.mapNotNull { region ->
        val state = downloadStates[region.id]
        when {
            state?.status == OfflineMapDownloadStatus.ENQUEUED -> region to state
            state == null && (region.id in fallbackEnqueuedRegionIds || fallbackIsQueued) -> region to null
            else -> null
        }
    }
    if (queuedPairs.isEmpty()) return null
    return OfflineRouteCoverageDownloadUiState.Queued(
        regionIds = queuedPairs.map { it.first.id },
        primaryRegion = queuedPairs.first().first,
        isWaitingBehindActive = queuedPairs.all { it.second?.isQueuedBehindActive == true }
    )
}

private fun findFailedRegionState(
    missingRegions: List<OfflineMapRegion>,
    downloadStates: Map<String, OfflineMapDownloadState>
): OfflineRouteCoverageDownloadUiState.Failed? = missingRegions.firstNotNullOfOrNull { region ->
    val state = downloadStates[region.id]
    if (state?.status == OfflineMapDownloadStatus.FAILED) {
        OfflineRouteCoverageDownloadUiState.Failed(
            failedRegion = region,
            errorCode = state.errorCode
        )
    } else {
        null
    }
}

/**
 * Returns `true` when the device reports an active network with internet capability.
 * Defaults safely to `true` when [context] or [ConnectivityManager] is unavailable (e.g. JVM tests).
 */
fun isDeviceNetworkAvailable(context: Context?): Boolean = if (context == null) {
    true
} else {
    runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            true
        } else {
            val activeNetwork = cm.activeNetwork
            val capabilities = activeNetwork?.let { cm.getNetworkCapabilities(it) }
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
    }.getOrDefault(true)
}

/**
 * Enqueues WorkManager downloads for every region in [regions] respecting the user's persisted
 * Wi-Fi-only preference (`OfflineMapPreferences.isWifiOnlyDownloads`), returning the set of
 * successfully enqueued region IDs (`REQ-MAP-074.3`).
 */
fun enqueueMissingOfflineMapRegions(
    context: Context,
    regions: List<OfflineMapRegion>
): Set<String> {
    if (regions.isEmpty()) return emptySet()
    val wifiOnly = OfflineMapPreferences.isWifiOnlyDownloads(context)
    val enqueued = LinkedHashSet<String>(regions.size)
    for (region in regions) {
        if (OfflineMapDownloadWorker.enqueueDownload(context, region, wifiOnly)) {
            enqueued.add(region.id)
        }
    }
    return enqueued
}

/**
 * Cancels active or queued offline map downloads for every region ID in [regionIds] via
 * [OfflineMapDownloadWorker.cancelDownload] (`REQ-MAP-074.3`, `ATT-9864`).
 */
fun cancelOfflineMapDownloads(
    context: Context,
    regionIds: Collection<String>
): Boolean {
    var cancelledAny = false
    for (regionId in regionIds) {
        if (OfflineMapDownloadWorker.cancelDownload(context, regionId)) {
            cancelledAny = true
        }
    }
    return cancelledAny
}

/**
 * Observes live per-region offline map download states via [OfflineMapRepository.observeDownloads]
 * (or an injected [downloadsFlowOverride] / [LocalOfflineMapDownloadsFlow] in tests) with zero
 * Frame-0 flicker when returning from `OfflineMapsScreen` (`REQ-MAP-074.3`, `REQ-MAP-089.1`).
 */
@Composable
fun rememberOfflineMapDownloadStates(
    downloadsFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
): Map<String, OfflineMapDownloadState> {
    val context = LocalContext.current
    val overrideFlow = downloadsFlowOverride ?: LocalOfflineMapDownloadsFlow.current
    val flow = remember(context, overrideFlow) {
        OfflineMapRepository.observeDownloads(context, overrideFlow)
    }
    val initialValue = remember(context, overrideFlow) {
        when {
            overrideFlow is StateFlow<Map<String, OfflineMapDownloadState>> -> overrideFlow.value
            overrideFlow != null -> emptyMap()
            else -> OfflineMapDownloadWorker.currentDownloadsSnapshot(context)
        }
    }
    val states by flow.collectAsStateWithLifecycle(initialValue = initialValue)
    return states
}

/**
 * Observes [MapBaseSource], network availability, live WorkManager download progress, and
 * installed `.map` header metadata (loaded on `Dispatchers.IO` and refreshed automatically via
 * [OfflineMapTileProviderManager.observeRevision] and [OfflineMapRepository]'s single
 * repository-level download-completion reload observer) (`REQ-MAP-074.2`, `REQ-MAP-074.3`,
 * `REQ-MAP-089.1`).
 */
@Composable
fun rememberOfflineCoverageEnvironment(
    baseSourceOverride: MapBaseSource? = null,
    isNetworkAvailableOverride: Boolean? = null,
    installedMapsOverride: List<InstalledOfflineMap>? = null,
    downloadsFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
): OfflineCoverageEnvironment {
    val context = LocalContext.current
    val observedBaseSource by remember(context) {
        OfflineMapPreferences.observeBaseSource(context)
    }.collectAsStateWithLifecycle()
    val baseSource = baseSourceOverride ?: observedBaseSource

    val isNetworkAvailable = remember(context, isNetworkAvailableOverride) {
        isNetworkAvailableOverride ?: isDeviceNetworkAvailable(context)
    }
    val shouldCheck = OfflineRouteCoverageChecker.shouldEvaluateCoverage(
        baseSource = baseSource,
        isNetworkAvailable = isNetworkAvailable
    )

    return if (!shouldCheck) {
        OfflineCoverageEnvironment(
            shouldCheck = false,
            installedMaps = emptyList(),
            downloadsByRegionId = emptyMap()
        )
    } else {
        val overrideFlow = downloadsFlowOverride ?: LocalOfflineMapDownloadsFlow.current
        val downloadStates = rememberOfflineMapDownloadStates(overrideFlow)
        val installedMaps = installedMapsOverride
            ?: rememberInstalledOfflineMaps(context, overrideFlow)
        OfflineCoverageEnvironment(
            shouldCheck = true,
            installedMaps = installedMaps,
            downloadsByRegionId = downloadStates
        )
    }
}

@Composable
private fun rememberInstalledOfflineMaps(
    context: Context,
    downloadsFlowOverride: Flow<Map<String, OfflineMapDownloadState>>?
): List<InstalledOfflineMap>? {
    val revision by remember(context) {
        OfflineMapTileProviderManager.observeRevision(context)
    }.collectAsStateWithLifecycle()
    val completionRefreshEpoch by remember(downloadsFlowOverride) {
        OfflineMapRepository.observeDownloadCompletionEpoch(downloadsFlowOverride)
    }.collectAsStateWithLifecycle()

    val loadedMaps by produceState<List<InstalledOfflineMap>?>(
        initialValue = null,
        keys = arrayOf(context, revision, completionRefreshEpoch)
    ) {
        value = withContext(Dispatchers.IO) {
            OfflineMapRepository.listInstalledMaps(context)
        }
    }
    return loadedMaps
}

/**
 * Evaluates offline coverage for a planned route asynchronously on `Dispatchers.IO` with Frame-0
 * memoized cache hits (`REQ-MAP-074.1`, `ATT-9863`).
 */
@Composable
fun rememberOfflineRouteCoverage(
    routeId: Long,
    path: List<PathPoint>,
    minLat: Double?,
    minLng: Double?,
    maxLat: Double?,
    maxLng: Double?,
    coverageEnv: OfflineCoverageEnvironment,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
): OfflineRouteCoverageResult? {
    val installedMaps = coverageEnv.installedMaps
    if (!coverageEnv.shouldCheck || installedMaps == null) {
        return null
    }
    val cached = remember(routeId, path, minLat, minLng, maxLat, maxLng, installedMaps) {
        OfflineRouteCoverageChecker.getCachedRouteCoverage(
            routeId = routeId,
            path = path,
            minLat = minLat,
            minLng = minLng,
            maxLat = maxLat,
            maxLng = maxLng,
            installedMaps = installedMaps
        )
    }
    val coverageState = remember(routeId, path, minLat, minLng, maxLat, maxLng, installedMaps) {
        mutableStateOf(cached)
    }
    LaunchedEffect(routeId, path, minLat, minLng, maxLat, maxLng, installedMaps, ioDispatcher) {
        if (coverageState.value == null) {
            coverageState.value = withContext(ioDispatcher) {
                OfflineRouteCoverageChecker.evaluateRoutePathCached(
                    routeId = routeId,
                    path = path,
                    minLat = minLat,
                    minLng = minLng,
                    maxLat = maxLat,
                    maxLng = maxLng,
                    installedMaps = installedMaps
                )
            }
        }
    }
    return coverageState.value
}

/** Convenience overload of [rememberOfflineRouteCoverage] accepting a [RouteWithPath]. */
@Composable
fun rememberOfflineRouteCoverage(
    route: RouteWithPath,
    coverageEnv: OfflineCoverageEnvironment,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
): OfflineRouteCoverageResult? = rememberOfflineRouteCoverage(
    routeId = route.summary.id,
    path = route.path,
    minLat = route.summary.minLat,
    minLng = route.summary.minLng,
    maxLat = route.summary.maxLat,
    maxLng = route.summary.maxLng,
    coverageEnv = coverageEnv,
    ioDispatcher = ioDispatcher
)

/**
 * Non-blocking pre-ride banner alerting the athlete when a planned route crosses outside installed
 * offline `.map` bounds, offering a 1-tap regional download and observing live `WorkManager`
 * download state (`REQ-MAP-074.3`, `ATT-9864`).
 */
@Composable
fun OfflineRouteCoverageBanner(
    coverage: OfflineRouteCoverageResult,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    modifier: Modifier = Modifier,
    downloadStates: Map<String, OfflineMapDownloadState> = emptyMap(),
    enqueuedRegionIds: Set<String> = emptySet(),
    onCancelDownload: ((List<String>) -> Unit)? = null,
    onOpenOfflineMaps: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    compact: Boolean = false
) {
    if (!coverage.needsDownload) return

    val palette = rememberWarningSurfacePalette()
    val missingRegions = coverage.missingRegions
    val downloadUiState = remember(missingRegions, downloadStates, enqueuedRegionIds) {
        resolveRouteCoverageDownloadUiState(
            missingRegions = missingRegions,
            downloadStates = downloadStates,
            fallbackEnqueuedRegionIds = enqueuedRegionIds
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OfflineRouteCoverageTestTags.BANNER),
        shape = RoundedCornerShape(12.dp),
        color = palette.containerColor,
        contentColor = palette.contentColor,
        border = BorderStroke(1.dp, palette.borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
        ) {
            CoverageBannerHeader(
                coverage = coverage,
                palette = palette,
                onDismiss = onDismiss
            )
            CoverageBannerActionBody(
                missingRegions = missingRegions,
                downloadUiState = downloadUiState,
                palette = palette,
                onDownloadRegions = onDownloadRegions,
                onCancelDownload = onCancelDownload,
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }
    }
}

/**
 * Stateful pre-ride active route offline map coverage prompt for the Control Tracking screen
 * (`TrackingTabsScreen.kt`) (`REQ-MAP-074.3`, `ATT-9864`).
 */
@Composable
fun ActiveRouteOfflineCoveragePrompt(
    activeRoute: RouteWithPath?,
    isTrackingActive: Boolean,
    modifier: Modifier = Modifier
) {
    if (activeRoute == null || isTrackingActive) return

    val context = LocalContext.current
    val openOfflineMaps = LocalOpenOfflineMaps.current
    val env = rememberOfflineCoverageEnvironment()
    val coverage = rememberOfflineRouteCoverage(route = activeRoute, coverageEnv = env)
    var dismissedForRouteId by rememberSaveable { mutableStateOf<Long?>(null) }

    if (coverage != null && coverage.needsDownload && dismissedForRouteId != activeRoute.summary.id) {
        OfflineRouteCoverageBanner(
            coverage = coverage,
            downloadStates = env.downloadsByRegionId,
            onDownloadRegions = { regions ->
                val started = enqueueMissingOfflineMapRegions(context, regions)
                if (started.isEmpty()) {
                    openOfflineMaps?.invoke()
                }
            },
            onCancelDownload = { regionIds ->
                cancelOfflineMapDownloads(context, regionIds)
            },
            onOpenOfflineMaps = openOfflineMaps,
            onDismiss = { dismissedForRouteId = activeRoute.summary.id },
            compact = true,
            modifier = modifier
        )
    }
}
