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

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicetabs.DevicesTabbedScreen
import com.atrainingtracker.banalservice.ui.devices.devicetabs.DevicesTabbedViewModel
import com.atrainingtracker.banalservice.ui.sporttype.SportTypeViewModel
import com.atrainingtracker.banalservice.ui.sporttype.SportTypesTabsScreen
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.migration.BackupRestoreViewModel
import com.atrainingtracker.trainingtracker.migration.ImportBackupTabsScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RacesAndEpicsScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RacesAndEpicsViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterCriteria
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesTabbedScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModel
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileScreen
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileViewModel
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterFilterCriteria
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersScreen
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentTabsScreen
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentViewModel
import com.atrainingtracker.trainingtracker.ui.help.TipsGuideScreen
import com.atrainingtracker.trainingtracker.ui.hrv.HrvRampTestScreen
import com.atrainingtracker.trainingtracker.ui.hrv.HrvRampTestViewModel
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckScreen
import com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckViewModel
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsScreen
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsViewModel
import com.atrainingtracker.trainingtracker.ui.map.MapFragmentWithTrackViewModel
import com.atrainingtracker.trainingtracker.ui.map.MapScreenWithTrack
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapsScreen
import com.atrainingtracker.trainingtracker.ui.routes.RoutesScreen
import com.atrainingtracker.trainingtracker.ui.routes.RoutesViewModel
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.SegmentListViewModel
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.StarredSegmentsScreen
import com.atrainingtracker.trainingtracker.ui.settings.autopause.AutoPauseTabsScreen
import com.atrainingtracker.trainingtracker.ui.settings.autopause.AutoPauseViewModel
import com.atrainingtracker.trainingtracker.ui.settings.developer.DeveloperMenuScreen
import com.atrainingtracker.trainingtracker.ui.settings.supporter.SupporterScreen
import com.atrainingtracker.trainingtracker.ui.settings.tuning.AdvancedTuningScreen
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneSettingsScreen
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyScreen
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabsScreen
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabsViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabsViewModelFactory

private const val DEFAULT_START_LOCATION_RADIUS_M = 200.0
private const val SENSORS_INITIAL_TAB_INDEX = 2

internal fun NavGraphBuilder.registerAppNavigationGraph(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    isExternalModalActive: Boolean,
    athleteProfileTabRequestId: Long,
    onIncrementAthleteProfileTabRequestId: () -> Unit
) {
    registerTrackingAndWorkoutRoutes(
        activity = activity,
        drawerController = drawerController,
        navController = navController,
        isExternalModalActive = isExternalModalActive
    )
    registerMapsAndLocationsRoutes(
        activity = activity,
        drawerController = drawerController,
        navController = navController
    )
    registerEquipmentAndSettingsRoutes(
        activity = activity,
        drawerController = drawerController,
        navController = navController
    )
    registerProfileAndHelpRoutes(
        activity = activity,
        drawerController = drawerController,
        navController = navController,
        athleteProfileTabRequestId = athleteProfileTabRequestId,
        onIncrementAthleteProfileTabRequestId = onIncrementAthleteProfileTabRequestId
    )
}

private fun NavGraphBuilder.registerTrackingAndWorkoutRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    isExternalModalActive: Boolean
) {
    composable(NavRoutes.START_TRACKING) {
        val trackingTabsViewModel: TrackingTabsViewModel = viewModel(
            viewModelStoreOwner = activity,
            factory = TrackingTabsViewModelFactory(activity.application)
        )
        TrackingTabsScreen(
            trackingTabsViewModel = trackingTabsViewModel,
            onNavigateToMorningHrv = {
                navController.navigate(NavRoutes.morningHrv(forceFullHrv = false))
            },
            isExternalModalActive = isExternalModalActive
        )
    }

    registerWorkoutsRoute(activity, drawerController, navController, isExternalModalActive)
    registerRacesAndPeriodsRoutes(activity, drawerController)
}

private fun NavGraphBuilder.registerWorkoutsRoute(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    isExternalModalActive: Boolean
) {
    composable(
        route = NavRoutes.WORKOUTS_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            },
            navArgument(NavRoutes.ARG_WORKOUT_ID) {
                type = NavType.LongType
                defaultValue = -1L
            }
        )
    ) { backStackEntry ->
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true
        val initialWorkoutId = backStackEntry.arguments
            ?.getLong(NavRoutes.ARG_WORKOUT_ID)
            ?.takeIf { it > 0L }
        val summariesViewModel: WorkoutSummariesViewModel = viewModel(activity)
        val trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(activity)
        WorkoutSummariesTabbedScreen(
            viewModel = summariesViewModel,
            trackOnMapViewModel = trackOnMapViewModel,
            isPushed = isPushed,
            initialWorkoutId = initialWorkoutId,
            onMenuClick = if (isPushed) null else ({ drawerController.openDrawer() }),
            onBackClick = if (isPushed) {
                {
                    summariesViewModel.clearFilterCriteria()
                    navController.popBackStack()
                }
            } else {
                null
            },
            isExternalModalActive = isExternalModalActive
        )
    }
}

private fun NavGraphBuilder.registerRacesAndPeriodsRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController
) {
    composable(NavRoutes.RACES_EPICS) {
        val racesAndEpicsViewModel: RacesAndEpicsViewModel = viewModel(activity)
        val trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(activity)
        RacesAndEpicsScreen(
            viewModel = racesAndEpicsViewModel,
            trackOnMapViewModel = trackOnMapViewModel,
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    composable(NavRoutes.PERIODS) {
        val periodsViewModel: PeriodsViewModel = viewModel(activity)
        PeriodsScreen(
            viewModel = periodsViewModel,
            onStartWorkoutList = { periodSummary, bSportType, scrollToWorkoutId ->
                activity.startWorkoutSummaryListFromPeriod(
                    periodSummary,
                    bSportType,
                    scrollToWorkoutId
                )
            },
            onMenuClick = { drawerController.openDrawer() }
        )
    }
}

private fun NavGraphBuilder.registerMapsAndLocationsRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(
        route = NavRoutes.MAP_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_LOCATION_ID) {
                type = NavType.LongType
                defaultValue = -1L
            }
        )
    ) { backStackEntry ->
        val locationIdArg = backStackEntry.arguments
            ?.getLong(NavRoutes.ARG_LOCATION_ID)
            ?.takeIf { it > 0 }
        val mapViewModel: MapFragmentWithTrackViewModel = viewModel(activity)
        MapScreenWithTrack(
            viewModel = mapViewModel,
            targetLocationId = locationIdArg,
            onMenuClick = if (locationIdArg == null) ({ drawerController.openDrawer() }) else null,
            onNavigateBack = if (locationIdArg != null) ({ navController.popBackStack() }) else null,
            onOpenOfflineMaps = { navController.navigate(NavRoutes.offlineMaps(pushed = true)) }
        )
    }

    composable(
        route = NavRoutes.OFFLINE_MAPS_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true
        OfflineMapsScreen(
            onNavigateBack = { navController.popBackStack() },
            onOpenDrawer = if (isPushed) null else ({ activity.openDrawer() })
        )
    }

    composable(NavRoutes.SEGMENTS) {
        val segmentViewModel: SegmentListViewModel = viewModel(
            factory = SegmentListViewModel.SegmentListViewModelFactory(activity)
        )
        StarredSegmentsScreen(
            viewModel = segmentViewModel,
            onConnectToStrava = { activity.navigateToDrawerItem(R.id.drawer_strava) },
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    composable(NavRoutes.ROUTES) {
        val routesViewModel: RoutesViewModel = viewModel(activity)
        RoutesScreen(
            viewModel = routesViewModel,
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    registerStartLocationsRoute(activity, drawerController, navController)
    registerClustersRoute(activity, drawerController, navController)
}

private fun NavGraphBuilder.registerStartLocationsRoute(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(NavRoutes.START_LOCATIONS) {
        val knownLocationsViewModel: KnownLocationsViewModel = viewModel(activity)
        val summariesViewModel: WorkoutSummariesViewModel = viewModel(activity)
        val clustersViewModel: WorkoutClustersViewModel = viewModel(activity)
        KnownLocationsScreen(
            viewModel = knownLocationsViewModel,
            onMenuClick = { drawerController.openDrawer() },
            onShowOnMap = { locationId -> navController.navigate(NavRoutes.map(locationId)) },
            onShowWorkouts = { locationItem ->
                val radiusM = locationItem.radius.toDouble().takeIf { it > 0.0 }
                    ?: DEFAULT_START_LOCATION_RADIUS_M
                summariesViewModel.setFilterCriteria(
                    WorkoutFilterCriteria(
                        startLocationName = locationItem.name,
                        startLocationLat = locationItem.latLng.latitude,
                        startLocationLng = locationItem.latLng.longitude,
                        startLocationRadiusM = radiusM
                    )
                )
                navController.navigate(NavRoutes.workouts(pushed = true))
            },
            onShowWorkoutsForSport = { locationItem, bSportType ->
                val radiusM = locationItem.radius.toDouble().takeIf { it > 0.0 }
                    ?: DEFAULT_START_LOCATION_RADIUS_M
                summariesViewModel.setFilterCriteria(
                    WorkoutFilterCriteria(
                        startLocationName = locationItem.name,
                        startLocationLat = locationItem.latLng.latitude,
                        startLocationLng = locationItem.latLng.longitude,
                        startLocationRadiusM = radiusM,
                        bSportType = bSportType
                    )
                )
                navController.navigate(NavRoutes.workouts(pushed = true))
            },
            onSelectCluster = { clusterId -> navController.navigate(NavRoutes.locations(clusterId)) },
            onShowRoutes = { locationItem ->
                val radiusM = locationItem.radius.toDouble().takeIf { it > 0.0 }
                    ?: DEFAULT_START_LOCATION_RADIUS_M
                clustersViewModel.setFilterCriteria(
                    ClusterFilterCriteria(
                        startLocationName = locationItem.name,
                        startLocationLat = locationItem.latLng.latitude,
                        startLocationLng = locationItem.latLng.longitude,
                        startLocationRadiusM = radiusM
                    )
                )
                navController.navigate(NavRoutes.LOCATIONS)
            }
        )
    }
}

private fun NavGraphBuilder.registerClustersRoute(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(
        route = NavRoutes.LOCATIONS_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_CLUSTER_ID) {
                type = NavType.LongType
                defaultValue = -1L
            }
        )
    ) { backStackEntry ->
        val clusterIdArg = backStackEntry.arguments
            ?.getLong(NavRoutes.ARG_CLUSTER_ID)
            ?.takeIf { it > 0 }
        val clustersViewModel: WorkoutClustersViewModel = viewModel(activity)
        val summariesViewModel: WorkoutSummariesViewModel = viewModel(activity)
        val trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(activity)
        val clusterFilterCriteria by clustersViewModel.filterCriteria.collectAsState()
        val isPushed = clusterIdArg != null || clusterFilterCriteria.startLocationName != null
        WorkoutClustersScreen(
            viewModel = clustersViewModel,
            summariesViewModel = summariesViewModel,
            trackOnMapViewModel = trackOnMapViewModel,
            initialClusterId = clusterIdArg,
            isPushed = isPushed,
            onMenuClick = if (isPushed) null else ({ drawerController.openDrawer() }),
            onBackClick = if (isPushed) {
                {
                    clustersViewModel.clearFilterCriteria()
                    clustersViewModel.selectCluster(null)
                    navController.popBackStack()
                }
            } else {
                null
            },
            onBackToNav = {
                clustersViewModel.clearFilterCriteria()
                clustersViewModel.selectCluster(null)
                navController.popBackStack()
            },
            onNavigateToAdvancedSettings = {
                navController.navigate(NavRoutes.advancedSettings(pushed = true))
            }
        )
    }
}

private fun NavGraphBuilder.registerEquipmentAndSettingsRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    registerSensorsAndEquipmentRoutes(activity, drawerController, navController)
    registerSportAndZoneSettingsRoutes(activity, drawerController, navController)
    registerBackupAndTuningRoutes(activity, drawerController, navController)
}

private fun NavGraphBuilder.registerSensorsAndEquipmentRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(NavRoutes.SENSORS) {
        val tabViewModel: DevicesTabbedViewModel = viewModel(activity)
        val equipmentViewModel: EquipmentViewModel = viewModel(activity)
        DevicesTabbedScreen(
            tabViewModel = tabViewModel,
            equipmentViewModel = equipmentViewModel,
            initialTab = SENSORS_INITIAL_TAB_INDEX,
            onNavigateToZones = { initialTab, promptReason ->
                navController.navigate(NavRoutes.trainingZones(initialTab, promptReason))
            },
            onNavigateToSupporter = { planId ->
                navController.navigate(NavRoutes.supporter(planId, pushed = true))
            },
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    listOf(
        NavRoutes.EQUIPMENT to 0,
        NavRoutes.BIKES to 0,
        NavRoutes.SHOES to 1
    ).forEach { (route, initialTab) ->
        composable(route) {
            val equipmentViewModel: EquipmentViewModel = viewModel(activity)
            EquipmentTabsScreen(
                viewModel = equipmentViewModel,
                initialTab = initialTab,
                onNavigateToWorkouts = { stats -> activity.navigateToFilteredWorkouts(stats) },
                onNavigateToSupporter = { planId ->
                    navController.navigate(NavRoutes.supporter(planId, pushed = true))
                },
                onMenuClick = { drawerController.openDrawer() }
            )
        }
    }
}

private fun NavGraphBuilder.registerSportAndZoneSettingsRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(NavRoutes.SPORT_TYPES) {
        val sportTypeViewModel: SportTypeViewModel = viewModel(activity)
        SportTypesTabsScreen(
            viewModel = sportTypeViewModel,
            onNavigateToWorkouts = { stats -> activity.navigateToFilteredWorkouts(stats) },
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    composable(NavRoutes.AUTO_PAUSE) {
        val autoPauseViewModel: AutoPauseViewModel = viewModel(activity)
        AutoPauseTabsScreen(
            viewModel = autoPauseViewModel,
            onOpenDrawer = { activity.openDrawer() }
        )
    }

    composable(
        route = NavRoutes.TRAINING_ZONES_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_INITIAL_TAB) {
                type = NavType.IntType
                defaultValue = 0
            },
            navArgument(NavRoutes.ARG_PROMPT_REASON) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val initialTab = backStackEntry.arguments?.getInt(NavRoutes.ARG_INITIAL_TAB) ?: 0
        val promptReason = backStackEntry.arguments?.getString(NavRoutes.ARG_PROMPT_REASON)
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true ||
            promptReason != null
        ZoneSettingsScreen(
            initialTab = initialTab,
            promptReason = promptReason,
            onFinish = { navController.popBackStack() },
            onOpenDrawer = if (isPushed) null else ({ activity.openDrawer() }),
            onNavigateToHrvTest = { navController.navigate(NavRoutes.HRV_TEST) }
        )
    }
}

private fun NavGraphBuilder.registerBackupAndTuningRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(NavRoutes.BACKUP_RESTORE) {
        val backupRestoreViewModel: BackupRestoreViewModel = viewModel(activity)
        ImportBackupTabsScreen(
            viewModel = backupRestoreViewModel,
            onMenuClick = { drawerController.openDrawer() }
        )
    }

    composable(
        route = NavRoutes.ADVANCED_SETTINGS_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true
        AdvancedTuningScreen(
            onNavigateBack = { navController.popBackStack() },
            onOpenDrawer = if (isPushed) null else ({ activity.openDrawer() }),
            onSettingsChanged = { activity.applyDisplaySettings() }
        )
    }
}

private fun NavGraphBuilder.registerProfileAndHelpRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    athleteProfileTabRequestId: Long,
    onIncrementAthleteProfileTabRequestId: () -> Unit
) {
    registerAthleteProfileRoute(activity, navController, athleteProfileTabRequestId)
    registerSupporterRoute(activity, navController)
    registerTipsAndDebugRoutes(activity, drawerController, navController)
    registerHrvAndJourneyRoutes(activity, navController, onIncrementAthleteProfileTabRequestId)
}

private fun NavGraphBuilder.registerAthleteProfileRoute(
    activity: MainActivityWithNavigation,
    navController: NavHostController,
    athleteProfileTabRequestId: Long
) {
    composable(
        route = NavRoutes.ATHLETE_PROFILE_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_TAB) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }
        )
    ) { backStackEntry ->
        val initialTabKey = backStackEntry.arguments?.getString(NavRoutes.ARG_TAB)
        val athleteProfileViewModel: AthleteProfileViewModel = viewModel(activity)
        val summariesViewModel: WorkoutSummariesViewModel = viewModel(activity)
        AthleteProfileScreen(
            viewModel = athleteProfileViewModel,
            initialTabKey = initialTabKey,
            tabNavigationRequestId = athleteProfileTabRequestId,
            onOpenDrawer = { activity.openDrawer() },
            onNavigateToMorningHrv = { navController.navigate(NavRoutes.morningHrv(forceFullHrv = true)) },
            onNavigateToMorningWellness = {
                navController.navigate(NavRoutes.morningHrv(forceFullHrv = false))
            },
            onNavigateToZones = { tabIndex ->
                navController.navigate(NavRoutes.trainingZones(initialTab = tabIndex, pushed = true))
            },
            onNavigateToWorkoutDetail = { workoutId ->
                if (workoutId > 0L) {
                    summariesViewModel.clearFilterCriteria()
                    navController.navigate(NavRoutes.workouts(pushed = true, workoutId = workoutId))
                }
            }
        )
    }
}

private fun NavGraphBuilder.registerSupporterRoute(
    activity: MainActivityWithNavigation,
    navController: NavHostController
) {
    composable(
        route = NavRoutes.SUPPORTER_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PLAN_ID) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val planId = backStackEntry.arguments?.getString(NavRoutes.ARG_PLAN_ID)
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true ||
            planId != null
        SupporterScreen(
            onNavigateBack = { navController.popBackStack() },
            onOpenDrawer = if (isPushed) null else ({ activity.openDrawer() }),
            preSelectedPlanId = planId
        )
    }
}

private fun NavGraphBuilder.registerTipsAndDebugRoutes(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    composable(
        route = NavRoutes.TIPS_GUIDE_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true
        TipsGuideScreen(
            onNavigateBack = {
                if (navController.previousBackStackEntry != null) {
                    navController.popBackStack()
                } else {
                    activity.navigateToDrawerItem(R.id.drawer_start_tracking)
                }
            },
            onOpenDrawer = if (isPushed) null else ({ drawerController.openDrawer() }),
            onNavigateToRoute = { route ->
                navigateFromTipsGuide(activity, navController, route)
            }
        )
    }

    if (BuildConfig.DEBUG) {
        composable(
            route = NavRoutes.DEVELOPER_MENU_PATTERN,
            arguments = listOf(
                navArgument(NavRoutes.ARG_PUSHED) {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val isPushed = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_PUSHED) == true
            DeveloperMenuScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenDrawer = if (isPushed) null else ({ activity.openDrawer() })
            )
        }
    }
}

private fun navigateFromTipsGuide(
    activity: MainActivityWithNavigation,
    navController: NavHostController,
    route: String
) {
    when (route) {
        NavRoutes.LOCATIONS -> activity.navigateToDrawerItem(R.id.drawer_my_locations)
        NavRoutes.SENSORS -> activity.navigateToDrawerItem(R.id.drawer_my_sensors)
        NavRoutes.SPORT_TYPES -> activity.navigateToDrawerItem(R.id.drawer_sport_types)
        NavRoutes.TRACKING_LAYOUTS -> activity.navigateToDrawerItem(R.id.drawer_tracking_layouts)
        NavRoutes.SEGMENTS -> activity.navigateToDrawerItem(R.id.drawer_segments)
        NavRoutes.EQUIPMENT -> activity.navigateToDrawerItem(R.id.drawer_equipment)
        NavRoutes.BACKUP_RESTORE -> activity.navigateToDrawerItem(R.id.drawer_backup_restore)
        NavRoutes.SUPPORTER -> activity.navigateToDrawerItem(R.id.drawer_supporter)
        NavRoutes.TRAINING_ZONES -> navController.navigate(NavRoutes.trainingZones(pushed = true))
        NavRoutes.OFFLINE_MAPS -> navController.navigate(NavRoutes.offlineMaps(pushed = true))
        NavRoutes.ADVANCED_SETTINGS -> navController.navigate(NavRoutes.advancedSettings(pushed = true))
        else -> navController.navigate(route)
    }
}

private fun NavGraphBuilder.registerHrvAndJourneyRoutes(
    activity: MainActivityWithNavigation,
    navController: NavHostController,
    onIncrementAthleteProfileTabRequestId: () -> Unit
) {
    composable(
        route = NavRoutes.MORNING_HRV_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_FORCE_FULL_HRV) {
                type = NavType.BoolType
                defaultValue = false
            }
        )
    ) { backStackEntry ->
        val forceFullHrv = backStackEntry.arguments?.getBoolean(NavRoutes.ARG_FORCE_FULL_HRV) == true
        val morningHrvViewModel: MorningHrvCheckViewModel = viewModel()
        MorningHrvCheckScreen(
            viewModel = morningHrvViewModel,
            onNavigateBack = { navController.popBackStack() },
            onDoneNavigateToHrvEvaluation = {
                onIncrementAthleteProfileTabRequestId()
                navigateFromMorningHrvDoneToAthleteProfileHrv(navController)
            },
            forceFullHrv = forceFullHrv
        )
    }

    registerSportingJourneyRoute(activity, navController)

    composable(NavRoutes.HRV_TEST) {
        val hrvRampTestViewModel: HrvRampTestViewModel = viewModel()
        HrvRampTestScreen(
            viewModel = hrvRampTestViewModel,
            onNavigateBack = { navController.popBackStack() }
        )
    }
}

private fun NavGraphBuilder.registerSportingJourneyRoute(
    activity: MainActivityWithNavigation,
    navController: NavHostController
) {
    composable(
        route = NavRoutes.SPORTING_JOURNEY_PATTERN,
        arguments = listOf(
            navArgument(NavRoutes.ARG_PUSHED) {
                type = NavType.BoolType
                defaultValue = true
            }
        )
    ) {
        val summariesViewModel: WorkoutSummariesViewModel = viewModel(activity)
        SportingJourneyScreen(
            onNavigateBack = { navController.popBackStack() },
            onNavigateToWorkout = { workoutId ->
                summariesViewModel.clearFilterCriteria()
                navController.navigate(NavRoutes.workouts(pushed = true, workoutId = workoutId))
            },
            onNavigateToFootprintWorkouts = { workoutIds, label ->
                navigateToFootprintWorkouts(summariesViewModel, navController, workoutIds, label)
            },
            onNavigateToRacesAndEpics = { navController.navigate(NavRoutes.RACES_EPICS) },
            onNavigateToCluster = { clusterId -> navController.navigate(NavRoutes.locations(clusterId)) }
        )
    }
}

private fun navigateToFootprintWorkouts(
    summariesViewModel: WorkoutSummariesViewModel,
    navController: NavHostController,
    workoutIds: List<Long>,
    label: String?
) {
    val validIds = workoutIds.filter { it > 0L }.toSet()
    if (validIds.size == 1) {
        summariesViewModel.clearFilterCriteria()
        navController.navigate(NavRoutes.workouts(pushed = true, workoutId = validIds.first()))
    } else if (validIds.isNotEmpty()) {
        summariesViewModel.setFilterCriteria(
            WorkoutFilterCriteria(
                workoutIds = validIds,
                workoutIdsLabel = label?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
        navController.navigate(NavRoutes.workouts(pushed = true))
    }
}
