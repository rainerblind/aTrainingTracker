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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import android.content.IntentFilter
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.physiology.TrainingLoadSource
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Field
import java.time.LocalDateTime

/**
 * Verifies [WorkoutRepository.saveWorkoutWithRaceResult] immediately recomputes in-memory
 * `trainingLoad` when the user adds/edits/clears RPE or changes sport type (`REQ-WKO-047.2`, `ATT-10896`).
 */
class WorkoutRepositoryTrainingLoadEditTest {

    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockMetricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)
    private val mockClusterEngine = mockk<WorkoutClusterEngine>(relaxed = true)
    private val mockSettingsStore = mockk<SettingsDataStore>(relaxed = true)
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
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

        mockkConstructor(IntentFilter::class)
        every { anyConstructed<IntentFilter>().addAction(any()) } returns Unit

        mockkStatic(LocalBroadcastManager::class)
        every { LocalBroadcastManager.getInstance(any()) } returns mockk(relaxed = true)

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        every { mockApplication.applicationContext } returns mockApplication

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb

        mockkObject(AthleteMetricsDatabaseManager.Companion)
        every { AthleteMetricsDatabaseManager.getInstance(any()) } returns mockMetricsDb

        every { mockMetricsDb.getEntriesByType(any()) } returns emptyList()
        every { mockSettingsStore.getHrRestSync() } returns 50
        every { mockSettingsStore.getHrMaxSync() } returns 190
        every { mockSettingsStore.getHrMaxRunSync() } returns 194
        every { mockSettingsStore.getHrMaxBikeSync() } returns 184
        every { mockSettingsStore.getLthrRunSync() } returns 176
        every { mockSettingsStore.getLthrBikeSync() } returns 164
        every { mockSettingsStore.getFtpSync() } returns 250

        WorkoutClusterEngine.resetForTesting(mockClusterEngine)
        SettingsDataStore.setInstanceForTesting(mockSettingsStore)
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockkConstructor(ExportManager::class)
        every { anyConstructed<ExportManager>().exportWorkout(any()) } returns mockk(relaxed = true)

        val constructor = WorkoutRepository::class.java.getDeclaredConstructor(Application::class.java)
        constructor.isAccessible = true
        repository = constructor.newInstance(mockApplication)
    }

    @After
    fun tearDown() {
        ArchTaskExecutor.getInstance().setDelegate(null)
        WorkoutRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun seedWorkouts(workouts: List<WorkoutData>) {
        val field: Field = WorkoutRepository::class.java.getDeclaredField("_allWorkouts")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(repository) as MutableStateFlow<List<WorkoutData>>
        flow.value = workouts
    }

    private suspend fun awaitWorkout(workoutId: Long, predicate: (WorkoutData) -> Boolean): WorkoutData {
        repeat(50) {
            val found = repository.allWorkouts.value.find { it.id == workoutId }
            if (found != null && predicate(found)) return found
            delay(20)
        }
        return repository.allWorkouts.value.first { it.id == workoutId }
    }

    private fun sampleWorkout(
        id: Long,
        sportId: Long = 1L,
        sportName: String = "Hike",
        bSportType: BSportType = BSportType.UNKNOWN,
        activeTimeSec: Long = 3600L,
        rpe: Int? = null,
        trainingLoad: ResolvedTrainingLoad? = null
    ) = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "workout_$id",
        workoutName = "Session $id",
        sportId = sportId,
        sportName = sportName,
        bSportType = bSportType,
        startTimeS = 1_798_037_026L,
        formattedDate = "2026-12-23",
        formattedTime = "14:43",
        localDateTime = LocalDateTime.of(2026, 12, 23, 14, 43),
        equipmentName = null,
        equipmentId = 0L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 5000.0,
        maxDisplacement = 2000.0,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 1.4,
        ascentMeters = 50L,
        descentMeters = 50L,
        minAltitude = null,
        maxAltitude = null,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null,
        rpe = rpe,
        trainingLoad = trainingLoad
    )

    @Test
    @Tst("TST-WKO-047.2")
    fun saveWorkoutWithRaceResult_addEditClearRpe_updatesInMemoryTrainingLoadImmediately_TST_WKO_047_2() = runBlocking {
        every { mockSummariesDb.getExtremaForWorkouts(listOf(501L)) } returns emptyList()
        val initial = sampleWorkout(id = 501L, rpe = null, trainingLoad = null)
        seedWorkouts(listOf(initial))

        // 1. Add RPE 8 on 1h session -> 100.0 RPE load
        repository.saveWorkoutWithRaceResult(initial.copy(rpe = 8))
        val afterAdd = awaitWorkout(501L) { it.rpe == 8 }
        val loadAfterAdd = afterAdd.trainingLoad
        assertNotNull(loadAfterAdd)
        assertEquals(TrainingLoadSource.RPE, loadAfterAdd!!.primarySource)
        assertEquals(100.0, loadAfterAdd.primaryLoad, 1e-6)
        assertEquals(loadAfterAdd, afterAdd.detailsData.trainingLoad)

        // 2. Edit RPE 8 -> 5 -> 60.0 RPE load
        repository.saveWorkoutWithRaceResult(afterAdd.copy(rpe = 5))
        val afterEdit = awaitWorkout(501L) { it.rpe == 5 }
        val loadAfterEdit = afterEdit.trainingLoad
        assertNotNull(loadAfterEdit)
        assertEquals(TrainingLoadSource.RPE, loadAfterEdit!!.primarySource)
        assertEquals(60.0, loadAfterEdit.primaryLoad, 1e-6)

        // 3. Clear RPE -> null trainingLoad
        repository.saveWorkoutWithRaceResult(afterEdit.copy(rpe = null))
        val afterClear = awaitWorkout(501L) { it.rpe == null }
        assertNull("Clearing RPE on unmonitored workout must clear stale trainingLoad", afterClear.trainingLoad)
        assertNull(afterClear.detailsData.trainingLoad)
    }

    @Test
    @Tst("TST-WKO-047.2")
    fun saveWorkoutWithRaceResult_sportTypeChange_recomputesTrainingLoadWithSportThresholds_TST_WKO_047_2() = runBlocking {
        val extrema = listOf(
            WorkoutSummariesDatabaseManager.ExtremaRecord(601L, SensorType.HR, ExtremaType.AVG, 155.0, null)
        )
        every { mockSummariesDb.getExtremaForWorkouts(listOf(601L)) } returns extrema
        every { mockMetricsDb.getEntriesByType(AthleteMetricType.HR_REST_BPM) } returns listOf(
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.HR_REST_BPM, 50.0)
        )
        every { mockMetricsDb.getEntriesByType(AthleteMetricType.HR_MAX_BIKE_BPM) } returns listOf(
            AthleteMetricEntry(2L, 1_000_000L, AthleteMetricType.HR_MAX_BIKE_BPM, 184.0)
        )
        every { mockMetricsDb.getEntriesByType(AthleteMetricType.LTHR_BIKE_BPM) } returns listOf(
            AthleteMetricEntry(3L, 1_000_000L, AthleteMetricType.LTHR_BIKE_BPM, 164.0)
        )
        every { mockMetricsDb.getEntriesByType(AthleteMetricType.HR_MAX_RUN_BPM) } returns listOf(
            AthleteMetricEntry(4L, 1_000_000L, AthleteMetricType.HR_MAX_RUN_BPM, 194.0)
        )
        every { mockMetricsDb.getEntriesByType(AthleteMetricType.LTHR_RUN_BPM) } returns listOf(
            AthleteMetricEntry(5L, 1_000_000L, AthleteMetricType.LTHR_RUN_BPM, 176.0)
        )

        val expectedBikeHr = PowerPhysiologyCalculator.calculateHrTss(3600.0, 155.0, 50.0, 184.0, 164.0)!!
        val expectedRunHr = PowerPhysiologyCalculator.calculateHrTss(3600.0, 155.0, 50.0, 194.0, 176.0)!!

        val initialBike = sampleWorkout(
            id = 601L,
            sportId = 1L,
            sportName = "Road Bike",
            bSportType = BSportType.BIKE,
            trainingLoad = ResolvedTrainingLoad(expectedBikeHr, TrainingLoadSource.HR, null)
        )
        seedWorkouts(listOf(initialBike))

        // Change sport type BIKE -> RUN: must switch to Run HRmax=194 / LTHR=176
        repository.saveWorkoutWithRaceResult(
            initialBike.copy(sportId = 2L, sportName = "Running", bSportType = BSportType.RUN)
        )
        val afterSwitch = awaitWorkout(601L) { it.bSportType == BSportType.RUN }
        val loadAfterSwitch = afterSwitch.trainingLoad
        assertNotNull(loadAfterSwitch)
        assertEquals(TrainingLoadSource.HR, loadAfterSwitch!!.primarySource)
        assertEquals(expectedRunHr, loadAfterSwitch.primaryLoad, 1e-6)
    }
}
