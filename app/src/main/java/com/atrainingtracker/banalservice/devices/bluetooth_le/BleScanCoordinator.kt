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

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge
import java.util.Locale

/**
 * Shared BLE discovery coordinator & process-wide 30s scan-quota limiter across `MyBTLEDevice`,
 * `PolarSearchPreScanCoordinator`, and `BTSearchForNewDevicesEngine` (`REQ-CON-070.1`, `ATT-10433`).
 * Lock DAG: `scanStateLock` (L4) -> `quotaLock` (L5 leaf); zero BLE Binder IPC or callbacks under locks.
 */
@Suppress("TooGenericExceptionCaught")
object BleScanCoordinator {
    private const val TAG = "BleScanCoordinator"
    const val MAX_SCANS_IN_WINDOW = 4
    const val SCAN_QUOTA_WINDOW_MS = 30_000L
    const val CACHE_TTL_MS = 20_000L
    private const val MAX_CACHED_RESULTS = 64
    private const val EPOCH_THRESHOLD_MS = 1_000_000_000_000L
    private val BLUETOOTH_MAC_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

    /** Target filter specification for paired BLE scan coordination. */
    data class TargetSpec(
        val macAddress: String?,
        val polarId: String? = null,
        val requireHrmServiceUuid: Boolean = false
    )
    /** Callback contract for BLE scan subscribers (invoked strictly outside locks). */
    interface ScanSubscriber {
        val stopUnderlyingScanOnMatch: Boolean
        fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?): Boolean
        fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?)
        fun onScanFailed(errorCode: Int)
    }
    /** Opaque token used to unsubscribe from [BleScanCoordinator]. */
    class SubscriptionToken internal constructor(internal val id: Long)
    /** Outcome returned by [subscribe]. */
    enum class SubscribeStatus { STARTED_SHARED, STARTED_NEW, CACHE_HIT, UNAVAILABLE }
    /** Handle returned by [subscribe]. */
    data class SubscriptionHandle(
        val status: SubscribeStatus,
        val token: SubscriptionToken?,
        val callbackForTesting: ScanCallback?
    )

    private class SubscriberEntry(val token: SubscriptionToken, val target: TargetSpec, val subscriber: ScanSubscriber)
    private class CachedAd(val result: ScanResult, val mac: String?, val name: String?, val tsMs: Long)
    private class ActiveScan(
        val scanner: BluetoothLeScanner, val callback: ScanCallback, val generation: Long,
        val coveredMacs: Set<String>, val coversHrmUuid: Boolean, val context: Context, val sdkInt: Int
    )

    private val scanStateLock = Any()
    private val quotaLock = Any()
    private val scanTimestamps = ArrayDeque<Long>()
    private val subscribers = ArrayList<SubscriberEntry>()
    private val recentResults = LinkedHashMap<String, CachedAd>()
    private var activeScan: ActiveScan? = null
    private var scanGeneration = 0L
    private var nextTokenId = 0L
    private var pairedSessionActive = false
    private var pairedSessionTargets: List<TargetSpec> = emptyList()
    private var pairedSessionContext: Context? = null
    private var pairedSessionAdapter: BluetoothAdapter? = null

    @Volatile @VisibleForTesting internal var clockMsProvider: () -> Long = ::monotonicNowMs

    /** Pure-JVM 48-bit MAC validator (never calls unmocked `BluetoothAdapter.checkBluetoothAddress`). */
    @JvmStatic fun isValidBluetoothMac(address: String?): Boolean =
        address != null && BLUETOOTH_MAC_REGEX.matches(address.trim())

    /** Reserves one slot from the process-wide 4-in-30s scan quota (`quotaLock`, L5 leaf). */
    @JvmStatic @JvmOverloads fun tryAcquireQuotaSlot(nowMs: Long = clockMsProvider()): Long? = synchronized(quotaLock) {
        while (scanTimestamps.isNotEmpty() && nowMs - scanTimestamps.first() > SCAN_QUOTA_WINDOW_MS) {
            scanTimestamps.removeFirst()
        }
        if (scanTimestamps.size < MAX_SCANS_IN_WINDOW) nowMs.also { scanTimestamps.addLast(it) } else null
    }
    @JvmStatic fun rollbackQuotaSlot(timestampMs: Long) = synchronized(quotaLock) {
        scanTimestamps.lastIndexOf(timestampMs).takeIf { it >= 0 }?.let { scanTimestamps.removeAt(it) }; Unit
    }
    @VisibleForTesting @JvmStatic fun clearQuotaForTesting() {
        synchronized(quotaLock) { scanTimestamps.clear() }
        synchronized(scanStateLock) { recentResults.clear() }
    }
    @VisibleForTesting @JvmStatic fun getQuotaCountForTesting(): Int = synchronized(quotaLock) { scanTimestamps.size }
    @VisibleForTesting @JvmStatic fun addQuotaTimestampForTesting(timestampMs: Long) {
        val nowMs = clockMsProvider()
        val norm = if (nowMs < EPOCH_THRESHOLD_MS && timestampMs >= EPOCH_THRESHOLD_MS) {
            nowMs - (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
        } else timestampMs
        synchronized(quotaLock) { scanTimestamps.addLast(norm) }
    }
    @VisibleForTesting @JvmStatic fun resetForTesting() {
        val old = synchronized(scanStateLock) {
            clearPairedSessionLocked(); subscribers.clear(); recentResults.clear(); detachActiveScanLocked()
        }
        if (old != null) stopScanSafely(old)
        synchronized(quotaLock) { scanTimestamps.clear() }
        clockMsProvider = ::monotonicNowMs
    }
    @JvmStatic fun isOsScanning(): Boolean = synchronized(scanStateLock) { activeScan != null }
    @JvmStatic fun isPairedSessionActive(): Boolean = synchronized(scanStateLock) { pairedSessionActive }
    @JvmStatic
    fun hasActivePairedSessionCovering(macAddress: String?, polarId: String?, requireHrmUuid: Boolean): Boolean {
        val target = TargetSpec(macAddress, polarId, requireHrmUuid)
        return synchronized(scanStateLock) {
            if (!pairedSessionActive) false else {
                val (macs, hrm) = activeScan?.let { it.coveredMacs to it.coversHrmUuid }
                    ?: collectCoverage(pairedSessionTargets)
                isTargetCovered(target, macs, hrm)
            }
        }
    }

    /** Opens a shared paired-search session for eligible unconnected BLE devices (`0` scans if none). */
    @JvmStatic @JvmOverloads
    fun beginPairedSearchSessionForDevices(
        context: Context?, devices: Collection<MyRemoteDevice>, userSportType: BSportType?,
        searchOnlySportSpecific: Boolean, sdkInt: Int = Build.VERSION.SDK_INT,
        adapterOverride: BluetoothAdapter? = null
    ): Boolean {
        if (context == null) return false
        val targets = buildList {
            for (dev in devices) {
                val sportOk = !searchOnlySportSpecific || userSportType == null ||
                    userSportType == BSportType.UNKNOWN || dev.deviceType.sportType == BSportType.UNKNOWN ||
                    userSportType == dev.deviceType.sportType
                if (dev.isReceivingData || !sportOk) continue
                when {
                    dev is MyBTLEDevice -> add(TargetSpec(dev.address))
                    dev is PolarOnlineStreamingBridge && sdkInt >= Build.VERSION_CODES.TIRAMISU ->
                        add(TargetSpec(dev.getAddress(), dev.polarId, requireHrmServiceUuid = true))
                }
            }
        }
        return targets.isNotEmpty() && beginPairedSearchSession(context, targets, adapterOverride, sdkInt)
    }

    /** Opens a shared paired-search session covering [targets] with at most 1 OS `startScan()`. */
    @JvmStatic @JvmOverloads
    fun beginPairedSearchSession(
        context: Context, targets: List<TargetSpec>,
        adapterOverride: BluetoothAdapter? = null, sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        val (scan, ok) = commitAndStartScan(context, adapterOverride, targets, null, setSession = true, sdkInt = sdkInt)
        return ok && scan != null
    }
    @JvmStatic fun endPairedSearchSession() {
        val toStop = synchronized(scanStateLock) {
            clearPairedSessionLocked()
            if (subscribers.isEmpty()) detachActiveScanLocked() else null
        }
        if (toStop != null) stopScanSafely(toStop)
    }
    @JvmStatic fun suspendForNewDeviceDiscovery() {
        val toStop = synchronized(scanStateLock) { clearPairedSessionLocked(); detachActiveScanLocked() }
        if (toStop != null) stopScanSafely(toStop)
    }
    @JvmStatic fun onBluetoothAdapterOff() {
        val toStop = synchronized(scanStateLock) {
            clearPairedSessionLocked(); subscribers.clear(); recentResults.clear(); detachActiveScanLocked()
        }
        if (toStop != null) stopScanSafely(toStop)
    }

    /** Subscribes [subscriber] for [target] (cache replay, shared attach, or lazy/new scan). */
    @JvmStatic @JvmOverloads
    fun subscribe(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int = Build.VERSION.SDK_INT
    ): SubscriptionHandle {
        val hit = synchronized(scanStateLock) {
            pruneExpiredCacheLocked(clockMsProvider())
            recentResults.values.firstOrNull { subscriber.matches(it.result, it.mac, it.name) }?.let { ad ->
                ad to if (subscriber.stopUnderlyingScanOnMatch) detachActiveScanLocked() else null
            }
        }
        return if (hit != null) {
            hit.second?.let(::stopScanSafely)
            subscriber.onTargetMatched(hit.first.result, hit.first.mac, hit.first.name)
            SubscriptionHandle(SubscribeStatus.CACHE_HIT, null, null)
        } else tryAttachOrLaunchSubscriber(context, adapterOverride, target, subscriber, sdkInt)
    }
    @JvmStatic fun unsubscribe(token: SubscriptionToken?) {
        if (token == null) return
        val toStop = synchronized(scanStateLock) {
            subscribers.removeAll { it.token.id == token.id }
            if (subscribers.isEmpty() && !pairedSessionActive) detachActiveScanLocked() else null
        }
        if (toStop != null) stopScanSafely(toStop)
    }

    internal fun buildFiltersForTargets(targets: Collection<TargetSpec>): List<ScanFilter> {
        val filters = ArrayList<ScanFilter>(); val seenMacs = HashSet<String>(); var includeHrm = false
        for (t in targets) {
            normalizeValidMac(t.macAddress)?.takeIf { seenMacs.add(it) }?.let { mac ->
                try { filters.add(ScanFilter.Builder().setDeviceAddress(mac).build()) } catch (_: Throwable) { }
            }
            if (t.requireHrmServiceUuid && PolarOfflineCapabilityStore.isValidCanonicalPolarId(t.polarId)) {
                includeHrm = true
            }
        }
        if (includeHrm) {
            BluetoothConstants.getServiceUUID(DeviceType.HRM)?.let { uuid ->
                val f = try {
                    ScanFilter.Builder().setServiceUuid(ParcelUuid(uuid)).build()
                } catch (_: Throwable) { null }
                if (f != null) filters.add(f)
            }
        }
        return filters
    }

    private fun tryAttachOrLaunchSubscriber(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int
    ): SubscriptionHandle {
        val shared = synchronized(scanStateLock) {
            val cur = activeScan
            if (cur != null && isTargetCovered(target, cur.coveredMacs, cur.coversHrmUuid)) {
                val token = SubscriptionToken(++nextTokenId)
                subscribers.add(SubscriberEntry(token, target, subscriber))
                SubscriptionHandle(SubscribeStatus.STARTED_SHARED, token, cur.callback)
            } else null
        }
        if (shared != null) return shared
        val (merged, effCtx, effAdapter) = synchronized(scanStateLock) {
            val list = buildList {
                if (pairedSessionActive) addAll(pairedSessionTargets)
                subscribers.forEach { add(it.target) }; add(target)
            }
            Triple(list, pairedSessionContext ?: context, adapterOverride ?: pairedSessionAdapter)
        }
        val token = synchronized(scanStateLock) { SubscriptionToken(++nextTokenId) }
        val entry = SubscriberEntry(token, target, subscriber)
        val (scan, ok) = commitAndStartScan(effCtx, effAdapter, merged, entry, setSession = false, sdkInt = sdkInt)
        return if (ok && scan != null) SubscriptionHandle(SubscribeStatus.STARTED_NEW, token, scan.callback)
        else SubscriptionHandle(SubscribeStatus.UNAVAILABLE, null, null)
    }

    private fun commitAndStartScan(
        context: Context, adapterOverride: BluetoothAdapter?, targets: List<TargetSpec>,
        subscriberEntry: SubscriberEntry?, setSession: Boolean, sdkInt: Int
    ): Pair<ActiveScan?, Boolean> {
        val filters = buildFiltersForTargets(targets)
        val scanner = if (filters.isNotEmpty() && hasScanPermission(context, sdkInt)) {
            resolveScanner(context, adapterOverride)
        } else null
        val quotaTs = if (scanner != null) tryAcquireQuotaSlot() else null
        return if (scanner == null || quotaTs == null) null to false else {
            val (macs, hrm) = collectCoverage(targets)
            lateinit var scan: ActiveScan
            val prev = synchronized(scanStateLock) {
                if (setSession) {
                    pairedSessionActive = true; pairedSessionTargets = targets.toList()
                    pairedSessionContext = context; pairedSessionAdapter = adapterOverride
                }
                if (subscriberEntry != null) subscribers.add(subscriberEntry)
                val old = activeScan; val gen = ++scanGeneration
                scan = ActiveScan(scanner, createScanCallback(gen), gen, macs, hrm, context, sdkInt)
                activeScan = scan; old
            }
            if (prev != null) stopScanSafely(prev)
            scan to launchAndVerifyScan(scan, filters, quotaTs, subscriberEntry?.token, clearSessionOnFail = setSession)
        }
    }

    @SuppressLint("MissingPermission")
    private fun launchAndVerifyScan(
        scan: ActiveScan, filters: List<ScanFilter>, quotaTs: Long,
        tokenToRollback: SubscriptionToken?, clearSessionOnFail: Boolean
    ): Boolean {
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val started = try {
            scan.scanner.startScan(filters, settings, scan.callback); true
        } catch (e: RuntimeException) {
            logWarn("BLE startScan failed: ${e.message}")
            synchronized(scanStateLock) {
                if (tokenToRollback != null) subscribers.removeAll { it.token.id == tokenToRollback.id }
                if (clearSessionOnFail) clearPairedSessionLocked()
                if (activeScan === scan && scanGeneration == scan.generation) detachActiveScanLocked()
            }
            rollbackQuotaSlot(quotaTs); false
        }
        val leaked = started && synchronized(scanStateLock) {
            activeScan !== scan || scanGeneration != scan.generation
        }
        if (leaked) stopScanSafely(scan)
        return started && !leaked
    }

    private fun createScanCallback(myGen: Long): ScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            if (result != null) handleScanResult(myGen, result)
        }
        override fun onBatchScanResults(results: MutableList<ScanResult>?) {
            results?.forEach { handleScanResult(myGen, it) }
        }
        override fun onScanFailed(errorCode: Int) = handleScanFailed(myGen, errorCode)
    }

    private fun handleScanResult(myGen: Long, result: ScanResult) {
        val snap = synchronized(scanStateLock) { activeScan?.takeIf { it.generation == myGen } } ?: return
        BleAddressTypeStore.recordFromScanResult(snap.context, result, snap.sdkInt)
        val normMac = normalizeValidMac(try { result.device?.address } catch (_: Throwable) { null })
        val advName = extractAdvertisedName(snap.context, snap.sdkInt, result)
        val (matched, toStop) = synchronized(scanStateLock) {
            if (activeScan?.generation != myGen) emptyList<SubscriberEntry>() to null else {
                recordCacheLocked(result, normMac, advName, clockMsProvider())
                val hits = ArrayList<SubscriberEntry>()
                var stopForMatch = false
                val it = subscribers.iterator()
                while (it.hasNext()) {
                    val entry = it.next()
                    if (entry.subscriber.matches(result, normMac, advName)) {
                        hits.add(entry); it.remove()
                        if (entry.subscriber.stopUnderlyingScanOnMatch) stopForMatch = true
                    }
                }
                val stop = if (stopForMatch || (subscribers.isEmpty() && !pairedSessionActive)) {
                    detachActiveScanLocked()
                } else null
                hits to stop
            }
        }
        if (toStop != null) stopScanSafely(toStop)
        matched.forEach { it.subscriber.onTargetMatched(result, normMac, advName) }
    }

    private fun handleScanFailed(myGen: Long, errorCode: Int) {
        val drained = synchronized(scanStateLock) {
            if (activeScan?.generation == myGen) {
                detachActiveScanLocked(); subscribers.toList().also { subscribers.clear() }
            } else emptyList()
        }
        drained.forEach { it.subscriber.onScanFailed(errorCode) }
    }

    private fun detachActiveScanLocked(): ActiveScan? = activeScan?.also { activeScan = null; scanGeneration++ }
    private fun clearPairedSessionLocked() {
        pairedSessionActive = false; pairedSessionTargets = emptyList()
        pairedSessionContext = null; pairedSessionAdapter = null
    }
    private fun recordCacheLocked(result: ScanResult, normMac: String?, advName: String?, nowMs: Long) {
        pruneExpiredCacheLocked(nowMs)
        val key = normMac ?: advName ?: return
        recentResults.remove(key); recentResults[key] = CachedAd(result, normMac, advName, nowMs)
        while (recentResults.size > MAX_CACHED_RESULTS) recentResults.remove(recentResults.keys.firstOrNull() ?: break)
    }
    private fun pruneExpiredCacheLocked(nowMs: Long) {
        val it = recentResults.entries.iterator()
        while (it.hasNext()) if (nowMs - it.next().value.tsMs > CACHE_TTL_MS) it.remove()
    }
    private fun collectCoverage(targets: Collection<TargetSpec>): Pair<Set<String>, Boolean> {
        val macs = HashSet<String>(); var hasHrm = false
        for (t in targets) {
            normalizeValidMac(t.macAddress)?.let { macs.add(it) }
            if (t.requireHrmServiceUuid && PolarOfflineCapabilityStore.isValidCanonicalPolarId(t.polarId)) hasHrm = true
        }
        return macs to hasHrm
    }
    private fun isTargetCovered(target: TargetSpec, coveredMacs: Set<String>, coversHrm: Boolean): Boolean {
        val normMac = normalizeValidMac(target.macAddress)
        val macOk = normMac == null || normMac in coveredMacs
        return if (target.requireHrmServiceUuid) {
            (!PolarOfflineCapabilityStore.isValidCanonicalPolarId(target.polarId) || coversHrm) && macOk
        } else normMac != null && normMac in coveredMacs
    }
    @SuppressLint("MissingPermission")
    private fun extractAdvertisedName(context: Context, sdkInt: Int, result: ScanResult): String? {
        val rec = try { BleDisStringSanitizer.sanitize(result.scanRecord?.deviceName) } catch (_: Throwable) { null }
        return if (!rec.isNullOrBlank()) rec else if (BANALService.hasBluetoothConnectPermission(context, sdkInt)) {
            try { BleDisStringSanitizer.sanitize(result.device?.name) } catch (_: Throwable) { null }
        } else null
    }
    @SuppressLint("MissingPermission")
    private fun stopScanSafely(scan: ActiveScan) {
        if (!hasStopScanPermission(scan.context, scan.sdkInt)) return
        try { scan.scanner.stopScan(scan.callback) } catch (e: RuntimeException) { logWarn("stopScan: ${e.message}") }
    }
    private fun resolveScanner(context: Context, adapterOverride: BluetoothAdapter?): BluetoothLeScanner? = try {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        (adapterOverride ?: mgr?.adapter)?.takeIf { it.isEnabled }?.bluetoothLeScanner
    } catch (_: Throwable) { null }
    private fun hasScanPermission(context: Context, sdkInt: Int): Boolean =
        if (sdkInt >= Build.VERSION_CODES.S) isGranted(context, Manifest.permission.BLUETOOTH_SCAN)
        else isGranted(context, Manifest.permission.BLUETOOTH_ADMIN) &&
            isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    private fun hasStopScanPermission(context: Context, sdkInt: Int): Boolean = isGranted(
        context,
        if (sdkInt >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.BLUETOOTH_ADMIN
    )
    private fun isGranted(context: Context, perm: String): Boolean = try {
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }
    private fun normalizeValidMac(address: String?): String? =
        address?.trim()?.takeIf { BLUETOOTH_MAC_REGEX.matches(it) }?.uppercase(Locale.ROOT)
    private fun monotonicNowMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: Throwable) { System.currentTimeMillis() }
    private fun logWarn(msg: String) { try { Log.w(TAG, msg) } catch (_: Throwable) { } }
}
