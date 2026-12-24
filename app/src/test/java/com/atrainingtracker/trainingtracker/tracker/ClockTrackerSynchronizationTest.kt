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
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.ClockTickListener
import com.atrainingtracker.banalservice.devices.SampleUtcTimestampFormatter
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Field
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Deterministic Robolectric SQLite & concurrency verification suite proving elimination of
 * 1-Hz `ClockDevice` / `TrackerService` phase beating and deferred SQLite `Samples.TIME`
 * burst-flush collisions (`REQ-TRK-099`, `TST-TRK-099.2`, `TST-TRK-099.3`, `ATT-9788`).
 */
// Linked test specs: TST-TRK-099
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClockTrackerSynchronizationTest {

    private open class TestableTrackerService : TrackerService() {
        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun hasLocationPermission(): Boolean = true
        override fun showTrackingInterruptedNotification() {}
        override fun performStopSelf() {}
        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {}
        override fun getSportTypeId(): Long = 1L
        override fun getAutoPauseConfig(): AutoPauseConfig = AutoPauseConfig(
            bikeEnabled = false,
            runEnabled = false,
            otherEnabled = false
        )
    }

    private class ControllableClockDevice(
        context: Context,
        sensorManager: MySensorManager,
        var currentWallMs: Long,
        var currentElapsedMs: Long,
        var currentNanoMs: Long
    ) : ClockDevice(context, sensorManager, false) {
        override fun getWallTimeMs(): Long = currentWallMs
        override fun getElapsedRealtimeForTickMs(): Long = currentElapsedMs
        override fun getMonotonicNanoMs(): Long = currentNanoMs
    }

    private class DirectScheduledExecutorService : AbstractExecutorService(), ScheduledExecutorService {
        private var shutdown = false
        val deferredQueue = ArrayDeque<Runnable>()
        var deferExecution: Boolean = false

        override fun shutdown() { shutdown = true }
        override fun shutdownNow(): List<Runnable> { shutdown = true; return emptyList() }
        override fun isShutdown(): Boolean = shutdown
        override fun isTerminated(): Boolean = shutdown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) {
            if (deferExecution) {
                deferredQueue.addLast(command)
            } else {
                command.run()
            }
        }
        fun drainAll() {
            while (deferredQueue.isNotEmpty()) {
                deferredQueue.removeFirst().run()
            }
        }
        override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> =
            throw UnsupportedOperationException("Dual timer schedule must not be used")
        override fun <V> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> =
            throw UnsupportedOperationException()
        override fun scheduleAtFixedRate(
            command: Runnable,
            initialDelay: Long,
            period: Long,
            unit: TimeUnit
        ): ScheduledFuture<*> = throw UnsupportedOperationException("Dual timer scheduleAtFixedRate prohibited")
        override fun scheduleWithFixedDelay(
            command: Runnable,
            initialDelay: Long,
            delay: Long,
            unit: TimeUnit
        ): ScheduledFuture<*> = throw UnsupportedOperationException()
    }

    private lateinit var context: Context
    private lateinit var service: TestableTrackerService
    private lateinit var clockDevice: ControllableClockDevice
    private lateinit var mockBanalComm: BANALServiceComm
    private lateinit var directScheduler: DirectScheduledExecutorService
    private lateinit var directDbExecutor: DirectScheduledExecutorService
    private var simulatedLapNr: Int = 1
    private val baseUtcSec = 1_764_184_870L // 2026-11-26 19:21:10 UTC

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("WorkoutSummaries.db")
        context.deleteDatabase("WorkoutSamples.db")
        context.deleteDatabase("Laps.db")
        context.deleteDatabase("WorkoutRr.db")

        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        TrainingApplication.setAutoPaused(false, context)
        TrainingApplication.setManualPauseLock(false, context)
        WorkoutRepository.resetForTesting(null)

        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        clockDevice = ControllableClockDevice(
            context = context,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L + 996L,
            currentElapsedMs = 10_000L,
            currentNanoMs = 10_000L
        )

        mockBanalComm = mockk(relaxed = true)
        every { mockBanalComm.bSportType } returns BSportType.BIKE
        every { mockBanalComm.sportTypeId } returns 1L
        every { mockBanalComm.databaseIdsOfActiveRemoteDevices } returns emptyList()
        every { mockBanalComm.addClockTickListener(any()) } answers {
            clockDevice.addClockTickListener(firstArg<ClockTickListener>())
        }
        every { mockBanalComm.removeClockTickListener(any()) } answers {
            clockDevice.removeClockTickListener(firstArg<ClockTickListener>())
        }
        every { mockBanalComm.allSensorData } answers { buildLiveSensorDataList() }
        every { mockBanalComm.getBestSensorData(any<SensorType>()) } answers {
            val type = firstArg<SensorType>()
            buildLiveSensorDataList().firstOrNull { it.sensorType == type }
        }

        service = TestableTrackerService()
        attachBaseContext(service, context)
        directScheduler = DirectScheduledExecutorService()
        directDbExecutor = DirectScheduledExecutorService()
        setField(service, "mScheduler", directScheduler)
        setField(service, "mDbExecutor", directDbExecutor)
        setField(service, "mBanalService", mockBanalComm)
        setField(service, "mBanalBound", true)
        setField(service, "mReceiversRegistered", true)
        service.mWorkoutRepository = WorkoutRepository.getInstance(context)
    }

    @After
    fun tearDown() {
        clockDevice.shutDown()
        TrackerService.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun buildLiveSensorDataList(): List<SensorData<*>> {
        val tt = (clockDevice.getSensor(SensorType.TIME_TOTAL)?.value as? Number)?.toInt() ?: 0
        val ta = (clockDevice.getSensor(SensorType.TIME_ACTIVE)?.value as? Number)?.toInt() ?: 0
        val tl = (clockDevice.getSensor(SensorType.TIME_LAP)?.value as? Number)?.toInt() ?: 0
        val tod = (clockDevice.getSensor(SensorType.TIME_OF_DAY)?.value as? String) ?: ""
        return listOf(
            SensorData(SensorType.TIME_TOTAL, tt, tt.toString(), null),
            SensorData(SensorType.TIME_ACTIVE, ta, ta.toString(), null),
            SensorData(SensorType.TIME_LAP, tl, tl.toString(), null),
            SensorData(SensorType.TIME_OF_DAY, tod, tod, null),
            SensorData(SensorType.LAP_NR, simulatedLapNr, simulatedLapNr.toString(), null),
            SensorData(SensorType.HR, 145, "145", null),
            SensorData(SensorType.SPEED_mps, 7.5, "7.5", null)
        )
    }

    private fun insertSummaryRow(baseFileName: String, name: String): Long {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        val values = android.content.ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.TIME_TOTAL_s, 0)
            put(WorkoutSummaries.TIME_ACTIVE_s, 0)
            put(WorkoutSummaries.FINISHED, 0)
        }
        return db.insertOrThrow(WorkoutSummaries.TABLE, null, values)
    }

    private fun startNormalWorkout(baseFileName: String = "2026-11-26_202110"): Long {
        val repo = WorkoutRepository.getInstance(context)
        val workoutId = insertSummaryRow(baseFileName, "Test Ride")
        repo.createSamplesTable(baseFileName, SensorType.values().toList())
        setField(service, "mWorkoutID", workoutId)
        setField(service, "mBaseFileName", baseFileName)
        setField(service, "mSamplesTableName", WorkoutRepository.getSamplesTableName(baseFileName))
        setField(service, "mTableInitializationFuture", CompletableFuture.completedFuture<Void>(null))
        setField(service, "mStartType", TrackerService.StartType.START_NORMAL)
        val sync = getSynchronizer()
        sync.startSampling(mockBanalComm)
        return workoutId
    }

    private fun getSynchronizer(): SampleClockSynchronizer {
        val f = TrackerService::class.java.getDeclaredField("mSampleClockSynchronizer")
        f.isAccessible = true
        return f.get(service) as SampleClockSynchronizer
    }

    private fun getBanalConnection(): ServiceConnection {
        val f = TrackerService::class.java.getDeclaredField("mBanalConnection")
        f.isAccessible = true
        return f.get(service) as ServiceConnection
    }

    private data class PersistedSampleRow(
        val timeUtc: String,
        val timeTotal: Int,
        val timeActive: Int,
        val timeLap: Int,
        val lapNr: Int,
        val timeOfDay: String
    )

    private fun readPersistedRows(baseFileName: String): List<PersistedSampleRow> {
        val db = WorkoutSamplesDatabaseManager.getInstance(context).database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val rows = mutableListOf<PersistedSampleRow>()
        db.rawQuery(
            "SELECT ${WorkoutSamplesDbHelper.TIME}, TIME_TOTAL, TIME_ACTIVE, TIME_LAP, LAP_NR, TIME_OF_DAY " +
                "FROM $table ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rows.add(
                    PersistedSampleRow(
                        timeUtc = c.getString(0),
                        timeTotal = c.getInt(1),
                        timeActive = c.getInt(2),
                        timeLap = c.getInt(3),
                        lapNr = c.getInt(4),
                        timeOfDay = c.getString(5)
                    )
                )
            }
        }
        return rows
    }

    private fun parseUtcSeconds(utcString: String): Long {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.parse(utcString)!!.time / 1000L
    }

    private fun readSummaryTimeTotal(workoutId: Long): Int {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        db.rawQuery(
            "SELECT ${WorkoutSummaries.TIME_TOTAL_s} FROM ${WorkoutSummaries.TABLE} " +
                "WHERE ${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString())
        ).use { c ->
            assertTrue(c.moveToFirst())
            return c.getInt(0)
        }
    }

    /**
     * TST-TRK-099.2: Simulates 350 ticks at 0 ms phase with ±20 ms wall-clock jitter across
     * `.996 -> .002` boundaries, including a 50 s manual pause and 20 s auto-pause leg.
     * Proves 0 `{dt=0, dt=2}` beat pairs and exact paused `updateWorkoutTotalTime` synchronization.
     */
    @Test
    fun test350JitteredPhaseAlignedTicks_withManualAndAutoPause_zeroDuplicatesOrSkips_tstTrk099_2() {
        val baseFileName = "2026-11-26_202110"
        val workoutId = startNormalWorkout(baseFileName)
        val jitterMs = longArrayOf(0L, 5L, -7L, 19L, -18L, 8L, -4L, 15L)

        for (i in 0 until 350) {
            when (i) {
                120 -> {
                    TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
                    TrainingApplication.setManualPauseLock(true, context)
                }
                170 -> {
                    TrainingApplication.setManualPauseLock(false, context)
                    TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
                }
                260 -> {
                    TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
                    TrainingApplication.setAutoPaused(true, context)
                }
                280 -> {
                    TrainingApplication.setAutoPaused(false, context)
                    TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
                }
            }
            val jitter = jitterMs[i % jitterMs.size]
            clockDevice.currentWallMs = (baseUtcSec + i) * 1000L + 996L + jitter
            clockDevice.currentElapsedMs = 10_000L + i * 1000L + jitter
            clockDevice.currentNanoMs = 10_000L + i * 1000L + jitter
            clockDevice.runClockTickForTesting()

            if (i == 169) {
                assertEquals(
                    "Paused updateWorkoutTotalTime must reflect exact snapshot TIME_TOTAL=170",
                    170,
                    readSummaryTimeTotal(workoutId)
                )
            }
        }

        val rows = readPersistedRows(baseFileName)
        assertEquals("Expected 280 active rows (350 - 50 manual pause - 20 auto pause)", 280, rows.size)

        for (idx in 1 until rows.size) {
            val prev = rows[idx - 1]
            val curr = rows[idx]
            val dTotal = curr.timeTotal - prev.timeTotal
            val dActive = curr.timeActive - prev.timeActive
            val dLap = curr.timeLap - prev.timeLap
            val dUtc = parseUtcSeconds(curr.timeUtc) - parseUtcSeconds(prev.timeUtc)

            assertEquals("TIME_ACTIVE must advance strictly +1 at row $idx", 1, dActive)
            assertEquals("TIME_LAP must advance strictly +1 at row $idx", 1, dLap)
            when (idx) {
                120 -> {
                    assertEquals("Manual 50 s pause gap must jump TIME_TOTAL by 51", 51, dTotal)
                    assertEquals("Manual 50 s pause gap must jump UTC time by 51 s", 51L, dUtc)
                }
                210 -> {
                    assertEquals("Auto 20 s pause gap must jump TIME_TOTAL by 21", 21, dTotal)
                    assertEquals("Auto 20 s pause gap must jump UTC time by 21 s", 21L, dUtc)
                }
                else -> {
                    assertEquals("Active leg TIME_TOTAL dt must be 1 at row $idx", 1, dTotal)
                    assertEquals("Active leg UTC time dt must be 1 s at row $idx", 1L, dUtc)
                    assertTrue(
                        "TIME_OF_DAY must advance every active second at row $idx",
                        curr.timeOfDay != prev.timeOfDay
                    )
                }
            }
        }
    }

    /**
     * TST-TRK-099.2: Flips `TrainingApplication.isPaused()` between `ClockDevice` tick emission
     * and `mScheduler` execution in both directions, proving zero duplicate and zero skipped
     * `TIME_ACTIVE` rows across pause/resume edges.
     */
    @Test
    fun testPauseAndResumeEdgeRace_betweenClockTickAndSchedulerExecution_tstTrk099_2() {
        val baseFileName = "2026-11-26_203000"
        val workoutId = startNormalWorkout(baseFileName)
        directScheduler.deferExecution = true

        // Tick 1: active when ClockDevice ticks -> flip PAUSED before mScheduler runs
        clockDevice.runClockTickForTesting()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        TrainingApplication.setManualPauseLock(true, context)
        directScheduler.drainAll()

        // Tick 2: paused when ClockDevice ticks -> flip TRACKING before mScheduler runs
        clockDevice.currentWallMs += 1000L
        clockDevice.currentElapsedMs += 1000L
        clockDevice.currentNanoMs += 1000L
        clockDevice.runClockTickForTesting()
        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        directScheduler.drainAll()

        // Tick 3: active again
        clockDevice.currentWallMs += 1000L
        clockDevice.currentElapsedMs += 1000L
        clockDevice.currentNanoMs += 1000L
        clockDevice.runClockTickForTesting()
        directScheduler.drainAll()

        val rows = readPersistedRows(baseFileName)
        assertEquals("Pause-edge race must persist exactly 2 active rows (no dup, no skip)", 2, rows.size)
        assertEquals(listOf(1, 2), rows.map { it.timeActive })
        assertEquals(listOf(1, 3), rows.map { it.timeTotal })
        assertEquals(3, readSummaryTimeTotal(workoutId))
    }

    /**
     * TST-TRK-099.2: Verifies `onServiceConnected()` `isSamplingActive && !mIsStopping` zombie-listener
     * guard, idempotent attach on repeated `onStartCommand()`, and clean detach on stop/disconnect.
     */
    @Test
    fun testOnServiceConnectedZombieGuard_andIdempotentAttachDetachLifecycle_tstTrk099_2() {
        val conn = getBanalConnection()
        val sync = getSynchronizer()

        // Early bind before startSampling() -> 0 listeners attached
        conn.onServiceConnected(ComponentName(context, "BANALService"), mockBanalComm)
        assertEquals(
            "Early bind before startSampling must attach 0 listeners",
            0,
            clockDevice.clockTickListenerCountForTesting
        )
        assertFalse(sync.isSamplingActive)

        // Repeated startSampling() -> idempotent count == 1
        sync.startSampling(mockBanalComm)
        sync.startSampling(mockBanalComm)
        assertEquals(
            "Repeated startSampling must keep exactly 1 listener",
            1,
            clockDevice.clockTickListenerCountForTesting
        )

        // onServiceDisconnected detaches cleanly; reconnect while active re-attaches
        conn.onServiceDisconnected(ComponentName(context, "BANALService"))
        assertEquals(0, clockDevice.clockTickListenerCountForTesting)
        conn.onServiceConnected(ComponentName(context, "BANALService"), mockBanalComm)
        assertEquals(1, clockDevice.clockTickListenerCountForTesting)

        // cancelTrackerHandle stops sampling; late onServiceConnected while stopping attaches 0 zombies
        service.cancelTrackerHandle()
        assertEquals(0, clockDevice.clockTickListenerCountForTesting)
        assertFalse(sync.isSamplingActive)

        setField(service, "mIsStopping", true)
        conn.onServiceConnected(ComponentName(context, "BANALService"), mockBanalComm)
        assertEquals(
            "Late onServiceConnected while stopping must attach 0 zombie listeners",
            0,
            clockDevice.clockTickListenerCountForTesting
        )

        // Rapid start -> stop race: samplingActive=true + mIsStopping=true must also attach 0
        sync.startSampling(null)
        conn.onServiceConnected(ComponentName(context, "BANALService"), mockBanalComm)
        assertEquals(
            "isStopping must block zombie attach even if samplingActive is true",
            0,
            clockDevice.clockTickListenerCountForTesting
        )
    }

    /**
     * TST-TRK-099.3: Holds `mTableInitializationFuture` incomplete across 10 ticks under
     * `Europe/Berlin` timezone, flushes all 10 queued rows in a single burst, and proves
     * 10 distinct monotonic UTC `yyyy-MM-dd HH:mm:ss` timestamps, untouched `LAP_NR` (REQ-TRK-096),
     * and explicit UTC capture-time stamping on legacy `sampleAndWriteToDb(banal)` fallback.
     */
    @Test
    fun testStartupTableInitBurstFlush_underEuropeBerlinTimezone_zeroUtcCollisions_tstTrk099_3() {
        val originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            val baseFileName = "2026-11-26_204000"
            val repo = WorkoutRepository.getInstance(context)
            val workoutId = insertSummaryRow(baseFileName, "Burst Ride")
            repo.createSamplesTable(baseFileName, SensorType.values().toList())

            val pendingInitFuture = CompletableFuture<Void>()
            setField(service, "mWorkoutID", workoutId)
            setField(service, "mBaseFileName", baseFileName)
            setField(service, "mSamplesTableName", WorkoutRepository.getSamplesTableName(baseFileName))
            setField(service, "mTableInitializationFuture", pendingInitFuture)
            setField(service, "mStartType", TrackerService.StartType.START_NORMAL)
            simulatedLapNr = 3 // Must NOT be overwritten by clockSnapshot.lapNr (1) per REQ-TRK-096

            getSynchronizer().startSampling(mockBanalComm)

            // Queue 10 ticks while mTableInitializationFuture is blocked
            for (i in 0 until 10) {
                clockDevice.currentWallMs = (baseUtcSec + i) * 1000L + 250L
                clockDevice.currentElapsedMs = 10_000L + i * 1000L
                clockDevice.currentNanoMs = 10_000L + i * 1000L
                clockDevice.runClockTickForTesting()
            }
            assertEquals("Zero rows written before table init completes", 0, readPersistedRows(baseFileName).size)

            // Release startup barrier so all 10 queued inserts flush in a single burst (< 50 ms)
            pendingInitFuture.complete(null)

            val rows = readPersistedRows(baseFileName)
            assertEquals("All 10 queued rows must flush cleanly", 10, rows.size)
            val expectedUtcTimes = (0 until 10).map {
                SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + it) * 1000L)
            }
            assertEquals(
                "Zero burst-flush timestamp collisions in UTC time column",
                expectedUtcTimes,
                rows.map { it.timeUtc }
            )
            assertEquals((1..10).toList(), rows.map { it.timeTotal })
            assertTrue("LAP_NR must remain untouched (3) for REQ-TRK-096", rows.all { it.lapNr == 3 })

            // Verify legacy direct sampleAndWriteToDb(banal) fallback (clockSnapshot == null) also stamps UTC time
            service.sampleAndWriteToDb(mockBanalComm)
            val afterFallbackRows = readPersistedRows(baseFileName)
            assertEquals(11, afterFallbackRows.size)
            assertTrue(
                "Fallback sample time must match UTC yyyy-MM-dd HH:mm:ss",
                Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(afterFallbackRows.last().timeUtc)
            )
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    /**
     * TST-TRK-099.3: Verifies strict FIFO ordering in `SampleClockSynchronizer.enqueueAfterInit` across
     * both concurrency windows: Window A (concurrent tick N arrives after `complete(null)` sets `isDone`
     * before `drainPendingInitQueue` runs) and Window B (concurrent tick N arrives while
     * `drainPendingInitQueue` is mid-drain onto `dbExecutor`), plus exceptional-init error fanout.
     */
    @Test
    @Tst("TST-PRO-142.3")
    fun testEnqueueAfterInit_strictFifoAcrossCompletionAndDrainWindows_tstTrk099_3() {
        val sync = SampleClockSynchronizer(
            schedulerProvider = { directScheduler },
            isStoppingProvider = { false },
            onSamplingTick = ClockTickListener {}
        )

        // Window A: complete(null) marks isDone == true and runs a LIFO whenComplete hook BEFORE
        // drainPendingInitQueue acquires pendingInitLock; tick 6 arriving in that exact window
        // must drain 1..5 first and submit 6 strictly last.
        val futureA = CompletableFuture<Void>()
        val orderA = CopyOnWriteArrayList<Int>()
        val recordingExecA = Executor { cmd -> cmd.run() }
        for (i in 1..5) {
            sync.enqueueAfterInit(futureA, recordingExecA, { orderA.add(i) }, {})
        }
        // CompletableFuture invokes whenComplete in LIFO registration order -> runs before drainPendingInitQueue
        futureA.whenComplete { _, _ ->
            sync.enqueueAfterInit(futureA, recordingExecA, { orderA.add(6) }, {})
        }
        futureA.complete(null)
        assertEquals(
            "Window A: concurrent post-completion tick must drain 1..5 before executing tick 6",
            listOf(1, 2, 3, 4, 5, 6),
            orderA.toList()
        )

        // Window B: drainPendingInitQueue is actively submitting 1..5 to dbExecutor while a concurrent
        // thread invokes enqueueAfterInit(6); pendingInitLock must serialize submission so 6 never overtakes.
        val futureB = CompletableFuture<Void>()
        val orderB = CopyOnWriteArrayList<Int>()
        val midDrainEntered = CountDownLatch(1)
        val allowDrainFinish = CountDownLatch(1)
        val submitCount = AtomicInteger(0)
        val gatedExecB = Executor { cmd ->
            if (submitCount.incrementAndGet() == 2) {
                midDrainEntered.countDown()
                allowDrainFinish.await(2, TimeUnit.SECONDS)
            }
            cmd.run()
        }
        for (i in 1..5) {
            sync.enqueueAfterInit(futureB, gatedExecB, { orderB.add(i) }, {})
        }
        val workerEntered = CountDownLatch(1)
        val worker = Thread {
            assertTrue("Drain should enter mid-loop", midDrainEntered.await(2, TimeUnit.SECONDS))
            workerEntered.countDown()
            sync.enqueueAfterInit(futureB, gatedExecB, { orderB.add(6) }, {})
        }
        val releaseMonitor = Thread {
            assertTrue(workerEntered.await(2, TimeUnit.SECONDS))
            val deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (worker.state != Thread.State.BLOCKED && System.nanoTime() < deadlineNs) {
                Thread.yield()
            }
            allowDrainFinish.countDown()
        }
        worker.start()
        releaseMonitor.start()
        futureB.complete(null)
        worker.join(3000L)
        releaseMonitor.join(3000L)
        assertEquals(
            "Window B: concurrent tick during drain must never overtake queued ticks 1..5",
            listOf(1, 2, 3, 4, 5, 6),
            orderB.toList()
        )

        // Exceptional completion must invoke onInitFailure for all queued + subsequent ticks with 0 executions
        val futureErr = CompletableFuture<Void>()
        val errExecCount = AtomicInteger(0)
        val errCallbacks = AtomicInteger(0)
        val errExec = Executor { errExecCount.incrementAndGet() }
        for (i in 1..3) {
            sync.enqueueAfterInit(futureErr, errExec, { errExecCount.incrementAndGet() }) {
                errCallbacks.incrementAndGet()
            }
        }
        futureErr.completeExceptionally(IllegalStateException("db init failed"))
        sync.enqueueAfterInit(futureErr, errExec, { errExecCount.incrementAndGet() }) {
            errCallbacks.incrementAndGet()
        }
        assertEquals("Failed init must never execute queued tasks", 0, errExecCount.get())
        assertEquals("Failed init must notify all queued and post-failure callers", 4, errCallbacks.get())
    }

    /**
     * TST-TRK-099.3: Verifies that paused ticks during startup route through `enqueueAfterInit` in strict
     * FIFO order (no LIFO inversion leaving stale lower `TIME_TOTAL_s`) and resolve `mWorkoutID` lazily
     * inside the lambda after `createNewWorkout()` sets `mWorkoutID` (instead of capturing `-1`).
     */
    @Test
    fun testPausedTickStartupBarrier_fifoOrderingAndLateWorkoutIdResolution_tstTrk099_3() {
        val baseFileName = "2026-11-26_205500"
        val repo = WorkoutRepository.getInstance(context)
        val workoutId = insertSummaryRow(baseFileName, "Paused Startup Ride")
        repo.createSamplesTable(baseFileName, SensorType.values().toList())

        val pendingInitFuture = CompletableFuture<Void>()
        // Simulate pre-createNewWorkout() state where mWorkoutID is still -1L
        setField(service, "mWorkoutID", -1L)
        setField(service, "mBaseFileName", baseFileName)
        setField(service, "mSamplesTableName", WorkoutRepository.getSamplesTableName(baseFileName))
        setField(service, "mTableInitializationFuture", pendingInitFuture)
        setField(service, "mStartType", TrackerService.StartType.START_NORMAL)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        TrainingApplication.setManualPauseLock(true, context)
        getSynchronizer().startSampling(mockBanalComm)

        // Fire 3 paused ticks (TT = 1, 2, 3) while mWorkoutID == -1 and init future is pending
        for (i in 0 until 3) {
            clockDevice.currentWallMs = (baseUtcSec + i) * 1000L + 200L
            clockDevice.currentElapsedMs = 10_000L + i * 1000L
            clockDevice.currentNanoMs = 10_000L + i * 1000L
            clockDevice.runClockTickForTesting()
        }
        assertEquals("Summary time must remain 0 before init completes", 0, readSummaryTimeTotal(workoutId))

        // Simulate createNewWorkout() setting mWorkoutID and completing mTableInitializationFuture
        setField(service, "mWorkoutID", workoutId)
        pendingInitFuture.complete(null)
        assertEquals(
            "Paused ticks must resolve late mWorkoutID and drain FIFO (1 -> 2 -> 3, not LIFO 3 -> 2 -> 1)",
            3,
            readSummaryTimeTotal(workoutId)
        )

        // Now verify mixed paused + active startup burst preserves strict FIFO ordering
        val mixedInitFuture = CompletableFuture<Void>()
        setField(service, "mWorkoutID", -1L)
        setField(service, "mTableInitializationFuture", mixedInitFuture)

        // 2 more paused ticks (TT = 4, 5), then resume for 2 active ticks (TT = 6, 7)
        for (i in 3 until 5) {
            clockDevice.currentWallMs = (baseUtcSec + i) * 1000L + 200L
            clockDevice.currentElapsedMs = 10_000L + i * 1000L
            clockDevice.currentNanoMs = 10_000L + i * 1000L
            clockDevice.runClockTickForTesting()
        }
        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        for (i in 5 until 7) {
            clockDevice.currentWallMs = (baseUtcSec + i) * 1000L + 200L
            clockDevice.currentElapsedMs = 10_000L + i * 1000L
            clockDevice.currentNanoMs = 10_000L + i * 1000L
            clockDevice.runClockTickForTesting()
        }

        setField(service, "mWorkoutID", workoutId)
        mixedInitFuture.complete(null)

        val rows = readPersistedRows(baseFileName)
        assertEquals("Only the 2 active ticks must persist sample rows", 2, rows.size)
        assertEquals(listOf(6, 7), rows.map { it.timeTotal })
        assertEquals(listOf(1, 2), rows.map { it.timeActive })
        assertEquals("Final summary TIME_TOTAL_s must be 7 after FIFO mixed burst", 7, readSummaryTimeTotal(workoutId))
    }

    /**
     * TST-STB-034.4: Verifies per-future queue isolation (overlapping incomplete futures never orphan
     * prior queued tasks), lock-free dispatch outside pendingInitLock (concurrent enqueue on another
     * future completes immediately while dbExecutor.execute() is blocked), RejectedExecutionException
     * routing to onInitFailure, throwing failure-callback isolation, and REQUEST_PAUSE_TRACKING FIFO
     * ordering behind the same mTableInitializationFuture bucket as the stationary sample write.
     */
    @Test
    fun testEnqueueAfterInit_perFutureIsolationLockFreeDispatchAndRejectionSafety_tstStb034_4() {
        val sync = SampleClockSynchronizer(
            schedulerProvider = { directScheduler },
            isStoppingProvider = { false },
            onSamplingTick = ClockTickListener {}
        )

        // 1. Overlapping futures must NOT orphan each other's queued tasks
        val future1 = CompletableFuture<Void>()
        val future2 = CompletableFuture<Void>()
        val ran1 = CopyOnWriteArrayList<String>()
        val ran2 = CopyOnWriteArrayList<String>()
        val directExec = Executor { cmd -> cmd.run() }

        sync.enqueueAfterInit(future1, directExec, { ran1.add("f1-a") }, {})
        sync.enqueueAfterInit(future1, directExec, { ran1.add("f1-b") }, {})
        sync.enqueueAfterInit(future2, directExec, { ran2.add("f2-a") }, {})
        sync.enqueueAfterInit(future1, directExec, { ran1.add("f1-c") }, {})

        future2.complete(null)
        assertEquals(listOf("f2-a"), ran2.toList())
        assertTrue("Future 1 tasks must remain queued until future1 completes", ran1.isEmpty())

        future1.complete(null)
        assertEquals(listOf("f1-a", "f1-b", "f1-c"), ran1.toList())

        // 2. dbExecutor.execute() runs strictly OUTSIDE pendingInitLock: a second future's enqueue
        //    must complete immediately even while futureA's drain is blocked inside dbExecutor.execute()
        val futureA = CompletableFuture<Void>()
        val futureB = CompletableFuture<Void>()
        val execEntered = CountDownLatch(1)
        val allowExecExit = CountDownLatch(1)
        val blockingExec = Executor { cmd ->
            execEntered.countDown()
            allowExecExit.await(3, TimeUnit.SECONDS)
            cmd.run()
        }
        val orderA = CopyOnWriteArrayList<Int>()
        sync.enqueueAfterInit(futureA, blockingExec, { orderA.add(1) }, {})
        val drainThread = Thread { futureA.complete(null) }
        drainThread.start()
        assertTrue("Drain must enter dbExecutor.execute()", execEntered.await(2, TimeUnit.SECONDS))

        val concurrentEnqueueDone = CountDownLatch(1)
        val otherThread = Thread {
            sync.enqueueAfterInit(futureB, directExec, {}, {})
            concurrentEnqueueDone.countDown()
        }
        otherThread.start()
        assertTrue(
            "Concurrent enqueue on another future must NOT block on pendingInitLock during dbExecutor.execute()",
            concurrentEnqueueDone.await(1, TimeUnit.SECONDS)
        )
        // Also verify Window B arrival during the FINAL queued item's execute() still runs in FIFO order
        sync.enqueueAfterInit(futureA, directExec, { orderA.add(2) }, {})
        allowExecExit.countDown()
        drainThread.join(2000L)
        otherThread.join(2000L)
        futureB.complete(null)
        assertEquals(
            "Window B arrival during final item execute() must drain strictly after item 1",
            listOf(1, 2),
            orderA.toList()
        )

        // 3. RejectedExecutionException routes to onInitFailure without aborting remaining drained entries,
        //    and a throwing onInitFailure callback does not prevent subsequent entries from receiving failure
        val futureRej = CompletableFuture<Void>()
        val rejectedExec = Executor { throw java.util.concurrent.RejectedExecutionException("shutdown") }
        val rejectedCount = AtomicInteger(0)
        sync.enqueueAfterInit(futureRej, rejectedExec, {}) {
            rejectedCount.incrementAndGet()
            throw IllegalStateException("caller failure callback threw")
        }
        sync.enqueueAfterInit(futureRej, rejectedExec, {}) {
            rejectedCount.incrementAndGet()
        }
        futureRej.complete(null)
        assertEquals("Both drained entries must receive RejectedExecutionException", 2, rejectedCount.get())

        // Direct post-completion rejection also routes safely
        val postRejections = AtomicInteger(0)
        sync.enqueueAfterInit(futureRej, rejectedExec, {}) { postRejections.incrementAndGet() }
        assertEquals(1, postRejections.get())

        // executeOrRunInline falls back inline when executor rejects
        val inlineRan = AtomicInteger(0)
        SampleClockSynchronizer.executeOrRunInline(rejectedExec) { inlineRan.incrementAndGet() }
        assertEquals(1, inlineRan.get())
    }

    /**
     * TST-STB-034.4: Verifies REQUEST_PAUSE_TRACKING triggered during auto-pause waits strictly FIFO
     * behind mTableInitializationFuture on the same bucket as the final stationary sample write.
     */
    @Test
    fun testRequestPauseTracking_routesFifoBehindTableInitFuture_tstStb034_4() {
        val baseFileName = "2026-11-30_180000"
        val repo = WorkoutRepository.getInstance(context)
        val workoutId = insertSummaryRow(baseFileName, "AutoPause FIFO Ride")
        repo.createSamplesTable(baseFileName, SensorType.values().toList())

        val pendingInit = CompletableFuture<Void>()
        val recordedEvents = CopyOnWriteArrayList<String>()
        val config = AutoPauseConfig(
            bikeEnabled = true,
            bikeSpeedThreshold = 3,
            bikeDebounceSec = 1,
            isMetric = true
        )
        val spyService = object : TestableTrackerService() {
            override fun getAutoPauseConfig(): AutoPauseConfig = config
            override fun sendBroadcast(intent: Intent?) {
                if (intent?.action == TrainingApplication.REQUEST_PAUSE_TRACKING) {
                    recordedEvents.add("PAUSE_BROADCAST")
                }
            }
        }
        attachBaseContext(spyService, context)
        setField(spyService, "mBanalService", mockBanalComm)
        setField(spyService, "mWorkoutID", workoutId)
        setField(spyService, "mBaseFileName", baseFileName)
        setField(spyService, "mSamplesTableName", WorkoutRepository.getSamplesTableName(baseFileName))
        setField(spyService, "mTableInitializationFuture", pendingInit)
        setField(spyService, "mStartType", TrackerService.StartType.START_NORMAL)
        setField(spyService, "mDbExecutor", DirectScheduledExecutorService())
        setField(spyService, "mScheduler", directScheduler)

        // Configure AutoPauseManager so 1 stationary tick (0.0 m/s) immediately triggers AUTO_PAUSE
        val zeroSpeed = com.atrainingtracker.banalservice.sensor.SensorData<Number>(
            SensorType.SPEED_mps, 0.0, "0.0", null
        )
        every { mockBanalComm.getBestSensorData(SensorType.SPEED_mps) } returns zeroSpeed
        every { mockBanalComm.getBSportType() } returns com.atrainingtracker.banalservice.BSportType.BIKE

        val sampleMethod = TrackerService::class.java.getDeclaredMethod(
            "sampleAndWriteToDb",
            com.atrainingtracker.banalservice.BANALService.BANALServiceComm::class.java,
            com.atrainingtracker.banalservice.devices.ClockTickSnapshot::class.java
        ).apply { isAccessible = true }

        TrainingApplication.setManualPauseLock(false, context)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        sampleMethod.invoke(spyService, mockBanalComm, null)

        // While mTableInitializationFuture is pending, neither sample nor REQUEST_PAUSE_TRACKING may fire!
        assertTrue(
            "REQUEST_PAUSE_TRACKING must NOT bypass pending mTableInitializationFuture",
            recordedEvents.isEmpty()
        )
        assertEquals(0, readPersistedRows(baseFileName).size)

        // Complete init future -> non-causal auto-pause suppresses confirming stationary sample
        // (REQ-TRK-111.1), commits retroactive pause open & summary sync FIFO, then dispatches REQUEST_PAUSE_TRACKING!
        pendingInit.complete(null)
        assertEquals(
            "Confirming stationary debounce tick must be suppressed under non-causal auto-pause (REQ-TRK-111.1)",
            0,
            readPersistedRows(baseFileName).size
        )
        val pauseStore = com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore {
            WorkoutSummariesDatabaseManager.getInstance(context)
        }
        assertTrue(
            "Auto-pause row must be opened FIFO behind mTableInitializationFuture before/with broadcast",
            pauseStore.findOpenPause(workoutId) != null
        )
        assertEquals(listOf("PAUSE_BROADCAST"), recordedEvents.toList())
    }

    private fun attachBaseContext(service: TrackerService, base: Context) {
        val m = android.content.ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        m.isAccessible = true
        m.invoke(service, base)
    }

    private fun setField(target: Any, name: String, value: Any?) {
        var clazz: Class<*>? = target.javaClass
        while (clazz != null) {
            try {
                val f: Field = clazz.getDeclaredField(name)
                f.isAccessible = true
                f.set(target, value)
                return
            } catch (_: NoSuchFieldException) {
                clazz = clazz.superclass
            }
        }
        throw NoSuchFieldException(name)
    }

    private fun setStaticField(clazz: Class<*>, name: String, value: Any?) {
        val f = clazz.getDeclaredField(name)
        f.isAccessible = true
        f.set(null, value)
    }
}
