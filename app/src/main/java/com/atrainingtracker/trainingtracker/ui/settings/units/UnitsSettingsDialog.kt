/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.units

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SquareFoot
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions

/**
 * Units settings modal sheet offering a binary Material 3 [SingleChoiceSegmentedButtonRow]
 * for Metric vs. Imperial selection (`docs/design_guidelines.md` §1.1, REQ-SET-158.3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitsSettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sharedPreferences = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val key = TrainingApplication.SP_UNITS

    // Initial selection
    var selectedUnit by remember {
        mutableStateOf(TrainingApplication.getUnit())
    }

    AppBottomSheetContent(
        title = stringResource(R.string.prefsUnitsTitle),
        icon = Icons.Default.SquareFoot,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    sharedPreferences.edit().putString(key, selectedUnit.name).apply()
                    onDismiss()
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        val units = MyUnits.entries
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .testTag("units_segmented_button_row")
        ) {
            units.forEachIndexed { index, unit ->
                val isSelected = unit == selectedUnit
                SegmentedButton(
                    selected = isSelected,
                    onClick = { selectedUnit = unit },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = units.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("units_segment_${unit.name}")
                ) {
                    Text(
                        text = stringResource(unit.nameId),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
