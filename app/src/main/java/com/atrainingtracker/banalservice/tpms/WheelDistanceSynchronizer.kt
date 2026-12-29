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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.tpms

/**
 * Pure-JVM, thread-safe monotonic wheel-distance ring buffer providing zero-extrapolation
 * bracketed linear interpolation for asynchronous GNSS + BLE/ANT+ wheel telemetry
 * (`REQ-SEN-040.2`).
 *
 * Locking invariant: leaf lock only — never invokes external callbacks while holding [lock].
 */
class WheelDistanceSynchronizer {

    private class SampleRing {
        val timestampsMs = LongArray(RING_CAPACITY)
        val distancesMeters = DoubleArray(RING_CAPACITY)
        var size: Int = 0

        fun resetTo(distanceMeters: Double, timestampMonoMs: Long) {
            timestampsMs[0] = timestampMonoMs
            distancesMeters[0] = distanceMeters
            size = 1
        }

        fun latestTimestampMs(): Long = if (size > 0) timestampsMs[size - 1] else Long.MIN_VALUE
        fun latestDistanceMeters(): Double = if (size > 0) distancesMeters[size - 1] else Double.NaN

        fun append(distanceMeters: Double, timestampMonoMs: Long) {
            if (size > 0 && timestampMonoMs == timestampsMs[size - 1]) {
                distancesMeters[size - 1] = distanceMeters
                return
            }
            if (size < RING_CAPACITY) {
                timestampsMs[size] = timestampMonoMs
                distancesMeters[size] = distanceMeters
                size++
            } else {
                for (i in 1 until RING_CAPACITY) {
                    timestampsMs[i - 1] = timestampsMs[i]
                    distancesMeters[i - 1] = distancesMeters[i]
                }
                timestampsMs[RING_CAPACITY - 1] = timestampMonoMs
                distancesMeters[RING_CAPACITY - 1] = distanceMeters
            }
        }
    }

    private val lock = Any()
    private val rings = HashMap<Long, SampleRing>()

    /**
     * Records a wheel accumulated distance sample on the unified monotonic clock domain.
     *
     * @return `true` if a non-monotonic backward distance jump (`distanceMeters < prev - 1e-6`)
     * triggered a slot reset (caller should break the sensor's active iTPMS segment); `false` otherwise.
     */
    fun recordWheelDistance(sensorId: Long, distanceMeters: Double, timestampMonoMs: Long): Boolean {
        val valid = distanceMeters.isFinite() && distanceMeters >= 0.0 && timestampMonoMs >= 0L
        return if (!valid) {
            false
        } else {
            synchronized(lock) { recordWheelDistanceLocked(sensorId, distanceMeters, timestampMonoMs) }
        }
    }

    private fun recordWheelDistanceLocked(sensorId: Long, distanceMeters: Double, timestampMonoMs: Long): Boolean {
        val ring = rings[sensorId]
        var backwardJump = false
        if (ring == null || ring.size == 0) {
            (ring ?: SampleRing().also { rings[sensorId] = it }).resetTo(distanceMeters, timestampMonoMs)
        } else if (distanceMeters < ring.latestDistanceMeters() - BACKWARD_JUMP_TOLERANCE_M) {
            ring.resetTo(distanceMeters, timestampMonoMs)
            backwardJump = true
        } else if (timestampMonoMs >= ring.latestTimestampMs()) {
            ring.append(distanceMeters, timestampMonoMs)
        }
        return backwardJump
    }

    /**
     * Linearly interpolates accumulated wheel distance at [targetTsMonoMs] strictly when
     * bracketed by recorded monotonic samples (`t0 <= targetTsMonoMs <= t1`,
     * `t1 - t0 in 1..5000 ms`, `d1 >= d0`). Never extrapolates; returns `null` when unbracketed.
     */
    fun interpolateAt(sensorId: Long, targetTsMonoMs: Long): Double? = synchronized(lock) {
        val ring = rings[sensorId]
        if (ring == null || ring.size == 0) null else interpolateFromRing(ring, targetTsMonoMs)
    }

    private fun interpolateFromRing(ring: SampleRing, targetTsMonoMs: Long): Double? {
        var result: Double? = null
        var i = ring.size - 1
        while (i >= 0 && result == null) {
            if (ring.timestampsMs[i] == targetTsMonoMs) {
                result = ring.distancesMeters[i]
            } else if (i > 0 && targetTsMonoMs in ring.timestampsMs[i - 1]..ring.timestampsMs[i]) {
                val dt = ring.timestampsMs[i] - ring.timestampsMs[i - 1]
                val d0 = ring.distancesMeters[i - 1]
                val d1 = ring.distancesMeters[i]
                if (dt in 1L..MAX_INTERPOLATION_SPAN_MS && d1 >= d0) {
                    val fraction = (targetTsMonoMs - ring.timestampsMs[i - 1]).toDouble() / dt.toDouble()
                    result = d0 + (d1 - d0) * fraction
                }
                i = 0
            }
            i--
        }
        return result
    }

    /** Returns `true` iff [sensorId] has recorded a monotonic sample at or after [targetTsMonoMs]. */
    fun hasSampleAtOrAfter(sensorId: Long, targetTsMonoMs: Long): Boolean = synchronized(lock) {
        val ring = rings[sensorId]
        ring != null && ring.size > 0 && ring.latestTimestampMs() >= targetTsMonoMs
    }

    /** Clears buffered samples for a disconnected wheel sensor. */
    fun removeSensor(sensorId: Long) {
        synchronized(lock) { rings.remove(sensorId) }
    }

    /** Clears all buffered wheel samples (session reset / destroy). */
    fun reset() {
        synchronized(lock) { rings.clear() }
    }

    companion object {
        private const val RING_CAPACITY = 16
        private const val BACKWARD_JUMP_TOLERANCE_M = 1e-6
        const val MAX_INTERPOLATION_SPAN_MS = 5_000L
    }
}
