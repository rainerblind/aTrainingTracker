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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private val GCT_NEEDLE_OVERHANG_DP: Dp = 2.dp
private val GCT_NEEDLE_TOTAL_EXTRA_HEIGHT: Dp = GCT_NEEDLE_OVERHANG_DP * 2
private const val GCT_MIN_STATUS_LABEL_WIDTH_DP = 210f
private const val GCT_COMPACT_PCT_FONT_SP = 10.5f
private val GCT_HEADER_EXTRA_HEIGHT_DP: Dp = 2.dp
private const val GCT_STALE_ALPHA = 0.35f
private const val GCT_TICK_TOP_FRACTION = 0.2f
private const val GCT_TICK_BOTTOM_FRACTION = 0.8f
private const val PREVIEW_GCT_BALANCED_PCT = 50.0
private const val PREVIEW_GCT_MODERATE_LEFT_PCT = 51.8
private const val PREVIEW_GCT_SEVERE_RIGHT_PCT = 47.0

/**
 * Bidirectional center-zero L/R Ground Contact Time Balance symmetry indicator shared between
 * live Cockpit tiles ([SensorFieldView]) and Aftermath [RunningDynamicsSummaryCard]
 * (`REQ-TRK-103.2`, `REQ-REV-029.3`, `ATT-8194`).
 *
 * - Center anchor at `50.0%` (`50% L / 50% R`) with subtle `±1.5%` (`51.5%`) and `±2.5%` (`52.5%`)
 *   asymmetry threshold ticks on a zoomed `±5.0%` scale.
 * - Left-dominant readings (`leftPercent > 50.0%`) deflect left toward `L`; right-dominant readings
 *   deflect right toward `R`, explicitly forcing LTR layout invariant of device locale.
 * - Theme-adaptive colors resolve dynamically via centralized [TTColor] tokens for Light, Dark, and AMOLED.
 */
@Composable
fun GroundContactBalanceBar(
    state: GroundContactBalanceState,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 8.dp,
    showDirectionalPercentages: Boolean = false
) {
    val finiteIndicatorFraction = state.indicatorFraction?.takeIf { !state.isStale && it.isFinite() }
    val isStale = finiteIndicatorFraction == null
    val trackAlpha = if (isStale) GCT_STALE_ALPHA else 1.0f
    val isDark = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    val tierColor = GroundContactBalanceMath.resolveTierColor(state.tier, isDarkTheme = isDark)
    val leftShort = stringResource(R.string.gct_balance_left_short)
    val rightShort = stringResource(R.string.gct_balance_right_short)
    val configuration = LocalConfiguration.current
    val fallbackLocale = LocalLocale.current.platformLocale
    val currentLocale = configuration.locales.let { if (it.isEmpty) fallbackLocale else it[0] }
    val semanticDesc = GroundContactBalanceMath.formatDirectionalBalance(
        state = state,
        locale = currentLocale,
        leftLabel = leftShort,
        rightLabel = rightShort
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .semantics { contentDescription = semanticDesc }
                .testTag("gct_balance_symmetry_gauge")
        ) {
            if (showDirectionalPercentages) {
                GroundContactBalanceHeaderRow(
                    state = state,
                    isStale = isStale,
                    trackAlpha = trackAlpha,
                    tierColor = tierColor,
                    leftShort = leftShort,
                    rightShort = rightShort,
                    locale = currentLocale
                )
            }
            GroundContactBalanceTrackRow(
                finiteIndicatorFraction = finiteIndicatorFraction,
                trackHeight = trackHeight,
                trackAlpha = trackAlpha,
                isDark = isDark,
                tierColor = tierColor,
                leftShort = leftShort,
                rightShort = rightShort
            )
        }
    }
}

private fun formatGctSidePercentage(percent: Double, shortLabel: String, isStale: Boolean, locale: Locale): String =
    if (isStale) "-- $shortLabel" else String.format(locale, "%.1f%% %s", percent, shortLabel)

private fun resolveGctStatusRes(tier: GroundContactBalanceTier): Int = when (tier) {
    GroundContactBalanceTier.BALANCED -> R.string.gct_balance_status_balanced
    GroundContactBalanceTier.MODERATE -> R.string.gct_balance_status_moderate
    GroundContactBalanceTier.SEVERE -> R.string.gct_balance_status_severe
}

@Composable
private fun GroundContactBalanceHeaderRow(
    state: GroundContactBalanceState,
    isStale: Boolean,
    trackAlpha: Float,
    tierColor: Color,
    leftShort: String,
    rightShort: String,
    locale: Locale
) {
    val leftText = formatGctSidePercentage(state.leftPercent, leftShort, isStale, locale)
    val rightText = formatGctSidePercentage(state.rightPercent, rightShort, isStale, locale)
    val density = LocalDensity.current
    val minStatusWidth = (GCT_MIN_STATUS_LABEL_WIDTH_DP * density.fontScale.coerceAtLeast(1f)).dp
    val headerRowHeight = with(density) { MaterialTheme.typography.labelMedium.lineHeight.toDp() } +
        GCT_HEADER_EXTRA_HEIGHT_DP

    // Fixed height keeps BoxWithConstraints safe inside Row(height(IntrinsicSize.Min)) while
    // omitting the center status label on narrow 2-column tiles (e.g. 144.dp @ 130% de/pl) and when stale.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .height(headerRowHeight),
        contentAlignment = Alignment.Center
    ) {
        val isCompactWidth = maxWidth < minStatusWidth
        val pctStyle = if (isCompactWidth) {
            MaterialTheme.typography.labelSmall.copy(fontSize = GCT_COMPACT_PCT_FONT_SP.sp)
        } else {
            MaterialTheme.typography.labelMedium
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroundContactBalancePctLabel(
                text = leftText,
                style = pctStyle,
                isDominant = state.dominantSide == DominantSide.LEFT && !isStale,
                tierColor = tierColor,
                modifier = Modifier.testTag("gct_balance_pct_l")
            )
            if (!isStale && !isCompactWidth) {
                GroundContactBalanceStatusLabel(
                    tier = state.tier,
                    color = tierColor.copy(alpha = trackAlpha),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = 4.dp)
                )
            }
            GroundContactBalancePctLabel(
                text = rightText,
                style = pctStyle,
                isDominant = state.dominantSide == DominantSide.RIGHT && !isStale,
                tierColor = tierColor,
                modifier = Modifier.testTag("gct_balance_pct_r")
            )
        }
    }
}

@Composable
private fun GroundContactBalanceStatusLabel(
    tier: GroundContactBalanceTier,
    color: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = stringResource(resolveGctStatusRes(tier)),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.testTag("gct_balance_status_label")
    )
}

@Composable
private fun GroundContactBalancePctLabel(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    isDominant: Boolean,
    tierColor: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = style,
        fontWeight = if (isDominant) FontWeight.Bold else FontWeight.Medium,
        color = if (isDominant) tierColor else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun GroundContactBalanceTrackRow(
    finiteIndicatorFraction: Float?,
    trackHeight: Dp,
    trackAlpha: Float,
    isDark: Boolean,
    tierColor: Color,
    leftShort: String,
    rightShort: String
) {
    val totalBarHeight = trackHeight + GCT_NEEDLE_TOTAL_EXTRA_HEIGHT
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroundContactBalanceSideLabel(
            label = leftShort,
            alpha = trackAlpha,
            modifier = Modifier
                .padding(end = 4.dp)
                .testTag("gct_balance_label_l")
        )
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(totalBarHeight)
                .testTag("gct_balance_bar_container"),
            contentAlignment = Alignment.Center
        ) {
            GroundContactBalanceTrackCanvas(
                finiteIndicatorFraction = finiteIndicatorFraction,
                trackHeight = trackHeight,
                trackAlpha = trackAlpha,
                isDark = isDark,
                tierColor = tierColor
            )
            val totalWidthPx = constraints.maxWidth.toFloat()
            if (finiteIndicatorFraction != null && constraints.hasBoundedWidth && totalWidthPx > 0f) {
                GroundContactBalanceNeedleOverlay(
                    finiteIndicatorFraction = finiteIndicatorFraction,
                    totalWidthPx = totalWidthPx,
                    tierColor = tierColor
                )
            }
        }
        GroundContactBalanceSideLabel(
            label = rightShort,
            alpha = trackAlpha,
            modifier = Modifier
                .padding(start = 4.dp)
                .testTag("gct_balance_label_r")
        )
    }
}

@Composable
private fun GroundContactBalanceSideLabel(
    label: String,
    alpha: Float,
    modifier: Modifier = Modifier
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
        maxLines = 1,
        softWrap = false,
        modifier = modifier
    )
}

@Composable
private fun GroundContactBalanceTrackCanvas(
    finiteIndicatorFraction: Float?,
    trackHeight: Dp,
    trackAlpha: Float,
    isDark: Boolean,
    tierColor: Color
) {
    val barShape = RoundedCornerShape(trackHeight / 2)
    val outlineBorder = BorderStroke(
        width = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = GCT_STALE_ALPHA * trackAlpha)
    val centerAnchorColor = if (isDark) {
        TTColor.BalanceGaugeNeedle.copy(alpha = 0.85f * trackAlpha)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f * trackAlpha)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(barShape)
            .border(outlineBorder, barShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = GCT_STALE_ALPHA))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("gct_balance_track_canvas")
        ) {
            drawGctBalanceTrack(
                finiteIndicatorFraction = finiteIndicatorFraction,
                trackAlpha = trackAlpha,
                tickColor = tickColor,
                tierColor = tierColor,
                centerAnchorColor = centerAnchorColor
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGctBalanceTrack(
    finiteIndicatorFraction: Float?,
    trackAlpha: Float,
    tickColor: Color,
    tierColor: Color,
    centerAnchorColor: Color
) {
    val width = size.width
    val height = size.height
    val centerX = width / 2f
    val tickStroke = 1.dp.toPx()
    listOf(
        GroundContactBalanceMath.SEVERE_LEFT_TICK_FRACTION,
        GroundContactBalanceMath.MODERATE_LEFT_TICK_FRACTION,
        GroundContactBalanceMath.MODERATE_RIGHT_TICK_FRACTION,
        GroundContactBalanceMath.SEVERE_RIGHT_TICK_FRACTION
    ).forEach { frac ->
        val x = frac * width
        drawLine(
            color = tickColor,
            start = Offset(x, height * GCT_TICK_TOP_FRACTION),
            end = Offset(x, height * GCT_TICK_BOTTOM_FRACTION),
            strokeWidth = tickStroke
        )
    }
    if (finiteIndicatorFraction != null && width > 0f) {
        val needleX = (finiteIndicatorFraction.coerceIn(0f, 1f) * width).coerceIn(0f, width)
        val fillWidth = abs(needleX - centerX)
        if (fillWidth > 0f) {
            drawRect(
                color = tierColor.copy(alpha = trackAlpha),
                topLeft = Offset(min(centerX, needleX), 0f),
                size = Size(fillWidth, height)
            )
        }
    }
    drawLine(
        color = centerAnchorColor,
        start = Offset(centerX, 0f),
        end = Offset(centerX, height),
        strokeWidth = 1.5.dp.toPx()
    )
}

@Composable
private fun GroundContactBalanceNeedleOverlay(
    finiteIndicatorFraction: Float,
    totalWidthPx: Float,
    tierColor: Color
) {
    val needleWidthPx = with(LocalDensity.current) { 3.5.dp.toPx() }.coerceIn(0f, totalWidthPx)
    val clampedCenterX = calculateClampedNeedleCenterX(
        fraction = finiteIndicatorFraction,
        totalWidthPx = totalWidthPx,
        needleWidthPx = needleWidthPx
    ) ?: return
    val halfNeedleWidth = needleWidthPx / 2f
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .testTag("gct_balance_needle")
    ) {
        val needleLeft = clampedCenterX - halfNeedleWidth
        val cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
        drawRoundRect(
            color = TTColor.BalanceGaugeTrack,
            topLeft = Offset(needleLeft - 0.75.dp.toPx(), 0f),
            size = Size(needleWidthPx + 1.5.dp.toPx(), size.height),
            cornerRadius = cornerRadius,
            style = Stroke(width = 1.dp.toPx())
        )
        drawRoundRect(
            color = tierColor,
            topLeft = Offset(needleLeft, 0f),
            size = Size(needleWidthPx, size.height),
            cornerRadius = cornerRadius
        )
    }
}

@Preview(name = "GCT Balance 50.0% Balanced - Light", showBackground = true)
@Composable
private fun PreviewGroundContactBalanceBarBalancedLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            GroundContactBalanceBar(
                state = GroundContactBalanceMath.calculateBalanceState(PREVIEW_GCT_BALANCED_PCT),
                showDirectionalPercentages = true
            )
        }
    }
}

@Preview(name = "GCT Balance 51.8% L Moderate - Dark", showBackground = true)
@Composable
private fun PreviewGroundContactBalanceBarModerateDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(modifier = Modifier.padding(16.dp)) {
            GroundContactBalanceBar(
                state = GroundContactBalanceMath.calculateBalanceState(PREVIEW_GCT_MODERATE_LEFT_PCT),
                showDirectionalPercentages = true
            )
        }
    }
}

@Preview(name = "GCT Balance 47.0% L / 53.0% R Severe - AMOLED", showBackground = true)
@Composable
private fun PreviewGroundContactBalanceBarSevereAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            GroundContactBalanceBar(
                state = GroundContactBalanceMath.calculateBalanceState(PREVIEW_GCT_SEVERE_RIGHT_PCT),
                showDirectionalPercentages = true
            )
        }
    }
}

@Preview(name = "GCT Balance Stale - AMOLED", showBackground = true)
@Composable
private fun PreviewGroundContactBalanceBarStale() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            GroundContactBalanceBar(
                state = GroundContactBalanceMath.calculateBalanceState(null),
                showDirectionalPercentages = true
            )
        }
    }
}
