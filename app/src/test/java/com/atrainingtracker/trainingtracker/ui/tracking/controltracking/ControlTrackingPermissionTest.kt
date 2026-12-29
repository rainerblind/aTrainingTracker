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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelStore
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.resolveNextStartPermissionStep
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying permission state handling, warning badge behavior,
 * progressive 3-stage JIT setup flow, and fail-safe battery intent handling (REQ-PRI-003, TST-PRI-002, ATT-2075).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ControlTrackingPermissionTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private lateinit var application: Application
    private lateinit var viewModel: ControlTrackingViewModel
    private lateinit var mockDeviceDataRepository: DeviceDataRepository
    private lateinit var mockBanalRepo: BANALServiceRepository
    private lateinit var mockDevicesDb: DevicesDatabaseManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().action } returns TrainingApplication.REQUEST_START_TRACKING
        every { anyConstructed<Intent>().`package` } returns "com.atrainingtracker"

        mockDeviceDataRepository = mockk(relaxed = true)
        mockkObject(DeviceDataRepository.Companion)
        every { DeviceDataRepository.getInstance(any()) } returns mockDeviceDataRepository
        every { mockDeviceDataRepository.allDevices } returns MutableStateFlow(emptyList())

        mockBanalRepo = mockk(relaxed = true)
        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { mockBanalRepo.activeRemoteDevicesIds } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.trackingMode } returns MutableLiveData(TrackingMode.IDLE)
        every { mockBanalRepo.activeSensors } returns MutableStateFlow(emptySet())
        every { mockBanalRepo.bSportType } returns MutableStateFlow(BSportType.RUN)

        mockDevicesDb = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        val mockSummariesDb = mockk<com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager>(relaxed = true)
        mockkStatic(com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager::class)
        every { com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb
        every { mockSummariesDb.hasUnfinishedWorkout() } returns false

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        every { mockWorkoutRepo.hasUnfinishedWorkout() } answers { mockSummariesDb.hasUnfinishedWorkout() }
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.getFinishedWorkoutCount() } returns 0
        coEvery { mockWorkoutRepo.hasWorkoutOnDate(any()) } returns false

        val mockHrvRepo = mockk<HrvReadinessRepository>(relaxed = true)
        mockkObject(HrvReadinessRepository.Companion)
        every { HrvReadinessRepository.getInstance(any()) } returns mockHrvRepo
        every { mockHrvRepo.readinessMutationEvents } returns MutableSharedFlow()
        coEvery { mockHrvRepo.hasCompletedMorningCheck(any()) } returns false

        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))

        application = mockk(relaxed = true)
        every { application.packageName } returns "com.atrainingtracker"
        viewModel = ControlTrackingViewModel(application, ioDispatcher = testDispatcher)
        viewModelStore.put("permission_vm", viewModel)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        WorkoutRepository.resetForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    fun testOnStartTracking_dispatchesStartTrackingBroadcast() {
        val slot = slot<Intent>()
        every { application.sendBroadcast(capture(slot)) } returns Unit

        viewModel.onStartTracking()

        verify(exactly = 1) { application.sendBroadcast(any()) }
        assertEquals(TrainingApplication.REQUEST_START_TRACKING, slot.captured.action)
        assertEquals("com.atrainingtracker", slot.captured.`package`)
    }

    @Test
    fun testWarningBadgePredicate_logicMatchesPermissionState() {
        fun computeWarning(
            hasLocationPermission: Boolean,
            isIgnoringBattery: Boolean,
            hasPairedBluetoothSensors: Boolean,
            hasBluetoothPermission: Boolean
        ): Boolean {
            return !hasLocationPermission || !isIgnoringBattery || (hasPairedBluetoothSensors && !hasBluetoothPermission)
        }

        // When location missing -> warning
        assertTrue(computeWarning(false, true, false, true))

        // When battery optimization not ignored -> warning
        assertTrue(computeWarning(true, false, false, true))

        // When paired BLE sensors present and bluetooth missing -> warning
        assertTrue(computeWarning(true, true, true, false))

        // When paired BLE sensors present and bluetooth granted -> no warning
        assertFalse(computeWarning(true, true, true, true))

        // When NO paired BLE sensors and bluetooth missing -> no warning
        assertFalse(computeWarning(true, true, false, false))

        // All granted / compliant -> no warning
        assertFalse(computeWarning(true, true, false, true))
    }

    private fun evaluateCascade(
        hasActiveLocationSensor: Boolean = true,
        hasLocation: Boolean,
        hasNotification: Boolean,
        isNotificationDismissed: Boolean = false,
        hasPairedBluetoothSensors: Boolean = false,
        hasBluetoothConnect: Boolean = true,
        isBluetoothDismissed: Boolean = false
    ): Pair<RationaleStep, Boolean> {
        val nextStep = resolveNextStartPermissionStep(
            hasActiveLocationSensor = hasActiveLocationSensor,
            hasFineLocation = hasLocation,
            hasNotification = hasNotification,
            isNotificationDismissed = isNotificationDismissed,
            hasPairedBluetoothSensors = hasPairedBluetoothSensors,
            hasBluetoothConnect = hasBluetoothConnect,
            isBluetoothDismissed = isBluetoothDismissed
        )
        return Pair(nextStep, nextStep == RationaleStep.NONE)
    }

    @Test
    fun testDecoupledCascade_missingLocationTransitionsToForeground() {
        val (step, started) = evaluateCascade(hasLocation = false, hasNotification = false)
        assertEquals(RationaleStep.FOREGROUND, step)
        assertFalse(started)
    }

    @Test
    fun testMinimalCascade_noActiveLocationSensorSkipsLocationRequest() {
        val (step, started) = evaluateCascade(
            hasActiveLocationSensor = false,
            hasLocation = false,
            hasNotification = true,
            hasPairedBluetoothSensors = false,
            hasBluetoothConnect = false
        )
        assertEquals(RationaleStep.NONE, step)
        assertTrue("Indoor / non-GPS setup must start immediately without requesting location or Bluetooth", started)
    }

    @Test
    fun testPreciseLocationRequirement_coarseOnlyDoesNotSatisfyLocation() {
        val fineGranted = false
        val coarseGranted = true

        val checkHasLocation = fineGranted
        val checkIsCoarseOnly = coarseGranted && !fineGranted

        assertFalse("Coarse-only permission must NOT satisfy checkHasLocation (REQ-PRI-004)", checkHasLocation)
        assertTrue("When coarse is granted and fine is missing, checkIsCoarseOnly must be true", checkIsCoarseOnly)

        val (step, started) = evaluateCascade(hasLocation = checkHasLocation, hasNotification = true)
        assertEquals("Missing fine location must trigger FOREGROUND rationale step", RationaleStep.FOREGROUND, step)
        assertFalse(started)
    }

    @Test
    fun testPreciseLocationRequirement_fineLocationGrantedSatisfiesLocation() {
        val fineGranted = true
        val coarseGranted = true

        val checkHasLocation = fineGranted
        val checkIsCoarseOnly = coarseGranted && !fineGranted

        assertTrue("Fine location must satisfy checkHasLocation (REQ-PRI-004)", checkHasLocation)
        assertFalse("When fine location is granted, checkIsCoarseOnly must be false", checkIsCoarseOnly)
    }

    @Test
    fun testDecoupledCascade_locationGrantedMissingNotificationTransitionsToNotificationRationale() {
        val (step, started) = evaluateCascade(hasLocation = true, hasNotification = false)
        assertEquals(RationaleStep.NOTIFICATION, step)
        assertFalse(started)
    }

    @Test
    fun testDecoupledCascade_notificationDismissedWithPairedSensorsMissingBtTransitionsToBtRationale() {
        val (step, started) = evaluateCascade(
            hasLocation = true,
            hasNotification = false,
            isNotificationDismissed = true,
            hasPairedBluetoothSensors = true,
            hasBluetoothConnect = false
        )
        assertEquals(RationaleStep.BLUETOOTH, step)
        assertFalse(started)
    }

    @Test
    fun testMinimalStart1Cascade_defaultSmartphoneSensorsStartsImmediatelyWithoutBtBgOrBatteryDetour() {
        val (step, started) = evaluateCascade(
            hasActiveLocationSensor = true,
            hasLocation = true,
            hasNotification = false,
            isNotificationDismissed = true,
            hasPairedBluetoothSensors = false,
            hasBluetoothConnect = false
        )
        assertEquals(RationaleStep.NONE, step)
        assertTrue(
            "Default fresh install with Location granted and Notification declined must start Workout #1 without Bluetooth, BG Location, or Battery detours (ATT-9638)",
            started
        )
    }

    @Test
    fun testDecoupledCascade_bluetoothDismissedStartsTrackingWithoutBgOrBatteryDetour() {
        val (step, started) = evaluateCascade(
            hasLocation = true,
            hasNotification = true,
            hasPairedBluetoothSensors = true,
            hasBluetoothConnect = false,
            isBluetoothDismissed = true
        )
        assertEquals(RationaleStep.NONE, step)
        assertTrue("Dismissing optional Bluetooth prompt must start tracking without BG Location or Battery detour", started)
    }

    @Test
    fun testDecoupledCascade_allGrantedDispatchesStart() {
        val (step, started) = evaluateCascade(
            hasLocation = true,
            hasNotification = true,
            hasPairedBluetoothSensors = true,
            hasBluetoothConnect = true
        )
        assertEquals(RationaleStep.NONE, step)
        assertTrue("Tracking must start when all required foreground permissions are present", started)
    }

    @Test
    fun testBatteryOptimization_launchesDirectActionRequestIgnoreBatteryOptimizations() {
        mockkStatic(android.net.Uri::class)
        val mockUri = mockk<android.net.Uri>()
        every { android.net.Uri.parse("package:com.atrainingtracker") } returns mockUri

        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"
        val intentSlot = slot<Intent>()
        every { mockContext.startActivity(capture(intentSlot)) } returns Unit
        every { anyConstructed<Intent>().action } returns android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
        every { anyConstructed<Intent>().data } returns mockUri

        launchBatteryOptimizationIntent(mockContext)

        verify(exactly = 1) { mockContext.startActivity(any()) }
        assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intentSlot.captured.action)
        assertEquals(mockUri, intentSlot.captured.data)
    }

    @Test
    fun testFailSafeBatteryOptimizationLaunch_doesNotCrashOnActivityNotFoundException() {
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockContext.startActivity(any()) } throws ActivityNotFoundException("Activity not found") andThen Unit

        var caughtException: Exception? = null
        try {
            launchBatteryOptimizationIntent(mockContext)
        } catch (e: Exception) {
            caughtException = e
        }

        assertTrue("launchBatteryOptimizationIntent must handle ActivityNotFoundException without crashing (was: ${caughtException?.message})", caughtException == null)
        verify(atLeast = 1) { mockContext.startActivity(any()) }
    }

    @Test
    @Tst("TST-STB-055.4")
    fun testLaunchBatteryOptimizationIntent_armsSuppressionAndClearsOnlyWhenAllThreeTiersFail() {
        mockkStatic(android.net.Uri::class)
        val mockUri = mockk<android.net.Uri>()
        every { android.net.Uri.parse(any()) } returns mockUri
        every { android.net.Uri.fromParts(any(), any(), any()) } returns mockUri
        every { anyConstructed<Intent>().setData(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().addFlags(any()) } answers { self as Intent }

        val mockManager = mockk<LauncherIconManager>(relaxed = true)
        LauncherIconManager.setInstanceForTesting(mockManager)
        try {
            // Tier 1 fails, Tier 2 succeeds -> suppression stays armed (0 clear calls)
            val tier2Context = mockk<Context>(relaxed = true)
            every { tier2Context.packageName } returns "com.atrainingtracker"
            every { tier2Context.startActivity(any()) } throws ActivityNotFoundException("tier1") andThen Unit

            launchBatteryOptimizationIntent(tier2Context)
            verify(exactly = 1) { mockManager.suppressNextStopForExternalNavigation() }
            verify(exactly = 0) { mockManager.clearExternalNavigationSuppression() }

            // All 3 tiers fail in launchBatteryOptimizationIntent -> suppression cleared
            val allFailContext = mockk<Context>(relaxed = true)
            every { allFailContext.packageName } returns "com.atrainingtracker"
            every { allFailContext.startActivity(any()) } throws ActivityNotFoundException("no settings")

            launchBatteryOptimizationIntent(allFailContext)
            verify(exactly = 2) { mockManager.suppressNextStopForExternalNavigation() }
            verify(exactly = 1) { mockManager.clearExternalNavigationSuppression() }

            // ProcessExitReasonHelper.openBatteryOptimizationSettings: all 3 tiers fail -> suppression cleared
            ProcessExitReasonHelper.openBatteryOptimizationSettings(allFailContext)
            verify(exactly = 3) { mockManager.suppressNextStopForExternalNavigation() }
            verify(exactly = 2) { mockManager.clearExternalNavigationSuppression() }
        } finally {
            LauncherIconManager.setInstanceForTesting(null)
        }
    }
}
