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

import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults

/**
 * Protocol lifecycle phases for guided morning resting HRV acquisition (`REQ-PER-032.1`).
 */
enum class MorningHrvPhase {
    READY,
    STABILIZING,
    MEASURING,
    EXTENDING,
    COMPLETED
}

/**
 * Three-state live heart-rate & beat-to-beat RR/PPI readiness classification (`REQ-HRV-052.1`).
 */
enum class MorningHrvSensorReadiness {
    /** No heart rate sensor connected or transmitting telemetry. */
    NO_HR_SENSOR,

    /**
     * An HR sensor is connected (e.g. BPM telemetry or `SensorType.HR` active),
     * but no recent valid beat-to-beat RR/PPI intervals are arriving yet.
     */
    HR_CONNECTED_NO_RR,

    /** Active live beat-to-beat RR/PPI intervals are arriving within the freshness window. */
    RR_READY
}

/**
 * UI State container for the morning HRV measurement screen (`REQ-PER-032`, `REQ-HRV-052`).
 */
data class MorningHrvUiState(
    val phase: MorningHrvPhase = MorningHrvPhase.READY,
    val posture: HrvPosture = HrvPosture.SUPINE,
    val durationSec: Int = 60,
    val remainingSec: Int = 0,
    val extensionElapsedSec: Int = 0,
    val maxExtensionSec: Int = MorningHrvCheckViewModel.MAX_EXTENSION_SEC,
    val estimatedExtensionRemainingSec: Int? = null,
    val stabilizationDurationSec: Int = 15,
    val currentHeartRateBpm: Int? = null,
    val beatCount: Int = 0,
    val artifactRatePct: Double? = null,
    val highArtifactWarning: Boolean = false,
    val signalQualityStatus: HrvSignalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
    val signalQualityResult: HrvSignalQualityResult? = null,
    val computedEntry: HrvReadinessEntry? = null,
    val readinessResult: HrvReadinessResult? = null,
    val savedEntryId: Long? = null,
    val savedWellnessEntryId: Long? = null,
    val isSaved: Boolean = false,
    val isAutoSaved: Boolean = false,
    val isWellnessSaved: Boolean = false,
    val hasUserEditedWellness: Boolean = false,
    val protocolHintDismissed: Boolean = false,
    val wellnessAutoSavedNoticeResId: Int? = null,
    val errorMessageResId: Int? = null,
    val errorMessage: String? = null,
    val forceFullHrv: Boolean = false,
    val enableMorningSleepAndWellness: Boolean = false,
    val showMorningCheckOnStartScreen: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN,
    val enableSleepDurationAndQuality: Boolean = true,
    val sleepInputMode: SleepInputMode = TuningPreferencesDefaults.DEFAULT_SLEEP_INPUT_MODE,
    val enableMorningEnergy: Boolean = true,
    val enableMuscleSoreness: Boolean = false,
    val enableContextTags: Boolean = false,
    val sleepBedtimeMinutes: Int = TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN,
    val sleepWakeMinutes: Int = TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_WAKE_MIN,
    val sleepDurationMinutes: Int = SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN,
    val isSleepPrefilledFromExternalHealthConnect: Boolean = false,
    val sleepQuality1To5: Int = 3,
    val morningEnergy1To5: Int = 3,
    val muscleFeel1To5: Int = HrvReadinessEntry.DEFAULT_MUSCLE_FEEL_1_5,
    val selectedContextTags: Set<String> = emptySet(),
    val alcoholPortions: Int? = null,
    val injuredDetails: StructuredHrvTagDetails? = null,
    val sickDetails: StructuredHrvTagDetails? = null,
    val isOpticalPpiSession: Boolean = false,
    val hasEcgBaselineHistory: Boolean = false,
    val isHrSensorAvailable: Boolean = currentHeartRateBpm != null,
    val isRrStreamAvailable: Boolean = currentHeartRateBpm != null && isHrSensorAvailable
) {
    /**
     * Effective alcohol portion count (`1..4`, where `4` represents `4+`) when the `Alcohol`
     * context tag is active, or `null` when `Alcohol` is deselected (`REQ-HRV-054`).
     */
    val effectiveAlcoholPortions: Int?
        get() = if (HrvContextTagCodec.TAG_ALCOHOL in selectedContextTags) {
            (alcoholPortions ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS)
                .coerceIn(HrvContextTagCodec.MIN_ALCOHOL_PORTIONS, HrvContextTagCodec.MAX_ALCOHOL_PORTIONS)
        } else {
            null
        }

    /**
     * Effective structured `Injured` metadata when the `Injured` context tag is selected, or
     * `null` when deselected (`REQ-HRV-054`, `ATT-9978`).
     */
    val effectiveInjuredDetails: StructuredHrvTagDetails?
        get() = if (HrvContextTagCodec.TAG_INJURED in selectedContextTags) {
            injuredDetails ?: StructuredHrvTagDetails()
        } else {
            null
        }

    /**
     * Effective structured `Sick` metadata when the `Sick` context tag is selected, or `null`
     * when deselected (`REQ-HRV-054`, `ATT-9978`).
     */
    val effectiveSickDetails: StructuredHrvTagDetails?
        get() = if (HrvContextTagCodec.TAG_SICK in selectedContextTags) {
            sickDetails ?: StructuredHrvTagDetails()
        } else {
            null
        }

    /**
     * Whether the screen is operating in Pure Wellness Mode (`REQ-HRV-043`, `REQ-HRV-045`).
     * Never triggers HRV auto-start (`ATT-10096`).
     */
    val isPureWellnessMode: Boolean
        get() = !forceFullHrv &&
            !showMorningCheckOnStartScreen &&
            enableMorningSleepAndWellness &&
            phase == MorningHrvPhase.READY

    /**
     * Unified continuous remaining seconds across `STABILIZING` (`remainingSec + durationSec`)
     * and `MEASURING` (`remainingSec`), ticking seamlessly from `75s` / `135s` down to `0s`
     * (`REQ-PER-032.1`, `ATT-10096`).
     */
    val unifiedRemainingSec: Int
        get() = when (phase) {
            MorningHrvPhase.STABILIZING -> remainingSec.coerceAtLeast(0) + durationSec.coerceAtLeast(0)
            MorningHrvPhase.MEASURING -> remainingSec.coerceAtLeast(0)
            else -> 0
        }

    /**
     * Live minimum expected remaining extension seconds during `EXTENDING`, falling back cleanly
     * to the remaining hard-cap budget when no live beat estimate has been populated yet (`ATT-10096`).
     */
    val effectiveEstimatedExtensionRemainingSec: Int
        get() {
            val remainingCap = (maxExtensionSec - extensionElapsedSec).coerceAtLeast(0)
            return (estimatedExtensionRemainingSec ?: remainingCap).coerceIn(0, remainingCap)
        }

    /**
     * Three-state live HR / RR-PPI sensor readiness classification (`REQ-HRV-052.1`).
     */
    val sensorReadiness: MorningHrvSensorReadiness
        get() = when {
            isRrStreamAvailable -> MorningHrvSensorReadiness.RR_READY
            isHrSensorAvailable -> MorningHrvSensorReadiness.HR_CONNECTED_NO_RR
            else -> MorningHrvSensorReadiness.NO_HR_SENSOR
        }

    /**
     * Whether a morning HRV measurement may be started (`REQ-HRV-052.1`, `REQ-HRV-052.2`).
     * Requires active live beat-to-beat RR/PPI intervals rather than HR BPM alone.
     */
    val canStartMeasurement: Boolean
        get() = (phase == MorningHrvPhase.READY || phase == MorningHrvPhase.COMPLETED) &&
            sensorReadiness == MorningHrvSensorReadiness.RR_READY

    /**
     * Whether beat-to-beat RR/PPI intervals have stalled or dropped out during active
     * stabilization, measurement, or adaptive extension (`REQ-HRV-052.4`).
     */
    val isRrSignalLostDuringMeasurement: Boolean
        get() = (phase == MorningHrvPhase.STABILIZING ||
            phase == MorningHrvPhase.MEASURING ||
            phase == MorningHrvPhase.EXTENDING) &&
            !isRrStreamAvailable

    /**
     * Whether discarding the completed reading is recommended to protect the 60-day SWC baseline
     * (`REQ-PER-032.5`, `REQ-TRK-068.3`).
     */
    val recommendDiscard: Boolean
        get() = highArtifactWarning ||
            signalQualityStatus in MorningHrvCheckViewModel.DISCARD_RECOMMENDED_STATUSES ||
            (phase == MorningHrvPhase.COMPLETED &&
                (signalQualityStatus == HrvSignalQualityStatus.INSUFFICIENT_DATA ||
                    (computedEntry?.rmssdMs ?: 0.0) <= 0.0))
}
