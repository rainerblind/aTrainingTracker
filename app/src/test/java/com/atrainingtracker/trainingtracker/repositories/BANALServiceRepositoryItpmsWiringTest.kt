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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.trainingtracker.testing.Tst

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.google.android.gms.maps.model.LatLng
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Deterministic behavioral unit tests for iTPMS persisted baseline wiring, live reset propagation,
 * zero-baseline overwrite, null/non-finite GNSS gating, and GPS-free dual-wheel isolation
 * in [BANALServiceRepository] and [DeviceDataRepository] (REQ-SEN-034, TST-SEN-034, ATT-8421).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BANALServiceRepositoryItpmsWiringTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockContext: Context
    private lateinit var repository: BANALServiceRepository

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

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getString(R.string.itpms_low_pressure_reminder_title) } returns "Low Tire Pressure"
        every { mockContext.getString(R.string.itpms_low_pressure_reminder_message, any()) } answers {
            "Low pressure ${secondArg<Array<Any>>().firstOrNull()}"
        }
        every { mockContext.getString(R.string.itpms_slow_puncture_alert_title) } returns "Slow Puncture"
        every { mockContext.getString(R.string.itpms_slow_puncture_alert_message, any()) } answers {
            "Slow puncture ${secondArg<Array<Any>>().firstOrNull()}"
        }
        every { mockContext.getString(R.string.itpms_dual_puncture_rear_title) } returns "Rear Wheel Pressure Loss!"
        every { mockContext.getString(R.string.itpms_dual_puncture_rear_message, any()) } answers {
            "Rear puncture ${secondArg<Array<Any>>().firstOrNull()}"
        }
        every { mockContext.getString(R.string.itpms_dual_puncture_front_title) } returns "Front Wheel Pressure Loss!"
        every { mockContext.getString(R.string.itpms_dual_puncture_front_message, any()) } answers {
            "Front puncture ${secondArg<Array<Any>>().firstOrNull()}"
        }

        WorkoutNavigationEvents.consumeTpmsAlert()
        BANALServiceRepository.resetForTesting(null)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)
        DeviceDataRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)

        repository = BANALServiceRepository.getInstance(mockContext)
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.consumeTpmsAlert()
        BANALServiceRepository.resetForTesting(null)
        DeviceDataRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createWheelDevice(
        deviceId: Long,
        calibrationMeters: Double,
        distanceProvider: () -> Double
    ): MyRemoteDevice {
        val device = mockk<MyRemoteDevice>(relaxed = true)
        val distanceSensor = mockk<MySensor<Double>>(relaxed = true)
        every { distanceSensor.value } answers { distanceProvider() }
        every { device.deviceId } returns deviceId
        every { device.deviceType } returns DeviceType.BIKE_SPEED
        every { device.calibrationFactor } returns calibrationMeters
        every { device.getSensor(SensorType.DISTANCE_m) } returns distanceSensor
        return device
    }

    // REQ-SEN-034.1 / TST-SEN-034.1
    @Test
    fun testPersistedBaselineLoaded_triggersLowPressureAlertAndDeduplicatesColdStartIo_tstSen034_1() = runTest(testDispatcher) {
        val deviceId = 42L
        val loadCount = AtomicInteger(0)
        repository.configureItpmsForTesting(
            loader = { id ->
                assertEquals(deviceId, id)
                loadCount.incrementAndGet()
                2.130
            },
            ioDispatcher = testDispatcher
        )

        var wheelDist = 0.0
        val calibration = 2.130
        val effectiveCirc = 2.115 // -0.70% drop below 2.130 m baseline (>= 0.6% threshold)
        val wheelDevice = createWheelDevice(deviceId, calibration) { wheelDist }

        val metersPerDegLat = 111194.92664455873
        val stepMeters = 10.0
        var lat = 48.0
        var ts = 1_000_000L

        // Feed 3 rapid 1-Hz ticks before IO completes: pendingBaselineLoads must deduplicate to 1 IO load
        repeat(3) {
            repository.processItpmsTelemetryTick(
                wheelDevices = listOf(wheelDevice),
                location = LatLng(lat, 11.0),
                accuracyMeters = 3.0,
                bearingDeg = 0.0,
                speedMps = stepMeters,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                timestampMs = ts
            )
            lat += stepMeters / metersPerDegLat
            wheelDist += (stepMeters / effectiveCirc) * calibration
            ts += 1000L
        }

        testScheduler.advanceUntilIdle()
        assertEquals("Cold-start cache miss must deduplicate concurrent IO loads", 1, loadCount.get())
        val estimator = repository.perDeviceItpmsEstimators[deviceId]
        assertNotNull(estimator)
        assertEquals(2.130, estimator!!.baselineCircumferenceMeters, 1e-6)

        // Continue straight-line gated riding until > 2.0 km start lock
        repeat(210) {
            repository.processItpmsTelemetryTick(
                wheelDevices = listOf(wheelDevice),
                location = LatLng(lat, 11.0),
                accuracyMeters = 3.0,
                bearingDeg = 0.0,
                speedMps = stepMeters,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                timestampMs = ts
            )
            lat += stepMeters / metersPerDegLat
            wheelDist += (stepMeters / effectiveCirc) * calibration
            ts += 1000L
        }

        assertTrue("Estimator must lock C_start after >= 2.0 km", estimator.isStartLocked)
        val alert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
        assertNotNull("Persisted baseline 2.130 m vs 2.115 m C_start must fire LowPressure alert", alert)
        assertEquals(WorkoutNavigationEvents.TpmsAlertSeverity.WARNING, alert!!.severity)
        assertEquals("Low Tire Pressure", alert.title)
        assertTrue("Drop percentage should be ~0.7%", alert.dropPercentage >= 0.6)
    }

    // REQ-SEN-034.1 / TST-SEN-034.1
    @Test
    fun testLiveResetSignalsZeroOverwriteAndErrorPreservation_tstSen034_1() = runTest(testDispatcher) {
        val deviceId = 77L
        val currentDbBaseline = AtomicReference<Result<Double>>(Result.success(2.135))
        repository.configureItpmsForTesting(
            loader = { currentDbBaseline.get().getOrThrow() },
            ioDispatcher = testDispatcher
        )

        var wheelDist = 0.0
        val wheelDevice = createWheelDevice(deviceId, 2.135) { wheelDist }
        repository.processItpmsTelemetryTick(
            wheelDevices = listOf(wheelDevice),
            location = LatLng(48.0, 11.0),
            accuracyMeters = 3.0,
            bearingDeg = 0.0,
            speedMps = 8.0,
            altitudeMeters = 500.0,
            yawRateRadPerSec = 0.0,
            timestampMs = 1_000L
        )
        testScheduler.advanceUntilIdle()

        val estimator = repository.perDeviceItpmsEstimators[deviceId]!!
        assertEquals(2.135, estimator.baselineCircumferenceMeters, 1e-6)

        // 1. Reactive SharedFlow notification updates live cached estimator
        currentDbBaseline.set(Result.success(2.142))
        DeviceDataRepository.notifyBaselineCircumferenceChanged(deviceId)
        testScheduler.advanceUntilIdle()
        assertEquals(2.142, estimator.baselineCircumferenceMeters, 1e-6)

        // 2. CALIBRATION_FACTOR_CHANGED broadcast with specific DEVICE_ID updates live estimator idempotently
        currentDbBaseline.set(Result.success(2.128))
        val specificIntent = mockk<Intent>(relaxed = true)
        every { specificIntent.getLongExtra(BANALService.DEVICE_ID, -1L) } returns deviceId
        repository.handleCalibrationFactorChangedBroadcast(specificIntent)
        testScheduler.advanceUntilIdle()
        assertEquals(2.128, estimator.baselineCircumferenceMeters, 1e-6)

        // 3. Zero and non-finite DB baselines MUST explicitly overwrite stale non-zero baseline to 0.0
        currentDbBaseline.set(Result.success(0.0))
        val fallbackIntent = mockk<Intent>(relaxed = true)
        every { fallbackIntent.getLongExtra(BANALService.DEVICE_ID, -1L) } returns -1L
        repository.handleCalibrationFactorChangedBroadcast(fallbackIntent)
        testScheduler.advanceUntilIdle()
        assertEquals(0.0, estimator.baselineCircumferenceMeters, 1e-6)

        currentDbBaseline.set(Result.success(2.150))
        repository.clearBreadcrumbs()
        testScheduler.advanceUntilIdle()
        assertEquals(2.150, estimator.baselineCircumferenceMeters, 1e-6)

        currentDbBaseline.set(Result.success(Double.NaN))
        DeviceDataRepository.notifyBaselineCircumferenceChanged(deviceId)
        testScheduler.advanceUntilIdle()
        assertEquals(0.0, estimator.baselineCircumferenceMeters, 1e-6)

        // 4. Transient DB loader Throwable must NOT overwrite a valid cached baseline
        currentDbBaseline.set(Result.success(2.140))
        repository.refreshItpmsBaselineForDevice(deviceId)
        testScheduler.advanceUntilIdle()
        assertEquals(2.140, estimator.baselineCircumferenceMeters, 1e-6)

        currentDbBaseline.set(Result.failure(IllegalStateException("Transient DB lock")))
        repository.clearBreadcrumbs()
        testScheduler.advanceUntilIdle()
        assertEquals("Loader failure must preserve existing baseline", 2.140, estimator.baselineCircumferenceMeters, 1e-6)
    }

    // REQ-SEN-034.2 / TST-SEN-034.2
    @Test
    fun testNullOrNonFiniteGnssAccuracyOrBearing_skipsIndirectTpmsWithoutFabricatingDefaults_tstSen034_2() = runTest(testDispatcher) {
        val deviceId = 91L
        repository.configureItpmsForTesting(
            loader = { 2.130 },
            ioDispatcher = testDispatcher
        )

        var wheelDist = 0.0
        val wheelDevice = createWheelDevice(deviceId, 2.130) { wheelDist }
        val metersPerDegLat = 111194.92664455873
        var lat = 48.0
        var ts = 10_000L

        val invalidPairs = listOf(
            null to 0.0,
            Double.NaN to 0.0,
            -1.0 to 0.0,
            Double.POSITIVE_INFINITY to 0.0,
            3.0 to null,
            3.0 to Double.NaN,
            3.0 to Double.NEGATIVE_INFINITY
        )

        // Repeat well past 2.0 km equivalent travel with null/invalid accuracy or bearing
        repeat(250) { idx ->
            val (acc, bearing) = invalidPairs[idx % invalidPairs.size]
            repository.processItpmsTelemetryTick(
                wheelDevices = listOf(wheelDevice),
                location = LatLng(lat, 11.0),
                accuracyMeters = acc,
                bearingDeg = bearing,
                speedMps = 10.0,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                timestampMs = ts
            )
            lat += 10.0 / metersPerDegLat
            wheelDist += 10.2
            ts += 1000L
        }

        testScheduler.advanceUntilIdle()
        assertFalse(
            "Null or non-finite GNSS accuracy/bearing must skip GNSS IndirectTpmsEstimator entirely",
            repository.perDeviceItpmsEstimators.containsKey(deviceId)
        )
        assertNull(WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())
    }

    // REQ-SEN-034.2 / TST-SEN-034.2
    @Test
    fun testNullLocationAccuracyBearing_dualWheelTpmsStillDetectsRearPunctureGpsFree_tstSen034_2() = runTest(testDispatcher) {
        val frontId = 201L
        val rearId = 202L
        repository.configureItpmsForTesting(
            loader = { 2.105 },
            ioDispatcher = testDispatcher
        )
        repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 10L)
        repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 10L)

        var frontDist = 0.0
        var rearDist = 0.0
        val frontDevice = createWheelDevice(frontId, 2.105) { frontDist }
        val rearDevice = createWheelDevice(rearId, 2.105) { rearDist }

        var ts = 50_000L
        // Phase 1: 40 ticks at 10 m/s = 400 m (> 300 m lock) with NO GNSS fix, accuracy, or bearing.
        // Allow off-main-thread baseline hydration for calibrated front & rear sensors after tick 0.
        repeat(40) { idx ->
            repository.processItpmsTelemetryTick(
                wheelDevices = listOf(frontDevice, rearDevice),
                location = null,
                accuracyMeters = null,
                bearingDeg = null,
                speedMps = 10.0,
                altitudeMeters = null,
                yawRateRadPerSec = 0.0,
                timestampMs = ts
            )
            if (idx == 0) testScheduler.advanceUntilIdle()
            frontDist += 10.0
            rearDist += 10.0
            ts += 1000L
        }

        assertTrue("Dual-wheel ratio must lock even with null GNSS", repository.dualWheelTpmsEstimator.isStartLocked)
        assertTrue(
            "Section 1 GNSS estimators must remain untouched when location/acc/bearing are null",
            repository.perDeviceItpmsEstimators.isEmpty()
        )

        // Phase 2: Rear tire deflates by 1.5% -> rear revolutions increase by ~1.52% over 300 m
        repeat(35) {
            repository.processItpmsTelemetryTick(
                wheelDevices = listOf(frontDevice, rearDevice),
                location = null,
                accuracyMeters = null,
                bearingDeg = null,
                speedMps = 10.0,
                altitudeMeters = null,
                yawRateRadPerSec = 0.0,
                timestampMs = ts
            )
            frontDist += 10.0
            rearDist += 10.16
            ts += 1000L
        }

        val alert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
        assertNotNull("GPS-free DualWheelTpmsEstimator must detect rear puncture when GNSS is absent", alert)
        assertEquals(WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, alert!!.severity)
        assertEquals("Rear Wheel Pressure Loss!", alert.title)
        assertTrue("GNSS IndirectTpmsEstimator must still be skipped", repository.perDeviceItpmsEstimators.isEmpty())
    }

    // REQ-SEN-034.3 / TST-SEN-034.3
    @Test
    fun testBaselineCircumferenceChangedFlow_isBufferedAndDeliversWithoutDropping_tstSen034_3() = runTest(testDispatcher) {
        val observedIds = mutableListOf<Long>()
        val targetId = 505L
        repository.configureItpmsForTesting(
            loader = { id ->
                observedIds.add(id)
                2.111
            },
            ioDispatcher = testDispatcher
        )

        // Emit burst of notifications on buffered SharedFlow (extraBufferCapacity = 64)
        repeat(10) {
            DeviceDataRepository.notifyBaselineCircumferenceChanged(targetId)
        }
        testScheduler.advanceUntilIdle()

        assertEquals(10, observedIds.size)
        assertTrue(observedIds.all { it == targetId })
    }

    // REQ-SEN-034.1 / TST-SEN-034.1
    @Test
    fun testDeviceDataRepositoryResetBranches_emitBaselineChangedToBanalServiceRepository_tstSen034_1() = runTest(testDispatcher) {
        val deviceId = 313L
        val mockDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockSqlDb = mockk<android.database.sqlite.SQLiteDatabase>(relaxed = true)
        every { mockDbManager.database } returns mockSqlDb
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDbManager

        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        mockkStatic(EquipmentDbHelper::class)
        every { EquipmentDbHelper.getInstance(any()) } returns mockEqDb

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery

        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } just Runs
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers { self as Intent }
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        val currentBaseline = AtomicReference(2.100)
        repository.configureItpmsForTesting(
            loader = { currentBaseline.get() },
            ioDispatcher = testDispatcher
        )
        val wheelDevice = createWheelDevice(deviceId, 2.100) { 0.0 }
        repository.processItpmsTelemetryTick(
            wheelDevices = listOf(wheelDevice),
            location = LatLng(48.0, 11.0),
            accuracyMeters = 3.0,
            bearingDeg = 0.0,
            speedMps = 8.0,
            altitudeMeters = 500.0,
            yawRateRadPerSec = 0.0,
            timestampMs = 1_000L
        )
        testScheduler.advanceUntilIdle()
        val estimator = repository.perDeviceItpmsEstimators[deviceId]!!
        assertEquals(2.100, estimator.baselineCircumferenceMeters, 1e-6)

        val deviceRepo = DeviceDataRepository(mockContext, testDispatcher, testDispatcher)
        try {
            // Branch 1: resetTirePressureBaseline with explicit circumferenceMm > 0
            currentBaseline.set(2.136)
            deviceRepo.resetTirePressureBaseline(deviceId, 2136)
            testScheduler.advanceUntilIdle()
            assertEquals(2.136, estimator.baselineCircumferenceMeters, 1e-6)

            // Branch 2: resetTirePressureBaseline with circumferenceMm == null (silent else-branch)
            currentBaseline.set(2.148)
            deviceRepo.resetTirePressureBaseline(deviceId, null)
            testScheduler.advanceUntilIdle()
            verify { mockDbManager.resetBaselineCircumference(deviceId) }
            assertEquals(2.148, estimator.baselineCircumferenceMeters, 1e-6)
        } finally {
            deviceRepo.cancelScopeForTesting()
        }
    }

    // REQ-SEN-034.1 / TST-SEN-034.1
    @Test
    fun testOutOfOrderAsyncIoLoad_staleCompletionIsDiscardedAndDoesNotOverwriteNewerBaseline_tstSen034_1() = runTest(testDispatcher) {
        val deviceId = 414L
        val slowColdStartDeferred = CompletableDeferred<Double>()
        val callIndex = AtomicInteger(0)
        repository.configureItpmsForTesting(
            loader = {
                when (callIndex.incrementAndGet()) {
                    1 -> slowColdStartDeferred.await() // Older cold-start load stalls on IO
                    else -> 2.145 // Newer explicit refresh completes immediately
                }
            },
            ioDispatcher = testDispatcher
        )

        val wheelDevice = createWheelDevice(deviceId, 2.145) { 0.0 }
        repository.processItpmsTelemetryTick(
            wheelDevices = listOf(wheelDevice),
            location = LatLng(48.0, 11.0),
            accuracyMeters = 3.0,
            bearingDeg = 0.0,
            speedMps = 8.0,
            altitudeMeters = 500.0,
            yawRateRadPerSec = 0.0,
            timestampMs = 1_000L
        )
        // Advance until cold-start IO load #1 is actively suspended on slowColdStartDeferred
        runCurrent()
        val estimator = repository.perDeviceItpmsEstimators[deviceId]!!
        assertEquals(1, callIndex.get())
        assertEquals(0.0, estimator.baselineCircumferenceMeters, 1e-6)

        // Newer explicit refresh completes FIRST with fresh baseline 2.145 m
        DeviceDataRepository.notifyBaselineCircumferenceChanged(deviceId)
        runCurrent()
        assertEquals(2, callIndex.get())
        assertEquals(2.145, estimator.baselineCircumferenceMeters, 1e-6)

        // Stale cold-start IO load #1 finally resolves later with obsolete 2.090 m -> MUST be discarded!
        slowColdStartDeferred.complete(2.090)
        testScheduler.advanceUntilIdle()
        assertEquals(
            "Stale out-of-order IO completion must NOT overwrite newer baseline",
            2.145,
            estimator.baselineCircumferenceMeters,
            1e-6
        )
    }

    // REQ-SEN-034.1 / TST-SEN-034.1
    @Test
    fun testDeviceDataRepositoryUpdateDevice_emitsBaselineChangedAndUpdatesLiveEstimator_tstSen034_1() = runTest(testDispatcher) {
        val deviceId = 515L
        val mockDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockSqlDb = mockk<android.database.sqlite.SQLiteDatabase>(relaxed = true)
        every { mockDbManager.database } returns mockSqlDb
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDbManager

        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        mockkStatic(EquipmentDbHelper::class)
        every { EquipmentDbHelper.getInstance(any()) } returns mockEqDb

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery

        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } just Runs
        every { anyConstructed<ContentValues>().size() } returns 1

        val currentBaseline = AtomicReference(2.110)
        repository.configureItpmsForTesting(
            loader = { currentBaseline.get() },
            ioDispatcher = testDispatcher
        )
        val wheelDevice = createWheelDevice(deviceId, 2.110) { 0.0 }
        repository.processItpmsTelemetryTick(
            wheelDevices = listOf(wheelDevice),
            location = LatLng(48.0, 11.0),
            accuracyMeters = 3.0,
            bearingDeg = 0.0,
            speedMps = 8.0,
            altitudeMeters = 500.0,
            yawRateRadPerSec = 0.0,
            timestampMs = 1_000L
        )
        testScheduler.advanceUntilIdle()
        val estimator = repository.perDeviceItpmsEstimators[deviceId]!!
        assertEquals(2.110, estimator.baselineCircumferenceMeters, 1e-6)

        val original = DeviceUiData(
            id = deviceId,
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.BIKE_SPEED,
            lastSeen = null,
            manufacturer = "Garmin",
            deviceName = "Rear Wheel",
            isPaired = true,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = 2110,
            calibrationFactor = null,
            powerFeatures = null,
            baselineCircumference = 2.110,
            isConnected = true,
            mainValue = null,
            allValues = null
        )

        val deviceRepo = DeviceDataRepository(mockContext, testDispatcher, testDispatcher)
        try {
            deviceRepo.seedDevicesForTesting(listOf(original))
            // Only baselineCircumference changes (wheelCircumference stays 2110) -> must still notify BANALServiceRepository
            currentBaseline.set(2.144)
            deviceRepo.updateDevice(original.copy(baselineCircumference = 2.144))
            testScheduler.advanceUntilIdle()

            verify {
                mockSqlDb.update(
                    DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                    any(),
                    "${DevicesDatabaseManager.DevicesDbHelper.C_ID} = ?",
                    arrayOf(deviceId.toString())
                )
            }
            assertEquals(2.144, estimator.baselineCircumferenceMeters, 1e-6)
        } finally {
            deviceRepo.cancelScopeForTesting()
        }
    }

    // REQ-SEN-036.2 / TST-SEN-036.2
    @Test
    @Tst("TST-SEN-036.2")
    fun testUncalibratedAndMixedPair_suppressesDualWheelAlertsWhileCalibratedWheelStillAlertsGnss_tstSen036_2() =
        runTest(testDispatcher) {
            val frontId = 601L
            val rearId = 602L
            // Front calibrated (2.130 m), Rear uncalibrated (0.0 m)
            repository.configureItpmsForTesting(
                loader = { id -> if (id == frontId) 2.130 else 0.0 },
                ioDispatcher = testDispatcher
            )
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 20L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 20L)

            var frontDist = 0.0
            var rearDist = 0.0
            val frontDevice = createWheelDevice(frontId, 2.130) { frontDist }
            val rearDevice = createWheelDevice(rearId, 2.130) { rearDist }

            val metersPerDegLat = 111194.92664455873
            var lat = 48.0
            var ts = 100_000L

            // Phase 1: 2.1 km straight riding with front deflated (-0.7% -> 2.115 m) and rear at 2.100 m
            repeat(215) { idx ->
                repository.processItpmsTelemetryTick(
                    wheelDevices = listOf(frontDevice, rearDevice),
                    location = LatLng(lat, 11.0),
                    accuracyMeters = 3.0,
                    bearingDeg = 0.0,
                    speedMps = 10.0,
                    altitudeMeters = 500.0,
                    yawRateRadPerSec = 0.0,
                    timestampMs = ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                lat += 10.0 / metersPerDegLat
                frontDist += (10.0 / 2.115) * 2.130
                rearDist += (10.0 / 2.100) * 2.130
                ts += 1000L
            }

            // Calibrated front wheel MUST emit single-wheel LowPressure alert; dual-wheel must stay suppressed
            val frontAlert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("Calibrated front wheel in mixed pair must still fire GNSS LowPressure alert", frontAlert)
            assertEquals("Low Tire Pressure", frontAlert!!.title)
            assertFalse("Mixed pair must keep DualWheelTpmsEstimator uncalibrated", repository.dualWheelTpmsEstimator.isCalibrated)
            assertFalse("Mixed pair must not lock DualWheelTpmsEstimator", repository.dualWheelTpmsEstimator.isStartLocked)

            // Phase 2: Severe 1.5% rear puncture -> BOTH dual-wheel AND rear single-wheel SlowPuncture MUST remain suppressed
            WorkoutNavigationEvents.consumeTpmsAlert()
            repeat(250) {
                repository.processItpmsTelemetryTick(
                    wheelDevices = listOf(frontDevice, rearDevice),
                    location = LatLng(lat, 11.0),
                    accuracyMeters = 3.0,
                    bearingDeg = 0.0,
                    speedMps = 10.0,
                    altitudeMeters = 500.0,
                    yawRateRadPerSec = 0.0,
                    timestampMs = ts
                )
                lat += 10.0 / metersPerDegLat
                frontDist += (10.0 / 2.115) * 2.130
                rearDist += (10.0 / (2.100 * 0.985)) * 2.130
                ts += 1000L
            }

            assertNull(
                "Mixed pair must suppress DualWheel and uncalibrated Rear SlowPuncture alerts",
                WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            )
            assertTrue("Uncalibrated rear wheel must still lock startCircumferenceMeters for persistence",
                repository.perDeviceItpmsEstimators[rearId]?.isStartLocked == true)
        }

    // REQ-SEN-036.3 / TST-SEN-036.3
    @Test
    @Tst("TST-SEN-036.3")
    fun testStopTrackingDuplicateClearBreadcrumbs_preservesLockedBaselineForPersistAndClearsOnNextStart_tstSen036_3() =
        runTest(testDispatcher) {
            val newSensorId = 701L
            val calibratedSensorId = 702L
            val rawDb = mutableMapOf(
                newSensorId to 0.0,
                calibratedSensorId to 2.135
            )
            val writtenBaselines = mutableMapOf<Long, Double>()

            repository.configureItpmsForTesting(
                loader = null,
                ioDispatcher = testDispatcher,
                rawReader = { id -> rawDb[id] ?: 0.0 },
                writer = { id, meters ->
                    writtenBaselines[id] = meters
                    rawDb[id] = meters
                },
                historyReader = { emptyList() }
            )

            // Lock both sensors (new sensor @ 2.088 m, already-calibrated sensor @ 2.110 m)
            val estNew = repository.perDeviceItpmsEstimators.getOrPut(newSensorId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
            }
            val estCal = repository.perDeviceItpmsEstimators.getOrPut(calibratedSensorId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.135)
            }
            estNew.onGatedStep(2050.0, 2050.0 / 2.088)
            estCal.onGatedStep(2050.0, 2050.0 / 2.110)
            assertTrue(estNew.isStartLocked)
            assertTrue(estCal.isStartLocked)

            // Simulate TrainingApplication.stopTracking() -> synchronous clearBreadcrumbs() + trackingModeReceiver(READY) -> clearBreadcrumbs()
            repository.clearBreadcrumbs()
            repository.clearBreadcrumbs()
            assertFalse("Estimators are reset by clearBreadcrumbs()", estNew.isStartLocked)

            // Async PostWorkoutFinalizer invokes persistConvergedCircumferences() even with equipmentId = null (unlinked sensor)
            // DeviceDataRepository.INSTANCE is null -> must NOT cold-create INSTANCE (coding_standards §5.5)
            val inserted = repository.persistConvergedCircumferences(equipmentId = null, timestampMs = 999_000L)
            assertTrue("Unlinked sensor returns empty Equipment history list", inserted.isEmpty())
            assertEquals("Uncalibrated sensor must persist learned baseline despite double clearBreadcrumbs()", 2.088, writtenBaselines[newSensorId] ?: 0.0, 0.002)
            assertFalse("Already-calibrated baseline (> 0.0) MUST NOT be overwritten", writtenBaselines.containsKey(calibratedSensorId))
            assertEquals(2.135, rawDb[calibratedSensorId] ?: 0.0, 1e-6)

            // Verify READY -> TRACKING discards any unconsumed stale snapshot from an aborted session
            val abortedId = 703L
            rawDb[abortedId] = 0.0
            val estAborted = repository.perDeviceItpmsEstimators.getOrPut(abortedId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
            }
            estAborted.onGatedStep(2050.0, 2050.0 / 2.075)
            repository.clearBreadcrumbs()
            repository.onItpmsTrackingStartedForTesting()
            repository.persistConvergedCircumferences(equipmentId = null, timestampMs = 1_000_000L)
            assertFalse("READY -> TRACKING must discard unconsumed stale pending snapshot", writtenBaselines.containsKey(abortedId))
        }

    // REQ-SEN-036.4 / TST-SEN-036.4
    @Test
    @Tst("TST-SEN-036.4")
    fun testMidRideReset_wipesLockedEstimatorPendingBufferAndDualWheelStateForFreshRelock_tstSen036_4() =
        runTest(testDispatcher) {
            val frontId = 801L
            val rearId = 802L
            val rawDb = mutableMapOf(frontId to 2.130, rearId to 2.130)
            val written = mutableMapOf<Long, Double>()

            repository.configureItpmsForTesting(
                loader = null,
                ioDispatcher = testDispatcher,
                rawReader = { id -> rawDb[id] ?: 0.0 },
                writer = { id, meters ->
                    written[id] = meters
                    rawDb[id] = meters
                },
                historyReader = { emptyList() }
            )
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.130) { fDist }
            val rearDev = createWheelDevice(rearId, 2.130) { rDist }
            val metersPerDegLat = 111194.92664455873
            var lat = 48.0
            var ts = 200_000L

            // Ride 2.1 km with deflated front tire (2.100 m) -> locks front estimator & dual-wheel estimator
            repeat(215) { idx ->
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                lat += 10.0 / metersPerDegLat
                fDist += (10.0 / 2.100) * 2.130
                rDist += (10.0 / 2.130) * 2.130
                ts += 1000L
            }
            val frontEst = repository.perDeviceItpmsEstimators[frontId]!!
            assertTrue(frontEst.isStartLocked)
            assertEquals(2.100, frontEst.startCircumferenceMeters, 0.002)
            assertTrue(repository.dualWheelTpmsEstimator.isStartLocked)

            // Athlete pumps front tire mid-ride and taps Reset Baseline -> Devices.db stores -1.0
            rawDb[frontId] = DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION
            DeviceDataRepository.notifyBaselineCircumferenceChanged(frontId)
            testScheduler.advanceUntilIdle()

            assertFalse("Mid-ride reset must clear isStartLocked on reset estimator", frontEst.isStartLocked)
            assertEquals(0.0, frontEst.baselineCircumferenceMeters, 1e-6)
            assertFalse("Mid-ride reset must clear dualWheelTpmsEstimator lock", repository.dualWheelTpmsEstimator.isStartLocked)
            assertFalse("Mid-ride reset must mark dualWheelTpmsEstimator uncalibrated", repository.dualWheelTpmsEstimator.isCalibrated)

            // Continue riding 2.1 km on freshly pumped tire (2.128 m) -> must re-lock 2.128 m and persist 2.128 m (NOT 2.100 m)
            WorkoutNavigationEvents.consumeTpmsAlert()
            repeat(215) {
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts
                )
                lat += 10.0 / metersPerDegLat
                fDist += (10.0 / 2.128) * 2.130
                rDist += (10.0 / 2.130) * 2.130
                ts += 1000L
            }
            assertTrue(frontEst.isStartLocked)
            assertEquals(2.128, frontEst.startCircumferenceMeters, 0.002)
            assertNull("No alert during silent post-reset learning", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

            repository.clearBreadcrumbs()
            testScheduler.advanceUntilIdle()
            repository.persistConvergedCircumferences(equipmentId = null, timestampMs = ts)
            assertEquals("Must persist freshly pumped 2.128 m, NOT stale pre-pump 2.100 m", 2.128, written[frontId] ?: 0.0, 0.002)
        }

    // REQ-SEN-036.4 / TST-SEN-036.4
    @Test
    @Tst("TST-SEN-036.4")
    fun testLegacyGnssAutoHistoryBackfill_andExplicitResetNoBackfill_tstSen036_4() = runTest(testDispatcher) {
        val legacyGnssId = 901L
        val legacyManualId = 902L
        val explicitResetId = 903L

        val rawDb = mutableMapOf(
            legacyGnssId to 0.0,
            legacyManualId to 0.0,
            explicitResetId to DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION
        )
        val written = mutableMapOf<Long, Double>()
        val history = mapOf(
            legacyGnssId to listOf(
                com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                    1, 1, 1000L, WheelPosition.FRONT, 2096,
                    com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord.SOURCE_GNSS_AUTO
                )
            ),
            legacyManualId to listOf(
                com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                    2, 1, 1000L, WheelPosition.FRONT, 2096,
                    com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord.SOURCE_GNSS_AUTO
                ),
                com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                    3, 1, 2000L, WheelPosition.FRONT, 2136,
                    com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord.SOURCE_MANUAL_RESET
                )
            ),
            explicitResetId to listOf(
                com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                    4, 1, 1000L, WheelPosition.FRONT, 2096,
                    com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord.SOURCE_GNSS_AUTO
                )
            )
        )

        repository.configureItpmsForTesting(
            loader = null,
            ioDispatcher = testDispatcher,
            rawReader = { id -> rawDb[id] ?: 0.0 },
            writer = { id, m -> written[id] = m; rawDb[id] = m },
            historyReader = { id -> history[id].orEmpty() }
        )

        val d1 = createWheelDevice(legacyGnssId, 2.100) { 0.0 }
        val d2 = createWheelDevice(legacyManualId, 2.100) { 0.0 }
        val d3 = createWheelDevice(explicitResetId, 2.100) { 0.0 }
        repository.processItpmsTelemetryTick(
            listOf(d1, d2, d3), LatLng(48.0, 11.0), 3.0, 0.0, 8.0, 500.0, 0.0, 1_000L
        )
        testScheduler.advanceUntilIdle()

        assertEquals(
            "Legacy 0.0 + latest SOURCE_GNSS_AUTO must auto-backfill once",
            2.096,
            repository.perDeviceItpmsEstimators[legacyGnssId]!!.baselineCircumferenceMeters,
            1e-6
        )
        assertEquals(2.096, written[legacyGnssId] ?: 0.0, 1e-6)
        assertEquals(
            "Legacy 0.0 + latest SOURCE_MANUAL_RESET must stay uncalibrated (0.0)",
            0.0,
            repository.perDeviceItpmsEstimators[legacyManualId]!!.baselineCircumferenceMeters,
            1e-6
        )
        assertFalse(written.containsKey(legacyManualId))
        assertEquals(
            "Explicit reset (-1.0) MUST NEVER backfill old SOURCE_GNSS_AUTO history",
            0.0,
            repository.perDeviceItpmsEstimators[explicitResetId]!!.baselineCircumferenceMeters,
            1e-6
        )
        assertFalse(written.containsKey(explicitResetId))
    }

    // REQ-SEN-036.4 / TST-SEN-036.4: Post-reset (-1.0) ride must preserve learned baseline across
    // mid-ride sensor connect/disconnect refreshes and stopTracking() clearBreadcrumbs() + advanceUntilIdle()
    @Test
    @Tst("TST-SEN-036.4")
    fun testPostResetRide_clearBreadcrumbsAndMidRideRefreshPreserveLearnedBaseline_tstSen036_4() =
        runTest(testDispatcher) {
            val sensorId = 951L
            val rawDb = mutableMapOf(sensorId to DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION)
            val written = mutableMapOf<Long, Double>()

            repository.configureItpmsForTesting(
                loader = null,
                ioDispatcher = testDispatcher,
                rawReader = { id -> rawDb[id] ?: 0.0 },
                writer = { id, m -> written[id] = m; rawDb[id] = m },
                historyReader = { emptyList() }
            )

            var wheelDist = 0.0
            val wheelDev = createWheelDevice(sensorId, 2.136) { wheelDist }
            val metersPerDegLat = 111194.92664455873
            var lat = 48.0
            var ts = 300_000L

            // Ride #1 after explicit reset (-1.0): 2.1 km -> locks 2.090 m silently
            repeat(215) { idx ->
                repository.processItpmsTelemetryTick(
                    listOf(wheelDev), LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                lat += 10.0 / metersPerDegLat
                wheelDist += (10.0 / 2.090) * 2.136
                ts += 1000L
            }

            val est = repository.perDeviceItpmsEstimators[sensorId]!!
            assertTrue("Post-reset ride must lock startCircumferenceMeters", est.isStartLocked)
            assertEquals(2.090, est.startCircumferenceMeters, 0.002)
            assertNull("Zero alerts during silent post-reset learning", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

            // Simulate mid-ride unrelated sensor connect/disconnect -> refreshAllItpmsBaselines() re-reads -1.0
            repository.refreshAllItpmsBaselines()
            testScheduler.advanceUntilIdle()
            assertTrue("Passive refreshAllItpmsBaselines() must NOT wipe locked circumference on -1.0 sensor", est.isStartLocked)
            assertEquals(2.090, est.startCircumferenceMeters, 0.002)

            // Simulate stopTracking(): duplicate clearBreadcrumbs() with async refreshAllBaselines() completing BEFORE PostWorkoutFinalizer
            repository.clearBreadcrumbs()
            testScheduler.advanceUntilIdle()
            repository.clearBreadcrumbs()
            testScheduler.advanceUntilIdle()

            repository.persistConvergedCircumferences(equipmentId = null, timestampMs = ts)
            assertEquals(
                "Post-reset ride MUST persist learned 2.090 m despite clearBreadcrumbs() -> refreshAllBaselines() re-reading -1.0",
                2.090,
                written[sensorId] ?: 0.0,
                0.002
            )

            // Also verify explicit mid-ride reset notification on an already-uncalibrated (-1.0) sensor STILL wipes lock
            val uncalMidRideId = 952L
            rawDb[uncalMidRideId] = DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION
            val uncalEst = repository.perDeviceItpmsEstimators.getOrPut(uncalMidRideId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
            }
            uncalEst.onGatedStep(2050.0, 2050.0 / 2.070)
            assertTrue(uncalEst.isStartLocked)
            DeviceDataRepository.notifyBaselineCircumferenceChanged(uncalMidRideId)
            testScheduler.advanceUntilIdle()
            assertFalse(
                "Explicit baselineCircumferenceChanged event MUST still reset an already-uncalibrated (-1.0) estimator",
                uncalEst.isStartLocked
            )
        }

    // REQ-SEN-036.3 / TST-SEN-036.3: Stale in-flight baseline load reading -1.0/0.0 completing after
    // persistConvergedCircumferences() must be rejected by generation bump and never revert learned cache to 0.0
    @Test
    @Tst("TST-SEN-036.3")
    fun testPersistLearnedBaseline_invalidatesStaleInFlightBaselineLoad_tstSen036_3() =
        runTest(testDispatcher) {
            val sensorId = 961L
            val rawDb = mutableMapOf(sensorId to DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION)
            val staleReadGate = kotlinx.coroutines.CompletableDeferred<Double>()
            var useGate = true

            repository.configureItpmsForTesting(
                loader = { id ->
                    if (id == sensorId && useGate) {
                        staleReadGate.await()
                    } else {
                        rawDb[id] ?: 0.0
                    }
                },
                ioDispatcher = testDispatcher,
                rawReader = { id -> rawDb[id] ?: 0.0 },
                writer = { id, m -> rawDb[id] = m },
                historyReader = { emptyList() }
            )

            val est = repository.perDeviceItpmsEstimators.getOrPut(sensorId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
            }
            est.onGatedStep(2050.0, 2050.0 / 2.095)
            assertTrue(est.isStartLocked)

            // Trigger an in-flight baseline load via clearBreadcrumbs() -> refreshAllBaselines() that suspends on staleReadGate
            repository.clearBreadcrumbs()
            testScheduler.runCurrent()

            // PostWorkoutFinalizer persists learned 2.095 m while the stale read is still suspended
            useGate = false
            repository.persistConvergedCircumferences(equipmentId = null, timestampMs = 500_000L)
            assertEquals(2.095, est.baselineCircumferenceMeters, 0.002)

            // Now the stale in-flight load completes with stale -1.0 -> generation mismatch MUST discard it
            staleReadGate.complete(DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION)
            testScheduler.advanceUntilIdle()

            assertEquals(
                "Stale in-flight baseline load completing after persist must NOT overwrite learned 2.095 m back to 0.0",
                2.095,
                est.baselineCircumferenceMeters,
                0.002
            )
        }
}
