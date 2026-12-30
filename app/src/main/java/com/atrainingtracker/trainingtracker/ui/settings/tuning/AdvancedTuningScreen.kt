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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.FactoryResetConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.navigation.checkAreAllPermissionsGranted
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.PermissionOnboardingSheet
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.checkHasBackgroundLocationPermission
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.checkIsIgnoringBatteryOptimizationsSafe
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.BatteryOptimizationWarningBanner
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.launchBatteryOptimizationIntent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ACTION_CARD_SURFACE_ALPHA = 0.35f
private const val ACTION_CARD_BORDER_ALPHA = 0.5f

/**
 * Dedicated full-screen screen for Advanced Settings / Advanced Tuning (`REQ-UI-357`, `REQ-SET-159.3`).
 * Delegates all staged configuration, hydration gating, atomic persistence, and factory-reset logic
 * to [AdvancedTuningStateHolder] (`REQ-SET-157.1`–`.3`).
 */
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
    val preferenceManager = remember(preferenceManagerOverride, appContext) {
        preferenceManagerOverride ?: MyPreferenceManager.getInstance(appContext)
    }
    val stateHolder = remember { AdvancedTuningStateHolder() }

    HydrateAdvancedTuningState(
        stateHolder,
        appContext,
        tuningDataStore,
        preferenceManager,
        ioDispatcher,
        swimActivatedLoader,
        sensorSearchLoader,
        stravaRadarSummaryLoader
    )

    AdvancedTuningScreenContent(
        context = context,
        stateHolder = stateHolder,
        tuningDataStore = tuningDataStore,
        onOpenDrawer = onOpenDrawer,
        onNavigateBack = onNavigateBack,
        onSaveClick = {
            launchAdvancedTuningSave(
                scope,
                stateHolder,
                appContext,
                tuningDataStore,
                preferenceManager,
                ioDispatcher,
                swimActivator,
                sensorSearchSaver,
                stravaRadarSummarySaver,
                onSettingsChanged,
                onNavigateBack
            )
        },
        onConfirmReset = {
            launchAdvancedTuningReset(
                scope,
                stateHolder,
                appContext,
                tuningDataStore,
                preferenceManager,
                ioDispatcher,
                sensorSearchResetter,
                stravaRadarSummarySaver,
                onSettingsChanged
            )
        }
    )
}

@Suppress("LongParameterList")
private fun launchAdvancedTuningSave(
    scope: kotlinx.coroutines.CoroutineScope,
    stateHolder: AdvancedTuningStateHolder,
    appContext: Context,
    tuningDataStore: TuningPreferencesDataStore,
    preferenceManager: MyPreferenceManager,
    ioDispatcher: CoroutineDispatcher,
    swimActivator: (Context) -> Unit,
    sensorSearchSaver: (Context, SensorSearchPreferences) -> Unit,
    stravaRadarSummarySaver: (Boolean) -> Unit,
    onSettingsChanged: (() -> Unit)?,
    onNavigateBack: () -> Unit
) {
    scope.launch {
        val saved = stateHolder.save(
            appContext,
            tuningDataStore,
            preferenceManager,
            ioDispatcher,
            swimActivator,
            sensorSearchSaver,
            stravaRadarSummarySaver
        )
        if (saved) {
            onSettingsChanged?.invoke()
            onNavigateBack()
        }
    }
}

@Suppress("LongParameterList")
private fun launchAdvancedTuningReset(
    scope: kotlinx.coroutines.CoroutineScope,
    stateHolder: AdvancedTuningStateHolder,
    appContext: Context,
    tuningDataStore: TuningPreferencesDataStore,
    preferenceManager: MyPreferenceManager,
    ioDispatcher: CoroutineDispatcher,
    sensorSearchResetter: (Context) -> Unit,
    stravaRadarSummarySaver: (Boolean) -> Unit,
    onSettingsChanged: (() -> Unit)?
) {
    scope.launch {
        val reset = stateHolder.resetToDefaults(
            appContext,
            tuningDataStore,
            preferenceManager,
            ioDispatcher,
            sensorSearchResetter,
            stravaRadarSummarySaver
        )
        if (reset) {
            onSettingsChanged?.invoke()
            Toast.makeText(appContext, R.string.reset_to_defaults_success, Toast.LENGTH_SHORT).show()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun AdvancedTuningScreenContent(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    tuningDataStore: TuningPreferencesDataStore,
    onOpenDrawer: (() -> Unit)?,
    onNavigateBack: () -> Unit,
    onSaveClick: () -> Unit,
    onConfirmReset: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var expandedSections by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showResetConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showPermissionOnboardingSheet by rememberSaveable { mutableStateOf(false) }
    var isBatteryBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val (areAllPermissionsReady, isIgnoringBatteryOptimizations, refreshPermissions) =
        rememberPermissionReadinessState(context)

    val toggleSection: (TuningSection) -> Unit = { section ->
        expandedSections = if (expandedSections.contains(section.name)) {
            expandedSections - section.name
        } else {
            expandedSections + section.name
        }
    }

    AdvancedTuningScaffold(
        context = context,
        stateHolder = stateHolder,
        tuningDataStore = tuningDataStore,
        expandedSections = expandedSections,
        areAllPermissionsReady = areAllPermissionsReady,
        isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
        isBatteryBannerDismissed = isBatteryBannerDismissed,
        onOpenDrawer = onOpenDrawer,
        onNavigateBack = onNavigateBack,
        onResetClick = { if (!stateHolder.isSaving) showResetConfirmDialog = true },
        onSaveClick = onSaveClick,
        onOpenPermissions = { showPermissionOnboardingSheet = true },
        onDismissBatteryBanner = { isBatteryBannerDismissed = true },
        onToggleSection = toggleSection
    )

    AdvancedTuningDialogs(
        showPermissionOnboardingSheet = showPermissionOnboardingSheet,
        showResetConfirmDialog = showResetConfirmDialog,
        onFinishPermissions = {
            showPermissionOnboardingSheet = false
            refreshPermissions()
            scope.launch { tuningDataStore.setHasCompletedPermissionOnboarding(true) }
        },
        onDismissReset = { showResetConfirmDialog = false },
        onConfirmReset = {
            showResetConfirmDialog = false
            onConfirmReset()
        }
    )
}

@Suppress("LongParameterList")
@Composable
private fun AdvancedTuningScaffold(
    context: Context,
    stateHolder: AdvancedTuningStateHolder,
    tuningDataStore: TuningPreferencesDataStore,
    expandedSections: Set<String>,
    areAllPermissionsReady: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    isBatteryBannerDismissed: Boolean,
    onOpenDrawer: (() -> Unit)?,
    onNavigateBack: () -> Unit,
    onResetClick: () -> Unit,
    onSaveClick: () -> Unit,
    onOpenPermissions: () -> Unit,
    onDismissBatteryBanner: () -> Unit,
    onToggleSection: (TuningSection) -> Unit
) {
    Scaffold(
        topBar = {
            AdvancedTuningTopBar(
                onOpenDrawer = onOpenDrawer,
                onNavigateBack = onNavigateBack,
                resetEnabled = !stateHolder.isSaving,
                onResetClick = onResetClick
            )
        },
        bottomBar = {
            AdvancedTuningBottomBar(
                saveEnabled = stateHolder.canSave,
                onCancel = onNavigateBack,
                onSave = onSaveClick
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AdvancedTuningHeaderCards(
                context = context,
                areAllPermissionsReady = areAllPermissionsReady,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                isBatteryBannerDismissed = isBatteryBannerDismissed,
                onOpenPermissions = onOpenPermissions,
                onDismissBatteryBanner = onDismissBatteryBanner
            )
            CockpitAndTrackingAccordions(context, stateHolder, expandedSections, onToggleSection)
            SensorsAndGpsAccordions(context, stateHolder, tuningDataStore, expandedSections, onToggleSection)
            AnalysisAndModelsAccordions(context, stateHolder, expandedSections, onToggleSection)
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedTuningDialogs(
    showPermissionOnboardingSheet: Boolean,
    showResetConfirmDialog: Boolean,
    onFinishPermissions: () -> Unit,
    onDismissReset: () -> Unit,
    onConfirmReset: () -> Unit
) {
    if (showPermissionOnboardingSheet) {
        PermissionOnboardingSheet(onFinish = onFinishPermissions)
    }
    if (showResetConfirmDialog) {
        FactoryResetConfirmationDialog(
            title = stringResource(R.string.tuning_reset_defaults_dialog_title),
            message = stringResource(R.string.tuning_reset_defaults_dialog_message),
            onConfirm = onConfirmReset,
            onDismiss = onDismissReset
        )
    }
}

@Composable
private fun HydrateAdvancedTuningState(
    stateHolder: AdvancedTuningStateHolder,
    appContext: Context,
    tuningDataStore: TuningPreferencesDataStore,
    preferenceManager: MyPreferenceManager,
    ioDispatcher: CoroutineDispatcher,
    swimActivatedLoader: (Context) -> Boolean,
    sensorSearchLoader: (Context) -> SensorSearchPreferences,
    stravaRadarSummaryLoader: () -> Boolean
) {
    val persistedConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = null)
    val persistedCardPrefs by preferenceManager.workoutCardPreferencesFlow.collectAsState(initial = null)
    val persistedDetailPrefs by preferenceManager.workoutDetailPreferencesFlow.collectAsState(initial = null)
    val persistedOrder by preferenceManager.workoutSectionsOrderFlow.collectAsState(initial = null)
    val persistedTabs by preferenceManager.workoutDetailTabsOrderFlow.collectAsState(initial = null)

    LaunchedEffect(appContext) {
        stateHolder.hydrateIoPrefs(
            appContext = appContext,
            ioDispatcher = ioDispatcher,
            swimActivatedLoader = swimActivatedLoader,
            sensorSearchLoader = sensorSearchLoader,
            stravaRadarSummaryLoader = stravaRadarSummaryLoader
        )
    }
    LaunchedEffect(persistedConfig) { persistedConfig?.let { stateHolder.hydrateConfig(it) } }
    LaunchedEffect(persistedCardPrefs) { persistedCardPrefs?.let { stateHolder.hydrateWorkoutCardPrefs(it) } }
    LaunchedEffect(persistedDetailPrefs) { persistedDetailPrefs?.let { stateHolder.hydrateWorkoutDetailPrefs(it) } }
    LaunchedEffect(persistedOrder) { persistedOrder?.let { stateHolder.hydrateWorkoutSectionsOrder(it) } }
    LaunchedEffect(persistedTabs) { persistedTabs?.let { stateHolder.hydrateWorkoutDetailTabs(it) } }
}

@Composable
private fun rememberPermissionReadinessState(context: Context): Triple<Boolean, Boolean, () -> Unit> {
    var areAllPermissionsReady by remember {
        mutableStateOf(checkAreAllPermissionsGranted(context) && checkHasBackgroundLocationPermission(context))
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(checkIsIgnoringBatteryOptimizationsSafe(context))
    }
    val refresh: () -> Unit = {
        areAllPermissionsReady = checkAreAllPermissionsGranted(context) && checkHasBackgroundLocationPermission(context)
        isIgnoringBatteryOptimizations = checkIsIgnoringBatteryOptimizationsSafe(context)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return Triple(areAllPermissionsReady, isIgnoringBatteryOptimizations, refresh)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedTuningTopBar(
    onOpenDrawer: (() -> Unit)?,
    onNavigateBack: () -> Unit,
    resetEnabled: Boolean,
    onResetClick: () -> Unit
) {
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
                        contentDescription = stringResource(R.string.back)
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onResetClick, enabled = resetEnabled) {
                Icon(Icons.Default.RestartAlt, stringResource(R.string.reset_to_defaults))
            }
        }
    )
}

@Composable
private fun AdvancedTuningBottomBar(
    saveEnabled: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            AppDialogActions.SaveCancel(
                onSave = onSave,
                onCancel = onCancel,
                saveText = stringResource(R.string.save),
                saveEnabled = saveEnabled
            )
        }
    }
}

@Composable
private fun AdvancedTuningHeaderCards(
    context: Context,
    areAllPermissionsReady: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    isBatteryBannerDismissed: Boolean,
    onOpenPermissions: () -> Unit,
    onDismissBatteryBanner: () -> Unit
) {
    TuningWarningNotice()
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
        onClick = onOpenPermissions
    )
    AppLanguageSettingsCard()
    BatteryOptimizationWarningBanner(
        visible = !isIgnoringBatteryOptimizations && !isBatteryBannerDismissed,
        onFixClick = { launchBatteryOptimizationIntent(context) },
        onDismissClick = onDismissBatteryBanner
    )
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
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = ACTION_CARD_SURFACE_ALPHA)
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = ACTION_CARD_BORDER_ALPHA)
        )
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
