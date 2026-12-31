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

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.google.android.gms.common.GooglePlayServicesUtil
import com.google.android.gms.maps.MapsInitializer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * Unit and contract tests for [MainActivityWithNavigation] lifecycle safety, coroutine scoping,
 * in-ride battery alert deduplication retention, off-main-thread database execution,
 * and dialog leak defense (REQ-STB-019, TST-STB-019, ATT-4020).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityLifecycleTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var workoutRepoMock: WorkoutRepository
    private lateinit var clusterRepoMock: WorkoutClusterRepository
    private lateinit var deviceDataRepoMock: DeviceDataRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        MainActivityWithNavigation.defaultIoDispatcher = testDispatcher
        context = ApplicationProvider.getApplicationContext()
        workoutRepoMock = mockk(relaxed = true)
        WorkoutRepository.resetForTesting(workoutRepoMock)
        clusterRepoMock = mockk(relaxed = true)
        WorkoutClusterRepository.resetForTesting(clusterRepoMock)
        deviceDataRepoMock = mockk(relaxed = true)
        DeviceDataRepository.resetForTesting(deviceDataRepoMock)

        mockkStatic(MapsInitializer::class)
        every { MapsInitializer.initialize(any(), any(), any()) } returns 0
        every { MapsInitializer.initialize(any()) } returns 0

        mockkStatic(GooglePlayServicesUtil::class)
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns 0
        every { GooglePlayServicesUtil.getErrorDialog(any(), any(), any()) } returns null

        try {
            val rmiClass = Class.forName("androidx.appcompat.widget.ResourceManagerInternal")
            val getMethod = rmiClass.getDeclaredMethod("get")
            getMethod.isAccessible = true
            val rmiInstance = getMethod.invoke(null)
            val field = rmiClass.getDeclaredField("mHasCheckedVectorDrawableSetup")
            field.isAccessible = true
            field.setBoolean(rmiInstance, true)
        } catch (ignored: Exception) {}

        MainActivityWithNavigation.sInRideAlertedSensorIds.clear()
        MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.clear()
        MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.set(false)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setResumeFromCrash(false)
    }

    @After
    fun tearDown() {
        DeviceDataRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        TrackingViewsRepository.resetForTesting(null)
        unmockkAll()
        MainActivityWithNavigation.sInRideAlertedSensorIds.clear()
        MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.clear()
        MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.set(false)
        MainActivityWithNavigation.defaultIoDispatcher = Dispatchers.IO
        Dispatchers.resetMain()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setResumeFromCrash(false)
    }

    private fun createActivity(): ActivityController<MainActivityWithNavigation> {
        return Robolectric.buildActivity(MainActivityWithNavigation::class.java).create()
    }

    // --- TST-STB-019.1: Unconditional Service Unbinding & Runnable Cleanup ---

    @Test
    fun testOnDestroy_unconditionallyUnbindsAndRemovesRunnable() {
        val controller = createActivity()
        val activity = controller.get()

        // Schedule disconnect runnable on handler
        activity.mHandler.post(activity.mDisconnectFromBANALServiceRunnable)
        assertTrue(
            "Disconnect runnable must be pending in handler",
            activity.mHandler.hasCallbacks(activity.mDisconnectFromBANALServiceRunnable)
        )

        // Invoke destroy via controller (calls onDestroy exactly once)
        controller.destroy()

        // Verify runnable was removed and service disconnected
        assertFalse(
            "Disconnect runnable must be cancelled in onDestroy",
            activity.mHandler.hasCallbacks(activity.mDisconnectFromBANALServiceRunnable)
        )
        assertNull("BANALServiceComm must be null after disconnect", activity.getBanalServiceComm())
    }

    @Test
    fun testOnDestroy_whenChangingConfigurations_unconditionallyUnbindsAndRemovesRunnable() {
        val controller = createActivity()
        val activity = controller.get()

        val field = Activity::class.java.getDeclaredField("mChangingConfigurations")
        field.isAccessible = true
        field.setBoolean(activity, true)

        activity.mHandler.post(activity.mDisconnectFromBANALServiceRunnable)
        assertTrue(
            "Disconnect runnable must be pending in handler",
            activity.mHandler.hasCallbacks(activity.mDisconnectFromBANALServiceRunnable)
        )

        controller.destroy()

        assertFalse(
            "Disconnect runnable must be cancelled in onDestroy during configuration change",
            activity.mHandler.hasCallbacks(activity.mDisconnectFromBANALServiceRunnable)
        )
        assertNull("BANALServiceComm must be null after disconnect", activity.getBanalServiceComm())
    }

    // --- TST-STB-019.2: Coroutine Scoping & Job Cancellation ---

    @Test
    fun testLifecycleScopeCoroutines_automaticallyCancelledOnDestroy() {
        val controller = createActivity()
        val activity = controller.get()

        val job = activity.lifecycleScope.coroutineContext.job
        assertTrue("lifecycleScope job must be active while activity is running", job.isActive)

        controller.destroy()
        assertTrue("lifecycleScope job must be cancelled upon onDestroy", job.isCancelled)
    }

    // --- TST-STB-019.3: In-Ride Battery State Retention & Screen-Off Collection ---

    @Test
    fun testInRideBatteryAlertDeduplication_survivesActivityRecreation() {
        val controller1 = createActivity()
        val activity1 = controller1.get()

        activity1.mInRideAlertedSensorIds.add(101L)
        activity1.mInRideCriticalAlertedSensorIds.add(202L)

        controller1.destroy()

        // Recreate activity (simulating rotation rebuild)
        val controller2 = createActivity()
        val activity2 = controller2.get()

        assertTrue(
            "Warning alert deduplication state must survive recreation",
            activity2.mInRideAlertedSensorIds.contains(101L)
        )
        assertTrue(
            "Critical alert deduplication state must survive recreation",
            activity2.mInRideCriticalAlertedSensorIds.contains(202L)
        )

        controller2.destroy()
    }

    @Test
    fun testOnPause_whenTracking_maintainsInRideBatteryMonitoring() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val controller = createActivity()
        val activity = controller.get()

        activity.startInRideBatteryMonitoring()
        assertTrue(
            "In-ride monitoring job must be active",
            activity.mInRideBatteryMonitoringJob?.isActive == true
        )

        controller.pause()
        assertTrue(
            "In-ride monitoring must remain active during onPause while tracking",
            activity.mInRideBatteryMonitoringJob?.isActive == true
        )

        controller.destroy()
    }

    @Test
    fun testOnPause_whenNotTracking_stopsInRideBatteryMonitoring() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        val controller = createActivity()
        val activity = controller.get()

        activity.startInRideBatteryMonitoring()
        assertTrue(
            "In-ride monitoring job must be active",
            activity.mInRideBatteryMonitoringJob?.isActive == true
        )

        controller.pause()
        assertNull(
            "In-ride monitoring job must be stopped during onPause when not tracking",
            activity.mInRideBatteryMonitoringJob
        )

        controller.destroy()
    }

    // --- TST-STB-019.4: Off-Main-Thread SQLite Database Execution ---

    @Test
    fun testCheckUnfinishedWorkout_dispatchesToIoDispatcher() {
        every { workoutRepoMock.hasUnfinishedWorkout() } returns true

        val controller = createActivity()
        val activity = controller.get()
        activity.checkUnfinishedWorkout()

        verify(atLeast = 1) { workoutRepoMock.hasUnfinishedWorkout() }
        controller.destroy()
    }

    @Test
    fun testChooseStart_dispatchesDiscardToIoDispatcher() {
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.chooseStart()

        verify { workoutRepoMock.discardOrFinishUnfinishedWorkout() }
        assertFalse(TrainingApplication.isResumeFromCrash())
    }

    @Test
    fun testChooseResume_dispatchesCheckToIoDispatcher() {
        every { workoutRepoMock.hasUnfinishedWorkout() } returns true
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.chooseResume()

        verify { workoutRepoMock.hasUnfinishedWorkout() }
        assertTrue(TrainingApplication.isResumeFromCrash())
    }

    @Test
    fun testCheckGpsEnabledIfPermitted_runsOnIoDispatcher() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.trackLocation() } returns false

        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
        activity.checkGpsEnabledIfPermitted()

        verify { TrainingApplication.trackLocation() }
    }

    @Test
    fun testOnServiceConnected_dispatchesFiltersQueryToIoDispatcher() {
        val trackingViewsRepoMock = mockk<TrackingViewsRepository>(relaxed = true)
        TrackingViewsRepository.resetForTesting(trackingViewsRepoMock)
        every { trackingViewsRepoMock.getAllFilterData() } returns emptyList()

        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            val mockServiceComm = mockk<BANALService.BANALServiceComm>(relaxed = true)
            activity.mIsBanalServiceBoundByActivity = true

            activity.mBanalConnection.onServiceConnected(null, mockServiceComm)

            verify { trackingViewsRepoMock.getAllFilterData() }
        } finally {
            TrackingViewsRepository.resetForTesting(null)
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.3")
    fun testOnServiceConnected_whenNotBoundByActivity_immediatelyUnbindsAndSkipsFilters() {
        val trackingViewsRepoMock = mockk<TrackingViewsRepository>(relaxed = true)
        TrackingViewsRepository.resetForTesting(trackingViewsRepoMock)
        try {
            val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()
            val mockServiceComm = mockk<BANALService.BANALServiceComm>(relaxed = true)
            activity.mIsBanalServiceBoundByActivity = false

            activity.mBanalConnection.onServiceConnected(null, mockServiceComm)

            assertNull("Late onServiceConnected must not retain binder when unbound", activity.getBanalServiceComm())
            verify(exactly = 0) { trackingViewsRepoMock.getAllFilterData() }
        } finally {
            TrackingViewsRepository.resetForTesting(null)
        }
    }

    // --- TST-STB-019.5: Dialog Window Leak Prevention ---

    @Test
    fun testPlayServicesDialog_dismissedInOnDestroy() {
        val controller = createActivity()
        val activity = controller.get()

        val mockDialog = mockk<Dialog>(relaxed = true)
        every { mockDialog.isShowing } returns true
        activity.mPlayServicesErrorDialog = mockDialog

        controller.destroy()

        verify { mockDialog.dismiss() }
        assertNull(
            "mPlayServicesErrorDialog must be cleared after onDestroy",
            activity.mPlayServicesErrorDialog
        )
    }

    // --- TST-UI-114.8: Navigation Graph Readiness & Early Queuing (ATT-7526) ---

    @Test
    fun testIsNavGraphReady_returnsFalseForNullOrThrowingController() {
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()

        // Null controller -> false
        assertFalse(activity.isNavGraphReady(null))

        // Controller whose getGraph throws IllegalStateException -> false
        val throwingController = mockk<androidx.navigation.NavHostController>()
        every { throwingController.graph } throws IllegalStateException(
            "You must call setGraph() before calling getGraph()"
        )
        assertFalse(activity.isNavGraphReady(throwingController))

        // Controller with valid graph -> true
        val readyController = mockk<androidx.navigation.NavHostController>()
        val mockGraph = mockk<androidx.navigation.NavGraph>()
        every { readyController.graph } returns mockGraph
        assertTrue(activity.isNavGraphReady(readyController))
    }

    @Test
    fun testNavigateToDrawerItem_whenNavGraphNotReady_queuesPendingItemSafely() {
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()

        // When navController is null, queue pending item
        activity.navController = null
        val handled = activity.navigateToDrawerItem(com.atrainingtracker.R.id.drawer_workouts)
        assertTrue(handled)

        val pendingField = MainActivityWithNavigation::class.java.getDeclaredField("mPendingDrawerItemId")
        pendingField.isAccessible = true
        org.junit.Assert.assertEquals(com.atrainingtracker.R.id.drawer_workouts, pendingField.get(activity))

        // When navController is non-null but graph throws, keep pending item without IllegalStateException
        val throwingController = mockk<androidx.navigation.NavHostController>()
        every { throwingController.graph } throws IllegalStateException(
            "You must call setGraph() before calling getGraph()"
        )
        activity.navController = throwingController

        val handled2 = activity.navigateToDrawerItem(com.atrainingtracker.R.id.drawer_routes)
        assertTrue(handled2)
        org.junit.Assert.assertEquals(com.atrainingtracker.R.id.drawer_routes, pendingField.get(activity))
    }

    @Test
    fun testOnNavControllerReady_withPendingItemAndReadyGraph_dispatchesAndClearsPending() {
        val activity = Robolectric.buildActivity(MainActivityWithNavigation::class.java).get()

        val pendingField = MainActivityWithNavigation::class.java.getDeclaredField("mPendingDrawerItemId")
        pendingField.isAccessible = true
        pendingField.set(activity, com.atrainingtracker.R.id.drawer_workouts)

        val readyController = mockk<androidx.navigation.NavHostController>(relaxed = true)
        val navigatorProvider = androidx.navigation.NavigatorProvider()
        val graphNavigator = androidx.navigation.NavGraphNavigator(navigatorProvider)
        val realGraph = androidx.navigation.NavGraph(graphNavigator)
        val destination = androidx.navigation.NavDestination("test").apply { id = 123 }
        realGraph.addDestination(destination)
        realGraph.setStartDestination(123)
        every { readyController.graph } returns realGraph

        activity.onNavControllerReady(readyController)

        // Pending ID must be cleared
        assertNull(pendingField.get(activity))
        // Controller navigate must have been invoked for workouts
        verify {
            readyController.navigate(
                eq(com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes.WORKOUTS),
                any<androidx.navigation.NavOptionsBuilder.() -> Unit>()
            )
        }
    }

    @Test
    fun testOnCreate_triggersHistoricalPowerPeakBackfillOffMainThread_TST_DAT_052_4() {
        val controller = createActivity()
        verify(atLeast = 1) { workoutRepoMock.triggerHistoricalPowerPeakBackfillIfPending() }
        controller.destroy()
    }

    // --- TST-STB-033.3: Isolated Async Startup GMS Check ---

    @Test
    fun testOnCreate_offloadsGmsCheckToIsolatedIoDispatcherAndSkipsDialogOnSuccess_TST_STB_033_3() {
        val controlledIo = kotlinx.coroutines.test.StandardTestDispatcher()
        MainActivityWithNavigation.defaultIoDispatcher = controlledIo
        every { workoutRepoMock.triggerHistoricalPowerPeakBackfillIfPending() } throws RuntimeException("DB busy")
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns
            com.google.android.gms.common.ConnectionResult.SUCCESS

        val controller = createActivity()
        // Zero synchronous main-thread GMS calls during onCreate()
        verify(exactly = 0) { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) }

        // Advancing IO dispatcher executes isolated GMS check even if repository backfill coroutine failed
        controlledIo.scheduler.advanceUntilIdle()
        verify(exactly = 1) { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) }
        verify(exactly = 0) { GooglePlayServicesUtil.getErrorDialog(any(), any(), any()) }
        controller.destroy()
    }

    @Test
    fun testOnCreate_showsGmsErrorDialogOnMainWhenUnavailableAndActive_TST_STB_033_3() {
        val mockDialog = mockk<Dialog>(relaxed = true)
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns
            com.google.android.gms.common.ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
        every {
            GooglePlayServicesUtil.getErrorDialog(
                com.google.android.gms.common.ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED,
                any(),
                any()
            )
        } returns mockDialog

        val controller = createActivity()
        verify(exactly = 1) {
            GooglePlayServicesUtil.getErrorDialog(
                com.google.android.gms.common.ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED,
                any(),
                any()
            )
        }
        verify(exactly = 1) { mockDialog.show() }
        controller.destroy()
    }

    @Test
    fun testOnCreate_skipsGmsErrorDialogWhenActivityDestroyedBeforeIoCompletes_TST_STB_033_3() {
        val controlledIo = kotlinx.coroutines.test.StandardTestDispatcher()
        MainActivityWithNavigation.defaultIoDispatcher = controlledIo
        val mockDialog = mockk<Dialog>(relaxed = true)
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns
            com.google.android.gms.common.ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
        every { GooglePlayServicesUtil.getErrorDialog(any(), any(), any()) } returns mockDialog

        val controller = createActivity()
        controller.destroy()
        controlledIo.scheduler.advanceUntilIdle()

        verify(exactly = 0) { GooglePlayServicesUtil.getErrorDialog(any(), any(), any()) }
        verify(exactly = 0) { mockDialog.show() }
    }

    // --- TST-STB-054: Immediate Background Teardown, Repeated Resume Hygiene & Rotation Continuity ---

    private fun readRepoBindCount(repo: com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository): Int =
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository::class.java
            .getDeclaredField("bindReferenceCount").apply { isAccessible = true }.getInt(repo)

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.1", "TST-STB-054.3")
    fun testRepeatedResumePauseStop_neverLeaksRefCount_noDelayedRunnableOnPause_andImmediateOnStopTeardown() {
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().start().resume()
        val activity = controller.get()
        val repo = com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.getInstance(activity)

        // Translucent permission dialog (onPause only) must neither queue 5-min runnable nor drop binding
        repeat(5) {
            controller.pause()
            assertFalse(
                "onPause must not schedule legacy 5-min disconnect runnable",
                activity.mHandler.hasCallbacks(activity.mDisconnectFromBANALServiceRunnable)
            )
            assertTrue("Binding must survive translucent dialog onPause", readRepoBindCount(repo) >= 1)
            controller.resume()
        }
        assertEquals("5 repeated resumes must not accumulate ref-count leaks (count=5 regression)", 1, readRepoBindCount(repo))

        // Backgrounding (onStop) when idle must tear down immediately
        controller.pause().stop()
        assertEquals("Idle onStop must immediately reset bindReferenceCount to 0", 0, readRepoBindCount(repo))
        assertFalse("Activity mBanalConnection flag must clear on onStop", activity.mIsBanalServiceBoundByActivity)
        assertNull("Activity binder must be null after onStop", activity.getBanalServiceComm())

        controller.destroy()
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.3", "TST-STB-054.4")
    fun testOnStopWhileTracking_unbindsActivityConnectionUnconditionally_whileKeepingRepoBound() {
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().start().resume()
        val activity = controller.get()
        val repo = com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.getInstance(activity)

        assertTrue(activity.mIsBanalServiceBoundByActivity)
        assertEquals(1, readRepoBindCount(repo))

        controller.pause().stop()
        assertFalse("onStop must unconditionally unbind Activity mBanalConnection even while tracking", activity.mIsBanalServiceBoundByActivity)
        assertNull(activity.getBanalServiceComm())
        assertEquals("Repository binding must stay alive while tracking", 1, readRepoBindCount(repo))

        controller.destroy()
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.4")
    fun testRouteTransitionsAndConfigChange_tearsDownOnWorkouts_rebindsOnCockpit_andPreservesAcrossRotation() {
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().start().resume()
        val activity = controller.get()
        val repo = com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.getInstance(activity)
        assertEquals(1, readRepoBindCount(repo))

        // Post-workout navigation to WORKOUTS tears down immediately when idle
        activity.currentNavRoute = com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes.WORKOUTS_PATTERN
        assertEquals("Idle WORKOUTS route must unbind immediately", 0, readRepoBindCount(repo))

        // Navigating to MAP (no Activity-scoped ViewModel binding) rebinds immediately
        activity.currentNavRoute = com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes.MAP_PATTERN
        assertEquals("Foreground MAP route must rebind immediately", 1, readRepoBindCount(repo))

        // Screen rotation on MAP must unbind Activity connection while preserving repo foreground lease
        val field = Activity::class.java.getDeclaredField("mChangingConfigurations").apply { isAccessible = true }
        field.setBoolean(activity, true)
        controller.pause().stop().destroy()
        assertFalse(activity.mIsBanalServiceBoundByActivity)
        assertNull(activity.getBanalServiceComm())
        assertEquals("Rotation on MAP must preserve repository foreground binding", 1, readRepoBindCount(repo))

        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-054.3")
    fun testForegroundTrackingStopOrAbort_whileAlreadyOnWorkoutsRoute_unbindsActivityAndRepoImmediately() {
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().start().resume()
        val activity = controller.get()
        val repo = com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.getInstance(activity)

        // Already on non-sensor WORKOUTS route while tracking -> both Activity and repo stay bound
        activity.currentNavRoute = com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes.WORKOUTS_PATTERN
        assertTrue("mBanalConnection must remain bound while tracking on WORKOUTS", activity.mIsBanalServiceBoundByActivity)
        assertEquals(1, readRepoBindCount(repo))

        // Tracking stops/aborts via TRACKING_STATE_CHANGED (e.g. notification ACTION_STOP or onTrackingAborted)
        // without changing currentNavRoute -> LiveData observer must immediately unbind mBanalConnection & repo
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        repo.trackingModeReceiver.onReceive(activity, Intent(TrainingApplication.TRACKING_STATE_CHANGED))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertFalse(
            "Tracking stop/abort while resumed on WORKOUTS must immediately unbind mBanalConnection",
            activity.mIsBanalServiceBoundByActivity
        )
        assertNull(activity.getBanalServiceComm())
        assertEquals("Tracking stop/abort while on WORKOUTS must reset bindReferenceCount to 0", 0, readRepoBindCount(repo))

        // Also verify mTrackingStoppedReceiver invokes syncForegroundBanalBinding() cleanly
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        repo.trackingModeReceiver.onReceive(activity, Intent(TrainingApplication.TRACKING_STATE_CHANGED))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("Re-entering TRACKING on WORKOUTS must rebind Activity connection", activity.mIsBanalServiceBoundByActivity)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        activity.mTrackingStoppedReceiver.onReceive(activity, Intent(com.atrainingtracker.trainingtracker.tracker.TrackerService.TRACKING_FINISHED_INTENT))
        assertFalse("mTrackingStoppedReceiver must unbind mBanalConnection on idle WORKOUTS", activity.mIsBanalServiceBoundByActivity)
        assertEquals(0, readRepoBindCount(repo))

        controller.destroy()
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-055.1")
    fun testExternalStartActivityAndLifecycleHooks_armAndPreserveChainedSuppression() {
        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().start().resume()
        val activity = controller.get()
        val mockPm = mockk<android.content.pm.PackageManager>(relaxed = true)
        val mockContext = mockk<android.content.Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns activity.packageName
        val manager = com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            isTrackingProvider = { false },
            hasExternalActivityOnTaskStack = { false }
        )
        com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager.setInstanceForTesting(manager)
        try {
            // Internal intent targeting own package is NOT classified as external
            val internalIntent = Intent(activity, MainActivityWithNavigation::class.java)
            assertFalse(isExternalActivityIntent(internalIntent, activity.packageName))

            // External Settings intent IS classified as external and arms suppression
            val settingsIntent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.fromParts("package", activity.packageName, null)
            }
            assertTrue(isExternalActivityIntent(settingsIntent, activity.packageName))

            activity.startActivity(settingsIntent)
            assertTrue("External startActivity must arm suppression", manager.isExternalNavigationSuppressed())

            // Pause transitions ARMED_IN_FOREGROUND -> PENDING_STOP (still suppressed)
            controller.pause()
            assertTrue("Suppression must remain active across onPause", manager.isExternalNavigationSuppressed())

            // Simulate chained ActivityResult firing BEFORE onResume() -> arms ARMED_IN_FOREGROUND
            com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager.notifyExternalNavigationLaunched()
            controller.resume()
            assertTrue(
                "Chained ActivityResult suppression armed prior to onResume must survive onResume()",
                manager.isExternalNavigationSuppressed()
            )

            // Non-chained pause -> resume clears PENDING_STOP -> IDLE
            controller.pause()
            controller.resume()
            assertFalse("Non-chained return to onResume must clear suppression", manager.isExternalNavigationSuppressed())
        } finally {
            com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager.setInstanceForTesting(null)
            controller.destroy()
        }
    }
}
