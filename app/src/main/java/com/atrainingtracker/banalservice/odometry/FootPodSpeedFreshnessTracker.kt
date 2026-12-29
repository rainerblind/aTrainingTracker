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
 * Pure-Kotlin physical foot-pod (`DeviceType.RUN_SPEED`) freshness tracker, `C^0` grade-scaled variance,
 * step-length & GNSS innovation burst gate, and ERTS sanitizer (`REQ-FIL-086.1`, `REQ-FIL-088.1`–`.2`).
 */
@Suppress("TooManyFunctions")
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
    private class SensorSlot(
        var active: Boolean = false, var sensorId: Long = DEFAULT_SENSOR_ID, var lastPktTs: Long = Long.MIN_VALUE
    ) {
        var hasDist = false; var flatStall = false
        var lastRepSpd = Double.NaN; var lastAccSpd = Double.NaN; var lastDistM = Double.NaN
        var lastCad = Double.NaN; var pendSpkSpd = Double.NaN
        var lastAccTs = Long.MIN_VALUE; var lastDistTs = Long.MIN_VALUE; var lastCadTs = Long.MIN_VALUE
        var pendSpkTs = Long.MIN_VALUE; var zeroVetoTs = Long.MIN_VALUE; var hardRejTs = Long.MIN_VALUE
    }
    private val lock = Any(); private val slots = Array(MAX_TRACKED_SENSORS) { SensorSlot() }
    /** Records cumulative foot-pod distance (`m`), arming per-slot stall guard and returning bounded delta. */
    fun recordDistance(
        sensorId: Long = DEFAULT_SENSOR_ID, accumulatedDistanceMeters: Double, timestampMs: Long
    ): Double {
        if (!accumulatedDistanceMeters.isFinite() || accumulatedDistanceMeters < 0.0) return 0.0
        return synchronized(lock) {
            val s = getOrAllocSlotLocked(sensorId, timestampMs)
            s.hasDist = true; s.lastPktTs = maxTs(s.lastPktTs, timestampMs)
            updateSlotDistanceLocked(s, accumulatedDistanceMeters, timestampMs)
        }
    }
    /** Records foot-pod cadence (`strides/min`) for standstill confirmation and step-length plausibility. */
    fun recordCadence(sensorId: Long = DEFAULT_SENSOR_ID, cadenceSpm: Double, timestampMs: Long) {
        if (cadenceSpm.isFinite() && cadenceSpm >= 0.0) synchronized(lock) {
            val s = getOrAllocSlotLocked(sensorId, timestampMs)
            s.lastCad = cadenceSpm; s.lastCadTs = maxTs(s.lastCadTs, timestampMs)
        }
    }
    /** Evaluates live calibrated foot-pod speed (`m/s`), enforcing step-length, GNSS, tail, spike & stall guards. */
    @JvmOverloads @Suppress("LongParameterList")
    fun recordSpeed(
        sensorId: Long = DEFAULT_SENSOR_ID, speedMps: Double, timestampMs: Long,
        isDistancePaused: Boolean = false, gnssImuCorroboratedMoving: Boolean = false,
        gnssSpeedMps: Double = Double.NaN, fallbackCadenceSpm: Double = Double.NaN
    ): SpeedIngestionDecision {
        if (!speedMps.isFinite() || speedMps < 0.0) return SpeedIngestionDecision(SpeedAction.IGNORE)
        return synchronized(lock) {
            expireSilentSlotsLocked(timestampMs, excludeSensorId = sensorId)
            val s = getOrAllocSlotLocked(sensorId, timestampMs)
            s.lastPktTs = maxTs(s.lastPktTs, timestampMs)
            when {
                speedMps > MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS -> {
                    markHardRejectedLocked(s, timestampMs); SpeedIngestionDecision(SpeedAction.IGNORE)
                }
                speedMps <= SPEED_ZERO_THRESHOLD_MPS -> handleZeroLocked(s, timestampMs, gnssImuCorroboratedMoving)
                else -> handlePosLocked(
                    s, speedMps, timestampMs, isDistancePaused,
                    gnssImuCorroboratedMoving, gnssSpeedMps, fallbackCadenceSpm
                )
            }
        }
    }
    /** Evaluates aggregate foot-pod freshness, standstill confirmation, and fault-veto state. */
    fun evaluateAt(
        timestampMs: Long, isDistancePaused: Boolean = false, gnssImuCorroboratedMoving: Boolean = false
    ): FootPodFreshnessState = synchronized(lock) {
        expireSilentSlotsLocked(timestampMs)
        var maxSpd = 0.0; var confirmedStop = false; var activeSlot = false; var zeroVetoed = false
        for (s in slots) {
            if (!s.active) continue
            if (isWithinWindow(timestampMs, s.zeroVetoTs, STALE_PACKET_TIMEOUT_MS)) zeroVetoed = true
            when (classifySlotLocked(s, timestampMs, isDistancePaused)) {
                SLOT_MOVING -> { maxSpd = max(maxSpd, s.lastAccSpd); activeSlot = true }
                SLOT_STOP_OR_STALL -> if (gnssImuCorroboratedMoving) zeroVetoed = true else {
                    confirmedStop = true; activeSlot = true
                }
            }
        }
        FootPodFreshnessState(
            maxSpd > 0.0, maxSpd <= 0.0 && confirmedStop && !gnssImuCorroboratedMoving,
            maxSpd, activeSlot, maxSpd <= 0.0 && zeroVetoed
        )
    }
    private fun classifySlotLocked(s: SensorSlot, tsMs: Long, paused: Boolean): Int {
        val inactive = !isWithinWindow(tsMs, s.lastPktTs, STALE_PACKET_TIMEOUT_MS) ||
            isWithinWindow(tsMs, s.hardRejTs, SPIKE_RECOVERY_WINDOW_MS)
        val fresh = !inactive && isWithinWindow(tsMs, s.lastAccTs, STALE_PACKET_TIMEOUT_MS)
        val mov = fresh && isPosSpeed(s.lastAccSpd)
        val stall = !inactive && (s.flatStall || (mov && isDistOverdue(s, tsMs, paused)))
        val zRep = !inactive && !mov && s.lastRepSpd.isFinite() && s.lastRepSpd <= SPEED_ZERO_THRESHOLD_MPS
        return when { stall || zRep -> SLOT_STOP_OR_STALL; mov -> SLOT_MOVING; else -> SLOT_IDLE }
    }
    fun removeSensor(sensorId: Long) = synchronized(lock) {
        for (i in slots.indices) if (slots[i].active && slots[i].sensorId == sensorId) slots[i] = SensorSlot()
    }
    fun reset() = synchronized(lock) { for (i in slots.indices) slots[i] = SensorSlot() }
    private fun updateSlotDistanceLocked(s: SensorSlot, distM: Double, tsMs: Long): Double = when {
        s.lastDistM.isNaN() -> { s.lastDistM = distM; s.lastDistTs = maxTs(s.lastDistTs, tsMs); 0.0 }
        distM > s.lastDistM + MIN_DISTANCE_ADVANCE_M -> {
            val prevTs = s.lastDistTs; val d = distM - s.lastDistM
            s.lastDistM = distM; s.lastDistTs = maxTs(s.lastDistTs, tsMs); s.flatStall = false
            val dtS = if (prevTs != Long.MIN_VALUE && tsMs > prevTs) (tsMs - prevTs) / MS_PER_S else -1.0
            val imp = if (dtS > 0.0) d / dtS else Double.NaN
            val inBurst = isWithinWindow(tsMs, s.hardRejTs, SPIKE_RECOVERY_WINDOW_MS)
            val cad = if (hasFreshCadence(s, tsMs)) s.lastCad else Double.NaN
            val badSpd = imp.isFinite() && (imp > MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS || isStepLengthImplausible(imp, cad))
            if (d <= MAX_PLAUSIBLE_DISTANCE_DELTA_M && !inBurst && !badSpd) d else 0.0
        }
        distM < s.lastDistM - MIN_DISTANCE_ADVANCE_M -> {
            s.lastDistM = distM; s.lastDistTs = tsMs; s.flatStall = false; 0.0
        }
        else -> 0.0
    }
    private fun handleZeroLocked(s: SensorSlot, tsMs: Long, movingCorrob: Boolean): SpeedIngestionDecision {
        s.pendSpkSpd = Double.NaN; s.pendSpkTs = Long.MIN_VALUE; s.hardRejTs = Long.MIN_VALUE
        s.lastRepSpd = 0.0; s.flatStall = false
        if (movingCorrob) {
            s.zeroVetoTs = tsMs; s.lastAccSpd = Double.NaN; s.lastAccTs = Long.MIN_VALUE
            return SpeedIngestionDecision(SpeedAction.FAULT_VETO)
        }
        s.zeroVetoTs = Long.MIN_VALUE; s.lastAccSpd = 0.0; s.lastAccTs = tsMs
        val act = if (hasFreshCadence(s, tsMs)) SpeedAction.ACCEPT else SpeedAction.CONFIRMED_STOP
        return SpeedIngestionDecision(act, 0.0)
    }
    @Suppress("LongParameterList")
    private fun handlePosLocked(
        s: SensorSlot, spd: Double, tsMs: Long, paused: Boolean, movingCorrob: Boolean,
        gnssSpeedMps: Double, fallbackCadenceSpm: Double
    ): SpeedIngestionDecision {
        val prevSpd = s.lastAccSpd; val prevTs = s.lastAccTs
        val flatSpd = s.lastRepSpd.isFinite() && abs(spd - s.lastRepSpd) <= SPEED_CHANGE_EPSILON_MPS
        val effCad = if (hasFreshCadence(s, tsMs)) s.lastCad else fallbackCadenceSpm
        val hardRej = isStepLengthImplausible(spd, effCad) || isGnssInnovationImplausible(spd, gnssSpeedMps) ||
            isPostBurstTailElevatedLocked(s, spd, tsMs, gnssSpeedMps)
        return when {
            hardRej -> { markHardRejectedLocked(s, tsMs); SpeedIngestionDecision(SpeedAction.IGNORE) }
            isSpikeLocked(s, prevSpd, prevTs, spd, tsMs) -> SpeedIngestionDecision(SpeedAction.IGNORE)
            flatSpd && isDistOverdue(s, tsMs, paused) -> {
                s.flatStall = true
                if (movingCorrob) {
                    s.zeroVetoTs = tsMs; SpeedIngestionDecision(SpeedAction.STALE_FLAT_DISTANCE)
                } else SpeedIngestionDecision(SpeedAction.CONFIRMED_STOP, 0.0)
            }
            else -> acceptPosLocked(s, spd, prevTs, tsMs, paused)
        }
    }
    private fun acceptPosLocked(
        s: SensorSlot, spd: Double, prevTs: Long, tsMs: Long, paused: Boolean
    ): SpeedIngestionDecision {
        s.flatStall = false; s.zeroVetoTs = Long.MIN_VALUE; s.hardRejTs = Long.MIN_VALUE
        val ok = !s.hasDist && !paused && prevTs != Long.MIN_VALUE && tsMs > prevTs
        val dtS = if (ok) (tsMs - prevTs) / MS_PER_S else -1.0
        val delta = if (dtS in 0.0..MAX_INDOOR_DELTA_DT_SEC) spd * dtS else 0.0
        s.lastRepSpd = spd; s.lastAccSpd = spd; s.lastAccTs = tsMs
        return SpeedIngestionDecision(SpeedAction.ACCEPT, spd, delta)
    }
    private fun markHardRejectedLocked(s: SensorSlot, tsMs: Long) {
        s.hardRejTs = tsMs; s.pendSpkSpd = Double.NaN; s.pendSpkTs = Long.MIN_VALUE
    }
    private fun isPostBurstTailElevatedLocked(s: SensorSlot, spd: Double, tsMs: Long, gnss: Double): Boolean {
        if (s.hardRejTs == Long.MIN_VALUE || (tsMs - s.hardRejTs) !in 0L..SPIKE_RECOVERY_WINDOW_MS) return false
        val prevFresh = s.lastAccTs != Long.MIN_VALUE && (tsMs - s.lastAccTs) in 0L..SPIKE_RECOVERY_MAX_PREV_AGE_MS
        val prevOk = prevFresh && s.lastAccSpd.isFinite() && s.lastAccSpd > SPEED_ZERO_THRESHOLD_MPS
        val ref = when {
            gnss.isFinite() && gnss >= GNSS_SPIKE_MIN_SPEED_MPS -> gnss; prevOk -> s.lastAccSpd; else -> Double.NaN
        }
        return ref.isFinite() && spd > max(ref * SPIKE_RECOVERY_RATIO, ref + SPIKE_RECOVERY_DELTA_MPS)
    }
    private fun isSpikeLocked(s: SensorSlot, prev: Double, prevTs: Long, spd: Double, tsMs: Long): Boolean {
        val hasPrev = prev.isFinite() && prev >= SPIKE_MIN_PREV_SPEED_MPS &&
            prevTs != Long.MIN_VALUE && (tsMs - prevTs) in 0L..SPIKE_WINDOW_MS
        val lim = if (hasPrev) max(prev * SPIKE_RATIO, prev + SPIKE_DELTA_MPS) else Double.POSITIVE_INFINITY
        val pFresh = s.pendSpkSpd.isFinite() && tsMs >= s.pendSpkTs &&
            isWithinWindow(tsMs, s.pendSpkTs, SPIKE_WINDOW_MS)
        val rej = hasPrev && spd > lim && !(pFresh && spd >= SPIKE_CORROBORATION_RATIO * s.pendSpkSpd)
        s.pendSpkSpd = if (rej) spd else Double.NaN; s.pendSpkTs = if (rej) tsMs else Long.MIN_VALUE
        return rej
    }
    private fun isDistOverdue(s: SensorSlot, tsMs: Long, paused: Boolean): Boolean =
        s.hasDist && !paused && s.lastDistTs != Long.MIN_VALUE && tsMs > s.lastDistTs &&
            (tsMs - s.lastDistTs) > FLAT_DISTANCE_STALE_MS
    private fun hasFreshCadence(s: SensorSlot, nowMs: Long): Boolean =
        s.lastCad.isFinite() && s.lastCad > 0.0 && isWithinWindow(nowMs, s.lastCadTs, STALE_PACKET_TIMEOUT_MS)
    private fun getOrAllocSlotLocked(sensorId: Long, nowMs: Long): SensorSlot {
        var freeIdx = -1; var oldestIdx = 0
        for (i in slots.indices) {
            val s = slots[i]
            if (s.active && s.sensorId == sensorId) return s
            if (!s.active && freeIdx < 0) freeIdx = i
            if (s.lastPktTs < slots[oldestIdx].lastPktTs) oldestIdx = i
        }
        val idx = if (freeIdx >= 0) freeIdx else oldestIdx
        return SensorSlot(active = true, sensorId = sensorId, lastPktTs = nowMs).also { slots[idx] = it }
    }
    private fun expireSilentSlotsLocked(nowMs: Long, excludeSensorId: Long? = null) {
        for (i in slots.indices) {
            val s = slots[i]
            val exp = s.lastPktTs != Long.MIN_VALUE && nowMs - s.lastPktTs > STALE_PACKET_TIMEOUT_MS
            if (s.active && s.sensorId != excludeSensorId && exp) slots[i] = SensorSlot()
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
        const val SPEED_CHANGE_EPSILON_MPS = 1e-3; const val MAX_TRACKED_SENSORS = 8; const val DEFAULT_SENSOR_ID = 0L
        const val MIN_STEP_LENGTH_GATE_CADENCE_SPM = 45.0; const val MAX_STRIDES_PER_MIN_BEFORE_STEPS_NORM = 140.0
        const val BASE_MAX_STEP_LENGTH_M = 2.20; const val SPRINT_MAX_STEP_LENGTH_M = 2.55
        const val SPRINT_CADENCE_RAMP_START_SPM = 105.0; const val SPRINT_CADENCE_RAMP_END_SPM = 125.0
        const val GNSS_SPIKE_MIN_SPEED_MPS = 0.5; const val GNSS_SPIKE_RATIO = 2.2; const val GNSS_SPIKE_DELTA_MPS = 3.0
        const val SPIKE_RECOVERY_WINDOW_MS = 2_500L; const val SPIKE_RECOVERY_MAX_PREV_AGE_MS = 15_000L
        const val SPIKE_RECOVERY_RATIO = 1.5; const val SPIKE_RECOVERY_DELTA_MPS = 1.2
        const val MAX_ERTS_BURST_SAMPLES = 20; const val ERTS_TAIL_DILATION_STEPS = 2
        private const val MS_PER_S = 1000.0; private const val STEPS_PER_STRIDE = 2.0
        private const val SEC_PER_MIN = 60.0; private const val BURST_CORROB_GNSS_FRACTION = 0.7
        private const val TAIL_ANCHOR_SEARCH_STEPS = 4; private const val TAIL_ANCHOR_MAX_GAP_MS = 10_000L
        private const val SLOT_IDLE = 0; private const val SLOT_MOVING = 1; private const val SLOT_STOP_OR_STALL = 2
        @JvmStatic fun normalizeCadenceStridesPerMin(cadenceSpm: Double): Double = when {
            !cadenceSpm.isFinite() || cadenceSpm <= 0.0 -> Double.NaN
            cadenceSpm > MAX_STRIDES_PER_MIN_BEFORE_STEPS_NORM -> cadenceSpm / STEPS_PER_STRIDE
            else -> cadenceSpm
        }
        @JvmStatic fun computeStepLengthM(speedMps: Double, cadenceSpm: Double): Double {
            val cad = normalizeCadenceStridesPerMin(cadenceSpm)
            return if (!speedMps.isFinite() || speedMps < 0.0 || !cad.isFinite()) Double.NaN
            else (speedMps * (SEC_PER_MIN / STEPS_PER_STRIDE)) / cad
        }
        @JvmStatic fun maxPlausibleStepLengthM(cadenceSpm: Double): Double {
            val cad = normalizeCadenceStridesPerMin(cadenceSpm)
            if (!cad.isFinite() || cad <= SPRINT_CADENCE_RAMP_START_SPM) return BASE_MAX_STEP_LENGTH_M
            val frac = ((cad - SPRINT_CADENCE_RAMP_START_SPM) /
                (SPRINT_CADENCE_RAMP_END_SPM - SPRINT_CADENCE_RAMP_START_SPM)).coerceIn(0.0, 1.0)
            return BASE_MAX_STEP_LENGTH_M + frac * (SPRINT_MAX_STEP_LENGTH_M - BASE_MAX_STEP_LENGTH_M)
        }
        @JvmStatic fun isStepLengthImplausible(speedMps: Double, cadenceSpm: Double): Boolean {
            val cad = normalizeCadenceStridesPerMin(cadenceSpm)
            val armed = speedMps.isFinite() && speedMps > SPEED_ZERO_THRESHOLD_MPS &&
                cad.isFinite() && cad >= MIN_STEP_LENGTH_GATE_CADENCE_SPM
            return armed && computeStepLengthM(speedMps, cad) > maxPlausibleStepLengthM(cad)
        }
        @JvmStatic fun isGnssInnovationImplausible(speedMps: Double, gnssSpeedMps: Double): Boolean {
            val armed = speedMps.isFinite() && speedMps > SPEED_ZERO_THRESHOLD_MPS &&
                gnssSpeedMps.isFinite() && gnssSpeedMps >= GNSS_SPIKE_MIN_SPEED_MPS
            return armed && speedMps > max(gnssSpeedMps * GNSS_SPIKE_RATIO, gnssSpeedMps + GNSS_SPIKE_DELTA_MPS)
        }
        @JvmStatic fun computeGradeAdjustedVariance(slopeFraction: Double): Double {
            if (!slopeFraction.isFinite()) return BASE_SPEED_VARIANCE_MPS2
            val ex = max(0.0, abs(slopeFraction) - GRADE_DEADBAND_FRACTION)
            val add = min(MAX_GRADE_SPEED_VARIANCE_MPS2 - BASE_SPEED_VARIANCE_MPS2, GRADE_VARIANCE_SCALE * ex * ex)
            return BASE_SPEED_VARIANCE_MPS2 + add
        }
        private class SanCtx(
            val ts: LongArray, val san: DoubleArray, val cads: DoubleArray?,
            val gnss: DoubleArray?, val masked: BooleanArray, val stop: BooleanArray
        )
        @JvmStatic @JvmOverloads
        fun sanitizeErtsFootPodSeries(
            ts: LongArray, spds: DoubleArray, dists: DoubleArray? = null,
            cads: DoubleArray? = null, gnss: DoubleArray? = null, pause: BooleanArray? = null
        ): ErtsFootPodSanitizationResult {
            val n = min(ts.size, spds.size); val stop = BooleanArray(n); val newlyMasked = BooleanArray(n)
            val san = initSanitizedSpeeds(n, spds, newlyMasked)
            if (n == 0) return ErtsFootPodSanitizationResult(san, stop)
            val vDist = dists?.takeIf { it.size >= n && it.any { d -> d.isFinite() && d >= 0.0 } }
            val ctx = SanCtx(ts, san, cads, gnss, newlyMasked, stop); var seg = 0
            while (seg < n) {
                var end = seg + 1
                while (end < n && !isPauseStep(ts, pause, end)) end++
                sanitizeBurstSegment(seg, end, ctx)
                if (vDist != null) sanitizeFlatSeg(seg, end, vDist, ctx)
                applyZeroRange(seg, end, ctx); seg = end
            }
            return ErtsFootPodSanitizationResult(san, stop)
        }
        private fun initSanitizedSpeeds(n: Int, spds: DoubleArray, masked: BooleanArray): DoubleArray =
            DoubleArray(n) { i ->
                val v = spds[i]
                when {
                    v.isFinite() && v in 0.0..MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS -> v
                    v.isFinite() && v > MAX_PLAUSIBLE_FOOT_POD_SPEED_MPS -> { masked[i] = true; Double.NaN }
                    else -> Double.NaN
                }
            }
        private fun sanitizeBurstSegment(s: Int, e: Int, ctx: SanCtx) {
            for (i in s until e) {
                val v = ctx.san[i]; if (!isPosSpeed(v)) continue
                val cadBad = ctx.cads != null && isStepLengthImplausible(v, ctx.cads.getOrNull(i) ?: Double.NaN)
                val gnssBad = ctx.gnss != null && isGnssInnovationImplausible(v, localGnssMedian(s, e, i, ctx))
                if (cadBad || gnssBad) { ctx.san[i] = Double.NaN; ctx.masked[i] = true }
            }
            maskIsolatedSpikes(s, e, ctx); gateDiscontinuousBursts(s, e, ctx); dilateBurstTails(s, e, ctx)
        }
        private fun maskIsolatedSpikes(s: Int, e: Int, ctx: SanCtx) {
            for (i in s + 1 until e - 1) {
                val v = ctx.san[i]; val p = ctx.san[i - 1]; val nx = ctx.san[i + 1]
                val tsOk = nearSpike(ctx.ts[i], ctx.ts[i - 1]) && nearSpike(ctx.ts[i + 1], ctx.ts[i])
                val nbOk = isPosSpeed(v) && p.isFinite() && nx.isFinite(); if (tsOk && nbOk) {
                    val lim = max(max(p, nx) * SPIKE_RATIO, max(p, nx) + SPIKE_DELTA_MPS)
                    if (v > lim) { ctx.san[i] = Double.NaN; ctx.masked[i] = true }
                }
            }
        }
        private fun gateDiscontinuousBursts(s: Int, e: Int, ctx: SanCtx) {
            var i = s
            while (i < e - 2) {
                val left = ctx.san[i]; val bStart = i + 1; val entry = ctx.san[bStart]
                val leftLim = max(left * SPIKE_RATIO, left + SPIKE_DELTA_MPS)
                val stepOk = left.isFinite() && entry.isFinite() && nearSpike(ctx.ts[bStart], ctx.ts[i])
                if (!stepOk || entry <= leftLim) { i++; continue }
                var bEnd = bStart + 1
                while (canExtendBurst(bEnd, bStart, e, ctx, leftLim)) bEnd++
                val rIdx = findBurstRightAnchor(bEnd, e, ctx, leftLim)
                if (bEnd - bStart >= 2 && rIdx >= 0) {
                    maskBurstIfUncorroborated(bStart, bEnd, max(left, ctx.san[rIdx]), ctx); i = rIdx
                } else i = bEnd
            }
        }
        private fun canExtendBurst(k: Int, bStart: Int, e: Int, ctx: SanCtx, leftLim: Double): Boolean {
            if (k >= e || (k - bStart) >= MAX_ERTS_BURST_SAMPLES) return false
            val v = ctx.san[k]; return v.isFinite() && v > leftLim && nearSpike(ctx.ts[k], ctx.ts[k - 1])
        }
        private fun maskBurstIfUncorroborated(bStart: Int, bEnd: Int, ref: Double, ctx: SanCtx) {
            val thr = max(ref * SPIKE_RATIO, ref + SPIKE_DELTA_MPS)
            val corrob = ctx.gnss != null && (bStart until bEnd).any { k ->
                val g = ctx.gnss.getOrNull(k) ?: Double.NaN
                g.isFinite() && g > thr * BURST_CORROB_GNSS_FRACTION && !isGnssInnovationImplausible(ctx.san[k], g)
            }
            if (!corrob && (bStart until bEnd).all { ctx.san[it] > thr }) {
                for (k in bStart until bEnd) { ctx.san[k] = Double.NaN; ctx.masked[k] = true }
            }
        }
        private fun findBurstRightAnchor(bEnd: Int, e: Int, ctx: SanCtx, leftLim: Double): Int {
            if (bEnd >= e || !ctx.san[bEnd].isFinite() || !nearSpike(ctx.ts[bEnd], ctx.ts[bEnd - 1])) return -1
            val vEnd = ctx.san[bEnd]; val nx = bEnd + 1
            val nxOk = nx < e && ctx.san[nx].isFinite() && nearSpike(ctx.ts[nx], ctx.ts[bEnd])
            val tailDrop = nxOk && ctx.san[nx] < vEnd && vEnd > ctx.san[nx] * SPIKE_RECOVERY_RATIO
            return if (tailDrop && ctx.san[nx] <= leftLim) nx else bEnd
        }
        private fun dilateBurstTails(s: Int, e: Int, ctx: SanCtx) {
            val tail = BooleanArray(e - s)
            for (i in s until e) {
                val v = ctx.san[i]
                val dir = if (isPosSpeed(v) && !ctx.masked[i]) findAdjacentMaskedDir(s, e, i, ctx) else 0
                if (dir != 0) {
                    val gRef = if (ctx.gnss != null) localGnssMedian(s, e, i, ctx) else Double.NaN
                    val ref = if (gRef.isFinite() && gRef >= GNSS_SPIKE_MIN_SPEED_MPS) gRef
                    else findCleanSideAnchor(s, e, i, -dir, ctx)
                    val lim = max(ref * SPIKE_RECOVERY_RATIO, ref + SPIKE_RECOVERY_DELTA_MPS)
                    if (ref.isFinite() && v > lim) tail[i - s] = true
                }
            }
            for (i in s until e) if (tail[i - s]) ctx.san[i] = Double.NaN
        }
        private fun findAdjacentMaskedDir(s: Int, e: Int, i: Int, ctx: SanCtx): Int {
            for (d in 1..ERTS_TAIL_DILATION_STEPS) {
                val left = i - d >= s && ctx.masked[i - d] && nearRec(ctx.ts[i], ctx.ts[i - d])
                val right = i + d < e && ctx.masked[i + d] && nearRec(ctx.ts[i + d], ctx.ts[i])
                if (left || right) return if (left) -1 else 1
            }
            return 0
        }
        private fun findCleanSideAnchor(s: Int, e: Int, i: Int, dir: Int, ctx: SanCtx): Double {
            for (step in 1..TAIL_ANCHOR_SEARCH_STEPS) {
                val k = i + dir * step
                if (k !in s until e || !isWithinWindow(ctx.ts[k], ctx.ts[i], TAIL_ANCHOR_MAX_GAP_MS)) break
                if (ctx.san[k].isFinite() && !ctx.masked[k]) return ctx.san[k]
            }
            return Double.NaN
        }
        private fun localGnssMedian(s: Int, e: Int, i: Int, ctx: SanCtx): Double {
            var a = Double.NaN; var b = Double.NaN; var c = Double.NaN; var cnt = 0
            for (k in max(s, i - 1)..min(e - 1, i + 1)) {
                val g = ctx.gnss?.getOrNull(k) ?: Double.NaN
                if (g.isFinite() && g >= 0.0 && nearSpike(ctx.ts[k], ctx.ts[i])) {
                    when (cnt++) { 0 -> a = g; 1 -> b = g; else -> c = g }
                }
            }
            return when (cnt) {
                0 -> Double.NaN; 1 -> a; 2 -> (a + b) / STEPS_PER_STRIDE
                else -> a + b + c - min(a, min(b, c)) - max(a, max(b, c))
            }
        }
        private fun markZero(i: Int, ctx: SanCtx, allowStop: Boolean) {
            val g = ctx.gnss?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
            if (g != null && g > FAULT_VETO_MIN_GNSS_SPEED_MPS) { ctx.san[i] = Double.NaN; ctx.stop[i] = false }
            else if (allowStop) { ctx.san[i] = 0.0; ctx.stop[i] = true }
        }
        private fun applyZeroRange(s: Int, e: Int, ctx: SanCtx) {
            for (k in s until e) if (ctx.san[k].isFinite() && ctx.san[k] <= SPEED_ZERO_THRESHOLD_MPS) {
                val c = ctx.cads?.getOrNull(k)?.takeIf { it.isFinite() && it >= 0.0 }
                markZero(k, ctx, allowStop = c == null || c <= 0.0)
            }
        }
        private fun sanitizeFlatSeg(s: Int, e: Int, dist: DoubleArray, ctx: SanCtx) {
            var advIdx = -1; var advDist = Double.NaN; var i = s
            while (i < e) {
                val d = dist[i]; val ok = d.isFinite() && d >= 0.0
                if (ok && (advIdx < 0 || abs(d - advDist) > MIN_DISTANCE_ADVANCE_M)) { advIdx = i; advDist = d; i++ }
                else if (ok && isPosSpeed(ctx.san[i])) i = markFlatRun(i, e, advIdx, advDist, dist, ctx) else i++
            }
        }
        private fun markFlatRun(s: Int, e: Int, advIdx: Int, advDist: Double, dist: DoubleArray, ctx: SanCtx): Int {
            var j = s; while (j < e && isFlatMove(dist[j], advDist, ctx.san[j])) j++
            for (k in s until j) if (ctx.ts[k] - ctx.ts[advIdx] > FLAT_DISTANCE_STALE_MS) markZero(k, ctx, true)
            return j
        }
        private fun isFlatMove(d: Double, refD: Double, v: Double): Boolean =
            d.isFinite() && abs(d - refD) <= MIN_DISTANCE_ADVANCE_M && isPosSpeed(v)
        private fun isPosSpeed(v: Double): Boolean = v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS
        private fun nearSpike(t1: Long, t2: Long): Boolean = isWithinWindow(t1, t2, SPIKE_WINDOW_MS)
        private fun nearRec(t1: Long, t2: Long): Boolean = isWithinWindow(t1, t2, SPIKE_RECOVERY_WINDOW_MS)
        private fun isPauseStep(ts: LongArray, mask: BooleanArray?, idx: Int): Boolean =
            (mask != null && idx < mask.size && mask[idx]) ||
                ExtendedRtsOdometrySmoother.isTimestampPauseGap(ts[idx - 1], ts[idx])
        private fun isWithinWindow(nowMs: Long, refMs: Long, winMs: Long): Boolean =
            refMs != Long.MIN_VALUE && abs(nowMs - refMs) <= winMs
        private fun maxTs(a: Long, b: Long): Long = if (a == Long.MIN_VALUE) b else max(a, b)
    }
}
