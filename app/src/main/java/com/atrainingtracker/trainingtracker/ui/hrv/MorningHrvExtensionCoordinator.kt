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
import com.atrainingtracker.banalservice.devices.hrv.LiveCausalSummary
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

private const val PROTOCOL_TICK_MS = 1_000L

/**
 * Coordinates the Morning HRV countdown protocol (`STABILIZING` -> `MEASURING`), live causal
 * beat buffering, and the ATT-10004 adaptive auto-extension phase (`EXTENDING`) when the nominal
 * window finishes with a bidirectional artifact rate above
 * [MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT] (`REQ-PER-032.1`, `REQ-PER-032.4`).
 */
internal class MorningHrvExtensionCoordinator(
    private val uiState: MutableStateFlow<MorningHrvUiState>,
    private val artifactFilter: RrArtifactFilter,
    private val hasActiveHrSensorInRepo: () -> Boolean,
    private val onComplete: suspend (recordedDurationSec: Int) -> Unit,
    private val onAbortCleanup: (previousState: MorningHrvUiState) -> Unit
) {
    private val beatsLock = Any()
    private val bufferedBeats = ArrayList<RrBeatEvent>()
    private var hasOpticalBeat = false
    private val liveCausalTracker = artifactFilter.newLiveCausalTracker()

    /** Atomically resets buffered beats, optical flag, and incremental live causal state. */
    fun clearBeats() = synchronized(beatsLock) {
        bufferedBeats.clear()
        hasOpticalBeat = false
        liveCausalTracker.reset()
    }

    /** Returns an immutable snapshot of all currently buffered RR/PPI beats. */
    fun snapshotBeats(): List<RrBeatEvent> = synchronized(beatsLock) {
        ArrayList(bufferedBeats)
    }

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
        clearBeats()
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
        val initialBeats = snapshotBeats()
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
        val eval = artifactFilter.filterBidirectionalBeats(snapshotBeats())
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
     * causal artifact warmup gate in O(1) bounded work (`REQ-PER-032.4`, `REQ-HRV-060.2`).
     */
    fun handleMeasuringRrBeat(event: RrBeatEvent, hr: Int?, hasValidLiveBeat: Boolean) {
        val (count, isOptical, summary) = synchronized(beatsLock) {
            bufferedBeats.add(event)
            if (event.isOpticalPpi) hasOpticalBeat = true
            Triple(bufferedBeats.size, hasOpticalBeat, liveCausalTracker.onBeat(event))
        }
        val liveWarning = summary?.let { evaluateLiveCausalWarning(it) }

        uiState.update {
            if (it.phase != MorningHrvPhase.MEASURING) {
                it
            } else {
                it.copy(
                    currentHeartRateBpm = hr ?: it.currentHeartRateBpm,
                    beatCount = count,
                    artifactRatePct = liveWarning?.first ?: it.artifactRatePct,
                    highArtifactWarning = liveWarning?.second ?: it.highArtifactWarning,
                    isOpticalPpiSession = isOptical,
                    isHrSensorAvailable = if (hasValidLiveBeat) true else it.isHrSensorAvailable,
                    isRrStreamAvailable = if (hasValidLiveBeat) true else it.isRrStreamAvailable
                )
            }
        }
    }

    private fun evaluateLiveCausalWarning(summary: LiveCausalSummary): Pair<Double, Boolean> {
        val meetsWarmupGate =
            summary.evaluatedInputCount >= MorningHrvCheckViewModel.LIVE_ARTIFACT_WARNING_MIN_BEATS &&
                summary.flaggedInputCount >= MorningHrvCheckViewModel.LIVE_ARTIFACT_WARNING_MIN_COUNT
        return Pair(
            summary.artifactRatePercent,
            meetsWarmupGate && summary.artifactRatePercent > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
        )
    }

    /**
     * Buffers an incoming RR/PPI beat during [MorningHrvPhase.EXTENDING] without overwriting the
     * 1-Hz bidirectional [MorningHrvUiState.artifactRatePct] (`REQ-HRV-060.2`).
     */
    fun handleExtendingRrBeat(event: RrBeatEvent, hr: Int?, hasValidLiveBeat: Boolean) {
        val (count, isOptical) = synchronized(beatsLock) {
            bufferedBeats.add(event)
            if (event.isOpticalPpi) hasOpticalBeat = true
            bufferedBeats.size to hasOpticalBeat
        }
        uiState.update {
            if (it.phase != MorningHrvPhase.EXTENDING) {
                it
            } else {
                it.copy(
                    currentHeartRateBpm = hr ?: it.currentHeartRateBpm,
                    beatCount = count,
                    isOpticalPpiSession = isOptical,
                    isHrSensorAvailable = if (hasValidLiveBeat) true else it.isHrSensorAvailable,
                    isRrStreamAvailable = if (hasValidLiveBeat) true else it.isRrStreamAvailable
                )
            }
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
                    errorMessage = null
                )
            }
        }
        if (previousState.phase == MorningHrvPhase.EXTENDING) {
            onAbortCleanup(previousState)
        }
    }
}
