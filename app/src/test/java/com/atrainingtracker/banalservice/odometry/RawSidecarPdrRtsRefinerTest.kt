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

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawMetadata
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class RawSidecarPdrRtsRefinerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun writeSidecarGz(rows: List<PhoneRawTelemetryRow>, file: File? = null): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            OutputStreamWriter(gz, StandardCharsets.UTF_8).use { w ->
                w.write(
                    PhoneRawMetadata(
                        schemaVersion = 1,
                        appVersion = "5.0.0-test",
                        deviceModel = "TestPhone",
                        sportId = 1L,
                        sessionStartTimeMs = rows.firstOrNull()?.epochMs ?: 1_700_000_000_000L
                    ).toHeaderLine()
                )
                w.write("\n")
                w.write(PhoneRawTelemetryRow.CSV_HEADER)
                w.write("\n")
                for (r in rows) {
                    w.write(r.toCsvLine())
                    w.write("\n")
                }
            }
        }
        val bytes = baos.toByteArray()
        file?.writeBytes(bytes)
        return bytes
    }

    private fun buildSyntheticPocketWalkSidecarAndSamples(
        baseEpochMs: Long = 1_765_000_000_000L,
        walk1Sec: Int = 60,
        standSec: Int = 60,
        outageWalkSec: Int = 50,
        walk2Sec: Int = 60,
        appendCarDriveTailSec: Int = 0,
        includeGyro: Boolean = true,
        includeRawGnss: Boolean = true,
        includeWheel: Boolean = false,
        addPauseGapSec: Int = 0,
        trueSpeedMps: Double = 1.20,
        headingRad: Double = 0.0 // 0 = East, PI/2 = North
    ): Pair<List<PhoneRawTelemetryRow>, List<RawOdometrySample>> {
        val g = PocketWalkingPdrEstimator.GRAVITY_MPS2
        val lat0 = 48.5200
        val lon0 = 9.0550
        val cosLat = cos(Math.toRadians(lat0))
        val rEarth = 6_371_000.0
        fun toLat(nM: Double) = lat0 + Math.toDegrees(nM / rEarth)
        fun toLon(eM: Double) = lon0 + Math.toDegrees(eM / (rEarth * cosLat))

        val totalWalkSec = walk1Sec + standSec + outageWalkSec + walk2Sec
        val totalSidecarSec = totalWalkSec + appendCarDriveTailSec
        val rawRows = ArrayList<PhoneRawTelemetryRow>(totalSidecarSec * 105)
        val samples = ArrayList<RawOdometrySample>(totalWalkSec + 1)

        var trueE = 0.0
        var trueN = 0.0
        var frozenOutageE = 0.0
        var frozenOutageN = 0.0
        var timeOffsetMs = 0L

        for (sec in 0..totalSidecarSec) {
            if (addPauseGapSec > 0 && sec == walk1Sec + standSec) {
                timeOffsetMs += addPauseGapSec * 1_000L
            }
            val inWalk1 = sec < walk1Sec
            val inStand = sec in walk1Sec until (walk1Sec + standSec)
            val inOutage = sec in (walk1Sec + standSec) until (walk1Sec + standSec + outageWalkSec)
            val inWalk2 = sec in (walk1Sec + standSec + outageWalkSec)..totalWalkSec
            val inCarTail = sec > totalWalkSec
            val isMoving = inWalk1 || inOutage || inWalk2

            // 50 Hz IMU ticks for this second
            for (k in 0 until 50) {
                val tMs = sec * 1_000L + timeOffsetMs + k * 20L
                val tNs = tMs * 1_000_000L
                val tSec = sec + k * 0.02
                if (isMoving) {
                    val stepOsc = 2.3 * sin(2.0 * PI * 1.65 * tSec)
                    rawRows.add(
                        PhoneRawTelemetryRow(
                            tNs, baseEpochMs + tMs, PhoneRawChannel.ACC,
                            0.12, 0.93 * g + 0.93 * stepOsc, 0.37 * g + 0.37 * stepOsc
                        )
                    )
                    if (includeGyro) {
                        rawRows.add(
                            PhoneRawTelemetryRow(
                                tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO,
                                2.1 * cos(2.0 * PI * 0.825 * tSec), 0.0, 0.0
                            )
                        )
                    }
                } else {
                    rawRows.add(
                        PhoneRawTelemetryRow(
                            tNs, baseEpochMs + tMs, PhoneRawChannel.ACC,
                            0.01, 0.94 * g, 0.34 * g
                        )
                    )
                    if (includeGyro) {
                        rawRows.add(
                            PhoneRawTelemetryRow(
                                tNs, baseEpochMs + tMs, PhoneRawChannel.GYRO,
                                0.005, 0.004, 0.003
                            )
                        )
                    }
                }
            }

            if (sec > 0) {
                when {
                    isMoving -> {
                        trueE += trueSpeedMps * cos(headingRad)
                        trueN += trueSpeedMps * sin(headingRad)
                    }
                    inCarTail -> {
                        trueE += 18.0
                    }
                }
            }
            if (sec == walk1Sec + standSec) {
                frozenOutageE = trueE
                frozenOutageN = trueN
            }

            val secWallMs = baseEpochMs + sec * 1_000L + timeOffsetMs
            val secNs = (sec * 1_000L + timeOffsetMs) * 1_000_000L

            if (includeWheel && sec % 2 == 0) {
                rawRows.add(PhoneRawTelemetryRow(secNs, secWallMs, PhoneRawChannel.WHEEL, 4.5, 0.05))
            }

            // Raw GNSS in sidecar: absent during outage, drifting 22 m during stand, multipath spike at sec == 30
            if (includeRawGnss && !inOutage) {
                val (gnssE, gnssN, acc) = when {
                    inStand -> Triple(
                        trueE + 22.0 * sin(2.0 * PI * sec / 14.0),
                        trueN + 18.0 * cos(2.0 * PI * sec / 17.0),
                        24.0
                    )
                    sec == 30 -> Triple(trueE + 32.0, trueN - 28.0, 12.0) // multipath outlier
                    else -> Triple(trueE, trueN, 4.5)
                }
                rawRows.add(
                    PhoneRawTelemetryRow(
                        secNs, secWallMs, PhoneRawChannel.GNSS,
                        toLat(gnssN), toLon(gnssE), 320.0,
                        if (inCarTail) 18.0 else if (isMoving) trueSpeedMps else 0.8,
                        ExtendedRtsOdometrySmoother.headingToBearingDeg(headingRad), acc
                    )
                )
            }

            // Persisted WorkoutSamples.db rows stop strictly at totalWalkSec (trimmed car tail excluded!)
            if (sec <= totalWalkSec) {
                // Deliberately populate frozen ATT Fused coords during outage (like 2026-12-11_164256.csv!)
                val dbE = if (inOutage) frozenOutageE else if (inStand) trueE + 18.0 * sin(sec * 0.5) else trueE
                val dbN = if (inOutage) frozenOutageN else trueN
                samples.add(
                    RawOdometrySample(
                        timestampMs = secWallMs,
                        latitude = toLat(dbN),
                        longitude = toLon(dbE),
                        speedMps = if (isMoving) trueSpeedMps else 0.4,
                        bearingDeg = ExtendedRtsOdometrySmoother.headingToBearingDeg(headingRad),
                        accuracyMeters = if (inOutage) 37.76 else if (inStand) 24.0 else 4.5,
                        carriageMode = if (inStand) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.WALKING_TRANSITION,
                        isPauseGap = addPauseGapSec > 0 && sec == walk1Sec + standSec
                    )
                )
            }
        }
        return rawRows to samples
    }

    @Test
    @Tst("TST-FIL-084.1")
    fun testTridiagonalHuberRtsSolverAndPauseDecoupling_tstFil084_1() {
        // 1. Cancellation-free Schur-complement SPD test: 10,000 standing epochs (wOdom = 1e4) + noisy GNSS (wG ~ 1e-5)
        val nStand = 10_000
        val standE = DoubleArray(nStand) { i -> 100.0 + 25.0 * sin(i * 0.13) }
        val standN = DoubleArray(nStand) { i -> 200.0 + 25.0 * cos(i * 0.17) }
        val standAcc = DoubleArray(nStand) { 25.0 }
        val standW = DoubleArray(nStand - 1) { 10_000.0 } // sigma = 0.01 m
        val standDe = DoubleArray(nStand - 1) { 0.0 }
        val standDn = DoubleArray(nStand - 1) { 0.0 }

        val t0 = System.nanoTime()
        val standRes = TridiagonalHuberRtsSolver.solve(standE, standN, standAcc, standW, standDe, standDn)
        val solveMs = (System.nanoTime() - t0) / 1e6
        assertNotNull("Solver must succeed on 10,000 hard-ZUPT standing epochs", standRes)
        var standDrift = 0.0
        var maxStandDevM = 0.0
        assertTrue(standRes!!.solvedMask[0])
        assertTrue(standRes.east[0].isFinite() && standRes.north[0].isFinite())
        for (i in 1 until nStand) {
            assertTrue(standRes.solvedMask[i])
            assertTrue(standRes.east[i].isFinite() && standRes.north[i].isFinite())
            standDrift += hypot(standRes.east[i] - standRes.east[i - 1], standRes.north[i] - standRes.north[i - 1])
            val dev = hypot(standRes.east[i] - standRes.east[0], standRes.north[i] - standRes.north[0])
            if (dev > maxStandDevM) maxStandDevM = dev
        }
        assertTrue("10,000-epoch hard ZUPT standing drift must be < 1.0 m (was $standDrift)", standDrift < 1.0)
        assertTrue("10,000-epoch max deviation from anchor must be < 0.5 m (was $maxStandDevM)", maxStandDevM < 0.5)
        assertTrue("10,000-epoch solve must not hang (< 5,000 ms sanity ceiling, was $solveMs ms)", solveMs < 5_000.0)

        // 2. Huber-IRLS outlier rejection + pause boundary block decoupling + len==1 + zero-GNSS block unrefinable
        // Layout: Block A [0..19] linear walk E=i*1.0 with 35m spike at i=10;
        //         Pause at 19->20 (wOdom[19]=0);
        //         Block B [20..20] len==1 with valid GNSS at (500, 600);
        //         Pause at 20->21 (wOdom[20]=0);
        //         Block C [21..25] zero-GNSS block -> MUST be solvedMask=false (never cross-pause or (0,0) teleport!);
        //         Pause at 25->26 (wOdom[25]=0);
        //         Block D [26..35] linear walk anchored at (1000, 1000) -> zero cross-pause pull from Block A!
        val n = 36
        val gE = DoubleArray(n) { Double.NaN }
        val gN = DoubleArray(n) { Double.NaN }
        val gAcc = DoubleArray(n) { Double.NaN }
        val w = DoubleArray(n - 1) { 1.0 / (0.22 * 0.22) }
        val de = DoubleArray(n - 1) { 1.0 }
        val dn = DoubleArray(n - 1) { 0.0 }

        for (i in 0..19) {
            gE[i] = i.toDouble() + if (i == 10) 35.0 else 0.0
            gN[i] = if (i == 10) -35.0 else 0.0
            gAcc[i] = 4.0
        }
        w[19] = 0.0
        gE[20] = 500.0; gN[20] = 600.0; gAcc[20] = 5.0 // len == 1 valid block
        w[20] = 0.0
        // Block C [21..25]: all NaN GNSS
        w[25] = 0.0
        for (i in 26..35) {
            gE[i] = 1000.0 + (i - 26)
            gN[i] = 1000.0
            gAcc[i] = 4.0
        }

        val res = TridiagonalHuberRtsSolver.solve(gE, gN, gAcc, w, de, dn)
        assertNotNull(res)
        // Block A outlier at i=10 heavily down-weighted -> residual from true (10, 0) < 2.5 m
        assertTrue("Block A must be solved", (0..19).all { res!!.solvedMask[it] })
        val errSpike = hypot(res!!.east[10] - 10.0, res.north[10] - 0.0)
        assertTrue("Huber-IRLS must reject 35m spike to < 2.5 m (was $errSpike)", errSpike < 2.5)
        // Block B len==1 anchored cleanly
        assertTrue(res.solvedMask[20])
        assertEquals(500.0, res.east[20], 1e-9)
        assertEquals(600.0, res.north[20], 1e-9)
        // Block C zero-GNSS marked unrefinable
        assertTrue("Zero-GNSS block must have solvedMask=false", (21..25).none { res.solvedMask[it] })
        // Block D decoupled from Block A & B
        assertTrue((26..35).all { res.solvedMask[it] })
        assertEquals(1000.0, res.east[26], 1e-6)
        assertEquals(1000.0, res.north[26], 1e-6)

        // 3. 18,000-epoch O(N) scale, exact convergence & non-flaky hang-guard check
        val n18k = 18_000
        val e18 = DoubleArray(n18k) { it * 0.5 }
        val n18 = DoubleArray(n18k) { 0.0 }
        val a18 = DoubleArray(n18k) { 5.0 }
        val w18 = DoubleArray(n18k - 1) { 20.0 }
        val de18 = DoubleArray(n18k - 1) { 0.5 }
        val dn18 = DoubleArray(n18k - 1) { 0.0 }
        val tScale = System.nanoTime()
        val r18 = TridiagonalHuberRtsSolver.solve(e18, n18, a18, w18, de18, dn18)
        val ms18 = (System.nanoTime() - tScale) / 1e6
        assertNotNull(r18)
        assertTrue("All 18,000 epochs must be solved", r18!!.solvedMask.all { it })
        assertEquals(0.0, r18.east[0], 1e-4)
        assertEquals((n18k - 1) * 0.5, r18.east[n18k - 1], 1e-4)
        assertEquals(0.0, r18.north[n18k - 1], 1e-4)
        for (i in 1 until n18k) {
            assertTrue("18k trajectory must remain finite and monotonic at $i", r18.east[i].isFinite() && r18.east[i] > r18.east[i - 1])
        }
        assertTrue("18,000-epoch solve must not hang (< 5,000 ms sanity ceiling, was $ms18 ms)", ms18 < 5_000.0)
    }

    @Test
    @Tst("TST-FIL-084.2")
    fun testStreamingTailTrimExclusionMissingGyroCorruptAndZeroChordFallback_tstFil084_2() {
        // 1. Trimmed car-drive tail excluded + frozen ATT Fused outage NOT anchoring solver + standstill ZUPT
        val (rowsWithTail, samples) = buildSyntheticPocketWalkSidecarAndSamples(
            walk1Sec = 60, standSec = 60, outageWalkSec = 50, walk2Sec = 60,
            appendCarDriveTailSec = 120, headingRad = PI - 0.05 // near ±PI branch cut!
        )
        val gzFile = File(tempFolder.root, "walk_with_tail.phone_raw.csv.gz")
        writeSidecarGz(rowsWithTail, gzFile)

        val refined = RawSidecarPdrRtsRefiner.refine(gzFile, samples, BSportType.UNKNOWN)
        assertTrue("Eligible pocket walk sidecar must activate RawSidecarPdrRtsRefiner", refined.usedRawSidecarPdr)
        assertEquals("Output length must match persisted DB samples (excluding 120s car tail)", samples.size, refined.points.size)
        val totalDist = refined.points.sumOf { it.deltaDistanceMeters }
        val expectedTrueWalkDist = (60 + 50 + 60) * 1.20 // 204 m
        assertTrue(
            "Refined walk distance ($totalDist m) must exclude 2,160m car tail and track ~204 m",
            totalDist in (expectedTrueWalkDist * 0.70)..(expectedTrueWalkDist * 1.35)
        )
        // Standstill drift over 60 s with 22 m GPS wobble must be < 2 m
        var standDist = 0.0
        for (i in 62 until 118) standDist += refined.points[i].deltaDistanceMeters
        assertTrue("Standstill drift must be < 2.0 m (was $standDist m)", standDist < 2.0)

        // 2. Missing-gyro sidecar falls back identically to ExtendedRtsOdometrySmoother
        val (noGyroRows, noGyroSamples) = buildSyntheticPocketWalkSidecarAndSamples(includeGyro = false)
        val noGyroBytes = writeSidecarGz(noGyroRows)
        val noGyroRes = RawSidecarPdrRtsRefiner.refine(ByteArrayInputStream(noGyroBytes), noGyroSamples)
        assertFalse("Gyro-less sidecar must fall back to standard ERTS", noGyroRes.usedRawSidecarPdr)
        val baseline = ExtendedRtsOdometrySmoother.smoothSamples(noGyroSamples)
        assertEquals(baseline.size, noGyroRes.points.size)

        // 3. Corrupt / truncated gzip stream falls back cleanly with zero exceptions
        val corruptFile = File(tempFolder.root, "corrupt.phone_raw.csv.gz")
        corruptFile.writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 0x08, 0x00, 0x42, 0x42))
        val corruptRes = RawSidecarPdrRtsRefiner.refine(corruptFile, samples)
        assertFalse("Corrupt sidecar must fall back cleanly", corruptRes.usedRawSidecarPdr)
        assertEquals(samples.size, corruptRes.points.size)

        // 4. 100% indoor (zero raw GNSS fixes) falls back cleanly with zero NaN
        val (indoorRows, indoorSamples) = buildSyntheticPocketWalkSidecarAndSamples(includeRawGnss = false)
        val indoorBytes = writeSidecarGz(indoorRows)
        val indoorRes = RawSidecarPdrRtsRefiner.refine(ByteArrayInputStream(indoorBytes), indoorSamples)
        assertFalse("Zero-GNSS indoor sidecar must fall back safely", indoorRes.usedRawSidecarPdr)
        assertTrue(indoorRes.points.all { it.latitude.isFinite() && it.longitude.isFinite() })

        // 5. Wheel-backed sidecar & BSportType.BIKE bypass pocket PDR
        val (wheelRows, wheelSamples) = buildSyntheticPocketWalkSidecarAndSamples(includeWheel = true)
        val wheelBytes = writeSidecarGz(wheelRows)
        val wheelRes = RawSidecarPdrRtsRefiner.refine(ByteArrayInputStream(wheelBytes), wheelSamples)
        assertFalse("Sidecar with WHEEL channel must delegate to ExtendedRtsOdometrySmoother", wheelRes.usedRawSidecarPdr)
        val bikeRes = RawSidecarPdrRtsRefiner.refine(gzFile, samples, BSportType.BIKE)
        assertFalse("BSportType.BIKE must bypass pocket PDR immediately", bikeRes.usedRawSidecarPdr)

        // 6. Mixed-mode composed distance sanity predicate (Finding 4)
        val mixedRes = RawSidecarPdrRtsRefiner.RefinementResult(
            points = refined.points,
            usedRawSidecarPdr = true,
            imuWalkingDistanceM = 400.0,
            nonPdrComposedDistanceM = 1_200.0
        )
        assertTrue(
            "Mixed-mode total 1,600m must pass expectedComposedDistanceM=1,600m sanity check",
            RawSidecarPdrRtsRefiner.isRefinedDistanceSane(1_600.0, 1_700.0, 500.0, mixedRes)
        )
        assertFalse(
            "Collapsed total 200m vs expectedComposedDistanceM=1,600m must fail sanity check",
            RawSidecarPdrRtsRefiner.isRefinedDistanceSane(200.0, 1_700.0, 500.0, mixedRes)
        )
    }

    @Test
    @Tst("TST-FIL-084.4")
    fun testWeihnachtsmarktAndCorpus31And47RefinementBenchmarks_tstFil084_4() {
        // 1. Always-on synthetic pause-segmented walk + outage benchmark
        val (synRows, synSamples) = buildSyntheticPocketWalkSidecarAndSamples(
            walk1Sec = 60, standSec = 40, outageWalkSec = 40, walk2Sec = 60, addPauseGapSec = 30
        )
        val synBytes = writeSidecarGz(synRows)
        val synRes = RawSidecarPdrRtsRefiner.refine(ByteArrayInputStream(synBytes), synSamples)
        assertTrue(synRes.usedRawSidecarPdr)
        assertEquals(synSamples.size, synRes.points.size)
        assertEquals(0, synRes.points.count { it.deltaDistanceMeters > 10.0 })

        // 2. Hermetic real corpus benchmarks strictly from aTrainingTracker_raw_telemetry (zero foreign scratch paths;
        //    when corpus directory exists on disk, every expected corpus sidecar MUST be present — never silently skip!)
        val corpusDir = System.getProperty("rawTelemetryCorpusDir")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(System.getProperty("user.home"), "AndroidStudioProjects/aTrainingTracker_raw_telemetry")

        if (corpusDir.isDirectory) {
            val rawSidecar = File(corpusDir, "2026-12-11_164256.phone_raw.csv.gz")
            val f31 = File(corpusDir, "2026-12-02_060348.phone_raw.csv.gz")
            val f47 = File(corpusDir, "2026-12-02_190618.phone_raw.csv.gz")
            assertTrue("Expected corpus file missing in $corpusDir: ${rawSidecar.name}", rawSidecar.isFile)
            assertTrue("Expected corpus file missing in $corpusDir: ${f31.name}", f31.isFile)
            assertTrue("Expected corpus file missing in $corpusDir: ${f47.name}", f47.isFile)

            // 2a. Tübinger Weihnachtsmarkt (2026-12-11_164256) AC #1 — reconstructed 100% hermetically from sidecar
            val walkSamplesCount = 16_041 // 16:42:56..21:10:16 CET walk window (excludes trimmed post-walk car drive tail)
            val rawGpsLat = DoubleArray(walkSamplesCount) { Double.NaN }
            val rawGpsLon = DoubleArray(walkSamplesCount) { Double.NaN }
            val rawGpsSpd = DoubleArray(walkSamplesCount) { Double.NaN }
            val rawGpsBrg = DoubleArray(walkSamplesCount) { Double.NaN }
            val rawGpsAcc = DoubleArray(walkSamplesCount) { Double.NaN }
            val gfLat = DoubleArray(walkSamplesCount) { Double.NaN }
            val gfLon = DoubleArray(walkSamplesCount) { Double.NaN }
            val gfAcc = DoubleArray(walkSamplesCount) { Double.NaN }
            var t0WalkMs = Long.MIN_VALUE

            PhoneRawTelemetryReader.streamRowsWhile(rawSidecar) { row ->
                if (t0WalkMs == Long.MIN_VALUE) {
                    t0WalkMs = (row.epochMs / 1_000L) * 1_000L
                }
                val sec = ((row.epochMs - t0WalkMs) / 1_000.0).roundToInt()
                if (sec > walkSamplesCount + 2) return@streamRowsWhile false
                if (sec in 0 until walkSamplesCount) {
                    when (row.channel) {
                        PhoneRawChannel.GNSS -> {
                            val acc = row.v5
                            if (acc.isFinite() && acc > 0.0 && (!rawGpsAcc[sec].isFinite() || acc < rawGpsAcc[sec])) {
                                rawGpsLat[sec] = row.v0
                                rawGpsLon[sec] = row.v1
                                rawGpsSpd[sec] = row.v3
                                rawGpsBrg[sec] = row.v4
                                rawGpsAcc[sec] = acc
                            }
                        }
                        PhoneRawChannel.GNSS_FUSED -> {
                            // Filter out degraded > 25 m indoor WiFi/cell blobs (matching SpeedAndLocationDevice_GoogleFused)
                            val acc = row.v5
                            if (acc.isFinite() && acc > 0.0 && acc <= 25.0 && (!gfAcc[sec].isFinite() || acc < gfAcc[sec])) {
                                gfLat[sec] = row.v0
                                gfLon[sec] = row.v1
                                gfAcc[sec] = acc
                            }
                        }
                        else -> Unit
                    }
                }
                true
            }
            assertTrue("2026-12-11_164256 sidecar must contain valid epoch start", t0WalkMs > 0L)

            // Forward-fill GF & simulated persisted 1-Hz DB rows (matching WorkoutSamples.db frozen coords on outages)
            val dbSamples = ArrayList<RawOdometrySample>(walkSamplesCount)
            var lastLat: Double? = null
            var lastLon: Double? = null
            var lastGfLat = Double.NaN
            var lastGfLon = Double.NaN
            for (i in 0 until walkSamplesCount) {
                if (gfLat[i].isFinite() && gfLon[i].isFinite()) {
                    lastGfLat = gfLat[i]; lastGfLon = gfLon[i]
                } else if (lastGfLat.isFinite()) {
                    gfLat[i] = lastGfLat; gfLon[i] = lastGfLon
                }
                val hasRaw = rawGpsLat[i].isFinite() && rawGpsLon[i].isFinite()
                if (hasRaw) { lastLat = rawGpsLat[i]; lastLon = rawGpsLon[i] }
                dbSamples.add(
                    RawOdometrySample(
                        timestampMs = t0WalkMs + i * 1_000L,
                        latitude = lastLat,
                        longitude = lastLon,
                        speedMps = if (hasRaw && rawGpsSpd[i].isFinite()) rawGpsSpd[i] else 0.0,
                        bearingDeg = if (hasRaw && rawGpsBrg[i].isFinite()) rawGpsBrg[i] else null,
                        accuracyMeters = if (hasRaw) rawGpsAcc[i] else 37.76,
                        carriageMode = PhoneCarriageMode.WALKING_TRANSITION
                    )
                )
            }

            val refined = RawSidecarPdrRtsRefiner.refine(rawSidecar, dbSamples, BSportType.RUN)
            assertTrue("2026-12-11_164256 must activate RawSidecarPdrRtsRefiner", refined.usedRawSidecarPdr)
            assertEquals(dbSamples.size, refined.points.size)

            val totalDist = refined.points.sumOf { it.deltaDistanceMeters }
            val jumpsOver10 = refined.points.count { it.deltaDistanceMeters > 10.0 }
            val maxJump = refined.points.maxOf { it.deltaDistanceMeters }
            var standDrift = 0.0
            val cleanResiduals = ArrayList<Double>()
            val refLat = refined.points.first().latitude
            val refLon = refined.points.first().longitude

            for (i in refined.points.indices) {
                val pt = refined.points[i]
                if (pt.speedMps == 0.0 && i > 0) standDrift += pt.deltaDistanceMeters
                if (rawGpsAcc[i].isFinite() && rawGpsAcc[i] <= 8.0 &&
                    ExtendedRtsOdometrySmoother.hasValidGnssFix(rawGpsLat[i], rawGpsLon[i])
                ) {
                    val (pe, pn) = ExtendedRtsOdometrySmoother.latLngToEnu(pt.latitude, pt.longitude, refLat, refLon)
                    val (re, rn) = ExtendedRtsOdometrySmoother.latLngToEnu(rawGpsLat[i], rawGpsLon[i], refLat, refLon)
                    cleanResiduals.add(hypot(pe - re, pn - rn))
                }
            }
            assertTrue("Clean raw-GPS reference sample count must be > 1,000", cleanResiduals.size > 1_000)
            cleanResiduals.sort()
            val medCleanRes = cleanResiduals[cleanResiduals.size / 2]

            fun medianErrVsGf(from: Int, to: Int): Double {
                val errs = ArrayList<Double>(to - from + 1)
                for (i in from..to) {
                    if (gfLat[i].isFinite() && gfLon[i].isFinite()) {
                        val (pe, pn) = ExtendedRtsOdometrySmoother.latLngToEnu(
                            refined.points[i].latitude, refined.points[i].longitude, refLat, refLon
                        )
                        val (ge, gn) = ExtendedRtsOdometrySmoother.latLngToEnu(gfLat[i], gfLon[i], refLat, refLon)
                        errs.add(hypot(pe - ge, pn - gn))
                    }
                }
                assertTrue("GF reference samples must exist in [$from..$to]", errs.isNotEmpty())
                errs.sort()
                return errs[errs.size / 2]
            }

            val o1Med = medianErrVsGf(799, 935)
            val o3Med = medianErrVsGf(15_671, 15_757)
            val o2Dist = (3_801..5_090).sumOf { refined.points[it].deltaDistanceMeters }
            val o2EndPt = ExtendedRtsOdometrySmoother.latLngToEnu(
                refined.points[5_090].latitude, refined.points[5_090].longitude, refLat, refLon
            )
            val o2EndGf = ExtendedRtsOdometrySmoother.latLngToEnu(gfLat[5_090], gfLon[5_090], refLat, refLon)
            val o2EndErr = hypot(o2EndPt.first - o2EndGf.first, o2EndPt.second - o2EndGf.second)

            println(
                "ATT-10460_weihnachtsmarkt: totalDist=${"%.1f".format(Locale.US, totalDist)}m " +
                    "standDrift=${"%.2f".format(Locale.US, standDrift)}m jumps10=$jumpsOver10 maxJump=${"%.2f".format(Locale.US, maxJump)}m " +
                    "cleanMed=${"%.2f".format(Locale.US, medCleanRes)}m o1Med=${"%.2f".format(Locale.US, o1Med)}m " +
                    "o2Dist=${"%.1f".format(Locale.US, o2Dist)}m o2EndErr=${"%.2f".format(Locale.US, o2EndErr)}m " +
                    "o3Med=${"%.2f".format(Locale.US, o3Med)}m imuWalkDist=${"%.1f".format(Locale.US, refined.imuWalkingDistanceM)}m"
            )

            assertTrue("AC #1 total distance must be in 4,228..4,673 m (was $totalDist)", totalDist in 4_228.0..4_673.0)
            assertTrue("AC #1 standstill drift must be < 10.0 m (was $standDrift)", standDrift < 10.0)
            assertEquals("AC #1 jumps > 10 m/s must be 0", 0, jumpsOver10)
            assertTrue("AC #1 clean-GPS (acc<=8m) median residual must be <= 2.5 m (was $medCleanRes)", medCleanRes <= 2.5)
            assertTrue("AC #1 Outage 1 median err vs GF must be < 15.0 m (was $o1Med)", o1Med < 15.0)
            assertTrue("AC #1 Outage 2 endpoint err vs GF must be < 15.0 m (was $o2EndErr)", o2EndErr < 15.0)
            assertTrue("AC #1 Outage 3 median err vs GF must be < 15.0 m (was $o3Med)", o3Med < 15.0)

            // 2b. Real streaming AC #4 checks over full #31 (cycling, 4 MB) & #47 (running, 21 MB) corpus sidecars
            fun buildRealOneHzSamplesFromSidecar(
                file: File,
                mode: PhoneCarriageMode,
                includeSpeeds: Boolean
            ): List<RawOdometrySample> {
                val bySec = java.util.TreeMap<Long, PhoneRawTelemetryRow>()
                PhoneRawTelemetryReader.streamRows(file) { row ->
                    if (row.channel == PhoneRawChannel.GNSS && row.v5.isFinite() && row.v5 > 0.0) {
                        val secMs = (row.epochMs / 1_000L) * 1_000L
                        val prev = bySec[secMs]
                        if (prev == null || row.v5 < prev.v5) bySec[secMs] = row
                    }
                }
                return bySec.entries.map { (secMs, r) ->
                    RawOdometrySample(
                        timestampMs = secMs,
                        latitude = r.v0,
                        longitude = r.v1,
                        speedMps = if (includeSpeeds && r.v3.isFinite()) r.v3 else null,
                        bearingDeg = if (r.v4.isFinite()) r.v4 else null,
                        accuracyMeters = r.v5,
                        carriageMode = mode
                    )
                }
            }

            // #31 Cycling: full real workout (500+ epochs) AND streaming WHEEL-channel guard (BSportType.UNKNOWN, speedMps=null)
            val samples31 = buildRealOneHzSamplesFromSidecar(f31, PhoneCarriageMode.BIKE_FRONT_POCKET, includeSpeeds = true)
            assertTrue("#31 real corpus must yield >= 400 1-Hz GNSS samples (was ${samples31.size})", samples31.size >= 400)
            val res31 = RawSidecarPdrRtsRefiner.refine(f31, samples31, BSportType.BIKE)
            val base31 = ExtendedRtsOdometrySmoother.smoothSamples(samples31)
            assertFalse("#31 cycling must delegate identically to ExtendedRtsOdometrySmoother", res31.usedRawSidecarPdr)
            assertEquals(base31, res31.points)
            val dist31 = res31.points.sumOf { it.deltaDistanceMeters }
            assertTrue("#31 ERTS total distance must match truth 1,917±150 m (was $dist31)", dist31 in 1_767.0..2_067.0)
            assertEquals("#31 must have 0 jumps > 15 m/s", 0, res31.points.count { it.deltaDistanceMeters > 15.0 })

            val samples31Stream = buildRealOneHzSamplesFromSidecar(f31, PhoneCarriageMode.UNKNOWN, includeSpeeds = false)
            val res31Stream = RawSidecarPdrRtsRefiner.refine(f31, samples31Stream, BSportType.UNKNOWN)
            assertFalse("#31 streamed sidecar with WHEEL channel must fall back to ERTS", res31Stream.usedRawSidecarPdr)
            assertEquals(ExtendedRtsOdometrySmoother.smoothSamples(samples31Stream), res31Stream.points)

            // #47 Running: full real workout (2,500+ epochs) AND streaming waist-belt orientation guard (BSportType.UNKNOWN)
            val samples47 = buildRealOneHzSamplesFromSidecar(f47, PhoneCarriageMode.RUN_WAIST_HIP, includeSpeeds = true)
            assertTrue("#47 real corpus must yield >= 2,000 1-Hz GNSS samples (was ${samples47.size})", samples47.size >= 2_000)
            val res47 = RawSidecarPdrRtsRefiner.refine(f47, samples47, BSportType.RUN)
            val base47 = ExtendedRtsOdometrySmoother.smoothSamples(samples47)
            assertFalse("#47 running must delegate identically to ExtendedRtsOdometrySmoother", res47.usedRawSidecarPdr)
            assertEquals(base47, res47.points)
            val dist47 = res47.points.sumOf { it.deltaDistanceMeters }
            assertTrue("#47 raw-GNSS ERTS distance must remain plausible (4,500..5,600 m, was $dist47)", dist47 in 4_500.0..5_600.0)
            assertEquals("#47 must have 0 jumps > 15 m/s", 0, res47.points.count { it.deltaDistanceMeters > 15.0 })

            val samples47Stream = buildRealOneHzSamplesFromSidecar(f47, PhoneCarriageMode.UNKNOWN, includeSpeeds = false)
            val res47Stream = RawSidecarPdrRtsRefiner.refine(f47, samples47Stream, BSportType.UNKNOWN)
            assertFalse("#47 streamed waist-belt run sidecar must fall back to ERTS", res47Stream.usedRawSidecarPdr)
            assertEquals(ExtendedRtsOdometrySmoother.smoothSamples(samples47Stream), res47Stream.points)
            println("ATT-10460_corpus_31_47: #31_samples=${samples31.size} dist31=${"%.1f".format(Locale.US, dist31)}m #47_samples=${samples47.size} dist47=${"%.1f".format(Locale.US, dist47)}m")
        }
    }
}
