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

package com.atrainingtracker.banalservice.ui.devices.devicelist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.DeviceStatusRow
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem

@Composable
fun DeviceItem(
    device: DeviceUiData,
    onPairClick: () -> Unit,
    onItemClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }

    val highlightBorder = if (device.isNewlyDiscovered) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
    } else {
        null
    }

    Box {
        MappableListItem(
            modifier = modifier,
            onClick = onItemClick,
            onLongClick = { showContextMenu = true },
            border = highlightBorder
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Identity Row: Icon + Name/Value + Manufacturer
                    Row(verticalAlignment = Alignment.Top) {
                        // Device Type Icon (Padding normalized for protocol-specific asset whitespace)
                        Icon(
                            painter = safePainterResource(id = device.deviceTypeIconRes, fallback = Icons.Default.Sensors),
                            contentDescription = null,
                            modifier = Modifier
                                .size(if (device.protocol == Protocol.SMARTPHONE) 42.dp else 54.dp)
                                .padding(if (device.protocol == Protocol.ANT_PLUS) 2.dp else 0.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            tint = if (device.protocol == Protocol.SMARTPHONE) 
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
                            else 
                                Color.Unspecified
                        )
                        
                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            // Row 1: Name (left) and Value (right)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    // Technical Status LED
                                    Box(
                                        modifier = Modifier.size(18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(10.dp),
                                            shape = CircleShape,
                                            color = if (device.isConnected) TTColor.ConnectionStatusGreen else Color.LightGray,
                                            tonalElevation = 2.dp
                                        ) {}
                                    }
                                    
                                    Spacer(modifier = Modifier.width(8.dp))

                                    Text(
                                        text = device.deviceName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (device.isNewlyDiscovered) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ) {
                                            Text(
                                                text = stringResource(id = R.string.devices_newly_discovered_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                
                                if (device.isConnected) {
                                    Text(
                                        text = device.mainValue ?: "--",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.End
                                    )
                                } else {
                                    Icon(
                                        painter = safePainterResource(id = R.drawable.ic_device_not_available, fallback = Icons.Default.Warning),
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = Color.Unspecified
                                    )
                                }
                            }

                            // Row 2: Manufacturer
                            Text(
                                text = device.manufacturer,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            // Row 2b: Active Fused Capability Summary (ATT-Fused smartphone card, REQ-FIL-066.1)
                            if (!device.capabilitySubtitle.isNullOrBlank()) {
                                Text(
                                    text = device.capabilitySubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("device_item_capability_subtitle")
                                )
                            }
                        }
                    }

                    // Row 3: Technical Status (Battery + Last Seen/Connected)
                    DeviceStatusRow(
                        device = device,
                        modifier = Modifier.padding(top = 2.dp)
                    )

                    // Row 4: Linked Equipment
                    if (device.linkedEquipment.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(
                                R.string.devices_on_short_format,
                                device.linkedEquipment.joinToString(", ")
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Row 5: Predicted Sport Types (Technical mapping)
                    if (device.linkedSportTypes.isNotEmpty()) {
                        Text(
                            text = "→ ${device.linkedSportTypes.joinToString(", ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Control (Bottom Right): Pairing Switch
                // Scaled components keep their layout bounds, so we use negative offsets 
                // to push the visual switch closer to the card edges.
                Switch(
                    checked = device.isPaired,
                    onCheckedChange = { onPairClick() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-4).dp, y = (4).dp)
                        .scale(0.8f)
                )
            }
        }

        // Context Menu for deletion (Pinned to Top-Start to cover the header area)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        ) {
            DropdownMenu(
                expanded = showContextMenu,
                onDismissRequest = { showContextMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete)) },
                    onClick = {
                        showContextMenu = false
                        onLongClick()
                    },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewDeviceItem() {
    val mockDevice = DeviceUiData(
        id = 1L,
        protocol = Protocol.ANT_PLUS,
        deviceType = DeviceType.HRM,
        lastSeen = "2024-05-21 10:00:00",
        manufacturer = "Garmin",
        deviceName = "HRM-Pro 12345",
        isPaired = true,
        linkedEquipment = listOf("Road Bike", "Treadmill"),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 85,
        deviceTypeIconRes = R.drawable.hr,
        batteryStatusIconRes = R.drawable.stat_sys_battery_80,
        onEquipmentResId = R.string.devices_on_equipment_text,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = true,
        mainValue = "145",
        allValues = listOf("145 bpm")
    )

    MaterialTheme {
        DeviceItem(
            device = mockDevice,
            onPairClick = {},
            onItemClick = {},
            onLongClick = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewDeviceItem2() {
    val mockDevice = DeviceUiData(
        id = 1L,
        protocol = Protocol.ANT_PLUS,
        deviceType = DeviceType.HRM,
        lastSeen = "2024-05-21 10:00:00",
        manufacturer = "Garmin",
        deviceName = "HRM-Pro 12345",
        isPaired = false,
        linkedEquipment = listOf("Road Bike", "Treadmill"),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 12,
        deviceTypeIconRes = R.drawable.hr,
        batteryStatusIconRes = R.drawable.stat_sys_battery_80,
        onEquipmentResId = R.string.devices_on_equipment_text,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = false,
        mainValue = "145",
        allValues = listOf("145 bpm")
    )

    MaterialTheme {
        DeviceItem(
            device = mockDevice,
            onPairClick = {},
            onItemClick = {},
            onLongClick = {}
        )
    }
}
