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
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollableBox

/**
 * A reusable list of Workout Clusters with stable LazyColumn item keys (`REQ-UI-2815.2`).
 */
@Composable
fun WorkoutClustersList(
    clusters: List<WorkoutCluster>,
    viewModel: WorkoutClustersViewModel,
    onClusterClick: (WorkoutCluster) -> Unit,
    onDeleteRequest: (WorkoutCluster) -> Unit,
    onHitCountClick: (WorkoutCluster) -> Unit,
    scrollState: LazyListState,
    appBarOffsetPx: Int,
    headerHeightDp: Dp,
    density: Density,
    emptyMessage: String,
    onMergeRequest: (WorkoutCluster) -> Unit = {}
) {
    val currentAppBarOffsetDp = with(density) { appBarOffsetPx.toDp() }

    if (clusters.isEmpty()) {
        EmptyStatePlaceholder(
            modifier = Modifier.padding(top = headerHeightDp + currentAppBarOffsetDp + 32.dp),
            icon = Icons.Default.LocationOn,
            message = emptyMessage
        )
    } else {
        val topPadding = headerHeightDp + currentAppBarOffsetDp
        FastScrollableBox(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            topPadding = topPadding,
            bottomPadding = 80.dp
        ) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topPadding + 8.dp,
                    bottom = 80.dp,
                    start = 8.dp,
                    end = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = clusters,
                    key = { it.id }
                ) { cluster ->
                    ClusterItem(
                        cluster = cluster,
                        viewModel = viewModel,
                        onClick = { onClusterClick(cluster) },
                        onDeleteRequest = onDeleteRequest,
                        onHitCountClick = onHitCountClick,
                        onMergeRequest = onMergeRequest
                    )
                }
            }
        }
    }
}

/**
 * A list of workouts that are not associated with any cluster with stable item keys (`REQ-UI-2815.2`).
 */
@Composable
fun UnclusteredWorkoutsList(
    workouts: List<WorkoutData>,
    viewModel: WorkoutClustersViewModel,
    onWorkoutClick: (WorkoutData) -> Unit,
    scrollState: LazyListState,
    appBarOffsetPx: Int,
    headerHeightDp: Dp,
    density: Density,
    emptyMessage: String
) {
    val currentAppBarOffsetDp = with(density) { appBarOffsetPx.toDp() }

    if (workouts.isEmpty()) {
        EmptyStatePlaceholder(
            modifier = Modifier.padding(top = headerHeightDp + currentAppBarOffsetDp + 32.dp),
            icon = Icons.Default.History,
            message = emptyMessage
        )
    } else {
        val topPadding = headerHeightDp + currentAppBarOffsetDp
        FastScrollableBox(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            topPadding = topPadding,
            bottomPadding = 80.dp
        ) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topPadding + 8.dp,
                    bottom = 80.dp,
                    start = 8.dp,
                    end = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = workouts,
                    key = { it.id }
                ) { workout ->
                    UnclusteredWorkoutItem(
                        workout = workout,
                        viewModel = viewModel,
                        onClick = { onWorkoutClick(workout) }
                    )
                }
            }
        }
    }
}
