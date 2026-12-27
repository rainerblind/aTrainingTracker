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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.settings.PoolLengthUnit
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.FactoryResetConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.navigation.checkAreAllPermissionsGranted
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.PermissionOnboardingSheet
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.checkHasBackgroundLocationPermission
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.checkIsIgnoringBatteryOptimizationsSafe
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.BatteryOptimizationWarningBanner
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.launchBatteryOptimizationIntent
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import com.atrainingtracker.trainingtracker.ui.settings.radar.RadarSettingsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AftermathAnalysisSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AmoledBatterySaverSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.ClusterTuningSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.CockpitTypographySection
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.MorningCheckSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.NavigationSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PhysiologyModelsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PoolLengthPreset
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.RunningDynamicsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorsGpsFilterSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchTuningSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SwimmingSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.resolvePoolLengthPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated full-screen screen for Advanced Settings / Advanced Tuning (REQ-UI-357).
 * Decoupled from ModalBottomSheet gestures to eliminate accidental scroll dismissals.
 * Categories organized in 3-phase athletic lifecycle sequence.
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedTuningScreen(
    onNavigateBack: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    onSettingsChanged: (() -> Unit)? = null,
    tuningDataStoreOverride: TuningPreferencesDataStore? = null,
    preferenceManagerOverride: MyPreferenceManager? = null,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    swimActivatedLoader: (Context) -> Boolean = { SportTypesRepository.getInstance(it).isSwimSportTypeActivated() },
    sensorSearchLoader: (Context) -> SensorSearchPreferences = { SensorSearchPreferences.load(it) },
    stravaRadarSummaryLoader: () -> Boolean = { TrainingApplication.uploadStravaRadarSummary() },
    stravaRadarSummarySaver: (Boolean) -> Unit = { TrainingApplication.setUploadStravaRadarSummary(it) },
    sensorSearchSaver: (Context, SensorSearchPreferences) -> Unit = SensorSearchPreferences::save,
    sensorSearchResetter: (Context) -> Unit = { SensorSearchPreferences.reset(it) },
    swimActivator: (Context) -> Unit = { SportTypesRepository.getInstance(it).ensureSwimSportTypeExists() }
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val scope = rememberCoroutineScope()
    val tuningDataStore = remember(tuningDataStoreOverride, appContext) {
        tuningDataStoreOverride ?: TuningPreferencesDataStore.getInstance(appContext)
    }
    val persistedConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = null)
    val preferenceManager = remember(preferenceManagerOverride, appContext) {
        preferenceManagerOverride ?: MyPreferenceManager.getInstance(appContext)
    }
    val persistedWorkoutCardPrefs by preferenceManager.workoutCardPreferencesFlow.collectAsState(initial = null)
    val persistedWorkoutDetailPrefs by preferenceManager.workoutDetailPreferencesFlow.collectAsState(initial = null)
    val persistedWorkoutSectionsOrder by preferenceManager.workoutSectionsOrderFlow.collectAsState(initial = null)
    val persistedDetailTabs by preferenceManager.workoutDetailTabsOrderFlow.collectAsState(initial = null)

    var elevationXAxisDomain by remember {
        mutableStateOf(TuningPreferencesDefaults.ELEVATION_X_AXIS_DOMAIN)
    }
    var telemetryXAxisDomain by remember {
        mutableStateOf(TuningPreferencesDefaults.TELEMETRY_X_AXIS_DOMAIN)
    }
    var fullDimFactor by remember { mutableFloatStateOf(TuningPreferencesDefaults.FULL_DIM_FACTOR) }
    var mediumDimFactor by remember { mutableFloatStateOf(TuningPreferencesDefaults.MEDIUM_DIM_FACTOR) }
    var slopeFlat by remember { mutableFloatStateOf(TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD) }
    var slopeSteep by remember { mutableFloatStateOf(TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD) }
    var wakeupSec by remember { mutableIntStateOf(TuningPreferencesDefaults.WAKEUP_DURATION_SEC) }
    var downwardDelaySec by remember { mutableIntStateOf(TuningPreferencesDefaults.DOWNWARD_DELAY_SEC) }
    var gpsAccuracy by remember { mutableFloatStateOf(TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M) }
    var altitudeWindowSec by remember { mutableIntStateOf(TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC) }
    var slopeMinSpeed by remember { mutableFloatStateOf(TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS) }
    var paceCeilingMinKm by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM)
    }
    var postWorkoutErtsSmoothingEnabled by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED) }
    var cockpitFontFamily by remember { mutableStateOf(TuningPreferencesDefaults.COCKPIT_FONT_FAMILY) }
    var cockpitFontWeight by remember { mutableStateOf(TuningPreferencesDefaults.COCKPIT_FONT_WEIGHT) }
    var sensorFieldVariant by remember { mutableStateOf(TuningPreferencesDefaults.SENSOR_FIELD_VARIANT) }
    var sensorFieldCornerRadius by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.SENSOR_FIELD_CORNER_RADIUS)
    }
    var sensorFieldBorderThickness by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.SENSOR_FIELD_BORDER_THICKNESS)
    }
    var sensorFieldBorderContrast by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.SENSOR_FIELD_BORDER_CONTRAST)
    }
    var routeSelectionRadiusKm by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_ROUTE_SELECTION_RADIUS_KM)
    }
    var navigationCueDismissDurationSec by remember {
        mutableIntStateOf(TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC)
    }
    var elevationSmoothingSigmaMeters by remember { mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_ELEVATION_SMOOTHING_SIGMA_METERS) }
    var showAntMissingAdapterWarnings by remember {
        mutableStateOf(!TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG)
    }
    var autoFollowUniqueRouteEnabled by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED)
    }
    var turnCueCountdownDistanceMeters by remember { mutableFloatStateOf(TuningPreferencesDefaults.TURN_CUE_COUNTDOWN_DISTANCE_METERS) }
    var climbScoringFormula by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_CLIMB_SCORING_FORMULA) }
    var clusterTolEndpoints by remember { mutableFloatStateOf(TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS) }
    var clusterTolApex by remember { mutableFloatStateOf(TuningPreferencesDefaults.CLUSTER_TOL_APEX) }
    var clusterTolDistance by remember { mutableFloatStateOf(TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE) }
    var clusterTolAltitudePos by remember { mutableFloatStateOf(TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS) }
    var clusterUseSportType by remember { mutableStateOf(TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE) }
    var clusterUseAltitudePos by remember { mutableStateOf(TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS) }
    var clusterScoreThreshold by remember { mutableFloatStateOf(TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD) }
    var askOnNewClusterDuringImport by remember {
        mutableStateOf(TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT)
    }
    var knownLocationsMinStarts by remember {
        mutableIntStateOf(TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS)
    }
    var enableCogganPowerMetrics by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_COGGAN_POWER_METRICS)
    }
    var showCogganPowerInWorkoutSummary by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_COGGAN_POWER_IN_WORKOUT_SUMMARY)
    }
    var enablePmcModel by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL) }
    var enableAerobicEfficiencyModel by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_AEROBIC_EFFICIENCY_MODEL)
    }
    var showAerobicEfficiencyInWorkoutSummary by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_AEROBIC_EFFICIENCY_IN_WORKOUT_SUMMARY)
    }
    var enableCriticalPowerModel by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL)
    }
    var showCriticalPowerInWorkoutSummary by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_CRITICAL_POWER_IN_WORKOUT_SUMMARY)
    }
    var enableCardioPowerDynamics by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS)
    }
    var showCardioPowerInWorkoutSummary by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_CARDIO_POWER_IN_WORKOUT_SUMMARY)
    }
    var dfaA1ThresholdT1 by remember { mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1) }
    var dfaA1ThresholdT2 by remember { mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2) }
    var hrvArtifactGateThresholdPercent by remember {
        mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT)
    }
    var rawSensorRetentionPolicy by remember { mutableStateOf(TuningPreferencesDefaults.RAW_SENSOR_RETENTION_POLICY) }
    var recordSmartphoneRawTelemetryEnabled by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_RECORD_SMARTPHONE_RAW_TELEMETRY_ENABLED) }
    var carDrivingReminderEnabled by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_ENABLED)
    }
    var carDrivingReminderAudioEnabled by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_CAR_DRIVING_REMINDER_AUDIO_ENABLED)
    }
    var enableMorningSleepAndWellness by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_SLEEP_AND_WELLNESS) }
    var enableSleepDurationAndQuality by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY) }
    var sleepInputMode by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_SLEEP_INPUT_MODE) }
    var enableMorningEnergy by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_ENERGY) }
    var enableMuscleSoreness by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_MUSCLE_SORENESS) }
    var enableContextTags by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_ENABLE_CONTEXT_TAGS) }
    var showMorningCheckOnStartScreen by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN) }
    var morningCheckCutoffHour by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_MORNING_CHECK_CUTOFF_HOUR) }
    var persistedSwimActivated by remember { mutableStateOf(false) }
    var isSwimActivated by remember { mutableStateOf(false) }
    var defaultPoolLengthMeters by remember { mutableFloatStateOf(TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_METERS) }
    var defaultPoolLengthUnit by remember { mutableStateOf(TuningPreferencesDefaults.DEFAULT_POOL_LENGTH_UNIT) }
    var selectedPoolLengthPreset by remember { mutableStateOf(PoolLengthPreset.M_25) }
    var showStepLength by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_STEP_LENGTH)
    }
    var showVerticalOscillation by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_OSCILLATION)
    }
    var showGroundContactTime by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_TIME)
    }
    var showVerticalRatio by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_RATIO)
    }
    var showGroundContactBalance by remember {
        mutableStateOf(TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_BALANCE)
    }
    var sensorSearchPrefs by remember { mutableStateOf(SensorSearchPreferences()) }
    var stagedRadarConfig by remember { mutableStateOf(TuningConfig()) }
    var stagedStravaRadarSummary by remember { mutableStateOf(false) }
    var isIoPrefsHydrated by remember { mutableStateOf(false) }

    var workoutCardPrefs by remember { mutableStateOf(WorkoutCardSectionPreferences()) }
    var isAftermathPrefsInitialized by remember { mutableStateOf(false) }
    var workoutDetailPrefs by remember { mutableStateOf(WorkoutDetailPreferences()) }
    var isDetailPrefsInitialized by remember { mutableStateOf(false) }
    var workoutSectionsOrder by remember { mutableStateOf(WorkoutSectionType.DEFAULT_ORDER) }
    var isSectionsOrderInitialized by remember { mutableStateOf(false) }
    var workoutDetailTabs by remember { mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS) }
    var isDetailTabsInitialized by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var showResetConfirmDialog by rememberSaveable { mutableStateOf(false) }

    var expandedSections by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showPermissionOnboardingSheet by rememberSaveable { mutableStateOf(false) }
    var areAllPermissionsReady by remember {
        mutableStateOf(checkAreAllPermissionsGranted(context) && checkHasBackgroundLocationPermission(context))
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(checkIsIgnoringBatteryOptimizationsSafe(context))
    }
    var isBatteryBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                areAllPermissionsReady = checkAreAllPermissionsGranted(context) && checkHasBackgroundLocationPermission(context)
                isIgnoringBatteryOptimizations = checkIsIgnoringBatteryOptimizationsSafe(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun isSectionExpanded(section: TuningSection): Boolean = expandedSections.contains(section.name)
    fun toggleSection(section: TuningSection) {
        expandedSections = if (expandedSections.contains(section.name)) expandedSections - section.name else expandedSections + section.name
    }

    LaunchedEffect(appContext) {
        val (swimActive, loadedSearchPrefs, loadedStravaRadar) = withContext(ioDispatcher) {
            fun <T> safeLoad(default: T, loader: () -> T): T = try { loader() }
                catch (e: CancellationException) { throw e }
                catch (_: java.io.IOException) { default }
                catch (_: RuntimeException) { default }
            Triple(
                safeLoad(false) { swimActivatedLoader(appContext) },
                safeLoad(SensorSearchPreferences()) { sensorSearchLoader(appContext) },
                safeLoad(false) { stravaRadarSummaryLoader() }
            )
        }
        persistedSwimActivated = swimActive
        isSwimActivated = swimActive
        sensorSearchPrefs = loadedSearchPrefs
        stagedStravaRadarSummary = loadedStravaRadar
        isIoPrefsHydrated = true
    }

    LaunchedEffect(persistedWorkoutCardPrefs) {
        persistedWorkoutCardPrefs?.let {
            if (!isAftermathPrefsInitialized) {
                workoutCardPrefs = it
                isAftermathPrefsInitialized = true
            }
        }
    }
    LaunchedEffect(persistedWorkoutDetailPrefs) {
        persistedWorkoutDetailPrefs?.let {
            if (!isDetailPrefsInitialized) {
                workoutDetailPrefs = it
                isDetailPrefsInitialized = true
            }
        }
    }
    LaunchedEffect(persistedWorkoutSectionsOrder) {
        persistedWorkoutSectionsOrder?.let {
            if (!isSectionsOrderInitialized) {
                workoutSectionsOrder = it
                isSectionsOrderInitialized = true
            }
        }
    }
    LaunchedEffect(persistedDetailTabs) {
        val tabs = persistedDetailTabs
        if (!isDetailTabsInitialized && tabs != null) {
            workoutDetailTabs = tabs
            isDetailTabsInitialized = true
        }
    }

    fun applyCoreAndMapConfig(config: TuningConfig) {
        elevationXAxisDomain = config.elevationXAxisDomain
        telemetryXAxisDomain = config.telemetryXAxisDomain
        cockpitFontFamily = config.cockpitFontFamily
        cockpitFontWeight = config.cockpitFontWeight
        sensorFieldVariant = config.sensorFieldVariant
        sensorFieldCornerRadius = config.sensorFieldCornerRadius
        sensorFieldBorderThickness = config.sensorFieldBorderThickness
        sensorFieldBorderContrast = config.sensorFieldBorderContrast
        fullDimFactor = config.fullDimFactor
        mediumDimFactor = config.mediumDimFactor
        slopeFlat = config.slopeFlatThreshold
        slopeSteep = config.slopeSteepThreshold
        wakeupSec = config.wakeupDurationSec
        downwardDelaySec = config.downwardDelaySec
        gpsAccuracy = config.gpsAccuracyThresholdMeters
        altitudeWindowSec = config.altitudeFilterWindowSec
        slopeMinSpeed = config.slopeMinSpeedMps
        paceCeilingMinKm = config.paceCeilingMinKm
        postWorkoutErtsSmoothingEnabled = config.postWorkoutErtsSmoothingEnabled
        routeSelectionRadiusKm = config.routeSelectionRadiusKm
        navigationCueDismissDurationSec = config.navigationCueDismissDurationSec
        elevationSmoothingSigmaMeters = config.elevationSmoothingSigmaMeters
        showAntMissingAdapterWarnings = config.showAntMissingAdapterWarnings
        autoFollowUniqueRouteEnabled = config.autoFollowUniqueRouteEnabled
        turnCueCountdownDistanceMeters = config.turnCueCountdownDistanceMeters
        climbScoringFormula = config.climbScoringFormula
    }

    fun applyAnalyticsAndWorkoutConfig(config: TuningConfig) {
        clusterTolEndpoints = config.clusterTolEndpoints
        clusterTolApex = config.clusterTolApex
        clusterTolDistance = config.clusterTolDistance
        clusterTolAltitudePos = config.clusterTolAltitudePos
        clusterUseSportType = config.clusterUseSportType
        clusterUseAltitudePos = config.clusterUseAltitudePos
        clusterScoreThreshold = config.clusterScoreThreshold
        askOnNewClusterDuringImport = config.askOnNewClusterDuringImport
        knownLocationsMinStarts = config.knownLocationsMinStarts
        enablePmcModel = config.enablePmcModel
        enableCogganPowerMetrics = config.enableCogganPowerMetrics
        showCogganPowerInWorkoutSummary = config.showCogganPowerInWorkoutSummary
        enableAerobicEfficiencyModel = config.enableAerobicEfficiencyModel
        showAerobicEfficiencyInWorkoutSummary = config.showAerobicEfficiencyInWorkoutSummary
        enableCriticalPowerModel = config.enableCriticalPowerModel
        showCriticalPowerInWorkoutSummary = config.showCriticalPowerInWorkoutSummary
        enableCardioPowerDynamics = config.enableCardioPowerDynamics
        showCardioPowerInWorkoutSummary = config.showCardioPowerInWorkoutSummary
        dfaA1ThresholdT1 = config.dfaA1ThresholdT1
        dfaA1ThresholdT2 = config.dfaA1ThresholdT2
        hrvArtifactGateThresholdPercent = config.hrvArtifactGateThresholdPercent
        rawSensorRetentionPolicy = config.rawSensorRetentionPolicy
        recordSmartphoneRawTelemetryEnabled = config.recordSmartphoneRawTelemetryEnabled
        carDrivingReminderEnabled = config.carDrivingReminderEnabled
        carDrivingReminderAudioEnabled = config.carDrivingReminderAudioEnabled
        enableMorningSleepAndWellness = config.enableMorningSleepAndWellness
        enableSleepDurationAndQuality = config.enableSleepDurationAndQuality
        sleepInputMode = config.sleepInputMode
        enableMorningEnergy = config.enableMorningEnergy
        enableMuscleSoreness = config.enableMuscleSoreness
        enableContextTags = config.enableContextTags
        showMorningCheckOnStartScreen = config.showMorningCheckOnStartScreen
        morningCheckCutoffHour = config.morningCheckCutoffHour
        defaultPoolLengthMeters = config.defaultPoolLengthMeters
        defaultPoolLengthUnit = config.defaultPoolLengthUnit
        selectedPoolLengthPreset = resolvePoolLengthPreset(
            config.defaultPoolLengthMeters,
            config.defaultPoolLengthUnit
        )
        showStepLength = config.showStepLength
        showVerticalOscillation = config.showVerticalOscillation
        showGroundContactTime = config.showGroundContactTime
        showVerticalRatio = config.showVerticalRatio
        showGroundContactBalance = config.showGroundContactBalance
        stagedRadarConfig = config
    }

    fun applyConfig(config: TuningConfig) {
        applyCoreAndMapConfig(config)
        applyAnalyticsAndWorkoutConfig(config)
    }
    var isInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(persistedConfig) {
        val config = persistedConfig
        if (!isInitialized && config != null) {
            applyConfig(config)
            isInitialized = true
        }
    }
    val isAllHydrated = isInitialized && isAftermathPrefsInitialized && isDetailPrefsInitialized &&
        isSectionsOrderInitialized && isDetailTabsInitialized && isIoPrefsHydrated

    fun onResetToDefaults() {
        if (isSaving) return
        isSaving = true
        scope.launch {
            try {
                tuningDataStore.resetToDefaults()
                preferenceManager.setWorkoutCardPreferences(WorkoutCardSectionPreferences())
                workoutCardPrefs = WorkoutCardSectionPreferences()
                preferenceManager.setWorkoutDetailPreferences(WorkoutDetailPreferences())
                workoutDetailPrefs = WorkoutDetailPreferences()
                preferenceManager.setWorkoutSectionsOrder(WorkoutSectionType.DEFAULT_ORDER)
                workoutSectionsOrder = WorkoutSectionType.DEFAULT_ORDER
                preferenceManager.resetWorkoutDetailTabs()
                workoutDetailTabs = WorkoutDetailTabConfig.DEFAULT_TABS
                withContext(ioDispatcher) {
                    sensorSearchResetter(appContext)
                    stravaRadarSummarySaver(false)
                }
                sensorSearchPrefs = SensorSearchPreferences()
                stagedStravaRadarSummary = false
                isSwimActivated = persistedSwimActivated
                applyConfig(TuningConfig())
                isInitialized = true
                isAftermathPrefsInitialized = true
                isDetailPrefsInitialized = true
                isSectionsOrderInitialized = true
                isDetailTabsInitialized = true
                isIoPrefsHydrated = true
                onSettingsChanged?.invoke()
                Toast.makeText(appContext, R.string.reset_to_defaults_success, Toast.LENGTH_SHORT).show()
            } finally { isSaving = false }
        }
    }

    @Suppress("LongMethod")
    fun onSaveSettings() {
        if (!isAllHydrated || isSaving) return
        isSaving = true
        val baseConfig = persistedConfig ?: TuningConfig()
        val r = stagedRadarConfig
        val newConfig = baseConfig.copy(
            elevationXAxisDomain = elevationXAxisDomain, telemetryXAxisDomain = telemetryXAxisDomain,
            cockpitFontFamily = cockpitFontFamily, cockpitFontWeight = cockpitFontWeight,
            sensorFieldVariant = sensorFieldVariant, sensorFieldCornerRadius = sensorFieldCornerRadius,
            sensorFieldBorderThickness = sensorFieldBorderThickness, sensorFieldBorderContrast = sensorFieldBorderContrast,
            fullDimFactor = fullDimFactor, mediumDimFactor = mediumDimFactor,
            slopeFlatThreshold = slopeFlat, slopeSteepThreshold = slopeSteep,
            wakeupDurationSec = wakeupSec, downwardDelaySec = downwardDelaySec,
            gpsAccuracyThresholdMeters = gpsAccuracy, altitudeFilterWindowSec = altitudeWindowSec,
            slopeMinSpeedMps = slopeMinSpeed, postWorkoutErtsSmoothingEnabled = postWorkoutErtsSmoothingEnabled,
            rawSensorRetentionPolicy = rawSensorRetentionPolicy, recordSmartphoneRawTelemetryEnabled = recordSmartphoneRawTelemetryEnabled, paceCeilingMinKm = paceCeilingMinKm,
            routeSelectionRadiusKm = routeSelectionRadiusKm, navigationCueDismissDurationSec = navigationCueDismissDurationSec,
            elevationSmoothingSigmaMeters = elevationSmoothingSigmaMeters,
            suppressAntMissingAdapterDialog = !showAntMissingAdapterWarnings, autoFollowUniqueRouteEnabled = autoFollowUniqueRouteEnabled,
            turnCueCountdownDistanceMeters = turnCueCountdownDistanceMeters,
            climbScoringFormula = climbScoringFormula,
            clusterTolEndpoints = clusterTolEndpoints, clusterTolApex = clusterTolApex,
            clusterTolDistance = clusterTolDistance, clusterTolAltitudePos = clusterTolAltitudePos,
            clusterUseSportType = clusterUseSportType, clusterUseAltitudePos = clusterUseAltitudePos, clusterScoreThreshold = clusterScoreThreshold, askOnNewClusterDuringImport = askOnNewClusterDuringImport, knownLocationsMinStarts = knownLocationsMinStarts,
            enableCogganPowerMetrics = enableCogganPowerMetrics, showCogganPowerInWorkoutSummary = showCogganPowerInWorkoutSummary, enablePmcModel = enablePmcModel,
            enableAerobicEfficiencyModel = enableAerobicEfficiencyModel, showAerobicEfficiencyInWorkoutSummary = showAerobicEfficiencyInWorkoutSummary,
            enableCriticalPowerModel = enableCriticalPowerModel, showCriticalPowerInWorkoutSummary = showCriticalPowerInWorkoutSummary,
            enableCardioPowerDynamics = enableCardioPowerDynamics, showCardioPowerInWorkoutSummary = showCardioPowerInWorkoutSummary,
            dfaA1ThresholdT1 = dfaA1ThresholdT1, dfaA1ThresholdT2 = dfaA1ThresholdT2,
            hrvArtifactGateThresholdPercent = hrvArtifactGateThresholdPercent,
            enableMorningSleepAndWellness = enableMorningSleepAndWellness,
            enableSleepDurationAndQuality = enableSleepDurationAndQuality,
            sleepInputMode = sleepInputMode,
            enableMorningEnergy = enableMorningEnergy,
            enableMuscleSoreness = enableMuscleSoreness,
            enableContextTags = enableContextTags,
            showMorningCheckOnStartScreen = showMorningCheckOnStartScreen,
            morningCheckCutoffHour = morningCheckCutoffHour,
            defaultPoolLengthMeters = defaultPoolLengthMeters,
            defaultPoolLengthUnit = defaultPoolLengthUnit,
            carDrivingReminderEnabled = carDrivingReminderEnabled,
            carDrivingReminderAudioEnabled = carDrivingReminderAudioEnabled,
            showStepLength = showStepLength,
            showVerticalOscillation = showVerticalOscillation,
            showGroundContactTime = showGroundContactTime,
            showVerticalRatio = showVerticalRatio,
            showGroundContactBalance = showGroundContactBalance,
            radarOverlayMode = r.radarOverlayMode, radarEdgeSide = r.radarEdgeSide,
            radarSmartOverlayVehicleStyle = r.radarSmartOverlayVehicleStyle,
            radarAudioAlertMode = r.radarAudioAlertMode, radarAlertVolume = r.radarAlertVolume,
            radarSpeakerBoost = r.radarSpeakerBoost, radarAudioRoute = r.radarAudioRoute,
            radarHapticAlert = r.radarHapticAlert, radarBrakeLightEnabled = r.radarBrakeLightEnabled,
            radarPelotonAudioSync = r.radarPelotonAudioSync, radarSmartUrbanMute = r.radarSmartUrbanMute,
            radarSpatialAudioEnabled = r.radarSpatialAudioEnabled,
            radarSpeedPitchModulation = r.radarSpeedPitchModulation,
            radarTrafficOrientation = r.radarTrafficOrientation,
            radarLaneChangeTickEnabled = r.radarLaneChangeTickEnabled,
            radarClosePassThresholdM = r.radarClosePassThresholdM
        )
        scope.launch {
            try {
                tuningDataStore.saveTuningConfig(newConfig)
                preferenceManager.setWorkoutCardPreferences(workoutCardPrefs)
                preferenceManager.setWorkoutDetailPreferences(workoutDetailPrefs)
                preferenceManager.setWorkoutSectionsOrder(workoutSectionsOrder)
                preferenceManager.setWorkoutDetailTabs(workoutDetailTabs)
                val shouldActivateSwim = isSwimActivated && !persistedSwimActivated
                withContext(ioDispatcher) {
                    if (shouldActivateSwim) swimActivator(appContext)
                    sensorSearchSaver(appContext, sensorSearchPrefs)
                    stravaRadarSummarySaver(stagedStravaRadarSummary)
                }
                if (shouldActivateSwim) persistedSwimActivated = true
                onSettingsChanged?.invoke()
                onNavigateBack()
            } finally { isSaving = false }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.advanced_tuning_title)) },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = stringResource(R.string.navigation_drawer_open)
                            )
                        }
                    } else {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cancel)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { if (!isSaving) showResetConfirmDialog = true }, enabled = !isSaving) {
                        Icon(Icons.Default.RestartAlt, stringResource(R.string.reset_to_defaults))
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 0.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    AppDialogActions.SaveCancel(
                        onSave = { onSaveSettings() },
                        onCancel = onNavigateBack,
                        saveText = stringResource(R.string.save),
                        saveEnabled = isAllHydrated && !isSaving
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier.fillMaxSize().padding(paddingValues).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TuningWarningNotice()

            // On-Demand Permissions & Background Reliability Setup (REQ-PRI-007 / ATT-9638 / Rule 81)
            SettingsActionCard(
                title = stringResource(R.string.settings_permissions_reliability_title),
                subtitle = stringResource(
                    if (areAllPermissionsReady) {
                        R.string.settings_permissions_reliability_subtitle_ok
                    } else {
                        R.string.settings_permissions_reliability_subtitle_action
                    }
                ),
                icon = Icons.Default.Security,
                testTag = "settings_permissions_reliability_card",
                onClick = { showPermissionOnboardingSheet = true }
            )

            // Android 13+ Per-App Language Picker Entry (REQ-LOC-003 / ATT-9737)
            AppLanguageSettingsCard()

            BatteryOptimizationWarningBanner(
                visible = !isIgnoringBatteryOptimizations && !isBatteryBannerDismissed,
                onFixClick = { launchBatteryOptimizationIntent(context) },
                onDismissClick = { isBatteryBannerDismissed = true }
            )

            // Block 1: Cockpit & Tracking (ATT-5670 / REQ-UI-463)
            TuningGroupSubheader(R.string.tuning_group_cockpit_tracking)

            // Section 1: Cockpit-Typografie & Sensorfelder
            TuningAccordionSection(
                icon = Icons.Default.TextFields, title = stringResource(R.string.tuning_cat_cockpit_typography),
                subtitle = TuningSubtitleFormatter.formatCockpitSubtitle(cockpitFontFamily, cockpitFontWeight, sensorFieldVariant, context),
                isExpanded = isSectionExpanded(TuningSection.COCKPIT_TYPOGRAPHY), onToggle = { toggleSection(TuningSection.COCKPIT_TYPOGRAPHY) }
            ) {
                CockpitTypographySection(
                    cockpitFontFamily = cockpitFontFamily, onFontFamilyChange = { cockpitFontFamily = it },
                    cockpitFontWeight = cockpitFontWeight, onFontWeightChange = { cockpitFontWeight = it },
                    sensorFieldVariant = sensorFieldVariant, onSensorFieldVariantChange = { sensorFieldVariant = it },
                    sensorFieldCornerRadius = sensorFieldCornerRadius, onCornerRadiusChange = { sensorFieldCornerRadius = it },
                    sensorFieldBorderThickness = sensorFieldBorderThickness, onBorderThicknessChange = { sensorFieldBorderThickness = it },
                    sensorFieldBorderContrast = sensorFieldBorderContrast, onBorderContrastChange = { sensorFieldBorderContrast = it }
                )
            }

            // Section 2: Navigation & Kartenführung (REQ-UI-357)
            TuningAccordionSection(
                icon = Icons.Default.Navigation, title = stringResource(R.string.tuning_cat_navigation),
                subtitle = TuningSubtitleFormatter.formatNavigationSubtitle(routeSelectionRadiusKm, navigationCueDismissDurationSec, context),
                isExpanded = isSectionExpanded(TuningSection.NAVIGATION), onToggle = { toggleSection(TuningSection.NAVIGATION) }
            ) {
                NavigationSection(
                    routeSelectionRadiusKm = routeSelectionRadiusKm, onRadiusChange = { routeSelectionRadiusKm = it },
                    navigationCueDismissDurationSec = navigationCueDismissDurationSec, onDismissDurationChange = { navigationCueDismissDurationSec = it },
                    autoFollowUniqueRouteEnabled = autoFollowUniqueRouteEnabled, onAutoFollowUniqueRouteEnabledChange = { autoFollowUniqueRouteEnabled = it },
                    turnCueCountdownDistanceMeters = turnCueCountdownDistanceMeters, onTurnCueCountdownDistanceChange = { turnCueCountdownDistanceMeters = it },
                    climbScoringFormula = climbScoringFormula, onClimbScoringFormulaChange = { climbScoringFormula = it }
                )
            }

            // Section 3: AMOLED & Akkuschoner
            TuningAccordionSection(
                icon = Icons.Default.BrightnessMedium, title = stringResource(R.string.tuning_cat_battery_saver),
                subtitle = TuningSubtitleFormatter.formatBatterySaverSubtitle(fullDimFactor, mediumDimFactor, slopeFlat, slopeSteep, context),
                isExpanded = isSectionExpanded(TuningSection.BATTERY_SAVER), onToggle = { toggleSection(TuningSection.BATTERY_SAVER) }
            ) {
                AmoledBatterySaverSection(
                    fullDimFactor = fullDimFactor, onFullDimChange = { fullDimFactor = it },
                    mediumDimFactor = mediumDimFactor, onMediumDimChange = { mediumDimFactor = it },
                    slopeFlat = slopeFlat, onSlopeFlatChange = { slopeFlat = it }, slopeSteep = slopeSteep, onSlopeSteepChange = { slopeSteep = it },
                    wakeupSec = wakeupSec, onWakeupSecChange = { wakeupSec = it }, downwardDelaySec = downwardDelaySec, onDownwardDelayChange = { downwardDelaySec = it }
                )
            }

            // Section 3b: Schwimmen & Becken (ATT-7999 / REQ-SET-107.3)
            TuningAccordionSection(
                icon = Icons.Default.Pool, title = stringResource(R.string.tuning_cat_swimming),
                subtitle = TuningSubtitleFormatter.formatSwimmingSubtitle(
                    isSwimActivated = isSwimActivated,
                    poolLengthMeters = defaultPoolLengthMeters,
                    poolLengthUnit = defaultPoolLengthUnit,
                    context = context
                ),
                isExpanded = isSectionExpanded(TuningSection.SWIMMING), onToggle = { toggleSection(TuningSection.SWIMMING) }
            ) {
                SwimmingSection(
                    isSwimActivated = isSwimActivated,
                    onSwimActivatedChange = { isSwimActivated = it },
                    selectedPreset = selectedPoolLengthPreset,
                    onPresetSelected = { preset ->
                        selectedPoolLengthPreset = preset
                        when (preset) {
                            PoolLengthPreset.M_25 -> {
                                defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_25M
                                defaultPoolLengthUnit = PoolLengthUnit.METERS
                            }
                            PoolLengthPreset.M_50 -> {
                                defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_50M
                                defaultPoolLengthUnit = PoolLengthUnit.METERS
                            }
                            PoolLengthPreset.YD_25 -> {
                                defaultPoolLengthMeters = TuningPreferencesDefaults.POOL_LENGTH_25YD_METERS
                                defaultPoolLengthUnit = PoolLengthUnit.YARDS
                            }
                            PoolLengthPreset.CUSTOM -> {
                                defaultPoolLengthUnit = PoolLengthUnit.METERS
                            }
                        }
                    },
                    defaultPoolLengthMeters = defaultPoolLengthMeters,
                    onCustomPoolLengthMetersChange = { meters ->
                        defaultPoolLengthMeters = meters
                        defaultPoolLengthUnit = PoolLengthUnit.METERS
                    },
                    isActivationToggleEnabled = !persistedSwimActivated
                )
            }

            // Block 2: Sensoren & GPS (ATT-5670 / REQ-UI-463)
            TuningGroupSubheader(R.string.tuning_group_sensors_gps)

            // Section 4: Sensorsuche & Verbindungen
            TuningAccordionSection(
                icon = Icons.Default.Search, title = stringResource(R.string.tuning_cat_sensor_search),
                subtitle = TuningSubtitleFormatter.formatSensorSearchSubtitle(
                    sensorSearchPrefs.numberOfSearchTries, sensorSearchPrefs.startSearchWhenAppStarts,
                    sensorSearchPrefs.startSearchWhenResumeFromPaused, sensorSearchPrefs.startSearchWhenUserChangesSport,
                    sensorSearchPrefs.startSearchWhenTrackingStarts, context
                ),
                isExpanded = isSectionExpanded(TuningSection.SENSOR_SEARCH), onToggle = { toggleSection(TuningSection.SENSOR_SEARCH) }
            ) {
                SensorSearchTuningSection(
                    prefs = sensorSearchPrefs, onPrefsChange = { sensorSearchPrefs = it },
                    showAntMissingAdapterWarnings = showAntMissingAdapterWarnings,
                    onShowAntMissingAdapterWarningsChange = { showAntMissingAdapterWarnings = it }
                )
            }

            // Section 5: Sensoren & GPS-Filterung
            TuningAccordionSection(
                icon = Icons.Default.LocationOn, title = stringResource(R.string.tuning_cat_sensors_gps),
                subtitle = TuningSubtitleFormatter.formatSensorsGpsSubtitle(gpsAccuracy, altitudeWindowSec, slopeMinSpeed, context),
                isExpanded = isSectionExpanded(TuningSection.SENSORS_GPS), onToggle = { toggleSection(TuningSection.SENSORS_GPS) }
            ) {
                SensorsGpsFilterSection(
                    gpsAccuracy = gpsAccuracy, onGpsAccuracyChange = { gpsAccuracy = it },
                    altitudeWindowSec = altitudeWindowSec, onAltitudeWindowChange = { altitudeWindowSec = it },
                    slopeMinSpeed = slopeMinSpeed, onSlopeMinSpeedChange = { slopeMinSpeed = it },
                    postWorkoutErtsSmoothingEnabled = postWorkoutErtsSmoothingEnabled,
                    onPostWorkoutErtsSmoothingChange = { postWorkoutErtsSmoothingEnabled = it },
                    hrvArtifactGateThresholdPercent = hrvArtifactGateThresholdPercent,
                    onHrvArtifactGateThresholdPercentChange = { hrvArtifactGateThresholdPercent = it },
                    rawSensorRetentionPolicy = rawSensorRetentionPolicy,
                    onRawSensorRetentionPolicyChange = { rawSensorRetentionPolicy = it },
                    recordSmartphoneRawTelemetryEnabled = recordSmartphoneRawTelemetryEnabled,
                    onRecordSmartphoneRawTelemetryChange = { recordSmartphoneRawTelemetryEnabled = it },
                    carDrivingReminderEnabled = carDrivingReminderEnabled,
                    onCarDrivingReminderChange = { carDrivingReminderEnabled = it },
                    carDrivingReminderAudioEnabled = carDrivingReminderAudioEnabled,
                    onCarDrivingReminderAudioChange = { carDrivingReminderAudioEnabled = it }
                )
            }

            // Section 6: Fahrrad-Radar (REQ-UI-512, ATT-6702, REQ-SET-157.2)
            TuningAccordionSection(
                icon = Icons.Default.Sensors, title = stringResource(R.string.tuning_cat_cycling_radar),
                subtitle = TuningSubtitleFormatter.formatCyclingRadarSubtitle(stagedRadarConfig, context),
                isExpanded = isSectionExpanded(TuningSection.CYCLING_RADAR), onToggle = { toggleSection(TuningSection.CYCLING_RADAR) }
            ) {
                RadarSettingsSection(
                    tuningDataStore = tuningDataStore,
                    stagedConfig = stagedRadarConfig,
                    onStagedConfigChange = { stagedRadarConfig = it },
                    stagedStravaRadarSummary = stagedStravaRadarSummary,
                    onStagedStravaRadarSummaryChange = { stagedStravaRadarSummary = it }
                )
            }

            // Block 3: Analyse & Modelle (ATT-5670 / REQ-UI-463)
            TuningGroupSubheader(R.string.tuning_group_analysis_models)

            // Section 7: Workout-Masken & Detailkarten
            TuningAccordionSection(
                icon = Icons.AutoMirrored.Filled.ViewList, title = stringResource(R.string.tuning_cat_workout_masks_cards),
                subtitle = TuningSubtitleFormatter.formatWorkoutMatrixSubtitle(
                    workoutCardPrefs, workoutDetailTabs, context
                ),
                isExpanded = isSectionExpanded(TuningSection.WORKOUT_MASKS_CARDS), onToggle = { toggleSection(TuningSection.WORKOUT_MASKS_CARDS) }
            ) {
                WorkoutMasksAndCardsSection(
                    workoutCardPrefs = workoutCardPrefs, onWorkoutCardPrefsChange = { workoutCardPrefs = it },
                    workoutDetailPrefs = workoutDetailPrefs, onWorkoutDetailPrefsChange = { workoutDetailPrefs = it },
                    workoutSectionsOrder = workoutSectionsOrder, onWorkoutSectionsOrderChange = { workoutSectionsOrder = it },
                    detailTabs = workoutDetailTabs,
                    onDetailTabsChange = { workoutDetailTabs = it },
                    onResetDetailTabs = { workoutDetailTabs = WorkoutDetailTabConfig.DEFAULT_TABS }
                )
            }

            // Section 8: Aftermath & Analyse
            TuningAccordionSection(
                icon = Icons.AutoMirrored.Filled.ShowChart, title = stringResource(R.string.tuning_cat_aftermath),
                subtitle = TuningSubtitleFormatter.formatAftermathSubtitle(elevationXAxisDomain, telemetryXAxisDomain, context, elevationSmoothingSigmaMeters),
                isExpanded = isSectionExpanded(TuningSection.AFTERMATH_ANALYSIS), onToggle = { toggleSection(TuningSection.AFTERMATH_ANALYSIS) }
            ) {
                AftermathAnalysisSection(
                    elevationXAxisDomain = elevationXAxisDomain, onElevationDomainChange = { elevationXAxisDomain = it },
                    telemetryXAxisDomain = telemetryXAxisDomain, onTelemetryDomainChange = { telemetryXAxisDomain = it },
                    paceCeilingMinKm = paceCeilingMinKm, onPaceCeilingChange = { paceCeilingMinKm = it },
                    elevationSmoothingSigmaMeters = elevationSmoothingSigmaMeters,
                    onElevationSmoothingSigmaChange = { elevationSmoothingSigmaMeters = it }
                )
            }

            // Section 9: Physiologie & Trainingsmodelle (REQ-UI-403)
            TuningAccordionSection(
                icon = Icons.Default.MonitorHeart, title = stringResource(R.string.tuning_cat_physiology_models),
                subtitle = TuningSubtitleFormatter.formatPhysiologyModelsSubtitle(
                    enableCogganPowerMetrics, enablePmcModel, enableAerobicEfficiencyModel, enableCriticalPowerModel, enableCardioPowerDynamics, context
                ),
                isExpanded = isSectionExpanded(TuningSection.PHYSIOLOGY_MODELS), onToggle = { toggleSection(TuningSection.PHYSIOLOGY_MODELS) }
            ) {
                PhysiologyModelsSection(
                    enableCogganPowerMetrics = enableCogganPowerMetrics, onEnableCogganPowerMetricsChange = { enableCogganPowerMetrics = it },
                    showCogganPowerInWorkoutSummary = showCogganPowerInWorkoutSummary, onShowCogganPowerInWorkoutSummaryChange = { showCogganPowerInWorkoutSummary = it },
                    enablePmcModel = enablePmcModel, onEnablePmcModelChange = { enablePmcModel = it },
                    enableAerobicEfficiencyModel = enableAerobicEfficiencyModel, onEnableAerobicEfficiencyModelChange = { enableAerobicEfficiencyModel = it },
                    showAerobicEfficiencyInWorkoutSummary = showAerobicEfficiencyInWorkoutSummary, onShowAerobicEfficiencyInWorkoutSummaryChange = { showAerobicEfficiencyInWorkoutSummary = it },
                    enableCriticalPowerModel = enableCriticalPowerModel, onEnableCriticalPowerModelChange = { enableCriticalPowerModel = it },
                    showCriticalPowerInWorkoutSummary = showCriticalPowerInWorkoutSummary, onShowCriticalPowerInWorkoutSummaryChange = { showCriticalPowerInWorkoutSummary = it },
                    enableCardioPowerDynamics = enableCardioPowerDynamics, onEnableCardioPowerDynamicsChange = { enableCardioPowerDynamics = it },
                    showCardioPowerInWorkoutSummary = showCardioPowerInWorkoutSummary, onShowCardioPowerInWorkoutSummaryChange = { showCardioPowerInWorkoutSummary = it },
                    showRpeAndFeel = workoutCardPrefs.showRpeAndFeel,
                    onShowRpeAndFeelChange = { workoutCardPrefs = workoutCardPrefs.copy(showRpeAndFeel = it) }
                )
            }

            // Section 9a: Laufdynamik / Running Dynamics (REQ-SET-152, ATT-10486)
            TuningAccordionSection(
                icon = Icons.AutoMirrored.Filled.DirectionsRun,
                title = stringResource(R.string.tuning_cat_running_dynamics),
                subtitle = TuningSubtitleFormatter.formatRunningDynamicsSubtitle(
                    showStepLength = showStepLength,
                    showVerticalOscillation = showVerticalOscillation,
                    showGroundContactTime = showGroundContactTime,
                    showVerticalRatio = showVerticalRatio,
                    showGroundContactBalance = showGroundContactBalance,
                    context = context
                ),
                isExpanded = isSectionExpanded(TuningSection.RUNNING_DYNAMICS),
                onToggle = { toggleSection(TuningSection.RUNNING_DYNAMICS) },
                modifier = Modifier.testTag("tuning_section_running_dynamics")
            ) {
                RunningDynamicsSection(
                    showStepLength = showStepLength,
                    onShowStepLengthChange = { showStepLength = it },
                    showVerticalOscillation = showVerticalOscillation,
                    onShowVerticalOscillationChange = { showVerticalOscillation = it },
                    showGroundContactTime = showGroundContactTime,
                    onShowGroundContactTimeChange = { showGroundContactTime = it },
                    showVerticalRatio = showVerticalRatio,
                    onShowVerticalRatioChange = { showVerticalRatio = it },
                    showGroundContactBalance = showGroundContactBalance,
                    onShowGroundContactBalanceChange = { showGroundContactBalance = it }
                )
            }

            // Section 9b: Morgendliche Checks & Wohlbefinden (REQ-SET-113.2, ATT-8117)
            TuningAccordionSection(
                icon = Icons.Default.WbSunny, title = stringResource(R.string.tuning_cat_morning_check),
                subtitle = TuningSubtitleFormatter.formatMorningCheckSubtitle(
                    enableMorningSleepAndWellness = enableMorningSleepAndWellness,
                    showMorningCheckOnStartScreen = showMorningCheckOnStartScreen,
                    morningCheckCutoffHour = morningCheckCutoffHour,
                    context = context
                ),
                isExpanded = isSectionExpanded(TuningSection.MORNING_CHECK), onToggle = { toggleSection(TuningSection.MORNING_CHECK) }
            ) {
                MorningCheckSection(
                    enableMorningSleepAndWellness = enableMorningSleepAndWellness,
                    onEnableMorningSleepAndWellnessChange = { enableMorningSleepAndWellness = it },
                    enableSleepDurationAndQuality = enableSleepDurationAndQuality,
                    onEnableSleepDurationAndQualityChange = { enableSleepDurationAndQuality = it },
                    sleepInputMode = sleepInputMode,
                    onSleepInputModeChange = { sleepInputMode = it },
                    enableMorningEnergy = enableMorningEnergy,
                    onEnableMorningEnergyChange = { enableMorningEnergy = it },
                    enableMuscleSoreness = enableMuscleSoreness,
                    onEnableMuscleSorenessChange = { enableMuscleSoreness = it },
                    enableContextTags = enableContextTags,
                    onEnableContextTagsChange = { enableContextTags = it },
                    showMorningCheckOnStartScreen = showMorningCheckOnStartScreen,
                    onShowMorningCheckOnStartScreenChange = { showMorningCheckOnStartScreen = it },
                    morningCheckCutoffHour = morningCheckCutoffHour,
                    onMorningCheckCutoffHourChange = { morningCheckCutoffHour = it }
                )
            }

            // Section 10: Routen- & Workout-Clustering
            val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
            TuningAccordionSection(
                icon = Icons.Default.Hub, title = stringResource(R.string.tuning_cat_route_clustering),
                subtitle = TuningSubtitleFormatter.appendKnownLocationsMinStartsSubtitle(
                    base = TuningSubtitleFormatter.formatClusterTuningSubtitle(
                        clusterTolEndpoints, clusterTolApex, clusterTolDistance, clusterTolAltitudePos,
                        clusterUseSportType, clusterUseAltitudePos, isImperial, context
                    ),
                    minStarts = knownLocationsMinStarts,
                    context = context
                ),
                isExpanded = isSectionExpanded(TuningSection.ROUTE_CLUSTERING), onToggle = { toggleSection(TuningSection.ROUTE_CLUSTERING) }
            ) {
                ClusterTuningSection(
                    endpointTolerance = clusterTolEndpoints, onEndpointToleranceChange = { clusterTolEndpoints = it },
                    apexTolerance = clusterTolApex, onApexToleranceChange = { clusterTolApex = it },
                    distanceTolerance = clusterTolDistance, onDistanceToleranceChange = { clusterTolDistance = it },
                    altitudePositionTolerance = clusterTolAltitudePos, onAltitudePositionToleranceChange = { clusterTolAltitudePos = it },
                    useSportTypeForClustering = clusterUseSportType, onUseSportTypeChange = { clusterUseSportType = it },
                    useAltitudePosForClustering = clusterUseAltitudePos, onUseAltitudePosChange = { clusterUseAltitudePos = it },
                    clusterScoreThreshold = clusterScoreThreshold, onClusterScoreThresholdChange = { clusterScoreThreshold = it },
                    askOnNewClusterDuringImport = askOnNewClusterDuringImport,
                    onAskOnNewClusterDuringImportChange = { askOnNewClusterDuringImport = it },
                    knownLocationsMinStarts = knownLocationsMinStarts,
                    onKnownLocationsMinStartsChange = { knownLocationsMinStarts = it }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // On-demand PermissionOnboardingSheet overlay (Rule 47 composition retention; REQ-PRI-007 / ATT-9638)
    if (showPermissionOnboardingSheet) {
        PermissionOnboardingSheet(
            onFinish = {
                showPermissionOnboardingSheet = false
                areAllPermissionsReady = checkAreAllPermissionsGranted(context) && checkHasBackgroundLocationPermission(context)
                isIgnoringBatteryOptimizations = checkIsIgnoringBatteryOptimizationsSafe(context)
                scope.launch {
                    tuningDataStore.setHasCompletedPermissionOnboarding(true)
                }
            }
        )
    }

    if (showResetConfirmDialog) {
        FactoryResetConfirmationDialog(
            title = stringResource(R.string.tuning_reset_defaults_dialog_title),
            message = stringResource(R.string.tuning_reset_defaults_dialog_message),
            onConfirm = {
                showResetConfirmDialog = false
                onResetToDefaults()
            },
            onDismiss = { showResetConfirmDialog = false }
        )
    }
}

/**
 * Android 13+ (API 33+) per-app language settings card (`REQ-LOC-003`).
 */
@Composable
internal fun AppLanguageSettingsCard(
    sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    onLaunch: (() -> Unit)? = null
) {
    if (!AppLanguageSettingsHelper.isAppLanguageSettingsSupported(sdkInt)) {
        return
    }
    val context = LocalContext.current
    SettingsActionCard(
        title = stringResource(R.string.settings_app_language_title),
        subtitle = stringResource(R.string.settings_app_language_subtitle),
        icon = Icons.Default.Language,
        testTag = "settings_app_language_card",
        onClick = {
            if (onLaunch != null) {
                onLaunch()
            } else {
                AppLanguageSettingsHelper.launchAppLanguageSettings(context, sdkInt)
            }
        }
    )
}

/**
 * Shared action card row for top-level entries in [AdvancedTuningScreen].
 */
@Composable
private fun SettingsActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
