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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseMapTestTags
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Streamlined modal bottom sheet toggling available technical track sources, Workout Detail
 * pause markers, and Full-Screen Workout map photo thumbnail markers
 * (`REQ-MAP-069.3`, `REQ-WKO-042.4`, `REQ-MAP-079.1`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutMapLayersSheet(
    optionalTrackTypes: List<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    onDismiss: () -> Unit,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    hasMappablePhotos: Boolean = false,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null
) {
    AppModalBottomSheet(
        title = stringResource(R.string.track_layers),
        icon = Icons.Default.Layers,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        scrollable = true,
        modifier = Modifier.testTag(FullScreenWorkoutMapTestTags.LAYERS_SHEET)
    ) {
        WorkoutMapLayersSheetBody(
            optionalTrackTypes = optionalTrackTypes,
            enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType,
            hasMappablePauses = hasMappablePauses,
            showPauses = showPauses,
            onTogglePauses = onTogglePauses,
            hasMappablePhotos = hasMappablePhotos,
            showPhotos = showPhotos,
            onTogglePhotos = onTogglePhotos
        )
    }
}

/**
 * Content column of [WorkoutMapLayersSheet], factored cleanly for both [AppModalBottomSheet] and
 * Light/Dark Compose preview inspection.
 */
@Composable
internal fun WorkoutMapLayersSheetBody(
    optionalTrackTypes: List<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    modifier: Modifier = Modifier,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    hasMappablePhotos: Boolean = false,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasMappablePhotos && onTogglePhotos != null) {
            WorkoutMapLayerToggleRow(
                label = stringResource(R.string.workout_map_layer_photos),
                checked = showPhotos,
                onToggle = onTogglePhotos,
                testTag = WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (hasMappablePauses && onTogglePauses != null) {
            WorkoutMapLayerToggleRow(
                label = stringResource(R.string.workout_map_layer_pauses),
                checked = showPauses,
                onToggle = onTogglePauses,
                testTag = WorkoutPauseMapTestTags.FULLSCREEN_LAYER_ROW
            ) {
                Icon(
                    imageVector = Icons.Default.PauseCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        optionalTrackTypes.forEach { trackType ->
            WorkoutMapLayerToggleRow(
                label = getTechnicalTrackTypeLabel(trackType),
                checked = trackType in enabledTrackTypes,
                onToggle = { onToggleTrackType(trackType) },
                testTag = FullScreenWorkoutMapTestTags.technicalTrackRow(trackType)
            ) {
                Surface(
                    modifier = Modifier.size(12.dp),
                    color = trackType.color,
                    shape = RoundedCornerShape(2.dp)
                ) {}
            }
        }
    }
}

@Composable
private fun WorkoutMapLayerToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    leadingContent: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        leadingContent()
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun getTechnicalTrackTypeLabel(type: TrackType): String = when (type) {
    TrackType.BEST -> stringResource(R.string.track_type_best)
    TrackType.GPS -> stringResource(R.string.track_type_gps)
    TrackType.FUSED -> stringResource(R.string.track_type_fused)
    TrackType.ATT_FUSED -> stringResource(R.string.track_type_att_fused)
}

@Preview(name = "Layers Sheet Light", showBackground = true)
@Preview(name = "Layers Sheet Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WorkoutMapLayersSheetBodyPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            WorkoutMapLayersSheetBody(
                optionalTrackTypes = listOf(TrackType.GPS, TrackType.FUSED, TrackType.ATT_FUSED),
                enabledTrackTypes = setOf(TrackType.BEST, TrackType.GPS),
                onToggleTrackType = {},
                hasMappablePauses = true,
                showPauses = true,
                onTogglePauses = {},
                hasMappablePhotos = true,
                showPhotos = true,
                onTogglePhotos = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
