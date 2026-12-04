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
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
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
    private val clockMsProvider: () -> Long = { monotonicNowMs() }
) {
    internal enum class StartResult { STARTED, UNAVAILABLE }
    internal sealed class TimeoutOutcome {
        object Stale : TimeoutOutcome(); data class TimedOut(val shouldDisconnectSdk: Boolean) : TimeoutOutcome()
    }
    private class ScanRegistration(
        val scanner: BluetoothLeScanner, val myGen: Long, val attemptGen: Long,
        var callback: ScanCallback? = null, var handledByCallback: Boolean = false
    )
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
    fun currentTimeoutJob(): Job? = synchronized(searchTimeoutLock) { searchTimeoutJob }
    fun isWatchdogGenerationCurrent(expectedGen: Long): Boolean =
        synchronized(searchTimeoutLock) { searchAttemptGeneration == expectedGen }
    fun isScanning(): Boolean = synchronized(scanLock) { activeScan != null }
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
        val scanner = if (hasScanPermission()) resolveScanner() else null
        val filters = if (scanner != null) buildScanFilters(macAddress, polarId) else emptyList()
        val quotaTs = if (scanner != null && filters.isNotEmpty() && isWatchdogGenerationCurrent(attemptGen)) {
            tryAcquireQuotaSlot(clockMsProvider())
        } else null
        return if (scanner == null || filters.isEmpty() || quotaTs == null) StartResult.UNAVAILABLE else {
            val reg = synchronized(scanLock) {
                ScanRegistration(scanner, ++scanGeneration, attemptGen).also { r ->
                    r.callback = createScanCallback(r, macAddress, polarId, onTargetDetected, onScanFailed)
                    activeScan = r
                }
            }
            launchScannerAndVerify(reg, filters, quotaTs, macAddress)
        }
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
        val started = try { reg.scanner.startScan(filters, settings, cb); true } catch (e: RuntimeException) {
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
            if (synchronized(scanLock) { clearIfCurrentLocked(reg, markHandled = true) }) onScanFailed(errorCode)
        }
    }
    private fun handleCandidate(
        cb: ScanCallback, reg: ScanRegistration, result: ScanResult,
        targetMac: String, targetPolarId: String, onTargetDetected: (String?, String?) -> Unit
    ): Boolean {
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
        val detached = synchronized(scanLock) {
            val cur = activeScan
            val ok = expectedAttemptGeneration == null || cur?.attemptGen == expectedAttemptGeneration
            if (cur != null && ok) cur.also { activeScan = null; scanGeneration++ } else null
        }
        if (detached != null) stopScanSafely(detached.scanner, detached.callback)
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
        internal const val MAX_SCANS_IN_WINDOW = 4
        internal const val SCAN_QUOTA_WINDOW_MS = 30_000L
        private val BLUETOOTH_MAC_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        private val POLAR_ID_TOKEN_REGEX = Regex("""\b([0-9A-Fa-f]{8})\b""")
        private val quotaLock = Any()
        private val scanTimestamps = ArrayDeque<Long>()
        private fun monotonicNowMs(): Long =
            try { SystemClock.elapsedRealtime() } catch (_: Throwable) { System.currentTimeMillis() }
        @VisibleForTesting internal fun resetScanQuotaForTesting() = synchronized(quotaLock) { scanTimestamps.clear() }
        internal fun tryAcquireQuotaSlot(nowMs: Long): Long? = synchronized(quotaLock) {
            while (scanTimestamps.isNotEmpty() && nowMs - scanTimestamps.first() > SCAN_QUOTA_WINDOW_MS) {
                scanTimestamps.removeFirst()
            }
            if (scanTimestamps.size < MAX_SCANS_IN_WINDOW) nowMs.also { scanTimestamps.addLast(it) } else null
        }
        internal fun rollbackQuotaSlot(timestampMs: Long) = synchronized(quotaLock) {
            scanTimestamps.lastIndexOf(timestampMs).takeIf { it >= 0 }?.let { scanTimestamps.removeAt(it) }
        }
        internal fun isValidBluetoothMac(address: String?): Boolean =
            address != null && BLUETOOTH_MAC_REGEX.matches(address.trim())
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
