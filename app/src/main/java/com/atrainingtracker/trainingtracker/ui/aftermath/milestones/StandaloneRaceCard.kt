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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Celebratory showcase card for standalone historical [RaceResult] entries (`workoutId == null`)
 * interleaved chronologically in **Races & Epics -> Races -> List** (`REQ-REV-026.3`, `ATT-9866`).
 */
@Composable
fun StandaloneRaceCard(
    item: RaceListItem.StandaloneRace,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val result = item.raceResult
    val accentColor = MaterialTheme.colorScheme.tertiary

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(ManualRaceTestTags.standaloneCard(result.id))
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(accentColor)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StandaloneRaceCardHeader(
                    item = item,
                    onEdit = onEdit,
                    onDelete = onDelete
                )
                StandaloneRaceCardDetails(
                    result = result,
                    accentColor = accentColor
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StandaloneRaceCardHeader(
    item: RaceListItem.StandaloneRace,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val result = item.raceResult
    val displayTitle = result.eventName?.trim()?.takeIf { it.isNotEmpty() } ?: item.displayDate
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(
            painter = painterResource(id = item.sportType.iconResId),
            contentDescription = stringResource(manualRaceSportLabelRes(item.sportType)),
            modifier = Modifier.size(32.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.displayDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = stringResource(manualRaceSportLabelRes(item.sportType)),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                StandaloneHistoricalBadge()
            }
        }
        StandaloneRaceActionIcons(
            raceResultId = result.id,
            onEdit = onEdit,
            onDelete = onDelete
        )
    }
}

@Composable
private fun StandaloneRaceActionIcons(
    raceResultId: Long,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onEdit,
            modifier = Modifier
                .size(48.dp)
                .testTag(ManualRaceTestTags.standaloneEditButton(raceResultId))
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = stringResource(R.string.race_manual_edit_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier
                .size(48.dp)
                .testTag(ManualRaceTestTags.standaloneDeleteButton(raceResultId))
        ) {
            Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = stringResource(R.string.race_manual_delete_action),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun StandaloneRaceCardDetails(
    result: RaceResult,
    accentColor: androidx.compose.ui.graphics.Color
) {
    val uriHandler = LocalUriHandler.current
    val validResultsUrl = result.resultsUrl?.trim()?.takeIf { RaceResultFormatting.isValidResultsUrl(it) }
    val notesText = result.notes?.trim()?.takeIf { it.isNotEmpty() }
    val displayableResult = result.takeIf { it.hasShowcaseDisplayableResult() }

    if (displayableResult != null) {
        MilestoneOfficialResultStrip(
            workoutId = -result.id,
            raceResult = displayableResult
        )
    }

    if (validResultsUrl != null) {
        TextButton(
            onClick = { runCatching { uriHandler.openUri(validResultsUrl) } },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.race_result_open_link),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (notesText != null) {
        MilestoneStoryCallout(
            storyText = notesText,
            accentColor = accentColor
        )
    }
}

@Composable
private fun StandaloneHistoricalBadge() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = stringResource(R.string.race_history_standalone_entry),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "Standalone Race Card Light", showBackground = true)
@Preview(name = "Standalone Race Card Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewStandaloneRaceCard() {
    val item = RaceListItem.StandaloneRace(
        raceResult = RaceResult(
            id = 77L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2018-09-16",
            eventName = "Berlin Marathon 2018",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 11_340_000L,
            placeOverall = 210,
            totalFinishers = 40_000,
            ageGroup = "M35-39",
            placeAgeGroup = 3,
            totalAgeGroupFinishers = 4_200,
            bibNumber = "12890",
            resultsUrl = "https://results.example.org/2018/12890",
            notes = "First sub-3:10 marathon before tracking with GPS phone."
        ),
        sortEpochSec = 1_537_099_200L,
        displayDate = "16.09.2018",
        sportType = RaceSportType.RUN
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            StandaloneRaceCard(
                item = item,
                onEdit = {},
                onDelete = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
