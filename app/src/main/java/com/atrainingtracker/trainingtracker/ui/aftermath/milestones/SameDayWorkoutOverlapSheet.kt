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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Same-day workout overlap reconciliation bottom sheet (`REQ-REV-026.2`, `ATT-9866`).
 *
 * Uses [AppModalBottomSheet] with Rule 73 full-width stacked primary/secondary CTAs in `content`
 * and a single [AppDialogActions.CancelOnly] in `actions` so long German/Polish labels never
 * truncate or wrap mid-word even at 130% font scale.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SameDayWorkoutOverlapSheet(
    pending: PendingSameDayRaceLink,
    onLinkWorkout: (WorkoutData) -> Unit,
    onSaveStandalone: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false
) {
    val firstId = pending.candidates.firstOrNull()?.id ?: -1L
    var selectedWorkoutId by rememberSaveable(pending.candidates.map { it.id }) {
        mutableLongStateOf(firstId)
    }
    val selectedWorkout = pending.candidates.firstOrNull { it.id == selectedWorkoutId }
        ?: pending.candidates.firstOrNull()

    AppModalBottomSheet(
        title = stringResource(R.string.race_overlap_sheet_title),
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Link,
        iconTint = MaterialTheme.colorScheme.tertiary,
        scrollable = true,
        actions = {
            AppDialogActions.CancelOnly(
                onCancel = onDismiss,
                modifier = Modifier.testTag(ManualRaceTestTags.OVERLAP_CANCEL_BUTTON)
            )
        },
        modifier = modifier.testTag(ManualRaceTestTags.OVERLAP_SHEET)
    ) {
        SameDayWorkoutOverlapBody(
            pending = pending,
            selectedWorkoutId = selectedWorkout?.id ?: -1L,
            onSelectWorkout = { selectedWorkoutId = it.id },
            onLinkWorkout = {
                if (selectedWorkout != null) onLinkWorkout(selectedWorkout)
            },
            onSaveStandalone = onSaveStandalone,
            isSaving = isSaving
        )
    }
}

@Composable
internal fun SameDayWorkoutOverlapBody(
    pending: PendingSameDayRaceLink,
    selectedWorkoutId: Long,
    onSelectWorkout: (WorkoutData) -> Unit,
    onLinkWorkout: () -> Unit,
    onSaveStandalone: () -> Unit,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false
) {
    val formattedDate = formatManualRaceDisplayDate(pending.draft.raceDate)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.race_overlap_question, formattedDate),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (pending.draft.eventNameText.isNotBlank()) {
            OverlapEventSummaryBanner(eventName = pending.draft.eventNameText.trim())
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pending.candidates.forEach { workout ->
                SameDayCandidateWorkoutCard(
                    workout = workout,
                    selected = workout.id == selectedWorkoutId,
                    onClick = { onSelectWorkout(workout) }
                )
            }
        }
        OverlapStackedActions(
            linkEnabled = pending.candidates.any { it.id == selectedWorkoutId },
            isSaving = isSaving,
            onLinkWorkout = onLinkWorkout,
            onSaveStandalone = onSaveStandalone
        )
    }
}

@Composable
private fun OverlapEventSummaryBanner(eventName: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.EmojiEvents,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = eventName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OverlapStackedActions(
    linkEnabled: Boolean,
    isSaving: Boolean,
    onLinkWorkout: () -> Unit,
    onSaveStandalone: () -> Unit
) {
    // Rule 73: Full-width vertically stacked CTAs for multi-word German/Polish labels
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onLinkWorkout,
            enabled = linkEnabled && !isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ManualRaceTestTags.OVERLAP_LINK_BUTTON)
        ) {
            Icon(
                imageVector = Icons.Filled.Link,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.race_overlap_link_action),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        OutlinedButton(
            onClick = onSaveStandalone,
            enabled = !isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ManualRaceTestTags.OVERLAP_STANDALONE_BUTTON)
        ) {
            Text(
                text = stringResource(R.string.race_overlap_save_standalone_action),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SameDayCandidateWorkoutCard(
    workout: WorkoutData,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ManualRaceTestTags.overlapCandidateCard(workout.id))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick,
                modifier = Modifier.size(24.dp)
            )
            Image(
                painter = painterResource(id = workout.bSportType.iconResId),
                contentDescription = workout.sportName,
                modifier = Modifier.size(28.dp)
            )
            SameDayCandidateTextColumn(
                workout = workout,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SameDayCandidateTextColumn(
    workout: WorkoutData,
    modifier: Modifier = Modifier
) {
    val locationText = workout.startLocationName?.trim()?.takeIf { it.isNotEmpty() }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = workout.workoutName.ifBlank { workout.sportName },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (locationText != null) {
            Text(
                text = locationText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SameDayCandidateMetadataRow(workout = workout)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SameDayCandidateMetadataRow(workout: WorkoutData) {
    val formatters = LocalMetricFormatter.current
    val durationSec = workout.activeTimeSec.takeIf { it > 0L } ?: workout.totalTimeSec
    val distanceText = if (workout.totalDistance.isFinite() && workout.totalDistance > 0.0) {
        formatters.distance.format_with_units(workout.totalDistance)
    } else {
        null
    }
    val durationText = if (durationSec > 0L) formatters.time.format(durationSec) else null
    val subtitleParts = buildList {
        workout.formattedTime.takeIf { it.isNotBlank() }?.let(::add)
        distanceText?.let(::add)
        durationText?.let(::add)
    }
    if (subtitleParts.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        subtitleParts.forEachIndexed { index, part ->
            val label = if (index < subtitleParts.lastIndex) "$part ·" else part
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun previewOverlapSampleWorkout(): WorkoutData = WorkoutData(
    id = 42L,
    finished = true,
    fileBaseName = "2026-05-10_09-00-00",
    workoutName = "Running",
    sportId = 1L,
    sportName = "Running",
    bSportType = BSportType.RUN,
    startTimeS = 1_778_403_600L,
    formattedDate = "10.05.2026",
    formattedTime = "09:00",
    localDateTime = LocalDateTime.parse("2026-05-10T09:00:00"),
    equipmentName = null,
    equipmentId = -1L,
    commute = false,
    trainer = false,
    race = false,
    epic = false,
    mapPolyline = "",
    encodedAltitudes = "",
    encodedDistances = "",
    uploadToStrava = 0,
    totalDistance = 10_120.0,
    maxDisplacement = null,
    activeTimeSec = 2_480L,
    totalTimeSec = 2_485L,
    avgSpeedMps = 4.08,
    ascentMeters = 45L,
    descentMeters = 45L,
    minAltitude = null,
    maxAltitude = null,
    description = null,
    goal = null,
    method = null,
    stravaSportName = "Run",
    startLocationName = "Schlossplatz"
)

@Preview(name = "Same-Day Overlap Sheet Light", showBackground = true)
@Preview(name = "Same-Day Overlap Sheet Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSameDayWorkoutOverlapSheet() {
    val pending = PendingSameDayRaceLink(
        draft = ManualRaceFormState(
            eventNameText = "City Spring 10K",
            raceDate = LocalDate.parse("2026-05-10"),
            sportType = com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType.RUN
        ),
        candidates = listOf(previewOverlapSampleWorkout())
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            AppBottomSheetContent(
                title = stringResource(R.string.race_overlap_sheet_title),
                onDismissRequest = {},
                icon = Icons.Filled.Link,
                iconTint = MaterialTheme.colorScheme.tertiary,
                scrollable = false,
                actions = { AppDialogActions.CancelOnly(onCancel = {}) }
            ) {
                SameDayWorkoutOverlapBody(
                    pending = pending,
                    selectedWorkoutId = 42L,
                    onSelectWorkout = {},
                    onLinkWorkout = {},
                    onSaveStandalone = {}
                )
            }
        }
    }
}
