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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.ant.AntServicesStatusSheet
import com.atrainingtracker.banalservice.ui.devices.devicelist.KeepExternalSensorBottomSheet
import com.atrainingtracker.banalservice.ui.devices.devicelist.KeepExternalSensorDialogEvent
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.dialogs.GPSDisabledAlertDialog
import com.atrainingtracker.trainingtracker.dialogs.StartOrResumeAlertDialog
import com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterOfferSelector
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.ant.AntDialogState
import com.atrainingtracker.trainingtracker.ui.ant.AntMissingAdapterDialog
import com.atrainingtracker.trainingtracker.ui.ant.AntMissingDependencyDialog
import com.atrainingtracker.trainingtracker.ui.dialogs.FirstJubileeActionHelper
import com.atrainingtracker.trainingtracker.ui.dialogs.FirstJubileeCelebrationDialog
import com.atrainingtracker.trainingtracker.ui.settings.display.DisplaySettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.dropbox.DropboxSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.googledrive.GoogleDriveSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.HealthConnectRationaleSheet
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.HealthConnectSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.openPrivacyPolicySafely
import com.atrainingtracker.trainingtracker.ui.settings.search.SearchSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.strava.StravaSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialog
import com.atrainingtracker.trainingtracker.ui.settings.trackingtabs.ActivityTypeSelectionDialog
import com.atrainingtracker.trainingtracker.ui.settings.units.UnitsSettingsDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val APP_OVERLAY_LOG_TAG = "ATrainingTrackerApp"

@Suppress("LongParameterList")
@Composable
internal fun ATrainingTrackerOverlaysHost(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController,
    scope: CoroutineScope,
    tuningDataStore: TuningPreferencesDataStore,
    reconciliationManager: SensorQuotaReconciliationManager,
    keepExternalSensorEvent: KeepExternalSensorDialogEvent?,
    proFeatureManager: ProFeatureManager,
    hydratedEffectiveTier: SupporterTier?
) {
    SettingsModalBottomSheetOverlay(
        activity = activity,
        drawerController = drawerController,
        navController = navController
    )

    AntAlertDialogsOverlay(
        activity = activity,
        scope = scope,
        tuningDataStore = tuningDataStore
    )

    FirstJubileeCelebrationOverlay(
        activity = activity,
        scope = scope,
        proFeatureManager = proFeatureManager
    )

    QuotaReconciliationAndGarageOverlay(
        activity = activity,
        navController = navController,
        reconciliationManager = reconciliationManager,
        keepExternalSensorEvent = keepExternalSensorEvent,
        proFeatureManager = proFeatureManager,
        hydratedEffectiveTier = hydratedEffectiveTier
    )

    SystemAlertDialogsOverlay(activity = activity)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsModalBottomSheetOverlay(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    navController: NavHostController
) {
    drawerController.activeBottomSheet?.let { sheetType ->
        ModalBottomSheet(
            onDismissRequest = { drawerController.activeBottomSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            dragHandle = null
        ) {
            when (sheetType) {
                SettingsBottomSheetType.STRAVA -> StravaSettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null }
                )
                SettingsBottomSheetType.DROPBOX -> DropboxSettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null }
                )
                SettingsBottomSheetType.GOOGLE_DRIVE -> if (GoogleDriveAuthManager.isSupported) {
                    GoogleDriveSettingsDialog(
                        onDismiss = { drawerController.activeBottomSheet = null }
                    )
                } else {
                    LaunchedEffect(Unit) { drawerController.activeBottomSheet = null }
                }
                SettingsBottomSheetType.UNITS -> UnitsSettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null }
                )
                SettingsBottomSheetType.DISPLAY -> DisplaySettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null },
                    onSettingsChanged = { activity.applyDisplaySettings() },
                    onNavigateToTuning = {
                        drawerController.activeBottomSheet = null
                        navController.navigate(NavRoutes.advancedSettings(pushed = true))
                    }
                )
                SettingsBottomSheetType.SEARCH -> SearchSettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null }
                )
                SettingsBottomSheetType.ACTIVITY_TYPE -> ActivityTypeSelectionDialog(
                    onTypeSelected = { activityType ->
                        drawerController.activeBottomSheet = null
                        activity.onActivityTypeSelected(activityType)
                    },
                    onDismiss = { drawerController.activeBottomSheet = null }
                )
                SettingsBottomSheetType.HEALTH_CONNECT -> HealthConnectSettingsDialog(
                    onDismiss = { drawerController.activeBottomSheet = null },
                    onShowRationale = { activity.showHealthConnectRationaleSheet = true }
                )
            }
        }
    }
}

@Composable
private fun FirstJubileeCelebrationOverlay(
    activity: MainActivityWithNavigation,
    scope: CoroutineScope,
    proFeatureManager: ProFeatureManager
) {
    val context = LocalContext.current
    activity.firstJubileeCelebrationState?.let { jubileeData ->
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        val settingsDataStore = remember { SettingsDataStore.getInstance(context) }

        FirstJubileeCelebrationDialog(
            count = jubileeData.count,
            sportName = jubileeData.sportName,
            supporterTier = effectiveTier,
            onRequestInAppReview = {
                activity.firstJubileeCelebrationState = null
                persistFirstJubileeDismissal(scope, settingsDataStore)
                FirstJubileeActionHelper.launchInAppReviewOrStore(activity)
            },
            onSendFeedbackEmail = {
                activity.firstJubileeCelebrationState = null
                persistFirstJubileeDismissal(scope, settingsDataStore)
                FirstJubileeActionHelper.launchFeedbackEmail(activity)
            },
            onNavigateToSupporter = {
                activity.firstJubileeCelebrationState = null
                persistFirstJubileeDismissal(scope, settingsDataStore)
                activity.navigateToDrawerItem(R.id.drawer_supporter)
            },
            onDismiss = {
                activity.firstJubileeCelebrationState = null
                persistFirstJubileeDismissal(scope, settingsDataStore)
            }
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun QuotaReconciliationAndGarageOverlay(
    activity: MainActivityWithNavigation,
    navController: NavHostController,
    reconciliationManager: SensorQuotaReconciliationManager,
    keepExternalSensorEvent: KeepExternalSensorDialogEvent?,
    proFeatureManager: ProFeatureManager,
    hydratedEffectiveTier: SupporterTier?
) {
    val context = LocalContext.current
    val billingOfferProvider = remember(context) { SupporterBillingClient.getInstance(context) }
    LaunchedEffect(hydratedEffectiveTier) {
        if (hydratedEffectiveTier != null) {
            reconciliationManager.checkDowngradeReconciliationSuspended()
        }
    }
    LaunchedEffect(keepExternalSensorEvent != null) {
        if (keepExternalSensorEvent != null) {
            billingOfferProvider.refreshOffers()
        }
    }

    keepExternalSensorEvent?.let { event ->
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        val isPioneerActive by proFeatureManager.isPioneerActive.collectAsState()
        val isPioneerForTrial = if (hydratedEffectiveTier == null) true else isPioneerActive
        val subscriptionOffers by billingOfferProvider.subscriptionOffers.collectAsState()
        val showFreeTrialHint = remember(subscriptionOffers, effectiveTier, isPioneerForTrial) {
            val resolved = SupporterOfferSelector.resolveAllPlanOffers(
                plans = SupporterBasePlan.PLANS,
                offers = subscriptionOffers,
                effectiveTier = effectiveTier,
                isPioneer = isPioneerForTrial
            )
            SupporterOfferSelector.hasAnyEligibleYearlyTrial(
                resolved,
                effectiveTier,
                isPioneerForTrial
            )
        }
        KeepExternalSensorBottomSheet(
            currentlyPairedDevices = event.currentlyPairedDevices,
            defaultKeepDeviceIds = event.defaultKeepDeviceIds,
            onConfirmSelection = { selectedIds ->
                reconciliationManager.confirmKeepExternalSensor(selectedIds)
            },
            onNavigateToSupporter = {
                activity.navigateToDrawerItem(R.id.drawer_supporter)
            },
            onDismiss = {
                reconciliationManager.dismissKeepExternalSensor()
            },
            showFreeTrialHint = showFreeTrialHint
        )
    }

    if (activity.firstJubileeCelebrationState == null && keepExternalSensorEvent == null) {
        activity.garageNudgeState?.let { nudgeEvent ->
            GarageUpgradeNudgeDialog(
                event = nudgeEvent,
                onUpgrade = { planId ->
                    activity.garageNudgeState = null
                    navController.navigate(NavRoutes.supporter(planId, pushed = true))
                },
                onDismiss = { activity.garageNudgeState = null }
            )
        }
    }
}

@Composable
private fun SystemAlertDialogsOverlay(activity: MainActivityWithNavigation) {
    val context = LocalContext.current

    if (activity.showStartOrResumeDialogState) {
        val diagnosis = remember { ProcessExitReasonHelper.resolveKillReason(context) }
        StartOrResumeAlertDialog(
            diagnosis = diagnosis,
            onDismissRequest = { activity.showStartOrResumeDialogState = false },
            onStartNew = {
                activity.showStartOrResumeDialogState = false
                activity.chooseStart()
            },
            onResume = {
                activity.showStartOrResumeDialogState = false
                activity.chooseResume()
            },
            onDisableBatteryOptimization = {
                activity.showStartOrResumeDialogState = false
                ProcessExitReasonHelper.openBatteryOptimizationSettings(context)
            }
        )
    }

    if (activity.showGpsDisabledDialog) {
        GPSDisabledAlertDialog(
            onOpenLocationSettings = {
                activity.showGpsDisabledDialog = false
                try {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    Log.w(APP_OVERLAY_LOG_TAG, "Unable to open location settings: ${e.message}")
                } catch (e: SecurityException) {
                    Log.w(APP_OVERLAY_LOG_TAG, "Security error opening location settings: ${e.message}")
                }
            },
            onDismiss = { activity.showGpsDisabledDialog = false }
        )
    }

    if (activity.showHealthConnectRationaleSheet) {
        HealthConnectRationaleSheet(
            onOpenPrivacyPolicy = { openPrivacyPolicySafely(context) },
            onDismiss = { activity.showHealthConnectRationaleSheet = false }
        )
    }
}

/**
 * Overlay rendering ANT+ alert dialogs and [AntServicesStatusSheet] using a parent-scoped
 * [CoroutineScope] that outlives [AntDialogState.MissingAdapter] leaving composition (ATT-9065).
 */
@Composable
internal fun AntAlertDialogsOverlay(
    activity: MainActivityWithNavigation,
    scope: CoroutineScope,
    tuningDataStore: TuningPreferencesDataStore
) {
    when (val dialogState = activity.antDialogState) {
        is AntDialogState.MissingAdapter -> {
            AntMissingAdapterDialog(
                onViewStatus = {
                    activity.showAntStatusSheet = true
                    activity.antDialogState = null
                },
                onDismiss = {
                    activity.onAntMissingAdapterDialogDismissed()
                    scope.launch {
                        try {
                            withContext(NonCancellable) {
                                tuningDataStore.setSuppressAntMissingAdapterDialog(true)
                            }
                        } finally {
                            activity.isPersistingAntMissingAdapterSuppression = false
                        }
                    }
                }
            )
        }
        is AntDialogState.MissingDependency -> {
            val context = LocalContext.current
            AntMissingDependencyDialog(
                dependencyName = dialogState.dependencyName,
                onGoToStore = {
                    activity.antDialogState = null
                    launchPlayStorePackageSafely(context, dialogState.packageName)
                },
                onDismiss = { activity.antDialogState = null }
            )
        }
        null -> Unit
    }

    if (activity.showAntStatusSheet) {
        AntServicesStatusSheet(
            onDismiss = { activity.showAntStatusSheet = false }
        )
    }
}

/**
 * Evaluates whether any activity-level modal `Dialog` or `ModalBottomSheet` overlay is currently
 * active above [ATrainingTrackerApp]'s `NavHost` (REQ-PRI-007 / ATT-9638, REQ-UI-356.20 / ATT-10754).
 */
internal fun hasActiveExternalModal(
    activity: MainActivityWithNavigation,
    drawerController: NavigationDrawerController,
    hasQuotaReconciliationEvent: Boolean
): Boolean {
    val hasPostWorkoutOverlay = activity.firstJubileeCelebrationState != null ||
        hasQuotaReconciliationEvent ||
        activity.garageNudgeState != null
    val hasSystemOverlay = drawerController.activeBottomSheet != null ||
        activity.antDialogState != null ||
        activity.showAntStatusSheet
    val hasActivityDialog = activity.showStartOrResumeDialogState ||
        activity.showGpsDisabledDialog ||
        activity.showHealthConnectRationaleSheet
    return hasPostWorkoutOverlay || hasSystemOverlay || hasActivityDialog
}

/**
 * Persists first-jubilee dismissal on the parent [scope] inside [NonCancellable] so removing
 * `FirstJubileeCelebrationDialog` from composition never cancels the write (`REQ-STB-056.2`).
 */
internal fun persistFirstJubileeDismissal(
    scope: CoroutineScope,
    settingsDataStore: SettingsDataStore
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                settingsDataStore.setHasShownFirstJubileePrompt(true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                Log.w(APP_OVERLAY_LOG_TAG, "Failed to persist first jubilee dismissal: ${e.message}")
            } catch (e: IllegalStateException) {
                Log.w(APP_OVERLAY_LOG_TAG, "Failed to persist first jubilee dismissal: ${e.message}")
            }
        }
    }
}

/**
 * Launches the Play Store page for [packageName] (`market://` with `https://` fallback),
 * catching launch exceptions on both attempts (`REQ-STB-056.2`).
 */
internal fun launchPlayStorePackageSafely(context: Context, packageName: String) {
    val startStore = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(startStore)
    } catch (e: ActivityNotFoundException) {
        Log.d(APP_OVERLAY_LOG_TAG, "Play Store app unavailable for $packageName", e)
        launchPlayStoreWebFallback(context, packageName)
    } catch (e: SecurityException) {
        Log.w(APP_OVERLAY_LOG_TAG, "Play Store launch denied for $packageName", e)
        launchPlayStoreWebFallback(context, packageName)
    }
}

private fun launchPlayStoreWebFallback(context: Context, packageName: String) {
    val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
    val webIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(webIntent)
    } catch (e: ActivityNotFoundException) {
        Log.w(APP_OVERLAY_LOG_TAG, "Unable to open Play Store web page for $packageName: ${e.message}")
    } catch (e: SecurityException) {
        Log.w(APP_OVERLAY_LOG_TAG, "Security error opening Play Store web page for $packageName: ${e.message}")
    }
}
