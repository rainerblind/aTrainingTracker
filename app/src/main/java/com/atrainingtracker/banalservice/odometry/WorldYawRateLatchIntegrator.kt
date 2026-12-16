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

package com.atrainingtracker.banalservice.odometry

import kotlin.math.max

/**
 * Pure-Kotlin zero-allocation 512-slot `dt`-weighted circular ring and GNSS-epoch exact interval
 * world yaw-rate integrator (`REQ-FIL-069`, `REQ-FIL-090.1`), shared by live
 * `AttFusedCarriageCoordinator` (under `yawRateLock`) and offline telemetry replay.
 */
@Suppress("MagicNumber")
class WorldYawRateLatchIntegrator {
    companion object {
        const val YAW_RATE_RING_CAPACITY = 512; const val YAW_RATE_WINDOW_SEC = 1.0
        const val EXACT_INTERVAL_WINDOW_THRESHOLD_SEC = 1.05; const val MIN_LATCH_DURATION_SEC = 0.05
        const val MIN_LATCH_ADVANCE_MS = 50L; const val GNSS_OUTAGE_FALLBACK_MS = 1_500L
        const val OUTAGE_EMIT_INTERVAL_MS = 1_000L; private const val YAW_RATE_RING_MASK = YAW_RATE_RING_CAPACITY - 1
    }

    private val ringYawRates = DoubleArray(YAW_RATE_RING_CAPACITY)
    private val ringDts = DoubleArray(YAW_RATE_RING_CAPACITY)
    private var ringHead = 0; private var ringSize = 0
    private var yawRateWindowDurationSec = 0.0
    private var intervalYawRad = 0.0; private var intervalDurationSec = 0.0
    private var hasGnssLatch = false
    private var lastGyroTimestampMs = Long.MIN_VALUE; private var lastLatchTimestampMs = Long.MIN_VALUE
    private var lastOutageEmitTimestampMs = Long.MIN_VALUE

    /** Records a non-glance world yaw rate (`rad/s`) over [dtSec] and returns an emitted rate if due. */
    fun recordSample(
        worldYawRate: Double, dtSec: Double, targetWindowSec: Double, timestampMs: Long = Long.MIN_VALUE
    ): Double? {
        if (!worldYawRate.isFinite() || !dtSec.isFinite() || dtSec <= 0.0) return null
        val safeWindow = sanitizeTargetWindowSec(targetWindowSec)
        if (timestampMs != Long.MIN_VALUE) {
            lastGyroTimestampMs = if (lastGyroTimestampMs == Long.MIN_VALUE) timestampMs
            else max(lastGyroTimestampMs, timestampMs)
        }
        pushRingSample(worldYawRate, dtSec, safeWindow)
        intervalYawRad += worldYawRate * dtSec
        intervalDurationSec += dtSec
        return resolveGyroStepEmission(safeWindow, timestampMs)
    }

    /** Latches a non-destructive 1-Hz world yaw rate aligned to a GNSS epoch (`REQ-FIL-069.2`). */
    fun latchForLocationEpoch(targetWindowSec: Double, timestampMs: Long): Double? {
        val safeWindow = sanitizeTargetWindowSec(targetWindowSec)
        var latchMs = if (lastGyroTimestampMs != Long.MIN_VALUE) max(timestampMs, lastGyroTimestampMs) else timestampMs
        if (lastLatchTimestampMs != Long.MIN_VALUE && latchMs < lastLatchTimestampMs) latchMs = lastLatchTimestampMs
        return when {
            !hasGnssLatch -> {
                hasGnssLatch = true; advanceLatchClocks(latchMs, resetInterval = true); computeRingMean()
            }
            intervalDurationSec >= MIN_LATCH_DURATION_SEC ->
                selectLatchedRate(safeWindow).also { advanceLatchClocks(latchMs, resetInterval = true) }
            else -> {
                if (latchMs - lastLatchTimestampMs >= MIN_LATCH_ADVANCE_MS) {
                    advanceLatchClocks(latchMs, resetInterval = false)
                }
                null
            }
        }
    }

    /** Returns the number of samples currently retained in the circular yaw-rate window. */
    fun ringSize(): Int = ringSize

    /** Clears all buffered ring samples, interval accumulators, and GNSS latch clocks. */
    fun reset() {
        ringHead = 0; ringSize = 0; yawRateWindowDurationSec = 0.0
        hasGnssLatch = false; lastGyroTimestampMs = Long.MIN_VALUE
        advanceLatchClocks(Long.MIN_VALUE, resetInterval = true)
    }

    private fun sanitizeTargetWindowSec(targetWindowSec: Double): Double =
        if (targetWindowSec.isFinite()) max(YAW_RATE_WINDOW_SEC, targetWindowSec) else YAW_RATE_WINDOW_SEC
    private fun advanceLatchClocks(latchMs: Long, resetInterval: Boolean) {
        lastLatchTimestampMs = latchMs; lastOutageEmitTimestampMs = latchMs
        if (resetInterval) { intervalYawRad = 0.0; intervalDurationSec = 0.0 }
    }
    private fun pushRingSample(worldYawRate: Double, dtSec: Double, safeWindow: Double) {
        if (ringSize == YAW_RATE_RING_CAPACITY) evictRingHead()
        val tail = (ringHead + ringSize) and YAW_RATE_RING_MASK
        ringYawRates[tail] = worldYawRate; ringDts[tail] = dtSec; ringSize++
        yawRateWindowDurationSec += dtSec
        while (ringSize > 1 && yawRateWindowDurationSec > safeWindow) evictRingHead()
    }
    private fun evictRingHead() {
        yawRateWindowDurationSec = max(0.0, yawRateWindowDurationSec - ringDts[ringHead])
        ringHead = (ringHead + 1) and YAW_RATE_RING_MASK; ringSize--
    }
    private fun computeRingMean(): Double? {
        var weightedSum = 0.0; var dtSum = 0.0
        for (i in 0 until ringSize) {
            val idx = (ringHead + i) and YAW_RATE_RING_MASK
            val dt = ringDts[idx]; weightedSum += ringYawRates[idx] * dt; dtSum += dt
        }
        return if (ringSize > 0 && dtSum > 0.0) (weightedSum / dtSum).takeIf { it.isFinite() } else null
    }
    private fun selectLatchedRate(safeWindow: Double): Double? = when {
        safeWindow > EXACT_INTERVAL_WINDOW_THRESHOLD_SEC -> computeRingMean()
        intervalDurationSec > 0.0 -> (intervalYawRad / intervalDurationSec).takeIf { it.isFinite() }
        else -> null
    }
    private fun resolveGyroStepEmission(safeWindow: Double, timestampMs: Long): Double? = when {
        !hasGnssLatch -> computeRingMean()
        isOutageBucketDue(timestampMs) -> selectLatchedRate(safeWindow).also {
            intervalYawRad = 0.0; intervalDurationSec = 0.0; lastOutageEmitTimestampMs = timestampMs
        }
        else -> null
    }

    private fun isOutageBucketDue(timestampMs: Long): Boolean {
        val canEmit = timestampMs != Long.MIN_VALUE && lastLatchTimestampMs != Long.MIN_VALUE &&
            (timestampMs - lastLatchTimestampMs) >= GNSS_OUTAGE_FALLBACK_MS
        val ready = lastOutageEmitTimestampMs == Long.MIN_VALUE ||
            (timestampMs - lastOutageEmitTimestampMs) >= OUTAGE_EMIT_INTERVAL_MS
        return canEmit && ready && intervalDurationSec >= MIN_LATCH_DURATION_SEC
    }
}
