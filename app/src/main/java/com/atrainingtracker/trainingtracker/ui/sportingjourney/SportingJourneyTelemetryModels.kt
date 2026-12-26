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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

/**
 * Hardware/fusion protocol category tracked across recorded workouts (`REQ-SPT-009.1`, `ATT-10077`).
 */
enum class SensorProtocolBucket {
    ANT_PLUS,
    BLUETOOTH_LE,
    ATT_FUSED
}

/**
 * Recorded telemetry channel categories audited across workout extrema (`REQ-SPT-009.1`, `ATT-10077`).
 */
enum class SensorChannelKind {
    HEART_RATE,
    POWER,
    CADENCE,
    BAROMETER,
    RADAR
}

/**
 * Coverage percentage of a single telemetry channel across recorded workouts (`REQ-SPT-009.1`).
 */
data class SensorChannelCoverage(
    val channel: SensorChannelKind,
    val workoutCount: Int,
    val coveragePct: Int
)

/**
 * Distinct hardware and fused sensors linked to workouts in the selected horizon and sport
 * (`REQ-SPT-009.1`, `ATT-10077`).
 */
data class SensorProtocolBreakdown(
    val antPlusDevices: Int = 0,
    val bleDevices: Int = 0,
    val attFusedDevices: Int = 0,
    val totalActiveDevices: Int = 0,
    val trackedDeviceSessions: Int = 0,
    val averageSensorsPerSession: Double = 0.0
) {
    val hasContent: Boolean
        get() = totalActiveDevices > 0
}

/**
 * Aggregated rear-view cycling radar safety metrics across recorded workouts (`REQ-SPT-009.1`).
 */
data class RadarSafetyTelemetry(
    val radarWorkoutsCount: Int = 0,
    val totalVehiclesTracked: Int = 0,
    val largeVehiclesTracked: Int = 0,
    val maxApproachSpeedMps: Double? = null
) {
    val hasContent: Boolean
        get() = radarWorkoutsCount > 0 && (totalVehiclesTracked > 0 || maxApproachSpeedMps != null)
}

/**
 * Non-gamified Technical Sensor Telemetry snapshot for *My Sporting Journey* (`REQ-SPT-009.1`).
 */
data class SportingSensorTelemetry(
    val totalWorkouts: Int = 0,
    val protocolBreakdown: SensorProtocolBreakdown = SensorProtocolBreakdown(),
    val channelCoverage: List<SensorChannelCoverage> = emptyList(),
    val multiSensorWorkoutsCount: Int = 0,
    val multiSensorCoveragePct: Int = 0,
    val averageChannelsPerSession: Double = 0.0,
    val radarTelemetry: RadarSafetyTelemetry? = null
) {
    val hasContent: Boolean
        get() = protocolBreakdown.hasContent ||
            channelCoverage.isNotEmpty() ||
            (radarTelemetry?.hasContent == true)
}

/**
 * Selectable longitudinal series rendered in the Physiology Evolution trend chart (`REQ-SPT-009.2`).
 */
enum class PhysiologyTrendMetric {
    AEROBIC_EFFICIENCY,
    HRV_RMSSD,
    HEART_RATE
}

/**
 * Single chronological bucket point for longitudinal physiology charts (`REQ-SPT-009.2`).
 *
 * @property bucketKey Month index (`1..12`) when [isMonthly] is true, or 4-digit calendar year.
 */
data class PhysiologyTrendPoint(
    val bucketKey: Int,
    val isMonthly: Boolean,
    val value: Double,
    val sampleCount: Int
)

/**
 * Outlier-resilient Y-axis domain bounds for Compose Canvas longitudinal plots (`design_guidelines.md §2.6`).
 */
data class PhysiologyYAxisBounds(
    val minValue: Double,
    val maxValue: Double
)

/**
 * Morning HRV RMSSD & Resting HR longitudinal baseline and shift (`REQ-SPT-009.2`).
 */
data class HrvReadinessEvolution(
    val sampleCount: Int = 0,
    val avgRmssdMs: Double = 0.0,
    val rmssdDeltaMs: Double? = null,
    val avgRestingHrBpm: Double? = null,
    val restingHrDeltaBpm: Double? = null,
    val rmssdSeries: List<PhysiologyTrendPoint> = emptyList()
) {
    val hasContent: Boolean
        get() = sampleCount > 0 && avgRmssdMs > 0.0
}

/**
 * Aerobic Efficiency (`EF`) longitudinal baseline, shift, optional decoupling, and optional
 * secondary Power-vs-Speed cohort preserved under `SportingSportFilter.ALL` (`REQ-SPT-009.2`, `REQ-SPT-011.2`).
 */
data class AerobicEfficiencyEvolution(
    val isPowerBased: Boolean = true,
    val sampleCount: Int = 0,
    val avgEf: Double = 0.0,
    val efDelta: Double? = null,
    val avgDecouplingPct: Double? = null,
    val series: List<PhysiologyTrendPoint> = emptyList(),
    val secondaryCohort: AerobicEfficiencyEvolution? = null
) {
    val hasContent: Boolean
        get() = sampleCount > 0 && avgEf.isFinite() && avgEf > 0.0
}

/**
 * Longitudinal cardiovascular and mechanical output summary (`REQ-SPT-009.2`).
 */
data class CardioOutputSummary(
    val hrTrackedCount: Int = 0,
    val avgHrBpm: Int? = null,
    val peakHrBpm: Int? = null,
    val powerTrackedCount: Int = 0,
    val avgPowerWatts: Int? = null,
    val peakPowerWatts: Int? = null,
    val speedTrackedCount: Int = 0,
    val avgSpeedMps: Double? = null,
    val hrSeries: List<PhysiologyTrendPoint> = emptyList()
) {
    val hasContent: Boolean
        get() = avgHrBpm != null || avgPowerWatts != null || avgSpeedMps != null
}

/**
 * Non-gamified Longitudinal Physiology Evolution aggregate for *My Sporting Journey* (`REQ-SPT-009.2`).
 */
data class SportingPhysiologyEvolution(
    val hrvReadiness: HrvReadinessEvolution? = null,
    val aerobicEfficiency: AerobicEfficiencyEvolution? = null,
    val cardioOutput: CardioOutputSummary? = null
) {
    val hasContent: Boolean
        get() = (hrvReadiness?.hasContent == true) ||
            (aerobicEfficiency?.hasContent == true) ||
            (cardioOutput?.hasContent == true)
}

/**
 * Pure metadata DTO describing a persisted sensor device for protocol aggregation (`REQ-PRO-050.1`).
 */
internal data class DeviceProtocolMeta(
    val deviceId: Long,
    val protocolBucket: SensorProtocolBucket
)

/**
 * Pure metadata DTO pairing a recorded workout ID with an active sensor device ID (`REQ-PRO-050.1`).
 */
internal data class ActiveDeviceLink(
    val workoutId: Long,
    val deviceId: Long
)

/**
 * Pure metadata DTO representing a single morning HRV readiness reading (`REQ-PRO-050.1`).
 */
internal data class HrvReadinessSample(
    val dateIso: String,
    val rmssdMs: Double?,
    val restingHrBpm: Int?,
    val artifactRatePct: Double?
)
