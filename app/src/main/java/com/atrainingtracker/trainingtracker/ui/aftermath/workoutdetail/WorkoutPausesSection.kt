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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucket
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseStatisticsCalculator
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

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
