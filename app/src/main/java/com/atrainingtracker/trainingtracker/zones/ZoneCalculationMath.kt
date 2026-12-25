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

package com.atrainingtracker.trainingtracker.zones


/**
 * Pure mathematical engine for calculating physiological training zone boundaries
 * from Functional Threshold Power (FTP) and Heart Rate baselines.
 *
 * Conforms to REQ-UI-373 under ASPICE SWE.2:
 * - Coggan 7-Zone Cycling Power Framework (Z1..Z6 cutoffs, Z7 capped at 2500W).
 * - Heart Rate Model A (% of HRmax) and Model B (Karvonen Heart Rate Reserve).
 * - Deterministic half-up rounding with strict monotonic ascending boundary rationalization (Zn >= Zn-1 + 1).
 */
object ZoneCalculationMath {

    const val MIN_FTP = 50
    const val MAX_FTP = 600

    const val MIN_HR_MAX = 80
    const val MAX_HR_MAX = 240

    const val MIN_HR_REST = 30
    const val MAX_HR_REST = 120

    const val MIN_LTHR = 80
    const val MAX_LTHR = 230

    const val MIN_LT1_HR = 60
    const val MAX_LT1_HR = 220

    const val MIN_LT1_PWR = 30
    const val MAX_LT1_PWR = 500

    const val MIN_KARVONEN_RESERVE = 20
    const val ZONE_7_POWER_CEILING = 2500

    private const val COGGAN_Z1_FRACTION = 0.55
    private const val COGGAN_Z2_FRACTION = 0.75
    private const val COGGAN_Z3_FRACTION = 0.90
    private const val COGGAN_Z4_FRACTION = 1.05
    private const val COGGAN_Z5_FRACTION = 1.20
    private const val COGGAN_Z6_FRACTION = 1.50

    private const val HR_MAX_Z1_FRACTION = 0.59
    private const val HR_MAX_Z2_FRACTION = 0.69
    private const val HR_MAX_Z3_FRACTION = 0.79
    private const val HR_MAX_Z4_FRACTION = 0.89

    private const val THRESHOLD_Z1_HRR_FRACTION = 0.70
    private const val THRESHOLD_Z1_FALLBACK_FRACTION = 0.85

    private const val LTHR_Z1_FRACTION = 0.81
    private const val LTHR_Z2_FRACTION = 0.89
    private const val LTHR_Z3_FRACTION = 0.93

    /**
     * Calculates 7 Coggan cycling power zone boundaries from Functional Threshold Power (FTP, in Watts).
     *
     * Percentages:
     * - Zone 1 (Active Recovery): <= 55% FTP
     * - Zone 2 (Endurance): <= 75% FTP
     * - Zone 3 (Tempo): <= 90% FTP
     * - Zone 4 (Lactate Threshold): <= 105% FTP
     * - Zone 5 (VO2 Max): <= 120% FTP
     * - Zone 6 (Anaerobic Capacity): <= 150% FTP
     * - Zone 7 (Neuromuscular Power): > Z6, capped at physical ceiling 2500W.
     *
     * @param ftp Functional Threshold Power in Watts (must be in [50, 600]).
     * @return [PowerZoneThresholds] containing strictly ascending integer cutoffs Z1..Z6.
     * @throws IllegalArgumentException if FTP is out of bounds or calculation violates invariants.
     */
    fun calculateCogganPowerZones(ftp: Int): PowerZoneThresholds {
        require(ftp in MIN_FTP..MAX_FTP) { "FTP ($ftp W) must be in [$MIN_FTP, $MAX_FTP]" }

        var z1 = Math.round(COGGAN_Z1_FRACTION * ftp).toInt()
        var z2 = Math.round(COGGAN_Z2_FRACTION * ftp).toInt()
        var z3 = Math.round(COGGAN_Z3_FRACTION * ftp).toInt()
        var z4 = Math.round(COGGAN_Z4_FRACTION * ftp).toInt()
        var z5 = Math.round(COGGAN_Z5_FRACTION * ftp).toInt()
        var z6 = Math.round(COGGAN_Z6_FRACTION * ftp).toInt()

        // Monotonic ascending boundary rationalization (Zn >= Zn-1 + 1)
        if (z2 <= z1) z2 = z1 + 1
        if (z3 <= z2) z3 = z2 + 1
        if (z4 <= z3) z4 = z3 + 1
        if (z5 <= z4) z5 = z4 + 1
        if (z6 <= z5) z6 = z5 + 1

        require(z6 < ZONE_7_POWER_CEILING) {
            "Zone 6 cutoff ($z6 W) must be strictly less than Zone 7 physical ceiling ($ZONE_7_POWER_CEILING W)"
        }

        return PowerZoneThresholds(
            z1Max = z1,
            z2Max = z2,
            z3Max = z3,
            z4Max = z4,
            z5Max = z5,
            z6Max = z6
        )
    }

    /**
     * Calculates 5 heart rate zone cutoffs using standard percentage of maximum heart rate (% of HRmax).
     */
    fun calculateHeartRateZonesMax(hrMax: Int): HeartRateZoneThresholds {
        require(hrMax in MIN_HR_MAX..MAX_HR_MAX) { "HRmax ($hrMax bpm) must be in [$MIN_HR_MAX, $MAX_HR_MAX]" }

        var z1 = Math.round(HR_MAX_Z1_FRACTION * hrMax).toInt()
        var z2 = Math.round(HR_MAX_Z2_FRACTION * hrMax).toInt()
        var z3 = Math.round(HR_MAX_Z3_FRACTION * hrMax).toInt()
        var z4 = Math.round(HR_MAX_Z4_FRACTION * hrMax).toInt()

        if (z2 <= z1) z2 = z1 + 1
        if (z3 <= z2) z3 = z2 + 1
        if (z4 <= z3) z4 = z3 + 1

        require(z4 < hrMax) { "Zone 4 cutoff ($z4 bpm) must be strictly less than HRmax ($hrMax bpm)" }

        return HeartRateZoneThresholds(z1Max = z1, z2Max = z2, z3Max = z3, z4Max = z4)
    }

    /**
     * Calculates 5 heart rate zone cutoffs using the Karvonen formula (Heart Rate Reserve).
     */
    fun calculateKarvonenHeartRateZones(hrMax: Int, hrRest: Int): HeartRateZoneThresholds {
        require(hrMax in MIN_HR_MAX..MAX_HR_MAX) { "HRmax ($hrMax bpm) must be in [$MIN_HR_MAX, $MAX_HR_MAX]" }
        require(hrRest in MIN_HR_REST..MAX_HR_REST) { "HRrest ($hrRest bpm) must be in [$MIN_HR_REST, $MAX_HR_REST]" }
        require(hrMax > hrRest) { "HRmax ($hrMax bpm) must be greater than HRrest ($hrRest bpm)" }

        val hrr = hrMax - hrRest
        require(hrr >= MIN_KARVONEN_RESERVE) {
            "Heart Rate Reserve ($hrr bpm) must be at least $MIN_KARVONEN_RESERVE bpm"
        }

        var z1 = Math.round(hrRest + HR_MAX_Z1_FRACTION * hrr).toInt()
        var z2 = Math.round(hrRest + HR_MAX_Z2_FRACTION * hrr).toInt()
        var z3 = Math.round(hrRest + HR_MAX_Z3_FRACTION * hrr).toInt()
        var z4 = Math.round(hrRest + HR_MAX_Z4_FRACTION * hrr).toInt()

        if (z2 <= z1) z2 = z1 + 1
        if (z3 <= z2) z3 = z2 + 1
        if (z4 <= z3) z4 = z3 + 1

        require(z4 < hrMax) { "Zone 4 cutoff ($z4 bpm) must be strictly less than HRmax ($hrMax bpm)" }

        return HeartRateZoneThresholds(z1Max = z1, z2Max = z2, z3Max = z3, z4Max = z4)
    }

    /**
     * Calculates 5 heart rate zone cutoffs anchored to physiological thresholds HRVT1 and HRVT2 (REQ-PER-037.7).
     */
    fun calculateThresholdAnchoredHeartRateZones(
        hrvt1: Int,
        hrvt2: Int,
        hrMax: Int? = null,
        hrRest: Int? = null
    ): HeartRateZoneThresholds {
        validateThresholdInputs(hrvt1, hrvt2, hrMax)

        var z2 = hrvt1
        var z4 = hrvt2
        var z3 = Math.round((hrvt1 + hrvt2) / 2.0).toInt()

        var z1 = if (hrRest != null && hrRest in MIN_HR_REST..MAX_HR_REST && hrRest < hrvt1) {
            Math.round(hrRest + THRESHOLD_Z1_HRR_FRACTION * (hrvt1 - hrRest)).toInt()
        } else {
            Math.round(THRESHOLD_Z1_FALLBACK_FRACTION * hrvt1).toInt()
        }

        if (z1 >= z2) z1 = z2 - 1
        if (z3 <= z2) z3 = z2 + 1
        if (z3 >= z4) z3 = z4 - 1
        if (z4 <= z3) z4 = z3 + 1

        require(isStrictlyAscending(z1, z2, z3, z4)) {
            "Unable to form strictly ascending threshold-anchored zones for HRVT1=$hrvt1, HRVT2=$hrvt2"
        }
        if (hrMax != null) {
            require(z4 < hrMax) { "Zone 4 cutoff ($z4 bpm) must be strictly less than HRmax ($hrMax bpm)" }
        }

        return HeartRateZoneThresholds(z1Max = z1, z2Max = z2, z3Max = z3, z4Max = z4)
    }

    private fun validateThresholdInputs(hrvt1: Int, hrvt2: Int, hrMax: Int?) {
        require(hrvt1 in MIN_LT1_HR..MAX_LT1_HR) {
            "HRVT1 ($hrvt1 bpm) must be in [$MIN_LT1_HR, $MAX_LT1_HR]"
        }
        require(hrvt2 in MIN_LTHR..MAX_LTHR) {
            "HRVT2 ($hrvt2 bpm) must be in [$MIN_LTHR, $MAX_LTHR]"
        }
        require(hrvt2 - hrvt1 >= 2) {
            "HRVT2 ($hrvt2 bpm) must be strictly greater than HRVT1 ($hrvt1 bpm) by at least 2 bpm"
        }
        if (hrMax != null) {
            require(hrMax in MIN_HR_MAX..MAX_HR_MAX) {
                "HRmax ($hrMax bpm) must be in [$MIN_HR_MAX, $MAX_HR_MAX]"
            }
            require(hrMax > hrvt2) {
                "HRmax ($hrMax bpm) must be strictly greater than HRVT2 ($hrvt2 bpm)"
            }
        }
    }

    /**
     * Calculates 5 heart rate zone cutoffs anchored to Lactate Threshold Heart Rate (LTHR / LT2)
     * using standard Friel/Coggan percentages (`REQ-SET-136.3`).
     */
    fun calculateLthrAnchoredHeartRateZones(
        lthr: Int,
        hrMax: Int? = null,
        hrRest: Int? = null
    ): HeartRateZoneThresholds {
        validateLthrInputs(lthr, hrMax, hrRest)

        var z1 = Math.round(LTHR_Z1_FRACTION * lthr).toInt()
        if (hrRest != null && z1 <= hrRest) {
            z1 = hrRest + 1
        }
        var z2 = Math.round(LTHR_Z2_FRACTION * lthr).toInt()
        var z3 = Math.round(LTHR_Z3_FRACTION * lthr).toInt()
        val z4 = lthr

        if (z2 <= z1) z2 = z1 + 1
        if (z3 <= z2) z3 = z2 + 1
        if (z3 >= z4) z3 = z4 - 1
        if (z2 >= z3) z2 = z3 - 1
        if (z1 >= z2) z1 = z2 - 1

        require(isStrictlyAscending(z1, z2, z3, z4)) {
            "Unable to form monotonic LTHR zones for LTHR=$lthr"
        }

        return HeartRateZoneThresholds(z1Max = z1, z2Max = z2, z3Max = z3, z4Max = z4)
    }

    private fun validateLthrInputs(lthr: Int, hrMax: Int?, hrRest: Int?) {
        require(lthr in MIN_LTHR..MAX_LTHR) {
            "LTHR ($lthr bpm) must be in [$MIN_LTHR, $MAX_LTHR]"
        }
        if (hrMax != null) {
            require(hrMax in MIN_HR_MAX..MAX_HR_MAX) {
                "HRmax ($hrMax bpm) must be in [$MIN_HR_MAX, $MAX_HR_MAX]"
            }
            require(hrMax > lthr) {
                "HRmax ($hrMax bpm) must be strictly greater than LTHR ($lthr bpm)"
            }
        }
        if (hrRest != null) {
            require(hrRest in MIN_HR_REST..MAX_HR_REST) {
                "HRrest ($hrRest bpm) must be in [$MIN_HR_REST, $MAX_HR_REST]"
            }
            require(hrRest < lthr) {
                "HRrest ($hrRest bpm) must be strictly less than LTHR ($lthr bpm)"
            }
        }
    }

    private fun isStrictlyAscending(z1: Int, z2: Int, z3: Int, z4: Int): Boolean =
        z1 > 0 && z1 < z2 && z2 < z3 && z3 < z4
}
