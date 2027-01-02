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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseCalloutCard
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseMapTestTags
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDropdownSourceBlock
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.google.android.gms.maps.model.LatLng

internal fun findSplitIndex(activeScrubPath: List<PathPoint>?, scrubDist: Double): Int? =
    activeScrubPath?.indexOfFirst { it.distance >= scrubDist }?.takeIf { it >= 0 }

internal fun buildWorkoutMapClickHandler(
    canInteractWithMap: Boolean,
    pauseState: PauseLayerUiState,
    openFullscreenMap: () -> Unit
): ((LatLng) -> Unit)? {
    if (!canInteractWithMap) return null
    return { _ ->
        if (pauseState.selectedPause != null) {
            pauseState.onSelectPause(null)
        } else {
            openFullscreenMap()
        }
    }
}

@Composable
internal fun BoxScope.WorkoutMapPauseOverlay(
    pauseState: PauseLayerUiState,
    initialAutoShareSnapshot: Boolean,
    alignment: Alignment
) {
    val activePause = pauseState.selectedPause
    if (activePause != null && pauseState.showPausesLayer && !initialAutoShareSnapshot) {
        WorkoutPauseCalloutCard(
            pause = activePause,
            onDismiss = { pauseState.onSelectPause(null) },
            modifier = Modifier.align(alignment).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

internal fun filterInlineWorkoutMapMarkers(markers: List<LocationMarker>): List<LocationMarker> =
    markers.filterNot { it.isPhotoPin }

internal fun MapContentScope.renderWorkoutTrackMapContent(
    tracks: List<MapTrack>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    uiState: TrackOnMapUiState,
    pauseState: PauseLayerUiState
) {
    tracks(tracks)
    contextualPaths(segments)
    contextualPaths(routes)
    // Inline Workout Detail map stays clean of photo markers (REQ-MAP-079.1 / ATT-9905).
    val inlineMarkers = filterInlineWorkoutMapMarkers(markers)
    if (uiState.lapSegment.isNotEmpty()) {
        val lapMarkers = buildList {
            uiState.lapSegment.firstOrNull()?.let { startPoint ->
                add(
                    LocationMarker(
                        position = startPoint,
                        iconResId = R.drawable.control_start,
                        title = uiState.lapStartMarkerTitle
                    )
                )
            }
            uiState.lapSegment.lastOrNull()?.let { endPoint ->
                add(
                    LocationMarker(
                        position = endPoint,
                        iconResId = R.drawable.control_stop,
                        title = uiState.lapEndMarkerTitle
                    )
                )
            }
        }
        markers(inlineMarkers + lapMarkers)
        lapHighlight(uiState.lapSegment)
    } else {
        markers(inlineMarkers)
    }
    if (pauseState.showPausesLayer && pauseState.hasMappablePauses) {
        workoutPauses(
            pauses = pauseState.mappablePauses,
            selectedPauseId = pauseState.selectedPause?.id,
            onPauseClick = { clicked ->
                val next = if (pauseState.selectedPause?.id == clicked.id) null else clicked
                pauseState.onSelectPause(next)
            }
        )
    }
}

@Composable
internal fun WorkoutMapTopEndActions(
    canInteractWithMap: Boolean,
    initialAutoShareSnapshot: Boolean,
    showTechnicalTracks: Boolean,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    pauseState: PauseLayerUiState,
    openFullscreenMap: () -> Unit,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    if (canInteractWithMap) {
        WorkoutMapExpandButton(onClick = openFullscreenMap)
    }
    if ((showTechnicalTracks || pauseState.hasMappablePauses) && !initialAutoShareSnapshot) {
        TrackLayersMenuButton(
            availableTrackTypes = availableTrackTypes,
            enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType,
            showTechnicalTracks = showTechnicalTracks,
            hasMappablePauses = pauseState.hasMappablePauses,
            showPauses = pauseState.showPausesLayer,
            onTogglePauses = pauseState.onTogglePausesLayer,
            selectedRenderTheme = selectedRenderTheme,
            onSelectRenderTheme = onSelectRenderTheme
        )
    }
}

/**
 * Subtle floating circular button on the embedded Workout Details map launching full-screen workout map mode
 * (`REQ-MAP-069.1`).
 */
@Composable
internal fun WorkoutMapExpandButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(44.dp)
            .testTag(TrackOnMapTestTags.EXPAND_FULLSCREEN_BUTTON),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = 6.dp,
        tonalElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.OpenInFull,
                contentDescription = stringResource(R.string.workout_map_open_fullscreen),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Floating circular Layers action button and [DropdownMenu] toggling technical [TrackType]
 * overlays (`REQ-MAP-012`, `REQ-UI-500.5`, `REQ-REV-016.2`).
 */
@Composable
internal fun TrackLayersMenuButton(
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    modifier: Modifier = Modifier,
    showTechnicalTracks: Boolean = true,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    selectedRenderTheme: OfflineMapRenderTheme? = null,
    onSelectRenderTheme: ((OfflineMapRenderTheme) -> Unit)? = null
) {
    var showTrackMenu by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        val hasActiveHighlight = (showTechnicalTracks && enabledTrackTypes.size > 1) ||
            (hasMappablePauses && !showPauses)
        TrackLayersTriggerSurface(
            hasActiveHighlight = hasActiveHighlight,
            onClick = { showTrackMenu = true }
        )

        DropdownMenu(
            expanded = showTrackMenu,
            onDismissRequest = { showTrackMenu = false },
            modifier = Modifier.testTag(TrackOnMapTestTags.LAYERS_MENU)
        ) {
            OfflineMapDropdownSourceBlock(
                onDismissMenu = { showTrackMenu = false },
                showManageShortcut = true,
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
            )
            if (hasMappablePauses && onTogglePauses != null) {
                HorizontalDivider()
                PauseLayerDropdownItem(
                    showPauses = showPauses,
                    onTogglePauses = onTogglePauses
                )
            }
            if (showTechnicalTracks) {
                HorizontalDivider()
                TechnicalTrackDropdownItems(
                    availableTrackTypes = availableTrackTypes,
                    enabledTrackTypes = enabledTrackTypes,
                    onToggleTrackType = onToggleTrackType
                )
            }
        }
    }
}

@Composable
private fun TrackLayersTriggerSurface(
    hasActiveHighlight: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .testTag(TrackOnMapTestTags.LAYERS_BUTTON),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = 6.dp,
        tonalElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = stringResource(R.string.track_layers),
                modifier = Modifier.size(22.dp),
                tint = if (hasActiveHighlight) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)
                }
            )
        }
    }
}

@Composable
private fun PauseLayerDropdownItem(
    showPauses: Boolean,
    onTogglePauses: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier.testTag(WorkoutPauseMapTestTags.INLINE_LAYER_ITEM),
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Checkbox(checked = showPauses, onCheckedChange = null)
                Icon(
                    imageVector = Icons.Default.PauseCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.workout_map_layer_pauses),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        onClick = onTogglePauses
    )
}

@Composable
private fun TechnicalTrackDropdownItems(
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit
) {
    TrackType.entries.forEach { type ->
        val isAvailable = type in availableTrackTypes
        DropdownMenuItem(
            enabled = isAvailable,
            modifier = Modifier.testTag(TrackOnMapTestTags.layerMenuItem(type)),
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.alpha(if (isAvailable) TTAlpha.High else TTAlpha.Disabled)
                ) {
                    Checkbox(
                        checked = enabledTrackTypes.contains(type),
                        onCheckedChange = null,
                        enabled = isAvailable
                    )
                    Surface(
                        modifier = Modifier.size(12.dp),
                        color = type.color,
                        shape = RoundedCornerShape(2.dp)
                    ) {}
                    Text(
                        text = getTrackTypeName(type),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            onClick = { onToggleTrackType(type) }
        )
    }
}

@Composable
private fun getTrackTypeName(type: TrackType): String = when (type) {
    TrackType.BEST -> stringResource(R.string.track_type_best)
    TrackType.GPS -> stringResource(R.string.track_type_gps)
    TrackType.FUSED -> stringResource(R.string.track_type_fused)
    TrackType.ATT_FUSED -> stringResource(R.string.track_type_att_fused)
}
