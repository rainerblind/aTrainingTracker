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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.batterysaver.BatterySaverController
import com.atrainingtracker.trainingtracker.repositories.DeviceTelemetry
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlNavigation
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingScreen
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SensorSourceDialog
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SensorStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * Isolated top-bar sensor status host (`REQ-UI-2800.12`, `ATT-10681`).
 *
 * Collects strictly [activeSensorsFlow] for the always-visible icon strip and defers collection of
 * 1-Hz [allTelemetryFlow], [currentAltitudeFlow], [sourceMappingFlow], [allDevicesFlow], and
 * [matchedLocationFlow] until the user actually taps a sensor icon to open [SensorSourceDialog].
 * This guarantees `0` header recompositions per 1-Hz tick during steady-state tracking.
 */
@Composable
internal fun TrackingSensorStatusBar(
    activeSensorsFlow: StateFlow<Set<SensorType>>,
    sourceMappingFlow: StateFlow<Map<SensorType, Long>>,
    allTelemetryFlow: StateFlow<List<DeviceTelemetry>>,
    allDevicesFlow: StateFlow<List<DeviceUiData>>,
    currentAltitudeFlow: StateFlow<Double?>,
    matchedLocationFlow: StateFlow<LocationCalibrationStatus?>,
    onDeviceClick: (Long) -> Unit,
    onCalibrateAltitude: (referenceAltitudeMeters: Double, locationName: String?, saveAsKnownLocation: Boolean) -> Unit,
    onMenuClick: () -> Unit,
    onSupporterClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isCompactLandscape: Boolean = false,
    onBarRecomposed: (() -> Unit)? = null,
    observePowerMeterControl: ((Long) -> Flow<PowerMeterControlSnapshot>)? = null,
    onCalibratePowerMeter: ((Long) -> Unit)? = null
) {
    val activeSensors by activeSensorsFlow.collectAsState()
    var selectedSensor by remember { mutableStateOf<SensorType?>(null) }

    if (onBarRecomposed != null) {
        SideEffect { onBarRecomposed() }
    }

    val onIconClick = remember { { type: SensorType -> selectedSensor = type } }
    SensorStatus(
        activeSensors = activeSensors,
        onDeviceClick = onDeviceClick,
        onCalibrateAltitude = onCalibrateAltitude,
        onMenuClick = onMenuClick,
        onSupporterClick = onSupporterClick,
        modifier = modifier,
        isCompactLandscape = isCompactLandscape,
        onSensorIconClick = onIconClick
    )

    selectedSensor?.let { sensor ->
        TrackingSensorSourceDialogHost(
            sensor = sensor,
            sourceMappingFlow = sourceMappingFlow,
            allTelemetryFlow = allTelemetryFlow,
            allDevicesFlow = allDevicesFlow,
            currentAltitudeFlow = currentAltitudeFlow,
            matchedLocationFlow = matchedLocationFlow,
            onDeviceClick = onDeviceClick,
            onCalibrateAltitude = onCalibrateAltitude,
            observePowerMeterControl = observePowerMeterControl,
            onCalibratePowerMeter = onCalibratePowerMeter,
            onDismiss = { selectedSensor = null }
        )
    }
}

@Composable
private fun TrackingSensorSourceDialogHost(
    sensor: SensorType,
    sourceMappingFlow: StateFlow<Map<SensorType, Long>>,
    allTelemetryFlow: StateFlow<List<DeviceTelemetry>>,
    allDevicesFlow: StateFlow<List<DeviceUiData>>,
    currentAltitudeFlow: StateFlow<Double?>,
    matchedLocationFlow: StateFlow<LocationCalibrationStatus?>,
    onDeviceClick: (Long) -> Unit,
    onCalibrateAltitude: (referenceAltitudeMeters: Double, locationName: String?, saveAsKnownLocation: Boolean) -> Unit,
    observePowerMeterControl: ((Long) -> Flow<PowerMeterControlSnapshot>)? = null,
    onCalibratePowerMeter: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sourceMapping by sourceMappingFlow.collectAsState()
    val allTelemetry by allTelemetryFlow.collectAsState()
    val allDevices by allDevicesFlow.collectAsState()
    val currentAltitude by currentAltitudeFlow.collectAsState()
    val matchedLocation by matchedLocationFlow.collectAsState()

    val sourceId = sourceMapping[sensor] ?: -1L
    val sourceDevice = remember(allDevices, sourceId) { allDevices.find { it.id == sourceId } }
    val powerControlFlow = remember(sensor, sourceDevice?.id, sourceDevice?.deviceType, observePowerMeterControl) {
        val isBikePower = sensor == SensorType.POWER && sourceDevice?.deviceType == DeviceType.BIKE_POWER
        if (isBikePower && observePowerMeterControl != null) {
            observePowerMeterControl(sourceDevice.id)
        } else {
            flowOf(null)
        }
    }
    val powerMeterControlSnapshot by powerControlFlow.collectAsState(initial = null)

    SensorSourceDialog(
        sensorType = sensor,
        sourceDevice = sourceDevice,
        allTelemetry = allTelemetry,
        allDevices = allDevices,
        currentAltitude = currentAltitude,
        matchedLocation = matchedLocation,
        onDeviceClick = onDeviceClick,
        onCalibrateAltitude = onCalibrateAltitude,
        powerMeterControlSnapshot = powerMeterControlSnapshot,
        onCalibratePowerMeter = onCalibratePowerMeter,
        onDismiss = onDismiss
    )
}

/**
 * Isolated Page 0 Control tab host so the 12 [ControlTrackingViewModel] flows,
 * [RouteSelectorViewModel.uiState], [ReturnNavigationRepository.navigationState], and
 * [TrackingTabsViewModel.locationCalibrationStatus] never trigger root recompositions of
 * [TrackingTabsScreen] while the athlete is viewing telemetry or map tabs (`REQ-UI-2800.12`).
 */
@Composable
internal fun ControlTabPageContent(
    trackingMode: TrackingMode,
    controlViewModel: ControlTrackingViewModel,
    locationCalibrationStatusFlow: StateFlow<LocationCalibrationStatus?>,
    hasDismissedReliabilityPrompt: Boolean?,
    isExternalModalActive: Boolean,
    onPairSensor: () -> Unit,
    onEditDevice: (Long) -> Unit,
    onShowRecoveryDialog: () -> Unit,
    bottomContent: @Composable ColumnScope.() -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, controlViewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controlViewModel.navigationEvent.collect { navigation ->
                when (navigation) {
                    is ControlNavigation.ToEditDevice -> onEditDevice(navigation.deviceId)
                    is ControlNavigation.ShowRecoveryDialog -> onShowRecoveryDialog()
                }
            }
        }
    }

    val searchingFor by controlViewModel.searchingForDevice.collectAsState()
    val devices by controlViewModel.remoteDevices.collectAsState()
    val bSportType by controlViewModel.bSportType.collectAsState()
    val isUserSportLocked by controlViewModel.isUserSportLocked.collectAsState()
    val subSportsByBaseSport by controlViewModel.subSportsByBaseSport.collectAsState()
    val activeSportTypeId by controlViewModel.activeSportTypeId.collectAsState()
    val explicitUserSportTypeId by controlViewModel.explicitUserSportTypeId.collectAsState()
    val hasPairedRemoteDevices by controlViewModel.hasPairedRemoteDevices.collectAsState()
    val hasPairedBluetoothSensors by controlViewModel.hasPairedBluetoothSensors.collectAsState()
    val hasPairedLocationSensors by controlViewModel.hasPairedLocationSensors.collectAsState()
    val finishedWorkoutCount by controlViewModel.finishedWorkoutCount.collectAsState()
    val isStoppingWorkout by remember(controlViewModel) {
        com.atrainingtracker.trainingtracker.repositories.safeBooleanStateFlow(controlViewModel.isStoppingWorkout)
    }.collectAsState()
    val locationCalibrationStatus by locationCalibrationStatusFlow.collectAsState()

    ControlTrackingScreen(
        trackingMode = trackingMode,
        isStopping = isStoppingWorkout,
        searchingFor = searchingFor,
        devices = devices,
        currentSport = bSportType,
        isUserSportLocked = isUserSportLocked,
        subSportsByBaseSport = subSportsByBaseSport,
        activeSportTypeId = activeSportTypeId,
        explicitUserSportTypeId = explicitUserSportTypeId,
        onSearch = { controlViewModel.onSearchClicked() },
        onDeviceClick = { controlViewModel.onDeviceClicked(it) },
        onSportSelected = { controlViewModel.setSport(it) },
        onDetailedSportSelected = { controlViewModel.selectDetailedSport(it) },
        onStart = { controlViewModel.onStartTracking() },
        onPause = { controlViewModel.onPauseTracking() },
        onResume = { controlViewModel.onResumeTracking() },
        onStop = { controlViewModel.onStopTracking() },
        showResearchButton = hasPairedRemoteDevices,
        hasPairedBluetoothSensors = hasPairedBluetoothSensors,
        hasActiveLocationSensor = hasPairedLocationSensors,
        finishedWorkoutCount = finishedWorkoutCount,
        hasDismissedBackgroundReliabilityPrompt = hasDismissedReliabilityPrompt,
        onDismissBackgroundReliabilityPrompt = { controlViewModel.dismissBackgroundReliabilityPrompt() },
        isExternalModalActive = isExternalModalActive,
        locationCalibrationStatus = locationCalibrationStatus,
        onPairSensor = onPairSensor,
        onLocationPermissionGranted = { controlViewModel.checkOrInitializeLocationDevices() },
        bottomContent = bottomContent
    )
}

/**
 * Observes 1-Hz turn-by-turn navigation state transitions inside [LaunchedEffect] to trigger
 * [BatterySaverController.onWakeupEvent] without recomposing root [TrackingTabsScreen] (`REQ-UI-2800.11`).
 */
@Composable
internal fun ObserveNavigationWakeup(
    navigationStateFlow: StateFlow<TurnNavigationState>,
    batterySaverController: BatterySaverController
) {
    LaunchedEffect(navigationStateFlow, batterySaverController) {
        var lastTurnApproaching = false
        var lastOffRoute = false
        navigationStateFlow.collect { navState ->
            val turnNewlyApproaching = !lastTurnApproaching && navState.isApproaching
            val newlyOffRoute = !lastOffRoute && navState.isOffRoute
            if (turnNewlyApproaching || newlyOffRoute) {
                batterySaverController.onWakeupEvent()
            }
            lastTurnApproaching = navState.isApproaching
            lastOffRoute = navState.isOffRoute
        }
    }
}
