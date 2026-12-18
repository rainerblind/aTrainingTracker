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

import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsDsp as Dsp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin 100 Hz smartphone waist/hip-belt Running Dynamics estimator (`ATT-9970`, `REQ-FIL-067`).
 *
 * Pipeline (zero Android framework imports, zero heap allocation on the 100 Hz hotpath):
 * 1. Projects 3D smartphone acceleration (`m/s^2`) onto world-vertical via gravity-consistency-gated
 *    hardware `ROTVEC` quaternion projection (Schmitt-latched against `0.25 Hz` 3D gravity LPF,
 *    `REQ-FIL-079.1`), falling back cleanly to 3D `0.25 Hz` gravity-LPF projection on absent/stale/drifted `ROTVEC`.
 * 2. Guards non-finite, negative, non-monotonic (`ts <= lastRawTsMs`), and `> 500 ms` gap samples
 *    **before** linearly resampling incoming `ACC` (`>= 40 Hz`, `avgDtMs <= 25.0 ms`) onto `100 Hz`.
 * 3. Computes **Vertical Oscillation** (`cm`, `[5.0, 13.0]`, 6-step mean) via zero-alloc per-step
 *    detrended double integration with higher-harmonic elastic waist-belt whip damping (`REQ-FIL-079.2`),
 *    and **Ground Contact Time** (`ms`, `[140, 400]`, 6-step mean) via `8.0 Hz` stance LPF +
 *    physically anchored free-fall (`-g`) / impulse fusion (`REQ-FIL-087.1`), plus magnetometer-free
 *    multi-mode **Ground Contact Balance** (`% L / % R`) across rear/high-AP Mode A, front/centered
 *    Mode B-Sym, and Euler roll lever-arm compensated Mode B-Comp (`REQ-FIL-080.1`, `REQ-FIL-089.1`).
 * 4. Strictly double-gated on `committedMode == PhoneCarriageMode.RUN_WAIST_HIP` AND effective
 *    running cadence `>= 130.0 steps/min`, immediately clearing both outputs to `null` otherwise.
 */
class SmartphoneRunningDynamicsEstimator(
    private val onVerticalOscillation: (Double?) -> Unit = {},
    private val onGroundContactTime: (Double?) -> Unit = {},
    private val onGroundContactBalance: (Double?) -> Unit = {}
) {
    // Latest hardware ROTVEC quaternion (normalized, with freshness timestamp)
    private var hasRotVec = false
    private var rotQx = 0.0
    private var rotQy = 0.0
    private var rotQz = 0.0
    private var rotQw = 1.0
    private var lastRotVecTsMs = Long.MIN_VALUE

    // 0.25 Hz world-vertical DC offset, ROTVEC world-up alignment LPF & 3D gravity vector (fallback path)
    private var upDcInitialized = false
    private var upDcMps2 = Dsp.GRAVITY_MPS2
    private var rotUpInitialized = false
    private var rotUpX = 0.0
    private var rotUpY = 0.0
    private var rotUpZ = 0.0
    private var useRotVecAligned = false
    private var gravInitialized = false
    private var gravXMps2 = 0.0
    private var gravYMps2 = 0.0
    private var gravZMps2 = 0.0

    // Raw stream timing, rate guard & pre-resample linear interpolation state
    private var lastRawTsMs = Long.MIN_VALUE
    private var avgDtMs = Dsp.GRID_STEP_MS.toDouble()
    private var prevRawX = 0.0
    private var prevRawY = 0.0
    private var prevRawZ = 0.0
    private var nextGridTsMs = Long.MIN_VALUE
    private var lastMotionTsMs = Long.MIN_VALUE
    private var isStandstillCleared = true
    private var externalCadenceSpm = 0.0

    // 100 Hz DSP filters & bandpass step-peak detector
    private val stepBandPass = BiquadBandPass(Dsp.FS_100_HZ, Dsp.STEP_HPF_HZ, Dsp.STEP_LPF_HZ)
    private val stanceLpf = BiquadSection.lowPass(Dsp.FS_100_HZ, Dsp.STANCE_LPF_HZ)
    private var bpPrev2 = 0.0
    private var bpPrev1 = 0.0
    private var bpPrev1Idx = -1
    private var bpEnvelope = 0.0
    private var lastStepPeakTsMs = Long.MIN_VALUE

    // Fixed-capacity 3.0 s ring buffers at 100 Hz + zero-alloc scratch arrays for VO integration
    private val historyDynMps2 = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyStanceMps2 = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyTsMs = LongArray(Dsp.HISTORY_CAPACITY)
    private val scratchVel = DoubleArray(Dsp.MAX_STEP_SAMPLES)
    private val scratchPos = DoubleArray(Dsp.MAX_STEP_SAMPLES)
    private var totalPushed = 0

    // Step-peak indexing, carriage-rigidity EMA & 6-step rolling smoothing windows
    private var prevStepPeakSampleIdx = -1
    private var pendingPeakSampleIdx = -1
    private var prevConfirmedPeakSampleIdx = -1
    private var hiRatioEma = 0.0
    private var hiRatioCount = 0
    private val voWindow = FixedRollingMean(Dsp.SMOOTH_WINDOW_STEPS)
    private val gctWindow = FixedRollingMean(Dsp.SMOOTH_WINDOW_STEPS)
    private val stanceResult = Dsp.StanceDetectionResult()
    private val balanceStanceResult = Dsp.StanceDetectionResult()
    private val balanceEstimator = SmartphoneGroundContactBalanceEstimator()

    /** Latest smoothed Vertical Oscillation in `cm`, or `null` when suppressed/unavailable. */
    var latestVerticalOscillationCm: Double? = null
        private set

    /** Latest smoothed Ground Contact Time in `ms`, or `null` when suppressed/unavailable. */
    var latestGroundContactTimeMs: Double? = null
        private set

    /** Latest confidence-gated Ground Contact Balance in `% L` (`[40.0, 60.0]`), or `null` when suppressed. */
    var latestGroundContactBalancePct: Double? = null
        private set

    /**
     * Ingests a hardware `TYPE_GAME_ROTATION_VECTOR` (`isWorldYawReferenced = false`) or
     * magnetometer-referenced `TYPE_ROTATION_VECTOR` (`isWorldYawReferenced = true`) quaternion sample.
     * Supports both 4-element `[qx, qy, qz, qw]` and 3-element `[qx, qy, qz]` Android HAL vectors.
     */
    fun onRotationVector(values: FloatArray, timestampMs: Long, isWorldYawReferenced: Boolean = false) {
        if (values.size < Dsp.MIN_ROTVEC_VALUES || timestampMs < 0L) return
        val qx = values[0].toDouble()
        val qy = values[1].toDouble()
        val qz = values[2].toDouble()
        if (!allFinite(qx, qy, qz)) return
        val qw = if (values.size >= Dsp.FULL_ROTVEC_VALUES && values[Dsp.ROTVEC_W_INDEX].isFinite()) {
            values[Dsp.ROTVEC_W_INDEX].toDouble()
        } else {
            sqrt(max(0.0, 1.0 - (qx * qx + qy * qy + qz * qz)))
        }
        onRotationVector(qx, qy, qz, qw, timestampMs, isWorldYawReferenced)
    }

    /** Ingests explicit quaternion components `(qx, qy, qz, qw)` with monotonic `timestampMs`. */
    @Suppress("LongParameterList")
    fun onRotationVector(
        qx: Double, qy: Double, qz: Double, qw: Double,
        timestampMs: Long,
        isWorldYawReferenced: Boolean = false
    ) {
        val badTs = timestampMs < 0L || (lastRotVecTsMs != Long.MIN_VALUE && timestampMs < lastRotVecTsMs)
        if (badTs || !allFinite(qx, qy, qz) || !qw.isFinite()) return
        val normSq = qx * qx + qy * qy + qz * qz + qw * qw
        if (!normSq.isFinite() || normSq <= Dsp.MIN_QUAT_NORM_SQ) return
        val invNorm = 1.0 / sqrt(normSq)
        val nqx = qx * invNorm; val nqy = qy * invNorm; val nqz = qz * invNorm; val nqw = qw * invNorm
        balanceEstimator.onNormalizedRotationVector(nqx, nqy, nqz, nqw, timestampMs, isWorldYawReferenced)
        rotQx = nqx; rotQy = nqy; rotQz = nqz; rotQw = nqw
        lastRotVecTsMs = timestampMs
        hasRotVec = true
    }

    /** Ingests hardware `TYPE_GYROSCOPE` angular velocity (`rad/s`) with monotonic `timestampMs`. */
    fun onGyroscope(gxRadps: Double, gyRadps: Double, gzRadps: Double, timestampMs: Long) {
        balanceEstimator.onGyroscope(gxRadps, gyRadps, gzRadps, timestampMs)
    }

    /**
     * Ingests EKF/GNSS travel heading (`headingRad` ENU: `0 = East, pi/2 = North`), authoritative
     * speed (`m/s`), and stationary state (`REQ-FIL-080.1`). Immediately suppresses GCTB (without
     * touching VO/GCT) whenever stationary, slow (`< 1.2 m/s`), or non-finite.
     */
    fun onTravelHeading(headingRad: Double, speedMps: Double, isStationary: Boolean, timestampMs: Long) {
        if (!balanceEstimator.onTravelHeading(headingRad, speedMps, isStationary, timestampMs)) {
            suppressBalanceOnly()
        }
    }

    /** Immediately invalidates cached travel heading and suppresses GCTB without touching VO/GCT. */
    fun onTravelHeadingInvalidated() {
        balanceEstimator.clearTravelHeading()
        suppressBalanceOnly()
    }

    /** Immediately suppresses outputs and clears rolling DSP state whenever leaving `RUN_WAIST_HIP`. */
    fun onCarriageModeChanged(mode: PhoneCarriageMode) {
        if (mode != PhoneCarriageMode.RUN_WAIST_HIP) resetStreamState()
    }

    /** Clears all filter memories, cached `ROTVEC`/gyro/heading, rolling buffers, and emits `null` if active. */
    fun reset() {
        clearCachedRotVec()
        balanceEstimator.clearTravelHeading()
        externalCadenceSpm = 0.0
        resetStreamState()
    }

    internal fun isRotVecAlignedForTest(): Boolean = useRotVecAligned
    internal fun currentHiRatioEmaForTest(): Double = hiRatioEma
    internal fun currentHiRatioCountForTest(): Int = hiRatioCount
    internal fun isBalanceModeALatchedForTest(): Boolean = balanceEstimator.isModeALatchedForTest()
    internal fun isBalanceModeBLatchedForTest(): Boolean = balanceEstimator.isModeBLatchedForTest()
    internal fun isBalanceModeBSymLatchedForTest(): Boolean = balanceEstimator.isModeBSymLatchedForTest()
    internal fun isBalanceModeBCompLatchedForTest(): Boolean = balanceEstimator.isModeBCompLatchedForTest()

    /**
     * Ingests one 3-axis smartphone accelerometer sample (`m/s^2`) with monotonic `timestampMs`.
     *
     * @param externalCadenceStepsPerMin Optional running cadence in `steps/min` (`2 * strides/min`)
     *   used to reinforce `< 130 spm` walking suppression.
     */
    @Suppress("ReturnCount")
    fun onAccSample(
        axMps2: Double,
        ayMps2: Double,
        azMps2: Double,
        timestampMs: Long,
        mode: PhoneCarriageMode,
        externalCadenceStepsPerMin: Double? = null
    ) {
        if (mode != PhoneCarriageMode.RUN_WAIST_HIP) {
            resetStreamState()
            return
        }
        if (timestampMs < 0L || !allFinite(axMps2, ayMps2, azMps2)) return

        externalCadenceSpm = externalCadenceStepsPerMin?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        // Pre-resample monotonicity & gap guard: never interpolate across > 500 ms pauses or backward timestamps.
        if (lastRawTsMs == Long.MIN_VALUE) {
            anchorRawSample(axMps2, ayMps2, azMps2, timestampMs)
            processGridSample(axMps2, ayMps2, azMps2, timestampMs)
            return
        }
        if (timestampMs <= lastRawTsMs) return

        val dtMs = (timestampMs - lastRawTsMs).toDouble()
        if (dtMs > Dsp.MAX_GAP_MS) {
            clearCachedRotVec()
            resetStreamState()
            anchorRawSample(axMps2, ayMps2, azMps2, timestampMs)
            processGridSample(axMps2, ayMps2, azMps2, timestampMs)
            return
        }

        avgDtMs = Dsp.DT_EMA_KEEP * avgDtMs + Dsp.DT_EMA_ALPHA * dtMs
        if (avgDtMs > Dsp.MAX_ALLOWED_DT_MS) {
            suppressOutputsOnly()
            anchorRawSample(axMps2, ayMps2, azMps2, timestampMs)
            return
        }

        val prevTs = lastRawTsMs
        val span = (timestampMs - prevTs).toDouble()
        while (nextGridTsMs <= timestampMs) {
            val frac = ((nextGridTsMs - prevTs) / span).coerceIn(0.0, 1.0)
            val ix = prevRawX + frac * (axMps2 - prevRawX)
            val iy = prevRawY + frac * (ayMps2 - prevRawY)
            val iz = prevRawZ + frac * (azMps2 - prevRawZ)
            processGridSample(ix, iy, iz, nextGridTsMs)
            nextGridTsMs += Dsp.GRID_STEP_MS
        }

        lastRawTsMs = timestampMs
        prevRawX = axMps2
        prevRawY = ayMps2
        prevRawZ = azMps2
    }

    private fun anchorRawSample(ax: Double, ay: Double, az: Double, tsMs: Long) {
        lastRawTsMs = tsMs
        prevRawX = ax
        prevRawY = ay
        prevRawZ = az
        nextGridTsMs = tsMs + Dsp.GRID_STEP_MS
    }

    private fun processGridSample(ax: Double, ay: Double, az: Double, gridTsMs: Long) {
        val aDynMps2 = projectOntoVerticalAxis(ax, ay, az, gridTsMs)

        val idx = totalPushed
        val slot = idx % Dsp.HISTORY_CAPACITY
        historyDynMps2[slot] = aDynMps2
        historyStanceMps2[slot] = stanceLpf.process(aDynMps2)
        historyTsMs[slot] = gridTsMs
        recordBalanceGridSample(slot, ax, ay, az, gridTsMs)
        totalPushed++

        val bpCurr = stepBandPass.step(aDynMps2)
        bpEnvelope = max(abs(bpCurr), bpEnvelope * Dsp.ENVELOPE_DECAY_100HZ)

        if (abs(bpCurr) >= Dsp.MOTION_THRESHOLD_MPS2) {
            lastMotionTsMs = gridTsMs
            isStandstillCleared = false
        } else if (!isStandstillCleared &&
            lastMotionTsMs != Long.MIN_VALUE &&
            gridTsMs - lastMotionTsMs >= Dsp.STANDSTILL_TIMEOUT_MS
        ) {
            clearStandstill()
        }

        if (!isStandstillCleared) {
            detectAndAnalyzeStepPeak(bpCurr, idx, gridTsMs)
        }
    }

    private fun projectOntoVerticalAxis(ax: Double, ay: Double, az: Double, gridTsMs: Long): Double {
        if (!gravInitialized) {
            gravInitialized = true
            gravXMps2 = ax
            gravYMps2 = ay
            gravZMps2 = az
        } else {
            gravXMps2 += Dsp.GRAVITY_LPF_ALPHA_100HZ * (ax - gravXMps2)
            gravYMps2 += Dsp.GRAVITY_LPF_ALPHA_100HZ * (ay - gravYMps2)
            gravZMps2 += Dsp.GRAVITY_LPF_ALPHA_100HZ * (az - gravZMps2)
        }

        val rotFresh = hasRotVec &&
            lastRotVecTsMs != Long.MIN_VALUE &&
            abs(gridTsMs - lastRotVecTsMs) <= Dsp.ROTVEC_STALENESS_MS
        if (rotFresh) {
            val r20 = Dsp.quaternionWorldUpX(rotQx, rotQy, rotQz, rotQw)
            val r21 = Dsp.quaternionWorldUpY(rotQx, rotQy, rotQz, rotQw)
            val r22 = Dsp.quaternionWorldUpZ(rotQx, rotQy)
            val aUp = r20 * ax + r21 * ay + r22 * az
            if (!rotUpInitialized) {
                rotUpInitialized = true
                rotUpX = r20
                rotUpY = r21
                rotUpZ = r22
            } else {
                rotUpX += Dsp.GRAVITY_LPF_ALPHA_100HZ * (r20 - rotUpX)
                rotUpY += Dsp.GRAVITY_LPF_ALPHA_100HZ * (r21 - rotUpY)
                rotUpZ += Dsp.GRAVITY_LPF_ALPHA_100HZ * (r22 - rotUpZ)
            }
            if (!upDcInitialized) {
                upDcInitialized = true
                upDcMps2 = aUp
            } else {
                upDcMps2 += Dsp.GRAVITY_LPF_ALPHA_100HZ * (aUp - upDcMps2)
            }
            useRotVecAligned = Dsp.updateRotVecAlignmentLatch(
                useRotVecAligned, rotUpX, rotUpY, rotUpZ, gravXMps2, gravYMps2, gravZMps2, upDcMps2
            )
            if (useRotVecAligned) return aUp - upDcMps2
        } else {
            resetRotVecAlignmentState()
        }
        return Dsp.projectGravityFallback(ax, ay, az, gravXMps2, gravYMps2, gravZMps2)
    }

    private fun detectAndAnalyzeStepPeak(bpCurr: Double, currIdx: Int, currTsMs: Long) {
        val threshold = max(Dsp.MIN_STEP_PEAK_MPS2, Dsp.STEP_PEAK_RATIO * bpEnvelope)
        val isLocalMax = bpPrev1Idx >= 0 && bpPrev1 >= bpPrev2 && bpPrev1 > bpCurr
        if (isLocalMax && bpPrev1 >= threshold) {
            val peakTsMs = historyTsMs[bpPrev1Idx % Dsp.HISTORY_CAPACITY]
            val deltaMs = if (lastStepPeakTsMs == Long.MIN_VALUE) Long.MAX_VALUE else peakTsMs - lastStepPeakTsMs
            if (deltaMs >= Dsp.MIN_STEP_INTERVAL_MS) {
                lastStepPeakTsMs = peakTsMs
                onNewStepPeak(bpPrev1Idx)
            }
        }
        bpPrev2 = bpPrev1
        bpPrev1 = bpCurr
        bpPrev1Idx = currIdx

        val pendingIdx = pendingPeakSampleIdx
        if (pendingIdx >= 0 && currTsMs - historyTsMs[pendingIdx % Dsp.HISTORY_CAPACITY] >= Dsp.TOE_OFF_LOOKAHEAD_MS) {
            if (totalPushed - pendingIdx <= Dsp.HISTORY_CAPACITY - Dsp.LOOKAHEAD_MARGIN_SAMPLES) {
                analyzeCompletedStancePeak(pendingIdx)
            }
            prevConfirmedPeakSampleIdx = pendingIdx
            pendingPeakSampleIdx = -1
        }
    }

    private fun onNewStepPeak(peakIdx: Int) {
        if (pendingPeakSampleIdx >= 0 &&
            totalPushed - pendingPeakSampleIdx <= Dsp.HISTORY_CAPACITY - Dsp.LOOKAHEAD_MARGIN_SAMPLES
        ) {
            analyzeCompletedStancePeak(pendingPeakSampleIdx)
            prevConfirmedPeakSampleIdx = pendingPeakSampleIdx
        }
        if (prevStepPeakSampleIdx >= 0) {
            val stepMs = historyTsMs[peakIdx % Dsp.HISTORY_CAPACITY] -
                historyTsMs[prevStepPeakSampleIdx % Dsp.HISTORY_CAPACITY]
            if (stepMs in Dsp.MIN_STEP_INTERVAL_MS..Dsp.MAX_STEP_INTERVAL_MS) {
                if (computeEffectiveCadenceSpm(stepMs) < Dsp.WALKING_CADENCE_CUTOFF_SPM) {
                    suppressOutputsOnly()
                } else {
                    updateCarriageRigidityEma(prevStepPeakSampleIdx, peakIdx)
                    Dsp.integrateVerticalOscillationCm(
                        historyDynMps2, historyTsMs, scratchVel, scratchPos,
                        totalPushed, prevStepPeakSampleIdx, peakIdx, hiRatioEma
                    )?.let(::publishRollingVo)
                }
            }
        }
        prevStepPeakSampleIdx = peakIdx
        pendingPeakSampleIdx = peakIdx
    }

    private fun analyzeCompletedStancePeak(peakIdx: Int) {
        val prevIdx = prevConfirmedPeakSampleIdx
        if (prevIdx < 0 || totalPushed - prevIdx >= Dsp.HISTORY_CAPACITY) return
        val stepIntervalMs = historyTsMs[peakIdx % Dsp.HISTORY_CAPACITY] -
            historyTsMs[prevIdx % Dsp.HISTORY_CAPACITY]
        if (stepIntervalMs !in Dsp.MIN_STEP_INTERVAL_MS..Dsp.MAX_STEP_INTERVAL_MS) return

        if (computeEffectiveCadenceSpm(stepIntervalMs) < Dsp.WALKING_CADENCE_CUTOFF_SPM) {
            suppressOutputsOnly()
        } else if (latestVerticalOscillationCm != null) {
            val approxStepSamples = (stepIntervalMs / Dsp.GRID_STEP_MS).toInt()
            val whipWeight = Dsp.computeWhipRegimeWeight(hiRatioEma)
            if (Dsp.detectStanceDuration(
                    historyStanceMps2, historyTsMs, totalPushed, peakIdx, approxStepSamples,
                    stanceResult, balanceStanceResult, stepIntervalMs.toDouble(), whipWeight
                )
            ) {
                publishRollingGct(stanceResult.gctMs)
                evaluateAndPublishGctBalance(historyTsMs[peakIdx % Dsp.HISTORY_CAPACITY])
            }
        }
    }

    private fun updateCarriageRigidityEma(startIdx: Int, endIdx: Int) {
        val count = endIdx - startIdx + 1
        if (count !in Dsp.MIN_STEP_SAMPLES..Dsp.MAX_STEP_SAMPLES ||
            totalPushed - startIdx >= Dsp.HISTORY_CAPACITY
        ) return
        val stepHiRatio = Dsp.computeStepHarmonicRatio(historyDynMps2, startIdx, count)
        if (!stepHiRatio.isFinite()) return
        hiRatioCount++
        val alpha = 1.0 / min(hiRatioCount, Dsp.CARRIAGE_HIRATIO_EMA_MAX_STEPS)
        hiRatioEma = (1.0 - alpha) * hiRatioEma + alpha * min(Dsp.CARRIAGE_HIRATIO_CLAMP_MAX, stepHiRatio)
    }

    private fun computeEffectiveCadenceSpm(stepIntervalMs: Long): Double {
        val stepCadenceSpm = Dsp.MILLIS_PER_MINUTE / stepIntervalMs.toDouble()
        return if (externalCadenceSpm > 0.0) Dsp.HALF * (externalCadenceSpm + stepCadenceSpm) else stepCadenceSpm
    }

    private fun allFinite(a: Double, b: Double, c: Double): Boolean = a.isFinite() && b.isFinite() && c.isFinite()

    private fun publishRollingVo(rawVoCm: Double) {
        val smoothed = voWindow.pushAndAverage(rawVoCm).coerceIn(Dsp.MIN_BOUNDED_VO_CM, Dsp.MAX_BOUNDED_VO_CM)
        val rounded = (smoothed * Dsp.VO_ROUND_SCALE).roundToInt() / Dsp.VO_ROUND_SCALE
        latestVerticalOscillationCm = rounded
        onVerticalOscillation(rounded)
    }

    private fun publishRollingGct(rawGctMs: Double) {
        val smoothed = gctWindow.pushAndAverage(rawGctMs).coerceIn(Dsp.MIN_VALID_GCT_MS, Dsp.MAX_VALID_GCT_MS)
        val rounded = smoothed.roundToInt().toDouble()
        latestGroundContactTimeMs = rounded
        onGroundContactTime(rounded)
    }

    private fun clearStandstill() {
        isStandstillCleared = true
        lastStepPeakTsMs = Long.MIN_VALUE
        prevStepPeakSampleIdx = -1
        pendingPeakSampleIdx = -1
        prevConfirmedPeakSampleIdx = -1
        suppressOutputsOnly()
    }

    private fun resetStreamState() {
        lastRawTsMs = Long.MIN_VALUE
        avgDtMs = Dsp.GRID_STEP_MS.toDouble()
        nextGridTsMs = Long.MIN_VALUE
        lastMotionTsMs = Long.MIN_VALUE
        isStandstillCleared = true
        gravInitialized = false
        gravXMps2 = 0.0
        gravYMps2 = 0.0
        gravZMps2 = 0.0
        resetRotVecAlignmentState()
        stepBandPass.reset()
        stanceLpf.reset()
        bpPrev2 = 0.0
        bpPrev1 = 0.0
        bpPrev1Idx = -1
        bpEnvelope = 0.0
        lastStepPeakTsMs = Long.MIN_VALUE
        totalPushed = 0
        prevStepPeakSampleIdx = -1
        pendingPeakSampleIdx = -1
        prevConfirmedPeakSampleIdx = -1
        balanceEstimator.resetStreamState()
        suppressOutputsOnly()
    }

    private fun resetRotVecAlignmentState() {
        rotUpInitialized = false
        rotUpX = 0.0; rotUpY = 0.0; rotUpZ = 0.0
        upDcInitialized = false
        upDcMps2 = Dsp.GRAVITY_MPS2
        useRotVecAligned = false
    }

    private fun suppressOutputsOnly() {
        val hadVo = latestVerticalOscillationCm != null
        val hadGct = latestGroundContactTimeMs != null
        hiRatioEma = 0.0
        hiRatioCount = 0
        voWindow.clear(); latestVerticalOscillationCm = null
        gctWindow.clear(); latestGroundContactTimeMs = null
        suppressBalanceOnly()
        if (hadVo) onVerticalOscillation(null)
        if (hadGct) onGroundContactTime(null)
    }

    private fun suppressBalanceOnly() {
        val hadBalance = latestGroundContactBalancePct != null
        balanceEstimator.clearConfidenceAndSideWindows()
        latestGroundContactBalancePct = null
        if (hadBalance) onGroundContactBalance(null)
    }

    private fun clearCachedRotVec() {
        hasRotVec = false
        rotQx = 0.0; rotQy = 0.0; rotQz = 0.0; rotQw = 1.0
        lastRotVecTsMs = Long.MIN_VALUE
        balanceEstimator.clearCachedMotionState()
        resetRotVecAlignmentState()
    }

    private fun recordBalanceGridSample(slot: Int, ax: Double, ay: Double, az: Double, gridTsMs: Long) {
        val headingValid = balanceEstimator.recordGridSample(
            slot, gridTsMs, ax, ay, az, gravXMps2, gravYMps2, gravZMps2,
            useRotVecAligned, rotQx, rotQy, rotQz, rotQw
        )
        if (!headingValid && latestGroundContactBalancePct != null) suppressBalanceOnly()
    }

    private fun evaluateAndPublishGctBalance(stanceTsMs: Long) {
        val balStance = if (balanceStanceResult.valid) balanceStanceResult else stanceResult
        val balancePct = balanceEstimator.onCompletedStance(
            stanceTsMs, balStance, gravXMps2, gravYMps2, gravZMps2, useRotVecAligned,
            historyStanceMps2, totalPushed
        )
        if (balancePct == null && latestGroundContactBalancePct != null) {
            latestGroundContactBalancePct = null; onGroundContactBalance(null)
        } else if (balancePct != null) {
            latestGroundContactBalancePct = balancePct; onGroundContactBalance(balancePct)
        }
    }
}
