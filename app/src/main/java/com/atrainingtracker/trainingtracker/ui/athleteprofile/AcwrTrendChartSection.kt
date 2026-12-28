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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.physiology.AcwrZone
import com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.TsbReadinessZone
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import java.util.Locale

private const val ACWR_UNDER_UPPER = 0.8
private const val ACWR_SWEET_UPPER = 1.3
private const val ACWR_CAUTION_UPPER = 1.5
private const val MIDPOINT_FRACTION = 0.5f
private const val PREVIEW_START_MS = 1_787_443_200_000L
private const val MILLIS_PER_DAY = 86_400_000L
private const val PREVIEW_CTL_RATIO = 0.85
private const val PREVIEW_DAILY_TSS = 50.0
private const val PREVIEW_RAMP_RATE = 3.0

private data class AcwrPlotGeometry(
    val leftPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float
)

private data class AcwrChartPalette(
    val tapering: Color,
    val sweetSpot: Color,
    val caution: Color,
    val danger: Color,
    val buildingBase: Color,
    val grid: Color,
    val label: Color
)

/**
 * Compact zone-banded ACWR (`7d / 28d`) trend chart section rendered directly beneath the PMC chart,
 * synced to the card's time-range selector and hosting the right-aligned `28d` PMC overlay toggle chip
 * (`REQ-UI-2814.1`, `REQ-UI-2814.2`).
 */
@Composable
fun AcwrTrendChartSection(
    points: List<PmcDailyPoint>,
    showChronic28dOverlay: Boolean,
    onToggleChronic28dOverlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) return

    val isDarkSurface = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    val chronic28dColor = if (isDarkSurface) TTColor.PmcChronic28dTealDark else TTColor.PmcChronic28dTeal

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("acwr_trend_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("acwr_trend_header_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_acwr_trend_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag("acwr_trend_title")
            )
            Chronic28dOverlayToggleChip(
                selected = showChronic28dOverlay,
                accentColor = chronic28dColor,
                onToggle = onToggleChronic28dOverlay
            )
        }
        AcwrTrendChartCanvas(
            points = points,
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .testTag("acwr_trend_canvas")
        )
    }
}

@Composable
private fun Chronic28dOverlayToggleChip(
    selected: Boolean,
    accentColor: Color,
    onToggle: () -> Unit
) {
    val toggleCd = stringResource(R.string.athlete_profile_acwr_28d_toggle_cd)
    val containerColor = if (selected) {
        accentColor.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    }
    val borderColor = if (selected) accentColor else MaterialTheme.colorScheme.outlineVariant
    val contentColor = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val dashEffect = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()), 0f) }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        modifier = Modifier
            .testTag("acwr_toggle_28d_chip")
            .semantics {
                contentDescription = toggleCd
                this.selected = selected
            }
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(modifier = Modifier.size(width = 12.dp, height = 3.dp)) {
                drawLine(
                    color = contentColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = dashEffect
                )
            }
            Text(
                text = stringResource(R.string.athlete_profile_acwr_28d_toggle),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier.testTag("acwr_toggle_28d_label")
            )
        }
    }
}

/**
 * Zone-banded ACWR (`7d / 28d`) time-series Canvas horizontally aligned (`leftPad = 40.dp`, `rightPad = 14.dp`)
 * with [PerformanceManagementChartCanvas] (`Rule 64`, `REQ-UI-2814.1`).
 */
@Composable
fun AcwrTrendChartCanvas(
    points: List<PmcDailyPoint>,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) return

    val density = LocalDensity.current
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val palette = AcwrChartPalette(
        tapering = TTColor.PmcOptimalBlue,
        sweetSpot = TTColor.PmcFreshGreen,
        caution = TTColor.PmcCautionOrange,
        danger = MaterialTheme.colorScheme.error,
        buildingBase = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f),
        grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        label = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val textPaint = remember(density, palette.label) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = palette.label.toArgb()
            textSize = with(density) { 9.5.sp.toPx() }
        }
    }
    val buildingPath = remember { Path() }
    val dashEffect = remember(density) {
        PathEffect.dashPathEffect(with(density) { floatArrayOf(5.dp.toPx(), 4.dp.toPx()) }, 0f)
    }

    Canvas(modifier = modifier) {
        val leftPad = 40.dp.toPx()
        val rightPad = 14.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 22.dp.toPx()
        val geom = AcwrPlotGeometry(
            leftPad = leftPad,
            topPad = topPad,
            plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f),
            plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        )

        drawAcwrZoneBands(geom, palette)
        drawAcwrYAxisTicks(geom, palette.grid, textPaint, currentLocale)
        drawAcwrSeries(points, geom, palette, buildingPath, dashEffect)
        drawAcwrDateAxis(points, geom, textPaint, currentLocale)
    }
}

private fun DrawScope.drawAcwrZoneBands(geom: AcwrPlotGeometry, palette: AcwrChartPalette) {
    val yTop = geom.topPad
    val y15 = AthleteMetricsPlotMath.computeAcwrPlotY(ACWR_CAUTION_UPPER, geom.topPad, geom.plotH)
    val y13 = AthleteMetricsPlotMath.computeAcwrPlotY(ACWR_SWEET_UPPER, geom.topPad, geom.plotH)
    val y08 = AthleteMetricsPlotMath.computeAcwrPlotY(ACWR_UNDER_UPPER, geom.topPad, geom.plotH)
    val yBottom = geom.topPad + geom.plotH

    drawRect(
        color = palette.danger.copy(alpha = 0.12f),
        topLeft = Offset(geom.leftPad, yTop),
        size = Size(geom.plotW, (y15 - yTop).coerceAtLeast(0f))
    )
    drawRect(
        color = palette.caution.copy(alpha = 0.15f),
        topLeft = Offset(geom.leftPad, y15),
        size = Size(geom.plotW, (y13 - y15).coerceAtLeast(0f))
    )
    drawRect(
        color = palette.sweetSpot.copy(alpha = 0.13f),
        topLeft = Offset(geom.leftPad, y13),
        size = Size(geom.plotW, (y08 - y13).coerceAtLeast(0f))
    )
    drawRect(
        color = palette.tapering.copy(alpha = 0.08f),
        topLeft = Offset(geom.leftPad, y08),
        size = Size(geom.plotW, (yBottom - y08).coerceAtLeast(0f))
    )
}

private fun DrawScope.drawAcwrYAxisTicks(
    geom: AcwrPlotGeometry,
    gridColor: Color,
    textPaint: android.graphics.Paint,
    locale: Locale
) {
    for (tick in AthleteMetricsPlotMath.ACWR_CHART_Y_TICKS) {
        val y = AthleteMetricsPlotMath.computeAcwrPlotY(tick.toDouble(), geom.topPad, geom.plotH)
        drawLine(
            color = gridColor,
            start = Offset(geom.leftPad, y),
            end = Offset(geom.leftPad + geom.plotW, y),
            strokeWidth = 0.9.dp.toPx()
        )
        drawContext.canvas.nativeCanvas.drawText(
            String.format(locale, "%.1f", tick),
            4.dp.toPx(),
            y + 3.2.dp.toPx(),
            textPaint
        )
    }
}

private fun DrawScope.drawAcwrSeries(
    points: List<PmcDailyPoint>,
    geom: AcwrPlotGeometry,
    palette: AcwrChartPalette,
    buildingPath: Path,
    dashEffect: PathEffect
) {
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val dashStyle = Stroke(
        width = 1.7.dp.toPx(),
        cap = StrokeCap.Butt,
        join = StrokeJoin.Round,
        pathEffect = dashEffect
    )
    val solidStrokePx = 2.2.dp.toPx()

    var drewAnySegment = false
    var hasBuildingPath = false
    fun flushBuildingPath() {
        if (hasBuildingPath) {
            drawPath(path = buildingPath, color = palette.buildingBase, style = dashStyle)
            hasBuildingPath = false
        }
    }

    for (i in 1 until points.size) {
        val prev = points[i - 1]
        val curr = points[i]
        val prevVal = prev.acwr ?: prev.rawAcwr
        val currVal = curr.acwr ?: curr.rawAcwr
        if (prevVal == null || currVal == null) {
            flushBuildingPath()
            continue
        }
        val start = resolveAcwrPointOffset(prev, prevVal, minTs, maxTs, points.size, geom)
        val end = resolveAcwrPointOffset(curr, currVal, minTs, maxTs, points.size, geom)
        if (prev.acwr != null && curr.acwr != null) {
            flushBuildingPath()
            drawLine(
                color = resolveAcwrZoneStrokeColor(curr.acwrZone, palette),
                start = start,
                end = end,
                strokeWidth = solidStrokePx,
                cap = StrokeCap.Round
            )
        } else {
            if (!hasBuildingPath) {
                buildingPath.reset()
                buildingPath.moveTo(start.x, start.y)
                hasBuildingPath = true
            }
            buildingPath.lineTo(end.x, end.y)
        }
        drewAnySegment = true
    }
    flushBuildingPath()

    if (!drewAnySegment) {
        drawAcwrSingleFallbackDot(points, minTs, maxTs, geom, palette)
    }
}

private fun DrawScope.drawAcwrSingleFallbackDot(
    points: List<PmcDailyPoint>,
    minTs: Long,
    maxTs: Long,
    geom: AcwrPlotGeometry,
    palette: AcwrChartPalette
) {
    val single = points.lastOrNull { (it.acwr ?: it.rawAcwr) != null } ?: return
    val value = single.acwr ?: single.rawAcwr ?: return
    val color = if (single.acwr != null) {
        resolveAcwrZoneStrokeColor(single.acwrZone, palette)
    } else {
        palette.buildingBase
    }
    drawCircle(
        color = color,
        radius = 3.2.dp.toPx(),
        center = resolveAcwrPointOffset(single, value, minTs, maxTs, points.size, geom)
    )
}

private fun resolveAcwrPointOffset(
    point: PmcDailyPoint,
    value: Double,
    minTs: Long,
    maxTs: Long,
    pointCount: Int,
    geom: AcwrPlotGeometry
): Offset {
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    val x = if (pointCount == 1 || maxTs == minTs) {
        geom.leftPad + geom.plotW * MIDPOINT_FRACTION
    } else {
        geom.leftPad + ((point.dayStartTimestampMs - minTs).toDouble() / tsSpan.toDouble()).toFloat() * geom.plotW
    }
    val y = AthleteMetricsPlotMath.computeAcwrPlotY(value, geom.topPad, geom.plotH)
    return Offset(x, y)
}

private fun resolveAcwrZoneStrokeColor(zone: AcwrZone?, palette: AcwrChartPalette): Color = when (zone) {
    AcwrZone.UNDER_TRAINING -> palette.tapering
    AcwrZone.SWEET_SPOT -> palette.sweetSpot
    AcwrZone.HIGH_LOAD_CAUTION -> palette.caution
    AcwrZone.DANGER_ZONE -> palette.danger
    null -> palette.buildingBase
}

private fun DrawScope.drawAcwrDateAxis(
    points: List<PmcDailyPoint>,
    geom: AcwrPlotGeometry,
    textPaint: android.graphics.Paint,
    locale: Locale
) {
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val startStr = AthleteMetricsPlotMath.formatShortDate(minTs, locale)
    val baseY = size.height - 4.dp.toPx()
    drawContext.canvas.nativeCanvas.drawText(startStr, geom.leftPad, baseY, textPaint)
    if (points.size > 1 && maxTs > minTs) {
        val endStr = AthleteMetricsPlotMath.formatShortDate(maxTs, locale)
        val endX = (geom.leftPad + geom.plotW - textPaint.measureText(endStr)).coerceAtLeast(geom.leftPad)
        drawContext.canvas.nativeCanvas.drawText(endStr, endX, baseY, textPaint)
    }
}

@Preview(showBackground = true, name = "ACWR Trend Chart - Light")
@Composable
private fun AcwrTrendChartSectionLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            AcwrTrendChartSection(
                points = previewAcwrTrendPoints(),
                showChronic28dOverlay = false,
                onToggleChronic28dOverlay = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "ACWR Trend Chart - Dark AMOLED (28d ON)")
@Composable
private fun AcwrTrendChartSectionDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            AcwrTrendChartSection(
                points = previewAcwrTrendPoints(),
                showChronic28dOverlay = true,
                onToggleChronic28dOverlay = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private val PREVIEW_ACWR_CURVE_SAMPLES = listOf(
    10.0 to 1.80, 14.0 to 1.65, 18.0 to 1.55,
    22.0 to 1.48, 26.0 to 1.38, 30.0 to 1.24,
    34.0 to 1.12, 38.0 to 0.96, 40.0 to 0.74
)

private fun previewAcwrTrendPoints(): List<PmcDailyPoint> {
    val startEpochDay = PREVIEW_START_MS / MILLIS_PER_DAY
    return PREVIEW_ACWR_CURVE_SAMPLES.mapIndexed { idx, (c28, raw) ->
        val active = if (c28 >= PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_ACWR) raw else null
        PmcDailyPoint(
            dayEpochIndex = startEpochDay + idx,
            dayStartTimestampMs = PREVIEW_START_MS + idx * MILLIS_PER_DAY,
            dailyTss = PREVIEW_DAILY_TSS,
            ctl = c28 * PREVIEW_CTL_RATIO,
            atl = c28 * raw,
            tsb = c28 * (PREVIEW_CTL_RATIO - raw),
            acwr = active,
            rampRate7d = PREVIEW_RAMP_RATE,
            tsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
            acwrZone = PowerPhysiologyCalculator.classifyAcwrZone(active),
            isAggressiveRampUp = false,
            chronicLoad28d = c28,
            rawAcwr = raw
        )
    }
}
