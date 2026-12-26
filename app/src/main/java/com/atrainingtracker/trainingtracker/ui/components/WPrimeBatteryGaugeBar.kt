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

package com.atrainingtracker.trainingtracker.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryState

val W_PRIME_BATTERY_GAUGE_HEIGHT: Dp = 14.dp
val W_PRIME_BATTERY_END_PADDING: Dp = 3.dp
val W_PRIME_BATTERY_BADGE_MIN_WIDTH: Dp = 28.dp
val W_PRIME_BATTERY_TERMINAL_WIDTH: Dp = 2.dp
val W_PRIME_BATTERY_TERMINAL_HEIGHT: Dp = 6.dp
val W_PRIME_BATTERY_CORNER_RADIUS: Dp = 3.dp
private const val W_PRIME_BATTERY_TERMINAL_HEIGHT_FRACTION = 0.45f
private val W_PRIME_BATTERY_TERMINAL_VERTICAL_INSET: Dp = 2.dp

internal data class WPrimeCapsuleGeometry(
    val bodyWidth: Float, val capsuleWidth: Float, val capsuleHeight: Float,
    val fillWidth: Float, val fillHeight: Float, val terminalWidth: Float,
    val terminalHeight: Float, val nippleTop: Float, val canDrawCapsule: Boolean, val canDrawNipple: Boolean
)

@Suppress("LongParameterList")
internal fun computeWPrimeCapsuleGeometry(
    totalWidth: Float, totalHeight: Float, terminalWidthPx: Float, terminalMinHeightPx: Float,
    terminalInsetPx: Float, strokeWidthPx: Float, endPaddingPx: Float, animatedFraction: Float
): WPrimeCapsuleGeometry {
    val safeW = if (totalWidth.isFinite()) totalWidth.coerceAtLeast(0f) else 0f
    val safeH = if (totalHeight.isFinite()) totalHeight.coerceAtLeast(0f) else 0f
    val stroke = if (strokeWidthPx.isFinite()) strokeWidthPx.coerceAtLeast(0f) else 0f
    val termW = if (terminalWidthPx.isFinite()) terminalWidthPx.coerceAtLeast(0f) else 0f
    val endPad = if (endPaddingPx.isFinite()) endPaddingPx.coerceAtLeast(0f) else 0f
    val bodyW = (safeW - termW - stroke).coerceAtLeast(0f)
    val capW = (bodyW - stroke).coerceAtLeast(0f)
    val capH = (safeH - stroke).coerceAtLeast(0f)
    val frac = if (animatedFraction.isFinite()) animatedFraction.coerceIn(0f, 1f) else 0f
    val fillW = ((bodyW - stroke * 2f - endPad).coerceAtLeast(0f) * frac).coerceAtLeast(0f)
    val fillH = (safeH - stroke * 2f).coerceAtLeast(0f)
    val termH = if (safeH <= 0f) 0f else maxOf(
        terminalMinHeightPx.coerceAtLeast(0f),
        (safeH * W_PRIME_BATTERY_TERMINAL_HEIGHT_FRACTION)
            .coerceAtMost((safeH - terminalInsetPx.coerceAtLeast(0f)).coerceAtLeast(0f))
    ).coerceAtMost(safeH)
    val canCap = capW > 0f && capH > 0f
    return WPrimeCapsuleGeometry(
        bodyW, capW, capH, fillW, fillH, termW, termH,
        ((safeH - termH) / 2f).coerceAtLeast(0f), canCap, canCap && termW > 0f && termH > 0f
    )
}

/**
 * Resolves the battery gauge bar fill [Color] directly from the canonical [batteryColor]
 * (`TTColor.Zone1..Zone5`, REQ-UI-416.2 / REQ-UI-416.3 / ATT-9794) so filled bars match the
 * tile's side bars, background tint, and `ZoneGaugeBar` across Light, Dark, and AMOLED themes.
 */
internal fun resolveWPrimeBatteryFillColor(
    batteryColor: Color,
    trackAlpha: Float = TTAlpha.High
): Color = batteryColor.copy(alpha = trackAlpha)

/**
 * High-visibility anaerobic battery gauge bar (REQ-UI-416, TST-UI-379.3).
 *
 * Visualizes real-time W' balance expenditure and reconstitution as an ergonomic
 * battery capsule with terminal nipple, animated level fill, and optional percentage badge.
 * Adheres strictly to True-Black AMOLED contrast guidelines (Rule 23) and layout stability invariants.
 *
 * @param state The current W' anaerobic battery state.
 * @param modifier Composable modifier for outer positioning.
 * @param viewSize Active tile ViewSize, used to toggle percentage text badge display.
 * @param showBadge Explicit override to display or hide the text badge. Defaults to viewSize >= ViewSize.NORMAL.
 * @param barHeight Height of the battery gauge bar container. Defaults to [W_PRIME_BATTERY_GAUGE_HEIGHT] (14.dp).
 */
@Composable
fun WPrimeBatteryGaugeBar(
    state: WPrimeBatteryState,
    modifier: Modifier = Modifier,
    viewSize: ViewSize = ViewSize.NORMAL,
    showBadge: Boolean = (viewSize >= ViewSize.NORMAL),
    barHeight: Dp = W_PRIME_BATTERY_GAUGE_HEIGHT
) {
    val isStale = state.isStale || state.batteryFraction == null
    val trackAlpha = if (isStale) 0.35f else 1.0f

    val animatedFractionState = animateFloatAsState(
        targetValue = if (isStale) 0f else state.batteryFraction,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "wPrimeBatteryFill"
    )

    val outlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = trackAlpha)
    val bodyBgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f * trackAlpha)
    val fillColor = resolveWPrimeBatteryFillColor(state.batteryColor, trackAlpha)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .testTag("w_prime_battery_container"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Battery Capsule Body + Terminal Nipple
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .testTag("w_prime_battery_capsule")
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("w_prime_battery_canvas")
            ) {
                val totalWidth = size.width
                val totalHeight = size.height
                val terminalWidthPx = W_PRIME_BATTERY_TERMINAL_WIDTH.toPx()
                val strokeWidthPx = 1.dp.toPx()
                val cornerRadiusPx = W_PRIME_BATTERY_CORNER_RADIUS.toPx()
                val endPaddingPx = W_PRIME_BATTERY_END_PADDING.toPx()

                // Read animated fraction in draw phase (REQ-UI-2800.13) and clamp geometry (REQ-UI-2816.3)
                val animatedFraction = animatedFractionState.value
                val geometry = computeWPrimeCapsuleGeometry(
                    totalWidth = totalWidth,
                    totalHeight = totalHeight,
                    terminalWidthPx = terminalWidthPx,
                    terminalMinHeightPx = W_PRIME_BATTERY_TERMINAL_HEIGHT.toPx(),
                    terminalInsetPx = W_PRIME_BATTERY_TERMINAL_VERTICAL_INSET.toPx(),
                    strokeWidthPx = strokeWidthPx,
                    endPaddingPx = endPaddingPx,
                    animatedFraction = animatedFraction
                )
                if (!geometry.canDrawCapsule) return@Canvas

                // 1. Draw capsule body background
                drawRoundRect(
                    color = bodyBgColor,
                    topLeft = Offset(strokeWidthPx / 2, strokeWidthPx / 2),
                    size = Size(geometry.capsuleWidth, geometry.capsuleHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Fill
                )

                // 2. Draw animated fill inside capsule body
                if (geometry.fillWidth > 0f && geometry.fillHeight > 0f) {
                    val fillCornerRadius = (cornerRadiusPx - strokeWidthPx).coerceAtLeast(1f)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(strokeWidthPx, strokeWidthPx),
                        size = Size(geometry.fillWidth, geometry.fillHeight),
                        cornerRadius = CornerRadius(fillCornerRadius, fillCornerRadius),
                        style = Fill
                    )
                }

                // 3. Draw capsule body outline
                drawRoundRect(
                    color = outlineColor,
                    topLeft = Offset(strokeWidthPx / 2, strokeWidthPx / 2),
                    size = Size(geometry.capsuleWidth, geometry.capsuleHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = strokeWidthPx)
                )

                // 4. Draw positive terminal nipple on the right
                if (geometry.canDrawNipple) {
                    drawRoundRect(
                        color = outlineColor,
                        topLeft = Offset(geometry.bodyWidth, geometry.nippleTop),
                        size = Size(geometry.terminalWidth, geometry.terminalHeight),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                        style = Fill
                    )
                }
            }
        }

        // Percentage Text Badge (displayed when showBadge == true)
        if (showBadge) {
            val badgeText = if (!isStale) {
                stringResource(R.string.w_prime_battery_pct, state.percentage)
            } else {
                "--%"
            }

            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = trackAlpha),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .widthIn(min = W_PRIME_BATTERY_BADGE_MIN_WIDTH)
                    .testTag("w_prime_battery_badge")
            )
        }
    }
}
