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

package com.atrainingtracker.trainingtracker.settings

/**
 * Immutable in-memory snapshot of all zone thresholds, baselines, and display options.
 * Eagerly cached for instant O(1) non-blocking access (REQ-SET-079).
 */
data class SettingsSnapshot(
    val hrRunZoneMax: List<Int>,
    val hrBikeZoneMax: List<Int>,
    val pwrBikeZoneMax: List<Int>,
    val ftp: Int?,
    val athleteWeightKg: Float,
    val cpWatts: Int?,
    val wPrimeKj: Float?,
    val hrRunDisplayOptions: ZoneDisplayOptions,
    val hrBikeDisplayOptions: ZoneDisplayOptions,
    val pwrBikeDisplayOptions: ZoneDisplayOptions,
    val hrvDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions(),
    val wPrimeDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions(),
    val isRadarV1OnlyOverrideEnabled: Boolean = false,
    val hrRest: Int? = null,
    val hrMax: Int? = null,
    val hrMaxRun: Int? = null,
    val hrMaxBike: Int? = null,
    val lthrRun: Int? = null,
    val lthrBike: Int? = null,
    val lt1HrRun: Int? = null,
    val lt1HrBike: Int? = null,
    val lt1PwrBike: Int? = null,
    val hasShownFirstJubileePrompt: Boolean = false
) {
    companion object {
        val DEFAULT = SettingsSnapshot(
            hrRunZoneMax = SettingsDataStore.DEFAULT_HR_RUN_ZONES,
            hrBikeZoneMax = SettingsDataStore.DEFAULT_HR_BIKE_ZONES,
            pwrBikeZoneMax = SettingsDataStore.DEFAULT_PWR_BIKE_ZONES,
            ftp = null,
            athleteWeightKg = SettingsDataStore.DEFAULT_ATHLETE_WEIGHT_KG,
            cpWatts = null,
            wPrimeKj = null,
            hrRunDisplayOptions = ZoneDisplayOptions(),
            hrBikeDisplayOptions = ZoneDisplayOptions(),
            pwrBikeDisplayOptions = ZoneDisplayOptions(),
            hrvDisplayOptions = ZoneDisplayOptions(),
            wPrimeDisplayOptions = ZoneDisplayOptions(),
            isRadarV1OnlyOverrideEnabled = false
        )
    }
}
