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

package com.atrainingtracker.trainingtracker.ui.common.filters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.flow.flowOf

/**
 * Standardized favorite start location filter section across filter bottom sheets (REQ-UI-509.3, ATT-10326).
 *
 * Renders chips for known/favorite locations (Lieblingsorte). By default filters to frequent
 * locations ([KnownLocationItem.hitCount] >= configured [TuningPreferencesDataStore.knownLocationsMinStarts],
 * factory default `5`) with an interactive toggle chip to expand all locations while always
 * preserving any currently selected location chip.
 *
 * @param knownLocations List of known locations to display.
 * @param selectedLat Currently selected start location latitude.
 * @param selectedLng Currently selected start location longitude.
 * @param onLocationSelected Callback invoked with selected location properties (or nulls to deselect).
 * @param modifier Optional modifier applied to the root column.
 * @param title Section title header.
 * @param minStartsThreshold Optional explicit threshold override; when `null`, reactively observes
 *   [TuningPreferencesDataStore.knownLocationsMinStartsFlow].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartLocationFilterSection(
    knownLocations: List<KnownLocationItem>,
    selectedLat: Double?,
    selectedLng: Double?,
    onLocationSelected: (name: String?, lat: Double?, lng: Double?, radiusM: Double?) -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.filter_section_start_at),
    minStartsThreshold: Int? = null
) {
    if (knownLocations.isEmpty()) return

    val resolvedMinStarts = rememberKnownLocationsMinStartsThreshold(minStartsThreshold)

    var showAllLocations by remember { mutableStateOf(false) }
    val hasInfrequentLocations = remember(knownLocations, resolvedMinStarts) {
        knownLocations.any { it.hitCount < resolvedMinStarts }
    }
    val displayedLocations = remember(
        knownLocations,
        selectedLat,
        selectedLng,
        showAllLocations,
        hasInfrequentLocations,
        resolvedMinStarts
    ) {
        filterDisplayedStartLocations(
            knownLocations = knownLocations,
            selectedLat = selectedLat,
            selectedLng = selectedLng,
            showAllLocations = showAllLocations || !hasInfrequentLocations,
            minStarts = resolvedMinStarts
        )
    }

    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StartLocationFilterChips(
                displayedLocations = displayedLocations,
                selectedLat = selectedLat,
                selectedLng = selectedLng,
                onLocationSelected = onLocationSelected,
                hasInfrequentLocations = hasInfrequentLocations,
                showAllLocations = showAllLocations,
                onToggleShowAll = { showAllLocations = !showAllLocations },
                resolvedMinStarts = resolvedMinStarts
            )
        }
    }
}

@Composable
private fun StartLocationFilterChips(
    displayedLocations: List<KnownLocationItem>,
    selectedLat: Double?,
    selectedLng: Double?,
    onLocationSelected: (name: String?, lat: Double?, lng: Double?, radiusM: Double?) -> Unit,
    hasInfrequentLocations: Boolean,
    showAllLocations: Boolean,
    onToggleShowAll: () -> Unit,
    resolvedMinStarts: Int
) {
    displayedLocations.forEach { loc ->
        val isSelected = selectedLat == loc.latLng.latitude && selectedLng == loc.latLng.longitude
        FilterChip(
            selected = isSelected,
            onClick = {
                if (isSelected) {
                    onLocationSelected(null, null, null, null)
                } else {
                    onLocationSelected(
                        loc.name,
                        loc.latLng.latitude,
                        loc.latLng.longitude,
                        loc.radius.toDouble()
                    )
                }
            },
            label = { Text(loc.name) }
        )
    }
    if (hasInfrequentLocations) {
        FilterChip(
            selected = showAllLocations,
            onClick = onToggleShowAll,
            label = {
                Text(
                    if (showAllLocations) {
                        stringResource(R.string.filter_locations_show_frequent, resolvedMinStarts)
                    } else {
                        stringResource(R.string.filter_locations_show_all)
                    }
                )
            }
        )
    }
}

@Composable
private fun rememberKnownLocationsMinStartsThreshold(overrideThreshold: Int?): Int {
    val rawValue = if (overrideThreshold != null) {
        overrideThreshold
    } else {
        val context = LocalContext.current
        val isInspection = LocalInspectionMode.current
        val tuningDataStore = remember(context, isInspection) {
            if (isInspection) null else runCatching { TuningPreferencesDataStore.getInstance(context) }.getOrNull()
        }
        val persisted by (tuningDataStore?.knownLocationsMinStartsFlow
            ?: remember { flowOf(TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS) })
            .collectAsState(
                initial = tuningDataStore?.getTuningConfig()?.knownLocationsMinStarts
                    ?: TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS
            )
        persisted
    }
    return rawValue.coerceIn(
        TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS,
        TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS
    )
}

private fun filterDisplayedStartLocations(
    knownLocations: List<KnownLocationItem>,
    selectedLat: Double?,
    selectedLng: Double?,
    showAllLocations: Boolean,
    minStarts: Int
): List<KnownLocationItem> = if (showAllLocations) {
    knownLocations
} else {
    knownLocations.filter { loc ->
        loc.hitCount >= minStarts || (selectedLat == loc.latLng.latitude && selectedLng == loc.latLng.longitude)
    }
}
