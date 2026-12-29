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
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager

/** Checks whether the specified onboarding step is already granted / satisfied on this device. */
fun isStepPermissionGranted(context: Context, step: OnboardingStep): Boolean = when (step) {
    OnboardingStep.LOCATION -> hasFineLocationAccess(context) && checkHasBackgroundLocationPermission(context)
    OnboardingStep.BLUETOOTH -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        hasRuntimePermission(context, Manifest.permission.BLUETOOTH_SCAN) &&
            hasRuntimePermission(context, Manifest.permission.BLUETOOTH_CONNECT)
    } else true
    OnboardingStep.NOTIFICATION -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        hasRuntimePermission(context, Manifest.permission.POST_NOTIFICATIONS)
    } else true
    OnboardingStep.BATTERY_OPTIMIZATION -> checkIsIgnoringBatteryOptimizationsSafe(context)
}

private fun hasRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

internal fun launchOnboardingBatteryExemption(
    context: Context,
    launcher: ActivityResultLauncher<Intent>,
    onFallback: () -> Unit
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            LauncherIconManager.notifyExternalNavigationLaunched()
            launcher.launch(intent)
        } catch (_: Exception) {
            LauncherIconManager.clearExternalNavigationSuppressionIfInitialized()
            onFallback()
        }
    } else {
        onFallback()
    }
}

/**
 * Contextual guidance payload rendered inside [PermissionOnboardingContent] for the Location step
 * when Background Location ("Allow all the time") or permanently-denied App-Info steps apply
 * (REQ-PRI-007.15, REQ-PRI-007.16 / ATT-10636).
 */
internal data class OnboardingLocationGuidance(
    val titleRes: Int,
    val hintRes: Int,
    val requiresAppSettings: Boolean
)

/**
 * Pure resolver determining whether [OnboardingStep.LOCATION] should show explicit
 * "Allow all the time" guidance or guided App-Info settings instructions.
 */
internal fun resolveOnboardingLocationGuidance(
    currentStep: OnboardingStep,
    isCurrentStepGranted: Boolean,
    hasFineLocation: Boolean,
    hasBackgroundLocation: Boolean,
    locationSettingsGuide: Boolean,
    sdkInt: Int = Build.VERSION.SDK_INT
): OnboardingLocationGuidance? = when {
    currentStep != OnboardingStep.LOCATION || isCurrentStepGranted -> null
    locationSettingsGuide -> OnboardingLocationGuidance(
        titleRes = R.string.permission_rationale_settings_steps_title,
        hintRes = if (hasFineLocation) {
            R.string.background_location_settings_guide_steps
        } else {
            R.string.foreground_location_settings_guide_steps
        },
        requiresAppSettings = true
    )
    hasFineLocation && !hasBackgroundLocation && sdkInt >= Build.VERSION_CODES.Q -> OnboardingLocationGuidance(
        titleRes = R.string.background_location_select_always_title,
        hintRes = R.string.background_location_permission_text,
        requiresAppSettings = false
    )
    else -> null
}

internal const val IMMEDIATE_DENIAL_THRESHOLD_MS = 500L

/**
 * Pure permanent-denial evaluator for [OnboardingStep.LOCATION] matching
 * [isReliabilityStepPermanentlyDenied] in [PostWorkoutReliabilityBannerHost] (ATT-10636).
 */
internal fun isOnboardingLocationPermanentlyDenied(
    hasFineLocation: Boolean,
    needsBackgroundLocation: Boolean,
    hasRequestedForegroundBefore: Boolean,
    shouldShowForegroundRationale: Boolean,
    hasRequestedBackgroundBefore: Boolean,
    shouldShowBackgroundRationale: Boolean
): Boolean = when {
    !hasFineLocation -> hasRequestedForegroundBefore && !shouldShowForegroundRationale
    needsBackgroundLocation -> hasRequestedBackgroundBefore && !shouldShowBackgroundRationale
    else -> false
}

internal fun evaluateOnboardingLocationPermanentDenial(
    context: Context,
    hasFineLocation: Boolean,
    hasBackgroundLocation: Boolean,
    sdkInt: Int = Build.VERSION.SDK_INT
): Boolean = isOnboardingLocationPermanentlyDenied(
    hasFineLocation = hasFineLocation,
    needsBackgroundLocation = sdkInt >= Build.VERSION_CODES.Q && !hasBackgroundLocation,
    hasRequestedForegroundBefore = DeviceLocalPermissionPrefs.hasRequestedForegroundLocation(context),
    shouldShowForegroundRationale =
        shouldShowPermissionRationaleSafe(context, Manifest.permission.ACCESS_FINE_LOCATION),
    hasRequestedBackgroundBefore = DeviceLocalPermissionPrefs.hasRequestedBackgroundLocation(context),
    shouldShowBackgroundRationale =
        shouldShowPermissionRationaleSafe(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
)

/**
 * Re-evaluates whether [OnboardingStep.LOCATION] must show guided App-Info settings instructions
 * after a permission state refresh (e.g. `ON_RESUME` returning from App-Info).
 *
 * When Foreground Location flips `false -> true` while Background Location is still missing, any
 * stale foreground permanent-denial flag is cleared so the sheet offers the normal "Allow all the
 * time" runtime path unless Background Location itself is already permanently denied (ATT-10636).
 */
internal fun resolveLocationSettingsGuideOnRefresh(
    currentStepGranted: Boolean,
    previouslyHadFineLocation: Boolean,
    hasFineLocation: Boolean,
    currentSettingsGuide: Boolean,
    isPermanentlyDeniedNow: Boolean
): Boolean = when {
    currentStepGranted -> false
    !previouslyHadFineLocation && hasFineLocation -> isPermanentlyDeniedNow
    else -> currentSettingsGuide || isPermanentlyDeniedNow
}

internal fun shouldEnterLocationSettingsGuideOnDenial(
    elapsedMs: Long,
    shouldShowRationale: Boolean
): Boolean = elapsedMs < IMMEDIATE_DENIAL_THRESHOLD_MS || !shouldShowRationale

internal fun hasFineLocationAccess(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun OnboardingGuidanceCard(
    title: String?,
    hint: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("PermissionOnboardingGuidanceCard"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun OnboardingStepHeaderRow(
    currentStepIndex: Int,
    totalSteps: Int,
    onSkipSetup: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.permission_onboarding_step_format, currentStepIndex + 1, totalSteps),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        TextButton(onClick = onSkipSetup) {
            Text(
                text = stringResource(R.string.permission_onboarding_skip_setup),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun OnboardingStepActionButtons(
    isFinalStep: Boolean,
    isCurrentStepGranted: Boolean,
    requiresAppSettings: Boolean,
    onGrant: () -> Unit,
    onContinue: () -> Unit,
    onOpenSettings: () -> Unit,
    onSkipStep: () -> Unit
) {
    val primaryText = when {
        isCurrentStepGranted -> stringResource(
            if (isFinalStep) R.string.permission_onboarding_finish else R.string.permission_onboarding_continue
        )
        requiresAppSettings -> stringResource(R.string.permission_rationale_open_settings)
        else -> stringResource(R.string.permission_onboarding_grant)
    }
    val primaryClick = when {
        isCurrentStepGranted -> onContinue
        requiresAppSettings -> onOpenSettings
        else -> onGrant
    }

    Button(onClick = primaryClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Text(
            text = primaryText,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    TextButton(onClick = onSkipStep, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.permission_onboarding_skip_step),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
