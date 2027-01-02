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

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Returns [flow] when backed by a real [Boolean] [StateFlow], or a `false` fallback if an
 * unstubbed relaxed MockK proxy returned an erased `Object` for `.value` (`REQ-TRK-109.3`).
 */
internal fun safeBooleanStateFlow(flow: StateFlow<Boolean>): StateFlow<Boolean> =
    if ((flow as StateFlow<*>).value is Boolean) flow else MutableStateFlow(false)

/**
 * Returns [flow] when backed by a real nullable [Double] [StateFlow], or a `null` fallback if an
 * unstubbed relaxed MockK proxy was returned (`REQ-FIL-104.2`).
 */
internal fun safeNullableDoubleStateFlow(flow: StateFlow<Double?>): StateFlow<Double?> {
    val name = flow.javaClass.name
    if (name.contains("Subclass") || name.contains("Mock")) return MutableStateFlow(null)
    val current = (flow as StateFlow<*>).value
    return if (current == null || current is Double) flow else MutableStateFlow(null)
}

/** Coordinates the non-interactive "Saving workout…" UI transition state (`REQ-TRK-109.3`). */
internal class StoppingWorkoutStateCoordinator(
    private val scope: CoroutineScope,
    private val stopTimeoutMs: Long = DEFAULT_STOP_TIMEOUT_MS,
    private val postFinishGraceMs: Long = DEFAULT_POST_FINISH_GRACE_MS,
    private val onClearAppStoppingState: () -> Unit = { TrainingApplication.clearStoppingWorkoutState() }
) {
    private val _isStoppingWorkout = MutableStateFlow(false)
    val isStoppingWorkout: StateFlow<Boolean> = _isStoppingWorkout.asStateFlow()
    private val stoppingGeneration = AtomicLong(0L)
    private val lock = Any()
    private var watchdogJob: Job? = null
    private var graceJob: Job? = null
    @Volatile private var currentRoute: String? = null

    fun markStoppingRequested() = synchronized(lock) { armStoppingLocked() }

    fun onTrackingModeChanged(mode: TrackingMode, appIsStopping: Boolean) = synchronized(lock) {
        if (mode == TrackingMode.READY && appIsStopping) {
            if (!_isStoppingWorkout.value || watchdogJob?.isActive != true) armStoppingLocked()
        } else {
            clearStoppingLocked()
        }
    }

    fun onTrackingFinished(route: String? = currentRoute) = synchronized(lock) {
        watchdogJob?.cancel(); watchdogJob = null
        if (!_isStoppingWorkout.value) return@synchronized
        if (route != AppRouteKeys.START_TRACKING || postFinishGraceMs <= 0L) {
            clearStoppingLocked()
        } else {
            val capturedGen = stoppingGeneration.get()
            graceJob?.cancel()
            graceJob = scope.launch { delay(postFinishGraceMs); clearIfGen(capturedGen, clearApp = false) }
        }
    }

    fun onTrackingAborted() { synchronized(lock) { clearStoppingLocked() }; onClearAppStoppingState() }

    fun onForegroundRouteChanged(route: String?) {
        currentRoute = route
        if (route != AppRouteKeys.START_TRACKING) synchronized(lock) { clearStoppingLocked() }
    }

    private fun armStoppingLocked() {
        val gen = stoppingGeneration.incrementAndGet()
        graceJob?.cancel(); graceJob = null
        _isStoppingWorkout.value = true
        watchdogJob?.cancel()
        watchdogJob = scope.launch { delay(stopTimeoutMs); clearIfGen(gen, clearApp = true) }
    }

    private fun clearStoppingLocked() {
        stoppingGeneration.incrementAndGet()
        watchdogJob?.cancel(); watchdogJob = null; graceJob?.cancel(); graceJob = null
        _isStoppingWorkout.value = false
    }

    private fun clearIfGen(expectedGen: Long, clearApp: Boolean) {
        val cleared = synchronized(lock) {
            if (stoppingGeneration.get() == expectedGen) { clearStoppingLocked(); true } else { false }
        }
        if (cleared && clearApp) onClearAppStoppingState()
    }

    companion object {
        const val DEFAULT_STOP_TIMEOUT_MS = 10_000L
        const val DEFAULT_POST_FINISH_GRACE_MS = 400L
    }
}
