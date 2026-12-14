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

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader as RawReader
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother as Erts
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-Kotlin, memory-bounded post-workout raw-sidecar (`.phone_raw.csv.gz`) Pocket-PDR &
 * Huber-IRLS RTS trajectory refiner (`REQ-FIL-084`, `ATT-10460`).
 *
 * Streams 50-Hz `ACC`/`ROTVEC`/`GYRO` + `GNSS`/`WHEEL` via [PhoneRawTelemetryReader.streamRowsWhile]
 * into compact 1-Hz primitive arrays (`< 2 MB` for 18,000 epochs), halting inflation past trimmed
 * tails. Reuses [ImpactGatedAttitudeEstimator] and [PocketWalkingPdrEstimator], computes per-pause
 * phase-unwrapped heading alignment `theta(t)` and self-calibrated walking speeds strictly on clean
 * raw `GNSS` chords, solves via [TridiagonalHuberRtsSolver], and composes/falls back seamlessly
 * with [ExtendedRtsOdometrySmoother].
 */
@Suppress(
    "MagicNumber", "TooManyFunctions", "LongMethod", "CyclomaticComplexMethod",
    "NestedBlockDepth", "ReturnCount", "ComplexCondition", "LoopWithTooManyJumpStatements"
)
object RawSidecarPdrRtsRefiner {
    private const val TAIL_STOP_MARGIN_MS = 2_000L; private const val PRE_START_MARGIN_MS = 5_000L
    private const val CENTER_LOOKAHEAD_MS = 750L; private const val EPOCH_MATCH_TOLERANCE_MS = 1_500L
    private const val CLOCK_REANCHOR_JUMP_MS = 5_000L; private const val MIN_IMU_SAMPLES = 25
    private const val YAW_SMOOTH_RING_SIZE = 75; private const val BODY_Z_HORIZ_MIN_NORM = 0.25
    private const val SPEED_CHORD_HALF_SEC = 4; private const val SPEED_CALIB_MAX_ACC_M = 10.0
    private const val SPEED_CALIB_MIN_CHORDS = 5; private const val SPEED_CALIB_RIDGE = 1.0
    private const val HEADING_CHORD_HALF_SEC = 5; private const val HEADING_CHORD_STEP_SEC = 3
    private const val HEADING_CHORD_MAX_ACC_M = 12.0; private const val HEADING_CHORD_MIN_NET_M = 6.0
    private const val HEADING_CHORD_MIN_STRAIGHTNESS = 0.85
    private const val HEADING_CHORD_MAX_TURN_RAD = 25.0 * PI / 180.0
    private const val HEADING_MEDIAN_HALF_WINDOW_MS = 180_000L; private const val HEADING_MIN_CHORDS = 2
    private const val W_ODOM_STANDSTILL = 1.0 / (0.01 * 0.01)
    private const val W_ODOM_IN_POCKET = 1.0 / (0.22 * 0.22)
    private const val W_ODOM_OUT_OF_POCKET = 1.0 / (0.80 * 0.80)
    private const val RUNNING_DOMINANCE_SPEED_MPS = 2.35; private const val RUNNING_DOMINANCE_FRACTION = 0.20
    private const val OUT_OF_POCKET_WALK_ACC_RMS_MIN = 0.85
    private const val ONSET_HGYRO_RMS_MIN = 0.42; private const val ONSET_ACC_RMS_MIN = 0.35
    private const val MIN_PDR_RAW_RATIO = 0.20; private const val MAX_PDR_RAW_RATIO = 3.0
    private const val MIN_COMPOSED_EXPECTATION_RATIO = 0.50; private const val MAX_COMPOSED_EXPECTATION_RATIO = 2.0
    private const val MIN_EXPECTED_DISTANCE_FOR_CHECK_M = 100.0; private const val TWO_PI = 2.0 * PI
    private const val MIN_WALK_SPEED_MPS = PocketWalkingPdrEstimator.MIN_WALK_SPEED_MPS
    private const val MAX_WALK_SPEED_MPS = PocketWalkingPdrEstimator.MAX_WALK_SPEED_MPS
    private const val MIN_GAIN = PocketWalkingPdrEstimator.MIN_PERSONAL_GAIN
    private const val MAX_GAIN = PocketWalkingPdrEstimator.MAX_PERSONAL_GAIN
    private const val MIN_OFFSET = PocketWalkingPdrEstimator.MIN_PERSONAL_OFFSET_MPS
    private const val MAX_OFFSET = PocketWalkingPdrEstimator.MAX_PERSONAL_OFFSET_MPS

    data class RefinementResult(
        val points: List<SmoothedOdometryPoint>,
        val usedRawSidecarPdr: Boolean,
        val imuWalkingDistanceM: Double,
        val nonPdrComposedDistanceM: Double
    ) {
        val expectedComposedDistanceM: Double get() = imuWalkingDistanceM + nonPdrComposedDistanceM
    }

    /** Resolves optional `.phone_raw.csv.gz` sidecar and refines [rawSamples] (`REQ-FIL-084.3`). */
    fun smoothOrRefine(
        context: Context, baseFileName: String, rawSamples: List<RawOdometrySample>, sportType: BSportType
    ): RefinementResult = refine(
        RawSensorSidecarFiles.resolvePhoneRawSidecar(context, baseFileName), rawSamples, sportType
    )

    /** Validates smoothed distance against raw & mixed-mode composed expectations (`REQ-FIL-084.3`). */
    fun isRefinedDistanceSane(
        cumulativeDistM: Double, rawRefDistM: Double?, minRawDistForCheckM: Double, result: RefinementResult
    ): Boolean {
        if (!cumulativeDistM.isFinite() || cumulativeDistM < 0.0) return false
        if (rawRefDistM != null && rawRefDistM >= minRawDistForCheckM &&
            (cumulativeDistM > rawRefDistM * MAX_PDR_RAW_RATIO || cumulativeDistM < rawRefDistM * MIN_PDR_RAW_RATIO)
        ) return false
        val exp = result.expectedComposedDistanceM
        val badExp = exp.isFinite() && exp >= MIN_EXPECTED_DISTANCE_FOR_CHECK_M &&
            (cumulativeDistM < exp * MIN_COMPOSED_EXPECTATION_RATIO ||
                cumulativeDistM > exp * MAX_COMPOSED_EXPECTATION_RATIO)
        return !badExp
    }

    /** Refines [rawSamples] from [sidecarFile], falling back cleanly to [Erts]. */
    fun refine(
        sidecarFile: File?, rawSamples: List<RawOdometrySample>, sportType: BSportType = BSportType.UNKNOWN
    ): RefinementResult = if (sidecarFile == null || !sidecarFile.exists() || sidecarFile.length() == 0L) {
        fallbackResult(rawSamples)
    } else refineGuarded(rawSamples, sportType) { onRow -> RawReader.streamRowsWhile(sidecarFile, onRow = onRow) }

    /** Pure-JVM stream overload for deterministic unit tests without disk I/O. */
    fun refine(
        inputStream: InputStream, rawSamples: List<RawOdometrySample>, sportType: BSportType = BSportType.UNKNOWN
    ): RefinementResult = refineGuarded(rawSamples, sportType) { onRow ->
        RawReader.streamRowsWhile(inputStream, onRow = onRow)
    }

    private fun refineGuarded(
        rawSamples: List<RawOdometrySample>,
        sportType: BSportType,
        stream: ((PhoneRawTelemetryRow) -> Boolean) -> RawReader.StreamStats
    ): RefinementResult {
        if (!isWorkoutEligibleForSidecarScan(rawSamples, sportType)) return fallbackResult(rawSamples)
        return try { refineFromStreamer(rawSamples, stream) } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) { fallbackResult(rawSamples) }
    }

    private fun fallbackResult(rawSamples: List<RawOdometrySample>): RefinementResult =
        RefinementResult(Erts.smoothSamples(rawSamples), false, 0.0, 0.0)

    private fun isWorkoutEligibleForSidecarScan(rawSamples: List<RawOdometrySample>, sportType: BSportType): Boolean {
        if (rawSamples.size < 2 || sportType == BSportType.BIKE) return false
        var movingCount = 0; var runMoving = 0; var bikeMoving = 0
        val movingSpeeds = ArrayList<Double>()
        for (s in rawSamples) {
            if (s.wheelSpeedMps?.isFinite() == true || s.wheelStoppedConfirmed ||
                s.footPodSpeedMps?.isFinite() == true || s.footPodStoppedConfirmed
            ) return false
            val spd = s.speedMps?.takeIf { it.isFinite() && it > 0.35 } ?: continue
            movingCount++; movingSpeeds.add(spd)
            if (s.carriageMode.isRunningMode()) runMoving++
            if (s.carriageMode.isCyclingMode()) bikeMoving++
        }
        if (movingCount > 0) {
            if (bikeMoving.toDouble() / movingCount >= RUNNING_DOMINANCE_FRACTION) return false
            if (runMoving.toDouble() / movingCount >= RUNNING_DOMINANCE_FRACTION) return false
            movingSpeeds.sort()
            if (movingSpeeds[movingSpeeds.size / 2] > RUNNING_DOMINANCE_SPEED_MPS) return false
        }
        return true
    }

    private class OneHzFeatures(val n: Int) {
        val yaw = DoubleArray(n) { Double.NaN }; val walking = BooleanArray(n); val onsetCandidate = BooleanArray(n)
        val inPocket = BooleanArray(n) { true }; val priorSpeed = DoubleArray(n)
        val gnssLat = DoubleArray(n) { Double.NaN }; val gnssLon = DoubleArray(n) { Double.NaN }
        val gnssAcc = DoubleArray(n) { Double.NaN }
        var accCount = 0; var gyroCount = 0; var validRawGnssCount = 0; var hasSidecarWheel = false
    }

    private class CircularYawSmoother(private val cap: Int) {
        private val cosBuf = DoubleArray(cap); private val sinBuf = DoubleArray(cap)
        private var head = 0; private var size = 0; private var cosSum = 0.0; private var sinSum = 0.0

        fun push(psiRad: Double) {
            val c = cos(psiRad); val s = sin(psiRad)
            if (size == cap) {
                cosSum -= cosBuf[head]; sinSum -= sinBuf[head]
                cosBuf[head] = c; sinBuf[head] = s
                head = (head + 1) % cap
            } else {
                val idx = (head + size) % cap
                cosBuf[idx] = c; sinBuf[idx] = s; size++
            }
            cosSum += c; sinSum += s
        }

        fun smoothedYawRad(): Double = if (size > 0) atan2(sinSum, cosSum) else Double.NaN
        fun reset() { head = 0; size = 0; cosSum = 0.0; sinSum = 0.0 }
    }

    private fun refineFromStreamer(
        rawSamples: List<RawOdometrySample>,
        stream: ((PhoneRawTelemetryRow) -> Boolean) -> RawReader.StreamStats
    ): RefinementResult {
        val n = rawSamples.size
        val features = extractOneHzFeaturesStreaming(rawSamples, stream)
        if (features.accCount < MIN_IMU_SAMPLES || features.gyroCount < MIN_IMU_SAMPLES ||
            features.hasSidecarWheel || features.validRawGnssCount < 2
        ) return fallbackResult(rawSamples)
        var refLat = Double.NaN; var refLon = Double.NaN
        for (i in 0 until n) {
            if (isValidRawGnss(features, i)) { refLat = features.gnssLat[i]; refLon = features.gnssLon[i]; break }
        }
        if (!refLat.isFinite() || !refLon.isFinite()) return fallbackResult(rawSamples)
        val gnssE = DoubleArray(n) { Double.NaN }; val gnssN = DoubleArray(n) { Double.NaN }
        for (i in 0 until n) {
            if (isValidRawGnss(features, i)) {
                val (e, no) = Erts.latLngToEnu(features.gnssLat[i], features.gnssLon[i], refLat, refLon)
                gnssE[i] = e; gnssN[i] = no
            }
        }
        val pauseBoundary = BooleanArray(n) { i ->
            i > 0 && (rawSamples[i].isPauseGap ||
                Erts.isTimestampPauseGap(rawSamples[i - 1].timestampMs, rawSamples[i].timestampMs))
        }
        val segments = collectActiveSegments(n, pauseBoundary)
        val walking = features.walking.copyOf()
        val baseSpeed = features.priorSpeed.copyOf()
        for ((segStart, segEnd) in segments) {
            smoothWalkingMaskInSegment(walking, features.onsetCandidate, segStart, segEnd)
            interpolateBridgedGapBaseSpeeds(walking, baseSpeed, segStart, segEnd)
        }
        val (gain, offset) = calibrateGlobalWalkingSpeed(
            rawSamples, segments, walking, features.inPocket, baseSpeed, gnssE, gnssN, features.gnssAcc
        )
        val vImu = DoubleArray(n) { i ->
            if (!walking[i]) 0.0 else (gain * baseSpeed[i] + offset).coerceIn(MIN_WALK_SPEED_MPS, MAX_WALK_SPEED_MPS)
        }
        val psi = DoubleArray(n) { Double.NaN }
        val segmentEligible = BooleanArray(segments.size)
        for (sIdx in segments.indices) {
            val (segStart, segEnd) = segments[sIdx]
            if (!isSegmentWalkingEligible(rawSamples, segStart, segEnd)) continue
            segmentEligible[sIdx] = computeSegmentHeadingAlignment(
                rawSamples, segStart, segEnd, walking, features.inPocket, features.yaw,
                gnssE, gnssN, features.gnssAcc, psi
            )
        }
        if (segmentEligible.none { it }) return fallbackResult(rawSamples)

        val wOdom = DoubleArray(n - 1); val dE = DoubleArray(n - 1); val dN = DoubleArray(n - 1)
        for (sIdx in segments.indices) {
            if (!segmentEligible[sIdx]) continue
            val (segStart, segEnd) = segments[sIdx]
            for (t in segStart until segEnd) {
                val psiT = psi[t]
                if (!psiT.isFinite()) continue
                val dtSec = ((rawSamples[t + 1].timestampMs - rawSamples[t].timestampMs) / 1000.0).coerceIn(0.001, 5.0)
                val stepM = vImu[t] * dtSec
                dE[t] = stepM * cos(psiT); dN[t] = stepM * sin(psiT)
                wOdom[t] = when {
                    !walking[t] -> W_ODOM_STANDSTILL
                    features.inPocket[t] -> W_ODOM_IN_POCKET
                    else -> W_ODOM_OUT_OF_POCKET
                }
            }
        }

        val solved = TridiagonalHuberRtsSolver.solve(gnssE, gnssN, features.gnssAcc, wOdom, dE, dN)
            ?: return fallbackResult(rawSamples)
        val output = ArrayList<SmoothedOdometryPoint>(n)
        var usedAnyPdr = false; var imuWalkDistM = 0.0; var nonPdrDistM = 0.0
        for (sIdx in segments.indices) {
            val (segStart, segEnd) = segments[sIdx]
            if (segmentEligible[sIdx] && (segStart..segEnd).all { solved.solvedMask[it] }) {
                usedAnyPdr = true
                for (i in segStart..segEnd) {
                    val e = solved.east[i]; val no = solved.north[i]
                    val (lat, lon) = Erts.enuToLatLng(e, no, refLat, refLon)
                    val dtSec = if (i == segStart) 1.0
                    else max(0.001, (rawSamples[i].timestampMs - rawSamples[i - 1].timestampMs) / 1000.0)
                    val stepDist = if (i == segStart) 0.0 else hypot(e - solved.east[i - 1], no - solved.north[i - 1])
                    if (i > segStart) imuWalkDistM += vImu[i - 1] * min(dtSec, 5.0)
                    val spd = if (i == segStart || !walking[i - 1]) 0.0
                    else (stepDist / dtSec).coerceIn(0.0, MAX_WALK_SPEED_MPS)
                    val hdg = if (psi[i].isFinite()) psi[i] else 0.0
                    output.add(SmoothedOdometryPoint(
                        rawSamples[i].timestampMs, e, no, spd, hdg, 0.0, lat, lon,
                        Erts.headingToBearingDeg(hdg), stepDist
                    ))
                }
            } else {
                val segList = rawSamples.subList(segStart, segEnd + 1)
                val segErts = Erts.smoothSamples(segList)
                if (segErts.size != segList.size) return fallbackResult(rawSamples)
                for (k in segErts.indices) {
                    val pt = if (k == 0 && segStart > 0) segErts[k].copy(deltaDistanceMeters = 0.0) else segErts[k]
                    nonPdrDistM += pt.deltaDistanceMeters; output.add(pt)
                }
            }
        }
        return if (usedAnyPdr && output.size == n) RefinementResult(output, true, imuWalkDistM, nonPdrDistM)
        else fallbackResult(rawSamples)
    }

    private fun isValidRawGnss(f: OneHzFeatures, i: Int): Boolean =
        Erts.hasValidGnssFix(f.gnssLat[i], f.gnssLon[i]) && f.gnssAcc[i].isFinite() && f.gnssAcc[i] > 0.0

    private fun extractQuaternionYawRad(q: DoubleArray): Double {
        val qx = q[0]; val qy = q[1]; val qz = q[2]; val qw = q[3]
        val r02 = 2.0 * (qx * qz + qw * qy); val r12 = 2.0 * (qy * qz - qw * qx)
        if (hypot(r02, r12) >= BODY_Z_HORIZ_MIN_NORM) return atan2(r12, r02)
        return atan2(1.0 - 2.0 * (qx * qx + qz * qz), 2.0 * (qx * qy - qw * qz))
    }

    private fun extractOneHzFeaturesStreaming(
        rawSamples: List<RawOdometrySample>,
        stream: ((PhoneRawTelemetryRow) -> Boolean) -> RawReader.StreamStats
    ): OneHzFeatures {
        val n = rawSamples.size; val feat = OneHzFeatures(n)
        val tStartMs = rawSamples.first().timestampMs; val tEndMs = rawSamples.last().timestampMs
        val attitude = ImpactGatedAttitudeEstimator(); val pdr = PocketWalkingPdrEstimator()
        val yawSmoother = CircularYawSmoother(YAW_SMOOTH_RING_SIZE)
        val tmpQuat = DoubleArray(4); val tmpRotVec = FloatArray(4)
        var hasAnchor = false; var anchorElapsedNs = 0L; var anchorEpochMs = 0L
        var lastImuWallMs = Long.MIN_VALUE; var lastAccWallMs = Long.MIN_VALUE; var lastGyroWallMs = Long.MIN_VALUE
        var cursor = 0

        fun flushSampleUpTo(effectiveWallMs: Long) {
            while (cursor < n && rawSamples[cursor].timestampMs <= effectiveWallMs) {
                val targetTs = rawSamples[cursor].timestampMs
                if (lastImuWallMs != Long.MIN_VALUE && abs(effectiveWallMs - targetTs) <= EPOCH_MATCH_TOLERANCE_MS) {
                    val y = yawSmoother.smoothedYawRad()
                    if (y.isFinite()) feat.yaw[cursor] = y
                    val outOfPocket = pdr.isOutOfPocketNow
                    val walk = pdr.isConfirmedWalking(lastImuWallMs) ||
                        (outOfPocket && pdr.currentAccDynRms >= OUT_OF_POCKET_WALK_ACC_RMS_MIN)
                    feat.walking[cursor] = walk
                    feat.inPocket[cursor] = !outOfPocket
                    feat.onsetCandidate[cursor] = !outOfPocket &&
                        pdr.currentHgyroRms >= ONSET_HGYRO_RMS_MIN && pdr.currentAccDynRms >= ONSET_ACC_RMS_MIN
                    val prior = pdr.evaluateSpeedPrior(
                        lastImuWallMs, PhoneCarriageMode.WALKING_TRANSITION, 0.0, false, false
                    )
                    feat.priorSpeed[cursor] =
                        if (walk && prior.active && prior.speedMps.isFinite()) prior.speedMps else 0.0
                }
                cursor++
            }
        }

        fun resetImuState() {
            attitude.onPauseResumed(); pdr.onPauseResumed(); yawSmoother.reset()
            lastAccWallMs = Long.MIN_VALUE; lastGyroWallMs = Long.MIN_VALUE
        }
        fun recordRawGnss(fixEpochMs: Long, lat: Double, lon: Double, acc: Double) {
            if (!Erts.hasValidGnssFix(lat, lon) || !acc.isFinite() || acc <= 0.0) return
            val idx = findClosestSampleIndex(rawSamples, fixEpochMs, cursor)
            if (idx < 0) return
            val prevAcc = feat.gnssAcc[idx]
            if (!prevAcc.isFinite() || acc < prevAcc) {
                if (!prevAcc.isFinite()) feat.validRawGnssCount++
                feat.gnssLat[idx] = lat; feat.gnssLon[idx] = lon; feat.gnssAcc[idx] = acc
            }
        }
        stream { row ->
            when (row.channel) {
                PhoneRawChannel.GNSS -> {
                    if (row.epochMs in (tStartMs - PRE_START_MARGIN_MS)..(tEndMs + TAIL_STOP_MARGIN_MS)) {
                        recordRawGnss(row.epochMs, row.v0, row.v1, row.v5)
                    }
                    return@stream true
                }
                PhoneRawChannel.WHEEL -> {
                    if (row.epochMs in (tStartMs - PRE_START_MARGIN_MS)..(tEndMs + TAIL_STOP_MARGIN_MS) &&
                        row.v0.isFinite() && row.v0 > 0.05
                    ) feat.hasSidecarWheel = true
                    return@stream true
                }
                PhoneRawChannel.ACC, PhoneRawChannel.GYRO, PhoneRawChannel.ROTVEC -> Unit
                else -> return@stream true // ignore cached GNSS_FUSED/BARO/STATE so stale timestamps never reset IMU
            }
            if (!hasAnchor) { anchorElapsedNs = row.elapsedRealtimeNs; anchorEpochMs = row.epochMs; hasAnchor = true }
            var rowWallMs = anchorEpochMs + (row.elapsedRealtimeNs - anchorElapsedNs) / 1_000_000L
            val clockBackward = row.elapsedRealtimeNs + 1_000_000_000L < anchorElapsedNs
            if (clockBackward || abs(rowWallMs - row.epochMs) > CLOCK_REANCHOR_JUMP_MS) {
                anchorElapsedNs = row.elapsedRealtimeNs; anchorEpochMs = row.epochMs; rowWallMs = row.epochMs
                resetImuState()
            }
            if (rowWallMs > tEndMs + TAIL_STOP_MARGIN_MS) { flushSampleUpTo(tEndMs); return@stream false }
            if (rowWallMs < tStartMs - PRE_START_MARGIN_MS) return@stream true
            if (lastImuWallMs != Long.MIN_VALUE && rowWallMs - lastImuWallMs > CLOCK_REANCHOR_JUMP_MS) {
                flushSampleUpTo(lastImuWallMs); resetImuState()
            }
            when (row.channel) {
                PhoneRawChannel.ACC -> {
                    if (lastAccWallMs != Long.MIN_VALUE && rowWallMs < lastAccWallMs) return@stream true
                    lastAccWallMs = rowWallMs; feat.accCount++
                    attitude.ingestAccelerometer(row.v0, row.v1, row.v2, rowWallMs)
                    val q = if (attitude.copyQuaternion(tmpQuat)) tmpQuat else null
                    pdr.ingestAccelerometer(row.v0, row.v1, row.v2, rowWallMs, q)
                    if (rowWallMs > lastImuWallMs) lastImuWallMs = rowWallMs
                    flushSampleUpTo(lastImuWallMs - CENTER_LOOKAHEAD_MS)
                }
                PhoneRawChannel.ROTVEC -> {
                    tmpRotVec[0] = row.v0.toFloat(); tmpRotVec[1] = row.v1.toFloat()
                    tmpRotVec[2] = row.v2.toFloat(); tmpRotVec[3] = row.v3.toFloat()
                    attitude.seedInitialRotationVector(tmpRotVec)
                }
                PhoneRawChannel.GYRO -> {
                    if (lastGyroWallMs != Long.MIN_VALUE && rowWallMs <= lastGyroWallMs) return@stream true
                    feat.gyroCount++
                    val dtSec = if (lastGyroWallMs != Long.MIN_VALUE) (rowWallMs - lastGyroWallMs) / 1000.0 else 0.02
                    lastGyroWallMs = rowWallMs
                    if (dtSec in 0.0001..0.5) {
                        val rawYaw = attitude.stepGyroAndProjectYawRate(row.v0, row.v1, row.v2, dtSec, rowWallMs)
                        val q = if (attitude.copyQuaternion(tmpQuat)) tmpQuat else null
                        pdr.ingestGyroAndSmoothYaw(
                            row.v0, row.v1, row.v2, if (rawYaw.isFinite()) rawYaw else 0.0,
                            dtSec, rowWallMs, PhoneCarriageMode.WALKING_TRANSITION, q
                        )
                        if (q != null) yawSmoother.push(extractQuaternionYawRad(q))
                    }
                    if (rowWallMs > lastImuWallMs) lastImuWallMs = rowWallMs
                    flushSampleUpTo(lastImuWallMs - CENTER_LOOKAHEAD_MS)
                }
                PhoneRawChannel.GNSS, PhoneRawChannel.WHEEL, PhoneRawChannel.GNSS_FUSED,
                PhoneRawChannel.BARO, PhoneRawChannel.STEP, PhoneRawChannel.STATE -> Unit
            }
            true
        }
        flushSampleUpTo(tEndMs)
        return feat
    }

    private fun findClosestSampleIndex(rawSamples: List<RawOdometrySample>, wallMs: Long, hintCursor: Int): Int {
        val n = rawSamples.size
        if (n == 0) return -1
        val clampedHint = hintCursor.coerceIn(0, n - 1)
        if (abs(rawSamples[clampedHint].timestampMs - wallMs) <= EPOCH_MATCH_TOLERANCE_MS) {
            var best = clampedHint; var bestErr = abs(rawSamples[clampedHint].timestampMs - wallMs)
            for (d in -2..2) {
                val j = clampedHint + d
                if (j in 0 until n) {
                    val err = abs(rawSamples[j].timestampMs - wallMs)
                    if (err < bestErr) { bestErr = err; best = j }
                }
            }
            return best
        }
        var lo = 0; var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (rawSamples[mid].timestampMs < wallMs) lo = mid + 1 else hi = mid
        }
        var best = lo; var bestErr = abs(rawSamples[lo].timestampMs - wallMs)
        if (lo > 0) {
            val prevErr = abs(rawSamples[lo - 1].timestampMs - wallMs)
            if (prevErr < bestErr) { bestErr = prevErr; best = lo - 1 }
        }
        return if (bestErr <= EPOCH_MATCH_TOLERANCE_MS) best else -1
    }

    private fun collectActiveSegments(n: Int, pauseBoundary: BooleanArray): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var start = 0
        while (start < n) {
            var end = start
            while (end + 1 < n && !pauseBoundary[end + 1]) end++
            out.add(start to end); start = end + 1
        }
        return out
    }

    private fun isSegmentWalkingEligible(rawSamples: List<RawOdometrySample>, segStart: Int, segEnd: Int): Boolean {
        if (segEnd - segStart < 1) return false
        var moving = 0; var nonWalk = 0
        for (i in segStart..segEnd) {
            val s = rawSamples[i]
            if (s.wheelSpeedMps?.isFinite() == true || s.wheelStoppedConfirmed ||
                s.footPodSpeedMps?.isFinite() == true || s.footPodStoppedConfirmed
            ) return false
            val spd = s.speedMps?.takeIf { it.isFinite() && it > 0.35 } ?: continue
            moving++
            if (s.carriageMode.isCyclingMode() || s.carriageMode.isRunningMode() || spd > 3.2) nonWalk++
        }
        return moving == 0 || (nonWalk.toDouble() / moving) < RUNNING_DOMINANCE_FRACTION
    }

    private fun smoothWalkingMaskInSegment(
        walking: BooleanArray, onsetCandidate: BooleanArray, segStart: Int, segEnd: Int
    ) {
        val len = segEnd - segStart + 1
        if (len < 3) return
        for (k in 0 until len - 1) {
            val idx = segStart + k
            if (!walking[idx] && onsetCandidate[idx] && walking[idx + 1]) walking[idx] = true
        }
        val tmp = BooleanArray(len)
        repeat(2) {
            for (k in 0 until len) {
                val prev = if (k > 0 && walking[segStart + k - 1]) 1 else 0
                val curr = if (walking[segStart + k]) 1 else 0
                val next = if (k + 1 < len && walking[segStart + k + 1]) 1 else 0
                tmp[k] = (prev + curr + next) >= 2
            }
            for (k in 0 until len) walking[segStart + k] = tmp[k]
        }
    }

    private fun interpolateBridgedGapBaseSpeeds(
        walking: BooleanArray, baseSpeed: DoubleArray, segStart: Int, segEnd: Int
    ) {
        for (i in segStart..segEnd) {
            if (!walking[i] || baseSpeed[i] >= MIN_WALK_SPEED_MPS) continue
            var left = i - 1
            while (left >= segStart && baseSpeed[left] < MIN_WALK_SPEED_MPS) left--
            var right = i + 1
            while (right <= segEnd && baseSpeed[right] < MIN_WALK_SPEED_MPS) right++
            baseSpeed[i] = when {
                left >= segStart && right <= segEnd -> {
                    val frac = (i - left).toDouble() / (right - left).toDouble()
                    baseSpeed[left] + frac * (baseSpeed[right] - baseSpeed[left])
                }
                left >= segStart -> baseSpeed[left]
                right <= segEnd -> baseSpeed[right]
                else -> 0.85
            }
        }
    }

    @Suppress("LongParameterList")
    private fun calibrateGlobalWalkingSpeed(
        rawSamples: List<RawOdometrySample>, segments: List<Pair<Int, Int>>, walking: BooleanArray,
        inPocket: BooleanArray, baseSpeed: DoubleArray, gnssE: DoubleArray, gnssN: DoubleArray, gnssAcc: DoubleArray
    ): Pair<Double, Double> {
        var sXX = SPEED_CALIB_RIDGE; var sX = 0.0; var s1 = SPEED_CALIB_RIDGE
        var sXY = SPEED_CALIB_RIDGE; var sY = 0.0; var count = 0
        for ((segStart, segEnd) in segments) {
            val from = segStart + SPEED_CHORD_HALF_SEC; val to = segEnd - SPEED_CHORD_HALF_SEC
            for (s in from..to) {
                val a = s - SPEED_CHORD_HALF_SEC; val b = s + SPEED_CHORD_HALF_SEC
                if (!gnssAcc[a].isFinite() || !gnssAcc[b].isFinite() ||
                    gnssAcc[a] > SPEED_CALIB_MAX_ACC_M || gnssAcc[b] > SPEED_CALIB_MAX_ACC_M
                ) continue
                var allWalk = true; var priorSum = 0.0
                for (k in a..b) {
                    if (!walking[k] || !inPocket[k] || baseSpeed[k] < MIN_WALK_SPEED_MPS) { allWalk = false; break }
                    priorSum += baseSpeed[k]
                }
                if (!allWalk) continue
                val dt = (rawSamples[b].timestampMs - rawSamples[a].timestampMs) / 1000.0
                if (dt !in 5.0..12.0) continue
                val net = hypot(gnssE[b] - gnssE[a], gnssN[b] - gnssN[a])
                val path = computeChordPathLength(gnssE, gnssN, gnssAcc, a, b)
                if (path > 0.0 && (net / path) < HEADING_CHORD_MIN_STRAIGHTNESS) continue
                val vChord = net / dt
                if (vChord !in 0.25..MAX_WALK_SPEED_MPS) continue
                val x = priorSum / (b - a + 1)
                sXX += x * x; sX += x; s1 += 1.0; sXY += x * vChord; sY += vChord; count++
            }
        }
        if (count < SPEED_CALIB_MIN_CHORDS) return 1.0 to 0.0
        val det = sXX * s1 - sX * sX
        if (!det.isFinite() || abs(det) < 1e-9) return 1.0 to 0.0
        val gain = ((sXY * s1 - sY * sX) / det).coerceIn(MIN_GAIN, MAX_GAIN)
        val offset = ((sXX * sY - sX * sXY) / det).coerceIn(MIN_OFFSET, MAX_OFFSET)
        return gain to offset
    }

    @Suppress("LongParameterList")
    private fun computeSegmentHeadingAlignment(
        rawSamples: List<RawOdometrySample>, segStart: Int, segEnd: Int, walking: BooleanArray, inPocket: BooleanArray,
        yaw1Hz: DoubleArray, gnssE: DoubleArray, gnssN: DoubleArray, gnssAcc: DoubleArray, psiOut: DoubleArray
    ): Boolean {
        val from = segStart + HEADING_CHORD_HALF_SEC; val to = segEnd - HEADING_CHORD_HALF_SEC
        if (from > to) return false
        val chordTs = ArrayList<Long>(); val chordOffs = ArrayList<Double>()

        var s = from
        while (s <= to) {
            val a = s - HEADING_CHORD_HALF_SEC; val b = s + HEADING_CHORD_HALF_SEC
            val centerIdx = s; s += HEADING_CHORD_STEP_SEC
            if (!gnssAcc[a].isFinite() || !gnssAcc[b].isFinite() ||
                gnssAcc[a] > HEADING_CHORD_MAX_ACC_M || gnssAcc[b] > HEADING_CHORD_MAX_ACC_M
            ) continue
            var validWin = true; var sinSum = 0.0; var cosSum = 0.0
            for (k in a..b) {
                if (!walking[k] || !inPocket[k] || !yaw1Hz[k].isFinite()) { validWin = false; break }
                sinSum += sin(yaw1Hz[k]); cosSum += cos(yaw1Hz[k])
            }
            if (!validWin) continue
            val de = gnssE[b] - gnssE[a]; val dn = gnssN[b] - gnssN[a]
            val net = hypot(de, dn)
            if (net < HEADING_CHORD_MIN_NET_M) continue
            val path = computeChordPathLength(gnssE, gnssN, gnssAcc, a, b)
            if (path > 0.0 && (net / path) < HEADING_CHORD_MIN_STRAIGHTNESS) continue
            if (abs(wrapPi(yaw1Hz[b] - yaw1Hz[a])) > HEADING_CHORD_MAX_TURN_RAD) continue

            chordTs.add(rawSamples[centerIdx].timestampMs)
            chordOffs.add(wrapPi(atan2(dn, de) - atan2(sinSum, cosSum)))
        }

        val m = chordOffs.size
        if (m < HEADING_MIN_CHORDS) return false

        val unwrapped = DoubleArray(m)
        unwrapped[0] = chordOffs[0]
        for (k in 1 until m) unwrapped[k] = unwrapped[k - 1] + wrapPi(chordOffs[k] - chordOffs[k - 1])

        val med = DoubleArray(m); val scratch = ArrayList<Double>(m)
        for (k in 0 until m) {
            scratch.clear(); val tk = chordTs[k]
            for (j in 0 until m) if (abs(chordTs[j] - tk) <= HEADING_MEDIAN_HALF_WINDOW_MS) scratch.add(unwrapped[j])
            scratch.sort()
            med[k] = if (scratch.size % 2 == 1) scratch[scratch.size / 2]
            else 0.5 * (scratch[scratch.size / 2 - 1] + scratch[scratch.size / 2])
        }

        var cIdx = 0
        for (i in segStart..segEnd) {
            val yi = yaw1Hz[i]
            if (!yi.isFinite()) return false
            val ti = rawSamples[i].timestampMs
            val theta = when {
                ti <= chordTs[0] -> med[0]
                ti >= chordTs[m - 1] -> med[m - 1]
                else -> {
                    while (cIdx + 1 < m && chordTs[cIdx + 1] < ti) cIdx++
                    val t0 = chordTs[cIdx]; val t1 = chordTs[cIdx + 1]
                    val f = if (t1 > t0) (ti - t0).toDouble() / (t1 - t0).toDouble() else 0.0
                    med[cIdx] + f * (med[cIdx + 1] - med[cIdx])
                }
            }
            psiOut[i] = wrapPi(yi + theta)
        }
        return true
    }

    private fun computeChordPathLength(
        gnssE: DoubleArray, gnssN: DoubleArray, gnssAcc: DoubleArray, a: Int, b: Int
    ): Double {
        var path = 0.0; var prevIdx = a; var fixes = 1
        for (k in a + 1..b) {
            if (gnssAcc[k].isFinite() && gnssAcc[k] <= HEADING_CHORD_MAX_ACC_M) {
                path += hypot(gnssE[k] - gnssE[prevIdx], gnssN[k] - gnssN[prevIdx])
                prevIdx = k; fixes++
            }
        }
        return if (fixes >= 3) path else 0.0
    }

    internal fun wrapPi(angleRad: Double): Double {
        var a = (angleRad + PI) % TWO_PI
        if (a < 0.0) a += TWO_PI
        return a - PI
    }
}
