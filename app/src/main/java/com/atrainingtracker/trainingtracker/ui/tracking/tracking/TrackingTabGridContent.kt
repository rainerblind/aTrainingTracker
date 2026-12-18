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

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.awaitCancellation
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.map.SavedMapCameraState
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldDialog
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldViewModelFactory

@Composable
internal fun rememberTrackingGridActions(viewModel: TrackingViewModel): GridActions = remember(viewModel) {
    object : GridActions {
        override fun onEditField(fieldState: SensorFieldState) {
            viewModel.onEditField(fieldState)
        }

        override fun onDeleteField(fieldState: SensorFieldState) {
            viewModel.onDeleteSensorField(fieldState.sensorFieldId)
        }

        override fun onAddRow(beforeRow: Int) {
            viewModel.onAddRow(beforeRow)
        }

        override fun onAddCol(atRow: Int, beforeCol: Int) {
            viewModel.onAddCol(atRow, beforeCol)
        }

        override fun onSelectFieldForMove(fieldState: SensorFieldState) {
            viewModel.onSelectFieldForMove(fieldState)
        }

        override fun onCancelMove() {
            viewModel.onCancelMove()
        }

        override fun onSwapFields(sourceFieldId: Long, targetFieldId: Long) {
            viewModel.onSwapFields(sourceFieldId, targetFieldId)
        }

        override fun onMoveField(sourceFieldId: Long, targetRow: Int, targetCol: Int) {
            viewModel.onMoveField(sourceFieldId, targetRow, targetCol)
        }

        override fun onSetSectionDivider(rowNr: Int, title: String?) {
            viewModel.onSetSectionDivider(rowNr, title)
        }

        override fun onDeleteSectionDivider(rowNr: Int) {
            viewModel.onDeleteSectionDivider(rowNr)
        }
    }
}

@Composable
fun TrackingTabGridContent(
    tabViewId: Long,
    screenMode: ScreenMode,
    isTabActive: Boolean = true,
    onRingBikeBell: () -> Unit = {},
    isMapReady: Boolean = isTabActive,
    trackingModeOverride: TrackingMode? = null,
    isAutoPausedOverride: Boolean? = null,
    tuningConfigOverride: TuningConfig? = null
) {
    val activity = (LocalContext.current as? ComponentActivity)
        ?: throw IllegalStateException("Context must be a ComponentActivity")
    val viewModel: TrackingViewModel = viewModel(
        factory = TrackingViewModelFactory(activity.application, tabViewId),
        key = "tab_$tabViewId"
    )
    TrackingTabGridLifecycleEffects(viewModel, screenMode, isTabActive)

    // Collect decoupled structural chromeState; per-tile 1-Hz values collect inside SensorGridTileSlot (REQ-UI-2800.11)
    val chromeState by viewModel.chromeState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.STARTED)
    val editingFieldId by viewModel.editingFieldId.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.STARTED)
    val pendingAddition by viewModel.pendingAddition.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.STARTED
    )
    val selectedFieldForMove by viewModel.selectedFieldForMove.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.STARTED
    )
    val currentActivityType by viewModel.activityType.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.STARTED
    )
    val gridActions = rememberTrackingGridActions(viewModel)
    val tabToggleActions = rememberTrackingTabToggleActions(viewModel, onRingBikeBell)
    val savedMapCameraStateProvider = remember(viewModel) { { viewModel.savedMapCameraState } }
    val onSaveMapCameraState: (SavedMapCameraState) -> Unit = remember(viewModel) {
        viewModel::updateSavedMapCameraState
    }
    val hostContext = rememberSensorGridHostContext(
        viewModel, trackingModeOverride, isAutoPausedOverride, tuningConfigOverride, isMapReady
    )

    // Map the UI state and interactions to the SensorGridScreen (REQ-UI-2793, REQ-UI-2800.11)
    CompositionLocalProvider(LocalSensorGridHostContext provides hostContext) {
        SensorGridScreen(
            state = chromeState,
            screenMode = screenMode,
            gridActions = gridActions,
            currentLocationFlow = viewModel.banalServiceRepository.currentLocation,
            liveSegments = viewModel.activeLiveSegments,
            selectedFieldForMove = selectedFieldForMove,
            tabToggleActions = tabToggleActions,
            isTabActive = isTabActive,
            activityType = currentActivityType,
            mapStateFlow = viewModel.mapState,
            savedMapCameraStateProvider = savedMapCameraStateProvider,
            onSaveMapCameraState = onSaveMapCameraState
        )
    }

    editingFieldId?.let { fieldId ->
        TrackingTabEditFieldDialogHost(activity, viewModel, tabViewId, currentActivityType, fieldId)
    }
    pendingAddition?.let { params ->
        TrackingTabAddFieldDialogHost(activity, viewModel, tabViewId, currentActivityType, params)
    }
}

@Composable
private fun rememberSensorGridHostContext(
    viewModel: TrackingViewModel,
    trackingModeOverride: TrackingMode?,
    isAutoPausedOverride: Boolean?,
    tuningConfigOverride: TuningConfig?,
    isMapReady: Boolean
): SensorGridHostContext {
    val fieldStateFlowProvider = remember(viewModel) { viewModel::observeFieldState }
    return remember(
        fieldStateFlowProvider,
        trackingModeOverride,
        isAutoPausedOverride,
        tuningConfigOverride,
        isMapReady
    ) {
        SensorGridHostContext(
            fieldStateFlowProvider = fieldStateFlowProvider,
            trackingModeOverride = trackingModeOverride,
            isAutoPausedOverride = isAutoPausedOverride,
            tuningConfigOverride = tuningConfigOverride,
            isMapReady = isMapReady
        )
    }
}

@Composable
private fun TrackingTabGridLifecycleEffects(
    viewModel: TrackingViewModel,
    screenMode: ScreenMode,
    isTabActive: Boolean
) {
    // Sync the local ViewModel screen mode with the parent's mode (ATT-245)
    LaunchedEffect(screenMode) {
        viewModel.updateScreenMode(screenMode)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, isTabActive) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.setUiActive(isTabActive)
            try {
                awaitCancellation()
            } finally {
                viewModel.setUiActive(false)
            }
        }
    }
}

@Composable
private fun rememberTrackingTabToggleActions(
    viewModel: TrackingViewModel,
    onRingBikeBell: () -> Unit
): TabToggleActions = remember(viewModel, onRingBikeBell) {
    object : TabToggleActions {
        override fun onToggleMap(enabled: Boolean) = viewModel.onUpdateShowMap(enabled)
        override fun onToggleElevationProfile(enabled: Boolean) = viewModel.onUpdateShowElevationProfile(enabled)
        override fun onUpdateElevationProfileScope(scope: ElevationProfileScope) =
            viewModel.onUpdateElevationProfileScope(scope)
        override fun onUpdateElevationProfileLookahead(lookaheadMeters: Int) =
            viewModel.onUpdateElevationProfileLookahead(lookaheadMeters)
        override fun onToggleLiveSegments(enabled: Boolean) = viewModel.onUpdateShowLiveSegments(enabled)
        override fun onToggleLiveClimbs(enabled: Boolean) = viewModel.onUpdateShowLiveClimbs(enabled)
        override fun onToggleNavigationHints(enabled: Boolean) = viewModel.onUpdateShowNavigationHints(enabled)
        override fun onToggleLapButton(enabled: Boolean) = viewModel.onUpdateShowLapButton(enabled)
        override fun onToggleBikeBell(enabled: Boolean) = viewModel.onUpdateShowBikeBell(enabled)
        override fun onToggleMmpCurve(enabled: Boolean) = viewModel.onUpdateShowMmpCurve(enabled)
        override fun onUpdateMmpPrReferenceWindow(window: MmpPrReferenceWindow) =
            viewModel.onUpdateMmpPrReferenceWindow(window)
        override fun onToggleRadarLight(enabled: Boolean) = viewModel.onUpdateShowRadarLight(enabled)
        override fun onRingBikeBell() = onRingBikeBell()
    }
}

@Composable
private fun TrackingTabEditFieldDialogHost(
    activity: ComponentActivity,
    viewModel: TrackingViewModel,
    tabViewId: Long,
    currentActivityType: com.atrainingtracker.banalservice.ActivityType,
    fieldId: Long
) {
    // Handle Edit field dialog inside dialog-scoped ViewModelStore (REQ-STB-040.2)
    val dialogOwner = remember(fieldId) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(dialogOwner) {
        onDispose { dialogOwner.viewModelStore.clear() }
    }
    val editViewModel: EditSensorFieldViewModel = viewModel(
        viewModelStoreOwner = dialogOwner,
        factory = EditSensorFieldViewModelFactory(
            application = activity.application,
            trackingViewsRepository = viewModel.trackingViewsRepository,
            banalServiceRepository = viewModel.banalServiceRepository,
            activityType = currentActivityType,
            sensorFieldId = fieldId,
            tabViewId = tabViewId,
            rowNr = -1,
            colNr = -1
        ),
        key = "edit_field_$fieldId"
    )
    EditSensorFieldDialog(
        title = stringResource(R.string.edit_field),
        viewModel = editViewModel,
        onDismissRequest = { viewModel.onDismissEditDialog() }
    )
}

@Composable
private fun TrackingTabAddFieldDialogHost(
    activity: ComponentActivity,
    viewModel: TrackingViewModel,
    tabViewId: Long,
    currentActivityType: com.atrainingtracker.banalservice.ActivityType,
    params: TrackingViewModel.AdditionParams
) {
    val dialogOwner = remember(tabViewId, params.row, params.col) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(dialogOwner) {
        onDispose { dialogOwner.viewModelStore.clear() }
    }
    val addViewModel: EditSensorFieldViewModel = viewModel(
        viewModelStoreOwner = dialogOwner,
        factory = EditSensorFieldViewModelFactory(
            application = activity.application,
            trackingViewsRepository = viewModel.trackingViewsRepository,
            banalServiceRepository = viewModel.banalServiceRepository,
            activityType = currentActivityType,
            sensorFieldId = -1L,
            tabViewId = tabViewId,
            rowNr = params.row,
            colNr = params.col
        ),
        key = "$tabViewId, ${params.row}, ${params.col}"
    )
    EditSensorFieldDialog(
        title = stringResource(R.string.add_sensor),
        viewModel = addViewModel,
        onDismissRequest = { viewModel.onDismissAddition() }
    )
}