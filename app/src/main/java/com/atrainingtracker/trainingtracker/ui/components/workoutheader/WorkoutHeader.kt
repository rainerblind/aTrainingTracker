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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.ui.dialogs.SensorDiagnosticShareSheet
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@VisibleForTesting
internal var workoutHeaderSidecarDispatcher: CoroutineDispatcher = Dispatchers.IO

@VisibleForTesting
internal var workoutHeaderSidecarChecker: (Context, String?) -> Boolean =
    { ctx, baseName -> PolarRawTelemetryPruner.hasSidecar(ctx, baseName) }

private val ACTION_SLOT_WIDTH_DP = 48.dp
private val ACTION_DIVIDER_EXTRA_DP = 5.dp

/**
 * Test tags for [WorkoutHeader] action buttons, special distinction badges, and global-vs-unit
 * visual grouping (`REQ-UI-2786`, `REQ-REV-018`).
 */
object WorkoutHeaderTestTags {
    const val GLOBAL_TABS_PILL = "workout_header_global_tabs_pill"
    const val TABS_CONFIG_BUTTON = "workout_header_tabs_config_button"
    const val ACTIONS_DIVIDER = "workout_header_actions_divider"
    const val CHANGE_CLUSTER_BUTTON = "workout_header_change_cluster_button"
    const val EDIT_BUTTON = "workout_header_edit_button"
    const val SHARE_BUTTON = "workout_header_share_button"
    const val RACE_BADGE = "workout_header_race_badge"
    const val EPIC_BADGE = "workout_header_epic_badge"
}

/**
 * Reusable header component for workout summaries and map detail views (ATT-503).
 */
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutHeader(
    data: WorkoutHeaderData,
    onClicked: (() -> Unit)? = null,
    onExport: (FileFormat) -> Unit,
    onSaveAsRoute: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier,
    menuEnabled: Boolean = true,
    canDelete: Boolean = menuEnabled,
    onMarkFinished: (() -> Unit)? = null,
    onClusterClick: ((Long) -> Unit)? = null,
    onEditWorkout: (() -> Unit)? = null,
    onShareWorkout: (() -> Unit)? = null,
    onClearRecordingErrors: (() -> Unit)? = null,
    onSyncHealthConnect: (() -> Unit)? = null,
    onOpenTabsConfig: (() -> Unit)? = null,
    onChangeCluster: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    var showMenu by remember { mutableStateOf(false) }
    var showContextMenu by remember { mutableStateOf(false) }
    var showDiagnosticSheet by remember { mutableStateOf(false) }
    var showSensorDiagnosticSheet by remember { mutableStateOf(false) }

    val hasLongClick = canDelete || (!data.finished && onMarkFinished != null)
    val surfaceModifier = buildHeaderClickableModifier(
        modifier = modifier,
        hasLongClick = hasLongClick,
        onClicked = onClicked,
        onLongClick = { showContextMenu = true }
    )

    Surface(modifier = surfaceModifier, color = Color.Transparent) {
        val actionButtonsContent: @Composable () -> Unit = {
            WorkoutHeaderActionButtonsRow(
                data = data,
                menuEnabled = menuEnabled,
                showMenu = showMenu,
                onShowMenuChange = { showMenu = it },
                onShowDiagnosticSheet = { showDiagnosticSheet = true },
                onShowSensorDiagnosticSheet = { showSensorDiagnosticSheet = true },
                onExport = onExport,
                onSaveAsRoute = onSaveAsRoute,
                onEditWorkout = onEditWorkout,
                onShareWorkout = onShareWorkout,
                onSyncHealthConnect = onSyncHealthConnect,
                onOpenTabsConfig = onOpenTabsConfig,
                onChangeCluster = onChangeCluster,
                actions = actions
            )
        }
        WorkoutHeaderBodyContainer(
            data = data,
            menuEnabled = menuEnabled,
            canDelete = canDelete,
            showContextMenu = showContextMenu,
            onDismissContextMenu = { showContextMenu = false },
            onMarkFinished = onMarkFinished,
            onDeleteRequest = onDeleteRequest,
            onClusterClick = onClusterClick,
            onOpenTabsConfig = onOpenTabsConfig,
            onChangeCluster = onChangeCluster,
            onEditWorkout = onEditWorkout,
            onShareWorkout = onShareWorkout,
            actionButtonsContent = actionButtonsContent
        )
    }

    WorkoutHeaderDiagnosticSheets(
        data = data,
        showDiagnosticSheet = showDiagnosticSheet,
        onDismissDiagnosticSheet = { showDiagnosticSheet = false },
        onClearRecordingErrors = onClearRecordingErrors,
        showSensorDiagnosticSheet = showSensorDiagnosticSheet,
        onDismissSensorDiagnosticSheet = { showSensorDiagnosticSheet = false }
    )
}

private fun buildHeaderClickableModifier(
    modifier: Modifier,
    hasLongClick: Boolean,
    onClicked: (() -> Unit)?,
    onLongClick: () -> Unit
): Modifier = if (hasLongClick || onClicked != null) {
    modifier
        .fillMaxWidth()
        .combinedClickable(
            onClick = { onClicked?.invoke() },
            onLongClick = if (hasLongClick) onLongClick else null
        )
} else {
    modifier.fillMaxWidth()
}

@Suppress("LongParameterList")
@Composable
private fun WorkoutHeaderBodyContainer(
    data: WorkoutHeaderData,
    menuEnabled: Boolean,
    canDelete: Boolean,
    showContextMenu: Boolean,
    onDismissContextMenu: () -> Unit,
    onMarkFinished: (() -> Unit)?,
    onDeleteRequest: () -> Unit,
    onClusterClick: ((Long) -> Unit)?,
    onOpenTabsConfig: (() -> Unit)?,
    onChangeCluster: (() -> Unit)?,
    onEditWorkout: (() -> Unit)?,
    onShareWorkout: (() -> Unit)?,
    actionButtonsContent: @Composable () -> Unit
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var measuredActionsWidthPx by remember { mutableIntStateOf(0) }
    Box(modifier = Modifier.fillMaxWidth()) {
        if (isLandscape) {
            WorkoutHeaderLandscapeRow(
                data = data,
                onClusterClick = onClusterClick,
                actionButtonsContent = actionButtonsContent
            )
        } else {
            val estimatedSpacer = estimateActionSpacerWidth(
                data = data,
                menuEnabled = menuEnabled,
                onOpenTabsConfig = onOpenTabsConfig,
                onChangeCluster = onChangeCluster,
                onEditWorkout = onEditWorkout,
                onShareWorkout = onShareWorkout
            )
            val measuredActionsDp = with(LocalDensity.current) { measuredActionsWidthPx.toDp() }
            WorkoutHeaderPortraitContent(
                data = data,
                effectiveActionSpacerWidth = maxOf(estimatedSpacer, measuredActionsDp),
                onClusterClick = onClusterClick
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .onSizeChanged { measuredActionsWidthPx = it.width },
                verticalAlignment = Alignment.CenterVertically
            ) {
                actionButtonsContent()
            }
        }
        WorkoutHeaderContextMenu(
            expanded = showContextMenu,
            canMarkFinished = !data.finished && onMarkFinished != null,
            canDelete = canDelete,
            onDismiss = onDismissContextMenu,
            onMarkFinished = { onMarkFinished?.invoke() },
            onDeleteRequest = onDeleteRequest,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }
}

@Composable
private fun WorkoutHeaderContextMenu(
    expanded: Boolean,
    canMarkFinished: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onMarkFinished: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            if (canMarkFinished) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.mark_as_finished)) },
                    onClick = {
                        onDismiss()
                        onMarkFinished()
                    },
                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) }
                )
            }
            if (canDelete) {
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
}

@Composable
private fun WorkoutHeaderDiagnosticSheets(
    data: WorkoutHeaderData,
    showDiagnosticSheet: Boolean,
    onDismissDiagnosticSheet: () -> Unit,
    onClearRecordingErrors: (() -> Unit)?,
    showSensorDiagnosticSheet: Boolean,
    onDismissSensorDiagnosticSheet: () -> Unit
) {
    val recordingErrorsJson = data.recordingErrors
    if (showDiagnosticSheet && !recordingErrorsJson.isNullOrBlank()) {
        WorkoutDiagnosticBottomSheet(
            recordingErrorsJson = recordingErrorsJson,
            workoutName = data.workoutName,
            sportName = data.sportName,
            onClearWarning = {
                onClearRecordingErrors?.invoke()
                onDismissDiagnosticSheet()
            },
            onDismiss = onDismissDiagnosticSheet
        )
    }
    val fileBaseName = data.fileBaseName
    if (showSensorDiagnosticSheet && !fileBaseName.isNullOrBlank()) {
        SensorDiagnosticShareSheet(
            fileBaseName = fileBaseName,
            onDismiss = onDismissSensorDiagnosticSheet
        )
    }
}

private fun estimateActionSpacerWidth(
    data: WorkoutHeaderData,
    menuEnabled: Boolean,
    onOpenTabsConfig: (() -> Unit)?,
    onChangeCluster: (() -> Unit)?,
    onEditWorkout: (() -> Unit)?,
    onShareWorkout: (() -> Unit)?
): Dp {
    val hasPerWorkoutSpacer = onChangeCluster != null ||
        !data.recordingErrors.isNullOrBlank() ||
        onEditWorkout != null ||
        onShareWorkout != null ||
        menuEnabled
    var width = 0.dp
    if (onOpenTabsConfig != null) {
        width += ACTION_SLOT_WIDTH_DP + if (hasPerWorkoutSpacer) ACTION_DIVIDER_EXTRA_DP else 0.dp
    }
    if (onChangeCluster != null) width += ACTION_SLOT_WIDTH_DP
    if (!data.recordingErrors.isNullOrBlank()) width += ACTION_SLOT_WIDTH_DP
    if (menuEnabled) width += ACTION_SLOT_WIDTH_DP
    if (onEditWorkout != null) width += ACTION_SLOT_WIDTH_DP
    if (onShareWorkout != null) width += ACTION_SLOT_WIDTH_DP
    return width
}

@Composable
private fun WorkoutHeaderLandscapeRow(
    data: WorkoutHeaderData,
    onClusterClick: ((Long) -> Unit)?,
    actionButtonsContent: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 48.dp)
            .padding(start = 12.dp, top = 0.dp, bottom = 0.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Image(
            painter = safePainterResource(id = data.bSportType.iconResId),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            colorFilter = null
        )

        Text(
            text = data.workoutName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )

        if (data.clusterId > 0 && !data.clusterName.isNullOrBlank()) {
            WorkoutHeaderLandscapeClusterPill(
                clusterId = data.clusterId,
                clusterName = data.clusterName,
                onClusterClick = onClusterClick
            )
        }

        WorkoutHeaderLandscapeMetadata(data = data)
        if (data.race) WorkoutRaceBadge()
        if (data.epic) WorkoutEpicBadge()

        Spacer(modifier = Modifier.weight(1f))
        actionButtonsContent()
    }
}

@Composable
private fun WorkoutHeaderLandscapeClusterPill(
    clusterId: Long,
    clusterName: String,
    onClusterClick: ((Long) -> Unit)?
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable { onClusterClick?.invoke(clusterId) },
        contentAlignment = Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint),
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    painter = safePainterResource(id = R.drawable.ic_favorite_route),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = clusterName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkoutHeaderLandscapeMetadata(data: WorkoutHeaderData) {
    Text(
        text = "\u2022",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
    )
    Text(
        text = data.sportName,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    Text(
        text = "\u2022",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
    )
    Text(
        text = "${data.formattedDate} ${data.formattedTime}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutHeaderPortraitContent(
    data: WorkoutHeaderData,
    effectiveActionSpacerWidth: Dp,
    onClusterClick: ((Long) -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = safePainterResource(id = data.bSportType.iconResId),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                colorFilter = null
            )
            Text(
                text = data.workoutName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (effectiveActionSpacerWidth > 0.dp) {
                Spacer(modifier = Modifier.width(effectiveActionSpacerWidth.coerceAtLeast(ACTION_SLOT_WIDTH_DP)))
            }
        }

        WorkoutHeaderClusterBadge(data = data, onClusterClick = onClusterClick)
        WorkoutHeaderSportMetadataFlow(data = data)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            IconTextRow(
                iconRes = R.drawable.ic_date_start,
                text = data.formattedDate,
                color = MaterialTheme.colorScheme.primary
            )
            IconTextRow(
                iconRes = R.drawable.ic_time_start,
                text = data.formattedTime,
                color = MaterialTheme.colorScheme.primary
            )
        }

        WorkoutHeaderLocationsRow(
            startLocationName = data.startLocationName,
            endLocationName = data.endLocationName
        )
    }
}

@Composable
private fun WorkoutHeaderClusterBadge(
    data: WorkoutHeaderData,
    onClusterClick: ((Long) -> Unit)?
) {
    if (data.clusterId > 0 && !data.clusterName.isNullOrBlank()) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 48.dp)
                .clickable { onClusterClick?.invoke(data.clusterId) },
            contentAlignment = Alignment.CenterStart
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint),
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = safePainterResource(id = R.drawable.ic_favorite_route),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = data.clusterName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        val clusterLabel = data.clusterName ?: stringResource(R.string.unclustered)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                painter = safePainterResource(id = R.drawable.ic_favorite_route),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
            )
            Text(
                text = clusterLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutHeaderSportMetadataFlow(data: WorkoutHeaderData) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = data.sportName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        data.equipmentName?.let { equipmentName ->
            Text(
                text = equipmentName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (data.trainer || data.commute) {
            val label = if (data.commute) {
                stringResource(R.string.commute)
            } else {
                stringResource(data.bSportType.indoorEquipmentResId)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (data.race) WorkoutRaceBadge()
        if (data.epic) WorkoutEpicBadge()
        if (data.source != WorkoutSource.TRACKED) {
            val sourceLabel = when (data.source) {
                WorkoutSource.TCX -> stringResource(R.string.workout_source_tcx)
                WorkoutSource.GPX -> stringResource(R.string.workout_source_gpx)
                WorkoutSource.FIT -> stringResource(R.string.workout_source_fit)
                WorkoutSource.TRACKED -> ""
            }
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun WorkoutHeaderLocationsRow(
    startLocationName: String?,
    endLocationName: String?
) {
    val hasStartLocation = !startLocationName.isNullOrBlank()
    val hasEndLocation = !endLocationName.isNullOrBlank()
    if (!hasStartLocation && !hasEndLocation) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (startLocationName != null && endLocationName != null && startLocationName == endLocationName) {
            IconTextRow(
                iconRes = R.drawable.my_locations,
                text = stringResource(R.string.workout_start_and_destination, startLocationName),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false)
            )
        } else {
            if (!startLocationName.isNullOrBlank()) {
                IconTextRow(
                    iconRes = R.drawable.my_locations,
                    text = stringResource(R.string.workout_start_location, startLocationName),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            if (!endLocationName.isNullOrBlank()) {
                IconTextRow(
                    iconRes = R.drawable.my_locations,
                    text = stringResource(R.string.workout_destination_location, endLocationName),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}

@Composable
private fun IconTextRow(
    iconRes: Int,
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = safePainterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = color
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            maxLines = maxLines,
            overflow = overflow
        )
    }
}
