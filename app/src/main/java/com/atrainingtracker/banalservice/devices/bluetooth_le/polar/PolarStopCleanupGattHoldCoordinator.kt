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
import com.polar.androidcommunications.api.ble.model.DisInfo
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApiCallback
import com.polar.sdk.api.model.PolarDeviceInfo
import com.polar.sdk.api.model.PolarHealthThermometerData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** Thrown when an active Polar BLE link drops or is force-disconnected mid-PFTP (`REQ-CON-081.2`). */
internal class PolarLinkDisconnectedException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

/**
 * Coordinates stop-time Polar BLE GATT teardown holds, bounded `210 s` watchdogs, leak-free
 * deferred disconnect draining, and disconnect-aware fail-fast PFTP (`REQ-CON-081`).
 * Lock discipline: **L4** [holdLock] -> **L5** `aliasLock` (never nests `offlineYieldLock`/`apiLock`).
 */
@Suppress("TooGenericExceptionCaught", "ReturnCount", "ThrowsCount")
object PolarStopCleanupGattHoldCoordinator {

    private const val TAG = "PolarStopGattHold"
    const val DEFAULT_MAX_HOLD_DURATION_MS = 210_000L
    const val DEFAULT_STOP_PFTP_OP_TIMEOUT_MS = 8_000L

    private data class DeferredDisconnectRequest(
        val appContext: Context?,
        val macAddress: String?,
        val polarId: String?
    )

    private class ActiveHold(
        val token: Long,
        val polarId: String?,
        val macAddress: String?,
        val retainedApi: PolarBleApi?,
        var watchdogJob: Job? = null,
        var deferredDisconnect: DeferredDisconnectRequest? = null
    )

    private data class ActivePftpWatcher(
        val polarId: String,
        val macAddress: String?,
        val disconnectSignal: CompletableDeferred<String>
    )

    private val holdLock = Any()
    private val tokenGenerator = AtomicLong(0L)
    private val watchdogParentJob = SupervisorJob()
    private val activeHolds = LinkedHashMap<Long, ActiveHold>()
    private val deferredYieldDisconnects = ArrayList<DeferredDisconnectRequest>()
    private val activePftpWatchers = CopyOnWriteArrayList<ActivePftpWatcher>()

    @VisibleForTesting internal var maxHoldDurationMs: Long = DEFAULT_MAX_HOLD_DURATION_MS
    @VisibleForTesting internal var stopPftpOpTimeoutMs: Long = DEFAULT_STOP_PFTP_OP_TIMEOUT_MS
    @VisibleForTesting internal var watchdogDispatcher: CoroutineDispatcher = Dispatchers.IO

    /** Acquires a token-scoped stop-cleanup hold retaining any open shared [PolarBleApi] lease. */
    @JvmStatic
    fun acquireStopCleanupHold(context: Context?, polarId: String?, macAddress: String?): Long {
        val cleanId = polarId.trimmedOrNull()
        val cleanMac = macAddress.trimmedOrNull()
        if (cleanId == null && cleanMac == null) return 0L
        val appCtx = context?.applicationContext ?: context
        val resolvedId = cleanId ?: resolvePersistedPolarId(appCtx, cleanMac)
        PolarOfflineGattCoordinator.registerDeviceAliases(resolvedId, cleanMac)
        val retainedApi = PolarOfflineGattCoordinator.tryAcquireExistingSharedApiLease()
        val token = tokenGenerator.incrementAndGet()
        val hold = ActiveHold(token, resolvedId, cleanMac, retainedApi)
        synchronized(holdLock) { activeHolds[token] = hold }
        val watchdog = launchWatchdog(token)
        val cancelNow = synchronized(holdLock) {
            if (activeHolds[token] === hold) { hold.watchdogJob = watchdog; false } else true
        }
        if (cancelNow) watchdog.cancel()
        return token
    }

    /** Refreshes the bounded watchdog deadline for [token] upon `stopAndBackfillWorkout()` entry. */
    @JvmStatic
    fun refreshStopCleanupHoldWatchdog(token: Long) {
        if (token <= 0L || !synchronized(holdLock) { activeHolds.containsKey(token) }) return
        val newWatchdog = launchWatchdog(token)
        val toCancel = synchronized(holdLock) {
            val hold = activeHolds[token]
            if (hold != null) hold.watchdogJob.also { hold.watchdogJob = newWatchdog } else newWatchdog
        }
        toCancel?.cancel()
    }

    /** Returns `true` if any active stop-cleanup hold matches [identifiers] via alias closure. */
    @JvmStatic
    fun hasActiveHold(vararg identifiers: String?): Boolean {
        val targets = identifiers.mapNotNull { it.trimmedOrNull() }
        return targets.isNotEmpty() && synchronized(holdLock) {
            activeHolds.values.any { matchesHold(it, targets) }
        }
    }

    /** Atomically attaches a deferred disconnect onto a matching active stop hold on yield exit. */
    @JvmStatic
    fun deferDisconnectOnActiveHoldIfHeld(context: Context?, macAddress: String?, polarId: String?): Boolean {
        val cleanId = polarId.trimmedOrNull()
        val cleanMac = macAddress.trimmedOrNull()
        if (cleanId == null && cleanMac == null) return false
        PolarOfflineGattCoordinator.registerDeviceAliases(cleanId, cleanMac)
        val targets = listOfNotNull(cleanId, cleanMac)
        val appCtx = context?.applicationContext ?: context
        return synchronized(holdLock) {
            val hold = activeHolds.values.firstOrNull { matchesHold(it, targets) } ?: return@synchronized false
            if (hold.deferredDisconnect == null) {
                hold.deferredDisconnect = DeferredDisconnectRequest(
                    appCtx, cleanMac ?: hold.macAddress, cleanId ?: hold.polarId
                )
            }
            true
        }
    }

    /** Defers GATT disconnect during active stop cleanup or yield for bridge/BTLE `shutDown()`. */
    @JvmStatic
    @JvmOverloads
    fun disconnectOrDeferForTeardown(
        context: Context?,
        macAddress: String?,
        polarId: String? = null,
        clearRegistrations: Boolean = true
    ): Boolean {
        val appCtx = context?.applicationContext ?: context
        val cleanMac = macAddress.trimmedOrNull()
        val cleanId = polarId.trimmedOrNull()
        val persistedId = resolvePersistedPolarId(appCtx, cleanMac)
        val effectiveId = cleanId ?: persistedId
        PolarOfflineGattCoordinator.registerDeviceAliases(cleanMac, cleanId, persistedId)
        val targets = listOfNotNull(effectiveId, cleanMac, cleanId).distinct()
        if (targets.isEmpty()) return false
        val req = DeferredDisconnectRequest(appCtx, cleanMac, effectiveId)
        val deferredOnHold = synchronized(holdLock) {
            val hold = activeHolds.values.firstOrNull { matchesHold(it, targets) }
            if (hold != null) {
                if (hold.deferredDisconnect == null) hold.deferredDisconnect = req
                true
            } else {
                false
            }
        }
        if (deferredOnHold) return true
        if (PolarOfflineGattCoordinator.isOfflineGattYieldActive(effectiveId, cleanMac, cleanId)) {
            parkAndRecheckYieldDisconnect(req, effectiveId, cleanMac)
            return true
        }
        PolarOfflineGattCoordinator.forceDisconnectDevice(appCtx, cleanMac, effectiveId, clearRegistrations)
        return false
    }

    /** Releases [token], executes deferred disconnect if no bridge/yield remains, releases lease. */
    @JvmStatic
    @JvmOverloads
    fun releaseStopCleanupHold(token: Long, reason: String = "cleanup_complete") {
        if (token <= 0L) return
        var deferredToDrain: DeferredDisconnectRequest? = null
        val removed = synchronized(holdLock) {
            val hold = activeHolds.remove(token) ?: return
            val remaining = activeHolds.values.firstOrNull {
                matchesHold(it, listOfNotNull(hold.polarId, hold.macAddress))
            }
            hold.deferredDisconnect?.let { pending ->
                if (remaining != null) {
                    if (remaining.deferredDisconnect == null) remaining.deferredDisconnect = pending
                } else {
                    deferredToDrain = pending
                }
            }
            hold
        }
        removed.watchdogJob?.cancel()
        try {
            val req = deferredToDrain ?: return
            if (PolarOfflineGattCoordinator.isOfflineGattYieldActive(removed.polarId, removed.macAddress)) {
                parkAndRecheckYieldDisconnect(req, removed.polarId, removed.macAddress)
            } else {
                executeDeferredDisconnectIfNoLiveBridge(req, removed.polarId, removed.macAddress, reason)
            }
        } finally {
            removed.retainedApi?.let(PolarOfflineGattCoordinator::releasePolarApi)
        }
    }

    /** Invoked by [PolarOfflineGattCoordinator] strictly outside `offlineYieldLock` on release. */
    internal fun onOfflineYieldReleased(polarId: String, macAddress: String?) {
        if (!PolarOfflineGattCoordinator.isOfflineGattYieldActive(polarId, macAddress) &&
            !hasActiveHold(polarId, macAddress)
        ) {
            drainAndExecuteYieldDisconnects(polarId, macAddress)
        }
    }

    /** Cancels matching holds and aborts active PFTP watchers on explicit user unpair/delete. */
    internal fun cancelHoldsMatching(aliases: Set<String>) {
        if (aliases.isEmpty()) return
        val removedHolds = synchronized(holdLock) {
            val hits = activeHolds.values.filter { matchesHold(it, aliases) }
            hits.forEach { activeHolds.remove(it.token) }
            deferredYieldDisconnects.removeAll { matchesIds(listOfNotNull(it.polarId, it.macAddress), aliases) }
            hits
        }
        for (watcher in activePftpWatchers) {
            if (matchesIds(listOfNotNull(watcher.polarId, watcher.macAddress), aliases)) {
                watcher.disconnectSignal.complete("forceDisconnect")
            }
        }
        for (hold in removedHolds) {
            hold.watchdogJob?.cancel()
            runCatching { hold.retainedApi?.let(PolarOfflineGattCoordinator::releasePolarApi) }
                .onFailure { safeLogWarn("Error releasing PolarBleApi on explicit unpair: ${it.message}") }
        }
    }

    /** Returns `true` when [throwable] (or its cause chain) indicates BLE link loss/disconnect. */
    @JvmStatic
    fun isDisconnectThrowable(throwable: Throwable): Boolean {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < PolarSyncFailureClassifier.MAX_CAUSE_DEPTH) {
            if (current is PolarLinkDisconnectedException) return true
            val name = current.javaClass.simpleName
            val msg = current.message.orEmpty()
            val hit = name.contains("Disconnected", true) || name.contains("NotConnected", true) ||
                name.contains("DeviceNotFound", true) || msg.contains("disconnected", true) ||
                msg.contains("not connected", true)
            if (hit) return true
            current = current.cause.takeIf { it !== current }
            depth++
        }
        return false
    }

    /** Runs a PFTP suspend call with instant abort on disconnect, BT-off, unpair, or timeout. */
    internal suspend fun <T> runDisconnectAwarePftpCall(
        api: PolarBleApi,
        polarId: String,
        macAddress: String?,
        opName: String,
        opTimeoutMs: Long = stopPftpOpTimeoutMs,
        block: suspend () -> T
    ): T {
        if (!PolarOfflineGattCoordinator.isManagedApi(api)) return withTimeout(opTimeoutMs) { block() }
        if (!isAnyConnected(polarId, macAddress)) {
            throw PolarLinkDisconnectedException("Polar $polarId disconnected before $opName")
        }
        val signal = CompletableDeferred<String>()
        val watcher = ActivePftpWatcher(polarId, macAddress, signal)
        val targetIds = listOfNotNull(polarId, macAddress).filter { it.isNotBlank() }.toSet()
        activePftpWatchers.add(watcher)
        val token = PolarOfflineGattCoordinator.registerTransientCallback(
            targetIds, createDisconnectWatcherCallback(polarId, macAddress, signal)
        )
        return try {
            if (!isAnyConnected(polarId, macAddress)) {
                throw PolarLinkDisconnectedException("Polar $polarId disconnected entering $opName")
            }
            withTimeout(opTimeoutMs) {
                coroutineScope {
                    val opDeferred = async { block() }
                    try {
                        select {
                            opDeferred.onAwait { it }
                            signal.onAwait { reason ->
                                opDeferred.cancel(CancellationException("Polar link lost ($reason)"))
                                throw PolarLinkDisconnectedException("Polar $polarId lost during $opName ($reason)")
                            }
                        }
                    } finally {
                        opDeferred.cancel()
                    }
                }
            }
        } finally {
            activePftpWatchers.remove(watcher)
            PolarOfflineGattCoordinator.unregisterTransientCallback(token)
        }
    }

    @VisibleForTesting internal fun getActiveHoldCountForTesting(): Int = synchronized(holdLock) { activeHolds.size }

    @VisibleForTesting
    internal fun resetForTesting() {
        val leftover = synchronized(holdLock) {
            activeHolds.values.toList().also { activeHolds.clear(); deferredYieldDisconnects.clear() }
        }
        leftover.forEach { it.watchdogJob?.cancel() }
        watchdogParentJob.cancelChildren()
        activePftpWatchers.clear()
        maxHoldDurationMs = DEFAULT_MAX_HOLD_DURATION_MS
        stopPftpOpTimeoutMs = DEFAULT_STOP_PFTP_OP_TIMEOUT_MS
        watchdogDispatcher = Dispatchers.IO
    }

    private fun createDisconnectWatcherCallback(
        polarId: String,
        macAddress: String?,
        signal: CompletableDeferred<String>
    ): PolarBleApiCallback = object : PolarBleApiCallback() {
        override fun blePowerStateChanged(powered: Boolean) { if (!powered) signal.complete("blePowerOff") }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
            if (PolarOfflineGattCoordinator.matchesDeviceInfo(polarId, macAddress, polarDeviceInfo)) {
                signal.complete("deviceDisconnected(${polarDeviceInfo.deviceId})")
            }
        }

        override fun disInformationReceived(identifier: String, disInfo: DisInfo) = Unit
        override fun htsNotificationReceived(identifier: String, data: PolarHealthThermometerData) = Unit
    }

    private fun parkAndRecheckYieldDisconnect(req: DeferredDisconnectRequest, polarId: String?, mac: String?) {
        synchronized(holdLock) { deferredYieldDisconnects.add(req) }
        if (!PolarOfflineGattCoordinator.isOfflineGattYieldActive(polarId, mac) && !hasActiveHold(polarId, mac)) {
            drainAndExecuteYieldDisconnects(polarId, mac)
        }
    }

    private fun launchWatchdog(token: Long): Job =
        CoroutineScope(watchdogParentJob + watchdogDispatcher).launch {
            delay(maxHoldDurationMs)
            releaseStopCleanupHold(token, reason = "watchdog_timeout")
        }

    private fun drainAndExecuteYieldDisconnects(polarId: String?, mac: String?) {
        val targets = listOfNotNull(polarId, mac).filter { it.isNotBlank() }
        if (targets.isEmpty()) return
        val drained = synchronized(holdLock) {
            val hits = deferredYieldDisconnects.filter { matchesIds(listOfNotNull(it.polarId, it.macAddress), targets) }
            if (hits.isNotEmpty()) deferredYieldDisconnects.removeAll(hits.toSet())
            hits
        }
        drained.forEach { executeDeferredDisconnectIfNoLiveBridge(it, polarId, mac, "offline_yield_released") }
    }

    private fun executeDeferredDisconnectIfNoLiveBridge(
        req: DeferredDisconnectRequest,
        fallbackId: String?,
        fallbackMac: String?,
        reason: String
    ) {
        val id = req.polarId ?: fallbackId
        val mac = req.macAddress ?: fallbackMac
        val hasBridge = (!id.isNullOrBlank() && PolarOfflineGattCoordinator.getActiveSession(id) != null) ||
            (!mac.isNullOrBlank() && PolarOfflineGattCoordinator.getActiveSession(mac) != null)
        if (hasBridge || hasActiveHold(id, mac) || PolarOfflineGattCoordinator.isOfflineGattYieldActive(id, mac)) return
        try {
            PolarOfflineGattCoordinator.forceDisconnectDevice(req.appContext, mac, id, clearRegistrations = true)
        } catch (t: Throwable) {
            safeLogWarn("Deferred disconnect failed ($reason, id=$id): ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun resolvePersistedPolarId(appCtx: Context?, mac: String?): String? =
        if (appCtx != null && !mac.isNullOrBlank()) {
            runCatching { PolarOfflineCapabilityStore.getPolarDeviceId(appCtx, mac).trimmedOrNull() }.getOrNull()
        } else {
            null
        }

    private fun isAnyConnected(polarId: String, mac: String?): Boolean =
        PolarOfflineGattCoordinator.isDeviceConnected(polarId) ||
            (!mac.isNullOrBlank() && PolarOfflineGattCoordinator.isDeviceConnected(mac))

    private fun matchesHold(hold: ActiveHold, candidates: Collection<String>): Boolean =
        matchesIds(listOfNotNull(hold.polarId, hold.macAddress), candidates)

    private fun matchesIds(left: Collection<String>, right: Collection<String>): Boolean =
        left.any { a -> right.any { b -> PolarOfflineGattCoordinator.matchesDeviceIdentifier(a, b) } }

    private fun String?.trimmedOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun safeLogWarn(msg: String) {
        try { Log.w(TAG, msg) } catch (_: RuntimeException) { /* JVM unit test */ }
    }
}
