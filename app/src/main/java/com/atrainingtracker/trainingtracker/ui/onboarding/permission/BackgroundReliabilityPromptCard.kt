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
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.findActivity
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.RationaleStep
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.launchBatteryOptimizationIntent

/**
 * Resolves the next minimal Just-In-Time permission step required to start recording right now
 * (REQ-PRI-007 / ATT-9638).
 *
 * Strictly requests ONLY what is needed for foreground workout start:
 * 1. Precise Location (only when a GPS/Fused sensor is active and fine location is missing).
 * 2. Notification (API 33+, non-blocking if declined).
 * 3. Bluetooth Connect (API 31+, ONLY when BLE remote sensors are actually paired, non-blocking if declined).
 *
 * Background Location and Battery Optimization System Settings detours are deferred off Start
 * and handled via [BackgroundReliabilityPromptCard] once `finishedWorkoutCount >= 1` or on demand in Settings.
 */
fun resolveNextStartPermissionStep(
    hasActiveLocationSensor: Boolean,
    hasFineLocation: Boolean,
    hasNotification: Boolean,
    isNotificationDismissed: Boolean,
    hasPairedBluetoothSensors: Boolean,
    hasBluetoothConnect: Boolean,
    isBluetoothDismissed: Boolean
): RationaleStep = when {
    hasActiveLocationSensor && !hasFineLocation -> RationaleStep.FOREGROUND
    !hasNotification && !isNotificationDismissed -> RationaleStep.NOTIFICATION
    hasPairedBluetoothSensors && !hasBluetoothConnect && !isBluetoothDismissed -> RationaleStep.BLUETOOTH
    else -> RationaleStep.NONE
}

/**
 * Evaluates whether the non-blocking post-workout screen-off background reliability prompt
 * should be surfaced (REQ-PRI-007 / ATT-9638).
 *
 * Returns `true` strictly when:
 * - At least one workout has been completed (`finishedWorkoutCount >= 1`),
 * - Dismissal preference has loaded as `false` (`null` suppresses Frame-0 flash per Rule 82),
 * - No Jubilee, Sensor Quota, or Garage upgrade modal is currently active, and
 * - Either Background Location (`ACCESS_BACKGROUND_LOCATION`) or Battery Optimization exemption is missing.
 */
fun shouldShowPostWorkoutReliabilityPrompt(
    finishedWorkoutCount: Int,
    hasBackgroundLocation: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    hasDismissedPrompt: Boolean?,
    isJubileeModalActive: Boolean,
    isQuotaModalActive: Boolean,
    isGarageNudgeActive: Boolean = false
): Boolean {
    if (finishedWorkoutCount < 1) return false
    if (hasDismissedPrompt != false) return false
    if (isJubileeModalActive || isQuotaModalActive || isGarageNudgeActive) return false
    return !hasBackgroundLocation || !isIgnoringBatteryOptimizations
}

/**
 * Checks whether background location access is granted (always `true` below Android 10 / API 29).
 */
fun checkHasBackgroundLocationPermission(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT
): Boolean {
    if (sdkInt < Build.VERSION_CODES.Q) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
}

/**
 * Checks whether battery optimization exemption is granted (always `true` below Android 6 / API 23).
 */
fun checkIsIgnoringBatteryOptimizationsSafe(
    context: Context,
    sdkInt: Int = Build.VERSION.SDK_INT
): Boolean {
    if (sdkInt < Build.VERSION_CODES.M) return true
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
}

/**
 * Opens the app's Android Application Details Settings screen safely with OEM crash guard
 * (last-resort fallback when direct runtime permission requests are permanently denied; Coding Standards §3.1).
 */
fun openAppPermissionSettings(context: Context) {
    LauncherIconManager.notifyExternalNavigationLaunched()
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        LauncherIconManager.clearExternalNavigationSuppressionIfInitialized()
    }
}

/**
 * Pure decision helper determining whether requesting `ACCESS_BACKGROUND_LOCATION` must fall back
 * directly to Application Details Settings (when fine location is missing or background location was
 * permanently denied and Android would silently suppress the runtime prompt).
 */
fun shouldOpenSettingsForBackgroundLocation(
    hasFineLocation: Boolean,
    hasRequestedBefore: Boolean,
    shouldShowRationale: Boolean
): Boolean = !hasFineLocation || (hasRequestedBefore && !shouldShowRationale)

/**
 * Runtime-first location action for [PostWorkoutReliabilityBannerHost] (REQ-STB-055.4.2 / ATT-10635).
 */
enum class ReliabilityLocationAction {
    REQUEST_FINE_LOCATION,
    REQUEST_BACKGROUND_LOCATION,
    OPEN_APP_SETTINGS
}

/**
 * Resolves the next location permission action for [PostWorkoutReliabilityBannerHost]:
 * requests native runtime `ACCESS_FINE_LOCATION` first when missing (unless permanently denied on
 * this device), then `ACCESS_BACKGROUND_LOCATION`, falling back to App Info Settings only when blocked.
 */
fun resolveReliabilityLocationAction(
    hasFineLocation: Boolean,
    hasRequestedFineBefore: Boolean,
    shouldShowFineRationale: Boolean,
    hasRequestedBgBefore: Boolean,
    shouldShowBgRationale: Boolean
): ReliabilityLocationAction = when {
    !hasFineLocation -> {
        if (hasRequestedFineBefore && !shouldShowFineRationale) {
            ReliabilityLocationAction.OPEN_APP_SETTINGS
        } else {
            ReliabilityLocationAction.REQUEST_FINE_LOCATION
        }
    }
    hasRequestedBgBefore && !shouldShowBgRationale -> ReliabilityLocationAction.OPEN_APP_SETTINGS
    else -> ReliabilityLocationAction.REQUEST_BACKGROUND_LOCATION
}

private fun hasFineLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

private fun shouldShowPermissionRationaleSafe(context: Context, permission: String): Boolean =
    context.findActivity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } ?: false

private fun shouldFallbackToSettingsOnDenial(context: Context, permission: String, launchElapsedMs: Long): Boolean {
    val elapsedMs = SystemClock.elapsedRealtime() - launchElapsedMs
    return elapsedMs < 500L || !shouldShowPermissionRationaleSafe(context, permission)
}

private fun needsBackgroundLocationRequest(context: Context): Boolean =
    !checkHasBackgroundLocationPermission(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

private fun resolveHostLocationAction(
    context: Context,
    hasFineLocation: Boolean,
    hasRequestedBgInSession: Boolean
): ReliabilityLocationAction = resolveReliabilityLocationAction(
    hasFineLocation = hasFineLocation,
    hasRequestedFineBefore = DeviceLocalPermissionPrefs.hasRequestedForegroundLocation(context),
    shouldShowFineRationale = shouldShowPermissionRationaleSafe(context, Manifest.permission.ACCESS_FINE_LOCATION),
    hasRequestedBgBefore = hasRequestedBgInSession,
    shouldShowBgRationale = shouldShowPermissionRationaleSafe(
        context,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION
    )
)

private fun dispatchReliabilityLocationAction(
    action: ReliabilityLocationAction,
    onRequestFine: () -> Unit,
    onRequestBackground: () -> Unit,
    onOpenSettings: () -> Unit
) = when (action) {
    ReliabilityLocationAction.REQUEST_FINE_LOCATION -> onRequestFine()
    ReliabilityLocationAction.REQUEST_BACKGROUND_LOCATION -> onRequestBackground()
    ReliabilityLocationAction.OPEN_APP_SETTINGS -> onOpenSettings()
}

/**
 * Reusable stateful host rendering [BackgroundReliabilityPromptCard] on Start and Aftermath screens
 * once `finishedWorkoutCount >= 1` and Background Location or Battery Optimization exemption is missing
 * (REQ-PRI-007 / ATT-9638).
 */
@Composable
fun PostWorkoutReliabilityBannerHost(
    finishedWorkoutCount: Int,
    hasDismissedPrompt: Boolean?,
    isExternalModalActive: Boolean,
    onDismissPersist: () -> Unit,
    modifier: Modifier = Modifier,
    visibleBottomSpacing: Dp = 0.dp,
    onOpenAppSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val openSettingsFallback = remember(context, onOpenAppSettings) {
        {
            onOpenAppSettings()
            openAppPermissionSettings(context)
        }
    }

    var hasFineLocation by remember { mutableStateOf(hasFineLocationPermission(context)) }
    var hasBgLocation by remember { mutableStateOf(checkHasBackgroundLocationPermission(context)) }
    var isBatteryExempt by remember { mutableStateOf(checkIsIgnoringBatteryOptimizationsSafe(context)) }
    var hasRequestedBgInSession by rememberSaveable { mutableStateOf(false) }
    var lastFineLaunchElapsedMs by remember { mutableLongStateOf(0L) }
    var lastBgLaunchElapsedMs by remember { mutableLongStateOf(0L) }

    val refreshStates = {
        hasFineLocation = hasFineLocationPermission(context)
        hasBgLocation = checkHasBackgroundLocationPermission(context)
        isBatteryExempt = checkIsIgnoringBatteryOptimizationsSafe(context)
    }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshStates()
        val bgMissing = !granted && !checkHasBackgroundLocationPermission(context)
        if (bgMissing && shouldFallbackToSettingsOnDenial(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                lastBgLaunchElapsedMs
            )
        ) {
            openSettingsFallback()
        }
    }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
        refreshStates()
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasFineLocationPermission(context)
        if (fineGranted && needsBackgroundLocationRequest(context)) {
            hasRequestedBgInSession = true
            lastBgLaunchElapsedMs = SystemClock.elapsedRealtime()
            LauncherIconManager.notifyExternalNavigationLaunched()
            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else if (!fineGranted && shouldFallbackToSettingsOnDenial(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
                lastFineLaunchElapsedMs
            )
        ) {
            openSettingsFallback()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val visible = shouldShowPostWorkoutReliabilityPrompt(
        finishedWorkoutCount = finishedWorkoutCount,
        hasBackgroundLocation = hasBgLocation,
        isIgnoringBatteryOptimizations = isBatteryExempt,
        hasDismissedPrompt = hasDismissedPrompt,
        isJubileeModalActive = isExternalModalActive,
        isQuotaModalActive = false,
        isGarageNudgeActive = false
    )

    BackgroundReliabilityPromptCard(
        visible = visible,
        missingBackgroundLocation = !hasBgLocation,
        missingBatteryExemption = !isBatteryExempt,
        onEnableClick = {
            if (needsBackgroundLocationRequest(context)) {
                dispatchReliabilityLocationAction(
                    action = resolveHostLocationAction(context, hasFineLocation, hasRequestedBgInSession),
                    onRequestFine = {
                        DeviceLocalPermissionPrefs.markForegroundLocationRequested(context)
                        lastFineLaunchElapsedMs = SystemClock.elapsedRealtime()
                        LauncherIconManager.notifyExternalNavigationLaunched()
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onRequestBackground = {
                        hasRequestedBgInSession = true
                        lastBgLaunchElapsedMs = SystemClock.elapsedRealtime()
                        LauncherIconManager.notifyExternalNavigationLaunched()
                        bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    },
                    onOpenSettings = openSettingsFallback
                )
            } else if (!isBatteryExempt) {
                launchBatteryOptimizationIntent(context)
            }
        },
        onDismissClick = onDismissPersist,
        visibleBottomSpacing = visibleBottomSpacing,
        modifier = modifier
    )
}

/**
 * Calm, non-blocking, dismissible Material 3 card surfaced after the athlete completes Workout #1
 * when Background Location or Battery Optimization exemption is still missing (REQ-PRI-007 / ATT-9638).
 */
@Composable
fun BackgroundReliabilityPromptCard(
    visible: Boolean,
    missingBackgroundLocation: Boolean,
    missingBatteryExemption: Boolean,
    onEnableClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
    visibleBottomSpacing: Dp = 0.dp
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        val bodyText = when {
            missingBackgroundLocation && missingBatteryExemption ->
                stringResource(R.string.background_reliability_prompt_desc_both)
            missingBackgroundLocation ->
                stringResource(R.string.background_reliability_prompt_desc_bg_location)
            else ->
                stringResource(R.string.background_reliability_prompt_desc_battery)
        }

        Column(modifier = Modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("BackgroundReliabilityPromptCard"),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.background_reliability_prompt_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismissClick,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("BackgroundReliabilityPromptDismissIcon")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.background_reliability_prompt_dismiss_desc),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismissClick,
                        modifier = Modifier.testTag("BackgroundReliabilityPromptDismissButton")
                    ) {
                        Text(
                            text = stringResource(R.string.permission_rationale_not_now),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onEnableClick,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("BackgroundReliabilityPromptActionButton")
                    ) {
                        Text(
                            text = stringResource(R.string.background_reliability_prompt_action),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        if (visibleBottomSpacing > 0.dp) {
            Spacer(modifier = Modifier.height(visibleBottomSpacing))
        }
        }
    }
}

@Preview(name = "Light Mode - Both Missing", showBackground = true)
@Composable
private fun PreviewBackgroundReliabilityPromptLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            BackgroundReliabilityPromptCard(
                visible = true,
                missingBackgroundLocation = true,
                missingBatteryExemption = true,
                onEnableClick = {},
                onDismissClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Dark Mode - Battery Missing", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewBackgroundReliabilityPromptDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            BackgroundReliabilityPromptCard(
                visible = true,
                missingBackgroundLocation = false,
                missingBatteryExemption = true,
                onEnableClick = {},
                onDismissClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "AMOLED Mode - BG Location Missing", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewBackgroundReliabilityPromptAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            BackgroundReliabilityPromptCard(
                visible = true,
                missingBackgroundLocation = true,
                missingBatteryExemption = false,
                onEnableClick = {},
                onDismissClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
