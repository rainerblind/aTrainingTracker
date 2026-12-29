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

import kotlin.math.abs

/**
 * Pure-Kotlin monotonic clock normalizer unifying GNSS (`Location.elapsedRealtimeNanos`),
 * hardware IMU (`SensorEvent.timestamp`), and external wheel measurements onto Android's
 * `CLOCK_BOOTTIME` (`elapsedRealtime`) millisecond domain while preserving authentic UTC
 * wall-clock epoch timestamps at external persistence boundaries (`REQ-FIL-042`, `ATT-9600`).
 *
 * Cross-device & test invariants:
 * 1. Standard Android `CLOCK_BOOTTIME` sensors (`|sensorMs - refNowMs| <= 5 s`) use
 *    `event.timestamp / 1_000_000L` directly (`offset = 0`), preserving FIFO/CHRE intervals.
 * 2. Divergent OEM HALs (`uptimeMillis` pausing across deep sleep or Unix epoch nanoseconds
 *    with `> 5 s` skew) latch and drift-reanchor per-sensor-type offsets onto `elapsedRealtime`.
 * 3. Plain-JVM tests where `SystemClock` is unmocked (`elapsedRealtimeNanosProvider() <= 0L`)
 *    degrade cleanly to [wallClockMillisProvider], and Robolectric paused-clock tests remain
 *    coherent across late-arriving sensor types without freezing.
 * 4. Leaf-only internal lock (`lock`) never acquires device or EKF monitors.
 */
@Suppress("MagicNumber")
class AttFusedTimestampNormalizer(
    private val elapsedRealtimeNanosProvider: () -> Long,
    private val wallClockMillisProvider: () -> Long
) {
    companion object {
        /** Nanoseconds per millisecond conversion factor. */
        const val NS_PER_MS = 1_000_000L
        private const val MAX_SAFE_NS_MS = Long.MAX_VALUE / NS_PER_MS
        /** Max allowed skew (5 s) before classifying a sensor HAL as non-`CLOCK_BOOTTIME`. */
        const val OEM_CLOCK_DIVERGENCE_THRESHOLD_MS = 5_000L
        /** Max allowed skew (5 min) before classifying a location `elapsedRealtimeNanos` as broken. */
        const val MAX_LOCATION_DOMAIN_SKEW_MS = 300_000L
        /** Floor distinguishing Unix epoch milliseconds (>= 2017-07-14) from monotonic/synthetic clocks. */
        const val UNIX_EPOCH_MS_FLOOR = 1_500_000_000_000L

        private fun isSyntheticNonEpochMs(ms: Long): Boolean = ms in 1L until UNIX_EPOCH_MS_FLOOR
        private fun msToNsClamped(ms: Long): Long = ms.coerceIn(-MAX_SAFE_NS_MS, MAX_SAFE_NS_MS) * NS_PER_MS
        private fun addOffsetNsSafe(baseNs: Long, offsetMs: Long): Long {
            val deltaNs = if (offsetMs != 0L && abs(offsetMs) <= MAX_SAFE_NS_MS) offsetMs * NS_PER_MS else 0L
            val sum = baseNs + deltaNs
            val sumValid = offsetMs != 0L && abs(offsetMs) <= MAX_SAFE_NS_MS &&
                (((baseNs xor sum) and (deltaNs xor sum)) >= 0L)
            return when {
                offsetMs == 0L -> baseNs
                sumValid -> sum
                else -> msToNsClamped((baseNs / NS_PER_MS) + offsetMs)
            }
        }
    }

    private val lock = Any()
    private val oemOffsetMsByType = HashMap<Int, Long>()
    private val lastResolvedSensorMsByType = HashMap<Int, Long>()
    private val lastResolvedSensorNsByType = HashMap<Int, Long>()
    private var initialPlatformMonoMs: Long = Long.MIN_VALUE; private var lastResolvedLocationMs: Long = Long.MIN_VALUE
    private var lastResolvedLocationNs: Long = Long.MIN_VALUE
    private var lastResolvedMonotonicMs: Long = Long.MIN_VALUE
    private var lastResolvedMonotonicNs: Long = Long.MIN_VALUE; private var usesSyntheticClockOnJvm: Boolean = false
    private var wallOriginMs: Long = Long.MIN_VALUE; private var monoOriginMs: Long = Long.MIN_VALUE

    private fun safePlatformElapsedNanos(): Long = try {
        elapsedRealtimeNanosProvider().let { if (it > 0L) it else 0L }
    } catch (_: Throwable) { 0L }

    private fun notePlatformMonoLocked(rawPlatformMonoMs: Long) {
        if (initialPlatformMonoMs == Long.MIN_VALUE) initialPlatformMonoMs = rawPlatformMonoMs
    }

    private fun noteResolvedMonotonicLocked(resolvedMs: Long) {
        if (lastResolvedMonotonicMs == Long.MIN_VALUE || resolvedMs > lastResolvedMonotonicMs) {
            lastResolvedMonotonicMs = resolvedMs
        }
    }

    private fun noteSyntheticClockLocked(syntheticNs: Long) {
        if (!usesSyntheticClockOnJvm) {
            usesSyntheticClockOnJvm = true
            if (lastResolvedMonotonicNs != Long.MIN_VALUE &&
                lastResolvedMonotonicNs / NS_PER_MS >= UNIX_EPOCH_MS_FLOOR
            ) {
                lastResolvedMonotonicNs = syntheticNs
                lastResolvedMonotonicMs = syntheticNs / NS_PER_MS
            }
        }
    }

    private fun noteResolvedMonotonicNsLocked(resolvedNs: Long) {
        if (lastResolvedMonotonicNs == Long.MIN_VALUE || resolvedNs > lastResolvedMonotonicNs) {
            lastResolvedMonotonicNs = resolvedNs
        }
        noteResolvedMonotonicLocked(resolvedNs / NS_PER_MS)
    }

    /** Returns unified monotonic nanoseconds (coherent on plain-JVM synthetic timelines; `REQ-FIL-101.1`). */
    fun currentMonotonicNs(): Long {
        val platformNs = safePlatformElapsedNanos(); val hasPlatformMono = platformNs > 0L
        val wallNowMs = if (hasPlatformMono) 0L else wallClockMillisProvider()
        synchronized(lock) {
            if (hasPlatformMono) {
                notePlatformMonoLocked(platformNs / NS_PER_MS)
            } else if (usesSyntheticClockOnJvm && wallNowMs >= UNIX_EPOCH_MS_FLOOR &&
                lastResolvedMonotonicNs != Long.MIN_VALUE
            ) return lastResolvedMonotonicNs
            val rawMonoNs = if (hasPlatformMono) platformNs else msToNsClamped(wallNowMs)
            val resolved = if (lastResolvedMonotonicNs != Long.MIN_VALUE && rawMonoNs < lastResolvedMonotonicNs) {
                lastResolvedMonotonicNs
            } else rawMonoNs
            noteResolvedMonotonicNsLocked(resolved)
            return resolved
        }
    }

    /** Returns unified monotonic milliseconds (`SystemClock.elapsedRealtime` or coherent JVM fallback). */
    fun currentMonotonicMs(): Long = currentMonotonicNs() / NS_PER_MS

    private fun computeLocationCandidateMs(
        locationElapsedRealtimeNanos: Long,
        locationTimeMs: Long,
        hasPlatformMono: Boolean,
        rawPlatformMonoMs: Long
    ): Long = when {
        locationElapsedRealtimeNanos > 0L -> {
            val locMonoMs = locationElapsedRealtimeNanos / 1_000_000L
            val isBrokenEpochDomain = hasPlatformMono &&
                locMonoMs >= UNIX_EPOCH_MS_FLOOR &&
                rawPlatformMonoMs < UNIX_EPOCH_MS_FLOOR
            val isWildlySkewed = hasPlatformMono &&
                abs(locMonoMs - rawPlatformMonoMs) > MAX_LOCATION_DOMAIN_SKEW_MS
            if (isBrokenEpochDomain || isWildlySkewed) rawPlatformMonoMs else locMonoMs
        }
        hasPlatformMono -> {
            if (locationTimeMs in 1L until UNIX_EPOCH_MS_FLOOR) locationTimeMs else rawPlatformMonoMs
        }
        locationTimeMs > 0L -> locationTimeMs
        else -> wallClockMillisProvider()
    }

    /**
     * Resolves an external auxiliary [android.location.Location] timestamp (e.g. fallback `GNSS_FUSED`)
     * onto the monotonic millisecond clock without clamping stale timestamps forward or mutating
     * primary GPS clock state (`REQ-FIL-078.2`).
     */
    fun resolveExternalLocationTimestampMs(locationElapsedRealtimeNanos: Long, locationTimeMs: Long): Long {
        val platformNs = safePlatformElapsedNanos()
        val hasPlatformMono = platformNs > 0L
        val rawPlatformMonoMs = if (hasPlatformMono) platformNs / 1_000_000L else 0L
        return computeLocationCandidateMs(
            locationElapsedRealtimeNanos, locationTimeMs, hasPlatformMono, rawPlatformMonoMs
        )
    }

    /** Resolves GNSS location onto unified monotonic nanoseconds preserving sub-ms precision (`REQ-FIL-101.1`). */
    fun resolveLocationTimestampNs(locationElapsedRealtimeNanos: Long, locationTimeMs: Long): Long {
        val platformNs = safePlatformElapsedNanos(); val hasPlatformMono = platformNs > 0L
        val rawPlatformMonoMs = if (hasPlatformMono) platformNs / NS_PER_MS else 0L
        val rawCandidateNs = if (locationElapsedRealtimeNanos > 0L) {
            val locMonoMs = locationElapsedRealtimeNanos / NS_PER_MS
            val isBrokenEpoch = hasPlatformMono &&
                locMonoMs >= UNIX_EPOCH_MS_FLOOR && rawPlatformMonoMs < UNIX_EPOCH_MS_FLOOR
            val isWildlySkewed = hasPlatformMono && abs(locMonoMs - rawPlatformMonoMs) > MAX_LOCATION_DOMAIN_SKEW_MS
            if (isBrokenEpoch || isWildlySkewed) platformNs else locationElapsedRealtimeNanos
        } else msToNsClamped(computeLocationCandidateMs(0L, locationTimeMs, hasPlatformMono, rawPlatformMonoMs))

        synchronized(lock) {
            if (hasPlatformMono) notePlatformMonoLocked(rawPlatformMonoMs)
            else if (isSyntheticNonEpochMs(rawCandidateNs / NS_PER_MS)) noteSyntheticClockLocked(rawCandidateNs)
            val prevLocNs = lastResolvedLocationNs
            val monotonicLocNs = if (prevLocNs != Long.MIN_VALUE && rawCandidateNs < prevLocNs) {
                prevLocNs
            } else rawCandidateNs
            lastResolvedLocationNs = monotonicLocNs; lastResolvedLocationMs = monotonicLocNs / NS_PER_MS
            noteResolvedMonotonicNsLocked(monotonicLocNs)
            return monotonicLocNs
        }
    }

    /** Resolves GNSS location onto monotonic milliseconds (`REQ-FIL-042.1`). */
    fun resolveLocationTimestampMs(locationElapsedRealtimeNanos: Long, locationTimeMs: Long): Long =
        resolveLocationTimestampNs(locationElapsedRealtimeNanos, locationTimeMs) / NS_PER_MS

    private fun resolveSensorOffsetMsLocked(
        sensorType: Int, sensorMs: Long, hasPlatformMono: Boolean, rawPlatformMonoMs: Long, refNowMs: Long
    ): Long {
        val platformAdvanced = hasPlatformMono && initialPlatformMonoMs != Long.MIN_VALUE &&
            rawPlatformMonoMs > initialPlatformMonoMs
        val existingOffset = oemOffsetMsByType[sensorType]
        if (existingOffset == null) {
            val initOff = if (abs(sensorMs - refNowMs) <= OEM_CLOCK_DIVERGENCE_THRESHOLD_MS) 0L else refNowMs - sensorMs
            oemOffsetMsByType[sensorType] = initOff; return initOff
        }
        val alignedMs = sensorMs + existingOffset
        val drifted = (rawPlatformMonoMs - alignedMs) > OEM_CLOCK_DIVERGENCE_THRESHOLD_MS ||
            (platformAdvanced && (alignedMs - rawPlatformMonoMs) > OEM_CLOCK_DIVERGENCE_THRESHOLD_MS)
        return if (drifted) {
            (rawPlatformMonoMs - sensorMs).also { oemOffsetMsByType[sensorType] = it }
        } else existingOffset
    }

    private fun fallbackMonotonicNsLocked(hasPlatformMono: Boolean, platformNs: Long, rawPlatformMonoMs: Long): Long =
        when {
            !hasPlatformMono && usesSyntheticClockOnJvm && rawPlatformMonoMs >= UNIX_EPOCH_MS_FLOOR &&
                lastResolvedMonotonicNs != Long.MIN_VALUE -> lastResolvedMonotonicNs
            hasPlatformMono && lastResolvedMonotonicNs != Long.MIN_VALUE &&
                lastResolvedMonotonicNs > platformNs -> lastResolvedMonotonicNs
            hasPlatformMono -> platformNs
            else -> msToNsClamped(rawPlatformMonoMs)
        }

    private fun computeSensorCandidateNsLocked(
        sensorType: Int, sensorTimestampNs: Long, hasPlatformMono: Boolean, platformNs: Long, rawPlatformMonoMs: Long
    ): Long {
        val sensorMs = sensorTimestampNs / NS_PER_MS
        return when {
            sensorTimestampNs <= 0L -> fallbackMonotonicNsLocked(hasPlatformMono, platformNs, rawPlatformMonoMs)
            !hasPlatformMono && isSyntheticNonEpochMs(sensorMs) -> {
                noteSyntheticClockLocked(sensorTimestampNs); sensorTimestampNs
            }
            else -> {
                val refNowMs = if (hasPlatformMono && lastResolvedMonotonicMs != Long.MIN_VALUE &&
                    lastResolvedMonotonicMs > rawPlatformMonoMs
                ) lastResolvedMonotonicMs else rawPlatformMonoMs
                val off = resolveSensorOffsetMsLocked(
                    sensorType, sensorMs, hasPlatformMono, rawPlatformMonoMs, refNowMs
                )
                addOffsetNsSafe(sensorTimestampNs, off)
            }
        }
    }

    /** Resolves hardware SensorEvent onto unified monotonic nanoseconds (`REQ-FIL-042.2`, `REQ-FIL-101.1`). */
    fun resolveSensorEventTimestampNs(sensorType: Int, sensorTimestampNs: Long): Long {
        val platformNs = safePlatformElapsedNanos(); val hasPlatformMono = platformNs > 0L
        val rawPlatformMonoMs = if (hasPlatformMono) platformNs / NS_PER_MS else wallClockMillisProvider()
        synchronized(lock) {
            val candidateNs = computeSensorCandidateNsLocked(
                sensorType, sensorTimestampNs, hasPlatformMono, platformNs, rawPlatformMonoMs
            )
            if (hasPlatformMono) notePlatformMonoLocked(rawPlatformMonoMs)
            val prevNs = lastResolvedSensorNsByType[sensorType]
            val monotonicNs = if (prevNs != null && candidateNs < prevNs) prevNs else candidateNs
            lastResolvedSensorNsByType[sensorType] = monotonicNs
            lastResolvedSensorMsByType[sensorType] = monotonicNs / NS_PER_MS
            noteResolvedMonotonicNsLocked(monotonicNs)
            return monotonicNs
        }
    }

    /** Resolves hardware SensorEvent onto monotonic milliseconds (`REQ-FIL-042.2`). */
    fun resolveSensorEventTimestampMs(sensorType: Int, sensorTimestampNs: Long): Long =
        resolveSensorEventTimestampNs(sensorType, sensorTimestampNs) / NS_PER_MS

    /**
     * Resolves an external wheel speed callback timestamp onto the unified monotonic millisecond
     * domain, mapping production wall-clock `MySensorManager` timestamps onto `elapsedRealtime`
     * while preserving explicit monotonic or synthetic relative test timestamps (`REQ-FIL-042.2`).
     */
    fun resolveWheelTimestampMs(incomingTimestampMs: Long): Long {
        val platformNs = safePlatformElapsedNanos()
        val hasPlatformMono = platformNs > 0L
        val rawPlatformMonoMs = if (hasPlatformMono) platformNs / 1_000_000L else 0L

        val rawCandidateMs = when {
            hasPlatformMono -> {
                if (incomingTimestampMs > 0L &&
                    (abs(incomingTimestampMs - rawPlatformMonoMs) <= OEM_CLOCK_DIVERGENCE_THRESHOLD_MS ||
                        incomingTimestampMs < UNIX_EPOCH_MS_FLOOR)
                ) {
                    incomingTimestampMs
                } else {
                    rawPlatformMonoMs
                }
            }
            incomingTimestampMs > 0L -> incomingTimestampMs
            else -> wallClockMillisProvider()
        }

        synchronized(lock) {
            val resolvedMs = when {
                hasPlatformMono -> {
                    notePlatformMonoLocked(rawPlatformMonoMs)
                    rawCandidateMs
                }
                isSyntheticNonEpochMs(rawCandidateMs) -> {
                    noteSyntheticClockLocked(msToNsClamped(rawCandidateMs))
                    rawCandidateMs
                }
                usesSyntheticClockOnJvm && rawCandidateMs >= UNIX_EPOCH_MS_FLOOR &&
                    lastResolvedMonotonicMs != Long.MIN_VALUE -> lastResolvedMonotonicMs
                else -> rawCandidateMs
            }
            noteResolvedMonotonicNsLocked(msToNsClamped(resolvedMs))
            return resolvedMs
        }
    }

    /**
     * Maps an internal monotonic millisecond timestamp to an authentic, NTP-rewind-immune UTC
     * epoch millisecond timestamp for external persistence (`MultisportTelemetryAnchor`, sidecars).
     * Passes through synthetic non-epoch test timelines unchanged (`REQ-FIL-042.1`).
     */
    fun toWallClockEpochMs(monotonicMs: Long): Long {
        if (monotonicMs == Long.MIN_VALUE) return wallClockMillisProvider()
        val wallNowMs = wallClockMillisProvider()
        if (monotonicMs >= UNIX_EPOCH_MS_FLOOR || wallNowMs < UNIX_EPOCH_MS_FLOOR) {
            return monotonicMs
        }
        synchronized(lock) {
            if (wallOriginMs == Long.MIN_VALUE || monoOriginMs == Long.MIN_VALUE) {
                wallOriginMs = wallNowMs
                monoOriginMs = monotonicMs
            }
            return wallOriginMs + (monotonicMs - monoOriginMs)
        }
    }

    /** Clears all latched OEM offsets, monotonic high-water marks, and UTC anchor origins. */
    fun reset() {
        synchronized(lock) {
            oemOffsetMsByType.clear(); lastResolvedSensorMsByType.clear(); lastResolvedSensorNsByType.clear()
            initialPlatformMonoMs = Long.MIN_VALUE; lastResolvedLocationMs = Long.MIN_VALUE
            lastResolvedLocationNs = Long.MIN_VALUE; lastResolvedMonotonicMs = Long.MIN_VALUE
            lastResolvedMonotonicNs = Long.MIN_VALUE; usesSyntheticClockOnJvm = false
            wallOriginMs = Long.MIN_VALUE; monoOriginMs = Long.MIN_VALUE
        }
    }
}
