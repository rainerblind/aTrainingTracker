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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Pure-JVM stateful tracker for BLE Cycling Speed and Cadence (0x2A5B) and Cycling Power (0x2A63)
 * wheel and crank revolution notifications (`REQ-SET-124`, `REQ-SEN-042`, `REQ-SEN-048`).
 *
 * Encapsulates unsigned counter deltas (`UINT32` wheel revolutions, `UINT16` crank revolutions),
 * unsigned `UINT16` event-time rollover arithmetic `(eventTime - lastEventTime) and 0xFFFFL`,
 * elapsed-time smooth wheel braking decay (`DECAYED`) with `2.5 s` standstill zeroing alongside
 * identical-timestamp coasting fallback after [maxIdenticalTicks] packets, per-packet incremental
 * wheel distance deltas with physical plausibility filtering (`0.0..70.0` m/s, `revDiff <= 10_000`),
 * and crank cadence plausibility filtering (`0.0..250.0` rpm). Public state transitions are
 * serialized under a leaf-only monitor (`@Synchronized`) so Binder-thread `unregisterSensors()`
 * resets cannot race with Main-Looper notification callbacks.
 */
class CscRevolutionTracker @JvmOverloads constructor(
    private val wheelTimeResolution: Int,
    private val crankTimeResolution: Int = DEFAULT_CRANK_TIME_RESOLUTION,
    private val maxIdenticalTicks: Int = DEFAULT_MAX_IDENTICAL_TICKS
) {

    init {
        require(wheelTimeResolution > 0) { "wheelTimeResolution must be positive: $wheelTimeResolution" }
        require(crankTimeResolution > 0) { "crankTimeResolution must be positive: $crankTimeResolution" }
        require(maxIdenticalTicks > 0) { "maxIdenticalTicks must be positive: $maxIdenticalTicks" }
    }

    enum class WheelStatus {
        INITIAL_BASELINE,
        COMPUTED,
        DECAYED,
        IDENTICAL_TICK_ZEROED,
        IGNORED_OUT_OF_RANGE,
        NO_UPDATE
    }

    data class WheelUpdate(
        val status: WheelStatus,
        val speedMps: Double = 0.0,
        val paceSpm: Double? = null,
        val distanceMeters: Double = 0.0,
        val revDiff: Long = 0L,
        val deltaDistanceMeters: Double = 0.0,
        val timeDiff: Long = 0L,
        val eventTimestampMonoMs: Long = NO_EVENT_TIMESTAMP
    )

    enum class CrankStatus {
        INITIAL_BASELINE,
        COMPUTED,
        IDENTICAL_TICK_ZEROED,
        IGNORED_OUT_OF_RANGE,
        NO_UPDATE
    }

    data class CrankUpdate(
        val status: CrankStatus,
        val cadenceRpm: Double = 0.0,
        val revDiff: Long = 0L,
        val timeDiff: Long = 0L
    )

    private var lastWheelRevolutionsValid = false
    private var lastCrankRevolutionsValid = false
    private var initWheelRevolutions = 0L
    private var lastWheelRevolutions = 0L
    private var lastWheelEventTime = 0L
    private var lastCrankRevolutions = 0L
    private var lastCrankEventTime = 0L
    private var identicalWheelTime = 0
    private var identicalCrankTime = 0
    private var lastWheelSpeedMps = 0.0
    private var lastWheelRevPeriodSec = 0.0
    private var lastPublishedWheelSpeedMps = 0.0
    private var lastWheelMotionTimestampMs = NO_TIMESTAMP
    private var activeDecayStartSec = NO_DECAY_START_SEC
    private var activeDecayHasZeroRevProof = false
    private var lastWheelPacketTimestampMs = NO_TIMESTAMP
    private var expectedPacketIntervalSec = DEFAULT_PACKET_INTERVAL_SEC
    private var wheelClockInitialized = false
    private var unwrappedWheelEventTimeMs = 0.0
    private var wheelClockOffsetMs = 0.0
    private var lastAlignedEventMonoMs = NO_EVENT_TIMESTAMP

    /**
     * Evaluates a wheel revolution notification sample and updates baseline state unconditionally.
     */
    @Synchronized
    @JvmOverloads
    fun processWheel(
        cumulativeWheelRevolutions: Long,
        wheelEventTime: Long,
        calibrationFactor: Double,
        nowMs: Long = defaultClockMs()
    ): WheelUpdate {
        val maskedRevs = cumulativeWheelRevolutions and UINT32_MASK
        val maskedTime = wheelEventTime and UINT16_MASK

        val result = if (!lastWheelRevolutionsValid) {
            initWheelRevolutions = maskedRevs
            identicalWheelTime = 0
            clearWheelDecayState()
            resetWheelPacketCadence(nowMs)
            initWheelClockAligner(nowMs)
            WheelUpdate(status = WheelStatus.INITIAL_BASELINE)
        } else {
            // UINT16 modular subtraction preserves the sample across 32s (2048 Hz) / 64s (1024 Hz) timer rollovers.
            val timeDiff = (maskedTime - lastWheelEventTime) and UINT16_MASK
            if (timeDiff > 0L) {
                identicalWheelTime = 0
                computeWheelDelta(maskedRevs, timeDiff, calibrationFactor, nowMs)
            } else {
                val revDiff = (maskedRevs - lastWheelRevolutions) and UINT32_MASK
                handleIdenticalWheelTime(revDiff, calibrationFactor, nowMs)
            }
        }

        lastWheelRevolutions = maskedRevs
        lastWheelEventTime = maskedTime
        lastWheelRevolutionsValid = true
        return result
    }

    /**
     * Evaluates elapsed-time wheel braking decay without consuming a BLE packet, allowing drivers
     * to decay and zero speed cleanly if notifications stop arriving (`REQ-SEN-048.3`).
     */
    @Synchronized
    @JvmOverloads
    fun evaluateWheelDecay(
        calibrationFactor: Double,
        nowMs: Long = defaultClockMs()
    ): WheelUpdate {
        val dtElapsedMs = if (lastWheelRevolutionsValid && hasActiveWheelMotionState()) {
            nowMs - lastWheelMotionTimestampMs
        } else {
            -1L
        }
        return if (dtElapsedMs < MIN_ELAPSED_CLOCK_ADVANCE_MS) {
            WheelUpdate(status = WheelStatus.NO_UPDATE)
        } else {
            evaluateActiveWheelDecayLocked(calibrationFactor, dtElapsedMs, usePacketCadenceGrace = true)
        }
    }

    /**
     * Returns the recommended delay in milliseconds until the next wheel decay evaluation,
     * or [NO_DECAY_TIMER_MS] when the wheel is stationary or uninitialized.
     */
    @Synchronized
    @JvmOverloads
    fun nextWheelDecayDelayMs(nowMs: Long = defaultClockMs()): Long =
        if (!lastWheelRevolutionsValid || !hasActiveWheelMotionState()) {
            NO_DECAY_TIMER_MS
        } else {
            val dtElapsedMs = nowMs - lastWheelMotionTimestampMs
            val decayStartMs = ceil(resolveStalledDecayStartSec() * MILLIS_PER_SECOND).toLong()
            val zeroTimeoutMs = (ZERO_TIMEOUT_SEC * MILLIS_PER_SECOND).toLong()
            when {
                dtElapsedMs < 0L -> DECAY_TICK_INTERVAL_MS
                dtElapsedMs >= zeroTimeoutMs -> 0L
                dtElapsedMs < decayStartMs -> min(
                    zeroTimeoutMs - dtElapsedMs,
                    max(decayStartMs - dtElapsedMs + 1L, DECAY_TICK_INTERVAL_MS)
                )
                else -> min(DECAY_TICK_INTERVAL_MS, zeroTimeoutMs - dtElapsedMs)
            }
        }

    private fun computeWheelDelta(
        maskedRevs: Long,
        timeDiff: Long,
        calibrationFactor: Double,
        nowMs: Long
    ): WheelUpdate {
        val revDiff = (maskedRevs - lastWheelRevolutions) and UINT32_MASK
        val deltaDistanceMeters = if (revDiff == 0L) 0.0 else calibrationFactor * revDiff
        val speedMps = deltaDistanceMeters * wheelTimeResolution / timeDiff
        if (!isWheelSamplePlausible(calibrationFactor, revDiff, deltaDistanceMeters, speedMps)) {
            initWheelRevolutions = maskedRevs
            clearWheelDecayState()
            resetWheelPacketCadence(nowMs)
            clearWheelClockAligner()
            return WheelUpdate(
                status = WheelStatus.IGNORED_OUT_OF_RANGE,
                speedMps = speedMps,
                deltaDistanceMeters = 0.0,
                revDiff = revDiff,
                timeDiff = timeDiff
            )
        }
        recordWheelPacketArrival(nowMs)
        if (revDiff > 0L && speedMps > 0.0) {
            lastWheelSpeedMps = speedMps
            lastPublishedWheelSpeedMps = speedMps
            lastWheelRevPeriodSec = (timeDiff.toDouble() / wheelTimeResolution) / revDiff.toDouble()
            lastWheelMotionTimestampMs = nowMs
            activeDecayStartSec = NO_DECAY_START_SEC
            activeDecayHasZeroRevProof = false
        } else {
            clearWheelDecayState()
        }
        val eventTimestampMonoMs = advanceWheelClockAligner(timeDiff, nowMs)
        val paceSpm = if (revDiff != 0L && speedMps > 0.0) 1.0 / speedMps else null
        val totalRevs = (maskedRevs - initWheelRevolutions) and UINT32_MASK
        val distanceMeters = if (totalRevs == 0L) 0.0 else calibrationFactor * totalRevs
        return WheelUpdate(
            status = WheelStatus.COMPUTED,
            speedMps = speedMps,
            paceSpm = paceSpm,
            distanceMeters = distanceMeters,
            revDiff = revDiff,
            deltaDistanceMeters = deltaDistanceMeters,
            timeDiff = timeDiff,
            eventTimestampMonoMs = eventTimestampMonoMs
        )
    }

    private fun handleIdenticalWheelTime(
        revDiff: Long,
        calibrationFactor: Double,
        nowMs: Long
    ): WheelUpdate {
        identicalWheelTime++
        if (revDiff == 0L) {
            recordWheelPacketArrival(nowMs)
        }
        val dtElapsedMs = if (revDiff == 0L && hasActiveWheelMotionState()) {
            nowMs - lastWheelMotionTimestampMs
        } else {
            -1L
        }
        return when {
            revDiff > 0L -> WheelUpdate(status = WheelStatus.NO_UPDATE)
            dtElapsedMs >= MIN_ELAPSED_CLOCK_ADVANCE_MS ->
                evaluateActiveWheelDecayLocked(calibrationFactor, dtElapsedMs, usePacketCadenceGrace = false)
            identicalWheelTime >= maxIdenticalTicks -> {
                clearWheelDecayState()
                WheelUpdate(status = WheelStatus.IDENTICAL_TICK_ZEROED, speedMps = 0.0, paceSpm = null)
            }
            else -> WheelUpdate(status = WheelStatus.NO_UPDATE)
        }
    }

    private fun evaluateActiveWheelDecayLocked(
        calibrationFactor: Double,
        dtElapsedMs: Long,
        usePacketCadenceGrace: Boolean
    ): WheelUpdate {
        val dtElapsedSec = dtElapsedMs / MILLIS_PER_SECOND
        val decayStartSec = when {
            activeDecayStartSec >= 0.0 -> activeDecayStartSec
            usePacketCadenceGrace -> resolveStalledDecayStartSec()
            else -> lastWheelRevPeriodSec * DECAY_START_PERIOD_MULTIPLIER
        }
        val applyZeroRevUpperBound = !usePacketCadenceGrace || activeDecayHasZeroRevProof
        return when {
            dtElapsedSec >= ZERO_TIMEOUT_SEC -> snapWheelSpeedToZeroLocked()
            dtElapsedSec <= decayStartSec || !calibrationFactor.isFinite() || calibrationFactor <= 0.0 ->
                WheelUpdate(status = WheelStatus.NO_UPDATE)
            else -> computeTaperedDecayUpdateLocked(
                calibrationFactor, dtElapsedSec, decayStartSec, applyZeroRevUpperBound
            )
        }
    }

    private fun resolveStalledDecayStartSec(): Double {
        if (activeDecayStartSec >= 0.0) return activeDecayStartSec
        val revGrace = lastWheelRevPeriodSec * DECAY_START_PERIOD_MULTIPLIER
        val packetGrace = (expectedPacketIntervalSec * PACKET_CADENCE_JITTER_MULTIPLIER)
            .coerceIn(MIN_STALLED_DECAY_GRACE_SEC, MAX_STALLED_DECAY_GRACE_SEC)
        return max(revGrace, packetGrace)
    }

    private fun recordWheelPacketArrival(nowMs: Long) {
        if (nowMs < 0L) return
        if (lastWheelPacketTimestampMs != NO_TIMESTAMP && nowMs > lastWheelPacketTimestampMs) {
            val dtPacketSec = (nowMs - lastWheelPacketTimestampMs) / MILLIS_PER_SECOND
            if (dtPacketSec in MIN_OBSERVED_PACKET_INTERVAL_SEC..MAX_OBSERVED_PACKET_INTERVAL_SEC) {
                expectedPacketIntervalSec = (PACKET_INTERVAL_EWMA_ALPHA * dtPacketSec +
                    (1.0 - PACKET_INTERVAL_EWMA_ALPHA) * expectedPacketIntervalSec)
                    .coerceIn(MIN_TRACKED_PACKET_INTERVAL_SEC, MAX_TRACKED_PACKET_INTERVAL_SEC)
            }
        }
        lastWheelPacketTimestampMs = nowMs
    }

    private fun resetWheelPacketCadence(nowMs: Long = NO_TIMESTAMP) {
        expectedPacketIntervalSec = DEFAULT_PACKET_INTERVAL_SEC
        lastWheelPacketTimestampMs = if (nowMs >= 0L) nowMs else NO_TIMESTAMP
    }

    private fun computeTaperedDecayUpdateLocked(
        calibrationFactor: Double,
        dtElapsedSec: Double,
        decayStartSec: Double,
        applyZeroRevUpperBound: Boolean
    ): WheelUpdate {
        val rawUpper = if (applyZeroRevUpperBound) {
            min(lastWheelSpeedMps, calibrationFactor / dtElapsedSec)
        } else {
            lastWheelSpeedMps
        }
        val decayWindowSec = ZERO_TIMEOUT_SEC - decayStartSec
        val progress = if (decayWindowSec > 0.0) {
            ((dtElapsedSec - decayStartSec) / decayWindowSec).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val taper = 1.0 - progress * progress
        val decayedSpeed = min(lastPublishedWheelSpeedMps, rawUpper * taper)
        return if (decayedSpeed < MIN_DECAYED_SPEED_MPS) {
            snapWheelSpeedToZeroLocked()
        } else {
            lastPublishedWheelSpeedMps = decayedSpeed
            if (activeDecayStartSec < 0.0) activeDecayStartSec = decayStartSec
            if (applyZeroRevUpperBound) activeDecayHasZeroRevProof = true
            WheelUpdate(
                status = WheelStatus.DECAYED,
                speedMps = decayedSpeed,
                paceSpm = 1.0 / decayedSpeed
            )
        }
    }

    private fun snapWheelSpeedToZeroLocked(): WheelUpdate {
        clearWheelDecayState()
        identicalWheelTime = maxIdenticalTicks
        return WheelUpdate(status = WheelStatus.IDENTICAL_TICK_ZEROED, speedMps = 0.0, paceSpm = null)
    }

    private fun hasActiveWheelMotionState(): Boolean =
        lastWheelMotionTimestampMs != NO_TIMESTAMP && lastWheelSpeedMps > 0.0 && lastWheelRevPeriodSec > 0.0

    private fun clearWheelDecayState() {
        lastWheelSpeedMps = 0.0
        lastWheelRevPeriodSec = 0.0
        lastPublishedWheelSpeedMps = 0.0
        lastWheelMotionTimestampMs = NO_TIMESTAMP
        activeDecayStartSec = NO_DECAY_START_SEC
        activeDecayHasZeroRevProof = false
    }

    private fun initWheelClockAligner(nowMs: Long) {
        if (nowMs >= 0L) {
            wheelClockInitialized = true
            unwrappedWheelEventTimeMs = 0.0
            wheelClockOffsetMs = nowMs.toDouble()
            lastAlignedEventMonoMs = nowMs
        } else {
            clearWheelClockAligner()
        }
    }

    private fun clearWheelClockAligner() {
        wheelClockInitialized = false
        unwrappedWheelEventTimeMs = 0.0
        wheelClockOffsetMs = 0.0
        lastAlignedEventMonoMs = NO_EVENT_TIMESTAMP
    }

    private fun advanceWheelClockAligner(timeDiff: Long, nowMs: Long): Long = when {
        nowMs < 0L -> NO_EVENT_TIMESTAMP
        !wheelClockInitialized -> {
            initWheelClockAligner(nowMs)
            lastAlignedEventMonoMs
        }
        else -> {
            val dtHwMs = (timeDiff.toDouble() * MILLIS_PER_SECOND) / wheelTimeResolution.toDouble()
            unwrappedWheelEventTimeMs += dtHwMs
            val obsOffset = nowMs.toDouble() - unwrappedWheelEventTimeMs
            val offsetDiff = obsOffset - wheelClockOffsetMs
            if (abs(offsetDiff) > MAX_CLOCK_OFFSET_JUMP_MS || offsetDiff < 0.0) {
                wheelClockOffsetMs = obsOffset
            } else {
                val maxUpwardDrift = (dtHwMs / MILLIS_PER_SECOND) * MAX_CLOCK_DRIFT_MS_PER_SEC
                wheelClockOffsetMs += min(offsetDiff, maxUpwardDrift)
            }
            val candidate = (unwrappedWheelEventTimeMs + wheelClockOffsetMs).roundToLong()
            val floorTs = if (lastAlignedEventMonoMs != NO_EVENT_TIMESTAMP) lastAlignedEventMonoMs else candidate
            val aligned = min(nowMs, max(floorTs, candidate))
            lastAlignedEventMonoMs = aligned
            aligned
        }
    }

    private fun isWheelSamplePlausible(
        calibrationFactor: Double,
        revDiff: Long,
        deltaDistanceMeters: Double,
        speedMps: Double
    ): Boolean = calibrationFactor.isFinite() && calibrationFactor >= 0.0 &&
        revDiff <= MAX_PLAUSIBLE_WHEEL_REV_DIFF &&
        deltaDistanceMeters.isFinite() && deltaDistanceMeters >= 0.0 &&
        speedMps.isFinite() && speedMps >= 0.0 && speedMps <= MAX_PLAUSIBLE_WHEEL_SPEED_MPS

    /**
     * Evaluates a crank revolution notification sample and updates baseline state unconditionally.
     */
    @Synchronized
    fun processCrank(
        cumulativeCrankRevolutions: Long,
        crankEventTime: Long
    ): CrankUpdate {
        val maskedRevs = cumulativeCrankRevolutions and UINT16_MASK
        val maskedTime = crankEventTime and UINT16_MASK

        val result = if (!lastCrankRevolutionsValid) {
            identicalCrankTime = 0
            CrankUpdate(status = CrankStatus.INITIAL_BASELINE)
        } else {
            val timeDiff = (maskedTime - lastCrankEventTime) and UINT16_MASK
            if (timeDiff > 0L) {
                identicalCrankTime = 0
                val revDiff = (maskedRevs - lastCrankRevolutions) and UINT16_MASK
                val cadenceRpm = (60.0 * revDiff * crankTimeResolution) / timeDiff
                if (cadenceRpm in 0.0..MAX_PLAUSIBLE_CADENCE_RPM) {
                    CrankUpdate(
                        status = CrankStatus.COMPUTED,
                        cadenceRpm = cadenceRpm,
                        revDiff = revDiff,
                        timeDiff = timeDiff
                    )
                } else {
                    CrankUpdate(
                        status = CrankStatus.IGNORED_OUT_OF_RANGE,
                        cadenceRpm = cadenceRpm,
                        revDiff = revDiff,
                        timeDiff = timeDiff
                    )
                }
            } else {
                identicalCrankTime++
                if (identicalCrankTime >= maxIdenticalTicks) {
                    CrankUpdate(
                        status = CrankStatus.IDENTICAL_TICK_ZEROED,
                        cadenceRpm = 0.0
                    )
                } else {
                    CrankUpdate(status = CrankStatus.NO_UPDATE)
                }
            }
        }

        lastCrankRevolutions = maskedRevs
        lastCrankEventTime = maskedTime
        lastCrankRevolutionsValid = true
        return result
    }

    /**
     * Clears all wheel and crank baseline timestamps, cumulative initial offsets, and identical counters.
     */
    @Synchronized
    fun reset() {
        lastWheelRevolutionsValid = false
        lastCrankRevolutionsValid = false
        initWheelRevolutions = 0L
        lastWheelRevolutions = 0L
        lastWheelEventTime = 0L
        lastCrankRevolutions = 0L
        lastCrankEventTime = 0L
        identicalWheelTime = 0
        identicalCrankTime = 0
        clearWheelDecayState()
        resetWheelPacketCadence()
        clearWheelClockAligner()
    }

    companion object {
        const val DEFAULT_CRANK_TIME_RESOLUTION = 1024
        const val DEFAULT_MAX_IDENTICAL_TICKS = 4
        const val MAX_PLAUSIBLE_CADENCE_RPM = 250.0
        const val MAX_PLAUSIBLE_WHEEL_SPEED_MPS = 70.0
        const val MAX_PLAUSIBLE_WHEEL_REV_DIFF = 10_000L
        const val DECAY_START_PERIOD_MULTIPLIER = 1.25
        const val DEFAULT_PACKET_INTERVAL_SEC = 1.0
        const val MIN_TRACKED_PACKET_INTERVAL_SEC = 1.0
        const val MAX_TRACKED_PACKET_INTERVAL_SEC = 1.5
        const val MIN_OBSERVED_PACKET_INTERVAL_SEC = 0.10
        const val MAX_OBSERVED_PACKET_INTERVAL_SEC = 2.0
        const val PACKET_INTERVAL_EWMA_ALPHA = 0.25
        const val PACKET_CADENCE_JITTER_MULTIPLIER = 1.60
        const val MIN_STALLED_DECAY_GRACE_SEC = 1.60
        const val MAX_STALLED_DECAY_GRACE_SEC = 2.0
        const val ZERO_TIMEOUT_SEC = 2.5
        const val MIN_DECAYED_SPEED_MPS = 0.5
        const val DECAY_TICK_INTERVAL_MS = 500L
        const val MIN_ELAPSED_CLOCK_ADVANCE_MS = 50L
        const val NO_DECAY_TIMER_MS = -1L
        const val NO_EVENT_TIMESTAMP = -1L
        const val MAX_CLOCK_OFFSET_JUMP_MS = 5_000.0
        const val MAX_CLOCK_DRIFT_MS_PER_SEC = 0.25
        private const val MILLIS_PER_SECOND = 1000.0
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val NO_DECAY_START_SEC = -1.0
        private const val NO_TIMESTAMP = Long.MIN_VALUE
        private const val UINT16_MASK = 0xFFFFL
        private const val UINT32_MASK = 0xFFFFFFFFL

        private fun defaultClockMs(): Long = System.nanoTime() / NANOS_PER_MILLI
    }
}
