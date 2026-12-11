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

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.util.LifecycleUtils

/**
 * Monitors platform [BluetoothAdapter.ACTION_STATE_CHANGED] broadcasts for `DeviceManager`
 * (`REQ-CON-070.3`, `ATT-10433`), unwinding BLE searches on `STATE_OFF` and triggering debounced
 * (`300 ms`) paired-search recovery on `STATE_ON` strictly outside [lock].
 */
@Suppress("TooGenericExceptionCaught")
class BluetoothAdapterStateMonitor @JvmOverloads constructor(
    private val context: Context,
    private val onBluetoothOff: Runnable,
    private val onBluetoothOn: Runnable,
    private val stateOnDebounceMs: Long = DEFAULT_STATE_ON_DEBOUNCE_MS,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    initialScheduleDelayed: ((Long, Runnable) -> Unit)? = null,
    initialCancelScheduled: ((Runnable) -> Unit)? = null
) {
    private val lock = Any()
    private var registered = false
    private var pendingStateOnRunnable: Runnable? = null

    private val mainHandler: Handler? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try { Looper.getMainLooper()?.let { Handler(it) } } catch (_: Throwable) { null }
    }

    private val scheduleDelayedFn: (Long, Runnable) -> Unit = initialScheduleDelayed ?: { delayMs, runnable ->
        val handler = mainHandler
        if (handler != null) handler.postDelayed(runnable, delayMs) else runnable.run()
    }

    private val cancelScheduledFn: (Runnable) -> Unit = initialCancelScheduled ?: { runnable ->
        mainHandler?.removeCallbacks(runnable)
    }

    @VisibleForTesting
    internal val receiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null || BluetoothAdapter.ACTION_STATE_CHANGED != intent.action) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_TURNING_OFF,
                BluetoothAdapter.STATE_OFF -> handleBluetoothOff()
                BluetoothAdapter.STATE_ON -> handleBluetoothOn()
            }
        }
    }

    /** Registers the system broadcast receiver idempotently (skipped on plain JVM `sdkInt == 0`). */
    fun register() {
        val shouldRegister = synchronized(lock) {
            if (registered || sdkIntProvider() == 0) false else { registered = true; true }
        }
        if (!shouldRegister) return
        try {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Throwable) {
            synchronized(lock) { registered = false }
        }
    }

    /** Unregisters the broadcast receiver and cancels any pending debounced `STATE_ON` callback. */
    fun unregister() {
        val (wasRegistered, toCancel) = synchronized(lock) {
            val prev = pendingStateOnRunnable.also { pendingStateOnRunnable = null }
            val wasReg = registered.also { registered = false }
            wasReg to prev
        }
        if (toCancel != null) cancelScheduledFn(toCancel)
        if (wasRegistered) LifecycleUtils.safeUnregisterReceiver(context, receiver, TAG)
    }

    private fun handleBluetoothOff() {
        val toCancel = synchronized(lock) { pendingStateOnRunnable.also { pendingStateOnRunnable = null } }
        if (toCancel != null) cancelScheduledFn(toCancel)
        onBluetoothOff.run()
    }

    private fun handleBluetoothOn() {
        lateinit var task: Runnable
        task = Runnable {
            val shouldRun = synchronized(lock) {
                if (pendingStateOnRunnable === task) { pendingStateOnRunnable = null; true } else false
            }
            if (shouldRun) onBluetoothOn.run()
        }
        val prev = synchronized(lock) { pendingStateOnRunnable.also { pendingStateOnRunnable = task } }
        if (prev != null) cancelScheduledFn(prev)
        scheduleDelayedFn(stateOnDebounceMs, task)
    }

    companion object {
        private const val TAG = "BtAdapterStateMonitor"
        const val DEFAULT_STATE_ON_DEBOUNCE_MS = 300L
    }
}
