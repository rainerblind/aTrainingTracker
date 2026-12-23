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

package com.atrainingtracker.banalservice.devices.radar

/**
 * Threat level classifications for approaching radar targets (REQ-CON-028.4).
 */
enum class ThreatLevel {
    /** Clear or no approaching threat. */
    NONE,
    /** Approaching vehicle at normal closing speed (amber alert). */
    APPROACHING,
    /** Approaching vehicle at high closing speed (red alert). */
    FAST_APPROACHING
}

/**
 * Connection states for radar hardware peripherals (REQ-CON-028.4).
 */
enum class RadarConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTED_ERROR
}

/**
 * Vehicle size classifications parsed from BLE V2 radar telemetry (REQ-CON-030.3).
 */
enum class VehicleSizeCategory {
    UNKNOWN_OR_LIGHT,
    CAR,
    TRUCK_OR_BUS
}

/**
 * Spatial lane trajectory classification relative to rider's travel path (REQ-CON-030.3).
 */
enum class LaneState {
    UNKNOWN,
    IN_RIDER_LANE,
    CHANGING_LANE,
    PASSING_LANE
}

/**
 * Immutable domain representation of an individual radar target (REQ-CON-028.4, REQ-CON-030.3).
 *
 * @property targetId Unique target tracking identifier (0..7 typically).
 * @property rangeMeters Distance to the target in meters (0..175m).
 * @property approachSpeedMps Closing speed in meters per second.
 * @property threatLevel Semantic threat level (NONE, APPROACHING, FAST_APPROACHING).
 * @property lateralOffsetMeters Signed lateral distance from rider's longitudinal travel axis (negative = left, positive = right).
 * @property longitudinalSpeedMps Relative longitudinal velocity in meters per second.
 * @property lateralSpeedMps Relative lateral velocity in meters per second.
 * @property vehicleWidthMeters Estimated vehicle width in meters.
 * @property vehicleLengthMeters Estimated vehicle length in meters.
 * @property vehicleSizeCategory Classified vehicle size category.
 * @property laneState Spatial lane position relative to rider path.
 * @property wireThreatClass Optional decoded Garmin BLE V2 `byte[1]` wire threat class (`REQ-CON-030.3.3`).
 * @property rawWireSpeedY Optional signed BLE V2 `byte[7]` speed (`0.5 m/s` units; `null` on `0x80` unknown).
 */
data class RadarTarget @JvmOverloads constructor(
    val targetId: Int,
    val rangeMeters: Float,
    val approachSpeedMps: Float,
    val threatLevel: ThreatLevel = ThreatLevel.NONE,
    val lateralOffsetMeters: Float? = null,
    val longitudinalSpeedMps: Float? = null,
    val lateralSpeedMps: Float? = null,
    val vehicleWidthMeters: Float? = null,
    val vehicleLengthMeters: Float? = null,
    val vehicleSizeCategory: VehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT,
    val laneState: LaneState = LaneState.UNKNOWN,
    val wireThreatClass: RadarV2ThreatClass? = null,
    val rawWireSpeedY: Int? = null
)

/**
 * Hardware peripheral transport source for radar state arbitration (REQ-CON-041).
 */
enum class RadarSource(val priority: Int) {
    NONE(0),
    ANT_PLUS(2),
    BLE(3)
}

/**
 * Visual presentation mode for the floating Radar V2 bonding overlay (`REQ-CON-061.3`).
 */
enum class RadarV2BondingPromptMode {
    NONE,
    PAIR_REQUIRED,
    BONDING_FAILED
}

/**
 * Compact reactive status slice indicating whether the active V2-capable BLE radar fell back to
 * legacy V1 due to missing Android Bluetooth bonding or experienced an asynchronous bonding failure
 * (`REQ-CON-061.1`, `REQ-CON-061.3`).
 */
data class RadarV2BondingStatus @JvmOverloads constructor(
    val isRequired: Boolean = false,
    val deviceAddress: String? = null,
    val promptMode: RadarV2BondingPromptMode =
        if (isRequired) RadarV2BondingPromptMode.PAIR_REQUIRED else RadarV2BondingPromptMode.NONE,
    val hasBondingFailed: Boolean = promptMode == RadarV2BondingPromptMode.BONDING_FAILED
)

/**
 * Orthogonal high-frequency (4–8 Hz) radar traffic & connection state slice (REQ-CON-056.3, REQ-CON-041, REQ-CON-061.1).
 */
data class RadarThreatState @JvmOverloads constructor(
    val connectionState: RadarConnectionState = RadarConnectionState.DISCONNECTED,
    val overallThreatLevel: ThreatLevel = ThreatLevel.NONE,
    val targets: List<RadarTarget> = emptyList(),
    val lastUpdateRealtimeMs: Long = 0L,
    val source: RadarSource = RadarSource.NONE,
    val isV2BondingRequired: Boolean = false,
    val v2BondingDeviceAddress: String? = null
)

/**
 * Orthogonal radar tail-light state slice decoupled from 8-Hz traffic and audio snooze (REQ-CON-056.3).
 */
data class RadarLightState @JvmOverloads constructor(
    val lightMode: RadarLightMode = RadarLightMode.OFF,
    val isLightControlSupported: Boolean = false,
    val isAutoMode: Boolean = true
)

/**
 * Immutable combined UI snapshot of cycling radar system state (REQ-CON-028.4, REQ-CON-056.3, REQ-TRK-064.1, REQ-CON-061.1).
 *
 * Derived on demand or via `combine(threatState, lightState, snoozeState)` at UI/ViewModel boundaries.
 */
data class RadarState @JvmOverloads constructor(
    val connectionState: RadarConnectionState = RadarConnectionState.DISCONNECTED,
    val overallThreatLevel: ThreatLevel = ThreatLevel.NONE,
    val targets: List<RadarTarget> = emptyList(),
    val lastUpdateRealtimeMs: Long = 0L,
    val lightMode: RadarLightMode = RadarLightMode.OFF,
    val isLightControlSupported: Boolean = false,
    val audioSnoozeState: RadarAudioSnoozeState = RadarAudioSnoozeState.INACTIVE,
    val source: RadarSource = RadarSource.NONE,
    val isAutoMode: Boolean = true,
    val isV2BondingRequired: Boolean = false,
    val v2BondingDeviceAddress: String? = null
)
