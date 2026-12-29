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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.polar.androidcommunications.api.ble.model.gatt.client.psftp.BlePsFtpUtils
import kotlinx.coroutines.TimeoutCancellationException
import java.util.concurrent.TimeoutException

/**
 * Typed failure classification for Polar H10 and Polar Verity Sense offline backfill and
 * Aftermath retry sync operations (`ATT-10382`, `REQ-SET-119.4`).
 */
enum class PolarSyncFailureReason {
    /** Sensor was confirmed disconnected, asleep, or failed to establish a BLE GATT connection. */
    SENSOR_UNREACHABLE,

    /** Sensor connected, but PFTP feature readiness or offline exercise data transfer timed out. */
    TRANSFER_TIMEOUT,

    /** Sensor connected, but PFTP transfer failed with a protocol/air-packet error (e.g. Error 303). */
    PROTOCOL_ERROR,

    /** Sensor connected and listed flash cleanly, but no matching offline recording was present. */
    NO_RECORDING_FOUND,

    /** Precondition or unclassified failure where the root cause could not be determined. */
    UNKNOWN
}

/**
 * Structured outcome returned by Polar offline stop-backfill and deferred retry sync operations
 * (`ATT-10382`, `REQ-SET-119.4`).
 */
data class PolarSyncResult(
    val success: Boolean,
    val failureReason: PolarSyncFailureReason? = null,
    val detailMessage: String? = null
) {
    companion object {
        val SUCCESS: PolarSyncResult = PolarSyncResult(success = true)

        fun failure(
            reason: PolarSyncFailureReason,
            detailMessage: String? = null
        ): PolarSyncResult = PolarSyncResult(
            success = false,
            failureReason = reason,
            detailMessage = detailMessage
        )
    }
}

/**
 * Maps Polar SDK / BLE / coroutine throwables into structured [PolarSyncResult] failures based on
 * exception type, cause chain, and whether the BLE connection was already established (`ATT-10382`).
 */
object PolarSyncFailureClassifier {

    internal const val MAX_CAUSE_DEPTH = 16
    const val PFTP_ERROR_AIR_PACKET_LOST = 303

    /**
     * Returns `true` when [throwable] (or its cause chain) represents a recoverable Polar PFTP
     * RFC76 sequence-mismatch error (`BlePsFtpUtils.PftpResponseError` `Error: 303` /
     * `"Air packet lost"`) that can be healed by a clean disconnect-reconnect cycle (`REQ-SET-148.3`).
     */
    fun isRecoverablePftpSequenceError(throwable: Throwable): Boolean {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            val message = current.message.orEmpty()
            val is303Error = current is BlePsFtpUtils.PftpResponseError &&
                (current.error == PFTP_ERROR_AIR_PACKET_LOST ||
                    message.contains("303") ||
                    message.contains("air packet", ignoreCase = true))
            val has303Message = message.contains("air packet lost", ignoreCase = true) ||
                message.contains("error: 303", ignoreCase = true)
            if (is303Error || has303Message) return true
            val next = current.cause
            if (next === current) break
            current = next
            depth++
        }
        return false
    }

    fun timeoutFailure(connected: Boolean, detailMessage: String? = null): PolarSyncResult =
        PolarSyncResult.failure(
            if (connected) PolarSyncFailureReason.TRANSFER_TIMEOUT else PolarSyncFailureReason.SENSOR_UNREACHABLE,
            detailMessage
        )

    fun protocolOrSuccess(ok: Boolean): PolarSyncResult =
        if (ok) PolarSyncResult.SUCCESS else PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR)

    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    fun classifyThrowable(
        throwable: Throwable,
        connected: Boolean
    ): PolarSyncResult {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            val simpleName = current.javaClass.simpleName
            val message = current.message.orEmpty()
            val detail = current.message ?: simpleName
            if (isTimeoutThrowable(current, simpleName, message)) {
                val reason = if (connected) {
                    PolarSyncFailureReason.TRANSFER_TIMEOUT
                } else {
                    PolarSyncFailureReason.SENSOR_UNREACHABLE
                }
                return PolarSyncResult.failure(reason, detail)
            }
            if (isProtocolThrowable(current, simpleName, message)) {
                return PolarSyncResult.failure(PolarSyncFailureReason.PROTOCOL_ERROR, detail)
            }
            if (PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(current) ||
                (!connected && isUnreachableThrowable(simpleName, message))
            ) {
                return PolarSyncResult.failure(PolarSyncFailureReason.SENSOR_UNREACHABLE, detail)
            }
            val next = current.cause
            if (next === current) break
            current = next
            depth++
        }
        val fallbackReason = if (connected) {
            PolarSyncFailureReason.PROTOCOL_ERROR
        } else {
            PolarSyncFailureReason.UNKNOWN
        }
        return PolarSyncResult.failure(
            reason = fallbackReason,
            detailMessage = throwable.message ?: throwable.javaClass.simpleName
        )
    }

    private fun isTimeoutThrowable(current: Throwable, simpleName: String, message: String): Boolean =
        current is TimeoutCancellationException ||
            current is TimeoutException ||
            simpleName.contains("Timeout", ignoreCase = true) ||
            message.contains("timed out", ignoreCase = true) ||
            message.contains("timeout", ignoreCase = true)

    private fun isProtocolThrowable(current: Throwable, simpleName: String, message: String): Boolean =
        current is BlePsFtpUtils.PftpResponseError ||
            simpleName.contains("Pftp", ignoreCase = true) ||
            message.contains("pftp", ignoreCase = true) ||
            message.contains("air packet", ignoreCase = true)

    private fun isUnreachableThrowable(simpleName: String, message: String): Boolean =
        simpleName.contains("Disconnected", ignoreCase = true) ||
            simpleName.contains("NotConnected", ignoreCase = true) ||
            simpleName.contains("NotFound", ignoreCase = true) ||
            message.contains("not connected", ignoreCase = true) ||
            message.contains("disconnected", ignoreCase = true)
}
