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
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.odometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class OrientationStats(
    val meanInclinationDeg: Double,
    val swingSdDeg: Double,
    val oscillationAnglesDeg: DoubleArray,
    val timestampsMs: LongArray
)

internal data class WorldZArmSwingFeatures(
    val armSwingAmpMps2: Double,
    val stepAmpMps2: Double,
    val subHarmonicRatio: Double
) {
    val isPelvisLocked: Boolean
        get() = armSwingAmpMps2 < PELVIS_LOCKED_MAX_AMP_MPS2 && subHarmonicRatio < PELVIS_LOCKED_MAX_RATIO

    val isArmSwingCorroborated: Boolean
        get() = armSwingAmpMps2 >= ARM_SWING_CORR_MIN_AMP_MPS2 && subHarmonicRatio >= ARM_SWING_CORR_MIN_RATIO

    companion object {
        const val PELVIS_LOCKED_MAX_AMP_MPS2 = 1.35
        const val PELVIS_LOCKED_MAX_RATIO = 0.16
        const val ARM_SWING_CORR_MIN_AMP_MPS2 = 1.80
        const val ARM_SWING_CORR_MIN_RATIO = 0.20
    }
}

/**
 * Pure-JVM stateless carriage mode scoring and zero-allocation Hann-windowed world-Z
 * sub-harmonic arm-swing DFT extractor for [PhoneCarriageClassifier] (`REQ-FIL-073`, `ATT-9968`).
 */
@Suppress("MagicNumber", "ComplexMethod", "LongParameterList", "ReturnCount")
internal object PhoneCarriageModeScorer {
    const val WORLD_Z_MIN_SAMPLES = 150
    private const val EASY_RUN_MIN_STEP_HZ = 2.15
    private const val MAX_EVAL_STEP_FREQ_HZ = 4.5
    private const val DEFAULT_RUN_STEP_FREQ_HZ = 2.75
    private const val WORLD_Z_RATIO_DENOM_FLOOR_MPS2 = 0.5

    /**
     * Evaluates zero-allocation DC-subtracted Hann-windowed DFT amplitudes at `0.5 * f_eval`
     * (arm-swing sub-harmonic) and `1.0 * f_eval` (pelvis step fundamental) from a 50-Hz
     * world-vertical acceleration ring buffer (`REQ-FIL-073.1`).
     */
    fun computeWorldZArmSwing(worldZRing: DoubleRingBuffer, stepFreqHz: Double?): WorldZArmSwingFeatures? {
        val n = worldZRing.size
        if (n < WORLD_Z_MIN_SAMPLES) return null
        var sum = 0.0
        worldZRing.forEachChronologicalIndexed { _, x -> sum += x }
        val mean = sum / n
        if (!mean.isFinite()) return null
        val fEval = if (stepFreqHz != null && stepFreqHz.isFinite() && stepFreqHz >= EASY_RUN_MIN_STEP_HZ) {
            stepFreqHz.coerceAtMost(MAX_EVAL_STEP_FREQ_HZ)
        } else {
            DEFAULT_RUN_STEP_FREQ_HZ
        }
        val wStep = 2.0 * PI / (n - 1)
        val halfStep = 2.0 * PI * (0.5 * fEval) / ImuCadenceDspConstants.FS_HZ
        val fullStep = 2.0 * PI * fEval / ImuCadenceDspConstants.FS_HZ
        var reHalf = 0.0; var imHalf = 0.0; var reFull = 0.0; var imFull = 0.0; var wSum = 0.0
        worldZRing.forEachChronologicalIndexed { i, x ->
            val w = 0.5 * (1.0 - cos(wStep * i))
            val v = (x - mean) * w
            val angHalf = halfStep * i
            reHalf += v * cos(angHalf); imHalf -= v * sin(angHalf)
            val angFull = fullStep * i
            reFull += v * cos(angFull); imFull -= v * sin(angFull)
            wSum += w
        }
        if (!wSum.isFinite() || wSum <= 0.0) return null
        val armSwingAmp = 2.0 * hypot(reHalf, imHalf) / wSum
        val stepAmp = 2.0 * hypot(reFull, imFull) / wSum
        if (!armSwingAmp.isFinite() || !stepAmp.isFinite()) return null
        val ratio = armSwingAmp / maxOf(WORLD_Z_RATIO_DENOM_FLOOR_MPS2, stepAmp)
        return if (ratio.isFinite()) WorldZArmSwingFeatures(armSwingAmp, stepAmp, ratio) else null
    }

    private fun handlebarInclinationScore(inc: Double, sd: Double): Double = when {
        inc < 18.0 && sd < 8.5 -> 3.2
        inc < 28.0 && sd < 4.5 -> 2.0
        inc < 35.0 && sd < 2.0 -> 0.8
        inc >= 42.0 -> -1.8
        else -> 0.0
    }

    fun scoreBikeHandlebar(
        o: OrientationStats?,
        yawResidualRms: Double?,
        baroStepRms: Double?,
        speedMps: Double?
    ): Double {
        var score = 0.0
        if (o != null) {
            score += if (o.swingSdDeg < 3.8) 3.0 else if (o.swingSdDeg < 5.5) 1.5 else -2.5
            score += handlebarInclinationScore(o.meanInclinationDeg, o.swingSdDeg)
        }
        if (yawResidualRms != null) {
            score += if (yawResidualRms < 0.12) 2.2 else if (yawResidualRms < 0.32) 1.4
                else if (yawResidualRms < 0.45) 0.2 else -2.0
        }
        if (baroStepRms != null) {
            score += if (baroStepRms < 0.22) 1.8 else if (baroStepRms < 0.35) 1.0
                else if (baroStepRms < 0.55) 0.0 else -1.5
        }
        if (speedMps != null && speedMps > 2.2) score += 0.3
        return score
    }

    fun scoreBikeJerseyBack(
        o: OrientationStats?,
        yawResidualRms: Double?,
        rawGyroRms: Double?,
        baroStepRms: Double?
    ): Double {
        var score = 0.0
        if (o != null) {
            score += when {
                o.meanInclinationDeg in 28.0..75.0 -> 2.2
                o.meanInclinationDeg >= 20.0 && o.meanInclinationDeg < 28.0 -> 0.4
                o.meanInclinationDeg < 18.0 -> -4.5
                else -> 0.0
            }
            score += if (o.swingSdDeg < 1.2) 0.4 else if (o.swingSdDeg <= 7.5) 2.8
                else if (o.swingSdDeg <= 11.5) 1.4 else if (o.swingSdDeg <= 13.5) -1.2 else -3.5
        }
        if (yawResidualRms != null) {
            score += if (yawResidualRms < 0.06) 0.4 else if (yawResidualRms <= 0.35) 2.4
                else if (yawResidualRms <= 0.50) 1.0 else -1.5
        }
        if (rawGyroRms != null) score += if (rawGyroRms >= 1.45) -3.2 else if (rawGyroRms >= 1.15) -1.2 else 0.0
        if (baroStepRms != null) score += if (baroStepRms >= 0.15) 0.8 else 0.2
        return score
    }

    fun scoreBikeFrontPocket(
        o: OrientationStats?,
        yawResidualRms: Double?,
        rawGyroRms: Double?,
        baroStepRms: Double?,
        dominantFreqHz: Double?
    ): Double {
        var score = 0.0
        if (o != null) {
            score += if (o.swingSdDeg >= 15.0) 4.6 else if (o.swingSdDeg >= 12.5) 3.0
                else if (o.swingSdDeg >= 11.0) 0.8 else if (o.swingSdDeg >= 9.0) -1.2 else -2.8
            if (o.meanInclinationDeg < 18.0 && o.swingSdDeg < 8.5) score -= 2.5
        }
        if (yawResidualRms != null) {
            score += if (yawResidualRms >= 0.50) 2.8 else if (yawResidualRms >= 0.38) 1.8
                else if (yawResidualRms >= 0.28) 0.6 else -2.0
        }
        if (rawGyroRms != null) score += if (rawGyroRms >= 1.45) 2.8 else if (rawGyroRms >= 1.15) 1.2
            else if (rawGyroRms < 1.00) -2.8 else -1.0
        if (baroStepRms != null) score += if (baroStepRms >= 0.35) 1.0 else if (baroStepRms >= 0.26) 0.4 else -0.8
        if (dominantFreqHz != null && dominantFreqHz in 0.80..1.75) {
            score += if (o == null || o.swingSdDeg >= 11.0) 1.0 else 0.2
        }
        return score
    }

    fun scoreRunWaistHip(
        o: OrientationStats?,
        yawResidualRms: Double?,
        rawGyroRms: Double?,
        baroStepRms: Double?,
        stepFreqHz: Double?,
        worldZArmSwing: WorldZArmSwingFeatures?,
        glanceCount: Int,
        allowGlanceTerm: Boolean
    ): Double {
        var score = 0.0
        val pelvisLocked = worldZArmSwing?.isPelvisLocked == true
        if (o != null) {
            score += if (pelvisLocked) {
                when {
                    o.swingSdDeg < 10.0 -> 2.6
                    o.swingSdDeg < 16.0 -> 2.0
                    o.swingSdDeg < 18.0 -> 0.8
                    o.swingSdDeg < 22.0 -> -0.5
                    else -> -2.0
                }
            } else {
                when {
                    o.swingSdDeg < 10.0 -> 2.6
                    o.swingSdDeg < 15.0 -> 2.0
                    o.swingSdDeg < 17.0 -> 0.8
                    o.swingSdDeg < 20.0 -> -1.0
                    else -> -2.2
                }
            }
        }
        if (worldZArmSwing != null) {
            score += when {
                pelvisLocked -> 1.6
                worldZArmSwing.armSwingAmpMps2 < 1.80 && worldZArmSwing.subHarmonicRatio < 0.22 -> 0.4
                worldZArmSwing.armSwingAmpMps2 >= 2.80 ||
                    (worldZArmSwing.armSwingAmpMps2 >= WorldZArmSwingFeatures.PELVIS_LOCKED_MAX_AMP_MPS2 &&
                        worldZArmSwing.subHarmonicRatio >= 0.30) -> -3.6
                else -> -1.6
            }
        }
        if (yawResidualRms != null) {
            score += if (pelvisLocked) {
                if (yawResidualRms < 0.06) 0.8 else 1.8
            } else {
                when {
                    yawResidualRms < 0.06 -> 0.8
                    yawResidualRms <= 0.48 -> 2.2
                    yawResidualRms <= 0.85 -> 1.8
                    yawResidualRms <= 1.15 -> 0.4
                    else -> -1.2
                }
            }
        }
        if (rawGyroRms != null && worldZArmSwing == null) {
            score += if (rawGyroRms >= 2.25) -1.4 else 0.0
        }
        if (baroStepRms != null) {
            score += if (baroStepRms >= 0.45) 0.6 else 0.4
        }
        if (stepFreqHz != null && stepFreqHz >= EASY_RUN_MIN_STEP_HZ) {
            score += 0.8
        }
        if (allowGlanceTerm) score += if (glanceCount == 0) 0.8 else -2.0
        return score
    }

    fun scoreRunBicepArm(
        o: OrientationStats?,
        yawResidualRms: Double?,
        rawGyroRms: Double?,
        baroStepRms: Double?,
        dominantFreqHz: Double?,
        stepFreqHz: Double?,
        worldZArmSwing: WorldZArmSwingFeatures?,
        glanceCount: Int,
        allowGlanceTerm: Boolean
    ): Double {
        var score = 0.0
        if (o != null) {
            score += when {
                o.swingSdDeg >= 15.5 -> 2.4
                o.swingSdDeg >= 11.5 -> 1.2
                else -> -0.8
            }
        }
        if (worldZArmSwing != null) {
            score += when {
                worldZArmSwing.armSwingAmpMps2 in 1.35..3.20 &&
                    worldZArmSwing.subHarmonicRatio in 0.18..0.45 -> 2.2
                worldZArmSwing.armSwingAmpMps2 > 3.20 -> -1.6
                worldZArmSwing.isPelvisLocked -> -2.4
                else -> 0.0
            }
        }
        if (yawResidualRms != null) {
            score += when {
                yawResidualRms < 0.16 -> -1.0
                yawResidualRms <= 0.50 -> 2.0
                yawResidualRms <= 0.65 -> 0.2
                else -> -1.8
            }
        }
        if (rawGyroRms != null) {
            score += if (rawGyroRms in 1.80..2.80) 1.0 else 0.0
        }
        if (baroStepRms != null) {
            score += if (baroStepRms < 0.36) 0.8 else -0.4
        }
        if (dominantFreqHz != null && stepFreqHz != null && abs(dominantFreqHz - 0.5 * stepFreqHz) <= 0.35) {
            score += 1.4
        } else if (dominantFreqHz != null && dominantFreqHz in 1.1..1.85) {
            score += 0.8
        }
        if (allowGlanceTerm) score += if (glanceCount == 0) 0.4 else -2.2
        return score
    }

    fun scoreRunHandheld(
        o: OrientationStats?,
        yawResidualRms: Double?,
        rawGyroRms: Double?,
        baroStepRms: Double?,
        worldZArmSwing: WorldZArmSwingFeatures?,
        glanceCount: Int,
        allowGlanceBonus: Boolean
    ): Double {
        var score = 0.0
        val glanceActive = allowGlanceBonus && glanceCount >= 1
        if (o != null) {
            score += when {
                o.swingSdDeg >= 16.5 -> 2.4
                o.swingSdDeg >= 13.5 -> 1.2
                glanceActive -> 0.0
                else -> -1.2
            }
        }
        if (worldZArmSwing != null) {
            score += when {
                worldZArmSwing.armSwingAmpMps2 >= 2.80 && worldZArmSwing.subHarmonicRatio >= 0.25 -> 3.6
                worldZArmSwing.isArmSwingCorroborated -> 1.8
                worldZArmSwing.isPelvisLocked -> -3.6
                else -> -0.8
            }
        }
        if (yawResidualRms != null) {
            score += when {
                yawResidualRms >= 0.72 -> 2.2
                yawResidualRms >= 0.55 -> 0.8
                else -> -1.5
            }
        }
        if (rawGyroRms != null) {
            score += when {
                worldZArmSwing == null && yawResidualRms != null && yawResidualRms < 0.55 ->
                    if (rawGyroRms >= 1.40) -1.2 else 0.0
                rawGyroRms >= 2.20 -> 1.4
                rawGyroRms >= 1.85 -> 0.4
                else -> 0.0
            }
        }
        if (baroStepRms != null) {
            score += if (baroStepRms < 0.45) 0.4 else 0.0
        }
        if (glanceActive) score += 4.2
        return score
    }
}
