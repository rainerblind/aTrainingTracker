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

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-Kotlin, zero-allocation causal kinematic distance integrator with bounded non-double-counting
 * open-sky longitudinal innovation catch-up (`REQ-FIL-074.1`, `ATT-10010`).
 *
 * Lock discipline: `@Synchronized` leaf lock; never invokes external callbacks.
 */
@Suppress("MagicNumber", "ReturnCount", "LongParameterList")
class KinematicDistanceIntegrator {

    companion object {
        const val MIN_RESERVOIR_METERS = -15.0
        const val MAX_RESERVOIR_METERS = 25.0
        const val OPEN_SKY_RESERVOIR_MAX_ACCURACY_M = 10.0
        /** Accuracy ceiling (m) where Part-6B `C^0` reservoir taper reaches zero (`REQ-FIL-099.1`). */
        const val DIRECTED_BASELINE_RESERVOIR_MAX_ACCURACY_M = 13.0
        /** Per-fix symmetric deposit cap (m) for degraded `(10, 13) m` Part-6B fixes (`REQ-FIL-099.1`). */
        const val MAX_PART6B_DEGRADED_DEPOSIT_M = 0.09
        const val MAX_RESERVOIR_BLEED_FRACTION = 0.25
        const val MAX_KINEMATIC_DT_SEC = 5.0
        const val GYRO_GAP_FLUSH_INTERVAL_MS = 1_150L
        const val NS_PER_MS = 1_000_000L
        const val GYRO_GAP_FLUSH_INTERVAL_NS = GYRO_GAP_FLUSH_INTERVAL_MS * NS_PER_MS
        private const val MAX_SAFE_NS_MS = Long.MAX_VALUE / NS_PER_MS
        const val POST_PAUSE_CATCHUP_SKIP_FIXES = 3

        private fun msToNs(timestampMs: Long): Long =
            if (timestampMs == Long.MIN_VALUE) Long.MIN_VALUE
            else timestampMs.coerceIn(-MAX_SAFE_NS_MS, MAX_SAFE_NS_MS) * NS_PER_MS

        private fun maxEpoch(a: Long, b: Long): Long = when {
            a == Long.MIN_VALUE -> b
            b == Long.MIN_VALUE -> a
            else -> max(a, b)
        }
        /** GNSS freshness timeout for `STATIONARY` outage ZUPT (`REQ-FIL-081.1`, `ATT-10463`). */
        const val STATIONARY_OUTAGE_GNSS_TIMEOUT_MS = 4_000L
        /** Stale-GNSS ZUPT timeout without wheel or active foot/IMU locomotion (`REQ-FIL-081.2`). */
        const val UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS = 10_000L
        /** Minimum interval between accelerometer footstrike queries during `> 10 s` outages (`<= 4 Hz`). */
        const val OUTAGE_LOCOMOTION_POLL_INTERVAL_MS = 250L

        /**
         * Returns `[0.0, 1.0]` longitudinal reservoir deposit weight (`REQ-FIL-099.1`, `ATT-10862`): `1.0` on
         * open sky (`<= 10 m`), `C^0` linear taper `1.0 -> 0.0` on `(10, 13) m` when Part 6B is active, else `0.0`.
         */
        @JvmStatic
        fun computeReservoirDepositWeight(accuracyMeters: Double, usedDirectedBaseline6B: Boolean): Double {
            if (!accuracyMeters.isFinite() || accuracyMeters <= 0.0) return 0.0
            if (accuracyMeters <= OPEN_SKY_RESERVOIR_MAX_ACCURACY_M) return 1.0
            if (!usedDirectedBaseline6B || accuracyMeters >= DIRECTED_BASELINE_RESERVOIR_MAX_ACCURACY_M) return 0.0
            return (DIRECTED_BASELINE_RESERVOIR_MAX_ACCURACY_M - accuracyMeters) /
                (DIRECTED_BASELINE_RESERVOIR_MAX_ACCURACY_M - OPEN_SKY_RESERVOIR_MAX_ACCURACY_M)
        }

        /** Overflow-safe moving-GNSS freshness predicate (`REQ-FIL-081.1`, `REQ-FIL-081.2`). */
        fun isGnssFresh(
            timestampMs: Long, lastFreshMovingGnssTimestampMs: Long, timeoutMs: Long
        ): Boolean = lastFreshMovingGnssTimestampMs != Long.MIN_VALUE &&
            timestampMs >= lastFreshMovingGnssTimestampMs &&
            (timestampMs - lastFreshMovingGnssTimestampMs) <= timeoutMs

        /** Shared pure-Kotlin GNSS-outage ZUPT policy (`REQ-FIL-081.1`–`.4`, `ATT-10463`). */
        fun shouldForceOutageZupt(
            timestampMs: Long, lastFreshMovingGnssTimestampMs: Long, forceStationaryPinning: Boolean,
            isAnyWheelFreshlyMoving: Boolean, hasActiveLocomotionCorroboration: Boolean
        ): Boolean = shouldForceOutageZupt(
            timestampMs, lastFreshMovingGnssTimestampMs, forceStationaryPinning, isAnyWheelFreshlyMoving
        ) { hasActiveLocomotionCorroboration }

        /** Lazy short-circuiting overload avoiding 50-Hz locomotion DSP until `> 10 s` non-stationary outage. */
        inline fun shouldForceOutageZupt(
            timestampMs: Long, lastFreshMovingGnssTimestampMs: Long, forceStationaryPinning: Boolean,
            isAnyWheelFreshlyMoving: Boolean, hasActiveLocomotionCorroboration: () -> Boolean
        ): Boolean = when {
            isAnyWheelFreshlyMoving -> false
            forceStationaryPinning ->
                !isGnssFresh(timestampMs, lastFreshMovingGnssTimestampMs, STATIONARY_OUTAGE_GNSS_TIMEOUT_MS)
            isGnssFresh(timestampMs, lastFreshMovingGnssTimestampMs, UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS) -> false
            else -> !hasActiveLocomotionCorroboration()
        }
    }

    private var reservoirMeters: Double = 0.0; private var pendingStepMeters: Double = 0.0
    private var lastIntegratedEpochNs: Long = Long.MIN_VALUE; private var pauseFreezeEpochNs: Long = Long.MIN_VALUE
    private var lastFlushEpochNs: Long = Long.MIN_VALUE; @Volatile private var wasPaused: Boolean = false
    private var postPauseCatchUpSkipFixes: Int = 0

    @Synchronized fun currentReservoirMeters(): Double = reservoirMeters
    @Synchronized fun currentPendingDistanceMeters(): Double = pendingStepMeters
    fun isPausedLatchActive(): Boolean = wasPaused

    /** Integrates one high-rate kinematic step in unified monotonic ns (`REQ-FIL-101.1`, `REQ-FIL-101.2`). */
    @Synchronized
    fun onKinematicStepNs(
        speedMps: Double, dtSec: Double, epochNs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean, resumeFloorNs: Long = epochNs
    ): Double {
        if (isPaused || wasPaused) {
            wasPaused = isPaused
            onStationaryOrPausedNs(armPostPauseHold = true, epochNs = maxEpoch(epochNs, resumeFloorNs))
            return 0.0
        }
        if (isStationary) {
            onStationaryOrPausedNs(armPostPauseHold = false, epochNs = epochNs)
            return 0.0
        }
        if (!speedMps.isFinite() || !dtSec.isFinite() || dtSec <= 0.0) return 0.0
        if (pauseFreezeEpochNs != Long.MIN_VALUE && epochNs <= pauseFreezeEpochNs) return 0.0
        if (lastIntegratedEpochNs != Long.MIN_VALUE && epochNs <= lastIntegratedEpochNs) return 0.0
        val effDtSec = resolveEffectiveDtSecNs(dtSec, epochNs)
        if (effDtSec <= 0.0) return 0.0
        if (effDtSec > MAX_KINEMATIC_DT_SEC) { lastIntegratedEpochNs = epochNs; return 0.0 }
        integrateStep(speedMps, effDtSec, suppressReservoir)
        lastIntegratedEpochNs = epochNs
        return flushIfGnssGapNs(epochNs)
    }

    /** Millisecond overload delegating to [onKinematicStepNs] (`REQ-FIL-074.1`, `REQ-FIL-101.3`). */
    @Synchronized
    fun onKinematicStep(
        speedMps: Double, dtSec: Double, timestampMs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean
    ): Double = onKinematicStepNs(speedMps, dtSec, msToNs(timestampMs), isStationary, suppressReservoir, isPaused)

    /** Integrates sub-second tail (or 1-Hz gyro-free step) up to [epochNs] (`REQ-FIL-101.1`, `REQ-FIL-101.2`). */
    @Synchronized
    fun advanceToLocationEpochNs(
        speedMps: Double, epochNs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean, resumeFloorNs: Long = epochNs
    ) {
        if (isPaused) {
            wasPaused = true; onStationaryOrPausedNs(true, maxEpoch(epochNs, resumeFloorNs)); return
        }
        if (wasPaused) { wasPaused = false; onStationaryOrPausedNs(true, maxEpoch(epochNs, resumeFloorNs)) }
        if (isStationary) {
            onStationaryOrPausedNs(armPostPauseHold = false, epochNs = epochNs)
            return
        }
        if (!speedMps.isFinite()) return
        if (pauseFreezeEpochNs != Long.MIN_VALUE && epochNs < pauseFreezeEpochNs) return
        if (lastIntegratedEpochNs == Long.MIN_VALUE) { lastIntegratedEpochNs = epochNs; return }
        if (epochNs <= lastIntegratedEpochNs) return
        val dtTailSec = (epochNs - lastIntegratedEpochNs) * 1e-9
        if (dtTailSec <= MAX_KINEMATIC_DT_SEC) integrateStep(speedMps, dtTailSec, suppressReservoir)
        lastIntegratedEpochNs = epochNs
    }

    /** Millisecond overload delegating to [advanceToLocationEpochNs] (`REQ-FIL-074.1`, `REQ-FIL-101.3`). */
    @Synchronized
    fun advanceToLocationEpoch(
        speedMps: Double, timestampMs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean
    ) = advanceToLocationEpochNs(speedMps, msToNs(timestampMs), isStationary, suppressReservoir, isPaused)

    /**
     * Deposits `dLong * weight` on open-sky (`<= 10 m`) & `C^0`-tapered Part-6B (`(10, 13) m`) moving fixes
     * when no external speed sensor or canopy fallback (`allowCatchUp`) is active (`REQ-FIL-074.1`, `REQ-FIL-099.1`).
     */
    @Synchronized
    fun recordLongitudinalInnovation(
        dEastM: Double, dNorthM: Double, headingRad: Double, accuracyMeters: Double,
        isStationary: Boolean, suppressReservoir: Boolean, usedDirectedBaseline6B: Boolean,
        allowCatchUp: Boolean, isPaused: Boolean
    ) {
        if (isPaused) {
            onStationaryOrPaused(armPostPauseHold = true)
            return
        }
        if (isStationary) {
            onStationaryOrPaused(armPostPauseHold = false)
            return
        }
        if (!allowCatchUp) return
        if (postPauseCatchUpSkipFixes > 0) { postPauseCatchUpSkipFixes--; return }
        if (suppressReservoir) return
        if (!dEastM.isFinite() || !dNorthM.isFinite() || !headingRad.isFinite()) return
        val weight = computeReservoirDepositWeight(accuracyMeters, usedDirectedBaseline6B)
        if (weight <= 0.0) return
        val rawDLong = (dEastM * cos(headingRad) + dNorthM * sin(headingRad)) * weight
        val dLong = if (accuracyMeters > OPEN_SKY_RESERVOIR_MAX_ACCURACY_M) {
            rawDLong.coerceIn(-MAX_PART6B_DEGRADED_DEPOSIT_M, MAX_PART6B_DEGRADED_DEPOSIT_M)
        } else rawDLong
        if (dLong.isFinite()) {
            reservoirMeters = (reservoirMeters + dLong).coerceIn(MIN_RESERVOIR_METERS, MAX_RESERVOIR_METERS)
        }
    }

    /** Atomically drains pending distance (m) and records monotonic ns flush epoch (`REQ-FIL-101.2`). */
    @Synchronized
    fun consumePendingDistanceNs(epochNs: Long, resumeFloorNs: Long = epochNs): Double {
        if (wasPaused) {
            wasPaused = false; onStationaryOrPausedNs(true, maxEpoch(epochNs, resumeFloorNs)); return 0.0
        }
        val emitted = pendingStepMeters; pendingStepMeters = 0.0
        if (epochNs > Long.MIN_VALUE) lastFlushEpochNs = epochNs
        return if (emitted.isFinite() && emitted > 0.0) emitted else 0.0
    }

    /** Millisecond overload delegating to [consumePendingDistanceNs]. */
    @Synchronized
    fun consumePendingDistance(timestampMs: Long): Double = consumePendingDistanceNs(msToNs(timestampMs))

    /** Atomically latches pause entry or resume transitions inside the leaf lock (`REQ-FIL-101.2`). */
    @Synchronized
    fun onPauseStateChangedNs(isPaused: Boolean, freezeFloorNs: Long) {
        if (isPaused || wasPaused) {
            wasPaused = isPaused; onStationaryOrPausedNs(armPostPauseHold = true, epochNs = freezeFloorNs)
        }
    }

    /** Clears pending/reservoir/step anchors while preserving [pauseFreezeEpochNs] when [epochNs] is omitted. */
    @Synchronized
    fun onStationaryOrPausedNs(
        armPostPauseHold: Boolean = true, epochNs: Long = Long.MIN_VALUE, clearPausedLatch: Boolean = false
    ) {
        pendingStepMeters = 0.0; reservoirMeters = 0.0
        lastIntegratedEpochNs = Long.MIN_VALUE; lastFlushEpochNs = Long.MIN_VALUE
        if (epochNs != Long.MIN_VALUE) pauseFreezeEpochNs = maxEpoch(pauseFreezeEpochNs, epochNs)
        if (clearPausedLatch) wasPaused = false
        if (armPostPauseHold) postPauseCatchUpSkipFixes = POST_PAUSE_CATCHUP_SKIP_FIXES
    }

    /** Clears pending/reservoir/step anchors while preserving any active pause-freeze floor. */
    @Synchronized
    fun onStationaryOrPaused(armPostPauseHold: Boolean = true) = onStationaryOrPausedNs(armPostPauseHold)

    /** Resets all state including pause-freeze floor and pause latch for a new session or shutdown. */
    @Synchronized
    fun reset() {
        onStationaryOrPausedNs(armPostPauseHold = false, epochNs = Long.MIN_VALUE, clearPausedLatch = true)
        pauseFreezeEpochNs = Long.MIN_VALUE; postPauseCatchUpSkipFixes = 0
    }

    private fun resolveEffectiveDtSecNs(dtSec: Double, epochNs: Long): Double = when {
        lastIntegratedEpochNs != Long.MIN_VALUE -> {
            val sinceSec = (epochNs - lastIntegratedEpochNs) * 1e-9
            if (sinceSec <= 0.0) 0.0 else if (sinceSec > MAX_KINEMATIC_DT_SEC) {
                lastIntegratedEpochNs = epochNs; 0.0
            } else min(dtSec, sinceSec)
        }
        pauseFreezeEpochNs != Long.MIN_VALUE -> {
            val sinceSec = (epochNs - pauseFreezeEpochNs) * 1e-9
            if (sinceSec <= 0.0) 0.0 else min(dtSec, sinceSec)
        }
        else -> dtSec
    }

    private fun flushIfGnssGapNs(epochNs: Long): Double {
        if (lastFlushEpochNs == Long.MIN_VALUE) { lastFlushEpochNs = epochNs; return 0.0 }
        if (epochNs - lastFlushEpochNs < GYRO_GAP_FLUSH_INTERVAL_NS) return 0.0
        val flushed = pendingStepMeters; pendingStepMeters = 0.0; lastFlushEpochNs = epochNs
        return if (flushed.isFinite() && flushed > 0.0) flushed else 0.0
    }

    private fun integrateStep(speedMps: Double, dtSec: Double, suppressReservoir: Boolean) {
        val baseStep = max(0.0, speedMps) * dtSec
        val maxCorr = MAX_RESERVOIR_BLEED_FRACTION * baseStep
        val corr = if (suppressReservoir) 0.0 else reservoirMeters.coerceIn(-maxCorr, maxCorr)
        reservoirMeters -= corr
        pendingStepMeters += max(0.0, baseStep + corr)
    }
}
