/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.tracker.autopause

import android.content.ContentValues
import android.content.Context
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.NonCausalAutoPauseSampleStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.LiveWorkoutSession
import com.atrainingtracker.trainingtracker.tracker.TrackerSessionContext
import com.atrainingtracker.trainingtracker.tracker.WorkoutPauseRecorder
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pure unit tests for [NonCausalAutoPauseController] covering fail-closed `N == 1`, lap-boundary
 * capping, bounded `<= 120` resume buffer eviction, `buffered.size` timestamp stamping, 1-tick
 * resume grace, `onManualResume()` vs `reset()` anchor preservation, and back-to-back handoff
 * (`REQ-TRK-111.1`–`.4`, `TST-TRK-111.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NonCausalAutoPauseControllerTest {

    private fun snap(wallMs: Long, lat: Double = 48.13, lon: Double = 11.57, dist: Double = 500.0) =
        WorkoutPauseRecorder.TickSnapshot(
            latitude = lat,
            longitude = lon,
            distanceM = dist,
            isAutoPaused = false,
            isManualPauseLocked = false,
            timestampMs = wallMs,
            isTracking = true
        )

    private fun pendingSample(wallMs: Long, lapNr: Int = 1, distM: Double = 500.0, speedMps: Double = 2.0) =
        NonCausalAutoPauseController.PendingResumeSample(
            wallMs = wallMs,
            lapNr = lapNr,
            samplingValues = ContentValues().apply {
                put(SensorType.TIME_TOTAL.name, (wallMs / 1000L).toInt())
                put(SensorType.DISTANCE_m.name, distM)
                put(SensorType.SPEED_mps.name, speedMps)
                put(SensorType.LAP_NR.name, lapNr)
            },
            summaryValues = ContentValues().apply {
                put(WorkoutSummaries.TIME_TOTAL_s, (wallMs / 1000L).toInt())
                put(WorkoutSummaries.TIME_ACTIVE_s, 0)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, distM)
            },
            name2Type = emptyMap(),
            currentPos = LatLng(48.13 + distM * 1e-6, 11.57),
            altitudeM = 520.0,
            distanceTotalM = distM,
            trackedSensorValues = mapOf(SensorType.SPEED_mps to speedMps, SensorType.DISTANCE_m to distM),
            observedSensorTypes = setOf(SensorType.SPEED_mps, SensorType.DISTANCE_m)
        )

    @Test
    @Tst("TST-TRK-111.3")
    fun testNonCausalPauseTrimResumeBackfillAbortsBroadcastRacesAndManualSafety_tstTrk111_3() {
        val controller = NonCausalAutoPauseController()

        // 1. N == 1 direct TRACKING -> AUTO_PAUSED fails closed (confirmEpisodeGen == 0L -> null afterSampleId)
        controller.onActiveTrackingTick(100_000L, lapNr = 1, activeTimeSec = 100, lapTimeSec = 100, pauseSnapshot = snap(100_000L))
        val directPlan = controller.onAutoPauseConfirmed(
            previousState = AutoPauseState.TRACKING,
            confirmedTicks = 1,
            wallMs = 101_000L,
            lapNr = 1,
            currentActiveTimeSec = 101,
            pauseSnapshot = snap(101_000L)
        )
        assertEquals(0L, directPlan.confirmEpisodeGen)
        assertEquals(1, directPlan.effectiveRewindSec)
        assertEquals(100_000L, directPlan.anchorPauseSnapshot.timestampMs)
        assertNull("N == 1 must fail closed and skip SQLite DELETE", controller.consumeTrimAfterSampleId(directPlan.confirmEpisodeGen))

        // 2. Capture failure (null startSampleId) or zero-inserted rows also fail closed
        controller.onActiveTrackingTick(200_000L, lapNr = 1, activeTimeSec = 200, lapTimeSec = 200, pauseSnapshot = snap(200_000L))
        val p1 = controller.onPauseDebouncePendingTick(
            AutoPauseState.TRACKING, 201_000L, lapNr = 1, activeTimeSec = 201, lapTimeSec = 201, pauseSnapshot = snap(201_000L)
        )
        assertTrue(p1.captureSampleIdForEpisodeGen > 0L)
        controller.recordDebounceStartSampleId(p1.captureSampleIdForEpisodeGen, null)
        controller.markDebounceRowInserted(p1.captureSampleIdForEpisodeGen)
        val failCapturePlan = controller.onAutoPauseConfirmed(
            AutoPauseState.PAUSE_DEBOUNCE_PENDING, confirmedTicks = 2, wallMs = 202_000L, lapNr = 1,
            currentActiveTimeSec = 202, pauseSnapshot = snap(202_000L)
        )
        assertNull("Null capture must fail closed", controller.consumeTrimAfterSampleId(failCapturePlan.confirmEpisodeGen))

        // 3. Empty-table legitimate capture (0L) with inserted rows DOES allow DELETE WHERE _id > 0
        controller.reset()
        val startZeroPlan = controller.onPauseDebouncePendingTick(
            AutoPauseState.TRACKING, 1_000L, lapNr = 1, activeTimeSec = 1, lapTimeSec = 1, pauseSnapshot = snap(1_000L, dist = 0.0)
        )
        controller.recordDebounceStartSampleId(startZeroPlan.captureSampleIdForEpisodeGen, 0L)
        controller.markDebounceRowInserted(startZeroPlan.captureSampleIdForEpisodeGen)
        val zeroConfirm = controller.onAutoPauseConfirmed(
            AutoPauseState.PAUSE_DEBOUNCE_PENDING, confirmedTicks = 2, wallMs = 2_000L, lapNr = 1,
            currentActiveTimeSec = 2, pauseSnapshot = snap(2_000L, dist = 0.0)
        )
        assertEquals(0L, controller.consumeTrimAfterSampleId(zeroConfirm.confirmEpisodeGen))

        // 4. Mid-debounce manual lap caps retroactive rewind at persisted lap boundary and invalidates pre-lap sampleId
        controller.reset()
        controller.onActiveTrackingTick(100_000L, lapNr = 1, activeTimeSec = 100, lapTimeSec = 100, pauseSnapshot = snap(100_000L))
        val preLapTick = controller.onPauseDebouncePendingTick(
            AutoPauseState.TRACKING, 101_000L, lapNr = 1, activeTimeSec = 101, lapTimeSec = 101, pauseSnapshot = snap(101_000L)
        )
        controller.recordDebounceStartSampleId(preLapTick.captureSampleIdForEpisodeGen, 100L)
        controller.markDebounceRowInserted(preLapTick.captureSampleIdForEpisodeGen)
        // Manual lap fires at activeTime=115 s (Lap 1 persisted with 115 s; now Lap 2)
        controller.onLapBoundaryCrossed(newLapNr = 2, boundaryActiveTimeS = 115, boundaryWallMs = 115_000L, boundarySnapshot = snap(115_000L))
        assertEquals(115, controller.currentMinAllowedActiveTimeSec())
        // Old pre-lap episode gen is invalidated
        assertNull(controller.consumeTrimAfterSampleId(preLapTick.captureSampleIdForEpisodeGen))
        val postLapTick = controller.onPauseDebouncePendingTick(
            AutoPauseState.PAUSE_DEBOUNCE_PENDING, 116_000L, lapNr = 2, activeTimeSec = 116, lapTimeSec = 1, pauseSnapshot = snap(116_000L)
        )
        assertTrue("Post-lap tick must request fresh sampleId capture", postLapTick.captureSampleIdForEpisodeGen > preLapTick.captureSampleIdForEpisodeGen)
        controller.recordDebounceStartSampleId(postLapTick.captureSampleIdForEpisodeGen, 115L)
        controller.markDebounceRowInserted(postLapTick.captureSampleIdForEpisodeGen)
        val lapCappedConfirm = controller.onAutoPauseConfirmed(
            AutoPauseState.PAUSE_DEBOUNCE_PENDING, confirmedTicks = 30, wallMs = 130_000L, lapNr = 2,
            currentActiveTimeSec = 130, pauseSnapshot = snap(130_000L)
        )
        // Rewind capped at 130 - 115 = 15 s (never below Lap 1 end 115 s!)
        assertEquals(15, lapCappedConfirm.effectiveRewindSec)
        assertEquals(115_000L, lapCappedConfirm.anchorPauseSnapshot.timestampMs)
        assertEquals(115L, controller.consumeTrimAfterSampleId(lapCappedConfirm.confirmEpisodeGen))

        // 5. Bounded <= 120 resume buffer eviction + buffered.size timestamp stamping + synchronous LiveWorkoutSession replay
        controller.onAutoPausedTick(300_000L)
        for (i in 1..149) {
            val prev = if (i == 1) AutoPauseState.AUTO_PAUSED else AutoPauseState.RESUME_DEBOUNCE_PENDING
            controller.onResumeDebouncePendingTick(prev, pendingSample(300_000L + i * 1000L, lapNr = 2, distM = 500.0 + i * 2.0))
        }
        assertEquals(NonCausalAutoPauseController.MAX_PENDING_RESUME_SAMPLES, controller.pendingResumeCount())
        val resumePlan = controller.onAutoResumeConfirmed(
            previousState = AutoPauseState.RESUME_DEBOUNCE_PENDING,
            confirmedResumeTicks = 150,
            confirmingSample = pendingSample(450_000L, lapNr = 2, distM = 800.0),
            confirmingPauseSnapshot = snap(450_000L, dist = 800.0)
        )
        assertEquals(120, resumePlan.bufferedSamples.size)
        assertEquals(150, resumePlan.advanceSec)
        assertEquals(300_000L, resumePlan.resumeDebounceStartWallMs)
        assertTrue("Confirming auto-resume must preserve lastTrackingAnchor for back-to-back pause", controller.hasLastTrackingAnchor())

        val liveSession = LiveWorkoutSession(1L, setOf(SensorType.SPEED_mps, SensorType.DISTANCE_m))
        val batch = NonCausalAutoPauseController.replayBufferedSamplesSynchronously(
            activeLiveSession = liveSession,
            isRehydrating = false,
            buffered = resumePlan.bufferedSamples,
            postActiveSec = 265,
            postLapSec = 150,
            fallbackDistanceTotalM = 800.0
        )
        assertEquals(120, batch.rows.size)
        // First surviving row stamped at postActive - 120 + 1 = 146; last row at exact postActive = 265
        assertEquals(146, batch.rows.first().samplingValues.getAsInteger(SensorType.TIME_ACTIVE.name))
        assertEquals(265, batch.rows.last().samplingValues.getAsInteger(SensorType.TIME_ACTIVE.name))
        assertEquals(31, batch.rows.first().samplingValues.getAsInteger(SensorType.TIME_LAP.name))
        assertEquals(150, batch.rows.last().samplingValues.getAsInteger(SensorType.TIME_LAP.name))
        assertEquals(265, batch.lastSummaryValues.getAsInteger(WorkoutSummaries.TIME_ACTIVE_s))
        assertEquals(800.0 / 265.0, batch.lastSummaryValues.getAsDouble(WorkoutSummaries.SPEED_AVERAGE_mps)!!, 1e-6)
        assertNotNull(liveSession.getSensorStatsSnapshot(SensorType.SPEED_mps))

        // 6. 1-tick resume broadcast grace suppresses phantom pause open once, then clears
        assertTrue(controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, manualPauseLocked = false, isPausedAtTick = true))
        assertFalse(controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, manualPauseLocked = false, isPausedAtTick = true))

        // 7. Immediate back-to-back resume -> pause handoff anchors at tick 450_000 ms
        val nextPausePlan = controller.onAutoPauseConfirmed(
            previousState = AutoPauseState.TRACKING,
            confirmedTicks = 1,
            wallMs = 451_000L,
            lapNr = 2,
            currentActiveTimeSec = 266,
            pauseSnapshot = snap(451_000L, dist = 800.0)
        )
        assertEquals(450_000L, nextPausePlan.anchorPauseSnapshot.timestampMs)

        // 8. Mid-resume-debounce manual lap discards pre-lap resume buffer cleanly
        controller.onAutoPausedTick(500_000L)
        controller.onResumeDebouncePendingTick(AutoPauseState.AUTO_PAUSED, pendingSample(501_000L, lapNr = 2))
        controller.onResumeDebouncePendingTick(AutoPauseState.RESUME_DEBOUNCE_PENDING, pendingSample(502_000L, lapNr = 2))
        assertEquals(2, controller.pendingResumeCount())
        controller.onLapBoundaryCrossed(newLapNr = 3, boundaryActiveTimeS = 265, boundaryWallMs = 502_500L)
        assertEquals(0, controller.pendingResumeCount())
        val postLapResume = controller.onAutoResumeConfirmed(
            previousState = AutoPauseState.RESUME_DEBOUNCE_PENDING,
            confirmedResumeTicks = 5,
            confirmingSample = pendingSample(503_000L, lapNr = 3, distM = 805.0),
            confirmingPauseSnapshot = snap(503_000L, dist = 805.0)
        )
        assertEquals(1, postLapResume.bufferedSamples.size)
        assertEquals(1, postLapResume.advanceSec)
        assertEquals(502_500L, postLapResume.resumeDebounceStartWallMs)

        // 9. Explicit onManualResume() clears pending debounce state WITHOUT clobbering healthy lastTrackingAnchor
        assertTrue(controller.hasLastTrackingAnchor())
        controller.onResumeDebouncePendingTick(AutoPauseState.AUTO_PAUSED, pendingSample(601_000L, lapNr = 3))
        assertEquals(1, controller.pendingResumeCount())
        controller.onManualResume()
        assertEquals(0, controller.pendingResumeCount())
        assertTrue("onManualResume must preserve healthy lastTrackingAnchor", controller.hasLastTrackingAnchor())

        // 10. reset() clears everything (manual pause / stop)
        controller.reset()
        assertFalse(controller.hasLastTrackingAnchor())
        assertEquals(0, controller.pendingResumeCount())
    }

    @Test
    @Tst("TST-TRK-111.3")
    fun testResumeGraceWindowClearedOnActiveTrackingPauseDebounceAndPauseTicks_tstTrk111_3() {
        val controller = NonCausalAutoPauseController()

        // 1. Happy-path resume -> active tracking tick clears armed grace so later pause tick is NOT suppressed
        controller.onAutoResumeConfirmed(
            previousState = AutoPauseState.AUTO_PAUSED,
            confirmedResumeTicks = 1,
            confirmingSample = pendingSample(101_000L, lapNr = 1, distM = 200.0),
            confirmingPauseSnapshot = snap(101_000L, dist = 200.0)
        )
        controller.onActiveTrackingTick(
            wallMs = 102_000L,
            lapNr = 1,
            activeTimeSec = 102,
            lapTimeSec = 102,
            pauseSnapshot = snap(102_000L, dist = 202.0)
        )
        assertFalse(
            "Active tracking tick must clear resumeGraceRemainingTicks",
            controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, false, isPausedAtTick = true)
        )

        // 2. Resume -> immediate PAUSE_DEBOUNCE_PENDING clears armed grace
        controller.onAutoResumeConfirmed(
            previousState = AutoPauseState.AUTO_PAUSED,
            confirmedResumeTicks = 1,
            confirmingSample = pendingSample(201_000L, lapNr = 1, distM = 300.0),
            confirmingPauseSnapshot = snap(201_000L, dist = 300.0)
        )
        controller.onPauseDebouncePendingTick(
            previousState = AutoPauseState.TRACKING,
            wallMs = 202_000L,
            lapNr = 1,
            activeTimeSec = 202,
            lapTimeSec = 202,
            pauseSnapshot = snap(202_000L, dist = 300.0)
        )
        assertFalse(
            "Pause debounce pending tick must clear resumeGraceRemainingTicks",
            controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, false, isPausedAtTick = true)
        )

        // 3. Resume -> immediate direct N == 1 auto-pause confirmation clears armed grace
        controller.onAutoResumeConfirmed(
            previousState = AutoPauseState.AUTO_PAUSED,
            confirmedResumeTicks = 1,
            confirmingSample = pendingSample(301_000L, lapNr = 1, distM = 400.0),
            confirmingPauseSnapshot = snap(301_000L, dist = 400.0)
        )
        controller.onAutoPauseConfirmed(
            previousState = AutoPauseState.TRACKING,
            confirmedTicks = 1,
            wallMs = 302_000L,
            lapNr = 1,
            currentActiveTimeSec = 302,
            pauseSnapshot = snap(302_000L, dist = 400.0)
        )
        assertFalse(
            "Auto-pause confirmation must clear resumeGraceRemainingTicks",
            controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, false, isPausedAtTick = true)
        )

        // 4. Non-backfill resume -> steady AUTO_PAUSED tick clears armed grace
        controller.onNonBackfillResume()
        controller.onAutoPausedTick(400_000L)
        assertFalse(
            "Steady AUTO_PAUSED tick must clear resumeGraceRemainingTicks",
            controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, false, isPausedAtTick = true)
        )

        // 5. Non-backfill resume -> RESUME_DEBOUNCE_PENDING tick clears armed grace
        controller.onNonBackfillResume()
        controller.onResumeDebouncePendingTick(
            AutoPauseState.AUTO_PAUSED,
            pendingSample(401_000L, lapNr = 1, distM = 402.0)
        )
        assertFalse(
            "RESUME_DEBOUNCE_PENDING tick must clear resumeGraceRemainingTicks",
            controller.consumeResumeBroadcastGrace(AutoPauseState.TRACKING, false, isPausedAtTick = true)
        )
    }

    @Test
    @Tst("TST-TRK-111.3")
    fun testResumeConfirmationUnderPauseBroadcastLag_adjNullFallbackCompensatesActiveAndLap_tstTrk111_3() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        TrainingApplication.setManualPauseLock(false, ctx)
        TrainingApplication.setAutoPaused(false, ctx)

        val controller = NonCausalAutoPauseController()
        val manager = AutoPauseManager(audioNotifier = object : AutoPauseAudioNotifier {
            override fun playTone(soundCue: SoundCue) {}
        })
        val coordinator = AutoPauseBroadcastCoordinator()
        val pauseRecorder = mockk<WorkoutPauseRecorder>(relaxed = true)
        val sampleStore = mockk<NonCausalAutoPauseSampleStore>(relaxed = true)
        val capturedBatches = mutableListOf<List<NonCausalAutoPauseSampleStore.BackfillRow>>()
        every {
            sampleStore.insertBackfilledSamplesAndSyncSummary(any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedBatches.add(thirdArg())
            thirdArg<List<NonCausalAutoPauseSampleStore.BackfillRow>>().size
        }
        val sessionCtx = TrackerSessionContext.create(1).apply {
            baseFileName = "2026-12-24_050000"
            createdWorkoutId = 42L
        }
        var timeTotal = 100
        var timeActive = 100
        var trackedDistanceM = 500.0
        var config = AutoPauseConfig(
            otherEnabled = true,
            otherSpeedThreshold = 2,
            otherDebounceSec = 1,
            otherResumeDebounceSec = 1,
            isMetric = true
        )
        val host = object : NonCausalAutoPauseController.TickHost {
            override fun getSafeContext(): Context = ctx
            override fun getSessionContext(): TrackerSessionContext = sessionCtx
            override fun getBaseFileName(): String = "2026-12-24_050000"
            override fun getWorkoutId(): Long = 42L
            override fun isStopping(): Boolean = false
            override fun isRehydrating(): Boolean = false
            override fun getTimeTotalSeconds(): Int = timeTotal
            override fun setTimeTotalSeconds(totalSec: Int) { timeTotal = totalSec }
            override fun getTimeActiveSeconds(): Int = timeActive
            override fun setTimeActiveSeconds(activeSec: Int) { timeActive = activeSec }
            override fun getDistanceTotalM(): Double = trackedDistanceM
            override fun setDistanceTotalM(distanceM: Double) { trackedDistanceM = distanceM }
            override fun getLiveSession(): LiveWorkoutSession? = null
            override fun getSensorsToTrack(): Collection<SensorType> = listOf(SensorType.SPEED_mps)
            override fun getAutoPauseConfig(): AutoPauseConfig = config
            override fun getAutoPauseManager(): AutoPauseManager = manager
            override fun getAutoPauseCoordinator(): AutoPauseBroadcastCoordinator = coordinator
            override fun getPauseRecorder(): WorkoutPauseRecorder = pauseRecorder
            override fun getSampleStore(): NonCausalAutoPauseSampleStore = sampleStore
            override fun enqueueAfterInit(task: Runnable, onFailure: (Throwable) -> Unit) = task.run()
            override fun updateWorkoutTotalTime(workoutId: Long, timeTotal: Int) {}
            override fun onPauseStateTick(workoutId: Long, isPaused: Boolean) {}
            override fun sendAutoPauseBroadcast() {}
            override fun sendAutoResumeBroadcast() {}
            override fun onSampleInsertFailure(
                message: String,
                ex: Exception?,
                session: TrackerSessionContext,
                workoutId: Long
            ) {}
        }

        fun makeBanal(speedMps: Double, wallMs: Long): BANALServiceComm {
            val comm = mockk<BANALServiceComm>(relaxed = true)
            val speedData = SensorData<Number>(SensorType.SPEED_mps, speedMps, null, "gps", wallMs)
            val distData = SensorData<Number>(SensorType.DISTANCE_m, trackedDistanceM, null, "gps")
            every { comm.bSportType } returns BSportType.UNKNOWN
            every { comm.getBestSensorData(SensorType.SPEED_mps) } returns speedData
            every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns distData
            every { comm.allSensorData } returns listOf(speedData, distData)
            every { comm.adjustClockActiveAndLapTimeSeconds(any()) } returns null
            return comm
        }

        // Case A: M == 1 auto-resume confirmation with !isPausedAtTick (activeAtTick == true) and adj == null fallback
        manager.setState(AutoPauseState.AUTO_PAUSED)
        coordinator.onPauseBroadcastQueued()
        controller.onAutoPausedTick(130_000L)
        val m1Banal = makeBanal(speedMps = 2.5, wallMs = 131_000L)
        val m1Clock = ClockTickSnapshot(131L, 131, 101, 41, 2, true, "01:02:11", "2026-12-24 01:02:11", 131_000L, 131L)
        val m1Outcome = controller.handleTickBeforeActiveSample(m1Banal, m1Clock, host)
        assertTrue(m1Outcome.handled)
        verify(exactly = 1) { m1Banal.adjustClockActiveAndLapTimeSeconds(0) }
        assertEquals("M == 1 with !isPausedAtTick must NOT double-count active time", 101, timeActive)
        assertEquals(1, capturedBatches.last().size)
        assertEquals(101, capturedBatches.last()[0].samplingValues.getAsInteger(SensorType.TIME_ACTIVE.name))
        assertEquals(41, capturedBatches.last()[0].samplingValues.getAsInteger(SensorType.TIME_LAP.name))

        // Case B: M == 5 auto-resume confirmation with !isPausedAtTick (activeAtTick == true) and adj == null fallback
        config = config.copy(otherResumeDebounceSec = 5)
        manager.setState(AutoPauseState.AUTO_PAUSED)
        coordinator.onPauseBroadcastQueued()
        controller.onAutoPausedTick(200_000L)
        for (i in 1..4) {
            val w = 200_000L + i * 1_000L
            val b = makeBanal(speedMps = 2.5, wallMs = w)
            val c = ClockTickSnapshot(200L + i, 200 + i, 101, 41, 2, true, "01:03:20", "2026-12-24 01:03:20", w, w)
            assertTrue(controller.handleTickBeforeActiveSample(b, c, host).handled)
        }
        val m5Banal = makeBanal(speedMps = 2.5, wallMs = 205_000L)
        val m5Clock = ClockTickSnapshot(205L, 205, 101, 41, 2, true, "01:03:25", "2026-12-24 01:03:25", 205_000L, 205L)
        assertTrue(controller.handleTickBeforeActiveSample(m5Banal, m5Clock, host).handled)
        verify(exactly = 1) { m5Banal.adjustClockActiveAndLapTimeSeconds(4) }
        assertEquals("M == 5 with !isPausedAtTick must advance by M - 1 = 4", 105, timeActive)
        val m5Rows = capturedBatches.last()
        assertEquals(5, m5Rows.size)
        assertEquals(listOf(101, 102, 103, 104, 105), m5Rows.map { it.samplingValues.getAsInteger(SensorType.TIME_ACTIVE.name) })
        assertEquals(listOf(41, 42, 43, 44, 45), m5Rows.map { it.samplingValues.getAsInteger(SensorType.TIME_LAP.name) })
    }
}
