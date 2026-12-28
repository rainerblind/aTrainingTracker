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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val CIRCADIAN_HOURS = 24
private const val CIRCADIAN_WINDOW_SPAN = 2
private const val DEGREES_PER_HOUR = 15f
private const val TOP_OFFSET_DEGREES = -90f
private const val FULL_CIRCLE_DEGREES = 360.0
private const val RAD_PER_DEG = PI / 180.0
private const val DIAL_SIZE_DP = 244
private const val DIAL_LABEL_MARGIN_DP = 28
private const val DIAL_INNER_RADIUS_FRAC = 0.35f
private const val DIAL_MID_RING_FRAC = 0.68f
private const val DIAL_STROKE_WIDTH_FRAC = 0.085f
private const val DIAL_START_CAP_MULT = 0.7f
private const val DIAL_END_CAP_MULT = 0.6f
private const val DIAL_IDLE_DOT_MULT = 0.22f
private const val DIAL_MIN_BAR_FRAC = 0.14f
private const val DIAL_RING_STROKE_DP = 1
private const val DIAL_AMBIENT_STROKE_DP = 3
private const val DIAL_ACTIVE_BAR_ALPHA = 0.55f
private const val DIAL_DIMMED_BAR_ALPHA = 0.28f
private const val DIAL_AMBIENT_ARC_ALPHA = 0.32f
private const val DIAL_RING_ALPHA = 0.55f
private const val DIAL_NIGHT_ALPHA = 0.52f
private const val DIAL_PEAK_HALO_ALPHA = 0.26f
private const val DIAL_PEAK_DOT_DP = 3
private const val DIAL_PEAK_HALO_DP = 6
private const val SPLIT_BAR_HEIGHT_DP = 8
private const val SPLIT_BAR_RADIUS_DP = 4
private const val CARD_RADIUS_DP = 12
private const val READOUT_RADIUS_DP = 8
private const val DAWN_START_DEG = -15f
private const val DAWN_SWEEP_DEG = 60f
private const val DAY_START_DEG = 45f
private const val DAY_SWEEP_DEG = 120f
private const val DUSK_START_DEG = 165f
private const val DUSK_SWEEP_DEG = 60f
private const val NIGHT_START_DEG = 225f
private const val NIGHT_SWEEP_DEG = 120f
private const val CARDINAL_HOURS_COUNT = 4
private const val CARDINAL_STEP_HOURS = 6
private const val LABEL_RADIAL_OFFSET_DP = 14
private const val DOT_SIZE_DP = 8

private val PREVIEW_HOURLY_COUNTS = intArrayOf(
    0, 0, 0, 0, 1, 6, 18, 14, 7, 5, 4, 3,
    6, 4, 3, 5, 8, 13, 11, 5, 2, 1, 0, 0
)
private const val PREVIEW_HOURS_PER_WORKOUT = 1.15
private const val PREVIEW_DAYS_IN_WEEK = 7
private const val PREVIEW_DOW_BASE = 10
private const val PREVIEW_DOW_STEP = 3
private const val PREVIEW_PEAK_HOUR = 6
private const val PREVIEW_PEAK_COUNT = 18

/**
 * Bespoke 24-Hour Circadian Clock Dial visualization displaying proportional hourly launch
 * frequency (`00..23`), cardinal markers (`00`, `06`, `12`, `18`), peak launch window highlight,
 * tap-to-inspect hour readout, and Dawn/Day/Dusk/Night split (`REQ-SPT-008.1`, `ATT-9839`).
 *
 * Omitted cleanly when [distribution] contains zero workouts.
 */
@Composable
fun CircadianClockDialCard(
    distribution: SportingCircadianDistribution,
    modifier: Modifier = Modifier
) {
    if (!distribution.hasContent) return

    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    var selectedHour by remember(distribution) { mutableStateOf<Int?>(null) }

    val peakHour = distribution.peakHour ?: 0
    val windowEnd = (peakHour + CIRCADIAN_WINDOW_SPAN) % CIRCADIAN_HOURS
    val focusedHour = selectedHour ?: peakHour
    val focusedBucket = distribution.hourlyBuckets.firstOrNull { it.hour == focusedHour }
        ?: SportingHourlyBucket(hour = focusedHour)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_circadian_chart_card"),
        shape = RoundedCornerShape(CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InsightCardHeader(
                icon = Icons.Default.Schedule,
                iconTint = palette.circadianAccent,
                title = stringResource(R.string.sporting_journey_chart_circadian_title),
                pillLabel = stringResource(
                    R.string.sporting_journey_chart_circadian_window_pill,
                    peakHour,
                    windowEnd
                ),
                pillColor = palette.circadianAccent
            )
            CircadianClockDialBody(
                distribution = distribution,
                focusedBucket = focusedBucket,
                selectedHour = selectedHour,
                palette = palette,
                onSelectHour = { hour -> selectedHour = hour }
            )
            CircadianReadoutStrip(
                selectedBucket = selectedHour?.let { hr ->
                    distribution.hourlyBuckets.firstOrNull { it.hour == hr }
                },
                locale = locale,
                palette = palette
            )
            DayPeriodSplitSection(
                split = distribution.dayPeriodSplit,
                palette = palette
            )
        }
    }
}

@Composable
private fun CircadianClockDialBody(
    distribution: SportingCircadianDistribution,
    focusedBucket: SportingHourlyBucket,
    selectedHour: Int?,
    palette: TTColor.SportingJourneyPalette,
    onSelectHour: (Int?) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val ringStroke = remember(density) { Stroke(width = with(density) { DIAL_RING_STROKE_DP.dp.toPx() }) }
    val ambientStroke = remember(density) {
        Stroke(width = with(density) { DIAL_AMBIENT_STROKE_DP.dp.toPx() }, cap = StrokeCap.Butt)
    }
    val cardinalLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val nightColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DIAL_NIGHT_ALPHA)
    val currentSelected by rememberUpdatedState(selectedHour)
    val currentOnSelect by rememberUpdatedState(onSelectHour)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(DIAL_SIZE_DP.dp)
                .testTag("sporting_journey_circadian_canvas")
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = (minOf(size.width, size.height) / 2f) - DIAL_LABEL_MARGIN_DP.dp.toPx()
                        val tapped = resolveTappedClockHour(
                            tapOffset = offset,
                            center = center,
                            innerRadius = maxRadius * DIAL_INNER_RADIUS_FRAC
                        )
                        val next = if (tapped == null || tapped == currentSelected) null else tapped
                        currentOnSelect(next)
                    }
                }
        ) {
            drawCircadianClockDial(
                distribution = distribution,
                selectedHour = selectedHour,
                style = CircadianDialRenderStyle(
                    palette = palette,
                    nightColor = nightColor,
                    textMeasurer = textMeasurer,
                    cardinalLabelStyle = cardinalLabelStyle,
                    ringStroke = ringStroke,
                    ambientStroke = ambientStroke
                )
            )
        }
        CircadianHubReadout(
            bucket = focusedBucket,
            isSelected = selectedHour != null,
            palette = palette
        )
    }
}

@Composable
private fun CircadianHubReadout(
    bucket: SportingHourlyBucket,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag("sporting_journey_circadian_hub")
    ) {
        Text(
            text = String.format(Locale.ROOT, "%02d:00", bucket.hour),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = if (isSelected) palette.accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = stringResource(R.string.sporting_journey_chart_circadian_hub_count, bucket.workoutCount),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun CircadianReadoutStrip(
    selectedBucket: SportingHourlyBucket?,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val readoutText = if (selectedBucket != null) {
        val endHour = (selectedBucket.hour + 1) % CIRCADIAN_HOURS
        val hoursFormatted = String.format(locale, "%.1f", selectedBucket.activeHours)
        stringResource(
            R.string.sporting_journey_chart_circadian_selected_readout,
            selectedBucket.hour,
            endHour,
            selectedBucket.workoutCount,
            hoursFormatted
        )
    } else {
        stringResource(R.string.sporting_journey_chart_circadian_tap_hint)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_circadian_readout"),
        shape = RoundedCornerShape(READOUT_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Text(
            text = readoutText,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (selectedBucket != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selectedBucket != null) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun DayPeriodSplitSection(
    split: SportingDayPeriodSplit,
    palette: TTColor.SportingJourneyPalette
) {
    val total = split.totalCount
    if (total <= 0) return

    val percentages = SportingJourneyCalculator.computeDayPeriodPercentages(split)
    val nightColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DIAL_NIGHT_ALPHA)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_circadian_split"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(SPLIT_BAR_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(SPLIT_BAR_RADIUS_DP.dp))
                .background(palette.progressTrack)
        ) {
            DayPeriodSegment(weight = split.dawnCount, color = palette.accent)
            DayPeriodSegment(weight = split.dayCount, color = palette.circadianAccent)
            DayPeriodSegment(weight = split.duskCount, color = palette.biologicalAccent)
            DayPeriodSegment(weight = split.nightCount, color = nightColor)
        }
        DayPeriodLegendGrid(percentages = percentages, palette = palette, nightColor = nightColor)
    }
}

@Composable
private fun DayPeriodLegendGrid(
    percentages: SportingDayPeriodPercentages,
    palette: TTColor.SportingJourneyPalette,
    nightColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DayPeriodLegendItem(
            label = stringResource(R.string.sporting_journey_chart_period_dawn),
            percent = percentages.dawnPct,
            color = palette.accent,
            modifier = Modifier.weight(1f)
        )
        DayPeriodLegendItem(
            label = stringResource(R.string.sporting_journey_chart_period_day),
            percent = percentages.dayPct,
            color = palette.circadianAccent,
            modifier = Modifier.weight(1f)
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DayPeriodLegendItem(
            label = stringResource(R.string.sporting_journey_chart_period_dusk),
            percent = percentages.duskPct,
            color = palette.biologicalAccent,
            modifier = Modifier.weight(1f)
        )
        DayPeriodLegendItem(
            label = stringResource(R.string.sporting_journey_chart_period_night),
            percent = percentages.nightPct,
            color = nightColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun RowScope.DayPeriodSegment(
    weight: Int,
    color: Color
) {
    if (weight > 0) {
        Box(
            modifier = Modifier
                .weight(weight.toFloat())
                .height(SPLIT_BAR_HEIGHT_DP.dp)
                .background(color)
        )
    }
}

@Composable
private fun DayPeriodLegendItem(
    label: String,
    percent: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(DOT_SIZE_DP.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = stringResource(R.string.sporting_journey_chart_period_pct, label, percent),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class CircadianDialRenderStyle(
    val palette: TTColor.SportingJourneyPalette,
    val nightColor: Color,
    val textMeasurer: TextMeasurer,
    val cardinalLabelStyle: TextStyle,
    val ringStroke: Stroke,
    val ambientStroke: Stroke
)

private fun DrawScope.drawCircadianClockDial(
    distribution: SportingCircadianDistribution,
    selectedHour: Int?,
    style: CircadianDialRenderStyle
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val outerRadius = (minOf(size.width, size.height) / 2f - DIAL_LABEL_MARGIN_DP.dp.toPx()).coerceAtLeast(1f)
    val innerRadius = outerRadius * DIAL_INNER_RADIUS_FRAC

    drawClockReferenceRings(center, innerRadius, outerRadius, style.ringStroke, style.palette)
    drawAmbientPeriodArcs(center, outerRadius, style.palette, style.nightColor, style.ambientStroke)
    drawHourlyRadialBars(center, innerRadius, outerRadius, distribution, selectedHour, style.palette)
    drawCardinalHourLabels(center, outerRadius, style.textMeasurer, style.cardinalLabelStyle)
}

private fun DrawScope.drawClockReferenceRings(
    center: Offset,
    innerRadius: Float,
    outerRadius: Float,
    ringStroke: Stroke,
    palette: TTColor.SportingJourneyPalette
) {
    val ringColor = palette.cardBorder.copy(alpha = DIAL_RING_ALPHA)
    drawCircle(color = ringColor, radius = innerRadius, center = center, style = ringStroke)
    drawCircle(
        color = ringColor,
        radius = outerRadius * DIAL_MID_RING_FRAC,
        center = center,
        style = ringStroke
    )
    drawCircle(color = ringColor, radius = outerRadius, center = center, style = ringStroke)
}

private fun DrawScope.drawAmbientPeriodArcs(
    center: Offset,
    outerRadius: Float,
    palette: TTColor.SportingJourneyPalette,
    nightColor: Color,
    stroke: Stroke
) {
    val arcRadius = outerRadius + stroke.width
    val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
    val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

    drawArc(
        color = palette.accent.copy(alpha = DIAL_AMBIENT_ARC_ALPHA),
        startAngle = DAWN_START_DEG,
        sweepAngle = DAWN_SWEEP_DEG,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
    drawArc(
        color = palette.circadianAccent.copy(alpha = DIAL_AMBIENT_ARC_ALPHA),
        startAngle = DAY_START_DEG,
        sweepAngle = DAY_SWEEP_DEG,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
    drawArc(
        color = palette.biologicalAccent.copy(alpha = DIAL_AMBIENT_ARC_ALPHA),
        startAngle = DUSK_START_DEG,
        sweepAngle = DUSK_SWEEP_DEG,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
    drawArc(
        color = nightColor.copy(alpha = DIAL_AMBIENT_ARC_ALPHA),
        startAngle = NIGHT_START_DEG,
        sweepAngle = NIGHT_SWEEP_DEG,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
}

private fun DrawScope.drawHourlyRadialBars(
    center: Offset,
    innerRadius: Float,
    outerRadius: Float,
    distribution: SportingCircadianDistribution,
    selectedHour: Int?,
    palette: TTColor.SportingJourneyPalette
) {
    val maxCount = distribution.hourlyBuckets.maxOfOrNull { it.workoutCount }?.coerceAtLeast(1) ?: 1
    val barStrokeWidth = (outerRadius * DIAL_STROKE_WIDTH_FRAC).coerceAtLeast(2f)
    val startR = innerRadius + barStrokeWidth * DIAL_START_CAP_MULT
    val maxBarLen = (outerRadius - startR - barStrokeWidth * DIAL_END_CAP_MULT).coerceAtLeast(1f)

    for (bucket in distribution.hourlyBuckets) {
        val angleRad = ((bucket.hour * DEGREES_PER_HOUR) + TOP_OFFSET_DEGREES) * RAD_PER_DEG
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val isHighlighted = bucket.hour == (selectedHour ?: distribution.peakHour)

        if (bucket.workoutCount <= 0) {
            val dotPos = Offset(center.x + startR * cosA, center.y + startR * sinA)
            drawCircle(color = palette.progressTrack, radius = barStrokeWidth * DIAL_IDLE_DOT_MULT, center = dotPos)
            continue
        }

        val rawFrac = bucket.workoutCount.toFloat() / maxCount.toFloat()
        val barLen = maxBarLen * rawFrac.coerceIn(DIAL_MIN_BAR_FRAC, 1f)
        val endR = startR + barLen
        val start = Offset(center.x + startR * cosA, center.y + startR * sinA)
        val end = Offset(center.x + endR * cosA, center.y + endR * sinA)
        val barColor = when {
            isHighlighted -> palette.accent
            selectedHour != null -> palette.circadianAccent.copy(alpha = DIAL_DIMMED_BAR_ALPHA)
            else -> palette.circadianAccent.copy(alpha = DIAL_ACTIVE_BAR_ALPHA)
        }
        drawLine(color = barColor, start = start, end = end, strokeWidth = barStrokeWidth, cap = StrokeCap.Round)
        if (isHighlighted) {
            drawCircle(
                color = palette.accent.copy(alpha = DIAL_PEAK_HALO_ALPHA),
                radius = DIAL_PEAK_HALO_DP.dp.toPx(),
                center = end
            )
            drawCircle(color = palette.accent, radius = DIAL_PEAK_DOT_DP.dp.toPx(), center = end)
        }
    }
}

private fun DrawScope.drawCardinalHourLabels(
    center: Offset,
    outerRadius: Float,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle
) {
    val labelRadius = outerRadius + LABEL_RADIAL_OFFSET_DP.dp.toPx()
    for (idx in 0 until CARDINAL_HOURS_COUNT) {
        val hour = idx * CARDINAL_STEP_HOURS
        val angleRad = ((hour * DEGREES_PER_HOUR) + TOP_OFFSET_DEGREES) * RAD_PER_DEG
        val label = String.format(Locale.ROOT, "%02d", hour)
        val layout = textMeasurer.measure(text = label, style = labelStyle)
        val cx = center.x + labelRadius * cos(angleRad).toFloat()
        val cy = center.y + labelRadius * sin(angleRad).toFloat()
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(cx - layout.size.width / 2f, cy - layout.size.height / 2f)
        )
    }
}

internal fun resolveTappedClockHour(
    tapOffset: Offset,
    center: Offset,
    innerRadius: Float
): Int? {
    val dx = (tapOffset.x - center.x).toDouble()
    val dy = (tapOffset.y - center.y).toDouble()
    if (hypot(dx, dy) < innerRadius) return null
    val angleDeg = (Math.toDegrees(atan2(dy, dx)) - TOP_OFFSET_DEGREES + FULL_CIRCLE_DEGREES) % FULL_CIRCLE_DEGREES
    return (angleDeg / DEGREES_PER_HOUR.toDouble()).roundToInt() % CIRCADIAN_HOURS
}

internal fun previewCircadianDistribution(): SportingCircadianDistribution {
    val buckets = PREVIEW_HOURLY_COUNTS.mapIndexed { hr, cnt ->
        SportingHourlyBucket(hour = hr, workoutCount = cnt, activeHours = cnt * PREVIEW_HOURS_PER_WORKOUT)
    }
    return SportingCircadianDistribution(
        hourlyBuckets = buckets,
        weekdayBuckets = List(PREVIEW_DAYS_IN_WEEK) {
            SportingWeekdayBucket(it, PREVIEW_DOW_BASE + it * PREVIEW_DOW_STEP)
        },
        peakHour = PREVIEW_PEAK_HOUR,
        peakHourCount = PREVIEW_PEAK_COUNT,
        dayPeriodSplit = SportingJourneyCalculator.computeDayPeriodSplit(buckets)
    )
}

@Preview(showBackground = true, name = "Circadian Clock - Light")
@Composable
private fun CircadianClockLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        CircadianClockDialCard(
            distribution = previewCircadianDistribution(),
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Circadian Clock - Dark")
@Composable
private fun CircadianClockDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        CircadianClockDialCard(
            distribution = previewCircadianDistribution(),
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Circadian Clock - AMOLED")
@Composable
private fun CircadianClockAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        CircadianClockDialCard(
            distribution = previewCircadianDistribution(),
            modifier = Modifier.padding(16.dp)
        )
    }
}
