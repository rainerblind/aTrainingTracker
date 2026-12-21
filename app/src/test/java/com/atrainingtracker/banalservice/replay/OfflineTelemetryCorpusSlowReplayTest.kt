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
import com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryReader
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader
import com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion
import com.atrainingtracker.banalservice.odometry.ImpactGatedAttitudeEstimator
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimator
import com.atrainingtracker.banalservice.odometry.SportSpeedPriors
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.TreeMap
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Heavy multi-hour external `.phone_raw.csv.gz` / `.polar_raw.csv.gz` corpus replay suite
 * partitioned out of [OfflineTelemetryReplayHarnessTest] (`ATT-10797`) so Daily Tier-2 and
 * synthetic replay edits stay fast, while preserving full real-ride regression coverage in the
 * Weekly Full Test Suite (`REQ-PRO-136`) and whenever odometry or replay production files change.
 */
// Linked test specs: TST-EXP-052, TST-FIL-046, TST-FIL-047, TST-FIL-049, TST-FIL-050, TST-FIL-052,
// TST-FIL-053, TST-FIL-054, TST-FIL-056, TST-FIL-057, TST-FIL-059, TST-FIL-061, TST-FIL-067,
// TST-FIL-068, TST-FIL-073, TST-FIL-074, TST-FIL-077, TST-FIL-078, TST-FIL-079, TST-FIL-080,
// TST-FIL-081, TST-FIL-082, TST-FIL-083, TST-FIL-085, TST-FIL-087, TST-FIL-089, TST-FIL-090,
// TST-FIL-091, TST-FIL-093
class OfflineTelemetryCorpusSlowReplayTest {

    private val archiveDir = File("/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry")
    private val dropboxWorkoutsDir = File("/home/rainer/Dropbox/apps/Workouts")
    private val dropboxRawDir = File(dropboxWorkoutsDir, "raw_sensor")

    private fun resolveArchivedPhoneRawFile(filename: String): File? = listOf(
        File(dropboxRawDir, filename),
        File(archiveDir, filename)
    ).firstOrNull { it.isFile }

    private fun findCorpusFile(base: String, extraDirs: List<File> = emptyList()): File? =
        (listOf(archiveDir) + extraDirs)
            .map { File(it, "$base.phone_raw.csv.gz") }
            .firstOrNull { it.isFile }

    // TST-FIL-046.3: Optional real Pixel 10 sidecar verification when local developer raw_telemetry archive is present
    @Test
    fun replay_corpus_pixel10WalksAndBakeryStop_tstFil046_3() {
        val walk1 = File(archiveDir, "2026-11-23_093732.phone_raw.csv.gz")
        val walk2 = File(archiveDir, "2026-11-23_171814.phone_raw.csv.gz")
        val bakeryBike = File(archiveDir, "2026-11-22_081402.phone_raw.csv.gz")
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

    // REQ-FIL-047.3 / TST-FIL-047.3: Archived Pixel 10 field recordings end-to-end
    @Test
    fun replay_corpus_archivedPixel10WalksAndCycling_tstFil047_3() {
        val userPriors = SportSpeedPriors(2.0, 2.78, 4.0)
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

    // REQ-FIL-049.3 / TST-FIL-049.3: Archived Pixel 10 Essen gehen (2026-11-23_182416), walks, and cycling
    @Test
    fun replay_corpus_archivedEssenGehenWalksAndCycling_tstFil049_3() {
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

    // REQ-EXP-052.3 / TST-EXP-052.3: Conditional archived Pixel 10 .truth.json ground-truth bounds across all 4 sessions
    @Test
    fun replay_corpus_archivedPixel10TruthBounds_tstExp052_3() {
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
                    val ertsErr = abs(ertsAsc - expAsc)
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

    // REQ-FIL-050.2 / REQ-FIL-050.3 / TST-FIL-050.3: Archived Pixel 10 ride & walking/stationary sessions
    @Test
    fun replay_corpus_archivedPixel10RideAndWalks_tstFil050_3() {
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

    // REQ-FIL-052.3 / TST-FIL-052.3: Archived Pixel 10 run 2026-11-26_162202
    @Test
    fun replay_corpus_archivedPixel10WaistBeltRun_tstFil052_3() {
        val pixel10RunFile = resolveArchivedPhoneRawFile("2026-11-26_162202.phone_raw.csv.gz")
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

    // REQ-FIL-053.3 / TST-FIL-053.3: Archived Pixel 10 field walk 2026-11-25_223826
    @Test
    fun replay_corpus_archivedPixel10IndoorWalk_tstFil053_3() {
        val pixel10WalkFile = resolveArchivedPhoneRawFile("2026-11-25_223826.phone_raw.csv.gz")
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

    // REQ-FIL-056.3 / TST-FIL-056.3: Archived Pixel 10 rides 2026-11-27_060307 & 2026-11-26_202109
    @Test
    fun replay_corpus_pixel10ZumBaecker63AndNorma10_tstFil056_3() {
        resolveArchivedPhoneRawFile("2026-11-27_060307.phone_raw.csv.gz")?.let { handlebarFile ->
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
            assertTrue("2026-11-27_060307 outbound leg must be > 95% BIKE_HANDLEBAR (was $outboundHbPct%)", outboundHbPct > 95.0)
            assertTrue("2026-11-27_060307 return leg must be > 95% BIKE_HANDLEBAR (was $returnHbPct%)", returnHbPct > 95.0)
            val ridingCadenceCount = (outbound + returnLeg).count { (it.phoneCadenceSpm ?: 0.0) > 0.0 }
            assertEquals("2026-11-27_060307 flat handlebar legs must emit 0 phantom cadence samples", 0, ridingCadenceCount)
        }

        resolveArchivedPhoneRawFile("2026-11-26_202109.phone_raw.csv.gz")?.let { normaFile ->
            val normaRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = normaFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val normaHbPct = normaRes.scorecard.carriageModeDistributionPct[PhoneCarriageMode.BIKE_HANDLEBAR] ?: 0.0
            assertEquals("2026-11-26_202109 (Norma #10) must emit 0.0% committed BIKE_HANDLEBAR (was $normaHbPct%)", 0.0, normaHbPct, 1e-6)
        }
    }

    // REQ-FIL-057.3 / TST-FIL-057.3: Archived Pixel 10 Norma #10 road-vibration bursts
    @Test
    fun replay_corpus_norma10RoadVibration_tstFil057_3() {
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

    // REQ-FIL-061.4 / TST-FIL-061.3: Archived Pixel 10 jacket-back-pocket rides
    @Test
    fun replay_corpus_jacketBackPocketSessions_tstFil061_3() {
        assertPixel10JacketBackPocketSession("2026-11-28_114905.phone_raw.csv.gz", 75.0)
        assertPixel10JacketBackPocketSession("2026-11-28_090621.phone_raw.csv.gz", 75.0)
        assertPixel10JacketBackPocketSession("2026-11-26_202109.phone_raw.csv.gz", 75.0)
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
            val swaps = OfflineTelemetryReplayHarness.countDirectTransitions(
                res.series.map { it.carriageMode },
                PhoneCarriageMode.BIKE_JERSEY_BACK,
                PhoneCarriageMode.BIKE_FRONT_POCKET
            )
            assertTrue("$filename JB->FP swaps <= $maxJbToFpSwaps (was $swaps)", swaps <= maxJbToFpSwaps)
        }
    }

    // REQ-FIL-068.2 / REQ-FIL-068.3 / TST-FIL-068.3: Archived Pixel 10 corpus cycling & handheld rides
    @Test
    @Tst("TST-FIL-068.3")
    fun replay_corpus_jerseyBackVsFrontPocketRegression_tstFil068_3() {
        assertPixel10CyclingCorpusSession(
            "2026-12-01_155709.phone_raw.csv.gz",
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            minCyclingPct = 90.0,
            forbidMode = PhoneCarriageMode.BIKE_HANDLEBAR,
            maxJbToFpSwaps = 0
        )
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
        for (hbFile in listOf(
            "2026-11-29_092819.phone_raw.csv.gz",
            "2026-11-30_060556.phone_raw.csv.gz",
            "2026-12-01_060535.phone_raw.csv.gz"
        )) {
            assertPixel10CyclingCorpusSession(hbFile, PhoneCarriageMode.BIKE_HANDLEBAR, minCyclingPct = 95.0)
        }
        resolveArchivedPhoneRawFile("2026-11-30_180637.phone_raw.csv.gz")?.let { runFile ->
            val runRes = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = runFile, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val bikeTicks = runRes.series.count { it.carriageMode.isCyclingMode() }
            assertEquals("2026-11-30_180637 handheld run must emit 0 BIKE_* ticks (was $bikeTicks)", 0, bikeTicks)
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
        GZIPInputStream(rawFile.inputStream()).bufferedReader(StandardCharsets.UTF_8).use { reader ->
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

        val bucket = BarometricBucketDispersion()
        val baroFilter = BarometricAltitudeFilter()
        val ekf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        var effR = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO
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
            val spd = if (profile.forceStationaryPinning) 0.0 else max(0.0, rawSpd)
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
                    if (bt - lastEmit > BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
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
                    if (abs(profile.rBaroM2 - effR) < 0.01) effR = profile.rBaroM2
                    effR = max(0.1, effR)
                    baroFilter.setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
                    val slewSpeed = if (flushed.dispersionVarM2 > 0.0) 0.0 else spd
                    val slewAlt = baroFilter.filterSlewOnly(flushed.representativeAltitudeM, bt, slewSpeed)
                    val varBaro = effR + BarometricBucketDispersion.ekfEffectiveDispersionVarM2(flushed.dispersionVarM2)
                    ekf.updateBarometer(slewAlt, varBaro = varBaro, isStandstill = profile.forceStationaryPinning || spd < ekf.standstillSpeedThresholdMps, speedMps = spd)
                }
            }
            if (dem != null && dem.isFinite()) {
                lastDem = dem
                if (ekf.updateReferenceAltitude(dem, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)) {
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
                    minSlope = min(minSlope, sl)
                    maxSlope = max(maxSlope, sl)
                    if (abs(sl) >= 15.0) slopeGe15++
                }
            }
        }
        return LiveDemReplayStats(asc, desc, minSlope, maxSlope, slopeGe15, ekf.altitude, lastDem)
    }

    // REQ-FIL-054.3 / TST-FIL-054.3: Full Pixel 10 CSV-DEM + phone_raw BARO replay
    @Test
    fun replay_corpus_pixel10Run20261126DemJumpsAndCrossSportReplays_tstFil054_3() {
        val runCsv = File(dropboxWorkoutsDir, "CSV/2026-11-26_162202.csv")
        val runRaw = File(dropboxWorkoutsDir, "raw_sensor/2026-11-26_162202.phone_raw.csv.gz")
        if (runCsv.isFile && runRaw.isFile) {
            val stats = replayCsvDemWithRawBaro(runCsv, runRaw)
            assertTrue("2026-11-26_162202 live ascent must stay in 56..84 m (was ${stats.ascentM} m)", stats.ascentM in 56.0..84.0)
            assertTrue("2026-11-26_162202 live descent must stay in 56..84 m (was ${stats.descentM} m)", stats.descentM in 56.0..84.0)
            assertEquals(
                "2026-11-26_162202 must eliminate spurious |slope| >= 15% DEM-chatter spikes (min=${stats.minSlopePct}%, max=${stats.maxSlopePct}%)",
                0,
                stats.slopeGe15Count
            )
            assertTrue(
                "2026-11-26_162202 closing altitude must stay within < 3.0 m of final DEM ${stats.finalDemM} m (got ${stats.finalAltM} m)",
                abs(stats.finalAltM - stats.finalDemM) < 3.0
            )
        }
        for (session in listOf("2026-11-26_060303", "2026-11-25_223826")) {
            val csvFile = File(dropboxWorkoutsDir, "CSV/$session.csv")
            val rawFile = File(dropboxWorkoutsDir, "raw_sensor/$session.phone_raw.csv.gz")
            if (csvFile.isFile && rawFile.isFile) {
                val st = replayCsvDemWithRawBaro(csvFile, rawFile)
                assertEquals("$session must emit 0 s with |slope| >= 15% (min=${st.minSlopePct}%, max=${st.maxSlopePct}%)", 0, st.slopeGe15Count)
                assertTrue("$session closing altitude must stay within < 3.0 m of final DEM (alt=${st.finalAltM}, dem=${st.finalDemM})", abs(st.finalAltM - st.finalDemM) < 3.0)
            }
        }
    }

    // REQ-FIL-067.4 / TST-FIL-067.4: Real-world Pixel 10 corpus benchmark & 100% suppression audit
    @Test
    @Tst("TST-FIL-067.4")
    fun replay_corpus_smartphoneHipBeltRunningDynamicsAndSuppression_tstFil067_4() {
        val hipRunFile = File(archiveDir, "2026-11-26_162202.phone_raw.csv.gz")
        val polarCsvFile = File(dropboxWorkoutsDir, "CSV/2026-11-26_162202.csv")
        if (hipRunFile.exists()) {
            val hipRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = hipRunFile))
            assertTrue("2026-11-26_162202 must emit hip-belt VO", hipRes.scorecard.phoneVoSampleCount > 1_000)
            assertTrue("2026-11-26_162202 must emit hip-belt GCT", hipRes.scorecard.phoneGctSampleCount > 1_000)
            assertTrue("Mean VO must lie in [6.5, 9.5] cm", (hipRes.scorecard.phoneMeanVerticalOscillationCm ?: 0.0) in 6.5..9.5)
            assertTrue("Mean GCT must lie in [235, 270] ms", (hipRes.scorecard.phoneMeanGroundContactTimeMs ?: 0.0) in 235.0..270.0)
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
                val voMae = voPairs.map { abs(it.first - it.second) }.average()
                val voR = OfflineTelemetryReplayHarness.pearsonCorrelation(voPairs.map { it.first }, voPairs.map { it.second })
                val gctBias = gctPairs.map { it.first - it.second }.average()
                val gctMae = gctPairs.map { abs(it.first - it.second) }.average()
                println(
                    "ATT-9970_CORPUS_METRICS: voN=${voPairs.size} voBias=${"%.3f".format(voBias)}cm " +
                        "voMae=${"%.3f".format(voMae)}cm voR=${"%.3f".format(voR)} " +
                        "gctN=${gctPairs.size} gctBias=${"%.2f".format(gctBias)}ms gctMae=${"%.2f".format(gctMae)}ms " +
                        "nonWaistLeaks=$nonWaistLeaks"
                )
                assertTrue("|VO bias|=$voBias must be <= 1.0 cm", abs(voBias) <= 1.0)
                assertTrue("VO MAE=$voMae must be <= 1.0 cm", voMae <= 1.0)
                assertTrue("VO Pearson r=$voR must be >= 0.85", voR >= 0.85)
                assertTrue("|GCT bias|=$gctBias must be <= 15.0 ms", abs(gctBias) <= 15.0)
                assertTrue("GCT MAE=$gctMae must be <= 25.0 ms", gctMae <= 25.0)
            }
        }

        val handheldFile = File(archiveDir, "2026-11-30_180637.phone_raw.csv.gz")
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

        val suppressedBases = listOf(
            "2026-11-22_081402",
            "2026-11-23_093732",
            "2026-11-23_171814",
            "2026-11-23_182416",
            "2026-11-25_223826",
            "2026-11-26_202109",
            "2026-11-27_060307",
            "2026-11-28_090621",
            "2026-11-28_114905",
            "2026-11-29_092819",
            "2026-11-30_060556",
            "2026-12-01_060535",
            "2026-12-01_155709",
            "2026-12-01_161214"
        )
        for (base in suppressedBases) {
            val f = File(archiveDir, "$base.phone_raw.csv.gz")
            if (!f.exists()) continue
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            assertEquals("$base must emit 0 phone VO samples", 0, res.scorecard.phoneVoSampleCount)
            assertEquals("$base must emit 0 phone GCT samples", 0, res.scorecard.phoneGctSampleCount)
        }
    }

    // REQ-FIL-073.4 / TST-FIL-073.3: Archived Pixel 10 corpus calibration
    @Test
    @Tst("TST-FIL-073.3")
    fun replay_corpus_handheldRearHipFrontHipAndNonRunningCalibration_tstFil073_3() {
        val extra = listOf(File("/home/rainer/.gemini/antigravity/brain/47283ee1-6dec-4264-a396-6ef3f1fa5ade/scratch/corpus"))
        findCorpusFile("2026-11-30_180637", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            println("ATT-9968_180637: HH=${"%.1f".format(Locale.US, hhPct)}% WH=${"%.1f".format(Locale.US, whPct)}% tr=${res.scorecard.carriageTransitionCount} vo=${res.scorecard.phoneVoSampleCount} gct=${res.scorecard.phoneGctSampleCount}")
            assertTrue("2026-11-30_180637 RUN_HANDHELD must be >= 80% (got $hhPct%)", hhPct >= 80.0)
            assertTrue("2026-11-30_180637 RUN_WAIST_HIP must be < 5% (got $whPct%)", whPct < 5.0)
            assertTrue("2026-11-30_180637 false phone VO must drop > 85% from 594 s (< 89, got ${res.scorecard.phoneVoSampleCount})", res.scorecard.phoneVoSampleCount < 89)
            assertTrue("2026-11-30_180637 false phone GCT must drop > 85% from 594 s (< 89, got ${res.scorecard.phoneGctSampleCount})", res.scorecard.phoneGctSampleCount < 89)
        }
        findCorpusFile("2026-12-02_190618", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            println("ATT-9968_190618: WH=${"%.1f".format(Locale.US, whPct)}% HH=${"%.1f".format(Locale.US, hhPct)}% tr=${res.scorecard.carriageTransitionCount}")
            assertTrue("2026-12-02_190618 RUN_WAIST_HIP must be >= 90% (got $whPct%)", whPct >= 90.0)
            assertTrue("2026-12-02_190618 RUN_HANDHELD must be < 5% (got $hhPct%)", hhPct < 5.0)
        }
        findCorpusFile("2026-11-26_162202", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val whPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_WAIST_HIP] ?: 0.0
            val hhPct = res.scorecard.carriageModeDistributionPct[PhoneCarriageMode.RUN_HANDHELD] ?: 0.0
            println("ATT-9968_162202: WH=${"%.1f".format(Locale.US, whPct)}% HH=${"%.1f".format(Locale.US, hhPct)}% tr=${res.scorecard.carriageTransitionCount}")
            assertTrue("2026-11-26_162202 RUN_WAIST_HIP must be >= 90% (got $whPct%)", whPct >= 90.0)
            assertTrue("2026-11-26_162202 RUN_HANDHELD must be < 3% (got $hhPct%)", hhPct < 3.0)
        }
        findCorpusFile("2026-12-02_060348", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            println("ATT-9968_060348: dom=${res.scorecard.dominantCarriageMode} pct=${"%.1f".format(Locale.US, res.scorecard.dominantCarriagePct)}% vo=${res.scorecard.phoneVoSampleCount} gct=${res.scorecard.phoneGctSampleCount}")
            assertEquals("2026-12-02_060348 must preserve dominant BIKE_FRONT_POCKET", PhoneCarriageMode.BIKE_FRONT_POCKET, res.scorecard.dominantCarriageMode)
            assertEquals("2026-12-02_060348 must emit 0 false phone VO", 0, res.scorecard.phoneVoSampleCount)
            assertEquals("2026-12-02_060348 must emit 0 false phone GCT", 0, res.scorecard.phoneGctSampleCount)
        }
    }

    @Test
    @Tst("TST-FIL-074.3")
    fun replay_corpus_shadowedRearHipAndArchivedSessions_tstFil074_3() {
        val extra = listOf(File("/home/rainer/.gemini/antigravity/brain/47283ee1-6dec-4264-a396-6ef3f1fa5ade/scratch/corpus"))
        findCorpusFile("2026-12-02_190618", extra)?.let { f ->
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
        findCorpusFile("2026-11-30_180637", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val deltas = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
            val j45 = deltas.count { it > 4.5 }
            println("ATT-10010_180637: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} j45=$j45")
            assertEquals("2026-11-30_180637 must have 0 jumps > 4.5 m", 0, j45)
            assertTrue("2026-11-30_180637 dist must be within +/-2.5% of 5334.2 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5200.0..5468.0)
        }
        findCorpusFile("2026-12-02_060348", extra)?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10010_060348: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("2026-12-02_060348 max 1s jump must be <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
        for (walkBase in listOf("2026-11-23_093732", "2026-11-23_171814", "2026-11-23_182416")) {
            findCorpusFile(walkBase, extra)?.let { f ->
                val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
                val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
                println("ATT-10010_$walkBase: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
                assertTrue("$walkBase walk max 1s jump must be <= 3.0 m (was $maxJ)", maxJ <= 3.0)
            }
        }
        for (bikeBase in listOf("2026-11-26_202109", "2026-11-28_090621", "2026-11-28_114905")) {
            findCorpusFile(bikeBase, extra)?.let { f ->
                val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
                val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
                println("ATT-10010_$bikeBase: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
                assertTrue("$bikeBase non-wheel bike max 1s jump must be <= 9.0 m (was $maxJ)", maxJ <= 9.0)
            }
        }
    }

    // REQ-FIL-077.3 / TST-FIL-077.3: Conditional archived Pixel 10 ground-truth verification for ATT-10293
    @Test
    @Tst("TST-FIL-077.3")
    fun replay_archivedRauskommen8AndIndoorMultiStopErrands_passGroundTruthWithoutFreezeOrInflation_tstFil077_3() {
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
                            abs(sl) < 25.0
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

    // REQ-FIL-078.3 / TST-FIL-078.3: Conditional archived Pixel 10 verification for ATT-10294
    @Test
    @Tst("TST-FIL-078.3")
    fun replay_archivedRauskommen8LiveEkfAndIndoorMultiStopErrands_noStallNoSnapNoIndoorRegression_tstFil078_3() {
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

    // REQ-FIL-079.1..3 / TST-FIL-079.3: Conditional paired Pixel 10 + Polar H10 benchmark on 2026-12-07_173436
    @Test
    @Tst("TST-FIL-079.3")
    fun replay_corpus_pairedRauskommen8PhoneVsPolarH10_tstFil079_3() {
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
            val voMae = voPairs.map { abs(it.first - it.second) }.average()
            val mX = voPairs.map { it.first }.average()
            val mY = voPairs.map { it.second }.average()
            val voR = OfflineTelemetryReplayHarness.pearsonCorrelation(voPairs.map { it.first }, voPairs.map { it.second })
            val gctBias = gctPairs.map { it.first - it.second }.average()
            val gctMae = gctPairs.map { abs(it.first - it.second) }.average()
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
            assertTrue("|GCT bias|=${gctBias}ms must be <= 3.0 ms", abs(gctBias) <= 3.0)
            assertTrue("|VO bias|=${voBias}cm must be <= 0.60 cm", abs(voBias) <= 0.60)
            assertTrue("VO MAE=${voMae}cm must be <= 0.80 cm", voMae <= 0.80)
            assertTrue("VO Pearson r=$voR must be >= 0.80", voR >= 0.80)
        }
    }

    // REQ-FIL-080.3 / TST-FIL-080.3: Archived corpus GCT balance & off-center/handheld suppression
    @Test
    @Tst("TST-FIL-080.3")
    fun replay_corpus_pairedRauskommen8AndCorpusGctBalance_tstFil080_3() {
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
            val mae = pairs.map { abs(it.first - it.second) }.average()
            val pearsonR = OfflineTelemetryReplayHarness.pearsonCorrelation(pairs.map { it.first }, pairs.map { it.second })
            println(
                "ATT-10360_RAUSKOMMEN8_GCTB: cov=${"%.1f".format(Locale.US, covPct)}% (${pubRows.size}/${whRunning.size}) " +
                    "bins=${pairs.size} phone=${"%.2f".format(Locale.US, meanPh)}% polar=${"%.2f".format(Locale.US, meanPo)}% " +
                    "bias=${"%.2f".format(Locale.US, bias)}% mae=${"%.2f".format(Locale.US, mae)}% r=${"%.3f".format(Locale.US, pearsonR)}"
            )
            assertTrue("#8 published coverage $covPct% must be >= 50%", covPct >= 50.0)
            assertTrue("#8 |bias|=${bias}% must be <= 1.0%", abs(bias) <= 1.0)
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
            r.channel == RawTelemetryChannel.ACC &&
                r.axMg != null && r.ayMg != null && r.azMg != null &&
                (h10DeviceIds.isEmpty() || r.deviceId.isEmpty() || r.deviceId in h10DeviceIds)
        }
        if (samples.isEmpty()) return emptyMap()
        val n = samples.size
        val aUp = DoubleArray(n); val aLat = DoubleArray(n); val tsMs = DoubleArray(n)
        val alpha = 1.0 - exp(-2.0 * PI * 0.25 * 0.005)
        var gx = samples[0].axMg!! * 0.00980665; var gy = samples[0].ayMg!! * 0.00980665; var gz = samples[0].azMg!! * 0.00980665
        for (i in 0 until n) {
            val s = samples[i]
            tsMs[i] = (s.elapsedMs - firstMs).toDouble()
            val ax = s.axMg!! * 0.00980665; val ay = s.ayMg!! * 0.00980665; val az = s.azMg!! * 0.00980665
            gx += alpha * (ax - gx); gy += alpha * (ay - gy); gz += alpha * (az - gz)
            val gn = sqrt(gx * gx + gy * gy + gz * gz)
            aUp[i] = (ax * gx + ay * gy + az * gz) / gn - gn
            aLat[i] = ay - gy
        }
        val kH = tan(PI * 1.2 / 200.0); val kH2 = kH * kH; val nH = 1.0 / (1.0 + sqrt(2.0) * kH + kH2)
        val kL = tan(PI * 4.0 / 200.0); val kL2 = kL * kL; val nL = 1.0 / (1.0 + sqrt(2.0) * kL + kL2)
        var hz1 = 0.0; var hz2 = 0.0; var lz1 = 0.0; var lz2 = 0.0
        val bp = DoubleArray(n); val sm = DoubleArray(n)
        for (i in 0 until n) {
            val x = aUp[i]
            val yh = nH * x + hz1; hz1 = -2.0 * nH * x - 2.0 * (kH2 - 1.0) * nH * yh + hz2; hz2 = nH * x - (1.0 - sqrt(2.0) * kH + kH2) * nH * yh
            val b0l = kL2 * nL
            val yl = b0l * yh + lz1; lz1 = 2.0 * b0l * yh - 2.0 * (kL2 - 1.0) * nL * yl + lz2; lz2 = b0l * yh - (1.0 - sqrt(2.0) * kL + kL2) * nL * yl
            bp[i] = yl
            sm[i] = if (i < 2) x else 0.25 * aUp[i - 2] + 0.5 * aUp[i - 1] + 0.25 * x
        }
        val peaks = ArrayList<Int>()
        var env = 0.0; var lastPk = -1000.0
        for (i in 2 until n - 1) {
            env = max(abs(bp[i]), env * 0.9975)
            if (bp[i - 1] >= bp[i - 2] && bp[i - 1] > bp[i] && bp[i - 1] >= max(1.2, 0.35 * env)) {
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

    // REQ-FIL-081 / TST-FIL-081.3: Conditional real Tübinger Weihnachtsmarkt & #31/#47 corpus bounds
    @Test
    @Tst("TST-FIL-081.3")
    fun replay_corpus_stationaryGnssOutageWeihnachtsmarktAndBounds_tstFil081_3() {
        val weihnachtsmarktCandidates = listOf(
            File("/home/rainer/.gemini/antigravity/brain/d425e6c5-760c-460f-b655-1fbf304c655f/scratch/2026-12-11_164256.phone_raw.csv.gz"),
            File(archiveDir, "2026-12-11_164256.phone_raw.csv.gz")
        )
        weihnachtsmarktCandidates.firstOrNull { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(
                ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false))
            )
            val workoutEndSec = 16_040L
            var statDistWorkout = 0.0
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
            assertTrue("2026-12-11_164256 combined 3-outage STATIONARY distance must be < 50 m (was $outageStatDist m)", outageStatDist < 50.0)
            assertTrue("2026-12-11_164256 Outage 2 (21.5 min indoor) total distance must remain < 50 m (was $outage2Dist m)", outage2Dist < 50.0)
            assertTrue("2026-12-11_164256 Outage 2 (21.5 min) STATIONARY distance must be < 5.0 m (was $outage2StatDist m)", outage2StatDist < 5.0)
            assertTrue(
                "2026-12-11_164256 workout total distance (0..16040s) must not exceed polyline ($polylineRefM m) by > 15% (<= $maxAllowedTotalM m, was $workoutTotalDist m)",
                workoutTotalDist <= maxAllowedTotalM
            )
        }

        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val deltas = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }
            val j45 = deltas.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10463_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("2026-12-02_190618 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("2026-12-02_190618 speed integral must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("2026-12-02_190618 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(archiveDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10463_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("2026-12-02_060348 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-082 / TST-FIL-082.3 (ATT-10462): Tübinger Weihnachtsmarkt GNSS chord heading accuracy & #31/#47 bounds
    @Test
    @Tst("TST-FIL-082.3")
    fun replay_corpus_impactGatedWeihnachtsmarktHeadingAndBounds_tstFil082_3() {
        val weihnachtsmarktCandidates = listOf(
            File("/home/rainer/.gemini/antigravity/brain/d425e6c5-760c-460f-b655-1fbf304c655f/scratch/2026-12-11_164256.phone_raw.csv.gz"),
            File(archiveDir, "2026-12-11_164256.phone_raw.csv.gz")
        )
        weihnachtsmarktCandidates.firstOrNull { it.isFile }?.let { rawFile ->
            val session = PhoneRawTelemetryReader.readAll(rawFile)
            val est = ImpactGatedAttitudeEstimator()
            val rotVec = FloatArray(4)
            var lastGyroNs = Long.MIN_VALUE
            var cumPsi = 0.0
            val psiBySecDeg = HashMap<Int, Double>(20_000)

            data class GnssPt(val tSec: Double, val lat: Double, val lon: Double, val acc: Double)
            val gnssBySec = TreeMap<Int, GnssPt>()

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
                            gnssBySec[round(tSec).toInt()] = GnssPt(tSec, r.v0, r.v1, acc)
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
                    path += hypot(ec - ep, nc - np); ep = ec; np = nc
                }
                if (ok && clean[j].tSec - ti >= 8.0) {
                    val net = hypot(ep - ei, np - ni)
                    if (net >= 5.0 && path > 0.0 && (net / path) >= 0.90) {
                        val s0 = round(ti).toInt()
                        val s1 = round(clean[j].tSec).toInt()
                        var sumPsi = 0.0; var cntPsi = 0
                        for (s in s0..s1) {
                            psiBySecDeg[s]?.let { sumPsi += it; cntPsi++ }
                        }
                        if (cntPsi > 0) {
                            chords.add(
                                Chord(
                                    0.5 * (ti + clean[j].tSec),
                                    Math.toDegrees(atan2(np - ni, ep - ei)),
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
                        val diff = abs(dtC - horizonSec)
                        if (diff < bdt) { bdt = diff; best = chords[m] }
                        if (dtC > horizonSec + 15.0) break
                    }
                    if (best != null && bdt <= 10.0) {
                        errs.add(abs(wrapDeg((best.estDeg - chords[k].estDeg) - wrapDeg(best.gnssDeg - chords[k].gnssDeg))))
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
            assertTrue("AC #1 global drift must be <= 2.5 deg/min (was $globalDriftDegPerMin)", abs(globalDriftDegPerMin) <= 2.5)
        }

        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val j45 = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10462_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("ATT-10462 #47 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("ATT-10462 #47 spdSum must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("ATT-10462 #47 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(archiveDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10462_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("ATT-10462 #31 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-083 / TST-FIL-083.3 (ATT-10461): Conditional Tübinger Weihnachtsmarkt AC #1-#3 & #31/#47 bounds
    @Test
    @Tst("TST-FIL-083.3")
    fun replay_corpus_weihnachtsmarktPocketWalkingPdrAndBounds_tstFil083_3() {
        File(archiveDir, "2026-12-11_164256.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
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

        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val j45 = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.count { it > 4.5 }
            val spdSum = res.series.sumOf { it.ekfSpeedMps }
            println("ATT-10461_47: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} spdSum=${"%.1f".format(Locale.US, spdSum)} j45=$j45")
            assertTrue("ATT-10461 #47 dist must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM})", res.scorecard.ekfTotalDistanceM in 5203.0..5416.0)
            assertTrue("ATT-10461 #47 spdSum must stay in 5203..5416 m (was $spdSum)", spdSum in 5203.0..5416.0)
            assertEquals("ATT-10461 #47 must have 0 jumps > 4.5 m", 0, j45)
        }
        File(archiveDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f, config = ReplayConfig(enableErtsSmoothing = false)))
            val maxJ = res.series.zipWithNext { a, b -> b.ekfDistanceM - a.ekfDistanceM }.maxOrNull() ?: 0.0
            println("ATT-10461_31: dist=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} maxJ=${"%.2f".format(Locale.US, maxJ)}")
            assertTrue("ATT-10461 #31 max 1s jump must stay <= 8.5 m (was $maxJ)", maxJ <= 8.5)
        }
    }

    // REQ-FIL-059.6 / REQ-FIL-059.7 / TST-FIL-059.7 (ATT-10469): Conditional real Pixel 10 2026-12-12_083338 & 2026-12-11_164256
    @Tst("TST-FIL-059.7")
    @Test
    fun replay_corpus_sensorFreeCycling20261212AndWalkToCar20261211_tstFil059_7() {
        File(archiveDir, "2026-12-12_083338.phone_raw.csv.gz").takeIf { it.isFile }?.let { cyclingFile ->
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
        File(archiveDir, "2026-12-11_164256.phone_raw.csv.gz").takeIf { it.isFile }?.let { walkToCarFile ->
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

    // REQ-FIL-085.4 / TST-FIL-085.4 (ATT-10481): Conditional 2026-12-12_135458 + archived 2026-12-07_173436, #47, #31 corpus bounds
    @Tst("TST-FIL-085.4")
    @Test
    fun replay_corpus_forestCanopyDopplerShortfallAndBounds_tstFil085_4() {
        File(archiveDir, "2026-12-12_135458.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            assertTrue("2026-12-12_135458 ERTS distance must land in 8800..9150 m (was $ertsDist m)", ertsDist in 8_800.0..9_150.0)
        }
        File(archiveDir, "2026-12-07_173436.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            val maxLiveSpd = res.series.maxOf { it.ekfSpeedMps }
            println("ATT-10481_173436: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)} maxLiveV=${"%.2f".format(Locale.US, maxLiveSpd)}")
            assertTrue("2026-12-07_173436 ERTS distance must stay in 7156..7656 m (was $ertsDist m)", ertsDist in 7_156.0..7_656.0)
            assertTrue("2026-12-07_173436 live max speed must stay bounded <= 3.6 m/s (was $maxLiveSpd m/s)", maxLiveSpd <= 3.6)
        }
        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10481_47: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#47 ERTS distance must land in 5060..5560 m (was $ertsDist m)", ertsDist in 5_060.0..5_560.0)
            assertTrue("#47 live distance must stay in 5203..5416 m (was ${res.scorecard.ekfTotalDistanceM} m)", res.scorecard.ekfTotalDistanceM in 5_203.0..5_416.0)
        }
        File(archiveDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10481_31: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#31 wheel-sensor ERTS distance must stay in 1767..2067 m (was $ertsDist m)", ertsDist in 1_767.0..2_067.0)
        }
    }

    // REQ-FIL-087.3 / TST-FIL-087.3 (ATT-10480): Conditional paired Pixel 10 + Polar H10 hilly captures
    @Tst("TST-FIL-087.3")
    @Test
    fun replay_corpus_pairedHillyRunsJosefshuetteRauskommenAndFrontBelt_tstFil087_3() {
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

        // #9 Josefshütte front hip pocket (2026-12-09_195501)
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
            val mae9 = paired9.map { abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_9 = OfflineTelemetryReplayHarness.pearsonCorrelation(paired9.map { it.phoneGctMs!! }, paired9.map { it.h10GctMs!! })
            val voR9 = OfflineTelemetryReplayHarness.pearsonCorrelation(voPairs9.map { it.phoneVoCm!! }, voPairs9.map { it.h10VoCm!! })
            val active9 = paired9.filter { it.ekfSpeedMps >= 1.2 && slp9.containsKey(it.elapsedSec) }
            val rV9 = OfflineTelemetryReplayHarness.pearsonCorrelation(active9.map { it.phoneGctMs!! }, active9.map { it.ekfSpeedMps })
            val rSlp9 = OfflineTelemetryReplayHarness.pearsonCorrelation(active9.map { it.phoneGctMs!! }, active9.map { slp9[it.elapsedSec]!! })
            println(
                "ATT-10480_JOSEFSHUETTE9: n=${paired9.size} phone=${"%.1f".format(Locale.US, paired9.map { it.phoneGctMs!! }.average())}ms " +
                    "h10=${"%.1f".format(Locale.US, paired9.map { it.h10GctMs!! }.average())}ms " +
                    "bias=${"%.2f".format(Locale.US, bias9)}ms mae=${"%.2f".format(Locale.US, mae9)}ms " +
                    "rH10=${"%.3f".format(Locale.US, rH10_9)} rV=${"%.3f".format(Locale.US, rV9)} " +
                    "rSlp=${"%.3f".format(Locale.US, rSlp9)} voR=${"%.3f".format(Locale.US, voR9)} leaks=$leaks9"
            )
            assertTrue("#9 |GCT bias|=$bias9 must be <= 8.0 ms", abs(bias9) <= 8.0)
            assertTrue("#9 GCT MAE=$mae9 must be <= 15.0 ms", mae9 <= 15.0)
            assertTrue("#9 r(Phone, H10)=$rH10_9 must be >= 0.55", rH10_9 >= 0.55)
            assertTrue("#9 r(GCT, speed)=$rV9 must be < -0.10", rV9 < -0.10)
            assertTrue("#9 r(GCT, slope)=$rSlp9 must be >= 0.0", rSlp9 >= 0.0)
            assertTrue("#9 VO r=$voR9 must stay >= 0.85", voR9 >= 0.85)
        }

        // #8 Rauskommen rear hip pocket (2026-12-07_173436)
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
            val mae8 = paired8.map { abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_8 = OfflineTelemetryReplayHarness.pearsonCorrelation(paired8.map { it.phoneGctMs!! }, paired8.map { it.h10GctMs!! })
            val active8 = paired8.filter { it.ekfSpeedMps >= 1.2 && slp8.containsKey(it.elapsedSec) }
            val rV8 = OfflineTelemetryReplayHarness.pearsonCorrelation(active8.map { it.phoneGctMs!! }, active8.map { it.ekfSpeedMps })
            val rSlp8 = OfflineTelemetryReplayHarness.pearsonCorrelation(active8.map { it.phoneGctMs!! }, active8.map { slp8[it.elapsedSec]!! })
            println(
                "ATT-10480_RAUSKOMMEN8: n=${paired8.size} bias=${"%.2f".format(Locale.US, bias8)}ms " +
                    "mae=${"%.2f".format(Locale.US, mae8)}ms rH10=${"%.3f".format(Locale.US, rH10_8)} " +
                    "rV=${"%.3f".format(Locale.US, rV8)} rSlp=${"%.3f".format(Locale.US, rSlp8)}"
            )
            assertTrue("#8 |GCT bias|=$bias8 must stay <= 3.0 ms", abs(bias8) <= 3.0)
            assertTrue("#8 GCT MAE=$mae8 must be <= 8.0 ms", mae8 <= 8.0)
            assertTrue("#8 r(Phone, H10)=$rH10_8 must be >= 0.55", rH10_8 >= 0.55)
            assertTrue("#8 r(GCT, speed)=$rV8 must be < -0.05", rV8 < -0.05)
        }

        // #55 Salomon front waist belt (2026-11-26_162202)
        val p55 = File(archiveDir, "2026-11-26_162202.phone_raw.csv.gz")
        val csv55 = File(dropboxWorkoutsDir, "CSV/2026-11-26_162202.csv")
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
            val mae55 = paired55.map { abs(it.phoneGctMs!! - gtGct55[it.elapsedSec]!!) }.average()
            val mean55 = paired55.map { it.phoneGctMs!! }.average()
            val active55 = paired55.filter { it.ekfSpeedMps >= 1.2 && slp55.containsKey(it.elapsedSec) }
            val rV55 = OfflineTelemetryReplayHarness.pearsonCorrelation(active55.map { it.phoneGctMs!! }, active55.map { it.ekfSpeedMps })
            val rSlp55 = OfflineTelemetryReplayHarness.pearsonCorrelation(active55.map { it.phoneGctMs!! }, active55.map { slp55[it.elapsedSec]!! })
            println(
                "ATT-10480_FRONTBELT55: n=${paired55.size} mean=${"%.1f".format(Locale.US, mean55)}ms " +
                    "bias=${"%.2f".format(Locale.US, bias55)}ms mae=${"%.2f".format(Locale.US, mae55)}ms " +
                    "rV=${"%.3f".format(Locale.US, rV55)} rSlp=${"%.3f".format(Locale.US, rSlp55)}"
            )
            assertTrue("#55 |GCT bias|=$bias55 must stay <= 15.0 ms", abs(bias55) <= 15.0)
            assertTrue("#55 GCT MAE=$mae55 must stay <= 25.0 ms", mae55 <= 25.0)
            assertTrue("#55 mean GCT=$mean55 must stay in 235..270 ms", mean55 in 235.0..270.0)
            assertTrue("#55 r(GCT, speed)=$rV55 must be < 0.0", rV55 < 0.0)
            assertTrue("#55 r(GCT, slope)=$rSlp55 must be > 0.0", rSlp55 > 0.0)
        }

        // Conditional 2026-12-12_135458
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
            val mae12 = paired12.map { abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val rH10_12 = OfflineTelemetryReplayHarness.pearsonCorrelation(paired12.map { it.phoneGctMs!! }, paired12.map { it.h10GctMs!! })
            val voR12 = OfflineTelemetryReplayHarness.pearsonCorrelation(voPairs12.map { it.phoneVoCm!! }, voPairs12.map { it.h10VoCm!! })
            val active12 = paired12.filter { it.ekfSpeedMps >= 1.2 && slp12.containsKey(it.elapsedSec) }
            val rV12 = OfflineTelemetryReplayHarness.pearsonCorrelation(active12.map { it.phoneGctMs!! }, active12.map { it.ekfSpeedMps })
            val rSlp12 = OfflineTelemetryReplayHarness.pearsonCorrelation(active12.map { it.phoneGctMs!! }, active12.map { slp12[it.elapsedSec]!! })
            println(
                "ATT-10480_20261212: n=${paired12.size} phoneMean=${"%.1f".format(Locale.US, phoneMean12)}ms " +
                    "h10Mean=${"%.1f".format(Locale.US, h10Mean12)}ms bias=${"%.2f".format(Locale.US, bias12)}ms " +
                    "mae=${"%.2f".format(Locale.US, mae12)}ms rH10=${"%.3f".format(Locale.US, rH10_12)} " +
                    "rV=${"%.3f".format(Locale.US, rV12)} rSlp=${"%.3f".format(Locale.US, rSlp12)} " +
                    "voR=${"%.3f".format(Locale.US, voR12)} leaks=$leaks12"
            )
            assertEquals("Zero nonWaistLeaks on 2026-12-12_135458", 0, leaks12)
            assertTrue("2026-12-12_135458 phoneMean=$phoneMean12 must be in 235..280 ms", phoneMean12 in 235.0..280.0)
            assertTrue("2026-12-12_135458 |GCT bias|=$bias12 must be <= 10.0 ms", abs(bias12) <= 10.0)
            assertTrue("2026-12-12_135458 GCT MAE=$mae12 must be <= 12.0 ms", mae12 <= 12.0)
            assertTrue("2026-12-12_135458 VO r=$voR12 must stay >= 0.85", voR12 >= 0.85)
            assertTrue("2026-12-12_135458 r(GCT, speed)=$rV12 must be < 0.0", rV12 < 0.0)
            assertTrue("2026-12-12_135458 r(GCT, slope)=$rSlp12 must be > 0.0", rSlp12 > 0.0)
            assertTrue("2026-12-12_135458 r(Phone, H10)=$rH10_12 must be >= 0.55", rH10_12 >= 0.55)
        }

        // ATT-10627: Conditional held-out 2026-12-14_164520 & primary 2026-12-16_182445 front-belt runs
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
            val gctMaeS = gctS.map { abs(it.phoneGctMs!! - it.h10GctMs!!) }.average()
            val gctRS = OfflineTelemetryReplayHarness.pearsonCorrelation(gctS.map { it.phoneGctMs!! }, gctS.map { it.h10GctMs!! })
            val voBiasS = voS.map { it.phoneVoCm!! - it.h10VoCm!! }.average()
            val voMaeS = voS.map { abs(it.phoneVoCm!! - it.h10VoCm!!) }.average()
            val voRS = OfflineTelemetryReplayHarness.pearsonCorrelation(voS.map { it.phoneVoCm!! }, voS.map { it.h10VoCm!! })
            val activeS = gctS.filter { it.ekfSpeedMps >= 1.2 && slpS.containsKey(it.elapsedSec) }
            val rVS = OfflineTelemetryReplayHarness.pearsonCorrelation(activeS.map { it.phoneGctMs!! }, activeS.map { it.ekfSpeedMps })
            val rSlpS = OfflineTelemetryReplayHarness.pearsonCorrelation(activeS.map { it.phoneGctMs!! }, activeS.map { slpS[it.elapsedSec]!! })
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
            assertTrue("$sessName |GCT bias|=$gctBiasS must be <= 5.0 ms", abs(gctBiasS) <= 5.0)
            assertTrue("$sessName |VO bias|=$voBiasS must be <= 0.40 cm", abs(voBiasS) <= 0.40)
            assertTrue("$sessName VO MAE=$voMaeS must be <= 0.55 cm", voMaeS <= 0.55)
            assertTrue("$sessName VO r=$voRS must be >= 0.89", voRS >= 0.89)
            assertTrue("$sessName r(GCT, speed)=$rVS must be < -0.25", rVS < -0.25)
            assertTrue("$sessName r(GCT, slope)=$rSlpS must be > +0.20", rSlpS > +0.20)
        }
    }

    // REQ-FIL-089.3 / TST-FIL-089.3: Conditional archived front waist-belt paired Polar H10 + suppression corpus
    @Test
    @Tst("TST-FIL-089.3")
    fun replay_corpus_frontWaistBeltPairedPolarH10AndSuppression_tstFil089_3() {
        val corpusDirs = listOf(archiveDir, File("/tmp/att10627_corpus"))
        fun resolveFile(filename: String): File? = corpusDirs.map { File(it, filename) }.firstOrNull { it.isFile }

        fun verifyPairedFrontBelt(
            base: String, minCovPct: Double, maxMaePct: Double?,
            zeroEmissionWindowsSec: List<Pair<String, LongRange>> = emptyList()
        ) {
            val phoneFile = resolveFile("$base.phone_raw.csv.gz") ?: return
            val polarFile = resolveFile("$base.polar_raw.csv.gz") ?: return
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
            val mae = pairs.map { abs(it.first - it.second) }.average()
            println(
                "ATT-10621_${base}_GCTB: cov=${"%.1f".format(Locale.US, covPct)}% (${pubRows.size}/${whRunning.size}) " +
                    "bins=${pairs.size} phone=${"%.2f".format(Locale.US, meanPh)}% polar=${"%.2f".format(Locale.US, meanPo)}% " +
                    "bias=${"%.2f".format(Locale.US, bias)}% mae=${"%.2f".format(Locale.US, mae)}% leaks=$leaks"
            )
            assertTrue("$base coverage $covPct% must be >= $minCovPct%", covPct >= minCovPct)
            assertTrue("$base |bias|=$bias% must be <= 1.0%", abs(bias) <= 1.0)
            if (maxMaePct != null) {
                assertTrue("$base MAE=$mae% must be <= $maxMaePct%", mae <= maxMaePct)
            }
        }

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

    // REQ-FIL-090.3 / TST-FIL-090.3 (ATT-10566): Conditional archived Pixel 10 forest runs & #47
    @Tst("TST-FIL-090.3")
    @Test
    fun replay_corpus_strideBeatYawAntiAliasingAndCanopyBridged_tstFil090_3() {
        File(archiveDir, "2026-12-12_135458.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_135458: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("2026-12-12_135458 ERTS distance must land in 8800..9150 m (was $ertsDist m)", ertsDist in 8_800.0..9_150.0)
        }
        File(archiveDir, "2026-12-14_164520.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_164520: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("2026-12-14_164520 ERTS distance must land in 8600..9300 m (was $ertsDist m)", ertsDist in 8_600.0..9_300.0)
        }
        File(archiveDir, "2026-12-02_190618.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val ertsDist = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10566_47: live=${"%.1f".format(Locale.US, res.scorecard.ekfTotalDistanceM)} erts=${"%.1f".format(Locale.US, ertsDist)}")
            assertTrue("#47 ERTS distance must land in 5060..5560 m (was $ertsDist m)", ertsDist in 5_060.0..5_560.0)
        }
    }

    // REQ-FIL-091.4 / TST-FIL-091.4: Conditional archived cycling corpus #31 & #38 regression bounds
    @Tst("TST-FIL-091.4")
    @Test
    fun replay_corpus_archivedCyclingBounds_tstFil091_4() {
        File(archiveDir, "2026-12-02_060348.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val liveM = res.scorecard.ekfTotalDistanceM
            val ertsM = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10630_31: live=${"%.1f".format(Locale.US, liveM)} erts=${"%.1f".format(Locale.US, ertsM)}")
            assertTrue("#31 live EKF distance must stay in 1767..2067 m (was $liveM m)", liveM in 1_767.0..2_067.0)
            assertTrue("#31 ERTS distance must stay in 1767..2067 m (was $ertsM m)", ertsM in 1_767.0..2_067.0)
        }
        File(archiveDir, "2026-12-14_060603.phone_raw.csv.gz").takeIf { it.isFile }?.let { f ->
            val res = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
            val liveM = res.scorecard.ekfTotalDistanceM
            val ertsM = res.scorecard.ertsTotalDistanceM ?: 0.0
            println("ATT-10630_38: live=${"%.1f".format(Locale.US, liveM)} erts=${"%.1f".format(Locale.US, ertsM)}")
            assertTrue("#38 live EKF distance must stay finite & in cycling bounds (was $liveM m)", liveM.isFinite() && liveM in 1_750.0..2_050.0)
            assertTrue("#38 ERTS distance must stay finite & in cycling bounds (was $ertsM m)", ertsM.isFinite() && ertsM in 1_750.0..2_050.0)
        }
    }

    // REQ-FIL-093.4 / TST-FIL-093.4: Conditional archived handlebar corpus #31, #38 & 2026-12-18_060947 altitude closure
    @Tst("TST-FIL-093.4")
    @Test
    fun replay_corpus_archivedBakeryRideNonRegression_tstFil093_4() {
        val corpusBounds = listOf(
            "2026-12-02_060348.phone_raw.csv.gz" to 6.0,
            "2026-12-14_060603.phone_raw.csv.gz" to 3.5,
            "2026-12-18_060947.phone_raw.csv.gz" to 2.5
        )
        for ((fname, maxLoopDriftM) in corpusBounds) {
            File(archiveDir, fname).takeIf { it.isFile }?.let { f ->
                val cRes = OfflineTelemetryReplayHarness.replay(ReplayInputs(phoneRawFile = f))
                val cErtsAlts = cRes.series.mapNotNull { it.ertsAltitudeM }
                assertTrue("$fname ERTS altitudes must be non-empty & finite", cErtsAlts.isNotEmpty() && cErtsAlts.all { it.isFinite() })
                val cDrift = abs(cErtsAlts.last() - cErtsAlts.first())
                println("ATT-10705_CORPUS_$fname: ertsLoopDrift=${"%.2f".format(Locale.US, cDrift)}m")
                assertTrue("$fname ERTS loop drift <= $maxLoopDriftM m (was $cDrift m)", cDrift <= maxLoopDriftM)
            }
        }
    }
}
