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

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucket
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucketStats
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseDurationFormatter
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseStatistics
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.ui.map.resolvePauseAccentColor

private const val BAR_TRACK_ALPHA = 0.08f
private const val BAR_WIDTH_FRACTION = 0.62f
private const val BAR_AREA_HEIGHT_DP = 104
private const val MIN_BAR_HEIGHT_DP = 4
private const val BAR_TOP_CORNER_DP = 3
private const val SEGMENT_ROW_HEIGHT_DP = 28
private const val SEGMENT_COUNT = 2
private const val BUCKET_TEXT_SIZE_SP = 10
private const val BUCKET_LINE_HEIGHT_SP = 12
private const val VALUE_READOUT_HEIGHT_DP = 16

@Composable
internal fun PauseDurationDistributionCard(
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
        shape = RoundedCornerShape(PAUSE_CARD_CORNER_DP.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = PAUSE_DIVIDER_ALPHA)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PAUSE_CARD_CONTAINER_ALPHA)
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
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PAUSE_DIVIDER_ALPHA)
        )
        PauseDistributionBucketLabelsRow(buckets = stats.buckets)
    }
}

@Composable
private fun PauseDistributionBucketLabelsRow(buckets: List<PauseDurationBucketStats>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        buckets.forEach { bucketStats ->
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
            Box(modifier = Modifier.fillMaxWidth().weight(manualWeight).background(manualColor))
        }
        if (autoWeight > 0f) {
            Box(modifier = Modifier.fillMaxWidth().weight(autoWeight).background(autoColor))
        }
        if (unknownWeight > 0f) {
            Box(modifier = Modifier.fillMaxWidth().weight(unknownWeight).background(unknownColor))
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
