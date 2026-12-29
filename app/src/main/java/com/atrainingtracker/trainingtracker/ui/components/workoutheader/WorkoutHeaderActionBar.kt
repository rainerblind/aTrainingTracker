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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticTestTags
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import kotlinx.coroutines.withContext

private const val EPIC_BADGE_BORDER_ALPHA = 0.55f

private val STANDARD_EXPORT_FORMATS = listOf(
    FileFormat.TCX to R.string.tcxWrite,
    FileFormat.GPX to R.string.gpxWrite,
    FileFormat.FIT to R.string.fitWrite,
    FileFormat.CSV to R.string.csvWrite,
    FileFormat.GC to R.string.jsonWrite
)

@Suppress("LongParameterList")
@Composable
internal fun WorkoutHeaderActionButtonsRow(
    data: WorkoutHeaderData,
    menuEnabled: Boolean,
    showMenu: Boolean,
    onShowMenuChange: (Boolean) -> Unit,
    onShowDiagnosticSheet: () -> Unit,
    onShowSensorDiagnosticSheet: () -> Unit,
    onExport: (FileFormat) -> Unit,
    onSaveAsRoute: () -> Unit,
    onEditWorkout: (() -> Unit)?,
    onShareWorkout: (() -> Unit)?,
    onSyncHealthConnect: (() -> Unit)?,
    onOpenTabsConfig: (() -> Unit)?,
    onChangeCluster: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val hasPerWorkoutActions = onChangeCluster != null ||
            !data.recordingErrors.isNullOrBlank() ||
            onEditWorkout != null ||
            onShareWorkout != null ||
            menuEnabled

        if (onOpenTabsConfig != null) {
            WorkoutHeaderTabsConfigPill(
                onOpenTabsConfig = onOpenTabsConfig,
                showTrailingDivider = hasPerWorkoutActions
            )
        }
        if (onChangeCluster != null) {
            HeaderActionTooltipButton(
                onClick = onChangeCluster,
                icon = Icons.Default.SwapHoriz,
                contentDescription = stringResource(R.string.workout_header_change_cluster_tooltip),
                tooltipText = stringResource(R.string.workout_header_change_cluster_tooltip),
                buttonTag = WorkoutHeaderTestTags.CHANGE_CLUSTER_BUTTON
            )
        }
        if (!data.recordingErrors.isNullOrBlank()) {
            WorkoutHeaderDiagnosticWarningButton(onClick = onShowDiagnosticSheet)
        }
        if (onEditWorkout != null) {
            HeaderActionTooltipButton(
                onClick = onEditWorkout,
                icon = Icons.Default.Edit,
                contentDescription = stringResource(R.string.workout_header_edit_tooltip),
                tooltipText = stringResource(R.string.workout_header_edit_tooltip),
                buttonTag = WorkoutHeaderTestTags.EDIT_BUTTON
            )
        }
        if (onShareWorkout != null) {
            HeaderActionTooltipButton(
                onClick = onShareWorkout,
                icon = Icons.Default.Share,
                contentDescription = stringResource(R.string.workout_header_share_tooltip),
                tooltipText = stringResource(R.string.workout_header_share_tooltip),
                buttonTag = WorkoutHeaderTestTags.SHARE_BUTTON
            )
        }
        actions()
        if (menuEnabled) {
            WorkoutHeaderOverflowMenu(
                data = data,
                showMenu = showMenu,
                onShowMenuChange = onShowMenuChange,
                onExport = onExport,
                onSaveAsRoute = onSaveAsRoute,
                onSyncHealthConnect = onSyncHealthConnect,
                onShowSensorDiagnosticSheet = onShowSensorDiagnosticSheet
            )
        }
    }
}

@Composable
private fun WorkoutHeaderTabsConfigPill(
    onOpenTabsConfig: () -> Unit,
    showTrailingDivider: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.testTag(WorkoutHeaderTestTags.GLOBAL_TABS_PILL)
    ) {
        Box {
            HeaderActionTooltipButton(
                onClick = onOpenTabsConfig,
                icon = Icons.Default.Tune,
                contentDescription = stringResource(R.string.workout_header_tabs_config_tooltip),
                tooltipText = stringResource(R.string.workout_header_tabs_config_tooltip),
                buttonTag = WorkoutHeaderTestTags.TABS_CONFIG_BUTTON
            )
        }
    }
    if (showTrailingDivider) {
        Spacer(modifier = Modifier.width(2.dp))
        VerticalDivider(
            modifier = Modifier
                .height(16.dp)
                .testTag(WorkoutHeaderTestTags.ACTIONS_DIVIDER),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Spacer(modifier = Modifier.width(2.dp))
    }
}

@Composable
private fun WorkoutHeaderDiagnosticWarningButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .testTag(WorkoutDiagnosticTestTags.BADGE)
    ) {
        Icon(
            imageVector = Icons.Default.WarningAmber,
            contentDescription = stringResource(R.string.workout_diagnostic_banner_title),
            tint = MaterialTheme.colorScheme.error
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun WorkoutHeaderOverflowMenu(
    data: WorkoutHeaderData,
    showMenu: Boolean,
    onShowMenuChange: (Boolean) -> Unit,
    onExport: (FileFormat) -> Unit,
    onSaveAsRoute: () -> Unit,
    onSyncHealthConnect: (() -> Unit)?,
    onShowSensorDiagnosticSheet: () -> Unit
) {
    val context = LocalContext.current
    Box {
        IconButton(
            onClick = { onShowMenuChange(true) },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                painter = safePainterResource(id = R.drawable.ic_baseline_more_vert_24),
                contentDescription = stringResource(R.string.ExportFiles)
            )
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { onShowMenuChange(false) },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            STANDARD_EXPORT_FORMATS.forEach { (format, labelRes) ->
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes)) },
                    onClick = {
                        onShowMenuChange(false)
                        onExport(format)
                    }
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text(stringResource(R.string.save_as_route)) },
                onClick = {
                    onShowMenuChange(false)
                    onSaveAsRoute()
                },
                leadingIcon = {
                    Icon(safePainterResource(R.drawable.ic_route), contentDescription = null)
                }
            )
            WorkoutHeaderOverflowIntegrationItems(
                data = data,
                context = context,
                onCloseMenu = { onShowMenuChange(false) },
                onExport = onExport,
                onSyncHealthConnect = onSyncHealthConnect,
                onShowSensorDiagnosticSheet = onShowSensorDiagnosticSheet
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun WorkoutHeaderOverflowIntegrationItems(
    data: WorkoutHeaderData,
    context: Context,
    onCloseMenu: () -> Unit,
    onExport: (FileFormat) -> Unit,
    onSyncHealthConnect: (() -> Unit)?,
    onShowSensorDiagnosticSheet: () -> Unit
) {
    val showStrava = TrainingApplication.uploadToCommunity(FileFormat.STRAVA) &&
        data.uploadToStrava != 0 &&
        data.stravaSportName != null
    if (showStrava) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
            text = {
                OverflowIconLabelRow(
                    label = stringResource(R.string.stravaUpload),
                    icon = {
                        Icon(
                            painter = safePainterResource(R.drawable.logo_square_strava),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Color.Unspecified
                        )
                    }
                )
            },
            onClick = {
                onCloseMenu()
                onExport(FileFormat.STRAVA)
            }
        )
    }

    if (onSyncHealthConnect != null) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
            text = {
                OverflowVectorLabelRow(
                    icon = Icons.Default.Favorite,
                    label = stringResource(R.string.health_connect_sync_manual)
                )
            },
            onClick = {
                onCloseMenu()
                onSyncHealthConnect()
            }
        )
    }

    WorkoutHeaderSidecarMenuItem(
        context = context,
        fileBaseName = data.fileBaseName,
        onCloseMenu = onCloseMenu,
        onShowSensorDiagnosticSheet = onShowSensorDiagnosticSheet
    )
}

@Composable
private fun WorkoutHeaderSidecarMenuItem(
    context: Context,
    fileBaseName: String?,
    onCloseMenu: () -> Unit,
    onShowSensorDiagnosticSheet: () -> Unit
) {
    val appContext = context.applicationContext ?: context
    val hasSidecar by produceState(false, appContext, fileBaseName) {
        value = !fileBaseName.isNullOrBlank() && withContext(workoutHeaderSidecarDispatcher) {
            workoutHeaderSidecarChecker(appContext, fileBaseName)
        }
    }
    if (!hasSidecar) return
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    DropdownMenuItem(
        text = {
            OverflowVectorLabelRow(
                icon = Icons.Default.BugReport,
                label = stringResource(R.string.report_raw_sensor_data)
            )
        },
        onClick = {
            onCloseMenu()
            onShowSensorDiagnosticSheet()
        }
    )
}

@Composable
private fun OverflowIconLabelRow(
    label: String,
    icon: @Composable () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun OverflowVectorLabelRow(
    icon: ImageVector,
    label: String
) {
    OverflowIconLabelRow(
        label = label,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HeaderActionTooltipButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    tooltipText: String,
    buttonTag: String,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(tooltipText)
            }
        },
        state = rememberTooltipState()
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .testTag(buttonTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint
            )
        }
    }
}

@Composable
internal fun WorkoutRaceBadge(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.testTag(WorkoutHeaderTestTags.RACE_BADGE)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.EmojiEvents,
                contentDescription = stringResource(R.string.race_badge),
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.race_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun WorkoutEpicBadge(modifier: Modifier = Modifier) {
    val epicColors = TTColor.epicBadgeColors()
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = epicColors.container,
        contentColor = epicColors.onContainer,
        border = BorderStroke(0.75.dp, epicColors.accent.copy(alpha = EPIC_BADGE_BORDER_ALPHA)),
        modifier = modifier.testTag(WorkoutHeaderTestTags.EPIC_BADGE)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = stringResource(R.string.epic_badge),
                tint = epicColors.accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.epic_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
