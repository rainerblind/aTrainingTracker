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

package com.atrainingtracker.banalservice.devices.ant_plus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.util.LifecycleUtils
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tracks session-scoped ANT+ adapter availability and deduplicates
 * `com.atrainingtracker.ADAPTER_NOT_DETECTED` broadcasts across paired ANT+ devices and automatic
 * search retries (`REQ-CON-079`, `ATT-10706`).
 *
 * Once `RequestAccessResult.ADAPTER_NOT_DETECTED` is observed, further periodic `requestAccess()`
 * bursts are suppressed until one of the following clears the latch:
 * - A USB OTG peripheral is attached (`UsbManager.ACTION_USB_DEVICE_ATTACHED`),
 * - The user explicitly initiates an ANT+ / manual sensor search or pairs an ANT+ sensor,
 * - An ANT+ plugin `RequestAccessResult.SUCCESS` callback arrives, or
 * - `DeviceManager` starts a new session or shuts down (`BANALService.onDestroy()`).
 */
object AntAdapterAvailabilityTracker {

    private const val TAG = "AntAdapterTracker"

    private val adapterAbsent = AtomicBoolean(false)
    private val adapterNotDetectedBroadcastEmitted = AtomicBoolean(false)

    /** Returns `true` when ANT+ hardware has been detected absent in the current session. */
    @JvmStatic
    fun isAdapterAbsent(): Boolean = adapterAbsent.get()

    /**
     * Latches ANT+ adapter absence for the current session and returns `true` strictly once per
     * session so `com.atrainingtracker.ADAPTER_NOT_DETECTED` is never broadcast repeatedly.
     */
    @JvmStatic
    fun onAdapterNotDetected(): Boolean {
        adapterAbsent.set(true)
        return adapterNotDetectedBroadcastEmitted.compareAndSet(false, true)
    }

    /** Clears both absence latch and broadcast dedup flag after a successful ANT+ connection. */
    @JvmStatic
    fun onAdapterAvailable() {
        adapterAbsent.set(false)
        adapterNotDetectedBroadcastEmitted.set(false)
    }

    /**
     * Clears the adapter-absent latch on USB OTG device attachment so a newly plugged-in ANT+
     * dongle can probe immediately while preserving the session broadcast-dedup flag so non-ANT+
     * USB peripherals do not re-spam `ADAPTER_NOT_DETECTED`.
     *
     * @return `true` if the adapter-absent latch was active prior to this attachment event.
     */
    @JvmStatic
    fun onUsbDeviceAttached(): Boolean = adapterAbsent.getAndSet(false)

    /** Resets both absence latch and broadcast dedup state for manual search or session bounds. */
    @JvmStatic
    fun reset() {
        adapterAbsent.set(false)
        adapterNotDetectedBroadcastEmitted.set(false)
    }

    /**
     * Resets session state and registers a [UsbAttachMonitor] listening for USB OTG attachments.
     */
    @JvmStatic
    fun startSessionMonitor(context: Context, onUsbAdapterAttached: Runnable): UsbAttachMonitor {
        reset()
        return UsbAttachMonitor(context, onUsbAdapterAttached).also { it.register() }
    }

    /**
     * Monitors platform [UsbManager.ACTION_USB_DEVICE_ATTACHED] broadcasts for `DeviceManager`
     * (`REQ-CON-079.3`), clearing the ANT+ adapter-absent latch and invoking [onUsbAdapterAttached]
     * strictly outside [lock] when a previously latched session becomes eligible for ANT+ probing.
     */
    @Suppress("TooGenericExceptionCaught")
    class UsbAttachMonitor @JvmOverloads constructor(
        private val context: Context,
        private val onUsbAdapterAttached: Runnable,
        private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
    ) {
        private val lock = Any()
        private var registered = false

        @VisibleForTesting
        internal val receiver: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null || UsbManager.ACTION_USB_DEVICE_ATTACHED != intent.action) return
                if (onUsbDeviceAttached()) {
                    onUsbAdapterAttached.run()
                }
            }
        }

        /** Registers the USB attach broadcast receiver idempotently (skipped on plain JVM `sdkInt == 0`). */
        fun register() {
            val shouldRegister = synchronized(lock) {
                if (registered || sdkIntProvider() == 0) false else { registered = true; true }
            }
            if (!shouldRegister) return
            try {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED),
                    ContextCompat.RECEIVER_EXPORTED
                )
            } catch (_: Throwable) {
                synchronized(lock) { registered = false }
            }
        }

        /** Unregisters the USB attach receiver if registered. */
        fun unregister() {
            val wasRegistered = synchronized(lock) { registered.also { registered = false } }
            if (wasRegistered) LifecycleUtils.safeUnregisterReceiver(context, receiver, TAG)
        }

        /** Unregisters the monitor and resets session-scoped ANT+ adapter-absent state. */
        fun shutDown() {
            unregister()
            reset()
        }
    }
}
