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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end integration test verifying that [PostWorkoutFinalizer.finalizeLiveSession] persists
 * locked Front and Rear wheel circumferences to [EquipmentRepository] even after duplicate
 * [BANALServiceRepository.clearBreadcrumbs] calls during workout stop (`REQ-SEN-038.1`, `TST-SEN-038.1`, `ATT-9951`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PostWorkoutFinalizerItpmsTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockContext: Context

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
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)
    }

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    @Tst("TST-SEN-038.1")
    fun testFinalizeLiveSession_persistsFrontAndRearWheelHistoryAfterDuplicateClearBreadcrumbs_tstSen038_1() {
        val bikeId = 42L
        val frontSensorId = 301L
        val rearSensorId = 302L

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        val persisted = mutableListOf<WheelCircumferenceRecord>()
        every {
            mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any())
        } answers {
            val rec = WheelCircumferenceRecord(
                id = (persisted.size + 1).toLong(),
                equipmentId = firstArg(),
                timestampMs = secondArg(),
                wheelPosition = thirdArg(),
                circumferenceMm = arg(3),
                source = arg(4)
            )
            persisted.add(rec)
            rec.id
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.configureItpmsForTesting(
            loader = { 2.105 },
            ioDispatcher = testDispatcher,
            rawReader = { 2.105 },
            writer = { _, _ -> },
            historyReader = { emptyList() }
        )
        repo.setCachedWheelPosition(frontSensorId, WheelPosition.FRONT, equipmentId = bikeId)
        repo.setCachedWheelPosition(rearSensorId, WheelPosition.REAR, equipmentId = bikeId)

        val frontEst = repo.perDeviceItpmsEstimators.getOrPut(frontSensorId) { IndirectTpmsEstimator(2.105) }
        val rearEst = repo.perDeviceItpmsEstimators.getOrPut(rearSensorId) { IndirectTpmsEstimator(2.105) }
        frontEst.onGatedStep(2050.0, 2050.0 / 2.104)
        rearEst.onGatedStep(2050.0, 2050.0 / 2.094)

        // Simulate TrainingApplication.stopTracking() + trackingModeReceiver(READY) running BEFORE PostWorkoutFinalizer
        repo.clearBreadcrumbs()
        repo.clearBreadcrumbs()
        assertFalse(frontEst.isStartLocked)
        assertFalse(rearEst.isStartLocked)

        // Wire PostWorkoutFinalizer dependencies
        mockkStatic(StreamSummaryCalculator::class)
        every { StreamSummaryCalculator.encodePolyline(any(), any()) } returns ""
        every { StreamSummaryCalculator.encodeDoubleStreamOrEmpty(any()) } returns ""

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery
        every { mockDiscovery.resolveIdentity(any<Set<Long>>(), any(), any()) } returns
            EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
                sportId = 1L,
                bSportType = BSportType.BIKE,
                equipmentId = bikeId,
                stravaSportName = "Ride",
                uploadToStrava = 0,
                isHighConfidence = true
            )

        val mockClusterEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        mockkObject(WorkoutClusterEngine.Companion)
        every { WorkoutClusterEngine.getInstance(any()) } returns mockClusterEngine

        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockkStatic(MilestoneAutoNamingManager::class)
        every {
            MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), any(), any(), any(), any())
        } returns null

        val input = PostWorkoutFinalizer.FinalizationInput(
            context = mockContext,
            repository = mockk<WorkoutRepository>(relaxed = true),
            knownLocationsRepositoryProvider = { mockk<KnownLocationsRepository>(relaxed = true) },
            banalService = null,
            diagnosticCollector = WorkoutRecordingErrorCollector(),
            snapshot = null,
            workoutId = 999L,
            baseFileName = null,
            liveSession = LiveWorkoutSession(999L, emptySet()),
            effectiveAvgSpeed = 8.0,
            effectiveAvgSpeedCalculable = true,
            effectiveDistanceTotalM = 5000.0,
            effectiveTimeActiveS = 625,
            deferHrPhysiologyToPostProcessing = true,
            activeSessionDeviceIdsProvider = { setOf(frontSensorId, rearSensorId) },
            fallbackSportTypeIdProvider = { 1L },
            importantSensorTypes = emptySet(),
            guessCommuteAndTrainerCallback = {},
            debugLogging = false
        )

        PostWorkoutFinalizer.finalizeLiveSession(input)

        assertEquals("PostWorkoutFinalizer must persist both Front and Rear history rows", 2, persisted.size)
        assertTrue(
            persisted.any {
                it.equipmentId == bikeId && it.wheelPosition == WheelPosition.FRONT &&
                    it.circumferenceMm == 2104 && it.source == WheelCircumferenceRecord.SOURCE_GNSS_AUTO
            }
        )
        assertTrue(
            persisted.any {
                it.equipmentId == bikeId && it.wheelPosition == WheelPosition.REAR &&
                    it.circumferenceMm == 2094 && it.source == WheelCircumferenceRecord.SOURCE_GNSS_AUTO
            }
        )

        // Running finalizeLiveSession a second time must NOT insert duplicate rows
        PostWorkoutFinalizer.finalizeLiveSession(input)
        assertEquals("Second finalizeLiveSession must not duplicate wheel history rows", 2, persisted.size)
    }

    // REQ-SEN-040.4 / TST-SEN-040.4: Stage 7a honors post-cluster WorkoutData.equipmentId when pre-cluster identity.equipmentId == -1L
    @Test
    @Tst("TST-SEN-040.4")
    fun testFinalizeLiveSession_honorsPostClusterEquipmentIdWhenPreClusterIdentityAmbiguous_tstSen040_4() {
        val postClusterBikeId = 77L
        val wheelSensorId = 401L
        val persisted = mutableListOf<WheelCircumferenceRecord>()

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.getWheelPosition(postClusterBikeId, wheelSensorId) } returns WheelPosition.REAR
        every { mockEqRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) } answers {
            val rec = WheelCircumferenceRecord(
                id = (persisted.size + 1).toLong(), equipmentId = firstArg(), timestampMs = secondArg(),
                wheelPosition = thirdArg(), circumferenceMm = arg(3), source = arg(4)
            )
            persisted.add(rec); rec.id
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.configureItpmsForTesting(loader = { 2.105 }, ioDispatcher = testDispatcher, rawReader = { 2.105 }, writer = { _, _ -> })
        val est = repo.perDeviceItpmsEstimators.getOrPut(wheelSensorId) { IndirectTpmsEstimator(2.105) }
        est.onGatedStep(2050.0, 2050.0 / 2.142)
        repo.clearBreadcrumbs()

        mockkStatic(StreamSummaryCalculator::class)
        every { StreamSummaryCalculator.encodePolyline(any(), any()) } returns ""
        every { StreamSummaryCalculator.encodeDoubleStreamOrEmpty(any()) } returns ""

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery
        // Pre-cluster identity is ambiguous (equipmentId == -1L)
        every { mockDiscovery.resolveIdentity(any<Set<Long>>(), any(), any()) } returns
            EquipmentAndSportTypeDiscoveryManager.InferredIdentity(1L, BSportType.BIKE, -1L, "Ride", 0, false)

        val mockClusterEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        mockkObject(WorkoutClusterEngine.Companion)
        every { WorkoutClusterEngine.getInstance(any()) } returns mockClusterEngine
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))
        mockkStatic(MilestoneAutoNamingManager::class)
        every { MilestoneAutoNamingManager.evaluateAndApplyMilestone(any(), any(), any(), any(), any()) } returns null

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val postClusterWorkoutData = mockk<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData>(relaxed = true)
        every { postClusterWorkoutData.equipmentId } returns postClusterBikeId
        every { mockWorkoutRepo.getWorkoutDataDirect(999L) } returns postClusterWorkoutData

        val input = PostWorkoutFinalizer.FinalizationInput(
            context = mockContext, repository = mockWorkoutRepo,
            knownLocationsRepositoryProvider = { mockk<KnownLocationsRepository>(relaxed = true) },
            banalService = null, diagnosticCollector = WorkoutRecordingErrorCollector(), snapshot = null,
            workoutId = 999L, baseFileName = null, liveSession = LiveWorkoutSession(999L, emptySet()),
            effectiveAvgSpeed = 8.0, effectiveAvgSpeedCalculable = true, effectiveDistanceTotalM = 5000.0,
            effectiveTimeActiveS = 625, deferHrPhysiologyToPostProcessing = true,
            activeSessionDeviceIdsProvider = { setOf(wheelSensorId) }, fallbackSportTypeIdProvider = { 1L },
            importantSensorTypes = emptySet(), guessCommuteAndTrainerCallback = {}, debugLogging = false
        )

        PostWorkoutFinalizer.finalizeLiveSession(input)

        assertEquals("Stage 7a must persist converged circumference under post-cluster bike 77", 1, persisted.size)
        assertEquals(postClusterBikeId, persisted.first().equipmentId)
        assertEquals(2142, persisted.first().circumferenceMm)
    }
}
