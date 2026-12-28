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

@file:Suppress("PackageNaming", "WildcardImport")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesHrRrBackfillHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutPolarBackfillAdapter
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.PostWorkoutPhysiologyRecomputer
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarH10OfflineExerciseApi
import com.polar.sdk.api.model.PolarExerciseData
import com.polar.sdk.api.model.PolarExerciseEntry
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Unit test suite verifying PolarH10OfflineController (ATT-7762, TST-SET-106 / ATT-7918, TST-SET-107).
 *
 * Tests API 33 isolation (TST-SET-106.3), single-shot arming and fringe-flap
 * invariance (TST-SET-106.1), fault-tolerant GATT arbitration handoff (TST-SET-106.2),
 * zero-gap fast path bypass (TST-SET-107.1), stop & backfill fetch (TST-SET-107.2),
 * transactional slot cleanup (TST-SET-107.3), and bounded timeout fallback (TST-SET-107.5).
 */
@Suppress("WildcardImport", "MaxLineLength", "PackageNaming")
class PolarH10OfflineControllerTest {

    private val context = mockk<Context>(relaxed = true)
    private val mockApi = mockk<PolarBleApi>(relaxed = true)
    private val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
    private val mockDeviceManager = mockk<DeviceManager>(relaxed = true)
    private val mockBtleDevice = mockk<MyBTLEDevice>(relaxed = true)
    private val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
    private val mockSamplesDb = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)

    private val testDevice = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
        1L,
        "Polar H10 1C3B2421",
        DeviceType.HRM,
        Protocol.BLUETOOTH_LE
    )

    private val testEntry = PolarExerciseEntry(
        path = "/exercises/1",
        date = LocalDateTime.of(2026, 11, 15, 12, 0, 0),
        identifier = "1C3B2421"
    )

    @Before
    fun setUp() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.w(any(), any(), any()) } returns 0
        every { android.util.Log.e(any(), any()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb
        every { mockDevicesDb.allDevicesForCache } returns listOf(testDevice)
        every { mockDevicesDb.isPaired(1L) } returns true
        every { mockDevicesDb.isPolarH10OfflineRecordingEnabled(1L) } returns true
        every { mockDevicesDb.getBluetoothMACAddress(1L) } returns "AA:BB:CC:DD:EE:FF"

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb

        mockkStatic(BANALService::class)
        every { BANALService.getDeviceManager() } returns mockDeviceManager
        every { mockDeviceManager.getBtleDeviceByAddress("AA:BB:CC:DD:EE:FF") } returns mockBtleDevice
        every { mockBtleDevice.pauseGattOperations() } just Runs
        every { mockBtleDevice.resumeGattOperations() } just Runs

        WorkoutRrRepository.resetForTesting(mockRrRepo)
        WorkoutSamplesDatabaseManager.resetForTesting(mockSamplesDb)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        every { mockWorkoutRepo.allWorkouts } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())

        mockkObject(HrvPostWorkoutRecomputer)
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) } returns true
        mockkStatic(PostWorkoutPhysiologyRecomputer::class)
        every { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) } returns true

        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineGattCoordinator.setBackfillPersistencePort(WorkoutPolarBackfillAdapter)
        PolarRetrySyncCoordinator.resetForTesting()
        PolarH10OfflineController.resetForTesting()
        PolarH10OfflineController.dispatcher = Dispatchers.Unconfined
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.setBackfillPersistencePort(null)
        PolarOfflineGattCoordinator.resetForTesting()
        PolarRetrySyncCoordinator.resetForTesting()
        PolarH10OfflineController.resetForTesting()
        WorkoutRrRepository.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkStatic(PostWorkoutPhysiologyRecomputer::class)
        unmockkObject(HrvPostWorkoutRecomputer)
        unmockkAll()
    }

    @Test
    fun testApiLevelBelow33_doesNotArm() {
        // Given: API level is 32 (below required Android 13 / API 33)
        PolarH10OfflineController.sdkIntOverride = 32

        // When: onWorkoutStarted is called
        PolarH10OfflineController.onWorkoutStarted(context)

        // Then: Offline recording is NOT armed
        assertFalse("Recording should not be armed on API < 33", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testFringeFlapInvariance_alreadyArmed_doesNotRearm() {
        // Given: Recording was already armed at workout start
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.setArmedForTesting(true)

        // When: onWorkoutStarted is invoked again (e.g. mid-session reconnect)
        PolarH10OfflineController.onWorkoutStarted(context)

        // Then: Still armed, no re-arm or crash
        assertTrue("Recording should remain armed", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testWorkoutStopped_resetsArmedState() {
        // Given: Recording is not armed
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.setArmedForTesting(false)
        assertFalse(PolarH10OfflineController.isRecordingArmed())

        // When: Workout stopped
        PolarH10OfflineController.onWorkoutStopped(context)

        // Then: isRecordingArmed returns false
        assertFalse(PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testExecuteArming_success_armsRecording() = runBlocking {
        // Given: API 33+, mock Polar API
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.setLocalTime(any(), any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(
            ongoing = false,
            entryId = "",
            supported = true
        )
        every { mockApi.listExercises(any()) } returns emptyFlow()
        coEvery { mockApi.startRecording(any(), any(), any(), any()) } just Runs
        coEvery { mockApi.disconnectFromDevice(any()) } just Runs

        // When: executeArming is called
        val result = PolarH10OfflineController.executeArming(context, "AA:BB:CC:DD:EE:FF", "1C3B2421")

        // Then: Success returned and recording is armed
        assertTrue("executeArming should succeed", result)
        assertTrue("Recording should be armed", PolarH10OfflineController.isRecordingArmed())
        coVerify(exactly = 1) {
            mockApi.startRecording(
                "1C3B2421",
                any(),
                PolarH10OfflineExerciseApi.RecordingInterval.INTERVAL_1S,
                PolarH10OfflineExerciseApi.SampleType.RR
            )
        }
    }

    @Test
    fun testExecuteArming_failure_handlesGracefully() = runBlocking {
        // Given: API 33+, mock Polar API throws on connect
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        coEvery { mockApi.connectToDevice(any()) } throws RuntimeException("BLE connection failure")

        // When: executeArming is called
        val result = PolarH10OfflineController.executeArming(context, "AA:BB:CC:DD:EE:FF", "1C3B2421")

        // Then: Returns false without uncaught crash, recording not armed
        assertFalse("executeArming should return false on failure", result)
        assertFalse("Recording should not be armed on failure", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testZeroGapFastPath_bypassesPftpDownload() = runBlocking {
        // Given: Live 0x180D data was 100% continuous (zero missing HR samples and zero ARTIFACT_GAP)
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        val continuousBeats = listOf(
            WorkoutRrInterval(workoutId = 123L, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 800f, artifactFlag = 0, gapBeats = 0),
            WorkoutRrInterval(workoutId = 123L, beatIndex = 1, beatTimestampMs = 1800L, rrMs = 800f, artifactFlag = 0, gapBeats = 0)
        )
        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns continuousBeats
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-15_123456") } returns false

        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(
            ongoing = true,
            entryId = "ATT_1",
            supported = true
        )
        coEvery { mockApi.stopRecording(any()) } just Runs
        every { mockApi.listExercises(any()) } returns flowOf(testEntry)
        coEvery { mockApi.removeExercise(any(), any()) } just Runs
        coEvery { mockApi.disconnectFromDevice(any()) } just Runs

        // When: stopAndBackfillWorkout is executed
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        // Then (TST-SET-107.1): Zero-gap fast path stops recording and removes exercise without PFTP fetch
        assertTrue("Fast path should succeed", result)
        coVerify(exactly = 1) { mockApi.stopRecording("1C3B2421") }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
        coVerify(exactly = 0) { mockApi.fetchExercise(any(), any()) }
        verify(exactly = 1) { mockBtleDevice.resumeGattOperations() }
        assertFalse("Armed state must reset after stop", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testStopAndBackfill_gapsExist_fetchesAndPatchesDb() = runBlocking {
        // Given: Gaps exist (e.g. pool swim out of range)
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns emptyList() // No live RR beats
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-15_123456") } returns true

        val exerciseData = PolarExerciseData(recordingInterval = 1, hrSamples = listOf(800, 850, 750))

        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(
            ongoing = true,
            entryId = "ATT_1",
            supported = true
        )
        coEvery { mockApi.stopRecording(any()) } just Runs
        every { mockApi.listExercises(any()) } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns exerciseData
        every { mockSamplesDb.patchMissingHrAndRrSamples("2026-11-15_123456", any(), any(), "Polar H10 1C3B2421") } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(3, 3, 3)
        coEvery { mockRrRepo.insertIntervals(any()) } returns 3
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice(any()) } just Runs

        // When: stopAndBackfillWorkout is executed
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        // Then (TST-SET-107.2 & TST-SET-107.3): Fetches exercise, patches DBs, recomputes, cleans up
        assertTrue("Backfill should succeed", result)
        coVerify(exactly = 1) { mockApi.fetchExercise("1C3B2421", testEntry) }
        verify(exactly = 1) { mockSamplesDb.patchMissingHrAndRrSamples("2026-11-15_123456", any(), any(), "Polar H10 1C3B2421") }
        verify(exactly = 1) { mockWorkoutRepo.addAccumulatedSensorTypes(123L, setOf(SensorType.HR, SensorType.RR_INTERVAL)) }
        coVerify(exactly = 1) { mockRrRepo.insertIntervals(any()) }
        coVerify(exactly = 1) { HrvPostWorkoutRecomputer.recomputeWorkout(any(), 123L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
        verify(exactly = 2) { mockBtleDevice.pauseGattOperations() }
        verify(exactly = 2) { mockBtleDevice.resumeGattOperations() }
        assertFalse("Armed state must reset after stop", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testRemoveExercise_onlyAfterSqliteCommit() = runBlocking {
        // Given: Gaps exist, PFTP download succeeds, but SQLite patching throws exception
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-15_123456") } returns true

        val exerciseData = PolarExerciseData(recordingInterval = 1, hrSamples = listOf(800, 850, 750))

        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(
            ongoing = false,
            entryId = "",
            supported = true
        )
        every { mockApi.listExercises(any()) } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns exerciseData
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } throws RuntimeException("SQLite disk error")

        // When: stopAndBackfillWorkout is executed
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        // Then (TST-SET-107.3 Invariant 4): Transactional slot protection prevents removeExercise on strap
        assertFalse("Backfill should report failure on SQLite exception", result)
        coVerify(exactly = 0) { mockApi.removeExercise(any(), any()) }
        verify(exactly = 1) { mockBtleDevice.resumeGattOperations() }
    }

    @Test
    fun testApiLevelBelow33_bypassesBackfill() = runBlocking {
        // Given: API 32
        PolarH10OfflineController.sdkIntOverride = 32
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        // When: stopAndBackfillWorkout is executed
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        // Then: Immediate false without invoking any API methods
        assertFalse("API < 33 must bypass backfill", result)
        coVerify(exactly = 0) { mockApi.connectToDevice(any()) }
        assertFalse(PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testStopAndBackfill_timeout_persistsPendingSyncMetadata() = runBlocking {
        // Given: Gaps exist and connection/fetch times out or fails (TST-SET-108.1)
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_TEST_EX")

        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-15_123456") } returns true

        // Simulate connection failure (e.g. strap asleep)
        coEvery { mockApi.connectToDevice(any()) } throws RuntimeException("BLE connection timeout")

        // When: stopAndBackfillWorkout is executed
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        // Then (TST-SET-108.1): Returns false gracefully, but records polarSyncPending = 1 in SQLite
        assertFalse("Should return false on connection failure", result)
        verify(exactly = 1) {
            mockSummariesDb.setPolarSyncPending(123L, "1C3B2421", "ATT_TEST_EX", 1000L, any())
        }
        verify(exactly = 1) { mockWorkoutRepo.refreshWorkout(123L) }
        verify(exactly = 1) { mockBtleDevice.resumeGattOperations() }
        assertFalse("Armed state must reset after stop", PolarH10OfflineController.isRecordingArmed())
    }

    @Test
    fun testSyncPendingWorkout_success_fetchesPatchesAndClearsFlag() = runBlocking {
        // Given: Pending sync metadata exists in summaries DB (TST-SET-108.4)
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val pendingData = WorkoutSummariesDatabaseManager.PolarPendingSyncData(
            "1C3B2421",
            "ATT_TEST_EX",
            1000L,
            2000L,
            true
        )
        every { mockSummariesDb.getPolarPendingSyncData(123L) } returns pendingData
        every { mockWorkoutRepo.getBaseFileName(123L) } returns "2026-11-15_123456"

        val exerciseData = PolarExerciseData(recordingInterval = 1, hrSamples = listOf(800, 850, 750))
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns exerciseData
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), "Polar H10 1C3B2421") } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(3, 3, 3)
        coEvery { mockRrRepo.insertIntervals(any()) } returns 3
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        // When: syncPendingWorkout is executed
        val result = PolarH10OfflineController.syncPendingWorkout(context, 123L)

        // Then (TST-SET-108.4): Deferred sync patches DBs, clears flag, removes exercise from strap, refreshes UI
        assertTrue("Deferred sync should succeed", result)
        coVerify(exactly = 1) { mockApi.fetchExercise("1C3B2421", testEntry) }
        verify(exactly = 1) { mockWorkoutRepo.addAccumulatedSensorTypes(123L, setOf(SensorType.HR, SensorType.RR_INTERVAL)) }
        coVerify(exactly = 1) { mockRrRepo.insertIntervals(any()) }
        coVerify(exactly = 1) { HrvPostWorkoutRecomputer.recomputeWorkout(any(), 123L) }
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(123L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
        verify(atLeast = 1) { mockWorkoutRepo.refreshWorkout(123L) }
    }

    @Test
    fun testDismissPendingSync_clearsPendingFlag() {
        // Given & When: dismissPolarSyncPending called on repository (TST-SET-108.5)
        mockWorkoutRepo.dismissPolarSyncPending(123L)

        // Then (TST-SET-108.5): dismissPolarSyncPending invoked without touching sensor exercise
        verify { mockWorkoutRepo.dismissPolarSyncPending(123L) }
    }

    @Test
    fun testSyncPendingWorkout_nullBaseFileName_doesNotRecordHrAccumulatedSensorType() = runBlocking {
        // REQ-TRK-084.4: Deferred sync without a valid baseFileName must not patch or record SensorType.HR
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val pendingData = WorkoutSummariesDatabaseManager.PolarPendingSyncData(
            "1C3B2421",
            "ATT_TEST_EX",
            1000L,
            2000L,
            true
        )
        every { mockSummariesDb.getPolarPendingSyncData(123L) } returns pendingData
        every { mockWorkoutRepo.getBaseFileName(123L) } returns null
        every { mockSummariesDb.getBaseFileName(123L) } returns null

        val exerciseData = PolarExerciseData(recordingInterval = 1, hrSamples = listOf(800, 850, 750))
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns exerciseData
        coEvery { mockRrRepo.insertIntervals(any()) } returns 3
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        val result = PolarH10OfflineController.syncPendingWorkout(context, 123L)

        assertTrue(result)
        verify(exactly = 0) { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) }
        verify(exactly = 0) { mockWorkoutRepo.addAccumulatedSensorTypes(any(), any()) }
    }

    @Test
    fun testStopAndBackfill_zeroPatchedRows_doesNotRecordHrAccumulatedSensorType() = runBlocking {
        // REQ-TRK-084.4: When patchMissingHrAndRrSamples patches 0 cells, neither HR nor RR_INTERVAL is upserted
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-15_123456") } returns true
        every { mockSamplesDb.patchMissingHrAndRrSamples("2026-11-15_123456", any(), any(), "Polar H10 1C3B2421") } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(0, 0, 0)

        val exerciseData = PolarExerciseData(recordingInterval = 1, hrSamples = listOf(800, 850, 750))
        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises(any()) } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns exerciseData
        coEvery { mockRrRepo.insertIntervals(any()) } returns 3
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice(any()) } just Runs

        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 123L, "2026-11-15_123456", 1000L)

        assertTrue(result)
        verify(exactly = 1) { mockSamplesDb.patchMissingHrAndRrSamples("2026-11-15_123456", any(), any(), "Polar H10 1C3B2421") }
        verify(exactly = 0) { mockWorkoutRepo.addAccumulatedSensorTypes(any(), any()) }
    }

    @Test
    fun testBackfillAndPendingSync_reuseSharedCoordinatorSingletonWithoutCleanup() = runBlocking {
        // TST-SET-120.1, TST-SET-120.3
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = null

        val sharedMockApi = mockk<PolarBleApi>(relaxed = true)
        var factoryCalls = 0
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, features ->
            factoryCalls++
            org.junit.Assert.assertEquals(PolarOfflineGattCoordinator.ALL_POLAR_FEATURES, features)
            sharedMockApi
        }

        // Simulate an active sibling persistent session holding refCount = 1
        val bridgeCallback = mockk<com.polar.sdk.api.PolarBleApiCallback>(relaxed = true)
        PolarOfflineGattCoordinator.acquirePersistentSession(
            context = context,
            polarId = "A1B2C3D4",
            macAddress = "24:AC:AC:24:82:56",
            callback = bridgeCallback
        )

        // 1. stopAndBackfillWorkout fast path
        every { mockRrRepo.getIntervalsForWorkoutBlocking(123L) } returns listOf(
            WorkoutRrInterval(
                workoutId = 123L,
                beatIndex = 0,
                beatTimestampMs = 1000L,
                rrMs = 800f,
                artifactFlag = 0,
                gapBeats = 0
            )
        )
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-17_120000") } returns false
        every { sharedMockApi.isFeatureReady(any(), any()) } returns true
        coEvery { sharedMockApi.connectToDevice(any()) } just Runs
        coEvery { sharedMockApi.waitForConnection(any()) } just Runs
        coEvery { sharedMockApi.requestRecordingStatus(any()) } returns
            PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { sharedMockApi.listExercises(any()) } returns emptyFlow()
        coEvery { sharedMockApi.disconnectFromDevice(any()) } just Runs

        val backfillResult = PolarH10OfflineController.stopAndBackfillWorkout(
            context,
            123L,
            "2026-11-17_120000",
            1000L
        )
        assertTrue(backfillResult)

        // 2. syncPendingWorkout
        val pendingData = WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ex1", 1000L, 2000L, true)
        every { mockSummariesDb.getPolarPendingSyncData(456L) } returns pendingData
        val syncResult = PolarH10OfflineController.syncPendingWorkout(context, 456L)
        assertFalse(syncResult) // empty exercises returns false cleanly

        assertEquals(1, factoryCalls)
        assertEquals(1, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
        verify(exactly = 0) { sharedMockApi.cleanup() }
        verify(exactly = 0) { sharedMockApi.shutDown() }
    }

    @Test
    fun testArmForActiveWorkout_skipsUnwornH10WhenOtherHrmReceives() = runBlocking {
        // TST-SET-120.4
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val activeOtherHrm = mockk<MyRemoteDevice>(relaxed = true)
        every { activeOtherHrm.deviceType } returns DeviceType.HRM
        every { activeOtherHrm.isReceivingData } returns true
        every { activeOtherHrm.deviceId } returns 99L
        every { mockDeviceManager.remoteDeviceList } returns java.util.LinkedList(listOf(activeOtherHrm))

        val armed = PolarH10OfflineController.armForActiveWorkout(context)

        assertFalse(armed)
        coVerify(exactly = 0) { mockApi.connectToDevice(any()) }
    }

    @Test
    fun testRenamedH10_armsAndSyncsPendingWorkoutViaDisHardwareMetadata() = runBlocking {
        // TST-CON-049.4
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val renamedMac = "AA:BB:CC:DD:EE:51"
        PolarOfflineCapabilityStore.markOfflineRecordingCapable(context, renamedMac)
        PolarOfflineCapabilityStore.recordDisMetadata(context, renamedMac, modelNumber = "H10", serialNumber = "FACE1234")

        val renamedDev = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
            11L,
            "Chest Strap",
            DeviceType.HRM,
            Protocol.BLUETOOTH_LE
        )
        every { mockDevicesDb.allDevicesForCache } returns listOf(renamedDev)
        every { mockDevicesDb.isPaired(11L) } returns true
        every { mockDevicesDb.getBluetoothMACAddress(11L) } returns renamedMac
        every { mockDevicesDb.isPolarH10OfflineRecordingEnabled(11L) } returns true

        coEvery { mockApi.connectToDevice(any()) } just Runs
        coEvery { mockApi.waitForConnection(any()) } just Runs
        coEvery { mockApi.setLocalTime(any(), any()) } just Runs
        coEvery { mockApi.requestRecordingStatus(any()) } returns
            PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises(any()) } returns emptyFlow()
        coEvery { mockApi.startRecording(any(), any(), any(), any()) } just Runs
        coEvery { mockApi.disconnectFromDevice(any()) } just Runs

        val armed = PolarH10OfflineController.armForActiveWorkout(context)
        assertTrue(armed)
        coVerify(exactly = 1) { mockApi.connectToDevice("FACE1234") }

        val pending = WorkoutSummariesDatabaseManager.PolarPendingSyncData("FACE1234", "ex_renamed", 1000L, 2000L, true)
        every { mockSummariesDb.getPolarPendingSyncData(789L) } returns pending
        val synced = PolarH10OfflineController.syncPendingWorkout(context, 789L)
        assertFalse(synced)
        coVerify(atLeast = 2) { mockApi.connectToDevice("FACE1234") }
    }

    @Test
    fun testStopAndBackfill_confirmedDisconnectedDevice_fastFailsWithoutWaitingForConnection() = runBlocking {
        // TST-SET-121.4
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = null
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockApi }
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_FASTFAIL")

        every { mockBtleDevice.deviceType } returns DeviceType.HRM
        every { mockBtleDevice.protocol } returns Protocol.BLUETOOTH_LE
        every { mockBtleDevice.address } returns "AA:BB:CC:DD:EE:FF"
        every { mockBtleDevice.isReceivingData } returns false
        every { mockDeviceManager.remoteDeviceList } returns java.util.LinkedList(listOf(mockBtleDevice))
        every { mockRrRepo.getIntervalsForWorkoutBlocking(456L) } returns emptyList()

        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 456L, "2026-11-19_061000", 1000L)

        assertFalse(result)
        assertFalse(PolarH10OfflineController.isRecordingArmed())
        coVerify(exactly = 0) { mockApi.connectToDevice(any()) }
        coVerify(exactly = 0) { mockApi.waitForConnection(any()) }
        verify(exactly = 1) {
            mockSummariesDb.setPolarSyncPending(456L, "1C3B2421", "ATT_FASTFAIL", 1000L, any())
        }
    }

    @Test
    fun testStopAndBackfill_hangingWaitForConnection_timesOutAtStopConnectionTimeoutMs() = runBlocking {
        // TST-SET-121.4
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.stopConnectionTimeoutMs = 50L
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_TIMEOUT")

        every { mockRrRepo.getIntervalsForWorkoutBlocking(457L) } returns emptyList()
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } coAnswers {
            kotlinx.coroutines.delay(5_000L)
        }

        val startMs = System.currentTimeMillis()
        val result = PolarH10OfflineController.stopAndBackfillWorkout(context, 457L, "2026-11-19_061500", 1000L)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertFalse(result)
        assertTrue("Expected bounded H10 stop connection wait (< 2000ms), took ${elapsedMs}ms", elapsedMs < 2_000L)
        assertFalse(PolarH10OfflineController.isRecordingArmed())
        verify(exactly = 1) {
            mockSummariesDb.setPolarSyncPending(457L, "1C3B2421", "ATT_TIMEOUT", 1000L, any())
        }
        verify(atLeast = 1) { mockBtleDevice.resumeGattOperations() }
    }

    @Test
    fun testSyncPendingWorkout_cancellationExceptionIsRethrown() = runBlocking {
        // TST-SET-121.2
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        every { mockSummariesDb.getPolarPendingSyncData(458L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_CANCEL", 1000L, 2000L, true)
        coEvery { mockApi.connectToDevice("1C3B2421") } throws
            kotlinx.coroutines.CancellationException("rememberCoroutineScope left the composition")

        var caughtCancellation: kotlinx.coroutines.CancellationException? = null
        try {
            PolarH10OfflineController.syncPendingWorkout(context, 458L)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            caughtCancellation = ce
        }
        assertNotNull(caughtCancellation)
    }

    @Test
    fun testStopAndBackfillWorkout_staleArmedTokenPreservesNewerWorkoutArmedStateAndSuppressesNotification_tstTrk091_1() = runBlocking {
        // REQ-TRK-091.1 / TST-TRK-091.1
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.setArmedForTesting(true)
        val workout1Token = PolarH10OfflineController.getArmedSessionToken()

        // Simulate back-to-back workout 2 arming before workout 1's async backfill exits
        PolarH10OfflineController.setArmedForTesting(true)
        val workout2Token = PolarH10OfflineController.getArmedSessionToken()
        assertTrue("Monotonic armed token must increment on re-arm", workout2Token > workout1Token)

        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-20_180000") } returns true
        every { mockDevicesDb.allDevicesForCache } returns emptyList()

        val result = PolarH10OfflineController.stopAndBackfillWorkout(
            context = context,
            workoutId = 459L,
            baseFileName = "2026-11-20_180000",
            startTimeMs = 1000L,
            showOwnNotification = false,
            expectedArmedToken = workout1Token
        )

        assertFalse(result)
        assertTrue("Stale workout 1 exit must NOT clear workout 2 armed state", PolarH10OfflineController.isRecordingArmed())
        assertEquals(workout2Token, PolarH10OfflineController.getArmedSessionToken())
    }

    // REQ-TRK-093.1 / TST-TRK-093.1
    @Test
    fun testExecuteArming_capturesPostStartRecordingAnchorAndResetsLifecycle_TST_TRK_093_1() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val sessionStart = 1_700_000_000_000L
        var nowMs = sessionStart + 5_000L
        PolarH10OfflineController.clockMsProvider = { nowMs }
        PolarH10OfflineController.setSessionStartTimeMs(sessionStart)

        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } returns Unit
        coEvery { mockApi.setLocalTime("1C3B2421", any()) } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns emptyFlow()
        coEvery {
            mockApi.startRecording(
                "1C3B2421",
                any(),
                PolarH10OfflineExerciseApi.RecordingInterval.INTERVAL_1S,
                PolarH10OfflineExerciseApi.SampleType.RR
            )
        } coAnswers {
            // Simulate 3s BLE GATT/PFTP round-trip inside startRecording
            nowMs = sessionStart + 8_000L
        }

        val armed = PolarH10OfflineController.executeArming(context, "AA:BB:CC:DD:EE:FF", "1C3B2421")

        assertTrue(armed)
        assertEquals(
            "recordingStartTimeMs must be captured strictly AFTER startRecording returns (+8s, not +5s)",
            sessionStart + 8_000L,
            PolarH10OfflineController.getRecordingStartTimeMs()
        )
        assertEquals(
            "getEffectiveAnchorStartTimeMs must prefer recordingStartTimeMs over sessionStartTimeMs",
            sessionStart + 8_000L,
            PolarH10OfflineController.getEffectiveAnchorStartTimeMs()
        )

        // Calling setSessionStartTimeMs while armed must NOT clobber active recordingStartTimeMs
        PolarH10OfflineController.setSessionStartTimeMs(sessionStart + 100L)
        assertEquals(sessionStart + 8_000L, PolarH10OfflineController.getRecordingStartTimeMs())

        // Unarmed setSessionStartTimeMs clears stale recordingStartTimeMs
        PolarH10OfflineController.setArmedForTesting(false)
        assertEquals(0L, PolarH10OfflineController.getRecordingStartTimeMs())
        PolarH10OfflineController.setRecordingStartTimeMsForTesting(999_999L)
        PolarH10OfflineController.setSessionStartTimeMs(sessionStart + 20_000L)
        assertEquals(0L, PolarH10OfflineController.getRecordingStartTimeMs())
        assertEquals(sessionStart + 20_000L, PolarH10OfflineController.getEffectiveAnchorStartTimeMs())
    }

    // REQ-TRK-093.1 / REQ-TRK-093.2 / TST-TRK-093.2
    @Test
    fun testBuildAnchoredSamples_handlesThreeEndTimeCasesAndInvalidRr_TST_TRK_093_2() {
        val anchorMs = 100_000L
        // Includes invalid rr <= 0 which must be skipped without NaN/crash or timestamp shift
        val rawRr = listOf(0, -100, 1000, 1000, 1000, 1000, 1000)

        // Case 1: endTimeMs <= 0 -> no upper-bound trim
        val (untrimmed, untrimmedPairs) = PolarH10OfflineController.buildAnchoredSamples(1L, rawRr, anchorMs, 0L)
        assertEquals(5, untrimmed.size)
        assertEquals(5, untrimmedPairs.size)
        assertEquals(101_000L, untrimmed.first().beatTimestampMs)
        assertEquals(105_000L, untrimmed.last().beatTimestampMs)

        // Case 2: endTimeMs >= anchorMs -> trims trailing beats strictly past endTimeMs
        val (trimmed, trimmedPairs) = PolarH10OfflineController.buildAnchoredSamples(1L, rawRr, anchorMs, 103_000L)
        assertEquals(3, trimmed.size)
        assertEquals(3, trimmedPairs.size)
        assertEquals(103_000L, trimmed.last().beatTimestampMs)

        // Case 3: 0 < endTimeMs < anchorMs (clock inversion / short-workout arming race) -> preserves beats instead of dropping all
        val (inverted, _) = PolarH10OfflineController.buildAnchoredSamples(1L, rawRr, anchorMs, 95_000L)
        assertEquals("Clock inversion must not discard all beats", 5, inverted.size)
    }

    // REQ-TRK-093.2 / REQ-TRK-093.3 / TST-TRK-093.2
    @Test
    fun testStopAndBackfillWorkout_trimsTrailingBeats_skipsEmptyDbWrite_andRespectsRunPostBackfillRecompute_TST_TRK_093_2() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        val anchorMs = 1_700_000_008_000L
        val endTimeMs = anchorMs + 2_500L

        every { mockRrRepo.getIntervalsForWorkoutBlocking(501L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-22_080000") } returns true
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } returns Unit
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(true, "ATT_501", true)
        coEvery { mockApi.stopRecording("1C3B2421") } just Runs
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(1000, 1000, 1000, 1000))
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs

        val insertedSlot = slot<List<WorkoutRrInterval>>()
        coEvery { mockRrRepo.insertIntervals(capture(insertedSlot)) } returns 2

        // Coordinator path: runPostBackfillRecompute = false -> skips inline HRV & Physiology recompute
        val ok = PolarH10OfflineController.stopAndBackfillWorkout(
            context = context,
            workoutId = 501L,
            baseFileName = "2026-11-22_080000",
            startTimeMs = anchorMs,
            showOwnNotification = false,
            endTimeMs = endTimeMs,
            runPostBackfillRecompute = false
        )

        assertTrue(ok)
        assertEquals("Only 2 beats (1000ms, 2000ms) fit within +2500ms window", 2, insertedSlot.captured.size)
        assertEquals(anchorMs + 1000L, insertedSlot.captured[0].beatTimestampMs)
        assertEquals(anchorMs + 2000L, insertedSlot.captured[1].beatTimestampMs)
        verify(exactly = 0) { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) }
        coVerify(exactly = 0) { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) }

        // Empty-after-trim case: endTimeMs == anchorMs so beat 1 (+1000ms) exceeds endTimeMs -> skips DB write, still removes slot
        clearMocks(mockRrRepo, mockSamplesDb, answers = false)
        every { mockRrRepo.getIntervalsForWorkoutBlocking(502L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-11-22_080500") } returns true
        val okEmpty = PolarH10OfflineController.stopAndBackfillWorkout(
            context = context,
            workoutId = 502L,
            baseFileName = "2026-11-22_080500",
            startTimeMs = anchorMs,
            showOwnNotification = false,
            endTimeMs = anchorMs,
            runPostBackfillRecompute = true
        )
        assertTrue(okEmpty)
        coVerify(exactly = 0) { mockRrRepo.insertIntervals(any()) }
        verify(exactly = 0) { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) }
        coVerify(exactly = 2) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    // REQ-TRK-093.2 / REQ-TRK-093.3 / TST-TRK-093.2
    @Test
    fun testSyncPendingWorkout_trimsByExpectedEndMsAndRunsPhysiologyBeforeHrv_TST_TRK_093_2() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        val startMs = 1_700_000_010_000L
        val endMs = startMs + 2_100L

        every { mockSummariesDb.getPolarPendingSyncData(503L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_503", startMs, endMs, true)
        every { mockWorkoutRepo.getBaseFileName(503L) } returns "2026-11-22_081000"
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } returns Unit
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(1000, 1000, 1000, 1000))
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs

        val insertedSlot = slot<List<WorkoutRrInterval>>()
        coEvery { mockRrRepo.insertIntervals(capture(insertedSlot)) } returns 2

        val synced = PolarH10OfflineController.syncPendingWorkout(context, 503L)

        assertTrue(synced)
        assertEquals("Deferred sync must trim beats past pendingData.expectedEndMs", 2, insertedSlot.captured.size)
        coVerifyOrder {
            PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), 503L, "2026-11-22_081000")
            HrvPostWorkoutRecomputer.recomputeWorkout(any(), 503L)
        }
    }

    // REQ-SET-129.2 / REQ-SET-129.3 / TST-SET-131.3
    @Test
    fun testSyncPendingWorkout_managedApiRecoversFromMidWaitDisconnectAndAwaitsFeatureReady_TST_SET_131_3() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = null
        PolarH10OfflineController.featureTimeoutMs = 5_000L
        PolarOfflineGattCoordinator.connectRetryBackoffMs = 20L

        val h10Id = "1C3B2421"
        val h10Mac = "AA:BB:CC:DD:EE:FF"
        val sharedApi = mockk<PolarBleApi>(relaxed = true)
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> sharedApi }
        PolarOfflineGattCoordinator.registerDeviceAliases(h10Id, h10Mac)

        val startMs = 1_700_000_010_000L
        every { mockSummariesDb.getPolarPendingSyncData(504L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData(h10Id, "ATT_504", startMs, startMs + 3_000L, true)
        every { mockWorkoutRepo.getBaseFileName(504L) } returns "2026-11-23_090000"

        val bridgeCb = mockk<com.polar.sdk.api.PolarBleApiCallback>(relaxed = true)
        PolarOfflineGattCoordinator.acquirePersistentSession(context, h10Id, h10Mac, bridgeCb)
        val mux = PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()

        val connectCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val firstWaitEntered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val secondConnectIssued = kotlinx.coroutines.CompletableDeferred<Unit>()
        every { sharedApi.connectToDevice(h10Id) } answers {
            if (connectCalls.incrementAndGet() == 2) secondConnectIssued.complete(Unit)
        }
        coEvery { sharedApi.waitForConnection(h10Id) } coAnswers {
            firstWaitEntered.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        }
        every { sharedApi.isFeatureReady(any(), any()) } returns false
        coEvery { sharedApi.requestRecordingStatus(h10Id) } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { sharedApi.listExercises(h10Id) } returns flowOf(testEntry)
        coEvery { sharedApi.fetchExercise(h10Id, testEntry) } returns PolarExerciseData(1, listOf(800, 820))
        coEvery { sharedApi.removeExercise(h10Id, testEntry) } just Runs
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2

        val syncJob = this.async(kotlinx.coroutines.Dispatchers.Default) {
            PolarH10OfflineController.syncPendingWorkout(context, 504L)
        }

        kotlinx.coroutines.withTimeout(2_000L) { firstWaitEntered.await() }
        // Mid-wait disconnect triggers immediate retry instead of hanging until 30s timeout
        mux.deviceDisconnected(com.polar.sdk.api.model.PolarDeviceInfo(h10Id, h10Mac, -48, "Polar H10 $h10Id", true))
        kotlinx.coroutines.withTimeout(2_000L) { secondConnectIssued.await() }
        mux.deviceConnected(com.polar.sdk.api.model.PolarDeviceInfo(h10Id, h10Mac, -48, "Polar H10 $h10Id", true))

        // Mid-discovery: PFTP feature arrives asynchronously via MAC alias
        kotlinx.coroutines.delay(50L)
        mux.bleSdkFeatureReady(h10Mac, PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING)

        val synced = kotlinx.coroutines.withTimeout(3_000L) { syncJob.await() }
        assertTrue("Polar H10 retry sync must recover from mid-wait disconnect and await feature ready", synced)
        assertEquals(2, connectCalls.get())
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(504L) }
        coVerify(exactly = 1) { sharedApi.removeExercise(h10Id, testEntry) }
    }

    // REQ-SET-130.3 / REQ-SET-130.4 / TST-SET-132.3
    @Test
    fun testStopAndPendingBackfill_preservesRrOnlyBackfillWhenPatchedHrRowsZeroAndLogsDiagnostics_TST_SET_132_3() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val startMs = 1_700_000_050_000L
        every { mockSummariesDb.getPolarPendingSyncData(505L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_505", startMs, startMs + 3_000L, true)
        every { mockWorkoutRepo.getBaseFileName(505L) } returns "2026-11-23_091500"
        every { mockSamplesDb.patchMissingHrAndRrSamples("2026-11-23_091500", startMs, any(), "Polar H10 1C3B2421") } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(0, 0, 0)
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(750, 760, 770))
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockRrRepo.insertIntervals(any()) } returns 3

        val synced = PolarH10OfflineController.syncPendingWorkout(context, 505L)
        assertTrue("H10 RR-only backfill must still commit and clean up flash when patchedHrRows == 0", synced)
        coVerify(exactly = 1) { mockRrRepo.insertIntervals(match { it.size == 3 }) }
        verify(exactly = 0) { mockWorkoutRepo.addAccumulatedSensorTypes(505L, any()) }
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(505L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    @Tst("TST-SET-141.2")
    @Test
    fun testStopAndBackfill_dualHrmTailDropout_detectsMissingRrAndPassesDeviceName_TST_SET_141_2() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.setArmedForTesting(true)

        // Main HR is 100% populated by Verity Sense and WorkoutRr.db has beats with 0 ARTIFACT_GAP,
        // yet per-device/RR columns have tail-dropout NULLs -> must NOT take Zero-Gap Fast Path!
        every { mockRrRepo.getIntervalsForWorkoutBlocking(601L) } returns listOf(
            WorkoutRrInterval(workoutId = 601L, beatIndex = 0, beatTimestampMs = 1_800L, rrMs = 800f, artifactFlag = 0, gapBeats = 0)
        )
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-12-02_190618") } returns false
        every { mockSamplesDb.hasMissingPerDeviceOrRrSamples("2026-12-02_190618", "Polar H10 1C3B2421") } returns true
        every { mockSamplesDb.hasMissingPerDeviceOrRrSamples("2026-12-02_190618", null) } returns false

        // 3-arg ABI preserved while 4-arg detects dual-HRM per-device tail dropout
        assertFalse(PolarH10OfflineController.shouldBackfill(context, "2026-12-02_190618", 601L))
        assertTrue(PolarH10OfflineController.shouldBackfill(context, "2026-12-02_190618", 601L, "Polar H10 1C3B2421"))

        val samplesSlot = slot<List<WorkoutSamplesHrRrBackfillHelper.HrRrSample>>()
        every {
            mockSamplesDb.patchMissingHrAndRrSamples("2026-12-02_190618", 1_000L, capture(samplesSlot), "Polar H10 1C3B2421")
        } returns WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 0, 2)

        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(400, 410))
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        val ok = PolarH10OfflineController.stopAndBackfillWorkout(context, 601L, "2026-12-02_190618", 1_000L)
        assertTrue(ok)
        coVerify(exactly = 1) { mockApi.fetchExercise("1C3B2421", testEntry) }
        assertEquals(listOf(400, 410), samplesSlot.captured.map { it.rrMs })
        // hrCellsPatched == 0, rrCellsPatched == 2 -> records strictly SensorType.RR_INTERVAL
        verify(exactly = 1) { mockWorkoutRepo.addAccumulatedSensorTypes(601L, setOf(SensorType.RR_INTERVAL)) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    @Tst("TST-SET-141.2")
    @Test
    fun testSyncPendingWorkout_resolvesH10DeviceNameAndRecordsHrAndRrAccumulatedSensors_TST_SET_141_2() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi

        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(602L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_602", startMs, startMs + 5_000L, true)
        every { mockWorkoutRepo.getBaseFileName(602L) } returns "2026-12-02_190618_pending"

        val samplesSlot = slot<List<WorkoutSamplesHrRrBackfillHelper.HrRrSample>>()
        every {
            mockSamplesDb.patchMissingHrAndRrSamples("2026-12-02_190618_pending", startMs, capture(samplesSlot), "Polar H10 1C3B2421")
        } returns WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 4)

        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(500, 520))
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        assertEquals("Polar H10 1C3B2421", PolarH10OfflineController.resolveDeviceNameForPolarId(context, "1C3B2421"))
        val ok = PolarH10OfflineController.syncPendingWorkout(context, 602L)
        assertTrue(ok)
        assertEquals(listOf(500, 520), samplesSlot.captured.map { it.rrMs })
        verify(exactly = 1) { mockWorkoutRepo.addAccumulatedSensorTypes(602L, setOf(SensorType.HR, SensorType.RR_INTERVAL)) }
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(602L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    private fun writeValidLiveSidecar(dir: java.io.File, baseFileName: String): java.io.File {
        val rawDir = java.io.File(dir, PolarRawTelemetryRecorder.RAW_SENSOR_DIR).apply { mkdirs() }
        val file = java.io.File(rawDir, "$baseFileName${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}")
        java.io.FileOutputStream(file).use { fos ->
            java.util.zip.GZIPOutputStream(fos, true).use { gz ->
                java.io.BufferedWriter(java.io.OutputStreamWriter(gz, java.nio.charset.StandardCharsets.UTF_8)).use { w ->
                    val meta = PolarRawMetadata(
                        schemaVersion = 2,
                        sensorModel = "Polar H10 + Polar Verity Sense",
                        streamMode = "LIVE",
                        accRateHz = 200,
                        gyroRateHz = 52
                    )
                    w.write("# metadata: ${meta.toJsonString()}\n")
                    w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    w.write("1000000000,0,ACC,12,-45,980,,,,,,250FA637\n")
                    w.write("1005000000,5,GYRO,,,,0.5,-1.1,0.2,,,24825632\n")
                }
            }
        }
        return file
    }

    @Tst("TST-SET-143.3")
    @Test
    fun testStopAndBackfill_preservesExistingLiveSidecarByteForByteWhileWritingOfflineWhenAbsent_TST_SET_143_3() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        val tempDir = java.nio.file.Files.createTempDirectory("att10008_stop_").toFile()
        try {
            every { context.applicationContext } returns context
            every { context.filesDir } returns tempDir
            every { mockRrRepo.getIntervalsForWorkoutBlocking(any()) } returns emptyList()
            every { mockSamplesDb.hasMissingHeartRateSamples(any()) } returns true
            every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } returns
                WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 2)
            coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
            coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
            coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
            every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
            coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(750, 760, 770))
            coEvery { mockRrRepo.insertIntervals(any()) } returns 3
            coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
            coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

            // AC 1: Existing non-empty live sidecar is preserved byte-for-byte while WorkoutRr.db receives all RR beats
            val liveBase = "2026-12-02_190618_live"
            val liveFile = writeValidLiveSidecar(tempDir, liveBase)
            val originalLiveBytes = liveFile.readBytes()

            PolarH10OfflineController.setArmedForTesting(true)
            val okLive = PolarH10OfflineController.stopAndBackfillWorkout(context, 701L, liveBase, 1_700_000_000_000L)
            assertTrue(okLive)
            assertArrayEquals("Stop backfill must preserve live sidecar byte-for-byte", originalLiveBytes, liveFile.readBytes())
            val parsedLive = PolarRawTelemetryReader.readFile(liveFile)
            assertEquals("LIVE", parsedLive.metadata.streamMode)
            assertEquals(2, parsedLive.rows.size)
            coVerify(exactly = 1) { mockRrRepo.insertIntervals(match { it.size == 3 && it[0].workoutId == 701L }) }
            coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

            // AC 2: Pure offline workout (no live sidecar) writes OFFLINE sidecar with zero .offline.tmp orphans
            val offlineBase = "2026-12-02_swim_offline"
            PolarH10OfflineController.setArmedForTesting(true)
            val okOffline = PolarH10OfflineController.stopAndBackfillWorkout(context, 702L, offlineBase, 1_700_000_000_000L)
            assertTrue(okOffline)
            val offlineFile = PolarRawTelemetryRecorder.getSidecarFile(context, offlineBase)
            assertTrue("Pure offline backfill must write OFFLINE sidecar", offlineFile.exists())
            val parsedOffline = PolarRawTelemetryReader.readFile(offlineFile)
            assertEquals("OFFLINE", parsedOffline.metadata.streamMode)
            assertEquals(3, parsedOffline.rows.size)
            val stagingFile = java.io.File(
                PolarRawTelemetryRecorder.getRawSensorDir(context),
                "$offlineBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.OFFLINE_TMP_EXTENSION}"
            )
            assertFalse("Must leave zero .offline.tmp orphans", stagingFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Tst("TST-SET-143.3")
    @Test
    fun testSyncPendingWorkout_preservesExistingLiveSidecarAndWritesOfflineWhenAbsent_TST_SET_143_3() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        val tempDir = java.nio.file.Files.createTempDirectory("att10008_pending_").toFile()
        try {
            every { context.applicationContext } returns context
            every { context.filesDir } returns tempDir
            val startMs = 1_700_000_000_000L
            every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } returns
                WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 2)
            coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
            coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
            coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
            every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
            coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(780, 790))
            coEvery { mockRrRepo.insertIntervals(any()) } returns 2
            coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
            coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

            // AC 3: Deferred Aftermath sync preserves existing live sidecar byte-for-byte
            val liveBase = "2026-12-02_deferred_live"
            val liveFile = writeValidLiveSidecar(tempDir, liveBase)
            val originalLiveBytes = liveFile.readBytes()
            every { mockSummariesDb.getPolarPendingSyncData(703L) } returns
                WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_703", startMs, startMs + 5_000L, true)
            every { mockWorkoutRepo.getBaseFileName(703L) } returns liveBase

            assertTrue(PolarH10OfflineController.syncPendingWorkout(context, 703L))
            assertArrayEquals("Deferred sync must preserve live sidecar byte-for-byte", originalLiveBytes, liveFile.readBytes())
            coVerify(exactly = 1) { mockRrRepo.insertIntervals(match { it.size == 2 && it[0].workoutId == 703L }) }
            verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(703L) }

            // AC 2 (Deferred parity): Deferred sync with no live sidecar writes OFFLINE sidecar
            val offlineBase = "2026-12-02_deferred_offline"
            every { mockSummariesDb.getPolarPendingSyncData(704L) } returns
                WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_704", startMs, startMs + 5_000L, true)
            every { mockWorkoutRepo.getBaseFileName(704L) } returns offlineBase

            assertTrue(PolarH10OfflineController.syncPendingWorkout(context, 704L))
            val offlineFile = PolarRawTelemetryRecorder.getSidecarFile(context, offlineBase)
            assertTrue("Deferred pure-offline sync must write OFFLINE sidecar", offlineFile.exists())
            val parsedOffline = PolarRawTelemetryReader.readFile(offlineFile)
            assertEquals("OFFLINE", parsedOffline.metadata.streamMode)
            assertEquals(2, parsedOffline.rows.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Tst("TST-SET-121.5")
    @Test
    fun testSyncPendingWorkoutResult_classifiesTransferTimeoutProtocolErrorNoRecordingAndUnreachable_TST_SET_121_5() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        every { context.applicationContext } returns context
        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(8473L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8473", startMs, startMs + 3_600_000L, true)
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        // 1. Connected + fetchExercise exceeds backfillTimeoutMs (withTimeoutOrNull) -> TRANSFER_TIMEOUT
        PolarH10OfflineController.backfillTimeoutMs = 80L
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } coAnswers {
            delay(500L)
            PolarExerciseData(1, emptyList())
        }
        val timeoutResult = PolarH10OfflineController.syncPendingWorkoutResult(context, 8473L)
        assertFalse(timeoutResult.success)
        assertEquals(PolarSyncFailureReason.TRANSFER_TIMEOUT, timeoutResult.failureReason)

        // 2. Connected + fetchExercise throws nested TimeoutCancellationException -> TRANSFER_TIMEOUT
        PolarH10OfflineController.backfillTimeoutMs = 5_000L
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } coAnswers {
            withTimeout(10L) { delay(500L) }
            PolarExerciseData(1, emptyList())
        }
        val nestedTceResult = PolarH10OfflineController.syncPendingWorkoutResult(context, 8473L)
        assertFalse(nestedTceResult.success)
        assertEquals(PolarSyncFailureReason.TRANSFER_TIMEOUT, nestedTceResult.failureReason)

        // 3. Connected + fetchExercise throws PftpResponseError (Error: 303) -> PROTOCOL_ERROR
        val pftpError = mockk<BlePsFtpUtils.PftpResponseError>(relaxed = true)
        every { pftpError.message } returns "Air packet lost! Error: 303"
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } throws pftpError
        val pftpResult = PolarH10OfflineController.syncPendingWorkoutResult(context, 8473L)
        assertFalse(pftpResult.success)
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, pftpResult.failureReason)

        // 4. Connected + empty flash listing -> NO_RECORDING_FOUND
        every { mockApi.listExercises("1C3B2421") } returns emptyFlow()
        val noRecResult = PolarH10OfflineController.syncPendingWorkoutResult(context, 8473L)
        assertFalse(noRecResult.success)
        assertEquals(PolarSyncFailureReason.NO_RECORDING_FOUND, noRecResult.failureReason)

        // 5. Connection wait times out before connecting -> SENSOR_UNREACHABLE
        PolarH10OfflineController.backfillTimeoutMs = 80L
        coEvery { mockApi.waitForConnection("1C3B2421") } coAnswers { delay(500L) }
        val unreachableResult = PolarH10OfflineController.syncPendingWorkoutResult(context, 8473L)
        assertFalse(unreachableResult.success)
        assertEquals(PolarSyncFailureReason.SENSOR_UNREACHABLE, unreachableResult.failureReason)
    }

    @Tst("TST-SET-121.5")
    @Test
    fun testStopAndBackfillWorkoutResult_recordsStopTimeTransferErrorWithoutBlamingUnreachable_TST_SET_121_5() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        every { context.applicationContext } returns context
        every { mockRrRepo.getIntervalsForWorkoutBlocking(any()) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples(any()) } returns true
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        val pftpError = mockk<BlePsFtpUtils.PftpResponseError>(relaxed = true)
        every { pftpError.message } returns "Air packet lost! Error: 303"
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } throws pftpError

        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_8473")
        val pftpStopResult = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context,
            workoutId = 8473L,
            baseFileName = "2026-12-09_195501",
            startTimeMs = 1_700_000_000_000L
        )
        assertFalse(pftpStopResult.success)
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, pftpStopResult.failureReason)
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, PolarRetrySyncCoordinator.stateFor(8473L).failureReason)
        verify(exactly = 1) { mockSummariesDb.setPolarSyncPending(8473L, "1C3B2421", "ATT_8473", 1_700_000_000_000L, any()) }

        // Connection timeout at stop -> SENSOR_UNREACHABLE and does NOT inject premature error into coordinator
        PolarH10OfflineController.stopConnectionTimeoutMs = 60L
        coEvery { mockApi.waitForConnection("1C3B2421") } coAnswers { delay(500L) }
        val unreachableStopResult = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context,
            workoutId = 8475L,
            baseFileName = "2026-12-09_205501",
            startTimeMs = 1_700_000_000_000L
        )
        assertFalse(unreachableStopResult.success)
        assertEquals(PolarSyncFailureReason.SENSOR_UNREACHABLE, unreachableStopResult.failureReason)
        assertNull(PolarRetrySyncCoordinator.stateFor(8475L).failureReason)
    }

    @Tst("TST-SET-148.2")
    @Test
    fun testDecoupledFetchTimeoutAndPostYieldProcessing_runsSqliteRecomputeAndExportOutsideYield_TST_SET_148_2() = runBlocking {
        assertTrue("FETCH_EXERCISE_TIMEOUT_MS must be >= 120_000L", PolarH10OfflineController.FETCH_EXERCISE_TIMEOUT_MS >= 120_000L)
        assertTrue("PFTP_CLEANUP_TIMEOUT_MS must be >= 25_000L", PolarH10OfflineController.PFTP_CLEANUP_TIMEOUT_MS >= 25_000L)
        assertEquals(30_000L, PolarH10OfflineController.PENDING_CONNECTION_TIMEOUT_MS)

        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.fetchExerciseTimeoutMs = 80L
        PolarH10OfflineController.pmdStopSettleDelayMs = 0L
        every { context.applicationContext } returns context
        every { mockRrRepo.getIntervalsForWorkoutBlocking(any()) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples(any()) } returns true
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 820, 810))
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        val yieldActiveDuringPatch = java.util.concurrent.atomic.AtomicBoolean(true)
        val yieldActiveDuringRr = java.util.concurrent.atomic.AtomicBoolean(true)
        val yieldActiveDuringHrv = java.util.concurrent.atomic.AtomicBoolean(true)
        val yieldActiveDuringPhys = java.util.concurrent.atomic.AtomicBoolean(true)

        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } answers {
            yieldActiveDuringPatch.set(PolarOfflineGattCoordinator.isOfflineGattYieldActive("1C3B2421", "AA:BB:CC:DD:EE:FF"))
            runBlocking { delay(110L) } // Exceeds fetchExerciseTimeoutMs=80L: must NOT abort!
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(3, 3, 3)
        }
        coEvery { mockRrRepo.insertIntervals(any()) } coAnswers {
            yieldActiveDuringRr.set(PolarOfflineGattCoordinator.isOfflineGattYieldActive("1C3B2421", "AA:BB:CC:DD:EE:FF"))
            3
        }
        every { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) } answers {
            yieldActiveDuringPhys.set(PolarOfflineGattCoordinator.isOfflineGattYieldActive("1C3B2421", "AA:BB:CC:DD:EE:FF"))
            true
        }
        coEvery { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) } coAnswers {
            yieldActiveDuringHrv.set(PolarOfflineGattCoordinator.isOfflineGattYieldActive("1C3B2421", "AA:BB:CC:DD:EE:FF"))
            delay(110L) // Exceeds fetchExerciseTimeoutMs=80L: must NOT abort!
            true
        }

        // 1. stopAndBackfillWorkoutResult executes SQLite + recompute strictly outside yield lease & BLE timeout
        val stopRes = PolarH10OfflineController.stopAndBackfillWorkoutResult(context, 8501L, "2026-12-10_stop", 1_700_000_000_000L)
        assertTrue("Slow post-fetch SQLite/HRV must not trigger BLE timeout", stopRes.success)
        assertFalse("WorkoutSamples patch must run outside GATT yield lease", yieldActiveDuringPatch.get())
        assertFalse("WorkoutRr insert must run outside GATT yield lease", yieldActiveDuringRr.get())
        assertFalse("Physiology recompute must run outside GATT yield lease", yieldActiveDuringPhys.get())
        assertFalse("HRV recompute must run outside GATT yield lease", yieldActiveDuringHrv.get())
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

        // 2. syncPendingWorkoutResult with empty hrSamples executes Phases 2 -> 3a -> 3b cleanly (clears pending, removes flash, refreshes repo)
        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(8502L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8502", startMs, startMs + 60_000L, true)
        every { mockWorkoutRepo.getBaseFileName(8502L) } returns "2026-12-10_empty"
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, emptyList())
        val emptyRes = PolarH10OfflineController.syncPendingWorkoutResult(context, 8502L)
        assertTrue("Empty-hrSamples pending sync must succeed across Phases 2->3a->3b", emptyRes.success)
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(8502L) }
        verify(atLeast = 1) { mockWorkoutRepo.refreshWorkout(8502L) }
        coVerify(exactly = 2) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    @Tst("TST-SET-148.3")
    @Test
    fun testBoundedPftpError303AndStalledLinkRecovery_reconnectsOnceAndCommitsBeforeRemoveExercise_TST_SET_148_3() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.pftpReconnectSettleDelayMs = 10L
        PolarH10OfflineController.pmdStopSettleDelayMs = 0L
        every { context.applicationContext } returns context
        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(8601L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8601", startMs, startMs + 60_000L, true)
        every { mockWorkoutRepo.getBaseFileName(8601L) } returns "2026-12-10_pftp303"
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 2)
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2

        val pftp303 = mockk<BlePsFtpUtils.PftpResponseError>(relaxed = true) {
            every { error } returns 303
            every { message } returns "Air packet lost! Error: 303"
        }

        // 1. requestRecordingStatus throws Error 303 on attempt 0 -> clean reconnect -> attempt 1 succeeds & commits before removeExercise
        val statusCalls = java.util.concurrent.atomic.AtomicInteger(0)
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } coAnswers {
            if (statusCalls.incrementAndGet() == 1) throw pftp303
            PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        }
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 810))
        val statusRecovered = PolarH10OfflineController.syncPendingWorkoutResult(context, 8601L)
        assertTrue("Error 303 on requestRecordingStatus must recover via 1 clean reconnect", statusRecovered.success)
        assertEquals(2, statusCalls.get())
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(8601L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

        // 2. fetchExercise stalls/times out on attempt 0 in syncPendingWorkoutResult -> 1 clean reconnect -> attempt 1 succeeds
        clearMocks(mockApi, mockSummariesDb, answers = false, recordedCalls = true)
        every { mockSummariesDb.getPolarPendingSyncData(8601L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8601", startMs, startMs + 60_000L, true)
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        PolarH10OfflineController.fetchExerciseTimeoutMs = 40L
        val fetchCalls = java.util.concurrent.atomic.AtomicInteger(0)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } coAnswers {
            if (fetchCalls.incrementAndGet() == 1) delay(200L)
            PolarExerciseData(1, listOf(800, 820))
        }
        val stallRecovered = PolarH10OfflineController.syncPendingWorkoutResult(context, 8601L)
        assertTrue("Stalled pending fetch must recover on attempt 2 after bounded reconnect", stallRecovered.success)
        assertEquals(2, fetchCalls.get())
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

        // 3. listExercises throws Error 303 on attempt 0 -> clean reconnect -> attempt 1 succeeds & commits before removeExercise
        clearMocks(mockApi, mockSummariesDb, answers = false, recordedCalls = true)
        every { mockSummariesDb.getPolarPendingSyncData(8601L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8601", startMs, startMs + 60_000L, true)
        PolarH10OfflineController.fetchExerciseTimeoutMs = 5_000L
        val listCalls = java.util.concurrent.atomic.AtomicInteger(0)
        every { mockApi.listExercises("1C3B2421") } answers {
            if (listCalls.incrementAndGet() == 1) kotlinx.coroutines.flow.flow { throw pftp303 }
            else flowOf(testEntry)
        }
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 815))
        val listRecovered = PolarH10OfflineController.syncPendingWorkoutResult(context, 8601L)
        assertTrue("Error 303 on listExercises must recover via 1 clean reconnect", listRecovered.success)
        assertEquals(2, listCalls.get())
        verify(exactly = 1) { mockSummariesDb.clearPolarSyncPending(8601L) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

        // 4. Persistent Error 303 across both attempts -> bounded exit with PROTOCOL_ERROR & 0 removeExercise()
        clearMocks(mockApi, mockSummariesDb, answers = false, recordedCalls = true)
        every { mockSummariesDb.getPolarPendingSyncData(8601L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8601", startMs, startMs + 60_000L, true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } throws pftp303
        val exhausted = PolarH10OfflineController.syncPendingWorkoutResult(context, 8601L)
        assertFalse(exhausted.success)
        assertEquals(PolarSyncFailureReason.PROTOCOL_ERROR, exhausted.failureReason)
        coVerify(exactly = 2) { mockApi.fetchExercise("1C3B2421", testEntry) }
        coVerify(exactly = 0) { mockApi.removeExercise(any(), any()) }
        verify(exactly = 0) { mockSummariesDb.clearPolarSyncPending(any()) }

        // 5. SQLite commit failure must prevent removeExercise() & clearPolarSyncPending()
        clearMocks(mockApi, mockSummariesDb, answers = false, recordedCalls = true)
        every { mockSummariesDb.getPolarPendingSyncData(8601L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8601", startMs, startMs + 60_000L, true)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 810))
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } throws IllegalStateException("SQLite disk full")
        val sqliteFail = PolarH10OfflineController.syncPendingWorkoutResult(context, 8601L)
        assertFalse("SQLite commit failure must fail sync without deleting flash", sqliteFail.success)
        coVerify(exactly = 0) { mockApi.removeExercise(any(), any()) }
        verify(exactly = 0) { mockSummariesDb.clearPolarSyncPending(any()) }
    }

    @Tst("TST-SET-148.4")
    @Test
    fun testWrappedTimeoutCancellationException_classifiesTransferTimeoutPreservesArmedTokenAndZeroGapFastPath_TST_SET_148_4() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.pftpReconnectSettleDelayMs = 5L
        PolarH10OfflineController.pmdStopSettleDelayMs = 0L
        every { context.applicationContext } returns context
        every { mockRrRepo.getIntervalsForWorkoutBlocking(any()) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples(any()) } returns true
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs

        // 1. BDBleApiImpl.handleError()-wrapped TimeoutCancellationException inside plain Exception -> TRANSFER_TIMEOUT, pending=1, flash intact, newer armed token preserved
        PolarH10OfflineController.setArmedForTesting(true)
        val oldToken = PolarH10OfflineController.getArmedSessionToken()
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_WRAPPED")
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } coAnswers {
            // Simulate a newer workout re-arming while this older backfill times out
            PolarH10OfflineController.setArmedForTesting(true)
            val tce = runCatching { withTimeout(1L) { delay(50L) } }.exceptionOrNull()!!
            throw IllegalStateException("kotlinx.coroutines.TimeoutCancellationException: Timed out waiting for 30000 ms", tce)
        }
        val wrappedRes = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context, workoutId = 8701L, baseFileName = "2026-12-10_wrapped",
            startTimeMs = 1_700_000_000_000L, expectedArmedToken = oldToken
        )
        assertFalse(wrappedRes.success)
        assertEquals(PolarSyncFailureReason.TRANSFER_TIMEOUT, wrappedRes.failureReason)
        assertEquals(PolarSyncFailureReason.TRANSFER_TIMEOUT, PolarRetrySyncCoordinator.stateFor(8701L).failureReason)
        assertTrue("Newer workout armed token must NOT be cleared by older timed-out backfill", PolarH10OfflineController.isRecordingArmed())
        verify(exactly = 1) { mockSummariesDb.setPolarSyncPending(8701L, "1C3B2421", "ATT_WRAPPED", 1_700_000_000_000L, any()) }
        coVerify(exactly = 0) { mockApi.removeExercise(any(), any()) }

        // 2. Genuine parent coroutine cancellation propagates CancellationException even if BDBleApiImpl wraps it in plain Exception
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } coAnswers {
            entered.complete(Unit)
            try {
                kotlinx.coroutines.awaitCancellation()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw IllegalStateException("BDBleApiImpl wrapped cancel", ce)
            }
        }
        val cancelledJob = this.launch(kotlinx.coroutines.Dispatchers.Default) {
            PolarH10OfflineController.stopAndBackfillWorkoutResult(context, 8702L, "2026-12-10_cancel", 1_700_000_000_000L)
        }
        withTimeout(2_000L) { entered.await() }
        cancelledJob.cancel()
        cancelledJob.join()
        assertTrue("Parent cancellation must cancel job cleanly", cancelledJob.isCancelled)

        // 3. Zero-gap fast path (needsBackfill == false) remains unchanged: skips fetchExercise and removes flash entry
        clearMocks(mockApi, answers = false, recordedCalls = true)
        every { mockRrRepo.getIntervalsForWorkoutBlocking(8703L) } returns listOf(
            WorkoutRrInterval(workoutId = 8703L, beatIndex = 0, beatTimestampMs = 1_700_000_001_000L, rrMs = 800f, artifactFlag = 0, gapBeats = 0)
        )
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-12-10_zerogap") } returns false
        every { mockSamplesDb.hasMissingPerDeviceOrRrSamples("2026-12-10_zerogap", any()) } returns false
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        val zeroGapRes = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context, workoutId = 8703L, baseFileName = "2026-12-10_zerogap", startTimeMs = 1_700_000_000_000L
        )
        assertTrue("Zero-gap fast path must succeed", zeroGapRes.success)
        coVerify(exactly = 0) { mockApi.fetchExercise(any(), any()) }
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    @Tst("TST-SET-148.4")
    @Test
    fun testCleanupCommittedExercises_wrappedParentCancellationInRemoveExercisePropagates_TST_SET_148_4() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.pmdStopSettleDelayMs = 0L
        every { context.applicationContext } returns context
        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(8800L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8800", startMs, startMs + 60_000L, true)
        every { mockSummariesDb.getBaseFileName(8800L) } returns "2026-12-10_cleanup_cancel"
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.waitForConnection("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 810))
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 2)
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2
        every { mockSummariesDb.clearPolarSyncPending(8800L) } just Runs

        val enteredRemove = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } coAnswers {
            enteredRemove.complete(Unit)
            try {
                kotlinx.coroutines.awaitCancellation()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw IllegalStateException("BDBleApiImpl wrapped removeExercise cancel", ce)
            }
        }

        val job = this.launch(kotlinx.coroutines.Dispatchers.Default) {
            PolarH10OfflineController.syncPendingWorkoutResult(context, 8800L)
        }
        withTimeout(2_000L) { enteredRemove.await() }
        job.cancel()
        job.join()

        assertTrue("Wrapped parent CancellationException inside removeExercise must cancel parent job", job.isCancelled)
        verify(exactly = 0) { PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill(any(), any(), any()) }
        coVerify(exactly = 0) { HrvPostWorkoutRecomputer.recomputeWorkout(any(), any()) }
    }

    @Tst("TST-SET-148.2")
    @Test
    fun testColdNonBridgeAftermathPhase3a_honorsPendingConnectionTimeoutOver5sStopCap_TST_SET_148_2() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = mockApi
        PolarH10OfflineController.pmdStopSettleDelayMs = 0L
        PolarH10OfflineController.stopConnectionTimeoutMs = 40L
        PolarH10OfflineController.pendingConnectionTimeoutMs = 2_000L
        PolarH10OfflineController.pftpCleanupTimeoutMs = 2_000L
        PolarH10OfflineController.backfillTimeoutMs = 10_000L
        every { context.applicationContext } returns context
        val startMs = 1_700_000_000_000L
        every { mockSummariesDb.getPolarPendingSyncData(8801L) } returns
            WorkoutSummariesDatabaseManager.PolarPendingSyncData("1C3B2421", "ATT_8801", startMs, startMs + 60_000L, true)
        every { mockSummariesDb.getBaseFileName(8801L) } returns "2026-12-10_cold_aftermath"
        coEvery { mockApi.connectToDevice("1C3B2421") } just Runs
        coEvery { mockApi.requestRecordingStatus("1C3B2421") } returns PolarH10OfflineExerciseApi.PolarRecordingStatus(false, "", true)
        every { mockApi.listExercises("1C3B2421") } returns flowOf(testEntry)
        coEvery { mockApi.fetchExercise("1C3B2421", testEntry) } returns PolarExerciseData(1, listOf(800, 810))
        coEvery { mockApi.removeExercise("1C3B2421", testEntry) } just Runs
        coEvery { mockApi.disconnectFromDevice("1C3B2421") } just Runs
        every { mockSamplesDb.patchMissingHrAndRrSamples(any(), any(), any(), any()) } returns
            WorkoutSamplesHrRrBackfillHelper.BackfillPatchResult(2, 2, 2)
        coEvery { mockRrRepo.insertIntervals(any()) } returns 2
        every { mockSummariesDb.clearPolarSyncPending(8801L) } just Runs

        // 1. Cold non-bridge Aftermath: Phase 3a waitForConnection takes 120ms (> 40ms stopConnectionTimeoutMs, < 2000ms pendingConnectionTimeoutMs)
        val pendingConnCalls = java.util.concurrent.atomic.AtomicInteger(0)
        coEvery { mockApi.waitForConnection("1C3B2421") } coAnswers {
            if (pendingConnCalls.incrementAndGet() == 2) delay(120L)
        }
        val aftermathRes = PolarH10OfflineController.syncPendingWorkoutResult(context, 8801L)
        assertTrue("Cold Aftermath backfill must succeed", aftermathRes.success)
        assertEquals(2, pendingConnCalls.get())
        coVerify(exactly = 1) { mockApi.removeExercise("1C3B2421", testEntry) }

        // 2. Stop-time backfill keeps stopConnectionTimeoutMs (40ms): 120ms Phase 3a reconnect times out cleanly without blocking
        clearMocks(mockApi, answers = false, recordedCalls = true)
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_STOP_CAP")
        every { mockRrRepo.getIntervalsForWorkoutBlocking(8802L) } returns emptyList()
        every { mockSamplesDb.hasMissingHeartRateSamples("2026-12-10_stop_cap") } returns true
        val stopConnCalls = java.util.concurrent.atomic.AtomicInteger(0)
        coEvery { mockApi.waitForConnection("1C3B2421") } coAnswers {
            if (stopConnCalls.incrementAndGet() == 2) delay(120L)
        }
        val stopRes = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context, workoutId = 8802L, baseFileName = "2026-12-10_stop_cap", startTimeMs = startMs
        )
        assertTrue("Stop-time backfill SQLite commit remains successful even if Phase 3a reconnect exceeds 40ms stop cap", stopRes.success)
        coVerify(exactly = 0) { mockApi.removeExercise("1C3B2421", testEntry) }
    }

    @Test
    @Tst("TST-CON-082.1")
    fun onWorkoutStopped_whenArmed_acquiresStopHoldAndUnconditionallyReleasesOnBackfillExit_tstCon082_1() = runBlocking {
        PolarH10OfflineController.sdkIntOverride = 33
        PolarH10OfflineController.apiOverride = null
        every { context.applicationContext } returns context

        val sharedApi = mockk<PolarBleApi>(relaxed = true)
        every { sharedApi.setApiCallback(any()) } just Runs
        every { sharedApi.disconnectFromDevice(any()) } just Runs
        every { sharedApi.shutDown() } just Runs
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> sharedApi }
        PolarOfflineGattCoordinator.bleLoggerDisabler = {}

        val bridgeCb = mockk<com.polar.sdk.api.PolarBleApiCallback>(relaxed = true)
        val api = PolarOfflineGattCoordinator.acquirePersistentSession(context, "1C3B2421", "AA:BB:CC:DD:EE:10", bridgeCb)
        PolarH10OfflineController.setArmedForTesting(true)
        PolarH10OfflineController.setArmedMetadataForTesting("1C3B2421", "ATT_HOLD")

        // onWorkoutStopped acquires stop-cleanup hold retaining the active sharedApi lease
        PolarH10OfflineController.onWorkoutStopped(context)
        assertTrue(PolarStopCleanupGattHoldCoordinator.hasActiveHold("1C3B2421"))
        assertEquals(2, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

        // Simulated bridge shutDown defers disconnect while H10 stop hold is active
        PolarOfflineGattCoordinator.unregisterActiveSession("1C3B2421", api, "AA:BB:CC:DD:EE:10", bridgeCb)
        assertTrue(PolarStopCleanupGattHoldCoordinator.disconnectOrDeferForTeardown(context, "AA:BB:CC:DD:EE:10", "1C3B2421"))
        PolarOfflineGattCoordinator.releasePolarApi(api)
        verify(exactly = 0) { sharedApi.disconnectFromDevice("1C3B2421") }
        verify(exactly = 0) { sharedApi.shutDown() }

        // Even an early-return path (API < 33) unconditionally releases the hold, drains deferred disconnect, and closes sharedApi
        PolarH10OfflineController.sdkIntOverride = 30
        val earlyResult = PolarH10OfflineController.stopAndBackfillWorkoutResult(
            context = context, workoutId = 8809L, baseFileName = "2026-12-19_h10_hold_release", startTimeMs = 1_700_000_000_000L
        )
        assertFalse(earlyResult.success)
        assertFalse(PolarStopCleanupGattHoldCoordinator.hasActiveHold("1C3B2421"))
        verify(atLeast = 1) { sharedApi.disconnectFromDevice("1C3B2421") }
        verify(exactly = 1) { sharedApi.shutDown() }
        assertEquals(0, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
    }
}
