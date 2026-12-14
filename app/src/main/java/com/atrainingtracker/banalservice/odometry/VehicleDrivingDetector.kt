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
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max

/** Altitude datum/source tag preventing cross-datum (`MSL`/`Baro` vs `WGS84`) grade spikes (`REQ-FIL-059.2`). */
enum class AltitudeSource { NONE, FUSED_OR_BARO_MSL, GNSS_MSL, GNSS_WGS84 }

/** Physical trigger regime that confirmed motorized vehicle driving (`REQ-FIL-059.2`, `ATT-9834`). */
enum class VehicleDrivingTriggerReason {
    RUN_EXCEEDED_SPEED_CEILING, BIKE_FLAT_OR_UPHILL_MOTORIZED_CRUISE,
    BIKE_POST_STOP_ACCELERATION, HIGHWAY_MILD_GRADE_SPEED, EXTREME_HIGHWAY_SPEED
}

/** Confirmed motorized vehicle driving event carrying the pre-drive stop anchor (`REQ-FIL-059.3`, `ATT-9834`). */
data class VehicleDrivingEvent(
    val preDriveExitAnchor: MultisportTelemetryAnchor, val confirmedAnchor: MultisportTelemetryAnchor,
    val detectedSpeedMps: Double, val triggerReason: VehicleDrivingTriggerReason,
    val observedGradePercent: Double? = null, val hadPriorActiveBikeHardware: Boolean = false
)

/**
 * Immutable 1-Hz observation bundle fed into [VehicleDrivingDetector.onTick] (`REQ-FIL-059.1`).
 * [monotonicTimestampMs] governs staleness/dwell; [anchor].timestampMs carries wall-clock session time.
 */
data class VehicleDrivingTelemetry(
    val carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
    val sportContext: BSportType = BSportType.UNKNOWN, val isUserSportLocked: Boolean = false,
    val hardwareSignals: MultisportHardwareSignals = MultisportHardwareSignals(),
    val anchor: MultisportTelemetryAnchor, val isTracking: Boolean, val isPausedOrAutoPaused: Boolean,
    val monotonicTimestampMs: Long = anchor.timestampMs, val gnssSpeedMps: Double? = null,
    val gnssAccuracyMeters: Double? = null, val gnssTimestampMs: Long? = null,
    val altitudeM: Double? = null, val altitudeSource: AltitudeSource = AltitudeSource.NONE,
    val fusedSlopePercent: Double? = null, val hasActiveRunFootstrike: Boolean = false,
    val gyroRmsRadPerSec: Double? = null, val impactRmsMps2: Double? = null,
    val isDismissedForSession: Boolean = false
)

/**
 * Pure-JVM deterministic 1-Hz motorized vehicle driving detector (`REQ-FIL-059`, `ATT-9834`).
 * Fuses trusted GNSS speed/accuracy, external bike/run hardware vetoes & drop-to-silent memory,
 * footstrike vetoes, datum-safe sliding-window grade, and IMU quietness with zero Android coupling.
 */
class VehicleDrivingDetector @JvmOverloads constructor(
    private val confirmationWindowMs: Long = DEFAULT_CONFIRMATION_WINDOW_MS,
    private val corroboratedConfirmationWindowMs: Long = CORROBORATED_CONFIRMATION_WINDOW_MS,
    sportSpeedPriors: SportSpeedPriors = SportSpeedPriors.DEFAULT
) {
    companion object {
        const val DEFAULT_CONFIRMATION_WINDOW_MS = 18_000L
        const val CORROBORATED_CONFIRMATION_WINDOW_MS = 15_000L
        const val MAX_TRUSTED_GNSS_ACCURACY_M = 25.0
        const val MAX_GNSS_STALENESS_MS = 5_000L
        const val MAX_PLAUSIBLE_VEHICLE_SPEED_MPS = 70.0
        const val MAX_PLAUSIBLE_VERTICAL_SPEED_MPS = 15.0
        const val POST_STOP_ACCEL_RECENCY_MS = 60_000L
        const val RUN_SPEED_MARGIN_MPS = 2.0
        const val MIN_RUN_VEHICLE_SPEED_MPS = 7.5
        const val BIKE_CRUISE_SPEED_MPS = 12.5
        const val HIGHWAY_MILD_GRADE_SPEED_MPS = 19.5
        const val EXTREME_HIGHWAY_SPEED_MPS = 25.0
        const val FLAT_CRUISE_MIN_GRADE_PCT = -1.5
        const val ACCEL_MIN_GRADE_PCT = -1.0
        const val MILD_DOWNHILL_GRADE_PCT = -3.0
        const val STEEP_DOWNHILL_GRADE_PCT = -3.5
        const val MAX_VEHICLE_GYRO_RMS_RADPS = 0.65
        const val MAX_VEHICLE_IMPACT_RMS_MPS2 = 1.6
        const val MIN_ACTIVE_WALK_SPEED_MPS = 0.5
        const val HISTORY_RING_CAPACITY = 300

        private const val MAX_TICK_DT_MS = 5_000L
        private const val LOW_SPEED_PRE_ACCEL_MPS = 5.0
        private const val STOP_GAP_SPEED_MPS = 2.5
        private const val MIN_ACTIVE_RUN_SPEED_MPS = 1.2
        private const val MIN_ACTIVE_BIKE_SPEED_MPS = 1.5
        private const val MAX_NORMAL_BIKE_SPEED_MPS = 11.0
        private const val DWELL_INACTIVE_MS = -1L
        private const val FOOTSTRIKE_RUN_LATCH_DWELL_MS = 3_000L
        private const val BIKE_TO_RUN_FOOTSTRIKE_DWELL_MS = 5_000L
        private const val RUN_TO_BIKE_RECOVERY_DWELL_MS = 30_000L
        private const val SAME_SPORT_RESUME_DWELL_MS = 8_000L
        private const val UNCORROBORATED_RESUME_DWELL_MS = 30_000L
        private const val POST_DRIVE_WALK_CLEAR_MS = 10_000L
        private const val GRADE_RING_MAX_SAMPLES = 30
        private const val GRADE_RING_MIN_SPAN_M = 60.0
        private const val GRADE_RING_MAX_AGE_MS = 25_000L
        private const val MAX_GRADE_ABS_PCT = 45.0
        private const val PERCENT_SCALE = 100.0
        private const val MS_PER_SEC = 1_000.0
        private const val MIN_GRADE_DT_SEC = 0.25
    }

    private data class CachedGnssSample(
        val speedMps: Double?, val accuracyMeters: Double?, val altitudeM: Double?,
        val altitudeSource: AltitudeSource, val monotonicTimestampMs: Long
    )

    private data class GradeSample(val monotonicTimestampMs: Long, val distanceM: Double, val altitudeM: Double)

    private val gradeRing = ArrayDeque<GradeSample>(GRADE_RING_MAX_SAMPLES)
    private val anchorHistory = PreDriveAnchorHistory(HISTORY_RING_CAPACITY)
    private var lastAltitudeSource: AltitudeSource = AltitudeSource.NONE
    private var sportSpeedPriors: SportSpeedPriors = sportSpeedPriors.clamped()
    private var cachedGnss: CachedGnssSample? = null
    private var lastTickMonotonicMs: Long = Long.MIN_VALUE
    private var establishedPreDriveSport: BSportType = BSportType.UNKNOWN
    private var hadPriorActiveBikeHardware: Boolean = false
    private var sawNonUnknownCarriage: Boolean = false
    private var lastActiveSportAnchor: MultisportTelemetryAnchor? = null
    private var lastActiveSportMonotonicMs: Long = Long.MIN_VALUE
    private var preDriveExitAnchor: MultisportTelemetryAnchor? = null
    private var preDriveExitMonotonicMs: Long = Long.MIN_VALUE
    private var sawPostSportStopGap: Boolean = false
    private var lastLowSpeedMonotonicMs: Long = Long.MIN_VALUE
    private var normalSportResumeMs: Long = 0L
    private var footstrikeRunLatchMs: Long = DWELL_INACTIVE_MS
    private var bikeRecoveryFromRunMs: Long = DWELL_INACTIVE_MS
    private var candidateActiveMs: Long = 0L
    private var lastCandidateMonotonicMs: Long = Long.MIN_VALUE
    private var candidateStartAnchor: MultisportTelemetryAnchor? = null
    private var candidateStartMonotonicMs: Long = Long.MIN_VALUE
    private var candidateSpeedSumMps: Double = 0.0
    private var candidateSpeedCount: Int = 0
    private var candidateReason: VehicleDrivingTriggerReason? = null
    @Volatile private var dismissedForSession: Boolean = false
    @Volatile private var hasEmittedForSession: Boolean = false
    @Volatile private var vehicleDrivingCurrentlyActive: Boolean = false
    private var postDriveHumanMotionMs: Long = 0L

    val currentSportSpeedPriors: SportSpeedPriors @Synchronized get() = sportSpeedPriors
    val currentEstablishedPreDriveSport: BSportType @Synchronized get() = establishedPreDriveSport
    val pendingPreDriveExitAnchor: MultisportTelemetryAnchor? @Synchronized get() = preDriveExitAnchor
    val isDismissedForSession: Boolean @Synchronized get() = dismissedForSession
    val hasEmittedEvent: Boolean get() = hasEmittedForSession
    val isVehicleDrivingCurrentlyActive: Boolean get() = vehicleDrivingCurrentlyActive && !dismissedForSession

    @Synchronized fun setSportSpeedPriors(priors: SportSpeedPriors) { sportSpeedPriors = priors.clamped() }

    @Synchronized fun dismissForCurrentSession() {
        dismissedForSession = true
        vehicleDrivingCurrentlyActive = false
        postDriveHumanMotionMs = 0L
        resetDwellTimers()
        clearCandidate()
    }

    /** Ingests a raw GNSS fix in the monotonic timestamp domain (`REQ-FIL-059.4`). */
    @Synchronized
    fun onGnssSample(
        speedMps: Double?, accuracyMeters: Double?, altitudeM: Double?,
        altitudeSource: AltitudeSource, monotonicTimestampMs: Long
    ) {
        if (monotonicTimestampMs < 0L) return
        val prev = cachedGnss
        if (prev != null && monotonicTimestampMs < prev.monotonicTimestampMs) return
        val cleanSpeed = speedMps?.takeIf { it.isFinite() && it >= 0.0 }
        val cleanAcc = accuracyMeters?.takeIf { it.isFinite() && it > 0.0 }
        val cleanAlt = altitudeM?.takeIf { it.isFinite() }
        val cleanSource = if (cleanAlt != null) altitudeSource else AltitudeSource.NONE
        cachedGnss = CachedGnssSample(cleanSpeed, cleanAcc, cleanAlt, cleanSource, monotonicTimestampMs)
    }

    /** Evaluates one `1-Hz` tick and returns [VehicleDrivingEvent] on confirmed dwell (`REQ-FIL-059`). */
    @Synchronized
    fun onTick(telemetry: VehicleDrivingTelemetry): VehicleDrivingEvent? {
        val nowMs = telemetry.monotonicTimestampMs
        if (nowMs < 0L || (lastTickMonotonicMs != Long.MIN_VALUE && nowMs < lastTickMonotonicMs)) return null
        val tickDtMs = if (lastTickMonotonicMs == Long.MIN_VALUE) {
            0L
        } else {
            (nowMs - lastTickMonotonicMs).coerceIn(0L, MAX_TICK_DT_MS)
        }
        lastTickMonotonicMs = nowMs
        return evaluateActiveTick(telemetry, nowMs, tickDtMs)
    }

    private fun evaluateActiveTick(
        telemetry: VehicleDrivingTelemetry, nowMs: Long, tickDtMs: Long
    ): VehicleDrivingEvent? {
        if (telemetry.isTracking && telemetry.carriageMode != PhoneCarriageMode.UNKNOWN) {
            sawNonUnknownCarriage = true
        }
        val blocked = handleSessionAndPauseGates(telemetry, nowMs, tickDtMs) ||
            handleActiveHardwareOrFootstrikeVeto(telemetry, nowMs, tickDtMs)
        if (blocked) return null
        val trustedSpeedMps = resolveFreshTrustedSpeedMps(telemetry, nowMs)
        val isActiveMovement = updatePreDriveSportAndAnchors(telemetry, trustedSpeedMps, nowMs, tickDtMs)
        val effectiveGradePct = if (trustedSpeedMps != null) updateAndComputeGradePercent(telemetry, nowMs) else null
        val effectiveSport = resolveEffectiveSportContext(telemetry)
        val triggerReason = trustedSpeedMps?.let { speed ->
            evaluateTriggerReason(effectiveSport, speed, effectiveGradePct, isImuQuiet(telemetry), nowMs)
        }
        val motorized = triggerReason != null ||
            isMotorizedSpeedTick(
                effectiveSport, trustedSpeedMps, effectiveGradePct,
                isActiveMovement, telemetry.carriageMode.isCyclingMode()
            )
        recordActiveTickHistory(telemetry, trustedSpeedMps, nowMs, isActiveMovement, motorized)
        return if (trustedSpeedMps != null && triggerReason != null) {
            advanceCandidateAndMaybeEmit(telemetry, trustedSpeedMps, effectiveGradePct, triggerReason, nowMs)
        } else {
            clearCandidate()
            null
        }
    }

    private fun isMotorizedSpeedTick(
        sport: BSportType, speedMps: Double?, gradePct: Double?,
        isActiveMovement: Boolean, isCyclingMode: Boolean
    ): Boolean {
        val steepDownhill = speedMps != null && gradePct != null &&
            gradePct <= STEEP_DOWNHILL_GRADE_PCT && speedMps < EXTREME_HIGHWAY_SPEED_MPS
        return when {
            speedMps == null -> false
            sport == BSportType.RUN ->
                speedMps >= computeRunSpeedCeilingMps() || (!isActiveMovement && speedMps >= LOW_SPEED_PRE_ACCEL_MPS)
            steepDownhill -> false
            else -> speedMps >= BIKE_CRUISE_SPEED_MPS ||
                (!isActiveMovement && !isCyclingMode && speedMps >= LOW_SPEED_PRE_ACCEL_MPS)
        }
    }

    private fun handleSessionAndPauseGates(
        telemetry: VehicleDrivingTelemetry, nowMs: Long, tickDtMs: Long
    ): Boolean = when {
        !telemetry.isTracking -> { resetInternal(clearCachedGnss = false); true }
        telemetry.isDismissedForSession || dismissedForSession || hasEmittedForSession -> {
            if (telemetry.isDismissedForSession) {
                dismissedForSession = true
                vehicleDrivingCurrentlyActive = false
                postDriveHumanMotionMs = 0L
            } else if (vehicleDrivingCurrentlyActive && !telemetry.isPausedOrAutoPaused) {
                updatePostDriveWalkClear(telemetry, nowMs, tickDtMs)
            }
            clearCandidate()
            true
        }
        telemetry.isPausedOrAutoPaused -> { handlePausedTick(telemetry, nowMs); true }
        else -> false
    }

    private fun updatePostDriveWalkClear(telemetry: VehicleDrivingTelemetry, nowMs: Long, tickDtMs: Long) {
        val speed = resolveFreshTrustedSpeedMps(telemetry, nowMs)
        val mode = telemetry.carriageMode
        val hw = telemetry.hardwareSignals
        val hasHumanHw = hw.hasActiveBikeHardware || hw.hasActiveRunHardware || telemetry.hasActiveRunFootstrike
        val walking = mode == PhoneCarriageMode.WALKING_TRANSITION &&
            (speed == null || speed <= sportSpeedPriors.maxWalkSpeedMps)
        val running = mode.isRunningMode() && (speed == null || speed <= computeRunSpeedCeilingMps())
        if (hasHumanHw || walking || running) {
            postDriveHumanMotionMs += tickDtMs
            if (postDriveHumanMotionMs >= POST_DRIVE_WALK_CLEAR_MS) vehicleDrivingCurrentlyActive = false
        } else {
            postDriveHumanMotionMs = 0L
        }
    }

    @Synchronized fun reset() = resetInternal(clearCachedGnss = true)

    private fun resetInternal(clearCachedGnss: Boolean) {
        gradeRing.clear()
        anchorHistory.clear()
        lastAltitudeSource = AltitudeSource.NONE
        if (clearCachedGnss) cachedGnss = null
        lastTickMonotonicMs = Long.MIN_VALUE
        establishedPreDriveSport = BSportType.UNKNOWN
        hadPriorActiveBikeHardware = false
        sawNonUnknownCarriage = false
        lastActiveSportAnchor = null
        lastActiveSportMonotonicMs = Long.MIN_VALUE
        clearStopGapAndExitAnchor()
        lastLowSpeedMonotonicMs = Long.MIN_VALUE
        resetDwellTimers()
        clearCandidate()
        dismissedForSession = false
        hasEmittedForSession = false
        vehicleDrivingCurrentlyActive = false
        postDriveHumanMotionMs = 0L
    }

    private fun handlePausedTick(telemetry: VehicleDrivingTelemetry, nowMs: Long) {
        if (lastCandidateMonotonicMs != Long.MIN_VALUE) lastCandidateMonotonicMs = nowMs
        gradeRing.clear()
        lastAltitudeSource = AltitudeSource.NONE
        normalSportResumeMs = 0L
        resetDwellTimers()
        if (preDriveExitAnchor == null &&
            (telemetry.carriageMode.isWalkingOrStationary() || lastActiveSportAnchor != null)
        ) {
            preDriveExitAnchor = lastActiveSportAnchor ?: telemetry.anchor
            preDriveExitMonotonicMs = if (lastActiveSportAnchor != null) lastActiveSportMonotonicMs else nowMs
        }
        anchorHistory.record(
            PreDriveHistorySample(
                nowMs, telemetry.anchor, null, telemetry.carriageMode,
                isPaused = true, isStationaryOrPaused = true, isActiveMovement = false,
                hasCorroboratedHumanSport = false, isMotorizedSpeed = false
            )
        )
    }

    private fun handleActiveHardwareOrFootstrikeVeto(
        telemetry: VehicleDrivingTelemetry, nowMs: Long, tickDtMs: Long
    ): Boolean {
        val hw = telemetry.hardwareSignals
        var vetoed = false
        if (hw.hasActiveBikeHardware) {
            hadPriorActiveBikeHardware = true
            establishedPreDriveSport = BSportType.BIKE
            resetDwellTimers()
            vetoed = true
        }
        if (hw.hasActiveRunHardware) {
            if (!hw.hasActiveBikeHardware) establishedPreDriveSport = BSportType.RUN
            resetDwellTimers()
            vetoed = true
        } else if (telemetry.hasActiveRunFootstrike) {
            if (!hw.hasActiveBikeHardware) updateFootstrikeRunLatch(telemetry, tickDtMs)
            vetoed = true
        } else {
            footstrikeRunLatchMs = DWELL_INACTIVE_MS
        }
        if (vetoed) {
            lastActiveSportAnchor = telemetry.anchor
            lastActiveSportMonotonicMs = nowMs
            clearStopGapAndExitAnchor()
            clearCandidate()
            val speed = resolveFreshTrustedSpeedMps(telemetry, nowMs)
            anchorHistory.record(PreDriveHistorySample(
                nowMs, telemetry.anchor, speed, telemetry.carriageMode, false, false, true, true, false
            ))
        }
        return vetoed
    }

    private fun updateFootstrikeRunLatch(telemetry: VehicleDrivingTelemetry, tickDtMs: Long) {
        if (telemetry.isUserSportLocked) { resetDwellTimers(); return }
        val bikeConflict = establishedPreDriveSport == BSportType.BIKE &&
            telemetry.sportContext == BSportType.BIKE && !telemetry.carriageMode.isRunningMode()
        if (telemetry.carriageMode.isCyclingMode() || bikeConflict) {
            footstrikeRunLatchMs = DWELL_INACTIVE_MS; return
        }
        bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
        footstrikeRunLatchMs = if (footstrikeRunLatchMs < 0L) 0L else footstrikeRunLatchMs + tickDtMs
        val reqMs = if (establishedPreDriveSport == BSportType.BIKE) {
            BIKE_TO_RUN_FOOTSTRIKE_DWELL_MS
        } else {
            FOOTSTRIKE_RUN_LATCH_DWELL_MS
        }
        if (footstrikeRunLatchMs >= reqMs) establishedPreDriveSport = BSportType.RUN
    }

    private fun resolveFreshTrustedSpeedMps(telemetry: VehicleDrivingTelemetry, nowMs: Long): Double? {
        val cached = cachedGnss
        val rawSpeed = telemetry.gnssSpeedMps ?: cached?.speedMps
        val rawAcc = telemetry.gnssAccuracyMeters ?: cached?.accuracyMeters
        val sampleTs = telemetry.gnssTimestampMs
            ?: if (telemetry.gnssSpeedMps != null) nowMs else cached?.monotonicTimestampMs
        val fresh = sampleTs != null && (nowMs - sampleTs) in 0L..MAX_GNSS_STALENESS_MS
        val validSpeed = rawSpeed != null && rawSpeed.isFinite() && rawSpeed in 0.0..MAX_PLAUSIBLE_VEHICLE_SPEED_MPS
        val validAcc = rawAcc != null && rawAcc.isFinite() && rawAcc > 0.0 && rawAcc <= MAX_TRUSTED_GNSS_ACCURACY_M
        return if (fresh && validSpeed && validAcc) rawSpeed else null
    }

    private fun syncUserLockedSport(telemetry: VehicleDrivingTelemetry) {
        if (telemetry.isUserSportLocked &&
            (telemetry.sportContext == BSportType.RUN || telemetry.sportContext == BSportType.BIKE)
        ) {
            establishedPreDriveSport = telemetry.sportContext
        }
    }

    private fun updatePreDriveSportAndAnchors(
        telemetry: VehicleDrivingTelemetry, trustedSpeedMps: Double?, nowMs: Long, tickDtMs: Long
    ): Boolean {
        syncUserLockedSport(telemetry)
        val uncorroboratedPostStop = preDriveExitAnchor != null && telemetry.carriageMode == PhoneCarriageMode.UNKNOWN
        val blockUncorroboratedResume = uncorroboratedPostStop && sawNonUnknownCarriage
        val resumeDwellMs = if (uncorroboratedPostStop) UNCORROBORATED_RESUME_DWELL_MS else SAME_SPORT_RESUME_DWELL_MS
        return when {
            !blockUncorroboratedResume && isActiveRunMotion(telemetry, trustedSpeedMps) -> {
                establishedPreDriveSport = BSportType.RUN
                bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
                recordActiveSportProgress(telemetry.anchor, nowMs, tickDtMs, resumeDwellMs, !uncorroboratedPostStop)
            }
            isNormalBikeMotion(telemetry, trustedSpeedMps) -> {
                establishedPreDriveSport = BSportType.BIKE
                bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
                recordActiveSportProgress(telemetry.anchor, nowMs, tickDtMs, SAME_SPORT_RESUME_DWELL_MS, true)
            }
            isCorroboratedBikeRecoveryTick(telemetry, trustedSpeedMps) ->
                advanceBikeRecoveryFromRun(telemetry, trustedSpeedMps, nowMs, tickDtMs)
            !blockUncorroboratedResume && isActiveWalkMotion(telemetry, trustedSpeedMps) -> {
                bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
                if (telemetry.sportContext == BSportType.RUN) establishedPreDriveSport = BSportType.RUN
                if ((trustedSpeedMps ?: Double.MAX_VALUE) < LOW_SPEED_PRE_ACCEL_MPS) lastLowSpeedMonotonicMs = nowMs
                recordActiveSportProgress(telemetry.anchor, nowMs, tickDtMs, resumeDwellMs, !uncorroboratedPostStop)
            }
            else -> {
                bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
                recordStopGapOrLowSpeed(telemetry, trustedSpeedMps, nowMs); false
            }
        }
    }

    private fun isActiveRunMotion(telemetry: VehicleDrivingTelemetry, speedMps: Double?): Boolean {
        val inRunSpeedBand = speedMps != null && speedMps in MIN_ACTIVE_RUN_SPEED_MPS..computeRunSpeedCeilingMps()
        val runModeNoBike = telemetry.carriageMode.isRunningMode() && telemetry.sportContext != BSportType.BIKE
        val hasRunContext = telemetry.sportContext == BSportType.RUN || runModeNoBike
        return inRunSpeedBand && !telemetry.carriageMode.isCyclingMode() && hasRunContext
    }

    private fun isNormalBikeMotion(telemetry: VehicleDrivingTelemetry, speedMps: Double?): Boolean =
        establishedPreDriveSport != BSportType.RUN && telemetry.carriageMode.isCyclingMode() &&
            speedMps != null && speedMps in MIN_ACTIVE_BIKE_SPEED_MPS..MAX_NORMAL_BIKE_SPEED_MPS

    private fun isCorroboratedBikeRecoveryTick(telemetry: VehicleDrivingTelemetry, speedMps: Double?): Boolean {
        val runReady = establishedPreDriveSport == BSportType.RUN &&
            !telemetry.isUserSportLocked && candidateStartAnchor == null
        val bikeCorroborated = telemetry.carriageMode.isCyclingMode() && telemetry.sportContext == BSportType.BIKE
        val inSubCeiling = speedMps != null &&
            speedMps >= MIN_ACTIVE_BIKE_SPEED_MPS && speedMps < computeRunSpeedCeilingMps()
        return runReady && bikeCorroborated && inSubCeiling
    }

    private fun advanceBikeRecoveryFromRun(
        telemetry: VehicleDrivingTelemetry, trustedSpeedMps: Double?, nowMs: Long, tickDtMs: Long
    ): Boolean {
        bikeRecoveryFromRunMs = if (bikeRecoveryFromRunMs < 0L) 0L else bikeRecoveryFromRunMs + tickDtMs
        if (bikeRecoveryFromRunMs < RUN_TO_BIKE_RECOVERY_DWELL_MS) {
            recordStopGapOrLowSpeed(telemetry, trustedSpeedMps, nowMs)
            return false
        }
        establishedPreDriveSport = BSportType.BIKE
        bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
        clearStopGapAndExitAnchor()
        lastActiveSportAnchor = telemetry.anchor
        lastActiveSportMonotonicMs = nowMs
        return true
    }

    private fun isActiveWalkMotion(telemetry: VehicleDrivingTelemetry, speedMps: Double?): Boolean {
        val inWalkBand = speedMps != null && speedMps in MIN_ACTIVE_WALK_SPEED_MPS..sportSpeedPriors.maxWalkSpeedMps
        val validCarriage = telemetry.carriageMode == PhoneCarriageMode.WALKING_TRANSITION ||
            telemetry.carriageMode.isRunningMode() || telemetry.carriageMode == PhoneCarriageMode.UNKNOWN
        return inWalkBand && !isBikeSportContext(telemetry) && validCarriage
    }

    private fun isBikeSportContext(telemetry: VehicleDrivingTelemetry): Boolean =
        telemetry.sportContext == BSportType.BIKE || establishedPreDriveSport == BSportType.BIKE

    private fun recordActiveTickHistory(
        telemetry: VehicleDrivingTelemetry, trustedSpeedMps: Double?, nowMs: Long,
        isActiveMovement: Boolean, isMotorizedSpeed: Boolean
    ) {
        val mode = telemetry.carriageMode
        val corroborated = !isBikeSportContext(telemetry) &&
            (mode == PhoneCarriageMode.WALKING_TRANSITION || mode.isRunningMode())
        val stationary = mode == PhoneCarriageMode.STATIONARY ||
            (trustedSpeedMps != null && trustedSpeedMps < MIN_ACTIVE_WALK_SPEED_MPS) ||
            (trustedSpeedMps == null && !corroborated && !mode.isCyclingMode())
        anchorHistory.record(PreDriveHistorySample(
            nowMs, telemetry.anchor, trustedSpeedMps, mode, false, stationary, !stationary && isActiveMovement,
            corroborated, isMotorizedSpeed
        ))
    }

    private fun recordStopGapOrLowSpeed(telemetry: VehicleDrivingTelemetry, trustedSpeedMps: Double?, nowMs: Long) {
        val isLowSpeed = trustedSpeedMps != null && trustedSpeedMps < LOW_SPEED_PRE_ACCEL_MPS
        val isStopGapSpeed = trustedSpeedMps != null && trustedSpeedMps < STOP_GAP_SPEED_MPS
        if (!telemetry.carriageMode.isWalkingOrStationary() && !isLowSpeed) return
        normalSportResumeMs = 0L
        if (preDriveExitAnchor == null) {
            preDriveExitAnchor = lastActiveSportAnchor ?: telemetry.anchor
            preDriveExitMonotonicMs = if (lastActiveSportAnchor != null) lastActiveSportMonotonicMs else nowMs
        }
        if (telemetry.carriageMode.isWalkingOrStationary() || isStopGapSpeed) sawPostSportStopGap = true
        if (isLowSpeed) lastLowSpeedMonotonicMs = nowMs
    }

    private fun recordActiveSportProgress(
        anchor: MultisportTelemetryAnchor, nowMs: Long, tickDtMs: Long,
        requiredResumeDwellMs: Long, allowAnchorAdvanceWhileLatched: Boolean
    ): Boolean {
        if (sawPostSportStopGap || preDriveExitAnchor != null) {
            normalSportResumeMs += tickDtMs
            if (normalSportResumeMs >= requiredResumeDwellMs) clearStopGapAndExitAnchor()
        }
        val active = preDriveExitAnchor == null || allowAnchorAdvanceWhileLatched
        if (active) {
            lastActiveSportAnchor = anchor
            lastActiveSportMonotonicMs = nowMs
        }
        return active
    }

    private fun updateAndComputeGradePercent(telemetry: VehicleDrivingTelemetry, nowMs: Long): Double? {
        val cached = cachedGnss
        val rawAlt = telemetry.altitudeM ?: cached?.altitudeM
        val source = when {
            telemetry.altitudeM != null && telemetry.altitudeM.isFinite() ->
                if (telemetry.altitudeSource != AltitudeSource.NONE) telemetry.altitudeSource
                else AltitudeSource.FUSED_OR_BARO_MSL
            cached?.altitudeM != null && (nowMs - cached.monotonicTimestampMs) in 0L..MAX_GNSS_STALENESS_MS ->
                cached.altitudeSource
            else -> AltitudeSource.NONE
        }
        if (rawAlt != null && rawAlt.isFinite() && source != AltitudeSource.NONE) {
            pushAltitudeSample(rawAlt, source, telemetry.anchor.totalDistanceM, nowMs)
        }
        val ringGrade = computeSlidingRingGradePercent(telemetry.anchor.totalDistanceM, nowMs)
        if (ringGrade != null) return ringGrade
        return telemetry.fusedSlopePercent?.takeIf { it.isFinite() && abs(it) <= MAX_GRADE_ABS_PCT }
    }

    private fun pushAltitudeSample(altitudeM: Double, source: AltitudeSource, distanceM: Double, nowMs: Long) {
        if (!distanceM.isFinite() || distanceM < 0.0) return
        if (source != lastAltitudeSource) {
            gradeRing.clear()
            lastAltitudeSource = source
        }
        val prev = gradeRing.peekLast()
        val admissible = if (prev == null) {
            true
        } else {
            val dtSec = (nowMs - prev.monotonicTimestampMs) / MS_PER_SEC
            dtSec >= MIN_GRADE_DT_SEC &&
                abs(altitudeM - prev.altitudeM) / dtSec <= MAX_PLAUSIBLE_VERTICAL_SPEED_MPS &&
                abs(distanceM - prev.distanceM) / dtSec <= MAX_PLAUSIBLE_VEHICLE_SPEED_MPS
        }
        if (!admissible) return
        if (gradeRing.size >= GRADE_RING_MAX_SAMPLES) gradeRing.removeFirst()
        gradeRing.addLast(GradeSample(nowMs, distanceM, altitudeM))
        val cutoffMs = nowMs - GRADE_RING_MAX_AGE_MS
        while (gradeRing.size > 2 && gradeRing.peekFirst()!!.monotonicTimestampMs < cutoffMs) {
            gradeRing.removeFirst()
        }
    }

    private fun computeSlidingRingGradePercent(currentDistanceM: Double, nowMs: Long): Double? {
        val newest = gradeRing.peekLast()
        val validNewest = newest?.takeIf { nowMs - it.monotonicTimestampMs <= MAX_GNSS_STALENESS_MS }
        val anchorSample = validNewest?.let {
            gradeRing.firstOrNull { s -> currentDistanceM - s.distanceM >= GRADE_RING_MIN_SPAN_M }
        }
        return if (validNewest != null && anchorSample != null) {
            val deltaDistM = currentDistanceM - anchorSample.distanceM
            val gradePct = ((validNewest.altitudeM - anchorSample.altitudeM) / deltaDistM) * PERCENT_SCALE
            gradePct.takeIf { it.isFinite() }?.coerceIn(-MAX_GRADE_ABS_PCT, MAX_GRADE_ABS_PCT)
        } else {
            null
        }
    }

    private fun resolveEffectiveSportContext(telemetry: VehicleDrivingTelemetry): BSportType = when {
        telemetry.isUserSportLocked -> telemetry.sportContext
        establishedPreDriveSport == BSportType.RUN && !telemetry.hardwareSignals.hasActiveBikeHardware -> BSportType.RUN
        else -> telemetry.sportContext
    }

    private fun evaluateTriggerReason(
        effectiveSport: BSportType, speedMps: Double, gradePct: Double?, imuQuiet: Boolean, nowMs: Long
    ): VehicleDrivingTriggerReason? = if (effectiveSport == BSportType.RUN) {
        evaluateRunTriggerReason(speedMps, imuQuiet)
    } else {
        evaluateBikeOrUnknownTriggerReason(speedMps, gradePct, imuQuiet, nowMs)
    }

    private fun evaluateRunTriggerReason(speedMps: Double, imuQuiet: Boolean): VehicleDrivingTriggerReason? = when {
        speedMps >= EXTREME_HIGHWAY_SPEED_MPS -> VehicleDrivingTriggerReason.EXTREME_HIGHWAY_SPEED
        speedMps >= computeRunSpeedCeilingMps() && imuQuiet -> VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING
        else -> null
    }

    private fun evaluateBikeOrUnknownTriggerReason(
        speedMps: Double, gradePct: Double?, imuQuiet: Boolean, nowMs: Long
    ): VehicleDrivingTriggerReason? {
        val steepDownhill = gradePct != null && gradePct <= STEEP_DOWNHILL_GRADE_PCT &&
            speedMps < EXTREME_HIGHWAY_SPEED_MPS
        return when {
            steepDownhill -> null
            speedMps >= EXTREME_HIGHWAY_SPEED_MPS -> VehicleDrivingTriggerReason.EXTREME_HIGHWAY_SPEED
            speedMps >= HIGHWAY_MILD_GRADE_SPEED_MPS && isMildGradeHighwayEligible(gradePct, imuQuiet) ->
                VehicleDrivingTriggerReason.HIGHWAY_MILD_GRADE_SPEED
            speedMps >= BIKE_CRUISE_SPEED_MPS -> evaluateBikeCruiseTriggerReason(gradePct, imuQuiet, nowMs)
            else -> null
        }
    }

    private fun isMildGradeHighwayEligible(gradePct: Double?, imuQuiet: Boolean): Boolean = when {
        gradePct != null -> gradePct > MILD_DOWNHILL_GRADE_PCT
        else -> (sawPostSportStopGap || hadPriorActiveBikeHardware) && imuQuiet
    }

    private fun evaluateBikeCruiseTriggerReason(
        gradePct: Double?, imuQuiet: Boolean, nowMs: Long
    ): VehicleDrivingTriggerReason? {
        val recentLowSpeed = lastLowSpeedMonotonicMs != Long.MIN_VALUE &&
            (nowMs - lastLowSpeedMonotonicMs) in 0L..POST_STOP_ACCEL_RECENCY_MS
        return when {
            gradePct == null || !imuQuiet -> null
            sawPostSportStopGap && recentLowSpeed && gradePct >= ACCEL_MIN_GRADE_PCT ->
                VehicleDrivingTriggerReason.BIKE_POST_STOP_ACCELERATION
            gradePct >= FLAT_CRUISE_MIN_GRADE_PCT ->
                VehicleDrivingTriggerReason.BIKE_FLAT_OR_UPHILL_MOTORIZED_CRUISE
            else -> null
        }
    }

    private fun advanceCandidateAndMaybeEmit(
        telemetry: VehicleDrivingTelemetry, speedMps: Double, gradePct: Double?,
        reason: VehicleDrivingTriggerReason, nowMs: Long
    ): VehicleDrivingEvent? {
        if (candidateStartAnchor == null) {
            candidateStartAnchor = telemetry.anchor; candidateStartMonotonicMs = nowMs
            candidateActiveMs = 0L; candidateSpeedSumMps = speedMps; candidateSpeedCount = 1
            lastCandidateMonotonicMs = nowMs
            if (preDriveExitAnchor == null) {
                preDriveExitAnchor = lastActiveSportAnchor ?: telemetry.anchor
                preDriveExitMonotonicMs = if (lastActiveSportAnchor != null) lastActiveSportMonotonicMs else nowMs
            }
        } else {
            candidateActiveMs += (nowMs - lastCandidateMonotonicMs).coerceIn(0L, MAX_TICK_DT_MS)
            lastCandidateMonotonicMs = nowMs; candidateSpeedSumMps += speedMps; candidateSpeedCount++
        }
        candidateReason = reason
        val useCorroborated = reason == VehicleDrivingTriggerReason.BIKE_POST_STOP_ACCELERATION ||
            (hadPriorActiveBikeHardware && sawPostSportStopGap)
        val reqMs = if (useCorroborated) corroboratedConfirmationWindowMs else confirmationWindowMs
        if (candidateActiveMs < reqMs) return null
        val anchorStart = candidateStartAnchor ?: telemetry.anchor
        val anchorStartMs = if (candidateStartMonotonicMs != Long.MIN_VALUE) candidateStartMonotonicMs else nowMs
        val confirmedExit = anchorHistory.resolveExitAnchor(
            anchorStartMs, anchorStart, preDriveExitAnchor, preDriveExitMonotonicMs
        )
        val meanSpeed = if (candidateSpeedCount > 0) candidateSpeedSumMps / candidateSpeedCount else speedMps
        hasEmittedForSession = true; vehicleDrivingCurrentlyActive = !dismissedForSession; postDriveHumanMotionMs = 0L
        clearCandidate()
        return VehicleDrivingEvent(
            confirmedExit, telemetry.anchor, meanSpeed, reason, gradePct, hadPriorActiveBikeHardware
        )
    }

    private fun computeRunSpeedCeilingMps(): Double =
        max(sportSpeedPriors.maxRunSpeedMps + RUN_SPEED_MARGIN_MPS, MIN_RUN_VEHICLE_SPEED_MPS)

    private fun isImuQuiet(telemetry: VehicleDrivingTelemetry): Boolean {
        val gyroQuiet = telemetry.gyroRmsRadPerSec?.let { !it.isFinite() || it <= MAX_VEHICLE_GYRO_RMS_RADPS } ?: true
        val impactQuiet = telemetry.impactRmsMps2?.let { !it.isFinite() || it <= MAX_VEHICLE_IMPACT_RMS_MPS2 } ?: true
        return gyroQuiet && impactQuiet
    }

    private fun resetDwellTimers() {
        footstrikeRunLatchMs = DWELL_INACTIVE_MS; bikeRecoveryFromRunMs = DWELL_INACTIVE_MS
    }

    private fun clearStopGapAndExitAnchor() {
        sawPostSportStopGap = false; preDriveExitAnchor = null
        preDriveExitMonotonicMs = Long.MIN_VALUE; normalSportResumeMs = 0L
    }

    private fun clearCandidate() {
        candidateActiveMs = 0L; lastCandidateMonotonicMs = Long.MIN_VALUE
        candidateStartAnchor = null; candidateStartMonotonicMs = Long.MIN_VALUE
        candidateSpeedSumMps = 0.0; candidateSpeedCount = 0; candidateReason = null
    }
}
