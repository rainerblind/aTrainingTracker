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

/**
 * Outcome of feeding a decoded BLE V2 frame or timeout check into [RadarV2ScanReassembler]
 * (`REQ-CON-030.3.4`).
 */
data class RadarV2ReassemblyResult(
    val completedScans: List<List<RadarTarget>>,
    val hasPending: Boolean,
    val pendingRemainingMs: Long
)

/**
 * Pure-JVM, leaf-locked multi-fragment scan reassembler for Garmin Varia RearVue 820 BLE V2
 * (`6a4e3204`, `REQ-CON-030.3.4`).
 *
 * When 3+ vehicles are tracked simultaneously, RearVue 820 splits each scan across one or more
 * 20-byte `0x00` continuation fragments and a terminating `0x02` final fragment sharing identical
 * `sequenceByte` (`payload[1] & 0xFF`). This helper buffers continuations, emits one atomic merged
 * scan upon matching non-empty `0x02`, and fail-safe flushes buffered close-range threats when a
 * newer sequence byte, a 2-byte idle heartbeat, or [REASSEMBLY_TIMEOUT_MS] (`80 ms`) expires.
 */
class RadarV2ScanReassembler {
    private val lock = Any()
    private var pendingSequenceByte: Int? = null
    private var pendingFirstArrivalMs: Long = 0L
    private val pendingTargets = ArrayList<RadarTarget>()
    private var pendingFragmentCount: Int = 0

    /** Ingests a decoded V2 frame at monotonic timestamp [nowMs] and returns 0..2 atomic scans to publish. */
    fun onDecodedFrame(frame: RadarV2DecodedFrame, nowMs: Long): RadarV2ReassemblyResult = synchronized(lock) {
        if (frame.isContinuation) handleContinuationLocked(frame, nowMs) else handleFinalLocked(frame, nowMs)
    }

    /**
     * Flushes any pending continuation buffer whose age reached [REASSEMBLY_TIMEOUT_MS] (or clock moved
     * backwards), without prematurely flushing a fresher scan if a stale timer callback races.
     */
    fun flushIfExpired(nowMs: Long): RadarV2ReassemblyResult = synchronized(lock) {
        if (pendingSequenceByte == null) return@synchronized EMPTY_RESULT
        val elapsed = nowMs - pendingFirstArrivalMs
        if (elapsed >= REASSEMBLY_TIMEOUT_MS || elapsed < 0L) {
            RadarV2ReassemblyResult(listOf(drainPendingLocked()), hasPending = false, pendingRemainingMs = 0L)
        } else {
            RadarV2ReassemblyResult(
                completedScans = emptyList(),
                hasPending = true,
                pendingRemainingMs = REASSEMBLY_TIMEOUT_MS - elapsed
            )
        }
    }

    /** Clears all buffered continuation state (disconnect, V1 fallback, watchdog, or session reset). */
    fun reset() { synchronized(lock) { clearPendingLocked() } }

    /** Returns `true` while at least one `0x00` continuation fragment is awaiting its matching `0x02` final. */
    fun hasPendingFragment(): Boolean = synchronized(lock) { pendingSequenceByte != null }

    private fun handleContinuationLocked(frame: RadarV2DecodedFrame, nowMs: Long): RadarV2ReassemblyResult {
        val currentSeq = pendingSequenceByte
        val emitted = ArrayList<List<RadarTarget>>(1)
        val shouldStartFresh = currentSeq == null ||
            currentSeq != frame.sequenceByte ||
            isPendingStaleOrFullLocked(nowMs)
        if (shouldStartFresh) {
            if (currentSeq != null) emitted.add(drainPendingLocked())
            pendingSequenceByte = frame.sequenceByte
            pendingFirstArrivalMs = nowMs
            appendTargetsDeduped(pendingTargets, frame.targets)
            pendingFragmentCount = 1
        } else {
            appendTargetsDeduped(pendingTargets, frame.targets)
            pendingFragmentCount++
        }
        val remaining = (REASSEMBLY_TIMEOUT_MS - (nowMs - pendingFirstArrivalMs)).coerceIn(1L, REASSEMBLY_TIMEOUT_MS)
        return RadarV2ReassemblyResult(completedScans = emitted, hasPending = true, pendingRemainingMs = remaining)
    }

    private fun handleFinalLocked(frame: RadarV2DecodedFrame, nowMs: Long): RadarV2ReassemblyResult {
        val currentSeq = pendingSequenceByte ?: return RadarV2ReassemblyResult(listOf(frame.targets), false, 0L)
        val ageMs = nowMs - pendingFirstArrivalMs
        val canMerge = currentSeq == frame.sequenceByte && frame.targets.isNotEmpty() && ageMs in 0L..MAX_MERGE_AGE_MS
        val flushed = drainPendingLocked()
        val completed = if (canMerge) {
            val merged = ArrayList<RadarTarget>(flushed.size + frame.targets.size)
            merged.addAll(flushed)
            appendTargetsDeduped(merged, frame.targets)
            listOf<List<RadarTarget>>(merged)
        } else {
            listOf(flushed, frame.targets)
        }
        return RadarV2ReassemblyResult(completedScans = completed, hasPending = false, pendingRemainingMs = 0L)
    }

    private fun isPendingStaleOrFullLocked(nowMs: Long): Boolean {
        val elapsed = nowMs - pendingFirstArrivalMs
        return elapsed < 0L || elapsed >= REASSEMBLY_TIMEOUT_MS || pendingFragmentCount >= MAX_PENDING_FRAGMENTS
    }

    private fun drainPendingLocked(): List<RadarTarget> = ArrayList(pendingTargets).also { clearPendingLocked() }

    private fun clearPendingLocked() {
        pendingSequenceByte = null; pendingFirstArrivalMs = 0L; pendingTargets.clear(); pendingFragmentCount = 0
    }

    private fun appendTargetsDeduped(dest: MutableList<RadarTarget>, incoming: List<RadarTarget>) {
        for (target in incoming) {
            val idx = dest.indexOfFirst { it.targetId == target.targetId }
            if (idx >= 0) dest[idx] = target else dest.add(target)
        }
    }

    companion object {
        /** Bounded fail-safe flush window (`<= 100 ms`; `> 33 ms` observed BLE interval gap, `< 125 ms` scan). */
        const val REASSEMBLY_TIMEOUT_MS: Long = 80L

        /** Upper bound on chained `0x00` continuations per scan (`4 * 2 = 8` targets, RearVue hardware max). */
        const val MAX_PENDING_FRAGMENTS: Int = 4

        /** Maximum age allowing sequence-matched `0x00` + `0x02` merge before treating pending data as stale. */
        const val MAX_MERGE_AGE_MS: Long = 500L

        private val EMPTY_RESULT = RadarV2ReassemblyResult(emptyList(), hasPending = false, pendingRemainingMs = 0L)
    }
}
