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

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

@Preview(name = "Pure Wellness - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckPureWellnessPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Pure Wellness - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckPureWellnessPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                isWellnessSaved = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Pure Wellness - AMOLED Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckPureWellnessPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "No HR Sensor - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckNoSensorPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                isHrSensorAvailable = false,
                isRrStreamAvailable = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "No HR Sensor - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckNoSensorPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                isHrSensorAvailable = false,
                isRrStreamAvailable = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "HR Connected Without RR/PPI - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckHrNoRrPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                currentHeartRateBpm = 58,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "HR Connected Without RR/PPI - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckHrNoRrPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                currentHeartRateBpm = 58,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Measuring RR Dropout - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckRrDropoutPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                remainingSec = 38,
                currentHeartRateBpm = 56,
                beatCount = 14,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Full HRV + Wellness - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckFullPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                currentHeartRateBpm = 54
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Forced Full HRV (HRV Tab Override) - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckForceFullPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                currentHeartRateBpm = 54
            ),
            onNavigateBack = {},
            forceFullHrv = true
        )
    }
}

@Preview(name = "Measuring HRV - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckScreenPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                remainingSec = 45,
                currentHeartRateBpm = 52,
                beatCount = 18
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Result Card - AMOLED Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckScreenPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            ReadinessResultCard(
                entry = HrvReadinessEntry(
                    timestampMs = 1731222000000L,
                    dateIso = "2026-11-10",
                    timezoneId = "UTC",
                    restingHrBpm = 48,
                    rmssdMs = 62.5,
                    lnRmssd = 4.135,
                    hrvScore100 = 82.7,
                    sdnnMs = 74.0,
                    artifactRatePct = 1.2,
                    durationSec = 60,
                    posture = HrvPosture.SUPINE
                ),
                readinessResult = HrvReadinessResult(
                    targetDateIso = "2026-11-10",
                    posture = HrvPosture.SUPINE,
                    status = ReadinessStatus.OPTIMAL,
                    mu7d = 4.12,
                    n7d = 7,
                    mu60d = 4.08,
                    sigma60d = 0.15,
                    n60d = 42,
                    swcLower = 4.005,
                    swcUpper = 4.155,
                    calibrationDaysCount = 42,
                    calibrationProgressMessage = "Calibration complete",
                    todayEntry = null
                ),
                isSaved = true,
                isAutoSaved = true
            )
        }
    }
}

@Preview(name = "Completed Auto-Saved + Wellness - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckCompletedAutoSavedPreviewLight() {
    val sampleEntry = HrvReadinessEntry(
        id = 42L,
        timestampMs = 1731222000000L,
        dateIso = "2026-11-28",
        timezoneId = "Europe/Berlin",
        restingHrBpm = 48,
        rmssdMs = 64.2,
        lnRmssd = 4.16,
        hrvScore100 = 83.2,
        sdnnMs = 76.0,
        artifactRatePct = 1.1,
        durationSec = 60,
        posture = HrvPosture.SUPINE
    )
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.COMPLETED,
                currentHeartRateBpm = 48,
                artifactRatePct = 1.1,
                signalQualityStatus = HrvSignalQualityStatus.VALID,
                computedEntry = sampleEntry,
                readinessResult = HrvReadinessResult(
                    targetDateIso = "2026-11-28",
                    posture = HrvPosture.SUPINE,
                    status = ReadinessStatus.OPTIMAL,
                    mu7d = 4.12,
                    n7d = 7,
                    mu60d = 4.08,
                    sigma60d = 0.15,
                    n60d = 42,
                    swcLower = 4.005,
                    swcUpper = 4.155,
                    calibrationDaysCount = 42,
                    calibrationProgressMessage = "Calibration complete",
                    todayEntry = sampleEntry
                ),
                savedEntryId = 42L,
                isSaved = true,
                isAutoSaved = true,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Completed Poor Quality (Unsaved) - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckCompletedPoorQualityPreviewDark() {
    val sampleEntry = HrvReadinessEntry(
        timestampMs = 1731222000000L,
        dateIso = "2026-11-28",
        timezoneId = "Europe/Berlin",
        restingHrBpm = 56,
        rmssdMs = 9.4,
        lnRmssd = 2.24,
        hrvScore100 = 44.8,
        sdnnMs = 14.0,
        artifactRatePct = 8.4,
        durationSec = 60,
        posture = HrvPosture.SUPINE
    )
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.COMPLETED,
                currentHeartRateBpm = 56,
                artifactRatePct = 8.4,
                highArtifactWarning = true,
                signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
                computedEntry = sampleEntry,
                readinessResult = HrvReadinessResult(
                    targetDateIso = "2026-11-28",
                    posture = HrvPosture.SUPINE,
                    status = ReadinessStatus.FATIGUED_LOW,
                    mu7d = 3.85,
                    n7d = 7,
                    mu60d = 4.08,
                    sigma60d = 0.15,
                    n60d = 42,
                    swcLower = 4.005,
                    swcUpper = 4.155,
                    calibrationDaysCount = 42,
                    calibrationProgressMessage = "Calibration complete",
                    todayEntry = sampleEntry
                ),
                savedEntryId = null,
                isSaved = false,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Sleep Bedtime & Wake-up - Light", showBackground = true)
@Composable
private fun MorningHrvSleepBedtimeWakePreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        SleepBedtimeWakeInputSection(
            bedtimeMinutes = 23 * 60 + 5,
            wakeMinutes = 6 * 60 + 35,
            durationMinutes = 450,
            onBedtimeChange = {},
            onWakeChange = {}
        )
    }
}

@Preview(name = "Sleep Bedtime & Wake-up - Dark", showBackground = true)
@Composable
private fun MorningHrvSleepBedtimeWakePreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        SleepBedtimeWakeInputSection(
            bedtimeMinutes = 23 * 60 + 15,
            wakeMinutes = 6 * 60 + 40,
            durationMinutes = 445,
            onBedtimeChange = {},
            onWakeChange = {}
        )
    }
}

@Preview(name = "Pinned Live HRV Bar + Wellness - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckPinnedMeasuringPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                remainingSec = 42,
                currentHeartRateBpm = 53,
                beatCount = 19,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Pinned Live HRV Bar + Wellness - AMOLED Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckPinnedStabilizingPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.STABILIZING,
                remainingSec = 9,
                currentHeartRateBpm = 56,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Sleep Summary - AMOLED", showBackground = true)
@Composable
private fun MorningHrvSleepSummaryPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HrvSleepSummaryRow(
            entry = HrvReadinessEntry(
                timestampMs = 0L,
                dateIso = "2026-12-01",
                timezoneId = "Europe/Berlin",
                posture = HrvPosture.SUPINE,
                sleepDurationMin = 450,
                sleepBedtimeMin = 23 * 60 + 5,
                sleepWakeMin = 6 * 60 + 35
            )
        )
    }
}

@Preview(name = "Stabilizing HRV (Pinned Bar + Editable Controls) - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckStabilizingPinnedPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.STABILIZING,
                posture = HrvPosture.SUPINE,
                durationSec = 60,
                remainingSec = 10,
                currentHeartRateBpm = 54,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Extending HRV (Pacing Card) - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckExtendingPacingPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.EXTENDING,
                durationSec = 60,
                extensionElapsedSec = 15,
                estimatedExtensionRemainingSec = 18,
                currentHeartRateBpm = 53,
                beatCount = 72,
                artifactRatePct = 4.6,
                enableMorningSleepAndWellness = false
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Extending HRV (Pinned Bar + Wellness) - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckExtendingPinnedPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.EXTENDING,
                durationSec = 60,
                extensionElapsedSec = 15,
                estimatedExtensionRemainingSec = 18,
                currentHeartRateBpm = 53,
                beatCount = 72,
                artifactRatePct = 4.6,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Extending HRV (Pinned Bar + Wellness) - AMOLED Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckExtendingPinnedPreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.EXTENDING,
                durationSec = 60,
                extensionElapsedSec = 28,
                estimatedExtensionRemainingSec = 9,
                currentHeartRateBpm = 51,
                beatCount = 86,
                artifactRatePct = 4.2,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Measuring High Artifact In-Place Override - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckMeasuringHighArtifactPinnedPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                durationSec = 60,
                remainingSec = 34,
                currentHeartRateBpm = 56,
                beatCount = 26,
                artifactRatePct = 8.4,
                highArtifactWarning = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Measuring RR Dropout In-Place Override - Dark Mode", showBackground = true)
@Composable
private fun MorningHrvCheckMeasuringDropoutPinnedPreviewDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                durationSec = 60,
                remainingSec = 29,
                currentHeartRateBpm = 56,
                beatCount = 22,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Measuring Optical PPI Active Slot - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckMeasuringOpticalPinnedPreviewLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.MEASURING,
                durationSec = 60,
                remainingSec = 36,
                currentHeartRateBpm = 54,
                beatCount = 24,
                isOpticalPpiSession = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}

@Preview(name = "Completed Unified Pinned - Light Mode", showBackground = true)
@Composable
private fun MorningHrvCheckCompletedUnifiedPinnedPreviewLight() {
    val entry = HrvReadinessEntry(
        timestampMs = 1731222000000L,
        dateIso = "2026-12-10",
        timezoneId = "UTC",
        restingHrBpm = 48,
        rmssdMs = 64.2,
        lnRmssd = 4.16,
        hrvScore100 = 83.2,
        sdnnMs = 76.0,
        artifactRatePct = 1.1,
        durationSec = 60,
        posture = HrvPosture.SUPINE
    )
    ATrainingTrackerTheme(darkTheme = false) {
        MorningHrvCheckContent(
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.COMPLETED,
                currentHeartRateBpm = 48,
                artifactRatePct = 1.1,
                signalQualityStatus = HrvSignalQualityStatus.VALID,
                computedEntry = entry,
                readinessResult = HrvReadinessResult(
                    targetDateIso = "2026-12-10",
                    posture = HrvPosture.SUPINE,
                    status = ReadinessStatus.OPTIMAL,
                    mu7d = 4.12,
                    n7d = 7,
                    mu60d = 4.08,
                    sigma60d = 0.15,
                    n60d = 42,
                    swcLower = 4.005,
                    swcUpper = 4.155,
                    calibrationDaysCount = 42,
                    calibrationProgressMessage = "Calibration complete",
                    todayEntry = entry
                ),
                isSaved = true,
                isAutoSaved = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            ),
            onNavigateBack = {}
        )
    }
}
