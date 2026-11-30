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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucket
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucketStats
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseDurationFormatter
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseStatistics
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseStatisticsCalculator
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.ui.map.resolvePauseAccentColor
import com.atrainingtracker.trainingtracker.ui.map.resolvePauseTypeIcon
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val CARD_CONTAINER_ALPHA = 0.5f
private const val INNER_TILE_ALPHA = 0.55f
private const val DIVIDER_ALPHA = 0.45f
private const val BAR_TRACK_ALPHA = 0.08f
private const val BAR_WIDTH_FRACTION = 0.62f
private const val BAR_AREA_HEIGHT_DP = 104
private const val MIN_BAR_HEIGHT_DP = 4
private const val CARD_CORNER_DP = 12
private const val TILE_CORNER_DP = 8
private const val BAR_TOP_CORNER_DP = 3
private const val HEADER_ICON_DP = 18
private const val DOT_SIZE_DP = 7
private const val SEGMENT_ROW_HEIGHT_DP = 28
private const val SEGMENT_COUNT = 2
private const val BUCKET_TEXT_SIZE_SP = 10
private const val BUCKET_LINE_HEIGHT_SP = 12
private const val VALUE_READOUT_HEIGHT_DP = 16

/**
 * Display metric mode for the quasi-logarithmic pause duration distribution chart (`REQ-WKO-043.4`).
 */
enum class PauseDistributionMode {
    COUNT,
    TIME
}

/**
 * Deterministic semantics test tags for [WorkoutPausesSection] (`TST-WKO-043.3`–`TST-WKO-043.5`).
 */
object WorkoutPausesTestTags {
    const val SECTION_ROOT = "workout_pauses_section"
    const val SUMMARY_CARD = "workout_pauses_summary_card"
    const val SUMMARY_TOTAL_COUNT = "workout_pauses_total_count"
    const val SUMMARY_AUTO_MANUAL_SPLIT = "workout_pauses_auto_manual_split"
    const val SUMMARY_TOTAL_TIME = "workout_pauses_total_time"
    const val SUMMARY_ELAPSED_SHARE = "workout_pauses_elapsed_share"
    const val SUMMARY_MIN = "workout_pauses_kpi_min"
    const val SUMMARY_MEDIAN = "workout_pauses_kpi_median"
    const val SUMMARY_AVG = "workout_pauses_kpi_avg"
    const val SUMMARY_MAX = "workout_pauses_kpi_max"
    const val DISTRIBUTION_CARD = "workout_pauses_distribution_card"
    const val MODE_COUNT_BUTTON = "workout_pauses_mode_count"
    const val MODE_TIME_BUTTON = "workout_pauses_mode_time"
    const val LIST_CARD = "workout_pauses_list_card"
    fun bucketColumn(bucket: PauseDurationBucket): String = "workout_pauses_bucket_${bucket.name}"
    fun bucketValue(bucket: PauseDurationBucket): String = "workout_pauses_bucket_val_${bucket.name}"
    fun bucketLabel(bucket: PauseDurationBucket): String = "workout_pauses_bucket_lbl_${bucket.name}"
    fun listRow(index: Int): String = "workout_pauses_row_$index"
}

/**
 * Dedicated Workout Details Pauses section rendering summary KPIs, a 7-bucket quasi-logarithmic
 * duration distribution chart (`<15s`..`>15m`), and a chronological pause timeline (`REQ-WKO-043`).
 *
 * Strictly hidden when [pauses] is empty.
 */
@Composable
fun WorkoutPausesSection(
    pauses: List<WorkoutPause>,
    totalElapsedTimeSec: Long,
    activeTimeSec: Long = 0L,
    modifier: Modifier = Modifier,
    distributionMode: PauseDistributionMode? = null,
    onDistributionModeChange: ((PauseDistributionMode) -> Unit)? = null
) {
    val stats = remember(pauses, totalElapsedTimeSec, activeTimeSec) {
        WorkoutPauseStatisticsCalculator.calculate(
            pauses = pauses,
            totalElapsedTimeSec = totalElapsedTimeSec,
            activeTimeSec = activeTimeSec
        )
    } ?: return

    var internalMode by rememberSaveable { mutableStateOf(PauseDistributionMode.COUNT) }
    val activeMode = distributionMode ?: internalMode
    val setMode: (PauseDistributionMode) -> Unit = { mode ->
        if (onDistributionModeChange != null) {
            onDistributionModeChange(mode)
        } else {
            internalMode = mode
        }
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WorkoutPausesTestTags.SECTION_ROOT),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PauseSummaryKpiCard(
            stats = stats,
            isDark = isDark,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        )
        PauseDurationDistributionCard(
            stats = stats,
            mode = activeMode,
            onModeChange = setMode,
            isDark = isDark,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        )
        PauseChronologicalListCard(
            pauses = stats.chronologicalPauses,
            isDark = isDark,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PauseSummaryKpiCard(
    stats: WorkoutPauseStatistics,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val totalTimeText = remember(stats.totalPausedSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.totalPausedSec)
    }
    val elapsedShareText = stats.pausedTimePercent?.let { pct ->
        val formattedPct = String.format(locale, "%.1f%%", pct)
        stringResource(R.string.workout_pauses_elapsed_share, formattedPct)
    }

    Card(
        modifier = modifier.testTag(WorkoutPausesTestTags.SUMMARY_CARD),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = CARD_CONTAINER_ALPHA)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PauseSectionCardHeader(
                icon = Icons.Default.PauseCircleOutline,
                title = stringResource(R.string.workout_pauses_summary_title)
            )
            PauseSummaryHeroRow(
                stats = stats,
                totalTimeText = totalTimeText,
                elapsedShareText = elapsedShareText,
                isDark = isDark
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)
            )
            PauseDurationStatsGrid(stats = stats)
        }
    }
}

@Composable
private fun PauseSummaryHeroRow(
    stats: WorkoutPauseStatistics,
    totalTimeText: String,
    elapsedShareText: String?,
    isDark: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PauseHeroMetricTile(
            label = stringResource(R.string.workout_pauses_total_count),
            value = stats.totalCount.toString(),
            valueTag = WorkoutPausesTestTags.SUMMARY_TOTAL_COUNT,
            modifier = Modifier.weight(1f)
        ) {
            if (stats.hasExplicitTypes) {
                PauseAutoManualSplitRow(
                    autoCount = stats.autoCount,
                    manualCount = stats.manualCount,
                    isDark = isDark
                )
            }
        }
        PauseHeroMetricTile(
            label = stringResource(R.string.workout_pauses_total_time),
            value = totalTimeText,
            valueTag = WorkoutPausesTestTags.SUMMARY_TOTAL_TIME,
            modifier = Modifier.weight(1f)
        ) {
            if (elapsedShareText != null) {
                Text(
                    text = elapsedShareText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(WorkoutPausesTestTags.SUMMARY_ELAPSED_SHARE)
                )
            }
        }
    }
}

@Composable
private fun PauseHeroMetricTile(
    label: String,
    value: String,
    valueTag: String,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(TILE_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = INNER_TILE_ALPHA)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(valueTag)
            )
            footer()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PauseAutoManualSplitRow(
    autoCount: Int,
    manualCount: Int,
    isDark: Boolean
) {
    val autoColor = resolvePauseAccentColor(WorkoutPauseType.AUTO, isDark)
    val manualColor = resolvePauseAccentColor(WorkoutPauseType.MANUAL, isDark)
    FlowRow(
        modifier = Modifier.testTag(WorkoutPausesTestTags.SUMMARY_AUTO_MANUAL_SPLIT),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (autoCount > 0) {
            PauseLegendDotItem(
                color = autoColor,
                label = stringResource(R.string.workout_pauses_auto_short, autoCount)
            )
        }
        if (manualCount > 0) {
            PauseLegendDotItem(
                color = manualColor,
                label = stringResource(R.string.workout_pauses_manual_short, manualCount)
            )
        }
    }
}

@Composable
private fun PauseDurationStatsGrid(stats: WorkoutPauseStatistics) {
    val minText = remember(stats.minDurationSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.minDurationSec)
    }
    val medianText = remember(stats.medianDurationRoundedSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.medianDurationRoundedSec)
    }
    val avgText = remember(stats.meanDurationRoundedSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.meanDurationRoundedSec)
    }
    val maxText = remember(stats.maxDurationSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.maxDurationSec)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PauseKpiCell(
                label = stringResource(R.string.workout_pauses_min),
                value = minText,
                valueTag = WorkoutPausesTestTags.SUMMARY_MIN,
                modifier = Modifier.weight(1f)
            )
            PauseKpiCell(
                label = stringResource(R.string.workout_pauses_median),
                value = medianText,
                valueTag = WorkoutPausesTestTags.SUMMARY_MEDIAN,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PauseKpiCell(
                label = stringResource(R.string.workout_pauses_avg),
                value = avgText,
                valueTag = WorkoutPausesTestTags.SUMMARY_AVG,
                modifier = Modifier.weight(1f)
            )
            PauseKpiCell(
                label = stringResource(R.string.workout_pauses_max),
                value = maxText,
                valueTag = WorkoutPausesTestTags.SUMMARY_MAX,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PauseKpiCell(
    label: String,
    value: String,
    valueTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(TILE_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = INNER_TILE_ALPHA)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(valueTag)
            )
        }
    }
}

@Composable
private fun PauseDurationDistributionCard(
    stats: WorkoutPauseStatistics,
    mode: PauseDistributionMode,
    onModeChange: (PauseDistributionMode) -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val autoColor = resolvePauseAccentColor(WorkoutPauseType.AUTO, isDark)
    val manualColor = resolvePauseAccentColor(WorkoutPauseType.MANUAL, isDark)
    val unknownColor = resolvePauseAccentColor(WorkoutPauseType.UNKNOWN, isDark)

    Card(
        modifier = modifier.testTag(WorkoutPausesTestTags.DISTRIBUTION_CARD),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = CARD_CONTAINER_ALPHA)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PauseSectionCardHeader(
                icon = Icons.Default.BarChart,
                title = stringResource(R.string.workout_pauses_distribution_title)
            )
            PauseDistributionBarChart(
                stats = stats,
                mode = mode,
                autoColor = autoColor,
                manualColor = manualColor,
                unknownColor = unknownColor
            )
            if (stats.hasExplicitTypes) {
                PauseDistributionLegend(
                    hasAuto = stats.autoCount > 0,
                    hasManual = stats.manualCount > 0,
                    autoColor = autoColor,
                    manualColor = manualColor
                )
            }
            PauseDistributionModeSelector(
                mode = mode,
                onModeChange = onModeChange
            )
        }
    }
}

@Composable
private fun PauseDistributionBarChart(
    stats: WorkoutPauseStatistics,
    mode: PauseDistributionMode,
    autoColor: Color,
    manualColor: Color,
    unknownColor: Color
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            stats.buckets.forEach { bucketStats ->
                PauseDistributionBarColumn(
                    bucketStats = bucketStats,
                    mode = mode,
                    maxBucketCount = stats.maxBucketCount,
                    maxBucketDurationSec = stats.maxBucketDurationSec,
                    autoColor = autoColor,
                    manualColor = manualColor,
                    unknownColor = unknownColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth(),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            stats.buckets.forEach { bucketStats ->
                Text(
                    text = stringResource(resolveBucketLabelRes(bucketStats.bucket)),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = BUCKET_TEXT_SIZE_SP.sp,
                        lineHeight = BUCKET_LINE_HEIGHT_SP.sp
                    ),
                    fontWeight = if (bucketStats.count > 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (bucketStats.count > 0) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 1.dp)
                        .testTag(WorkoutPausesTestTags.bucketLabel(bucketStats.bucket))
                )
            }
        }
    }
}

@Composable
private fun PauseDistributionBarColumn(
    bucketStats: PauseDurationBucketStats,
    mode: PauseDistributionMode,
    maxBucketCount: Int,
    maxBucketDurationSec: Long,
    autoColor: Color,
    manualColor: Color,
    unknownColor: Color,
    modifier: Modifier = Modifier
) {
    val heightFraction = resolveBucketHeightFraction(
        bucketStats = bucketStats,
        mode = mode,
        maxBucketCount = maxBucketCount,
        maxBucketDurationSec = maxBucketDurationSec
    )
    val valueText = remember(bucketStats, mode) { formatBucketReadout(bucketStats, mode) }

    Column(
        modifier = modifier
            .padding(horizontal = 2.dp)
            .testTag(WorkoutPausesTestTags.bucketColumn(bucketStats.bucket)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom
    ) {
        PauseDistributionBarReadout(
            valueText = valueText,
            bucket = bucketStats.bucket
        )
        Spacer(modifier = Modifier.height(4.dp))
        PauseDistributionBarTrack(
            bucketStats = bucketStats,
            mode = mode,
            heightFraction = heightFraction,
            autoColor = autoColor,
            manualColor = manualColor,
            unknownColor = unknownColor
        )
    }
}

@Composable
private fun PauseDistributionBarReadout(
    valueText: String,
    bucket: PauseDurationBucket
) {
    Box(
        modifier = Modifier.height(VALUE_READOUT_HEIGHT_DP.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        if (valueText.isNotEmpty()) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = BUCKET_TEXT_SIZE_SP.sp,
                    lineHeight = BUCKET_LINE_HEIGHT_SP.sp
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(WorkoutPausesTestTags.bucketValue(bucket))
            )
        }
    }
}

@Composable
private fun PauseDistributionBarTrack(
    bucketStats: PauseDurationBucketStats,
    mode: PauseDistributionMode,
    heightFraction: Float,
    autoColor: Color,
    manualColor: Color,
    unknownColor: Color
) {
    val barShape = RoundedCornerShape(
        topStart = BAR_TOP_CORNER_DP.dp,
        topEnd = BAR_TOP_CORNER_DP.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(BAR_AREA_HEIGHT_DP.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(BAR_WIDTH_FRACTION)
                .fillMaxHeight()
                .clip(barShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = BAR_TRACK_ALPHA))
        )
        if (heightFraction > 0f) {
            PauseStackedBarFill(
                bucketStats = bucketStats,
                mode = mode,
                autoColor = autoColor,
                manualColor = manualColor,
                unknownColor = unknownColor,
                modifier = Modifier
                    .fillMaxWidth(BAR_WIDTH_FRACTION)
                    .fillMaxHeight(heightFraction)
                    .defaultMinSize(minHeight = MIN_BAR_HEIGHT_DP.dp)
                    .clip(barShape)
            )
        }
    }
}

@Composable
private fun PauseStackedBarFill(
    bucketStats: PauseDurationBucketStats,
    mode: PauseDistributionMode,
    autoColor: Color,
    manualColor: Color,
    unknownColor: Color,
    modifier: Modifier = Modifier
) {
    val autoWeight = if (mode == PauseDistributionMode.COUNT) {
        bucketStats.autoCount.toFloat()
    } else {
        bucketStats.autoDurationSec.toFloat()
    }
    val manualWeight = if (mode == PauseDistributionMode.COUNT) {
        bucketStats.manualCount.toFloat()
    } else {
        bucketStats.manualDurationSec.toFloat()
    }
    val unknownWeight = if (mode == PauseDistributionMode.COUNT) {
        bucketStats.unknownCount.toFloat()
    } else {
        bucketStats.unknownDurationSec.toFloat()
    }

    Column(modifier = modifier) {
        if (manualWeight > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(manualWeight)
                    .background(manualColor)
            )
        }
        if (autoWeight > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(autoWeight)
                    .background(autoColor)
            )
        }
        if (unknownWeight > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(unknownWeight)
                    .background(unknownColor)
            )
        }
    }
}

@Composable
private fun PauseDistributionLegend(
    hasAuto: Boolean,
    hasManual: Boolean,
    autoColor: Color,
    manualColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasAuto) {
            PauseLegendDotItem(
                color = autoColor,
                label = stringResource(R.string.workout_pause_type_auto)
            )
        }
        if (hasManual) {
            PauseLegendDotItem(
                color = manualColor,
                label = stringResource(R.string.workout_pause_type_manual)
            )
        }
    }
}

@Composable
private fun PauseDistributionModeSelector(
    mode: PauseDistributionMode,
    onModeChange: (PauseDistributionMode) -> Unit
) {
    val isCount = mode == PauseDistributionMode.COUNT
    val isTime = mode == PauseDistributionMode.TIME
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(SEGMENT_ROW_HEIGHT_DP.dp)
    ) {
        SegmentedButton(
            selected = isCount,
            onClick = { onModeChange(PauseDistributionMode.COUNT) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = SEGMENT_COUNT),
            icon = {},
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.testTag(WorkoutPausesTestTags.MODE_COUNT_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.workout_pauses_mode_count),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isCount) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        SegmentedButton(
            selected = isTime,
            onClick = { onModeChange(PauseDistributionMode.TIME) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = SEGMENT_COUNT),
            icon = {},
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.testTag(WorkoutPausesTestTags.MODE_TIME_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.workout_pauses_mode_time),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isTime) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PauseChronologicalListCard(
    pauses: List<WorkoutPause>,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.testTag(WorkoutPausesTestTags.LIST_CARD),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = CARD_CONTAINER_ALPHA)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PauseSectionCardHeader(
                icon = Icons.Default.Schedule,
                title = stringResource(R.string.workout_pauses_list_title),
                trailingText = pauses.size.toString()
            )
            pauses.forEachIndexed { index, pause ->
                if (index > 0) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)
                    )
                }
                PauseChronologicalRow(
                    pause = pause,
                    isDark = isDark,
                    modifier = Modifier.testTag(WorkoutPausesTestTags.listRow(index))
                )
            }
        }
    }
}

@Composable
private fun PauseChronologicalRow(
    pause: WorkoutPause,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val accentColor = resolvePauseAccentColor(pause.pauseType, isDark)
    val typeLabel = resolvePauseTypeLabel(pause.pauseType)
    val durationText = remember(pause.durationSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(pause.durationSec)
    }
    val subtitle = buildPauseRowSubtitle(pause)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = resolvePauseTypeIcon(pause.pauseType),
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(20.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = durationText,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun buildPauseRowSubtitle(pause: WorkoutPause): String {
    val startTimeText = remember(pause.startTimeMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pause.startTimeMs))
    }
    val metricFormatter = LocalMetricFormatter.current
    val distanceText = remember(pause.distanceM, metricFormatter) {
        pause.distanceM?.takeIf { it.isFinite() && it >= 0.0 }?.let { dist ->
            metricFormatter.distance.format_with_units(dist)
        }
    }
    return if (distanceText != null) "$startTimeText • $distanceText" else startTimeText
}

@Composable
private fun PauseSectionCardHeader(
    icon: ImageVector,
    title: String,
    trailingText: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(HEADER_ICON_DP.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun PauseLegendDotItem(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(DOT_SIZE_DP.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun resolvePauseTypeLabel(pauseType: WorkoutPauseType): String = when (pauseType) {
    WorkoutPauseType.AUTO -> stringResource(R.string.workout_pause_type_auto)
    WorkoutPauseType.MANUAL -> stringResource(R.string.workout_pause_type_manual)
    WorkoutPauseType.UNKNOWN -> stringResource(R.string.workout_pause_type_unknown)
}

@StringRes
internal fun resolveBucketLabelRes(bucket: PauseDurationBucket): Int = when (bucket) {
    PauseDurationBucket.UNDER_15S -> R.string.workout_pauses_bucket_under_15s
    PauseDurationBucket.S15_TO_30 -> R.string.workout_pauses_bucket_15_30s
    PauseDurationBucket.S30_TO_60 -> R.string.workout_pauses_bucket_30_60s
    PauseDurationBucket.M1_TO_2 -> R.string.workout_pauses_bucket_1_2m
    PauseDurationBucket.M2_TO_5 -> R.string.workout_pauses_bucket_2_5m
    PauseDurationBucket.M5_TO_15 -> R.string.workout_pauses_bucket_5_15m
    PauseDurationBucket.OVER_15M -> R.string.workout_pauses_bucket_over_15m
}

internal fun resolveBucketHeightFraction(
    bucketStats: PauseDurationBucketStats,
    mode: PauseDistributionMode,
    maxBucketCount: Int,
    maxBucketDurationSec: Long
): Float = when (mode) {
    PauseDistributionMode.COUNT -> if (maxBucketCount > 0 && bucketStats.count > 0) {
        (bucketStats.count.toFloat() / maxBucketCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    PauseDistributionMode.TIME -> if (maxBucketDurationSec > 0L && bucketStats.totalDurationSec > 0L) {
        (bucketStats.totalDurationSec.toFloat() / maxBucketDurationSec.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
}

internal fun formatBucketReadout(
    bucketStats: PauseDurationBucketStats,
    mode: PauseDistributionMode
): String {
    if (bucketStats.count <= 0) return ""
    return when (mode) {
        PauseDistributionMode.COUNT -> bucketStats.count.toString()
        PauseDistributionMode.TIME -> WorkoutPauseDurationFormatter.formatPillDuration(
            bucketStats.totalDurationSec
        )
    }
}

@Suppress("MagicNumber")
@Preview(name = "WorkoutPausesSection - Light", showBackground = true, widthDp = 360)
@Preview(
    name = "WorkoutPausesSection - Dark",
    showBackground = true,
    widthDp = 360,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun WorkoutPausesSectionPreview() {
    val t0 = 1_760_000_000_000L
    val samplePauses = listOf(
        WorkoutPause(1L, 1L, WorkoutPauseType.AUTO, t0 + 300_000L, t0 + 312_000L, 12L, 48.77, 9.18, 1_400.0),
        WorkoutPause(2L, 1L, WorkoutPauseType.AUTO, t0 + 700_000L, t0 + 722_000L, 22L, 48.78, 9.19, 3_600.0),
        WorkoutPause(3L, 1L, WorkoutPauseType.AUTO, t0 + 1_100_000L, t0 + 1_145_000L, 45L, 48.79, 9.20, 6_800.0),
        WorkoutPause(4L, 1L, WorkoutPauseType.MANUAL, t0 + 1_900_000L, t0 + 2_095_000L, 195L, 48.80, 9.21, 12_400.0),
        WorkoutPause(5L, 1L, WorkoutPauseType.MANUAL, t0 + 3_200_000L, t0 + 4_400_000L, 1_200L, 48.81, 9.22, 24_100.0)
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutPausesSection(
                pauses = samplePauses,
                totalElapsedTimeSec = 5_400L,
                activeTimeSec = 3_926L
            )
        }
    }
}

@Suppress("MagicNumber")
@Preview(name = "WorkoutPausesSection - AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun WorkoutPausesSectionAmoledPreview() {
    val t0 = 1_760_000_000_000L
    val samplePauses = listOf(
        WorkoutPause(1L, 1L, WorkoutPauseType.UNKNOWN, t0 + 300_000L, t0 + 324_000L, 24L, null, null, 2_100.0),
        WorkoutPause(2L, 1L, WorkoutPauseType.UNKNOWN, t0 + 1_500_000L, t0 + 1_860_000L, 360L, null, null, 11_500.0)
    )
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutPausesSection(
                pauses = samplePauses,
                totalElapsedTimeSec = 3_600L,
                activeTimeSec = 3_216L
            )
        }
    }
}
