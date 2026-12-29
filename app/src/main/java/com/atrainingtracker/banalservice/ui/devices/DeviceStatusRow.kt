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

package com.atrainingtracker.banalservice.ui.devices

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryLevelValidator
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.getBatteryStatusIconRes

/**
 * A reusable technical row that displays battery status and connection/last seen information.
 */
@Composable
fun DeviceStatusRow(
    device: DeviceUiData,
    modifier: Modifier = Modifier,
    iconSize: Dp = 18.dp,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    alpha: Float = TTAlpha.Medium,
    isConnected: Boolean = device.isConnected
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        // 1. Battery Identity (derived strictly from batteryPercentage for 0..100 icon/text parity)
        val isValidBattery = BleBatteryLevelValidator.isValidBatteryPercentage(device.batteryPercentage)
        Icon(
            painter = painterResource(id = getBatteryStatusIconRes(device.batteryPercentage)),
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = Color.Unspecified
        )
        Spacer(modifier = Modifier.width(4.dp))

        val batteryText = if (isValidBattery) {
            "${device.batteryPercentage}%"
        } else {
            stringResource(R.string.devices_unknown)
        }

        // 2. State Information in Brackets
        val relativeTime = getRelativeLastSeen(device.lastSeen)
        val stateText = if (isConnected) {
            stringResource(R.string.devices_available)
        } else if (relativeTime.isNotEmpty()) {
            relativeTime
        } else {
            stringResource(R.string.devices_not_connected)
        }

        Text(
            text = "$batteryText ($stateText)",
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
        )
    }
}

/**
 * Technical helper to calculate the relative time string for sensor availability.
 */
private fun getRelativeLastSeen(lastSeen: String?): String {
    if (lastSeen == null) return ""

    return try {
        val epochMillis = com.atrainingtracker.banalservice.database.LastActiveDateFormatter.parseToEpochMillis(lastSeen)
        if (epochMillis != null) {
            android.text.format.DateUtils.getRelativeTimeSpanString(
                epochMillis,
                System.currentTimeMillis(),
                android.text.format.DateUtils.DAY_IN_MILLIS,
                android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE
            ).toString()
        } else {
            if (lastSeen.length < 10) lastSeen else lastSeen.split(" ").firstOrNull() ?: ""
        }
    } catch (e: Exception) {
        // Fallback for short special strings or parse errors
        if (lastSeen.length < 10) lastSeen else lastSeen.split(" ").firstOrNull() ?: ""
    }
}
