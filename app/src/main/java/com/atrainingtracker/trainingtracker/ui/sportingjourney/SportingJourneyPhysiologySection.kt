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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MonitorHeart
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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.Month
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PHYS_CARD_RADIUS_DP = 12
private const val PHYS_TILE_RADIUS_DP = 8
private const val PHYS_SEGMENT_HEIGHT_DP = 34
private const val PHYS_CANVAS_HEIGHT_DP = 168
private const val PHYS_LEFT_PAD_DP = 52
private const val PHYS_RIGHT_PAD_DP = 12
private const val PHYS_TOP_PAD_DP = 14
private const val PHYS_BOTTOM_PAD_DP = 24
private const val PHYS_STROKE_WIDTH_DP = 2.5f
private const val PHYS_DOT_RADIUS_DP = 3.5f
private const val PHYS_SELECTED_DOT_RADIUS_DP = 5.5f
private const val PHYS_GRID_ALPHA = 0.45f
private const val PHYS_FILL_TOP_ALPHA = 0.22f
private const val PHYS_FILL_BOTTOM_ALPHA = 0.02f
private const val PHYS_DASH_PX = 6f
private const val PHYS_LABEL_GAP_DP = 6
private const val PHYS_MAX_X_LABELS = 5
private const val PHYS_TILE_LABEL_MAX_LINES = 2
private const val PHYS_COMPACT_VALUE_LENGTH = 11
private const val PHYS_METERS_PER_YARD = 0.9144
private const val PHYS_HALF = 0.5
private const val PHYS_MIN_POINTS_FOR_TREND = 2
private const val PHYS_MIN_AXIS_SPAN = 1e-6

private const val PREVIEW_HRV_SAMPLES = 94
private const val PREVIEW_HRV_AVG = 61.4
private const val PREVIEW_HRV_DELTA = 5.2
private const val PREVIEW_RHR_AVG = 49.0
private const val PREVIEW_RHR_DELTA = -2.1
private const val PREVIEW_EF_SAMPLES = 142
private const val PREVIEW_EF_AVG = 1.54
private const val PREVIEW_EF_DELTA = 0.11
private const val PREVIEW_EF_DECOUPLING = 3.4
private const val PREVIEW_HR_COUNT = 204
private const val PREVIEW_HR_AVG = 146
private const val PREVIEW_HR_PEAK = 186
private const val PREVIEW_PWR_COUNT = 142
private const val PREVIEW_PWR_AVG = 216
private const val PREVIEW_PWR_PEAK = 685
private const val PREVIEW_SPD_COUNT = 204
private const val PREVIEW_SPD_MPS = 8.1

private val PREVIEW_HRV_SERIES = listOf(
    PhysiologyTrendPoint(2022, false, 54.0, 22),
    PhysiologyTrendPoint(2023, false, 57.5, 24),
    PhysiologyTrendPoint(2024, false, 60.2, 23),
    PhysiologyTrendPoint(2025, false, 63.1, 25),
    PhysiologyTrendPoint(2026, false, 65.4, 18)
)

private val PREVIEW_EF_SERIES = listOf(
    PhysiologyTrendPoint(2022, false, 1.41, 24),
    PhysiologyTrendPoint(2023, false, 1.46, 30),
    PhysiologyTrendPoint(2024, false, 1.52, 34),
    PhysiologyTrendPoint(2025, false, 1.58, 32),
    PhysiologyTrendPoint(2026, false, 1.63, 22)
)

private val PREVIEW_HR_SERIES = listOf(
    PhysiologyTrendPoint(2022, false, 151.0, 38),
    PhysiologyTrendPoint(2023, false, 149.0, 42),
    PhysiologyTrendPoint(2024, false, 147.0, 46),
    PhysiologyTrendPoint(2025, false, 145.0, 44),
    PhysiologyTrendPoint(2026, false, 143.0, 34)
)

private data class PhysiologyStatTileModel(
    val tag: String,
    val label: String,
    val value: String,
    val subtitle: String?,
    val accentColor: Color
)

private data class PhysiologyTrendDrawSpec(
    val points: List<PhysiologyTrendPoint>,
    val bounds: PhysiologyYAxisBounds,
    val metric: PhysiologyTrendMetric,
    val isPowerEf: Boolean,
    val isImperial: Boolean,
    val locale: Locale,
    val lineColor: Color,
    val gridColor: Color,
    val selectedIndex: Int?,
    val surfaceColor: Color,
    val textMeasurer: TextMeasurer,
    val axisLabelStyle: TextStyle
)

/**
 * Non-gamified Longitudinal Physiology Evolution insight card for *My Sporting Journey*
 * (`REQ-SPT-009.2`, `ATT-10077`).
 *
 * Surfaces Morning HRV RMSSD & Resting HR shifts, Aerobic Efficiency (`EF`), Cardio/Output
 * baselines, and an interactive Compose `Canvas` longitudinal trend chart with outlier-resilient
 * Y-axis bounds and explicit X/Y axis ticks (`design_guidelines.md §2.6`). Completely omitted
 * when [evolution] has no backing records.
 */
@Composable
fun SportingJourneyPhysiologyCard(
    evolution: SportingPhysiologyEvolution,
    horizon: SportingHorizon,
    sportFilter: SportingSportFilter,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (!evolution.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    var selectedEfPowerMode by remember(evolution.aerobicEfficiency) {
        mutableStateOf(evolution.aerobicEfficiency?.isPowerBased ?: true)
    }
    val activeEf = resolveActiveEfCohort(evolution.aerobicEfficiency, selectedEfPowerMode)
    val hasDualEfCohorts = evolution.aerobicEfficiency?.secondaryCohort?.hasContent == true
    val effectiveEvolution = resolveEffectiveEvolution(evolution, activeEf)
    val tiles = buildPhysiologyTiles(
        evolution = effectiveEvolution,
        sportFilter = sportFilter,
        showEfCohortLabel = hasDualEfCohorts || sportFilter == SportingSportFilter.ALL,
        isImperial = isImperial,
        locale = locale,
        palette = palette
    )
    val availableMetrics = resolveAvailableTrendMetrics(effectiveEvolution)
    val headerPill = resolvePhysiologyHeaderPill(effectiveEvolution)

    Card(
        modifier = modifier.fillMaxWidth().testTag("sporting_journey_physiology_card"),
        shape = RoundedCornerShape(PHYS_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TelemetryCardHeader(
                icon = Icons.Default.MonitorHeart,
                iconTint = palette.accent,
                title = stringResource(R.string.sporting_journey_physiology_title),
                pillLabel = headerPill,
                pillColor = palette.accent
            )
            if (hasDualEfCohorts) {
                EfCohortSegmentedRow(activeEf?.isPowerBased ?: true) { selectedEfPowerMode = it }
            }
            if (tiles.isNotEmpty()) PhysiologyMetricsGrid(tiles = tiles, palette = palette)
            if (availableMetrics.isNotEmpty()) {
                PhysiologyTrendSection(
                    effectiveEvolution, availableMetrics, horizon, isImperial, locale, palette
                )
            }
        }
    }
}

private fun resolveEffectiveEvolution(
    evolution: SportingPhysiologyEvolution,
    activeEf: AerobicEfficiencyEvolution?
): SportingPhysiologyEvolution =
    if (activeEf === evolution.aerobicEfficiency) evolution else evolution.copy(aerobicEfficiency = activeEf)

private fun resolveActiveEfCohort(
    primary: AerobicEfficiencyEvolution?,
    preferPower: Boolean
): AerobicEfficiencyEvolution? {
    val secondary = primary?.secondaryCohort?.takeIf { it.hasContent }
    val switchToSecondary = secondary != null &&
        primary.isPowerBased != preferPower &&
        secondary.isPowerBased == preferPower
    return if (switchToSecondary) secondary else primary
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EfCohortSegmentedRow(
    isPowerSelected: Boolean,
    onSelectPowerMode: (Boolean) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(PHYS_SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_phys_ef_cohort_switcher")
    ) {
        listOf(
            true to (R.string.sporting_journey_physiology_ef_cohort_power to "sporting_journey_phys_ef_cohort_power"),
            false to (R.string.sporting_journey_physiology_ef_cohort_speed to "sporting_journey_phys_ef_cohort_speed")
        ).forEachIndexed { index, (isPower, labelAndTag) ->
            SegmentedButton(
                selected = isPowerSelected == isPower,
                onClick = { onSelectPowerMode(isPower) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.testTag(labelAndTag.second)
            ) {
                Text(
                    text = stringResource(labelAndTag.first),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun resolvePhysiologyHeaderPill(evolution: SportingPhysiologyEvolution): String? {
    val sessions = maxOf(
        evolution.aerobicEfficiency?.sampleCount ?: 0,
        evolution.cardioOutput?.hrTrackedCount ?: 0,
        evolution.hrvReadiness?.sampleCount ?: 0
    )
    return if (sessions > 0) {
        stringResource(R.string.sporting_journey_physiology_pill_sessions, sessions)
    } else {
        null
    }
}

private fun resolveAvailableTrendMetrics(evolution: SportingPhysiologyEvolution): List<PhysiologyTrendMetric> =
    buildList {
        if ((evolution.aerobicEfficiency?.series?.size ?: 0) >= PHYS_MIN_POINTS_FOR_TREND) {
            add(PhysiologyTrendMetric.AEROBIC_EFFICIENCY)
        }
        if ((evolution.hrvReadiness?.rmssdSeries?.size ?: 0) >= PHYS_MIN_POINTS_FOR_TREND) {
            add(PhysiologyTrendMetric.HRV_RMSSD)
        }
        if ((evolution.cardioOutput?.hrSeries?.size ?: 0) >= PHYS_MIN_POINTS_FOR_TREND) {
            add(PhysiologyTrendMetric.HEART_RATE)
        }
    }

@Composable
private fun buildPhysiologyTiles(
    evolution: SportingPhysiologyEvolution,
    sportFilter: SportingSportFilter,
    showEfCohortLabel: Boolean,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): List<PhysiologyStatTileModel> {
    val tiles = mutableListOf<PhysiologyStatTileModel>()
    evolution.hrvReadiness?.takeIf { it.hasContent }?.let { hrv ->
        tiles.add(buildHrvTile(hrv, locale, palette))
        hrv.avgRestingHrBpm?.let { rhr ->
            tiles.add(buildRestingHrTile(rhr, hrv.restingHrDeltaBpm, locale, palette))
        }
    }
    evolution.aerobicEfficiency?.takeIf { it.hasContent }?.let { ef ->
        tiles.add(buildAerobicEfTile(ef, showEfCohortLabel, isImperial, locale, palette))
    }
    evolution.cardioOutput?.takeIf { it.hasContent }?.let { cardio ->
        buildHrOutputTile(cardio, palette)?.let { tiles.add(it) }
        buildPrimaryOutputTile(cardio, sportFilter, isImperial, locale, palette)?.let { tiles.add(it) }
    }
    return tiles
}

@Composable
private fun buildHrvTile(
    hrv: HrvReadinessEvolution,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): PhysiologyStatTileModel {
    val valueText = if (hrv.avgRmssdMs.isFinite()) {
        stringResource(R.string.sporting_journey_unit_ms_fmt, String.format(locale, "%.0f", hrv.avgRmssdMs))
    } else {
        "--"
    }
    val sub = hrv.rmssdDeltaMs?.takeIf { it.isFinite() }?.let { delta ->
        val signed = stringResource(R.string.sporting_journey_unit_ms_fmt, formatSignedDecimal(delta, 1, locale))
        stringResource(R.string.sporting_journey_physiology_hrv_delta_sub, signed, hrv.sampleCount)
    } ?: stringResource(R.string.sporting_journey_physiology_hrv_sub, hrv.sampleCount)
    return PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_hrv",
        label = stringResource(R.string.sporting_journey_physiology_hrv_label),
        value = valueText,
        subtitle = sub,
        accentColor = palette.explorerAccent
    )
}

@Composable
private fun buildRestingHrTile(
    avgRhr: Double,
    deltaRhr: Double?,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): PhysiologyStatTileModel {
    val valueText = if (avgRhr.isFinite()) {
        stringResource(R.string.sporting_journey_unit_bpm_fmt, avgRhr.roundToInt().toString())
    } else {
        "--"
    }
    val sub = deltaRhr?.takeIf { it.isFinite() }?.let { delta ->
        val signed = stringResource(R.string.sporting_journey_unit_bpm_fmt, formatSignedDecimal(delta, 1, locale))
        stringResource(R.string.sporting_journey_physiology_rhr_delta_sub, signed)
    }
    return PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_rhr",
        label = stringResource(R.string.sporting_journey_physiology_rhr_label),
        value = valueText,
        subtitle = sub,
        accentColor = palette.biologicalAccent
    )
}

@Composable
private fun buildAerobicEfTile(
    ef: AerobicEfficiencyEvolution,
    showEfCohortLabel: Boolean,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): PhysiologyStatTileModel {
    val valueText = formatLocalizedEfValue(ef.avgEf, ef.isPowerBased, isImperial, locale)
    val sub = when {
        ef.efDelta != null && ef.efDelta.isFinite() -> {
            val displayDelta = convertEfForDisplay(ef.efDelta, ef.isPowerBased, isImperial)
            stringResource(
                R.string.sporting_journey_physiology_ef_delta_sub,
                formatSignedDecimal(displayDelta, 2, locale),
                ef.sampleCount
            )
        }
        ef.avgDecouplingPct != null && ef.avgDecouplingPct.isFinite() -> stringResource(
            R.string.sporting_journey_physiology_ef_decoupling_sub,
            String.format(locale, "%.1f", ef.avgDecouplingPct),
            ef.sampleCount
        )
        else -> stringResource(R.string.sporting_journey_physiology_pill_sessions, ef.sampleCount)
    }
        val labelRes = when {
            !showEfCohortLabel -> R.string.sporting_journey_physiology_ef_label
            ef.isPowerBased -> R.string.sporting_journey_physiology_ef_cohort_power
            else -> R.string.sporting_journey_physiology_ef_cohort_speed
        }
    return PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_ef",
        label = stringResource(labelRes),
        value = valueText,
        subtitle = sub,
        accentColor = palette.accent
    )
}

@Composable
private fun buildHrOutputTile(
    cardio: CardioOutputSummary,
    palette: TTColor.SportingJourneyPalette
): PhysiologyStatTileModel? {
    val avgHr = cardio.avgHrBpm ?: return null
    val valueText = if (cardio.peakHrBpm != null && cardio.peakHrBpm >= avgHr) {
        stringResource(R.string.sporting_journey_unit_bpm_pair_fmt, avgHr, cardio.peakHrBpm)
    } else {
        stringResource(R.string.sporting_journey_unit_bpm_fmt, avgHr.toString())
    }
    return PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_hr",
        label = stringResource(R.string.sporting_journey_physiology_hr_label),
        value = valueText,
        subtitle = stringResource(R.string.sporting_journey_physiology_pill_sessions, cardio.hrTrackedCount),
        accentColor = palette.biologicalAccent
    )
}

@Composable
private fun buildPrimaryOutputTile(
    cardio: CardioOutputSummary,
    sportFilter: SportingSportFilter,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): PhysiologyStatTileModel? = when {
    sportFilter == SportingSportFilter.RUNNING && cardio.avgSpeedMps != null -> PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_output",
        label = stringResource(R.string.sporting_journey_physiology_pace_label),
        value = formatRunningPace(cardio.avgSpeedMps, isImperial = isImperial, locale = locale),
        subtitle = stringResource(R.string.sporting_journey_physiology_pill_sessions, cardio.speedTrackedCount),
        accentColor = palette.circadianAccent
    )
    cardio.avgPowerWatts != null -> {
        val valueText = if (cardio.peakPowerWatts != null && cardio.peakPowerWatts >= cardio.avgPowerWatts) {
            stringResource(R.string.sporting_journey_unit_watts_pair_fmt, cardio.avgPowerWatts, cardio.peakPowerWatts)
        } else {
            stringResource(R.string.sporting_journey_unit_watts_fmt, cardio.avgPowerWatts)
        }
        PhysiologyStatTileModel(
            tag = "sporting_journey_phys_tile_output",
            label = stringResource(R.string.sporting_journey_physiology_power_label),
            value = valueText,
            subtitle = stringResource(R.string.sporting_journey_physiology_pill_sessions, cardio.powerTrackedCount),
            accentColor = palette.powerAccent
        )
    }
    cardio.avgSpeedMps != null -> PhysiologyStatTileModel(
        tag = "sporting_journey_phys_tile_output",
        label = stringResource(R.string.sporting_journey_physiology_speed_label),
        value = formatAverageSpeed(cardio.avgSpeedMps, isImperial = isImperial, locale = locale),
        subtitle = stringResource(R.string.sporting_journey_physiology_pill_sessions, cardio.speedTrackedCount),
        accentColor = palette.circadianAccent
    )
    else -> null
}

@Composable
private fun PhysiologyMetricsGrid(
    tiles: List<PhysiologyStatTileModel>,
    palette: TTColor.SportingJourneyPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tiles.chunked(2).forEach { rowTiles ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTiles.forEach { tile ->
                    PhysiologyStatTile(
                        tile = tile,
                        palette = palette,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun PhysiologyStatTile(
    tile: PhysiologyStatTileModel,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    val valueStyle = if (tile.value.length >= PHYS_COMPACT_VALUE_LENGTH) {
        MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")
    } else {
        MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
    }
    Surface(
        modifier = modifier.testTag(tile.tag),
        shape = RoundedCornerShape(PHYS_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = tile.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    hyphens = Hyphens.Auto,
                    lineBreak = LineBreak.Heading
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = PHYS_TILE_LABEL_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = tile.value,
                style = valueStyle,
                fontWeight = FontWeight.Bold,
                color = tile.accentColor,
                maxLines = PHYS_TILE_LABEL_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            if (!tile.subtitle.isNullOrBlank()) {
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        hyphens = Hyphens.Auto,
                        lineBreak = LineBreak.Paragraph
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = PHYS_TILE_LABEL_MAX_LINES,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PhysiologyTrendSection(
    evolution: SportingPhysiologyEvolution,
    availableMetrics: List<PhysiologyTrendMetric>,
    horizon: SportingHorizon,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    var selectedMetric by remember(availableMetrics) { mutableStateOf(availableMetrics.first()) }
    val activeMetric = if (selectedMetric in availableMetrics) selectedMetric else availableMetrics.first()
    val isPowerEf = evolution.aerobicEfficiency?.isPowerBased ?: true
    var selectedPointIndex by remember(activeMetric, horizon, isPowerEf) { mutableStateOf<Int?>(null) }

    val points = resolveSeriesForMetric(evolution, activeMetric)
    if (points.size < PHYS_MIN_POINTS_FOR_TREND) return
    val displayValues = points.map { point ->
        if (activeMetric == PhysiologyTrendMetric.AEROBIC_EFFICIENCY) {
            convertEfForDisplay(point.value, isPowerEf, isImperial)
        } else {
            point.value
        }
    }
    val bounds = remember(displayValues) {
        SportingJourneyTelemetryQueries.computeOutlierResilientBounds(displayValues)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_physiology_trend_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (availableMetrics.size >= 2) {
            PhysiologyMetricSegmentedRow(
                availableMetrics = availableMetrics,
                activeMetric = activeMetric,
                onSelectMetric = { metric ->
                    selectedMetric = metric
                    selectedPointIndex = null
                }
            )
        }
        PhysiologyTrendCanvas(
            points = points,
            displayValues = displayValues,
            bounds = bounds,
            metric = activeMetric,
            isPowerEf = isPowerEf,
            isImperial = isImperial,
            locale = locale,
            lineColor = resolveTrendLineColor(activeMetric, palette),
            palette = palette,
            selectedIndex = selectedPointIndex,
            onSelectIndex = { selectedPointIndex = it }
        )
        PhysiologyTrendReadout(
            points = points,
            selectedIndex = selectedPointIndex,
            metric = activeMetric,
            isPowerEf = isPowerEf,
            isImperial = isImperial,
            locale = locale
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhysiologyMetricSegmentedRow(
    availableMetrics: List<PhysiologyTrendMetric>,
    activeMetric: PhysiologyTrendMetric,
    onSelectMetric: (PhysiologyTrendMetric) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(PHYS_SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_physiology_metric_switcher")
    ) {
        availableMetrics.forEachIndexed { index, metric ->
            SegmentedButton(
                selected = activeMetric == metric,
                onClick = { onSelectMetric(metric) },
                shape = SegmentedButtonDefaults.itemShape(index, availableMetrics.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.testTag("sporting_journey_phys_seg_${metric.name.lowercase(Locale.ROOT)}")
            ) {
                Text(
                    text = stringResource(resolveTrendMetricLabelRes(metric)),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PhysiologyTrendCanvas(
    points: List<PhysiologyTrendPoint>,
    displayValues: List<Double>,
    bounds: PhysiologyYAxisBounds,
    metric: PhysiologyTrendMetric,
    isPowerEf: Boolean,
    isImperial: Boolean,
    locale: Locale,
    lineColor: Color,
    palette: TTColor.SportingJourneyPalette,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val surfaceColor = palette.cardSurface
    val gridColor = palette.cardBorder.copy(alpha = PHYS_GRID_ALPHA)
    val latestPointCountState = rememberUpdatedState(points.size)
    val latestOnSelectState = rememberUpdatedState(onSelectIndex)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(PHYS_CANVAS_HEIGHT_DP.dp)
            .testTag("sporting_journey_physiology_canvas")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val leftPx = PHYS_LEFT_PAD_DP.dp.toPx()
                    val rightPx = PHYS_RIGHT_PAD_DP.dp.toPx()
                    val plotW = (size.width - leftPx - rightPx).coerceAtLeast(1f)
                    handleTrendPointerGesture(
                        leftPx = leftPx,
                        plotW = plotW,
                        pointCountState = latestPointCountState,
                        onSelectState = latestOnSelectState
                    )
                }
            }
    ) {
        val spec = PhysiologyTrendDrawSpec(
            points = points.mapIndexed { idx, p -> p.copy(value = displayValues[idx]) },
            bounds = bounds,
            metric = metric,
            isPowerEf = isPowerEf,
            isImperial = isImperial,
            locale = locale,
            lineColor = lineColor,
            gridColor = gridColor,
            selectedIndex = selectedIndex,
            surfaceColor = surfaceColor,
            textMeasurer = textMeasurer,
            axisLabelStyle = axisLabelStyle
        )
        drawPhysiologyTrendChart(spec)
    }
}

private suspend fun AwaitPointerEventScope.handleTrendPointerGesture(
    leftPx: Float,
    plotW: Float,
    pointCountState: State<Int>,
    onSelectState: State<(Int?) -> Unit>
) {
    val down = awaitFirstDown(requireUnconsumed = false)
    val touchSlop = viewConfiguration.touchSlop
    var lastX = down.position.x
    var lastY = down.position.y
    var isScrubbing = false
    var isVertical = false
    var tracking = true
    while (tracking) {
        val pointer = awaitPointerEvent().changes.firstOrNull { it.pressed }
        if (pointer == null) {
            if (!isVertical && !isScrubbing &&
                ChartGestureDisambiguator.isSubSlop(lastX - down.position.x, lastY - down.position.y, touchSlop)
            ) {
                onSelectState.value(resolveNearestPointIndex(down.position.x, leftPx, plotW, pointCountState.value))
            }
            tracking = false
            continue
        }
        lastX = pointer.position.x
        lastY = pointer.position.y
        val dx = lastX - down.position.x
        val dy = lastY - down.position.y
        if (!isScrubbing && !isVertical) {
            isVertical = ChartGestureDisambiguator.isDominantVertical(dx, dy, touchSlop)
            isScrubbing = !isVertical && ChartGestureDisambiguator.isDominantHorizontal(dx, dy, touchSlop)
        }
        if (isScrubbing) {
            pointer.consume()
            onSelectState.value(resolveNearestPointIndex(lastX, leftPx, plotW, pointCountState.value))
        }
    }
}

private fun DrawScope.drawPhysiologyTrendChart(spec: PhysiologyTrendDrawSpec) {
    val leftPad = PHYS_LEFT_PAD_DP.dp.toPx()
    val rightPad = PHYS_RIGHT_PAD_DP.dp.toPx()
    val topPad = PHYS_TOP_PAD_DP.dp.toPx()
    val bottomPad = PHYS_BOTTOM_PAD_DP.dp.toPx()
    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val baselineY = topPad + plotH
    val safeMin = if (spec.bounds.minValue.isFinite()) spec.bounds.minValue else 0.0
    val safeMax = (if (spec.bounds.maxValue.isFinite()) spec.bounds.maxValue else safeMin + 1.0)
        .coerceAtLeast(safeMin)
    val span = (safeMax - safeMin).coerceAtLeast(PHYS_MIN_AXIS_SPAN)

    drawYAxisGridAndLabels(spec, leftPad, topPad, plotW, plotH, safeMin, span)
    val coords = spec.points.mapIndexed { index, pt ->
        val x = if (spec.points.size <= 1) {
            leftPad + plotW * PHYS_HALF.toFloat()
        } else {
            leftPad + (index.toFloat() / (spec.points.size - 1).toFloat()) * plotW
        }
        val clampedVal = if (pt.value.isFinite()) pt.value.coerceIn(safeMin, safeMax) else safeMin
        val rawNorm = (clampedVal - safeMin) / span
        val normY = if (rawNorm.isFinite()) rawNorm.toFloat().coerceIn(0f, 1f) else 0f
        Offset(x, baselineY - normY * plotH)
    }
    drawTrendAreaAndLine(coords, baselineY, spec.lineColor)
    drawTrendPoints(coords, spec.selectedIndex, spec.lineColor, spec.surfaceColor)
    drawXAxisLabels(spec, coords, baselineY)
}

private fun DrawScope.drawYAxisGridAndLabels(
    spec: PhysiologyTrendDrawSpec,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float,
    minVal: Double,
    span: Double
) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(PHYS_DASH_PX, PHYS_DASH_PX), 0f)
    val tickFractions = listOf(0f, PHYS_HALF.toFloat(), 1f)
    val gapPx = PHYS_LABEL_GAP_DP.dp.toPx()
    for (frac in tickFractions) {
        val y = topPad + (1f - frac) * plotH
        drawLine(
            color = spec.gridColor,
            start = Offset(leftPad, y),
            end = Offset(leftPad + plotW, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = if (frac > 0f) dash else null
        )
        val tickValue = minVal + span * frac.toDouble()
        val label = formatAxisTickValue(tickValue, spec.metric, spec.locale)
        val measured = spec.textMeasurer.measure(label, spec.axisLabelStyle)
        val xPos = (leftPad - gapPx - measured.size.width).coerceAtLeast(0f)
        val maxY = (size.height - measured.size.height).coerceAtLeast(0f)
        val yPos = (y - measured.size.height / 2f).coerceIn(0f, maxY)
        drawText(measured, topLeft = Offset(xPos, yPos))
    }
}

private fun DrawScope.drawTrendAreaAndLine(
    coords: List<Offset>,
    baselineY: Float,
    lineColor: Color
) {
    if (coords.size < PHYS_MIN_POINTS_FOR_TREND) return
    val linePath = Path().apply {
        moveTo(coords.first().x, coords.first().y)
        for (i in 1 until coords.size) {
            lineTo(coords[i].x, coords[i].y)
        }
    }
    val fillPath = Path().apply {
        addPath(linePath)
        lineTo(coords.last().x, baselineY)
        lineTo(coords.first().x, baselineY)
        close()
    }
    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                lineColor.copy(alpha = PHYS_FILL_TOP_ALPHA),
                lineColor.copy(alpha = PHYS_FILL_BOTTOM_ALPHA)
            ),
            startY = coords.minOf { it.y },
            endY = baselineY
        )
    )
    drawPath(
        path = linePath,
        color = lineColor,
        style = Stroke(
            width = PHYS_STROKE_WIDTH_DP.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}

private fun DrawScope.drawTrendPoints(
    coords: List<Offset>,
    selectedIndex: Int?,
    lineColor: Color,
    surfaceColor: Color
) {
    val dotR = PHYS_DOT_RADIUS_DP.dp.toPx()
    val selR = PHYS_SELECTED_DOT_RADIUS_DP.dp.toPx()
    coords.forEachIndexed { idx, center ->
        val isSelected = idx == selectedIndex
        val r = if (isSelected) selR else dotR
        drawCircle(color = surfaceColor, radius = r + 1.5.dp.toPx(), center = center)
        drawCircle(color = lineColor, radius = r, center = center)
    }
}

private fun DrawScope.drawXAxisLabels(
    spec: PhysiologyTrendDrawSpec,
    coords: List<Offset>,
    baselineY: Float
) {
    if (coords.isEmpty()) return
    val step = if (coords.size <= PHYS_MAX_X_LABELS) {
        1
    } else {
        ((coords.size - 1) / (PHYS_MAX_X_LABELS - 1)).coerceAtLeast(1)
    }
    val labelY = baselineY + PHYS_LABEL_GAP_DP.dp.toPx()
    var lastRightEdge = Float.NEGATIVE_INFINITY
    coords.indices.forEach { idx ->
        val isEndpoint = idx == 0 || idx == coords.lastIndex
        if (!isEndpoint && idx % step != 0) return@forEach
        val label = formatBucketLabel(spec.points[idx], spec.locale)
        val measured = spec.textMeasurer.measure(label, spec.axisLabelStyle)
        val idealX = coords[idx].x - measured.size.width / 2f
        val clampedX = idealX.coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
        if (clampedX >= lastRightEdge + 4.dp.toPx()) {
            drawText(measured, topLeft = Offset(clampedX, labelY))
            lastRightEdge = clampedX + measured.size.width
        }
    }
}

@Composable
private fun PhysiologyTrendReadout(
    points: List<PhysiologyTrendPoint>,
    selectedIndex: Int?,
    metric: PhysiologyTrendMetric,
    isPowerEf: Boolean,
    isImperial: Boolean,
    locale: Locale
) {
    val text = if (selectedIndex != null && selectedIndex in points.indices) {
        val point = points[selectedIndex]
        val bucketText = formatBucketLabel(point, locale)
        val formattedVal = when (metric) {
            PhysiologyTrendMetric.AEROBIC_EFFICIENCY ->
                formatLocalizedEfValue(point.value, isPowerEf, isImperial, locale)
            PhysiologyTrendMetric.HRV_RMSSD ->
                if (point.value.isFinite()) {
                    stringResource(R.string.sporting_journey_unit_ms_fmt, String.format(locale, "%.0f", point.value))
                } else {
                    "--"
                }
            PhysiologyTrendMetric.HEART_RATE ->
                if (point.value.isFinite()) {
                    stringResource(R.string.sporting_journey_unit_bpm_fmt, point.value.roundToInt().toString())
                } else {
                    "--"
                }
        }
        stringResource(R.string.sporting_journey_physiology_trend_readout, bucketText, formattedVal, point.sampleCount)
    } else {
        stringResource(R.string.sporting_journey_physiology_trend_tap_hint)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFeatureSettings = "tnum",
            hyphens = Hyphens.Auto,
            lineBreak = LineBreak.Paragraph
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = PHYS_TILE_LABEL_MAX_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("sporting_journey_physiology_trend_readout")
    )
}

private fun resolveNearestPointIndex(
    touchX: Float,
    leftPad: Float,
    plotW: Float,
    count: Int
): Int? = when {
    count <= 0 -> null
    count == 1 -> 0
    else -> {
        val frac = ((touchX - leftPad) / plotW).coerceIn(0f, 1f)
        (frac * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }
}

private fun resolveSeriesForMetric(
    evolution: SportingPhysiologyEvolution,
    metric: PhysiologyTrendMetric
): List<PhysiologyTrendPoint> = when (metric) {
    PhysiologyTrendMetric.AEROBIC_EFFICIENCY -> evolution.aerobicEfficiency?.series.orEmpty()
    PhysiologyTrendMetric.HRV_RMSSD -> evolution.hrvReadiness?.rmssdSeries.orEmpty()
    PhysiologyTrendMetric.HEART_RATE -> evolution.cardioOutput?.hrSeries.orEmpty()
}

private fun resolveTrendMetricLabelRes(metric: PhysiologyTrendMetric): Int = when (metric) {
    PhysiologyTrendMetric.AEROBIC_EFFICIENCY -> R.string.sporting_journey_physiology_trend_ef
    PhysiologyTrendMetric.HRV_RMSSD -> R.string.sporting_journey_physiology_trend_hrv
    PhysiologyTrendMetric.HEART_RATE -> R.string.sporting_journey_physiology_trend_hr
}

private fun resolveTrendLineColor(
    metric: PhysiologyTrendMetric,
    palette: TTColor.SportingJourneyPalette
): Color = when (metric) {
    PhysiologyTrendMetric.AEROBIC_EFFICIENCY -> palette.accent
    PhysiologyTrendMetric.HRV_RMSSD -> palette.explorerAccent
    PhysiologyTrendMetric.HEART_RATE -> palette.biologicalAccent
}

private fun formatBucketLabel(point: PhysiologyTrendPoint, locale: Locale): String = if (point.isMonthly) {
    val month = Month.of(point.bucketKey.coerceIn(1, Month.DECEMBER.value))
    month.getDisplayName(JavaTextStyle.SHORT, locale).trimEnd('.')
} else {
    point.bucketKey.toString()
}

private fun formatAxisTickValue(
    value: Double,
    metric: PhysiologyTrendMetric,
    locale: Locale
): String {
    val safeVal = if (value.isFinite()) value else 0.0
    return when (metric) {
        PhysiologyTrendMetric.AEROBIC_EFFICIENCY -> String.format(locale, "%.2f", safeVal)
        PhysiologyTrendMetric.HRV_RMSSD, PhysiologyTrendMetric.HEART_RATE -> String.format(locale, "%.0f", safeVal)
    }
}

internal fun convertEfForDisplay(efValue: Double, isPowerBased: Boolean, isImperial: Boolean): Double {
    if (!efValue.isFinite()) return 0.0
    val converted = if (!isPowerBased && isImperial) efValue / PHYS_METERS_PER_YARD else efValue
    return if (converted.isFinite()) converted else 0.0
}

@Composable
private fun formatLocalizedEfValue(
    efValue: Double,
    isPowerBased: Boolean,
    isImperial: Boolean,
    locale: Locale
): String {
    val unit = when {
        isPowerBased -> stringResource(R.string.sporting_journey_unit_ef_power)
        isImperial -> stringResource(R.string.sporting_journey_unit_ef_speed_imperial)
        else -> stringResource(R.string.sporting_journey_unit_ef_speed_metric)
    }
    return formatEfValue(efValue, isPowerBased, isImperial, locale, unitOverride = unit)
}

internal fun formatEfValue(
    efValue: Double,
    isPowerBased: Boolean,
    isImperial: Boolean,
    locale: Locale,
    unitOverride: String? = null
): String {
    if (!efValue.isFinite()) return "--"
    val display = convertEfForDisplay(efValue, isPowerBased, isImperial)
    val unit = unitOverride ?: when {
        isPowerBased -> "W/bpm"
        isImperial -> "yd/min/bpm"
        else -> "m/min/bpm"
    }
    return "${String.format(locale, "%.2f", display)} $unit"
}

internal fun formatSignedDecimal(value: Double, decimals: Int, locale: Locale): String {
    if (!value.isFinite()) return "--"
    val sign = if (value > 0.0) "+" else if (value < 0.0) "−" else ""
    return "$sign${String.format(locale, "%.${decimals}f", abs(value))}"
}

internal fun formatAverageSpeed(speedMps: Double, isImperial: Boolean, locale: Locale): String =
    SpeedFormatter().formatMpsWithShortUnits(speedMps, 1, if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC, locale)

internal fun formatRunningPace(speedMps: Double, isImperial: Boolean, locale: Locale = Locale.US): String =
    PaceFormatter().formatMpsWithShortUnits(speedMps, if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC, locale)

internal fun previewPhysiologyEvolutionData(): SportingPhysiologyEvolution = SportingPhysiologyEvolution(
    hrvReadiness = HrvReadinessEvolution(
        sampleCount = PREVIEW_HRV_SAMPLES,
        avgRmssdMs = PREVIEW_HRV_AVG,
        rmssdDeltaMs = PREVIEW_HRV_DELTA,
        avgRestingHrBpm = PREVIEW_RHR_AVG,
        restingHrDeltaBpm = PREVIEW_RHR_DELTA,
        rmssdSeries = PREVIEW_HRV_SERIES
    ),
    aerobicEfficiency = AerobicEfficiencyEvolution(
        isPowerBased = true,
        sampleCount = PREVIEW_EF_SAMPLES,
        avgEf = PREVIEW_EF_AVG,
        efDelta = PREVIEW_EF_DELTA,
        avgDecouplingPct = PREVIEW_EF_DECOUPLING,
        series = PREVIEW_EF_SERIES
    ),
    cardioOutput = CardioOutputSummary(
        hrTrackedCount = PREVIEW_HR_COUNT,
        avgHrBpm = PREVIEW_HR_AVG,
        peakHrBpm = PREVIEW_HR_PEAK,
        powerTrackedCount = PREVIEW_PWR_COUNT,
        avgPowerWatts = PREVIEW_PWR_AVG,
        peakPowerWatts = PREVIEW_PWR_PEAK,
        speedTrackedCount = PREVIEW_SPD_COUNT,
        avgSpeedMps = PREVIEW_SPD_MPS,
        hrSeries = PREVIEW_HR_SERIES
    )
)

@Preview(name = "Physiology Evolution Light", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyPhysiologyCardLightPreview() = ATrainingTrackerTheme(darkTheme = false, amoled = false) {
    SportingJourneyPhysiologyCard(
        evolution = previewPhysiologyEvolutionData(),
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.ALL,
        isImperial = false,
        modifier = Modifier.padding(16.dp)
    )
}

@Preview(name = "Physiology Evolution Dark", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyPhysiologyCardDarkPreview() = ATrainingTrackerTheme(darkTheme = true, amoled = false) {
    SportingJourneyPhysiologyCard(
        evolution = previewPhysiologyEvolutionData(),
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.ALL,
        isImperial = false,
        modifier = Modifier.padding(16.dp)
    )
}

@Preview(name = "Physiology Evolution AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyPhysiologyCardAmoledPreview() = ATrainingTrackerTheme(darkTheme = true, amoled = true) {
    SportingJourneyPhysiologyCard(
        evolution = previewPhysiologyEvolutionData(),
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.RUNNING,
        isImperial = true,
        modifier = Modifier.padding(16.dp)
    )
}
