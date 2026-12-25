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

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val NEON_FILL_ALPHA = 0.18f
private const val NEON_GLOW_ALPHA = 0.28f
private const val NEON_GLASS_FILL_ALPHA = 0.14f
private const val NEON_INTERIOR_STROKE_ALPHA = 0.85f
private const val NEON_RIB_STROKE_ALPHA = 0.72f
private const val NEON_TIRE_STROKE_ALPHA = 0.65f
private const val NEON_HEADLAMP_GLOW_ALPHA = 0.42f
private const val NEON_TAILLIGHT_GLOW_ALPHA = 0.40f
private const val BEAM_CORE_START_ALPHA = 0.92f
private const val BEAM_CORE_MID_ALPHA = 0.34f
private const val BEAM_CAR_LENGTH_FACTOR = 1.45f
private const val BEAM_TRUCK_LENGTH_FACTOR = 1.15f
private const val BEAM_CORE_LENGTH_RATIO = 0.78f
private const val BEAM_OUTER_SPREAD_FACTOR = 0.48f
private const val BEAM_INNER_SPREAD_FACTOR = 0.20f
private const val BEAM_CORE_SPREAD_FACTOR = 0.22f
private const val PIXEL_OVERLAP_PX = 0.6f
private const val RETRO_BEAM_STEPS = 10
private const val RETRO_BEAM_START_ALPHA = 0.82f
private const val RETRO_BEAM_END_ALPHA = 0.06f
private const val RETRO_BEAM_SPREAD_PER_STEP = 0.32f
private const val RETRO_BEAM_LEFT_COL = 2f
private const val RETRO_BEAM_RIGHT_COL_OFFSET = 4
private const val RETRO_BEAM_LAMP_SPAN_COLS = 2f
private const val RETRO_BEAM_STEP_HEIGHT_CELLS = 2.2f
private const val RETRO_BEAM_OUTER_WIDTH_FACTOR = 1.4f
private const val RETRO_BEAM_INNER_SHIFT_FACTOR = 0.4f
private const val RETRO_DARK_TIRE_STROKE_ALPHA = 0.55f

private val NEON_GLOW_WIDTH = 4.2.dp
private val NEON_PRIMARY_STROKE_WIDTH = 1.75.dp
private val NEON_DETAIL_STROKE_WIDTH = 1.15.dp
private val NEON_TIRE_STROKE_WIDTH = 0.9.dp
private val NEON_TAILLIGHT_GLOW_PAD = 1.8.dp
private val NEON_HEADLAMP_GLOW_PAD = 1.2.dp

private const val COMPACT_BODY_LEFT = 0.13f
private const val COMPACT_BODY_RIGHT = 0.87f
private const val COMPACT_BODY_TOP = 0.04f
private const val COMPACT_BODY_HEIGHT = 0.92f
private const val COMPACT_CORNER_RATIO = 0.30f
private const val COMPACT_HEAD_Y = 0.065f
private const val COMPACT_TAIL_Y = 0.895f
private const val COMPACT_LAMP_H = 0.045f
private const val COMPACT_MIRROR_Y = 0.29f
private const val COMPACT_FW_OUTER = 0.14f
private const val COMPACT_FW_INNER = 0.21f
private const val COMPACT_FW_TOP = 0.24f
private const val COMPACT_FW_BOTTOM = 0.42f
private const val COMPACT_ROOF_INSET = 0.22f
private const val COMPACT_ROOF_TOP = 0.44f
private const val COMPACT_ROOF_WIDTH = 0.56f
private const val COMPACT_ROOF_HEIGHT = 0.28f
private const val COMPACT_ROOF_CORNER = 0.12f
private const val COMPACT_RW_TOP_INSET = 0.22f
private const val COMPACT_RW_BOTTOM_INSET = 0.16f
private const val COMPACT_RW_TOP = 0.74f
private const val COMPACT_RW_BOTTOM = 0.86f

private const val SEDAN_BODY_LEFT = 0.12f
private const val SEDAN_BODY_RIGHT = 0.88f
private const val SEDAN_BODY_TOP = 0.035f
private const val SEDAN_BODY_HEIGHT = 0.93f
private const val SEDAN_CORNER_RATIO = 0.26f
private const val SEDAN_HEAD_Y = 0.055f
private const val SEDAN_TAIL_Y = 0.905f
private const val SEDAN_LAMP_H = 0.042f
private const val SEDAN_MIRROR_Y = 0.29f
private const val SEDAN_HOOD_TOP_INSET = 0.26f
private const val SEDAN_HOOD_BOTTOM_INSET = 0.22f
private const val SEDAN_HOOD_TOP = 0.10f
private const val SEDAN_HOOD_BOTTOM = 0.23f
private const val SEDAN_FW_OUTER = 0.13f
private const val SEDAN_FW_INNER = 0.20f
private const val SEDAN_FW_TOP = 0.26f
private const val SEDAN_FW_BOTTOM = 0.43f
private const val SEDAN_ROOF_INSET = 0.22f
private const val SEDAN_ROOF_TOP = 0.45f
private const val SEDAN_ROOF_WIDTH = 0.56f
private const val SEDAN_ROOF_HEIGHT = 0.22f
private const val SEDAN_ROOF_CORNER = 0.10f
private const val SEDAN_RW_TOP_INSET = 0.21f
private const val SEDAN_RW_BOTTOM_INSET = 0.15f
private const val SEDAN_RW_TOP = 0.69f
private const val SEDAN_RW_BOTTOM = 0.80f

private const val TRUCK_TRAILER_LEFT = 0.11f
private const val TRUCK_TRAILER_RIGHT = 0.89f
private const val TRUCK_CAB_INSET_RATIO = 0.05f
private const val TRUCK_CAB_TOP = 0.03f
private const val TRUCK_CAB_HEIGHT = 0.23f
private const val TRUCK_CAB_CORNER_RATIO = 0.20f
private const val TRUCK_CAB_MIRROR_Y = 0.095f
private const val TRUCK_CAB_FW_OUTER = 0.11f
private const val TRUCK_CAB_FW_INNER = 0.16f
private const val TRUCK_CAB_FW_TOP = 0.09f
private const val TRUCK_CAB_FW_BOTTOM = 0.175f
private const val TRUCK_TRAILER_TOP = 0.30f
private const val TRUCK_TRAILER_HEIGHT = 0.66f
private const val TRUCK_TRAILER_CORNER_RATIO = 0.10f
private const val TRUCK_RIB_INSET = 0.09f
private const val TRUCK_HEAD_Y = 0.042f
private const val TRUCK_TAIL_Y = 0.918f
private const val TRUCK_LAMP_H = 0.030f

private const val LAMP_WIDTH_RATIO = 0.22f
private const val LAMP_INSET_RATIO = 0.11f
private const val TIRE_WIDTH_RATIO = 0.11f
private const val TIRE_CORNER_RATIO = 0.40f
private const val TIRE_LEFT_OVERHANG = 0.55f
private const val TIRE_RIGHT_OVERHANG = 0.45f
private const val TRUCK_TIRE_WIDTH_RATIO = 0.10f
private const val TRUCK_TIRE_CORNER_RATIO = 0.35f
private const val MIRROR_WIDTH_RATIO = 0.11f
private const val MIRROR_HEIGHT_RATIO = 0.045f
private const val MIRROR_CORNER_RATIO = 0.45f
private const val MIRROR_LEFT_OVERHANG = 0.72f
private const val MIRROR_RIGHT_OVERHANG = 0.28f
private const val DOUBLE_FACTOR = 2f
private const val HALF = 0.5f

private val COMPACT_TIRE_SPANS = listOf(0.17f to 0.34f, 0.66f to 0.83f)
private val SEDAN_TIRE_SPANS = listOf(0.15f to 0.31f, 0.68f to 0.84f)
private val TRUCK_CAB_TIRE_SPANS = listOf(0.08f to 0.19f)
private val TRUCK_REAR_TIRE_SPANS = listOf(0.68f to 0.78f, 0.81f to 0.91f)
private val TRUCK_RIB_FRACTIONS = listOf(0.22f, 0.42f, 0.62f, 0.80f)
private val NEON_BEAM_OUTER_COLORS = listOf(
    TTColor.RadarNeonHeadlightBeamEnd,
    TTColor.RadarNeonHeadlightBeamMid,
    TTColor.RadarNeonHeadlightBeamStart
)
private val NEON_BEAM_CORE_COLORS = listOf(
    TTColor.RadarNeonHeadlightBeamEnd,
    TTColor.RadarNeonHeadlightCore.copy(alpha = BEAM_CORE_MID_ALPHA),
    TTColor.RadarNeonHeadlightCore.copy(alpha = BEAM_CORE_START_ALPHA)
)

private val RETRO_COMPACT_GRID = arrayOf(
    "..OOOOOOOO..",
    ".OLLBBBBLLO.",
    ".OBBHHHHBBO.",
    "TOBDDDDDDBOT",
    "TOBGGGGGGBOT",
    "TOBGSGGGGBOT",
    "TOBGGGGGGBOT",
    ".OBBHHHHBBO.",
    ".OBBHHHHBBO.",
    ".OBBHHHHBBO.",
    ".OBBHHHHBBO.",
    ".OBBHHHHBBO.",
    ".OBBDDDDBBO.",
    "TOBGGGGGGBOT",
    "TOBGGGGGGBOT",
    "TOBDDDDDDBOT",
    "TOBBBBBBBBOT",
    ".OBBBBBBBBO.",
    ".ORROBBORRO.",
    "..OOOOOOOO.."
)

private val RETRO_SEDAN_GRID = arrayOf(
    "..OOOOOOOOOO..",
    ".OLLBBBBBBLLO.",
    ".OBBBHHHHBBBO.",
    "TOBBHHHHHHBBOT",
    "TOBDDDDDDDDBOT",
    "TOBGGGGGGGGBOT",
    "TOBGSGGGGGGBOT",
    ".OBGGGGGGGGBO.",
    ".OGBHHHHHHBGO.",
    ".OGBHHHHHHBGO.",
    ".OGBHHHHHHBGO.",
    ".OGBHHHHHHBGO.",
    ".OGBHHHHHHBGO.",
    ".OBBDDDDDDBBO.",
    "TOBGGGGGGGGBOT",
    "TOBGGGGGGGGBOT",
    "TOBDDDDDDDDBOT",
    "TOBBBBBBBBBBOT",
    ".OBBBHHHHBBBO.",
    ".OBBBBBBBBBBO.",
    ".ORROBBBBORRO.",
    "..OOOOOOOOOO.."
)

private val RETRO_TRUCK_GRID = arrayOf(
    "..OOOOOOOOOOOO..",
    ".OLLBBBBBBBBLLO.",
    ".OBBBHHHHHHBBBO.",
    "TOBGGGGGGGGGGBOT",
    "TOBGSGGGGGGGGBOT",
    "TOBGGGGGGGGGGBOT",
    ".OBBBHHHHHHBBBO.",
    ".OOOOOOOOOOOOOO.",
    "....OTTTTTTO....",
    ".OOOOOOOOOOOOOO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBDDDDDDDDBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBDDDDDDDDBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBHHHHHHHHBBO.",
    ".OBBHHHHHHHHBBO.",
    "TOBBDDDDDDDDBBOT",
    "TOBBHHHHHHHHBBOT",
    "TOBBHHHHHHHHBBOT",
    ".OBBHHHHHHHHBBO.",
    "TOBBDDDDDDDDBBOT",
    "TOBBHHHHHHHHBBOT",
    "TOBBHHHHHHHHBBOT",
    ".OBBBBBBBBBBBBO.",
    ".ORRROBBBBORRRO.",
    ".OOOOOOOOOOOOOO."
)

/**
 * Pure render configuration for Smart Overlay vehicle Canvas artwork (`REQ-TRK-098.2`/`.3`,
 * `REQ-TRK-110.4`, `ATT-10692`, `ATT-10894`).
 */
internal data class SmartOverlayVehicleRenderSpec(
    val silhouette: TopDownSilhouetteKind,
    val threatLevel: ThreatLevel,
    val baseThreatColor: Color,
    val isDarkSurface: Boolean,
    val isNightOrTunnel: Boolean,
    val isStandstillHeld: Boolean = false
)

/**
 * Resolves the luminous neon outline color for Dark/AMOLED Neon Wireframe rendering (`REQ-TRK-098.2`,
 * `REQ-TRK-110.4`). Standstill-held stopped vehicles always resolve to desaturated gray.
 */
internal fun resolveNeonWireframeColor(
    threatLevel: ThreatLevel,
    fallback: Color,
    isStandstillHeld: Boolean = false
): Color = when {
    isStandstillHeld -> TTColor.RadarStandstillGrayDark
    threatLevel == ThreatLevel.FAST_APPROACHING -> TTColor.RadarNeonRed
    threatLevel == ThreatLevel.APPROACHING -> TTColor.RadarNeonAmber
    else -> fallback
}

private data class RetroPixelPalette(
    val outline: Color,
    val body: Color,
    val dark: Color,
    val highlight: Color,
    val glass: Color,
    val gleam: Color,
    val tire: Color,
    val headlight: Color,
    val taillight: Color
)

internal data class BeamConeGeometry(
    val lampCenterX: Float,
    val lampWidth: Float,
    val headY: Float,
    val beamTopY: Float,
    val leftSpread: Float,
    val rightSpread: Float
)

internal data class WindshieldGeometry(
    val topLeftX: Float,
    val topRightX: Float,
    val bottomLeftX: Float,
    val bottomRightX: Float,
    val topY: Float,
    val bottomY: Float
)

internal data class NeonVehicleGeometryCache(
    val outerBrush: Brush,
    val coreBrush: Brush,
    val leftOuterCone: BeamConeGeometry,
    val rightOuterCone: BeamConeGeometry,
    val leftCoreCone: BeamConeGeometry,
    val rightCoreCone: BeamConeGeometry,
    val frontWindshield: WindshieldGeometry,
    val rearWindshield: WindshieldGeometry?
)

/**
 * Reusable per-marker Canvas draw cache avoiding per-frame [Path], [Brush], [Stroke], and geometry
 * allocations during 60 fps Smart Overlay redraws (`REQ-TRK-098.5`, `ATT-10692`).
 */
internal class NeonVehicleDrawCache {
    val reusablePath: Path = Path()

    private var cachedDensity: Float = Float.NaN
    lateinit var glowStroke: Stroke
        private set
    lateinit var primaryStroke: Stroke
        private set
    lateinit var detailStroke: Stroke
        private set
    lateinit var tireStroke: Stroke
        private set

    private var cachedWidth: Float = Float.NaN
    private var cachedHeight: Float = Float.NaN
    private var cachedSilhouette: TopDownSilhouetteKind? = null
    private var cachedGeometry: NeonVehicleGeometryCache? = null

    fun ensureStrokes(density: Float) {
        if (cachedDensity == density) return
        cachedDensity = density
        glowStroke = Stroke(width = NEON_GLOW_WIDTH.value * density)
        primaryStroke = Stroke(width = NEON_PRIMARY_STROKE_WIDTH.value * density)
        detailStroke = Stroke(width = NEON_DETAIL_STROKE_WIDTH.value * density)
        tireStroke = Stroke(width = NEON_TIRE_STROKE_WIDTH.value * density)
    }

    fun getOrCreateGeometry(
        width: Float,
        height: Float,
        silhouette: TopDownSilhouetteKind
    ): NeonVehicleGeometryCache {
        val existing = cachedGeometry
        val sameDimensions = cachedWidth == width && cachedHeight == height
        if (existing != null && sameDimensions && cachedSilhouette == silhouette) {
            return existing
        }
        val built = buildNeonVehicleGeometry(width, height, silhouette)
        cachedWidth = width
        cachedHeight = height
        cachedSilhouette = silhouette
        cachedGeometry = built
        return built
    }
}

private fun buildNeonVehicleGeometry(
    w: Float,
    h: Float,
    silhouette: TopDownSilhouetteKind
): NeonVehicleGeometryCache = when (silhouette) {
    TopDownSilhouetteKind.COMPACT_VEHICLE -> buildCompactNeonGeometry(w, h)
    TopDownSilhouetteKind.SEDAN -> buildSedanNeonGeometry(w, h)
    TopDownSilhouetteKind.TRUCK_OR_BUS -> buildTruckNeonGeometry(w, h)
}

private fun buildCompactNeonGeometry(w: Float, h: Float): NeonVehicleGeometryCache {
    val bodyLeft = w * COMPACT_BODY_LEFT
    val bodyRight = w * COMPACT_BODY_RIGHT
    val bodyWidth = bodyRight - bodyLeft
    return buildNeonGeometryForBounds(
        bodyLeft = bodyLeft,
        bodyWidth = bodyWidth,
        headY = h * COMPACT_HEAD_Y,
        beamLength = h * BEAM_CAR_LENGTH_FACTOR,
        frontWindshield = WindshieldGeometry(
            bodyLeft + bodyWidth * COMPACT_FW_OUTER,
            bodyRight - bodyWidth * COMPACT_FW_OUTER,
            bodyLeft + bodyWidth * COMPACT_FW_INNER,
            bodyRight - bodyWidth * COMPACT_FW_INNER,
            h * COMPACT_FW_TOP,
            h * COMPACT_FW_BOTTOM
        ),
        rearWindshield = WindshieldGeometry(
            bodyLeft + bodyWidth * COMPACT_RW_TOP_INSET,
            bodyRight - bodyWidth * COMPACT_RW_TOP_INSET,
            bodyLeft + bodyWidth * COMPACT_RW_BOTTOM_INSET,
            bodyRight - bodyWidth * COMPACT_RW_BOTTOM_INSET,
            h * COMPACT_RW_TOP,
            h * COMPACT_RW_BOTTOM
        )
    )
}

private fun buildSedanNeonGeometry(w: Float, h: Float): NeonVehicleGeometryCache {
    val bodyLeft = w * SEDAN_BODY_LEFT
    val bodyRight = w * SEDAN_BODY_RIGHT
    val bodyWidth = bodyRight - bodyLeft
    return buildNeonGeometryForBounds(
        bodyLeft = bodyLeft,
        bodyWidth = bodyWidth,
        headY = h * SEDAN_HEAD_Y,
        beamLength = h * BEAM_CAR_LENGTH_FACTOR,
        frontWindshield = WindshieldGeometry(
            bodyLeft + bodyWidth * SEDAN_FW_OUTER,
            bodyRight - bodyWidth * SEDAN_FW_OUTER,
            bodyLeft + bodyWidth * SEDAN_FW_INNER,
            bodyRight - bodyWidth * SEDAN_FW_INNER,
            h * SEDAN_FW_TOP,
            h * SEDAN_FW_BOTTOM
        ),
        rearWindshield = WindshieldGeometry(
            bodyLeft + bodyWidth * SEDAN_RW_TOP_INSET,
            bodyRight - bodyWidth * SEDAN_RW_TOP_INSET,
            bodyLeft + bodyWidth * SEDAN_RW_BOTTOM_INSET,
            bodyRight - bodyWidth * SEDAN_RW_BOTTOM_INSET,
            h * SEDAN_RW_TOP,
            h * SEDAN_RW_BOTTOM
        )
    )
}

private fun buildTruckNeonGeometry(w: Float, h: Float): NeonVehicleGeometryCache {
    val trailerLeft = w * TRUCK_TRAILER_LEFT
    val trailerRight = w * TRUCK_TRAILER_RIGHT
    val cabInset = (trailerRight - trailerLeft) * TRUCK_CAB_INSET_RATIO
    val cabLeft = trailerLeft + cabInset
    val cabRight = trailerRight - cabInset
    val cabWidth = cabRight - cabLeft
    return buildNeonGeometryForBounds(
        bodyLeft = cabLeft,
        bodyWidth = cabWidth,
        headY = h * TRUCK_HEAD_Y,
        beamLength = h * BEAM_TRUCK_LENGTH_FACTOR,
        frontWindshield = WindshieldGeometry(
            cabLeft + cabWidth * TRUCK_CAB_FW_OUTER,
            cabRight - cabWidth * TRUCK_CAB_FW_OUTER,
            cabLeft + cabWidth * TRUCK_CAB_FW_INNER,
            cabRight - cabWidth * TRUCK_CAB_FW_INNER,
            h * TRUCK_CAB_FW_TOP,
            h * TRUCK_CAB_FW_BOTTOM
        ),
        rearWindshield = null
    )
}

private fun buildNeonGeometryForBounds(
    bodyLeft: Float,
    bodyWidth: Float,
    headY: Float,
    beamLength: Float,
    frontWindshield: WindshieldGeometry,
    rearWindshield: WindshieldGeometry?
): NeonVehicleGeometryCache {
    val lampW = bodyWidth * LAMP_WIDTH_RATIO
    val inset = bodyWidth * LAMP_INSET_RATIO
    val leftCenterX = bodyLeft + inset + lampW * HALF
    val rightCenterX = bodyLeft + bodyWidth - inset - lampW * HALF
    val beamTopY = headY - beamLength
    val outerSpread = bodyWidth * BEAM_OUTER_SPREAD_FACTOR
    val innerSpread = bodyWidth * BEAM_INNER_SPREAD_FACTOR
    val coreTopY = headY - beamLength * BEAM_CORE_LENGTH_RATIO
    val coreSpread = bodyWidth * BEAM_CORE_SPREAD_FACTOR
    return NeonVehicleGeometryCache(
        outerBrush = Brush.verticalGradient(
            colors = NEON_BEAM_OUTER_COLORS,
            startY = beamTopY,
            endY = headY
        ),
        coreBrush = Brush.verticalGradient(
            colors = NEON_BEAM_CORE_COLORS,
            startY = coreTopY,
            endY = headY
        ),
        leftOuterCone = BeamConeGeometry(leftCenterX, lampW, headY, beamTopY, outerSpread, innerSpread),
        rightOuterCone = BeamConeGeometry(rightCenterX, lampW, headY, beamTopY, innerSpread, outerSpread),
        leftCoreCone = BeamConeGeometry(leftCenterX, lampW * HALF, headY, coreTopY, coreSpread, coreSpread * HALF),
        rightCoreCone = BeamConeGeometry(rightCenterX, lampW * HALF, headY, coreTopY, coreSpread * HALF, coreSpread),
        frontWindshield = frontWindshield,
        rearWindshield = rearWindshield
    )
}

/**
 * Exposes the pixel-art grid for [silhouette] so unit tests can assert structural horizontal symmetry.
 */
internal fun retroPixelGridFor(silhouette: TopDownSilhouetteKind): Array<String> = when (silhouette) {
    TopDownSilhouetteKind.COMPACT_VEHICLE -> RETRO_COMPACT_GRID
    TopDownSilhouetteKind.SEDAN -> RETRO_SEDAN_GRID
    TopDownSilhouetteKind.TRUCK_OR_BUS -> RETRO_TRUCK_GRID
}

private val RETRO_PALETTE_APPROACHING_LIGHT = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineLight,
    body = TTColor.RadarThreatAmber,
    dark = TTColor.RadarRetroAmberDark,
    highlight = TTColor.RadarRetroAmberHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarRetroGlassGleam,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarTopDownHeadlight,
    taillight = TTColor.RadarNeonTaillight
)
private val RETRO_PALETTE_APPROACHING_DARK = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineDark,
    body = TTColor.RadarNeonAmber,
    dark = TTColor.RadarRetroAmberDark,
    highlight = TTColor.RadarRetroAmberHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarRetroGlassGleam,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarNeonHeadlightCore,
    taillight = TTColor.RadarNeonTaillight
)
private val RETRO_PALETTE_FAST_LIGHT = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineLight,
    body = TTColor.RadarThreatRed,
    dark = TTColor.RadarRetroRedDark,
    highlight = TTColor.RadarRetroRedHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarRetroGlassGleam,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarTopDownHeadlight,
    taillight = TTColor.RadarNeonTaillight
)
private val RETRO_PALETTE_FAST_DARK = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineDark,
    body = TTColor.RadarNeonRed,
    dark = TTColor.RadarRetroRedDark,
    highlight = TTColor.RadarRetroRedHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarRetroGlassGleam,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarNeonHeadlightCore,
    taillight = TTColor.RadarNeonTaillight
)

private val RETRO_PALETTE_STANDSTILL_LIGHT = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineLight,
    body = TTColor.RadarStandstillGrayLight,
    dark = TTColor.RadarStandstillDarkShade,
    highlight = TTColor.RadarStandstillHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarStandstillHighlight,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarStandstillHeadlight,
    taillight = TTColor.RadarStandstillTaillight
)
private val RETRO_PALETTE_STANDSTILL_DARK = RetroPixelPalette(
    outline = TTColor.RadarRetroOutlineDark,
    body = TTColor.RadarStandstillGrayDark,
    dark = TTColor.RadarStandstillDarkShade,
    highlight = TTColor.RadarStandstillHighlight,
    glass = TTColor.RadarRetroGlass,
    gleam = TTColor.RadarStandstillHighlight,
    tire = TTColor.RadarRetroTire,
    headlight = TTColor.RadarStandstillHeadlight,
    taillight = TTColor.RadarStandstillTaillight
)

private fun resolveRetroPixelPalette(
    threatLevel: ThreatLevel,
    baseThreatColor: Color,
    isDarkSurface: Boolean,
    isStandstillHeld: Boolean = false
): RetroPixelPalette = when {
    isStandstillHeld && isDarkSurface -> RETRO_PALETTE_STANDSTILL_DARK
    isStandstillHeld -> RETRO_PALETTE_STANDSTILL_LIGHT
    threatLevel == ThreatLevel.FAST_APPROACHING && isDarkSurface -> RETRO_PALETTE_FAST_DARK
    threatLevel == ThreatLevel.FAST_APPROACHING -> RETRO_PALETTE_FAST_LIGHT
    threatLevel == ThreatLevel.APPROACHING && isDarkSurface -> RETRO_PALETTE_APPROACHING_DARK
    threatLevel == ThreatLevel.APPROACHING && baseThreatColor == TTColor.RadarThreatAmber ->
        RETRO_PALETTE_APPROACHING_LIGHT
    else -> RetroPixelPalette(
        outline = if (isDarkSurface) TTColor.RadarRetroOutlineDark else TTColor.RadarRetroOutlineLight,
        body = baseThreatColor,
        dark = TTColor.RadarRetroAmberDark,
        highlight = TTColor.RadarRetroAmberHighlight,
        glass = TTColor.RadarRetroGlass,
        gleam = TTColor.RadarRetroGlassGleam,
        tire = TTColor.RadarRetroTire,
        headlight = if (isDarkSurface) TTColor.RadarNeonHeadlightCore else TTColor.RadarTopDownHeadlight,
        taillight = TTColor.RadarNeonTaillight
    )
}

/**
 * Renders Dark/AMOLED Neon Wireframe top-down vehicles with translucent interiors so underlying
 * cockpit telemetry remains legible, plus `SmartRadarLightEngine`-driven Day (minimal headlamp bar)
 * vs. Night/Dusk/Tunnel (long glowing forward cones) headlight beams (`REQ-TRK-098.2`, `ATT-10692`).
 */
internal fun DrawScope.drawNeonWireframeVehicle(
    spec: SmartOverlayVehicleRenderSpec,
    cache: NeonVehicleDrawCache,
    includeNightBeams: Boolean = true
) {
    cache.ensureStrokes(density)
    val geometry = cache.getOrCreateGeometry(size.width, size.height, spec.silhouette)
    val neonColor = resolveNeonWireframeColor(spec.threatLevel, spec.baseThreatColor, spec.isStandstillHeld)
    val showNightBeams = spec.isNightOrTunnel && !spec.isStandstillHeld
    if (showNightBeams && includeNightBeams) {
        drawNeonHeadlightBeams(cache.reusablePath, geometry)
    }
    when (spec.silhouette) {
        TopDownSilhouetteKind.COMPACT_VEHICLE ->
            drawNeonCompactVehicle(neonColor, showNightBeams, spec.isStandstillHeld, cache, geometry)
        TopDownSilhouetteKind.SEDAN ->
            drawNeonSedanVehicle(neonColor, showNightBeams, spec.isStandstillHeld, cache, geometry)
        TopDownSilhouetteKind.TRUCK_OR_BUS ->
            drawNeonTruckVehicle(neonColor, showNightBeams, spec.isStandstillHeld, cache, geometry)
    }
}

/**
 * Renders unclipped forward night headlight beams in a dedicated layer (`alpha = 1.0f`) while
 * scaling beam opacity directly by [presenceAlpha] (`ATT-10926` Bounce 1/5). Keeps beams projecting
 * above `y = 0` visible throughout the entire `~2.5 s` fade-in/fade-out without `saveLayerAlpha`
 * clipping.
 */
private fun SmartOverlayVehicleRenderSpec.showsNightHeadlightBeams(): Boolean =
    isDarkSurface && isNightOrTunnel && !isStandstillHeld

internal fun DrawScope.drawSmartOverlayNightHeadlightBeams(
    vehicleStyle: RadarSmartOverlayVehicleStyle,
    spec: SmartOverlayVehicleRenderSpec,
    cache: NeonVehicleDrawCache,
    presenceAlpha: Float
) {
    val clampedAlpha = if (presenceAlpha.isFinite()) presenceAlpha.coerceIn(0.0f, 1.0f) else 1.0f
    if (!spec.showsNightHeadlightBeams() || clampedAlpha <= 0.0f) {
        return
    }
    cache.ensureStrokes(density)
    when (vehicleStyle) {
        RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES -> {
            val geometry = cache.getOrCreateGeometry(size.width, size.height, spec.silhouette)
            drawNeonHeadlightBeams(cache.reusablePath, geometry, alpha = clampedAlpha)
        }
        RadarSmartOverlayVehicleStyle.RETRO_PIXEL -> {
            val grid = retroPixelGridFor(spec.silhouette)
            val rows = grid.size
            val cols = grid[0].length
            drawRetroPixelHeadlightBeams(
                cols = cols,
                cellW = size.width / cols.toFloat(),
                cellH = size.height / rows.toFloat(),
                presenceAlpha = clampedAlpha
            )
        }
    }
}

private fun DrawScope.drawNeonHeadlightBeams(
    reusablePath: Path,
    geometry: NeonVehicleGeometryCache,
    alpha: Float = 1.0f
) {
    drawSingleBeamCone(reusablePath, geometry.leftOuterCone, geometry.outerBrush, alpha)
    drawSingleBeamCone(reusablePath, geometry.rightOuterCone, geometry.outerBrush, alpha)
    drawSingleBeamCone(reusablePath, geometry.leftCoreCone, geometry.coreBrush, alpha)
    drawSingleBeamCone(reusablePath, geometry.rightCoreCone, geometry.coreBrush, alpha)
}

private fun DrawScope.drawSingleBeamCone(
    path: Path,
    cone: BeamConeGeometry,
    brush: Brush,
    alpha: Float = 1.0f
) {
    val halfLamp = cone.lampWidth * HALF
    path.reset()
    path.moveTo(cone.lampCenterX - halfLamp, cone.headY)
    path.lineTo(cone.lampCenterX + halfLamp, cone.headY)
    path.lineTo(cone.lampCenterX + halfLamp + cone.rightSpread, cone.beamTopY)
    path.lineTo(cone.lampCenterX - halfLamp - cone.leftSpread, cone.beamTopY)
    path.close()
    drawPath(path = path, brush = brush, alpha = alpha)
}

private fun DrawScope.drawNeonChassis(
    topLeft: Offset,
    bodySize: Size,
    cornerRadius: CornerRadius,
    neonColor: Color,
    cache: NeonVehicleDrawCache
) {
    drawRoundRect(
        color = neonColor.copy(alpha = NEON_FILL_ALPHA),
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius
    )
    drawRoundRect(
        color = neonColor.copy(alpha = NEON_GLOW_ALPHA),
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius,
        style = cache.glowStroke
    )
    drawRoundRect(
        color = neonColor,
        topLeft = topLeft,
        size = bodySize,
        cornerRadius = cornerRadius,
        style = cache.primaryStroke
    )
}

private fun DrawScope.drawNeonOutlinedRect(
    topLeft: Offset,
    rectSize: Size,
    cornerRadius: CornerRadius,
    rimColor: Color,
    rimStroke: Stroke
) {
    drawRoundRect(TTColor.RadarNeonTireDark, topLeft, rectSize, cornerRadius)
    drawRoundRect(rimColor, topLeft, rectSize, cornerRadius, style = rimStroke)
}

private fun DrawScope.drawNeonTiresAndMirrors(
    bodyLeft: Float,
    bodyRight: Float,
    tireSpans: List<Pair<Float, Float>>,
    mirrorTopFraction: Float,
    neonColor: Color,
    tireStroke: Stroke
) {
    val w = size.width
    val h = size.height
    val tireW = w * TIRE_WIDTH_RATIO
    val tireCorner = CornerRadius(tireW * TIRE_CORNER_RATIO, tireW * TIRE_CORNER_RATIO)
    val rimColor = neonColor.copy(alpha = NEON_TIRE_STROKE_ALPHA)
    val leftTireX = bodyLeft - tireW * TIRE_LEFT_OVERHANG
    val rightTireX = bodyRight - tireW * TIRE_RIGHT_OVERHANG
    for ((startFrac, endFrac) in tireSpans) {
        val top = h * startFrac
        val tireSize = Size(tireW, h * (endFrac - startFrac))
        drawNeonOutlinedRect(Offset(leftTireX, top), tireSize, tireCorner, rimColor, tireStroke)
        drawNeonOutlinedRect(Offset(rightTireX, top), tireSize, tireCorner, rimColor, tireStroke)
    }
    val mirrorW = w * MIRROR_WIDTH_RATIO
    val mirrorH = h * MIRROR_HEIGHT_RATIO
    val mirrorY = h * mirrorTopFraction
    val mirrorSize = Size(mirrorW, mirrorH)
    val mirrorCorner = CornerRadius(mirrorH * MIRROR_CORNER_RATIO, mirrorH * MIRROR_CORNER_RATIO)
    val leftMirrorX = bodyLeft - mirrorW * MIRROR_LEFT_OVERHANG
    val rightMirrorX = bodyRight - mirrorW * MIRROR_RIGHT_OVERHANG
    drawNeonOutlinedRect(Offset(leftMirrorX, mirrorY), mirrorSize, mirrorCorner, rimColor, tireStroke)
    drawNeonOutlinedRect(Offset(rightMirrorX, mirrorY), mirrorSize, mirrorCorner, rimColor, tireStroke)
}

private fun DrawScope.drawNeonWindshield(
    path: Path,
    glass: WindshieldGeometry,
    neonColor: Color,
    detailStroke: Stroke
) {
    path.reset()
    path.moveTo(glass.topLeftX, glass.topY)
    path.lineTo(glass.topRightX, glass.topY)
    path.lineTo(glass.bottomRightX, glass.bottomY)
    path.lineTo(glass.bottomLeftX, glass.bottomY)
    path.close()
    drawPath(path = path, color = neonColor.copy(alpha = NEON_GLASS_FILL_ALPHA))
    drawPath(
        path = path,
        color = neonColor.copy(alpha = NEON_INTERIOR_STROKE_ALPHA),
        style = detailStroke
    )
}

private fun DrawScope.drawNeonHeadlamp(
    lampX: Float,
    headY: Float,
    lampSize: Size,
    corner: CornerRadius,
    headGlowPad: Float,
    isNightOrTunnel: Boolean,
    lampColor: Color
) {
    if (isNightOrTunnel) {
        drawRoundRect(
            color = lampColor.copy(alpha = NEON_HEADLAMP_GLOW_ALPHA),
            topLeft = Offset(lampX - headGlowPad, headY - headGlowPad),
            size = Size(
                lampSize.width + headGlowPad * DOUBLE_FACTOR,
                lampSize.height + headGlowPad * DOUBLE_FACTOR
            ),
            cornerRadius = corner
        )
    }
    drawRoundRect(
        color = lampColor,
        topLeft = Offset(lampX, headY),
        size = lampSize,
        cornerRadius = corner
    )
}

private fun DrawScope.drawNeonHeadAndTailBars(
    bodyLeft: Float,
    bodyWidth: Float,
    headY: Float,
    tailY: Float,
    lampHeight: Float,
    isNightOrTunnel: Boolean,
    isStandstillHeld: Boolean
) {
    val lampW = bodyWidth * LAMP_WIDTH_RATIO
    val inset = bodyWidth * LAMP_INSET_RATIO
    val corner = CornerRadius(lampHeight * HALF, lampHeight * HALF)
    val headGlowPad = NEON_HEADLAMP_GLOW_PAD.toPx()
    val lampSize = Size(lampW, lampHeight)
    val headColor = if (isStandstillHeld) TTColor.RadarStandstillHeadlight else TTColor.RadarNeonHeadlightCore
    val tailColor = if (isStandstillHeld) TTColor.RadarStandstillTaillight else TTColor.RadarNeonTaillight
    drawNeonHeadlamp(bodyLeft + inset, headY, lampSize, corner, headGlowPad, isNightOrTunnel, headColor)
    drawNeonHeadlamp(
        bodyLeft + bodyWidth - inset - lampW, headY, lampSize, corner, headGlowPad, isNightOrTunnel, headColor
    )
    val tailBarLeft = bodyLeft + inset
    val tailBarWidth = bodyWidth - inset * DOUBLE_FACTOR
    val tailGlowPad = NEON_TAILLIGHT_GLOW_PAD.toPx()
    if (!isStandstillHeld) {
        drawRoundRect(
            color = tailColor.copy(alpha = NEON_TAILLIGHT_GLOW_ALPHA),
            topLeft = Offset(tailBarLeft - tailGlowPad, tailY - tailGlowPad),
            size = Size(tailBarWidth + tailGlowPad * DOUBLE_FACTOR, lampHeight + tailGlowPad * DOUBLE_FACTOR),
            cornerRadius = corner
        )
    }
    drawRoundRect(
        color = tailColor,
        topLeft = Offset(tailBarLeft, tailY),
        size = Size(tailBarWidth, lampHeight),
        cornerRadius = corner
    )
}

private fun DrawScope.drawNeonCompactVehicle(
    neonColor: Color,
    isNightOrTunnel: Boolean,
    isStandstillHeld: Boolean,
    cache: NeonVehicleDrawCache,
    geometry: NeonVehicleGeometryCache
) {
    val w = size.width
    val h = size.height
    val bodyLeft = w * COMPACT_BODY_LEFT
    val bodyRight = w * COMPACT_BODY_RIGHT
    val bodyWidth = bodyRight - bodyLeft
    drawNeonTiresAndMirrors(bodyLeft, bodyRight, COMPACT_TIRE_SPANS, COMPACT_MIRROR_Y, neonColor, cache.tireStroke)
    drawNeonChassis(
        topLeft = Offset(bodyLeft, h * COMPACT_BODY_TOP),
        bodySize = Size(bodyWidth, h * COMPACT_BODY_HEIGHT),
        cornerRadius = CornerRadius(bodyWidth * COMPACT_CORNER_RATIO, bodyWidth * COMPACT_CORNER_RATIO),
        neonColor = neonColor,
        cache = cache
    )
    drawNeonWindshield(cache.reusablePath, geometry.frontWindshield, neonColor, cache.detailStroke)
    drawRoundRect(
        color = neonColor.copy(alpha = NEON_RIB_STROKE_ALPHA),
        topLeft = Offset(bodyLeft + bodyWidth * COMPACT_ROOF_INSET, h * COMPACT_ROOF_TOP),
        size = Size(bodyWidth * COMPACT_ROOF_WIDTH, h * COMPACT_ROOF_HEIGHT),
        cornerRadius = CornerRadius(bodyWidth * COMPACT_ROOF_CORNER, bodyWidth * COMPACT_ROOF_CORNER),
        style = cache.detailStroke
    )
    geometry.rearWindshield?.let { rear ->
        drawNeonWindshield(cache.reusablePath, rear, neonColor, cache.detailStroke)
    }
    drawNeonHeadAndTailBars(
        bodyLeft, bodyWidth, h * COMPACT_HEAD_Y, h * COMPACT_TAIL_Y, h * COMPACT_LAMP_H,
        isNightOrTunnel, isStandstillHeld
    )
}

private fun DrawScope.drawNeonSedanVehicle(
    neonColor: Color,
    isNightOrTunnel: Boolean,
    isStandstillHeld: Boolean,
    cache: NeonVehicleDrawCache,
    geometry: NeonVehicleGeometryCache
) {
    val w = size.width
    val h = size.height
    val bodyLeft = w * SEDAN_BODY_LEFT
    val bodyRight = w * SEDAN_BODY_RIGHT
    val bodyWidth = bodyRight - bodyLeft
    drawNeonTiresAndMirrors(bodyLeft, bodyRight, SEDAN_TIRE_SPANS, SEDAN_MIRROR_Y, neonColor, cache.tireStroke)
    drawNeonChassis(
        topLeft = Offset(bodyLeft, h * SEDAN_BODY_TOP),
        bodySize = Size(bodyWidth, h * SEDAN_BODY_HEIGHT),
        cornerRadius = CornerRadius(bodyWidth * SEDAN_CORNER_RATIO, bodyWidth * SEDAN_CORNER_RATIO),
        neonColor = neonColor,
        cache = cache
    )
    drawNeonSedanHoodAndRoof(bodyLeft, bodyRight, bodyWidth, h, neonColor, cache.detailStroke)
    drawNeonWindshield(cache.reusablePath, geometry.frontWindshield, neonColor, cache.detailStroke)
    geometry.rearWindshield?.let { rear ->
        drawNeonWindshield(cache.reusablePath, rear, neonColor, cache.detailStroke)
    }
    drawNeonHeadAndTailBars(
        bodyLeft, bodyWidth, h * SEDAN_HEAD_Y, h * SEDAN_TAIL_Y, h * SEDAN_LAMP_H,
        isNightOrTunnel, isStandstillHeld
    )
}

private fun DrawScope.drawNeonSedanHoodAndRoof(
    bodyLeft: Float,
    bodyRight: Float,
    bodyWidth: Float,
    h: Float,
    neonColor: Color,
    detailStroke: Stroke
) {
    val accentColor = neonColor.copy(alpha = NEON_RIB_STROKE_ALPHA)
    drawLine(
        color = accentColor,
        start = Offset(bodyLeft + bodyWidth * SEDAN_HOOD_TOP_INSET, h * SEDAN_HOOD_TOP),
        end = Offset(bodyLeft + bodyWidth * SEDAN_HOOD_BOTTOM_INSET, h * SEDAN_HOOD_BOTTOM),
        strokeWidth = detailStroke.width
    )
    drawLine(
        color = accentColor,
        start = Offset(bodyRight - bodyWidth * SEDAN_HOOD_TOP_INSET, h * SEDAN_HOOD_TOP),
        end = Offset(bodyRight - bodyWidth * SEDAN_HOOD_BOTTOM_INSET, h * SEDAN_HOOD_BOTTOM),
        strokeWidth = detailStroke.width
    )
    drawRoundRect(
        color = accentColor,
        topLeft = Offset(bodyLeft + bodyWidth * SEDAN_ROOF_INSET, h * SEDAN_ROOF_TOP),
        size = Size(bodyWidth * SEDAN_ROOF_WIDTH, h * SEDAN_ROOF_HEIGHT),
        cornerRadius = CornerRadius(bodyWidth * SEDAN_ROOF_CORNER, bodyWidth * SEDAN_ROOF_CORNER),
        style = detailStroke
    )
}

private fun DrawScope.drawNeonTruckVehicle(
    neonColor: Color,
    isNightOrTunnel: Boolean,
    isStandstillHeld: Boolean,
    cache: NeonVehicleDrawCache,
    geometry: NeonVehicleGeometryCache
) {
    val w = size.width
    val h = size.height
    val trailerLeft = w * TRUCK_TRAILER_LEFT
    val trailerRight = w * TRUCK_TRAILER_RIGHT
    val trailerWidth = trailerRight - trailerLeft
    val cabInset = trailerWidth * TRUCK_CAB_INSET_RATIO
    val cabLeft = trailerLeft + cabInset
    val cabRight = trailerRight - cabInset
    val cabWidth = cabRight - cabLeft
    drawNeonTiresAndMirrors(cabLeft, cabRight, TRUCK_CAB_TIRE_SPANS, TRUCK_CAB_MIRROR_Y, neonColor, cache.tireStroke)
    drawNeonTruckRearTires(trailerLeft, trailerRight, neonColor, cache.tireStroke)
    drawNeonChassis(
        topLeft = Offset(cabLeft, h * TRUCK_CAB_TOP),
        bodySize = Size(cabWidth, h * TRUCK_CAB_HEIGHT),
        cornerRadius = CornerRadius(cabWidth * TRUCK_CAB_CORNER_RATIO, cabWidth * TRUCK_CAB_CORNER_RATIO),
        neonColor = neonColor,
        cache = cache
    )
    drawNeonWindshield(cache.reusablePath, geometry.frontWindshield, neonColor, cache.detailStroke)
    val trailerTop = h * TRUCK_TRAILER_TOP
    val trailerHeight = h * TRUCK_TRAILER_HEIGHT
    drawNeonChassis(
        topLeft = Offset(trailerLeft, trailerTop),
        bodySize = Size(trailerWidth, trailerHeight),
        cornerRadius = CornerRadius(
            trailerWidth * TRUCK_TRAILER_CORNER_RATIO,
            trailerWidth * TRUCK_TRAILER_CORNER_RATIO
        ),
        neonColor = neonColor,
        cache = cache
    )
    val ribStroke = cache.detailStroke.width
    val ribColor = neonColor.copy(alpha = NEON_RIB_STROKE_ALPHA)
    for (ribFrac in TRUCK_RIB_FRACTIONS) {
        val ribY = trailerTop + trailerHeight * ribFrac
        drawLine(
            color = ribColor,
            start = Offset(trailerLeft + trailerWidth * TRUCK_RIB_INSET, ribY),
            end = Offset(trailerRight - trailerWidth * TRUCK_RIB_INSET, ribY),
            strokeWidth = ribStroke
        )
    }
    drawNeonHeadAndTailBars(
        cabLeft, cabWidth, h * TRUCK_HEAD_Y, h * TRUCK_TAIL_Y, h * TRUCK_LAMP_H,
        isNightOrTunnel, isStandstillHeld
    )
}

private fun DrawScope.drawNeonTruckRearTires(
    trailerLeft: Float,
    trailerRight: Float,
    neonColor: Color,
    tireStroke: Stroke
) {
    val w = size.width
    val h = size.height
    val tireW = w * TRUCK_TIRE_WIDTH_RATIO
    val tireCorner = CornerRadius(tireW * TRUCK_TIRE_CORNER_RATIO, tireW * TRUCK_TIRE_CORNER_RATIO)
    val rimColor = neonColor.copy(alpha = NEON_TIRE_STROKE_ALPHA)
    val leftTireX = trailerLeft - tireW * HALF
    val rightTireX = trailerRight - tireW * HALF
    for ((startFrac, endFrac) in TRUCK_REAR_TIRE_SPANS) {
        val top = h * startFrac
        val tireSize = Size(tireW, h * (endFrac - startFrac))
        drawNeonOutlinedRect(Offset(leftTireX, top), tireSize, tireCorner, rimColor, tireStroke)
        drawNeonOutlinedRect(Offset(rightTireX, top), tireSize, tireCorner, rimColor, tireStroke)
    }
}

/**
 * Renders opt-in 8-bit pixel-art top-down Canvas silhouettes for all 3 vehicle archetypes
 * (`COMPACT_VEHICLE`, `SEDAN`, `TRUCK_OR_BUS`) in amber/red across Light, Dark, and AMOLED themes,
 * with stepped glowing headlight beams in Dark/AMOLED during `DUSK_NIGHT` or tunnels
 * (`REQ-TRK-098.3`, `ATT-10692`).
 */
internal fun DrawScope.drawRetroPixelVehicle(
    spec: SmartOverlayVehicleRenderSpec,
    cache: NeonVehicleDrawCache,
    includeNightBeams: Boolean = true
) {
    cache.ensureStrokes(density)
    val grid = retroPixelGridFor(spec.silhouette)
    val rows = grid.size
    val cols = grid[0].length
    val cellW = size.width / cols.toFloat()
    val cellH = size.height / rows.toFloat()

    if (includeNightBeams && spec.showsNightHeadlightBeams()) {
        drawRetroPixelHeadlightBeams(cols = cols, cellW = cellW, cellH = cellH)
    }

    val palette = resolveRetroPixelPalette(
        spec.threatLevel, spec.baseThreatColor, spec.isDarkSurface, spec.isStandstillHeld
    )
    val tileSize = Size(cellW + PIXEL_OVERLAP_PX, cellH + PIXEL_OVERLAP_PX)
    val cellSize = Size(cellW, cellH)
    val darkTireRim = if (spec.isDarkSurface) {
        palette.body.copy(alpha = RETRO_DARK_TIRE_STROKE_ALPHA)
    } else {
        null
    }

    for (row in 0 until rows) {
        val line = grid[row]
        val y = row * cellH
        for (col in 0 until cols) {
            val cellChar = line[col]
            val color = mapRetroPixelCellColor(cellChar, palette) ?: continue
            val topLeft = Offset(col * cellW, y)
            drawRect(color = color, topLeft = topLeft, size = tileSize)
            if (cellChar == 'T' && darkTireRim != null) {
                drawRect(
                    color = darkTireRim,
                    topLeft = topLeft,
                    size = cellSize,
                    style = cache.tireStroke
                )
            }
        }
    }
}

private fun DrawScope.drawRetroPixelHeadlightBeams(
    cols: Int,
    cellW: Float,
    cellH: Float,
    presenceAlpha: Float = 1.0f
) {
    val rightLampStart = (cols - RETRO_BEAM_RIGHT_COL_OFFSET).toFloat()
    val beamStepHeight = cellH * RETRO_BEAM_STEP_HEIGHT_CELLS

    for (step in 0 until RETRO_BEAM_STEPS) {
        val progress = step.toFloat() / (RETRO_BEAM_STEPS - 1).toFloat()
        val alpha = (RETRO_BEAM_START_ALPHA * (1f - progress) + RETRO_BEAM_END_ALPHA * progress) * presenceAlpha
        val spreadCols = step.toFloat() * RETRO_BEAM_SPREAD_PER_STEP
        val bandTopY = -(step + 1) * beamStepHeight + cellH
        val bandColor = TTColor.RadarNeonHeadlightCore.copy(alpha = alpha.coerceIn(0f, 1f))
        val bandH = beamStepHeight + PIXEL_OVERLAP_PX
        val bandWidth = (RETRO_BEAM_LAMP_SPAN_COLS + spreadCols * RETRO_BEAM_OUTER_WIDTH_FACTOR) * cellW

        drawRect(
            color = bandColor,
            topLeft = Offset((RETRO_BEAM_LEFT_COL - spreadCols) * cellW, bandTopY),
            size = Size(bandWidth, bandH)
        )
        drawRect(
            color = bandColor,
            topLeft = Offset((rightLampStart - spreadCols * RETRO_BEAM_INNER_SHIFT_FACTOR) * cellW, bandTopY),
            size = Size(bandWidth, bandH)
        )
    }
}

private fun mapRetroPixelCellColor(cell: Char, palette: RetroPixelPalette): Color? = when (cell) {
    'O' -> palette.outline
    'B' -> palette.body
    'D' -> palette.dark
    'H' -> palette.highlight
    'G' -> palette.glass
    'S' -> palette.gleam
    'T' -> palette.tire
    'L' -> palette.headlight
    'R' -> palette.taillight
    else -> null
}
