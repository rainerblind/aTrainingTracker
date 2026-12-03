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
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val PERCENT_SCALE = 100f
private const val MAX_PERCENT = 100
private const val DARK_LUMINANCE_THRESHOLD = 0.5
private const val DARK_WARNING_BORDER_ALPHA = 0.45f
private const val PROGRESS_TRACK_ALPHA = 0.22f
private const val READY_CHIP_DARK_BG_ALPHA = 0.2f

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
 * [OfflineMapDownloadWorker.observeDownloads].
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

@Immutable
private data class WarningSurfacePalette(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val actionAccentColor: Color
)

@Composable
private fun rememberWarningSurfacePalette(): WarningSurfacePalette {
    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_LUMINANCE_THRESHOLD
    return WarningSurfacePalette(
        containerColor = if (isDark) DarkWarningContainer else LightWarningContainer,
        contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer,
        borderColor = if (isDark) DarkWarning.copy(alpha = DARK_WARNING_BORDER_ALPHA) else LightWarningBorder,
        actionAccentColor = if (isDark) DarkWarningAction else LightWarningAction
    )
}

/**
 * Maps the missing catalog regions of a route and authoritative [OfflineMapDownloadWorker]
 * [downloadStates] into a deterministic [OfflineRouteCoverageDownloadUiState] (`ATT-9864`).
 *
 * - Authoritative `WorkManager` / queue states (`RUNNING`, `ENQUEUED`, `FAILED`, `CANCELLED`,
 *   stale `SUCCEEDED`) always supersede legacy [fallbackEnqueuedRegionIds] / [fallbackIsQueued].
 * - `CANCELLED` and stale `SUCCEEDED` entries (when a region is still missing on disk, e.g. after
 *   manual deletion) resolve to [OfflineRouteCoverageDownloadUiState.Idle] so the download CTA
 *   remains cleanly enabled.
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
 * Plain non-snapshot holder tracking active-to-succeeded download transitions inside
 * [rememberOfflineCoverageEnvironment] without writing Compose state during composition
 * (`Coding Standards §1.10`).
 */
private class ActiveDownloadCompletionTracker {
    val activeRegionIds: MutableSet<String> = LinkedHashSet()
    val refreshedCompletionKeys: MutableSet<String> = LinkedHashSet()

    fun recordAndDetectNewlySucceeded(downloadStates: Map<String, OfflineMapDownloadState>): Boolean {
        var newlySucceeded = false
        for ((regionId, state) in downloadStates) {
            when (state.status) {
                OfflineMapDownloadStatus.ENQUEUED,
                OfflineMapDownloadStatus.RUNNING -> activeRegionIds.add(regionId)
                OfflineMapDownloadStatus.SUCCEEDED -> {
                    val key = state.workId.ifBlank { "${regionId}_${state.enqueuedAtMs}" }
                    if (activeRegionIds.remove(regionId) && refreshedCompletionKeys.add(key)) {
                        newlySucceeded = true
                    }
                }
                OfflineMapDownloadStatus.FAILED,
                OfflineMapDownloadStatus.CANCELLED -> activeRegionIds.remove(regionId)
            }
        }
        return newlySucceeded
    }
}

/**
 * Returns `true` when the device reports an active network with internet capability.
 * Defaults safely to `true` when [context] or [ConnectivityManager] is unavailable (e.g. JVM tests).
 */
fun isDeviceNetworkAvailable(context: Context?): Boolean {
    if (context == null) return true
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Throwable) {
        true
    }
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
 * Observes live per-region offline map download states from [OfflineMapDownloadWorker] (or an
 * injected [downloadsFlowOverride] / [LocalOfflineMapDownloadsFlow] in tests) with zero Frame-0
 * flicker when returning from `OfflineMapsScreen` (`REQ-MAP-074.3`, `ATT-9864`).
 */
@Composable
fun rememberOfflineMapDownloadStates(
    downloadsFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
): Map<String, OfflineMapDownloadState> {
    val context = LocalContext.current
    val overrideFlow = downloadsFlowOverride ?: LocalOfflineMapDownloadsFlow.current
    val flow = remember(context, overrideFlow) {
        overrideFlow ?: OfflineMapDownloadWorker.observeDownloads(context)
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
 * installed `.map` header metadata (loaded once per screen/list on `Dispatchers.IO` and
 * refreshed automatically on [OfflineMapTileProviderManager.observeRevision] changes and on
 * active $\rightarrow$ `SUCCEEDED` download completions) (`REQ-MAP-074.2`, `REQ-MAP-074.3`,
 * `ATT-9864`).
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
        val downloadStates = rememberOfflineMapDownloadStates(downloadsFlowOverride)
        val installedMaps = installedMapsOverride
            ?: rememberInstalledOfflineMapsWithDownloadReload(context, downloadStates)
        OfflineCoverageEnvironment(
            shouldCheck = true,
            installedMaps = installedMaps,
            downloadsByRegionId = downloadStates
        )
    }
}

@Composable
private fun rememberInstalledOfflineMapsWithDownloadReload(
    context: Context,
    downloadStates: Map<String, OfflineMapDownloadState>
): List<InstalledOfflineMap>? {
    val revision by remember(context) {
        OfflineMapTileProviderManager.observeRevision(context)
    }.collectAsStateWithLifecycle()

    val completionTracker = remember(context) { ActiveDownloadCompletionTracker() }
    var completionRefreshEpoch by remember(context) { mutableIntStateOf(0) }

    LaunchedEffect(context, downloadStates) {
        if (completionTracker.recordAndDetectNewlySucceeded(downloadStates)) {
            withContext(Dispatchers.IO) {
                OfflineMapTileProviderManager.reload(context)
            }
            completionRefreshEpoch += 1
        }
    }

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
 *
 * Returns `null` while coverage evaluation is disabled (`!coverageEnv.shouldCheck`), while
 * installed map headers are still loading, or during a cold tile-index check so no premature
 * `Offline ready` badge flashes before `.map` tile-index verification completes.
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
 * download state (`ENQUEUED`, `RUNNING` with stop-dot-free progress bar & percentage, `FAILED`
 * retry, `CANCELLED` reset, and automatic dismissal on `SUCCEEDED` reload) (`REQ-MAP-074.3`,
 * `ATT-9864`).
 *
 * Uses WCAG AAA amber warning tokens (`docs/design_guidelines.md §5.4`) — never primary blue —
 * and renders nothing when [coverage] is `FULLY_COVERED` or `UNKNOWN`.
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

@Composable
private fun CoverageBannerHeader(
    coverage: OfflineRouteCoverageResult,
    palette: WarningSurfacePalette,
    onDismiss: (() -> Unit)?
) {
    val title = when (coverage.status) {
        OfflineRouteCoverageStatus.PARTIALLY_COVERED ->
            stringResource(R.string.offline_route_coverage_partial_title, coverage.coveragePercent)
        else ->
            stringResource(R.string.offline_route_coverage_missing_title)
    }
    val subtitle = resolveCoverageBannerSubtitle(coverage)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CloudOff,
            contentDescription = null,
            tint = palette.actionAccentColor,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onDismiss != null) {
            CoverageBannerDismissButton(contentColor = palette.contentColor, onDismiss = onDismiss)
        }
    }
}

@Composable
private fun resolveCoverageBannerSubtitle(coverage: OfflineRouteCoverageResult): String {
    val missingRegions = coverage.missingRegions
    val missingNames = remember(missingRegions) {
        missingRegions.joinToString(", ") { it.displayName }
    }
    return if (missingRegions.isNotEmpty()) {
        stringResource(
            R.string.offline_route_coverage_missing_regions_format,
            missingNames,
            coverage.totalMissingApproxMb
        )
    } else {
        stringResource(R.string.offline_route_coverage_uncatalogued_hint)
    }
}

@Composable
private fun CoverageBannerDismissButton(
    contentColor: Color,
    onDismiss: () -> Unit
) {
    IconButton(
        onClick = onDismiss,
        modifier = Modifier
            .size(32.dp)
            .testTag(OfflineRouteCoverageTestTags.DISMISS_BUTTON)
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.offline_route_coverage_dismiss),
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun CoverageBannerActionBody(
    missingRegions: List<OfflineMapRegion>,
    downloadUiState: OfflineRouteCoverageDownloadUiState,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    if (missingRegions.isEmpty()) {
        if (onOpenOfflineMaps != null) {
            CoverageBannerUncataloguedButton(palette = palette, onOpenOfflineMaps = onOpenOfflineMaps)
        }
        return
    }
    when (downloadUiState) {
        is OfflineRouteCoverageDownloadUiState.Running -> CoverageBannerRunningBody(
            state = downloadUiState,
            palette = palette,
            onCancelDownload = onCancelDownload,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        is OfflineRouteCoverageDownloadUiState.Queued -> CoverageBannerQueuedBody(
            state = downloadUiState,
            palette = palette,
            onCancelDownload = onCancelDownload,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        is OfflineRouteCoverageDownloadUiState.Failed -> CoverageBannerFailedBody(
            state = downloadUiState,
            missingRegions = missingRegions,
            palette = palette,
            onDownloadRegions = onDownloadRegions,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        OfflineRouteCoverageDownloadUiState.Idle -> CoverageBannerIdleBody(
            missingRegions = missingRegions,
            palette = palette,
            onDownloadRegions = onDownloadRegions,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
    }
}

@Composable
private fun CoverageBannerRunningBody(
    state: OfflineRouteCoverageDownloadUiState.Running,
    palette: WarningSurfacePalette,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val statusText = if (state.progressPercent != null) {
        stringResource(
            R.string.offline_route_coverage_downloading_region_percent,
            state.activeRegion.displayName,
            state.progressPercent
        )
    } else {
        stringResource(
            R.string.offline_route_coverage_downloading_region_indeterminate,
            state.activeRegion.displayName
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CoverageSpinnerStatusRow(
            text = statusText,
            palette = palette,
            testTag = OfflineRouteCoverageTestTags.DOWNLOADING_STATUS
        )
        CoverageDownloadProgressBar(
            progressFraction = state.progressFraction,
            accentColor = palette.actionAccentColor
        )
        if (onCancelDownload != null || onOpenOfflineMaps != null) {
            CoverageSecondaryActionsRow(
                actionAccentColor = palette.actionAccentColor,
                onCancel = onCancelDownload?.let { cancel -> { cancel(listOf(state.activeRegion.id)) } },
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageSpinnerStatusRow(
    text: String,
    palette: WarningSurfacePalette,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
            color = palette.actionAccentColor
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CoverageDownloadProgressBar(
    progressFraction: Float?,
    accentColor: Color
) {
    val trackColor = accentColor.copy(alpha = PROGRESS_TRACK_ALPHA)
    val modifier = Modifier
        .fillMaxWidth()
        .height(6.dp)
        .clip(RoundedCornerShape(3.dp))
        .testTag(OfflineRouteCoverageTestTags.DOWNLOAD_PROGRESS_BAR)
    if (progressFraction != null) {
        LinearProgressIndicator(
            progress = { progressFraction },
            color = accentColor,
            trackColor = trackColor,
            drawStopIndicator = {},
            gapSize = 0.dp,
            modifier = modifier
        )
    } else {
        LinearProgressIndicator(
            color = accentColor,
            trackColor = trackColor,
            gapSize = 0.dp,
            modifier = modifier
        )
    }
}

@Composable
private fun CoverageBannerQueuedBody(
    state: OfflineRouteCoverageDownloadUiState.Queued,
    palette: WarningSurfacePalette,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineRouteCoverageTestTags.QUEUED_STATUS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = palette.actionAccentColor
            )
            Text(
                text = stringResource(R.string.offline_route_coverage_download_queued),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        if (onCancelDownload != null || onOpenOfflineMaps != null) {
            CoverageSecondaryActionsRow(
                actionAccentColor = palette.actionAccentColor,
                onCancel = onCancelDownload?.let { cancel -> { cancel(state.regionIds) } },
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageBannerFailedBody(
    state: OfflineRouteCoverageDownloadUiState.Failed,
    missingRegions: List<OfflineMapRegion>,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val errorResId = if (state.errorCode == OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE) {
        R.string.offline_maps_status_failed_space
    } else {
        R.string.offline_maps_status_failed
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineRouteCoverageTestTags.FAILED_STATUS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(errorResId),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        CoveragePrimaryCtaRow(
            label = stringResource(R.string.offline_route_coverage_retry_download_cta),
            icon = Icons.Default.Refresh,
            palette = palette,
            onPrimaryClick = { onDownloadRegions(missingRegions) },
            onOpenOfflineMaps = onOpenOfflineMaps
        )
    }
}

@Composable
private fun CoverageBannerIdleBody(
    missingRegions: List<OfflineMapRegion>,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val ctaLabel = if (missingRegions.size == 1) {
        stringResource(
            R.string.offline_route_coverage_download_region_cta,
            missingRegions.first().displayName
        )
    } else {
        stringResource(
            R.string.offline_route_coverage_download_regions_cta,
            missingRegions.size
        )
    }
    CoveragePrimaryCtaRow(
        label = ctaLabel,
        icon = Icons.Default.Download,
        palette = palette,
        onPrimaryClick = { onDownloadRegions(missingRegions) },
        onOpenOfflineMaps = onOpenOfflineMaps
    )
}

@Composable
private fun CoveragePrimaryCtaRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    palette: WarningSurfacePalette,
    onPrimaryClick: () -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onPrimaryClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.actionAccentColor,
                contentColor = palette.containerColor
            ),
            modifier = Modifier
                .weight(1f)
                .testTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onOpenOfflineMaps != null) {
            ManageOfflineMapsTextButton(
                actionAccentColor = palette.actionAccentColor,
                onClick = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageBannerUncataloguedButton(
    palette: WarningSurfacePalette,
    onOpenOfflineMaps: () -> Unit
) {
    Button(
        onClick = onOpenOfflineMaps,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.actionAccentColor,
            contentColor = palette.containerColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON)
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.offline_maps_menu_shortcut),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CoverageSecondaryActionsRow(
    actionAccentColor: Color,
    onCancel: (() -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onCancel != null) {
            TextButton(
                onClick = onCancel,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = actionAccentColor),
                modifier = Modifier.testTag(OfflineRouteCoverageTestTags.CANCEL_BUTTON)
            ) {
                Text(
                    text = stringResource(R.string.offline_maps_action_cancel),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onOpenOfflineMaps != null) {
            ManageOfflineMapsTextButton(
                actionAccentColor = actionAccentColor,
                onClick = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun ManageOfflineMapsTextButton(
    actionAccentColor: Color,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = actionAccentColor),
        modifier = Modifier.testTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON)
    ) {
        Text(
            text = stringResource(R.string.offline_route_coverage_manage_cta),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact, subtle offline coverage pill for route cards, list items, and route headers
 * (`REQ-MAP-074.3`, `ATT-9864`).
 *
 * - `FULLY_COVERED`: subtle green *"Offline ready"* indicator (non-intrusive, informational only).
 * - Missing/partial coverage: compact amber chip reflecting live download status (`ENQUEUED`
 *   spinner, `RUNNING` live `%`, `FAILED` retryable hint, or idle missing region CTA).
 */
@Composable
fun OfflineRouteCoverageChip(
    coverage: OfflineRouteCoverageResult,
    modifier: Modifier = Modifier,
    downloadStates: Map<String, OfflineMapDownloadState> = emptyMap(),
    isQueued: Boolean = false,
    onMissingClick: (() -> Unit)? = null
) {
    if (coverage.status == OfflineRouteCoverageStatus.UNKNOWN) return

    if (coverage.isFullyCovered) {
        OfflineReadyChip(modifier = modifier)
        return
    }

    val palette = rememberWarningSurfacePalette()
    val downloadUiState = remember(coverage.missingRegions, downloadStates, isQueued) {
        resolveRouteCoverageDownloadUiState(
            missingRegions = coverage.missingRegions,
            downloadStates = downloadStates,
            fallbackIsQueued = isQueued
        )
    }
    val isActiveDownload = downloadUiState is OfflineRouteCoverageDownloadUiState.Running ||
        downloadUiState is OfflineRouteCoverageDownloadUiState.Queued
    val chipModifier = modifier
        .testTag(OfflineRouteCoverageTestTags.MISSING_CHIP)
        .let { base ->
            if (onMissingClick != null && !isActiveDownload) base.clickable(onClick = onMissingClick) else base
        }

    Surface(
        modifier = chipModifier,
        shape = RoundedCornerShape(8.dp),
        color = palette.containerColor,
        contentColor = palette.contentColor,
        border = BorderStroke(0.75.dp, palette.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CoverageMissingChipLeadingIndicator(
                downloadUiState = downloadUiState,
                iconColor = palette.actionAccentColor
            )
            Text(
                text = resolveMissingChipLabel(coverage, downloadUiState),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (downloadUiState is OfflineRouteCoverageDownloadUiState.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    palette.contentColor
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OfflineReadyChip(modifier: Modifier = Modifier) {
    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_LUMINANCE_THRESHOLD
    val bgColor = if (isDark) {
        TTColor.ConnectionConnected.copy(alpha = READY_CHIP_DARK_BG_ALPHA)
    } else {
        TTColor.LocationBadgeHomeContainer
    }
    val fgColor = if (isDark) TTColor.WPrimeBalGreen else TTColor.LocationBadgeHomeContent

    Surface(
        modifier = modifier.testTag(OfflineRouteCoverageTestTags.READY_CHIP),
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        contentColor = fgColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.offline_route_coverage_ready_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CoverageMissingChipLeadingIndicator(
    downloadUiState: OfflineRouteCoverageDownloadUiState,
    iconColor: Color
) {
    when (downloadUiState) {
        is OfflineRouteCoverageDownloadUiState.Running,
        is OfflineRouteCoverageDownloadUiState.Queued -> CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 1.75.dp,
            color = iconColor
        )
        is OfflineRouteCoverageDownloadUiState.Failed -> Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp)
        )
        OfflineRouteCoverageDownloadUiState.Idle -> Icon(
            imageVector = Icons.Default.CloudOff,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun resolveMissingChipLabel(
    coverage: OfflineRouteCoverageResult,
    downloadUiState: OfflineRouteCoverageDownloadUiState
): String = when (downloadUiState) {
    is OfflineRouteCoverageDownloadUiState.Running -> {
        if (downloadUiState.progressPercent != null) {
            stringResource(
                R.string.offline_route_coverage_chip_downloading_percent,
                downloadUiState.activeRegion.displayName,
                downloadUiState.progressPercent
            )
        } else {
            stringResource(
                R.string.offline_route_coverage_chip_downloading_indeterminate,
                downloadUiState.activeRegion.displayName
            )
        }
    }
    is OfflineRouteCoverageDownloadUiState.Queued ->
        stringResource(R.string.offline_route_coverage_download_queued)
    is OfflineRouteCoverageDownloadUiState.Failed -> {
        val errorRes = if (downloadUiState.errorCode == OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE) {
            R.string.offline_maps_status_failed_space
        } else {
            R.string.offline_maps_status_failed
        }
        stringResource(errorRes)
    }
    OfflineRouteCoverageDownloadUiState.Idle -> when {
        coverage.missingRegions.size == 1 -> stringResource(
            R.string.offline_route_coverage_chip_missing_region,
            coverage.missingRegions.first().displayName
        )
        coverage.missingRegions.size > 1 -> stringResource(
            R.string.offline_route_coverage_chip_missing_count,
            coverage.missingRegions.size
        )
        else -> stringResource(R.string.offline_route_coverage_chip_incomplete)
    }
}

/**
 * Stateful pre-ride active route offline map coverage prompt for the Control Tracking screen
 * (`TrackingTabsScreen.kt`) (`REQ-MAP-074.3`, `ATT-9864`).
 *
 * Completely silent when online in Google Maps mode, when tracking is already active, or when
 * the active route is 100% covered by installed `.map` files (Acceptance Criterion 2).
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
    val coverage = rememberOfflineRouteCoverage(route = activeRoute, coverageEnv = env) ?: return
    if (!coverage.needsDownload) return

    var dismissedForRouteId by rememberSaveable { mutableStateOf<Long?>(null) }
    if (dismissedForRouteId == activeRoute.summary.id) return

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

@Preview(name = "Coverage Banner - Partial Light", showBackground = true)
@Preview(name = "Coverage Banner - Partial Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerPartialPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(sachsen)
                ),
                onDownloadRegions = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Queued Light", showBackground = true)
@Preview(name = "Coverage Banner - Queued Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerQueuedPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(sachsen)
                ),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.ENQUEUED
                    )
                ),
                onDownloadRegions = {},
                onCancelDownload = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Downloading Light", showBackground = true)
@Preview(name = "Coverage Banner - Downloading Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerDownloadingPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(sachsen)
                ),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.RUNNING,
                        bytesDownloaded = 76_000_000L,
                        totalBytes = 170_000_000L,
                        progressFraction = 0.45f
                    )
                ),
                onDownloadRegions = {},
                onCancelDownload = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Failed Light", showBackground = true)
@Preview(name = "Coverage Banner - Failed Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerFailedPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(sachsen)
                ),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.FAILED,
                        errorCode = OfflineMapDownloadWorker.ERR_HTTP_ERROR
                    )
                ),
                onDownloadRegions = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Chips - Light", showBackground = true)
@Preview(name = "Coverage Chips - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageChipsPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineRouteCoverageChip(
                        coverage = OfflineRouteCoverageResult(
                            status = OfflineRouteCoverageStatus.FULLY_COVERED,
                            coveragePercent = 100,
                            totalSampledPoints = 20,
                            coveredPointCount = 20
                        )
                    )
                    OfflineRouteCoverageChip(
                        coverage = OfflineRouteCoverageResult(
                            status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                            coveragePercent = 55,
                            totalSampledPoints = 20,
                            coveredPointCount = 11,
                            missingRegions = listOf(sachsen)
                        ),
                        onMissingClick = {}
                    )
                }
                OfflineRouteCoverageChip(
                    coverage = OfflineRouteCoverageResult(
                        status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                        coveragePercent = 55,
                        totalSampledPoints = 20,
                        coveredPointCount = 11,
                        missingRegions = listOf(sachsen)
                    ),
                    downloadStates = mapOf(
                        sachsen.id to OfflineMapDownloadState(
                            regionId = sachsen.id,
                            status = OfflineMapDownloadStatus.RUNNING,
                            bytesDownloaded = 3_400_000L,
                            totalBytes = 170_000_000L,
                            progressFraction = 0.02f
                        )
                    )
                )
            }
        }
    }
}
