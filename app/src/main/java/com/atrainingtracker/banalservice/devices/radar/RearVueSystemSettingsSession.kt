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
 * Pure-JVM leaf-locked session state for RearVue 820 `6a4e2f11` command `0x04` read-modify-write
 * and `0x04`-vs-`0x06` write-completion classification (`REQ-CON-077.1`, `ATT-10606`).
 *
 * Never invokes BLE/GATT callbacks while holding its internal leaf lock.
 */
class RearVueSystemSettingsSession {
    private val lock = Any()
    private var cached: RearVueSystemSettings? = null
    private var desiredThreatFlash: Boolean? = null
    private var lastDispatchedThreatFlash: Boolean? = null
    private var queryInFlight: Boolean = false
    private var querySentMs: Long = 0L
    private val pendingWriteKinds = ArrayDeque<Boolean>()

    /**
     * Computes the next `0x04` payload (either a `[0x04]` query if uncached or a 3-byte RMW write
     * preserving `brakeLight` & `orientation`) or `null` if already effective / query in flight.
     */
    fun requestThreatFlash(enabled: Boolean, nowMs: Long): ByteArray? = synchronized(lock) {
        desiredThreatFlash = enabled
        val current = cached
        if (current == null) {
            if (queryInFlight && (nowMs - querySentMs) <= QUERY_TIMEOUT_MS) {
                null
            } else {
                queryInFlight = true
                querySentMs = nowMs
                RearVueSystemSettingsCodec.buildQueryCommand()
            }
        } else {
            val alreadyEffective = lastDispatchedThreatFlash?.let { it == enabled }
                ?: (current.isThreatFlashEnabled == enabled)
            lastDispatchedThreatFlash = enabled
            if (alreadyEffective) null else RearVueSystemSettingsCodec.buildWriteCommand(current, enabled)
        }
    }

    /** Caches [parsed] indication and returns a deferred 3-byte RMW command if pending & non-StVZO. */
    fun onIndication(parsed: RearVueSystemSettings, isStvzo: Boolean): ByteArray? = synchronized(lock) {
        cached = parsed
        queryInFlight = false
        val desired = desiredThreatFlash
        if (desired == null || isStvzo) return@synchronized null
        val alreadyEffective = lastDispatchedThreatFlash?.let { it == desired }
            ?: (parsed.isThreatFlashEnabled == desired)
        lastDispatchedThreatFlash = desired
        if (alreadyEffective) null else RearVueSystemSettingsCodec.buildWriteCommand(parsed, desired)
    }

    /** Records an enqueued `6a4e2f11` write kind (`true = 0x04`, `false = 0x06`) for null-value fallback. */
    fun recordEnqueuedWrite(isSystemSettings: Boolean) = synchronized(lock) {
        pendingWriteKinds.addLast(isSystemSettings)
    }

    /**
     * Classifies a `6a4e2f11` write completion using payload byte 0 as primary discriminator,
     * draining any stale FIFO entries dropped by GATT timeouts/`execute() == false` on mismatch,
     * and falling back to FIFO strictly when [payload] is null/empty.
     */
    fun classifyWriteCompletion(payload: ByteArray?): Boolean = synchronized(lock) {
        when {
            RearVueSystemSettingsCodec.isSystemSettingsPayload(payload) -> {
                while (pendingWriteKinds.isNotEmpty() && pendingWriteKinds.removeFirst() != true) { /* drain */ }
                true
            }
            RearVueSystemSettingsCodec.isLightModePayload(payload) -> {
                while (pendingWriteKinds.isNotEmpty() && pendingWriteKinds.removeFirst() != false) { /* drain */ }
                false
            }
            else -> pendingWriteKinds.removeFirstOrNull() == true
        }
    }

    /** Clears in-flight/dedup latches after a non-zero `0x04` GATT write failure so retry succeeds. */
    fun onSystemSettingsWriteFailed() = synchronized(lock) {
        queryInFlight = false
        lastDispatchedThreatFlash = null
    }

    /** Clears pending desired/dispatched state when StVZO status is confirmed. */
    fun clearDesiredForStvzo() = synchronized(lock) {
        desiredThreatFlash = null
        lastDispatchedThreatFlash = null
    }

    /** Resets all connection-scoped state and pending write FIFO on disconnect/teardown. */
    fun reset() = synchronized(lock) {
        cached = null
        desiredThreatFlash = null
        lastDispatchedThreatFlash = null
        queryInFlight = false
        querySentMs = 0L
        pendingWriteKinds.clear()
    }

    fun getCachedForTesting(): RearVueSystemSettings? = synchronized(lock) { cached }

    companion object {
        const val QUERY_TIMEOUT_MS: Long = 3000L
    }
}
