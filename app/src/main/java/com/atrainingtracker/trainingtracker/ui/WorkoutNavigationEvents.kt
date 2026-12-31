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

package com.atrainingtracker.trainingtracker.ui

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.lifecycle.LiveData
import androidx.lifecycle.asLiveData
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.repositories.TpmsAlertEvent
import com.atrainingtracker.trainingtracker.repositories.TpmsAlertEventBus
import com.atrainingtracker.trainingtracker.repositories.TpmsAlertKind
import com.atrainingtracker.trainingtracker.repositories.TpmsAlertSeverity as DomainTpmsAlertSeverity
import java.util.Locale
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Central decoupled navigation event bus for workout-related destinations (ATT-503).
 *
 * Facilitates loosely coupled communication between child composable screens
 * and the hosting Activity navigation controller.
 */
object WorkoutNavigationEvents {
    private val _navigateToEdit = MutableSharedFlow<Long?>(
        replay = 1, // Sticky event
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val navigateToEdit = _navigateToEdit.asSharedFlow()

    @get:JvmStatic
    val navigateToEditLiveData: LiveData<Long?> by lazy { _navigateToEdit.asLiveData() }

    @JvmStatic
    fun triggerEdit(workoutId: Long) {
        _navigateToEdit.tryEmit(workoutId)
    }

    // Clear the edit event after it's handled
    @JvmStatic
    fun reset() {
        _navigateToEdit.tryEmit(null)
    }

    private val _navigateToCluster = MutableSharedFlow<Long?>(
        replay = 1, // Sticky event
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val navigateToCluster = _navigateToCluster.asSharedFlow()

    @get:JvmStatic
    val navigateToClusterLiveData: LiveData<Long?> by lazy { _navigateToCluster.asLiveData() }

    /**
     * Triggers navigation to the cluster detail heatmap screen for [clusterId].
     */
    @JvmStatic
    fun triggerCluster(clusterId: Long) {
        _navigateToCluster.tryEmit(clusterId)
    }

    /**
     * Clears the active cluster navigation event after consumption.
     */
    @JvmStatic
    fun resetCluster() {
        _navigateToCluster.tryEmit(null)
    }

    private val _navigateToWorkout = MutableSharedFlow<Long?>(
        replay = 1, // Sticky event
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val navigateToWorkout = _navigateToWorkout.asSharedFlow()

    @get:JvmStatic
    val navigateToWorkoutLiveData: LiveData<Long?> by lazy { _navigateToWorkout.asLiveData() }

    /**
     * Triggers navigation and focus to the workout item with [workoutId] in the workouts list
     * (ATT-2337 / REQ-MIG-032).
     */
    @JvmStatic
    fun triggerNavigateToWorkout(workoutId: Long) {
        _navigateToWorkout.tryEmit(workoutId)
    }

    /**
     * Clears the active workout navigation event after consumption (REQ-MIG-032).
     */
    @JvmStatic
    fun resetNavigateToWorkout() {
        _navigateToWorkout.tryEmit(null)
    }

    /**
     * Severity tiers for low peripheral sensor battery alerts (REQ-UI-356, ATT-3451).
     */
    enum class BatteryAlertSeverity {
        WARNING,  // <= 20% and > 10%
        CRITICAL  // <= 10%
    }

    /**
     * Encapsulates low peripheral sensor battery warning data (ATT-2192, ATT-3451).
     */
    data class LowBatteryAlert(
        val message: String,
        val deviceNames: List<String> = emptyList(),
        val severity: BatteryAlertSeverity = BatteryAlertSeverity.WARNING,
        val lowestBatteryPercentage: Int? = null
    )

    /**
     * Typed Material 3 SnackbarVisuals implementation carrying battery alert severity (REQ-UI-356, ATT-3451).
     */
    data class BatterySnackbarVisuals(
        override val message: String,
        override val actionLabel: String?,
        override val withDismissAction: Boolean = false,
        override val duration: SnackbarDuration = SnackbarDuration.Long,
        val severity: BatteryAlertSeverity = BatteryAlertSeverity.WARNING
    ) : SnackbarVisuals

    private val _lowBatteryAlert = MutableSharedFlow<LowBatteryAlert?>(
        replay = 1, // Sticky event
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val lowBatteryAlert = _lowBatteryAlert.asSharedFlow()

    /**
     * Triggers a low sensor battery alert across the application.
     */
    @JvmStatic
    fun triggerLowBatteryAlert(alert: LowBatteryAlert) {
        _lowBatteryAlert.tryEmit(alert)
    }

    /**
     * Clears the active low sensor battery alert after consumption.
     */
    @JvmStatic
    fun consumeLowBatteryAlert() {
        _lowBatteryAlert.tryEmit(null)
    }

    /**
     * Severity tiers for indirect tire pressure monitoring (iTPMS) alerts (REQ-TRK-050, ATT-4880).
     */
    enum class TpmsAlertSeverity {
        WARNING,  // Low tire pressure reminder
        CRITICAL  // In-ride slow puncture warning
    }

    /**
     * Encapsulates iTPMS alert telemetry for UI rendering.
     */
    data class TpmsAlert(
        val title: String,
        val message: String,
        val severity: TpmsAlertSeverity = TpmsAlertSeverity.WARNING,
        val dropPercentage: Double = 0.0
    )

    private val _tpmsAlert = MutableSharedFlow<TpmsAlert?>(
        replay = 1, // Sticky event
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val tpmsAlert = _tpmsAlert.asSharedFlow()

    /**
     * Triggers an indirect tire pressure monitoring alert across the tracking cockpit.
     */
    @JvmStatic
    fun triggerTpmsAlert(alert: TpmsAlert) {
        _tpmsAlert.tryEmit(alert)
    }

    /**
     * Clears the active iTPMS alert after consumption.
     */
    @JvmStatic
    fun consumeTpmsAlert() {
        TpmsAlertEventBus.consume()
        _tpmsAlert.tryEmit(null)
    }

    /** Formats a domain [TpmsAlertEvent] at the UI boundary using the athlete's active [locale] (`REQ-ARC-011.1`). */
    @JvmStatic
    @JvmOverloads
    fun formatTpmsAlert(
        context: Context,
        event: TpmsAlertEvent,
        locale: Locale = Locale.getDefault()
    ): TpmsAlert {
        val dropStr = String.format(locale, "%.1f%%", event.dropPercentage)
        val (titleRes, msgRes) = when (event.kind) {
            TpmsAlertKind.LOW_PRESSURE ->
                R.string.itpms_low_pressure_reminder_title to R.string.itpms_low_pressure_reminder_message
            TpmsAlertKind.SLOW_PUNCTURE ->
                R.string.itpms_slow_puncture_alert_title to R.string.itpms_slow_puncture_alert_message
            TpmsAlertKind.DUAL_REAR_PUNCTURE ->
                R.string.itpms_dual_puncture_rear_title to R.string.itpms_dual_puncture_rear_message
            TpmsAlertKind.DUAL_FRONT_PUNCTURE ->
                R.string.itpms_dual_puncture_front_title to R.string.itpms_dual_puncture_front_message
        }
        val uiSeverity = when (event.severity) {
            DomainTpmsAlertSeverity.WARNING -> TpmsAlertSeverity.WARNING
            DomainTpmsAlertSeverity.CRITICAL -> TpmsAlertSeverity.CRITICAL
        }
        return TpmsAlert(
            title = context.getString(titleRes),
            message = context.getString(msgRes, dropStr),
            severity = uiSeverity,
            dropPercentage = event.dropPercentage
        )
    }

    init {
        TpmsAlertEventBus.registerListener { appContext, event ->
            triggerTpmsAlert(formatTpmsAlert(appContext, event))
        }
    }
}
