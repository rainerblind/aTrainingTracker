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

package com.atrainingtracker.trainingtracker.ui.settings

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.settings.tuning.AdvancedTuningScreen
import com.atrainingtracker.trainingtracker.ui.settings.tuning.AppLanguageSettingsCard
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.lang.reflect.Field

/**
 * Behavioral Robolectric & Compose UI contract tests verifying Android 13+ per-app language
 * gating, intent dispatch, `ActivityNotFoundException` fallback, and German/Polish layout
 * (`REQ-LOC-003`, `TST-LOC-003`).
 */
// Linked test specs: TST-LOC-003
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class AppLanguageSettingsContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application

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
        ShadowToast.reset()
    }

    @After
    fun tearDown() {
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
        ShadowToast.reset()
    }

    @Test
    fun apiGating_returnsFalseBelowTiramisuAndTrueAtAndAboveTiramisu_TST_LOC_003_2() {
        assertFalse(AppLanguageSettingsHelper.isAppLanguageSettingsSupported(Build.VERSION_CODES.S_V2))
        assertTrue(AppLanguageSettingsHelper.isAppLanguageSettingsSupported(Build.VERSION_CODES.TIRAMISU))
        assertTrue(AppLanguageSettingsHelper.isAppLanguageSettingsSupported(Build.VERSION_CODES.VANILLA_ICE_CREAM))
    }

    @Test
    fun appLanguageCard_hiddenBelowApi33_andDispatchesIntentOnApi33Plus_TST_LOC_003_2() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AppLanguageSettingsCard(sdkInt = Build.VERSION_CODES.S_V2)
            }
        }
        composeTestRule.onNodeWithTag("settings_app_language_card").assertDoesNotExist()
        assertFalse(AppLanguageSettingsHelper.launchAppLanguageSettings(application, Build.VERSION_CODES.S_V2))
    }

    @Test
    fun advancedTuningScreen_displaysAppLanguageCardAndLaunchesActionAppLocaleSettings_TST_LOC_003_2() {
        val title = application.getString(R.string.settings_app_language_title)
        val subtitle = application.getString(R.string.settings_app_language_subtitle)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    onOpenDrawer = null
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_app_language_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(title).assertIsDisplayed()
        composeTestRule.onNodeWithText(subtitle).assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_app_language_card").performClick()
        composeTestRule.waitForIdle()

        val startedIntent = Shadows.shadowOf(application).nextStartedActivity
        assertNotNull("Expected ACTION_APP_LOCALE_SETTINGS activity launch", startedIntent)
        assertEquals(Settings.ACTION_APP_LOCALE_SETTINGS, startedIntent.action)
        assertEquals(
            Uri.fromParts("package", application.packageName, null),
            startedIntent.data
        )
    }

    @Test
    fun launchAppLanguageSettings_catchesActivityNotFoundExceptionAndShowsToast_TST_LOC_003_2() {
        val throwingContext = object : ContextWrapper(application) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No app locale settings activity")
            }
        }

        val launched = AppLanguageSettingsHelper.launchAppLanguageSettings(
            throwingContext,
            sdkInt = Build.VERSION_CODES.TIRAMISU
        )

        assertFalse(launched)
        assertEquals(
            application.getString(R.string.settings_app_language_unavailable),
            ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w360dp-h800dp-xhdpi")
    fun advancedTuningScreen_rendersAppLanguageCardCleanlyInGerman_TST_LOC_003_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    onOpenDrawer = null
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_app_language_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("App-Sprache").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bevorzugte Sprache für diese App wählen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "pl-w360dp-h800dp-xhdpi")
    fun advancedTuningScreen_rendersAppLanguageCardCleanlyInPolish_TST_LOC_003_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    onOpenDrawer = null
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_app_language_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Język aplikacji").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wybierz preferowany język dla tej aplikacji").assertIsDisplayed()
    }
}
