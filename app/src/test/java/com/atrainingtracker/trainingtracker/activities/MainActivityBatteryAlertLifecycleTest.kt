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

import android.content.Context
import android.content.Intent
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicedata.CriticalBatteryDevice
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.notifications.SensorBatteryNotificationManager
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GooglePlayServicesUtil
import com.google.android.gms.maps.MapsInitializer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric tests verifying cold-launch, pre-start live connection, and
 * in-ride / post-workout low-battery sensor alert lifecycles in [MainActivityWithNavigation]
 * (REQ-UI-356, TST-UI-316, ATT-9938).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityBatteryAlertLifecycleTest {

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
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(
            PreferenceManager.getDefaultSharedPreferences(context)
        )

        workoutRepoMock = mockk(relaxed = true)
        every { workoutRepoMock.hasUnfinishedWorkout() } returns false
        WorkoutRepository.resetForTesting(workoutRepoMock)

        clusterRepoMock = mockk(relaxed = true)
        WorkoutClusterRepository.resetForTesting(clusterRepoMock)

        deviceDataRepoMock = mockk(relaxed = true)
        every { deviceDataRepoMock.getCriticalBatteryDevices(any()) } returns emptyList()
        DeviceDataRepository.resetForTesting(deviceDataRepoMock)

        mockkStatic(MapsInitializer::class)
        every { MapsInitializer.initialize(any(), any(), any()) } returns 0
        every { MapsInitializer.initialize(any()) } returns 0

        mockkStatic(GooglePlayServicesUtil::class)
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns ConnectionResult.SUCCESS
        every { GooglePlayServicesUtil.getErrorDialog(any(), any(), any()) } returns null

        try {
            val rmiClass = Class.forName("androidx.appcompat.widget.ResourceManagerInternal")
            val getMethod = rmiClass.getDeclaredMethod("get")
            getMethod.isAccessible = true
            val rmiInstance = getMethod.invoke(null)
            val field = rmiClass.getDeclaredField("mHasCheckedVectorDrawableSetup")
            field.isAccessible = true
            field.setBoolean(rmiInstance, true)
        } catch (_: Exception) {}

        resetBatteryState()
    }

    @After
    fun tearDown() {
        resetBatteryState()
        DeviceDataRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
        MainActivityWithNavigation.defaultIoDispatcher = Dispatchers.IO
        Dispatchers.resetMain()
    }

    private fun resetBatteryState() {
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        MainActivityWithNavigation.sInRideAlertedSensorIds.clear()
        MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.clear()
        MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.set(false)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setResumeFromCrash(false)
    }

    private fun latestAlert(): WorkoutNavigationEvents.LowBatteryAlert? =
        WorkoutNavigationEvents.lowBatteryAlert.replayCache.lastOrNull()

    // --- AC1: Once-Per-Cold-Launch Alert ---

    @Test
    fun testColdLaunch_pairedLowBatteryWarning_alertsOnceAndSkipsResumeAndRotation_TST_UI_316() {
        every { deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL) } returns listOf(
            CriticalBatteryDevice("Polar H10", 15, 1L),
            CriticalBatteryDevice("Unpaired Pod", 5, 99L)
        )
        every { deviceDataRepoMock.isPaired(1L) } returns true
        every { deviceDataRepoMock.isPaired(99L) } returns false

        val controller1 = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        val firstAlert = latestAlert()
        assertNotNull("Cold launch must emit WARNING alert for paired low-battery sensor", firstAlert)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING, firstAlert?.severity)
        assertEquals(listOf("Polar H10"), firstAlert?.deviceNames)
        assertEquals(15, firstAlert?.lowestBatteryPercentage)
        assertTrue(MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.get())
        assertTrue(MainActivityWithNavigation.sInRideAlertedSensorIds.contains(1L))
        assertFalse(MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.contains(1L))

        // Consume and cycle onPause/onResume -> must NOT re-trigger
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        controller1.pause().resume()
        assertNull("onResume must not re-trigger cold-launch battery alert", latestAlert())

        // Simulate screen rotation / activity recreation in same process -> must NOT re-trigger
        controller1.destroy()
        val controller2 = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        assertNull("Activity recreation in same process must not re-trigger cold-launch alert", latestAlert())
        verify(exactly = 1) {
            deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL)
        }
        controller2.pause().destroy()
    }

    @Test
    fun testColdLaunch_pairedCriticalBattery_emitsCriticalSeverity_TST_UI_316() {
        every { deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL) } returns listOf(
            CriticalBatteryDevice("Assioma Duo", 8, 7L)
        )
        every { deviceDataRepoMock.isPaired(7L) } returns true

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create()
        val alert = latestAlert()
        assertNotNull(alert)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL, alert?.severity)
        assertEquals(8, alert?.lowestBatteryPercentage)
        assertTrue(MainActivityWithNavigation.sInRideAlertedSensorIds.contains(7L))
        assertTrue(MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.contains(7L))
        controller.destroy()
    }

    @Test
    fun testColdLaunch_whenTrackingOrResumingInterruptedWorkout_doesNotTriggerOrInterfere_TST_UI_316() {
        every { deviceDataRepoMock.getCriticalBatteryDevices(any()) } returns listOf(
            CriticalBatteryDevice("Polar H10", 12, 1L)
        )
        every { deviceDataRepoMock.isPaired(1L) } returns true

        // Case A: Already actively tracking on launch
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val trackingController = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create()
        assertNull("Active tracking must suppress cold-launch check", latestAlert())
        assertFalse(MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.get())
        trackingController.destroy()

        // Case B: Resuming interrupted workout via notification extra
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        every { workoutRepoMock.hasUnfinishedWorkout() } returns true
        val resumeIntent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT, true)
        }
        val resumeController = Robolectric.buildActivity(MainActivityWithNavigation::class.java, resumeIntent).create()
        assertNull("Interrupted workout recovery must suppress cold-launch check", latestAlert())
        assertTrue(TrainingApplication.isResumeFromCrash())
        assertFalse(MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.get())
        resumeController.destroy()
    }

    @Test
    fun testColdLaunch_whenUnfinishedWorkoutPresent_defersUntilChooseStart_TST_UI_316() {
        every { workoutRepoMock.hasUnfinishedWorkout() } returns true
        every { deviceDataRepoMock.getCriticalBatteryDevices(any()) } returns listOf(
            CriticalBatteryDevice("Stages Power", 14, 5L)
        )
        every { deviceDataRepoMock.isPaired(5L) } returns true

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create()
        val activity = controller.get()
        assertNull("Cold-launch alert must defer while unfinished workout exists", latestAlert())
        assertFalse(MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.get())

        // Athlete discards unfinished workout -> now idle, once-per-process check executes
        every { workoutRepoMock.hasUnfinishedWorkout() } returns false
        activity.chooseStart()

        val alert = latestAlert()
        assertNotNull("Cold-launch alert must run once unfinished workout is discarded", alert)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING, alert?.severity)
        assertEquals(listOf("Stages Power"), alert?.deviceNames)
        assertTrue(MainActivityWithNavigation.sHasPerformedColdLaunchBatteryCheck.get())
        controller.destroy()
    }

    @Test
    fun testColdLaunch_queriesDatabaseOffMainThread_TST_UI_316() {
        val controlledIo = StandardTestDispatcher()
        MainActivityWithNavigation.defaultIoDispatcher = controlledIo
        every { deviceDataRepoMock.getCriticalBatteryDevices(any()) } returns listOf(
            CriticalBatteryDevice("Garmin HRM", 16, 3L)
        )
        every { deviceDataRepoMock.isPaired(3L) } returns true

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create()
        verify(exactly = 0) { deviceDataRepoMock.getCriticalBatteryDevices(any()) }
        assertNull(latestAlert())

        controlledIo.scheduler.advanceUntilIdle()
        verify(exactly = 1) { deviceDataRepoMock.getCriticalBatteryDevices(any()) }
        assertNotNull(latestAlert())
        controller.destroy()
    }

    // --- AC2: Pre-Start Live Connection Alert ---

    @Test
    fun testPreStart_liveBatteryUpdate_alertsImmediatelyDeduplicatesAndEscalates_TST_UI_316() {
        every { deviceDataRepoMock.isPaired(10L) } returns true
        every { deviceDataRepoMock.isPaired(99L) } returns false
        every { deviceDataRepoMock.getDeviceName(10L) } returns "Wahoo TICKR"

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        assertNull(latestAlert())
        assertTrue(
            "Live battery collector must be active while idle on Start screen",
            controller.get().mInRideBatteryMonitoringJob?.isActive == true
        )

        // Unpaired sensor low battery is ignored
        DeviceDataRepository.notifyBatteryUpdated(99L, 5)
        assertNull("Unpaired sensor must not trigger alert", latestAlert())

        // Paired sensor emits 18% -> immediate WARNING before Start
        DeviceDataRepository.notifyBatteryUpdated(10L, 18)
        val warn = latestAlert()
        assertNotNull("Pre-start connection at 18% must alert immediately", warn)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING, warn?.severity)
        assertEquals(18, warn?.lowestBatteryPercentage)
        assertEquals(listOf("Wahoo TICKR"), warn?.deviceNames)

        // Repeated WARNING update is deduplicated
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        DeviceDataRepository.notifyBatteryUpdated(10L, 15)
        assertNull("Duplicate WARNING tier update must be suppressed", latestAlert())

        // Escalation from WARNING -> CRITICAL at 9%
        DeviceDataRepository.notifyBatteryUpdated(10L, 9)
        val crit = latestAlert()
        assertNotNull("Crossing <= 10% pre-start must escalate to CRITICAL", crit)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL, crit?.severity)
        assertEquals(9, crit?.lowestBatteryPercentage)

        // Repeated CRITICAL update is deduplicated
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        DeviceDataRepository.notifyBatteryUpdated(10L, 8)
        assertNull("Duplicate CRITICAL tier update must be suppressed", latestAlert())

        controller.pause().destroy()
    }

    @Test
    fun testPreStart_repeatedOnResumeDoesNotCreateDuplicateCollectors_TST_UI_316() {
        every { deviceDataRepoMock.isPaired(10L) } returns true
        every { deviceDataRepoMock.getDeviceName(10L) } returns "Wahoo TICKR"

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        val initialJob = controller.get().mInRideBatteryMonitoringJob
        assertNotNull(initialJob)

        // Calling onResume again without onPause keeps exact same active job
        controller.get().startInRideBatteryMonitoring()
        assertTrue(controller.get().mInRideBatteryMonitoringJob === initialJob)

        // Pause -> Resume cleanly recreates single collector
        controller.pause()
        assertNull(controller.get().mInRideBatteryMonitoringJob)
        controller.resume()
        assertTrue(controller.get().mInRideBatteryMonitoringJob?.isActive == true)

        DeviceDataRepository.notifyBatteryUpdated(10L, 17)
        verify(exactly = 1) { deviceDataRepoMock.getDeviceName(10L) }

        controller.pause().destroy()
    }

    // --- AC3: No Redundant Alert on Start Press; In-Ride & Post-Workout Preserved ---

    @Test
    fun testStartPress_afterColdLaunchAndPreStartAlert_noDuplicateAndEscalatesInRide_TST_UI_316() {
        every { deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL) } returns listOf(
            CriticalBatteryDevice("Polar H10", 15, 1L)
        )
        every { deviceDataRepoMock.isPaired(1L) } returns true
        every { deviceDataRepoMock.isPaired(10L) } returns true
        every { deviceDataRepoMock.getDeviceName(1L) } returns "Polar H10"
        every { deviceDataRepoMock.getDeviceName(10L) } returns "Cadence Sensor"

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        val activity = controller.get()

        // Cold launch alerted 1L (15%)
        assertEquals(listOf("Polar H10"), latestAlert()?.deviceNames)
        WorkoutNavigationEvents.consumeLowBatteryAlert()

        // Pre-start alerted 10L (19%)
        DeviceDataRepository.notifyBatteryUpdated(10L, 19)
        assertEquals(listOf("Cadence Sensor"), latestAlert()?.deviceNames)
        WorkoutNavigationEvents.consumeLowBatteryAlert()

        // Press Start (REQUEST_START_TRACKING) -> NO duplicate alert and NO re-query of DB
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        activity.mStartTrackingReceiver.onReceive(
            context,
            Intent(TrainingApplication.REQUEST_START_TRACKING)
        )
        assertNull("Start press must not emit duplicate low-battery alert", latestAlert())
        verify(exactly = 1) {
            deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL)
        }

        // Same WARNING level in-ride remains suppressed, but <= 10% escalates to CRITICAL
        DeviceDataRepository.notifyBatteryUpdated(1L, 14)
        assertNull(latestAlert())
        DeviceDataRepository.notifyBatteryUpdated(1L, 8)
        val inRideCrit = latestAlert()
        assertNotNull("In-ride drop <= 10% must escalate to CRITICAL", inRideCrit)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL, inRideCrit?.severity)
        assertEquals(listOf("Polar H10"), inRideCrit?.deviceNames)

        controller.pause().destroy()
    }

    @Test
    fun testWorkoutStop_resetsDeduplicationAndPreservesAfterWorkoutAlert_TST_UI_316() {
        mockkConstructor(SensorBatteryNotificationManager::class)
        every { anyConstructed<SensorBatteryNotificationManager>().showLowBatteryNotification(any()) } returns Unit

        every { deviceDataRepoMock.getActiveDeviceIdsForWorkout(42L) } returns listOf(1L)
        every { deviceDataRepoMock.getCriticalBatteryDevices(MainActivityWithNavigation.LOW_BATTERY_WARNING_LEVEL) } returns listOf(
            CriticalBatteryDevice("Polar H10", 8, 1L),
            CriticalBatteryDevice("Unused Sensor", 5, 2L)
        )
        every { deviceDataRepoMock.isPaired(1L) } returns true
        every { deviceDataRepoMock.getDeviceName(1L) } returns "Polar H10"

        val controller = Robolectric.buildActivity(MainActivityWithNavigation::class.java).create().resume()
        val activity = controller.get()

        // Simulate in-ride alert state
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        DeviceDataRepository.notifyBatteryUpdated(1L, 8)
        assertTrue(MainActivityWithNavigation.sInRideAlertedSensorIds.contains(1L))
        assertTrue(MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.contains(1L))
        WorkoutNavigationEvents.consumeLowBatteryAlert()

        // Workout finishes
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        activity.mTrackingStoppedReceiver.onReceive(
            context,
            Intent(TrackerService.TRACKING_FINISHED_INTENT).putExtra(TrackerService.WORKOUT_ID, 42L)
        )

        assertTrue("Deduplication sets must reset on workout stop", MainActivityWithNavigation.sInRideAlertedSensorIds.isEmpty())
        assertTrue("Critical deduplication sets must reset on workout stop", MainActivityWithNavigation.sInRideCriticalAlertedSensorIds.isEmpty())
        assertNull(activity.mInRideBatteryMonitoringJob)

        val postAlert = latestAlert()
        assertNotNull("Post-workout Snackbar must fire for workout-active sensors", postAlert)
        assertEquals(listOf("Polar H10"), postAlert?.deviceNames)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL, postAlert?.severity)
        verify(exactly = 1) {
            anyConstructed<SensorBatteryNotificationManager>().showLowBatteryNotification(
                match { it.size == 1 && it[0].deviceId == 1L }
            )
        }

        // Returning to Start screen resumes pre-start monitoring and allows alerting for next ride
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        activity.navigateToDrawerItem(R.id.drawer_start_tracking)
        assertTrue(activity.mInRideBatteryMonitoringJob?.isActive == true)
        DeviceDataRepository.notifyBatteryUpdated(1L, 16)
        val nextSessionAlert = latestAlert()
        assertNotNull("Next session on Start screen must alert again after stop reset", nextSessionAlert)
        assertEquals(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING, nextSessionAlert?.severity)

        controller.pause().destroy()
    }
}
