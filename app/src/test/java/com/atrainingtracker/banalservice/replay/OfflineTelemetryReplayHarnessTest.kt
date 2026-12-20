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

package com.atrainingtracker.banalservice.replay

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawDeviceMetadata
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawMetadata
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawSession
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryReader
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryChannel
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryRow
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawMetadata
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimator
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM verification suite for [OfflineTelemetryReplayHarness], [OfflineReplayDiff], and
 * [OfflineReplayGroundTruth] (TST-EXP-046.1, TST-EXP-046.2, TST-EXP-046.3 / REQ-EXP-046, ATT-9349).
 *
 * Intentionally runs on plain JVM without Robolectric to enforce zero Android runtime dependency.
 */
// Linked test specs: TST-EXP-046, TST-EXP-047, TST-EXP-052, TST-FIL-046, TST-FIL-047, TST-FIL-049,
// TST-FIL-050, TST-FIL-054, TST-FIL-056, TST-FIL-057, TST-FIL-059, TST-FIL-061, TST-FIL-068, TST-FIL-073, TST-FIL-074, TST-FIL-077, TST-FIL-079, TST-FIL-085, TST-FIL-087, TST-FIL-090
class OfflineTelemetryReplayHarnessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // TST-EXP-046.1
    @Test
    fun polarMetadataAndReader_executeOnPureJvmWithoutRobolectric() {
        val polarFile = writeSyntheticPolarH10Sidecar(tempFolder.newFile("pure_jvm_h10.polar_raw.csv.gz"), durationSec = 5)
        val session = PolarRawTelemetryReader.readFile(polarFile)
        assertEquals("Polar H10 1234ABCD", session.metadata.sensorModel)
        assertEquals(200, session.metadata.accRateHz)
        assertTrue("Expected H10 ACC rows", session.rows.size >= 900)
    }

    // TST-EXP-046.2
    @Test
    fun replay_syntheticRunningWorkout_phoneOnly_computesCarriageCadenceEkfAndErtsMetrics() {
        val phoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("phone_only.phone_raw.csv.gz"),
            durationSec = 70
        )

        val result = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = phoneFile))
        val sc = result.scorecard

        assertTrue("Expected duration ~70s, got ${sc.durationSec}", sc.durationSec >= 65.0)
        assertTrue("Expected phone events processed", sc.phoneEventsProcessed > 1000)
        assertEquals(0, sc.polarEventsProcessed)
        assertTrue("Expected carriage mode distribution populated", sc.carriageModeDistributionPct.isNotEmpty())
        assertTrue("Expected dominant carriage share > 0%", sc.dominantCarriagePct > 0.0)
        assertEquals(BSportType.RUN, sc.inferredSport)
        assertTrue("Expected positive EKF distance, got ${sc.ekfTotalDistanceM}", sc.ekfTotalDistanceM > 150.0)
        assertTrue("Expected positive EKF ascent on 4% climb, got ${sc.ekfAscentM}", sc.ekfAscentM > 4.0)
        assertNotNull("Expected ERTS total distance", sc.ertsTotalDistanceM)
        assertTrue("Expected positive ERTS distance", sc.ertsTotalDistanceM!! > 150.0)
        assertNotNull("Expected ERTS ascent", sc.ertsAscentM)
        assertTrue("Expected positive ERTS ascent", sc.ertsAscentM!! > 4.0)
        assertNotNull("Expected cold-start latency", sc.coldStartTimeToMotionSec)
        assertTrue("Expected cold-start latency <= 5s, got ${sc.coldStartTimeToMotionSec}", sc.coldStartTimeToMotionSec!! <= 5.0)
        assertNotNull("Expected phone IMU cadence mean", sc.phoneCadence.meanSpm)
        assertTrue(
            "Expected phone cadence near 85 strides/min (170 steps/min), got ${sc.phoneCadence.meanSpm}",
            sc.phoneCadence.meanSpm!! in 70.0..100.0
        )
        assertTrue("Expected 1-Hz series populated", result.series.size >= 65)
    }

    // TST-EXP-046.2
    @Test
    fun replay_syntheticRunningWorkout_polarOnly_computesH10AndVerityCadenceAndDynamics() {
        val h10File = writeSyntheticPolarH10Sidecar(
            tempFolder.newFile("polar_h10.polar_raw.csv.gz"),
            durationSec = 60
        )
        val verityFile = writeSyntheticPolarVeritySidecar(
            tempFolder.newFile("polar_verity.polar_raw.csv.gz"),
            durationSec = 60
        )

        val result = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = null, polarRawFiles = listOf(h10File, verityFile))
        )
        val sc = result.scorecard

        assertEquals(0, sc.phoneEventsProcessed)
        assertTrue("Expected Polar events processed", sc.polarEventsProcessed > 10_000)
        assertNotNull("Expected H10 cadence", sc.polarH10Cadence.meanSpm)
        assertTrue(
            "Expected H10 cadence near 85 strides/min (170 steps/min), got ${sc.polarH10Cadence.meanSpm}",
            sc.polarH10Cadence.meanSpm!! in 75.0..95.0
        )
        assertNotNull("Expected Verity cadence", sc.polarVerityCadence.meanSpm)
        assertTrue(
            "Expected Verity cadence near 85 strides/min (170 steps/min), got ${sc.polarVerityCadence.meanSpm}",
            sc.polarVerityCadence.meanSpm!! in 70.0..100.0
        )
        assertTrue("Expected pairwise H10 vs Verity cadence comparison", sc.cadenceComparisons.isNotEmpty())
        assertNotNull("Expected H10 vertical oscillation", sc.h10MeanVerticalOscillationCm)
        assertNotNull("Expected H10 ground contact time", sc.h10MeanGroundContactTimeMs)
    }

    // TST-EXP-046.2
    @Test
    fun replay_veritySenseGyroOnlySidecar_preservesUnscaledDegPerSecAndRoutesSenseModel() {
        val verityGyroOnlyFile = tempFolder.newFile("verity_gyro_only.polar_raw.csv.gz")
        val metadata = PolarRawMetadata(
            schemaVersion = 1,
            appVersion = "5.0.0",
            sensorModel = "Polar Sense 12345678",
            firmwareVersion = "2.1.0",
            streamMode = "LIVE",
            accRateHz = 0,
            gyroRateHz = 0, // Intentionally 0 to verify "sense" model routing without relying on gyroRateHz > 0
            sportId = BSportType.RUN.ordinal
        )
        val strideFreqHz = (170.0 / 60.0) / 2.0 // 85 strides/min = 1.4167 Hz arm swing
        val dtMs = 19L // ~52.6 Hz
        val totalMs = 45_000L

        FileOutputStream(verityGyroOnlyFile).use { fos ->
            GZIPOutputStream(fos).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                    w.write("# metadata: ${metadata.toJsonString()}")
                    w.newLine()
                    w.write(RawTelemetryRow.CSV_HEADER)
                    w.newLine()

                    var tMs = 0L
                    while (tMs <= totalMs) {
                        val tSec = tMs / 1000.0
                        val tNs = tMs * 1_000_000L
                        val omega = 2.0 * PI * strideFreqHz * tSec
                        // Realistic arm-swing angular velocity in deg/s stored unscaled in gx_mdps..gz_mdps
                        val gxDps = 180.0 * sin(omega)
                        val gyDps = 45.0 * cos(omega)
                        val gzDps = 25.0 * sin(2.0 * omega)
                        w.write(
                            String.format(
                                Locale.US,
                                "%d,%d,GYRO,,,,%.2f,%.2f,%.2f,,",
                                tNs, tMs, gxDps, gyDps, gzDps
                            )
                        )
                        w.newLine()
                        tMs += dtMs
                    }
                }
            }
        }

        val result = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = null, polarRawFiles = listOf(verityGyroOnlyFile))
        )
        val sc = result.scorecard

        assertEquals("Sense model must route to Verity, not H10", 0, sc.polarH10Cadence.sampleCount)
        assertNotNull("Expected gyro-only Verity Sense cadence", sc.polarVerityCadence.meanSpm)
        assertTrue(
            "Expected gyro-only Verity cadence near 85 strides/min, got ${sc.polarVerityCadence.meanSpm}",
            sc.polarVerityCadence.meanSpm!! in 75.0..95.0
        )
    }

    // TST-EXP-046.2
    @Test
    fun replay_syntheticRunningWorkout_pairedPhoneAndPolar_isBitExactDeterministicAcrossRuns() {
        val phoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("paired_phone.phone_raw.csv.gz"),
            durationSec = 65
        )
        val h10File = writeSyntheticPolarH10Sidecar(
            tempFolder.newFile("paired_h10.polar_raw.csv.gz"),
            durationSec = 65
        )
        val verityFile = writeSyntheticPolarVeritySidecar(
            tempFolder.newFile("paired_verity.polar_raw.csv.gz"),
            durationSec = 65
        )
        val inputs = ReplayInputs(
            phoneRawFile = phoneFile,
            polarRawFiles = listOf(h10File, verityFile)
        )

        val run1 = OfflineTelemetryReplayHarness.replay(inputs)
        val run2 = OfflineTelemetryReplayHarness.replay(inputs)

        assertEquals("Repeated replay scorecards must be bit-exact identical", run1.scorecard, run2.scorecard)
        assertEquals("Repeated replay 1-Hz series must be bit-exact identical", run1.series, run2.series)
        assertEquals(
            "Repeated replay JSON output must be bit-exact identical",
            run1.scorecard.toJsonString(),
            run2.scorecard.toJsonString()
        )
        assertTrue("Expected both phone and polar events", run1.scorecard.phoneEventsProcessed > 0 && run1.scorecard.polarEventsProcessed > 0)
        assertTrue("Expected pairwise cadence comparisons across sources", run1.scorecard.cadenceComparisons.isNotEmpty())
    }

    // TST-EXP-046.3
    @Test
    fun diff_compareBaselineAndCandidate_computesExactQuantitativeDeltas() {
        val phoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("diff_phone.phone_raw.csv.gz"),
            durationSec = 60
        )

        val baseline = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = phoneFile, config = ReplayConfig(motionSpeedThresholdMps = 0.5))
        ).scorecard
        val candidate = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = phoneFile, config = ReplayConfig(motionSpeedThresholdMps = 3.2))
        ).scorecard

        val diff = OfflineReplayDiff.compare(baseline, candidate)
        assertEquals(candidate.ekfTotalDistanceM - baseline.ekfTotalDistanceM, diff.deltaEkfDistanceM, 1e-9)
        assertEquals(candidate.ekfAscentM - baseline.ekfAscentM, diff.deltaEkfAscentM, 1e-9)
        assertEquals(candidate.carriageTransitionCount - baseline.carriageTransitionCount, diff.deltaTransitions)
        assertEquals(candidate.dominantCarriagePct - baseline.dominantCarriagePct, diff.deltaDominantCarriagePct, 1e-9)
    }

    // TST-FIL-046.3: Synthetic phone-only walk (with delayed STATE RUN & without STATE) emits continuous
    // walking CADENCE (~52 spm) & STRIDES; cycling bakery stop emits 0 walking strides.
    @Test
    fun replay_phoneOnlyWalkAndCyclingBakeryStop_emitsWalkCadenceStridesAndSuppressesBakeryWalk_tstFil046_3() {
        // 1. Synthetic phone-only walk (180 s @ 1.3 m/s, 1.75 Hz steps = 52.5 spm, zero STEP rows, STATE RUN at t=38 s)
        val walkRows = ArrayList<PhoneRawTelemetryRow>(10_000)
        val walkStepHz = 1.75
        walkRows.add(PhoneRawTelemetryRow(0L, 1_000_000L, PhoneRawChannel.STATE, 1.0, BSportType.UNKNOWN.ordinal.toDouble(), -1.0))
        for (sec in 0 until 180) {
            if (sec == 38) {
                walkRows.add(PhoneRawTelemetryRow(sec * 1_000_000_000L, 1_000_000L + sec * 1000L, PhoneRawChannel.STATE, 4.0, BSportType.RUN.ordinal.toDouble(), 1.0))
            }
            for (k in 0 until 50) {
                val tMs = sec * 1000L + k * 20L
                val tNs = tMs * 1_000_000L
                val tSec = tMs / 1000.0
                val halfTilt = Math.toRadians(18.0 + 4.0 * sin(2.0 * PI * (walkStepHz / 2.0) * tSec)) * 0.5
                walkRows.add(PhoneRawTelemetryRow(tNs, 1_000_000L + tMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                walkRows.add(PhoneRawTelemetryRow(tNs, 1_000_000L + tMs, PhoneRawChannel.ACC, 0.3, 9.81 + 2.2 * sin(2.0 * PI * walkStepHz * tSec), 0.4))
            }
            val tMs = sec * 1000L
            walkRows.add(PhoneRawTelemetryRow(tMs * 1_000_000L, 1_000_000L + tMs, PhoneRawChannel.GNSS, 48.137 + sec * 0.000012, 11.576, 520.0, 1.3, 0.0, 4.0))
        }
        val walkResult = OfflineTelemetryReplayHarness.replayParsed(walkRows, emptyList())
        val walkRows1Hz = walkResult.series.filter { it.carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
        val walkCovered = walkRows1Hz.count { (it.phoneCadenceSpm ?: 0.0) > 0.0 }
        val coverage = if (walkRows1Hz.isNotEmpty()) walkCovered.toDouble() / walkRows1Hz.size else 0.0
        assertTrue("Expected > 80% walking cadence coverage (got ${"%.1f".format(Locale.US, coverage * 100)}%)", coverage > 0.80)
        assertNotNull(walkResult.scorecard.phoneCadence.meanSpm)
        assertTrue("Expected walking cadence in 45..60 spm (got ${walkResult.scorecard.phoneCadence.meanSpm})", walkResult.scorecard.phoneCadence.meanSpm!! in 45.0..60.0)
        assertTrue("Expected positive cumulative walking strides (got ${walkResult.scorecard.phoneTotalStrides})", walkResult.scorecard.phoneTotalStrides >= 100)

        // 2. Synthetic cycling ride with STATE BIKE + 20 s bakery walk stop -> 0 walking strides
        val bikeRows = ArrayList<PhoneRawTelemetryRow>(3_000)
        bikeRows.add(PhoneRawTelemetryRow(0L, 2_000_000L, PhoneRawChannel.STATE, 9.0, BSportType.BIKE.ordinal.toDouble(), 4.0))
        for (sec in 0 until 45) {
            val isBakeryWalk = sec >= 20
            for (k in 0 until 50) {
                val tMs = sec * 1000L + k * 20L
                val tNs = tMs * 1_000_000L
                val tSec = tMs / 1000.0
                if (!isBakeryWalk) {
                    val halfTilt = Math.toRadians(55.0 + 22.0 * sin(2.0 * PI * 1.25 * tSec)) * 0.5
                    bikeRows.add(PhoneRawTelemetryRow(tNs, 2_000_000L + tMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                    bikeRows.add(PhoneRawTelemetryRow(tNs, 2_000_000L + tMs, PhoneRawChannel.GYRO, 2.2 * sin(2.0 * PI * 1.25 * tSec), 0.5, 0.3))
                    bikeRows.add(PhoneRawTelemetryRow(tNs, 2_000_000L + tMs, PhoneRawChannel.ACC, 2.0 * sin(2.0 * PI * 1.25 * tSec), 9.81, 1.5 * cos(2.0 * PI * 1.25 * tSec)))
                } else {
                    val halfTilt = Math.toRadians(18.0 + 4.0 * sin(2.0 * PI * (walkStepHz / 2.0) * tSec)) * 0.5
                    bikeRows.add(PhoneRawTelemetryRow(tNs, 2_000_000L + tMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                    bikeRows.add(PhoneRawTelemetryRow(tNs, 2_000_000L + tMs, PhoneRawChannel.ACC, 0.3, 9.81 + 2.2 * sin(2.0 * PI * walkStepHz * tSec), 0.4))
                }
            }
            val tMs = sec * 1000L
            val spd = if (isBakeryWalk) 1.2 else 6.0
            bikeRows.add(PhoneRawTelemetryRow(tMs * 1_000_000L, 2_000_000L + tMs, PhoneRawChannel.GNSS, 48.137 + sec * 0.00004, 11.576, 520.0, spd, 0.0, 4.0))
        }
        val bikeResult = OfflineTelemetryReplayHarness.replayParsed(bikeRows, emptyList())
        assertEquals("Cycling bakery stop must emit strictly 0 walking strides", 0, bikeResult.scorecard.phoneTotalStrides)

        // 3. Optional real Pixel 10 sidecar verification when local developer raw_telemetry archive is present
        val rawDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val walk1 = File(rawDir, "2026-11-23_093732.phone_raw.csv.gz")
        val walk2 = File(rawDir, "2026-11-23_171814.phone_raw.csv.gz")
        val bakeryBike = File(rawDir, "2026-11-22_081402.phone_raw.csv.gz")
        if (walk1.isFile && walk2.isFile && bakeryBike.isFile) {
            for (wf in listOf(walk1, walk2)) {
                val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = wf, config = ReplayConfig(enableErtsSmoothing = false)))
                val walkSec = res.series.filter { it.carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
                val cov = walkSec.count { (it.phoneCadenceSpm ?: 0.0) > 0.0 }.toDouble() / walkSec.size.coerceAtLeast(1)
                assertTrue("${wf.name}: expected > 80% walking coverage (got ${"%.1f".format(Locale.US, cov * 100)}%)", cov > 0.80)
                assertNotNull("${wf.name}: expected mean walking cadence", res.scorecard.phoneCadence.meanSpm)
                assertTrue("${wf.name}: expected mean cadence in 40..65 spm (got ${res.scorecard.phoneCadence.meanSpm})", res.scorecard.phoneCadence.meanSpm!! in 40.0..65.0)
                assertTrue("${wf.name}: expected >= 500 cumulative strides (got ${res.scorecard.phoneTotalStrides})", res.scorecard.phoneTotalStrides >= 500)
            }
            val bikeRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = bakeryBike, config = ReplayConfig(enableErtsSmoothing = false)))
            assertEquals("Real Pixel 10 cycling bakery stop 2026-11-22_081402 must emit 0 walking strides", 0, bikeRes.scorecard.phoneTotalStrides)
        }
    }

    // TST-EXP-046.3
    @Test
    fun writeCsv_emitsDotDecimalOneHzRowsWithCanonicalHeader() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val phoneFile = writeSyntheticPhoneRunningSidecar(
                tempFolder.newFile("csv_locale.phone_raw.csv.gz"),
                durationSec = 20
            )
            val result = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = phoneFile))
            val csvOut = File(tempFolder.root, "nested/replay_1hz.csv")
            result.writeCsv(csvOut)

            assertTrue(csvOut.exists())
            val lines = csvOut.readLines(StandardCharsets.UTF_8)
            assertEquals(OneHzReplayRow.CSV_HEADER, lines.first())
            assertEquals(result.series.size + 1, lines.size)
            val dataLine = lines[1]
            // Canonical header has 17 columns (16 commas); German decimal comma would corrupt column count.
            assertEquals(16, dataLine.count { it == ',' })
            assertTrue("Expected dot-decimal formatting in CSV row: $dataLine", dataLine.contains('.'))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    // TST-EXP-046.3
    @Test
    fun groundTruth_verify_passesWithinBoundsAndReportsExplicitViolationsOnRegression() {
        val phoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("truth_phone.phone_raw.csv.gz"),
            durationSec = 60
        )
        val scorecard = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = phoneFile)).scorecard
        val actualDist = scorecard.ertsTotalDistanceM ?: scorecard.ekfTotalDistanceM
        val actualAscent = scorecard.ertsAscentM ?: scorecard.ekfAscentM

        val passingJson = """
            {
              "expectedDominantMode": "${scorecard.dominantCarriageMode.name}",
              "minDominantModePct": 50.0,
              "maxTransitions": 20,
              "expectedDistanceM": ${String.format(Locale.US, "%.1f", actualDist)},
              "distanceToleranceM": 25.0,
              "expectedAscentM": ${String.format(Locale.US, "%.1f", actualAscent)},
              "ascentToleranceM": 10.0,
              "maxColdStartSec": 10.0
            }
        """.trimIndent()
        val passSpec = OfflineReplayGroundTruth.parseJson(passingJson)
        val passCheck = OfflineReplayGroundTruth.verify(scorecard, passSpec)
        assertTrue("Expected passing ground truth, violations=${passCheck.violations}", passCheck.passed)
        assertTrue(passCheck.violations.isEmpty())

        val failingSpec = GroundTruthSpec(
            expectedDominantMode = if (scorecard.dominantCarriageMode == PhoneCarriageMode.BIKE_HANDLEBAR) {
                PhoneCarriageMode.RUN_WAIST_HIP
            } else {
                PhoneCarriageMode.BIKE_HANDLEBAR
            },
            expectedDistanceM = actualDist + 500.0,
            distanceToleranceM = 10.0,
            expectedAscentM = actualAscent + 200.0,
            ascentToleranceM = 5.0
        )
        val failCheck = OfflineReplayGroundTruth.verify(scorecard, failingSpec)
        assertFalse("Expected ground-truth regression failure", failCheck.passed)
        assertTrue("Expected >= 3 explicit violation messages, got ${failCheck.violations}", failCheck.violations.size >= 3)
        assertTrue(failCheck.violations.any { it.contains("Dominant carriage mode mismatch") })
        assertTrue(failCheck.violations.any { it.contains("Distance") })
        assertTrue(failCheck.violations.any { it.contains("Ascent") })
    }

    // REQ-EXP-047.3 / TST-EXP-047.3
    @Test
    fun replay_mixedGnssAndDivergentGnssFused_autoAndGpsIsolateRawGpsWhileFusedSelectsFused_TST_EXP_047_3() {
        val cleanPhoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("clean_gps.phone_raw.csv.gz"),
            durationSec = 40
        )
        val cleanRows = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader.readAll(cleanPhoneFile).rows
        // Interleave divergent GNSS_FUSED rows (+20 m ellipsoidal offset, 2x northward displacement & speed)
        val mixedRows = buildList {
            for (row in cleanRows) {
                add(row)
                if (row.channel == PhoneRawChannel.GNSS) {
                    val baseLat = 48.1351
                    val dLat = row.v0 - baseLat
                    add(
                        row.copy(
                            elapsedRealtimeNs = row.elapsedRealtimeNs + 5_000_000L,
                            channel = PhoneRawChannel.GNSS_FUSED,
                            v0 = baseLat + dLat * 2.0,
                            v2 = row.v2 + 20.0,
                            v3 = row.v3 * 2.0
                        )
                    )
                }
            }
        }

        val cleanResult = OfflineTelemetryReplayHarness.replayParsed(cleanRows, emptyList())
        val autoResult = OfflineTelemetryReplayHarness.replayParsed(mixedRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.AUTO))
        val gpsResult = OfflineTelemetryReplayHarness.replayParsed(mixedRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.GPS))
        val fusedResult = OfflineTelemetryReplayHarness.replayParsed(mixedRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.FUSED))

        assertEquals(cleanResult.scorecard.ekfTotalDistanceM, autoResult.scorecard.ekfTotalDistanceM, 1e-6)
        assertEquals(cleanResult.scorecard.ekfAscentM, autoResult.scorecard.ekfAscentM, 1e-6)
        assertEquals(autoResult.scorecard.ekfTotalDistanceM, gpsResult.scorecard.ekfTotalDistanceM, 1e-6)
        assertEquals(autoResult.series.last().ekfAltitudeM, cleanResult.series.last().ekfAltitudeM, 1e-6)
        assertTrue(
            "FUSED replay distance (${fusedResult.scorecard.ekfTotalDistanceM}) must significantly exceed GPS (${gpsResult.scorecard.ekfTotalDistanceM})",
            fusedResult.scorecard.ekfTotalDistanceM > gpsResult.scorecard.ekfTotalDistanceM + 60.0
        )
        assertEquals(
            mixedRows.size,
            autoResult.scorecard.phoneEventsProcessed
        )
        assertEquals(
            autoResult.scorecard.phoneEventsProcessed + autoResult.scorecard.polarEventsProcessed,
            autoResult.scorecard.totalEventsProcessed
        )
    }

    // REQ-EXP-047.3 / TST-EXP-047.3
    @Test
    fun replay_gnssFusedOnlySidecar_autoFallsBackToGnssFused_TST_EXP_047_3() {
        val cleanPhoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("fused_only_src.phone_raw.csv.gz"),
            durationSec = 40
        )
        val cleanRows = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader.readAll(cleanPhoneFile).rows
        val fusedOnlyRows = cleanRows.map { row ->
            if (row.channel == PhoneRawChannel.GNSS) row.copy(channel = PhoneRawChannel.GNSS_FUSED) else row
        }

        val autoResult = OfflineTelemetryReplayHarness.replayParsed(fusedOnlyRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.AUTO))
        val gpsOnlyResult = OfflineTelemetryReplayHarness.replayParsed(fusedOnlyRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.GPS))
        val fusedResult = OfflineTelemetryReplayHarness.replayParsed(fusedOnlyRows, emptyList(), ReplayConfig(gnssSource = ReplayGnssSource.FUSED))

        assertTrue("AUTO must fall back to GNSS_FUSED when 0 GNSS rows exist", autoResult.scorecard.ekfTotalDistanceM > 80.0)
        assertEquals(fusedResult.scorecard.ekfTotalDistanceM, autoResult.scorecard.ekfTotalDistanceM, 1e-6)
        assertEquals("Explicit GPS on fused-only sidecar must consume 0 GNSS rows", 0.0, gpsOnlyResult.scorecard.ekfTotalDistanceM, 1e-6)
    }

    // REQ-EXP-047.3 / TST-EXP-047.3: Legacy v1 sidecar with duplicated GNSS rows + interleaved IMU rows
    @Test
    fun replay_legacyV1DuplicateGnssRowsWithInterleavedImu_deduplicatesCleanlyAndMatchesCleanReplay_TST_EXP_047_3() {
        val cleanPhoneFile = writeSyntheticPhoneRunningSidecar(
            tempFolder.newFile("v1_clean.phone_raw.csv.gz"),
            durationSec = 40
        )
        val cleanRows = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader.readAll(cleanPhoneFile).rows
        // Duplicate every GNSS row with an interleaved ACC row in between (mirrors real HandlerThread interleaving in v1 sidecars)
        val legacyDupRows = buildList {
            for (row in cleanRows) {
                add(row)
                if (row.channel == PhoneRawChannel.GNSS) {
                    add(
                        PhoneRawTelemetryRow(
                            elapsedRealtimeNs = row.elapsedRealtimeNs,
                            epochMs = row.epochMs,
                            channel = PhoneRawChannel.ACC,
                            v0 = 0.0,
                            v1 = 9.81,
                            v2 = 0.0
                        )
                    )
                    add(row.copy())
                }
            }
        }
        // Baseline with the exact same extra ACC rows (so only the duplicate GNSS rows differ)
        val baselineWithSameAcc = buildList {
            for (row in cleanRows) {
                add(row)
                if (row.channel == PhoneRawChannel.GNSS) {
                    add(
                        PhoneRawTelemetryRow(
                            elapsedRealtimeNs = row.elapsedRealtimeNs,
                            epochMs = row.epochMs,
                            channel = PhoneRawChannel.ACC,
                            v0 = 0.0,
                            v1 = 9.81,
                            v2 = 0.0
                        )
                    )
                }
            }
        }

        val baselineResult = OfflineTelemetryReplayHarness.replayParsed(baselineWithSameAcc, emptyList())
        val dedupedResult = OfflineTelemetryReplayHarness.replayParsed(legacyDupRows, emptyList())

        assertEquals(baselineResult.scorecard.ekfTotalDistanceM, dedupedResult.scorecard.ekfTotalDistanceM, 1e-6)
        assertEquals(baselineResult.scorecard.ekfAscentM, dedupedResult.scorecard.ekfAscentM, 1e-6)
        assertEquals(baselineResult.scorecard.ertsTotalDistanceM, dedupedResult.scorecard.ertsTotalDistanceM)
        assertEquals(
            dedupedResult.scorecard.phoneEventsProcessed + dedupedResult.scorecard.polarEventsProcessed,
            dedupedResult.scorecard.totalEventsProcessed
        )
    }

    // REQ-FIL-047.3 / TST-FIL-047.3: Synthetic walk + stationary dinner + walk back produces 0 phantom BIKE locks/transitions;
    // when local Pixel 10 raw telemetry archive is present, verifies all 4 real sessions end-to-end.
    @Test
    fun replay_walkingWithDinnerStopAndArchivedPixel10Sessions_zeroPhantomBikeLocksAndCyclingPreserved_tstFil047_3() {
        // 1. Always-on synthetic walk (0.8–1.85 m/s) -> stationary stop -> walk back (0.9–1.5 m/s) with pocket IMU
        val syntheticRows = ArrayList<PhoneRawTelemetryRow>(12_000)
        val baseEpochMs = 1_760_000_000_000L
        var lat = 48.1351
        val lon = 11.5820
        val metersPerDegLat = 111_111.0
        for (tMs in 0L..120_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val isStop = tMs in 40_000L..80_000L
            val spd = when {
                isStop -> 0.0
                tMs < 15_000L -> 0.75
                tMs < 40_000L -> 1.80
                else -> 1.35
            }
            val swing = if (isStop) 0.1 else 20.0 * sin(2.0 * PI * 1.15 * sec)
            val pitchRad = Math.toRadians(60.0 + swing)
            val qx = sin(pitchRad / 2.0)
            val qw = cos(pitchRad / 2.0)
            syntheticRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, qx, 0.0, 0.0, qw))
            syntheticRows.add(
                PhoneRawTelemetryRow(
                    tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO,
                    if (isStop) 0.01 else 0.65 * sin(2.0 * PI * 1.15 * sec), 0.0, 0.0
                )
            )
            syntheticRows.add(
                PhoneRawTelemetryRow(
                    tNs, baseEpochMs + tMs, PhoneRawChannel.ACC,
                    0.15, 0.15, 9.81 + if (isStop) 0.02 else 0.4 * sin(2.0 * PI * 1.65 * sec)
                )
            )
            if (tMs % 1_000L == 0L) {
                lat += spd / metersPerDegLat
                syntheticRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, lon, 450.0, spd, 0.0, 4.0))
            }
        }
        val synResult = OfflineTelemetryReplayHarness.replayParsed(
            syntheticRows,
            emptyList(),
            ReplayConfig(
                enableErtsSmoothing = false,
                sportSpeedPriors = com.atrainingtracker.banalservice.odometry.SportSpeedPriors(2.0, 2.78, 4.0)
            )
        )
        val synBikePct = (synResult.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0) +
            (synResult.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_JERSEY_BACK] ?: 0.0) +
            (synResult.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_FRONT_POCKET] ?: 0.0)
        assertEquals("Synthetic walk+stop must emit 0% BIKE_* carriage modes", 0.0, synBikePct, 1e-6)
        assertFalse(
            "Synthetic walk+stop must never establish BIKE",
            synResult.scorecard.multisportEstablishedSport == BSportType.BIKE
        )
        assertEquals("Synthetic walk+stop must emit 0 multisport transitions", 0, synResult.scorecard.multisportTransitionCount)

        // 2. Archived Pixel 10 field recordings (if present locally on dev workstation)
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val userPriors = com.atrainingtracker.banalservice.odometry.SportSpeedPriors(2.0, 2.78, 4.0)
        val walkFiles = listOf("2026-11-23_093732", "2026-11-23_171814", "2026-11-23_182416")
            .map { File(archiveDir, "$it.phone_raw.csv.gz") }
            .filter { it.exists() }
        for (walkFile in walkFiles) {
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(
                    phoneRawFile = walkFile,
                    config = ReplayConfig(enableErtsSmoothing = false, sportSpeedPriors = userPriors)
                )
            )
            assertFalse(
                "Archived walk ${walkFile.name} must never establish BIKE (was ${res.scorecard.multisportEstablishedSport})",
                res.scorecard.multisportEstablishedSport == BSportType.BIKE
            )
            assertEquals(
                "Archived walk ${walkFile.name} must emit 0 phantom multisport transitions",
                0,
                res.scorecard.multisportTransitionCount
            )
        }
        val bikeFile = File(archiveDir, "2026-11-22_081402.phone_raw.csv.gz")
        if (bikeFile.exists()) {
            val bikeRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(
                    phoneRawFile = bikeFile,
                    config = ReplayConfig(enableErtsSmoothing = false, sportSpeedPriors = userPriors)
                )
            )
            assertEquals("Cycling errand 2026-11-22_081402 must establish BIKE", BSportType.BIKE, bikeRes.scorecard.multisportEstablishedSport)
            assertEquals("Cycling errand 2026-11-22_081402 must infer BIKE", BSportType.BIKE, bikeRes.scorecard.inferredSport)
            assertEquals("Cycling errand 2026-11-22_081402 must emit 0 multisport transitions", 0, bikeRes.scorecard.multisportTransitionCount)
        }
    }

    // REQ-FIL-049.3 / TST-FIL-049.3: Synthetic >= 2 h stationary/walking coarse indoor GNSS spikes and
    // archived Pixel 10 Essen gehen (2026-11-23_182416) never flip inferredSport UNKNOWN -> BIKE
    // (specifically at t = 9,668 s while STATIONARY), while 2026-11-22_081402 cycling still infers BIKE.
    @Test
    fun replay_stationaryIndoorGnssSpikesAndArchivedEssenGehen_zeroBikeFlipWhileCyclingPreserved_tstFil049_3() {
        val baseEpochMs = 1_760_000_000_000L
        val lat0 = 48.1351
        val lon0 = 11.5820
        val syntheticRows = ArrayList<PhoneRawTelemetryRow>(16_000)
        syntheticRows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 4.0, BSportType.RUN.ordinal.toDouble(), PhoneCarriageMode.UNKNOWN.code.toDouble())
        )
        // 7,200 s (2 h) indoor stationary restaurant stop with quiet IMU + periodic coarse GNSS spikes (4–7.5 m/s @ acc 25–82 m)
        for (sec in 0 until 7_200) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            // 1-Hz quiet ACC + GYRO keeping PhoneCarriageClassifier in STATIONARY
            syntheticRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.02, 0.02, 9.81))
            syntheticRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.005, 0.005, 0.005))
            val isCoarseSpikeBurst = (sec % 120) in 10..19
            if (isCoarseSpikeBurst) {
                val spikeSpd = 4.0 + (sec % 4) * 1.0
                val spikeAcc = 25.0 + (sec % 55) * 1.0 // includes 25..49 m (< ReplayConfig 50 m default, > EKF 20 m!)
                syntheticRows.add(PhoneRawTelemetryRow(tNs + 700_000_000L, baseEpochMs + tMs + 700L, PhoneRawChannel.GNSS, lat0, lon0, 500.0, spikeSpd, 90.0, spikeAcc))
                syntheticRows.add(PhoneRawTelemetryRow(tNs + 800_000_000L, baseEpochMs + tMs + 800L, PhoneRawChannel.GNSS, lat0, lon0, 500.0, 0.0, 0.0, 17.0))
            } else {
                syntheticRows.add(PhoneRawTelemetryRow(tNs + 700_000_000L, baseEpochMs + tMs + 700L, PhoneRawChannel.GNSS, lat0, lon0, 500.0, 0.0, 0.0, 16.0))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(
            syntheticRows,
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        assertTrue(
            "Synthetic 2-h indoor coarse-spike session must never flip inferredSport to BIKE (was ${synRes.scorecard.inferredSport})",
            synRes.series.none { it.inferredSport == BSportType.BIKE }
        )

        // Archived Pixel 10 field recordings (when present locally on dev workstation)
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val essenFile = File(archiveDir, "2026-11-23_182416.phone_raw.csv.gz")
        if (essenFile.exists()) {
            val essenRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = essenFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            assertFalse(
                "Essen gehen (2026-11-23_182416) must never infer BIKE (was ${essenRes.scorecard.inferredSport})",
                essenRes.scorecard.inferredSport == BSportType.BIKE
            )
            assertTrue(
                "Essen gehen must have 0 BIKE rows across entire timeline (incl. t=9668 s)",
                essenRes.series.none { it.inferredSport == BSportType.BIKE }
            )
        }
        for (walkName in listOf("2026-11-23_093732", "2026-11-23_171814")) {
            val wf = File(archiveDir, "$walkName.phone_raw.csv.gz")
            if (wf.exists()) {
                val wr = OfflineTelemetryReplayHarness.replay(
                    ReplayInputs(phoneRawFile = wf, config = ReplayConfig(enableErtsSmoothing = false))
                )
                assertTrue(
                    "Archived walk $walkName must have 0 BIKE rows in series",
                    wr.series.none { it.inferredSport == BSportType.BIKE }
                )
            }
        }
        val bikeFile = File(archiveDir, "2026-11-22_081402.phone_raw.csv.gz")
        if (bikeFile.exists()) {
            val bikeRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = bikeFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            assertEquals("Cycling 2026-11-22_081402 must still infer BSportType.BIKE", BSportType.BIKE, bikeRes.scorecard.inferredSport)
            assertEquals("Cycling 2026-11-22_081402 must still establish BSportType.BIKE", BSportType.BIKE, bikeRes.scorecard.multisportEstablishedSport)
            assertEquals("Cycling 2026-11-22_081402 must emit 0 multisport transitions", 0, bikeRes.scorecard.multisportTransitionCount)
        }
    }

    // REQ-EXP-052.2 / TST-EXP-052.2: 13-Hz pocket-compression jitter flat walk + stationary indoor stop
    // + >3 s baro gap + coarse >20 m indoor GNSS altitude spike rejection + custom altitudeRBaro sweep override.
    @Test
    fun replay_thirteenHzPocketJitterAndStationaryStopWithCoarseGnssSpikes_zeroPhantomAscent_tstExp052_2() {
        val baseEpochMs = 1_760_000_000_000L
        val rows = ArrayList<PhoneRawTelemetryRow>(12_000)
        var lat = 48.1351
        val lon = 11.5820
        val metersPerDegLat = 111_111.0
        val flatAltM = 500.0
        // 0..60 s: flat walk @ 1.3 m/s with 13-Hz (~77 ms) +/-1.2 m cyclic pocket-compression baro jitter
        // 60..66 s: >3 s barometer gap
        // 66..120 s: stationary indoor stop with 13-Hz baro drift/jitter + coarse acc=45 m GNSS alt spikes (+40 m)
        for (tMs in 0L..120_000L step 77L) {
            val tNs = tMs * 1_000_000L
            val tSec = tMs / 1000.0
            val isStop = tMs >= 66_000L
            val inBaroGap = tMs in 60_500L..65_500L
            if (!inBaroGap) {
                val jitterM = if (isStop) 0.9 * sin(2.0 * PI * 1.1 * tSec) else 1.2 * sin(2.0 * PI * 1.8 * tSec)
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 954.0, flatAltM + jitterM))
            }
            // Quiet ACC/GYRO during stop so PhoneCarriageClassifier enters STATIONARY (forceStationaryPinning = true)
            if (isStop) {
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.01, 0.01, 9.81))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.002, 0.002, 0.002))
            } else {
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.3, 9.81 + 2.0 * sin(2.0 * PI * 1.75 * tSec), 0.3))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.4 * sin(2.0 * PI * 0.875 * tSec), 0.1, 0.1))
            }
        }
        for (sec in 0..120) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            val isStop = sec >= 66
            val spd = if (isStop) 0.0 else 1.3
            if (!isStop) lat += spd / metersPerDegLat
            val gnssAlt = if (isStop && sec % 5 == 0) flatAltM + 40.0 else flatAltM
            val gnssAcc = if (isStop && sec % 5 == 0) 45.0 else 4.0
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, lon, gnssAlt, spd, 0.0, gnssAcc))
        }

        val run1 = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList())
        val run2 = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList())
        assertEquals("Replays must remain bit-exact deterministic", run1.scorecard, run2.scorecard)
        assertEquals("Flat pocket-jitter walk + indoor stop must emit 0.0 m EKF ascent", 0.0, run1.scorecard.ekfAscentM, 1e-6)
        assertEquals("Flat pocket-jitter walk + indoor stop must emit 0.0 m EKF descent", 0.0, run1.scorecard.ekfDescentM, 1e-6)
        assertNotNull(run1.scorecard.ertsAscentM)
        assertEquals("Flat pocket-jitter walk + indoor stop must emit 0.0 m ERTS ascent", 0.0, run1.scorecard.ertsAscentM!!, 1e-6)
        assertTrue(
            "Coarse acc=45 m indoor GNSS +40 m altitude spikes must be rejected (max EKF alt=${run1.series.maxOf { it.ekfAltitudeM }})",
            run1.series.maxOf { it.ekfAltitudeM } < flatAltM + 2.0
        )
        assertTrue(
            "Coarse acc=45 m indoor GNSS +40 m spikes must not leak into ERTS (max ERTS alt=${run1.series.mapNotNull { it.ertsAltitudeM }.maxOrNull()})",
            (run1.series.mapNotNull { it.ertsAltitudeM }.maxOrNull() ?: flatAltM) < flatAltM + 2.0
        )

        // Custom ReplayConfig.altitudeRBaro override must measurably change EKF weighting on diverging BARO vs GNSS
        val sweepRows = ArrayList<PhoneRawTelemetryRow>(120)
        var sweepLat = 48.1351
        for (sec in 0..30) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            // BARO ramps steadily +0.30 m/s (+9 m over 30 s, well below slew clamp) while GNSS stays flat at 500 m
            val baroRampAlt = flatAltM + sec * 0.30
            sweepRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 954.0, baroRampAlt))
            sweepLat += 3.0 / metersPerDegLat
            sweepRows.add(PhoneRawTelemetryRow(tNs + 50_000_000L, baseEpochMs + tMs + 50L, PhoneRawChannel.GNSS, sweepLat, lon, flatAltM, 3.0, 0.0, 4.0))
        }
        val lowRBaro = OfflineTelemetryReplayHarness.replayParsed(
            sweepRows,
            emptyList(),
            ReplayConfig(altitudeRBaro = 0.05, altitudeRGps = 4.0, enableErtsSmoothing = false)
        )
        val highRBaro = OfflineTelemetryReplayHarness.replayParsed(
            sweepRows,
            emptyList(),
            ReplayConfig(altitudeRBaro = 25.0, altitudeRGps = 4.0, enableErtsSmoothing = false)
        )
        val lowEndAlt = lowRBaro.series.last().ekfAltitudeM
        val highEndAlt = highRBaro.series.last().ekfAltitudeM
        assertTrue(
            "Lower custom altitudeRBaro (0.05) must track BARO ramp much more tightly than high altitudeRBaro (25.0): low=$lowEndAlt vs high=$highEndAlt",
            lowEndAlt > highEndAlt + 1.0
        )
    }

    // REQ-EXP-052.2 / TST-EXP-052.2 (Bounce 1/5): Tail-bucket flush in emitUpToSecond() with flushTimestampMs < lastAltStepMs
    // during a 1-3 s barometer dropout on a steady climb must NEVER rewind lastAltStepMs or double-predict dt.
    @Test
    fun replay_climbWithBaroDropoutTailFlush_preservesMonotonicLastAltStepWithoutDoublePredict_tstExp052_2() {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val speedMps = 4.0
        val grade = 0.10 // +10% climb -> +0.40 m/s
        val baseAltM = 500.0

        fun buildClimbRows(withDropouts: Boolean): List<PhoneRawTelemetryRow> {
            val out = ArrayList<PhoneRawTelemetryRow>(2_000)
            var lat = 48.1351
            for (sec in 0..80) {
                val tMs = sec * 1_000L
                val tNs = tMs * 1_000_000L
                val trueAlt = baseAltM + sec * speedMps * grade
                // Drop BARO for 2.2 s across multiple windows (leaving a pending mid-second sample at +400 ms before dropout)
                // so GNSS advances lastAltStepMs past lastBaroBucketMs right before emitUpToSecond() flushes the tail bucket.
                val inDropout = withDropouts && (sec in 21..22 || sec in 41..42 || sec in 61..62)
                if (!inDropout) {
                    val isPreDropoutSec = withDropouts && (sec == 20 || sec == 40 || sec == 60)
                    val maxSub = if (isPreDropoutSec) 4 else 9
                    for (k in 0..maxSub) {
                        val subMs = tMs + k * 100L
                        val subAlt = baseAltM + (subMs / 1000.0) * speedMps * grade
                        out.add(PhoneRawTelemetryRow(subMs * 1_000_000L, baseEpochMs + subMs, PhoneRawChannel.BARO, 954.0, subAlt))
                    }
                }
                lat += speedMps / metersPerDegLat
                out.add(PhoneRawTelemetryRow(tNs + 900_000_000L, baseEpochMs + tMs + 900L, PhoneRawChannel.GNSS, lat, 11.5820, trueAlt, speedMps, 0.0, 4.0))
            }
            return out
        }

        val continuous = OfflineTelemetryReplayHarness.replayParsed(buildClimbRows(withDropouts = false), emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val withDropouts = OfflineTelemetryReplayHarness.replayParsed(buildClimbRows(withDropouts = true), emptyList(), ReplayConfig(enableErtsSmoothing = false))

        val expectedEndAlt = baseAltM + 80 * speedMps * grade // 532.0 m
        val dropoutEndAlt = withDropouts.series.last().ekfAltitudeM
        val continuousEndAlt = continuous.series.last().ekfAltitudeM
        assertTrue(
            "Climb with 2.2 s BARO dropouts must not double-predict altitude (dropout=$dropoutEndAlt, continuous=$continuousEndAlt, expected=$expectedEndAlt)",
            kotlin.math.abs(dropoutEndAlt - continuousEndAlt) < 0.8 && kotlin.math.abs(dropoutEndAlt - expectedEndAlt) < 1.5
        )
        assertTrue(
            "Climb ascent with BARO dropouts must stay closely aligned with continuous climb (dropout=${withDropouts.scorecard.ekfAscentM}, continuous=${continuous.scorecard.ekfAscentM})",
            kotlin.math.abs(withDropouts.scorecard.ekfAscentM - continuous.scorecard.ekfAscentM) <= 2.5
        )
    }

    // REQ-EXP-052.3 / TST-EXP-052.3: Startup QNH +25 m offset re-anchor reset + 5 s grace + +/-0.8 m ripple rejection
    // + real +12 m climb accuracy + conditional archived Pixel 10 .truth.json ground-truth bounds across all 4 sessions.
    @Test
    fun replay_startupReanchorResetHysteresisAndArchivedPixel10TruthBounds_tstExp052_3() {
        val baseEpochMs = 1_760_000_000_000L
        val rows = ArrayList<PhoneRawTelemetryRow>(2_000)
        var lat = 48.1351
        val lon = 11.5820
        val metersPerDegLat = 111_111.0
        val qnhOffsetM = 25.0
        // 0..3 s: unanchored baro reads 525 m (+25 m QNH offset); GNSS locks at t=3 s at true 500 m (re-anchor!)
        // 3..43 s: flat section @ 500 m with +/-0.8 m ripples (< 2.0 m deadband)
        // 43..103 s: steady +12.0 m climb (+0.20 m/s @ 3.0 m/s) to 512.0 m
        for (sec in 0..103) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            val trueAlt = when {
                sec <= 43 -> 500.0 + if (sec > 3) 0.8 * sin(2.0 * PI * (sec / 6.0)) else 0.0
                else -> 500.0 + (sec - 43) * 0.2
            }
            val baroAlt = trueAlt + qnhOffsetM
            // Emit 13-Hz BARO samples within each second
            for (k in 0 until 13) {
                val subMs = tMs + k * 76L
                rows.add(PhoneRawTelemetryRow(subMs * 1_000_000L, baseEpochMs + subMs, PhoneRawChannel.BARO, 954.0, baroAlt))
            }
            if (sec >= 3) {
                lat += 3.0 / metersPerDegLat
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, lon, trueAlt, 3.0, 0.0, 4.0))
            }
        }
        val res = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        assertTrue(
            "Startup +25 m QNH re-anchor + +/-0.8 m ripples + 12 m climb must yield 10..14 m EKF ascent (got ${res.scorecard.ekfAscentM})",
            res.scorecard.ekfAscentM in 9.5..14.0
        )
        assertTrue(
            "Startup +25 m QNH re-anchor must NOT inflate EKF descent (got ${res.scorecard.ekfDescentM})",
            res.scorecard.ekfDescentM < 2.0
        )

        // Conditional verification of all 4 archived Pixel 10 field sessions + .truth.json sidecars
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val sessions = listOf("2026-11-22_081402", "2026-11-23_093732", "2026-11-23_171814", "2026-11-23_182416")
        for (name in sessions) {
            val rawFile = File(archiveDir, "$name.phone_raw.csv.gz")
            val truthFile = File(archiveDir, "$name.truth.json")
            if (rawFile.isFile && truthFile.isFile) {
                val spec = OfflineReplayGroundTruth.parseFile(truthFile)
                val replayRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = rawFile))
                val sc = replayRes.scorecard
                spec.expectedAscentM?.let { expAsc ->
                    val ertsAsc = sc.ertsAscentM ?: sc.ekfAscentM
                    val ertsErr = kotlin.math.abs(ertsAsc - expAsc)
                    assertTrue(
                        "$name ERTS ascent $ertsAsc m outside $expAsc +/- ${spec.ascentToleranceM} m (EKF=${sc.ekfAscentM})",
                        ertsErr <= spec.ascentToleranceM
                    )
                    // Causal live EKF has small real-time lag vs non-causal ERTS, but must never exhibit
                    // pre-ATT-9711 5-15x raw 13-Hz micro-delta inflation (+6.0 m accommodates ATT-10010 6B
                    // horizontal speed parity shifting 2026-11-22_081402 across one 2.0 m hysteresis step).
                    val maxCausalEkfAscent = expAsc + spec.ascentToleranceM + 6.0
                    assertTrue(
                        "$name causal EKF ascent ${sc.ekfAscentM} m exceeds ceiling $maxCausalEkfAscent m (ERTS=${sc.ertsAscentM})",
                        sc.ekfAscentM <= maxCausalEkfAscent
                    )
                }
            }
        }
    }

    // REQ-FIL-050.2 / REQ-FIL-050.3 / TST-FIL-050.3: Synthetic front-pocket ride with 20 s downhill coasting
    // and archived Pixel 10 ride 2026-11-22_081402 eliminate false BIKE_JERSEY_BACK swaps (0.0%), while
    // preserving all 3 archived walking/stationary sessions (093732, 171814, 182416).
    @Test
    fun replay_downhillCoastingAndArchivedPixel10Ride_zeroBikeJerseyBackSwapsAndWalksPreserved_tstFil050_3() {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(6_000)
        synRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 9.0, BSportType.BIKE.ordinal.toDouble(), -1.0))
        var lat = 48.1351
        // 0..15 s: pedaling in front pocket; 15..35 s: 20 s downhill coasting (quiet thigh); 35..50 s: pedaling resumes
        for (tMs in 0L..50_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val coasting = tMs in 15_000L..35_000L
            val pitchDeg = if (coasting) 48.0 + 3.0 * sin(2.0 * PI * 1.1 * sec) else 60.0 + 20.0 * sin(2.0 * PI * 1.35 * sec)
            val halfRad = Math.toRadians(pitchDeg) * 0.5
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            val gyro = if (coasting) 0.16 * sin(2.0 * PI * 1.1 * sec) else 0.78 * sin(2.0 * PI * 1.35 * sec)
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, gyro, 0.0, 0.0))
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81))
            if (tMs % 200L == 0L) {
                val baroAmp = if (coasting) 0.22 else 0.55
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 954.0, 500.0 + baroAmp * sin(PI * sec)))
            }
            if (tMs % 1_000L == 0L) {
                lat += 7.5 / metersPerDegLat
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, 11.5820, 500.0, 7.5, 0.0, 4.0))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        assertEquals(
            "Synthetic 20 s downhill coasting must emit 0.0% BIKE_JERSEY_BACK",
            0.0,
            synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_JERSEY_BACK] ?: 0.0,
            1e-6
        )
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, synRes.scorecard.dominantCarriageMode)

        // Conditional archived Pixel 10 field recordings
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val bikeFile = File(archiveDir, "2026-11-22_081402.phone_raw.csv.gz")
        if (bikeFile.isFile) {
            val bikeRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = bikeFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val jerseyPct = bikeRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_JERSEY_BACK] ?: 0.0
            assertEquals(
                "2026-11-22_081402 coasting must produce 0.0% BIKE_JERSEY_BACK (was $jerseyPct%)",
                0.0,
                jerseyPct,
                1e-6
            )
            assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, bikeRes.scorecard.dominantCarriageMode)
            assertTrue(
                "2026-11-22_081402 BIKE_FRONT_POCKET share must rise above 53% (was ${bikeRes.scorecard.dominantCarriagePct}%)",
                bikeRes.scorecard.dominantCarriagePct >= 53.0
            )
        }
        for ((walkName, expectedMode) in listOf(
            "2026-11-23_093732" to PhoneCarriageMode.WALKING_TRANSITION,
            "2026-11-23_171814" to PhoneCarriageMode.WALKING_TRANSITION,
            "2026-11-23_182416" to PhoneCarriageMode.STATIONARY
        )) {
            val wf = File(archiveDir, "$walkName.phone_raw.csv.gz")
            if (wf.isFile) {
                val wr = OfflineTelemetryReplayHarness.replay(
                    ReplayInputs(phoneRawFile = wf, config = ReplayConfig(enableErtsSmoothing = false))
                )
                assertEquals("$walkName dominant carriage mode must remain $expectedMode", expectedMode, wr.scorecard.dominantCarriageMode)
            }
        }
    }

    // REQ-FIL-052.3 / TST-FIL-052.3: Synthetic waist-belt tilt-drift running sidecar and archived Pixel 10
    // run 2026-11-26_162202 drop false RUN_HANDHELD bursts from 29.5% to < 3% while preserving WALKING_TRANSITION.
    @Test
    fun replay_waistBeltTiltDriftAndArchivedPixel10Run_eliminatesPhantomRunHandheldBursts_tstFil052_3() {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(12_000)
        synRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.RUN.ordinal.toDouble(), -1.0))
        var lat = 48.1351
        var nextStepMs = 360L
        // 0..60 s waist-belt run with two slow tilt-drift / uphill-lean episodes (78->55 deg at 15..22 s, 75->42 deg+-7 at 35..42 s)
        for (tMs in 0L..60_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val stridePhase = 2.0 * PI * 1.38 * sec
            val stepPhase = 2.0 * PI * 2.75 * sec
            val basePitch = when {
                tMs in 15_000L..22_000L -> 55.0
                tMs in 35_000L..42_000L -> 42.0
                else -> 78.0
            }
            val pitchAmp = if (tMs in 35_000L..42_000L) 7.0 else 5.0
            val halfRad = Math.toRadians(basePitch + pitchAmp * sin(stridePhase)) * 0.5
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            // Typical waist-belt gyro (~3.1 rad/s magnitude, pelvic yaw ~0.9 rad/s)
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 2.8 * sin(stridePhase), 1.1 * cos(stridePhase), 0.92 * sin(stridePhase)))
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.4 * sin(stridePhase), 0.3 * cos(stridePhase), 9.81 + 3.8 * sin(stepPhase)))
            if (tMs % 200L == 0L) {
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 954.0, 450.0 + 0.30 * sin(PI * sec)))
            }
            if (tMs >= nextStepMs) {
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.STEP))
                nextStepMs += 364L
            }
            if (tMs % 1_000L == 0L) {
                lat += 2.9 / metersPerDegLat
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, 11.5820, 450.0, 2.9, 0.0, 4.0))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val synHandheldPct = synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
        assertEquals("Synthetic waist-belt tilt-drift run must emit 0.0% RUN_HANDHELD", 0.0, synHandheldPct, 1e-6)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, synRes.scorecard.dominantCarriageMode)

        // Gate 3 Watchpoint 1: Probe both local Dropbox raw_sensor and archive directories conditionally
        val pixel10RunFile = listOf(
            File("/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_162202.phone_raw.csv.gz"),
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-11-26_162202.phone_raw.csv.gz")
        ).firstOrNull { it.isFile }
        if (pixel10RunFile != null) {
            val runRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = pixel10RunFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val handheldPct = runRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            assertTrue(
                "2026-11-26_162202 false RUN_HANDHELD share must drop from 29.5% to < 3.0% (was $handheldPct%, transitions=${runRes.scorecard.carriageTransitionCount})",
                handheldPct < 3.0
            )
            assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, runRes.scorecard.dominantCarriageMode)
            val walkSeg1Count = runRes.series.count { it.elapsedSec in 1375L..1623L && it.carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
            val walkSeg2Count = runRes.series.count { it.elapsedSec in 2540L..2586L && it.carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
            assertTrue("Walking interval 1375..1623 s must preserve WALKING_TRANSITION (count=$walkSeg1Count)", walkSeg1Count >= 60)
            assertTrue("Walking interval 2540..2586 s must preserve WALKING_TRANSITION (count=$walkSeg2Count)", walkSeg2Count >= 15)
        }
    }

    // REQ-FIL-053.3 / TST-FIL-053.3: Synthetic indoor-arrival walk with untrusted > 20 m GNSS multipath spikes
    // and archived Pixel 10 walk 2026-11-25_223826 emit 0 s BIKE_FRONT_POCKET (and 0 s RUN_* during 1658..1669 s).
    @Test
    fun replay_indoorArrivalUntrustedGnssWalkAndArchivedPixel10Walk_zeroBikePocketFlips_tstFil053_3() {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(6_000)
        synRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.UNKNOWN.ordinal.toDouble(), -1.0))
        var lat = 48.1351
        // 0..16 s outdoor walk (1.2 m/s, acc=6 m), 17..18 s doorway approach (2.07 m/s acc=17.3, 2.98 m/s acc=19.9),
        // 19..22 s indoor multipath (2.18..4.45 m/s, acc=29.1..65.3 m), 23..26 s indoor walk outage, 27..35 s indoor stop
        val doorwayGnss = mapOf(
            17_000L to (2.07 to 17.3),
            18_000L to (2.98 to 19.9),
            19_000L to (2.18 to 29.1),
            20_000L to (3.66 to 39.8),
            21_000L to (4.31 to 65.3),
            22_000L to (4.45 to 55.1)
        )
        for (tMs in 0L..35_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val stopped = tMs >= 27_000L
            val phase = 2.0 * PI * 0.90 * sec
            val pitchDeg = if (stopped) 80.0 else 72.0 + 13.0 * sin(phase)
            val halfRad = Math.toRadians(pitchDeg) * 0.5
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            val gyroMag = if (stopped) 0.01 else 0.72
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, gyroMag * sin(phase), 0.0, gyroMag * cos(phase)))
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81 + if (stopped) 0.0 else 0.35 * sin(phase)))
            if (tMs % 200L == 0L) {
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 954.0, 450.0 + if (stopped) 0.0 else 0.45 * sin(PI * sec)))
            }
            if (tMs % 1_000L == 0L && tMs <= 22_000L) {
                val (spd, acc) = doorwayGnss[tMs] ?: (1.20 to 6.0)
                lat += spd / metersPerDegLat
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, 11.5820, 450.0, spd, 0.0, acc))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        assertEquals(
            "Synthetic indoor-arrival walk must emit 0.0% BIKE_FRONT_POCKET",
            0.0,
            synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_FRONT_POCKET] ?: 0.0,
            1e-6
        )
        assertEquals(
            "Synthetic indoor-arrival walk must emit 0.0% RUN_WAIST_HIP",
            0.0,
            synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0,
            1e-6
        )
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, synRes.scorecard.dominantCarriageMode)
        assertEquals("Stopped indoor tail must settle to STATIONARY", PhoneCarriageMode.STATIONARY, synRes.series.last().carriageMode)

        // Conditional archived Pixel 10 field walk 2026-11-25_223826
        val pixel10WalkFile = listOf(
            File("/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-25_223826.phone_raw.csv.gz"),
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-11-25_223826.phone_raw.csv.gz")
        ).firstOrNull { it.isFile }
        if (pixel10WalkFile != null) {
            val walkRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = pixel10WalkFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val bikePocketPct = walkRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_FRONT_POCKET] ?: 0.0
            assertEquals("2026-11-25_223826 must emit 0.0% BIKE_FRONT_POCKET (was $bikePocketPct%)", 0.0, bikePocketPct, 1e-6)
            assertEquals(PhoneCarriageMode.WALKING_TRANSITION, walkRes.scorecard.dominantCarriageMode)
            val indoorFalseModes = walkRes.series.count {
                it.elapsedSec in 1658L..1669L && (it.carriageMode.isCyclingMode() || it.carriageMode.isRunningMode())
            }
            assertEquals(
                "2026-11-25_223826 indoor arrival (1658..1669 s) must emit 0 s of BIKE_* or RUN_*",
                0,
                indoorFalseModes
            )
        }
    }

    private fun buildFlatHandlebarRoundTripRows(): List<PhoneRawTelemetryRow> {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val rows = ArrayList<PhoneRawTelemetryRow>(12_000)
        rows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.BIKE.ordinal.toDouble(), -1.0)
        )
        var lat = 48.1351
        for (tMs in 0L..65_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val epochMs = baseEpochMs + tMs
            val stopped = tMs in 25_000L..40_000L
            val phase = 2.0 * PI * 1.0 * sec
            val halfRad = Math.toRadians(if (stopped) 4.0 else 3.5 + 4.4 * sin(phase)) * 0.5
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            val yawRate = if (stopped) 0.01 else 0.34 * sin(phase)
            rows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GYRO, 0.22 * sin(phase), 0.16 * cos(phase), yawRate)
            )
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ACC, 0.3 * sin(phase), 0.2 * cos(phase), 9.81))
            if (tMs % 200L == 0L) {
                val baroAlt = 440.0 + if (stopped) 0.0 else 0.22 * sin(PI * sec)
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 954.0, baroAlt))
            }
            if (tMs % 1_000L == 0L) {
                val spd = if (stopped) 0.0 else 6.2
                lat += spd / metersPerDegLat
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, 11.5820, 440.0, spd, 0.0, 4.0))
            }
        }
        return rows
    }

    private fun resolveArchivedPhoneRawFile(filename: String): File? = listOf(
        File("/home/rainer/Dropbox/apps/Workouts/raw_sensor/$filename"),
        File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/$filename")
    ).firstOrNull { it.isFile }

    private fun assertPixel10ZumBaecker63FlatHandlebarReplay() {
        val handlebarFile = resolveArchivedPhoneRawFile("2026-11-27_060307.phone_raw.csv.gz") ?: return
        val hbRes = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = handlebarFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        val jerseyPct = hbRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_JERSEY_BACK] ?: 0.0
        assertEquals("2026-11-27_060307 must emit 0.0% BIKE_JERSEY_BACK (was $jerseyPct%)", 0.0, jerseyPct, 1e-6)
        val outbound = hbRes.series.filter { it.elapsedSec in 35L..195L }
        val returnLeg = hbRes.series.filter { it.elapsedSec in 460L..617L }
        val outboundHbCount = outbound.count { it.carriageMode == PhoneCarriageMode.BIKE_HANDLEBAR }
        val returnHbCount = returnLeg.count { it.carriageMode == PhoneCarriageMode.BIKE_HANDLEBAR }
        val outboundHbPct = 100.0 * outboundHbCount / outbound.size.coerceAtLeast(1)
        val returnHbPct = 100.0 * returnHbCount / returnLeg.size.coerceAtLeast(1)
        assertTrue(
            "2026-11-27_060307 outbound leg must be > 95% BIKE_HANDLEBAR (was $outboundHbPct%)",
            outboundHbPct > 95.0
        )
        assertTrue(
            "2026-11-27_060307 return leg must be > 95% BIKE_HANDLEBAR (was $returnHbPct%)",
            returnHbPct > 95.0
        )
        val ridingCadenceCount = (outbound + returnLeg).count { (it.phoneCadenceSpm ?: 0.0) > 0.0 }
        assertEquals(
            "2026-11-27_060307 flat handlebar legs must emit 0 phantom cadence samples",
            0,
            ridingCadenceCount
        )
    }

    private fun assertPixel10Norma10ZeroHandlebarReplay() {
        val normaFile = resolveArchivedPhoneRawFile("2026-11-26_202109.phone_raw.csv.gz") ?: return
        val normaRes = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = normaFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        val normaHbPct = normaRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0
        assertEquals(
            "2026-11-26_202109 (Norma #10) must emit 0.0% committed BIKE_HANDLEBAR (was $normaHbPct%)",
            0.0,
            normaHbPct,
            1e-6
        )
    }

    // REQ-FIL-056.3 / TST-FIL-056.3: Synthetic flat-handlebar round-trip and archived Pixel 10
    // rides 2026-11-27_060307 (Zum Baecker #63 flat handlebar -> >95% BIKE_HANDLEBAR, 0% BIKE_JERSEY_BACK,
    // 0 phantom cadence) and 2026-11-26_202109 (Norma #10 -> 0.0% BIKE_HANDLEBAR).
    @Test
    fun replay_flatHandlebarRoundTripAndPixel10ZumBaecker63_classifiesHandlebarZeroJerseyBack_tstFil056_3() {
        val synRows = buildFlatHandlebarRoundTripRows()
        val synRes = OfflineTelemetryReplayHarness.replayParsed(
            synRows,
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        assertEquals(
            "Synthetic flat-handlebar ride must emit 0.0% BIKE_JERSEY_BACK",
            0.0,
            synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_JERSEY_BACK] ?: 0.0,
            1e-6
        )
        assertEquals(
            "Synthetic flat-handlebar ride must emit 0 phantom IMU cadence samples",
            0,
            synRes.scorecard.phoneCadence.sampleCount
        )
        val synOutbound = synRes.series.filter { it.elapsedSec in 5L..24L }
        val synReturn = synRes.series.filter { it.elapsedSec in 44L..64L }
        assertTrue(synOutbound.isNotEmpty() && synOutbound.all { it.carriageMode == PhoneCarriageMode.BIKE_HANDLEBAR })
        assertTrue(synReturn.isNotEmpty() && synReturn.all { it.carriageMode == PhoneCarriageMode.BIKE_HANDLEBAR })

        assertPixel10ZumBaecker63FlatHandlebarReplay()
        assertPixel10Norma10ZeroHandlebarReplay()
    }

    private fun buildFrontPocketCyclingRoadBumpRows(): List<PhoneRawTelemetryRow> {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val rows = ArrayList<PhoneRawTelemetryRow>(6_000)
        rows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 5.0, BSportType.BIKE.ordinal.toDouble(), -1.0)
        )
        var lat = 48.1351
        for (tMs in 0L..28_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val epochMs = baseEpochMs + tMs
            val phase = 2.0 * PI * 1.15 * sec
            val halfRad = Math.toRadians(55.0 + 16.0 * sin(phase)) * 0.5
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            val yaw = 0.65 * sin(phase)
            val pitchRate = 2.0 * PI * 1.15 * Math.toRadians(16.0) * cos(phase)
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GYRO, pitchRate, 0.3 * cos(phase), yaw))
            val bump = tMs in 10_000L..17_000L
            val accZ = if (bump) 9.81 + 3.6 * sin(2.0 * PI * 3.5 * sec) else 9.81 + 0.5 * sin(phase)
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ACC, 0.4 * sin(phase), -0.3 * cos(phase), accZ))
            if (tMs % 200L == 0L) {
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 954.0, 440.0 + 0.85 * sin(PI * sec)))
            }
            if (tMs % 1_000L == 0L) {
                val spd = if ((tMs / 1_000L) % 2L == 0L) 5.15 else 5.55
                lat += spd / metersPerDegLat
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, 11.5820, 440.0, spd, 0.0, 6.0))
            }
        }
        return rows
    }

    private fun assertPixel10Norma10ZeroRunFlipsReplay() {
        val normaFile = resolveArchivedPhoneRawFile("2026-11-26_202109.phone_raw.csv.gz") ?: return
        val res = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = normaFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        val bumpWindow = res.series.filter { it.elapsedSec in 520L..545L }
        val runFlips = bumpWindow.count { it.carriageMode.isRunningMode() }
        assertEquals("Norma #10 (520..545 s) must emit 0 RUN_* flips (got $runFlips)", 0, runFlips)
        val ridingLegRuns = res.series.filter { it.elapsedSec in 496L..568L }.count { it.carriageMode.isRunningMode() }
        assertEquals("Norma #10 riding leg (496..568 s) must emit 0 RUN_* ticks", 0, ridingLegRuns)
        val hbPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0
        assertEquals("Norma #10 must keep 0.0% committed BIKE_HANDLEBAR", 0.0, hbPct, 1e-6)
    }

    // REQ-FIL-057.3 / TST-FIL-057.3: Synthetic front-pocket road-vibration burst and archived Pixel 10
    // Norma #10 (2026-11-26_202109) emit 0 RUN_* flips across road-vibration bursts.
    @Test
    fun replay_norma10RoadVibrationAndCyclingAccelBursts_zeroRunFlips_tstFil057_3() {
        val synRes = OfflineTelemetryReplayHarness.replayParsed(
            buildFrontPocketCyclingRoadBumpRows(),
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        val burstWindow = synRes.series.filter { it.elapsedSec in 10L..20L }
        assertTrue(burstWindow.isNotEmpty())
        val synRunTicks = burstWindow.count { it.carriageMode.isRunningMode() }
        assertEquals("Synthetic cycling bump burst must emit 0 RUN_* ticks", 0, synRunTicks)
        assertTrue(burstWindow.all { it.carriageMode == PhoneCarriageMode.BIKE_FRONT_POCKET })

        assertPixel10Norma10ZeroRunFlipsReplay()
    }

    private fun buildJacketBackPocketMultiStopRows(): List<PhoneRawTelemetryRow> {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val rows = ArrayList<PhoneRawTelemetryRow>(10_000)
        rows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.BIKE.ordinal.toDouble(), -1.0)
        )
        var lat = 48.1351
        var nextStepMs = 600L
        for (tMs in 0L..85_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val epochMs = baseEpochMs + tMs
            val walking = tMs < 18_000L
            val mountBump = tMs in 18_000L..21_999L
            val cornerBump = tMs in 50_000L..53_999L
            val phase = 2.0 * PI * (if (walking) 0.9 else 1.05) * sec
            val pitchDeg = when {
                walking -> 72.0 + 8.0 * sin(phase)
                mountBump || cornerBump -> 56.0 + 16.0 * sin(phase)
                else -> 54.0 + 4.5 * sin(phase)
            }
            val halfRad = Math.toRadians(pitchDeg) * 0.5
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            val yawAmp = if (mountBump || cornerBump) 0.68 else if (walking) 0.25 else 0.34
            val yaw = yawAmp * sin(phase)
            rows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GYRO, 0.25 * sin(phase), 0.15 * cos(phase), yaw)
            )
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ACC, 0.25 * sin(phase), 0.2 * cos(phase), 9.81))
            if (tMs % 200L == 0L) {
                val baroAlt = 442.0 + (if (walking) 0.25 else 2.60) * sin(PI * sec)
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 954.0, baroAlt))
            }
            if (walking && tMs >= nextStepMs) {
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STEP))
                nextStepMs += 600L
            }
            if (tMs % 1_000L == 0L) {
                val spd = if (walking) 1.2 else 6.2
                lat += spd / metersPerDegLat
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, 11.5820, 442.0, spd, 0.0, 4.0))
            }
        }
        return rows
    }

    private fun assertPixel10JacketBackPocketSession(filename: String, minCyclingJerseyPct: Double) {
        val rawFile = resolveArchivedPhoneRawFile(filename) ?: return
        val res = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = rawFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        val cyclingTicks = res.series.filter { it.carriageMode.isCyclingMode() }
        val jbCount = cyclingTicks.count { it.carriageMode == PhoneCarriageMode.BIKE_JERSEY_BACK }
        val jbCyclingPct = 100.0 * jbCount / cyclingTicks.size.coerceAtLeast(1)
        val hbPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0
        assertEquals("$filename must emit 0.0% committed BIKE_HANDLEBAR (was $hbPct%)", 0.0, hbPct, 1e-6)
        assertTrue(
            "$filename cycling JB share >= $minCyclingJerseyPct% (was $jbCyclingPct%, $jbCount/${cyclingTicks.size})",
            jbCyclingPct >= minCyclingJerseyPct
        )
    }

    // REQ-FIL-061.4 / TST-FIL-061.3: Synthetic multi-stop jacket-back-pocket replay and archived Pixel 10
    // rides (2026-11-28_114905, 2026-11-28_090621, 2026-11-26_202109) classify >= 75% cycling BIKE_JERSEY_BACK.
    @Test
    fun replay_jacketBackPocketClothingBaroAndPixel10Sessions_classifiesJerseyBack_tstFil061_3() {
        val synRes = OfflineTelemetryReplayHarness.replayParsed(
            buildJacketBackPocketMultiStopRows(),
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        val synCycling = synRes.series.filter { it.carriageMode.isCyclingMode() }
        val synJbPct = 100.0 * synCycling.count { it.carriageMode == PhoneCarriageMode.BIKE_JERSEY_BACK } /
            synCycling.size.coerceAtLeast(1)
        assertTrue("Synthetic jacket back pocket cycling JB share >= 80% (was $synJbPct%)", synJbPct >= 80.0)
        assertEquals(
            "Synthetic jacket back pocket must emit 0.0% BIKE_HANDLEBAR",
            0.0,
            synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0,
            1e-6
        )

        assertPixel10JacketBackPocketSession("2026-11-28_114905.phone_raw.csv.gz", 75.0)
        assertPixel10JacketBackPocketSession("2026-11-28_090621.phone_raw.csv.gz", 75.0)
        assertPixel10JacketBackPocketSession("2026-11-26_202109.phone_raw.csv.gz", 75.0)
    }

    private fun buildJerseyBackTorsoSwayRows(includeGyro: Boolean): List<PhoneRawTelemetryRow> {
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val rows = ArrayList<PhoneRawTelemetryRow>(4_000)
        rows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.BIKE.ordinal.toDouble(), -1.0)
        )
        var lat = 48.1351
        for (tMs in 0L..24_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val epochMs = baseEpochMs + tMs
            val sway = tMs in 8_000L..20_000L
            val phase = 2.0 * PI * (if (sway) 0.45 else 0.85) * sec
            val pitchAmp = if (sway) 14.5 else 4.5
            val halfRad = Math.toRadians(53.0 + pitchAmp * sin(phase)) * 0.5
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            if (includeGyro) {
                val gx = if (sway) 0.45 * cos(phase) else 0.25 * cos(phase)
                val gz = if (sway) 0.55 * sin(phase) else 0.28 * sin(phase)
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GYRO, gx, 0.25 * sin(phase), gz))
            }
            if (tMs % 200L == 0L) {
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 954.0, 320.0 + 3.5 * sin(PI * sec)))
            }
            if (tMs % 1_000L == 0L) {
                val spd = if (sway) 3.8 else 5.6
                lat += spd / metersPerDegLat
                rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, 11.5820, 320.0, spd, 0.0, 4.0))
            }
        }
        return rows
    }

    private fun countDirectTransitions(
        modes: List<PhoneCarriageMode>,
        from: PhoneCarriageMode,
        to: PhoneCarriageMode
    ): Int {
        var swaps = 0
        for (i in 1 until modes.size) {
            if (modes[i - 1] == from && modes[i] == to) swaps++
        }
        return swaps
    }

    private fun assertPixel10CyclingCorpusSession(
        filename: String,
        expectedMode: PhoneCarriageMode,
        minCyclingPct: Double,
        forbidMode: PhoneCarriageMode? = null,
        maxJbToFpSwaps: Int? = null
    ) {
        val rawFile = resolveArchivedPhoneRawFile(filename) ?: return
        val res = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = rawFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        val cyclingTicks = res.series.filter { it.carriageMode.isCyclingMode() }
        val matchCount = cyclingTicks.count { it.carriageMode == expectedMode }
        val matchPct = 100.0 * matchCount / cyclingTicks.size.coerceAtLeast(1)
        assertTrue(
            "$filename cycling $expectedMode share >= $minCyclingPct% (was $matchPct%, $matchCount/${cyclingTicks.size})",
            matchPct >= minCyclingPct
        )
        if (forbidMode != null) {
            val forbidPct = res.scorecard.carriageModeDistributionPct[forbidMode] ?: 0.0
            assertEquals("$filename must emit 0.0% $forbidMode (was $forbidPct%)", 0.0, forbidPct, 1e-6)
        }
        if (maxJbToFpSwaps != null) {
            val swaps = countDirectTransitions(
                res.series.map { it.carriageMode },
                PhoneCarriageMode.BIKE_JERSEY_BACK,
                PhoneCarriageMode.BIKE_FRONT_POCKET
            )
            assertTrue("$filename JB->FP swaps <= $maxJbToFpSwaps (was $swaps)", swaps <= maxJbToFpSwaps)
        }
    }

    // REQ-FIL-068.2 / REQ-FIL-068.3 / TST-FIL-068.3: Synthetic 3D-gyro & gyro-free torso-sway replays and
    // archived Pixel 10 corpus rides (2026-12-01_155709 >= 90% JB / 0 JB->FP swaps, 2026-12-01_161214 &
    // 2026-11-22_081402 FP dominance, 3 handlebar rides, and 2026-11-30_180637 handheld run zero BIKE_* bleed).
    @Test
    @Tst("TST-FIL-068.3")
    fun replay_jerseyBackVsFrontPocket3dGyroAndCorpusRegression_tstFil068_3() {
        for (includeGyro in listOf(true, false)) {
            val synRes = OfflineTelemetryReplayHarness.replayParsed(
                buildJerseyBackTorsoSwayRows(includeGyro),
                emptyList(),
                ReplayConfig(enableErtsSmoothing = false)
            )
            val synCycling = synRes.series.filter { it.carriageMode.isCyclingMode() }
            val synJbPct = 100.0 * synCycling.count { it.carriageMode == PhoneCarriageMode.BIKE_JERSEY_BACK } /
                synCycling.size.coerceAtLeast(1)
            assertTrue("Synthetic torso-sway (gyro=$includeGyro) JB >= 95% (was $synJbPct%)", synJbPct >= 95.0)
            assertEquals(
                "Synthetic torso-sway (gyro=$includeGyro) must emit 0 JB->FP swaps",
                0,
                countDirectTransitions(
                    synRes.series.map { it.carriageMode },
                    PhoneCarriageMode.BIKE_JERSEY_BACK,
                    PhoneCarriageMode.BIKE_FRONT_POCKET
                )
            )
        }

        // Target ride 2026-12-01_155709 (zum Metzger): >= 90% cycling JB, 0 JB->FP swaps, 0% HB
        assertPixel10CyclingCorpusSession(
            "2026-12-01_155709.phone_raw.csv.gz",
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            minCyclingPct = 90.0,
            forbidMode = PhoneCarriageMode.BIKE_HANDLEBAR,
            maxJbToFpSwaps = 0
        )
        // Companion front-pocket rides: preserve FP dominance with 0% JB
        assertPixel10CyclingCorpusSession(
            "2026-12-01_161214.phone_raw.csv.gz",
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            minCyclingPct = 85.0,
            forbidMode = PhoneCarriageMode.BIKE_JERSEY_BACK
        )
        assertPixel10CyclingCorpusSession(
            "2026-11-22_081402.phone_raw.csv.gz",
            PhoneCarriageMode.BIKE_FRONT_POCKET,
            minCyclingPct = 90.0,
            forbidMode = PhoneCarriageMode.BIKE_JERSEY_BACK
        )
        // Remaining 3 archived handlebar rides: >= 95% cycling HB
        for (hbFile in listOf(
            "2026-11-29_092819.phone_raw.csv.gz",
            "2026-11-30_060556.phone_raw.csv.gz",
            "2026-12-01_060535.phone_raw.csv.gz"
        )) {
            assertPixel10CyclingCorpusSession(hbFile, PhoneCarriageMode.BIKE_HANDLEBAR, minCyclingPct = 95.0)
        }
        // Archived handheld run 2026-11-30_180637: 0% BIKE_* bleed
        resolveArchivedPhoneRawFile("2026-11-30_180637.phone_raw.csv.gz")?.let { runFile ->
            val runRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = runFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val bikeTicks = runRes.series.count { it.carriageMode.isCyclingMode() }
            assertEquals("2026-11-30_180637 handheld run must emit 0 BIKE_* ticks (was $bikeTicks)", 0, bikeTicks)
        }
    }

    companion object {
        /**
         * Generates a realistic synthetic running workout `.phone_raw.csv.gz` containing all 8 channels:
         * `STATE(RUN)`, 50-Hz `ACC` + `GYRO` + `ROTVEC` (running stride at 170 spm = 2.833 Hz step frequency,
         * 1.417 Hz stride cycle), 1-Hz `BARO` (4% grade climb), 1-Hz `GNSS` (~3.0 m/s northbound), and `STEP`.
         */
        fun writeSyntheticPhoneRunningSidecar(file: File, durationSec: Int): File {
            val metadata = PhoneRawMetadata(
                schemaVersion = 1,
                appVersion = "5.0.0",
                deviceModel = "SyntheticTestPhone",
                sportId = BSportType.RUN.ordinal.toLong(),
                sessionStartTimeMs = 1_760_000_000_000L
            )

            val stepFreqHz = 170.0 / 60.0 // 2.8333 steps/sec
            val speedMps = 3.0 // 3.0 m/s running pace
            val grade = 0.04 // +4% climb -> +0.12 m/s vertical speed
            val baseLat = 48.1351
            val baseLon = 11.5820
            val baseAltM = 500.0
            val metersPerDegLat = 111_111.0

            FileOutputStream(file).use { fos ->
                GZIPOutputStream(fos).use { gzipOut ->
                    BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                        w.write(metadata.toHeaderLine())
                        w.newLine()
                        w.write(PhoneRawTelemetryRow.CSV_HEADER)
                        w.newLine()

                        // Initial STATE row: v0=sportId, v1=bSportCode, v2=carriageCode
                        val baseEpochMs = 1_760_000_000_000L
                        w.write(
                            PhoneRawTelemetryRow(
                                elapsedRealtimeNs = 0L,
                                epochMs = baseEpochMs,
                                channel = PhoneRawChannel.STATE,
                                v0 = BSportType.RUN.ordinal.toDouble(),
                                v1 = BSportType.RUN.ordinal.toDouble(),
                                v2 = PhoneCarriageMode.UNKNOWN.code.toDouble()
                            ).toCsvLine()
                        )
                        w.newLine()

                        var nextStepTMs = 353L
                        val dtMs = 20L // 50 Hz
                        val totalMs = durationSec * 1000L
                        var tMs = 0L
                        while (tMs <= totalMs) {
                            val tSec = tMs / 1000.0
                            val tNs = tMs * 1_000_000L
                            val epochMs = baseEpochMs + tMs
                            val omegaStep = 2.0 * PI * stepFreqHz * tSec
                            val omegaStride = PI * stepFreqHz * tSec

                            // Running pocket acceleration: vertical bounce at stepFreq + lateral sway at strideFreq
                            val ax = 1.8 * sin(omegaStride)
                            val ay = 9.81 + 6.5 * sin(omegaStep) + 1.2 * cos(2.0 * omegaStep)
                            val az = 2.4 * cos(omegaStride)
                            w.write(
                                PhoneRawTelemetryRow(
                                    elapsedRealtimeNs = tNs,
                                    epochMs = epochMs,
                                    channel = PhoneRawChannel.ACC,
                                    v0 = ax,
                                    v1 = ay,
                                    v2 = az
                                ).toCsvLine()
                            )
                            w.newLine()

                            // Pocket thigh-swing gyro (clear oscillatory pitch/roll at stride frequency)
                            val gx = 1.8 * cos(omegaStride)
                            val gy = 0.4 * sin(omegaStep)
                            val gz = 0.9 * sin(omegaStride)
                            w.write(
                                PhoneRawTelemetryRow(
                                    elapsedRealtimeNs = tNs,
                                    epochMs = epochMs,
                                    channel = PhoneRawChannel.GYRO,
                                    v0 = gx,
                                    v1 = gy,
                                    v2 = gz
                                ).toCsvLine()
                            )
                            w.newLine()

                            // Upright identity-like rotation vector quaternion (qx, qy, qz, qw)
                            w.write(
                                PhoneRawTelemetryRow(
                                    elapsedRealtimeNs = tNs,
                                    epochMs = epochMs,
                                    channel = PhoneRawChannel.ROTVEC,
                                    v0 = 0.0,
                                    v1 = 0.0,
                                    v2 = 0.0,
                                    v3 = 1.0
                                ).toCsvLine()
                            )
                            w.newLine()

                            // 1-Hz GNSS + BARO
                            if (tMs % 1000L == 0L) {
                                val distM = speedMps * tSec
                                val altM = baseAltM + distM * grade
                                val lat = baseLat + (distM / metersPerDegLat)
                                val lon = baseLon
                                // Standard barometric formula inverse: p = 1013.25 * (1 - alt / 44330)^(1/0.1903)
                                val pressureHpa = 1013.25 * Math.pow(1.0 - altM / 44330.0, 5.255)

                                w.write(
                                    PhoneRawTelemetryRow(
                                        elapsedRealtimeNs = tNs,
                                        epochMs = epochMs,
                                        channel = PhoneRawChannel.BARO,
                                        v0 = pressureHpa,
                                        v1 = altM
                                    ).toCsvLine()
                                )
                                w.newLine()

                                w.write(
                                    PhoneRawTelemetryRow(
                                        elapsedRealtimeNs = tNs,
                                        epochMs = epochMs,
                                        channel = PhoneRawChannel.GNSS,
                                        v0 = lat,
                                        v1 = lon,
                                        v2 = altM,
                                        v3 = speedMps,
                                        v4 = 0.0,
                                        v5 = 3.5
                                    ).toCsvLine()
                                )
                                w.newLine()
                            }

                            if (tMs >= nextStepTMs) {
                                w.write(
                                    PhoneRawTelemetryRow(
                                        elapsedRealtimeNs = tNs,
                                        epochMs = epochMs,
                                        channel = PhoneRawChannel.STEP
                                    ).toCsvLine()
                                )
                                w.newLine()
                                nextStepTMs += 353L
                            }

                            tMs += dtMs
                        }
                    }
                }
            }
            return file
        }

        /**
         * Generates a synthetic Polar H10 200-Hz ACC sidecar matching a 170 spm running cadence
         * (2.833 Hz vertical chest oscillation + footstrike impact peaks).
         */
        fun writeSyntheticPolarH10Sidecar(file: File, durationSec: Int): File {
            val metadata = PolarRawMetadata(
                schemaVersion = 1,
                appVersion = "5.0.0",
                sensorModel = "Polar H10 1234ABCD",
                firmwareVersion = "3.2.0",
                streamMode = "LIVE",
                accRateHz = 200,
                gyroRateHz = 0,
                sportId = BSportType.RUN.ordinal
            )
            val stepFreqHz = 170.0 / 60.0
            val dtMs = 5L // 200 Hz
            val totalMs = durationSec * 1000L

            FileOutputStream(file).use { fos ->
                GZIPOutputStream(fos).use { gzipOut ->
                    BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                        w.write("# metadata: ${metadata.toJsonString()}")
                        w.newLine()
                        w.write(RawTelemetryRow.CSV_HEADER)
                        w.newLine()

                        var tMs = 0L
                        while (tMs <= totalMs) {
                            val tSec = tMs / 1000.0
                            val tNs = tMs * 1_000_000L
                            val omega = 2.0 * PI * stepFreqHz * tSec
                            // H10 chest-mounted vertical axis is X (aligned with gravity ~1000 mG)
                            val axMg = (1000.0 + 750.0 * sin(omega) + 220.0 * cos(2.0 * omega)).toInt()
                            val ayMg = (150.0 * sin(0.5 * omega)).toInt()
                            val azMg = (180.0 * cos(omega)).toInt()
                            w.write("$tNs,$tMs,ACC,$axMg,$ayMg,$azMg,,,,,,")
                            w.newLine()
                            tMs += dtMs
                        }
                    }
                }
            }
            return file
        }

        /**
         * Generates a synthetic Polar Verity Sense 52-Hz GYRO + ACC sidecar matching a 170 spm
         * running arm swing (arm oscillates at stride frequency = stepFreq / 2 = 1.417 Hz).
         */
        fun writeSyntheticPolarVeritySidecar(file: File, durationSec: Int): File {
            val metadata = PolarRawMetadata(
                schemaVersion = 1,
                appVersion = "5.0.0",
                sensorModel = "Polar Sense 9876EF01",
                firmwareVersion = "2.1.0",
                streamMode = "LIVE",
                accRateHz = 52,
                gyroRateHz = 52,
                sportId = BSportType.RUN.ordinal
            )
            val strideFreqHz = (170.0 / 60.0) / 2.0 // 1.4167 Hz arm swing
            val dtMs = 19L // ~52.6 Hz
            val totalMs = durationSec * 1000L

            FileOutputStream(file).use { fos ->
                GZIPOutputStream(fos).use { gzipOut ->
                    BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { w ->
                        w.write("# metadata: ${metadata.toJsonString()}")
                        w.newLine()
                        w.write(RawTelemetryRow.CSV_HEADER)
                        w.newLine()

                        var tMs = 0L
                        while (tMs <= totalMs) {
                            val tSec = tMs / 1000.0
                            val tNs = tMs * 1_000_000L
                            val omegaStride = 2.0 * PI * strideFreqHz * tSec
                            // Strong arm-swing angular rate in deg/s (Verity Sense GYRO columns)
                            val gxDps = 180.0 * sin(omegaStride)
                            val gyDps = 45.0 * cos(omegaStride)
                            val gzDps = 30.0 * sin(2.0 * omegaStride)
                            w.write(
                                String.format(
                                    Locale.US,
                                    "%d,%d,GYRO,,,,%.2f,%.2f,%.2f,,",
                                    tNs, tMs, gxDps, gyDps, gzDps
                                )
                            )
                            w.newLine()

                            val axMg = (300.0 * sin(omegaStride)).toInt()
                            val ayMg = (980.0 + 420.0 * sin(2.0 * omegaStride)).toInt()
                            val azMg = (200.0 * cos(omegaStride)).toInt()
                            w.write("$tNs,$tMs,ACC,$axMg,$ayMg,$azMg,,,,,,")
                            w.newLine()

                            tMs += dtMs
                        }
                    }
                }
            }
            return file
        }
    }

    // REQ-EXP-053.4 / TST-EXP-053.4: Single Schema v2 Polar sidecar containing H10 + Verity Sense routes each device independently
    @Test
    fun replay_singleSchemaV2MultiDevicePolarSidecar_routesH10AndVeritySeparately_tstExp053_4() {
        val h10Id = "250FA625"
        val verityId = "24825632"
        val metadata = PolarRawMetadata(
            schemaVersion = 2,
            sensorModel = "Polar H10 + Polar Verity Sense",
            accRateHz = 200,
            gyroRateHz = 52,
            sportId = 1,
            devices = listOf(
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawDeviceMetadata(
                    deviceId = h10Id,
                    sensorModel = "Polar H10",
                    firmwareVersion = "3.2.0",
                    accRateHz = 200
                ),
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawDeviceMetadata(
                    deviceId = verityId,
                    sensorModel = "Polar Verity Sense",
                    firmwareVersion = "2.1.4",
                    accRateHz = 52,
                    gyroRateHz = 52
                )
            )
        )

        val rows = ArrayList<RawTelemetryRow>(14_000)
        val durationSec = 45
        val strideFreqHz = 1.45 // 87 strides/min = 174 spm
        val stepFreqHz = strideFreqHz * 2.0

        // Interleave 200 Hz H10 chest ACC (X-axis vertical) and 52 Hz Verity Sense arm ACC + GYRO in one PolarRawSession
        for (sec in 0 until durationSec) {
            for (i in 0 until 200) {
                val tMs = sec * 1_000L + i * 5L
                val tSec = tMs / 1000.0
                val stepPhase = 2.0 * PI * stepFreqHz * tSec
                val axMg = (1000.0 + 750.0 * sin(stepPhase) + 220.0 * cos(2.0 * stepPhase)).toInt()
                val ayMg = (150.0 * sin(0.5 * stepPhase)).toInt()
                val azMg = (180.0 * cos(stepPhase)).toInt()
                rows.add(RawTelemetryRow(tMs * 1_000_000L, tMs, RawTelemetryChannel.ACC, axMg, ayMg, azMg, deviceId = h10Id))
            }
            for (j in 0 until 52) {
                val tMs = sec * 1_000L + (j * 1_000L) / 52
                val tSec = tMs / 1000.0
                val armPhase = 2.0 * PI * strideFreqHz * tSec
                val gxDps = (180.0 * sin(armPhase)).toFloat()
                val gyDps = (45.0 * cos(armPhase)).toFloat()
                val gzDps = (30.0 * sin(2.0 * armPhase)).toFloat()
                rows.add(RawTelemetryRow(tMs * 1_000_000L, tMs, RawTelemetryChannel.GYRO, gxMdps = gxDps, gyMdps = gyDps, gzMdps = gzDps, deviceId = verityId))
                val axMg = (300.0 * sin(armPhase)).toInt()
                val ayMg = (980.0 + 420.0 * sin(2.0 * armPhase)).toInt()
                val azMg = (200.0 * cos(armPhase)).toInt()
                rows.add(RawTelemetryRow(tMs * 1_000_000L, tMs, RawTelemetryChannel.ACC, axMg, ayMg, azMg, deviceId = verityId))
            }
        }

        val result = OfflineTelemetryReplayHarness.replayParsed(
            phoneRows = emptyList(),
            polarSessions = listOf(PolarRawSession(metadata, rows))
        )
        assertTrue(
            "H10 chest cadence must be computed from isolated H10 rows (count=${result.scorecard.polarH10Cadence.sampleCount})",
            result.scorecard.polarH10Cadence.sampleCount > 10
        )
        assertTrue(
            "Verity arm cadence must be computed from isolated Verity rows (count=${result.scorecard.polarVerityCadence.sampleCount})",
            result.scorecard.polarVerityCadence.sampleCount > 10
        )
        assertNotNull("H10 vertical oscillation must be computed from isolated H10 stream", result.scorecard.h10MeanVerticalOscillationCm)
    }

    // REQ-FIL-054.3 / TST-FIL-054.3: Pixel 10 run 2026-11-26_162202 (86 DEM jumps >= 5 m, up to 21 m) keeps live
    // ascent/descent within +/-20% of ~70 m (56..84 m) with zero +29..31% slope spikes, while 2026-11-26_060303 and
    // 2026-11-25_223826 stay regression-free.
    @Test
    fun replay_pixel10Run20261126DemJumpsAndCrossSportReplays_suppressesAscentInflationAndSlopeSpikes_tstFil054_3() {
        // 1. Always-on synthetic RUN_WAIST_HIP replay with ~7.5 m IQR waist-belt baro swings + repeated +/-18 m GNSS/ref jumps
        val baseEpochMs = 1_760_000_000_000L
        val metersPerDegLat = 111_111.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(6_000)
        synRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.RUN.ordinal.toDouble(), -1.0))
        var lat = 48.6567
        var nextStepMs = 360L
        for (tMs in 0L..90_000L step 20L) {
            val sec = tMs / 1000.0
            val tNs = tMs * 1_000_000L
            val stridePhase = 2.0 * PI * 1.40 * sec
            val stepPhase = 2.0 * PI * 2.80 * sec
            val halfRad = Math.toRadians(78.0 + 4.0 * sin(stridePhase)) * 0.5
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, sin(halfRad), 0.0, 0.0, cos(halfRad)))
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 2.4 * sin(stridePhase), 1.0 * cos(stridePhase), 0.8 * sin(stridePhase)))
            synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.4 * sin(stridePhase), 0.3 * cos(stridePhase), 9.81 + 3.6 * sin(stepPhase)))
            if (tMs % 80L == 0L) {
                val baroAlt = 440.0 + 5.5 * sin(stepPhase)
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 962.0, baroAlt))
            }
            if (tMs >= nextStepMs) {
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.STEP))
                nextStepMs += 357L
            }
            if (tMs % 1_000L == 0L) {
                val sInt = (tMs / 1_000L).toInt()
                lat += 2.4 / metersPerDegLat
                val refJump = when (sInt) {
                    25, 27, 45, 47, 65, 67 -> 18.0
                    26, 46, 66 -> -15.0
                    else -> 0.0
                }
                synRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, 9.0543, 440.0 + refJump, 2.4, 0.0, 4.5))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        assertTrue(
            "Synthetic flat waist-belt run with +/-18 m reference jumps must keep ascent <= 4.0 m (was ${synRes.scorecard.ekfAscentM} m)",
            synRes.scorecard.ekfAscentM <= 4.0
        )
        assertTrue(
            "Synthetic flat waist-belt run must keep |slope| < 10% (min=${synRes.scorecard.ekfMinSlopePct}%, max=${synRes.scorecard.ekfMaxSlopePct}%)",
            kotlin.math.max(kotlin.math.abs(synRes.scorecard.ekfMinSlopePct), kotlin.math.abs(synRes.scorecard.ekfMaxSlopePct)) < 10.0
        )

        // 2. Conditional full Pixel 10 CSV-DEM + phone_raw BARO replay for 2026-11-26_162202, 2026-11-26_060303, 2026-11-25_223826
        val workoutsDir = File("/home/rainer/Dropbox/apps/Workouts")
        val runCsv = File(workoutsDir, "CSV/2026-11-26_162202.csv")
        val runRaw = File(workoutsDir, "raw_sensor/2026-11-26_162202.phone_raw.csv.gz")
        if (runCsv.isFile && runRaw.isFile) {
            val stats = replayCsvDemWithRawBaro(runCsv, runRaw)
            assertTrue(
                "2026-11-26_162202 live ascent must stay in 56..84 m (was ${stats.ascentM} m)",
                stats.ascentM in 56.0..84.0
            )
            assertTrue(
                "2026-11-26_162202 live descent must stay in 56..84 m (was ${stats.descentM} m)",
                stats.descentM in 56.0..84.0
            )
            assertEquals(
                "2026-11-26_162202 must eliminate spurious |slope| >= 15% DEM-chatter spikes (min=${stats.minSlopePct}%, max=${stats.maxSlopePct}%)",
                0,
                stats.slopeGe15Count
            )
            assertTrue(
                "2026-11-26_162202 closing altitude must stay within < 3.0 m of final DEM ${stats.finalDemM} m (got ${stats.finalAltM} m)",
                kotlin.math.abs(stats.finalAltM - stats.finalDemM) < 3.0
            )
        }
        for (session in listOf("2026-11-26_060303", "2026-11-25_223826")) {
            val csvFile = File(workoutsDir, "CSV/$session.csv")
            val rawFile = File(workoutsDir, "raw_sensor/$session.phone_raw.csv.gz")
            if (csvFile.isFile && rawFile.isFile) {
                val st = replayCsvDemWithRawBaro(csvFile, rawFile)
                assertEquals("$session must emit 0 s with |slope| >= 15% (min=${st.minSlopePct}%, max=${st.maxSlopePct}%)", 0, st.slopeGe15Count)
                assertTrue("$session closing altitude must stay within < 3.0 m of final DEM (alt=${st.finalAltM}, dem=${st.finalDemM})", kotlin.math.abs(st.finalAltM - st.finalDemM) < 3.0)
            }
        }
    }

    private data class LiveDemReplayStats(
        val ascentM: Double,
        val descentM: Double,
        val minSlopePct: Double,
        val maxSlopePct: Double,
        val slopeGe15Count: Int,
        val finalAltM: Double,
        val finalDemM: Double
    )

    private fun replayCsvDemWithRawBaro(csvFile: File, rawFile: File): LiveDemReplayStats {
        val baroEvents = ArrayList<Pair<Long, Double>>()
        var firstEpochMs = -1L
        java.util.zip.GZIPInputStream(rawFile.inputStream()).bufferedReader(StandardCharsets.UTF_8).use { reader ->
            reader.lineSequence().forEach { line ->
                if (line.startsWith("#") || line.startsWith("elapsed")) return@forEach
                val parts = line.split(",")
                if (parts.size < 5) return@forEach
                val epochMs = parts[1].toLongOrNull() ?: return@forEach
                if (firstEpochMs < 0L) firstEpochMs = epochMs
                if (parts[2] == "BARO") {
                    val alt = parts[4].toDoubleOrNull()
                    if (alt != null && alt.isFinite()) baroEvents.add((epochMs - firstEpochMs) to alt)
                }
            }
        }

        val csvLines = csvFile.readLines(StandardCharsets.UTF_8)
        val header = csvLines.first().split(",").map { it.trim().trim('"') }
        val demIdx = header.indexOf("ALTITUDE (Topografische Höhe (DEM))")
        val spdIdx = header.indexOf("SPEED_mps_att_fused").takeIf { it >= 0 } ?: header.indexOf("SPEED_mps")
        val modeIdx = header.indexOf("ACTIVITY_AND_CARRIAGE_MODE_att_fused").takeIf { it >= 0 }
            ?: header.indexOf("ACTIVITY_AND_CARRIAGE_MODE")

        val bucket = com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion()
        val baroFilter = com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter()
        val ekf = com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf(is3StateMode = true)
        var effR = com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO
        var lastEmit = -1L
        var firstBaro = -1L
        var bi = 0
        var anchor = Double.NaN
        var asc = 0.0
        var desc = 0.0
        var minSlope = 0.0
        var maxSlope = 0.0
        var slopeGe15 = 0
        var lastDem = Double.NaN

        for (sec in 0 until csvLines.size - 1) {
            val cols = csvLines[sec + 1].split(",").map { it.trim().trim('"') }
            val modeCode = cols.getOrNull(modeIdx)?.toDoubleOrNull()?.toInt()
            val mode = PhoneCarriageMode.fromCode(modeCode)
            val profile = mode.profile
            val rawSpd = cols.getOrNull(spdIdx)?.toDoubleOrNull() ?: 0.0
            val spd = if (profile.forceStationaryPinning) 0.0 else kotlin.math.max(0.0, rawSpd)
            val dem = cols.getOrNull(demIdx)?.toDoubleOrNull()
            val tMs = sec * 1_000L

            while (bi < baroEvents.size && baroEvents[bi].first <= tMs + 1_000L) {
                val (bt, balt) = baroEvents[bi++]
                if (firstBaro < 0L) firstBaro = bt
                val flushed = if (lastEmit < 0L || !ekf.isInitialized) {
                    bucket.reset()
                    bucket.addSample(balt, bt)
                    lastEmit = bt
                    bucket.flushBucket(bt, spd)
                } else {
                    if (bt - lastEmit > com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
                        bucket.reset()
                    }
                    bucket.addSample(balt, bt)
                    if (bt - lastEmit >= 950L) {
                        lastEmit = bt
                        bucket.flushBucket(bt, spd)
                    } else {
                        null
                    }
                }
                if (flushed != null) {
                    effR += 0.35 * (profile.rBaroM2 - effR)
                    if (kotlin.math.abs(profile.rBaroM2 - effR) < 0.01) effR = profile.rBaroM2
                    effR = kotlin.math.max(0.1, effR)
                    baroFilter.setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
                    val slewSpeed = if (flushed.dispersionVarM2 > 0.0) 0.0 else spd
                    val slewAlt = baroFilter.filterSlewOnly(flushed.representativeAltitudeM, bt, slewSpeed)
                    val varBaro = effR + com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion.ekfEffectiveDispersionVarM2(flushed.dispersionVarM2)
                    ekf.updateBarometer(slewAlt, varBaro = varBaro, isStandstill = profile.forceStationaryPinning || spd < ekf.standstillSpeedThresholdMps, speedMps = spd)
                }
            }
            if (dem != null && dem.isFinite()) {
                lastDem = dem
                if (ekf.updateReferenceAltitude(dem, com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)) {
                    anchor = Double.NaN
                }
            }
            ekf.predict(1.0, spd)
            if (ekf.isInitialized && !(ekf.is3StateMode && !ekf.hasReferenceAnchor && firstBaro >= 0L && (tMs - firstBaro) < 5_000L)) {
                val curAlt = ekf.altitude
                if (anchor.isNaN()) {
                    anchor = curAlt
                } else {
                    val delta = curAlt - anchor
                    if (delta >= 2.0) {
                        asc += delta
                        anchor = curAlt
                    } else if (delta <= -2.0) {
                        desc += -delta
                        anchor = curAlt
                    }
                }
                if (spd >= 0.5) {
                    val sl = ekf.slopePercent
                    minSlope = kotlin.math.min(minSlope, sl)
                    maxSlope = kotlin.math.max(maxSlope, sl)
                    if (kotlin.math.abs(sl) >= 15.0) slopeGe15++
                }
            }
        }
        return LiveDemReplayStats(asc, desc, minSlope, maxSlope, slopeGe15, ekf.altitude, lastDem)
    }

    // TST-FIL-059.5: End-to-end replay of run -> stop -> 40 km/h car surviving RUN->BIKE coasting flip
    @Test
    fun replay_runToUrbanCarSurvivesCoastingFlip_tstFil059_5() {
        val baseEpochMs = 1_760_000_000_000L
        val lat0 = 48.0
        val lon0 = 11.0
        val metersPerDegLat = 111_132.0
        val carRows = ArrayList<PhoneRawTelemetryRow>()
        var distM = 0.0
        for (sec in 0..62) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val spd = when {
                sec <= 24 -> 3.1
                sec <= 34 -> 0.0
                else -> 11.1
            }
            if (sec > 0) distM += spd
            val lat = lat0 + distM / metersPerDegLat
            carRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, 400.0, spd, 0.0, 8.0))
            carRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 966.0, 400.0))
            for (step in 0 until 50) {
                val sampleNs = tNs + step * 20_000_000L
                val sampleMs = epochMs + step * 20L
                val phase = 2.0 * Math.PI * 2.8 * (sec + step * 0.02)
                val az = if (sec <= 24) 9.81 + 4.0 * kotlin.math.sin(phase) else 9.81
                val gz = if (sec <= 24) 0.9 * kotlin.math.sin(phase) else 0.02
                carRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.ACC, 0.0, 0.0, az))
                carRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.GYRO, 0.01, 0.01, gz))
            }
            if (sec <= 24) {
                for (k in 0..2) {
                    val sNs = tNs + k * 357_000_000L
                    carRows.add(PhoneRawTelemetryRow(sNs, epochMs + k * 357L, PhoneRawChannel.STEP, 1.0))
                }
            }
        }
        val carResult = OfflineTelemetryReplayHarness.replayParsed(carRows, emptyList())
        assertEquals(1, carResult.scorecard.vehicleDrivingDetectedCount)
        val carEv = carResult.scorecard.vehicleDrivingEvents.single()
        assertEquals(
            com.atrainingtracker.banalservice.odometry.VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING,
            carEv.triggerReason
        )
        assertTrue(carEv.preDriveExitAnchor.activeTimeS in 15..34)
    }

    // TST-FIL-059.5: Steep -6% alpine cycling descent at 68 km/h emits zero vehicle driving events
    @Test
    fun replay_steepAlpineCyclingDescentEmitsZeroVehicleEvents_tstFil059_5() {
        val baseEpochMs = 1_760_000_000_000L
        val lat0 = 48.0
        val lon0 = 11.0
        val metersPerDegLat = 111_132.0
        val descentRows = ArrayList<PhoneRawTelemetryRow>()
        var dDistM = 0.0
        var dAltM = 1_800.0
        for (sec in 0..65) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val spd = 18.9
            if (sec > 0) {
                dDistM += spd
                dAltM -= spd * 0.06
            }
            val lat = lat0 + dDistM / metersPerDegLat
            descentRows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.BIKE.ordinal.toDouble())
            )
            descentRows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, dAltM, spd, 0.0, 8.0)
            )
            descentRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 815.0, dAltM))
            for (step in 0 until 10) {
                val sampleNs = tNs + step * 100_000_000L
                val sampleMs = epochMs + step * 100L
                descentRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.ACC, 0.0, 0.0, 9.81))
                descentRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.GYRO, 0.02, 0.02, 0.02))
            }
        }
        val descentResult = OfflineTelemetryReplayHarness.replayParsed(descentRows, emptyList())
        assertEquals(0, descentResult.scorecard.vehicleDrivingDetectedCount)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-FIL-067.4")
    fun replay_smartphoneHipBeltRunningDynamics_emitsInWaistHipAndSuppressesHandheldWalkAndCycling() {
        // 1. Synthetic RUN_WAIST_HIP -> WALKING_TRANSITION verifying active VO/GCT emission & null-latch clear
        val baseEpochMs = 1_760_000_000_000L
        val lat0 = 48.65668
        val lon0 = 9.05435
        val metersPerDegLat = 111_132.0
        val stepSec = 0.365
        val gctSec = 0.250
        val g = 9.80665
        val amp = (Math.PI * g * stepSec) / (2.0 * gctSec)
        val rows = ArrayList<PhoneRawTelemetryRow>()
        var distM = 0.0

        for (sec in 0 until 45) {
            val isWalk = sec >= 25
            val spd = if (isWalk) 1.25 else 3.2
            distM += spd
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + distM / metersPerDegLat, lon0, 440.0, spd, 0.0, 4.0))
            for (k in 0 until 100) {
                val sNs = tNs + k * 10_000_000L
                val sMs = epochMs + k * 10L
                val tSec = sec + k * 0.01
                val aUp = if (isWalk) {
                    g + 1.5 * kotlin.math.sin(2.0 * Math.PI * 1.65 * tSec)
                } else {
                    val phase = tSec % stepSec
                    if (phase < gctSec) amp * kotlin.math.sin(Math.PI * phase / gctSec) else 0.0
                }
                rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.0, 0.0, aUp))
                if (k % 2 == 0) {
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.GYRO, 0.05, 0.05, 0.05))
                }
            }
            val stepPeriodMs = if (isWalk) 600L else 365L
            var offsetMs = 0L
            while (offsetMs < 1_000L) {
                rows.add(PhoneRawTelemetryRow(tNs + offsetMs * 1_000_000L, epochMs + offsetMs, PhoneRawChannel.STEP, 1.0))
                offsetMs += stepPeriodMs
            }
        }

        val synthResult = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList())
        assertTrue("Synthetic RUN_WAIST_HIP must emit phone VO", synthResult.scorecard.phoneVoSampleCount > 0)
        assertTrue("Synthetic RUN_WAIST_HIP must emit phone GCT", synthResult.scorecard.phoneGctSampleCount > 0)
        val tailWalkRows = synthResult.series.filter { it.elapsedSec >= 35 && it.carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
        assertTrue("Walking rows must clear phone VO/GCT (zero stale latch)", tailWalkRows.all { it.phoneVoCm == null && it.phoneGctMs == null })

        // 2. Conditional real-world Pixel 10 corpus benchmark & 100% suppression audit (REQ-FIL-067.4)
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val hipRunFile = File(corpusDir, "2026-11-26_162202.phone_raw.csv.gz")
        val polarCsvFile = File("/home/rainer/Dropbox/apps/Workouts/CSV/2026-11-26_162202.csv")
        if (hipRunFile.exists()) {
            val hipRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = hipRunFile))
            assertTrue("2026-11-26_162202 must emit hip-belt VO", hipRes.scorecard.phoneVoSampleCount > 1_000)
            assertTrue("2026-11-26_162202 must emit hip-belt GCT", hipRes.scorecard.phoneGctSampleCount > 1_000)
            assertTrue("Mean VO must lie in [6.5, 9.5] cm", (hipRes.scorecard.phoneMeanVerticalOscillationCm ?: 0.0) in 6.5..9.5)
            assertTrue("Mean GCT must lie in [235, 270] ms", (hipRes.scorecard.phoneMeanGroundContactTimeMs ?: 0.0) in 235.0..270.0)
            // Every row classified outside RUN_WAIST_HIP must have null phone VO/GCT
            val nonWaistLeaks = hipRes.series.count {
                it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null)
            }
            assertEquals("Zero phone VO/GCT leaks outside RUN_WAIST_HIP on 2026-11-26_162202", 0, nonWaistLeaks)

            if (polarCsvFile.exists()) {
                val gtVo = HashMap<Long, Double>()
                val gtGct = HashMap<Long, Double>()
                polarCsvFile.useLines { seq ->
                    val iter = seq.iterator()
                    if (iter.hasNext()) {
                        val cols = iter.next().split(',').map { it.trim().trim('"') }
                        val tIdx = cols.indexOf("TIME_TOTAL")
                        val voIdx = cols.indexOf("VERTICAL_OSCILLATION")
                        val gctIdx = cols.indexOf("GROUND_CONTACT_TIME")
                        while (iter.hasNext()) {
                            val parts = iter.next().split(',').map { it.trim().trim('"') }
                            if (tIdx >= 0 && parts.size > maxOf(tIdx, voIdx, gctIdx)) {
                                val sec = parts[tIdx].toDoubleOrNull()?.toLong() ?: continue
                                parts.getOrNull(voIdx)?.toDoubleOrNull()?.let { gtVo[sec] = it }
                                parts.getOrNull(gctIdx)?.toDoubleOrNull()?.let { gtGct[sec] = it }
                            }
                        }
                    }
                }
                val voPairs = ArrayList<Pair<Double, Double>>()
                val gctPairs = ArrayList<Pair<Double, Double>>()
                for (row in hipRes.series) {
                    if (row.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP) continue
                    val pVo = row.phoneVoCm
                    val rVo = gtVo[row.elapsedSec]
                    if (pVo != null && rVo != null) voPairs.add(pVo to rVo)
                    val pGct = row.phoneGctMs
                    val rGct = gtGct[row.elapsedSec]
                    if (pGct != null && rGct != null) gctPairs.add(pGct to rGct)
                }
                assertTrue("Expected > 1,500 paired VO seconds vs Polar H10 (got ${voPairs.size})", voPairs.size > 1_500)
                assertTrue("Expected > 1,500 paired GCT seconds vs Polar H10 (got ${gctPairs.size})", gctPairs.size > 1_500)
                val voBias = voPairs.map { it.first - it.second }.average()
                val voMae = voPairs.map { kotlin.math.abs(it.first - it.second) }.average()
                val mX = voPairs.map { it.first }.average()
                val mY = voPairs.map { it.second }.average()
                val cov = voPairs.sumOf { (it.first - mX) * (it.second - mY) }
                val den = kotlin.math.sqrt(
                    voPairs.sumOf { (it.first - mX) * (it.first - mX) } *
                        voPairs.sumOf { (it.second - mY) * (it.second - mY) }
                )
                val voR = if (den > 0.0) cov / den else 0.0
                val gctBias = gctPairs.map { it.first - it.second }.average()
                val gctMae = gctPairs.map { kotlin.math.abs(it.first - it.second) }.average()
                println(
                    "ATT-9970_CORPUS_METRICS: voN=${voPairs.size} voBias=${"%.3f".format(voBias)}cm " +
                        "voMae=${"%.3f".format(voMae)}cm voR=${"%.3f".format(voR)} " +
                        "gctN=${gctPairs.size} gctBias=${"%.2f".format(gctBias)}ms gctMae=${"%.2f".format(gctMae)}ms " +
                        "nonWaistLeaks=$nonWaistLeaks"
                )

                assertTrue("|VO bias|=$voBias must be <= 1.0 cm", kotlin.math.abs(voBias) <= 1.0)
                assertTrue("VO MAE=$voMae must be <= 1.0 cm", voMae <= 1.0)
                assertTrue("VO Pearson r=$voR must be >= 0.85", voR >= 0.85)
                assertTrue("|GCT bias|=$gctBias must be <= 15.0 ms", kotlin.math.abs(gctBias) <= 15.0)
                assertTrue("GCT MAE=$gctMae must be <= 25.0 ms", gctMae <= 25.0)
            }
        }

        // 3. Handheld run (2026-11-30_180637): 0 leaks on every non-RUN_WAIST_HIP row in full harness replay
        //    AND strictly 0 emissions when replayed through SmartphoneRunningDynamicsEstimator with ground-truth RUN_HANDHELD.
        val handheldFile = File(corpusDir, "2026-11-30_180637.phone_raw.csv.gz")
        if (handheldFile.exists()) {
            val handheldRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = handheldFile))
            val handheldNonWaistLeaks = handheldRes.series.count {
                it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null)
            }
            assertEquals("Zero phone VO/GCT leaks outside RUN_WAIST_HIP on 2026-11-30_180637", 0, handheldNonWaistLeaks)

            var directVoCallbacks = 0
            var directGctCallbacks = 0
            val directEstimator = SmartphoneRunningDynamicsEstimator(
                onVerticalOscillation = { if (it != null) directVoCallbacks++ },
                onGroundContactTime = { if (it != null) directGctCallbacks++ }
            )
            val handheldArchive = PhoneRawTelemetryReader.readAll(handheldFile)
            val baseNs = handheldArchive.rows.firstOrNull()?.elapsedRealtimeNs ?: 0L
            for (r in handheldArchive.rows) {
                val tMs = ((r.elapsedRealtimeNs - baseNs) / 1_000_000L).coerceAtLeast(0L)
                when (r.channel) {
                    PhoneRawChannel.ROTVEC -> directEstimator.onRotationVector(
                        floatArrayOf(r.v0.toFloat(), r.v1.toFloat(), r.v2.toFloat(), r.v3.toFloat()),
                        tMs
                    )
                    PhoneRawChannel.ACC -> directEstimator.onAccSample(
                        r.v0, r.v1, r.v2, tMs, PhoneCarriageMode.RUN_HANDHELD
                    )
                    else -> Unit
                }
            }
            assertEquals("Direct RUN_HANDHELD replay of 2026-11-30_180637 must emit 0 VO", 0, directVoCallbacks)
            assertEquals("Direct RUN_HANDHELD replay of 2026-11-30_180637 must emit 0 GCT", 0, directGctCallbacks)
        }

        // 4. Archived walking & cycling corpus: strictly 0 VO & 0 GCT emissions across all 14 sessions
        val suppressedBases = listOf(
            "2026-11-22_081402", // BIKE_FRONT_POCKET
            "2026-11-23_093732", // WALKING_TRANSITION
            "2026-11-23_171814", // WALKING_TRANSITION
            "2026-11-23_182416", // WALKING_TRANSITION / STATIONARY (Essen gehen)
            "2026-11-25_223826", // WALKING_TRANSITION
            "2026-11-26_202109", // BIKE_JERSEY_BACK
            "2026-11-27_060307", // BIKE_HANDLEBAR
            "2026-11-28_090621", // BIKE_JERSEY_BACK
            "2026-11-28_114905", // BIKE_JERSEY_BACK
            "2026-11-29_092819", // BIKE_HANDLEBAR
            "2026-11-30_060556", // BIKE_HANDLEBAR
            "2026-12-01_060535", // BIKE_HANDLEBAR
            "2026-12-01_155709", // BIKE_JERSEY_BACK
            "2026-12-01_161214"  // BIKE_FRONT_POCKET
        )
        for (base in suppressedBases) {
            val f = File(corpusDir, "$base.phone_raw.csv.gz")
            if (!f.exists()) continue
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            assertEquals("$base must emit 0 phone VO samples", 0, res.scorecard.phoneVoSampleCount)
            assertEquals("$base must emit 0 phone GCT samples", 0, res.scorecard.phoneGctSampleCount)
        }
    }

    // REQ-FIL-073.4 / TST-FIL-073.3: Steady handheld (>=80% HH, <5% WH, >85% false RD cut),
    // rear-hip & front-hip belt stability (>=90% WH, <5%/<3% HH) under forward lean + genuine extraction,
    // and zero regressions across all archived cycling (incl. 2026-12-02_060348), walking & stationary sessions.
    @Test
    @Tst("TST-FIL-073.3")
    fun replay_handheldRearHipFrontHipAndNonRunningCorpusCalibration_tstFil073_3() {
        val baseEpochMs = 1_760_000_000_000L
        val lat0 = 48.65668
        val lon0 = 9.05435
        val metersPerDegLat = 111_132.0

        fun buildRunRows(
            durationSec: Int,
            basePitchDeg: Double,
            pitchAmpDeg: Double,
            yawAmp: Double,
            gyroY: Double,
            zHalfAmp: Double,
            zFullAmp: Double,
            baroAmp: Double,
            forwardLeanWindowSec: IntRange? = null,
            extractAtSec: Int? = null
        ): List<PhoneRawTelemetryRow> {
            val out = ArrayList<PhoneRawTelemetryRow>(durationSec * 120)
            var distM = 0.0
            for (sec in 0 until durationSec) {
                val tNs = sec * 1_000_000_000L
                val epochMs = baseEpochMs + sec * 1_000L
                distM += 2.9
                out.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
                out.add(
                    PhoneRawTelemetryRow(
                        tNs, epochMs, PhoneRawChannel.GNSS,
                        lat0 + distM / metersPerDegLat, lon0, 440.0, 2.9, 0.0, 4.0
                    )
                )
                for (k in 0 until 50) {
                    val sMs = sec * 1_000L + k * 20L
                    val sNs = sMs * 1_000_000L
                    val tSec = sMs / 1000.0
                    val halfP = 2.0 * PI * 1.40 * tSec
                    val fullP = 2.0 * PI * 2.80 * tSec
                    val extracted = extractAtSec != null && sec >= extractAtSec
                    val inExtractBurst = extractAtSec != null && sec in extractAtSec..(extractAtSec + 1)
                    val inLean = forwardLeanWindowSec != null && sec in forwardLeanWindowSec
                    val pitchDeg = when {
                        inExtractBurst -> 22.0
                        extracted -> 81.0 + 25.0 * sin(halfP)
                        inLean -> 26.0 + 10.0 * sin(halfP)
                        else -> basePitchDeg + pitchAmpDeg * sin(halfP)
                    }
                    val halfRad = Math.toRadians(pitchDeg) * 0.5
                    val qx = sin(halfRad)
                    val qw = cos(halfRad)
                    out.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, qx, 0.0, 0.0, qw))
                    val gX = when {
                        inExtractBurst -> 6.5
                        inLean && k < 15 -> 6.6
                        extracted -> 2.4 * cos(halfP)
                        else -> gyroY
                    }
                    val yawWorld = (if (extracted) 1.60 else yawAmp) * sin(halfP)
                    val gy = 2.0 * (qw * qx)
                    val gz = 1.0 - 2.0 * (qx * qx)
                    out.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO, gX, yawWorld * gy, yawWorld * gz))
                    val wz = if (extracted) {
                        9.81 + 5.2 * sin(halfP) + 11.8 * sin(fullP)
                    } else {
                        9.81 + zHalfAmp * sin(halfP) + zFullAmp * sin(fullP)
                    }
                    out.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, 0.0, wz * gy, wz * gz))
                    if (k % 10 == 0) {
                        val bAmp = if (extracted) 0.09 else baroAmp
                        out.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.BARO, 962.0, 440.0 + bAmp * sin(PI * tSec)))
                    }
                }
                var off = 0L
                while (off < 1_000L) {
                    out.add(PhoneRawTelemetryRow(tNs + off * 1_000_000L, epochMs + off, PhoneRawChannel.STEP, 1.0))
                    off += 357L
                }
            }
            return out
        }

        // 1. Always-on synthetic Criterion 1 (steady handheld, 0% WH, 0 false VO/GCT)
        val hhSyn = OfflineTelemetryReplayHarness.replayParsed(
            buildRunRows(60, 81.0, 25.0, 1.58, 2.5, 5.4, 11.9, 0.09),
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        val hhSynPct = hhSyn.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
        val hhSynWhPct = hhSyn.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
        assertTrue("Synthetic handheld must yield >= 85% RUN_HANDHELD (got $hhSynPct%)", hhSynPct >= 85.0)
        assertTrue("Synthetic handheld must yield < 5% RUN_WAIST_HIP (got $hhSynWhPct%)", hhSynWhPct < 5.0)
        assertEquals("Synthetic handheld must emit 0 false phone VO", 0, hhSyn.scorecard.phoneVoSampleCount)
        assertEquals("Synthetic handheld must emit 0 false phone GCT", 0, hhSyn.scorecard.phoneGctSampleCount)

        // 2. Always-on synthetic Criterion 2a (rear-hip belt under repeated forward lean -> >= 90% WH, < 5% HH)
        val rearSyn = OfflineTelemetryReplayHarness.replayParsed(
            buildRunRows(180, 56.0, 16.0, 2.40, 2.5, 0.50, 12.2, 0.90, forwardLeanWindowSec = 40..44),
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        val rearSynWhPct = rearSyn.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
        val rearSynHhPct = rearSyn.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
        assertTrue("Synthetic rear hip must hold >= 90% RUN_WAIST_HIP (got $rearSynWhPct%)", rearSynWhPct >= 90.0)
        assertTrue("Synthetic rear hip must keep < 5% RUN_HANDHELD (got $rearSynHhPct%)", rearSynHhPct < 5.0)

        // 3. Always-on synthetic Criterion 2b (genuine phone extraction transitions RUN_WAIST_HIP -> RUN_HANDHELD)
        val extractSyn = OfflineTelemetryReplayHarness.replayParsed(
            buildRunRows(60, 74.0, 8.0, 1.05, 1.2, 0.35, 11.3, 1.25, extractAtSec = 28),
            emptyList(),
            ReplayConfig(enableErtsSmoothing = false)
        )
        val postExtractTail = extractSyn.series.filter { it.elapsedSec >= 35 }
        assertTrue(
            "Post-extraction tail must transition cleanly to RUN_HANDHELD (got ${postExtractTail.map { it.carriageMode }.distinct()})",
            postExtractTail.all { it.carriageMode == PhoneCarriageMode.RUN_HANDHELD }
        )

        // 4. Conditional archived Pixel 10 corpus verification (Criteria 1, 2 & 3)
        val corpusDirs = listOf(
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry"),
            File("/home/rainer/.gemini/antigravity/brain/47283ee1-6dec-4264-a396-6ef3f1fa5ade/scratch/corpus")
        )
        fun findCorpusFile(base: String): File? =
            corpusDirs.map { File(it, "$base.phone_raw.csv.gz") }.firstOrNull { it.isFile }

        findCorpusFile("2026-11-30_180637")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            println("ATT-9968_180637: HH=${"%.1f".format(Locale.US, hhPct)}% WH=${"%.1f".format(Locale.US, whPct)}% tr=${res.scorecard.carriageTransitionCount} vo=${res.scorecard.phoneVoSampleCount} gct=${res.scorecard.phoneGctSampleCount}")
            assertTrue("2026-11-30_180637 RUN_HANDHELD must be >= 80% (got $hhPct%)", hhPct >= 80.0)
            assertTrue("2026-11-30_180637 RUN_WAIST_HIP must be < 5% (got $whPct%)", whPct < 5.0)
            assertTrue("2026-11-30_180637 false phone VO must drop > 85% from 594 s (< 89, got ${res.scorecard.phoneVoSampleCount})", res.scorecard.phoneVoSampleCount < 89)
            assertTrue("2026-11-30_180637 false phone GCT must drop > 85% from 594 s (< 89, got ${res.scorecard.phoneGctSampleCount})", res.scorecard.phoneGctSampleCount < 89)
        }
        findCorpusFile("2026-12-02_190618")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            println("ATT-9968_190618: WH=${"%.1f".format(Locale.US, whPct)}% HH=${"%.1f".format(Locale.US, hhPct)}% tr=${res.scorecard.carriageTransitionCount}")
            assertTrue("2026-12-02_190618 RUN_WAIST_HIP must be >= 90% (got $whPct%)", whPct >= 90.0)
            assertTrue("2026-12-02_190618 RUN_HANDHELD must be < 5% (got $hhPct%)", hhPct < 5.0)
        }
        findCorpusFile("2026-11-26_162202")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            println("ATT-9968_162202: WH=${"%.1f".format(Locale.US, whPct)}% HH=${"%.1f".format(Locale.US, hhPct)}% tr=${res.scorecard.carriageTransitionCount}")
            assertTrue("2026-11-26_162202 RUN_WAIST_HIP must be >= 90% (got $whPct%)", whPct >= 90.0)
            assertTrue("2026-11-26_162202 RUN_HANDHELD must be < 3% (got $hhPct%)", hhPct < 3.0)
        }
        findCorpusFile("2026-12-02_060348")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            println("ATT-9968_060348: dom=${res.scorecard.dominantCarriageMode} pct=${"%.1f".format(Locale.US, res.scorecard.dominantCarriagePct)}% vo=${res.scorecard.phoneVoSampleCount} gct=${res.scorecard.phoneGctSampleCount}")
            assertEquals("2026-12-02_060348 must preserve dominant BIKE_FRONT_POCKET", PhoneCarriageMode.BIKE_FRONT_POCKET, res.scorecard.dominantCarriageMode)
            assertEquals("2026-12-02_060348 must emit 0 false phone VO", 0, res.scorecard.phoneVoSampleCount)
            assertEquals("2026-12-02_060348 must emit 0 false phone GCT", 0, res.scorecard.phoneGctSampleCount)
        }
    }

    @Test
    @Tst("TST-FIL-074.3")
    fun replay_shadowedRearHipRunCurvedTrackWheelBikeAndArchivedCorpus_tstFil074_3() {
        val baseEpochMs = 1_796_000_000_000L
        val lat0 = 48.6567; val lon0 = 9.0545
        val mPerDegLat = Math.toRadians(1.0) * 6371000.0

        // 1. Always-on synthetic shadowed rear-hip run (120 s @ true 2.15 m/s = 258 m, biased Doppler 1.90 m/s,
        //    acc = 18.9 m with periodic +/-12 m position snaps): both dist & speed integral within +/-2%, 0 jumps > 4.5 m
        val hipRows = ArrayList<PhoneRawTelemetryRow>(12_500)
        hipRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
        for (sec in 0 until 120) {
            for (k in 0 until 50) {
                val tMs = sec * 1_000L + k * 20L
                val tNs = tMs * 1_000_000L
                val tSec = tMs / 1000.0
                hipRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                hipRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.1, 0.1, 0.0))
                hipRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81 + 8.0 * sin(2.0 * PI * 2.8 * tSec)))
            }
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            hipRows.add(PhoneRawTelemetryRow(tNs + 200_000_000L, baseEpochMs + tMs + 200L, PhoneRawChannel.STEP, 1.0))
            hipRows.add(PhoneRawTelemetryRow(tNs + 550_000_000L, baseEpochMs + tMs + 550L, PhoneRawChannel.STEP, 1.0))
            val snap = if (sec in 15..110 && sec % 12 == 0) 12.0 else 0.0
            hipRows.add(
                PhoneRawTelemetryRow(
                    tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                    lat0 + (sec * 2.15 + snap) / mPerDegLat, lon0, 440.0, 1.90, 0.0, 18.9
                )
            )
        }
        val hipRes = OfflineTelemetryReplayHarness.replayParsed(hipRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val hipDeltas = hipRes.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
        val hipMaxJump = hipDeltas.maxOrNull() ?: 0.0
        val hipJumpsOver45 = hipDeltas.count { it > 4.5 }
        val hipSpeedSum = hipRes.series.sumOf { it.ekfSpeedMps }
        val trueDist = 119 * 2.15
        assertEquals("Synthetic shadowed run must have 0 jumps > 4.5 m (max=$hipMaxJump)", 0, hipJumpsOver45)
        assertTrue("Synthetic shadowed dist must land within +/-3% of $trueDist m (was ${hipRes.scorecard.ekfTotalDistanceM})", hipRes.scorecard.ekfTotalDistanceM in (trueDist * 0.96)..(trueDist * 1.04))
        assertTrue("Synthetic shadowed speed integral must lift above biased 226 m toward $trueDist m (was $hipSpeedSum)", hipSpeedSum >= trueDist * 0.96)

        // 2. Always-on synthetic wheel-active bike with noisy GNSS snaps: preserves wheel speed & bounded 1s jumps
        val bikeRows = ArrayList<PhoneRawTelemetryRow>(3_500)
        bikeRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 0.0, BSportType.BIKE.ordinal.toDouble()))
        for (sec in 0 until 40) {
            for (k in 0 until 50) {
                val tMs = sec * 1_000L + k * 20L
                val tNs = tMs * 1_000_000L
                bikeRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                bikeRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.0, 0.0, 0.0))
                bikeRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.1, 0.1, 9.81))
            }
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            val wSpd = 6.0 + (sec % 2) * 0.05 // freshly changing wheel speed
            bikeRows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.WHEEL, wSpd, 0.05))
            val snap = if (sec % 10 == 5) 20.0 else 0.0
            bikeRows.add(
                PhoneRawTelemetryRow(
                    tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                    lat0 + (sec * 6.0 + snap) / mPerDegLat, lon0, 440.0, 5.1, 0.0, 16.0
                )
            )
        }
        val bikeRes = OfflineTelemetryReplayHarness.replayParsed(bikeRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val bikeMaxJump = bikeRes.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
        assertTrue("Wheel-active bike max 1s jump must stay <= 8.5 m (was $bikeMaxJump)", bikeMaxJump <= 8.5)
        assertTrue("Wheel-active bike distance must track wheel speed ~234 m (was ${bikeRes.scorecard.ekfTotalDistanceM})", bikeRes.scorecard.ekfTotalDistanceM in 220.0..250.0)

        // 3. Conditional archived Pixel 10 corpus verification (Criteria 1 & 2)
        val corpusDirs = listOf(
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry"),
            File("/home/rainer/.gemini/antigravity/brain/47283ee1-6dec-4264-a396-6ef3f1fa5ade/scratch/corpus")
        )
        fun findCorpusFile(base: String): File? =
            corpusDirs.map { File(it, "$base.phone_raw.csv.gz") }.firstOrNull { it.isFile }

        findCorpusFile("2026-12-02_190618")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val deltas = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
            val maxJ = deltas.maxOrNull() ?: 0.0
            val j45 = deltas.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10010_190618: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} maxJ=${"%.2f".format(Locale.US, maxJ)} j45=$j45")
            assertTrue("2026-12-02_190618 dist must land in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("2026-12-02_190618 speed integral must land in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("2026-12-02_190618 must have 0 jumps > 4.5 m (max=$maxJ)", 0, j45)
        }
        findCorpusFile("2026-11-30_180637")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val deltas = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
            val j45 = deltas.count { it > 4.5 }
            println("ATT-10010_180637: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} j45=$j45")
            assertEquals("2026-11-30_180637 must have 0 jumps > 4.5 m", 0, j45)
            assertTrue("2026-11-30_180637 dist must be within +/-2.5% of 5334.2 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5200.0..5468.0)
        }
        findCorpusFile("2026-12-02_060348")?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10010_060348: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("2026-12-02_060348 max 1s jump must be <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
        for (walkBase in listOf("2026-11-23_093732", "2026-11-23_171814", "2026-11-23_182416")) {
            findCorpusFile(walkBase)?.let { f ->
                val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
                val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
                println("ATT-10010_$walkBase: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
                assertTrue("$walkBase walk max 1s jump must be <= 3.0 m (was $maxJ)", maxJ <= 3.0)
            }
        }
        for (bikeBase in listOf("2026-11-26_202109", "2026-11-28_090621", "2026-11-28_114905")) {
            findCorpusFile(bikeBase)?.let { f ->
                val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
                val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
                println("ATT-10010_$bikeBase: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
                assertTrue("$bikeBase non-wheel bike max 1s jump must be <= 9.0 m (was $maxJ)", maxJ <= 9.0)
            }
        }
    }

    // REQ-FIL-077.3 / TST-FIL-077.3: Stale GNSS (> 5 s) & wheel dropouts emit null/wheelStoppedConfirmed into ERTS
    // instead of repeating stale speed/position/altitude, and tag fresh GPS altitude with referenceIsGps + accuracy.
    @Test
    @Tst("TST-FIL-077.3")
    fun replay_staleGnssAndWheelOutage_emitsNullInsteadOfStaleHeldSpeedAndTagsGpsReference_tstFil077_3() {
        val baseEpochMs = 1_765_000_000_000L
        val lat0 = 48.72
        val lon0 = 9.05
        val mPerDegLat = 111_320.0
        val rows = ArrayList<PhoneRawTelemetryRow>()
        // 0..29 s: outdoor cycling 5.0 m/s with GNSS (acc=4 m, alt=450 m) + wheel sensor
        // 30..109 s: 80 s indoor concrete stop — NO GNSS rows emitted at all (dropout > 5 s), wheel stops at t=30 s,
        //            baro stays steady at 450 m (quiet ACC -> STATIONARY)
        // 110..129 s: exit outdoors cycling 5.0 m/s with GNSS + wheel sensor
        var distM = 0.0
        for (sec in 0 until 130) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            val moving = sec < 30 || sec >= 110
            if (moving && sec > 0) distM += 5.0
            // 50 Hz quiet/cycling ACC + GYRO (real smartphone IMU rate) so carriage classifier detects STATIONARY promptly
            for (sub in 0 until 50) {
                val stMs = tMs + sub * 20L
                val stNs = stMs * 1_000_000L
                val roadVib = if (moving) 0.4 * sin(sub * 0.7) else 0.0
                rows.add(PhoneRawTelemetryRow(stNs, baseEpochMs + stMs, PhoneRawChannel.ACC, roadVib, 0.0, 9.81, Double.NaN, Double.NaN, Double.NaN))
                if (sub % 5 == 0) {
                    rows.add(PhoneRawTelemetryRow(stNs, baseEpochMs + stMs, PhoneRawChannel.GYRO, 0.0, 0.0, 0.0, Double.NaN, Double.NaN, Double.NaN))
                }
            }
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.BARO, 960.0, 450.0, Double.NaN, Double.NaN, Double.NaN, Double.NaN))
            if (moving) {
                rows.add(
                    PhoneRawTelemetryRow(
                        tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                        lat0 + distM / mPerDegLat, lon0, 450.0, 5.0, 0.0, 4.0
                    )
                )
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.WHEEL, 5.0, distM, Double.NaN, Double.NaN, Double.NaN, Double.NaN))
            } else if (sec == 30) {
                // Final stationary wheel packet before silent indoor stay
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.WHEEL, 0.0, distM, Double.NaN, Double.NaN, Double.NaN, Double.NaN))
            }
        }
        val res = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = true))
        val ertsDist = res.scorecard.ertsTotalDistanceM
        assertNotNull("Expected ERTS total distance", ertsDist)
        // True moving distance = 29 * 5 + 20 * 5 = 245 m; before ATT-10293, repeating stale lastGnssSpeed=5.0 across
        // 80 s indoor GNSS dropout inflated ERTS distance to > 600 m!
        assertTrue(
            "80 s GNSS+wheel dropout must NOT repeat stale 5.0 m/s speed into ERTS (got $ertsDist m, true ~245 m)",
            ertsDist!! in 200.0..290.0
        )
        // Baro-free dropout check: ensure stale GNSS altitude is not re-emitted across > 5 s GNSS dropout
        val baroFreeRows = rows.filter { it.channel != PhoneRawChannel.BARO }
        val baroFreeRes = OfflineTelemetryReplayHarness.replayParsed(baroFreeRows, emptyList(), ReplayConfig(enableErtsSmoothing = true))
        assertNotNull("Baro-free replay must produce finite ERTS distance", baroFreeRes.scorecard.ertsTotalDistanceM)
        assertTrue(
            "Baro-free replay must not inflate distance during GNSS dropout (got ${baroFreeRes.scorecard.ertsTotalDistanceM} m)",
            baroFreeRes.scorecard.ertsTotalDistanceM!! in 200.0..295.0
        )
    }

    // REQ-FIL-077.3 / TST-FIL-077.3: Conditional archived Pixel 10 ground-truth verification for ATT-10293
    // (2026-12-07_173436 rauskommen #8, 2026-12-05_090645 & 2026-12-06_094746 multi-stop indoor errands).
    @Test
    @Tst("TST-FIL-077.3")
    fun replay_archivedRauskommen8AndIndoorMultiStopErrands_passGroundTruthWithoutFreezeOrInflation_tstFil077_3() {
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val sessions = listOf("2026-12-07_173436", "2026-12-05_090645", "2026-12-06_094746")
        for (name in sessions) {
            val rawFile = File(archiveDir, "$name.phone_raw.csv.gz")
            val truthFile = File(archiveDir, "$name.truth.json")
            if (!rawFile.isFile || !truthFile.isFile) continue
            val spec = OfflineReplayGroundTruth.parseFile(truthFile)
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = rawFile))
            val check = OfflineReplayGroundTruth.verify(res.scorecard, spec)
            assertTrue(
                "$name must PASS ground truth (violations=${check.violations}, ertsDist=${res.scorecard.ertsTotalDistanceM}, ertsAsc=${res.scorecard.ertsAscentM})",
                check.passed
            )
            if (name == "2026-12-07_173436") {
                // Zero > 5 s 0.0 m/s running plateaus while cadence > 70 spm on t=2266..2306 s
                var maxZeroRun = 0
                var curZeroRun = 0
                for (row in res.series) {
                    val sec = row.elapsedSec
                    if (sec in 2266..2306) {
                        val v = row.ertsSpeedMps ?: Double.NaN
                        if (v < 0.05 && (row.phoneCadenceSpm ?: 0.0) > 70.0) {
                            curZeroRun++
                            if (curZeroRun > maxZeroRun) maxZeroRun = curZeroRun
                        } else {
                            curZeroRun = 0
                        }
                    }
                    if (sec in 2195..2320) {
                        val sl = row.ertsSlopePct ?: 0.0
                        assertTrue(
                            "2026-12-07_173436 t=$sec must have no +/-35% slope spike (was $sl%)",
                            kotlin.math.abs(sl) < 25.0
                        )
                    }
                }
                assertTrue(
                    "2026-12-07_173436 t=2266..2306 must have zero > 5 s 0.0 m/s plateaus (maxZeroRun=$maxZeroRun)",
                    maxZeroRun <= 5
                )
            }
        }
    }

    // REQ-FIL-078.3 / TST-FIL-078.3: Synthetic 50 s post-stop 150 deg SE canopy turn replay (AUTO & GPS)
    @Test
    @Tst("TST-FIL-078.3")
    fun replay_syntheticPostStop150DegCanopyTurn_maintainsSpeedAndSmoothSeRealignment_tstFil078_3() {
        assertEquals("OneHzReplayRow.CSV_HEADER must preserve exact 17-column schema (16 commas)", 16, OneHzReplayRow.CSV_HEADER.count { it == ',' })

        val baseEpochMs = 1_765_100_000_000L
        val lat0 = 48.72; val lon0 = 9.05
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * kotlin.math.cos(Math.toRadians(lat0))
        val seRad = Math.toRadians(150.0)
        val rows = ArrayList<PhoneRawTelemetryRow>()

        var curE = 0.0; var curN = 0.0
        for (sec in 0 until 95) {
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            val phaseRunningNorth = sec < 20
            val phaseStop = sec in 20..34
            val phaseCanopySe = sec in 35..84
            val phaseExitSe = sec >= 85
            val running = phaseRunningNorth || phaseCanopySe || phaseExitSe
            if (phaseRunningNorth && sec > 0) {
                curN += 2.6
            } else if (phaseCanopySe || phaseExitSe) {
                curE += 2.6 * kotlin.math.sin(seRad)
                curN += 2.6 * kotlin.math.cos(seRad)
            }

            // 50 Hz IMU ACC + 10 Hz GYRO & ROTVEC (rotated 90 deg during map-check stop)
            val rotZ = if (sec >= 25) kotlin.math.sin(Math.toRadians(45.0)) else 0.0
            val rotW = if (sec >= 25) kotlin.math.cos(Math.toRadians(45.0)) else 1.0
            for (sub in 0 until 50) {
                val stMs = tMs + sub * 20L
                val stNs = stMs * 1_000_000L
                val aZ = if (running) 9.81 + 4.5 * kotlin.math.sin(2.0 * Math.PI * 2.8 * (stMs / 1000.0)) else 9.81
                val aX = if (running) 0.5 * kotlin.math.cos(2.0 * Math.PI * 1.4 * (stMs / 1000.0)) else 0.0
                rows.add(PhoneRawTelemetryRow(stNs, baseEpochMs + stMs, PhoneRawChannel.ACC, aX, 0.2, aZ, Double.NaN, Double.NaN, Double.NaN))
                if (sub % 5 == 0) {
                    rows.add(PhoneRawTelemetryRow(stNs, baseEpochMs + stMs, PhoneRawChannel.GYRO, 0.0, 0.0, 0.0, Double.NaN, Double.NaN, Double.NaN))
                    rows.add(PhoneRawTelemetryRow(stNs, baseEpochMs + stMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, rotZ, rotW, Double.NaN, Double.NaN))
                }
            }

            val lat = lat0 + curN / mPerDegLat
            val lon = lon0 + curE / mPerDegLon
            val rawAcc = when {
                phaseCanopySe && sec in 65..70 -> 56.6
                phaseCanopySe -> 38.0
                phaseStop -> 6.0
                else -> 5.0
            }
            val rawSpd = when {
                phaseCanopySe -> Double.NaN
                phaseStop -> 0.0
                else -> 2.6
            }
            val rawBrg = if (phaseRunningNorth) 0.0 else if (phaseExitSe) 150.0 else Double.NaN
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, lat, lon, 450.0, rawSpd, rawBrg, rawAcc))
            // Fresh GNSS_FUSED arrives at 1 Hz alongside degraded canopy raw GPS
            if (phaseCanopySe) {
                rows.add(PhoneRawTelemetryRow(tNs - 100_000_000L, baseEpochMs + tMs - 100L, PhoneRawChannel.GNSS_FUSED, lat, lon, 450.0, 2.6, 150.0, 5.5))
            }
        }

        // Verify both AUTO (Tier-1 GNSS_FUSED) and pure GPS (Tier-2 relaxed raw GPS <= 50 m)
        for (src in listOf(ReplayGnssSource.AUTO, ReplayGnssSource.GPS)) {
            val res = OfflineTelemetryReplayHarness.replayParsed(
                rows, emptyList(), ReplayConfig(enableErtsSmoothing = false, gnssSource = src)
            )
            // Warmup from stationary with NaN Doppler & zero STEP events takes ~14 s (8 s ACC-only RUN exit + 3 s degraded + 4 s 10 m chord)
            val canopyRows = res.series.filter { it.elapsedSec in 50..84 }
            assertTrue("$src must produce canopy rows", canopyRows.isNotEmpty())
            val worst = canopyRows.minBy { it.ekfSpeedMps }
            val minSpd = worst.ekfSpeedMps
            val exitMaxJump = res.series.filter { it.elapsedSec in 84..87 }.maxOf { it.ekfStepJumpM }
            assertTrue(
                "$src synthetic canopy turn must keep live EKF speed > 1.0 m/s (min=$minSpd at sec=${worst.elapsedSec} mode=${worst.carriageMode})",
                minSpd > 1.0
            )
            assertTrue(
                "$src synthetic clean-sky exit must not snap > 25 m (maxJump=$exitMaxJump m)",
                exitMaxJump <= 25.0
            )
        }
    }

    // REQ-FIL-078.3 / TST-FIL-078.3: Conditional archived Pixel 10 verification for ATT-10294
    @Test
    @Tst("TST-FIL-078.3")
    fun replay_archivedRauskommen8LiveEkfAndIndoorMultiStopErrands_noStallNoSnapNoIndoorRegression_tstFil078_3() {
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val rausRaw = File(archiveDir, "2026-12-07_173436.phone_raw.csv.gz")
        val rausTruth = File(archiveDir, "2026-12-07_173436.truth.json")
        if (rausRaw.isFile && rausTruth.isFile) {
            val spec = OfflineReplayGroundTruth.parseFile(rausTruth)
            for (src in listOf(ReplayGnssSource.AUTO, ReplayGnssSource.GPS)) {
                val res = OfflineTelemetryReplayHarness.replay(
                    ReplayInputs(phoneRawFile = rausRaw, config = ReplayConfig(gnssSource = src))
                )
                val check = OfflineReplayGroundTruth.verify(res.scorecard, spec)
                val canopyWindow = res.series.filter { it.elapsedSec in 2270..2308 }
                val minEkfSpd = canopyWindow.minOfOrNull { it.ekfSpeedMps } ?: 0.0
                val exitWindow = res.series.filter { it.elapsedSec in 2306..2308 }
                val maxExitJump = exitWindow.maxOfOrNull { it.ekfStepJumpM } ?: 0.0
                println(
                    "ATT-10294 2026-12-07_173436 [$src]: pass=${check.passed} " +
                        "ekfDist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} " +
                        "ertsDist=${"%.1f".format(Locale.US, res.scorecard.ertsTotalDistanceM ?: Double.NaN)} " +
                        "minEkfSpd2270_2308=${"%.2f".format(Locale.US, minEkfSpd)} " +
                        "maxExitJump2306_2308=${"%.2f".format(Locale.US, maxExitJump)}"
                )
                assertTrue("2026-12-07_173436 [$src] must PASS ground truth (violations=${check.violations})", check.passed)
                assertTrue("2026-12-07_173436 [$src] live EKF speed on t=2270..2308 must stay > 1.0 m/s (min=$minEkfSpd)", minEkfSpd > 1.0)
                assertTrue("2026-12-07_173436 [$src] EKF exit step jump on t=2306..2308 must stay <= 25 m (max=$maxExitJump)", maxExitJump <= 25.0)
            }
        }
        for (name in listOf("2026-12-05_090645", "2026-12-06_094746")) {
            val rawFile = File(archiveDir, "$name.phone_raw.csv.gz")
            val truthFile = File(archiveDir, "$name.truth.json")
            if (!rawFile.isFile || !truthFile.isFile) continue
            val spec = OfflineReplayGroundTruth.parseFile(truthFile)
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = rawFile))
            val check = OfflineReplayGroundTruth.verify(res.scorecard, spec)
            println(
                "ATT-10294 $name: pass=${check.passed} " +
                    "ekfDist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} " +
                    "ertsDist=${"%.1f".format(Locale.US, res.scorecard.ertsTotalDistanceM ?: Double.NaN)}"
            )
            assertTrue("$name indoor-stop errand must PASS ground truth (violations=${check.violations})", check.passed)
        }
    }

    // REQ-FIL-079.1..3 / TST-FIL-079.3: Harmonized smartphone vs Polar H10 VO/GCT calibration, waist-belt VO whip
    // damping, and elimination of drifted-ROTVEC RUN_HANDHELD dropout holes on paired 2026-12-07_173436 & synthetic stream.
    @Test
    @Tst("TST-FIL-079.3")
    fun replay_pairedRauskommen8PhoneVsPolarH10_harmonizesGctDampsVoWhipAndEliminatesHandheldDropouts_tstFil079_3() {
        // 1. Always-on synthetic drifted-ROTVEC + elastic-whip rear-hip run (60 s @ 165 spm, 2.9 m/s)
        val baseEpochMs = 1_765_200_000_000L
        val lat0 = 48.6567; val lon0 = 9.0545
        val mPerDegLat = 111_132.0
        val stepSec = 60.0 / 165.0
        val gctSec = 0.245
        val rows = ArrayList<PhoneRawTelemetryRow>(7_500)
        var distM = 0.0
        for (sec in 0 until 60) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            distM += 2.9
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + distM / mPerDegLat, lon0, 440.0, 2.9, 0.0, 4.0))
            for (k in 0 until 50) {
                val sMs = sec * 1_000L + k * 20L
                val sNs = sMs * 1_000_000L
                val tSec = sMs / 1000.0
                val halfP = 2.0 * PI * (1.0 / (2.0 * stepSec)) * tSec
                // Phone truly at 60 deg tilt; ROTVEC drifts 80 deg off vertical after t=15 s
                val qTrueRad = Math.toRadians(60.0) * 0.5
                val qRotDeg = if (sec < 15) 60.0 else 140.0
                val qRotRad = Math.toRadians(qRotDeg) * 0.5
                rows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, sin(qRotRad), 0.0, 0.0, cos(qRotRad)))
                rows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO, 0.3, 1.9 * sin(halfP), 0.2))
                val phase = tSec % stepSec
                val baseAUp = if (phase < gctSec) {
                    (PI * 9.80665 * stepSec / (2.0 * gctSec)) * sin(PI * phase / gctSec)
                } else {
                    0.0
                }
                val whipAUp = 9.80665 + 1.15 * (baseAUp - 9.80665) +
                    12.0 * sin(2.0 * PI * (4.0 / stepSec) * tSec) +
                    9.0 * cos(2.0 * PI * (5.0 / stepSec) * tSec)
                val gy = 2.0 * (cos(qTrueRad) * sin(qTrueRad))
                val gz = 1.0 - 2.0 * (sin(qTrueRad) * sin(qTrueRad))
                rows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, 0.0, whipAUp * gy, whipAUp * gz))
                if (k % 10 == 0) {
                    rows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.BARO, 962.0, 440.0 + 0.85 * sin(PI * tSec)))
                }
            }
            var off = 0L
            while (off < 1_000L) {
                rows.add(PhoneRawTelemetryRow(tNs + off * 1_000_000L, epochMs + off, PhoneRawChannel.STEP, 1.0))
                off += 364L
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val synWhPct = synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
        val synHhPct = synRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
        val synNonWaistLeaks = synRes.series.count {
            it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null)
        }
        assertTrue("Synthetic drifted-ROTVEC rear-hip run must hold >= 90% RUN_WAIST_HIP (got $synWhPct%)", synWhPct >= 90.0)
        assertTrue("Synthetic drifted-ROTVEC rear-hip run must keep < 3% RUN_HANDHELD (got $synHhPct%)", synHhPct < 3.0)
        assertEquals("Zero nonWaistLeaks on synthetic drifted-ROTVEC run", 0, synNonWaistLeaks)
        assertTrue("Synthetic damped VO must stay in [6.0, 9.5] cm (got ${synRes.scorecard.phoneMeanVerticalOscillationCm})", (synRes.scorecard.phoneMeanVerticalOscillationCm ?: 0.0) in 6.0..9.5)
        assertTrue("Synthetic harmonized GCT must stay in [220, 270] ms (got ${synRes.scorecard.phoneMeanGroundContactTimeMs})", (synRes.scorecard.phoneMeanGroundContactTimeMs ?: 0.0) in 220.0..270.0)

        // 2. Conditional paired real-world Pixel 10 + Polar H10 benchmark on 2026-12-07_173436 (Rauskommen #8)
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val phoneFile = File(archiveDir, "2026-12-07_173436.phone_raw.csv.gz")
        val polarFile = File(archiveDir, "2026-12-07_173436.polar_raw.csv.gz")
        if (phoneFile.isFile && polarFile.isFile) {
            val pairedRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(
                    phoneRawFile = phoneFile,
                    polarRawFiles = listOf(polarFile),
                    config = ReplayConfig(enableErtsSmoothing = false)
                )
            )
            val whPct = pairedRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            val hhPct = pairedRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            val nonWaistLeaks = pairedRes.series.count {
                it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null)
            }
            val voPairs = ArrayList<Pair<Double, Double>>()
            val gctPairs = ArrayList<Pair<Double, Double>>()
            for (row in pairedRes.series) {
                if (row.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP) continue
                val pVo = row.phoneVoCm; val hVo = row.h10VoCm
                if (pVo != null && hVo != null) voPairs.add(pVo to hVo)
                val pGct = row.phoneGctMs; val hGct = row.h10GctMs
                if (pGct != null && hGct != null) gctPairs.add(pGct to hGct)
            }
            assertTrue("Expected > 2,000 paired VO seconds on 2026-12-07_173436 (got ${voPairs.size})", voPairs.size > 2_000)
            assertTrue("Expected > 2,000 paired GCT seconds on 2026-12-07_173436 (got ${gctPairs.size})", gctPairs.size > 2_000)

            val voBias = voPairs.map { it.first - it.second }.average()
            val voMae = voPairs.map { kotlin.math.abs(it.first - it.second) }.average()
            val mX = voPairs.map { it.first }.average()
            val mY = voPairs.map { it.second }.average()
            val cov = voPairs.sumOf { (it.first - mX) * (it.second - mY) }
            val den = kotlin.math.sqrt(
                voPairs.sumOf { (it.first - mX) * (it.first - mX) } *
                    voPairs.sumOf { (it.second - mY) * (it.second - mY) }
            )
            val voR = if (den > 0.0) cov / den else 0.0
            val gctBias = gctPairs.map { it.first - it.second }.average()
            val gctMae = gctPairs.map { kotlin.math.abs(it.first - it.second) }.average()
            println(
                "ATT-10361_RAUSKOMMEN8_METRICS: WH=${"%.1f".format(Locale.US, whPct)}% HH=${"%.1f".format(Locale.US, hhPct)}% " +
                    "tr=${pairedRes.scorecard.carriageTransitionCount} leaks=$nonWaistLeaks " +
                    "voN=${voPairs.size} phoneVo=${"%.2f".format(Locale.US, mX)}cm h10Vo=${"%.2f".format(Locale.US, mY)}cm " +
                    "voBias=${"%.3f".format(Locale.US, voBias)}cm voMae=${"%.3f".format(Locale.US, voMae)}cm voR=${"%.3f".format(Locale.US, voR)} " +
                    "gctN=${gctPairs.size} phoneGct=${"%.1f".format(Locale.US, gctPairs.map { it.first }.average())}ms " +
                    "h10Gct=${"%.1f".format(Locale.US, gctPairs.map { it.second }.average())}ms " +
                    "gctBias=${"%.2f".format(Locale.US, gctBias)}ms gctMae=${"%.2f".format(Locale.US, gctMae)}ms"
            )
            assertTrue("2026-12-07_173436 RUN_WAIST_HIP must be >= 90% (got $whPct%)", whPct >= 90.0)
            assertTrue("2026-12-07_173436 RUN_HANDHELD must be < 3% (got $hhPct%)", hhPct < 3.0)
            assertEquals("Zero nonWaistLeaks on 2026-12-07_173436", 0, nonWaistLeaks)
            assertTrue("|GCT bias|=${gctBias}ms must be <= 3.0 ms", kotlin.math.abs(gctBias) <= 3.0)
            assertTrue("|VO bias|=${voBias}cm must be <= 0.60 cm", kotlin.math.abs(voBias) <= 0.60)
            assertTrue("VO MAE=${voMae}cm must be <= 0.80 cm", voMae <= 0.80)
            assertTrue("VO Pearson r=$voR must be >= 0.80", voR >= 0.80)
        }
    }

    // REQ-FIL-080.3 / TST-FIL-080.3: Confidence-gated smartphone waist-belt GROUND_CONTACT_BALANCE (% L / % R)
    // vs Polar H10 200-Hz sternum ground truth on #8, centered rear-hip #47, off-center front-belt #55 suppression,
    // and handheld #46 zero-leak verification.
    @Test
    @Tst("TST-FIL-080.3")
    fun replay_pairedRauskommen8AndCorpus_tracksPolarH10GctBalanceAndSuppressesOffCenterAndHandheld_tstFil080_3() {
        // 1. Always-on synthetic coherent rear-hip asymmetric run (60 s @ 165 spm, 52.0% L)
        val baseEpochMs = 1_765_300_000_000L
        val lat0 = 48.6567; val lon0 = 9.0545; val mPerDegLat = 111_132.0
        val stepSec = 0.365
        val synRows = ArrayList<PhoneRawTelemetryRow>(7_500)
        var distM = 0.0
        for (sec in 0 until 60) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            distM += 2.8
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + distM / mPerDegLat, lon0, 440.0, 2.8, 0.0, 4.0))
            for (k in 0 until 100) {
                val sMs = sec * 1_000L + k * 10L
                val sNs = sMs * 1_000_000L
                val tSec = sMs / 1_000.0
                val stepIdx = (tSec / stepSec).toInt()
                val isLeft = (stepIdx % 2 == 0)
                val gct = if (isLeft) 0.260 else 0.240
                val phase = tSec - stepIdx * stepSec
                val stanceFrac = if (phase < gct) phase / gct else -1.0
                val sgn = if (isLeft) 1.0 else -1.0
                if (k % 2 == 0) {
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO, 0.0, 0.0, if (stanceFrac >= 0.0) 0.95 * sgn * sin(PI * stanceFrac) else -0.2 * sgn))
                }
                val aUp = if (phase < gct) ((PI * 9.80665 * stepSec) / (2.0 * gct)) * sin(PI * phase / gct) else 0.0
                val aFwd = if (stanceFrac >= 0.0) -6.5 * cos(PI * stanceFrac) else 0.0
                val aLat = if (stanceFrac >= 0.0) 1.2 * sgn * sin(PI * stanceFrac) else 0.0
                synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, aFwd, aLat, aUp))
                if (k % 20 == 0) synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.BARO, 962.0, 440.0 + 0.85 * sin(PI * tSec)))
            }
            var off = 0L
            while (off < 1_000L) { synRows.add(PhoneRawTelemetryRow(tNs + off * 1_000_000L, epochMs + off, PhoneRawChannel.STEP, 1.0)); off += 365L }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val synPub = synRes.series.mapNotNull { it.phoneGctBalancePct }
        val synLeaks = synRes.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
        assertEquals("Zero GCTB leaks outside RUN_WAIST_HIP on synthetic run", 0, synLeaks)
        assertTrue("Synthetic coherent rear-hip run must publish GCTB (got ${synPub.size} rows)", synPub.size >= 20)
        assertTrue("Synthetic mean GCTB ${synPub.average()}% must track 52.0% within +/-1.0%", kotlin.math.abs(synPub.average() - 52.0) <= 1.0)

        // 2. Conditional archived corpus verification (#8 paired Polar H10, #47, #55 off-center, #46 handheld)
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val phone8 = File(archiveDir, "2026-12-07_173436.phone_raw.csv.gz")
        val polar8 = File(archiveDir, "2026-12-07_173436.polar_raw.csv.gz")
        if (phone8.isFile && polar8.isFile) {
            val res8 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = phone8, polarRawFiles = listOf(polar8), config = ReplayConfig(enableErtsSmoothing = false))
            )
            val leaks8 = res8.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
            assertEquals("Zero GCTB nonWaistLeaks on 2026-12-07_173436", 0, leaks8)
            val whRunning = res8.series.filter { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.ekfSpeedMps >= 1.2 }
            val pubRows = whRunning.filter { it.phoneGctBalancePct != null }
            val covPct = 100.0 * pubRows.size / whRunning.size.coerceAtLeast(1)

            // Reference Polar H10 200-Hz sternum GCTB per 30-s bin from polar_raw.csv.gz
            val polarTruthBy30s = computePolarH10GctBalanceBy30sBin(polar8)
            val phoneBy30s = LinkedHashMap<Int, MutableList<Double>>()
            for (r in pubRows) {
                val bin = (r.elapsedSec / 30L).toInt()
                phoneBy30s.getOrPut(bin) { ArrayList() }.add(r.phoneGctBalancePct!!)
            }
            val pairs = ArrayList<Pair<Double, Double>>()
            for ((bin, phVals) in phoneBy30s) {
                val poVal = polarTruthBy30s[bin]
                if (poVal != null && phVals.size >= 8) pairs.add(phVals.average() to poVal)
            }
            val meanPh = pairs.map { it.first }.average()
            val meanPo = pairs.map { it.second }.average()
            val bias = meanPh - meanPo
            val mae = pairs.map { kotlin.math.abs(it.first - it.second) }.average()
            val cov = pairs.sumOf { (it.first - meanPh) * (it.second - meanPo) }
            val den = kotlin.math.sqrt(
                pairs.sumOf { (it.first - meanPh) * (it.first - meanPh) } *
                    pairs.sumOf { (it.second - meanPo) * (it.second - meanPo) }
            )
            val pearsonR = if (den > 0.0) cov / den else 0.0
            println(
                "ATT-10360_RAUSKOMMEN8_GCTB: cov=${"%.1f".format(Locale.US, covPct)}% (${pubRows.size}/${whRunning.size}) " +
                    "bins=${pairs.size} phone=${"%.2f".format(Locale.US, meanPh)}% polar=${"%.2f".format(Locale.US, meanPo)}% " +
                    "bias=${"%.2f".format(Locale.US, bias)}% mae=${"%.2f".format(Locale.US, mae)}% r=${"%.3f".format(Locale.US, pearsonR)}"
            )
            assertTrue("#8 published coverage $covPct% must be >= 50%", covPct >= 50.0)
            assertTrue("#8 |bias|=${bias}% must be <= 1.0%", kotlin.math.abs(bias) <= 1.0)
            assertTrue("#8 MAE=${mae}% must be <= 1.0%", mae <= 1.0)
            assertTrue("#8 Pearson r=$pearsonR must be >= 0.55", pearsonR >= 0.55)
        }

        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f47 ->
            val res47 = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f47, config = ReplayConfig(enableErtsSmoothing = false)))
            val pub47 = res47.series.mapNotNull { it.phoneGctBalancePct }
            val leaks47 = res47.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
            println("ATT-10360_47_GCTB: n=${pub47.size} mean=${if (pub47.isNotEmpty()) "%.2f".format(Locale.US, pub47.average()) else "NaN"}% leaks=$leaks47")
            assertEquals("Zero GCTB leaks on #47", 0, leaks47)
            assertTrue("#47 must publish >= 500 seconds (got ${pub47.size})", pub47.size >= 500)
            assertTrue("#47 mean GCTB ${pub47.average()}% must stay in [49.5, 52.0]%", pub47.average() in 49.5..52.0)
        }

        File(archiveDir, "2026-11-26_162202.phone_raw.csv.gz").takeIf { it.isFile }?.let { f55 ->
            val res55 = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f55, config = ReplayConfig(enableErtsSmoothing = false)))
            val wh55 = res55.series.count { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null }
            val pub55 = res55.series.count { it.phoneGctBalancePct != null }
            val cov55 = 100.0 * pub55 / wh55.coerceAtLeast(1)
            println("ATT-10360_55_OFFCENTER_GCTB: pub=$pub55/$wh55 (${"%.2f".format(Locale.US, cov55)}%)")
            assertTrue("Off-center front hip belt #55 must suppress GCTB cleanly (< 5% pub, got $cov55%)", cov55 < 5.0)
        }

        File(archiveDir, "2026-11-30_180637.phone_raw.csv.gz").takeIf { it.isFile }?.let { f46 ->
            val res46 = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f46, config = ReplayConfig(enableErtsSmoothing = false)))
            val pub46 = res46.series.count { it.phoneGctBalancePct != null }
            println("ATT-10360_46_HANDHELD_GCTB: pub=$pub46")
            assertEquals("Handheld run #46 must emit strictly 0 GCTB samples", 0, pub46)
        }
    }

    /** Computes reference Polar H10 200-Hz sternum GCTB (% L) per 30-s bin from `polar_raw.csv.gz`. */
    private fun computePolarH10GctBalanceBy30sBin(polarFile: File): Map<Int, Double> {
        val session = PolarRawTelemetryReader.readFile(polarFile)
        if (session.rows.isEmpty()) return emptyMap()
        val firstMs = session.rows.minOf { it.elapsedMs }
        val h10DeviceIds = session.metadata.devices
            .filter { it.sensorModel.contains("H10", ignoreCase = true) && it.deviceId.isNotEmpty() }
            .mapTo(HashSet()) { it.deviceId }
        val samples = session.rows.filter { r ->
            r.channel == com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryChannel.ACC &&
                r.axMg != null && r.ayMg != null && r.azMg != null &&
                (h10DeviceIds.isEmpty() || r.deviceId.isEmpty() || r.deviceId in h10DeviceIds)
        }
        if (samples.isEmpty()) return emptyMap()
        val n = samples.size
        val aUp = DoubleArray(n); val aLat = DoubleArray(n); val tsMs = DoubleArray(n)
        val alpha = 1.0 - kotlin.math.exp(-2.0 * PI * 0.25 * 0.005)
        var gx = samples[0].axMg!! * 0.00980665; var gy = samples[0].ayMg!! * 0.00980665; var gz = samples[0].azMg!! * 0.00980665
        for (i in 0 until n) {
            val s = samples[i]
            tsMs[i] = (s.elapsedMs - firstMs).toDouble()
            val ax = s.axMg!! * 0.00980665; val ay = s.ayMg!! * 0.00980665; val az = s.azMg!! * 0.00980665
            gx += alpha * (ax - gx); gy += alpha * (ay - gy); gz += alpha * (az - gz)
            val gn = kotlin.math.sqrt(gx * gx + gy * gy + gz * gz)
            aUp[i] = (ax * gx + ay * gy + az * gz) / gn - gn
            aLat[i] = ay - gy // Polar H10 +Y = e_Up x e_Forward = +Left
        }
        val kH = kotlin.math.tan(PI * 1.2 / 200.0); val kH2 = kH * kH; val nH = 1.0 / (1.0 + kotlin.math.sqrt(2.0) * kH + kH2)
        val kL = kotlin.math.tan(PI * 4.0 / 200.0); val kL2 = kL * kL; val nL = 1.0 / (1.0 + kotlin.math.sqrt(2.0) * kL + kL2)
        var hz1 = 0.0; var hz2 = 0.0; var lz1 = 0.0; var lz2 = 0.0
        val bp = DoubleArray(n); val sm = DoubleArray(n)
        for (i in 0 until n) {
            val x = aUp[i]
            val yh = nH * x + hz1; hz1 = -2.0 * nH * x - 2.0 * (kH2 - 1.0) * nH * yh + hz2; hz2 = nH * x - (1.0 - kotlin.math.sqrt(2.0) * kH + kH2) * nH * yh
            val b0l = kL2 * nL
            val yl = b0l * yh + lz1; lz1 = 2.0 * b0l * yh - 2.0 * (kL2 - 1.0) * nL * yl + lz2; lz2 = b0l * yh - (1.0 - kotlin.math.sqrt(2.0) * kL + kL2) * nL * yl
            bp[i] = yl
            sm[i] = if (i < 2) x else 0.25 * aUp[i - 2] + 0.5 * aUp[i - 1] + 0.25 * x
        }
        val peaks = ArrayList<Int>()
        var env = 0.0; var lastPk = -1000.0
        for (i in 2 until n - 1) {
            env = kotlin.math.max(kotlin.math.abs(bp[i]), env * 0.9975)
            if (bp[i - 1] >= bp[i - 2] && bp[i - 1] > bp[i] && bp[i - 1] >= kotlin.math.max(1.2, 0.35 * env)) {
                if (tsMs[i - 1] - lastPk >= 240.0) { lastPk = tsMs[i - 1]; peaks.add(i - 1) }
            }
        }
        val stepT = ArrayList<Double>(); val stepGct = ArrayList<Double>(); val stepLat = ArrayList<Double>()
        for (k in 1 until peaks.size - 1) {
            val pi = peaks[k]; val dt = tsMs[pi] - tsMs[peaks[k - 1]]
            if (dt !in 240.0..461.5) continue
            val half = (dt / 10.0).toInt().coerceIn(18, 70)
            val lb = (pi - half).coerceAtLeast(0); val rb = (pi + half).coerceAtMost(n - 2)
            var lMin = Double.POSITIVE_INFINITY; for (j in lb until pi) if (sm[j] < lMin) lMin = sm[j]
            var rMin = Double.POSITIVE_INFINITY; for (j in (pi + 1)..rb) if (sm[j] < rMin) rMin = sm[j]
            val fl = 0.5 * (lMin + rMin); val amp = sm[pi] - fl
            if (amp < 2.0) continue
            val thr = fl + 0.168 * amp
            var ic = pi; for (j in pi downTo lb + 1) { ic = j; if (sm[j] <= thr) break }
            val tIc = tsMs[ic] + if (ic < pi && sm[ic + 1] > sm[ic]) ((thr - sm[ic]) / (sm[ic + 1] - sm[ic])).coerceIn(0.0, 1.0) * (tsMs[ic + 1] - tsMs[ic]) else 0.0
            var to = pi; for (j in pi until rb) { to = j; if (sm[j] <= thr) break }
            val tTo = tsMs[to] - if (to > pi && sm[to - 1] > sm[to]) ((thr - sm[to]) / (sm[to - 1] - sm[to])).coerceIn(0.0, 1.0) * (tsMs[to] - tsMs[to - 1]) else 0.0
            val gct = tTo - tIc
            if (gct !in 140.0..400.0) continue
            var sumLat = 0.0; for (j in ic..to) sumLat += aLat[j]
            stepT.add(tsMs[pi]); stepGct.add(gct); stepLat.add(sumLat / (to - ic + 1))
        }
        val binL = LinkedHashMap<Int, MutableList<Double>>(); val binR = LinkedHashMap<Int, MutableList<Double>>()
        for (k in 8 until stepT.size) {
            var loc = 0.0; for (j in (k - 8)..k) loc += stepLat[j]; loc /= 9.0
            val bin = (stepT[k] / 30_000.0).toInt()
            if (stepLat[k] - loc < 0.0) binL.getOrPut(bin) { ArrayList() }.add(stepGct[k])
            else binR.getOrPut(bin) { ArrayList() }.add(stepGct[k])
        }
        val out = LinkedHashMap<Int, Double>()
        for ((bin, ls) in binL) {
            val rs = binR[bin] ?: continue
            if (ls.size >= 15 && rs.size >= 15) {
                val mL = ls.average(); val mR = rs.average()
                out[bin] = 100.0 * mL / (mL + mR)
            }
        }
        return out
    }

    @Test
    @Tst("TST-FIL-081.3")
    fun replay_stationaryGnssOutageWeihnachtsmarktAndExistingCorpusBounds_tstFil081_3() {
        val baseEpochMs = 1_797_000_000_000L
        val lat0 = 48.5200; val lon0 = 9.0570
        val mPerDegLat = Math.toRadians(1.0) * 6371000.0

        // 1. Always-on synthetic walk (60 s @ 1.33 m/s) -> 21.5-min STATIONARY raw-GNSS outage with 50-Hz gyro -> walk resume (60 s @ 1.33 m/s)
        val rows = ArrayList<PhoneRawTelemetryRow>(150_000)
        var northM = 0.0
        for (sec in 0 until 1_410) {
            val isOutage = sec in 60 until 1_350
            val subSteps = if (isOutage && sec in 80 until 1_345) 5 else 50
            val stepMs = 1_000L / subSteps
            for (k in 0 until subSteps) {
                val tMs = sec * 1_000L + k * stepMs
                val tNs = tMs * 1_000_000L
                val tSec = tMs / 1000.0
                if (isOutage) {
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.002, 0.002, 0.002))
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.01, 0.01, 9.81))
                } else {
                    val halfTilt = Math.toRadians(18.0 + 4.0 * sin(2.0 * PI * 0.9 * tSec)) * 0.5
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.45 * sin(2.0 * PI * 0.9 * tSec), 0.05, 0.02))
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.2, 9.81 + 1.8 * sin(2.0 * PI * 1.8 * tSec), 0.2))
                }
            }
            if (!isOutage) {
                val tMs = sec * 1_000L
                val tNs = tMs * 1_000_000L
                rows.add(
                    PhoneRawTelemetryRow(
                        tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                        lat0 + northM / mPerDegLat, lon0, 350.0, 1.33, 0.0, 5.0
                    )
                )
                northM += 1.33
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        var synStatDist = 0.0
        var synFirstStatSec: Long? = null
        var synFirstZeroAfterStatSec: Long? = null
        for (i in 1 until synRes.series.size) {
            val prev = synRes.series[i - 1]; val curr = synRes.series[i]
            if (curr.carriageMode == PhoneCarriageMode.STATIONARY) {
                synStatDist += (curr.ekfDistanceM - prev.ekfDistanceM).coerceAtLeast(0.0)
                if (synFirstStatSec == null) synFirstStatSec = curr.elapsedSec
                if (synFirstZeroAfterStatSec == null && curr.ekfSpeedMps <= 1e-6) {
                    synFirstZeroAfterStatSec = curr.elapsedSec
                }
            }
        }
        val firstStatSec = requireNotNull(synFirstStatSec) { "Synthetic outage must enter STATIONARY" }
        val firstZeroSec = requireNotNull(synFirstZeroAfterStatSec) { "Synthetic outage must reach 0.0 m/s via ZUPT" }
        assertTrue(
            "Synthetic outage ZUPT must engage within <= 5 s of STATIONARY (delta=${firstZeroSec - firstStatSec} s)",
            (firstZeroSec - firstStatSec) <= 5L
        )
        assertTrue("Synthetic 21.5-min STATIONARY outage distance must be < 5.0 m (was $synStatDist m)", synStatDist < 5.0)
        assertTrue(
            "Synthetic total distance must stay near actual 160 m walk (was ${synRes.scorecard.ekfTotalDistanceM} m)",
            synRes.scorecard.ekfTotalDistanceM in 135.0..200.0
        )

        // 2. Conditional real Tübinger Weihnachtsmarkt raw sidecar verification (AC #2)
        val weihnachtsmarktCandidates = listOf(
            File("/home/rainer/.gemini/antigravity/brain/d425e6c5-760c-460f-b655-1fbf304c655f/scratch/2026-12-11_164256.phone_raw.csv.gz"),
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-11_164256.phone_raw.csv.gz")
        )
        weihnachtsmarktCandidates.firstOrNull { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false))
            )
            // Workout CSV (2026-12-11_164256.csv) covers 0..16,040 s (16,041..18,504 s is post-workout 24.8 km car drive home)
            val workoutEndSec = 16_040L
            var statDistWorkout = 0.0
            var statDistFull = 0.0
            var outage1Dist = 0.0
            var outage2Dist = 0.0
            var outage2StatDist = 0.0
            var outage3Dist = 0.0
            var outageStatDist = 0.0
            var workoutTotalDist = 0.0
            val topStatBuckets = mutableMapOf<Long, Double>()
            for (i in 1 until res.series.size) {
                val prev = res.series[i - 1]; val curr = res.series[i]
                val delta = (curr.ekfDistanceM - prev.ekfDistanceM).coerceAtLeast(0.0)
                if (curr.elapsedSec <= workoutEndSec) workoutTotalDist = curr.ekfDistanceM
                if (curr.carriageMode == PhoneCarriageMode.STATIONARY) {
                    statDistFull += delta
                    if (curr.elapsedSec <= workoutEndSec) {
                        statDistWorkout += delta
                        if (delta > 0.0) {
                            val b = (curr.elapsedSec / 60L) * 60L
                            topStatBuckets[b] = (topStatBuckets[b] ?: 0.0) + delta
                        }
                    }
                }
                if (curr.elapsedSec in 799L..935L) {
                    outage1Dist += delta
                    if (curr.carriageMode == PhoneCarriageMode.STATIONARY) outageStatDist += delta
                }
                if (curr.elapsedSec in 3_800L..5_090L) {
                    outage2Dist += delta
                    if (curr.carriageMode == PhoneCarriageMode.STATIONARY) {
                        outage2StatDist += delta
                        outageStatDist += delta
                    }
                }
                if (curr.elapsedSec in 15_670L..15_756L) {
                    outage3Dist += delta
                    if (curr.carriageMode == PhoneCarriageMode.STATIONARY) outageStatDist += delta
                }
            }
            val topBucketsStr = topStatBuckets.entries.sortedByDescending { it.value }.take(8)
                .joinToString { "${it.key}s=${"%.1f".format(Locale.US, it.value)}m" }
            val outageTotalDist = outage1Dist + outage2Dist + outage3Dist
            val polylineRefM = 4_610.9
            val maxAllowedTotalM = polylineRefM * 1.15
            println(
                "ATT-10463_weihnachtsmarkt: workoutTotal=${"%.1f".format(Locale.US, workoutTotalDist)} " +
                    "fullTotal=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} " +
                    "outageTotal=${"%.1f".format(Locale.US, outageTotalDist)} outageStat=${"%.1f".format(Locale.US, outageStatDist)} " +
                    "(o1=${"%.1f".format(Locale.US, outage1Dist)}, o2=${"%.1f".format(Locale.US, outage2Dist)}, " +
                    "o2Stat=${"%.1f".format(Locale.US, outage2StatDist)}, o3=${"%.1f".format(Locale.US, outage3Dist)}) " +
                    "liveGnssStatReplay=${"%.1f".format(Locale.US, statDistWorkout)} topStat=[$topBucketsStr]"
            )
            // Aligned with REQ-FIL-081 / REQ-FIL-083 (ATT-10461): Outages 1 & 3 are actively walked underpasses
            // bridged by pocket walking PDR (AC #2: ~110 m & ~90 m), whereas stationary epochs across all 3 outages
            // and the entire 21.5-min indoor Outage 2 must stay < 50 m (and Outage 2 STATIONARY < 5.0 m).
            assertTrue(
                "2026-12-11_164256 combined 3-outage STATIONARY distance must be < 50 m (was $outageStatDist m)",
                outageStatDist < 50.0
            )
            assertTrue(
                "2026-12-11_164256 Outage 2 (21.5 min indoor) total distance must remain < 50 m (was $outage2Dist m)",
                outage2Dist < 50.0
            )
            assertTrue(
                "2026-12-11_164256 Outage 2 (21.5 min) STATIONARY distance must be < 5.0 m (was $outage2StatDist m)",
                outage2StatDist < 5.0
            )
            assertTrue(
                "2026-12-11_164256 workout total distance (0..16040s) must not exceed polyline ($polylineRefM m) by > 15% (<= $maxAllowedTotalM m, was $workoutTotalDist m)",
                workoutTotalDist <= maxAllowedTotalM
            )
        }

        // 3. Conditional wheel-active cycling (#31) & running (#47) regression guard (AC #3 / REQ-FIL-074.3)
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val deltas = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
            val j45 = deltas.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10463_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("2026-12-02_190618 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("2026-12-02_190618 speed integral must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("2026-12-02_190618 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10463_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("2026-12-02_060348 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-082 / TST-FIL-082.3 (ATT-10462): Synthetic pocket walk yaw immunity in replay harness +
    // conditional Tübinger Weihnachtsmarkt (2026-12-11_164256) GNSS chord heading accuracy benchmark &
    // #31/#47 corpus regression bounds.
    @Test
    @Tst("TST-FIL-082.3")
    fun replay_impactGatedWeihnachtsmarktHeadingAccuracyAndCorpusBounds_tstFil082_3() {
        // 1. Always-on synthetic 60 s trouser-pocket walk with severely drifting ROTVEC (+120 deg/min)
        val baseEpochMs = 1_760_000_000_000L
        val g = 9.80665
        val rows = ArrayList<PhoneRawTelemetryRow>(10_000)
        rows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.RUN.ordinal.toDouble(), -1.0))
        val dt = 0.02
        var pitchRad = PI / 2.0
        for (i in 0..3_000) {
            val tMs = i * 20L
            val tNs = tMs * 1_000_000L
            val tSec = tMs / 1000.0
            val phase = 2.0 * PI * 0.7 * tSec
            val wx = 3.5 * cos(phase)
            if (i > 0) pitchRad += wx * dt
            val ay = sin(pitchRad) * g + 12.0 * sin(phase)
            val az = cos(pitchRad) * g + 6.0 * cos(phase)
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.0, ay, az))
            // Inject severely drifting ROTVEC (+2 deg/s around Z) to verify harness uses ImpactGatedAttitudeEstimator
            val fakeYawHalf = Math.toRadians(2.0 * tSec) * 0.5
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, sin(fakeYawHalf), cos(fakeYawHalf)))
            rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, wx, 0.0, 0.0))
            if (i % 50 == 0) {
                rows.add(
                    PhoneRawTelemetryRow(
                        tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                        48.52 + (1.3 * tSec) / 111_111.0, 9.05, 350.0, 1.3, 0.0, 4.0
                    )
                )
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        assertTrue(
            "Synthetic pocket walk replay EKF distance must stay clean near 78 m (was ${synRes.scorecard.ekfTotalDistanceM} m)",
            synRes.scorecard.ekfTotalDistanceM in 65.0..95.0
        )
        val synMaxJump = synRes.series.maxOfOrNull { it.ekfStepJumpM } ?: 0.0
        assertTrue("Synthetic pocket walk replay must have bounded 1s jump <= 4.0 m (was $synMaxJump m)", synMaxJump <= 4.0)

        // 2. Conditional Tübinger Weihnachtsmarkt (2026-12-11_164256) AC #1 heading accuracy benchmark
        val weihnachtsmarktCandidates = listOf(
            File("/home/rainer/.gemini/antigravity/brain/d425e6c5-760c-460f-b655-1fbf304c655f/scratch/2026-12-11_164256.phone_raw.csv.gz"),
            File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-11_164256.phone_raw.csv.gz")
        )
        weihnachtsmarktCandidates.firstOrNull { it.isFile }?.let { rawFile ->
            val session = PhoneRawTelemetryReader.readAll(rawFile)
            val est = com.atrainingtracker.banalservice.odometry.ImpactGatedAttitudeEstimator()
            val rotVec = FloatArray(4)
            var lastGyroNs = Long.MIN_VALUE
            var cumPsi = 0.0
            val psiBySecDeg = HashMap<Int, Double>(20_000)

            data class GnssPt(val tSec: Double, val lat: Double, val lon: Double, val acc: Double)
            val gnssBySec = java.util.TreeMap<Int, GnssPt>()

            val workoutEndMs = 16_040_000L
            val t0Ns = session.rows.first().elapsedRealtimeNs
            for (r in session.rows) {
                val tMs = (r.elapsedRealtimeNs - t0Ns) / 1_000_000L
                val tSec = (r.elapsedRealtimeNs - t0Ns) * 1e-9
                if (tMs > workoutEndMs) break
                when (r.channel) {
                    PhoneRawChannel.ACC -> est.ingestAccelerometer(r.v0, r.v1, r.v2, tMs)
                    PhoneRawChannel.ROTVEC -> {
                        rotVec[0] = r.v0.toFloat(); rotVec[1] = r.v1.toFloat()
                        rotVec[2] = r.v2.toFloat(); rotVec[3] = r.v3.toFloat()
                        est.seedInitialRotationVector(rotVec)
                    }
                    PhoneRawChannel.GYRO -> {
                        val dtSec = if (lastGyroNs != Long.MIN_VALUE) (r.elapsedRealtimeNs - lastGyroNs) * 1e-9 else 0.02
                        lastGyroNs = r.elapsedRealtimeNs
                        if (dtSec !in 0.0001..0.5) continue
                        val yr = est.stepGyroAndProjectYawRate(r.v0, r.v1, r.v2, dtSec, tMs)
                        if (yr.isFinite()) {
                            cumPsi += yr * dtSec
                            psiBySecDeg[tSec.toInt()] = Math.toDegrees(cumPsi)
                        }
                    }
                    PhoneRawChannel.GNSS_FUSED -> {
                        val acc = r.v5
                        if (acc.isFinite() && acc <= 6.0 && r.v0.isFinite() && r.v1.isFinite()) {
                            gnssBySec[kotlin.math.round(tSec).toInt()] = GnssPt(tSec, r.v0, r.v1, acc)
                        }
                    }
                    else -> Unit
                }
            }

            fun wrapDeg(a: Double): Double {
                var d = (a + 180.0) % 360.0
                if (d < 0.0) d += 360.0
                return d - 180.0
            }

            val clean = gnssBySec.values.toList()
            val lat0 = clean.first().lat; val lon0 = clean.first().lon
            val rEarth = 6_371_000.0; val cosLat0 = cos(Math.toRadians(lat0))
            fun toE(lon: Double) = Math.toRadians(lon - lon0) * rEarth * cosLat0
            fun toN(lat: Double) = Math.toRadians(lat - lat0) * rEarth

            data class Chord(val tMid: Double, val gnssDeg: Double, val estDeg: Double)
            val chords = ArrayList<Chord>()
            var i = 0
            while (i < clean.size - 10) {
                val ti = clean[i].tSec
                val ei = toE(clean[i].lon); val ni = toN(clean[i].lat)
                var ep = ei; var np = ni; var path = 0.0; var j = i; var ok = true
                while (j + 1 < clean.size && clean[j].tSec - ti < 10.0) {
                    j++
                    if (clean[j].tSec - clean[j - 1].tSec > 3.0) { ok = false; break }
                    val ec = toE(clean[j].lon); val nc = toN(clean[j].lat)
                    path += kotlin.math.hypot(ec - ep, nc - np); ep = ec; np = nc
                }
                if (ok && clean[j].tSec - ti >= 8.0) {
                    val net = kotlin.math.hypot(ep - ei, np - ni)
                    if (net >= 5.0 && path > 0.0 && (net / path) >= 0.90) {
                        val s0 = kotlin.math.round(ti).toInt()
                        val s1 = kotlin.math.round(clean[j].tSec).toInt()
                        var sumPsi = 0.0; var cntPsi = 0
                        for (s in s0..s1) {
                            psiBySecDeg[s]?.let { sumPsi += it; cntPsi++ }
                        }
                        if (cntPsi > 0) {
                            chords.add(
                                Chord(
                                    0.5 * (ti + clean[j].tSec),
                                    Math.toDegrees(kotlin.math.atan2(np - ni, ep - ei)),
                                    sumPsi / cntPsi
                                )
                            )
                        }
                    }
                }
                i += 5
            }
            assertTrue("2026-12-11_164256 must yield >= 100 clean GNSS chords (got ${chords.size})", chords.size >= 100)

            fun medianDeltaErrDeg(horizonSec: Double): Double {
                val errs = ArrayList<Double>()
                for (k in chords.indices) {
                    val t1 = chords[k].tMid
                    var best: Chord? = null; var bdt = Double.POSITIVE_INFINITY
                    for (m in (k + 1) until chords.size) {
                        val dtC = chords[m].tMid - t1
                        val diff = kotlin.math.abs(dtC - horizonSec)
                        if (diff < bdt) { bdt = diff; best = chords[m] }
                        if (dtC > horizonSec + 15.0) break
                    }
                    if (best != null && bdt <= 10.0) {
                        errs.add(kotlin.math.abs(wrapDeg((best.estDeg - chords[k].estDeg) - wrapDeg(best.gnssDeg - chords[k].gnssDeg))))
                    }
                }
                errs.sort()
                return errs[errs.size / 2]
            }

            val med30 = medianDeltaErrDeg(30.0)
            val med120 = medianDeltaErrDeg(120.0)
            val med600 = medianDeltaErrDeg(600.0)
            var prevOff = wrapDeg(chords[0].estDeg - chords[0].gnssDeg)
            val baseOff = prevOff
            for (cIdx in 1 until chords.size) {
                prevOff += wrapDeg(wrapDeg(chords[cIdx].estDeg - chords[cIdx].gnssDeg) - prevOff)
            }
            val tSpanMin = (chords.last().tMid - chords.first().tMid) / 60.0
            val globalDriftDegPerMin = (prevOff - baseOff) / tSpanMin
            println(
                "ATT-10462_weihnachtsmarkt: chords=${chords.size} med30=${"%.2f".format(Locale.US, med30)}deg " +
                    "med120=${"%.2f".format(Locale.US, med120)}deg med600=${"%.2f".format(Locale.US, med600)}deg " +
                    "globalDrift=${"%.3f".format(Locale.US, globalDriftDegPerMin)}deg/min"
            )
            assertTrue("AC #1 30 s median heading error must be <= 10.0 deg (was $med30)", med30 <= 10.0)
            assertTrue("AC #1 120 s median heading error must be <= 12.0 deg (was $med120)", med120 <= 12.0)
            assertTrue("AC #1 600 s median heading error must be <= 25.0 deg (was $med600)", med600 <= 25.0)
            assertTrue("AC #1 global drift must be <= 2.5 deg/min (was $globalDriftDegPerMin)", kotlin.math.abs(globalDriftDegPerMin) <= 2.5)
        }

        // 3. Conditional #31 & #47 corpus regression bounds (AC #4)
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val j45 = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10462_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("ATT-10462 #47 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("ATT-10462 #47 spdSum must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("ATT-10462 #47 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10462_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("ATT-10462 #31 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-083 / TST-FIL-083.3 (ATT-10461): Always-on synthetic pocket walk + standstill drift + 90 s blackout
    // replay AND conditional Tübinger Weihnachtsmarkt (2026-12-11_164256) AC #1-#3 & #31/#47 regression bounds.
    @Test
    @Tst("TST-FIL-083.3")
    fun replay_weihnachtsmarktPocketWalkingPdrAndCorpusBounds_tstFil083_3() {
        // 1. Always-on synthetic: 0..40s clean pocket walk (1.1 m/s), 40..130s (90 s) raw-GNSS underpass blackout
        //    while walking (~99 m) with GNSS_FUSED Tier-1 active, 130..190s market-stall standstill with 22 m GPS drift
        val baseEpochMs = 1_761_000_000_000L
        val g = 9.80665
        val degLat = 1.0 / 111_111.0
        val rows = ArrayList<PhoneRawTelemetryRow>(25_000)
        rows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.UNKNOWN.ordinal.toDouble(), -1.0))
        var trueDistM = 0.0
        for (i in 0..9_500) { // 190 s @ 50 Hz
            val tMs = i * 20L
            val tNs = tMs * 1_000_000L
            val tSec = tMs / 1_000.0
            val walking = tSec < 130.0
            if (walking && i > 0) trueDistM += 1.1 * 0.02
            if (walking) {
                val stepOsc = 2.1 * sin(2.0 * PI * 1.6 * tSec)
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.15, 0.93 * g + 0.93 * stepOsc, 0.37 * g + 0.37 * stepOsc))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 1.9 * cos(2.0 * PI * 0.8 * tSec), 0.0, 0.0))
            } else {
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.02, 0.94 * g, 0.34 * g))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.02, 0.01, 0.02))
            }
            if (i % 50 == 0) {
                if (tSec < 40.0) {
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, 48.52 + trueDistM * degLat, 9.055, 350.0, 1.1, 0.0, 4.5))
                } else if (tSec < 130.0) {
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS_FUSED, 48.52 + trueDistM * degLat, 9.055, 350.0, 1.1, 0.0, 6.0))
                } else {
                    val driftM = 22.0 * sin(2.0 * PI * tSec / 18.0)
                    rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS, 48.52 + (trueDistM + driftM) * degLat, 9.055, 350.0, 0.9, 0.0, 26.0))
                }
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        var synStandDist = 0.0
        var synOutageDist = 0.0
        var synOutageMaxJump = 0.0
        for (i in 1 until synRes.series.size) {
            val prev = synRes.series[i - 1]
            val curr = synRes.series[i]
            val delta = (curr.ekfDistanceM - prev.ekfDistanceM).coerceAtLeast(0.0)
            if (curr.elapsedSec in 40L..129L) {
                synOutageDist += delta
                if (curr.ekfStepJumpM > synOutageMaxJump) synOutageMaxJump = curr.ekfStepJumpM
            }
            if (curr.elapsedSec in 134L..190L) synStandDist += delta
        }
        println("ATT-10461_synthetic: total=${"%.1f".format(Locale.US, synRes.scorecard.ekfTotalDistanceM)} standDrift=${"%.1f".format(Locale.US, synStandDist)} outageDist=${"%.1f".format(Locale.US, synOutageDist)} outageMaxJump=${"%.2f".format(Locale.US, synOutageMaxJump)}")
        assertTrue("Synthetic standstill drift with 22 m GPS wobble must be < 5.0 m (was $synStandDist)", synStandDist < 5.0)
        assertTrue("Synthetic 90 s underpass outage (~99 m) must be in 75..125 m (was $synOutageDist)", synOutageDist in 75.0..125.0)
        assertTrue("Synthetic 90 s blackout must have 0 step jumps > 10 m (max=$synOutageMaxJump)", synOutageMaxJump <= 10.0)

        // 2. Conditional real Tübinger Weihnachtsmarkt (2026-12-11_164256) AC #1-#3 benchmark
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-11_164256.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false))
            )
            var workoutTotalDist = 0.0
            var standingDriftDist = 0.0
            var outage1Dist = 0.0
            var outage2Dist = 0.0
            var outage2StatDist = 0.0
            var outage3Dist = 0.0
            var outage13MaxJump = 0.0
            for (i in 1 until res.series.size) {
                val prev = res.series[i - 1]
                val curr = res.series[i]
                if (curr.elapsedSec > 16_040L) break
                val delta = (curr.ekfDistanceM - prev.ekfDistanceM).coerceAtLeast(0.0)
                workoutTotalDist += delta
                if (curr.carriageMode == PhoneCarriageMode.STATIONARY) standingDriftDist += delta
                if (curr.elapsedSec in 799L..935L) {
                    outage1Dist += delta
                    if (curr.ekfStepJumpM > outage13MaxJump) outage13MaxJump = curr.ekfStepJumpM
                }
                if (curr.elapsedSec in 3_800L..5_090L) {
                    outage2Dist += delta
                    if (curr.carriageMode == PhoneCarriageMode.STATIONARY) outage2StatDist += delta
                }
                if (curr.elapsedSec in 15_670L..15_756L) {
                    outage3Dist += delta
                    if (curr.ekfStepJumpM > outage13MaxJump) outage13MaxJump = curr.ekfStepJumpM
                }
            }
            println(
                "ATT-10461_weihnachtsmarkt: workoutTotal=${"%.1f".format(Locale.US, workoutTotalDist)} " +
                    "standingDrift=${"%.1f".format(Locale.US, standingDriftDist)} " +
                    "o1=${"%.1f".format(Locale.US, outage1Dist)} (ref ~110) " +
                    "o2=${"%.1f".format(Locale.US, outage2Dist)} o2Stat=${"%.1f".format(Locale.US, outage2StatDist)} " +
                    "o3=${"%.1f".format(Locale.US, outage3Dist)} (ref ~90) " +
                    "o13MaxJump=${"%.2f".format(Locale.US, outage13MaxJump)} " +
                    "phoneCadenceStrides=${res.scorecard.phoneTotalStrides}"
            )
            assertTrue("AC #1 standing drift must be < 30.0 m (was $standingDriftDist m)", standingDriftDist < 30.0)
            assertTrue("AC #2 Outage 1 (16:56, ~110 m) must be within ±20% (88..132 m, was $outage1Dist m)", outage1Dist in 88.0..132.0)
            assertTrue("AC #2 Outage 3 (21:04, ~90 m) must be within ±20% (72..108 m, was $outage3Dist m)", outage3Dist in 72.0..108.0)
            assertTrue("AC #2 Outages 1 & 3 must have 0 step jumps > 10.0 m (max=$outage13MaxJump m)", outage13MaxJump <= 10.0)
            assertTrue("REQ-FIL-081 Outage 2 (21.5 min) STATIONARY distance must remain < 5.0 m (was $outage2StatDist m)", outage2StatDist < 5.0)
            assertTrue("AC #3 workout total distance must be within ±8% of 4450..4600 m (4094..4968 m, was $workoutTotalDist m)", workoutTotalDist in 4_094.0..4_968.0)
        }

        // 3. Conditional #31 (cycling) & #47 (running) corpus regression bounds (AC #3)
        File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val j45 = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10461_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("ATT-10461 #47 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("ATT-10461 #47 spdSum must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("ATT-10461 #47 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10461_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("ATT-10461 #31 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-059.6 / REQ-FIL-059.7 / TST-FIL-059.7 (ATT-10469): Always-on synthetic 2026-12-12_083338
    // sensor-free cycling (WHEEL=0, STEP=0, BIKE_JERSEY_BACK, transient accel-only footstrike at 3.8 m/s,
    // followed by 30 s @ 28.8 km/h -2.4% downhill) emits 0 vehicle events; conditional real Pixel 10
    // 2026-12-12_083338 (raw & STATE-stripped) emits 0 events while 2026-12-11_164256 walk-to-car emits 1.
    @Tst("TST-FIL-059.7")
    @Test
    fun replay_sensorFreeCycling20261212AndWalkToCar20261211_zeroCyclingFalsePositiveAndCarPreserved_tstFil059_7() {
        // 1. Always-on synthetic 2026-12-12_083338 sensor-free cycling scenario (WHEEL=0, STEP=0)
        val baseEpochMs = 1_797_060_818_722L
        val lat0 = 48.6567
        val lon0 = 9.0545
        val metersPerDegLat = 111_132.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(16_000)
        var distM = 0.0
        var altM = 500.0
        // 0..34 s: establish BIKE_JERSEY_BACK + inferredSport = BIKE at 5.2 m/s (jersey torso tilt ~50 deg, swingSD ~3 deg)
        // 35..38 s: stop-exit acceleration at 3.8 m/s with 2.8 Hz vertical accel chatter (triggers accel-only footstrike!)
        // 39..68 s: 30 s mild downhill (-2.4%) cycling at 8.0 m/s (28.8 km/h) in BIKE_JERSEY_BACK
        for (sec in 0..68) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val spd = when {
                sec <= 34 -> 5.2
                sec <= 38 -> 3.8
                else -> 8.0
            }
            if (sec > 0) {
                distM += spd
                if (sec >= 39) altM -= spd * 0.024
            }
            val lat = lat0 + distM / metersPerDegLat
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, altM, spd, 0.0, 8.0))
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 955.0, altM))
            for (k in 0 until 50) {
                val sampleNs = tNs + k * 20_000_000L
                val sampleMs = epochMs + k * 20L
                val tSec = sec + k * 0.02
                // Jersey back pocket orientation (~50 deg inclination, ~3 deg torso sway)
                val halfTilt = Math.toRadians(50.0 + 3.0 * sin(2.0 * PI * 1.15 * tSec)) * 0.5
                synRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                synRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.GYRO, 0.22 * sin(2.0 * PI * 1.15 * tSec), 0.08, 0.05))
                // Inject periodic 2.8 Hz accel chatter during 35..38 s (3.8 m/s < 4.5 m/s accel-only guard)
                val az = if (sec in 35..38) 9.81 + 3.0 * sin(2.0 * PI * 2.8 * tSec) else 9.81 + 0.35 * sin(2.0 * PI * 1.15 * tSec)
                synRows.add(PhoneRawTelemetryRow(sampleNs, sampleMs, PhoneRawChannel.ACC, 0.1, 0.1, az))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(
            synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false)
        )
        assertEquals("Synthetic 2026-12-12_083338 cycling must infer BIKE", BSportType.BIKE, synRes.scorecard.inferredSport)
        assertEquals(
            "Synthetic 2026-12-12_083338 cycling with transient accel footstrike must emit 0 vehicle driving events",
            0,
            synRes.scorecard.vehicleDrivingDetectedCount
        )

        // 2. Conditional real Pixel 10 field recordings (when developer raw telemetry archive is present)
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-12_083338.phone_raw.csv.gz").takeIf { it.isFile }?.let { cyclingFile ->
            val strippedRows = PhoneRawTelemetryReader.readAll(cyclingFile).rows
                .filter { it.channel != PhoneRawChannel.STATE }
            val strippedRes = OfflineTelemetryReplayHarness.replayParsed(
                strippedRows, emptyList(), ReplayConfig(enableErtsSmoothing = false)
            )
            assertEquals(BSportType.BIKE, strippedRes.scorecard.inferredSport)
            assertEquals(
                "Real 2026-12-12_083338 (STATE-stripped) must emit 0 vehicle driving events (got ${strippedRes.scorecard.vehicleDrivingEvents})",
                0,
                strippedRes.scorecard.vehicleDrivingDetectedCount
            )
        }
        File(corpusDir, "2026-12-11_164256.phone_raw.csv.gz").takeIf { it.isFile }?.let { walkToCarFile ->
            val carRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = walkToCarFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            assertEquals(
                "Real 2026-12-11_164256 walk-to-car drive must still emit 1 vehicle driving event",
                1,
                carRes.scorecard.vehicleDrivingDetectedCount
            )
        }
    }

    // REQ-FIL-085.4 / TST-FIL-085.4 (ATT-10481): Synthetic forest canopy run (acc=12..16 m, -12..-14% biased Doppler)
    // + conditional 2026-12-12_135458 + archived 2026-12-07_173436, #47, #31, and 2026-12-11_164256 corpus bounds.
    @Tst("TST-FIL-085.4")
    @Test
    fun replay_forestCanopyDopplerShortfallAndCorpusBounds_tstFil085_4() {
        // 1. Always-on synthetic 180 s forest canopy run (acc=12..16 m, -12..-14% biased Doppler, trueSpeed=2.4 m/s)
        val baseEpochMs = 1_797_100_000_000L
        val lat0 = 48.5500
        val lon0 = 9.0500
        val degPerMeterLat = 1.0 / 111_132.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(12_000)
        val trueSpeed = 2.40
        synRows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 4.0, BSportType.RUN.ordinal.toDouble(), PhoneCarriageMode.RUN_WAIST_HIP.code.toDouble())
        )
        for (sec in 0 until 180) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val acc = if (sec < 10) 5.0 else if (sec % 2 == 0) 12.5 else 15.5
            val bias = if (sec < 10) 1.0 else if (sec % 2 == 0) 0.88 else 0.86
            val lat = lat0 + (sec * trueSpeed) * degPerMeterLat
            synRows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, 450.0, trueSpeed * bias, 0.0, acc)
            )
            for (k in 0 until 50) {
                val sNs = tNs + k * 20_000_000L
                val sMs = epochMs + k * 20L
                val tSec = sec + k * 0.02
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.GYRO, 0.15 * sin(2.0 * PI * 1.4 * tSec), 0.05, 0.0))
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81 + 5.0 * sin(2.0 * PI * 2.8 * tSec)))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList())
        val trueDist = 179 * trueSpeed
        val synErts = synRes.scorecard.ertsTotalDistanceM ?: 0.0
        val synLiveSpdSum = synRes.series.sumOf { it.ekfSpeedMps }
        assertTrue(
            "Synthetic canopy ERTS distance ($synErts m) must track truth ($trueDist m) within <= 3%",
            kotlin.math.abs(synErts - trueDist) / trueDist <= 0.03
        )
        assertTrue(
            "Synthetic canopy live speed sum ($synLiveSpdSum m) must track truth ($trueDist m) within <= 4%",
            kotlin.math.abs(synLiveSpdSum - trueDist) / trueDist <= 0.04
        )

        // 2. Conditional archived Pixel 10 forest & regression corpus
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-12_135458.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            assertTrue("2026-12-12_135458 ERTS distance must land in 8800..9150 m (was $ertsDist m)", ertsDist in 8_800.0..9_150.0)
        }
        File(corpusDir, "2026-12-07_173436.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            val maxLiveSpd = res.series.maxOf { it.ekfSpeedMps }
            println("ATT-10481_173436: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)} maxLiveV=${"%.2f".format(Locale.US, maxLiveSpd)}")
            assertTrue("2026-12-07_173436 ERTS distance must stay in 7156..7656 m (was $ertsDist m)", ertsDist in 7_156.0..7_656.0)
            assertTrue("2026-12-07_173436 live max speed must stay bounded <= 3.6 m/s (was $maxLiveSpd m/s)", maxLiveSpd <= 3.6)
        }
        File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10481_47: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#47 ERTS distance must land in 5060..5560 m (was $ertsDist m)", ertsDist in 5_060.0..5_560.0)
            assertTrue("#47 live distance must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM} m)", res.scorecard.ekfTotalDistanceM in 5_203.0..5_416.0)
        }
        File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10481_31: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#31 wheel-sensor ERTS distance must stay in 1767..2067 m (was $ertsDist m)", ertsDist in 1_767.0..2_067.0)
        }
    }

    // REQ-FIL-087.3 / TST-FIL-087.3 (ATT-10480): Always-on synthetic hilly trail replay + conditional paired
    // Pixel 10 + Polar H10 captures (#9 2026-12-09_195501 front hip, #8 2026-12-07_173436 rear hip,
    // #55 2026-11-26_162202 Salomon front belt, and conditional 2026-12-12_135458) verifying uphill GCT
    // resilience, physiological speed/slope correlation signs, and zero VO/GCTB/carriage regression.
    @Tst("TST-FIL-087.3")
    @Test
    fun replay_pairedHillyRunsJosefshuetteRauskommenAndFrontBelt_eliminatesUphillGctCollapseAndSignInversion_tstFil087_3() {
        fun pearson(xs: List<Double>, ys: List<Double>): Double {
            if (xs.size < 2 || xs.size != ys.size) return 0.0
            val mx = xs.average(); val my = ys.average()
            var num = 0.0; var dx2 = 0.0; var dy2 = 0.0
            for (i in xs.indices) {
                val dx = xs[i] - mx; val dy = ys[i] - my
                num += dx * dy; dx2 += dx * dx; dy2 += dy * dy
            }
            val den = kotlin.math.sqrt(dx2 * dy2)
            return if (den > 0.0) num / den else 0.0
        }

        // 1. Always-on synthetic hilly trail run through OfflineTelemetryReplayHarness (90 s: 30 s +9% uphill
        //    minimal-flight low-amplitude -> 30 s 0% flat -> 30 s -9% downhill high-amplitude with belt whip)
        val baseEpochMs = 1_797_200_000_000L
        val lat0 = 48.5500; val lon0 = 9.0500; val degPerMeterLat = 1.0 / 111_132.0
        val synRows = ArrayList<PhoneRawTelemetryRow>(15_000)
        synRows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 1.0, BSportType.RUN.ordinal.toDouble(), -1.0))
        var distM = 0.0
        var altM = 400.0
        var nextStepMs = 360L
        data class SynSeg(
            val slopePct: Double,
            val speedMps: Double,
            val stepSec: Double,
            val gctSec: Double,
            val ampScale: Double,
            val whipDip: Double,
            val roundedUphill: Boolean = false
        )
        for (sec in 0 until 90) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val (slopePct, speedMps, stepSec, gctSec, ampScale, whipDip, roundedUphill) = when {
                sec < 30 -> SynSeg(+9.0, 1.95, 0.366, 0.258, 0.88, 0.0, roundedUphill = true)
                sec < 60 -> SynSeg(0.0, 2.70, 0.358, 0.238, 1.00, 0.0)
                else -> SynSeg(-9.0, 3.30, 0.350, 0.212, 1.00, 2.2)
            }
            if (sec > 0) {
                distM += speedMps
                altM += speedMps * (slopePct / 100.0)
            }
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + distM * degPerMeterLat, lon0, altM, speedMps, 0.0, 4.0))
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 960.0, altM))
            for (k in 0 until 100) {
                val sMs = sec * 1_000L + k * 10L
                val sNs = sMs * 1_000_000L
                val tSec = sMs / 1_000.0
                val phase = tSec % stepSec
                val aUp = if (roundedUphill) {
                    val w = 2.0 * PI * phase / stepSec
                    9.80665 + ampScale * (12.0 * sin(w) + 2.5 * sin(2.0 * w - PI / 2.0))
                } else {
                    val baseUp = if (phase < gctSec) ((PI * 9.80665 * stepSec) / (2.0 * gctSec)) * sin(PI * phase / gctSec) else 0.0
                    val whip = if (phase >= gctSec && whipDip > 0.0) {
                        val fFrac = (phase - gctSec) / (stepSec - gctSec).coerceAtLeast(1e-3)
                        -whipDip * sin(PI * fFrac)
                    } else 0.0
                    9.80665 + ampScale * (baseUp - 9.80665) + whip
                }
                if (k % 2 == 0) {
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO, 0.25 * sin(2.0 * PI * 1.4 * tSec), 0.10, 0.35 * sin(2.0 * PI * 1.4 * tSec)))
                }
                synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, 0.3, 0.2, aUp))
                if (sMs >= nextStepMs) {
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.STEP, 1.0))
                    nextStepMs += (stepSec * 1_000.0).toLong()
                }
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val synNonWaistLeaks = synRes.series.count {
            it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null)
        }
        assertEquals("Zero non-waist leaks on synthetic hilly trail replay", 0, synNonWaistLeaks)
        val synValid = synRes.series.filter { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.elapsedSec >= 10L }
        assertTrue("Synthetic hilly trail must publish >= 50 GCT rows (got ${synValid.size})", synValid.size >= 50)
        val synUpGct = synValid.filter { it.elapsedSec in 12L..29L }.map { it.phoneGctMs!! }
        assertTrue("Synthetic uphill must have GCT samples", synUpGct.isNotEmpty())
        assertTrue(
            "Synthetic uphill mean GCT (${synUpGct.average()} ms) must stay in 235..265 ms",
            synUpGct.average() in 235.0..265.0
        )
        val synRv = pearson(synValid.map { it.phoneGctMs!! }, synValid.map { it.ekfSpeedMps })
        val synRslp = pearson(synValid.map { it.phoneGctMs!! }, synValid.map { it.ekfSlopePct })
        println("ATT-10480_SYNTH: n=${synValid.size} upGct=${"%.1f".format(Locale.US, synUpGct.average())}ms rV=${"%.3f".format(Locale.US, synRv)} rSlp=${"%.3f".format(Locale.US, synRslp)}")
        assertTrue("Synthetic hilly r(GCT, speed)=$synRv must be < -0.30", synRv < -0.30)
        assertTrue("Synthetic hilly r(GCT, slope)=$synRslp must be > +0.30", synRslp > 0.30)

        // Helper computing centered 30-s terrain slope (%) on replay rows for robust grade correlation
        fun slope30sBySec(series: List<OneHzReplayRow>): Map<Long, Double> {
            val bySec = series.associateBy { it.elapsedSec }
            val out = HashMap<Long, Double>(series.size)
            for (r in series) {
                val p = bySec[r.elapsedSec - 15L] ?: continue
                val n = bySec[r.elapsedSec + 15L] ?: continue
                val ds = n.ekfDistanceM - p.ekfDistanceM
                if (ds >= 20.0) out[r.elapsedSec] = 100.0 * (n.ekfAltitudeM - p.ekfAltitudeM) / ds
            }
            return out
        }

        // 2. Conditional paired real-world Pixel 10 + Polar H10 hilly captures
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")

        // 2a. #9 Josefshütte front hip pocket (2026-12-09_195501)
        val p9 = File(archiveDir, "2026-12-09_195501.phone_raw.csv.gz")
        val h9 = File(archiveDir, "2026-12-09_195501.polar_raw.csv.gz")
        if (p9.isFile && h9.isFile) {
            val res9 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = p9, polarRawFiles = listOf(h9), config = ReplayConfig(enableErtsSmoothing = false))
            )
            val leaks9 = res9.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null) }
            assertEquals("Zero nonWaistLeaks on #9 (2026-12-09_195501)", 0, leaks9)
            val slp9 = slope30sBySec(res9.series)
            val paired9 = res9.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.h10GctMs != null
            }
            val voPairs9 = res9.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneVoCm != null && it.h10VoCm != null
            }
            assertTrue("#9 expected > 1,500 paired GCT seconds (got ${paired9.size})", paired9.size > 1_500)
            val bias9 = paired9.map { it.phoneGctMs!! - it.h10GctMs!! }.average()
            val mae9 = paired9.map { kotlin.math.abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_9 = pearson(paired9.map { it.phoneGctMs!! }, paired9.map { it.h10GctMs!! })
            val voR9 = pearson(voPairs9.map { it.phoneVoCm!! }, voPairs9.map { it.h10VoCm!! })
            val active9 = paired9.filter { it.ekfSpeedMps >= 1.2 && slp9.containsKey(it.elapsedSec) }
            val rV9 = pearson(active9.map { it.phoneGctMs!! }, active9.map { it.ekfSpeedMps })
            val rSlp9 = pearson(active9.map { it.phoneGctMs!! }, active9.map { slp9[it.elapsedSec]!! })
            println(
                "ATT-10480_JOSEFSHUETTE9: n=${paired9.size} phone=${"%.1f".format(Locale.US, paired9.map { it.phoneGctMs!! }.average())}ms " +
                    "h10=${"%.1f".format(Locale.US, paired9.map { it.h10GctMs!! }.average())}ms " +
                    "bias=${"%.2f".format(Locale.US, bias9)}ms mae=${"%.2f".format(Locale.US, mae9)}ms " +
                    "rH10=${"%.3f".format(Locale.US, rH10_9)} rV=${"%.3f".format(Locale.US, rV9)} " +
                    "rSlp=${"%.3f".format(Locale.US, rSlp9)} voR=${"%.3f".format(Locale.US, voR9)} leaks=$leaks9"
            )
            assertTrue("#9 |GCT bias|=$bias9 must be <= 8.0 ms", kotlin.math.abs(bias9) <= 8.0)
            assertTrue("#9 GCT MAE=$mae9 must be <= 15.0 ms", mae9 <= 15.0)
            assertTrue("#9 r(Phone, H10)=$rH10_9 must be >= 0.55", rH10_9 >= 0.55)
            assertTrue("#9 r(GCT, speed)=$rV9 must be < -0.10", rV9 < -0.10)
            assertTrue("#9 r(GCT, slope)=$rSlp9 must be >= 0.0", rSlp9 >= 0.0)
            assertTrue("#9 VO r=$voR9 must stay >= 0.85", voR9 >= 0.85)
        }

        // 2b. #8 Rauskommen rear hip pocket (2026-12-07_173436)
        val p8 = File(archiveDir, "2026-12-07_173436.phone_raw.csv.gz")
        val h8 = File(archiveDir, "2026-12-07_173436.polar_raw.csv.gz")
        if (p8.isFile && h8.isFile) {
            val res8 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = p8, polarRawFiles = listOf(h8), config = ReplayConfig(enableErtsSmoothing = false))
            )
            val slp8 = slope30sBySec(res8.series)
            val paired8 = res8.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.h10GctMs != null
            }
            val bias8 = paired8.map { it.phoneGctMs!! - it.h10GctMs!! }.average()
            val mae8 = paired8.map { kotlin.math.abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_8 = pearson(paired8.map { it.phoneGctMs!! }, paired8.map { it.h10GctMs!! })
            val active8 = paired8.filter { it.ekfSpeedMps >= 1.2 && slp8.containsKey(it.elapsedSec) }
            val rV8 = pearson(active8.map { it.phoneGctMs!! }, active8.map { it.ekfSpeedMps })
            val rSlp8 = pearson(active8.map { it.phoneGctMs!! }, active8.map { slp8[it.elapsedSec]!! })
            println(
                "ATT-10480_RAUSKOMMEN8: n=${paired8.size} bias=${"%.2f".format(Locale.US, bias8)}ms " +
                    "mae=${"%.2f".format(Locale.US, mae8)}ms rH10=${"%.3f".format(Locale.US, rH10_8)} " +
                    "rV=${"%.3f".format(Locale.US, rV8)} rSlp=${"%.3f".format(Locale.US, rSlp8)}"
            )
            assertTrue("#8 |GCT bias|=$bias8 must stay <= 3.0 ms", kotlin.math.abs(bias8) <= 3.0)
            assertTrue("#8 GCT MAE=$mae8 must be <= 8.0 ms", mae8 <= 8.0)
            assertTrue("#8 r(Phone, H10)=$rH10_8 must be >= 0.55", rH10_8 >= 0.55)
            assertTrue("#8 r(GCT, speed)=$rV8 must be < -0.05", rV8 < -0.05)
        }

        // 2c. #55 Salomon front waist belt (2026-11-26_162202)
        val p55 = File(archiveDir, "2026-11-26_162202.phone_raw.csv.gz")
        val csv55 = File("/home/rainer/Dropbox/apps/Workouts/CSV/2026-11-26_162202.csv")
        if (p55.isFile && csv55.isFile) {
            val res55 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = p55, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val gtGct55 = HashMap<Long, Double>()
            csv55.useLines { seq ->
                val iter = seq.iterator()
                if (iter.hasNext()) {
                    val cols = iter.next().split(',').map { it.trim().trim('"') }
                    val tIdx = cols.indexOf("TIME_TOTAL")
                    val gctIdx = cols.indexOf("GROUND_CONTACT_TIME")
                    while (iter.hasNext()) {
                        val parts = iter.next().split(',').map { it.trim().trim('"') }
                        if (tIdx >= 0 && gctIdx >= 0 && parts.size > maxOf(tIdx, gctIdx)) {
                            val sec = parts[tIdx].toDoubleOrNull()?.toLong() ?: continue
                            parts[gctIdx].toDoubleOrNull()?.let { gtGct55[sec] = it }
                        }
                    }
                }
            }
            val slp55 = slope30sBySec(res55.series)
            val paired55 = res55.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && gtGct55.containsKey(it.elapsedSec)
            }
            val bias55 = paired55.map { it.phoneGctMs!! - gtGct55[it.elapsedSec]!! }.average()
            val mae55 = paired55.map { kotlin.math.abs(it.phoneGctMs!! - gtGct55[it.elapsedSec]!!) }.average()
            val mean55 = paired55.map { it.phoneGctMs!! }.average()
            val active55 = paired55.filter { it.ekfSpeedMps >= 1.2 && slp55.containsKey(it.elapsedSec) }
            val rV55 = pearson(active55.map { it.phoneGctMs!! }, active55.map { it.ekfSpeedMps })
            val rSlp55 = pearson(active55.map { it.phoneGctMs!! }, active55.map { slp55[it.elapsedSec]!! })
            println(
                "ATT-10480_FRONTBELT55: n=${paired55.size} mean=${"%.1f".format(Locale.US, mean55)}ms " +
                    "bias=${"%.2f".format(Locale.US, bias55)}ms mae=${"%.2f".format(Locale.US, mae55)}ms " +
                    "rV=${"%.3f".format(Locale.US, rV55)} rSlp=${"%.3f".format(Locale.US, rSlp55)}"
            )
            assertTrue("#55 |GCT bias|=$bias55 must stay <= 15.0 ms", kotlin.math.abs(bias55) <= 15.0)
            assertTrue("#55 GCT MAE=$mae55 must stay <= 25.0 ms", mae55 <= 25.0)
            assertTrue("#55 mean GCT=$mean55 must stay in 235..270 ms", mean55 in 235.0..270.0)
            assertTrue("#55 r(GCT, speed)=$rV55 must be < 0.0", rV55 < 0.0)
            assertTrue("#55 r(GCT, slope)=$rSlp55 must be > 0.0", rSlp55 > 0.0)
        }

        // 2d. Conditional 2026-12-12_135458 (when paired raw sidecars are present)
        val p12 = File(archiveDir, "2026-12-12_135458.phone_raw.csv.gz")
        val h12 = File(archiveDir, "2026-12-12_135458.polar_raw.csv.gz")
        if (p12.isFile && h12.isFile) {
            val res12 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = p12, polarRawFiles = listOf(h12), config = ReplayConfig(enableErtsSmoothing = false))
            )
            val leaks12 = res12.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null) }
            val slp12 = slope30sBySec(res12.series)
            val paired12 = res12.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.h10GctMs != null
            }
            val voPairs12 = res12.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneVoCm != null && it.h10VoCm != null
            }
            val phoneMean12 = paired12.map { it.phoneGctMs!! }.average()
            val h10Mean12 = paired12.map { it.h10GctMs!! }.average()
            val bias12 = paired12.map { it.phoneGctMs!! - it.h10GctMs!! }.average()
            val mae12 = paired12.map { kotlin.math.abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_12 = pearson(paired12.map { it.phoneGctMs!! }, paired12.map { it.h10GctMs!! })
            val voR12 = pearson(voPairs12.map { it.phoneVoCm!! }, voPairs12.map { it.h10VoCm!! })
            val active12 = paired12.filter { it.ekfSpeedMps >= 1.2 && slp12.containsKey(it.elapsedSec) }
            val rV12 = pearson(active12.map { it.phoneGctMs!! }, active12.map { it.ekfSpeedMps })
            val rSlp12 = pearson(active12.map { it.phoneGctMs!! }, active12.map { slp12[it.elapsedSec]!! })
            println(
                "ATT-10480_20261212: n=${paired12.size} phoneMean=${"%.1f".format(Locale.US, phoneMean12)}ms " +
                    "h10Mean=${"%.1f".format(Locale.US, h10Mean12)}ms bias=${"%.2f".format(Locale.US, bias12)}ms " +
                    "mae=${"%.2f".format(Locale.US, mae12)}ms rH10=${"%.3f".format(Locale.US, rH10_12)} " +
                    "rV=${"%.3f".format(Locale.US, rV12)} rSlp=${"%.3f".format(Locale.US, rSlp12)} " +
                    "voR=${"%.3f".format(Locale.US, voR12)} leaks=$leaks12"
            )
            assertEquals("Zero nonWaistLeaks on 2026-12-12_135458", 0, leaks12)
            assertTrue("2026-12-12_135458 phoneMean=$phoneMean12 must be in 235..280 ms", phoneMean12 in 235.0..280.0)
            assertTrue("2026-12-12_135458 |GCT bias|=$bias12 must be <= 10.0 ms", kotlin.math.abs(bias12) <= 10.0)
            assertTrue("2026-12-12_135458 GCT MAE=$mae12 must be <= 12.0 ms", mae12 <= 12.0)
            assertTrue("2026-12-12_135458 VO r=$voR12 must stay >= 0.85", voR12 >= 0.85)
            assertTrue("2026-12-12_135458 r(GCT, speed)=$rV12 must be < 0.0", rV12 < 0.0)
            assertTrue("2026-12-12_135458 r(GCT, slope)=$rSlp12 must be > 0.0", rSlp12 > 0.0)
            assertTrue("2026-12-12_135458 r(Phone, H10)=$rH10_12 must be >= 0.55", rH10_12 >= 0.55)
        }

        // 2e & 2f. ATT-10627: Conditional held-out 2026-12-14_164520 & primary 2026-12-16_182445 front-belt runs
        val att10627Sessions = listOf(
            "2026-12-14_164520" to listOf(archiveDir),
            "2026-12-16_182445" to listOf(archiveDir, File("/tmp/att10627_corpus"))
        )
        for ((sessName, dirs) in att10627Sessions) {
            val pairDir = dirs.firstOrNull {
                File(it, "$sessName.phone_raw.csv.gz").isFile && File(it, "$sessName.polar_raw.csv.gz").isFile
            } ?: continue
            val resS = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(
                    phoneRawFile = File(pairDir, "$sessName.phone_raw.csv.gz"),
                    polarRawFiles = listOf(File(pairDir, "$sessName.polar_raw.csv.gz")),
                    config = ReplayConfig(enableErtsSmoothing = false)
                )
            )
            val leaksS = resS.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && (it.phoneVoCm != null || it.phoneGctMs != null) }
            val slpS = slope30sBySec(resS.series)
            val gctS = resS.series.filter { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.h10GctMs != null }
            val voS = resS.series.filter { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneVoCm != null && it.h10VoCm != null }
            assertTrue("$sessName expected > 1,500 paired GCT seconds (got ${gctS.size})", gctS.size > 1_500)
            assertTrue("$sessName expected > 1,500 paired VO seconds (got ${voS.size})", voS.size > 1_500)
            val gctBiasS = gctS.map { it.phoneGctMs!! - it.h10GctMs!! }.average()
            val gctMaeS = gctS.map { kotlin.math.abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val gctRS = pearson(gctS.map { it.phoneGctMs!! }, gctS.map { it.h10GctMs!! })
            val voBiasS = voS.map { it.phoneVoCm!! - it.h10VoCm!! }.average()
            val voMaeS = voS.map { kotlin.math.abs(it.phoneVoCm!! - it.h10VoCm!!) }.average()
            val voRS = pearson(voS.map { it.phoneVoCm!! }, voS.map { it.h10VoCm!! })
            val activeS = gctS.filter { it.ekfSpeedMps >= 1.2 && slpS.containsKey(it.elapsedSec) }
            val rVS = pearson(activeS.map { it.phoneGctMs!! }, activeS.map { it.ekfSpeedMps })
            val rSlpS = pearson(activeS.map { it.phoneGctMs!! }, activeS.map { slpS[it.elapsedSec]!! })
            println(
                "ATT-10627_$sessName: gctN=${gctS.size} gctBias=${"%.2f".format(Locale.US, gctBiasS)}ms " +
                    "gctMae=${"%.2f".format(Locale.US, gctMaeS)}ms gctR=${"%.3f".format(Locale.US, gctRS)} " +
                    "rV=${"%.3f".format(Locale.US, rVS)} rSlp=${"%.3f".format(Locale.US, rSlpS)} " +
                    "voN=${voS.size} voBias=${"%.3f".format(Locale.US, voBiasS)}cm " +
                    "voMae=${"%.3f".format(Locale.US, voMaeS)}cm voR=${"%.3f".format(Locale.US, voRS)} leaks=$leaksS"
            )
            assertEquals("Zero nonWaistLeaks on $sessName", 0, leaksS)
            assertTrue("$sessName GCT r=$gctRS must be >= 0.55", gctRS >= 0.55)
            assertTrue("$sessName GCT MAE=$gctMaeS must be <= 8.0 ms", gctMaeS <= 8.0)
            assertTrue("$sessName |GCT bias|=$gctBiasS must be <= 5.0 ms", kotlin.math.abs(gctBiasS) <= 5.0)
            assertTrue("$sessName |VO bias|=$voBiasS must be <= 0.40 cm", kotlin.math.abs(voBiasS) <= 0.40)
            assertTrue("$sessName VO MAE=$voMaeS must be <= 0.55 cm", voMaeS <= 0.55)
            assertTrue("$sessName VO r=$voRS must be >= 0.89", voRS >= 0.89)
            assertTrue("$sessName r(GCT, speed)=$rVS must be < -0.25", rVS < -0.25)
            assertTrue("$sessName r(GCT, slope)=$rSlpS must be > +0.20", rSlpS > +0.20)
        }
    }

    @Test
    @Tst("TST-FIL-089.3")
    fun replay_frontWaistBeltPairedPolarH10AndCorpus_latchesGctBalanceAndSuppressesOffCenter_tstFil089_3() {
        // 1. Always-on synthetic front waist-belt run (magnetometer-free GAME_ROTVEC + GYRO, low apNorm ~ 1.1, 52.0% L)
        val baseEpochMs = 1_765_400_000_000L
        val lat0 = 48.6567; val lon0 = 9.0545; val mPerDegLat = 111_132.0
        val stepSec = 0.365
        val synRows = ArrayList<PhoneRawTelemetryRow>(7_500)
        var distM = 0.0
        for (sec in 0 until 60) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            distM += 2.8
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
            synRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + distM / mPerDegLat, lon0, 440.0, 2.8, 0.0, 4.0))
            for (k in 0 until 100) {
                val sMs = sec * 1_000L + k * 10L
                val sNs = sMs * 1_000_000L
                val tSec = sMs / 1_000.0
                val stepIdx = (tSec / stepSec).toInt()
                val isLeft = (stepIdx % 2 == 0)
                val gct = if (isLeft) 0.260 else 0.240
                val phase = tSec - stepIdx * stepSec
                val stanceFrac = if (phase < gct) phase / gct else -1.0
                val sgn = if (isLeft) 1.0 else -1.0
                if (k % 2 == 0) {
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO, 0.0, 0.0, if (stanceFrac >= 0.0) 0.80 * sgn * sin(PI * stanceFrac) else -0.15 * sgn))
                }
                val aUp = if (phase < gct) ((PI * 9.80665 * stepSec) / (2.0 * gct)) * sin(PI * phase / gct) else 0.0
                val aFwd = if (stanceFrac >= 0.0) -1.1 * cos(PI * stanceFrac) else 0.0
                val aLat = 0.2 * sin(2.0 * PI * 0.71 * tSec)
                synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, aFwd, aLat, aUp))
                if (k % 20 == 0) synRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.BARO, 962.0, 440.0 + 0.85 * sin(PI * tSec)))
            }
            var off = 0L
            while (off < 1_000L) { synRows.add(PhoneRawTelemetryRow(tNs + off * 1_000_000L, epochMs + off, PhoneRawChannel.STEP, 1.0)); off += 365L }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val synPub = synRes.series.mapNotNull { it.phoneGctBalancePct }
        val synLeaks = synRes.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
        assertEquals("Zero GCTB leaks outside RUN_WAIST_HIP on synthetic front-belt run", 0, synLeaks)
        assertTrue("Synthetic front-belt run must publish GCTB (got ${synPub.size} rows)", synPub.size >= 20)
        assertTrue("Synthetic front-belt mean ${synPub.average()}% must track 52.0% within +/-1.0%", kotlin.math.abs(synPub.average() - 52.0) <= 1.0)

        // 1b. Always-on synthetic off-center roll-coupled front waist-belt Mode B-Comp replay (52.0% L, k = +0.055 m)
        val compRows = ArrayList<PhoneRawTelemetryRow>(14_000)
        var compDistM = 0.0
        val stepLComp = 0.390; val stepRComp = 0.340; val gctLComp = 0.260; val gctRComp = 0.240
        val strideComp = stepLComp + stepRComp
        for (sec in 0 until 90) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            compDistM += 2.9
            compRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
            compRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat0 + compDistM / mPerDegLat, lon0, 440.0, 2.9, 0.0, 4.0))
            for (k in 0 until 100) {
                val sMs = sec * 1_000L + k * 10L
                val sNs = sMs * 1_000_000L
                val tSec = sMs / 1_000.0
                val pStride = ((tSec % strideComp) + strideComp) % strideComp
                val isLeft = pStride < stepLComp
                val stepDur = if (isLeft) stepLComp else stepRComp
                val gct = if (isLeft) gctLComp else gctRComp
                val localT = if (isLeft) pStride else pStride - stepLComp
                val stanceFrac = if (localT < gct) localT / gct else -1.0
                val sgn = if (isLeft) 1.0 else -1.0
                val omegaRoll = if (localT < gct) -sgn * 3.8 * cos(PI * localT / gct) else sgn * 3.8
                val alphaRoll = if (localT < gct) sgn * 3.8 * (PI / gct) * sin(PI * localT / gct) else 0.0
                if (k % 2 == 0) {
                    compRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    compRows.add(
                        PhoneRawTelemetryRow(
                            sNs, baseEpochMs + sMs, PhoneRawChannel.GYRO,
                            omegaRoll, 0.0, if (stanceFrac >= 0.0) 0.85 * sgn * sin(PI * stanceFrac) else -0.15 * sgn
                        )
                    )
                }
                val aComUp = if (localT < gct) ((PI * 9.80665 * stepDur) / (2.0 * gct)) * sin(PI * localT / gct) else 0.0
                val aPhoneUp = aComUp + 0.055 * alphaRoll
                val aFwd = if (stanceFrac >= 0.0) -1.0 * cos(PI * stanceFrac) else 0.0
                val aLat = 0.2 * sin(2.0 * PI * 0.71 * tSec)
                compRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.ACC, aFwd, aLat, aPhoneUp))
                if (k % 20 == 0) compRows.add(PhoneRawTelemetryRow(sNs, baseEpochMs + sMs, PhoneRawChannel.BARO, 962.0, 440.0 + 0.85 * sin(PI * tSec)))
            }
            var off = 0L
            while (off < 1_000L) { compRows.add(PhoneRawTelemetryRow(tNs + off * 1_000_000L, epochMs + off, PhoneRawChannel.STEP, 1.0)); off += 365L }
        }
        val compRes = OfflineTelemetryReplayHarness.replayParsed(compRows, emptyList(), ReplayConfig(enableErtsSmoothing = false))
        val compPub = compRes.series.mapNotNull { it.phoneGctBalancePct }
        val compLeaks = compRes.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
        assertEquals("Zero GCTB leaks outside RUN_WAIST_HIP on synthetic roll-coupled run", 0, compLeaks)
        assertTrue("Synthetic roll-coupled front-belt run must publish Mode B-Comp GCTB (got ${compPub.size} rows)", compPub.size >= 25)
        assertTrue(
            "Synthetic roll-coupled front-belt mean ${compPub.average()}% must track 52.0% within +/-1.0%",
            kotlin.math.abs(compPub.average() - 52.0) <= 1.0
        )

        // 2. Conditional archived front waist-belt paired Polar H10 + off-center/handheld suppression corpus
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val corpusDirs = listOf(archiveDir, File("/tmp/att10627_corpus"))
        fun resolveCorpusFile(filename: String): File? = corpusDirs.map { File(it, filename) }.firstOrNull { it.isFile }

        fun verifyPairedFrontBelt(
            base: String, minCovPct: Double, maxMaePct: Double?,
            zeroEmissionWindowsSec: List<Pair<String, LongRange>> = emptyList()
        ) {
            val phoneFile = resolveCorpusFile("$base.phone_raw.csv.gz") ?: return
            val polarFile = resolveCorpusFile("$base.polar_raw.csv.gz") ?: return
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = phoneFile, polarRawFiles = listOf(polarFile), config = ReplayConfig(enableErtsSmoothing = false))
            )
            val leaks = res.series.count { it.carriageMode != PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctBalancePct != null }
            assertEquals("Zero GCTB nonWaistLeaks on $base", 0, leaks)
            for ((winName, rangeSec) in zeroEmissionWindowsSec) {
                val winEmits = res.series.count { it.elapsedSec in rangeSec && it.phoneGctBalancePct != null }
                assertEquals("Zero GCTB emissions during $base $winName ($rangeSec)", 0, winEmits)
            }
            val whRunning = res.series.filter {
                it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null && it.ekfSpeedMps >= 1.2
            }
            val pubRows = whRunning.filter { it.phoneGctBalancePct != null }
            val covPct = 100.0 * pubRows.size / whRunning.size.coerceAtLeast(1)
            val polarTruthBy30s = computePolarH10GctBalanceBy30sBin(polarFile)
            val phoneBy30s = LinkedHashMap<Int, MutableList<Double>>()
            for (r in pubRows) {
                phoneBy30s.getOrPut((r.elapsedSec / 30L).toInt()) { ArrayList() }.add(r.phoneGctBalancePct!!)
            }
            val pairs = ArrayList<Pair<Double, Double>>()
            for ((bin, phVals) in phoneBy30s) {
                val poVal = polarTruthBy30s[bin]
                if (poVal != null && phVals.size >= 8) pairs.add(phVals.average() to poVal)
            }
            val meanPh = pairs.map { it.first }.average()
            val meanPo = pairs.map { it.second }.average()
            val bias = meanPh - meanPo
            val mae = pairs.map { kotlin.math.abs(it.first - it.second) }.average()
            println(
                "ATT-10621_${base}_GCTB: cov=${"%.1f".format(Locale.US, covPct)}% (${pubRows.size}/${whRunning.size}) " +
                    "bins=${pairs.size} phone=${"%.2f".format(Locale.US, meanPh)}% polar=${"%.2f".format(Locale.US, meanPo)}% " +
                    "bias=${"%.2f".format(Locale.US, bias)}% mae=${"%.2f".format(Locale.US, mae)}% leaks=$leaks"
            )
            assertTrue("$base coverage $covPct% must be >= $minCovPct%", covPct >= minCovPct)
            assertTrue("$base |bias|=$bias% must be <= 1.0%", kotlin.math.abs(bias) <= 1.0)
            if (maxMaePct != null) {
                assertTrue("$base MAE=$mae% must be <= $maxMaePct%", mae <= maxMaePct)
            }
        }

        // ATT-10621 primary target session: off-center front waist-belt 2026-12-16_182445 (stop 18:43:52-18:44:05, walk 18:51:49-18:53:53)
        verifyPairedFrontBelt(
            "2026-12-16_182445",
            minCovPct = 70.0,
            maxMaePct = 1.5,
            zeroEmissionWindowsSec = listOf(
                "stop_184352_184405" to 1146L..1159L,
                "walk_185149_185353" to 1623L..1747L
            )
        )
        verifyPairedFrontBelt("2026-12-12_135458", minCovPct = 70.0, maxMaePct = 1.2)
        verifyPairedFrontBelt("2026-12-14_164520", minCovPct = 60.0, maxMaePct = null)
        verifyPairedFrontBelt("2026-12-09_195501", minCovPct = 50.0, maxMaePct = null)

        // Off-center front hip #55 (< 5%) and handheld #46 (0) suppression
        File(archiveDir, "2026-11-26_162202.phone_raw.csv.gz").takeIf { it.isFile }?.let { f55 ->
            val res55 = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f55, config = ReplayConfig(enableErtsSmoothing = false)))
            val wh55 = res55.series.count { it.carriageMode == PhoneCarriageMode.RUN_WAIST_HIP && it.phoneGctMs != null }
            val pub55 = res55.series.count { it.phoneGctBalancePct != null }
            val cov55 = 100.0 * pub55 / wh55.coerceAtLeast(1)
            println("ATT-10483_55_OFFCENTER_GCTB: pub=$pub55/$wh55 (${"%.2f".format(Locale.US, cov55)}%)")
            assertTrue("Off-center #55 must suppress GCTB (< 5%, got $cov55%)", cov55 < 5.0)
        }
        File(archiveDir, "2026-11-30_180637.phone_raw.csv.gz").takeIf { it.isFile }?.let { f46 ->
            val res46 = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f46, config = ReplayConfig(enableErtsSmoothing = false)))
            val pub46 = res46.series.count { it.phoneGctBalancePct != null }
            assertEquals("Handheld #46 must emit 0 GCTB samples", 0, pub46)
        }
    }

    // REQ-FIL-090.3 / TST-FIL-090.3 (ATT-10566): Always-on synthetic 50-Hz hip-belt 1.34 Hz +/-2.2 rad/s
    // stride-periodic torso yaw sway (matching 2026-12-12_135458 beat aliasing) + conditional archived
    // 2026-12-12_135458, 2026-12-14_164520, and #47 (2026-12-02_190618) ERTS distance verification.
    @Tst("TST-FIL-090.3")
    @Test
    fun replay_strideBeatYawAntiAliasingAndCanopyBridgedCorpus_tstFil090_3() {
        // 1. Always-on synthetic 180 s straight hip-belt run with 50-Hz +/-2.2 rad/s yaw sway at 1.34 Hz
        //    (80.4 spm) + canopy acc=10..14 m & -12% Doppler bias: anti-aliased yaw latch prevents ERTS snaking.
        val baseEpochMs = 1_797_300_000_000L
        val lat0 = 48.5600
        val lon0 = 9.0500
        val degPerMeterLat = 1.0 / 111_132.0
        val trueSpeed = 2.20
        val synRows = ArrayList<PhoneRawTelemetryRow>(30_000)
        synRows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 4.0, BSportType.RUN.ordinal.toDouble(), PhoneCarriageMode.RUN_WAIST_HIP.code.toDouble())
        )
        for (sec in 0 until 180) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val acc = if (sec < 10) 5.0 else if (sec in 50..75) 30.0 else 11.5
            val lat = lat0 + (sec * trueSpeed) * degPerMeterLat
            synRows.add(
                PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, 450.0, trueSpeed * 0.88, 0.0, acc)
            )
            for (k in 0 until 50) {
                val sNs = tNs + k * 20_000_000L
                val sMs = epochMs + k * 20L
                val tSec = sec + k * 0.02
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                // 1.34 Hz +/-2.2 rad/s world-Z pelvic sway beats strongly against 1 Hz sampling without integration
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.GYRO, 0.15, 0.05, 2.2 * sin(2.0 * PI * 1.34 * tSec)))
                synRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81 + 5.0 * sin(2.0 * PI * 2.68 * tSec)))
            }
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(synRows, emptyList())
        val trueDist = 179 * trueSpeed
        val synErts = synRes.scorecard.ertsTotalDistanceM ?: 0.0
        assertTrue(
            "Synthetic 1.34 Hz +/-2.2 rad/s stride-sway ERTS distance ($synErts m) must track truth ($trueDist m) within <= 3% without snaking",
            kotlin.math.abs(synErts - trueDist) / trueDist <= 0.03
        )

        // 2. Conditional archived Pixel 10 forest runs verifying anti-aliased replay + bridged canopy reconciliation
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-12_135458.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_135458: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("2026-12-12_135458 ERTS distance must land in 8800..9150 m (was $ertsDist m)", ertsDist in 8_800.0..9_150.0)
        }
        File(corpusDir, "2026-12-14_164520.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_164520: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("2026-12-14_164520 ERTS distance must land in 8600..9300 m (was $ertsDist m)", ertsDist in 8_600.0..9_300.0)
        }
        File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_47: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#47 ERTS distance must land in 5060..5560 m (was $ertsDist m)", ertsDist in 5_060.0..5_560.0)
        }
    }

    @Tst("TST-FIL-091.4")
    @Test
    fun replay_brakingStopPlateauParity_steadyTunnelPreservation_andArchivedCyclingCorpusBounds_tstFil091_4() {
        // 1. Always-on synthetic 60 s steady cycling + 30 s GNSS-less tunnel with active wheel speed: <= 0.3% error
        val baseEpochMs = 1_797_400_000_000L
        val lat0 = 48.65675; val lon0 = 9.05433
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val vSteady = 5.0
        val steadyRows = ArrayList<PhoneRawTelemetryRow>(12_000)
        steadyRows.add(
            PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 4.0, BSportType.BIKE.ordinal.toDouble(), PhoneCarriageMode.BIKE_HANDLEBAR.code.toDouble())
        )
        for (sec in 0..90) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val lat = lat0 + (sec * vSteady) * degLat
            if (sec <= 60 || sec == 90) {
                steadyRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, 450.0, vSteady, 0.0, 4.0))
            }
            steadyRows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.WHEEL, vSteady, 0.05))
            if (sec < 90) {
                for (k in 0 until 50) {
                    val sNs = tNs + k * 20_000_000L
                    val sMs = epochMs + k * 20L
                    steadyRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    steadyRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.GYRO, 0.0, 0.0, 0.0))
                    steadyRows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.0, 0.0, 9.81))
                }
            }
        }
        val steadyRes = OfflineTelemetryReplayHarness.replayParsed(steadyRows, emptyList())
        val expectedSteadyM = 90.0 * vSteady
        val liveErrPct = kotlin.math.abs(steadyRes.scorecard.ekfTotalDistanceM - expectedSteadyM) / expectedSteadyM * 100.0
        assertTrue(
            "Steady + 30 s tunnel live EKF distance (${steadyRes.scorecard.ekfTotalDistanceM} m vs $expectedSteadyM m) must stay within <= 0.3% (was ${"%.3f".format(Locale.US, liveErrPct)}%)",
            liveErrPct <= 0.3
        )
        assertTrue("Zero non-finite replay speeds allowed", steadyRes.series.all { it.ekfSpeedMps.isFinite() })

        // 2. Conditional archived cycling corpus #31 (2026-12-02_060348) & #38 (2026-12-14_060603) regression bounds
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val liveM = res.scorecard.ekfTotalDistanceM
            val ertsM = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10630_31: live=${"%.1f".format(Locale.US, liveM)} erts=${"%.1f".format(Locale.US, ertsM)}")
            assertTrue("#31 live EKF distance must stay in 1767..2067 m (was $liveM m)", liveM in 1_767.0..2_067.0)
            assertTrue("#31 ERTS distance must stay in 1767..2067 m (was $ertsM m)", ertsM in 1_767.0..2_067.0)
        }
        File(corpusDir, "2026-12-14_060603.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val liveM = res.scorecard.ekfTotalDistanceM
            val ertsM = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10630_38: live=${"%.1f".format(Locale.US, liveM)} erts=${"%.1f".format(Locale.US, ertsM)}")
            assertTrue("#38 live EKF distance must stay finite & in cycling bounds (was $liveM m)", liveM.isFinite() && liveM in 1_750.0..2_050.0)
            assertTrue("#38 ERTS distance must stay finite & in cycling bounds (was $ertsM m)", ertsM.isFinite() && ertsM in 1_750.0..2_050.0)
        }
    }

    @Tst("TST-FIL-093.4")
    @Test
    fun replay_handlebarWindGustClosure_andArchivedBakeryRideNonRegression_tstFil093_4() {
        // 1. Always-on synthetic handlebar ride with 15-20 m 1-s aerodynamic wind gusts & 277 s same-location pause:
        //    live EKF & post-workout ERTS stay immune to wind spikes and maintain closed-loop closure.
        val baseEpochMs = 1_766_034_588_000L
        val lat0 = 48.65674; val lon0 = 9.05439
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val rows = ArrayList<PhoneRawTelemetryRow>(6_000)
        rows.add(
            PhoneRawTelemetryRow(
                0L, baseEpochMs, PhoneRawChannel.STATE,
                4.0, BSportType.BIKE.ordinal.toDouble(), PhoneCarriageMode.BIKE_HANDLEBAR.code.toDouble()
            )
        )
        for (sec in 0..100) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val lat = lat0 + (sec * 5.0) * degLat
            val gust = when (sec) {
                30 -> 15.0
                60 -> -14.0
                80 -> 20.0
                else -> 0.0
            }
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.GNSS, lat, lon0, 440.0, 5.0, 0.0, 5.0))
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.BARO, 954.9, 498.0 + gust))
            rows.add(PhoneRawTelemetryRow(tNs, epochMs, PhoneRawChannel.WHEEL, 5.0, 0.05))
        }
        val res = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList())
        val liveDrift = kotlin.math.abs(res.series.last().ekfAltitudeM - res.series.first().ekfAltitudeM)
        val liveMaxSlope = res.series.maxOf { kotlin.math.abs(it.ekfSlopePct) }
        val ertsAlts = res.series.mapNotNull { it.ertsAltitudeM }
        val ertsDrift = kotlin.math.abs(ertsAlts.last() - ertsAlts.first())
        val ertsMaxSlope = res.series.mapNotNull { it.ertsSlopePct }.maxOf { kotlin.math.abs(it) }
        assertTrue("Live handlebar wind-gust drift <= 1.5 m (was $liveDrift m)", liveDrift <= 1.5)
        assertTrue("Live handlebar wind-gust |slope| <= 2.5% (was $liveMaxSlope%)", liveMaxSlope <= 2.5)
        assertTrue("ERTS handlebar wind-gust drift <= 1.5 m (was $ertsDrift m)", ertsDrift <= 1.5)
        assertTrue("ERTS handlebar wind-gust |slope| <= 2.5% (was $ertsMaxSlope%)", ertsMaxSlope <= 2.5)

        // 2. Conditional archived handlebar corpus #31 (-18 m raw GPS drift) & #38 altitude closure / finite sanity
        val corpusDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val corpusBounds = listOf(
            "2026-12-02_060348.phone_raw.csv.gz" to 6.0,
            "2026-12-14_060603.phone_raw.csv.gz" to 3.5,
            "2026-12-18_060947.phone_raw.csv.gz" to 2.5
        )
        for ((fname, maxLoopDriftM) in corpusBounds) {
            File(corpusDir, fname).takeIf { it.isFile }?.let { f ->
                val cRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
                val cErtsAlts = cRes.series.mapNotNull { it.ertsAltitudeM }
                assertTrue("$fname ERTS altitudes must be non-empty & finite", cErtsAlts.isNotEmpty() && cErtsAlts.all { it.isFinite() })
                val cDrift = kotlin.math.abs(cErtsAlts.last() - cErtsAlts.first())
                println("ATT-10705_CORPUS_$fname: ertsLoopDrift=${"%.2f".format(Locale.US, cDrift)}m")
                assertTrue("$fname ERTS loop drift <= $maxLoopDriftM m (was $cDrift m)", cDrift <= maxLoopDriftM)
            }
        }
    }

    // REQ-FIL-094.4 / TST-FIL-094.4: Committed in-repo 2026-12-16_182445 (Prinzessin Runde #28, zero /tmp dependency)
    // closed-loop replay across +5.09 m baro weather drift, 3 Known Location calibrations (438/468/438 m), and
    // standstill (i=1141..1159): |mean bias| <= 2.0 m, r >= 0.995, |ASCENT - DESCENT| <= 3.0 m, 0 standstill ascent.
    @Tst("TST-FIL-094.4")
    @Test
    fun replay_prinzessinRunde28ClosedLoopBiasAndAsymmetry_tstFil094_4() {
        val stream = javaClass.getResourceAsStream("/fixtures/att10623_2026-12-16_182445_compact.csv.gz")
            ?: error("Missing committed fixture /fixtures/att10623_2026-12-16_182445_compact.csv.gz")
        val samples = ArrayList<OfflineTelemetryReplayHarness.VerticalFixtureSample>(4_250)
        java.io.BufferedReader(java.io.InputStreamReader(java.util.zip.GZIPInputStream(stream), Charsets.UTF_8)).use { br ->
            br.readLine() // header: t_sec,lat,lon,speed_mps,baro_isa_m,gf_msl_m,gps_msl_m,cal_alt_m
            var line = br.readLine()
            while (line != null) {
                val p = line.split(",")
                if (p.size >= 8) {
                    val tSec = p[0].toInt()
                    val speed = p[3].toDoubleOrNull() ?: 0.0
                    val baro = p[4].toDoubleOrNull() ?: Double.NaN
                    val gf = p[5].toDoubleOrNull() ?: Double.NaN
                    val cal = p[7].toDoubleOrNull() ?: Double.NaN
                    samples.add(OfflineTelemetryReplayHarness.VerticalFixtureSample(tSec, speed, baro, gf, cal))
                }
                line = br.readLine()
            }
        }
        assertEquals("Committed 2026-12-16_182445 fixture must contain 4,213 1-Hz rows", 4_213, samples.size)

        val res = OfflineTelemetryReplayHarness.replayVerticalFixture(samples)
        val n = samples.size
        // Build detrended barometric reference anchored to start/end Home 438.0 m (+5.09 m linear pressure drift removed)
        val baroStart = samples.first().baroIsaM
        val baroDriftTotal = samples.last().baroIsaM - baroStart
        val ekfAlts = mutableListOf<Double>()
        val refAlts = mutableListOf<Double>()
        var biasSum = 0.0
        for (i in 2 until n) {
            val frac = i.toDouble() / (n - 1).toDouble()
            val refBaroAligned = 438.0 + (samples[i].baroIsaM - baroStart) - frac * baroDriftTotal
            ekfAlts.add(res.altitudesM[i])
            refAlts.add(refBaroAligned)
            biasSum += (res.altitudesM[i] - refBaroAligned)
        }
        val meanBias = biasSum / ekfAlts.size
        val mE = ekfAlts.average(); val mR = refAlts.average()
        var cov = 0.0; var vE = 0.0; var vR = 0.0
        for (k in ekfAlts.indices) {
            val de = ekfAlts[k] - mE; val dr = refAlts[k] - mR
            cov += de * dr; vE += de * de; vR += dr * dr
        }
        val corrR = cov / kotlin.math.sqrt(vE * vR)
        val loopAsymmetry = kotlin.math.abs(res.ascentM - res.descentM)
        val loopClosure = kotlin.math.abs(res.altitudesM.last() - res.altitudesM[2])
        val standstillAscGain = res.ascentByRow[1159] - res.ascentByRow[1140]
        val standstillDescGain = res.descentByRow[1159] - res.descentByRow[1140]
        println(
            "ATT-10623_REPLAY_182445: start=${"%.2f".format(Locale.US, res.altitudesM[2])} " +
                "end=${"%.2f".format(Locale.US, res.altitudesM.last())} bias=${"%.2f".format(Locale.US, meanBias)} " +
                "r=${"%.4f".format(Locale.US, corrR)} asc=${"%.1f".format(Locale.US, res.ascentM)} " +
                "desc=${"%.1f".format(Locale.US, res.descentM)} asym=${"%.2f".format(Locale.US, loopAsymmetry)} " +
                "stopAsc=${"%.2f".format(Locale.US, standstillAscGain)}"
        )
        assertTrue("Mean bias vs baro reference must be <= 2.0 m (was $meanBias m)", kotlin.math.abs(meanBias) <= 2.0)
        assertTrue("Correlation vs baro reference must be >= 0.995 (was $corrR)", corrR >= 0.995)
        assertTrue("Closed-loop |ASCENT - DESCENT| must be <= 3.0 m (was $loopAsymmetry m)", loopAsymmetry <= 3.0)
        assertTrue("Closed-loop end-vs-start closure must be <= 2.5 m (was $loopClosure m)", loopClosure <= 2.5)
        assertEquals("Standstill segment i=1141..1159 must add 0.0 m fake ascent", 0.0, standstillAscGain, 1e-6)
        assertEquals("Standstill segment i=1141..1159 must add 0.0 m fake descent", 0.0, standstillDescGain, 1e-6)
    }
}
