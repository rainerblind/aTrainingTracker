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

import com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapper

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.TrainingLoadSource
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutCardUiState
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Unit tests verifying multi-sport Training Load hydration and PMC parity in [WorkoutDataMapper]
 * (`REQ-WKO-047.2`, `TST-WKO-047.2`, `ATT-10896`).
 */
class WorkoutDataMapperTrainingLoadTest {

    private val mockContext = mockk<Context>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
    private val mockEquipmentDb = mockk<EquipmentDbHelper>(relaxed = true)
    private val mockStravaDb = mockk<StravaUploadDbHelper>(relaxed = true)

    private lateinit var mapper: WorkoutDataMapper

    @Before
    fun setUp() {
        mapper = WorkoutDataMapper(
            context = mockContext,
            workoutSummariesDatabaseManager = mockSummariesDb,
            sportTypeDatabaseManager = mockSportDb,
            equipmentDbHelper = mockEquipmentDb,
            stravaUploadDbHelper = mockStravaDb
        )
    }

    private fun createSnapshot(
        workoutId: Long,
        sportId: Long = 1L,
        activeTimeSec: Long = 7080L,
        rpe: Int? = null
    ) = WorkoutDataMapper.RawCursorSnapshot(
        workoutId = workoutId,
        sportId = sportId,
        equipmentId = 0L,
        formattedDate = "2026-12-23",
        formattedTime = "14:43:46",
        startTimeS = 1_798_037_026L,
        localDateTime = LocalDateTime.of(2026, 12, 23, 14, 43, 46),
        fileBaseName = "2026-12-23_144346",
        totalDistance = 52_000.0,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        workoutName = "Afternoon Ride",
        clusterId = -1L,
        finished = true,
        commute = false,
        trainer = false,
        race = false,
        source = WorkoutSource.TRACKED,
        uploadToStrava = 0,
        minLat = null,
        minLng = null,
        maxLat = null,
        maxLng = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec + 120L,
        avgSpeedMps = 7.34,
        ascentMeters = 450L,
        descentMeters = 450L,
        description = null,
        goal = null,
        method = null,
        rpe = rpe
    )

    @Test
    @Tst("TST-WKO-047.2")
    fun nonPowerBikeRideAndRun_resolveExactPmcHrTrainingLoad_TST_WKO_047_2() {
        val bikeSnapshot = createSnapshot(workoutId = 101L, sportId = 1L, activeTimeSec = 7080L)
        val bikeBatch = WorkoutDataMapper.BatchMetadata(
            extrema = mapOf(
                101L to listOf(
                    WorkoutSummariesDatabaseManager.ExtremaRecord(101L, SensorType.HR, ExtremaType.AVG, 142.2, null)
                )
            ),
            stravaData = emptyMap(),
            sportTypes = mapOf(1L to WorkoutDataMapper.SportTypeInfo(BSportType.BIKE, "Bike", "Ride")),
            athleteMetrics = mapOf(
                101L to WorkoutDataMapper.AthleteMetricsInfo(
                    effectiveFtpWatts = 260.0,
                    effectiveWeightKg = 74.0,
                    effectiveHrRestBpm = 52.0,
                    effectiveHrMaxBpm = 186.0,
                    effectiveLthrBpm = 166.0
                )
            )
        )

        val workout = mapper.fromSnapshot(bikeSnapshot, bikeBatch)
        val expectedPmcLoad = PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(
            sample = WorkoutTrainingLoadSample(
                timestampMs = bikeSnapshot.startTimeS * 1000L,
                activeTimeSeconds = 7080,
                avgHrBpm = 142.2,
                bSportType = BSportType.BIKE
            ),
            ftpWatts = 260.0,
            hrRestBpm = 52.0,
            hrMaxBpm = 186.0,
            lthrBpm = 166.0
        )

        assertNull("Power-only tss must remain null on non-power ride", workout.tss)
        assertNotNull(workout.trainingLoad)
        assertEquals(TrainingLoadSource.HR, workout.trainingLoad!!.primarySource)
        assertEquals(expectedPmcLoad, workout.trainingLoad!!.primaryLoad, 1e-6)
        assertNull(workout.trainingLoad!!.secondaryHrLoad)
        assertEquals(workout.trainingLoad, workout.detailsData.trainingLoad)
        assertEquals(workout.trainingLoad, WorkoutCardUiState.from(workout).trainingLoad)

        // Running workout with running-specific HRmax & LTHR ignores cycling FTP even if power extrema absent
        val runSnapshot = createSnapshot(workoutId = 102L, sportId = 2L, activeTimeSec = 3600L)
        val runBatch = WorkoutDataMapper.BatchMetadata(
            extrema = mapOf(
                102L to listOf(
                    WorkoutSummariesDatabaseManager.ExtremaRecord(102L, SensorType.HR, ExtremaType.AVG, 162.0, null)
                )
            ),
            stravaData = emptyMap(),
            sportTypes = mapOf(2L to WorkoutDataMapper.SportTypeInfo(BSportType.RUN, "Run", "Run")),
            athleteMetrics = mapOf(
                102L to WorkoutDataMapper.AthleteMetricsInfo(
                    effectiveFtpWatts = 260.0,
                    effectiveWeightKg = 74.0,
                    effectiveHrRestBpm = 50.0,
                    effectiveHrMaxBpm = 194.0,
                    effectiveLthrBpm = 175.0
                )
            )
        )
        val runWorkout = mapper.fromSnapshot(runSnapshot, runBatch)
        val expectedRunPmc = PowerPhysiologyCalculator.calculateHrTss(3600.0, 162.0, 50.0, 194.0, 175.0)!!
        assertNotNull(runWorkout.trainingLoad)
        assertEquals(TrainingLoadSource.HR, runWorkout.trainingLoad!!.primarySource)
        assertEquals(expectedRunPmc, runWorkout.trainingLoad!!.primaryLoad, 1e-6)
    }

    @Test
    @Tst("TST-WKO-047.2")
    fun dualPowerAndHrRide_populatesPrimaryPowerAndSecondaryHrLoad_TST_WKO_047_2() {
        val snapshot = createSnapshot(workoutId = 201L, sportId = 1L, activeTimeSec = 5400L)
        val batch = WorkoutDataMapper.BatchMetadata(
            extrema = mapOf(
                201L to listOf(
                    WorkoutSummariesDatabaseManager.ExtremaRecord(201L, SensorType.POWER, ExtremaType.AVG, 210.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(201L, SensorType.NORMALIZED_POWER, ExtremaType.END, 225.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(201L, SensorType.TSS, ExtremaType.END, 112.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(201L, SensorType.HR, ExtremaType.AVG, 152.0, null)
                )
            ),
            stravaData = emptyMap(),
            sportTypes = mapOf(1L to WorkoutDataMapper.SportTypeInfo(BSportType.BIKE, "Road Bike", "Ride")),
            athleteMetrics = mapOf(
                201L to WorkoutDataMapper.AthleteMetricsInfo(
                    effectiveFtpWatts = 260.0,
                    effectiveWeightKg = 74.0,
                    effectiveHrRestBpm = 52.0,
                    effectiveHrMaxBpm = 186.0,
                    effectiveLthrBpm = 166.0
                )
            )
        )

        val workout = mapper.fromSnapshot(snapshot, batch)
        val expectedHr = PowerPhysiologyCalculator.calculateHrTss(5400.0, 152.0, 52.0, 186.0, 166.0)!!

        assertEquals(112.0, workout.tss!!, 1e-6)
        assertNotNull(workout.trainingLoad)
        assertEquals(TrainingLoadSource.POWER, workout.trainingLoad!!.primarySource)
        assertEquals(112.0, workout.trainingLoad!!.primaryLoad, 1e-6)
        assertNotNull(workout.trainingLoad!!.secondaryHrLoad)
        assertEquals(expectedHr, workout.trainingLoad!!.secondaryHrLoad!!, 1e-6)
    }

    @Test
    @Tst("TST-WKO-047.2")
    fun rpeOnlyAndZeroLoadWorkouts_resolveAndOmitCleanly_TST_WKO_047_2() {
        val rpeSnapshot = createSnapshot(workoutId = 301L, sportId = 3L, activeTimeSec = 3600L, rpe = 5)
        val baseBatch = WorkoutDataMapper.BatchMetadata(
            extrema = emptyMap(),
            stravaData = emptyMap(),
            sportTypes = mapOf(3L to WorkoutDataMapper.SportTypeInfo(BSportType.UNKNOWN, "Hike", "Hike")),
            athleteMetrics = mapOf(
                301L to WorkoutDataMapper.AthleteMetricsInfo(0.0, 74.0),
                302L to WorkoutDataMapper.AthleteMetricsInfo(0.0, 74.0)
            )
        )

        val rpeWorkout = mapper.fromSnapshot(rpeSnapshot, baseBatch)
        assertNotNull(rpeWorkout.trainingLoad)
        assertEquals(TrainingLoadSource.RPE, rpeWorkout.trainingLoad!!.primarySource)
        assertEquals(60.0, rpeWorkout.trainingLoad!!.primaryLoad, 1e-6)
        assertNull(rpeWorkout.trainingLoad!!.secondaryHrLoad)

        val zeroSnapshot = createSnapshot(workoutId = 302L, sportId = 3L, activeTimeSec = 3600L, rpe = null)
        val zeroWorkout = mapper.fromSnapshot(zeroSnapshot, baseBatch)
        assertNull(zeroWorkout.trainingLoad)
        assertNull(zeroWorkout.detailsData.trainingLoad)
        assertNull(WorkoutCardUiState.from(zeroWorkout).trainingLoad)
    }

    @Test
    @Tst("TST-WKO-047.2")
    fun nonPositiveEndExtrema_fallsBackToPositiveMaxTssAndAvgNormalizedPower_TST_WKO_047_2() {
        val tssSnapshot = createSnapshot(workoutId = 401L, sportId = 1L, activeTimeSec = 3600L)
        val npSnapshot = createSnapshot(workoutId = 402L, sportId = 1L, activeTimeSec = 3600L)
        val batch = WorkoutDataMapper.BatchMetadata(
            extrema = mapOf(
                401L to listOf(
                    WorkoutSummariesDatabaseManager.ExtremaRecord(401L, SensorType.TSS, ExtremaType.END, 0.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(401L, SensorType.TSS, ExtremaType.MAX, 95.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(401L, SensorType.HR, ExtremaType.AVG, 148.0, null)
                ),
                402L to listOf(
                    WorkoutSummariesDatabaseManager.ExtremaRecord(402L, SensorType.TSS, ExtremaType.END, Double.NaN, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(402L, SensorType.NORMALIZED_POWER, ExtremaType.END, 0.0, null),
                    WorkoutSummariesDatabaseManager.ExtremaRecord(402L, SensorType.NORMALIZED_POWER, ExtremaType.AVG, 250.0, null)
                )
            ),
            stravaData = emptyMap(),
            sportTypes = mapOf(1L to WorkoutDataMapper.SportTypeInfo(BSportType.BIKE, "Road Bike", "Ride")),
            athleteMetrics = mapOf(
                401L to WorkoutDataMapper.AthleteMetricsInfo(
                    effectiveFtpWatts = 250.0,
                    effectiveWeightKg = 74.0,
                    effectiveHrRestBpm = 50.0,
                    effectiveHrMaxBpm = 186.0,
                    effectiveLthrBpm = 166.0
                ),
                402L to WorkoutDataMapper.AthleteMetricsInfo(
                    effectiveFtpWatts = 250.0,
                    effectiveWeightKg = 74.0
                )
            )
        )

        // TSS END=0.0 must NOT short-circuit MAX=95.0
        val tssWorkout = mapper.fromSnapshot(tssSnapshot, batch)
        assertNotNull(tssWorkout.trainingLoad)
        assertEquals(TrainingLoadSource.POWER, tssWorkout.trainingLoad!!.primarySource)
        assertEquals(95.0, tssWorkout.trainingLoad!!.primaryLoad, 1e-6)
        assertNotNull(tssWorkout.trainingLoad!!.secondaryHrLoad)

        // TSS END=NaN and NP END=0.0 must fall back to NP AVG=250W (1h @ FTP 250W -> 100.0 Power load)
        val npWorkout = mapper.fromSnapshot(npSnapshot, batch)
        assertNotNull(npWorkout.trainingLoad)
        assertEquals(TrainingLoadSource.POWER, npWorkout.trainingLoad!!.primarySource)
        assertEquals(100.0, npWorkout.trainingLoad!!.primaryLoad, 1e-6)
    }
}
