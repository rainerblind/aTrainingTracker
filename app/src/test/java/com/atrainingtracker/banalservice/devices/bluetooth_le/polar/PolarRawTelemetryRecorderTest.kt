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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.model.PolarAccelerometerData
import com.polar.sdk.api.model.PolarDeviceInfo
import com.polar.sdk.api.model.PolarHrData
import com.polar.sdk.api.model.PolarSensorSetting
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Unit verification for Polar raw telemetry streaming GZIP recorder (TST-SET-119.1 / REQ-SET-117.1).
 */
@RunWith(RobolectricTestRunner::class)
class PolarRawTelemetryRecorderTest {

    private lateinit var context: Context
    private val testBaseFileName = "2026-11-16_143000"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupFiles()
    }

    @After
    fun tearDown() {
        PolarRawTelemetryRecorder.stopActiveSession()
        cleanupFiles()
    }

    private fun cleanupFiles() {
        val target = PolarRawTelemetryRecorder.getSidecarFile(context, testBaseFileName)
        val tmp = File(PolarRawTelemetryRecorder.getRawSensorDir(context), "$testBaseFileName.polar_raw.csv.gz.tmp")
        if (target.exists()) target.delete()
        if (tmp.exists()) tmp.delete()
    }

    // TST-SET-119.1
    @Test
    fun emptyRecordingSession_discardsFile_leavingZeroOrphans() {
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = System.currentTimeMillis()
        )
        recorder.start()
        recorder.stop()

        assertFalse(
            "Sidecar file must NOT exist for empty session",
            recorder.targetFile.exists()
        )
        assertFalse(
            "Temporary file must be deleted for empty session",
            recorder.tempFile.exists()
        )
    }

    // TST-SET-119.1
    @Test
    fun streamingSession_recordsMultiChannelFrames_andProducesValidGzipFile() {
        val startTime = System.currentTimeMillis()
        val metadata = PolarRawMetadata(
            sensorModel = "Polar H10 12345678",
            streamMode = "LIVE",
            accRateHz = 200,
            sportId = 1
        )
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = startTime,
            metadata = metadata
        )
        recorder.start()

        // Write ACC frames with hardware monotonic timestamps
        recorder.recordAcc(100_000_000_000L, 12, -45, 980)
        recorder.recordAcc(100_005_000_000L, 14, -40, 985)

        // Write GYRO frame with hardware monotonic timestamp
        recorder.recordGyro(100_010_000_000L, 1.25f, -0.45f, 0.05f)

        // Write HR sample with host epoch timestamp (+1000ms from start)
        recorder.recordHr((startTime + 1000L) * 1_000_000L, 145)

        // Write RR beat event with host epoch timestamp (+1200ms from start)
        val rrEvent = RrBeatEvent(
            beatTimestampMs = startTime + 1200L,
            rrMs = 750.5,
            rawCounter = 1,
            protocol = ProtocolType.BLE
        )
        recorder.onRrBeat(rrEvent)

        recorder.stop()

        assertTrue("Sidecar file must exist after stopping session with frames", recorder.targetFile.exists())
        assertFalse("Temporary file must have been renamed", recorder.tempFile.exists())
        assertTrue("File size must be greater than 0", recorder.targetFile.length() > 0)

        // Verify roundtrip read
        val session = PolarRawTelemetryReader.readFile(recorder.targetFile)
        assertEquals(metadata.sensorModel, session.metadata.sensorModel)
        assertEquals(metadata.streamMode, session.metadata.streamMode)
        assertEquals(metadata.accRateHz, session.metadata.accRateHz)
        assertEquals(5, session.rows.size)

        // ACC verification
        assertEquals(RawTelemetryChannel.ACC, session.rows[0].channel)
        assertEquals(12, session.rows[0].axMg)
        assertEquals(-45, session.rows[0].ayMg)
        assertEquals(980, session.rows[0].azMg)
        assertTrue("ACC elapsedMs must be non-negative", session.rows[0].elapsedMs >= 0L)
        assertEquals(
            "ACC delta elapsedMs must match hardware timestamp delta",
            session.rows[0].elapsedMs + 5L,
            session.rows[1].elapsedMs
        )

        // GYRO verification
        assertEquals(RawTelemetryChannel.GYRO, session.rows[2].channel)
        assertEquals(1.25f, session.rows[2].gxMdps)
        assertTrue("GYRO elapsedMs must be non-negative", session.rows[2].elapsedMs >= 0L)

        // HR verification: host epoch elapsedMs must match session offset exactly
        assertEquals(RawTelemetryChannel.HR, session.rows[3].channel)
        assertEquals(145, session.rows[3].hrBpm)
        assertEquals(1000L, session.rows[3].elapsedMs)

        // RR verification: host epoch elapsedMs must match session offset exactly
        assertEquals(RawTelemetryChannel.RR, session.rows[4].channel)
        assertEquals(750.5, session.rows[4].rrMs!!, 0.1)
        assertEquals(1200L, session.rows[4].elapsedMs)

        // Finding 2 verification: zero clock-domain mixing or multi-year drift
        assertTrue(
            "All channel elapsedMs values must be within realistic session bounds (< 60s)",
            session.rows.all { it.elapsedMs in 0L..60_000L }
        )
    }

    // TST-SET-119.1
    @Test
    fun preConnectedBridge_capturesFramesWhenWorkoutStartsLater() {
        val sensorManager = MySensorManager(context)
        val bridge = PolarOnlineStreamingBridge(
            context = context,
            mySensorManager = sensorManager,
            deviceId = 1L,
            macAddress = "00:22:D0:AA:BB:CC"
        )
        // 1. Simulate device connected BEFORE workout starts (e.g. on Dashboard)
        bridge.getSdkCallbackForTesting().deviceConnected(
            PolarDeviceInfo("H10_PRE_CONNECTED", "00:22:D0:AA:BB:CC", -60, "Polar H10", true)
        )
        // Verify recorder is null at connect time
        assertNull(PolarRawTelemetryRecorder.getActiveRecorder())

        // 2. Later, athlete starts workout session
        val startTime = System.currentTimeMillis()
        val recorder = PolarRawTelemetryRecorder.startActiveSession(
            context = context,
            fileBaseName = testBaseFileName,
            startTimeMs = startTime,
            sportId = 1
        )
        assertNotNull(recorder)

        // 3. Bridge processes frames during workout
        bridge.processAccData(
            PolarAccelerometerData(
                samples = listOf(
                    PolarAccelerometerData.PolarAccelerometerDataSample(50_000_000_000L, 10, 20, 980),
                    PolarAccelerometerData.PolarAccelerometerDataSample(50_005_000_000L, 12, 22, 985)
                )
            )
        )
        bridge.processHrData(
            PolarHrData(
                samples = listOf(
                    PolarHrData.PolarHrSample(140, 140, 0, listOf(800), listOf(800), true, true, true)
                )
            ),
            packetArrivalMs = startTime + 500L
        )

        // 4. Workout ends
        PolarRawTelemetryRecorder.stopActiveSession()
        bridge.shutDown()

        // 5. Verify sidecar was created and contains all frames
        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(context, testBaseFileName)
        assertTrue("Sidecar must exist for pre-connected bridge session", sidecar.exists())

        val session = PolarRawTelemetryReader.readFile(sidecar)
        assertTrue("Must record ACC and HR/RR frames", session.rows.isNotEmpty())
        assertTrue("Must contain ACC frames", session.rows.any { it.channel == RawTelemetryChannel.ACC })
        assertTrue("Must contain HR or RR frames", session.rows.any { it.channel == RawTelemetryChannel.HR || it.channel == RawTelemetryChannel.RR })
    }

    // TST-SET-119.1
    @Test
    fun highVolumeBurst_bufferedWithoutDropping() {
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = System.currentTimeMillis()
        )
        recorder.start()

        val sampleCount = 2000
        for (i in 0 until sampleCount) {
            recorder.recordAcc(1_000_000_000L + (i * 5_000_000L), i, i * 2, 1000)
        }

        recorder.stop()

        val session = PolarRawTelemetryReader.readFile(recorder.targetFile)
        assertEquals(sampleCount, session.rows.size)
    }

    // TST-SET-119.1
    @Test
    fun offlineExerciseSync_persistsSidecarFile() {
        val hrSamples = listOf(750, 745, 760, 755, 740)
        val success = PolarRawTelemetryRecorder.recordOfflineExercise(
            context = context,
            fileBaseName = testBaseFileName,
            sensorModel = "Polar H10 OFFLINE",
            startTimeMs = 1700000000000L,
            hrSamples = hrSamples
        )

        assertTrue(success)
        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(context, testBaseFileName)
        assertTrue(sidecar.exists())

        val session = PolarRawTelemetryReader.readFile(sidecar)
        assertEquals(2, session.metadata.schemaVersion)
        assertEquals("OFFLINE", session.metadata.streamMode)
        assertEquals("Polar H10 OFFLINE", session.metadata.sensorModel)
        assertEquals(5, session.rows.size)
        assertEquals("Polar H10 OFFLINE", session.rows[0].deviceId)
        assertEquals(750.0, session.rows[0].rrMs!!, 0.1)
        assertEquals(80, session.rows[0].hrBpm) // 60,000 / 750 = 80 bpm
    }

    // TST-CON-050.4
    @Test
    fun activeWorkoutRecorder_attachesWhenReplacementBridgeConnectsViaSessionOpen_andPersistsSidecar() {
        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        val startTime = System.currentTimeMillis()
        val recorder = PolarRawTelemetryRecorder.startActiveSession(
            context = context,
            fileBaseName = testBaseFileName,
            startTimeMs = startTime,
            sportId = 1
        )
        assertNotNull(recorder)

        val mac = "24:AC:AC:24:82:56"
        val mockApi = mockk<PolarBleApi>(relaxed = true)
        val accSetting = PolarSensorSetting(mapOf(PolarSensorSetting.SettingType.SAMPLE_RATE to 52))
        every { mockApi.isFeatureReady(mac, PolarBleApi.PolarBleSdkFeature.FEATURE_HR) } returns true
        every { mockApi.isFeatureReady(mac, PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING) } returns true
        every { mockApi.startHrStreaming(mac) } returns flowOf(
            PolarHrData(listOf(PolarHrData.PolarHrSample(138, 138, 0, listOf(435), listOf(435), true, true, true)))
        )
        coEvery { mockApi.requestStreamSettings(mac, PolarBleApi.PolarDeviceDataType.ACC) } returns accSetting
        every { mockApi.startAccStreaming(mac, any()) } returns flowOf(
            PolarAccelerometerData(
                listOf(PolarAccelerometerData.PolarAccelerometerDataSample(50_000_000_000L, 15, -25, 990))
            )
        )

        val sensorManager = MySensorManager(context)
        val bridge = PolarOnlineStreamingBridge(
            context = context,
            mySensorManager = sensorManager,
            deviceId = 42L,
            macAddress = mac,
            dispatcher = Dispatchers.Unconfined,
            sdkIntProvider = { 34 },
            apiFactory = { _, _ -> mockApi }
        )
        bridge.startSearching()

        PolarRawTelemetryRecorder.stopActiveSession()
        bridge.shutDown()
        sensorManager.shutDown()
        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineCapabilityStore.resetForTesting()

        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(context, testBaseFileName)
        assertTrue("Sidecar file must exist in files/raw_sensor/ after mid-workout bridge handoff", sidecar.exists())
        val session = PolarRawTelemetryReader.readFile(sidecar)
        assertTrue("Sidecar must contain HR/RR frames", session.rows.any { it.channel == RawTelemetryChannel.HR || it.channel == RawTelemetryChannel.RR })
        assertTrue("Sidecar must contain ACC frames", session.rows.any { it.channel == RawTelemetryChannel.ACC })
    }

    // REQ-STB-023.3, REQ-STB-023.4 / TST-STB-023.3
    @Test
    fun testDropOldestBackpressure_onUndeliveredElementCountsDropsAndCancelsScopeOnStop_TST_STB_023_3() {
        val startTime = System.currentTimeMillis()
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = startTime,
            metadata = PolarRawMetadata(sensorModel = "Polar H10", accRateHz = 200)
        )
        assertTrue("Private coroutine scope should start active", recorder.isScopeActiveForTesting())

        // Enqueue > CHANNEL_CAPACITY rows BEFORE starting IO drain so Channel(DROP_OLDEST) evicts oldest rows
        val excess = 250
        val total = PolarRawTelemetryRecorder.CHANNEL_CAPACITY + excess
        for (i in 0 until total) {
            recorder.enqueueRowForBackpressureTest(
                RawTelemetryRow(
                    sensorTimestampNs = (i + 1) * 5_000_000L,
                    elapsedMs = i * 5L,
                    channel = RawTelemetryChannel.ACC,
                    axMg = i,
                    ayMg = -i,
                    azMg = 1000
                )
            )
        }

        assertEquals(
            "onUndeliveredElement must accurately account every DROP_OLDEST evicted row",
            excess.toLong(),
            recorder.getDroppedFrameCount()
        )

        // Start drain and stop -> newest CHANNEL_CAPACITY rows written, scope cancelled cleanly
        recorder.start()
        recorder.stop()

        assertFalse("stop() must cancel private CoroutineScope", recorder.isScopeActiveForTesting())
        assertEquals(PolarRawTelemetryRecorder.CHANNEL_CAPACITY.toLong(), recorder.getRecordedRowCount())

        val sidecar = PolarRawTelemetryRecorder.getSidecarFile(context, testBaseFileName)
        assertTrue(sidecar.exists())
        val parsed = PolarRawTelemetryReader.readFile(sidecar)
        assertEquals(PolarRawTelemetryRecorder.CHANNEL_CAPACITY, parsed.rows.size)
        assertEquals("Oldest retained row must start right after evicted prefix", excess, parsed.rows.first().axMg)
        assertEquals("Newest row must be preserved at tail", total - 1, parsed.rows.last().axMg)
    }

    // REQ-STB-023.4 / TST-STB-023.3
    @Test
    fun testAppendCsvLine_exactParityWithStringFormatAcrossEdgeCases_TST_STB_023_3() {
        val gyroCases = listOf(
            0.0f, -0.0f, 0.004f, -0.004f, 0.005f, -0.005f, 0.006f, -0.006f,
            1.25f, -1.25f, 12.345f, -12.345f, 999.995f, -999.995f,
            Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1e15f
        )
        val rrCases = listOf(
            0.0, -0.0, 0.04, -0.04, 0.05, -0.05, 800.0, 800.05, 800.25, 812.35, -12.45,
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e15
        )
        val sb = StringBuilder(128)
        for (i in gyroCases.indices) {
            val g = gyroCases[i]
            val rr = rrCases[i % rrCases.size]
            val row = RawTelemetryRow(
                sensorTimestampNs = 1_000_000_000L + i,
                elapsedMs = i.toLong(),
                channel = RawTelemetryChannel.GYRO,
                axMg = if (i % 2 == 0) -123 else null,
                ayMg = if (i % 2 == 0) 0 else null,
                azMg = if (i % 2 == 0) 998 else null,
                gxMdps = g,
                gyMdps = -g,
                gzMdps = g * 0.5f,
                hrBpm = if (i % 3 == 0) 142 else null,
                rrMs = rr
            )
            val expected = "${row.sensorTimestampNs},${row.elapsedMs},${row.channel.name}," +
                "${row.axMg ?: ""},${row.ayMg ?: ""},${row.azMg ?: ""}," +
                "${String.format(java.util.Locale.US, "%.2f", row.gxMdps!!)}," +
                "${String.format(java.util.Locale.US, "%.2f", row.gyMdps!!)}," +
                "${String.format(java.util.Locale.US, "%.2f", row.gzMdps!!)}," +
                "${row.hrBpm ?: ""}," +
                String.format(java.util.Locale.US, "%.1f", row.rrMs!!)

            sb.setLength(0)
            row.appendCsvLine(sb)
            assertEquals("appendCsvLine mismatch for gyro=$g rr=$rr", expected, sb.toString())
            assertEquals("toCsvLine mismatch for gyro=$g rr=$rr", expected, row.toCsvLine())
        }
    }

    // REQ-STB-025.2 / TST-STB-025.2: Salvage crash-truncated .polar_raw.csv.gz.tmp (dropping partial tail) and continue stream
    @Test
    fun testResumeOrStartActiveSession_salvagesTruncatedTmpDropsPartialLineAndAppendsPostCrashRows_TST_STB_025_2() {
        val fileBaseName = "crash_recovery_sidecar_2422"
        val rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val tmpFile = File(rawDir, "$fileBaseName${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")

        // 1. Write a valid GZIP buffer with metadata + 50 complete ACC rows + 1 truncated partial row,
        //    then chop trailing bytes to simulate mid-deflate OOM crash without GZIP footer.
        val originalMeta = PolarRawMetadata(sensorModel = "Polar H10", streamMode = "LIVE", accRateHz = 200, sportId = 2)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gzip ->
            val writer = java.io.OutputStreamWriter(gzip, java.nio.charset.StandardCharsets.UTF_8)
            writer.write("# metadata: ${originalMeta.toJsonString()}\n")
            writer.write("${RawTelemetryRow.CSV_HEADER}\n")
            for (i in 1..50) {
                val row = RawTelemetryRow(
                    sensorTimestampNs = 1_760_000_000_000_000_000L + i * 5_000_000L,
                    elapsedMs = i * 5L,
                    channel = RawTelemetryChannel.ACC,
                    axMg = i,
                    ayMg = -i,
                    azMg = 1000
                )
                writer.write("${row.toCsvLine()}\n")
            }
            writer.flush()
            // Partial crash-truncated trailing line (missing columns)
            writer.write("1760000000300000000,300,ACC,12")
            writer.flush()
        }
        val fullBytes = baos.toByteArray()
        // Chop off GZIP 8-byte trailer + 4 bytes of compressed tail to simulate abrupt OOM kill
        tmpFile.writeBytes(fullBytes.copyOfRange(0, fullBytes.size - 12))
        assertTrue(tmpFile.exists())

        // 2. Resume active session -> must salvage pre-crash rows and append 20 post-crash rows
        val resumed = PolarRawTelemetryRecorder.resumeOrStartActiveSession(
            context = context,
            fileBaseName = fileBaseName,
            startTimeMs = 1_760_000_000_000L,
            sportId = 2
        )
        assertTrue("Resumed recorder must be created", resumed != null)

        // Idempotent re-call for same fileBaseName returns same active instance
        assertEquals(
            resumed,
            PolarRawTelemetryRecorder.resumeOrStartActiveSession(context, fileBaseName, 1_760_000_000_000L, 2)
        )

        for (j in 1..20) {
            resumed!!.recordAcc(
                sensorTimestampNs = 1_760_000_920_000_000_000L + j * 5_000_000L,
                axMg = 500 + j,
                ayMg = 0,
                azMg = 980
            )
        }
        PolarRawTelemetryRecorder.stopActiveSession()

        val finalFile = PolarRawTelemetryRecorder.getSidecarFile(context, fileBaseName)
        assertTrue("Finalized .polar_raw.csv.gz must exist", finalFile.exists())
        assertFalse("Temporary .tmp file must not remain after stop()", tmpFile.exists())

        val parsed = PolarRawTelemetryReader.readFile(finalFile)
        assertEquals("Original pre-crash sensorModel metadata must be preserved", "Polar H10", parsed.metadata.sensorModel)
        assertEquals("Original pre-crash accRateHz metadata must be preserved", 200, parsed.metadata.accRateHz)
        // Must have salvaged all complete pre-crash rows (at least 45+ before chopped deflate tail) + all 20 post-crash rows
        assertTrue("Expected salvaged pre-crash + 20 post-crash rows (got ${parsed.rows.size})", parsed.rows.size >= 60)
        assertEquals("Final post-crash row must be preserved", 520, parsed.rows.last().axMg)

        // 3. Corrupt/garbage .tmp with zero recoverable rows leaves zero orphan files
        val corruptBase = "corrupt_crash_sidecar"
        val corruptTmp = File(rawDir, "$corruptBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")
        corruptTmp.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
        assertFalse(PolarRawSidecarRecovery.recoverAbandonedTmpToFinal(context, corruptBase))
        assertFalse("Corrupt .tmp must not produce orphan final file", PolarRawTelemetryRecorder.getSidecarFile(context, corruptBase).exists())
        assertFalse("Corrupt .tmp must be cleaned up", corruptTmp.exists())
    }

    // REQ-EXP-053.1 / TST-EXP-053.1: H10 setLocalTime +7.9-year interpolated ramp, instant jump, backward reset, NTP backward wall clamp & >15s stall
    @Test
    fun testHardwareClockDiscontinuity_setLocalTimeRampBackwardResetNtpClampAndStall_TST_EXP_053_1() {
        val startMs = 1_760_000_000_000L
        var fakeNowMs = startMs + 100L
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = startMs,
            wallClockMsProvider = { fakeNowMs }
        )
        recorder.start()

        // 1. Pre-sync H10 clock (~2019 Polar epoch): 36 samples at 100 Hz (10 ms apart)
        val preSyncStartNs = 599_616_149_693_712_896L
        for (i in 0 until 36) {
            fakeNowMs = startMs + 100L + i * 10L
            recorder.recordAcc(preSyncStartNs + i * 10_000_000L, -990, -50, 125, deviceId = "250FA625")
        }

        // 2. Polar SDK setLocalTime 72-sample linearly interpolated +7.9-year ramp (+6.56e15 ns / step)
        val postSyncStartNs = 849_025_322_951_856_826L
        val lastPreSyncNs = preSyncStartNs + 35 * 10_000_000L
        val stepRampNs = (postSyncStartNs - lastPreSyncNs) / 72L
        fakeNowMs = startMs + 500L
        for (i in 1..72) {
            val rampNs = if (i == 72) postSyncStartNs else lastPreSyncNs + i * stepRampNs
            recorder.recordAcc(rampNs, -985, -45, 130, deviceId = "250FA625")
        }

        // 3. Clean post-sync 100 Hz samples (20 samples -> smooth 10 ms deltas)
        for (i in 1..20) {
            fakeNowMs = startMs + 500L + i * 10L
            recorder.recordAcc(postSyncStartNs + i * 10_000_000L, -980, -40, 135, deviceId = "250FA625")
        }

        // 4. Backward NTP wall-clock adjustment (-8 s wall) while hw clock advances normally (+10 ms):
        //    stepWallMs clamped >= 0 -> MUST NOT false-trigger re-anchor!
        val preNtpHwNs = postSyncStartNs + 20 * 10_000_000L
        fakeNowMs = startMs - 7_000L // negative wall step relative to previous
        recorder.recordAcc(preNtpHwNs + 10_000_000L, -975, -35, 140, deviceId = "250FA625")

        // 5. Sensor reboot / backward hardware clock reset (hwNs < lastHwNs)
        fakeNowMs = startMs + 1_200L
        recorder.recordAcc(1_000_000_000L, -970, -30, 145, deviceId = "250FA625")

        // 6. Stalled hardware clock across >15 s disconnect gap (wall +20 s, hw +10 ms) -> re-anchors to wall
        fakeNowMs = startMs + 21_200L
        recorder.recordAcc(1_010_000_000L, -965, -25, 150, deviceId = "250FA625")

        recorder.stop()

        val session = PolarRawTelemetryReader.readFile(recorder.targetFile)
        assertEquals(36 + 72 + 20 + 3, session.rows.size)

        // Strictly non-decreasing and bounded within session duration (zero multi-year jumps!)
        for (i in 1 until session.rows.size) {
            assertTrue(
                "elapsedMs must be strictly non-decreasing at idx $i: ${session.rows[i - 1].elapsedMs} -> ${session.rows[i].elapsedMs}",
                session.rows[i].elapsedMs >= session.rows[i - 1].elapsedMs
            )
        }
        assertTrue(
            "Max elapsedMs must stay within realistic session duration (got ${session.rows.last().elapsedMs})",
            session.rows.all { it.elapsedMs in 0L..25_000L }
        )
        // Verify smooth 10 ms post-sync deltas resumed cleanly
        val postSyncFirst = session.rows[36 + 72]
        val postSyncSecond = session.rows[36 + 72 + 1]
        assertEquals(10L, postSyncSecond.elapsedMs - postSyncFirst.elapsedMs)
        // Verify backward NTP did not drop/reset elapsedMs (stayed continuous +10 ms)
        val ntpRow = session.rows[36 + 72 + 20]
        val preNtpRow = session.rows[36 + 72 + 19]
        assertEquals(10L, ntpRow.elapsedMs - preNtpRow.elapsedMs)
        // Verify >15 s stalled clock re-anchored to ~21_200 ms
        assertEquals(21_200L, session.rows.last().elapsedMs)
    }

    // REQ-EXP-053.2, REQ-EXP-053.3 / TST-EXP-053.2, TST-EXP-053.3: Dual H10 (CET) + Verity Sense (UTC, -1h) isolation & live metadata enrichment
    @Test
    fun testMultiDeviceIsolation_h10CetAndVerityUtcConcurrentStreamsAndMetadata_TST_EXP_053_2_3() {
        val startMs = 1_760_000_000_000L
        var fakeNowMs = startMs + 50L
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = testBaseFileName,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 2),
            wallClockMsProvider = { fakeNowMs }
        )
        // Pre-register H10 metadata before start/first frame
        recorder.registerDeviceMetadata(
            PolarRawDeviceMetadata(
                deviceId = "250FA625",
                sensorModel = "Polar H10",
                firmwareVersion = "3.2.0",
                accRateHz = 100
            )
        )
        recorder.start()

        val h10BaseNs = 849_025_322_951_856_826L // CET
        val verityBaseNs = 849_021_728_348_099_584L // UTC (~1 hour behind H10!)

        // Stream initial H10 ACC + HR + RR
        recorder.onAccFrame(
            "250FA625",
            PolarAccelerometerData(
                listOf(
                    PolarAccelerometerData.PolarAccelerometerDataSample(h10BaseNs, -990, -50, 125),
                    PolarAccelerometerData.PolarAccelerometerDataSample(h10BaseNs + 10_000_000L, -985, -45, 130)
                )
            )
        )
        recorder.onHrSample("250FA625", 142, (startMs + 100L) * 1_000_000L)
        recorder.onRrSample("250FA625", RrBeatEvent(startMs + 150L, 422.5, 1, ProtocolType.BLE))

        // Late-connecting Verity Sense registers metadata mid-session -> triggers inline # metadata: update
        fakeNowMs = startMs + 200L
        recorder.registerDeviceMetadata(
            PolarRawDeviceMetadata(
                deviceId = "24825632",
                sensorModel = "Polar Verity Sense",
                firmwareVersion = "2.1.4",
                accRateHz = 52,
                gyroRateHz = 52
            )
        )

        // Interleave H10 (CET) and Verity Sense (UTC, -1h) ACC + GYRO + HR + RR
        for (k in 0 until 5) {
            fakeNowMs = startMs + 200L + k * 20L
            recorder.recordAcc(verityBaseNs + k * 19_230_000L, -5, -846, -521, deviceId = "24825632")
            recorder.recordGyro(verityBaseNs + k * 19_230_000L, 12.5f, -3.4f, 0.8f, deviceId = "24825632")
            recorder.recordAcc(h10BaseNs + (2 + k) * 10_000_000L, -980, -40, 120, deviceId = "250FA625")
        }
        recorder.onHrSample("24825632", 144, (startMs + 300L) * 1_000_000L)
        recorder.onRrSample("24825632", RrBeatEvent(startMs + 350L, 416.0, 2, ProtocolType.BLE, isOpticalPpi = true))

        recorder.stop()

        val session = PolarRawTelemetryReader.readFile(recorder.targetFile)
        assertEquals(2, session.metadata.schemaVersion)
        assertEquals(2, session.metadata.sportId)
        assertEquals(100, session.metadata.accRateHz)
        assertEquals(52, session.metadata.gyroRateHz)
        assertEquals(2, session.metadata.devices.size)
        assertTrue(session.metadata.sensorModel.contains("Polar H10"))
        assertTrue(session.metadata.sensorModel.contains("Polar Verity Sense"))
        assertTrue(session.metadata.firmwareVersion.contains("3.2.0"))
        assertTrue(session.metadata.firmwareVersion.contains("2.1.4"))

        val h10Rows = session.rows.filter { it.deviceId == "250FA625" }
        val verityRows = session.rows.filter { it.deviceId == "24825632" }
        assertTrue("H10 rows must be isolated", h10Rows.size == 9)
        assertTrue("Verity rows must be isolated", verityRows.size == 12)
        assertTrue("All rows must carry deviceId", session.rows.all { it.deviceId.isNotEmpty() })
        assertTrue("All elapsedMs across both devices must be within [0, 5000]", session.rows.all { it.elapsedMs in 0L..5_000L })

        // Verify per-(deviceId, channel) strict monotonicity
        for ((_, group) in session.rows.groupBy { it.deviceId to it.channel }) {
            for (i in 1 until group.size) {
                assertTrue(group[i].elapsedMs >= group[i - 1].elapsedMs)
            }
        }
    }

    // REQ-EXP-053.4 / TST-EXP-053.4: Resume salvage merges live metadata and clamps pre-salvage queued rows >= salvaged maxElapsedMs
    @Test
    fun testResumeSalvage_mergesLiveMetadataAndClampsQueuedRowsToSalvagedFloor_TST_EXP_053_4() {
        val base = "resume_guardrail1_9752"
        val rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val tmpFile = File(rawDir, "$base${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")

        // Write pre-crash v1 .tmp with elapsedMs reaching 12_000 ms
        val preMeta = PolarRawMetadata(schemaVersion = 1, sensorModel = "Polar H10", accRateHz = 200, sportId = 1)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gzip ->
            val w = java.io.OutputStreamWriter(gzip, java.nio.charset.StandardCharsets.UTF_8)
            w.write("# metadata: ${preMeta.toJsonString()}\n")
            w.write("${RawTelemetryRow.CSV_HEADER}\n")
            w.write("100000000000,10000,ACC,10,20,980,,,,,\n")
            w.write("102000000000,12000,ACC,11,21,985,,,,,\n")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOfRange(0, bytes.size - 8))

        val startMs = 1_760_000_000_000L
        val resumed = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = base,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            resumeExisting = true,
            wallClockMsProvider = { startMs + 500L } // simulates stale/early wall clock before salvage
        )
        // Register live Verity Sense metadata AND pre-queue an early row (elapsedMs = 500) BEFORE start() runs salvage
        resumed.registerDeviceMetadata(
            PolarRawDeviceMetadata(deviceId = "24825632", sensorModel = "Polar Verity Sense", firmwareVersion = "2.1.4", accRateHz = 52, gyroRateHz = 52)
        )
        resumed.enqueueRowForBackpressureTest(
            RawTelemetryRow(sensorTimestampNs = 500_000_000_000L, elapsedMs = 500L, channel = RawTelemetryChannel.ACC, axMg = 1, ayMg = 2, azMg = 999, deviceId = "24825632")
        )
        resumed.start()
        resumed.stop()

        val parsed = PolarRawTelemetryReader.readFile(resumed.targetFile)
        assertEquals(2, parsed.metadata.schemaVersion)
        assertEquals(3, parsed.rows.size)
        // Live Verity Sense metadata MUST survive mergeSalvagedMetadata (not clobbered by pre-crash metadata)
        assertTrue("Live registered Verity Sense device must be preserved", parsed.metadata.devices.any { it.deviceId == "24825632" && it.firmwareVersion == "2.1.4" })
        assertEquals(200, parsed.metadata.accRateHz)
        assertEquals(52, parsed.metadata.gyroRateHz)
        // Pre-queued post-crash row MUST be clamped >= salvaged v1 ACC floor (12_000 ms)
        assertTrue("Queued post-crash ACC row must be >= 12000 ms (got ${parsed.rows.last().elapsedMs})", parsed.rows.last().elapsedMs >= 12_000L)

        resumed.targetFile.delete()
    }

    // Stage 6 Bounce 1/5 regression (Finding 1): Pre-salvage initialized anchor receives seedFloorElapsedMs > wallElapsedMs
    // and MUST advance smoothly from floorMs (+10 ms, +20 ms) rather than flatlining at floorMs.
    @Test
    fun testResumeSalvage_preSalvageInitializedAnchorAdvancesSmoothlyFromFloor_TST_EXP_053_4() {
        val base = "resume_pre_init_anchor_9752"
        val rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val tmpFile = File(rawDir, "$base${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")

        // Pre-crash v2 .tmp for named H10 device reaching elapsedMs = 12_000 ms
        val preMeta = PolarRawMetadata(
            schemaVersion = 2,
            sensorModel = "Polar H10",
            accRateHz = 100,
            sportId = 1,
            devices = listOf(PolarRawDeviceMetadata("250FA625", "Polar H10", "3.2.0", 100, 0))
        )
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gzip ->
            val w = java.io.OutputStreamWriter(gzip, java.nio.charset.StandardCharsets.UTF_8)
            w.write("# metadata: ${preMeta.toJsonString()}\n")
            w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
            w.write("100000000000,10000,ACC,10,20,980,,,,,,250FA625\n")
            w.write("102000000000,12000,ACC,11,21,985,,,,,,250FA625\n")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOfRange(0, bytes.size - 8))

        val startMs = 1_760_000_000_000L
        var fakeNowMs = startMs + 500L // reconstructed start behind salvaged floor (500 ms < 12_000 ms)
        val resumed = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = base,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            resumeExisting = true,
            wallClockMsProvider = { fakeNowMs }
        )

        // Deterministically simulate live BLE frame initializing the anchor BEFORE Dispatchers.IO salvage finishes
        val hwBaseNs = 849_025_322_951_856_826L
        resumed.recordAcc(hwBaseNs, -990, -50, 125, deviceId = "250FA625")

        resumed.start()
        assertTrue("Salvage must complete before post-salvage live frames", resumed.awaitRecordedRowCountForTesting(2L))

        // Post-salvage 100 Hz frames with wallElapsedMs still < floorMs: MUST advance 12_010, 12_020, 12_030 (zero flatline!)
        for (i in 1..3) {
            fakeNowMs = startMs + 500L + i * 10L
            resumed.recordAcc(hwBaseNs + i * 10_000_000L, -985, -45, 130, deviceId = "250FA625")
        }
        resumed.stop()

        val parsed = PolarRawTelemetryReader.readFile(resumed.targetFile)
        assertEquals(5, parsed.rows.size)
        val postRows = parsed.rows.drop(2)
        assertEquals(listOf(12_010L, 12_020L, 12_030L), postRows.map { it.elapsedMs })

        resumed.targetFile.delete()
    }

    // Stage 6 Bounce 1/5 regression (Finding 2): Legacy v1 .tmp wildcard floor ("" to channel) propagates to
    // newly created named device clocks so multi-frame post-crash streams advance smoothly >= floorMs.
    @Test
    fun testResumeSalvage_v1WildcardFloorPropagatesToNamedDevicesWithoutFlatline_TST_EXP_053_4() {
        val base = "resume_v1_wildcard_named_9752"
        val rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val tmpFile = File(rawDir, "$base${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")

        // Pre-crash legacy 11-column v1 .tmp (deviceId == "") reaching elapsedMs = 12_000 ms
        val preMeta = PolarRawMetadata(schemaVersion = 1, sensorModel = "Polar H10", accRateHz = 100, sportId = 1)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gzip ->
            val w = java.io.OutputStreamWriter(gzip, java.nio.charset.StandardCharsets.UTF_8)
            w.write("# metadata: ${preMeta.toJsonString()}\n")
            w.write("${RawTelemetryRow.CSV_HEADER}\n")
            w.write("100000000000,10000,ACC,10,20,980,,,,,\n")
            w.write("102000000000,12000,ACC,11,21,985,,,,,\n")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOfRange(0, bytes.size - 8))

        val startMs = 1_760_000_000_000L
        var fakeNowMs = startMs + 500L // wallElapsedMs = 500 ms < salvaged v1 floor 12_000 ms
        val resumed = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = base,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            resumeExisting = true,
            wallClockMsProvider = { fakeNowMs }
        )
        resumed.start()
        assertTrue("Salvage must complete before named device frames", resumed.awaitRecordedRowCountForTesting(2L))

        // Emit multiple live ACC frames from a brand-new named device ("24825632") after v1 salvage
        val verityHwBaseNs = 849_021_728_348_099_584L
        for (i in 0 until 4) {
            fakeNowMs = startMs + 500L + i * 20L
            resumed.recordAcc(verityHwBaseNs + i * 20_000_000L, -5, -846, -521, deviceId = "24825632")
        }
        resumed.stop()

        val parsed = PolarRawTelemetryReader.readFile(resumed.targetFile)
        assertEquals(6, parsed.rows.size)
        val namedRows = parsed.rows.filter { it.deviceId == "24825632" }
        assertEquals(4, namedRows.size)
        assertEquals(listOf(12_000L, 12_020L, 12_040L, 12_060L), namedRows.map { it.elapsedMs })

        resumed.targetFile.delete()
    }

    // Stage 6 Bounce 1/5 regression (Finding 3): Trailing dirty # metadata: snapshot is flushed on stop()
    // both on resume-then-stop (0 new rows) and after a late DIS 0x2A26 update right before stop().
    @Test
    fun testStop_flushesTrailingDirtyMetadataOnZeroNewRowsResumeAndLateDisUpdate_TST_EXP_053_3_4() {
        // 1. Resume-then-stop with 0 post-crash rows: live merged metadata must NOT be dropped on stop()
        val resumeBase = "resume_zero_rows_meta_9752"
        val rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val tmpFile = File(rawDir, "$resumeBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")
        val preMeta = PolarRawMetadata(schemaVersion = 1, sensorModel = "Polar H10", accRateHz = 200, sportId = 1)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gzip ->
            val w = java.io.OutputStreamWriter(gzip, java.nio.charset.StandardCharsets.UTF_8)
            w.write("# metadata: ${preMeta.toJsonString()}\n")
            w.write("${RawTelemetryRow.CSV_HEADER}\n")
            w.write("100000000000,10000,ACC,10,20,980,,,,,\n")
            w.write("102000000000,12000,ACC,11,21,985,,,,,\n")
            w.flush()
        }
        val bytes = baos.toByteArray()
        tmpFile.writeBytes(bytes.copyOfRange(0, bytes.size - 8))

        val startMs = 1_760_000_000_000L
        val resumed = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = resumeBase,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            resumeExisting = true,
            wallClockMsProvider = { startMs + 15_000L }
        )
        resumed.registerDeviceMetadata(
            PolarRawDeviceMetadata("24825632", "Polar Verity Sense", "2.1.4", 52, 52)
        )
        resumed.start()
        assertTrue("Salvage must complete before stop()", resumed.awaitRecordedRowCountForTesting(2L))
        resumed.stop() // 0 post-crash rows!

        val parsedResume = PolarRawTelemetryReader.readFile(resumed.targetFile)
        assertEquals(2, parsedResume.rows.size)
        assertTrue(
            "Merged live Verity Sense metadata must be persisted on resume-then-stop with 0 new rows",
            parsedResume.metadata.devices.any { it.deviceId == "24825632" && it.firmwareVersion == "2.1.4" && it.gyroRateHz == 52 }
        )
        assertEquals(200, parsedResume.metadata.accRateHz)
        assertEquals(52, parsedResume.metadata.gyroRateHz)
        resumed.targetFile.delete()

        // 2. Live session with late DIS 0x2A26 firmware update right before stop() (0 subsequent rows)
        val liveBase = "live_trailing_dis_meta_9752"
        val live = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = liveBase,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 2),
            wallClockMsProvider = { startMs + 100L }
        )
        live.registerDeviceMetadata(PolarRawDeviceMetadata("250FA625", "Polar H10", "", 100, 0))
        live.start()
        live.recordAcc(849_025_322_951_856_826L, -990, -50, 125, deviceId = "250FA625")
        live.recordAcc(849_025_322_961_856_826L, -985, -45, 130, deviceId = "250FA625")
        assertTrue("Live ACC rows must be drained before late DIS update", live.awaitRecordedRowCountForTesting(2L))
        // Late DIS 0x2A26 firmware revision arrives right before stop() with 0 trailing rows
        live.registerDeviceMetadata(PolarRawDeviceMetadata("250FA625", "Polar H10", "3.2.0", 100, 0))
        live.stop()

        val parsedLive = PolarRawTelemetryReader.readFile(live.targetFile)
        assertEquals(2, parsedLive.rows.size)
        assertEquals("3.2.0", parsedLive.metadata.firmwareVersion)
        assertEquals(1, parsedLive.metadata.devices.size)
        assertEquals("3.2.0", parsedLive.metadata.devices[0].firmwareVersion)
        assertEquals(100, parsedLive.metadata.devices[0].accRateHz)
        live.targetFile.delete()
    }

    @Tst("TST-SET-143.2")
    @Test
    fun recordOfflineExercise_preservesFinalizedLiveSidecarAndSalvageableLiveTmpByteForByte_TST_SET_143_2() {
        val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val startMs = 1_764_700_000_000L

        // 1. Finalized non-empty live sidecar must remain byte-for-byte untouched
        val liveBase = "att10008_live_preserved"
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = liveBase,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(
                schemaVersion = 2,
                sensorModel = "Polar H10 + Polar Verity Sense",
                streamMode = "LIVE",
                accRateHz = 200,
                gyroRateHz = 52
            ),
            wallClockMsProvider = { startMs + 500L }
        )
        recorder.start()
        recorder.recordAcc(100_000_000_000L, 12, -45, 980, deviceId = "250FA637")
        recorder.recordGyro(100_005_000_000L, 0.5f, -1.2f, 0.3f, deviceId = "24825632")
        recorder.recordHr(startMs * PolarRawTelemetryRecorder.NS_PER_MS, 152, deviceId = "250FA637")
        recorder.stop()

        val liveFile = PolarRawTelemetryRecorder.getSidecarFile(context, liveBase)
        assertTrue(liveFile.exists())
        val originalBytes = liveFile.readBytes()

        val wroteOffline = PolarRawTelemetryRecorder.recordOfflineExercise(
            context = context,
            fileBaseName = liveBase,
            sensorModel = "250FA637",
            startTimeMs = startMs,
            hrSamples = listOf(410, 415, 420)
        )
        assertFalse("recordOfflineExercise must skip when non-empty live sidecar exists", wroteOffline)
        assertArrayEquals("Live sidecar must remain byte-for-byte untouched", originalBytes, liveFile.readBytes())
        val parsedLive = PolarRawTelemetryReader.readFile(liveFile)
        assertEquals("LIVE", parsedLive.metadata.streamMode)
        assertEquals(3, parsedLive.rows.size)
        assertFalse(File(dir, "$liveBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.OFFLINE_TMP_EXTENSION}").exists())
        liveFile.delete()

        // 2. Crash-truncated salvageable live .tmp must remain untouched and salvageable
        val tmpBase = "att10008_salvageable_tmp"
        val tmpFile = File(dir, "$tmpBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")
        val targetForTmp = PolarRawTelemetryRecorder.getSidecarFile(context, tmpBase)
        val truncatedLiveBytes = java.io.ByteArrayOutputStream().use { baos ->
            java.util.zip.GZIPOutputStream(baos, true).use { gzipOut ->
                java.io.BufferedWriter(java.io.OutputStreamWriter(gzipOut, java.nio.charset.StandardCharsets.UTF_8)).use { w ->
                    w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", accRateHz = 200).toJsonString()}\n")
                    w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                    w.write("1000000000,0,ACC,12,-45,980,,,,,,250FA637\n")
                    w.write("1005000000,5,ACC,14,-40,985,,,,,,250FA637\n")
                    w.flush()
                    w.write("1010000000,10,ACC,99")
                    w.flush()
                }
            }
            baos.toByteArray()
        }
        tmpFile.writeBytes(truncatedLiveBytes.copyOfRange(0, truncatedLiveBytes.size - 8))
        val originalTmpBytes = tmpFile.readBytes()

        val wroteOverTmp = PolarRawTelemetryRecorder.recordOfflineExercise(
            context = context,
            fileBaseName = tmpBase,
            sensorModel = "250FA637",
            startTimeMs = startMs,
            hrSamples = listOf(750, 760)
        )
        assertFalse("recordOfflineExercise must skip when salvageable live .tmp exists", wroteOverTmp)
        assertArrayEquals("Salvageable live .tmp must remain byte-for-byte untouched", originalTmpBytes, tmpFile.readBytes())
        assertFalse("Must not create OFFLINE target file over salvageable live .tmp", targetForTmp.exists())
        assertTrue("Salvageable live .tmp must still recover cleanly", PolarRawSidecarRecovery.recoverAbandonedTmpToFinal(context, tmpBase))
        val salvaged = PolarRawTelemetryReader.readFile(targetForTmp)
        assertEquals("LIVE", salvaged.metadata.streamMode)
        assertEquals(2, salvaged.rows.size)
        targetForTmp.delete()
        tmpFile.delete()
    }

    @Tst("TST-SET-143.2")
    @Test
    fun recordOfflineExercise_guardsActiveRecorderConcurrencyAndDegenerateFiles_TST_SET_143_2() {
        val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val startMs = 1_764_700_100_000L

        // 1. Active live recorder for workout A blocks offline write for A, but allows workout B
        val activeBase = "att10008_active_a"
        val otherBase = "att10008_other_b"
        val activeRec = PolarRawTelemetryRecorder.startActiveSession(context, activeBase, startMs, sportId = 1)
        assertNotNull(activeRec)
        activeRec!!.recordAcc(100_000_000_000L, 1, 2, 1000, deviceId = "250FA637")

        assertFalse(
            "Active live recorder must block offline write for same fileBaseName",
            PolarRawTelemetryRecorder.recordOfflineExercise(context, activeBase, "250FA637", startMs, listOf(800, 810))
        )
        assertTrue(
            "Active live recorder for workout A must NOT block offline write for workout B",
            PolarRawTelemetryRecorder.recordOfflineExercise(context, otherBase, "250FA637", startMs, listOf(800, 810))
        )
        val otherFile = PolarRawTelemetryRecorder.getSidecarFile(context, otherBase)
        assertEquals("OFFLINE", PolarRawTelemetryReader.readFile(otherFile).metadata.streamMode)
        otherFile.delete()

        // 2. Concurrent stopActiveSession() + recordOfflineExercise() race preserves live sidecar
        val latch = java.util.concurrent.CountDownLatch(1)
        var offlineRaceResult = true
        val offlineThread = Thread {
            latch.await()
            offlineRaceResult = PolarRawTelemetryRecorder.recordOfflineExercise(
                context, activeBase, "250FA637", startMs, listOf(700, 710, 720)
            )
        }
        offlineThread.start()
        latch.countDown()
        PolarRawTelemetryRecorder.stopActiveSession()
        offlineThread.join(5_000L)

        assertFalse("Concurrent recordOfflineExercise must not overwrite live sidecar", offlineRaceResult)
        val activeTarget = PolarRawTelemetryRecorder.getSidecarFile(context, activeBase)
        val activeParsed = PolarRawTelemetryReader.readFile(activeTarget)
        assertEquals("LIVE", activeParsed.metadata.streamMode)
        assertEquals(1, activeParsed.rows.size)
        activeTarget.delete()

        // 3. Degenerate files (0-byte, corrupt non-GZIP, header-only, prior OFFLINE) are replaced cleanly with 0 .offline.tmp orphans
        val degenerateCases = listOf(
            "att10008_zero_byte" to { f: File -> f.writeBytes(ByteArray(0)) },
            "att10008_corrupt" to { f: File -> f.writeBytes("corrupt-bytes".toByteArray(java.nio.charset.StandardCharsets.UTF_8)) },
            "att10008_header_only" to { f: File ->
                java.io.FileOutputStream(f).use { fos ->
                    java.util.zip.GZIPOutputStream(fos).use { gz ->
                        java.io.BufferedWriter(java.io.OutputStreamWriter(gz, java.nio.charset.StandardCharsets.UTF_8)).use { w ->
                            w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE").toJsonString()}\n")
                            w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                        }
                    }
                }
            },
            "att10008_prior_offline" to { _: File ->
                PolarRawTelemetryRecorder.recordOfflineExercise(context, "att10008_prior_offline", "250FA637", startMs, listOf(900))
                Unit
            }
        )
        for ((base, setup) in degenerateCases) {
            val target = PolarRawTelemetryRecorder.getSidecarFile(context, base)
            setup(target)
            assertTrue(
                "Degenerate/offline target $base must allow offline RR write",
                PolarRawTelemetryRecorder.recordOfflineExercise(context, base, "250FA637", startMs, listOf(-5, 0, 750, 0, 760))
            )
            val parsed = PolarRawTelemetryReader.readFile(target)
            assertEquals("OFFLINE", parsed.metadata.streamMode)
            assertEquals("Non-positive RR samples must be filtered out", 2, parsed.rows.size)
            assertEquals(750.0, parsed.rows[0].rrMs!!, 0.01)
            assertEquals(760.0, parsed.rows[1].rrMs!!, 0.01)
            assertFalse(File(dir, "$base${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.OFFLINE_TMP_EXTENSION}").exists())
            target.delete()
        }

        // 4. Blank fileBaseName, all non-positive RR, retention OFF, and blank filesDir guards
        assertFalse(PolarRawTelemetryRecorder.recordOfflineExercise(context, "   ", "250FA637", startMs, listOf(800)))
        val nonPosBase = "att10008_non_positive"
        assertFalse(PolarRawTelemetryRecorder.recordOfflineExercise(context, nonPosBase, "250FA637", startMs, listOf(0, -100)))
        assertFalse(PolarRawTelemetryRecorder.getSidecarFile(context, nonPosBase).exists())

        val mockBlankCtx = mockk<Context>(relaxed = true)
        every { mockBlankCtx.filesDir } returns File("")
        assertFalse(PolarRawTelemetryRecorder.recordOfflineExercise(mockBlankCtx, "att10008_blank_dir", "250FA637", startMs, listOf(800)))

        mockkStatic(SettingsDataStoreJavaHelper::class)
        try {
            every { SettingsDataStoreJavaHelper.getRawSensorRetentionPolicy(any()) } returns RawSensorRetentionPolicy.OFF
            val offBase = "att10008_policy_off"
            assertFalse(PolarRawTelemetryRecorder.recordOfflineExercise(context, offBase, "250FA637", startMs, listOf(800)))
            assertFalse(PolarRawTelemetryRecorder.getSidecarFile(context, offBase).exists())
        } finally {
            unmockkStatic(SettingsDataStoreJavaHelper::class)
        }
    }

    @Tst("TST-EXP-059.1")
    @Test
    fun stop_emitsSingleFinalizedLine1HeaderWithNegotiatedRatesAndZeroMidBodyMetadata_TST_EXP_059_1() {
        val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val startMs = 1_765_000_000_000L
        val base = "att10625_single_header"
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = base,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            wallClockMsProvider = { startMs + 100L }
        )
        recorder.start()

        // 1. Initial frame opens .tmp while negotiated rates are still 0/0
        recorder.onHrSample("24825632", 132, startMs * PolarRawTelemetryRecorder.NS_PER_MS)
        assertTrue(recorder.awaitRecordedRowCountForTesting(1L))

        // 2. Async stream negotiation across Verity Sense (52/0 -> 52/52) and H10 (200/0)
        recorder.registerDeviceMetadata(
            PolarRawDeviceMetadata("24825632", "Polar Verity Sense", "2.1.4", accRateHz = 52, gyroRateHz = 0)
        )
        recorder.recordAcc(100_000_000_000L, 10, -20, 990, deviceId = "24825632")
        assertTrue(recorder.awaitRecordedRowCountForTesting(2L))

        recorder.registerDeviceMetadata(
            PolarRawDeviceMetadata("24825632", "Polar Verity Sense", "2.1.4", accRateHz = 52, gyroRateHz = 52)
        )
        recorder.recordGyro(100_020_000_000L, 1.0f, -2.0f, 0.5f, deviceId = "24825632")
        assertTrue(recorder.awaitRecordedRowCountForTesting(3L))

        recorder.registerDeviceMetadata(
            PolarRawDeviceMetadata("250FA637", "Polar H10", "3.2.0", accRateHz = 200, gyroRateHz = 0)
        )
        recorder.recordAcc(100_005_000_000L, -15, 25, 980, deviceId = "250FA637")
        assertTrue(recorder.awaitRecordedRowCountForTesting(4L))

        recorder.updateSportMetadata(sportId = 1, bSportType = "RUN", sportDbId = 6L)
        recorder.stop()

        val target = PolarRawTelemetryRecorder.getSidecarFile(context, base)
        assertTrue(target.exists())
        val lines = java.util.zip.GZIPInputStream(target.inputStream()).bufferedReader().use { it.readLines() }
        assertEquals(6, lines.size) // 1 metadata + 1 CSV header + 4 rows
        assertTrue("Line 1 must be # metadata:", lines[0].startsWith("# metadata:"))
        assertEquals(RawTelemetryRow.CSV_HEADER_V2, lines[1])
        assertEquals(
            "Exactly one # metadata: line must exist in finalized archive",
            1,
            lines.count { it.trimStart().startsWith("# metadata:") }
        )

        val meta = PolarRawMetadata.fromJsonStringOrNull(lines[0].removePrefix("# metadata:").trim())
        assertNotNull(meta)
        assertEquals(200, meta!!.accRateHz)
        assertEquals(52, meta.gyroRateHz)
        assertEquals(1, meta.sportId)
        assertEquals("RUN", meta.bSportType)
        assertEquals(6L, meta.sportDbId)
        assertEquals(200, meta.devices.first { it.deviceId == "250FA637" }.accRateHz)
        assertEquals(52, meta.devices.first { it.deviceId == "24825632" }.gyroRateHz)
        assertFalse(File(dir, "$base.polar_raw.csv.gz.tmp").exists())
        assertFalse(File(dir, "$base.polar_raw.csv.gz.recovered.tmp").exists())
        target.delete()

        // 3. Abandoned .tmp crash recovery also collapses mid-body # metadata: updates into single line 1
        val crashBase = "att10625_crash_single_header"
        val crashTmp = File(dir, "$crashBase${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}")
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos, true).use { gz ->
            java.io.OutputStreamWriter(gz, java.nio.charset.StandardCharsets.UTF_8).use { w ->
                w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, accRateHz = 0, gyroRateHz = 0, sportId = 1).toJsonString()}\n")
                w.write("${RawTelemetryRow.CSV_HEADER_V2}\n")
                w.write("100000000000,0,HR,,,,,,,138,,24825632\n")
                w.write("# metadata: ${PolarRawMetadata(schemaVersion = 2, accRateHz = 200, gyroRateHz = 52, sportId = 1, bSportType = "RUN", sportDbId = 6L).toJsonString()}\n")
                w.write("100005000000,5,ACC,10,-20,990,,,,,,250FA637\n")
                w.flush()
            }
        }
        val crashBytes = baos.toByteArray()
        crashTmp.writeBytes(crashBytes.copyOfRange(0, crashBytes.size - 8))
        assertTrue(PolarRawSidecarRecovery.recoverAbandonedTmpToFinal(context, crashBase))

        val recoveredTarget = PolarRawTelemetryRecorder.getSidecarFile(context, crashBase)
        val recLines = java.util.zip.GZIPInputStream(recoveredTarget.inputStream()).bufferedReader().use { it.readLines() }
        assertEquals(4, recLines.size)
        assertEquals(1, recLines.count { it.trimStart().startsWith("# metadata:") })
        val recMeta = PolarRawMetadata.fromJsonStringOrNull(recLines[0].removePrefix("# metadata:").trim())!!
        assertEquals(200, recMeta.accRateHz)
        assertEquals(52, recMeta.gyroRateHz)
        assertEquals("RUN", recMeta.bSportType)
        assertEquals(6L, recMeta.sportDbId)
        recoveredTarget.delete()
    }

    @Tst("TST-EXP-059.2")
    @Test
    fun stop_streamingRewritePreservesLargeMultiThousandRowArchiveWithoutStagingOrphans_TST_EXP_059_2() {
        val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val startMs = 1_765_000_100_000L
        val base = "att10625_large_stream"
        val recorder = PolarRawTelemetryRecorder(
            context = context,
            fileBaseName = base,
            sessionStartTimeMs = startMs,
            metadata = PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE", sportId = 1),
            wallClockMsProvider = { startMs + 1_000L }
        )
        recorder.start()
        recorder.recordAcc(100_000_000_000L, 1, 2, 1000, deviceId = "250FA637")
        assertTrue(recorder.awaitRecordedRowCountForTesting(1L))

        recorder.registerDeviceMetadata(PolarRawDeviceMetadata("250FA637", "Polar H10", "3.2.0", accRateHz = 200, gyroRateHz = 0))
        recorder.updateSportMetadata(sportId = 6, bSportType = "RUN", sportDbId = 6L)

        val totalRows = 5_000
        for (i in 1 until totalRows) {
            recorder.recordAcc(100_000_000_000L + i * 5_000_000L, i, -i, 980, deviceId = "250FA637")
        }
        recorder.stop()

        val target = PolarRawTelemetryRecorder.getSidecarFile(context, base)
        assertTrue(target.exists())
        val lines = java.util.zip.GZIPInputStream(target.inputStream()).bufferedReader().use { it.readLines() }
        assertEquals(totalRows + 2, lines.size)
        assertEquals(1, lines.count { it.trimStart().startsWith("# metadata:") })
        assertEquals(RawTelemetryRow.CSV_HEADER_V2, lines[1])

        val parsed = PolarRawTelemetryReader.readFile(target)
        assertEquals(totalRows, parsed.rows.size)
        assertEquals(200, parsed.metadata.accRateHz)
        assertEquals("RUN", parsed.metadata.bSportType)
        assertEquals(6L, parsed.metadata.sportDbId)
        assertEquals(totalRows - 1, parsed.rows.last().axMg)
        assertFalse(File(dir, "$base.polar_raw.csv.gz.tmp").exists())
        assertFalse(File(dir, "$base.polar_raw.csv.gz.recovered.tmp").exists())
        target.delete()
    }
}
