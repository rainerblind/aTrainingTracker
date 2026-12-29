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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Coupled Kinematic Terrain-Slope Extended Kalman Filter Engine (REQ-FIL-016.1, REQ-FIL-016.2, ATT-6279).
 *
 * Couples vertical elevation progression $h_k$ directly to horizontal displacement $\Delta s_k$:
 * $$h_k = h_{k-1} + g_{k-1} \cdot \Delta s_k$$
 * where $g = \frac{dh}{ds}$ represents the terrain slope grade (dimensionless ratio).
 *
 * Observability Modes:
 * 1. 2-State Mode: $[h_k, g_k]^T$ (Unanchored: Barometer + Speed). Standstill clamping prevents false climb.
 * 2. 3-State Mode: $[h_k, g_k, b_{baro,k}]^T$ (Anchored: Barometer + DEM/GPS + Speed). Isolates barometric
 *    thermal/weather drift into $b_{baro}$ while preserving continuous smooth elevation without DEM grid steps.
 */
@Suppress("MagicNumber", "TooManyFunctions")
class KinematicAltitudeSlopeEkf(
    var is3StateMode: Boolean = false,
    val qg: Double = DEFAULT_Q_SLOPE,
    val qh: Double = DEFAULT_Q_ALTITUDE,
    val qBias: Double = DEFAULT_Q_BIAS,
    val rBaro: Double = DEFAULT_VAR_BARO,
    val rDem: Double = DEFAULT_VAR_DEM,
    val rGps: Double = DEFAULT_VAR_GPS,
    val huberK: Double = DEFAULT_HUBER_K,
    val standstillSpeedThresholdMps: Double = DEFAULT_STANDSTILL_THRESHOLD_MPS
) {

    companion object {
        const val DEFAULT_Q_SLOPE = 1e-4 // Process noise per meter of travel
        const val DEFAULT_Q_ALTITUDE = 1e-3 // Vertical process noise per second of travel
        const val SPEEDLESS_Q_ALTITUDE = 0.25 // Speedless/slow-climb vertical Q < 0.3 m/s (REQ-FIL-094.2)
        const val DEFAULT_Q_BIAS = 1e-4 // Baro bias process noise per second
        const val DEFAULT_VAR_BARO = 0.25 // (0.5 m)^2
        const val HIGH_PRECISION_ANCHOR_VAR = 0.25 // (0.5 m)^2 manual/KnownLocation anchor variance (REQ-FIL-072.3)
        const val DEFAULT_CALIBRATED_SLOPE_VAR = 0.0025 // Tight post-calibration slope variance (REQ-FIL-094.1)
        const val CALIBRATED_DEM_VAR_FLOOR_M2 = 150.0 // Calibrated-anchor DEM variance floor (REQ-FIL-094.1)
        const val CALIBRATED_GPS_VAR_FLOOR_M2 = 900.0 // Calibrated-anchor GPS variance floor (REQ-FIL-094.1)
        const val CALIBRATED_CLEAN_BARO_VAR_MAX_M2 = 3.0 // Full calibrated ref-floor baro ceiling (REQ-FIL-098.2)
        const val CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2 = 10.0 // Full taper to nominal ref var (REQ-FIL-098.2)
        const val DEFAULT_UNANCHORED_ALT_VAR = 400.0 // (20.0 m)^2 unanchored 3-state baro variance
        const val DEFAULT_VAR_DEM = 25.0 // (5.0 m)^2 SRTM/DEM vertical uncertainty (REQ-FIL-037.1)
        const val DEFAULT_VAR_GPS = 64.0 // (8.0 m)^2 GPS vertical uncertainty > DEFAULT_VAR_DEM (REQ-FIL-037.1)
        const val DEFAULT_HUBER_K = 3.0 // 3-sigma innovation clamp
        const val DEM_STEP_GATE_THRESHOLD_M = 3.0 // |deltaRef - deltaBaro| DEM step-discrepancy gate (REQ-FIL-037.2)
        const val DEM_ABRUPT_STEP_THRESHOLD_M = 8.0 // Abrupt DEM grid-step jump threshold (REQ-FIL-037.2)
        const val DEM_ABRUPT_STEP_FLAT_BARO_M = 1.0 // Flat-baro ceiling for abrupt DEM jumps (REQ-FIL-037.2)
        const val DEM_INNOVATION_HUBER_K = 2.5 // Innovation-based Huber variance-inflation threshold (REQ-FIL-037.2)
        const val DEM_HIGH_PRECISION_VAR_THRESHOLD = 1.0 // Bypass DEM step gating for high-precision anchors (REQ-FIL-037.2)
        const val DEM_BARO_TRUST_VAR_THRESHOLD = 16.0 // Max raw baro variance trusted for DEM step gating (REQ-FIL-040.2)
        const val DEM_DATUM_BLEND_THRESHOLD_M = 1.5 // Reference discrepancy ceiling for full datum-invariant k2=-k0 blend (REQ-FIL-048.1)
        const val DEM_DATUM_BLEND_MAX_BARO_VAR = 100.0 // Max EKF baro variance using datum-invariant k2=-k0 blend; severe pocket waves >100 m^2 use optimal k2Opt (REQ-FIL-054.1)
        const val DEM_SELF_STEP_MARGIN_M = 3.0 // Baro-independent physical DEM self-step tolerance (REQ-FIL-054.1)
        const val DEM_SELF_STEP_VAR_SCALE = 4.0 // Quadratic self-step variance inflation multiplier (REQ-FIL-054.1)
        const val DEM_CHATTER_SCORE_THRESHOLD = 1.3 // Repeated-jump score threshold separating rough-DEM chatter from single steps (REQ-FIL-054.1)
        const val MAX_DEM_JUMP_SCORE = 5.0 // Upper bound for repeated-jump score (REQ-FIL-054.1)
        const val DEM_CHATTER_SCORE_DECAY = 0.96 // Clean-tick decay factor for repeated-jump score (REQ-FIL-054.1)
        const val DEM_CHATTER_VAR_DECAY = 0.96 // Clean-tick decay factor for persistent rough-DEM chatter variance (REQ-FIL-054.1)
        const val MAX_DEM_CHATTER_VAR = 2_500.0 // Ceiling for persistent rough-DEM chatter variance (REQ-FIL-054.1)
        const val MAX_REF_STEP_DIST_M = 10_000.0 // Upper bound for horizontal travel accumulated between reference ticks (REQ-FIL-054.1)
        const val DEFAULT_STANDSTILL_THRESHOLD_MPS = 0.3
        const val LOW_SPEED_SLOPE_THRESHOLD_MPS = 1.2 // Low-speed slope damping ceiling (REQ-FIL-023.3)
        const val MAX_PHYSICAL_SLOPE = 0.35 // +/-35% grade clamp (REQ-FIL-023.3)
        const val MAX_SLOPE_VARIANCE = 0.015 // Prevents unbounded p11 growth over long rides
        const val STANDSTILL_SLOPE_GRACE_SEC = 2.0
        const val STANDSTILL_BIAS_VAR_FLOOR_M2 = 4.0 // Conservative standstill baroBias update floor (REQ-FIL-097.3)
        const val STANDSTILL_SLOPE_DECAY_TAU_SEC = 2.5
        const val MAX_DT_SEC = 5.0 // Maximum allowable delta-time propagation step
        const val MAX_ADAPTIVE_VAR_BARO = 25.0 // Ceiling for cyclic pocket-jitter variance scaling (REQ-FIL-026.2)
        private const val JITTER_D2_THRESHOLD_M = 0.20
        private const val JITTER_RESIDUAL_NOISE_FLOOR_M = 0.15
        private const val JITTER_ATTACK_ALPHA = 0.35
        private const val JITTER_DECAY_ALPHA = 0.10
    }

    @Volatile
    var altitude: Double = 0.0
        private set

    @Volatile
    var slope: Double = 0.0
        private set

    val slopePercent: Double
        get() = slope * 100.0

    @Volatile
    var baroBias: Double = 0.0
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set

    @Volatile
    var hasReferenceAnchor: Boolean = false
        private set

    @Volatile
    var isExplicitlyCalibratedAnchor: Boolean = false
        private set

    @Volatile
    var lastReferenceDatumShiftM: Double = 0.0
        private set

    @Volatile
    var hasBarometerSample: Boolean = false
        private set

    @Volatile
    var standstillDurationSec: Double = 0.0
        private set

    @Volatile
    var adaptiveBaroJitterVar: Double = 0.0
        private set

    @Volatile
    var demChatterVarM2: Double = 0.0
        private set

    @Volatile
    private var lastSpeedMps: Double = 0.0

    private var lastBaroAltM: Double = Double.NaN
    private var lastBaroVarM2: Double = rBaro
    private var lastRefAltM: Double = Double.NaN
    private var lastRefVarM2: Double = Double.NaN
    private var lastRefBaroAltM: Double = Double.NaN
    private var lastMovingBaroAltM: Double = Double.NaN
    private var lastBaroDeltaM: Double = 0.0
    private var hasPrevBaroDelta: Boolean = false
    private var lastBaroResidualM: Double = Double.NaN
    private var twoStateBaroOffsetM: Double = 0.0
    private var pendingTwoStateResumeAnchor: Boolean = false
    private var distSinceLastRefM: Double = 0.0
    private var demJumpScore: Double = 0.0

    @Synchronized
    internal fun demJumpScoreForTest(): Double = demJumpScore

    // Covariance elements
    @Volatile var p00: Double = 1.0 // var(h)
    @Volatile var p01: Double = 0.0 // cov(h, g)
    @Volatile var p10: Double = 0.0 // cov(g, h)
    @Volatile var p11: Double = 0.01 // var(g)
    @Volatile var p02: Double = 0.0 // cov(h, b_baro)
    @Volatile var p20: Double = 0.0 // cov(b_baro, h)
    @Volatile var p12: Double = 0.0 // cov(g, b_baro)
    @Volatile var p21: Double = 0.0 // cov(b_baro, g)
    @Volatile var p22: Double = 100.0 // var(b_baro)

    @Synchronized
    fun reset(initialAlt: Double = 0.0, initialSlope: Double = 0.0, initialBias: Double = 0.0) {
        altitude = initialAlt
        slope = initialSlope
        baroBias = initialBias
        p00 = if (is3StateMode) DEFAULT_UNANCHORED_ALT_VAR else rBaro
        p01 = 0.0
        p10 = 0.0
        p11 = 0.01
        p02 = 0.0
        p20 = 0.0
        p12 = 0.0
        p21 = 0.0
        p22 = 100.0
        hasReferenceAnchor = false
        isExplicitlyCalibratedAnchor = false
        lastReferenceDatumShiftM = 0.0
        hasBarometerSample = false
        standstillDurationSec = 0.0
        lastSpeedMps = 0.0
        adaptiveBaroJitterVar = 0.0
        demChatterVarM2 = 0.0
        lastBaroAltM = Double.NaN
        lastBaroVarM2 = rBaro
        lastRefAltM = Double.NaN
        lastRefVarM2 = Double.NaN
        lastRefBaroAltM = Double.NaN
        lastMovingBaroAltM = Double.NaN
        lastBaroDeltaM = 0.0
        hasPrevBaroDelta = false
        lastBaroResidualM = Double.NaN
        twoStateBaroOffsetM = 0.0
        pendingTwoStateResumeAnchor = false
        distSinceLastRefM = 0.0
        demJumpScore = 0.0
        isInitialized = false
    }

    /**
     * Silently re-anchors the live EKF to [lastAltitudeM] upon mid-workout crash/service resume
     * (`REQ-STB-025.3`). Explicitly marks [isInitialized] `true` with well-posed covariances and
     * absorbs any ISA pressure offset into [baroBias] (3-State) or [twoStateBaroOffsetM] (2-State)
     * whether invoked before or after the first barometer sample.
     */
    @Synchronized
    fun reanchorOnResume(lastAltitudeM: Double) {
        applyExplicitAnchor(lastAltitudeM, DEFAULT_VAR_DEM, isExplicitCalibration = false)
    }

    /**
     * Marks an already-initialized anchor as explicitly calibrated without altering state
     * (used on idempotent exact-match Known Location calibrations, `REQ-FIL-094.1`).
     */
    @Synchronized
    fun markExplicitlyCalibratedAnchor() {
        if (isInitialized) {
            isExplicitlyCalibratedAnchor = true
        }
    }

    /**
     * Explicitly calibrates the live EKF to ground-truth [referenceAltitudeM] (manual cockpit or
     * Known-Location calibration, `REQ-FIL-072.3`, `REQ-FIL-094.1`, `ATT-9957`, `ATT-10623`) using
     * [HIGH_PRECISION_ANCHOR_VAR]. Absorbs ISA pressure offset cleanly into [baroBias] (3-State) or
     * [twoStateBaroOffsetM] / [pendingTwoStateResumeAnchor] (2-State) before or after the first
     * barometer sample.
     *
     * @return `true` if [referenceAltitudeM] was finite and within `(-500, 9000)` m and applied.
     */
    @Synchronized
    fun calibrateReferenceAltitude(referenceAltitudeM: Double): Boolean =
        applyExplicitAnchor(referenceAltitudeM, HIGH_PRECISION_ANCHOR_VAR, isExplicitCalibration = true)

    private fun applyExplicitAnchor(
        targetAltitudeM: Double,
        threeStateVarM2: Double,
        isExplicitCalibration: Boolean
    ): Boolean {
        if (!targetAltitudeM.isFinite() || targetAltitudeM <= -500.0 || targetAltitudeM >= 9000.0) return false
        val anchorBaroVarM2 = lastBaroVarM2
        altitude = targetAltitudeM
        slope = if (isExplicitCalibration && isInitialized && slope.isFinite()) slope else 0.0
        lastBaroVarM2 = rBaro
        lastReferenceDatumShiftM = 0.0
        isExplicitlyCalibratedAnchor = isExplicitCalibration
        p01 = 0.0; p10 = 0.0
        p11 = resolveAnchorSlopeVariance(isExplicitCalibration)
        p02 = 0.0; p20 = 0.0; p12 = 0.0; p21 = 0.0
        distSinceLastRefM = 0.0
        demJumpScore = 0.0
        demChatterVarM2 = 0.0
        if (is3StateMode) {
            applyThreeStateAnchor(targetAltitudeM, threeStateVarM2, anchorBaroVarM2, isExplicitCalibration)
        } else {
            applyTwoStateAnchor(targetAltitudeM)
        }
        isInitialized = true
        return true
    }

    private fun resolveAnchorSlopeVariance(isExplicitCalibration: Boolean): Double {
        if (!isExplicitCalibration) return 0.01
        val hasValidPrior = isInitialized && p11.isFinite() && p11 > 0.0
        return if (hasValidPrior) min(p11, DEFAULT_CALIBRATED_SLOPE_VAR) else DEFAULT_CALIBRATED_SLOPE_VAR
    }

    private fun applyThreeStateAnchor(
        targetAltitudeM: Double,
        threeStateVarM2: Double,
        anchorBaroVarM2: Double,
        isExplicitCalibration: Boolean
    ) {
        p00 = threeStateVarM2; hasReferenceAnchor = true; lastRefAltM = targetAltitudeM; lastRefVarM2 = threeStateVarM2
        if (hasBarometerSample && lastBaroAltM.isFinite()) {
            p22 = if (isExplicitCalibration) max(1.0, threeStateVarM2 + anchorBaroVarM2) else 100.0
            baroBias = lastBaroAltM - targetAltitudeM; lastRefBaroAltM = lastBaroAltM; resetJitterTracker(lastBaroAltM)
        } else {
            p22 = 100.0; baroBias = 0.0; lastRefBaroAltM = Double.NaN
        }
        twoStateBaroOffsetM = 0.0; pendingTwoStateResumeAnchor = false
    }

    private fun applyTwoStateAnchor(targetAltitudeM: Double) {
        p00 = rBaro; p22 = 100.0; lastRefVarM2 = Double.NaN
        if (hasBarometerSample && lastBaroAltM.isFinite()) {
            twoStateBaroOffsetM = lastBaroAltM - targetAltitudeM; pendingTwoStateResumeAnchor = false
            resetJitterTracker(lastBaroAltM)
        } else {
            twoStateBaroOffsetM = 0.0; pendingTwoStateResumeAnchor = true
        }
    }

    @Synchronized
    fun setMode(threeState: Boolean) {
        if (is3StateMode == threeState) return
        is3StateMode = threeState
        hasReferenceAnchor = false
        isExplicitlyCalibratedAnchor = false
        lastReferenceDatumShiftM = 0.0
        lastBaroVarM2 = rBaro
        lastRefAltM = Double.NaN
        lastRefVarM2 = Double.NaN
        lastRefBaroAltM = Double.NaN
        adaptiveBaroJitterVar = 0.0
        demChatterVarM2 = 0.0
        distSinceLastRefM = 0.0
        demJumpScore = 0.0
        hasPrevBaroDelta = false
        lastBaroResidualM = Double.NaN
        twoStateBaroOffsetM = 0.0
        pendingTwoStateResumeAnchor = false
        if (threeState) {
            baroBias = 0.0
            if (isInitialized) {
                p00 = DEFAULT_UNANCHORED_ALT_VAR
                p01 = 0.0
                p10 = 0.0
            }
            p02 = 0.0
            p20 = 0.0
            p12 = 0.0
            p21 = 0.0
            p22 = 100.0
        }
    }

    private fun lowSpeedSlopeGainFactor(speedMps: Double): Double {
        if (speedMps < standstillSpeedThresholdMps) return 0.0
        if (speedMps >= LOW_SPEED_SLOPE_THRESHOLD_MPS) return 1.0
        val ratio = (speedMps - standstillSpeedThresholdMps) /
            (LOW_SPEED_SLOPE_THRESHOLD_MPS - standstillSpeedThresholdMps)
        return ratio * ratio
    }

    private fun clampPhysicalSlope(rawSlope: Double): Double {
        return rawSlope.coerceIn(-MAX_PHYSICAL_SLOPE, MAX_PHYSICAL_SLOPE)
    }

    /**
     * Propagates state and covariance forward across $\Delta t$ seconds at speed $v$.
     * Enforces standstill clamping when $v < v_{threshold}$ ($\Delta s = 0 \implies dh = 0, Q_g = 0$),
     * smoothly decays stale slope toward 0 during sustained standstill (REQ-FIL-023.2), and damps
     * low-speed slope process noise below [LOW_SPEED_SLOPE_THRESHOLD_MPS] (REQ-FIL-023.3).
     * Bounds `dtSec` to `MAX_DT_SEC` to prevent unbounded covariance growth after pause.
     */
    @Synchronized
    @JvmOverloads
    fun predict(
        dtSec: Double, speedMps: Double, deltaDistM: Double = speedMps * dtSec,
        allowStandstillClamping: Boolean = true
    ) {
        if (!isInitialized || dtSec <= 0.0) return

        val dtClamped = dtSec.coerceIn(0.0, MAX_DT_SEC)
        val speed = max(0.0, speedMps)
        lastSpeedMps = speed
        val deltaDistCalculated = if (deltaDistM == speedMps * dtSec) speed * dtClamped else deltaDistM
        val isStandstill = speed < standstillSpeedThresholdMps || deltaDistCalculated < 1e-5
        if (isStandstill) {
            predictStandstill(dtClamped, allowStandstillClamping)
            return
        }
        val deltaDist = max(0.0, deltaDistCalculated)
        standstillDurationSec = 0.0
        if (deltaDist.isFinite()) distSinceLastRefM = min(MAX_REF_STEP_DIST_M, distSinceLastRefM + deltaDist)

        // Kinematic state propagation: h_k = h_{k-1} + g_{k-1} * deltaDist
        altitude += slope * deltaDist

        // Covariance propagation: P^- = F * P * F^T + Q (damped below LOW_SPEED_SLOPE_THRESHOLD_MPS)
        val gainScale = lowSpeedSlopeGainFactor(speed)
        val qgVal = qg * deltaDist * gainScale
        val qhVal = qh * dtClamped

        val p00New = p00 + 2.0 * deltaDist * p01 + deltaDist * deltaDist * p11 + qhVal
        val p01New = p01 + deltaDist * p11
        val p11New = min(MAX_SLOPE_VARIANCE, p11 + qgVal)

        p00 = p00New
        p01 = p01New
        p10 = p01New
        p11 = p11New

        if (is3StateMode) {
            val p02New = p02 + deltaDist * p12
            p02 = p02New
            p20 = p02New
            p22 += qBias * dtClamped
        }
    }

    private fun predictStandstill(dtClamped: Double, allowStandstillClamping: Boolean) {
        // Standstill clamping: dh = 0, Qg = 0; add vertical process noise only when speed clamping is disabled
        standstillDurationSec += dtClamped
        if (standstillDurationSec >= STANDSTILL_SLOPE_GRACE_SEC && slope != 0.0) {
            val decay = exp(-dtClamped / STANDSTILL_SLOPE_DECAY_TAU_SEC)
            val decayed = slope * decay
            slope = if (abs(decayed) < 0.005) 0.0 else decayed
            p01 *= decay
            p10 = p01
            if (is3StateMode) {
                p12 *= decay
                p21 = p12
            }
        }
        if (!allowStandstillClamping) p00 += SPEEDLESS_Q_ALTITUDE * dtClamped
        if (is3StateMode) p22 += qBias * dtClamped
    }

    /**
     * Ingests a barometric altitude measurement (slew-clamped, without EMA).
     */
    @Synchronized
    @Suppress("ReturnCount")
    @JvmOverloads
    fun updateBarometer(
        baroAltM: Double,
        varBaro: Double = rBaro,
        isStandstill: Boolean = false,
        speedMps: Double = lastSpeedMps
    ) {
        if (!baroAltM.isFinite()) return
        val safeVarBaro = if (varBaro.isFinite() && varBaro > 0.0) varBaro else rBaro
        lastBaroVarM2 = safeVarBaro

        if (!isInitialized) {
            altitude = baroAltM
            slope = 0.0
            baroBias = 0.0
            p00 = if (is3StateMode) DEFAULT_UNANCHORED_ALT_VAR else safeVarBaro
            p11 = 0.01
            p22 = 100.0
            hasBarometerSample = true
            lastBaroAltM = baroAltM
            isInitialized = true
            resetJitterTracker(baroAltM)
            return
        }

        if (!is3StateMode && pendingTwoStateResumeAnchor && !hasBarometerSample) {
            twoStateBaroOffsetM = baroAltM - altitude
            pendingTwoStateResumeAnchor = false
            hasBarometerSample = true
            lastBaroAltM = baroAltM
            resetJitterTracker(baroAltM)
            return
        }

        if (is3StateMode && hasReferenceAnchor && !hasBarometerSample) {
            // Ref-before-Baro: absorb initial weather-pressure offset into baroBias without pulling altitude
            // and seed step-gating baro reference so the first post-anchor DEM update computes true deltaBaro (REQ-FIL-037.2)
            baroBias = baroAltM - altitude
            if (isExplicitlyCalibratedAnchor) {
                p22 = max(1.0, p00 + safeVarBaro)
            }
            hasBarometerSample = true
            lastBaroAltM = baroAltM
            lastRefBaroAltM = if (lastBaroVarM2 <= DEM_BARO_TRUST_VAR_THRESHOLD) baroAltM else Double.NaN
            resetJitterTracker(baroAltM)
            return
        }
        hasBarometerSample = true
        lastBaroAltM = baroAltM

        if (isStandstill) {
            // In standstill mode: ground altitude is clamped (dh = 0).
            // In 3-State mode (once anchored): update baroBias only after settled standstill grace
            // and clean baro variance with a conservative floor to prevent pre-stop filter lag or
            // pocket-handling spikes from ratcheting baroBias (REQ-FIL-097.3, ATT-10750).
            val canUpdateStandstillBias = standstillDurationSec >= STANDSTILL_SLOPE_GRACE_SEC &&
                safeVarBaro <= DEM_BARO_TRUST_VAR_THRESHOLD
            if (is3StateMode && hasReferenceAnchor && canUpdateStandstillBias) {
                val effStandstillVar = max(safeVarBaro, STANDSTILL_BIAS_VAR_FLOOR_M2)
                val y = baroAltM - (altitude + baroBias)
                val s = p22 + effStandstillVar
                val yH = applyHuber(y, s)
                val kBias = p22 / s
                baroBias += kBias * yH
                p22 = max(1e-6, max(p00, (1.0 - kBias) * p22))
            }
            lastMovingBaroAltM = baroAltM
            hasPrevBaroDelta = false
            lastBaroResidualM = Double.NaN
            return
        }

        val gainScale = lowSpeedSlopeGainFactor(max(0.0, speedMps))
        val rawResidual = if (!is3StateMode) (baroAltM - twoStateBaroOffsetM) - altitude else baroAltM - (altitude + baroBias)
        val effectiveVarBaro = safeVarBaro + updateAdaptiveJitterVariance(baroAltM, rawResidual)

        if (!is3StateMode) {
            // 2-State update: z = h
            val y = rawResidual
            val s = p00 + effectiveVarBaro
            val yH = applyHuber(y, s)
            val k0 = p00 / s
            val k1Eff = (p10 / s) * gainScale

            altitude += k0 * yH
            slope = clampPhysicalSlope(slope + k1Eff * yH)

            p00 = max(1e-6, (1.0 - k0) * p00)
            p01 = (1.0 - k0) * p01
            p10 = p01
            p11 = max(1e-8, p11 - k1Eff * p01)
        } else {
            // 3-State update: z = h + b_baro
            val y = rawResidual
            val s = p00 + 2.0 * p02 + p22 + effectiveVarBaro
            val yH = applyHuber(y, s)

            val k0 = (p00 + p02) / s
            val k1Eff = ((p10 + p12) / s) * gainScale
            val k2 = (p20 + p22) / s

            altitude += k0 * yH
            slope = clampPhysicalSlope(slope + k1Eff * yH)
            baroBias += k2 * yH

            // Exact symmetric 3x3 Joseph SPD covariance update for H = [1, 0, 1] (REQ-FIL-048.1)
            josephUpdate3x3Baro(k0, k1Eff, k2, effectiveVarBaro)
        }
    }

    private fun resetJitterTracker(baroAltM: Double) {
        lastMovingBaroAltM = baroAltM
        lastBaroDeltaM = 0.0
        hasPrevBaroDelta = false
        lastBaroResidualM = 0.0
        adaptiveBaroJitterVar = 0.0
    }

    /**
     * Detects cyclic sign-reversing barometric oscillations (second difference & residual reversals)
     * and scales adaptive jitter variance with fast attack / slow decay (REQ-FIL-026.2).
     */
    private fun updateAdaptiveJitterVariance(baroAltM: Double, residual: Double): Double {
        if (!lastMovingBaroAltM.isNaN()) {
            val deltaZ = baroAltM - lastMovingBaroAltM
            if (hasPrevBaroDelta) {
                val d2 = deltaZ - lastBaroDeltaM
                val stepReversed = deltaZ * lastBaroDeltaM < 0.0 && abs(d2) > JITTER_D2_THRESHOLD_M
                val residualReversed = !lastBaroResidualM.isNaN() &&
                    residual * lastBaroResidualM < 0.0 &&
                    abs(residual - lastBaroResidualM) > JITTER_RESIDUAL_NOISE_FLOOR_M &&
                    abs(d2) > JITTER_D2_THRESHOLD_M
                if (stepReversed || residualReversed) {
                    val amp = max(abs(d2) * 0.5, abs(residual))
                    val targetVar = min(MAX_ADAPTIVE_VAR_BARO, max(8.0, 20.0 * amp * amp))
                    adaptiveBaroJitterVar += JITTER_ATTACK_ALPHA * (targetVar - adaptiveBaroJitterVar)
                } else {
                    adaptiveBaroJitterVar *= (1.0 - JITTER_DECAY_ALPHA)
                    if (adaptiveBaroJitterVar < 1e-4) adaptiveBaroJitterVar = 0.0
                }
            }
            lastBaroDeltaM = deltaZ
            hasPrevBaroDelta = true
        }
        lastMovingBaroAltM = baroAltM
        lastBaroResidualM = residual
        return adaptiveBaroJitterVar
    }

    /**
     * Ingests an absolute reference altitude (DEM or GPS elevation) with post-anchor baro-vs-ref
     * step-discrepancy jump gating, quadratic Huber variance inflation, baro/standstill slope decoupling,
     * and exact symmetric Joseph SPD covariance update (REQ-FIL-037.1, REQ-FIL-037.2).
     *
     * @return `true` if this call performed initial 3-state re-anchoring from uncalibrated barometer altitude.
     */
    @Synchronized
    @Suppress("ReturnCount")
    @JvmOverloads
    fun updateReferenceAltitude(
        refAltM: Double,
        varRef: Double = rDem,
        enableStepGating: Boolean = varRef > DEM_HIGH_PRECISION_VAR_THRESHOLD
    ): Boolean {
        lastReferenceDatumShiftM = 0.0
        if (!refAltM.isFinite() || !varRef.isFinite() || varRef <= 0.0) return false

        if (!isInitialized) {
            altitude = refAltM
            slope = 0.0
            baroBias = 0.0
            p00 = varRef
            p11 = 0.01
            p22 = 100.0
            hasReferenceAnchor = true
            lastRefAltM = refAltM
            lastRefVarM2 = varRef
            distSinceLastRefM = 0.0
            demJumpScore = 0.0
            demChatterVarM2 = 0.0
            lastRefBaroAltM = if (hasBarometerSample && lastBaroVarM2 <= DEM_BARO_TRUST_VAR_THRESHOLD) {
                lastBaroAltM
            } else {
                Double.NaN
            }
            isInitialized = true
            return false
        }

        if (is3StateMode && !hasReferenceAnchor) {
            // Baro-before-Ref: snap altitude to first absolute reference and absorb weather offset into baroBias
            if (hasBarometerSample) {
                baroBias += (altitude - refAltM)
            }
            altitude = refAltM
            p00 = varRef
            p01 = 0.0
            p10 = 0.0
            p02 = 0.0
            p20 = 0.0
            p12 = 0.0
            p21 = 0.0
            p22 = 100.0
            hasReferenceAnchor = true
            lastRefAltM = refAltM
            lastRefVarM2 = varRef
            distSinceLastRefM = 0.0
            demJumpScore = 0.0
            demChatterVarM2 = 0.0
            lastRefBaroAltM = if (hasBarometerSample && lastBaroVarM2 <= DEM_BARO_TRUST_VAR_THRESHOLD) {
                lastBaroAltM
            } else {
                Double.NaN
            }
            return true
        }

        val y = refAltM - altitude
        val baroSlopeDecoupled = hasBarometerSample && lastBaroVarM2 <= DEM_DATUM_BLEND_MAX_BARO_VAR
        val calibratedVarRef = resolveCalibratedReferenceVariance(varRef, enableStepGating, baroSlopeDecoupled)
        val stepVarRef = computeStepGatedRefVariance(refAltM, varRef, calibratedVarRef, enableStepGating)
        val refHuberK = min(huberK, DEM_INNOVATION_HUBER_K)
        val sStep = p00 + stepVarRef
        val normRes = abs(y) / sqrt(max(1e-9, sStep))
        val effectiveVarRef = if (enableStepGating && normRes > refHuberK) {
            val ratio = normRes / refHuberK
            stepVarRef * ratio * ratio
        } else {
            stepVarRef
        }
        val yEff = if (enableStepGating && normRes > refHuberK) {
            (refHuberK / normRes) * y
        } else {
            y
        }
        val isStandstill = lastSpeedMps < standstillSpeedThresholdMps
        val gainScale = lowSpeedSlopeGainFactor(lastSpeedMps)
        val s = p00 + effectiveVarRef
        val k0 = p00 / s
        // Pair DEM-to-slope decoupling (k1 = 0) and datum-invariant k2 blend strictly on the same guard
        // (baroSlopeDecoupled = hasBarometerSample && lastBaroVarM2 <= 100.0 m^2) so running/walking dispersion
        // eliminates DEM slope spikes & tug-of-war while severe >100 m^2 pocket waves keep DEM tracking intact
        // (REQ-FIL-037.1, REQ-FIL-040.1, REQ-FIL-048.1, REQ-FIL-054.1, REQ-FIL-094.1).
        val k1Eff = if (baroSlopeDecoupled || isStandstill) 0.0 else (p10 / s) * gainScale

        if (!is3StateMode) {
            altitude += k0 * yEff
            slope = clampPhysicalSlope(slope + k1Eff * yEff)
            josephUpdate2x2(k0, k1Eff, effectiveVarRef)
        } else {
            val k2Opt = p20 / s
            val k2 = if (baroSlopeDecoupled) {
                val ratio = min(1.0, abs(y) / DEM_DATUM_BLEND_THRESHOLD_M)
                val datumBlend = ratio * ratio
                k2Opt + datumBlend * (-k0 - k2Opt)
            } else {
                k2Opt
            }
            val datumShift = k0 * yEff
            if ((baroSlopeDecoupled || !hasBarometerSample) && datumShift.isFinite()) {
                lastReferenceDatumShiftM = datumShift
            }
            altitude += datumShift
            slope = clampPhysicalSlope(slope + k1Eff * yEff)
            baroBias += k2 * yEff
            josephUpdate3x3(k0, k1Eff, k2, effectiveVarRef)
        }
        return false
    }

    private fun resolveCalibratedReferenceVariance(
        varRef: Double,
        enableStepGating: Boolean,
        baroSlopeDecoupled: Boolean
    ): Double {
        val calibratedThreeState = is3StateMode && isExplicitlyCalibratedAnchor
        if (!calibratedThreeState || !enableStepGating || !baroSlopeDecoupled) return varRef
        val targetFloorM2 = if (varRef >= DEFAULT_VAR_GPS) CALIBRATED_GPS_VAR_FLOOR_M2 else CALIBRATED_DEM_VAR_FLOOR_M2
        return if (varRef >= targetFloorM2) {
            varRef
        } else {
            val rawNoiseVarM2 = lastBaroVarM2 + adaptiveBaroJitterVar
            val noiseVarM2 = if (rawNoiseVarM2.isFinite()) rawNoiseVarM2 else CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2
            val cleanWeight = when {
                noiseVarM2 <= CALIBRATED_CLEAN_BARO_VAR_MAX_M2 -> 1.0
                noiseVarM2 >= CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2 -> 0.0
                else -> (CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2 - noiseVarM2) /
                    (CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2 - CALIBRATED_CLEAN_BARO_VAR_MAX_M2)
            }
            varRef + cleanWeight * (targetFloorM2 - varRef)
        }
    }

    private fun computeStepGatedRefVariance(
        refAltM: Double,
        rawVarRef: Double,
        effectiveBaseVarRef: Double,
        enableStepGating: Boolean
    ): Double {
        var stepVarRef = effectiveBaseVarRef
        val baroTrusted = lastBaroVarM2 <= DEM_BARO_TRUST_VAR_THRESHOLD
        val isAccuracyUpgrade = !lastRefVarM2.isNaN() && rawVarRef < lastRefVarM2
        if (!enableStepGating || isAccuracyUpgrade) {
            demJumpScore = 0.0
            demChatterVarM2 = 0.0
        }
        if (enableStepGating && !lastRefAltM.isNaN()) {
            val deltaRef = refAltM - lastRefAltM
            stepVarRef = max(stepVarRef, computeBaroDiscrepancyStepVar(deltaRef, effectiveBaseVarRef, baroTrusted))
            stepVarRef = max(stepVarRef, applySelfStepChatterGate(deltaRef, effectiveBaseVarRef, isAccuracyUpgrade))
            if (demChatterVarM2 > 0.0) {
                stepVarRef = max(stepVarRef, effectiveBaseVarRef + demChatterVarM2)
            }
        }
        // Always advance reference trackers so persistent corrections converge on subsequent ticks
        // while transient DEM grid-cell bounces inflate quadratically on both edges (REQ-FIL-037.2, REQ-FIL-054.1).
        // Clear lastRefBaroAltM while barometer dispersion exceeds trust threshold so post-recovery
        // ticks never compare against a pocket-corrupted baseline (REQ-FIL-040.2).
        lastRefAltM = refAltM
        lastRefVarM2 = rawVarRef
        distSinceLastRefM = 0.0
        if (hasBarometerSample && !lastBaroAltM.isNaN()) {
            lastRefBaroAltM = if (baroTrusted) lastBaroAltM else Double.NaN
        }
        return stepVarRef
    }

    private fun computeBaroDiscrepancyStepVar(
        deltaRef: Double,
        baseVarRef: Double,
        baroTrusted: Boolean
    ): Double {
        val baroBaselineReady = baroTrusted && hasBarometerSample
        val baroSamplesFinite = !lastRefBaroAltM.isNaN() && !lastBaroAltM.isNaN()
        if (!baroBaselineReady || !baroSamplesFinite) return baseVarRef
        val deltaBaro = lastBaroAltM - lastRefBaroAltM
        val stepDiscrepancy = abs(deltaRef - deltaBaro)
        return if (stepDiscrepancy <= DEM_STEP_GATE_THRESHOLD_M) {
            baseVarRef
        } else {
            val baseFactor = 1.0 + stepDiscrepancy * stepDiscrepancy
            val isAbruptStep = abs(deltaRef) >= DEM_ABRUPT_STEP_THRESHOLD_M &&
                abs(deltaBaro) < DEM_ABRUPT_STEP_FLAT_BARO_M
            baseVarRef * if (isAbruptStep) baseFactor * 4.0 else baseFactor
        }
    }

    private fun applySelfStepChatterGate(
        deltaRef: Double,
        baseVarRef: Double,
        isAccuracyUpgrade: Boolean
    ): Double {
        // Baro-independent physical DEM self-step gate + repeated-jump rough-DEM chatter memory (REQ-FIL-054.1)
        val maxPhysicalDelta = DEM_SELF_STEP_MARGIN_M + MAX_PHYSICAL_SLOPE * distSinceLastRefM
        val selfStepExcess = abs(deltaRef) - maxPhysicalDelta
        if (selfStepExcess <= 0.0) {
            demJumpScore *= DEM_CHATTER_SCORE_DECAY
            if (demJumpScore < 0.05) demJumpScore = 0.0
            demChatterVarM2 *= DEM_CHATTER_VAR_DECAY
            if (demChatterVarM2 < 1.0) demChatterVarM2 = 0.0
            return baseVarRef
        }
        val selfFactor = 1.0 + DEM_SELF_STEP_VAR_SCALE * selfStepExcess * selfStepExcess
        val selfVar = baseVarRef * selfFactor
        if (!isAccuracyUpgrade) {
            demJumpScore = min(MAX_DEM_JUMP_SCORE, demJumpScore + 1.0)
            if (demJumpScore >= DEM_CHATTER_SCORE_THRESHOLD) {
                demChatterVarM2 = max(demChatterVarM2, min(MAX_DEM_CHATTER_VAR, selfVar))
            }
        }
        return selfVar
    }

    /**
     * Exact symmetric 2x2 Joseph SPD covariance update for H = [1, 0], K = [k0, k1]^T, R = rVar (REQ-FIL-037.1).
     */
    private fun josephUpdate2x2(k0: Double, k1: Double, rVar: Double) {
        val a = 1.0 - k0
        val b = -k1
        val m00 = a * p00
        val m01 = a * p01
        val m10 = b * p00 + p10
        val m11 = b * p01 + p11

        p00 = max(1e-6, m00 * a + k0 * k0 * rVar)
        val newP01 = m00 * b + m01 + k0 * k1 * rVar
        p01 = newP01
        p10 = newP01
        p11 = max(1e-8, m10 * b + m11 + k1 * k1 * rVar)
    }

    /**
     * Exact symmetric 3x3 Joseph SPD covariance update for H = [1, 0, 0], K = [k0, k1, k2]^T, R = rVar (REQ-FIL-037.1).
     */
    private fun josephUpdate3x3(k0: Double, k1: Double, k2: Double, rVar: Double) {
        val a = 1.0 - k0
        val b = -k1
        val c = -k2

        val m00 = a * p00
        val m01 = a * p01
        val m02 = a * p02
        val m10 = b * p00 + p10
        val m11 = b * p01 + p11
        val m12 = b * p02 + p12
        val m20 = c * p00 + p20
        val m22 = c * p02 + p22

        val newP00 = max(1e-6, m00 * a + k0 * k0 * rVar)
        val newP01 = m00 * b + m01 + k0 * k1 * rVar
        val newP02 = m00 * c + m02 + k0 * k2 * rVar
        val newP11 = max(1e-8, m10 * b + m11 + k1 * k1 * rVar)
        val newP12 = m10 * c + m12 + k1 * k2 * rVar
        val newP22 = max(1e-6, m20 * c + m22 + k2 * k2 * rVar)

        p00 = newP00
        p01 = newP01
        p10 = newP01
        p02 = newP02
        p20 = newP02
        p11 = newP11
        p12 = newP12
        p21 = newP12
        p22 = newP22
    }

    /**
     * Exact symmetric 3x3 Joseph SPD covariance update for H = [1, 0, 1], K = [k0, k1, k2]^T, R = rVar
     * so damped low-speed slope gains (`gainScale < 1.0`) preserve strict symmetry and SPD (REQ-FIL-048.1).
     */
    private fun josephUpdate3x3Baro(k0: Double, k1: Double, k2: Double, rVar: Double) {
        val a00 = 1.0 - k0
        val a02 = -k0
        val a10 = -k1
        val a12 = -k1
        val a20 = -k2
        val a22 = 1.0 - k2

        val m00 = a00 * p00 + a02 * p20
        val m01 = a00 * p01 + a02 * p21
        val m02 = a00 * p02 + a02 * p22
        val m10 = a10 * p00 + p10 + a12 * p20
        val m11 = a10 * p01 + p11 + a12 * p21
        val m12 = a10 * p02 + p12 + a12 * p22
        val m20 = a20 * p00 + a22 * p20
        val m22 = a20 * p02 + a22 * p22

        val newP00 = max(1e-6, m00 * a00 + m02 * a02 + k0 * k0 * rVar)
        val newP01 = m00 * a10 + m01 + m02 * a12 + k0 * k1 * rVar
        val newP02 = m00 * a20 + m02 * a22 + k0 * k2 * rVar
        val newP11 = max(1e-8, m10 * a10 + m11 + m12 * a12 + k1 * k1 * rVar)
        val newP12 = m10 * a20 + m12 * a22 + k1 * k2 * rVar
        val newP22 = max(1e-6, m20 * a20 + m22 * a22 + k2 * k2 * rVar)

        p00 = newP00
        p01 = newP01
        p10 = newP01
        p02 = newP02
        p20 = newP02
        p11 = newP11
        p12 = newP12
        p21 = newP12
        p22 = newP22
    }

    @Synchronized
    fun getVerticalSpeedMps(speedMps: Double): Double {
        return if (speedMps < standstillSpeedThresholdMps) 0.0 else slope * speedMps
    }

    @Synchronized
    fun getVamMph(speedMps: Double): Double {
        return getVerticalSpeedMps(speedMps) * 3600.0
    }

    private fun applyHuber(residual: Double, variance: Double): Double {
        val stdDev = sqrt(max(1e-9, variance))
        val limit = huberK * stdDev
        val absRes = abs(residual)
        return if (absRes <= limit || absRes < 1e-9) {
            residual
        } else {
            (limit / absRes) * residual
        }
    }
}
