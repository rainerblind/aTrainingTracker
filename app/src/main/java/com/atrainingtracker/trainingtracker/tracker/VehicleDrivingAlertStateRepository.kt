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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Immutable UI state representing whether a live car-driving reminder alert is currently active
 * during a workout (`REQ-TRK-100.1`, `ATT-9836`).
 */
data class VehicleDrivingAlertUiState(
    val isActive: Boolean = false,
    val event: VehicleDrivingEvent? = null
)

/**
 * Process-scoped reactive state holder synchronizing the live Cockpit car-driving warning banner
 * with lock-screen notification actions and `TrackerService` lifecycle transitions (`REQ-TRK-100`).
 */
object VehicleDrivingAlertStateRepository {
    private val _alertState = MutableStateFlow(VehicleDrivingAlertUiState())

    /** Observed by live tracking ViewModels to show/hide [VehicleDrivingAlertBanner]. */
    val alertState: StateFlow<VehicleDrivingAlertUiState> = _alertState.asStateFlow()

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
}
