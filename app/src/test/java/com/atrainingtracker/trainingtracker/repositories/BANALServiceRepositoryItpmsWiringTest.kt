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
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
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
import kotlinx.coroutines.test.advanceUntilIdle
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
        // Phase 1: 100 ticks at 10 m/s = 1,000 m (> 800 m lock) with NO GNSS fix, accuracy, or bearing.
        // Allow off-main-thread baseline hydration for calibrated front & rear sensors after tick 0.
        repeat(100) { idx ->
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

        // Phase 2: Rear tire deflates by ~1.8% -> rear revolutions increase by ~1.8% over disjoint 500 m blocks
        repeat(200) {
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
            rearDist += 10.18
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

    // REQ-SEN-037.3 / TST-SEN-037.3: Null gyro yaw-rate uses wrapped GNSS bearing rate (acc in 0..12 m) to reject turns & allow straight detection
    @Test
    @Tst("TST-SEN-037.3")
    fun testNullYawRate_usesWrappedGnssBearingRateToRejectCornersAndDetectStraightPuncture_tstSen037_3() =
        runTest(testDispatcher) {
            val frontId = 971L
            val rearId = 972L
            repository.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher)
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 30L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 30L)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.105) { fDist }
            val rearDev = createWheelDevice(rearId, 2.105) { rDist }

            var ts = 600_000L
            // 1. Cornering with yawRateRadPerSec = null and bearing wrapping 355° -> 10° -> 25° (15 deg/s >= 5 deg/s)
            var bearing = 355.0
            repeat(150) { idx ->
                repository.processItpmsTelemetryTick(
                    wheelDevices = listOf(frontDev, rearDev),
                    location = null,
                    accuracyMeters = 5.0,
                    bearingDeg = bearing,
                    speedMps = 8.0,
                    altitudeMeters = null,
                    yawRateRadPerSec = null,
                    timestampMs = ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                bearing = (bearing + 15.0) % 360.0
                fDist += 8.4 // 5% cornering differential
                rDist += 8.0
                ts += 1000L
            }
            assertFalse("GNSS bearing-rate fallback must reject >= 5 deg/s turns", repository.dualWheelTpmsEstimator.isStartLocked)
            assertNull(WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

            // 2. Straight GNSS-only riding (bearing constant 25°, acc = 8.0 m <= 12.0 m) -> locks & detects 2.0% rear puncture
            repeat(140) {
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 8.0, 25.0, 8.0, null, null, ts
                )
                fDist += 8.0
                rDist += 8.0
                ts += 1000L
            }
            assertTrue("Straight GNSS-only fallback must lock baseline", repository.dualWheelTpmsEstimator.isStartLocked)

            repeat(220) {
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 8.0, 25.0, 8.0, null, null, ts
                )
                fDist += 8.0
                rDist += 8.0 / 0.98
                ts += 1000L
            }
            val alert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("Straight GNSS-only fallback must detect genuine 2.0% rear puncture", alert)
            assertEquals("Rear Wheel Pressure Loss!", alert!!.title)
        }

    // REQ-SEN-037.3 / TST-SEN-037.3: Null yaw-rate pauses dual-wheel evaluation when GNSS accuracy is null/>12 m or bearing is missing
    @Test
    @Tst("TST-SEN-037.3")
    fun testNullYawRate_pausesWhenGnssAccuracyNullPoorOrBearingMissing_tstSen037_3() =
        runTest(testDispatcher) {
            val frontId = 981L
            val rearId = 982L
            repository.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher)
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 31L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 31L)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.105) { fDist }
            val rearDev = createWheelDevice(rearId, 2.105) { rDist }

            val invalidFallbacks = listOf(
                null to 10.0, // null accuracy MUST be rejected (aligned with REQ-SEN-034.2)
                15.0 to 10.0, // accuracy > 12.0 m MUST be rejected
                -1.0 to 10.0, // negative accuracy MUST be rejected
                Double.NaN to 10.0,
                4.0 to null, // missing bearing MUST be rejected
                4.0 to Double.NaN
            )

            var ts = 700_000L
            for ((acc, brg) in invalidFallbacks) {
                repeat(150) { idx ->
                    repository.processItpmsTelemetryTick(
                        listOf(frontDev, rearDev), null, acc, brg, 8.0, null, null, ts
                    )
                    if (idx == 0) testScheduler.advanceUntilIdle()
                    fDist += 8.4
                    rDist += 8.0
                    ts += 1000L
                }
            }
            assertFalse(
                "Dual-wheel estimator must pause (never default yaw-rate to 0.0) when gyro & valid GNSS bearing are unavailable",
                repository.dualWheelTpmsEstimator.isStartLocked
            )
            assertNull(WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())
        }

    // REQ-SEN-037.3 / TST-SEN-037.3: 6-point bearing-fallback reset across session start, gyro handoff, dt <= 0, gap > 5 s & mid-ride reset
    @Test
    @Tst("TST-SEN-037.3")
    fun testDualBearingFallback_clearsStateAcrossLifecycleAndTimestampBoundaries_tstSen037_3() =
        runTest(testDispatcher) {
            val frontId = 991L
            val rearId = 992L
            val rawDb = mutableMapOf(frontId to 2.105, rearId to 2.105)
            repository.configureItpmsForTesting(
                loader = { id -> rawDb[id] ?: 0.0 },
                ioDispatcher = testDispatcher
            )
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 32L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 32L)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.105) { fDist }
            val rearDev = createWheelDevice(rearId, 2.105) { rDist }

            var ts = 800_000L
            // Seed Workout 1 bearing = 0.0° and hydrate baselines
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 0.0, 8.0, null, null, ts)
            testScheduler.advanceUntilIdle()
            fDist += 8.0; rDist += 8.0; ts += 1000L

            // 1. onTrackingStarted() clears prior session bearing -> next tick at bearing=90° re-anchors cleanly (does NOT emit false turn)
            repository.onItpmsTrackingStartedForTesting()
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts)
            fDist += 8.0; rDist += 8.0; ts += 1000L
            // Follow with steady 90° ticks -> accumulates gated distance
            repeat(5) {
                repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts)
                fDist += 8.0; rDist += 8.0; ts += 1000L
            }
            val distBeforeGyro = repository.dualWheelTpmsEstimator.startGatedDistanceMeters
            assertTrue("Should accumulate straight distance after onTrackingStarted() bearing clear", distBeforeGyro > 0.0)

            // 2. Finite gyro tick clears stale bearing so next null-gyro tick re-anchors (1-tick pause) instead of using old bearing
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, 0.0, ts)
            fDist += 8.0; rDist += 8.0; ts += 1000L
            val distAfterGyro = repository.dualWheelTpmsEstimator.startGatedDistanceMeters
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts)
            assertEquals("First null-gyro tick after finite gyro handoff must pause to re-anchor bearing", distAfterGyro, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)

            // 3. Duplicate/non-monotonic timestamp (dtSec <= 0.0) clears bearing and pauses
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts) // dt = 0
            assertEquals(distAfterGyro, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)

            // 4. Gap > 5.0 s re-anchors cleanly and pauses on the gap tick
            ts += 1000L; fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts) // anchor
            ts += 7000L; fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts) // dt=7s > 5s -> pause & re-anchor
            assertEquals(distAfterGyro, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)

            // 5. Mid-ride reset (applyResolvedBaseline with -1.0) clears bearing state alongside dualWheelTpmsEstimator
            rawDb[frontId] = DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION
            DeviceDataRepository.notifyBaselineCircumferenceChanged(frontId)
            testScheduler.advanceUntilIdle()
            assertFalse(repository.dualWheelTpmsEstimator.isCalibrated)
            assertEquals(0.0, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)
        }

    // REQ-SEN-037.3 / TST-SEN-037.3 (Stage 6 Bounce 1 Finding 1): Frozen/stale GNSS bearing timestamp must NEVER fabricate 0.0 rad/s
    @Test
    @Tst("TST-SEN-037.3")
    fun testFrozenOrStaleGnssBearingTimestamp_pausesDualWheelEvaluationNeverFabricatesZeroYaw_tstSen037_3() =
        runTest(testDispatcher) {
            val frontId = 993L
            val rearId = 994L
            repository.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher)
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 33L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 33L)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.105) { fDist }
            val rearDev = createWheelDevice(rearId, 2.105) { rDist }

            var ts = 900_000L
            // Seed 3 fresh advancing GNSS bearing ticks (straight at 90°) so fallback is live
            repeat(3) { idx ->
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts, bearingTimestampMs = ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                fDist += 8.0; rDist += 8.0; ts += 1000L
            }
            val frozenBearingTs = ts - 1000L
            val distBeforeBlackout = repository.dualWheelTpmsEstimator.startGatedDistanceMeters

            // Simulate GPS satellite blackout / tunnel: cached bearing=90° & accuracy=4 m stay frozen at frozenBearingTs while turning
            repeat(200) {
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts,
                    bearingTimestampMs = frozenBearingTs
                )
                fDist += 8.4 // 5% cornering differential
                rDist += 8.0
                ts += 1000L
            }
            // Also verify 0L, null, and stale (> 5 s old) bearing timestamps pause evaluation
            for (badTs in listOf(0L, null, ts - 6_000L)) {
                repeat(20) {
                    repository.processItpmsTelemetryTick(
                        listOf(frontDev, rearDev), null, 4.0, 90.0, 8.0, null, null, ts,
                        bearingTimestampMs = badTs
                    )
                    fDist += 8.4; rDist += 8.0; ts += 1000L
                }
            }
            assertEquals(
                "Frozen/stale/missing GNSS bearing timestamps must pause dual-wheel accumulation completely",
                distBeforeBlackout,
                repository.dualWheelTpmsEstimator.startGatedDistanceMeters,
                1e-6
            )
            assertFalse(repository.dualWheelTpmsEstimator.isStartLocked)
            assertNull(WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())
        }

    // REQ-SEN-037.1 / TST-SEN-037.1 (Stage 6 Bounce 1 Finding 2): Missing wheel, null DISTANCE_m & TRACKING->PAUSED break segment cleanly
    @Test
    @Tst("TST-SEN-037.1")
    fun testWheelDisconnectNullDistanceAndTrackingPause_breakDualWheelSegmentAndBearingFallback_tstSen037_1() =
        runTest(testDispatcher) {
            val frontId = 995L
            val rearId = 996L
            repository.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher)
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 34L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 34L)

            var fDist: Double? = 0.0
            var rDist: Double? = 0.0
            val frontDev = mockk<MyRemoteDevice>(relaxed = true)
            val rearDev = mockk<MyRemoteDevice>(relaxed = true)
            val fSensor = mockk<MySensor<Number>>(relaxed = true)
            val rSensor = mockk<MySensor<Number>>(relaxed = true)
            every { frontDev.deviceId } returns frontId
            every { frontDev.deviceType } returns DeviceType.BIKE_SPEED
            every { frontDev.calibrationFactor } returns 2.105
            every { frontDev.getSensor(SensorType.DISTANCE_m) } returns fSensor
            every { fSensor.value } answers { fDist }
            every { rearDev.deviceId } returns rearId
            every { rearDev.deviceType } returns DeviceType.BIKE_SPEED
            every { rearDev.calibrationFactor } returns 2.105
            every { rearDev.getSensor(SensorType.DISTANCE_m) } returns rSensor
            every { rSensor.value } answers { rDist }

            var ts = 1_000_000L
            // 1. Lock baseline cleanly (~900 m)
            repeat(130) { idx ->
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, 0.0, ts
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                fDist = (fDist ?: 0.0) + 8.0; rDist = (rDist ?: 0.0) + 8.0; ts += 1000L
            }
            assertTrue(repository.dualWheelTpmsEstimator.isStartLocked)

            // 2. Rear disconnects (wheelDevices.size == 1) for 40 ticks while Front keeps rolling +320 m
            repeat(40) {
                repository.processItpmsTelemetryTick(listOf(frontDev), null, 4.0, 45.0, 8.0, null, 0.0, ts)
                fDist = (fDist ?: 0.0) + 8.0; ts += 1000L
            }
            // 3. Rear returns with deactivated null DISTANCE_m for 20 ticks while Front rolls +160 m
            val savedRear = rDist!!
            rDist = null
            repeat(20) {
                repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, 0.0, ts)
                fDist = (fDist ?: 0.0) + 8.0; ts += 1000L
            }
            // 4. Rear resumes cleanly + TRACKING -> PAUSED gap where Front rolls +80 m while Rear rolls +8 m
            rDist = savedRear + 8.0
            repeat(80) {
                repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, ts)
                fDist = (fDist ?: 0.0) + 8.0; rDist = (rDist ?: 0.0) + 8.0; ts += 1000L
            }
            repository.onItpmsTrackingPausedForTesting()
            fDist = (fDist ?: 0.0) + 80.0
            rDist = (rDist ?: 0.0) + 8.0
            ts += 3000L
            // Resume with straight 1:1 riding for 1 km -> zero false puncture alerts & clean ratio
            repeat(140) {
                repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, ts)
                fDist = (fDist ?: 0.0) + 8.0; rDist = (rDist ?: 0.0) + 8.0; ts += 1000L
            }
            assertNull(
                "Disconnect, null DISTANCE_m, and pause/resume gaps must break dual-wheel segments with zero false alerts",
                WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            )
            assertFalse(repository.dualWheelTpmsEstimator.frontAlertFired)
            assertFalse(repository.dualWheelTpmsEstimator.rearAlertFired)
            assertEquals(1.0, repository.dualWheelTpmsEstimator.currentRatio, 0.005)
        }

    // REQ-SEN-037.3 / TST-SEN-037.3 (Stage 6 Bounce 2 Finding 2): dtSec == 0.0 preserves prior bearing anchor for 0.5 Hz & phase-jitter fixes
    @Test
    @Tst("TST-SEN-037.3")
    fun testHalfHzAndPhaseJitterDuplicateBearingTimestamp_preservesAnchorAndComputesNextAdvancingRate_tstSen037_3() =
        runTest(testDispatcher) {
            val frontId = 997L
            val rearId = 998L
            repository.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher)
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = 35L)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = 35L)

            var fDist = 0.0
            var rDist = 0.0
            val frontDev = createWheelDevice(frontId, 2.105) { fDist }
            val rearDev = createWheelDevice(rearId, 2.105) { rDist }

            var ts = 1_200_000L
            // 1. 0.5 Hz cornering (20° every 2 s = 10°/s >= 5°/s, with dtSec == 0.0 duplicate tick between fixes):
            //    preserving prevDualBearingTimestampMs on dt == 0 lets the advancing tick compute 10°/s and reject turns
            var bearing = 0.0
            var lastFixTs = ts
            repeat(120) { idx ->
                if (idx % 2 == 0) {
                    lastFixTs = ts
                    bearing = (bearing + 20.0) % 360.0
                }
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, bearing, 8.0, null, null, ts,
                    bearingTimestampMs = lastFixTs
                )
                if (idx == 0) testScheduler.advanceUntilIdle()
                fDist += 8.4; rDist += 8.0; ts += 1000L
            }
            assertFalse("0.5 Hz cornering must stay gated out", repository.dualWheelTpmsEstimator.isStartLocked)
            assertEquals(0.0, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)

            // 2. Prove dtSec == 0.0 preserves bearing anchor (no wasted re-seed tick on next advancing fix):
            //    t0 (seed bearing) -> t1 (yaw=0, dual anchor) -> t2 (step +8 m) -> t3 (duplicate bTs=t2, dt=0 pause)
            //    -> t4 (advancing bTs=t4, dt=2s -> yaw=0 immediately, dual anchor) -> t5 (step +8 m!)
            val t0 = ts
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0, t0)
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0 + 1000L, t0 + 1000L)
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0 + 2000L, t0 + 2000L)
            val distBeforeDup = repository.dualWheelTpmsEstimator.startGatedDistanceMeters
            assertTrue("Should accumulate step before duplicate bTs", distBeforeDup > 0.0)
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0 + 3000L, t0 + 2000L) // dt=0
            assertEquals("dt=0 tick must pause", distBeforeDup, repository.dualWheelTpmsEstimator.startGatedDistanceMeters, 1e-6)
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0 + 4000L, t0 + 4000L) // dt=2s -> yaw=0
            fDist += 8.0; rDist += 8.0
            repository.processItpmsTelemetryTick(listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, t0 + 5000L, t0 + 5000L) // step +8m
            assertTrue(
                "Advancing tick immediately after dt==0 duplicate must compute bearing rate without wasted re-seed tick",
                repository.dualWheelTpmsEstimator.startGatedDistanceMeters > distBeforeDup
            )
            ts = t0 + 6000L; fDist += 8.0; rDist += 8.0

            // 3. Straight 1 Hz riding with periodic phase-jitter duplicate bearingTimestampMs (every 60th tick) -> locks & detects 2% puncture
            var prevValidTs = t0 + 5000L
            repeat(220) { idx ->
                val bTs = if (idx > 0 && idx % 60 == 0) prevValidTs else ts
                if (bTs == ts) prevValidTs = ts
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, ts,
                    bearingTimestampMs = bTs
                )
                fDist += 8.0; rDist += 8.0; ts += 1000L
            }
            assertTrue("Phase-jitter duplicate bTs must preserve anchor and lock baseline", repository.dualWheelTpmsEstimator.isStartLocked)

            repeat(340) { idx ->
                val bTs = if (idx > 0 && idx % 60 == 0) prevValidTs else ts
                if (bTs == ts) prevValidTs = ts
                repository.processItpmsTelemetryTick(
                    listOf(frontDev, rearDev), null, 4.0, 45.0, 8.0, null, null, ts,
                    bearingTimestampMs = bTs
                )
                fDist += 8.0; rDist += 8.0 / 0.98; ts += 1000L
            }
            val alert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("Phase-jitter GNSS fallback must detect genuine 2.0% rear puncture", alert)
            assertEquals("Rear Wheel Pressure Loss!", alert!!.title)
        }

    // REQ-SEN-038.1 / TST-SEN-038.1: Front & Rear (and fallback) WheelCircumferenceHistory persist across duplicate clearBreadcrumbs() with zero duplicates
    @Test
    @Tst("TST-SEN-038.1")
    fun testStopTrackingDuplicateClearBreadcrumbs_persistsFrontAndRearHistoryAndPreventsDuplicates_tstSen038_1() =
        runTest(testDispatcher) {
            val frontId = 1001L
            val rearId = 1002L
            val eqId = 77L
            val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
            val insertedRecords = mutableListOf<Triple<Long, WheelPosition, Int>>()
            every {
                mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any())
            } answers {
                insertedRecords.add(Triple(firstArg(), thirdArg(), arg(3)))
                insertedRecords.size.toLong()
            }
            EquipmentRepository.resetForTesting(mockEqRepo)

            repository.configureItpmsForTesting(
                loader = { 2.105 },
                ioDispatcher = testDispatcher,
                rawReader = { 2.105 },
                writer = { _, _ -> },
                historyReader = { emptyList() }
            )
            repository.setCachedWheelPosition(frontId, WheelPosition.FRONT, equipmentId = eqId)
            repository.setCachedWheelPosition(rearId, WheelPosition.REAR, equipmentId = eqId)

            val frontEst = repository.perDeviceItpmsEstimators.getOrPut(frontId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.105)
            }
            val rearEst = repository.perDeviceItpmsEstimators.getOrPut(rearId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.105)
            }
            frontEst.onGatedStep(2050.0, 2050.0 / 2.105)
            rearEst.onGatedStep(2050.0, 2050.0 / 2.092)
            assertTrue(frontEst.isStartLocked)
            assertTrue(rearEst.isStartLocked)

            // Simulate stopTracking() synchronous clearBreadcrumbs() + trackingModeReceiver(READY) clearBreadcrumbs()
            repository.clearBreadcrumbs()
            repository.clearBreadcrumbs()
            assertFalse(frontEst.isStartLocked)
            assertFalse(rearEst.isStartLocked)

            // PostWorkoutFinalizer persists both FRONT and REAR SOURCE_GNSS_AUTO records
            val ids = repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = 888_000L)
            assertEquals("Both Front and Rear records must persist", 2, ids.size)
            assertTrue(insertedRecords.any { it.first == eqId && it.second == WheelPosition.FRONT && it.third == 2105 })
            assertTrue(insertedRecords.any { it.first == eqId && it.second == WheelPosition.REAR && it.third == 2092 })

            // Second call must insert zero duplicates
            val secondIds = repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = 889_000L)
            assertTrue("Repeat persist must not duplicate records", secondIds.isEmpty())
            assertEquals(2, insertedRecords.size)

            // Fallback itpmsEstimator (UNSPECIFIED) also survives duplicate clearBreadcrumbs()
            repository.itpmsEstimator.onGatedStep(2050.0, 2050.0 / 2.118)
            assertTrue(repository.itpmsEstimator.isStartLocked)
            repository.clearBreadcrumbs()
            repository.clearBreadcrumbs()
            val fallbackIds = repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = 890_000L)
            assertEquals(1, fallbackIds.size)
            assertTrue(insertedRecords.any { it.first == eqId && it.second == WheelPosition.UNSPECIFIED && it.third == 2118 })
        }

    // REQ-SEN-038.2 / TST-SEN-038.2: Auto-Pause start (READY->PAUSED->TRACKING), late-init TRACKING->PAUSED, and discardPendingItpmsSnapshot()
    @Test
    @Tst("TST-SEN-038.2")
    fun testAutoPauseStartLateInitAndDiscardPendingSnapshot_preventsStaleLeaksWithoutMidRideWipe_tstSen038_2() =
        runTest(testDispatcher) {
            val sensorId = 1011L
            val eqId = 88L
            val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
            every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } returns 1L
            EquipmentRepository.resetForTesting(mockEqRepo)

            repository.configureItpmsForTesting(
                loader = { 2.100 },
                ioDispatcher = testDispatcher,
                rawReader = { 2.100 },
                writer = { _, _ -> },
                historyReader = { emptyList() }
            )
            repository.setCachedWheelPosition(sensorId, WheelPosition.FRONT, equipmentId = eqId)

            // 1. Explicit discardPendingItpmsSnapshot() drops snapshot from an aborted session immediately
            val est = repository.perDeviceItpmsEstimators.getOrPut(sensorId) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.100)
            }
            est.onGatedStep(2050.0, 2050.0 / 2.080)
            repository.clearBreadcrumbs()
            repository.discardPendingItpmsSnapshot()
            assertTrue(
                "discardPendingItpmsSnapshot() must prevent aborted snapshot persistence",
                repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = 1_000L).isEmpty()
            )

            // 2. Auto-Pause start (READY -> PAUSED -> TRACKING): READY->PAUSED clears stale snapshot & fires once;
            //    PAUSED->TRACKING must NOT re-wipe sparkline buffers
            val modeField = TrainingApplication::class.java.getDeclaredField("cTrackingMode").apply { isAccessible = true }
            val originalMode = modeField.get(null) as TrackingMode
            try {
                modeField.set(null, TrackingMode.READY)
                repository.trackingModeReceiver.onReceive(mockContext, null)

                est.onGatedStep(2050.0, 2050.0 / 2.075)
                repository.clearBreadcrumbs() // simulates unfinalized pending snapshot

                val buf = repository.registerSparklineBuffer(
                    sensorFieldId = 901L,
                    horizonSeconds = 60,
                    sensorType = SensorType.SPEED_mps,
                    filterType = com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
                    filterConstant = 1.0,
                    sourceDeviceName = null
                )
                buf.addSample(5.0f)

                // Transition READY -> PAUSED (Auto-Pause start)
                modeField.set(null, TrackingMode.PAUSED)
                repository.trackingModeReceiver.onReceive(mockContext, null)
                assertTrue("READY -> PAUSED must clear stale sparkline buffer", buf.getSamples().isEmpty())
                assertTrue(
                    "READY -> PAUSED must discard stale pending iTPMS snapshot",
                    repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = 2_000L).isEmpty()
                )

                // Add a sample while PAUSED, then resume PAUSED -> TRACKING -> must NOT wipe sparkline again
                buf.addSample(7.5f)
                modeField.set(null, TrackingMode.TRACKING)
                repository.trackingModeReceiver.onReceive(mockContext, null)
                assertEquals("PAUSED -> TRACKING must NOT re-trigger onTrackingStarted sparkline wipe", 1, buf.getSamples().size)

                // 3. Late repository init while already TRACKING followed by PAUSED must NOT falsely detect wasIdle
                BANALServiceRepository.resetForTesting(null)
                BANALServiceRepository.setDispatcherForTesting(testDispatcher)
                modeField.set(null, TrackingMode.TRACKING)
                val lateRepo = BANALServiceRepository.getInstance(mockContext)
                val lateBuf = lateRepo.registerSparklineBuffer(
                    sensorFieldId = 902L,
                    horizonSeconds = 60,
                    sensorType = SensorType.HR,
                    filterType = com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
                    filterConstant = 1.0,
                    sourceDeviceName = null
                )
                lateBuf.addSample(145f)
                modeField.set(null, TrackingMode.PAUSED)
                lateRepo.trackingModeReceiver.onReceive(mockContext, null)
                assertEquals(
                    "Late-init repo transitioning TRACKING -> PAUSED must NOT wipe mid-ride sparklines",
                    1,
                    lateBuf.getSamples().size
                )
            } finally {
                modeField.set(null, originalMode)
            }
        }

    // REQ-SEN-039.3 / TST-SEN-039.3: Persistent noisy multipath GNSS refuses Phase 1 lock and skips Devices.db & Equipment.db persistence
    @Test
    @Tst("TST-SEN-039.3")
    fun testNoisyMultipathGnssRide_refusesBaselineLockAndSkipsDbAndHistoryPersistence_tstSen039_3() =
        runTest(testDispatcher) {
            val sensorId = 1099L
            val eqId = 99L
            val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
            every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } returns 1L
            EquipmentRepository.resetForTesting(mockEqRepo)

            val writtenBaselines = mutableMapOf<Long, Double>()
            repository.configureItpmsForTesting(
                loader = null,
                ioDispatcher = testDispatcher,
                rawReader = { 0.0 },
                writer = { id, m -> writtenBaselines[id] = m },
                historyReader = { emptyList() }
            )
            repository.setCachedWheelPosition(sensorId, WheelPosition.REAR, equipmentId = eqId)

            var wheelDist = 0.0
            val calibration = 2.105
            val wheelDevice = createWheelDevice(sensorId, calibration) { wheelDist }
            val metersPerDegLat = 111194.92664455873
            var lat = 48.0
            var ts = 2_000_000L

            // Simulate 10 km (40 x 250 m blocks = 1,000 ticks @ 10 m/s) with severe +/-1.8% block-level multipath jitter
            for (blockIdx in 0 until 40) {
                val noisyCirc = if (blockIdx % 2 == 0) calibration * 1.018 else calibration * 0.982
                repeat(25) { tickInBlock ->
                    repository.processItpmsTelemetryTick(
                        wheelDevices = listOf(wheelDevice),
                        location = LatLng(lat, 11.0),
                        accuracyMeters = 3.5,
                        bearingDeg = 0.0,
                        speedMps = 10.0,
                        altitudeMeters = 500.0,
                        yawRateRadPerSec = 0.0,
                        timestampMs = ts
                    )
                    if (blockIdx == 0 && tickInBlock == 0) testScheduler.advanceUntilIdle()
                    lat += 10.0 / metersPerDegLat
                    wheelDist += (10.0 / noisyCirc) * calibration
                    ts += 1000L
                }
            }

            val est = repository.perDeviceItpmsEstimators[sensorId]!!
            assertFalse("Persistent severe multipath ride must keep isStartLocked == false", est.isStartLocked)
            assertEquals(com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS, est.calibrationBlockCount)
            assertNull("No false alert on non-converged noisy ride", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

            repository.clearBreadcrumbs()
            val insertedHistory = repository.persistConvergedCircumferences(equipmentId = eqId, timestampMs = ts)
            assertTrue("Non-converged noisy ride must persist ZERO Equipment.db history rows", insertedHistory.isEmpty())
            assertTrue("Non-converged noisy ride must persist ZERO Devices.db baselines", writtenBaselines.isEmpty())
        }

    // REQ-SEN-040.2, REQ-SEN-040.3, REQ-SEN-040.4 / TST-SEN-040.2, TST-SEN-040.3, TST-SEN-040.4
    @Test
    @Tst("TST-SEN-040.3")
    fun testBikePowerWheelCapableAndMultiBikeSharedHrmIntersection_tstSen040_3_4() = runTest(testDispatcher) {
        val hrmId = 100L
        val bikeAId = 10L
        val bikeBId = 20L
        val powerWheelBId = 201L
        val sharedWheelId = 202L

        val bikeAData = EquipmentDbHelper.EquipmentData(bikeAId, "Road A", com.atrainingtracker.banalservice.BSportType.BIKE, 3, null, null, false)
        val bikeBData = EquipmentDbHelper.EquipmentData(bikeBId, "Gravel B", com.atrainingtracker.banalservice.BSportType.BIKE, 0, null, null, false)
        val persisted = mutableListOf<Pair<Long, Int>>()
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.equipmentList } returns listOf(bikeAData, bikeBData)
        every { mockEqRepo.getDeviceIdsForEquipment(bikeAId) } returns listOf(hrmId, sharedWheelId)
        every { mockEqRepo.getDeviceIdsForEquipment(bikeBId) } returns listOf(hrmId, powerWheelBId, sharedWheelId)
        every { mockEqRepo.getDeviceWheelPositionsForEquipment(bikeBId) } returns mapOf(powerWheelBId to WheelPosition.REAR)
        every { mockEqRepo.getWheelPosition(bikeBId, powerWheelBId) } returns WheelPosition.REAR
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            persisted.add(firstArg<Long>() to arg<Int>(3))
            persisted.size.toLong()
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        val powerDev = mockk<MyRemoteDevice>(relaxed = true)
        val distSensor = mockk<MySensor<Double>>(relaxed = true)
        every { distSensor.value } returns 0.0
        every { powerDev.deviceId } returns powerWheelBId
        every { powerDev.deviceType } returns DeviceType.BIKE_POWER
        every { powerDev.calibrationFactor } returns 2.120
        every { powerDev.getSensor(SensorType.DISTANCE_m) } returns distSensor

        // Unbound MainActivity: feed event-driven raw GNSS samples for wheel-capable BIKE_POWER
        val writtenBaselines = mutableMapOf<Long, Double>()
        repository.configureItpmsForTesting(
            loader = { 0.0 }, ioDispatcher = testDispatcher,
            rawReader = { 0.0 }, writer = { id, m -> writtenBaselines[id] = m }, historyReader = { emptyList() }
        )
        val metersPerDegLat = 111_194.92664455873
        var lat = 48.0; var d = 0.0; var ts = 10_000L
        for (i in 0..220) {
            repository.onRawGnssItpmsSample(
                wheelDevices = listOf(powerDev),
                interpolatedWheelDistances = mapOf(powerWheelBId to d),
                location = LatLng(lat, 11.0), accuracyMeters = 4.5, bearingDeg = 0.0,
                speedMps = 10.0, altitudeMeters = 500.0, yawRateRadPerSec = 0.0, timestampMonoMs = ts
            )
            if (i == 0) testScheduler.advanceUntilIdle()
            lat += 10.0 / metersPerDegLat; d += (10.0 / 2.130) * 2.120; ts += 1_000L
        }
        assertTrue("Wheel-capable BIKE_POWER must lock via event-driven path", repository.perDeviceItpmsEstimators[powerWheelBId]!!.isStartLocked)

        // Persist with equipmentId = null (activeEquipmentId == null) -> intersects converged wheel IDs strictly to Bike B!
        val rows = repository.persistConvergedCircumferences(equipmentId = null, timestampMs = ts)
        assertEquals("Must persist strictly 1 history row to Bike B", 1, rows.size)
        assertEquals("Converged wheel-capable BIKE_POWER must persist under Bike B (20), never Bike A", bikeBId, persisted.first().first)
        assertEquals(2130, persisted.first().second)
        assertTrue("Learned baseline must also persist to Devices.db", writtenBaselines.containsKey(powerWheelBId))

        // Ambiguous wheel sensor linked to BOTH Bike A and Bike B -> persistConvergedCircumferences(null) must NOT pick Bike A arbitrarily
        persisted.clear()
        repository.clearBreadcrumbs()
        repository.discardPendingItpmsSnapshot()
        repository.perDeviceItpmsEstimators.clear()
        val sharedEst = repository.perDeviceItpmsEstimators.getOrPut(sharedWheelId) {
            com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.100)
        }
        sharedEst.onGatedStep(2050.0, 2050.0 / 2.110)
        val ambiguousRows = repository.persistConvergedCircumferences(equipmentId = null, timestampMs = ts + 1000L)
        assertTrue("Ambiguous wheel sensor linked to 2 bikes must NOT persist under an arbitrary bike", ambiguousRows.isEmpty())
        assertTrue(persisted.isEmpty())
    }

    // REQ-SEN-040.2 / TST-SEN-040.2: PAUSED breaks both single-wheel and dual-wheel segments without wiping completed blocks
    @Test
    @Tst("TST-SEN-040.2")
    fun testPausedMode_breaksAllSegmentsPreservingCompletedCalibrationBlocks_tstSen040_2() = runTest(testDispatcher) {
        val devId = 555L
        val est = repository.perDeviceItpmsEstimators.getOrPut(devId) {
            com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(2.105)
        }
        est.onGatedStep(1000.0, 1000.0 / 2.105) // 4 completed 250 m blocks
        assertEquals(4, est.calibrationBlockCount)

        repository.onItpmsNonTrackingTick(TrackingMode.PAUSED)
        assertEquals("PAUSED must preserve completed calibration blocks while breaking in-flight segment", 4, est.calibrationBlockCount)
        assertFalse(est.isStartLocked)
    }

    // REQ-SEN-041.3 / TST-SEN-041.3: Full 2-short-ride carry-over lifecycle, 3-trigger dedup & zero-new-block TTL non-refresh
    @Test
    @Tst("TST-SEN-041.3")
    fun testTwoShortRidesCarryOver_saves4OnRide1RestoresOnceLocksOnRide2PersistsAndClears_tstSen041_3() = runTest(testDispatcher) {
        val devId = 31L
        val bikeAId = 13L
        val t1 = 1_700_000_000_000L
        val t2 = t1 + 5L * 86_400_000L
        val t3 = t1 + 6L * 86_400_000L
        var nowMs = t1

        val carryOverMemory = mutableMapOf<Pair<Long, Long>, Pair<List<com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock>, Long>>()
        var loadCalls = 0
        val writtenBaselines = mutableMapOf<Long, Double>()
        val persistedHistory = mutableListOf<Triple<Long, WheelPosition, Int>>()

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            persistedHistory.add(Triple(firstArg(), thirdArg(), arg(3)))
            persistedHistory.size.toLong()
        }
        every { mockEqRepo.getWheelPosition(bikeAId, devId) } returns WheelPosition.FRONT
        EquipmentRepository.resetForTesting(mockEqRepo)

        repository.configureItpmsForTesting(
            loader = { 0.0 },
            ioDispatcher = testDispatcher,
            rawReader = { writtenBaselines[it] ?: 0.0 },
            writer = { id, meters -> writtenBaselines[id] = meters },
            historyReader = { emptyList() },
            carryOverReader = { d, e, now ->
                loadCalls++
                val entry = carryOverMemory[Pair(d, e)]
                if (entry != null && (now - entry.second) <= com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore.TTL_MS) {
                    entry.first
                } else emptyList()
            },
            carryOverWriter = { d, e, blocks, ts -> carryOverMemory[Pair(d, e)] = Pair(blocks, ts) },
            carryOverPairClearer = { d, e -> carryOverMemory.remove(Pair(d, e)) },
            carryOverDeviceClearer = { d -> carryOverMemory.keys.removeAll { it.first == d } },
            clockProvider = { nowMs }
        )
        repository.setCachedWheelPosition(devId, WheelPosition.FRONT, bikeAId)

        // Ride #1: 4 completed 250 m blocks -> normal stop fires duplicate clearBreadcrumbs() BEFORE PostWorkoutFinalizer
        repository.onItpmsTrackingStartedForTesting()
        advanceUntilIdle()
        val est1 = repository.perDeviceItpmsEstimators.getOrPut(devId) {
            com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
        }
        repeat(4) { est1.onGatedStep(250.0, 250.0 / 2.110) }
        assertEquals(4, est1.calibrationBlockCount)
        assertFalse(est1.isStartLocked)

        repository.clearBreadcrumbs()
        repository.clearBreadcrumbs() // duplicate READY broadcast must preserve pending partial snapshot
        val ride1Rows = repository.persistConvergedCircumferences(equipmentId = bikeAId, timestampMs = t1)
        assertTrue("Ride #1 must write 0 premature history rows", ride1Rows.isEmpty())
        assertTrue("Ride #1 must write 0 premature baselines", writtenBaselines.isEmpty())
        val savedAfterRide1 = carryOverMemory[Pair(devId, bikeAId)]
        assertNotNull("Ride #1 must persist 4 carry-over blocks", savedAfterRide1)
        assertEquals(4, savedAfterRide1!!.first.size)
        assertEquals(t1, savedAfterRide1.second)

        // Intermediate zero-new-block ride at t2: restores 4 blocks, adds 0 new blocks -> MUST NOT refresh TTL timestamp t1
        nowMs = t2
        repository.onItpmsTrackingStartedForTesting()
        advanceUntilIdle()
        assertEquals(4, repository.perDeviceItpmsEstimators[devId]?.calibrationBlockCount)
        repository.clearBreadcrumbs()
        repository.persistConvergedCircumferences(equipmentId = bikeAId, timestampMs = t2)
        assertEquals("Zero-new-block ride must NOT refresh carry-over updatedAtMs", t1, carryOverMemory[Pair(devId, bikeAId)]?.second)

        // Ride #2 at t3: triggers onTrackingStarted + GNSS ticks -> deduped single carry-over load, 4 more blocks -> locks & clears
        nowMs = t3
        loadCalls = 0
        repository.onItpmsTrackingStartedForTesting()
        advanceUntilIdle()
        val dev = mockk<com.atrainingtracker.banalservice.devices.MyRemoteDevice>(relaxed = true)
        every { dev.deviceId } returns devId
        every { dev.calibrationFactor } returns 2.110
        // Trigger additional GNSS tick to prove 3-trigger dedup does not double-load carry-over
        repository.onRawGnssItpmsSample(
            wheelDevices = listOf(dev),
            interpolatedWheelDistances = mapOf(devId to 0.0),
            location = com.google.android.gms.maps.model.LatLng(48.0, 11.0),
            accuracyMeters = 4.0, bearingDeg = 0.0, speedMps = 8.0, altitudeMeters = 500.0,
            yawRateRadPerSec = 0.0, timestampMonoMs = 1_000L
        )
        advanceUntilIdle()
        assertEquals("Carry-over loader must execute at most once per device per session", 1, loadCalls)
        val est2 = repository.perDeviceItpmsEstimators[devId]!!
        assertEquals(4, est2.calibrationBlockCount)
        repeat(4) { est2.onGatedStep(250.0, 250.0 / 2.110) }
        assertTrue("4 carried + 4 new blocks must lock on Ride #2", est2.isStartLocked)

        repository.clearBreadcrumbs()
        val ride2Rows = repository.persistConvergedCircumferences(equipmentId = bikeAId, timestampMs = t3)
        assertEquals(1, ride2Rows.size)
        assertEquals(2110, persistedHistory.single().third)
        assertEquals(2.110, writtenBaselines[devId]!!, 0.002)
        assertNull("Carry-over buffer must be cleared after locking on Ride #2", carryOverMemory[Pair(devId, bikeAId)])
    }

    // REQ-SEN-041.3 & .4 / TST-SEN-041.3 & .4: Aborted-ride exclusion, idle no-op, explicit-reset race & Bike B reset isolation
    @Test
    @Tst("TST-SEN-041.4")
    fun testCarryOver_abortExclusionExplicitResetRaceAndCrossBikeIsolation_tstSen041_3_4() = runTest(testDispatcher) {
        val devId = 32L
        val bikeAId = 13L
        val bikeBId = 20L
        val carryOverMemory = mutableMapOf<Pair<Long, Long>, List<com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock>>()
        var loadCalls = 0

        repository.configureItpmsForTesting(
            loader = { -1.0 }, // simulates explicit baseline reset when refreshed
            ioDispatcher = testDispatcher,
            rawReader = { 0.0 },
            writer = { _, _ -> },
            historyReader = { emptyList() },
            carryOverReader = { d, e, _ ->
                loadCalls++
                carryOverMemory[Pair(d, e)].orEmpty()
            },
            carryOverWriter = { d, e, blocks, _ -> carryOverMemory[Pair(d, e)] = blocks },
            carryOverPairClearer = { d, e -> carryOverMemory.remove(Pair(d, e)) },
            carryOverDeviceClearer = { d -> carryOverMemory.keys.removeAll { it.first == d } },
            clockProvider = { 1_700_000_000_000L }
        )

        // 1. Aborted / !TrackerService.isRunning() ride -> clearBreadcrumbs + discardPendingItpmsSnapshot must NOT persist blocks
        repository.setCachedWheelPosition(devId, WheelPosition.REAR, bikeAId)
        val abortedEst = repository.perDeviceItpmsEstimators.getOrPut(devId) {
            com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
        }
        repeat(4) { abortedEst.onGatedStep(250.0, 250.0 / 2.100) }
        repository.clearBreadcrumbs()
        repository.discardPendingItpmsSnapshot()
        repository.persistConvergedCircumferences(equipmentId = bikeAId, timestampMs = 1_700_000_000_000L)
        assertTrue("Aborted ride must NOT write carry-over blocks", carryOverMemory.isEmpty())

        // 2. Cross-bike isolation: riding Bike A with 3 live blocks; resetting/deleting Bike B must NOT wipe Bike A live blocks
        repository.onItpmsTrackingStartedForTesting()
        advanceUntilIdle()
        val liveBikeAEst = repository.perDeviceItpmsEstimators.getOrPut(devId) {
            com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
        }
        repeat(3) { liveBikeAEst.onGatedStep(250.0, 250.0 / 2.100) }
        assertEquals(3, liveBikeAEst.calibrationBlockCount)

        repository.onItpmsEquipmentCarryOverCleared(bikeBId)
        assertEquals("Resetting/deleting Bike B must NOT wipe live Bike A calibration blocks", 3, liveBikeAEst.calibrationBlockCount)

        // Resetting active Bike A DOES wipe unlocked in-memory calibration blocks
        repository.onItpmsEquipmentCarryOverCleared(bikeAId)
        assertEquals("Resetting active Bike A must clear live unlocked calibration blocks", 0, liveBikeAEst.calibrationBlockCount)

        // 3. Explicit baseline reset clears persisted carry-over and resets in-memory estimator
        carryOverMemory[Pair(devId, bikeAId)] = listOf(com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.100, 0.04))
        repeat(2) { liveBikeAEst.onGatedStep(250.0, 250.0 / 2.100) }
        repository.refreshItpmsBaselineForDevice(devId)
        advanceUntilIdle()
        assertEquals(0, liveBikeAEst.calibrationBlockCount)
        assertTrue("Explicit baseline reset must clear persisted carry-over for device", carryOverMemory.isEmpty())

        // 4. In-flight async carry-over load cancelled by concurrent explicit equipment reset must be discarded
        val staleCarryOver = List(4) { com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.100, 0.04) }
        carryOverMemory[Pair(devId, bikeAId)] = staleCarryOver
        loadCalls = 0
        repository.onItpmsTrackingStartedForTesting() // enqueues async carry-over load on testDispatcher
        repository.onItpmsEquipmentCarryOverCleared(bikeAId) // bumps explicitEquipmentResetGenerations before IO completes
        advanceUntilIdle()
        assertTrue("Queued carry-over loader ran under race test", loadCalls >= 1)
        assertEquals("Stale in-flight carry-over load must be rejected after explicit equipment reset", 0, liveBikeAEst.calibrationBlockCount)

        // 5. Device unpair/delete clears in-memory estimator & pending carry-over
        repeat(2) { liveBikeAEst.onGatedStep(250.0, 250.0 / 2.100) }
        repository.onItpmsDeviceUnpairedOrDeleted(devId)
        assertNull("Unpaired/deleted device estimator must be removed", repository.perDeviceItpmsEstimators[devId])
    }

    // REQ-SEN-041.3 / TST-SEN-041.3 (Bounce 1/5): Bike A -> Bike B stale activeEquipmentId recovery, eviction & idle no-op
    @Test
    @Tst("TST-SEN-041.3")
    fun testBikeSwitchStaleActiveEquipment_evictsWrongBikeCarryOverRestoresBikeBAndIdleNoOp_tstSen041_3() =
        runTest(testDispatcher) {
            val bikeAOnlyDev = 30L
            val sharedDev = 31L
            val bikeBOnlyDev = 32L
            val bikeAId = 13L
            val bikeBId = 20L
            val queriedPairs = mutableListOf<Pair<Long, Long>>()
            val carryOverMemory = mutableMapOf(
                Pair(sharedDev, bikeAId) to List(4) {
                    com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.100, 0.04)
                },
                Pair(sharedDev, bikeBId) to List(2) {
                    com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.240, 0.04)
                },
                Pair(bikeBOnlyDev, bikeBId) to List(3) {
                    com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.245, 0.04)
                }
            )

            repository.configureItpmsForTesting(
                loader = { 0.0 },
                ioDispatcher = testDispatcher,
                rawReader = { 0.0 },
                writer = { _, _ -> },
                historyReader = { emptyList() },
                carryOverReader = { d, e, _ ->
                    queriedPairs.add(Pair(d, e))
                    carryOverMemory[Pair(d, e)].orEmpty()
                },
                carryOverWriter = { d, e, blocks, _ -> carryOverMemory[Pair(d, e)] = blocks },
                carryOverPairClearer = { d, e -> carryOverMemory.remove(Pair(d, e)) },
                carryOverDeviceClearer = { d -> carryOverMemory.keys.removeAll { it.first == d } },
                clockProvider = { 1_700_000_000_000L }
            )

            // 1. Idle onActiveEquipmentResolved(null) and empty-devices resolvedEqId must be strict no-ops
            repository.simulateActiveEquipmentResolvedForTesting(null, emptyList())
            repository.simulateActiveEquipmentResolvedForTesting(bikeAId, emptyList())
            advanceUntilIdle()
            assertTrue("Idle/empty-device onActiveEquipmentResolved must not query carry-over", queriedPairs.isEmpty())

            // 2. Prior Ride #1 left stale Bike A activeEquipmentId=13L and disconnected bikeAOnlyDev=30L in estimator map
            repository.setCachedWheelPosition(bikeAOnlyDev, WheelPosition.FRONT, bikeAId)
            repository.perDeviceItpmsEstimators[bikeAOnlyDev] =
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator(0.0)
            repository.clearBreadcrumbs() // leaves activeEquipmentId=13L stale

            // 3. Ride #2 starts on Bike B with active [sharedDev=31L, bikeBOnlyDev=32L] BEFORE refreshWheelPositionsCache finishes
            repository.simulateActiveEquipmentResolvedForTesting(bikeAId, listOf(sharedDev, bikeBOnlyDev))
            queriedPairs.clear()
            repository.onItpmsTrackingStartedForTesting()
            advanceUntilIdle()

            // Verify disconnected bikeAOnlyDev (30L) was NOT spuriously queried
            assertFalse("Disconnected prior-ride sensor must not be queried", queriedPairs.any { it.first == bikeAOnlyDev })
            // Shared sensor momentarily restored stale Bike A blocks (4 blocks @ 2.100m); bikeBOnlyDev queried (32L, 13L) -> empty
            assertEquals(4, repository.perDeviceItpmsEstimators[sharedDev]?.calibrationBlockCount)
            assertEquals(0, repository.perDeviceItpmsEstimators[bikeBOnlyDev]?.calibrationBlockCount ?: 0)

            // 4. Async refreshWheelPositionsCache resolves true Bike B (20L) moments later
            repository.simulateActiveEquipmentResolvedForTesting(bikeBId, listOf(sharedDev, bikeBOnlyDev))
            advanceUntilIdle()

            // Shared sensor MUST have evicted Bike A's 2.100m blocks and loaded Bike B's 2 blocks @ 2.240m
            val sharedBlocks = repository.perDeviceItpmsEstimators[sharedDev]!!.exportPartialCalibrationBlocks()
            assertEquals("Shared sensor must hold Bike B's 2 blocks (Bike A's 4 blocks evicted)", 2, sharedBlocks.size)
            assertEquals(2.240, sharedBlocks[0].circumferenceMeters, 1e-6)

            // Bike B-only sensor MUST NOT be permanently locked out by earlier (32L, 13L) miss -> restores 3 blocks @ 2.245m
            val bikeBBlocks = repository.perDeviceItpmsEstimators[bikeBOnlyDev]!!.exportPartialCalibrationBlocks()
            assertEquals("Bike B-only sensor must restore its 3 Bike B carry-over blocks", 3, bikeBBlocks.size)
            assertEquals(2.245, bikeBBlocks[0].circumferenceMeters, 1e-6)

            // 5. Resolving activeEquipmentId to null (ambiguous multi-bike) evicts stale carry-over without new loads
            val callsBeforeNull = queriedPairs.size
            repository.simulateActiveEquipmentResolvedForTesting(null, listOf(sharedDev))
            advanceUntilIdle()
            assertEquals("Null equipment resolution must not issue carry-over loads", callsBeforeNull, queriedPairs.size)
            assertEquals(0, repository.perDeviceItpmsEstimators[sharedDev]?.calibrationBlockCount)
        }

    // REQ-SEN-041.3 / TST-SEN-041.3 (Bounce 2/5): Single-bike disconnect, multi-bike secondary drop & late switch preserve live blocks
    @Test
    @Tst("TST-SEN-041.3")
    fun testMidRideDisconnectSecondaryDropAndLateBikeDisambiguation_preservesLiveBlocks_tstSen041_3() =
        runTest(testDispatcher) {
            val sharedDev = 31L
            val bikeBOnlyDev = 32L
            val bikeAId = 13L
            val bikeBId = 20L
            val tNow = 1_700_000_000_000L
            val carryOverMemory = mutableMapOf(
                Pair(sharedDev, bikeAId) to List(4) {
                    com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.100, 0.04)
                },
                Pair(sharedDev, bikeBId) to List(2) {
                    com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.242, 0.04)
                }
            )
            val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
            EquipmentRepository.resetForTesting(mockEqRepo)

            repository.configureItpmsForTesting(
                loader = { 0.0 },
                ioDispatcher = testDispatcher,
                rawReader = { 0.0 },
                writer = { _, _ -> },
                historyReader = { emptyList() },
                carryOverReader = { d, e, _ -> carryOverMemory[Pair(d, e)].orEmpty() },
                carryOverWriter = { d, e, blocks, _ -> carryOverMemory[Pair(d, e)] = blocks },
                carryOverPairClearer = { d, e -> carryOverMemory.remove(Pair(d, e)) },
                carryOverDeviceClearer = { d -> carryOverMemory.keys.removeAll { it.first == d } },
                clockProvider = { tNow }
            )

            // (a) Single-bike disconnect/sleep before Stop preserves 4 carry-over + 3 live = 7 blocks
            repository.setCachedWheelPosition(sharedDev, WheelPosition.FRONT, bikeAId)
            repository.simulateActiveEquipmentResolvedForTesting(bikeAId, listOf(sharedDev))
            repository.onItpmsTrackingStartedForTesting()
            advanceUntilIdle()
            val estSingle = repository.perDeviceItpmsEstimators[sharedDev]!!
            repeat(3) { estSingle.onGatedStep(250.0, 250.0 / 2.100) }
            assertEquals(7, estSingle.calibrationBlockCount)
            assertEquals(3, estSingle.totalCalibrationBlocksCompleted)

            // Sensor sleeps / disconnects -> activeDeviceIds empty, resolvedEqId = null
            repository.simulateActiveEquipmentResolvedForTesting(null, emptyList())
            advanceUntilIdle()
            assertEquals("Mid-ride/pre-stop disconnect must preserve all 7 blocks", 7, estSingle.calibrationBlockCount)
            assertEquals("Mid-ride/pre-stop disconnect must preserve live block count", 3, estSingle.totalCalibrationBlocksCompleted)

            // Tapping Stop persists all 7 blocks to carry-over
            repository.clearBreadcrumbs()
            repository.persistConvergedCircumferences(equipmentId = bikeAId, timestampMs = tNow)
            assertEquals(7, carryOverMemory[Pair(sharedDev, bikeAId)]?.size)

            // (b) Multi-bike secondary-sensor drop mid-ride preserves carry-over + 2 live blocks
            repository.setCachedWheelPosition(sharedDev, WheelPosition.FRONT, bikeBId)
            repository.simulateActiveEquipmentResolvedForTesting(bikeBId, listOf(sharedDev, bikeBOnlyDev))
            repository.onItpmsTrackingStartedForTesting()
            advanceUntilIdle()
            val estMulti = repository.perDeviceItpmsEstimators[sharedDev]!!
            assertEquals(2, estMulti.calibrationBlockCount)
            repeat(2) { estMulti.onGatedStep(250.0, 250.0 / 2.242) }
            assertEquals(4, estMulti.calibrationBlockCount)
            assertEquals(2, estMulti.totalCalibrationBlocksCompleted)

            // Secondary sensor 32L drops -> only shared sensor 31L remains active -> ambiguous null
            repository.simulateActiveEquipmentResolvedForTesting(null, listOf(sharedDev))
            advanceUntilIdle()
            assertEquals("Secondary-sensor drop mid-ride must preserve 2 carry-over + 2 live blocks", 4, estMulti.calibrationBlockCount)
            assertEquals(2, estMulti.totalCalibrationBlocksCompleted)

            // (c) Late concrete bike switch (13L -> 20L) after 1 live block evicts Bike A carry-over, preserves live block & prepends Bike B carry-over
            carryOverMemory[Pair(sharedDev, bikeAId)] = List(4) {
                com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator.CalibrationBlock(2.100, 0.04)
            }
            repository.clearBreadcrumbs()
            repository.discardPendingItpmsSnapshot()
            repository.simulateActiveEquipmentResolvedForTesting(bikeAId, listOf(sharedDev))
            repository.onItpmsTrackingStartedForTesting()
            advanceUntilIdle()
            val estLate = repository.perDeviceItpmsEstimators[sharedDev]!!
            assertEquals(4, estLate.calibrationBlockCount) // stale Bike A carry-over loaded
            estLate.onGatedStep(250.0, 250.0 / 2.240) // 1 genuine live Bike B block
            assertEquals(5, estLate.calibrationBlockCount)
            assertEquals(1, estLate.totalCalibrationBlocksCompleted)

            // Bike B's second sensor connects -> concrete Bike B (20L) resolves
            repository.simulateActiveEquipmentResolvedForTesting(bikeBId, listOf(sharedDev, bikeBOnlyDev))
            advanceUntilIdle()
            val blocksAfterSwitch = estLate.exportPartialCalibrationBlocks()
            assertEquals("Must have 2 Bike B carry-over + 1 preserved live block = 3", 3, blocksAfterSwitch.size)
            assertEquals("Preserved live block count must remain 1", 1, estLate.totalCalibrationBlocksCompleted)
            assertEquals(2.242, blocksAfterSwitch[0].circumferenceMeters, 1e-6)
            assertEquals(2.242, blocksAfterSwitch[1].circumferenceMeters, 1e-6)
            assertEquals(2.240, blocksAfterSwitch[2].circumferenceMeters, 1e-6)
        }
}
