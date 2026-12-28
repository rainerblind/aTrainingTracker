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

package com.atrainingtracker.trainingtracker.ui.components.workoutdetails

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.PedalPowerBalanceSummary
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceBar
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath

private data class PedalBalanceDisplayTexts(
    val primaryText: String,
    val rangeText: String?
)

/**
 * Shared L/R Pedal Power Balance summary section rendered inside [WorkoutDetails] (covering both
 * Workout Summary list cards and Workout Details `Overview`, `REQ-REV-030.2`, `ATT-10993`).
 *
 * Reuses [PedalPowerBalanceBar] alongside the formatted L/R average (`e.g. 48% L / 52% R`) and
 * compact min–max range (`e.g. 54/46 – 44/56`). Strictly hides itself when [summary] has no data.
 */
@Composable
fun WorkoutDetailsPedalBalanceSection(
    summary: PedalPowerBalanceSummary?,
    modifier: Modifier = Modifier
) {
    val validSummary = summary?.takeIf { it.hasValue } ?: return
    val leftLabel = stringResource(R.string.pedal_balance_left_marker)
    val rightLabel = stringResource(R.string.pedal_balance_right_marker)
    val balanceState = PedalPowerBalanceMath.calculateBalanceState(validSummary.primaryRightPct)
    val primaryText = PedalPowerBalanceMath.formatLeftRightPair(
        rightPercentValue = validSummary.primaryRightPct,
        leftLabel = leftLabel,
        rightLabel = rightLabel
    )
    val rangeText = if (validSummary.minRightPct != null && validSummary.maxRightPct != null) {
        stringResource(
            R.string.running_dynamics_summary_range_format,
            PedalPowerBalanceMath.formatCompactSplit(validSummary.minRightPct),
            PedalPowerBalanceMath.formatCompactSplit(validSummary.maxRightPct)
        )
    } else {
        null
    }

    val displayTexts = PedalBalanceDisplayTexts(primaryText = primaryText, rangeText = rangeText)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WorkoutDetailsPedalBalanceTestTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PedalBalanceSectionHeader(displayTexts = displayTexts)
        PedalPowerBalanceBar(
            state = balanceState,
            trackHeight = 10.dp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PedalBalanceSectionHeader(
    displayTexts: PedalBalanceDisplayTexts
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(end = 8.dp)
        ) {
            Icon(
                painter = safePainterResource(id = R.drawable.ic_power),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.pedal_power_balance_summary_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = displayTexts.primaryText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(WorkoutDetailsPedalBalanceTestTags.PRIMARY_VALUE)
            )
            displayTexts.rangeText?.let { range ->
                Text(
                    text = range,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(WorkoutDetailsPedalBalanceTestTags.RANGE_VALUE)
                )
            }
        }
    }
}

private val PREVIEW_PEDAL_BALANCE_SUMMARY = PedalPowerBalanceSummary(
    avgRightPct = 52.0,
    minRightPct = 46.0,
    maxRightPct = 56.0
)

@Preview(name = "Pedal Power Balance Section - Light", showBackground = true, widthDp = 360)
@Composable
private fun PreviewWorkoutDetailsPedalBalanceLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            WorkoutDetailsPedalBalanceSection(summary = PREVIEW_PEDAL_BALANCE_SUMMARY)
        }
    }
}

@Preview(name = "Pedal Power Balance Section - Dark", showBackground = true, widthDp = 360)
@Composable
private fun PreviewWorkoutDetailsPedalBalanceDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(modifier = Modifier.padding(16.dp)) {
            WorkoutDetailsPedalBalanceSection(summary = PREVIEW_PEDAL_BALANCE_SUMMARY)
        }
    }
}

@Preview(name = "Pedal Power Balance Section - AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun PreviewWorkoutDetailsPedalBalanceAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            WorkoutDetailsPedalBalanceSection(summary = PREVIEW_PEDAL_BALANCE_SUMMARY)
        }
    }
}
