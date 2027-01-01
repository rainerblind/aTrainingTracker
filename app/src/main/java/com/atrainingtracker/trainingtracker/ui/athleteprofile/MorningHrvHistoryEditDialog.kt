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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.hrv.HrvContextTagBadgesRow
import com.atrainingtracker.trainingtracker.ui.hrv.HrvSleepSummaryRow
import com.atrainingtracker.trainingtracker.ui.hrv.MorningWellnessInputFields
import com.atrainingtracker.trainingtracker.ui.hrv.MorningWellnessInputState
import com.atrainingtracker.trainingtracker.ui.hrv.SleepScheduleMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.util.Locale

private const val RATING_MIN = 1
private const val RATING_MAX = 5
private const val RATING_DEFAULT = 3

/**
 * Ambient callbacks for Morning HRV History editing and HRV Trend overlays passed into
 * [AthleteProfileContent] without altering its legacy composable signature
 * (`REQ-HRV-040`, `REQ-HRV-041`, `REQ-HRV-057`).
 */
internal data class HrvHistoryCallbacks(
    val onUpdateHrvReadingWellness: (HrvReadinessEntry) -> Unit = {},
    val onToggleHrvRestingHr: (Boolean) -> Unit = {}
)

internal val LocalHrvHistoryCallbacks = androidx.compose.runtime.staticCompositionLocalOf {
    HrvHistoryCallbacks()
}

/**
 * Editable draft state for manual Morning Check wellness values inside [MorningHrvHistoryEditDialog]
 * (`REQ-HRV-040`, `REQ-HRV-041`).
 */
internal data class MorningHrvWellnessEditDraft(
    val sleepDurationMin: Int,
    val sleepBedtimeMin: Int,
    val sleepWakeMin: Int,
    val sleepQuality1To5: Int,
    val morningEnergy1To5: Int,
    val muscleFeel1To5: Int,
    val selectedContextTags: Set<String>,
    val preservedUnknownTags: Set<String>,
    val alcoholPortions: Int?,
    val injuredDetails: StructuredHrvTagDetails? = null,
    val sickDetails: StructuredHrvTagDetails? = null,
    val sleepDurationEdited: Boolean = false,
    val sleepQualityEdited: Boolean = false,
    val morningEnergyEdited: Boolean = false,
    val muscleFeelEdited: Boolean = false,
    val contextTagsEdited: Boolean = false
) {
    fun toggleContextTag(tagKey: String): MorningHrvWellnessEditDraft {
        val updatedTags = if (tagKey in selectedContextTags) {
            selectedContextTags - tagKey
        } else {
            selectedContextTags + tagKey
        }
        val updatedPortions = when {
            tagKey != HrvContextTagCodec.TAG_ALCOHOL -> alcoholPortions
            HrvContextTagCodec.TAG_ALCOHOL in updatedTags ->
                alcoholPortions ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS
            else -> null
        }
        val updatedInjured = when {
            tagKey != HrvContextTagCodec.TAG_INJURED -> injuredDetails
            HrvContextTagCodec.TAG_INJURED in updatedTags ->
                injuredDetails ?: StructuredHrvTagDetails()
            else -> null
        }
        val updatedSick = when {
            tagKey != HrvContextTagCodec.TAG_SICK -> sickDetails
            HrvContextTagCodec.TAG_SICK in updatedTags ->
                sickDetails ?: StructuredHrvTagDetails()
            else -> null
        }
        return copy(
            selectedContextTags = updatedTags,
            alcoholPortions = updatedPortions,
            injuredDetails = updatedInjured,
            sickDetails = updatedSick,
            contextTagsEdited = true
        )
    }

    fun withAlcoholPortions(portions: Int): MorningHrvWellnessEditDraft =
        copy(alcoholPortions = portions, contextTagsEdited = true)

    fun withStructuredTagDetails(
        tagKey: String,
        details: StructuredHrvTagDetails
    ): MorningHrvWellnessEditDraft {
        val sanitized = StructuredHrvTagDetails(
            severity = details.normalizedSeverity,
            detailKeys = details.detailKeys,
            note = HrvContextTagCodec.sanitizeNoteInput(details.note)
        )
        return when {
            tagKey.equals(HrvContextTagCodec.TAG_INJURED, ignoreCase = true) ->
                copy(injuredDetails = sanitized, contextTagsEdited = true)
            tagKey.equals(HrvContextTagCodec.TAG_SICK, ignoreCase = true) ->
                copy(sickDetails = sanitized, contextTagsEdited = true)
            else -> this
        }
    }

    fun withSleepDuration(minutes: Int): MorningHrvWellnessEditDraft =
        copy(sleepDurationMin = minutes, sleepDurationEdited = true)

    fun withSleepQuality(score: Int): MorningHrvWellnessEditDraft =
        copy(sleepQuality1To5 = score, sleepQualityEdited = true)

    fun withMorningEnergy(score: Int): MorningHrvWellnessEditDraft =
        copy(morningEnergy1To5 = score, morningEnergyEdited = true)

    fun withMuscleFeel(feel: Int): MorningHrvWellnessEditDraft =
        copy(muscleFeel1To5 = feel, muscleFeelEdited = true)

    fun withBedtime(minutes: Int): MorningHrvWellnessEditDraft {
        val normBed = SleepScheduleMath.normalizeMinutes(minutes)
        return copy(
            sleepBedtimeMin = normBed,
            sleepDurationMin = SleepScheduleMath.computeDurationMinutes(normBed, sleepWakeMin),
            sleepDurationEdited = true
        )
    }

    fun withWake(minutes: Int): MorningHrvWellnessEditDraft {
        val normWake = SleepScheduleMath.normalizeMinutes(minutes)
        return copy(
            sleepWakeMin = normWake,
            sleepDurationMin = SleepScheduleMath.computeDurationMinutes(sleepBedtimeMin, normWake),
            sleepDurationEdited = true
        )
    }

    companion object {
        private val CANONICAL_TAGS_BY_LOWER = mapOf(
            HrvContextTagCodec.TAG_SICK.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_SICK,
            HrvContextTagCodec.TAG_INJURED.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_INJURED,
            HrvContextTagCodec.TAG_ALCOHOL.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_ALCOHOL,
            HrvContextTagCodec.TAG_TRAVEL.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_TRAVEL,
            HrvContextTagCodec.TAG_REST.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_REST
        )

        /**
         * Initializes a [MorningHrvWellnessEditDraft] from an existing [entry] and active [config].
         * When [entry] is HRV-only (`sleepDurationMin == null`), seeds sensible defaults from
         * [config] (last-used bedtime/wake-up or standard 7h30m duration and neutral 3/5 ratings).
         */
        fun fromEntry(
            entry: HrvReadinessEntry,
            config: MorningCheckEditConfig
        ): MorningHrvWellnessEditDraft {
            val (bedtimeMin, wakeMin, durationMin) = resolveInitialSleep(entry, config)
            val canonicalSelected = LinkedHashSet<String>()
            val unknownPreserved = LinkedHashSet<String>()
            entry.contextTags
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { rawToken ->
                    val key = rawToken.substringBefore(':').trim()
                    val canonical = CANONICAL_TAGS_BY_LOWER[key.lowercase(Locale.ROOT)]
                    if (canonical != null) {
                        canonicalSelected.add(canonical)
                    } else if (key.isNotEmpty()) {
                        unknownPreserved.add(rawToken)
                    }
                }
            return MorningHrvWellnessEditDraft(
                sleepDurationMin = durationMin,
                sleepBedtimeMin = bedtimeMin,
                sleepWakeMin = wakeMin,
                sleepQuality1To5 = (entry.sleepQuality1To5 ?: RATING_DEFAULT).coerceIn(RATING_MIN, RATING_MAX),
                morningEnergy1To5 = (entry.morningEnergy1To5 ?: RATING_DEFAULT).coerceIn(RATING_MIN, RATING_MAX),
                muscleFeel1To5 = (entry.muscleFeel1To5 ?: HrvReadinessEntry.DEFAULT_MUSCLE_FEEL_1_5)
                    .coerceIn(RATING_MIN, RATING_MAX),
                selectedContextTags = canonicalSelected,
                preservedUnknownTags = unknownPreserved,
                alcoholPortions = HrvContextTagCodec.extractAlcoholPortions(entry.contextTags),
                injuredDetails = HrvContextTagCodec.extractInjuredDetails(entry.contextTags),
                sickDetails = HrvContextTagCodec.extractSickDetails(entry.contextTags)
            )
        }

        private fun resolveInitialSleep(
            entry: HrvReadinessEntry,
            config: MorningCheckEditConfig
        ): Triple<Int, Int, Int> {
            val defaultBed = SleepScheduleMath.normalizeMinutes(config.defaultSleepBedtimeMin)
            val defaultWake = SleepScheduleMath.normalizeMinutes(config.defaultSleepWakeMin)
            return when {
                entry.sleepBedtimeMin != null && entry.sleepWakeMin != null -> {
                    val bed = SleepScheduleMath.normalizeMinutes(entry.sleepBedtimeMin)
                    val wake = SleepScheduleMath.normalizeMinutes(entry.sleepWakeMin)
                    val dur = entry.sleepDurationMin ?: SleepScheduleMath.computeDurationMinutes(bed, wake)
                    Triple(bed, wake, dur)
                }
                entry.sleepDurationMin != null && config.sleepInputMode == SleepInputMode.BEDTIME_AND_WAKE -> {
                    val derivedBed = SleepScheduleMath.normalizeMinutes(defaultWake - entry.sleepDurationMin)
                    Triple(derivedBed, defaultWake, entry.sleepDurationMin)
                }
                entry.sleepDurationMin != null -> {
                    Triple(defaultBed, defaultWake, entry.sleepDurationMin)
                }
                config.sleepInputMode == SleepInputMode.BEDTIME_AND_WAKE -> {
                    val defaultDur = SleepScheduleMath.computeDurationMinutes(defaultBed, defaultWake)
                    Triple(defaultBed, defaultWake, defaultDur)
                }
                else -> Triple(defaultBed, defaultWake, SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN)
            }
        }
    }
}

/**
 * Merges edited manual Morning Check values from [draft] onto [original], strictly preserving:
 * 1. All measured physiological HRV fields (`rmssdMs`, `lnRmssd`, `restingHrBpm`, `sdnnMs`,
 *    `artifactRatePct`, `hrvScore100`, `durationSec`, `posture`, `dateIso`, `sensorModality`, `isPrimaryForDay`).
 * 2. Any manual wellness dimension currently disabled in [config] (untouched on save, Criterion 4).
 */
internal fun applyWellnessEditToEntry(
    original: HrvReadinessEntry,
    draft: MorningHrvWellnessEditDraft,
    config: MorningCheckEditConfig
): HrvReadinessEntry {
    val updatedSleepDuration = resolveEditedInt(
        enabled = config.enableSleepDurationAndQuality,
        edited = draft.sleepDurationEdited,
        original = original.sleepDurationMin,
        candidate = draft.sleepDurationMin
    )
    val updatedSleepQuality = resolveEditedInt(
        enabled = config.enableSleepDurationAndQuality,
        edited = draft.sleepQualityEdited,
        original = original.sleepQuality1To5,
        candidate = draft.sleepQuality1To5.coerceIn(RATING_MIN, RATING_MAX)
    )
    val (updatedBedtime, updatedWake) = resolveUpdatedSleepTimes(original, draft, config)
    val updatedEnergy = resolveEditedInt(
        enabled = config.enableMorningEnergy,
        edited = draft.morningEnergyEdited,
        original = original.morningEnergy1To5,
        candidate = draft.morningEnergy1To5.coerceIn(RATING_MIN, RATING_MAX)
    )
    val updatedSoreness = resolveEditedInt(
        enabled = config.enableMuscleSoreness,
        edited = draft.muscleFeelEdited,
        original = original.muscleSoreness1To5,
        candidate = HrvReadinessEntry.muscleFeelToSoreness(draft.muscleFeel1To5)
    )
    val updatedContextTags = if (config.enableContextTags && draft.contextTagsEdited) {
        HrvContextTagCodec.encode(
            selectedTags = draft.selectedContextTags + draft.preservedUnknownTags,
            alcoholPortions = draft.alcoholPortions,
            injuredDetails = draft.injuredDetails,
            sickDetails = draft.sickDetails
        )
    } else {
        original.contextTags
    }
    return original.copy(
        sleepDurationMin = updatedSleepDuration,
        sleepQuality1To5 = updatedSleepQuality,
        sleepBedtimeMin = updatedBedtime,
        sleepWakeMin = updatedWake,
        morningEnergy1To5 = updatedEnergy,
        muscleSoreness1To5 = updatedSoreness,
        contextTags = updatedContextTags
    )
}

private fun resolveEditedInt(
    enabled: Boolean,
    edited: Boolean,
    original: Int?,
    candidate: Int
): Int? {
    val shouldWrite = enabled && (edited || (original != null && candidate != original))
    return if (shouldWrite) candidate else original
}

private fun resolveUpdatedSleepTimes(
    original: HrvReadinessEntry,
    draft: MorningHrvWellnessEditDraft,
    config: MorningCheckEditConfig
): Pair<Int?, Int?> = when {
    !config.enableSleepDurationAndQuality || !draft.sleepDurationEdited ->
        original.sleepBedtimeMin to original.sleepWakeMin
    config.sleepInputMode == SleepInputMode.BEDTIME_AND_WAKE ->
        SleepScheduleMath.normalizeMinutes(draft.sleepBedtimeMin) to
            SleepScheduleMath.normalizeMinutes(draft.sleepWakeMin)
    draft.sleepDurationMin != original.sleepDurationMin -> null to null
    else -> original.sleepBedtimeMin to original.sleepWakeMin
}

/**
 * Bottom-sheet editor (`AppModalBottomSheet` per `design_guidelines.md §5.3/§5.8`) allowing
 * athletes to edit or retroactively backfill manual Morning Check values on an existing
 * [HrvReadinessEntry] while keeping all measured HRV metrics strictly read-only (`REQ-HRV-040`,
 * `REQ-HRV-041`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MorningHrvHistoryEditDialog(
    entry: HrvReadinessEntry,
    config: MorningCheckEditConfig,
    onDismiss: () -> Unit,
    onSave: (HrvReadinessEntry) -> Unit
) {
    var draft by remember(entry.id) {
        mutableStateOf(MorningHrvWellnessEditDraft.fromEntry(entry, config))
    }

    AppModalBottomSheet(
        title = stringResource(R.string.hrv_history_edit_dialog_title),
        icon = Icons.Default.Edit,
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("hrv_history_edit_dialog"),
        actions = {
            MorningHrvEditDialogActions(
                saveEnabled = config.hasAnyEnabled,
                onDismiss = onDismiss,
                onSave = { onSave(applyWellnessEditToEntry(entry, draft, config)) }
            )
        }
    ) {
        MorningHrvEditDialogBody(
            entry = entry,
            draft = draft,
            config = config,
            onDraftChange = { draft = it }
        )
    }
}

@Composable
private fun MorningHrvEditDialogBody(
    entry: HrvReadinessEntry,
    draft: MorningHrvWellnessEditDraft,
    config: MorningCheckEditConfig,
    onDraftChange: (MorningHrvWellnessEditDraft) -> Unit
) {
    HrvEntryReadOnlyHeaderCard(entry = entry)
    MorningWellnessInputFields(
        state = MorningWellnessInputState(
            enableSleepDurationAndQuality = config.enableSleepDurationAndQuality,
            sleepInputMode = config.sleepInputMode,
            sleepDurationMinutes = draft.sleepDurationMin,
            sleepBedtimeMinutes = draft.sleepBedtimeMin,
            sleepWakeMinutes = draft.sleepWakeMin,
            sleepQuality1To5 = draft.sleepQuality1To5,
            enableMorningEnergy = config.enableMorningEnergy,
            morningEnergy1To5 = draft.morningEnergy1To5,
            enableMuscleSoreness = config.enableMuscleSoreness,
            muscleFeel1To5 = draft.muscleFeel1To5,
            enableContextTags = config.enableContextTags,
            selectedContextTags = draft.selectedContextTags,
            effectiveAlcoholPortions = draft.alcoholPortions
                ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS,
            effectiveInjuredDetails = draft.injuredDetails ?: StructuredHrvTagDetails(),
            effectiveSickDetails = draft.sickDetails ?: StructuredHrvTagDetails()
        ),
        onSleepDurationChange = { onDraftChange(draft.withSleepDuration(it)) },
        onSleepQualityChange = { onDraftChange(draft.withSleepQuality(it)) },
        onMorningEnergyChange = { onDraftChange(draft.withMorningEnergy(it)) },
        onMuscleFeelChange = { onDraftChange(draft.withMuscleFeel(it)) },
        onToggleContextTag = { onDraftChange(draft.toggleContextTag(it)) },
        onAlcoholPortionsChange = { onDraftChange(draft.withAlcoholPortions(it)) },
        onSleepBedtimeChange = { onDraftChange(draft.withBedtime(it)) },
        onSleepWakeChange = { onDraftChange(draft.withWake(it)) },
        onStructuredTagDetailsChange = { tagKey, details ->
            onDraftChange(draft.withStructuredTagDetails(tagKey, details))
        }
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.MorningHrvEditDialogActions(
    saveEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    OutlinedButton(
        onClick = onDismiss,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier
            .weight(1f)
            .testTag("hrv_history_edit_cancel")
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_btn_cancel),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
    Button(
        onClick = onSave,
        enabled = saveEnabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier
            .weight(1f)
            .testTag("hrv_history_edit_save")
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_btn_save),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact read-only summary header inside [MorningHrvHistoryEditDialog] showing immutable date,
 * posture, and measured HRV/HR telemetry when present (`REQ-HRV-041`).
 */
@Composable
internal fun HrvEntryReadOnlyHeaderCard(
    entry: HrvReadinessEntry,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hrv_history_edit_readonly_header"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.dateIso,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = postureLabel(entry.posture),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                formatHealthConnectProvenanceOrNull(entry.notes)?.let { provenance ->
                    Text(
                        text = provenance,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HrvReadOnlyMetricsSummary(entry = entry)
        }
    }
}

@Composable
private fun HrvReadOnlyMetricsSummary(entry: HrvReadinessEntry) {
    val metricsSummary = formatHrvHistoryMetricsSummary(entry)
    if (metricsSummary != null) {
        Text(
            text = metricsSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.hrv_history_edit_measured_readonly_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Text(
                text = stringResource(R.string.hrv_history_edit_no_hrv_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Calendar-day card for Morning HRV History (`REQ-HRV-040.4`, `REQ-HRV-041.5`, `ATT-11132`).
 *
 * Renders **exactly one** date heading (`dayGroup.dateIso`) at the top of the card, followed by
 * independently clickable per-source sub-entries separated by subtle dividers so each entry keeps
 * unambiguous edit and delete affordances while avoiding repeated date headings.
 */
@Composable
internal fun HrvHistoryDayCard(
    dayGroup: HrvHistoryDayGroup,
    onEditEntry: (HrvReadinessEntry) -> Unit,
    onDeleteEntry: (HrvReadinessEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hrv_history_day_${dayGroup.dateIso}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = dayGroup.dateIso,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp)
                    .testTag("hrv_history_day_header_${dayGroup.dateIso}")
            )
            dayGroup.entries.forEachIndexed { index, entry ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
                HrvHistorySubEntryRow(
                    entry = entry,
                    onClick = { onEditEntry(entry) },
                    onDeleteClick = { onDeleteEntry(entry) }
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun HrvHistorySubEntryRow(
    entry: HrvReadinessEntry,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .testTag("hrv_history_entry_${entry.id}")
                .clickable(
                    onClickLabel = stringResource(R.string.hrv_history_edit_entry_cd),
                    onClick = onClick
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            HrvHistoryEntryDetailsColumn(
                entry = entry,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("hrv_history_delete_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.hrv_delete_entry_title),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HrvHistoryEntryDetailsColumn(
    entry: HrvReadinessEntry,
    modifier: Modifier = Modifier
) {
    val metricsSummary = formatHrvHistoryMetricsSummary(entry)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        HrvHistorySourceHeaderRow(entry = entry)
        if (metricsSummary != null) {
            Text(
                text = metricsSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("hrv_history_entry_metrics_${entry.id}")
            )
        }
        if (entry.sleepDurationMin != null) {
            HrvSleepSummaryRow(
                entry = entry,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .testTag("hrv_history_entry_sleep_${entry.id}")
            )
        }
        if (entry.sleepQuality1To5 != null || entry.morningEnergy1To5 != null || entry.muscleSoreness1To5 != null) {
            HrvHistoryRatingsSummaryRow(
                entry = entry,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .testTag("hrv_history_entry_ratings_${entry.id}")
            )
        }
        if (!entry.contextTags.isNullOrBlank()) {
            HrvContextTagBadgesRow(
                contextTags = entry.contextTags,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("hrv_history_entry_tags_${entry.id}")
            )
        }
    }
}

@Composable
private fun HrvHistorySourceHeaderRow(entry: HrvReadinessEntry) {
    val provenance = formatHealthConnectProvenanceOrNull(entry.notes)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = postureLabel(entry.posture),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        if (provenance != null) {
            Text(
                text = provenance,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .testTag("hrv_history_entry_source_${entry.id}")
            )
        }
    }
}

@Composable
private fun formatHrvHistoryMetricsSummary(entry: HrvReadinessEntry): String? {
    val visible = extractVisibleHrvHistoryMetrics(entry)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    return when {
        !visible.hasAnyMetric -> null
        visible.hasAllThreeMetrics -> {
            val lnStr = String.format(locale, "%.2f", requireNotNull(visible.lnRmssd))
            val rmssdStr = stringResource(R.string.hrv_value_ms_fmt, requireNotNull(visible.rmssdMs))
            val hrStr = stringResource(R.string.hrv_value_bpm_fmt, requireNotNull(visible.restingHrBpm))
            stringResource(R.string.hrv_history_metrics_summary_fmt, lnStr, rmssdStr, hrStr)
        }
        else -> buildList {
            visible.lnRmssd?.let { add(stringResource(R.string.morning_hrv_summary_ln_rmssd, it)) }
            visible.rmssdMs?.let { add(stringResource(R.string.morning_hrv_summary_rmssd, it)) }
            visible.restingHrBpm?.let { hr ->
                add(
                    stringResource(
                        R.string.hrv_history_metric_hr_fmt,
                        stringResource(R.string.hrv_value_bpm_fmt, hr)
                    )
                )
            }
        }.joinToString(separator = " | ")
    }
}

@Composable
private fun postureLabel(posture: HrvPosture): String = when (posture) {
    HrvPosture.SUPINE -> stringResource(R.string.morning_hrv_posture_supine)
    HrvPosture.SEATED -> stringResource(R.string.morning_hrv_posture_seated)
    HrvPosture.STANDING -> stringResource(R.string.morning_hrv_posture_standing)
    HrvPosture.OVERNIGHT_WEARABLE -> stringResource(R.string.morning_hrv_posture_overnight_wearable)
}

/**
 * Compact wrapping summary displaying persisted subjective `1..5` Morning Check ratings
 * (Sleep quality, Morning feeling, Muscle soreness) inside `HrvHistoryDayCard` (`REQ-HRV-040`,
 * `REQ-HRV-041`).
 */
@Composable
internal fun HrvHistoryRatingsSummaryRow(
    entry: HrvReadinessEntry,
    modifier: Modifier = Modifier
) {
    val chips = buildList {
        entry.sleepQuality1To5?.let { score ->
            add(
                stringResource(
                    R.string.wellness_readout_score_fmt,
                    stringResource(R.string.wellness_legend_sleep_quality),
                    score
                )
            )
        }
        entry.morningEnergy1To5?.let { score ->
            add(
                stringResource(
                    R.string.wellness_readout_score_fmt,
                    stringResource(R.string.wellness_legend_morning_feeling),
                    score
                )
            )
        }
        entry.muscleFeel1To5?.let { score ->
            add(
                stringResource(
                    R.string.wellness_readout_score_fmt,
                    stringResource(R.string.wellness_legend_muscle_soreness),
                    score
                )
            )
        }
    }
    if (chips.isEmpty()) return

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        chips.forEach { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "HRV History Edit Sheet - Light", showBackground = true)
@Composable
private fun MorningHrvHistoryEditDialogLightPreview() {
    val sampleEntry = HrvReadinessEntry(
        id = 1L,
        timestampMs = 1_760_000_000_000L,
        dateIso = "2026-12-03",
        timezoneId = "Europe/Berlin",
        restingHrBpm = 49,
        rmssdMs = 68.4,
        lnRmssd = 4.23,
        posture = HrvPosture.SUPINE,
        sleepDurationMin = 450,
        sleepBedtimeMin = 1380,
        sleepWakeMin = 390,
        sleepQuality1To5 = 4,
        morningEnergy1To5 = 5,
        muscleSoreness1To5 = 2,
        contextTags = "Alcohol:2,Travel"
    )
    val config = MorningCheckEditConfig()
    ATrainingTrackerTheme(darkTheme = false) {
        AppBottomSheetContent(
            title = stringResource(R.string.hrv_history_edit_dialog_title),
            icon = Icons.Default.Edit,
            onDismissRequest = {},
            actions = {
                MorningHrvEditDialogActions(saveEnabled = true, onDismiss = {}, onSave = {})
            }
        ) {
            MorningHrvEditDialogBody(
                entry = sampleEntry,
                draft = MorningHrvWellnessEditDraft.fromEntry(sampleEntry, config),
                config = config,
                onDraftChange = {}
            )
        }
    }
}

@Preview(name = "HRV History Edit Sheet - Dark Backfill", showBackground = true)
@Composable
private fun MorningHrvHistoryEditDialogDarkBackfillPreview() {
    val hrvOnly = HrvReadinessEntry(
        id = 2L,
        timestampMs = 1_759_913_600_000L,
        dateIso = "2026-12-02",
        timezoneId = "Europe/Berlin",
        restingHrBpm = 51,
        rmssdMs = 62.1,
        lnRmssd = 4.13,
        posture = HrvPosture.SEATED
    )
    val config = MorningCheckEditConfig(
        sleepInputMode = SleepInputMode.DURATION_SLIDER,
        enableMuscleSoreness = false
    )
    ATrainingTrackerTheme(darkTheme = true) {
        AppBottomSheetContent(
            title = stringResource(R.string.hrv_history_edit_dialog_title),
            icon = Icons.Default.Edit,
            onDismissRequest = {},
            actions = {
                MorningHrvEditDialogActions(saveEnabled = true, onDismiss = {}, onSave = {})
            }
        ) {
            MorningHrvEditDialogBody(
                entry = hrvOnly,
                draft = MorningHrvWellnessEditDraft.fromEntry(hrvOnly, config),
                config = config,
                onDraftChange = {}
            )
        }
    }
}

@Preview(name = "HRV History Edit Sheet - AMOLED Wellness Only", showBackground = true)
@Composable
private fun MorningHrvHistoryEditDialogAmoledPreview() {
    val wellnessOnly = HrvReadinessEntry(
        id = 3L,
        timestampMs = 1_759_827_200_000L,
        dateIso = "2026-12-01",
        timezoneId = "Europe/Berlin",
        posture = HrvPosture.SUPINE,
        sleepDurationMin = 480,
        sleepQuality1To5 = 5,
        morningEnergy1To5 = 4
    )
    val config = MorningCheckEditConfig()
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        AppBottomSheetContent(
            title = stringResource(R.string.hrv_history_edit_dialog_title),
            icon = Icons.Default.Edit,
            onDismissRequest = {},
            actions = {
                MorningHrvEditDialogActions(saveEnabled = true, onDismiss = {}, onSave = {})
            }
        ) {
            MorningHrvEditDialogBody(
                entry = wellnessOnly,
                draft = MorningHrvWellnessEditDraft.fromEntry(wellnessOnly, config),
                config = config,
                onDraftChange = {}
            )
        }
    }
}

private fun previewPairedHrvDayGroup(): HrvHistoryDayGroup = HrvHistoryDayGroup(
    dateIso = "2027-01-01",
    entries = listOf(
        HrvReadinessEntry(
            id = 10L,
            timestampMs = 1_798_786_800_000L,
            dateIso = "2027-01-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 70,
            rmssdMs = 17.9,
            lnRmssd = 2.89,
            posture = HrvPosture.SEATED,
            sleepDurationMin = 300,
            sleepBedtimeMin = 180,
            sleepWakeMin = 480,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 4,
            muscleSoreness1To5 = 1,
            contextTags = "Alcohol:4+"
        ),
        HrvReadinessEntry(
            id = 11L,
            timestampMs = 1_798_788_960_000L,
            dateIso = "2027-01-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            notes = "HealthConnect:fi.polar.polarflow",
            sleepDurationMin = 330,
            sleepBedtimeMin = 186,
            sleepWakeMin = 516
        )
    )
)

@Preview(name = "HRV History Day Card - Light", showBackground = true)
@Composable
private fun HrvHistoryDayCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        HrvHistoryDayCard(
            dayGroup = previewPairedHrvDayGroup(),
            onEditEntry = {},
            onDeleteEntry = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "HRV History Day Card - Dark", showBackground = true)
@Composable
private fun HrvHistoryDayCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        HrvHistoryDayCard(
            dayGroup = previewPairedHrvDayGroup(),
            onEditEntry = {},
            onDeleteEntry = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "HRV History Day Card - AMOLED", showBackground = true)
@Composable
private fun HrvHistoryDayCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HrvHistoryDayCard(
            dayGroup = previewPairedHrvDayGroup(),
            onEditEntry = {},
            onDeleteEntry = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
