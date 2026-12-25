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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.content.res.Configuration
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterBottomSheetBody
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterBottomSheetScaffold
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterSearchField
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Material 3 modal bottom sheet for multi-dimensional Known Locations (Lieblingsorte) filtering (REQ-UI-466.4).
 *
 * Employs [FilterBottomSheetScaffold] for design consistency across the application.
 * Allows users to search by keyword (location name or coordinates), choose minimum starts
 * threshold presets (≥ 3, 5, 10, 25 plus the active Expert Settings default), toggle
 * *"Always show manually added locations"*, or reset to show all locations.
 *
 * @param criteria Active filter criteria to initialize local UI state.
 * @param onApplyCriteria Callback invoked when the user applies updated criteria.
 * @param onClearAll Callback invoked when the user resets all criteria.
 * @param onDismissRequest Callback invoked when the sheet is closed.
 * @param configuredMinStarts Current Expert Settings `knownLocationsMinStarts` threshold so it
 *   remains selectable among presets even after the user clears active filters (`ATT-10333`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnownLocationsFilterBottomSheet(
    criteria: KnownLocationsFilterCriteria,
    onApplyCriteria: (KnownLocationsFilterCriteria) -> Unit,
    onClearAll: () -> Unit,
    onDismissRequest: () -> Unit,
    configuredMinStarts: Int = TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS
) {
    var draft by remember(criteria) { mutableStateOf(criteria) }

    FilterBottomSheetScaffold(
        title = stringResource(R.string.filter_known_locations_title),
        onDismissRequest = onDismissRequest,
        onClearAll = {
            draft = KnownLocationsFilterCriteria(
                query = "",
                minStarts = null,
                alwaysShowManualLocations = false
            )
            onClearAll()
        },
        onApply = {
            onApplyCriteria(draft.copy(query = draft.query.trim()))
            onDismissRequest()
        }
    ) {
        KnownLocationsFilterFields(
            draft = draft,
            configuredMinStarts = configuredMinStarts,
            activeMinStarts = criteria.minStarts,
            onDraftChange = { draft = it }
        )
    }
}

/**
 * Filter form fields inside [KnownLocationsFilterBottomSheet] (`REQ-UI-466.4`, `ATT-10333`).
 */
@VisibleForTesting
@Composable
internal fun KnownLocationsFilterFields(
    draft: KnownLocationsFilterCriteria,
    configuredMinStarts: Int,
    activeMinStarts: Int?,
    onDraftChange: (KnownLocationsFilterCriteria) -> Unit
) {
    // 1. Keyword / Location Search (REQ-UI-509.1)
    FilterSearchField(
        query = draft.query,
        onQueryChange = { onDraftChange(draft.copy(query = it)) },
        label = stringResource(R.string.filter_search_known_locations_hint)
    )

    // 2. Minimum Starts Thresholds (always retains configured Expert Settings preset)
    KnownLocationsMinStartsSection(
        selectedMinStarts = draft.minStarts,
        configuredMinStarts = configuredMinStarts,
        activeMinStarts = activeMinStarts,
        onSelectMinStarts = { minStarts ->
            onDraftChange(draft.copy(minStarts = minStarts))
        }
    )

    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )

    // 3. Always Show Manually Added Locations Toggle (REQ-UI-466.4 / ATT-10333)
    AlwaysShowManualLocationsRow(
        checked = draft.alwaysShowManualLocations,
        onCheckedChange = { enabled ->
            onDraftChange(draft.copy(alwaysShowManualLocations = enabled))
        }
    )
}

private val KNOWN_LOCATIONS_START_PRESETS = listOf(3, 5, 10, 25)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KnownLocationsMinStartsSection(
    selectedMinStarts: Int?,
    configuredMinStarts: Int,
    activeMinStarts: Int?,
    onSelectMinStarts: (Int?) -> Unit
) {
    Column {
        Text(
            text = stringResource(R.string.filter_section_starts),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        val startPresets = remember(configuredMinStarts, activeMinStarts) {
            (KNOWN_LOCATIONS_START_PRESETS + listOfNotNull(configuredMinStarts, activeMinStarts))
                .distinct()
                .sorted()
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            startPresets.forEach { count ->
                FilterChip(
                    selected = (selectedMinStarts == count),
                    onClick = {
                        onSelectMinStarts(if (selectedMinStarts == count) null else count)
                    },
                    label = {
                        Text(stringResource(R.string.filter_min_starts_chip_format, count))
                    },
                    modifier = Modifier.testTag("known_locations_filter_preset_$count")
                )
            }
        }
    }
}

@Composable
private fun AlwaysShowManualLocationsRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp)
            .testTag("known_locations_filter_manual_row"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.filter_always_show_manual_locations),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.filter_always_show_manual_locations_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag("known_locations_filter_manual_switch")
        )
    }
}

@Preview(name = "Known Locations Filter Bottom Sheet - Light", showBackground = true)
@Composable
private fun KnownLocationsFilterBottomSheetLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        val sample = KnownLocationsFilterCriteria(
            query = "Olymp",
            minStarts = 8,
            alwaysShowManualLocations = true
        )
        FilterBottomSheetBody(
            title = stringResource(R.string.filter_known_locations_title),
            onDismissRequest = {},
            onClearAll = {},
            onApply = {}
        ) {
            KnownLocationsFilterFields(
                draft = sample,
                configuredMinStarts = 8,
                activeMinStarts = sample.minStarts,
                onDraftChange = {}
            )
        }
    }
}

@Preview(
    name = "Known Locations Filter Bottom Sheet - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun KnownLocationsFilterBottomSheetDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        val sample = KnownLocationsFilterCriteria(
            query = "Olymp",
            minStarts = 8,
            alwaysShowManualLocations = true
        )
        FilterBottomSheetBody(
            title = stringResource(R.string.filter_known_locations_title),
            onDismissRequest = {},
            onClearAll = {},
            onApply = {}
        ) {
            KnownLocationsFilterFields(
                draft = sample,
                configuredMinStarts = 8,
                activeMinStarts = sample.minStarts,
                onDraftChange = {}
            )
        }
    }
}
