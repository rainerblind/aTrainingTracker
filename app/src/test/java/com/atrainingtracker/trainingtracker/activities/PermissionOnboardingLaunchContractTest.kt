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

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.navigation.checkAreAllPermissionsGranted
import com.atrainingtracker.trainingtracker.ui.settings.tuning.AdvancedTuningScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field

/**
 * Behavioral Robolectric & Compose UI contract tests verifying Zero-Popup Cold Start
 * (no automatic PermissionOnboardingSheet on cold launch) and Settings on-demand mounting
 * of PermissionOnboardingSheet in [AdvancedTuningScreen] (REQ-PRI-007 / TST-PRI-006 / ATT-9638).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class PermissionOnboardingLaunchContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var dataStore: TuningPreferencesDataStore

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(application)
        setTrainingAppStaticField("cAppContext", application)
        setTrainingAppStaticField("cSharedPreferences", prefs)
        dataStore = TuningPreferencesDataStore.getInstance(application)
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    @Test
    @Tst("TST-PRI-006")
    fun cleanInstall_coldStartDoesNotReferenceOrAutoLaunchPermissionOnboardingSheetInAppRoot() = runBlocking {
        dataStore.setHasCompletedPermissionOnboarding(false)
        assertFalse(dataStore.hasCompletedPermissionOnboardingFlow.first())
        assertFalse(checkAreAllPermissionsGranted(application))

        val appClass = Class.forName("com.atrainingtracker.trainingtracker.ui.navigation.ATrainingTrackerAppKt")
        val metadata = appClass.getAnnotation(Metadata::class.java)
        assertNotNull("ATrainingTrackerAppKt must carry Kotlin Metadata", metadata)
        val symbols = metadata!!.data2.toList()
        assertFalse(
            "ATrainingTrackerApp must NOT mount PermissionOnboardingSheet automatically on cold start (ATT-9638 / REQ-PRI-007)",
            symbols.any { it.contains("PermissionOnboardingSheet") }
        )
    }

    @Test
    @Tst("TST-PRI-006")
    fun settingsOnDemand_tappingPermissionsCardInAdvancedTuningOpensPermissionOnboardingSheet() {
        val context: Context = application
        val cardTitle = context.getString(R.string.settings_permissions_reliability_title)
        val locationStepTitle = context.getString(R.string.permission_onboarding_location_title)
        val skipSetupLabel = context.getString(R.string.permission_onboarding_skip_setup)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    onOpenDrawer = null
                )
            }
        }
        composeTestRule.waitForIdle()

        // On-demand entry card is visible; sheet is closed initially
        composeTestRule.onNodeWithTag("settings_permissions_reliability_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(cardTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(skipSetupLabel).assertDoesNotExist()

        // Tap the card -> opens PermissionOnboardingSheet on Step 1 (Location)
        composeTestRule.onNodeWithTag("settings_permissions_reliability_card").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(locationStepTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(skipSetupLabel).assertIsDisplayed()

        // Tapping Skip Setup closes the sheet cleanly
        composeTestRule.onNodeWithText(skipSetupLabel).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(skipSetupLabel).assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_permissions_reliability_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(cardTitle).assertIsDisplayed()
    }
}
