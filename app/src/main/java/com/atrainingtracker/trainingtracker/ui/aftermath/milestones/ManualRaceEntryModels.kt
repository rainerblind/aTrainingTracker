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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultMetadata
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultValidationErrors
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsFormState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val ISO_DATE_PREFIX_LENGTH = 10
private const val STANDALONE_SORT_NOON_HOUR = 12
private val MANUAL_RACE_ISO_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val MANUAL_RACE_DISPLAY_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.US)
private val DEFAULT_TIMESTAMP_NAME_REGEX: Regex =
    Regex("^\\d{4}-\\d{2}-\\d{2}([ _T]\\d{2}[-:]\\d{2}([-:]\\d{2})?)?$")
private val DEFAULT_DATE_PUNCTUATION_REGEX: Regex = Regex("^[\\d\\s._:/\\-()]+$")
private val GENERIC_WORKOUT_NAMES: Set<String> = setOf(
    "workout",
    "training",
    "run",
    "running",
    "bike",
    "cycling",
    "ride",
    "other",
    "laufen",
    "radfahren",
    "andere"
)

/**
 * Validation errors for [ManualRaceFormState], combining required Event Name validation with the
 * reused [RaceResultFormState.validate] rules (`REQ-REV-026.1`, `ATT-9866`).
 */
@Immutable
data class ManualRaceValidationErrors(
    @param:StringRes val eventNameErrorRes: Int? = null,
    val resultErrors: RaceResultValidationErrors = RaceResultValidationErrors()
) {
    val hasErrors: Boolean
        get() = eventNameErrorRes != null || resultErrors.hasErrors
}

/**
 * Immutable Compose form state for adding or editing a standalone historical race entry
 * (`REQ-REV-026.1`, `ATT-9866`).
 */
@Immutable
data class ManualRaceFormState(
    val editingRaceResultId: Long = -1L,
    val eventNameText: String = "",
    val raceDate: LocalDate = LocalDate.now(),
    val sportType: RaceSportType = RaceSportType.RUN,
    val raceResultForm: RaceResultFormState = RaceResultFormState(),
    val notesText: String = ""
) {
    val isEditing: Boolean get() = editingRaceResultId > 0L

    fun validate(units: MyUnits): ManualRaceValidationErrors {
        val nameErr = if (eventNameText.trim().isEmpty()) {
            R.string.race_manual_error_event_name_required
        } else {
            null
        }
        return ManualRaceValidationErrors(
            eventNameErrorRes = nameErr,
            resultErrors = raceResultForm.validate(units, effectiveSport = sportType)
        )
    }

    /**
     * Builds a standalone (`workoutId == null`) [RaceResult] when valid, or `null` when validation fails.
     */
    fun toStandaloneRaceResult(units: MyUnits): RaceResult? {
        if (validate(units).hasErrors) return null
        return raceResultForm.toRaceResultWithMetadata(
            metadata = RaceResultMetadata(
                id = editingRaceResultId,
                workoutId = null,
                bSport = sportType.storageKey,
                sportId = null,
                raceDate = raceDate.format(MANUAL_RACE_ISO_DATE_FORMATTER),
                eventName = eventNameText.trim(),
                notes = notesText.trim().takeIf { it.isNotEmpty() }
            ),
            units = units,
            effectiveSport = sportType
        )
    }

    /**
     * Builds a [RaceResult] linked to an existing same-day [workout] (`REQ-REV-026.2`, `REQ-REV-027.2`).
     *
     * Explicitly preserves [RaceSportType.TRIATHLON] so linking a Triathlon entry to a recorded
     * same-day workout never strips the Triathlon sport category or Swim/T1/Bike/T2/Run splits.
     */
    fun toLinkedRaceResult(workout: WorkoutData, units: MyUnits): RaceResult? {
        if (validate(units).hasErrors) return null
        val resolvedSport = when {
            sportType == RaceSportType.TRIATHLON -> RaceSportType.TRIATHLON
            workout.bSportType != BSportType.UNKNOWN && workout.bSportType != BSportType.CONFLICT ->
                RaceSportType.fromBSportType(workout.bSportType)
            else -> sportType
        }
        return raceResultForm.toRaceResultWithMetadata(
            metadata = RaceResultMetadata(
                id = -1L,
                workoutId = workout.id,
                bSport = resolvedSport.storageKey,
                sportId = workout.sportId.takeIf { it > 0L },
                raceDate = RaceResultFormatting.formatRaceDate(workout),
                eventName = eventNameText.trim(),
                notes = notesText.trim().takeIf { it.isNotEmpty() }
            ),
            units = units,
            effectiveSport = resolvedSport
        )
    }

    fun selectSport(sport: RaceSportType, units: MyUnits): ManualRaceFormState = copy(
        sportType = sport,
        raceResultForm = raceResultForm.reconcilePresetForSport(sport, units)
    )

    fun selectSport(sport: BSportType, units: MyUnits): ManualRaceFormState =
        selectSport(RaceSportType.fromBSportType(sport), units)

    fun selectPreset(preset: RaceDistancePreset, units: MyUnits): ManualRaceFormState =
        copy(raceResultForm = raceResultForm.selectPreset(preset, units))

    fun updateCustomDistanceText(value: String): ManualRaceFormState =
        copy(raceResultForm = raceResultForm.updateCustomDistanceText(value))

    fun updateTriathlonSplits(splits: TriathlonSplitsFormState): ManualRaceFormState =
        copy(raceResultForm = raceResultForm.updateTriathlonSplits(splits))

    fun applySummedSplitsToOfficialTime(): ManualRaceFormState =
        copy(raceResultForm = raceResultForm.applySummedSplitTimesToOfficialTime())

    companion object {
        /** Canonical sport order: specific sports first, `Other` strictly far right (§1.2). */
        val CANONICAL_SPORTS: List<RaceSportType> = RaceSportType.CANONICAL_ORDER

        fun canonicalManualSportType(sport: BSportType): BSportType = when (sport) {
            BSportType.RUN -> BSportType.RUN
            BSportType.BIKE -> BSportType.BIKE
            BSportType.UNKNOWN, BSportType.CONFLICT -> BSportType.UNKNOWN
        }

        fun fromRaceResult(
            result: RaceResult,
            units: MyUnits,
            fallbackDate: LocalDate = LocalDate.now()
        ): ManualRaceFormState {
            val resolvedSport = parseManualRaceSportType(result.bSport)
            return ManualRaceFormState(
                editingRaceResultId = result.id,
                eventNameText = result.eventName.orEmpty(),
                raceDate = parseManualRaceLocalDate(result.raceDate) ?: fallbackDate,
                sportType = resolvedSport,
                raceResultForm = RaceResultFormState.fromRaceResult(result, units)
                    .reconcilePresetForSport(
                        sportType = resolvedSport,
                        units = units,
                        preserveDistanceAsCustom = true
                    ),
                notesText = result.notes.orEmpty()
            )
        }
    }
}

/**
 * Pending same-day overlap reconciliation state presented in [SameDayWorkoutOverlapSheet]
 * (`REQ-REV-026.2`, `ATT-9866`).
 */
@Immutable
data class PendingSameDayRaceLink(
    val draft: ManualRaceFormState,
    val candidates: List<WorkoutData>
)

/**
 * Unified chronological item displayed in **Races & Epics -> Races -> List**, interleaving
 * GPS-tracked Race workouts with standalone historical [RaceResult] entries (`REQ-REV-026.3`).
 */
@Immutable
sealed interface RaceListItem {
    val sortEpochSec: Long
    val stableKey: String

    @Immutable
    data class LinkedWorkout(
        val workout: WorkoutData,
        val raceResult: RaceResult?
    ) : RaceListItem {
        override val sortEpochSec: Long get() = workout.startTimeS
        override val stableKey: String get() = "w_${workout.id}"
    }

    @Immutable
    data class StandaloneRace(
        val raceResult: RaceResult,
        override val sortEpochSec: Long,
        val displayDate: String,
        val sportType: RaceSportType
    ) : RaceListItem {
        override val stableKey: String get() = "sr_${raceResult.id}"
    }
}

/**
 * Parses stored `RaceResults.race_date` strings (`YYYY-MM-DD`, `YYYY-MM-DD HH:MM:SS`, `dd.MM.yyyy`,
 * or epoch seconds) into a [LocalDate], or returns `null` if unparseable.
 */
fun parseManualRaceLocalDate(raw: String?): LocalDate? {
    val trimmed = raw?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
    val prefix = if (trimmed.length >= ISO_DATE_PREFIX_LENGTH) {
        trimmed.substring(0, ISO_DATE_PREFIX_LENGTH)
    } else {
        trimmed
    }
    return runCatching { LocalDate.parse(prefix, MANUAL_RACE_ISO_DATE_FORMATTER) }.getOrNull()
        ?: runCatching { LocalDate.parse(prefix, MANUAL_RACE_DISPLAY_DATE_FORMATTER) }.getOrNull()
        ?: runCatching {
            Instant.ofEpochSecond(trimmed.toLong()).atZone(ZoneOffset.UTC).toLocalDate()
        }.getOrNull()
}

/**
 * Formats a [LocalDate] into the canonical concise race date display (`dd.MM.yyyy`).
 */
fun formatManualRaceDisplayDate(date: LocalDate): String =
    date.format(MANUAL_RACE_DISPLAY_DATE_FORMATTER)

/**
 * Maps stored `RaceResults.bSport` text to a canonical [RaceSportType].
 */
fun parseManualRaceSportType(rawSport: String?): RaceSportType =
    RaceSportType.fromStorageKey(rawSport)

/**
 * Pure-JVM same-day workout overlap matcher (`REQ-REV-026.2`, `ATT-9866`).
 *
 * Returns finished workouts recorded on [targetDate] (local calendar day in [zoneId], or
 * [WorkoutData.localDateTime] when [zoneId] is `null`) that do NOT already have a conflicting
 * linked [RaceResult] in [existingRaceResults]. Prioritizes matching [preferredSport] first,
 * then workouts not yet marked `race == true`, then chronological start time ascending.
 */
fun findSameDayOverlapCandidates(
    targetDate: LocalDate,
    preferredSport: BSportType,
    allWorkouts: List<WorkoutData>,
    existingRaceResults: List<RaceResult>,
    zoneId: ZoneId? = null
): List<WorkoutData> {
    val linkedWorkoutIds = existingRaceResults.mapNotNullTo(HashSet()) { it.workoutId }
    val normalizedPreferred = ManualRaceFormState.canonicalManualSportType(preferredSport)
    return allWorkouts
        .asSequence()
        .filter { workout ->
            val workoutLocalDate = if (zoneId != null && workout.startTimeS != 0L) {
                Instant.ofEpochSecond(workout.startTimeS).atZone(zoneId).toLocalDate()
            } else {
                workout.localDateTime.toLocalDate()
            }
            workout.id > 0L &&
                workout.finished &&
                workout.id !in linkedWorkoutIds &&
                workoutLocalDate == targetDate
        }
        .sortedWith(
            compareBy<WorkoutData>(
                { workout ->
                    if (ManualRaceFormState.canonicalManualSportType(workout.bSportType) == normalizedPreferred) {
                        0
                    } else {
                        1
                    }
                },
                { workout -> if (!workout.race) 0 else 1 },
                { workout -> workout.startTimeS },
                { workout -> workout.id }
            )
        )
        .toList()
}

/**
 * Returns `true` when [workout]'s current name is blank or an auto-generated default (matching
 * `fileBaseName`, `sportName`, generic placeholder, or raw timestamp) and should be upgraded to
 * [eventName] upon linking (`REQ-REV-026.2`, `ATT-9866`). Preserves custom user-entered names.
 */
fun shouldReplaceWorkoutNameWithRaceEvent(workout: WorkoutData, eventName: String?): Boolean {
    val cleanEvent = eventName?.trim().takeUnless { it.isNullOrEmpty() } ?: return false
    val current = workout.workoutName.trim()
    val baseName = workout.fileBaseName?.trim().orEmpty()
    val sportName = workout.sportName.trim()
    val isSportWithDate = sportName.isNotEmpty() &&
        current.startsWith(sportName, ignoreCase = true) &&
        current.substring(sportName.length).let { rem ->
            rem.isNotBlank() && DEFAULT_DATE_PUNCTUATION_REGEX.matches(rem)
        }
    return when {
        current.isEmpty() -> true
        current.equals(cleanEvent, ignoreCase = true) -> false
        baseName.isNotEmpty() && current.equals(baseName, ignoreCase = true) -> true
        sportName.isNotEmpty() && current.equals(sportName, ignoreCase = true) -> true
        current.lowercase(Locale.US) in GENERIC_WORKOUT_NAMES -> true
        DEFAULT_TIMESTAMP_NAME_REGEX.matches(current) -> true
        isSportWithDate -> true
        else -> false
    }
}

/**
 * Builds the updated [WorkoutData] when linking a manual race entry to an existing same-day workout:
 * sets `race = true`, upgrades blank/default names to [eventName], and populates blank `description`
 * with [notes] when present without overwriting existing athlete notes (`REQ-REV-026.2`).
 */
fun applyLinkedRaceMetadataToWorkout(
    workout: WorkoutData,
    eventName: String?,
    notes: String?
): WorkoutData {
    val cleanEvent = eventName?.trim().takeUnless { it.isNullOrEmpty() }
    val nextName = if (cleanEvent != null && shouldReplaceWorkoutNameWithRaceEvent(workout, cleanEvent)) {
        cleanEvent
    } else {
        workout.workoutName
    }
    val cleanNotes = notes?.trim().takeUnless { it.isNullOrEmpty() }
    val nextDescription = if (workout.description.isNullOrBlank() && cleanNotes != null) {
        cleanNotes
    } else {
        workout.description
    }
    return workout.copy(
        race = true,
        workoutName = nextName,
        description = nextDescription
    )
}

/**
 * Interleaves linked Race workouts and standalone historical [RaceResult] entries (`workoutId == null`)
 * in reverse-chronological order for **Races -> List** (`REQ-REV-026.3`, `ATT-9866`).
 */
fun interleaveRaceListItems(
    races: List<WorkoutData>,
    raceResults: List<RaceResult>,
    zoneId: ZoneId = ZoneId.systemDefault()
): List<RaceListItem> {
    val linkedByWorkoutId = buildMap<Long, RaceResult>(raceResults.size) {
        for (result in raceResults) {
            val wid = result.workoutId
            if (wid != null) put(wid, result)
        }
    }

    val items = ArrayList<RaceListItem>(races.size + raceResults.size)
    for (workout in races) {
        items.add(
            RaceListItem.LinkedWorkout(
                workout = workout,
                raceResult = linkedByWorkoutId[workout.id]
            )
        )
    }
    for (result in raceResults) {
        if (result.workoutId != null) continue
        val parsedDate = parseManualRaceLocalDate(result.raceDate)
        val sortEpoch = parsedDate?.atTime(STANDALONE_SORT_NOON_HOUR, 0)?.atZone(zoneId)?.toEpochSecond() ?: 0L
        val displayDate = parsedDate?.let(::formatManualRaceDisplayDate)
            ?: result.raceDate?.trim().orEmpty().ifBlank { "--" }
        items.add(
            RaceListItem.StandaloneRace(
                raceResult = result,
                sortEpochSec = sortEpoch,
                displayDate = displayDate,
                sportType = parseManualRaceSportType(result.bSport)
            )
        )
    }

    return items.sortedWith(
        compareByDescending<RaceListItem> { it.sortEpochSec }
            .thenByDescending { it.stableKey }
    )
}

/**
 * Deterministic semantics test tags for manual race entry, standalone cards, and same-day overlap
 * linking (`TST-REV-026`, `ATT-9866`).
 */
object ManualRaceTestTags {
    const val ADD_RACE_BUTTON = "races_epics_add_race_button"
    const val ENTRY_SHEET = "manual_race_entry_sheet"
    const val EVENT_NAME_FIELD = "manual_race_event_name_field"
    const val DATE_SELECTOR = "manual_race_date_selector"
    const val SPORT_SELECTOR = "manual_race_sport_selector"
    const val NOTES_FIELD = "manual_race_notes_field"
    const val SAVE_BUTTON = "manual_race_save_button"
    const val CANCEL_BUTTON = "manual_race_cancel_button"
    const val SHEET_DELETE_BUTTON = "manual_race_sheet_delete_button"

    const val OVERLAP_SHEET = "same_day_workout_overlap_sheet"
    const val OVERLAP_LINK_BUTTON = "same_day_overlap_link_button"
    const val OVERLAP_STANDALONE_BUTTON = "same_day_overlap_standalone_button"
    const val OVERLAP_CANCEL_BUTTON = "same_day_overlap_cancel_button"

    const val DELETE_CONFIRM_BUTTON = "standalone_race_delete_confirm_button"

    fun sportSegment(sport: RaceSportType): String = "manual_race_sport_${sport.storageKey}"
    fun sportSegment(sport: BSportType): String = "manual_race_sport_${sport.name}"
    fun overlapCandidateCard(workoutId: Long): String = "same_day_overlap_candidate_$workoutId"
    fun standaloneCard(raceResultId: Long): String = "races_epics_standalone_card_$raceResultId"
    fun standaloneEditButton(raceResultId: Long): String = "races_epics_standalone_edit_$raceResultId"
    fun standaloneDeleteButton(raceResultId: Long): String = "races_epics_standalone_delete_$raceResultId"
    fun historyOverflowButton(raceResultId: Long): String = "race_history_standalone_overflow_$raceResultId"
    fun historyEditButton(raceResultId: Long): String = "race_history_standalone_edit_$raceResultId"
    fun historyDeleteButton(raceResultId: Long): String = "race_history_standalone_delete_$raceResultId"
}
