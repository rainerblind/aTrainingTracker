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

package com.atrainingtracker.trainingtracker.ui.equipment

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsSummaryBlock
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val RETIRED_BADGE_ALPHA = 0.8f
private const val PREVIEW_WORKOUTS_MTB = 42
private const val PREVIEW_WORKOUTS_SHOE = 38
private const val PREVIEW_WORKOUTS_RETIRED = 120
private const val PREVIEW_BIKE_ID_EMPTY = 3L
private const val PREVIEW_BIKE_ID_RETIRED = 4L
private const val PREVIEW_SENSOR_ID_SPEED = 3L

private const val FRAME_TYPE_MTB = 1
private const val FRAME_TYPE_CROSS = 2
internal const val FRAME_TYPE_ROAD = 3
private const val FRAME_TYPE_TT = 4

@Composable
private fun resolveFrameDescription(frameType: Int): String = when (frameType) {
    FRAME_TYPE_MTB -> stringResource(R.string.equipment_bike_type_mtb)
    FRAME_TYPE_CROSS -> stringResource(R.string.equipment_bike_type_cross)
    FRAME_TYPE_ROAD -> stringResource(R.string.equipment_bike_type_road)
    FRAME_TYPE_TT -> stringResource(R.string.equipment_bike_type_tt)
    else -> ""
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EquipmentItemCard(
    item: EquipmentItem,
    onConfigClick: (EquipmentItem) -> Unit,
    onStatsClick: (EquipmentItem) -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val frameDesc = resolveFrameDescription(item.frameType)
    val isStravaIdentical = !item.stravaName.isNullOrBlank() &&
        item.stravaName.trim().equals(item.name.trim(), ignoreCase = true)
    val isCompact = item.statsData.totalWorkouts == 0
    val cardAlpha = if (item.isRetired) EquipmentLayoutConstants.RETIRED_ALPHA else 1.0f

    Box {
        MappableListItem(
            modifier = Modifier
                .padding(
                    horizontal = EquipmentLayoutConstants.CARD_HORIZONTAL_MARGIN,
                    vertical = EquipmentLayoutConstants.CARD_VERTICAL_MARGIN
                )
                .defaultMinSize(minHeight = EquipmentLayoutConstants.MIN_TOUCH_TARGET_HEIGHT),
            alpha = cardAlpha,
            onClick = { onConfigClick(item) },
            onLongClick = { showMenu = true }
        ) {
            EquipmentItemConfigZone(
                item = item,
                frameDesc = frameDesc,
                isStravaIdentical = isStravaIdentical,
                isCompact = isCompact
            )
            if (item.statsData.totalWorkouts > 0) {
                EquipmentItemStatsZone(item = item, onStatsClick = onStatsClick)
            }
        }
        EquipmentItemContextMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            onDelete = onDelete,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }
}

@Composable
private fun EquipmentItemConfigZone(
    item: EquipmentItem,
    frameDesc: String,
    isStravaIdentical: Boolean,
    isCompact: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 12.dp,
                vertical = if (isCompact) {
                    EquipmentLayoutConstants.COMPACT_INNER_VERTICAL_PADDING
                } else {
                    EquipmentLayoutConstants.STANDARD_INNER_VERTICAL_PADDING
                }
            )
    ) {
        EquipmentItemHeaderRow(
            item = item,
            frameDesc = frameDesc,
            isStravaIdentical = isStravaIdentical,
            isCompact = isCompact
        )
        if (!item.stravaName.isNullOrBlank() && !isStravaIdentical) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StravaOriginalLogo()
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.stravaName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (item.linkedSportTypeNames.isNotBlank()) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Text(
                text = "${stringResource(R.string.equipment_sport_types)} ${item.linkedSportTypeNames}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.linkedDeviceNames.isNotBlank()) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Text(
                text = "${stringResource(R.string.SensorTypes)} ${item.linkedDeviceNames}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EquipmentItemHeaderRow(
    item: EquipmentItem,
    frameDesc: String,
    isStravaIdentical: Boolean,
    isCompact: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.name,
                style = if (isCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (isStravaIdentical) {
                Spacer(modifier = Modifier.width(8.dp))
                StravaOriginalLogo(modifier = Modifier.height(14.dp))
            }
            if (item.isRetired) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = RETIRED_BADGE_ALPHA)
                ) {
                    Text(
                        text = stringResource(R.string.equipment_retired),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        if (frameDesc.isNotEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = frameDesc,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EquipmentItemStatsZone(
    item: EquipmentItem,
    onStatsClick: (EquipmentItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onStatsClick(item) }
            .padding(horizontal = 12.dp)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))
        if (!item.firstUsed.isNullOrBlank() || !item.lastUsed.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                item.firstUsed?.let {
                    UsageItem(label = stringResource(R.string.stats_first_use), date = it)
                }
                item.lastUsed?.let {
                    UsageItem(label = stringResource(R.string.stats_last_use), date = it, alignEnd = true)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        StatsSummaryBlock(stats = item.statsData, onStatsClick = { onStatsClick(item) })
    }
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun EquipmentItemContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            containerColor = MaterialTheme.colorScheme.surface,
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = {
                    onDismiss()
                    onDelete()
                },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
            )
        }
    }
}

@Composable
fun UsageItem(label: String, date: String, alignEnd: Boolean = false) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        // Value on Top (Localized date formatting - REQ-UI-492.2)
        Text(
            text = DateTimeUtils.formatIsoDate(date),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Label Below
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
fun StravaOriginalLogo(modifier: Modifier = Modifier.height(14.dp)) {
    Image(
        painter = safePainterResource(id = R.drawable.logo_square_strava),
        contentDescription = "Strava",
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

private fun mockStats(
    title: String,
    dist: String,
    workouts: Int,
    timeWithUnits: String,
    ascent: String
) = StatsData(
    primaryTitle = "Foo",
    secondaryTitle = title,
    totalWorkouts = workouts,
    totalDistanceWithUnits = dist,
    timeWithUnits = timeWithUnits,
    totalAscentWithUnits = ascent
)

@Preview(showBackground = true, name = "Equipment Card - Linked Strava")
@Composable
private fun PreviewEquipmentCardLinked() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 1,
                    name = "Specialized Epic MTB",
                    linkedDeviceIds = listOf(1, 2),
                    linkedDeviceNames = "Garmin HRM, Wahoo Speed",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "Ride",
                    frameType = FRAME_TYPE_MTB,
                    stravaName = "My Epic",
                    stravaId = "b12345",
                    firstUsed = "2024-10-11",
                    lastUsed = "2024-10-12",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "1250 km",
                        workouts = PREVIEW_WORKOUTS_MTB,
                        timeWithUnits = "42:34:00",
                        ascent = "15400 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Simple Shoe")
@Composable
private fun PreviewEquipmentCardSimple() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 2,
                    name = "Asics Gel-Nimbus",
                    linkedDeviceIds = listOf(1, 2),
                    linkedDeviceNames = "",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "",
                    frameType = 0,
                    stravaName = null,
                    stravaId = null,
                    firstUsed = "2024-10-11",
                    lastUsed = "2024-10-12",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "450 km",
                        workouts = PREVIEW_WORKOUTS_SHOE,
                        timeWithUnits = "12:34:00",
                        ascent = "1200 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Empty")
@Composable
private fun PreviewEquipmentCardEmpty() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = PREVIEW_BIKE_ID_EMPTY,
                    name = "New Road Bike",
                    linkedDeviceIds = listOf(PREVIEW_SENSOR_ID_SPEED),
                    linkedDeviceNames = "Cycplus Speed",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "Ride",
                    frameType = FRAME_TYPE_ROAD,
                    stravaName = null,
                    stravaId = null,
                    firstUsed = null,
                    lastUsed = null,
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "0 km",
                        workouts = 0,
                        timeWithUnits = "00:00:00",
                        ascent = "0 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Retired Bike")
@Composable
private fun PreviewEquipmentCardRetired() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = PREVIEW_BIKE_ID_RETIRED,
                    name = "Old Mountain Bike",
                    linkedDeviceIds = emptyList(),
                    linkedDeviceNames = "",
                    linkedSportTypeIds = listOf(1),
                    linkedSportTypeNames = "Mountain Bike",
                    frameType = FRAME_TYPE_MTB,
                    stravaName = null,
                    stravaId = null,
                    firstUsed = "2020-05-01",
                    lastUsed = "2023-09-15",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "2500 km",
                        workouts = PREVIEW_WORKOUTS_RETIRED,
                        timeWithUnits = "98:00:00",
                        ascent = "15000 m"
                    ),
                    isRetired = true
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}
