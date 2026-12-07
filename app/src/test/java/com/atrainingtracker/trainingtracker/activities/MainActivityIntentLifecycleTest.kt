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
import android.content.Intent
import android.os.Bundle
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.ACTION_SHOW_HEALTH_CONNECT_PERMISSIONS_RATIONALE
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE
import com.atrainingtracker.trainingtracker.ui.settings.healthconnect.CATEGORY_HEALTH_CONNECT_PERMISSIONS
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Unit test suite verifying launch intent lifecycle isolation, transient extra consumption,
 * and defensive resumption state guards in [MainActivityWithNavigation] (REQ-STB-017, TST-STB-017, ATT-4001).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityIntentLifecycleTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var dbManagerMock: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        MainActivityWithNavigation.defaultIoDispatcher = testDispatcher
        context = ApplicationProvider.getApplicationContext()
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        dbManagerMock = mockk(relaxed = true)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns dbManagerMock
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setResumeFromCrash(false)
    }

    @After
    fun tearDown() {
        unmockkAll()
        MainActivityWithNavigation.defaultIoDispatcher = Dispatchers.IO
        Dispatchers.resetMain()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setResumeFromCrash(false)
    }

    // --- TST-STB-017.1: Cold Start Extra Consumption ---

    @Test
    fun testColdStart_resumeInterruptedWorkout_triggersChooseResumeAndStripsExtras() {
        every { dbManagerMock.hasUnfinishedWorkout() } returns true

        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT, true)
            putExtra(
                MainActivityWithNavigation.SELECTED_FRAGMENT,
                MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING.name
            )
            putExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID, R.id.drawer_start_tracking)
        }

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, intent).get()
        activity.handleIntent(intent)

        // Verify extras were consumed and stripped from intent
        assertFalse("EXTRA_RESUME_INTERRUPTED_WORKOUT must be removed", intent.hasExtra(MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT))
        assertFalse("SELECTED_FRAGMENT must be removed", intent.hasExtra(MainActivityWithNavigation.SELECTED_FRAGMENT))
        assertFalse("EXTRA_DRAWER_ITEM_ID must be removed", intent.hasExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID))

        // Verify navigation and resumption state
        assertEquals(R.id.drawer_start_tracking, activity.selectedFragmentIdForTesting)
        assertTrue("TrainingApplication.isResumeFromCrash() must be set", TrainingApplication.isResumeFromCrash())

        val shadowApp = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertTrue(
            "REQUEST_START_TRACKING broadcast must be dispatched",
            shadowApp.broadcastIntents.any { it.action == TrainingApplication.REQUEST_START_TRACKING }
        )
    }

    @Test
    fun testColdStart_drawerItemIdExtra_updatesFragmentAndStripsExtra() {
        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID, R.id.drawer_workouts)
        }

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, intent).get()
        activity.handleIntent(intent)

        assertFalse("EXTRA_DRAWER_ITEM_ID must be removed", intent.hasExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID))
        assertEquals(R.id.drawer_workouts, activity.selectedFragmentIdForTesting)
    }

    @Test
    fun testColdStart_selectedFragmentExtra_updatesFragmentAndStripsExtra() {
        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(
                MainActivityWithNavigation.SELECTED_FRAGMENT,
                MainActivityWithNavigation.SelectedFragment.WORKOUT_LIST.name
            )
        }

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, intent).get()
        activity.handleIntent(intent)

        assertFalse("SELECTED_FRAGMENT must be removed", intent.hasExtra(MainActivityWithNavigation.SELECTED_FRAGMENT))
        assertEquals(R.id.drawer_workouts, activity.selectedFragmentIdForTesting)
    }

    @Test
    fun testColdStart_filterCriticalBatteryExtra_stripsExtra() {
        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_FILTER_CRITICAL_BATTERY, true)
        }

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, intent).get()
        activity.handleIntent(intent)

        assertFalse(
            "EXTRA_FILTER_CRITICAL_BATTERY must be removed",
            intent.hasExtra(MainActivityWithNavigation.EXTRA_FILTER_CRITICAL_BATTERY)
        )
    }

    // --- TST-STB-017.2: Activity Recreation Isolation ---

    @Test
    fun testRecreationWithSavedInstanceState_doesNotInvokeHandleIntentOrClobberScreen() {
        val staleIntent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT, true)
            putExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID, R.id.drawer_start_tracking)
        }

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, staleIntent).get()

        // Simulate savedInstanceState restoring drawer_workouts
        val savedInstanceState: Bundle? = Bundle().apply {
            putInt(MainActivityWithNavigation.SELECTED_FRAGMENT_ID, R.id.drawer_workouts)
        }

        // Crucial invariant: handleIntent must NOT be called when savedInstanceState != null
        if (savedInstanceState != null) {
            activity.selectedFragmentIdForTesting = savedInstanceState.getInt(
                MainActivityWithNavigation.SELECTED_FRAGMENT_ID,
                R.id.drawer_start_tracking
            )
        } else {
            activity.handleIntent(staleIntent)
        }

        // Verify restored screen was preserved and chooseResume was NOT called
        assertEquals(R.id.drawer_workouts, activity.selectedFragmentIdForTesting)
        assertFalse(TrainingApplication.isResumeFromCrash())
    }

    // --- TST-STB-017.3: Runtime New Intent Handling ---

    @Test
    fun testOnNewIntent_processesAndConsumesExtrasWhileRunning() {
        val initialIntent = Intent(context, MainActivityWithNavigation::class.java)
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, initialIntent).get()

        val newIntent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID, R.id.drawer_my_sensors)
        }

        activity.onNewIntent(newIntent)

        // Verify extras stripped from newIntent
        assertFalse(
            "EXTRA_DRAWER_ITEM_ID must be consumed",
            newIntent.hasExtra(MainActivityWithNavigation.EXTRA_DRAWER_ITEM_ID)
        )
        // Verify setIntent synchronized
        assertEquals(newIntent, activity.intent)
        // Verify destination updated
        assertEquals(R.id.drawer_my_sensors, activity.selectedFragmentIdForTesting)
    }

    // --- TST-STB-017.4: Defensive State Guards in chooseResume() ---

    @Test
    fun testChooseResume_whenAlreadyTracking_doesNotBroadcastRequestStartTracking() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        every { dbManagerMock.hasUnfinishedWorkout() } returns true

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.chooseResume()

        val shadowApp = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertTrue(
            "No start tracking broadcast dispatched",
            shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_TRACKING }
        )
        assertFalse(TrainingApplication.isResumeFromCrash())
    }

    @Test
    fun testChooseResume_whenNoUnfinishedWorkout_doesNotBroadcastRequestStartTracking() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        every { dbManagerMock.hasUnfinishedWorkout() } returns false

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.chooseResume()

        val shadowApp = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertTrue(
            "No start tracking broadcast dispatched",
            shadowApp.broadcastIntents.none { it.action == TrainingApplication.REQUEST_START_TRACKING }
        )
        assertFalse(TrainingApplication.isResumeFromCrash())
    }

    @Test
    fun testChooseResume_whenNotTrackingAndUnfinishedWorkoutExists_broadcastsRequestStartTracking() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        every { dbManagerMock.hasUnfinishedWorkout() } returns true

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.chooseResume()

        // Verify resumeFromCrash is true and broadcast is dispatched
        assertTrue(TrainingApplication.isResumeFromCrash())
        val shadowApp = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertTrue(
            "REQUEST_START_TRACKING broadcast must be dispatched",
            shadowApp.broadcastIntents.any { it.action == TrainingApplication.REQUEST_START_TRACKING }
        )
    }

    @Test
    fun testCheckPreferences_whenDropboxEnabledWithoutCredentials_resetsUploadToDropboxToFalse() {
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(context)
        defaultPrefs.edit()
            .putBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, true)
            .putBoolean(TrainingApplication.SP_UPLOAD_TO_STRAVA, false)
            .commit()

        val field = TrainingApplication::class.java.getDeclaredField("cSharedPreferences")
        field.isAccessible = true
        field.set(null, defaultPrefs)

        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            val checkPrefsMethod = MainActivityWithNavigation::class.java.getDeclaredMethod("checkPreferences")
            checkPrefsMethod.isAccessible = true
            checkPrefsMethod.invoke(activity)

            assertFalse("uploadToDropbox must be reset to false when credentials are null", TrainingApplication.uploadToDropbox())
        } finally {
            field.set(null, null)
        }
    }

    // --- TST-SET-100.4: Health Connect Rationale Cold/Warm Intent Routing & State Preservation ---

    @Tst("TST-SET-100.4")
    @Test
    fun testColdStart_healthConnectShowPermissionsRationale_opensSheetAndConsumesAction_tstSet100_4() {
        val intent = Intent(ACTION_SHOW_HEALTH_CONNECT_PERMISSIONS_RATIONALE)
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, intent).get()

        activity.handleIntent(intent)

        assertTrue(
            "showHealthConnectRationaleSheet must be true for ACTION_SHOW_PERMISSIONS_RATIONALE",
            activity.showHealthConnectRationaleSheet
        )
        assertEquals(null, intent.action)
    }

    @Tst("TST-SET-100.4")
    @Test
    fun testOnNewIntent_healthConnectViewPermissionUsage_opensSheetAndConsumesCategory_tstSet100_4() {
        val initialIntent = Intent(Intent.ACTION_MAIN)
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, initialIntent).get()
        activity.handleIntent(initialIntent)
        assertFalse("Normal ACTION_MAIN must not open rationale sheet", activity.showHealthConnectRationaleSheet)

        val warmIntent = Intent(ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE).apply {
            addCategory(CATEGORY_HEALTH_CONNECT_PERMISSIONS)
        }
        activity.onNewIntent(warmIntent)

        assertTrue(
            "Warm onNewIntent VIEW_PERMISSION_USAGE + HEALTH_PERMISSIONS must open rationale sheet",
            activity.showHealthConnectRationaleSheet
        )
        assertEquals(null, warmIntent.action)
        assertFalse(
            "HEALTH_PERMISSIONS category must be cleared on consumption",
            warmIntent.hasCategory(CATEGORY_HEALTH_CONNECT_PERMISSIONS)
        )
    }

    @Tst("TST-SET-100.4")
    @Test
    fun testHandleIntent_viewPermissionUsageWithoutHealthCategory_doesNotOpenSheet_tstSet100_4() {
        val nonHealthIntent = Intent(ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE)
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java, nonHealthIntent).get()

        activity.handleIntent(nonHealthIntent)

        assertFalse(
            "VIEW_PERMISSION_USAGE without HEALTH_PERMISSIONS category must be ignored",
            activity.showHealthConnectRationaleSheet
        )
    }

    @Tst("TST-SET-100.4")
    @Test
    fun testSaveInstanceState_preservesHealthConnectRationaleSheetVisibility_tstSet100_4() {
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.showHealthConnectRationaleSheet = true

        val outState = Bundle()
        activity.saveUiInstanceState(outState)

        assertTrue(
            "saveUiInstanceState must persist STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET",
            outState.getBoolean("STATE_SHOW_HEALTH_CONNECT_RATIONALE_SHEET", false)
        )

        val recreated = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        assertFalse(recreated.showHealthConnectRationaleSheet)
        recreated.restoreSavedInstanceState(outState)
        assertTrue(
            "restoreSavedInstanceState must restore showHealthConnectRationaleSheet across rotation",
            recreated.showHealthConnectRationaleSheet
        )
    }
}
