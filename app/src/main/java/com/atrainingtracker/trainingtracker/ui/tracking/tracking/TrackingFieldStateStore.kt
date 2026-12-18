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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-tile `StateFlow<SensorFieldState>` store and decoupled structural-chrome publisher for
 * [TrackingViewModel] (`REQ-UI-2800.11`, `ATT-10681`).
 *
 * Decouples 1-Hz per-tile telemetry mutations from the outer `SensorGridScreen` chrome state:
 * - [reconcileFields] preserves exact object references (`===`) for structurally unchanged tiles.
 * - [publish] pushes updated tiles strictly into their per-`sensorFieldId` `MutableStateFlow`
 *   while updating [chromeState] only when tile layout structure (`id`, `rowNr`, `colNr`,
 *   `colWeight`, `sensorType`) or non-tile chrome properties change (`0 Hz` during steady-state
 *   1-Hz telemetry updates).
 */
@Stable
class TrackingFieldStateStore {

    private data class FieldLayoutKey(
        val sensorFieldId: Long,
        val rowNr: Int,
        val colNr: Int,
        val colWeightBits: Int,
        val sensorType: SensorType?
    )

    private val publishLock = Any()
    private val fieldFlows = ConcurrentHashMap<Long, MutableStateFlow<SensorFieldState>>()
    private val _chromeState = MutableStateFlow(TrackingScreenState())

    /**
     * Structural & chrome projection of [TrackingScreenState] that remains unchanged across
     * value-only 1-Hz sensor ticks so `TrackingTabGridContent` and `SensorGridScreen` record
     * `0` recompositions while individual tile flows update independently.
     */
    val chromeState: StateFlow<TrackingScreenState> = _chromeState.asStateFlow()

    @Volatile
    private var lastLayoutKeys: List<FieldLayoutKey> = emptyList()

    /**
     * Publishes a reconciled [TrackingScreenState] snapshot to both the per-field `StateFlow`s
     * and [chromeState] (updating [chromeState] strictly when layout structure or non-tile chrome
     * properties changed).
     */
    fun publish(next: TrackingScreenState) = synchronized(publishLock) {
        val nextFields = next.fields
        val activeIds = HashSet<Long>(nextFields.size * 2)
        val nextLayoutKeys = ArrayList<FieldLayoutKey>(nextFields.size)
        for (field in nextFields) {
            activeIds.add(field.sensorFieldId)
            nextLayoutKeys.add(
                FieldLayoutKey(
                    sensorFieldId = field.sensorFieldId,
                    rowNr = field.rowNr,
                    colNr = field.colNr,
                    colWeightBits = field.colWeight.toBits(),
                    sensorType = field.sensorType
                )
            )
            val existingFlow = fieldFlows[field.sensorFieldId]
            if (existingFlow != null) {
                existingFlow.value = field
            } else {
                fieldFlows.putIfAbsent(field.sensorFieldId, MutableStateFlow(field))?.let { raced ->
                    raced.value = field
                }
            }
        }
        if (fieldFlows.size > activeIds.size) {
            fieldFlows.keys.retainAll(activeIds)
        }

        val currentChrome = _chromeState.value
        val layoutChanged = nextLayoutKeys != lastLayoutKeys
        val chromeFields = if (layoutChanged) {
            lastLayoutKeys = nextLayoutKeys
            nextFields
        } else {
            currentChrome.fields
        }
        val nextChrome = next.copy(fields = chromeFields)
        if (nextChrome != currentChrome) {
            _chromeState.value = nextChrome
        }
    }

    /**
     * Returns the stable per-field [StateFlow] for [sensorFieldId], lazily seeding it with
     * [initialFallback] if no live emission has populated that ID yet.
     */
    fun observeField(sensorFieldId: Long, initialFallback: SensorFieldState): StateFlow<SensorFieldState> {
        val existing = fieldFlows[sensorFieldId]
        if (existing != null) return existing.asStateFlow()
        val created = MutableStateFlow(initialFallback)
        return (fieldFlows.putIfAbsent(sensorFieldId, created) ?: created).asStateFlow()
    }

    companion object {
        /**
         * Reconciles [next] against [previous] so structurally equal [SensorFieldState] items
         * retain exact object identity (`===`). Returns [previous] directly when every element
         * is identical, avoiding list reallocations and downstream reference-inequality churn.
         */
        fun reconcileFields(
            previous: List<SensorFieldState>,
            next: List<SensorFieldState>
        ): List<SensorFieldState> = when {
            previous.isEmpty() -> next
            next.isEmpty() -> emptyList()
            else -> reconcileNonEmptyFields(previous, next)
        }

        private fun reconcileNonEmptyFields(
            previous: List<SensorFieldState>,
            next: List<SensorFieldState>
        ): List<SensorFieldState> {
            val sameLength = previous.size == next.size
            var prevById: HashMap<Long, SensorFieldState>? = null
            var anyChanged = !sameLength
            val result = ArrayList<SensorFieldState>(next.size)

            for (i in next.indices) {
                val candidate = next[i]
                val prevMatch = if (sameLength && previous[i].sensorFieldId == candidate.sensorFieldId) {
                    previous[i]
                } else {
                    val map = prevById ?: HashMap<Long, SensorFieldState>(previous.size * 2).also { m ->
                        for (p in previous) m[p.sensorFieldId] = p
                        prevById = m
                    }
                    map[candidate.sensorFieldId]
                }

                if (prevMatch != null && prevMatch == candidate) {
                    result.add(prevMatch)
                } else {
                    anyChanged = true
                    result.add(candidate)
                }
            }
            return if (anyChanged) result else previous
        }
    }
}

/**
 * Ambient optimization bindings supplied by [TrackingTabGridContent] / tests to [SensorGridScreen]
 * without altering the public [SensorGridScreen] signature (`REQ-UI-2800.11`, `REQ-UI-2800.14`).
 */
@Stable
internal data class SensorGridHostContext(
    val fieldStateFlowProvider: ((Long, SensorFieldState) -> StateFlow<SensorFieldState>)? = null,
    val trackingModeOverride: TrackingMode? = null,
    val isAutoPausedOverride: Boolean? = null,
    val tuningConfigOverride: TuningConfig? = null,
    val isMapReady: Boolean? = null,
    val onTileRecomposed: ((Long) -> Unit)? = null
) {
    companion object {
        val Default = SensorGridHostContext()
    }
}

internal val LocalSensorGridHostContext = compositionLocalOf { SensorGridHostContext.Default }
