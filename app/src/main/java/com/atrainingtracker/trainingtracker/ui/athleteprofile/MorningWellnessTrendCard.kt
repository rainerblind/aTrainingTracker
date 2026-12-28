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

@file:Suppress("MagicNumber")

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.hrv.HrvContextTagBadgesRow
import com.atrainingtracker.trainingtracker.ui.hrv.SleepScheduleMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DARK_SURFACE_LUMINANCE = 0.5

/**
 * Ambient callbacks for the Wellness tab passed into [AthleteProfileContent] without altering its
 * legacy composable signature (`REQ-HRV-056.1`).
 */
internal data class WellnessTabCallbacks(
    val onSelectTimeRange: (WellnessTimeRange) -> Unit = {},
    val onNavigateToMorningWellness: (() -> Unit)? = null
)

internal val LocalWellnessTabCallbacks = androidx.compose.runtime.staticCompositionLocalOf {
    WellnessTabCallbacks()
}

/**
 * Dedicated **Wellness** tab page hosted inside [AthleteProfileContent] (`REQ-HRV-056.1`, Rule 41).
 */
@Composable
fun MorningWellnessTabContent(
    series: MorningWellnessTrendSeries,
    hasAnyWellnessEntries: Boolean,
    selectedTimeRange: WellnessTimeRange,
    onSelectTimeRange: (WellnessTimeRange) -> Unit,
    onNavigateToMorningWellness: (() -> Unit)?,
    navBarBottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("wellness_tab_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (onNavigateToMorningWellness != null) {
            item {
                Button(
                    onClick = onNavigateToMorningWellness,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wellness_log_morning_cta"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.wellness_log_morning_cta),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item {
            when {
                !series.visibility.hasAnyEnabled -> WellnessEmptyStateCard(
                    title = stringResource(R.string.wellness_trend_title),
                    description = stringResource(R.string.morning_hrv_wellness_empty_hint),
                    modifier = Modifier.testTag("wellness_settings_disabled_card")
                )
                !hasAnyWellnessEntries -> WellnessEmptyStateCard(
                    title = stringResource(R.string.wellness_empty_onboarding_title),
                    description = stringResource(R.string.wellness_empty_onboarding_desc),
                    modifier = Modifier.testTag("wellness_empty_onboarding_card")
                )
                else -> MorningWellnessTrendCard(
                    series = series,
                    selectedTimeRange = selectedTimeRange,
                    onSelectTimeRange = onSelectTimeRange
                )
            }
        }
    }
}

/**
 * Portrait-first Morning Wellness trend card containing the dedicated `7d / 14d / 28d`
 * [SingleChoiceSegmentedButtonRow], interactive selected-day readout header, aligned 3-lane
 * [MorningWellnessTrendCanvas], and settings-filtered legend (`REQ-HRV-056.2`–`.5`).
 */
@Composable
fun MorningWellnessTrendCard(
    series: MorningWellnessTrendSeries,
    selectedTimeRange: WellnessTimeRange,
    onSelectTimeRange: (WellnessTimeRange) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedDayIndex by remember(series.timeRange, series.days) {
        mutableStateOf(series.defaultSelectedIndex)
    }
    val effectiveSelectedIndex = selectedDayIndex?.takeIf { it in series.days.indices }
        ?: series.defaultSelectedIndex
    val selectedDay = effectiveSelectedIndex?.let { series.days.getOrNull(it) }
    val isDarkTheme = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_SURFACE_LUMINANCE
    val palette = TTColor.resolveWellnessPalette(isDarkTheme)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("wellness_trend_card"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            WellnessTrendCardHeader()
            WellnessTimeRangeSelector(
                selectedRange = selectedTimeRange,
                onSelectRange = onSelectTimeRange
            )
            if (series.loggedDayCount == 0) {
                WellnessWindowEmptyHint()
            } else {
                MorningWellnessDayReadoutHeader(
                    day = selectedDay,
                    visibility = series.visibility,
                    palette = palette
                )
                MorningWellnessTrendCanvas(
                    series = series,
                    selectedDayIndex = effectiveSelectedIndex,
                    onSelectDayIndex = { idx -> selectedDayIndex = idx }
                )
                WellnessTrendLegendRow(
                    visibility = series.visibility,
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun WellnessTrendCardHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.wellness_trend_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.wellness_trend_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WellnessTimeRangeSelector(
    selectedRange: WellnessTimeRange,
    onSelectRange: (WellnessTimeRange) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        Triple(WellnessTimeRange.DAYS_7, R.string.wellness_range_7d, "wellness_range_7d"),
        Triple(WellnessTimeRange.DAYS_14, R.string.wellness_range_14d, "wellness_range_14d"),
        Triple(WellnessTimeRange.WEEKS_4, R.string.wellness_range_28d, "wellness_range_28d")
    )
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .testTag("wellness_range_selector")
    ) {
        options.forEachIndexed { index, (range, labelRes, tag) ->
            val isSelected = selectedRange == range
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelectRange(range) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.testTag(tag)
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MorningWellnessDayReadoutHeader(
    day: MorningWellnessDayPoint?,
    visibility: MorningWellnessVisibilityConfig,
    palette: TTColor.WellnessChartPalette
) {
    val locale = LocalConfiguration.current.safePrimaryLocale()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wellness_day_readout_header"),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (day == null) {
                Text(
                    text = stringResource(R.string.wellness_readout_scrub_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                DayReadoutTopLine(day = day, visibility = visibility, locale = locale)
                if (day.hasData) {
                    DayReadoutScoresFlow(day = day, visibility = visibility, palette = palette)
                    if (visibility.showContextTags && !day.rawContextTags.isNullOrBlank()) {
                        HrvContextTagBadgesRow(
                            contextTags = day.rawContextTags,
                            modifier = Modifier.testTag("wellness_readout_context_tags")
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.wellness_readout_no_entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("wellness_readout_no_entry")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayReadoutTopLine(
    day: MorningWellnessDayPoint,
    visibility: MorningWellnessVisibilityConfig,
    locale: Locale
) {
    val dateFormatter = remember(locale) { DateTimeFormatter.ofPattern("EEE, d MMM", locale) }
    val formattedDate = remember(day.dateIso, dateFormatter) {
        runCatching { LocalDate.parse(day.dateIso).format(dateFormatter) }.getOrDefault(day.dateIso)
    }
    val sleepText = formatReadoutSleepSummary(day, visibility, locale)

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = formattedDate,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("wellness_readout_date")
        )
        if (sleepText != null) {
            Text(
                text = sleepText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("wellness_readout_sleep")
            )
        }
    }
}

@Composable
private fun formatReadoutSleepSummary(
    day: MorningWellnessDayPoint,
    visibility: MorningWellnessVisibilityConfig,
    locale: Locale
): String? {
    val durationMin = if (visibility.showSleepDurationAndQuality) day.sleepDurationMin else null
    return durationMin?.let { minutes ->
        val durationText = SleepScheduleMath.formatDuration(minutes, locale)
        val bed = day.sleepBedtimeMin
        val wake = day.sleepWakeMin
        if (bed != null && wake != null) {
            stringResource(
                R.string.morning_hrv_sleep_summary_with_range,
                durationText,
                SleepScheduleMath.formatTimeHHMM(bed, locale),
                SleepScheduleMath.formatTimeHHMM(wake, locale)
            )
        } else {
            stringResource(R.string.morning_hrv_sleep_summary_duration_only, durationText)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayReadoutScoresFlow(
    day: MorningWellnessDayPoint,
    visibility: MorningWellnessVisibilityConfig,
    palette: TTColor.WellnessChartPalette
) {
    val chips = buildList {
        if (visibility.showSleepDurationAndQuality && day.sleepQuality1To5 != null) {
            add(
                Triple(
                    palette.sleepQuality,
                    stringResource(R.string.wellness_legend_sleep_quality),
                    day.sleepQuality1To5
                )
            )
        }
        if (visibility.showMorningEnergy && day.morningEnergy1To5 != null) {
            add(
                Triple(
                    palette.morningFeeling,
                    stringResource(R.string.wellness_legend_morning_feeling),
                    day.morningEnergy1To5
                )
            )
        }
        if (visibility.showMuscleSoreness && day.muscleFeel1To5 != null) {
            add(
                Triple(
                    palette.muscleSoreness,
                    stringResource(R.string.wellness_legend_muscle_soreness),
                    day.muscleFeel1To5
                )
            )
        }
    }
    if (chips.isEmpty()) return

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wellness_readout_scores")
    ) {
        for ((dotColor, label, score) in chips) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
                Text(
                    text = stringResource(R.string.wellness_readout_score_fmt, label, score),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WellnessTrendLegendRow(
    visibility: MorningWellnessVisibilityConfig,
    palette: TTColor.WellnessChartPalette
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wellness_legend_row")
    ) {
        if (visibility.showSleepDurationAndQuality) {
            WellnessLegendItem(
                color = palette.sleepBar,
                label = stringResource(R.string.wellness_legend_sleep_duration),
                isBar = true
            )
            WellnessLegendItem(
                color = palette.sleepTargetLine,
                label = stringResource(R.string.wellness_legend_sleep_target),
                isBar = false
            )
            WellnessLegendItem(
                color = palette.sleepQuality,
                label = stringResource(R.string.wellness_legend_sleep_quality),
                isBar = false
            )
        }
        if (visibility.showMorningEnergy) {
            WellnessLegendItem(
                color = palette.morningFeeling,
                label = stringResource(R.string.wellness_legend_morning_feeling),
                isBar = false
            )
        }
        if (visibility.showMuscleSoreness) {
            WellnessLegendItem(
                color = palette.muscleSoreness,
                label = stringResource(R.string.wellness_legend_muscle_soreness),
                isBar = false
            )
        }
        if (visibility.showContextTags) {
            WellnessContextTagLegendItems(palette = palette)
        }
    }
}

@Composable
private fun WellnessContextTagLegendItems(palette: TTColor.WellnessChartPalette) {
    WellnessAlcoholScaleLegendItem(palette = palette)
    WellnessLegendItem(
        color = palette.tagSick,
        label = stringResource(R.string.morning_hrv_tag_sick),
        isBar = false
    )
    WellnessLegendItem(
        color = palette.tagInjured,
        label = stringResource(R.string.morning_hrv_tag_injured),
        isBar = false
    )
    WellnessLegendItem(
        color = palette.tagTravel,
        label = stringResource(R.string.morning_hrv_tag_travel),
        isBar = false
    )
    WellnessLegendItem(
        color = palette.tagRest,
        label = stringResource(R.string.morning_hrv_tag_rest),
        isBar = false
    )
}

@Composable
private fun WellnessLegendItem(color: Color, label: String, isBar: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val swatchModifier = if (isBar) {
            Modifier
                .width(8.dp)
                .height(10.dp)
                .background(color, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
        } else {
            Modifier
                .size(8.dp)
                .background(color, CircleShape)
        }
        Box(modifier = swatchModifier)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun WellnessAlcoholScaleLegendItem(palette: TTColor.WellnessChartPalette) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.size(7.dp).background(palette.alcoholMild, RoundedCornerShape(2.dp)))
            Box(Modifier.size(7.dp).background(palette.alcoholModerate, RoundedCornerShape(2.dp)))
            Box(Modifier.size(7.dp).background(palette.alcoholHigh, RoundedCornerShape(2.dp)))
        }
        Text(
            text = stringResource(R.string.wellness_legend_alcohol_scale),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun WellnessWindowEmptyHint() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp, horizontal = 8.dp)
            .testTag("wellness_empty_window_hint"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.wellness_empty_window_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.wellness_empty_window_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WellnessEmptyStateCard(
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun sampleWellnessEntries(endDate: LocalDate): List<HrvReadinessEntry> = listOf(
    sampleEntry(1L, endDate.minusDays(5), 470, (22 * 60 + 50) to (6 * 60 + 40), Triple(4, 5, 2), "Rest"),
    sampleEntry(2L, endDate.minusDays(4), 385, (23 * 60 + 55) to (6 * 60 + 20), Triple(2, 3, 4), "Alcohol:3,Travel"),
    sampleEntry(3L, endDate.minusDays(2), 440, null, Triple(4, 4, 3), "Alcohol:1,Injured:s=2;d=knee"),
    sampleEntry(4L, endDate, 495, (22 * 60 + 30) to (6 * 60 + 45), Triple(5, 4, 1), "Alcohol:4+,Sick")
)

private fun sampleEntry(
    id: Long,
    date: LocalDate,
    sleepMin: Int,
    bedWake: Pair<Int, Int>?,
    scores: Triple<Int, Int, Int>,
    tags: String
) = HrvReadinessEntry(
    id = id,
    timestampMs = 1_764_000_000_000L + id * 86_400_000L,
    dateIso = date.toString(),
    timezoneId = "UTC",
    posture = HrvPosture.SUPINE,
    isPrimaryForDay = true,
    sleepDurationMin = sleepMin,
    sleepBedtimeMin = bedWake?.first,
    sleepWakeMin = bedWake?.second,
    sleepQuality1To5 = scores.first,
    morningEnergy1To5 = scores.second,
    muscleSoreness1To5 = scores.third,
    contextTags = tags
)

@Preview(name = "Wellness Card 14d - Light", showBackground = true, widthDp = 360)
@Composable
private fun MorningWellnessTrendCardLightPreview() {
    val endDate = LocalDate.of(2026, 12, 1)
    val visibility = MorningWellnessVisibilityConfig(
        showSleepDurationAndQuality = true,
        showMorningEnergy = true,
        showMuscleSoreness = true,
        showContextTags = true
    )
    val series = MorningWellnessTrendProjector.buildSeries(
        entries = sampleWellnessEntries(endDate),
        timeRange = WellnessTimeRange.DAYS_14,
        visibility = visibility,
        endDate = endDate
    )
    ATrainingTrackerTheme(darkTheme = false) {
        MorningWellnessTrendCard(series = series, selectedTimeRange = WellnessTimeRange.DAYS_14, onSelectTimeRange = {})
    }
}

@Preview(name = "Wellness Card 28d - Dark", showBackground = true, widthDp = 360)
@Composable
private fun MorningWellnessTrendCardDarkPreview() {
    val endDate = LocalDate.of(2026, 12, 1)
    val visibility = MorningWellnessVisibilityConfig(
        showSleepDurationAndQuality = true,
        showMorningEnergy = true,
        showMuscleSoreness = true,
        showContextTags = true
    )
    val series = MorningWellnessTrendProjector.buildSeries(
        entries = sampleWellnessEntries(endDate),
        timeRange = WellnessTimeRange.WEEKS_4,
        visibility = visibility,
        endDate = endDate
    )
    ATrainingTrackerTheme(darkTheme = true) {
        MorningWellnessTrendCard(series = series, selectedTimeRange = WellnessTimeRange.WEEKS_4, onSelectTimeRange = {})
    }
}

@Preview(name = "Wellness Tab Empty - AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun MorningWellnessTabEmptyAmoledPreview() {
    val series = MorningWellnessTrendProjector.buildSeries(
        entries = emptyList(),
        timeRange = WellnessTimeRange.DAYS_7,
        visibility = MorningWellnessVisibilityConfig(),
        endDate = LocalDate.of(2026, 12, 1)
    )
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        MorningWellnessTabContent(
            series = series,
            hasAnyWellnessEntries = false,
            selectedTimeRange = WellnessTimeRange.DAYS_7,
            onSelectTimeRange = {},
            onNavigateToMorningWellness = {},
            navBarBottomPadding = 0.dp
        )
    }
}
