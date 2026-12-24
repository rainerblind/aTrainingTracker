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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
 * Resolves the localized source label (`Power`, `HR`, `RPE`) for [TrainingLoadSource]
 * (`REQ-WKO-047.3`, `REQ-WKO-047.4`).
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
    val primarySourceText = trainingLoadSourceLabel(trainingLoad.primarySource)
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
            trainingLoadSourceLabel(TrainingLoadSource.HR)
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
                append(" · ")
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
 * (`REQ-WKO-047.3`, `ATT-10896`).
 */
@Composable
internal fun TrainingLoadRow(
    trainingLoad: ResolvedTrainingLoad,
    modifier: Modifier = Modifier
) {
    if (!trainingLoad.primaryLoad.isFinite() || trainingLoad.primaryLoad.roundToInt() <= 0) return

    val annotatedValue = formatTrainingLoadAnnotatedString(trainingLoad = trainingLoad)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("workout_details_training_load_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_cardio_load),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.tss),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = annotatedValue,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("workout_details_training_load_value")
            )
        }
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
                    )
                )
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 93.1,
                        primarySource = TrainingLoadSource.HR
                    )
                )
                TrainingLoadRow(
                    trainingLoad = ResolvedTrainingLoad(
                        primaryLoad = 60.0,
                        primarySource = TrainingLoadSource.RPE
                    )
                )
            }
        }
    }
}
