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
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10RunningDynamicsEstimator
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarLiveRunningCadenceEstimator
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawSession
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryReader
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryChannel
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryRow
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.banalservice.odometry.AltitudeSource
import com.atrainingtracker.banalservice.odometry.AttFusedColdStartHelper
import com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion
import com.atrainingtracker.banalservice.odometry.CanopyFallbackDecision
import com.atrainingtracker.banalservice.odometry.CanopyHeadingRecoveryHelper
import com.atrainingtracker.banalservice.odometry.DirectedGnssBaselineEstimator
import com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.ImpactGatedAttitudeEstimator
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.KinematicDistanceIntegrator
import com.atrainingtracker.banalservice.odometry.KinematicSportTypeDiscriminator
import com.atrainingtracker.banalservice.odometry.MultisportHardwareSignals
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.MultisportTransitionDetector
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.PocketWalkingPdrEstimator
import com.atrainingtracker.banalservice.odometry.QuaternionGyroProjector
import com.atrainingtracker.banalservice.odometry.RawAltitudeSample
import com.atrainingtracker.banalservice.odometry.RawOdometrySample
import com.atrainingtracker.banalservice.odometry.SmartphoneImuCadenceEstimator
import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimator
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import com.atrainingtracker.banalservice.odometry.VehicleDrivingDetector
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.banalservice.odometry.VehicleDrivingTelemetry
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker
import com.atrainingtracker.banalservice.odometry.WorldYawRateLatchIntegrator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-JVM deterministic offline simulation and replay harness ingesting `.phone_raw.csv.gz`
 * (`ATT-9348`) and `.polar_raw.csv.gz` (`ATT-8019`) workout sidecars and driving production
 * pure-Kotlin estimators end-to-end without Android framework dependencies
 * (REQ-EXP-046.2, REQ-EXP-046.3, ATT-9349).
 */
object OfflineTelemetryReplayHarness {

    // Pure-JVM mirror constants matching live AttFusedVerticalController (REQ-EXP-052.2, REQ-EXP-052.3, REQ-FIL-104.3).
    private const val BARO_AGGREGATION_WINDOW_MS = 950L
    private const val UNANCHORED_PUBLICATION_GRACE_MS = 90_000L
    private const val ASCENT_DESCENT_HYSTERESIS_METERS = ExtendedRtsAltitudeSlopeSmoother.ASCENT_DESCENT_HYSTERESIS_METERS

    private sealed interface ReplayEvent {
        val tRelMs: Long
        val sourceOrder: Int
        val seqIndex: Int
    }

    private data class PhoneEvent(
        override val tRelMs: Long,
        override val seqIndex: Int,
        val row: PhoneRawTelemetryRow
    ) : ReplayEvent {
        override val sourceOrder: Int = 0
    }

    private data class PolarEvent(
        override val tRelMs: Long,
        override val sourceOrder: Int,
        override val seqIndex: Int,
        val isVerity: Boolean,
        val row: RawTelemetryRow
    ) : ReplayEvent

    private data class CadenceAccumulator(val sourceName: String) {
        private val values = ArrayList<Double>()
        val bySecond = LinkedHashMap<Long, Double>()

        fun add(sec: Long, spm: Double) {
            if (!spm.isFinite() || spm <= 0.0) return
            values.add(spm)
            bySecond[sec] = spm
        }

        fun toStats(): CadenceStats {
            if (values.isEmpty()) {
                return CadenceStats(sourceName, 0, null, null, null)
            }
            var sum = 0.0
            var minV = Double.POSITIVE_INFINITY
            var maxV = Double.NEGATIVE_INFINITY
            for (v in values) {
                sum += v
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
            return CadenceStats(sourceName, values.size, sum / values.size, minV, maxV)
        }
    }

    /**
     * Replays the given [inputs] deterministically and returns the quantitative scorecard + 1-Hz series.
     */
    fun replay(inputs: ReplayInputs): OfflineReplayResult {
        val phoneArchive = inputs.phoneRawFile?.let { PhoneRawTelemetryReader.readAll(it) }
        val polarSessions = inputs.polarRawFiles.map { PolarRawTelemetryReader.readFile(it) }
        return replayParsed(
            phoneRows = phoneArchive?.rows.orEmpty(),
            polarSessions = polarSessions,
            config = inputs.config
        )
    }

    /**
     * Replays already-parsed phone and Polar rows deterministically (useful for fast pure-JVM tests).
     */
    fun replayParsed(
        phoneRows: List<PhoneRawTelemetryRow>,
        polarSessions: List<PolarRawSession>,
        config: ReplayConfig = ReplayConfig()
    ): OfflineReplayResult {
        val merged = mergeChronologically(phoneRows, polarSessions)
        if (merged.isEmpty()) {
            return emptyResult()
        }

        val classifier = PhoneCarriageClassifier(sportSpeedPriors = config.sportSpeedPriors)
        val gyroProjector = QuaternionGyroProjector(); val attitudeEstimator = ImpactGatedAttitudeEstimator()
        val pocketWalkingPdr = PocketWalkingPdrEstimator(); val tmpAttQuat = DoubleArray(4)
        val sportDiscriminator = KinematicSportTypeDiscriminator(sportSpeedPriors = config.sportSpeedPriors)
        val multisportDetector = MultisportTransitionDetector(sportSpeedPriors = config.sportSpeedPriors)
        val vehicleDrivingDetector = VehicleDrivingDetector(sportSpeedPriors = config.sportSpeedPriors)
        val vehicleDrivingEvents = ArrayList<VehicleDrivingEvent>()
        val odometryEkf = UnicycleOdometryEkf(recordSnapshots = true)
        val wheelFreshnessTracker = WheelSpeedFreshnessTracker()
        val coldStartHelper = AttFusedColdStartHelper()
        val directedBaselineEstimator = DirectedGnssBaselineEstimator()
        val kinematicDistanceIntegrator = KinematicDistanceIntegrator()
        val canopyRecoveryHelper = CanopyHeadingRecoveryHelper()
        var prevPublishedEkfE = Double.NaN
        var prevPublishedEkfN = Double.NaN
        var maxStepJumpForSec = 0.0
        val altitudeEkf = KinematicAltitudeSlopeEkf(
            is3StateMode = config.altitude3StateEnabled,
            qg = config.altitudeQg,
            qh = config.altitudeQh,
            rBaro = config.altitudeRBaro,
            rGps = config.altitudeRGps
        )

        val phoneCadenceAcc = CadenceAccumulator("PhoneIMU")
        val h10CadenceAcc = CadenceAccumulator("PolarH10")
        val verityCadenceAcc = CadenceAccumulator("PolarVerity")

        var currentSec = 0L
        var lastPhoneCadence: Double? = null
        var phoneTotalStrides = 0
        var lastEstimatorStrides = 0
        var lastH10Cadence: Double? = null
        var lastVerityCadence: Double? = null
        var lastH10Vo: Double? = null
        var lastH10Gct: Double? = null
        val h10VoValues = ArrayList<Double>()
        val h10GctValues = ArrayList<Double>()
        var lastPhoneVo: Double? = null
        var lastPhoneGct: Double? = null
        var lastPhoneGctb: Double? = null
        val phoneVoValues = ArrayList<Double>()
        val phoneGctValues = ArrayList<Double>()

        var hasRotVec = false
        val rotVec = FloatArray(4)
        var lastGyroMs = Long.MIN_VALUE
        var lastGyroNs = Long.MIN_VALUE
        val originElapsedNs = if (phoneRows.isNotEmpty()) phoneRows.minOf { it.elapsedRealtimeNs } else Long.MIN_VALUE
        var lastTRelNs = 0L
        val yawLatchIntegrator = WorldYawRateLatchIntegrator()
        var latchedWorldYawRate = 0.0
        var sportHint = SportContextHint.UNKNOWN
        var resolvedStateSport = BSportType.UNKNOWN
        var cadenceSportHint = SportContextHint.UNKNOWN
        var currentMode = PhoneCarriageMode.UNKNOWN
        var lastInferredSport = BSportType.UNKNOWN
        var lastClassifyMs = Long.MIN_VALUE
        var lastMultisportTickMs = Long.MIN_VALUE
        var multisportTransitionCount = 0
        var lastWheelMs = Long.MIN_VALUE
        var hasEverSeenWheel = false
        var lastTrustedGnssSpd = Double.NaN; var lastTrustedGnssTsMs = Long.MIN_VALUE; var lastTrustedGnssAcc = Double.POSITIVE_INFINITY
        fun freshGnssForBraking(nowMs: Long, maxAccM: Double = UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS): Double =
            if (lastTrustedGnssTsMs != Long.MIN_VALUE && lastTrustedGnssSpd.isFinite() && lastTrustedGnssSpd >= 0.0 &&
                lastTrustedGnssAcc.isFinite() && lastTrustedGnssAcc <= maxAccM && (nowMs - lastTrustedGnssTsMs) in 0L..2_000L
            ) lastTrustedGnssSpd else Double.NaN
        fun isBrakingCorroborated(g: Double, w: Double, frozen: Boolean): Boolean =
            WheelSpeedFreshnessTracker.isCorroboratedBraking(g, w, frozen)
        var hasStepEvent = false

        lateinit var phoneCadenceEstimator: SmartphoneImuCadenceEstimator
        phoneCadenceEstimator = SmartphoneImuCadenceEstimator(
            onCadence = { spm ->
                if (spm == null) {
                    lastPhoneCadence = null
                } else if (spm.isFinite() && spm > 0.0) {
                    lastPhoneCadence = spm
                    phoneCadenceAcc.add(currentSec, spm)
                }
            },
            onStride = { total ->
                val stridesAllowed = cadenceSportHint == SportContextHint.RUNNING ||
                    (cadenceSportHint == SportContextHint.UNKNOWN && phoneCadenceEstimator.isRunningOrWalkingActive)
                if (stridesAllowed) {
                    phoneTotalStrides += (total - lastEstimatorStrides).coerceAtLeast(0)
                }
                lastEstimatorStrides = total
            }
        )
        val h10CadenceEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.H10_CHEST,
            onCadence = { spm ->
                if (spm.isFinite() && spm > 0.0) {
                    lastH10Cadence = spm
                    h10CadenceAcc.add(currentSec, spm)
                }
            }
        )
        val verityCadenceEstimator = PolarLiveRunningCadenceEstimator(
            mode = PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM,
            onCadence = { spm ->
                if (spm.isFinite() && spm > 0.0) {
                    lastVerityCadence = spm
                    verityCadenceAcc.add(currentSec, spm)
                }
            }
        )
        val h10RunningDynamics = PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = { vo ->
                if (vo != null && vo.isFinite() && vo > 0.0) {
                    lastH10Vo = vo
                    h10VoValues.add(vo)
                }
            },
            onGroundContactTime = { gct ->
                if (gct != null && gct.isFinite() && gct > 0.0) {
                    lastH10Gct = gct
                    h10GctValues.add(gct)
                }
            }
        )
        val phoneRunningDynamics = SmartphoneRunningDynamicsEstimator(
            onVerticalOscillation = { vo ->
                if (vo == null) {
                    lastPhoneVo = null
                } else if (vo.isFinite() && vo > 0.0) {
                    lastPhoneVo = vo
                    phoneVoValues.add(vo)
                }
            },
            onGroundContactTime = { gct ->
                if (gct == null) {
                    lastPhoneGct = null
                } else if (gct.isFinite() && gct > 0.0) {
                    lastPhoneGct = gct
                    phoneGctValues.add(gct)
                }
            },
            onGroundContactBalance = { gctb ->
                lastPhoneGctb = gctb?.takeIf { it.isFinite() }
            }
        )

        var refLat: Double? = null
        var refLon: Double? = null
        var lastGnssLat: Double? = null
        var lastGnssLon: Double? = null
        var lastGnssAlt: Double? = null
        var lastGnssSpeed: Double? = null
        var lastGnssBearing: Double? = null
        var lastGnssAcc: Double? = null
        var lastGnssMs = Long.MIN_VALUE
        var lastFreshMovingGnssMs = Long.MIN_VALUE
        var outageZuptApplied = false
        var lastFootstrikePollMs = Long.MIN_VALUE
        var cachedFootstrikeActive = false
        var lastGnssAltMs = Long.MIN_VALUE
        var lastGnssAltAcc: Double? = null
        var lastWheelSpeed: Double? = null
        var lastBaroAltM: Double = Double.NaN
        var lastFilteredBaroAltM: Double = Double.NaN
        val baroBucket = BarometricBucketDispersion()
        val baroFilter = BarometricAltitudeFilter()
        var firstBaroMs = -1L
        var lastBaroEmitMs = -1L
        var lastBaroBucketMs = -1L
        val useAdaptiveCarriageRBaro = config.altitudeRBaro == KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO
        var effectiveRBaro = config.altitudeRBaro

        val accRestTs = ArrayDeque<Long>()
        val accRestMag = ArrayDeque<Double>()
        fun recordAccRestSample(x: Double, y: Double, z: Double, tMs: Long) {
            val mag = sqrt(x * x + y * y + z * z)
            if (!mag.isFinite()) return
            accRestTs.addLast(tMs)
            accRestMag.addLast(mag)
            val cutoff = tMs - 2_000L
            while (accRestTs.isNotEmpty() && accRestTs.first() < cutoff) {
                accRestTs.removeFirst()
                accRestMag.removeFirst()
            }
        }
        fun isAccelAtRest(tMs: Long): Boolean {
            val cutoff = tMs - 2_000L
            while (accRestTs.isNotEmpty() && accRestTs.first() < cutoff) {
                accRestTs.removeFirst()
                accRestMag.removeFirst()
            }
            if (accRestMag.size < 3) return false
            if (abs(tMs - accRestTs.last()) > 1_000L) return false
            var sum = 0.0
            for (m in accRestMag) sum += m
            val mean = sum / accRestMag.size
            var sq = 0.0
            for (m in accRestMag) { val d = m - mean; sq += d * d }
            return (sq / accRestMag.size) <= 0.05
        }

        var ekfTotalDistanceM = 0.0
        var lastAltStepMs = Long.MIN_VALUE
        var ekfAscentDescentAnchorAlt = Double.NaN
        var ekfAscentM = 0.0
        var ekfDescentM = 0.0
        var ekfMinSlopePct = Double.POSITIVE_INFINITY
        var ekfMaxSlopePct = Double.NEGATIVE_INFINITY

        var firstMotionCueMs: Long? = null
        var firstDetectedMotionMs: Long? = null

        val modeCounts = LinkedHashMap<PhoneCarriageMode, Int>()
        var transitions = 0
        var lastRecordedModeForTransitions: PhoneCarriageMode? = null

        val rawOdometry1Hz = ArrayList<RawOdometrySample>()
        val rawAltitude1Hz = ArrayList<RawAltitudeSample>()
        val liveSeries1Hz = ArrayList<OneHzReplayRow>()
        var nextEmitSec = 0L

        var phoneEvents = 0
        var polarEvents = 0
        val lastTRelMs = merged.last().tRelMs

        // REQ-EXP-047.3 (ATT-9604): Resolve active GNSS stream and deduplicate exact legacy v1 duplicates.
        val activeGnssChannel = when (config.gnssSource) {
            ReplayGnssSource.GPS -> PhoneRawChannel.GNSS
            ReplayGnssSource.FUSED -> PhoneRawChannel.GNSS_FUSED
            ReplayGnssSource.AUTO -> if (phoneRows.any { it.channel == PhoneRawChannel.GNSS }) {
                PhoneRawChannel.GNSS
            } else {
                PhoneRawChannel.GNSS_FUSED
            }
        }
        var hasLastAcceptedGnss = false
        var lastAcceptedGnssElapsedNs = 0L
        var lastAcceptedGnssEpochMs = 0L
        var lastAcceptedGnssLat = Double.NaN
        var lastAcceptedGnssLon = Double.NaN

        fun advanceAltitudePredict(tMs: Long) {
            if (!altitudeEkf.isInitialized) return
            if (lastAltStepMs != Long.MIN_VALUE && tMs > lastAltStepMs) {
                val dt = (tMs - lastAltStepMs) / 1000.0
                if (dt in 0.001..10.0) {
                    val v = if (currentMode.profile.forceStationaryPinning) {
                        0.0
                    } else {
                        odometryEkf.speedMps.coerceAtLeast(0.0)
                    }
                    altitudeEkf.predict(dt, v, v * dt)
                }
            }
            if (lastAltStepMs == Long.MIN_VALUE || tMs > lastAltStepMs) {
                lastAltStepMs = tMs
            }
        }

        fun recordEkfAltitude(tMs: Long) {
            if (!altitudeEkf.isInitialized) return
            if (lastAltStepMs == Long.MIN_VALUE) lastAltStepMs = tMs
            // Mirror live AttFusedVerticalController unanchored 3-State publication grace (REQ-FIL-063.1, REQ-FIL-104.3).
            if (altitudeEkf.is3StateMode &&
                !altitudeEkf.hasReferenceAnchor &&
                firstBaroMs >= 0L &&
                (tMs - firstBaroMs) in 0L until UNANCHORED_PUBLICATION_GRACE_MS
            ) {
                return
            }
            val curAlt = altitudeEkf.altitude
            if (!curAlt.isFinite()) return
            // Mirror live 2.0 m anchor-based elevation hysteresis deadband (REQ-FIL-020.2, REQ-EXP-052.3).
            if (ekfAscentDescentAnchorAlt.isNaN()) {
                ekfAscentDescentAnchorAlt = curAlt
            } else {
                val deltaFromAnchor = curAlt - ekfAscentDescentAnchorAlt
                if (deltaFromAnchor >= ASCENT_DESCENT_HYSTERESIS_METERS) {
                    ekfAscentM += deltaFromAnchor
                    ekfAscentDescentAnchorAlt = curAlt
                } else if (deltaFromAnchor <= -ASCENT_DESCENT_HYSTERESIS_METERS) {
                    ekfDescentM += -deltaFromAnchor
                    ekfAscentDescentAnchorAlt = curAlt
                }
            }
        }

        fun ingestFilteredBaro(repAltM: Double, tMs: Long, dispersionVarM2: Double) {
            val profile = currentMode.profile
            if (useAdaptiveCarriageRBaro) {
                effectiveRBaro += 0.35 * (profile.rBaroM2 - effectiveRBaro)
                if (abs(profile.rBaroM2 - effectiveRBaro) < 0.01) {
                    effectiveRBaro = profile.rBaroM2
                }
                effectiveRBaro = max(0.1, effectiveRBaro)
            }
            baroFilter.setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
            val speed = if (profile.forceStationaryPinning) 0.0 else odometryEkf.speedMps.coerceAtLeast(0.0)
            val slewSpeed = if (dispersionVarM2 > 0.0) 0.0 else speed
            val slewAlt = baroFilter.filterSlewOnly(repAltM, tMs, slewSpeed)
            lastFilteredBaroAltM = slewAlt
            val isStandstill = profile.forceStationaryPinning || speed < altitudeEkf.standstillSpeedThresholdMps
            val varBaro = effectiveRBaro + BarometricBucketDispersion.ekfEffectiveDispersionVarM2(dispersionVarM2)
            advanceAltitudePredict(tMs)
            altitudeEkf.updateBarometer(
                baroAltM = slewAlt,
                varBaro = varBaro,
                isStandstill = isStandstill,
                speedMps = speed
            )
            recordEkfAltitude(tMs)
        }

        fun hasActiveLocomotion(tMs: Long): Boolean {
            if (currentMode.profile.forceStationaryPinning) return false
            if (classifier.currentStepFrequencyHz(tMs) != null) return true
            if (currentMode == PhoneCarriageMode.WALKING_TRANSITION && pocketWalkingPdr.isConfirmedWalking(tMs)) return true
            if (lastFootstrikePollMs == Long.MIN_VALUE || tMs < lastFootstrikePollMs ||
                (tMs - lastFootstrikePollMs) >= KinematicDistanceIntegrator.OUTAGE_LOCOMOTION_POLL_INTERVAL_MS
            ) {
                cachedFootstrikeActive = classifier.hasActiveRunFootstrike(tMs)
                lastFootstrikePollMs = tMs
            }
            return cachedFootstrikeActive
        }

        fun emitUpToSecond(targetSec: Long) {
            while (nextEmitSec <= targetSec) {
                val secMs = nextEmitSec * 1_000L
                // Mirror live AttFusedVerticalController.flushPendingBaroBucketIfDue (REQ-EXP-052.2, REQ-FIL-097.4).
                if (!baroBucket.isBucketEmpty &&
                    lastBaroEmitMs >= 0L &&
                    secMs - lastBaroEmitMs >= BARO_AGGREGATION_WINDOW_MS
                ) {
                    val flushTimestampMs = lastBaroBucketMs
                    if (secMs - lastBaroBucketMs > BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
                        baroBucket.reset()
                        lastBaroEmitMs = -1L
                        lastBaroBucketMs = -1L
                    } else {
                        val flushSpeed = if (currentMode.profile.forceStationaryPinning) {
                            0.0
                        } else {
                            odometryEkf.speedMps.coerceAtLeast(0.0)
                        }
                        val flushed = baroBucket.flushBucket(flushTimestampMs, flushSpeed)
                        lastBaroEmitMs = flushTimestampMs
                        if (flushed != null) {
                            ingestFilteredBaro(flushed.representativeAltitudeM, flushTimestampMs, flushed.dispersionVarM2)
                        }
                    }
                }

                val wheelEvalEmit = wheelFreshnessTracker.evaluateAt(secMs, 2.136, freshGnssForBraking(secMs))
                val pocketStatEmit = pocketWalkingPdr.isStationaryPinningActive(
                    secMs, currentMode, wheelEvalEmit.isAnyWheelFreshlyMoving,
                    vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                )
                val outageZuptEmit = pocketStatEmit || KinematicDistanceIntegrator.shouldForceOutageZupt(
                    secMs, lastFreshMovingGnssMs, currentMode.profile.forceStationaryPinning,
                    wheelEvalEmit.isAnyWheelFreshlyMoving
                ) { hasActiveLocomotion(secMs) }
                val freezeEmit = outageZuptEmit &&
                    (odometryEkf.speedMps > 0.0 || lastFreshMovingGnssMs != Long.MIN_VALUE || outageZuptApplied)
                val isStatEmit = freezeEmit || (currentMode.profile.forceStationaryPinning &&
                    !wheelEvalEmit.isAnyWheelFreshlyMoving && odometryEkf.speedMps <= 0.25) ||
                    (wheelEvalEmit.isWheelConfirmedStationary && (lastGnssSpeed == null || lastGnssSpeed!! <= 0.6))
                val speed = if (isStatEmit) 0.0 else odometryEkf.speedMps.coerceAtLeast(0.0)
                val liveDistAtSec = ekfTotalDistanceM + kinematicDistanceIntegrator.currentPendingDistanceMeters()
                val slopePct = if (altitudeEkf.isInitialized) altitudeEkf.slope * 100.0 else 0.0
                val altM = if (altitudeEkf.isInitialized) altitudeEkf.altitude else (lastGnssAlt ?: 0.0)

                if (altitudeEkf.isInitialized) {
                    if (slopePct < ekfMinSlopePct) ekfMinSlopePct = slopePct
                    if (slopePct > ekfMaxSlopePct) ekfMaxSlopePct = slopePct
                }

                modeCounts[currentMode] = (modeCounts[currentMode] ?: 0) + 1
                if (lastRecordedModeForTransitions != null && lastRecordedModeForTransitions != currentMode) {
                    transitions++
                }
                lastRecordedModeForTransitions = currentMode

                val gnssFresh = lastGnssMs != Long.MIN_VALUE &&
                    (secMs - lastGnssMs) <= ExtendedRtsOdometrySmoother.MAX_ACTIVE_SAMPLE_GAP_MS
                val wheelSpeedEmit = when {
                    wheelEvalEmit.isAnyWheelFreshlyMoving -> lastWheelSpeed
                    wheelEvalEmit.isWheelConfirmedStationary -> 0.0
                    else -> null
                }
                rawOdometry1Hz.add(
                    RawOdometrySample(
                        timestampMs = secMs,
                        latitude = if (gnssFresh) lastGnssLat else null,
                        longitude = if (gnssFresh) lastGnssLon else null,
                        speedMps = if (gnssFresh) lastGnssSpeed else null,
                        bearingDeg = if (gnssFresh) lastGnssBearing else null,
                        accuracyMeters = if (gnssFresh) lastGnssAcc else null,
                        worldYawRateRadPerSec = latchedWorldYawRate,
                        wheelSpeedMps = wheelSpeedEmit,
                        carriageMode = currentMode,
                        wheelStoppedConfirmed = wheelEvalEmit.isWheelConfirmedStationary
                    )
                )

                val gnssAltFresh = lastGnssAltMs != Long.MIN_VALUE &&
                    (secMs - lastGnssAltMs) <= ExtendedRtsAltitudeSlopeSmoother.MAX_ACTIVE_SAMPLE_GAP_MS
                val freshRef = if (gnssAltFresh) lastGnssAlt else null
                val altInput = when {
                    lastFilteredBaroAltM.isFinite() -> lastFilteredBaroAltM
                    lastBaroAltM.isFinite() -> lastBaroAltM
                    freshRef != null -> freshRef
                    else -> Double.NaN
                }
                if (altInput.isFinite()) {
                    val pinned = currentMode.profile.forceStationaryPinning
                    val altSpeed = if (pinned) 0.0 else speed
                    rawAltitude1Hz.add(
                        RawAltitudeSample(
                            timestampMs = secMs,
                            rawAltitudeM = altInput,
                            referenceAltitudeM = freshRef,
                            smoothedSpeedMps = altSpeed,
                            isStandstill = pinned || altSpeed < 0.3,
                            carriageMode = currentMode,
                            referenceIsGps = freshRef != null,
                            referenceAccuracyMeters = if (freshRef != null) lastGnssAltAcc else null
                        )
                    )
                }

                liveSeries1Hz.add(
                    OneHzReplayRow(
                        elapsedSec = nextEmitSec,
                        carriageMode = currentMode,
                        inferredSport = lastInferredSport,
                        ekfSpeedMps = speed,
                        ekfDistanceM = liveDistAtSec,
                        ekfAltitudeM = altM,
                        ekfSlopePct = slopePct,
                        ertsSpeedMps = null,
                        ertsAltitudeM = null,
                        ertsSlopePct = null,
                        phoneCadenceSpm = lastPhoneCadence,
                        polarH10CadenceSpm = lastH10Cadence,
                        polarVerityCadenceSpm = lastVerityCadence,
                        h10VoCm = lastH10Vo,
                        h10GctMs = lastH10Gct,
                        phoneVoCm = lastPhoneVo,
                        phoneGctMs = lastPhoneGct,
                        phoneGctBalancePct = lastPhoneGctb,
                        ekfStepJumpM = maxStepJumpForSec
                    )
                )
                maxStepJumpForSec = 0.0

                nextEmitSec++
            }
        }

        fun syncCadenceSportHint(tMs: Long) {
            // Mirror production Tier 3 (kinematic) > Tier 4 (STATE auto-resolved) precedence (REQ-FIL-046.1).
            val effectiveSport = if (lastInferredSport != BSportType.UNKNOWN) lastInferredSport else resolvedStateSport
            val nextCadenceHint = SportContextHint.fromBSportType(effectiveSport)
            if (nextCadenceHint != cadenceSportHint) {
                cadenceSportHint = nextCadenceHint
                phoneCadenceEstimator.onModeOrSportChanged(currentMode, cadenceSportHint, tMs)
            }
        }

        fun updateCarriageIfDue(tMs: Long, force: Boolean) {
            if (!force && lastClassifyMs != Long.MIN_VALUE && (tMs - lastClassifyMs) < 1_000L) return
            lastClassifyMs = tMs
            classifier.setSportContext(sportHint)
            val newMode = classifier.classify(tMs)
            val inferred = sportDiscriminator.onCarriageMode(newMode, tMs)
            if (inferred != BSportType.UNKNOWN) lastInferredSport = inferred
            if (lastMultisportTickMs == Long.MIN_VALUE || (tMs > lastMultisportTickMs && (tMs - lastMultisportTickMs) >= 1_000L)) {
                lastMultisportTickMs = tMs
                val activeBikeHw = lastWheelSpeed != null && lastWheelSpeed!! > 0.3 &&
                    lastWheelMs != Long.MIN_VALUE && (tMs - lastWheelMs) <= 3_000L
                val hwSignals = MultisportHardwareSignals(
                    hasActiveBikeHardware = activeBikeHw,
                    hardwareSportType = if (hasEverSeenWheel) BSportType.BIKE else BSportType.UNKNOWN
                )
                val secInt = (tMs / 1_000L).toInt()
                val tickAnchor = MultisportTelemetryAnchor(tMs, secInt, secInt, ekfTotalDistanceM)
                val footstrikeActive = classifier.hasActiveRunFootstrike(tMs)
                val ev = multisportDetector.onTick(
                    carriageMode = newMode,
                    kinematicSport = lastInferredSport,
                    hardwareSignals = hwSignals,
                    anchor = tickAnchor,
                    isTracking = true,
                    isPausedOrAutoPaused = false,
                    isUserSportLocked = false,
                    hasActiveRunFootstrike = footstrikeActive
                )
                if (ev != null) multisportTransitionCount++
                val effectiveSport = if (lastInferredSport != BSportType.UNKNOWN) {
                    lastInferredSport
                } else {
                    resolvedStateSport
                }
                val vdAlt = if (altitudeEkf.isInitialized) altitudeEkf.altitude else lastGnssAlt
                val vdAltSrc = when {
                    altitudeEkf.isInitialized -> AltitudeSource.FUSED_OR_BARO_MSL
                    lastGnssAlt != null -> AltitudeSource.GNSS_WGS84
                    else -> AltitudeSource.NONE
                }
                val vdEvent = vehicleDrivingDetector.onTick(
                    VehicleDrivingTelemetry(
                        carriageMode = newMode,
                        sportContext = effectiveSport,
                        isUserSportLocked = false,
                        hardwareSignals = hwSignals,
                        anchor = tickAnchor,
                        isTracking = true,
                        isPausedOrAutoPaused = false,
                        monotonicTimestampMs = tMs,
                        altitudeM = vdAlt,
                        altitudeSource = vdAltSrc,
                        fusedSlopePercent = if (altitudeEkf.isInitialized) altitudeEkf.slope * 100.0 else null,
                        hasActiveRunFootstrike = footstrikeActive,
                        gyroRmsRadPerSec = sportDiscriminator.latestGyroRmsRadPerSec(tMs),
                        impactRmsMps2 = sportDiscriminator.latestImpactRmsMps2(tMs)
                    )
                )
                if (vdEvent != null) vehicleDrivingEvents.add(vdEvent)
            }
            syncCadenceSportHint(tMs)
            if (canopyRecoveryHelper.observeCarriageMode(newMode)) {
                odometryEkf.unlockHeadingCovariance(timestampMs = tMs)
                coldStartHelper.resetHeadingAnchor()
            }
            if (newMode != currentMode) {
                currentMode = newMode
                phoneCadenceEstimator.onModeOrSportChanged(currentMode, cadenceSportHint, tMs)
                phoneRunningDynamics.onCarriageModeChanged(currentMode)
            }
        }

        fun resolveYawWindowSec(tMs: Long): Double = if (currentMode == PhoneCarriageMode.RUN_BICEP_ARM) {
            val fStep = classifier.currentStepFrequencyHz(tMs)
            if (fStep != null && fStep > 1.5) (2.0 / fStep).coerceIn(1.0, 2.0) else currentMode.profile.yawWindowSec
        } else currentMode.profile.yawWindowSec

        fun noteMotion(tMs: Long) {
            if (firstDetectedMotionMs == null && odometryEkf.speedMps >= config.motionSpeedThresholdMps) {
                firstDetectedMotionMs = tMs
            }
        }

        for (ev in merged) {
            val tMs = ev.tRelMs
            currentSec = tMs / 1_000L
            if (currentSec > nextEmitSec) {
                emitUpToSecond(currentSec - 1L)
            }

            when (ev) {
                is PhoneEvent -> {
                    phoneEvents++
                    val r = ev.row
                    val tRelNs = if (r.elapsedRealtimeNs > 0L && originElapsedNs > 0L) {
                        max(0L, r.elapsedRealtimeNs - originElapsedNs)
                    } else {
                        tMs * KinematicDistanceIntegrator.NS_PER_MS
                    }
                    if (tRelNs > lastTRelNs) lastTRelNs = tRelNs
                    when (r.channel) {
                        PhoneRawChannel.ACC -> {
                            recordAccRestSample(r.v0, r.v1, r.v2, tMs)
                            attitudeEstimator.ingestAccelerometer(r.v0, r.v1, r.v2, tMs)
                            pocketWalkingPdr.ingestAccelerometer(
                                r.v0, r.v1, r.v2, tMs, if (attitudeEstimator.copyQuaternion(tmpAttQuat)) tmpAttQuat else null
                            )
                            sportDiscriminator.onAccSample(r.v0, r.v1, r.v2, tMs)
                            classifier.ingestAccelerometer(r.v0, r.v1, r.v2, tMs)
                            phoneCadenceEstimator.onAccSample(r.v0, r.v1, r.v2, tMs, currentMode, cadenceSportHint)
                            phoneRunningDynamics.onAccSample(
                                r.v0, r.v1, r.v2, tMs, currentMode, lastPhoneCadence?.times(2.0)
                            )
                            updateCarriageIfDue(tMs, force = false)
                        }
                        PhoneRawChannel.ROTVEC -> {
                            rotVec[0] = r.v0.toFloat()
                            rotVec[1] = r.v1.toFloat()
                            rotVec[2] = r.v2.toFloat()
                            rotVec[3] = r.v3.toFloat()
                            hasRotVec = true; attitudeEstimator.seedInitialRotationVector(rotVec)
                            classifier.ingestRotationVector(rotVec, tMs)
                            if (canopyRecoveryHelper.recordRotationVectorAndCheckShift(rotVec, currentMode, tMs)) {
                                odometryEkf.unlockHeadingCovariance(timestampMs = tMs)
                                coldStartHelper.resetHeadingAnchor()
                            }
                            phoneRunningDynamics.onRotationVector(rotVec, tMs)
                        }
                        PhoneRawChannel.GYRO -> {
                            val gyroDt = if (lastGyroMs != Long.MIN_VALUE) (tMs - lastGyroMs) / 1000.0 else 0.02
                            val dampTau = ImpactGatedAttitudeEstimator.resolveSwingDampingTauSec(currentMode)
                            val estYaw = attitudeEstimator.stepGyroAndProjectYawRate(r.v0, r.v1, r.v2, gyroDt, tMs, dampTau)
                            val rotYaw = if (hasRotVec) gyroProjector.projectYawRate(
                                rotVec, floatArrayOf(r.v0.toFloat(), r.v1.toFloat(), r.v2.toFloat())
                            ) else r.v2
                            val rawYaw = if (estYaw.isFinite()) estYaw else rotYaw
                            val pdrQuat = if (attitudeEstimator.copyQuaternion(tmpAttQuat)) tmpAttQuat else null
                            val yawRate = pocketWalkingPdr.ingestGyroAndSmoothYaw(
                                r.v0, r.v1, r.v2, rawYaw, gyroDt, tMs, currentMode, pdrQuat
                            )
                            val rawMag = sqrt(r.v0 * r.v0 + r.v1 * r.v1 + r.v2 * r.v2)
                            classifier.ingestGyro(rotYaw, rawMag, tMs)
                            sportDiscriminator.onGyroSample(rawMag, tMs)
                            phoneCadenceEstimator.onGyroSample(r.v0, r.v1, r.v2, tMs, currentMode, cadenceSportHint)
                            phoneRunningDynamics.onGyroscope(r.v0, r.v1, r.v2, tMs)
                            val wheelStateGyro = wheelFreshnessTracker.evaluateAt(tMs, 2.136, freshGnssForBraking(tMs))
                            if (wheelStateGyro.shouldNotifyClassifierZero) {
                                classifier.ingestWheelSpeed(0.0, tMs)
                            }
                            if (lastGyroMs != Long.MIN_VALUE && tMs > lastGyroMs) {
                                val dt = (tMs - lastGyroMs) / 1000.0
                                if (dt in 0.001..0.5) {
                                    val isGlance = currentMode.profile.enableGlanceGating &&
                                        classifier.isGlanceActive(tMs) && abs(yawRate) > 0.35
                                    if (!isGlance) {
                                        yawLatchIntegrator.recordSample(yawRate, dt, resolveYawWindowSec(tMs), tMs)
                                            ?.let { latchedWorldYawRate = it }
                                    }
                                    val isVeh = vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                                    val hasHwStepsGyro = currentMode == PhoneCarriageMode.WALKING_TRANSITION &&
                                        classifier.currentStepFrequencyHz(tMs) != null
                                    val pocketStatGyro = if (hasHwStepsGyro) false
                                    else pocketWalkingPdr.isStationaryPinningActive(
                                        tMs, currentMode, wheelStateGyro.isAnyWheelFreshlyMoving, isVeh
                                    )
                                    val outageZupt = pocketStatGyro || KinematicDistanceIntegrator.shouldForceOutageZupt(
                                        tMs, lastFreshMovingGnssMs, currentMode.profile.forceStationaryPinning,
                                        wheelStateGyro.isAnyWheelFreshlyMoving
                                    ) { hasActiveLocomotion(tMs) || hasHwStepsGyro }
                                    val shouldFreezeEkf = outageZupt &&
                                        (odometryEkf.speedMps > 0.0 || lastFreshMovingGnssMs != Long.MIN_VALUE || outageZuptApplied)
                                    if (shouldFreezeEkf) {
                                        if (odometryEkf.speedMps > 0.0 || !outageZuptApplied) {
                                            odometryEkf.applyZeroVelocityUpdate(tMs)
                                            outageZuptApplied = true
                                        }
                                        odometryEkf.predict(dt, yawRate, tMs, currentMode.profile.gyroNoiseScale, isStationary = true)
                                    } else {
                                        if (wheelStateGyro.hasStaleHeldWheel && wheelStateGyro.physicalUpperBoundSpeedMps.isFinite() &&
                                            currentMode != PhoneCarriageMode.WALKING_TRANSITION
                                        ) {
                                            odometryEkf.applySpeedUpperBound(wheelStateGyro.physicalUpperBoundSpeedMps, 0.25, tMs)
                                        }
                                        val pdrOut = pocketWalkingPdr.evaluateThrottledOutageSpeedPrior(
                                            tMs, lastFreshMovingGnssMs, currentMode, odometryEkf.speedMps,
                                            wheelStateGyro.isAnyWheelFreshlyMoving, isVeh
                                        )
                                        if (pdrOut != null) odometryEkf.updateSpeed(pdrOut.speedMps, pdrOut.speedVariance, tMs)
                                        odometryEkf.predict(dt, yawRate, tMs, currentMode.profile.gyroNoiseScale)
                                        if (pdrOut != null && refLat != null && refLon != null) {
                                            if (prevPublishedEkfE.isFinite() && prevPublishedEkfN.isFinite()) {
                                                val drJump = hypot(odometryEkf.eastMeters - prevPublishedEkfE, odometryEkf.northMeters - prevPublishedEkfN)
                                                if (drJump > maxStepJumpForSec) maxStepJumpForSec = drJump
                                            }
                                            prevPublishedEkfE = odometryEkf.eastMeters; prevPublishedEkfN = odometryEkf.northMeters
                                        }
                                    }
                                    val isStatPin = shouldFreezeEkf || (currentMode.profile.forceStationaryPinning &&
                                        !wheelStateGyro.isAnyWheelFreshlyMoving &&
                                        odometryEkf.speedMps <= 0.25)
                                    val wheelSuppresses6B = wheelStateGyro.isAnyWheelFreshlyMoving ||
                                        wheelStateGyro.hasStaleHeldWheel
                                    val kinDt = if (lastGyroNs != Long.MIN_VALUE && tRelNs > lastGyroNs) {
                                        (tRelNs - lastGyroNs) * 1e-9
                                    } else dt
                                    val gapFlush = kinematicDistanceIntegrator.onKinematicStepNs(
                                        odometryEkf.speedMps, kinDt, tRelNs, isStatPin, wheelSuppresses6B, isPaused = false
                                    )
                                    if (gapFlush > 0.0) ekfTotalDistanceM += gapFlush
                                    noteMotion(tMs)
                                }
                            }
                            lastGyroMs = tMs
                            lastGyroNs = tRelNs
                        }
                        PhoneRawChannel.BARO -> {
                            val altM = r.v1
                            if (altM.isFinite()) {
                                lastBaroAltM = altM
                                classifier.ingestBarometerAltitude(altM, tMs)
                                if (firstBaroMs < 0L || tMs < firstBaroMs) {
                                    firstBaroMs = tMs
                                }
                                val bucketSpeed = if (currentMode.profile.forceStationaryPinning) {
                                    0.0
                                } else {
                                    odometryEkf.speedMps.coerceAtLeast(0.0)
                                }
                                if (!altitudeEkf.isInitialized) {
                                    baroBucket.reset()
                                    baroBucket.addSample(altM, tMs)
                                    val flushed = baroBucket.flushBucket(tMs, bucketSpeed)
                                    lastBaroEmitMs = tMs
                                    lastBaroBucketMs = tMs
                                    if (flushed != null) {
                                        ingestFilteredBaro(flushed.representativeAltitudeM, tMs, flushed.dispersionVarM2)
                                    }
                                } else if (lastBaroEmitMs < 0L) {
                                    baroBucket.reset()
                                    baroBucket.addSample(altM, tMs)
                                    lastBaroEmitMs = tMs
                                    lastBaroBucketMs = tMs
                                } else {
                                    val skewFloorMs = max(lastBaroEmitMs, lastBaroBucketMs)
                                    val effTs = if (tMs < skewFloorMs) {
                                        if (tMs >= skewFloorMs - 500L) skewFloorMs else -1L
                                    } else {
                                        tMs
                                    }
                                    if (effTs < 0L || effTs - lastBaroEmitMs > BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
                                        val seedTs = if (effTs < 0L) tMs else effTs
                                        baroBucket.reset()
                                        baroBucket.addSample(altM, seedTs)
                                        lastBaroEmitMs = seedTs
                                        lastBaroBucketMs = seedTs
                                    } else {
                                        baroBucket.addSample(altM, effTs)
                                        lastBaroBucketMs = effTs
                                        if (effTs - lastBaroEmitMs >= BARO_AGGREGATION_WINDOW_MS) {
                                            val flushed = baroBucket.flushBucket(effTs, bucketSpeed)
                                            lastBaroEmitMs = effTs
                                            if (flushed != null) {
                                                ingestFilteredBaro(flushed.representativeAltitudeM, effTs, flushed.dispersionVarM2)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PhoneRawChannel.STEP -> {
                            if (!hasStepEvent) {
                                hasStepEvent = true
                                classifier.setStepDetectorRegistered(true)
                            }
                            if (firstMotionCueMs == null) firstMotionCueMs = tMs
                            classifier.ingestStepEvent(tMs)
                            sportDiscriminator.onStepDetected(tMs)
                            phoneCadenceEstimator.onStepDetected(tMs, currentMode, cadenceSportHint)
                        }
                        PhoneRawChannel.GNSS, PhoneRawChannel.GNSS_FUSED -> {
                            var blackoutFb: CanopyFallbackDecision? = null
                            if (r.channel != activeGnssChannel) {
                                if (config.gnssSource == ReplayGnssSource.AUTO &&
                                    activeGnssChannel == PhoneRawChannel.GNSS &&
                                    r.channel == PhoneRawChannel.GNSS_FUSED
                                ) {
                                    canopyRecoveryHelper.recordFallbackFusedFix(r.v0, r.v1, r.v3, r.v5, tMs)
                                    if (refLat != null && refLon != null) {
                                        val wSt = wheelFreshnessTracker.evaluateAt(tMs, 2.136)
                                        val isSt = pocketWalkingPdr.isConfirmedStationary(tMs) ||
                                            vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                                        blackoutFb = canopyRecoveryHelper.consumeBlackoutFallbackFusedFix(
                                            tMs, lastGnssMs, isSt, false, wSt.isWheelConfirmedStationary,
                                            isAccelAtRest(tMs), currentMode, pocketWalkingPdr.isConfirmedWalking(tMs)
                                        )
                                        if (blackoutFb != null && blackoutFb.fallbackSpeedMps.isFinite()) {
                                            classifier.ingestGnssSpeed(blackoutFb.fallbackSpeedMps, null, blackoutFb.effAccuracyMeters, tMs)
                                        }
                                    }
                                }
                                if (blackoutFb == null) continue
                            }
                            if (blackoutFb == null && hasLastAcceptedGnss &&
                                r.elapsedRealtimeNs == lastAcceptedGnssElapsedNs &&
                                r.epochMs == lastAcceptedGnssEpochMs &&
                                r.v0 == lastAcceptedGnssLat &&
                                r.v1 == lastAcceptedGnssLon
                            ) {
                                continue
                            }
                            val lat = r.v0; val lon = r.v1; val alt = r.v2; val spd = r.v3; val brg = r.v4; val acc = r.v5
                            val accValid = acc > 0.0 && acc <= config.gnssMaxAccuracyM
                            val gnssAltValid = blackoutFb == null && accValid &&
                                acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS && alt.isFinite()
                            val accTrustedRaw = blackoutFb == null && acc > 0.0 && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
                            val gnssDispSpeed = if (blackoutFb == null) {
                                directedBaselineEstimator.computeRawGnssDisplacementSpeedMps(lat, lon, acc, tMs)
                            } else null
                            val hasHwStepsGnss = classifier.currentStepFrequencyHz(tMs) != null
                            val accelAtRestGnss = isAccelAtRest(tMs)
                            val wheelStateGnss = wheelFreshnessTracker.evaluateAt(tMs, 2.136, freshGnssForBraking(tMs))
                            if (wheelStateGnss.shouldNotifyClassifierZero) classifier.ingestWheelSpeed(0.0, tMs)
                            val pdrWalkGnss = pocketWalkingPdr.isConfirmedWalking(tMs)
                            val pdrStatGnss = pocketWalkingPdr.isConfirmedStationary(tMs)
                            val hasDopplerZeroWalkMotion = blackoutFb == null && accTrustedRaw &&
                                spd.isFinite() && spd in 0.0..0.1 && !accelAtRestGnss &&
                                !wheelStateGnss.isWheelConfirmedStationary &&
                                (hasHwStepsGnss || pdrWalkGnss || ((gnssDispSpeed ?: 0.0) > 0.35 && !pdrStatGnss))
                            if (blackoutFb == null) {
                                hasLastAcceptedGnss = true; lastAcceptedGnssElapsedNs = r.elapsedRealtimeNs
                                lastAcceptedGnssEpochMs = r.epochMs; lastAcceptedGnssLat = lat; lastAcceptedGnssLon = lon
                                lastGnssMs = tMs; lastGnssLat = lat; lastGnssLon = lon
                                if (gnssAltValid) { lastGnssAlt = alt; lastGnssAltMs = tMs; lastGnssAltAcc = acc }
                                lastGnssSpeed = spd; lastGnssBearing = brg; lastGnssAcc = acc
                                if (spd >= config.motionSpeedThresholdMps && firstMotionCueMs == null) firstMotionCueMs = tMs
                                val classifierSpd = if (hasDopplerZeroWalkMotion && (gnssDispSpeed ?: 0.0) > 0.35) {
                                    min(gnssDispSpeed!!, 2.0)
                                } else spd
                                classifier.ingestGnssSpeed(
                                    classifierSpd, if (brg.isFinite()) brg else null, if (acc.isFinite()) acc else null, tMs,
                                    if (accValid) lat else null, if (accValid) lon else null
                                )
                                vehicleDrivingDetector.onGnssSample(
                                    if (spd.isFinite()) spd else null, if (acc.isFinite()) acc else null,
                                    if (alt.isFinite()) alt else null,
                                    if (alt.isFinite()) AltitudeSource.GNSS_WGS84 else AltitudeSource.NONE, tMs
                                )
                                updateCarriageIfDue(tMs, force = true)
                                if (accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS) {
                                    val inferred = sportDiscriminator.onSpeedSample(spd, tMs, accuracyMeters = acc)
                                    if (inferred != BSportType.UNKNOWN) { lastInferredSport = inferred; syncCadenceSportHint(tMs) }
                                }
                            }

                            if (accTrustedRaw && spd.isFinite() && spd >= 0.0) {
                                lastTrustedGnssSpd = spd; lastTrustedGnssTsMs = tMs; lastTrustedGnssAcc = acc
                            }
                            if (blackoutFb == null) {
                                pocketWalkingPdr.recordGnssSpeedForZuptVeto(
                                    acc, spd.isFinite(), accTrustedRaw && spd.isFinite(), spd, gnssDispSpeed, tMs
                                )
                            }
                            val isWalkCorroboratedGnss = !accelAtRestGnss && currentMode == PhoneCarriageMode.WALKING_TRANSITION &&
                                (hasHwStepsGnss || pdrWalkGnss || ((lastPhoneCadence ?: 0.0) >= 35.0 && !pdrStatGnss))
                            val movingByGnssReplay = (accTrustedRaw && spd > 0.25) ||
                                (hasDopplerZeroWalkMotion && (gnssDispSpeed ?: 0.0) > 0.35)
                            val isStatByClass = blackoutFb == null && currentMode.profile.forceStationaryPinning &&
                                !wheelStateGnss.isAnyWheelFreshlyMoving && !movingByGnssReplay
                            val pocketStatGnss = blackoutFb == null &&
                                !(currentMode == PhoneCarriageMode.WALKING_TRANSITION && hasHwStepsGnss) &&
                                pocketWalkingPdr.isStationaryPinningActive(
                                    tMs, currentMode, wheelStateGnss.isAnyWheelFreshlyMoving,
                                    vehicleDrivingDetector.isVehicleDrivingCurrentlyActive,
                                    accTrustedRaw && spd.isFinite(), spd, acc
                                )
                            val activeNonStatWalkOrDisp = currentMode != PhoneCarriageMode.STATIONARY &&
                                (isWalkCorroboratedGnss || (!accelAtRestGnss && (gnssDispSpeed ?: 0.0) > 0.35))
                            val isStatGnss = isStatByClass || pocketStatGnss ||
                                (wheelStateGnss.isWheelConfirmedStationary && (!accTrustedRaw || spd <= 0.6)) ||
                                (accTrustedRaw && spd <= 0.1 && (accelAtRestGnss || (!activeNonStatWalkOrDisp && odometryEkf.speedMps <= 0.1)))
                            if (blackoutFb == null) {
                                pocketWalkingPdr.observeCleanGnssChord(
                                    lat, lon, acc, tMs, currentMode,
                                    wheelStateGnss.isAnyWheelFreshlyMoving,
                                    vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                                )
                            }
                            val fallback = blackoutFb ?: canopyRecoveryHelper.evaluateCanopyFallback(
                                lat, lon, acc, tMs, isStatGnss, isStatByClass, false,
                                wheelStateGnss.isWheelConfirmedStationary, isAccelAtRest(tMs),
                                currentMode, lastPhoneCadence ?: Double.NaN, classifier.hasActiveRunFootstrike(tMs),
                                pocketWalkingPdr.isConfirmedWalking(tMs)
                            )
                            val effAcc = fallback.effAccuracyMeters
                            val effAccValid = effAcc > 0.0 && effAcc <= config.gnssMaxAccuracyM
                            if (effAccValid) {
                                val wheelSuppresses6B = wheelStateGnss.isAnyWheelFreshlyMoving ||
                                    wheelStateGnss.hasStaleHeldWheel
                                val activeMotion = currentMode.isRunningMode() ||
                                    currentMode == PhoneCarriageMode.WALKING_TRANSITION ||
                                    currentMode.isCyclingMode() ||
                                    classifier.currentStepFrequencyHz(tMs) != null
                                val baselineEst = if (blackoutFb != null) null else directedBaselineEstimator.recordAndEvaluateBaseline(
                                    lat, lon, acc, tMs, isStatGnss, isPausedOrIndoor = false,
                                    wheelSuppresses6B, activeMotion
                                )
                                var rLat = refLat
                                var rLon = refLon
                                var newlyAnchored = false
                                if (rLat == null || rLon == null) {
                                    if (accTrustedRaw) {
                                        refLat = lat; refLon = lon; rLat = lat; rLon = lon; newlyAnchored = true
                                        odometryEkf.reanchorPosition(0.0, 0.0, max(25.0, acc * acc))
                                        coldStartHelper.recordInitialAnchor(acc)
                                    } else if (isStatGnss) {
                                        odometryEkf.applyZeroVelocityUpdate(tMs)
                                        kinematicDistanceIntegrator.onStationaryOrPaused(armPostPauseHold = false)
                                    }
                                }
                                if (rLat != null && rLon != null) {
                                    val (eastM, northM) = ExtendedRtsOdometrySmoother.latLngToEnu(
                                        fallback.effLat, fallback.effLon, rLat, rLon
                                    )
                                    val poorAnchorAcc = coldStartHelper.currentPoorColdStartAnchorAccuracy()
                                    val cold = coldStartHelper.evaluateStep(
                                        eastM, northM, effAcc, tMs, accTrustedRaw && spd.isFinite() && spd >= 0.0,
                                        if (spd.isFinite()) spd else 0.0, if (brg.isFinite()) brg else null,
                                        wheelStateGnss.isAnyWheelFreshlyMoving, isStatGnss,
                                        isStatByClass, activeMotion, 0.0, gnssDispSpeed ?: Double.NaN, isWalkCorroboratedGnss
                                    )
                                    val minChordSpd = if (currentMode == PhoneCarriageMode.WALKING_TRANSITION) {
                                        CanopyHeadingRecoveryHelper.WALKING_CANOPY_CHORD_MIN_SPEED_MPS
                                    } else CanopyHeadingRecoveryHelper.CANOPY_CHORD_MIN_SPEED_MPS
                                    val canopyChord = canopyRecoveryHelper.recordMeasuredEnuAndEvaluateCanopyChord(
                                        eastM, northM, effAcc, tMs, fallback.isCanopyFallbackActive, isStatGnss,
                                        false, coldStartHelper.hasAnchoredHeading, fallback.useFusedPosition,
                                        baselineEst != null, wheelSuppresses6B, minChordSpd
                                    )
                                    if (isStatGnss) {
                                        odometryEkf.applyZeroVelocityUpdate(tMs)
                                    } else {
                                        val dopplerZeroWalkFallback = spd.isFinite() && spd in 0.0..0.1 && !wheelSuppresses6B &&
                                            currentMode == PhoneCarriageMode.WALKING_TRANSITION && isWalkCorroboratedGnss
                                        val hasGnssWalkChord = baselineEst != null ||
                                            (gnssDispSpeed != null && gnssDispSpeed > 0.1) ||
                                            cold.directedWalkSpeedMps != null
                                        val walkDispVar = ((acc * 0.04) * (acc * 0.04)).coerceIn(0.16, 0.36)
                                        if (fallback.useFusedPosition && baselineEst == null && fallback.fallbackSpeedMps.isFinite()) {
                                            odometryEkf.updateSpeed(fallback.fallbackSpeedMps, fallback.fallbackSpeedVariance, tMs)
                                        } else if (dopplerZeroWalkFallback) {
                                            if (baselineEst == null) {
                                                val walkSpd = gnssDispSpeed?.takeIf { it > 0.1 } ?: cold.directedWalkSpeedMps
                                                walkSpd?.let { odometryEkf.updateSpeed(min(it, 3.0), walkDispVar, tMs) }
                                            }
                                        } else if (spd.isFinite() && spd >= 0.0) {
                                            val openSky = acc.isFinite() && acc > 0.0 && acc <= 10.0
                                            val wActive = wheelStateGnss.isAnyWheelFreshlyMoving && wheelStateGnss.maxFreshWheelSpeedMps > 0.0
                                            val braking = wActive && openSky && isBrakingCorroborated(spd, wheelStateGnss.maxFreshWheelSpeedMps, wheelStateGnss.hasAnyBrakingFrozenWheel)
                                            val openSkyBrake = openSky && (wheelStateGnss.hasStaleHeldWheel || braking) && spd < odometryEkf.speedMps
                                            if (openSkyBrake) {
                                                odometryEkf.applySpeedUpperBound(spd, 0.16, tMs)
                                            } else {
                                                val effDopplerVar = DirectedGnssBaselineEstimator.calibratedDopplerVariance(acc, wheelSuppresses6B)
                                                val bypassHuber = wheelStateGnss.hasStaleHeldWheel && spd < odometryEkf.speedMps
                                                odometryEkf.updateSpeed(spd, effDopplerVar, tMs, bypassHuber)
                                            }
                                            if (!wheelSuppresses6B && baselineEst == null && isWalkCorroboratedGnss &&
                                                acc > DirectedGnssBaselineEstimator.DEGRADED_ACCURACY_THRESHOLD_M &&
                                                cold.directedWalkSpeedMps != null
                                            ) {
                                                odometryEkf.updateSpeed(cold.directedWalkSpeedMps, walkDispVar, tMs)
                                            }
                                        }
                                        if (baselineEst != null) {
                                            odometryEkf.updateSpeed(baselineEst.speedMps, baselineEst.variance, tMs)
                                        }
                                        canopyChord.canopySpeedMps?.let {
                                            odometryEkf.updateSpeed(it, canopyChord.canopySpeedVar, tMs)
                                        }
                                        val pdrPrior = if (dopplerZeroWalkFallback) {
                                            pocketWalkingPdr.evaluateSpeedPrior(
                                                tMs, currentMode, odometryEkf.speedMps, false,
                                                vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                                            ).takeIf {
                                                it.active && it.isConfirmedWalking &&
                                                    (!hasGnssWalkChord || it.speedVariance <= PocketWalkingPdrEstimator.CALIBRATED_SPEED_VAR)
                                            }
                                        } else {
                                            pocketWalkingPdr.evaluateDegradedSpeedPrior(
                                                acc, tMs, currentMode, odometryEkf.speedMps, wheelSuppresses6B,
                                                vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
                                            )
                                        }
                                        pdrPrior?.let { odometryEkf.updateSpeed(it.speedMps, it.speedVariance, tMs) }
                                        if (wheelStateGnss.hasStaleHeldWheel && wheelStateGnss.physicalUpperBoundSpeedMps.isFinite() &&
                                            currentMode != PhoneCarriageMode.WALKING_TRANSITION
                                        ) {
                                            odometryEkf.applySpeedUpperBound(wheelStateGnss.physicalUpperBoundSpeedMps, 0.25, tMs)
                                        }
                                    }
                                    val seedRad = cold.seedHeadingRad ?: canopyChord.seedHeadingRad
                                    val seedVar = if (cold.seedHeadingRad != null) cold.seedHeadingVarRad2 else canopyChord.seedHeadingVarRad2
                                    if (seedRad != null && odometryEkf.seedInitialHeading(seedRad, seedVar, tMs)) {
                                        coldStartHelper.markHeadingAnchored()
                                    }
                                    val priorE = odometryEkf.eastMeters
                                    val priorN = odometryEkf.northMeters
                                    val posAccepted = odometryEkf.updateGnssPosition(
                                        eastM, northM, effAcc, tMs, isStatGnss,
                                        cold.decouplePositionVelocity && seedRad == null, poorAnchorAcc,
                                        fallback.maxPositionAccuracyMeters
                                    )
                                    val dE = odometryEkf.eastMeters - priorE
                                    val dN = odometryEkf.northMeters - priorN
                                    val clusterSnapped = odometryEkf.consumeStationaryClusterSnapped()
                                    val coldRefined = odometryEkf.consumeColdStartAnchorRefined()
                                    if (posAccepted) {
                                        if (isStatGnss) {
                                            if (poorAnchorAcc.isFinite()) {
                                                coldStartHelper.onStationaryAnchorUpdated(
                                                    effAcc, hypot(eastM - odometryEkf.eastMeters, northM - odometryEkf.northMeters)
                                                )
                                            }
                                        } else {
                                            lastFreshMovingGnssMs = tMs
                                            outageZuptApplied = false
                                            if (!newlyAnchored && (cold.shouldReleasePin ||
                                                    wheelStateGnss.isAnyWheelFreshlyMoving || coldStartHelper.hasAnchoredHeading)
                                            ) {
                                                coldStartHelper.clearPoorColdStartAnchor()
                                            }
                                        }
                                    }
                                    phoneRunningDynamics.onTravelHeading(
                                        odometryEkf.headingRad, odometryEkf.speedMps, isStatGnss, tMs
                                    )
                                    val fusedAccOut = max(effAcc, sqrt(odometryEkf.positionVariance))
                                    if (fusedAccOut <= config.gnssMaxAccuracyM) {
                                        if (prevPublishedEkfE.isFinite() && prevPublishedEkfN.isFinite()) {
                                            val jumpM = hypot(odometryEkf.eastMeters - prevPublishedEkfE, odometryEkf.northMeters - prevPublishedEkfN)
                                            if (jumpM > maxStepJumpForSec) maxStepJumpForSec = jumpM
                                        }
                                        prevPublishedEkfE = odometryEkf.eastMeters; prevPublishedEkfN = odometryEkf.northMeters
                                    }
                                    val hasDoppler = !isStatGnss && !fallback.isCanopyFallbackActive && accTrustedRaw &&
                                        spd > UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS && brg.isFinite()
                                    if (hasDoppler) {
                                        val enuRad = Math.toRadians((450.0 - brg) % 360.0)
                                        val dopplerHeadingStdRad = Math.toRadians(5.0)
                                        if (odometryEkf.updateDopplerHeading(enuRad, dopplerHeadingStdRad * dopplerHeadingStdRad, tMs)) {
                                            coldStartHelper.markHeadingAnchored()
                                        }
                                    } else if (canopyChord.anchoredUpdateHeadingRad != null) {
                                        if (odometryEkf.updateOfflineHeading(canopyChord.anchoredUpdateHeadingRad, canopyChord.anchoredUpdateVarRad2, tMs)) {
                                            coldStartHelper.markHeadingAnchored()
                                        }
                                    } else if (!isStatGnss && posAccepted && effAcc <= CanopyHeadingRecoveryHelper.MAX_CLEAN_CHORD_ACCURACY_M &&
                                        (currentMode.isRunningMode() || currentMode == PhoneCarriageMode.WALKING_TRANSITION)
                                    ) {
                                        canopyRecoveryHelper.evaluateCleanSkyChord(odometryEkf.eastMeters, odometryEkf.northMeters, tMs, currentMode.profile)?.let { rad ->
                                            if (odometryEkf.updateOfflineHeading(rad, currentMode.profile.chordHeadingVarianceRad2, tMs)) {
                                                coldStartHelper.markHeadingAnchored()
                                            }
                                        }
                                    }
                                    val allowCatchUp = posAccepted && !fallback.isCanopyFallbackActive &&
                                        !cold.decouplePositionVelocity && !clusterSnapped && !coldRefined
                                    kinematicDistanceIntegrator.recordLongitudinalInnovation(
                                        dE, dN, odometryEkf.headingRad, effAcc, isStatGnss,
                                        wheelSuppresses6B, baselineEst != null, allowCatchUp, isPaused = false
                                    )
                                    val isWheelZeroStop = odometryEkf.speedMps <= 0.05 &&
                                        wheelStateGnss.hasStaleHeldWheel && currentMode != PhoneCarriageMode.WALKING_TRANSITION
                                    kinematicDistanceIntegrator.advanceToLocationEpochNs(
                                        odometryEkf.speedMps, tRelNs, isStatGnss || isWheelZeroStop, wheelSuppresses6B, isPaused = false
                                    )
                                    ekfTotalDistanceM += kinematicDistanceIntegrator.consumePendingDistanceNs(tRelNs)
                                    if (blackoutFb == null) {
                                        yawLatchIntegrator.latchForLocationEpoch(resolveYawWindowSec(tMs), tMs)
                                            ?.let { latchedWorldYawRate = it }
                                    }
                                }
                                noteMotion(tMs)
                            }
                            if (gnssAltValid) {
                                advanceAltitudePredict(tMs)
                                val reanchored = altitudeEkf.updateReferenceAltitude(alt, config.altitudeRGps)
                                if (reanchored) {
                                    ekfAscentDescentAnchorAlt = Double.NaN
                                }
                                recordEkfAltitude(tMs)
                            }
                        }
                        PhoneRawChannel.WHEEL -> {
                            val speedMps = r.v0
                            val variance = if (r.v1.isFinite() && r.v1 > 0.0) r.v1 else 0.05
                            lastWheelSpeed = speedMps
                            lastWheelMs = tMs
                            hasEverSeenWheel = true
                            if (speedMps >= config.motionSpeedThresholdMps && firstMotionCueMs == null) {
                                firstMotionCueMs = tMs
                            }
                            val wheelDec = wheelFreshnessTracker.recordSpeed(
                                WheelSpeedFreshnessTracker.DEFAULT_SENSOR_ID, speedMps, tMs, 2.136, freshGnssForBraking(tMs)
                            )
                            when (wheelDec.action) {
                                WheelSpeedFreshnessTracker.SpeedAction.ACCEPT -> {
                                    val eff = wheelDec.effectiveSpeedMps
                                    classifier.ingestWheelSpeed(eff, tMs)
                                    val inferred = sportDiscriminator.onSpeedSample(eff, tMs, isExternalBikeHardware = true)
                                    if (inferred != BSportType.UNKNOWN) {
                                        lastInferredSport = inferred
                                        syncCadenceSportHint(tMs)
                                    }
                                    val gBrake = freshGnssForBraking(tMs, 10.0)
                                    val wSt = if (gBrake.isFinite() && eff > 0.05) wheelFreshnessTracker.evaluateAt(tMs, 2.136, gBrake) else null
                                    val braking = wSt != null && isBrakingCorroborated(gBrake, eff, wSt.hasAnyBrakingFrozenWheel)
                                    val effSpd = if (braking) minOf(eff, gBrake) else eff
                                    odometryEkf.updateSpeed(effSpd, if (braking) max(variance, 0.80) else variance, tMs)
                                    if (effSpd > 0.1) outageZuptApplied = false
                                }
                                WheelSpeedFreshnessTracker.SpeedAction.STALE_UPPER_BOUND -> {
                                    if (wheelDec.notifyClassifierZero) classifier.ingestWheelSpeed(0.0, tMs)
                                    if (currentMode != PhoneCarriageMode.WALKING_TRANSITION) {
                                        odometryEkf.applySpeedUpperBound(wheelDec.effectiveSpeedMps, 0.25, tMs)
                                    }
                                }
                                WheelSpeedFreshnessTracker.SpeedAction.IGNORE -> Unit
                            }
                            updateCarriageIfDue(tMs, force = false)
                            noteMotion(tMs)
                        }
                        PhoneRawChannel.STATE -> {
                            val bSportOrd = r.v1.toInt()
                            val bSport = BSportType.entries.getOrNull(bSportOrd) ?: BSportType.UNKNOWN
                            resolvedStateSport = bSport
                            val nextHint = SportContextHint.fromBSportType(bSport)
                            if (nextHint != sportHint) {
                                sportHint = nextHint
                                classifier.setSportContext(sportHint)
                            }
                            syncCadenceSportHint(tMs)
                        }
                    }
                }
                is PolarEvent -> {
                    polarEvents++
                    val r = ev.row
                    when (r.channel) {
                        RawTelemetryChannel.ACC -> {
                            val ax = r.axMg ?: continue
                            val ay = r.ayMg ?: continue
                            val az = r.azMg ?: continue
                            if (ev.isVerity) {
                                verityCadenceEstimator.onAccSample(ax, ay, az, tMs)
                            } else {
                                h10CadenceEstimator.onAccSample(ax, ay, az, tMs)
                                // Match PolarOnlineStreamingBridge.kt:1181-1183 external cadence wiring parity
                                h10RunningDynamics.setCurrentCadenceStepsPerMin(
                                    h10CadenceEstimator.latestCadenceStridesPerMin * 2.0
                                )
                                h10RunningDynamics.onAccSample(ax, ay, az, tMs)
                            }
                        }
                        RawTelemetryChannel.GYRO -> {
                            if (ev.isVerity) {
                                // PolarRawTelemetryRecorder stores Polar BLE SDK deg/s unscaled in gxMdps/gyMdps/gzMdps
                                // (matching PolarOnlineStreamingBridge.kt:1211).
                                val gxDps = r.gxMdps ?: continue
                                val gyDps = r.gyMdps ?: continue
                                val gzDps = r.gzMdps ?: continue
                                verityCadenceEstimator.onGyroSample(gxDps, gyDps, gzDps, tMs)
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        emitUpToSecond(lastTRelMs / 1_000L)
        ekfTotalDistanceM += kinematicDistanceIntegrator.consumePendingDistanceNs(
            max(lastTRelNs, lastTRelMs * KinematicDistanceIntegrator.NS_PER_MS)
        )

        // Post-workout ERTS forward-backward smoothing pass
        var ertsDistM: Double? = null
        var ertsAscM: Double? = null
        var ertsDescM: Double? = null
        var ertsMinSlope: Double? = null
        var ertsMaxSlope: Double? = null

        val ertsSpeedBySec = HashMap<Long, Double>()
        val ertsAltBySec = HashMap<Long, Double>()
        val ertsSlopeBySec = HashMap<Long, Double>()

        if (config.enableErtsSmoothing) {
            if (rawOdometry1Hz.count { it.hasValidGnssFix() } >= 2) {
                val smoothedOdo = ExtendedRtsOdometrySmoother.smoothSamples(rawOdometry1Hz)
                if (smoothedOdo.isNotEmpty()) {
                    ertsDistM = smoothedOdo.sumOf { it.deltaDistanceMeters }
                    for (pt in smoothedOdo) {
                        ertsSpeedBySec[pt.timestampMs / 1_000L] = pt.speedMps
                    }
                }
            }
            if (rawAltitude1Hz.size >= 2) {
                val updatedAltInputs = rawAltitude1Hz.map { s ->
                    val rawSpeed = ertsSpeedBySec[s.timestampMs / 1_000L] ?: s.smoothedSpeedMps
                    val pinned = s.carriageMode.profile.forceStationaryPinning
                    val sSpeed = if (pinned) 0.0 else rawSpeed
                    s.copy(smoothedSpeedMps = sSpeed, isStandstill = pinned || sSpeed < 0.3)
                }
                val smoothedAlt = ExtendedRtsAltitudeSlopeSmoother.smooth(updatedAltInputs)
                if (smoothedAlt.isNotEmpty()) {
                    ertsAscM = smoothedAlt.last().ascentM
                    ertsDescM = smoothedAlt.last().descentM
                    ertsMinSlope = smoothedAlt.minOf { it.slopePercent }
                    ertsMaxSlope = smoothedAlt.maxOf { it.slopePercent }
                    for (pt in smoothedAlt) {
                        val sec = pt.timestampMs / 1_000L
                        ertsAltBySec[sec] = pt.altitudeM
                        ertsSlopeBySec[sec] = pt.slopePercent
                    }
                }
            }
        }

        val finalSeries = liveSeries1Hz.map { row ->
            row.copy(
                ertsSpeedMps = ertsSpeedBySec[row.elapsedSec],
                ertsAltitudeM = ertsAltBySec[row.elapsedSec],
                ertsSlopePct = ertsSlopeBySec[row.elapsedSec]
            )
        }

        val totalModeTicks = modeCounts.values.sum().coerceAtLeast(1)
        val distMap = LinkedHashMap<PhoneCarriageMode, Double>()
        for ((m, cnt) in modeCounts) {
            distMap[m] = (cnt.toDouble() / totalModeTicks.toDouble()) * 100.0
        }
        val dominantEntry = distMap.entries.maxByOrNull { it.value }
        val dominantMode = dominantEntry?.key ?: PhoneCarriageMode.UNKNOWN
        val dominantPct = dominantEntry?.value ?: 0.0

        val cadenceComparisons = buildList {
            compareCadence(phoneCadenceAcc, h10CadenceAcc)?.let(::add)
            compareCadence(phoneCadenceAcc, verityCadenceAcc)?.let(::add)
            compareCadence(h10CadenceAcc, verityCadenceAcc)?.let(::add)
        }

        val cueMs = firstMotionCueMs
        val detMs = firstDetectedMotionMs
        val coldStartSec = if (cueMs != null && detMs != null) {
            max(0.0, (detMs - cueMs) / 1000.0)
        } else {
            null
        }

        val scorecard = OfflineReplayScorecard(
            durationSec = lastTRelMs / 1000.0,
            totalEventsProcessed = merged.size,
            phoneEventsProcessed = phoneEvents,
            polarEventsProcessed = polarEvents,
            carriageModeDistributionPct = distMap,
            dominantCarriageMode = dominantMode,
            dominantCarriagePct = dominantPct,
            carriageTransitionCount = transitions,
            inferredSport = if (lastInferredSport != BSportType.UNKNOWN) lastInferredSport else resolvedStateSport,
            phoneCadence = phoneCadenceAcc.toStats(),
            polarH10Cadence = h10CadenceAcc.toStats(),
            polarVerityCadence = verityCadenceAcc.toStats(),
            cadenceComparisons = cadenceComparisons,
            h10MeanVerticalOscillationCm = if (h10VoValues.isNotEmpty()) h10VoValues.average() else null,
            h10MeanGroundContactTimeMs = if (h10GctValues.isNotEmpty()) h10GctValues.average() else null,
            ekfTotalDistanceM = ekfTotalDistanceM,
            ekfAscentM = ekfAscentM,
            ekfDescentM = ekfDescentM,
            ekfMinSlopePct = if (ekfMinSlopePct.isFinite()) ekfMinSlopePct else 0.0,
            ekfMaxSlopePct = if (ekfMaxSlopePct.isFinite()) ekfMaxSlopePct else 0.0,
            ertsTotalDistanceM = ertsDistM,
            ertsAscentM = ertsAscM,
            ertsDescentM = ertsDescM,
            ertsMinSlopePct = ertsMinSlope,
            ertsMaxSlopePct = ertsMaxSlope,
            coldStartTimeToMotionSec = coldStartSec,
            phoneTotalStrides = phoneTotalStrides,
            multisportEstablishedSport = multisportDetector.currentEstablishedSport,
            multisportTransitionCount = multisportTransitionCount,
            vehicleDrivingDetectedCount = vehicleDrivingEvents.size,
            vehicleDrivingEvents = vehicleDrivingEvents,
            phoneMeanVerticalOscillationCm = if (phoneVoValues.isNotEmpty()) phoneVoValues.average() else null,
            phoneMeanGroundContactTimeMs = if (phoneGctValues.isNotEmpty()) phoneGctValues.average() else null,
            phoneVoSampleCount = phoneVoValues.size,
            phoneGctSampleCount = phoneGctValues.size
        )
        return OfflineReplayResult(scorecard = scorecard, series = finalSeries)
    }

    private fun mergeChronologically(
        phoneRows: List<PhoneRawTelemetryRow>,
        polarSessions: List<PolarRawSession>
    ): List<ReplayEvent> {
        val totalSize = phoneRows.size + polarSessions.sumOf { it.rows.size }
        val events = ArrayList<ReplayEvent>(totalSize)

        if (phoneRows.isNotEmpty()) {
            val firstNs = phoneRows.minOf { it.elapsedRealtimeNs }
            for (i in phoneRows.indices) {
                val r = phoneRows[i]
                val tRelMs = max(0L, (r.elapsedRealtimeNs - firstNs) / 1_000_000L)
                events.add(PhoneEvent(tRelMs = tRelMs, seqIndex = i, row = r))
            }
        }

        for (sIdx in polarSessions.indices) {
            val session = polarSessions[sIdx]
            if (session.rows.isEmpty()) continue
            val sessionIsVerity = isVerityModel(session.metadata.sensorModel, session.metadata.gyroRateHz)
            val deviceVerityLookup = HashMap<String, Boolean>(session.metadata.devices.size)
            for (dev in session.metadata.devices) {
                if (dev.deviceId.isNotEmpty()) {
                    deviceVerityLookup[dev.deviceId] = isVerityModel(dev.sensorModel, dev.gyroRateHz)
                }
            }
            val gyroDeviceIds = HashSet<String>()
            for (r in session.rows) {
                if (r.channel == RawTelemetryChannel.GYRO && r.deviceId.isNotEmpty()) {
                    gyroDeviceIds.add(r.deviceId)
                }
            }
            val firstMs = session.rows.minOf { it.elapsedMs }
            val sourceOrder = sIdx + 1
            for (i in session.rows.indices) {
                val r = session.rows[i]
                // When phoneRows exist, Polar elapsedMs is already workout-relative; subtracting firstMs shifts late-connecting BLE straps!
                val tRelMs = if (phoneRows.isEmpty()) max(0L, r.elapsedMs - firstMs) else max(0L, r.elapsedMs)
                val rowIsVerity = when {
                    r.deviceId.isNotEmpty() -> deviceVerityLookup[r.deviceId]
                        ?: if (gyroDeviceIds.contains(r.deviceId)) true
                        else if (gyroDeviceIds.isNotEmpty()) false
                        else sessionIsVerity
                    else -> sessionIsVerity
                }
                events.add(PolarEvent(tRelMs = tRelMs, sourceOrder = sourceOrder, seqIndex = i, isVerity = rowIsVerity, row = r))
            }
        }

        events.sortWith(
            compareBy<ReplayEvent>({ it.tRelMs }, { it.sourceOrder }, { it.seqIndex })
        )
        return events
    }

    private fun isVerityModel(sensorModel: String, gyroRateHz: Int): Boolean {
        val lower = sensorModel.lowercase()
        return when {
            lower.contains("verity") || lower.contains("sense") || lower.contains("oh1") || lower.contains("inw4j") -> true
            lower.contains("h10") -> false
            else -> gyroRateHz > 0
        }
    }

    private fun compareCadence(a: CadenceAccumulator, b: CadenceAccumulator): CadencePairComparison? {
        if (a.bySecond.isEmpty() || b.bySecond.isEmpty()) return null
        var count = 0
        var sumAbs = 0.0
        var sumSigned = 0.0
        for ((sec, valA) in a.bySecond) {
            val valB = b.bySecond[sec] ?: continue
            val diff = valA - valB
            sumAbs += abs(diff)
            sumSigned += diff
            count++
        }
        if (count == 0) return null
        return CadencePairComparison(
            sourceA = a.sourceName,
            sourceB = b.sourceName,
            pairedSeconds = count,
            maeSpm = sumAbs / count,
            biasSpm = sumSigned / count
        )
    }

    private fun emptyResult(): OfflineReplayResult {
        return OfflineReplayResult(
            scorecard = OfflineReplayScorecard(
                durationSec = 0.0,
                totalEventsProcessed = 0,
                phoneEventsProcessed = 0,
                polarEventsProcessed = 0,
                carriageModeDistributionPct = emptyMap(),
                dominantCarriageMode = PhoneCarriageMode.UNKNOWN,
                dominantCarriagePct = 0.0,
                carriageTransitionCount = 0,
                inferredSport = BSportType.UNKNOWN,
                phoneCadence = CadenceStats("PhoneIMU", 0, null, null, null),
                polarH10Cadence = CadenceStats("PolarH10", 0, null, null, null),
                polarVerityCadence = CadenceStats("PolarVerity", 0, null, null, null),
                cadenceComparisons = emptyList(),
                h10MeanVerticalOscillationCm = null,
                h10MeanGroundContactTimeMs = null,
                ekfTotalDistanceM = 0.0,
                ekfAscentM = 0.0,
                ekfDescentM = 0.0,
                ekfMinSlopePct = 0.0,
                ekfMaxSlopePct = 0.0,
                ertsTotalDistanceM = null,
                ertsAscentM = null,
                ertsDescentM = null,
                ertsMinSlopePct = null,
                ertsMaxSlopePct = null,
                coldStartTimeToMotionSec = null
            ),
            series = emptyList()
        )
    }
    /** 1-Hz compact vertical fixture sample (`REQ-FIL-094.4`, `ATT-10623`). */
    data class VerticalFixtureSample(val tSec: Int, val speedMps: Double, val baroIsaM: Double, val refAltM: Double, val calibrationAltM: Double = Double.NaN)
    data class VerticalFixtureReplayResult(val altitudesM: DoubleArray, val ascentM: Double, val descentM: Double, val ascentByRow: DoubleArray, val descentByRow: DoubleArray)
    fun replayVerticalFixture(samples: List<VerticalFixtureSample>): VerticalFixtureReplayResult {
        val n = samples.size; val alts = DoubleArray(n) { Double.NaN }; val ascS = DoubleArray(n); val descS = DoubleArray(n)
        var curSpd = 0.0; var curAlt: Double? = null; var asc = 0.0; var desc = 0.0
        io.mockk.mockkStatic(android.util.Log::class, com.atrainingtracker.trainingtracker.TrainingApplication::class, com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class, android.hardware.SensorManager::class)
        io.mockk.mockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences)
        try {
            io.mockk.every { android.util.Log.d(any<String>(), any<String>()) } returns 0
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isTracking() } returns true
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isPaused() } returns false
            io.mockk.every { com.atrainingtracker.trainingtracker.TrainingApplication.isAutoPaused() } returns false
            io.mockk.every { com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f
            io.mockk.every { android.hardware.SensorManager.getAltitude(any(), any()) } answers { (44330.0 * (1.0 - Math.pow(secondArg<Float>() / 1013.25, 0.19029495718363465))).toFloat() }
            io.mockk.every { com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.getDirectEffectiveState(any()) } returns com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences.EffectiveState(true, true, false, true)
            val ctrl = com.atrainingtracker.banalservice.devices.AttFusedVerticalController(io.mockk.mockk(relaxed = true), true, object : com.atrainingtracker.banalservice.devices.AttFusedVerticalController.VerticalHost {
                override fun resolveCarriageMode() = PhoneCarriageMode.RUN_WAIST_HIP; override fun resolveSpeedMps() = curSpd
                override fun readLegacyDemSensor(): Pair<Double, Long>? = null; override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                override fun onEmitAltitude(altM: Double?) { curAlt = altM }; override fun onEmitSlope(slopePercent: Int) = Unit
                override fun onEmitVerticalSpeed(vamMph: Int) = Unit; override fun currentAltitudeValue() = curAlt
                override fun onEmitAscentIncrement(deltaM: Double) { asc += deltaM }; override fun onEmitDescentIncrement(deltaM: Double) { desc += deltaM }
            }).apply { refreshCachedPreferences() }
            for (i in 0 until n) {
                val s = samples[i]; val tsMs = (s.tSec + 1) * 1_000L; curSpd = s.speedMps
                if (s.baroIsaM.isFinite()) ctrl.handlePressureMeasurement((1013.25 * Math.pow(1.0 - s.baroIsaM / 44330.0, 1.0 / 0.19029495718363465)).toFloat(), tsMs)
                if (!s.calibrationAltM.isFinite() && s.refAltM.isFinite()) ctrl.bufferDirectDemReference(s.refAltM, tsMs)
                ctrl.calculateMetrics(tsMs); if (s.calibrationAltM.isFinite()) ctrl.calibrate(s.calibrationAltM, tsMs)
                alts[i] = curAlt ?: ctrl.ekf.altitude; ascS[i] = asc; descS[i] = desc
            }
        } finally { io.mockk.unmockkObject(com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences); io.mockk.unmockkStatic(android.util.Log::class, com.atrainingtracker.trainingtracker.TrainingApplication::class, com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper::class, android.hardware.SensorManager::class) }
        return VerticalFixtureReplayResult(alts, asc, desc, ascS, descS)
    }

    internal fun countDirectTransitions(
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

    internal fun pearsonCorrelation(xs: List<Double>, ys: List<Double>): Double {
        if (xs.size < 2 || xs.size != ys.size) return 0.0
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var dx2 = 0.0
        var dy2 = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            num += dx * dy
            dx2 += dx * dx
            dy2 += dy * dy
        }
        val den = sqrt(dx2 * dy2)
        return if (den > 0.0) num / den else 0.0
    }
}
