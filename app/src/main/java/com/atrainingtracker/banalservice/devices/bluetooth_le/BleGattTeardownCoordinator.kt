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

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.util.Log
import java.util.IdentityHashMap

/**
 * Leaf-locked coordinator for [MyBTLEDevice] deferred `BluetoothGatt` close tracking,
 * idempotent multi-caller `shutDown(Runnable)` queueing, and `try/finally` GATT close
 * (`REQ-CON-072.1`, `REQ-CON-050.1`, `REQ-STB-051.3`). Lock order: `mGattLock` (L1) -> [lock] (L2).
 */
internal class BleGattTeardownCoordinator {

    private val lock = Any()
    private val pendingCloseGatts = IdentityHashMap<BluetoothGatt, Boolean>()
    private val supersededGatts = IdentityHashMap<BluetoothGatt, Boolean>()
    private val pendingShutdownCallbacks = ArrayList<Runnable>()
    private var shutdownStarted = false
    private var teardownCompleted = false

    /** Registers [gatt] as awaiting deferred close so `shutDown()` drains it if handler tasks are wiped. */
    fun trackPendingClose(gatt: BluetoothGatt?) {
        if (gatt == null) return
        synchronized(lock) { pendingCloseGatts[gatt] = java.lang.Boolean.TRUE }
    }

    /** Atomically claims ownership of closing [gatt] (at-most-once across handler close and `shutDown()`). */
    fun claimPendingClose(gatt: BluetoothGatt?): Boolean {
        if (gatt == null) return false
        synchronized(lock) { return pendingCloseGatts.remove(gatt) != null }
    }

    /** Records [gatt] as superseded so late callbacks while `mBluetoothGatt == null` cannot abort an active search. */
    fun markSupersededGatt(gatt: BluetoothGatt?) {
        if (gatt == null) return
        synchronized(lock) {
            if (supersededGatts.size >= MAX_SUPERSEDED_GATTS) supersededGatts.clear()
            supersededGatts[gatt] = java.lang.Boolean.TRUE
        }
    }

    /** Returns `true` if [gatt] was superseded; removes it when [removeOnMatch] is `true` (terminal disconnect). */
    fun consumeSupersededGatt(gatt: BluetoothGatt?, removeOnMatch: Boolean): Boolean {
        if (gatt == null) return false
        synchronized(lock) {
            return if (removeOnMatch) {
                supersededGatts.remove(gatt) != null
            } else {
                supersededGatts.containsKey(gatt)
            }
        }
    }

    /** Removes [gatt] from the superseded set when a fresh handle (or reused test mock) is attached. */
    fun clearSupersededGatt(gatt: BluetoothGatt?) {
        if (gatt == null) return
        synchronized(lock) { supersededGatts.remove(gatt) }
    }

    /** Drains all tracked pending-close GATT handles plus optional [extraGatt], deduplicated by identity. */
    fun drainPendingCloses(extraGatt: BluetoothGatt? = null): List<BluetoothGatt> {
        synchronized(lock) {
            supersededGatts.clear()
            if (extraGatt != null) pendingCloseGatts[extraGatt] = java.lang.Boolean.TRUE
            if (pendingCloseGatts.isEmpty()) return emptyList()
            val drained = ArrayList<BluetoothGatt>(pendingCloseGatts.size)
            drained.addAll(pendingCloseGatts.keys)
            pendingCloseGatts.clear()
            return drained
        }
    }

    /** Enqueues [callback] FIFO; returns `true` if teardown already completed (dispatch immediately). */
    fun enqueueShutdownCallback(callback: Runnable?): Boolean {
        synchronized(lock) {
            if (teardownCompleted) return true
            if (callback != null) pendingShutdownCallbacks.add(callback)
            return false
        }
    }

    /** Transitions idempotent shutdown state machine to started; returns `true` strictly once. */
    fun tryStartShutdown(): Boolean {
        synchronized(lock) {
            if (shutdownStarted) return false
            shutdownStarted = true
            return true
        }
    }

    /** Marks teardown complete and dispatches all queued shutdown callbacks FIFO outside [lock]. */
    fun completeShutdownAndDispatchCallbacks() {
        val callbacks: List<Runnable>
        synchronized(lock) {
            teardownCompleted = true
            if (pendingShutdownCallbacks.isEmpty()) return
            callbacks = ArrayList(pendingShutdownCallbacks)
            pendingShutdownCallbacks.clear()
        }
        for (callback in callbacks) runCallbackSafely(callback)
    }

    companion object {
        private const val TAG = "BleGattTeardown"
        private const val MAX_SUPERSEDED_GATTS = 16

        /**
         * Disconnects (when [hasConnectPermission]) and unconditionally closes [gatt] in `finally`
         * with `SecurityException`/`RuntimeException` containment to prevent native `client_if` leaks.
         */
        @JvmStatic
        @SuppressLint("MissingPermission")
        @Suppress("TooGenericExceptionCaught")
        fun closeGattSafely(gatt: BluetoothGatt?, hasConnectPermission: Boolean, reason: String) {
            if (gatt == null) return
            try {
                if (hasConnectPermission) gatt.disconnect()
            } catch (e: SecurityException) {
                Log.w(TAG, "Permission error disconnecting GATT ($reason)", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Error disconnecting GATT ($reason)", e)
            } finally {
                try {
                    gatt.close()
                } catch (e: SecurityException) {
                    Log.w(TAG, "Permission error closing GATT ($reason)", e)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Error closing GATT ($reason)", e)
                }
            }
        }

        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun runCallbackSafely(callback: Runnable?) {
            if (callback == null) return
            try {
                callback.run()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Error invoking BLE teardown callback", e)
            }
        }
    }
}
