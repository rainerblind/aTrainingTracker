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

package com.atrainingtracker.banalservice.devices.raw

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawMetadata
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream

/**
 * Verifies lock-free outside-lock stop draining, same-file drain barriers, live-sidecar
 * preservation against `recordOfflineExercise` (`ATT-10008`), and atomic file replacement
 * (`REQ-SET-147.3`, `TST-SET-147.3`, `ATT-10115`).
 */
class RawTelemetryRecorderConcurrencyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(any()) } returns true
        every { SettingsDataStoreJavaHelper.getRawSensorRetentionPolicy(any()) } returns RawSensorRetentionPolicy.DAYS_7

        mockkObject(PolarOnlineStreamingBridge)
        every { PolarOnlineStreamingBridge.attachActiveRecorder(any()) } returns Unit
        every { PolarOnlineStreamingBridge.detachActiveRecorder(any()) } returns Unit

        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns tempFolder.root
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns null

        SmartphoneRawTelemetryRecorder.stopActiveSession()
        SmartphoneRawTelemetryRecorder.setEnabledOverrideForTest(true)
        PolarRawTelemetryRecorder.stopActiveSession()
    }

    @After
    fun tearDown() {
        SmartphoneRawTelemetryRecorder.stopActiveSession()
        SmartphoneRawTelemetryRecorder.setEnabledOverrideForTest(null)
        PolarRawTelemetryRecorder.stopActiveSession()
        unmockkAll()
    }

    @Test
    @Tst("TST-SET-147.3")
    fun testRawSidecarAtomicFileMover_replacesTargetAndPreservesExistingOnFailure() {
        val target = File(tempFolder.root, "ride_1.raw.csv.gz")
        target.writeText("OLD_GOOD_ARCHIVE")

        // 1. Failure (missing temp file) must preserve existing target archive intact
        val missingTemp = File(tempFolder.root, "nonexistent.tmp")
        assertFalse(RawSidecarAtomicFileMover.moveAtomically(missingTemp, target))
        assertTrue(target.exists())
        assertEquals("OLD_GOOD_ARCHIVE", target.readText())

        // 2. Success replaces target atomically and removes temp file
        val validTemp = File(tempFolder.root, "ride_1.raw.csv.gz.tmp")
        validTemp.writeText("NEW_ATOMIC_ARCHIVE")
        assertTrue(RawSidecarAtomicFileMover.moveAtomically(validTemp, target))
        assertFalse(validTemp.exists())
        assertEquals("NEW_ATOMIC_ARCHIVE", target.readText())
    }

    @Test
    @Tst("TST-SET-147.3")
    fun testSmartphoneRawTelemetryRecorder_sameFileAndCrossFileTransitionsProduceValidGzip() {
        val recA = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, "workout_A", 1L, 0)
        assertNotNull(recA)
        recA!!.record(
            PhoneRawTelemetryRow(
                1_000_000_000L, 1_700_000_000_000L, PhoneRawChannel.GNSS, 48.77, 9.18, 250.0
            )
        )

        // Transitioning to a different fileBaseName stops A cleanly and activates B
        val recB = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, "workout_B", 1L, 0)
        assertNotNull(recB)
        assertTrue(SmartphoneRawTelemetryRecorder.isRecordingActive())

        // Same-file restart (stop + immediate start for workout_B) waits for drain cleanly without .tmp clobber
        val recB2 = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, "workout_B", 2L, 1)
        assertNotNull(recB2)
        SmartphoneRawTelemetryRecorder.stopActiveSession()
        assertFalse(SmartphoneRawTelemetryRecorder.isRecordingActive())

        val fileA = SmartphoneRawTelemetryRecorder.getSidecarFile(mockContext, "workout_A")!!
        val fileB = SmartphoneRawTelemetryRecorder.getSidecarFile(mockContext, "workout_B")!!
        assertTrue("workout_A sidecar must exist", fileA.exists() && fileA.length() > 0L)
        assertTrue("workout_B sidecar must exist", fileB.exists() && fileB.length() > 0L)
        val textA = GZIPInputStream(fileA.inputStream()).bufferedReader().use { it.readText() }
        val textB = GZIPInputStream(fileB.inputStream()).bufferedReader().use { it.readText() }
        assertTrue(textA.contains("GNSS"))
        assertTrue(textB.contains("STATE"))
    }

    @Test
    @Tst("TST-SET-147.3")
    fun testPolarRawTelemetryRecorder_activeAndDrainingLiveSessionPreservedAgainstOfflineOverwrite() {
        val fileBaseName = "polar_live_2026_12_09"
        val rec = PolarRawTelemetryRecorder.startActiveSession(mockContext, fileBaseName, 1_700_000_000_000L, 1)
        assertNotNull(rec)
        rec!!.onHrSample("H10-TEST", 145, 1_000_000_000L)

        // While active, offline sync MUST NOT overwrite the live session
        val wroteWhileActive = PolarRawTelemetryRecorder.recordOfflineExercise(
            mockContext, fileBaseName, "Polar H10", 1_700_000_000_000L, listOf(120, 121, 122)
        )
        assertFalse("Offline sync must not overwrite active live Polar sidecar", wroteWhileActive)

        // Concurrent stop + offline sync race must never clobber the finalized live archive
        val stopStarted = CountDownLatch(1)
        val offlineResult = AtomicBoolean(true)
        val stopper = Thread {
            stopStarted.countDown()
            PolarRawTelemetryRecorder.stopActiveSession()
        }
        stopper.start()
        assertTrue(stopStarted.await(2, TimeUnit.SECONDS))
        offlineResult.set(
            PolarRawTelemetryRecorder.recordOfflineExercise(
                mockContext, fileBaseName, "Polar H10", 1_700_000_000_000L, listOf(110, 111, 112)
            )
        )
        stopper.join(5000L)

        assertFalse("Offline sync must not overwrite draining or finalized live Polar sidecar", offlineResult.get())
        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(mockContext, fileBaseName)
        assertTrue(sidecar.exists() && sidecar.length() > 0L)
        val content = GZIPInputStream(sidecar.inputStream()).bufferedReader().use { it.readText() }
        assertTrue("Live HR sample 145 must be preserved", content.contains("145"))
        assertFalse("Offline samples must not overwrite live archive", content.contains(",110,"))
    }

    @Test
    @Tst("TST-SET-147.3")
    fun testPolarRawTelemetryRecorder_stopFinalizesValidGzipAtomically() {
        val fileBaseName = "polar_direct_stop"
        val rec = PolarRawTelemetryRecorder(
            context = mockContext,
            fileBaseName = fileBaseName,
            sessionStartTimeMs = 1_700_000_000_000L,
            metadata = PolarRawMetadata(schemaVersion = 2, appVersion = "5.0.0", streamMode = "LIVE", sportId = 1)
        )
        rec.start()
        rec.onHrSample("H10-TEST", 152, 1_000_000_000L)
        rec.stop()

        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(mockContext, fileBaseName)
        assertTrue(sidecar.exists())
        val text = GZIPInputStream(sidecar.inputStream()).bufferedReader().use { it.readText() }
        assertTrue(text.contains("152"))
    }
}
