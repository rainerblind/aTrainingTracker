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

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.SmartRadarLightEngine
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.delay

/**
 * Hoisted 100% touch-transparent Smart Overlay vehicle travel layer spanning the full edge-to-edge
 * screen root without `.navigationBarsPadding()` so approaching vehicles emerge from the true bottom
 * screen edge and glide above the tracking header until exiting past `y = 0` (`ATT-10549`, `REQ-TRK-089.1`).
 */
@Composable
fun RadarSmartOverlayVehicleLayer(
    sessionState: RadarOverlaySessionState,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    modifier: Modifier = Modifier,
    vehicleStyle: RadarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
    isNightOrTunnel: Boolean? = null
) {
    val hasVisibleMarkers = sessionState.hasActiveThreats ||
        sessionState.hasStandstillHeldTargets ||
        sessionState.passingExitTargets.isNotEmpty() ||
        sessionState.fadingOutGhosts.isNotEmpty()
    if (!sessionState.isConnected || !hasVisibleMarkers) {
        return
    }
    val engineNightOrTunnel by SmartRadarLightEngine.isDarkEnvironmentFlow.collectAsState()
    val effectiveNightOrTunnel = isNightOrTunnel ?: engineNightOrTunnel
    RadarFullScreenThreatOverlay(
        radarState = sessionState.effectiveRadarState,
        maxRangeMeters = sessionState.maxRangeMeters,
        has2DLateralData = sessionState.has2DLateralData,
        preferredEdgeSide = preferredEdgeSide,
        trafficOrientation = trafficOrientation,
        passingExitTargets = sessionState.passingExitTargets,
        onPassingExitFinished = sessionState.onPassingExitFinished,
        longitudinalCoastSession = sessionState.longitudinalCoastSession,
        coastFrameClockMsState = sessionState.coastFrameClockMsState,
        vehicleStyle = vehicleStyle,
        isNightOrTunnel = effectiveNightOrTunnel,
        standstillHeldTargetIds = sessionState.standstillHeldTargetIds,
        fadingOutGhosts = sessionState.fadingOutGhosts,
        presenceEnvelopeSession = sessionState.presenceEnvelopeSession,
        presenceFrameClockMsState = sessionState.presenceFrameClockMsState,
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    )
}

/**
 * Live rearview radar vertical edge overlay across all Tracking tabs (REQ-TRK-062).
 *
 * Invariants:
 * - Touch pass-through: The outer container and vertical rail do NOT attach click or pointer listeners,
 *   allowing unhindered HorizontalPager paging, Live Map pan/zoom, and system edge back gestures (REQ-TRK-062.3).
 * - Only the top compact status badge pill (rendered strictly while [RadarConnectionState.CONNECTED]
 *   with active threats) consumes tap events for radar light/snooze quick-switch (REQ-TRK-062.3/.4).
 * - Clear-road status suppresses [RadarStatusBadgePill] completely (including snoozed clear) and guards
 *   top vertical spacers on badge visibility so [RadarVerticalRail] does not shift downward (REQ-TRK-062.3).
 * - Non-connected states ([RadarConnectionState.DISCONNECTED_ERROR], [RadarConnectionState.DISCONNECTED],
 *   [RadarConnectionState.CONNECTING]) reset monotonic range-latch / hysteresis sessions and suppress all
 *   overlay and badge rendering (REQ-TRK-062.4, ATT-10428).
 */
@Composable
fun RadarEdgeOverlay(
    radarState: RadarState,
    edgeSide: RadarEdgeSide = RadarEdgeSide.RIGHT,
    trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
    modifier: Modifier = Modifier,
    onBadgeClick: () -> Unit = {},
    overlayMode: RadarOverlayMode = if (edgeSide == RadarEdgeSide.FULL_SCREEN) {
        RadarOverlayMode.SMART_OVERLAY
    } else {
        RadarOverlayMode.COMPACT_STRIP
    },
    renderSmartOverlayVehicles: Boolean = true,
    sessionState: RadarOverlaySessionState? = null,
    vehicleStyle: RadarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
    isNightOrTunnel: Boolean? = null,
    isRiderStandstill: Boolean = false
) {
    val isSmartOverlay = overlayMode == RadarOverlayMode.SMART_OVERLAY || edgeSide == RadarEdgeSide.FULL_SCREEN
    val preferredEdgeSide = if (edgeSide == RadarEdgeSide.LEFT) RadarEdgeSide.LEFT else RadarEdgeSide.RIGHT
    val resolvedSession = sessionState ?: rememberRadarOverlaySessionState(
        radarState = radarState,
        isSmartOverlay = isSmartOverlay,
        isRiderStandstill = isRiderStandstill
    )

    if (!resolvedSession.isConnected) return

    if (isSmartOverlay) {
        val engineNightOrTunnel by SmartRadarLightEngine.isDarkEnvironmentFlow.collectAsState()
        val effectiveNightOrTunnel = isNightOrTunnel ?: engineNightOrTunnel
        SmartRadarEdgeOverlayContent(
            sessionState = resolvedSession,
            preferredEdgeSide = preferredEdgeSide,
            trafficOrientation = trafficOrientation,
            renderVehicles = renderSmartOverlayVehicles,
            vehicleStyle = vehicleStyle,
            isNightOrTunnel = effectiveNightOrTunnel,
            onBadgeClick = onBadgeClick,
            modifier = modifier
        )
    } else {
        CompactStripRadarEdgeOverlayContent(
            radarState = resolvedSession.effectiveRadarState,
            maxRangeMeters = resolvedSession.maxRangeMeters,
            hasActiveThreats = resolvedSession.hasActiveThreats,
            isClear = resolvedSession.isClear,
            edgeSide = edgeSide,
            trafficOrientation = trafficOrientation,
            onBadgeClick = onBadgeClick,
            longitudinalCoastSession = resolvedSession.longitudinalCoastSession,
            coastFrameClockMsState = resolvedSession.coastFrameClockMsState,
            standstillHeldTargetIds = resolvedSession.standstillHeldTargetIds,
            hasStandstillHeldTargets = resolvedSession.hasStandstillHeldTargets,
            fadingOutGhosts = resolvedSession.fadingOutGhosts,
            presenceEnvelopeSession = resolvedSession.presenceEnvelopeSession,
            presenceFrameClockMsState = resolvedSession.presenceFrameClockMsState,
            modifier = modifier
        )
    }
}

private fun badgeRadarStateForActiveThreats(
    radarState: RadarState,
    standstillHeldTargetIds: Set<Int>
): RadarState = if (standstillHeldTargetIds.isEmpty()) {
    radarState
} else {
    radarState.copy(targets = radarState.targets.filter { it.targetId !in standstillHeldTargetIds })
}

@Composable
private fun SmartRadarEdgeOverlayContent(
    sessionState: RadarOverlaySessionState,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    renderVehicles: Boolean,
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    isNightOrTunnel: Boolean,
    onBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fullScreenRadarState = sessionState.effectiveRadarState
    val hasActiveThreats = sessionState.hasActiveThreats
    val hasVisibleVehicles = hasActiveThreats ||
        sessionState.hasStandstillHeldTargets ||
        sessionState.passingExitTargets.isNotEmpty() ||
        sessionState.fadingOutGhosts.isNotEmpty()
    val has2DLateralData = sessionState.has2DLateralData
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("RadarEdgeOverlay")
    ) {
        if (renderVehicles && hasVisibleVehicles) {
            RadarFullScreenThreatOverlay(
                radarState = fullScreenRadarState,
                maxRangeMeters = sessionState.maxRangeMeters,
                has2DLateralData = has2DLateralData,
                preferredEdgeSide = preferredEdgeSide,
                trafficOrientation = trafficOrientation,
                passingExitTargets = sessionState.passingExitTargets,
                onPassingExitFinished = sessionState.onPassingExitFinished,
                longitudinalCoastSession = sessionState.longitudinalCoastSession,
                coastFrameClockMsState = sessionState.coastFrameClockMsState,
                vehicleStyle = vehicleStyle,
                isNightOrTunnel = isNightOrTunnel,
                standstillHeldTargetIds = sessionState.standstillHeldTargetIds,
                fadingOutGhosts = sessionState.fadingOutGhosts,
                presenceEnvelopeSession = sessionState.presenceEnvelopeSession,
                presenceFrameClockMsState = sessionState.presenceFrameClockMsState,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            )
        }
        if (hasActiveThreats) {
            // On 1D RIGHT edge, place pill at TopStart so right-edge capsules never collide (ATT-9815).
            val alignBadgeTopStart = !has2DLateralData && preferredEdgeSide == RadarEdgeSide.RIGHT
            RadarStatusBadgePill(
                radarState = badgeRadarStateForActiveThreats(
                    fullScreenRadarState,
                    sessionState.standstillHeldTargetIds
                ),
                isFullScreen = true,
                pulseAlphaProvider = { 1.0f },
                onClick = onBadgeClick,
                modifier = Modifier
                    .align(if (alignBadgeTopStart) Alignment.TopStart else Alignment.TopEnd)
                    .padding(
                        top = 8.dp,
                        start = if (alignBadgeTopStart) 8.dp else 0.dp,
                        end = if (alignBadgeTopStart) 0.dp else 8.dp
                    )
            )
        }
    }
}

private const val AUTO_HIDE_CLEAR_DELAY_MS = 3000L
private const val AUTO_HIDE_FADE_DURATION_MS = 300

@Composable
private fun rememberAutoHideRailAlpha(isClear: Boolean): Float {
    var isAutoHideActive by remember { mutableStateOf(false) }
    LaunchedEffect(isClear) {
        isAutoHideActive = false
        if (isClear) {
            delay(AUTO_HIDE_CLEAR_DELAY_MS)
            isAutoHideActive = true
        }
    }
    val shouldHide = isClear && isAutoHideActive
    val railAlpha by animateFloatAsState(
        targetValue = if (shouldHide) 0f else 1f,
        animationSpec = if (shouldHide) tween(durationMillis = AUTO_HIDE_FADE_DURATION_MS) else snap(),
        label = "radarRailAlpha"
    )
    return railAlpha
}

@Composable
@Suppress("LongParameterList")
private fun CompactStripRadarEdgeOverlayContent(
    radarState: RadarState,
    maxRangeMeters: Float,
    hasActiveThreats: Boolean,
    isClear: Boolean,
    edgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    onBadgeClick: () -> Unit,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    standstillHeldTargetIds: Set<Int> = emptySet(),
    hasStandstillHeldTargets: Boolean = false,
    fadingOutGhosts: List<RadarFadingGhostTarget> = emptyList(),
    presenceEnvelopeSession: RadarPresenceEnvelopeSession? = null,
    presenceFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val railAlpha = rememberAutoHideRailAlpha(isClear && !hasStandstillHeldTargets)
    val pulseAlphaState: State<Float> = rememberFastThreatPulseAlpha(radarState.overallThreatLevel)
    val has2DData = hasCompactStrip2DData(radarState.targets, fadingOutGhosts)
    val containerWidth = if (has2DData) 30.dp else 24.dp
    val edgeHorizontalAlignment = if (edgeSide == RadarEdgeSide.LEFT) Alignment.Start else Alignment.End

    Column(
        modifier = modifier
            .widthIn(min = containerWidth)
            .fillMaxHeight()
            .navigationBarsPadding()
            .testTag("RadarEdgeOverlay"),
        horizontalAlignment = edgeHorizontalAlignment
    ) {
        if (hasActiveThreats) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.widthIn(min = containerWidth), contentAlignment = Alignment.Center) {
                RadarStatusBadgePill(
                    radarState = badgeRadarStateForActiveThreats(radarState, standstillHeldTargetIds),
                    isFullScreen = false,
                    pulseAlphaProvider = { pulseAlphaState.value },
                    onClick = onBadgeClick
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
        if (railAlpha > 0f) {
            RadarVerticalRail(
                radarState = radarState,
                maxRangeMeters = maxRangeMeters,
                hasActiveThreats = hasActiveThreats,
                isClear = isClear,
                pulseAlpha = pulseAlphaState.value,
                edgeSide = edgeSide,
                trafficOrientation = trafficOrientation,
                longitudinalCoastSession = longitudinalCoastSession,
                coastFrameClockMsState = coastFrameClockMsState,
                standstillHeldTargetIds = standstillHeldTargetIds,
                hasStandstillHeldTargets = hasStandstillHeldTargets,
                fadingOutGhosts = fadingOutGhosts,
                presenceEnvelopeSession = presenceEnvelopeSession,
                presenceFrameClockMsState = presenceFrameClockMsState,
                modifier = Modifier.width(containerWidth).weight(1f).alpha(railAlpha).padding(bottom = 12.dp)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun rememberFastThreatPulseAlpha(threatLevel: ThreatLevel): State<Float> {
    return if (threatLevel == ThreatLevel.FAST_APPROACHING) {
        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(350, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "fastApproachingPulse"
        )
    } else {
        remember { mutableFloatStateOf(1.0f) }
    }
}

@Composable
private fun rememberGhostAlphaProvider(
    ghost: RadarFadingGhostTarget,
    presenceEnvelopeSession: RadarPresenceEnvelopeSession?,
    presenceFrameClockMsState: State<Long>?
): () -> Float = remember(ghost, presenceEnvelopeSession, presenceFrameClockMsState) {
    {
        val clockMs = presenceFrameClockMsState?.value ?: presenceEnvelopeSession?.currentFrameClockMs ?: 0L
        presenceEnvelopeSession?.evaluateGhostAlpha(ghost, clockMs) ?: 0.0f
    }
}

@Composable
private fun rememberActiveAlphaProvider(
    targetId: Int,
    isStandstill: Boolean,
    presenceEnvelopeSession: RadarPresenceEnvelopeSession?,
    presenceFrameClockMsState: State<Long>?
): (() -> Float)? = if (presenceEnvelopeSession != null) {
    remember(targetId, isStandstill, presenceEnvelopeSession, presenceFrameClockMsState) {
        {
            val clockMs = presenceFrameClockMsState?.value ?: presenceEnvelopeSession.currentFrameClockMs
            presenceEnvelopeSession.evaluateActiveAlpha(targetId, isStandstill, clockMs)
        }
    }
} else {
    null
}

@Composable
@Suppress("LongParameterList")
private fun RadarFullScreenGhostMarkers(
    fadingOutGhosts: List<RadarFadingGhostTarget>,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    usableWidthPx: Float,
    usableHeightPx: Float,
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    isNightOrTunnel: Boolean,
    presenceEnvelopeSession: RadarPresenceEnvelopeSession?,
    presenceFrameClockMsState: State<Long>?
) {
    val orderedGhosts = remember(fadingOutGhosts) { fadingOutGhosts.sortedByDescending { it.frozenRangeMeters } }
    orderedGhosts.forEach { ghost ->
        key("ghost_${ghost.ghostId}") {
            RadarTopDownVehicleMarker(
                target = ghost.target,
                maxRangeMeters = ghost.maxRangeMeters,
                has2DLateralData = ghost.has2DLateralData,
                preferredEdgeSide = preferredEdgeSide,
                trafficOrientation = trafficOrientation,
                usableWidthPx = usableWidthPx,
                usableHeightPx = usableHeightPx,
                overrideStartRangeMeters = ghost.frozenRangeMeters,
                vehicleStyle = vehicleStyle,
                isNightOrTunnel = isNightOrTunnel,
                isStandstillHeld = ghost.isStandstillGhost,
                presenceAlphaProvider = rememberGhostAlphaProvider(
                    ghost, presenceEnvelopeSession, presenceFrameClockMsState
                )
            )
        }
    }
}

/**
 * Full-screen vehicle threat overlay rendering approaching vehicles directly on top
 * of the Tracking Screen with 100% touch pass-through (REQ-TRK-062.1/.3, REQ-TRK-089).
 */
@Composable
@Suppress("LongParameterList")
private fun RadarFullScreenThreatOverlay(
    radarState: RadarState,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    passingExitTargets: List<RadarPassingExitTarget> = emptyList(),
    onPassingExitFinished: (Long) -> Unit = {},
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    vehicleStyle: RadarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
    isNightOrTunnel: Boolean = false,
    standstillHeldTargetIds: Set<Int> = emptySet(),
    fadingOutGhosts: List<RadarFadingGhostTarget> = emptyList(),
    presenceEnvelopeSession: RadarPresenceEnvelopeSession? = null,
    presenceFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("RadarFullScreenThreatOverlay")
    ) {
        val usableHeightPx = constraints.maxHeight.toFloat()
        val usableWidthPx = constraints.maxWidth.toFloat()
        RadarFullScreenGhostMarkers(
            fadingOutGhosts, preferredEdgeSide, trafficOrientation, usableWidthPx, usableHeightPx,
            vehicleStyle, isNightOrTunnel, presenceEnvelopeSession, presenceFrameClockMsState
        )
        val orderedTargets = remember(radarState.targets) { radarState.targets.sortedByDescending { it.rangeMeters } }
        orderedTargets.forEach { target ->
            key("active_${target.targetId}") {
                val isStandstill = target.targetId in standstillHeldTargetIds
                RadarTopDownVehicleMarker(
                    target = target,
                    maxRangeMeters = maxRangeMeters,
                    has2DLateralData = has2DLateralData,
                    preferredEdgeSide = preferredEdgeSide,
                    trafficOrientation = trafficOrientation,
                    usableWidthPx = usableWidthPx,
                    usableHeightPx = usableHeightPx,
                    longitudinalCoastSession = longitudinalCoastSession,
                    coastFrameClockMsState = coastFrameClockMsState,
                    vehicleStyle = vehicleStyle,
                    isNightOrTunnel = isNightOrTunnel,
                    isStandstillHeld = isStandstill,
                    presenceAlphaProvider = rememberActiveAlphaProvider(
                        target.targetId, isStandstill, presenceEnvelopeSession, presenceFrameClockMsState
                    )
                )
            }
        }
        passingExitTargets.forEach { exit ->
            key("exit_${exit.exitId}") {
                RadarPassingExitMarkerItem(
                    exit, preferredEdgeSide, trafficOrientation, usableWidthPx, usableHeightPx,
                    vehicleStyle, isNightOrTunnel, onPassingExitFinished
                )
            }
        }
    }
}

@Composable
private fun RadarPassingExitMarkerItem(
    exit: RadarPassingExitTarget,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    usableWidthPx: Float,
    usableHeightPx: Float,
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    isNightOrTunnel: Boolean,
    onPassingExitFinished: (Long) -> Unit
) {
    val exitAnimatable = remember { Animatable(0f) }
    LaunchedEffect(exit.exitId) {
        exitAnimatable.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = RadarOverlayMath.SMART_OVERLAY_PASS_OUT_EXIT_DURATION_MS,
                easing = FastOutLinearInEasing
            )
        )
        onPassingExitFinished(exit.exitId)
    }
    RadarTopDownVehicleMarker(
        target = exit.target,
        maxRangeMeters = exit.maxRangeMeters,
        has2DLateralData = exit.has2DLateralData,
        preferredEdgeSide = preferredEdgeSide,
        trafficOrientation = trafficOrientation,
        usableWidthPx = usableWidthPx,
        usableHeightPx = usableHeightPx,
        exitProgressState = exitAnimatable.asState(),
        exitStyle = exit.exitStyle,
        overrideStartRangeMeters = exit.startRangeMeters,
        vehicleStyle = vehicleStyle,
        isNightOrTunnel = isNightOrTunnel
    )
}

/**
 * Animated vertical/horizontal kinematics state shared across Smart Overlay marker composables so
 * position, calm `380 ms` horizontal tween (`REQ-TRK-105.4`, `ATT-10715`), and decoupled
 * log-derivative scale curves stay frame-locked without composition-phase snapshot writes
 * (`ATT-10607`, `ATT-10631`).
 */
internal class SmartOverlayMarkerMotionState(
    val normalizedY: Float,
    val maxRangeMeters: Float,
    val animatedFractionState: State<Float>,
    val animatedHorizontalFractionState: State<Float>,
    val exitProgressState: State<Float>?,
    val exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP,
    val lateralOffsetMeters: Float? = null,
    val trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND
)

/**
 * Layout/draw-phase [State] projecting a coastable target's 60 fps predicted range onto the
 * logarithmic `[0f..1f]` vertical fraction without causing composition-phase reads (`ATT-10631`).
 */
private class CoastingNormalizedYState(
    private val targetId: Int,
    private val fallbackRangeMeters: Float,
    private val maxRangeMeters: Float,
    private val coastSession: RadarLongitudinalCoastSession,
    private val frameClockMsState: State<Long>
) : State<Float> {
    override val value: Float
        get() {
            val predictedRange = coastSession.evaluateRangeMeters(
                targetId = targetId,
                fallbackRangeMeters = fallbackRangeMeters,
                nowMs = frameClockMsState.value
            )
            return RadarOverlayMath.normalizeRadarRange(predictedRange, maxRangeMeters)
        }
}

/**
 * Shared longitudinal vertical fraction state used by both Smart Overlay and Compact Strip
 * (`REQ-TRK-108.1`–`.4`): evaluates 60 fps constant-velocity coasting + `110 ms` catch-up blend
 * strictly in layout/draw phases for approaching targets, falling back cleanly to the `150 ms`
 * linear tween when speed is `0`, negative, or non-finite.
 */
@Composable
internal fun rememberLongitudinalFractionState(
    target: RadarTarget,
    normalizedY: Float,
    maxRangeMeters: Float,
    label: String,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null
): State<Float> {
    return if (
        longitudinalCoastSession != null &&
        coastFrameClockMsState != null &&
        longitudinalCoastSession.usesCoastPredictor(target.targetId)
    ) {
        remember(
            target.targetId, target.rangeMeters, maxRangeMeters, longitudinalCoastSession, coastFrameClockMsState
        ) {
            CoastingNormalizedYState(
                targetId = target.targetId,
                fallbackRangeMeters = target.rangeMeters,
                maxRangeMeters = maxRangeMeters,
                coastSession = longitudinalCoastSession,
                frameClockMsState = coastFrameClockMsState
            )
        }
    } else {
        animateFloatAsState(
            targetValue = normalizedY,
            animationSpec = tween(
                durationMillis = RadarOverlayMath.FALLBACK_VERTICAL_TWEEN_DURATION_MS,
                easing = LinearEasing
            ),
            label = label
        )
    }
}

@Composable
internal fun rememberSmartOverlayMarkerMotionState(
    target: RadarTarget,
    maxRangeMeters: Float,
    trafficOrientation: RadarTrafficOrientation,
    labelPrefix: String = "smartOverlayTarget",
    exitProgressState: State<Float>? = null,
    exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    overrideStartRangeMeters: Float? = null
): SmartOverlayMarkerMotionState {
    val anchorRange = overrideStartRangeMeters ?: target.rangeMeters
    val normalizedY = RadarOverlayMath.normalizeRadarRange(anchorRange, maxRangeMeters)
    val animatedFractionState = rememberLongitudinalFractionState(
        target = target,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        label = "${labelPrefix}_${target.targetId}_pos",
        longitudinalCoastSession = if (exitProgressState == null) longitudinalCoastSession else null,
        coastFrameClockMsState = if (exitProgressState == null) coastFrameClockMsState else null
    )
    val targetHorizontalFraction = clampRadarHorizontalFraction(
        RadarOverlayMath.calculateFullScreenHorizontalFraction(target, trafficOrientation)
    )
    val animatedHorizontalFractionState = animateFloatAsState(
        targetValue = targetHorizontalFraction,
        animationSpec = tween(RadarOverlayMath.HORIZONTAL_ANIMATION_DURATION_MS, easing = FastOutSlowInEasing),
        label = "${labelPrefix}_${target.targetId}_x"
    )
    return SmartOverlayMarkerMotionState(
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        animatedFractionState = animatedFractionState,
        animatedHorizontalFractionState = animatedHorizontalFractionState,
        exitProgressState = exitProgressState,
        exitStyle = exitStyle,
        lateralOffsetMeters = target.lateralOffsetMeters,
        trafficOrientation = trafficOrientation
    )
}

/**
 * Scales a composable's visual layer around [TransformOrigin.Center] while reporting exact scaled
 * layout bounds to its parent (`ATT-10607`, `REQ-TRK-098.2`), preventing empty vertical gaps above
 * shrunk silhouettes and keeping 60 fps animation reads strictly in layout/draw phases.
 */
internal fun Modifier.scaledGraphicsLayout(
    alphaProvider: () -> Float = { 1.0f },
    scaleProvider: () -> Float
): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val rawScale = scaleProvider()
    val scale = if (rawScale.isFinite() && rawScale > 0f) rawScale else 1.0f
    val scaledWidth = (placeable.width * scale).roundToInt().coerceAtLeast(1)
    val scaledHeight = (placeable.height * scale).roundToInt().coerceAtLeast(1)
    layout(scaledWidth, scaledHeight) {
        val exactDx = (scaledWidth - placeable.width) * 0.5f
        val exactDy = (scaledHeight - placeable.height) * 0.5f
        val dx = exactDx.roundToInt()
        val dy = exactDy.roundToInt()
        placeable.placeWithLayer(dx, dy) {
            translationX = exactDx - dx
            translationY = exactDy - dy
            scaleX = scale
            scaleY = scale
            val rawAlpha = alphaProvider()
            alpha = if (rawAlpha.isFinite()) rawAlpha.coerceIn(0.0f, 1.0f) else 1.0f
            transformOrigin = TransformOrigin.Center
        }
    }
}

@Composable
internal fun rememberSmartOverlayMarkerPlacementModifier(
    motionState: SmartOverlayMarkerMotionState,
    has2DLateralData: Boolean,
    preferredEdgeSide: RadarEdgeSide,
    usableWidthPx: Float,
    usableHeightPx: Float
): Modifier {
    val edgeInsetPx = with(LocalDensity.current) { RadarOverlayMath.SMART_OVERLAY_1D_EDGE_INSET_DP.dp.toPx() }
    return Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val fraction = motionState.animatedFractionState.value.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        val exitProgress = motionState.exitProgressState?.value
        val xFraction = clampRadarHorizontalFraction(motionState.animatedHorizontalFractionState.value)
        val baseXOffsetPx = RadarOverlayMath.calculateSmartOverlayHorizontalOffsetPx(
            horizontalFraction = xFraction,
            has2DLateralData = has2DLateralData,
            preferredEdgeSide = preferredEdgeSide,
            usableWidthPx = usableWidthPx,
            markerWidthPx = placeable.width,
            perspectiveScale = 1.0f,
            edgeInsetPx = edgeInsetPx
        )
        val xOffsetPx = if (exitProgress != null && motionState.exitStyle == RadarExitStyle.LATERAL_FADE_OUT) {
            RadarOverlayExitMath.calculateSmartOverlayLateralExitHorizontalOffsetPx(
                startOffsetPx = baseXOffsetPx,
                exitProgress = exitProgress,
                lateralOffsetMeters = motionState.lateralOffsetMeters,
                trafficOrientation = motionState.trafficOrientation,
                markerWidthPx = placeable.width
            )
        } else {
            baseXOffsetPx
        }
        val yOffsetPx = RadarOverlayMath.resolveSmartOverlayYOffsetPx(
            fraction, motionState.normalizedY, exitProgress, usableHeightPx, placeable.height, motionState.exitStyle
        )
        val exitAlpha = RadarOverlayExitMath.calculateSmartOverlayExitAlpha(motionState.exitStyle, exitProgress)
        layout(placeable.width, placeable.height) {
            if (exitAlpha < 1.0f) {
                placeable.placeRelativeWithLayer(xOffsetPx, yOffsetPx) { alpha = exitAlpha }
            } else {
                placeable.placeRelative(xOffsetPx, yOffsetPx)
            }
        }
    }
}

private fun hasCompactStrip2DData(
    targets: List<RadarTarget>,
    fadingOutGhosts: List<RadarFadingGhostTarget>
): Boolean = targets.any(::is2DCompactTarget) || fadingOutGhosts.any { is2DCompactTarget(it.target) }

private fun is2DCompactTarget(target: RadarTarget): Boolean =
    target.lateralOffsetMeters?.isFinite() == true ||
        target.vehicleSizeCategory != VehicleSizeCategory.UNKNOWN_OR_LIGHT

/**
 * Vertical rail track displaying approaching target dots (REQ-TRK-062.1).
 */
@Composable
@Suppress("LongParameterList")
private fun RadarVerticalRail(
    radarState: RadarState,
    maxRangeMeters: Float,
    hasActiveThreats: Boolean,
    isClear: Boolean,
    pulseAlpha: Float,
    edgeSide: RadarEdgeSide = RadarEdgeSide.RIGHT,
    trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    standstillHeldTargetIds: Set<Int> = emptySet(),
    hasStandstillHeldTargets: Boolean = false,
    fadingOutGhosts: List<RadarFadingGhostTarget> = emptyList(),
    presenceEnvelopeSession: RadarPresenceEnvelopeSession? = null,
    presenceFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val trackWidth = if (hasCompactStrip2DData(radarState.targets, fadingOutGhosts)) {
        RadarOverlayMath.COMPACT_STRIP_TRACK_WIDTH_2D_DP.dp
    } else {
        RadarOverlayMath.COMPACT_STRIP_TRACK_WIDTH_1D_DP.dp
    }
    val trackColor = when {
        isClear || radarState.overallThreatLevel == ThreatLevel.NONE -> TTColor.RadarClearGreen.copy(alpha = 0.25f)
        radarState.overallThreatLevel == ThreatLevel.FAST_APPROACHING -> {
            TTColor.RadarThreatRed.copy(alpha = 0.35f * pulseAlpha)
        }
        else -> TTColor.RadarThreatAmber.copy(alpha = 0.25f)
    }
    val railShape = if (edgeSide == RadarEdgeSide.LEFT) {
        RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    } else {
        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
    }

    Box(modifier = modifier.testTag("RadarVerticalRail"), contentAlignment = Alignment.TopCenter) {
        Box(
            modifier = Modifier
                .width(trackWidth)
                .fillMaxHeight()
                .clip(railShape)
                .background(trackColor)
                .border(width = 1.dp, color = TTColor.RadarRailTrackBorder, shape = railShape)
        )
        if (hasActiveThreats || hasStandstillHeldTargets || fadingOutGhosts.isNotEmpty()) {
            RadarVerticalRailTargetDotsLayer(
                radarState = radarState,
                maxRangeMeters = maxRangeMeters,
                trackWidth = trackWidth,
                trafficOrientation = trafficOrientation,
                longitudinalCoastSession = longitudinalCoastSession,
                coastFrameClockMsState = coastFrameClockMsState,
                standstillHeldTargetIds = standstillHeldTargetIds,
                fadingOutGhosts = fadingOutGhosts,
                presenceEnvelopeSession = presenceEnvelopeSession,
                presenceFrameClockMsState = presenceFrameClockMsState
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun RadarVerticalRailTargetDotsLayer(
    radarState: RadarState,
    maxRangeMeters: Float,
    trackWidth: androidx.compose.ui.unit.Dp,
    trafficOrientation: RadarTrafficOrientation,
    longitudinalCoastSession: RadarLongitudinalCoastSession?,
    coastFrameClockMsState: State<Long>?,
    standstillHeldTargetIds: Set<Int>,
    fadingOutGhosts: List<RadarFadingGhostTarget>,
    presenceEnvelopeSession: RadarPresenceEnvelopeSession?,
    presenceFrameClockMsState: State<Long>?
) {
    BoxWithConstraints(modifier = Modifier.width(trackWidth).fillMaxHeight().padding(vertical = 4.dp)) {
        val usableHeightPx = constraints.maxHeight.toFloat()
        val orderedGhosts = remember(fadingOutGhosts) { fadingOutGhosts.sortedByDescending { it.frozenRangeMeters } }
        orderedGhosts.forEach { ghost ->
            key("ghost_${ghost.ghostId}") {
                RadarVerticalRailTargetDot(
                    target = ghost.target,
                    maxRangeMeters = ghost.maxRangeMeters,
                    trackWidthDp = trackWidth.value,
                    usableHeightPx = usableHeightPx,
                    trafficOrientation = trafficOrientation,
                    overrideRangeMeters = ghost.frozenRangeMeters,
                    isStandstillHeld = ghost.isStandstillGhost,
                    presenceAlphaProvider = rememberGhostAlphaProvider(
                        ghost, presenceEnvelopeSession, presenceFrameClockMsState
                    ),
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
        val orderedTargets = remember(radarState.targets) { radarState.targets.sortedByDescending { it.rangeMeters } }
        orderedTargets.forEach { target ->
            key(target.targetId) {
                val isStandstill = target.targetId in standstillHeldTargetIds
                RadarVerticalRailTargetDot(
                    target = target,
                    maxRangeMeters = maxRangeMeters,
                    trackWidthDp = trackWidth.value,
                    usableHeightPx = usableHeightPx,
                    trafficOrientation = trafficOrientation,
                    longitudinalCoastSession = longitudinalCoastSession,
                    coastFrameClockMsState = coastFrameClockMsState,
                    isStandstillHeld = isStandstill,
                    presenceAlphaProvider = rememberActiveAlphaProvider(
                        target.targetId, isStandstill, presenceEnvelopeSession, presenceFrameClockMsState
                    ),
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }
}

private fun Modifier.verticalRailTargetPlacement(
    usableHeightPx: Float,
    trackWidthDp: Float,
    densityPxPerDp: Float,
    animatedFractionState: State<Float>,
    animatedXOffsetDpState: State<Float>
): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val travelHeightPx = (usableHeightPx - placeable.height.toFloat()).coerceAtLeast(0f)
    val scaledWidthDp = if (densityPxPerDp > 0f) placeable.width / densityPxPerDp else 0f
    val clampedXOffsetDp = RadarOverlayMath.clampCompactStripHorizontalOffsetDp(
        requestedOffsetDp = animatedXOffsetDpState.value,
        scaledMarkerWidthDp = scaledWidthDp,
        trackWidthDp = trackWidthDp
    )
    val offsetPx = calculateVerticalRailTargetOffsetPx(
        animatedFractionState.value, travelHeightPx, clampedXOffsetDp, densityPxPerDp
    )
    layout(placeable.width, placeable.height) {
        placeable.placeRelative(offsetPx.x, offsetPx.y)
    }
}

private fun resolveRailTargetGeometry(category: VehicleSizeCategory) = when (category) {
    VehicleSizeCategory.UNKNOWN_OR_LIGHT -> Triple(10.dp, 10.dp, CircleShape)
    VehicleSizeCategory.CAR -> Triple(14.dp, 14.dp, CircleShape)
    VehicleSizeCategory.TRUCK_OR_BUS -> Triple(20.dp, 12.dp, RoundedCornerShape(4.dp))
}

@Composable
@Suppress("LongParameterList")
private fun RadarVerticalRailTargetDot(
    target: RadarTarget,
    maxRangeMeters: Float,
    trackWidthDp: Float,
    usableHeightPx: Float,
    trafficOrientation: RadarTrafficOrientation,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    overrideRangeMeters: Float? = null,
    isStandstillHeld: Boolean = false,
    presenceAlphaProvider: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val (targetWidthDp, targetHeightDp, targetShape) = resolveRailTargetGeometry(target.vehicleSizeCategory)
    val density = LocalDensity.current
    val effectiveRangeMeters = overrideRangeMeters ?: target.rangeMeters
    val normalizedY = RadarOverlayMath.normalizeRadarRange(effectiveRangeMeters, maxRangeMeters)
    val animatedFractionState = rememberLongitudinalFractionState(
        target, normalizedY, maxRangeMeters, "target_${target.targetId}_pos",
        if (overrideRangeMeters == null) longitudinalCoastSession else null,
        if (overrideRangeMeters == null) coastFrameClockMsState else null
    )
    val targetXOffsetDp = RadarOverlayMath.calculateHorizontalOffsetDp(target, trafficOrientation)
    val animatedXOffsetDpState = animateFloatAsState(
        targetValue = if (targetXOffsetDp.isFinite()) targetXOffsetDp else 0f,
        animationSpec = tween(RadarOverlayMath.HORIZONTAL_ANIMATION_DURATION_MS, easing = FastOutSlowInEasing),
        label = "target_${target.targetId}_x"
    )
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val dotColor = if (isStandstillHeld) {
        if (isDarkSurface) TTColor.RadarStandstillGrayDark else TTColor.RadarStandstillGrayLight
    } else {
        RadarOverlayMath.resolveThreatColor(target.threatLevel)
    }
    val resolvedAlphaProvider: () -> Float = presenceAlphaProvider ?: {
        if (isStandstillHeld) RADAR_STANDSTILL_MARKER_ALPHA else RadarPresenceEnvelopeSession.FULL_PRESENCE_ALPHA
    }
    val vehicleDesc = when (target.vehicleSizeCategory) {
        VehicleSizeCategory.TRUCK_OR_BUS -> stringResource(R.string.radar_vehicle_size_truck)
        VehicleSizeCategory.CAR -> stringResource(R.string.radar_vehicle_size_car)
        VehicleSizeCategory.UNKNOWN_OR_LIGHT -> null
    }
    val targetDistanceLabel = stringResource(
        R.string.radar_distance_meters_short,
        if (target.rangeMeters.isFinite()) target.rangeMeters.roundToInt() else 0
    )

    Box(
        modifier = modifier
            .verticalRailTargetPlacement(
                usableHeightPx, trackWidthDp, density.density, animatedFractionState, animatedXOffsetDpState
            )
            .semantics {
                if (vehicleDesc != null) contentDescription = "$vehicleDesc, $targetDistanceLabel"
                radarMarkerStandstillHeld = isStandstillHeld
                radarMarkerPresenceAlphaProvider = resolvedAlphaProvider
            }
            .testTag("RadarRailTarget_${target.targetId}")
            .scaledGraphicsLayout(alphaProvider = resolvedAlphaProvider) {
                resolveCompactStripMarkerScale(
                    animatedFractionState.value, maxRangeMeters, targetWidthDp.value, trackWidthDp
                )
            }
            .size(width = targetWidthDp, height = targetHeightDp)
            .clip(targetShape)
            .background(dotColor)
            .border(1.5.dp, TTColor.RadarRailTargetBorder, targetShape)
    )
}

private fun previewCompactStripMultiRangeTargets(): List<RadarTarget> = listOf(
    RadarTarget(
        targetId = 1,
        rangeMeters = 5f,
        approachSpeedMps = 22f,
        threatLevel = ThreatLevel.FAST_APPROACHING,
        lateralOffsetMeters = -2.0f,
        laneState = LaneState.PASSING_LANE,
        vehicleSizeCategory = VehicleSizeCategory.CAR
    ),
    RadarTarget(
        targetId = 2,
        rangeMeters = 20f,
        approachSpeedMps = 16f,
        threatLevel = ThreatLevel.FAST_APPROACHING,
        lateralOffsetMeters = 0.0f,
        laneState = LaneState.IN_RIDER_LANE,
        vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
    ),
    RadarTarget(
        targetId = 3,
        rangeMeters = 60f,
        approachSpeedMps = 12f,
        threatLevel = ThreatLevel.APPROACHING,
        lateralOffsetMeters = -1.2f,
        laneState = LaneState.CHANGING_LANE,
        vehicleSizeCategory = VehicleSizeCategory.CAR
    ),
    RadarTarget(
        targetId = 4,
        rangeMeters = 150f,
        approachSpeedMps = 10f,
        threatLevel = ThreatLevel.APPROACHING,
        lateralOffsetMeters = 0.0f,
        laneState = LaneState.IN_RIDER_LANE,
        vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
    )
)

@Preview(name = "Radar Compact Strip - Multi-Range Light (5/20/60/150m)", showBackground = true)
@Composable
private fun PreviewRadarCompactStripMultiRangeLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.width(120.dp).height(420.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = previewCompactStripMultiRangeTargets()
                ),
                edgeSide = RadarEdgeSide.RIGHT,
                overlayMode = RadarOverlayMode.COMPACT_STRIP,
                modifier = Modifier.fillMaxHeight()
            )
        }
    }
}

@Preview(
    name = "Radar Compact Strip - Multi-Range Dark AMOLED (5/20/60/150m)",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarCompactStripMultiRangeDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(120.dp).height(420.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = previewCompactStripMultiRangeTargets()
                ),
                edgeSide = RadarEdgeSide.RIGHT,
                overlayMode = RadarOverlayMode.COMPACT_STRIP,
                modifier = Modifier.fillMaxHeight()
            )
        }
    }
}

@Preview(name = "Radar Edge Overlay - Clear Light", showBackground = true)
@Composable
private fun PreviewRadarEdgeOverlayClearLight() {
    ATrainingTrackerTheme {
        Surface {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.NONE,
                    targets = emptyList()
                ),
                edgeSide = RadarEdgeSide.RIGHT,
                modifier = Modifier.height(400.dp)
            )
        }
    }
}

@Preview(
    name = "Radar Edge Overlay - Approaching Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarEdgeOverlayApproachingDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 80f,
                            approachSpeedMps = 10f,
                            threatLevel = ThreatLevel.APPROACHING
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 30f,
                            approachSpeedMps = 12f,
                            threatLevel = ThreatLevel.APPROACHING
                        )
                    )
                ),
                edgeSide = RadarEdgeSide.RIGHT,
                modifier = Modifier.height(400.dp)
            )
        }
    }
}

@Preview(
    name = "Radar Edge Overlay - Fast Threat AMOLED",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarEdgeOverlayFastThreatAmoled() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 40f,
                            approachSpeedMps = 22f,
                            threatLevel = ThreatLevel.FAST_APPROACHING
                        )
                    )
                ),
                edgeSide = RadarEdgeSide.RIGHT,
                modifier = Modifier.height(400.dp)
            )
        }
    }
}

@Preview(name = "Radar FullScreen - Mixed V2 Light", showBackground = true)
@Composable
private fun PreviewRadarFullScreenOverlayLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.width(320.dp).height(420.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 15f,
                            approachSpeedMps = 22f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 128f,
                            approachSpeedMps = 12f,
                            threatLevel = ThreatLevel.APPROACHING,
                            laneState = LaneState.IN_RIDER_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                        ),
                        RadarTarget(
                            targetId = 3,
                            rangeMeters = 160f,
                            approachSpeedMps = 9f,
                            threatLevel = ThreatLevel.APPROACHING,
                            laneState = LaneState.CHANGING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                        )
                    )
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Preview(
    name = "Radar FullScreen - Mixed V2 Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarFullScreenOverlayDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(320.dp).height(420.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 24f,
                            approachSpeedMps = 24f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 110f,
                            approachSpeedMps = 11f,
                            threatLevel = ThreatLevel.APPROACHING,
                            laneState = LaneState.IN_RIDER_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        )
                    )
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Preview(name = "Radar FullScreen - Map Backdrop", showBackground = true)
@Composable
private fun PreviewRadarFullScreenOverlayMapBackdrop() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(
            color = TTColor.RadarFullScreenMapBackdrop,
            modifier = Modifier.width(320.dp).height(420.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        color = TTColor.RadarFullScreenMapPark,
                        topLeft = Offset(size.width * 0.08f, size.height * 0.14f),
                        size = Size(size.width * 0.36f, size.height * 0.28f)
                    )
                    drawLine(
                        color = TTColor.RadarFullScreenMapRoad,
                        start = Offset(0f, size.height * 0.36f),
                        end = Offset(size.width, size.height * 0.24f),
                        strokeWidth = 10.dp.toPx()
                    )
                    drawLine(
                        color = TTColor.RouteSelected,
                        start = Offset(size.width * 0.5f, size.height),
                        end = Offset(size.width * 0.56f, 0f),
                        strokeWidth = 4.dp.toPx()
                    )
                }
                RadarEdgeOverlay(
                    radarState = RadarState(
                        connectionState = RadarConnectionState.CONNECTED,
                        overallThreatLevel = ThreatLevel.APPROACHING,
                        targets = listOf(
                            RadarTarget(
                                targetId = 1,
                                rangeMeters = 45f,
                                approachSpeedMps = 13f,
                                threatLevel = ThreatLevel.APPROACHING,
                                lateralOffsetMeters = 3.0f,
                                vehicleSizeCategory = VehicleSizeCategory.CAR
                            ),
                            RadarTarget(
                                targetId = 2,
                                rangeMeters = 148f,
                                approachSpeedMps = 10f,
                                threatLevel = ThreatLevel.APPROACHING,
                                lateralOffsetMeters = -3.0f,
                                vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                            )
                        )
                    ),
                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Preview(name = "Radar FullScreen - V1 1D No Lane Guides", showBackground = true)
@Composable
private fun PreviewRadarFullScreenOverlayV1Light() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.width(360.dp).height(480.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 80f,
                            approachSpeedMps = 12f,
                            threatLevel = ThreatLevel.APPROACHING
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 123f,
                            approachSpeedMps = 22f,
                            threatLevel = ThreatLevel.FAST_APPROACHING
                        )
                    )
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Preview(name = "Radar FullScreen - Snoozed Peloton Light", showBackground = true)
@Composable
private fun PreviewRadarFullScreenSnoozedPelotonLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.width(360.dp).height(480.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 85f,
                            approachSpeedMps = 12f,
                            threatLevel = ThreatLevel.APPROACHING
                        )
                    ),
                    audioSnoozeState = RadarAudioSnoozeState(
                        isSnoozed = true,
                        mode = RadarAudioSnoozeMode.NONE,
                        isPelotonSyncActive = true
                    )
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Preview(
    name = "Radar FullScreen & Edge Rail - Snoozed 15m Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarOverlaySnoozedDark() {
    val snoozedFastState = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.FAST_APPROACHING,
        targets = listOf(
            RadarTarget(
                targetId = 1,
                rangeMeters = 45f,
                approachSpeedMps = 22f,
                threatLevel = ThreatLevel.FAST_APPROACHING
            ),
            RadarTarget(
                targetId = 2,
                rangeMeters = 105f,
                approachSpeedMps = 11f,
                threatLevel = ThreatLevel.APPROACHING
            )
        ),
        audioSnoozeState = RadarAudioSnoozeState(
            isSnoozed = true,
            mode = RadarAudioSnoozeMode.SNOOZE_15M,
            remainingSeconds = 900
        )
    )
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(360.dp).height(480.dp)) {
            RadarEdgeOverlay(
                radarState = snoozedFastState,
                edgeSide = RadarEdgeSide.RIGHT,
                modifier = Modifier.fillMaxHeight()
            )
        }
    }
}
