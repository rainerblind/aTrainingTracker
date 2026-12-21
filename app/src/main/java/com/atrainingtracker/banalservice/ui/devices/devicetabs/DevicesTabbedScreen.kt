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
 * along with this program.  See the file LICENSE for more details.
 */

package com.atrainingtracker.banalservice.ui.devices.devicetabs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.helpers.UIHelper
import com.atrainingtracker.banalservice.ui.devices.DeviceTypeSelectionDialog
import com.atrainingtracker.banalservice.ui.devices.PairingProtocolBottomSheet
import com.atrainingtracker.banalservice.ui.devices.devicelist.*
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.polar.PolarPmdStreamWarningEffect
import com.atrainingtracker.banalservice.ui.devices.radar.RadarV2BondingPromptOverlay
import com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceDialog
import androidx.compose.foundation.rememberScrollState
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterActionButton
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentSportSensorMatrix
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentViewModel
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterOfferSelector
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialog
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.ui.devices.ant.AntServicesStatusSheet
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.launch

@Composable
fun DevicesTabbedScreen(
    tabViewModel: DevicesTabbedViewModel,
    listViewModel: DeviceListViewModel = viewModel(),
    equipmentViewModel: EquipmentViewModel = viewModel(),
    initialTab: Int = 0,
    onCheckAntInstallation: () -> Unit = {},
    onNavigateToZones: ((initialTab: Int, promptReason: String?) -> Unit)? = null,
    onNavigateToSupporter: ((planId: String?) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(listViewModel) {
        listViewModel.zoneNavigationEvent.collect { event ->
            onNavigateToZones?.invoke(event.initialTab, event.promptReason)
        }
    }
    val uiState by tabViewModel.uiState.observeAsState()
    val isSearchingForNewDevices by tabViewModel.isSearchingForNewDevices.collectAsState()
    val scanningProtocol by tabViewModel.scanningProtocol.collectAsState()
    val scanningDeviceType by tabViewModel.scanningDeviceType.collectAsState()
    val filterCriteria by tabViewModel.filterCriteria.collectAsState()
    val sortOrder by tabViewModel.sortOrder.collectAsState()
    val zonePrompt by tabViewModel.zonePromptState.collectAsState()
    
    val protocol = tabViewModel.protocol
    var showDeleteConfirmFor by remember { mutableStateOf<DeviceUiData?>(null) }
    var editingDeviceId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Long?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showProtocolSheet by remember { mutableStateOf(false) }
    var showFilterSheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedPairingProtocol by remember { mutableStateOf<Protocol?>(null) }
    var pendingPairingProtocol by remember { mutableStateOf<Protocol?>(null) }
    var showAntStatusSheet by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val appContext = context.applicationContext
    val checkHasBluetoothScan = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    var hasBluetoothScanPermission by remember {
        mutableStateOf(checkHasBluetoothScan())
    }

    val bluetoothScanLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val granted = checkHasBluetoothScan()
        hasBluetoothScanPermission = granted
        if (granted) {
            tabViewModel.startSearching()
            pendingPairingProtocol?.let { protocolToPair ->
                pendingPairingProtocol = null
                selectedPairingProtocol = protocolToPair
            }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                listViewModel.checkDowngradeReconciliation()
                val granted = checkHasBluetoothScan()
                hasBluetoothScanPermission = granted
                if (granted) {
                    tabViewModel.startSearching()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val chipsRowHeight = if (filterCriteria.isNotEmpty) 40.dp else 0.dp
    val showScanWarningBanner = !hasBluetoothScanPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val bannerHeight = if (showScanWarningBanner) 56.dp else 0.dp
    val appBarMaxHeightPx = with(density) { (statusBarHeight + LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT + chipsRowHeight + bannerHeight).roundToPx() }
    
    val connection = remember(appBarMaxHeightPx) {
        CollapsingAppBarNestedScrollConnection(appBarMaxHeightPx)
    }

    val bikes by equipmentViewModel.bikes.collectAsState()
    val shoes by equipmentViewModel.shoes.collectAsState()
    val bikeSensors by equipmentViewModel.bikeSensors.collectAsState()
    val shoeSensors by equipmentViewModel.shoeSensors.collectAsState()

    val availableListState = rememberLazyListState()
    val pairedListState = rememberLazyListState()
    val allKnownListState = rememberLazyListState()
    val bikesListState = rememberLazyListState()
    val shoesListState = rememberLazyListState()
    val bikesHorizontalScrollState = rememberScrollState()
    val shoesHorizontalScrollState = rememberScrollState()

    val snackbarHostState = remember { SnackbarHostState() }
    PolarPmdStreamWarningEffect(snackbarHostState)
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(tabViewModel) {
        tabViewModel.newDeviceDiscoveredEvent.collect { deviceName ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            availableListState.animateScrollToItem(0)
            snackbarHostState.showSnackbar(
                message = appContext.getString(R.string.devices_new_sensor_discovered, deviceName),
                duration = SnackbarDuration.Short
            )
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        when (val state = uiState) {
            is UiState.DisplayingTabs -> {
                val deviceType = state.deviceType
                val tabs = remember(protocol, deviceType) {
                    listOf(
                        DeviceFilterSpec(DeviceFilterType.CONNECTED, protocol, deviceType),
                        DeviceFilterSpec(DeviceFilterType.PAIRED, protocol, deviceType),
                        DeviceFilterSpec(DeviceFilterType.ALL_KNOWN, protocol, deviceType)
                    )
                }
                val tabTitles = listOf(
                    stringResource(R.string.devices_tab_available),
                    stringResource(R.string.devices_tab_paired),
                    stringResource(R.string.devices_tab_known),
                    stringResource(R.string.devices_tab_bikes),
                    stringResource(R.string.devices_tab_shoes)
                )
                
                val pagerState = rememberPagerState(initialPage = initialTab) { tabTitles.size }
                val scope = rememberCoroutineScope()

                Box(Modifier.nestedScroll(connection)) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = true,
                        verticalAlignment = Alignment.Top,
                        beyondViewportPageCount = 2
                    ) { page ->
                        when (page) {
                            0 -> DeviceListScreen(
                                viewModel = listViewModel,
                                filterSpec = tabs[0],
                                isSearchingForNewDevices = isSearchingForNewDevices,
                                scanningProtocol = scanningProtocol,
                                scanningDeviceType = scanningDeviceType,
                                onDeviceSelected = { editingDeviceId = it },
                                onDeleteDevice = { showDeleteConfirmFor = it },
                                scrollState = availableListState,
                                appBarOffsetPx = connection.appBarOffset,
                                headerHeightPx = appBarMaxHeightPx.toFloat(),
                                onCheckAntInstallation = { showAntStatusSheet = true },
                                filterCriteria = filterCriteria,
                                sortOrder = sortOrder,
                                onScanForSensors = { showProtocolSheet = true }
                            )
                            1 -> DeviceListScreen(
                                viewModel = listViewModel,
                                filterSpec = tabs[1],
                                isSearchingForNewDevices = false,
                                onDeviceSelected = { editingDeviceId = it },
                                onDeleteDevice = { showDeleteConfirmFor = it },
                                scrollState = pairedListState,
                                appBarOffsetPx = connection.appBarOffset,
                                headerHeightPx = appBarMaxHeightPx.toFloat(),
                                onCheckAntInstallation = { showAntStatusSheet = true },
                                filterCriteria = filterCriteria,
                                sortOrder = sortOrder,
                                onScanForSensors = { showProtocolSheet = true }
                            )
                            2 -> DeviceListScreen(
                                viewModel = listViewModel,
                                filterSpec = tabs[2],
                                isSearchingForNewDevices = false,
                                onDeviceSelected = { editingDeviceId = it },
                                onDeleteDevice = { showDeleteConfirmFor = it },
                                scrollState = allKnownListState,
                                appBarOffsetPx = connection.appBarOffset,
                                headerHeightPx = appBarMaxHeightPx.toFloat(),
                                onCheckAntInstallation = { showAntStatusSheet = true },
                                filterCriteria = filterCriteria,
                                sortOrder = sortOrder,
                                onScanForSensors = { showProtocolSheet = true }
                            )
                            3 -> EquipmentSportSensorMatrix(
                                items = bikes,
                                sensors = bikeSensors,
                                isBike = true,
                                onToggleLink = { eqId, sId, isLinked ->
                                    equipmentViewModel.setSensorLink(eqId, sId, isLinked)
                                },
                                onSetWheelPosition = { eqId, sId, position, isLinked ->
                                    equipmentViewModel.setWheelSensorLink(eqId, sId, position, isLinked)
                                },
                                appBarOffsetPx = connection.appBarOffset,
                                headerHeightPx = appBarMaxHeightPx.toFloat(),
                                scrollState = bikesListState,
                                horizontalScrollState = bikesHorizontalScrollState,
                                emptyEquipmentMessage = stringResource(R.string.equipment_no_bikes),
                                emptySensorsMessage = stringResource(R.string.equipment_matrix_no_bike_sensors)
                            )
                            4 -> EquipmentSportSensorMatrix(
                                items = shoes,
                                sensors = shoeSensors,
                                isBike = false,
                                onToggleLink = { eqId, sId, isLinked ->
                                    equipmentViewModel.setSensorLink(eqId, sId, isLinked)
                                },
                                appBarOffsetPx = connection.appBarOffset,
                                headerHeightPx = appBarMaxHeightPx.toFloat(),
                                scrollState = shoesListState,
                                horizontalScrollState = shoesHorizontalScrollState,
                                emptyEquipmentMessage = stringResource(R.string.equipment_no_shoes),
                                emptySensorsMessage = stringResource(R.string.equipment_matrix_no_shoe_sensors)
                            )
                        }
                    }

                    // --- HEADER ---
                    Surface(
                        modifier = Modifier.offset { IntOffset(0, connection.appBarOffset) },
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Column {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                                        .padding(start = 4.dp, end = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (onBackClick != null) {
                                            IconButton(onClick = onBackClick) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                    contentDescription = stringResource(R.string.back),
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        } else if (onMenuClick != null) {
                                            IconButton(onClick = onMenuClick) {
                                                Icon(
                                                    imageVector = Icons.Default.Menu,
                                                    contentDescription = stringResource(R.string.navigation_drawer_open),
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }

                                        // 1. Icon (Protocol or Device Type)
                                        val headerIcon = when {
                                            deviceType != DeviceType.ALL -> com.atrainingtracker.banalservice.ui.devices.devicedata.getIconId(deviceType, protocol)
                                            protocol != Protocol.ALL -> protocol.iconId
                                            else -> null
                                        }

                                        if (headerIcon != null) {
                                            val headerIconSize = if (protocol == Protocol.ANT_PLUS) 28.dp else 32.dp
                                            Icon(
                                                painter = painterResource(id = headerIcon),
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .size(headerIconSize)
                                                    .clip(RoundedCornerShape(4.dp)),
                                                tint = Color.Unspecified
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                        }

                                        // 2. Title Logic
                                        val title = when {
                                            deviceType != DeviceType.ALL -> {
                                                stringResource(R.string.devices_sensors_title)
                                            }
                                            else -> stringResource(R.string.devices_all_sensors)
                                        }

                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = if (headerIcon == null) Modifier.padding(start = 4.dp) else Modifier
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        // Sort Action Button & Dropdown Menu (Only shown on sensor tabs 0..2)
                                        if (pagerState.currentPage < 3) {
                                            var showSortMenu by remember { mutableStateOf(false) }

                                            Box {
                                                IconButton(
                                                    onClick = { showSortMenu = true },
                                                    modifier = Modifier.testTag("devices_sort_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                                        contentDescription = stringResource(R.string.sort),
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }

                                                DropdownMenu(
                                                    containerColor = MaterialTheme.colorScheme.surface,
                                                    expanded = showSortMenu,
                                                    onDismissRequest = { showSortMenu = false }
                                                ) {
                                                    DeviceSortOrder.entries.forEach { order ->
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = stringResource(order.labelResId),
                                                                    color = MaterialTheme.colorScheme.onSurface
                                                                )
                                                            },
                                                            onClick = {
                                                                tabViewModel.setSortOrder(order)
                                                                showSortMenu = false
                                                            },
                                                            leadingIcon = {
                                                                if (sortOrder == order) {
                                                                    Icon(
                                                                        imageVector = Icons.Default.Check,
                                                                        contentDescription = null,
                                                                        tint = MaterialTheme.colorScheme.onSurface
                                                                    )
                                                                }
                                                            },
                                                            modifier = Modifier.testTag("devices_sort_${order.name.lowercase()}")
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        FilterActionButton(
                                            onClick = { showFilterSheet = true },
                                            isFilterActive = filterCriteria.isNotEmpty,
                                            activeFilterCount = filterCriteria.activeFilterCount
                                        )

                                        // Modern Options Menu (Only shown for ANT+ troubleshooting)
                                        if (protocol == Protocol.ANT_PLUS || protocol == Protocol.ALL) {
                                            Box {
                                                IconButton(onClick = { menuExpanded = true }) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = stringResource(R.string.devices_settings_header),
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                                DropdownMenu(
                                                    expanded = menuExpanded,
                                                    onDismissRequest = { menuExpanded = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.check_ANT_installation)) },
                                                        onClick = {
                                                            menuExpanded = false
                                                            showAntStatusSheet = true
                                                            onCheckAntInstallation()
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            PrimaryScrollableTabRow(
                                selectedTabIndex = pagerState.currentPage,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                divider = {}
                            ) {
                                tabTitles.forEachIndexed { index, title ->
                                    val isMatrixTab = index == 3 || index == 4
                                    Tab(
                                        selected = pagerState.currentPage == index,
                                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                        text = {
                                            if (isMatrixTab) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Link,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                        tint = LocalContentColor.current
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(title)
                                                }
                                            } else {
                                                Text(title)
                                            }
                                        }
                                    )
                                }
                            }

                            // Active Filter Chips Strip
                            if (pagerState.currentPage < 3 && filterCriteria.isNotEmpty) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ActiveDeviceFilterChipsRow(
                                        criteria = filterCriteria,
                                        onRemoveProtocol = { tabViewModel.updateFilterCriteria(filterCriteria.copy(protocol = null)) },
                                        onRemoveDeviceType = { type -> tabViewModel.updateFilterCriteria(filterCriteria.copy(deviceTypes = filterCriteria.deviceTypes - type)) },
                                        onRemoveBatteryFilter = { tabViewModel.updateFilterCriteria(filterCriteria.copy(batteryFilter = BatteryFilter.ALL)) },
                                        onClearAll = { tabViewModel.clearFilterCriteria() }
                                    )
                                }
                            }

                            // Bluetooth Scan Permission Warning Banner (ATT-3998 / REQ-PRI-006)
                            if (showScanWarningBanner) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.bluetooth_permission_scan_required),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Button(
                                            onClick = {
                                                LauncherIconManager.notifyExternalNavigationLaunched()
                                                bluetoothScanLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.BLUETOOTH_SCAN,
                                                        Manifest.permission.BLUETOOTH_CONNECT
                                                    )
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.error,
                                                contentColor = MaterialTheme.colorScheme.onError
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.grant_permission),
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // --- PAIRING FAB (ATT-2189) ---
                    FloatingActionButton(
                        onClick = { showProtocolSheet = true },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp)
                            .navigationBarsPadding(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.devices_pair_sensor)
                        )
                    }

                    // --- PERSISTENT RADAR V2 BONDING PROMPT (REQ-CON-061.3 / ATT-9813) ---
                    RadarV2BondingPromptOverlay(
                        isAllowedToShow = true,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 80.dp)
                            .navigationBarsPadding()
                    )

                    // --- DISCOVERY SNACKBAR HOST (ATT-3099) ---
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 80.dp)
                            .navigationBarsPadding()
                    )
                }
                
                // Screen lifecycle cleanup: stop search and dismiss pairing sheets when leaving screen
                DisposableEffect(Unit) {
                    onDispose {
                        tabViewModel.stopSearching()
                        showProtocolSheet = false
                        selectedPairingProtocol = null
                    }
                }

                // Reactively start searching whenever scan permission is granted
                LaunchedEffect(hasBluetoothScanPermission) {
                    if (hasBluetoothScanPermission) {
                        tabViewModel.startSearching()
                    }
                }

                // Pairing Protocol Bottom Sheet (ATT-2189)
                if (showProtocolSheet) {
                    PairingProtocolBottomSheet(
                        onProtocolSelected = { selectedProtocol ->
                            showProtocolSheet = false
                            if (selectedProtocol == Protocol.BLUETOOTH_LE && !hasBluetoothScanPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                pendingPairingProtocol = selectedProtocol
                                LauncherIconManager.notifyExternalNavigationLaunched()
                                bluetoothScanLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.BLUETOOTH_SCAN,
                                        Manifest.permission.BLUETOOTH_CONNECT
                                    )
                                )
                            } else {
                                selectedPairingProtocol = selectedProtocol
                            }
                        },
                        onAntServicesMissing = {
                            showProtocolSheet = false
                            showAntStatusSheet = true
                        },
                        onDismiss = { showProtocolSheet = false }
                    )
                }

                if (showAntStatusSheet) {
                    AntServicesStatusSheet(
                        onDismiss = { showAntStatusSheet = false }
                    )
                }

                if (showFilterSheet) {
                    DeviceFilterBottomSheet(
                        criteria = filterCriteria,
                        onApplyCriteria = { tabViewModel.updateFilterCriteria(it) },
                        onClearAll = { tabViewModel.clearFilterCriteria() },
                        onDismissRequest = { showFilterSheet = false }
                    )
                }

                // Device Type Selection for Pairing (ATT-2189)
                selectedPairingProtocol?.let { protocolToPair ->
                    DeviceTypeSelectionDialog(
                        protocol = protocolToPair,
                        onSelected = { chosenDeviceType ->
                            selectedPairingProtocol = null
                            tabViewModel.startPairingScan(protocolToPair, chosenDeviceType)
                            scope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        },
                        onDismiss = { selectedPairingProtocol = null }
                    )
                }
            }
            else -> {
                // Should not happen if started from Control Screen
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    // Delete Confirmation Dialog
    showDeleteConfirmFor?.let { device ->
        AlertDialog(
            onDismissRequest = { showDeleteConfirmFor = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.devices_dialog_delete_device_title)) },
            text = { Text(stringResource(R.string.devices_dialog_delete_device_message, device.deviceName)) },
            confirmButton = {
                AppDialogActions.DestructiveConfirmButton(
                    onClick = {
                        listViewModel.deleteDevice(device.id)
                        showDeleteConfirmFor = null
                    },
                    text = stringResource(R.string.delete)
                )
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmFor = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Edit Device Dialog
    val idToEdit = editingDeviceId
    if (idToEdit != null) {
        EditDeviceDialog(
            deviceId = idToEdit,
            onDismiss = { editingDeviceId = null }
        )
    }

    // Zone Onboarding Prompt Dialog (REQ-UI-374.6)
    zonePrompt?.let { prompt ->
        val isHr = prompt.deviceType == DeviceType.HRM
        val titleRes = if (isHr) R.string.zone_onboarding_prompt_hr_title else R.string.zone_onboarding_prompt_pwr_title
        val messageRes = if (isHr) R.string.zone_onboarding_prompt_hr_message else R.string.zone_onboarding_prompt_pwr_message
        val initialTab = if (isHr) 0 else 2
        val promptReason = if (isHr) DeviceListViewModel.PROMPT_REASON_HR_PAIRED else DeviceListViewModel.PROMPT_REASON_PWR_PAIRED

        ZoneOnboardingPromptDialog(
            title = stringResource(titleRes),
            message = stringResource(messageRes),
            onConfigure = {
                tabViewModel.dismissZonePrompt()
                onNavigateToZones?.invoke(initialTab, promptReason)
            },
            onDismiss = {
                tabViewModel.dismissZonePrompt()
            }
        )
    }

    // Swap-or-Upgrade Quota Dialog (REQ-SET-084, REQ-SET-115.5)
    val swapDialogEvent by listViewModel.swapOrUpgradeDialogEvent.collectAsState()
    val billingOfferProvider = remember(context) { SupporterBillingClient.getInstance(context) }
    val proFeatureManager = remember(context) { ProFeatureManager.getInstance(context) }
    val settingsDataStore = remember(context) { SettingsDataStore.getInstance(context) }
    LaunchedEffect(swapDialogEvent != null) {
        if (swapDialogEvent != null) {
            billingOfferProvider.refreshOffers()
        }
    }
    swapDialogEvent?.let { event ->
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        val isPioneerState by settingsDataStore.isPioneerEarlyAdopter.collectAsState(initial = null)
        val isPioneerForTrial = isPioneerState ?: true
        val subscriptionOffers by billingOfferProvider.subscriptionOffers.collectAsState()
        val showFreeTrialHint = remember(subscriptionOffers, effectiveTier, isPioneerForTrial) {
            val resolved = SupporterOfferSelector.resolveAllPlanOffers(
                plans = SupporterBasePlan.PLANS,
                offers = subscriptionOffers,
                effectiveTier = effectiveTier,
                isPioneer = isPioneerForTrial
            )
            SupporterOfferSelector.hasAnyEligibleYearlyTrial(resolved, effectiveTier, isPioneerForTrial)
        }
        SwapOrUpgradeDialog(
            candidateDevice = event.candidateDevice,
            currentlyPairedDevices = event.currentlyPairedDevices,
            recommendedUnpairDeviceId = event.recommendedUnpairDeviceId,
            onSwapConfirmed = { unpairId, pairId ->
                listViewModel.executeSwapAndPair(unpairId, pairId)
            },
            onNavigateToSupporter = {
                onNavigateToSupporter?.invoke(null)
            },
            onDismiss = {
                listViewModel.dismissSwapOrUpgradeDialog()
            },
            showFreeTrialHint = showFreeTrialHint
        )
    }

    // N+1 Garage Upgrade Nudge Dialog (REQ-SET-088.5)
    val garageNudgeEvent by listViewModel.garageNudgeEvent.collectAsState()
    garageNudgeEvent?.let { event ->
        GarageUpgradeNudgeDialog(
            event = event,
            onUpgrade = { planId ->
                listViewModel.dismissGarageNudge()
                onNavigateToSupporter?.invoke(planId)
            },
            onDismiss = {
                listViewModel.dismissGarageNudge()
            }
        )
    }
}

@Composable
private fun getTabTitle(spec: DeviceFilterSpec): String {
    return when (spec.filterType) {
        DeviceFilterType.CONNECTED -> stringResource(R.string.devices_tab_available)
        DeviceFilterType.PAIRED -> stringResource(R.string.devices_tab_paired)
        DeviceFilterType.ALL_KNOWN -> stringResource(R.string.devices_tab_known)
    }
}

/**
 * Dialog prompting athlete to configure physiological zones upon auto-pairing discovery (REQ-UI-374.6).
 */
@Composable
fun ZoneOnboardingPromptDialog(
    title: String,
    message: String,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onConfigure) {
                Text(stringResource(R.string.zone_onboarding_action_configure))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.zone_onboarding_action_later))
            }
        }
    )
}

@androidx.compose.ui.tooling.preview.Preview(name = "Light Mode")
@androidx.compose.ui.tooling.preview.Preview(
    name = "Dark Mode",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ZoneOnboardingPromptDialogPreview() {
    com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme {
        ZoneOnboardingPromptDialog(
            title = "Heart Rate Monitor paired",
            message = "Would you like to configure your Heart Rate zones now?",
            onConfigure = {},
            onDismiss = {}
        )
    }
}
