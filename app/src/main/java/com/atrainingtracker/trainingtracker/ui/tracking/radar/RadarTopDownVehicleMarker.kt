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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.roundToInt

/**
 * Overhead vehicle silhouette archetype for top-down ("GTA-1 style") full-screen radar markers
 * (REQ-TRK-098.2, ATT-8959). UNKNOWN_OR_LIGHT always maps to [COMPACT_VEHICLE] (never a motorcycle).
 */
internal enum class TopDownSilhouetteKind {
    COMPACT_VEHICLE,
    SEDAN,
    TRUCK_OR_BUS
}

internal data class TopDownVehicleVisualSpec(
    val silhouette: TopDownSilhouetteKind,
    val canvasWidth: Dp,
    val canvasHeight: Dp,
    val descriptionRes: Int
)

internal fun resolveTopDownVehicleVisualSpec(
    category: VehicleSizeCategory
): TopDownVehicleVisualSpec = when (category) {
    VehicleSizeCategory.UNKNOWN_OR_LIGHT -> TopDownVehicleVisualSpec(
        silhouette = TopDownSilhouetteKind.COMPACT_VEHICLE,
        canvasWidth = 34.dp,
        canvasHeight = 54.dp,
        descriptionRes = R.string.radar_vehicle_size_light
    )
    VehicleSizeCategory.CAR -> TopDownVehicleVisualSpec(
        silhouette = TopDownSilhouetteKind.SEDAN,
        canvasWidth = 38.dp,
        canvasHeight = 62.dp,
        descriptionRes = R.string.radar_vehicle_size_car
    )
    VehicleSizeCategory.TRUCK_OR_BUS -> TopDownVehicleVisualSpec(
        silhouette = TopDownSilhouetteKind.TRUCK_OR_BUS,
        canvasWidth = 44.dp,
        canvasHeight = 84.dp,
        descriptionRes = R.string.radar_vehicle_size_truck
    )
}

/**
 * Touch-transparent, top-down ("GTA-1 style") overhead vehicle marker for Smart Overlay Radar mode
 * aligned with forward riding direction (bottom -> top) without a visual distance text badge below
 * the car (preserving screen-reader accessibility descriptions), 1D Left/Right edge alignment vs.
 * 2D lateral positioning, log-derivative silhouette scaling (`0.45x..1.30x`), and full bottom-to-top
 * clipped entry/exit kinematics (REQ-TRK-098.2/.3, ATT-8959, ATT-9815, ATT-10607, ATT-10649).
 */
internal const val RADAR_HORIZONTAL_MIN_FRACTION = 0.15f
internal const val RADAR_HORIZONTAL_MAX_FRACTION = 0.85f
internal const val RADAR_HORIZONTAL_CENTER_FRACTION = 0.5f

internal fun clampRadarHorizontalFraction(fraction: Float): Float =
    if (fraction.isFinite()) fraction.coerceIn(RADAR_HORIZONTAL_MIN_FRACTION, RADAR_HORIZONTAL_MAX_FRACTION)
    else RADAR_HORIZONTAL_CENTER_FRACTION

internal fun calculateVerticalRailTargetOffsetPx(
    normalizedFraction: Float, travelHeightPx: Float, xOffsetDp: Float, densityPxPerDp: Float
): androidx.compose.ui.unit.IntOffset {
    val safeY = if (normalizedFraction.isFinite()) normalizedFraction.coerceIn(0f, 1f) else 0f
    val rawX = if (xOffsetDp.isFinite() && densityPxPerDp.isFinite()) xOffsetDp * densityPxPerDp else 0f
    val xPx = if (rawX.isFinite()) rawX.roundToInt() else 0
    val yPx = (safeY * travelHeightPx).let { if (it.isFinite()) it.roundToInt() else 0 }
    return androidx.compose.ui.unit.IntOffset(x = xPx, y = yPx)
}

@Composable
@Suppress("LongParameterList")
internal fun RadarTopDownVehicleMarker(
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
    overrideStartRangeMeters: Float? = null,
    vehicleStyle: RadarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
    isNightOrTunnel: Boolean = false,
    isStandstillHeld: Boolean = false,
    presenceAlphaProvider: (() -> Float)? = null
) {
    val spec = resolveTopDownVehicleVisualSpec(target.vehicleSizeCategory)
    val vehicleDesc = stringResource(spec.descriptionRes)
    val distanceMeters = if (target.rangeMeters.isFinite()) target.rangeMeters.roundToInt() else 0
    val distanceLabel = stringResource(R.string.radar_distance_meters_short, distanceMeters)
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val baseThreatColor = if (isStandstillHeld) {
        if (isDarkSurface) TTColor.RadarStandstillGrayDark else TTColor.RadarStandstillGrayLight
    } else {
        RadarOverlayMath.resolveThreatColor(target.threatLevel)
    }
    val renderSpec = SmartOverlayVehicleRenderSpec(
        silhouette = spec.silhouette,
        threatLevel = target.threatLevel,
        baseThreatColor = baseThreatColor,
        isDarkSurface = isDarkSurface,
        isNightOrTunnel = isNightOrTunnel,
        isStandstillHeld = isStandstillHeld
    )
    val resolvedAlphaProvider: () -> Float = presenceAlphaProvider ?: {
        if (isStandstillHeld) RADAR_STANDSTILL_MARKER_ALPHA else RadarPresenceEnvelopeSession.FULL_PRESENCE_ALPHA
    }
    val motionState = rememberSmartOverlayMarkerMotionState(
        target = target,
        maxRangeMeters = maxRangeMeters,
        trafficOrientation = trafficOrientation,
        labelPrefix = "topDownTarget",
        exitProgressState = exitProgressState,
        exitStyle = exitStyle,
        longitudinalCoastSession = longitudinalCoastSession,
        coastFrameClockMsState = coastFrameClockMsState,
        overrideStartRangeMeters = overrideStartRangeMeters
    )
    val placementModifier = rememberSmartOverlayMarkerPlacementModifier(
        motionState, has2DLateralData, preferredEdgeSide, usableWidthPx, usableHeightPx
    )

    Box(
        modifier = placementModifier
            .semantics(mergeDescendants = true) {
                contentDescription = "$vehicleDesc, $distanceLabel"
                radarMarkerStandstillHeld = isStandstillHeld
                radarMarkerPresenceAlphaProvider = resolvedAlphaProvider
            }
            .testTag("RadarFullScreenMarker_${target.targetId}"),
        contentAlignment = Alignment.Center
    ) {
        RadarTopDownSilhouetteCanvas(
            targetId = target.targetId,
            spec = spec,
            vehicleStyle = vehicleStyle,
            renderSpec = renderSpec,
            motionState = motionState,
            presenceAlphaProvider = resolvedAlphaProvider
        )
    }
}

@Composable
private fun RadarTopDownSilhouetteCanvas(
    targetId: Int,
    spec: TopDownVehicleVisualSpec,
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    renderSpec: SmartOverlayVehicleRenderSpec,
    motionState: SmartOverlayMarkerMotionState,
    presenceAlphaProvider: () -> Float
) {
    val drawCache = remember { NeonVehicleDrawCache() }
    val beamDrawCache = remember { NeonVehicleDrawCache() }
    val showNightBeams = renderSpec.isDarkSurface && renderSpec.isNightOrTunnel && !renderSpec.isStandstillHeld
    val scaleProvider: () -> Float = {
        RadarOverlayMath.resolveTopDownSilhouetteScale(
            motionState.animatedFractionState.value,
            motionState.normalizedY,
            motionState.maxRangeMeters,
            motionState.exitProgressState?.value,
            motionState.exitStyle
        )
    }
    if (showNightBeams) {
        // Underlay kept at layer alpha = 1.0f so forward y < 0 beams avoid saveLayerAlpha clipping (ATT-10926).
        Canvas(
            modifier = Modifier
                .scaledGraphicsLayout(scaleProvider = scaleProvider)
                .size(width = spec.canvasWidth, height = spec.canvasHeight)
        ) {
            drawSmartOverlayNightHeadlightBeams(
                vehicleStyle = vehicleStyle,
                spec = renderSpec,
                cache = beamDrawCache,
                presenceAlpha = presenceAlphaProvider()
            )
        }
    }
    Canvas(
        modifier = Modifier
            .testTag("RadarTopDownCanvas_$targetId")
            .scaledGraphicsLayout(
                scaleProvider = scaleProvider,
                alphaProvider = presenceAlphaProvider
            )
            .size(width = spec.canvasWidth, height = spec.canvasHeight)
    ) {
        when (vehicleStyle) {
            RadarSmartOverlayVehicleStyle.RETRO_PIXEL ->
                drawRetroPixelVehicle(renderSpec, drawCache, includeNightBeams = !showNightBeams)
            RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES -> {
                if (renderSpec.isDarkSurface) {
                    drawNeonWireframeVehicle(renderSpec, drawCache, includeNightBeams = !showNightBeams)
                } else {
                    when (spec.silhouette) {
                        TopDownSilhouetteKind.COMPACT_VEHICLE ->
                            drawCompactVehicleOverhead(renderSpec.baseThreatColor, renderSpec.isStandstillHeld)
                        TopDownSilhouetteKind.SEDAN ->
                            drawSedanOverhead(renderSpec.baseThreatColor, renderSpec.isStandstillHeld)
                        TopDownSilhouetteKind.TRUCK_OR_BUS ->
                            drawTruckOverhead(renderSpec.baseThreatColor, renderSpec.isStandstillHeld)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawTiresAndMirrors(
    bodyLeft: Float,
    bodyRight: Float,
    tireTopFractions: List<Pair<Float, Float>>,
    mirrorTopFraction: Float
) {
    val w = size.width
    val h = size.height
    val tireW = w * 0.11f
    val tireCorner = CornerRadius(tireW * 0.4f, tireW * 0.4f)
    for ((startFrac, endFrac) in tireTopFractions) {
        val top = h * startFrac
        val tireH = h * (endFrac - startFrac)
        drawRoundRect(
            color = TTColor.RadarTopDownTire,
            topLeft = Offset(bodyLeft - tireW * 0.55f, top),
            size = Size(tireW, tireH),
            cornerRadius = tireCorner
        )
        drawRoundRect(
            color = TTColor.RadarTopDownTire,
            topLeft = Offset(bodyRight - tireW * 0.45f, top),
            size = Size(tireW, tireH),
            cornerRadius = tireCorner
        )
    }

    val mirrorW = w * 0.11f
    val mirrorH = h * 0.045f
    val mirrorY = h * mirrorTopFraction
    val mirrorCorner = CornerRadius(mirrorH * 0.45f, mirrorH * 0.45f)
    drawRoundRect(
        color = TTColor.RadarFullScreenMarkerScrim,
        topLeft = Offset(bodyLeft - mirrorW * 0.72f, mirrorY),
        size = Size(mirrorW, mirrorH),
        cornerRadius = mirrorCorner
    )
    drawRoundRect(
        color = TTColor.RadarFullScreenMarkerScrim,
        topLeft = Offset(bodyRight - mirrorW * 0.28f, mirrorY),
        size = Size(mirrorW, mirrorH),
        cornerRadius = mirrorCorner
    )
}

private fun DrawScope.drawChassisWithDualRim(
    topLeft: Offset,
    bodySize: Size,
    cornerRadius: CornerRadius,
    bodyColor: Color
) {
    val scrimStroke = 3.dp.toPx()
    val borderStroke = 1.25.dp.toPx()
    drawRoundRect(
        color = TTColor.RadarFullScreenMarkerScrim,
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius,
        style = Stroke(width = scrimStroke)
    )
    drawRoundRect(
        color = bodyColor,
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius
    )
    drawRoundRect(
        color = TTColor.RadarFullScreenMarkerInnerBorder,
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius,
        style = Stroke(width = borderStroke)
    )
}

private fun DrawScope.drawWindshieldTrapezoid(
    topLeftX: Float,
    topRightX: Float,
    bottomLeftX: Float,
    bottomRightX: Float,
    topY: Float,
    bottomY: Float
) {
    val path = Path().apply {
        moveTo(topLeftX, topY)
        lineTo(topRightX, topY)
        lineTo(bottomRightX, bottomY)
        lineTo(bottomLeftX, bottomY)
        close()
    }
    drawPath(path = path, color = TTColor.RadarTopDownWindshield)
}

private fun DrawScope.drawHeadAndTailLights(
    bodyLeft: Float,
    bodyWidth: Float,
    headY: Float,
    tailY: Float,
    lampHeight: Float,
    isStandstillHeld: Boolean = false
) {
    val lampW = bodyWidth * 0.22f
    val inset = bodyWidth * 0.11f
    val corner = CornerRadius(lampHeight * 0.5f, lampHeight * 0.5f)
    val headlightColor = if (isStandstillHeld) TTColor.RadarStandstillHeadlight else TTColor.RadarTopDownHeadlight
    val taillightColor = if (isStandstillHeld) TTColor.RadarStandstillTaillight else TTColor.RadarTopDownTaillight
    // Headlights (front / top)
    drawRoundRect(
        color = headlightColor,
        topLeft = Offset(bodyLeft + inset, headY),
        size = Size(lampW, lampHeight),
        cornerRadius = corner
    )
    drawRoundRect(
        color = headlightColor,
        topLeft = Offset(bodyLeft + bodyWidth - inset - lampW, headY),
        size = Size(lampW, lampHeight),
        cornerRadius = corner
    )
    // Taillights (rear / bottom) with dark bezel so lamps stay visible on red FAST_APPROACHING chassis
    val bezelPad = 1.dp.toPx()
    for (lampX in listOf(bodyLeft + inset, bodyLeft + bodyWidth - inset - lampW)) {
        drawRoundRect(
            color = TTColor.RadarFullScreenMarkerScrim,
            topLeft = Offset(lampX - bezelPad, tailY - bezelPad),
            size = Size(lampW + bezelPad * 2f, lampHeight + bezelPad * 2f),
            cornerRadius = corner
        )
        drawRoundRect(
            color = taillightColor,
            topLeft = Offset(lampX, tailY),
            size = Size(lampW, lampHeight),
            cornerRadius = corner
        )
    }
}

private fun DrawScope.drawCompactVehicleOverhead(bodyColor: Color, isStandstillHeld: Boolean = false) {
    val w = size.width
    val h = size.height
    val bodyLeft = w * 0.13f
    val bodyRight = w * 0.87f
    val bodyWidth = bodyRight - bodyLeft
    val bodyTop = h * 0.04f
    val bodyHeight = h * 0.92f

    drawTiresAndMirrors(
        bodyLeft = bodyLeft,
        bodyRight = bodyRight,
        tireTopFractions = listOf(0.17f to 0.34f, 0.66f to 0.83f),
        mirrorTopFraction = 0.29f
    )
    drawChassisWithDualRim(
        topLeft = Offset(bodyLeft, bodyTop),
        bodySize = Size(bodyWidth, bodyHeight),
        cornerRadius = CornerRadius(bodyWidth * 0.30f, bodyWidth * 0.30f),
        bodyColor = bodyColor
    )

    // Front windshield (swept upward -> narrower at roof)
    drawWindshieldTrapezoid(
        topLeftX = bodyLeft + bodyWidth * 0.14f,
        topRightX = bodyRight - bodyWidth * 0.14f,
        bottomLeftX = bodyLeft + bodyWidth * 0.21f,
        bottomRightX = bodyRight - bodyWidth * 0.21f,
        topY = h * 0.24f,
        bottomY = h * 0.42f
    )
    // Roof panel highlight
    drawRoundRect(
        color = TTColor.RadarTopDownRoofHighlight,
        topLeft = Offset(bodyLeft + bodyWidth * 0.22f, h * 0.44f),
        size = Size(bodyWidth * 0.56f, h * 0.28f),
        cornerRadius = CornerRadius(bodyWidth * 0.12f, bodyWidth * 0.12f)
    )
    // Rear hatch glass
    drawWindshieldTrapezoid(
        topLeftX = bodyLeft + bodyWidth * 0.22f,
        topRightX = bodyRight - bodyWidth * 0.22f,
        bottomLeftX = bodyLeft + bodyWidth * 0.16f,
        bottomRightX = bodyRight - bodyWidth * 0.16f,
        topY = h * 0.74f,
        bottomY = h * 0.86f
    )

    drawHeadAndTailLights(
        bodyLeft = bodyLeft,
        bodyWidth = bodyWidth,
        headY = h * 0.065f,
        tailY = h * 0.895f,
        lampHeight = h * 0.045f,
        isStandstillHeld = isStandstillHeld
    )
}

private fun DrawScope.drawSedanOverhead(bodyColor: Color, isStandstillHeld: Boolean = false) {
    val w = size.width
    val h = size.height
    val bodyLeft = w * 0.12f
    val bodyRight = w * 0.88f
    val bodyWidth = bodyRight - bodyLeft
    drawTiresAndMirrors(
        bodyLeft = bodyLeft,
        bodyRight = bodyRight,
        tireTopFractions = listOf(0.15f to 0.31f, 0.68f to 0.84f),
        mirrorTopFraction = 0.29f
    )
    drawChassisWithDualRim(
        topLeft = Offset(bodyLeft, h * 0.035f),
        bodySize = Size(bodyWidth, h * 0.93f),
        cornerRadius = CornerRadius(bodyWidth * 0.26f, bodyWidth * 0.26f),
        bodyColor = bodyColor
    )
    drawSedanCabinDetails(bodyLeft, bodyRight, bodyWidth, h)
    drawHeadAndTailLights(
        bodyLeft = bodyLeft,
        bodyWidth = bodyWidth,
        headY = h * 0.055f,
        tailY = h * 0.905f,
        lampHeight = h * 0.042f,
        isStandstillHeld = isStandstillHeld
    )
}

private fun DrawScope.drawSedanCabinDetails(bodyLeft: Float, bodyRight: Float, bodyWidth: Float, h: Float) {
    drawRoundRect(
        color = TTColor.RadarTopDownRoofHighlight,
        topLeft = Offset(bodyLeft + bodyWidth * 0.20f, h * 0.10f),
        size = Size(bodyWidth * 0.60f, h * 0.14f),
        cornerRadius = CornerRadius(bodyWidth * 0.10f, bodyWidth * 0.10f)
    )
    drawWindshieldTrapezoid(
        topLeftX = bodyLeft + bodyWidth * 0.13f,
        topRightX = bodyRight - bodyWidth * 0.13f,
        bottomLeftX = bodyLeft + bodyWidth * 0.20f,
        bottomRightX = bodyRight - bodyWidth * 0.20f,
        topY = h * 0.26f,
        bottomY = h * 0.43f
    )
    val sideWindowW = bodyWidth * 0.08f
    val sideWindowTop = h * 0.44f
    val sideWindowH = h * 0.23f
    drawRoundRect(
        color = TTColor.RadarTopDownWindshield,
        topLeft = Offset(bodyLeft + bodyWidth * 0.10f, sideWindowTop),
        size = Size(sideWindowW, sideWindowH),
        cornerRadius = CornerRadius(sideWindowW * 0.4f, sideWindowW * 0.4f)
    )
    drawRoundRect(
        color = TTColor.RadarTopDownWindshield,
        topLeft = Offset(bodyRight - bodyWidth * 0.10f - sideWindowW, sideWindowTop),
        size = Size(sideWindowW, sideWindowH),
        cornerRadius = CornerRadius(sideWindowW * 0.4f, sideWindowW * 0.4f)
    )
    drawRoundRect(
        color = TTColor.RadarTopDownRoofHighlight,
        topLeft = Offset(bodyLeft + bodyWidth * 0.22f, h * 0.45f),
        size = Size(bodyWidth * 0.56f, h * 0.22f),
        cornerRadius = CornerRadius(bodyWidth * 0.10f, bodyWidth * 0.10f)
    )
    drawWindshieldTrapezoid(
        topLeftX = bodyLeft + bodyWidth * 0.21f,
        topRightX = bodyRight - bodyWidth * 0.21f,
        bottomLeftX = bodyLeft + bodyWidth * 0.15f,
        bottomRightX = bodyRight - bodyWidth * 0.15f,
        topY = h * 0.69f,
        bottomY = h * 0.80f
    )
}

private fun DrawScope.drawTruckOverhead(bodyColor: Color, isStandstillHeld: Boolean = false) {
    val w = size.width
    val h = size.height
    val trailerLeft = w * 0.11f
    val trailerRight = w * 0.89f
    val trailerWidth = trailerRight - trailerLeft
    val cabInset = trailerWidth * 0.05f
    val cabLeft = trailerLeft + cabInset
    val cabRight = trailerRight - cabInset
    val cabWidth = cabRight - cabLeft

    drawTiresAndMirrors(
        bodyLeft = cabLeft,
        bodyRight = cabRight,
        tireTopFractions = listOf(0.08f to 0.19f),
        mirrorTopFraction = 0.095f
    )
    // Paint rear tires, fifth-wheel hitch (y = 0.24h..0.34h), and trailer before cab so the cab's
    // bottom dual-rim border stays cleanly on top of the hitch (ATT-10894 Stage 6 Bounce 1/5).
    drawTruckTrailer(trailerLeft, trailerRight, trailerWidth, w, h, bodyColor)
    drawTruckCab(cabLeft, cabRight, cabWidth, h, bodyColor)
    drawHeadAndTailLights(
        bodyLeft = cabLeft,
        bodyWidth = cabWidth,
        headY = h * 0.042f,
        tailY = h * 0.918f,
        lampHeight = h * 0.030f,
        isStandstillHeld = isStandstillHeld
    )
}

private fun DrawScope.drawTruckCab(
    cabLeft: Float,
    cabRight: Float,
    cabWidth: Float,
    h: Float,
    bodyColor: Color
) {
    drawChassisWithDualRim(
        topLeft = Offset(cabLeft, h * 0.03f),
        bodySize = Size(cabWidth, h * 0.23f),
        cornerRadius = CornerRadius(cabWidth * 0.20f, cabWidth * 0.20f),
        bodyColor = bodyColor
    )
    drawWindshieldTrapezoid(
        topLeftX = cabLeft + cabWidth * 0.11f,
        topRightX = cabRight - cabWidth * 0.11f,
        bottomLeftX = cabLeft + cabWidth * 0.16f,
        bottomRightX = cabRight - cabWidth * 0.16f,
        topY = h * 0.09f,
        bottomY = h * 0.175f
    )
    drawRoundRect(
        color = TTColor.RadarTopDownRoofHighlight,
        topLeft = Offset(cabLeft + cabWidth * 0.16f, h * 0.185f),
        size = Size(cabWidth * 0.68f, h * 0.055f),
        cornerRadius = CornerRadius(cabWidth * 0.08f, cabWidth * 0.08f)
    )
}

private fun DrawScope.drawTruckTrailer(
    trailerLeft: Float,
    trailerRight: Float,
    trailerWidth: Float,
    w: Float,
    h: Float,
    bodyColor: Color
) {
    val tireW = w * 0.10f
    val tireCorner = CornerRadius(tireW * 0.35f, tireW * 0.35f)
    for ((startFrac, endFrac) in listOf(0.68f to 0.78f, 0.81f to 0.91f)) {
        val top = h * startFrac
        val tireSize = Size(tireW, h * (endFrac - startFrac))
        drawRoundRect(TTColor.RadarTopDownTire, Offset(trailerLeft - tireW * 0.50f, top), tireSize, tireCorner)
        drawRoundRect(TTColor.RadarTopDownTire, Offset(trailerRight - tireW * 0.50f, top), tireSize, tireCorner)
    }
    drawRect(
        color = TTColor.RadarTopDownTire,
        topLeft = Offset(trailerLeft + trailerWidth * 0.24f, h * 0.24f),
        size = Size(trailerWidth * 0.52f, h * 0.10f)
    )
    val trailerTop = h * 0.30f
    val trailerHeight = h * 0.66f
    drawChassisWithDualRim(
        topLeft = Offset(trailerLeft, trailerTop),
        bodySize = Size(trailerWidth, trailerHeight),
        cornerRadius = CornerRadius(trailerWidth * 0.10f, trailerWidth * 0.10f),
        bodyColor = bodyColor
    )
    drawRoundRect(
        color = TTColor.RadarTopDownRoofHighlight,
        topLeft = Offset(trailerLeft + trailerWidth * 0.10f, trailerTop + trailerHeight * 0.05f),
        size = Size(trailerWidth * 0.80f, trailerHeight * 0.86f),
        cornerRadius = CornerRadius(trailerWidth * 0.05f, trailerWidth * 0.05f)
    )
    val ribStroke = 1.25.dp.toPx()
    for (ribFrac in listOf(0.22f, 0.42f, 0.62f, 0.80f)) {
        val ribY = trailerTop + trailerHeight * ribFrac
        drawLine(
            color = TTColor.RadarTopDownTrailerRib,
            start = Offset(trailerLeft + trailerWidth * 0.09f, ribY),
            end = Offset(trailerRight - trailerWidth * 0.09f, ribY),
            strokeWidth = ribStroke
        )
    }
}

@Preview(name = "Radar FullScreen TopDown - Multi-Range Light (5/20/60/150m)", showBackground = true)
@Composable
private fun PreviewRadarTopDownVehiclesLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.width(360.dp).height(540.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 5f,
                            approachSpeedMps = 25f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            lateralOffsetMeters = -2.0f,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 20f,
                            approachSpeedMps = 20f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            lateralOffsetMeters = -0.9f,
                            laneState = LaneState.CHANGING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        ),
                        RadarTarget(
                            targetId = 3,
                            rangeMeters = 60f,
                            approachSpeedMps = 13f,
                            threatLevel = ThreatLevel.APPROACHING,
                            lateralOffsetMeters = 0.0f,
                            laneState = LaneState.IN_RIDER_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                        ),
                        RadarTarget(
                            targetId = 4,
                            rangeMeters = 150f,
                            approachSpeedMps = 10f,
                            threatLevel = ThreatLevel.APPROACHING,
                            lateralOffsetMeters = -1.6f,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                        )
                    ),
                    source = RadarSource.BLE
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Preview(
    name = "Radar FullScreen TopDown - Multi-Range Dark AMOLED (5/20/60/150m)",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarTopDownVehiclesDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(360.dp).height(540.dp)) {
            RadarEdgeOverlay(
                radarState = RadarState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                    targets = listOf(
                        RadarTarget(
                            targetId = 1,
                            rangeMeters = 5f,
                            approachSpeedMps = 24f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            lateralOffsetMeters = -2.0f,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        ),
                        RadarTarget(
                            targetId = 2,
                            rangeMeters = 20f,
                            approachSpeedMps = 18f,
                            threatLevel = ThreatLevel.FAST_APPROACHING,
                            lateralOffsetMeters = -0.8f,
                            laneState = LaneState.CHANGING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.CAR
                        ),
                        RadarTarget(
                            targetId = 3,
                            rangeMeters = 60f,
                            approachSpeedMps = 12f,
                            threatLevel = ThreatLevel.APPROACHING,
                            lateralOffsetMeters = 0.0f,
                            laneState = LaneState.IN_RIDER_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                        ),
                        RadarTarget(
                            targetId = 4,
                            rangeMeters = 150f,
                            approachSpeedMps = 10f,
                            threatLevel = ThreatLevel.APPROACHING,
                            lateralOffsetMeters = -1.6f,
                            laneState = LaneState.PASSING_LANE,
                            vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                        )
                    ),
                    source = RadarSource.BLE
                ),
                edgeSide = RadarEdgeSide.FULL_SCREEN,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
