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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin 200 Hz Polar H10 chest accelerometer biomechanics estimator (`ATT-8018`, `REQ-SET-116`).
 *
 * Pipeline:
 * 1. Continuous `~0.25 Hz` 3D low-pass gravity alignment projecting sternum acceleration onto true
 *    world vertical (`m/s^2`), making estimates immune to strap tilt or inverted orientation.
 * 2. Per-step zero-mean detrended double integration producing peak-to-trough **Vertical
 *    Oscillation** (`cm`, bounded within physiological `5.0..13.0 cm` plausibility, smoothed across
 *    a `6`-step rolling window without quadratic integration drift), suppressed to `null` during
 *    walking (`< 130 steps/min`) to match GCT and ATT Fused.
 * 3. Harmonized `8.0 Hz` Cavagna positive-impulse **Ground Contact Time** (`T_step - 0.760 * I_+ / g`,
 *    `ms`, `140..400 ms` bounds, rolling smoothed, `REQ-FIL-079.1`) alongside decoupled `0.168`-relative
 *    stance-crossing timing feeding SO(3)-invariant 3D sternum **Ground Contact Balance** (`%` Left
 *    share, `ATT-10359`, `REQ-SET-149`), suppressed to `null` during walking (`< 130 steps/min`),
 *    standstill (`>= 2.5 s`), gaps (`> 500 ms`), low sample rates, or low lateral parity SNR.
 */
class PolarH10RunningDynamicsEstimator(
    private val onVerticalOscillation: (Double?) -> Unit = {},
    private val onGroundContactTime: (Double?) -> Unit = {},
    private val onGroundContactBalance: (Double?) -> Unit = {}
) {

    // 0.25 Hz gravity direction tracker (mG) and normalized e_Up unit vector
    private var gravInitialized = false
    private var gravXMg = 0.0
    private var gravYMg = 0.0
    private var gravZMg = 0.0
    private val gravityUnit = DoubleArray(3)

    // Sample timing & 200 Hz guard
    private var lastRawTsMs = Long.MIN_VALUE
    private var avgDtMs = DEFAULT_DT_MS
    private var lastMotionTsMs = 0L
    private var isStandstillCleared = true

    // 1.2-4.0 Hz bandpass at 200 Hz for step-boundary peak detection & 8.0 Hz stance LPF for Cavagna GCT
    private val stepBandPass = BiquadBandPass(FS_200_HZ, STEP_HPF_HZ, STEP_LPF_HZ)
    private val stanceLpf = BiquadSection.lowPass(FS_200_HZ, STANCE_LPF_HZ)
    private var bpPrev2 = 0.0
    private var bpPrev1 = 0.0
    private var bpPrev1Idx = -1
    private var bpEnvelope = 0.0
    private var lastStepPeakTsMs = 0L
    private var externalCadenceStepsPerMin = 0.0

    // Continuous rolling sample buffers (stores ~3s at 200 Hz for centered step & stance analysis)
    private val historyDynMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historyDynXMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historyDynYMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historyDynZMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historySmoothMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historyStanceLpfMps2 = DoubleArray(HISTORY_CAPACITY)
    private val historyTsMs = LongArray(HISTORY_CAPACITY)
    private var totalPushed = 0

    private var lastStanceIcIdx = -1
    private var lastStanceToIdx = -1
    private var lastBalanceGctMs = Double.NaN
    private val balanceTracker = PolarH10GroundContactBalanceTracker(
        historyDynXMps2, historyDynYMps2, historyDynZMps2, HISTORY_CAPACITY, gravityUnit, onGroundContactBalance
    )

    // Pending peak waiting ~half-step for right flight valley completion to compute VO & GCT
    private var prevStepPeakSampleIdx = -1
    private var pendingPeakSampleIdx = -1
    private var prevConfirmedPeakSampleIdx = -1

    // 6-step rolling smoothing windows (within 5-8 step requirement)
    private val voWindow = DoubleArray(SMOOTH_WINDOW_STEPS)
    private var voHead = 0
    private var voCount = 0

    private val gctWindow = DoubleArray(SMOOTH_WINDOW_STEPS)
    private var gctHead = 0
    private var gctCount = 0

    /** Latest smoothed Vertical Oscillation in `cm`, or `null` when suppressed (`< 130 spm` / standstill). */
    var latestVerticalOscillationCm: Double? = null
        private set

    /** Latest smoothed Ground Contact Time in `ms`, or `null` when suppressed (`< 130 spm` / standstill). */
    var latestGroundContactTimeMs: Double? = null
        private set

    /** Latest smoothed Ground Contact Balance (`%` Left share), or `null` when suppressed. */
    val latestGroundContactBalancePct: Double?
        get() = balanceTracker.latestGroundContactBalancePct

    /**
     * Supplies external running cadence in `steps/min` (e.g., `2 * strides/min` from
     * [PolarLiveRunningCadenceEstimator]) to reinforce `< 130 spm` walking VO & GCT suppression.
     */
    fun setCurrentCadenceStepsPerMin(stepsPerMin: Double) {
        externalCadenceStepsPerMin = if (stepsPerMin.isFinite() && stepsPerMin > 0.0) stepsPerMin else 0.0
    }

    /**
     * Clears filter memories, rolling buffers, and emits `null` for all dynamics channels if active.
     */
    fun reset() {
        gravInitialized = false
        gravXMg = 0.0
        gravYMg = 0.0
        gravZMg = 0.0
        gravityUnit.fill(0.0)
        lastRawTsMs = Long.MIN_VALUE
        avgDtMs = DEFAULT_DT_MS
        lastMotionTsMs = 0L
        isStandstillCleared = true
        stepBandPass.reset()
        stanceLpf.reset()
        bpPrev2 = 0.0; bpPrev1 = 0.0; bpPrev1Idx = -1; bpEnvelope = 0.0
        lastStepPeakTsMs = 0L; externalCadenceStepsPerMin = 0.0; totalPushed = 0
        prevStepPeakSampleIdx = -1; pendingPeakSampleIdx = -1; prevConfirmedPeakSampleIdx = -1
        lastStanceIcIdx = -1; lastStanceToIdx = -1; lastBalanceGctMs = Double.NaN
        suppressVo()
        suppressGct()
        balanceTracker.suppress()
    }

    /**
     * Ingests one 3-axis Polar H10 `ACC` sample (`mG`) with timestamp `timestampMs` (`ms`).
     */
    fun onAccSample(xMg: Int, yMg: Int, zMg: Int, timestampMs: Long) {
        val resolvedTs = resolveTimestamp(timestampMs)
        val dtMs = if (lastRawTsMs == Long.MIN_VALUE) DEFAULT_DT_MS else (resolvedTs - lastRawTsMs).toDouble()
        if (lastRawTsMs != Long.MIN_VALUE && dtMs > MAX_GAP_MS) {
            resetForGap()
        } else if (lastRawTsMs != Long.MIN_VALUE && dtMs in 1.0..100.0) {
            avgDtMs = 0.92 * avgDtMs + 0.08 * dtMs
        }
        lastRawTsMs = resolvedTs

        val dtSec = (dtMs.coerceIn(1.0, 50.0)) / MILLIS_PER_SEC
        val idx = totalPushed
        val ringSlot = idx % HISTORY_CAPACITY
        val aDynMps2 = projectOntoVerticalAxis(xMg.toDouble(), yMg.toDouble(), zMg.toDouble(), dtSec, ringSlot)

        historyDynMps2[ringSlot] = aDynMps2
        historyTsMs[ringSlot] = resolvedTs
        historySmoothMps2[ringSlot] = compute3TapSmooth(idx, aDynMps2)
        historyStanceLpfMps2[ringSlot] = stanceLpf.process(aDynMps2)
        totalPushed++

        val bpCurr = stepBandPass.step(aDynMps2)
        bpEnvelope = max(abs(bpCurr), bpEnvelope * ENVELOPE_DECAY_200HZ)

        if (abs(bpCurr) >= MOTION_THRESHOLD_MPS2) {
            lastMotionTsMs = resolvedTs
            isStandstillCleared = false
        } else if (!isStandstillCleared && lastMotionTsMs > 0L && resolvedTs - lastMotionTsMs >= STANDSTILL_TIMEOUT_MS) {
            clearStandstill()
        }

        val isHighRate200Hz = avgDtMs <= MAX_200HZ_DT_MS
        if (!isStandstillCleared && isHighRate200Hz) {
            detectAndAnalyzeStepPeak(bpCurr, idx, resolvedTs)
        } else if (!isHighRate200Hz) {
            suppressVo()
            suppressGct()
            balanceTracker.suppress()
        }
    }

    private fun resolveTimestamp(timestampMs: Long): Long {
        if (timestampMs > 0L) {
            return if (lastRawTsMs != Long.MIN_VALUE && timestampMs < lastRawTsMs) lastRawTsMs else timestampMs
        }
        return if (lastRawTsMs == Long.MIN_VALUE) DEFAULT_DT_MS.toLong() else lastRawTsMs + DEFAULT_DT_MS.toLong()
    }

    private fun resetForGap() {
        avgDtMs = DEFAULT_DT_MS
        stepBandPass.reset()
        stanceLpf.reset()
        bpPrev2 = 0.0
        bpPrev1 = 0.0
        bpPrev1Idx = -1
        bpEnvelope = 0.0
        lastStepPeakTsMs = 0L
        prevStepPeakSampleIdx = -1
        pendingPeakSampleIdx = -1
        prevConfirmedPeakSampleIdx = -1
        lastStanceIcIdx = -1
        lastStanceToIdx = -1
        lastBalanceGctMs = Double.NaN
        totalPushed = 0
        suppressVo()
        suppressGct()
        balanceTracker.suppress()
    }

    private fun projectOntoVerticalAxis(
        xMg: Double,
        yMg: Double,
        zMg: Double,
        dtSec: Double,
        ringSlot: Int
    ): Double {
        if (!gravInitialized) {
            gravInitialized = true
            gravXMg = xMg
            gravYMg = yMg
            gravZMg = zMg
        } else {
            val alpha = 1.0 - exp(-2.0 * PI * GRAVITY_LPF_HZ * dtSec)
            gravXMg += alpha * (xMg - gravXMg)
            gravYMg += alpha * (yMg - gravYMg)
            gravZMg += alpha * (zMg - gravZMg)
        }

        val gravMag = sqrt(gravXMg * gravXMg + gravYMg * gravYMg + gravZMg * gravZMg)
        if (gravMag < MIN_GRAVITY_MG) {
            gravityUnit.fill(0.0)
            historyDynXMps2[ringSlot] = 0.0; historyDynYMps2[ringSlot] = 0.0; historyDynZMps2[ringSlot] = 0.0
            return 0.0
        }
        gravityUnit[0] = gravXMg / gravMag; gravityUnit[1] = gravYMg / gravMag; gravityUnit[2] = gravZMg / gravMag
        historyDynXMps2[ringSlot] = ((xMg - gravXMg) / MG_PER_G) * GRAVITY_MPS2
        historyDynYMps2[ringSlot] = ((yMg - gravYMg) / MG_PER_G) * GRAVITY_MPS2
        historyDynZMps2[ringSlot] = ((zMg - gravZMg) / MG_PER_G) * GRAVITY_MPS2

        val projMg = (xMg * gravXMg + yMg * gravYMg + zMg * gravZMg) / gravMag
        return ((projMg - gravMag) / MG_PER_G) * GRAVITY_MPS2
    }

    private fun compute3TapSmooth(idx: Int, currentVal: Double): Double {
        if (idx < 2) return currentVal
        val aPrev2 = historyDynMps2[(idx - 2) % HISTORY_CAPACITY]
        val aPrev1 = historyDynMps2[(idx - 1) % HISTORY_CAPACITY]
        return 0.25 * aPrev2 + 0.5 * aPrev1 + 0.25 * currentVal
    }

    private fun detectAndAnalyzeStepPeak(bpCurr: Double, currIdx: Int, currTsMs: Long) {
        val threshold = max(MIN_STEP_PEAK_MPS2, STEP_PEAK_RATIO * bpEnvelope)
        if (bpPrev1Idx >= 0 && bpPrev1 >= bpPrev2 && bpPrev1 > bpCurr && bpPrev1 >= threshold) {
            val peakTsMs = historyTsMs[bpPrev1Idx % HISTORY_CAPACITY]
            val deltaMs = peakTsMs - lastStepPeakTsMs
            if (lastStepPeakTsMs == 0L || deltaMs >= MIN_STEP_INTERVAL_MS) {
                lastStepPeakTsMs = peakTsMs
                onNewStepPeak(bpPrev1Idx)
            }
        }
        bpPrev2 = bpPrev1
        bpPrev1 = bpCurr
        bpPrev1Idx = currIdx

        // Evaluate pending stance peak once ~220 ms of post-peak toe-off trajectory has arrived.
        val pendingIdx = pendingPeakSampleIdx
        if (pendingIdx >= 0 && currTsMs - historyTsMs[pendingIdx % HISTORY_CAPACITY] >= TOE_OFF_LOOKAHEAD_MS) {
            if (totalPushed - pendingIdx <= HISTORY_CAPACITY - 8) {
                analyzeCompletedStancePeak(pendingIdx)
            }
            prevConfirmedPeakSampleIdx = pendingIdx
            pendingPeakSampleIdx = -1
        }
    }

    private fun onNewStepPeak(peakIdx: Int) {
        if (pendingPeakSampleIdx >= 0 && totalPushed - pendingPeakSampleIdx <= HISTORY_CAPACITY - 8) {
            analyzeCompletedStancePeak(pendingPeakSampleIdx)
            prevConfirmedPeakSampleIdx = pendingPeakSampleIdx
        }
        analyzeCompletedVoStep(prevStepPeakSampleIdx, peakIdx)
        prevStepPeakSampleIdx = peakIdx
        pendingPeakSampleIdx = peakIdx
    }

    private fun analyzeCompletedVoStep(prevPeakIdx: Int, peakIdx: Int) {
        if (prevPeakIdx < 0 || totalPushed - prevPeakIdx >= HISTORY_CAPACITY) return
        val stepIntervalMs = historyTsMs[peakIdx % HISTORY_CAPACITY] - historyTsMs[prevPeakIdx % HISTORY_CAPACITY]
        if (stepIntervalMs !in MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS) return

        if (computeEffectiveCadenceSpm(stepIntervalMs) < WALKING_CADENCE_CUTOFF_SPM) {
            suppressVo()
        } else {
            integrateVerticalOscillationCm(prevPeakIdx, peakIdx)?.let(::publishRollingVo)
        }
    }

    private fun integrateVerticalOscillationCm(startIdx: Int, endIdx: Int): Double? {
        val count = endIdx - startIdx + 1
        if (count < MIN_STEP_SAMPLES || totalPushed - startIdx >= HISTORY_CAPACITY) return null

        val durationSec = (historyTsMs[endIdx % HISTORY_CAPACITY] - historyTsMs[startIdx % HISTORY_CAPACITY]) / MILLIS_PER_SEC
        if (durationSec !in MIN_STEP_DURATION_SEC..MAX_STEP_DURATION_SEC) return null
        val dt = durationSec / (count - 1)

        var sumA = 0.0
        for (k in 0 until count) {
            sumA += historyDynMps2[(startIdx + k) % HISTORY_CAPACITY]
        }
        val meanA = sumA / count

        val vel = DoubleArray(count)
        for (k in 1 until count) {
            val aPrev = historyDynMps2[(startIdx + k - 1) % HISTORY_CAPACITY] - meanA
            val aCurr = historyDynMps2[(startIdx + k) % HISTORY_CAPACITY] - meanA
            vel[k] = vel[k - 1] + 0.5 * (aPrev + aCurr) * dt
        }

        // Remove linear endpoint trend + residual mean from velocity before second integration.
        val slopeV = (vel[count - 1] - vel[0]) / (count - 1)
        var sumV = 0.0
        for (k in 0 until count) {
            vel[k] -= vel[0] + slopeV * k
            sumV += vel[k]
        }
        val meanV = sumV / count
        for (k in 0 until count) {
            vel[k] -= meanV
        }

        val pos = DoubleArray(count)
        for (k in 1 until count) {
            pos[k] = pos[k - 1] + 0.5 * (vel[k - 1] + vel[k]) * dt
        }
        val slopeZ = (pos[count - 1] - pos[0]) / (count - 1)
        var minZ = Double.POSITIVE_INFINITY
        var maxZ = Double.NEGATIVE_INFINITY
        for (k in 0 until count) {
            val zDetrend = pos[k] - (pos[0] + slopeZ * k)
            if (zDetrend < minZ) minZ = zDetrend
            if (zDetrend > maxZ) maxZ = zDetrend
        }
        val voCm = (maxZ - minZ) * CM_PER_METER
        return if (voCm.isFinite() && voCm in RAW_VO_SANITY_MIN_CM..RAW_VO_SANITY_MAX_CM) voCm else null
    }

    private fun analyzeCompletedStancePeak(peakIdx: Int) {
        val prevIdx = prevConfirmedPeakSampleIdx
        val stepIntervalMs = if (prevIdx >= 0 && totalPushed - prevIdx < HISTORY_CAPACITY) {
            historyTsMs[peakIdx % HISTORY_CAPACITY] - historyTsMs[prevIdx % HISTORY_CAPACITY]
        } else {
            return
        }
        if (stepIntervalMs < MIN_STEP_INTERVAL_MS || stepIntervalMs > MAX_STEP_INTERVAL_MS) return

        val effectiveCadenceSpm = computeEffectiveCadenceSpm(stepIntervalMs)

        // Suppress GCT and balance cleanly during walking (< 130 spm) where double-support occurs.
        if (effectiveCadenceSpm < WALKING_CADENCE_CUTOFF_SPM) {
            suppressGct()
            balanceTracker.suppress()
            return
        }

        val gctMs = detectStanceDurationMs(peakIdx, stepIntervalMs.toDouble(), (stepIntervalMs / avgDtMs).toInt())
            ?: return
        publishRollingGct(gctMs)
        val stanceTsMs = historyTsMs[peakIdx % HISTORY_CAPACITY]
        if (lastStanceIcIdx >= 0 && lastStanceToIdx >= 0) {
            val balGctMs = if (lastBalanceGctMs.isFinite()) lastBalanceGctMs else gctMs
            balanceTracker.onStance(lastStanceIcIdx, peakIdx, lastStanceToIdx, stanceTsMs, balGctMs, totalPushed)
        }
    }

    private fun computeEffectiveCadenceSpm(stepIntervalMs: Long): Double {
        val stepCadenceSpm = MILLIS_PER_MINUTE / stepIntervalMs.toDouble()
        return if (externalCadenceStepsPerMin > 0.0) {
            0.5 * (externalCadenceStepsPerMin + stepCadenceSpm)
        } else {
            stepCadenceSpm
        }
    }

    @Suppress("ReturnCount")
    private fun detectStanceDurationMs(peakIdx: Int, stepIntervalMs: Double, approxStepSamples: Int): Double? {
        lastStanceIcIdx = -1; lastStanceToIdx = -1; lastBalanceGctMs = Double.NaN
        val halfSpan = (approxStepSamples / 2).coerceIn(18, 70)
        val leftBound = max(max(0, totalPushed - HISTORY_CAPACITY + 2), peakIdx - halfSpan)
        val rightBound = min(totalPushed - 2, peakIdx + halfSpan)
        if (peakIdx - leftBound < 8 || rightBound - peakIdx < 8) return null

        // Decoupled 0.168-relative IC/TO bounds exclusively for balanceTracker (TST-SET-149).
        val aPeak = smoothAt(peakIdx)
        val floor = 0.5 * (minInRange(historySmoothMps2, leftBound, peakIdx - 1) +
            minInRange(historySmoothMps2, peakIdx + 1, rightBound))
        val amplitude = aPeak - floor
        if (amplitude.isFinite() && amplitude >= MIN_STANCE_AMPLITUDE_MPS2) {
            val thr = floor + STANCE_BOUNDARY_FRACTION * amplitude
            val rawBalMs = findRightCrossingMs(peakIdx, rightBound, thr) - findLeftCrossingMs(peakIdx, leftBound, thr)
            if (rawBalMs.isFinite() && rawBalMs in MIN_VALID_GCT_MS..MAX_VALID_GCT_MS) lastBalanceGctMs = rawBalMs
        }
        return computeImpulseFlightGctMs(peakIdx, leftBound, rightBound, stepIntervalMs)
    }

    @Suppress("ReturnCount")
    private fun computeImpulseFlightGctMs(
        bpPeakIdx: Int, leftBound: Int, rightBound: Int, stepIntervalMs: Double
    ): Double? {
        val searchLeft = max(leftBound, bpPeakIdx - STANCE_PEAK_SEARCH_BACK_SAMPLES)
        val searchRight = min(rightBound, bpPeakIdx + STANCE_PEAK_SEARCH_FWD_SAMPLES)
        var peak8 = bpPeakIdx; var aPeak8 = stanceLpfAt(bpPeakIdx)
        for (i in searchLeft..searchRight) {
            val v = stanceLpfAt(i); if (v > aPeak8) { aPeak8 = v; peak8 = i }
        }
        if (peak8 <= leftBound || peak8 >= rightBound || !aPeak8.isFinite()) return null
        val floor8 = 0.5 * (minInRange(historyStanceLpfMps2, leftBound, peak8 - 1) +
            minInRange(historyStanceLpfMps2, peak8 + 1, rightBound))
        val amplitude8 = aPeak8 - floor8
        if (!amplitude8.isFinite() || amplitude8 < MIN_IMPULSE_STANCE_AMPLITUDE_MPS2) return null
        val impulseMps = integratePositiveStanceImpulse(peak8, leftBound, rightBound)
        if (!impulseMps.isFinite()) return null
        val impGctMs = stepIntervalMs - STANCE_IMPULSE_FLIGHT_SCALE * MILLIS_PER_SEC * (impulseMps / GRAVITY_MPS2)
        return if (impGctMs.isFinite() && impGctMs in MIN_VALID_GCT_MS..MAX_VALID_GCT_MS) impGctMs else null
    }

    private fun integratePositiveStanceImpulse(peak8: Int, leftBound: Int, rightBound: Int): Double {
        var l = peak8; while (l > leftBound && stanceLpfAt(l) > 0.0) l--
        var r = peak8; while (r < rightBound && stanceLpfAt(r) > 0.0) r++
        var impulseMps = 0.0; val dtSec = DEFAULT_DT_MS / MILLIS_PER_SEC
        for (i in l until r) {
            val v0 = stanceLpfAt(i); val v1 = stanceLpfAt(i + 1)
            if (!v0.isFinite() || !v1.isFinite()) return Double.NaN
            impulseMps += 0.5 * (max(0.0, v0) + max(0.0, v1)) * dtSec
        }
        return impulseMps
    }

    private fun minInRange(buf: DoubleArray, fromIdx: Int, toIdx: Int): Double {
        var minVal = Double.POSITIVE_INFINITY
        for (i in fromIdx..toIdx) {
            val v = buf[i % HISTORY_CAPACITY]
            if (!v.isFinite()) return Double.NaN
            if (v < minVal) minVal = v
        }
        return minVal
    }

    private fun findLeftCrossingMs(peakIdx: Int, leftBound: Int, threshold: Double): Double {
        var icIdx = peakIdx
        for (i in peakIdx downTo leftBound + 1) {
            icIdx = i
            if (smoothAt(i) <= threshold) break
        }
        lastStanceIcIdx = icIdx
        val baseTs = historyTsMs[icIdx % HISTORY_CAPACITY].toDouble()
        if (icIdx < peakIdx) {
            val lowVal = smoothAt(icIdx)
            val highVal = smoothAt(icIdx + 1)
            if (highVal > lowVal) {
                val frac = ((threshold - lowVal) / (highVal - lowVal)).coerceIn(0.0, 1.0)
                val nextTs = historyTsMs[(icIdx + 1) % HISTORY_CAPACITY].toDouble()
                return baseTs + frac * (nextTs - baseTs)
            }
        }
        return baseTs
    }

    private fun findRightCrossingMs(peakIdx: Int, rightBound: Int, threshold: Double): Double {
        var toIdx = peakIdx
        for (i in peakIdx until rightBound) {
            toIdx = i
            if (smoothAt(i) <= threshold) break
        }
        lastStanceToIdx = toIdx
        val baseTs = historyTsMs[toIdx % HISTORY_CAPACITY].toDouble()
        if (toIdx > peakIdx) {
            val lowVal = smoothAt(toIdx)
            val highVal = smoothAt(toIdx - 1)
            if (highVal > lowVal) {
                val frac = ((threshold - lowVal) / (highVal - lowVal)).coerceIn(0.0, 1.0)
                val prevTs = historyTsMs[(toIdx - 1) % HISTORY_CAPACITY].toDouble()
                return baseTs - frac * (baseTs - prevTs)
            }
        }
        return baseTs
    }

    private fun smoothAt(absIdx: Int): Double = historySmoothMps2[absIdx % HISTORY_CAPACITY]

    private fun stanceLpfAt(absIdx: Int): Double = historyStanceLpfMps2[absIdx % HISTORY_CAPACITY]

    private fun publishRollingVo(rawVoCm: Double) {
        voWindow[voHead] = rawVoCm
        voHead = (voHead + 1) % SMOOTH_WINDOW_STEPS
        if (voCount < SMOOTH_WINDOW_STEPS) voCount++

        var sum = 0.0
        for (i in 0 until voCount) sum += voWindow[i]
        val smoothed = (sum / voCount).coerceIn(MIN_BOUNDED_VO_CM, MAX_BOUNDED_VO_CM)
        val rounded = (smoothed * 10.0).roundToInt() / 10.0
        latestVerticalOscillationCm = rounded
        onVerticalOscillation(rounded)
    }

    private fun publishRollingGct(rawGctMs: Double) {
        gctWindow[gctHead] = rawGctMs
        gctHead = (gctHead + 1) % SMOOTH_WINDOW_STEPS
        if (gctCount < SMOOTH_WINDOW_STEPS) gctCount++

        var sum = 0.0
        for (i in 0 until gctCount) sum += gctWindow[i]
        val smoothed = (sum / gctCount).coerceIn(MIN_VALID_GCT_MS, MAX_VALID_GCT_MS)
        val rounded = smoothed.roundToInt().toDouble()
        latestGroundContactTimeMs = rounded
        onGroundContactTime(rounded)
    }

    private fun suppressVo() {
        val hadValue = latestVerticalOscillationCm != null
        clearVoWindow()
        if (hadValue) {
            onVerticalOscillation(null)
        }
    }

    private fun suppressGct() {
        val hadValue = latestGroundContactTimeMs != null
        clearGctWindow()
        if (hadValue) {
            onGroundContactTime(null)
        }
    }

    private fun clearStandstill() {
        val hadVo = latestVerticalOscillationCm != null
        val hadGct = latestGroundContactTimeMs != null
        isStandstillCleared = true
        lastStepPeakTsMs = 0L
        prevStepPeakSampleIdx = -1
        pendingPeakSampleIdx = -1
        prevConfirmedPeakSampleIdx = -1
        lastStanceIcIdx = -1
        lastStanceToIdx = -1
        lastBalanceGctMs = Double.NaN
        clearVoWindow()
        clearGctWindow()
        if (hadVo) {
            onVerticalOscillation(null)
        }
        if (hadGct) {
            onGroundContactTime(null)
        }
        balanceTracker.suppress()
    }

    private fun clearVoWindow() {
        voHead = 0
        voCount = 0
        latestVerticalOscillationCm = null
    }

    private fun clearGctWindow() {
        gctHead = 0
        gctCount = 0
        latestGroundContactTimeMs = null
    }

    /** 2nd-order Butterworth HPF + LPF cascade in Direct Form II Transposed. */
    private class BiquadBandPass(fsHz: Double, lowCutHz: Double, highCutHz: Double) {
        private val hpf = BiquadSection.highPass(fsHz, lowCutHz)
        private val lpf = BiquadSection.lowPass(fsHz, highCutHz)

        fun reset() {
            hpf.reset()
            lpf.reset()
        }

        fun step(x: Double): Double = lpf.process(hpf.process(x))
    }

    private class BiquadSection(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }

        fun process(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        companion object {
            fun lowPass(fsHz: Double, fcHz: Double): BiquadSection {
                val k = tan(PI * fcHz / fsHz)
                val k2 = k * k
                val norm = 1.0 / (1.0 + SQRT2 * k + k2)
                val b0 = k2 * norm
                return BiquadSection(b0, 2.0 * b0, b0, 2.0 * (k2 - 1.0) * norm, (1.0 - SQRT2 * k + k2) * norm)
            }

            fun highPass(fsHz: Double, fcHz: Double): BiquadSection {
                val k = tan(PI * fcHz / fsHz)
                val k2 = k * k
                val norm = 1.0 / (1.0 + SQRT2 * k + k2)
                return BiquadSection(norm, -2.0 * norm, norm, 2.0 * (k2 - 1.0) * norm, (1.0 - SQRT2 * k + k2) * norm)
            }
        }
    }

    companion object {
        private const val FS_200_HZ = 200.0
        private const val DEFAULT_DT_MS = 5.0
        private const val MAX_200HZ_DT_MS = 7.5
        private const val MAX_GAP_MS = 500.0
        private const val STANDSTILL_TIMEOUT_MS = 2500L
        private const val HISTORY_CAPACITY = 600 // 3.0 s at 200 Hz

        private const val GRAVITY_LPF_HZ = 0.25
        private const val MIN_GRAVITY_MG = 300.0
        private const val MG_PER_G = 1000.0
        private const val GRAVITY_MPS2 = 9.80665
        private const val CM_PER_METER = 100.0
        private const val MILLIS_PER_SEC = 1000.0
        private const val MILLIS_PER_MINUTE = 60_000.0
        private const val SQRT2 = 1.4142135623730951

        private const val STEP_HPF_HZ = 1.2
        private const val STEP_LPF_HZ = 4.0
        private const val STANCE_LPF_HZ = 8.0
        private const val ENVELOPE_DECAY_200HZ = 0.9975
        private const val MOTION_THRESHOLD_MPS2 = 1.2
        private const val MIN_STEP_PEAK_MPS2 = 1.2
        private const val STEP_PEAK_RATIO = 0.35
        private const val MIN_STEP_INTERVAL_MS = 240L
        private const val MAX_STEP_INTERVAL_MS = 900L
        private const val TOE_OFF_LOOKAHEAD_MS = 220L

        private const val MIN_STEP_SAMPLES = 15
        private const val MIN_STEP_DURATION_SEC = 0.24
        private const val MAX_STEP_DURATION_SEC = 0.90
        private const val RAW_VO_SANITY_MIN_CM = 1.5
        private const val RAW_VO_SANITY_MAX_CM = 20.0
        private const val MIN_BOUNDED_VO_CM = 5.0
        private const val MAX_BOUNDED_VO_CM = 13.0

        private const val WALKING_CADENCE_CUTOFF_SPM = 130.0
        private const val MIN_STANCE_AMPLITUDE_MPS2 = 2.0
        private const val MIN_IMPULSE_STANCE_AMPLITUDE_MPS2 = 6.0
        private const val STANCE_PEAK_SEARCH_BACK_SAMPLES = 20
        private const val STANCE_PEAK_SEARCH_FWD_SAMPLES = 8
        private const val STANCE_IMPULSE_FLIGHT_SCALE = 0.760
        private const val STANCE_BOUNDARY_FRACTION = 0.168
        private const val MIN_VALID_GCT_MS = 140.0
        private const val MAX_VALID_GCT_MS = 400.0
        private const val SMOOTH_WINDOW_STEPS = 6
    }
}
