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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

private const val PRIMARY_SWITCH_SCALE = 0.8f
private const val SUBORDINATE_SWITCH_SCALE = 0.6f
private const val SUBORDINATE_TRACK_ALPHA = 0.45f
private const val WARNING_CONTAINER_ALPHA = 0.5f

/**
 * Reusable slider form control for advanced tuning options (REQ-UI-262, REQ-SET-077).
 */
@Composable
fun TuningSliderItem(
    title: String,
    valueText: String,
    helperText: String,
    defaultText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val contentAlpha = if (enabled) 1f else TTAlpha.Disabled
    val valueColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        TuningSliderHeaderRow(
            title = title,
            valueText = valueText,
            contentAlpha = contentAlpha,
            valueColor = valueColor
        )
        if (helperText.isNotEmpty()) {
            Text(
                text = helperText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
            )
        }
        if (defaultText.isNotEmpty()) {
            Text(
                text = defaultText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline.copy(alpha = contentAlpha)
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
    }
}

@Composable
private fun TuningSliderHeaderRow(
    title: String,
    valueText: String,
    contentAlpha: Float,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 8.dp)
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            color = valueColor
        )
    }
}

/**
 * Reusable toggle switch form control for advanced tuning options (REQ-UI-262, REQ-SET-077).
 */
@Composable
fun TuningToggleItem(
    title: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val contentAlpha = if (enabled) 1f else TTAlpha.Disabled
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!isChecked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
            )
            if (!summary.isNullOrEmpty()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                )
            }
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.scale(PRIMARY_SWITCH_SCALE)
        )
    }
}

/**
 * Advisory notice banner for advanced tuning and experimental settings.
 */
@Composable
fun TuningWarningNotice(modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = WARNING_CONTAINER_ALPHA)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.advanced_tuning_warning_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.advanced_tuning_warning_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Compact subordinate toggle switch for secondary child settings (Rule 59, ATT-4432, ATT-4464, ATT-4513).
 */
@Composable
fun SubordinateTuningToggleItem(
    title: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val contentAlpha = if (enabled) 1f else TTAlpha.Disabled
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!isChecked) }
            .padding(top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Switch(
            checked = isChecked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.scale(SUBORDINATE_SWITCH_SCALE),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = SUBORDINATE_TRACK_ALPHA)
            )
        )
    }
}

/**
 * Standardized single-choice segmented button row form control for advanced tuning options (REQ-UI-262, ATT-7536).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> TuningSegmentedButtonRow(
    title: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelProvider: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    helperText: String? = null,
    enabled: Boolean = true,
    optionTestTagProvider: ((T) -> String)? = null
) {
    val contentAlpha = if (enabled) 1f else TTAlpha.Disabled
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TuningControlHeader(title = title, helperText = helperText, contentAlpha = contentAlpha)
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = option == selectedOption
                val tag = optionTestTagProvider?.invoke(option)
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onOptionSelected(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    enabled = enabled,
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = if (tag != null) Modifier.testTag(tag) else Modifier
                ) {
                    Text(
                        text = labelProvider(option),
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

/**
 * Standardized exposed dropdown menu form control for advanced tuning options (REQ-UI-262, ATT-7536).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> TuningDropdownRow(
    title: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelProvider: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    helperText: String? = null,
    enabled: Boolean = true,
    testTag: String? = null,
    itemTestTagPrefix: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val contentAlpha = if (enabled) 1f else TTAlpha.Disabled
    val menuModifier = if (testTag != null) Modifier.fillMaxWidth().testTag(testTag) else Modifier.fillMaxWidth()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TuningControlHeader(title = title, helperText = helperText, contentAlpha = contentAlpha)
        ExposedDropdownMenuBox(
            expanded = expanded && enabled,
            onExpandedChange = { if (enabled) expanded = !expanded },
            modifier = menuModifier
        ) {
            OutlinedTextField(
                value = labelProvider(selectedOption),
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            TuningDropdownItemsMenu(
                expanded = expanded && enabled,
                options = options,
                labelProvider = labelProvider,
                itemTestTagPrefix = itemTestTagPrefix,
                onOptionSelected = { option ->
                    onOptionSelected(option)
                    expanded = false
                },
                onDismiss = { expanded = false }
            )
        }
    }
}

@Composable
private fun TuningControlHeader(
    title: String,
    helperText: String?,
    contentAlpha: Float
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
    )
    if (!helperText.isNullOrEmpty()) {
        Text(
            text = helperText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> androidx.compose.material3.ExposedDropdownMenuBoxScope.TuningDropdownItemsMenu(
    expanded: Boolean,
    options: List<T>,
    labelProvider: @Composable (T) -> String,
    itemTestTagPrefix: String?,
    onOptionSelected: (T) -> Unit,
    onDismiss: () -> Unit
) {
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        options.forEach { option ->
            val itemModifier = if (itemTestTagPrefix != null) {
                Modifier.testTag("${itemTestTagPrefix}_$option")
            } else {
                Modifier
            }
            DropdownMenuItem(
                text = {
                    Text(
                        text = labelProvider(option),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                onClick = { onOptionSelected(option) },
                modifier = itemModifier
            )
        }
    }
}

@Preview(name = "TuningWarningNotice - Light", showBackground = true)
@Preview(name = "TuningWarningNotice - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun TuningWarningNoticePreview() {
    ATrainingTrackerTheme {
        Surface {
            Box(modifier = Modifier.padding(16.dp)) {
                TuningWarningNotice()
            }
        }
    }
}

@Preview(name = "SubordinateTuningToggleItem - Light", showBackground = true)
@Preview(name = "SubordinateTuningToggleItem - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun SubordinateTuningToggleItemPreview() {
    ATrainingTrackerTheme {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                SubordinateTuningToggleItem(
                    title = stringResource(R.string.tuning_physiology_show_in_workout_summary),
                    isChecked = true,
                    onCheckedChange = {}
                )
                SubordinateTuningToggleItem(
                    title = stringResource(R.string.tuning_physiology_show_in_workout_summary),
                    isChecked = false,
                    onCheckedChange = {},
                    enabled = false
                )
            }
        }
    }
}
