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

package com.atrainingtracker.trainingtracker.monetization

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.LastActiveDateFormatter
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicelist.KeepExternalSensorDialogEvent
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Centralized manager responsible for external-sensor pairing quota reconciliation when an athlete
 * is on the Free Core tier with > [MAX_FREE_EXTERNAL_PAIRED_DEVICES] paired external BLE/ANT+ sensors
 * (REQ-SET-083, REQ-SET-084.5, REQ-SET-150, ATT-9931, ATT-10212).
 *
 * Internal smartphone sensors ([Protocol.SMARTPHONE]) are permanently free and strictly excluded
 * from quota counting, downgrade prompts, and non-destructive unpairing.
 */
class SensorQuotaReconciliationManager @JvmOverloads constructor(
    private val context: Context,
    private val devicesDBRepository: DeviceDataRepository = DeviceDataRepository.getInstance(
        context.applicationContext ?: context
    ),
    private val proFeatureManager: ProFeatureManager = ProFeatureManager.getInstance(context),
    private val isTrackingProvider: () -> Boolean = {
        try {
            TrainingApplication.isTracking()
        } catch (_: Exception) {
            false
        }
    },
    private val coroutineScope: CoroutineScope = defaultCoroutineScope(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    private val reconciliationMutex = Mutex()

    private val _keepExternalSensorDialogEvent = MutableStateFlow<KeepExternalSensorDialogEvent?>(null)
    val keepExternalSensorDialogEvent: StateFlow<KeepExternalSensorDialogEvent?> =
        _keepExternalSensorDialogEvent.asStateFlow()

    /**
     * Synchronous quota check gated on [ProFeatureManager.hydratedEffectiveTier]: schedules async
     * check and returns `false` while unhydrated (`null`), clears sheet when Pro (REQ-SET-150.1).
     */
    fun checkDowngradeReconciliation(): Boolean {
        if (isTrackingProvider()) return false
        val hydratedTier = proFeatureManager.hydratedEffectiveTier.value
        if (hydratedTier == null) {
            triggerDowngradeReconciliationCheck()
            return false
        }
        if (hydratedTier.isPro) {
            _keepExternalSensorDialogEvent.value = null
            return false
        }
        return emitReconciliationEventIfOverQuota()
    }

    /** Hydration-aware, off-Main downgrade check serialized via [reconciliationMutex] (REQ-SET-150.1, .2). */
    @Suppress("TooGenericExceptionCaught")
    suspend fun checkDowngradeReconciliationSuspended(): Boolean = withContext(ioDispatcher) {
        reconciliationMutex.withLock {
            try {
                if (isTrackingProvider()) return@withLock false
                if (proFeatureManager.awaitHydratedIsProActive()) {
                    _keepExternalSensorDialogEvent.value = null
                    return@withLock false
                }
                if (isTrackingProvider()) return@withLock false
                emitReconciliationEventIfOverQuota()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w(TAG, "Downgrade reconciliation check deferred: ${e.message}") }
                false
            }
        }
    }

    private fun emitReconciliationEventIfOverQuota(): Boolean {
        val pairedExternalDevices = devicesDBRepository.getPairedExternalDevices().filter { isExternalDevice(it) }
        if (pairedExternalDevices.size > MAX_FREE_EXTERNAL_PAIRED_DEVICES) {
            _keepExternalSensorDialogEvent.value = KeepExternalSensorDialogEvent(
                currentlyPairedDevices = pairedExternalDevices,
                defaultKeepDeviceIds = determineDefaultKeepDeviceIds(pairedExternalDevices)
            )
            return true
        }
        return false
    }

    /** Schedules [checkDowngradeReconciliationSuspended] asynchronously on [ioDispatcher] (REQ-SET-150.1). */
    fun triggerDowngradeReconciliationCheck(): Job = coroutineScope.launch(ioDispatcher) {
        checkDowngradeReconciliationSuspended()
    }

    /** Confirms external sensor selection on [ioDispatcher], skipping unpairing if Pro hydrated (REQ-SET-150.2). */
    @Suppress("TooGenericExceptionCaught")
    fun confirmKeepExternalSensor(selectedIds: Set<Long>) {
        val clampedIds = selectedIds.take(MAX_FREE_EXTERNAL_PAIRED_DEVICES).toSet()
        coroutineScope.launch(ioDispatcher) {
            reconciliationMutex.withLock {
                try {
                    if (!proFeatureManager.awaitHydratedIsProActive()) {
                        devicesDBRepository.reconcilePairedDevices(clampedIds)
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { Log.e(TAG, "Failed to reconcile confirmed external sensors", e) }
                } finally {
                    _keepExternalSensorDialogEvent.value = null
                }
            }
        }
    }

    /** Dismisses reconciliation sheet on [ioDispatcher], applying default keep ID iff non-Pro (REQ-SET-150.2). */
    @Suppress("TooGenericExceptionCaught")
    fun dismissKeepExternalSensor() {
        coroutineScope.launch(ioDispatcher) {
            reconciliationMutex.withLock {
                val event = _keepExternalSensorDialogEvent.value
                try {
                    if (event != null && !proFeatureManager.awaitHydratedIsProActive()) {
                        devicesDBRepository.reconcilePairedDevices(event.defaultKeepDeviceIds)
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { Log.e(TAG, "Failed to reconcile default external sensors on dismiss", e) }
                } finally {
                    _keepExternalSensorDialogEvent.value = null
                }
            }
        }
    }

    /**
     * Parses a device's [lastSeen] display string into epoch milliseconds for raw numeric sorting
     * (strictly conforming to coding standards Sec. 1.3 numeric primitive invariant).
     */
    fun parseLastSeenTimestamp(lastSeen: String?): Long {
        val trimmed = lastSeen?.trim()
        if (trimmed.isNullOrEmpty()) return 0L

        // 1. Canonical UTC ISO-8601, legacy DB ISO, and localized DateFormat.getDateTimeInstance()
        LastActiveDateFormatter.parseToEpochMillis(trimmed)?.let { return it }

        // 2. Extra legacy UTC ISO fractional format (explicit UTC timezone)
        try {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val date = sdf.parse(trimmed)
            if (date != null) return date.time
        } catch (_: Exception) {}

        // 3. Extra legacy local formats
        val localFallbackPatterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "dd.MM.yyyy HH:mm:ss",
            "dd/MM/yyyy HH:mm:ss",
            "MM/dd/yyyy HH:mm:ss"
        )
        for (pattern in localFallbackPatterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                }
                val date = sdf.parse(trimmed)
                if (date != null) return date.time
            } catch (_: Exception) {}
        }

        // 4. Raw epoch milliseconds representation
        trimmed.toLongOrNull()?.let { return it }

        return 0L
    }

    /**
     * Determines up to [MAX_FREE_EXTERNAL_PAIRED_DEVICES] default external sensor to keep on Free tier
     * downgrade (REQ-SET-084.5, ATT-9931): filters strictly to external BLE/ANT+ sensors and prioritizes
     * connected status first ([DeviceUiData.isConnected]), latest [parseLastSeenTimestamp] second,
     * and original list order third.
     */
    fun determineDefaultKeepDeviceIds(pairedDevices: List<DeviceUiData>): Set<Long> {
        val topExternal = pairedDevices
            .filter { isExternalDevice(it) }
            .sortedWith(
                compareByDescending<DeviceUiData> { it.isConnected }
                    .thenByDescending { parseLastSeenTimestamp(it.lastSeen) }
            )
            .firstOrNull()
        return if (topExternal != null) setOf(topExternal.id) else emptySet()
    }

    /**
     * Determines the recommended external sensor to unpair when pairing a 2nd external sensor
     * on Free tier (REQ-SET-084.2, ATT-9931): filters strictly to external BLE/ANT+ sensors and
     * prioritizes disconnected sensors first, oldest [parseLastSeenTimestamp] second, and original
     * list order third. Internal smartphone sensors are never recommended for unpairing.
     */
    fun determineRecommendedUnpairDeviceId(pairedDevices: List<DeviceUiData>): Long {
        val candidate = pairedDevices
            .filter { isExternalDevice(it) }
            .sortedWith(
                compareBy<DeviceUiData> { it.isConnected }
                    .thenBy { parseLastSeenTimestamp(it.lastSeen) }
            )
            .firstOrNull()
        return candidate?.id ?: -1L
    }

    companion object {
        private const val TAG = "SensorQuotaReconcilMgr"
        const val MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1

        private fun defaultCoroutineScope(): CoroutineScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
                runCatching { Log.e(TAG, "Unhandled SensorQuotaReconciliationManager coroutine error", throwable) }
            }
        )

        /**
         * Canonical external hardware sensor protocol allowlist (REQ-SET-083.1, ATT-9931).
         * Returns true strictly for [Protocol.BLUETOOTH_LE] and [Protocol.ANT_PLUS];
         * excludes [Protocol.SMARTPHONE], [Protocol.ALL], and null.
         */
        @JvmStatic
        fun isExternalProtocol(protocol: Protocol?): Boolean =
            protocol == Protocol.BLUETOOTH_LE || protocol == Protocol.ANT_PLUS

        /**
         * Returns true iff [device] is an external BLE/ANT+ hardware sensor subject to the Free quota.
         */
        @JvmStatic
        fun isExternalDevice(device: DeviceUiData): Boolean = isExternalProtocol(device.protocol)

        @Volatile
        private var INSTANCE: SensorQuotaReconciliationManager? = null

        @JvmStatic
        fun getInstance(context: Context): SensorQuotaReconciliationManager {
            return INSTANCE ?: synchronized(this) {
                val effectiveContext = context.applicationContext ?: context
                INSTANCE ?: SensorQuotaReconciliationManager(effectiveContext).also {
                    INSTANCE = it
                }
            }
        }

        @VisibleForTesting
        fun setInstanceForTesting(instance: SensorQuotaReconciliationManager?) {
            INSTANCE = instance
        }
    }
}
