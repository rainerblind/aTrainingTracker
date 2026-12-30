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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.physiology.AerobicEfficiencyResult
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerTrainingMetricsResult
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.PowerSpeedHrSamples
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit and characterization tests for [PostWorkoutFinalizer] verifying all 7 fault-isolated
 * finalization stages, lazy provider evaluation, `deferHrPhysiologyToPostProcessing` gating,
 * milestone celebration propagation, and `guessCommuteAndTrainer` XOR truth table
 * (REQ-TRK-094.2, TST-TRK-094.2, ATT-6034).
 */
class PostWorkoutFinalizerTest {

    private lateinit var mockContext: Context
    private lateinit var mockRepo: WorkoutRepository
    private lateinit var mockKnownLocationsRepo: KnownLocationsRepository
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var mockBanalRepo: BANALServiceRepository
    private lateinit var collector: WorkoutRecordingErrorCollector

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        mockRepo = mockk(relaxed = true)
        mockKnownLocationsRepo = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)
        mockBanalRepo = mockk(relaxed = true)
        collector = WorkoutRecordingErrorCollector()

        mockkStatic(StreamSummaryCalculator::class)
        every { StreamSummaryCalculator.encodePolyline(any(), any()) } returns "encoded_poly"
        every { StreamSummaryCalculator.encodeDoubleStreamOrEmpty(any()) } returns "encoded_stream"

        mockkObject(WorkoutClusterEngine.Companion)
        every { WorkoutClusterEngine.getInstance(any()) } returns mockClusterEngine
        every { WorkoutClusterEngine.distanceBetween(any(), any()) } returns 500f
        every { mockClusterEngine.findApexFromPoints(any(), any(), any()) } returns LatLng(48.105, 11.505)
        every { mockClusterEngine.distanceBetween(any(), any()) } returns 150f
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(),
                any<Set<BSportType>>(),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns null

        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscoveryManager
        every { EquipmentAndSportTypeDiscoveryManager.resolveEffectiveSpeedForIdentity(any(), any(), any()) } returns 7.5
        every { mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any<BSportType>(), any<Double>()) } returns EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 2L,
            bSportType = BSportType.BIKE,
            equipmentId = 99L,
            stravaSportName = "Ride",
            uploadToStrava = 1,
            isHighConfidence = true
        )

        mockkStatic(PowerPhysiologyCalculator::class)
        every {
            PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(any(), any(), any(), any())
        } returns AerobicEfficiencyResult(1.65, 3.2, 1.70, 1.60, true, false)
        every {
            PowerPhysiologyCalculator.computePowerTrainingMetrics(any(), any(), any(), any())
        } returns PowerTrainingMetricsResult(
            normalizedPowerWatts = 240.0,
            avgPowerWatts = 235.0,
            maxPowerWatts = 450.0,
            variabilityIndex = 1.02,
            intensityFactor = 0.85,
            tss = 72.0,
            workKj = 820.0,
            avgPowerToWeight = 3.1,
            maxPowerToWeight = 6.2,
            npPowerToWeight = 3.2
        )
        every {
            PowerPhysiologyCalculator.computeMmpPeakPowers(any(), any(), any(), any())
        } returns emptyMap()

        mockkStatic(PowerHrDynamicsCalculator::class)
        every { PowerHrDynamicsCalculator.calculate(any(), any(), any(), any()) } returns mockk<CardioPowerDynamicsRecord>(relaxed = true)

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(any(), any()) } returns 280
        every { SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(any(), any()) } returns 75.0f

        mockkStatic(WorkoutAutoNamingHelper::class)
        every { WorkoutAutoNamingHelper.generateWorkoutName(any(), any(), any(), any(), any(), any()) } returns "Home Round Trip"

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getClusterScoreThreshold() } returns 1.2f

        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockkStatic(MilestoneAutoNamingManager::class)
        every { MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), any(), any(), any(), any()) } returns
            MilestoneAutoNamingManager.MilestoneCelebrationData(42L, 100, "Cycling")

        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { mockBanalRepo.persistConvergedCircumferences(any(), any()) } returns emptyList()
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            mockk(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        ClusterWorkoutDataPortRegistry.resetForTesting()
        WorkoutClusterRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun buildLiveSessionWithGps(): LiveWorkoutSession {
        val session = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES)
        val p1 = LatLng(48.100, 11.500)
        val p2 = LatLng(48.105, 11.505)
        session.setStartLatLng(p1)
        session.setLastLatLng(p2)
        session.addRawLatLng(p1)
        session.addRawLatLng(p2)
        session.recordStreamPoint(p1, 520.0, 0.0)
        session.recordStreamPoint(p2, 540.0, 1000.0)
        session.addSample(SensorType.SPEED_mps, 7.0, p1)
        session.addSample(SensorType.SPEED_mps, 8.0, p2)
        session.addSample(SensorType.POWER, 230.0, p1)
        session.addSample(SensorType.POWER, 250.0, p2)
        return session
    }

    private fun createInput(
        liveSession: LiveWorkoutSession = buildLiveSessionWithGps(),
        deferHrPhysiology: Boolean = false,
        banalService: BANALServiceComm? = null,
        snapshot: TrackerService.BanalFinalizationSnapshot? = null,
        activeSessionDeviceIdsProvider: () -> Set<Long> = { setOf(10L) },
        knownLocationsProvider: () -> KnownLocationsRepository = { mockKnownLocationsRepo },
        fallbackSportIdProvider: () -> Long = { 1L },
        guessCallback: (Long) -> Unit = { wId -> PostWorkoutFinalizer.guessCommuteAndTrainer(mockRepo, wId, false) }
    ): PostWorkoutFinalizer.FinalizationInput {
        return PostWorkoutFinalizer.FinalizationInput(
            context = mockContext,
            repository = mockRepo,
            knownLocationsRepositoryProvider = knownLocationsProvider,
            banalService = banalService,
            diagnosticCollector = collector,
            snapshot = snapshot,
            workoutId = 42L,
            baseFileName = "2026-11-22_test",
            liveSession = liveSession,
            effectiveAvgSpeed = 7.5,
            effectiveAvgSpeedCalculable = true,
            effectiveDistanceTotalM = 1000.0,
            effectiveTimeActiveS = 133,
            deferHrPhysiologyToPostProcessing = deferHrPhysiology,
            activeSessionDeviceIdsProvider = activeSessionDeviceIdsProvider,
            fallbackSportTypeIdProvider = fallbackSportIdProvider,
            importantSensorTypes = TrackerService.IMPORTANT_SENSOR_TYPES,
            guessCommuteAndTrainerCallback = guessCallback,
            debugLogging = false
        )
    }

    @Test
    fun finalizeLiveSession_runsAll7StagesAndReturnsMilestoneCelebration() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(
            listOf(230.0, 250.0),
            listOf(7.0, 8.0),
            listOf(140.0, 145.0)
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null

        var guessInvokedFor: Long? = null
        val celebration = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(deferHrPhysiology = false, guessCallback = { guessInvokedFor = it })
        )

        assertNotNull(celebration)
        assertEquals(100, celebration?.count)
        assertEquals("Cycling", celebration?.sportName)
        assertEquals(42L, guessInvokedFor)

        verify(exactly = 1) { mockRepo.updateMapAndStreams(42L, "encoded_poly", "encoded_stream", "encoded_stream") }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR, 1.65, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.POWER, ExtremaType.AEROBIC_DECOUPLING, 3.2, null) }
        verify(exactly = 1) { mockRepo.saveCardioPowerDynamics(42L, any()) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.NORMALIZED_POWER, ExtremaType.AVG, 240.0, null) }
        verify(exactly = 1) { mockRepo.updateWorkoutName(42L, "Home Round Trip") }
        verify(exactly = 1) { mockBanalRepo.persistConvergedCircumferences(99L, any()) }
        assertTrue(collector.getEntries().isEmpty())
    }

    @Test
    fun finalizeLiveSession_whenDeferHrPhysiologyTrue_skipsEfAndDynamicsWhilePersistingPowerMetrics() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(
            listOf(230.0, 250.0),
            listOf(7.0, 8.0),
            listOf(140.0, 145.0)
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null

        PostWorkoutFinalizer.finalizeLiveSession(createInput(deferHrPhysiology = true))

        verify(exactly = 0) { PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(any(), any(), any(), any()) }
        verify(exactly = 0) { PowerHrDynamicsCalculator.calculate(any(), any(), any(), any()) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.NORMALIZED_POWER, ExtremaType.AVG, 240.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.TSS, ExtremaType.END, 72.0, null) }
    }

    @Test
    fun finalizeLiveSession_lazyProvidersNotEvaluatedWhenNotNeededAndFaultIsolatedWhenThrowing() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null

        var knownLocationsEvaluated = false
        var fallbackSportEvaluated = false
        val celebration = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(
                knownLocationsProvider = {
                    knownLocationsEvaluated = true
                    throw IllegalStateException("must not be invoked without spatial no-cluster auto-naming")
                },
                fallbackSportIdProvider = {
                    fallbackSportEvaluated = true
                    throw IllegalStateException("must not be invoked when identity.sportId > 0")
                }
            )
        )

        assertNotNull(celebration)
        assertFalse("knownLocationsRepositoryProvider must remain lazy when skipped", knownLocationsEvaluated)
        assertFalse("fallbackSportTypeIdProvider must remain lazy when identity.sportId > 0", fallbackSportEvaluated)

        // Now force fallbackSportTypeIdProvider to throw inside Stage 6 and confirm fault isolation
        every { mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any<BSportType>(), any<Double>()) } returns EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = -1L,
            bSportType = BSportType.UNKNOWN,
            equipmentId = -1L,
            stravaSportName = null,
            uploadToStrava = 0,
            isHighConfidence = false
        )
        val resultAfterStage6Error = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(
                fallbackSportIdProvider = { throw IllegalStateException("sportTypeId binder error") }
            )
        )
        assertNull(resultAfterStage6Error)
        assertTrue("Stage 6 error must be captured in DiagnosticCollector", collector.getEntries().isNotEmpty())
        verify(atLeast = 1) { mockRepo.updateRecordingErrors(42L, any()) }
    }

    @Test
    fun finalizeLiveSession_isolatesStage1FailureSoDownstreamStagesStillExecute() {
        every { mockRepo.updateMapAndStreams(any(), any(), any(), any()) } throws RuntimeException("SQLite disk full")
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null

        var guessInvoked = false
        PostWorkoutFinalizer.finalizeLiveSession(createInput(guessCallback = { guessInvoked = true }))

        assertTrue("Stage 4 must still execute after Stage 1 failure", guessInvoked)
        assertTrue("Stage 1 failure must be recorded in DiagnosticCollector", collector.getEntries().isNotEmpty())
        verify(exactly = 1) { mockRepo.applyInferredIdentity(42L, any()) }
        verify(exactly = 1) { mockBanalRepo.persistConvergedCircumferences(99L, any()) }
        verify(exactly = 1) { mockRepo.updateRecordingErrors(42L, any()) }
    }

    @Test
    fun finalizeLiveSession_activeSessionDeviceIdsProviderIsLazyAndStage5FaultIsolated() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null

        // (a) Non-empty snapshot.activeRemoteDeviceIds skips provider
        var providerInvokedForSnapshot = false
        val snapshotWithDevices = TrackerService.BanalFinalizationSnapshot(
            1, 60, 500.0, setOf(77L), emptySet(), null, BSportType.BIKE, null, 2L, 7.5, true, 1000.0, 133
        )
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(
                snapshot = snapshotWithDevices,
                activeSessionDeviceIdsProvider = {
                    providerInvokedForSnapshot = true
                    throw IllegalStateException("must not be evaluated when snapshot has device IDs")
                }
            )
        )
        assertFalse("Provider must not be invoked when snapshot has activeRemoteDeviceIds", providerInvokedForSnapshot)

        // (b) Non-null banalService (with null snapshot) skips provider
        var providerInvokedForBanal = false
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.databaseIdsOfActiveRemoteDevices } returns listOf(88L)
        every { mockBanal.bSportType } returns BSportType.BIKE
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(
                banalService = mockBanal,
                activeSessionDeviceIdsProvider = {
                    providerInvokedForBanal = true
                    throw IllegalStateException("must not be evaluated when banalService is non-null")
                }
            )
        )
        assertFalse("Provider must not be invoked when banalService is non-null", providerInvokedForBanal)

        // (c) Provider throwing in Stage 5 is fault-isolated: Stages 1-4 and 7a-7b still execute
        var guessInvoked = false
        val result = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(
                activeSessionDeviceIdsProvider = { throw ConcurrentModificationException("concurrent session mutation") },
                guessCallback = { guessInvoked = true }
            )
        )
        assertNotNull("Stage 6 milestone auto-naming must still execute when Stage 5 fails (REQ-WKO-044.3)", result)
        assertTrue("Stage 4 must execute before Stage 5 provider error", guessInvoked)
        assertTrue("Stage 5 provider error must be recorded in DiagnosticCollector", collector.getEntries().isNotEmpty())
        verify(atLeast = 1) { mockRepo.updateMapAndStreams(42L, any(), any(), any()) }
        verify(atLeast = 1) { mockBanalRepo.persistConvergedCircumferences(null, any()) }
        verify(atLeast = 1) { mockRepo.updateRecordingErrors(42L, any()) }
    }

    @Test
    fun guessCommuteAndTrainer_verifiesXorTruthTable() {
        // Case 1: maxLineDistance == null -> trainer = true, commute = false -> persisted
        every { mockRepo.getWorkoutDistance(1L) } returns 5000.0
        every { mockRepo.getExtremaValue(1L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null
        every { mockRepo.getExtremaValue(1L, SensorType.LINE_DISTANCE_m, ExtremaType.END) } returns null
        PostWorkoutFinalizer.guessCommuteAndTrainer(mockRepo, 1L)
        verify(exactly = 1) { mockRepo.setCommuteAndTrainer(1L, false, true) }

        // Case 2: maxLineDistance >= trainer threshold, max < end * commute ratio -> commute = true
        every { mockRepo.getWorkoutDistance(2L) } returns 12000.0
        every { mockRepo.getExtremaValue(2L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns 5000.0
        every { mockRepo.getExtremaValue(2L, SensorType.LINE_DISTANCE_m, ExtremaType.END) } returns 5000.0
        PostWorkoutFinalizer.guessCommuteAndTrainer(mockRepo, 2L)
        verify(exactly = 1) { mockRepo.setCommuteAndTrainer(2L, true, false) }

        // Case 3: both commute=true and trainer=true -> XOR is false -> NOT persisted
        every { mockRepo.getWorkoutDistance(3L) } returns 100.0
        every { mockRepo.getExtremaValue(3L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns 10.0
        every { mockRepo.getExtremaValue(3L, SensorType.LINE_DISTANCE_m, ExtremaType.END) } returns 10.0
        PostWorkoutFinalizer.guessCommuteAndTrainer(mockRepo, 3L)
        verify(exactly = 0) { mockRepo.setCommuteAndTrainer(3L, any(), any()) }

        // Case 4: neither commute nor trainer (round trip) -> XOR is false -> NOT persisted
        every { mockRepo.getWorkoutDistance(4L) } returns 20000.0
        every { mockRepo.getExtremaValue(4L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns 8000.0
        every { mockRepo.getExtremaValue(4L, SensorType.LINE_DISTANCE_m, ExtremaType.END) } returns 50.0
        PostWorkoutFinalizer.guessCommuteAndTrainer(mockRepo, 4L)
        verify(exactly = 0) { mockRepo.setCommuteAndTrainer(4L, any(), any()) }
    }

    @Test
    fun finalizeLiveSession_persistsMmpPeakPowersAndAccumulatedSensorsForFullWindowsOnly_TST_DAT_052_2() {
        // Use real computeMmpPeakPowers for this verification
        every {
            PowerPhysiologyCalculator.computeMmpPeakPowers(any(), any(), any(), any())
        } answers { callOriginal() }

        // 1. 25-min (1500s) cycling power workout -> persists all 4 POWER_PEAK_* (MAX) + AccumulatedSensors
        val power25m = List(1500) { 280.0 }
        every { mockRepo.getPowerSpeedHrSamples("w_25m") } returns PowerSpeedHrSamples(
            powerSamples = power25m,
            speedSamples = List(1500) { 8.0 },
            hrSamples = List(1500) { 150.0 },
            timestampsSec = List(1500) { it.toLong() }
        )
        PostWorkoutFinalizer.finalizeLiveSession(createInput().copy(workoutId = 101L, baseFileName = "w_25m"))
        verify(exactly = 1) { mockRepo.updateExtremaValue(101L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 280.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(101L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 280.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(101L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 280.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(101L, SensorType.POWER_PEAK_20M, ExtremaType.MAX, 280.0, null) }
        verify {
            mockRepo.addAccumulatedSensorTypes(
                101L,
                match {
                    it.containsAll(
                        listOf(
                            SensorType.POWER_PEAK_5S,
                            SensorType.POWER_PEAK_1M,
                            SensorType.POWER_PEAK_5M,
                            SensorType.POWER_PEAK_20M
                        )
                    )
                }
            )
        }

        // 2. 10-min (600s) ride -> persists 5s/1m/5m only, omits POWER_PEAK_20M
        every { mockRepo.getPowerSpeedHrSamples("w_10m") } returns PowerSpeedHrSamples(
            powerSamples = List(600) { 260.0 },
            speedSamples = emptyList(),
            hrSamples = emptyList(),
            timestampsSec = List(600) { it.toLong() }
        )
        PostWorkoutFinalizer.finalizeLiveSession(createInput().copy(workoutId = 102L, baseFileName = "w_10m"))
        verify(exactly = 1) { mockRepo.updateExtremaValue(102L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 260.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(102L, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 260.0, null) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(102L, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 260.0, null) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(102L, SensorType.POWER_PEAK_20M, any(), any(), any()) }
    }

    private fun buildDetourDiscriminationSetup(): List<LatLng> {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val directPath = listOf(
            start, LatLng(48.6925, 9.0100), LatLng(48.6950, 9.0100), apex,
            LatLng(48.6950, 9.0102), LatLng(48.6925, 9.0102), end
        )
        // Mid-route ~185 m eastward detour sharing identical start, end, and apex
        val detourPath = listOf(
            start, LatLng(48.6925, 9.0125), LatLng(48.6950, 9.0125), apex,
            LatLng(48.6950, 9.0102), LatLng(48.6925, 9.0102), end
        )
        val directCluster = WorkoutCluster(
            id = 10L, name = "Zum Bäcker", probableSportId = 2L,
            startLat = start.latitude, startLng = start.longitude,
            endLat = end.latitude, endLng = end.longitude,
            maxDispLat = apex.latitude, maxDispLng = apex.longitude,
            refDistance = 1900.0, hitCount = 1, bSportType = BSportType.BIKE,
            previewPaths = listOf(PolyUtil.encode(directPath))
        )
        val detourCluster = directCluster.copy(
            id = 11L, name = "Bäcker und Bank", previewPaths = listOf(PolyUtil.encode(detourPath))
        )
        every { TrainingApplication.useSportTypeForClustering() } returns true
        every { TrainingApplication.useAltitudePosForClustering() } returns false
        every { TrainingApplication.getClusterTolEndpoints() } returns 200f
        every { TrainingApplication.getClusterTolApex() } returns 400f
        every { TrainingApplication.getClusterTolDistance() } returns 0.20f

        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        every { mockClusterRepo.getAllClustersSync() } returns listOf(detourCluster, directCluster)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        val mockPort = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { mockPort.getWorkoutCountsForAllClusters() } returns mapOf(10L to 1, 11L to 1)
        ClusterWorkoutDataPortRegistry.setTestOverride(mockPort)

        io.mockk.unmockkObject(WorkoutClusterEngine.Companion)
        WorkoutClusterEngine.resetForTesting(null)
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getExtremaPosition(42L, SensorType.ALTITUDE, ExtremaType.MIN) } returns null
        every { mockRepo.getExtremaPosition(42L, SensorType.ALTITUDE, ExtremaType.MAX) } returns null
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(
            emptyList(), emptyList(), emptyList()
        )
        return directPath
    }

    @Test
    fun finalizeLiveSession_discriminatesDetourViaPolylineAndPersistedFallback_TST_SET_097() {
        val directPath = buildDetourDiscriminationSetup()

        // (a) Live sampledLatLngs path discriminates ~185 m detour sharing start/end/apex
        val liveWithPoints = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES).apply {
            rehydrateStreams(directPath, null, null)
            setStartLatLng(directPath.first())
            setLastLatLng(directPath.last())
        }
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = liveWithPoints).copy(effectiveDistanceTotalM = 1900.0)
        )
        verify(exactly = 1) { mockRepo.updateWorkoutClusterId(42L, 10L) }

        // (b) When sampledLatLngs is empty, falls back to decoded persisted repository polyline
        every { mockRepo.getWorkoutPolyline(42L) } returns PolyUtil.encode(directPath)
        val liveWithoutPoints = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES).apply {
            setStartLatLng(directPath.first())
            setLastLatLng(directPath.last())
        }
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = liveWithoutPoints).copy(effectiveDistanceTotalM = 1900.0)
        )
        verify(exactly = 2) { mockRepo.updateWorkoutClusterId(42L, 10L) }
    }

    @Test
    fun finalizeLiveSession_respectsConfiguredClusterScoreThreshold_TST_SET_097() {
        val directPath = buildDetourDiscriminationSetup()
        val liveSession = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES).apply {
            rehydrateStreams(directPath, null, null)
            setStartLatLng(directPath.first())
            setLastLatLng(directPath.last())
        }

        // Distance 2400 m vs ref 1900 m -> score ~0.33; strict threshold 0.25 must reject
        every { TrainingApplication.getClusterScoreThreshold() } returns 0.25f
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = liveSession).copy(effectiveDistanceTotalM = 2400.0)
        )
        verify(exactly = 0) { mockRepo.updateWorkoutClusterId(42L, any()) }

        // Configured threshold 0.60 accepts the exact same workout
        every { TrainingApplication.getClusterScoreThreshold() } returns 0.60f
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = liveSession).copy(effectiveDistanceTotalM = 2400.0)
        )
        verify(exactly = 1) { mockRepo.updateWorkoutClusterId(42L, 10L) }
    }

    @Test
    @Tst("TST-WKO-044.3")
    fun finalizeLiveSession_stage5FailureStillExecutesStage6MilestoneWithFallbackSport_TST_WKO_044_3() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(
            emptyList(), emptyList(), emptyList()
        )
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every {
            mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any<BSportType>(), any<Double>())
        } throws IllegalStateException("Simulated Stage 5 discovery crash")

        val celebration = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(fallbackSportIdProvider = { 7L })
        )

        assertNotNull("Stage 6 must still execute and return milestone celebration when Stage 5 fails", celebration)
        assertEquals(100, celebration?.count)
        verify(exactly = 1) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, 42L, 7L, BSportType.UNKNOWN, any())
        }
        assertTrue(
            "Stage 5 failure must be captured in diagnostic collector",
            !collector.isEmpty()
        )
    }

    @Test
    @Tst("TST-STB-037.3")
    fun finalizeLiveSession_degradedRehydratePreservesPersistedStreamsAndExtremaAndBlocksLineDistanceOverwrite() {
        val persistedPoly = "persisted_full_route_polyline"
        val persistedAlt = "persisted_full_alt_stream"
        val persistedDist = "persisted_full_dist_stream"
        every { mockRepo.getEncodedStreams(42L) } returns WorkoutSummariesDatabaseManager.EncodedStreams(
            persistedPoly, persistedAlt, persistedDist
        )
        every { mockRepo.getExtremaForWorkouts(listOf(42L)) } returns listOf(
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.LATITUDE, ExtremaType.START, 48.000, LatLng(48.0, 11.0), null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.LONGITUDE, ExtremaType.START, 11.000, LatLng(48.0, 11.0), null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.POWER, ExtremaType.MIN, 120.0, null, null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.POWER, ExtremaType.MAX, 400.0, null, null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.POWER, ExtremaType.AVG, 260.0, null, 1800),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.HR, ExtremaType.MAX, 170.0, null, null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, 8500.0, LatLng(48.08, 11.08), null),
            WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.W_PRIME_BAL, ExtremaType.END, 12000.0, null, null)
        )
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns LatLng(48.08, 11.08)

        // Post-resume degraded session has weaker POWER (150..300), tighter HR MAX (185), and larger LINE_DISTANCE_m in sensorStats
        val degradedSession = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES).apply {
            markRehydrateFailed()
            val p1 = LatLng(48.200, 11.600)
            val p2 = LatLng(48.205, 11.605)
            setStartLatLng(p1)
            setLastLatLng(p2)
            recordStreamPoint(p1, 500.0, 0.0)
            addSample(SensorType.POWER, 150.0, p1)
            addSample(SensorType.POWER, 300.0, p2)
            addSample(SensorType.HR, 185.0, p2)
            addSample(SensorType.LINE_DISTANCE_m, 9999.0, p2)
            addSample(SensorType.W_PRIME_BAL, 18000.0, p2)
        }

        PostWorkoutFinalizer.finalizeLiveSession(createInput(liveSession = degradedSession))

        // 1. Non-empty persisted streams must NOT be overwritten
        verify(exactly = 0) { mockRepo.updateMapAndStreams(42L, any(), any(), any()) }
        // 2. Persisted START, AVG, W_PRIME_BAL END, weaker POWER MIN/MAX, and LINE_DISTANCE_m MAX (both sensorStats loop AND apex!) must NOT be overwritten
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.LATITUDE, ExtremaType.START, any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.LONGITUDE, ExtremaType.START, any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.POWER, ExtremaType.MIN, any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.POWER, ExtremaType.MAX, any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.POWER, ExtremaType.AVG, any(), any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.W_PRIME_BAL, ExtremaType.END, any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, any(), any()) }
        // 3. Strictly tighter post-resume MAX (HR 185 > persisted 170) and END coordinates ARE permitted
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.HR, ExtremaType.MAX, 185.0, any()) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.LATITUDE, ExtremaType.END, 48.205, any()) }
    }

    @Test
    @Tst("TST-STB-037.3")
    fun finalizeLiveSession_degradedRehydrateFailsClosedWhenPersistedReadsNullOrThrow() {
        every { mockRepo.getEncodedStreams(42L) } returns null
        every { mockRepo.getExtremaForWorkouts(listOf(42L)) } throws IllegalStateException("DB busy")
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())

        val degradedSession = buildLiveSessionWithGps().apply { markRehydrateFailed() }
        PostWorkoutFinalizer.finalizeLiveSession(createInput(liveSession = degradedSession))

        verify(exactly = 0) { mockRepo.updateMapAndStreams(42L, any(), any(), any()) }
        verify(exactly = 0) { mockRepo.updateExtremaValue(42L, SensorType.POWER, any(), any(), any()) }
        assertTrue(collector.getEntries().any { it.stage == DiagnosticStage.FINALIZE })
    }

    @Test
    @Tst("TST-FIL-075.3")
    fun finalizeLiveSession_syncsLapRunningDynamicsFromSamplesFaultIsolated_tstFil075_3() {
        every { mockRepo.syncLapRunningDynamicsFromSamples(42L, any()) } throws IllegalStateException("Laps DB locked")
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())

        val result = PostWorkoutFinalizer.finalizeLiveSession(createInput(liveSession = buildLiveSessionWithGps()))

        verify(exactly = 1) { mockRepo.syncLapRunningDynamicsFromSamples(42L, "2026-11-22_test") }
        assertNotNull("Fault in syncLapRunningDynamicsFromSamples must not abort finalization", result)
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun finalizeLiveSession_whenDeferMetadataToPostTrimTrue_skipsStages4To6WhilePersistingStreamsAndExtrema_TST_WKO_041_6() {
        every { mockRepo.getPowerSpeedHrSamples("2026-11-22_test") } returns PowerSpeedHrSamples(
            listOf(230.0, 250.0),
            listOf(7.0, 8.0),
            listOf(140.0, 145.0)
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns LatLng(48.105, 11.505)

        var guessInvoked = false
        val celebration = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(guessCallback = { guessInvoked = true }).copy(deferMetadataToPostTrim = true)
        )

        assertNull("Milestone evaluation must be deferred when Stop & Trim is armed", celebration)
        assertFalse("Stage 4 commute/trainer must be deferred when Stop & Trim is armed", guessInvoked)
        verify(exactly = 1) { mockRepo.updateMapAndStreams(42L, "encoded_poly", "encoded_stream", "encoded_stream") }
        verify(exactly = 1) { mockRepo.updateExtremaValue(42L, SensorType.NORMALIZED_POWER, ExtremaType.AVG, 240.0, null) }
        verify(exactly = 0) { mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any(), any()) }
        verify(exactly = 0) {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                any(), any(), any(), any(), any(), any(), any()
            )
        }
        verify(exactly = 0) { mockClusterEngine.assignClusterToWorkout(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { mockRepo.updateWorkoutClusterId(any(), any()) }
        verify(exactly = 0) { mockRepo.updateWorkoutName(any(), any()) }
        verify(exactly = 0) { MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), any(), any(), any(), any()) }
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun recomputeMetadataAfterTailTrim_usesTrimmedLocationAEndpointsAndDistanceForAutoNaming_TST_WKO_041_6() {
        val locAStart = LatLng(48.1000, 11.5000)
        val locAEnd = LatLng(48.1001, 11.5001)
        val locAApex = LatLng(48.1120, 11.5000)
        val locALocation = com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager.MyLocation(
            1L, locAStart.latitude, locAStart.longitude, "Park A", 520.0, 200, 0
        )

        every { WorkoutAutoNamingHelper.generateWorkoutName(any(), any(), any(), any(), any(), any()) } answers { callOriginal() }
        every { WorkoutAutoNamingHelper.formatSessionDistance(any(), any(), any()) } answers { callOriginal() }
        every { WorkoutAutoNamingHelper.getDisplayName(any(), any()) } answers { callOriginal() }
        every { TrainingApplication.getUnit() } returns com.atrainingtracker.trainingtracker.MyUnits.METRIC
        every {
            mockContext.getString(
                com.atrainingtracker.R.string.workout_name_round_trip_with_distance,
                *anyVararg()
            )
        } answers {
            val argsArr = args[1] as Array<*>
            "Round trip from ${argsArr[0]} (${argsArr[1]})"
        }

        every { mockRepo.getExtremaPosition(71L, SensorType.LATITUDE, ExtremaType.START) } returns locAStart
        every { mockRepo.getExtremaPosition(71L, SensorType.LATITUDE, ExtremaType.END) } returns locAEnd
        every { mockRepo.getExtremaPosition(71L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns locAApex
        every { mockRepo.getExtremaValue(71L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns 1200.0
        every { mockRepo.getWorkoutDistance(71L) } returns 3200.0
        every { mockRepo.getWorkoutAvgSpeed(71L) } returns 1.35
        every { mockRepo.getWorkoutFileBaseName(71L) } returns "2026-12-06_walk"
        every { mockRepo.getWorkoutName(71L) } returns "2026-12-06_walk"
        every { mockRepo.getWorkoutMethod(71L) } returns null
        every { mockRepo.getWorkoutClusterId(71L) } returns -1L
        every { mockRepo.getWorkoutPolyline(71L) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-12-06_walk") } returns PowerSpeedHrSamples(
            emptyList(), List(20) { 1.35 }, emptyList()
        )
        every { WorkoutClusterEngine.distanceBetween(locAStart, locAEnd) } returns 14f
        every { mockClusterEngine.distanceBetween(locAStart, locAEnd) } returns 14f
        every { mockKnownLocationsRepo.getMyLocation(locAStart) } returns locALocation
        every { mockKnownLocationsRepo.getMyLocation(locAEnd) } returns locALocation

        val walkIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 5L,
            bSportType = BSportType.UNKNOWN,
            equipmentId = -1L,
            stravaSportName = "Walk",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every { EquipmentAndSportTypeDiscoveryManager.resolveEffectiveSpeedForIdentity(any(), any(), any()) } answers { callOriginal() }
        every { mockDiscoveryManager.resolveIdentity(71L, BSportType.UNKNOWN, match { it in 1.2..1.5 }) } returns walkIdentity
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, match { it in 1.2..1.5 }) } returns setOf(BSportType.UNKNOWN)
        every { mockRepo.getWorkoutSportId(71L) } returns 5L
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 71L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                userSelectedSportType = null,
                userSelectedSportTypeId = -1L,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )

        verify(exactly = 1) { mockKnownLocationsRepo.getMyLocation(locAStart) }
        verify(exactly = 1) { mockKnownLocationsRepo.getMyLocation(locAEnd) }
        verify(exactly = 1) {
            mockRepo.updateWorkoutName(71L, match { it.contains("Park A") && (it.contains("3.2 km") || it.contains("3,2 km")) })
        }
        verify(exactly = 1) { mockRepo.applyInferredIdentity(71L, walkIdentity) }
        verify(exactly = 1) { mockRepo.updateExtremaValue(71L, SensorType.LINE_DISTANCE_m, ExtremaType.END, 14.0, locAEnd) }
        verify(exactly = 1) { mockRepo.setCommuteAndTrainer(71L, false, false) }
        verify(exactly = 1) { mockClusterRepo.refreshClustersAsync() }
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun recomputeMetadataAfterTailTrim_matchesTrimmedClusterOnceUnassignsStaleAndGuardsCustomName_TST_WKO_041_6() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val matchedCluster = WorkoutCluster(
            id = 33L,
            name = "Parkrunde",
            probableSportId = 3L,
            startLat = start.latitude,
            startLng = start.longitude,
            endLat = end.latitude,
            endLng = end.longitude,
            maxDispLat = apex.latitude,
            maxDispLng = apex.longitude,
            refDistance = 3000.0,
            hitCount = 4,
            hasCounter = true,
            bSportType = BSportType.RUN
        )
        every {
            mockContext.getString(com.atrainingtracker.R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val a = args[1] as Array<*>
            "${a[0]} #${a[1]}"
        }
        every { mockRepo.getExtremaPosition(81L, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(81L, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(81L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getExtremaPosition(81L, SensorType.ALTITUDE, ExtremaType.MIN) } returns null
        every { mockRepo.getExtremaPosition(81L, SensorType.ALTITUDE, ExtremaType.MAX) } returns null
        every { mockRepo.getExtremaValue(81L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns 900.0
        every { mockRepo.getWorkoutDistance(81L) } returns 3000.0
        every { mockRepo.getWorkoutAvgSpeed(81L) } returns 2.8
        every { mockRepo.getWorkoutFileBaseName(81L) } returns "2026-12-06_run"
        every { mockRepo.getWorkoutName(81L) } returns "2026-12-06_run"
        every { mockRepo.getWorkoutMethod(81L) } returns null
        every { mockRepo.getWorkoutClusterId(81L) } returns -1L
        every { mockRepo.getWorkoutPolyline(81L) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-12-06_run") } returns PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every { WorkoutClusterEngine.distanceBetween(start, end) } returns 12f

        val lowConfRunIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 3L,
            bSportType = BSportType.RUN,
            equipmentId = -1L,
            stravaSportName = "Run",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every { mockDiscoveryManager.resolveIdentity(81L, BSportType.UNKNOWN, any<Double>()) } returns lowConfRunIdentity
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, any<Double>()) } returns setOf(BSportType.RUN)
        every {
            mockClusterEngine.suggestCluster(
                start, end, apex, 3000.0, null, setOf(BSportType.RUN),
                null, null, null, any(), null, null, null
            )
        } returns matchedCluster
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

        // (A) Cluster match assigns strictly once with hitCount + 1 = #5 (zero double-increment)
        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 81L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )
        verify(exactly = 1) {
            mockClusterEngine.assignClusterToWorkout(mockContext, 81L, 33L, false, "Parkrunde #5")
        }

        // (B) Stale pre-trim cluster (previousClusterId = 99L) with no post-trim match -> cleanly unassigned
        every { mockRepo.getWorkoutClusterId(82L) } returns 99L
        every { mockRepo.getExtremaPosition(82L, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(82L, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(82L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(82L) } returns 3000.0
        every { mockRepo.getWorkoutAvgSpeed(82L) } returns 2.8
        every { mockRepo.getWorkoutFileBaseName(82L) } returns "2026-12-06_stale"
        every { mockRepo.getWorkoutName(82L) } returns "Old Drive Cluster"
        every { mockRepo.getWorkoutPolyline(82L) } returns null
        every { mockDiscoveryManager.resolveIdentity(82L, BSportType.UNKNOWN, any<Double>()) } returns lowConfRunIdentity
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns null
        every { WorkoutAutoNamingHelper.generateWorkoutName(any(), any(), any(), any(), any(), any()) } returns null

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 82L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                deferredFromEndWorkout = false
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )
        verify(exactly = 1) { mockClusterEngine.unassignClusterFromWorkout(mockContext, 82L) }

        // (C) User already saved a custom name before trim finished -> never clobbered
        every { mockRepo.getWorkoutClusterId(83L) } returns -1L
        every { mockRepo.getExtremaPosition(83L, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(83L, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(83L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(83L) } returns 3000.0
        every { mockRepo.getWorkoutAvgSpeed(83L) } returns 1.3
        every { mockRepo.getWorkoutFileBaseName(83L) } returns "2026-12-06_custom"
        every { mockRepo.getWorkoutName(83L) } returns "My Custom Dog Walk"
        every { mockRepo.getWorkoutPolyline(83L) } returns null
        every { mockDiscoveryManager.resolveIdentity(83L, BSportType.UNKNOWN, any<Double>()) } returns lowConfRunIdentity
        every { WorkoutAutoNamingHelper.generateWorkoutName(any(), any(), any(), any(), any(), any()) } returns "Auto Park Walk"

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 83L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )
        verify(exactly = 0) { mockRepo.updateWorkoutName(83L, any()) }
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun recomputeMetadataAfterTailTrim_skipsApplyInferredIdentityWhenUserAlreadyAssignedCluster_TST_WKO_041_6() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val inferredIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 5L,
            bSportType = BSportType.UNKNOWN,
            equipmentId = -1L,
            stravaSportName = "Walk",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

        // (A) With valid GPS extrema: user already assigned cluster 55 before async trim finished
        every { mockRepo.getWorkoutClusterId(84L) } returns 55L
        every { mockRepo.getExtremaPosition(84L, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(84L, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(84L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(84L) } returns 3200.0
        every { mockRepo.getWorkoutAvgSpeed(84L) } returns 1.35
        every { mockRepo.getWorkoutFileBaseName(84L) } returns "2026-12-06_cluster"
        every { mockRepo.getWorkoutName(84L) } returns "User Cluster #4"
        every { mockRepo.getWorkoutPolyline(84L) } returns null
        every { mockDiscoveryManager.resolveIdentity(84L, any(), any<Double>()) } returns inferredIdentity
        every { WorkoutClusterEngine.distanceBetween(start, end) } returns 12f

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 84L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )

        verify(exactly = 0) { mockRepo.applyInferredIdentity(84L, any()) }
        verify(exactly = 0) { mockClusterEngine.assignClusterToWorkout(any(), eq(84L), any(), any(), any()) }
        verify(exactly = 0) { mockClusterEngine.unassignClusterFromWorkout(any(), eq(84L)) }

        // (B) Without GPS extrema: user's manual cluster identity must still never be clobbered
        every { mockRepo.getWorkoutClusterId(85L) } returns 56L
        every { mockRepo.getExtremaPosition(85L, SensorType.LATITUDE, ExtremaType.START) } returns null
        every { mockRepo.getExtremaPosition(85L, SensorType.LATITUDE, ExtremaType.END) } returns null
        every { mockRepo.getWorkoutDistance(85L) } returns 3200.0
        every { mockRepo.getWorkoutAvgSpeed(85L) } returns 1.35
        every { mockRepo.getWorkoutFileBaseName(85L) } returns "2026-12-06_cluster_nogps"
        every { mockRepo.getWorkoutName(85L) } returns "User Cluster #5"
        every { mockDiscoveryManager.resolveIdentity(85L, any(), any<Double>()) } returns inferredIdentity

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = 85L,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.UNKNOWN,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )

        verify(exactly = 0) { mockRepo.applyInferredIdentity(85L, any()) }
        verify(exactly = 0) { mockClusterEngine.unassignClusterFromWorkout(any(), eq(85L)) }
    }

    @Test
    @Tst("TST-TRK-104.3")
    fun finalizeLiveSession_explicitDetailedSportOverridesSensorSpeedAndCluster_tstTrk104_3() {
        val gravelSportId = 6L
        val gravelIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = gravelSportId,
            bSportType = BSportType.BIKE,
            equipmentId = 60L,
            stravaSportName = "GravelRide",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        val expectedLockedGravel = gravelIdentity.copy(isHighConfidence = true)
        every { mockDiscoveryManager.inferIdentityFromSport(gravelSportId) } returns gravelIdentity
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every {
            mockContext.getString(com.atrainingtracker.R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val a = args[1] as Array<*>
            "${a[0]} #${a[1]}"
        }
        val cluster = WorkoutCluster(
            id = 77L,
            name = "Forest Loop",
            probableSportId = 3L,
            startLat = 48.100,
            startLng = 11.500,
            endLat = 48.105,
            endLng = 11.505,
            maxDispLat = 48.105,
            maxDispLng = 11.505,
            refDistance = 1000.0,
            hitCount = 2,
            hasCounter = true,
            bSportType = BSportType.BIKE
        )
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), eq(setOf(BSportType.BIKE)),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns cluster

        val snapshotWithExplicitGravel = TrackerService.BanalFinalizationSnapshot(
            1, 133, 1000.0,
            setOf(10L), emptySet(), null,
            BSportType.BIKE, BSportType.BIKE, gravelSportId,
            7.5, true, 1000.0, 133, null, BSportType.BIKE, gravelSportId
        )

        PostWorkoutFinalizer.finalizeLiveSession(createInput(snapshot = snapshotWithExplicitGravel))

        verify(exactly = 1) { mockDiscoveryManager.inferIdentityFromSport(gravelSportId) }
        verify(exactly = 0) { mockDiscoveryManager.resolveIdentityForLockedBaseSport(any<Set<Long>>(), any(), any()) }
        verify(exactly = 0) { mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any(), any<Double>()) }
        verify(exactly = 0) { mockClusterEngine.assignClusterToWorkout(any(), eq(42L), any()) }
        verify(exactly = 1) { mockRepo.updateWorkoutClusterId(42L, 77L) }
        verify(exactly = 1) { mockRepo.applyInferredIdentity(42L, expectedLockedGravel) }
        verify(exactly = 1) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, 42L, gravelSportId, BSportType.BIKE)
        }
    }

    @Test
    @Tst("TST-TRK-104.5")
    fun finalizeLiveSession_indoorExplicitSportAndBaseLockedRunScopeSensors_tstTrk104_5() {
        val indoorSportId = 12L
        val indoorIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = indoorSportId,
            bSportType = BSportType.BIKE,
            equipmentId = -1L,
            stravaSportName = "VirtualRide",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every { mockDiscoveryManager.inferIdentityFromSport(indoorSportId) } returns indoorIdentity
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns null

        // (A) Indoor workout without GPS preserves explicit detailed Indoor Cycling (12L)
        val noGpsSession = LiveWorkoutSession(42L, TrackerService.IMPORTANT_SENSOR_TYPES)
        val indoorSnapshot = TrackerService.BanalFinalizationSnapshot(
            1, 600, 0.0,
            emptySet(), emptySet(), null,
            BSportType.BIKE, BSportType.BIKE, indoorSportId,
            0.0, false, 0.0, 600, null, BSportType.BIKE, indoorSportId
        )
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = noGpsSession, snapshot = indoorSnapshot)
        )
        verify(exactly = 1) {
            mockRepo.applyInferredIdentity(42L, indoorIdentity.copy(isHighConfidence = true))
        }

        // (B) Base-only RUN lock (explicit == -1L) enforces requireMatchingBSportType = true
        val runIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 2L,
            bSportType = BSportType.RUN,
            equipmentId = -1L,
            stravaSportName = "Run",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every {
            mockDiscoveryManager.resolveIdentityForLockedBaseSport(setOf(10L), BSportType.RUN, any<Double>())
        } returns runIdentity
        val baseRunSnapshot = TrackerService.BanalFinalizationSnapshot(
            1, 600, 3000.0,
            setOf(10L), emptySet(), null,
            BSportType.RUN, BSportType.RUN, 2L,
            3.0, true, 3000.0, 600, null, BSportType.RUN, -1L
        )
        PostWorkoutFinalizer.finalizeLiveSession(
            createInput(liveSession = noGpsSession, snapshot = baseRunSnapshot)
        )
        verify(exactly = 1) {
            mockDiscoveryManager.resolveIdentityForLockedBaseSport(setOf(10L), BSportType.RUN, any<Double>())
        }
        verify(exactly = 1) { mockRepo.applyInferredIdentity(42L, runIdentity) }
    }

    @Test
    @Tst("TST-TRK-104.3")
    fun recomputeMetadataAfterTailTrim_explicitDetailedSportWinsOverHighConfidenceSensor_tstTrk104_3() {
        val gravelSportId = 6L
        val workoutId = 901L
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val mtbHighConf = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 5L,
            bSportType = BSportType.BIKE,
            equipmentId = 100L,
            stravaSportName = "MountainBikeRide",
            uploadToStrava = 1,
            isHighConfidence = true
        )
        val gravelIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = gravelSportId,
            bSportType = BSportType.BIKE,
            equipmentId = 60L,
            stravaSportName = "GravelRide",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every { mockDiscoveryManager.resolveIdentity(workoutId, any(), any<Double>()) } returns mtbHighConf
        every { mockDiscoveryManager.inferIdentityFromSport(gravelSportId) } returns gravelIdentity
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(workoutId) } returns 5000.0
        every { mockRepo.getWorkoutAvgSpeed(workoutId) } returns 6.5
        every { mockRepo.getWorkoutFileBaseName(workoutId) } returns "2026-12-14_gravel"
        every { mockRepo.getWorkoutName(workoutId) } returns "2026-12-14_gravel"
        every { mockRepo.getWorkoutClusterId(workoutId) } returns -1L
        every { mockRepo.getWorkoutPolyline(workoutId) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-12-14_gravel") } returns
            PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = workoutId,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.BIKE,
                userSelectedSportType = BSportType.BIKE,
                userSelectedSportTypeId = gravelSportId,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )

        verify(exactly = 1) { mockDiscoveryManager.inferIdentityFromSport(gravelSportId) }
        verify(exactly = 1) {
            mockRepo.applyInferredIdentity(workoutId, gravelIdentity.copy(isHighConfidence = true))
        }

        // Base-only RUN lock in post-trim recomputation constrains sensor lookup to RUN
        val baseRunWorkoutId = 902L
        val runIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 2L,
            bSportType = BSportType.RUN,
            equipmentId = -1L,
            stravaSportName = "Run",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every { mockRepo.getExtremaPosition(baseRunWorkoutId, SensorType.LATITUDE, ExtremaType.START) } returns null
        every { mockRepo.getExtremaPosition(baseRunWorkoutId, SensorType.LATITUDE, ExtremaType.END) } returns null
        every { mockRepo.getWorkoutDistance(baseRunWorkoutId) } returns 4000.0
        every { mockRepo.getWorkoutAvgSpeed(baseRunWorkoutId) } returns 3.0
        every { mockRepo.getWorkoutClusterId(baseRunWorkoutId) } returns -1L
        every {
            mockDiscoveryManager.resolveIdentityForLockedBaseSport(baseRunWorkoutId, BSportType.RUN, any<Double>())
        } returns runIdentity

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = baseRunWorkoutId,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.RUN,
                userSelectedSportType = BSportType.RUN,
                userSelectedSportTypeId = -1L,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { mockDiscoveryManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )

        verify(exactly = 1) {
            mockDiscoveryManager.resolveIdentityForLockedBaseSport(baseRunWorkoutId, BSportType.RUN, any<Double>())
        }
        verify(exactly = 1) { mockRepo.applyInferredIdentity(baseRunWorkoutId, runIdentity) }
    }

    private fun buildRealMultiSportDiscoveryManager(
        deviceIds: Set<Long>,
        equipmentId: Long,
        linkedSportIds: List<Long>,
        speedMatchedSportIds: List<Long>,
        explicitSportId: Long = -1L
    ): EquipmentAndSportTypeDiscoveryManager {
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val activeDevices = mockk<ActiveDevicesDbHelper>(relaxed = true)
        val equipmentDb = mockk<EquipmentDbHelper>(relaxed = true)
        val linkMgr = mockk<SportTypeEquipmentLinkManager>(relaxed = true)
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { activeDevices.getDatabaseIdsOfActiveDevices(any()) } returns deviceIds.toList()
        deviceIds.forEach { dId ->
            every { equipmentDb.getLinkedEquipmentIdsFromDeviceId(dId) } returns listOf(equipmentId)
        }
        every { equipmentDb.isEquipmentRetired(equipmentId) } returns false
        every { linkMgr.getSportTypeIdsForEquipment(equipmentId) } returns linkedSportIds
        every { sportDb.getSportTypesIdList(any(), any<Double>()) } returns speedMatchedSportIds
        linkedSportIds.forEach { sId ->
            every { sportDb.getBSportType(sId) } returns BSportType.BIKE
            every { sportDb.getUIName(sId) } returns if (sId == 102L) "Einkaufen" else "Radeln"
            every { sportDb.getStravaName(sId) } returns if (sId == 102L) "EBikeRide" else "Ride"
        }
        if (explicitSportId > 0L) {
            every { sportDb.getBSportType(explicitSportId) } returns BSportType.BIKE
            every { sportDb.getUIName(explicitSportId) } returns "Radeln"
            every { sportDb.getStravaName(explicitSportId) } returns "Ride"
            every { linkMgr.getEquipmentIdsForSport(explicitSportId) } returns listOf(equipmentId)
            every { equipmentDb.getEquipmentNameFromId(equipmentId) } returns "CityBike"
            every { equipmentDb.getEquipmentId("CityBike") } returns equipmentId
        }
        return EquipmentAndSportTypeDiscoveryManager(
            context = mockContext,
            sportTypeManager = sportDb,
            activeDevicesHelper = activeDevices,
            equipmentDbHelper = equipmentDb,
            sportTypeEquipmentLinkHelper = linkMgr,
            workoutSummariesManager = summariesDb
        )
    }

    @Test
    @Tst("TST-SET-021")
    fun finalizeLiveSession_multiSportHardwareIntersectsClusterAndRespectsVetoes_TST_SET_021() {
        val radelnId = 101L
        val einkaufenId = 102L
        val mtbDisjointId = 103L
        val bikeId = 77L
        val einkaufenCluster = WorkoutCluster(
            id = 50L, name = "Zum Bäcker", probableSportId = einkaufenId,
            startLat = 48.100, startLng = 11.500, endLat = 48.105, endLng = 11.505,
            maxDispLat = 48.105, maxDispLng = 11.505, refDistance = 1000.0,
            hitCount = 3, hasCounter = true, bSportType = BSportType.BIKE
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every {
            mockContext.getString(com.atrainingtracker.R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val a = args[1] as Array<*>
            "${a[0]} #${a[1]}"
        }

        // Criterion 1: Multi-sport bike {Radeln, Einkaufen} intersects cluster Einkaufen -> selects Einkaufen + keeps bikeId
        val multiSportManager = buildRealMultiSportDiscoveryManager(
            deviceIds = setOf(10L),
            equipmentId = bikeId,
            linkedSportIds = listOf(radelnId, einkaufenId),
            speedMatchedSportIds = listOf(radelnId)
        )
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns multiSportManager
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), eq(setOf(BSportType.BIKE)),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns einkaufenCluster

        PostWorkoutFinalizer.finalizeLiveSession(createInput())

        verify(exactly = 1) {
            mockRepo.applyInferredIdentity(
                42L,
                match { it.sportId == einkaufenId && it.equipmentId == bikeId && it.isHighConfidence && it.stravaSportName == "EBikeRide" }
            )
        }
        verify(exactly = 1) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, 42L, einkaufenId, BSportType.BIKE)
        }

        // Criterion 2a: Disjoint cluster sport on multi-sport bike -> hardware sovereignty preserves Radeln
        val disjointCluster = einkaufenCluster.copy(id = 51L, probableSportId = mtbDisjointId)
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), eq(setOf(BSportType.BIKE)),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns disjointCluster
        PostWorkoutFinalizer.finalizeLiveSession(createInput())
        verify(atLeast = 1) {
            mockRepo.applyInferredIdentity(
                42L,
                match { it.sportId == radelnId && it.equipmentId == bikeId && it.isHighConfidence }
            )
        }

        // Criterion 2b: Single-sport bike {Radeln} + cluster Einkaufen -> hardware veto preserves Radeln
        val singleSportManager = buildRealMultiSportDiscoveryManager(
            deviceIds = setOf(10L),
            equipmentId = bikeId,
            linkedSportIds = listOf(radelnId),
            speedMatchedSportIds = listOf(radelnId)
        )
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns singleSportManager
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), eq(setOf(BSportType.BIKE)),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns einkaufenCluster
        PostWorkoutFinalizer.finalizeLiveSession(createInput())
        verify(atLeast = 2) {
            mockRepo.applyInferredIdentity(
                42L,
                match { it.sportId == radelnId && it.equipmentId == bikeId && it.isHighConfidence }
            )
        }

        // Criterion 3: Explicit user detailed sport Radeln overrides cluster Einkaufen even on multi-sport bike
        val explicitManager = buildRealMultiSportDiscoveryManager(
            deviceIds = setOf(10L),
            equipmentId = bikeId,
            linkedSportIds = listOf(radelnId, einkaufenId),
            speedMatchedSportIds = listOf(radelnId),
            explicitSportId = radelnId
        )
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns explicitManager
        val explicitSnapshot = TrackerService.BanalFinalizationSnapshot(
            1, 133, 1000.0,
            setOf(10L), emptySet(), null,
            BSportType.BIKE, BSportType.BIKE, radelnId,
            7.5, true, 1000.0, 133, null, BSportType.BIKE, radelnId
        )
        PostWorkoutFinalizer.finalizeLiveSession(createInput(snapshot = explicitSnapshot))
        verify(atLeast = 3) {
            mockRepo.applyInferredIdentity(
                42L,
                match { it.sportId == radelnId && it.isHighConfidence }
            )
        }
    }

    @Test
    @Tst("TST-SET-021")
    fun recomputeMetadataAfterTailTrim_multiSportHardwareIntersectsClusterAndRespectsVetoes_TST_SET_021() {
        val radelnId = 101L
        val einkaufenId = 102L
        val bikeId = 77L
        val workoutId = 905L
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val einkaufenCluster = WorkoutCluster(
            id = 55L, name = "Zum Bäcker", probableSportId = einkaufenId,
            startLat = start.latitude, startLng = start.longitude,
            endLat = end.latitude, endLng = end.longitude,
            maxDispLat = apex.latitude, maxDispLng = apex.longitude,
            refDistance = 2000.0, hitCount = 3, hasCounter = true, bSportType = BSportType.BIKE
        )
        val multiSportManager = buildRealMultiSportDiscoveryManager(
            deviceIds = setOf(10L),
            equipmentId = bikeId,
            linkedSportIds = listOf(radelnId, einkaufenId),
            speedMatchedSportIds = listOf(radelnId),
            explicitSportId = radelnId
        )
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(workoutId) } returns 2000.0
        every { mockRepo.getWorkoutAvgSpeed(workoutId) } returns 6.5
        every { mockRepo.getWorkoutFileBaseName(workoutId) } returns "2026-12-20_errand"
        every { mockRepo.getWorkoutName(workoutId) } returns "2026-12-20_errand"
        every { mockRepo.getWorkoutClusterId(workoutId) } returns -1L
        every { mockRepo.getWorkoutPolyline(workoutId) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-12-20_errand") } returns
            PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
        every {
            mockContext.getString(com.atrainingtracker.R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val a = args[1] as Array<*>
            "${a[0]} #${a[1]}"
        }
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), eq(setOf(BSportType.BIKE)),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns einkaufenCluster
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)

        // Criterion 1: Post-trim recomputation intersects multi-sport bike with Einkaufen cluster
        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = workoutId,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.BIKE,
                userSelectedSportType = null,
                userSelectedSportTypeId = -1L,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { multiSportManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )
        verify(exactly = 1) {
            mockRepo.applyInferredIdentity(
                workoutId,
                match { it.sportId == einkaufenId && it.equipmentId == bikeId && it.isHighConfidence }
            )
        }
        verify(exactly = 1) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, workoutId, einkaufenId, BSportType.BIKE)
        }

        // Criterion 3: Explicit user detailed sport Radeln overrides cluster Einkaufen post-trim
        val explicitWorkoutId = 906L
        every { mockRepo.getExtremaPosition(explicitWorkoutId, SensorType.LATITUDE, ExtremaType.START) } returns start
        every { mockRepo.getExtremaPosition(explicitWorkoutId, SensorType.LATITUDE, ExtremaType.END) } returns end
        every { mockRepo.getExtremaPosition(explicitWorkoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
        every { mockRepo.getWorkoutDistance(explicitWorkoutId) } returns 2000.0
        every { mockRepo.getWorkoutAvgSpeed(explicitWorkoutId) } returns 6.5
        every { mockRepo.getWorkoutFileBaseName(explicitWorkoutId) } returns "2026-12-20_explicit"
        every { mockRepo.getWorkoutName(explicitWorkoutId) } returns "2026-12-20_explicit"
        every { mockRepo.getWorkoutClusterId(explicitWorkoutId) } returns -1L
        every { mockRepo.getWorkoutPolyline(explicitWorkoutId) } returns null
        every { mockRepo.getPowerSpeedHrSamples("2026-12-20_explicit") } returns
            PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())

        PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
            context = mockContext,
            workoutId = explicitWorkoutId,
            hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                banalSportType = BSportType.BIKE,
                userSelectedSportType = BSportType.BIKE,
                userSelectedSportTypeId = radelnId,
                deferredFromEndWorkout = true
            ),
            repository = mockRepo,
            knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
            discoveryManagerProvider = { multiSportManager },
            clusterEngineProvider = { mockClusterEngine },
            clusterRepositoryProvider = { mockClusterRepo }
        )
        verify(exactly = 1) {
            mockRepo.applyInferredIdentity(
                explicitWorkoutId,
                match { it.sportId == radelnId && it.isHighConfidence }
            )
        }
    }

    @Test
    @Tst("TST-TRK-022.6")
    fun finalizeLiveSession_preservesCustomNameOnClusterMatchesAndExistingClusterId_TST_TRK_022_6() {
        val cluster = WorkoutCluster(
            id = 77L,
            name = "Hausrunde",
            probableSportId = 2L,
            startLat = 48.100,
            startLng = 11.500,
            endLat = 48.105,
            endLng = 11.505,
            maxDispLat = 48.105,
            maxDispLng = 11.505,
            refDistance = 1000.0,
            hitCount = 3,
            hasCounter = true,
            bSportType = BSportType.BIKE
        )
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(
            emptyList(), emptyList(), emptyList()
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns
            LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every { mockRepo.getWorkoutFileBaseName(42L) } returns "2026-11-22_test"
        every { mockRepo.getWorkoutName(42L) } returns "Shopping Tour"
        every { mockRepo.getWorkoutClusterId(42L) } returns -1L
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns cluster

        // (1a) High-confidence identity + cluster match -> assigns clusterId, preserves "Shopping Tour"
        PostWorkoutFinalizer.finalizeLiveSession(createInput())

        verify(exactly = 1) { mockRepo.updateWorkoutClusterId(42L, 77L) }
        verify(exactly = 0) { mockRepo.updateWorkoutName(42L, any()) }
        verify(exactly = 0) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), eq(42L), any(), any(), any())
        }

        // (1b) Low-confidence identity + cluster match -> passes customWorkoutName = "Shopping Tour"
        val lowConfIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 2L,
            bSportType = BSportType.BIKE,
            equipmentId = -1L,
            stravaSportName = "Ride",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        every {
            mockDiscoveryManager.resolveIdentity(any<Set<Long>>(), any<BSportType>(), any<Double>())
        } returns lowConfIdentity

        PostWorkoutFinalizer.finalizeLiveSession(createInput())

        verify(exactly = 1) {
            mockClusterEngine.assignClusterToWorkout(mockContext, 42L, 77L, false, "Shopping Tour")
        }
        verify(exactly = 0) { mockClusterEngine.assignClusterToWorkout(any(), eq(42L), any()) }
        verify(exactly = 0) { mockRepo.updateWorkoutName(42L, any()) }

        // (1c) Existing manual clusterId > 0L -> preserves existingClusterId and custom name
        every { mockRepo.getWorkoutClusterId(42L) } returns 99L
        PostWorkoutFinalizer.finalizeLiveSession(createInput())

        verify(exactly = 1) { mockRepo.updateWorkoutClusterId(42L, 77L) } // still only from (1a)
        verify(exactly = 1) {
            mockClusterEngine.assignClusterToWorkout(mockContext, 42L, 77L, false, "Shopping Tour")
        } // still only from (1b)
        verify(exactly = 0) { mockRepo.updateWorkoutName(42L, any()) }
    }

    @Test
    @Tst("TST-TRK-022.6")
    fun finalizeLiveSession_preservesCustomNameAgainstLieblingsorteAndMilestone_TST_TRK_022_6() {
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(
            emptyList(), emptyList(), emptyList()
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns
            LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every { mockRepo.getWorkoutFileBaseName(42L) } returns "2026-11-22_test"
        every { mockRepo.getWorkoutName(42L) } returns "  Shopping Tour  "
        every { mockRepo.getWorkoutClusterId(42L) } returns -1L

        var knownLocationsEvaluated = false
        val celebration = PostWorkoutFinalizer.finalizeLiveSession(
            createInput(knownLocationsProvider = {
                knownLocationsEvaluated = true
                mockKnownLocationsRepo
            })
        )

        assertNull("Milestone dialog must not replace/trigger over custom workout name", celebration)
        assertFalse("Lieblingsorte lookup must be skipped when custom name exists", knownLocationsEvaluated)
        verify(exactly = 0) { mockRepo.updateWorkoutName(42L, any()) }
        verify(exactly = 0) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), eq(42L), any(), any(), any())
        }
    }

    @Test
    @Tst("TST-TRK-022.6")
    fun finalizeLiveSession_autoNamesDefaultNullBlankAndFileBaseNamesNormally_TST_TRK_022_6() {
        var storedWorkoutName: String? = null
        every { mockRepo.getPowerSpeedHrSamples(any()) } returns PowerSpeedHrSamples(
            emptyList(), emptyList(), emptyList()
        )
        every { mockRepo.getExtremaPosition(42L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns
            LatLng(48.105, 11.505)
        every { mockRepo.getWorkoutMethod(42L) } returns null
        every { mockRepo.getWorkoutFileBaseName(42L) } returns "2026-11-22_test"
        every { mockRepo.getWorkoutClusterId(42L) } returns -1L
        // Stateful name store so Step 5 updateWorkoutName mutations are visible to Step 6
        every { mockRepo.getWorkoutName(42L) } answers { storedWorkoutName }
        every { mockRepo.updateWorkoutName(42L, any()) } answers {
            storedWorkoutName = secondArg()
        }

        // (3a) Null, blank, exact fileBaseName, and whitespace-padded fileBaseName get Lieblingsorte
        // name in Step 5 AND still trigger Milestone evaluation in Step 6
        val uneditedNames = listOf<String?>(null, "   ", "2026-11-22_test", " 2026-11-22_test ")
        uneditedNames.forEach { initialName ->
            storedWorkoutName = initialName
            val celebration = PostWorkoutFinalizer.finalizeLiveSession(createInput())
            assertEquals("Home Round Trip", storedWorkoutName)
            assertNotNull("Default name '$initialName' must still trigger milestone eval", celebration)
        }
        verify(exactly = uneditedNames.size) { mockRepo.updateWorkoutName(42L, "Home Round Trip") }
        verify(exactly = uneditedNames.size) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, 42L, 2L, BSportType.BIKE)
        }

        // (3b) Bounce 1/5 regression check: unedited name matching a Lieblingsstrecke cluster in Step 5
        // updates WORKOUT_NAME to "Hausrunde #4" and Step 6 MUST STILL invoke Milestone evaluation
        every {
            mockContext.getString(com.atrainingtracker.R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val a = args[1] as Array<*>
            "${a[0]} #${a[1]}"
        }
        val cluster = WorkoutCluster(
            id = 77L,
            name = "Hausrunde",
            probableSportId = 2L,
            startLat = 48.100,
            startLng = 11.500,
            endLat = 48.105,
            endLng = 11.505,
            maxDispLat = 48.105,
            maxDispLng = 11.505,
            refDistance = 1000.0,
            hitCount = 3,
            hasCounter = true,
            bSportType = BSportType.BIKE
        )
        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(), any(), any<Set<BSportType>>(),
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns cluster
        storedWorkoutName = "2026-11-22_test"

        val clusterCelebration = PostWorkoutFinalizer.finalizeLiveSession(createInput())
        assertEquals("Hausrunde #4", storedWorkoutName)
        assertNotNull("Cluster-auto-named workout must still trigger milestone eval", clusterCelebration)
        verify(exactly = 1) { mockRepo.updateWorkoutName(42L, "Hausrunde #4") }
        verify(exactly = uneditedNames.size + 1) {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(mockContext, 42L, 2L, BSportType.BIKE)
        }
    }

    @Test
    @Tst("TST-TRK-022.7")
    fun recomputeMetadataAfterTailTrim_preservesCustomNameRegardlessOfDeferredFlag_TST_TRK_022_7() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6980, 9.0100)
        val matchedCluster = WorkoutCluster(
            id = 33L,
            name = "Parkrunde",
            probableSportId = 3L,
            startLat = start.latitude,
            startLng = start.longitude,
            endLat = end.latitude,
            endLng = end.longitude,
            maxDispLat = apex.latitude,
            maxDispLng = apex.longitude,
            refDistance = 3000.0,
            hitCount = 4,
            hasCounter = true,
            bSportType = BSportType.RUN
        )
        val lowConfRunIdentity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 3L,
            bSportType = BSportType.RUN,
            equipmentId = -1L,
            stravaSportName = "Run",
            uploadToStrava = 1,
            isHighConfidence = false
        )
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        every { WorkoutAutoNamingHelper.generateWorkoutName(any(), any(), any(), any(), any(), any()) } returns
            "Auto Park Run"

        for ((idx, deferredFlag) in listOf(false, true).withIndex()) {
            val wIdCluster = 950L + idx * 2
            every { mockRepo.getExtremaPosition(wIdCluster, SensorType.LATITUDE, ExtremaType.START) } returns start
            every { mockRepo.getExtremaPosition(wIdCluster, SensorType.LATITUDE, ExtremaType.END) } returns end
            every { mockRepo.getExtremaPosition(wIdCluster, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
            every { mockRepo.getWorkoutDistance(wIdCluster) } returns 3000.0
            every { mockRepo.getWorkoutAvgSpeed(wIdCluster) } returns 2.8
            every { mockRepo.getWorkoutFileBaseName(wIdCluster) } returns "2026-12-25_trim_c_$idx"
            every { mockRepo.getWorkoutName(wIdCluster) } returns "Shopping Tour"
            every { mockRepo.getWorkoutClusterId(wIdCluster) } returns -1L
            every { mockRepo.getWorkoutPolyline(wIdCluster) } returns null
            every { mockRepo.getPowerSpeedHrSamples("2026-12-25_trim_c_$idx") } returns
                PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
            every { mockDiscoveryManager.resolveIdentity(wIdCluster, BSportType.UNKNOWN, any<Double>()) } returns
                lowConfRunIdentity
            every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, any<Double>()) } returns
                setOf(BSportType.RUN)
            every {
                mockClusterEngine.suggestCluster(
                    start, end, apex, 3000.0, null, setOf(BSportType.RUN),
                    any(), any(), any(), any(), any(), any(), any()
                )
            } returns matchedCluster

            PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
                context = mockContext,
                workoutId = wIdCluster,
                hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                    banalSportType = BSportType.UNKNOWN,
                    deferredFromEndWorkout = deferredFlag
                ),
                repository = mockRepo,
                knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
                discoveryManagerProvider = { mockDiscoveryManager },
                clusterEngineProvider = { mockClusterEngine },
                clusterRepositoryProvider = { mockClusterRepo }
            )

            verify(exactly = 1) {
                mockClusterEngine.assignClusterToWorkout(mockContext, wIdCluster, 33L, false, "Shopping Tour")
            }
            verify(exactly = 0) {
                MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), eq(wIdCluster), any(), any(), any())
            }

            // No cluster match -> skips Lieblingsorte and Milestone overwrite for both deferredFlag values
            val wIdNoCluster = wIdCluster + 1
            every { mockRepo.getExtremaPosition(wIdNoCluster, SensorType.LATITUDE, ExtremaType.START) } returns start
            every { mockRepo.getExtremaPosition(wIdNoCluster, SensorType.LATITUDE, ExtremaType.END) } returns end
            every { mockRepo.getExtremaPosition(wIdNoCluster, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns
                apex
            every { mockRepo.getWorkoutDistance(wIdNoCluster) } returns 3000.0
            every { mockRepo.getWorkoutAvgSpeed(wIdNoCluster) } returns 2.8
            every { mockRepo.getWorkoutFileBaseName(wIdNoCluster) } returns "2026-12-25_trim_n_$idx"
            every { mockRepo.getWorkoutName(wIdNoCluster) } returns "Shopping Tour"
            every { mockRepo.getWorkoutClusterId(wIdNoCluster) } returns -1L
            every { mockRepo.getWorkoutPolyline(wIdNoCluster) } returns null
            every { mockRepo.getPowerSpeedHrSamples("2026-12-25_trim_n_$idx") } returns
                PowerSpeedHrSamples(emptyList(), emptyList(), emptyList())
            every { mockDiscoveryManager.resolveIdentity(wIdNoCluster, BSportType.UNKNOWN, any<Double>()) } returns
                lowConfRunIdentity
            every {
                mockClusterEngine.suggestCluster(
                    start, end, apex, 3000.0, null, setOf(BSportType.RUN),
                    any(), any(), any(), any(), any(), any(), any()
                )
            } returns null

            PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
                context = mockContext,
                workoutId = wIdNoCluster,
                hints = PostWorkoutFinalizer.PostTrimMetadataHints(
                    banalSportType = BSportType.UNKNOWN,
                    deferredFromEndWorkout = deferredFlag
                ),
                repository = mockRepo,
                knownLocationsRepositoryProvider = { mockKnownLocationsRepo },
                discoveryManagerProvider = { mockDiscoveryManager },
                clusterEngineProvider = { mockClusterEngine },
                clusterRepositoryProvider = { mockClusterRepo }
            )

            verify(exactly = 0) { mockRepo.updateWorkoutName(wIdNoCluster, any()) }
            verify(exactly = 0) {
                MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), eq(wIdNoCluster), any(), any(), any())
            }
        }
    }
}
