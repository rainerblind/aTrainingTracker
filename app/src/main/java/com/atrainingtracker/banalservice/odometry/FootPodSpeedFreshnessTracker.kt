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
 * Pure-Kotlin physical foot-pod (`DeviceType.RUN_SPEED`) freshness tracker, `C^0` grade-scaled
 * variance model, and non-causal ERTS sanitizer (`REQ-FIL-086.1`, `REQ-FIL-086.4`, `ATT-10478`).
 */
class FootPodSpeedFreshnessTracker {
    enum class SpeedAction { ACCEPT, CONFIRMED_STOP, FAULT_VETO, STALE_FLAT_DISTANCE, IGNORE }
    data class SpeedIngestionDecision(
        val action: SpeedAction,
        val effectiveSpeedMps: Double = Double.NaN, val fallbackDeltaDistanceMeters: Double = 0.0
    )
    data class FootPodFreshnessState(
        val isAnyFootPodFreshlyMoving: Boolean = false, val isFootPodConfirmedStationary: Boolean = false,
        val maxFreshFootPodSpeedMps: Double = 0.0, val hasActiveFreshFootPod: Boolean = false,
        val isZeroVetoed: Boolean = false
    )
    data class ErtsFootPodSeries(
        val speedsMps: DoubleArray, val distancesM: DoubleArray? = null, val cadencesSpm: DoubleArray? = null
    )
    data class ErtsFootPodSanitizationResult(val sanitizedSpeeds: DoubleArray, val confirmedStoppedMask: BooleanArray)

    private class SensorSlot {
        var active = false; var sensorId = DEFAULT_SENSOR_ID; var hasDistanceTelemetry = false
        var isFlatStalled = false; var lastReportedSpd = Double.NaN; var lastAcceptedSpd = Double.NaN
        var lastDistanceM = Double.NaN; var lastCadenceSpm = Double.NaN; var pendingSpikeSpd = Double.NaN
        var lastPacketTsMs = Long.MIN_VALUE; var lastAcceptedTsMs = Long.MIN_VALUE
        var lastDistAdvanceMs = Long.MIN_VALUE; var lastCadenceTsMs = Long.MIN_VALUE
        var pendingSpikeTsMs = Long.MIN_VALUE; var lastZeroVetoedTsMs = Long.MIN_VALUE
        fun clear() {
            active = false; sensorId = DEFAULT_SENSOR_ID; hasDistanceTelemetry = false; isFlatStalled = false
            lastReportedSpd = Double.NaN; lastAcceptedSpd = Double.NaN; lastDistanceM = Double.NaN
            lastCadenceSpm = Double.NaN; pendingSpikeSpd = Double.NaN; lastPacketTsMs = Long.MIN_VALUE
            lastAcceptedTsMs = Long.MIN_VALUE; lastDistAdvanceMs = Long.MIN_VALUE
            lastCadenceTsMs = Long.MIN_VALUE; pendingSpikeTsMs = Long.MIN_VALUE; lastZeroVetoedTsMs = Long.MIN_VALUE
        }
    }

    private val lock = Any()
    private val slots = Array(MAX_TRACKED_SENSORS) { SensorSlot() }
    /** Records cumulative foot-pod distance (`m`), arming per-slot stall guard and returning bounded delta. */
    fun recordDistance(
        sensorId: Long = DEFAULT_SENSOR_ID, accumulatedDistanceMeters: Double, timestampMs: Long
    ): Double {
        if (!accumulatedDistanceMeters.isFinite() || accumulatedDistanceMeters < 0.0) return 0.0
        return synchronized(lock) {
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.hasDistanceTelemetry = true; slot.lastPacketTsMs = maxTs(slot.lastPacketTsMs, timestampMs)
            updateSlotDistanceLocked(slot, accumulatedDistanceMeters, timestampMs)
        }
    }
    /** Records foot-pod cadence (`strides/min`) for standstill confirmation. */
    fun recordCadence(sensorId: Long = DEFAULT_SENSOR_ID, cadenceSpm: Double, timestampMs: Long) {
        if (!cadenceSpm.isFinite() || cadenceSpm < 0.0) return
        synchronized(lock) {
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.lastCadenceSpm = cadenceSpm; slot.lastCadenceTsMs = maxTs(slot.lastCadenceTsMs, timestampMs)
        }
    }
    /** Evaluates live calibrated foot-pod speed (`m/s`), enforcing spike, stall, and fault-veto guards. */
    fun recordSpeed(
        sensorId: Long = DEFAULT_SENSOR_ID, speedMps: Double, timestampMs: Long,
        isDistancePaused: Boolean = false, gnssImuCorroboratedMoving: Boolean = false
    ): SpeedIngestionDecision {
        if (!speedMps.isFinite() || speedMps < 0.0 || speedMps > MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS) {
            return SpeedIngestionDecision(SpeedAction.IGNORE)
        }
        return synchronized(lock) {
            expireSilentSlotsLocked(timestampMs, excludeSensorId = sensorId)
            val slot = getOrAllocSlotLocked(sensorId, timestampMs)
            slot.lastPacketTsMs = maxTs(slot.lastPacketTsMs, timestampMs)
            if (speedMps <= SPEED_ZERO_THRESHOLD_MPS) handleZeroLocked(slot, timestampMs, gnssImuCorroboratedMoving)
            else handlePosLocked(slot, speedMps, timestampMs, isDistancePaused, gnssImuCorroboratedMoving)
        }
    }
    /** Evaluates aggregate foot-pod freshness, standstill confirmation, and fault-veto state. */
    fun evaluateAt(
        timestampMs: Long, isDistancePaused: Boolean = false, gnssImuCorroboratedMoving: Boolean = false
    ): FootPodFreshnessState = synchronized(lock) {
        expireSilentSlotsLocked(timestampMs)
        var maxSpd = 0.0; var confirmedStop = false; var activeSlot = false; var zeroVetoed = false
        for (slot in slots) {
            if (!slot.active) continue
            if (isWithinWindow(timestampMs, slot.lastZeroVetoedTsMs, STALE_PACKET_TIMEOUT_MS)) zeroVetoed = true
            when (classifySlotLocked(slot, timestampMs, isDistancePaused)) {
                SLOT_MOVING -> { maxSpd = max(maxSpd, slot.lastAcceptedSpd); activeSlot = true }
                SLOT_STOP_OR_STALL -> {
                    if (gnssImuCorroboratedMoving) zeroVetoed = true else { confirmedStop = true; activeSlot = true }
                }
            }
        }
        FootPodFreshnessState(
            maxSpd > 0.0, maxSpd <= 0.0 && confirmedStop && !gnssImuCorroboratedMoving,
            maxSpd, activeSlot, maxSpd <= 0.0 && zeroVetoed
        )
    }
    private fun classifySlotLocked(slot: SensorSlot, tsMs: Long, paused: Boolean): Int {
        if (!isWithinWindow(tsMs, slot.lastPacketTsMs, STALE_PACKET_TIMEOUT_MS)) return SLOT_IDLE
        val spd = slot.lastAcceptedSpd; val mov = spd.isFinite() && spd > SPEED_ZERO_THRESHOLD_MPS
        val stall = slot.isFlatStalled || (mov && isDistOverdue(slot, tsMs, paused))
        val zRep = !mov && slot.lastReportedSpd.isFinite() && slot.lastReportedSpd <= SPEED_ZERO_THRESHOLD_MPS
        return when {
            stall || zRep -> SLOT_STOP_OR_STALL
            mov -> SLOT_MOVING
            else -> SLOT_IDLE
        }
    }
    fun removeSensor(sensorId: Long) = synchronized(lock) {
        slots.firstOrNull { it.active && it.sensorId == sensorId }?.clear()
    }
    fun reset() = synchronized(lock) { slots.forEach { it.clear() } }
    private fun updateSlotDistanceLocked(slot: SensorSlot, distM: Double, tsMs: Long): Double = when {
        slot.lastDistanceM.isNaN() -> {
            slot.lastDistanceM = distM
            if (slot.lastDistAdvanceMs == Long.MIN_VALUE) slot.lastDistAdvanceMs = tsMs
            0.0
        }
        distM > slot.lastDistanceM + MIN_DISTANCE_ADVANCE_M -> {
            val d = distM - slot.lastDistanceM; slot.lastDistanceM = distM
            slot.lastDistAdvanceMs = maxTs(slot.lastDistAdvanceMs, tsMs); slot.isFlatStalled = false
            if (d <= MAX_PLAUSIBLE_DISTANCE_DELTA_M) d else 0.0
        }
        distM < slot.lastDistanceM - MIN_DISTANCE_ADVANCE_M -> {
            slot.lastDistanceM = distM; slot.lastDistAdvanceMs = tsMs; slot.isFlatStalled = false; 0.0
        }
        else -> 0.0
    }

    private fun handleZeroLocked(slot: SensorSlot, tsMs: Long, movingCorrob: Boolean): SpeedIngestionDecision {
        slot.pendingSpikeSpd = Double.NaN; slot.pendingSpikeTsMs = Long.MIN_VALUE
        slot.lastReportedSpd = 0.0; slot.isFlatStalled = false
        if (movingCorrob) {
            slot.lastZeroVetoedTsMs = tsMs; slot.lastAcceptedSpd = Double.NaN; slot.lastAcceptedTsMs = Long.MIN_VALUE
            return SpeedIngestionDecision(SpeedAction.FAULT_VETO)
        }
        slot.lastZeroVetoedTsMs = Long.MIN_VALUE; slot.lastAcceptedSpd = 0.0; slot.lastAcceptedTsMs = tsMs
        val act = if (hasFreshCadence(slot, tsMs)) SpeedAction.ACCEPT else SpeedAction.CONFIRMED_STOP
        return SpeedIngestionDecision(act, 0.0)
    }
    private fun handlePosLocked(
        slot: SensorSlot, spd: Double, tsMs: Long, paused: Boolean, movingCorrob: Boolean
    ): SpeedIngestionDecision {
        val prevSpd = slot.lastAcceptedSpd; val prevTs = slot.lastAcceptedTsMs
        val flatSpd = slot.lastReportedSpd.isFinite() && abs(spd - slot.lastReportedSpd) <= SPEED_CHANGE_EPSILON_MPS
        return when {
            isSpikeLocked(slot, prevSpd, prevTs, spd, tsMs) -> SpeedIngestionDecision(SpeedAction.IGNORE)
            flatSpd && isDistOverdue(slot, tsMs, paused) -> {
                slot.isFlatStalled = true
                if (movingCorrob) {
                    slot.lastZeroVetoedTsMs = tsMs; SpeedIngestionDecision(SpeedAction.STALE_FLAT_DISTANCE)
                } else SpeedIngestionDecision(SpeedAction.CONFIRMED_STOP, 0.0)
            }
            else -> acceptPosLocked(slot, spd, prevTs, tsMs, paused)
        }
    }
    private fun acceptPosLocked(
        slot: SensorSlot, spd: Double, prevTs: Long, tsMs: Long, paused: Boolean
    ): SpeedIngestionDecision {
        slot.isFlatStalled = false; slot.lastZeroVetoedTsMs = Long.MIN_VALUE
        val okInt = !slot.hasDistanceTelemetry && !paused && prevTs != Long.MIN_VALUE && tsMs > prevTs
        val dtSec = if (okInt) (tsMs - prevTs) / MS_PER_S else -1.0
        val delta = if (dtSec in 0.0..MAX_INDOOR_DELTA_DT_SEC) spd * dtSec else 0.0
        slot.lastReportedSpd = spd; slot.lastAcceptedSpd = spd; slot.lastAcceptedTsMs = tsMs
        return SpeedIngestionDecision(SpeedAction.ACCEPT, spd, delta)
    }
    private fun isSpikeLocked(slot: SensorSlot, prev: Double, prevTs: Long, spd: Double, tsMs: Long): Boolean {
        val prevOk = prev.isFinite() && prev >= SPIKE_MIN_PREV_SPEED_MPS
        val hasPrev = prevOk && prevTs != Long.MIN_VALUE && (tsMs - prevTs) in 0L..SPIKE_WINDOW_MS
        val lim = if (hasPrev) max(prev * SPIKE_RATIO, prev + SPIKE_DELTA_MPS) else Double.POSITIVE_INFINITY
        val pFresh = slot.pendingSpikeSpd.isFinite() && slot.pendingSpikeTsMs != Long.MIN_VALUE &&
            (tsMs - slot.pendingSpikeTsMs) in 0L..SPIKE_WINDOW_MS
        val rej = hasPrev && spd > lim && !(pFresh && spd >= SPIKE_CORROBORATION_RATIO * slot.pendingSpikeSpd)
        slot.pendingSpikeSpd = if (rej) spd else Double.NaN; slot.pendingSpikeTsMs = if (rej) tsMs else Long.MIN_VALUE
        return rej
    }
    private fun isDistOverdue(slot: SensorSlot, tsMs: Long, paused: Boolean): Boolean =
        slot.hasDistanceTelemetry && !paused && slot.lastDistAdvanceMs != Long.MIN_VALUE &&
            tsMs > slot.lastDistAdvanceMs && (tsMs - slot.lastDistAdvanceMs) > FLAT_DISTANCE_STALE_MS
    private fun hasFreshCadence(slot: SensorSlot, nowMs: Long): Boolean =
        slot.lastCadenceSpm.isFinite() && slot.lastCadenceSpm > 0.0 &&
            isWithinWindow(nowMs, slot.lastCadenceTsMs, STALE_PACKET_TIMEOUT_MS)
    private fun getOrAllocSlotLocked(sensorId: Long, nowMs: Long): SensorSlot {
        var free: SensorSlot? = null; var oldest = slots[0]
        for (slot in slots) {
            if (slot.active && slot.sensorId == sensorId) return slot
            if (!slot.active && free == null) free = slot
            if (slot.lastPacketTsMs < oldest.lastPacketTsMs) oldest = slot
        }
        return (free ?: oldest).apply { clear(); active = true; this.sensorId = sensorId; lastPacketTsMs = nowMs }
    }
    private fun expireSilentSlotsLocked(nowMs: Long, excludeSensorId: Long? = null) {
        for (s in slots) {
            val exp = s.lastPacketTsMs != Long.MIN_VALUE && nowMs > s.lastPacketTsMs &&
                (nowMs - s.lastPacketTsMs) > STALE_PACKET_TIMEOUT_MS
            if (s.active && s.sensorId != excludeSensorId && exp) s.clear()
        }
    }

    companion object {
        const val BASE_SPEED_VARIANCE_MPS2 = 0.08; const val GRADE_DEADBAND_FRACTION = 0.04
        const val GRADE_VARIANCE_SCALE = 25.0; const val MAX_GRADE_SPEED_VARIANCE_MPS2 = 0.36
        const val STALE_PACKET_TIMEOUT_MS = 5_000L; const val FLAT_DISTANCE_STALE_MS = 3_500L
        const val SPEED_ZERO_THRESHOLD_MPS = 0.05; const val MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS = 12.0
        const val SPIKE_RATIO = 1.8; const val SPIKE_DELTA_MPS = 2.5; const val SPIKE_CORROBORATION_RATIO = 0.75
        const val SPIKE_WINDOW_MS = 2_500L; const val SPIKE_MIN_PREV_SPEED_MPS = 0.5
        const val FAULT_VETO_MIN_GNSS_SPEED_MPS = 1.2; const val MAX_INDOOR_DELTA_DT_SEC = 5.0
        const val MAX_PLAUSIBLE_DISTANCE_DELTA_M = 50.0; const val MIN_DISTANCE_ADVANCE_M = 1e-3
        const val SPEED_CHANGE_EPSILON_MPS = 1e-3; const val MAX_TRACKED_SENSORS = 8
        const val DEFAULT_SENSOR_ID = 0L; private const val MS_PER_S = 1000.0
        private const val SLOT_IDLE = 0; private const val SLOT_MOVING = 1; private const val SLOT_STOP_OR_STALL = 2

        @JvmStatic
        fun computeGradeAdjustedVariance(slopeFraction: Double): Double {
            if (!slopeFraction.isFinite()) return BASE_SPEED_VARIANCE_MPS2
            val ex = max(0.0, abs(slopeFraction) - GRADE_DEADBAND_FRACTION)
            val span = MAX_GRADE_SPEED_VARIANCE_MPS2 - BASE_SPEED_VARIANCE_MPS2
            return BASE_SPEED_VARIANCE_MPS2 + min(span, GRADE_VARIANCE_SCALE * ex * ex)
        }
        @JvmStatic @JvmOverloads
        fun sanitizeErtsFootPodSeries(
            ts: LongArray, spds: DoubleArray, dists: DoubleArray? = null,
            cads: DoubleArray? = null, gnss: DoubleArray? = null, pause: BooleanArray? = null
        ): ErtsFootPodSanitizationResult {
            val n = min(ts.size, spds.size); val stop = BooleanArray(n)
            val san = DoubleArray(n) { i ->
                spds[i].takeIf { it.isFinite() && it in 0.0..MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS } ?: Double.NaN
            }
            if (n == 0) return ErtsFootPodSanitizationResult(san, stop)
            gateSpikes(ts, san, n)
            val vDist = dists?.takeIf { it.size >= n && it.any { d -> d.isFinite() && d >= 0.0 } }
            var seg = 0
            while (seg < n) {
                var end = seg + 1
                while (end < n && !isPauseStep(ts, pause, end)) end++
                if (vDist != null) sanitizeFlatSeg(seg, end, ts, san, stop, vDist, gnss)
                applyZeroRange(seg, end, san, stop, cads, gnss)
                seg = end
            }
            return ErtsFootPodSanitizationResult(san, stop)
        }
        private fun gateSpikes(ts: LongArray, san: DoubleArray, n: Int) {
            for (i in 1 until n - 1) {
                val v = san[i]; val prev = san[i - 1]; val next = san[i + 1]
                val ok = abs(ts[i] - ts[i - 1]) <= SPIKE_WINDOW_MS && abs(ts[i + 1] - ts[i]) <= SPIKE_WINDOW_MS
                val fin = v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS && prev.isFinite() && next.isFinite()
                val ref = max(prev, next)
                if (ok && fin && v > max(ref * SPIKE_RATIO, ref + SPIKE_DELTA_MPS)) san[i] = Double.NaN
            }
        }
        private fun markZero(i: Int, san: DoubleArray, stop: BooleanArray, gnss: DoubleArray?, allowStop: Boolean) {
            val g = gnss?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
            if (g != null && g > FAULT_VETO_MIN_GNSS_SPEED_MPS) { san[i] = Double.NaN; stop[i] = false }
            else if (allowStop) { san[i] = 0.0; stop[i] = true }
        }
        private fun applyZeroRange(
            s: Int, e: Int, san: DoubleArray, stop: BooleanArray, cads: DoubleArray?, gnss: DoubleArray?
        ) {
            for (k in s until e) if (san[k].isFinite() && san[k] <= SPEED_ZERO_THRESHOLD_MPS) {
                val c = cads?.getOrNull(k)?.takeIf { it.isFinite() && it >= 0.0 }
                markZero(k, san, stop, gnss, allowStop = c == null || c <= 0.0)
            }
        }
        @Suppress("LongParameterList")
        private fun sanitizeFlatSeg(
            s: Int, e: Int, ts: LongArray, san: DoubleArray, stop: BooleanArray, dist: DoubleArray, gnss: DoubleArray?
        ) {
            var advIdx = -1; var advDist = Double.NaN; var i = s
            while (i < e) {
                val d = dist[i]; val v = san[i]; val validD = d.isFinite() && d >= 0.0
                if (validD && (advIdx < 0 || abs(d - advDist) > MIN_DISTANCE_ADVANCE_M)) {
                    advIdx = i; advDist = d; i++
                } else if (validD && v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS) {
                    i = markFlatStallRun(i, e, advIdx, advDist, ts, san, stop, dist, gnss)
                } else i++
            }
        }
        @Suppress("LongParameterList")
        private fun markFlatStallRun(
            s: Int, e: Int, advIdx: Int, advDist: Double, ts: LongArray,
            san: DoubleArray, stop: BooleanArray, dist: DoubleArray, gnss: DoubleArray?
        ): Int {
            var j = s; while (j < e && isFlatMove(dist[j], advDist, san[j])) j++
            for (k in s until j) if (ts[k] - ts[advIdx] > FLAT_DISTANCE_STALE_MS) markZero(k, san, stop, gnss, true)
            return j
        }
        private fun isFlatMove(d: Double, refD: Double, v: Double): Boolean =
            d.isFinite() && abs(d - refD) <= MIN_DISTANCE_ADVANCE_M && v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS
        private fun isPauseStep(ts: LongArray, mask: BooleanArray?, idx: Int): Boolean =
            (mask != null && idx < mask.size && mask[idx]) ||
                ExtendedRtsOdometrySmoother.isTimestampPauseGap(ts[idx - 1], ts[idx])
        private fun isWithinWindow(nowMs: Long, refMs: Long, winMs: Long): Boolean =
            refMs != Long.MIN_VALUE && abs(nowMs - refMs) <= winMs
        private fun maxTs(a: Long, b: Long): Long = if (a == Long.MIN_VALUE) b else max(a, b)
    }
}
