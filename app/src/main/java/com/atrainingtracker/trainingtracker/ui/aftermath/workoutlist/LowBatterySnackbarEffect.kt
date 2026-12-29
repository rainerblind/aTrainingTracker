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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/**
 * CompositionLocal allowing [WorkoutTabsScreen] to report whether any of its internal modal
 * dialogs or bottom sheets are currently open without altering its public parameter list
 * (ATT-10754 / REQ-UI-356.20).
 */
internal val LocalWorkoutListModalReporter = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Shared blocking-modal predicate for [WorkoutSummariesTabbedScreen] used by both
 * [LowBatterySnackbarEffect] and `PostWorkoutReliabilityBannerHost` (ATT-10754 / REQ-UI-356.20).
 */
internal fun isBlockingWorkoutListModalActive(
    isExternalModalActive: Boolean,
    selectedWorkoutIdForEdit: Long?,
    deletionProgress: DeletionProgress,
    hasWorkoutTabsModalActive: Boolean
): Boolean {
    val hasLocalModal = selectedWorkoutIdForEdit != null ||
        deletionProgress !is DeletionProgress.Idle ||
        hasWorkoutTabsModalActive
    return isExternalModalActive || hasLocalModal
}

/**
 * Modal-aware, cancellation-safe collector for [WorkoutNavigationEvents.lowBatteryAlert]
 * (ATT-10754 / REQ-UI-356.20–.22).
 *
 * When [isBlockingModalActive] is true, any occluded battery snackbar is dismissed without
 * consuming the sticky alert so it renders cleanly once all blocking modals close.
 * [onConsumeAlert] is invoked strictly after normal (non-cancelled) completion of
 * [SnackbarHostState.showSnackbar].
 */
@Composable
fun LowBatterySnackbarEffect(
    snackbarHostState: SnackbarHostState,
    isBlockingModalActive: Boolean,
    onViewSensors: () -> Unit,
    alertFlow: Flow<WorkoutNavigationEvents.LowBatteryAlert?> = WorkoutNavigationEvents.lowBatteryAlert,
    onConsumeAlert: () -> Unit = WorkoutNavigationEvents::consumeLowBatteryAlert
) {
    val viewSensorsLabel = stringResource(R.string.sensor_battery_action_view_sensors)
    val latestOnViewSensors by rememberUpdatedState(onViewSensors)
    val latestOnConsumeAlert by rememberUpdatedState(onConsumeAlert)
    val latestIsBlockingModalActive by rememberUpdatedState(isBlockingModalActive)

    LaunchedEffect(isBlockingModalActive, snackbarHostState, alertFlow, viewSensorsLabel) {
        if (isBlockingModalActive) {
            val currentVisuals = snackbarHostState.currentSnackbarData?.visuals
            if (currentVisuals is WorkoutNavigationEvents.BatterySnackbarVisuals) {
                snackbarHostState.currentSnackbarData?.dismiss()
            }
            return@LaunchedEffect
        }

        alertFlow.collectLatest { alert ->
            if (alert == null) return@collectLatest

            if (alert.severity == WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL) {
                val currentVisuals = snackbarHostState.currentSnackbarData?.visuals
                    as? WorkoutNavigationEvents.BatterySnackbarVisuals
                if (currentVisuals != null &&
                    currentVisuals.severity == WorkoutNavigationEvents.BatteryAlertSeverity.WARNING
                ) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                }
            }

            val visuals = WorkoutNavigationEvents.BatterySnackbarVisuals(
                message = alert.message,
                actionLabel = viewSensorsLabel,
                duration = SnackbarDuration.Long,
                severity = alert.severity
            )
            val result = snackbarHostState.showSnackbar(visuals)
            if (!latestIsBlockingModalActive) {
                latestOnConsumeAlert()
                if (result == SnackbarResult.ActionPerformed) {
                    latestOnViewSensors()
                }
            }
        }
    }
}
