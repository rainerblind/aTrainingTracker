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
import com.atrainingtracker.banalservice.devices.DeviceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Main-thread-safe, leak-free `BANALService`-owned command and state bridge routing ANT+ and BLE
 * power-meter calibration and crank-length requests by `deviceId` (`REQ-CON-083.3`).
 *
 * Attached to [DeviceManager] in `BANALService.onCreate()` and torn down deterministically in
 * `BANALService.onDestroy()` via [clearOnServiceDestroy].
 */
class PowerMeterControlBridge @JvmOverloads constructor(
    private val mainThreadDispatcher: (Runnable) -> Unit = defaultMainThreadDispatcher()
) {
    companion object {
        private fun defaultMainThreadDispatcher(): (Runnable) -> Unit = { runnable ->
            val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
            if (mainLooper == null || runCatching { Looper.myLooper() == mainLooper }.getOrDefault(false)) {
                runnable.run()
            } else {
                Handler(mainLooper).post(runnable)
            }
        }
    }

    /** Cancellable subscription handle preventing callback retention leaks when UI leaves composition. */
    interface CommandHandle {
        fun cancel()
    }

    private val lock = Any()
    @Volatile
    private var deviceLookup: ((Long) -> PowerMeterCalibrationClient?)? = null
    private val registeredClients = ConcurrentHashMap<Long, PowerMeterCalibrationClient>()
    private val _snapshots = MutableStateFlow<Map<Long, PowerMeterControlSnapshot>>(emptyMap())

    /** Live immutable per-device power-meter control snapshots (`deviceId -> snapshot`). */
    val snapshots: StateFlow<Map<Long, PowerMeterControlSnapshot>> = _snapshots.asStateFlow()

    /** Attaches the active [DeviceManager] during `BANALService.onCreate()`. */
    fun attachDeviceManager(deviceManager: DeviceManager?) {
        attachClientLookup(
            if (deviceManager != null) {
                { id -> deviceManager.getRemoteDeviceById(id) as? PowerMeterCalibrationClient }
            } else {
                null
            }
        )
    }

    /** Test seam for attaching a custom `deviceId -> PowerMeterCalibrationClient` lookup. */
    fun attachClientLookup(lookup: ((Long) -> PowerMeterCalibrationClient?)?) {
        synchronized(lock) {
            deviceLookup = lookup
        }
    }

    /** Registers a live ANT+ or BLE power-meter driver so its snapshots stream immediately. */
    fun registerClient(deviceId: Long, client: PowerMeterCalibrationClient) {
        if (deviceId <= 0L) return
        registeredClients[deviceId] = client
        client.setSnapshotListener(object : PowerMeterSnapshotListener {
            override fun onSnapshotChanged(snapshot: PowerMeterControlSnapshot) {
                publishSnapshot(snapshot)
            }
        })
        publishSnapshot(client.getControlSnapshot())
    }

    /** Unregisters a driver during teardown if it is still the active registration for [deviceId]. */
    fun unregisterClient(deviceId: Long, client: PowerMeterCalibrationClient) {
        if (deviceId <= 0L) return
        if (registeredClients.remove(deviceId, client)) {
            client.setSnapshotListener(null)
            _snapshots.update { current ->
                val prev = current[deviceId] ?: return@update current
                current + (deviceId to prev.copy(isConnected = false, offsetCompensationSupported = false))
            }
        }
    }

    /** Returns the latest known snapshot for [deviceId] (probing live client if attached). */
    fun getSnapshot(deviceId: Long): PowerMeterControlSnapshot {
        val client = resolveClient(deviceId)
        if (client != null) {
            val snap = client.getControlSnapshot()
            publishSnapshot(snap)
            return snap
        }
        return _snapshots.value[deviceId] ?: PowerMeterControlSnapshot(deviceId = deviceId)
    }

    /**
     * Dispatches a manual zero-offset calibration command to [deviceId].
     * Callbacks are delivered on the main thread and suppressed immediately if the returned handle is cancelled.
     */
    fun requestManualZeroOffset(
        deviceId: Long,
        callback: PowerMeterCalibrationCallback?
    ): CommandHandle {
        val cancelled = AtomicBoolean(false)
        val handle = object : CommandHandle {
            override fun cancel() {
                cancelled.set(true)
            }
        }
        val client = resolveClient(deviceId)
        if (client == null) {
            deliverOnMain(cancelled) { callback?.onCalibrationFailure(PowerMeterCalibrationError.NOT_CONNECTED) }
            return handle
        }
        client.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {
                deliverOnMain(cancelled) { callback?.onCalibrationSuccess(offsetValue) }
            }

            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {
                deliverOnMain(cancelled) { callback?.onCalibrationFailure(error) }
            }
        })
        return handle
    }

    /** Dispatches a crank-length query command to [deviceId]. */
    fun requestCrankLength(
        deviceId: Long,
        callback: PowerMeterCrankLengthCallback?
    ): CommandHandle {
        val cancelled = AtomicBoolean(false)
        val handle = object : CommandHandle {
            override fun cancel() {
                cancelled.set(true)
            }
        }
        val client = resolveClient(deviceId)
        if (client == null) {
            deliverOnMain(cancelled) { callback?.onCrankLengthFailure(PowerMeterCalibrationError.NOT_CONNECTED) }
            return handle
        }
        client.requestCrankLength(object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) {
                deliverOnMain(cancelled) { callback?.onCrankLengthSuccess(crankLengthMm) }
            }

            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {
                deliverOnMain(cancelled) { callback?.onCrankLengthFailure(error) }
            }
        })
        return handle
    }

    /** Dispatches a crank-length write (`0.5 mm` resolution) to [deviceId]. */
    fun setCrankLength(
        deviceId: Long,
        crankLengthMm: Double,
        callback: PowerMeterCrankLengthCallback?
    ): CommandHandle {
        val cancelled = AtomicBoolean(false)
        val handle = object : CommandHandle {
            override fun cancel() {
                cancelled.set(true)
            }
        }
        val client = resolveClient(deviceId)
        if (client == null) {
            deliverOnMain(cancelled) { callback?.onCrankLengthFailure(PowerMeterCalibrationError.NOT_CONNECTED) }
            return handle
        }
        client.setCrankLength(crankLengthMm, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) {
                deliverOnMain(cancelled) { callback?.onCrankLengthSuccess(crankLengthMm) }
            }

            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {
                deliverOnMain(cancelled) { callback?.onCrankLengthFailure(error) }
            }
        })
        return handle
    }

    /**
     * Fails all pending commands, detaches listeners, and resets bridge state during `BANALService.onDestroy()`.
     */
    fun clearOnServiceDestroy() {
        val clientsToTearDown: List<PowerMeterCalibrationClient>
        synchronized(lock) {
            deviceLookup = null
            clientsToTearDown = registeredClients.values.toList()
            registeredClients.clear()
        }
        for (client in clientsToTearDown) {
            runCatching { client.cancelPendingRequests(PowerMeterCalibrationError.DISCONNECTED) }
            runCatching { client.setSnapshotListener(null) }
        }
        _snapshots.value = emptyMap()
    }

    private fun resolveClient(deviceId: Long): PowerMeterCalibrationClient? {
        if (deviceId <= 0L) return null
        val existing = registeredClients[deviceId]
        return if (existing != null) {
            existing
        } else {
            deviceLookup?.invoke(deviceId)?.also { registerClient(deviceId, it) }
        }
    }

    private fun publishSnapshot(snapshot: PowerMeterControlSnapshot) {
        _snapshots.update { current -> current + (snapshot.deviceId to snapshot) }
    }

    private fun deliverOnMain(cancelled: AtomicBoolean, block: () -> Unit) {
        if (cancelled.get()) return
        mainThreadDispatcher(Runnable {
            if (!cancelled.get()) {
                block()
            }
        })
    }
}
