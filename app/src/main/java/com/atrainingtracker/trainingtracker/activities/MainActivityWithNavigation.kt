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

package com.atrainingtracker.trainingtracker.activities

import android.Manifest
import android.annotation.SuppressLint
import androidx.annotation.VisibleForTesting
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.MenuItem
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atrainingtracker.trainingtracker.ui.ant.AntDialogState
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.util.safeUnregisterReceiver
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.banalservice.ui.devices.devicedata.CriticalBatteryDevice
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicetabs.DevicesTabbedViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.monetization.evaluatePostWorkoutGarageNudgeIfUnpreempted
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.notifications.SensorBatteryNotificationManager
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.BanalServiceLifecycleCoordinator
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertStateRepository
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingTrimFeedback
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterCriteria
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.navigation.ATrainingTrackerApp
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.NavigationDrawerController
import com.atrainingtracker.trainingtracker.ui.navigation.SettingsBottomSheetType
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.CATEGORY_HEALTH_CONNECT_PERMISSIONS
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.isHealthConnectRationaleIntent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabsViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabsViewModelFactory
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GooglePlayServicesUtil
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import java.util.LinkedList

/**
 * Primary navigation activity and lifecycle cockpit for aTrainingTracker.
 *
 * Coordinates top-level Jetpack Compose navigation, navigation drawer hosting,
 * BANALService connection lifecycle, system broadcast reception, and workout crash recovery.
 *
 * Migrated to Kotlin under ATT-657 (fulfills REQ-UI-124, verified by TST-NAV-008).
 */
@Suppress("LargeClass")
class MainActivityWithNavigation :
    AppCompatActivity(),
    BANALService.GetBanalServiceInterface,
    PreferenceFragmentCompat.OnPreferenceStartScreenCallback {

    companion object {
        @JvmField
        val SELECTED_FRAGMENT_ID = "SELECTED_FRAGMENT_ID"

        @JvmField
        val SELECTED_FRAGMENT = "SELECTED_FRAGMENT"

        @JvmField
        val EXTRA_RESUME_INTERRUPTED_WORKOUT = "com.atrainingtracker.EXTRA_RESUME_INTERRUPTED_WORKOUT"

        const val EXTRA_DRAWER_ITEM_ID = "com.atrainingtracker.EXTRA_DRAWER_ITEM_ID"
        const val EXTRA_FILTER_CRITICAL_BATTERY = "EXTRA_FILTER_CRITICAL_BATTERY"
        private const val STATE_SHOW_START_OR_RESUME_DIALOG = "STATE_SHOW_START_OR_RESUME_DIALOG"
        private const val STATE_SHOW_GPS_DISABLED_DIALOG = "STATE_SHOW_GPS_DISABLED_DIALOG"
        private const val STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET = "STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET"

        private val DEBUG: Boolean
            get() = TrainingApplication.getDebug(true)

        private const val TAG = "MainActivityWithNavigat"
        private const val DEFAULT_SELECTED_FRAGMENT_ID = R.id.drawer_start_tracking
        private const val REQUEST_INSTALL_GOOGLE_PLAY_SERVICE = 2
        const val LOW_BATTERY_WARNING_LEVEL = 20
        const val CRITICAL_BATTERY_LEVEL = 10

        internal val sInRideAlertedSensorIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
        internal val sInRideCriticalAlertedSensorIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
        internal val sHasPerformedColdLaunchBatteryCheck = AtomicBoolean(false)
        internal val sBatteryAlertLock = Any()

        @VisibleForTesting
        internal var defaultIoDispatcher: CoroutineDispatcher = Dispatchers.IO
    }

    enum class SelectedFragment {
        START_OR_TRACKING,
        WORKOUT_LIST,
        SENSORS
    }

    protected lateinit var mTrainingApplication: TrainingApplication
    protected var mSelectedFragmentId: Int = DEFAULT_SELECTED_FRAGMENT_ID

    @get:VisibleForTesting
    @set:VisibleForTesting
    internal var selectedFragmentIdForTesting: Int
        get() = mSelectedFragmentId
        set(value) { mSelectedFragmentId = value }

    internal val mInRideAlertedSensorIds: MutableSet<Long> get() = sInRideAlertedSensorIds
    internal val mInRideCriticalAlertedSensorIds: MutableSet<Long> get() = sInRideCriticalAlertedSensorIds

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal var ioDispatcher: CoroutineDispatcher = defaultIoDispatcher

    @VisibleForTesting(otherwise = VisibleForTesting.PROTECTED)
    internal var mPlayServicesErrorDialog: Dialog? = null
    protected val mDrawerController: NavigationDrawerController =
        NavigationDrawerController(DEFAULT_SELECTED_FRAGMENT_ID, R.string.tab_start)
    var navController: NavHostController? = null
    private var mPendingDrawerItemId: Int? = null

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    fun isNavGraphReady(controller: NavHostController?): Boolean =
        controller != null && runCatching { controller.graph }.isSuccess

    /**
     * Invoked when Compose NavHostController is initialized and bound to ATrainingTrackerApp.
     * Executes any queued drawer navigation action that arrived before the controller was ready.
     */
    fun onNavControllerReady(controller: NavHostController) {
        navController = controller
        mPendingDrawerItemId?.let { pendingId ->
            mPendingDrawerItemId = null
            navigateToDrawerItem(pendingId)
        }
    }
    @VisibleForTesting(otherwise = VisibleForTesting.PROTECTED)
    internal val mHandler: Handler = Handler(Looper.getMainLooper())
    private var mResumingFromInterruptedNotification: Boolean = false
    protected var mBanalServiceComm: BANALService.BANALServiceComm? = null
    @VisibleForTesting
    internal var mIsBanalServiceBoundByActivity: Boolean = false
    internal var currentNavRoute: String = NavRoutes.START_TRACKING
        set(value) {
            field = value
            BANALServiceRepository.getInstance(this).onForegroundRouteChanged(value)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) syncForegroundBanalBinding()
        }
    internal val mConnectionStatusListeners: LinkedList<BANALService.GetBanalServiceInterface.ConnectionStatusListener> = LinkedList()

    /* Broadcast Receivers to adapt title based on tracking state */
    internal val mStartTrackingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mDrawerController.startTrackingTitleRes = R.string.Tracking
            startInRideBatteryMonitoring()
        }
    }

    internal val mPauseTrackingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mDrawerController.startTrackingTitleRes = R.string.Pause
        }
    }

    internal val mStopTrackingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val isStopping = TrainingApplication.isStoppingWorkout() || TrackerService.isRunning()
            mDrawerController.startTrackingTitleRes = if (isStopping) R.string.saving_workout_tab else R.string.Start
            stopInRideBatteryMonitoring()
            clearBatteryAlertDeduplication()
        }
    }

    internal val mTrackingStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mDrawerController.startTrackingTitleRes = R.string.Start
            stopInRideBatteryMonitoring()
            clearBatteryAlertDeduplication()
            navigateToWorkoutsIfNeeded()
            syncForegroundBanalBinding()
            val workoutId = intent?.getLongExtra(TrackerService.WORKOUT_ID, -1L) ?: -1L
            checkSensorBatteryAfterWorkout(workoutId)

            val isFirstJubilee = intent?.getBooleanExtra(MilestoneAutoNamingManager.EXTRA_IS_FIRST_JUBILEE, false) ?: false
            if (isFirstJubilee) {
                val count = intent?.getIntExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_COUNT, 0) ?: 0
                val sportName = intent?.getStringExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_SPORT_NAME) ?: ""
                if (count > 0) {
                    firstJubileeCelebrationState = MilestoneAutoNamingManager.MilestoneCelebrationData(workoutId, count, sportName)
                }
            }

            // Evaluate post-workout N+1 garage nudge only when Jubilee & quota dialogs are inactive (REQ-SET-115.2)
            lifecycleScope.launch {
                val event = evaluatePostWorkoutGarageNudgeIfUnpreempted(
                    detector = GarageLeagueDetector(applicationContext),
                    isJubileeActive = { firstJubileeCelebrationState != null },
                    isQuotaSheetActive = {
                        SensorQuotaReconciliationManager.getInstance(applicationContext)
                            .keepExternalSensorDialogEvent.value != null
                    }
                )
                if (event != null) {
                    garageNudgeState = event
                }
            }
        }
    }

    private val mAntDependencyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            showSpecificInstallANTDialog()
        }
    }

    private val mAntAdapterMissingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            showANTAdapterMissingDialog()
        }
    }

    val tuningPreferencesDataStore: TuningPreferencesDataStore by lazy {
        TuningPreferencesDataStore.getInstance(applicationContext)
    }
    var isAntMissingAdapterDialogSuppressed: Boolean = false
        internal set
    internal var isAntMissingAdapterSuppressionLoaded: Boolean = false
    internal var hasPendingAntAdapterMissingBroadcast: Boolean = false
    internal var isPersistingAntMissingAdapterSuppression: Boolean = false

    var antDialogState: AntDialogState? by mutableStateOf(null)
    var showAntStatusSheet: Boolean by mutableStateOf(false)
    var firstJubileeCelebrationState: MilestoneAutoNamingManager.MilestoneCelebrationData? by mutableStateOf(null)
    var garageNudgeState: GarageNudgeEvent? by mutableStateOf(null)
    var showStartOrResumeDialogState: Boolean by mutableStateOf(false)
    var showGpsDisabledDialog: Boolean by mutableStateOf(false)
    var showHealthConnectRationaleSheet: Boolean by mutableStateOf(false)

    fun showSpecificInstallANTDialog() {
        if (antDialogState != null || showAntStatusSheet) {
            return
        }
        val dependencyName = AntPluginPcc.getMissingDependencyName() ?: ""
        val packageName = AntPluginPcc.getMissingDependencyPackageName() ?: ""
        antDialogState = AntDialogState.MissingDependency(
            dependencyName = dependencyName,
            packageName = packageName
        )
    }

    fun showANTAdapterMissingDialog() {
        if (isAntMissingAdapterDialogSuppressed || antDialogState != null || showAntStatusSheet) {
            return
        }
        if (!isAntMissingAdapterSuppressionLoaded) {
            hasPendingAntAdapterMissingBroadcast = true
            return
        }
        antDialogState = AntDialogState.MissingAdapter
    }

    /**
     * Synchronously marks the missing ANT+ adapter dialog as suppressed and closes it so
     * back-to-back broadcasts cannot reopen the popup before DataStore persistence completes
     * (ATT-9065 / REQ-UI-353).
     */
    internal fun onAntMissingAdapterDialogDismissed() {
        isAntMissingAdapterSuppressionLoaded = true
        hasPendingAntAdapterMissingBroadcast = false
        isPersistingAntMissingAdapterSuppression = true
        isAntMissingAdapterDialogSuppressed = true
        antDialogState = null
    }

    /**
     * Applies persisted suppression emissions from [TuningPreferencesDataStore.suppressAntMissingAdapterDialogFlow],
     * guarding cold-start broadcasts that arrive prior to initial DataStore hydration (ATT-9065 / REQ-UI-353).
     */
    internal fun applyAntMissingAdapterSuppressionState(suppressed: Boolean) {
        isAntMissingAdapterSuppressionLoaded = true
        if (isPersistingAntMissingAdapterSuppression) {
            if (suppressed) {
                isPersistingAntMissingAdapterSuppression = false
                isAntMissingAdapterDialogSuppressed = true
                hasPendingAntAdapterMissingBroadcast = false
            }
            return
        }
        isAntMissingAdapterDialogSuppressed = suppressed
        if (suppressed) {
            hasPendingAntAdapterMissingBroadcast = false
            if (antDialogState is AntDialogState.MissingAdapter) {
                antDialogState = null
            }
        } else if (hasPendingAntAdapterMissingBroadcast) {
            hasPendingAntAdapterMissingBroadcast = false
            showANTAdapterMissingDialog()
        }
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (DEBUG) Log.d(TAG, "onNewIntent")
        setIntent(intent)
        handleIntent(intent)
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun handleIntent(intent: Intent?) {
        if (intent == null || consumeHealthConnectRationaleIntent(intent)) {
            return
        }
        if (intent.getBooleanExtra(EXTRA_RESUME_INTERRUPTED_WORKOUT, false)) {
            intent.removeExtra(EXTRA_RESUME_INTERRUPTED_WORKOUT)
            intent.removeExtra(SELECTED_FRAGMENT)
            intent.removeExtra(EXTRA_DRAWER_ITEM_ID)
            mResumingFromInterruptedNotification = true
            try {
                NotificationManagerCompat.from(this).cancel(TrackerService.TRACKING_INTERRUPTED_NOTIFICATION_ID)
            } catch (e: Exception) {
                Log.e(TAG, "Error cancelling tracking interrupted notification: " + e.message, e)
            }
            mSelectedFragmentId = R.id.drawer_start_tracking
            navigateToDrawerItem(mSelectedFragmentId)
            chooseResume()
        } else if (intent.hasExtra(EXTRA_DRAWER_ITEM_ID)) {
            val drawerItemId = intent.getIntExtra(EXTRA_DRAWER_ITEM_ID, -1)
            intent.removeExtra(EXTRA_DRAWER_ITEM_ID)
            if (drawerItemId != -1) {
                mSelectedFragmentId = drawerItemId
                navigateToDrawerItem(mSelectedFragmentId)
            }
        } else if (intent.hasExtra(SELECTED_FRAGMENT)) {
            val selectedName = intent.getStringExtra(SELECTED_FRAGMENT)
            intent.removeExtra(SELECTED_FRAGMENT)
            if (selectedName != null) {
                handleSelectedFragmentExtra(selectedName)
            }
        }

        if (intent.getBooleanExtra(EXTRA_FILTER_CRITICAL_BATTERY, false)) {
            intent.removeExtra(EXTRA_FILTER_CRITICAL_BATTERY)
            try {
                val tabViewModel = ViewModelProvider(this)[DevicesTabbedViewModel::class.java]
                tabViewModel.setCriticalBatteryFilter()
            } catch (e: Exception) {
                Log.e(TAG, "Error applying critical battery filter from intent: " + e.message, e)
            }
        }

        setIntent(intent)
    }

    private fun consumeHealthConnectRationaleIntent(intent: Intent): Boolean {
        if (!isHealthConnectRationaleIntent(intent)) {
            return false
        }
        intent.action = null
        intent.removeCategory(CATEGORY_HEALTH_CONNECT_PERMISSIONS)
        showHealthConnectRationaleSheet = true
        setIntent(intent)
        return true
    }

    private fun handleSelectedFragmentExtra(selectedName: String) {
        try {
            val targetId = when (SelectedFragment.valueOf(selectedName)) {
                SelectedFragment.WORKOUT_LIST -> R.id.drawer_workouts
                SelectedFragment.START_OR_TRACKING -> R.id.drawer_start_tracking
                SelectedFragment.SENSORS -> R.id.drawer_my_sensors
            }
            mSelectedFragmentId = targetId
            navigateToDrawerItem(mSelectedFragmentId)
        } catch (_: IllegalArgumentException) {
            // Ignore unknown external fragment names safely.
        }
    }

    private lateinit var mStartTrackingFilter: IntentFilter

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal val mBanalConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (DEBUG) Log.i(TAG, "onServiceConnected")
            if (!mIsBanalServiceBoundByActivity) {
                runCatching { unbindService(this) }
                return
            }

            mBanalServiceComm = service as? BANALService.BANALServiceComm

            // create all the filters
            mBanalServiceComm?.let { comm ->
                lifecycleScope.launch(ioDispatcher) {
                    val filters = TrackingViewsRepository.getInstance(applicationContext).getAllFilterData()
                    for (filterData in filters) {
                        comm.createFilter(filterData)
                    }
                }
            }

            // inform listeners
            for (connectionStatusListener in mConnectionStatusListeners) {
                connectionStatusListener.connectedToBanalService()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (DEBUG) Log.i(TAG, "onServiceDisconnected")

            mBanalServiceComm = null

            // inform listeners
            for (connectionStatusListener in mConnectionStatusListeners) {
                connectionStatusListener.disconnectedFromBanalService()
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PROTECTED)
    internal val mDisconnectFromBANALServiceRunnable: Runnable = Runnable {
        disconnectFromBANALService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (DEBUG) Log.d(TAG, "onCreate")

        enableEdgeToEdge()

        // Async storage pre-warm + deferred Google Maps SDK initialization (REQ-STB-031.2, ATT-9903)
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(applicationContext)

        (application as? TrainingApplication)?.let { mTrainingApplication = it }

        mStartTrackingFilter = IntentFilter(TrainingApplication.REQUEST_START_TRACKING).apply {
            addAction(TrainingApplication.REQUEST_RESUME_FROM_PAUSED)
        }

        if (savedInstanceState != null) {
            restoreSavedInstanceState(savedInstanceState)
        }

        try {
            setContent {
                ATrainingTrackerTheme {
                    ATrainingTrackerApp(
                        activity = this,
                        drawerController = mDrawerController
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error initializing Compose content: ${e.message}")
        }

        if (savedInstanceState == null) {
            handleIntent(intent)
        }

        checkSensorBatteryOnLaunch()
        observeVehicleDrivingTrimFeedback()

        lifecycleScope.launch(ioDispatcher) {
            checkGpsEnabledIfPermitted()
            com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
                .recoverPendingWorkouts(applicationContext)
            runCatching {
                WorkoutRepository.getInstance(applicationContext).triggerHistoricalPowerPeakBackfillIfPending()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                Log.w(TAG, "Failed to launch historical power peak backfill", err)
            }
            com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
                .getInstance(applicationContext).triggerDriftedClusterHealIfPending()
        }

        scheduleAsyncPlayServicesCheck()
        observeNavigationEvents()
    }

    /**
     * Offloads Play Services availability check to an isolated IO coroutine so GMS Binder IPC
     * never blocks Frame 1 or couples to repository backfills (ATT-9893 / REQ-STB-033.3).
     */
    private fun scheduleAsyncPlayServicesCheck() {
        lifecycleScope.launch(ioDispatcher) {
            val status = runCatching {
                GooglePlayServicesUtil.isGooglePlayServicesAvailable(applicationContext)
            }.onFailure { err ->
                Log.w(TAG, "Failed to query Google Play Services availability", err)
            }.getOrNull() ?: return@launch

            if (status != com.google.android.gms.common.ConnectionResult.SUCCESS) {
                withContext(Dispatchers.Main.immediate) {
                    if (isFinishing || isDestroyed) return@withContext
                    val dialog = runCatching {
                        GooglePlayServicesUtil.getErrorDialog(
                            status,
                            this@MainActivityWithNavigation,
                            REQUEST_INSTALL_GOOGLE_PLAY_SERVICE
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to query Google Play Services error dialog", err)
                    }.getOrNull()
                    if (dialog != null) {
                        mPlayServicesErrorDialog = dialog
                        if (TrainingApplication.showInstallPlayServicesDialog()) {
                            dialog.show()
                        }
                    }
                }
            }
        }
    }

    private fun isAlreadyAtRootWorkoutsDestination(): Boolean = navController?.takeIf(::isNavGraphReady)?.let { c ->
        c.currentDestination?.route == NavRoutes.WORKOUTS_PATTERN &&
            c.currentBackStackEntry?.arguments?.getBoolean(NavRoutes.ARG_PUSHED) != true
    } ?: (mSelectedFragmentId == R.id.drawer_workouts &&
        (mPendingDrawerItemId == null || mPendingDrawerItemId == R.id.drawer_workouts))

    private fun navigateToWorkoutsIfNeeded(): Boolean {
        val navigated = if (isAlreadyAtRootWorkoutsDestination()) false else navigateToDrawerItem(R.id.drawer_workouts)
        mSelectedFragmentId = R.id.drawer_workouts
        mDrawerController.selectedItemId = R.id.drawer_workouts
        return navigated
    }

    private fun observeNavigationEvents() {
        WorkoutNavigationEvents.navigateToEditLiveData.observe(this) { if (it != null) navigateToWorkoutsIfNeeded() }

        WorkoutNavigationEvents.navigateToClusterLiveData.observe(this) { clusterId: Long? ->
            if (clusterId == null || clusterId <= 0) return@observe
            ViewModelProvider(this)[WorkoutClustersViewModel::class.java].selectClusterById(clusterId)
            if (isNavGraphReady(navController)) navController?.navigate(NavRoutes.locations(clusterId))
            WorkoutNavigationEvents.resetCluster()
        }

        WorkoutNavigationEvents.navigateToWorkoutLiveData.observe(this) { workoutId: Long? ->
            if (workoutId == null || workoutId <= 0) return@observe
            if (mSelectedFragmentId != R.id.drawer_workouts) {
                mSelectedFragmentId = R.id.drawer_workouts
                mDrawerController.selectedItemId = mSelectedFragmentId
                navigateToDrawerItem(R.id.drawer_workouts)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                tuningPreferencesDataStore.suppressAntMissingAdapterDialogFlow.collect {
                    applyAntMissingAdapterSuppressionState(it)
                }
            }
        }
        val repo = BANALServiceRepository.getInstance(this)
        repo.trackingMode.observe(this) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) syncForegroundBanalBinding()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { repo.isStoppingWorkout.collect(::syncDrawerTrackingTitle) }
        }
    }

    private fun syncDrawerTrackingTitle(isStopping: Boolean) {
        if (isStopping) mDrawerController.startTrackingTitleRes = R.string.saving_workout_tab
        else if (mDrawerController.startTrackingTitleRes == R.string.saving_workout_tab) {
            mDrawerController.startTrackingTitleRes = when (TrainingApplication.getTrackingMode()) {
                TrackingMode.PAUSED -> R.string.Pause
                TrackingMode.TRACKING -> R.string.Tracking
                else -> R.string.Start
            }
        }
    }

    override fun onStart() {
        super.onStart()
        BANALServiceRepository.getInstance(this).onActivityStarted()
    }

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onResume() {
        super.onResume()
        if (DEBUG) Log.d(TAG, "onResume")
        LauncherIconManager.notifyHostActivityResumed()

        mHandler.removeCallbacks(mDisconnectFromBANALServiceRunnable)
        syncForegroundBanalBinding()

        checkPreferences()

        applyDisplaySettings()

        // register receivers
        ContextCompat.registerReceiver(this, mStartTrackingReceiver, mStartTrackingFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, mPauseTrackingReceiver, IntentFilter(TrainingApplication.REQUEST_PAUSE_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, mStopTrackingReceiver, IntentFilter(TrainingApplication.REQUEST_STOP_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, mTrackingStoppedReceiver, IntentFilter(TrackerService.TRACKING_FINISHED_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, mAntDependencyReceiver, IntentFilter("com.atrainingtracker.ANT_DEPENDENCY_MISSING"), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, mAntAdapterMissingReceiver, IntentFilter("com.atrainingtracker.ADAPTER_NOT_DETECTED"), ContextCompat.RECEIVER_NOT_EXPORTED)

        if (com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper.isIgnoringBatteryOptimizations(this)) {
            com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper.resetBatteryKillCount(this)
        }

        try {
            com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
                .getInstance(this).refreshPurchases()
            com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
                .getInstance(this).triggerDowngradeReconciliationCheck()
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Monetization resume check deferred", e) }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            BANALService.checkOrInitializeLocationDevices()
        }

        checkUnfinishedWorkout()
        startInRideBatteryMonitoring()
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun checkUnfinishedWorkout() {
        if (mResumingFromInterruptedNotification) {
            mResumingFromInterruptedNotification = false
            return
        }
        if (!TrainingApplication.isTracking() && !TrainingApplication.isStoppingWorkout()) {
            lifecycleScope.launch(ioDispatcher) {
                val hasUnfinished = WorkoutRepository.getInstance(applicationContext).hasUnfinishedWorkout()
                if (hasUnfinished) {
                    withContext(Dispatchers.Main) {
                        if (!isFinishing && !isDestroyed && !showStartOrResumeDialogState) {
                            showStartOrResumeDialog()
                        }
                    }
                }
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PROTECTED)
    @JvmName("checkPreferences")
    internal fun checkPreferences() {
        if (TrainingApplication.uploadToStrava() && TrainingApplication.getStravaAccessToken() == null) {
            TrainingApplication.setUploadToStrava(false)
        }

        if (TrainingApplication.uploadToDropbox() && TrainingApplication.readDropboxCredential() == null) {
            Log.i(TAG, "Dropbox enabled but credentials missing; resetting uploadToDropbox to false")
            TrainingApplication.setUploadToDropbox(false)
        }

        if (TrainingApplication.uploadToGoogleDrive()) {
            val token = TrainingApplication.getGoogleDriveAuthToken()
            val hasAccount = GoogleDriveAuthManager.hasSignedInAccount(this)
            if (token.isNullOrBlank() && !hasAccount) {
                Log.i(TAG, "Google Drive enabled but credentials missing; resetting uploadToGoogleDrive to false")
                TrainingApplication.setUploadToGoogleDrive(false)
            } else {
                lifecycleScope.launch(ioDispatcher) {
                    try {
                        var effectiveToken = token
                        if (effectiveToken.isNullOrBlank() && hasAccount) {
                            effectiveToken = GoogleDriveAuthManager.refreshTokenSync(this@MainActivityWithNavigation).getOrNull()
                        }
                        if (!effectiveToken.isNullOrBlank()) {
                            ExportManager.recoverStuckGoogleDriveExports(this@MainActivityWithNavigation)
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to recover stuck Google Drive exports on startup", e)
                    }
                }
            }
        }

        if (TrainingApplication.uploadToStrava() && TrainingApplication.getStravaTokenExpiresAt() == 0) {
            Log.i(TAG, "migrating to new Strava OAuth")
            StravaHelper.requestAccessToken(this)
        }
    }

    fun applyDisplaySettings() {
        window.decorView.keepScreenOn = TrainingApplication.keepScreenOn()

        if (TrainingApplication.NoUnlocking()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(false)
            } else {
                @Suppress("DEPRECATION")
                window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
        }

        if (TrainingApplication.forcePortrait()) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        val mode = TrainingApplication.getDisplayBrightnessMode()
        val lp = window.attributes
        when (mode) {
            DisplayBrightnessMode.SYSTEM -> {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            DisplayBrightnessMode.CUSTOM -> {
                lp.screenBrightness = TrainingApplication.getCustomDisplayBrightness()
            }
            DisplayBrightnessMode.AUTO -> {
                // In AUTO mode, brightness is dynamically managed by BatterySaverController in TrackingTabsScreen
            }
        }
        window.attributes = lp
    }

    /**
     * Optional hardware key event interceptor (REQ-TRK-054.2, ATT-5905).
     * When registered and returns true, event consumption is complete and system handling is bypassed.
     */
    var hardwareKeyInterceptor: ((KeyEvent) -> Boolean)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (hardwareKeyInterceptor?.invoke(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (DEBUG) Log.i(TAG, "onActivityResult: requestCode=$requestCode, resultCode=$resultCode")

        when (requestCode) {
            REQUEST_INSTALL_GOOGLE_PLAY_SERVICE -> {
                GoogleMapsAvailabilityGuard.invalidateCache()
                GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(applicationContext)
                if (GooglePlayServicesUtil.isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS) {
                    // Google Play Services available
                }
            }
            else -> {
                if (DEBUG) Log.i(TAG, "requestCode not handled")
                super.onActivityResult(requestCode, resultCode, data)
            }
        }
    }

    @VisibleForTesting
    internal fun restoreSavedInstanceState(savedInstanceState: Bundle) {
        mSelectedFragmentId = savedInstanceState.getInt(SELECTED_FRAGMENT_ID, DEFAULT_SELECTED_FRAGMENT_ID)
        mDrawerController.selectedItemId = mSelectedFragmentId
        showStartOrResumeDialogState = savedInstanceState.getBoolean(STATE_SHOW_START_OR_RESUME_DIALOG, false)
        showGpsDisabledDialog = savedInstanceState.getBoolean(STATE_SHOW_GPS_DISABLED_DIALOG, false)
        showHealthConnectRationaleSheet = savedInstanceState.getBoolean(
            STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET,
            false
        )
    }

    @VisibleForTesting
    internal fun saveUiInstanceState(outState: Bundle) {
        outState.putInt(SELECTED_FRAGMENT_ID, mSelectedFragmentId)
        outState.putBoolean(STATE_SHOW_START_OR_RESUME_DIALOG, showStartOrResumeDialogState)
        outState.putBoolean(STATE_SHOW_GPS_DISABLED_DIALOG, showGpsDisabledDialog)
        outState.putBoolean(STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET, showHealthConnectRationaleSheet)
    }

    public override fun onSaveInstanceState(outState: Bundle) {
        if (DEBUG) Log.i(TAG, "onSaveInstanceState")

        saveUiInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    private inline fun runGuardedExternalLaunch(isExternal: Boolean, launch: () -> Unit) {
        val armedHere = isExternal && LauncherIconManager.armExternalNavigationIfIdleForSingleton()
        var succeeded = false
        try {
            launch()
            succeeded = true
        } finally {
            if (armedHere && !succeeded) LauncherIconManager.clearExternalNavigationSuppressionIfInitialized()
        }
    }

    override fun startActivity(intent: Intent, options: Bundle?) =
        runGuardedExternalLaunch(isExternalActivityIntent(intent, packageName)) {
            super.startActivity(intent, options)
        }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) =
        runGuardedExternalLaunch(isExternalActivityIntent(intent, packageName)) {
            super.startActivityForResult(intent, requestCode, options)
        }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?
    ) = runGuardedExternalLaunch(isExternal = true) {
        super.startIntentSenderForResult(
            intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options
        )
    }

    public override fun onPause() {
        LauncherIconManager.notifyHostActivityPaused()
        super.onPause()
        if (DEBUG) Log.d(TAG, "onPause")

        safeUnregisterReceiver(mStartTrackingReceiver, TAG)
        safeUnregisterReceiver(mPauseTrackingReceiver, TAG)
        safeUnregisterReceiver(mStopTrackingReceiver, TAG)
        safeUnregisterReceiver(mTrackingStoppedReceiver, TAG)
        safeUnregisterReceiver(mAntDependencyReceiver, TAG)
        safeUnregisterReceiver(mAntAdapterMissingReceiver, TAG)

        if (!TrainingApplication.isTracking()) {
            stopInRideBatteryMonitoring()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            unbindActivityBanalConnection()
            BANALServiceRepository.getInstance(this).onActivityStopped()
            if (!TrainingApplication.isTracking()) {
                disconnectFromBANALService()
            }
        }
    }

    public override fun onDestroy() {
        super.onDestroy()
        if (DEBUG) Log.d(TAG, "onDestroy")

        stopInRideBatteryMonitoring()

        mHandler.removeCallbacks(mDisconnectFromBANALServiceRunnable)
        disconnectFromBANALService(preserveRepoAcrossConfigChange = isChangingConfigurations)

        mPlayServicesErrorDialog?.let { dialog ->
            if (dialog.isShowing) {
                dialog.dismiss()
            }
            mPlayServicesErrorDialog = null
        }
    }

    @Deprecated("Deprecated in Java")
    fun onNavigationItemSelected(menuItem: MenuItem?): Boolean {
        if (menuItem == null) {
            return false
        }
        return navigateToDrawerItem(menuItem.itemId)
    }

    fun navigateToDrawerItem(itemId: Int): Boolean {
        if (DEBUG) Log.i(TAG, "navigateToDrawerItem: $itemId")

        mDrawerController.closeDrawer()

        val route = NavRoutes.fromDrawerItemId(itemId)
        if (route != null) {
            if (itemId == R.id.drawer_start_tracking || (mSelectedFragmentId == R.id.drawer_workouts && itemId != R.id.drawer_workouts)) {
                MyPreferenceManager.getInstance(applicationContext).clearWorkoutFilterCriteria()
            }
            if (itemId == R.id.drawer_start_tracking || (mSelectedFragmentId == R.id.drawer_routes && itemId != R.id.drawer_routes)) {
                MyPreferenceManager.getInstance(applicationContext).clearRouteFilterCriteria()
            }
            if (itemId == R.id.drawer_start_tracking || (mSelectedFragmentId == R.id.drawer_my_locations && itemId != R.id.drawer_my_locations)) {
                MyPreferenceManager.getInstance(applicationContext).clearClusterFilterCriteria()
            }
            mSelectedFragmentId = itemId
            mDrawerController.selectedItemId = itemId

            val controller = navController
            if (!isNavGraphReady(controller)) {
                mPendingDrawerItemId = itemId
            } else {
                controller!!.navigate(route) {
                    popUpTo(controller.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = route != NavRoutes.START_TRACKING
                }
            }
            if (itemId == R.id.drawer_start_tracking && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                startInRideBatteryMonitoring()
            }
            return true
        }

        val sheetType = NavRoutes.toSettingsBottomSheetType(itemId)
        if (sheetType != null) {
            mDrawerController.activeBottomSheet = sheetType
            return false
        }

        if (itemId == R.id.drawer_privacy_policy) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.url_privacy)))
            startActivity(browserIntent)
            return true
        }

        Log.d(TAG, "setting a new content destination not yet implemented: $itemId")
        Toast.makeText(this, R.string.destination_not_yet_implemented, Toast.LENGTH_SHORT).show()
        return false
    }

    fun openDrawer() {
        mDrawerController.openDrawer()
    }

    fun closeDrawer() {
        mDrawerController.closeDrawer()
    }

    /**
     * Callback invoked when an [ActivityType] is selected from the tracking tabs sport selection dialog.
     * Directly transitions the Activity-scoped [TrackingTabsViewModel] into [ScreenMode.CONFIGURATION]
     * for the selected activity type and switches navigation to the tracking screen.
     */
    fun onActivityTypeSelected(activityType: ActivityType) {
        val trackingTabsViewModel = androidx.lifecycle.ViewModelProvider(
            this,
            TrackingTabsViewModelFactory(application)
        )[TrackingTabsViewModel::class.java]
        trackingTabsViewModel.setExplicitActivityType(activityType)
        trackingTabsViewModel.setScreenMode(ScreenMode.CONFIGURATION)
        navigateToDrawerItem(R.id.drawer_start_tracking)
    }

    fun navigateToFilteredWorkouts(stats: StatsData) {
        val criteria = WorkoutFilterCriteria(
            startDateS = stats.startTimeS?.takeIf { it > 0 },
            endDateS = stats.endTimeS?.takeIf { it > 0 },
            sportTypeId = stats.filterSportTypeId?.takeIf { it != -1L },
            equipmentId = stats.filterEquipmentId?.takeIf { it != -1L }
        )
        val summariesViewModel = androidx.lifecycle.ViewModelProvider(this)[WorkoutSummariesViewModel::class.java]
        summariesViewModel.setFilterCriteria(criteria)
        val controller = navController
        if (isNavGraphReady(controller)) {
            controller!!.navigate(NavRoutes.workouts(pushed = true))
        } else {
            navigateToDrawerItem(R.id.drawer_workouts)
        }
    }

    fun startWorkoutSummaryListFromPeriod(
        periodSummary: PeriodSummary,
        bSportType: BSportType?,
        scrollToWorkoutId: Long?
    ) {
        val criteria = WorkoutFilterCriteria(
            startDateS = periodSummary.startTimestampS.takeIf { it > 0 },
            endDateS = periodSummary.endTimestampS.takeIf { it > 0 },
            bSportType = bSportType
        )
        val summariesViewModel = androidx.lifecycle.ViewModelProvider(this)[WorkoutSummariesViewModel::class.java]
        summariesViewModel.setFilterCriteria(criteria)
        val controller = navController
        if (isNavGraphReady(controller)) {
            controller!!.navigate(NavRoutes.workouts(pushed = true))
        } else {
            navigateToDrawerItem(R.id.drawer_workouts)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (DEBUG) Log.i(TAG, "onOptionsItemSelected")
        return when (item.itemId) {
            android.R.id.home -> {
                openDrawer()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    protected fun getActivityType(): ActivityType {
        val comm = mBanalServiceComm
        return if (comm == null) {
            ActivityType.getDefaultActivityType()
        } else {
            comm.activityType
        }
    }

    @Deprecated("Replaced by non-blocking checkSensorBatteryAfterWorkout (ATT-2192)")
    protected fun checkBatteryStatus() {
        checkSensorBatteryAfterWorkout(-1L)
    }

    internal fun checkSensorBatteryAfterWorkout(workoutId: Long) {
        lifecycleScope.launch(ioDispatcher) {
            try {
                val devRepo = DeviceDataRepository.getInstance(applicationContext)
                val activeDeviceIds = if (workoutId > 0) {
                    devRepo.getActiveDeviceIdsForWorkout(workoutId)
                } else {
                    emptyList()
                }

                val allCritical = devRepo.getCriticalBatteryDevices(LOW_BATTERY_WARNING_LEVEL)
                val criticalDevices = if (activeDeviceIds.isNotEmpty()) {
                    allCritical.filter { activeDeviceIds.contains(it.deviceId) }
                } else if (workoutId <= 0) {
                    allCritical
                } else {
                    emptyList()
                }

                if (criticalDevices.isNotEmpty()) {
                    // 1. Post Android System Notification
                    SensorBatteryNotificationManager(applicationContext).showLowBatteryNotification(criticalDevices)

                    // 2. Emit In-App Material 3 Snackbar Alert
                    emitLowBatterySnackbar(criticalDevices)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error checking sensor battery after workout: ${e.message}", e)
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal var mInRideBatteryMonitoringJob: Job? = null

    /**
     * Evaluates persisted low-battery paired sensors once per app process on cold launch
     * when idle and not recovering an active or interrupted workout (REQ-UI-356, ATT-9938).
     */
    internal fun checkSensorBatteryOnLaunch() {
        if (shouldSkipColdLaunchBatteryCheck() || sHasPerformedColdLaunchBatteryCheck.get()) {
            return
        }
        lifecycleScope.launch(ioDispatcher) {
            evaluateColdLaunchBatteryCheck()
        }
    }

    private fun shouldSkipColdLaunchBatteryCheck(): Boolean =
        TrainingApplication.isTracking() ||
            mResumingFromInterruptedNotification ||
            TrainingApplication.isResumeFromCrash()

    private fun evaluateColdLaunchBatteryCheck() {
        try {
            if (shouldSkipColdLaunchBatteryCheck() ||
                WorkoutRepository.getInstance(applicationContext).hasUnfinishedWorkout() ||
                !sHasPerformedColdLaunchBatteryCheck.compareAndSet(false, true)
            ) {
                return
            }
            val devRepo = DeviceDataRepository.getInstance(applicationContext)
            val criticalDevices = devRepo.getCriticalBatteryDevices(LOW_BATTERY_WARNING_LEVEL)
                .filter { devRepo.isPaired(it.deviceId) }
            val newlyAlerted = recordAlertedDevices(criticalDevices)
            emitLowBatterySnackbar(newlyAlerted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error checking sensor battery on launch: ${e.message}", e)
        }
    }

    private fun recordAlertedDevices(devices: List<CriticalBatteryDevice>): List<CriticalBatteryDevice> {
        if (devices.isEmpty()) return emptyList()
        return synchronized(sBatteryAlertLock) {
            devices.filter { dev ->
                if (dev.batteryPercentage <= CRITICAL_BATTERY_LEVEL) {
                    val addedCritical = mInRideCriticalAlertedSensorIds.add(dev.deviceId)
                    mInRideAlertedSensorIds.add(dev.deviceId)
                    addedCritical
                } else {
                    mInRideAlertedSensorIds.add(dev.deviceId)
                }
            }
        }
    }

    private fun clearBatteryAlertDeduplication() {
        synchronized(sBatteryAlertLock) {
            mInRideAlertedSensorIds.clear()
            mInRideCriticalAlertedSensorIds.clear()
        }
    }

    private fun emitLowBatterySnackbar(criticalDevices: List<CriticalBatteryDevice>) {
        if (criticalDevices.isEmpty()) return
        val message = if (criticalDevices.size == 1) {
            val dev = criticalDevices[0]
            getString(R.string.sensor_battery_snackbar_single, dev.name, dev.batteryPercentage)
        } else {
            val names = criticalDevices.joinToString(", ") { "${it.name} (${it.batteryPercentage}%)" }
            getString(R.string.sensor_battery_snackbar_many, criticalDevices.size, names)
        }
        val minBattery = criticalDevices.minOf { it.batteryPercentage }
        val severity = if (criticalDevices.any { it.batteryPercentage <= CRITICAL_BATTERY_LEVEL }) {
            WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL
        } else {
            WorkoutNavigationEvents.BatteryAlertSeverity.WARNING
        }
        WorkoutNavigationEvents.triggerLowBatteryAlert(
            WorkoutNavigationEvents.LowBatteryAlert(
                message = message,
                deviceNames = criticalDevices.map { it.name },
                severity = severity,
                lowestBatteryPercentage = minBattery
            )
        )
    }

    internal fun startInRideBatteryMonitoring() {
        if (mInRideBatteryMonitoringJob?.isActive == true) return
        mInRideBatteryMonitoringJob = lifecycleScope.launch(ioDispatcher) {
            DeviceDataRepository.deviceBatteryUpdates.collect { (deviceId, percentage) ->
                processLiveBatteryUpdate(deviceId, percentage)
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun processLiveBatteryUpdate(deviceId: Long, percentage: Int) {
        try {
            if (percentage !in 0..LOW_BATTERY_WARNING_LEVEL) return
            val devRepo = DeviceDataRepository.getInstance(applicationContext)
            if (!devRepo.isPaired(deviceId)) return
            val shouldAlert = synchronized(sBatteryAlertLock) {
                if (percentage <= CRITICAL_BATTERY_LEVEL) {
                    if (mInRideCriticalAlertedSensorIds.add(deviceId)) {
                        mInRideAlertedSensorIds.add(deviceId)
                        true
                    } else {
                        false
                    }
                } else {
                    mInRideAlertedSensorIds.add(deviceId)
                }
            }
            if (shouldAlert) {
                val deviceName = devRepo.getDeviceName(deviceId) ?: getString(R.string.sensor)
                emitLowBatterySnackbar(listOf(CriticalBatteryDevice(deviceName, percentage, deviceId)))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error processing live battery update: ${e.message}", e)
        }
    }

    internal fun stopInRideBatteryMonitoring() {
        mInRideBatteryMonitoringJob?.cancel()
        mInRideBatteryMonitoringJob = null
    }

    override fun onPreferenceStartScreen(preferenceFragmentCompat: PreferenceFragmentCompat, preferenceScreen: PreferenceScreen): Boolean {
        if (DEBUG) Log.i(TAG, "onPreferenceStartScreen: " + preferenceScreen.key)
        val key = preferenceScreen.key
        when (key) {
            "sportTypes" -> {
                navigateToDrawerItem(R.id.drawer_sport_types)
                return true
            }
            "cloudUpload" -> {
                mDrawerController.activeBottomSheet = SettingsBottomSheetType.DROPBOX
                return true
            }
            TrainingApplication.PREFERENCE_SCREEN_STRAVA -> {
                mDrawerController.activeBottomSheet = SettingsBottomSheetType.STRAVA
                return true
            }
            "search_settings" -> {
                mDrawerController.activeBottomSheet = SettingsBottomSheetType.SEARCH
                return true
            }
            else -> {
                Log.d(TAG, "unknown key: $key")
                return false
            }
        }
    }

    override fun registerConnectionStatusListener(connectionStatusListener: BANALService.GetBanalServiceInterface.ConnectionStatusListener?) {
        if (connectionStatusListener != null) {
            mConnectionStatusListeners.add(connectionStatusListener)
        }
    }

    override fun getBanalServiceComm(): BANALService.BANALServiceComm? {
        return mBanalServiceComm
    }

    private fun bindActivityBanalConnection() {
        if (mIsBanalServiceBoundByActivity || mBanalServiceComm != null) return
        mIsBanalServiceBoundByActivity = true
        var bound = false
        try {
            bound = bindService(Intent(this, BANALService::class.java), mBanalConnection, Context.BIND_AUTO_CREATE)
        } finally {
            if (!bound && mBanalServiceComm == null) mIsBanalServiceBoundByActivity = false
        }
    }

    private fun unbindActivityBanalConnection() {
        if (!mIsBanalServiceBoundByActivity && mBanalServiceComm == null) return
        mIsBanalServiceBoundByActivity = false; mBanalServiceComm = null
        try { unbindService(mBanalConnection) } catch (e: Exception) {
            Log.w(TAG, "Error unbinding from BANALService: " + e.message)
        }
    }

    private fun syncForegroundBanalBinding() {
        val repo = BANALServiceRepository.getInstance(this)
        val keepAlive = BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(
            TrainingApplication.isTracking(), true, currentNavRoute
        )
        if (keepAlive) {
            bindActivityBanalConnection(); repo.acquireForegroundHostBinding()
        } else {
            unbindActivityBanalConnection(); repo.releaseForegroundHostBinding()
            repo.onForegroundRouteChanged(currentNavRoute)
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun disconnectFromBANALService(preserveRepoAcrossConfigChange: Boolean = false) {
        if (DEBUG) Log.i(TAG, "disconnectFromBANALService")
        unbindActivityBanalConnection()
        val repo = BANALServiceRepository.getInstance(this)
        if (!preserveRepoAcrossConfigChange) repo.releaseForegroundHostBinding()
        if (!TrainingApplication.isTracking() && !preserveRepoAcrossConfigChange) {
            if (DEBUG) Log.i(TAG, "Stopping BANALService process (not tracking)")
            repo.forceUnbindFromBANALService()
            stopService(Intent(this, BANALService::class.java))
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun checkGpsEnabledIfPermitted() {
        if (!TrainingApplication.trackLocation()) {
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val locationManager = getSystemService(LOCATION_SERVICE) as? LocationManager ?: return
        try {
            val provider = locationManager.getProvider(LocationManager.GPS_PROVIDER)
            if (provider != null && !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                showGPSDisabledAlertToUser()
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException while checking GPS provider: ${e.message}")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "IllegalArgumentException while checking GPS provider: ${e.message}")
        }
    }

    private fun observeVehicleDrivingTrimFeedback() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                VehicleDrivingAlertStateRepository.trimFeedback.collect { feedback ->
                    if (feedback != null) {
                        VehicleDrivingAlertStateRepository.consumeTrimFeedback()
                        showVehicleDrivingTrimFeedbackToast(feedback)
                    }
                }
            }
        }
    }

    private fun showVehicleDrivingTrimFeedbackToast(feedback: VehicleDrivingTrimFeedback) {
        val message = when (feedback) {
            is VehicleDrivingTrimFeedback.Applied -> getString(
                R.string.vehicle_driving_trim_applied_feedback,
                TimeFormatter().format_with_units(feedback.trimmedDurationS),
                DistanceFormatter().format_with_units(feedback.trimmedDistanceM)
            )
            is VehicleDrivingTrimFeedback.FallbackUnmodified ->
                getString(R.string.vehicle_driving_trim_fallback_feedback)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showGPSDisabledAlertToUser() {
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                return@runOnUiThread
            }
            showGpsDisabledDialog = true
        }
    }

    fun showStartOrResumeDialog() {
        showStartOrResumeDialogState = true
    }

    fun chooseStart() {
        try {
            NotificationManagerCompat.from(this).cancel(TrackerService.TRACKING_INTERRUPTED_NOTIFICATION_ID)
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling tracking interrupted notification: " + e.message, e)
        }
        TrainingApplication.setResumeFromCrash(false)
        lifecycleScope.launch(ioDispatcher) {
            try {
                WorkoutRepository.getInstance(applicationContext).discardOrFinishUnfinishedWorkout()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "chooseStart: failed to finalize unfinished workouts: ${e.message}", e)
            }
            evaluateColdLaunchBatteryCheck()
        }
    }

    fun chooseResume() {
        try {
            NotificationManagerCompat.from(this).cancel(TrackerService.TRACKING_INTERRUPTED_NOTIFICATION_ID)
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling tracking interrupted notification: " + e.message, e)
        }
        if (TrainingApplication.isTracking()) {
            Log.w(TAG, "chooseResume: already tracking, ignoring duplicate resume request")
            return
        }
        lifecycleScope.launch(ioDispatcher) {
            if (!WorkoutRepository.getInstance(applicationContext).hasUnfinishedWorkout()) {
                Log.w(TAG, "chooseResume: no unfinished workout found in database, ignoring resume request")
                return@launch
            }
            withContext(Dispatchers.Main) {
                TrainingApplication.setResumeFromCrash(true)
                sendBroadcast(Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(packageName))
            }
        }
    }
}

internal fun isExternalActivityIntent(intent: Intent?, ownPackageName: String): Boolean {
    val targetPackage = intent?.component?.packageName ?: intent?.`package`
    return intent != null && (targetPackage == null || targetPackage != ownPackageName)
}
