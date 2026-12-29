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

package com.atrainingtracker.trainingtracker.ui.onboarding.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.MinimumDragHandle
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val PREVIEW_TOTAL_STEPS = 4
private const val PREVIEW_BATTERY_STEP_INDEX = 3

private data class OnboardingPermissionLaunchers(
    val locationLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>,
    val bgLocationLauncher: ManagedActivityResultLauncher<String, Boolean>,
    val bluetoothLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>,
    val notificationLauncher: ManagedActivityResultLauncher<String, Boolean>,
    val batteryLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>
)

/**
 * On-demand Material 3 multi-step permission & background reliability wizard
 * (REQ-PRI-007 / ATT-4455, ATT-9638, ATT-10636).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionOnboardingSheet(
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val steps = remember { OnboardingStep.entries }
    var currentStepIndex by rememberSaveable { mutableIntStateOf(0) }
    val currentStep = steps[currentStepIndex.coerceIn(0, steps.lastIndex)]
    val stepState = rememberOnboardingStepState(
        context = context,
        currentStepIndex = currentStepIndex,
        currentStep = currentStep
    )
    var lastFineLaunchMs by remember { mutableLongStateOf(0L) }
    var lastBgLaunchMs by remember { mutableLongStateOf(0L) }

    fun advanceOrFinish() {
        stepState.locationSettingsGuide = false
        if (currentStepIndex < steps.lastIndex) currentStepIndex++ else onFinish()
    }

    val launchers = rememberOnboardingPermissionLaunchers(
        context = context,
        isCurrentGranted = { stepState.isCurrentGranted },
        hasFineLocation = { stepState.hasFineLocation },
        lastFineLaunchMs = { lastFineLaunchMs },
        lastBgLaunchMs = { lastBgLaunchMs },
        onRefreshStates = stepState::refresh,
        onAdvanceOrFinish = ::advanceOrFinish,
        onShowLocationSettingsGuide = { stepState.locationSettingsGuide = true }
    )
    ObserveOnboardingResume(currentStep = currentStep, onResume = stepState::refresh)

    val locationGuidance = resolveOnboardingLocationGuidance(
        currentStep, stepState.isCurrentGranted, stepState.hasFineLocation,
        stepState.hasBgLocation, stepState.locationSettingsGuide
    )
    PermissionOnboardingModalHost(
        sheetState = sheetState,
        modifier = modifier,
        onFinish = onFinish
    ) {
        PermissionOnboardingContent(
            currentStep = currentStep,
            totalSteps = steps.size,
            currentStepIndex = currentStepIndex,
            isCurrentStepGranted = stepState.isCurrentGranted,
            guidanceTitle = locationGuidance?.let { stringResource(it.titleRes) },
            guidanceHint = locationGuidance?.let { stringResource(it.hintRes) },
            requiresAppSettings = locationGuidance?.requiresAppSettings == true,
            onOpenSettings = { openAppPermissionSettings(context) },
            onGrant = {
                dispatchOnboardingStepGrant(
                    context, currentStep, launchers,
                    { lastFineLaunchMs = it }, { lastBgLaunchMs = it }, ::advanceOrFinish
                )
            },
            onContinue = ::advanceOrFinish,
            onSkipStep = ::advanceOrFinish,
            onSkipSetup = onFinish
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermissionOnboardingModalHost(
    sheetState: SheetState,
    modifier: Modifier,
    onFinish: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onFinish,
        sheetState = sheetState,
        shape = BottomSheetDesign.SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = BottomSheetDesign.SheetTonalElevation,
        dragHandle = { MinimumDragHandle() },
        modifier = modifier,
        content = content
    )
}

internal class OnboardingStepState(
    private val context: Context,
    private val currentStep: OnboardingStep,
    initialGranted: Boolean,
    initialHasFine: Boolean,
    initialHasBg: Boolean,
    private val locationSettingsGuideState: MutableState<Boolean>
) {
    var isCurrentGranted by mutableStateOf(initialGranted)
    var hasFineLocation by mutableStateOf(initialHasFine)
    var hasBgLocation by mutableStateOf(initialHasBg)
    var locationSettingsGuide: Boolean
        get() = locationSettingsGuideState.value
        set(value) {
            locationSettingsGuideState.value = value
        }

    fun refresh() {
        val previouslyHadFine = hasFineLocation
        hasFineLocation = hasFineLocationAccess(context)
        hasBgLocation = checkHasBackgroundLocationPermission(context)
        isCurrentGranted = isStepPermissionGranted(context, currentStep)
        val permanentlyDeniedNow = currentStep == OnboardingStep.LOCATION &&
            !isCurrentGranted &&
            evaluateOnboardingLocationPermanentDenial(context, hasFineLocation, hasBgLocation)
        locationSettingsGuide = resolveLocationSettingsGuideOnRefresh(
            currentStepGranted = isCurrentGranted,
            previouslyHadFineLocation = previouslyHadFine,
            hasFineLocation = hasFineLocation,
            currentSettingsGuide = locationSettingsGuide,
            isPermanentlyDeniedNow = permanentlyDeniedNow
        )
    }
}

@Composable
internal fun rememberOnboardingStepState(
    context: Context,
    currentStepIndex: Int,
    currentStep: OnboardingStep
): OnboardingStepState {
    val initialGranted = remember(context, currentStepIndex) {
        isStepPermissionGranted(context, currentStep)
    }
    val initialFine = remember(context, currentStepIndex) {
        hasFineLocationAccess(context)
    }
    val initialBg = remember(context, currentStepIndex) {
        checkHasBackgroundLocationPermission(context)
    }
    val locationSettingsGuideState = rememberSaveable(currentStepIndex) {
        mutableStateOf(
            currentStep == OnboardingStep.LOCATION &&
                !initialGranted &&
                evaluateOnboardingLocationPermanentDenial(context, initialFine, initialBg)
        )
    }
    return remember(context, currentStepIndex, locationSettingsGuideState) {
        OnboardingStepState(
            context = context,
            currentStep = currentStep,
            initialGranted = initialGranted,
            initialHasFine = initialFine,
            initialHasBg = initialBg,
            locationSettingsGuideState = locationSettingsGuideState
        )
    }
}

@Composable
private fun ObserveOnboardingResume(
    currentStep: OnboardingStep,
    onResume: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, currentStep) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun rememberOnboardingPermissionLaunchers(
    context: Context,
    isCurrentGranted: () -> Boolean,
    hasFineLocation: () -> Boolean,
    lastFineLaunchMs: () -> Long,
    lastBgLaunchMs: () -> Long,
    onRefreshStates: () -> Unit,
    onAdvanceOrFinish: () -> Unit,
    onShowLocationSettingsGuide: () -> Unit
): OnboardingPermissionLaunchers {
    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        DeviceLocalPermissionPrefs.markBackgroundLocationRequested(context)
        onRefreshStates()
        val bgPermanentlyDenied = !granted && shouldFallbackToSettingsOnDenial(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            lastBgLaunchMs()
        )
        if (isCurrentGranted()) {
            onAdvanceOrFinish()
        } else if (bgPermanentlyDenied) {
            onShowLocationSettingsGuide()
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
        onRefreshStates()
        when {
            isCurrentGranted() -> onAdvanceOrFinish()
            hasFineLocation() -> Unit
            shouldFallbackToSettingsOnDenial(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
                lastFineLaunchMs()
            ) -> onShowLocationSettingsGuide()
        }
    }

    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshStates()
        if (isCurrentGranted()) onAdvanceOrFinish()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        onRefreshStates()
        if (isCurrentGranted()) onAdvanceOrFinish()
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshStates()
        if (isCurrentGranted()) onAdvanceOrFinish()
    }

    return OnboardingPermissionLaunchers(
        locationLauncher = locationLauncher,
        bgLocationLauncher = bgLocationLauncher,
        bluetoothLauncher = bluetoothLauncher,
        notificationLauncher = notificationLauncher,
        batteryLauncher = batteryLauncher
    )
}

private fun dispatchOnboardingStepGrant(
    context: Context,
    step: OnboardingStep,
    launchers: OnboardingPermissionLaunchers,
    onRecordFineLaunchMs: (Long) -> Unit,
    onRecordBgLaunchMs: (Long) -> Unit,
    onAdvanceOrFinish: () -> Unit
) {
    when (step) {
        OnboardingStep.LOCATION -> dispatchLocationGrant(
            context = context,
            launchers = launchers,
            onRecordFineLaunchMs = onRecordFineLaunchMs,
            onRecordBgLaunchMs = onRecordBgLaunchMs,
            onAdvanceOrFinish = onAdvanceOrFinish
        )
        OnboardingStep.BLUETOOTH -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                LauncherIconManager.notifyExternalNavigationLaunched()
                launchers.bluetoothLauncher.launch(
                    arrayOf(
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                    )
                )
            } else {
                onAdvanceOrFinish()
            }
        }
        OnboardingStep.NOTIFICATION -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LauncherIconManager.notifyExternalNavigationLaunched()
                launchers.notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onAdvanceOrFinish()
            }
        }
        OnboardingStep.BATTERY_OPTIMIZATION ->
            launchOnboardingBatteryExemption(context, launchers.batteryLauncher, onAdvanceOrFinish)
    }
}

private fun dispatchLocationGrant(
    context: Context,
    launchers: OnboardingPermissionLaunchers,
    onRecordFineLaunchMs: (Long) -> Unit,
    onRecordBgLaunchMs: (Long) -> Unit,
    onAdvanceOrFinish: () -> Unit
) {
    if (!hasFineLocationAccess(context)) {
        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
        onRecordFineLaunchMs(SystemClock.elapsedRealtime())
        LauncherIconManager.notifyExternalNavigationLaunched()
        launchers.locationLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    } else if (
        !checkHasBackgroundLocationPermission(context) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    ) {
        DeviceLocalPermissionPrefs.markBackgroundLocationRequested(context)
        onRecordBgLaunchMs(SystemClock.elapsedRealtime())
        LauncherIconManager.notifyExternalNavigationLaunched()
        launchers.bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    } else {
        onAdvanceOrFinish()
    }
}

/**
 * Pure presentational content for the permission onboarding bottom sheet.
 * Renders a single non-redundant description paragraph per step plus optional contextual
 * Background Location ("Allow all the time") or guided App-Info instructions
 * (REQ-PRI-007 / ATT-10682, ATT-10636).
 */
@Composable
fun PermissionOnboardingContent(
    currentStep: OnboardingStep,
    totalSteps: Int,
    currentStepIndex: Int,
    isCurrentStepGranted: Boolean,
    onGrant: () -> Unit,
    onContinue: () -> Unit,
    onSkipStep: () -> Unit,
    onSkipSetup: () -> Unit,
    modifier: Modifier = Modifier,
    guidanceTitle: String? = null,
    guidanceHint: String? = null,
    requiresAppSettings: Boolean = false,
    onOpenSettings: () -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingStepHeaderRow(
            currentStepIndex = currentStepIndex,
            totalSteps = totalSteps,
            onSkipSetup = onSkipSetup
        )

        Spacer(modifier = Modifier.height(16.dp))
        Icon(
            painter = safePainterResource(id = currentStep.iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(id = currentStep.titleRes),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(id = currentStep.descRes),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!guidanceHint.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            OnboardingGuidanceCard(title = guidanceTitle, hint = guidanceHint)
        }

        Spacer(modifier = Modifier.height(24.dp))

        OnboardingStepActionButtons(
            isFinalStep = currentStepIndex == totalSteps - 1,
            isCurrentStepGranted = isCurrentStepGranted,
            requiresAppSettings = requiresAppSettings,
            onGrant = onGrant,
            onContinue = onContinue,
            onOpenSettings = onOpenSettings,
            onSkipStep = onSkipStep
        )
    }
}

@Preview(name = "Light Mode - Location Step", showBackground = true)
@Composable
private fun PreviewPermissionOnboardingLight() = ATrainingTrackerTheme(setWindowColors = false) {
    Surface {
        PermissionOnboardingContent(
            currentStep = OnboardingStep.LOCATION,
            totalSteps = PREVIEW_TOTAL_STEPS,
            currentStepIndex = 0,
            isCurrentStepGranted = false,
            onGrant = {},
            onContinue = {},
            onSkipStep = {},
            onSkipSetup = {}
        )
    }
}

@Preview(
    name = "Dark Mode - Bluetooth Step",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewPermissionOnboardingDark() = ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
    Surface {
        PermissionOnboardingContent(
            currentStep = OnboardingStep.BLUETOOTH,
            totalSteps = PREVIEW_TOTAL_STEPS,
            currentStepIndex = 1,
            isCurrentStepGranted = true,
            onGrant = {},
            onContinue = {},
            onSkipStep = {},
            onSkipSetup = {}
        )
    }
}

@Preview(
    name = "AMOLED Dark Mode - Battery Step",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewPermissionOnboardingAmoled() =
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface {
            PermissionOnboardingContent(
                currentStep = OnboardingStep.BATTERY_OPTIMIZATION,
                totalSteps = PREVIEW_TOTAL_STEPS,
                currentStepIndex = PREVIEW_BATTERY_STEP_INDEX,
                isCurrentStepGranted = false,
                onGrant = {},
                onContinue = {},
                onSkipStep = {},
                onSkipSetup = {}
            )
        }
    }

