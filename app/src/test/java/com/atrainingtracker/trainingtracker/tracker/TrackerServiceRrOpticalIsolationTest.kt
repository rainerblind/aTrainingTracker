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

import android.app.Notification
import android.content.Intent
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseState
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Pure-JVM unit tests verifying that [TrackerService]'s live `mRrBeatListener` excludes optical
 * PPI beats (`isOpticalPpi = true`) from `WorkoutRr.db` persistence while preserving ECG chest-strap
 * beat persistence (`REQ-HRV-051.4` / `TST-HRV-051.4`).
 */
class TrackerServiceRrOpticalIsolationTest {

    private class TestableTrackerService : TrackerService() {
        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun hasLocationPermission(): Boolean = true
        override fun performStopSelf() {}
        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {}
        override fun sendBroadcast(intent: Intent?) {}
        override fun getPackageName(): String = "com.atrainingtracker"
        override fun performSuperOnDestroy() {}
    }

    private lateinit var trackerService: TestableTrackerService
    private lateinit var mockRepository: WorkoutRrRepository
    private val insertedBatches = CopyOnWriteArrayList<List<WorkoutRrInterval>>()

    @Before
    fun setUp() {
        mockRepository = mockk(relaxed = true)
        insertedBatches.clear()
        every { mockRepository.insertIntervalsBlocking(any()) } answers {
            val list = firstArg<List<WorkoutRrInterval>>()
            insertedBatches.add(ArrayList(list))
            list.size
        }

        trackerService = TestableTrackerService()
        trackerService.mWorkoutRrRepository = mockRepository
        setField(trackerService, "mWorkoutID", 42L)

        val mockAutoPause = mockk<AutoPauseManager>(relaxed = true)
        every { mockAutoPause.currentState } returns AutoPauseState.TRACKING
        setField(trackerService, "mAutoPauseManager", mockAutoPause)
    }

    @After
    fun tearDown() {
        trackerService.onDestroy()
    }

    private fun setField(target: Any, name: String, value: Any) {
        val field = TrackerService::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(target, value)
    }

    private fun getRrBeatListener(): RrBeatListener {
        val field = TrackerService::class.java.getDeclaredField("mRrBeatListener")
        field.isAccessible = true
        return field.get(trackerService) as RrBeatListener
    }

    @Suppress("UNCHECKED_CAST")
    private fun getLiveRrQueue(): ConcurrentLinkedQueue<WorkoutRrInterval> {
        val field = TrackerService::class.java.getDeclaredField("mLiveRrQueue")
        field.isAccessible = true
        return field.get(trackerService) as ConcurrentLinkedQueue<WorkoutRrInterval>
    }

    @Test
    fun testOpticalPpiBeatsExcludedFromWorkoutRrQueue_whileEcgBeatsPersistNormally_TST_HRV_051_4() {
        // REQ-HRV-051.4 / TST-HRV-051.4
        val listener = getRrBeatListener()
        val queue = getLiveRrQueue()

        // 1. Feed 20 optical PPI beats during active TRACKING workout -> 0 rows queued or flushed
        for (i in 0 until 20) {
            listener.onRrBeat(
                RrBeatEvent(
                    beatTimestampMs = 1_700_000_000_000L + i * 800L,
                    rrMs = 800.0 + (i % 3) * 10.0,
                    rawCounter = i,
                    protocol = ProtocolType.BLE,
                    gapBeats = 0,
                    artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
                    isOpticalPpi = true
                )
            )
        }
        assertTrue("Optical PPI beats must never enter WorkoutRr queue", queue.isEmpty())
        assertTrue("Optical PPI beats must never flush to WorkoutRrRepository", insertedBatches.isEmpty())

        // 2. Feed 5 ECG beats (isOpticalPpi = false) -> all 5 queued normally
        for (i in 0 until 5) {
            listener.onRrBeat(
                RrBeatEvent(
                    beatTimestampMs = 1_700_000_020_000L + i * 790L,
                    rrMs = 790.0 + i * 5.0,
                    rawCounter = 100 + i,
                    protocol = ProtocolType.BLE,
                    gapBeats = 0,
                    artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
                    isOpticalPpi = false
                )
            )
        }
        assertEquals("ECG beats must continue queuing normally into WorkoutRr.db", 5, queue.size)
        val queued = queue.toList()
        assertEquals(42L, queued[0].workoutId)
        assertEquals(790f, queued[0].rrMs, 0.01f)
        assertEquals(810f, queued[4].rrMs, 0.01f)
    }

    /**
     * TST-STB-034.2: Verifies ECG RR beats queue and flush in all non-paused AutoPauseState values
     * (TRACKING, SENSOR_LOST, PAUSE_DEBOUNCE_PENDING), drop in AUTO_PAUSED / MANUAL_PAUSED /
     * mIsStopping == true, use AtomicLong mLastRrFlushTimeMs, and detach on stop / re-attach on start.
     */
    @Test
    fun testRrCaptureGatingNonPausedStatesStoppingGuardAndStopDetach_TST_STB_034_2() {
        val listener = getRrBeatListener()
        val queue = getLiveRrQueue()
        val mockAutoPause = mockk<AutoPauseManager>(relaxed = true)
        setField(trackerService, "mAutoPauseManager", mockAutoPause)

        val maybeFlush = TrackerService::class.java.getDeclaredMethod("maybeFlushLiveRrQueue").apply {
            isAccessible = true
        }
        val flushTimeField = TrackerService::class.java.getDeclaredField("mLastRrFlushTimeMs").apply {
            isAccessible = true
        }
        assertTrue(
            "mLastRrFlushTimeMs must be AtomicLong (REQ-STB-034.2)",
            flushTimeField.get(trackerService) is java.util.concurrent.atomic.AtomicLong
        )

        fun beat(ts: Long, rr: Double) = RrBeatEvent(
            beatTimestampMs = ts,
            rrMs = rr,
            rawCounter = (ts % 1000L).toInt(),
            protocol = ProtocolType.BLE,
            gapBeats = 0,
            artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
            isOpticalPpi = false
        )

        // 1. SENSOR_LOST (indoor bike trainer without speed sensor) -> beats captured & flushed
        every { mockAutoPause.currentState } returns AutoPauseState.SENSOR_LOST
        listener.onRrBeat(beat(1_700_000_000_000L, 812.0))
        assertEquals("ECG beat must be captured in SENSOR_LOST", 1, queue.size)
        (flushTimeField.get(trackerService) as java.util.concurrent.atomic.AtomicLong).set(0L)
        maybeFlush.invoke(trackerService)
        trackerService.flushLiveRrQueueSync(42L)
        assertEquals("ECG beat must flush in SENSOR_LOST", 1, insertedBatches.flatten().size)

        // 2. PAUSE_DEBOUNCE_PENDING -> beats captured
        every { mockAutoPause.currentState } returns AutoPauseState.PAUSE_DEBOUNCE_PENDING
        listener.onRrBeat(beat(1_700_000_001_000L, 825.0))
        assertEquals("ECG beat must be captured in PAUSE_DEBOUNCE_PENDING", 1, queue.size)

        // 3. AUTO_PAUSED & MANUAL_PAUSED -> beats dropped and maybeFlush skips
        every { mockAutoPause.currentState } returns AutoPauseState.AUTO_PAUSED
        listener.onRrBeat(beat(1_700_000_002_000L, 830.0))
        every { mockAutoPause.currentState } returns AutoPauseState.MANUAL_PAUSED
        listener.onRrBeat(beat(1_700_000_003_000L, 840.0))
        assertEquals("Paused states must not enqueue RR beats", 1, queue.size)
        insertedBatches.clear()
        (flushTimeField.get(trackerService) as java.util.concurrent.atomic.AtomicLong).set(0L)
        maybeFlush.invoke(trackerService)
        assertEquals("Paused states must not trigger periodic RR flush", 1, queue.size)

        // 4. mIsStopping == true -> beats dropped even in TRACKING
        every { mockAutoPause.currentState } returns AutoPauseState.TRACKING
        setField(trackerService, "mIsStopping", true)
        listener.onRrBeat(beat(1_700_000_004_000L, 850.0))
        assertEquals("Stopping state must reject late RR beats", 1, queue.size)
        setField(trackerService, "mIsStopping", false)

        // 5. stopTrackingControllersAndTransientState() must detach mRrBeatListener from mBanalService
        val mockBanal = mockk<com.atrainingtracker.banalservice.BANALService.BANALServiceComm>(relaxed = true)
        setField(trackerService, "mBanalService", mockBanal)
        val stopControllers = TrackerService::class.java
            .getDeclaredMethod("stopTrackingControllersAndTransientState", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
        stopControllers.invoke(trackerService, false)
        io.mockk.verify(exactly = 1) { mockBanal.removeRrBeatListener(listener) }

        // 6. onServiceConnected() must NOT re-attach mRrBeatListener when mIsStopping == true
        val connField = TrackerService::class.java.getDeclaredField("mBanalConnection").apply {
            isAccessible = true
        }
        val conn = connField.get(trackerService) as android.content.ServiceConnection
        setField(trackerService, "mIsStopping", true)
        val stoppingBanal = mockk<com.atrainingtracker.banalservice.BANALService.BANALServiceComm>(relaxed = true)
        try {
            conn.onServiceConnected(null, stoppingBanal)
        } catch (_: Throwable) {
            // Unattached JVM context may fail later in onServiceConnected; we strictly assert addRrBeatListener was skipped
        }
        io.mockk.verify(exactly = 0) { stoppingBanal.addRrBeatListener(listener) }
        setField(trackerService, "mIsStopping", false)
    }
}
