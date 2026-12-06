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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import androidx.annotation.StringRes
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sport-specific distance category presets surfaced in the Official Race Result editors
 * (`REQ-WKO-040.2`, `REQ-REV-026.1`, `REQ-REV-027.2`, `ATT-9026`, `ATT-10031`, `ATT-10032`).
 *
 * Each standard preset carries its exact canonical official distance in meters (plus standard leg
 * distances for Triathlon presets) so metric/imperial display rounding never corrupts persisted
 * SI meters in `RaceResults`.
 */
enum class RaceDistancePreset(
    val categoryKey: String,
    val officialDistanceM: Double?,
    @param:StringRes val labelRes: Int,
    val swimDistanceM: Double? = null,
    val bikeDistanceM: Double? = null,
    val runDistanceM: Double? = null
) {
    PRESET_5K(
        categoryKey = RaceDistanceCategory.CAT_5K,
        officialDistanceM = RaceDistanceCategory.DIST_5K_M,
        labelRes = R.string.race_result_preset_5k
    ),
    PRESET_10K(
        categoryKey = RaceDistanceCategory.CAT_10K,
        officialDistanceM = RaceDistanceCategory.DIST_10K_M,
        labelRes = R.string.race_result_preset_10k
    ),
    PRESET_HALF_MARATHON(
        categoryKey = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = RaceDistanceCategory.DIST_HALF_MARATHON_M,
        labelRes = R.string.race_result_preset_half_marathon
    ),
    PRESET_MARATHON(
        categoryKey = RaceDistanceCategory.CAT_MARATHON,
        officialDistanceM = RaceDistanceCategory.DIST_MARATHON_M,
        labelRes = R.string.race_result_preset_marathon
    ),
    PRESET_40K_TT(
        categoryKey = RaceDistanceCategory.CAT_40K_TT,
        officialDistanceM = RaceDistanceCategory.DIST_40K_M,
        labelRes = R.string.race_result_preset_40k_tt
    ),
    PRESET_100K(
        categoryKey = RaceDistanceCategory.CAT_100K,
        officialDistanceM = RaceDistanceCategory.DIST_100K_M,
        labelRes = R.string.race_result_preset_100k
    ),
    PRESET_150K(
        categoryKey = RaceDistanceCategory.CAT_150K,
        officialDistanceM = RaceDistanceCategory.DIST_150K_M,
        labelRes = R.string.race_result_preset_150k
    ),
    PRESET_200K(
        categoryKey = RaceDistanceCategory.CAT_200K,
        officialDistanceM = RaceDistanceCategory.DIST_200K_M,
        labelRes = R.string.race_result_preset_200k
    ),
    PRESET_TRI_SPRINT(
        categoryKey = RaceDistanceCategory.CAT_TRI_SPRINT,
        officialDistanceM = RaceDistanceCategory.DIST_TRI_SPRINT_TOTAL_M,
        labelRes = R.string.race_result_preset_tri_sprint,
        swimDistanceM = RaceDistanceCategory.DIST_TRI_SPRINT_SWIM_M,
        bikeDistanceM = RaceDistanceCategory.DIST_TRI_SPRINT_BIKE_M,
        runDistanceM = RaceDistanceCategory.DIST_TRI_SPRINT_RUN_M
    ),
    PRESET_TRI_OLYMPIC(
        categoryKey = RaceDistanceCategory.CAT_TRI_OLYMPIC,
        officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
        labelRes = R.string.race_result_preset_tri_olympic,
        swimDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_SWIM_M,
        bikeDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_BIKE_M,
        runDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_RUN_M
    ),
    PRESET_TRI_MIDDLE_70_3(
        categoryKey = RaceDistanceCategory.CAT_TRI_MIDDLE_70_3,
        officialDistanceM = RaceDistanceCategory.DIST_TRI_MIDDLE_TOTAL_M,
        labelRes = R.string.race_result_preset_tri_middle,
        swimDistanceM = RaceDistanceCategory.DIST_TRI_MIDDLE_SWIM_M,
        bikeDistanceM = RaceDistanceCategory.DIST_TRI_MIDDLE_BIKE_M,
        runDistanceM = RaceDistanceCategory.DIST_TRI_MIDDLE_RUN_M
    ),
    PRESET_TRI_FULL(
        categoryKey = RaceDistanceCategory.CAT_TRI_FULL,
        officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
        labelRes = R.string.race_result_preset_tri_full,
        swimDistanceM = RaceDistanceCategory.DIST_TRI_FULL_SWIM_M,
        bikeDistanceM = RaceDistanceCategory.DIST_TRI_FULL_BIKE_M,
        runDistanceM = RaceDistanceCategory.DIST_TRI_FULL_RUN_M
    ),
    PRESET_CUSTOM(
        categoryKey = RaceDistanceCategory.CAT_CUSTOM,
        officialDistanceM = null,
        labelRes = R.string.race_result_preset_custom
    );

    val isTriathlonPreset: Boolean get() = swimDistanceM != null

    fun isSupportedFor(sportType: RaceSportType): Boolean = this in presetsForSport(sportType)

    fun isSupportedFor(sportType: BSportType): Boolean =
        isSupportedFor(RaceSportType.fromBSportType(sportType))

    companion object {
        val RUN_PRESETS: List<RaceDistancePreset> = listOf(
            PRESET_5K,
            PRESET_10K,
            PRESET_HALF_MARATHON,
            PRESET_MARATHON,
            PRESET_CUSTOM
        )

        val BIKE_PRESETS: List<RaceDistancePreset> = listOf(
            PRESET_40K_TT,
            PRESET_100K,
            PRESET_150K,
            PRESET_200K,
            PRESET_CUSTOM
        )

        val TRIATHLON_PRESETS: List<RaceDistancePreset> = listOf(
            PRESET_TRI_SPRINT,
            PRESET_TRI_OLYMPIC,
            PRESET_TRI_MIDDLE_70_3,
            PRESET_TRI_FULL,
            PRESET_CUSTOM
        )

        val OTHER_PRESETS: List<RaceDistancePreset> = listOf(
            PRESET_5K,
            PRESET_10K,
            PRESET_CUSTOM
        )

        val STANDARD_PRESETS: List<RaceDistancePreset> = entries.filter { it.officialDistanceM != null }

        fun presetsForSport(sportType: RaceSportType): List<RaceDistancePreset> = when (sportType) {
            RaceSportType.RUN -> RUN_PRESETS
            RaceSportType.BIKE -> BIKE_PRESETS
            RaceSportType.TRIATHLON -> TRIATHLON_PRESETS
            RaceSportType.OTHER -> OTHER_PRESETS
        }

        fun presetsForSport(sportType: BSportType): List<RaceDistancePreset> =
            presetsForSport(RaceSportType.fromBSportType(sportType))

        fun fromCategoryKey(key: String?): RaceDistancePreset? {
            if (key.isNullOrBlank()) return null
            val normalized = key.trim().uppercase(Locale.US).replace(' ', '_')
            return entries.firstOrNull { it.categoryKey.equals(normalized, ignoreCase = true) }
        }
    }
}

/**
 * Pure formatting, parsing, and validation helpers for Official Race Results (`REQ-WKO-040`, `ATT-9026`).
 */
object RaceResultFormatting {
    const val METERS_PER_KM: Double = 1_000.0
    const val METERS_PER_MILE: Double = 1_609.344
    const val METERS_PER_YARD: Double = 0.9144
    private val RACE_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun distanceUnitLabel(units: MyUnits): String =
        if (units == MyUnits.IMPERIAL) "mi" else "km"

    fun swimDistanceUnitLabel(units: MyUnits): String =
        if (units == MyUnits.IMPERIAL) "yd" else "m"

    fun formatRaceDate(workout: WorkoutData): String =
        workout.localDateTime.format(RACE_DATE_FORMATTER)

    /**
     * Formats an official finish time in milliseconds as `MM:SS` (`< 1h`) or `H:MM:SS` (`>= 1h`),
     * appending `.d` or `.dd` only when sub-second precision is non-zero.
     */
    fun formatOfficialTime(timeMs: Long): String {
        if (timeMs <= 0L) return ""
        val totalCentis = (timeMs + 5L) / 10L
        val totalSeconds = totalCentis / 100L
        val centis = (totalCentis % 100L).toInt()

        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        val base = if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }

        return when {
            centis == 0 -> base
            centis % 10 == 0 -> "$base.${centis / 10}"
            else -> String.format(Locale.US, "%s.%02d", base, centis)
        }
    }

    /**
     * Parses `MM:SS`, `HH:MM:SS`, `MM:SS.d`, `MM:SS.dd`, `HH:MM:SS.d`, or `HH:MM:SS.dd` into
     * positive milliseconds, or returns `null` when malformed or zero.
     */
    fun parseOfficialTimeMs(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val parts = trimmed.split(":")
        if (parts.size != 2 && parts.size != 3) return null

        val secRaw = parts.last().replace(',', '.')
        val secPieces = secRaw.split(".")
        if (secPieces.size > 2) return null

        val secondsPart = secPieces[0]
        if (secondsPart.isEmpty() || !secondsPart.all { it.isDigit() }) return null
        val seconds = secondsPart.toLongOrNull() ?: return null
        if (seconds !in 0L..59L) return null

        val fractionalMs = if (secPieces.size == 2) {
            val frac = secPieces[1]
            if (frac.isEmpty() || frac.length > 2 || !frac.all { it.isDigit() }) return null
            val fracVal = frac.toLongOrNull() ?: return null
            if (frac.length == 1) fracVal * 100L else fracVal * 10L
        } else {
            0L
        }

        val hours: Long
        val minutes: Long
        if (parts.size == 2) {
            hours = 0L
            val minPart = parts[0]
            if (minPart.isEmpty() || !minPart.all { it.isDigit() }) return null
            minutes = minPart.toLongOrNull() ?: return null
            if (minutes < 0L) return null
        } else {
            val hourPart = parts[0]
            val minPart = parts[1]
            if (hourPart.isEmpty() || !hourPart.all { it.isDigit() }) return null
            if (minPart.isEmpty() || !minPart.all { it.isDigit() }) return null
            hours = hourPart.toLongOrNull() ?: return null
            minutes = minPart.toLongOrNull() ?: return null
            if (hours < 0L || minutes !in 0L..59L) return null
        }

        val totalMs = ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + fractionalMs
        return totalMs.takeIf { it > 0L }
    }

    /**
     * Converts official meters to a clean human-editable decimal string in `km` or `mi`.
     */
    fun formatDistanceForInput(distanceM: Double, units: MyUnits): String {
        if (!distanceM.isFinite() || distanceM <= 0.0) return ""
        val divisor = if (units == MyUnits.IMPERIAL) METERS_PER_MILE else METERS_PER_KM
        val converted = distanceM / divisor
        val formatted = String.format(Locale.US, "%.3f", converted)
        return formatted.trimEnd('0').trimEnd('.')
    }

    /**
     * Parses a user-entered distance string (accepting `.` or `,` decimal separators) into meters.
     */
    fun parseDistanceInputToMeters(input: String, units: MyUnits): Double? {
        val normalized = input.trim().replace(',', '.')
        if (normalized.isEmpty()) return null
        val value = normalized.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        val multiplier = if (units == MyUnits.IMPERIAL) METERS_PER_MILE else METERS_PER_KM
        return value * multiplier
    }

    private const val SWIM_INT_ROUNDING_TOLERANCE = 0.05

    /**
     * Converts swim meters to a clean human-editable value in `m` (Metric) or `yd` (Imperial).
     */
    fun formatSwimDistanceForInput(distanceM: Double, units: MyUnits): String {
        if (!distanceM.isFinite() || distanceM <= 0.0) return ""
        val converted = if (units == MyUnits.IMPERIAL) distanceM / METERS_PER_YARD else distanceM
        val rounded = converted.roundToInt()
        return if (kotlin.math.abs(converted - rounded) < SWIM_INT_ROUNDING_TOLERANCE) {
            rounded.coerceAtLeast(1).toString()
        } else {
            String.format(Locale.US, "%.1f", converted).trimEnd('0').trimEnd('.')
        }
    }

    /**
     * Parses a user-entered swim distance (`m` in Metric, `yd` in Imperial) into SI meters.
     */
    fun parseSwimDistanceInputToMeters(input: String, units: MyUnits): Double? {
        val value = input.trim().replace(',', '.').toDoubleOrNull()
        val multiplier = if (units == MyUnits.IMPERIAL) METERS_PER_YARD else 1.0
        return value?.takeIf { it.isFinite() && it > 0.0 }?.times(multiplier)
    }

    /**
     * Formats the Top-X% placement percentile (`14 / 320` -> `"4.4"`), returning `null` if inputs
     * are incomplete or out of range.
     */
    fun formatTopPercentile(place: Int, totalFinishers: Int): String? {
        if (place < 1 || totalFinishers < 1 || place > totalFinishers) return null
        val pct = ((place.toDouble() / totalFinishers.toDouble()) * 100.0).coerceIn(0.1, 100.0)
        return String.format(Locale.US, "%.1f", pct)
    }

    /**
     * Validates that a non-blank results URL uses `http://` or `https://` with a non-empty host.
     */
    fun isValidResultsUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isWhitespace() }) return false
        val lower = trimmed.lowercase(Locale.US)
        val remainder = when {
            lower.startsWith("https://") -> trimmed.substring(8)
            lower.startsWith("http://") -> trimmed.substring(7)
            else -> return false
        }
        val host = remainder.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotEmpty() && !host.startsWith('.') && !host.endsWith('.')
    }
}

/**
 * Per-field validation errors for the Official Race Result editor (`REQ-WKO-040.2`, `REQ-REV-027.2`).
 */
data class RaceResultValidationErrors(
    @param:StringRes val distanceErrorRes: Int? = null,
    @param:StringRes val officialTimeErrorRes: Int? = null,
    @param:StringRes val placeOverallErrorRes: Int? = null,
    @param:StringRes val totalFinishersErrorRes: Int? = null,
    @param:StringRes val placeAgeGroupErrorRes: Int? = null,
    @param:StringRes val totalAgeGroupFinishersErrorRes: Int? = null,
    @param:StringRes val placeGenderErrorRes: Int? = null,
    @param:StringRes val totalGenderFinishersErrorRes: Int? = null,
    @param:StringRes val resultsUrlErrorRes: Int? = null,
    val triathlonSplitErrors: TriathlonSplitsValidationErrors = TriathlonSplitsValidationErrors()
) {
    val hasErrors: Boolean
        get() = distanceErrorRes != null ||
            officialTimeErrorRes != null ||
            placeOverallErrorRes != null ||
            totalFinishersErrorRes != null ||
            placeAgeGroupErrorRes != null ||
            totalAgeGroupFinishersErrorRes != null ||
            placeGenderErrorRes != null ||
            totalGenderFinishersErrorRes != null ||
            resultsUrlErrorRes != null ||
            triathlonSplitErrors.hasErrors
}

/**
 * Metadata envelope passed to [RaceResultFormState.toRaceResultWithMetadata] (`REQ-REV-026.1`).
 */
data class RaceResultMetadata(
    val id: Long = -1L,
    val workoutId: Long? = null,
    val bSport: String? = null,
    val sportId: Long? = null,
    val raceDate: String? = null,
    val eventName: String? = null,
    val notes: String? = null
)

/**
 * Immutable Compose form state for the expandable Official Race Result editor in `EditWorkoutScreen`
 * and `ManualRaceEntrySheet` (`REQ-WKO-040.1`, `REQ-WKO-040.2`, `REQ-REV-027.2`).
 */
data class RaceResultFormState(
    val persistedResultId: Long = -1L,
    val hasPersistedResult: Boolean = false,
    val pendingDelete: Boolean = false,
    val raceSportOverride: RaceSportType? = null,
    val distancePreset: RaceDistancePreset? = null,
    val officialDistanceText: String = "",
    val officialTimeText: String = "",
    val placeOverallText: String = "",
    val totalFinishersText: String = "",
    val ageGroupText: String = "",
    val placeAgeGroupText: String = "",
    val totalAgeGroupFinishersText: String = "",
    val placeGenderText: String = "",
    val totalGenderFinishersText: String = "",
    val bibNumberText: String = "",
    val resultsUrlText: String = "",
    val persistedNotes: String? = null,
    val triathlonSplits: TriathlonSplitsFormState = TriathlonSplitsFormState()
) {
    fun resolveEffectiveSport(fallbackBSport: BSportType): RaceSportType =
        raceSportOverride ?: RaceSportType.fromBSportType(fallbackBSport)

    fun hasAnyInput(): Boolean =
        raceSportOverride == RaceSportType.TRIATHLON ||
            distancePreset != null ||
            !persistedNotes.isNullOrBlank() ||
            triathlonSplits.hasAnyInput() ||
            listOf(
                officialDistanceText,
                officialTimeText,
                placeOverallText,
                totalFinishersText,
                ageGroupText,
                placeAgeGroupText,
                totalAgeGroupFinishersText,
                placeGenderText,
                totalGenderFinishersText,
                bibNumberText,
                resultsUrlText
            ).any { it.isNotBlank() }

    fun validate(
        units: MyUnits,
        effectiveSport: RaceSportType? = raceSportOverride
    ): RaceResultValidationErrors {
        val distanceErr = if (distancePreset?.officialDistanceM == null && officialDistanceText.isNotBlank()) {
            if (RaceResultFormatting.parseDistanceInputToMeters(officialDistanceText, units) == null) {
                R.string.race_result_error_invalid_distance
            } else {
                null
            }
        } else {
            null
        }

        val timeErr = if (officialTimeText.isNotBlank() && RaceResultFormatting.parseOfficialTimeMs(officialTimeText) == null) {
            R.string.race_result_error_invalid_time
        } else {
            null
        }

        val (placeOverallErr, totalFinishersErr) = validatePlacementPair(placeOverallText, totalFinishersText)
        val (placeAgErr, totalAgErr) = validatePlacementPair(placeAgeGroupText, totalAgeGroupFinishersText)
        val (placeGenderErr, totalGenderErr) = validatePlacementPair(placeGenderText, totalGenderFinishersText)

        val urlErr = if (resultsUrlText.isNotBlank() && !RaceResultFormatting.isValidResultsUrl(resultsUrlText)) {
            R.string.race_result_error_invalid_url
        } else {
            null
        }

        val splitErrors = if (effectiveSport == RaceSportType.TRIATHLON) {
            triathlonSplits.validate(units)
        } else {
            TriathlonSplitsValidationErrors()
        }

        return RaceResultValidationErrors(
            distanceErrorRes = distanceErr,
            officialTimeErrorRes = timeErr,
            placeOverallErrorRes = placeOverallErr,
            totalFinishersErrorRes = totalFinishersErr,
            placeAgeGroupErrorRes = placeAgErr,
            totalAgeGroupFinishersErrorRes = totalAgErr,
            placeGenderErrorRes = placeGenderErr,
            totalGenderFinishersErrorRes = totalGenderErr,
            resultsUrlErrorRes = urlErr,
            triathlonSplitErrors = splitErrors
        )
    }

    /**
     * Converts a valid, non-empty form state into a [RaceResult] bound to [workout], or returns
     * `null` if the form has no user input or fails validation.
     */
    fun toRaceResult(workout: WorkoutData, units: MyUnits): RaceResult? {
        if (!hasAnyInput()) return null
        val effectiveSport = resolveEffectiveSport(workout.bSportType)
        return toRaceResultWithMetadata(
            metadata = RaceResultMetadata(
                id = persistedResultId,
                workoutId = workout.id,
                bSport = effectiveSport.storageKey,
                sportId = workout.sportId,
                raceDate = RaceResultFormatting.formatRaceDate(workout),
                eventName = workout.workoutName.trim().takeIf { it.isNotEmpty() },
                notes = persistedNotes
            ),
            units = units,
            effectiveSport = effectiveSport
        )
    }

    /**
     * Builds a validated [RaceResult] for standalone historical race entry or same-day workout
     * linking (`REQ-REV-026.1`, `REQ-REV-027.2`), reusing identical distance, time, placement,
     * split, and URL parsing/validation as [EditWorkoutScreen]. Returns `null` if validation fails.
     */
    fun toRaceResultWithMetadata(
        metadata: RaceResultMetadata,
        units: MyUnits,
        effectiveSport: RaceSportType = RaceSportType.fromStorageKey(metadata.bSport)
    ): RaceResult? {
        if (validate(units, effectiveSport).hasErrors) return null

        val resolvedDistanceM: Double? = distancePreset?.officialDistanceM
            ?: RaceResultFormatting.parseDistanceInputToMeters(officialDistanceText, units)

        val resolvedCategory: String? = when {
            distancePreset != null -> distancePreset.categoryKey
            resolvedDistanceM != null -> RaceDistanceCategory.CAT_CUSTOM
            else -> null
        }

        val persistedSplits = if (effectiveSport == RaceSportType.TRIATHLON) {
            triathlonSplits.toTriathlonSplits(units, distancePreset)
        } else {
            null
        }

        return RaceResult(
            id = metadata.id,
            workoutId = metadata.workoutId,
            bSport = metadata.bSport,
            sportId = metadata.sportId,
            raceDate = metadata.raceDate,
            eventName = metadata.eventName?.trim()?.takeIf { it.isNotEmpty() },
            distanceCategory = resolvedCategory,
            officialDistanceM = resolvedDistanceM,
            officialTimeMs = RaceResultFormatting.parseOfficialTimeMs(officialTimeText),
            placeOverall = parsePositiveInt(placeOverallText),
            totalFinishers = parsePositiveInt(totalFinishersText),
            ageGroup = ageGroupText.trim().takeIf { it.isNotEmpty() },
            placeAgeGroup = parsePositiveInt(placeAgeGroupText),
            totalAgeGroupFinishers = parsePositiveInt(totalAgeGroupFinishersText),
            placeGender = parsePositiveInt(placeGenderText),
            totalGenderFinishers = parsePositiveInt(totalGenderFinishersText),
            bibNumber = bibNumberText.trim().takeIf { it.isNotEmpty() },
            resultsUrl = resultsUrlText.trim().takeIf { it.isNotEmpty() },
            notes = metadata.notes?.trim()?.takeIf { it.isNotEmpty() },
            triathlonSplits = persistedSplits
        )
    }

    fun selectRaceSport(sport: RaceSportType, units: MyUnits): RaceResultFormState =
        copy(
            pendingDelete = false,
            raceSportOverride = sport
        ).reconcilePresetForSport(sport, units)

    fun selectPreset(preset: RaceDistancePreset, units: MyUnits): RaceResultFormState {
        val nextDistanceText = if (preset.officialDistanceM != null) {
            RaceResultFormatting.formatDistanceForInput(preset.officialDistanceM, units)
        } else {
            officialDistanceText
        }
        return copy(
            pendingDelete = false,
            distancePreset = preset,
            officialDistanceText = nextDistanceText,
            triathlonSplits = triathlonSplits.applyTriathlonPresetDistances(preset, units)
        )
    }

    fun updateCustomDistanceText(newValue: String): RaceResultFormState = copy(
        pendingDelete = false,
        distancePreset = if (newValue.isBlank()) null else RaceDistancePreset.PRESET_CUSTOM,
        officialDistanceText = newValue
    )

    fun updateTriathlonSplits(updated: TriathlonSplitsFormState): RaceResultFormState = copy(
        pendingDelete = false,
        triathlonSplits = updated
    )

    /** Populates [officialTimeText] from the sum of valid Swim/T1/Bike/T2/Run split times. */
    fun applySummedSplitTimesToOfficialTime(): RaceResultFormState {
        val sumMs = triathlonSplits.sumValidSplitTimesMs() ?: return this
        return copy(
            pendingDelete = false,
            officialTimeText = RaceResultFormatting.formatOfficialTime(sumMs)
        )
    }

    /**
     * Reconciles [distancePreset] against the active [sportType] (`REQ-WKO-040.2`, `REQ-REV-026.1`,
     * `REQ-REV-027.2`). Compatible presets remain untouched; incompatible standard presets reset
     * to [RaceDistancePreset.PRESET_CUSTOM].
     */
    fun reconcilePresetForSport(
        sportType: RaceSportType,
        units: MyUnits,
        preserveDistanceAsCustom: Boolean = false
    ): RaceResultFormState {
        val current = distancePreset
        return if (current == null || current.isSupportedFor(sportType)) {
            this
        } else {
            val autoFilledText = current.officialDistanceM?.let {
                RaceResultFormatting.formatDistanceForInput(it, units)
            }
            val shouldClearDistanceText = !preserveDistanceAsCustom &&
                (officialDistanceText.isBlank() || officialDistanceText == autoFilledText)
            copy(
                distancePreset = RaceDistancePreset.PRESET_CUSTOM,
                officialDistanceText = if (shouldClearDistanceText) "" else officialDistanceText
            )
        }
    }

    fun reconcilePresetForSport(
        sportType: BSportType,
        units: MyUnits,
        preserveDistanceAsCustom: Boolean = false
    ): RaceResultFormState = reconcilePresetForSport(
        sportType = RaceSportType.fromBSportType(sportType),
        units = units,
        preserveDistanceAsCustom = preserveDistanceAsCustom
    )

    fun applyTrackedValues(workout: WorkoutData, units: MyUnits): RaceResultFormState {
        val trackedSeconds = workout.totalTimeSec.takeIf { it > 0L } ?: workout.activeTimeSec
        val nextTimeText = if (trackedSeconds > 0L) {
            RaceResultFormatting.formatOfficialTime(trackedSeconds * 1000L)
        } else {
            officialTimeText
        }
        val hasTrackedDistance = workout.totalDistance.isFinite() && workout.totalDistance > 0.0
        val nextDistanceText = if (hasTrackedDistance) {
            RaceResultFormatting.formatDistanceForInput(workout.totalDistance, units)
        } else {
            officialDistanceText
        }
        val nextPreset = if (hasTrackedDistance) RaceDistancePreset.PRESET_CUSTOM else distancePreset
        return copy(
            pendingDelete = false,
            distancePreset = nextPreset,
            officialDistanceText = nextDistanceText,
            officialTimeText = nextTimeText
        )
    }

    fun clearAll(): RaceResultFormState = RaceResultFormState(
        persistedResultId = persistedResultId,
        hasPersistedResult = hasPersistedResult,
        pendingDelete = hasPersistedResult
    )

    companion object {
        fun fromRaceResult(result: RaceResult, units: MyUnits): RaceResultFormState {
            val preset = RaceDistancePreset.fromCategoryKey(result.distanceCategory)
                ?: if (result.officialDistanceM != null && result.officialDistanceM > 0.0) {
                    RaceDistancePreset.PRESET_CUSTOM
                } else {
                    null
                }
            val effectiveDistanceM = result.officialDistanceM ?: preset?.officialDistanceM
            val persistedTriathlonOverride = if (result.isTriathlon() || result.hasAnyTriathlonSplit()) {
                RaceSportType.TRIATHLON
            } else {
                null
            }
            return RaceResultFormState(
                persistedResultId = result.id,
                hasPersistedResult = true,
                pendingDelete = false,
                raceSportOverride = persistedTriathlonOverride,
                distancePreset = preset,
                officialDistanceText = effectiveDistanceM?.let {
                    RaceResultFormatting.formatDistanceForInput(it, units)
                } ?: "",
                officialTimeText = result.officialTimeMs?.let {
                    RaceResultFormatting.formatOfficialTime(it)
                } ?: "",
                placeOverallText = result.placeOverall?.toString() ?: "",
                totalFinishersText = result.totalFinishers?.toString() ?: "",
                ageGroupText = result.ageGroup ?: "",
                placeAgeGroupText = result.placeAgeGroup?.toString() ?: "",
                totalAgeGroupFinishersText = result.totalAgeGroupFinishers?.toString() ?: "",
                placeGenderText = result.placeGender?.toString() ?: "",
                totalGenderFinishersText = result.totalGenderFinishers?.toString() ?: "",
                bibNumberText = result.bibNumber ?: "",
                resultsUrlText = result.resultsUrl ?: "",
                persistedNotes = result.notes?.trim()?.takeIf { it.isNotEmpty() },
                triathlonSplits = TriathlonSplitsFormState.fromTriathlonSplits(result.triathlonSplits, units)
            )
        }

        private fun parsePositiveInt(input: String): Int? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val parsed = trimmed.toIntOrNull() ?: return null
            return parsed.takeIf { it >= 1 }
        }

        private fun validatePlacementPair(placeText: String, totalText: String): Pair<Int?, Int?> {
            val placeTrimmed = placeText.trim()
            val totalTrimmed = totalText.trim()

            val parsedPlace = if (placeTrimmed.isNotEmpty()) parsePositiveInt(placeTrimmed) else null
            val parsedTotal = if (totalTrimmed.isNotEmpty()) parsePositiveInt(totalTrimmed) else null

            var placeErr = if (placeTrimmed.isNotEmpty() && parsedPlace == null) {
                R.string.race_result_error_invalid_number
            } else {
                null
            }
            val totalErr = if (totalTrimmed.isNotEmpty() && parsedTotal == null) {
                R.string.race_result_error_invalid_number
            } else {
                null
            }

            if (placeErr == null && totalErr == null && parsedPlace != null && parsedTotal != null && parsedPlace > parsedTotal) {
                placeErr = R.string.race_result_error_place_exceeds_total
            }
            return placeErr to totalErr
        }
    }
}
