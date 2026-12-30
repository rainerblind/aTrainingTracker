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

package com.atrainingtracker.trainingtracker.ui.hrv

import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatNormalization
import com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityAnalyzer
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class CompletedHrvAnalysis(
    val entry: HrvReadinessEntry,
    val artifactRate: Double,
    val isHighArtifact: Boolean,
    val qualityResult: HrvSignalQualityResult,
    val isOptical: Boolean,
    val modality: HrvSensorModality,
    val dateIso: String,
    val rmssdMs: Double
)

internal data class HrvPersistOutcome(
    val entry: HrvReadinessEntry,
    val mergedUserWellness: Boolean
)

internal data class WellnessPersistOutcome(
    val rowId: Long,
    val mergedEntry: HrvReadinessEntry?
)

/**
 * Encapsulates single-row HRV + Morning Sleep & Wellness persistence and resilient standalone
 * wellness auto-save logic (`REQ-HRV-040`, `REQ-HRV-041`, `REQ-HRV-055.2`, `ATT-10003`).
 *
 * Callers MUST hold `MorningHrvCheckViewModel.persistenceMutex` inside `NonCancellable`.
 */
internal class MorningHrvWellnessPersistenceHelper(
    private val hrvReadinessRepository: HrvReadinessRepository,
    private val localDateProvider: () -> LocalDate
) {

    fun hasUnsavedUserWellnessEdits(state: MorningHrvUiState): Boolean =
        state.enableMorningSleepAndWellness &&
            state.hasUserEditedWellness &&
            !state.isWellnessSaved

    fun shouldPreserveWellnessOnDiscard(
        previousState: MorningHrvUiState,
        idToDelete: Long?,
        isHydratedStandaloneRow: Boolean = false
    ): Boolean = previousState.enableMorningSleepAndWellness &&
        (
            (previousState.hasUserEditedWellness && (idToDelete != null || !previousState.isWellnessSaved)) ||
                (isHydratedStandaloneRow && idToDelete != null && previousState.savedWellnessEntryId == idToDelete)
            )

    fun analyzeCompletedBeats(
        beats: List<RrBeatEvent>,
        artifactFilter: RrArtifactFilter,
        durationSec: Int,
        posture: HrvPosture
    ): CompletedHrvAnalysis {
        val isOptical = beats.any { it.isOpticalPpi }
        val modality = if (isOptical) HrvSensorModality.OPTICAL_PPI else HrvSensorModality.ECG
        val filterResult = artifactFilter.filterBidirectionalBeats(beats)
        val filteredBeats = filterResult.beats
        val artifactRate = filterResult.artifactRatePercent
        val isHighArtifact = artifactRate > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
        val rmssdMs = MorningHrvCheckViewModel.calculateRmssd(filteredBeats)
        val lnRmssd = if (rmssdMs > 0.0) ln(rmssdMs) else 0.0
        val hrvScore100 = (HRV_SCORE_SCALE * lnRmssd).coerceIn(0.0, HRV_SCORE_MAX)
        val sdnnMs = computeSampleSdnn(filteredBeats)
        val restingHrBpm = computeRestingHrBpm(beats, filteredBeats)
        val dateIso = localDateProvider().toString()
        val qualityResult = HrvSignalQualityAnalyzer.analyzeBeats(
            beats = filteredBeats,
            artifactRatePercent = artifactRate,
            rmssdMs = rmssdMs,
            isOpticalPpi = isOptical
        )
        val entry = HrvReadinessEntry(
            timestampMs = System.currentTimeMillis(),
            dateIso = dateIso,
            timezoneId = ZoneId.systemDefault().id,
            restingHrBpm = restingHrBpm,
            rmssdMs = rmssdMs,
            lnRmssd = lnRmssd,
            hrvScore100 = hrvScore100,
            sdnnMs = sdnnMs,
            artifactRatePct = artifactRate,
            durationSec = durationSec,
            posture = posture,
            isPrimaryForDay = true,
            sensorModality = modality
        )
        return CompletedHrvAnalysis(
            entry = entry,
            artifactRate = artifactRate,
            isHighArtifact = isHighArtifact,
            qualityResult = qualityResult,
            isOptical = isOptical,
            modality = modality,
            dateIso = dateIso,
            rmssdMs = rmssdMs
        )
    }

    companion object {
        private const val HRV_SCORE_SCALE = 20.0
        private const val HRV_SCORE_MAX = 100.0
        private const val DEFAULT_MEAN_RR_MS = 1000.0
        private const val MS_PER_MINUTE = 60000.0
        private const val DEFAULT_RESTING_HR_BPM = 60

        private fun computeRestingHrBpm(beats: List<RrBeatEvent>, filteredBeats: List<FilteredRrBeat>): Int {
            val normalRrs = filteredBeats.asSequence()
                .filter { !it.isArtifact }
                .map { it.rawRrMs }
                .filter { !RrBeatNormalization.isOutOfPhysiologicalRange(it) }
                .toList()
            val hrSourceRrs = normalRrs.ifEmpty {
                beats.map { it.rrMs }.filter { !RrBeatNormalization.isOutOfPhysiologicalRange(it) }
            }
            val meanRr = if (hrSourceRrs.isNotEmpty()) hrSourceRrs.average() else DEFAULT_MEAN_RR_MS
            return if (!RrBeatNormalization.isOutOfPhysiologicalRange(meanRr)) {
                (MS_PER_MINUTE / meanRr).roundToInt()
            } else {
                DEFAULT_RESTING_HR_BPM
            }
        }

        fun computeSampleSdnn(beats: List<FilteredRrBeat>): Double? {
            val normalRrs = beats.asSequence()
                .filter { !it.isArtifact }
                .map { it.rawRrMs }
                .filter { !RrBeatNormalization.isOutOfPhysiologicalRange(it) }
                .toList()
            if (normalRrs.size < 2) return null
            val mean = normalRrs.average()
            val sumSquaredDiffs = normalRrs.sumOf { (it - mean) * (it - mean) }
            return sqrt(sumSquaredDiffs / (normalRrs.size - 1).toDouble()).takeIf { it.isFinite() }
        }
    }

    suspend fun persistHrvMeasurementLocked(
        baseEntry: HrvReadinessEntry,
        state: MorningHrvUiState
    ): HrvPersistOutcome? {
        val shouldMergeCurrentWellness = hasUnsavedUserWellnessEdits(state)
        val existingWellnessId = state.savedWellnessEntryId
        if (existingWellnessId != null) {
            val existing = hrvReadinessRepository.getEntryById(existingWellnessId)
            if (existing != null) {
                val withHrv = existing.copy(
                    timestampMs = baseEntry.timestampMs,
                    dateIso = baseEntry.dateIso,
                    timezoneId = baseEntry.timezoneId,
                    restingHrBpm = baseEntry.restingHrBpm,
                    rmssdMs = baseEntry.rmssdMs,
                    lnRmssd = baseEntry.lnRmssd,
                    hrvScore100 = baseEntry.hrvScore100,
                    sdnnMs = baseEntry.sdnnMs,
                    artifactRatePct = baseEntry.artifactRatePct,
                    durationSec = baseEntry.durationSec,
                    posture = baseEntry.posture,
                    isPrimaryForDay = baseEntry.isPrimaryForDay,
                    sensorModality = baseEntry.sensorModality
                )
                val merged = if (shouldMergeCurrentWellness) {
                    applyEnabledWellnessFields(withHrv, state)
                } else {
                    withHrv
                }
                if (updateEntryRespectingSleepOrigin(merged, state.isSleepPrefilledFromExternalHealthConnect)) {
                    return HrvPersistOutcome(
                        entry = merged,
                        mergedUserWellness = shouldMergeCurrentWellness
                    )
                }
            }
        }

        val entryToInsert = if (shouldMergeCurrentWellness) {
            applyEnabledWellnessFields(baseEntry, state)
        } else {
            baseEntry
        }
        val rowId = insertEntryRespectingSleepOrigin(entryToInsert, state.isSleepPrefilledFromExternalHealthConnect)
        return if (rowId > 0) {
            HrvPersistOutcome(
                entry = entryToInsert.copy(id = rowId),
                mergedUserWellness = shouldMergeCurrentWellness
            )
        } else {
            null
        }
    }

    suspend fun persistStandaloneWellnessLocked(
        state: MorningHrvUiState,
        existingRowId: Long?,
        isPrimaryForDay: Boolean
    ): WellnessPersistOutcome {
        if (existingRowId != null) {
            val existing = hrvReadinessRepository.getEntryById(existingRowId)
            if (existing != null) {
                val merged = applyEnabledWellnessFields(existing, state)
                if (updateEntryRespectingSleepOrigin(merged, state.isSleepPrefilledFromExternalHealthConnect)) {
                    return WellnessPersistOutcome(rowId = existingRowId, mergedEntry = merged)
                }
            }
        }
        val entry = buildStandaloneWellnessEntry(state, isPrimaryForDay)
        val rowId = insertEntryRespectingSleepOrigin(entry, state.isSleepPrefilledFromExternalHealthConnect)
        return WellnessPersistOutcome(
            rowId = rowId,
            mergedEntry = if (rowId > 0) entry.copy(id = rowId) else null
        )
    }

    private suspend fun insertEntryRespectingSleepOrigin(
        entry: HrvReadinessEntry,
        skipSleepExport: Boolean
    ): Long = if (skipSleepExport) {
        hrvReadinessRepository.insertEntry(entry, skipHealthConnectSleepExport = true)
    } else {
        hrvReadinessRepository.insertEntry(entry)
    }

    private suspend fun updateEntryRespectingSleepOrigin(
        entry: HrvReadinessEntry,
        skipSleepExport: Boolean
    ): Boolean = if (skipSleepExport) {
        hrvReadinessRepository.updateEntry(entry, skipHealthConnectSleepExport = true)
    } else {
        hrvReadinessRepository.updateEntry(entry)
    }

    fun applyEnabledWellnessFields(
        target: HrvReadinessEntry,
        state: MorningHrvUiState
    ): HrvReadinessEntry {
        val tagsString = if (state.enableContextTags) {
            if (state.selectedContextTags.isNotEmpty()) {
                HrvContextTagCodec.encode(
                    selectedTags = state.selectedContextTags,
                    alcoholPortions = state.effectiveAlcoholPortions,
                    injuredDetails = state.effectiveInjuredDetails,
                    sickDetails = state.effectiveSickDetails
                )
            } else {
                null
            }
        } else {
            target.contextTags
        }
        val (bedtime, wake) = when {
            !state.enableSleepDurationAndQuality -> target.sleepBedtimeMin to target.sleepWakeMin
            state.sleepInputMode == SleepInputMode.BEDTIME_AND_WAKE ->
                SleepScheduleMath.normalizeMinutes(state.sleepBedtimeMinutes) to
                    SleepScheduleMath.normalizeMinutes(state.sleepWakeMinutes)
            else -> null to null
        }
        val sleepOn = state.enableSleepDurationAndQuality
        return target.copy(
            sleepDurationMin = if (sleepOn) state.sleepDurationMinutes else target.sleepDurationMin,
            sleepQuality1To5 = if (sleepOn) state.sleepQuality1To5 else target.sleepQuality1To5,
            sleepBedtimeMin = bedtime,
            sleepWakeMin = wake,
            morningEnergy1To5 = if (state.enableMorningEnergy) state.morningEnergy1To5 else target.morningEnergy1To5,
            muscleSoreness1To5 = if (state.enableMuscleSoreness) {
                HrvReadinessEntry.muscleFeelToSoreness(state.muscleFeel1To5)
            } else {
                target.muscleSoreness1To5
            },
            contextTags = tagsString
        )
    }

    private fun buildStandaloneWellnessEntry(
        state: MorningHrvUiState,
        isPrimaryForDay: Boolean
    ): HrvReadinessEntry = applyEnabledWellnessFields(
        target = HrvReadinessEntry(
            timestampMs = System.currentTimeMillis(),
            dateIso = localDateProvider().toString(),
            timezoneId = ZoneId.systemDefault().id,
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            hrvScore100 = null,
            sdnnMs = null,
            artifactRatePct = null,
            durationSec = null,
            posture = state.posture,
            isPrimaryForDay = isPrimaryForDay
        ),
        state = state
    )
}
