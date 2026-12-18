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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor

/**
 * Compact, high-visibility horizontal segmented training zone gauge bar (REQ-UI-376, REQ-UI-390, REQ-UI-436).
 *
 * Partitions the bar into proportionally weighted contiguous segments (`state.segmentWeights`)
 * corresponding to the athlete's zone model (5-zone HR or 7-zone Power) with 10% clipped outer zones.
 * Renders a 4.dp high-contrast theme Primary Blue (`MaterialTheme.colorScheme.primary`) needle indicator
 * with contrasting halo outline centered vertically over the track, and centers the active zone label
 * (`"Z1"`..`"Z7"`) directly beneath the active zone segment using `MaterialTheme.colorScheme.onSurface`.
 * The currently active zone segment is rendered vertically elevated (1.6x track height) with rounded corners
 * for glance-based peripheral vision legibility (REQ-UI-436).
 * The outer container height unconditionally reserves the elevated active track height (1.6x track height + needle overhang)
 * to guarantee layout height invariance across live and stale states (ATT-4928).
 * When telemetry is stale or null, dims track opacity to 0.35 alpha, hides the needle, and keeps segments uniform.
 *
 * Adheres strictly to True-Black AMOLED contrast guidelines (REQ-UI-190, REQ-UI-220, Rule 23).
 *
 * @param state Immutable state containing segment colors, proportional segment weights, needle fraction, and active zone index.
 * @param modifier Composable modifier for layout customization.
 * @param trackHeight Height of the horizontal zone track (default 6.dp).
 * @param showBadge Whether to display the compact active zone badge (e.g. "Z3") centered beneath the active segment.
 */
@Composable
fun ZoneGaugeBar(
    state: ZoneGaugeState,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 6.dp,
    showBadge: Boolean = false
) {
    if (state.segmentColors.isEmpty()) return

    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isDarkSurface = TelemetryGraphColor.isDarkSurface(colorScheme)
    val resolvedSegmentColors = remember(state.useRunningFormThemePalette, state.segmentColors, isDarkSurface) {
        if (state.useRunningFormThemePalette) {
            (1..state.segmentColors.size).map { band ->
                TTColor.runningFormBandColor(band, isDarkTheme = isDarkSurface)
            }
        } else {
            state.segmentColors
        }
    }

    val isStale = state.needleFraction == null || !state.needleFraction.isFinite()
    val trackAlpha = if (isStale) 0.35f else 1.0f
    val reservedActiveTrackHeight = calculateReservedActiveTrackHeight(trackHeight)
    val barShape = remember(trackHeight) { RoundedCornerShape(trackHeight / 2) }
    val activeShape = remember(reservedActiveTrackHeight) { RoundedCornerShape(reservedActiveTrackHeight / 4) }
    val outlineBorderColor = colorScheme.outlineVariant.copy(alpha = 0.6f)
    val outlineBorder = remember(outlineBorderColor) {
        BorderStroke(width = 0.5.dp, color = outlineBorderColor)
    }
    val totalBarHeight = reservedActiveTrackHeight + 4.dp // 2dp needle overhang top & bottom
    val primaryNeedleColor = colorScheme.primary
    val badgeTextStyle = remember(typography) {
        typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        // 1. Full-Width Main Track + Needle Overlay (plain Box avoids subcomposition, REQ-UI-2800.13)
        var hasPositiveTrackWidth by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(totalBarHeight)
                .onSizeChanged { hasPositiveTrackWidth = it.width > 0 }
                .testTag("zone_gauge_bar_container"),
            contentAlignment = Alignment.Center
        ) {
            // Horizontal Segmented Track (weighted proportionally by state.segmentWeights)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(barShape)
                    .border(outlineBorder, barShape)
                    .background(colorScheme.surfaceVariant.copy(alpha = 0.3f))
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    resolvedSegmentColors.forEachIndexed { index, color ->
                        val segmentWeight = sanitizeSegmentWeight(state.segmentWeights.getOrElse(index) { 1f })
                        Box(
                            modifier = Modifier
                                .weight(segmentWeight)
                                .fillMaxHeight()
                                .background(color.copy(alpha = trackAlpha))
                        )
                        if (index < resolvedSegmentColors.lastIndex) {
                            Spacer(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(colorScheme.surface)
                            )
                        }
                    }
                }
            }

            // Elevated Active Zone Segment Pill (REQ-UI-436.1)
            if (!isStale && state.activeZoneIndex != null && state.activeZoneIndex in 1..resolvedSegmentColors.size) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(reservedActiveTrackHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    resolvedSegmentColors.forEachIndexed { index, color ->
                        val segmentWeight = sanitizeSegmentWeight(state.segmentWeights.getOrElse(index) { 1f })
                        if (index == state.activeZoneIndex - 1) {
                            Box(
                                modifier = Modifier
                                    .weight(segmentWeight)
                                    .height(reservedActiveTrackHeight)
                                    .clip(activeShape)
                                    .border(outlineBorder, activeShape)
                                    .background(color)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(segmentWeight))
                        }
                        if (index < resolvedSegmentColors.lastIndex) {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                    }
                }
            }

            // AMOLED-Safe Physiological Threshold Marker Ticks (REQ-SET-137, ATT-9626)
            // Drawn above zone track/active pill and below the live needle within invariant totalBarHeight.
            if (state.thresholdMarkers.isNotEmpty()) {
                val markersLabelSummary = remember(state.thresholdMarkers) {
                    state.thresholdMarkers.joinToString(", ") { marker ->
                        if (marker.rawValue != null) "${marker.label} ${marker.rawValue}" else marker.label
                    }
                }
                val markersContentDescription = stringResource(
                    R.string.zone_threshold_markers_cd,
                    markersLabelSummary
                )
                val markerAlpha = if (isStale) 0.72f else 1.0f
                val haloColor = TTColor.ZoneThresholdMarkerHalo.copy(alpha = 0.9f * markerAlpha)
                val primaryCoreColor = TTColor.ZoneThresholdMarkerPrimary.copy(alpha = markerAlpha)
                val cpCoreColor = TTColor.ZoneThresholdMarkerCp.copy(alpha = markerAlpha)
                val aerobicCoreColor = TTColor.ZoneThresholdMarkerAerobic.copy(alpha = markerAlpha)

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("zone_gauge_threshold_markers")
                        .semantics { contentDescription = markersContentDescription }
                ) {
                    if (size.width <= 0f) return@Canvas
                    val tickHalfHalo = 2.dp.toPx()
                    val haloStrokeWidth = 3.5.dp.toPx()
                    val coreStrokeWidth = 1.75.dp.toPx()
                    val dashInset = 1.dp.toPx()

                    state.thresholdMarkers.forEach { marker ->
                        if (!marker.fraction.isFinite() || size.width <= 0f) return@forEach
                        val cx = if (size.width <= tickHalfHalo * 2f) {
                            size.width / 2f
                        } else {
                            (marker.fraction.coerceIn(0.0f, 1.0f) * size.width)
                                .coerceIn(tickHalfHalo, size.width - tickHalfHalo)
                        }
                        val verticalInset = when (marker.style) {
                            ThresholdMarkerStyle.AEROBIC_THRESHOLD -> size.height * 0.12f
                            else -> 0.5.dp.toPx()
                        }
                        val topY = verticalInset
                        val bottomY = (size.height - verticalInset).coerceAtLeast(topY + 1f)
                        val coreColor = when (marker.style) {
                            ThresholdMarkerStyle.CRITICAL_POWER -> cpCoreColor
                            ThresholdMarkerStyle.AEROBIC_THRESHOLD -> aerobicCoreColor
                            ThresholdMarkerStyle.PRIMARY_THRESHOLD,
                            ThresholdMarkerStyle.CEILING -> primaryCoreColor
                        }

                        // Dark halo outline guarantees >= 21:1 contrast over all 5 HR / 7 Power zone colors
                        drawLine(
                            color = haloColor,
                            start = Offset(cx, topY),
                            end = Offset(cx, bottomY),
                            strokeWidth = haloStrokeWidth,
                            cap = StrokeCap.Round
                        )
                        // High-contrast crisp core tick
                        if (marker.style == ThresholdMarkerStyle.CRITICAL_POWER && (bottomY - topY) > 6.dp.toPx()) {
                            // Subtle dual-segment notch distinguishes CP cleanly when adjacent to FTP
                            val midY = (topY + bottomY) / 2f
                            drawLine(
                                color = coreColor,
                                start = Offset(cx, topY),
                                end = Offset(cx, (midY - dashInset).coerceAtLeast(topY)),
                                strokeWidth = coreStrokeWidth,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = coreColor,
                                start = Offset(cx, (midY + dashInset).coerceAtMost(bottomY)),
                                end = Offset(cx, bottomY),
                                strokeWidth = coreStrokeWidth,
                                cap = StrokeCap.Round
                            )
                        } else {
                            drawLine(
                                color = coreColor,
                                start = Offset(cx, topY),
                                end = Offset(cx, bottomY),
                                strokeWidth = coreStrokeWidth,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            // High-Contrast Primary Blue Needle Overlay (4.dp width + contrasting halo outline, REQ-STB-041.3)
            val needleFraction = state.needleFraction?.takeIf { it.isFinite() }
            if (needleFraction != null) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { if (hasPositiveTrackWidth) testTag = "zone_gauge_needle" }
                ) {
                    if (size.width <= 0f) return@Canvas
                    val effectiveNeedleWidthPx = 4.dp.toPx().coerceIn(0f, size.width)
                    val clampedCenterX = calculateClampedNeedleCenterX(
                        needleFraction,
                        size.width,
                        effectiveNeedleWidthPx
                    ) ?: return@Canvas
                    val needleLeft = clampedCenterX - effectiveNeedleWidthPx / 2f
                    val cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    drawRoundRect(
                        color = TTColor.ZoneGaugeTrack,
                        topLeft = Offset(needleLeft - 0.75.dp.toPx(), 0f),
                        size = Size(effectiveNeedleWidthPx + 1.5.dp.toPx(), size.height),
                        cornerRadius = cornerRadius,
                        style = Stroke(width = 1.dp.toPx())
                    )
                    drawRoundRect(
                        color = primaryNeedleColor,
                        topLeft = Offset(needleLeft, 0f),
                        size = Size(effectiveNeedleWidthPx, size.height),
                        cornerRadius = cornerRadius
                    )
                }
            }
        }

        // 2. Centered Under-Segment Active Zone Badge
        if (showBadge && state.activeZoneIndex != null && state.activeZoneIndex in 1..resolvedSegmentColors.size) {
            val activeIndex = state.activeZoneIndex - 1
            val badgeLabel = state.zoneLabels?.getOrNull(activeIndex) ?: "Z${state.activeZoneIndex}"
            if (state.useRunningFormThemePalette) {
                // Full-width centered badge prevents multi-character localized form words ("Mittel", "Dobra")
                // from clipping inside narrow 1/5 segment boxes on 2-column tiles at 130% scale (Rule 8.5).
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badgeLabel,
                        style = badgeTextStyle,
                        color = resolvedSegmentColors[activeIndex],
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("zone_gauge_badge")
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    resolvedSegmentColors.indices.forEach { index ->
                        val segmentWeight = sanitizeSegmentWeight(state.segmentWeights.getOrElse(index) { 1f })
                        Box(
                            modifier = Modifier.weight(segmentWeight),
                            contentAlignment = Alignment.Center
                        ) {
                            if (index == activeIndex) {
                                Text(
                                    text = badgeLabel,
                                    style = badgeTextStyle,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.testTag("zone_gauge_badge")
                                )
                            }
                        }
                        if (index < resolvedSegmentColors.lastIndex) {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Computes the reserved elevated active zone track height (1.6x track height) for outer container sizing (REQ-UI-436, ATT-4928).
 */
fun calculateReservedActiveTrackHeight(trackHeight: Dp): Dp = trackHeight * 1.6f

/**
 * Computes the elevated active zone segment height given base track height, activeZoneIndex, and stale flag (REQ-UI-436).
 */
fun calculateActiveTrackHeight(trackHeight: Dp, activeZoneIndex: Int?, isStale: Boolean): Dp =
    if (!isStale && activeZoneIndex != null) calculateReservedActiveTrackHeight(trackHeight) else trackHeight

/**
 * Safely clamps needle center X inside `[halfNeedleWidth, totalWidthPx - halfNeedleWidth]`,
 * centering at `totalWidthPx / 2f` on narrow widths (`totalWidthPx <= needleWidthPx`) and returning
 * `null` when any input is non-finite or `totalWidthPx <= 0f` (`REQ-STB-041.3`).
 */
internal fun calculateClampedNeedleCenterX(fraction: Float, totalWidthPx: Float, needleWidthPx: Float): Float? {
    val validWidth = totalWidthPx.isFinite() && totalWidthPx > 0f
    if (!fraction.isFinite() || !needleWidthPx.isFinite() || !validWidth) return null
    val effectiveNeedleWidth = needleWidthPx.coerceIn(0f, totalWidthPx)
    val halfNeedleWidth = effectiveNeedleWidth / 2f
    val maxCenter = totalWidthPx - halfNeedleWidth
    return if (maxCenter <= halfNeedleWidth) totalWidthPx / 2f
    else (fraction.coerceIn(0.0f, 1.0f) * totalWidthPx).coerceIn(halfNeedleWidth, maxCenter)
}

private fun sanitizeSegmentWeight(weight: Float): Float =
    if (weight.isFinite()) weight.coerceAtLeast(0.001f) else 1f

// ==========================================
// Previews
// ==========================================

@Preview(name = "HR 5-Zone Active - Light Theme", showBackground = true)
@Composable
private fun PreviewZoneGaugeBarHrLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            ZoneGaugeBar(
                state = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
                    needleFraction = 0.50f,
                    activeZoneIndex = 3,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(listOf(120, 140, 160, 180), isPower = false)
                ),
                showBadge = true
            )
        }
    }
}

@Preview(name = "Power 7-Zone Active - AMOLED Dark Theme", showBackground = true)
@Composable
private fun PreviewZoneGaugeBarPowerAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = Color.Black
        ) {
            ZoneGaugeBar(
                state = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
                    needleFraction = 0.61f,
                    activeZoneIndex = 5,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(listOf(110, 150, 180, 210, 240, 300), isPower = true)
                ),
                showBadge = true
            )
        }
    }
}

@Preview(name = "Power 7-Zone Stale - Dark Theme", showBackground = true)
@Composable
private fun PreviewZoneGaugeBarPowerStale() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(modifier = Modifier.padding(16.dp)) {
            ZoneGaugeBar(
                state = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
                    needleFraction = null,
                    activeZoneIndex = null,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(listOf(110, 150, 180, 210, 240, 300), isPower = true)
                ),
                showBadge = true
            )
        }
    }
}

@Preview(name = "Power 7-Zone Threshold Markers - Light Theme", showBackground = true)
@Composable
private fun PreviewZoneGaugeBarPowerMarkersLight() {
    val cutoffs = listOf(149, 203, 243, 284, 324, 405)
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            ZoneGaugeBar(
                state = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
                    needleFraction = 0.52f,
                    activeZoneIndex = 4,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(cutoffs, isPower = true),
                    thresholdMarkers = listOf(
                        ZoneThresholdMarker("LT1", 0.25f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 205),
                        ZoneThresholdMarker("FTP", 0.48f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 270),
                        ZoneThresholdMarker("CP", 0.51f, ThresholdMarkerStyle.CRITICAL_POWER, 280)
                    )
                ),
                showBadge = true
            )
        }
    }
}

@Preview(name = "HR 5-Zone Threshold Markers - AMOLED Dark Theme", showBackground = true)
@Composable
private fun PreviewZoneGaugeBarHrMarkersAmoled() {
    val cutoffs = listOf(132, 145, 158, 171)
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = Color.Black
        ) {
            ZoneGaugeBar(
                state = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
                    needleFraction = 0.62f,
                    activeZoneIndex = 4,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(cutoffs, isPower = false),
                    thresholdMarkers = listOf(
                        ZoneThresholdMarker("LT1", 0.36f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 145),
                        ZoneThresholdMarker("LTHR", 0.80f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 166),
                        ZoneThresholdMarker("HRmax", 1.00f, ThresholdMarkerStyle.CEILING, 188)
                    )
                ),
                showBadge = true
            )
        }
    }
}
