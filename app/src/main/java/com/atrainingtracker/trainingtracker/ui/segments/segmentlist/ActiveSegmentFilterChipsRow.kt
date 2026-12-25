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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.filters.RemovableFilterChip

/**
 * Horizontal scrolling row displaying removable chips for each active segment filter dimension.
 *
 * Provides immediate visual feedback of active filters directly below the sport tabs,
 * allowing single-tap dismissal of individual filter criteria without opening the filter sheet.
 * Returns without rendering anything when [criteria] is empty.
 */
private const val CLIMB_CAT_4 = 1
private const val CLIMB_CAT_3 = 2
private const val CLIMB_CAT_2 = 3
private const val CLIMB_CAT_1 = 4
private const val CLIMB_CAT_HC = 5
private const val METERS_PER_KM = 1000.0

@Composable
private fun segmentClimbCategoryChipLabel(category: Int): String = when (category) {
    CLIMB_CAT_4 -> stringResource(R.string.filter_climb_chip_cat4)
    CLIMB_CAT_3 -> stringResource(R.string.filter_climb_chip_cat3)
    CLIMB_CAT_2 -> stringResource(R.string.filter_climb_chip_cat2)
    CLIMB_CAT_1 -> stringResource(R.string.filter_climb_chip_cat1)
    CLIMB_CAT_HC -> stringResource(R.string.filter_climb_chip_hc)
    else -> "≥ Cat. $category"
}

@Composable
fun ActiveSegmentFilterChipsRow(
    criteria: SegmentFilterCriteria,
    onRemoveQuery: () -> Unit,
    onRemoveClimbCategory: () -> Unit,
    onRemoveMinDistance: () -> Unit,
    onRemoveMinElevation: () -> Unit,
    onRemoveHasPR: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (criteria.isEmpty) return

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (criteria.query.isNotBlank()) {
            item("query") { RemovableFilterChip(label = "\"${criteria.query}\"", onRemove = onRemoveQuery) }
        }
        if (criteria.minClimbCategory != null) {
            item("climbCategory") {
                RemovableFilterChip(
                    label = segmentClimbCategoryChipLabel(criteria.minClimbCategory),
                    onRemove = onRemoveClimbCategory
                )
            }
        }
        if (criteria.minDistanceMeters != null) {
            item("minDistance") {
                val km = (criteria.minDistanceMeters / METERS_PER_KM).toInt()
                RemovableFilterChip(
                    label = stringResource(R.string.filter_min_distance_format, km.toString()),
                    onRemove = onRemoveMinDistance
                )
            }
        }
        if (criteria.minElevationGainMeters != null) {
            item("minElevation") {
                val meters = criteria.minElevationGainMeters.toInt()
                RemovableFilterChip(
                    label = stringResource(R.string.filter_min_elevation_format, meters.toString()),
                    onRemove = onRemoveMinElevation
                )
            }
        }
        if (criteria.hasPR == true) {
            item("hasPR") {
                RemovableFilterChip(label = stringResource(R.string.filter_has_pr), onRemove = onRemoveHasPR)
            }
        }
        item("clearAll") {
            TextButton(
                onClick = onClearAll,
                modifier = Modifier.padding(start = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.filter_clear_all),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
