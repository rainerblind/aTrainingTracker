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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.map.offline.LocalOpenOfflineMaps
import com.atrainingtracker.trainingtracker.ui.sportingjourney.LocalOpenSportingJourney
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private const val DRAWER_WIDTH_DP = 300
private const val DRAWER_CLOSE_TIMEOUT_MS = 400L
private const val EDGE_SWIPE_THRESHOLD_DP = 40

/**
 * Evaluates whether all essential runtime permissions and battery optimization exemption
 * are already granted on this device (REQ-PRI-007 / ATT-4455).
 */
fun checkAreAllPermissionsGranted(context: Context): Boolean {
    val hasLocation = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val hasBluetooth = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || (
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        )
    val hasNotification = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignoresBatteryOptimizations = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true

    return hasLocation && hasBluetooth && hasNotification && ignoresBatteryOptimizations
}

/**
 * Navigates from a completed Morning HRV Check directly to Fitness & Physiology's
 * **HRV & Readiness** tab while popping [NavRoutes.MORNING_HRV_PATTERN] inclusively off the
 * backstack and avoiding duplicate Athlete Profile entries (`REQ-HRV-058.3`, `ATT-10430`).
 */
internal fun navigateFromMorningHrvDoneToAthleteProfileHrv(navController: NavHostController) {
    navController.navigate(NavRoutes.athleteProfile(tab = NavRoutes.ATHLETE_PROFILE_TAB_HRV)) {
        popUpTo(NavRoutes.MORNING_HRV_PATTERN) {
            inclusive = true
        }
        launchSingleTop = true
    }
}

/**
 * Root Composable hosting the pure Jetpack Compose single-activity architecture (REQ-UI-159).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ATrainingTrackerApp(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val tuningDataStore = remember { TuningPreferencesDataStore.getInstance(context) }
    var athleteProfileTabRequestId by rememberSaveable { mutableLongStateOf(0L) }
    val reconciliationManager = remember { SensorQuotaReconciliationManager.getInstance(context) }
    val keepExternalSensorEvent by reconciliationManager.keepExternalSensorDialogEvent.collectAsState()
    val proFeatureManager = remember { ProFeatureManager.getInstance(context) }
    val hydratedEffectiveTier by proFeatureManager.hydratedEffectiveTier.collectAsState()
    val isExternalModalActive = hasActiveExternalModal(activity, drawerController, keepExternalSensorEvent != null)

    BindDrawerAndPolarLifecycle(activity, drawerController, drawerState, scope, navController)

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val isCurrentScreenPushed = isPushedBackStackEntry(currentBackStackEntry)
    val currentRoute = currentBackStackEntry?.destination?.route ?: NavRoutes.START_TRACKING
    val isDrawerVisible = drawerState.currentValue != DrawerValue.Closed ||
        drawerState.targetValue != DrawerValue.Closed ||
        drawerState.isAnimationRunning

    AppBackHandlingHierarchy(activity, drawerController, navController, currentRoute, isDrawerVisible)

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            AppDrawerSheetContent(activity, drawerController, drawerState, isDrawerVisible, scope)
        },
        modifier = modifier
    ) {
        ATrainingTrackerScaffoldBody(
            activity = activity,
            drawerController = drawerController,
            drawerState = drawerState,
            navController = navController,
            scope = scope,
            isCurrentScreenPushed = isCurrentScreenPushed,
            isExternalModalActive = isExternalModalActive,
            athleteProfileTabRequestId = athleteProfileTabRequestId,
            onIncrementAthleteProfileTabRequestId = { athleteProfileTabRequestId++ }
        )
    }

    ATrainingTrackerOverlaysHost(
        activity, drawerController, navController, scope, tuningDataStore,
        reconciliationManager, keepExternalSensorEvent, proFeatureManager, hydratedEffectiveTier
    )
}

@Suppress("LongParameterList")
@Composable
private fun ATrainingTrackerScaffoldBody(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    drawerState: DrawerState,
    navController: NavHostController,
    scope: CoroutineScope,
    isCurrentScreenPushed: Boolean,
    isExternalModalActive: Boolean,
    athleteProfileTabRequestId: Long,
    onIncrementAthleteProfileTabRequestId: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawerEdgeSwipeDetector(
                drawerState = drawerState,
                isCurrentScreenPushed = isCurrentScreenPushed,
                scope = scope
            )
    ) {
        Scaffold(contentWindowInsets = WindowInsets(0.dp)) { paddingValues ->
            CompositionLocalProvider(
                LocalOpenOfflineMaps provides {
                    navController.navigate(NavRoutes.offlineMaps(pushed = true)) {
                        launchSingleTop = true
                    }
                },
                LocalOpenSportingJourney provides {
                    navController.navigate(NavRoutes.sportingJourney(pushed = true)) {
                        launchSingleTop = true
                    }
                }
            ) {
                NavHost(
                    navController = navController,
                    startDestination = NavRoutes.START_TRACKING,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    registerAppNavigationGraph(
                        activity = activity,
                        drawerController = drawerController,
                        navController = navController,
                        isExternalModalActive = isExternalModalActive,
                        athleteProfileTabRequestId = athleteProfileTabRequestId,
                        onIncrementAthleteProfileTabRequestId = onIncrementAthleteProfileTabRequestId
                    )
                }
            }

            DisposableEffect(navController) {
                activity.onNavControllerReady(navController)
                onDispose { activity.navController = null }
            }

            LaunchedEffect(Unit) {
                if (drawerController.selectedItemId != R.id.drawer_start_tracking) {
                    activity.navigateToDrawerItem(drawerController.selectedItemId)
                }
            }
        }
    }
}

private fun isPushedBackStackEntry(entry: NavBackStackEntry?): Boolean {
    val args = entry?.arguments ?: return false
    return args.getBoolean(NavRoutes.ARG_PUSHED) ||
        args.getLong(NavRoutes.ARG_LOCATION_ID, -1L) > 0 ||
        args.getLong(NavRoutes.ARG_CLUSTER_ID, -1L) > 0 ||
        args.getString(NavRoutes.ARG_PROMPT_REASON) != null ||
        args.getString(NavRoutes.ARG_PLAN_ID) != null
}

@Composable
private fun BindDrawerAndPolarLifecycle(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    drawerState: DrawerState,
    scope: CoroutineScope,
    navController: NavHostController
) {
    DisposableEffect(drawerState, scope) {
        drawerController.bindDrawer(
            open = { scope.launch { drawerState.open() } },
            close = { scope.launch { drawerState.close() } },
            isOpen = {
                drawerState.currentValue != DrawerValue.Closed ||
                    drawerState.targetValue != DrawerValue.Closed
            }
        )
        onDispose { drawerController.unbindDrawer() }
    }

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route ?: NavRoutes.START_TRACKING

    LaunchedEffect(currentRoute) {
        drawerController.selectedItemId = NavRoutes.toDrawerItemId(currentRoute)
        activity.currentNavRoute = currentRoute
    }

    val polarLifecycleOwner = LocalLifecycleOwner.current
    val latestPolarRoute by rememberUpdatedState(currentRoute)
    val polarCoord = PolarStreamingLifecycleCoordinator
    DisposableEffect(polarLifecycleOwner) {
        val sync = { on: Boolean ->
            polarCoord.setLiveSensorUiActive(on && polarCoord.isLiveSensorRoute(latestPolarRoute))
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                sync(true)
            } else if (event == Lifecycle.Event.ON_STOP) {
                sync(false)
            }
        }
        polarLifecycleOwner.lifecycle.addObserver(observer)
        sync(polarLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose {
            polarLifecycleOwner.lifecycle.removeObserver(observer)
            polarCoord.setLiveSensorUiActive(false)
        }
    }
    LaunchedEffect(currentRoute) {
        val started = polarLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        polarCoord.setLiveSensorUiActive(started && polarCoord.isLiveSensorRoute(currentRoute))
    }
}

@Composable
private fun AppBackHandlingHierarchy(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    currentRoute: String,
    isDrawerVisible: Boolean
) {
    BackHandler(enabled = !isDrawerVisible && drawerController.activeBottomSheet == null) {
        when {
            navController.previousBackStackEntry != null -> navController.popBackStack()
            currentRoute != NavRoutes.START_TRACKING -> {
                when (currentRoute) {
                    NavRoutes.WORKOUTS -> MyPreferenceManager.getInstance(activity).clearWorkoutFilterCriteria()
                    NavRoutes.ROUTES -> MyPreferenceManager.getInstance(activity).clearRouteFilterCriteria()
                    NavRoutes.LOCATIONS -> MyPreferenceManager.getInstance(activity).clearClusterFilterCriteria()
                }
                activity.navigateToDrawerItem(R.id.drawer_start_tracking)
            }
            else -> activity.moveTaskToBack(true)
        }
    }

    if (drawerController.activeBottomSheet != null) {
        BackHandler { drawerController.activeBottomSheet = null }
    }
}

@Composable
private fun AppDrawerSheetContent(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    drawerState: DrawerState,
    isDrawerVisible: Boolean,
    scope: CoroutineScope
) {
    if (isDrawerVisible) {
        BackHandler {
            scope.launch {
                try {
                    withTimeoutOrNull(DRAWER_CLOSE_TIMEOUT_MS) {
                        drawerState.close()
                    } ?: drawerState.snapTo(DrawerValue.Closed)
                } catch (_: CancellationException) {
                    // Cooperative cancellation on rapid consecutive back taps
                }
            }
        }
    }
    ModalDrawerSheet(
        modifier = Modifier.width(DRAWER_WIDTH_DP.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0)
    ) {
        AppNavigationDrawer(
            selectedItemId = drawerController.selectedItemId,
            startTrackingTitleRes = drawerController.startTrackingTitleRes,
            onItemSelected = { itemId ->
                scope.launch { drawerState.close() }
                activity.navigateToDrawerItem(itemId)
            }
        )
    }
}

private fun Modifier.drawerEdgeSwipeDetector(
    drawerState: DrawerState,
    isCurrentScreenPushed: Boolean,
    scope: CoroutineScope
): Modifier = pointerInput(drawerState, isCurrentScreenPushed) {
    if (isCurrentScreenPushed) return@pointerInput
    val edgeThresholdPx = EDGE_SWIPE_THRESHOLD_DP.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
        if (down.position.x <= edgeThresholdPx && !drawerState.isOpen) {
            var isEdgeSwipe = false
            do {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val totalDx = change.position.x - down.position.x
                val totalDy = abs(change.position.y - down.position.y)

                if (!isEdgeSwipe && totalDx > viewConfiguration.touchSlop && totalDx > totalDy) {
                    isEdgeSwipe = true
                    change.consume()
                    scope.launch { drawerState.open() }
                } else if (isEdgeSwipe) {
                    change.consume()
                }
            } while (change.pressed)
        }
    }
}
