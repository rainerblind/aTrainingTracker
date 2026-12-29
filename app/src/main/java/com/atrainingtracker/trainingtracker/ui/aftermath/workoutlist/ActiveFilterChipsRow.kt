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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterFormattingUtils
import com.atrainingtracker.trainingtracker.ui.common.filters.RemovableFilterChip
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val FILTER_CHIP_MS_PER_SEC = 1000L
private const val FILTER_CHIP_SEC_PER_MIN = 60L

private data class ActiveFilterChipActions(
    val onRemoveQuery: () -> Unit,
    val onRemoveYear: () -> Unit,
    val onRemoveMonth: () -> Unit,
    val onRemoveDateRange: () -> Unit,
    val onRemoveBSportType: () -> Unit,
    val onRemoveSport: () -> Unit,
    val onRemoveEquipment: () -> Unit,
    val onRemoveCommute: () -> Unit,
    val onRemoveTrainer: () -> Unit,
    val onRemoveRace: () -> Unit,
    val onRemoveEpic: () -> Unit,
    val onRemoveSource: () -> Unit,
    val onRemoveGpsTrack: () -> Unit,
    val onRemoveDistanceRange: () -> Unit,
    val onRemoveDurationRange: () -> Unit,
    val onRemoveElevationRange: () -> Unit,
    val onRemoveStartLocation: () -> Unit,
    val onRemoveCluster: () -> Unit,
    val onRemoveWorkoutIds: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveFilterChipsRow(
    criteria: WorkoutFilterCriteria,
    onUpdateCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit,
    onClearAll: () -> Unit,
    sportName: String? = null,
    equipmentName: String? = null,
    modifier: Modifier = Modifier
) {
    if (criteria.isEmpty) return
    val currentLocale = LocalConfiguration.current.locales[0]

    ActiveFilterChipsRow(
        criteria = criteria,
        onRemoveQuery = { onUpdateCriteria { it.copy(query = "") } },
        onRemoveYear = { onUpdateCriteria { it.copy(year = null) } },
        onRemoveMonth = { onUpdateCriteria { it.copy(month = null) } },
        onRemoveDateRange = { onUpdateCriteria { it.copy(startDateS = null, endDateS = null) } },
        onRemoveBSportType = { onUpdateCriteria { it.copy(bSportType = null) } },
        onRemoveSport = { onUpdateCriteria { it.copy(sportTypeId = null) } },
        onRemoveEquipment = { onUpdateCriteria { it.copy(equipmentId = null) } },
        onRemoveCommute = { onUpdateCriteria { it.copy(isCommute = null) } },
        onRemoveTrainer = { onUpdateCriteria { it.copy(isTrainer = null) } },
        onRemoveRace = { onUpdateCriteria { it.copy(isRace = null) } },
        onRemoveEpic = { onUpdateCriteria { it.copy(isEpic = null) } },
        onRemoveSource = { onUpdateCriteria { it.copy(source = null) } },
        onRemoveGpsTrack = { onUpdateCriteria { it.copy(hasGpsTrack = null) } },
        onRemoveDistanceRange = { onUpdateCriteria { it.copy(minDistanceMeters = null, maxDistanceMeters = null) } },
        onRemoveDurationRange = { onUpdateCriteria { it.copy(minDurationSec = null, maxDurationSec = null) } },
        onRemoveElevationRange = { onUpdateCriteria { it.copy(minElevationGainMeters = null, maxElevationGainMeters = null) } },
        onRemoveStartLocation = {
            onUpdateCriteria {
                it.copy(
                    startLocationName = null,
                    startLocationLat = null,
                    startLocationLng = null,
                    startLocationRadiusM = null
                )
            }
        },
        onRemoveCluster = {
            onUpdateCriteria {
                it.copy(
                    clusterId = null,
                    clusterName = null
                )
            }
        },
        onRemoveWorkoutIds = {
            onUpdateCriteria {
                it.copy(
                    workoutIds = null,
                    workoutIdsLabel = null
                )
            }
        },
        onClearAll = onClearAll,
        sportName = sportName,
        equipmentName = equipmentName,
        modifier = modifier
    )
}

/**
 * Horizontal scrolling row displaying removable chips for each active workout filter dimension.
 *
 * Provides immediate visual feedback of active filters directly above the workout list,
 * allowing single-tap dismissal of individual filter criteria without opening the filter sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveFilterChipsRow(
    criteria: WorkoutFilterCriteria,
    onRemoveQuery: () -> Unit,
    onRemoveYear: () -> Unit,
    onRemoveMonth: () -> Unit,
    onRemoveDateRange: () -> Unit,
    onRemoveBSportType: () -> Unit = {},
    onRemoveSport: () -> Unit,
    onRemoveEquipment: () -> Unit,
    onRemoveCommute: () -> Unit,
    onRemoveTrainer: () -> Unit,
    onRemoveRace: () -> Unit = {},
    onRemoveEpic: () -> Unit = {},
    onRemoveSource: () -> Unit = {},
    onRemoveGpsTrack: () -> Unit,
    onRemoveDistanceRange: () -> Unit = {},
    onRemoveDurationRange: () -> Unit = {},
    onRemoveElevationRange: () -> Unit = {},
    onRemoveStartLocation: () -> Unit = {},
    onRemoveCluster: () -> Unit = {},
    onRemoveWorkoutIds: () -> Unit = {},
    onClearAll: () -> Unit,
    sportName: String? = null,
    equipmentName: String? = null,
    modifier: Modifier = Modifier
) {
    if (criteria.isEmpty) return
    val currentLocale = LocalConfiguration.current.locales[0]
    val actions = ActiveFilterChipActions(
        onRemoveQuery = onRemoveQuery,
        onRemoveYear = onRemoveYear,
        onRemoveMonth = onRemoveMonth,
        onRemoveDateRange = onRemoveDateRange,
        onRemoveBSportType = onRemoveBSportType,
        onRemoveSport = onRemoveSport,
        onRemoveEquipment = onRemoveEquipment,
        onRemoveCommute = onRemoveCommute,
        onRemoveTrainer = onRemoveTrainer,
        onRemoveRace = onRemoveRace,
        onRemoveEpic = onRemoveEpic,
        onRemoveSource = onRemoveSource,
        onRemoveGpsTrack = onRemoveGpsTrack,
        onRemoveDistanceRange = onRemoveDistanceRange,
        onRemoveDurationRange = onRemoveDurationRange,
        onRemoveElevationRange = onRemoveElevationRange,
        onRemoveStartLocation = onRemoveStartLocation,
        onRemoveCluster = onRemoveCluster,
        onRemoveWorkoutIds = onRemoveWorkoutIds
    )

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        radarAndLocationFilterChips(criteria = criteria, actions = actions)
        timeFilterChips(criteria = criteria, currentLocale = currentLocale, actions = actions)
        sportAndGearFilterChips(
            criteria = criteria,
            sportName = sportName,
            equipmentName = equipmentName,
            actions = actions
        )
        flagAndSourceFilterChips(criteria = criteria, actions = actions)
        numericRangeFilterChips(criteria = criteria, actions = actions)

        // Clear All Action Button
        item("clearAll") {
            TextButton(
                onClick = onClearAll,
                modifier = Modifier.padding(start = 4.dp).testTag("workout_filter_clear_all")
            ) {
                Text(
                    text = stringResource(R.string.filter_clear_all),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun LazyListScope.radarAndLocationFilterChips(
    criteria: WorkoutFilterCriteria,
    actions: ActiveFilterChipActions
) {
    val radarWorkoutIds = criteria.workoutIds
    if (!radarWorkoutIds.isNullOrEmpty()) {
        item("radarWorkoutIds") {
            val bubbleName = criteria.workoutIdsLabel?.trim()?.takeIf { it.isNotEmpty() }
            val label = if (bubbleName != null) {
                stringResource(R.string.sporting_journey_radar_filter_chip_named, bubbleName, radarWorkoutIds.size)
            } else {
                stringResource(R.string.sporting_journey_radar_filter_chip_unnamed, radarWorkoutIds.size)
            }
            RemovableFilterChip(
                label = label,
                onRemove = actions.onRemoveWorkoutIds,
                leadingIcon = Icons.Default.MyLocation,
                modifier = Modifier.testTag("workout_filter_chip_radar_bubble")
            )
        }
    }
    if (criteria.query.isNotBlank()) {
        item("query") {
            RemovableFilterChip(label = "\"${criteria.query}\"", onRemove = actions.onRemoveQuery)
        }
    }
    val hasStartLocation = (criteria.startLocationLat != null && criteria.startLocationLng != null) ||
        !criteria.startLocationName.isNullOrBlank()
    if (hasStartLocation) {
        item("startLocation") {
            val label = criteria.startLocationName?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.filter_start_location)
            RemovableFilterChip(label = label, onRemove = actions.onRemoveStartLocation)
        }
    }
    if (criteria.clusterId != null || !criteria.clusterName.isNullOrBlank()) {
        item("cluster") {
            val label = criteria.clusterName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.my_locations)
            RemovableFilterChip(label = label, onRemove = actions.onRemoveCluster)
        }
    }
}

private fun LazyListScope.timeFilterChips(
    criteria: WorkoutFilterCriteria,
    currentLocale: Locale,
    actions: ActiveFilterChipActions
) {
    criteria.year?.let { yr ->
        item("year") { RemovableFilterChip(label = yr.toString(), onRemove = actions.onRemoveYear) }
    }
    criteria.month?.let { month ->
        item("month") {
            val monthName = java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.SHORT, currentLocale)
            RemovableFilterChip(label = monthName, onRemove = actions.onRemoveMonth)
        }
    }
    if (criteria.startDateS != null || criteria.endDateS != null) {
        item("dateRange") {
            val dateFormat = DateFormat.getDateInstance(DateFormat.SHORT)
            val startText = criteria.startDateS?.let { dateFormat.format(Date(it * FILTER_CHIP_MS_PER_SEC)) } ?: "..."
            val endText = criteria.endDateS?.let { dateFormat.format(Date(it * FILTER_CHIP_MS_PER_SEC)) } ?: "..."
            RemovableFilterChip(label = "$startText - $endText", onRemove = actions.onRemoveDateRange)
        }
    }
}

private fun LazyListScope.sportAndGearFilterChips(
    criteria: WorkoutFilterCriteria,
    sportName: String?,
    equipmentName: String?,
    actions: ActiveFilterChipActions
) {
    criteria.bSportType?.let { bSport ->
        item("bSportType") {
            val labelRes = when (bSport) {
                BSportType.BIKE -> R.string.workout_summaries_tab_bike
                BSportType.RUN -> R.string.workout_summaries_tab_run
                BSportType.UNKNOWN, BSportType.CONFLICT -> R.string.workout_summaries_tab_other
            }
            RemovableFilterChip(label = stringResource(labelRes), onRemove = actions.onRemoveBSportType)
        }
    }
    if (criteria.sportTypeId != null) {
        item("sport") {
            RemovableFilterChip(
                label = sportName ?: stringResource(R.string.filter_section_sport),
                onRemove = actions.onRemoveSport
            )
        }
    }
    if (criteria.equipmentId != null) {
        item("equipment") {
            RemovableFilterChip(
                label = equipmentName ?: stringResource(R.string.filter_section_equipment),
                onRemove = actions.onRemoveEquipment
            )
        }
    }
}

private fun LazyListScope.flagAndSourceFilterChips(
    criteria: WorkoutFilterCriteria,
    actions: ActiveFilterChipActions
) {
    if (criteria.isCommute != null) {
        item("commute") {
            RemovableFilterChip(label = stringResource(R.string.filter_commute), onRemove = actions.onRemoveCommute)
        }
    }
    if (criteria.isTrainer != null) {
        item("trainer") {
            RemovableFilterChip(label = stringResource(R.string.filter_trainer), onRemove = actions.onRemoveTrainer)
        }
    }
    if (criteria.isRace != null) {
        item("race") {
            RemovableFilterChip(label = stringResource(R.string.filter_race_only), onRemove = actions.onRemoveRace)
        }
    }
    if (criteria.isEpic != null) {
        item("epic") {
            RemovableFilterChip(label = stringResource(R.string.filter_epic_only), onRemove = actions.onRemoveEpic)
        }
    }
    if (criteria.hasGpsTrack == true) {
        item("hasGps") {
            RemovableFilterChip(label = stringResource(R.string.filter_has_gps), onRemove = actions.onRemoveGpsTrack)
        }
    }
    criteria.source?.let { source ->
        item("source") {
            val labelRes = when (source) {
                WorkoutSource.TRACKED -> R.string.workout_source_tracked
                WorkoutSource.TCX -> R.string.workout_source_tcx
                WorkoutSource.GPX -> R.string.workout_source_gpx
                WorkoutSource.FIT -> R.string.workout_source_fit
            }
            RemovableFilterChip(label = stringResource(labelRes), onRemove = actions.onRemoveSource)
        }
    }
}

private fun LazyListScope.numericRangeFilterChips(
    criteria: WorkoutFilterCriteria,
    actions: ActiveFilterChipActions
) {
    if (criteria.minDistanceMeters != null || criteria.maxDistanceMeters != null) {
        item("distance") {
            val isImperial = FilterFormattingUtils.rememberIsImperialUnits()
            val label = FilterFormattingUtils.formatFilterDistanceChip(
                criteria.minDistanceMeters,
                criteria.maxDistanceMeters,
                isImperial
            )
            RemovableFilterChip(label = label, onRemove = actions.onRemoveDistanceRange)
        }
    }
    if (criteria.minDurationSec != null || criteria.maxDurationSec != null) {
        item("duration") {
            val minM = criteria.minDurationSec?.let { (it / FILTER_CHIP_SEC_PER_MIN).toString() }
            val maxM = criteria.maxDurationSec?.let { (it / FILTER_CHIP_SEC_PER_MIN).toString() }
            val label = when {
                minM != null && maxM != null -> stringResource(R.string.filter_duration_interval_format, minM, maxM)
                minM != null -> stringResource(R.string.filter_min_duration_format, minM)
                else -> stringResource(R.string.filter_max_duration_format, maxM.orEmpty())
            }
            RemovableFilterChip(label = label, onRemove = actions.onRemoveDurationRange)
        }
    }
    if (criteria.minElevationGainMeters != null || criteria.maxElevationGainMeters != null) {
        item("elevation") {
            val isImperial = FilterFormattingUtils.rememberIsImperialUnits()
            val label = FilterFormattingUtils.formatFilterElevationChip(
                criteria.minElevationGainMeters,
                criteria.maxElevationGainMeters,
                isImperial
            )
            RemovableFilterChip(label = label, onRemove = actions.onRemoveElevationRange)
        }
    }
}
