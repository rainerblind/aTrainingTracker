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

package com.atrainingtracker.trainingtracker.ui.settings.search

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchTuningSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Bottom sheet wrapper for configuring sensor search retry attempts, automatic search triggers,
 * and discovery behavior (`REQ-SET-159.1`, `docs/design_guidelines.md §3.2`).
 *
 * Delegates all state loading/saving and UI form controls directly to [SensorSearchPreferences]
 * and [SensorSearchTuningSection] so there is a single source of truth shared with
 * `AdvancedTuningScreen`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchSettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var stagedPrefs by remember(context) { mutableStateOf(SensorSearchPreferences.load(context)) }

    SearchSettingsSheetContent(
        prefs = stagedPrefs,
        onPrefsChange = { stagedPrefs = it },
        onSave = {
            SensorSearchPreferences.save(context, stagedPrefs)
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun SearchSettingsSheetContent(
    prefs: SensorSearchPreferences,
    onPrefsChange: (SensorSearchPreferences) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AppBottomSheetContent(
        title = stringResource(R.string.Search_Settings),
        iconPainter = painterResource(id = R.drawable.ic_search),
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = onSave,
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            SensorSearchTuningSection(
                prefs = prefs,
                onPrefsChange = onPrefsChange,
                showAntMissingAdapterWarningsToggle = false,
                periodicResearchToggleTestTag = "periodic_research_toggle",
                periodicResearchPeriodTestTagProvider = { optionSec -> "periodic_research_period_$optionSec" }
            )
        }
    }
}

@Preview(name = "SearchSettingsDialog - Light", showBackground = true)
@Preview(name = "SearchSettingsDialog - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun SearchSettingsDialogPreview() {
    ATrainingTrackerTheme {
        Surface {
            SearchSettingsSheetContent(
                prefs = SensorSearchPreferences(),
                onPrefsChange = {},
                onSave = {},
                onDismiss = {}
            )
        }
    }
}
