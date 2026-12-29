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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.monetization.findActivity
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.DeviceLocalPermissionPrefs
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.PostWorkoutReliabilityBannerHost
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.openAppPermissionSettings
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.resolveNextStartPermissionStep
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

@Suppress("LongMethod", "CyclomaticComplexMethod")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ControlTrackingScreen(
    trackingMode: TrackingMode,
    isStopping: Boolean = false,
    searchingFor: String?,
    devices: List<RemoteDeviceUIData>,
    currentSport: BSportType,
    isUserSportLocked: Boolean = false,
    subSports: List<SimpleSportTypeInfo> = emptyList(),
    subSportsByBaseSport: Map<BSportType, List<SimpleSportTypeInfo>> = emptyMap(),
    activeSportTypeId: Long? = null,
    explicitUserSportTypeId: Long? = null,
    onSearch: () -> Unit,
    onDeviceClick: (RemoteDeviceUIData) -> Unit,
    onSportSelected: (BSportType) -> Unit,
    onDetailedSportSelected: (Long) -> Unit = {},
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    showResearchButton: Boolean = true,
    hasPairedBluetoothSensors: Boolean = false,
    hasActiveLocationSensor: Boolean = true,
    finishedWorkoutCount: Int = 0,
    hasDismissedBackgroundReliabilityPrompt: Boolean? = null,
    onDismissBackgroundReliabilityPrompt: () -> Unit = {},
    isExternalModalActive: Boolean = false,
    locationCalibrationStatus: com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LocationCalibrationStatus? = null,
    modifier: Modifier = Modifier,
    onPairSensor: () -> Unit = {},
    onLocationPermissionGranted: () -> Unit = {},
    bottomContent: @Composable ColumnScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    val checkHasLocation = {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    val checkIsCoarseOnly = {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    val checkHasNotification = {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    val checkHasBluetoothConnect = {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    val checkHasBluetoothScan = {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_SCAN
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    val checkIsIgnoringBatteryOptimizations = {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } else {
            true
        }
    }

    var hasLocationPermission by remember {
        mutableStateOf(checkHasLocation())
    }
    var isCoarseOnly by remember {
        mutableStateOf(checkIsCoarseOnly())
    }
    var hasNotificationPermission by remember {
        mutableStateOf(checkHasNotification())
    }
    var hasBluetoothPermission by remember {
        mutableStateOf(checkHasBluetoothConnect())
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(checkIsIgnoringBatteryOptimizations())
    }
    var isNotificationDismissed by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    var isBluetoothDismissed by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }

    var rationaleStep by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(RationaleStep.NONE)
    }
    var isPermanentlyDenied by remember { mutableStateOf(false) }

    val proceedAfterPermissions: () -> Unit = {
        val nextStep = resolveNextStartPermissionStep(
            hasActiveLocationSensor = hasActiveLocationSensor,
            hasFineLocation = checkHasLocation(),
            hasNotification = checkHasNotification(),
            isNotificationDismissed = isNotificationDismissed,
            hasPairedBluetoothSensors = hasPairedBluetoothSensors,
            hasBluetoothConnect = checkHasBluetoothConnect(),
            isBluetoothDismissed = isBluetoothDismissed
        )
        when (nextStep) {
            RationaleStep.FOREGROUND -> {
                val hasRequestedForeground = DeviceLocalPermissionPrefs.hasRequestedForegroundLocation(context)
                val activity = context.findActivity()
                isCoarseOnly = checkIsCoarseOnly()
                if (activity != null && hasRequestedForeground) {
                    val showRationale = androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                        activity,
                        android.Manifest.permission.ACCESS_FINE_LOCATION
                    )
                    isPermanentlyDenied = !showRationale && !hasLocationPermission
                } else {
                    isPermanentlyDenied = false
                }
                rationaleStep = RationaleStep.FOREGROUND
            }
            RationaleStep.NOTIFICATION -> {
                isPermanentlyDenied = false
                rationaleStep = RationaleStep.NOTIFICATION
            }
            RationaleStep.BLUETOOTH -> {
                isPermanentlyDenied = false
                rationaleStep = RationaleStep.BLUETOOTH
            }
            RationaleStep.NONE,
            RationaleStep.BACKGROUND_LOCATION,
            RationaleStep.BATTERY_OPTIMIZATION -> {
                isPermanentlyDenied = false
                rationaleStep = RationaleStep.NONE
                onStart()
            }
        }
    }

    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
        val fineGranted = results[android.Manifest.permission.ACCESS_FINE_LOCATION] == true
        hasLocationPermission = fineGranted
        isCoarseOnly = checkIsCoarseOnly()
        if (fineGranted) {
            isPermanentlyDenied = false
            onLocationPermissionGranted()
            proceedAfterPermissions()
        } else {
            val activity = context.findActivity()
            if (activity != null) {
                val showRationale = androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    android.Manifest.permission.ACCESS_FINE_LOCATION
                )
                isPermanentlyDenied = !showRationale
            }
        }
    }

    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        val hasNotif = granted || checkHasNotification()
        hasNotificationPermission = hasNotif
        if (!hasNotif) {
            isNotificationDismissed = true
        }
        proceedAfterPermissions()
    }

    val bluetoothPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val hasBt = (results[android.Manifest.permission.BLUETOOTH_CONNECT] == true) || checkHasBluetoothConnect()
        hasBluetoothPermission = hasBt
        if (!hasBt) {
            isBluetoothDismissed = true
        }
        proceedAfterPermissions()
    }

    val bluetoothScanPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (checkHasBluetoothScan()) {
            onSearch()
        }
    }

    val handleSearchClick = {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && !checkHasBluetoothScan()) {
            LauncherIconManager.notifyExternalNavigationLaunched()
            bluetoothScanPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.BLUETOOTH_CONNECT,
                    android.Manifest.permission.BLUETOOTH_SCAN
                )
            )
        } else {
            onSearch()
        }
    }

    // Observe lifecycle changes to re-check when user returns to the app (e.g. from Settings)
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val permitted = checkHasLocation()
                hasLocationPermission = permitted
                isCoarseOnly = checkIsCoarseOnly()
                hasNotificationPermission = checkHasNotification()
                hasBluetoothPermission = checkHasBluetoothConnect()
                isIgnoringBatteryOptimizations = checkIsIgnoringBatteryOptimizations()
                if (permitted) {
                    onLocationPermissionGranted()
                }
                if (permitted && rationaleStep == RationaleStep.FOREGROUND) {
                    isPermanentlyDenied = false
                    proceedAfterPermissions()
                } else if (hasNotificationPermission && rationaleStep == RationaleStep.NOTIFICATION) {
                    isPermanentlyDenied = false
                    proceedAfterPermissions()
                } else if (hasBluetoothPermission && rationaleStep == RationaleStep.BLUETOOTH) {
                    isPermanentlyDenied = false
                    proceedAfterPermissions()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val handleStartClick = {
        proceedAfterPermissions()
    }

    // Scrollable container with min-height matching viewport prevents bottomContent (RouteSelectionButton)
    // and SportTypeSelector from being crushed to zero-height (0, 0, 0, 0) bounds when stacked banners
    // or compact viewports exceed available height (ATT-9364), while preserving centered layout when space allows.
    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top section: calibration badge, battery warning, search area, sensor header
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LocationCalibrationBadge(
                        status = locationCalibrationStatus,
                        modifier = if (locationCalibrationStatus != null) Modifier.padding(bottom = 8.dp) else Modifier
                    )

                    PostWorkoutReliabilityBannerHost(
                        finishedWorkoutCount = finishedWorkoutCount,
                        hasDismissedPrompt = hasDismissedBackgroundReliabilityPrompt,
                        isExternalModalActive = isExternalModalActive,
                        onDismissPersist = onDismissBackgroundReliabilityPrompt,
                        visibleBottomSpacing = 8.dp
                    )

                    // Status banner when actively searching for sensors (REQ-UI-301, ATT-2479)
                    SearchArea(
                        searchingFor = searchingFor
                    )

                    // Sensor header section: RemoteDevices and ResearchButton with symmetrical centering (REQ-UI-301, REQ-UI-313, ATT-2791)
                    if (devices.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (showResearchButton) {
                                ResearchButton(
                                    isEnabled = searchingFor == null,
                                    onClick = handleSearchClick
                                )
                            }
                            RemoteDevices(
                                devices = devices,
                                onDeviceClick = onDeviceClick,
                                modifier = Modifier.weight(1f)
                            )
                            if (showResearchButton) {
                                // Symmetrical balancing anchor matching ResearchButton width to mathematically center RemoteDevices (REQ-UI-313)
                                Box(
                                    modifier = Modifier
                                        .alpha(0f)
                                        .clearAndSetSemantics { }
                                ) {
                                    ResearchButton(
                                        isEnabled = false,
                                        onClick = {}
                                    )
                                }
                            }
                        }
                    } else if (showResearchButton) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ResearchButton(
                                isEnabled = searchingFor == null,
                                onClick = handleSearchClick
                            )
                        }
                    } else if (searchingFor == null) {
                        // Onboarding button when 0 sensors paired and not searching (REQ-SEN-020, ATT-4051)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onPairSensor,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.onboarding_pair_sensor_action))
                            }
                        }
                    }
                }

                // Center section: Large Control Buttons (Start/Pause/Stop) + Sport Selection
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ControlTrackingButton(
                        modifier = Modifier.fillMaxWidth(),
                        mode = trackingMode,
                        isStopping = isStopping,
                        enabled = true,
                        hasPermissionWarning = (hasActiveLocationSensor && !hasLocationPermission) ||
                            (hasPairedBluetoothSensors && !hasBluetoothPermission) ||
                            (finishedWorkoutCount >= 1 && !isIgnoringBatteryOptimizations),
                        onStart = handleStartClick,
                        onPause = onPause,
                        onResume = onResume,
                        onStop = onStop
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Sport Selection
                    SportTypeSelector(
                        currentSport = currentSport,
                        isUserSportLocked = isUserSportLocked,
                        subSports = subSports,
                        subSportsByBaseSport = subSportsByBaseSport,
                        activeSportTypeId = activeSportTypeId,
                        explicitUserSportTypeId = explicitUserSportTypeId,
                        onSportSelected = onSportSelected,
                        onDetailedSportSelected = onDetailedSportSelected
                    )
                }

                // Bottom section: Flexible bottom content slot (e.g. Route Selection in ATT-2458)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    bottomContent()
                }
            }
        }
    }

    // Material 3 Permission Rationale Sheet (REQ-PRI-003, ATT-2075)
    if (rationaleStep != RationaleStep.NONE) {
        val permissionsToRequest = remember {
            arrayOf(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }

        val rationaleType = when (rationaleStep) {
            RationaleStep.FOREGROUND -> RationaleType.FOREGROUND
            RationaleStep.NOTIFICATION -> RationaleType.NOTIFICATION
            RationaleStep.BLUETOOTH -> RationaleType.BLUETOOTH
            RationaleStep.BACKGROUND_LOCATION -> RationaleType.BACKGROUND_LOCATION
            RationaleStep.BATTERY_OPTIMIZATION -> RationaleType.BATTERY_OPTIMIZATION
            RationaleStep.NONE -> RationaleType.FOREGROUND
        }

        val openSettingsAction = {
            openAppPermissionSettings(context)
            rationaleStep = RationaleStep.NONE
        }

        PermissionRationaleSheet(
            rationaleType = rationaleType,
            isPermanentlyDenied = isPermanentlyDenied,
            isCoarseOnly = isCoarseOnly,
            showBluetoothRationaleCard = hasPairedBluetoothSensors,
            onContinue = {
                when (rationaleStep) {
                    RationaleStep.FOREGROUND -> {
                        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
                        LauncherIconManager.notifyExternalNavigationLaunched()
                        permissionLauncher.launch(permissionsToRequest)
                    }
                    RationaleStep.NOTIFICATION -> {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            proceedAfterPermissions()
                        }
                    }
                    RationaleStep.BLUETOOTH -> {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            bluetoothPermissionLauncher.launch(
                                arrayOf(
                                    android.Manifest.permission.BLUETOOTH_CONNECT,
                                    android.Manifest.permission.BLUETOOTH_SCAN
                                )
                            )
                        } else {
                            proceedAfterPermissions()
                        }
                    }
                    else -> {
                        rationaleStep = RationaleStep.NONE
                        onStart()
                    }
                }
            },
            onOpenSettings = openSettingsAction,
            onDismissRequest = {
                when (rationaleStep) {
                    RationaleStep.FOREGROUND -> {
                        rationaleStep = RationaleStep.NONE
                    }
                    RationaleStep.NOTIFICATION -> {
                        isNotificationDismissed = true
                        proceedAfterPermissions()
                    }
                    RationaleStep.BLUETOOTH -> {
                        isBluetoothDismissed = true
                        proceedAfterPermissions()
                    }
                    else -> {
                        rationaleStep = RationaleStep.NONE
                    }
                }
            }
        )
    }
}

/**
 * Step states for progressive Just-in-Time permission and power setup flow (REQ-PRI-003, ATT-2075).
 */
enum class RationaleStep {
    NONE,
    FOREGROUND,
    NOTIFICATION,
    BLUETOOTH,
    BACKGROUND_LOCATION,
    BATTERY_OPTIMIZATION
}

/**
 * Fail-safe battery optimization intent launcher with 3-tier fallback cascading (ATT-2075).
 */
fun launchBatteryOptimizationIntent(context: android.content.Context) {
    LauncherIconManager.notifyExternalNavigationLaunched()
    try {
        val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = android.net.Uri.parse("package:${context.packageName}")
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            val fallback = android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            context.startActivity(fallback)
        } catch (e2: Exception) {
            try {
                val details = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(details)
            } catch (e3: Exception) {
                LauncherIconManager.clearExternalNavigationSuppressionIfInitialized()
            }
        }
    }
}

// --- Previews ---

@Preview(showBackground = true, name = "Light Mode - Searching")
@Preview(
    showBackground = true,
    name = "Dark Mode - Searching",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingScreenSearching() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingScreen(
                trackingMode = TrackingMode.READY,
                searchingFor = "my spd",
                devices = listOf(RemoteDeviceUIData(1, deviceType = DeviceType.HRM, name = "Polar H10", R.drawable.hr)),
                currentSport = BSportType.RUN,
                onSearch = {}, onDeviceClick = {}, onSportSelected = {},
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Not Searching")
@Preview(
    showBackground = true,
    name = "Dark Mode - Not Searching",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingScreen() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingScreen(
                trackingMode = TrackingMode.READY,
                searchingFor = null,
                devices = listOf(RemoteDeviceUIData(1, deviceType = DeviceType.HRM, name = "Polar H10", R.drawable.hr)),
                currentSport = BSportType.RUN,
                onSearch = {}, onDeviceClick = {}, onSportSelected = {},
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - No Remote Devices (Hidden Suchen)")
@Preview(
    showBackground = true,
    name = "Dark Mode - No Remote Devices (Hidden Suchen)",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingScreenNoRemoteDevices() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingScreen(
                trackingMode = TrackingMode.READY,
                searchingFor = null,
                devices = emptyList(),
                currentSport = BSportType.RUN,
                onSearch = {}, onDeviceClick = {}, onSportSelected = {},
                onStart = {}, onPause = {}, onResume = {}, onStop = {},
                showResearchButton = false
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Multiple Remote Devices")
@Preview(
    showBackground = true,
    name = "Dark Mode - Multiple Remote Devices",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingScreenMultiDevices() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingScreen(
                trackingMode = TrackingMode.READY,
                searchingFor = null,
                devices = listOf(
                    RemoteDeviceUIData(1, deviceType = DeviceType.HRM, name = "Polar H10", R.drawable.hr),
                    RemoteDeviceUIData(2, deviceType = DeviceType.BIKE_SPEED, name = "Speed", R.drawable.bt_bike_spd),
                    RemoteDeviceUIData(3, deviceType = DeviceType.BIKE_CADENCE, name = "Cadence", R.drawable.bt_bike_cad),
                    RemoteDeviceUIData(4, deviceType = DeviceType.BIKE_POWER, name = "Power", R.drawable.bt_bike_pwr),
                    RemoteDeviceUIData(5, deviceType = DeviceType.RUN_SPEED, name = "Footpod", R.drawable.run_spd),
                    RemoteDeviceUIData(6, deviceType = DeviceType.BIKE_SPEED_AND_CADENCE, name = "Combo", R.drawable.bt_bike_speed_and_cadence)
                ),
                currentSport = BSportType.BIKE,
                onSearch = {}, onDeviceClick = {}, onSportSelected = {},
                onStart = {}, onPause = {}, onResume = {}, onStop = {},
                showResearchButton = true
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Single Remote Device (Centered)")
@Preview(
    showBackground = true,
    name = "Dark Mode - Single Remote Device (Centered)",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingScreenSingleDevice() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingScreen(
                trackingMode = TrackingMode.READY,
                searchingFor = null,
                devices = listOf(
                    RemoteDeviceUIData(1, deviceType = DeviceType.BIKE_CADENCE, name = "cad", R.drawable.bt_bike_cad)
                ),
                currentSport = BSportType.BIKE,
                onSearch = {}, onDeviceClick = {}, onSportSelected = {},
                onStart = {}, onPause = {}, onResume = {}, onStop = {},
                showResearchButton = true
            )
        }
    }
}
