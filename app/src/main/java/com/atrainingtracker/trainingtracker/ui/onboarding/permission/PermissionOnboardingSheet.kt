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
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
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
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.MinimumDragHandle
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

/** Sequential permission onboarding steps for Settings on-demand wizard (REQ-PRI-007 / ATT-4455). */
enum class OnboardingStep {
    LOCATION,
    BLUETOOTH,
    NOTIFICATION,
    BATTERY_OPTIMIZATION
}

val OnboardingStep.iconRes: Int get() = when (this) {
    OnboardingStep.LOCATION -> R.drawable.ic_location
    OnboardingStep.BLUETOOTH -> R.drawable.ic_my_paired_devices
    OnboardingStep.NOTIFICATION -> R.drawable.ic_lap_timer
    OnboardingStep.BATTERY_OPTIMIZATION -> R.drawable.ic_battery_full
}

val OnboardingStep.titleRes: Int get() = when (this) {
    OnboardingStep.LOCATION -> R.string.permission_onboarding_location_title
    OnboardingStep.BLUETOOTH -> R.string.permission_onboarding_bluetooth_title
    OnboardingStep.NOTIFICATION -> R.string.permission_onboarding_notification_title
    OnboardingStep.BATTERY_OPTIMIZATION -> R.string.permission_onboarding_battery_title
}

val OnboardingStep.descRes: Int get() = when (this) {
    OnboardingStep.LOCATION -> R.string.permission_onboarding_location_desc
    OnboardingStep.BLUETOOTH -> R.string.permission_onboarding_bluetooth_desc
    OnboardingStep.NOTIFICATION -> R.string.permission_onboarding_notification_desc
    OnboardingStep.BATTERY_OPTIMIZATION -> R.string.permission_onboarding_battery_desc
}

/**
 * On-demand Material 3 multi-step permission & background reliability wizard
 * (REQ-PRI-007 / ATT-4455, ATT-9638, ATT-10636).
 * Guides Location step explicitly into "Allow all the time" before requesting Background Location and
 * never silently jumps to Android App-Info Settings without step-by-step instructions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionOnboardingSheet(
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val steps = remember {
        listOf(
            OnboardingStep.LOCATION,
            OnboardingStep.BLUETOOTH,
            OnboardingStep.NOTIFICATION,
            OnboardingStep.BATTERY_OPTIMIZATION
        )
    }
    var currentStepIndex by rememberSaveable { mutableIntStateOf(0) }
    val currentStep = steps[currentStepIndex.coerceIn(0, steps.lastIndex)]
    var isCurrentGranted by remember(currentStepIndex) { mutableStateOf(isStepPermissionGranted(context, currentStep)) }
    var hasFineLocation by remember(currentStepIndex) { mutableStateOf(hasFineLocationAccess(context)) }
    var hasBgLocation by remember(currentStepIndex) { mutableStateOf(checkHasBackgroundLocationPermission(context)) }
    var locationSettingsGuide by rememberSaveable(currentStepIndex) {
        mutableStateOf(
            currentStep == OnboardingStep.LOCATION &&
                !isCurrentGranted &&
                evaluateOnboardingLocationPermanentDenial(context, hasFineLocation, hasBgLocation)
        )
    }
    var lastFineLaunchMs by remember { mutableLongStateOf(0L) }
    var lastBgLaunchMs by remember { mutableLongStateOf(0L) }

    fun refreshStates() {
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

    fun advanceOrFinish() {
        locationSettingsGuide = false
        if (currentStepIndex < steps.lastIndex) currentStepIndex++ else onFinish()
    }

    val bgLocationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        DeviceLocalPermissionPrefs.markBackgroundLocationRequested(context)
        refreshStates()
        val bgPermanentlyDenied = !granted && shouldFallbackToSettingsOnDenial(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            lastBgLaunchMs
        )
        if (isCurrentGranted) advanceOrFinish()
        else if (bgPermanentlyDenied) locationSettingsGuide = true
    }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
        refreshStates()
        when {
            isCurrentGranted -> advanceOrFinish()
            hasFineLocation -> Unit // Pause on refreshed "Allow all the time" (or BG guide if permanently denied)
            shouldFallbackToSettingsOnDenial(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
                lastFineLaunchMs
            ) -> locationSettingsGuide = true
        }
    }

    val bluetoothLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshStates()
        if (isCurrentGranted) advanceOrFinish()
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshStates()
        if (isCurrentGranted) advanceOrFinish()
    }

    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshStates()
        if (isCurrentGranted) advanceOrFinish()
    }

    DisposableEffect(lifecycleOwner, currentStep) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshStates()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationGuidance = resolveOnboardingLocationGuidance(
        currentStep = currentStep,
        isCurrentStepGranted = isCurrentGranted,
        hasFineLocation = hasFineLocation,
        hasBackgroundLocation = hasBgLocation,
        locationSettingsGuide = locationSettingsGuide
    )

    ModalBottomSheet(
        onDismissRequest = onFinish,
        sheetState = sheetState,
        shape = BottomSheetDesign.SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = BottomSheetDesign.SheetTonalElevation,
        dragHandle = { MinimumDragHandle() },
        modifier = modifier
    ) {
        PermissionOnboardingContent(
            currentStep = currentStep,
            totalSteps = steps.size,
            currentStepIndex = currentStepIndex,
            isCurrentStepGranted = isCurrentGranted,
            guidanceTitle = locationGuidance?.let { stringResource(it.titleRes) },
            guidanceHint = locationGuidance?.let { stringResource(it.hintRes) },
            requiresAppSettings = locationGuidance?.requiresAppSettings == true,
            onOpenSettings = { openAppPermissionSettings(context) },
            onGrant = {
                when (currentStep) {
                    OnboardingStep.LOCATION -> {
                        if (!hasFineLocationAccess(context)) {
                            DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
                            lastFineLaunchMs = SystemClock.elapsedRealtime()
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            locationLauncher.launch(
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
                            lastBgLaunchMs = SystemClock.elapsedRealtime()
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else advanceOrFinish()
                    }
                    OnboardingStep.BLUETOOTH -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            bluetoothLauncher.launch(
                                arrayOf(
                                    Manifest.permission.BLUETOOTH_SCAN,
                                    Manifest.permission.BLUETOOTH_CONNECT
                                )
                            )
                        } else advanceOrFinish()
                    }
                    OnboardingStep.NOTIFICATION -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            LauncherIconManager.notifyExternalNavigationLaunched()
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else advanceOrFinish()
                    }
                    OnboardingStep.BATTERY_OPTIMIZATION ->
                        launchOnboardingBatteryExemption(context, batteryLauncher) { advanceOrFinish() }
                }
            },
            onContinue = { advanceOrFinish() },
            onSkipStep = { advanceOrFinish() },
            onSkipSetup = onFinish
        )
    }
}

/**
 * Pure presentational content for the permission onboarding bottom sheet.
 * Renders a single non-redundant description paragraph per step plus optional contextual
 * Background Location ("Allow all the time") or guided App-Info instructions (REQ-PRI-007 / ATT-10682, ATT-10636).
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
private fun PreviewPermissionOnboardingLight() = ATrainingTrackerTheme {
    Surface { PermissionOnboardingContent(OnboardingStep.LOCATION, 4, 0, false, {}, {}, {}, {}) }
}

@Preview(name = "Dark Mode - Bluetooth Step", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewPermissionOnboardingDark() = ATrainingTrackerTheme(darkTheme = true) {
    Surface { PermissionOnboardingContent(OnboardingStep.BLUETOOTH, 4, 1, true, {}, {}, {}, {}) }
}

@Preview(name = "AMOLED Dark Mode - Battery Step", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewPermissionOnboardingAmoled() = ATrainingTrackerTheme(darkTheme = true, amoled = true) {
    Surface { PermissionOnboardingContent(OnboardingStep.BATTERY_OPTIMIZATION, 4, 3, false, {}, {}, {}, {}) }
}
