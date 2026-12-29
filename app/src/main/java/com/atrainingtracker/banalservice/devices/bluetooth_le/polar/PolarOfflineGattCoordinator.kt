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
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.banalservice.sensor.SensorType
import com.polar.androidcommunications.api.ble.BleLogger
import com.polar.androidcommunications.api.ble.model.DisInfo
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApiCallback
import com.polar.sdk.api.PolarBleApiCallbackProvider
import com.polar.sdk.api.PolarBleApiDefaultImpl
import com.polar.sdk.api.model.PolarDeviceInfo
import com.polar.sdk.api.model.PolarHealthThermometerData
import com.polar.sdk.api.model.PolarHrData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shared GATT arbitration, Polar ID resolution, device discovery helpers, and SDK feature
 * synchronization reused across [PolarH10OfflineController], [PolarVeritySenseOfflineController],
 * and [PolarOnlineStreamingBridge] (`ATT-7923`, `ATT-8016`).
 */
@Suppress("TooGenericExceptionCaught")
object PolarOfflineGattCoordinator {

    private const val TAG = "PolarOfflineGattCoord"
    private const val MIN_QUOTA_DEFER_WAIT_MS = 100L
    const val FEATURE_READY_TIMEOUT_MS = 20_000L
    const val STOP_CONNECTION_TIMEOUT_MS = 5_000L
    internal const val DEFAULT_CONNECT_RETRY_BACKOFF_MS = 250L
    const val ACC_OWNER_ONLINE = "ONLINE"
    const val ACC_OWNER_OFFLINE = "OFFLINE"
    private val POLAR_ID_REGEX = Regex("""\b([0-9A-Fa-f]{8})\b""")
    private val VERITY_MODEL_TOKENS = listOf("polar sense", "verity sense", "polar verity", "polar oh1")

    /**
     * Superset of all Polar BLE SDK features required across live streaming, H10 offline exercise
     * recording, Verity Sense offline recording, and training session sync (`REQ-SET-118.1`).
     */
    val ALL_POLAR_FEATURES: Set<PolarBleApi.PolarBleSdkFeature> = setOf(
        PolarBleApi.PolarBleSdkFeature.FEATURE_HR,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_BATTERY_INFO,
        PolarBleApi.PolarBleSdkFeature.FEATURE_DEVICE_INFO,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_DEVICE_TIME_SETUP,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING,
        PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_TRAINING_DATA
    )

    private enum class ConnectionEvent {
        CONNECTED,
        DISCONNECTED
    }

    private data class CallbackRegistration(
        val targetIdentifiers: Set<String>,
        val callback: PolarBleApiCallbackProvider
    )

    internal interface OfflineYieldListener {
        fun matchesDevice(polarId: String?, macAddress: String?): Boolean
        fun onOfflineYieldStarted()
        fun onOfflineYieldFinished()
    }

    private class OfflineYieldLease(
        val polarId: String,
        val macAddress: String?
    )

    private val apiLock = Any()
    private val aliasLock = Any()
    private val accLock = Any()
    private val offlineYieldLock = Any()

    @Volatile
    private var sharedApi: PolarBleApi? = null
    private var activeLeaseCount: Int = 0

    @VisibleForTesting
    internal var apiFactoryForTesting: ((Context, Set<PolarBleApi.PolarBleSdkFeature>) -> PolarBleApi)? = null

    @VisibleForTesting
    internal var bleLoggerDisabler: () -> Unit = { BleLogger.setLoggerInterface(null) }

    @VisibleForTesting
    internal var deviceManagerProvider: () -> DeviceManager? = { BANALService.getDeviceManager() }

    @VisibleForTesting
    internal var connectRetryBackoffMs: Long = DEFAULT_CONNECT_RETRY_BACKOFF_MS

    private val activeSessions = ConcurrentHashMap<String, PolarBleApi>()
    private val activeSessionCallbacks = ConcurrentHashMap<String, PolarBleApiCallbackProvider>()
    private val callbackListeners = CopyOnWriteArraySet<CallbackRegistration>()
    private val deviceAliases = ConcurrentHashMap<String, Set<String>>()
    private val connectedDeviceIds = ConcurrentHashMap.newKeySet<String>()
    private val connectingDeviceIds = ConcurrentHashMap.newKeySet<String>()
    private val batteryCache = PolarSessionBatteryCache()
    private val activeAccOwners = ConcurrentHashMap<String, String>()
    private val activeOfflineYieldLeases = mutableListOf<OfflineYieldLease>()
    private val offlineYieldListeners = mutableListOf<OfflineYieldListener>()
    private val pausedOfflineYieldListeners = mutableSetOf<OfflineYieldListener>()

    private fun normalizeId(polarId: String): String = BleDisStringSanitizer.sanitize(polarId)?.uppercase(Locale.ROOT).orEmpty()

    /**
     * Registers bidirectional aliases (e.g., MAC address <-> 8-hex Polar device ID) so SDK
     * callbacks and session lookups resolve identically regardless of identifier format (`REQ-SET-118.2`).
     */
    @JvmStatic
    fun registerDeviceAliases(vararg identifiers: String?) {
        val normalized = identifiers.mapNotNull { id ->
            id?.let(::normalizeId)?.takeIf { it.isNotEmpty() }
        }.toSet()
        if (normalized.size < 2) return

        synchronized(aliasLock) {
            val combined = LinkedHashSet<String>(normalized.size * 2)
            combined.addAll(normalized)
            for (id in normalized) {
                deviceAliases[id]?.let { combined.addAll(it) }
            }
            val merged: Set<String> = java.util.Collections.unmodifiableSet(combined)
            for (id in merged) {
                deviceAliases[id] = merged
            }
        }
    }

    /**
     * Returns true if [targetId] and [incomingId] match directly (case-insensitive) or via
     * registered bidirectional `MAC` <-> `8-hex Polar ID` aliases (`REQ-SET-118.2`, `REQ-SET-144.2`).
     */
    @JvmStatic
    fun matchesDeviceIdentifier(targetId: String?, incomingId: String?): Boolean {
        val normTarget = targetId?.let(::normalizeId)?.takeIf { it.isNotEmpty() } ?: return false
        val normIncoming = incomingId?.let(::normalizeId)?.takeIf { it.isNotEmpty() } ?: return false
        if (normTarget == normIncoming) return true
        return synchronized(aliasLock) {
            deviceAliases[normTarget]?.contains(normIncoming) == true
        }
    }

    /**
     * Returns true if [polarDeviceInfo] matches either [polarId] or [macAddress] (including aliases)
     * and records the observed `deviceId` <-> `address` alias pair (`REQ-SET-118.2`).
     */
    @JvmStatic
    fun matchesDeviceInfo(
        polarId: String?,
        macAddress: String?,
        polarDeviceInfo: PolarDeviceInfo
    ): Boolean {
        registerDeviceAliases(polarDeviceInfo.deviceId, polarDeviceInfo.address)
        return matchesDeviceIdentifier(polarId, polarDeviceInfo.deviceId) ||
            matchesDeviceIdentifier(polarId, polarDeviceInfo.address) ||
            matchesDeviceIdentifier(macAddress, polarDeviceInfo.deviceId) ||
            matchesDeviceIdentifier(macAddress, polarDeviceInfo.address)
    }

    private fun CallbackRegistration.matchesIdentifier(incomingId: String?): Boolean {
        if (targetIdentifiers.isEmpty()) return true
        return targetIdentifiers.any { matchesDeviceIdentifier(it, incomingId) }
    }

    private fun CallbackRegistration.matchesInfo(polarDeviceInfo: PolarDeviceInfo): Boolean {
        if (targetIdentifiers.isEmpty()) return true
        return targetIdentifiers.any { target ->
            matchesDeviceIdentifier(target, polarDeviceInfo.deviceId) ||
                matchesDeviceIdentifier(target, polarDeviceInfo.address)
        }
    }

    private inline fun dispatchToListeners(
        eventName: String,
        predicate: (CallbackRegistration) -> Boolean = { true },
        invoke: (PolarBleApiCallbackProvider) -> Unit
    ) {
        for (entry in callbackListeners) {
            if (!predicate(entry)) continue
            try {
                invoke(entry.callback)
            } catch (e: Exception) {
                Log.w(TAG, "Isolated error in Polar callback listener ($eventName): ${e.message}", e)
            }
        }
    }

    private val multiplexerCallback = object : NoOpPolarCallback() {
        override fun blePowerStateChanged(powered: Boolean) {
            if (!powered) {
                connectedDeviceIds.clear()
                connectingDeviceIds.clear()
                batteryCache.clearAll()
            }
            dispatchToListeners("blePowerStateChanged") { it.blePowerStateChanged(powered) }
        }

        override fun deviceConnecting(polarDeviceInfo: PolarDeviceInfo) {
            registerDeviceAliases(polarDeviceInfo.deviceId, polarDeviceInfo.address)
            polarDeviceInfo.deviceId.takeIf { it.isNotBlank() }?.let { connectingDeviceIds.add(normalizeId(it)) }
            polarDeviceInfo.address.takeIf { it.isNotBlank() }?.let { connectingDeviceIds.add(normalizeId(it)) }
            dispatchToListeners("deviceConnecting", { it.matchesInfo(polarDeviceInfo) }) {
                it.deviceConnecting(polarDeviceInfo)
            }
        }

        override fun deviceConnected(polarDeviceInfo: PolarDeviceInfo) {
            registerDeviceAliases(polarDeviceInfo.deviceId, polarDeviceInfo.address)
            clearDeviceStateAcrossAliases(connectingDeviceIds, polarDeviceInfo.deviceId, polarDeviceInfo.address)
            polarDeviceInfo.deviceId.takeIf { it.isNotBlank() }?.let { connectedDeviceIds.add(normalizeId(it)) }
            polarDeviceInfo.address.takeIf { it.isNotBlank() }?.let { connectedDeviceIds.add(normalizeId(it)) }
            dispatchToListeners("deviceConnected", { it.matchesInfo(polarDeviceInfo) }) {
                it.deviceConnected(polarDeviceInfo)
            }
            PolarOfflineArmingPresenceGate.onPolarDeviceConnected(polarDeviceInfo.address, polarDeviceInfo.deviceId)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
            registerDeviceAliases(polarDeviceInfo.deviceId, polarDeviceInfo.address)
            clearDeviceStateAcrossAliases(connectedDeviceIds, polarDeviceInfo.deviceId, polarDeviceInfo.address)
            clearDeviceStateAcrossAliases(connectingDeviceIds, polarDeviceInfo.deviceId, polarDeviceInfo.address)
            batteryCache.clear(collectAliasClosure(polarDeviceInfo.deviceId, polarDeviceInfo.address))
            dispatchToListeners("deviceDisconnected", { it.matchesInfo(polarDeviceInfo) }) {
                it.deviceDisconnected(polarDeviceInfo)
            }
        }

        override fun bleSdkFeatureReady(identifier: String, feature: PolarBleApi.PolarBleSdkFeature) =
            dispatchToListeners("bleSdkFeatureReady", { it.matchesIdentifier(identifier) }) {
                it.bleSdkFeatureReady(identifier, feature)
            }

        override fun batteryLevelReceived(identifier: String, level: Int) {
            batteryCache.record(collectAliasClosure(identifier), level)
            dispatchToListeners("batteryLevelReceived", { it.matchesIdentifier(identifier) }) {
                it.batteryLevelReceived(identifier, level)
            }
        }

        override fun hrNotificationReceived(identifier: String, data: PolarHrData.PolarHrSample) =
            dispatchToListeners("hrNotificationReceived", { it.matchesIdentifier(identifier) }) {
                it.hrNotificationReceived(identifier, data)
            }

        override fun disInformationReceived(identifier: String, uuid: UUID, value: String) =
            dispatchToListeners("disInformationReceived", { it.matchesIdentifier(identifier) }) {
                it.disInformationReceived(identifier, uuid, value)
            }

        override fun disInformationReceived(identifier: String, disInfo: DisInfo) =
            dispatchToListeners("disInformationReceived", { it.matchesIdentifier(identifier) }) {
                it.disInformationReceived(identifier, disInfo)
            }

        override fun htsNotificationReceived(identifier: String, data: PolarHealthThermometerData) =
            dispatchToListeners("htsNotificationReceived", { it.matchesIdentifier(identifier) }) {
                it.htsNotificationReceived(identifier, data)
            }
    }

    /**
     * Acquires a ref-counted lease on the process-wide [PolarBleApi] singleton initialized with
     * [ALL_POLAR_FEATURES], installing the global callback multiplexer before publishing (`REQ-SET-144.3`).
     */
    @JvmStatic
    fun acquirePolarApi(
        context: Context,
        apiFactory: ((Context, Set<PolarBleApi.PolarBleSdkFeature>) -> PolarBleApi)? = null
    ): PolarBleApi = synchronized(apiLock) {
        val existing = sharedApi
        if (existing != null) {
            activeLeaseCount++
            existing
        } else {
            val factory = apiFactory ?: apiFactoryForTesting
            val created = factory?.invoke(context.applicationContext, ALL_POLAR_FEATURES)
                ?: PolarBleApiDefaultImpl.defaultImplementation(context.applicationContext, ALL_POLAR_FEATURES)
            // Silence BleLogger hex churn (`REQ-STB-023.2`) and install multiplexer before publishing sharedApi.
            try { bleLoggerDisabler.invoke() } catch (e: Exception) {
                Log.w(TAG, "Error disabling Polar BleLogger interface: ${e.message}")
            }
            try { created.setApiCallback(multiplexerCallback) } catch (e: Exception) {
                Log.w(TAG, "Error setting multiplexed PolarBleApi callback: ${e.message}")
            }
            sharedApi = created
            activeLeaseCount = 1
            created
        }
    }

    /**
     * Releases a ref-counted lease on [api]; clears connection/battery state atomically under
     * `apiLock` when `activeLeaseCount` drops to zero and shuts down outside lock (`REQ-SET-144.3`).
     */
    @JvmStatic
    fun releasePolarApi(api: PolarBleApi) {
        val apiToShutdown = synchronized(apiLock) {
            if (api !== sharedApi) return
            if (activeLeaseCount > 0) activeLeaseCount--
            if (activeLeaseCount == 0) {
                val closing = sharedApi
                sharedApi = null
                connectedDeviceIds.clear(); connectingDeviceIds.clear(); batteryCache.clearAll()
                closing
            } else null
        }
        if (apiToShutdown != null) {
            try { apiToShutdown.shutDown() } catch (t: Throwable) {
                Log.w(TAG, "Error shutting down PolarBleApi singleton: ${t.message}")
            }
        }
    }

    /** Retains a ref-counted lease on an already-open [sharedApi] without cold-creating one (`REQ-CON-081.1`). */
    internal fun tryAcquireExistingSharedApiLease(): PolarBleApi? = synchronized(apiLock) {
        sharedApi?.also { activeLeaseCount++ }
    }

    /** Registers a transient callback listener on the shared multiplexer (`REQ-CON-081.2`). */
    internal fun registerTransientCallback(targetIds: Set<String>, callback: PolarBleApiCallbackProvider): Any {
        val reg = CallbackRegistration(targetIds.map(::normalizeId).filter { it.isNotEmpty() }.toSet(), callback)
        callbackListeners.add(reg)
        return reg
    }

    /** Unregisters a transient callback token previously returned by [registerTransientCallback]. */
    internal fun unregisterTransientCallback(token: Any) {
        (token as? CallbackRegistration)?.let { callbackListeners.remove(it) }
    }

    /** Acquires a persistent [PolarBleApi] lease and registers session/callback (`REQ-SET-118.1`..`.3`). */
    @JvmStatic
    fun acquirePersistentSession(
        context: Context, polarId: String, macAddress: String? = null,
        callback: PolarBleApiCallbackProvider,
        apiFactory: ((Context, Set<PolarBleApi.PolarBleSdkFeature>) -> PolarBleApi)? = null
    ): PolarBleApi {
        registerDeviceAliases(polarId, macAddress)
        return acquirePolarApi(context, apiFactory).also { registerActiveSession(polarId, it, callback, macAddress) }
    }

    /** Unregisters a persistent bridge session and releases its ref-counted [PolarBleApi] lease (`REQ-SET-118.3`). */
    @JvmStatic
    fun releasePersistentSession(
        polarId: String, macAddress: String? = null, api: PolarBleApi, callback: PolarBleApiCallbackProvider? = null
    ) {
        unregisterActiveSession(polarId, api, macAddress, callback); releasePolarApi(api)
    }

    private fun removeCallbackListeners(callback: PolarBleApiCallbackProvider) {
        val toRemove = callbackListeners.filter { it.callback === callback }
        if (toRemove.isNotEmpty()) {
            callbackListeners.removeAll(toRemove)
        }
    }

    /**
     * Registers a persistent [PolarBleApi] session (e.g. from [PolarOnlineStreamingBridge]) so
     * offline PFTP operations reuse the single GATT connection instead of opening a competing client.
     */
    @JvmStatic
    @JvmOverloads
    fun registerActiveSession(
        polarId: String,
        api: PolarBleApi,
        callback: PolarBleApiCallbackProvider? = null,
        macAddress: String? = null
    ) {
        registerDeviceAliases(polarId, macAddress)
        val key = normalizeId(polarId)
        activeSessions[key] = api
        if (callback != null) {
            activeSessionCallbacks[key] = callback
            val ids = listOfNotNull(polarId, macAddress)
                .map(::normalizeId)
                .filter { it.isNotEmpty() }
                .toSet()
            removeCallbackListeners(callback)
            callbackListeners.add(CallbackRegistration(ids, callback))
        }
    }

    /**
     * Unregisters an active [PolarBleApi] session on shutdown (`ATT-8016`).
     */
    @JvmStatic
    @JvmOverloads
    fun unregisterActiveSession(
        polarId: String,
        api: PolarBleApi? = null,
        macAddress: String? = null,
        callback: PolarBleApiCallbackProvider? = null
    ) {
        val key = normalizeId(polarId)
        val macKey = macAddress?.let(::normalizeId)?.takeIf { it.isNotEmpty() }
        if (api == null) {
            activeSessions.remove(key)
            val removedCb = activeSessionCallbacks.remove(key)
            (callback ?: removedCb)?.let(::removeCallbackListeners)
        } else {
            val removed = activeSessions.remove(key, api)
            if (removed) {
                val removedCb = activeSessionCallbacks.remove(key)
                (callback ?: removedCb)?.let(::removeCallbackListeners)
            } else if (callback != null) {
                removeCallbackListeners(callback)
            }
            if (macKey != null) {
                activeSessions.remove(macKey, api)
                activeSessionCallbacks.remove(macKey)
            }
            deviceAliases[key]?.forEach { alias ->
                if (activeSessions.remove(alias, api)) {
                    activeSessionCallbacks.remove(alias)
                }
            }
            macKey?.let { deviceAliases[it] }?.forEach { alias ->
                if (activeSessions.remove(alias, api)) {
                    activeSessionCallbacks.remove(alias)
                }
            }
        }
    }

    /**
     * Returns true if the shared [PolarBleApi] multiplexer has observed an active connection
     * (`SESSION_OPEN`) for [polarId] or any of its registered MAC/8-hex aliases (`REQ-CON-050.2`).
     */
    @JvmStatic
    fun isDeviceConnected(polarId: String?): Boolean {
        val key = polarId?.let(::normalizeId)?.takeIf { it.isNotEmpty() } ?: return false
        if (connectedDeviceIds.contains(key)) return true
        return deviceAliases[key]?.any { connectedDeviceIds.contains(it) } == true
    }

    /**
     * Returns true if the shared [PolarBleApi] multiplexer has observed an in-flight connection
     * attempt (`SESSION_OPENING`) for [polarId] or any registered MAC/8-hex alias (`REQ-SET-129.2`).
     */
    @JvmStatic
    fun isDeviceConnecting(polarId: String?): Boolean {
        val key = polarId?.let(::normalizeId)?.takeIf { it.isNotEmpty() } ?: return false
        if (connectingDeviceIds.contains(key)) return true
        return deviceAliases[key]?.any { connectingDeviceIds.contains(it) } == true
    }

    /** Clears in-flight connecting state across the full alias closure of [identifiers] (`REQ-SET-129.2`). */
    @JvmStatic
    fun clearConnectingState(vararg identifiers: String?) {
        clearDeviceStateAcrossAliases(connectingDeviceIds, *identifiers)
    }

    /** Returns latest cached battery (`0..100`) across [identifiers] alias closure (`REQ-CON-066.1`). */
    @JvmStatic
    fun getLastBatteryLevel(vararg identifiers: String?): Int? =
        batteryCache.getLatest(collectAliasClosure(*identifiers))

    private fun clearDeviceStateAcrossAliases(targetSet: MutableSet<String>, vararg identifiers: String?) {
        for (alias in collectAliasClosure(*identifiers)) targetSet.remove(alias)
    }

    /**
     * Returns `true` strictly when [DeviceManager] is active, tracks a matching BLE HRM for
     * [polarId]/[macAddress], and confirms it is NOT receiving data while the shared
     * [PolarBleApi] multiplexer also reports it disconnected (`REQ-SET-119.3`).
     *
     * Returns `false` when [DeviceManager] is unavailable or tracks no matching device so unit
     * tests and unrecognized devices fall through to bounded connection attempts.
     */
    @JvmStatic
    fun isTargetConfirmedDisconnected(polarId: String?, macAddress: String?): Boolean {
        if (isDeviceConnected(polarId) || isDeviceConnected(macAddress)) {
            return false
        }
        val deviceManager = try {
            deviceManagerProvider.invoke()
        } catch (_: Throwable) {
            null
        } ?: return false
        val matchingDevices = deviceManager.remoteDeviceList.orEmpty().filter { device ->
            device.deviceType == DeviceType.HRM &&
                device.protocol == Protocol.BLUETOOTH_LE &&
                matchesRemoteDevice(device, polarId, macAddress)
        }
        if (matchingDevices.isEmpty()) {
            return false
        }
        return matchingDevices.none { it.isReceivingData }
    }

    private fun matchesRemoteDevice(
        device: MyRemoteDevice,
        polarId: String?,
        macAddress: String?
    ): Boolean {
        return when (device) {
            is PolarOnlineStreamingBridge -> {
                matchesDeviceIdentifier(device.polarId, polarId) ||
                    matchesDeviceIdentifier(device.polarId, macAddress) ||
                    matchesDeviceIdentifier(device.getAddress(), macAddress) ||
                    matchesDeviceIdentifier(device.getAddress(), polarId)
            }
            is MyBTLEDevice -> {
                val addr = device.address
                matchesDeviceIdentifier(addr, macAddress) || matchesDeviceIdentifier(addr, polarId)
            }
            else -> false
        }
    }

    /**
     * Connects to [polarId] and awaits GATT connection within [timeoutMs], reusing already-open or
     * in-flight managed SDK sessions and immediately retrying on mid-wait `deviceDisconnected`
     * teardowns (`REQ-SET-119.3`, `REQ-SET-129.2`). Preserves legacy single-shot behavior on
     * unmanaged `apiOverride` test mocks.
     */
    suspend fun connectWithinTimeout(
        api: PolarBleApi,
        polarId: String,
        timeoutMs: Long
    ): Boolean {
        if (polarId.isBlank()) return false
        if (!isManagedApi(api)) {
            return withTimeoutOrNull(timeoutMs) {
                api.connectToDevice(polarId)
                api.waitForConnection(polarId)
                true
            } ?: false
        }
        if (isDeviceConnected(polarId)) return true

        val events = Channel<ConnectionEvent>(Channel.UNLIMITED)
        val targetIds = collectAliasClosure(polarId).ifEmpty { setOf(normalizeId(polarId)) }
        val transientListener = object : NoOpPolarCallback() {
            override fun deviceConnected(polarDeviceInfo: PolarDeviceInfo) {
                if (matchesDeviceInfo(polarId, null, polarDeviceInfo)) {
                    events.trySend(ConnectionEvent.CONNECTED)
                }
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
                if (matchesDeviceInfo(polarId, null, polarDeviceInfo)) {
                    events.trySend(ConnectionEvent.DISCONNECTED)
                }
            }
        }
        val registration = CallbackRegistration(targetIds, transientListener)
        callbackListeners.add(registration)
        return try {
            if (isDeviceConnected(polarId)) return true
            withTimeoutOrNull(timeoutMs) {
                var skipInitialConnect = isDeviceConnecting(polarId)
                var connected = false
                while (!connected) {
                    if (isDeviceConnected(polarId)) {
                        connected = true
                    } else if (!skipInitialConnect && !tryDispatchManagedConnect(api, polarId, events)) {
                        connected = drainEventsReturnedConnected(events) || isDeviceConnected(polarId)
                    } else {
                        skipInitialConnect = false
                        connected = awaitOrRetryManagedAttempt(api, polarId, events)
                    }
                }
                if (connected && !isDeviceConnected(polarId)) {
                    val aliases = collectAliasClosure(polarId)
                    connectedDeviceIds.addAll(aliases)
                    connectingDeviceIds.removeAll(aliases)
                }
                connected
            } ?: false
        } finally {
            callbackListeners.remove(registration)
            events.close()
        }
    }

    private suspend fun tryDispatchManagedConnect(
        api: PolarBleApi, polarId: String, events: Channel<ConnectionEvent>
    ): Boolean = if (drainEventsReturnedConnected(events)) false else {
        val quotaTs = BleScanCoordinator.tryAcquireQuotaSlot(priority = BleScanCoordinator.ScanPriority.BACKGROUND)
        if (quotaTs == null) {
            val minWait = connectRetryBackoffMs.coerceAtLeast(MIN_QUOTA_DEFER_WAIT_MS)
            val waitMs = BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND)
                .coerceAtLeast(minWait)
            if (withTimeoutOrNull(waitMs) { events.receive() } == ConnectionEvent.CONNECTED) {
                events.trySend(ConnectionEvent.CONNECTED)
            }
            false
        } else {
            try { api.connectToDevice(polarId) }
            catch (ce: CancellationException) { BleScanCoordinator.rollbackQuotaSlot(quotaTs); throw ce }
            catch (t: Throwable) { BleScanCoordinator.rollbackQuotaSlot(quotaTs); throw t }
            true
        }
    }

    private suspend fun awaitOrRetryManagedAttempt(
        api: PolarBleApi, polarId: String, events: Channel<ConnectionEvent>
    ): Boolean = if (isDeviceConnected(polarId) ||
        awaitSingleConnectionAttempt(api, polarId, events) == ConnectionEvent.CONNECTED
    ) true else {
        if (connectRetryBackoffMs > 0L) delay(connectRetryBackoffMs)
        drainEventsReturnedConnected(events) || isDeviceConnected(polarId)
    }

    private suspend fun awaitSingleConnectionAttempt(
        api: PolarBleApi,
        polarId: String,
        events: Channel<ConnectionEvent>
    ): ConnectionEvent = coroutineScope {
        val waitDeferred = async {
            try {
                api.waitForConnection(polarId)
                ConnectionEvent.CONNECTED
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "waitForConnection interrupted for $polarId: ${t.message}")
                ConnectionEvent.DISCONNECTED
            }
        }
        try {
            select<ConnectionEvent> {
                events.onReceive { first ->
                    var latest = first
                    while (true) {
                        val next = events.tryReceive().getOrNull() ?: break
                        latest = next
                    }
                    latest
                }
                waitDeferred.onAwait { it }
            }
        } finally {
            waitDeferred.cancel()
        }
    }

    private fun drainEventsReturnedConnected(events: Channel<ConnectionEvent>): Boolean {
        var lastEvent: ConnectionEvent? = null
        while (true) {
            val next = events.tryReceive().getOrNull() ?: break
            lastEvent = next
        }
        return lastEvent == ConnectionEvent.CONNECTED
    }

    /**
     * Returns the persistent [PolarBleApi] session for [polarId] (or any registered MAC/8-hex alias),
     * or `null` if none is active.
     */
    @JvmStatic
    fun getActiveSession(polarId: String): PolarBleApi? {
        if (polarId.isBlank()) return null
        val key = normalizeId(polarId)
        activeSessions[key]?.let { return it }
        deviceAliases[key]?.forEach { alias ->
            activeSessions[alias]?.let { return it }
        }
        return null
    }

    /**
     * Acquires exclusive alias-closure ownership of the Polar `ACC` channel for [owner]
     * (`ACC_OWNER_ONLINE` or `ACC_OWNER_OFFLINE`), enforcing `MAC <-> 8-hex` mutual exclusion (`REQ-SET-144.2`).
     */
    @JvmStatic
    fun tryAcquireAccChannel(polarId: String, owner: String): Boolean {
        val key = normalizeId(polarId)
        if (key.isEmpty()) return false
        return synchronized(accLock) {
            val closure = collectAliasClosure(key)
            if (closure.any { alias -> val existing = activeAccOwners[alias]; existing != null && existing != owner }) {
                false
            } else {
                activeAccOwners[key] = owner
                true
            }
        }
    }

    /**
     * Releases `ACC` channel ownership across the full alias closure if currently held by [owner].
     */
    @JvmStatic
    fun releaseAccChannel(polarId: String, owner: String) {
        val key = normalizeId(polarId)
        if (key.isEmpty()) return
        synchronized(accLock) {
            for (alias in collectAliasClosure(key)) {
                activeAccOwners.remove(alias, owner)
            }
        }
    }

    /**
     * Returns the current owner of the `ACC` channel across [polarId]'s alias closure, or `null` if free.
     */
    @JvmStatic
    fun getAccChannelOwner(polarId: String): String? {
        val key = normalizeId(polarId)
        if (key.isEmpty()) return null
        return synchronized(accLock) {
            collectAliasClosure(key).firstNotNullOfOrNull { activeAccOwners[it] }
        }
    }

    private fun collectAliasClosure(vararg seeds: String?): Set<String> {
        val normalized = linkedSetOf<String>()
        for (seed in seeds) {
            seed?.let(::normalizeId)?.takeIf { it.isNotEmpty() }?.let { normalized.add(it) }
        }
        if (normalized.isEmpty()) return emptySet()
        return synchronized(aliasLock) {
            val closure = linkedSetOf<String>()
            for (id in normalized) {
                closure.add(id)
                deviceAliases[id]?.let { closure.addAll(it) }
            }
            closure
        }
    }

    /**
     * Synchronously disconnects every known MAC and canonical 8-hex Polar ID alias for a target
     * peripheral on the shared [PolarBleApi] (and any distinct active session API) without shutting
     * down `sharedApi` or disturbing sibling paired Polar sensors (`ATT-9155`, `REQ-CON-054.1`,
     * `REQ-SET-118.3`).
     *
     * Pass [clearRegistrations] = `true` on unpair, delete, or shutdown; pass `false` during an
     * in-session watchdog reconnect so multiplexer `callbackListeners` and `activeSessions` remain
     * intact for subsequent `connectToDevice()` callbacks.
     */
    @JvmStatic
    @JvmOverloads
    fun forceDisconnectDevice(
        context: Context?,
        macAddress: String?,
        polarId: String? = null,
        clearRegistrations: Boolean = true
    ) {
        val persistedId = if (context != null && !macAddress.isNullOrBlank()) {
            try {
                PolarOfflineCapabilityStore.getPolarDeviceId(context, macAddress)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        registerDeviceAliases(macAddress, polarId, persistedId)
        val aliases = collectAliasClosure(macAddress, polarId, persistedId)
        if (aliases.isEmpty()) return

        val apisToDisconnect = linkedSetOf<PolarBleApi>()
        synchronized(apiLock) { sharedApi }?.let { apisToDisconnect.add(it) }
        for (alias in aliases) {
            activeSessions[alias]?.let { apisToDisconnect.add(it) }
            connectedDeviceIds.remove(alias)
            connectingDeviceIds.remove(alias)
        }
        batteryCache.clear(aliases)

        if (clearRegistrations) {
            synchronized(accLock) { for (alias in aliases) activeAccOwners.remove(alias) }
            for (alias in aliases) {
                activeSessions.remove(alias)
                activeSessionCallbacks.remove(alias)?.let(::removeCallbackListeners)
            }
            val orphanListeners = callbackListeners.filter { reg ->
                reg.targetIdentifiers.isNotEmpty() && reg.targetIdentifiers.all { it in aliases }
            }
            if (orphanListeners.isNotEmpty()) callbackListeners.removeAll(orphanListeners)
            PolarStopCleanupGattHoldCoordinator.cancelHoldsMatching(aliases)
        }
        for (api in apisToDisconnect) {
            for (alias in aliases) {
                try { api.disconnectFromDevice(alias) }
                catch (t: Throwable) { Log.d(TAG, "Best-effort forceDisconnectDevice($alias) ignored: ${t.message}") }
            }
        }
    }

    /**
     * Releases any lingering connected or registered [PolarBleApi] sessions whose device aliases
     * are no longer paired in [DevicesDatabaseManager] so unpaired sensors immediately resume BLE
     * advertising for rediscovery without affecting paired sibling Polar sensors (`ATT-9155`,
     * `REQ-CON-054.1`, `REQ-CON-054.2`).
     */
    @JvmStatic
    @JvmOverloads
    fun disconnectUnpairedSessions(
        context: Context,
        pairedIdentifiersProvider: (() -> Set<String>)? = null
    ) {
        val candidates = linkedSetOf<String>()
        candidates.addAll(connectedDeviceIds)
        candidates.addAll(activeSessions.keys)
        if (candidates.isEmpty()) return

        val pairedIds: Set<String> = try {
            if (pairedIdentifiersProvider != null) {
                pairedIdentifiersProvider.invoke().map(::normalizeId).filter { it.isNotEmpty() }.toSet()
            } else {
                val db = DevicesDatabaseManager.getInstance(context)
                val paired = linkedSetOf<String>()
                for (dev in db.allDevicesForCache.orEmpty()) {
                    if (dev.type == DeviceType.HRM && dev.protocol == Protocol.BLUETOOTH_LE && db.isPaired(dev.id)) {
                        val mac = db.getBluetoothMACAddress(dev.id)
                        if (!mac.isNullOrBlank()) {
                            paired.add(normalizeId(mac))
                            val resolved = extractPolarId(context, dev.name ?: "", mac)
                            if (resolved.isNotBlank()) {
                                paired.add(normalizeId(resolved))
                            }
                        }
                    }
                }
                paired
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to query paired Polar sensors during disconnectUnpairedSessions: ${t.message}")
            return
        }

        val visited = mutableSetOf<String>()
        for (candidate in candidates) {
            if (!visited.add(candidate)) continue
            val cluster = collectAliasClosure(candidate)
            visited.addAll(cluster)
            val isStillPaired = cluster.any { alias ->
                pairedIds.any { paired -> matchesDeviceIdentifier(paired, alias) }
            }
            if (!isStillPaired) {
                forceDisconnectDevice(context, candidate, null, clearRegistrations = true)
            }
        }
    }

    /**
     * Registers a live Polar streaming bridge listener to receive alias-scoped offline GATT yield
     * pause/resume transitions strictly outside coordinator locks (`ATT-9175`, `REQ-SET-120.1`).
     */
    internal fun registerOfflineYieldListener(listener: OfflineYieldListener) {
        val shouldPause = synchronized(offlineYieldLock) {
            if (!offlineYieldListeners.contains(listener)) {
                offlineYieldListeners.add(listener)
            }
            val matchesActive = activeOfflineYieldLeases.any { lease ->
                listener.matchesDevice(lease.polarId, lease.macAddress)
            }
            matchesActive && pausedOfflineYieldListeners.add(listener)
        }
        if (shouldPause) {
            try {
                listener.onOfflineYieldStarted()
            } catch (t: Throwable) {
                Log.w(TAG, "Error notifying newly registered offline yield listener: ${t.message}")
            }
        }
    }

    /**
     * Unregisters a live Polar streaming bridge offline GATT yield listener on shutdown (`REQ-SET-120.1`).
     */
    internal fun unregisterOfflineYieldListener(listener: OfflineYieldListener) {
        synchronized(offlineYieldLock) {
            offlineYieldListeners.remove(listener)
            pausedOfflineYieldListeners.remove(listener)
        }
    }

    /**
     * Returns `true` if any active offline GATT yield lease matches any of [identifiers] via
     * bidirectional `MAC` <-> `8-hex Polar ID` aliases (`ATT-9175`, `REQ-SET-120.1`).
     */
    @JvmStatic
    fun isOfflineGattYieldActive(vararg identifiers: String?): Boolean {
        val targets = identifiers.mapNotNull { id ->
            id?.let(::normalizeId)?.takeIf { it.isNotEmpty() }
        }
        if (targets.isEmpty()) return false
        return synchronized(offlineYieldLock) {
            activeOfflineYieldLeases.any { lease ->
                targets.any { target ->
                    matchesDeviceIdentifier(target, lease.polarId) ||
                        matchesDeviceIdentifier(target, lease.macAddress)
                }
            }
        }
    }

    private fun acquireOfflineGattYieldLease(polarId: String, macAddress: String?): OfflineYieldLease {
        registerDeviceAliases(polarId, macAddress)
        val lease = OfflineYieldLease(polarId, macAddress)
        val listenersToPause = synchronized(offlineYieldLock) {
            activeOfflineYieldLeases.add(lease)
            offlineYieldListeners.filter { listener ->
                val matchesAny = activeOfflineYieldLeases.any { active ->
                    listener.matchesDevice(active.polarId, active.macAddress)
                }
                matchesAny && pausedOfflineYieldListeners.add(listener)
            }
        }
        for (listener in listenersToPause) {
            try {
                listener.onOfflineYieldStarted()
            } catch (t: Throwable) {
                Log.w(TAG, "Error pausing bridge listener during offline GATT yield ($polarId): ${t.message}")
            }
        }
        return lease
    }

    private fun releaseOfflineGattYieldLease(lease: OfflineYieldLease) {
        val listenersToResume = synchronized(offlineYieldLock) {
            activeOfflineYieldLeases.remove(lease)
            offlineYieldListeners.filter { listener ->
                val stillMatched = activeOfflineYieldLeases.any { active ->
                    listener.matchesDevice(active.polarId, active.macAddress)
                }
                !stillMatched && pausedOfflineYieldListeners.remove(listener)
            }
        }
        for (listener in listenersToResume) {
            try {
                listener.onOfflineYieldFinished()
            } catch (t: Throwable) {
                Log.w(TAG, "Error resuming bridge after offline yield (${lease.polarId}): ${t.message}")
            }
        }
        PolarStopCleanupGattHoldCoordinator.onOfflineYieldReleased(lease.polarId, lease.macAddress)
    }

    @VisibleForTesting
    fun getActiveLeaseCountForTesting(): Int = synchronized(apiLock) { activeLeaseCount }

    @VisibleForTesting
    fun getSharedApiForTesting(): PolarBleApi? = synchronized(apiLock) { sharedApi }

    @VisibleForTesting
    fun getMultiplexerCallbackForTesting(): PolarBleApiCallback = multiplexerCallback

    @VisibleForTesting
    fun resetForTesting() {
        synchronized(apiLock) {
            sharedApi = null
            activeLeaseCount = 0
            apiFactoryForTesting = null
            bleLoggerDisabler = { BleLogger.setLoggerInterface(null) }
        }
        synchronized(offlineYieldLock) {
            activeOfflineYieldLeases.clear()
            offlineYieldListeners.clear()
            pausedOfflineYieldListeners.clear()
        }
        deviceManagerProvider = { BANALService.getDeviceManager() }
        connectRetryBackoffMs = DEFAULT_CONNECT_RETRY_BACKOFF_MS
        activeSessions.clear()
        activeSessionCallbacks.clear()
        callbackListeners.clear()
        connectedDeviceIds.clear()
        connectingDeviceIds.clear()
        batteryCache.clearAll()
        synchronized(accLock) { activeAccOwners.clear() }
        synchronized(aliasLock) { deviceAliases.clear() }
        PolarStopCleanupGattHoldCoordinator.resetForTesting()
        PolarOfflineArmingPresenceGate.resetForTesting()
        BleScanCoordinator.resetForTesting()
    }

    /**
     * Resolved target Polar HRM device entry from [DevicesDatabaseManager].
     */
    data class PolarTargetDevice(
        val deviceId: Long,
        val name: String,
        val macAddress: String,
        val polarId: String
    )

    /**
     * Extracts the 8-hex-character Polar device ID from [deviceName] when present, falling back to [macAddress].
     */
    @JvmStatic
    fun extractPolarId(deviceName: String, macAddress: String): String {
        return extractPolarId(null, deviceName, macAddress)
    }

    /**
     * Resolves the canonical Polar ID from persisted DIS/SDK hardware metadata ([PolarOfflineCapabilityStore]),
     * falling back to `POLAR_ID_REGEX` on un-reconnected rows and finally [macAddress] (`REQ-CON-049.4`).
     */
    @JvmStatic
    fun extractPolarId(context: Context?, deviceName: String, macAddress: String): String {
        val persistedId = PolarOfflineCapabilityStore.getPolarDeviceId(context, macAddress)
        if (!persistedId.isNullOrBlank()) {
            registerDeviceAliases(persistedId, macAddress)
            return persistedId
        }
        val regexId = POLAR_ID_REGEX.find(deviceName)?.value
        if (!regexId.isNullOrBlank()) {
            registerDeviceAliases(regexId, macAddress)
            return regexId
        }
        return macAddress
    }

    /**
     * Returns true if [name] / [manufacturer] identifies a Polar H10 chest strap.
     */
    @JvmStatic
    @JvmOverloads
    fun isPolarH10Name(name: String, manufacturer: String = ""): Boolean {
        val lowerName = BleDisStringSanitizer.sanitize(name)?.lowercase(Locale.ROOT).orEmpty()
        val lowerMfg = BleDisStringSanitizer.sanitize(manufacturer)?.lowercase(Locale.ROOT).orEmpty()
        return lowerName.contains("polar h10") ||
            (lowerName.contains("h10") && (lowerName.contains("polar") || lowerMfg.contains("polar")))
    }

    private fun hasExplicitNonPolarManufacturer(manufacturer: String): Boolean {
        val sanitized = BleDisStringSanitizer.sanitize(manufacturer) ?: return false
        return !sanitized.contains("polar", ignoreCase = true)
    }

    /**
     * Returns true when persisted DIS/SDK hardware metadata (or backfilled legacy Polar type)
     * identifies a Polar H10, or (strictly when hardware type is `UNKNOWN`, not confirmed non-Polar
     * via GATT, not rename-suppressed, and manufacturer is blank or Polar) legacy name heuristics match (`REQ-CON-049.4`).
     */
    @JvmStatic
    @JvmOverloads
    fun isPolarH10Device(
        context: Context?,
        name: String,
        manufacturer: String = "",
        macAddress: String? = null
    ): Boolean {
        if (PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(context, macAddress)) {
            return false
        }
        return when (PolarOfflineCapabilityStore.getDeviceType(context, macAddress)) {
            PolarOfflineCapabilityStore.PolarDeviceType.H10 -> true
            PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE -> false
            PolarOfflineCapabilityStore.PolarDeviceType.UNKNOWN -> {
                !PolarOfflineCapabilityStore.isLegacyNameHeuristicSuppressed(context, macAddress) &&
                    !hasExplicitNonPolarManufacturer(manufacturer) &&
                    isPolarH10Name(name, manufacturer)
            }
        }
    }

    /**
     * Returns true if [name] / [manufacturer] identifies a Polar optical sensor using `PolarOfflineRecordingApi`.
     */
    @JvmStatic
    @JvmOverloads
    fun isPolarVeritySenseName(name: String, manufacturer: String = ""): Boolean {
        val lowerName = BleDisStringSanitizer.sanitize(name)?.lowercase(Locale.ROOT).orEmpty()
        val lowerMfg = BleDisStringSanitizer.sanitize(manufacturer)?.lowercase(Locale.ROOT).orEmpty()
        val isPolarBrand = lowerName.contains("polar") || lowerMfg.contains("polar")
        val matchesKnownModel = VERITY_MODEL_TOKENS.any { lowerName.contains(it) }
        val matchesOpticalSuffix = isPolarBrand && (lowerName.contains("verity") || lowerName.contains("oh1"))
        return matchesKnownModel || matchesOpticalSuffix
    }

    /**
     * Returns true for Polar Verity Sense / OH1 sensors confirmed via DIS/SDK hardware metadata,
     * backfilled legacy type, or legacy `offline_rec_` capability (independent of empty display name),
     * or (strictly when hardware type is `UNKNOWN`, not confirmed non-Polar via GATT, not
     * rename-suppressed, and manufacturer is blank or Polar) legacy name heuristics (`REQ-CON-049.4`).
     */
    @JvmStatic
    @JvmOverloads
    fun isPolarVeritySenseDevice(
        context: Context?,
        name: String,
        manufacturer: String = "",
        macAddress: String? = null
    ): Boolean {
        if (PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(context, macAddress)) {
            return false
        }
        val storedType = PolarOfflineCapabilityStore.getDeviceType(context, macAddress)
        if (storedType == PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE) return true
        if (storedType == PolarOfflineCapabilityStore.PolarDeviceType.H10) return false
        val suppressed = PolarOfflineCapabilityStore.isLegacyNameHeuristicSuppressed(context, macAddress)
        val nonPolarMfg = hasExplicitNonPolarManufacturer(manufacturer)
        if (!suppressed && !nonPolarMfg && isPolarH10Name(name, manufacturer)) return false
        if (PolarOfflineCapabilityStore.hasOfflineRecordingCapability(context, macAddress)) return true
        if (suppressed || nonPolarMfg) return false
        return isPolarVeritySenseName(name, manufacturer)
    }

    /**
     * Returns true if the device is classified as either Polar H10 or Polar Verity Sense / OH1 (`REQ-CON-049.4`).
     */
    @JvmStatic
    @JvmOverloads
    fun isPolarOfflineCapableDevice(
        context: Context?,
        name: String,
        manufacturer: String = "",
        macAddress: String? = null
    ): Boolean {
        if (PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(context, macAddress)) {
            return false
        }
        return isPolarH10Device(context, name, manufacturer, macAddress) ||
            isPolarVeritySenseDevice(context, name, manufacturer, macAddress) ||
            PolarOfflineCapabilityStore.hasPolarServiceCapability(context, macAddress)
    }

    /**
     * Finds the first paired BLE HRM device matching [namePredicate] that has offline backup recording enabled.
     *
     * When [BANALService.getDeviceManager] reports at least one actively receiving HRM (`isReceivingData`),
     * unworn/disconnected secondary Polar devices are skipped to prevent scan/GATT contention (`REQ-SET-118.4`).
     * Preserves fallback behavior when `DeviceManager` is null or reports no active HRMs (including unit tests).
     */
    fun findEnabledPolarDevice(
        context: Context,
        namePredicate: (name: String, macAddress: String) -> Boolean
    ): PolarTargetDevice? {
        val db = DevicesDatabaseManager.getInstance(context)
        val devices = db.allDevicesForCache ?: return null
        val activeReceivingHrms = try {
            BANALService.getDeviceManager()
                ?.remoteDeviceList
                ?.filter { it.deviceType == DeviceType.HRM && it.isReceivingData }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        return devices.asSequence()
            .filter { it.type == DeviceType.HRM && it.protocol == Protocol.BLUETOOTH_LE }
            .mapNotNull { dev -> buildTargetIfEnabled(context, db, dev.id, dev.name ?: "", namePredicate) }
            .filter { target ->
                activeReceivingHrms.isEmpty() || activeReceivingHrms.any { active ->
                    active.deviceId == target.deviceId ||
                        (active is MyBTLEDevice && active.address.equals(target.macAddress, ignoreCase = true)) ||
                        (active is PolarOnlineStreamingBridge &&
                            (matchesDeviceIdentifier(active.polarId, target.polarId) ||
                                matchesDeviceIdentifier(active.getAddress(), target.macAddress)))
                }
            }
            .firstOrNull()
    }

    /**
     * Resolves the paired Bluetooth MAC address for a stored Polar 8-hex [polarId] or MAC string (`ATT-7924`, `REQ-CON-049.4`).
     */
    fun findMacAddressForPolarId(context: Context, polarId: String): String? {
        if (polarId.isBlank()) return null
        val db = DevicesDatabaseManager.getInstance(context)
        return db.allDevicesForCache
            ?.asSequence()
            ?.filter { it.type == DeviceType.HRM && it.protocol == Protocol.BLUETOOTH_LE }
            ?.mapNotNull { dev ->
                val mac = db.getBluetoothMACAddress(dev.id)
                val name = dev.name ?: ""
                val storedPolarId = PolarOfflineCapabilityStore.getPolarDeviceId(context, mac)
                val matches = mac != null &&
                    (matchesDeviceIdentifier(mac, polarId) ||
                        matchesDeviceIdentifier(storedPolarId, polarId) ||
                        name.contains(polarId, ignoreCase = true))
                if (matches) mac else null
            }
            ?.firstOrNull()
    }

    private fun buildTargetIfEnabled(
        context: Context,
        db: DevicesDatabaseManager,
        deviceId: Long,
        name: String,
        namePredicate: (name: String, macAddress: String) -> Boolean
    ): PolarTargetDevice? {
        val mac = if (db.isPaired(deviceId)) db.getBluetoothMACAddress(deviceId)?.takeIf { it.isNotEmpty() } else null
        return if (mac != null && namePredicate(name, mac) && db.isPolarH10OfflineRecordingEnabled(deviceId)) {
            val resolvedPolarId = extractPolarId(context, name, mac)
            registerDeviceAliases(resolvedPolarId, mac)
            PolarTargetDevice(deviceId = deviceId, name = name, macAddress = mac, polarId = resolvedPolarId)
        } else {
            null
        }
    }

    /**
     * Suspends until every feature in [requiredFeatures] is ready on [api] for [polarId] (or any
     * registered MAC/8-hex alias), or times out (`REQ-SET-129.3`).
     */
    suspend fun awaitFeaturesReady(
        api: PolarBleApi,
        polarId: String,
        requiredFeatures: Set<PolarBleApi.PolarBleSdkFeature>,
        timeoutMs: Long = FEATURE_READY_TIMEOUT_MS
    ): Boolean {
        if (requiredFeatures.isEmpty() || requiredFeatures.all { isFeatureReadyAcrossAliases(api, polarId, it) }) {
            return true
        }
        return awaitFeaturesViaCallback(api, polarId, requiredFeatures, timeoutMs)
    }

    internal fun isManagedApi(api: PolarBleApi): Boolean {
        val currentShared = synchronized(apiLock) { sharedApi }
        return api === currentShared || activeSessions.values.any { it === api }
    }

    internal fun isAnyFeatureReadyAcrossAliases(
        api: PolarBleApi,
        polarId: String,
        features: Set<PolarBleApi.PolarBleSdkFeature>
    ): Boolean = features.any { isFeatureReadyAcrossAliases(api, polarId, it) }

    private fun isFeatureReadyAcrossAliases(
        api: PolarBleApi,
        polarId: String,
        feature: PolarBleApi.PolarBleSdkFeature
    ): Boolean {
        if (polarId.isBlank()) return false
        val aliases = collectAliasClosure(polarId)
        val candidates = if (aliases.isEmpty()) listOf(polarId) else buildList {
            add(polarId)
            for (alias in aliases) {
                if (!alias.equals(polarId, ignoreCase = true)) add(alias)
            }
        }
        return candidates.any { id ->
            try {
                api.isFeatureReady(id, feature)
            } catch (_: Throwable) {
                false
            }
        }
    }

    private suspend fun awaitFeaturesViaCallback(
        api: PolarBleApi,
        polarId: String,
        requiredFeatures: Set<PolarBleApi.PolarBleSdkFeature>,
        timeoutMs: Long
    ): Boolean {
        val readyFeatures = ConcurrentHashMap.newKeySet<PolarBleApi.PolarBleSdkFeature>()
        requiredFeatures.filterTo(readyFeatures) { isFeatureReadyAcrossAliases(api, polarId, it) }

        val deferred = CompletableDeferred<Boolean>()
        fun onFeatureReady(identifier: String, feature: PolarBleApi.PolarBleSdkFeature) {
            if (matchesDeviceIdentifier(polarId, identifier)) {
                readyFeatures.add(feature)
                for (req in requiredFeatures) {
                    if (req !in readyFeatures && isFeatureReadyAcrossAliases(api, polarId, req)) {
                        readyFeatures.add(req)
                    }
                }
                if (readyFeatures.containsAll(requiredFeatures)) deferred.complete(true)
            }
        }
        if (isManagedApi(api)) {
            val transientListener = object : NoOpPolarCallback() {
                override fun bleSdkFeatureReady(
                    identifier: String,
                    feature: PolarBleApi.PolarBleSdkFeature
                ) = onFeatureReady(identifier, feature)
            }
            val targetIds = collectAliasClosure(polarId).ifEmpty { setOf(normalizeId(polarId)) }
            val registration = CallbackRegistration(targetIds, transientListener)
            callbackListeners.add(registration)
            return try {
                requiredFeatures.filterTo(readyFeatures) { isFeatureReadyAcrossAliases(api, polarId, it) }
                if (readyFeatures.containsAll(requiredFeatures)) {
                    true
                } else {
                    withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
                }
            } finally {
                callbackListeners.remove(registration)
            }
        }

        // Legacy isolated apiOverride path for unit tests that stub api.setApiCallback() directly.
        val existingCallback = activeSessionCallbacks[normalizeId(polarId)]
        val callback = object : NoOpPolarCallback() {
            override fun deviceConnected(polarDeviceInfo: PolarDeviceInfo) {
                existingCallback?.deviceConnected(polarDeviceInfo)
            }

            override fun deviceConnecting(polarDeviceInfo: PolarDeviceInfo) {
                existingCallback?.deviceConnecting(polarDeviceInfo)
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
                existingCallback?.deviceDisconnected(polarDeviceInfo)
            }

            override fun bleSdkFeatureReady(
                identifier: String,
                feature: PolarBleApi.PolarBleSdkFeature
            ) {
                existingCallback?.bleSdkFeatureReady(identifier, feature)
                onFeatureReady(identifier, feature)
            }

            override fun batteryLevelReceived(identifier: String, level: Int) {
                batteryCache.record(collectAliasClosure(identifier), level)
                existingCallback?.batteryLevelReceived(identifier, level)
            }

            override fun hrNotificationReceived(identifier: String, data: PolarHrData.PolarHrSample) {
                existingCallback?.hrNotificationReceived(identifier, data)
            }

            override fun disInformationReceived(identifier: String, uuid: UUID, value: String) {
                existingCallback?.disInformationReceived(identifier, uuid, value)
            }
        }

        api.setApiCallback(callback)
        return try {
            requiredFeatures.filterTo(readyFeatures) { isFeatureReadyAcrossAliases(api, polarId, it) }
            if (readyFeatures.containsAll(requiredFeatures)) {
                true
            } else {
                withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
            }
        } finally {
            try {
                api.setApiCallback(existingCallback ?: NoOpPolarCallback())
            } catch (_: Throwable) {
                // Ignore SDK callback reset failure during teardown.
            }
        }
    }

    private open class NoOpPolarCallback : PolarBleApiCallback() {
        override fun disInformationReceived(identifier: String, disInfo: DisInfo) = Unit
        override fun htsNotificationReceived(identifier: String, data: PolarHealthThermometerData) = Unit
    }

    /**
     * Yields standard `MyBTLEDevice` GATT operations for [macAddress], reuses the process-wide
     * ref-counted [PolarBleApi] singleton (or an active bridge session / [apiOverride]),
     * executes [block] bounded by [timeoutMs], releases its ref-counted lease without calling
     * `api.cleanup()`, and ALWAYS resumes GATT (`REQ-SET-118.1`, `.3`).
     */
    suspend fun <T> withGattYieldAndPolarApi(
        context: Context,
        macAddress: String?,
        polarId: String,
        features: Set<PolarBleApi.PolarBleSdkFeature>,
        timeoutMs: Long,
        apiOverride: PolarBleApi? = null,
        disconnectOnExit: Boolean = true,
        block: suspend (PolarBleApi) -> T
    ): T? {
        registerDeviceAliases(polarId, macAddress)
        val deviceManager = try {
            deviceManagerProvider.invoke()
        } catch (_: Throwable) {
            null
        }
        val btleDevice = if (!macAddress.isNullOrEmpty()) {
            deviceManager?.getBtleDeviceByAddress(macAddress)
        } else {
            null
        }

        val activeBridgeSession = if (apiOverride == null) getActiveSession(polarId) else null
        val yieldLease = acquireOfflineGattYieldLease(polarId, macAddress)
        return try {
            btleDevice?.pauseGattOperations()
            withTimeoutOrNull(timeoutMs) {
                var acquiredSharedApi = false
                val api = when {
                    apiOverride != null -> apiOverride
                    activeBridgeSession != null -> {
                        if (activeBridgeSession === synchronized(apiLock) { sharedApi }) {
                            acquiredSharedApi = true; acquirePolarApi(context)
                        } else activeBridgeSession
                    }
                    else -> { acquiredSharedApi = true; acquirePolarApi(context) }
                }
                try {
                    block(api)
                } finally {
                    handleYieldExitDisconnect(context, api, polarId, macAddress, apiOverride, disconnectOnExit)
                    if (acquiredSharedApi) releasePolarApi(api)
                }
            }
        } finally {
            try { btleDevice?.resumeGattOperations() } finally { releaseOfflineGattYieldLease(yieldLease) }
        }
    }

    private fun handleYieldExitDisconnect(
        context: Context, api: PolarBleApi, polarId: String, macAddress: String?,
        apiOverride: PolarBleApi?, disconnectOnExit: Boolean
    ) {
        if (!disconnectOnExit) return
        val stillHasBridge = apiOverride == null && getActiveSession(polarId) != null
        val deferredToHold = apiOverride == null && !stillHasBridge &&
            PolarStopCleanupGattHoldCoordinator.deferDisconnectOnActiveHoldIfHeld(context, macAddress, polarId)
        if (!stillHasBridge && !deferredToHold) {
            try { api.disconnectFromDevice(polarId) } catch (_: Exception) { /* Best-effort */ }
            clearDeviceStateAcrossAliases(connectedDeviceIds, polarId, macAddress)
            clearConnectingState(polarId, macAddress)
            batteryCache.clear(collectAliasClosure(polarId, macAddress))
        }
    }

    @Volatile private var backfillPersistencePort: PolarBackfillPersistencePort? = null

    /** Registers the persistence port for offline Polar HR/sensor backfill (`REQ-SET-147.5`). */
    @JvmStatic fun setBackfillPersistencePort(port: PolarBackfillPersistencePort?) { backfillPersistencePort = port }

    /** Patches missing HR samples via [PolarBackfillPersistencePort] (`REQ-TRK-084.4`, `REQ-SET-147.5`). */
    fun patchMissingHeartRateAndRecordSensorType(
        appContext: Context, workoutId: Long, baseFileName: String?,
        anchorMs: Long, hrPairs: List<android.util.Pair<Long, Int>>
    ): Int {
        val port = backfillPersistencePort
        if (baseFileName.isNullOrEmpty() || hrPairs.isEmpty() || port == null) return 0
        val patchedCount = port.patchMissingHeartRateSamples(appContext, baseFileName, anchorMs, hrPairs)
        if (patchedCount > 0) recordBackfilledSensorTypes(appContext, workoutId, SensorType.HR)
        return patchedCount
    }

    /** Idempotently records [sensorTypes] into `AccumulatedSensors` (`REQ-TRK-084.4`, `REQ-SET-147.5`). */
    fun recordBackfilledSensorTypes(context: Context, workoutId: Long, vararg sensorTypes: SensorType) {
        val port = backfillPersistencePort
        if (workoutId <= 0L || sensorTypes.isEmpty() || port == null) return
        try { port.addAccumulatedSensorTypes(context, workoutId, sensorTypes.toSet()) }
        catch (t: Throwable) { Log.w(TAG, "Error recording backfilled sensors for $workoutId: ${t.message}") }
    }
}
