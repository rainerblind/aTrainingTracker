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

package com.atrainingtracker.trainingtracker.ui.segments.segmentlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterBottomSheetScaffold
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterSearchField

/**
 * Material 3 modal bottom sheet for multi-dimensional starred segment filtering.
 *
 * Employs [FilterBottomSheetScaffold] for consistent styling with workout and route filtering.
 * Allows users to search by keyword (name/city), select a minimum Strava climb category,
 * choose minimum distance and elevation gain thresholds, and toggle has-PR status.
 *
 * ### Climb Category Labels
 * Strava climb categories map as follows: 1 = Cat. 4, 2 = Cat. 3, 3 = Cat. 2, 4 = Cat. 1, 5 = HC.
 * Selecting a chip filters to segments at or above that minimum category; category-0 segments
 * (uncategorized) are always excluded when this filter is active.
 */
private val SEGMENT_CLIMB_CATEGORY_OPTIONS = listOf(
    R.string.filter_climb_cat_4 to 1,
    R.string.filter_climb_cat_3 to 2,
    R.string.filter_climb_cat_2 to 3,
    R.string.filter_climb_cat_1 to 4,
    R.string.filter_climb_cat_hc to 5
)
private val SEGMENT_DISTANCE_THRESHOLDS_KM = listOf(5.0, 10.0, 25.0, 50.0)
private val SEGMENT_ELEVATION_THRESHOLDS_M = listOf(100.0, 250.0, 500.0, 1000.0)
private const val METERS_PER_KILOMETER = 1000.0

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SegmentFilterBottomSheet(
    criteria: SegmentFilterCriteria,
    onApplyCriteria: (SegmentFilterCriteria) -> Unit,
    onClearAll: () -> Unit,
    onDismissRequest: () -> Unit
) {
    var draft by remember(criteria) { mutableStateOf(criteria) }

    FilterBottomSheetScaffold(
        title = stringResource(R.string.filter_segments_title),
        onDismissRequest = onDismissRequest,
        onClearAll = {
            draft = SegmentFilterCriteria()
            onClearAll()
        },
        onApply = {
            onApplyCriteria(draft.copy(query = draft.query.trim()))
            onDismissRequest()
        }
    ) {
        FilterSearchField(
            query = draft.query,
            onQueryChange = { draft = draft.copy(query = it) },
            label = stringResource(R.string.filter_search_segments_hint)
        )
        SegmentClimbCategoryFilterSection(
            selectedCategory = draft.minClimbCategory,
            onSelectCategory = { value ->
                draft = draft.copy(minClimbCategory = if (draft.minClimbCategory == value) null else value)
            }
        )
        SegmentThresholdsFilterSection(
            selectedDistanceMeters = draft.minDistanceMeters,
            selectedElevationMeters = draft.minElevationGainMeters,
            onSelectDistance = { meters ->
                draft = draft.copy(minDistanceMeters = if (draft.minDistanceMeters == meters) null else meters)
            },
            onSelectElevation = { meters ->
                draft = draft.copy(
                    minElevationGainMeters = if (draft.minElevationGainMeters == meters) null else meters
                )
            }
        )
        SegmentAttributesFilterSection(
            hasPr = draft.hasPR == true,
            onToggleHasPr = { draft = draft.copy(hasPR = if (draft.hasPR == true) null else true) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentClimbCategoryFilterSection(
    selectedCategory: Int?,
    onSelectCategory: (Int) -> Unit
) {
    Column {
        Text(
            text = stringResource(R.string.filter_section_climb_category),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SEGMENT_CLIMB_CATEGORY_OPTIONS.forEach { (labelRes, value) ->
                FilterChip(
                    selected = (selectedCategory == value),
                    onClick = { onSelectCategory(value) },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentThresholdsFilterSection(
    selectedDistanceMeters: Double?,
    selectedElevationMeters: Double?,
    onSelectDistance: (Double) -> Unit,
    onSelectElevation: (Double) -> Unit
) {
    Column {
        Text(
            text = stringResource(R.string.filter_section_thresholds),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SEGMENT_DISTANCE_THRESHOLDS_KM.forEach { km ->
                val meters = km * METERS_PER_KILOMETER
                FilterChip(
                    selected = (selectedDistanceMeters == meters),
                    onClick = { onSelectDistance(meters) },
                    label = { Text(stringResource(R.string.filter_min_distance_format, km.toInt().toString())) }
                )
            }
            SEGMENT_ELEVATION_THRESHOLDS_M.forEach { m ->
                FilterChip(
                    selected = (selectedElevationMeters == m),
                    onClick = { onSelectElevation(m) },
                    label = { Text(stringResource(R.string.filter_min_elevation_format, m.toInt().toString())) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentAttributesFilterSection(
    hasPr: Boolean,
    onToggleHasPr: () -> Unit
) {
    Column {
        Text(
            text = stringResource(R.string.filter_section_attributes),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = hasPr,
                onClick = onToggleHasPr,
                label = { Text(stringResource(R.string.filter_has_pr)) }
            )
        }
    }
}
