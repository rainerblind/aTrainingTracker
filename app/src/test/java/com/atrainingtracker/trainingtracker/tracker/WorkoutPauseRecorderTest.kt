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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Robolectric tests for [WorkoutPauseRecorder] covering live AUTO/MANUAL persistence,
 * `AUTO -> MANUAL` escalation, stop-while-paused closure, `RESUME_SERVICE_RECREATION`
 * re-attachment/closure, `mDbExecutor` off-main-thread dispatch, `workoutId`-guarded stop reset,
 * and O(1) zero-SQLite steady-state ticks (`TST-WKO-042.2`, `ATT-9895`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutPauseRecorderTest {

    private lateinit var context: Context
    private lateinit var store: WorkoutPauseStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        store = WorkoutPauseStore { WorkoutSummariesDatabaseManager.getInstance(context) }
    }

    @After
    fun tearDown() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    private fun snap(
        tsMs: Long,
        lat: Double? = 48.7758,
        lng: Double? = 9.1829,
        distM: Double? = 1500.0,
        isAuto: Boolean = false,
        isManual: Boolean = false,
        isTracking: Boolean = true
    ) = WorkoutPauseRecorder.TickSnapshot(
        latitude = lat,
        longitude = lng,
        distanceM = distM,
        isAutoPaused = isAuto,
        isManualPauseLocked = isManual,
        timestampMs = tsMs,
        isTracking = isTracking
    )

    @Test
    fun testAutoAndManualPauseLifecycle_andZeroDbWritesOnSteadyState_TST_WKO_042_2() {
        val storeFactoryCalls = AtomicInteger(0)
        val recorder = WorkoutPauseRecorder(storeFactory = {
            storeFactoryCalls.incrementAndGet()
            store
        })

        // Steady-state active ticks -> zero store lookups / SQLite writes
        recorder.onTick(context, 1L, isPaused = false, snap(1_000L))
        recorder.onTick(context, 1L, isPaused = false, snap(2_000L))
        assertEquals(0, storeFactoryCalls.get())

        // AUTO pause opens at t=10s, stays paused at t=11..15s (zero extra writes), resumes at t=35s
        recorder.onTick(context, 1L, isPaused = true, snap(10_000L, isAuto = true, distM = 500.0))
        val afterOpenCalls = storeFactoryCalls.get()
        recorder.onTick(context, 1L, isPaused = true, snap(11_000L, isAuto = true, distM = 500.0))
        recorder.onTick(context, 1L, isPaused = true, snap(12_000L, isAuto = true, distM = 500.0))
        assertEquals(afterOpenCalls, storeFactoryCalls.get())

        recorder.onTick(context, 1L, isPaused = false, snap(35_000L, distM = 505.0))

        // MANUAL pause without GPS -> persists with null lat/lng and closes on stop
        recorder.onTick(
            context,
            1L,
            isPaused = true,
            snap(60_000L, lat = null, lng = null, distM = 900.0, isManual = true)
        )
        recorder.onWorkoutStopped(context, 1L, 120_000L)

        val rows = store.getClosedPausesForWorkout(1L)
        assertEquals(2, rows.size)
        assertEquals(WorkoutPauseType.AUTO, rows[0].pauseType)
        assertEquals(25L, rows[0].durationSec)
        assertEquals(500.0, rows[0].distanceM!!, 1e-6)
        assertEquals(WorkoutPauseType.MANUAL, rows[1].pauseType)
        assertEquals(60L, rows[1].durationSec)
        assertNull(rows[1].latitude)
        assertNull(rows[1].longitude)
    }

    @Test
    fun testAutoToManualEscalation_upgradesUnderOneSecondAndSplitsAtOrAboveOneSecond_TST_WKO_042_2() {
        val recorder = WorkoutPauseRecorder(storeFactory = { store })

        // Case A: < 1s -> upgrades AUTO row in-place to MANUAL (no 0s AUTO stub)
        recorder.onTick(context, 2L, isPaused = true, snap(10_000L, isAuto = true))
        recorder.onTick(context, 2L, isPaused = true, snap(10_500L, isManual = true))
        recorder.onTick(context, 2L, isPaused = false, snap(25_000L))

        val rowsA = store.getClosedPausesForWorkout(2L)
        assertEquals(1, rowsA.size)
        assertEquals(WorkoutPauseType.MANUAL, rowsA[0].pauseType)
        assertEquals(15L, rowsA[0].durationSec)

        // Case B: >= 1s -> closes AUTO at 15s and opens MANUAL at 15s..40s
        recorder.onTick(context, 3L, isPaused = true, snap(10_000L, isAuto = true))
        recorder.onTick(context, 3L, isPaused = true, snap(25_000L, isManual = true))
        recorder.onTick(context, 3L, isPaused = false, snap(50_000L))

        val rowsB = store.getClosedPausesForWorkout(3L)
        assertEquals(2, rowsB.size)
        assertEquals(WorkoutPauseType.AUTO, rowsB[0].pauseType)
        assertEquals(15L, rowsB[0].durationSec)
        assertEquals(WorkoutPauseType.MANUAL, rowsB[1].pauseType)
        assertEquals(25L, rowsB[1].durationSec)
    }

    @Test
    fun testProcessKillRecovery_reattachesOpenRowOrClosesOnTier3Tracking_TST_WKO_042_2() {
        // Pre-kill instance opens AUTO pause and dies without calling onWorkoutStopped
        val preKillRecorder = WorkoutPauseRecorder(storeFactory = { store })
        preKillRecorder.onTick(context, 10L, isPaused = true, snap(100_000L, isAuto = true, distM = 2000.0))

        // Recreated service recovers still AUTO_PAUSED -> re-attaches without duplicate row
        val postKillRecorder = WorkoutPauseRecorder(storeFactory = { store })
        postKillRecorder.onSessionInitializedSync(
            context,
            10L,
            isPaused = true,
            snap(130_000L, isAuto = true, distM = 2000.0)
        )
        postKillRecorder.onTick(context, 10L, isPaused = false, snap(160_000L, distM = 2010.0))

        val recoveredRows = store.getClosedPausesForWorkout(10L)
        assertEquals(1, recoveredRows.size)
        assertEquals(100_000L, recoveredRows[0].startTimeMs)
        assertEquals(60L, recoveredRows[0].durationSec)

        // Tier-3 recovery: pre-kill open row closed cleanly when recovered directly into TRACKING
        val openRowId = store.insertOpenPause(11L, WorkoutPauseType.MANUAL, 200_000L, 48.77, 9.18, 300.0)
        assertTrue(openRowId > 0L)
        postKillRecorder.onSessionInitializedSync(context, 11L, isPaused = false, snap(245_000L))
        val tier3Rows = store.getClosedPausesForWorkout(11L)
        assertEquals(1, tier3Rows.size)
        assertEquals(45L, tier3Rows[0].durationSec)
    }

    @Test
    fun testRapidSessionRestart_onWorkoutStoppedGuardedByWorkoutIdAndDispatchesOffMain_TST_WKO_042_2() {
        val dbExec = Executors.newSingleThreadExecutor()
        try {
            val recorder = WorkoutPauseRecorder(storeFactory = { store }, clockMs = { 50_000L })
            // Session 20 starts & pauses
            recorder.onTick(context, 20L, isPaused = true, snap(10_000L, isAuto = true))
            // Session 21 starts rapidly & pauses before stale stop callback for 20 completes
            recorder.onSessionInitializedAsync(dbExec, context, 21L, null, 0.0)
            dbExec.submit {}.get(5, TimeUnit.SECONDS)
            recorder.onTick(context, 21L, isPaused = true, snap(55_000L, isManual = true))

            // Stale stop for workout 20 closes 20 in SQLite but MUST NOT clobber 21's in-memory pause!
            recorder.onWorkoutStopped(context, 20L, 40_000L)
            recorder.onTick(context, 21L, isPaused = false, snap(85_000L))

            val rows20 = store.getClosedPausesForWorkout(20L)
            val rows21 = store.getClosedPausesForWorkout(21L)
            assertEquals(1, rows20.size)
            assertEquals(30L, rows20[0].durationSec)
            assertEquals(1, rows21.size)
            assertEquals(30L, rows21[0].durationSec)
        } finally {
            dbExec.shutdownNow()
        }
    }

    @Test
    fun testStopTeardownRace_ignoresNonTrackingAndUnlockedPauseTicks_TST_WKO_042_2() {
        val recorder = WorkoutPauseRecorder(storeFactory = { store })

        // Case 1: Active workout stopped — stopTracking() clears pause flags & sets isTracking=false
        // before handleActionStop() cancels the 1-Hz timer; must NOT insert a phantom 1s MANUAL pause.
        recorder.onTick(context, 30L, isPaused = false, snap(10_000L))
        recorder.onTick(context, 30L, isPaused = true, snap(11_000L, isTracking = false))
        recorder.onTick(context, 30L, isPaused = true, snap(11_500L, isTracking = true))
        recorder.onWorkoutStopped(context, 30L, 12_000L)
        assertTrue("Active workout stop must not create phantom pause", store.getClosedPausesForWorkout(30L).isEmpty())

        // Case 2: Auto-paused workout stopped — teardown tick must NOT split AUTO into phantom MANUAL.
        recorder.onTick(context, 31L, isPaused = true, snap(10_000L, isAuto = true, isTracking = true))
        recorder.onTick(context, 31L, isPaused = true, snap(25_000L, isTracking = false))
        recorder.onWorkoutStopped(context, 31L, 26_000L)
        val rows31 = store.getClosedPausesForWorkout(31L)
        assertEquals(1, rows31.size)
        assertEquals(WorkoutPauseType.AUTO, rows31[0].pauseType)
        assertEquals(16L, rows31[0].durationSec)
    }

    @Test
    @Tst("TST-FIL-095.1")
    fun testCaptureTick_prefersAuthoritativeBestDistanceOverLaggedFallback_tstFil095_1() {
        val comm = mockk<BANALServiceComm>(relaxed = true)
        every { comm.getBestSensorData(SensorType.LATITUDE) } returns null
        every { comm.getBestSensorData(SensorType.LONGITUDE) } returns null
        val freshDist = SensorData<Double>(SensorType.DISTANCE_m, 1_512.4, null, "test")
        every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns freshDist
        val snapFresh = WorkoutPauseRecorder.captureTick(comm, distanceTotalM = 1_500.0, nowMs = 10_000L)
        assertEquals(
            "captureTick() must prefer fresher canonical DISTANCE_m over 1-tick lagged fallback",
            1_512.4,
            snapFresh.distanceM!!,
            1e-9
        )

        // Resume regression guard: lower sensor accumulator must not regress below distanceTotalM
        val lowerDist = SensorData<Double>(SensorType.DISTANCE_m, 12.0, null, "test")
        every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns lowerDist
        val snapResume = WorkoutPauseRecorder.captureTick(comm, distanceTotalM = 1_512.4, nowMs = 11_000L)
        assertEquals(
            "captureTick() must take maxOf to avoid regressing on lower post-resume sensor total",
            1_512.4,
            snapResume.distanceM!!,
            1e-9
        )

        // Null / NaN sensor fallback
        every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns null
        val snapNull = WorkoutPauseRecorder.captureTick(comm, distanceTotalM = 842.5, nowMs = 12_000L)
        assertEquals(842.5, snapNull.distanceM!!, 1e-9)

        val nanDist = SensorData<Double>(SensorType.DISTANCE_m, Double.NaN, null, "test")
        every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns nanDist
        val snapNan = WorkoutPauseRecorder.captureTick(comm, distanceTotalM = Double.NaN, nowMs = 13_000L)
        assertNull(snapNan.distanceM)
    }
}
