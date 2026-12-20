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

package com.atrainingtracker.banalservice.devices.radar

import java.util.Collections
import kotlin.math.abs
import kotlin.math.max

private const val WIRE_THREAT_HIGH = 36; private const val WIRE_THREAT_NORMAL_STABLE = 26
private const val WIRE_THREAT_NORMAL = 23; private const val WIRE_THREAT_LOW = 16
private const val WIRE_THREAT_LOW_STABLE = 13; private const val WIRE_THREAT_UNKNOWN = 4

/** Garmin Varia BLE V2 (`6a4e3204`) per-target `byte[1]` threat classification enum (`REQ-CON-030.3.3`). */
enum class RadarV2ThreatClass(val wireCode: Int) {
    HIGH(WIRE_THREAT_HIGH), NORMAL_STABLE(WIRE_THREAT_NORMAL_STABLE), NORMAL(WIRE_THREAT_NORMAL),
    LOW(WIRE_THREAT_LOW), LOW_STABLE(WIRE_THREAT_LOW_STABLE), UNKNOWN(WIRE_THREAT_UNKNOWN);

    /** `true` when Garmin's tracker classifies the target as an active corridor threat. */
    val isActiveCorridorThreat: Boolean get() = this == HIGH || this == NORMAL_STABLE || this == NORMAL

    companion object {
        /** Decodes a wire `byte[1]` value into [RadarV2ThreatClass], defaulting unrecognized codes to [UNKNOWN]. */
        @JvmStatic
        fun fromWireCode(code: Int): RadarV2ThreatClass = when (code) {
            WIRE_THREAT_HIGH -> HIGH; WIRE_THREAT_NORMAL_STABLE -> NORMAL_STABLE
            WIRE_THREAT_NORMAL -> NORMAL; WIRE_THREAT_LOW -> LOW
            WIRE_THREAT_LOW_STABLE -> LOW_STABLE; else -> UNKNOWN
        }
    }
}

/** Decoded RearVue 820 BLE V2 notification carrying `sequenceByte`, continuation flag, and targets. */
data class RadarV2DecodedFrame(val sequenceByte: Int, val isContinuation: Boolean, val targets: List<RadarTarget>) {
    /** `true` for `0x02` final target fragments and 2-byte idle heartbeats; `false` for `0x00` continuations. */
    val isFinal: Boolean get() = !isContinuation
}

/** Filtered BLE V2 scan splitting active live-overlay targets from full aggregator targets (`REQ-CON-030.3.5`). */
data class RadarV2FilteredScan(val liveDisplayTargets: List<RadarTarget>, val aggregatorTargets: List<RadarTarget>)

/**
 * Pure-JVM decoder for Garmin Varia RearVue 820 BLE V2 radar packets (`6a4e3204`, `REQ-CON-030.3.1`–`.3.3`).
 *
 * Handles 2-byte idle heartbeats, non-destructive 5/6-byte device-status frames (`0x0004`), final (`0x02`) and
 * `>= 20`-byte continuation (`0x00`) target frames, Garmin `byte[1]` [RadarV2ThreatClass] decoding, dimension-based
 * [VehicleSizeCategory], `rawSpeedY == 0x80` sentinel, speed-matched (`rawSpeedY == 0`) active-corridor persistence
 * vs. receding (`rawSpeedY > 0`) exclusion, and `LOW`/unconfirmed wide-lateral phantom exclusion.
 */
object RadarV2PacketDecoder {
    private const val HEADER_BYTES = 2; private const val STATUS_LEN_5 = 5; private const val STATUS_LEN_6 = 6
    private const val TARGET_BYTES = 9; private const val MIN_TARGET_FRAME_LEN = HEADER_BYTES + TARGET_BYTES
    private const val MIN_CONTINUATION_FRAME_LEN = HEADER_BYTES + 2 * TARGET_BYTES
    private const val BYTE_MASK = 0xFF; private const val BYTE_SHIFT = 8; private const val WORD_SHIFT = 16
    private const val LOW_NIBBLE_MASK = 0x0F; private const val TARGET_LOW_NIBBLE = 0x02
    private const val CONTINUATION_LOW_NIBBLE = 0x00; private const val IDLE_BIT = 0x0001
    private const val STATUS_BIT = 0x0004; private const val LAT_MASK = 0x7FF; private const val LAT_SIGN = 0x400
    private const val LAT_EXT = 0x800; private const val RANGE_SHIFT = 11; private const val RANGE_MASK = 0x1FFF
    private const val RANGE_SIGN = 0x1000; private const val RANGE_EXT = 0x2000
    private const val OFF_CLASS = 1; private const val OFF_B0 = 2; private const val OFF_B1 = 3
    private const val OFF_B2 = 4; private const val OFF_LEN = 5; private const val OFF_WID = 6
    private const val OFF_SPD_Y = 7; private const val OFF_SPD_X = 8
    private const val RANGE_SCALE_M = 0.1f; private const val DIM_SCALE_M = 0.25f; private const val SPD_SCALE = 0.5f
    private const val UNKNOWN_SPEED_SENTINEL = 0x80; private const val MAX_RANGE_M = 180.0f
    private const val IN_LANE_M = 1.0f; private const val CHANGING_LANE_M = 2.2f

    const val FAST_APPROACHING_MPS = 15.0f; const val WIDE_LATERAL_PHANTOM_MIN_OFFSET_M = 15.0f
    const val LARGE_VEHICLE_MIN_LENGTH_METERS = 6.0f; const val LARGE_VEHICLE_MIN_WIDTH_METERS = 2.25f
    const val CAR_MIN_LENGTH_METERS = 3.0f; const val CAR_MIN_WIDTH_METERS = 1.5f

    /** Returns `true` for RearVue 820 5- or 6-byte device-status frames (LE header bit 2 `0x0004` set). */
    @JvmStatic
    fun isV2StatusFrame(payload: ByteArray?): Boolean =
        payload != null && (payload.size == STATUS_LEN_5 || payload.size == STATUS_LEN_6) &&
            (readLeHeader(payload) and STATUS_BIT) != 0

    /** Returns `true` for 20+ byte RearVue 820 multi-target continuation fragments (`0x00`, `REQ-CON-030.3.3`). */
    @JvmStatic
    fun isV2ContinuationFrame(payload: ByteArray?): Boolean =
        payload != null && payload.size >= MIN_CONTINUATION_FRAME_LEN &&
            (payload.size - HEADER_BYTES) % TARGET_BYTES == 0 &&
            (payload[0].toInt() and LOW_NIBBLE_MASK) == CONTINUATION_LOW_NIBBLE &&
            (readLeHeader(payload) and STATUS_BIT) == 0

    /** Decodes a BLE V2 notification into a [RadarV2DecodedFrame], or `null` for status/invalid frames. */
    @JvmStatic
    @Suppress("ReturnCount")
    fun decodeV2Packet(payload: ByteArray?): RadarV2DecodedFrame? {
        if (payload == null || payload.size < HEADER_BYTES) return null
        val header = readLeHeader(payload)
        val sequenceByte = payload[1].toInt() and BYTE_MASK
        if (payload.size == HEADER_BYTES) {
            return if ((header and IDLE_BIT) != 0 || payload[0] == TARGET_LOW_NIBBLE.toByte()) {
                RadarV2DecodedFrame(sequenceByte, isContinuation = false, targets = Collections.emptyList())
            } else null
        }
        if (isV2StatusFrame(payload)) return null
        val isMulti = payload.size >= MIN_TARGET_FRAME_LEN && (payload.size - HEADER_BYTES) % TARGET_BYTES == 0
        val lowNibble = payload[0].toInt() and LOW_NIBBLE_MASK
        val isFinalTarget = lowNibble == TARGET_LOW_NIBBLE && (header and STATUS_BIT) == 0
        val isContinuation = isV2ContinuationFrame(payload)
        if (!isMulti || (!isFinalTarget && !isContinuation)) return null
        val numTargets = (payload.size - HEADER_BYTES) / TARGET_BYTES
        val targets = ArrayList<RadarTarget>(numTargets)
        for (i in 0 until numTargets) targets.add(decodeTarget(payload, HEADER_BYTES + i * TARGET_BYTES))
        return RadarV2DecodedFrame(sequenceByte, isContinuation, targets)
    }

    /** Parses a BLE V2 notification into targets, empty list (2-byte idle heartbeat), or `null` (status/invalid). */
    @JvmStatic
    fun parseV2ThreatPacket(payload: ByteArray?): List<RadarTarget>? = decodeV2Packet(payload)?.targets

    /** Classifies [VehicleSizeCategory] strictly from physical target length and width (`REQ-CON-030.3.3`). */
    @JvmStatic
    fun classifyVehicleSize(lengthMeters: Float, widthMeters: Float): VehicleSizeCategory = when {
        lengthMeters >= LARGE_VEHICLE_MIN_LENGTH_METERS || widthMeters >= LARGE_VEHICLE_MIN_WIDTH_METERS ->
            VehicleSizeCategory.TRUCK_OR_BUS
        lengthMeters >= CAR_MIN_LENGTH_METERS || widthMeters >= CAR_MIN_WIDTH_METERS -> VehicleSizeCategory.CAR
        else -> VehicleSizeCategory.UNKNOWN_OR_LIGHT
    }

    private fun readLeHeader(payload: ByteArray): Int =
        (payload[0].toInt() and BYTE_MASK) or ((payload[1].toInt() and BYTE_MASK) shl BYTE_SHIFT)

    private fun decodeTarget(payload: ByteArray, offset: Int): RadarTarget {
        val targetId = payload[offset].toInt() and BYTE_MASK
        val threatClass = RadarV2ThreatClass.fromWireCode(payload[offset + OFF_CLASS].toInt() and BYTE_MASK)
        val packed = (payload[offset + OFF_B0].toInt() and BYTE_MASK) or
            ((payload[offset + OFF_B1].toInt() and BYTE_MASK) shl BYTE_SHIFT) or
            ((payload[offset + OFF_B2].toInt() and BYTE_MASK) shl WORD_SHIFT)
        var latBits = packed and LAT_MASK; if ((latBits and LAT_SIGN) != 0) latBits -= LAT_EXT
        val lateralOffsetMeters = latBits * RANGE_SCALE_M
        var rangeBits = (packed ushr RANGE_SHIFT) and RANGE_MASK
        if ((rangeBits and RANGE_SIGN) != 0) rangeBits -= RANGE_EXT
        val rangeMeters = rangeBits * RANGE_SCALE_M
        val lengthMeters = (payload[offset + OFF_LEN].toInt() and BYTE_MASK) * DIM_SCALE_M
        val widthMeters = (payload[offset + OFF_WID].toInt() and BYTE_MASK) * DIM_SCALE_M
        val sizeCategory = classifyVehicleSize(lengthMeters, widthMeters)
        val rawSpeedY = payload[offset + OFF_SPD_Y]
        val speedYUnknown = (rawSpeedY.toInt() and BYTE_MASK) == UNKNOWN_SPEED_SENTINEL
        val isReceding = !speedYUnknown && rawSpeedY > 0
        val approachSpeedMps = if (speedYUnknown) 0.0f else (-rawSpeedY * SPD_SCALE).coerceAtLeast(0.0f)
        val longitudinalSpeedMps: Float? = if (speedYUnknown) null else approachSpeedMps
        val rawSpeedX = payload[offset + OFF_SPD_X]
        val speedXMps: Float? =
            if ((rawSpeedX.toInt() and BYTE_MASK) != UNKNOWN_SPEED_SENTINEL) rawSpeedX * SPD_SCALE else null
        val unconfirmedWidePhantom = isUnconfirmedWideLateralPhantom(
            lengthMeters, widthMeters, lateralOffsetMeters, approachSpeedMps
        )
        val threatLevel = classifyThreatLevel(
            threatClass, speedYUnknown, isReceding, rangeMeters, approachSpeedMps, unconfirmedWidePhantom
        )
        return RadarTarget(
            targetId, rangeMeters, approachSpeedMps, threatLevel, lateralOffsetMeters,
            longitudinalSpeedMps, speedXMps, widthMeters, lengthMeters,
            sizeCategory, classifyLaneState(lateralOffsetMeters)
        )
    }

    internal fun isUnconfirmedWideLateralPhantom(
        lengthMeters: Float, widthMeters: Float, lateralOffsetMeters: Float, approachSpeedMps: Float
    ): Boolean = lengthMeters == 0.0f && widthMeters == 0.0f &&
        abs(lateralOffsetMeters) > WIDE_LATERAL_PHANTOM_MIN_OFFSET_M && approachSpeedMps >= FAST_APPROACHING_MPS

    private fun classifyThreatLevel(
        threatClass: RadarV2ThreatClass, speedYUnknown: Boolean, isReceding: Boolean, rangeMeters: Float,
        approachSpeedMps: Float, unconfirmedWidePhantom: Boolean
    ): ThreatLevel {
        val validRange = rangeMeters.isFinite() && rangeMeters > 0.0f && rangeMeters <= MAX_RANGE_M
        val eligible = threatClass.isActiveCorridorThreat && !speedYUnknown && !isReceding &&
            validRange && !unconfirmedWidePhantom
        return when {
            eligible && approachSpeedMps >= FAST_APPROACHING_MPS -> ThreatLevel.FAST_APPROACHING
            eligible -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        }
    }

    private fun classifyLaneState(lateralOffsetMeters: Float): LaneState = when {
        abs(lateralOffsetMeters) < IN_LANE_M -> LaneState.IN_RIDER_LANE
        abs(lateralOffsetMeters) <= CHANGING_LANE_M -> LaneState.CHANGING_LANE
        else -> LaneState.PASSING_LANE
    }
}

/**
 * Pure-JVM, leaf-locked stateful phantom-track filter for Garmin Varia RearVue 820 BLE V2 scans (`REQ-CON-030.3.5`).
 *
 * Suppresses unconfirmed wide-lateral high-speed phantoms and masked-`0x00` (`lat = 0.0 m`) snap-to-zero bursts
 * persisting in `byte[1] = 0x24`, blocks snap-unmask/teleport false recoveries via `lastNonZeroLatMeters`, resets
 * stale state on TTL expiry or bidirectional closer-range 8-bit `tid` reuse, and excludes `ThreatLevel.NONE` clutter
 * from live overlay targets while preserving post-pass `rangeMeters <= 0.0 m` tails of active in-corridor tracks.
 */
class RadarV2PhantomTrackFilter {
    private class TrackState(
        var lastSeenMs: Long, var lastRangeMeters: Float, var lastNonZeroLatMeters: Float?,
        var everInCorridor: Boolean, var everActive: Boolean, var wideFastOrigin: Boolean, var snapPhantom: Boolean
    )

    private val lock = Any()
    private val tracks = HashMap<Int, TrackState>()

    /** Filters a reassembled BLE V2 scan at monotonic timestamp [nowMs] into live and aggregator target lists. */
    fun filterScan(targets: List<RadarTarget>, nowMs: Long): RadarV2FilteredScan = synchronized(lock) {
        pruneStaleTracksLocked(nowMs)
        if (targets.isEmpty()) return@synchronized EMPTY_SCAN
        val live = ArrayList<RadarTarget>(targets.size)
        val agg = ArrayList<RadarTarget>(targets.size)
        for (target in targets) processTargetLocked(target, nowMs, live, agg)
        RadarV2FilteredScan(liveDisplayTargets = live, aggregatorTargets = agg)
    }

    /** Clears all tracked phantom/corridor state (disconnect, V1 fallback, watchdog, or session reset). */
    fun reset() { synchronized(lock) { tracks.clear() } }

    private fun pruneStaleTracksLocked(nowMs: Long) {
        val it = tracks.entries.iterator()
        while (it.hasNext()) {
            val dtMs = nowMs - it.next().value.lastSeenMs
            if (dtMs > STALE_TRACK_TIMEOUT_MS || dtMs < 0L) it.remove()
        }
    }

    private fun processTargetLocked(
        target: RadarTarget, nowMs: Long, liveOut: MutableList<RadarTarget>, aggOut: MutableList<RadarTarget>
    ) {
        if (!target.rangeMeters.isFinite()) {
            val sanitized = if (target.threatLevel == ThreatLevel.NONE) target
            else target.copy(threatLevel = ThreatLevel.NONE)
            aggOut.add(sanitized)
            return
        }
        val finiteLat = target.lateralOffsetMeters?.takeIf { it.isFinite() }
        val prior = resolveContinuingTrackLocked(target.targetId, target.rangeMeters, nowMs)
        val state = if (prior == null) createTrackStateLocked(target, finiteLat, nowMs)
        else advanceTrackStateLocked(prior, target, finiteLat, nowMs)
        val suppressed = isSuppressed(state)
        val effThreat = if (suppressed) ThreatLevel.NONE else target.threatLevel
        val effective = if (effThreat == target.threatLevel) target else target.copy(threatLevel = effThreat)
        aggOut.add(effective)
        val absLat = finiteLat?.let { abs(it) }
        val keepPostPassTail = state.everActive && !suppressed && target.rangeMeters <= 0.0f &&
            absLat != null && absLat <= PASSING_TAIL_MAX_LATERAL_M
        if (effThreat != ThreatLevel.NONE || keepPostPassTail) liveOut.add(effective)
    }

    private fun resolveContinuingTrackLocked(targetId: Int, rangeMeters: Float, nowMs: Long): TrackState? {
        val existing = tracks[targetId] ?: return null
        val dtSec = (nowMs - existing.lastSeenMs).coerceAtLeast(0L) / MS_PER_SECOND
        val maxClosure = max(RANGE_JUMP_RESET_METERS, MAX_CLOSURE_RESET_MPS * dtSec + CLOSURE_RESET_MARGIN_M)
        val jumpedFar = (rangeMeters - existing.lastRangeMeters) > RANGE_JUMP_RESET_METERS
        val jumpedClose = (existing.lastRangeMeters - rangeMeters) > maxClosure
        return if (jumpedFar || jumpedClose) null else existing
    }

    private fun createTrackStateLocked(target: RadarTarget, finiteLat: Float?, nowMs: Long): TrackState {
        val len = target.vehicleLengthMeters?.takeIf { it.isFinite() } ?: 0.0f
        val wid = target.vehicleWidthMeters?.takeIf { it.isFinite() } ?: 0.0f
        val spd = target.approachSpeedMps.takeIf { it.isFinite() } ?: 0.0f
        val bornWideFast = finiteLat != null &&
            RadarV2PacketDecoder.isUnconfirmedWideLateralPhantom(len, wid, finiteLat, spd)
        val effThreat = if (bornWideFast) ThreatLevel.NONE else target.threatLevel
        return TrackState(
            lastSeenMs = nowMs, lastRangeMeters = target.rangeMeters,
            lastNonZeroLatMeters = finiteLat?.takeIf { abs(it) >= ZERO_LAT_EPS_M },
            everInCorridor = !bornWideFast && effThreat != ThreatLevel.NONE && isInCorridorNonZero(finiteLat),
            everActive = !bornWideFast && effThreat != ThreatLevel.NONE,
            wideFastOrigin = bornWideFast, snapPhantom = false
        ).also { tracks[target.targetId] = it }
    }

    private fun advanceTrackStateLocked(
        state: TrackState, target: RadarTarget, finiteLat: Float?, nowMs: Long
    ): TrackState {
        val spd = target.approachSpeedMps.takeIf { it.isFinite() } ?: 0.0f
        if (shouldFlagSnapPhantom(state, finiteLat, spd)) {
            state.snapPhantom = true
        }
        if (isSuppressed(state)) {
            updateSuppressedLateralLocked(state, target, finiteLat)
        } else {
            if (finiteLat != null && abs(finiteLat) >= ZERO_LAT_EPS_M) state.lastNonZeroLatMeters = finiteLat
            if (target.threatLevel != ThreatLevel.NONE) {
                state.everActive = true
                if (isInCorridorNonZero(finiteLat)) state.everInCorridor = true
            }
        }
        state.lastSeenMs = nowMs; state.lastRangeMeters = target.rangeMeters
        return state
    }

    private fun shouldFlagSnapPhantom(state: TrackState, finiteLat: Float?, spd: Float): Boolean {
        val prevNonZero = state.lastNonZeroLatMeters ?: return false
        val isZeroLat = finiteLat != null && abs(finiteLat) < ZERO_LAT_EPS_M
        val snappedToZero = abs(prevNonZero) >= SNAP_ORIGIN_MIN_LATERAL_M && isZeroLat
        val fastOrWide = spd >= RadarV2PacketDecoder.FAST_APPROACHING_MPS || state.wideFastOrigin
        return snappedToZero && !state.everInCorridor && fastOrWide
    }

    private fun updateSuppressedLateralLocked(state: TrackState, target: RadarTarget, finiteLat: Float?) {
        if (finiteLat == null || abs(finiteLat) < ZERO_LAT_EPS_M) return
        val prevNonZero = state.lastNonZeroLatMeters
        if (prevNonZero != null && abs(finiteLat - prevNonZero) >= SNAP_ORIGIN_MIN_LATERAL_M) return
        state.lastNonZeroLatMeters = finiteLat
        if (isInCorridorNonZero(finiteLat) && target.threatLevel != ThreatLevel.NONE) {
            state.wideFastOrigin = false; state.snapPhantom = false
            state.everInCorridor = true; state.everActive = true
        }
    }

    private fun isSuppressed(state: TrackState): Boolean =
        state.snapPhantom || (state.wideFastOrigin && !state.everInCorridor)

    private fun isInCorridorNonZero(finiteLat: Float?): Boolean =
        finiteLat != null && abs(finiteLat) >= ZERO_LAT_EPS_M && abs(finiteLat) <= IN_CORRIDOR_CONFIRM_LATERAL_M

    companion object {
        const val SNAP_ORIGIN_MIN_LATERAL_M = 10.0f; const val ZERO_LAT_EPS_M = 0.05f
        const val IN_CORRIDOR_CONFIRM_LATERAL_M = 8.0f; const val PASSING_TAIL_MAX_LATERAL_M = 8.0f
        const val STALE_TRACK_TIMEOUT_MS = 2_000L; const val RANGE_JUMP_RESET_METERS = 25.0f
        const val MAX_CLOSURE_RESET_MPS = 50.0f; const val CLOSURE_RESET_MARGIN_M = 10.0f
        private const val MS_PER_SECOND = 1_000.0f
        private val EMPTY_SCAN = RadarV2FilteredScan(Collections.emptyList(), Collections.emptyList())
    }
}
