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

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.ui.components.drawMmpDensityHeatmap
import com.atrainingtracker.trainingtracker.ui.components.drawMmpMedianCurve
import com.atrainingtracker.trainingtracker.ui.components.drawMmpScrubOverlay
import com.atrainingtracker.trainingtracker.ui.components.rememberMmpDensityHeatmapBitmap
import com.atrainingtracker.trainingtracker.ui.components.rememberMmpHeatmapDrawCache
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import kotlin.math.roundToInt

/**
 * Semantic test tags for [WorkoutMmpCurveCard] (`TST-REV-023`, `TST-REV-024`).
 */
object WorkoutMmpCurveTestTags {
    const val CARD = "workout_mmp_curve_card"
    const val CHART_CANVAS = "workout_mmp_curve_canvas"
    const val DENSITY_TOGGLE = "workout_mmp_density_toggle"
    const val SCRUB_READOUT = "workout_mmp_scrub_readout"
    const val SCRUB_DISMISS = "workout_mmp_scrub_dismiss"
    const val LEGEND_MEDIAN = "workout_mmp_legend_median"
    const val LEGEND_DENSITY = "workout_mmp_legend_density"
    const val REF_SEGMENT_ALL_TIME = "workout_mmp_ref_all_time"
    const val REF_SEGMENT_42_DAYS = "workout_mmp_ref_42_days"
    const val REF_SEGMENT_90_DAYS = "workout_mmp_ref_90_days"
    const val REF_SEGMENT_12_MONTHS = "workout_mmp_ref_12_months"
    const val EXCLUDED_BANNER = "workout_mmp_excluded_banner"
    const val EXCLUDE_FROM_PRS_TOGGLE = "workout_mmp_exclude_from_prs_toggle"
    const val BREAKTHROUGH_ROW = "workout_mmp_breakthrough_row"
    const val SUMMARY_TABLE = "workout_mmp_summary_table"
    fun prBadge(label: String): String = "workout_mmp_pr_badge_$label"
    fun tableColumn(label: String): String = "workout_mmp_col_$label"
}

/**
 * Per-Workout Mean-Maximal Power (MMP) Curve Card mounted inside Workout Details
 * (`REQ-REV-023`, `REQ-REV-024`, `ATT-9722`, `ATT-9765`, `ATT-9819`).
 *
 * Strictly hidden when [snapshot] is `null` or contains zero valid power peaks (e.g., running or
 * HR-only workouts). Plots this workout's MMP curve against the athlete's dashed All-Time or
 * 42-Day PR curve (strictly excluding the current workout), overlays a toggleable 2D power-duration
 * density heatmap + P50 median curve beneath the solid MMP max stroke, supports gesture-safe
 * tap/scrub inspection (Duration, Max, Median in W and optional W/kg), celebrates All-Time PR
 * breakthroughs with WCAG-high-contrast Gold badges, and presents a compact 4-column summary table.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutMmpCurveCard(
    snapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double? = null,
    modifier: Modifier = Modifier,
    referenceMode: MmpReferenceMode? = null,
    onReferenceModeChange: ((MmpReferenceMode) -> Unit)? = null,
    showDensityHeatmap: Boolean? = null,
    onShowDensityHeatmapChange: ((Boolean) -> Unit)? = null,
    defaultReferenceMode: MmpReferenceMode? = null,
    onExcludedFromPrsChange: ((Boolean) -> Unit)? = null
) {
    // Rule 82: Keep local override nullable so asynchronously hydrated defaultReferenceMode takes effect
    // without being clobbered by a Frame-0 synthetic default.
    var localReferenceModeOverride by rememberSaveable { mutableStateOf<MmpReferenceMode?>(null) }
    val activeReferenceMode =
        referenceMode ?: localReferenceModeOverride ?: defaultReferenceMode ?: MmpReferenceMode.ALL_TIME
    val setReferenceMode: (MmpReferenceMode) -> Unit = { mode ->
        if (onReferenceModeChange != null) {
            onReferenceModeChange(mode)
        } else {
            localReferenceModeOverride = mode
        }
    }

    var internalShowDensity by rememberSaveable { mutableStateOf(true) }
    val activeShowDensity = showDensityHeatmap ?: internalShowDensity
    val setShowDensity: (Boolean) -> Unit = { enabled ->
        if (onShowDensityHeatmapChange != null) {
            onShowDensityHeatmapChange(enabled)
        } else {
            internalShowDensity = enabled
        }
    }

    val uiModel = remember(snapshot, activeReferenceMode, athleteWeightKg) {
        WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = activeReferenceMode,
            athleteWeightKg = athleteWeightKg
        )
    } ?: return

    var scrubbedDurationSec by remember(snapshot?.workoutId) { mutableStateOf<Double?>(null) }
    val densityActive = uiModel.hasDensityGrid && activeShowDensity
    val scrubReadout = remember(uiModel, scrubbedDurationSec, densityActive) {
        scrubbedDurationSec?.let { dur ->
            WorkoutMmpCurveMath.resolveScrubReadout(
                uiModel = uiModel,
                durationSec = dur,
                includeMedian = densityActive
            )
        }
    }

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val densityPalette = remember(isDarkSurface) { TTColor.resolveMmpDensityRamp(isDarkSurface) }
    val goldBadgeContainer = if (isDarkSurface) {
        DarkWarningContainer
    } else {
        LightWarningContainer.copy(alpha = 0.78f)
    }
    val goldBadgeBorder = if (isDarkSurface) {
        TTColor.Gold.copy(alpha = 0.75f)
    } else {
        LightWarningBorder
    }
    val goldBadgeContent = if (isDarkSurface) {
        TTColor.Gold
    } else {
        LightOnWarningContainer
    }
    val goldAccentText = if (isDarkSurface) {
        DarkOnWarningContainer
    } else {
        LightOnWarningContainer
    }
    val referenceLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WorkoutMmpCurveTestTags.CARD),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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
            // 1. Header Row: Power Icon + Title + Compact Density Toggle Pill (REQ-REV-024.3)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_power),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.workout_mmp_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (uiModel.hasDensityGrid) {
                    MmpDensityTogglePill(
                        enabled = activeShowDensity,
                        isDarkSurface = isDarkSurface,
                        onToggle = { setShowDensity(!activeShowDensity) },
                        modifier = Modifier.testTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE)
                    )
                }
            }

            // 2. Responsive Curve & Density Legend Row (FlowRow prevents clipping across all 9 locales)
            MmpCurveLegendRow(
                referenceMode = uiModel.referenceMode,
                showReferenceLegend = uiModel.hasActiveReference,
                showDensityLegend = densityActive,
                sessionColor = MaterialTheme.colorScheme.primary,
                referenceColor = referenceLineColor,
                medianColor = densityPalette.medianStrokeColor,
                densityRampColors = listOf(
                    densityPalette.lowColor.copy(alpha = 0.45f),
                    densityPalette.midColor.copy(alpha = 0.80f),
                    densityPalette.highColor
                )
            )

            // 2b. Excluded-from-PRs Semantic Status Banner (REQ-DAT-053.3)
            if (uiModel.isExcludedFromPrs) {
                Surface(
                    color = goldBadgeContainer,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, goldBadgeBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(WorkoutMmpCurveTestTags.EXCLUDED_BANNER)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VisibilityOff,
                            contentDescription = null,
                            tint = goldBadgeContent,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.workout_mmp_excluded_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = goldBadgeContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.workout_mmp_excluded_banner_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = goldBadgeContent.copy(alpha = 0.88f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 3. Gold PR Breakthrough Badges (only when this ride beat or tied a prior All-Time PR)
            if (uiModel.breakthroughs.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    uiModel.breakthroughs.forEach { row ->
                        val badgeText = when (row.allTimePrStatus) {
                            MmpPrStatus.NEW_PR -> stringResource(
                                R.string.workout_mmp_pr_badge_delta,
                                row.duration.label,
                                row.allTimeDeltaRoundedWatts ?: 0
                            )
                            MmpPrStatus.TIED_PR -> stringResource(
                                R.string.workout_mmp_pr_badge_tied,
                                row.duration.label
                            )
                            else -> return@forEach
                        }
                        Surface(
                            color = goldBadgeContainer,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, goldBadgeBorder),
                            modifier = Modifier.testTag(WorkoutMmpCurveTestTags.prBadge(row.duration.label))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEvents,
                                    contentDescription = null,
                                    tint = goldBadgeContent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = goldBadgeContent,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 4. Interactive Tap/Scrub Readout Bar (positioned ABOVE Canvas to eliminate finger occlusion, Rule 8.5)
            if (scrubReadout != null) {
                MmpScrubReadoutBar(
                    readout = scrubReadout,
                    maxColor = MaterialTheme.colorScheme.primary,
                    medianColor = densityPalette.medianStrokeColor,
                    onDismiss = { scrubbedDurationSec = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(WorkoutMmpCurveTestTags.SCRUB_READOUT)
                )
            }

            // 5. Log-Scale MMP Curve + 2D Density Heatmap Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(188.dp)
            ) {
                WorkoutMmpCurveCanvas(
                    uiModel = uiModel,
                    showDensityHeatmap = densityActive,
                    isDarkSurface = isDarkSurface,
                    scrubReadout = scrubReadout,
                    onScrubDurationChange = { scrubbedDurationSec = it },
                    referenceLineColor = referenceLineColor,
                    medianLineColor = densityPalette.medianStrokeColor,
                    goldMarkerColor = if (isDarkSurface) TTColor.Gold else LightWarningBorder,
                    goldLabelColor = if (isDarkSurface) TTColor.Gold else LightWarning,
                    goldHaloColor = TTColor.Gold.copy(alpha = if (isDarkSurface) 0.35f else 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(188.dp)
                        .testTag(WorkoutMmpCurveTestTags.CHART_CANVAS)
                )
            }

            // 6. Compact 4-Column Summary Table (5s, 1m, 5m, 20m)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (isDarkSurface) 0.55f else 0.4f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WorkoutMmpCurveTestTags.SUMMARY_TABLE)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        uiModel.rows.forEach { row ->
                            val isPr = row.isAllTimePrBreakthrough
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(WorkoutMmpCurveTestTags.tableColumn(row.duration.label)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = row.duration.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPr) goldAccentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = row.sessionRoundedWatts?.let {
                                        stringResource(R.string.workout_mmp_watts_format, it)
                                    } ?: "—",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (row.sessionRoundedWatts != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                                if (uiModel.hasWeight) {
                                    Text(
                                        text = row.sessionWPerKg?.let {
                                            stringResource(R.string.workout_mmp_w_per_kg_format, it)
                                        } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (uiModel.hasActiveReference) {
                                    Text(
                                        text = row.pctOfActiveRef?.let {
                                            stringResource(R.string.workout_mmp_pct_format, it)
                                        } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isPr || (row.pctOfActiveRef != null && row.pctOfActiveRef >= 100)) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Medium
                                        },
                                        color = when {
                                            isPr -> goldAccentText
                                            row.pctOfActiveRef != null && row.pctOfActiveRef >= 100 -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )

                    val captionText = when {
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ALL_TIME ->
                            stringResource(R.string.workout_mmp_table_pct_all_time_caption)
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ROLLING_42_DAYS ->
                            stringResource(R.string.workout_mmp_table_pct_42_days_caption)
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ROLLING_90_DAYS ->
                            stringResource(R.string.workout_mmp_table_pct_90_days_caption)
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ROLLING_12_MONTHS ->
                            stringResource(R.string.workout_mmp_table_pct_12_months_caption)
                        !uiModel.hasAllTimeReference ->
                            stringResource(R.string.workout_mmp_first_baseline_caption)
                        uiModel.referenceMode == MmpReferenceMode.ROLLING_42_DAYS ->
                            stringResource(R.string.workout_mmp_no_42d_baseline_caption)
                        else ->
                            stringResource(R.string.workout_mmp_no_window_baseline_caption)
                    }
                    Text(
                        text = captionText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 7. Rolling PR Window Reference Selector
            // (Material 3 SingleChoiceSegmentedButtonRow, Design Guidelines §1.1 & §1.4)
            val referenceOptions = listOf(
                Triple(
                    MmpReferenceMode.ROLLING_42_DAYS,
                    R.string.workout_mmp_ref_42_days_short,
                    WorkoutMmpCurveTestTags.REF_SEGMENT_42_DAYS
                ),
                Triple(
                    MmpReferenceMode.ROLLING_90_DAYS,
                    R.string.workout_mmp_ref_90_days_short,
                    WorkoutMmpCurveTestTags.REF_SEGMENT_90_DAYS
                ),
                Triple(
                    MmpReferenceMode.ROLLING_12_MONTHS,
                    R.string.workout_mmp_ref_12_months_short,
                    WorkoutMmpCurveTestTags.REF_SEGMENT_12_MONTHS
                ),
                Triple(
                    MmpReferenceMode.ALL_TIME,
                    R.string.workout_mmp_ref_all_time_short,
                    WorkoutMmpCurveTestTags.REF_SEGMENT_ALL_TIME
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                ) {
                    referenceOptions.forEachIndexed { index, (mode, labelRes, tag) ->
                        val isSelected = uiModel.referenceMode == mode
                        SegmentedButton(
                            selected = isSelected,
                            onClick = { setReferenceMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = referenceOptions.size),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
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

            // 8. Non-Destructive Per-Workout "Exclude from PRs" Toggle (REQ-DAT-053.3)
            if (onExcludedFromPrsChange != null) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = uiModel.isExcludedFromPrs,
                            role = Role.Switch,
                            onValueChange = onExcludedFromPrsChange
                        )
                        .padding(vertical = 2.dp)
                        .testTag(WorkoutMmpCurveTestTags.EXCLUDE_FROM_PRS_TOGGLE),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = if (uiModel.isExcludedFromPrs) {
                            goldAccentText
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.workout_mmp_exclude_from_prs_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.workout_mmp_exclude_from_prs_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = uiModel.isExcludedFromPrs,
                        onCheckedChange = null
                    )
                }
            }
        }
    }
}

@Composable
private fun MmpDensityTogglePill(
    enabled: Boolean,
    isDarkSurface: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when {
        enabled && isDarkSurface -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
        enabled -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
    }
    val contentColor = when {
        enabled && isDarkSurface -> MaterialTheme.colorScheme.primary
        enabled -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (enabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.60f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .semantics { selected = enabled }
            .clickable(role = Role.Switch, onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.workout_mmp_density_toggle),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MmpScrubReadoutBar(
    readout: WorkoutMmpScrubReadout,
    maxColor: Color,
    medianColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = readout.durationLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )

                val maxLabel = buildString {
                    append(stringResource(R.string.workout_mmp_scrub_max, readout.maxRoundedWatts))
                    readout.maxWPerKg?.let { wkg ->
                        append(" (")
                        append(stringResource(R.string.workout_mmp_w_per_kg_format, wkg))
                        append(")")
                    }
                }
                Text(
                    text = maxLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = maxColor,
                    maxLines = 1,
                    softWrap = false
                )

                readout.medianRoundedWatts?.let { medWatts ->
                    val medLabel = buildString {
                        append(stringResource(R.string.workout_mmp_scrub_median, medWatts))
                        readout.medianWPerKg?.let { wkg ->
                            append(" (")
                            append(stringResource(R.string.workout_mmp_w_per_kg_format, wkg))
                            append(")")
                        }
                    }
                    Text(
                        text = medLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = medianColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(WorkoutMmpCurveTestTags.SCRUB_DISMISS)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.workout_mmp_scrub_dismiss_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MmpCurveLegendRow(
    referenceMode: MmpReferenceMode,
    showReferenceLegend: Boolean,
    showDensityLegend: Boolean,
    sessionColor: Color,
    referenceColor: Color,
    medianColor: Color,
    densityRampColors: List<Color>
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(modifier = Modifier.size(width = 16.dp, height = 6.dp)) {
                val y = size.height / 2f
                drawLine(
                    color = sessionColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            Text(
                text = stringResource(R.string.workout_mmp_legend_session),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showDensityLegend) {
            Row(
                modifier = Modifier.testTag(WorkoutMmpCurveTestTags.LEGEND_MEDIAN),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(modifier = Modifier.size(width = 16.dp, height = 6.dp)) {
                    val y = size.height / 2f
                    drawLine(
                        color = medianColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                    )
                }
                Text(
                    text = stringResource(R.string.workout_mmp_legend_median),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.testTag(WorkoutMmpCurveTestTags.LEGEND_DENSITY),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 7.dp)
                        .background(
                            brush = Brush.horizontalGradient(colors = densityRampColors),
                            shape = RoundedCornerShape(3.dp)
                        )
                )
                Text(
                    text = stringResource(R.string.workout_mmp_density_toggle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showReferenceLegend) {
            val refLabel = when (referenceMode) {
                MmpReferenceMode.ALL_TIME -> stringResource(R.string.workout_mmp_ref_all_time)
                MmpReferenceMode.ROLLING_42_DAYS -> stringResource(R.string.workout_mmp_ref_42_days)
                MmpReferenceMode.ROLLING_90_DAYS -> stringResource(R.string.workout_mmp_ref_90_days)
                MmpReferenceMode.ROLLING_12_MONTHS -> stringResource(R.string.workout_mmp_ref_12_months)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(modifier = Modifier.size(width = 18.dp, height = 6.dp)) {
                    val y = size.height / 2f
                    drawLine(
                        color = referenceColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    )
                }
                Text(
                    text = refLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkoutMmpCurveCanvas(
    uiModel: WorkoutMmpCurveUiModel,
    showDensityHeatmap: Boolean,
    isDarkSurface: Boolean,
    scrubReadout: WorkoutMmpScrubReadout?,
    onScrubDurationChange: (Double?) -> Unit,
    referenceLineColor: Color,
    medianLineColor: Color,
    goldMarkerColor: Color,
    goldLabelColor: Color,
    goldHaloColor: Color,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val bounds = uiModel.xAxisBounds
    val maxWatts = uiModel.yAxisMaxWatts.coerceAtLeast(1.0)

    val heatmapBitmap = rememberMmpDensityHeatmapBitmap(
        grid = if (showDensityHeatmap) uiModel.densityGrid else null,
        minDurationSec = bounds.minDurationSec,
        maxDurationSec = bounds.maxDurationSec,
        yAxisMaxWatts = maxWatts,
        isDarkTheme = isDarkSurface
    )
    val heatmapDrawCache = rememberMmpHeatmapDrawCache()

    val latestBounds by rememberUpdatedState(bounds)
    val latestOnScrub by rememberUpdatedState(onScrubDurationChange)

    val xAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val yAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
    }
    val valuePaint = remember(density, primaryColor) {
        Paint().apply {
            color = primaryColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val prValuePaint = remember(density, goldLabelColor) {
        Paint().apply {
            color = goldLabelColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    val gestureModifier = Modifier.pointerInput(Unit) {
        val leftPadPx = 44.dp.toPx()
        val rightPadPx = 26.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val plotWidth = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
            fun xToDuration(x: Float): Double {
                val frac = ((x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
                return MmpCurveChartMath.logFractionToDuration(
                    fraction = frac,
                    minSec = latestBounds.minDurationSec,
                    maxSec = latestBounds.maxDurationSec
                )
            }

            var isHorizontalScrub = false
            var isVerticalScroll = false
            var movedPastSlop = false

            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    // Clean stationary tap inside plot immediately selects that duration
                    if (!movedPastSlop && !isVerticalScroll) {
                        latestOnScrub(xToDuration(down.position.x))
                    }
                    break
                }
                if (pressed.size == 1) {
                    val pointer = pressed[0]
                    val dx = pointer.position.x - down.position.x
                    val dy = pointer.position.y - down.position.y
                    if (!isHorizontalScrub && !isVerticalScroll) {
                        if (ChartGestureDisambiguator.isDominantVertical(dx, dy, touchSlop)) {
                            isVerticalScroll = true
                            movedPastSlop = true
                        } else if (ChartGestureDisambiguator.isDominantHorizontal(dx, dy, touchSlop)) {
                            isHorizontalScrub = true
                            movedPastSlop = true
                        }
                    }
                    if (isHorizontalScrub) {
                        pointer.consume()
                        latestOnScrub(xToDuration(pointer.position.x))
                    }
                }
            }
        }
    }

    Canvas(modifier = modifier.then(gestureModifier)) {
        val leftPadding = 44.dp.toPx()
        val rightPadding = 26.dp.toPx()
        val topPadding = 22.dp.toPx()
        val bottomPadding = 22.dp.toPx()

        val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
        val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)

        fun durationSecToX(seconds: Int): Float =
            leftPadding + MmpCurveChartMath.durationToLogFraction(
                seconds = seconds,
                minSec = bounds.minDurationSec,
                maxSec = bounds.maxDurationSec
            ) * plotWidth

        fun wattsToY(watts: Double): Float {
            val fracY = (watts / maxWatts).toFloat().coerceIn(0f, 1f)
            return topPadding + (1f - fracY) * plotHeight
        }

        // 1. Horizontal Y-axis gridlines & explicit Watt labels (Design Guidelines §2.6)
        val ySteps = 3
        for (i in 0..ySteps) {
            val frac = i.toFloat() / ySteps
            val y = topPadding + (1f - frac) * plotHeight
            val wattsLabel = "${(frac * maxWatts).roundToInt()}W"

            drawLine(
                color = outlineVariantColor.copy(alpha = 0.45f),
                start = Offset(leftPadding, y),
                end = Offset(size.width - rightPadding, y),
                strokeWidth = 1.dp.toPx()
            )
            drawContext.canvas.nativeCanvas.drawText(
                wattsLabel,
                leftPadding - 6.dp.toPx(),
                y + 3.5.dp.toPx(),
                yAxisPaint
            )
        }

        // 2. Vertical log-scale gridlines & X-axis duration labels
        uiModel.axisTicks.forEach { tick ->
            val x = durationSecToX(tick.durationSeconds)
            drawLine(
                color = outlineVariantColor.copy(alpha = 0.35f),
                start = Offset(x, topPadding),
                end = Offset(x, topPadding + plotHeight),
                strokeWidth = 1.dp.toPx()
            )
            val halfLabel = xAxisPaint.measureText(tick.label) / 2f
            val minX = leftPadding + halfLabel - 4.dp.toPx()
            val maxX = (size.width - halfLabel - 2.dp.toPx()).coerceAtLeast(minX)
            drawContext.canvas.nativeCanvas.drawText(
                tick.label,
                x.coerceIn(minX, maxX),
                size.height - 4.dp.toPx(),
                xAxisPaint
            )
        }

        // 3. Shared 2D Power-Duration Density Heatmap + P50 Median Curve (REQ-REV-024.2)
        if (showDensityHeatmap && uiModel.densityGrid != null && uiModel.densityGrid.isAvailable) {
            drawMmpDensityHeatmap(
                heatmapBitmap = heatmapBitmap,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight
            )
            drawMmpMedianCurve(
                grid = uiModel.densityGrid,
                minDurationSec = bounds.minDurationSec,
                maxDurationSec = bounds.maxDurationSec,
                yAxisMaxWatts = maxWatts,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight,
                isDarkTheme = isDarkSurface,
                drawCache = heatmapDrawCache
            )
        }

        // 4. Dashed Reference PR Curve (All-Time or 42-Day, excluding current workout)
        val refPoints = uiModel.rows.mapNotNull { row ->
            val watts = row.activeRefWatts ?: return@mapNotNull null
            Offset(durationSecToX(row.duration.durationSeconds), wattsToY(watts))
        }
        if (refPoints.size >= 2) {
            val refPath = Path().apply {
                moveTo(refPoints.first().x, refPoints.first().y)
                for (i in 1 until refPoints.size) {
                    lineTo(refPoints[i].x, refPoints[i].y)
                }
            }
            drawPath(
                path = refPath,
                color = referenceLineColor,
                style = Stroke(
                    width = 1.75.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            )
        }
        refPoints.forEach { offset ->
            drawCircle(
                color = referenceLineColor,
                radius = 3.dp.toPx(),
                center = offset
            )
        }

        // 5. Solid Session MMP Max Curve (full resolution when densityGrid available, anchored cleanly through benchmark peaks)
        val anchorPeaksBySec = uiModel.rows.mapNotNull { row ->
            val watts = row.sessionWatts ?: return@mapNotNull null
            row.duration.durationSeconds to watts
        }.toMap()

        val curveSeriesOffsets: List<Offset> = if (uiModel.densityGrid != null && uiModel.densityGrid.isAvailable) {
            val merged = sortedMapOf<Int, Double>()
            uiModel.densityGrid.durationsSec.forEachIndexed { idx, sec ->
                val watts = uiModel.densityGrid.maxWatts.getOrNull(idx)
                if (watts != null && watts.isFinite() && watts > 0.0) {
                    merged[sec] = watts
                }
            }
            // Authoritative persisted peaks take precedence at the 4 canonical anchors
            anchorPeaksBySec.forEach { (sec, watts) -> merged[sec] = watts }
            merged.entries.map { (sec, watts) -> Offset(durationSecToX(sec), wattsToY(watts)) }
        } else {
            uiModel.rows.mapNotNull { row ->
                val watts = row.sessionWatts ?: return@mapNotNull null
                Offset(durationSecToX(row.duration.durationSeconds), wattsToY(watts))
            }
        }

        if (curveSeriesOffsets.size >= 2) {
            val sessionPath = Path().apply {
                moveTo(curveSeriesOffsets.first().x, curveSeriesOffsets.first().y)
                for (i in 1 until curveSeriesOffsets.size) {
                    lineTo(curveSeriesOffsets[i].x, curveSeriesOffsets[i].y)
                }
            }

            // Classic vertical gradient fill only when density heatmap is OFF (prevents muddying the 2D cloud)
            if (!showDensityHeatmap) {
                val fillPath = Path().apply {
                    addPath(sessionPath)
                    lineTo(curveSeriesOffsets.last().x, topPadding + plotHeight)
                    lineTo(curveSeriesOffsets.first().x, topPadding + plotHeight)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.25f),
                            primaryColor.copy(alpha = 0.02f)
                        ),
                        startY = topPadding,
                        endY = topPadding + plotHeight
                    )
                )
            }

            drawPath(
                path = sessionPath,
                color = primaryColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        // 6. Interactive Scrub Cursor & Active Dots (REQ-REV-024.3)
        if (scrubReadout != null) {
            drawMmpScrubOverlay(
                scrubDurationSec = scrubReadout.durationSeconds,
                maxWatts = scrubReadout.maxWatts,
                medianWatts = if (showDensityHeatmap) scrubReadout.medianWatts else null,
                minDurationSec = bounds.minDurationSec,
                maxDurationSec = bounds.maxDurationSec,
                yAxisMaxWatts = maxWatts,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight,
                cursorColor = onSurfaceVariantColor,
                maxDotColor = primaryColor,
                medianDotColor = medianLineColor,
                surfaceColor = surfaceColor
            )
        }

        // 7. Canonical Session Peak Nodes + Value Labels (clamped within horizontal & top boundaries)
        val sessionAnchorPoints = uiModel.rows.mapNotNull { row ->
            val watts = row.sessionWatts ?: return@mapNotNull null
            Triple(
                Offset(durationSecToX(row.duration.durationSeconds), wattsToY(watts)),
                watts,
                row.isAllTimePrBreakthrough
            )
        }
        sessionAnchorPoints.forEach { (offset, watts, isPr) ->
            if (isPr) {
                drawCircle(
                    color = goldHaloColor,
                    radius = 8.dp.toPx(),
                    center = offset
                )
            }
            drawCircle(
                color = if (isPr) goldMarkerColor else primaryColor,
                radius = if (isPr) 4.5.dp.toPx() else 4.dp.toPx(),
                center = offset
            )
            drawCircle(
                color = surfaceColor,
                radius = 2.dp.toPx(),
                center = offset
            )

            val label = "${watts.roundToInt()}W"
            val paint = if (isPr) prValuePaint else valuePaint
            val halfLabelWidth = paint.measureText(label) / 2f
            val clampedX = offset.x.coerceIn(
                leftPadding + halfLabelWidth - 4.dp.toPx(),
                size.width - rightPadding - halfLabelWidth + 8.dp.toPx()
            )
            val textY = (offset.y - 8.dp.toPx()).coerceAtLeast(topPadding - 6.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(
                label,
                clampedX,
                textY,
                paint
            )
        }
    }
}

private fun buildPreviewIntervalDensityGrid(): com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid {
    // 45-minute ride with 4×5 min VO2max intervals (~345 W), 5 min recoveries (~155 W), and a 5s sprint (~892 W)
    val samples = MutableList<Double?>(2700) { idx ->
        when {
            idx in 120..124 -> 892.0
            idx in 180..239 -> 465.0
            idx in 300..599 -> 352.0
            idx in 600..899 -> 155.0
            idx in 900..1199 -> 345.0
            idx in 1200..1499 -> 150.0
            idx in 1500..1799 -> 340.0
            idx in 1800..2099 -> 152.0
            idx in 2100..2399 -> 338.0
            idx % 45 < 5 -> 0.0 // short coasting descents
            else -> 195.0
        }
    }
    return MmpDensityCalculator.computeSingleWorkoutDensity(samples)
}

private val previewPrSnapshot = WorkoutMmpBenchmarkQueries.Snapshot(
    workoutId = 42L,
    sessionPeaks = mapOf(
        5 to 892.0,
        60 to 465.0,
        300 to 352.0,
        1200 to 308.0
    ),
    allTimePrExcludingCurrent = mapOf(
        5 to 860.0,
        60 to 485.0,
        300 to 340.0,
        1200 to 308.0
    ),
    rolling42DayPrExcludingCurrent = mapOf(
        5 to 810.0,
        60 to 450.0,
        300 to 325.0,
        1200 to 295.0
    ),
    densityGrid = buildPreviewIntervalDensityGrid()
)

@Preview(name = "MMP Card - Light Density + PR", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - Dark Density 42d", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                referenceMode = MmpReferenceMode.ROLLING_42_DAYS,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - AMOLED Density", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - First Baseline Classic", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardFirstBaselinePreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = WorkoutMmpBenchmarkQueries.Snapshot(
                    workoutId = 1L,
                    sessionPeaks = mapOf(5 to 680.0, 60 to 380.0, 300 to 290.0)
                ),
                athleteWeightKg = null,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
