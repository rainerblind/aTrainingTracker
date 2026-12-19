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

import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Presence gate & mid-workout deferred arming coordinator for [PolarH10OfflineController] and
 * [PolarVeritySenseOfflineController] (`ATT-10717`, `REQ-CON-080`).
 *
 * Prevents blind `15 s` Polar SDK direct BLE GATT connections (and `BluetoothGatt.refresh()` bursts)
 * at workout start when paired Polar straps are absent, while preserving zero-scan immediate arming
 * for connected straps, bounded (`<= 3 s`) passive advertising checks piggybacking on
 * [BleScanCoordinator], and single-shot mid-workout arming when a strap connects later.
 *
 * Leaf lock `stateLock` never holds across BLE Binder IPC, [BleScanCoordinator], DB queries, or callbacks.
 */
@Suppress("TooGenericExceptionCaught")
object PolarOfflineArmingPresenceGate {

    private const val TAG = "PolarArmingPresence"
    const val PRESENCE_SCAN_TIMEOUT_MS = 3_000L
    const val DEFAULT_PAIRED_SEARCH_COALESCE_DELAY_MS = 250L
    private const val COALESCE_POLL_STEP_MS = 50L
    private const val HALF_TIMEOUT_DIVISOR = 2L

    private class PresenceWaiter(
        val macAddress: String,
        val polarId: String,
        val deferred: CompletableDeferred<Boolean>
    )

    private val stateLock = Any()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var workoutSessionActive: Boolean = false
    private var activeSessionStartTimeMs: Long = 0L
    private var sessionGeneration: Long = 0L
    private var sessionAppContext: Context? = null
    private val attemptedArmingKeys = HashSet<String>()
    private val connectedKeysInSession = HashSet<String>()
    private val inFlightWaiters = ArrayList<PresenceWaiter>()
    private var pendingH10MidWorkoutTarget: Pair<Long, PolarOfflineGattCoordinator.PolarTargetDevice>? = null
    private var pendingVerityMidWorkoutTarget: Pair<Long, PolarOfflineGattCoordinator.PolarTargetDevice>? = null

    @VisibleForTesting internal var presenceScanTimeoutMs: Long = PRESENCE_SCAN_TIMEOUT_MS
    @VisibleForTesting internal var pairedSearchCoalesceDelayMs: Long = DEFAULT_PAIRED_SEARCH_COALESCE_DELAY_MS
    @VisibleForTesting internal var dispatcher: CoroutineDispatcher = Dispatchers.IO
    @VisibleForTesting internal var sdkIntProvider: () -> Int = ::defaultSdkInt
    @VisibleForTesting internal var startSearchWhenTrackingStartsProvider: () -> Boolean = ::defaultStartSearch

    private fun defaultSdkInt(): Int = maxOf(
        Build.VERSION.SDK_INT,
        PolarH10OfflineController.sdkIntOverride ?: 0,
        PolarVeritySenseOfflineController.sdkIntOverride ?: 0
    )

    private fun defaultStartSearch(): Boolean = try {
        TrainingApplication.startSearchWhenTrackingStarts()
    } catch (_: Throwable) {
        false
    }

    /** Marks a workout session active (idempotent across H10+Verity calls sharing [sessionStartTimeMs]). */
    @JvmStatic
    @JvmOverloads
    fun onWorkoutStarted(context: Context, sessionStartTimeMs: Long = 0L): Long = synchronized(stateLock) {
        val appCtx = context.applicationContext ?: context
        val isNewSession = !workoutSessionActive ||
            (sessionStartTimeMs > 0L && sessionStartTimeMs != activeSessionStartTimeMs)
        if (isNewSession) {
            workoutSessionActive = true
            activeSessionStartTimeMs = sessionStartTimeMs
            sessionGeneration++
            attemptedArmingKeys.clear()
            connectedKeysInSession.clear()
            pendingH10MidWorkoutTarget = null
            pendingVerityMidWorkoutTarget = null
        }
        sessionAppContext = appCtx
        sessionGeneration
    }

    /** Marks the active workout session stopped, aborts in-flight presence waits, and clears session state. */
    @JvmStatic
    fun onWorkoutStopped() {
        val toCancel = synchronized(stateLock) {
            workoutSessionActive = false
            activeSessionStartTimeMs = 0L
            sessionGeneration++
            sessionAppContext = null
            attemptedArmingKeys.clear()
            connectedKeysInSession.clear()
            pendingH10MidWorkoutTarget = null
            pendingVerityMidWorkoutTarget = null
            inFlightWaiters.toList().also { inFlightWaiters.clear() }
        }
        toCancel.forEach { it.deferred.complete(false) }
    }

    @JvmStatic
    fun isWorkoutSessionActive(): Boolean = synchronized(stateLock) { workoutSessionActive }

    internal fun isSessionGenerationCurrent(expectedGeneration: Long): Boolean = synchronized(stateLock) {
        workoutSessionActive && sessionGeneration == expectedGeneration
    }

    /** Records that offline arming has been attempted for [macAddress]/[polarId] in the current workout. */
    internal fun markArmingAttempted(macAddress: String?, polarId: String?) {
        val keys = collectNormalizedKeys(macAddress, polarId)
        if (keys.isNotEmpty()) {
            synchronized(stateLock) { attemptedArmingKeys.addAll(keys) }
        }
    }

    /** Atomically claims the single per-workout arming attempt for [macAddress]/[polarId] in [expectedGeneration]. */
    internal fun tryClaimArmingAttempt(
        macAddress: String?,
        polarId: String?,
        expectedGeneration: Long? = null
    ): Boolean {
        val keys = collectNormalizedKeys(macAddress, polarId)
        return keys.isNotEmpty() && synchronized(stateLock) {
            val genOk = isGenerationCurrentLocked(expectedGeneration)
            val fresh = genOk && keys.none { it in attemptedArmingKeys }
            if (fresh) attemptedArmingKeys.addAll(keys)
            fresh
        }
    }

    /**
     * Records a mid-workout target that raced with an in-flight workout-start arming attempt (`isArmingInFlight`)
     * without prematurely poisoning [attemptedArmingKeys], using a Dekker post-store re-check.
     */
    internal fun deferMidWorkoutTargetIfBusy(
        appContext: Context,
        isH10: Boolean,
        expectedGeneration: Long,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        isControllerStillBusy: () -> Boolean
    ) {
        val keys = collectNormalizedKeys(target.macAddress, target.polarId)
        val stored = keys.isNotEmpty() && synchronized(stateLock) {
            val canStore = isGenerationCurrentLocked(expectedGeneration) && keys.none { it in attemptedArmingKeys }
            if (canStore) setPendingMidWorkoutTargetLocked(isH10, expectedGeneration to target)
            canStore
        }
        if (stored && !isControllerStillBusy()) {
            onControllerArmingIdle(appContext, expectedGeneration, isH10)
        }
    }

    /** Drains any mid-workout target deferred while [isH10] controller's `isArmingInFlight` was busy. */
    internal fun onControllerArmingIdle(appContext: Context, expectedGeneration: Long, isH10: Boolean) {
        val target = synchronized(stateLock) { popValidPendingTargetLocked(isH10, expectedGeneration) }
        if (target != null && sdkIntProvider() >= Build.VERSION_CODES.TIRAMISU) {
            scope.launch(dispatcher) {
                try {
                    dispatchConfirmedMidWorkoutArming(appContext, target, expectedGeneration, isH10)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Error draining deferred Polar mid-workout arming (${target.polarId}): ${t.message}")
                }
            }
        }
    }

    private fun isGenerationStillValid(expectedGeneration: Long?): Boolean =
        expectedGeneration == null || isSessionGenerationCurrent(expectedGeneration)

    private fun isGenerationCurrentLocked(expectedGeneration: Long?): Boolean =
        expectedGeneration == null || (workoutSessionActive && sessionGeneration == expectedGeneration)

    private fun hasObservedSessionConnection(
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        expectedGeneration: Long?
    ): Boolean {
        val keys = collectNormalizedKeys(target.macAddress, target.polarId)
        return keys.isNotEmpty() && synchronized(stateLock) {
            isGenerationCurrentLocked(expectedGeneration) && keys.any { it in connectedKeysInSession }
        }
    }

    private fun setPendingMidWorkoutTargetLocked(
        isH10: Boolean,
        entry: Pair<Long, PolarOfflineGattCoordinator.PolarTargetDevice>?
    ) {
        if (isH10) pendingH10MidWorkoutTarget = entry else pendingVerityMidWorkoutTarget = entry
    }

    private fun popValidPendingTargetLocked(
        isH10: Boolean,
        expectedGeneration: Long
    ): PolarOfflineGattCoordinator.PolarTargetDevice? {
        val pending = if (isH10) pendingH10MidWorkoutTarget else pendingVerityMidWorkoutTarget
        setPendingMidWorkoutTargetLocked(isH10, null)
        val target = if (pending != null && pending.first == expectedGeneration) pending.second else null
        val keys = target?.let { collectNormalizedKeys(it.macAddress, it.polarId) }.orEmpty()
        val unclaimed = keys.isNotEmpty() && keys.none { it in attemptedArmingKeys }
        val eligible = target != null && isGenerationCurrentLocked(expectedGeneration) && unclaimed
        return if (eligible) target else null
    }

    /** Returns `true` immediately when [target] is already connected, connecting, or actively receiving HRM data. */
    @JvmStatic
    fun isTargetLivePresent(target: PolarOfflineGattCoordinator.PolarTargetDevice): Boolean {
        val sdkActive = PolarOfflineGattCoordinator.isDeviceConnected(target.polarId) ||
            PolarOfflineGattCoordinator.isDeviceConnected(target.macAddress) ||
            PolarOfflineGattCoordinator.isDeviceConnecting(target.polarId) ||
            PolarOfflineGattCoordinator.isDeviceConnecting(target.macAddress)
        return sdkActive || isReceivingInDeviceManager(target)
    }

    /**
     * Confirms whether [target] is live-connected or actively advertising within [timeoutMs] (`<= 3 s`),
     * piggybacking on [BleScanCoordinator] (`stopUnderlyingScanOnMatch = false`) so absent straps never
     * open `15 s` Polar SDK GATT sessions or disturb concurrent cycling sensor discovery (`REQ-CON-080.1`–`.2`).
     */
    suspend fun awaitTargetPresence(
        context: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        timeoutMs: Long = presenceScanTimeoutMs,
        expectedGeneration: Long? = null
    ): Boolean {
        PolarOfflineGattCoordinator.registerDeviceAliases(target.polarId, target.macAddress)
        return when {
            !isGenerationStillValid(expectedGeneration) -> false
            isTargetLivePresent(target) || hasObservedSessionConnection(target, expectedGeneration) ->
                isGenerationStillValid(expectedGeneration)
            timeoutMs <= 0L -> false
            else -> awaitPassivePresenceWithWaiter(context, target, timeoutMs, expectedGeneration)
        }
    }

    /**
     * Notifies the presence gate when a BLE HRM / Polar peripheral connects (`PolarOfflineGattCoordinator`
     * multiplexer or `BTLEHeartRateDevice.configureServices`). Wakes in-flight presence waiters or
     * triggers at most one off-Main-thread deferred arming attempt during an active workout (`REQ-CON-080.3`).
     */
    @JvmStatic
    @JvmOverloads
    fun onPolarDeviceConnected(macAddress: String?, polarId: String? = null) {
        if (macAddress.isNullOrBlank() && polarId.isNullOrBlank()) return
        PolarOfflineGattCoordinator.registerDeviceAliases(macAddress, polarId)
        val (waitersSnapshot, activeCtx, gen) = synchronized(stateLock) {
            if (workoutSessionActive) {
                connectedKeysInSession.addAll(collectNormalizedKeys(macAddress, polarId))
            }
            Triple(inFlightWaiters.toList(), if (workoutSessionActive) sessionAppContext else null, sessionGeneration)
        }
        val matchedWaiters = waitersSnapshot.filter { matchesWaiter(it, macAddress, polarId) }
        matchedWaiters.forEach { it.deferred.complete(true) }
        if (matchedWaiters.isEmpty() && activeCtx != null && sdkIntProvider() >= Build.VERSION_CODES.TIRAMISU) {
            scope.launch(dispatcher) {
                try {
                    handleMidWorkoutConnection(activeCtx, macAddress, polarId, gen)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Error handling mid-workout Polar connection ($macAddress/$polarId): ${t.message}")
                }
            }
        }
    }

    @VisibleForTesting
    fun resetForTesting() {
        scope.coroutineContext.cancelChildren()
        val toCancel = synchronized(stateLock) {
            workoutSessionActive = false
            activeSessionStartTimeMs = 0L
            sessionGeneration = 0L
            sessionAppContext = null
            attemptedArmingKeys.clear()
            connectedKeysInSession.clear()
            pendingH10MidWorkoutTarget = null
            pendingVerityMidWorkoutTarget = null
            inFlightWaiters.toList().also { inFlightWaiters.clear() }
        }
        toCancel.forEach { it.deferred.complete(false) }
        presenceScanTimeoutMs = PRESENCE_SCAN_TIMEOUT_MS
        pairedSearchCoalesceDelayMs = DEFAULT_PAIRED_SEARCH_COALESCE_DELAY_MS
        dispatcher = Dispatchers.IO
        sdkIntProvider = ::defaultSdkInt
        startSearchWhenTrackingStartsProvider = ::defaultStartSearch
    }

    private suspend fun awaitPassivePresenceWithWaiter(
        context: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        timeoutMs: Long,
        expectedGeneration: Long?
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val waiter = PresenceWaiter(target.macAddress, target.polarId, deferred)
        val registered = synchronized(stateLock) {
            val stillValid = expectedGeneration == null ||
                (workoutSessionActive && sessionGeneration == expectedGeneration)
            if (stillValid) inFlightWaiters.add(waiter)
            stillValid
        }
        var token: BleScanCoordinator.SubscriptionToken? = null
        val rawResult = if (!registered) false else try {
            val coalesceElapsed = awaitPairedSearchCoalesceIfNeeded(target, deferred, timeoutMs)
            val preOutcome = checkPreSubscribePresence(target, deferred, expectedGeneration)
            if (preOutcome != null) {
                preOutcome
            } else {
                val remainingMs = (timeoutMs - coalesceElapsed).coerceAtLeast(1L)
                val appCtx = context.applicationContext ?: context
                val handle = subscribePassivePresence(appCtx, target, deferred)
                token = handle.token
                awaitSubscriptionResult(handle.status, target, deferred, remainingMs, expectedGeneration)
            }
        } finally {
            synchronized(stateLock) { inFlightWaiters.remove(waiter) }
            token?.let { BleScanCoordinator.unsubscribe(it) }
        }
        val matchedViaWait = rawResult || (deferred.isCompleted && deferred.await())
        val matchedViaLive = isTargetLivePresent(target) || hasObservedSessionConnection(target, expectedGeneration)
        return isGenerationStillValid(expectedGeneration) && (matchedViaWait || matchedViaLive)
    }

    private suspend fun checkPreSubscribePresence(
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        deferred: CompletableDeferred<Boolean>,
        expectedGeneration: Long?
    ): Boolean? = when {
        !isGenerationStillValid(expectedGeneration) -> false
        deferred.isCompleted -> deferred.await() && isGenerationStillValid(expectedGeneration)
        isTargetLivePresent(target) || hasObservedSessionConnection(target, expectedGeneration) ->
            isGenerationStillValid(expectedGeneration)
        else -> null
    }

    private suspend fun awaitSubscriptionResult(
        status: BleScanCoordinator.SubscribeStatus,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        deferred: CompletableDeferred<Boolean>,
        remainingMs: Long,
        expectedGeneration: Long?
    ): Boolean {
        val rawPresent = when (status) {
            BleScanCoordinator.SubscribeStatus.CACHE_HIT -> true
            BleScanCoordinator.SubscribeStatus.STARTED_SHARED,
            BleScanCoordinator.SubscribeStatus.STARTED_NEW ->
                withTimeoutOrNull(remainingMs) { deferred.await() }
                    ?: (isTargetLivePresent(target) || hasObservedSessionConnection(target, expectedGeneration))
            BleScanCoordinator.SubscribeStatus.THROTTLED,
            BleScanCoordinator.SubscribeStatus.UNAVAILABLE ->
                if (deferred.isCompleted) deferred.await()
                else (isTargetLivePresent(target) || hasObservedSessionConnection(target, expectedGeneration))
        }
        return rawPresent && isGenerationStillValid(expectedGeneration)
    }

    private suspend fun awaitPairedSearchCoalesceIfNeeded(
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        deferred: CompletableDeferred<Boolean>,
        timeoutMs: Long
    ): Long {
        val maxWait = minOf(pairedSearchCoalesceDelayMs, timeoutMs / HALF_TIMEOUT_DIVISOR)
        var elapsed = 0L
        if (shouldCoalescePairedSearch(maxWait)) {
            while (elapsed < maxWait && canContinueCoalesce(target, deferred)) {
                val step = minOf(COALESCE_POLL_STEP_MS, maxWait - elapsed)
                delay(step)
                elapsed += step
            }
        }
        return elapsed
    }

    private fun shouldCoalescePairedSearch(maxWait: Long): Boolean {
        val noScanYet = !BleScanCoordinator.isOsScanning() && !BleScanCoordinator.isPairedSessionActive()
        return maxWait > 0L && noScanYet && resolveDeviceManager() != null && startSearchWhenTrackingStartsProvider()
    }

    private fun canContinueCoalesce(
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        deferred: CompletableDeferred<Boolean>
    ): Boolean {
        val scanStarted = BleScanCoordinator.isOsScanning() || BleScanCoordinator.isPairedSessionActive()
        return !deferred.isCompleted && !isTargetLivePresent(target) && !scanStarted
    }

    private fun subscribePassivePresence(
        appContext: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        deferred: CompletableDeferred<Boolean>
    ): BleScanCoordinator.SubscriptionHandle {
        val hasValidMac = BleScanCoordinator.isValidBluetoothMac(target.macAddress)
        val coveredByPaired = BleScanCoordinator.hasActivePairedSessionCovering(
            target.macAddress, target.polarId, requireHrmUuid = false
        )
        val requireHrmUuid = !coveredByPaired && !hasValidMac &&
            PolarOfflineCapabilityStore.isValidCanonicalPolarId(target.polarId)
        val spec = BleScanCoordinator.TargetSpec(target.macAddress, target.polarId, requireHrmUuid)
        val subscriber = object : BleScanCoordinator.ScanSubscriber {
            override val stopUnderlyingScanOnMatch: Boolean = false
            override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?): Boolean {
                val addr = normalizedMac ?: try { result.device?.address } catch (_: Throwable) { null }
                return PolarSearchPreScanCoordinator.matchesTarget(
                    addr, advertisedName, target.macAddress, target.polarId
                )
            }
            override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {
                PolarSearchPreScanCoordinator.extractFirstPolarId(advertisedName)?.let {
                    PolarOfflineGattCoordinator.registerDeviceAliases(it, target.polarId, target.macAddress)
                }
                deferred.complete(true)
            }
            override fun onScanFailed(errorCode: Int) {
                deferred.complete(false)
            }
        }
        return BleScanCoordinator.subscribe(appContext, null, spec, subscriber, sdkIntProvider())
    }

    private suspend fun handleMidWorkoutConnection(
        appContext: Context,
        macAddress: String?,
        polarId: String?,
        expectedGeneration: Long
    ) {
        val target = if (isSessionGenerationCurrent(expectedGeneration)) {
            resolveEnabledTargetMatching(appContext, macAddress, polarId)
        } else {
            null
        }
        if (target != null && isSessionGenerationCurrent(expectedGeneration)) {
            val isH10 = PolarOfflineGattCoordinator.isPolarH10Device(
                appContext, target.name, macAddress = target.macAddress
            )
            val isVerity = !isH10 && PolarOfflineGattCoordinator.isPolarVeritySenseDevice(
                appContext, target.name, macAddress = target.macAddress
            )
            if (isH10 || isVerity) {
                dispatchConfirmedMidWorkoutArming(appContext, target, expectedGeneration, isH10)
            }
        }
    }

    private suspend fun dispatchConfirmedMidWorkoutArming(
        appContext: Context,
        target: PolarOfflineGattCoordinator.PolarTargetDevice,
        expectedGeneration: Long,
        isH10: Boolean
    ) {
        if (isH10 && !PolarH10OfflineController.isRecordingArmed()) {
            PolarH10OfflineController.armConfirmedTargetDuringWorkout(appContext, target, expectedGeneration)
        } else if (!isH10 && !PolarVeritySenseOfflineController.isRecordingArmed()) {
            PolarVeritySenseOfflineController.armConfirmedTargetDuringWorkout(appContext, target, expectedGeneration)
        }
    }

    private fun resolveEnabledTargetMatching(
        appContext: Context,
        macAddress: String?,
        polarId: String?
    ): PolarOfflineGattCoordinator.PolarTargetDevice? {
        val db = try {
            DevicesDatabaseManager.getInstance(appContext)
        } catch (_: Throwable) {
            null
        }
        return db?.allDevicesForCache.orEmpty().asSequence()
            .filter { it.type == DeviceType.HRM && it.protocol == Protocol.BLUETOOTH_LE }
            .mapNotNull { dev -> buildMatchingTarget(appContext, db!!, dev, macAddress, polarId) }
            .firstOrNull()
    }

    private fun buildMatchingTarget(
        appContext: Context,
        db: DevicesDatabaseManager,
        dev: DevicesDatabaseManager.RemoteDeviceUIDataCacheItem,
        macAddress: String?,
        polarId: String?
    ): PolarOfflineGattCoordinator.PolarTargetDevice? {
        val mac = if (db.isPaired(dev.id) && db.isPolarH10OfflineRecordingEnabled(dev.id)) {
            db.getBluetoothMACAddress(dev.id)?.takeIf { it.isNotBlank() }
        } else null
        return if (mac == null) null else {
            val name = dev.name ?: ""
            val resolvedId = PolarOfflineGattCoordinator.extractPolarId(appContext, name, mac)
            if (matchesAny(mac, resolvedId, macAddress, polarId)) {
                PolarOfflineGattCoordinator.registerDeviceAliases(resolvedId, mac, polarId, macAddress)
                PolarOfflineGattCoordinator.PolarTargetDevice(dev.id, name, mac, resolvedId)
            } else null
        }
    }

    private fun isReceivingInDeviceManager(target: PolarOfflineGattCoordinator.PolarTargetDevice): Boolean =
        resolveDeviceManager()?.remoteDeviceList.orEmpty().any { device ->
            device.deviceType == DeviceType.HRM &&
                device.protocol == Protocol.BLUETOOTH_LE &&
                device.isReceivingData &&
                matchesRemoteDevice(device, target)
        }

    private fun resolveDeviceManager() = try {
        PolarOfflineGattCoordinator.deviceManagerProvider.invoke()
    } catch (_: Throwable) {
        null
    }

    private fun matchesRemoteDevice(
        device: MyRemoteDevice,
        target: PolarOfflineGattCoordinator.PolarTargetDevice
    ): Boolean = device.deviceId == target.deviceId || when (device) {
        is PolarOnlineStreamingBridge ->
            matchesAny(device.getAddress(), device.polarId, target.macAddress, target.polarId)
        is MyBTLEDevice -> matchesAny(device.address, null, target.macAddress, target.polarId)
        else -> false
    }

    private fun matchesWaiter(waiter: PresenceWaiter, macAddress: String?, polarId: String?): Boolean =
        matchesAny(waiter.macAddress, waiter.polarId, macAddress, polarId)

    private fun matchesAny(macA: String?, idA: String?, macB: String?, idB: String?): Boolean =
        PolarOfflineGattCoordinator.matchesDeviceIdentifier(macA, macB) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(macA, idB) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(idA, macB) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(idA, idB)

    private fun collectNormalizedKeys(vararg ids: String?): Set<String> = ids.mapNotNull { raw ->
        raw?.let { BleDisStringSanitizer.sanitize(it) }?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    }.toSet()
}
