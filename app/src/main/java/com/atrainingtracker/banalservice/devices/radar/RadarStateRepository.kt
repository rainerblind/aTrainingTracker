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

package com.atrainingtracker.banalservice.devices.radar

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Reactive state repository exposing three orthogonal radar state streams (REQ-CON-028.4, REQ-CON-041, REQ-CON-056.3):
 * - [threatState]: 4–8 Hz vehicle targets and multi-source connection arbitration (`BLE > ANT_PLUS`, `CONNECTED > CONNECTING`, `sourceStates <= 3`).
 * - [lightState]: Tail-light mode, capability, and auto-mode flag (updated atomically via [MutableStateFlow.update]).
 * - [snoozeState]: Audio snooze mode and monotonic expiration deadline (updated atomically via [MutableStateFlow.update]).
 *
 * UI/ViewModel layers combine these streams on demand via [observeCombinedState] without coupling
 * background engines (`SmartRadarLightEngine`, `RadarAlertManager`) to unrelated domains.
 */
object RadarStateRepository {

    private val threatLock = Any()
    private val sourceStates = ConcurrentHashMap<RadarSource, RadarThreatState>()
    private var activeBleOwnerKey: String? = null
    private val suppressedBondingPromptKeys = mutableSetOf<String>()
    private val failedBondingKeys = mutableSetOf<String>()
    private var activeFailureBannerKey: String? = null
    private var activeFailureBannerAddress: String? = null

    @Volatile
    private var activeSource: RadarSource = RadarSource.NONE

    private val _threatState = MutableStateFlow(RadarThreatState())
    val threatState: StateFlow<RadarThreatState> = _threatState.asStateFlow()

    private val _v2BondingStatus = MutableStateFlow(RadarV2BondingStatus())
    private val _pendingV2BondingPrompt = MutableStateFlow(RadarV2BondingStatus())

    private val _lightState = MutableStateFlow(RadarLightState())
    val lightState: StateFlow<RadarLightState> = _lightState.asStateFlow()

    private val _snoozeState = MutableStateFlow(RadarAudioSnoozeState.INACTIVE)
    val snoozeState: StateFlow<RadarAudioSnoozeState> = _snoozeState.asStateFlow()

    /**
     * Cold combined UI stream merging the three orthogonal slices on demand (REQ-CON-056.3).
     */
    fun observeCombinedState(): Flow<RadarState> = combine(
        threatState,
        lightState,
        snoozeState
    ) { threat, light, snooze ->
        combineSnapshot(threat, light, snooze)
    }

    /**
     * Zero-churn atomic [StateFlow] projecting V2 Bluetooth bonding-required and failure status
     * for Sensor Settings UI hints without triggering 4–8 Hz recompositions during active radar
     * streaming (`REQ-CON-061.1`, `REQ-CON-061.3`).
     */
    fun observeV2BondingStatus(): Flow<RadarV2BondingStatus> = _v2BondingStatus.asStateFlow()

    /**
     * Zero-churn atomic [StateFlow] emitting an active V2 bonding prompt (`PAIR_REQUIRED`) or
     * pairing-failure feedback notice (`BONDING_FAILED`) strictly while un-dismissed
     * (`REQ-CON-061.3`, `ATT-9813`, `ATT-10687`). Updated atomically under [threatLock] after
     * [_threatState] so clearing/disconnecting/resetting never emits a torn phantom re-show.
     */
    fun observePendingV2BondingPrompt(): Flow<RadarV2BondingStatus> =
        _pendingV2BondingPrompt.asStateFlow()

    /**
     * Returns the current snapshot of V2 Bluetooth bonding-required and failure status
     * (`REQ-CON-061.1`, `REQ-CON-061.3`).
     */
    @JvmStatic
    fun getV2BondingStatus(): RadarV2BondingStatus = _v2BondingStatus.value

    /**
     * Returns the current atomic snapshot of pending (un-dismissed) V2 Bluetooth bonding prompt
     * state for initial Compose composition hydration (`REQ-CON-061.3`, `ATT-9813`).
     */
    @JvmStatic
    fun getPendingV2BondingPrompt(): RadarV2BondingStatus = _pendingV2BondingPrompt.value

    /**
     * Single-source-of-truth mutator for BLE V2 Bluetooth bonding-required status (`REQ-CON-061.1`).
     *
     * Updates `sourceStates[RadarSource.BLE]` under leaf [threatLock] and re-arbitrates active threat state
     * so 4–8 Hz BLE telemetry frames preserve the authoritative flag without resurrecting cleared state.
     */
    @JvmStatic
    fun setV2BondingRequired(required: Boolean, deviceAddress: String?) {
        synchronized(threatLock) {
            val callerKey = normalizeOptionalAddress(deviceAddress)
            if (!required) {
                clearV2BondingRequiredLocked(callerKey)
            } else {
                val normalizedAddress = deviceAddress?.trim()?.takeIf { it.isNotEmpty() }
                markV2BondingRequiredLocked(callerKey, normalizedAddress)
            }
        }
    }

    private fun clearV2BondingRequiredLocked(callerKey: String?) {
        val existingBle = sourceStates[RadarSource.BLE]
        val existingBondKey = normalizeOptionalAddress(existingBle?.v2BondingDeviceAddress)
        val hasMatchingActiveBonding = existingBle?.isV2BondingRequired == true && existingBondKey != null
        if (hasMatchingActiveBonding && callerKey != null && callerKey != existingBondKey) {
            return
        }
        if (existingBle != null) {
            val updatedBle = existingBle.copy(
                isV2BondingRequired = false,
                v2BondingDeviceAddress = null
            )
            sourceStates[RadarSource.BLE] = updatedBle
            recomputeActiveThreatLocked(updatedBle)
        }
        refreshPendingV2BondingPromptLocked()
    }

    private fun markV2BondingRequiredLocked(callerKey: String?, normalizedAddress: String?) {
        val currentBle = sourceStates[RadarSource.BLE] ?: return
        val isForeignCaller = callerKey != null && activeBleOwnerKey != null && callerKey != activeBleOwnerKey
        if (currentBle.connectionState != RadarConnectionState.CONNECTED || isForeignCaller) {
            return
        }
        if (callerKey != null && activeBleOwnerKey == null) {
            activeBleOwnerKey = callerKey
        }
        val updatedBle = currentBle.copy(
            isV2BondingRequired = true,
            v2BondingDeviceAddress = normalizedAddress
        )
        sourceStates[RadarSource.BLE] = updatedBle
        recomputeActiveThreatLocked(updatedBle)
    }

    /**
     * Atomically suppresses the floating `PAIR_REQUIRED` prompt for [deviceAddress] across
     * transient reconnects within this app session until [markV2DeviceBonded] or [reset] (`REQ-CON-061.3.3`).
     */
    @JvmStatic
    fun consumeV2BondingPromptIfPending(deviceAddress: String?): Boolean = synchronized(threatLock) {
        val current = _threatState.value
        val key = normalizeBondingPromptKey(deviceAddress ?: current.v2BondingDeviceAddress)
        val consumed = current.isV2BondingRequired && suppressedBondingPromptKeys.add(key)
        if (consumed) refreshPendingV2BondingPromptLocked()
        consumed
    }

    /**
     * Records an asynchronous `BOND_BONDING -> BOND_NONE` failure (`REQ-CON-061.1.3`, `.3.3`, `.3.4`),
     * suppressing floating `PAIR_REQUIRED` loops and surfacing an ACL-drop-resilient failure banner.
     */
    @JvmStatic
    fun reportV2BondingFailed(deviceAddress: String?) {
        synchronized(threatLock) {
            val normalizedAddress = deviceAddress?.trim()?.takeIf { it.isNotEmpty() }
                ?: _threatState.value.v2BondingDeviceAddress
            val key = normalizeBondingPromptKey(normalizedAddress)
            suppressedBondingPromptKeys.add(key)
            failedBondingKeys.add(key)
            activeFailureBannerKey = key
            activeFailureBannerAddress = normalizedAddress
            refreshPendingV2BondingPromptLocked()
        }
    }

    /** Atomically dismisses the floating `BONDING_FAILED` banner strictly once (`REQ-CON-061.3.4`). */
    @JvmStatic
    fun dismissV2BondingFailure(deviceAddress: String?): Boolean = synchronized(threatLock) {
        val activeKey = activeFailureBannerKey
        val callerKey = normalizeOptionalAddress(deviceAddress)
        val shouldClear = activeKey != null && (callerKey == null || callerKey == activeKey)
        if (shouldClear) {
            activeFailureBannerKey = null
            activeFailureBannerAddress = null
            refreshPendingV2BondingPromptLocked()
        }
        shouldClear
    }

    /** Clears failure state for manual Sensor Settings retry while keeping loop suppression (`REQ-CON-061.3`). */
    @JvmStatic
    fun clearV2BondingFailureForRetry(deviceAddress: String?) {
        synchronized(threatLock) {
            clearFailureStateLocked(normalizeOptionalAddress(deviceAddress))
            refreshPendingV2BondingPromptLocked()
        }
    }

    /** Authoritative recovery hook clearing bonding-required, failure, and session suppression (`REQ-CON-061.1.4`). */
    @JvmStatic
    fun markV2DeviceBonded(deviceAddress: String?) {
        synchronized(threatLock) {
            val callerKey = normalizeOptionalAddress(deviceAddress)
            if (callerKey == null) suppressedBondingPromptKeys.clear()
            else suppressedBondingPromptKeys.remove(callerKey)
            clearFailureStateLocked(callerKey)
            clearV2BondingRequiredLocked(callerKey)
        }
    }

    private fun clearFailureStateLocked(callerKey: String?) {
        if (callerKey == null) {
            failedBondingKeys.clear()
            activeFailureBannerKey = null
            activeFailureBannerAddress = null
        } else {
            failedBondingKeys.remove(callerKey)
            if (activeFailureBannerKey == callerKey) {
                activeFailureBannerKey = null
                activeFailureBannerAddress = null
            }
        }
    }

    private fun refreshPendingV2BondingPromptLocked() {
        val threat = _threatState.value
        val activeFailureStatus = if (activeFailureBannerKey != null) {
            RadarV2BondingStatus(
                isRequired = false,
                deviceAddress = activeFailureBannerAddress,
                promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
                hasBondingFailed = true
            )
        } else {
            null
        }
        _v2BondingStatus.value = when {
            threat.isV2BondingRequired -> {
                val failed = failedBondingKeys.contains(normalizeBondingPromptKey(threat.v2BondingDeviceAddress))
                val mode = if (failed) {
                    RadarV2BondingPromptMode.BONDING_FAILED
                } else {
                    RadarV2BondingPromptMode.PAIR_REQUIRED
                }
                RadarV2BondingStatus(true, threat.v2BondingDeviceAddress, mode, failed)
            }
            activeFailureStatus != null -> activeFailureStatus
            else -> RadarV2BondingStatus()
        }
        _pendingV2BondingPrompt.value = when {
            activeFailureStatus != null -> activeFailureStatus
            !threat.isV2BondingRequired -> RadarV2BondingStatus()
            suppressedBondingPromptKeys.contains(normalizeBondingPromptKey(threat.v2BondingDeviceAddress)) ->
                RadarV2BondingStatus()
            else -> RadarV2BondingStatus(true, threat.v2BondingDeviceAddress)
        }
    }

    private fun normalizeOptionalAddress(deviceAddress: String?): String? =
        deviceAddress
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase(Locale.US)

    private fun normalizeBondingPromptKey(deviceAddress: String?): String =
        normalizeOptionalAddress(deviceAddress) ?: "__UNKNOWN__"

    /**
     * Address-scoped BLE threat/connection updater enforcing multi-BLE-radar ownership isolation
     * (`REQ-CON-061.1`, `ATT-9813`). Prevents an offline secondary paired `BTLERadarDevice` from
     * clobbering the active connected BLE radar's `CONNECTED` / `DISCONNECTED_ERROR` state or
     * `isV2BondingRequired` flag, while retaining `activeBleOwnerKey` across `DISCONNECTED_ERROR`.
     */
    @JvmStatic
    fun updateBleDeviceThreatState(deviceAddress: String?, newState: RadarThreatState): RadarThreatState? {
        synchronized(threatLock) {
            val callerKey = normalizeOptionalAddress(deviceAddress)
            val currentBle = sourceStates[RadarSource.BLE]
            val bleState = if (newState.source == RadarSource.BLE) {
                newState
            } else {
                newState.copy(source = RadarSource.BLE)
            }
            return when (bleState.connectionState) {
                RadarConnectionState.CONNECTED -> applyBleConnectedLocked(callerKey, currentBle, bleState)
                RadarConnectionState.CONNECTING ->
                    if (isBleSlotActiveOrError(currentBle)) null else updateThreatLocked(bleState)
                RadarConnectionState.DISCONNECTED_ERROR ->
                    if (isNonOwnerBlocked(currentBle, callerKey)) null else updateThreatLocked(bleState)
                RadarConnectionState.DISCONNECTED -> applyBleDisconnectedLocked(callerKey, currentBle, bleState)
            }
        }
    }

    private fun isBleSlotActiveOrError(currentBle: RadarThreatState?): Boolean {
        val state = currentBle?.connectionState
        return state == RadarConnectionState.CONNECTED || state == RadarConnectionState.DISCONNECTED_ERROR
    }

    private fun isNonOwnerBlocked(currentBle: RadarThreatState?, callerKey: String?): Boolean =
        isBleSlotActiveOrError(currentBle) && activeBleOwnerKey != null && callerKey != activeBleOwnerKey

    private fun applyBleConnectedLocked(
        callerKey: String?,
        currentBle: RadarThreatState?,
        bleState: RadarThreatState
    ): RadarThreatState {
        val previousOwner = activeBleOwnerKey
        val isDistinctOwnerHandoff =
            previousOwner != null && callerKey != null && previousOwner != callerKey
        if (callerKey != null) {
            activeBleOwnerKey = callerKey
            if (activeFailureBannerKey != null && activeFailureBannerKey != callerKey) {
                activeFailureBannerKey = null
                activeFailureBannerAddress = null
            }
        }
        if (isDistinctOwnerHandoff && currentBle != null) {
            val hasPriorBonding = currentBle.isV2BondingRequired || currentBle.v2BondingDeviceAddress != null
            if (hasPriorBonding) {
                sourceStates[RadarSource.BLE] = currentBle.copy(
                    isV2BondingRequired = false,
                    v2BondingDeviceAddress = null
                )
            }
        }
        return updateThreatLocked(bleState)
    }

    private fun applyBleDisconnectedLocked(
        callerKey: String?,
        currentBle: RadarThreatState?,
        bleState: RadarThreatState
    ): RadarThreatState? {
        if (isNonOwnerBlocked(currentBle, callerKey)) {
            return null
        }
        if (activeBleOwnerKey == null || callerKey == null || callerKey == activeBleOwnerKey) {
            activeBleOwnerKey = null
        }
        return updateThreatLocked(bleState)
    }

    /**
     * Transitions BLE strictly from [RadarConnectionState.CONNECTING] to
     * [RadarConnectionState.DISCONNECTED] when an initial search fails (`REQ-CON-061.1`, `ATT-9813`).
     * Never overwrites an active [RadarConnectionState.CONNECTED] or
     * [RadarConnectionState.DISCONNECTED_ERROR] state.
     */
    @JvmStatic
    fun clearBleConnectingState(deviceAddress: String?): RadarThreatState? {
        synchronized(threatLock) {
            val currentBle = sourceStates[RadarSource.BLE]
            if (currentBle?.connectionState != RadarConnectionState.CONNECTING) {
                return null
            }
            val callerKey = normalizeOptionalAddress(deviceAddress)
            if (activeBleOwnerKey == null || callerKey == null || callerKey == activeBleOwnerKey) {
                activeBleOwnerKey = null
            }
            return updateThreatLocked(
                RadarThreatState(
                    connectionState = RadarConnectionState.DISCONNECTED,
                    overallThreatLevel = ThreatLevel.NONE,
                    targets = emptyList(),
                    lastUpdateRealtimeMs = currentBle.lastUpdateRealtimeMs,
                    source = RadarSource.BLE
                )
            )
        }
    }

    /**
     * Atomically updates [lightState] via lock-free CAS [MutableStateFlow.updateAndGet] (REQ-CON-056.3).
     */
    @JvmStatic
    fun updateLightState(transform: (RadarLightState) -> RadarLightState): RadarLightState {
        return _lightState.updateAndGet(transform)
    }

    /**
     * Atomically updates [snoozeState] via lock-free CAS [MutableStateFlow.updateAndGet] (REQ-CON-056.3).
     */
    @JvmStatic
    fun updateSnoozeState(transform: (RadarAudioSnoozeState) -> RadarAudioSnoozeState): RadarAudioSnoozeState {
        return _snoozeState.updateAndGet(transform)
    }

    /**
     * Atomically publishes a [RadarThreatState] and performs two-level multi-source arbitration (`REQ-CON-041.2`).
     */
    @JvmStatic
    fun updateThreatState(newState: RadarThreatState): RadarThreatState {
        synchronized(threatLock) {
            return updateThreatLocked(newState)
        }
    }

    /**
     * Atomically builds and publishes a [RadarThreatState] from the latest active threat snapshot.
     */
    @JvmStatic
    fun updateThreatState(buildState: (RadarThreatState) -> RadarThreatState): RadarThreatState {
        synchronized(threatLock) {
            val newState = buildState(_threatState.value)
            return updateThreatLocked(newState)
        }
    }

    /**
     * Atomically evaluates a conditional [RadarThreatState] update, returning `null` if skipped.
     */
    @JvmStatic
    fun updateThreatStateIf(buildState: (RadarThreatState) -> RadarThreatState?): RadarThreatState? {
        synchronized(threatLock) {
            val newState = buildState(_threatState.value) ?: return null
            return updateThreatLocked(newState)
        }
    }

    /**
     * Compatibility control-state updater routing light and snooze changes to their orthogonal flows.
     */
    @JvmStatic
    fun updateControlState(transform: (RadarState) -> RadarState) {
        val before = getState()
        val after = transform(before)
        if (after.lightMode != before.lightMode ||
            after.isLightControlSupported != before.isLightControlSupported ||
            after.isAutoMode != before.isAutoMode
        ) {
            _lightState.update { current ->
                current.copy(
                    lightMode = if (after.lightMode != before.lightMode) after.lightMode else current.lightMode,
                    isLightControlSupported = if (after.isLightControlSupported != before.isLightControlSupported) after.isLightControlSupported else current.isLightControlSupported,
                    isAutoMode = if (after.isAutoMode != before.isAutoMode) after.isAutoMode else current.isAutoMode
                )
            }
        }
        if (after.audioSnoozeState != before.audioSnoozeState) {
            _snoozeState.update { after.audioSnoozeState }
        }
    }

    /**
     * Compatibility telemetry updater routing threat/connection fields strictly to [threatState].
     */
    @JvmStatic
    fun updateTelemetryState(buildState: (RadarState) -> RadarState): RadarState {
        synchronized(threatLock) {
            val built = buildState(getState())
            val resolved = updateThreatLocked(built.toThreatState())
            return combineSnapshot(resolved, _lightState.value, _snoozeState.value)
        }
    }

    /**
     * Compatibility conditional telemetry updater routing threat/connection fields strictly to [threatState].
     */
    @JvmStatic
    fun updateTelemetryStateIf(buildState: (RadarState) -> RadarState?): RadarState? {
        synchronized(threatLock) {
            val built = buildState(getState()) ?: return null
            val resolved = updateThreatLocked(built.toThreatState())
            return combineSnapshot(resolved, _lightState.value, _snoozeState.value)
        }
    }

    /**
     * Compatibility state publisher routing threat/connection fields to [threatState] and forwarding
     * non-default light/snooze fields to their orthogonal flows without clobbering active slices
     * when failover callers pass default light/snooze values.
     */
    @JvmStatic
    fun updateState(newState: RadarState) {
        synchronized(threatLock) {
            updateThreatLocked(newState.toThreatState())
        }
        if (newState.lightMode != RadarLightMode.OFF ||
            newState.isLightControlSupported ||
            !newState.isAutoMode
        ) {
            _lightState.update {
                RadarLightState(
                    lightMode = newState.lightMode,
                    isLightControlSupported = newState.isLightControlSupported,
                    isAutoMode = newState.isAutoMode
                )
            }
        }
        if (newState.audioSnoozeState != RadarAudioSnoozeState.INACTIVE) {
            _snoozeState.update { newState.audioSnoozeState }
        }
    }

    private fun updateThreatLocked(newState: RadarThreatState): RadarThreatState {
        val previousSourceState = sourceStates[newState.source]
        if (newState.source == RadarSource.BLE && newState.connectionState == RadarConnectionState.DISCONNECTED) {
            activeBleOwnerKey = null
        }
        val normalizedState = when {
            newState.connectionState != RadarConnectionState.CONNECTED -> {
                if (newState.isV2BondingRequired || newState.v2BondingDeviceAddress != null) {
                    newState.copy(isV2BondingRequired = false, v2BondingDeviceAddress = null)
                } else {
                    newState
                }
            }
            newState.source == RadarSource.BLE && !newState.isV2BondingRequired && previousSourceState?.isV2BondingRequired == true -> {
                newState.copy(
                    isV2BondingRequired = true,
                    v2BondingDeviceAddress = previousSourceState.v2BondingDeviceAddress
                )
            }
            else -> {
                val normalizedAddr = if (newState.isV2BondingRequired) {
                    newState.v2BondingDeviceAddress?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                if (normalizedAddr != newState.v2BondingDeviceAddress) {
                    newState.copy(v2BondingDeviceAddress = normalizedAddr)
                } else {
                    newState
                }
            }
        }
        sourceStates[normalizedState.source] = normalizedState
        return recomputeActiveThreatLocked(normalizedState)
    }

    private fun recomputeActiveThreatLocked(updatedState: RadarThreatState): RadarThreatState {
        val previousActiveSource = activeSource

        // Two-level arbitration: CONNECTED sources strictly take precedence over CONNECTING sources (REQ-CON-041.2).
        val bestActive = sourceStates.values
            .filter { it.connectionState == RadarConnectionState.CONNECTED }
            .maxByOrNull { it.source.priority }
            ?: sourceStates.values
                .filter { it.connectionState == RadarConnectionState.CONNECTING }
                .maxByOrNull { it.source.priority }

        val resolvedBest = when {
            bestActive != null -> bestActive
            previousActiveSource == RadarSource.NONE || previousActiveSource == updatedState.source -> updatedState
            else -> sourceStates.values.maxByOrNull { it.source.priority } ?: updatedState
        }

        activeSource = resolvedBest.source
        sourceStates[resolvedBest.source] = resolvedBest
        _threatState.update { resolvedBest }
        refreshPendingV2BondingPromptLocked()
        return resolvedBest
    }

    @JvmStatic
    fun getState(): RadarState {
        return combineSnapshot(_threatState.value, _lightState.value, _snoozeState.value)
    }

    @JvmStatic
    fun getState(source: RadarSource): RadarState {
        val threat = sourceStates[source] ?: return RadarState(source = source)
        return combineSnapshot(threat, _lightState.value, _snoozeState.value)
    }

    @JvmStatic
    fun getThreatState(source: RadarSource): RadarThreatState {
        return sourceStates[source] ?: RadarThreatState(source = source)
    }

    @JvmStatic
    fun getActiveSource(): RadarSource {
        return activeSource
    }

    @JvmStatic
    fun reset() {
        synchronized(threatLock) {
            sourceStates.clear()
            activeSource = RadarSource.NONE
            activeBleOwnerKey = null
            suppressedBondingPromptKeys.clear()
            failedBondingKeys.clear()
            activeFailureBannerKey = null
            activeFailureBannerAddress = null
            _threatState.update { RadarThreatState() }
            refreshPendingV2BondingPromptLocked()
        }
        _lightState.update { RadarLightState() }
        _snoozeState.update { RadarAudioSnoozeState.INACTIVE }
    }

    private fun RadarState.toThreatState(): RadarThreatState = RadarThreatState(
        connectionState = connectionState,
        overallThreatLevel = overallThreatLevel,
        targets = targets,
        lastUpdateRealtimeMs = lastUpdateRealtimeMs,
        source = source,
        isV2BondingRequired = isV2BondingRequired,
        v2BondingDeviceAddress = v2BondingDeviceAddress
    )

    private fun combineSnapshot(
        threat: RadarThreatState,
        light: RadarLightState,
        snooze: RadarAudioSnoozeState
    ): RadarState = RadarState(
        connectionState = threat.connectionState,
        overallThreatLevel = threat.overallThreatLevel,
        targets = threat.targets,
        lastUpdateRealtimeMs = threat.lastUpdateRealtimeMs,
        lightMode = light.lightMode,
        isLightControlSupported = light.isLightControlSupported,
        audioSnoozeState = snooze,
        source = threat.source,
        isAutoMode = light.isAutoMode,
        isV2BondingRequired = threat.isV2BondingRequired,
        v2BondingDeviceAddress = threat.v2BondingDeviceAddress
    )
}
