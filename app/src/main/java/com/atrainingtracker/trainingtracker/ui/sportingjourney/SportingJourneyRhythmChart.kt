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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.roundToInt

private const val RHYTHM_CARD_RADIUS_DP = 12
private const val RHYTHM_READOUT_RADIUS_DP = 8
private const val RHYTHM_SEGMENT_HEIGHT_DP = 34

private val PREVIEW_MONTHLY_KM = listOf(
    145.0, 180.0, 260.0, 320.0, 410.0, 485.0, 540.0, 460.0, 355.0, 240.0, 165.0, 110.0
)
private val PREVIEW_YEARS = listOf(2019, 2020, 2021, 2022, 2023, 2024, 2025, 2026)
private val PREVIEW_YEARLY_KM = listOf(1420.0, 2180.0, 2650.0, 2340.0, 3120.0, 3680.0, 4210.0, 2890.0)
private const val PREVIEW_MONTHLY_SPEED_KMH = 22.0
private const val PREVIEW_MONTHLY_KM_PER_WORKOUT = 28.0
private const val PREVIEW_YEARLY_SPEED_KMH = 23.0
private const val PREVIEW_YEARLY_KM_PER_WORKOUT = 35.0
private const val PREVIEW_YEAR_2026 = 2026

/**
 * Interactive Training Rhythm & Year-over-Year bar chart with Material 3
 * [SingleChoiceSegmentedButtonRow] metric toggle (`Distance` / `Hours` / `Workouts`),
 * Rule 69 rounded-top / sharp-bottom bars, peak bar accent, and [ChartGestureDisambiguator]
 * tap/scrub inspection that never traps vertical scrolling (`REQ-SPT-008.2`, `ATT-9839`).
 */
@Composable
fun TrainingRhythmChartCard(
    series: SportingRhythmSeries,
    horizon: SportingHorizon,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (!series.hasContent) return

    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_rhythm_chart_card"),
        shape = RoundedCornerShape(RHYTHM_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        TrainingRhythmCardContent(
            series = series,
            horizon = horizon,
            isImperial = isImperial,
            palette = palette
        )
    }
}

@Composable
private fun TrainingRhythmCardContent(
    series: SportingRhythmSeries,
    horizon: SportingHorizon,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    val locale = LocalConfiguration.current.safePrimaryLocale()
    var selectedMetric by remember { mutableStateOf(SportingRhythmMetric.DISTANCE) }
    var selectedIndex by remember(series, selectedMetric) { mutableStateOf<Int?>(null) }

    val peakIndex = remember(series, selectedMetric) {
        findRhythmPeakIndex(series.buckets, selectedMetric)
    }
    val headerTitle = stringResource(
        if (series.isMonthly) {
            R.string.sporting_journey_chart_rhythm_monthly_title
        } else {
            R.string.sporting_journey_chart_rhythm_yearly_title
        }
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        InsightCardHeader(
            icon = Icons.Default.BarChart,
            iconTint = palette.accent,
            title = headerTitle,
            pillLabel = resolveRhythmHeaderPill(series, horizon),
            pillColor = palette.accent
        )
        RhythmMetricSegmentedRow(
            selectedMetric = selectedMetric,
            palette = palette,
            onSelectMetric = { selectedMetric = it }
        )
        RhythmInspectionStrip(
            series = series,
            selectedIndex = selectedIndex,
            peakIndex = peakIndex,
            metric = selectedMetric,
            isImperial = isImperial,
            locale = locale,
            palette = palette
        )
        RhythmBarChartCanvas(
            series = series,
            metric = selectedMetric,
            peakIndex = peakIndex,
            selectedIndex = selectedIndex,
            isImperial = isImperial,
            locale = locale,
            palette = palette,
            onSelectIndex = { selectedIndex = it }
        )
    }
}

@Composable
private fun resolveRhythmHeaderPill(
    series: SportingRhythmSeries,
    horizon: SportingHorizon
): String? = when {
    horizon is SportingHorizon.Year -> horizon.year.toString()
    series.buckets.size >= 2 -> stringResource(
        R.string.sporting_journey_chart_rhythm_span_pill,
        series.buckets.first().key,
        series.buckets.last().key
    )
    series.buckets.size == 1 -> series.buckets.first().key.toString()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RhythmMetricSegmentedRow(
    selectedMetric: SportingRhythmMetric,
    palette: TTColor.SportingJourneyPalette,
    onSelectMetric: (SportingRhythmMetric) -> Unit
) {
    val options = listOf(
        SportingRhythmMetric.DISTANCE to R.string.sporting_journey_rhythm_metric_distance,
        SportingRhythmMetric.HOURS to R.string.sporting_journey_rhythm_metric_hours,
        SportingRhythmMetric.WORKOUTS to R.string.sporting_journey_rhythm_metric_workouts
    )
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(RHYTHM_SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_rhythm_metric_selector")
    ) {
        options.forEachIndexed { index, (metric, labelRes) ->
            SegmentedButton(
                selected = selectedMetric == metric,
                onClick = { onSelectMetric(metric) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.accentContainer,
                    activeContentColor = palette.onAccentContainer,
                    activeBorderColor = palette.accent,
                    inactiveContainerColor = palette.statSurface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    inactiveBorderColor = palette.cardBorder
                ),
                modifier = Modifier.testTag("sporting_journey_rhythm_metric_${metric.name.lowercase(Locale.ROOT)}")
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selectedMetric == metric) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RhythmInspectionStrip(
    series: SportingRhythmSeries,
    selectedIndex: Int?,
    peakIndex: Int?,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val inspected = selectedIndex?.let { series.buckets.getOrNull(it) }
    val peak = peakIndex?.let { series.buckets.getOrNull(it) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(
                if (inspected != null) {
                    "sporting_journey_rhythm_tooltip"
                } else {
                    "sporting_journey_rhythm_readout"
                }
            ),
        shape = RoundedCornerShape(RHYTHM_READOUT_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, if (inspected != null) palette.accent else palette.cardBorder)
    ) {
        if (inspected != null) {
            RhythmSelectedReadoutRow(
                bucket = inspected,
                metric = metric,
                isImperial = isImperial,
                locale = locale,
                palette = palette
            )
        } else {
            RhythmIdleReadoutRow(
                peakBucket = peak,
                metric = metric,
                isImperial = isImperial,
                locale = locale,
                palette = palette
            )
        }
    }
}

@Composable
private fun RhythmSelectedReadoutRow(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val periodLabel = formatBucketFullLabel(bucket, locale)
    val primaryVal = formatRhythmMetricPrimary(bucket, metric, isImperial, locale)
    val hoursText = String.format(locale, "%.1f", bucket.activeHours)
    val secondaryMeta = when (metric) {
        SportingRhythmMetric.DISTANCE -> stringResource(
            R.string.sporting_journey_chart_rhythm_tooltip_meta,
            bucket.workoutCount,
            hoursText
        )
        SportingRhythmMetric.HOURS,
        SportingRhythmMetric.WORKOUTS -> formatJourneyDistance(
            bucket.distanceKm,
            decimals = 0,
            isImperial = isImperial,
            locale = locale
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "$periodLabel · $primaryVal",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = secondaryMeta,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RhythmIdleReadoutRow(
    peakBucket: SportingRhythmBucket?,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (peakBucket != null) {
            Text(
                text = stringResource(
                    R.string.sporting_journey_chart_rhythm_peak_summary,
                    formatBucketFullLabel(peakBucket, locale),
                    formatRhythmMetricPrimary(peakBucket, metric, isImperial, locale)
                ),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = stringResource(R.string.sporting_journey_chart_rhythm_tap_hint),
            style = MaterialTheme.typography.labelSmall,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun formatRhythmMetricPrimary(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale
): String = when (metric) {
    SportingRhythmMetric.DISTANCE -> formatJourneyDistance(
        distanceKm = bucket.distanceKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    SportingRhythmMetric.HOURS -> stringResource(
        R.string.sporting_journey_chart_rhythm_hours_val,
        String.format(locale, "%.1f", bucket.activeHours)
    )
    SportingRhythmMetric.WORKOUTS -> stringResource(
        R.string.sporting_journey_chart_rhythm_workouts_val,
        bucket.workoutCount
    )
}

internal fun previewMonthlyRhythmSeries(): SportingRhythmSeries = SportingRhythmSeries(
    isMonthly = true,
    buckets = PREVIEW_MONTHLY_KM.mapIndexed { idx, d ->
        SportingRhythmBucket(
            key = idx + 1,
            isMonthly = true,
            distanceKm = d,
            activeHours = d / PREVIEW_MONTHLY_SPEED_KMH,
            workoutCount = (d / PREVIEW_MONTHLY_KM_PER_WORKOUT).roundToInt().coerceAtLeast(1)
        )
    }
)

internal fun previewYearlyRhythmSeries(): SportingRhythmSeries = SportingRhythmSeries(
    isMonthly = false,
    buckets = PREVIEW_YEARS.zip(PREVIEW_YEARLY_KM).map { (yr, d) ->
        SportingRhythmBucket(
            key = yr,
            isMonthly = false,
            distanceKm = d,
            activeHours = d / PREVIEW_YEARLY_SPEED_KMH,
            workoutCount = (d / PREVIEW_YEARLY_KM_PER_WORKOUT).roundToInt()
        )
    }
)

@Preview(showBackground = true, name = "Rhythm Chart - Monthly Light")
@Composable
private fun RhythmMonthlyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        TrainingRhythmChartCard(
            series = previewMonthlyRhythmSeries(),
            horizon = SportingHorizon.Year(PREVIEW_YEAR_2026),
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Rhythm Chart - Yearly Dark")
@Composable
private fun RhythmYearlyDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        TrainingRhythmChartCard(
            series = previewYearlyRhythmSeries(),
            horizon = SportingHorizon.AllTime,
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Rhythm Chart - AMOLED Imperial")
@Composable
private fun RhythmAmoledImperialPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        TrainingRhythmChartCard(
            series = previewYearlyRhythmSeries(),
            horizon = SportingHorizon.AllTime,
            isImperial = true,
            modifier = Modifier.padding(16.dp)
        )
    }
}
