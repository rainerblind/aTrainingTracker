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

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.FilterResult
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

private const val PROTOCOL_TICK_MS = 1_000L

/**
 * Coordinates the Morning HRV countdown protocol (`STABILIZING` -> `MEASURING`), live causal
 * beat buffering, and the ATT-10004 adaptive auto-extension phase (`EXTENDING`) when the nominal
 * window finishes with a bidirectional artifact rate above
 * [MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT] (`REQ-PER-032.1`, `REQ-PER-032.4`).
 */
internal class MorningHrvExtensionCoordinator(
    private val uiState: MutableStateFlow<MorningHrvUiState>,
    private val bufferedBeats: CopyOnWriteArrayList<RrBeatEvent>,
    private val artifactFilter: RrArtifactFilter,
    private val hasActiveHrSensorInRepo: () -> Boolean,
    private val onComplete: suspend (recordedDurationSec: Int) -> Unit,
    private val onAbortCleanup: (previousState: MorningHrvUiState) -> Unit
) {

    /**
     * Executes stabilization, nominal measurement countdown, and post-window adaptive extension
     * gating (`REQ-PER-032.1`, `REQ-PER-032.4`).
     */
    suspend fun runMeasurementProtocol() {
        val stabSec = uiState.value.stabilizationDurationSec
        for (sec in stabSec downTo 1) {
            uiState.update { it.copy(remainingSec = sec) }
            delay(PROTOCOL_TICK_MS)
        }

        val targetSec = uiState.value.durationSec
        bufferedBeats.clear()
        uiState.update {
            it.copy(
                phase = MorningHrvPhase.MEASURING,
                remainingSec = targetSec,
                extensionElapsedSec = 0,
                estimatedExtensionRemainingSec = null,
                beatCount = 0
            )
        }

        for (sec in targetSec downTo 1) {
            uiState.update { it.copy(remainingSec = sec) }
            delay(PROTOCOL_TICK_MS)
        }

        evaluatePostMeasuringAndFinalize(targetSec)
    }

    private suspend fun evaluatePostMeasuringAndFinalize(targetSec: Int) {
        val initialBeats = bufferedBeats.toList()
        val initialEval = if (initialBeats.isNotEmpty() && uiState.value.isRrStreamAvailable) {
            artifactFilter.filterBidirectionalBeats(initialBeats)
        } else {
            null
        }
        if (initialEval != null && initialEval.artifactRatePercent > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT) {
            runAdaptiveExtensionLoop(targetSec, initialEval)
        } else {
            onComplete(targetSec)
        }
    }

    /**
     * Runs the 1-Hz bidirectional artifact re-evaluation loop up to `+60 s`, updating the live
     * minimum expected remaining extension time (`~Xs`) each second, exiting early once the rate
     * drops strictly below `4.0%`, or aborting immediately on sensor dropout (`ATT-10004`, `ATT-10096`).
     */
    private suspend fun runAdaptiveExtensionLoop(
        targetSec: Int,
        initialEval: FilterResult
    ) {
        enterExtendingState(targetSec, initialEval)

        var extSec = 0
        var completedDurationSec: Int? = null
        var keepExtending = true
        while (keepExtending && extSec < MorningHrvCheckViewModel.MAX_EXTENSION_SEC) {
            extSec++
            delay(PROTOCOL_TICK_MS)
            val stateNow = uiState.value
            if (stateNow.phase != MorningHrvPhase.EXTENDING) {
                keepExtending = false
            } else if (!stateNow.isRrStreamAvailable) {
                abortOnSensorDropout(hrSensorStillAvailable = hasActiveHrSensorInRepo())
                keepExtending = false
            } else if (evaluateExtensionTick(targetSec, extSec, stateNow.currentHeartRateBpm)) {
                completedDurationSec = targetSec + extSec
                keepExtending = false
            }
        }

        val finalDuration = completedDurationSec
            ?: if (keepExtending && uiState.value.phase == MorningHrvPhase.EXTENDING) {
                targetSec + MorningHrvCheckViewModel.MAX_EXTENSION_SEC
            } else {
                null
            }
        if (finalDuration != null) {
            onComplete(finalDuration)
        }
    }

    private fun enterExtendingState(targetSec: Int, initialEval: FilterResult) {
        val initialEstRemainingSec = computeEstimatedExtensionRemainingSec(
            beatCount = initialEval.totalCount,
            artifactCount = initialEval.artifactCount,
            currentHeartRateBpm = uiState.value.currentHeartRateBpm,
            elapsedMeasuringSec = targetSec,
            extensionElapsedSec = 0,
            maxExtensionSec = MorningHrvCheckViewModel.MAX_EXTENSION_SEC
        )
        uiState.update {
            it.copy(
                phase = MorningHrvPhase.EXTENDING,
                remainingSec = 0,
                extensionElapsedSec = 0,
                maxExtensionSec = MorningHrvCheckViewModel.MAX_EXTENSION_SEC,
                estimatedExtensionRemainingSec = initialEstRemainingSec,
                artifactRatePct = initialEval.artifactRatePercent,
                highArtifactWarning = initialEval.artifactRatePercent > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
            )
        }
    }

    private fun evaluateExtensionTick(targetSec: Int, extSec: Int, currentHeartRateBpm: Int?): Boolean {
        val eval = artifactFilter.filterBidirectionalBeats(bufferedBeats.toList())
        val ratePct = eval.artifactRatePercent
        val estRemainingSec = computeEstimatedExtensionRemainingSec(
            beatCount = eval.totalCount,
            artifactCount = eval.artifactCount,
            currentHeartRateBpm = currentHeartRateBpm,
            elapsedMeasuringSec = targetSec + extSec,
            extensionElapsedSec = extSec,
            maxExtensionSec = MorningHrvCheckViewModel.MAX_EXTENSION_SEC
        )
        uiState.update {
            if (it.phase != MorningHrvPhase.EXTENDING) {
                it
            } else {
                it.copy(
                    extensionElapsedSec = extSec,
                    estimatedExtensionRemainingSec = estRemainingSec,
                    artifactRatePct = ratePct,
                    highArtifactWarning = ratePct > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
                )
            }
        }
        return ratePct < MorningHrvCheckViewModel.EXTENSION_TARGET_ARTIFACT_PCT
    }

    /**
     * Buffers an incoming RR/PPI beat during [MorningHrvPhase.MEASURING] and evaluates the live
     * causal artifact warmup gate (`REQ-PER-032.4`).
     */
    fun handleMeasuringRrBeat(event: RrBeatEvent, hr: Int?, hasValidLiveBeat: Boolean) {
        bufferedBeats.add(event)
        val currentBeats = bufferedBeats.toList()
        val isOptical = currentBeats.any { it.isOpticalPpi }
        val (rate, isHigh) = evaluateLiveCausalArtifactWarning(currentBeats)

        uiState.update {
            it.copy(
                currentHeartRateBpm = hr ?: it.currentHeartRateBpm,
                beatCount = currentBeats.size,
                artifactRatePct = rate,
                highArtifactWarning = isHigh,
                isOpticalPpiSession = isOptical,
                isHrSensorAvailable = if (hasValidLiveBeat) true else it.isHrSensorAvailable,
                isRrStreamAvailable = if (hasValidLiveBeat) true else it.isRrStreamAvailable
            )
        }
    }

    private fun evaluateLiveCausalArtifactWarning(
        currentBeats: List<RrBeatEvent>
    ): Pair<Double?, Boolean> {
        val causalResult = artifactFilter.filterLiveCausal(currentBeats)
        if (causalResult.totalCount <= 0) {
            return Pair(uiState.value.artifactRatePct, uiState.value.highArtifactWarning)
        }
        val pct = causalResult.artifactRatePercent
        val evaluatedInputCount = causalResult.inputArtifactFlags.size.takeIf { it > 0 }
            ?: causalResult.totalCount
        val flaggedInputCount = if (causalResult.inputArtifactFlags.isNotEmpty()) {
            causalResult.inputArtifactFlags.count { it != RrBeatEvent.ARTIFACT_NORMAL }
        } else {
            causalResult.artifactCount
        }
        val meetsWarmupGate = evaluatedInputCount >= MorningHrvCheckViewModel.LIVE_ARTIFACT_WARNING_MIN_BEATS &&
            flaggedInputCount >= MorningHrvCheckViewModel.LIVE_ARTIFACT_WARNING_MIN_COUNT
        return Pair(pct, meetsWarmupGate && pct > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT)
    }

    /**
     * Buffers an incoming RR/PPI beat during [MorningHrvPhase.EXTENDING] without overwriting the
     * 1-Hz bidirectional [MorningHrvUiState.artifactRatePct].
     */
    fun handleExtendingRrBeat(event: RrBeatEvent, hr: Int?, hasValidLiveBeat: Boolean) {
        bufferedBeats.add(event)
        val currentBeats = bufferedBeats.toList()
        val isOptical = currentBeats.any { it.isOpticalPpi }
        uiState.update {
            it.copy(
                currentHeartRateBpm = hr ?: it.currentHeartRateBpm,
                beatCount = currentBeats.size,
                isOpticalPpiSession = isOptical,
                isHrSensorAvailable = if (hasValidLiveBeat) true else it.isHrSensorAvailable,
                isRrStreamAvailable = if (hasValidLiveBeat) true else it.isRrStreamAvailable
            )
        }
    }

    /**
     * Aborts an active adaptive extension when the RR/PPI stream stalls or disconnects, resetting
     * state to `READY` with a clear localized dropout message (`REQ-PER-032.4`).
     */
    fun abortOnSensorDropout(hrSensorStillAvailable: Boolean) {
        val previousState = uiState.getAndUpdate { current ->
            if (current.phase != MorningHrvPhase.EXTENDING) {
                current
            } else {
                current.copy(
                    phase = MorningHrvPhase.READY,
                    remainingSec = 0,
                    extensionElapsedSec = 0,
                    estimatedExtensionRemainingSec = null,
                    beatCount = 0,
                    artifactRatePct = null,
                    highArtifactWarning = false,
                    isHrSensorAvailable = hrSensorStillAvailable,
                    isRrStreamAvailable = false,
                    currentHeartRateBpm = if (hrSensorStillAvailable) current.currentHeartRateBpm else null,
                    isOpticalPpiSession = false,
                    signalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
                    signalQualityResult = null,
                    computedEntry = null,
                    readinessResult = null,
                    savedEntryId = null,
                    isSaved = false,
                    isAutoSaved = false,
                    errorMessageResId = R.string.morning_hrv_extension_aborted_dropout,
                    errorMessage = "Sensor signal lost during extension. Check heart rate sensor contact and try again."
                )
            }
        }
        if (previousState.phase == MorningHrvPhase.EXTENDING) {
            onAbortCleanup(previousState)
        }
    }
}
