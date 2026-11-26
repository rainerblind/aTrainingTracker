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
import android.app.Application
import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingScreen
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.RationaleStep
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
    fun postWorkoutReliabilityBannerHost_whenBgLocationImmediatelyDenied_fallsBackToAppSettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        var settingsFallbackCount = 0
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    // Simulate OS immediately denying ACCESS_BACKGROUND_LOCATION (permanently blocked)
                    dispatchResult(requestCode, false)
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                ATrainingTrackerTheme {
                    Surface {
                        PostWorkoutReliabilityBannerHost(
                            finishedWorkoutCount = 1,
                            hasDismissedPrompt = false,
                            isExternalModalActive = false,
                            onDismissPersist = {},
                            onOpenAppSettings = { settingsFallbackCount++ }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("BackgroundReliabilityPromptActionButton").performClick()
        composeTestRule.waitForIdle()

        assertEquals(
            "When ACCESS_BACKGROUND_LOCATION is immediately denied/blocked, Enable CTA must fall back to App Settings",
            1,
            settingsFallbackCount
        )
    }
}
