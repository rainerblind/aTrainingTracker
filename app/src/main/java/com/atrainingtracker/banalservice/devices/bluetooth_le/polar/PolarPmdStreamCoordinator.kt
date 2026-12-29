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
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants
import com.polar.androidcommunications.api.ble.exceptions.BleControlPointCommandError
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdControlPointResponse
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdMeasurementType
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.model.PolarSensorSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * User-visible status warning emitted when a Polar PMD stream remains blocked by
 * `ERROR_ALREADY_IN_STATE` (e.g., background `fi.polar.polarflow` or stale sensor PMD state)
 * after bounded recovery retries are exhausted (`REQ-CON-053.3`).
 */
data class PolarPmdStreamWarning(
    val deviceId: Long,
    val deviceName: String,
    val polarId: String,
    val measurementType: PmdMeasurementType,
    val retryCount: Int
)

/**
 * Coordinates atomic single-flight stream slots (`HR`, `ACC`, `GYRO`, `PPI`), job-identity-safe
 * cleanup, bounded PMD `ERROR_ALREADY_IN_STATE` recovery (`stopStreaming` + backoff), and
 * session-deduplicated blocked-stream warning publication for [PolarOnlineStreamingBridge]
 * (`ATT-9161`, `REQ-CON-053`).
 */
@Suppress("TooGenericExceptionCaught")
class PolarPmdStreamCoordinator(
    private val scope: CoroutineScope,
    private val deviceId: Long,
    private val deviceNameProvider: () -> String,
    private val polarIdProvider: () -> String,
    private val macAddress: String,
    private val isConnectedProvider: () -> Boolean,
    private val isShutDownProvider: () -> Boolean,
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) {

    enum class StreamSlot { HR, ACC, GYRO, PPI }

    /** Separates active PMD collectors stopped for yield from cancelled renegotiations (`REQ-SET-148.1`). */
    data class YieldPauseResult(
        val activeSlotsStopped: Set<StreamSlot>,
        val cancelledRenegotiationSlots: Set<StreamSlot>
    )

    /** Single-flight cancellable one-shot timer with identity-safe cleanup (`REQ-SET-126`, `REQ-CON-054`). */
    class OneShotTimer(private val scope: CoroutineScope) {
        private val lock = Any()
        @Volatile private var job: Job? = null

        fun currentJob(): Job? = synchronized(lock) { job }

        fun schedule(delayMs: Long, shouldArm: () -> Boolean = { true }, onElapsed: () -> Unit) {
            var launched: Job? = null
            val previous = synchronized(lock) {
                val existing = job
                if (!shouldArm()) {
                    job = null
                } else {
                    val created = scope.launch(start = CoroutineStart.LAZY) {
                        val myJob = coroutineContext[Job]
                        try {
                            delay(delayMs)
                            val isActiveOwner = synchronized(lock) {
                                if (myJob === job) {
                                    job = null
                                    true
                                } else {
                                    false
                                }
                            }
                            if (isActiveOwner) {
                                onElapsed()
                            }
                        } finally {
                            synchronized(lock) { if (myJob === job) job = null }
                        }
                    }
                    job = created
                    launched = created
                }
                existing
            }
            previous?.cancel()
            launched?.start()
        }

        /** Atomically cancels any pending timer and returns `true` if a timer job was cleared. */
        fun cancelAndReportActive(onLockedCancel: () -> Unit = {}): Boolean {
            val previous = synchronized(lock) {
                val existing = job
                job = null
                onLockedCancel()
                existing
            }
            previous?.cancel()
            return previous != null
        }

        fun cancel(onLockedCancel: () -> Unit = {}) {
            cancelAndReportActive(onLockedCancel)
        }
    }

    /**
     * Single-flight cancellable delayed restart with Dekker-linearizable offline-GATT-yield
     * deferral (`ATT-9739`, `REQ-HRV-053.1`, `REQ-HRV-053.2`).
     *
     * Lock ordering: `gattActionLock -> OneShotTimer.lock -> offlineYieldLock` (strictly acyclic).
     */
    class YieldAwareDelayedRestart(scope: CoroutineScope) {
        private val timer = OneShotTimer(scope)
        private val resumeAfterYield = AtomicBoolean(false)

        fun currentJob(): Job? = timer.currentJob()

        fun isDeferredForYield(): Boolean = resumeAfterYield.get()

        fun schedule(
            delayMs: Long,
            isEligible: () -> Boolean,
            isYielded: () -> Boolean,
            onRestart: () -> Unit
        ) {
            if (!isEligible()) {
                cancel()
                return
            }
            resumeAfterYield.set(false)
            repeat(MAX_YIELD_DEKKER_ATTEMPTS) {
                timer.schedule(
                    delayMs = delayMs,
                    shouldArm = {
                        when {
                            !isEligible() -> {
                                resumeAfterYield.set(false)
                                false
                            }
                            isYielded() -> {
                                resumeAfterYield.set(true)
                                false
                            }
                            else -> true
                        }
                    },
                    onElapsed = { runRestart(isEligible, isYielded, onRestart) }
                )
                if (isYielded() && timer.cancelAndReportActive() && isEligible()) {
                    resumeAfterYield.set(true)
                }
                if (resumeAfterYield.get() && !isYielded()) {
                    if (resumeAfterYield.compareAndSet(true, false)) {
                        if (!isEligible()) return
                        return@repeat
                    }
                }
                return
            }
        }

        fun pauseForYield() {
            if (timer.cancelAndReportActive()) {
                resumeAfterYield.set(true)
            }
        }

        fun resumeAfterYield(
            isEligible: () -> Boolean,
            isYielded: () -> Boolean,
            onRestart: () -> Unit
        ) {
            if (!resumeAfterYield.getAndSet(false)) return
            runRestart(isEligible, isYielded, onRestart)
        }

        fun cancel() {
            resumeAfterYield.set(false)
            timer.cancel()
        }

        private fun runRestart(
            isEligible: () -> Boolean,
            isYielded: () -> Boolean,
            onRestart: () -> Unit
        ) {
            repeat(MAX_YIELD_DEKKER_ATTEMPTS) {
                if (!isEligible()) {
                    resumeAfterYield.set(false)
                    return
                }
                if (isYielded()) {
                    resumeAfterYield.set(true)
                    if (isYielded()) return
                    if (!resumeAfterYield.compareAndSet(true, false)) return
                    return@repeat
                }
                onRestart()
                return
            }
        }
    }

    companion object {
        private const val TAG = "PolarOnlineImuBridge"
        private const val MAX_CAUSE_DEPTH = 6
        private const val MAX_YIELD_DEKKER_ATTEMPTS = 3
        const val MAX_ALREADY_IN_STATE_RETRIES = 3
        /** Bounded drop-oldest flow buffer capacity for Polar BLE streams (`REQ-STB-023.3`). */
        const val PMD_STREAM_BUFFER_CAPACITY = 64
        const val H10_DEFAULT_ACC_HZ = 100
        const val H10_FALLBACK_ACC_HZ = 50
        const val H10_HIGH_RATE_ACC_HZ = 200
        const val VERITY_IMU_HZ = 52
        val RETRY_BACKOFF_MS: LongArray = longArrayOf(500L, 1_000L, 2_000L)

        /**
         * Computes the desired Polar PMD `ACC` sample rate against device-advertised
         * [availableRates] (`REQ-SET-122.1`). Returns `null` when no preferred rate is advertised.
         */
        fun computeDesiredAccRateHz(
            availableRates: Set<Int>,
            isVeritySense: Boolean,
            highRateRunningDynamicsActive: Boolean
        ): Int? = when {
            isVeritySense -> VERITY_IMU_HZ
            highRateRunningDynamicsActive && availableRates.contains(H10_HIGH_RATE_ACC_HZ) -> H10_HIGH_RATE_ACC_HZ
            availableRates.contains(H10_DEFAULT_ACC_HZ) -> H10_DEFAULT_ACC_HZ
            availableRates.contains(H10_FALLBACK_ACC_HZ) -> H10_FALLBACK_ACC_HZ
            else -> null
        }

        /**
         * Builds a [PolarSensorSetting] pinned to [desiredRate] with maximum supported range/resolution,
         * falling back to `available.maxSettings()` when [desiredRate] is `null` or settings are empty.
         */
        fun buildSettingWithRate(
            available: PolarSensorSetting,
            desiredRate: Int?
        ): PolarSensorSetting {
            if (desiredRate == null) {
                return available.maxSettings()
            }
            val selected = mutableMapOf<PolarSensorSetting.SettingType, Int>()
            available.settings.forEach { (type, values) ->
                if (values.isNotEmpty()) {
                    selected[type] = if (type == PolarSensorSetting.SettingType.SAMPLE_RATE) {
                        desiredRate
                    } else {
                        values.max()
                    }
                }
            }
            return if (selected.isEmpty()) available.maxSettings() else PolarSensorSetting(selected)
        }

        /** Queries advertised ACC settings and picks the optimal sample rate + max range/resolution. */
        suspend fun resolveAccSetting(
            api: PolarBleApi,
            sessionId: String,
            isVeritySense: Boolean,
            highRateRunningDynamicsActive: Boolean
        ): Pair<PolarSensorSetting, Set<Int>> {
            val available = api.requestStreamSettings(sessionId, PolarBleApi.PolarDeviceDataType.ACC)
            val rates = available.settings[PolarSensorSetting.SettingType.SAMPLE_RATE].orEmpty()
            val desiredRate = computeDesiredAccRateHz(rates, isVeritySense, highRateRunningDynamicsActive)
            return buildSettingWithRate(available, desiredRate) to rates
        }

        /** Queries advertised GYRO settings and pins Verity Sense to [VERITY_IMU_HZ] when advertised. */
        suspend fun resolveGyroSetting(api: PolarBleApi, sessionId: String): PolarSensorSetting {
            val available = api.requestStreamSettings(sessionId, PolarBleApi.PolarDeviceDataType.GYRO)
            val rates = available.settings[PolarSensorSetting.SettingType.SAMPLE_RATE].orEmpty()
            val desiredRate = if (rates.contains(VERITY_IMU_HZ)) VERITY_IMU_HZ else null
            return buildSettingWithRate(available, desiredRate)
        }

        /** Best-effort quiet PMD teardown for one or more [types] (never throws). */
        fun stopPmdStreamsQuietly(api: PolarBleApi, sessionId: String, vararg types: PmdMeasurementType) {
            for (type in types) {
                runCatching { api.stopStreaming(sessionId, type) }
            }
        }

        /** Maps PMD [StreamSlot]s (`ACC`/`GYRO`/`PPI`) to Polar SDK [PmdMeasurementType] values (`REQ-SET-148.1`). */
        fun toPmdTypes(slots: Set<StreamSlot>): List<PmdMeasurementType> = slots.mapNotNull {
            when (it) {
                StreamSlot.ACC -> PmdMeasurementType.ACC
                StreamSlot.GYRO -> PmdMeasurementType.GYRO
                StreamSlot.PPI -> PmdMeasurementType.PPI
                StreamSlot.HR -> null
            }
        }

        /** Best-effort quiet PMD teardown strictly for [result].activeSlotsStopped (`REQ-SET-148.1`). */
        fun stopPausedPmdStreamsQuietly(api: PolarBleApi?, sessionId: String, result: YieldPauseResult) {
            if (api == null || result.activeSlotsStopped.isEmpty()) return
            for (type in toPmdTypes(result.activeSlotsStopped)) {
                runCatching { api.stopStreaming(sessionId, type) }
            }
        }

        /** Persists DIS model/serial/firmware characteristics and returns `true` only when model metadata updated. */
        fun recordDisCharacteristic(context: Context, macAddress: String, key: String, value: String): Boolean {
            val lowerKey = BleDisStringSanitizer.sanitize(key)?.lowercase(Locale.ROOT) ?: return false
            val trimmedValue = BleDisStringSanitizer.sanitize(value) ?: return false
            return when {
                lowerKey == BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER.toString() ||
                    lowerKey.contains("2a24") || lowerKey.contains("model") -> {
                    PolarOfflineCapabilityStore.recordDisMetadata(
                        context = context,
                        macAddress = macAddress,
                        modelNumber = trimmedValue,
                        confirmedPolarService = true
                    )
                    true
                }
                lowerKey == BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER.toString() ||
                    lowerKey.contains("2a25") || lowerKey.contains("serial") -> {
                    if (PolarOfflineCapabilityStore.isValidCanonicalPolarId(trimmedValue)) {
                        PolarOfflineCapabilityStore.recordDisMetadata(context, macAddress, serialNumber = trimmedValue)
                    }
                    false
                }
                lowerKey == BluetoothConstants.UUID_CHARACTERISTIC_FIRMWARE_REVISION.toString() ||
                    lowerKey.contains("2a26") || lowerKey.contains("firmware") -> {
                    PolarOfflineCapabilityStore.recordDisMetadata(
                        context = context,
                        macAddress = macAddress,
                        firmwareVersion = trimmedValue
                    )
                    false
                }
                else -> false
            }
        }

        private val _streamWarning = MutableStateFlow<PolarPmdStreamWarning?>(null)
        val streamWarning: StateFlow<PolarPmdStreamWarning?> = _streamWarning.asStateFlow()

        /**
         * Clears the active PMD blocked-stream warning. When [polarId] is non-null, clears only if
         * owned by [polarId] so multi-device sessions cannot clobber a sibling sensor's warning.
         */
        fun consumeStreamWarning(polarId: String? = null) {
            if (polarId == null) {
                _streamWarning.value = null
            } else {
                _streamWarning.update { current ->
                    if (current?.polarId?.equals(polarId, ignoreCase = true) == true) null else current
                }
            }
        }

        @VisibleForTesting
        fun resetWarningsForTesting() {
            _streamWarning.value = null
        }

        /**
         * Returns `true` when [throwable] (or its cause chain) represents a Polar PMD
         * `ERROR_ALREADY_IN_STATE` control-point failure (`REQ-CON-053.2`).
         */
        fun isPmdAlreadyInStateError(throwable: Throwable): Boolean {
            var cursor: Throwable? = throwable
            var depth = 0
            while (cursor != null && depth < MAX_CAUSE_DEPTH) {
                if (cursor is BleControlPointCommandError &&
                    cursor.error == PmdControlPointResponse.PmdControlPointResponseCode.ERROR_ALREADY_IN_STATE
                ) {
                    return true
                }
                if (cursor.message?.contains("ERROR_ALREADY_IN_STATE", ignoreCase = true) == true) {
                    return true
                }
                cursor = cursor.cause
                depth++
            }
            return false
        }
    }

    private class SlotState {
        val active = AtomicBoolean(false)

        @Volatile
        var job: Job? = null

        val renegotiating = AtomicBoolean(false)

        @Volatile
        var renegotiateJob: Job? = null
    }

    private val slotLock = Any()
    private val slots: Map<StreamSlot, SlotState> = StreamSlot.entries.associateWith { SlotState() }
    private val deferredForYieldSlots = mutableSetOf<StreamSlot>()
    private val warningEmittedForSession = AtomicBoolean(false)

    /**
     * Atomically claims [slot] and starts a lazy coroutine running [block] (`REQ-CON-053.1`).
     */
    fun launchStream(
        slot: StreamSlot,
        preAcquire: (() -> Boolean)? = null,
        onFinalCleanup: (() -> Unit)? = null,
        block: suspend () -> Unit
    ): Boolean = launchYieldAwarePmdStream(slot, isYielded = null, preAcquire, onFinalCleanup, block)

    /**
     * Cancels a single active stream [slot] atomically and clears its ownership under [slotLock]
     * so a silent-HR watchdog can cleanly re-subscribe [StreamSlot.HR] without disturbing sibling
     * PMD streams (`ATT-9155`, `REQ-CON-054.3`).
     */
    fun cancelSlot(slot: StreamSlot) {
        val jobToCancel = synchronized(slotLock) {
            val state = slots.getValue(slot)
            val current = state.job
            state.job = null
            state.active.set(false)
            current
        }
        jobToCancel?.cancel()
    }

    /**
     * Atomically schedules a single-flight, non-reentrant renegotiation of [slot] on a sibling
     * [scope] coroutine (`REQ-SET-122.2`).
     *
     * Cancels the active [slot] collector and executes [onOldSlotCancelled] under [slotLock]
     * (ensuring `ACC_OWNER_ONLINE` release since clearing `state.job` bypasses `launchStream`'s
     * `onFinalCleanup`), invokes [stopStreaming], runs [beforeRelaunch], and atomically verifies
     * `state.renegotiateJob === myJob && isAllowedToRelaunch()`, clears renegotiation ownership,
     * and invokes [relaunch] under [slotLock] to eliminate any TOCTOU window with concurrent
     * teardown or offline yield. Invokes [onAborted] outside [slotLock] if the renegotiation exits
     * without relaunching.
     */
    fun renegotiateSlot(
        slot: StreamSlot,
        isAllowedToRelaunch: () -> Boolean = { !isShutDownProvider() && isConnectedProvider() },
        onOldSlotCancelled: () -> Unit = {},
        stopStreaming: () -> Unit,
        beforeRelaunch: () -> Unit = {},
        onAborted: () -> Unit = {},
        relaunch: () -> Unit
    ): Boolean {
        val state = slots.getValue(slot)
        val launchedJob = synchronized(slotLock) {
            if (!isAllowedToRelaunch() || !state.renegotiating.compareAndSet(false, true)) {
                return false
            }
            scope.launch(start = CoroutineStart.LAZY) {
                val myJob = coroutineContext[Job]
                var relaunched = false
                try {
                    val oldJob = synchronized(slotLock) {
                        if (state.renegotiateJob !== myJob) {
                            return@launch
                        }
                        val current = state.job
                        state.job = null
                        state.active.set(false)
                        onOldSlotCancelled()
                        current
                    }
                    oldJob?.cancel()
                    if (!isAllowedToRelaunch()) {
                        return@launch
                    }
                    runCatching { stopStreaming() }.onFailure { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "stopStreaming(${slot.name}) failed during renegotiation on ${polarIdProvider()}: ${err.message}")
                    }
                    if (!isAllowedToRelaunch()) {
                        return@launch
                    }
                    beforeRelaunch()
                    synchronized(slotLock) {
                        if (state.renegotiateJob === myJob) {
                            state.renegotiateJob = null
                            state.renegotiating.set(false)
                            if (isAllowedToRelaunch()) {
                                relaunch()
                                relaunched = true
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to renegotiate ${slot.name} stream on ${polarIdProvider()}: ${t.message}")
                } finally {
                    synchronized(slotLock) {
                        if (state.renegotiateJob === myJob) {
                            state.renegotiateJob = null
                            state.renegotiating.set(false)
                        }
                    }
                    if (!relaunched) {
                        onAborted()
                    }
                    onRenegotiationFinallyForTesting?.invoke(slot)
                }
            }.also { state.renegotiateJob = it }
        }
        launchedJob.start()
        return true
    }

    /**
     * Atomically cancels all in-flight slot renegotiations so delayed restarts cannot fire after
     * disconnect, shutdown, or offline PFTP GATT yield (`REQ-SET-122.2`).
     *
     * @return set of [StreamSlot]s that had an active renegotiation cancelled.
     */
    fun cancelAllRenegotiations(): Set<StreamSlot> {
        val cancelledSlots = mutableSetOf<StreamSlot>()
        val jobsToCancel = synchronized(slotLock) {
            slots.entries.mapNotNull { (slot, state) ->
                val current = state.renegotiateJob
                state.renegotiateJob = null
                state.renegotiating.set(false)
                if (current != null) {
                    cancelledSlots.add(slot)
                }
                current
            }
        }
        jobsToCancel.forEach { it.cancel() }
        return cancelledSlots
    }

    private fun canAcquireSlotLocked(
        slot: StreamSlot, state: SlotState, isYielded: (() -> Boolean)?, preAcquire: (() -> Boolean)?
    ): Boolean = when {
        isShutDownProvider() || state.active.get() -> false
        isYielded != null && isYielded() -> { deferredForYieldSlots.add(slot); false }
        else -> preAcquire?.invoke() != false
    }

    private fun shouldDeferOnExitLocked(isYielded: (() -> Boolean)?): Boolean =
        isYielded != null && !isShutDownProvider() && isConnectedProvider() && isYielded()

    /**
     * Atomically launches a PMD [slot] guarded against active offline GATT yield (`REQ-SET-148.1`),
     * recording yield deferrals under `slotLock (L3) -> offlineYieldLock (L4) -> aliasLock (L5)`.
     */
    fun launchYieldAwarePmdStream(
        slot: StreamSlot,
        isYielded: (() -> Boolean)?,
        preAcquire: (() -> Boolean)? = null,
        onFinalCleanup: (() -> Unit)? = null,
        block: suspend () -> Unit
    ): Boolean {
        val state = slots.getValue(slot)
        val launchedJob = synchronized(slotLock) {
            if (!canAcquireSlotLocked(slot, state, isYielded, preAcquire)) null
            else {
                if (isYielded != null) deferredForYieldSlots.remove(slot)
                state.active.set(true)
                scope.launch(start = CoroutineStart.LAZY) {
                    val myJob = coroutineContext[Job]
                    try { block() } catch (ce: CancellationException) { throw ce
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to start/collect ${slot.name} stream on ${polarIdProvider()}: ${t.message}")
                    } finally { finishSlotLocked(slot, state, myJob, isYielded, onFinalCleanup) }
                }.also { state.job = it }
            }
        }
        launchedJob?.start()
        return launchedJob != null
    }

    private fun finishSlotLocked(
        slot: StreamSlot, state: SlotState, myJob: Job?, isYielded: (() -> Boolean)?, onFinalCleanup: (() -> Unit)?
    ) {
        synchronized(slotLock) {
            if (state.job === myJob) {
                if (shouldDeferOnExitLocked(isYielded)) deferredForYieldSlots.add(slot)
                try { onFinalCleanup?.invoke() } finally { state.job = null; state.active.set(false) }
            }
        }
    }

    /**
     * Atomically cancels active collectors and in-flight renegotiations for [targetSlots] during an
     * offline GATT yield, additively recording cleared slots while separating active collectors from
     * already-stopping renegotiations (`REQ-SET-148.1`).
     */
    fun pausePmdSlotsForYield(
        vararg targetSlots: StreamSlot,
        onCancelledUnderLock: (Set<StreamSlot>) -> Unit = {}
    ): YieldPauseResult {
        val activeStopped = mutableSetOf<StreamSlot>()
        val cancelledRenegs = mutableSetOf<StreamSlot>()
        val jobsToCancel = synchronized(slotLock) {
            val snapshot = mutableListOf<Job>()
            for (slot in targetSlots) {
                val state = slots.getValue(slot)
                val activeJob = state.job
                val wasActive = activeJob != null || state.active.get()
                if (wasActive) {
                    activeJob?.let(snapshot::add); state.job = null; state.active.set(false); activeStopped.add(slot)
                }
                val renegJob = state.renegotiateJob
                val wasReneg = renegJob != null || state.renegotiating.get()
                if (wasReneg) {
                    renegJob?.let(snapshot::add); state.renegotiateJob = null; state.renegotiating.set(false)
                    if (!wasActive) cancelledRenegs.add(slot)
                }
            }
            val allCleared = activeStopped + cancelledRenegs
            if (allCleared.isNotEmpty()) {
                deferredForYieldSlots.addAll(allCleared)
                onCancelledUnderLock(allCleared)
            }
            snapshot
        }
        jobsToCancel.forEach { it.cancel() }
        return YieldPauseResult(activeStopped, cancelledRenegs)
    }

    fun markDeferredForYield(slot: StreamSlot) { synchronized(slotLock) { deferredForYieldSlots.add(slot) } }

    fun consumeDeferredForYield(): Set<StreamSlot> = synchronized(slotLock) {
        if (deferredForYieldSlots.isEmpty()) emptySet()
        else deferredForYieldSlots.toSet().also { deferredForYieldSlots.clear() }
    }

    fun clearDeferredForYield(slot: StreamSlot? = null) {
        synchronized(slotLock) {
            if (slot == null) deferredForYieldSlots.clear() else deferredForYieldSlots.remove(slot)
        }
    }

    @VisibleForTesting
    fun getDeferredForYieldSlotsForTesting(): Set<StreamSlot> = synchronized(slotLock) { deferredForYieldSlots.toSet() }

    /**
     * Cancels all active stream jobs and in-flight renegotiations atomically, clears slot ownership
     * and executes [onStreamsCancelled] under [slotLock] so no concurrent launch can re-acquire
     * channels before cleanup completes, then cancels the snapshotted jobs outside [slotLock].
     */
    fun cancelAllStreams(onStreamsCancelled: () -> Unit = {}) {
        val jobsToCancel = synchronized(slotLock) {
            val snapshot = mutableListOf<Job>()
            for (state in slots.values) {
                state.renegotiateJob?.let(snapshot::add)
                state.renegotiateJob = null
                state.renegotiating.set(false)
                state.job?.let(snapshot::add)
                state.job = null
                state.active.set(false)
            }
            onStreamsCancelled()
            snapshot
        }
        jobsToCancel.forEach { it.cancel() }
    }

    fun isActive(slot: StreamSlot): Boolean = slots.getValue(slot).active.get()

    fun isJobActive(slot: StreamSlot): Boolean = slots.getValue(slot).job?.isActive == true

    fun isRenegotiating(slot: StreamSlot): Boolean = slots.getValue(slot).renegotiating.get()

    @Volatile
    @androidx.annotation.VisibleForTesting
    internal var onRenegotiationFinallyForTesting: ((StreamSlot) -> Unit)? = null

    /**
     * Resets per-connect-cycle warning deduplication and clears any active global warning owned by
     * one of [ownedIds] (`REQ-CON-053.3`).
     */
    fun resetSessionWarningState(vararg ownedIds: String?) {
        warningEmittedForSession.set(false)
        for (id in ownedIds) {
            if (!id.isNullOrBlank()) {
                consumeStreamWarning(id)
            }
        }
    }

    /**
     * Collects [flow] with explicit bounded [BufferOverflow.DROP_OLDEST] backpressure so bursty
     * Polar BLE notifications never stall GATT dispatch or grow unboundedly (`REQ-STB-023.3`).
     */
    suspend fun <T> collectBounded(
        flow: Flow<T>,
        capacity: Int = PMD_STREAM_BUFFER_CAPACITY,
        onSample: (T) -> Unit
    ) {
        val terminalFailure = AtomicReference<Throwable?>(null)
        flow
            .catch { err -> terminalFailure.set(err) }
            .buffer(capacity = capacity, onBufferOverflow = BufferOverflow.DROP_OLDEST)
            .collect { sample -> onSample(sample) }
        terminalFailure.get()?.let { throw it }
    }

    private fun isSessionLive(): Boolean = !isShutDownProvider() && isConnectedProvider()

    private fun canContinueRecovery(shouldContinue: () -> Boolean, isOfflineYielded: () -> Boolean): Boolean =
        isSessionLive() && shouldContinue() && !isOfflineYielded()

    private fun stopStreamingQuietly(
        pmdType: PmdMeasurementType, sessionId: String, reason: String, stopStreaming: () -> Unit
    ) {
        runCatching { stopStreaming() }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.w(TAG, "stopStreaming(${pmdType.name}) failed on $sessionId during $reason: ${err.message}")
        }
    }

    private fun isNonRecoverableError(
        pmdType: PmdMeasurementType, sessionId: String, streamError: Throwable?
    ): Boolean {
        val nonAlreadyInState = streamError != null && !isPmdAlreadyInStateError(streamError)
        if (nonAlreadyInState) Log.w(TAG, "${pmdType.name} stream error on $sessionId: ${streamError.message}")
        return streamError == null || nonAlreadyInState || !isSessionLive()
    }

    private fun emitAlreadyInStateWarning(pmdType: PmdMeasurementType, sessionId: String) {
        val resolvedPolarId = polarIdProvider()
        Log.w(
            TAG,
            "PMD ERROR_ALREADY_IN_STATE recovery exhausted ($MAX_ALREADY_IN_STATE_RETRIES retries) " +
                "on ${pmdType.name} (polarId=$resolvedPolarId, sessionId=$sessionId, mac=$macAddress). " +
                "PMD channel likely held by another app (e.g. fi.polar.polarflow) or stale sensor state."
        )
        if (warningEmittedForSession.compareAndSet(false, true)) {
            _streamWarning.value = PolarPmdStreamWarning(
                deviceId = deviceId, deviceName = deviceNameProvider(),
                polarId = resolvedPolarId, measurementType = pmdType, retryCount = MAX_ALREADY_IN_STATE_RETRIES
            )
        }
    }

    private suspend fun <T> collectStreamOrError(
        streamFactory: () -> Flow<T>, onSample: (T) -> Unit
    ): Throwable? = try {
        collectBounded(streamFactory(), onSample = onSample)
        null
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        t
    }

    /**
     * Collects a Polar PMD stream with bounded `ERROR_ALREADY_IN_STATE` recovery (`REQ-CON-053.2`, `.3`).
     * When [isOfflineYielded] flips `true` after [streamFactory] ran (offline GATT yield race), issues
     * [stopStreaming] once outside locks while connected (`REQ-SET-148.1`), preserving `REQ-HRV-053`.
     */
    suspend fun <T> collectPmdWithAlreadyInStateRecovery(
        pmdType: PmdMeasurementType,
        sessionId: String,
        stopStreaming: () -> Unit,
        streamFactory: () -> Flow<T>,
        shouldContinue: () -> Boolean = { true },
        isOfflineYielded: () -> Boolean = { false },
        onSample: (T) -> Unit
    ) {
        var retryAttempt = 0
        var active = true
        while (active && canContinueRecovery(shouldContinue, isOfflineYielded)) {
            val streamError = collectStreamOrError(streamFactory) { sample -> retryAttempt = 0; onSample(sample) }
            if (!shouldContinue() || isOfflineYielded()) {
                if (isOfflineYielded() && isSessionLive()) {
                    stopStreamingQuietly(pmdType, sessionId, "yield-exit", stopStreaming)
                }
                active = false
            } else if (isNonRecoverableError(pmdType, sessionId, streamError)) {
                active = false
            } else if (retryAttempt < MAX_ALREADY_IN_STATE_RETRIES) {
                val backoffMs = RETRY_BACKOFF_MS[retryAttempt++]
                Log.w(
                    TAG,
                    "PMD ERROR_ALREADY_IN_STATE on ${pmdType.name} ($sessionId, mac=$macAddress): " +
                        "recovery attempt $retryAttempt/$MAX_ALREADY_IN_STATE_RETRIES " +
                        "(stopStreaming + ${backoffMs}ms backoff)"
                )
                stopStreamingQuietly(pmdType, sessionId, "recovery", stopStreaming)
                delayFn(backoffMs)
            } else {
                emitAlreadyInStateWarning(pmdType, sessionId)
                active = false
            }
        }
    }
}
