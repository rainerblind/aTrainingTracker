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
        const val POST_PAUSE_CATCHUP_SKIP_FIXES = 3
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

    private var reservoirMeters: Double = 0.0
    private var pendingStepMeters: Double = 0.0
    private var lastStepTimestampMs: Long = Long.MIN_VALUE
    private var lastFlushTimestampMs: Long = Long.MIN_VALUE
    private var lastStepWasLocationTail: Boolean = false
    private var postPauseCatchUpSkipFixes: Int = 0

    @Synchronized fun currentReservoirMeters(): Double = reservoirMeters
    @Synchronized fun currentPendingDistanceMeters(): Double = pendingStepMeters

    /**
     * Integrates one high-rate (e.g. 50-Hz gyro) kinematic step in the unified monotonic clock domain,
     * clipping the first step after a GNSS-epoch tail to prevent overlap double-counting. Returns a
     * positive 1-Hz gap flush strictly when GNSS has been silent `>= GYRO_GAP_FLUSH_INTERVAL_MS`.
     */
    @Synchronized
    fun onKinematicStep(
        speedMps: Double, dtSec: Double, timestampMs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean
    ): Double {
        if (isStationary || isPaused) {
            onStationaryOrPaused(armPostPauseHold = true)
            return 0.0
        }
        if (!speedMps.isFinite() || !dtSec.isFinite() || dtSec <= 0.0) return 0.0
        if (lastStepTimestampMs > Long.MIN_VALUE && timestampMs < lastStepTimestampMs) return 0.0

        val effDtSec = resolveEffectiveDtSec(dtSec, timestampMs)
        if (effDtSec <= 0.0) return 0.0
        if (effDtSec > MAX_KINEMATIC_DT_SEC) {
            lastStepTimestampMs = timestampMs
            return 0.0
        }
        integrateStep(speedMps, effDtSec, suppressReservoir)
        lastStepTimestampMs = timestampMs
        return flushIfGnssGap(timestampMs)
    }

    /** Integrates any remaining sub-second tail (or full 1-Hz step on gyro-free devices) up to [timestampMs]. */
    @Synchronized
    fun advanceToLocationEpoch(
        speedMps: Double, timestampMs: Long,
        isStationary: Boolean, suppressReservoir: Boolean, isPaused: Boolean
    ) {
        if (isStationary || isPaused) {
            onStationaryOrPaused(armPostPauseHold = true)
            return
        }
        if (!speedMps.isFinite()) return
        if (lastStepTimestampMs == Long.MIN_VALUE) {
            lastStepTimestampMs = timestampMs
            lastStepWasLocationTail = false
            return
        }
        if (timestampMs <= lastStepTimestampMs) return
        val dtTailSec = (timestampMs - lastStepTimestampMs) / 1000.0
        if (dtTailSec <= MAX_KINEMATIC_DT_SEC) {
            integrateStep(speedMps, dtTailSec, suppressReservoir)
            lastStepWasLocationTail = true
        } else {
            lastStepWasLocationTail = false
        }
        lastStepTimestampMs = timestampMs
    }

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
        if (isStationary || isPaused) { onStationaryOrPaused(armPostPauseHold = true); return }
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

    /** Atomically drains pending kinematic distance (m) and records the monotonic flush epoch. */
    @Synchronized
    fun consumePendingDistance(timestampMs: Long): Double {
        val emitted = pendingStepMeters
        pendingStepMeters = 0.0
        if (timestampMs > Long.MIN_VALUE) lastFlushTimestampMs = timestampMs
        return if (emitted.isFinite() && emitted > 0.0) emitted else 0.0
    }

    /** Clears pending distance, reservoir, and timestamp anchors on standstill, pause, or indoor pin. */
    @Synchronized
    fun onStationaryOrPaused(armPostPauseHold: Boolean = true) {
        pendingStepMeters = 0.0; reservoirMeters = 0.0
        lastStepTimestampMs = Long.MIN_VALUE; lastFlushTimestampMs = Long.MIN_VALUE
        lastStepWasLocationTail = false
        if (armPostPauseHold) postPauseCatchUpSkipFixes = POST_PAUSE_CATCHUP_SKIP_FIXES
    }

    /** Resets all state for a new tracking session or shutdown. */
    @Synchronized fun reset() { onStationaryOrPaused(armPostPauseHold = false); postPauseCatchUpSkipFixes = 0 }

    private fun resolveEffectiveDtSec(dtSec: Double, timestampMs: Long): Double {
        if (!lastStepWasLocationTail || lastStepTimestampMs == Long.MIN_VALUE) return dtSec
        lastStepWasLocationTail = false
        val sinceTailSec = (timestampMs - lastStepTimestampMs) / 1000.0
        return if (sinceTailSec <= 0.0) 0.0 else min(dtSec, sinceTailSec)
    }

    private fun flushIfGnssGap(timestampMs: Long): Double {
        if (lastFlushTimestampMs == Long.MIN_VALUE) {
            lastFlushTimestampMs = timestampMs
            return 0.0
        }
        if (timestampMs - lastFlushTimestampMs < GYRO_GAP_FLUSH_INTERVAL_MS) return 0.0
        val flushed = pendingStepMeters
        pendingStepMeters = 0.0
        lastFlushTimestampMs = timestampMs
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
