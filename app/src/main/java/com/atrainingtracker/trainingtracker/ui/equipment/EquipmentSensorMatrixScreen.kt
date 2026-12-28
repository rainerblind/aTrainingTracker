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

package com.atrainingtracker.trainingtracker.ui.equipment

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollableBox
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

@VisibleForTesting
internal val STICKY_COLUMN_WIDTH = 184.dp

@VisibleForTesting
internal val SENSOR_COLUMN_WIDTH = 88.dp

@VisibleForTesting
internal val ROW_HEIGHT = 56.dp

@VisibleForTesting
internal val SECTION_HEADER_HEIGHT = 36.dp

@VisibleForTesting
internal val HEADER_ROW_HEIGHT = 60.dp

private const val MATRIX_DIVIDER_ALPHA = 0.6f
private const val MATRIX_COLUMN_GUIDE_ALPHA = 0.2f
private const val MATRIX_EMPTY_TEXT_ALPHA = 0.7f
private const val MATRIX_RETIRED_ROW_ALPHA = 0.3f
private const val MATRIX_ROW_DIVIDER_ALPHA = 0.35f
private const val MATRIX_ROW_DIVIDER_DP = 0.5f
private const val MATRIX_BADGE_CORNER_DP = 3
private const val MATRIX_NAME_LINE_HEIGHT_SP = 18
private const val MATRIX_GUIDANCE_BUTTON_DP = 48
private const val MATRIX_GUIDANCE_ICON_DP = 20
private const val MATRIX_EQUIP_ICON_DP = 22
private const val PREVIEW_MATRIX_SENSOR_SPEED_ID = 10L
private const val PREVIEW_MATRIX_SENSOR_POWER_ID = 20L
private const val PREVIEW_MATRIX_FRAME_ROAD = 3

private fun filterLinkableMatrixSensors(
    sensors: List<SimpleSensorInfo>,
    isBike: Boolean
): List<SimpleSensorInfo> = sensors.filter { sensor ->
    val dt = sensor.deviceType ?: return@filter false
    if (!DeviceDataRepository.supportsEquipmentLinking(null, dt)) return@filter false
    if (isBike) {
        DeviceDataRepository.isBikeSensor(dt) || DeviceDataRepository.isSharedSensor(dt)
    } else {
        DeviceDataRepository.isRunSensor(dt) || DeviceDataRepository.isSharedSensor(dt)
    }
}

private data class WheelDialogTarget(
    val equipment: EquipmentItem,
    val sensor: SimpleSensorInfo,
    val isLinked: Boolean
)

/**
 * Interactive equipment-to-sensor mapping matrix table for a single sport category
 * (`REQ-UI-284`, `REQ-UI-2808.6`, `REQ-UI-2817.4`, `REQ-UI-2827.3`).
 *
 * Features:
 * - Sticky left column showing equipment icon, name, and retirement status during horizontal scroll.
 * - Horizontally scrollable columns showing sport-compatible sensors ordered by domain priority.
 * - Independent horizontal and vertical scroll states.
 * - Responsive 1-tap Material 3 Checkbox persistence and wheel position selection for speed sensors.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EquipmentSportSensorMatrix(
    items: List<EquipmentItem>,
    sensors: List<SimpleSensorInfo>,
    isBike: Boolean,
    onToggleLink: (equipmentId: Long, sensorId: Long, isLinked: Boolean) -> Unit,
    onSetWheelPosition: (
        equipmentId: Long,
        sensorId: Long,
        position: WheelPosition,
        isLinked: Boolean
    ) -> Unit = { eqId, sId, _, isLinked -> onToggleLink(eqId, sId, isLinked) },
    appBarOffsetPx: Int,
    headerHeightPx: Float,
    modifier: Modifier = Modifier,
    scrollState: LazyListState = rememberLazyListState(),
    horizontalScrollState: ScrollState = rememberScrollState(),
    emptyEquipmentMessage: String = stringResource(
        if (isBike) R.string.equipment_no_bikes else R.string.equipment_no_shoes
    ),
    emptySensorsMessage: String = stringResource(
        if (isBike) R.string.equipment_matrix_no_bike_sensors else R.string.equipment_matrix_no_shoe_sensors
    )
) {
    var showGuidanceDialog by remember { mutableStateOf(false) }
    var wheelDialogTarget by remember { mutableStateOf<WheelDialogTarget?>(null) }

    MatrixModalDialogsHost(
        showGuidanceDialog = showGuidanceDialog,
        wheelDialogTarget = wheelDialogTarget,
        sensors = sensors,
        onDismissGuidance = { showGuidanceDialog = false },
        onSelectWheelPosition = { target, position ->
            onSetWheelPosition(target.equipment.id, target.sensor.id, position, true)
            wheelDialogTarget = null
        },
        onUnlinkWheelSensor = { target ->
            onToggleLink(target.equipment.id, target.sensor.id, false)
            wheelDialogTarget = null
        },
        onDismissWheelDialog = { wheelDialogTarget = null }
    )

    val linkableSensors = remember(sensors, isBike) { filterLinkableMatrixSensors(sensors, isBike = isBike) }
    val density = LocalDensity.current
    val topPadding = with(density) { (headerHeightPx + appBarOffsetPx).toDp() }
    val bottomPadding = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

    if (items.isEmpty() || linkableSensors.isEmpty()) {
        EmptyStatePlaceholder(
            modifier = modifier.padding(top = topPadding + 16.dp),
            iconRes = if (isBike) R.drawable.ic_equipment_bike else R.drawable.ic_equipment_shoe,
            message = if (items.isEmpty()) emptyEquipmentMessage else emptySensorsMessage
        )
        return
    }

    EquipmentSportSensorMatrixTable(
        items = items,
        linkableSensors = linkableSensors,
        isBike = isBike,
        emptySensorsMessage = emptySensorsMessage,
        topPadding = topPadding,
        bottomPadding = bottomPadding,
        scrollState = scrollState,
        horizontalScrollState = horizontalScrollState,
        onToggleLink = onToggleLink,
        onShowGuidance = { showGuidanceDialog = true },
        onRequestWheelDialog = { eq, sensor, linked -> wheelDialogTarget = WheelDialogTarget(eq, sensor, linked) },
        modifier = modifier
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EquipmentSportSensorMatrixTable(
    items: List<EquipmentItem>,
    linkableSensors: List<SimpleSensorInfo>,
    isBike: Boolean,
    emptySensorsMessage: String,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    scrollState: LazyListState,
    horizontalScrollState: ScrollState,
    onToggleLink: (equipmentId: Long, sensorId: Long, isLinked: Boolean) -> Unit,
    onShowGuidance: () -> Unit,
    onRequestWheelDialog: (EquipmentItem, SimpleSensorInfo, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    FastScrollableBox(
        state = scrollState,
        modifier = modifier.fillMaxSize(),
        topPadding = topPadding,
        bottomPadding = bottomPadding
    ) {
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topPadding + 8.dp, bottom = bottomPadding + 16.dp)
        ) {
            stickyHeader(key = "table_header_${if (isBike) "bikes" else "shoes"}") {
                MatrixTableHeaderRow(
                    title = stringResource(R.string.Equipment),
                    sensors = linkableSensors,
                    horizontalScrollState = horizontalScrollState,
                    emptySensorsMessage = emptySensorsMessage,
                    onShowGuidance = if (isBike) onShowGuidance else null
                )
            }
            items(items, key = { "${if (isBike) "bike" else "shoe"}_${it.id}" }) { item ->
                MatrixEquipmentRow(
                    item = item,
                    isBike = isBike,
                    sensors = linkableSensors,
                    horizontalScrollState = horizontalScrollState,
                    onToggleLink = onToggleLink,
                    onRequestWheelPositionDialog = if (isBike) onRequestWheelDialog else null
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_ROW_DIVIDER_ALPHA),
                    thickness = MATRIX_ROW_DIVIDER_DP.dp
                )
            }
        }
    }
}

@Composable
private fun MatrixModalDialogsHost(
    showGuidanceDialog: Boolean,
    wheelDialogTarget: WheelDialogTarget?,
    sensors: List<SimpleSensorInfo>,
    onDismissGuidance: () -> Unit,
    onSelectWheelPosition: (WheelDialogTarget, WheelPosition) -> Unit,
    onUnlinkWheelSensor: (WheelDialogTarget) -> Unit,
    onDismissWheelDialog: () -> Unit
) {
    if (showGuidanceDialog) {
        WheelSensorGuidanceDialog(onDismiss = onDismissGuidance)
    }

    wheelDialogTarget?.let { target ->
        val currentPosition =
            target.equipment.linkedDeviceWheelPositions[target.sensor.id] ?: WheelPosition.UNSPECIFIED
        val conflictHints = computeWheelPositionConflictHints(
            targetSensorId = target.sensor.id,
            selectedSensorIds = target.equipment.linkedDeviceIds.toSet(),
            draftWheelPositions = target.equipment.linkedDeviceWheelPositions,
            allSensors = sensors
        )
        WheelPositionSelectionDialog(
            equipmentName = target.equipment.name,
            sensorName = target.sensor.name,
            currentPosition = currentPosition,
            isLinked = target.isLinked,
            conflictHints = conflictHints,
            onSelectPosition = { position -> onSelectWheelPosition(target, position) },
            onUnlink = { onUnlinkWheelSensor(target) },
            onDismiss = onDismissWheelDialog
        )
    }
}

@Composable
private fun MatrixTableHeaderRow(
    title: String,
    sensors: List<SimpleSensorInfo>,
    horizontalScrollState: ScrollState,
    emptySensorsMessage: String? = null,
    onShowGuidance: (() -> Unit)? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HEADER_ROW_HEIGHT),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MatrixHeaderCornerCell(title = title, onShowGuidance = onShowGuidance)
            MatrixVerticalSeparator()
            if (sensors.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = emptySensorsMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = MATRIX_EMPTY_TEXT_ALPHA)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(horizontalScrollState),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    sensors.forEach { sensor -> MatrixSensorHeaderCell(sensorName = sensor.name) }
                }
            }
        }
    }
}

@Composable
private fun MatrixHeaderCornerCell(
    title: String,
    onShowGuidance: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .width(STICKY_COLUMN_WIDTH)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(start = 12.dp, end = if (onShowGuidance != null) 4.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onShowGuidance != null) {
            IconButton(
                onClick = onShowGuidance,
                modifier = Modifier
                    .size(MATRIX_GUIDANCE_BUTTON_DP.dp)
                    .testTag("matrix_guidance_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = stringResource(R.string.equipment_guidance_title),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(MATRIX_GUIDANCE_ICON_DP.dp)
                )
            }
        }
    }
}

@Composable
private fun MatrixSensorHeaderCell(sensorName: String) {
    Box(
        modifier = Modifier
            .width(SENSOR_COLUMN_WIDTH)
            .fillMaxHeight(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = sensorName,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .align(Alignment.CenterEnd)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_COLUMN_GUIDE_ALPHA))
        )
    }
}

@Composable
private fun MatrixVerticalSeparator() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_DIVIDER_ALPHA))
    )
}

@Composable
private fun MatrixEquipmentRow(
    item: EquipmentItem,
    isBike: Boolean,
    sensors: List<SimpleSensorInfo>,
    horizontalScrollState: ScrollState,
    onToggleLink: (equipmentId: Long, sensorId: Long, isLinked: Boolean) -> Unit,
    onRequestWheelPositionDialog: ((EquipmentItem, SimpleSensorInfo, Boolean) -> Unit)? = null
) {
    val rowBg = if (item.isRetired) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = MATRIX_RETIRED_ROW_ALPHA)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .background(rowBg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MatrixEquipmentStickyColumn(item = item, isBike = isBike)
        MatrixVerticalSeparator()
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(horizontalScrollState),
            verticalAlignment = Alignment.CenterVertically
        ) {
            sensors.forEach { sensor ->
                MatrixSensorCell(
                    item = item,
                    sensor = sensor,
                    isBike = isBike,
                    onToggleLink = onToggleLink,
                    onRequestWheelPositionDialog = onRequestWheelPositionDialog
                )
            }
        }
    }
}

@Composable
private fun MatrixEquipmentStickyColumn(
    item: EquipmentItem,
    isBike: Boolean
) {
    Row(
        modifier = Modifier
            .width(STICKY_COLUMN_WIDTH)
            .fillMaxHeight()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = safePainterResource(
                id = if (isBike) R.drawable.ic_equipment_bike else R.drawable.ic_equipment_shoe
            ),
            contentDescription = null,
            tint = if (item.isRetired) {
                MaterialTheme.colorScheme.outline
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.size(MATRIX_EQUIP_ICON_DP.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium.copy(
                    lineHeight = MATRIX_NAME_LINE_HEIGHT_SP.sp
                ),
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (item.isRetired) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            if (item.isRetired) {
                Text(
                    text = stringResource(R.string.equipment_retired),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MatrixSensorCell(
    item: EquipmentItem,
    sensor: SimpleSensorInfo,
    isBike: Boolean,
    onToggleLink: (equipmentId: Long, sensorId: Long, isLinked: Boolean) -> Unit,
    onRequestWheelPositionDialog: ((EquipmentItem, SimpleSensorInfo, Boolean) -> Unit)?
) {
    val isLinked = item.linkedDeviceIds.contains(sensor.id)
    val isWheelSensor = isBike && (
        sensor.deviceType == DeviceType.BIKE_SPEED ||
            sensor.deviceType == DeviceType.BIKE_SPEED_AND_CADENCE
        )

    Box(
        modifier = Modifier
            .width(SENSOR_COLUMN_WIDTH)
            .fillMaxHeight()
            .then(
                if (isWheelSensor && onRequestWheelPositionDialog != null) {
                    Modifier.clickable { onRequestWheelPositionDialog(item, sensor, isLinked) }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Checkbox(
            checked = isLinked,
            onCheckedChange = { checked ->
                if (isWheelSensor && onRequestWheelPositionDialog != null) {
                    onRequestWheelPositionDialog(item, sensor, isLinked)
                } else {
                    onToggleLink(item.id, sensor.id, checked)
                }
            },
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.primary,
                checkmarkColor = MaterialTheme.colorScheme.onPrimary
            )
        )

        if (isLinked && isWheelSensor) {
            val wheelPos = item.linkedDeviceWheelPositions[sensor.id] ?: WheelPosition.UNSPECIFIED
            MatrixWheelPositionBadge(
                equipmentId = item.id,
                sensorId = sensor.id,
                wheelPosition = wheelPos,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 6.dp)
            )
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .align(Alignment.CenterEnd)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_COLUMN_GUIDE_ALPHA))
        )
    }
}

@Composable
private fun MatrixWheelPositionBadge(
    equipmentId: Long,
    sensorId: Long,
    wheelPosition: WheelPosition,
    modifier: Modifier = Modifier
) {
    val badgeText = when (wheelPosition) {
        WheelPosition.FRONT -> stringResource(R.string.equipment_wheel_position_front_badge)
        WheelPosition.REAR -> stringResource(R.string.equipment_wheel_position_rear_badge)
        WheelPosition.UNSPECIFIED -> null
    } ?: return
    Surface(
        shape = RoundedCornerShape(MATRIX_BADGE_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.testTag("wheel_position_badge_${equipmentId}_$sensorId")
    ) {
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

private fun previewMatrixItems(): List<EquipmentItem> {
    val emptyStats = StatsData("", "", 0, "0 km", "0 h", "0 m")
    return listOf(
        EquipmentItem(
            id = 1L,
            name = "Gravel Bike",
            linkedDeviceIds = listOf(PREVIEW_MATRIX_SENSOR_SPEED_ID),
            linkedDeviceNames = "Wahoo Front",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = 2,
            stravaName = null,
            stravaId = null,
            firstUsed = null,
            lastUsed = null,
            statsData = emptyStats,
            linkedDeviceWheelPositions = mapOf(PREVIEW_MATRIX_SENSOR_SPEED_ID to WheelPosition.FRONT),
            sportType = BSportType.BIKE
        ),
        EquipmentItem(
            id = 2L,
            name = "Winter Road Bike",
            linkedDeviceIds = emptyList(),
            linkedDeviceNames = "",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = PREVIEW_MATRIX_FRAME_ROAD,
            stravaName = null,
            stravaId = null,
            firstUsed = null,
            lastUsed = null,
            statsData = emptyStats,
            isRetired = true,
            sportType = BSportType.BIKE
        )
    )
}

private fun previewMatrixSensors(): List<SimpleSensorInfo> = listOf(
    SimpleSensorInfo(PREVIEW_MATRIX_SENSOR_SPEED_ID, "Wahoo Front", DeviceType.BIKE_SPEED),
    SimpleSensorInfo(PREVIEW_MATRIX_SENSOR_POWER_ID, "Stages Power", DeviceType.BIKE_POWER)
)

@Preview(showBackground = true, name = "Equipment Sensor Matrix Light")
@Composable
private fun EquipmentSportSensorMatrixLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        EquipmentSportSensorMatrix(
            items = previewMatrixItems(),
            sensors = previewMatrixSensors(),
            isBike = true,
            onToggleLink = { _, _, _ -> },
            appBarOffsetPx = 0,
            headerHeightPx = 0f
        )
    }
}

@Preview(showBackground = true, name = "Equipment Sensor Matrix Dark")
@Composable
private fun EquipmentSportSensorMatrixDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        EquipmentSportSensorMatrix(
            items = previewMatrixItems(),
            sensors = previewMatrixSensors(),
            isBike = true,
            onToggleLink = { _, _, _ -> },
            appBarOffsetPx = 0,
            headerHeightPx = 0f
        )
    }
}

@Preview(showBackground = true, name = "Equipment Sensor Matrix AMOLED")
@Composable
private fun EquipmentSportSensorMatrixAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        EquipmentSportSensorMatrix(
            items = previewMatrixItems(),
            sensors = previewMatrixSensors(),
            isBike = true,
            onToggleLink = { _, _, _ -> },
            appBarOffsetPx = 0,
            headerHeightPx = 0f
        )
    }
}

@Preview(showBackground = true, name = "Equipment Sensor Matrix Empty")
@Composable
private fun EquipmentSportSensorMatrixEmptyPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        EquipmentSportSensorMatrix(
            items = emptyList(),
            sensors = emptyList(),
            isBike = true,
            onToggleLink = { _, _, _ -> },
            appBarOffsetPx = 0,
            headerHeightPx = 0f
        )
    }
}
