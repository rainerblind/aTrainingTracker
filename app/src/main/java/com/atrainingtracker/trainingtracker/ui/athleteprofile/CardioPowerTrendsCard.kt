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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

/**
 * Dedicated chart card rendering longitudinal season trends for 1st-order dynamical Power-to-Heart-Rate
 * parameters (HR@200W, \tau, 1/K) in Athlete Profile (REQ-REV-011 / ATT-3906).
 */
@Composable
fun CardioPowerTrendsCard(
    points: List<CardioPlotPoint>,
    rollingPoints: List<CardioPlotPoint>,
    selectedMetric: CardioTrendMetric,
    selectedTimeRange: MetricsTimeRange,
    yDomain: Pair<Double, Double>,
    onSelectMetric: (CardioTrendMetric) -> Unit,
    onSelectTimeRange: (MetricsTimeRange) -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardioPowerTrendsHeader(selectedMetric = selectedMetric, onInfoClick = onInfoClick)
            CardioPowerTrendsSelectors(
                selectedMetric = selectedMetric,
                selectedTimeRange = selectedTimeRange,
                onSelectMetric = onSelectMetric,
                onSelectTimeRange = onSelectTimeRange
            )
            if (points.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.cardio_power_trends_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                CardioPowerTrendCanvas(
                    points = points,
                    rollingPoints = rollingPoints,
                    metric = selectedMetric,
                    timeRange = selectedTimeRange,
                    yDomain = yDomain,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .testTag("cardio_power_trend_canvas")
                )
                CardioPowerTrendsLegend()
            }
        }
    }
}

@Composable
private fun CardioPowerTrendsHeader(
    selectedMetric: CardioTrendMetric,
    onInfoClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = safePainterResource(R.drawable.ic_cardio_load),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.cardio_power_trends_title),
            style = MaterialTheme.typography.titleMedium.copy(
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Heading
            ),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onInfoClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("cardio_power_info_button")
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = stringResource(R.string.cardio_power_info_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    val directionText = when (selectedMetric) {
        CardioTrendMetric.HR_200W -> stringResource(R.string.cardio_power_trends_direction_hr200)
        CardioTrendMetric.TAU -> stringResource(R.string.cardio_power_trends_direction_tau)
        CardioTrendMetric.SLOPE -> stringResource(R.string.cardio_power_trends_direction_slope)
    }
    Text(
        text = directionText,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardioPowerTrendsSelectors(
    selectedMetric: CardioTrendMetric,
    selectedTimeRange: MetricsTimeRange,
    onSelectMetric: (CardioTrendMetric) -> Unit,
    onSelectTimeRange: (MetricsTimeRange) -> Unit
) {
    // Metric Selector Pills (HR@200W, \tau, 1/K) — FlowRow prevents ellipsizing at 130% in de/pl
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val metricOptions = listOf(
            CardioTrendMetric.HR_200W to stringResource(R.string.cardio_power_hr200_label),
            CardioTrendMetric.TAU to stringResource(R.string.cardio_power_tau_label),
            CardioTrendMetric.SLOPE to stringResource(R.string.cardio_power_slope_label)
        )
        metricOptions.forEach { (metric, label) ->
            CompactSelectorPill(
                label = label,
                selected = selectedMetric == metric,
                onClick = { onSelectMetric(metric) }
            )
        }
    }

    // Time Range Selector Pills (1M, 3M, 6M, 1Y, All) — FlowRow prevents ellipsizing in pl/de
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val rangeOptions = listOf(
            MetricsTimeRange.ONE_MONTH to stringResource(R.string.athlete_profile_range_1m),
            MetricsTimeRange.THREE_MONTHS to stringResource(R.string.athlete_profile_range_3m),
            MetricsTimeRange.SIX_MONTHS to stringResource(R.string.athlete_profile_range_6m),
            MetricsTimeRange.ONE_YEAR to stringResource(R.string.athlete_profile_range_1y),
            MetricsTimeRange.ALL to stringResource(R.string.athlete_profile_range_all)
        )
        rangeOptions.forEach { (range, label) ->
            CompactSelectorPill(
                label = label,
                selected = selectedTimeRange == range,
                onClick = { onSelectTimeRange(range) }
            )
        }
    }
}

@Composable
private fun CardioPowerTrendsLegend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(3.dp)
                .background(TTColor.Zone2, RoundedCornerShape(1.dp))
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.cardio_power_trends_rolling_trend),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CardioPowerTrendCanvas(
    points: List<CardioPlotPoint>,
    rollingPoints: List<CardioPlotPoint>,
    metric: CardioTrendMetric,
    timeRange: MetricsTimeRange,
    yDomain: Pair<Double, Double>,
    modifier: Modifier = Modifier
) {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var scrubbedPoint by remember { mutableStateOf<CardioPlotPoint?>(null) }
    val measuredLeftPadRef = remember { FloatArray(1) { -1f } }

    val currentPointsState by rememberUpdatedState(points)
    val currentTouchSlop by rememberUpdatedState(touchSlop)

    LaunchedEffect(metric, timeRange) {
        scrubbedPoint = null
    }

    val palette = CardioTrendCanvasPalette(
        pointColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
        trendLineColor = TTColor.Zone2,
        gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.onSurface,
        scrubHighlightColor = MaterialTheme.colorScheme.primary
    )

    val density = LocalDensity.current
    val textPaint = remember(density, palette.labelColor) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = palette.labelColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
        }
    }
    val tooltipPaint = remember(density, palette.labelColor) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = palette.labelColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isFakeBoldText = true
        }
    }
    val drawBuffers = remember { CardioTrendDrawBuffers() }

    Canvas(
        modifier = modifier.cardioTrendScrubInput(
            getPoints = { currentPointsState },
            getTouchSlop = { currentTouchSlop },
            getLeftPadPx = { measuredLeftPadRef[0].takeIf { it > 0f } },
            onScrubChange = { scrubbedPoint = it }
        )
    ) {
        val layout = buildCardioPlotLayout(points, yDomain, metric, textPaint)
        measuredLeftPadRef[0] = layout.leftPad

        drawCardioGridAndYAxis(layout, metric, palette.gridColor, textPaint)
        drawCardioScatterPoints(layout, points, palette.pointColor)
        drawCardioRollingCurve(layout, rollingPoints, palette.trendLineColor, drawBuffers.strokePath)
        drawCardioXAxisTicks(layout, points.size, textPaint)
        scrubbedPoint?.let { active ->
            drawCardioScrubTooltip(layout, active, metric, palette, tooltipPaint, drawBuffers.cursorDashEffect)
        }
    }
}

@Preview(showBackground = true, name = "Cardio-Power Trends - Empty Light")
@Composable
private fun PreviewCardioPowerTrendsCardEmptyLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        CardioPowerTrendsCard(
            points = emptyList(),
            rollingPoints = emptyList(),
            selectedMetric = CardioTrendMetric.HR_200W,
            selectedTimeRange = MetricsTimeRange.ALL,
            yDomain = 120.0 to 160.0,
            onSelectMetric = {},
            onSelectTimeRange = {},
            onInfoClick = {}
        )
    }
}

@Preview(showBackground = true, name = "Cardio-Power Trends - Empty Dark AMOLED")
@Composable
private fun PreviewCardioPowerTrendsCardEmptyDarkAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        CardioPowerTrendsCard(
            points = emptyList(),
            rollingPoints = emptyList(),
            selectedMetric = CardioTrendMetric.TAU,
            selectedTimeRange = MetricsTimeRange.THREE_MONTHS,
            yDomain = 20.0 to 60.0,
            onSelectMetric = {},
            onSelectTimeRange = {},
            onInfoClick = {}
        )
    }
}

@Suppress("MagicNumber")
@Preview(showBackground = true)
@Composable
private fun PreviewCardioPowerTrendsCard() {
    ATrainingTrackerTheme {
        val baseMs = 1700000000000L
        val dayMs = 86_400_000L
        val points = listOf(
            CardioPlotPoint(baseMs, 148.0, 1L),
            CardioPlotPoint(baseMs + 10 * dayMs, 142.0, 2L),
            CardioPlotPoint(baseMs + 25 * dayMs, 138.0, 3L),
            CardioPlotPoint(baseMs + 40 * dayMs, 135.0, 4L),
            CardioPlotPoint(baseMs + 60 * dayMs, 131.0, 5L)
        )
        val rolling = CardioPowerTrendsPlotMath.computeRollingTrend(points)
        CardioPowerTrendsCard(
            points = points,
            rollingPoints = rolling,
            selectedMetric = CardioTrendMetric.HR_200W,
            selectedTimeRange = MetricsTimeRange.ALL,
            yDomain = 125.0 to 155.0,
            onSelectMetric = {},
            onSelectTimeRange = {},
            onInfoClick = {}
        )
    }
}
