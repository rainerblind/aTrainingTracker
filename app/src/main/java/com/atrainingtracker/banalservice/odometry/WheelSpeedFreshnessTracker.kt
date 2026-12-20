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

package com.atrainingtracker.banalservice.odometry

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin physical wheel-speed freshness tracker (`REQ-FIL-070.1`, `REQ-FIL-070.3`, `ATT-9955`).
 * Uses a pre-allocated 8-slot table (zero hot-path heap allocations) guarded by one leaf lock.
 */
@Suppress("MagicNumber", "ReturnCount", "CyclomaticComplexMethod", "NestedBlockDepth", "LongMethod")
class WheelSpeedFreshnessTracker {

    enum class SpeedAction { ACCEPT, STALE_UPPER_BOUND, IGNORE }

    data class SpeedIngestionDecision(
        val action: SpeedAction, val effectiveSpeedMps: Double = Double.NaN, val notifyClassifierZero: Boolean = false
    )

    data class WheelFreshnessState(
        val isAnyWheelFreshlyMoving: Boolean = false, val hasStaleHeldWheel: Boolean = false,
        val isWheelConfirmedStationary: Boolean = false, val physicalUpperBoundSpeedMps: Double = Double.NaN,
        val shouldNotifyClassifierZero: Boolean = false, val maxFreshWheelSpeedMps: Double = 0.0,
        val hasAnyBrakingFrozenWheel: Boolean = false
    )

    data class ErtsWheelSeries(val speedsMps: DoubleArray, val distancesM: DoubleArray? = null)

    data class ErtsWheelSanitizationResult(
        val sanitizedSpeeds: DoubleArray,
        val confirmedStoppedMask: BooleanArray,
        val aggregatedDistancesM: DoubleArray? = null
    )

    private class SensorSlot(
        var active: Boolean = false, var sensorId: Long = DEFAULT_SENSOR_ID,
        var lastReportedSpeedMps: Double = 0.0, var lastPacketTimestampMs: Long = Long.MIN_VALUE,
        var lastRevTimestampMs: Long = Long.MIN_VALUE, var lastDistanceM: Double = Double.NaN,
        var lastTotalRevolutions: Double = Double.NaN, var hasDistanceOrRevTelemetry: Boolean = false,
        var staleNotifiedZero: Boolean = false
    ) {
        fun clear() {
            active = false; sensorId = DEFAULT_SENSOR_ID; lastReportedSpeedMps = 0.0
            lastPacketTimestampMs = Long.MIN_VALUE; lastRevTimestampMs = Long.MIN_VALUE
            lastDistanceM = Double.NaN; lastTotalRevolutions = Double.NaN
            hasDistanceOrRevTelemetry = false; staleNotifiedZero = false
        }
    }

    private val lock = Any()
    private val slots = Array(MAX_TRACKED_SENSORS) { SensorSlot() }

    fun recordDistance(sensorId: Long = DEFAULT_SENSOR_ID, accumulatedDistanceMeters: Double, timestampMs: Long) {
        if (!accumulatedDistanceMeters.isFinite() || accumulatedDistanceMeters < 0.0) return
        synchronized(lock) {
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.hasDistanceOrRevTelemetry = true
            slot.lastPacketTimestampMs = maxTs(slot.lastPacketTimestampMs, timestampMs)
            when {
                slot.lastDistanceM.isNaN() -> {
                    slot.lastDistanceM = accumulatedDistanceMeters
                    if (slot.lastRevTimestampMs == Long.MIN_VALUE) slot.lastRevTimestampMs = timestampMs
                }
                accumulatedDistanceMeters > slot.lastDistanceM + MIN_DISTANCE_ADVANCE_M -> {
                    slot.lastDistanceM = accumulatedDistanceMeters
                    slot.lastRevTimestampMs = maxTs(slot.lastRevTimestampMs, timestampMs)
                    slot.staleNotifiedZero = false
                }
                accumulatedDistanceMeters < slot.lastDistanceM - MIN_DISTANCE_ADVANCE_M -> {
                    slot.lastDistanceM = accumulatedDistanceMeters
                }
            }
        }
    }

    fun recordRevolutions(
        sensorId: Long = DEFAULT_SENSOR_ID, deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long
    ) {
        if (!deltaRevolutions.isFinite() || !totalRevolutions.isFinite()) return
        synchronized(lock) {
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.hasDistanceOrRevTelemetry = true
            slot.lastPacketTimestampMs = maxTs(slot.lastPacketTimestampMs, timestampMs)
            val adv = deltaRevolutions > MIN_REV_ADVANCE ||
                (!slot.lastTotalRevolutions.isNaN() && totalRevolutions > slot.lastTotalRevolutions + MIN_REV_ADVANCE)
            if (adv) {
                slot.lastRevTimestampMs = maxTs(slot.lastRevTimestampMs, timestampMs)
                slot.staleNotifiedZero = false
            } else if (slot.lastTotalRevolutions.isNaN() && slot.lastRevTimestampMs == Long.MIN_VALUE) {
                slot.lastRevTimestampMs = timestampMs
            }
            slot.lastTotalRevolutions = totalRevolutions
        }
    }

    @JvmOverloads
    fun recordSpeed(
        sensorId: Long = DEFAULT_SENSOR_ID, speedMps: Double, timestampMs: Long,
        circumferenceMeters: Double = DEFAULT_CIRCUMFERENCE_METERS,
        gnssSpeedMps: Double = Double.NaN
    ): SpeedIngestionDecision {
        if (!speedMps.isFinite() || speedMps < 0.0) return SpeedIngestionDecision(SpeedAction.IGNORE)
        synchronized(lock) {
            expireSilentSlotsLocked(timestampMs, excludeSensorId = sensorId)
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.lastPacketTimestampMs = maxTs(slot.lastPacketTimestampMs, timestampMs)
            val otherFresh = hasOtherFreshMovingSlotLocked(sensorId, timestampMs, circumferenceMeters, gnssSpeedMps)
            if (speedMps <= SPEED_ZERO_THRESHOLD_MPS) {
                slot.lastReportedSpeedMps = 0.0
                slot.staleNotifiedZero = true
                return if (otherFresh) SpeedIngestionDecision(SpeedAction.IGNORE)
                else SpeedIngestionDecision(SpeedAction.ACCEPT, 0.0)
            }
            val launchOrChanged = !slot.hasDistanceOrRevTelemetry || slot.lastRevTimestampMs == Long.MIN_VALUE ||
                slot.lastReportedSpeedMps <= SPEED_ZERO_THRESHOLD_MPS ||
                abs(speedMps - slot.lastReportedSpeedMps) > SPEED_CHANGE_EPSILON_MPS
            if (launchOrChanged) {
                slot.lastReportedSpeedMps = speedMps
                slot.lastRevTimestampMs = maxTs(slot.lastRevTimestampMs, timestampMs)
                slot.staleNotifiedZero = false
                return SpeedIngestionDecision(SpeedAction.ACCEPT, speedMps)
            }
            val elapsedSec = computeElapsedSec(timestampMs, slot.lastRevTimestampMs)
                ?: return SpeedIngestionDecision(SpeedAction.IGNORE)
            val brakingFrozen = isSlotBrakingFrozen(slot, timestampMs, gnssSpeedMps)
            if (!brakingFrozen && elapsedSec <= staleThresholdSec(speedMps, circumferenceMeters)) {
                return SpeedIngestionDecision(SpeedAction.ACCEPT, speedMps)
            }
            if (otherFresh) return SpeedIngestionDecision(SpeedAction.IGNORE)
            val vMax = if (brakingFrozen) {
                min(computeBrakingUpperBoundSpeed(elapsedSec, speedMps, circumferenceMeters), gnssSpeedMps)
            } else {
                computeUpperBoundSpeed(elapsedSec, circumferenceMeters)
            }
            val notifyZero = !slot.staleNotifiedZero
            if (notifyZero) slot.staleNotifiedZero = true
            return SpeedIngestionDecision(SpeedAction.STALE_UPPER_BOUND, vMax, notifyZero)
        }
    }

    @JvmOverloads
    fun evaluateAt(
        timestampMs: Long, circumferenceMeters: Double = DEFAULT_CIRCUMFERENCE_METERS,
        gnssSpeedMps: Double = Double.NaN
    ): WheelFreshnessState = synchronized(lock) {
        expireSilentSlotsLocked(timestampMs)
        var maxFreshSpeed = 0.0
        var hasAnyBrakingFrozen = false
        for (slot in slots) {
            if (!slot.active) continue
            if (isSlotBrakingFrozen(slot, timestampMs, gnssSpeedMps)) hasAnyBrakingFrozen = true
            if (isSlotFreshlyMoving(slot, timestampMs, circumferenceMeters, gnssSpeedMps)) {
                if (slot.lastReportedSpeedMps > maxFreshSpeed) maxFreshSpeed = slot.lastReportedSpeedMps
            }
        }
        if (maxFreshSpeed > 0.0) {
            return WheelFreshnessState(
                isAnyWheelFreshlyMoving = true,
                maxFreshWheelSpeedMps = maxFreshSpeed,
                hasAnyBrakingFrozenWheel = hasAnyBrakingFrozen
            )
        }
        var hasStaleHeld = false
        var hasExplicitZero = false
        var minUpperBound = Double.POSITIVE_INFINITY
        var notifyZero = false
        for (slot in slots) {
            if (!slot.active) continue
            if (slot.lastReportedSpeedMps <= SPEED_ZERO_THRESHOLD_MPS) {
                if (isPacketWithinWindow(timestampMs, slot.lastPacketTimestampMs)) hasExplicitZero = true
            } else if (slot.hasDistanceOrRevTelemetry) {
                val elapsed = computeElapsedSec(timestampMs, slot.lastRevTimestampMs)
                val thr = staleThresholdSec(slot.lastReportedSpeedMps, circumferenceMeters)
                val brakingFrozen = isSlotBrakingFrozen(slot, timestampMs, gnssSpeedMps)
                if (elapsed != null && (brakingFrozen || elapsed > thr)) {
                    hasStaleHeld = true
                    val bound = if (brakingFrozen) {
                        min(
                            computeBrakingUpperBoundSpeed(elapsed, slot.lastReportedSpeedMps, circumferenceMeters),
                            gnssSpeedMps
                        )
                    } else {
                        computeUpperBoundSpeed(elapsed, circumferenceMeters)
                    }
                    minUpperBound = min(minUpperBound, bound)
                    if (!slot.staleNotifiedZero) { slot.staleNotifiedZero = true; notifyZero = true }
                }
            }
        }
        WheelFreshnessState(
            isAnyWheelFreshlyMoving = false, hasStaleHeldWheel = hasStaleHeld,
            isWheelConfirmedStationary = hasStaleHeld || hasExplicitZero,
            physicalUpperBoundSpeedMps = if (hasStaleHeld) minUpperBound else Double.NaN,
            shouldNotifyClassifierZero = notifyZero,
            hasAnyBrakingFrozenWheel = hasAnyBrakingFrozen
        )
    }

    /** Idempotently clears a disconnected wheel sensor slot (`REQ-FIL-070.1`). */
    fun removeSensor(sensorId: Long) {
        synchronized(lock) { for (slot in slots) if (slot.active && slot.sensorId == sensorId) { slot.clear(); break } }
    }

    fun reset() = synchronized(lock) { for (slot in slots) slot.clear() }

    private fun getOrAllocSlotLocked(sensorId: Long, nowMs: Long): SensorSlot {
        var freeSlot: SensorSlot? = null
        var oldestSlot = slots[0]
        for (slot in slots) {
            if (slot.active && slot.sensorId == sensorId) return slot
            if (!slot.active && freeSlot == null) freeSlot = slot
            if (slot.lastPacketTimestampMs < oldestSlot.lastPacketTimestampMs) oldestSlot = slot
        }
        return (freeSlot ?: oldestSlot).apply {
            clear(); active = true; this.sensorId = sensorId; lastPacketTimestampMs = nowMs
        }
    }

    private fun expireSilentSlotsLocked(nowMs: Long, excludeSensorId: Long? = null) {
        for (slot in slots) {
            if (!slot.active || (excludeSensorId != null && slot.sensorId == excludeSensorId)) continue
            val pktMs = slot.lastPacketTimestampMs
            if (pktMs != Long.MIN_VALUE && nowMs > pktMs && (nowMs - pktMs) > MAX_STALE_HOLD_WINDOW_MS) slot.clear()
        }
    }

    private fun hasOtherFreshMovingSlotLocked(
        excludeId: Long, nowMs: Long, cM: Double, gnssSpeedMps: Double = Double.NaN
    ): Boolean = slots.any { it.active && it.sensorId != excludeId && isSlotFreshlyMoving(it, nowMs, cM, gnssSpeedMps) }

    private fun isSlotBrakingFrozen(slot: SensorSlot, nowMs: Long, gnssSpeedMps: Double): Boolean {
        if (!slot.hasDistanceOrRevTelemetry || slot.lastReportedSpeedMps <= SPEED_ZERO_THRESHOLD_MPS) return false
        if (!gnssSpeedMps.isFinite() || gnssSpeedMps < 0.0) return false
        val elapsedSec = computeElapsedSec(nowMs, slot.lastRevTimestampMs) ?: return false
        if (elapsedSec < BRAKING_FREEZE_MIN_SEC) return false
        val held = slot.lastReportedSpeedMps
        return gnssSpeedMps < held - BRAKING_GNSS_MARGIN_MPS && gnssSpeedMps <= held * BRAKING_GNSS_RATIO
    }

    private fun isSlotFreshlyMoving(
        slot: SensorSlot, nowMs: Long, cM: Double, gnssSpeedMps: Double = Double.NaN
    ): Boolean {
        if (slot.lastReportedSpeedMps <= SPEED_ZERO_THRESHOLD_MPS) return false
        if (!slot.hasDistanceOrRevTelemetry) return isPacketWithinWindow(nowMs, slot.lastPacketTimestampMs)
        if (isSlotBrakingFrozen(slot, nowMs, gnssSpeedMps)) return false
        val elapsedSec = computeElapsedSec(nowMs, slot.lastRevTimestampMs) ?: return false
        return elapsedSec <= staleThresholdSec(slot.lastReportedSpeedMps, cM)
    }

    companion object {
        const val DEFAULT_CIRCUMFERENCE_METERS = WheelCircumferenceCalibrator.DEFAULT_CIRCUMFERENCE_METERS
        const val MIN_CIRCUMFERENCE_METERS = 1.0
        const val MAX_CIRCUMFERENCE_METERS = 3.5
        const val STALE_FLOOR_SEC = 1.15
        const val MAX_STALE_HOLD_WINDOW_SEC = 5.0
        const val MAX_STALE_HOLD_WINDOW_MS = 5_000L
        const val STALE_PERIOD_MULTIPLIER = 1.5
        const val SPEED_ZERO_THRESHOLD_MPS = 0.05
        const val SPEED_CHANGE_EPSILON_MPS = 1e-3
        const val STANDSTILL_DECAY_CUTOFF_MPS = 0.50
        const val WHEEL_STOPPED_MAX_GNSS_SPEED_MPS = 0.60
        const val BRAKING_FREEZE_MIN_SEC = 1.0
        const val BRAKING_GNSS_MARGIN_MPS = 0.25
        const val BRAKING_GNSS_RATIO = 0.82
        const val MIN_DISTANCE_ADVANCE_M = 1e-3
        const val MIN_REV_ADVANCE = 1e-4
        const val MAX_TRACKED_SENSORS = 8
        const val DEFAULT_SENSOR_ID = 0L

        @JvmStatic
        fun sanitizeCircumference(cM: Double): Double =
            if (cM.isFinite() && cM in MIN_CIRCUMFERENCE_METERS..MAX_CIRCUMFERENCE_METERS) cM
            else DEFAULT_CIRCUMFERENCE_METERS

        @JvmStatic
        fun staleThresholdSec(vHeldMps: Double, cM: Double = DEFAULT_CIRCUMFERENCE_METERS): Double =
            if (!vHeldMps.isFinite() || vHeldMps <= SPEED_ZERO_THRESHOLD_MPS) STALE_FLOOR_SEC
            else (STALE_PERIOD_MULTIPLIER * sanitizeCircumference(cM) / vHeldMps)
                .coerceIn(STALE_FLOOR_SEC, MAX_STALE_HOLD_WINDOW_SEC)

        @JvmStatic
        fun computeUpperBoundSpeed(elapsedSec: Double, cM: Double = DEFAULT_CIRCUMFERENCE_METERS): Double {
            if (!elapsedSec.isFinite() || elapsedSec <= 0.0) return Double.POSITIVE_INFINITY
            val vMax = sanitizeCircumference(cM) / elapsedSec
            return if (vMax <= STANDSTILL_DECAY_CUTOFF_MPS) 0.0 else vMax
        }

        /** Constant-deceleration `< 1 rev` braking speed bound (`REQ-FIL-091.1`, `ATT-10630`). */
        @JvmStatic
        @JvmOverloads
        fun computeBrakingUpperBoundSpeed(
            elapsedSec: Double,
            heldSpeedMps: Double,
            cM: Double = DEFAULT_CIRCUMFERENCE_METERS
        ): Double {
            val validElapsed = elapsedSec.isFinite() && elapsedSec > 0.0
            val validC = cM.isFinite() && cM > 0.0
            if (!validElapsed || !validC) return 0.0
            val safeC = sanitizeCircumference(cM)
            val safeHeld = if (heldSpeedMps.isFinite() && heldSpeedMps > 0.0) heldSpeedMps else 0.0
            val raw = min(safeC / elapsedSec, max(0.0, 2.0 * safeC / elapsedSec - safeHeld))
            return if (raw <= STANDSTILL_DECAY_CUTOFF_MPS) 0.0 else raw
        }

        /** Open-sky GNSS-corroborated sharp or staggered dual-wheel braking check (`REQ-FIL-091.2`, `ATT-10630`). */
        @JvmStatic
        fun isCorroboratedBraking(gnssSpeed: Double, wheelSpeed: Double, hasAnyFrozen: Boolean): Boolean {
            val valid = gnssSpeed.isFinite() && gnssSpeed >= 0.0 && wheelSpeed.isFinite()
            if (!valid || wheelSpeed <= SPEED_ZERO_THRESHOLD_MPS) return false
            val sharp = gnssSpeed < wheelSpeed - 0.50 && gnssSpeed <= wheelSpeed * 0.82
            val staggered = hasAnyFrozen && gnssSpeed < wheelSpeed - BRAKING_GNSS_MARGIN_MPS &&
                gnssSpeed <= wheelSpeed * 0.88
            return sharp || staggered
        }

        @JvmStatic @JvmOverloads
        fun sanitizeErtsWheelSpeeds(
            timestampsMs: LongArray, wheelSpeeds: DoubleArray, wheelDistances: DoubleArray? = null,
            gnssSpeeds: DoubleArray? = null, pauseGapMask: BooleanArray? = null,
            circumferenceMeters: Double = DEFAULT_CIRCUMFERENCE_METERS
        ): ErtsWheelSanitizationResult = ErtsWheelSpeedSanitizer.sanitize(
            timestampsMs, wheelSpeeds, wheelDistances, gnssSpeeds, pauseGapMask, circumferenceMeters
        )

        @JvmStatic @JvmOverloads
        fun aggregateErtsWheelSeries(
            timestampsMs: LongArray, seriesList: List<ErtsWheelSeries>,
            gnssSpeeds: DoubleArray? = null, pauseGapMask: BooleanArray? = null,
            circumferenceMeters: Double = DEFAULT_CIRCUMFERENCE_METERS
        ): ErtsWheelSanitizationResult = ErtsWheelSpeedSanitizer.aggregate(
            timestampsMs, seriesList, gnssSpeeds, pauseGapMask, circumferenceMeters
        )

        private fun computeElapsedSec(nowMs: Long, refMs: Long): Double? {
            if (refMs == Long.MIN_VALUE) return null
            val diffMs = nowMs - refMs
            if (diffMs < -MAX_STALE_HOLD_WINDOW_MS) return null
            return if (diffMs <= 0L) 0.0 else diffMs / 1000.0
        }

        private fun isPacketWithinWindow(nowMs: Long, pktMs: Long): Boolean =
            pktMs != Long.MIN_VALUE && abs(nowMs - pktMs) <= MAX_STALE_HOLD_WINDOW_MS

        private fun maxTs(a: Long, b: Long): Long = if (a == Long.MIN_VALUE) b else max(a, b)
    }
}
