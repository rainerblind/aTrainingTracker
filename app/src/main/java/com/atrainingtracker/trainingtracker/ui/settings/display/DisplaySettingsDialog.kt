/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.display

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication

import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode
import kotlin.math.roundToInt

@Composable
fun DisplaySettingsDialog(
    onDismiss: () -> Unit,
    onSettingsChanged: (() -> Unit)? = null,
    onNavigateToTuning: (() -> Unit)? = null
) {
    var currentOptions by remember { 
        mutableStateOf(TrainingApplication.getDisplayOptions().toSet())
    }
    var currentThemeMode by remember {
        mutableStateOf(TrainingApplication.getCockpitThemeMode())
    }
    var currentBrightnessMode by remember {
        mutableStateOf(TrainingApplication.getDisplayBrightnessMode())
    }
    var currentCustomBrightness by remember {
        mutableStateOf(TrainingApplication.getCustomDisplayBrightness())
    }
    
    AppBottomSheetContent(
        title = stringResource(R.string.Display),
        icon = Icons.Default.DisplaySettings,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    TrainingApplication.setDisplayOptions(currentOptions)
                    TrainingApplication.setCockpitThemeMode(currentThemeMode)
                    TrainingApplication.setDisplayBrightnessSettings(currentBrightnessMode, currentCustomBrightness)
                    onSettingsChanged?.invoke()
                    onDismiss()
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DisplayOptionToggle(
                    label = stringResource(R.string.forcePortrait),
                    subtitle = stringResource(R.string.forcePortraitSummary),
                    isChecked = currentOptions.contains("forcePortrait"),
                    onCheckedChange = { checked ->
                        currentOptions = if (checked) currentOptions + "forcePortrait" else currentOptions - "forcePortrait"
                    }
                )
                DisplayOptionToggle(
                    label = stringResource(R.string.prefsKeepScreenOnTitle),
                    subtitle = stringResource(R.string.prefsKeepScreenOnSummary),
                    isChecked = currentOptions.contains("keepScreenOn"),
                    onCheckedChange = { checked ->
                        currentOptions = if (checked) currentOptions + "keepScreenOn" else currentOptions - "keepScreenOn"
                    }
                )
                DisplayOptionToggle(
                    label = stringResource(R.string.prefsNoUnlockingTitle),
                    subtitle = stringResource(R.string.prefsNoUnlockingSummary),
                    isChecked = currentOptions.contains("noUnlocking"),
                    onCheckedChange = { checked ->
                        currentOptions = if (checked) currentOptions + "noUnlocking" else currentOptions - "noUnlocking"
                    }
                )
                DisplayOptionToggle(
                    label = stringResource(R.string.prefs_volume_keys_switch_cockpit_tabs_title),
                    subtitle = stringResource(R.string.prefs_volume_keys_switch_cockpit_tabs_summary),
                    isChecked = currentOptions.contains("volumeKeysSwitchCockpitTabs"),
                    onCheckedChange = { checked ->
                        currentOptions = if (checked) currentOptions + "volumeKeysSwitchCockpitTabs" else currentOptions - "volumeKeysSwitchCockpitTabs"
                    }
                )
            }

            HorizontalDivider()

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_category_savings),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_category_savings_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cockpit_theme_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.cockpit_theme_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val isSystemSelected = currentThemeMode == CockpitThemeMode.SYSTEM
                        val isAlwaysDarkSelected = currentThemeMode == CockpitThemeMode.ALWAYS_DARK
                        SegmentedButton(
                            selected = isSystemSelected,
                            onClick = { currentThemeMode = CockpitThemeMode.SYSTEM },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.cockpit_theme_system),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSystemSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = isAlwaysDarkSelected,
                            onClick = { currentThemeMode = CockpitThemeMode.ALWAYS_DARK },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.cockpit_theme_always_dark),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isAlwaysDarkSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.display_brightness_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val brightnessDesc = when (currentBrightnessMode) {
                        DisplayBrightnessMode.SYSTEM -> stringResource(R.string.display_brightness_system_desc)
                        DisplayBrightnessMode.AUTO -> stringResource(R.string.display_brightness_auto_desc)
                        DisplayBrightnessMode.CUSTOM -> stringResource(R.string.display_brightness_custom_desc)
                    }
                    Text(
                        text = brightnessDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val isSysBright = currentBrightnessMode == DisplayBrightnessMode.SYSTEM
                        val isAutoBright = currentBrightnessMode == DisplayBrightnessMode.AUTO
                        val isCustomBright = currentBrightnessMode == DisplayBrightnessMode.CUSTOM
                        SegmentedButton(
                            selected = isSysBright,
                            onClick = { currentBrightnessMode = DisplayBrightnessMode.SYSTEM },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.display_brightness_system),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSysBright) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = isAutoBright,
                            onClick = { currentBrightnessMode = DisplayBrightnessMode.AUTO },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.display_brightness_auto),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isAutoBright) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = isCustomBright,
                            onClick = { currentBrightnessMode = DisplayBrightnessMode.CUSTOM },
                            shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.display_brightness_custom),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isCustomBright) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (currentBrightnessMode == DisplayBrightnessMode.CUSTOM) {
                        val percent = (currentCustomBrightness * 100f).roundToInt()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.display_brightness_slider_format, percent),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = currentCustomBrightness,
                                onValueChange = { currentCustomBrightness = it },
                                valueRange = 0.05f..1.0f,
                                steps = 18,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (onNavigateToTuning != null) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    OutlinedButton(
                        onClick = onNavigateToTuning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tune),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.advanced_tuning_title))
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayOptionToggle(
    label: String, 
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 16.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.scale(0.7f)
        )
    }
}
