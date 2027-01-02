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

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.PowerOutlierBanner
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticBottomSheet
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticTestTags
import com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheet
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun WorkoutDetailTopChrome(
    context: Context,
    workoutData: WorkoutData,
    visibleTabs: List<WorkoutDetailTabConfig>,
    currentPageIndex: Int,
    activeTabId: String,
    isLandscape: Boolean,
    connection: CollapsingAppBarNestedScrollConnection,
    headerHeightPx: Int,
    totalTopChromeHeightPx: Int,
    onHeaderHeightMeasured: (Int) -> Unit,
    onTotalTopChromeHeightMeasured: (Int) -> Unit,
    onClusterClick: ((Long) -> Unit)?,
    onEditWorkout: ((Long) -> Unit)?,
    onShareWorkout: () -> Unit,
    onOpenTabsConfig: () -> Unit,
    onOpenTabsConfigForTab: ((activeTabId: String) -> Unit)?,
    onChangeCluster: (() -> Unit)?,
    headerActions: @Composable RowScope.() -> Unit,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    onExcludedFromPrsChange: ((Boolean) -> Unit)?,
    onDismissSoftPowerAnomaly: (() -> Unit)?,
    onSelectTab: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f)
            .offset { IntOffset(0, connection.appBarOffset) }
            .background(MaterialTheme.colorScheme.surface)
            .onGloballyPositioned { coordinates ->
                val measured = coordinates.size.height
                if (measured != totalTopChromeHeightPx) {
                    onTotalTopChromeHeightMeasured(measured)
                    val maxCollapse = if (isLandscape) measured else headerHeightPx
                    if (maxCollapse > 0) connection.appBarMaxHeight = maxCollapse
                }
            }
    ) {
        WorkoutDetailHeaderBar(
            context = context,
            workoutData = workoutData,
            activeTabId = activeTabId,
            isLandscape = isLandscape,
            connection = connection,
            headerHeightPx = headerHeightPx,
            totalTopChromeHeightPx = totalTopChromeHeightPx,
            onHeaderHeightMeasured = onHeaderHeightMeasured,
            onClusterClick = onClusterClick,
            onEditWorkout = onEditWorkout,
            onShareWorkout = onShareWorkout,
            onOpenTabsConfig = onOpenTabsConfig,
            onOpenTabsConfigForTab = onOpenTabsConfigForTab,
            onChangeCluster = onChangeCluster,
            headerActions = headerActions
        )
        WorkoutDetailBanners(
            context = context,
            workoutData = workoutData,
            workoutMmpSnapshot = workoutMmpSnapshot,
            onExcludedFromPrsChange = onExcludedFromPrsChange,
            onDismissSoftPowerAnomaly = onDismissSoftPowerAnomaly
        )
        WorkoutDetailTabBar(
            visibleTabs = visibleTabs,
            currentPageIndex = currentPageIndex,
            onSelectTab = onSelectTab
        )
    }
}

@Composable
private fun WorkoutDetailHeaderBar(
    context: Context,
    workoutData: WorkoutData,
    activeTabId: String,
    isLandscape: Boolean,
    connection: CollapsingAppBarNestedScrollConnection,
    headerHeightPx: Int,
    totalTopChromeHeightPx: Int,
    onHeaderHeightMeasured: (Int) -> Unit,
    onClusterClick: ((Long) -> Unit)?,
    onEditWorkout: ((Long) -> Unit)?,
    onShareWorkout: () -> Unit,
    onOpenTabsConfig: () -> Unit,
    onOpenTabsConfigForTab: ((activeTabId: String) -> Unit)?,
    onChangeCluster: (() -> Unit)?,
    headerActions: @Composable RowScope.() -> Unit
) {
    WorkoutHeader(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                val measured = coordinates.size.height
                if (measured != headerHeightPx) {
                    onHeaderHeightMeasured(measured)
                    val maxCollapse = if (isLandscape) totalTopChromeHeightPx else measured
                    if (maxCollapse > 0) connection.appBarMaxHeight = maxCollapse
                }
            },
        data = workoutData.headerData,
        menuEnabled = false,
        canDelete = false,
        onClicked = null,
        onExport = {},
        onSaveAsRoute = {},
        onDeleteRequest = {},
        onClusterClick = onClusterClick,
        onEditWorkout = onEditWorkout?.let { edit -> { edit(workoutData.id) } },
        onShareWorkout = onShareWorkout,
        onOpenTabsConfig = { onOpenTabsConfigForTab?.invoke(activeTabId) ?: onOpenTabsConfig() },
        onChangeCluster = onChangeCluster,
        onSyncHealthConnect = if (HealthConnectManager.isAvailable(context)) {
            { HealthConnectManager.syncWorkoutAsync(context, workoutData, force = true) }
        } else {
            null
        },
        actions = headerActions
    )
}

@Composable
private fun WorkoutDetailBanners(
    context: Context,
    workoutData: WorkoutData,
    workoutMmpSnapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    onExcludedFromPrsChange: ((Boolean) -> Unit)?,
    onDismissSoftPowerAnomaly: (() -> Unit)?
) {
    val recordingErrors = workoutData.recordingErrors
    if (!recordingErrors.isNullOrBlank()) {
        WorkoutDetailDiagnosticBanner(
            context = context,
            workoutData = workoutData,
            recordingErrorsJson = recordingErrors
        )
    }
    if (workoutData.polarSyncPending) {
        val repo = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
        PolarPendingRetrySyncSection(
            workoutId = workoutData.id,
            polarExerciseId = workoutData.polarExerciseId,
            polarDeviceId = workoutData.polarDeviceId,
            onDismiss = { repo.dismissPolarSyncPending(workoutData.id) }
        )
    }
    PowerOutlierBanner(
        isExcludedFromPrs = workoutMmpSnapshot?.isExcludedFromPrs ?: workoutData.excludeFromPrs,
        powerOutlierState = workoutMmpSnapshot?.powerOutlierState ?: workoutData.powerOutlierState,
        isSoftPowerAnomaly = workoutMmpSnapshot?.isSoftPowerAnomaly == true,
        onIncludeAnyway = onExcludedFromPrsChange?.let { fn -> { fn(false) } },
        onExcludeFromPrs = onExcludedFromPrsChange?.let { fn -> { fn(true) } },
        onDismissSoftAnomaly = onDismissSoftPowerAnomaly
    )
}

@Composable
private fun WorkoutDetailDiagnosticBanner(
    context: Context,
    workoutData: WorkoutData,
    recordingErrorsJson: String
) {
    var showDetailDiagnosticSheet by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showDetailDiagnosticSheet = true }
            .testTag(WorkoutDiagnosticTestTags.BANNER)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.workout_diagnostic_banner_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.workout_diagnostic_banner_action),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    if (showDetailDiagnosticSheet) {
        val coroutineScope = rememberCoroutineScope()
        val repository = remember(context) { WorkoutRepository.getInstance(context.applicationContext as Application) }
        WorkoutDiagnosticBottomSheet(
            recordingErrorsJson = recordingErrorsJson,
            workoutName = workoutData.workoutName,
            sportName = workoutData.sportName,
            onClearWarning = {
                coroutineScope.launch { repository.clearRecordingErrors(workoutData.id) }
                showDetailDiagnosticSheet = false
            },
            onDismiss = { showDetailDiagnosticSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutDetailTabBar(
    visibleTabs: List<WorkoutDetailTabConfig>,
    currentPageIndex: Int,
    onSelectTab: (Int) -> Unit
) {
    if (visibleTabs.size > 1) {
        PrimaryScrollableTabRow(
            selectedTabIndex = currentPageIndex,
            edgePadding = 12.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth()
        ) {
            visibleTabs.forEachIndexed { index, tab ->
                val selected = index == currentPageIndex
                Tab(
                    selected = selected,
                    onClick = { onSelectTab(index) },
                    text = {
                        Text(
                            text = resolveWorkoutDetailTabTitle(tab),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    } else {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
internal fun WorkoutDetailPhotoAndShareSheets(
    workoutData: WorkoutData,
    workoutPhotos: List<WorkoutPhotoEntry>,
    repository: WorkoutRepository,
    coroutineScope: CoroutineScope,
    activePreviewPhoto: WorkoutPhotoEntry?,
    onDismissPreviewPhoto: () -> Unit,
    activeSharePhoto: WorkoutPhotoEntry?,
    onSelectSharePhoto: (WorkoutPhotoEntry?) -> Unit,
    showShareModeSheet: Boolean,
    onDismissShareModeSheet: () -> Unit,
    onStartMapSnapshot: () -> Unit,
    onPhotoDeleted: () -> Unit
) {
    activePreviewPhoto?.let { photo ->
        WorkoutPhotoPreviewBottomSheet(
            photo = photo,
            onDismissRequest = onDismissPreviewPhoto,
            onDeletePhoto = { photoToDelete ->
                coroutineScope.launch {
                    withContext(Dispatchers.IO) { repository.deleteWorkoutPhoto(photoToDelete.id) }
                    onPhotoDeleted()
                    onDismissPreviewPhoto()
                }
            },
            onShareOverlay = { photoToShare ->
                onSelectSharePhoto(photoToShare)
                onDismissPreviewPhoto()
            }
        )
    }
    activeSharePhoto?.let { photo ->
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = { onSelectSharePhoto(null) },
            onSelectMapSnapshot = { onSelectSharePhoto(null) },
            initialPhotoUri = photo.uri,
            attachedPhotos = workoutPhotos.map { it.uri }
        )
    }
    if (showShareModeSheet) {
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = onDismissShareModeSheet,
            onSelectMapSnapshot = {
                onDismissShareModeSheet()
                onStartMapSnapshot()
            },
            attachedPhotos = workoutPhotos.map { it.uri }
        )
    }
}
