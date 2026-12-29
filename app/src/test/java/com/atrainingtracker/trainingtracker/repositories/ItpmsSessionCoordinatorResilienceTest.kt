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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.DualWheelTpmsEstimator
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Behavioral regression tests for `REQ-STB-045.4` (`TST-STB-045.4`, `ATT-10141`):
 * - `CancellationException` propagation from `carryOverClearDevice` in `loadAndApplyBaseline()`
 * - Post-persist generation-fenced snapshot clearing in `persistConvergedCircumferences()`
 *   (preserving snapshots on throw/`-1L`/`equipmentId == null`, partial-failure non-duplicating retry,
 *   superseded fallback zero-duplicate repeat call, and session-generation fence)
 * - Null-Island GPS and non-finite `dist`/`fDist`/`rDist` rejection in GNSS & dual-wheel ticks
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItpmsSessionCoordinatorResilienceTest {

    private lateinit var mockContext: Context
    private lateinit var itpmsEstimator: IndirectTpmsEstimator
    private lateinit var perDeviceEstimators: ConcurrentHashMap<Long, IndirectTpmsEstimator>
    private lateinit var dualWheelEstimator: DualWheelTpmsEstimator

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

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
        itpmsEstimator = IndirectTpmsEstimator()
        perDeviceEstimators = ConcurrentHashMap()
        dualWheelEstimator = spyk(DualWheelTpmsEstimator())

        EquipmentRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.consumeTpmsAlert()
        EquipmentRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun lockEstimator(estimator: IndirectTpmsEstimator, circMeters: Double) {
        repeat(IndirectTpmsEstimator.MIN_CALIBRATION_BLOCKS + 2) {
            estimator.onGatedStep(250.0, 250.0 / circMeters)
        }
        assertTrue("Estimator must be locked", estimator.isStartLocked)
    }

    private fun addPartialBlocks(estimator: IndirectTpmsEstimator, circMeters: Double, count: Int = 2) {
        repeat(count) {
            estimator.onGatedStep(250.0, 250.0 / circMeters)
        }
        assertFalse("Estimator must remain unlocked with partial blocks", estimator.isStartLocked)
        assertTrue(estimator.totalCalibrationBlocksCompleted > 0)
    }

    private fun createWheelDevice(
        deviceId: Long,
        calibrationMeters: Double = 2.100,
        distanceProvider: () -> Double
    ): MyRemoteDevice {
        val device = mockk<MyRemoteDevice>(relaxed = true)
        val sensor = mockk<MySensor<Double>>(relaxed = true)
        every { sensor.value } answers { distanceProvider() }
        every { device.deviceId } returns deviceId
        every { device.deviceType } returns DeviceType.BIKE_SPEED
        every { device.calibrationFactor } returns calibrationMeters
        every { device.getSensor(SensorType.DISTANCE_m) } returns sensor
        return device
    }

    @Test
    @Tst("TST-STB-045.4")
    fun loadAndApplyBaseline_propagatesCancellationExceptionFromCarryOverClearDevice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val supervisor = SupervisorJob()
        val scope = CoroutineScope(dispatcher + supervisor)
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(101L) }
        )

        val cancelledSeen = AtomicBoolean(false)
        coordinator.configureForTesting(
            loader = { -1.0 }, // Explicit reset sentinel
            ioDispatcher = dispatcher,
            carryOverDeviceClearer = { throw CancellationException("Coroutine cancelled during clear") }
        )

        // Track the launched child job under supervisor to confirm CancellationException was rethrown
        coordinator.refreshBaselineForDevice(101L)
        val childJob = supervisor.children.firstOrNull()
        childJob?.invokeOnCompletion { cause ->
            if (cause is CancellationException) cancelledSeen.set(true)
        }
        advanceUntilIdle()

        assertTrue(
            "CancellationException from carryOverClearDevice must NOT be swallowed by runCatching",
            cancelledSeen.get()
        )
        supervisor.cancel()
    }

    @Test
    @Tst("TST-STB-045.4")
    fun persistConvergedCircumferences_preservesSnapshotsWhenEquipmentUnresolvedAndRetriesCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(101L, 102L) }
        )

        val savedPartials = mutableMapOf<Pair<Long, Long>, List<IndirectTpmsEstimator.CalibrationBlock>>()
        val clearedPairs = mutableListOf<Pair<Long, Long>>()
        coordinator.configureForTesting(
            ioDispatcher = dispatcher,
            rawReader = { 2.100 },
            carryOverWriter = { devId, eqId, blocks, _ -> savedPartials[Pair(devId, eqId)] = blocks },
            carryOverPairClearer = { devId, eqId -> clearedPairs.add(Pair(devId, eqId)) }
        )

        val est101 = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.105) }
        val est102 = IndirectTpmsEstimator(2.100).also { addPartialBlocks(it, 2.110, 2) }
        perDeviceEstimators[101L] = est101
        perDeviceEstimators[102L] = est102
        coordinator.clearSession()

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } returns 501L
        EquipmentRepository.resetForTesting(mockEqRepo)

        // First call: equipment unresolved -> must return emptyList WITHOUT clearing snapshots
        val unresolved = coordinator.persistConvergedCircumferences(
            targetEquipmentId = null,
            positionLookup = { _, _ -> WheelPosition.FRONT },
            timestampMs = 1_000L,
            fallbackEquipmentResolver = { null }
        )
        assertTrue(unresolved.isEmpty())
        assertTrue(savedPartials.isEmpty())
        assertTrue(clearedPairs.isEmpty())

        // Second call once equipment resolves -> must persist both locked 101 and partial 102
        val persisted = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 77L,
            positionLookup = { _, devId -> if (devId == 101L) WheelPosition.FRONT else WheelPosition.REAR },
            timestampMs = 2_000L
        )
        assertEquals(listOf(501L), persisted)
        assertEquals(listOf(Pair(101L, 77L)), clearedPairs)
        assertTrue("Partial blocks for 102 must be saved once equipment resolves", savedPartials.containsKey(Pair(102L, 77L)))
    }

    @Test
    @Tst("TST-STB-045.4")
    fun persistConvergedCircumferences_partialFailureAndMinusOneRetriedWithoutDuplicatingSucceededDevices() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(101L, 102L) }
        )

        val clearedPairs = mutableListOf<Pair<Long, Long>>()
        coordinator.configureForTesting(
            ioDispatcher = dispatcher,
            rawReader = { 2.100 },
            carryOverPairClearer = { devId, eqId -> clearedPairs.add(Pair(devId, eqId)) }
        )

        perDeviceEstimators[101L] = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.105) }
        perDeviceEstimators[102L] = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.115) }
        coordinator.clearSession()

        val insertCalls = mutableListOf<WheelPosition>()
        val failRearMode = AtomicReference("THROW")
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            val pos = thirdArg<WheelPosition>()
            insertCalls.add(pos)
            if (pos == WheelPosition.REAR) {
                when (failRearMode.get()) {
                    "THROW" -> throw IllegalStateException("SQLite busy")
                    "MINUS_ONE" -> -1L
                    else -> 202L
                }
            } else {
                101L
            }
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        // Attempt 1: FRONT (101) succeeds, REAR (102) throws
        try {
            coordinator.persistConvergedCircumferences(
                targetEquipmentId = 77L,
                positionLookup = { _, devId -> if (devId == 101L) WheelPosition.FRONT else WheelPosition.REAR },
                timestampMs = 1_000L
            )
            fail("Expected DB exception to propagate")
        } catch (_: IllegalStateException) {
            // Expected
        }
        assertEquals("Only succeeded device 101 must clear carry-over", listOf(Pair(101L, 77L)), clearedPairs)

        // Attempt 2: REAR (102) returns -1L -> FRONT must NOT be duplicated, REAR still preserved
        failRearMode.set("MINUS_ONE")
        val attempt2 = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 77L,
            positionLookup = { _, devId -> if (devId == 101L) WheelPosition.FRONT else WheelPosition.REAR },
            timestampMs = 2_000L
        )
        assertTrue(attempt2.isEmpty())
        assertEquals(
            "FRONT must NOT be re-inserted on retry",
            listOf(WheelPosition.FRONT, WheelPosition.REAR, WheelPosition.REAR),
            insertCalls
        )

        // Attempt 3: REAR succeeds -> completes without duplicating FRONT
        failRearMode.set("OK")
        val attempt3 = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 77L,
            positionLookup = { _, devId -> if (devId == 101L) WheelPosition.FRONT else WheelPosition.REAR },
            timestampMs = 3_000L
        )
        assertEquals(listOf(202L), attempt3)
        assertEquals(listOf(Pair(101L, 77L), Pair(102L, 77L)), clearedPairs)

        // Attempt 4: everything drained -> zero further inserts
        val attempt4 = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 77L,
            positionLookup = { _, devId -> if (devId == 101L) WheelPosition.FRONT else WheelPosition.REAR },
            timestampMs = 4_000L
        )
        assertTrue(attempt4.isEmpty())
    }

    @Test
    @Tst("TST-STB-045.4")
    fun persistConvergedCircumferences_clearsSupersededFallbackAndHonorsGenerationFence() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(101L) }
        )
        coordinator.configureForTesting(ioDispatcher = dispatcher, rawReader = { 2.100 })

        // Lock BOTH per-device estimator AND fallback estimator before clearSession()
        perDeviceEstimators[101L] = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.105) }
        lockEstimator(itpmsEstimator, 2.105)
        coordinator.clearSession()

        val insertedPositions = mutableListOf<WheelPosition>()
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            insertedPositions.add(thirdArg())
            100L + insertedPositions.size
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        // First call persists per-device FRONT row and must clear superseded fallback
        val first = coordinator.persistConvergedCircumferences(77L, { _, _ -> WheelPosition.FRONT }, 1_000L)
        assertEquals(1, first.size)
        assertEquals(listOf(WheelPosition.FRONT), insertedPositions)

        // Second repeat call must NOT emit a duplicate UNSPECIFIED fallback row
        val repeat = coordinator.persistConvergedCircumferences(77L, { _, _ -> WheelPosition.FRONT }, 2_000L)
        assertTrue("Repeat call must produce zero duplicate UNSPECIFIED rows", repeat.isEmpty())
        assertEquals(listOf(WheelPosition.FRONT), insertedPositions)

        // Generation fence test: concurrent new session starting during DB write must NOT be wiped by finally
        perDeviceEstimators[101L] = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.110) }
        coordinator.clearSession()

        val callCounter = AtomicInteger(0)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            val n = callCounter.incrementAndGet()
            if (n == 1) {
                // Simulate new session starting & locking device 101 while Session 1 DB write is in flight
                coordinator.onTrackingStarted()
                perDeviceEstimators[101L] = IndirectTpmsEstimator(2.100).also { lockEstimator(it, 2.150) }
                coordinator.clearSession()
            }
            300L + n
        }
        val session1 = coordinator.persistConvergedCircumferences(77L, { _, _ -> WheelPosition.FRONT }, 3_000L)
        assertEquals(listOf(301L), session1)

        // Session 2's pending snapshot MUST still be intact and persist on next call
        val session2 = coordinator.persistConvergedCircumferences(77L, { _, _ -> WheelPosition.FRONT }, 4_000L)
        assertEquals(listOf(302L), session2)
    }

    @Test
    @Tst("TST-STB-045.4")
    fun processSingleWheelAndDualWheelTicks_rejectNullIslandAndNonFiniteDistancesCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(101L, 102L) }
        )
        coordinator.configureForTesting(ioDispatcher = dispatcher, loader = { 2.100 })

        var frontDist = 0.0
        var rearDist = 0.0
        val frontDev = createWheelDevice(101L) { frontDist }
        val rearDev = createWheelDevice(102L) { rearDist }

        // 1. Null-Island & NaN lat/lon rejected in single-wheel GNSS path
        coordinator.processSingleWheelGnssSample(
            ItpmsTelemetryTick(
                wheelDevices = listOf(frontDev),
                location = LatLng(0.0, 0.0),
                accuracyMeters = 3.0,
                bearingDeg = 90.0,
                speedMps = 8.0,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                timestampMs = 1_000L,
                overrideWheelDistances = mapOf(101L to 10.0)
            )
        )
        coordinator.processSingleWheelGnssSample(
            ItpmsTelemetryTick(
                wheelDevices = listOf(frontDev),
                location = LatLng(Double.NaN, 11.58),
                accuracyMeters = 3.0,
                bearingDeg = 90.0,
                speedMps = 8.0,
                altitudeMeters = 500.0,
                yawRateRadPerSec = 0.0,
                timestampMs = 2_000L,
                overrideWheelDistances = mapOf(101L to 20.0)
            )
        )
        assertTrue("Invalid GNSS coords must not instantiate per-device estimator", perDeviceEstimators.isEmpty())

        // 2. Non-finite dist (NaN, +Inf, -Inf) rejected in single-wheel GNSS path
        for (badDist in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            coordinator.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    wheelDevices = listOf(frontDev),
                    location = LatLng(48.1351, 11.5820),
                    accuracyMeters = 3.0,
                    bearingDeg = 90.0,
                    speedMps = Double.NaN,
                    altitudeMeters = Double.POSITIVE_INFINITY,
                    yawRateRadPerSec = Double.NaN,
                    timestampMs = 3_000L,
                    overrideWheelDistances = mapOf(101L to badDist)
                )
            )
        }
        assertTrue("Non-finite wheel distances must be ignored before touching estimator", perDeviceEstimators.isEmpty())

        // 3. Non-finite fDist / rDist in dual-wheel tick breaks segment cleanly
        frontDist = Double.NaN
        rearDist = 100.0
        coordinator.processDualWheelClockTick(
            ItpmsTelemetryTick(
                wheelDevices = listOf(frontDev, rearDev),
                location = null,
                accuracyMeters = null,
                bearingDeg = null,
                speedMps = 8.0,
                altitudeMeters = null,
                yawRateRadPerSec = 0.0,
                timestampMs = 4_000L
            )
        ) { dev -> if (dev.deviceId == 101L) WheelPosition.FRONT else WheelPosition.REAR }

        frontDist = 100.0
        rearDist = Double.POSITIVE_INFINITY
        coordinator.processDualWheelClockTick(
            ItpmsTelemetryTick(
                wheelDevices = listOf(frontDev, rearDev),
                location = null,
                accuracyMeters = null,
                bearingDeg = null,
                speedMps = 8.0,
                altitudeMeters = null,
                yawRateRadPerSec = 0.0,
                timestampMs = 5_000L
            )
        ) { dev -> if (dev.deviceId == 101L) WheelPosition.FRONT else WheelPosition.REAR }

        verify(exactly = 2) { dualWheelEstimator.breakSegment() }
        assertFalse(dualWheelEstimator.isStartLocked)
    }

    // REQ-SEN-040.7 / TST-SEN-040.7: Finalization persists baseline (when <= 0.0) & history, preserves nominal calibrationFactor, and logs diagnostics safely
    @Test
    @Tst("TST-SEN-040.7")
    fun testPersistConvergedCircumferences_logsDiagnosticsAndPreservesNominalCalibrationFactor_tstSen040_7() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(31L, 30L) }
        )

        val persistedBaselines = mutableMapOf<Long, Double>()
        val clearedPairs = mutableListOf<Pair<Long, Long>>()
        coordinator.configureForTesting(
            ioDispatcher = dispatcher,
            rawReader = { id -> if (id == 31L) 0.0 else 2.136 }, // 31 pending (0.0), 30 already calibrated
            writer = { id, meters -> persistedBaselines[id] = meters },
            carryOverPairClearer = { d, e -> clearedPairs.add(d to e) }
        )

        val frontDev = createWheelDevice(31L, calibrationMeters = 2.136) { 0.0 }
        perDeviceEstimators[31L] = IndirectTpmsEstimator(0.0).also { lockEstimator(it, 2.142) }
        perDeviceEstimators[30L] = IndirectTpmsEstimator(2.136).also { lockEstimator(it, 2.134) }

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } returnsMany listOf(701L, 702L)
        EquipmentRepository.resetForTesting(mockEqRepo)

        val loggedLines = mutableListOf<String>()
        every { Log.i(any<String>(), any<String>()) } answers {
            loggedLines.add(secondArg())
            0
        }

        val inserted = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 13L,
            positionLookup = { _, id -> if (id == 31L) WheelPosition.FRONT else WheelPosition.REAR },
            timestampMs = 50_000L
        )

        assertEquals(listOf(701L, 702L), inserted)
        assertEquals("Only pending (<= 0.0) baseline must be persisted", setOf(31L), persistedBaselines.keys)
        assertEquals(2.142, persistedBaselines[31L]!!, 1e-4)
        assertEquals("Nominal calibrationFactor must NEVER be overwritten", 2.136, frontDev.calibrationFactor, 1e-9)
        assertEquals(setOf(31L to 13L, 30L to 13L), clearedPairs.toSet())
        assertTrue(
            "Finalization must emit structured Log.i diagnostic summary",
            loggedLines.any { it.contains("iTPMS finalize") && it.contains("eq=13") && it.contains("locked=2") }
        )

        // Plain-JVM safety: even if Log.i throws RuntimeException, persistConvergedCircumferences must still succeed cleanly
        perDeviceEstimators.clear()
        perDeviceEstimators[31L] = IndirectTpmsEstimator(0.0).also { lockEstimator(it, 2.140) }
        every { Log.i(any<String>(), any<String>()) } throws RuntimeException("Method i in android.util.Log not mocked")
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } returns 703L
        val insertedOnLogThrow = coordinator.persistConvergedCircumferences(
            targetEquipmentId = 13L,
            positionLookup = { _, _ -> WheelPosition.FRONT },
            timestampMs = 60_000L
        )
        assertEquals(listOf(703L), insertedOnLogThrow)
    }

    // REQ-SEN-049.3 / TST-SEN-049.3: Legacy baseline backfill must NOT promote history-only SOURCE_POST_WORKOUT_ERTS
    // rows into Devices4.baselineCircumference (preserving the tight isBaselineEligible gate), while still backfilling
    // legacy SOURCE_GNSS_AUTO history rows.
    @Test
    @Tst("TST-SEN-049.3")
    fun testBackfillLegacyBaseline_rejectsPostWorkoutErtsAndAcceptsLegacyGnssAuto_tstSen049_3() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val coordinator = ItpmsSessionCoordinator(
            appContext = mockContext,
            repositoryScope = scope,
            itpmsEstimator = itpmsEstimator,
            perDeviceItpmsEstimators = perDeviceEstimators,
            dualWheelTpmsEstimator = dualWheelEstimator,
            activeDeviceIdsProvider = { listOf(41L, 42L) }
        )
        val writtenBaselines = mutableMapOf<Long, Double>()
        coordinator.configureForTesting(
            ioDispatcher = dispatcher,
            rawReader = { 0.0 },
            writer = { id, meters -> writtenBaselines[id] = meters },
            historyReader = { devId ->
                when (devId) {
                    41L -> listOf(
                        WheelCircumferenceRecord(
                            id = 1L,
                            equipmentId = 13L,
                            timestampMs = 100_000L,
                            wheelPosition = WheelPosition.FRONT,
                            circumferenceMm = 2094,
                            source = WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS
                        )
                    )
                    42L -> listOf(
                        WheelCircumferenceRecord(
                            id = 2L,
                            equipmentId = 13L,
                            timestampMs = 100_000L,
                            wheelPosition = WheelPosition.REAR,
                            circumferenceMm = 2136,
                            source = WheelCircumferenceRecord.SOURCE_GNSS_AUTO
                        )
                    )
                    else -> emptyList()
                }
            }
        )
        perDeviceEstimators[41L] = IndirectTpmsEstimator(0.0)
        perDeviceEstimators[42L] = IndirectTpmsEstimator(0.0)

        coordinator.refreshBaselineForDevice(41L)
        coordinator.refreshBaselineForDevice(42L)
        advanceUntilIdle()

        assertFalse(
            "History-only POST_WORKOUT_ERTS row must NEVER backfill pending baseline (REQ-SEN-049.3)",
            writtenBaselines.containsKey(41L)
        )
        assertEquals(0.0, perDeviceEstimators[41L]!!.baselineCircumferenceMeters, 1e-9)
        assertEquals(
            "Legacy GNSS_AUTO history row must still backfill pending baseline",
            2.136,
            writtenBaselines[42L]!!,
            1e-6
        )
        assertEquals(2.136, perDeviceEstimators[42L]!!.baselineCircumferenceMeters, 1e-6)
    }

    // REQ-SEN-040.9 / TST-SEN-040.9: Locked dual-wheel suppresses uncorroborated single-wheel GNSS SlowPuncture (incl. <= 4.5s FIFO lag)
    // while preserving pre-ride LowPressure reminders and GPS-free DualWheelTpmsEstimator RearPuncture/FrontPuncture alerts.
    @Test
    @Tst("TST-SEN-040.9")
    fun testDualWheelLocked_suppressesUncorroboratedSingleWheelSlowPunctureWhilePreservingLowPressureAndDualAlerts_tstSen040_9() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = CoroutineScope(dispatcher + SupervisorJob())
            val frontId = 101L
            val rearId = 102L
            val cal = 2.136
            val metersPerDegLat = 111_194.92664455873
            val posResolver: (com.atrainingtracker.banalservice.devices.MyDevice) -> WheelPosition? = { dev ->
                when (dev.deviceId) {
                    frontId -> WheelPosition.FRONT
                    rearId -> WheelPosition.REAR
                    else -> null
                }
            }

            fun newCoordinator(): ItpmsSessionCoordinator {
                perDeviceEstimators.clear()
                dualWheelEstimator.resetSession()
                dualWheelEstimator.isCalibrated = true
                WorkoutNavigationEvents.consumeTpmsAlert()
                return ItpmsSessionCoordinator(
                    appContext = mockContext,
                    repositoryScope = scope,
                    itpmsEstimator = IndirectTpmsEstimator(),
                    perDeviceItpmsEstimators = perDeviceEstimators,
                    dualWheelTpmsEstimator = dualWheelEstimator,
                    activeDeviceIdsProvider = { listOf(frontId, rearId) }
                ).also { it.configureForTesting(loader = { cal }, ioDispatcher = dispatcher) }
            }

            // Part 1: Locked dual-wheel suppresses single-wheel GNSS SlowPuncture on GNSS scale drift
            // across BOTH decoupled processDualWheelClockTick/processSingleWheelGnssSample (with 4.0 s FIFO lag) and processTelemetryTick
            val coord = newCoordinator()
            var fDist = 0.0; var rDist = 0.0; var lat = 48.0; var ts = 100_000L
            val fDev = createWheelDevice(frontId, cal) { fDist }
            val rDev = createWheelDevice(rearId, cal) { rDist }
            val both = listOf(fDev, rDev)

            // Phase 1: 2.2 km clean straight riding -> locks both dualWheelEstimator & per-device GNSS estimators
            repeat(225) { idx ->
                coord.processDualWheelClockTick(
                    ItpmsTelemetryTick(both, null, 3.0, 0.0, 10.0, null, 0.0, ts),
                    posResolver
                )
                coord.processSingleWheelGnssSample(
                    ItpmsTelemetryTick(
                        both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts,
                        overrideWheelDistances = mapOf(frontId to fDist, rearId to rDist)
                    )
                )
                if (idx == 0) advanceUntilIdle()
                lat += 10.0 / metersPerDegLat; fDist += 10.0; rDist += 10.0; ts += 1_000L
            }
            assertTrue("Dual-wheel estimator must be locked", dualWheelEstimator.isStartLocked)
            assertTrue("Front GNSS estimator must be locked", perDeviceEstimators[frontId]?.isStartLocked == true)
            assertTrue("Rear GNSS estimator must be locked", perDeviceEstimators[rearId]?.isStartLocked == true)
            assertNull("No alert during clean baseline lock", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

            // Phase 2a: Severe 1.5% GNSS scale drift (front & rear agree 1:1) via decoupled clock + FIFO-lagged GNSS (4.0 s behind clock)
            repeat(180) {
                coord.processDualWheelClockTick(
                    ItpmsTelemetryTick(both, null, 3.0, 0.0, 10.0, null, 0.0, ts + 4_000L),
                    posResolver
                )
                coord.processSingleWheelGnssSample(
                    ItpmsTelemetryTick(
                        both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts,
                        overrideWheelDistances = mapOf(frontId to fDist, rearId to rDist)
                    )
                )
                lat += 9.85 / metersPerDegLat; fDist += 10.0; rDist += 10.0; ts += 1_000L
            }
            assertNull(
                "Locked dual-wheel must suppress uncorroborated GNSS SlowPuncture (including <= 4.5s FIFO-lagged fixes)",
                WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            )
            // Phase 2b: Also verify combined processTelemetryTick suppresses GNSS scale drift
            repeat(180) {
                coord.processTelemetryTick(
                    ItpmsTelemetryTick(both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts),
                    posResolver
                )
                lat += 9.85 / metersPerDegLat; fDist += 10.0; rDist += 10.0; ts += 1_000L
            }
            assertNull(
                "Combined processTelemetryTick must suppress uncorroborated GNSS SlowPuncture when dual-wheel is locked",
                WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            )

            // Part 2: GPS-free DualWheelTpmsEstimator RearPuncture still emits reliably when rear genuinely deflates 2.0%
            repeat(200) {
                coord.processDualWheelClockTick(
                    ItpmsTelemetryTick(both, null, null, null, 10.0, null, 0.0, ts),
                    posResolver
                )
                fDist += 10.0; rDist += 10.20; ts += 1_000L
            }
            val dualAlert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("GPS-free DualWheelTpmsEstimator RearPuncture must still fire", dualAlert)
            assertEquals("Rear Wheel Pressure Loss!", dualAlert!!.title)
            assertEquals(WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, dualAlert.severity)

            // Part 3: Pre-ride LowPressure reminder is preserved even after DualWheelTpmsEstimator locks (< 2 km)
            val lowCoord = newCoordinator()
            fDist = 0.0; rDist = 0.0; lat = 48.0; ts = 200_000L
            val deflatedCirc = cal * (1.0 - 0.009) // Both tires lost 0.9% in storage -> ratio 1:1, GNSS drops 0.9%
            repeat(225) { idx ->
                lowCoord.processTelemetryTick(
                    ItpmsTelemetryTick(both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts),
                    posResolver
                )
                if (idx == 0) advanceUntilIdle()
                lat += 10.0 / metersPerDegLat
                val wheelStep = (10.0 / deflatedCirc) * cal
                fDist += wheelStep; rDist += wheelStep; ts += 1_000L
            }
            assertTrue("Dual-wheel locks first at 800 m", dualWheelEstimator.isStartLocked)
            val lowAlert = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("Pre-ride LowPressure reminder must NEVER be suppressed by locked dual-wheel", lowAlert)
            assertEquals("Low Tire Pressure", lowAlert!!.title)
            assertEquals(WorkoutNavigationEvents.TpmsAlertSeverity.WARNING, lowAlert.severity)
        }

    // REQ-SEN-040.9 / TST-SEN-040.9: Single-wheel fallback re-enables GNSS SlowPuncture without stale latch across
    // (a) disconnect / wheelDevices.size < 2, (b) missing overrideWheelDistances, (c) asymmetric single-wheel freeze > 5 ticks
    // (without stationary-stop false trigger or 5-on/1-off oscillation), (d) stale lastDualActiveTimestampMs > 10 s, and (e) onTrackingStarted().
    @Test
    @Tst("TST-SEN-040.9")
    fun testDualWheelDropoutFallback_reEnablesSingleWheelGnssSlowPunctureWithoutStaleLatch_tstSen040_9() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val frontId = 201L
        val rearId = 202L
        val cal = 2.136
        val metersPerDegLat = 111_194.92664455873
        val posResolver: (com.atrainingtracker.banalservice.devices.MyDevice) -> WheelPosition? = { dev ->
            when (dev.deviceId) {
                frontId -> WheelPosition.FRONT
                rearId -> WheelPosition.REAR
                else -> null
            }
        }

        class Harness {
            var fDist = 0.0
            var rDist = 0.0
            var lat = 48.0
            var ts = 100_000L
            val fDev = createWheelDevice(frontId, cal) { fDist }
            val rDev = createWheelDevice(rearId, cal) { rDist }
            val both = listOf(fDev, rDev)
            val coord: ItpmsSessionCoordinator

            init {
                perDeviceEstimators.clear()
                dualWheelEstimator.resetSession()
                dualWheelEstimator.isCalibrated = true
                WorkoutNavigationEvents.consumeTpmsAlert()
                coord = ItpmsSessionCoordinator(
                    appContext = mockContext,
                    repositoryScope = scope,
                    itpmsEstimator = IndirectTpmsEstimator(),
                    perDeviceItpmsEstimators = perDeviceEstimators,
                    dualWheelTpmsEstimator = dualWheelEstimator,
                    activeDeviceIdsProvider = { listOf(frontId, rearId) }
                ).also { it.configureForTesting(loader = { cal }, ioDispatcher = dispatcher) }
            }

            fun lockBothAndSuppressOneGnssDrift() {
                repeat(225) { idx ->
                    coord.processDualWheelClockTick(
                        ItpmsTelemetryTick(both, null, 3.0, 0.0, 10.0, null, 0.0, ts),
                        posResolver
                    )
                    coord.processSingleWheelGnssSample(
                        ItpmsTelemetryTick(
                            both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts,
                            overrideWheelDistances = mapOf(frontId to fDist, rearId to rDist)
                        )
                    )
                    if (idx == 0) advanceUntilIdle()
                    lat += 10.0 / metersPerDegLat; fDist += 10.0; rDist += 10.0; ts += 1_000L
                }
                assertTrue(dualWheelEstimator.isStartLocked)
                assertTrue(perDeviceEstimators[frontId]?.isStartLocked == true)
                // Trigger a suppressed 1.5% GNSS drift so Phase-2 detector would have latched if not reset
                repeat(160) {
                    coord.processDualWheelClockTick(
                        ItpmsTelemetryTick(both, null, 3.0, 0.0, 10.0, null, 0.0, ts),
                        posResolver
                    )
                    coord.processSingleWheelGnssSample(
                        ItpmsTelemetryTick(
                            both, LatLng(lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, ts,
                            overrideWheelDistances = mapOf(frontId to fDist, rearId to rDist)
                        )
                    )
                    lat += 9.85 / metersPerDegLat; fDist += 10.0; rDist += 10.0; ts += 1_000L
                }
                assertNull("Suppressed drift must emit 0 alerts", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())
            }
        }

        // Case A: Disconnect rear sensor -> surviving front sensor falls back and detects genuine 1.5% deflation
        val hA = Harness().apply { lockBothAndSuppressOneGnssDrift() }
        hA.coord.onWheelSensorDisconnected(rearId)
        assertTrue("Dual-wheel breakSegment preserves isStartLocked", dualWheelEstimator.isStartLocked)
        repeat(160) {
            hA.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    listOf(hA.fDev), LatLng(hA.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hA.ts,
                    overrideWheelDistances = mapOf(frontId to hA.fDist)
                )
            )
            hA.lat += 9.85 / metersPerDegLat; hA.fDist += 10.0; hA.ts += 1_000L
        }
        assertEquals("Disconnect fallback must emit SlowPuncture", "Slow Puncture", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()?.title)

        // Case B: Both devices still listed, but rear missing from overrideWheelDistances -> fallback emits SlowPuncture
        val hB = Harness().apply { lockBothAndSuppressOneGnssDrift() }
        repeat(160) {
            hB.coord.processDualWheelClockTick(
                ItpmsTelemetryTick(hB.both, null, 3.0, 0.0, 10.0, null, 0.0, hB.ts),
                posResolver
            )
            hB.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    hB.both, LatLng(hB.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hB.ts,
                    overrideWheelDistances = mapOf(frontId to hB.fDist)
                )
            )
            hB.lat += 9.85 / metersPerDegLat; hB.fDist += 10.0; hB.rDist += 10.0; hB.ts += 1_000L
        }
        assertEquals("Missing override distance fallback must emit SlowPuncture", "Slow Puncture", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()?.title)

        // Case C: Stationary stop does NOT increment stall counters; asymmetric single-wheel freeze > 5 ticks disengages
        // permanently (zero 5-on/1-off oscillation) so surviving front wheel detects genuine 1.5% puncture
        val hC = Harness().apply { lockBothAndSuppressOneGnssDrift() }
        // 10 stationary ticks (both frozen) -> must NOT disengage suppression
        repeat(10) {
            hC.coord.processDualWheelClockTick(
                ItpmsTelemetryTick(hC.both, null, 3.0, 0.0, 0.0, null, 0.0, hC.ts),
                posResolver
            )
            hC.ts += 1_000L
        }
        // Resume riding cleanly with GNSS drift -> still suppressed after stationary stop!
        repeat(160) {
            hC.coord.processDualWheelClockTick(
                ItpmsTelemetryTick(hC.both, null, 3.0, 0.0, 10.0, null, 0.0, hC.ts),
                posResolver
            )
            hC.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    hC.both, LatLng(hC.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hC.ts,
                    overrideWheelDistances = mapOf(frontId to hC.fDist, rearId to hC.rDist)
                )
            )
            hC.lat += 9.85 / metersPerDegLat; hC.fDist += 10.0; hC.rDist += 10.0; hC.ts += 1_000L
        }
        assertNull("Stationary stop must NOT disengage dual-wheel suppression", WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull())

        // Now freeze rear distance (finite, unchanging) while front advances with 1.5% puncture for 160 ticks (> 5 stalls)
        repeat(160) {
            hC.coord.processDualWheelClockTick(
                ItpmsTelemetryTick(hC.both, null, 3.0, 0.0, 10.0, null, 0.0, hC.ts),
                posResolver
            )
            hC.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    hC.both, LatLng(hC.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hC.ts,
                    overrideWheelDistances = mapOf(frontId to hC.fDist, rearId to hC.rDist)
                )
            )
            hC.lat += 9.85 / metersPerDegLat; hC.fDist += 10.0; hC.ts += 1_000L
        }
        assertEquals(
            "Asymmetric single-wheel freeze > 5 ticks must permanently disengage suppression and emit SlowPuncture",
            "Slow Puncture",
            WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()?.title
        )

        // Case D: Stale lastDualActiveTimestampMs (> MAX_DUAL_SUPPRESSION_AGE_MS) disengages suppression
        val hD = Harness().apply { lockBothAndSuppressOneGnssDrift() }
        // Advance clock past MAX_DUAL_SUPPRESSION_AGE_MS without sending any dual-wheel clock ticks
        hD.ts += ItpmsSessionCoordinator.MAX_DUAL_SUPPRESSION_AGE_MS + 2_000L
        repeat(160) {
            hD.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    hD.both, LatLng(hD.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hD.ts,
                    overrideWheelDistances = mapOf(frontId to hD.fDist, rearId to hD.rDist)
                )
            )
            hD.lat += 9.85 / metersPerDegLat; hD.fDist += 10.0; hD.rDist += 10.0; hD.ts += 1_000L
        }
        assertEquals(
            "Stale dual-wheel timestamp (> 10 s) must disengage suppression and emit SlowPuncture",
            "Slow Puncture",
            WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()?.title
        )

        // Case E: onTrackingStarted() clears stale dual-wheel pair state
        val hE = Harness().apply { lockBothAndSuppressOneGnssDrift() }
        hE.coord.onTrackingStarted()
        repeat(160) {
            hE.coord.processSingleWheelGnssSample(
                ItpmsTelemetryTick(
                    hE.both, LatLng(hE.lat, 11.0), 3.0, 0.0, 10.0, 500.0, 0.0, hE.ts,
                    overrideWheelDistances = mapOf(frontId to hE.fDist, rearId to hE.rDist)
                )
            )
            hE.lat += 9.85 / metersPerDegLat; hE.fDist += 10.0; hE.rDist += 10.0; hE.ts += 1_000L
        }
        assertEquals(
            "onTrackingStarted() must clear stale dual-wheel suppression state",
            "Slow Puncture",
            WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()?.title
        )
    }
}
