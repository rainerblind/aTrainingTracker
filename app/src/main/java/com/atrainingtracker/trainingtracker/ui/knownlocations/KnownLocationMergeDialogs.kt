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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsGeometryMath
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

/**
 * Bottom sheet dialog to select a target location for merge (REQ-SET-095.2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnownLocationMergeSelectionDialog(
    source: KnownLocationItem,
    candidates: List<Pair<KnownLocationItem, Double>>,
    onSelectTarget: (KnownLocationItem) -> Unit,
    onDismiss: () -> Unit,
    isLoadingCandidates: Boolean = false
) {
    // source is preserved in signature for caller traceability & filtering context.
    val visibleCandidates = remember(source.id, candidates) {
        candidates.filter { it.first.id != source.id }
    }
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.known_locations_merge_select_target_title),
        icon = Icons.AutoMirrored.Filled.CallMerge,
        actions = { AppDialogActions.CancelOnly(onCancel = onDismiss) }
    ) {
        MergeCandidatesContent(visibleCandidates, isLoadingCandidates, onSelectTarget, onDismiss)
    }
}

@Composable
private fun MergeCandidatesContent(
    visibleCandidates: List<Pair<KnownLocationItem, Double>>,
    isLoadingCandidates: Boolean,
    onSelectTarget: (KnownLocationItem) -> Unit,
    onDismiss: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        when {
            isLoadingCandidates -> Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
                    .testTag("location_merge_candidates_loading"),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
            visibleCandidates.isEmpty() -> Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.known_locations_merge_no_candidates),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> {
                val distanceFormatter = remember { DistanceFormatter() }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)
                        .testTag("location_merge_candidates_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = visibleCandidates, key = { it.first.id }) { (candidate, distanceMeters) ->
                        MergeCandidateRow(
                            candidate = candidate,
                            distanceText = distanceFormatter.format_with_units(distanceMeters),
                            onClick = {
                                onSelectTarget(candidate)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MergeCandidateRow(
    candidate: KnownLocationItem,
    distanceText: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("location_merge_candidate_${candidate.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = candidate.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (candidate.isHome) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = stringResource(R.string.known_locations_home_base),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.known_locations_merge_distance_away,
                        distanceText
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
            )
        }
    }
}

/**
 * Confirmation dialog for merging two known locations (REQ-SET-095.3).
 */
@Composable
fun KnownLocationMergeConfirmationDialog(
    source: KnownLocationItem,
    target: KnownLocationItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val geofence = remember(source, target) {
        KnownLocationsGeometryMath.calculateMergedGeofence(source, target)
    }
    val distanceFormatter = remember { DistanceFormatter() }
    val formattedRadius = distanceFormatter.format_with_units(geofence.radius.toDouble())

    val message = stringResource(
        R.string.known_locations_merge_dialog_message,
        source.name,
        target.name,
        formattedRadius
    )
    val fullMessage = if (geofence.isPinned) {
        message + "\n\n" + stringResource(R.string.known_locations_merge_pinned_notice, target.name)
    } else {
        message
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(stringResource(R.string.known_locations_merge_dialog_title))
        },
        text = {
            Text(fullMessage)
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                modifier = Modifier.testTag("location_merge_confirm_button")
            ) {
                Text(stringResource(R.string.known_locations_merge_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("location_merge_cancel_button")
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
