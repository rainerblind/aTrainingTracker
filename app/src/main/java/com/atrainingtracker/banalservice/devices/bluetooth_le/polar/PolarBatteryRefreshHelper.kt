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

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.polar.androidcommunications.api.ble.BleDeviceListener
import com.polar.androidcommunications.api.ble.model.BleDeviceSession
import com.polar.androidcommunications.api.ble.model.gatt.client.BleBattClient
import com.polar.sdk.api.PolarBleApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

internal const val DEFAULT_POLAR_BATTERY_POLL_PERIOD_MS = 5L * 60L * 1000L

internal fun collectBridgeIdentifiers(vararg ids: String?): Set<String> = linkedSetOf<String>().apply {
    for (id in ids) id?.takeIf { it.isNotBlank() }?.let(::add)
}

/**
 * Coordinates battery hydration (`REQ-CON-066`) and periodic 5-minute active GATT `0x2A19` reads
 * (`ATT-10015`, `REQ-CON-067`) for [PolarOnlineStreamingBridge] using a single-flight
 * [PolarPmdStreamCoordinator.OneShotTimer] and linearizable `gattActionLock` quiescence.
 */
internal class PolarBatteryRefreshHelper(
    scope: CoroutineScope,
    private val isShutDown: () -> Boolean,
    private val isEligible: () -> Boolean,
    private val withGattActionLock: (() -> Unit) -> Unit,
    private val apiProvider: () -> PolarBleApi?,
    private val identifiersProvider: (String?) -> Set<String>,
    private val cachedBatteryProvider: (String?) -> Int?,
    private val currentBatteryProvider: () -> Int,
    private val onBatteryLevel: (Int) -> Unit
) {
    private val timer = PolarPmdStreamCoordinator.OneShotTimer(scope)

    @VisibleForTesting internal var pollPeriodMs: Long = DEFAULT_POLAR_BATTERY_POLL_PERIOD_MS
    @VisibleForTesting internal var readTrigger: (PolarBleApi, Collection<String>) -> Boolean = ::triggerGattBatteryRead
    @VisibleForTesting internal fun currentJob(): Job? = timer.currentJob()

    fun hydrate(api: PolarBleApi?, extraId: String? = null, allowApiFallback: Boolean = false) {
        if (isShutDown()) return
        val sdkApi = if (allowApiFallback) api else null
        val level = cachedBatteryProvider(extraId) ?: resolveBatteryLevelFromSdk(sdkApi, identifiersProvider(extraId))
        if (level != null && level != currentBatteryProvider()) onBatteryLevel(level)
    }

    fun ensureStarted() {
        if (!isEligible()) timer.cancel() else if (timer.currentJob()?.isActive != true) scheduleNext()
    }

    fun resetTimer() {
        if (!isEligible()) timer.cancel() else scheduleNext()
    }

    fun cancel() = timer.cancel()

    private fun scheduleNext() {
        timer.schedule(delayMs = pollPeriodMs.coerceAtLeast(1L), shouldArm = isEligible, onElapsed = ::onPollElapsed)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun onPollElapsed() {
        withGattActionLock {
            val api = if (isEligible()) apiProvider() else null
            if (api != null) {
                try {
                    readTrigger(api, identifiersProvider(null))
                } catch (t: Throwable) {
                    logDebug("Periodic Polar GATT 0x2A19 battery read failed: ${t.message}")
                }
            }
        }
        ensureStarted()
    }

    companion object {
        private const val TAG = "PolarBatteryRefresh"
        private const val LISTENER_FIELD_NAME = "listener"
        private class FieldBox(val field: Field?)
        private val listenerFieldCache = ConcurrentHashMap<Class<*>, FieldBox>()

        @Suppress("TooGenericExceptionCaught")
        private fun logDebug(msg: String) {
            try { Log.d(TAG, msg) } catch (_: Throwable) { /* Pure-JVM unit tests */ }
        }

        @Suppress("TooGenericExceptionCaught")
        internal fun resolveBleDeviceListener(api: PolarBleApi): BleDeviceListener? = try {
            val field = listenerFieldCache.computeIfAbsent(api.javaClass) { clazz ->
                FieldBox(findBleDeviceListenerField(clazz))
            }.field
            field?.get(api) as? BleDeviceListener
        } catch (t: Throwable) {
            logDebug("Unable to resolve Polar BleDeviceListener: ${t.message}")
            null
        }

        private fun findBleDeviceListenerField(startClass: Class<*>): Field? {
            var fallback: Field? = null
            var current: Class<*>? = startClass
            while (current != null && current != Any::class.java) {
                val fields = current.declaredFields
                val exact = fields.firstOrNull {
                    it.name == LISTENER_FIELD_NAME && BleDeviceListener::class.java.isAssignableFrom(it.type)
                }
                if (exact != null) return exact.apply { isAccessible = true }
                if (fallback == null) {
                    fallback = fields.firstOrNull { BleDeviceListener::class.java.isAssignableFrom(it.type) }
                }
                current = current.superclass
            }
            return fallback?.apply { isAccessible = true }
        }

        @Suppress("TooGenericExceptionCaught")
        internal fun triggerGattBatteryRead(api: PolarBleApi, candidateIds: Collection<String>): Boolean {
            val validIds = candidateIds.filter { it.isNotBlank() }
            if (validIds.isEmpty()) return false
            return try {
                val session = resolveBleDeviceListener(api)?.let { findOpenMatchingSession(it, validIds) }
                val tx = session?.fetchClient(BleBattClient.BATTERY_SERVICE)
                    ?.takeIf { it.isServiceDiscovered }?.txInterface?.takeIf { it.isConnected() }
                if (tx != null) {
                    tx.readValue(BleBattClient.BATTERY_SERVICE, BleBattClient.BATTERY_LEVEL_CHARACTERISTIC)
                    true
                } else false
            } catch (t: Throwable) {
                logDebug("Active Polar GATT 0x2A19 read failed: ${t.message}")
                false
            }
        }

        private fun findOpenMatchingSession(listener: BleDeviceListener, ids: List<String>): BleDeviceSession? =
            listener.deviceSessions()?.asSequence()?.filterNotNull()?.firstOrNull { session ->
                session.sessionState == BleDeviceSession.DeviceSessionState.SESSION_OPEN &&
                    ids.any { id ->
                        PolarOfflineGattCoordinator.matchesDeviceIdentifier(id, session.polarDeviceId) ||
                            PolarOfflineGattCoordinator.matchesDeviceIdentifier(id, session.address)
                    }
            }
    }
}
