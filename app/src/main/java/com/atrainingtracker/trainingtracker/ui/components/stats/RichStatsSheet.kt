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

package com.atrainingtracker.trainingtracker.ui.components.stats

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RichStatsSheet(
    title: String,
    periodStats: List<StatsData>,
    onDismiss: () -> Unit,
    onStatsClick: (StatsData) -> Unit
) {
    AppModalBottomSheet(
        title = title,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        scrollable = false,
        modifier = Modifier.fillMaxHeight()
    ) {
        RichStatsSheetContent(
            periodStats = periodStats,
            onDismiss = onDismiss,
            onStatsClick = onStatsClick
        )
    }
}

@Composable
internal fun RichStatsSheetContent(
    periodStats: List<StatsData>,
    onDismiss: () -> Unit,
    onStatsClick: (StatsData) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items(periodStats) { stats ->
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                StatsSummaryBlock(
                    stats = stats,
                    modifier = Modifier.padding(16.dp),
                    onStatsClick = {
                        onDismiss()
                        onStatsClick(it)
                    }
                )
            }
        }
    }
}

private fun sampleRichStatsPeriods(): List<StatsData> = listOf(
    StatsData(
        primaryTitle = "Cycling",
        secondaryTitle = "This Month",
        totalWorkouts = 12,
        totalDistanceWithUnits = "342 km",
        timeWithUnits = "14:20:00",
        totalAscentWithUnits = "4,120 m"
    ),
    StatsData(
        primaryTitle = "Cycling",
        secondaryTitle = "This Year",
        totalWorkouts = 96,
        totalDistanceWithUnits = "3,850 km",
        timeWithUnits = "148:15:00",
        totalAscentWithUnits = "42,800 m"
    )
)

@Preview(showBackground = true, name = "Rich Stats Sheet - Light")
@Composable
private fun PreviewRichStatsSheetLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            RichStatsSheetContent(
                periodStats = sampleRichStatsPeriods(),
                onDismiss = {},
                onStatsClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Rich Stats Sheet - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRichStatsSheetDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            RichStatsSheetContent(
                periodStats = sampleRichStatsPeriods(),
                onDismiss = {},
                onStatsClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
