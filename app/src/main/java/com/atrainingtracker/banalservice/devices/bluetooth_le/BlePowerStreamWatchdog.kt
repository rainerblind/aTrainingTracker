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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.os.SystemClock

/**
 * Pure-JVM leaf-synchronized stream health and silent-connection watchdog for BLE Cycling Power
 * (`0x1818` / `0x2A63`) telemetry (`ATT-10690`, `REQ-CON-078`).
 *
 * Composes [BleHrmSilentConnectionWatchdog] for two-stage recovery (`12 s` CCCD re-enable -> `+12 s`
 * clean reconnect) across both cold-connect silence and mid-stream post-bond silence triggered once
 * the `6 s` monotonic staleness threshold clears stale instantaneous sensors.
 */
class BlePowerStreamWatchdog @JvmOverloads constructor(
    stalenessTimeoutMs: Long = DEFAULT_STALENESS_TIMEOUT_MS,
    silentWatchdogTimeoutMs: Long = DEFAULT_SILENT_WATCHDOG_TIMEOUT_MS
) {

    /** Decision returned after ingesting a valid `0x2A63` measurement packet. */
    data class PacketDecision(
        val cancelSilentWatchdog: Boolean,
        val stalenessGeneration: Long,
        val stalenessDelayMs: Long
    )

    /** Decision returned when evaluating a staleness timer wakeup. */
    data class StalenessDecision(
        val shouldClearSensors: Boolean,
        val rescheduleDelayMs: Long,
        val armSilentWatchdogGeneration: Long,
        val silentWatchdogDelayMs: Long
    )

    private val silentWatchdog = BleHrmSilentConnectionWatchdog()
    private var stalenessTimeoutMs: Long
    private var silentWatchdogTimeoutMs: Long
    private var lastPacketElapsedMs: Long = NO_PACKET
    private var sensorsClearedAsStale: Boolean = false
    private var stalenessGeneration: Long = 0L
    private var cccdFailureRetried: Boolean = false

    init {
        require(stalenessTimeoutMs > 0L) { "stalenessTimeoutMs must be positive: $stalenessTimeoutMs" }
        require(silentWatchdogTimeoutMs > 0L) { "silentWatchdogTimeoutMs must be positive: $silentWatchdogTimeoutMs" }
        this.stalenessTimeoutMs = stalenessTimeoutMs
        this.silentWatchdogTimeoutMs = silentWatchdogTimeoutMs
    }

    /** Resets staleness/retry state on service configuration and arms initial silent-connection recovery. */
    @Synchronized
    fun onConnected(): Long {
        lastPacketElapsedMs = NO_PACKET
        sensorsClearedAsStale = false
        cccdFailureRetried = false
        stalenessGeneration++
        return silentWatchdog.armOnConnected()
    }

    /** Records a valid `0x2A63` packet (including `0 W` coasting), disarms silent recovery, and advances staleness. */
    @Synchronized
    fun onValidPacketReceived(nowMs: Long): PacketDecision {
        val cancelSilent = silentWatchdog.onHrPacketReceived()
        lastPacketElapsedMs = nowMs
        sensorsClearedAsStale = false
        stalenessGeneration++
        return PacketDecision(cancelSilent, stalenessGeneration, stalenessTimeoutMs)
    }

    /**
     * Evaluates stream staleness at monotonic timestamp [nowMs], clamping backward clock steps to `0`.
     * Early wakeups request rescheduling; elapsed silence clears sensors and re-arms silent recovery.
     */
    @Synchronized
    fun evaluateStaleness(expectedStalenessGeneration: Long, nowMs: Long): StalenessDecision {
        if (expectedStalenessGeneration != stalenessGeneration
            || lastPacketElapsedMs == NO_PACKET
            || sensorsClearedAsStale
        ) {
            return StalenessDecision(false, NO_DELAY, NO_GENERATION, NO_DELAY)
        }
        val elapsed = (nowMs - lastPacketElapsedMs).coerceAtLeast(0L)
        return if (elapsed < stalenessTimeoutMs) {
            StalenessDecision(false, stalenessTimeoutMs - elapsed, NO_GENERATION, NO_DELAY)
        } else {
            sensorsClearedAsStale = true
            val watchdogGen = silentWatchdog.armOnConnected()
            val remainingSilentMs = (silentWatchdogTimeoutMs - elapsed).coerceAtLeast(0L)
            StalenessDecision(true, NO_DELAY, watchdogGen, remainingSilentMs)
        }
    }

    /** Advances the composed two-stage silent-connection watchdog when its timer elapses. */
    @Synchronized
    fun onSilentWatchdogElapsed(expectedWatchdogGeneration: Long): BleHrmSilentConnectionWatchdog.Action =
        silentWatchdog.onWatchdogElapsed(expectedWatchdogGeneration)

    /** Atomically consumes the single (`1x`) retry budget for a failed active-GATT `0x2A63` CCCD write. */
    @Synchronized
    fun consumeCccdFailureRetry(): Boolean {
        if (cccdFailureRetried) return false
        cccdFailureRetried = true
        return true
    }

    /** Resets staleness, retry state, and the composed silent-connection watchdog to `IDLE`. */
    @Synchronized
    fun reset() {
        silentWatchdog.reset()
        lastPacketElapsedMs = NO_PACKET
        sensorsClearedAsStale = false
        cccdFailureRetried = false
        stalenessGeneration++
    }

    /** Returns the current monotonic staleness generation token. */
    @Synchronized fun getStalenessGeneration(): Long = stalenessGeneration

    /** Returns the current monotonic silent-connection watchdog generation token. */
    @Synchronized fun getSilentWatchdogGeneration(): Long = silentWatchdog.getGeneration()

    /** Returns the current state of the composed two-stage silent-connection watchdog. */
    @Synchronized fun getSilentWatchdogState(): BleHrmSilentConnectionWatchdog.State = silentWatchdog.getState()

    /** Returns the configured silent-connection watchdog interval in milliseconds. */
    @Synchronized fun getSilentWatchdogTimeoutMs(): Long = silentWatchdogTimeoutMs

    /** Overrides the staleness expiration threshold for deterministic unit testing. */
    @Synchronized
    fun setStalenessTimeoutMs(timeoutMs: Long) {
        require(timeoutMs > 0L) { "stalenessTimeoutMs must be positive: $timeoutMs" }
        stalenessTimeoutMs = timeoutMs
    }

    /** Overrides the silent-connection watchdog interval for deterministic unit testing. */
    @Synchronized
    fun setSilentWatchdogTimeoutMs(timeoutMs: Long) {
        require(timeoutMs > 0L) { "silentWatchdogTimeoutMs must be positive: $timeoutMs" }
        silentWatchdogTimeoutMs = timeoutMs
    }

    companion object {
        const val DEFAULT_STALENESS_TIMEOUT_MS: Long = 6_000L
        const val DEFAULT_SILENT_WATCHDOG_TIMEOUT_MS: Long =
            BleHrmSilentConnectionWatchdog.DEFAULT_WATCHDOG_TIMEOUT_MS
        const val NO_GENERATION: Long = -1L
        const val NO_DELAY: Long = -1L
        private const val NO_PACKET: Long = Long.MIN_VALUE

        /** Monotonic clock backed by [SystemClock.elapsedRealtime] with plain-JVM fallback. */
        @JvmStatic
        fun defaultMonotonicClockMs(): Long =
            try { SystemClock.elapsedRealtime() } catch (_: RuntimeException) { System.currentTimeMillis() }
    }
}
