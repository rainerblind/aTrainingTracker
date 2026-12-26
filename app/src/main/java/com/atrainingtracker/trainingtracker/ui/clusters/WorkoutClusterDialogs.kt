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

package com.atrainingtracker.trainingtracker.ui.clusters

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet

private const val SELECTION_LIST_MAX_HEIGHT_DP = 400
private const val EDIT_LIST_MAX_HEIGHT_DP = 280

/**
 * Standard selection item for a Workout Cluster (Used in dropdowns and dialogs).
 */
@Composable
fun WorkoutClusterSelectionItem(
    cluster: WorkoutCluster,
    score: Double,
    sportName: String,
    bSportType: BSportType,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = painterResource(id = bSportType.iconResId),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = Color.Unspecified
        )

        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = cluster.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!score.isNaN()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.cluster_score_brackets_format, score),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = sportName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = pluralStringResource(R.plurals.cluster_recordings, cluster.hitCount, cluster.hitCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * Standard dialog for selecting a Workout Cluster from a list of candidates.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutClusterSelectionDialog(
    title: String,
    candidates: List<Pair<WorkoutCluster, Double>>,
    onSelect: (WorkoutCluster) -> Unit,
    onDismiss: () -> Unit,
    sportNameResolver: (Long) -> String,
    bSportTypeResolver: (Long) -> BSportType,
    onCreateNew: (() -> Unit)? = null,
    onUnassign: (() -> Unit)? = null,
    isLoadingCandidates: Boolean = false
) {
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = title,
        icon = Icons.Default.LocationOn,
        actions = { AppDialogActions.CancelOnly(onCancel = onDismiss) }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            if (onUnassign != null) {
                ClusterActionCard(
                    icon = Icons.Default.Clear,
                    label = stringResource(R.string.cluster_naming__leave_unclustered),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                    onClick = { onUnassign(); onDismiss() }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            if (onCreateNew != null) {
                ClusterActionCard(
                    icon = Icons.Default.Add,
                    label = stringResource(R.string.cluster_naming__create_new),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    onClick = { onCreateNew(); onDismiss() }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            Text(
                text = stringResource(R.string.cluster_suggestions_title),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )
            if (isLoadingCandidates && candidates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                ClusterCandidatesLazyList(
                    candidates = candidates,
                    maxHeight = SELECTION_LIST_MAX_HEIGHT_DP.dp,
                    sportNameResolver = sportNameResolver,
                    bSportTypeResolver = bSportTypeResolver,
                    onSelect = { cluster -> onSelect(cluster); onDismiss() }
                )
            }
        }
    }
}

/**
 * Comprehensive bottom sheet for managing a workout's cluster assignment in Edit Workout
 * (`REQ-SET-059`, `REQ-UI-149`, `ATT-900`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditWorkoutClusterDialog(
    currentClusterId: Long,
    candidates: List<Pair<WorkoutCluster, Double>>,
    initialWorkoutName: String,
    onSelectCluster: (WorkoutCluster) -> Unit,
    onUnassignCluster: () -> Unit,
    onCreateNewCluster: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    sportNameResolver: (Long) -> String,
    bSportTypeResolver: (Long) -> BSportType
) {
    var isCreatingNew by remember { mutableStateOf(false) }
    var newClusterName by remember(initialWorkoutName) {
        mutableStateOf(WorkoutClusterEngine.stripHitCount(initialWorkoutName))
    }
    var newClusterHasCounter by remember { mutableStateOf(true) }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.cluster_naming__title),
        icon = Icons.Default.LocationOn,
        actions = { AppDialogActions.CancelOnly(onCancel = onDismiss) }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            UnassignClusterActionCard(
                isCurrentlyUnclustered = currentClusterId <= 0,
                onClick = { onUnassignCluster(); onDismiss() }
            )
            if (!isCreatingNew) {
                ClusterActionCard(
                    icon = Icons.Default.Add,
                    label = stringResource(R.string.cluster_naming__create_new),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    onClick = { isCreatingNew = true }
                )
            } else {
                CreateNewClusterFormCard(
                    newClusterName = newClusterName,
                    onNameChange = { newClusterName = it },
                    hasCounter = newClusterHasCounter,
                    onHasCounterChange = { newClusterHasCounter = it },
                    onCancel = { isCreatingNew = false },
                    onConfirm = {
                        if (newClusterName.isNotBlank()) {
                            onCreateNewCluster(newClusterName.trim(), newClusterHasCounter)
                            onDismiss()
                        }
                    }
                )
            }
            if (candidates.isNotEmpty()) {
                EditClusterSuggestionsSection(
                    candidates = candidates,
                    sportNameResolver = sportNameResolver,
                    bSportTypeResolver = bSportTypeResolver,
                    onSelectCluster = { cluster -> onSelectCluster(cluster); onDismiss() }
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun UnassignClusterActionCard(isCurrentlyUnclustered: Boolean, onClick: () -> Unit) {
    ClusterActionCard(
        icon = Icons.Default.Clear,
        label = stringResource(R.string.cluster_naming__leave_unclustered),
        containerColor = if (isCurrentlyUnclustered) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = if (isCurrentlyUnclustered) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        fontWeight = if (isCurrentlyUnclustered) FontWeight.Bold else FontWeight.Normal,
        onClick = onClick
    )
}

@Composable
private fun EditClusterSuggestionsSection(
    candidates: List<Pair<WorkoutCluster, Double>>,
    sportNameResolver: (Long) -> String,
    bSportTypeResolver: (Long) -> BSportType,
    onSelectCluster: (WorkoutCluster) -> Unit
) {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 4.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
    Text(
        text = stringResource(R.string.cluster_suggestions_title),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary
    )
    ClusterCandidatesLazyList(
        candidates = candidates,
        maxHeight = EDIT_LIST_MAX_HEIGHT_DP.dp,
        sportNameResolver = sportNameResolver,
        bSportTypeResolver = bSportTypeResolver,
        onSelect = onSelectCluster
    )
}

@Composable
private fun ClusterActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    fontWeight: FontWeight,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = fontWeight,
                color = contentColor
            )
        }
    }
}

@Composable
private fun CreateNewClusterFormCard(
    newClusterName: String,
    onNameChange: (String) -> Unit,
    hasCounter: Boolean,
    onHasCounterChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.cluster_naming__new_name_prompt),
                style = MaterialTheme.typography.labelMedium
            )
            OutlinedTextField(
                value = newClusterName,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.cluster_naming__new_route_name_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            CreateNewClusterCounterRow(hasCounter = hasCounter, onHasCounterChange = onHasCounterChange)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.Cancel)) }
                Button(onClick = onConfirm, enabled = newClusterName.isNotBlank()) { Text(stringResource(R.string.OK)) }
            }
        }
    }
}

@Composable
private fun CreateNewClusterCounterRow(hasCounter: Boolean, onHasCounterChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = stringResource(R.string.cluster_counter_enabled_label),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = stringResource(R.string.cluster_counter_enabled_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = hasCounter, onCheckedChange = onHasCounterChange)
    }
}

@Composable
private fun ClusterCandidatesLazyList(
    candidates: List<Pair<WorkoutCluster, Double>>,
    maxHeight: Dp,
    sportNameResolver: (Long) -> String,
    bSportTypeResolver: (Long) -> BSportType,
    onSelect: (WorkoutCluster) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
    ) {
        itemsIndexed(candidates, key = { _, pair -> pair.first.id }) { index, (cluster, score) ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(cluster) }
                    .padding(vertical = 8.dp)
            ) {
                WorkoutClusterSelectionItem(
                    cluster = cluster,
                    score = score,
                    sportName = sportNameResolver(cluster.probableSportId),
                    bSportType = bSportTypeResolver(cluster.probableSportId)
                )
            }

            if (index < candidates.size - 1) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }
    }
}
