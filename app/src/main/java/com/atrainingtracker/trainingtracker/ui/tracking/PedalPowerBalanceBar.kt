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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.abs
import kotlin.math.min

private val NEEDLE_OVERHANG_DP: Dp = 2.dp
private val NEEDLE_TOTAL_EXTRA_HEIGHT: Dp = NEEDLE_OVERHANG_DP * 2

/**
 * Compact, high-visibility visual pedal power balance indicator bar (REQ-UI-377).
 *
 * Displays a center-anchored horizontal split track showing left/right power balance
 * contribution, deviation magnitude, dominant side, and physiological asymmetry tier
 * color coding (Optimal Green, Mild Amber, Severe Red).
 *
 * Adheres strictly to True-Black AMOLED contrast guidelines (REQ-UI-190, REQ-UI-220, Rule 23).
 * Explicitly forces LTR layout direction to guarantee Left/Right physical pedal spatial alignment
 * invariant of device locale.
 *
 * @param state Immutable state containing Left/Right percentages, deviation, tier color, and indicator fraction.
 * @param modifier Composable modifier for layout customization.
 * @param trackHeight Height of the horizontal balance track (default 8.dp).
 */
@Composable
fun PedalPowerBalanceBar(
    state: PedalBalanceState,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 8.dp
) {
    val finiteIndicatorFraction = state.indicatorFraction?.takeIf { !state.isStale && it.isFinite() }
    val isStale = finiteIndicatorFraction == null
    val trackAlpha = if (isStale) 0.35f else 1.0f
    val barShape = remember(trackHeight) { RoundedCornerShape(trackHeight / 2) }
    val outlineBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val outlineBorder = remember(outlineBorderColor) {
        BorderStroke(width = 0.5.dp, color = outlineBorderColor)
    }
    val totalBarHeight = trackHeight + NEEDLE_TOTAL_EXTRA_HEIGHT
    val typography = MaterialTheme.typography
    val sideLabelStyle = remember(typography) {
        typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }

    // Explicitly enforce LTR so mechanical left/right bicycle pedal geometry is preserved regardless of locale
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Peripheral Left Marker
            Text(
                text = stringResource(R.string.pedal_balance_left_marker),
                style = sideLabelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = trackAlpha),
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("pedal_balance_label_l")
            )

            // Main Balance Track + Deviation Fill + Needle (plain Box avoids subcomposition, REQ-UI-2800.13)
            var hasPositiveTrackWidth by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(totalBarHeight)
                    .onSizeChanged { hasPositiveTrackWidth = it.width > 0 }
                    .testTag("pedal_balance_bar_container"),
                contentAlignment = Alignment.Center
            ) {
                // 1. Horizontal Balance Track with Center Anchor & Deviation Fill
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(barShape)
                        .border(outlineBorder, barShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("pedal_balance_track_canvas")
                    ) {
                        val width = size.width
                        val height = size.height
                        val centerX = width / 2f

                        // Draw deviation fill from center (50%) towards needle position
                        if (finiteIndicatorFraction != null && width > 0f) {
                            val needleX = (finiteIndicatorFraction.coerceIn(0.0f, 1.0f) * width).coerceIn(0f, width)
                            val leftFill = min(centerX, needleX)
                            val fillWidth = abs(needleX - centerX)
                            if (fillWidth > 0f) {
                                drawRect(
                                    color = state.tierColor.copy(alpha = trackAlpha),
                                    topLeft = Offset(leftFill, 0f),
                                    size = Size(fillWidth, height)
                                )
                            }
                        }

                        // Center 50/50 anchor divider
                        val dividerWidthPx = 1.5.dp.toPx()
                        drawLine(
                            color = TTColor.BalanceGaugeNeedle.copy(alpha = 0.7f * trackAlpha),
                            start = Offset(centerX, 0f),
                            end = Offset(centerX, height),
                            strokeWidth = dividerWidthPx
                        )
                    }
                }

                // 2. High-Contrast Needle Overlay (REQ-STB-041.3)
                if (finiteIndicatorFraction != null) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics { if (hasPositiveTrackWidth) testTag = "pedal_balance_needle" }
                    ) {
                        if (size.width <= 0f) return@Canvas
                        val effectiveNeedleWidthPx = 3.dp.toPx().coerceIn(0f, size.width)
                        val clampedCenterX = calculateClampedNeedleCenterX(
                            fraction = finiteIndicatorFraction,
                            totalWidthPx = size.width,
                            needleWidthPx = effectiveNeedleWidthPx
                        ) ?: return@Canvas
                        val needleLeft = clampedCenterX - effectiveNeedleWidthPx / 2f
                        val needleHeight = size.height
                        val cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())

                        drawRoundRect(
                            color = TTColor.BalanceGaugeTrack,
                            topLeft = Offset(needleLeft - 0.75.dp.toPx(), 0f),
                            size = Size(effectiveNeedleWidthPx + 1.5.dp.toPx(), needleHeight),
                            cornerRadius = cornerRadius,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawRoundRect(
                            color = TTColor.BalanceGaugeNeedle,
                            topLeft = Offset(needleLeft, 0f),
                            size = Size(effectiveNeedleWidthPx, needleHeight),
                            cornerRadius = cornerRadius
                        )
                    }
                }
            }

            // Peripheral Right Marker
            Text(
                text = stringResource(R.string.pedal_balance_right_marker),
                style = sideLabelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = trackAlpha),
                modifier = Modifier
                    .padding(start = 4.dp)
                    .testTag("pedal_balance_label_r")
            )
        }
    }
}

// ==========================================
// Previews
// ==========================================

@Preview(name = "Optimal Balance 50/50 - Light Theme", showBackground = true)
@Composable
private fun PreviewPedalPowerBalanceBarLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            PedalPowerBalanceBar(
                state = PedalPowerBalanceMath.calculateBalanceState(50)
            )
        }
    }
}

@Preview(name = "Mild Asymmetry 46/54 - Dark Theme", showBackground = true)
@Composable
private fun PreviewPedalPowerBalanceBarDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(modifier = Modifier.padding(16.dp)) {
            PedalPowerBalanceBar(
                state = PedalPowerBalanceMath.calculateBalanceState(54)
            )
        }
    }
}

@Preview(name = "Severe Asymmetry 40/60 - AMOLED Dark Theme", showBackground = true)
@Composable
private fun PreviewPedalPowerBalanceBarAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            PedalPowerBalanceBar(
                state = PedalPowerBalanceMath.calculateBalanceState(60)
            )
        }
    }
}

@Preview(name = "Stale / Disconnected - AMOLED Dark Theme", showBackground = true)
@Composable
private fun PreviewPedalPowerBalanceBarStale() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            PedalPowerBalanceBar(
                state = PedalPowerBalanceMath.calculateBalanceState(null)
            )
        }
    }
}

