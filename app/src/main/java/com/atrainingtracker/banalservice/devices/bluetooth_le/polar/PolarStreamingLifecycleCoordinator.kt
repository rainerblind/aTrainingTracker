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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.SensorReconnectBackoffPolicy
import com.atrainingtracker.trainingtracker.TrackingMode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lock-free reconnect backoff ceiling, live-consumer demand registry, and Main-Looper-coalesced
 * wake-up coordinator for [PolarOnlineStreamingBridge] (`ATT-10006`, `REQ-CON-052`, `TST-CON-070`).
 */
@Suppress("TooGenericExceptionCaught")
object PolarStreamingLifecycleCoordinator {

    private const val TAG = "PolarStreamLifecycle"

    /** Maximum reconnect backoff during active workouts (`TRACKING` / `PAUSED`, `ATT-10006`). */
    const val ACTIVE_WORKOUT_MAX_RECONNECT_DELAY_MS = 10_000L

    private const val ROUTE_START_TRACKING = "start_tracking"
    private const val ROUTE_SENSORS = "sensors"
    private const val ROUTE_MORNING_HRV = "morning_hrv"
    private const val ROUTE_HRV_TEST = "hrv_test"

    private val liveSensorUiActive = AtomicBoolean(false)
    private val consumerLeases = ConcurrentHashMap.newKeySet<Any>()
    private val lastNotifiedDemand = AtomicBoolean(false)
    private val demandListeners = CopyOnWriteArrayList<(Boolean) -> Unit>()
    private val pairedSearchWakeUpPending = AtomicBoolean(false)

    @VisibleForTesting
    @Volatile
    internal var mainThreadWakeUpPoster: (Runnable) -> Unit = ::postToMainLooper

    /** Effective backoff delay, capped at `10_000 ms` during active workouts (`TST-CON-070.1`). */
    @JvmStatic
    fun computeEffectiveReconnectDelayMs(currentDelayMs: Long, trackingMode: TrackingMode, context: Context?): Long {
        val raw = SensorReconnectBackoffPolicy.effectiveDelayMs(currentDelayMs, context)
        val cap = ACTIVE_WORKOUT_MAX_RECONNECT_DELAY_MS
        return if (PolarHrStreamHealthMonitor.isWorkoutActive(trackingMode)) raw.coerceAtMost(cap) else raw
    }

    /** Next backoff delay after [effectiveDelayMs], capped at `10_000 ms` in workouts (`TST-CON-070.1`). */
    @JvmStatic
    fun computeNextReconnectDelayMs(effectiveDelayMs: Long, trackingMode: TrackingMode, context: Context?): Long {
        val raw = SensorReconnectBackoffPolicy.nextDelayMs(effectiveDelayMs, context)
        val cap = ACTIVE_WORKOUT_MAX_RECONNECT_DELAY_MS
        return if (PolarHrStreamHealthMonitor.isWorkoutActive(trackingMode)) raw.coerceAtMost(cap) else raw
    }

    /** Returns `true` if [route] is a foreground live-sensor UI surface (`TST-CON-070.2`). */
    @JvmStatic
    fun isLiveSensorRoute(route: String?): Boolean {
        val trimmed = route?.trim() ?: return false
        return trimmed == ROUTE_START_TRACKING || trimmed == ROUTE_SENSORS ||
            trimmed == ROUTE_HRV_TEST || trimmed == ROUTE_MORNING_HRV ||
            trimmed.startsWith("$ROUTE_MORNING_HRV?")
    }

    /** Updates foreground live-sensor UI demand and dispatches rising/falling edge callbacks. */
    @JvmStatic
    fun setLiveSensorUiActive(active: Boolean) { liveSensorUiActive.set(active); reconcileDemandEdge() }

    /** Acquires an active-measurement consumer lease keyed by [token]. */
    @JvmStatic
    fun acquireConsumerLease(token: Any) { consumerLeases.add(token); reconcileDemandEdge() }

    /** Releases a previously acquired consumer lease keyed by [token]. */
    @JvmStatic
    fun releaseConsumerLease(token: Any) { consumerLeases.remove(token); reconcileDemandEdge() }

    /** Acquires or releases [token] based on [active]. */
    @JvmStatic
    fun setConsumerLeaseActive(token: Any, active: Boolean) =
        if (active) acquireConsumerLease(token) else releaseConsumerLease(token)

    /** Returns `true` when foreground live-sensor UI or an active measurement lease is held. */
    @JvmStatic
    fun hasActiveLiveConsumer(): Boolean = liveSensorUiActive.get() || consumerLeases.isNotEmpty()

    /** Authoritative streaming demand predicate for [PolarOnlineStreamingBridge] (`TST-CON-070.2`). */
    @JvmStatic
    fun isStreamingDemanded(trackingMode: TrackingMode, isSearchingForNewDevices: Boolean): Boolean =
        PolarHrStreamHealthMonitor.isWorkoutActive(trackingMode) ||
            hasActiveLiveConsumer() || isSearchingForNewDevices

    /** Coalesces post-idle wake-up requests across Polar bridges onto the Android Main Looper. */
    @JvmStatic
    fun requestPairedDeviceSearchWakeUp() {
        if (!pairedSearchWakeUpPending.compareAndSet(false, true)) return
        val wakeTask = Runnable {
            try {
                val dm = BANALService.getDeviceManager()
                if (dm != null && !dm.isSearchingForNewRemoteDevices()) dm.startSearchForPairedDevices()
            } finally {
                pairedSearchWakeUpPending.set(false)
            }
        }
        try {
            mainThreadWakeUpPoster(wakeTask)
        } catch (t: Throwable) {
            pairedSearchWakeUpPending.set(false)
            Log.w(TAG, "Failed to post Polar paired-device wake-up: ${t.message}")
        }
    }

    private fun postToMainLooper(task: Runnable) {
        val mainLooper = Looper.getMainLooper()
        if (mainLooper != null) Handler(mainLooper).post(task) else task.run()
    }

    /** Registers a lock-free edge listener invoked on `true -> false` / `false -> true` transitions. */
    fun registerDemandListener(listener: (Boolean) -> Unit) { demandListeners.addIfAbsent(listener) }

    /** Unregisters a previously registered demand edge listener. */
    fun unregisterDemandListener(listener: (Boolean) -> Unit) { demandListeners.remove(listener) }

    private fun reconcileDemandEdge() {
        while (true) {
            val current = hasActiveLiveConsumer()
            val previous = lastNotifiedDemand.get()
            if (current == previous) return
            if (lastNotifiedDemand.compareAndSet(previous, current)) notifyDemandListeners(current)
        }
    }

    private fun notifyDemandListeners(demanded: Boolean) {
        for (listener in demandListeners) {
            try {
                listener.invoke(demanded)
            } catch (t: Throwable) {
                Log.w(TAG, "Error dispatching Polar demand transition ($demanded): ${t.message}")
            }
        }
    }

    /** Resets process-wide demand state and listeners strictly for isolated unit tests. */
    @VisibleForTesting
    @JvmStatic
    fun resetForTesting() {
        liveSensorUiActive.set(false)
        consumerLeases.clear()
        lastNotifiedDemand.set(false)
        demandListeners.clear()
        pairedSearchWakeUpPending.set(false)
        mainThreadWakeUpPoster = ::postToMainLooper
    }
}
