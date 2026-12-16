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

/**
 * Pure-JVM `O(1)` streaming calculator for post-workout [RadarTrafficSummary] statistics
 * (`REQ-RAD-005.2.1`–`REQ-RAD-005.2.3`, `ATT-10551`).
 *
 * Uses a 1-sample lookahead buffer so isolated uncorroborated high-speed glitches (`>= 35.0 m/s`
 * flanked by `< 15.0 m/s`, with missing start/end boundary neighbors treated as `0.0`) are rejected
 * consistently for speed maxima and `highThreatPassCount`.
 */
internal class RadarTrafficSummaryCalculator(
    private val closePassThresholdM: Float = DEFAULT_CLOSE_PASS_THRESHOLD_M
) {
    private var hasRadar: Boolean = false
    private var maxVehicles: Int = 0
    private var maxApproachSpeed: Double = 0.0
    private var maxAbsoluteSpeed: Double = 0.0
    private var highThreatCount: Int = 0
    private var minPassingDist: Double? = null
    private var closePasses: Int = 0
    private var maxLargeVehicles: Int = 0
    private var prevVehicles: Int = 0
    private var currentOvertakeMinPassDist: Double? = null
    private var currentOvertakeMaxApproachSpeed: Double = 0.0
    private var consecutiveClearTicks: Int = 0
    private var prevRawSpeed: Double = 0.0
    private var pendingSample: WorkoutSampleRecord? = null

    /** Feeds the next chronological 1-Hz [WorkoutSampleRecord] into the streaming calculator. */
    fun accept(sample: WorkoutSampleRecord) {
        val nextRawSpeed = resolvePlausibleRawSpeed(sample)
        pendingSample?.let { pending ->
            processSample(pending, prevRawSpeed, nextRawSpeed)
            prevRawSpeed = resolvePlausibleRawSpeed(pending)
        }
        pendingSample = sample
    }

    /** Flushes the trailing buffered sample (with missing neighbor = `0.0`) and builds [RadarTrafficSummary]. */
    fun finish(totalDistanceM: Double, activeTimeSec: Long): RadarTrafficSummary? {
        pendingSample?.let { last ->
            processSample(last, prevRawSpeed, 0.0)
            pendingSample = null
        }
        if (currentOvertakeMinPassDist != null && currentOvertakeMinPassDist!! < closePassThresholdM) closePasses++
        if (!hasRadar || maxVehicles <= 0) return null

        val distanceKm = totalDistanceM / METERS_PER_KILOMETER
        val vehiclesPerKm = if (distanceKm > 0.0) maxVehicles / distanceKm else 0.0
        val durationHours = activeTimeSec / SECONDS_PER_HOUR
        val vehiclesPerHour = if (durationHours > 0.0) maxVehicles / durationHours else 0.0

        return RadarTrafficSummary(
            totalVehicles = maxVehicles,
            vehiclesPerKm = vehiclesPerKm,
            vehiclesPerHour = vehiclesPerHour,
            maxApproachSpeedMps = maxApproachSpeed,
            maxVehicleSpeedMps = if (maxAbsoluteSpeed > 0.0) maxAbsoluteSpeed else maxApproachSpeed,
            highThreatPassCount = highThreatCount,
            closePassCount = closePasses,
            minPassingDistanceM = minPassingDist,
            heavyVehicleCount = maxLargeVehicles
        )
    }

    private fun processSample(sample: WorkoutSampleRecord, prevRaw: Double, nextRaw: Double) {
        if (hasAnyRadarField(sample)) hasRadar = true
        updatePassingDistance(sample.radarPassingDistanceM)
        updateSpeedAndCarry(sample, prevRaw, nextRaw)
        updateVehicleCounts(sample)
    }

    private fun hasAnyRadarField(sample: WorkoutSampleRecord): Boolean {
        if (sample.radarVehicleCount != null || sample.radarThreatCount != null) return true
        return sample.radarPassingDistanceM != null || sample.radarApproachSpeedMps != null
    }

    private fun updatePassingDistance(passDist: Double?) {
        if (passDist == null || !passDist.isFinite()) return
        if (passDist < 0.0 || passDist > MAX_PLAUSIBLE_PASSING_LATERAL_M) return
        if (minPassingDist == null || passDist < minPassingDist!!) minPassingDist = passDist
        if (currentOvertakeMinPassDist == null || passDist < currentOvertakeMinPassDist!!) {
            currentOvertakeMinPassDist = passDist
        }
    }

    private fun updateSpeedAndCarry(sample: WorkoutSampleRecord, prevRaw: Double, nextRaw: Double) {
        val currRaw = resolvePlausibleRawSpeed(sample)
        val isIsolatedSpike = currRaw >= ISOLATED_SPIKE_THRESHOLD_MPS &&
            prevRaw < FAST_APPROACHING_SPEED_MPS && nextRaw < FAST_APPROACHING_SPEED_MPS
        val effectiveSpd = if (isIsolatedSpike) 0.0 else currRaw

        if (effectiveSpd > 0.0) {
            if (effectiveSpd > maxApproachSpeed) maxApproachSpeed = effectiveSpd
            recordAbsoluteSpeed(sample.speedMps, effectiveSpd)
            if (effectiveSpd > currentOvertakeMaxApproachSpeed) currentOvertakeMaxApproachSpeed = effectiveSpd
            consecutiveClearTicks = 0
        } else if ((sample.radarThreatCount ?: 0) == 0) {
            if (++consecutiveClearTicks > HIGH_THREAT_CLEAR_CARRY_TICKS) currentOvertakeMaxApproachSpeed = 0.0
        } else {
            consecutiveClearTicks = 0
        }
    }

    private fun recordAbsoluteSpeed(riderSpd: Double?, effectiveSpd: Double) {
        if (riderSpd == null || !riderSpd.isFinite() || riderSpd < 0.0) return
        val absSpd = riderSpd + effectiveSpd
        if (absSpd > maxAbsoluteSpeed) maxAbsoluteSpeed = absSpd
    }

    private fun updateVehicleCounts(sample: WorkoutSampleRecord) {
        sample.radarVehicleCount?.let { count ->
            if (count > prevVehicles) {
                val overtakeMinDist = currentOvertakeMinPassDist
                if (overtakeMinDist != null && overtakeMinDist < closePassThresholdM) closePasses++
                if (currentOvertakeMaxApproachSpeed >= FAST_APPROACHING_SPEED_MPS) highThreatCount++
                currentOvertakeMinPassDist = null; currentOvertakeMaxApproachSpeed = 0.0
                consecutiveClearTicks = 0; prevVehicles = count
            }
            if (count > maxVehicles) maxVehicles = count
        }
        sample.radarLargeVehicleCount?.let { count -> if (count > maxLargeVehicles) maxLargeVehicles = count }
    }

    private fun resolvePlausibleRawSpeed(sample: WorkoutSampleRecord): Double {
        val raw = sample.radarApproachSpeedMps ?: return 0.0
        return if (raw.isFinite() && raw >= 0.0 && raw <= MAX_PLAUSIBLE_APPROACH_SPEED_MPS) raw else 0.0
    }

    companion object {
        const val DEFAULT_CLOSE_PASS_THRESHOLD_M = 1.5f
        const val FAST_APPROACHING_SPEED_MPS = 15.0
        const val ISOLATED_SPIKE_THRESHOLD_MPS = 35.0
        const val MAX_PLAUSIBLE_APPROACH_SPEED_MPS = 55.0
        const val MAX_PLAUSIBLE_PASSING_LATERAL_M = 4.0
        const val HIGH_THREAT_CLEAR_CARRY_TICKS = 4
        private const val METERS_PER_KILOMETER = 1000.0
        private const val SECONDS_PER_HOUR = 3600.0
    }
}
