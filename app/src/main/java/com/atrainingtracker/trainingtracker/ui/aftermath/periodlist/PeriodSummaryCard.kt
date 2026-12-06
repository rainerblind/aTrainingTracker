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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.*
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.DarkMapStyle
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsUnavailablePlaceholder
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsWarmingUpPlaceholder
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.offline.MapBaseSource
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPreferences
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewCanvas
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjection
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLngBounds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

private const val PERIOD_OSM_PREVIEW_PADDING_DP = 20f

/**
 * Provides a high-fidelity analytical summary card for a specific time range.
 *
 * This card establishes the visual identity for the Periods module, featuring:
 * 1. **Primary Metrics**: Bold representation of volume and count.
 * 2. **Analytical Breakdown**: Sport-specific and detailed session summaries.
 * 3. **Spatial Preview**: An instant mini-map showing the geographic reach of the period.
 *
 * @param summary The data model containing all aggregated metrics and spatial anchors.
 */
/**
 * Provides a high-fidelity analytical summary card for a specific time range.
 *
 * This card establishes the visual identity for the Periods module, featuring:
 * 1. **Primary Metrics**: Bold representation of volume and count.
 * 2. **Analytical Breakdown**: Sport-specific and detailed session summaries.
 * 3. **Spatial Preview**: An instant mini-map showing the geographic reach of the period.
 *
 * Architectural Role: List item component for historical summaries.
 * @param summary The data model containing all aggregated metrics and spatial anchors.
 */
@Composable
fun PeriodSummaryCard(
    summary: PeriodSummary,
    isPlayServiceAvailable: Boolean,
    onHeaderClick: (PeriodSummary) -> Unit,
    onMapClick: (PeriodSummary) -> Unit,
    onSportClick: (PeriodSummary, BSportType) -> Unit,
    onLongestWorkoutClick: (PeriodSummary, BSportType, Long) -> Unit,
    modifier: Modifier = Modifier,
    activeMetric: PeriodBarMetric = PeriodBarMetric.DURATION,
    onDayCellClick: ((PeriodSummary, BSportType, java.time.LocalDate, DailySportActivity?) -> Unit)? = null
) {
    PeriodSummaryCard(
        summary = summary,
        isPlayServiceAvailable = isPlayServiceAvailable,
        onHeaderClick = onHeaderClick,
        onMapClick = { s, _ -> onMapClick(s) },
        onSportClick = onSportClick,
        onLongestWorkoutClick = onLongestWorkoutClick,
        modifier = modifier,
        activeMetric = activeMetric,
        onDayCellClick = onDayCellClick
    )
}

@Composable
fun PeriodSummaryCard(
    summary: PeriodSummary,
    isPlayServiceAvailable: Boolean,
    onHeaderClick: (PeriodSummary) -> Unit,
    onMapClick: (PeriodSummary, String?) -> Unit,
    onSportClick: (PeriodSummary, BSportType) -> Unit,
    onLongestWorkoutClick: (PeriodSummary, BSportType, Long) -> Unit,
    modifier: Modifier = Modifier,
    activeMetric: PeriodBarMetric = PeriodBarMetric.DURATION,
    onDayCellClick: ((PeriodSummary, BSportType, java.time.LocalDate, DailySportActivity?) -> Unit)? = null
) {
    val df = DistanceFormatter()
    val tf = TimeFormatter()
    val af = AltitudeFormatter()

    MappableListItem(
        modifier = modifier,
        onClick = { onHeaderClick(summary) }
    ) {
            // --- 1. CONTENT SECTION ---
            Column(modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)) {
                // PERIOD HEADER
                Surface(
                    onClick = { onHeaderClick(summary) },
                    color = Color.Transparent,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val icon = when (summary.periodType) {
                                PeriodType.DAY -> Icons.Default.CalendarToday
                                PeriodType.WEEK -> Icons.Default.DateRange
                                PeriodType.MONTH -> Icons.Default.CalendarMonth
                                PeriodType.YEAR -> Icons.Default.CalendarMonth
                            }

                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = summary.periodLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = summary.getLocalizedDateRange(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_time_active),
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = tf.format_with_units(summary.totalDurationSec),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.workout_periods__workouts,
                                        summary.totalWorkouts,
                                        summary.totalWorkouts
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val periodStartDate = remember(summary.startTimestampS) {
                    java.time.Instant.ofEpochSecond(summary.startTimestampS)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDate()
                }
                val periodEndDate = remember(summary.endTimestampS) {
                    java.time.Instant.ofEpochSecond(summary.endTimestampS)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDate()
                }

                // SPORT SPECIFIC BREAKDOWN
                summary.sportStats.entries.forEachIndexed { index, entry ->
                    val (bSportType, stats) = entry
                    val contribution = if (summary.periodType == PeriodType.YEAR) {
                        summary.yearlySportContributions[bSportType]
                    } else null

                    val dailyContribution = if (summary.periodType == PeriodType.WEEK || summary.periodType == PeriodType.MONTH) {
                        summary.dailySportContributions[bSportType]
                    } else null

                    SportStatsRow(
                        bSportType = bSportType,
                        stats = stats,
                        tf = tf, df = df, af = af,
                        showDetails = true,
                        yearlyContribution = contribution,
                        dailyContribution = dailyContribution,
                        periodType = summary.periodType,
                        startDate = periodStartDate,
                        endDate = periodEndDate,
                        activeMetric = activeMetric,
                        onDayCellClick = onDayCellClick?.let { callback ->
                            { date: LocalDate, dayActivity: DailySportActivity? ->
                                callback(summary, bSportType, date, dayActivity)
                            }
                        },
                        onClick = { onSportClick(summary, bSportType) },
                        onLongestWorkoutClick = { workoutId -> onLongestWorkoutClick(summary, bSportType, workoutId) }
                    )
                    if (index < summary.sportStats.size - 1) {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }

            // --- 2. THE MAP SECTION ---
            val hasMapPolylines = summary.polylines.isNotEmpty() || summary.workoutIdToPolylineMap.isNotEmpty()
            if (canRenderPeriodMapSection(hasMapPolylines, isPlayServiceAvailable)) {
                val context = LocalContext.current
                val mapState by produceState(
                    initialValue = PeriodCardMapState(isReady = false),
                    keys = arrayOf(
                        summary.sortKey,
                        summary.workoutIdToPolylineMap.hashCode(),
                        summary.polylines.hashCode(),
                        summary.primaryRegionSummary
                    )
                ) {
                    value = prepareCardMapPreview(summary, context)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                ) {
                    if (mapState.isReady && mapState.primaryPaths.isNotEmpty()) {
                        PeriodMultiWorkoutMap(
                            summary = summary,
                            paths = mapState.primaryPaths,
                            onMapClick = { onMapClick(summary, mapState.activeRegionId) },
                            bounds = mapState.bounds,
                            precomputedVisuals = mapState.visuals,
                            renderVectorPolylines = mapState.renderVectorPolylines
                        )

                        // Multi-region badge indicator when period spans multiple regions (ATT-1151)
                        if (mapState.regionCount > 1) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .padding(start = 12.dp, top = 12.dp, end = 12.dp)
                                    .align(Alignment.TopStart),
                                shadowElevation = 2.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_map),
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    val regionText = if (!mapState.primaryRegionName.isNullOrBlank()) {
                                        stringResource(
                                            R.string.workout_periods__primary_named_region_format,
                                            mapState.primaryRegionName ?: "",
                                            mapState.primaryRegionPathsCount.coerceAtLeast(1)
                                        )
                                    } else {
                                        stringResource(
                                            R.string.workout_periods__primary_region_format,
                                            1,
                                            mapState.primaryRegionPathsCount.coerceAtLeast(1)
                                        )
                                    }
                                    Text(
                                        text = regionText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else if (mapState.isReady) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Text(stringResource(R.string.period_no_gps_data), style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Bottom Scrim for visual transition
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.scrim.copy(alpha = TTAlpha.Ghost)
                                    )
                                )
                            )
                    )
                }
            }
        }
    }

@Composable
fun SportStatsRow(
    bSportType: BSportType,
    stats: SportStats,
    tf: TimeFormatter,
    df: DistanceFormatter,
    af: AltitudeFormatter,
    showDetails: Boolean = false,
    yearlyContribution: YearlySportContribution? = null,
    dailyContribution: DailySportContribution? = null,
    periodType: PeriodType = PeriodType.YEAR,
    startDate: LocalDate = LocalDate.now(),
    endDate: LocalDate = LocalDate.now(),
    activeMetric: PeriodBarMetric = PeriodBarMetric.DURATION,
    onDayCellClick: ((LocalDate, DailySportActivity?) -> Unit)? = null,
    onClick: () -> Unit,
    onLongestWorkoutClick: (Long) -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = TTAlpha.SemiTransparent)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // MAIN SPORT HEADER
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = bSportType.iconResId),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = Color.Unspecified
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(bSportType.stringResId),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.workout_periods__workouts,
                            stats.count,
                            stats.count
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    MetricItem(
                        iconRes = R.drawable.ic_time_active,
                        value = tf.format_with_units(stats.totalDurationSec),
                        isPrimary = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MetricItem(R.drawable.ic_distance, df.format_with_units(stats.totalDistanceMeters), isPrimary = true)
                        Spacer(modifier = Modifier.width(8.dp))
                        MetricItem(R.drawable.ic_ascent, af.format_with_units(stats.totalAscentMeters))
                    }
                }
            }

            // EMBEDDED YEARLY CONTRIBUTION GRID (REQ-PER-025.8, ATT-5076)
            if (yearlyContribution != null) {
                Spacer(modifier = Modifier.height(10.dp))
                YearlyContributionGrid(
                    contribution = yearlyContribution,
                    activeMetric = activeMetric,
                    onDayClick = { date, activity ->
                        onDayCellClick?.invoke(date, activity)
                    },
                    showCard = false,
                    showSportHeader = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // EMBEDDED DAILY ACTIVITY STRIP (REQ-PER-027, ATT-5195)
            if (dailyContribution != null && (periodType == PeriodType.WEEK || periodType == PeriodType.MONTH)) {
                Spacer(modifier = Modifier.height(10.dp))
                DailyActivityStrip(
                    sportType = bSportType,
                    periodType = periodType,
                    startDate = startDate,
                    endDate = endDate,
                    dailyContribution = dailyContribution,
                    activeMetric = activeMetric,
                    onDayClick = { date, activity ->
                        onDayCellClick?.invoke(date, activity)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // NESTED DETAILS
            val longestWorkout = stats.longestWorkout
            val showLongestWorkout = stats.count > 1 && longestWorkout != null && longestWorkout.durationSec > 0
            if (showDetails && (stats.detailedSportStats.size > 1 || showLongestWorkout)) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Subtle)
                )

                // Sub-Sport Types
                if (stats.detailedSportStats.size > 1) {
                    stats.detailedSportStats.forEach { (name, detailed) ->
                        CompactMetricRow(
                            label = name,
                            count = detailed.count,
                            distance = df.format_with_units(detailed.totalDistanceMeters),
                            duration = tf.format_with_units(detailed.totalDurationSec)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                // Longest Workout Highlight
                if (showLongestWorkout) {
                    // longestWorkout is smart-cast to non-null because it's a local val and showLongestWorkout checks for null
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        modifier = Modifier.clickable { onLongestWorkoutClick(longestWorkout.id) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.workout_periods__longest_workout),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                letterSpacing = 0.5.sp
                            )
                            MetricItem(
                                iconRes = R.drawable.ic_time_active,
                                value = tf.format_with_units(longestWorkout.durationSec),
                                isPrimary = true,
                                iconSize = 14.dp,
                                valueStyle = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = longestWorkout.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MetricItem(
                                    R.drawable.ic_distance,
                                    df.format_with_units(longestWorkout.distanceMeters),
                                    isPrimary = true,
                                    iconSize = 14.dp,
                                    valueStyle = MaterialTheme.typography.bodySmall
                                )
                                MetricItem(
                                    R.drawable.ic_ascent,
                                    af.format_with_units(longestWorkout.ascentMeters),
                                    iconSize = 14.dp,
                                    valueStyle = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CompactMetricRow(label: String, count: Int, distance: String, duration: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$label ($count)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MetricItem(
                iconRes = R.drawable.ic_distance,
                value = distance,
                iconSize = 14.dp,
                valueStyle = MaterialTheme.typography.bodySmall
            )
            MetricItem(
                iconRes = R.drawable.ic_time_active,
                value = duration,
                isPrimary = true,
                iconSize = 14.dp,
                valueStyle = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * Factory contract creating [GoogleMapOptions] for period card mini-maps (ATT-7666 / REQ-PER-039.4 / TST-PER-047.4).
 * Vector polylines operate in lite mode (`liteMode(true)`) to prevent OpenGL thread accumulation,
 * while tile overlays (e.g. heatmap) utilize regular mode as lite mode does not support TileOverlay.
 */
fun createPeriodMapOptions(hasHeatmap: Boolean): GoogleMapOptions =
    GoogleMapOptions().liteMode(!hasHeatmap)

@Composable
private fun canRenderPeriodMapSection(
    hasMapPolylines: Boolean,
    isPlayServiceAvailable: Boolean
): Boolean = when {
    !hasMapPolylines -> false
    isPlayServiceAvailable -> true
    else -> {
        val context = LocalContext.current
        val isInspection = LocalInspectionMode.current
        val baseSource by remember(context, isInspection) {
            if (isInspection) MutableStateFlow(MapBaseSource.GOOGLE)
            else OfflineMapPreferences.observeBaseSource(context)
        }.collectAsStateWithLifecycle()
        baseSource == MapBaseSource.OFFLINE_OSM
    }
}

private fun computePeriodPreviewBounds(
    allPaths: List<List<LatLng>>,
    precomputedBounds: LatLngBounds?
): LatLngBounds? {
    if (precomputedBounds != null) return precomputedBounds
    val builder = LatLngBounds.Builder()
    var hasPoints = false
    allPaths.forEach { path ->
        path.forEach { point ->
            builder.include(point)
            hasPoints = true
        }
    }
    return if (hasPoints) builder.build() else null
}

private fun collectPeriodTargetPoints(allPaths: List<List<LatLng>>): List<LatLng> = buildList {
    allPaths.forEach { path ->
        path.firstOrNull()?.let(::add)
        if (path.size > 2) add(path[path.size / 2])
        path.lastOrNull()?.let(::add)
    }
}

@Composable
private fun OfflineOsmPeriodPreview(
    allPaths: List<List<LatLng>>,
    visuals: PeriodMapVisuals,
    renderVectorPolylines: Boolean,
    finalBounds: LatLngBounds,
    provider: MapsforgeOfflineTileProvider,
    providerRevision: Long,
    isDark: Boolean,
    isThemeReady: Boolean,
    onMapClick: () -> Unit,
    onAllTilesUnsupported: () -> Unit
) {
    val density = LocalDensity.current.density
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val paddingPx = (PERIOD_OSM_PREVIEW_PADDING_DP * density).roundToInt()
    val viewport = remember(finalBounds, containerSize, paddingPx, density) {
        OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = finalBounds,
            widthPx = containerSize.width,
            heightPx = containerSize.height,
            paddingPx = paddingPx,
            density = density
        )
    }
    val previewPolylines = remember(allPaths, visuals, renderVectorPolylines) {
        val shouldRenderPolylines = renderVectorPolylines && (visuals.heatmapProvider == null)
        if (!shouldRenderPolylines) emptyList()
        else allPaths.mapNotNull { path ->
            if (path.size < 2) null
            else PreviewPolyline(
                points = path,
                color = TrackType.BEST.color.copy(alpha = visuals.polylineAlpha),
                widthPx = visuals.polylineWidth,
                roundCaps = true
            )
        }
    }
    Box(modifier = Modifier.fillMaxSize().onSizeChanged { containerSize = it }) {
        OfflineOsmPreviewCanvas(
            viewport = viewport,
            provider = provider,
            providerRevision = providerRevision,
            isDark = isDark,
            modifier = Modifier.fillMaxSize(),
            polylines = previewPolylines,
            overlayTileProvider = visuals.heatmapProvider,
            showAttribution = true,
            onMapClick = onMapClick,
            onAllTilesUnsupported = onAllTilesUnsupported,
            isThemeReady = isThemeReady
        )
    }
}

@Composable
private fun PeriodMultiWorkoutMap(
    summary: PeriodSummary,
    paths: List<List<LatLng>> = emptyList(),
    onMapClick: () -> Unit,
    bounds: LatLngBounds? = null,
    precomputedVisuals: PeriodMapVisuals? = null,
    renderVectorPolylines: Boolean = true
) {
    // --- TIER 1: INSTANT ANCHORS ---
    // Only render anchors in the summary card to prevent OOM when many maps exist in a list (ATT-440 Refinement)
    // In multi-region periods, render only the active region paths to avoid off-continent polylines (ATT-1151)
    val allPaths = remember(paths, summary.polylines) {
        if (paths.isNotEmpty()) paths
        else summary.polylines.mapNotNull { if (it.isNotEmpty()) PolyUtil.decode(it) else null }
    }

    val visuals = remember(allPaths, summary.periodType, precomputedVisuals) {
        precomputedVisuals ?: getPeriodMapVisuals(summary.periodType, allPaths, isInteractive = false)
    }

    if (allPaths.isEmpty()) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(stringResource(R.string.period_no_gps_data), style = MaterialTheme.typography.labelSmall)
        }
        return
    }

    val finalBounds = remember(allPaths, bounds) { computePeriodPreviewBounds(allPaths, bounds) }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val isInspection = LocalInspectionMode.current
    val targetPoints = remember(allPaths) { collectPeriodTargetPoints(allPaths) }
    val offlineState = if (isInspection) null else rememberOfflineBaseMapState(
        isDark = isDark,
        targetPoints = targetPoints,
        targetBounds = finalBounds,
        checkTargetCoverage = true,
        coveredWhenNoTargetGeometry = false,
        useMutedStyle = true
    )
    var allTilesUnsupported by remember(finalBounds, offlineState?.providerRevision) { mutableStateOf(false) }
    val activeOfflineProvider = offlineState?.takeIf { it.offlineOsmActive && !allTilesUnsupported }?.offlineProvider

    if (!isInspection && activeOfflineProvider != null && finalBounds != null) {
        OfflineOsmPeriodPreview(
            allPaths = allPaths,
            visuals = visuals,
            renderVectorPolylines = renderVectorPolylines,
            finalBounds = finalBounds,
            provider = activeOfflineProvider,
            providerRevision = offlineState.providerRevision,
            isDark = isDark,
            isThemeReady = offlineState.isThemeReady,
            onMapClick = onMapClick,
            onAllTilesUnsupported = { allTilesUnsupported = true }
        )
    } else {
        val mapsReadinessState = if (isInspection) {
            MapsReadinessState.UNAVAILABLE
        } else {
            rememberGoogleMapsReadinessState()
        }
        if (isInspection || mapsReadinessState != MapsReadinessState.READY) {
            if (!isInspection && mapsReadinessState == MapsReadinessState.WARMING_UP) {
                GoogleMapsWarmingUpPlaceholder(modifier = Modifier.fillMaxSize(), onClick = onMapClick)
            } else {
                GoogleMapsUnavailablePlaceholder(modifier = Modifier.fillMaxSize(), onClick = onMapClick)
            }
        } else {
            val context = LocalContext.current
            val cameraPositionState = rememberCameraPositionState()
            var isMapLoaded by remember { mutableStateOf(false) }

            // 3. Apply the zoom as soon as the map is loaded or bounds change
            LaunchedEffect(finalBounds, isMapLoaded) {
                if (isMapLoaded) {
                    finalBounds?.let {
                        try {
                            cameraPositionState.move(
                                CameraUpdateFactory.newLatLngBounds(it, 50) // 50dp padding
                            )
                        } catch (e: Exception) {
                            // Map size might still be 0
                        }
                    }
                }
            }

            val mapProperties = remember(isDark, context, precomputedVisuals) {
                if (precomputedVisuals?.heatmapProvider != null) {
                    DarkMapStyle.resolveHeatmapMapProperties(isDark, context)
                } else {
                    DarkMapStyle.resolveMapProperties(isDark, context)
                }
            }

            val mapCanvasColor = if (isDark) TTColor.DarkMapCanvas else TTColor.LightMapCanvas
            Box(modifier = Modifier.fillMaxSize().background(mapCanvasColor)) {
                GoogleMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraPositionState = cameraPositionState,
                    properties = mapProperties,
                    googleMapOptionsFactory = {
                        createPeriodMapOptions(visuals.heatmapProvider != null)
                    },
                    mapViewFactory = ::CleanupMapView,
                    onMapLoaded = { isMapLoaded = true },
                    uiSettings = MapUiSettings(
                        zoomControlsEnabled = false,
                        scrollGesturesEnabled = false,
                        zoomGesturesEnabled = false,
                        tiltGesturesEnabled = false
                    ),
                    onMapClick = { onMapClick() }
                ) {
                    val shouldRenderPolylines = renderVectorPolylines && (visuals.heatmapProvider == null)
                    if (shouldRenderPolylines) {
                        allPaths.forEach { path ->
                            Polyline(
                                points = path,
                                color = TrackType.BEST.color.copy(alpha = visuals.polylineAlpha),
                                width = visuals.polylineWidth,
                                startCap = RoundCap(),
                                endCap = RoundCap(),
                                jointType = JointType.ROUND
                            )
                        }
                    }

                    // Heatmap Layer (Drawn on top)
                    visuals.heatmapProvider?.let {
                        TileOverlay(tileProvider = it)
                    }
                }

                DarkMapAntiFlashOverlay(
                    isMapLoaded = isMapLoaded,
                    isDark = isDark
                )
            }
        }
    }
}

@Suppress("MagicNumber")
private fun previewMockPeriodSummary(): PeriodSummary = PeriodSummary(
    periodLabel = "Week 20",
    periodDateRange = "May 11 - May 17, 2026",
    periodType = PeriodType.WEEK,
    startTimestampS = 1000,
    endTimestampS = 15000,
    totalWorkouts = 5,
    totalDurationSec = 15400,
    totalDistance = 103600.0,
    polylines = listOf("_p~iF~ps|U_ulLnnqC", "a~lF|ym|U_geC~izE"), // Mock short polylines
    sportStats = mapOf(
        BSportType.BIKE to SportStats(
            count = 3,
            totalDurationSec = 10800,
            totalDistanceMeters = 85400.0,
            totalAscentMeters = 1250,
            detailedSportStats = mapOf(
                "Road Bike" to DetailedStats(2, 7200, 60000.0, 800),
                "Mountain Bike" to DetailedStats(1, 3600, 25400.0, 450)
            ),
            longestWorkout = LongestWorkout(1, "Sunday Ride", 7200, 60000.0, 800)
        ),
        BSportType.RUN to SportStats(
            count = 2,
            totalDurationSec = 4600,
            totalDistanceMeters = 18200.0,
            totalAscentMeters = 120,
            detailedSportStats = mapOf(
                "Running" to DetailedStats(2, 4600, 18200.0, 120)
            ),
            longestWorkout = LongestWorkout(2, "Morning Run", 2800, 10000.0, 70)
        )
    ),
    sortKey = "",
    workoutIdToPolylineMap = emptyMap(),
    workoutIdToSportMap = emptyMap()
)

@Preview(showBackground = true, name = "Weekly Summary - Light")
@Composable
private fun PreviewPeriodSummary() {
    ATrainingTrackerTheme(darkTheme = false) {
        PeriodSummaryCard(
            summary = previewMockPeriodSummary(),
            isPlayServiceAvailable = true,
            onHeaderClick = {},
            onMapClick = {},
            onSportClick = { _, _ -> },
            onLongestWorkoutClick = { _, _, _ -> }
        )
    }
}

@Preview(showBackground = true, name = "Weekly Summary - Dark")
@Composable
private fun PreviewPeriodSummaryDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        PeriodSummaryCard(
            summary = previewMockPeriodSummary(),
            isPlayServiceAvailable = true,
            onHeaderClick = {},
            onMapClick = {},
            onSportClick = { _, _ -> },
            onLongestWorkoutClick = { _, _, _ -> }
        )
    }
}

@Preview(showBackground = true, name = "Empty Period")
@Composable
private fun PreviewEmptyPeriod() {
    val emptySummary = PeriodSummary(
        periodLabel = "June 2026",
        periodDateRange = "No workouts recorded",
        periodType = PeriodType.MONTH,
        startTimestampS = 0,
        endTimestampS = 0,
        totalWorkouts = 0,
        totalDurationSec = 0,
        totalDistance = 0.0,
        polylines = emptyList(),
        sportStats = emptyMap(),
        sortKey = "",
        workoutIdToPolylineMap = emptyMap(),
        workoutIdToSportMap = emptyMap()
    )

    ATrainingTrackerTheme {
        PeriodSummaryCard(
            summary = emptySummary,
            isPlayServiceAvailable = false,
            onHeaderClick = {},
            onMapClick = {},
            onSportClick = { _, _ ->},
            onLongestWorkoutClick = { _, _, _ ->}
        )
    }
}
