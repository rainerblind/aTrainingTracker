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
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus

/**
 * Pure, stateless 1-Hz state transition engine for the Guided DFA a1 Step and Continuous Ramp
 * Test protocol (`REQ-TRK-072`, `REQ-STB-059.1`).
 *
 * Strictly `android.*`-free so all pacing progression and sub-exhaustion early-completion rules
 * remain side-effect-free and deterministically testable on the JVM.
 */
internal object HrvRampTestStateMachine {

    const val SECONDS_PER_MINUTE: Double = 60.0
    const val EARLY_CUTOFF_MARGIN: Float = 0.05f
    const val MIN_EARLY_CUTOFF: Float = 0.25f
    const val EARLY_COMPLETION_SUSTAINED_SEC: Int = 60
    const val COOLDOWN_RECOVERY_FACTOR: Double = 0.5
    const val MIN_ARTIFACT_ESTIMATE_BEATS: Int = 10
    const val PERCENT_SCALE: Double = 100.0
    const val HIGH_QUALITY_ARTIFACT_RATE: Double = 3.0
    const val MAX_ACCEPTABLE_ARTIFACT_RATE: Double = 5.0

    val ACTIVE_PHASES: Set<HrvTestPhase> = setOf(
        HrvTestPhase.WARMUP,
        HrvTestPhase.TESTING,
        HrvTestPhase.EARLY_COMPLETION,
        HrvTestPhase.COOLDOWN
    )

    fun isActivePhase(phase: HrvTestPhase): Boolean = phase in ACTIVE_PHASES

    fun calculateBufferedArtifactRate(beatsSnapshot: List<RrBeatEvent>): Double? {
        if (beatsSnapshot.size < MIN_ARTIFACT_ESTIMATE_BEATS) return null
        val artifacts = beatsSnapshot.count { it.artifactFlag != RrBeatEvent.ARTIFACT_NORMAL }
        return (artifacts.toDouble() / beatsSnapshot.size.toDouble()) * PERCENT_SCALE
    }

    fun isSmoothedStatus(status: HrvSignalQualityStatus?): Boolean =
        status == HrvSignalQualityStatus.SMOOTHED_STREAM ||
            status == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC

    fun computeNextTickState(
        state: HrvRampTestUiState,
        dfaA1ThresholdT2: Float,
        injectedDfaA1: Double? = null,
        injectedHr: Int? = null,
        injectedArtifactRate: Double? = null
    ): HrvRampTestUiState {
        val base = state.copy(
            stepElapsedSec = state.stepElapsedSec + 1,
            stepRemainingSec = (state.stepRemainingSec - 1).coerceAtLeast(0),
            totalElapsedSec = state.totalElapsedSec + 1,
            currentHr = injectedHr ?: state.currentHr,
            currentDfaA1 = injectedDfaA1 ?: state.currentDfaA1,
            currentArtifactRate = injectedArtifactRate ?: state.currentArtifactRate
        )
        val rawRemaining = state.stepRemainingSec - 1
        return when (state.phase) {
            HrvTestPhase.WARMUP -> advanceWarmup(base, rawRemaining)
            HrvTestPhase.TESTING -> advanceTesting(base, rawRemaining, dfaA1ThresholdT2)
            HrvTestPhase.COOLDOWN -> advanceCooldown(base, rawRemaining)
            HrvTestPhase.EARLY_COMPLETION,
            HrvTestPhase.FINISHED,
            HrvTestPhase.CONFIG -> base
        }
    }

    private fun advanceWarmup(state: HrvRampTestUiState, rawRemaining: Int): HrvRampTestUiState =
        if (rawRemaining <= 0) {
            state.copy(
                phase = HrvTestPhase.TESTING,
                currentStepNumber = 1,
                stepElapsedSec = 0,
                stepRemainingSec = state.config.stepDurationSec,
                targetIntensity = state.config.startingTarget
            )
        } else {
            state
        }

    private fun advanceTesting(
        state: HrvRampTestUiState,
        rawRemaining: Int,
        dfaA1ThresholdT2: Float
    ): HrvRampTestUiState {
        val paced = when (state.config.protocolType) {
            HrvTestProtocolType.GUIDED_STEP -> if (rawRemaining <= 0) {
                state.copy(
                    currentStepNumber = state.currentStepNumber + 1,
                    targetIntensity = state.targetIntensity + state.config.stepIncrement,
                    stepElapsedSec = 0,
                    stepRemainingSec = state.config.stepDurationSec
                )
            } else {
                state
            }
            HrvTestProtocolType.GUIDED_RAMP -> state.copy(
                targetIntensity = state.config.startingTarget +
                    (state.stepElapsedSec / SECONDS_PER_MINUTE) * state.config.effectiveRampSlopePerMin()
            )
        }

        val earlyCutoff = (dfaA1ThresholdT2 - EARLY_CUTOFF_MARGIN).coerceAtLeast(MIN_EARLY_CUTOFF)
        val dfaA1 = paced.currentDfaA1
        return if (dfaA1 != null && dfaA1 < earlyCutoff) {
            val nextSub = paced.sub45DurationSec + 1
            if (nextSub >= EARLY_COMPLETION_SUSTAINED_SEC) {
                paced.copy(
                    sub45DurationSec = nextSub,
                    earlyCompletionDetected = true,
                    phase = HrvTestPhase.EARLY_COMPLETION
                )
            } else {
                paced.copy(sub45DurationSec = nextSub)
            }
        } else {
            paced.copy(sub45DurationSec = 0)
        }
    }

    private fun advanceCooldown(state: HrvRampTestUiState, rawRemaining: Int): HrvRampTestUiState =
        if (rawRemaining <= 0) {
            state.copy(phase = HrvTestPhase.FINISHED, isCompleted = true)
        } else {
            state
        }
}
