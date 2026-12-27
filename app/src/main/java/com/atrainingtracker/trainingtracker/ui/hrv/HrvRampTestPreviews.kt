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

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

@Preview(name = "HRV Ramp Test Config - Light", showBackground = true)
@Composable
private fun HrvRampTestConfigLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        HrvRampTestContent(
            uiState = HrvRampTestUiState(
                phase = HrvTestPhase.CONFIG,
                sensorQualityTier = SensorQualityTier.HIGH,
                preFlightArtifactRate = 1.2,
                preFlightMessageResId = R.string.hrv_test_preflight_pass,
                canStartTest = true,
                currentHr = 62
            ),
            onNavigateBack = {},
            onSportSelected = {},
            onProtocolTypeSelected = {},
            onStepDurationSelected = {},
            onStartTest = {},
            onTransitionCooldown = {},
            onFinishTest = {},
            onCancelTest = {}
        )
    }
}

@Preview(name = "HRV Ramp Test Active - Dark", showBackground = true)
@Composable
private fun HrvRampTestActiveDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        HrvRampTestContent(
            uiState = HrvRampTestUiState(
                phase = HrvTestPhase.EARLY_COMPLETION,
                config = HrvRampTestConfig(
                    sport = HrvTestSport.RUNNING,
                    protocolType = HrvTestProtocolType.GUIDED_RAMP,
                    startingTarget = 8.0
                ),
                currentStepNumber = 3,
                targetIntensity = 10.5,
                stepRemainingSec = 145,
                currentHr = 164,
                currentPower = 265.0,
                currentSpeedMps = 2.95,
                currentSpeedKmh = 10.62,
                currentDfaA1 = 0.43,
                currentArtifactRate = 1.4,
                earlyCompletionDetected = true
            ),
            onNavigateBack = {},
            onSportSelected = {},
            onProtocolTypeSelected = {},
            onStepDurationSelected = {},
            onStartTest = {},
            onTransitionCooldown = {},
            onFinishTest = {},
            onCancelTest = {}
        )
    }
}

@Preview(name = "HRV Ramp Test Finished - AMOLED", showBackground = true)
@Composable
private fun HrvRampTestFinishedAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HrvRampTestContent(
            uiState = HrvRampTestUiState(
                phase = HrvTestPhase.FINISHED,
                isCompleted = true
            ),
            onNavigateBack = {},
            onSportSelected = {},
            onProtocolTypeSelected = {},
            onStepDurationSelected = {},
            onStartTest = {},
            onTransitionCooldown = {},
            onFinishTest = {},
            onCancelTest = {}
        )
    }
}
