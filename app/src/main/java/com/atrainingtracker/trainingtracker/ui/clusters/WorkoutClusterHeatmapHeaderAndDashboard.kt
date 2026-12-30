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

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.ui.common.rememberSportTypesList
import com.atrainingtracker.trainingtracker.ui.components.DropdownSelector
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val CHIP_CONTAINER_ALPHA = 0.08f
private const val CHIP_BORDER_ALPHA = 0.4f
private const val DASHBOARD_CARD_ALPHA = 0.5f
private const val ACTIONS_SPACER_EDIT_DP = 48
private const val ACTIONS_SPACER_SPLIT_DP = 120
private const val ACTIONS_SPACER_DEFAULT_DP = 80
private const val MIN_TREND_WORKOUTS = 2

@Composable
fun WorkoutClusterSummaryHeader(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    isEditing: Boolean,
    selectedMarkerType: ClusterMarkerType? = null,
    onSelectMarkerType: (ClusterMarkerType) -> Unit = {},
    onBack: () -> Unit,
    onRename: () -> Unit,
    onSplit: () -> Unit = {},
    onEditFingerprint: () -> Unit,
    onSaveFingerprint: () -> Unit,
    onDeleteRequest: () -> Unit,
    hasChanges: Boolean,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    if (!isEditing) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showContextMenu = true
                    }
                }
            ),
        color = if (isEditing) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isEditing) 2.dp else 0.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            ClusterSummaryHeaderBody(
                cluster = cluster,
                viewModel = viewModel,
                isEditing = isEditing,
                selectedMarkerType = selectedMarkerType,
                onSelectMarkerType = onSelectMarkerType,
                onBack = onBack
            )
            ClusterSummaryHeaderActions(
                isEditing = isEditing,
                hasChanges = hasChanges,
                canSplit = cluster.hitCount >= MIN_TREND_WORKOUTS,
                onSaveFingerprint = onSaveFingerprint,
                onSplit = onSplit,
                onEditFingerprint = onEditFingerprint,
                onRename = onRename,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp)
            )
            ClusterSummaryContextMenu(
                expanded = showContextMenu,
                canSplit = cluster.hitCount >= MIN_TREND_WORKOUTS,
                onDismiss = { showContextMenu = false },
                onSplit = { showContextMenu = false; onSplit() },
                onDeleteRequest = { showContextMenu = false; onDeleteRequest() }
            )
        }
    }
}

@Composable
private fun ClusterSummaryHeaderBody(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    isEditing: Boolean,
    selectedMarkerType: ClusterMarkerType?,
    onSelectMarkerType: (ClusterMarkerType) -> Unit,
    onBack: () -> Unit
) {
    val apexLabel = if (cluster.isPointToPoint) {
        stringResource(R.string.route_apex)
    } else {
        stringResource(R.string.max_line_distance)
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isEditing) {
                IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                }
            }
            WorkoutClusterIdentityRow(
                cluster = cluster,
                viewModel = viewModel,
                modifier = Modifier.weight(1f)
            )
            val actionsWidth = when {
                isEditing -> ACTIONS_SPACER_EDIT_DP.dp
                cluster.hitCount >= MIN_TREND_WORKOUTS -> ACTIONS_SPACER_SPLIT_DP.dp
                else -> ACTIONS_SPACER_DEFAULT_DP.dp
            }
            Spacer(modifier = Modifier.width(actionsWidth))
        }
        if (!isEditing) {
            WorkoutClusterMetadataRow(cluster = cluster, viewModel = viewModel)
        } else {
            FingerprintMarkerFilterRow(
                apexLabel = apexLabel,
                selectedMarkerType = selectedMarkerType,
                onSelectMarkerType = onSelectMarkerType
            )
        }
    }
}

@Composable
private fun ClusterSummaryContextMenu(
    expanded: Boolean,
    canSplit: Boolean,
    onDismiss: () -> Unit,
    onSplit: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        if (canSplit) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.cluster_split_dialog_title)) },
                onClick = onSplit,
                leadingIcon = { Icon(Icons.Default.CallSplit, contentDescription = null) }
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.delete)) },
            onClick = onDeleteRequest,
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
        )
    }
}

@Composable
private fun FingerprintMarkerFilterRow(
    apexLabel: String,
    selectedMarkerType: ClusterMarkerType?,
    onSelectMarkerType: (ClusterMarkerType) -> Unit
) {
    val options = listOf(
        Triple(
            ClusterMarkerType.START,
            stringResource(R.string.start),
            R.drawable.control_start to TTColor.StartPoint
        ),
        Triple(ClusterMarkerType.END, stringResource(R.string.end), R.drawable.control_stop to TTColor.EndPoint),
        Triple(ClusterMarkerType.DISTANCE, apexLabel, R.drawable.ic_distance to TTColor.ApexPoint),
        Triple(
            ClusterMarkerType.ALTITUDE_MIN,
            stringResource(R.string.marker_min_altitude),
            R.drawable.ic_altitude_min to TTColor.MinAltitude
        ),
        Triple(
            ClusterMarkerType.ALTITUDE_MAX,
            stringResource(R.string.marker_max_altitude),
            R.drawable.ic_altitude_max to TTColor.MaxAltitude
        )
    )
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (type, label, iconColor) ->
            FingerprintMarkerChip(
                label = label,
                iconRes = iconColor.first,
                color = iconColor.second,
                isSelected = selectedMarkerType == type,
                onClick = { onSelectMarkerType(type) }
            )
        }
    }
}

@Composable
private fun FingerprintMarkerChip(
    label: String,
    iconRes: Int,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = isSelected,
        onClick = onClick,
        leadingIcon = {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (isSelected) Color.White else color
            )
        },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = color,
            selectedLabelColor = Color.White,
            containerColor = color.copy(alpha = CHIP_CONTAINER_ALPHA),
            labelColor = MaterialTheme.colorScheme.onSurface
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = isSelected,
            borderColor = color.copy(alpha = CHIP_BORDER_ALPHA),
            selectedBorderColor = color
        )
    )
}

@Composable
private fun ClusterSummaryHeaderActions(
    isEditing: Boolean,
    hasChanges: Boolean,
    canSplit: Boolean,
    onSaveFingerprint: () -> Unit,
    onSplit: () -> Unit,
    onEditFingerprint: () -> Unit,
    onRename: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (isEditing) {
            IconButton(onClick = onSaveFingerprint, enabled = hasChanges) {
                Icon(
                    Icons.Default.Save,
                    contentDescription = stringResource(R.string.cluster_save_fingerprint_content_desc),
                    tint = if (hasChanges) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        } else {
            if (canSplit) {
                IconButton(onClick = onSplit) {
                    Icon(
                        imageVector = Icons.Default.CallSplit,
                        contentDescription = stringResource(R.string.cluster_split_action),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onEditFingerprint) {
                Icon(
                    imageVector = Icons.Default.EditLocationAlt,
                    contentDescription = stringResource(R.string.cluster_edit_fingerprint_content_desc),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onRename) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.edit_workout_name),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Compact base metadata row for Workout Cluster (REQ-SET-068).
 */
@Composable
fun WorkoutClusterMetadataRow(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    modifier: Modifier = Modifier
) {
    val distanceFormatter = remember { DistanceFormatter() }
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    val sportMetadata = sportMetadataById[cluster.probableSportId]
    val sportName = sportMetadata?.sportName.orEmpty()
    val linkedEquipment = sportMetadata?.linkedEquipment.orEmpty()

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MetricItem(
            iconRes = R.drawable.ic_distance,
            value = distanceFormatter.format_with_units(cluster.refDistance),
            isPrimary = false,
            valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        )

        Text(
            text = sportName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (linkedEquipment.isNotEmpty()) {
            Text(
                text = "•  ${linkedEquipment.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Split-pane analytics dashboard with bottom detail tabs for Workout Cluster (REQ-SET-068 / REQ-SET-078).
 */
@Composable
fun WorkoutClusterDetailDashboard(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    onHitCountClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    val bSportType = sportMetadataById[cluster.probableSportId]?.bSportType ?: cluster.bSportType
    val statsMap by viewModel.clusterStats.collectAsStateWithLifecycle()
    val stats = statsMap[cluster.id] ?: WorkoutClusterStats.EMPTY
    val clusterWorkouts by viewModel.clusterWorkouts.collectAsStateWithLifecycle()

    val validTrendWorkoutsCount = remember(clusterWorkouts) {
        clusterWorkouts.count { it.activeTimeSec > 0 && it.avgSpeedMps > 0.0 }
    }

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (validTrendWorkoutsCount >= MIN_TREND_WORKOUTS) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTabIndex == 0,
                    onClick = { selectedTabIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text(
                        text = stringResource(R.string.cluster_tab_statistics),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                SegmentedButton(
                    selected = selectedTabIndex == 1,
                    onClick = { selectedTabIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text(
                        text = stringResource(R.string.cluster_trend_title),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        if (selectedTabIndex == 0 || validTrendWorkoutsCount < MIN_TREND_WORKOUTS) {
            ClusterStatisticsCards(
                cluster = cluster,
                stats = stats,
                bSportType = bSportType,
                onHitCountClick = onHitCountClick
            )
        } else {
            WorkoutClusterTrendChartCard(
                workouts = clusterWorkouts,
                sportType = bSportType,
                onSelectWorkout = { workoutId -> viewModel.selectWorkoutForPeek(workoutId) }
            )
        }
    }
}

@Composable
private fun ClusterStatisticsCards(
    cluster: WorkoutCluster,
    stats: WorkoutClusterStats,
    bSportType: BSportType,
    onHitCountClick: () -> Unit
) {
    val cardColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = DASHBOARD_CARD_ALPHA)
    ClusterPerformanceStatCard(stats = stats, bSportType = bSportType, cardColor = cardColor)
    ClusterVolumeStatCard(stats = stats, cardColor = cardColor)
    ClusterRecencyStatCard(cluster = cluster, stats = stats, cardColor = cardColor, onHitCountClick = onHitCountClick)
}

@Composable
private fun ClusterPerformanceStatCard(
    stats: WorkoutClusterStats,
    bSportType: BSportType,
    cardColor: Color
) {
    val timeFormatter = remember { TimeFormatter() }
    val speedFormatter = remember { SpeedFormatter() }
    val paceFormatter = remember { PaceFormatter() }
    val isRun = bSportType == BSportType.RUN
    val velocityStr = if (stats.avgSpeedMps > 0.0) {
        if (isRun) paceFormatter.format_with_units(1.0 / stats.avgSpeedMps)
        else speedFormatter.format_with_units(stats.avgSpeedMps)
    } else {
        "--"
    }
    Surface(shape = RoundedCornerShape(10.dp), color = cardColor, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BestTimeStatColumn(value = stats.bestDurationSec?.let { timeFormatter.format(it) } ?: "--:--:--")
            VolumeStatColumn(
                label = "Ø " + stringResource(R.string.cluster_stats_avg_time),
                value = if (stats.avgDurationSec > 0) timeFormatter.format(stats.avgDurationSec) else "--:--:--",
                alignment = Alignment.CenterHorizontally,
                valueStyle = MaterialTheme.typography.titleMedium
            )
            VolumeStatColumn(
                label = "Ø " + stringResource(
                    if (isRun) R.string.cluster_stats_avg_pace else R.string.cluster_stats_avg_speed
                ),
                value = velocityStr,
                alignment = Alignment.End,
                valueStyle = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun BestTimeStatColumn(value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                Icons.Filled.EmojiEvents,
                contentDescription = null,
                tint = TTColor.Gold,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.cluster_stats_best_time),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ClusterVolumeStatCard(stats: WorkoutClusterStats, cardColor: Color) {
    val distanceFormatter = remember { DistanceFormatter() }
    val timeFormatter = remember { TimeFormatter() }
    val altitudeFormatter = remember { AltitudeFormatter() }
    Surface(shape = RoundedCornerShape(10.dp), color = cardColor, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VolumeStatColumn(
                label = "Σ " + stringResource(R.string.cluster_stats_total_distance),
                value = distanceFormatter.format_with_units(stats.totalDistanceMeters),
                alignment = Alignment.Start
            )
            VolumeStatColumn(
                label = "Σ " + stringResource(R.string.cluster_stats_total_elevation),
                value = altitudeFormatter.format_with_units(stats.totalAscentMeters),
                alignment = Alignment.CenterHorizontally
            )
            VolumeStatColumn(
                label = "Σ " + stringResource(R.string.cluster_stats_total_time),
                value = timeFormatter.format_with_units(stats.totalActiveTimeSec),
                alignment = Alignment.End
            )
        }
    }
}

@Composable
private fun ClusterRecencyStatCard(
    cluster: WorkoutCluster,
    stats: WorkoutClusterStats,
    cardColor: Color,
    onHitCountClick: () -> Unit
) {
    val context = LocalContext.current
    val lastActivityStr = remember(stats.lastHitTimestampS) {
        WorkoutClusterRecencyFormatter.formatRelativeRecency(context, stats.lastHitTimestampS)
    }
    Surface(shape = RoundedCornerShape(10.dp), color = cardColor, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onHitCountClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                elevation = null
            ) {
                Text(
                    text = pluralStringResource(R.plurals.cluster_recordings, cluster.hitCount, cluster.hitCount),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (lastActivityStr.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.cluster_stats_last_activity),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = lastActivityStr,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun VolumeStatColumn(
    label: String,
    value: String,
    alignment: Alignment.Horizontal,
    valueStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium
) {
    Column(horizontalAlignment = alignment) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = valueStyle,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditWorkoutClusterIdentityDialog(
    cluster: WorkoutCluster,
    onConfirm: (String, Long, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(cluster.id) { mutableStateOf(cluster.name) }
    var hasCounter by remember(cluster.id) { mutableStateOf(cluster.hasCounter) }

    val sportTypesList = rememberSportTypesList()
    val sportNames = remember(sportTypesList) { sportTypesList.map { it.name } }

    val resolveSport = {
        sportTypesList.find { it.id == cluster.probableSportId }?.name ?: sportNames.firstOrNull().orEmpty()
    }
    var selectedSportName by remember(cluster.id) { mutableStateOf(resolveSport()) }
    var hasUserSelectedSport by remember(cluster.id) { mutableStateOf(false) }
    LaunchedEffect(cluster.id, cluster.probableSportId, sportTypesList) {
        if (sportTypesList.isNotEmpty() && (!hasUserSelectedSport || selectedSportName !in sportNames)) {
            selectedSportName = resolveSport()
        }
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.edit_workout_name),
        icon = Icons.Default.Place,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val trimmedName = name.trim()
                    if (trimmedName.isNotEmpty()) {
                        val sportId = sportTypesList
                            .find { it.name == selectedSportName }?.id ?: cluster.probableSportId
                        onConfirm(trimmedName, sportId, hasCounter)
                    }
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = name.isNotBlank()
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ClusterIdentityNameAndSportFields(
                name = name,
                onNameChange = { name = it },
                sportNames = sportNames,
                selectedSportName = selectedSportName,
                onSportSelected = {
                    hasUserSelectedSport = true
                    selectedSportName = it
                }
            )
            ClusterIdentityCounterToggleRow(hasCounter = hasCounter, onHasCounterChange = { hasCounter = it })
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ClusterIdentityNameAndSportFields(
    name: String,
    onNameChange: (String) -> Unit,
    sportNames: List<String>,
    selectedSportName: String,
    onSportSelected: (String) -> Unit
) {
    OutlinedTextField(
        value = name,
        onValueChange = onNameChange,
        label = { Text(stringResource(R.string.name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    DropdownSelector(
        label = stringResource(R.string.Sport),
        options = sportNames,
        selectedOption = selectedSportName,
        onOptionSelected = onSportSelected,
        modifier = Modifier.fillMaxWidth(),
        stayOpenOn = emptySet()
    )
}

@Composable
private fun ClusterIdentityCounterToggleRow(hasCounter: Boolean, onHasCounterChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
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
