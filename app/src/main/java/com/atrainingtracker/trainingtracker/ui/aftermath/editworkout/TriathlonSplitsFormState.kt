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

@file:Suppress("MatchingDeclarationName")

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits

/**
 * Per-field validation errors for Triathlon leg & transition splits (`REQ-REV-027.2`, `ATT-10032`).
 */
@Immutable
data class TriathlonSplitsValidationErrors(
    @param:StringRes val swimTimeErrorRes: Int? = null,
    @param:StringRes val swimDistanceErrorRes: Int? = null,
    @param:StringRes val t1TimeErrorRes: Int? = null,
    @param:StringRes val bikeTimeErrorRes: Int? = null,
    @param:StringRes val bikeDistanceErrorRes: Int? = null,
    @param:StringRes val t2TimeErrorRes: Int? = null,
    @param:StringRes val runTimeErrorRes: Int? = null,
    @param:StringRes val runDistanceErrorRes: Int? = null
) {
    val hasErrors: Boolean
        get() = swimTimeErrorRes != null ||
            swimDistanceErrorRes != null ||
            t1TimeErrorRes != null ||
            bikeTimeErrorRes != null ||
            bikeDistanceErrorRes != null ||
            t2TimeErrorRes != null ||
            runTimeErrorRes != null ||
            runDistanceErrorRes != null
}

/**
 * Editable Compose form state for optional Triathlon Swim/T1/Bike/T2/Run splits (`REQ-REV-027.2`).
 */
@Immutable
data class TriathlonSplitsFormState(
    val swimTimeText: String = "",
    val swimDistanceText: String = "",
    val t1TimeText: String = "",
    val bikeTimeText: String = "",
    val bikeDistanceText: String = "",
    val t2TimeText: String = "",
    val runTimeText: String = "",
    val runDistanceText: String = ""
) {
    fun hasAnyInput(): Boolean =
        swimTimeText.isNotBlank() ||
            swimDistanceText.isNotBlank() ||
            t1TimeText.isNotBlank() ||
            bikeTimeText.isNotBlank() ||
            bikeDistanceText.isNotBlank() ||
            t2TimeText.isNotBlank() ||
            runTimeText.isNotBlank() ||
            runDistanceText.isNotBlank()

    fun populatedFieldCount(): Int = listOf(
        swimTimeText,
        t1TimeText,
        bikeTimeText,
        t2TimeText,
        runTimeText
    ).count { it.isNotBlank() }

    /**
     * Returns the sum in ms of all populated split times when `>= 1` time is entered and all
     * entered split times parse cleanly; returns `null` otherwise.
     */
    fun sumValidSplitTimesMs(): Long? {
        val rawTexts = listOf(swimTimeText, t1TimeText, bikeTimeText, t2TimeText, runTimeText)
            .filter { it.isNotBlank() }
        val parsed = rawTexts.map { RaceResultFormatting.parseOfficialTimeMs(it) }
        val validSum = if (rawTexts.isNotEmpty() && parsed.all { it != null }) {
            parsed.sumOf { it ?: 0L }
        } else {
            0L
        }
        return validSum.takeIf { it > 0L }
    }

    fun validate(units: MyUnits): TriathlonSplitsValidationErrors = TriathlonSplitsValidationErrors(
        swimTimeErrorRes = validateOptionalTime(swimTimeText),
        swimDistanceErrorRes = validateOptionalSwimDistance(swimDistanceText, units),
        t1TimeErrorRes = validateOptionalTime(t1TimeText),
        bikeTimeErrorRes = validateOptionalTime(bikeTimeText),
        bikeDistanceErrorRes = validateOptionalRoadDistance(bikeDistanceText, units),
        t2TimeErrorRes = validateOptionalTime(t2TimeText),
        runTimeErrorRes = validateOptionalTime(runTimeText),
        runDistanceErrorRes = validateOptionalRoadDistance(runDistanceText, units)
    )

    fun toTriathlonSplits(units: MyUnits, preset: RaceDistancePreset? = null): TriathlonSplits? {
        if (!hasAnyInput()) return null
        val swimDistM = resolveSwimMeters(swimDistanceText, units, preset?.swimDistanceM)
        val bikeDistM = resolveRoadMeters(bikeDistanceText, units, preset?.bikeDistanceM)
        val runDistM = resolveRoadMeters(runDistanceText, units, preset?.runDistanceM)
        return TriathlonSplits(
            swimTimeMs = RaceResultFormatting.parseOfficialTimeMs(swimTimeText),
            swimDistanceM = swimDistM,
            t1TimeMs = RaceResultFormatting.parseOfficialTimeMs(t1TimeText),
            bikeTimeMs = RaceResultFormatting.parseOfficialTimeMs(bikeTimeText),
            bikeDistanceM = bikeDistM,
            t2TimeMs = RaceResultFormatting.parseOfficialTimeMs(t2TimeText),
            runTimeMs = RaceResultFormatting.parseOfficialTimeMs(runTimeText),
            runDistanceM = runDistM
        ).takeIf { it.hasAnySplit() }
    }

    fun applyTriathlonPresetDistances(preset: RaceDistancePreset, units: MyUnits): TriathlonSplitsFormState =
        if (preset.isTriathlonPreset) {
            copy(
                swimDistanceText = preset.swimDistanceM?.let {
                    RaceResultFormatting.formatSwimDistanceForInput(it, units)
                } ?: swimDistanceText,
                bikeDistanceText = preset.bikeDistanceM?.let {
                    RaceResultFormatting.formatDistanceForInput(it, units)
                } ?: bikeDistanceText,
                runDistanceText = preset.runDistanceM?.let {
                    RaceResultFormatting.formatDistanceForInput(it, units)
                } ?: runDistanceText
            )
        } else {
            this
        }

    companion object {
        fun fromTriathlonSplits(splits: TriathlonSplits?, units: MyUnits): TriathlonSplitsFormState =
            if (splits == null) {
                TriathlonSplitsFormState()
            } else {
                TriathlonSplitsFormState(
                    swimTimeText = formatSplitTime(splits.swimTimeMs),
                    swimDistanceText = formatSplitSwimDistance(splits.swimDistanceM, units),
                    t1TimeText = formatSplitTime(splits.t1TimeMs),
                    bikeTimeText = formatSplitTime(splits.bikeTimeMs),
                    bikeDistanceText = formatSplitRoadDistance(splits.bikeDistanceM, units),
                    t2TimeText = formatSplitTime(splits.t2TimeMs),
                    runTimeText = formatSplitTime(splits.runTimeMs),
                    runDistanceText = formatSplitRoadDistance(splits.runDistanceM, units)
                )
            }

        private fun formatSplitTime(ms: Long?): String =
            ms?.let { RaceResultFormatting.formatOfficialTime(it) }.orEmpty()

        private fun formatSplitSwimDistance(meters: Double?, units: MyUnits): String =
            meters?.let { RaceResultFormatting.formatSwimDistanceForInput(it, units) }.orEmpty()

        private fun formatSplitRoadDistance(meters: Double?, units: MyUnits): String =
            meters?.let { RaceResultFormatting.formatDistanceForInput(it, units) }.orEmpty()

        private fun validateOptionalTime(raw: String): Int? =
            if (raw.isNotBlank() && RaceResultFormatting.parseOfficialTimeMs(raw) == null) {
                R.string.race_result_error_invalid_time
            } else {
                null
            }

        private fun validateOptionalSwimDistance(raw: String, units: MyUnits): Int? =
            if (raw.isNotBlank() && RaceResultFormatting.parseSwimDistanceInputToMeters(raw, units) == null) {
                R.string.race_result_error_invalid_distance
            } else {
                null
            }

        private fun validateOptionalRoadDistance(raw: String, units: MyUnits): Int? =
            if (raw.isNotBlank() && RaceResultFormatting.parseDistanceInputToMeters(raw, units) == null) {
                R.string.race_result_error_invalid_distance
            } else {
                null
            }

        private fun resolveSwimMeters(raw: String, units: MyUnits, presetMeters: Double?): Double? = when {
            raw.isBlank() -> null
            presetMeters != null &&
                raw.trim() == RaceResultFormatting.formatSwimDistanceForInput(presetMeters, units) -> presetMeters
            else -> RaceResultFormatting.parseSwimDistanceInputToMeters(raw, units)
        }

        private fun resolveRoadMeters(raw: String, units: MyUnits, presetMeters: Double?): Double? = when {
            raw.isBlank() -> null
            presetMeters != null &&
                raw.trim() == RaceResultFormatting.formatDistanceForInput(presetMeters, units) -> presetMeters
            else -> RaceResultFormatting.parseDistanceInputToMeters(raw, units)
        }
    }
}
