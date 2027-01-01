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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.util.Log
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

internal data class PriorHealthCarryOver(
    val injured: StructuredHrvTagDetails? = null,
    val sick: StructuredHrvTagDetails? = null
)

private data class PersistedContextTagSnapshot(
    val selected: Set<String>,
    val alcoholPortions: Int?,
    val injured: StructuredHrvTagDetails?,
    val sick: StructuredHrvTagDetails?
)

/**
 * Coordinates Morning Check context tag toggling, structured `Injured`/`Sick` detail editing,
 * existing-entry loading, and multi-day carry-over from the most recent prior day's entry
 * (`REQ-HRV-054`, `ATT-9978`).
 *
 * Carry-over precedence: `Manual Detail Edit / Existing Entry > Prior-Day Carry-Over > Mild Default`.
 */
internal class MorningHrvContextTagCoordinator(
    private val uiState: MutableStateFlow<MorningHrvUiState>,
    private val hrvReadinessRepository: HrvReadinessRepository,
    private val localDateProvider: () -> LocalDate
) {
    private val lock = Any()
    private var priorCarryOverLoaded = false
    private var priorCarryOverLoading = false
    private var priorCarryOver = PriorHealthCarryOver()
    private var isLoadedExistingEntry = false
    private var hasUserEditedContextTags = false
    private var hasUserEditedInjuredDetails = false
    private var hasUserEditedSickDetails = false
    private var hasHydratedInjuredDetails = false
    private var hasHydratedSickDetails = false

    fun launchPriorEntryPreload(
        scope: CoroutineScope,
        ioDispatcher: CoroutineDispatcher
    ) {
        val shouldStart = synchronized(lock) {
            if (priorCarryOverLoaded || priorCarryOverLoading) {
                false
            } else {
                priorCarryOverLoading = true
                true
            }
        }
        if (shouldStart) {
            scope.launch(ioDispatcher) { loadPriorCarryOverAsync() }
        }
    }

    fun toggleContextTag(
        tag: String,
        scope: CoroutineScope,
        ioDispatcher: CoroutineDispatcher
    ) {
        var needsAsyncCarryOver = false
        synchronized(lock) {
            hasUserEditedContextTags = true
            uiState.update { state ->
                val wasSelected = state.selectedContextTags.contains(tag)
                val updatedTags = if (wasSelected) {
                    state.selectedContextTags - tag
                } else {
                    state.selectedContextTags + tag
                }
                val updatedPortions = resolveAlcoholPortionsOnToggle(tag, wasSelected, state.alcoholPortions)
                val (updatedInjured, injuredPending) = resolveStructuredDetailsOnToggle(
                    targetTag = HrvContextTagCodec.TAG_INJURED,
                    toggledTag = tag,
                    wasSelected = wasSelected,
                    currentDetails = state.injuredDetails,
                    hasUserEdited = hasUserEditedInjuredDetails || hasHydratedInjuredDetails,
                    priorDetails = priorCarryOver.injured
                )
                val (updatedSick, sickPending) = resolveStructuredDetailsOnToggle(
                    targetTag = HrvContextTagCodec.TAG_SICK,
                    toggledTag = tag,
                    wasSelected = wasSelected,
                    currentDetails = state.sickDetails,
                    hasUserEdited = hasUserEditedSickDetails || hasHydratedSickDetails,
                    priorDetails = priorCarryOver.sick
                )
                needsAsyncCarryOver = injuredPending || sickPending
                state.copy(
                    selectedContextTags = updatedTags,
                    alcoholPortions = updatedPortions,
                    injuredDetails = updatedInjured,
                    sickDetails = updatedSick,
                    hasUserEditedWellness = true,
                    isWellnessSaved = false,
                    wellnessAutoSavedNoticeResId = null
                )
            }
        }
        if (needsAsyncCarryOver) {
            launchPriorEntryPreload(scope, ioDispatcher)
        }
    }

    fun updateStructuredTagDetails(tag: String, details: StructuredHrvTagDetails) {
        if (!HrvContextTagCodec.isStructuredHealthTag(tag)) return
        val sanitized = StructuredHrvTagDetails(
            severity = details.normalizedSeverity,
            detailKeys = details.detailKeys,
            note = HrvContextTagCodec.sanitizeNoteInput(details.note)
        )
        synchronized(lock) {
            uiState.update { state ->
                when {
                    tag.equals(HrvContextTagCodec.TAG_INJURED, ignoreCase = true) &&
                        HrvContextTagCodec.TAG_INJURED in state.selectedContextTags -> {
                        hasUserEditedContextTags = true
                        hasUserEditedInjuredDetails = true
                        state.copy(
                            injuredDetails = sanitized,
                            hasUserEditedWellness = true,
                            isWellnessSaved = false,
                            wellnessAutoSavedNoticeResId = null
                        )
                    }
                    tag.equals(HrvContextTagCodec.TAG_SICK, ignoreCase = true) &&
                        HrvContextTagCodec.TAG_SICK in state.selectedContextTags -> {
                        hasUserEditedContextTags = true
                        hasUserEditedSickDetails = true
                        state.copy(
                            sickDetails = sanitized,
                            hasUserEditedWellness = true,
                            isWellnessSaved = false,
                            wellnessAutoSavedNoticeResId = null
                        )
                    }
                    else -> state
                }
            }
        }
    }

    /**
     * Sets the consumed alcohol portion count (`1..4`, where `4` represents `4+`) while the
     * `Alcohol` context tag is selected (`REQ-HRV-041`, `REQ-HRV-054`). Ignored when deselected.
     */
    fun setAlcoholPortions(portions: Int) {
        synchronized(lock) {
            uiState.update { state ->
                if (HrvContextTagCodec.TAG_ALCOHOL !in state.selectedContextTags) {
                    state
                } else {
                    hasUserEditedContextTags = true
                    state.copy(
                        alcoholPortions = portions.coerceIn(
                            HrvContextTagCodec.MIN_ALCOHOL_PORTIONS,
                            HrvContextTagCodec.MAX_ALCOHOL_PORTIONS
                        ),
                        hasUserEditedWellness = true,
                        isWellnessSaved = false,
                        wellnessAutoSavedNoticeResId = null
                    )
                }
            }
        }
    }

    /**
     * Hydrates persisted context tags and structured `Injured`/`Sick` details from today's stored
     * [entry] on screen open (`REQ-HRV-041.6`, `ATT-10902`).
     *
     * Preserves manual tag edits made before async hydration finishes, leaves
     * `hasUserEditedWellness` unchanged, and blocks late prior-day carry-over from overwriting
     * today's hydrated structured details.
     */
    fun hydrateFromTodayEntry(entry: HrvReadinessEntry) {
        val rawTags = entry.contextTags?.takeIf { it.isNotBlank() } ?: return
        val snapshot = parsePersistedContextTags(rawTags)
        if (snapshot.selected.isNotEmpty()) {
            synchronized(lock) {
                if (!hasUserEditedContextTags) {
                    if (snapshot.injured != null) hasHydratedInjuredDetails = true
                    if (snapshot.sick != null) hasHydratedSickDetails = true
                    uiState.update { state ->
                        state.copy(
                            selectedContextTags = snapshot.selected,
                            alcoholPortions = snapshot.alcoholPortions,
                            injuredDetails = snapshot.injured,
                            sickDetails = snapshot.sick
                        )
                    }
                }
            }
        }
    }

    /**
     * Loads persisted context tags and structured `Injured`/`Sick` details directly from an
     * existing [entry] (disabling prior-day carry-over for this edit session).
     */
    @androidx.annotation.VisibleForTesting
    internal fun loadExistingEntryContextTags(entry: HrvReadinessEntry) {
        val snapshot = parsePersistedContextTags(entry.contextTags)

        synchronized(lock) {
            isLoadedExistingEntry = true
            hasUserEditedContextTags = true
            hasUserEditedInjuredDetails = snapshot.injured != null
            hasUserEditedSickDetails = snapshot.sick != null
            uiState.update { state ->
                state.copy(
                    selectedContextTags = snapshot.selected,
                    alcoholPortions = snapshot.alcoholPortions,
                    injuredDetails = snapshot.injured,
                    sickDetails = snapshot.sick
                )
            }
        }
    }

    private fun parsePersistedContextTags(rawContextTags: String?): PersistedContextTagSnapshot {
        val parsed = HrvContextTagCodec.parse(rawContextTags)
        val selected = LinkedHashSet<String>()
        for (tag in parsed) {
            val canonical = CANONICAL_TAGS_BY_LOWER[tag.key.lowercase(Locale.ROOT)] ?: tag.key
            selected.add(canonical)
        }
        return PersistedContextTagSnapshot(
            selected = selected,
            alcoholPortions = HrvContextTagCodec.extractAlcoholPortions(rawContextTags),
            injured = HrvContextTagCodec.extractCarryOverDetails(rawContextTags, HrvContextTagCodec.TAG_INJURED),
            sick = HrvContextTagCodec.extractCarryOverDetails(rawContextTags, HrvContextTagCodec.TAG_SICK)
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadPriorCarryOverAsync() {
        var resolved: PriorHealthCarryOver? = null
        try {
            val allEntries = hrvReadinessRepository.getAllEntries()
            resolved = resolvePriorCarryOver(allEntries, localDateProvider().toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Prior context tag carry-over lookup omitted: ${e.message}")
        } finally {
            synchronized(lock) {
                priorCarryOverLoading = false
                if (resolved != null) {
                    priorCarryOver = resolved
                    priorCarryOverLoaded = true
                    if (!isLoadedExistingEntry) {
                        applyLateCarryOverLocked(resolved)
                    }
                }
            }
        }
    }

    private fun applyLateCarryOverLocked(resolved: PriorHealthCarryOver) {
        uiState.update { state ->
            val applyInjured = !hasUserEditedInjuredDetails &&
                !hasHydratedInjuredDetails &&
                HrvContextTagCodec.TAG_INJURED in state.selectedContextTags &&
                resolved.injured != null
            val applySick = !hasUserEditedSickDetails &&
                !hasHydratedSickDetails &&
                HrvContextTagCodec.TAG_SICK in state.selectedContextTags &&
                resolved.sick != null
            if (!applyInjured && !applySick) {
                state
            } else {
                state.copy(
                    injuredDetails = if (applyInjured) resolved.injured else state.injuredDetails,
                    sickDetails = if (applySick) resolved.sick else state.sickDetails
                )
            }
        }
    }

    private fun resolveAlcoholPortionsOnToggle(
        tag: String,
        wasSelected: Boolean,
        currentPortions: Int?
    ): Int? = when {
        tag == HrvContextTagCodec.TAG_ALCOHOL && wasSelected -> null
        tag == HrvContextTagCodec.TAG_ALCOHOL && !wasSelected -> HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS
        else -> currentPortions
    }

    private fun resolveStructuredDetailsOnToggle(
        targetTag: String,
        toggledTag: String,
        wasSelected: Boolean,
        currentDetails: StructuredHrvTagDetails?,
        hasUserEdited: Boolean,
        priorDetails: StructuredHrvTagDetails?
    ): Pair<StructuredHrvTagDetails?, Boolean> = when {
        toggledTag != targetTag -> currentDetails to false
        wasSelected -> null to false
        isLoadedExistingEntry || hasUserEdited ->
            StructuredHrvTagDetails(severity = HrvContextTagCodec.DEFAULT_SEVERITY) to false
        priorCarryOverLoaded ->
            (priorDetails ?: StructuredHrvTagDetails(severity = HrvContextTagCodec.DEFAULT_SEVERITY)) to false
        else ->
            StructuredHrvTagDetails(severity = HrvContextTagCodec.DEFAULT_SEVERITY) to true
    }

    companion object {
        private const val TAG = "MorningHrvTagCoord"

        private val CANONICAL_TAGS_BY_LOWER = mapOf(
            HrvContextTagCodec.TAG_SICK.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_SICK,
            HrvContextTagCodec.TAG_INJURED.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_INJURED,
            HrvContextTagCodec.TAG_ALCOHOL.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_ALCOHOL,
            HrvContextTagCodec.TAG_TRAVEL.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_TRAVEL,
            HrvContextTagCodec.TAG_REST.lowercase(Locale.ROOT) to HrvContextTagCodec.TAG_REST
        )

        /**
         * Resolves carry-over `Injured` and `Sick` details from the most recent prior calendar
         * day (`dateIso < todayIso`). If the latest prior day contains multiple rows (e.g. a
         * split HRV-only reading and a wellness row), checks rows on that latest prior date from
         * newest to oldest so healthy prior days cleanly break carry-over.
         */
        internal fun resolvePriorCarryOver(
            entries: List<HrvReadinessEntry>,
            todayDateIso: String
        ): PriorHealthCarryOver {
            val priorEntries = entries.filter {
                it.dateIso < todayDateIso && it.posture != HrvPosture.OVERNIGHT_WEARABLE
            }
            val latestPriorDate = priorEntries.maxOfOrNull { it.dateIso }
                ?: return PriorHealthCarryOver()

            val latestDayEntries = priorEntries
                .filter { it.dateIso == latestPriorDate }
                .sortedWith(
                    compareByDescending<HrvReadinessEntry> { it.timestampMs }
                        .thenByDescending { it.id }
                )

            val injured = latestDayEntries.firstNotNullOfOrNull { entry ->
                HrvContextTagCodec.extractCarryOverDetails(entry.contextTags, HrvContextTagCodec.TAG_INJURED)
            }
            val sick = latestDayEntries.firstNotNullOfOrNull { entry ->
                HrvContextTagCodec.extractCarryOverDetails(entry.contextTags, HrvContextTagCodec.TAG_SICK)
            }
            return PriorHealthCarryOver(injured = injured, sick = sick)
        }
    }
}
