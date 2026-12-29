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
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.preference.PreferenceManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.monetization.findActivity
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingScreen
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.PermissionRationaleContent
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.RationaleStep
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.RationaleType
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Unit & behavioral Compose UI tests for Zero-Friction First Launch, minimal Start #1 cascade,
 * and post-workout deferred screen-off background reliability prompt (REQ-PRI-007 / TST-PRI-006 / ATT-9638).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class BackgroundReliabilityPromptTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun shouldShowPostWorkoutReliabilityPrompt_gatingMatrix() {
        // Day-0 (0 finished workouts) -> NEVER shown
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 0,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )

        // DataStore still loading (null) -> suppressed to prevent Frame-0 flash (Rule 82)
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = null,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )

        // Already dismissed -> NEVER nags again
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 5,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = true,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )

        // Jubilee / Quota / Garage modal active -> non-colliding suppression
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = false,
                isJubileeModalActive = true,
                isQuotaModalActive = false
            )
        )
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = true
            )
        )
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = false,
                isGarageNudgeActive = true
            )
        )

        // Both Background Location and Battery Optimization already granted -> hidden
        assertFalse(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = true,
                isIgnoringBatteryOptimizations = true,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )

        // Finished >= 1, not dismissed, no modal, missing BG location -> SHOWN
        assertTrue(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = true,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )

        // Finished >= 1, not dismissed, no modal, missing Battery exemption -> SHOWN
        assertTrue(
            shouldShowPostWorkoutReliabilityPrompt(
                finishedWorkoutCount = 1,
                hasBackgroundLocation = true,
                isIgnoringBatteryOptimizations = false,
                hasDismissedPrompt = false,
                isJubileeModalActive = false,
                isQuotaModalActive = false
            )
        )
    }

    @Test
    fun resolveNextStartPermissionStep_coversMinimalFreshInstallAndPairedBlePaths() {
        // Fresh install, GPS active, no permissions -> FOREGROUND (Location)
        assertEquals(
            RationaleStep.FOREGROUND,
            resolveNextStartPermissionStep(
                hasActiveLocationSensor = true,
                hasFineLocation = false,
                hasNotification = false,
                isNotificationDismissed = false,
                hasPairedBluetoothSensors = false,
                hasBluetoothConnect = false,
                isBluetoothDismissed = false
            )
        )

        // Fresh install, GPS granted, Notification missing -> NOTIFICATION
        assertEquals(
            RationaleStep.NOTIFICATION,
            resolveNextStartPermissionStep(
                hasActiveLocationSensor = true,
                hasFineLocation = true,
                hasNotification = false,
                isNotificationDismissed = false,
                hasPairedBluetoothSensors = false,
                hasBluetoothConnect = false,
                isBluetoothDismissed = false
            )
        )

        // Fresh install, GPS granted, Notification declined, NO BLE sensors -> NONE (starts Workout #1 immediately!)
        assertEquals(
            RationaleStep.NONE,
            resolveNextStartPermissionStep(
                hasActiveLocationSensor = true,
                hasFineLocation = true,
                hasNotification = false,
                isNotificationDismissed = true,
                hasPairedBluetoothSensors = false,
                hasBluetoothConnect = false,
                isBluetoothDismissed = false
            )
        )

        // Paired BLE sensor missing BT connect -> BLUETOOTH
        assertEquals(
            RationaleStep.BLUETOOTH,
            resolveNextStartPermissionStep(
                hasActiveLocationSensor = true,
                hasFineLocation = true,
                hasNotification = true,
                isNotificationDismissed = false,
                hasPairedBluetoothSensors = true,
                hasBluetoothConnect = false,
                isBluetoothDismissed = false
            )
        )
    }

    @Test
    fun backgroundReliabilityPromptCard_rendersCopyAndDispatchesEnableAndDismissActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var enableClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    BackgroundReliabilityPromptCard(
                        visible = true,
                        missingBackgroundLocation = true,
                        missingBatteryExemption = true,
                        onEnableClick = { enableClicks++ },
                        onDismissClick = { dismissClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptCard").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.background_reliability_prompt_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.background_reliability_prompt_desc_both)).assertIsDisplayed()

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptActionButton").performClick()
        assertEquals(1, enableClicks)

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptDismissButton").performClick()
        assertEquals(1, dismissClicks)

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptDismissIcon").performClick()
        assertEquals(2, dismissClicks)
    }

    @Test
    fun controlTrackingScreen_dayZeroCleanInstall_showsZeroReliabilityBannerAndMinimalLocationRationaleOnStart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val startLabel = context.getString(R.string.start_tracking)
        val locationTitle = context.getString(R.string.permission_rationale_location_title)
        val bluetoothTitle = context.getString(R.string.permission_rationale_bluetooth_title)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ControlTrackingScreen(
                        trackingMode = TrackingMode.READY,
                        searchingFor = null,
                        devices = emptyList(),
                        currentSport = BSportType.RUN,
                        onSearch = {},
                        onDeviceClick = {},
                        onSportSelected = {},
                        onStart = {},
                        onPause = {},
                        onResume = {},
                        onStop = {},
                        showResearchButton = false,
                        hasPairedBluetoothSensors = false,
                        hasActiveLocationSensor = true,
                        finishedWorkoutCount = 0,
                        hasDismissedBackgroundReliabilityPrompt = false,
                        isExternalModalActive = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Zero reliability or battery warning banners on Day-0
        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptCard").assertDoesNotExist()
        composeTestRule.onNodeWithTag("BatteryOptimizationWarningBanner").assertDoesNotExist()

        // Tap Start on clean install -> Location rationale appears WITHOUT Bluetooth card
        composeTestRule.onNodeWithText(startLabel).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(locationTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(bluetoothTitle).assertDoesNotExist()
    }

    @Test
    fun controlTrackingScreen_afterWorkoutOne_showsDismissibleReliabilityBannerAndRespectsModalCollision() {
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ControlTrackingScreen(
                        trackingMode = TrackingMode.READY,
                        searchingFor = null,
                        devices = emptyList(),
                        currentSport = BSportType.BIKE,
                        onSearch = {},
                        onDeviceClick = {},
                        onSportSelected = {},
                        onStart = {},
                        onPause = {},
                        onResume = {},
                        onStop = {},
                        showResearchButton = false,
                        hasPairedBluetoothSensors = false,
                        hasActiveLocationSensor = true,
                        finishedWorkoutCount = 1,
                        hasDismissedBackgroundReliabilityPrompt = false,
                        onDismissBackgroundReliabilityPrompt = { dismissed = true },
                        isExternalModalActive = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptCard").assertIsDisplayed()
        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptDismissButton").performClick()
        assertTrue("Dismiss button must invoke persistence callback", dismissed)
    }

    @Test
    fun controlTrackingScreen_afterWorkoutOne_suppressedWhenJubileeOrQuotaModalActive() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ControlTrackingScreen(
                        trackingMode = TrackingMode.READY,
                        searchingFor = null,
                        devices = emptyList(),
                        currentSport = BSportType.BIKE,
                        onSearch = {},
                        onDeviceClick = {},
                        onSportSelected = {},
                        onStart = {},
                        onPause = {},
                        onResume = {},
                        onStop = {},
                        showResearchButton = false,
                        hasPairedBluetoothSensors = false,
                        hasActiveLocationSensor = true,
                        finishedWorkoutCount = 2,
                        hasDismissedBackgroundReliabilityPrompt = false,
                        isExternalModalActive = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptCard").assertDoesNotExist()
    }

    @Test
    fun controlTrackingScreen_decliningNotificationSystemDialog_startsWorkoutImmediatelyWithoutLoop() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        var startCount = 0
        var notificationRequests = 0
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    if (input == Manifest.permission.POST_NOTIFICATIONS) {
                        notificationRequests++
                        dispatchResult(requestCode, false)
                    }
                }
            }
        }

        val startLabel = app.getString(R.string.start_tracking)
        val continueLabel = app.getString(R.string.permission_rationale_continue)
        val notifTitle = app.getString(R.string.permission_rationale_notification_title)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ATrainingTrackerTheme {
                    Surface {
                        ControlTrackingScreen(
                            trackingMode = TrackingMode.READY,
                            searchingFor = null,
                            devices = emptyList(),
                            currentSport = BSportType.RUN,
                            onSearch = {},
                            onDeviceClick = {},
                            onSportSelected = {},
                            onStart = { startCount++ },
                            onPause = {},
                            onResume = {},
                            onStop = {},
                            showResearchButton = false,
                            hasPairedBluetoothSensors = false,
                            hasActiveLocationSensor = true,
                            finishedWorkoutCount = 0
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Start -> Notification rationale appears
        composeTestRule.onNodeWithText(startLabel).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(notifTitle)[0].assertIsDisplayed()

        // Tap Continue -> system dialog returns denied (false) -> MUST start immediately with zero loop
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()

        assertEquals("Notification permission must be requested once", 1, notificationRequests)
        assertEquals("Workout #1 must start immediately when notification dialog is declined", 1, startCount)
        composeTestRule.onAllNodesWithText(notifTitle).assertCountEquals(0)
    }

    @Test
    fun controlTrackingScreen_decliningBluetoothSystemDialog_startsWorkoutImmediatelyWithoutLoop() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )

        var startCount = 0
        var btRequests = 0
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    btRequests++
                    dispatchResult(
                        requestCode,
                        mapOf(
                            Manifest.permission.BLUETOOTH_CONNECT to false,
                            Manifest.permission.BLUETOOTH_SCAN to false
                        )
                    )
                }
            }
        }

        val startLabel = app.getString(R.string.start_tracking)
        val continueLabel = app.getString(R.string.permission_rationale_continue)
        val btTitle = app.getString(R.string.permission_rationale_bluetooth_title)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ATrainingTrackerTheme {
                    Surface {
                        ControlTrackingScreen(
                            trackingMode = TrackingMode.READY,
                            searchingFor = null,
                            devices = emptyList(),
                            currentSport = BSportType.BIKE,
                            onSearch = {},
                            onDeviceClick = {},
                            onSportSelected = {},
                            onStart = { startCount++ },
                            onPause = {},
                            onResume = {},
                            onStop = {},
                            showResearchButton = false,
                            hasPairedBluetoothSensors = true,
                            hasActiveLocationSensor = true,
                            finishedWorkoutCount = 0
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Start -> Bluetooth rationale appears
        composeTestRule.onNodeWithText(startLabel).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(btTitle)[0].assertIsDisplayed()

        // Tap Continue -> system dialog returns denied -> MUST start immediately with zero loop
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()

        assertEquals("Bluetooth permission must be requested once", 1, btRequests)
        assertEquals("Workout must start immediately when Bluetooth dialog is declined", 1, startCount)
        composeTestRule.onAllNodesWithText(btTitle).assertCountEquals(0)
    }

    @Test
    fun shouldOpenSettingsForBackgroundLocation_handlesPermanentDenialAndMissingFineLocation() {
        assertTrue(shouldOpenSettingsForBackgroundLocation(hasFineLocation = false, hasRequestedBefore = false, shouldShowRationale = true))
        assertFalse(shouldOpenSettingsForBackgroundLocation(hasFineLocation = true, hasRequestedBefore = false, shouldShowRationale = false))
        assertFalse(shouldOpenSettingsForBackgroundLocation(hasFineLocation = true, hasRequestedBefore = true, shouldShowRationale = true))
        assertTrue(shouldOpenSettingsForBackgroundLocation(hasFineLocation = true, hasRequestedBefore = true, shouldShowRationale = false))
    }

    @Test
    @Tst("TST-PRI-006.8")
    fun postWorkoutReliabilityBannerHost_whenBgLocationImmediatelyDenied_showsGuidedAppInfoBeforeOpeningSettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DeviceLocalPermissionPrefs.resetForTesting(app)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        var bgRequestCount = 0
        var settingsFallbackCount = 0
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    if (input == Manifest.permission.ACCESS_BACKGROUND_LOCATION) {
                        bgRequestCount++
                        // Simulate OS immediately denying ACCESS_BACKGROUND_LOCATION (permanently blocked)
                        dispatchResult(requestCode, false)
                    }
                }
            }
        }

        val continueLabel = app.getString(R.string.permission_rationale_continue)
        val openSettingsLabel = app.getString(R.string.permission_rationale_open_settings)
        val bgTitle = app.getString(R.string.background_location_permission_title)
        val bgSteps = app.getString(R.string.background_location_settings_guide_steps)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ATrainingTrackerTheme {
                    Surface {
                        PostWorkoutReliabilityBannerHost(
                            finishedWorkoutCount = 1,
                            hasDismissedPrompt = false,
                            isExternalModalActive = false,
                            onDismissPersist = {},
                            onOpenAppSettings = { settingsFallbackCount++ },
                            onLaunchBatteryOptimization = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Step 1: Tap Enable -> opens Background Location rationale sheet (zero premature OS or Settings calls)
        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptActionButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(bgTitle)[0].assertIsDisplayed()
        assertEquals("Enable must show in-app rationale first without firing OS request", 0, bgRequestCount)
        assertEquals("Enable must never jump directly to App Settings", 0, settingsFallbackCount)

        // Step 2: Tap Continue -> fires OS request -> immediate denial keeps sheet open with explicit App-Info steps
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Continue must invoke RequestPermission(ACCESS_BACKGROUND_LOCATION)", 1, bgRequestCount)
        assertEquals("Permanent denial must NEVER silently redirect to App Settings", 0, settingsFallbackCount)
        composeTestRule.onNodeWithText(bgSteps).assertIsDisplayed()
        composeTestRule.onNodeWithText(openSettingsLabel).assertIsDisplayed()

        // Step 3: User explicitly taps Open Settings -> invokes App Settings fallback once
        composeTestRule.onNodeWithText(openSettingsLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Explicit Open Settings tap must invoke App Settings once", 1, settingsFallbackCount)
        DeviceLocalPermissionPrefs.resetForTesting(app)
    }

    @Test
    @Tst("TST-STB-055.3")
    fun controlTrackingScreen_restoredDefaultPrefDoesNotTriggerPermanentDenial() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DeviceLocalPermissionPrefs.resetForTesting(app)
        // Simulate Auto Backup restoring legacy pref_has_requested_foreground_perms = true in default prefs
        PreferenceManager.getDefaultSharedPreferences(app).edit()
            .putBoolean(DeviceLocalPermissionPrefs.KEY_HAS_REQUESTED_FOREGROUND_PERMS, true)
            .commit()

        val startLabel = app.getString(R.string.start_tracking)
        val continueLabel = app.getString(R.string.permission_rationale_continue)
        val openSettingsLabel = app.getString(R.string.permission_rationale_open_settings)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ControlTrackingScreen(
                        trackingMode = TrackingMode.READY,
                        searchingFor = null,
                        devices = emptyList(),
                        currentSport = BSportType.RUN,
                        onSearch = {},
                        onDeviceClick = {},
                        onSportSelected = {},
                        onStart = {},
                        onPause = {},
                        onResume = {},
                        onStop = {},
                        showResearchButton = false,
                        hasPairedBluetoothSensors = false,
                        hasActiveLocationSensor = true,
                        finishedWorkoutCount = 0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(startLabel).performClick()
        composeTestRule.waitForIdle()

        // Restored default pref MUST be ignored: rationale offers native Continue, NOT permanent-denial Open Settings
        composeTestRule.onNodeWithText(continueLabel).assertIsDisplayed()
        composeTestRule.onAllNodesWithText(openSettingsLabel).assertCountEquals(0)

        PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
        DeviceLocalPermissionPrefs.resetForTesting(app)
    }

    @Test
    @Tst("TST-STB-055.4")
    fun resolveReliabilityLocationAction_requestsFineLocationFirstWhenMissing() {
        assertEquals(
            ReliabilityLocationAction.REQUEST_FINE_LOCATION,
            resolveReliabilityLocationAction(
                hasFineLocation = false,
                hasRequestedFineBefore = false,
                shouldShowFineRationale = false,
                hasRequestedBgBefore = false,
                shouldShowBgRationale = false
            )
        )
        assertEquals(
            ReliabilityLocationAction.REQUEST_FINE_LOCATION,
            resolveReliabilityLocationAction(
                hasFineLocation = false,
                hasRequestedFineBefore = true,
                shouldShowFineRationale = true,
                hasRequestedBgBefore = false,
                shouldShowBgRationale = false
            )
        )
        assertEquals(
            ReliabilityLocationAction.OPEN_APP_SETTINGS,
            resolveReliabilityLocationAction(
                hasFineLocation = false,
                hasRequestedFineBefore = true,
                shouldShowFineRationale = false,
                hasRequestedBgBefore = false,
                shouldShowBgRationale = false
            )
        )
        assertEquals(
            ReliabilityLocationAction.REQUEST_BACKGROUND_LOCATION,
            resolveReliabilityLocationAction(
                hasFineLocation = true,
                hasRequestedFineBefore = true,
                shouldShowFineRationale = false,
                hasRequestedBgBefore = false,
                shouldShowBgRationale = false
            )
        )
        assertEquals(
            ReliabilityLocationAction.OPEN_APP_SETTINGS,
            resolveReliabilityLocationAction(
                hasFineLocation = true,
                hasRequestedFineBefore = true,
                shouldShowFineRationale = false,
                hasRequestedBgBefore = true,
                shouldShowBgRationale = false
            )
        )
    }

    @Test
    @Tst("TST-STB-055.4")
    fun postWorkoutReliabilityBannerHost_missingFineLocation_invokesRuntimeFineLauncherBeforeSettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DeviceLocalPermissionPrefs.resetForTesting(app)

        var fineRequestCount = 0
        var bgRequestCount = 0
        var batteryLaunchCount = 0
        var settingsFallbackCount = 0
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    when (input) {
                        is Array<*> -> {
                            fineRequestCount++
                            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
                            dispatchResult(
                                requestCode,
                                mapOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION to true,
                                    Manifest.permission.ACCESS_COARSE_LOCATION to true
                                )
                            )
                        }
                        Manifest.permission.ACCESS_BACKGROUND_LOCATION -> {
                            bgRequestCount++
                            Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            dispatchResult(requestCode, true)
                        }
                    }
                }
            }
        }

        val fgSubtitle = app.getString(R.string.reliability_rationale_fg_subtitle)
        val bgSelectAlways = app.getString(R.string.background_location_select_always_title)
        val batterySubtitle = app.getString(R.string.battery_optimization_rationale_subtitle)
        val continueLabel = app.getString(R.string.permission_rationale_continue)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ATrainingTrackerTheme {
                    Surface {
                        PostWorkoutReliabilityBannerHost(
                            finishedWorkoutCount = 3,
                            hasDismissedPrompt = false,
                            isExternalModalActive = false,
                            onDismissPersist = {},
                            onOpenAppSettings = { settingsFallbackCount++ },
                            onLaunchBatteryOptimization = { batteryLaunchCount++ }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Enable when !hasFineLocation -> MUST open in-app Foreground rationale, NOT App Settings
        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptActionButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(fgSubtitle).assertIsDisplayed()
        assertEquals("Tapping Enable must open in-app rationale before launching OS dialog", 0, fineRequestCount)
        assertEquals("Tapping Enable with !hasFineLocation must never jump to App Settings", 0, settingsFallbackCount)

        // Tap Continue on Step 1 -> launches native runtime Fine Location dialog -> grants -> advances to Step 2 BG rationale
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Continue on Step 1 must request runtime fine permission", 1, fineRequestCount)
        assertEquals("Step 2 BG rationale must appear before invoking ACCESS_BACKGROUND_LOCATION", 0, bgRequestCount)
        composeTestRule.onNodeWithText(bgSelectAlways).assertIsDisplayed()
        assertTrue(
            "DeviceLocalPermissionPrefs must record foreground request",
            DeviceLocalPermissionPrefs.hasRequestedForegroundLocation(app)
        )

        // Tap Continue on Step 2 -> launches ACCESS_BACKGROUND_LOCATION -> grants -> advances to Step 3 Battery rationale
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Continue on Step 2 must request ACCESS_BACKGROUND_LOCATION", 1, bgRequestCount)
        assertEquals("Step 3 Battery rationale must appear before launching battery intent", 0, batteryLaunchCount)
        composeTestRule.onNodeWithText(batterySubtitle).assertIsDisplayed()
        assertTrue(
            "DeviceLocalPermissionPrefs must record background request",
            DeviceLocalPermissionPrefs.hasRequestedBackgroundLocation(app)
        )

        // Tap Continue on Step 3 -> launches direct battery optimization intent
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Continue on Step 3 must invoke direct battery optimization intent", 1, batteryLaunchCount)
        assertEquals("Guided runtime grant flow must never open App Info Settings", 0, settingsFallbackCount)
        DeviceLocalPermissionPrefs.resetForTesting(app)
    }

    @Test
    @Tst("TST-PRI-006.8")
    fun resolveNextReliabilityStep_walksStrictlyThroughMissingPermissionsAcrossApiLevels() {
        // API 34: all missing -> FOREGROUND_LOCATION -> BACKGROUND_LOCATION -> BATTERY_OPTIMIZATION -> NONE
        assertEquals(
            ReliabilityPermissionStep.FOREGROUND_LOCATION,
            resolveNextReliabilityStep(
                hasFineLocation = false,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 34
            )
        )
        assertEquals(
            ReliabilityPermissionStep.BACKGROUND_LOCATION,
            resolveNextReliabilityStep(
                hasFineLocation = true,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 34
            )
        )
        assertEquals(
            ReliabilityPermissionStep.BATTERY_OPTIMIZATION,
            resolveNextReliabilityStep(
                hasFineLocation = true,
                hasBackgroundLocation = true,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 34
            )
        )
        assertEquals(
            ReliabilityPermissionStep.BATTERY_OPTIMIZATION,
            resolveNextReliabilityStep(
                hasFineLocation = true,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 34,
                skipBackgroundLocation = true
            )
        )
        assertEquals(
            ReliabilityPermissionStep.NONE,
            resolveNextReliabilityStep(
                hasFineLocation = true,
                hasBackgroundLocation = true,
                isIgnoringBatteryOptimizations = true,
                sdkInt = 34
            )
        )
        // API 28 (< Q): no Background Location permission exists -> goes directly to BATTERY_OPTIMIZATION
        assertEquals(
            ReliabilityPermissionStep.BATTERY_OPTIMIZATION,
            resolveNextReliabilityStep(
                hasFineLocation = false,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 28
            )
        )
        // API 22 (< M): neither Background Location nor Battery Optimization applies -> NONE
        assertEquals(
            ReliabilityPermissionStep.NONE,
            resolveNextReliabilityStep(
                hasFineLocation = false,
                hasBackgroundLocation = false,
                isIgnoringBatteryOptimizations = false,
                sdkInt = 22
            )
        )
    }

    @Test
    @Tst("TST-PRI-006.8")
    fun isReliabilityStepPermanentlyDenied_tracksForegroundAndBackgroundIndependently() {
        assertFalse(
            isReliabilityStepPermanentlyDenied(
                step = ReliabilityPermissionStep.FOREGROUND_LOCATION,
                hasRequestedForegroundBefore = false,
                shouldShowForegroundRationale = false,
                hasRequestedBackgroundBefore = true,
                shouldShowBackgroundRationale = false
            )
        )
        assertFalse(
            isReliabilityStepPermanentlyDenied(
                step = ReliabilityPermissionStep.FOREGROUND_LOCATION,
                hasRequestedForegroundBefore = true,
                shouldShowForegroundRationale = true,
                hasRequestedBackgroundBefore = false,
                shouldShowBackgroundRationale = false
            )
        )
        assertTrue(
            isReliabilityStepPermanentlyDenied(
                step = ReliabilityPermissionStep.FOREGROUND_LOCATION,
                hasRequestedForegroundBefore = true,
                shouldShowForegroundRationale = false,
                hasRequestedBackgroundBefore = false,
                shouldShowBackgroundRationale = false
            )
        )
        assertTrue(
            isReliabilityStepPermanentlyDenied(
                step = ReliabilityPermissionStep.BACKGROUND_LOCATION,
                hasRequestedForegroundBefore = false,
                shouldShowForegroundRationale = false,
                hasRequestedBackgroundBefore = true,
                shouldShowBackgroundRationale = false
            )
        )
        assertFalse(
            isReliabilityStepPermanentlyDenied(
                step = ReliabilityPermissionStep.BATTERY_OPTIMIZATION,
                hasRequestedForegroundBefore = true,
                shouldShowForegroundRationale = false,
                hasRequestedBackgroundBefore = true,
                shouldShowBackgroundRationale = false
            )
        )
    }

    @Test
    @Tst("TST-PRI-006.8")
    fun postWorkoutReliabilityBannerHost_skippingBgLocationRationale_advancesToBatteryOptimizationRationale() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DeviceLocalPermissionPrefs.resetForTesting(app)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        var batteryLaunchCount = 0
        val notNowLabel = app.getString(R.string.permission_rationale_not_now)
        val continueLabel = app.getString(R.string.permission_rationale_continue)
        val bgSelectAlways = app.getString(R.string.background_location_select_always_title)
        val batterySubtitle = app.getString(R.string.battery_optimization_rationale_subtitle)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    PostWorkoutReliabilityBannerHost(
                        finishedWorkoutCount = 2,
                        hasDismissedPrompt = false,
                        isExternalModalActive = false,
                        onDismissPersist = {},
                        onLaunchBatteryOptimization = { batteryLaunchCount++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Enable -> opens Background Location rationale
        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptActionButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(bgSelectAlways).assertIsDisplayed()

        // Tap "Not Now" on BG rationale (sheet button is the last matching node in dialog) -> advances to Battery rationale
        composeTestRule.onAllNodesWithText(notNowLabel).let { nodes ->
            nodes[nodes.fetchSemanticsNodes().lastIndex].performClick()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(batterySubtitle).assertIsDisplayed()

        // Tap Continue -> invokes direct battery optimization launcher
        composeTestRule.onNodeWithText(continueLabel).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, batteryLaunchCount)
    }

    @Test
    @Tst("TST-PRI-002.6")
    fun permissionRationaleContent_backgroundAndBattery_renderDistinctNonDuplicatedCopyAndSettingsGuides() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        fun collectTexts(): List<String> {
            val out = mutableListOf<String>()
            fun visit(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString("") { it.text }
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { out.add(it) }
                node.children.forEach { visit(it) }
            }
            visit(composeTestRule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
            return out
        }

        var activeType by mutableStateOf(RationaleType.BACKGROUND_LOCATION)
        var permanentlyDenied by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    PermissionRationaleContent(
                        rationaleType = activeType,
                        isPermanentlyDenied = permanentlyDenied,
                        onContinue = {},
                        onOpenSettings = {},
                        onDismissRequest = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Background Location normal mode: zero duplicate paragraphs
        val bgDuplicates = collectTexts().groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("BACKGROUND_LOCATION rationale must not duplicate text: $bgDuplicates", bgDuplicates.isEmpty())
        composeTestRule.onNodeWithText(app.getString(R.string.background_location_select_always_title)).assertIsDisplayed()

        // Background Location permanently denied: shows explicit step-by-step App-Info guide + Open Settings
        composeTestRule.runOnIdle { permanentlyDenied = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(app.getString(R.string.background_location_settings_guide_steps)).assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.permission_rationale_open_settings)).assertIsDisplayed()

        // Foreground Location permanently denied: shows explicit step-by-step App-Info guide + Open Settings
        composeTestRule.runOnIdle { activeType = RationaleType.FOREGROUND; permanentlyDenied = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(app.getString(R.string.foreground_location_settings_guide_steps)).assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.permission_rationale_open_settings)).assertIsDisplayed()

        // Battery Optimization: distinct subtitle & description card (zero duplicate text)
        composeTestRule.runOnIdle { activeType = RationaleType.BATTERY_OPTIMIZATION; permanentlyDenied = false }
        composeTestRule.waitForIdle()
        val batteryDuplicates = collectTexts().groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue(
            "BATTERY_OPTIMIZATION rationale must not duplicate body text (only header/card title may match): " +
                batteryDuplicates.filterKeys { it != app.getString(R.string.battery_optimization_title) },
            batteryDuplicates.filterKeys { it != app.getString(R.string.battery_optimization_title) }.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRI-006.10")
    @Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1200dp-xhdpi")
    fun captureReliabilityRationaleScreenshots_deAndEn_lightAndDark() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        fun createLocalizedContext(langTag: String): Context {
            val config = Configuration(baseContext.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(langTag))
            }
            return baseContext.createConfigurationContext(config)
        }

        var lang by mutableStateOf("de")
        var dark by mutableStateOf(false)
        var mode by mutableStateOf("bg_normal")

        composeTestRule.setContent {
            val localizedContext = createLocalizedContext(lang)
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration
            ) {
                ATrainingTrackerTheme(darkTheme = dark) {
                    Surface(modifier = Modifier.fillMaxWidth().testTag("att10636_capture_root")) {
                        when (mode) {
                            "bg_normal" -> PermissionRationaleContent(
                                rationaleType = RationaleType.BACKGROUND_LOCATION,
                                isPermanentlyDenied = false,
                                enableVerticalScroll = false,
                                applyNavigationBarsPadding = false,
                                onContinue = {},
                                onOpenSettings = {},
                                onDismissRequest = {}
                            )
                            "bg_denied" -> PermissionRationaleContent(
                                rationaleType = RationaleType.BACKGROUND_LOCATION,
                                isPermanentlyDenied = true,
                                enableVerticalScroll = false,
                                applyNavigationBarsPadding = false,
                                onContinue = {},
                                onOpenSettings = {},
                                onDismissRequest = {}
                            )
                            "fg_and_battery" -> Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PermissionRationaleContent(
                                    rationaleType = RationaleType.FOREGROUND,
                                    subtitleOverride = localizedContext.getString(R.string.reliability_rationale_fg_subtitle),
                                    enableVerticalScroll = false,
                                    applyNavigationBarsPadding = false,
                                    onContinue = {},
                                    onOpenSettings = {},
                                    onDismissRequest = {}
                                )
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                PermissionRationaleContent(
                                    rationaleType = RationaleType.BATTERY_OPTIMIZATION,
                                    enableVerticalScroll = false,
                                    applyNavigationBarsPadding = false,
                                    onContinue = {},
                                    onOpenSettings = {},
                                    onDismissRequest = {}
                                )
                            }
                            else -> PermissionOnboardingContent(
                                currentStep = OnboardingStep.LOCATION,
                                totalSteps = 4,
                                currentStepIndex = 0,
                                isCurrentStepGranted = false,
                                guidanceTitle = localizedContext.getString(R.string.background_location_select_always_title),
                                guidanceHint = localizedContext.getString(R.string.background_location_permission_text),
                                onGrant = {},
                                onContinue = {},
                                onSkipStep = {},
                                onSkipSetup = {}
                            )
                        }
                    }
                }
            }
        }

        val variants = listOf(
            Triple("de", false, "bg_normal") to "att10636_bg_location_rationale_de_light.png",
            Triple("de", true, "bg_denied") to "att10636_bg_location_denied_guide_de_dark.png",
            Triple("en", false, "fg_and_battery") to "att10636_fg_and_battery_rationale_en_light.png",
            Triple("de", false, "onboarding_bg") to "att10636_onboarding_bg_guidance_de_light.png"
        )
        for ((spec, fileName) in variants) {
            composeTestRule.runOnIdle {
                lang = spec.first
                dark = spec.second
                mode = spec.third
            }
            composeTestRule.waitForIdle()
            val bmp = composeTestRule.onNodeWithTag("att10636_capture_root").captureToImage().asAndroidBitmap()
            val saved = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10636/screenshots/$fileName"
            )
            assertTrue("Screenshot must exist and be non-empty: ${saved.absolutePath}", saved.exists() && saved.length() > 0L)
        }
    }

    @Test
    @Tst("TST-STB-055.4")
    fun postWorkoutReliabilityBannerHost_unwrapsContextWrapperViaFindActivity() {
        val activity = org.robolectric.Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextThemeWrapper(activity, R.style.Theme_aTrainingTracker)
        assertEquals(activity, wrapped.findActivity())
    }

    @Test
    @Tst("TST-STB-055.4")
    fun openAppPermissionSettings_catchesActivityNotFoundAndRollsBackSuppression() {
        val mockManager = io.mockk.mockk<LauncherIconManager>(relaxed = true)
        LauncherIconManager.setInstanceForTesting(mockManager)
        try {
            val failingContext = io.mockk.mockk<Context>(relaxed = true)
            io.mockk.every { failingContext.packageName } returns "com.atrainingtracker"
            io.mockk.every { failingContext.startActivity(any()) } throws ActivityNotFoundException("No settings app")

            openAppPermissionSettings(failingContext)

            io.mockk.verify(exactly = 1) { mockManager.suppressNextStopForExternalNavigation() }
            io.mockk.verify(exactly = 1) { mockManager.clearExternalNavigationSuppression() }
        } finally {
            LauncherIconManager.setInstanceForTesting(null)
        }
    }
}
