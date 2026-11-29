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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorsGpsFilterSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Persistence and behavioral Compose UI tests for Car-Driving Reminder settings toggles
 * (`REQ-TRK-100.4`, `TST-TRK-100.4`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VehicleDrivingAlertSettingsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    @Test
    fun testTuningPreferencesDataStore_carDrivingReminderDefaultsRoundTripAndReset_tstTrk100_4() = runTest {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val store = TuningPreferencesDataStore.createForTesting(
            context = context,
            testScope = testScope,
            dataStoreOverride = InMemoryPreferencesDataStore()
        )
        TuningPreferencesDataStore.setInstanceForTesting(store)

        val defaults = store.tuningConfigFlow.first()
        assertTrue(defaults.carDrivingReminderEnabled)
        assertTrue(defaults.carDrivingReminderAudioEnabled)

        store.updateCarDrivingReminderEnabled(false)
        store.updateCarDrivingReminderAudioEnabled(false)
        val updated = store.tuningConfigFlow.first()
        assertFalse(updated.carDrivingReminderEnabled)
        assertFalse(updated.carDrivingReminderAudioEnabled)

        store.resetToDefaults()
        val reset = store.tuningConfigFlow.first()
        assertTrue(reset.carDrivingReminderEnabled)
        assertTrue(reset.carDrivingReminderAudioEnabled)
    }

    @Test
    fun testSensorsGpsFilterSection_rendersCarDrivingReminderAndSubordinateAudioToggle_tstTrk100_4() {
        var reminderEnabled by mutableStateOf(true)
        var audioEnabled by mutableStateOf(true)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SensorsGpsFilterSection(
                        gpsAccuracy = TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M,
                        onGpsAccuracyChange = {},
                        altitudeWindowSec = TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC,
                        onAltitudeWindowChange = {},
                        slopeMinSpeed = TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS,
                        onSlopeMinSpeedChange = {},
                        carDrivingReminderEnabled = reminderEnabled,
                        onCarDrivingReminderChange = { reminderEnabled = it },
                        carDrivingReminderAudioEnabled = audioEnabled,
                        onCarDrivingReminderAudioChange = { audioEnabled = it }
                    )
                }
            }
        }

        val mainTitle = context.getString(R.string.tuning_car_driving_reminder_title)
        val audioTitle = context.getString(R.string.tuning_car_driving_reminder_audio_title)

        composeTestRule.onNodeWithText(mainTitle).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(audioTitle).performScrollTo().assertIsDisplayed()

        // Tapping the subordinate audio switch toggles audioEnabled -> false interactively
        val toggleables = composeTestRule.onAllNodes(isToggleable())
        val count = toggleables.fetchSemanticsNodes().size
        toggleables[count - 1].performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(audioEnabled)

        // Tapping the master Car-Driving Reminder switch toggles reminderEnabled -> false and hides subordinate toggle
        toggleables[count - 2].performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(reminderEnabled)
        composeTestRule.onNodeWithText(mainTitle).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(audioTitle).assertDoesNotExist()

        // Re-enabling shows the subordinate toggle again
        reminderEnabled = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(audioTitle).performScrollTo().assertIsDisplayed()
    }
}
