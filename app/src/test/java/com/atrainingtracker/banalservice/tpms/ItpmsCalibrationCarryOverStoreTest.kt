package com.atrainingtracker.banalservice.tpms

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.just
import io.mockk.Runs
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric unit tests for [ItpmsCalibrationCarryOverStore] and cold-safe reset/unpair/delete
 * invalidation paths (`REQ-SEN-041.2`, `REQ-SEN-041.4`, `TST-SEN-041.2`, `TST-SEN-041.4`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ItpmsCalibrationCarryOverStoreTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(ItpmsCalibrationCarryOverStore.PREFS_NAME, Application.MODE_PRIVATE)
            .edit().clear().commit()
        BANALServiceRepository.resetForTesting(null)
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
    }

    @After
    fun tearDown() {
        app.getSharedPreferences(ItpmsCalibrationCarryOverStore.PREFS_NAME, Application.MODE_PRIVATE)
            .edit().clear().commit()
        BANALServiceRepository.resetForTesting(null)
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
    }

    // REQ-SEN-041.2 / TST-SEN-041.2: Locale-safe Double.toString() round-trip, Bike A/B isolation & exact 3-token key clearing
    @Test
    @Tst("TST-SEN-041.2")
    fun testCarryOverStore_roundTripLocaleSafetyAndExactKeyClearing_tstSen041_2() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY) // decimal comma must never corrupt ',' block delimiter
            val nowMs = 1_700_000_000_000L
            val blocksA = listOf(
                IndirectTpmsEstimator.CalibrationBlock(2.105, 1.0 / 9.0),
                IndirectTpmsEstimator.CalibrationBlock(2.107, 1.0 / 25.0)
            )
            val blocksB = listOf(IndirectTpmsEstimator.CalibrationBlock(2.240, 1.0 / 16.0))

            ItpmsCalibrationCarryOverStore.save(app, deviceId = 1L, equipmentId = 3L, blocks = blocksA, updatedAtMs = nowMs)
            ItpmsCalibrationCarryOverStore.save(app, deviceId = 10L, equipmentId = 3L, blocks = blocksB, updatedAtMs = nowMs)
            ItpmsCalibrationCarryOverStore.save(app, deviceId = 1L, equipmentId = 13L, blocks = blocksB, updatedAtMs = nowMs)
            ItpmsCalibrationCarryOverStore.save(app, deviceId = 10L, equipmentId = 13L, blocks = blocksA, updatedAtMs = nowMs)

            val loadedA = ItpmsCalibrationCarryOverStore.load(app, 1L, 3L, nowMs + 1_000L)
            assertEquals(2, loadedA.size)
            assertEquals(2.105, loadedA[0].circumferenceMeters, 1e-9)
            assertEquals(1.0 / 9.0, loadedA[0].weight, 1e-9)
            assertEquals(2.107, loadedA[1].circumferenceMeters, 1e-9)
            assertEquals(1.0 / 25.0, loadedA[1].weight, 1e-9)

            // Bike A vs Bike B isolation for same deviceId=1L
            val loadedBike13 = ItpmsCalibrationCarryOverStore.load(app, 1L, 13L, nowMs + 1_000L)
            assertEquals(1, loadedBike13.size)
            assertEquals(2.240, loadedBike13[0].circumferenceMeters, 1e-9)

            // Exact 3-token clearForDevice(1L) must NOT collide with deviceId=10L
            ItpmsCalibrationCarryOverStore.clearForDevice(app, 1L)
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, 1L, 3L, nowMs).isEmpty())
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, 1L, 13L, nowMs).isEmpty())
            assertEquals(1, ItpmsCalibrationCarryOverStore.load(app, 10L, 3L, nowMs).size)
            assertEquals(2, ItpmsCalibrationCarryOverStore.load(app, 10L, 13L, nowMs).size)

            // Exact 3-token clearForEquipment(3L) must NOT collide with equipmentId=13L
            ItpmsCalibrationCarryOverStore.clearForEquipment(app, 3L)
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, 10L, 3L, nowMs).isEmpty())
            assertEquals(2, ItpmsCalibrationCarryOverStore.load(app, 10L, 13L, nowMs).size)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    // REQ-SEN-041.2 / TST-SEN-041.2: 14-day TTL expiry, updatedAtMs <= 0L, corrupt payloads & empty-save removal
    @Test
    @Tst("TST-SEN-041.2")
    fun testCarryOverStore_ttlExpiryCorruptPayloadsAndEmptySaveRemoval_tstSen041_2() {
        val prefs = app.getSharedPreferences(ItpmsCalibrationCarryOverStore.PREFS_NAME, Application.MODE_PRIVATE)
        val t0 = 1_700_000_000_000L
        val sample = listOf(IndirectTpmsEstimator.CalibrationBlock(2.110, 0.04))

        ItpmsCalibrationCarryOverStore.save(app, 31L, 13L, sample, updatedAtMs = t0)
        // Exact 14-day boundary stays valid
        assertEquals(1, ItpmsCalibrationCarryOverStore.load(app, 31L, 13L, nowMs = t0 + ItpmsCalibrationCarryOverStore.TTL_MS).size)
        // 1 ms past 14-day TTL is discarded AND deleted from SharedPreferences
        assertTrue(ItpmsCalibrationCarryOverStore.load(app, 31L, 13L, nowMs = t0 + ItpmsCalibrationCarryOverStore.TTL_MS + 1L).isEmpty())
        assertNull(prefs.getString("carryover_31_13", null))

        // Corrupt / out-of-range / non-positive timestamp payloads are rejected and deleted
        val corruptPayloads = listOf("", "v2|1000|2.1:0.1", "v1|0|2.1:0.1", "v1|-5|2.1:0.1", "v1|1000|9.9:0.1", "v1|1000|2.1:-0.1", "v1|1000|bad")
        for (raw in corruptPayloads) {
            prefs.edit().putString("carryover_31_13", raw).commit()
            assertTrue("Payload '$raw' must be rejected", ItpmsCalibrationCarryOverStore.load(app, 31L, 13L, nowMs = 2_000L).isEmpty())
            assertNull("Corrupt key for '$raw' must be deleted", prefs.getString("carryover_31_13", null))
        }

        // save() with empty or all-invalid blocks deletes any existing key
        ItpmsCalibrationCarryOverStore.save(app, 31L, 13L, sample, updatedAtMs = t0)
        assertEquals(1, ItpmsCalibrationCarryOverStore.load(app, 31L, 13L, t0).size)
        ItpmsCalibrationCarryOverStore.save(app, 31L, 13L, emptyList(), updatedAtMs = t0)
        assertNull(prefs.getString("carryover_31_13", null))
    }

    // REQ-SEN-041.4 / TST-SEN-041.4: Rename preserves carry-over; reset/unpair/delete wipe cold-safely; DB versions unchanged
    @Test
    @Tst("TST-SEN-041.4")
    fun testInvalidation_renamePreservesResetUnpairDeleteWipeAndZeroDbMigrations_tstSen041_4() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val db = DevicesDatabaseManager.getInstance(app)
        val devId = db.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_SPEED,
            "AA:BB:CC:DD:EE:31",
            "CYCPLUS Front",
            "CYCPLUS",
            100,
            true
        )
        val bikeAId = 13L
        val bikeBId = 20L
        val nowMs = 1_700_000_000_000L
        val blocks = listOf(IndirectTpmsEstimator.CalibrationBlock(2.112, 0.04))

        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        val mockLinks = mockk<SportTypeEquipmentLinkManager>(relaxed = true)
        val eqRepo = EquipmentRepository(app, mockEqDb, mockLinks)

        val initialDevice = DeviceUiData(
            id = devId,
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.BIKE_SPEED,
            lastSeen = null,
            manufacturer = "CYCPLUS",
            deviceName = "CYCPLUS Front",
            isPaired = true,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 100,
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = 2105,
            calibrationFactor = 2.105,
            powerFeatures = null,
            baselineCircumference = 0.0,
            isConnected = false,
            mainValue = null,
            allValues = null
        )
        val deviceRepo = DeviceDataRepository(
            application = app,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher
        )
        try {
            val allDevicesField = DeviceDataRepository::class.java.getDeclaredField("_allDevices").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = allDevicesField.get(deviceRepo) as kotlinx.coroutines.flow.MutableStateFlow<List<DeviceUiData>>
            stateFlow.value = listOf(initialDevice)

            // 1. Unrelated rename of uncalibrated sensor (baselineCircumference = 0.0 unchanged, isPaired = true unchanged) MUST preserve carry-over
            ItpmsCalibrationCarryOverStore.save(app, devId, bikeAId, blocks, nowMs)
            deviceRepo.updateDevice(initialDevice.copy(deviceName = "CYCPLUS Front Renamed"))
            advanceUntilIdle()
            assertEquals(
                "Unrelated device rename must NOT wipe carry-over blocks",
                1,
                ItpmsCalibrationCarryOverStore.load(app, devId, bikeAId, nowMs).size
            )
            assertNull("Cold Settings edit must NOT instantiate BANALServiceRepository", BANALServiceRepository.getExistingInstanceOrNull())

            // 2. Unpairing device (isPaired: true -> false) MUST wipe carry-over
            deviceRepo.updateDevice(initialDevice.copy(isPaired = false))
            advanceUntilIdle()
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, devId, bikeAId, nowMs).isEmpty())

            // 3. Explicit baseline reset via DeviceDataRepository.resetTirePressureBaseline() MUST wipe carry-over
            ItpmsCalibrationCarryOverStore.save(app, devId, bikeAId, blocks, nowMs)
            deviceRepo.resetTirePressureBaseline(devId, null)
            advanceUntilIdle()
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, devId, bikeAId, nowMs).isEmpty())
            assertNull(BANALServiceRepository.getExistingInstanceOrNull())

            // 4. Device deletion via DeviceDataRepository.deleteDevice() MUST wipe carry-over on ioDispatcher
            ItpmsCalibrationCarryOverStore.save(app, devId, bikeAId, blocks, nowMs)
            deviceRepo.deleteDevice(devId)
            advanceUntilIdle()
            assertTrue(ItpmsCalibrationCarryOverStore.load(app, devId, bikeAId, nowMs).isEmpty())
        } finally {
            deviceRepo.cancelScopeForTesting()
        }

        // 5. Equipment deletion via EquipmentRepository.deleteEquipment() MUST wipe only deleted bike
        ItpmsCalibrationCarryOverStore.save(app, devId, bikeAId, blocks, nowMs)
        ItpmsCalibrationCarryOverStore.save(app, devId, bikeBId, blocks, nowMs)
        eqRepo.deleteEquipment(bikeAId)
        assertTrue(ItpmsCalibrationCarryOverStore.load(app, devId, bikeAId, nowMs).isEmpty())
        assertEquals(1, ItpmsCalibrationCarryOverStore.load(app, devId, bikeBId, nowMs).size)

        // 6. EquipmentViewModel.resetCircumferenceBaseline() MUST wipe carry-over for that equipment
        val mockEqRepoForVm = mockk<EquipmentRepository>(relaxed = true)
        val mockDevRepoForVm = mockk<DeviceDataRepository>(relaxed = true)
        val mockWorkoutRepoForVm = mockk<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository>(relaxed = true)
        every { mockWorkoutRepoForVm.workoutMutationEvents } returns MutableSharedFlow()
        every { mockEqRepoForVm.getDeviceIdsForEquipment(bikeBId) } returns listOf(devId)
        every { mockEqRepoForVm.getDeviceWheelPositionsForEquipment(bikeBId) } returns mapOf(devId to WheelPosition.FRONT)
        every { mockEqRepoForVm.getCircumferenceHistory(bikeBId) } returns emptyList()
        every { mockEqRepoForVm.equipmentList } returns emptyList()
        every { mockDevRepoForVm.getDeviceSnapshotById(devId) } returns initialDevice
        coEvery { mockDevRepoForVm.resetTirePressureBaseline(devId, null) } just Runs
        Dispatchers.setMain(dispatcher)
        try {
            val eqVm = EquipmentViewModel(
                application = app,
                equipmentRepository = mockEqRepoForVm,
                deviceDataRepository = mockDevRepoForVm,
                workoutRepository = mockWorkoutRepoForVm,
                sportTypesRepository = mockk(relaxed = true),
                ioDispatcher = dispatcher
            )
            try {
                eqVm.resetCircumferenceBaseline(bikeBId)
                advanceUntilIdle()
                assertTrue(ItpmsCalibrationCarryOverStore.load(app, devId, bikeBId, nowMs).isEmpty())
                coVerify(exactly = 1) { mockDevRepoForVm.resetTirePressureBaseline(devId, null) }
            } finally {
                eqVm.viewModelScope.cancel()
            }
        } finally {
            Dispatchers.resetMain()
        }

        // 7. AC-5: Schema versions remain directly tracked via DatabaseSchemaRegistry (Devices.db v19 / Equipment.db v7 in ATT-10477)
        assertEquals(19, DevicesDatabaseManager.DevicesDbHelper.DB_VERSION)
        assertEquals(7, EquipmentDbHelper.DB_VERSION)
    }

    // REQ-SEN-041.4 / TST-SEN-041.4 (Bounce 1/5): EditDeviceViewModel Cancel preserves carry-over; Save wipes including consecutive -1.0 reset
    @Test
    @Tst("TST-SEN-041.4")
    fun testEditDeviceViewModel_cancelPreservesCarryOverAndSaveWipesIncludingConsecutiveReset_tstSen041_4() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val db = DevicesDatabaseManager.getInstance(app)
        val devId = db.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_SPEED,
            "AA:BB:CC:DD:EE:44",
            "CYCPLUS Rear",
            "CYCPLUS",
            90,
            true
        )
        val bikeId = 13L
        val nowMs = 1_700_000_000_000L
        val blocks = listOf(IndirectTpmsEstimator.CalibrationBlock(2.115, 0.04))

        val deviceRepo = DeviceDataRepository(
            application = app,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher
        )
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val mockDiscovery = mockk<com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.getCircumferenceHistoryForDevice(devId) } returns emptyList()

        Dispatchers.setMain(dispatcher)
        try {
            val snapshot = DeviceUiData(
                id = devId,
                protocol = Protocol.BLUETOOTH_LE,
                deviceType = DeviceType.BIKE_SPEED,
                lastSeen = null,
                manufacturer = "CYCPLUS",
                deviceName = "CYCPLUS Rear",
                isPaired = true,
                linkedEquipment = emptyList(),
                availableEquipment = emptyList(),
                powerFeaturesFlags = null,
                batteryPercentage = 90,
                deviceTypeIconRes = 0,
                batteryStatusIconRes = 0,
                onEquipmentResId = 0,
                wheelCircumference = 2115,
                calibrationFactor = 2.115,
                powerFeatures = null,
                baselineCircumference = DeviceDataRepository.BASELINE_PENDING_RECALIBRATION, // already -1.0!
                isConnected = false,
                mainValue = null,
                allValues = null
            )
            val allDevicesField = DeviceDataRepository::class.java.getDeclaredField("_allDevices").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = allDevicesField.get(deviceRepo) as kotlinx.coroutines.flow.MutableStateFlow<List<DeviceUiData>>
            stateFlow.value = listOf(snapshot)

            val vm = com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceViewModel(
                application = app,
                devicesRepository = deviceRepo,
                banalServiceRepository = mockBanalRepo,
                discoveryManager = mockDiscovery,
                equipmentRepository = mockEqRepo,
                ioDispatcher = dispatcher
            )
            try {
                // 1. Staged reset followed by Cancel (discardDraft) MUST preserve persisted carry-over (REQ-UI-2799.2)
                ItpmsCalibrationCarryOverStore.save(app, devId, bikeId, blocks, nowMs)
                vm.loadInitialDeviceData(devId)
                advanceUntilIdle()
                vm.resetTirePressureBaseline()
                vm.discardDraft()
                advanceUntilIdle()
                assertEquals(
                    "Cancel (discardDraft) after tapping Reset Baseline must preserve carry-over blocks",
                    1,
                    ItpmsCalibrationCarryOverStore.load(app, devId, bikeId, nowMs).size
                )

                // 2. Staged reset followed by Save (saveChanges) MUST wipe carry-over even when baseline was already -1.0
                vm.loadInitialDeviceData(devId)
                advanceUntilIdle()
                vm.resetTirePressureBaseline()
                vm.saveChanges()
                advanceUntilIdle()
                assertTrue(
                    "Save after Reset Baseline must wipe carry-over even when baselineCircumference was already -1.0",
                    ItpmsCalibrationCarryOverStore.load(app, devId, bikeId, nowMs).isEmpty()
                )
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            deviceRepo.cancelScopeForTesting()
            Dispatchers.resetMain()
        }
    }
}
