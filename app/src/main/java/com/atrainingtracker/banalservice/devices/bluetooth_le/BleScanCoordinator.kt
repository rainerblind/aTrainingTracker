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
 * Shared BLE discovery coordinator & two-tier UID-wide 30s scan-quota governor across
 * `MyBTLEDevice`, `PolarSearchPreScanCoordinator`, `PolarOnlineStreamingBridge`,
 * `PolarOfflineGattCoordinator`, and `BTSearchForNewDevicesEngine` (`REQ-CON-070.1`, `REQ-CON-073`).
 * Lock DAG: `scanStateLock` (L4) -> `quotaLock` (L5 leaf); zero BLE Binder IPC or callbacks under locks.
 */
@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
object BleScanCoordinator {
    private const val TAG = "BleScanCoordinator"
    const val MAX_SCANS_IN_WINDOW = 4; const val INTERACTIVE_RESERVED_SLOTS = 1
    const val BACKGROUND_MAX_SCANS_IN_WINDOW = MAX_SCANS_IN_WINDOW - INTERACTIVE_RESERVED_SLOTS
    const val SCAN_QUOTA_WINDOW_MS = 30_000L; const val CACHE_TTL_MS = 20_000L
    const val BACKGROUND_INTERACTIVE_YIELD_MS = 1_000L
    const val SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES = 5; const val SCAN_FAILED_SCANNING_TOO_FREQUENTLY = 6
    const val PLATFORM_REJECTION_BASE_BACKOFF_MS = 5_000L; const val PLATFORM_REJECTION_MAX_BACKOFF_MS = 30_000L
    private const val MAX_CACHED_RESULTS = 64; private const val MAX_RECORDED_TIMESTAMPS = MAX_SCANS_IN_WINDOW + 2
    private const val MAX_REJECTION_STREAK = 4; private const val EPOCH_THRESHOLD_MS = 1_000_000_000_000L
    private val BLUETOOTH_MAC_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

    /** Priority tier for UID-wide 30s BLE scan quota allocation (`REQ-CON-073.1`). */
    enum class ScanPriority { BACKGROUND, INTERACTIVE }
    /** Opaque owner-scoped token guarding an active interactive discovery fence (`REQ-CON-073.1`). */
    class InteractiveDiscoveryToken internal constructor(internal val id: Long)
    /** Target filter specification for paired BLE scan coordination. */
    data class TargetSpec(
        val macAddress: String?, val polarId: String? = null, val requireHrmServiceUuid: Boolean = false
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
    enum class SubscribeStatus { STARTED_SHARED, STARTED_NEW, CACHE_HIT, THROTTLED, UNAVAILABLE }
    /** Handle returned by [subscribe]. */
    data class SubscriptionHandle(
        val status: SubscribeStatus, val token: SubscriptionToken?, val callbackForTesting: ScanCallback?
    )

    private class SubscriberEntry(
        val token: SubscriptionToken, val target: TargetSpec, val subscriber: ScanSubscriber,
        val context: Context, val adapterOverride: BluetoothAdapter?, val sdkInt: Int
    )
    private class CachedAd(val result: ScanResult, val mac: String?, val name: String?, val tsMs: Long)
    private class ActiveScan(
        val scanner: BluetoothLeScanner, val callback: ScanCallback, val generation: Long,
        val coveredMacs: Set<String>, val coversHrmUuid: Boolean, val context: Context, val sdkInt: Int
    )
    private data class ScanCommitOutcome(val status: SubscribeStatus, val scan: ActiveScan?)
    private data class ScanRequest(
        val context: Context, val adapterOverride: BluetoothAdapter?, val targets: List<TargetSpec>,
        val subscriberEntry: SubscriberEntry?, val setSession: Boolean, val sdkInt: Int
    )

    private val scanStateLock = Any(); private val quotaLock = Any()
    private val scanTimestamps = ArrayDeque<Long>(); private val interactiveDiscoveryTokens = LinkedHashSet<Long>()
    private var nextInteractiveTokenId = 0L; private var backgroundBackoffUntilMs = 0L
    private var platformRejectionStreak = 0; private var lastPlatformRejectionMs = 0L
    private val subscribers = ArrayList<SubscriberEntry>()
    private val recentResults = LinkedHashMap<String, CachedAd>(); private var activeScan: ActiveScan? = null
    private var scanGeneration = 0L; private var nextTokenId = 0L; private var pairedSessionActive = false
    private var pairedSessionTargets: List<TargetSpec> = emptyList()
    private var pairedSessionContext: Context? = null; private var pairedSessionAdapter: BluetoothAdapter? = null
    @Volatile @VisibleForTesting internal var clockMsProvider: () -> Long = ::monotonicNowMs
    @JvmStatic fun isValidBluetoothMac(address: String?): Boolean =
        address != null && BLUETOOTH_MAC_REGEX.matches(address.trim())
    @JvmStatic fun isQuotaRejectionError(errorCode: Int): Boolean =
        errorCode == ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ||
            errorCode == SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES || errorCode == SCAN_FAILED_SCANNING_TOO_FREQUENTLY
    @JvmStatic fun isInteractiveDiscoveryActive(): Boolean =
        synchronized(quotaLock) { interactiveDiscoveryTokens.isNotEmpty() }
    /** Reserves one slot from the UID-wide 30s scan quota (`BACKGROUND <= 3`, `INTERACTIVE <= 4`). */
    @JvmStatic @JvmOverloads
    fun tryAcquireQuotaSlot(
        nowMs: Long = clockMsProvider(), priority: ScanPriority = ScanPriority.INTERACTIVE
    ): Long? = synchronized(quotaLock) {
        pruneExpiredQuotaLocked(nowMs)
        when (priority) {
            ScanPriority.BACKGROUND ->
                if (interactiveDiscoveryTokens.isEmpty() && nowMs >= backgroundBackoffUntilMs &&
                    scanTimestamps.size < BACKGROUND_MAX_SCANS_IN_WINDOW
                ) nowMs.also { scanTimestamps.addLast(it) } else null
            ScanPriority.INTERACTIVE ->
                if (scanTimestamps.size < MAX_SCANS_IN_WINDOW) nowMs.also { scanTimestamps.addLast(it) } else null
        }
    }
    @JvmStatic @JvmOverloads
    fun recordExternalScanStart(nowMs: Long = clockMsProvider()): Long = synchronized(quotaLock) {
        pruneExpiredQuotaLocked(nowMs)
        while (scanTimestamps.size >= MAX_RECORDED_TIMESTAMPS) scanTimestamps.removeFirst()
        nowMs.also { scanTimestamps.addLast(it) }
    }
    @JvmStatic fun rollbackQuotaSlot(timestampMs: Long) = synchronized(quotaLock) {
        scanTimestamps.lastIndexOf(timestampMs).takeIf { it >= 0 }?.let { scanTimestamps.removeAt(it) }; Unit
    }
    /** Applies bounded exponential background cooldown (`5s -> 10s -> 20s -> 30s`) on rejection (`2/5/6`). */
    @JvmStatic @JvmOverloads
    fun recordPlatformScanRejection(errorCode: Int, nowMs: Long = clockMsProvider()): Boolean {
        if (!isQuotaRejectionError(errorCode)) return false
        synchronized(quotaLock) {
            if (lastPlatformRejectionMs > 0L && nowMs - lastPlatformRejectionMs > SCAN_QUOTA_WINDOW_MS) {
                platformRejectionStreak = 0
            }
            lastPlatformRejectionMs = nowMs
            platformRejectionStreak = (platformRejectionStreak + 1).coerceAtMost(MAX_REJECTION_STREAK)
            val delayMs = (PLATFORM_REJECTION_BASE_BACKOFF_MS shl (platformRejectionStreak - 1))
                .coerceAtMost(PLATFORM_REJECTION_MAX_BACKOFF_MS)
            backgroundBackoffUntilMs = maxOf(backgroundBackoffUntilMs, nowMs + delayMs)
        }
        return true
    }
    @JvmStatic fun clearPlatformRejectionBackoff() = synchronized(quotaLock) { resetBackoffLocked() }
    private fun resetBackoffLocked() {
        platformRejectionStreak = 0; backgroundBackoffUntilMs = 0L; lastPlatformRejectionMs = 0L
    }
    /** Computes exact ms until the next [priority] slot opens (`+ 1L` strict `>`, `index 1` at `size==4`). */
    @JvmStatic @JvmOverloads
    fun nextAvailableSlotDelayMs(
        priority: ScanPriority = ScanPriority.BACKGROUND, nowMs: Long = clockMsProvider()
    ): Long = synchronized(quotaLock) {
        pruneExpiredQuotaLocked(nowMs)
        val cap = if (priority == ScanPriority.INTERACTIVE) MAX_SCANS_IN_WINDOW else BACKGROUND_MAX_SCANS_IN_WINDOW
        val quotaRem = if (scanTimestamps.size < cap) 0L else {
            val releaseTs = scanTimestamps[scanTimestamps.size - cap]
            (SCAN_QUOTA_WINDOW_MS + 1L - (nowMs - releaseTs)).coerceAtLeast(1L)
        }
        if (priority == ScanPriority.INTERACTIVE) quotaRem else {
            val backoffRem = (backgroundBackoffUntilMs - nowMs).coerceAtLeast(0L)
            val fenceRem = if (interactiveDiscoveryTokens.isNotEmpty()) BACKGROUND_INTERACTIVE_YIELD_MS else 0L
            maxOf(quotaRem, backoffRem, fenceRem)
        }
    }

    @VisibleForTesting @JvmStatic fun clearQuotaForTesting() {
        synchronized(quotaLock) { scanTimestamps.clear(); resetBackoffLocked() }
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
        synchronized(scanStateLock) {
            synchronized(quotaLock) { scanTimestamps.clear(); interactiveDiscoveryTokens.clear(); resetBackoffLocked() }
            clearPairedSessionLocked(); subscribers.clear(); recentResults.clear(); detachActiveScanLocked()
        }?.let(::stopScanSafely)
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

    /** Opens (or coalesces into) a shared paired-search session covering [targets] with at most 1 OS `startScan()`. */
    @JvmStatic @JvmOverloads
    fun beginPairedSearchSession(
        context: Context, targets: List<TargetSpec>,
        adapterOverride: BluetoothAdapter? = null, sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        val outcome = commitAndStartScan(
            ScanRequest(context, adapterOverride, targets, null, setSession = true, sdkInt = sdkInt)
        )
        return outcome.scan != null &&
            (outcome.status == SubscribeStatus.STARTED_NEW || outcome.status == SubscribeStatus.STARTED_SHARED)
    }
    @JvmStatic fun endPairedSearchSession() {
        synchronized(scanStateLock) {
            clearPairedSessionLocked(); if (subscribers.isEmpty()) detachActiveScanLocked() else null
        }?.let(::stopScanSafely)
    }
    @JvmStatic fun beginInteractiveDiscovery(): InteractiveDiscoveryToken {
        val (token, toStop) = synchronized(scanStateLock) {
            val tok = synchronized(quotaLock) {
                InteractiveDiscoveryToken(++nextInteractiveTokenId).also { interactiveDiscoveryTokens.add(it.id) }
            }
            clearPairedSessionLocked(); tok to detachActiveScanLocked()
        }
        if (toStop != null) stopScanSafely(toStop)
        return token
    }
    @JvmStatic fun suspendForNewDeviceDiscovery() {
        synchronized(scanStateLock) { clearPairedSessionLocked(); detachActiveScanLocked() }?.let(::stopScanSafely)
    }
    @JvmStatic fun endInteractiveDiscovery(token: InteractiveDiscoveryToken?) {
        if (token == null) return
        val resumeReq = synchronized(scanStateLock) {
            val clearedAll = synchronized(quotaLock) {
                interactiveDiscoveryTokens.remove(token.id) && interactiveDiscoveryTokens.isEmpty()
            }
            if (clearedAll && activeScan == null && subscribers.isNotEmpty()) {
                val lead = subscribers.first()
                ScanRequest(lead.context, lead.adapterOverride, subscribers.map { it.target }, null, false, lead.sdkInt)
            } else null
        }
        if (resumeReq != null) commitAndStartScan(resumeReq)
    }
    @JvmStatic fun onBluetoothAdapterOff() {
        synchronized(scanStateLock) {
            synchronized(quotaLock) { interactiveDiscoveryTokens.clear(); resetBackoffLocked() }
            clearPairedSessionLocked(); subscribers.clear(); recentResults.clear(); detachActiveScanLocked()
        }?.let(::stopScanSafely)
    }

    @JvmStatic @JvmOverloads
    fun subscribe(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int = Build.VERSION.SDK_INT
    ): SubscriptionHandle {
        var fenced = false
        val hit = synchronized(scanStateLock) {
            fenced = synchronized(quotaLock) { interactiveDiscoveryTokens.isNotEmpty() }
            if (fenced) null else {
                pruneExpiredCacheLocked(clockMsProvider())
                recentResults.values.firstOrNull { subscriber.matches(it.result, it.mac, it.name) }?.let { ad ->
                    ad to if (subscriber.stopUnderlyingScanOnMatch) detachActiveScanLocked() else null
                }
            }
        }
        return when {
            fenced -> SubscriptionHandle(SubscribeStatus.THROTTLED, null, null)
            hit != null -> {
                hit.second?.let(::stopScanSafely)
                subscriber.onTargetMatched(hit.first.result, hit.first.mac, hit.first.name)
                SubscriptionHandle(SubscribeStatus.CACHE_HIT, null, null)
            }
            else -> tryAttachOrLaunchSubscriber(context, adapterOverride, target, subscriber, sdkInt)
        }
    }
    @JvmStatic fun unsubscribe(token: SubscriptionToken?) {
        if (token == null) return
        synchronized(scanStateLock) {
            subscribers.removeAll { it.token.id == token.id }
            if (subscribers.isEmpty() && !pairedSessionActive) detachActiveScanLocked() else null
        }?.let(::stopScanSafely)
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
        if (includeHrm) BluetoothConstants.getServiceUUID(DeviceType.HRM)?.let { uuid ->
            try { filters.add(ScanFilter.Builder().setServiceUuid(ParcelUuid(uuid)).build()) } catch (_: Throwable) { }
        }
        return filters
    }
    private fun tryAttachOrLaunchSubscriber(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int
    ): SubscriptionHandle = if (isInteractiveDiscoveryActive()) {
        SubscriptionHandle(SubscribeStatus.THROTTLED, null, null)
    } else {
        tryAttachSharedSubscriber(context, adapterOverride, target, subscriber, sdkInt)
            ?: launchSubscriberScan(context, adapterOverride, target, subscriber, sdkInt)
    }
    private fun tryAttachSharedSubscriber(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int
    ): SubscriptionHandle? = synchronized(scanStateLock) {
        val cur = activeScan
        val fenced = synchronized(quotaLock) { interactiveDiscoveryTokens.isNotEmpty() }
        if (!fenced && cur != null && isTargetCovered(target, cur.coveredMacs, cur.coversHrmUuid)) {
            val token = SubscriptionToken(++nextTokenId)
            subscribers.add(SubscriberEntry(token, target, subscriber, context, adapterOverride, sdkInt))
            SubscriptionHandle(SubscribeStatus.STARTED_SHARED, token, cur.callback)
        } else null
    }
    private fun launchSubscriberScan(
        context: Context, adapterOverride: BluetoothAdapter?, target: TargetSpec,
        subscriber: ScanSubscriber, sdkInt: Int
    ): SubscriptionHandle {
        val (merged, effCtx, effAdapter) = synchronized(scanStateLock) {
            val list = buildList {
                if (pairedSessionActive) addAll(pairedSessionTargets)
                subscribers.forEach { add(it.target) }; add(target)
            }
            Triple(list, pairedSessionContext ?: context, adapterOverride ?: pairedSessionAdapter)
        }
        val token = synchronized(scanStateLock) { SubscriptionToken(++nextTokenId) }
        val entry = SubscriberEntry(token, target, subscriber, effCtx, effAdapter, sdkInt)
        val outcome = commitAndStartScan(ScanRequest(effCtx, effAdapter, merged, entry, false, sdkInt))
        return if (outcome.status == SubscribeStatus.STARTED_NEW && outcome.scan != null) {
            SubscriptionHandle(SubscribeStatus.STARTED_NEW, token, outcome.scan.callback)
        } else {
            val fail = if (outcome.status == SubscribeStatus.THROTTLED) {
                SubscribeStatus.THROTTLED
            } else SubscribeStatus.UNAVAILABLE
            SubscriptionHandle(fail, null, null)
        }
    }

    private fun commitAndStartScan(req: ScanRequest): ScanCommitOutcome {
        val (reqMacs, reqHrm) = collectCoverage(req.targets)
        val coalesced = if (req.setSession && req.subscriberEntry == null) {
            tryCoalesceCoveringSession(req, reqMacs, reqHrm)
        } else null
        return if (coalesced != null) ScanCommitOutcome(SubscribeStatus.STARTED_SHARED, coalesced)
        else commitFreshBackgroundScan(req, reqMacs, reqHrm)
    }

    private fun commitFreshBackgroundScan(
        req: ScanRequest, reqMacs: Set<String>, reqHrm: Boolean
    ): ScanCommitOutcome {
        val filters = buildFiltersForTargets(req.targets)
        val permOk = filters.isNotEmpty() && hasScanPermission(req.context, req.sdkInt)
        val scanner = if (permOk) resolveScanner(req.context, req.adapterOverride) else null
        val quotaTs = if (scanner != null) tryAcquireQuotaSlot(priority = ScanPriority.BACKGROUND) else null
        return if (scanner == null || quotaTs == null) {
            val fail = if (permOk && (scanner != null || isInteractiveDiscoveryActive())) {
                SubscribeStatus.THROTTLED
            } else SubscribeStatus.UNAVAILABLE
            ScanCommitOutcome(fail, null)
        } else publishAndLaunchScan(req, reqMacs, reqHrm, scanner, filters, quotaTs)
    }

    @Suppress("LongParameterList")
    private fun publishAndLaunchScan(
        req: ScanRequest, reqMacs: Set<String>, reqHrm: Boolean,
        scanner: BluetoothLeScanner, filters: List<ScanFilter>, quotaTs: Long
    ): ScanCommitOutcome {
        var scan: ActiveScan? = null
        val prev = synchronized(scanStateLock) {
            val fenced = synchronized(quotaLock) { interactiveDiscoveryTokens.isNotEmpty() }
            val staleResume = !req.setSession && req.subscriberEntry == null &&
                (subscribers.isEmpty() || activeScan != null)
            if (fenced || staleResume) null else {
                if (req.setSession) {
                    pairedSessionActive = true; pairedSessionTargets = req.targets.toList()
                    pairedSessionContext = req.context; pairedSessionAdapter = req.adapterOverride
                }
                req.subscriberEntry?.let { subscribers.add(it) }
                val old = activeScan; val gen = ++scanGeneration
                ActiveScan(scanner, createScanCallback(gen), gen, reqMacs, reqHrm, req.context, req.sdkInt).also {
                    activeScan = it; scan = it
                }
                old
            }
        }
        val active = scan
        return if (active == null) {
            rollbackQuotaSlot(quotaTs); ScanCommitOutcome(SubscribeStatus.THROTTLED, null)
        } else {
            if (prev != null) stopScanSafely(prev)
            val status = launchAndVerifyScan(active, filters, quotaTs, req.subscriberEntry?.token, req.setSession)
            ScanCommitOutcome(status, if (status == SubscribeStatus.STARTED_NEW) active else null)
        }
    }

    private fun tryCoalesceCoveringSession(
        req: ScanRequest, reqMacs: Set<String>, reqHrm: Boolean
    ): ActiveScan? = synchronized(scanStateLock) {
        val cur = activeScan
        val fenced = synchronized(quotaLock) { interactiveDiscoveryTokens.isNotEmpty() }
        val nonEmpty = reqMacs.isNotEmpty() || reqHrm
        val coversAll = cur != null && cur.coveredMacs.containsAll(reqMacs) && (!reqHrm || cur.coversHrmUuid)
        if (!fenced && nonEmpty && coversAll) {
            pairedSessionActive = true; pairedSessionTargets = req.targets.toList()
            pairedSessionContext = req.context; pairedSessionAdapter = req.adapterOverride; cur
        } else null
    }

    @SuppressLint("MissingPermission")
    private fun launchAndVerifyScan(
        scan: ActiveScan, filters: List<ScanFilter>, quotaTs: Long,
        tokenToRollback: SubscriptionToken?, clearSessionOnFail: Boolean
    ): SubscribeStatus {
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
        return if (!started) SubscribeStatus.UNAVAILABLE else verifyLaunchedScan(scan, tokenToRollback)
    }

    private fun verifyLaunchedScan(scan: ActiveScan, tokenToRollback: SubscriptionToken?): SubscribeStatus {
        val (leaked, preempted) = synchronized(scanStateLock) {
            val isStale = activeScan !== scan || scanGeneration != scan.generation
            if (!isStale) false to false else {
                val stillWaiting = tokenToRollback != null &&
                    subscribers.removeAll { it.token.id == tokenToRollback.id }
                true to (stillWaiting || tokenToRollback == null)
            }
        }
        if (leaked) stopScanSafely(scan)
        return if (leaked && preempted) SubscribeStatus.THROTTLED else SubscribeStatus.STARTED_NEW
    }

    private fun createScanCallback(myGen: Long): ScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            result?.let { handleScanResult(myGen, it) }
        }
        override fun onBatchScanResults(results: MutableList<ScanResult>?) {
            results?.forEach { handleScanResult(myGen, it) }
        }
        override fun onScanFailed(errorCode: Int) = handleScanFailed(myGen, errorCode)
    }

    private fun handleScanResult(myGen: Long, result: ScanResult) {
        val snap = synchronized(scanStateLock) { activeScan?.takeIf { it.generation == myGen } } ?: return
        clearPlatformRejectionBackoff(); BleAddressTypeStore.recordFromScanResult(snap.context, result, snap.sdkInt)
        val normMac = normalizeValidMac(try { result.device?.address } catch (_: Throwable) { null })
        val advName = extractAdvertisedName(snap.context, snap.sdkInt, result)
        val (matched, toStop) = synchronized(scanStateLock) {
            if (activeScan?.generation != myGen) emptyList<SubscriberEntry>() to null else {
                recordCacheLocked(result, normMac, advName, clockMsProvider())
                val hits = ArrayList<SubscriberEntry>(); var stopForMatch = false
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
        recordPlatformScanRejection(errorCode)
        val drained = synchronized(scanStateLock) {
            if (activeScan?.generation == myGen) {
                detachActiveScanLocked(); subscribers.toList().also { subscribers.clear() }
            } else emptyList()
        }
        drained.forEach { it.subscriber.onScanFailed(errorCode) }
    }

    private fun pruneExpiredQuotaLocked(nowMs: Long) {
        while (scanTimestamps.isNotEmpty() && nowMs - scanTimestamps.first() > SCAN_QUOTA_WINDOW_MS) {
            scanTimestamps.removeFirst()
        }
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
    private fun monotonicNowMs(): Long =
        try { SystemClock.elapsedRealtime() } catch (_: Throwable) { System.currentTimeMillis() }
    private fun logWarn(msg: String) { try { Log.w(TAG, msg) } catch (_: Throwable) { } }
}
