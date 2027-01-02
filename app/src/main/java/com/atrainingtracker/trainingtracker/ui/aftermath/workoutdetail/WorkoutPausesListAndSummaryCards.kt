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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseDurationFormatter
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseStatistics
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.ui.map.resolvePauseAccentColor
import com.atrainingtracker.trainingtracker.ui.map.resolvePauseTypeIcon
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import java.text.DateFormat
import java.util.Date

internal const val PAUSE_CARD_CONTAINER_ALPHA = 0.5f
internal const val PAUSE_INNER_TILE_ALPHA = 0.55f
internal const val PAUSE_DIVIDER_ALPHA = 0.45f
internal const val PAUSE_CARD_CORNER_DP = 12
internal const val PAUSE_TILE_CORNER_DP = 8
private const val PAUSE_HEADER_ICON_DP = 18
private const val PAUSE_DOT_SIZE_DP = 7

@Composable
internal fun PauseSummaryKpiCard(
    stats: WorkoutPauseStatistics,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val locale = LocalConfiguration.current.locales[0]
    val totalTimeText = remember(stats.totalPausedSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(stats.totalPausedSec)
    }
    val elapsedShareText = stats.pausedTimePercent?.let { pct ->
        val formattedPct = String.format(locale, "%.1f%%", pct)
        stringResource(R.string.workout_pauses_elapsed_share, formattedPct)
    }

    Card(
        modifier = modifier.testTag(WorkoutPausesTestTags.SUMMARY_CARD),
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
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PAUSE_DIVIDER_ALPHA)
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
        shape = RoundedCornerShape(PAUSE_TILE_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = PAUSE_INNER_TILE_ALPHA)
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
        shape = RoundedCornerShape(PAUSE_TILE_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = PAUSE_INNER_TILE_ALPHA)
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
internal fun PauseChronologicalListCard(
    pauses: List<WorkoutPause>,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.testTag(WorkoutPausesTestTags.LIST_CARD),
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
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PAUSE_DIVIDER_ALPHA)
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
internal fun PauseSectionCardHeader(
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
            modifier = Modifier.size(PAUSE_HEADER_ICON_DP.dp)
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
internal fun PauseLegendDotItem(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(PAUSE_DOT_SIZE_DP.dp)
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
