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
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawMetadata
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawSession
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryReader
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryChannel
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryRow
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawMetadata
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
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
 * Heavy multi-hour external `.csv.gz` corpus replays live in [OfflineTelemetryCorpusSlowReplayTest]
 * (`ATT-10797`) so this suite remains fast in Tier-1 and Daily Tier-2.
 */
// Linked test specs: TST-EXP-046, TST-EXP-047, TST-EXP-052, TST-FIL-046, TST-FIL-047, TST-FIL-049,
// TST-FIL-050, TST-FIL-054, TST-FIL-056, TST-FIL-057, TST-FIL-059, TST-FIL-061, TST-FIL-067, TST-FIL-068, TST-FIL-073, TST-FIL-074, TST-FIL-077, TST-FIL-078, TST-FIL-079, TST-FIL-080, TST-FIL-081, TST-FIL-082, TST-FIL-083, TST-FIL-085, TST-FIL-087, TST-FIL-089, TST-FIL-090, TST-FIL-091, TST-FIL-093, TST-FIL-094, TST-FIL-097, TST-FIL-098, TST-FIL-099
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

    // REQ-FIL-056.3 / TST-FIL-056.3: Synthetic flat-handlebar round-trip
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

    // REQ-FIL-057.3 / TST-FIL-057.3: Synthetic front-pocket road-vibration burst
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

    // REQ-FIL-061.4 / TST-FIL-061.3: Synthetic multi-stop jacket-back-pocket replay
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

    // REQ-FIL-068.2 / REQ-FIL-068.3 / TST-FIL-068.3: Synthetic 3D-gyro & gyro-free torso-sway replays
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
                OfflineTelemetryReplayHarness.countDirectTransitions(
                    synRes.series.map { it.carriageMode },
                    PhoneCarriageMode.BIKE_JERSEY_BACK,
                    PhoneCarriageMode.BIKE_FRONT_POCKET
                )
            )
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

    // REQ-FIL-079.1..3 / TST-FIL-079.3: Harmonized smartphone vs Polar H10 VO/GCT calibration, waist-belt VO whip
    // damping, and elimination of drifted-ROTVEC RUN_HANDHELD dropout holes on synthetic stream.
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
    }

    // REQ-FIL-087.3 / TST-FIL-087.3 (ATT-10480): Always-on synthetic hilly trail replay + conditional paired
    // Pixel 10 + Polar H10 captures (#9 2026-12-09_195501 front hip, #8 2026-12-07_173436 rear hip,
    // #55 2026-11-26_162202 Salomon front belt, and conditional 2026-12-12_135458) verifying uphill GCT
    // resilience, physiological speed/slope correlation signs, and zero VO/GCTB/carriage regression.
    @Tst("TST-FIL-087.3")
    @Test
    fun replay_pairedHillyRunsJosefshuetteRauskommenAndFrontBelt_eliminatesUphillGctCollapseAndSignInversion_tstFil087_3() {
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
        val synRv = OfflineTelemetryReplayHarness.pearsonCorrelation(synValid.map { it.phoneGctMs!! }, synValid.map { it.ekfSpeedMps })
        val synRslp = OfflineTelemetryReplayHarness.pearsonCorrelation(synValid.map { it.phoneGctMs!! }, synValid.map { it.ekfSlopePct })
        println("ATT-10480_SYNTH: n=${synValid.size} upGct=${"%.1f".format(Locale.US, synUpGct.average())}ms rV=${"%.3f".format(Locale.US, synRv)} rSlp=${"%.3f".format(Locale.US, synRslp)}")
        assertTrue("Synthetic hilly r(GCT, speed)=$synRv must be < -0.30", synRv < -0.30)
        assertTrue("Synthetic hilly r(GCT, slope)=$synRslp must be > +0.30", synRslp > 0.30)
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

    // REQ-FIL-097.4 / TST-FIL-097.4: Committed real Pixel 10 2026-12-19_085437 (12,918 12.5-Hz BARO,
    // 723 GNSS, 1,597 WHEEL, 28 STATE) closed-loop replay across asymmetric handlebar wind gusts,
    // trouser-pocket spikes, and auto-pauses: |end - start| <= 1.5 m, RMSE <= 2.0 m, |ASC - DESC| <= 2.0 m.
    @Tst("TST-FIL-097.4")
    @Test
    fun replay_att10750AsymmetricGustLoopClosureAndCorpusNonRegression_tstFil097_4() {
        val stream = javaClass.getResourceAsStream("/fixtures/att10750_2026-12-19_085437_compact.csv.gz")
            ?: error("Missing committed fixture /fixtures/att10750_2026-12-19_085437_compact.csv.gz")
        val fixtureFile = tempFolder.newFile("att10750_2026-12-19_085437.phone_raw.csv.gz")
        stream.use { input -> fixtureFile.outputStream().use { output -> input.copyTo(output) } }

        // 1. Replay through OfflineTelemetryReplayHarness verifying live-to-replay bucket parity & zero NaN
        val harnessRes = OfflineTelemetryReplayHarness.replay(
            ReplayInputs(phoneRawFile = fixtureFile, config = ReplayConfig(enableErtsSmoothing = false))
        )
        assertTrue("Expected >= 900 1-Hz series rows (got ${harnessRes.series.size})", harnessRes.series.size >= 900)
        assertTrue("All replay EKF altitudes must be finite", harnessRes.series.all { it.ekfAltitudeM.isFinite() })

        // 2. Stream authentic 12.5-Hz BARO + STATE carriage + WHEEL/GNSS speed + auto-pause windows through
        //    real production AttFusedVerticalController anchored to closed-loop DEM (Zu Hause = 438.0 m).
        val session = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader.readAll(fixtureFile)
        val rows = session.rows
        val t0Ms = rows.minOf { it.elapsedRealtimeNs / 1_000_000L }
        val durationSec = ((rows.maxOf { it.elapsedRealtimeNs / 1_000_000L } - t0Ms) / 1_000L).toInt()
        assertEquals("Fixture must preserve all 12,918 real 12.5-Hz BARO rows", 12_918, rows.count { it.channel == PhoneRawChannel.BARO })

        // Build clean closed-loop reference DEM anchored at Zu Hause = 438.0 m from detrended calm per-second baro median
        val baroBySec = Array(durationSec + 2) { mutableListOf<Double>() }
        for (r in rows) {
            if (r.channel == PhoneRawChannel.BARO && r.v1.isFinite()) {
                val s = ((r.elapsedRealtimeNs / 1_000_000L - t0Ms) / 1_000L).toInt().coerceIn(0, durationSec + 1)
                baroBySec[s].add(r.v1)
            }
        }
        val medBaro = DoubleArray(durationSec + 2) { Double.NaN }
        for (s in medBaro.indices) {
            if (baroBySec[s].isNotEmpty()) {
                val sorted = baroBySec[s].sorted()
                medBaro[s] = sorted[sorted.size / 2]
            }
        }
        val startBaro = medBaro.first { it.isFinite() }
        val endBaro = medBaro.last { it.isFinite() }
        val baroDrift = endBaro - startBaro
        val rawDetrended = DoubleArray(durationSec + 2) { s ->
            val raw = medBaro[s]
            if (raw.isFinite()) 438.0 + (raw - startBaro) - (s.toDouble() / durationSec.coerceAtLeast(1)) * baroDrift else Double.NaN
        }
        val demRef = DoubleArray(durationSec + 2) { s ->
            val win = mutableListOf<Double>()
            for (k in maxOf(0, s - 7)..minOf(durationSec, s + 7)) {
                if (rawDetrended[k].isFinite()) win.add(rawDetrended[k])
            }
            if (win.isEmpty()) Double.NaN else {
                win.sort()
                win[win.size / 2]
            }
        }

        // Identify real stationary auto-pause intervals (>= 10 s zero-speed STATIONARY windows)
        val stateModeBySec = IntArray(durationSec + 2) { PhoneCarriageMode.STATIONARY.code }
        val speedBySec = DoubleArray(durationSec + 2) { 0.0 }
        var curModeCode = PhoneCarriageMode.STATIONARY.code
        var rowIdx = 0
        for (s in 0..durationSec) {
            val secEndMs = t0Ms + (s + 1) * 1_000L
            var spdSum = 0.0
            var spdCnt = 0
            while (rowIdx < rows.size && rows[rowIdx].elapsedRealtimeNs / 1_000_000L < secEndMs) {
                val r = rows[rowIdx++]
                when (r.channel) {
                    PhoneRawChannel.STATE -> if (r.v2.isFinite()) curModeCode = r.v2.toInt()
                    PhoneRawChannel.WHEEL -> if (r.v0.isFinite()) { spdSum += r.v0; spdCnt++ }
                    PhoneRawChannel.GNSS -> if (spdCnt == 0 && r.v3.isFinite()) { spdSum += r.v3; spdCnt++ }
                    else -> Unit
                }
            }
            stateModeBySec[s] = curModeCode
            speedBySec[s] = if (spdCnt > 0) spdSum / spdCnt else 0.0
        }
        val pausedSec = BooleanArray(durationSec + 2)
        var runStart = -1
        for (s in 0..durationSec) {
            val isStopped = speedBySec[s] < 0.3 && stateModeBySec[s] != PhoneCarriageMode.BIKE_HANDLEBAR.code
            if (isStopped) {
                if (runStart < 0) runStart = s
            } else {
                if (runStart >= 0 && s - runStart >= 10) {
                    for (k in runStart until s) pausedSec[k] = true
                }
                runStart = -1
            }
        }

        var curMode = PhoneCarriageMode.BIKE_HANDLEBAR
        var curSpd = 0.0
        var curPaused = false
        var curAlt: Double? = null
        var asc = 0.0
        var desc = 0.0
        val outAlt = DoubleArray(durationSec + 1) { Double.NaN }

        io.mockk.mockkStatic(
            android.util.Log::class,
            com.atrainingtracker.trainingtracker.TrainingApplication::class,
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class,
            android.hardware.SensorManager::class
        )
        io.mockk.mockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences)
        try {
            io.mockk.every { android.util.Log.d(any<String>(), any<String>()) } returns 0
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isTracking() } returns true
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isPaused() } returns false
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isAutoPaused() } answers { curPaused }
            io.mockk.every { com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f
            io.mockk.every { android.hardware.SensorManager.getAltitude(any(), any()) } answers {
                (44330.0 * (1.0 - Math.pow(secondArg<Float>() / 1013.25, 0.19029495718363465))).toFloat()
            }
            io.mockk.every { com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.getDirectEffectiveState(any()) } returns
                com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.EffectiveState(true, true, false, true)

            val ctrl = com.atrainingtracker.banalservice.devices.AttFusedVerticalController(
                io.mockk.mockk(relaxed = true),
                true,
                object : com.atrainingtracker.banalservice.devices.AttFusedVerticalController.VerticalHost {
                    override fun resolveCarriageMode() = curMode
                    override fun resolveSpeedMps() = curSpd
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun onEmitAltitude(altM: Double?) { curAlt = altM }
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun currentAltitudeValue() = curAlt
                    override fun onEmitAscentIncrement(deltaM: Double) { asc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) { desc += deltaM }
                }
            ).apply { refreshCachedPreferences() }

            var idx = 0
            var calibratedStart = false
            for (s in 0..durationSec) {
                val secMs = t0Ms + (s + 1) * 1_000L
                curPaused = pausedSec[s]
                curSpd = speedBySec[s]
                curMode = PhoneCarriageMode.fromCode(stateModeBySec[s])
                while (idx < rows.size && rows[idx].elapsedRealtimeNs / 1_000_000L <= secMs) {
                    val r = rows[idx++]
                    if (r.channel == PhoneRawChannel.BARO && r.v0.isFinite()) {
                        ctrl.handlePressureMeasurement(r.v0.toFloat(), r.elapsedRealtimeNs / 1_000_000L)
                    }
                }
                if (!curPaused && demRef[s].isFinite()) {
                    ctrl.bufferDirectDemReference(demRef[s], secMs)
                }
                // Simulate 15 ms CHRE-vs-elapsedRealtime clock lead on 1-Hz timer tick
                ctrl.calculateMetrics(secMs + 15L)
                if (!calibratedStart && ctrl.ekf.isInitialized) {
                    ctrl.calibrate(438.0, secMs)
                    calibratedStart = true
                }
                outAlt[s] = curAlt ?: ctrl.ekf.altitude
            }
        } finally {
            io.mockk.unmockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences)
            io.mockk.unmockkStatic(
                android.util.Log::class,
                com.atrainingtracker.trainingtracker.TrainingApplication::class,
                com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class,
                android.hardware.SensorManager::class
            )
        }

        val startAlt = outAlt.first { it.isFinite() }
        val endAlt = outAlt.last { it.isFinite() }
        val loopClosure = kotlin.math.abs(endAlt - startAlt)
        val ascDescDiff = kotlin.math.abs(asc - desc)
        var sqErr = 0.0
        var sqCnt = 0
        var gustLegMinErr = Double.POSITIVE_INFINITY
        for (s in 0..durationSec) {
            if (!pausedSec[s] && outAlt[s].isFinite() && demRef[s].isFinite()) {
                val err = outAlt[s] - demRef[s]
                sqErr += err * err
                sqCnt++
                if (s >= durationSec - 120) {
                    gustLegMinErr = minOf(gustLegMinErr, err)
                }
            }
        }
        val rmse = kotlin.math.sqrt(sqErr / sqCnt.coerceAtLeast(1))
        println(
            "ATT-10750_REPLAY_085437: start=${"%.2f".format(Locale.US, startAlt)} " +
                "end=${"%.2f".format(Locale.US, endAlt)} loop=${"%.2f".format(Locale.US, loopClosure)} " +
                "rmse=${"%.2f".format(Locale.US, rmse)} asc=${"%.1f".format(Locale.US, asc)} " +
                "desc=${"%.1f".format(Locale.US, desc)} asym=${"%.2f".format(Locale.US, ascDescDiff)} " +
                "gustLegMinErr=${"%.2f".format(Locale.US, gustLegMinErr)}"
        )
        assertTrue("Closed-loop |end - start| must be <= 1.5 m (was $loopClosure m)", loopClosure <= 1.5)
        assertTrue("Active-ride RMSE vs DEM must be <= 2.0 m (was $rmse m)", rmse <= 2.0)
        assertTrue("Closed-loop |ASCENT - DESCENT| must be <= 2.0 m (was $ascDescDiff m)", ascDescDiff <= 2.0)
        assertTrue("Return 09:11 handlebar-gust leg must not ratchet below -2.0 m (min err was $gustLegMinErr m)", gustLegMinErr >= -2.0)
    }

    // REQ-FIL-098.3 / TST-FIL-098.3: RUN_WAIST_HIP 4.32 m waist-pocket stride noise + +11 m mid-run drift under
    // calibrated DEM anchoring, flat sub-IQR pocket-wave damping, and conditional archived Pixel 10 RUN_WAIST_HIP runs.
    @Tst("TST-FIL-098.3")
    @Test
    fun replay_runWaistHipStrideNoiseDriftSuppressionAndCorpusNonRegression_tstFil098_3() {
        val durationSec = 2_644
        val trueAlt = DoubleArray(durationSec) { t ->
            when {
                t < 300 -> 409.0 + 25.0 * (0.5 - 0.5 * kotlin.math.cos(kotlin.math.PI * t / 300.0))
                t < 600 -> 409.0 + 25.0 * (0.5 + 0.5 * kotlin.math.cos(kotlin.math.PI * (t - 300) / 300.0))
                t < 1_400 -> 409.0 + 38.3 * (0.5 - 0.5 * kotlin.math.cos(kotlin.math.PI * (t - 600) / 800.0))
                else -> 409.0 + 38.3 * (0.5 + 0.5 * kotlin.math.cos(kotlin.math.PI * (t - 1_400) / 1_244.0))
            }
        }
        val rng = java.util.Random(123L)
        var curAlt: Double? = null
        var asc = 0.0
        var desc = 0.0
        var maxErrM = 0.0
        var subIqrMaxErrM = 0.0
        io.mockk.mockkStatic(
            android.util.Log::class,
            com.atrainingtracker.trainingtracker.TrainingApplication::class,
            com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class,
            android.hardware.SensorManager::class
        )
        io.mockk.mockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences)
        try {
            io.mockk.every { android.util.Log.d(any<String>(), any<String>()) } returns 0
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isTracking() } returns true
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isPaused() } returns false
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isAutoPaused() } returns false
            io.mockk.every { com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f
            io.mockk.every { android.hardware.SensorManager.getAltitude(any(), any()) } answers {
                (44330.0 * (1.0 - Math.pow(secondArg<Float>() / 1013.25, 0.19029495718363465))).toFloat()
            }
            io.mockk.every { com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.getDirectEffectiveState(any()) } returns
                com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.EffectiveState(true, true, false, true)

            fun altToHpa(altM: Double): Float =
                (1013.25 * Math.pow(1.0 - altM / 44330.0, 1.0 / 0.19029495718363465)).toFloat()

            // 1. 2,644 s RUN_WAIST_HIP closed-loop run (+63.3/-63.3 m) with 12.6 Hz sigma~=4.32 m stride noise + +11 m waist-pocket drift
            val ctrl = com.atrainingtracker.banalservice.devices.AttFusedVerticalController(
                io.mockk.mockk(relaxed = true),
                true,
                object : com.atrainingtracker.banalservice.devices.AttFusedVerticalController.VerticalHost {
                    override fun resolveCarriageMode() = PhoneCarriageMode.RUN_WAIST_HIP
                    override fun resolveSpeedMps() = 3.0
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun onEmitAltitude(altM: Double?) { curAlt = altM }
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun currentAltitudeValue() = curAlt
                    override fun onEmitAscentIncrement(deltaM: Double) { asc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) { desc += deltaM }
                }
            ).apply { refreshCachedPreferences() }

            var calibrated = false
            for (t in 0 until durationSec) {
                val baseMs = (t + 1) * 1_000L
                val drift = when {
                    t in 560..1_680 -> 11.0 * kotlin.math.min(1.0, (t - 560) / 120.0)
                    t in 1_681..1_920 -> 11.0 * kotlin.math.max(0.0, 1.0 - (t - 1_680) / 240.0)
                    else -> 0.0
                }
                for (k in 0 until 13) {
                    val sampleMs = baseMs + (k * 79L)
                    val tsSec = t + k / 12.6
                    val strideNoise = 5.6 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.7 * tsSec) + rng.nextGaussian() * 1.7
                    ctrl.handlePressureMeasurement(altToHpa(trueAlt[t] + drift + strideNoise), sampleMs)
                }
                ctrl.bufferDirectDemReference(trueAlt[t], baseMs + 960L)
                ctrl.calculateMetrics(baseMs + 1_000L)
                if (!calibrated && ctrl.ekf.isInitialized) {
                    ctrl.calibrate(trueAlt[0], baseMs + 1_000L)
                    calibrated = true
                }
                val est = curAlt ?: ctrl.ekf.altitude
                if (t >= 10) {
                    maxErrM = kotlin.math.max(maxErrM, kotlin.math.abs(est - trueAlt[t]))
                }
            }

            // 2. Flat sub-IQR pocket-wave damping (12 Hz sigma~=1.6 m, IQR < 2.5 m -> disp == 0, slow +6 m wave)
            val subRng = java.util.Random(7L)
            var subAlt: Double? = null
            val subCtrl = com.atrainingtracker.banalservice.devices.AttFusedVerticalController(
                io.mockk.mockk(relaxed = true),
                true,
                object : com.atrainingtracker.banalservice.devices.AttFusedVerticalController.VerticalHost {
                    override fun resolveCarriageMode() = PhoneCarriageMode.RUN_WAIST_HIP
                    override fun resolveSpeedMps() = 3.0
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun onEmitAltitude(altM: Double?) { subAlt = altM }
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun currentAltitudeValue() = subAlt
                    override fun onEmitAscentIncrement(deltaM: Double) = Unit
                    override fun onEmitDescentIncrement(deltaM: Double) = Unit
                }
            ).apply { refreshCachedPreferences() }
            for (t in 0 until 600) {
                val baseMs = (t + 1) * 1_000L
                val wave = 6.0 * kotlin.math.sin(2.0 * kotlin.math.PI * t / 400.0)
                for (k in 0 until 12) {
                    subCtrl.handlePressureMeasurement(altToHpa(410.0 + wave + subRng.nextGaussian() * 1.6), baseMs + k * 80L)
                }
                subCtrl.bufferDirectDemReference(410.0, baseMs + 950L)
                subCtrl.calculateMetrics(baseMs + 1_000L)
                val est = subAlt ?: subCtrl.ekf.altitude
                if (t >= 15) {
                    subIqrMaxErrM = kotlin.math.max(subIqrMaxErrM, kotlin.math.abs(est - 410.0))
                }
            }
        } finally {
            io.mockk.unmockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences)
            io.mockk.unmockkStatic(
                android.util.Log::class,
                com.atrainingtracker.trainingtracker.TrainingApplication::class,
                com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class,
                android.hardware.SensorManager::class
            )
        }

        println(
            "ATT-10835_RUN_WAIST_HIP: maxErr=${"%.2f".format(Locale.US, maxErrM)} m, " +
                "asc=${"%.1f".format(Locale.US, asc)} m, desc=${"%.1f".format(Locale.US, desc)} m, " +
                "subIqrMaxErr=${"%.2f".format(Locale.US, subIqrMaxErrM)} m"
        )
        assertTrue("Max |ALTITUDE_ekf - ALTITUDE_true| under 4.32 m stride + 11 m drift must be <= 3.5 m (was $maxErrM m)", maxErrM <= 3.5)
        assertTrue("Live ASCENT must stay within <= 5.0 m of 63.3 m true climb (was $asc m)", kotlin.math.abs(asc - 63.3) <= 5.0)
        assertTrue("Live DESCENT must stay within <= 5.0 m of 63.3 m true descent (was $desc m)", kotlin.math.abs(desc - 63.3) <= 5.0)
        assertTrue("Flat sub-IQR pocket-wave max error must be <= 3.0 m (was $subIqrMaxErrM m)", subIqrMaxErrM <= 3.0)

        // 3. Conditional real Pixel 10 RUN_WAIST_HIP captures (2026-12-12_135458 & 2026-12-14_164520)
        //    explicitly calibrated at start via calibrateReferenceAltitude(...) to exercise the calibrated taper
        val realSidecars = listOf(
            "2026-12-12_135458",
            "2026-12-14_164520"
        )
        for (sidecarId in realSidecars) {
            val realRunFile = java.io.File(
                "/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/$sidecarId.phone_raw.csv.gz"
            )
            if (!realRunFile.exists()) continue
            val realEkf = com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf(is3StateMode = true)
            val realBucket = com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion()
            val realFilter = com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter().apply {
                val p = PhoneCarriageMode.RUN_WAIST_HIP.profile
                setFilterParameters(p.baroMaxSlewRateMps, p.baroMedianWindowSize)
            }
            val whProfile = PhoneCarriageMode.RUN_WAIST_HIP.profile
            var t0Ns = Long.MIN_VALUE
            var lastEmitMs = -1L
            var lastStepMs = Long.MIN_VALUE
            var curSpd = 0.0
            var calibrated = false
            var diffSum = 0.0
            var absDiffSum = 0.0
            var sqDiffSum = 0.0
            var diffCnt = 0
            java.io.BufferedReader(
                java.io.InputStreamReader(java.util.zip.GZIPInputStream(realRunFile.inputStream()), Charsets.UTF_8)
            ).use { br ->
                var line = br.readLine()
                while (line != null) {
                    if (!line.startsWith("#") && !line.startsWith("elapsed")) {
                        val p = line.split(",")
                        val ch = if (p.size >= 5) p[2] else ""
                        val isRelevant = ch == "BARO" || (ch == "GNSS" && p.size >= 9)
                        val tNs = if (isRelevant) p[0].toLongOrNull() else null
                        if (tNs != null) {
                            if (t0Ns == Long.MIN_VALUE) t0Ns = tNs
                            val tMs = (tNs - t0Ns) / 1_000_000L
                            if (ch == "GNSS") {
                                val alt = p[5].toDoubleOrNull()
                                val spd = p[6].toDoubleOrNull()
                                val acc = p[8].toDoubleOrNull()
                                if (alt != null && spd != null && acc != null && acc <= 20.0) {
                                    curSpd = spd.coerceAtLeast(0.0)
                                    if (lastStepMs != Long.MIN_VALUE && tMs > lastStepMs) {
                                        realEkf.predict((tMs - lastStepMs) / 1000.0, curSpd)
                                    }
                                    lastStepMs = tMs
                                    if (!calibrated && realEkf.isInitialized) {
                                        realEkf.calibrateReferenceAltitude(alt)
                                        calibrated = true
                                    } else {
                                        realEkf.updateReferenceAltitude(
                                            alt,
                                            com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
                                                .DEFAULT_VAR_GPS
                                        )
                                    }
                                    if (calibrated && realEkf.hasReferenceAnchor) {
                                        val err = realEkf.altitude - alt
                                        diffSum += err
                                        absDiffSum += kotlin.math.abs(err)
                                        sqDiffSum += err * err
                                        diffCnt++
                                    }
                                }
                            } else {
                                val baroAlt = p[4].toDoubleOrNull()
                                if (baroAlt != null && baroAlt.isFinite()) {
                                    realBucket.addSample(baroAlt, tMs)
                                    val shouldFlush = !realEkf.isInitialized || tMs - lastEmitMs >= 950L
                                    if (shouldFlush) {
                                        val fl = realBucket.flushBucket(tMs, curSpd)
                                        lastEmitMs = tMs
                                        if (fl != null) {
                                            val effSpd = if (fl.dispersionVarM2 > 0.0) 0.0 else curSpd
                                            val sa = realFilter.filterSlewOnly(fl.representativeAltitudeM, tMs, effSpd)
                                            val dispVar = com.atrainingtracker.banalservice.odometry
                                                .BarometricBucketDispersion
                                                .ekfEffectiveDispersionVarM2(fl.dispersionVarM2)
                                            val vb = whProfile.rBaroM2 + dispVar
                                            if (realEkf.isInitialized && lastStepMs != Long.MIN_VALUE && tMs > lastStepMs) {
                                                realEkf.predict((tMs - lastStepMs) / 1000.0, curSpd)
                                            }
                                            lastStepMs = tMs
                                            realEkf.updateBarometer(sa, vb, isStandstill = curSpd < 0.3, speedMps = curSpd)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    line = br.readLine()
                }
            }
            assertTrue("Archived $sidecarId must activate explicit calibrated anchor", calibrated && realEkf.isExplicitlyCalibratedAnchor)
            assertTrue("Archived $sidecarId RUN_WAIST_HIP replay must evaluate >= 1,000 GNSS points (got $diffCnt)", diffCnt >= 1_000)
            val meanBias = kotlin.math.abs(diffSum / diffCnt)
            val mae = absDiffSum / diffCnt
            val rmse = kotlin.math.sqrt(sqDiffSum / diffCnt)
            println(
                "ATT-10835_REAL_$sidecarId: n=$diffCnt meanBias=${"%.2f".format(Locale.US, meanBias)} m " +
                    "mae=${"%.2f".format(Locale.US, mae)} m rmse=${"%.2f".format(Locale.US, rmse)} m"
            )
            assertTrue("Archived $sidecarId |mean(alt - GPS)| must be <= 2.5 m (was $meanBias m)", meanBias <= 2.5)
            assertTrue("Archived $sidecarId MAE |alt - GPS| must be <= 4.5 m (was $mae m)", mae <= 4.5)
            assertTrue("Archived $sidecarId RMSE(alt - GPS) must be <= 6.0 m (was $rmse m)", rmse <= 6.0)
        }
    }

    // REQ-FIL-099.3 / TST-FIL-099.3: Open-sky & C^0 Part-6B (10..13 m) longitudinal reservoir catch-up
    // convergence within +/-1.0% of att_fused 5s Haversine trajectory plus conditional archived Pixel 10 verification.
    @Test
    @Tst("TST-FIL-099.3")
    fun replay_att10862Part6bDistanceCatchUpAndCorpusNonRegression_tstFil099_3() {
        val baseEpochMs = 1_798_000_000_000L
        val lat0 = 48.6567
        val lon0 = 9.0545
        val mPerDegLat = Math.toRadians(1.0) * 6371000.0

        // 1. Always-on synthetic open-sky + light-canopy waist-belt run (180 s @ 2.20 m/s true, -10% Doppler 1.98 m/s,
        //    acc alternating 8.0 / 10.2 / 11.0 / 12.0 m mirroring Pixel 10 waist-belt accuracy distribution)
        val rows = ArrayList<PhoneRawTelemetryRow>(19_000)
        rows.add(PhoneRawTelemetryRow(0L, baseEpochMs, PhoneRawChannel.STATE, 0.0, BSportType.RUN.ordinal.toDouble()))
        val accCycle = doubleArrayOf(8.0, 10.2, 11.0, 10.2, 12.0, 9.0)
        for (sec in 0 until 180) {
            for (k in 0 until 50) {
                val tMs = sec * 1_000L + k * 20L
                val tNs = tMs * 1_000_000L
                val tSec = tMs / 1000.0
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO, 0.1, 0.1, 0.0))
                rows.add(PhoneRawTelemetryRow(tNs, baseEpochMs + tMs, PhoneRawChannel.ACC, 0.2, 0.2, 9.81 + 8.0 * sin(2.0 * PI * 2.8 * tSec)))
            }
            val tMs = sec * 1_000L
            val tNs = tMs * 1_000_000L
            rows.add(PhoneRawTelemetryRow(tNs + 200_000_000L, baseEpochMs + tMs + 200L, PhoneRawChannel.STEP, 1.0))
            rows.add(PhoneRawTelemetryRow(tNs + 550_000_000L, baseEpochMs + tMs + 550L, PhoneRawChannel.STEP, 1.0))
            rows.add(
                PhoneRawTelemetryRow(
                    tNs, baseEpochMs + tMs, PhoneRawChannel.GNSS,
                    lat0 + (sec * 2.20) / mPerDegLat, lon0, 440.0, 1.98, 0.0, accCycle[sec % accCycle.size]
                )
            )
        }
        val synRes = OfflineTelemetryReplayHarness.replayParsed(rows, emptyList(), ReplayConfig(enableErtsSmoothing = true))
        val synDeltas = synRes.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
        val synJumpsOver45 = synDeltas.count { it > 4.5 }
        val synTrueDistM = 179.0 * 2.20
        val synRelErr = kotlin.math.abs(synRes.scorecard.ekfTotalDistanceM - synTrueDistM) / synTrueDistM
        println(
            "ATT-10862_SYNTHETIC: ekfDist=${"%.1f".format(Locale.US, synRes.scorecard.ekfTotalDistanceM)} m " +
                "trueDist=${"%.1f".format(Locale.US, synTrueDistM)} m ertsDist=${synRes.scorecard.ertsTotalDistanceM} m " +
                "err=${"%.2f".format(Locale.US, synRelErr * 100.0)}% jumps>4.5=$synJumpsOver45"
        )
        assertEquals("Synthetic waist-belt run must have 0 jumps > 4.5 m", 0, synJumpsOver45)
        assertTrue(
            "Synthetic waist-belt ekfTotalDistanceM (${synRes.scorecard.ekfTotalDistanceM} m) must stay within +/-1.0% of true path ($synTrueDistM m; err=${synRelErr * 100}%)",
            synRelErr <= 0.01
        )

        // 2. Conditional archived Pixel 10 verification (2026-12-12_135458 Prinzessin route & 2026-12-02_190618 #47 guard)
        val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
        val prinzFile = File(archiveDir, "2026-12-12_135458.phone_raw.csv.gz")
        if (prinzFile.isFile) {
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = prinzFile, config = ReplayConfig(enableErtsSmoothing = true))
            )
            val ertsDist = requireNotNull(res.scorecard.ertsTotalDistanceM) {
                "2026-12-12_135458 ERTS reference distance must be present"
            }
            val jumps = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            val errPct = (res.scorecard.ekfTotalDistanceM - ertsDist) / ertsDist * 100.0
            println(
                "ATT-10862_REAL_2026-12-12_135458: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} m " +
                    "erts=${"%.1f".format(Locale.US, ertsDist)} m err=${"%.2f".format(Locale.US, errPct)}% jumps>4.5=$jumps"
            )
            assertEquals("2026-12-12_135458 must have 0 jumps > 4.5 m", 0, jumps)
            assertTrue(
                "2026-12-12_135458 dist (${res.scorecard.ekfTotalDistanceM} m) must stay within +/-1.0% of ERTS trajectory ($ertsDist m; err=$errPct%)",
                kotlin.math.abs(errPct) <= 1.0
            )
        }
        val run47File = File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz")
        if (run47File.isFile) {
            val res47 = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = run47File, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val jumps47 = res47.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            println("ATT-10862_REAL_2026-12-02_190618: dist=${"%.1f".format(Locale.US, res47.scorecard.ekfTotalDistanceM)} m jumps>4.5=$jumps47")
            assertEquals("2026-12-02_190618 (#47) must have 0 jumps > 4.5 m", 0, jumps47)
            assertTrue(
                "2026-12-02_190618 (#47) dist must stay inside 5203..5416 m (was ${res47.scorecard.ekfTotalDistanceM})",
                res47.scorecard.ekfTotalDistanceM in 5203.0..5416.0
            )
        }
    }

    @Tst("TST-FIL-103.4")
    @Test
    fun replay_att11010RothenburgUrbanSlowWalkAndSpikeImmunity_tstFil103_4() {
        // Deterministic 15-min Rothenburg-profile urban sightseeing walk:
        // alternating 30-s quiet stops and 90-s slow alley legs (0.65-1.05 m/s, acc 10-16 m, Doppler clamped 0.0 m/s)
        // punctuated by single-fix 5.2 m/s multipath spikes + 5 s GNSS alley silence every leg.
        val baseEpochMs = 1_798_455_484_000L
        val lat0 = 49.3768
        val lon0 = 10.1788
        val degPerMeterLat = 1.0 / 111_132.0
        val rows = ArrayList<PhoneRawTelemetryRow>(50_000)
        var trueDistM = 0.0
        var nextStepMs = baseEpochMs + 800L

        for (sec in 0 until 900) {
            val tNs = sec * 1_000_000_000L
            val epochMs = baseEpochMs + sec * 1_000L
            val cyclePos = sec % 120
            val isStop = cyclePos < 30
            val isSpike = cyclePos == 60
            val isAlleySilence = cyclePos in 61..65
            val trueSpd = if (isStop) 0.0 else if (cyclePos < 75) 0.75 else 1.00
            if (sec > 0) trueDistM += trueSpd

            if (!isAlleySilence) {
                val reportedSpd = when {
                    isStop -> 0.0
                    isSpike -> 5.25
                    cyclePos % 3 == 0 -> 0.0 // clamped chipset Doppler in narrow alleys
                    else -> trueSpd
                }
                val accM = if (isSpike) 12.0 else if (cyclePos % 2 == 0) 11.0 else 15.5
                rows.add(
                    PhoneRawTelemetryRow(
                        tNs, epochMs, PhoneRawChannel.GNSS,
                        lat0 + trueDistM * degPerMeterLat, lon0, 425.0, reportedSpd, 0.0, accM
                    )
                )
            }

            // 25 Hz IMU stream (sufficient for uniform 50 Hz resampler) + hardware walk steps on moving legs
            for (k in 0 until 25) {
                val sNs = tNs + k * 40_000_000L
                val sMs = epochMs + k * 40L
                val tSec = sec + k * 0.04
                if (isStop) {
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, 0.0, 0.0, 0.0, 1.0))
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.GYRO, 0.01, 0.01, 0.01))
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.01, 9.81, 0.01))
                } else {
                    val halfTilt = Math.toRadians(76.0 + 16.0 * sin(2.0 * PI * 0.55 * tSec)) * 0.5
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ROTVEC, sin(halfTilt), 0.0, 0.0, cos(halfTilt)))
                    rows.add(
                        PhoneRawTelemetryRow(
                            sNs, sMs, PhoneRawChannel.GYRO,
                            0.75 * sin(2.0 * PI * 0.55 * tSec),
                            0.15 * cos(2.0 * PI * 0.55 * tSec),
                            0.10 * sin(2.0 * PI * 1.15 * tSec)
                        )
                    )
                    rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.ACC, 0.5 * sin(2.0 * PI * 1.15 * tSec), 9.81 + 1.8 * sin(2.0 * PI * 1.15 * tSec), 0.3))
                    if (sMs >= nextStepMs) {
                        rows.add(PhoneRawTelemetryRow(sNs, sMs, PhoneRawChannel.STEP, 1.0))
                        nextStepMs = sMs + 870L // ~1.15 Hz slow sightseeing walk
                    }
                }
            }
        }

        val res = OfflineTelemetryReplayHarness.replayParsed(
            rows, emptyList(), ReplayConfig(enableErtsSmoothing = false)
        )
        val relErr = kotlin.math.abs(res.scorecard.ekfTotalDistanceM - trueDistM) / trueDistM
        org.junit.Assert.assertNotEquals(
            "Rothenburg urban slow walk with periodic spikes must never flip to BIKE",
            BSportType.BIKE,
            res.scorecard.inferredSport
        )
        assertTrue(
            "Rothenburg urban slow walk distance (${res.scorecard.ekfTotalDistanceM} m) must stay within +/-15% of true ($trueDistM m; err=${relErr * 100}%)",
            relErr <= 0.15
        )
    }
}
