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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.withContext

/**
 * Deterministic semantics test tags for pre-ride offline route coverage indicators & banners
 * (`REQ-MAP-074.3`, `TST-MAP-077.3`).
 */
object OfflineRouteCoverageTestTags {
    const val BANNER = "offline_route_coverage_banner"
    const val DOWNLOAD_BUTTON = "offline_route_coverage_download_button"
    const val MANAGE_BUTTON = "offline_route_coverage_manage_button"
    const val DISMISS_BUTTON = "offline_route_coverage_dismiss_button"
    const val QUEUED_STATUS = "offline_route_coverage_queued_status"
    const val READY_CHIP = "offline_route_coverage_ready_chip"
    const val MISSING_CHIP = "offline_route_coverage_missing_chip"
}

/**
 * Snapshot of the offline-coverage evaluation environment (`REQ-MAP-074.2`, `REQ-MAP-074.3`).
 *
 * When [shouldCheck] is `false` (online Google Maps mode), all route coverage UI stays silent.
 * When [installedMaps] is `null`, header metadata is still loading asynchronously on `Dispatchers.IO`
 * so no premature warning flashes on screen.
 */
@Immutable
data class OfflineCoverageEnvironment(
    val shouldCheck: Boolean,
    val installedMaps: List<InstalledOfflineMap>?
)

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
 * Observes [MapBaseSource], network availability, and installed `.map` header metadata (loaded
 * once per screen/list on `Dispatchers.IO` and refreshed automatically on
 * [OfflineMapTileProviderManager.observeRevision] changes) (`REQ-MAP-074.2`, `REQ-MAP-074.3`).
 */
@Composable
fun rememberOfflineCoverageEnvironment(
    baseSourceOverride: MapBaseSource? = null,
    isNetworkAvailableOverride: Boolean? = null,
    installedMapsOverride: List<InstalledOfflineMap>? = null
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

    if (!shouldCheck) {
        return OfflineCoverageEnvironment(shouldCheck = false, installedMaps = emptyList())
    }
    if (installedMapsOverride != null) {
        return OfflineCoverageEnvironment(shouldCheck = true, installedMaps = installedMapsOverride)
    }

    val revision by remember(context) {
        OfflineMapTileProviderManager.observeRevision(context)
    }.collectAsStateWithLifecycle()

    val loadedMaps by produceState<List<InstalledOfflineMap>?>(
        initialValue = null,
        key1 = context,
        key2 = revision,
        key3 = shouldCheck
    ) {
        value = withContext(Dispatchers.IO) {
            OfflineMapRepository.listInstalledMaps(context)
        }
    }

    return OfflineCoverageEnvironment(
        shouldCheck = true,
        installedMaps = loadedMaps
    )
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
 * offline `.map` bounds and offering a 1-tap regional download (`REQ-MAP-074.3`).
 *
 * Uses WCAG AAA amber warning tokens (`docs/design_guidelines.md §5.4`) — never primary blue —
 * and renders nothing when [coverage] is `FULLY_COVERED` or `UNKNOWN`.
 */
@Composable
fun OfflineRouteCoverageBanner(
    coverage: OfflineRouteCoverageResult,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    modifier: Modifier = Modifier,
    enqueuedRegionIds: Set<String> = emptySet(),
    onOpenOfflineMaps: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    compact: Boolean = false
) {
    if (!coverage.needsDownload) return

    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < 0.5
    val containerColor = if (isDark) DarkWarningContainer else LightWarningContainer
    val contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer
    val borderColor = if (isDark) DarkWarning.copy(alpha = 0.45f) else LightWarningBorder
    val actionAccentColor = if (isDark) DarkWarningAction else LightWarningAction

    val title = when (coverage.status) {
        OfflineRouteCoverageStatus.PARTIALLY_COVERED ->
            stringResource(R.string.offline_route_coverage_partial_title, coverage.coveragePercent)
        else ->
            stringResource(R.string.offline_route_coverage_missing_title)
    }

    val missingRegions = coverage.missingRegions
    val allMissingQueued = missingRegions.isNotEmpty() &&
        missingRegions.all { it.id in enqueuedRegionIds }
    val missingNames = remember(missingRegions) {
        missingRegions.joinToString(", ") { it.displayName }
    }

    val subtitle = if (missingRegions.isNotEmpty()) {
        stringResource(
            R.string.offline_route_coverage_missing_regions_format,
            missingNames,
            coverage.totalMissingApproxMb
        )
    } else {
        stringResource(R.string.offline_route_coverage_uncatalogued_hint)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OfflineRouteCoverageTestTags.BANNER),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CloudOff,
                    contentDescription = null,
                    tint = actionAccentColor,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onDismiss != null) {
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
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (missingRegions.isNotEmpty()) {
                    if (allMissingQueued) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .testTag(OfflineRouteCoverageTestTags.QUEUED_STATUS),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = actionAccentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.offline_route_coverage_download_queued),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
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
                        Button(
                            onClick = { onDownloadRegions(missingRegions) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = actionAccentColor,
                                contentColor = containerColor
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = ctaLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (onOpenOfflineMaps != null) {
                        TextButton(
                            onClick = onOpenOfflineMaps,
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
                } else if (onOpenOfflineMaps != null) {
                    Button(
                        onClick = onOpenOfflineMaps,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = actionAccentColor,
                            contentColor = containerColor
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
            }
        }
    }
}

/**
 * Compact, subtle offline coverage pill for route cards, list items, and route headers
 * (`REQ-MAP-074.3`).
 *
 * - `FULLY_COVERED`: subtle green *"Offline ready"* indicator (non-intrusive, informational only).
 * - Missing/partial coverage: compact amber chip identifying the missing region (optionally
 *   clickable for 1-tap download or jumping to `OfflineMapsScreen`).
 */
@Composable
fun OfflineRouteCoverageChip(
    coverage: OfflineRouteCoverageResult,
    modifier: Modifier = Modifier,
    isQueued: Boolean = false,
    onMissingClick: (() -> Unit)? = null
) {
    if (coverage.status == OfflineRouteCoverageStatus.UNKNOWN) return

    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < 0.5

    if (coverage.isFullyCovered) {
        val bgColor = if (isDark) {
            TTColor.ConnectionConnected.copy(alpha = 0.2f)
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
        return
    }

    val bgColor = if (isDark) DarkWarningContainer else LightWarningContainer
    val fgColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer
    val borderColor = if (isDark) DarkWarning.copy(alpha = 0.45f) else LightWarningBorder
    val iconColor = if (isDark) DarkWarningAction else LightWarningAction

    val label = when {
        isQueued -> stringResource(R.string.offline_route_coverage_download_queued)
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

    val chipModifier = modifier
        .testTag(OfflineRouteCoverageTestTags.MISSING_CHIP)
        .let { base -> if (onMissingClick != null && !isQueued) base.clickable(onClick = onMissingClick) else base }

    Surface(
        modifier = chipModifier,
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isQueued) Icons.Default.CheckCircle else Icons.Default.CloudOff,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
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

/**
 * Stateful pre-ride active route offline map coverage prompt for the Control Tracking screen
 * (`TrackingTabsScreen.kt`) (`REQ-MAP-074.3`).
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

    var enqueuedIds by remember(activeRoute.summary.id) { mutableStateOf<Set<String>>(emptySet()) }

    OfflineRouteCoverageBanner(
        coverage = coverage,
        enqueuedRegionIds = enqueuedIds,
        onDownloadRegions = { regions ->
            val started = enqueueMissingOfflineMapRegions(context, regions)
            if (started.isNotEmpty()) {
                enqueuedIds = enqueuedIds + started
            } else {
                openOfflineMaps?.invoke()
            }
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
    val alsace = OfflineMapCatalog.findById("eu_france_alsace")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(alsace)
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
    val alsace = OfflineMapCatalog.findById("eu_france_alsace")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = OfflineRouteCoverageResult(
                    status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
                    coveragePercent = 64,
                    totalSampledPoints = 50,
                    coveredPointCount = 32,
                    missingRegions = listOf(alsace)
                ),
                enqueuedRegionIds = setOf(alsace.id),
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
    val alsace = OfflineMapCatalog.findById("eu_france_alsace")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                        missingRegions = listOf(alsace)
                    ),
                    onMissingClick = {}
                )
            }
        }
    }
}
