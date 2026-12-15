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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig

private const val RADAR_BELOW_HEADER_Z_INDEX = 1.2f

/**
 * Stabilized overlay session snapshot shared between below-header Smart Overlay chrome
 * (badge pill + 2D lane guides) and the root-level vehicle travel layer so monotonic
 * 140m/175m range latching and threat-level hysteresis stay synchronized (`ATT-10549`).
 */
data class RadarOverlaySessionState(
    val effectiveRadarState: RadarState,
    val maxRangeMeters: Float,
    val isConnected: Boolean,
    val hasActiveThreats: Boolean,
    val isClear: Boolean,
    val has2DLateralData: Boolean
)

/**
 * Remembers plain non-Compose range-latch and threat-hysteresis sessions and computes the
 * current [RadarOverlaySessionState] without writing Compose snapshot state during composition.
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
    return RadarOverlaySessionState(
        effectiveRadarState = effectiveRadarState,
        maxRangeMeters = maxRangeMeters,
        isConnected = isConnected,
        hasActiveThreats = hasActiveThreats,
        isClear = isClear,
        has2DLateralData = has2DLateralData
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
