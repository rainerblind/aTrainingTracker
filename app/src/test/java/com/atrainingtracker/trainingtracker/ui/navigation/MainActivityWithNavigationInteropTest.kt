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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.preference.PreferenceFragmentCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Modifier

/**
 * Unit test for [MainActivityWithNavigation] Kotlin migration, Java interoperability contracts,
 * and destination-aware post-stop navigation deduplication (`TST-NAV-008`, `TST-TRK-109.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityWithNavigationInteropTest {

    @Test
    fun testCompanionObjectConstantsJavaInterop() {
        // Direct field access verifying @JvmField accessibility from Java-like callers
        assertEquals("SELECTED_FRAGMENT_ID", MainActivityWithNavigation.SELECTED_FRAGMENT_ID)
        assertEquals("SELECTED_FRAGMENT", MainActivityWithNavigation.SELECTED_FRAGMENT)
        assertEquals(
            "com.atrainingtracker.EXTRA_RESUME_INTERRUPTED_WORKOUT",
            MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT
        )

        // Reflection check to verify fields are public static on the class bytecode
        val selectedFragmentIdField = MainActivityWithNavigation::class.java.getField("SELECTED_FRAGMENT_ID")
        assertTrue(Modifier.isPublic(selectedFragmentIdField.modifiers))
        assertTrue(Modifier.isStatic(selectedFragmentIdField.modifiers))

        val selectedFragmentField = MainActivityWithNavigation::class.java.getField("SELECTED_FRAGMENT")
        assertTrue(Modifier.isPublic(selectedFragmentField.modifiers))
        assertTrue(Modifier.isStatic(selectedFragmentField.modifiers))

        val extraResumeField = MainActivityWithNavigation::class.java.getField("EXTRA_RESUME_INTERRUPTED_WORKOUT")
        assertTrue(Modifier.isPublic(extraResumeField.modifiers))
        assertTrue(Modifier.isStatic(extraResumeField.modifiers))
    }

    @Test
    fun testSelectedFragmentEnumIntegrity() {
        // Verify enum values used by TrackerService, ExportNotificationManager, and SensorBatteryNotificationManager
        val enumValues = MainActivityWithNavigation.SelectedFragment.values()
        assertEquals(3, enumValues.size)

        assertEquals(
            "START_OR_TRACKING",
            MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING.name
        )
        assertEquals(
            "WORKOUT_LIST",
            MainActivityWithNavigation.SelectedFragment.WORKOUT_LIST.name
        )
        assertEquals(
            "SENSORS",
            MainActivityWithNavigation.SelectedFragment.SENSORS.name
        )

        // Verify valueOf lookup
        assertEquals(
            MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING,
            MainActivityWithNavigation.SelectedFragment.valueOf("START_OR_TRACKING")
        )
        assertEquals(
            MainActivityWithNavigation.SelectedFragment.WORKOUT_LIST,
            MainActivityWithNavigation.SelectedFragment.valueOf("WORKOUT_LIST")
        )
        assertEquals(
            MainActivityWithNavigation.SelectedFragment.SENSORS,
            MainActivityWithNavigation.SelectedFragment.valueOf("SENSORS")
        )
    }

    @Test
    fun testClassHierarchyAndInterfaceCompliance() {
        val clazz = MainActivityWithNavigation::class.java

        assertTrue(
            "MainActivityWithNavigation must extend AppCompatActivity",
            AppCompatActivity::class.java.isAssignableFrom(clazz)
        )

        assertTrue(
            "MainActivityWithNavigation must implement GetBanalServiceInterface",
            BANALService.GetBanalServiceInterface::class.java.isAssignableFrom(clazz)
        )

        assertFalse(
            "Dead legacy OnPreferenceStartScreenCallback must be eliminated (REQ-ARC-012.1 / ATT-10221)",
            PreferenceFragmentCompat.OnPreferenceStartScreenCallback::class.java.isAssignableFrom(clazz)
        )

        // REQ-UI-2801.2 / ATT-8129 + REQ-ARC-012.1 / ATT-10221: dead legacy bridge & fields must be eliminated
        try {
            Class.forName("com.atrainingtracker.trainingtracker.interfaces.StartOrResumeInterface")
            fail("Legacy StartOrResumeInterface must be eliminated from classpath")
        } catch (_: ClassNotFoundException) {
            // Expected
        }
        val declaredFieldNames = clazz.declaredFields.map { it.name }.toSet()
        assertFalse("Dead mFragment field must be eliminated", "mFragment" in declaredFieldNames)
        assertFalse("Dead mDrawerLayout field must be eliminated", "mDrawerLayout" in declaredFieldNames)
        assertFalse(
            "Dead mTrainingApplication field must be eliminated (REQ-ARC-012.1 / ATT-10221)",
            "mTrainingApplication" in declaredFieldNames
        )
        assertNotNull("showStartOrResumeDialog must remain exposed", clazz.getMethod("showStartOrResumeDialog"))
        assertNotNull("chooseStart must remain exposed", clazz.getMethod("chooseStart"))
        assertNotNull("chooseResume must remain exposed", clazz.getMethod("chooseResume"))
    }

    @Test
    fun testPublicMethodsPresence() {
        val clazz = MainActivityWithNavigation::class.java

        // navigateToDrawerItem must exist
        val navigateMethod = clazz.getMethod("navigateToDrawerItem", Int::class.javaPrimitiveType)
        assertNotNull("navigateToDrawerItem method must be present", navigateMethod)
        assertTrue(Modifier.isPublic(navigateMethod.modifiers))
    }

    @Test
    fun testHardwareKeyInterceptor_presenceAndDispatchKeyEvent() {
        val clazz = MainActivityWithNavigation::class.java

        // hardwareKeyInterceptor getter/setter must exist (REQ-TRK-054.2, TST-TRK-054.3)
        val interceptorGetter = clazz.methods.find { it.name == "getHardwareKeyInterceptor" }
        assertNotNull("getHardwareKeyInterceptor getter must exist", interceptorGetter)

        // dispatchKeyEvent method must be overridden
        val dispatchMethod = clazz.getMethod("dispatchKeyEvent", android.view.KeyEvent::class.java)
        assertNotNull("dispatchKeyEvent method must be present", dispatchMethod)
        assertEquals(Boolean::class.javaPrimitiveType, dispatchMethod.returnType)
    }

    @Test
    fun testPushedWorkoutsNavigationMethodsPresence() {
        // REQ-UI-517.2, TST-UI-517.2 (ATT-7313)
        val clazz = MainActivityWithNavigation::class.java

        val startFromPeriodMethod = clazz.methods.find { it.name == "startWorkoutSummaryListFromPeriod" }
        assertNotNull("startWorkoutSummaryListFromPeriod method must exist", startFromPeriodMethod)
        assertTrue(Modifier.isPublic(startFromPeriodMethod!!.modifiers))

        val navigateFilteredMethod = clazz.methods.find { it.name == "navigateToFilteredWorkouts" }
        assertNotNull("navigateToFilteredWorkouts method must exist", navigateFilteredMethod)
        assertTrue(Modifier.isPublic(navigateFilteredMethod!!.modifiers))
    }

    @Test
    fun testIsNavGraphReadyMethodPresence() {
        // REQ-UI-162, TST-UI-114.8 (ATT-7526)
        val clazz = MainActivityWithNavigation::class.java
        val isNavGraphReadyMethod = clazz.declaredMethods.find { it.name == "isNavGraphReady" }
        assertNotNull("isNavGraphReady method must exist", isNavGraphReadyMethod)
        assertEquals(Boolean::class.javaPrimitiveType, isNavGraphReadyMethod!!.returnType)
    }

    @Test
    @Tst("TST-TRK-109.4")
    fun testTrackingFinished_dispatchesNavigateToWorkoutsStrictlyOnce_tstTrk109_4() {
        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            var currentRoute = NavRoutes.START_TRACKING
            var currentPushed = false
            var navigateCount = 0

            val mockGraph = mockk<NavGraph>(relaxed = true)
            val mockDestination = mockk<NavDestination>(relaxed = true)
            every { mockDestination.route } answers { currentRoute }
            val mockEntry = mockk<NavBackStackEntry>(relaxed = true)
            every { mockEntry.arguments } answers {
                Bundle().apply { putBoolean(NavRoutes.ARG_PUSHED, currentPushed) }
            }
            val mockNav = mockk<NavHostController>(relaxed = true)
            every { mockNav.graph } returns mockGraph
            every { mockNav.currentDestination } returns mockDestination
            every { mockNav.currentBackStackEntry } returns mockEntry
            every { mockNav.navigate(any<String>(), any<NavOptionsBuilder.() -> Unit>()) } answers {
                navigateCount++
                currentRoute = NavRoutes.WORKOUTS_PATTERN
                currentPushed = false
            }

            activity.navController = mockNav
            val navigateIfNeeded = MainActivityWithNavigation::class.java
                .getDeclaredMethod("navigateToWorkoutsIfNeeded")
                .apply { isAccessible = true }
            val callNavigateIfNeeded: () -> Boolean = { navigateIfNeeded.invoke(activity) as Boolean }

            // Order 1: mTrackingStoppedReceiver first, then navigateToEditLiveData
            activity.mTrackingStoppedReceiver.onReceive(
                activity,
                Intent(TrackerService.TRACKING_FINISHED_INTENT).putExtra(TrackerService.WORKOUT_ID, 42L)
            )
            assertFalse("Second dispatch once at root workouts must be skipped", callNavigateIfNeeded())
            assertEquals("navigateToDrawerItem(drawer_workouts) must dispatch strictly once", 1, navigateCount)

            // Pushed workouts route (ARG_PUSHED = true) MUST NOT be treated as root workouts
            currentRoute = NavRoutes.WORKOUTS_PATTERN
            currentPushed = true
            assertTrue("Pushed workouts route must navigate to root workouts", callNavigateIfNeeded())
            assertEquals(2, navigateCount)
            assertFalse("Subsequent callback after landing on root workouts must deduplicate", callNavigateIfNeeded())
            assertEquals(2, navigateCount)

            // Order 2: navigateToEditLiveData first, then mTrackingStoppedReceiver
            currentRoute = NavRoutes.START_TRACKING
            currentPushed = false
            assertTrue(callNavigateIfNeeded())
            activity.mTrackingStoppedReceiver.onReceive(
                activity,
                Intent(TrackerService.TRACKING_FINISHED_INTENT).putExtra(TrackerService.WORKOUT_ID, 43L)
            )
            assertEquals("Reverse callback order must still dispatch strictly once", 3, navigateCount)

            // checkUnfinishedWorkout() MUST be suppressed while TrainingApplication.isStoppingWorkout() == true
            mockkObject(WorkoutRepository.Companion)
            val mockRepo = mockk<WorkoutRepository>(relaxed = true)
            every { WorkoutRepository.getInstance(any()) } returns mockRepo
            TrainingApplication.markStoppingWorkoutRequested()
            activity.checkUnfinishedWorkout()
            verify(exactly = 0) { mockRepo.hasUnfinishedWorkout() }
        } finally {
            TrainingApplication.clearStoppingWorkoutState()
            WorkoutNavigationEvents.reset()
            unmockkAll()
        }
    }

    @Test
    @Tst("TST-TRK-109.3")
    fun testSyncDrawerTrackingTitle_restoresStartInReadyModeWhenStoppingClears_tstTrk109_3() {
        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            val drawerField = MainActivityWithNavigation::class.java.getDeclaredField("mDrawerController")
                .apply { isAccessible = true }
            val drawer = drawerField.get(activity) as NavigationDrawerController
            val syncTitle = MainActivityWithNavigation::class.java
                .getDeclaredMethod("syncDrawerTrackingTitle", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }

            mockkStatic(TrainingApplication::class)
            every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
            every { TrainingApplication.isPaused() } returns true // READY returns true in legacy isPaused()

            syncTitle.invoke(activity, true)
            assertEquals(R.string.saving_workout_tab, drawer.startTrackingTitleRes)

            syncTitle.invoke(activity, false)
            assertEquals(
                "Clearing stopping in READY must restore R.string.Start, never R.string.Pause",
                R.string.Start,
                drawer.startTrackingTitleRes
            )

            every { TrainingApplication.getTrackingMode() } returns TrackingMode.PAUSED
            syncTitle.invoke(activity, true)
            syncTitle.invoke(activity, false)
            assertEquals(R.string.Pause, drawer.startTrackingTitleRes)

            every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
            syncTitle.invoke(activity, true)
            syncTitle.invoke(activity, false)
            assertEquals(R.string.Tracking, drawer.startTrackingTitleRes)
        } finally {
            unmockkAll()
        }
    }

    @Test
    @Tst("TST-TST-005.3")
    fun testNavigateToDrawerItem_disablesRestoreStateOnlyForStartTracking_att10997() {
        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            val mockStartDest = mockk<NavDestination>(relaxed = true)
            every { mockStartDest.id } returns 42
            val mockGraph = mockk<NavGraph>(relaxed = true)
            every { mockGraph.startDestinationId } returns 42
            every { mockGraph.findNode(42) } returns mockStartDest

            val capturedRestoreState = mutableListOf<Pair<String, Boolean>>()
            val mockNav = mockk<NavHostController>(relaxed = true)
            every { mockNav.graph } returns mockGraph
            every { mockNav.navigate(any<String>(), any<NavOptionsBuilder.() -> Unit>()) } answers {
                val route = firstArg<String>()
                val builderFn = secondArg<NavOptionsBuilder.() -> Unit>()
                val options = NavOptionsBuilder().apply(builderFn)
                capturedRestoreState.add(route to options.restoreState)
            }
            activity.navController = mockNav

            assertTrue(activity.navigateToDrawerItem(R.id.drawer_start_tracking))
            assertTrue(activity.navigateToDrawerItem(R.id.drawer_workouts))
            assertTrue(activity.navigateToDrawerItem(R.id.drawer_advanced_tuning))

            assertEquals(
                listOf(
                    NavRoutes.START_TRACKING to false,
                    NavRoutes.WORKOUTS to true,
                    NavRoutes.ADVANCED_SETTINGS to true
                ),
                capturedRestoreState
            )
        } finally {
            unmockkAll()
        }
    }
}
