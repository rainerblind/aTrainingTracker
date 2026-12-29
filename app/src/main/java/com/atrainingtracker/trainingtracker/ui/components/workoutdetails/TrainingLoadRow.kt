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

package com.atrainingtracker.trainingtracker.ui.components.workoutdetails

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.physiology.TrainingLoadSource
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import kotlin.math.roundToInt

/**
 * Canonical outlined flame icon shared by [TrainingLoadRow] and `WorkoutSummaryCompact`
 * (`REQ-WKO-047.3`, `ATT-10906`), matching sibling Material Symbols Outlined stroke weight
 * while staying visually distinct from the adjacent `Effizienz` heart icon.
 */
internal val TRAINING_LOAD_ICON: ImageVector = Icons.Outlined.LocalFireDepartment

/**
 * Minimum active workout duration (seconds) required to render a meaningful hourly Training Load
 * rate (`Load / h`), preventing artificial spikes on sub-minute snippets (`REQ-WKO-047.4`).
 */
internal const val MIN_ACTIVE_TIME_SEC_FOR_LOAD_PER_HOUR: Long = 60L

private const val SECONDS_PER_HOUR: Double = 3600.0
private const val CJK_UNICODE_BLOCK_START: Int = 0x3000
private const val TRAINING_LOAD_PRIMARY_COLUMN_WEIGHT: Float = 1.22f
private const val TRAINING_LOAD_RATE_COLUMN_WEIGHT: Float = 0.78f

/**
 * Computes the rounded hourly Training Load rate (`primaryLoad / (activeTimeSec / 3600.0)`)
 * uniformly across Power, HR, and RPE sources (`REQ-WKO-047.4`, `ATT-10906`).
 *
 * Returns `null` when [primaryLoad] is non-finite or rounds to `<= 0`, when
 * [activeTimeSec] `< 60 s`, or when the computed rate is non-finite or rounds to `<= 0`.
 */
internal fun computeTrainingLoadPerHour(
    primaryLoad: Double,
    activeTimeSec: Long
): Int? {
    val validInputs = primaryLoad.isFinite() &&
        primaryLoad.roundToInt() > 0 &&
        activeTimeSec >= MIN_ACTIVE_TIME_SEC_FOR_LOAD_PER_HOUR
    val rate = if (validInputs) primaryLoad / (activeTimeSec.toDouble() / SECONDS_PER_HOUR) else Double.NaN
    return rate.takeIf { it.isFinite() }?.roundToInt()?.takeIf { it > 0 }
}

/**
 * Inserts Unicode Word Joiner (`U+2060`) between adjacent CJK/ideographic characters (`>= U+3000`)
 * so Android `StaticLayout` treats short Japanese source tokens (e.g. `パワー`, `心拍`) as atomic
 * unbreakable words while leaving Latin scripts byte-for-byte unchanged.
 */
private fun preventCjkIntraWordBreaks(text: String): String {
    if (text.length <= 1 || text.none { it.code >= CJK_UNICODE_BLOCK_START }) return text
    return buildString {
        text.forEachIndexed { index, ch ->
            append(ch)
            val isCjkBoundary = index < text.lastIndex &&
                (ch.code >= CJK_UNICODE_BLOCK_START || text[index + 1].code >= CJK_UNICODE_BLOCK_START)
            if (isCjkBoundary) {
                append('\u2060')
            }
        }
    }
}

/**
 * Resolves the localized source label (`Power`, `HR`, `RPE`) for [TrainingLoadSource]
 * (`REQ-WKO-047.3`, `REQ-WKO-047.5`).
 */
@Composable
fun trainingLoadSourceLabel(source: TrainingLoadSource): String = when (source) {
    TrainingLoadSource.POWER -> stringResource(R.string.training_load_source_power)
    TrainingLoadSource.HR -> stringResource(R.string.training_load_source_hr)
    TrainingLoadSource.RPE -> stringResource(R.string.training_load_source_rpe)
}

/**
 * Formats [trainingLoad] into an [AnnotatedString] with a bold primary value + localized source
 * (e.g., `112 (Power)`) and an optional dimmed secondary HR load right beside it
 * (e.g., ` · (98 HR)`) when both Power and HR loads exist (`REQ-WKO-047.3`).
 */
@Composable
fun formatTrainingLoadAnnotatedString(
    trainingLoad: ResolvedTrainingLoad,
    primaryColor: Color = MaterialTheme.colorScheme.onSurface,
    primaryFontWeight: FontWeight = FontWeight.Bold,
    primaryFontSize: TextUnit = MaterialTheme.typography.bodyMedium.fontSize,
    secondaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
    secondaryFontSize: TextUnit = MaterialTheme.typography.bodySmall.fontSize
): AnnotatedString {
    val primaryRounded = trainingLoad.primaryLoad.roundToInt()
    val primarySourceText = preventCjkIntraWordBreaks(trainingLoadSourceLabel(trainingLoad.primarySource))
    val primaryText = stringResource(
        R.string.training_load_primary_format,
        primaryRounded,
        primarySourceText
    )
    val secondaryHrRounded = trainingLoad.secondaryHrLoad
        ?.takeIf { trainingLoad.primarySource == TrainingLoadSource.POWER && it.isFinite() && it > 0.0 }
        ?.roundToInt()
        ?.takeIf { it > 0 }
    val secondaryText = secondaryHrRounded?.let { hrInt ->
        stringResource(
            R.string.training_load_secondary_hr_format,
            hrInt,
            preventCjkIntraWordBreaks(trainingLoadSourceLabel(TrainingLoadSource.HR))
        )
    }

    return buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = primaryColor,
                fontWeight = primaryFontWeight,
                fontSize = primaryFontSize
            )
        ) {
            append(primaryText)
        }
        if (secondaryText != null) {
            withStyle(
                SpanStyle(
                    color = secondaryColor,
                    fontWeight = FontWeight.Normal,
                    fontSize = secondaryFontSize
                )
            ) {
                append(" ·\u00A0")
                append(secondaryText)
            }
        }
    }
}

/**
 * Returns [WorkoutDetailsData.trainingLoad] strictly when its primary load is finite and rounds to `> 0`.
 */
internal fun WorkoutDetailsData.displayableTrainingLoad(): ResolvedTrainingLoad? =
    trainingLoad?.takeIf { it.primaryLoad.isFinite() && it.primaryLoad.roundToInt() > 0 }

/**
 * Multi-sport Training Load row rendered inside [WorkoutDetails] (shared by `WorkoutSummary`
 * list cards and `WorkoutDetailTabbedContent` overview) whenever `primaryLoad` rounds to `> 0`
 * (`REQ-WKO-047.3`, `REQ-WKO-047.4`, `ATT-10896`, `ATT-10906`).
 *
 * Pairs the primary Training Load (+ optional dimmed secondary HR load) on the left with a
 * balanced right-hand `Load / h` (`Belastung / h`) hourly rate column when [activeTimeSec] is
 * valid (`>= 60 s`) and produces a positive rounded rate.
 */
@Composable
internal fun TrainingLoadRow(
    trainingLoad: ResolvedTrainingLoad,
    activeTimeSec: Long = 0L,
    modifier: Modifier = Modifier
) {
    if (!trainingLoad.primaryLoad.isFinite() || trainingLoad.primaryLoad.roundToInt() <= 0) return

    val annotatedValue = formatTrainingLoadAnnotatedString(trainingLoad = trainingLoad)
    val loadPerHour = computeTrainingLoadPerHour(
        primaryLoad = trainingLoad.primaryLoad,
        activeTimeSec = activeTimeSec
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("workout_details_training_load_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = TRAINING_LOAD_ICON,
            contentDescription = null,
            modifier = Modifier
                .size(24.dp)
                .testTag("workout_details_training_load_icon"),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            TrainingLoadPrimaryColumn(
                annotatedValue = annotatedValue,
                modifier = Modifier.weight(
                    if (loadPerHour != null) TRAINING_LOAD_PRIMARY_COLUMN_WEIGHT else 1f
                )
            )
            if (loadPerHour != null) {
                TrainingLoadRateColumn(
                    loadPerHour = loadPerHour,
                    modifier = Modifier.weight(TRAINING_LOAD_RATE_COLUMN_WEIGHT)
                )
            }
        }
    }
}

@Composable
private fun TrainingLoadPrimaryColumn(
    annotatedValue: AnnotatedString,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.tss),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("workout_details_training_load_label")
        )
        Text(
            text = annotatedValue,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("workout_details_training_load_value")
        )
    }
}

@Composable
private fun TrainingLoadRateColumn(
    loadPerHour: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.testTag("workout_details_training_load_rate_column")
    ) {
        Text(
            text = stringResource(R.string.training_load_per_hour_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("workout_details_training_load_rate_label")
        )
        Text(
            text = stringResource(R.string.training_load_per_hour_format, loadPerHour),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("workout_details_training_load_rate_value")
        )
    }
}

@Preview(showBackground = true, name = "TrainingLoadRow Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "TrainingLoadRow Dark")
@Composable
private fun PreviewTrainingLoadRows() {
    ATrainingTrackerTheme {
        Surface {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 112.4,
                        primarySource = TrainingLoadSource.POWER,
                        secondaryHrLoad = 98.2
                    ),
                    activeTimeSec = 7080L
                )
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 95.0,
                        primarySource = TrainingLoadSource.HR
                    ),
                    activeTimeSec = 7102L
                )
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 60.0,
                        primarySource = TrainingLoadSource.RPE
                    ),
                    activeTimeSec = 3600L
                )
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 12.0,
                        primarySource = TrainingLoadSource.RPE
                    ),
                    activeTimeSec = 45L
                )
            }
        }
    }
}
