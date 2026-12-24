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
import android.provider.BaseColumns
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.NonCausalAutoPauseSampleStore
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.LiveWorkoutSession
import com.atrainingtracker.trainingtracker.tracker.TrackerSessionContext
import com.atrainingtracker.trainingtracker.tracker.WorkoutPauseRecorder
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end Robolectric SQLite integration test verifying AC1–AC5 of `REQ-TRK-111` / `TST-TRK-111.4`
 * (`ATT-10895`) against real `WorkoutSamples.db`, `WorkoutSummaries.db`, `workout_pauses`,
 * `ClockDevice`, `AutoPauseManager`, `NonCausalAutoPauseController`, `NonCausalAutoPauseSampleStore`,
 * `WorkoutPauseRecorder`, `LiveWorkoutSession`, and `LiveWorkoutCardStateStore`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NonCausalAutoPauseIntegrationTest {

    private lateinit var context: Context
    private lateinit var samplesManager: WorkoutSamplesDatabaseManager
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var workoutRepository: WorkoutRepository
    private lateinit var pauseStore: WorkoutPauseStore
    private lateinit var cardStore: LiveWorkoutCardStateStore
    private lateinit var sampleStore: NonCausalAutoPauseSampleStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        workoutRepository = WorkoutRepository.getInstance(context)
        pauseStore = WorkoutPauseStore { summariesManager }
        cardStore = LiveWorkoutCardStateStore()
        sampleStore = NonCausalAutoPauseSampleStore(
            samplesManagerProvider = { samplesManager },
            summariesManagerProvider = { summariesManager },
            cardStateStore = cardStore
        )
        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setAutoPaused(false, context)
    }

    @After
    fun tearDown() {
        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setAutoPaused(false, context)
        cardStore.clear()
    }

    private fun createWorkout(baseFileName: String): Long {
        samplesManager.createNewTable(baseFileName, listOf(
            SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.TIME_LAP,
            SensorType.LAP_NR, SensorType.DISTANCE_m, SensorType.SPEED_mps,
            SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.ALTITUDE
        ))
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_TOTAL_s, 0)
            put(WorkoutSummaries.TIME_ACTIVE_s, 0)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 0.0)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 0.0)
            put(WorkoutSummaries.LAPS, 1)
        }
        val wid = summariesManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
        cardStore.onSessionStarted(wid, isPaused = false)
        return wid
    }

    private fun countSampleRows(baseFileName: String): Int {
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.database.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun querySampleTimes(baseFileName: String): List<Triple<Int, Int, Int>> {
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val out = mutableListOf<Triple<Int, Int, Int>>()
        samplesManager.database.rawQuery(
            "SELECT ${SensorType.TIME_TOTAL.name}, ${SensorType.TIME_ACTIVE.name}, ${SensorType.TIME_LAP.name} FROM $table ORDER BY ${BaseColumns._ID} ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(Triple(c.getInt(0), c.getInt(1), c.getInt(2)))
            }
        }
        return out
    }

    private fun querySummary(workoutId: Long): Triple<Int, Int, Double> {
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.TIME_TOTAL_s, WorkoutSummaries.TIME_ACTIVE_s, WorkoutSummaries.SPEED_AVERAGE_mps),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            return Triple(c.getInt(0), c.getInt(1), c.getDouble(2))
        }
    }

    private fun mockBanalForTick(
        clock: ClockDevice,
        speedMps: Double,
        wallMs: Long,
        distanceM: Double,
        lat: Double,
        lon: Double,
        lapNr: Int = 1
    ): BANALServiceComm {
        val comm = mockk<BANALServiceComm>(relaxed = true)
        every { comm.bSportType } returns BSportType.UNKNOWN
        val speedData = SensorData<Number>(SensorType.SPEED_mps, speedMps, null, "gps", wallMs)
        val distData = SensorData<Number>(SensorType.DISTANCE_m, distanceM, null, "gps")
        val latData = SensorData<Number>(SensorType.LATITUDE, lat, null, "gps")
        val lonData = SensorData<Number>(SensorType.LONGITUDE, lon, null, "gps")
        val altData = SensorData<Number>(SensorType.ALTITUDE, 520.0, null, "gps")
        val lapData = SensorData<Number>(SensorType.LAP_NR, lapNr, null, "clock")
        every { comm.getBestSensorData(SensorType.SPEED_mps) } returns speedData
        every { comm.getBestSensorData(SensorType.DISTANCE_m) } returns distData
        every { comm.getBestSensorData(SensorType.LATITUDE) } returns latData
        every { comm.getBestSensorData(SensorType.LONGITUDE) } returns lonData
        every { comm.getBestSensorData(SensorType.ALTITUDE) } returns altData
        every { comm.getBestSensorData(SensorType.LAP_NR) } returns lapData
        every { comm.allSensorData } returns listOf(speedData, distData, latData, lonData, altData, lapData)
        every { comm.adjustClockActiveAndLapTimeSeconds(any()) } answers {
            clock.adjustActiveAndLapTimeSeconds(firstArg())
        }
        return comm
    }

    @Test
    @Tst("TST-TRK-111.4")
    fun testEndToEndRetroactiveTrimAndResumeBackfill_sqliteSummariesPausesAndCrashRecovery_tstTrk111_4() {
        val baseFile = "2026-12-24_010000"
        val workoutId = createWorkout(baseFile)
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        every { sensorManager.getInitialValue(any()) } returns null
        val clock = ClockDevice(context, sensorManager, false)
        clock.getSensor(SensorType.TIME_TOTAL).activateSensor()
        clock.getSensor(SensorType.TIME_ACTIVE).activateSensor()
        clock.getSensor(SensorType.TIME_LAP).activateSensor()
        clock.getSensor(SensorType.LAP_NR).activateSensor()

        val config = AutoPauseConfig(
            otherEnabled = true,
            otherSpeedThreshold = 2, // 2 km/h = 0.556 m/s
            otherDebounceSec = 30,
            otherResumeDebounceSec = 5,
            isMetric = true
        )
        val manager = AutoPauseManager(audioNotifier = object : AutoPauseAudioNotifier {
            override fun playTone(soundCue: SoundCue) {}
        })
        val coordinator = AutoPauseBroadcastCoordinator()
        val controller = NonCausalAutoPauseController()
        val pauseRecorder = WorkoutPauseRecorder(storeFactory = { pauseStore })
        val liveSession = LiveWorkoutSession(workoutId, setOf(SensorType.SPEED_mps, SensorType.DISTANCE_m))
        val sessionCtx = TrackerSessionContext.create(1).apply {
            this.baseFileName = baseFile
            this.createdWorkoutId = workoutId
        }

        var timeTotal = 0
        var timeActive = 0
        var distanceM = 0.0
        var autoPauseBroadcastCount = 0
        var autoResumeBroadcastCount = 0

        val host = object : NonCausalAutoPauseController.TickHost {
            override fun getSafeContext(): Context = context
            override fun getSessionContext(): TrackerSessionContext = sessionCtx
            override fun getBaseFileName(): String = baseFile
            override fun getWorkoutId(): Long = workoutId
            override fun isStopping(): Boolean = false
            override fun isRehydrating(): Boolean = false
            override fun getTimeTotalSeconds(): Int = timeTotal
            override fun setTimeTotalSeconds(totalSec: Int) { timeTotal = totalSec }
            override fun getTimeActiveSeconds(): Int = timeActive
            override fun setTimeActiveSeconds(activeSec: Int) { timeActive = activeSec }
            override fun getDistanceTotalM(): Double = distanceM
            override fun setDistanceTotalM(d: Double) { distanceM = d }
            override fun getLiveSession(): LiveWorkoutSession = liveSession
            override fun getSensorsToTrack(): Collection<SensorType> =
                listOf(SensorType.SPEED_mps, SensorType.DISTANCE_m, SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.ALTITUDE)
            override fun getAutoPauseConfig(): AutoPauseConfig = config
            override fun getAutoPauseManager(): AutoPauseManager = manager
            override fun getAutoPauseCoordinator(): AutoPauseBroadcastCoordinator = coordinator
            override fun getPauseRecorder(): WorkoutPauseRecorder = pauseRecorder
            override fun getSampleStore(): NonCausalAutoPauseSampleStore = sampleStore
            override fun enqueueAfterInit(task: Runnable, onFailure: (Throwable) -> Unit) = task.run()
            override fun updateWorkoutTotalTime(wid: Long, tt: Int) { workoutRepository.updateWorkoutTotalTime(wid, tt) }
            override fun onPauseStateTick(wid: Long, isPaused: Boolean) {}
            override fun sendAutoPauseBroadcast() {
                autoPauseBroadcastCount++
                TrainingApplication.setAutoPaused(true, context)
            }
            override fun sendAutoResumeBroadcast() {
                autoResumeBroadcastCount++
                TrainingApplication.setAutoPaused(false, context)
            }
            override fun onSampleInsertFailure(msg: String, ex: Exception?, session: TrackerSessionContext, wid: Long) {
                throw AssertionError("Sample insert failed: $msg", ex)
            }
        }

        val t0Ms = 1_766_500_000_000L
        val app = context.applicationContext as TrainingApplication
        app.setTracking()

        fun runTick(sec: Int, speedMps: Double, activeClock: Boolean, lapNr: Int = 1) {
            val wallMs = t0Ms + sec * 1_000L
            clock.getSensor(SensorType.TIME_TOTAL).let { (it as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor).increment(1, false) }
            if (activeClock) {
                (clock.getSensor(SensorType.TIME_ACTIVE) as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor).increment(1, false)
                (clock.getSensor(SensorType.TIME_LAP) as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor).increment(1, false)
                distanceM += speedMps
            } else if (speedMps > 0.0) {
                distanceM += speedMps
            }
            val snapTotal = (clock.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
            val snapActive = (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt()
            val snapLap = (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt()
            val clockSnap = ClockTickSnapshot(
                sec.toLong(), snapTotal, snapActive, snapLap, lapNr, activeClock,
                "01:00:00", "2026-12-24 01:00:00", wallMs, sec * 1_000L
            )
            val banal = mockBanalForTick(clock, speedMps, wallMs, distanceM, 48.13 + distanceM * 1e-6, 11.57, lapNr)
            val outcome = controller.handleTickBeforeActiveSample(banal, clockSnap, host)
            if (!outcome.handled) {
                val plan = outcome.debouncePlan
                if (plan != null && plan.captureSampleIdForEpisodeGen > 0L) {
                    controller.recordDebounceStartSampleId(plan.captureSampleIdForEpisodeGen, sampleStore.queryMaxSampleId(baseFile))
                }
                val sv = ContentValues().apply {
                    put(SensorType.TIME_TOTAL.name, snapTotal)
                    put(SensorType.TIME_ACTIVE.name, snapActive)
                    put(SensorType.TIME_LAP.name, snapLap)
                    put(SensorType.LAP_NR.name, lapNr)
                    put(SensorType.DISTANCE_m.name, distanceM)
                    put(SensorType.SPEED_mps.name, speedMps)
                }
                val sumV = ContentValues().apply {
                    put(WorkoutSummaries.TIME_TOTAL_s, snapTotal)
                    put(WorkoutSummaries.TIME_ACTIVE_s, snapActive)
                    put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
                    put(WorkoutSummaries.SPEED_AVERAGE_mps, if (snapActive > 0) distanceM / snapActive else 0.0)
                }
                liveSession.addSample(SensorType.SPEED_mps, speedMps, LatLng(48.13 + distanceM * 1e-6, 11.57))
                liveSession.recordStreamPoint(LatLng(48.13 + distanceM * 1e-6, 11.57), 520.0, distanceM)
                val inserted = workoutRepository.recordLiveSample(baseFile, workoutId, sv, sumV, emptyList(), null, null)
                if (inserted && plan != null && plan.markInsertedForEpisodeGen > 0L) {
                    controller.markDebounceRowInserted(plan.markInsertedForEpisodeGen)
                }
            }
        }

        // AC2 first: 1..100 active hiking at 1.5 m/s, including an aborted 10s stop (51..60) -> zero deletes
        for (s in 1..50) runTick(s, speedMps = 1.5, activeClock = true)
        for (s in 51..60) runTick(s, speedMps = 0.0, activeClock = true)
        for (s in 61..100) runTick(s, speedMps = 1.5, activeClock = true)
        assertEquals("Aborted pause debounce must retain all 100 samples", 100, countSampleRows(baseFile))
        assertNull("Aborted pause debounce must not open pause row", pauseStore.findOpenPause(workoutId))

        // AC1: Athlete stops at t=100; 30 stationary ticks (101..130) confirm AUTO_PAUSED at t=130
        for (s in 101..130) runTick(s, speedMps = 0.0, activeClock = true)
        assertEquals(AutoPauseState.AUTO_PAUSED, manager.currentState)
        assertEquals(1, autoPauseBroadcastCount)
        assertEquals("Trailing 30 debounce rows (101..130) must be trimmed", 100, countSampleRows(baseFile))
        assertEquals(100, timeActive)
        assertEquals(100, (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(100, (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt())
        assertEquals(130, (clock.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        val (sumTotal1, sumActive1, sumAvg1) = querySummary(workoutId)
        assertEquals(130, sumTotal1)
        assertEquals(100, sumActive1)
        assertEquals(distanceM / 100.0, sumAvg1, 1e-6)
        assertEquals(100L, cardStore.snapshot.value!!.activeTimeSec)
        assertTrue(cardStore.snapshot.value!!.isPaused)
        val openAuto = pauseStore.findOpenPause(workoutId)
        assertNotNull(openAuto)
        assertEquals(WorkoutPauseType.AUTO, openAuto!!.pauseType)
        assertEquals("Pause start must be anchored retroactively at T_100", t0Ms + 100_000L, openAuto.startTimeMs)

        // AC4 (part A): Stray pause-lag tick at t=131 (activeClock == true before broadcast landed) rewinds -1 s & syncs summary
        runTick(131, speedMps = 0.0, activeClock = true)
        assertEquals(100, timeActive)
        assertEquals(100, (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(131, querySummary(workoutId).first)
        assertEquals(100, querySummary(workoutId).second)
        assertEquals("Stray pause-lag tick must NOT insert sample", 100, countSampleRows(baseFile))

        // AC5 (crash recovery check while paused): fresh WorkoutPauseRecorder re-attaches open AUTO row at T_100
        val recoveredRecorder = WorkoutPauseRecorder(storeFactory = { pauseStore })
        recoveredRecorder.onSessionInitializedSync(
            context, workoutId, isPaused = true,
            WorkoutPauseRecorder.TickSnapshot(48.13, 11.57, distanceM, isAutoPaused = true, isManualPauseLocked = false, timestampMs = t0Ms + 150_000L)
        )
        assertEquals(t0Ms + 100_000L, pauseStore.findOpenPause(workoutId)!!.startTimeMs)

        // Paused ticks 132..300 including AC4 brief 2s GPS spike at 201..202 that aborts back to AUTO_PAUSED
        for (s in 132..200) runTick(s, speedMps = 0.0, activeClock = false)
        val liveCountBeforeSpike = liveSession.getSensorStatsSnapshot(SensorType.SPEED_mps)!!.count
        runTick(201, speedMps = 3.0, activeClock = false)
        runTick(202, speedMps = 3.0, activeClock = false)
        assertEquals(AutoPauseState.RESUME_DEBOUNCE_PENDING, manager.currentState)
        assertEquals(2, controller.pendingResumeCount())
        assertEquals("RESUME_DEBOUNCE_PENDING must NOT mutate LiveWorkoutSession", liveCountBeforeSpike, liveSession.getSensorStatsSnapshot(SensorType.SPEED_mps)!!.count)
        assertEquals("RESUME_DEBOUNCE_PENDING must NOT insert SQLite rows", 100, countSampleRows(baseFile))
        // Spike ends at t=203 -> aborts back to AUTO_PAUSED, buffer cleared
        runTick(203, speedMps = 0.0, activeClock = false)
        assertEquals(AutoPauseState.AUTO_PAUSED, manager.currentState)
        assertEquals(0, controller.pendingResumeCount())
        assertEquals(100, countSampleRows(baseFile))
        for (s in 204..300) runTick(s, speedMps = 0.0, activeClock = false)

        // AC3: Athlete resumes moving at t=301..305 (5s resume debounce) -> confirms at t=305
        for (s in 301..305) runTick(s, speedMps = 2.0, activeClock = false)
        assertEquals(AutoPauseState.TRACKING, manager.currentState)
        assertEquals(1, autoResumeBroadcastCount)
        assertEquals(105, timeActive)
        assertEquals(105, (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(105, (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt())
        assertEquals(305, (clock.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        assertEquals("5 backfilled rows (301..305) must be persisted", 105, countSampleRows(baseFile))
        val times = querySampleTimes(baseFile)
        val backfilled = times.takeLast(5)
        assertEquals(listOf(101, 102, 103, 104, 105), backfilled.map { it.second })
        assertEquals(listOf(101, 102, 103, 104, 105), backfilled.map { it.third })
        assertEquals(listOf(301, 302, 303, 304, 305), backfilled.map { it.first })

        // Verify pause closed retroactively at T_300 -> duration = 200 s; TIME_ACTIVE (105) + pause (200) == TIME_TOTAL (305)!
        assertNull(pauseStore.findOpenPause(workoutId))
        val closedPauses = pauseStore.getClosedPausesForWorkout(workoutId)
        assertEquals(1, closedPauses.size)
        assertEquals(t0Ms + 100_000L, closedPauses[0].startTimeMs)
        assertEquals(t0Ms + 300_000L, closedPauses[0].endTimeMs)
        assertEquals(200L, closedPauses[0].durationSec)
        assertEquals(305, timeActive + closedPauses[0].durationSec.toInt())

        // Verify WorkoutSummaries & synchronous LiveWorkoutSession replay occurred BEFORE tick 306
        val (sumTotal2, sumActive2, sumAvg2) = querySummary(workoutId)
        assertEquals(305, sumTotal2)
        assertEquals(105, sumActive2)
        assertEquals(distanceM / 105.0, sumAvg2, 1e-6)
        assertEquals(liveCountBeforeSpike + 5, liveSession.getSensorStatsSnapshot(SensorType.SPEED_mps)!!.count)
        assertTrue("lastTrackingAnchor preserved after auto-resume", controller.hasLastTrackingAnchor())

        // Tick 306 runs cleanly after synchronous replay (strictly chronological!)
        runTick(306, speedMps = 2.0, activeClock = true)
        assertEquals(106, countSampleRows(baseFile))
        assertEquals(liveCountBeforeSpike + 6, liveSession.getSensorStatsSnapshot(SensorType.SPEED_mps)!!.count)

        // Zero-active stationary start: rewinding TIME_ACTIVE to 0 explicitly sets SPEED_AVERAGE_mps = 0.0
        val zeroBase = "2026-12-24_020000"
        val zeroWid = createWorkout(zeroBase)
        sampleStore.trimDebounceSamplesAndSyncSummary(
            baseFileName = zeroBase, workoutId = zeroWid, afterSampleId = null,
            activeTimeSec = 0, totalTimeSec = 10, distanceTotalM = 5.0, avgSpeedCount = 1, isPaused = true
        )
        assertEquals(0.0, querySummary(zeroWid).third, 1e-9)
        assertEquals(0.0, cardStore.snapshot.value!!.avgSpeedMps!!, 1e-9)
        assertEquals(
            0.0,
            summariesManager.getExtremaValue(zeroWid, SensorType.SPEED_mps, ExtremaType.AVG)!!,
            1e-9
        )

        // Auto-resume vs manual-resume isolation on TrainingApplication.resumeFromPaused(boolean)
        TrainingApplication.setAutoPaused(true, context)
        app.resumeFromPaused(true)
        assertFalse(TrainingApplication.isAutoPaused())
        assertTrue(TrainingApplication.isTracking())
    }

    @Test
    @Tst("TST-TRK-111.4")
    fun testAutoResumeUnderPauseBroadcastLag_m1AndM5PreserveExactActiveLapAndConservation_tstTrk111_4() {
        fun verifyPauseLagAutoResume(baseFile: String, resumeDebounceSec: Int) {
            val workoutId = createWorkout(baseFile)
            val sensorManager = mockk<MySensorManager>(relaxed = true)
            every { sensorManager.getInitialValue(any()) } returns null
            val clock = ClockDevice(context, sensorManager, false)
            clock.getSensor(SensorType.TIME_TOTAL).activateSensor()
            clock.getSensor(SensorType.TIME_ACTIVE).activateSensor()
            clock.getSensor(SensorType.TIME_LAP).activateSensor()
            clock.getSensor(SensorType.LAP_NR).activateSensor()

            val config = AutoPauseConfig(
                otherEnabled = true,
                otherSpeedThreshold = 2,
                otherDebounceSec = 3,
                otherResumeDebounceSec = resumeDebounceSec,
                isMetric = true
            )
            val manager = AutoPauseManager(audioNotifier = object : AutoPauseAudioNotifier {
                override fun playTone(soundCue: SoundCue) {}
            })
            val coordinator = AutoPauseBroadcastCoordinator()
            val controller = NonCausalAutoPauseController()
            val pauseRecorder = WorkoutPauseRecorder(storeFactory = { pauseStore })
            val liveSession = LiveWorkoutSession(workoutId, setOf(SensorType.SPEED_mps, SensorType.DISTANCE_m))
            val sessionCtx = TrackerSessionContext.create(1).apply {
                this.baseFileName = baseFile
                this.createdWorkoutId = workoutId
            }
            var timeTotal = 0
            var timeActive = 0
            var distanceM = 0.0
            val host = object : NonCausalAutoPauseController.TickHost {
                override fun getSafeContext(): Context = context
                override fun getSessionContext(): TrackerSessionContext = sessionCtx
                override fun getBaseFileName(): String = baseFile
                override fun getWorkoutId(): Long = workoutId
                override fun isStopping(): Boolean = false
                override fun isRehydrating(): Boolean = false
                override fun getTimeTotalSeconds(): Int = timeTotal
                override fun setTimeTotalSeconds(totalSec: Int) { timeTotal = totalSec }
                override fun getTimeActiveSeconds(): Int = timeActive
                override fun setTimeActiveSeconds(activeSec: Int) { timeActive = activeSec }
                override fun getDistanceTotalM(): Double = distanceM
                override fun setDistanceTotalM(d: Double) { distanceM = d }
                override fun getLiveSession(): LiveWorkoutSession = liveSession
                override fun getSensorsToTrack(): Collection<SensorType> =
                    listOf(SensorType.SPEED_mps, SensorType.DISTANCE_m)
                override fun getAutoPauseConfig(): AutoPauseConfig = config
                override fun getAutoPauseManager(): AutoPauseManager = manager
                override fun getAutoPauseCoordinator(): AutoPauseBroadcastCoordinator = coordinator
                override fun getPauseRecorder(): WorkoutPauseRecorder = pauseRecorder
                override fun getSampleStore(): NonCausalAutoPauseSampleStore = sampleStore
                override fun enqueueAfterInit(task: Runnable, onFailure: (Throwable) -> Unit) = task.run()
                override fun updateWorkoutTotalTime(wid: Long, tt: Int) { workoutRepository.updateWorkoutTotalTime(wid, tt) }
                override fun onPauseStateTick(wid: Long, isPaused: Boolean) {}
                // Intentionally simulate delayed Main Looper broadcast: do NOT flip TrainingApplication.isAutoPaused yet
                override fun sendAutoPauseBroadcast() {}
                override fun sendAutoResumeBroadcast() { TrainingApplication.setAutoPaused(false, context) }
                override fun onSampleInsertFailure(msg: String, ex: Exception?, session: TrackerSessionContext, wid: Long) {
                    throw AssertionError("Sample insert failed: $msg", ex)
                }
            }

            val t0Ms = 1_766_600_000_000L
            (context.applicationContext as TrainingApplication).setTracking()

            fun tick(sec: Int, speedMps: Double, activeClock: Boolean) {
                val wallMs = t0Ms + sec * 1_000L
                (clock.getSensor(SensorType.TIME_TOTAL) as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor)
                    .increment(1, false)
                if (activeClock) {
                    (clock.getSensor(SensorType.TIME_ACTIVE) as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor)
                        .increment(1, false)
                    (clock.getSensor(SensorType.TIME_LAP) as com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor)
                        .increment(1, false)
                }
                distanceM += speedMps
                val snapTotal = (clock.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
                val snapActive = (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt()
                val snapLap = (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt()
                val clockSnap = ClockTickSnapshot(
                    sec.toLong(), snapTotal, snapActive, snapLap, 1, activeClock,
                    "01:00:00", "2026-12-24 01:00:00", wallMs, sec * 1_000L
                )
                val banal = mockBanalForTick(clock, speedMps, wallMs, distanceM, 48.13, 11.57, 1)
                val outcome = controller.handleTickBeforeActiveSample(banal, clockSnap, host)
                if (!outcome.handled) {
                    val plan = outcome.debouncePlan
                    if (plan != null && plan.captureSampleIdForEpisodeGen > 0L) {
                        controller.recordDebounceStartSampleId(
                            plan.captureSampleIdForEpisodeGen,
                            sampleStore.queryMaxSampleId(baseFile)
                        )
                    }
                    val sv = ContentValues().apply {
                        put(SensorType.TIME_TOTAL.name, snapTotal)
                        put(SensorType.TIME_ACTIVE.name, snapActive)
                        put(SensorType.TIME_LAP.name, snapLap)
                        put(SensorType.LAP_NR.name, 1)
                        put(SensorType.DISTANCE_m.name, distanceM)
                        put(SensorType.SPEED_mps.name, speedMps)
                    }
                    val sumV = ContentValues().apply {
                        put(WorkoutSummaries.TIME_TOTAL_s, snapTotal)
                        put(WorkoutSummaries.TIME_ACTIVE_s, snapActive)
                        put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
                        put(WorkoutSummaries.SPEED_AVERAGE_mps, if (snapActive > 0) distanceM / snapActive else 0.0)
                    }
                    val inserted = workoutRepository.recordLiveSample(baseFile, workoutId, sv, sumV, emptyList(), null, null)
                    if (inserted && plan != null && plan.markInsertedForEpisodeGen > 0L) {
                        controller.markDebounceRowInserted(plan.markInsertedForEpisodeGen)
                    }
                }
            }

            // 10 active seconds, then 3 stationary seconds confirm auto-pause at t=13 (rewind to TIME_ACTIVE=10)
            for (s in 1..10) tick(s, speedMps = 2.0, activeClock = true)
            for (s in 11..13) tick(s, speedMps = 0.0, activeClock = true)
            assertEquals(AutoPauseState.AUTO_PAUSED, manager.currentState)
            assertEquals(10, timeActive)
            assertEquals(10, (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
            assertEquals(10, (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt())

            // Pause broadcast still in flight (activeClock == true -> !isPausedAtTick) through resume confirmation!
            for (i in 1..resumeDebounceSec) {
                tick(13 + i, speedMps = 2.5, activeClock = true)
            }
            val expectedTotal = 13 + resumeDebounceSec
            val expectedActive = 10 + resumeDebounceSec
            assertEquals(AutoPauseState.TRACKING, manager.currentState)
            assertEquals("Active time must advance by exact +M=$resumeDebounceSec", expectedActive, timeActive)
            assertEquals(expectedActive, (clock.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
            assertEquals(expectedActive, (clock.getSensor(SensorType.TIME_LAP).value as Number).toInt())
            assertEquals(expectedTotal, (clock.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
            assertEquals(expectedActive, countSampleRows(baseFile))

            val backfilled = querySampleTimes(baseFile).takeLast(resumeDebounceSec)
            assertEquals((14..expectedTotal).toList(), backfilled.map { it.first })
            assertEquals((11..expectedActive).toList(), backfilled.map { it.second })
            assertEquals((11..expectedActive).toList(), backfilled.map { it.third })

            val closedPauses = pauseStore.getClosedPausesForWorkout(workoutId)
            assertEquals(1, closedPauses.size)
            assertEquals(3L, closedPauses[0].durationSec)
            assertEquals(expectedTotal, timeActive + closedPauses[0].durationSec.toInt())
            assertEquals(expectedActive, querySummary(workoutId).second)
            assertEquals(expectedActive.toLong(), cardStore.snapshot.value!!.activeTimeSec)
        }

        verifyPauseLagAutoResume(baseFile = "2026-12-24_030100", resumeDebounceSec = 1)
        verifyPauseLagAutoResume(baseFile = "2026-12-24_030500", resumeDebounceSec = 5)
    }

    @Test
    @Tst("TST-TRK-111.4")
    fun testBackfillZeroInsertedRowsRollback_leavesSummariesAndLiveCardUntouched_tstTrk111_4() {
        val baseFile = "2026-12-24_040000"
        val workoutId = createWorkout(baseFile)
        val initialSynced = sampleStore.syncRewoundSummaryOnly(
            workoutId = workoutId,
            activeTimeSec = 100,
            totalTimeSec = 130,
            distanceTotalM = 150.0,
            avgSpeedCount = 100,
            isPaused = true
        )
        assertTrue(initialSynced)
        assertEquals(Triple(130, 100, 1.5), querySummary(workoutId))
        assertEquals(1.5, summariesManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.AVG)!!, 1e-9)
        assertEquals(100L, cardStore.snapshot.value!!.activeTimeSec)
        assertTrue(cardStore.snapshot.value!!.isPaused)

        // Force unrecoverable SQLite error on every sample insert (does NOT match missing table/column self-heal)
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFile)
        samplesManager.database.execSQL(
            "CREATE TRIGGER fail_backfill_insert BEFORE INSERT ON $table " +
                "BEGIN SELECT RAISE(ABORT, 'simulated_disk_full'); END;"
        )

        val backfillRows = (1..3).map { i ->
            NonCausalAutoPauseSampleStore.BackfillRow(
                samplingValues = ContentValues().apply {
                    put(SensorType.TIME_TOTAL.name, 130 + i)
                    put(SensorType.TIME_ACTIVE.name, 100 + i)
                    put(SensorType.TIME_LAP.name, 100 + i)
                    put(SensorType.DISTANCE_m.name, 150.0 + i * 2.0)
                    put(SensorType.SPEED_mps.name, 2.0)
                },
                name2Type = null
            )
        }
        val attemptedSummary = ContentValues().apply {
            put(WorkoutSummaries.TIME_TOTAL_s, 133)
            put(WorkoutSummaries.TIME_ACTIVE_s, 103)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 156.0)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 156.0 / 103.0)
        }
        val attemptedExtrema = listOf(
            ExtremaUpdate(SensorType.SPEED_mps, ExtremaType.AVG, 156.0 / 103.0, null, 103)
        )
        var failureCallbackCount = 0
        val inserted = sampleStore.insertBackfilledSamplesAndSyncSummary(
            baseFileName = baseFile,
            workoutId = workoutId,
            rows = backfillRows,
            lastSummaryValues = attemptedSummary,
            extremaUpdates = attemptedExtrema,
            streamIncrements = emptyList()
        ) { _, _ -> failureCallbackCount++ }

        assertEquals("Unrecoverable insert failure must return 0 inserted rows", 0, inserted)
        assertEquals(3, failureCallbackCount)
        assertEquals("samplesDb must roll back with 0 rows persisted", 0, countSampleRows(baseFile))
        assertEquals(
            "WorkoutSummaries must remain completely untouched when insertedCount == 0",
            Triple(130, 100, 1.5),
            querySummary(workoutId)
        )
        assertEquals(
            "SPEED_mps AVG extrema must remain untouched when insertedCount == 0",
            1.5,
            summariesManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.AVG)!!,
            1e-9
        )
        assertEquals(
            "LiveWorkoutCardStateStore activeTimeSec must remain untouched when insertedCount == 0",
            100L,
            cardStore.snapshot.value!!.activeTimeSec
        )
        assertEquals(1.5, cardStore.snapshot.value!!.avgSpeedMps!!, 1e-9)
        assertTrue(cardStore.snapshot.value!!.isPaused)
    }
}
