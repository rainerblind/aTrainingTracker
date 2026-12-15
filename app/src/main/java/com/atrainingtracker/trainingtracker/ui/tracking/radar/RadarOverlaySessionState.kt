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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig

private const val RADAR_BELOW_HEADER_Z_INDEX = 1.2f

/**
 * Transient ghost marker descriptor for a close-range (`<= 18 m`) tracked vehicle that just
 * disappeared from the radar target list (passed the rider) and glides cleanly off the top screen
 * edge over ~250 ms before removal (`ATT-10550`, `REQ-TRK-089.1`, `REQ-TRK-098.2`).
 */
data class RadarPassingExitTarget(
    val target: RadarTarget,
    val maxRangeMeters: Float,
    val has2DLateralData: Boolean,
    val exitId: Long
)

/**
 * Stabilized overlay session snapshot shared between below-header Smart Overlay chrome
 * (badge pill + 2D lane guides) and the root-level vehicle travel layer so monotonic
 * 140m/175m range latching, threat-level hysteresis, and pass-out exit animations stay
 * synchronized (`ATT-10549`, `ATT-10550`).
 */
data class RadarOverlaySessionState(
    val effectiveRadarState: RadarState,
    val maxRangeMeters: Float,
    val isConnected: Boolean,
    val hasActiveThreats: Boolean,
    val isClear: Boolean,
    val has2DLateralData: Boolean,
    val passingExitTargets: List<RadarPassingExitTarget> = emptyList(),
    val onPassingExitFinished: (Long) -> Unit = {}
)

/**
 * Remembers plain non-Compose range-latch, threat-hysteresis, and pass-out exit sessions and
 * computes the current [RadarOverlaySessionState] without writing Compose snapshot state during
 * composition.
 */
@Composable
fun rememberRadarOverlaySessionState(
    radarState: RadarState,
    isSmartOverlay: Boolean
): RadarOverlaySessionState {
    val isConnected = radarState.connectionState == RadarConnectionState.CONNECTED
    val hasActiveThreats = isConnected &&
        (radarState.targets.isNotEmpty() || radarState.overallThreatLevel != ThreatLevel.NONE)
    val isClear = isConnected && !hasActiveThreats
    val rangeLatchSession = remember { RadarRangeLatchSession() }
    val maxRangeMeters = remember(radarState) { rangeLatchSession.resolve(radarState) }
    val threatHysteresisSession = remember { RadarThreatHysteresisSession() }
    val effectiveRadarState = remember(radarState, isConnected, isSmartOverlay) {
        if (isConnected && isSmartOverlay) {
            threatHysteresisSession.stabilize(radarState)
        } else {
            threatHysteresisSession.reset()
            radarState
        }
    }
    val has2DLateralData = remember(effectiveRadarState, isSmartOverlay) {
        isSmartOverlay && RadarOverlayMath.hasFullScreen2DLateralData(effectiveRadarState)
    }
    val passOutSession = remember { RadarPassOutExitSession() }
    var passOutRevision by remember { mutableLongStateOf(0L) }
    val passingExitTargets = remember(
        effectiveRadarState,
        maxRangeMeters,
        has2DLateralData,
        isConnected,
        isSmartOverlay,
        passOutRevision
    ) {
        passOutSession.update(
            radarState = effectiveRadarState,
            maxRangeMeters = maxRangeMeters,
            has2DLateralData = has2DLateralData,
            isConnected = isConnected,
            isSmartOverlay = isSmartOverlay
        )
    }
    val onPassingExitFinished = remember(passOutSession) {
        { exitId: Long ->
            if (passOutSession.completeExit(exitId)) {
                passOutRevision++
            }
        }
    }
    return RadarOverlaySessionState(
        effectiveRadarState = effectiveRadarState,
        maxRangeMeters = maxRangeMeters,
        isConnected = isConnected,
        hasActiveThreats = hasActiveThreats,
        isClear = isClear,
        has2DLateralData = has2DLateralData,
        passingExitTargets = passingExitTargets,
        onPassingExitFinished = onPassingExitFinished
    )
}

/** Resolves whether [tuningConfig] selects Smart Overlay mode (including legacy FULL_SCREEN). */
internal fun isSmartRadarOverlayEnabled(tuningConfig: TuningConfig): Boolean =
    tuningConfig.radarOverlayMode == RadarOverlayMode.SMART_OVERLAY ||
        tuningConfig.radarEdgeSide == RadarEdgeSide.FULL_SCREEN

/** Resolves preferred Left/Right screen edge from [tuningConfig], defaulting legacy FULL_SCREEN to RIGHT. */
internal fun resolvePreferredRadarEdgeSide(tuningConfig: TuningConfig): RadarEdgeSide =
    if (tuningConfig.radarEdgeSide == RadarEdgeSide.LEFT) RadarEdgeSide.LEFT else RadarEdgeSide.RIGHT

/**
 * Below-header radar overlay host mounted inside [TrackingTabsScreen]'s pager `Box`:
 * renders `RadarStatusBadgePill` + 2D `RadarFullScreenLaneGuides` in Smart Overlay mode
 * (with vehicles hoisted to the screen root) or `RadarVerticalRail` in Compact Strip mode (`ATT-10549`).
 */
@Composable
internal fun BoxScope.RadarBelowHeaderOverlayHost(
    isRadarActive: Boolean,
    radarState: RadarState,
    tuningConfig: TuningConfig,
    sessionState: RadarOverlaySessionState,
    onBadgeClick: () -> Unit
) {
    if (!isRadarActive) return
    val isSmartOverlay = isSmartRadarOverlayEnabled(tuningConfig)
    val preferredEdgeSide = resolvePreferredRadarEdgeSide(tuningConfig)
    val overlayAlignment = when {
        isSmartOverlay -> Alignment.Center
        preferredEdgeSide == RadarEdgeSide.LEFT -> Alignment.CenterStart
        else -> Alignment.CenterEnd
    }
    RadarEdgeOverlay(
        radarState = radarState,
        edgeSide = preferredEdgeSide,
        clearMode = tuningConfig.radarClearMode,
        trafficOrientation = tuningConfig.radarTrafficOrientation,
        fullScreenMarkerStyle = tuningConfig.radarFullScreenMarkerStyle,
        overlayMode = if (isSmartOverlay) RadarOverlayMode.SMART_OVERLAY else RadarOverlayMode.COMPACT_STRIP,
        onBadgeClick = onBadgeClick,
        renderSmartOverlayVehicles = false,
        sessionState = sessionState,
        modifier = Modifier
            .align(overlayAlignment)
            .then(if (isSmartOverlay) Modifier.fillMaxSize() else Modifier.fillMaxHeight())
            .zIndex(RADAR_BELOW_HEADER_Z_INDEX)
    )
}

/**
 * Plain non-Compose session tracker applying [RadarOverlayMath.resolveLatchedRailMaxRange] across
 * incoming [RadarState] frames so the rail scale never shrinks mid-approach (REQ-TRK-073.1, ATT-8726).
 */
private class RadarRangeLatchSession {
    private var latchedMaxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS

    fun resolve(radarState: RadarState): Float {
        val next = RadarOverlayMath.resolveLatchedRailMaxRange(
            previousMaxRangeMeters = latchedMaxRangeMeters,
            radarState = radarState
        )
        latchedMaxRangeMeters = next
        return next
    }
}

/**
 * Plain non-Compose session tracker applying [RadarOverlayMath.stepThreatHysteresis] per active
 * targetId across incoming [RadarState] frames while pruning departed targets (REQ-TRK-089.2).
 */
private class RadarThreatHysteresisSession {
    private var states: Map<Int, RadarOverlayMath.ThreatHysteresisState> = emptyMap()

    fun reset() {
        states = emptyMap()
    }

    fun stabilize(radarState: RadarState): RadarState {
        if (radarState.targets.isEmpty()) {
            states = emptyMap()
            return radarState
        }
        val nextStates = HashMap<Int, RadarOverlayMath.ThreatHysteresisState>(radarState.targets.size)
        var anyTargetChanged = false
        val stabilizedTargets = radarState.targets.map { target ->
            val stepped = RadarOverlayMath.stepThreatHysteresis(
                previous = states[target.targetId],
                incoming = target.threatLevel
            )
            nextStates[target.targetId] = stepped
            if (stepped.displayed == target.threatLevel) {
                target
            } else {
                anyTargetChanged = true
                target.copy(threatLevel = stepped.displayed)
            }
        }
        states = nextStates

        val stabilizedOverall = when {
            stabilizedTargets.any { it.threatLevel == ThreatLevel.FAST_APPROACHING } -> ThreatLevel.FAST_APPROACHING
            stabilizedTargets.any { it.threatLevel == ThreatLevel.APPROACHING } -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        }
        return if (!anyTargetChanged && stabilizedOverall == radarState.overallThreatLevel) {
            radarState
        } else {
            radarState.copy(
                overallThreatLevel = stabilizedOverall,
                targets = stabilizedTargets
            )
        }
    }
}

/**
 * Plain non-Compose session tracker managing short-lived (`~250 ms`) ghost pass-out exits strictly
 * for tracked Smart Overlay targets disappearing after closing to `<= 18 m` (`ATT-10550`):
 * - Distant departures (`> 18 m`, e.g., turning off onto a side street) clear immediately.
 * - Disconnects or switching away from Smart Overlay clear all active ghost exits immediately.
 * - Re-appearance of an active target with the same `targetId` evicts any in-flight ghost for that
 *   ID immediately to prevent duplicate semantics nodes or stale ghost leaks.
 */
internal class RadarPassOutExitSession {
    private var previousActiveTargets: Map<Int, RadarTarget> = emptyMap()
    private var previousMaxRangeMeters: Float = RadarOverlayMath.MAX_RADAR_RANGE_METERS
    private var previousHas2DLateralData: Boolean = false
    private val activeExits: LinkedHashMap<Int, RadarPassingExitTarget> = linkedMapOf()
    private var nextExitId: Long = 0L

    fun reset() {
        previousActiveTargets = emptyMap()
        previousMaxRangeMeters = RadarOverlayMath.MAX_RADAR_RANGE_METERS
        previousHas2DLateralData = false
        activeExits.clear()
    }

    fun update(
        radarState: RadarState,
        maxRangeMeters: Float,
        has2DLateralData: Boolean,
        isConnected: Boolean,
        isSmartOverlay: Boolean
    ): List<RadarPassingExitTarget> {
        if (!isConnected || !isSmartOverlay) {
            reset()
            return emptyList()
        }
        val currentById = LinkedHashMap<Int, RadarTarget>(radarState.targets.size)
        for (target in radarState.targets) {
            currentById[target.targetId] = target
            activeExits.remove(target.targetId)
        }
        for ((prevId, prevTarget) in previousActiveTargets) {
            if (!currentById.containsKey(prevId) && RadarOverlayMath.shouldTriggerPassOutExit(prevTarget.rangeMeters)) {
                activeExits[prevId] = RadarPassingExitTarget(
                    target = prevTarget,
                    maxRangeMeters = previousMaxRangeMeters,
                    has2DLateralData = previousHas2DLateralData,
                    exitId = ++nextExitId
                )
            }
        }
        previousActiveTargets = currentById
        if (currentById.isNotEmpty()) {
            previousMaxRangeMeters = maxRangeMeters
            previousHas2DLateralData = has2DLateralData
        }
        return if (activeExits.isEmpty()) emptyList() else activeExits.values.toList()
    }

    fun completeExit(exitId: Long): Boolean {
        val iterator = activeExits.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.exitId == exitId) {
                iterator.remove()
                return true
            }
        }
        return false
    }
}
