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
import android.content.Context
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelStore
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.coEvery
import io.mockk.coVerify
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [ControlTrackingViewModel.hasPairedRemoteDevices] reactive state emissions,
 * cold-start seeding, and device filtering logic (REQ-UI-259, TST-UI-218, ATT-2057).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ControlTrackingViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private var trackedVmIndex = 0
    private lateinit var application: Application
    private lateinit var mockDeviceDataRepository: DeviceDataRepository
    private lateinit var mockBanalRepo: BANALServiceRepository
    private lateinit var mockDevicesDb: DevicesDatabaseManager
    private lateinit var mockWorkoutSummariesDb: WorkoutSummariesDatabaseManager
    private val allDevicesFlow = MutableStateFlow<List<DeviceUiData>>(emptyList())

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
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockDeviceDataRepository = mockk(relaxed = true)
        mockkObject(DeviceDataRepository.Companion)
        every { DeviceDataRepository.getInstance(any<Application>()) } returns mockDeviceDataRepository
        every { DeviceDataRepository.getInstance(any<Context>()) } returns mockDeviceDataRepository
        every { mockDeviceDataRepository.allDevices } returns allDevicesFlow
        every { mockDeviceDataRepository.hasPairedRemoteDevices() } answers { mockDevicesDb.hasPairedRemoteDevices() }
        every { mockDeviceDataRepository.hasPairedBluetoothDevices() } answers { mockDevicesDb.hasPairedBluetoothDevices() }
        every { mockDeviceDataRepository.hasPairedHeartRateDevices() } answers { mockDevicesDb.hasPairedHeartRateDevices() }

        mockBanalRepo = mockk(relaxed = true)
        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { mockBanalRepo.activeRemoteDevicesIds } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.trackingMode } returns MutableLiveData(TrackingMode.IDLE)
        every { mockBanalRepo.activeSensors } returns MutableStateFlow(emptySet())
        every { mockBanalRepo.bSportType } returns MutableStateFlow(BSportType.RUN)
        every { mockBanalRepo.activeSportTypeId } returns MutableStateFlow(null)
        every { mockBanalRepo.explicitUserSportTypeId } returns MutableStateFlow(null)
        every { mockBanalRepo.isStoppingWorkout } returns MutableStateFlow(false)

        mockDevicesDb = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb
        every { mockDevicesDb.hasPairedRemoteDevices() } returns false
        every { mockDevicesDb.hasPairedBluetoothDevices() } returns false
        every { mockDevicesDb.hasPairedHeartRateDevices() } returns false

        mockWorkoutSummariesDb = mockk(relaxed = true)
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockWorkoutSummariesDb
        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns false

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        every { mockWorkoutRepo.hasUnfinishedWorkout() } answers { mockWorkoutSummariesDb.hasUnfinishedWorkout() }
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        coEvery { mockWorkoutRepo.hasWorkoutOnDate(any()) } returns false

        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        mockkObject(TuningPreferencesDataStore.Companion)
        every { TuningPreferencesDataStore.getInstance(any()) } returns mockTuningDataStore
        every { mockTuningDataStore.tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))

        val mockHrvRepo = mockk<HrvReadinessRepository>(relaxed = true)
        mockkObject(HrvReadinessRepository.Companion)
        every { HrvReadinessRepository.getInstance(any()) } returns mockHrvRepo
        every { mockHrvRepo.readinessMutationEvents } returns MutableSharedFlow()
        coEvery { mockHrvRepo.hasCompletedMorningCheck(any()) } returns false

        mockkConstructor(android.content.Intent::class)
        every { anyConstructed<android.content.Intent>().setPackage(any()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().action } returns TrainingApplication.REQUEST_START_TRACKING
        every { anyConstructed<android.content.Intent>().`package` } returns "com.atrainingtracker"

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns false

        application = mockk(relaxed = true)
        val tempFilesDir = java.nio.file.Files.createTempDirectory("ctvm-test-").toFile()
        every { application.packageName } returns "com.atrainingtracker"
        every { application.applicationContext } returns application
        every { application.filesDir } returns tempFilesDir
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        WorkoutRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun trackVm(vm: ControlTrackingViewModel): ControlTrackingViewModel {
        viewModelStore.put("ctvm_${trackedVmIndex++}", vm)
        return vm
    }

    private fun createDevice(
        id: Long,
        protocol: Protocol,
        deviceType: DeviceType,
        isPaired: Boolean
    ): DeviceUiData {
        return DeviceUiData(
            id = id,
            protocol = protocol,
            deviceType = deviceType,
            lastSeen = null,
            manufacturer = "Test Manufacturer",
            deviceName = "Test Device $id",
            isPaired = isPaired,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 100,
            linkedSportTypes = emptyList(),
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = null,
            isConnected = false,
            mainValue = null,
            allValues = null
        )
    }

    @Test
    fun testHasPairedRemoteDevices_whenOnlySmartphoneDevicesExist_emitsFalse() = runTest {
        val phoneGps = createDevice(1L, Protocol.SMARTPHONE, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val phoneBattery = createDevice(2L, Protocol.SMARTPHONE, DeviceType.BATTERY, isPaired = true)
        allDevicesFlow.value = listOf(phoneGps, phoneBattery)

        val viewModel = trackVm(ControlTrackingViewModel(application))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.hasPairedRemoteDevices.collect()
        }

        assertFalse(
            "Expected hasPairedRemoteDevices to be false when only smartphone devices exist",
            viewModel.hasPairedRemoteDevices.value
        )
    }

    @Test
    fun testHasPairedRemoteDevices_whenRealPairedDeviceAdded_emitsTrue() = runTest {
        allDevicesFlow.value = emptyList()
        val viewModel = trackVm(ControlTrackingViewModel(application))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.hasPairedRemoteDevices.collect()
        }

        assertFalse(viewModel.hasPairedRemoteDevices.value)

        val pairedBleHrm = createDevice(10L, Protocol.BLUETOOTH_LE, DeviceType.HRM, isPaired = true)
        allDevicesFlow.value = listOf(pairedBleHrm)

        assertTrue(
            "Expected hasPairedRemoteDevices to be true after a paired Bluetooth LE sensor is registered",
            viewModel.hasPairedRemoteDevices.value
        )

        val pairedAntPower = createDevice(11L, Protocol.ANT_PLUS, DeviceType.BIKE_POWER, isPaired = true)
        allDevicesFlow.value = listOf(pairedBleHrm, pairedAntPower)

        assertTrue(
            "Expected hasPairedRemoteDevices to remain true when ANT+ sensor is also paired",
            viewModel.hasPairedRemoteDevices.value
        )
    }

    @Test
    fun testHasPairedRemoteDevices_whenRealDeviceIsUnpaired_emitsFalse() = runTest {
        val unpairedBleSensor = createDevice(20L, Protocol.BLUETOOTH_LE, DeviceType.BIKE_SPEED, isPaired = false)
        val unpairedAntSensor = createDevice(21L, Protocol.ANT_PLUS, DeviceType.BIKE_CADENCE, isPaired = false)
        allDevicesFlow.value = listOf(unpairedBleSensor, unpairedAntSensor)

        val viewModel = trackVm(ControlTrackingViewModel(application))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.hasPairedRemoteDevices.collect()
        }

        assertFalse(
            "Expected hasPairedRemoteDevices to be false when all remote devices are unpaired (isPaired == false)",
            viewModel.hasPairedRemoteDevices.value
        )
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.4")
    fun testHasPairedRemoteDevices_initialValueSeededFromDatabase() = runTest {
        every { mockDevicesDb.hasPairedRemoteDevices() } returns true
        every { mockDeviceDataRepository.hasPairedLocationDevices() } returns true
        val ioTestDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)

        val viewModel = trackVm(ControlTrackingViewModel(application, ioDispatcher = ioTestDispatcher))
        val remoteJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.hasPairedRemoteDevices.collect {}
        }
        val locationJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.hasPairedLocationSensors.collect {}
        }

        // Constructor must NOT run synchronous SQLite on Main before ioDispatcher runs
        verify(exactly = 0) { mockDevicesDb.hasPairedRemoteDevices() }
        assertTrue(
            "Conservative default for hasPairedLocationSensors must remain true before async seed",
            viewModel.hasPairedLocationSensors.value
        )

        // Advance ioDispatcher while allDevicesFlow is still emptyList() -> seeded true values MUST NOT be clobbered
        testScheduler.advanceUntilIdle()
        assertTrue(
            "Expected hasPairedRemoteDevices to reflect async DB seed without emptyList() clobbering",
            viewModel.hasPairedRemoteDevices.value
        )
        assertTrue(
            "Expected hasPairedLocationSensors to remain true with emptyList() fallback",
            viewModel.hasPairedLocationSensors.value
        )
        remoteJob.cancel()
        locationJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.4")
    fun testOnStartTracking_emitsShowRecoveryDialog_whenUnfinishedWorkoutExistsAndNotTracking() = runTest {
        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns true
        every { TrainingApplication.isTracking() } returns false
        val ioTestDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)

        val viewModel = trackVm(ControlTrackingViewModel(application, ioDispatcher = ioTestDispatcher))
        val emittedEvents = mutableListOf<ControlNavigation>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { emittedEvents.add(it) }
        }

        viewModel.onStartTracking()
        // Double-tap while in-flight is ignored and zero SQLite ran synchronously on Main
        viewModel.onStartTracking()
        verify(exactly = 0) { mockWorkoutSummariesDb.hasUnfinishedWorkout() }

        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockWorkoutSummariesDb.hasUnfinishedWorkout() }
        assertTrue(
            "Expected ControlNavigation.ShowRecoveryDialog when unfinished workout exists and not tracking",
            emittedEvents.contains(ControlNavigation.ShowRecoveryDialog)
        )
        verify(exactly = 0) { application.sendBroadcast(any()) }
        job.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.4")
    fun testOnStartTracking_sendsBroadcast_whenNoUnfinishedWorkout() = runTest {
        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns false
        every { TrainingApplication.isTracking() } returns false

        val viewModel = trackVm(ControlTrackingViewModel(application, ioDispatcher = testDispatcher))
        val emittedEvents = mutableListOf<ControlNavigation>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { emittedEvents.add(it) }
        }

        viewModel.onStartTracking()

        assertFalse(
            "Expected NO ShowRecoveryDialog event when no unfinished workout exists",
            emittedEvents.contains(ControlNavigation.ShowRecoveryDialog)
        )
        val slot = slot<android.content.Intent>()
        verify(exactly = 1) { application.sendBroadcast(capture(slot)) }
        org.junit.Assert.assertEquals(TrainingApplication.REQUEST_START_TRACKING, slot.captured.action)
        job.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.4")
    fun testCheckOrInitializeLocationDevicesAndCancellationPropagation() = runTest {
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        coEvery { mockTuning.setHasDismissedBackgroundReliabilityPrompt(true) } throws
            kotlinx.coroutines.CancellationException("cancelled")
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
                tuningPreferencesDataStore = mockTuning,
                ioDispatcher = testDispatcher
            )
        )

        viewModel.checkOrInitializeLocationDevices()
        verify(exactly = 1) { mockBanalRepo.checkOrInitializeLocationDevices() }

        viewModel.dismissBackgroundReliabilityPrompt()
        coVerify(exactly = 1) { mockTuning.setHasDismissedBackgroundReliabilityPrompt(true) }
    }

    @Test
    fun testOnStartTracking_sendsBroadcast_whenAlreadyTracking() = runTest {
        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns true
        every { TrainingApplication.isTracking() } returns true

        val viewModel = trackVm(ControlTrackingViewModel(application))
        val emittedEvents = mutableListOf<ControlNavigation>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { emittedEvents.add(it) }
        }

        viewModel.onStartTracking()

        assertFalse(
            "Expected NO ShowRecoveryDialog event when already tracking",
            emittedEvents.contains(ControlNavigation.ShowRecoveryDialog)
        )
        val slot = slot<android.content.Intent>()
        verify(exactly = 1) { application.sendBroadcast(capture(slot)) }
        org.junit.Assert.assertEquals(TrainingApplication.REQUEST_START_TRACKING, slot.captured.action)
        job.cancel()
    }

    @Test
    fun testRemoteDevices_filtersOutOrphanedOrDeletedConnectedSensors() = runTest {
        // Given: activeRemoteDevicesIds has [10L, 20L, 30L] where 30L was deleted / not in DB
        val activeIdsFlow = MutableStateFlow(listOf(10L, 20L, 30L))
        every { mockBanalRepo.activeRemoteDevicesIds } returns activeIdsFlow

        val dbDevices = listOf(
            createDeviceUiData(10L, DeviceType.HRM, "Heart Rate Monitor"),
            createDeviceUiData(20L, DeviceType.BIKE_POWER, "Power Meter")
        )
        allDevicesFlow.value = dbDevices

        val viewModel = trackVm(ControlTrackingViewModel(application))
        val emittedDevices = mutableListOf<List<RemoteDeviceUIData>>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.remoteDevices.collect { emittedDevices.add(it) }
        }

        val latest = emittedDevices.last()
        org.junit.Assert.assertEquals("Expected exactly 2 valid devices", 2, latest.size)
        org.junit.Assert.assertEquals(10L, latest[0].id)
        org.junit.Assert.assertEquals(20L, latest[1].id)
        assertFalse(
            "Expected zero DUMMY or 'New Sensor' items for orphaned device 30L",
            latest.any { it.deviceType == DeviceType.DUMMY || it.name == "New Sensor" || it.id == 30L }
        )

        job.cancel()
    }

    /**
     * TST-UI-375.2: Verifies that when navigation events are emitted in ControlTrackingViewModel
     * while no collector is active (e.g. Activity in STOPPED), the events remain buffered in
     * the Channel and are delivered in FIFO order upon starting collection in STARTED.
     */
    @Test
    fun testNavigationEvent_buffersEventsAcrossStoppedLifecycle() = runTest {
        val viewModel = trackVm(ControlTrackingViewModel(application))

        // 1. Emit events while zero collectors are active (STOPPED)
        val dummyDevice = RemoteDeviceUIData(42L, DeviceType.HRM, "Heart Rate", 0)
        viewModel.onDeviceClicked(dummyDevice)

        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns true
        every { TrainingApplication.isTracking() } returns false
        viewModel.onStartTracking()

        // 2. Start collecting (simulating transition to STARTED)
        val emittedEvents = mutableListOf<ControlNavigation>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { emittedEvents.add(it) }
        }

        org.junit.Assert.assertEquals(
            "Expected buffered events to be delivered in FIFO order on collection",
            listOf(
                ControlNavigation.ToEditDevice(42L, DeviceType.HRM),
                ControlNavigation.ShowRecoveryDialog
            ),
            emittedEvents
        )

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenAllConditionsMet_emitsTrue() = runTest {
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        // Provide paired HRM device
        allDevicesFlow.value = listOf(
            createDeviceUiData(1L, DeviceType.HRM, "Polar H10")
        )

        // Time at 08:30 AM (before 11:00 AM cutoff)
        val testTime = java.time.LocalTime.of(8, 30)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { testTime }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        assertTrue("Expected button visible when all 5 conditions hold", values.last())

        // Condition 1: Workout starts (TrackingMode.TRACKING) -> hides
        trackingModeLiveData.value = TrackingMode.TRACKING
        assertFalse("Expected button hidden during active tracking", values.last())

        // Back to READY -> visible again
        trackingModeLiveData.value = TrackingMode.READY
        assertTrue("Expected button visible again when back in READY", values.last())

        // Condition 2: Preference disabled -> hides
        configFlow.value = configFlow.value.copy(showMorningCheckOnStartScreen = false)
        assertFalse("Expected button hidden when preference disabled", values.last())
        configFlow.value = configFlow.value.copy(showMorningCheckOnStartScreen = true)
        assertTrue("Expected button visible when preference re-enabled", values.last())

        // Condition 3: No paired HRM device -> hides
        allDevicesFlow.value = listOf(
            createDeviceUiData(2L, DeviceType.BIKE_SPEED, "Speed Sensor")
        )
        assertFalse("Expected button hidden when no HRM paired", values.last())
        allDevicesFlow.value = listOf(
            createDeviceUiData(1L, DeviceType.HRM, "Polar H10")
        )
        assertTrue("Expected button visible when HRM paired", values.last())

        // Condition 4: Morning check completed for today -> hides
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns true
        viewModel.refreshMorningCheckStatus()
        assertFalse("Expected button hidden once check is completed today", values.last())

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenPastCutoffHour_emitsFalse() = runTest {
        // TST-UI-525.4
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        allDevicesFlow.value = listOf(
            createDeviceUiData(1L, DeviceType.HRM, "Polar H10")
        )

        // Time at 11:00 AM (past/at cutoff)
        val testTime = java.time.LocalTime.of(11, 0)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { testTime }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        assertFalse("Expected button hidden when at or past cutoff hour", values.last())

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_defaultCutoffHour8() = runTest {
        // TST-UI-525.4
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        // Default config: morningCheckCutoffHour = 8
        val configFlow = MutableStateFlow(TuningConfig())
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        allDevicesFlow.value = listOf(
            createDeviceUiData(1L, DeviceType.HRM, "Polar H10")
        )

        // At 07:30 AM (before default cutoff 08:00) -> visible
        val viewModelBefore = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(7, 30) }
        ))

        val valuesBefore = mutableListOf<Boolean>()
        val jobBefore = launch(testDispatcher) {
            viewModelBefore.isMorningHrvCheckVisible.collect { valuesBefore.add(it) }
        }
        assertTrue("Expected button visible before default cutoff 08:00 (at 07:30 AM)", valuesBefore.last())
        jobBefore.cancel()

        // At 08:00 AM (at default cutoff 08:00) -> hidden
        val viewModelAtCutoff = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(8, 0) }
        ))

        val valuesAtCutoff = mutableListOf<Boolean>()
        val jobAtCutoff = launch(testDispatcher) {
            viewModelAtCutoff.isMorningHrvCheckVisible.collect { valuesAtCutoff.add(it) }
        }
        assertFalse("Expected button hidden at default cutoff 08:00 AM", valuesAtCutoff.last())
        jobAtCutoff.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenWellnessModeWithoutHrm_emitsTrue() = runTest {
        // TST-UI-525.4 (ATT-8469 / REQ-UI-525.4)
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                enableMorningSleepAndWellness = true,
                showMorningCheckOnStartScreen = false,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        // No paired HRM device (only bike speed sensor)
        allDevicesFlow.value = listOf(
            createDeviceUiData(2L, DeviceType.BIKE_SPEED, "Speed Sensor")
        )

        // Time at 08:30 AM (before 11:00 AM cutoff)
        val testTime = java.time.LocalTime.of(8, 30)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { testTime }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        assertTrue("Expected button visible when pure wellness is enabled even without HRM", values.last())

        // Workout starts (TrackingMode.TRACKING) -> hides
        trackingModeLiveData.value = TrackingMode.TRACKING
        assertFalse("Expected button hidden during active tracking", values.last())

        // Back to READY -> visible again
        trackingModeLiveData.value = TrackingMode.READY
        assertTrue("Expected button visible again when back in READY", values.last())

        // Standalone wellness entry saved today -> hides
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns true
        viewModel.refreshMorningCheckStatus()
        assertFalse("Expected button hidden once standalone wellness is saved today", values.last())

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenNeitherHrvNorWellnessEnabled_emitsFalse() = runTest {
        // TST-UI-525.4 (ATT-8469 / REQ-UI-525.4)
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                enableMorningSleepAndWellness = false,
                showMorningCheckOnStartScreen = false,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        // Provide paired HRM device
        allDevicesFlow.value = listOf(
            createDeviceUiData(1L, DeviceType.HRM, "Polar H10")
        )

        val testTime = java.time.LocalTime.of(8, 30)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { testTime }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        assertFalse("Expected button hidden when neither HRV start screen nor wellness enabled", values.last())

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenPolarVeritySensePaired_remainsEligibleAndHidesAfterOpticalSave_TST_HRV_049() = runTest {
        // REQ-HRV-049.2 / TST-HRV-049.2: Paired Polar Verity Sense (DeviceType.HRM) keeps Start-screen Morning HRV CTA eligible
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                enableMorningSleepAndWellness = false,
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        allDevicesFlow.value = listOf(
            createDeviceUiData(77L, DeviceType.HRM, "Polar Sense 123456")
        )

        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(8, 15) }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        assertTrue("Paired Polar Verity Sense must make Morning HRV shortcut visible", values.last())

        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns true
        viewModel.refreshMorningCheckStatus()
        assertFalse("Shortcut must hide after today's optical morning HRV check is saved", values.last())

        job.cancel()
    }

    @Test
    fun finishedWorkoutCount_refreshesReactivelyOnTrackingStopAndMutationEvents() = runTest {
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val mutationEvents = kotlinx.coroutines.flow.MutableSharedFlow<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent>(
            extraBufferCapacity = 4
        )
        var dbCount = 0
        val reactiveWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { reactiveWorkoutRepo.workoutMutationEvents } returns mutationEvents
        every { reactiveWorkoutRepo.getFinishedWorkoutCount() } answers { dbCount }
        WorkoutRepository.resetForTesting(reactiveWorkoutRepo)

        val viewModel = trackVm(ControlTrackingViewModel(application))
        viewModel.finishedWorkoutCountDispatcher = testDispatcher
        viewModel.refreshFinishedWorkoutCount()
        org.junit.Assert.assertEquals(0, viewModel.finishedWorkoutCount.value)

        // Transition TRACKING -> READY (Workout #1 stopped) immediately refreshes count without Activity resume
        dbCount = 1
        trackingModeLiveData.value = TrackingMode.TRACKING
        trackingModeLiveData.value = TrackingMode.READY
        org.junit.Assert.assertEquals(1, viewModel.finishedWorkoutCount.value)

        // Emitting a WorkoutMutationEvent also refreshes count reactively
        dbCount = 0
        mutationEvents.tryEmit(
            com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent.Deleted(workoutId = 42L)
        )
        org.junit.Assert.assertEquals(0, viewModel.finishedWorkoutCount.value)
    }

    @Test
    fun isMorningHrvCheckVisible_whenResumedPastCutoffWithUncompletedCheck_hidesButton() = runTest {
        // ATT-9764 Criterion 1 (TST-UI-525.4): Resuming past cutoff while todayMorningCheckCompleted stays false
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 9
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

        var currentTime = java.time.LocalTime.of(8, 0)
        val currentDate = java.time.LocalDate.of(2026, 11, 27)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { currentTime },
            dateProvider = { currentDate }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }
        assertTrue("Expected CTA visible at 08:00 before 09:00 cutoff", values.last())

        // App resumed at 11:00 in the same process; morning check still not completed (false == false)
        currentTime = java.time.LocalTime.of(11, 0)
        viewModel.refreshMorningCheckStatus()

        assertFalse(
            "Expected CTA hidden immediately on resume at 11:00 even though completed stays false",
            values.last()
        )
        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenResumedNextMorningBeforeCutoff_showsButton() = runTest {
        // ATT-9764 Criterion 2 (TST-UI-525.4): Resuming next morning before cutoff shows CTA again
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 9
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val day1 = java.time.LocalDate.of(2026, 11, 26)
        val day2 = java.time.LocalDate.of(2026, 11, 27)
        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(day1.toString()) } returns true
        coEvery { mockHrv.hasCompletedMorningCheck(day2.toString()) } returns false

        allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

        var currentDate = day1
        var currentTime = java.time.LocalTime.of(18, 0)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { currentTime },
            dateProvider = { currentDate }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }
        assertFalse("Expected CTA hidden at 18:00 on day 1", values.last())

        // Resume next morning at 07:00 before 09:00 cutoff in the same process
        currentDate = day2
        currentTime = java.time.LocalTime.of(7, 0)
        viewModel.refreshMorningCheckStatus()

        assertTrue("Expected CTA visible on day 2 resume at 07:00 before 09:00 cutoff", values.last())

        // Also verify symmetric uncompleted-afternoon -> next-morning transition (false == false case)
        coEvery { mockHrv.hasCompletedMorningCheck(day2.toString()) } returns false
        currentTime = java.time.LocalTime.of(18, 0)
        viewModel.refreshMorningCheckStatus()
        assertFalse("Expected CTA hidden at 18:00 on day 2", values.last())

        currentDate = day2.plusDays(1)
        currentTime = java.time.LocalTime.of(7, 0)
        coEvery { mockHrv.hasCompletedMorningCheck(currentDate.toString()) } returns false
        viewModel.refreshMorningCheckStatus()
        assertTrue(
            "Expected CTA visible next morning even when yesterday's check was uncompleted",
            values.last()
        )
        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_whenStayingOnStartScreenAcrossCutoffHour_hidesAutomaticallyWithStandardTestDispatcher() = runTest {
        // ATT-9764 Criterion 3 (TST-UI-525.4): Boundary ticker under StandardTestDispatcher / runTest
        val standardDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(standardDispatcher)
        try {
            val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
            every { mockBanalRepo.trackingMode } returns trackingModeLiveData

            val configFlow = MutableStateFlow(
                TuningConfig(
                    showMorningCheckOnStartScreen = true,
                    morningCheckCutoffHour = 9
                )
            )
            val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockTuning.tuningConfigFlow } returns configFlow

            val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
            coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

            allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

            var currentTime = java.time.LocalTime.of(8, 59)
            val currentDate = java.time.LocalDate.of(2026, 11, 27)
            val viewModel = trackVm(
                ControlTrackingViewModel(
                    application = application,
                    tuningPreferencesDataStore = mockTuning,
                    hrvReadinessRepository = mockHrv,
                    timeProvider = { currentTime },
                    dateProvider = { currentDate }
                )
            )

            val values = mutableListOf<Boolean>()
            val job = launch {
                viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
            }
            runCurrent()
            assertTrue("Expected CTA visible at 08:59 before 09:00 cutoff", values.last())

            // Simulate staying on the Start screen as wall clock crosses 08:59 -> 09:00
            currentTime = java.time.LocalTime.of(9, 0)
            advanceTimeBy(60_000L)
            runCurrent()

            assertFalse(
                "Expected CTA to hide automatically at 09:00 without resume or manual interaction",
                values.last()
            )
            job.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }

    @Test
    fun isMorningHrvCheckVisible_whenCrossingMidnightOnStartScreen_refreshesAndShowsButton() = runTest {
        // ATT-9764 Midnight rollover while staying on Start screen under StandardTestDispatcher
        val standardDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(standardDispatcher)
        try {
            val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
            every { mockBanalRepo.trackingMode } returns trackingModeLiveData

            val configFlow = MutableStateFlow(
                TuningConfig(
                    showMorningCheckOnStartScreen = true,
                    morningCheckCutoffHour = 9
                )
            )
            val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
            every { mockTuning.tuningConfigFlow } returns configFlow

            val day1 = java.time.LocalDate.of(2026, 11, 27)
            val day2 = java.time.LocalDate.of(2026, 11, 28)
            val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
            coEvery { mockHrv.hasCompletedMorningCheck(day1.toString()) } returns true
            coEvery { mockHrv.hasCompletedMorningCheck(day2.toString()) } returns false

            allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

            var currentDate = day1
            var currentTime = java.time.LocalTime.of(23, 59)
            val viewModel = trackVm(
                ControlTrackingViewModel(
                    application = application,
                    tuningPreferencesDataStore = mockTuning,
                    hrvReadinessRepository = mockHrv,
                    timeProvider = { currentTime },
                    dateProvider = { currentDate }
                )
            )

            val values = mutableListOf<Boolean>()
            val job = launch {
                viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
            }
            runCurrent()
            assertFalse("Expected CTA hidden at 23:59 after day 1 completion", values.last())

            currentDate = day2
            currentTime = java.time.LocalTime.of(0, 0)
            advanceTimeBy(60_000L)
            runCurrent()

            assertTrue(
                "Expected CTA to appear automatically after midnight rollover on day 2",
                values.last()
            )
            job.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }

    @Test
    fun computeDelayToNextHourMillis_clampsAndHandlesHourBoundaries() {
        assertEquals(60_000L, ControlTrackingViewModel.computeDelayToNextHourMillis(java.time.LocalTime.of(8, 59, 0)))
        assertEquals(3_600_000L, ControlTrackingViewModel.computeDelayToNextHourMillis(java.time.LocalTime.of(8, 0, 0)))
        assertEquals(60_000L, ControlTrackingViewModel.computeDelayToNextHourMillis(java.time.LocalTime.of(23, 59, 0)))
        // Sub-second edge near boundary must be clamped to >= 1000ms (never 0ms busy loop)
        assertEquals(
            1_000L,
            ControlTrackingViewModel.computeDelayToNextHourMillis(java.time.LocalTime.of(8, 59, 59, 999_000_000))
        )
    }

    @Test
    fun isMorningHrvCheckVisible_reactsImmediatelyToReadinessMutationEvents_andReappearsOnDelete_ATT_9798() = runTest {
        // ATT-9798 Criterion 1 & Criterion 4 (HRV + standalone wellness reactive hide/reappear)
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val readinessEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        var completedToday = false
        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        every { mockHrv.readinessMutationEvents } returns readinessEvents
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } answers { completedToday }

        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(7, 30) },
            dateProvider = { java.time.LocalDate.of(2026, 11, 28) }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }
        assertTrue("Expected button visible before morning check or workout", values.last())

        // Standalone wellness or HRV entry saved -> readinessMutationEvents hides button immediately without ON_RESUME
        completedToday = true
        readinessEvents.tryEmit(Unit)
        assertTrue(viewModel.todayMorningCheckCompleted.value)
        assertFalse("Expected button to hide immediately on readinessMutationEvents", values.last())

        // Sole morning check deleted while still before cutoff -> readinessMutationEvents restores visibility
        completedToday = false
        readinessEvents.tryEmit(Unit)
        assertFalse(viewModel.todayMorningCheckCompleted.value)
        assertTrue("Expected button to reappear immediately after sole check is deleted before cutoff", values.last())

        job.cancel()
    }

    @Test
    fun isMorningHrvCheckVisible_hidesWhenWorkoutExistsOrFinishesToday_andReappearsOnDelete_ATT_9798() = runTest {
        // ATT-9798 Criteria 2, 3 & 4
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 11
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow

        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        every { mockHrv.readinessMutationEvents } returns MutableSharedFlow()
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        val workoutEvents = MutableSharedFlow<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent>(
            extraBufferCapacity = 4
        )
        val today = java.time.LocalDate.of(2026, 11, 28)
        val yesterday = today.minusDays(1)
        var currentDate = today
        val workoutsByDate = mutableMapOf(yesterday to true, today to false)

        val reactiveWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { reactiveWorkoutRepo.workoutMutationEvents } returns workoutEvents
        coEvery { reactiveWorkoutRepo.hasWorkoutOnDate(any()) } answers {
            workoutsByDate[firstArg<java.time.LocalDate>()] ?: false
        }
        WorkoutRepository.resetForTesting(reactiveWorkoutRepo)

        allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(8, 15) },
            dateProvider = { currentDate }
        ))

        val values = mutableListOf<Boolean>()
        val job = launch(testDispatcher) {
            viewModel.isMorningHrvCheckVisible.collect { values.add(it) }
        }

        // Criterion 3: Yesterday's workout exists, none today -> still visible
        assertFalse(viewModel.hasTrackedWorkoutToday.value)
        assertTrue("Expected button visible when only prior-day workouts exist", values.last())

        // Criterion 2: Athlete tracks and finishes a workout today (TRACKING -> READY) -> hides immediately
        trackingModeLiveData.value = TrackingMode.TRACKING
        assertFalse(values.last())
        workoutsByDate[today] = true
        trackingModeLiveData.value = TrackingMode.READY
        assertTrue(viewModel.hasTrackedWorkoutToday.value)
        assertFalse("Expected button to stay hidden after finishing today's workout", values.last())

        // Criterion 4: Today's sole workout is deleted before cutoff -> workoutMutationEvents restores visibility
        workoutsByDate[today] = false
        workoutEvents.tryEmit(com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent.Deleted(99L))
        assertFalse(viewModel.hasTrackedWorkoutToday.value)
        assertTrue("Expected button to reappear after deleting today's sole workout before cutoff", values.last())

        // Criterion 2 (cold-start / resume): Workout already exists in DB on init -> hidden
        workoutsByDate[today] = true
        val coldStartVm = trackVm(
            ControlTrackingViewModel(
                application = application,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            timeProvider = { java.time.LocalTime.of(8, 20) },
            dateProvider = { currentDate }
        ))
        val coldValues = mutableListOf<Boolean>()
        val coldJob = launch(testDispatcher) {
            coldStartVm.isMorningHrvCheckVisible.collect { coldValues.add(it) }
        }
        assertTrue(coldStartVm.hasTrackedWorkoutToday.value)
        assertFalse("Expected button hidden on cold start when today's workout already exists in DB", coldValues.last())

        // Next day morning resume before cutoff -> visible again
        currentDate = today.plusDays(1)
        coldStartVm.refreshMorningCheckStatus()
        assertFalse(coldStartVm.hasTrackedWorkoutToday.value)
        assertTrue("Expected button visible next morning before cutoff", coldValues.last())

        coldJob.cancel()
        job.cancel()
    }

    @Test
    @Tst("TST-STB-041.2")
    fun loadFallbackRecoveryDiagnosis_runsOnIoDispatcherCachesAndCancelsOnClear() = runTest {
        val ioTestDispatcher = StandardTestDispatcher(testScheduler)
        var resolverInvocations = 0
        val expected = ProcessExitReasonHelper.KillDiagnosis(
            reason = ProcessExitReasonHelper.KillReason.BATTERY_KILL,
            escalationLevel = 2,
            isStravaActive = true,
            shouldShowBatteryButton = true
        )
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
                ioDispatcher = ioTestDispatcher,
                killReasonResolver = {
                    resolverInvocations++
                    expected
                }
            )
        )

        // Not loaded synchronously before ioDispatcher drains
        viewModel.loadFallbackRecoveryDiagnosis()
        assertEquals(0, resolverInvocations)
        assertEquals(null, viewModel.fallbackRecoveryDiagnosis.value)

        // Cancel before ioDispatcher runs -> stale job must NOT populate state
        viewModel.clearFallbackRecoveryDiagnosis()
        testScheduler.advanceUntilIdle()
        assertEquals(0, resolverInvocations)
        assertEquals(null, viewModel.fallbackRecoveryDiagnosis.value)

        // Fresh load resolves on ioDispatcher and caches on repeat calls
        viewModel.loadFallbackRecoveryDiagnosis()
        testScheduler.advanceUntilIdle()
        assertEquals(1, resolverInvocations)
        assertEquals(expected, viewModel.fallbackRecoveryDiagnosis.value)

        viewModel.loadFallbackRecoveryDiagnosis()
        testScheduler.advanceUntilIdle()
        assertEquals("Loaded diagnosis must be cached across recomposition/rotation", 1, resolverInvocations)
    }

    @Test
    @Tst("TST-STB-041.2")
    fun loadFallbackRecoveryDiagnosis_fallsBackToGenericUnfinishedOnError() = runTest {
        val ioTestDispatcher = StandardTestDispatcher(testScheduler)
        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
                ioDispatcher = ioTestDispatcher,
                killReasonResolver = { throw IllegalStateException("Binder IPC failure") }
            )
        )

        viewModel.loadFallbackRecoveryDiagnosis()
        testScheduler.advanceUntilIdle()
        val diagnosis = viewModel.fallbackRecoveryDiagnosis.value
        assertEquals(ProcessExitReasonHelper.KillReason.GENERIC_UNFINISHED, diagnosis?.reason)
        assertFalse(diagnosis?.shouldShowBatteryButton ?: true)
    }

    @Test
    @Tst("TST-STB-041.2")
    fun chooseStartAndResumeRecovery_executeOffMainAndRespectStateGuards() = runTest {
        val ioTestDispatcher = StandardTestDispatcher(testScheduler)
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.hasUnfinishedWorkout() } returns true
        WorkoutRepository.resetForTesting(mockWorkoutRepo)

        mockkStatic(TrainingApplication::class)
        var tracking = false
        every { TrainingApplication.isTracking() } answers { tracking }
        val resumeFlags = mutableListOf<Boolean>()
        every { TrainingApplication.setResumeFromCrash(any()) } answers { resumeFlags.add(firstArg()) }
        mockkConstructor(android.content.Intent::class)
        every { anyConstructed<android.content.Intent>().setPackage(any()) } returns mockk(relaxed = true)

        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
                ioDispatcher = ioTestDispatcher
            )
        )
        testScheduler.advanceUntilIdle()

        // 1. Start New recovery offloads discardOrFinishUnfinishedWorkout to ioDispatcher
        viewModel.chooseStartRecovery()
        assertFalse(resumeFlags.last())
        verify(exactly = 0) { mockWorkoutRepo.discardOrFinishUnfinishedWorkout() }
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockWorkoutRepo.discardOrFinishUnfinishedWorkout() }

        // 2. Resume recovery verifies unfinished workout on ioDispatcher and broadcasts start
        viewModel.chooseResumeRecovery()
        verify(exactly = 0) { mockWorkoutRepo.hasUnfinishedWorkout() }
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockWorkoutRepo.hasUnfinishedWorkout() }
        assertTrue(resumeFlags.last())
        verify(exactly = 1) { application.sendBroadcast(any()) }

        // 3. Resume recovery ignores when no unfinished workout exists
        every { mockWorkoutRepo.hasUnfinishedWorkout() } returns false
        viewModel.chooseResumeRecovery()
        testScheduler.advanceUntilIdle()
        verify(exactly = 2) { mockWorkoutRepo.hasUnfinishedWorkout() }
        verify(exactly = 1) { application.sendBroadcast(any()) }

        // 4. Resume recovery ignores when already tracking
        tracking = true
        every { mockWorkoutRepo.hasUnfinishedWorkout() } returns true
        viewModel.chooseResumeRecovery()
        testScheduler.advanceUntilIdle()
        verify(exactly = 2) { mockWorkoutRepo.hasUnfinishedWorkout() }
        verify(exactly = 1) { application.sendBroadcast(any()) }
    }

    @Test
    @Tst("TST-SEN-043.3")
    fun setSport_retapLockedSportTogglesAuto_andOtherLocksFromAuto() {
        val sportFlow = MutableStateFlow(BSportType.UNKNOWN)
        val lockedFlow = MutableStateFlow(false)
        var userSelectedSport: BSportType? = null

        every { mockBanalRepo.bSportType } returns sportFlow
        every { mockBanalRepo.isUserSportLocked } returns lockedFlow
        every { mockBanalRepo.getUserSelectedBSportType() } answers {
            userSelectedSport ?: if (lockedFlow.value) sportFlow.value else null
        }
        every { mockBanalRepo.setUserSelectedSportType(any()) } answers {
            val selected = firstArg<BSportType>()
            sportFlow.value = selected
            lockedFlow.value = true
            // Intentionally keep userSelectedSport null on first call to exercise async DB window fallback
        }
        every { mockBanalRepo.clearUserSelectedSportType() } answers {
            lockedFlow.value = false
            userSelectedSport = null
            sportFlow.value = BSportType.UNKNOWN
        }

        val viewModel = ControlTrackingViewModel(application = application, ioDispatcher = testDispatcher)

        // 1. Tap RUN from Auto -> locks RUN
        viewModel.setSport(BSportType.RUN)
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.RUN) }
        assertTrue(viewModel.isUserSportLocked.value)

        // 2. Rapid re-tap RUN even before async binder resolves -> toggles back to Auto (Watchpoint 1)
        viewModel.setSport(BSportType.RUN)
        verify(exactly = 1) { mockBanalRepo.clearUserSelectedSportType() }
        assertFalse(viewModel.isUserSportLocked.value)

        // 3. Tap RUN -> then tap BIKE -> switches lock to BIKE; re-tap BIKE -> unlocks to Auto
        viewModel.setSport(BSportType.RUN)
        userSelectedSport = BSportType.RUN
        viewModel.setSport(BSportType.BIKE)
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.BIKE) }
        assertTrue(viewModel.isUserSportLocked.value)
        userSelectedSport = BSportType.BIKE
        viewModel.setSport(BSportType.BIKE)
        verify(exactly = 2) { mockBanalRepo.clearUserSelectedSportType() }
        assertFalse(viewModel.isUserSportLocked.value)

        // 4. Tap OTHER from Auto -> locks Tier-1 OTHER; re-tap OTHER -> unlocks to Auto
        viewModel.setSport(BSportType.UNKNOWN)
        verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.UNKNOWN) }
        assertTrue(viewModel.isUserSportLocked.value)
        userSelectedSport = BSportType.UNKNOWN
        viewModel.setSport(BSportType.UNKNOWN)
        verify(exactly = 3) { mockBanalRepo.clearUserSelectedSportType() }
        assertFalse(viewModel.isUserSportLocked.value)
    }

    @Test
    @Tst("TST-TRK-104.1")
    fun subSportSelection_reactiveRefreshSelectClearAndPlaceholderFiltering_tstTrk104_1() = runTest {
        val sportFlow = MutableStateFlow(BSportType.BIKE)
        val lockedFlow = MutableStateFlow(false)
        val activeSportIdFlow = MutableStateFlow<Long?>(null)
        val explicitSportIdFlow = MutableStateFlow<Long?>(null)
        var userSelectedSport: BSportType? = null
        every { mockBanalRepo.bSportType } returns sportFlow
        every { mockBanalRepo.isUserSportLocked } returns lockedFlow
        every { mockBanalRepo.getUserSelectedBSportType() } answers { userSelectedSport }
        every { mockBanalRepo.activeSportTypeId } returns activeSportIdFlow
        every { mockBanalRepo.explicitUserSportTypeId } returns explicitSportIdFlow
        every { mockBanalRepo.setUserSelectedSportTypeId(any()) } answers {
            val id = firstArg<Long>()
            lockedFlow.value = true
            userSelectedSport = sportFlow.value
            explicitSportIdFlow.value = id
            activeSportIdFlow.value = id
        }
        every { mockBanalRepo.setUserSelectedSportType(any()) } answers {
            val base = firstArg<BSportType>()
            sportFlow.value = base
            lockedFlow.value = true
            userSelectedSport = base
            explicitSportIdFlow.value = null
            activeSportIdFlow.value = null
        }
        every { mockBanalRepo.clearUserSelectedSportType() } answers {
            lockedFlow.value = false
            userSelectedSport = null
            explicitSportIdFlow.value = null
            activeSportIdFlow.value = null
        }

        val bikeSports = mutableListOf(
            SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE),
            SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "MTB", BSportType.BIKE)
        )
        val runSports = listOf(
            SimpleSportTypeInfo(2L, "Run", BSportType.RUN),
            SimpleSportTypeInfo(7L, "Hike", BSportType.RUN),
            SimpleSportTypeInfo(4L, "Walk", BSportType.RUN)
        )
        val otherSports = listOf(SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN))
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getSportTypesForBaseSport(BSportType.BIKE) } answers { bikeSports.toList() }
        every { mockSportRepo.getSportTypesForBaseSport(BSportType.RUN) } returns runSports
        every { mockSportRepo.getSportTypesForBaseSport(BSportType.UNKNOWN) } returns otherSports
        every { mockSportRepo.getSportTypesForBaseSport(BSportType.CONFLICT) } returns emptyList()
        SportTypesRepository.resetForTesting(mockSportRepo)

        try {
            val ioTestDispatcher = StandardTestDispatcher(testScheduler)
            val viewModel = trackVm(ControlTrackingViewModel(application, ioDispatcher = ioTestDispatcher))
            val collected = mutableListOf<List<SimpleSportTypeInfo>>()
            val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.availableSubSports.collect { collected.add(it) }
            }
            val mapJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.subSportsByBaseSport.collect {}
            }

            testScheduler.advanceUntilIdle()
            assertEquals(listOf(3L, 6L, 5L), viewModel.availableSubSports.value.map { it.id })
            assertEquals(listOf(2L, 7L, 4L), viewModel.subSportsByBaseSport.value[BSportType.RUN]?.map { it.id })
            assertEquals(listOf(1L), viewModel.subSportsByBaseSport.value[BSportType.UNKNOWN]?.map { it.id })

            // Reactive refresh when user adds a custom bike sport in Settings
            bikeSports.add(SimpleSportTypeInfo(99L, "Indoor Bike", BSportType.BIKE))
            SportTypesRepository.notifySportTypesChanged()
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(3L, 6L, 5L, 99L), viewModel.availableSubSports.value.map { it.id })
            assertEquals(listOf(3L, 6L, 5L, 99L), viewModel.subSportsByBaseSport.value[BSportType.BIKE]?.map { it.id })

            // Switching to UNKNOWN shows strictly UNKNOWN sports (size == 1 -> UI selects directly without menu)
            sportFlow.value = BSportType.UNKNOWN
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(1L), viewModel.availableSubSports.value.map { it.id })

            // CONFLICT yields empty list
            sportFlow.value = BSportType.CONFLICT
            testScheduler.advanceUntilIdle()
            assertTrue(viewModel.availableSubSports.value.isEmpty())

            // Back to BIKE: selecting Gravel (6L) locks it; re-tapping Gravel clears back to base-only BIKE
            sportFlow.value = BSportType.BIKE
            testScheduler.advanceUntilIdle()
            viewModel.selectDetailedSport(6L)
            verify(exactly = 1) { mockBanalRepo.setUserSelectedSportTypeId(6L) }
            assertEquals(6L, viewModel.explicitUserSportTypeId.value)

            viewModel.selectDetailedSport(6L)
            verify(exactly = 1) { mockBanalRepo.setUserSelectedSportType(BSportType.BIKE) }
            assertEquals(null, viewModel.explicitUserSportTypeId.value)

            // Tapping MTB (5L) locks MTB; selecting Main Sport BIKE via setSport releases detailed lock to base-only BIKE (ATT-10557)
            viewModel.selectDetailedSport(5L)
            verify(exactly = 1) { mockBanalRepo.setUserSelectedSportTypeId(5L) }
            assertEquals(5L, viewModel.explicitUserSportTypeId.value)

            viewModel.setSport(BSportType.BIKE)
            verify(exactly = 2) { mockBanalRepo.setUserSelectedSportType(BSportType.BIKE) }
            verify(exactly = 0) { mockBanalRepo.clearUserSelectedSportType() }
            assertEquals(null, viewModel.explicitUserSportTypeId.value)
            assertTrue(viewModel.isUserSportLocked.value)

            // Re-tapping Main Sport BIKE when already base-locked clears back to Auto
            viewModel.setSport(BSportType.BIKE)
            verify(exactly = 1) { mockBanalRepo.clearUserSelectedSportType() }
            assertFalse(viewModel.isUserSportLocked.value)

            job.cancel()
            mapJob.cancel()
        } finally {
            SportTypesRepository.resetForTesting(null)
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-TRK-109.3")
    fun testStoppingWorkoutState_blocksStartSuppressesMorningCheckAndClearsOnFailSafe_tstTrk109_3() = runTest {
        val stoppingFlow = MutableStateFlow(false)
        val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.isStoppingWorkout } returns stoppingFlow
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData
        every { mockBanalRepo.markStoppingWorkoutRequested() } answers { stoppingFlow.value = true }

        val configFlow = MutableStateFlow(
            TuningConfig(
                showMorningCheckOnStartScreen = true,
                morningCheckCutoffHour = 12
            )
        )
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns configFlow
        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false
        allDevicesFlow.value = listOf(createDeviceUiData(1L, DeviceType.HRM, "Polar H10"))

        val viewModel = trackVm(
            ControlTrackingViewModel(
                application = application,
                tuningPreferencesDataStore = mockTuning,
                hrvReadinessRepository = mockHrv,
                ioDispatcher = testDispatcher,
                timeProvider = { java.time.LocalTime.of(8, 0) }
            )
        )

        val morningVisibleValues = mutableListOf<Boolean>()
        val morningJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.isMorningHrvCheckVisible.collect { morningVisibleValues.add(it) }
        }
        assertTrue("Morning check should initially be visible in READY", morningVisibleValues.last())

        // Stopping while active arms optimistic stopping state and broadcasts REQUEST_STOP_TRACKING
        every { TrainingApplication.isTracking() } returns true
        viewModel.onStopTracking()
        verify(exactly = 1) { mockBanalRepo.markStoppingWorkoutRequested() }
        assertTrue("isStoppingWorkout must reflect active stopping", viewModel.isStoppingWorkout.value)
        assertFalse("Morning HRV check must be suppressed while stopping", morningVisibleValues.last())

        // Tapping Start while stopping MUST be ignored (no broadcast, no recovery dialog)
        every { TrainingApplication.isTracking() } returns false
        every { mockWorkoutSummariesDb.hasUnfinishedWorkout() } returns true
        val navEvents = mutableListOf<ControlNavigation>()
        val navJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { navEvents.add(it) }
        }
        viewModel.onStartTracking()
        assertTrue("Start while stopping must not trigger recovery dialog", navEvents.isEmpty())
        verify(exactly = 1) { application.sendBroadcast(any()) } // Only REQUEST_STOP_TRACKING; zero REQUEST_START_TRACKING

        // Clearing stopping state (route exit / watchdog / abort) restores morning check visibility
        stoppingFlow.value = false
        assertFalse(viewModel.isStoppingWorkout.value)
        assertTrue("Morning check must restore after stopping clears", morningVisibleValues.last())

        navJob.cancel()
        morningJob.cancel()
    }

    private fun createDeviceUiData(id: Long, deviceType: DeviceType, name: String): DeviceUiData {
        return DeviceUiData(
            id = id,
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = deviceType,
            lastSeen = "Now",
            manufacturer = "Polar",
            deviceName = name,
            isPaired = true,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            linkedSportTypes = emptyList(),
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = null,
            isConnected = true,
            mainValue = null,
            allValues = null
        )
    }
}
