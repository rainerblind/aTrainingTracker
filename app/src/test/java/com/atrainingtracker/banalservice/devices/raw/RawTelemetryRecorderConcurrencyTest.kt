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
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawSidecarRecovery
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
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
        RadarRawTelemetryRecorder.stopActiveSession()
    }

    @After
    fun tearDown() {
        SmartphoneRawTelemetryRecorder.stopActiveSession()
        SmartphoneRawTelemetryRecorder.setEnabledOverrideForTest(null)
        PolarRawTelemetryRecorder.stopActiveSession()
        RadarRawTelemetryRecorder.stopActiveSession()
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

    @Test
    @Tst("TST-TRK-109.1")
    fun testDetachForAsyncFinalization_zeroDroppedFramesAndImmediateCrossSessionIsolation_tstTrk109_1() {
        val fileA = "workout_detach_A"
        val fileB = "workout_detach_B"

        val polarA = PolarRawTelemetryRecorder.startActiveSession(mockContext, fileA, 1_700_000_000_000L, 1)
        val phoneA = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, fileA, 1L, 0)
        val radarA = RadarRawTelemetryRecorder.startActiveSession(mockContext, fileA, 1_700_000_000_000L)
        assertNotNull(polarA)
        assertNotNull(phoneA)
        assertNotNull(radarA)

        for (i in 1..50) {
            polarA!!.onHrSample("H10-A", 140 + (i % 10), 1_000_000_000L + i * 1_000_000L)
            phoneA!!.record(
                PhoneRawTelemetryRow(
                    1_000_000_000L + i * 1_000_000L,
                    1_700_000_000_000L + i,
                    PhoneRawChannel.STEP,
                    i.toDouble()
                )
            )
            radarA!!.recordFrame(
                elapsedRealtimeNs = 1_000_000_000L + i * 1_000_000L,
                epochMs = 1_700_000_000_000L + i,
                protocol = RadarRawProtocol.ANT_PLUS,
                sourceId = "RADAR-A",
                payload = byteArrayOf(0x01, 0x02),
                targets = emptyList()
            )
        }

        // Non-blocking detach releases all active slots immediately
        val batchA = RawSidecarFinalizationBatch.detachAllActiveSessions()
        assertFalse("Batch must contain all 3 detached sidecar handles", batchA.isEmpty)
        assertEquals(3, batchA.handles.size)
        assertTrue(PolarRawTelemetryRecorder.getActiveRecorder() == null)
        assertFalse(SmartphoneRawTelemetryRecorder.isRecordingActive())
        assertFalse(RadarRawTelemetryRecorder.isRecordingActive())

        // Immediate concurrent workout B with a different fileBaseName starts without blocking or contamination
        val polarB = PolarRawTelemetryRecorder.startActiveSession(mockContext, fileB, 1_700_001_000_000L, 2)
        val phoneB = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, fileB, 2L, 1)
        val radarB = RadarRawTelemetryRecorder.startActiveSession(mockContext, fileB, 1_700_001_000_000L)
        assertNotNull(polarB)
        assertNotNull(phoneB)
        assertNotNull(radarB)
        polarB!!.onHrSample("H10-B", 188, 2_000_000_000L)
        phoneB!!.record(PhoneRawTelemetryRow(2_000_000_000L, 1_700_001_000_100L, PhoneRawChannel.BARO, 1013.25))
        radarB!!.recordFrame(
            elapsedRealtimeNs = 2_000_000_000L,
            epochMs = 1_700_001_000_100L,
            protocol = RadarRawProtocol.BLE_V2,
            sourceId = "RADAR-B",
            payload = byteArrayOf(0xAA.toByte(), 0xBB.toByte()),
            targets = emptyList()
        )

        val finalizedA = runBlocking { batchA.awaitAll() }
        assertTrue("Detached batch A must finalize cleanly", finalizedA)
        assertFalse(RawSensorSidecarFiles.isAnySessionActiveOrDraining(fileA))
        assertEquals(0L, polarA!!.getDroppedFrameCount())
        assertEquals(0L, phoneA!!.getDroppedFrameCount())
        assertEquals(0L, radarA!!.getDroppedFrameCount())

        val batchB = RawSidecarFinalizationBatch.detachAllActiveSessions()
        assertTrue("Detached batch B must finalize cleanly", runBlocking { batchB.awaitAll() })
        assertFalse(RawSensorSidecarFiles.isAnySessionActiveOrDraining(fileB))

        // Verify zero cross-session contamination between A and B
        val polarTextA = GZIPInputStream(PolarRawTelemetryRecorder.getSidecarFile(mockContext, fileA).inputStream())
            .bufferedReader().use { it.readText() }
        val polarTextB = GZIPInputStream(PolarRawTelemetryRecorder.getSidecarFile(mockContext, fileB).inputStream())
            .bufferedReader().use { it.readText() }
        assertTrue(polarTextA.contains("H10-A"))
        assertFalse("Workout A Polar sidecar must not contain B samples", polarTextA.contains("H10-B"))
        assertTrue(polarTextB.contains("H10-B"))
        assertFalse("Workout B Polar sidecar must not contain A samples", polarTextB.contains("H10-A"))

        val phoneTextA = GZIPInputStream(SmartphoneRawTelemetryRecorder.getSidecarFile(mockContext, fileA)!!.inputStream())
            .bufferedReader().use { it.readText() }
        val phoneTextB = GZIPInputStream(SmartphoneRawTelemetryRecorder.getSidecarFile(mockContext, fileB)!!.inputStream())
            .bufferedReader().use { it.readText() }
        assertTrue(phoneTextA.contains("STEP"))
        assertFalse(phoneTextA.contains("1013.25"))
        assertTrue(phoneTextB.contains("1013.25"))
        assertFalse(phoneTextB.contains("STEP"))

        val radarTextA = GZIPInputStream(RadarRawTelemetryRecorder.getSidecarFile(mockContext, fileA)!!.inputStream())
            .bufferedReader().use { it.readText() }
        val radarTextB = GZIPInputStream(RadarRawTelemetryRecorder.getSidecarFile(mockContext, fileB)!!.inputStream())
            .bufferedReader().use { it.readText() }
        assertTrue(radarTextA.contains("RADAR-A"))
        assertFalse(radarTextA.contains("RADAR-B"))
        assertTrue(radarTextB.contains("RADAR-B"))
        assertFalse(radarTextB.contains("RADAR-A"))
    }

    @Test
    @Tst("TST-TRK-109.2")
    fun testActiveOrDrainingGuards_protectTmpFromSalvageAndPruner_tstTrk109_2() {
        val fileBaseName = "guarded_active_2026_12_19"
        val polarRec = PolarRawTelemetryRecorder.startActiveSession(mockContext, fileBaseName, 1_700_000_000_000L, 1)
        val phoneRec = SmartphoneRawTelemetryRecorder.startActiveSession(mockContext, fileBaseName, 1L, 0)
        assertNotNull(polarRec)
        assertNotNull(phoneRec)
        polarRec!!.onHrSample("H10-GUARD", 150, 1_000_000_000L)
        phoneRec!!.record(PhoneRawTelemetryRow(1_000_000_000L, 1_700_000_000_100L, PhoneRawChannel.STEP, 1.0))

        assertTrue(PolarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName))
        assertTrue(SmartphoneRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName))
        assertTrue(RawSensorSidecarFiles.isAnySessionActiveOrDraining(fileBaseName))

        // Salvage utilities MUST skip active/draining sessions
        assertFalse(
            "Polar salvage must skip active/draining fileBaseName",
            PolarRawSidecarRecovery.recoverAbandonedTmpToFinal(mockContext, fileBaseName)
        )
        assertFalse(
            "Phone salvage must skip active/draining fileBaseName",
            PhoneRawSidecarRecovery.recoverAbandonedTmpToFinal(mockContext, fileBaseName)
        )

        // Retention pruner MUST skip active/draining files even if nowMs is far in the future
        val farFutureMs = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(365)
        val deletedWhileActive = PolarRawTelemetryPruner.pruneExpiredSidecars(mockContext, nowEpochMs = farFutureMs)
        assertEquals("Pruner must not delete active/draining sidecar files", 0, deletedWhileActive)

        val batch = RawSidecarFinalizationBatch.detachAllActiveSessions()
        assertTrue(runBlocking { batch.awaitAll() })
        assertFalse(RawSensorSidecarFiles.isAnySessionActiveOrDraining(fileBaseName))
        assertTrue(PolarRawTelemetryRecorder.getSidecarFile(mockContext, fileBaseName).exists())
        assertTrue(SmartphoneRawTelemetryRecorder.getSidecarFile(mockContext, fileBaseName)!!.exists())
    }

    @Test
    @Tst("TST-TRK-109.1")
    fun testFromWriteJob_completesHandleUnconditionallyWhenOnCompleteThrows_tstTrk109_1() {
        val job = kotlinx.coroutines.Job()
        val handle = DetachedRawSidecarHandle.fromWriteJob(
            family = "POLAR",
            fileBaseName = "throwing_cleanup",
            writeJob = job,
            onComplete = { throw IllegalStateException("Simulated cleanup throw") },
            forceCancelOnTimeout = {}
        )
        assertFalse(handle.isCompleted)
        job.complete()
        assertTrue("Handle completion must finish even when onComplete throws", handle.isCompleted)
        assertTrue("awaitFinalization must not hang when onComplete throws", runBlocking { handle.awaitFinalization(1_000L) })
    }
}
