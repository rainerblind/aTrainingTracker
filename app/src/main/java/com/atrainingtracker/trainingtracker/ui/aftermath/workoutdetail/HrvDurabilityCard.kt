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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

private const val DEFAULT_FRESH_START_MIN = 15
private const val DEFAULT_FRESH_END_MIN = 45
private const val DEFAULT_LATE_START_MIN = 60

/**
 * Formats a non-power reference speed ([speedMps]) as unit-aware running pace (`min/km` Metric or
 * `min/mile` Imperial) via [PaceFormatter], guarding against non-positive or non-finite values.
 */
internal fun formatRunningPaceReference(
    speedMps: Double,
    paceFormatter: PaceFormatter = PaceFormatter()
): String {
    if (!speedMps.isFinite() || speedMps <= 0.0) return "--"
    return paceFormatter.format_with_units(1.0 / speedMps)
}

/**
 * Workout Details card displaying autonomic durability metrics: dynamic regime window headers,
 * decoupling classification badge, fresh vs. late DFA alpha 1, durability drift percentage (Δα1%),
 * unit-aware matched reference intensity (Pace or Power), and 15-minute slice trajectory
 * pursuant to REQ-PER-038, ATT-4970, and ATT-10309.
 */
@Composable
fun HrvDurabilityCard(
    points: List<PathPoint>,
    freshBaseline: Double? = null,
    lateMean: Double? = null,
    durabilityDriftPct: Double? = null,
    modifier: Modifier = Modifier,
    precomputedResult: HrvDurabilityResult? = null
) {
    val calculatedResult = rememberDurabilityResult(points, precomputedResult)
    val effectiveFreshBaseline = freshBaseline ?: calculatedResult?.freshBaselineMean
    val effectiveLateMean = lateMean ?: calculatedResult?.lateMean
    val effectiveDriftPct = durabilityDriftPct ?: calculatedResult?.durabilityDriftPct

    // Graceful omission if no durability metrics exist (REQ-PER-038.6)
    if (effectiveFreshBaseline == null && effectiveLateMean == null && effectiveDriftPct == null) {
        return
    }

    HrvDurabilityCardBody(
        calculatedResult = calculatedResult,
        freshBaseline = effectiveFreshBaseline,
        lateMean = effectiveLateMean,
        driftPct = effectiveDriftPct,
        modifier = modifier
    )
}

@Composable
private fun rememberDurabilityResult(
    points: List<PathPoint>,
    precomputedResult: HrvDurabilityResult?
): HrvDurabilityResult? = precomputedResult ?: remember(points) {
    if (points.isNotEmpty() && points.any { it.hrvDfaA1 != null }) {
        HrvDurabilityCalculator.calculateDurability(points)
    } else {
        null
    }
}

private data class DurabilityWindowCopy(
    val freshHeader: String,
    val lateHeader: String,
    val descriptionText: String
)

@Composable
private fun rememberDurabilityWindowCopy(calculatedResult: HrvDurabilityResult?): DurabilityWindowCopy {
    val freshStartMin = calculatedResult?.freshWindowStartMin ?: DEFAULT_FRESH_START_MIN
    val freshEndMin = calculatedResult?.freshWindowEndMin ?: DEFAULT_FRESH_END_MIN
    val lateStartMin = calculatedResult?.lateWindowStartMin ?: DEFAULT_LATE_START_MIN
    val lateEndMin = calculatedResult?.lateWindowEndMin

    val freshHeader = stringResource(R.string.hrv_durability_fresh_window_fmt, freshStartMin, freshEndMin)
    val lateHeader = if (lateEndMin != null) {
        stringResource(R.string.hrv_durability_late_window_range_fmt, lateStartMin, lateEndMin)
    } else {
        stringResource(R.string.hrv_durability_late_window_gt_fmt, lateStartMin)
    }
    val descriptionText = if (lateEndMin != null) {
        stringResource(
            R.string.hrv_durability_description_range_fmt,
            freshStartMin,
            freshEndMin,
            lateStartMin,
            lateEndMin
        )
    } else {
        stringResource(R.string.hrv_durability_description)
    }
    return DurabilityWindowCopy(freshHeader, lateHeader, descriptionText)
}

@Composable
private fun HrvDurabilityCardBody(
    calculatedResult: HrvDurabilityResult?,
    freshBaseline: Double?,
    lateMean: Double?,
    driftPct: Double?,
    modifier: Modifier = Modifier
) {
    val paceFormatter = remember { PaceFormatter() }
    val copy = rememberDurabilityWindowCopy(calculatedResult)
    val driftClass = driftPct?.takeIf { it.isFinite() }?.let { HrvDurabilityCalculator.classifyDrift(it) }

    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.testTag("hrv_durability_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            HrvDurabilityCardHeader(driftClass = driftClass)
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            HrvDurabilityMetricsRow(
                freshHeader = copy.freshHeader,
                lateHeader = copy.lateHeader,
                freshBaseline = freshBaseline,
                lateMean = lateMean,
                driftPct = driftPct,
                driftClass = driftClass
            )

            calculatedResult?.referenceIntensity?.let { refInt ->
                Spacer(modifier = Modifier.height(10.dp))
                HrvDurabilityMatchedIntensityChip(
                    isPowerBased = calculatedResult.isPowerBased,
                    referenceIntensity = refInt,
                    paceFormatter = paceFormatter
                )
            }

            val activeSlices = calculatedResult?.slices?.filter { it.meanNormalizedAlpha1 != null }.orEmpty()
            if (activeSlices.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HrvDurabilitySliceTrajectorySection(activeSlices = activeSlices)
            }

            Spacer(modifier = Modifier.height(10.dp))
            HrvDurabilityDescriptionNote(descriptionText = copy.descriptionText)
        }
    }
}

@Composable
private fun HrvDurabilityCardHeader(driftClass: HrvDurabilityDriftClass?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.TrendingDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 8.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.hrv_durability_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.hrv_durability_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (driftClass != null) {
        Spacer(modifier = Modifier.height(8.dp))
        val (badgeLabelRes, containerColor, contentColor) = resolveDriftBadgeStyle(driftClass)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = containerColor,
            modifier = Modifier.testTag("hrv_durability_drift_badge")
        ) {
            Text(
                text = stringResource(badgeLabelRes),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

private const val DARK_LUMINANCE_THRESHOLD = 0.5f

@Composable
private fun resolveDriftBadgeStyle(driftClass: HrvDurabilityDriftClass): Triple<Int, Color, Color> {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
    return when (driftClass) {
        HrvDurabilityDriftClass.STABLE -> Triple(
            R.string.hrv_durability_badge_stable,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        HrvDurabilityDriftClass.MODERATE_DRIFT -> Triple(
            R.string.hrv_durability_badge_moderate,
            if (isDark) DarkWarningContainer else LightWarningContainer,
            if (isDark) DarkOnWarningContainer else LightOnWarningContainer
        )
        HrvDurabilityDriftClass.HIGH_DRIFT -> Triple(
            R.string.hrv_durability_badge_high,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

@Composable
private fun HrvDurabilityMetricsRow(
    freshHeader: String,
    lateHeader: String,
    freshBaseline: Double?,
    lateMean: Double?,
    driftPct: Double?,
    driftClass: HrvDurabilityDriftClass?
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
    val driftValueColor = when (driftClass) {
        HrvDurabilityDriftClass.HIGH_DRIFT -> MaterialTheme.colorScheme.error
        HrvDurabilityDriftClass.MODERATE_DRIFT -> if (isDark) DarkWarning else LightWarning
        HrvDurabilityDriftClass.STABLE -> MaterialTheme.colorScheme.primary
        null -> MaterialTheme.colorScheme.onSurface
    }
    val freshText = freshBaseline?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
    val lateText = lateMean?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
    val driftText = driftPct?.takeIf { it.isFinite() }?.let {
        stringResource(R.string.hrv_durability_drift_fmt, it)
    } ?: "--"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HrvDurabilityMetricColumn(
            label = freshHeader,
            value = freshText,
            valueColor = MaterialTheme.colorScheme.onSurface,
            alignment = Alignment.Start,
            textAlign = TextAlign.Start,
            modifier = Modifier
                .weight(1f)
                .testTag("hrv_durability_fresh_baseline")
        )
        HrvDurabilityMetricColumn(
            label = lateHeader,
            value = lateText,
            valueColor = MaterialTheme.colorScheme.onSurface,
            alignment = Alignment.CenterHorizontally,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .testTag("hrv_durability_late_mean")
        )
        HrvDurabilityMetricColumn(
            label = stringResource(R.string.hrv_durability_drift_short),
            value = driftText,
            valueColor = driftValueColor,
            alignment = Alignment.End,
            textAlign = TextAlign.End,
            modifier = Modifier
                .weight(1f)
                .testTag("hrv_durability_drift")
        )
    }
}

@Composable
private fun HrvDurabilityMetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    alignment: Alignment.Horizontal,
    textAlign: TextAlign,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = alignment,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@Composable
private fun HrvDurabilityMatchedIntensityChip(
    isPowerBased: Boolean,
    referenceIntensity: Double,
    paceFormatter: PaceFormatter
) {
    val label = if (isPowerBased) {
        stringResource(R.string.hrv_durability_matched_intensity, referenceIntensity.toInt())
    } else {
        stringResource(
            R.string.hrv_durability_matched_pace,
            formatRunningPaceReference(referenceIntensity, paceFormatter)
        )
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_durability_matched_intensity")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HrvDurabilitySliceTrajectorySection(activeSlices: List<HrvDurabilitySlice>) {
    Text(
        text = stringResource(R.string.hrv_durability_trajectory_title),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("hrv_durability_trajectory"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (slice in activeSlices) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.hrv_durability_slice_label, slice.startMinute, slice.endMinute),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = slice.meanNormalizedAlpha1?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun HrvDurabilityDescriptionNote(descriptionText: String) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .padding(end = 6.dp, top = 2.dp)
                .size(14.dp)
        )
        Text(
            text = descriptionText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
    }
}

@Suppress("MagicNumber")
private fun samplePreviewRunPoints(): List<PathPoint> {
    val origin = LatLng(48.0, 11.0)
    return (0..3660 step 5).map { t ->
        val a1 = when {
            t < 900 -> 0.88
            t <= 1500 -> 0.82
            t <= 2760 -> 0.76
            else -> 0.70
        }
        PathPoint(
            distance = t * 3.33,
            latLng = origin,
            altitude = 500.0,
            timeSec = t.toLong(),
            hr = 148,
            power = null,
            speedMps = 3.333,
            hrvDfaA1 = a1,
            hrvArtifactRate = 0.8
        )
    }
}

@Preview(showBackground = true, name = "HrvDurabilityCard - Light (61m Run)")
@Composable
private fun HrvDurabilityCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            HrvDurabilityCard(points = samplePreviewRunPoints())
        }
    }
}

@Preview(showBackground = true, name = "HrvDurabilityCard - Dark (61m Run)")
@Composable
private fun HrvDurabilityCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            HrvDurabilityCard(points = samplePreviewRunPoints())
        }
    }
}

@Preview(showBackground = true, name = "HrvDurabilityCard - AMOLED (61m Run)")
@Composable
private fun HrvDurabilityCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            HrvDurabilityCard(points = samplePreviewRunPoints())
        }
    }
}
