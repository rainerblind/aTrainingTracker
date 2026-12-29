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

package com.atrainingtracker.banalservice.devices.power

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Tri-state capability model for power-meter crank-length configuration (`REQ-CON-083.1`, `.2`, `REQ-UI-2813.1`).
 * UI controls are rendered strictly when [SUPPORTED] so spider power meters (e.g. Team Zwatt Zpider)
 * gracefully hide crank-length controls while keeping zero-offset calibration accessible.
 */
enum class CrankLengthSupport {
    UNKNOWN,
    SUPPORTED,
    UNSUPPORTED
}

/**
 * Observed ANT+ Auto-Zero status reported by a connected bike power meter (`REQ-CON-083.1`).
 */
enum class AutoZeroState {
    UNKNOWN,
    ON,
    OFF,
    NOT_SUPPORTED
}

/**
 * Semantic failure categories for ANT+ and BLE `0x2A66` power-meter calibration and crank-length commands.
 */
enum class PowerMeterCalibrationError {
    NOT_CONNECTED,
    BUSY,
    TIMEOUT,
    DISCONNECTED,
    UNSUPPORTED,
    INVALID_OPERAND,
    INCORRECT_CALIBRATION_POSITION,
    OPERATION_FAILED
}

/**
 * Lifecycle state of the most recent user-visible calibration or crank-length operation.
 */
sealed interface PowerMeterOperationState {
    data object Idle : PowerMeterOperationState
    data object Calibrating : PowerMeterOperationState
    data class CalibrationSuccess(val offsetValue: Int?, val timestampMs: Long) : PowerMeterOperationState
    data class CalibrationFailure(
        val error: PowerMeterCalibrationError,
        val timestampMs: Long
    ) : PowerMeterOperationState
    data object ReadingCrankLength : PowerMeterOperationState
    data class ApplyingCrankLength(val targetCrankLengthMm: Double) : PowerMeterOperationState
    data class CrankLengthSuccess(val crankLengthMm: Double, val timestampMs: Long) : PowerMeterOperationState
    data class CrankLengthFailure(
        val error: PowerMeterCalibrationError,
        val timestampMs: Long
    ) : PowerMeterOperationState
}

/**
 * Immutable snapshot of a power meter's connection, calibration, auto-zero, and crank-length state.
 */
data class PowerMeterControlSnapshot(
    val deviceId: Long,
    val isConnected: Boolean = false,
    val offsetCompensationSupported: Boolean = false,
    val crankLengthSupport: CrankLengthSupport = CrankLengthSupport.UNKNOWN,
    val hardwareCrankLengthMm: Double? = null,
    val autoZeroState: AutoZeroState = AutoZeroState.UNKNOWN,
    val lastCalibrationOffset: Int? = null,
    val lastCalibrationTimestampMs: Long? = null,
    val operationState: PowerMeterOperationState = PowerMeterOperationState.Idle
)

/**
 * One-shot completion callback for manual zero-offset calibration commands.
 */
interface PowerMeterCalibrationCallback {
    fun onCalibrationSuccess(offsetValue: Int?)
    fun onCalibrationFailure(error: PowerMeterCalibrationError)
}

/**
 * One-shot completion callback for crank-length query and update commands.
 */
interface PowerMeterCrankLengthCallback {
    fun onCrankLengthSuccess(crankLengthMm: Double)
    fun onCrankLengthFailure(error: PowerMeterCalibrationError)
}

/**
 * Listener notified whenever a [PowerMeterCalibrationClient]'s [PowerMeterControlSnapshot] changes.
 */
interface PowerMeterSnapshotListener {
    fun onSnapshotChanged(snapshot: PowerMeterControlSnapshot)
}

/**
 * Cancellable one-shot timeout handle returned by [PowerMeterTimeoutScheduler].
 */
interface PowerMeterCancellable {
    fun cancel()
}

/**
 * Injectable timeout scheduler enabling deterministic pure-JVM unit tests for the `15 s` command timeout.
 */
interface PowerMeterTimeoutScheduler {
    fun schedule(delayMs: Long, action: Runnable): PowerMeterCancellable
}

/**
 * Default [PowerMeterTimeoutScheduler] using Android's Main Looper [Handler] when available,
 * falling back to a daemon single-threaded executor on pure-JVM runtimes.
 */
object DefaultPowerMeterTimeoutScheduler : PowerMeterTimeoutScheduler {
    private val jvmExecutor by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "PowerMeterTimeout").apply { isDaemon = true }
        }
    }

    override fun schedule(delayMs: Long, action: Runnable): PowerMeterCancellable {
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper != null) {
            val handler = Handler(mainLooper)
            handler.postDelayed(action, delayMs)
            return object : PowerMeterCancellable {
                override fun cancel() {
                    handler.removeCallbacks(action)
                }
            }
        }
        val future: ScheduledFuture<*> = jvmExecutor.schedule(action, delayMs, TimeUnit.MILLISECONDS)
        return object : PowerMeterCancellable {
            override fun cancel() {
                future.cancel(false)
            }
        }
    }
}

/**
 * Protocol-agnostic outbound control contract implemented by ANT+ and BLE Cycling Power drivers
 * (`REQ-CON-083.1`, `.2`, `.3`).
 */
interface PowerMeterCalibrationClient {
    companion object {
        /** Mandatory command timeout ceiling (`15 s`) for ANT+ and BLE `0x2A66` requests. */
        const val COMMAND_TIMEOUT_MS: Long = 15_000L
    }

    fun getControlSnapshot(): PowerMeterControlSnapshot
    fun setSnapshotListener(listener: PowerMeterSnapshotListener?)
    fun requestManualZeroOffset(callback: PowerMeterCalibrationCallback?)
    fun requestCrankLength(callback: PowerMeterCrankLengthCallback?)
    fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?)
    fun cancelPendingRequests(reason: PowerMeterCalibrationError)
}
