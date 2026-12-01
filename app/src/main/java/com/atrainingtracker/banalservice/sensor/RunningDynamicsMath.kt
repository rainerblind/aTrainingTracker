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

package com.atrainingtracker.banalservice.sensor

/**
 * Pure-JVM Running Dynamics unit conversion constants, physiological plausibility bounds,
 * and automatic Vertical Ratio derivation (`REQ-EXP-054.2`, `ATT-8191`).
 */
object RunningDynamicsMath {
    /** Centimeters per millimeter scale (`1 cm = 10 mm`). */
    const val CM_TO_MM: Double = 10.0

    /** Meters per millimeter scale (`1 m = 1000 mm`). */
    const val M_TO_MM: Double = 1000.0

    /** Centimeters per inch (`1 in = 2.54 cm`). */
    const val CM_PER_INCH: Double = 2.54

    /** Plausible Vertical Oscillation bounds in centimeters (`[1.0, 25.0] cm`). */
    const val MIN_VERTICAL_OSCILLATION_CM: Double = 1.0
    const val MAX_VERTICAL_OSCILLATION_CM: Double = 25.0

    /** Plausible Ground Contact Time bounds in milliseconds (`[50.0, 1000.0] ms`). */
    const val MIN_GROUND_CONTACT_TIME_MS: Double = 50.0
    const val MAX_GROUND_CONTACT_TIME_MS: Double = 1000.0

    /** Plausible Ground Contact Balance bounds in percent left-foot share (`[0.0, 100.0] %`). */
    const val MIN_GROUND_CONTACT_BALANCE_PCT: Double = 0.0
    const val MAX_GROUND_CONTACT_BALANCE_PCT: Double = 100.0

    /** Plausible Step Length bounds in meters (`[0.2, 3.0] m`). */
    const val MIN_STEP_LENGTH_M: Double = 0.2
    const val MAX_STEP_LENGTH_M: Double = 3.0

    /** Plausible Vertical Ratio bounds in percent (`[0.5, 30.0] %`). */
    const val MIN_VERTICAL_RATIO_PCT: Double = 0.5
    const val MAX_VERTICAL_RATIO_PCT: Double = 30.0

    /** Returns true iff [voCm] is finite and within `[1.0, 25.0]` cm. */
    @JvmStatic
    fun isValidVerticalOscillationCm(voCm: Double?): Boolean =
        voCm != null && voCm.isFinite() && voCm in MIN_VERTICAL_OSCILLATION_CM..MAX_VERTICAL_OSCILLATION_CM

    /** Returns true iff [gctMs] is finite and within `[50.0, 1000.0]` ms. */
    @JvmStatic
    fun isValidGroundContactTimeMs(gctMs: Double?): Boolean =
        gctMs != null && gctMs.isFinite() && gctMs in MIN_GROUND_CONTACT_TIME_MS..MAX_GROUND_CONTACT_TIME_MS

    /** Returns true iff [balancePct] is finite and within `[0.0, 100.0]` %. */
    @JvmStatic
    fun isValidGroundContactBalancePct(balancePct: Double?): Boolean =
        balancePct != null && balancePct.isFinite() &&
            balancePct in MIN_GROUND_CONTACT_BALANCE_PCT..MAX_GROUND_CONTACT_BALANCE_PCT

    /** Returns true iff [stepLengthM] is finite and within `[0.2, 3.0]` m. */
    @JvmStatic
    fun isValidStepLengthM(stepLengthM: Double?): Boolean =
        stepLengthM != null && stepLengthM.isFinite() && stepLengthM in MIN_STEP_LENGTH_M..MAX_STEP_LENGTH_M

    /** Returns true iff [verticalRatioPct] is finite and within `[0.5, 30.0]` %. */
    @JvmStatic
    fun isValidVerticalRatioPct(verticalRatioPct: Double?): Boolean =
        verticalRatioPct != null && verticalRatioPct.isFinite() &&
            verticalRatioPct in MIN_VERTICAL_RATIO_PCT..MAX_VERTICAL_RATIO_PCT

    /**
     * Automatically derives Vertical Ratio (`%`) from Vertical Oscillation ([verticalOscillationCm], cm)
     * and Step Length ([stepLengthMeters], m):
     * `(VO_cm / (SL_m * 100)) * 100 = VO_cm / SL_m`.
     *
     * Returns `null` when either input is absent, non-finite, or outside plausible physiological bounds.
     */
    @JvmStatic
    fun deriveVerticalRatioPct(
        verticalOscillationCm: Double?,
        stepLengthMeters: Double?
    ): Double? {
        if (!isValidVerticalOscillationCm(verticalOscillationCm) ||
            !isValidStepLengthM(stepLengthMeters)
        ) {
            return null
        }
        val ratioPct = verticalOscillationCm!! / stepLengthMeters!!
        return ratioPct.takeIf { isValidVerticalRatioPct(it) }
    }

    /**
     * Resolves an effective Vertical Ratio (`%`), preferring an explicit valid [explicitVerticalRatioPct]
     * and falling back to [deriveVerticalRatioPct] when explicit VR is absent or invalid.
     */
    @JvmStatic
    fun resolveVerticalRatioPct(
        explicitVerticalRatioPct: Double?,
        verticalOscillationCm: Double?,
        stepLengthMeters: Double?
    ): Double? = explicitVerticalRatioPct?.takeIf { isValidVerticalRatioPct(it) }
        ?: deriveVerticalRatioPct(verticalOscillationCm, stepLengthMeters)
}
