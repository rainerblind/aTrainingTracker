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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val BIKE_FRAME_MTB = 1
private const val BIKE_FRAME_CROSS = 2
private const val BIKE_FRAME_ROAD = 3
private const val BIKE_FRAME_TT = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BikeTypeSelector(
    selectedType: Int,
    onTypeSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    // Map of internal IDs to Display Labels
    val bikeTypes = listOf(
        BIKE_FRAME_MTB to stringResource(R.string.equipment_bike_type_mtb),
        BIKE_FRAME_CROSS to stringResource(R.string.equipment_bike_type_cross),
        BIKE_FRAME_ROAD to stringResource(R.string.equipment_bike_type_road),
        BIKE_FRAME_TT to stringResource(R.string.equipment_bike_type_tt)
    )

    // State for the Dropdown expansion
    var expanded by remember { mutableStateOf(false) }

    // Find the label for the current ID
    val currentLabel = bikeTypes.find { it.first == selectedType }?.second
        ?: stringResource(R.string.equipment_select_bike_type)

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = currentLabel,
            onValueChange = {},
            readOnly = true, // Prevents keyboard from opening
            label = { Text(stringResource(R.string.equipment_bike_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable) // Anchors the menu to the text field
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            bikeTypes.forEach { (id, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onTypeSelected(id)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Bike Type Selector Light")
@Composable
private fun BikeTypeSelectorLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Box(modifier = Modifier.padding(16.dp)) {
            BikeTypeSelector(selectedType = BIKE_FRAME_ROAD, onTypeSelected = {})
        }
    }
}

@Preview(showBackground = true, name = "Bike Type Selector Dark")
@Composable
private fun BikeTypeSelectorDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Box(modifier = Modifier.padding(16.dp)) {
            BikeTypeSelector(selectedType = BIKE_FRAME_MTB, onTypeSelected = {})
        }
    }
}

@Preview(showBackground = true, name = "Bike Type Selector AMOLED")
@Composable
private fun BikeTypeSelectorAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Box(modifier = Modifier.padding(16.dp)) {
            BikeTypeSelector(selectedType = 0, onTypeSelected = {})
        }
    }
}

