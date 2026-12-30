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

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.dialogs.PowerHrDynamicsInfoDialog
import com.atrainingtracker.trainingtracker.ui.settings.tuning.SubordinateTuningToggleItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningToggleItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val PHYSIOLOGY_DIVIDER_ALPHA = 0.4f

/**
 * Physiology & Training Models accordion category in Advanced Settings
 * (`REQ-UI-403` / `REQ-UI-424` / `REQ-REV-009` / `REQ-SET-113.1` / `REQ-SET-159.4`).
 */
@Suppress("LongParameterList")
@Composable
fun PhysiologyModelsSection(
    enableCogganPowerMetrics: Boolean,
    onEnableCogganPowerMetricsChange: (Boolean) -> Unit,
    showCogganPowerInWorkoutSummary: Boolean = true,
    onShowCogganPowerInWorkoutSummaryChange: (Boolean) -> Unit = {},
    enablePmcModel: Boolean,
    onEnablePmcModelChange: (Boolean) -> Unit,
    enableAerobicEfficiencyModel: Boolean,
    onEnableAerobicEfficiencyModelChange: (Boolean) -> Unit,
    showAerobicEfficiencyInWorkoutSummary: Boolean = true,
    onShowAerobicEfficiencyInWorkoutSummaryChange: (Boolean) -> Unit = {},
    enableCriticalPowerModel: Boolean,
    onEnableCriticalPowerModelChange: (Boolean) -> Unit,
    showCriticalPowerInWorkoutSummary: Boolean = true,
    onShowCriticalPowerInWorkoutSummaryChange: (Boolean) -> Unit = {},
    enableCardioPowerDynamics: Boolean = false,
    onEnableCardioPowerDynamicsChange: (Boolean) -> Unit = {},
    showCardioPowerInWorkoutSummary: Boolean = true,
    onShowCardioPowerInWorkoutSummaryChange: (Boolean) -> Unit = {},
    onCardioPowerInfoClick: (() -> Unit)? = null,
    showRpeAndFeel: Boolean = false,
    onShowRpeAndFeelChange: (Boolean) -> Unit = {}
) {
    var showInternalInfoDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CorePhysiologyModelToggles(
            enableCogganPowerMetrics = enableCogganPowerMetrics,
            onEnableCogganPowerMetricsChange = onEnableCogganPowerMetricsChange,
            showCogganPowerInWorkoutSummary = showCogganPowerInWorkoutSummary,
            onShowCogganPowerInWorkoutSummaryChange = onShowCogganPowerInWorkoutSummaryChange,
            enablePmcModel = enablePmcModel,
            onEnablePmcModelChange = onEnablePmcModelChange,
            enableAerobicEfficiencyModel = enableAerobicEfficiencyModel,
            onEnableAerobicEfficiencyModelChange = onEnableAerobicEfficiencyModelChange,
            showAerobicEfficiencyInWorkoutSummary = showAerobicEfficiencyInWorkoutSummary,
            onShowAerobicEfficiencyInWorkoutSummaryChange = onShowAerobicEfficiencyInWorkoutSummaryChange,
            enableCriticalPowerModel = enableCriticalPowerModel,
            onEnableCriticalPowerModelChange = onEnableCriticalPowerModelChange,
            showCriticalPowerInWorkoutSummary = showCriticalPowerInWorkoutSummary,
            onShowCriticalPowerInWorkoutSummaryChange = onShowCriticalPowerInWorkoutSummaryChange
        )
        PhysiologySectionDivider()
        CardioPowerDynamicsRow(
            enabled = enableCardioPowerDynamics,
            onEnabledChange = onEnableCardioPowerDynamicsChange,
            showInSummary = showCardioPowerInWorkoutSummary,
            onShowInSummaryChange = onShowCardioPowerInWorkoutSummaryChange,
            onInfoClick = {
                if (onCardioPowerInfoClick != null) {
                    onCardioPowerInfoClick()
                } else {
                    showInternalInfoDialog = true
                }
            }
        )
        PhysiologySectionDivider()
        TuningToggleItem(
            title = stringResource(R.string.settings_workout_card_rpe_feel),
            isChecked = showRpeAndFeel,
            onCheckedChange = onShowRpeAndFeelChange,
            summary = stringResource(R.string.tuning_rpe_feel_desc)
        )
    }

    if (showInternalInfoDialog) {
        PowerHrDynamicsInfoDialog(onDismissRequest = { showInternalInfoDialog = false })
    }
}

@Suppress("LongParameterList")
@Composable
private fun CorePhysiologyModelToggles(
    enableCogganPowerMetrics: Boolean,
    onEnableCogganPowerMetricsChange: (Boolean) -> Unit,
    showCogganPowerInWorkoutSummary: Boolean,
    onShowCogganPowerInWorkoutSummaryChange: (Boolean) -> Unit,
    enablePmcModel: Boolean,
    onEnablePmcModelChange: (Boolean) -> Unit,
    enableAerobicEfficiencyModel: Boolean,
    onEnableAerobicEfficiencyModelChange: (Boolean) -> Unit,
    showAerobicEfficiencyInWorkoutSummary: Boolean,
    onShowAerobicEfficiencyInWorkoutSummaryChange: (Boolean) -> Unit,
    enableCriticalPowerModel: Boolean,
    onEnableCriticalPowerModelChange: (Boolean) -> Unit,
    showCriticalPowerInWorkoutSummary: Boolean,
    onShowCriticalPowerInWorkoutSummaryChange: (Boolean) -> Unit
) {
    PhysiologyModelWithSummaryToggle(
        titleRes = R.string.tuning_physiology_coggan_title,
        descRes = R.string.tuning_physiology_coggan_desc,
        enabled = enableCogganPowerMetrics,
        onEnabledChange = onEnableCogganPowerMetricsChange,
        showInSummary = showCogganPowerInWorkoutSummary,
        onShowInSummaryChange = onShowCogganPowerInWorkoutSummaryChange
    )
    PhysiologySectionDivider()
    TuningToggleItem(
        title = stringResource(R.string.tuning_physiology_pmc_title),
        isChecked = enablePmcModel,
        onCheckedChange = onEnablePmcModelChange,
        summary = stringResource(R.string.tuning_physiology_pmc_desc)
    )
    PhysiologySectionDivider()
    PhysiologyModelWithSummaryToggle(
        titleRes = R.string.tuning_physiology_ef_title,
        descRes = R.string.tuning_physiology_ef_desc,
        enabled = enableAerobicEfficiencyModel,
        onEnabledChange = onEnableAerobicEfficiencyModelChange,
        showInSummary = showAerobicEfficiencyInWorkoutSummary,
        onShowInSummaryChange = onShowAerobicEfficiencyInWorkoutSummaryChange
    )
    PhysiologySectionDivider()
    PhysiologyModelWithSummaryToggle(
        titleRes = R.string.tuning_physiology_cp_title,
        descRes = R.string.tuning_physiology_cp_desc,
        enabled = enableCriticalPowerModel,
        onEnabledChange = onEnableCriticalPowerModelChange,
        showInSummary = showCriticalPowerInWorkoutSummary,
        onShowInSummaryChange = onShowCriticalPowerInWorkoutSummaryChange
    )
}

@Composable
private fun PhysiologySectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PHYSIOLOGY_DIVIDER_ALPHA))
}

@Composable
private fun PhysiologyModelWithSummaryToggle(
    titleRes: Int,
    descRes: Int,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    showInSummary: Boolean,
    onShowInSummaryChange: (Boolean) -> Unit
) {
    TuningToggleItem(
        title = stringResource(titleRes),
        isChecked = enabled,
        onCheckedChange = onEnabledChange,
        summary = stringResource(descRes)
    )
    if (enabled) {
        SubordinateTuningToggleItem(
            title = stringResource(R.string.tuning_physiology_show_in_workout_summary),
            isChecked = showInSummary,
            onCheckedChange = onShowInSummaryChange
        )
    }
}

@Composable
private fun CardioPowerDynamicsRow(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    showInSummary: Boolean,
    onShowInSummaryChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TuningToggleItem(
                title = stringResource(R.string.tuning_physiology_cardio_power_title),
                isChecked = enabled,
                onCheckedChange = onEnabledChange,
                summary = stringResource(R.string.tuning_physiology_cardio_power_desc)
            )
        }
        IconButton(
            onClick = onInfoClick,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = stringResource(R.string.cardio_power_info_title),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    if (enabled) {
        SubordinateTuningToggleItem(
            title = stringResource(R.string.tuning_physiology_show_in_workout_summary),
            isChecked = showInSummary,
            onCheckedChange = onShowInSummaryChange
        )
    }
}

@Preview(name = "Default (Coggan Only) - Light", showBackground = true)
@Preview(name = "Default (Coggan Only) - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PhysiologyModelsSectionDefaultPreview() {
    ATrainingTrackerTheme {
        Surface {
            PhysiologyModelsSection(
                enableCogganPowerMetrics = true,
                onEnableCogganPowerMetricsChange = {},
                enablePmcModel = false,
                onEnablePmcModelChange = {},
                enableAerobicEfficiencyModel = false,
                onEnableAerobicEfficiencyModelChange = {},
                enableCriticalPowerModel = false,
                onEnableCriticalPowerModelChange = {}
            )
        }
    }
}

@Preview(name = "All Enabled - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PhysiologyModelsSectionAllEnabledPreview() {
    ATrainingTrackerTheme {
        Surface {
            PhysiologyModelsSection(
                enableCogganPowerMetrics = true,
                onEnableCogganPowerMetricsChange = {},
                enablePmcModel = true,
                onEnablePmcModelChange = {},
                enableAerobicEfficiencyModel = true,
                onEnableAerobicEfficiencyModelChange = {},
                enableCriticalPowerModel = true,
                onEnableCriticalPowerModelChange = {},
                enableCardioPowerDynamics = true,
                onEnableCardioPowerDynamicsChange = {},
                showRpeAndFeel = true,
                onShowRpeAndFeelChange = {}
            )
        }
    }
}
