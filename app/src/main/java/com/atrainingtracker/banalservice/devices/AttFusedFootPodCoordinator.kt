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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.devices

import com.atrainingtracker.banalservice.odometry.AttFusedTimestampNormalizer
import com.atrainingtracker.banalservice.odometry.FootPodSpeedFreshnessTracker

/**
 * Cohesive live foot-pod (`DeviceType.RUN_SPEED`) fusion coordinator owned by
 * [AttFusedHorizontalController] (`REQ-FIL-086.1`, `REQ-FIL-086.2`, `REQ-FIL-086.4`, `ATT-10478`).
 *
 * Encapsulates foot-pod telemetry ingestion, bike-wheel precedence, grade-scaled EKF speed
 * variance updates, GNSS+IMU zero fault-veto queries, and indoor / GNSS-absent telemetry dispatch
 * without adding non-private methods to [AttFusedHorizontalController].
 */
internal class AttFusedFootPodCoordinator(
    private val timestampNormalizer: AttFusedTimestampNormalizer,
    private val host: AttFusedHorizontalController.HorizontalHost,
    private val isWheelFreshlyMoving: (Long) -> Boolean,
    private val isGnssImuCorroboratedMoving: (Long) -> Boolean,
    private val isIndoorOrUnanchored: () -> Boolean,
    private val applyEkfSpeedUpdate: (speedMps: Double, variance: Double, timestampMs: Long) -> Unit,
    private val applyEkfZupt: (timestampMs: Long) -> Unit,
    private val currentFreshGnssSpeedMps: (Long) -> Double = { Double.NaN }
) {
    internal val tracker = FootPodSpeedFreshnessTracker()

    fun onMeasurement(sensorId: Long, speedMps: Double, timestampMs: Long) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        val isPaused = host.isDistanceAccumulationPaused()
        val movingCorroborated = isGnssImuCorroboratedMoving(monoMs)
        val decision = tracker.recordSpeed(
            sensorId, speedMps, monoMs, isPaused, movingCorroborated,
            currentFreshGnssSpeedMps(monoMs), host.currentImuCadenceStridesPerMin()
        )
        if (isWheelFreshlyMoving(monoMs)) return
        when (decision.action) {
            FootPodSpeedFreshnessTracker.SpeedAction.ACCEPT -> {
                val speed = decision.effectiveSpeedMps
                val variance = FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(
                    host.currentVerticalSlopeFraction()
                )
                applyEkfSpeedUpdate(speed, variance, monoMs)
                if (isIndoorOrUnanchored()) {
                    val deltaM = if (isPaused) 0.0 else decision.fallbackDeltaDistanceMeters
                    val stopped = speed <= FootPodSpeedFreshnessTracker.SPEED_ZERO_THRESHOLD_MPS
                    host.onPublishIndoorFootPodTelemetry(speed, deltaM, stopped)
                }
                host.onMarkActive()
            }
            FootPodSpeedFreshnessTracker.SpeedAction.CONFIRMED_STOP -> {
                applyEkfZupt(monoMs)
                if (isIndoorOrUnanchored()) {
                    host.onPublishIndoorFootPodTelemetry(0.0, 0.0, isStopped = true)
                }
                host.onMarkActive()
            }
            FootPodSpeedFreshnessTracker.SpeedAction.FAULT_VETO,
            FootPodSpeedFreshnessTracker.SpeedAction.STALE_FLAT_DISTANCE,
            FootPodSpeedFreshnessTracker.SpeedAction.IGNORE -> Unit
        }
    }

    fun onDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        val delta = tracker.recordDistance(sensorId, accumulatedDistanceMeters, monoMs)
        if (delta <= 0.0 || host.isDistanceAccumulationPaused() || isWheelFreshlyMoving(monoMs)) return
        if (isIndoorOrUnanchored()) {
            val state = tracker.evaluateAt(monoMs, isDistancePaused = false, gnssImuCorroboratedMoving = false)
            val spd = if (state.isAnyFootPodFreshlyMoving) state.maxFreshFootPodSpeedMps else Double.NaN
            host.onPublishIndoorFootPodTelemetry(spd, delta, isStopped = false)
        }
    }

    fun onCadence(sensorId: Long, cadenceSpm: Double, timestampMs: Long) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        tracker.recordCadence(sensorId, cadenceSpm, monoMs)
    }

    fun onSensorRemoved(sensorId: Long) {
        tracker.removeSensor(sensorId)
        val nowMs = timestampNormalizer.currentMonotonicMs()
        if (isIndoorOrUnanchored() && !tracker.evaluateAt(nowMs).hasActiveFreshFootPod) {
            host.onIndoorFootPodDisconnected()
        }
    }

    fun evaluateAt(
        timestampMs: Long,
        gnssImuCorroboratedMoving: Boolean = isGnssImuCorroboratedMoving(timestampMs)
    ): FootPodSpeedFreshnessTracker.FootPodFreshnessState =
        tracker.evaluateAt(timestampMs, host.isDistanceAccumulationPaused(), gnssImuCorroboratedMoving)

    /**
     * Returns `true` when faulty zero/stalled foot-pod telemetry is vetoed under corroborated
     * GNSS+IMU running motion (`R1`, `REQ-FIL-086.4`). Normalizes wall-clock timestamps via
     * [AttFusedTimestampNormalizer.resolveWheelTimestampMs] to avoid wall-vs-monotonic clock skew.
     */
    fun isZeroVetoedAt(wallOrMonoNowMs: Long): Boolean {
        val monoMs = if (wallOrMonoNowMs > 0L) {
            timestampNormalizer.resolveWheelTimestampMs(wallOrMonoNowMs)
        } else {
            timestampNormalizer.currentMonotonicMs()
        }
        return evaluateAt(monoMs).isZeroVetoed
    }

    /** Returns `true` when an active foot pod provides fresh moving speed for indoor/treadmill mode (`R3`). */
    fun hasFreshIndoorSpeed(nowMs: Long = timestampNormalizer.currentMonotonicMs()): Boolean =
        tracker.evaluateAt(nowMs, host.isDistanceAccumulationPaused(), gnssImuCorroboratedMoving = false)
            .isAnyFootPodFreshlyMoving

    fun isGnssImuCorroboratedRunning(
        monoMs: Long,
        lastTrustedGnssTimestampMs: Long,
        lastTrustedGnssSpeedMps: Double,
        hasActiveRunFootstrike: Boolean,
        isRunningMode: Boolean
    ): Boolean {
        val ageMs = monoMs - lastTrustedGnssTimestampMs
        val gnssFresh = ageMs in 0L..FootPodSpeedFreshnessTracker.STALE_PACKET_TIMEOUT_MS
        val minSpd = FootPodSpeedFreshnessTracker.FAULT_VETO_MIN_GNSS_SPEED_MPS
        val gnssMoving = gnssFresh && lastTrustedGnssSpeedMps > minSpd
        val imuRunning = !host.isAccelerometerAtRest(monoMs) || hasActiveRunFootstrike || isRunningMode
        return !host.isIndoorMode() && gnssMoving && imuRunning
    }

    fun reset() = tracker.reset()
}
