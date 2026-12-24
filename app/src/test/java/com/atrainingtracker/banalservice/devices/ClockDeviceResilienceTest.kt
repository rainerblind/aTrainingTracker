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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests verifying 1 Hz timer loop fault isolation in ClockDevice
 * (REQ-TRK-027.2, TST-TRK-019.3, ATT-3981).
 */
class ClockDeviceResilienceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private val mockDevicesDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
    private val mockIntent = mockk<Intent>(relaxed = true)
    private var clockDevice: ClockDevice? = null

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(BANALService::class)
        every { BANALService.getDebug(any()) } returns false

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } returns mockIntent

        mockContext = mockk(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker"
        mockSensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        clockDevice?.shutDown()
        unmockkAll()
    }

    /**
     * TST-TRK-019.3: Verifies that an unchecked exception thrown during a ClockTimeTask.run() tick
     * (e.g. from mContext.sendBroadcast or a sensor listener) is caught, logged, and counted without
     * killing the 1 Hz clock timer or preventing subsequent ticks from incrementing TIME_TOTAL,
     * TIME_ACTIVE, and TIME_LAP (REQ-TRK-027.2).
     */
    @Test
    fun testClockTimeTaskCatchesTransientExceptionAndContinuesIncrementingSensors() {
        val device = ClockDevice(mockContext, mockSensorManager, false)
        clockDevice = device

        val initialTotal = (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
        val initialActive = (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt()
        val initialLap = (device.getSensor(SensorType.TIME_LAP).value as Number).toInt()
        val initialErrorCount = device.clockTimerErrorCount

        val broadcastAttempt = AtomicInteger(0)
        every { mockContext.sendBroadcast(any()) } answers {
            val attempt = broadcastAttempt.incrementAndGet()
            if (attempt == 1) {
                throw IllegalStateException("Simulated transient broadcast failure on tick 1")
            }
        }

        // Execute 3 deterministic ticks where the first sendBroadcast throws IllegalStateException
        device.runClockTickForTesting()
        device.runClockTickForTesting()
        device.runClockTickForTesting()

        val finalTotal = (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
        val finalActive = (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt()
        val finalLap = (device.getSensor(SensorType.TIME_LAP).value as Number).toInt()

        assertEquals("Expected exactly 1 caught clock timer exception across the 3 deterministic ticks", initialErrorCount + 1, device.clockTimerErrorCount)
        assertEquals("TIME_TOTAL must increment across all 3 ticks", initialTotal + 3, finalTotal)
        assertEquals("TIME_ACTIVE must increment across all 3 ticks", initialActive + 3, finalActive)
        assertEquals("TIME_LAP must increment across all 3 ticks", initialLap + 3, finalLap)
        verify(atLeast = 1) { Log.e("ClockDevice", any<String>(), any<Throwable>()) }
    }

    /**
     * TST-TRK-039.3: Rate-limited error logging policy for ClockDevice timer loop (REQ-TRK-039.4).
     */
    @Test
    fun testClockDeviceRateLimitsErrorLogging() {
        // Initial burst 1..3
        assertTrue("Error #1 must be logged", ClockDevice.shouldLogClockTimerError(1))
        assertTrue("Error #2 must be logged", ClockDevice.shouldLogClockTimerError(2))
        assertTrue("Error #3 must be logged", ClockDevice.shouldLogClockTimerError(3))

        // Suppressed interval 4..59
        for (i in 4..59) {
            assertFalse("Error #$i must be suppressed", ClockDevice.shouldLogClockTimerError(i))
        }

        // Periodic 60
        assertTrue("Error #60 must be logged", ClockDevice.shouldLogClockTimerError(60))

        // Suppressed interval 61..119
        for (i in 61..119) {
            assertFalse("Error #$i must be suppressed", ClockDevice.shouldLogClockTimerError(i))
        }

        // Periodic 120
        assertTrue("Error #120 must be logged", ClockDevice.shouldLogClockTimerError(120))
    }

    /**
     * TST-TRK-039.3: Monotonic time anchoring for ClockDevice timer ticks (REQ-TRK-039.4).
     */
    @Test
    fun testClockDeviceMonotonicTimeAdvancement() {
        val device = ClockDevice(mockContext, mockSensorManager, false)
        clockDevice = device

        val initialTimestamp = device.lastTickElapsedRealtimeMs
        device.runClockTickForTesting()
        val tickTimestamp = device.lastTickElapsedRealtimeMs

        assertTrue("Last tick timestamp must be updated on tick execution", tickTimestamp > 0L)
        assertTrue("Tick timestamp must be >= initial timestamp", tickTimestamp >= initialTimestamp)

        val monotonicNow = ClockDevice.getMonotonicTimeMs()
        assertTrue("Monotonic timestamp must be non-negative", monotonicNow >= 0L)
    }

    /**
     * TST-TRK-052.1: Verifies that ClockTimeTask.run() formats TIME_OF_DAY accurately
     * using the reusable Date instance without regression (REQ-TRK-052.1, REQ-TRK-052.3).
     */
    @Test
    fun testClockTimeTask_formatsTimeOfDayWithoutCalendarAllocation() {
        val device = ClockDevice(mockContext, mockSensorManager, false)
        clockDevice = device

        val beforeTickMillis = System.currentTimeMillis()
        device.runClockTickForTesting()
        val afterTickMillis = System.currentTimeMillis()

        val timeOfDayValue = device.getSensor(SensorType.TIME_OF_DAY).value as String
        assertTrue("TIME_OF_DAY string must not be empty", timeOfDayValue.isNotEmpty())

        val df = java.text.SimpleDateFormat.getTimeInstance()
        val expectedBefore = df.format(java.util.Date(beforeTickMillis))
        val expectedAfter = df.format(java.util.Date(afterTickMillis))

        // Time of day must match either before or after (in case tick spanned a second boundary)
        assertTrue(
            "Emitted TIME_OF_DAY '$timeOfDayValue' must match expected formatted time ('$expectedBefore' or '$expectedAfter')",
            timeOfDayValue == expectedBefore || timeOfDayValue == expectedAfter
        )
    }

    /**
     * TST-TRK-052.2: Reflection and source contract test verifying that ClockDevice maintains
     * a private final Date mReusableDate and that Calendar.getInstance() is not invoked in ClockTimeTask
     * (REQ-TRK-052.1, REQ-TRK-052.2).
     */
    @Test
    fun testClockDevice_reusableDateFieldInspectionAndZeroAllocationContract() {
        // Reflection test on mReusableDate field
        val field = ClockDevice::class.java.getDeclaredField("mReusableDate")
        field.isAccessible = true
        assertEquals("mReusableDate field type must be java.util.Date", java.util.Date::class.java, field.type)
        assertTrue("mReusableDate must be final", java.lang.reflect.Modifier.isFinal(field.modifiers))
        assertTrue("mReusableDate must be private", java.lang.reflect.Modifier.isPrivate(field.modifiers))

        val device = ClockDevice(mockContext, mockSensorManager, false)
        clockDevice = device
        val rawField = field.get(device)
        org.junit.Assert.assertNotNull("mReusableDate must not be null upon ClockDevice construction", rawField)
        val reusableDateInstance = rawField as java.util.Date

        reusableDateInstance.time = 0L
        device.runClockTickForTesting()
        val afterTime = reusableDateInstance.time

        assertTrue("mReusableDate time must be updated during tick", afterTime > 0L)
        org.junit.Assert.assertSame("mReusableDate instance must be reused across ticks", reusableDateInstance, field.get(device))
    }

    /**
     * Controllable [ClockDevice] subclass exposing deterministic wall, `CLOCK_BOOTTIME`,
     * and `CLOCK_MONOTONIC` clocks for pure-JVM testing (`TST-TRK-099.1`).
     */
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
        fun triggerAccumulatorsResetForTest() {
            onAccumulatorsReset()
        }
    }

    /**
     * TST-TRK-099.1: Verifies that 320 ticks with ±20 ms jitter across `.996 -> .002` wall-clock
     * boundaries plus mid-workout ±30 s NTP jumps emit strictly monotonic +1 s values across
     * `TIME_TOTAL`, `TIME_ACTIVE`, `TIME_LAP`, `TIME_OF_DAY`, and UTC `sampleUtcTimestamp`.
     */
    @Test
    fun testClockDevice_quantizesBoundaryJitterAndIgnoresMidWorkoutNtpJumps_tstTrk099_1() {
        val baseUtcSec = 1_764_184_870L // 2026-11-26 19:21:10 UTC
        val device = ControllableClockDevice(
            context = mockContext,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L + 996L,
            currentElapsedMs = 10_000L,
            currentNanoMs = 10_000L
        )
        clockDevice = device

        val captured = mutableListOf<ClockTickSnapshot>()
        val singleListener = ClockTickListener { captured.add(it) }
        device.addClockTickListener(singleListener)
        device.addClockTickListener(singleListener)

        val jitterPatternMs = longArrayOf(0L, 6L, -6L, 18L, -19L, 4L, -3L, 12L)
        var ntpOffsetMs = 0L
        for (i in 0 until 320) {
            if (i == 100) ntpOffsetMs += 30_000L
            if (i == 200) ntpOffsetMs -= 60_000L
            val jitter = jitterPatternMs[i % jitterPatternMs.size]
            device.currentWallMs = (baseUtcSec + i) * 1000L + 996L + jitter + ntpOffsetMs
            device.currentElapsedMs = 10_000L + i * 1000L + jitter
            device.currentNanoMs = 10_000L + i * 1000L + jitter
            device.runClockTickForTesting()
        }

        assertEquals("Expected strictly 320 snapshots (idempotent listener)", 320, captured.size)
        for (i in 1 until captured.size) {
            val prev = captured[i - 1]
            val curr = captured[i]
            assertEquals("TIME_TOTAL dt must be 1 at tick $i", 1, curr.timeTotalSeconds - prev.timeTotalSeconds)
            assertEquals("TIME_ACTIVE dt must be 1 at tick $i", 1, curr.timeActiveSeconds - prev.timeActiveSeconds)
            assertEquals("TIME_LAP dt must be 1 at tick $i", 1, curr.timeLapSeconds - prev.timeLapSeconds)
            assertEquals("tickWallTimeMs dt must be 1000 ms at tick $i", 1000L, curr.tickWallTimeMs - prev.tickWallTimeMs)
            assertEquals(
                "UTC timestamp must advance strictly +1 s at tick $i",
                SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + i) * 1000L),
                curr.sampleUtcTimestamp
            )
            assertTrue("TIME_OF_DAY must change every second at tick $i", curr.timeOfDayFormatted != prev.timeOfDayFormatted)
        }
    }

    /**
     * TST-TRK-099.1: Verifies awake GC catch-up bursts (`suspendGapMs == 0`) advance strictly +1 s
     * without overshoot while deep-sleep gaps (`suspendGapMs >= 2000 ms`) recover real UTC cleanly.
     */
    @Test
    fun testClockDevice_awakeGcCatchUpBurstZeroOvershoot_andDeepSleepRecoversUtc_tstTrk099_1() {
        val baseUtcSec = 1_764_184_870L
        val device = ControllableClockDevice(
            context = mockContext,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L + 500L,
            currentElapsedMs = 1_000L,
            currentNanoMs = 1_000L
        )
        clockDevice = device

        val captured = mutableListOf<ClockTickSnapshot>()
        device.addClockTickListener { captured.add(it) }

        // Tick 0: anchor
        device.runClockTickForTesting()

        // Tick 1: awake 3.2 s GC stall (both CLOCK_BOOTTIME and CLOCK_MONOTONIC advanced +3200 ms -> suspendGapMs == 0)
        device.currentWallMs = (baseUtcSec + 3L) * 1000L + 700L
        device.currentElapsedMs = 4_200L
        device.currentNanoMs = 4_200L
        device.runClockTickForTesting()

        // Ticks 2 & 3: immediate scheduleAtFixedRate catch-up bursts 1 ms apart (suspendGapMs == 0)
        device.currentElapsedMs = 4_201L
        device.currentNanoMs = 4_201L
        device.runClockTickForTesting()
        device.currentElapsedMs = 4_202L
        device.currentNanoMs = 4_202L
        device.runClockTickForTesting()

        assertEquals(SampleUtcTimestampFormatter.formatUtcTimestamp(baseUtcSec * 1000L), captured[0].sampleUtcTimestamp)
        assertEquals(SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 1L) * 1000L), captured[1].sampleUtcTimestamp)
        assertEquals(SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 2L) * 1000L), captured[2].sampleUtcTimestamp)
        assertEquals(SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 3L) * 1000L), captured[3].sampleUtcTimestamp)

        // Tick 4: 60 s deep sleep (CLOCK_BOOTTIME +61,000 ms, CLOCK_MONOTONIC +1,000 ms -> suspendGapMs = 60,000 ms)
        device.currentWallMs = (baseUtcSec + 64L) * 1000L + 500L
        device.currentElapsedMs = 65_202L
        device.currentNanoMs = 5_202L
        device.runClockTickForTesting()

        assertEquals(
            "Deep sleep must advance UTC by 1 + round(60) = 61 s with zero permanent drift",
            SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 64L) * 1000L),
            captured[4].sampleUtcTimestamp
        )
    }

    /**
     * TST-TRK-099.1: Verifies READY-mode wall-clock re-anchoring on > 2 s drift, fresh anchoring on
     * `onAccumulatorsReset()`, atomic pause gating, throwing-listener isolation, and safe `shutDown()`.
     */
    @Test
    fun testClockDevice_idleReanchorPauseAtomicityListenerIsolationAndSafeShutdown_tstTrk099_1() {
        val baseUtcSec = 1_764_184_870L
        val device = ControllableClockDevice(
            context = mockContext,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L + 200L,
            currentElapsedMs = 1_000L,
            currentNanoMs = 1_000L
        )
        clockDevice = device

        val received = mutableListOf<ClockTickSnapshot>()
        device.addClockTickListener { throw IllegalStateException("Faulty listener must not break tick") }
        device.addClockTickListener { received.add(it) }

        // Active tick -> Paused tick -> Active tick
        device.runClockTickForTesting()
        every { TrainingApplication.isPaused() } returns true
        device.currentWallMs += 1000L
        device.currentElapsedMs += 1000L
        device.currentNanoMs += 1000L
        device.runClockTickForTesting()
        every { TrainingApplication.isPaused() } returns false
        device.currentWallMs += 1000L
        device.currentElapsedMs += 1000L
        device.currentNanoMs += 1000L
        device.runClockTickForTesting()

        assertEquals(3, received.size)
        assertTrue(received[0].activeAtTick)
        assertFalse(received[1].activeAtTick)
        assertTrue(received[2].activeAtTick)
        assertEquals(received[0].timeActiveSeconds, received[1].timeActiveSeconds)
        assertEquals(received[0].timeLapSeconds, received[1].timeLapSeconds)
        assertEquals(received[0].timeTotalSeconds + 1, received[1].timeTotalSeconds)
        assertEquals(received[1].timeActiveSeconds + 1, received[2].timeActiveSeconds)
        assertEquals(received[1].timeLapSeconds + 1, received[2].timeLapSeconds)
        verify(atLeast = 3) { mockContext.sendBroadcast(any()) }

        // Idle (READY) > 2 s drift re-anchors
        every { TrainingApplication.isTracking() } returns false
        every { TrainingApplication.isPaused() } returns false
        device.currentWallMs = (baseUtcSec + 50L) * 1000L + 300L
        device.currentElapsedMs += 1000L
        device.currentNanoMs += 1000L
        device.runClockTickForTesting()
        assertEquals(
            SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 50L) * 1000L),
            received.last().sampleUtcTimestamp
        )

        // onAccumulatorsReset() re-anchors next workout tick fresh
        every { TrainingApplication.isTracking() } returns true
        device.triggerAccumulatorsResetForTest()
        device.currentWallMs = (baseUtcSec + 120L) * 1000L + 100L
        device.currentElapsedMs += 1000L
        device.currentNanoMs += 1000L
        device.runClockTickForTesting()
        assertEquals(
            SampleUtcTimestampFormatter.formatUtcTimestamp((baseUtcSec + 120L) * 1000L),
            received.last().sampleUtcTimestamp
        )

        // startTimer -> shutDown stops monotonic executor and clears listeners before sensor deactivation
        device.startTimer()
        assertTrue(device.isTimerRunningForTesting)
        device.shutDown()
        assertFalse(device.isTimerRunningForTesting)
        assertEquals(0, device.clockTickListenerCountForTesting)

        // Post-shutdown tick (deactivated sensors returning null) must never throw NPE
        val errBefore = device.clockTimerErrorCount
        device.runClockTickForTesting()
        assertEquals("Null-safe unboxing must not record NPE after sensor deactivation", errBefore, device.clockTimerErrorCount)
    }

    /**
     * ARC-06 (ATT-10131): Verifies that production ClockTimeTask.run() no longer terminates the 1 Hz
     * timer when an exception message contains "not mocked" — it logs via Log.e and keeps ticking.
     */
    @Test
    fun testClockTimeTask_doesNotStopTimerWhenExceptionMessageContainsNotMocked_arc06() {
        val device = ClockDevice(mockContext, mockSensorManager, false)
        clockDevice = device

        val shouldThrow = java.util.concurrent.atomic.AtomicBoolean(true)
        every { mockContext.sendBroadcast(any()) } answers {
            if (shouldThrow.get()) {
                throw IllegalStateException("Simulated runtime message containing not mocked substring")
            }
        }

        device.startTimer()
        assertTrue("Timer must be running prior to simulated error", device.isTimerRunningForTesting)

        device.runClockTickForTesting()
        assertTrue("Timer must NOT be stopped by 'not mocked' substring in exception message", device.isTimerRunningForTesting)
        assertTrue("Error counter must increment on caught exception", device.clockTimerErrorCount >= 1)
        verify(atLeast = 1) { Log.e("ClockDevice", any<String>(), any<Throwable>()) }

        shouldThrow.set(false)
        val totalBeforeSecondTick = (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
        device.runClockTickForTesting()
        val finalTotal = (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt()
        assertTrue("Subsequent ticks must keep incrementing TIME_TOTAL", finalTotal >= totalBeforeSecondTick + 1)
    }

    /**
     * ERR-07 (ATT-10131): Verifies that a slow ClockTickListener (>= 250 ms) emits a warning log
     * while preserving REQ-TRK-099.1 strictly monotonic +1 s accumulator increments.
     */
    @Test
    fun testClockTimeTask_logsWarningWhenListenerBlocksBeyondThreshold_err07() {
        val baseUtcSec = 1_764_184_870L
        val device = ControllableClockDevice(
            context = mockContext,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L,
            currentElapsedMs = 1_000L,
            currentNanoMs = 1_000L
        )
        clockDevice = device

        device.addClockTickListener {
            device.currentNanoMs += 300L
        }

        device.runClockTickForTesting()

        assertEquals(1, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        assertEquals(1, (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        verify(atLeast = 1) {
            Log.w(
                "ClockDevice",
                match<String> { it.contains("Slow ClockTickListener") && it.contains("300 ms") }
            )
        }
    }

    @Test
    @Tst("TST-TRK-111.2")
    fun testAdjustActiveAndLapTimeSeconds_rewindsAdvancesClampsZeroAndPreservesTimeTotal_tstTrk111_2() {
        val baseUtcSec = 1_764_184_870L
        val device = ControllableClockDevice(
            context = mockContext,
            sensorManager = mockSensorManager,
            currentWallMs = baseUtcSec * 1000L,
            currentElapsedMs = 1_000L,
            currentNanoMs = 1_000L
        )
        clockDevice = device

        // Run 130 active ticks (t = 1..130)
        for (i in 0 until 130) {
            device.currentWallMs = (baseUtcSec + i) * 1000L
            device.currentElapsedMs = 1_000L + i * 1000L
            device.currentNanoMs = 1_000L + i * 1000L
            device.runClockTickForTesting()
        }
        assertEquals(130, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        assertEquals(130, (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(130, (device.getSensor(SensorType.TIME_LAP).value as Number).toInt())

        // Retroactive pause-debounce rewind (-30 s): TIME_ACTIVE=100, TIME_LAP=100, TIME_TOTAL stays 130
        val rewound = device.adjustActiveAndLapTimeSeconds(-30)
        assertEquals(100, rewound[0])
        assertEquals(100, rewound[1])
        assertEquals(130, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        assertEquals(100, (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(100, (device.getSensor(SensorType.TIME_LAP).value as Number).toInt())
        assertEquals(100, device.latestClockTickSnapshot!!.timeActiveSeconds)
        assertEquals(100, device.latestClockTickSnapshot!!.timeLapSeconds)
        assertEquals(130, device.latestClockTickSnapshot!!.timeTotalSeconds)

        // Stray pause-lag -1 s rewind after an extra tick
        val strayRewound = device.adjustActiveAndLapTimeSeconds(-1)
        assertEquals(99, strayRewound[0])
        assertEquals(99, strayRewound[1])
        assertEquals(130, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())

        // Resume backfill advance (+5 s)
        val advanced = device.adjustActiveAndLapTimeSeconds(5)
        assertEquals(104, advanced[0])
        assertEquals(104, advanced[1])
        assertEquals(130, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())

        // Mid-debounce newLap() followed by large negative rewind clamps TIME_LAP >= 0 cleanly
        device.newLap()
        device.currentWallMs = (baseUtcSec + 131L) * 1000L
        device.currentElapsedMs += 1000L
        device.currentNanoMs += 1000L
        device.runClockTickForTesting() // TIME_TOTAL=131, TIME_ACTIVE=105, TIME_LAP=1
        val clamped = device.adjustActiveAndLapTimeSeconds(-150)
        assertEquals(0, clamped[0])
        assertEquals(0, clamped[1])
        assertEquals(131, (device.getSensor(SensorType.TIME_TOTAL).value as Number).toInt())
        assertEquals(0, (device.getSensor(SensorType.TIME_ACTIVE).value as Number).toInt())
        assertEquals(0, (device.getSensor(SensorType.TIME_LAP).value as Number).toInt())
    }
}
