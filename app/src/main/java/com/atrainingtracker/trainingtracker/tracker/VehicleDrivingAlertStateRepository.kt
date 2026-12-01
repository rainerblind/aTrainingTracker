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

package com.atrainingtracker.trainingtracker.tracker

import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.domain.crop.VehicleDrivingTrimMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * Immutable UI state representing whether a live car-driving reminder alert is currently active
 * during a workout (`REQ-TRK-100.1`, `REQ-WKO-041.4`, `ATT-9836`, `ATT-9837`).
 */
data class VehicleDrivingAlertUiState(
    val isActive: Boolean = false,
    val event: VehicleDrivingEvent? = null
) {
    /** True strictly when an active alert carries an eligible pre-drive exit anchor for tail trimming. */
    val canStopAndTrim: Boolean
        get() = isActive && VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(event)
}

/**
 * One-shot post-stop trim outcome surfaced to the user (`REQ-WKO-041.4`, `ATT-9837`).
 */
sealed class VehicleDrivingTrimFeedback {
    abstract val workoutId: Long

    data class Applied(
        override val workoutId: Long,
        val trimmedDurationS: Long,
        val trimmedDistanceM: Double
    ) : VehicleDrivingTrimFeedback()

    data class FallbackUnmodified(
        override val workoutId: Long
    ) : VehicleDrivingTrimFeedback()
}

/**
 * Process-scoped reactive state holder synchronizing the live Cockpit car-driving warning banner
 * and post-stop trim feedback with lock-screen notification actions and `TrackerService` lifecycle
 * transitions (`REQ-TRK-100`, `REQ-WKO-041`).
 */
object VehicleDrivingAlertStateRepository {
    private val _alertState = MutableStateFlow(VehicleDrivingAlertUiState())

    /** Observed by live tracking ViewModels to show/hide [VehicleDrivingAlertBanner]. */
    val alertState: StateFlow<VehicleDrivingAlertUiState> = _alertState.asStateFlow()

    private val _trimFeedback = MutableStateFlow<VehicleDrivingTrimFeedback?>(null)

    /** Observed by `MainActivityWithNavigation` to display localized post-trim confirmation/fallback feedback. */
    val trimFeedback: StateFlow<VehicleDrivingTrimFeedback?> = _trimFeedback.asStateFlow()

    /** Activates the live alert banner for the confirmed [event]. */
    @JvmStatic
    fun showAlert(event: VehicleDrivingEvent) {
        _alertState.value = VehicleDrivingAlertUiState(isActive = true, event = event)
    }

    /** Clears any active live alert banner immediately. */
    @JvmStatic
    fun clearAlert() {
        _alertState.value = VehicleDrivingAlertUiState(isActive = false, event = null)
    }

    /** Publishes a one-shot trim outcome for UI confirmation/fallback display. */
    @JvmStatic
    fun publishTrimFeedback(feedback: VehicleDrivingTrimFeedback) {
        _trimFeedback.value = feedback
    }

    /** Atomically consumes and clears any pending trim feedback event (`REQ-STB-037.5`). */
    @JvmStatic
    fun consumeTrimFeedback(): VehicleDrivingTrimFeedback? = _trimFeedback.getAndUpdate { null }
}
