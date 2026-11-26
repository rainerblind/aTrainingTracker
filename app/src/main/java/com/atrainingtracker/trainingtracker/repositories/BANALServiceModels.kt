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

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.HrHealthTier
import com.atrainingtracker.banalservice.sensor.HrModality
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.ui.tracking.LiveSparklineBuffer
import java.util.Objects

/**
 * Represents a single lap event, holding the data needed for the summary dialog.
 * Using a data class makes the event self-contained and easy to pass around.
 */
data class LapEvent(
    val lapNumber: Int,
    val lapTime: String?,
    val lapDistance: String?,
    val lapSpeed: String?
)

/**
 * Represents the real-time telemetry state of a device.
 * Using data classes ensures that StateFlow correctly detects value changes.
 */
data class DeviceTelemetry(
    val deviceId: Long,
    val mainValue: com.atrainingtracker.banalservice.devices.SimpleSensorData?,
    val allValues: List<com.atrainingtracker.banalservice.devices.SimpleSensorData>,
    val batteryPercentage: Int = -1,
    val hrHealthTier: HrHealthTier? = null,
    val hrModality: HrModality? = null
)

/**
 * Registration record for a live sparkline buffer in the singleton repository (REQ-TRK-059.6, ATT-6710).
 */
data class SparklineRegistration(
    val sensorFieldId: Long,
    val horizonSeconds: Int,
    val sensorType: SensorType,
    val filterType: FilterType,
    val filterConstant: Double,
    val sourceDeviceName: String?,
    val configHash: Int,
    val buffer: LiveSparklineBuffer,
    val sourceDeviceId: Long = -1L,
    val deviceIdHash: Int = if (sourceDeviceId > 0L) {
        Objects.hash(sensorType, filterType, filterConstant, sourceDeviceId)
    } else 0
)
