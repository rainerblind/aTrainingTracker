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

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Standardized removable filter chip displayed in horizontal active filter strips.
 *
 * Renders an [InputChip] with optional [leadingIcon], single-line non-wrapping body label,
 * and trailing close/remove icon ([Icons.Default.Close]). Clicking the chip invokes [onRemove].
 *
 * @param label Text label to display within the chip.
 * @param onRemove Callback invoked when the chip or its trailing close icon is tapped.
 * @param modifier Optional modifier for styling or layout.
 * @param leadingIcon Optional leading vector icon tinted with `onSecondaryContainer`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemovableFilterChip(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    InputChip(
        selected = true,
        onClick = onRemove,
        leadingIcon = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingIcon = {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.filter_remove_chip_desc, label),
                modifier = Modifier.size(16.dp)
            )
        },
        colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTrailingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        modifier = modifier
    )
}

@Preview(showBackground = true, name = "Removable Filter Chips - Light")
@Composable
private fun PreviewRemovableFilterChipLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemovableFilterChip(
                    label = "Cycling",
                    leadingIcon = Icons.AutoMirrored.Filled.DirectionsBike,
                    onRemove = {}
                )
                RemovableFilterChip(
                    label = "> 50 km",
                    onRemove = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Removable Filter Chips - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRemovableFilterChipDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemovableFilterChip(
                    label = "Cycling",
                    leadingIcon = Icons.AutoMirrored.Filled.DirectionsBike,
                    onRemove = {}
                )
                RemovableFilterChip(
                    label = "> 50 km",
                    onRemove = {}
                )
            }
        }
    }
}

