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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

private const val LAP_EDIT_MIN_VALID_SPEED_MPS = 0.001
private const val DESCRIPTION_MAX_LINES = 4

@Suppress("LongParameterList")
@Composable
internal fun LapEditFormControls(
    currentLap: LapData,
    currentIndex: Int,
    totalLaps: Int,
    isRunningSport: Boolean,
    nameText: String,
    descriptionText: String,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onPreviousLap: () -> Unit,
    onNextLap: () -> Unit,
    onMoveBoundaryClick: (() -> Unit)?,
    onDeleteLapRequest: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val lapDisplayIndex = currentIndex + 1

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.edit_lap_title, lapDisplayIndex),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        LapEditActionButtonsRow(onCancel = onCancel, onSave = onSave)

        LapEditNavigationRow(
            currentIndex = currentIndex,
            totalLaps = totalLaps,
            onPreviousLap = onPreviousLap,
            onNextLap = onNextLap
        )

        LapEditBoundaryManagementButtons(
            totalLaps = totalLaps,
            onMoveBoundaryClick = onMoveBoundaryClick,
            onDeleteLapRequest = onDeleteLapRequest
        )
        LapEditMetricsCard(currentLap = currentLap, isRunningSport = isRunningSport)
        LapEditQuickTagsRow(nameText = nameText, onSelectTag = onNameChange)
        LapEditTextFields(
            lapDisplayIndex = lapDisplayIndex,
            nameText = nameText,
            descriptionText = descriptionText,
            onNameChange = onNameChange,
            onDescriptionChange = onDescriptionChange
        )
    }
}

@Composable
private fun LapEditBoundaryManagementButtons(
    totalLaps: Int,
    onMoveBoundaryClick: (() -> Unit)?,
    onDeleteLapRequest: (() -> Unit)?
) {
    if (totalLaps < 2) return
    if (onMoveBoundaryClick != null) {
        OutlinedButton(
            onClick = onMoveBoundaryClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                painter = safePainterResource(R.drawable.ic_lap_move_boundary),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.move_lap_boundary_action),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (onDeleteLapRequest != null) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onDeleteLapRequest,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            )
        ) {
            Icon(
                painter = safePainterResource(R.drawable.ic_delete),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.delete_lap_action),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LapEditActionButtonsRow(
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = stringResource(R.string.cancel),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Button(
            onClick = onSave,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = stringResource(R.string.save),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LapEditNavigationRow(
    currentIndex: Int,
    totalLaps: Int,
    onPreviousLap: () -> Unit,
    onNextLap: () -> Unit
) {
    val lapDisplayIndex = currentIndex + 1
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onPreviousLap,
            enabled = currentIndex > 0,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Icon(Icons.Default.ChevronLeft, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.previous_lap),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = "$lapDisplayIndex / $totalLaps",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )

        OutlinedButton(
            onClick = onNextLap,
            enabled = currentIndex < totalLaps - 1,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.next_lap),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun LapEditMetricsCard(
    currentLap: LapData,
    isRunningSport: Boolean
) {
    val formatters = LocalMetricFormatter.current
    val speedPaceFormatted = if (isRunningSport) {
        if (currentLap.speedAverageMps > LAP_EDIT_MIN_VALID_SPEED_MPS) {
            formatters.pace.format_with_units(1.0 / currentLap.speedAverageMps)
        } else {
            "--"
        }
    } else {
        formatters.speed.format_with_units(currentLap.speedAverageMps)
    }

    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            MetricItem(
                iconRes = R.drawable.ic_time_active,
                label = stringResource(R.string.time_active),
                value = formatters.time.format(currentLap.timeTotalS.toLong()),
                layout = MetricLayout.VERTICAL,
                iconSize = 22.dp,
                modifier = Modifier.weight(1f)
            )
            MetricItem(
                iconRes = R.drawable.ic_distance,
                label = stringResource(R.string.distance),
                value = formatters.distance.format_with_units(currentLap.distanceTotalM),
                layout = MetricLayout.VERTICAL,
                iconSize = 22.dp,
                modifier = Modifier.weight(1f)
            )
            MetricItem(
                iconRes = R.drawable.ic_speed,
                label = stringResource(if (isRunningSport) R.string.pace else R.string.speed),
                value = speedPaceFormatted,
                layout = MetricLayout.VERTICAL,
                iconSize = 22.dp,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LapEditQuickTagsRow(
    nameText: String,
    onSelectTag: (String) -> Unit
) {
    val quickTags = listOf(
        stringResource(R.string.quick_tag_warmup),
        stringResource(R.string.quick_tag_interval),
        stringResource(R.string.quick_tag_recovery),
        stringResource(R.string.quick_tag_hill_climb),
        stringResource(R.string.quick_tag_tempo),
        stringResource(R.string.quick_tag_sprint),
        stringResource(R.string.quick_tag_cooldown)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        quickTags.forEach { tag ->
            FilterChip(
                selected = nameText.trim() == tag,
                onClick = { onSelectTag(tag) },
                label = { Text(text = tag) }
            )
        }
    }
}

@Composable
private fun LapEditTextFields(
    lapDisplayIndex: Int,
    nameText: String,
    descriptionText: String,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit
) {
    OutlinedTextField(
        value = nameText,
        onValueChange = onNameChange,
        label = { Text(stringResource(R.string.lap_name_label)) },
        placeholder = { Text(stringResource(R.string.lap_placeholder_format, lapDisplayIndex)) },
        singleLine = true,
        trailingIcon = {
            if (nameText.isNotEmpty()) {
                IconButton(onClick = { onNameChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = stringResource(R.string.clear)
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedTextField(
        value = descriptionText,
        onValueChange = onDescriptionChange,
        label = { Text(stringResource(R.string.lap_description_label)) },
        minLines = 2,
        maxLines = DESCRIPTION_MAX_LINES,
        modifier = Modifier.fillMaxWidth()
    )
}
