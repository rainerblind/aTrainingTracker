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
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarClearMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarFullScreenMarkerStyle
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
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
    fullScreenMarkerStyle: RadarFullScreenMarkerStyle = TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE,
    modifier: Modifier = Modifier
) {
    if (!sessionState.isConnected || (!sessionState.hasActiveThreats && sessionState.passingExitTargets.isEmpty())) {
        return
    }
    RadarFullScreenThreatOverlay(
        radarState = sessionState.effectiveRadarState,
        maxRangeMeters = sessionState.maxRangeMeters,
        has2DLateralData = sessionState.has2DLateralData,
        preferredEdgeSide = preferredEdgeSide,
        trafficOrientation = trafficOrientation,
        markerStyle = fullScreenMarkerStyle,
        showLaneGuides = false,
        passingExitTargets = sessionState.passingExitTargets,
        onPassingExitFinished = sessionState.onPassingExitFinished,
        longitudinalCoastSession = sessionState.longitudinalCoastSession,
        coastFrameClockMsState = sessionState.coastFrameClockMsState,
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
    clearMode: RadarClearMode = RadarClearMode.SLIM_RAIL,
    trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
    fullScreenMarkerStyle: RadarFullScreenMarkerStyle = TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE,
    modifier: Modifier = Modifier,
    onBadgeClick: () -> Unit = {},
    overlayMode: RadarOverlayMode = if (edgeSide == RadarEdgeSide.FULL_SCREEN) {
        RadarOverlayMode.SMART_OVERLAY
    } else {
        RadarOverlayMode.COMPACT_STRIP
    },
    renderSmartOverlayVehicles: Boolean = true,
    sessionState: RadarOverlaySessionState? = null
) {
    val isSmartOverlay = overlayMode == RadarOverlayMode.SMART_OVERLAY || edgeSide == RadarEdgeSide.FULL_SCREEN
    val preferredEdgeSide = if (edgeSide == RadarEdgeSide.LEFT) RadarEdgeSide.LEFT else RadarEdgeSide.RIGHT
    val resolvedSession = sessionState ?: rememberRadarOverlaySessionState(
        radarState = radarState,
        isSmartOverlay = isSmartOverlay
    )

    if (!resolvedSession.isConnected) return

    if (isSmartOverlay) {
        SmartRadarEdgeOverlayContent(
            sessionState = resolvedSession,
            preferredEdgeSide = preferredEdgeSide,
            trafficOrientation = trafficOrientation,
            fullScreenMarkerStyle = fullScreenMarkerStyle,
            renderVehicles = renderSmartOverlayVehicles,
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
            clearMode = clearMode,
            trafficOrientation = trafficOrientation,
            onBadgeClick = onBadgeClick,
            longitudinalCoastSession = resolvedSession.longitudinalCoastSession,
            coastFrameClockMsState = resolvedSession.coastFrameClockMsState,
            modifier = modifier
        )
    }
}

@Composable
private fun SmartRadarEdgeOverlayContent(
    sessionState: RadarOverlaySessionState,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    fullScreenMarkerStyle: RadarFullScreenMarkerStyle,
    renderVehicles: Boolean,
    onBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fullScreenRadarState = sessionState.effectiveRadarState
    val hasActiveThreats = sessionState.hasActiveThreats
    val has2DLateralData = sessionState.has2DLateralData
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val guideColor = if (isDarkSurface) {
        TTColor.RadarFullScreenLaneGuideDark
    } else {
        TTColor.RadarFullScreenLaneGuideLight
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("RadarEdgeOverlay")
    ) {
        if (hasActiveThreats && has2DLateralData) {
            RadarFullScreenLaneGuides(
                guideColor = guideColor,
                modifier = Modifier.navigationBarsPadding()
            )
        }
        if (renderVehicles && (hasActiveThreats || sessionState.passingExitTargets.isNotEmpty())) {
            RadarFullScreenThreatOverlay(
                radarState = fullScreenRadarState,
                maxRangeMeters = sessionState.maxRangeMeters,
                has2DLateralData = has2DLateralData,
                preferredEdgeSide = preferredEdgeSide,
                trafficOrientation = trafficOrientation,
                markerStyle = fullScreenMarkerStyle,
                showLaneGuides = false,
                passingExitTargets = sessionState.passingExitTargets,
                onPassingExitFinished = sessionState.onPassingExitFinished,
                longitudinalCoastSession = sessionState.longitudinalCoastSession,
                coastFrameClockMsState = sessionState.coastFrameClockMsState,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            )
        }
        if (hasActiveThreats) {
            // On 1D RIGHT edge, place pill at TopStart so right-edge capsules never collide (ATT-9815).
            val alignBadgeTopStart = !has2DLateralData && preferredEdgeSide == RadarEdgeSide.RIGHT
            RadarStatusBadgePill(
                radarState = fullScreenRadarState,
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

@Composable
private fun rememberAutoHideRailAlpha(isClear: Boolean, clearMode: RadarClearMode): Float {
    var isAutoHideActive by remember { mutableStateOf(false) }
    LaunchedEffect(isClear, clearMode) {
        if (clearMode == RadarClearMode.AUTO_HIDE_3S && isClear) {
            delay(3000L)
            isAutoHideActive = true
        } else {
            isAutoHideActive = false
        }
    }
    val railAlpha by animateFloatAsState(
        targetValue = if (isAutoHideActive) 0f else 1f,
        animationSpec = tween(durationMillis = 300),
        label = "radarRailAlpha"
    )
    return railAlpha
}

@Composable
private fun CompactStripRadarEdgeOverlayContent(
    radarState: RadarState,
    maxRangeMeters: Float,
    hasActiveThreats: Boolean,
    isClear: Boolean,
    edgeSide: RadarEdgeSide,
    clearMode: RadarClearMode,
    trafficOrientation: RadarTrafficOrientation,
    onBadgeClick: () -> Unit,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val railAlpha = rememberAutoHideRailAlpha(isClear, clearMode)
    val pulseAlphaState: State<Float> = rememberFastThreatPulseAlpha(radarState.overallThreatLevel)
    val has2DData = radarState.targets.any {
        it.lateralOffsetMeters?.isFinite() == true || it.vehicleSizeCategory != VehicleSizeCategory.UNKNOWN_OR_LIGHT
    }
    val containerWidth = if (has2DData) 30.dp else 24.dp
    val edgeHorizontalAlignment = if (edgeSide == RadarEdgeSide.LEFT) Alignment.Start else Alignment.End
    val showRail = hasActiveThreats || clearMode != RadarClearMode.BADGE_ONLY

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
                    radarState = radarState,
                    isFullScreen = false,
                    pulseAlphaProvider = { pulseAlphaState.value },
                    onClick = onBadgeClick
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
        if (showRail && railAlpha > 0f) {
            RadarVerticalRail(
                radarState = radarState,
                maxRangeMeters = maxRangeMeters,
                hasActiveThreats = hasActiveThreats,
                isClear = isClear,
                clearMode = clearMode,
                pulseAlpha = pulseAlphaState.value,
                edgeSide = edgeSide,
                trafficOrientation = trafficOrientation,
                longitudinalCoastSession = longitudinalCoastSession,
                coastFrameClockMsState = coastFrameClockMsState,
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

internal data class FullScreenVehicleVisualSpec(
    val icon: ImageVector,
    val iconSize: Dp,
    val minWidth: Dp,
    val minHeight: Dp,
    val fontSize: TextUnit,
    val descriptionRes: Int
)

internal fun resolveFullScreenVehicleVisualSpec(
    category: VehicleSizeCategory
): FullScreenVehicleVisualSpec = when (category) {
    VehicleSizeCategory.UNKNOWN_OR_LIGHT -> FullScreenVehicleVisualSpec(
        icon = Icons.Filled.DirectionsCar,
        iconSize = 20.dp,
        minWidth = 76.dp,
        minHeight = 34.dp,
        fontSize = 15.sp,
        descriptionRes = R.string.radar_vehicle_size_light
    )
    VehicleSizeCategory.CAR -> FullScreenVehicleVisualSpec(
        icon = Icons.Filled.DirectionsCar,
        iconSize = 22.dp,
        minWidth = 82.dp,
        minHeight = 38.dp,
        fontSize = 16.sp,
        descriptionRes = R.string.radar_vehicle_size_car
    )
    VehicleSizeCategory.TRUCK_OR_BUS -> FullScreenVehicleVisualSpec(
        icon = Icons.Filled.LocalShipping,
        iconSize = 24.dp,
        minWidth = 94.dp,
        minHeight = 42.dp,
        fontSize = 17.sp,
        descriptionRes = R.string.radar_vehicle_size_truck
    )
}

/**
 * Subtle non-interactive road-lane framing guides rendered strictly when genuine 2D lateral
 * data is present alongside active threats in FULL_SCREEN mode (REQ-TRK-089.1/.3).
 */
@Composable
private fun RadarFullScreenLaneGuides(
    guideColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("RadarFullScreenLaneGuides")
    ) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 14f), 0f)
        val strokePx = 1.dp.toPx()
        for (fraction in listOf(0.30f, 0.50f, 0.70f)) {
            val x = size.width * fraction
            drawLine(
                color = guideColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = strokePx,
                pathEffect = dash
            )
        }
    }
}

/**
 * Full-screen vehicle threat overlay rendering approaching vehicles directly on top
 * of the Tracking Screen with 100% touch pass-through (REQ-TRK-062.1/.3, REQ-TRK-089).
 */
@Composable
private fun RadarFullScreenThreatOverlay(
    radarState: RadarState,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    markerStyle: RadarFullScreenMarkerStyle = TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE,
    showLaneGuides: Boolean = true,
    passingExitTargets: List<RadarPassingExitTarget> = emptyList(),
    onPassingExitFinished: (Long) -> Unit = {},
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val guideColor = if (isDarkSurface) {
        TTColor.RadarFullScreenLaneGuideDark
    } else {
        TTColor.RadarFullScreenLaneGuideLight
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("RadarFullScreenThreatOverlay")
    ) {
        val usableHeightPx = constraints.maxHeight.toFloat()
        val usableWidthPx = constraints.maxWidth.toFloat()

        if (showLaneGuides && has2DLateralData) {
            RadarFullScreenLaneGuides(guideColor = guideColor)
        }

        // Draw farthest targets first so closer (higher-urgency) vehicles and distance badges always render on top
        val orderedTargets = remember(radarState.targets) {
            radarState.targets.sortedByDescending { it.rangeMeters }
        }
        orderedTargets.forEach { target ->
            key("active_${target.targetId}") {
                RadarSmartOverlayMarkerByStyle(
                    target = target,
                    maxRangeMeters = maxRangeMeters,
                    has2DLateralData = has2DLateralData,
                    preferredEdgeSide = preferredEdgeSide,
                    trafficOrientation = trafficOrientation,
                    usableWidthPx = usableWidthPx,
                    usableHeightPx = usableHeightPx,
                    markerStyle = markerStyle,
                    longitudinalCoastSession = longitudinalCoastSession,
                    coastFrameClockMsState = coastFrameClockMsState
                )
            }
        }
        passingExitTargets.forEach { exit ->
            key("exit_${exit.exitId}") {
                RadarPassingExitMarkerItem(
                    exit = exit,
                    preferredEdgeSide = preferredEdgeSide,
                    trafficOrientation = trafficOrientation,
                    usableWidthPx = usableWidthPx,
                    usableHeightPx = usableHeightPx,
                    markerStyle = markerStyle,
                    onPassingExitFinished = onPassingExitFinished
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
    markerStyle: RadarFullScreenMarkerStyle,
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
    RadarSmartOverlayMarkerByStyle(
        target = exit.target,
        maxRangeMeters = exit.maxRangeMeters,
        has2DLateralData = exit.has2DLateralData,
        preferredEdgeSide = preferredEdgeSide,
        trafficOrientation = trafficOrientation,
        usableWidthPx = usableWidthPx,
        usableHeightPx = usableHeightPx,
        markerStyle = markerStyle,
        exitProgressState = exitAnimatable.asState(),
        exitStyle = exit.exitStyle,
        overrideStartRangeMeters = exit.startRangeMeters
    )
}

@Composable
private fun RadarSmartOverlayMarkerByStyle(
    target: RadarTarget,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    usableWidthPx: Float,
    usableHeightPx: Float,
    markerStyle: RadarFullScreenMarkerStyle = TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE,
    exitProgressState: State<Float>? = null,
    exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    overrideStartRangeMeters: Float? = null
) {
    when (markerStyle) {
        RadarFullScreenMarkerStyle.COMPACT_BADGE -> RadarFullScreenVehicleMarker(
            target = target,
            maxRangeMeters = maxRangeMeters,
            has2DLateralData = has2DLateralData,
            preferredEdgeSide = preferredEdgeSide,
            trafficOrientation = trafficOrientation,
            usableWidthPx = usableWidthPx,
            usableHeightPx = usableHeightPx,
            exitProgressState = exitProgressState,
            exitStyle = exitStyle,
            longitudinalCoastSession = longitudinalCoastSession,
            coastFrameClockMsState = coastFrameClockMsState,
            overrideStartRangeMeters = overrideStartRangeMeters
        )
        RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES -> RadarTopDownVehicleMarker(
            target = target,
            maxRangeMeters = maxRangeMeters,
            has2DLateralData = has2DLateralData,
            preferredEdgeSide = preferredEdgeSide,
            trafficOrientation = trafficOrientation,
            usableWidthPx = usableWidthPx,
            usableHeightPx = usableHeightPx,
            exitProgressState = exitProgressState,
            exitStyle = exitStyle,
            longitudinalCoastSession = longitudinalCoastSession,
            coastFrameClockMsState = coastFrameClockMsState,
            overrideStartRangeMeters = overrideStartRangeMeters
        )
    }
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
    scaleProvider: () -> Float
): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val rawScale = scaleProvider()
    val scale = if (rawScale.isFinite() && rawScale > 0f) rawScale else 1.0f
    val scaledWidth = (placeable.width * scale).roundToInt().coerceAtLeast(1)
    val scaledHeight = (placeable.height * scale).roundToInt().coerceAtLeast(1)
    layout(scaledWidth, scaledHeight) {
        val dx = ((scaledWidth - placeable.width) * 0.5f).roundToInt()
        val dy = ((scaledHeight - placeable.height) * 0.5f).roundToInt()
        placeable.placeWithLayer(dx, dy) {
            scaleX = scale
            scaleY = scale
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

/**
 * Touch-transparent, elevated, handlebar-legible stadium capsule marker for a single approaching
 * radar vehicle in Smart Overlay mode with neutral V1/V2 iconography, tabular distance readout,
 * 100% solid opaque threat fill, dual-rim framing, 1D Left/Right edge alignment vs. 2D lateral
 * positioning, logarithmic vertical mapping, derivative-proportional scaling (`0.72x..1.05x`),
 * `0 m` top anchor, and smooth pass-out exit (`REQ-TRK-089`, `ATT-9815`, `ATT-10550`, `ATT-10607`).
 */
@Composable
private fun RadarFullScreenVehicleMarker(
    target: RadarTarget,
    maxRangeMeters: Float,
    has2DLateralData: Boolean,
    preferredEdgeSide: RadarEdgeSide,
    trafficOrientation: RadarTrafficOrientation,
    usableWidthPx: Float,
    usableHeightPx: Float,
    exitProgressState: State<Float>? = null,
    exitStyle: RadarExitStyle = RadarExitStyle.PASS_OUT_TOP,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    overrideStartRangeMeters: Float? = null
) {
    val spec = resolveFullScreenVehicleVisualSpec(target.vehicleSizeCategory)
    val vehicleDesc = stringResource(spec.descriptionRes)
    val distanceMeters = if (target.rangeMeters.isFinite()) target.rangeMeters.roundToInt() else 0
    val distanceLabel = stringResource(R.string.radar_distance_meters_short, distanceMeters)
    val baseThreatColor = RadarOverlayMath.resolveThreatColor(target.threatLevel)
    val contentColor = if (target.threatLevel == ThreatLevel.APPROACHING) {
        TTColor.RadarFullScreenApproachingContent
    } else {
        TTColor.RadarFullScreenFastContent
    }
    val capsuleShape = RoundedCornerShape(percent = 50)
    val motionState = rememberSmartOverlayMarkerMotionState(
        target = target,
        maxRangeMeters = maxRangeMeters,
        trafficOrientation = trafficOrientation,
        labelPrefix = "fullScreenTarget",
        exitProgressState = exitProgressState,
        exitStyle = exitStyle,
        longitudinalCoastSession = longitudinalCoastSession,
        coastFrameClockMsState = coastFrameClockMsState,
        overrideStartRangeMeters = overrideStartRangeMeters
    )
    val placementModifier = rememberSmartOverlayMarkerPlacementModifier(
        motionState = motionState,
        has2DLateralData = has2DLateralData,
        preferredEdgeSide = preferredEdgeSide,
        usableWidthPx = usableWidthPx,
        usableHeightPx = usableHeightPx
    )

    Box(
        modifier = placementModifier
            .semantics(mergeDescendants = true) {
                contentDescription = "$vehicleDesc, $distanceLabel"
            }
            .testTag("RadarFullScreenMarker_${target.targetId}")
            .scaledGraphicsLayout {
                RadarOverlayMath.resolveCompactBadgeScale(
                    animatedFraction = motionState.animatedFractionState.value,
                    normalizedY = motionState.normalizedY,
                    maxRangeMeters = motionState.maxRangeMeters,
                    exitProgress = motionState.exitProgressState?.value,
                    exitStyle = motionState.exitStyle
                )
            }
            .background(TTColor.RadarFullScreenMarkerScrim, capsuleShape)
            .padding(2.dp)
    ) {
        RadarCompactBadgePill(
            spec = spec,
            distanceLabel = distanceLabel,
            baseThreatColor = baseThreatColor,
            contentColor = contentColor,
            capsuleShape = capsuleShape
        )
    }
}

@Composable
private fun RadarCompactBadgePill(
    spec: FullScreenVehicleVisualSpec,
    distanceLabel: String,
    baseThreatColor: Color,
    contentColor: Color,
    capsuleShape: RoundedCornerShape
) {
    Box(
        modifier = Modifier
            .widthIn(min = spec.minWidth)
            .heightIn(min = spec.minHeight)
            .shadow(elevation = 6.dp, shape = capsuleShape, clip = false)
            .drawBehind {
                val radiusPx = size.height / 2f
                drawRoundRect(
                    color = baseThreatColor,
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            }
            .border(
                width = 1.5.dp,
                color = TTColor.RadarFullScreenMarkerInnerBorder,
                shape = capsuleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(spec.iconSize)
            )
            Text(
                text = distanceLabel,
                color = contentColor,
                fontSize = spec.fontSize,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

/**
 * Vertical rail track displaying approaching target dots (REQ-TRK-062.1).
 */
@Composable
private fun RadarVerticalRail(
    radarState: RadarState,
    maxRangeMeters: Float,
    hasActiveThreats: Boolean,
    isClear: Boolean,
    clearMode: RadarClearMode,
    pulseAlpha: Float,
    edgeSide: RadarEdgeSide = RadarEdgeSide.RIGHT,
    trafficOrientation: RadarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val isSlimRail = isClear && clearMode == RadarClearMode.SLIM_RAIL
    val has2DData = radarState.targets.any {
        it.lateralOffsetMeters?.isFinite() == true || it.vehicleSizeCategory != VehicleSizeCategory.UNKNOWN_OR_LIGHT
    }
    val trackWidth = when {
        isSlimRail -> 4.dp
        has2DData -> 28.dp
        else -> 22.dp
    }
    val trackColor = when {
        isClear -> TTColor.RadarClearGreen.copy(alpha = 0.25f)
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
    val borderColor = if (isSlimRail) Color.Transparent else TTColor.RadarRailTrackBorder

    Box(modifier = modifier.testTag("RadarVerticalRail"), contentAlignment = Alignment.TopCenter) {
        Box(
            modifier = Modifier
                .width(trackWidth)
                .fillMaxHeight()
                .clip(railShape)
                .background(trackColor)
                .border(width = 1.dp, color = borderColor, shape = railShape)
        )
        if (hasActiveThreats) {
            val contentWidth = if (has2DData) 28.dp else 22.dp
            BoxWithConstraints(
                modifier = Modifier.width(contentWidth).fillMaxHeight().padding(vertical = 4.dp)
            ) {
                val usableHeightPx = constraints.maxHeight.toFloat()
                radarState.targets.forEach { target ->
                    key(target.targetId) {
                        RadarVerticalRailTargetDot(
                            target = target,
                            maxRangeMeters = maxRangeMeters,
                            usableHeightPx = usableHeightPx,
                            trafficOrientation = trafficOrientation,
                            longitudinalCoastSession = longitudinalCoastSession,
                            coastFrameClockMsState = coastFrameClockMsState,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarVerticalRailTargetDot(
    target: RadarTarget,
    maxRangeMeters: Float,
    usableHeightPx: Float,
    trafficOrientation: RadarTrafficOrientation,
    longitudinalCoastSession: RadarLongitudinalCoastSession? = null,
    coastFrameClockMsState: State<Long>? = null,
    modifier: Modifier = Modifier
) {
    val (targetWidthDp, targetHeightDp, targetShape) = when (target.vehicleSizeCategory) {
        VehicleSizeCategory.UNKNOWN_OR_LIGHT -> Triple(10.dp, 10.dp, CircleShape)
        VehicleSizeCategory.CAR -> Triple(14.dp, 14.dp, CircleShape)
        VehicleSizeCategory.TRUCK_OR_BUS -> Triple(20.dp, 12.dp, RoundedCornerShape(4.dp))
    }
    val density = LocalDensity.current
    val targetHeightPx = with(density) { targetHeightDp.toPx() }
    val travelHeightPx = (usableHeightPx - targetHeightPx).coerceAtLeast(0f)
    val normalizedY = RadarOverlayMath.normalizeRadarRange(target.rangeMeters, maxRangeMeters)
    val animatedFractionState = rememberLongitudinalFractionState(
        target = target,
        normalizedY = normalizedY,
        maxRangeMeters = maxRangeMeters,
        label = "target_${target.targetId}_pos",
        longitudinalCoastSession = longitudinalCoastSession,
        coastFrameClockMsState = coastFrameClockMsState
    )
    val targetXOffsetDp = RadarOverlayMath.calculateHorizontalOffsetDp(target, trafficOrientation)
    val animatedXOffsetDpState = animateFloatAsState(
        targetValue = if (targetXOffsetDp.isFinite()) targetXOffsetDp else 0f,
        animationSpec = tween(RadarOverlayMath.HORIZONTAL_ANIMATION_DURATION_MS, easing = FastOutSlowInEasing),
        label = "target_${target.targetId}_x"
    )
    val dotColor = RadarOverlayMath.resolveThreatColor(target.threatLevel)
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
            .offset {
                calculateVerticalRailTargetOffsetPx(
                    animatedFractionState.value, travelHeightPx, animatedXOffsetDpState.value, density.density
                )
            }
            .size(width = targetWidthDp, height = targetHeightDp)
            .clip(targetShape)
            .background(dotColor)
            .border(1.5.dp, TTColor.RadarRailTargetBorder, targetShape)
            .semantics {
                if (vehicleDesc != null) {
                    contentDescription = "$vehicleDesc, $targetDistanceLabel"
                }
            }
            .testTag("RadarRailTarget_${target.targetId}")
    )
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
                clearMode = RadarClearMode.SLIM_RAIL,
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
                clearMode = RadarClearMode.SLIM_RAIL,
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
                clearMode = RadarClearMode.SLIM_RAIL,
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
