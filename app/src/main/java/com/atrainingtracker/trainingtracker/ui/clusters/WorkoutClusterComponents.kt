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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng

/**
 * Standard identity row for a Workout Cluster (Icon + Name).
 */
@Composable
fun WorkoutClusterIdentityRow(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    modifier: Modifier = Modifier
) {
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    val bSportType = sportMetadataById[cluster.probableSportId]?.bSportType ?: cluster.bSportType

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = painterResource(id = bSportType.iconResId),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = Color.Unspecified
        )
        Text(
            text = cluster.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Standard metadata block for a Workout Cluster (Distance, Sport, Equipment, HitCount, PR Best Time).
 */
@Composable
fun WorkoutClusterMetadataBlock(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    modifier: Modifier = Modifier,
    includeSpacer: Boolean = false,
    onHitCountClick: (() -> Unit)? = null
) {
    val distanceFormatter = remember { DistanceFormatter() }
    val timeFormatter = remember { TimeFormatter() }
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    val sportMetadata = sportMetadataById[cluster.probableSportId]
    val sportName = sportMetadata?.sportName.orEmpty()
    val linkedEquipment = sportMetadata?.linkedEquipment.orEmpty()
    val statsMap by viewModel.clusterStats.collectAsStateWithLifecycle()
    val stats = statsMap[cluster.id]
    val locationNamesByCluster by viewModel.clusterLocationNames.collectAsStateWithLifecycle()
    val (startLocationName, endLocationName) = locationNamesByCluster[cluster.id] ?: (null to null)

    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_distance,
                value = distanceFormatter.format_with_units(cluster.refDistance),
                isPrimary = false,
                valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
            )

            if (stats?.bestDurationSec != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.EmojiEvents,
                        contentDescription = stringResource(R.string.cluster_stats_best_time),
                        tint = TTColor.Gold,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = timeFormatter.format(stats.bestDurationSec),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        val locationBadgeText = when {
            startLocationName != null && endLocationName != null -> {
                if (startLocationName == endLocationName) {
                    stringResource(R.string.workout_start_and_destination, startLocationName)
                } else {
                    "$startLocationName → $endLocationName"
                }
            }
            startLocationName != null -> stringResource(R.string.cluster_start_location, startLocationName)
            endLocationName != null -> stringResource(R.string.workout_destination_location, endLocationName)
            else -> null
        }

        if (locationBadgeText != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = locationBadgeText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = sportName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (linkedEquipment.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cluster_equipment_mapping_format, linkedEquipment.joinToString(", ")),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (includeSpacer) {
            Spacer(modifier = Modifier.weight(1f))
        } else {
            Spacer(modifier = Modifier.height(4.dp))
        }

        val effectiveHitCount = maxOf(cluster.hitCount, stats?.workoutCount ?: 0)
        Text(
            text = pluralStringResource(R.plurals.cluster_recordings, effectiveHitCount, effectiveHitCount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = if (onHitCountClick != null) {
                Modifier.clickable { onHitCountClick() }
            } else {
                Modifier
            }
        )
    }
}

@Composable
fun ClusterItem(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    onClick: () -> Unit,
    onDeleteRequest: (WorkoutCluster) -> Unit,
    onHitCountClick: (WorkoutCluster) -> Unit,
    onMergeRequest: ((WorkoutCluster) -> Unit)? = null
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val thumbnailWidthDp = resolveClusterThumbnailWidthDp(screenWidthDp)

    Box {
        MappableListItem(
            onClick = onClick,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                showContextMenu = true
            }
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    WorkoutClusterIdentityRow(cluster = cluster, viewModel = viewModel)
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        WorkoutClusterMetadataBlock(
                            cluster = cluster,
                            viewModel = viewModel,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag(CLUSTER_METADATA_TEST_TAG),
                            includeSpacer = true,
                            onHitCountClick = { onHitCountClick(cluster) }
                        )

                        Spacer(modifier = Modifier.width(THUMBNAIL_SPACER_DP.dp))

                        val start = LatLng(cluster.startLat, cluster.startLng)
                        val end = LatLng(cluster.endLat, cluster.endLng)
                        val apex = LatLng(cluster.maxDispLat, cluster.maxDispLng)
                        val bounds = remember(
                            cluster.minLat,
                            cluster.maxLat,
                            cluster.minLng,
                            cluster.maxLng,
                            start,
                            end,
                            apex
                        ) {
                            resolveClusterMapBounds(
                                minLat = cluster.minLat,
                                maxLat = cluster.maxLat,
                                minLng = cluster.minLng,
                                maxLng = cluster.maxLng,
                                start = start,
                                end = end,
                                apex = apex
                            )
                        }
                        ClusterMapPreviewThumbnail(
                            widthDp = thumbnailWidthDp,
                            bounds = bounds,
                            previewPolylines = cluster.previewPaths,
                            authoritativePolyline = cluster.routePolyline,
                            start = start,
                            end = end,
                            apex = apex,
                            testTag = CLUSTER_THUMBNAIL_TEST_TAG,
                            onClick = onClick,
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showContextMenu = true
                            },
                            sportTypeId = cluster.probableSportId,
                            bSportType = cluster.bSportType
                        )
                    }
                }
            }
        }

        ClusterItemContextMenu(
            expanded = showContextMenu,
            onDismiss = { showContextMenu = false },
            onMergeRequest = onMergeRequest?.let { merge -> { merge(cluster) } },
            onDeleteRequest = { onDeleteRequest(cluster) },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }
}

@Composable
private fun ClusterItemContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onMergeRequest: (() -> Unit)?,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            if (onMergeRequest != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.cluster_menu_merge)) },
                    onClick = {
                        onDismiss()
                        onMergeRequest()
                    },
                    leadingIcon = { Icon(Icons.Default.CallMerge, contentDescription = null) }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = {
                    onDismiss()
                    onDeleteRequest()
                },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
            )
        }
    }
}

@Suppress("UnusedParameter")
@Composable
fun UnclusteredWorkoutItem(
    workout: WorkoutData,
    viewModel: WorkoutClustersViewModel,
    onClick: () -> Unit
) {
    val thumbnailWidthDp = resolveClusterThumbnailWidthDp(LocalConfiguration.current.screenWidthDp)
    Box {
        MappableListItem(onClick = onClick) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                UnclusteredWorkoutHeaderRow(workout = workout)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Bottom
                ) {
                    UnclusteredWorkoutMetadataColumn(
                        workout = workout,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(WORKOUT_METADATA_TEST_TAG)
                    )
                    Spacer(modifier = Modifier.width(THUMBNAIL_SPACER_DP.dp))
                    UnclusteredWorkoutThumbnail(
                        workout = workout,
                        thumbnailWidthDp = thumbnailWidthDp,
                        onClick = onClick
                    )
                }
            }
        }
    }
}

@Composable
private fun UnclusteredWorkoutHeaderRow(workout: WorkoutData) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = painterResource(id = workout.bSportType.iconResId),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = Color.Unspecified
        )
        Text(
            text = workout.workoutName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun UnclusteredWorkoutMetadataColumn(
    workout: WorkoutData,
    modifier: Modifier = Modifier
) {
    val distanceFormatter = remember { DistanceFormatter() }
    Column(modifier = modifier) {
        MetricItem(
            iconRes = R.drawable.ic_distance,
            value = distanceFormatter.format_with_units(workout.totalDistance),
            isPrimary = false,
            valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = workout.sportName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!workout.equipmentName.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.cluster_equipment_mapping_format, workout.equipmentName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = workout.formattedDate,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UnclusteredWorkoutThumbnail(
    workout: WorkoutData,
    thumbnailWidthDp: Int,
    onClick: () -> Unit
) {
    val start = workout.startLatLng
    val end = workout.endLatLng
    val apex = workout.maxDisplacementLatLng
    val bounds = remember(workout.minLat, workout.maxLat, workout.minLng, workout.maxLng, start, end, apex) {
        resolveClusterMapBounds(
            minLat = workout.minLat,
            maxLat = workout.maxLat,
            minLng = workout.minLng,
            maxLng = workout.maxLng,
            start = start,
            end = end,
            apex = apex
        )
    }
    val previewPolylines = remember(workout.mapPolyline) {
        if (workout.mapPolyline.isNotEmpty()) listOf(workout.mapPolyline) else emptyList()
    }
    ClusterMapPreviewThumbnail(
        widthDp = thumbnailWidthDp,
        bounds = bounds,
        previewPolylines = previewPolylines,
        authoritativePolyline = null,
        start = start,
        end = end,
        apex = apex,
        testTag = WORKOUT_THUMBNAIL_TEST_TAG,
        onClick = onClick,
        onLongClick = null,
        sportTypeId = workout.sportId,
        bSportType = workout.bSportType
    )
}

@Composable
private fun ClusterItemPreviewShell(darkTheme: Boolean) {
    ATrainingTrackerTheme(darkTheme = darkTheme) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MappableListItem(onClick = {}) {
                Column(modifier = Modifier.fillMaxWidth().padding(THUMBNAIL_CORNER_RADIUS_DP.dp)) {
                    ClusterPreviewHeaderRow()
                    Spacer(modifier = Modifier.height(8.dp))
                    ClusterPreviewBodyRow()
                }
            }
        }
    }
}

@Composable
private fun ClusterPreviewHeaderRow() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(THUMBNAIL_SPACER_DP.dp)
    ) {
        Icon(
            painter = painterResource(id = BSportType.BIKE.iconResId),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = Color.Unspecified
        )
        Text(
            text = "Isar Loop #12",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ClusterPreviewBodyRow() {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            MetricItem(
                iconRes = R.drawable.ic_distance,
                value = "42.5 km",
                isPrimary = false,
                valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
            )
            Text(
                text = "Road Bike",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "12 Recordings",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.width(THUMBNAIL_SPACER_DP.dp))
        ClusterMapPreviewThumbnail(
            widthDp = THUMBNAIL_WIDTH_DP,
            bounds = null,
            previewPolylines = emptyList(),
            authoritativePolyline = "sample",
            start = null,
            end = null,
            apex = null,
            testTag = CLUSTER_THUMBNAIL_TEST_TAG,
            onClick = {},
            onLongClick = null
        )
    }
}

@Preview(showBackground = true, widthDp = 411)
@Composable
private fun ClusterItemLightPreview() {
    ClusterItemPreviewShell(darkTheme = false)
}

@Preview(showBackground = true, widthDp = 411)
@Composable
private fun ClusterItemDarkPreview() {
    ClusterItemPreviewShell(darkTheme = true)
}
