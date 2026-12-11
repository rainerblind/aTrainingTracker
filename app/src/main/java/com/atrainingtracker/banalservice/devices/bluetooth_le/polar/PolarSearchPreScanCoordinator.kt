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

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
/**
 * Bounded BLE pre-scanner & generation-safe watchdog for [PolarOnlineStreamingBridge] (`ATT-10056`, `REQ-CON-069`).
 * Leaf locks (`searchTimeoutLock`, `scanLock`, `quotaLock`) never hold across BLE Binder IPC.
 */
@Suppress("TooGenericExceptionCaught")
internal class PolarSearchPreScanCoordinator(
    private val context: Context, private val scope: CoroutineScope,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val clockMsProvider: () -> Long = { BleScanCoordinator.clockMsProvider() }
) {
    internal enum class StartResult { STARTED, THROTTLED, UNAVAILABLE }
    internal sealed class TimeoutOutcome {
        object Stale : TimeoutOutcome(); data class TimedOut(val shouldDisconnectSdk: Boolean) : TimeoutOutcome()
    }
    private class ScanRegistration(
        val scanner: BluetoothLeScanner, val myGen: Long, val attemptGen: Long,
        var callback: ScanCallback? = null, var handledByCallback: Boolean = false
    )
    private class SharedScanRegistration(
        val token: BleScanCoordinator.SubscriptionToken, val myGen: Long, val attemptGen: Long
    )
    private class SharedCallbackState(val myGen: Long, var handled: Boolean = false)
    @VisibleForTesting internal var scannerProvider: (() -> BluetoothLeScanner?)? = null
    @VisibleForTesting internal var hasScanPermissionProvider: (() -> Boolean)? = null
    @VisibleForTesting internal var hasConnectPermissionProvider: (() -> Boolean)? = null
    private val searchTimeoutLock = Any()
    @Volatile private var searchTimeoutJob: Job? = null
    private var searchAttemptGeneration = 0L
    private var awaitingPreScanResult = false
    private var connectIssuedInAttempt = false
    private var handshakeGraceExtendedInAttempt = false
    private val scanLock = Any()
    private var scanGeneration = 0L
    private var activeScan: ScanRegistration? = null
    private var activeSharedScan: SharedScanRegistration? = null
    fun currentTimeoutJob(): Job? = synchronized(searchTimeoutLock) { searchTimeoutJob }
    fun isWatchdogGenerationCurrent(expectedGen: Long): Boolean =
        synchronized(searchTimeoutLock) { searchAttemptGeneration == expectedGen }
    fun isScanning(): Boolean = synchronized(scanLock) { activeScan != null || activeSharedScan != null }
    fun armPreScanWatchdog(timeoutMs: Long, shouldArm: () -> Boolean, onTimeout: (Long, Long) -> Unit): Long? =
        armWatchdog(timeoutMs, awaitingPreScan = true, connectIssued = false, shouldArm, onTimeout)
    fun armDirectConnectWatchdog(timeoutMs: Long, shouldArm: () -> Boolean, onTimeout: (Long, Long) -> Unit): Long? =
        armWatchdog(timeoutMs, awaitingPreScan = false, connectIssued = true, shouldArm, onTimeout)
    private fun armWatchdog(
        timeoutMs: Long, awaitingPreScan: Boolean, connectIssued: Boolean,
        shouldArm: () -> Boolean, onTimeout: (Long, Long) -> Unit
    ): Long? {
        var armedGen: Long? = null
        val previous = synchronized(searchTimeoutLock) {
            searchTimeoutJob.also {
                val gen = ++searchAttemptGeneration
                if (!shouldArm()) resetWatchdogStateLocked() else {
                    awaitingPreScanResult = awaitingPreScan; connectIssuedInAttempt = connectIssued
                    handshakeGraceExtendedInAttempt = false
                    searchTimeoutJob = launchWatchdogJob(gen, timeoutMs, onTimeout); armedGen = gen
                }
            }
        }
        previous?.cancel(); return armedGen
    }
    fun consumePreScanDetection(
        expectedGen: Long, graceMs: Long, shouldArm: () -> Boolean, onTimeout: (Long, Long) -> Unit
    ): Long? = rearmHandshakeGrace(graceMs, onTimeout) {
        searchAttemptGeneration == expectedGen && awaitingPreScanResult && shouldArm()
    }
    fun extendForConnectingHandshakeIfEligible(
        graceMs: Long, shouldArm: () -> Boolean, onTimeout: (Long, Long) -> Unit
    ): Long? = rearmHandshakeGrace(graceMs, onTimeout) {
        searchTimeoutJob?.isActive == true && !awaitingPreScanResult && !handshakeGraceExtendedInAttempt && shouldArm()
    }
    private fun rearmHandshakeGrace(graceMs: Long, onTimeout: (Long, Long) -> Unit, predicate: () -> Boolean): Long? {
        var newGen: Long? = null
        val previous = synchronized(searchTimeoutLock) {
            if (!predicate()) null else searchTimeoutJob.also {
                val nextGen = ++searchAttemptGeneration
                awaitingPreScanResult = false; connectIssuedInAttempt = true; handshakeGraceExtendedInAttempt = true
                searchTimeoutJob = launchWatchdogJob(nextGen, graceMs, onTimeout); newGen = nextGen
            }
        }
        previous?.cancel(); return newGen
    }
    fun consumePreScanFallback(expectedGen: Long): Boolean = synchronized(searchTimeoutLock) {
        (searchAttemptGeneration == expectedGen && awaitingPreScanResult).also {
            if (it) { awaitingPreScanResult = false; connectIssuedInAttempt = true }
        }
    }
    fun consumeTimeoutIfCurrent(expectedGen: Long): TimeoutOutcome = synchronized(searchTimeoutLock) {
        if (searchAttemptGeneration != expectedGen) TimeoutOutcome.Stale else {
            searchAttemptGeneration++
            val shouldDisconnect = connectIssuedInAttempt
            awaitingPreScanResult = false; connectIssuedInAttempt = false; handshakeGraceExtendedInAttempt = false
            TimeoutOutcome.TimedOut(shouldDisconnect)
        }
    }
    fun cancelWatchdogOnly() {
        val prev = synchronized(searchTimeoutLock) {
            searchTimeoutJob.also { searchAttemptGeneration++; resetWatchdogStateLocked() }
        }
        prev?.cancel()
    }
    fun cancelWatchdogAndStopScan() { cancelWatchdogOnly(); stopScan() }
    fun stopScan() = detachAndStopScan(expectedAttemptGeneration = null)
    fun stopScanIfAttempt(expectedAttemptGeneration: Long) = detachAndStopScan(expectedAttemptGeneration)
    @SuppressLint("MissingPermission")
    fun startPreScan(
        attemptGen: Long, macAddress: String, polarId: String,
        onTargetDetected: (String?, String?) -> Unit, onScanFailed: (Int) -> Unit
    ): StartResult {
        if (!isWatchdogGenerationCurrent(attemptGen)) return StartResult.UNAVAILABLE
        stopScan()
        return if (scannerProvider == null && hasScanPermission()) {
            startSharedPreScan(attemptGen, macAddress, polarId, onTargetDetected, onScanFailed)
        } else {
            val scanner = if (hasScanPermission()) resolveScanner() else null
            val filters = if (scanner != null) buildScanFilters(macAddress, polarId) else emptyList()
            when {
                scanner == null ->
                    if (hasScanPermission() && BleScanCoordinator.isInteractiveDiscoveryActive()) {
                        StartResult.THROTTLED
                    } else StartResult.UNAVAILABLE
                filters.isEmpty() || !isWatchdogGenerationCurrent(attemptGen) -> StartResult.UNAVAILABLE
                else -> {
                    val quotaTs = tryAcquireQuotaSlot(clockMsProvider())
                    if (quotaTs == null) StartResult.THROTTLED else {
                        val reg = synchronized(scanLock) {
                            ScanRegistration(scanner, ++scanGeneration, attemptGen).also { r ->
                                r.callback = createScanCallback(r, macAddress, polarId, onTargetDetected, onScanFailed)
                                activeScan = r
                            }
                        }
                        launchScannerAndVerify(reg, filters, quotaTs, macAddress)
                    }
                }
            }
        }
    }
    private fun startSharedPreScan(
        attemptGen: Long, macAddress: String, polarId: String,
        onTargetDetected: (String?, String?) -> Unit, onScanFailed: (Int) -> Unit
    ): StartResult {
        val state = SharedCallbackState(synchronized(scanLock) { ++scanGeneration })
        val subscriber = createSharedSubscriber(state, macAddress, polarId, onTargetDetected, onScanFailed)
        val target = BleScanCoordinator.TargetSpec(macAddress, polarId, requireHrmServiceUuid = true)
        val handle = BleScanCoordinator.subscribe(context, null, target, subscriber, sdkIntProvider())
        return when (handle.status) {
            BleScanCoordinator.SubscribeStatus.CACHE_HIT -> StartResult.STARTED
            BleScanCoordinator.SubscribeStatus.STARTED_SHARED,
            BleScanCoordinator.SubscribeStatus.STARTED_NEW -> finalizeSharedSubscription(handle, state, attemptGen)
            BleScanCoordinator.SubscribeStatus.THROTTLED -> StartResult.THROTTLED
            BleScanCoordinator.SubscribeStatus.UNAVAILABLE -> StartResult.UNAVAILABLE
        }
    }
    fun tryAcquirePreScanUnavailableFallback(attemptGen: Long): Long? {
        val quotaTs = BleScanCoordinator.tryAcquireQuotaSlot(
            clockMsProvider(), BleScanCoordinator.ScanPriority.BACKGROUND
        ) ?: return null
        return if (consumePreScanFallback(attemptGen)) quotaTs else {
            BleScanCoordinator.rollbackQuotaSlot(quotaTs); null
        }
    }
    fun tryAcquirePreScanFailedFallback(attemptGen: Long, errorCode: Int): Long? {
        if (BleScanCoordinator.isQuotaRejectionError(errorCode)) return null
        return tryAcquirePreScanUnavailableFallback(attemptGen)
    }
    fun tryAcquireBackgroundConnectSlot(alreadyConnected: Boolean): Long? =
        if (alreadyConnected) SENTINEL_NO_QUOTA
        else BleScanCoordinator.tryAcquireQuotaSlot(clockMsProvider(), BleScanCoordinator.ScanPriority.BACKGROUND)
    fun rollbackAcquiredQuotaIfNeeded(quotaTs: Long?) {
        if (quotaTs != null && quotaTs >= 0L) BleScanCoordinator.rollbackQuotaSlot(quotaTs)
    }
    fun recordPostPreScanConnectDispatch(): Long = BleScanCoordinator.recordExternalScanStart(clockMsProvider())
    fun computeDeferredBackoffDelayMs(defaultNextDelayMs: Long): Long = maxOf(
        defaultNextDelayMs,
        BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, clockMsProvider())
    )
    private fun createSharedSubscriber(
        state: SharedCallbackState, targetMac: String, targetPolarId: String,
        onTargetDetected: (String?, String?) -> Unit, onScanFailed: (Int) -> Unit
    ): BleScanCoordinator.ScanSubscriber = object : BleScanCoordinator.ScanSubscriber {
        override val stopUnderlyingScanOnMatch: Boolean = true
        override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?): Boolean {
            val addr = normalizedMac ?: try { result.device?.address } catch (_: Throwable) { null }
            return matchesTarget(addr, advertisedName, targetMac, targetPolarId)
        }
        override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {
            if (synchronized(scanLock) { clearSharedIfCurrentLocked(state) }) {
                val addr = normalizedMac ?: try { result.device?.address } catch (_: Throwable) { null }
                val matchedId = extractMatchingPolarId(advertisedName, targetPolarId)
                    ?: extractFirstPolarId(advertisedName)
                onTargetDetected(addr, matchedId)
            }
        }
        override fun onScanFailed(errorCode: Int) {
            if (synchronized(scanLock) { clearSharedIfCurrentLocked(state) }) onScanFailed(errorCode)
        }
    }
    private fun finalizeSharedSubscription(
        handle: BleScanCoordinator.SubscriptionHandle, state: SharedCallbackState, attemptGen: Long
    ): StartResult {
        val token = handle.token ?: return StartResult.UNAVAILABLE
        val watchdogCurrent = isWatchdogGenerationCurrent(attemptGen)
        val stale = synchronized(scanLock) {
            when {
                state.handled -> false
                scanGeneration == state.myGen && watchdogCurrent -> {
                    activeSharedScan = SharedScanRegistration(token, state.myGen, attemptGen); false
                }
                else -> true
            }
        }
        return if (stale) { BleScanCoordinator.unsubscribe(token); StartResult.UNAVAILABLE } else StartResult.STARTED
    }
    private fun clearSharedIfCurrentLocked(state: SharedCallbackState): Boolean {
        val cur = activeSharedScan
        return if ((cur == null || cur.myGen == state.myGen) && scanGeneration == state.myGen) {
            state.handled = true; activeSharedScan = null; scanGeneration++; true
        } else false
    }
    private fun clearIfCurrentLocked(reg: ScanRegistration, markHandled: Boolean = false): Boolean =
        (activeScan === reg && scanGeneration == reg.myGen).also {
            if (it) { reg.handledByCallback = markHandled; activeScan = null; scanGeneration++ }
        }
    @SuppressLint("MissingPermission")
    private fun launchScannerAndVerify(
        reg: ScanRegistration, filters: List<ScanFilter>, quotaTs: Long, macAddress: String
    ): StartResult {
        val cb = reg.callback ?: return StartResult.UNAVAILABLE
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val started = try {
            reg.scanner.startScan(filters, settings, cb); true
        } catch (e: RuntimeException) {
            logWarn("Polar BLE pre-scan start failed for $macAddress: ${e.message}")
            synchronized(scanLock) { clearIfCurrentLocked(reg) }; rollbackQuotaSlot(quotaTs); false
        }
        return if (started) verifyOrAbortStartedScan(reg, cb) else StartResult.UNAVAILABLE
    }
    private fun verifyOrAbortStartedScan(reg: ScanRegistration, cb: ScanCallback): StartResult {
        val watchdogCurrent = isWatchdogGenerationCurrent(reg.attemptGen)
        val leaked = synchronized(scanLock) {
            when {
                reg.handledByCallback -> false
                activeScan === reg && scanGeneration == reg.myGen ->
                    if (watchdogCurrent) false else clearIfCurrentLocked(reg)
                else -> true
            }
        }
        return if (leaked) { stopScanSafely(reg.scanner, cb); StartResult.UNAVAILABLE } else StartResult.STARTED
    }
    private fun createScanCallback(
        reg: ScanRegistration, targetMac: String, targetPolarId: String,
        onTargetDetected: (String?, String?) -> Unit, onScanFailed: (Int) -> Unit
    ): ScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            result?.let { handleCandidate(this, reg, it, targetMac, targetPolarId, onTargetDetected) }
        }
        override fun onBatchScanResults(results: MutableList<ScanResult>?) {
            results?.firstOrNull { handleCandidate(this, reg, it, targetMac, targetPolarId, onTargetDetected) }
        }
        override fun onScanFailed(errorCode: Int) {
            BleScanCoordinator.recordPlatformScanRejection(errorCode, clockMsProvider())
            if (synchronized(scanLock) { clearIfCurrentLocked(reg, markHandled = true) }) onScanFailed(errorCode)
        }
    }
    private fun handleCandidate(
        cb: ScanCallback, reg: ScanRegistration, result: ScanResult,
        targetMac: String, targetPolarId: String, onTargetDetected: (String?, String?) -> Unit
    ): Boolean {
        BleScanCoordinator.clearPlatformRejectionBackoff()
        val addr = try { result.device?.address } catch (_: Throwable) { null }
        val name = extractAdvertisedName(result)
        val matched = matchesTarget(addr, name, targetMac, targetPolarId) &&
            synchronized(scanLock) { clearIfCurrentLocked(reg, markHandled = true) }
        if (matched) {
            stopScanSafely(reg.scanner, cb)
            onTargetDetected(addr, extractMatchingPolarId(name, targetPolarId) ?: extractFirstPolarId(name))
        }
        return matched
    }
    @SuppressLint("MissingPermission")
    private fun extractAdvertisedName(result: ScanResult): String? {
        val rec = try { BleDisStringSanitizer.sanitize(result.scanRecord?.deviceName) } catch (_: Throwable) { null }
        return if (!rec.isNullOrBlank()) rec else if (hasConnectPermission()) {
            try { BleDisStringSanitizer.sanitize(result.device?.name) } catch (_: Throwable) { null }
        } else null
    }
    private fun detachAndStopScan(expectedAttemptGeneration: Long?) {
        val (detached, sharedToken) = synchronized(scanLock) {
            val cur = activeScan
            val ok = expectedAttemptGeneration == null || cur?.attemptGen == expectedAttemptGeneration
            val d = if (cur != null && ok) cur.also { activeScan = null; scanGeneration++ } else null
            val sh = activeSharedScan
            val shOk = expectedAttemptGeneration == null || sh?.attemptGen == expectedAttemptGeneration
            val st = if (sh != null && shOk) sh.token.also { activeSharedScan = null; scanGeneration++ } else null
            d to st
        }
        if (detached != null) stopScanSafely(detached.scanner, detached.callback)
        if (sharedToken != null) BleScanCoordinator.unsubscribe(sharedToken)
    }
    @SuppressLint("MissingPermission")
    private fun stopScanSafely(scanner: BluetoothLeScanner?, callback: ScanCallback?) {
        if (scanner == null || callback == null || !hasStopScanPermission()) return
        try { scanner.stopScan(callback) } catch (e: RuntimeException) { logWarn("Pre-scan stop failed: ${e.message}") }
    }
    private fun resolveScanner(): BluetoothLeScanner? = scannerProvider?.let {
        try { it() } catch (_: Throwable) { null }
    } ?: try {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?.takeIf { it.isEnabled }?.bluetoothLeScanner
    } catch (_: Throwable) { null }
    private fun hasScanPermission(): Boolean = hasScanPermissionProvider?.invoke()
        ?: if (sdkIntProvider() >= Build.VERSION_CODES.S) isGranted(Manifest.permission.BLUETOOTH_SCAN)
        else isGranted(Manifest.permission.BLUETOOTH_ADMIN) && isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
    private fun hasStopScanPermission(): Boolean = hasScanPermissionProvider?.invoke() ?: isGranted(
        if (sdkIntProvider() >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_SCAN
        else Manifest.permission.BLUETOOTH_ADMIN
    )
    private fun hasConnectPermission(): Boolean = hasConnectPermissionProvider?.invoke()
        ?: (sdkIntProvider() < Build.VERSION_CODES.S || isGranted(Manifest.permission.BLUETOOTH_CONNECT))
    private fun isGranted(perm: String): Boolean = try {
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }
    private fun launchWatchdogJob(gen: Long, timeoutMs: Long, onTimeout: (Long, Long) -> Unit): Job = scope.launch {
        try { delay(timeoutMs); clearTimeoutJobIfSelf(coroutineContext[Job]); onTimeout(gen, timeoutMs) }
        finally { clearTimeoutJobIfSelf(coroutineContext[Job]) }
    }
    private fun clearTimeoutJobIfSelf(job: Job?) =
        synchronized(searchTimeoutLock) { if (job === searchTimeoutJob) searchTimeoutJob = null }
    private fun resetWatchdogStateLocked() {
        searchTimeoutJob = null; awaitingPreScanResult = false
        connectIssuedInAttempt = false; handshakeGraceExtendedInAttempt = false
    }
    companion object {
        private const val TAG = "PolarSearchPreScan"
        private const val SENTINEL_NO_QUOTA = -1L
        internal const val MAX_SCANS_IN_WINDOW = BleScanCoordinator.MAX_SCANS_IN_WINDOW
        internal const val BACKGROUND_MAX_SCANS_IN_WINDOW = BleScanCoordinator.BACKGROUND_MAX_SCANS_IN_WINDOW
        internal const val SCAN_QUOTA_WINDOW_MS = BleScanCoordinator.SCAN_QUOTA_WINDOW_MS
        private val POLAR_ID_TOKEN_REGEX = Regex("""\b([0-9A-Fa-f]{8})\b""")
        @VisibleForTesting internal fun resetScanQuotaForTesting() = BleScanCoordinator.resetForTesting()
        internal fun tryAcquireQuotaSlot(nowMs: Long): Long? =
            BleScanCoordinator.tryAcquireQuotaSlot(nowMs, BleScanCoordinator.ScanPriority.BACKGROUND)
        internal fun rollbackQuotaSlot(timestampMs: Long) = BleScanCoordinator.rollbackQuotaSlot(timestampMs)
        internal fun isValidBluetoothMac(address: String?): Boolean = BleScanCoordinator.isValidBluetoothMac(address)
        private fun sanitizePolarName(name: String?): String? =
            BleDisStringSanitizer.sanitize(name)?.takeIf { it.lowercase(Locale.ROOT).contains("polar") }
        internal fun extractMatchingPolarId(advertisedName: String?, targetPolarId: String?): String? {
            val id = targetPolarId?.trim()?.takeIf { PolarOfflineCapabilityStore.isValidCanonicalPolarId(it) }
            val clean = if (id != null) sanitizePolarName(advertisedName) else null
            return if (id == null || clean == null) null else POLAR_ID_TOKEN_REGEX.findAll(clean)
                .map { it.groupValues[1] }.firstOrNull { it.equals(id, ignoreCase = true) }?.uppercase(Locale.ROOT)
        }
        internal fun extractFirstPolarId(advertisedName: String?): String? = sanitizePolarName(advertisedName)
            ?.let { POLAR_ID_TOKEN_REGEX.find(it)?.groupValues?.get(1)?.uppercase(Locale.ROOT) }
        internal fun matchesTarget(addr: String?, name: String?, targetMac: String, targetPolarId: String?): Boolean {
            val normTarget = targetMac.trim().uppercase(Locale.ROOT)
            val macMatches = normTarget.isNotEmpty() && addr?.trim()?.uppercase(Locale.ROOT) == normTarget
            return macMatches || extractMatchingPolarId(name, targetPolarId) != null
        }
        internal fun buildScanFilters(macAddress: String, polarId: String): List<ScanFilter> = buildList {
            val upperMac = macAddress.trim().uppercase(Locale.ROOT)
            if (isValidBluetoothMac(upperMac)) {
                try { add(ScanFilter.Builder().setDeviceAddress(upperMac).build()) } catch (_: Throwable) {}
            }
            if (PolarOfflineCapabilityStore.isValidCanonicalPolarId(polarId.trim())) {
                BluetoothConstants.getServiceUUID(DeviceType.HRM)
                    ?.let { add(ScanFilter.Builder().setServiceUuid(ParcelUuid(it)).build()) }
            }
        }
        private fun logWarn(msg: String) { try { Log.w(TAG, msg) } catch (_: Throwable) {} }
    }
}
