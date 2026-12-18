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

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.settings.RadarLightControlMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Central controller coordinating Garmin Varia BLE and ANT+ radar tail light modes (REQ-CON-031, REQ-CON-035, REQ-CON-056).
 *
 * Architectural Invariants (`REQ-CON-056.2`, `REQ-CON-056.4`):
 * - Zero stale local preference caches: reads live [TuningConfig] directly from [TuningPreferencesDataStore].
 * - Single long-lived [persistenceScope] for async selection persistence (no per-tap scope allocations).
 * - Deadlock-free lock hierarchy: [controllerLock] is ALWAYS released prior to invoking [SmartBrakeLightDetector],
 *   [RadarLightDeviceClient], [SmartRadarLightEngine], or [RadarStateRepository] ($E(L_A \to L_B) = \emptyset$).
 */
data class RadarLightSelection(
    val isAuto: Boolean,
    val mode: RadarLightMode
)

object RadarLightController {

    private const val TAG = "RadarLightController"

    const val POST_BRAKE_HOLD_DURATION_MS = 2000L
    const val DEBOUNCE_DELAY_MS = 400L

    private val controllerLock = Any()

    private val defaultPersistenceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var persistenceScope: CoroutineScope = defaultPersistenceScope

    private val persistenceMutex = Mutex()
    internal val selectionGeneration = AtomicLong(0L)

    @Volatile
    internal var pendingPersistedAutoMode: Boolean? = null

    @Volatile
    internal var pendingPersistedGeneration: Long = 0L

    private var activeRadarDevice: RadarLightDeviceClient? = null
    private var lastSyncedThreatFlash: Boolean? = null
    private var lastSyncedThreatFlashDevice: RadarLightDeviceClient? = null

    private val _currentMode = MutableStateFlow(RadarLightMode.OFF)
    @get:JvmStatic
    val currentMode: StateFlow<RadarLightMode> = _currentMode.asStateFlow()

    private val _controlMode = MutableStateFlow(TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE)

    private val _isAutoMode = MutableStateFlow(TuningPreferencesDefaults.RADAR_LIGHT_AUTO_MODE)
    @get:JvmStatic
    val isAutoMode: StateFlow<Boolean> = _isAutoMode.asStateFlow()

    private val _preferredMode = MutableStateFlow(TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE)
    @get:JvmStatic
    val preferredMode: StateFlow<RadarLightMode> = _preferredMode.asStateFlow()

    private val _isLightControlAvailable = MutableStateFlow(false)
    @get:JvmStatic
    val isLightControlAvailable: StateFlow<Boolean> = _isLightControlAvailable.asStateFlow()

    private val _isStvzo = MutableStateFlow(false)
    @get:JvmStatic
    val isStvzo: StateFlow<Boolean> = _isStvzo.asStateFlow()

    private val _hasHardwareBrakeSensor = MutableStateFlow(false)
    @get:JvmStatic
    val hasHardwareBrakeSensor: StateFlow<Boolean> = _hasHardwareBrakeSensor.asStateFlow()

    private val _isAutoBypassed = MutableStateFlow(false)
    @get:JvmStatic
    val isAutoBypassed: StateFlow<Boolean> = _isAutoBypassed.asStateFlow()

    private val _supportsHardwareThreatFlash = MutableStateFlow(false)
    @get:JvmStatic
    val supportsHardwareThreatFlash: StateFlow<Boolean> = _supportsHardwareThreatFlash.asStateFlow()

    private val _threatFlashInOff = MutableStateFlow(TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF)
    private val _threatFlashInAuto = MutableStateFlow(TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO)
    private val _threatFlashInFixed = MutableStateFlow(TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED)

    @Volatile
    var isBrakeActive: Boolean = false
        private set

    private var manualOffOverrideActive: Boolean = false

    /** Returns `true` while an explicit manual `OFF` override is active (`REQ-CON-077.2`, `ATT-10710`). */
    @get:JvmStatic
    val isManualOffOverrideActive: Boolean
        get() = synchronized(controllerLock) { manualOffOverrideActive }

    private var isWorkoutSessionOpen: Boolean = false
    private var isWorkoutActive: Boolean = false
    private var isCyclingSession: Boolean = false
    private var appContext: Context? = null

    private var preBrakeMode: RadarLightMode = RadarLightMode.OFF
    private var brakeHoldUntilRealtimeMs: Long = 0L
    private var brakeEpoch: Long = 0L

    private var pendingTargetMode: RadarLightMode? = null
    private var pendingAutoTransition: Boolean = false
    private var pendingDebounceGen: Long = 0L

    private val defaultHandler: Handler? by lazy {
        if (Build.VERSION.SDK_INT == 0) null else Looper.getMainLooper()?.let(::Handler)
    }

    @Volatile
    private var handlerOverride: Handler? = null

    private val activeHandler: Handler?
        get() = handlerOverride ?: defaultHandler

    @VisibleForTesting
    internal fun setHandlerForTesting(handler: Handler?) {
        handlerOverride = handler
    }

    private val brakeHoldRunnable = Runnable {
        val active = synchronized(controllerLock) { isBrakeActive }
        if (!active) return@Runnable
        checkAndRestorePreBrakeMode(safeElapsedRealtime())
    }

    private val debouncedDispatchRunnable = Runnable {
        flushDebouncedDispatch()
    }

    /**
     * Resolves whether the current session should activate cycling radar tail-light & brake automation
     * (`REQ-CON-065.1`). Executes strictly outside [controllerLock].
     *
     * Precedence:
     * 1. Bound [banalService] `bSportType`, falling back to [BANALService.getActiveBSportType] when unbound.
     * 2. Explicit [BSportType.BIKE] -> `true`; [BSportType.RUN] or [BSportType.CONFLICT] -> `false`.
     * 3. Authoritative [BANALService.getAuthoritativeActiveBSportType] checked so `CONFLICT` (`RUN_SPEED + BIKE_RADAR`)
     *    swallowed into `UNKNOWN` by `getBSportType()` never falsely resolves to cycling (`false`).
     * 4. Tier-1 user lock (`OTHER`/`UNKNOWN` locked) -> `false`.
     * 5. Unlocked, non-`CONFLICT` `UNKNOWN`: checks [BANALService.getEffectiveActiveBSportType] then connected Bike Radar.
     */
    @JvmStatic
    fun resolveIsCycling(banalService: BANALService.BANALServiceComm?): Boolean {
        val binderSport = runCatching { banalService?.bSportType }.getOrNull()
        val sport = binderSport ?: runCatching { BANALService.getActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
        if (sport == BSportType.BIKE) return true
        if (sport == BSportType.RUN || sport == BSportType.CONFLICT) return false

        val authSport = runCatching { BANALService.getAuthoritativeActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
        if (authSport == BSportType.CONFLICT || authSport == BSportType.RUN) return false
        if (authSport == BSportType.BIKE) return true

        val userLocked = (runCatching { banalService?.userSelectedBSportType }.getOrNull() != null) ||
            runCatching { BANALService.isActiveUserSportLocked() }.getOrDefault(false)
        if (userLocked) return false

        val effectiveSport = runCatching { BANALService.getEffectiveActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
        if (effectiveSport == BSportType.BIKE) return true
        if (effectiveSport == BSportType.RUN) return false

        return hasConnectedRadarDevice(synchronized(controllerLock) { activeRadarDevice != null })
    }

    /**
     * Binds a connected [RadarLightDeviceClient] peripheral (BLE or ANT+) to the controller.
     * Invokes [BANALService], [SmartBrakeLightDetector], [SmartRadarLightEngine], and [RadarStateRepository]
     * strictly outside [controllerLock] (`REQ-CON-056.4`, `REQ-CON-065.2`).
     */
    @JvmStatic
    @JvmOverloads
    fun registerRadarDevice(
        device: RadarLightDeviceClient,
        lightSupported: Boolean,
        isStvzo: Boolean = false,
        hasHardwareBrakeSensor: Boolean = false
    ) {
        val liveSport = runCatching { BANALService.getActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
        val authSport = runCatching { BANALService.getAuthoritativeActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
        // Read device capability strictly outside controllerLock (REQ-CON-056.4, ATT-10606)
        val deviceSupportsThreatFlash = !isStvzo &&
            runCatching { device.supportsHardwareThreatFlash() }.getOrDefault(false)
        val workoutCycling: Boolean
        val promotedToCycling: Boolean
        val ctx: Context?
        synchronized(controllerLock) {
            activeRadarDevice = device
            _isLightControlAvailable.value = lightSupported
            _isStvzo.value = isStvzo
            _hasHardwareBrakeSensor.value = hasHardwareBrakeSensor
            _isAutoBypassed.value = hasHardwareBrakeSensor
            _supportsHardwareThreatFlash.value = deviceSupportsThreatFlash
            lastSyncedThreatFlash = null
            lastSyncedThreatFlashDevice = null
            promotedToCycling = isWorkoutSessionOpen && !isCyclingSession &&
                liveSport == BSportType.BIKE && authSport != BSportType.CONFLICT
            if (promotedToCycling) isCyclingSession = true
            workoutCycling = isWorkoutActive && isCyclingSession
            ctx = appContext
        }
        syncBrakeDetectorForRegistration(hasHardwareBrakeSensor, lightSupported, workoutCycling, ctx)
        RadarStateRepository.updateLightState {
            it.copy(isLightControlSupported = lightSupported, isAutoMode = _isAutoMode.value)
        }
        if (workoutCycling && (promotedToCycling || lightSupported)) {
            activateCyclingWorkout(ctx, preserveExistingMode = !promotedToCycling)
        }
        syncHardwareThreatFlashPolicy()
        Log.i(
            TAG,
            "Registered radar (light=$lightSupported, stvzo=$isStvzo, brake=$hasHardwareBrakeSensor, " +
                "threatFlash=$deviceSupportsThreatFlash)"
        )
    }

    /**
     * Unbinds a disconnected [RadarLightDeviceClient] peripheral.
     * Invokes [SmartBrakeLightDetector] and [RadarStateRepository] strictly outside [controllerLock].
     */
    @JvmStatic
    fun unregisterRadarDevice(device: RadarLightDeviceClient) {
        val wasActive: Boolean
        synchronized(controllerLock) {
            wasActive = (activeRadarDevice === device)
            if (wasActive) {
                activeRadarDevice = null; _isLightControlAvailable.value = false; _isStvzo.value = false
                _hasHardwareBrakeSensor.value = false; _isAutoBypassed.value = false
                _supportsHardwareThreatFlash.value = false; _currentMode.value = RadarLightMode.OFF
                lastSyncedThreatFlash = null; lastSyncedThreatFlashDevice = null
                isBrakeActive = false; brakeEpoch++
                pendingTargetMode = null; pendingAutoTransition = false; pendingDebounceGen = 0L
                removeScheduledCallbacks(activeHandler, brakeHoldRunnable, debouncedDispatchRunnable)
            }
        }
        if (!wasActive) {
            return
        }
        SmartBrakeLightDetector.isAutoBypassed = false
        SmartBrakeLightDetector.stopListening()
        RadarStateRepository.updateLightState {
            it.copy(isLightControlSupported = false, lightMode = RadarLightMode.OFF, isAutoMode = _isAutoMode.value)
        }
        Log.i(TAG, "Unregistered radar device")
    }

    /**
     * Returns `true` when an in-flight internal selection persistence write supersedes a stale
     * DataStore emission (`observedAutoMode != pendingPersistedAutoMode`) (`REQ-CON-059.3`).
     * External DataStore updates (`pendingPersistedAutoMode == null`) are never suppressed.
     */
    internal val lock: Any
        get() = controllerLock

    internal fun shouldIgnoreStaleDataStoreAutoMode(observedAutoMode: Boolean): Boolean {
        val pending = pendingPersistedAutoMode
        return pending != null && observedAutoMode != pending
    }

    /** Effective hardware threat-flash enablement for the active category (`REQ-CON-077.2`). */
    @get:JvmStatic
    val effectiveHardwareThreatFlash: Boolean
        get() = when {
            _isStvzo.value -> false
            _isAutoMode.value -> _threatFlashInAuto.value
            _currentMode.value == RadarLightMode.OFF -> _threatFlashInOff.value
            else -> _threatFlashInFixed.value
        }

    internal var hardwareThreatFlashPolicy: RadarHardwareThreatFlashPolicy
        get() = RadarHardwareThreatFlashPolicy(
            _threatFlashInOff.value, _threatFlashInAuto.value, _threatFlashInFixed.value
        )
        set(value) {
            synchronized(controllerLock) {
                _threatFlashInOff.value = value.inOff; _threatFlashInAuto.value = value.inAuto
                _threatFlashInFixed.value = value.inFixed
            }
            syncHardwareThreatFlashPolicy()
        }

    private fun syncHardwareThreatFlashPolicy() {
        val dispatchPair: Pair<RadarLightDeviceClient, Boolean> = synchronized(controllerLock) {
            val device = activeRadarDevice
            if (device == null || !_supportsHardwareThreatFlash.value || _isStvzo.value) {
                lastSyncedThreatFlash = null; lastSyncedThreatFlashDevice = null; return
            }
            val desired = effectiveHardwareThreatFlash
            if (lastSyncedThreatFlashDevice === device && lastSyncedThreatFlash == desired) return
            lastSyncedThreatFlashDevice = device; lastSyncedThreatFlash = desired
            device to desired
        }
        val (device, desired) = dispatchPair
        if (!device.setHardwareThreatFlashEnabled(desired)) {
            synchronized(controllerLock) {
                if (lastSyncedThreatFlashDevice === device && lastSyncedThreatFlash == desired) {
                    lastSyncedThreatFlash = null; lastSyncedThreatFlashDevice = null
                }
            }
        }
    }

    /** Clears threat-flash dedup latch after an async `0x04` GATT failure so retry succeeds (`REQ-CON-077.1`). */
    @JvmStatic
    fun onHardwareThreatFlashWriteFailed(device: RadarLightDeviceClient) = synchronized(controllerLock) {
        if (lastSyncedThreatFlashDevice === device || activeRadarDevice === device) {
            lastSyncedThreatFlash = null; lastSyncedThreatFlashDevice = null
        }
    }

    /** Live DataStore propagation hook invoked by [TuningPreferencesDataStore] (`REQ-CON-056.2`, `REQ-CON-077.2`). */
    @JvmStatic
    fun onPreferencesUpdated(config: TuningConfig) {
        val observedPolicy = RadarHardwareThreatFlashPolicy(
            config.radarHardwareThreatFlashInOff, config.radarHardwareThreatFlashInAuto,
            config.radarHardwareThreatFlashInFixed
        )
        val ignoreStalePolicy = RadarLightAtomicSaveLatch.shouldIgnoreStalePolicy(observedPolicy)
        if (!ignoreStalePolicy) {
            synchronized(controllerLock) {
                _threatFlashInOff.value = observedPolicy.inOff; _threatFlashInAuto.value = observedPolicy.inAuto
                _threatFlashInFixed.value = observedPolicy.inFixed
            }
        }
        val ignoreStaleAuto = shouldIgnoreStaleDataStoreAutoMode(config.radarLightAutoMode)
        if (!ignoreStaleAuto) {
            val controlMode = config.radarLightControlMode; val isAuto = config.radarLightAutoMode
            val preferred = if (controlMode == RadarLightControlMode.MANUAL) RadarLightMode.OFF
            else config.radarLightDefaultMode
            synchronized(controllerLock) {
                _controlMode.value = controlMode; _isAutoMode.value = isAuto; _preferredMode.value = preferred
                manualOffOverrideActive = (controlMode == RadarLightControlMode.FIXED_WORKOUT_MODE &&
                    preferred == RadarLightMode.OFF)
            }
            if (isAuto) SmartRadarLightEngine.clearManualOverrideForExternalAuto()
            SmartRadarLightEngine.isAutomationEnabled = isAuto
            RadarStateRepository.updateLightState { it.copy(isAutoMode = isAuto) }
        }
        if (!ignoreStaleAuto || !ignoreStalePolicy) syncHardwareThreatFlashPolicy()
    }

    /**
     * Hydrates persisted [isAutoMode] and [preferredMode] from [TuningPreferencesDataStore] on cold start
     * prior to workout start (`REQ-CON-048.2`, `ATT-8450`). Safe to call from plain-JVM tests.
     */
    @JvmStatic
    @JvmOverloads
    fun hydrateFromPreferences(context: Context? = null): Boolean {
        val ctx = context?.applicationContext ?: context ?: synchronized(controllerLock) { appContext } ?: runCatching {
            com.atrainingtracker.trainingtracker.TrainingApplication.getAppContext()
        }.getOrNull()
        if (ctx != null && TuningPreferencesDataStore.hasInitializedInstance()) {
            try {
                val cfg = TuningPreferencesDataStore.getInstance(ctx).getTuningConfig()
                SmartBrakeLightDetector.isEnabled = cfg.radarBrakeLightEnabled
                onPreferencesUpdated(cfg)
                return true
            } catch (_: Throwable) {
                // Ignore uninitialized or mock context failures
            }
        }
        return false
    }

    /**
     * Suspends to read the initial persisted DataStore preferences for Compose/UI entry points (`REQ-CON-048.2`, `ATT-8450`).
     * Never overwrites an explicit in-session user selection made before disk load finishes.
     */
    suspend fun hydrateFromPreferencesAsync(context: Context) {
        val startGen = selectionGeneration.get()
        hydrateFromPreferences(context)
        val appCtx = runCatching { context.applicationContext ?: context }.getOrNull() ?: return
        val filesDir = runCatching { appCtx.filesDir }.getOrNull() ?: return
        if (filesDir.javaClass != java.io.File::class.java) return
        try {
            val cfg = TuningPreferencesDataStore.getInstance(appCtx).tuningConfigFlow.first()
            if (selectionGeneration.get() == startGen) {
                SmartBrakeLightDetector.isEnabled = cfg.radarBrakeLightEnabled
                onPreferencesUpdated(cfg)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Ignore in isolated/unattached contexts
        }
    }

    /**
     * Updates active mode confirmed by GATT/ANT+ telemetry or optimistic command dispatch
     * (`REQ-CON-031.1`, `REQ-CON-077.2`, `ATT-10710`). Rejects unsolicited non-`OFF` drift during
     * explicit manual `OFF` so `_currentMode` and `effectiveHardwareThreatFlash` stay `OFF`.
     */
    @JvmStatic
    @JvmOverloads
    fun updateHardwareLightMode(mode: RadarLightMode, unsolicited: Boolean = true): Boolean {
        val previousMode: RadarLightMode; val isAuto: Boolean; val suppressed: Boolean
        synchronized(controllerLock) {
            previousMode = _currentMode.value; isAuto = _isAutoMode.value
            suppressed = unsolicited && manualOffOverrideActive && !isAuto &&
                previousMode == RadarLightMode.OFF && mode != RadarLightMode.OFF
            if (!suppressed) {
                _currentMode.value = mode
                if (!isBrakeActive && mode != RadarLightMode.OFF) manualOffOverrideActive = false
            }
        }
        if (suppressed) {
            val tf = effectiveHardwareThreatFlash
            Log.i(TAG, "Ignoring unsolicited hardware light mode $mode while manual OFF active (threatFlash=$tf)")
            return false
        }
        RadarStateRepository.updateLightState { it.copy(lightMode = mode, isAutoMode = _isAutoMode.value) }
        syncHardwareThreatFlashPolicy()
        if (previousMode != mode) {
            val tf = effectiveHardwareThreatFlash
            Log.i(TAG, "Hardware light mode updated: $previousMode -> $mode (auto=$isAuto, unsol=$unsolicited, tf=$tf)")
        }
        return true
    }

    /**
     * Reconciles optimistic UI state when a peripheral GATT characteristic write fails (REQ-CON-031.2, ATT-7737).
     */
    @JvmStatic
    fun onHardwareLightModeWriteFailed(failedMode: RadarLightMode, confirmedFallbackMode: RadarLightMode?) {
        val fallback = confirmedFallbackMode ?: RadarLightMode.OFF
        val shouldRevert = synchronized(controllerLock) {
            if (_currentMode.value == failedMode) {
                _currentMode.value = fallback
                if (!isBrakeActive && fallback != RadarLightMode.OFF) {
                    manualOffOverrideActive = false
                }
                true
            } else {
                false
            }
        }
        if (shouldRevert) {
            RadarStateRepository.updateLightState { it.copy(lightMode = fallback, isAutoMode = _isAutoMode.value) }
            syncHardwareThreatFlashPolicy()
        }
        Log.w(TAG, "Hardware light mode write rejected for $failedMode; reconciled state to $fallback (reverted=$shouldRevert)")
    }

    /**
     * Clamps non-StVZO flashing modes to [RadarLightMode.SOLID] when StVZO hardware is active.
     */
    internal fun resolveStvzoMode(mode: RadarLightMode): RadarLightMode =
        if (_isStvzo.value && !mode.isStvzoCompliant) RadarLightMode.SOLID else mode

    /**
     * Dispatches a light mode command from [SmartRadarLightEngine] while enforcing atomic brake-light
     * preemption safety and gating BOTH [RadarStateRepository.updateLightState] and the boolean return
     * value strictly on `committed == true` (`REQ-CON-059.4`).
     */
    internal fun setAutomationLightMode(mode: RadarLightMode): Boolean {
        val targetMode = resolveStvzoMode(mode)
        if (targetMode != mode) {
            Log.w(TAG, "Mode $mode is non-StVZO compliant; falling back to SOLID")
        }

        val device: RadarLightDeviceClient?
        val lightAvailable: Boolean
        val expectedEpoch: Long
        val expectedGen: Long
        synchronized(controllerLock) {
            if (isBrakeActive) return false
            device = activeRadarDevice
            lightAvailable = _isLightControlAvailable.value
            expectedEpoch = brakeEpoch
            expectedGen = selectionGeneration.get()
        }

        var dispatched = false
        if (device != null && lightAvailable) {
            dispatched = device.setLightMode(targetMode)
        }
        if (!dispatched) return false

        val committed = synchronized(controllerLock) {
            if (!isBrakeActive && brakeEpoch == expectedEpoch && selectionGeneration.get() == expectedGen) {
                _currentMode.value = targetMode
                if (targetMode != RadarLightMode.OFF) {
                    manualOffOverrideActive = false
                }
                true
            } else {
                false
            }
        }
        if (!committed) return false

        RadarStateRepository.updateLightState { it.copy(lightMode = targetMode, isAutoMode = _isAutoMode.value) }
        return true
    }

    /**
     * Dispatches a light mode command to the active radar peripheral.
     * Automatically prunes flashing modes under StVZO regulations to [RadarLightMode.SOLID].
     * Mutates [_currentMode] and [RadarStateRepository.lightState] strictly when command dispatch succeeds (REQ-CON-031.2).
     */
    @JvmStatic
    fun setLightMode(mode: RadarLightMode): Boolean {
        val targetMode = resolveStvzoMode(mode)
        if (targetMode != mode) {
            Log.w(TAG, "Mode $mode is non-StVZO compliant; falling back to SOLID")
        }

        val device = synchronized(controllerLock) { activeRadarDevice }
        var dispatched = false
        if (device != null && _isLightControlAvailable.value) {
            dispatched = device.setLightMode(targetMode)
        }

        if (dispatched) {
            synchronized(controllerLock) {
                _currentMode.value = targetMode
                if (!isBrakeActive && targetMode != RadarLightMode.OFF) {
                    manualOffOverrideActive = false
                }
            }
            RadarStateRepository.updateLightState { it.copy(lightMode = targetMode, isAutoMode = _isAutoMode.value) }
            syncHardwareThreatFlashPolicy()
        }

        return dispatched
    }

    /**
     * User-initiated selection of Smart Auto mode (REQ-CON-031.3, REQ-CON-034, REQ-CON-059.1).
     */
    @JvmStatic
    @JvmOverloads
    fun setAutoMode(persist: Boolean = true) {
        val gen = selectionGeneration.incrementAndGet()
        val workoutCycling: Boolean
        val ctx: Context?
        synchronized(controllerLock) {
            removeScheduledCallbacks(activeHandler, debouncedDispatchRunnable)
            pendingTargetMode = null
            pendingAutoTransition = false
            pendingDebounceGen = 0L
            _controlMode.value = RadarLightControlMode.SMART_AUTOMATION
            _isAutoMode.value = true
            manualOffOverrideActive = false
            workoutCycling = isWorkoutActive && isCyclingSession
            ctx = appContext
        }
        if (persist) {
            // Arm pendingPersistedAutoMode before starting collectors so stale false cannot kill automation
            persistSelectionAsync(gen, isAuto = true, mode = null)
        }
        SmartRadarLightEngine.resumeAutomation()
        if (workoutCycling && ctx != null) {
            SmartRadarLightEngine.start(ctx)
        }
        RadarStateRepository.updateLightState { it.copy(isAutoMode = true, lightMode = _currentMode.value) }
        syncHardwareThreatFlashPolicy()
        Log.i(TAG, "User selected Automatik mode")
    }

    /**
     * User-initiated mode selection from Cockpit sheet (REQ-CON-031.3, REQ-CON-034).
     */
    @JvmStatic
    @JvmOverloads
    fun setManualLightMode(mode: RadarLightMode, persist: Boolean = true): Boolean {
        val gen = selectionGeneration.incrementAndGet()
        val targetMode = resolveStvzoMode(mode)
        synchronized(controllerLock) {
            removeScheduledCallbacks(activeHandler, debouncedDispatchRunnable)
            pendingTargetMode = null
            pendingAutoTransition = false
            pendingDebounceGen = 0L
            _controlMode.value = RadarLightControlMode.FIXED_WORKOUT_MODE
            _isAutoMode.value = false
            _preferredMode.value = targetMode
            manualOffOverrideActive = (targetMode == RadarLightMode.OFF)
        }
        if (persist) {
            persistSelectionAsync(gen, isAuto = false, mode = targetMode)
        }
        SmartRadarLightEngine.isAutomationEnabled = false
        SmartRadarLightEngine.onManualOverride(targetMode)
        val result = setLightMode(targetMode)
        RadarStateRepository.updateLightState { it.copy(isAutoMode = false, lightMode = _currentMode.value) }
        syncHardwareThreatFlashPolicy()
        return result
    }

    /**
     * Cycles through available radar tail light modes in canonical quick-switch order with ~400 ms hardware
     * command debouncing (`REQ-CON-031.8`, `REQ-CON-047.3`, `REQ-CON-059.2`, `ATT-8674`):
     * - Non-StVZO: `OFF -> AUTO -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH -> OFF`
     * - StVZO: `OFF -> AUTO -> SOLID -> OFF`
     */
    @JvmStatic
    fun cycleNextMode(): RadarLightSelection {
        val availableModes = RadarLightMode.getAvailableModes(_isStvzo.value)
        val nonOffModes = availableModes.filter { it != RadarLightMode.OFF }
        val currentIsAuto = _isAutoMode.value
        val currentExplicit = synchronized(controllerLock) { pendingTargetMode } ?: _currentMode.value

        if (currentIsAuto) {
            return applyDebouncedModeStep(nonOffModes.firstOrNull() ?: RadarLightMode.OFF)
        }

        if (currentExplicit == RadarLightMode.OFF) {
            return applyDebouncedAutoStep()
        }

        val currentIndex = nonOffModes.indexOf(currentExplicit)
        val nextMode = if (currentIndex in 0 until nonOffModes.lastIndex) {
            nonOffModes[currentIndex + 1]
        } else {
            RadarLightMode.OFF
        }
        return applyDebouncedModeStep(nextMode)
    }

    private fun applyDebouncedAutoStep(): RadarLightSelection {
        val gen = selectionGeneration.incrementAndGet()
        val previewMode = resolveStvzoMode(SmartRadarLightEngine.previewTargetMode())
        val updatedMode: RadarLightMode
        synchronized(controllerLock) {
            _controlMode.value = RadarLightControlMode.SMART_AUTOMATION
            _isAutoMode.value = true
            manualOffOverrideActive = false
            pendingTargetMode = null
            pendingAutoTransition = true
            pendingDebounceGen = gen
            val canPreview = !isBrakeActive && _isLightControlAvailable.value
            if (canPreview) {
                _currentMode.value = previewMode
            }
            updatedMode = _currentMode.value
            scheduleDelayedCallback(
                activeHandler, debouncedDispatchRunnable, DEBOUNCE_DELAY_MS, "debounced light mode dispatch"
            )
        }
        RadarStateRepository.updateLightState { it.copy(isAutoMode = true, lightMode = updatedMode) }
        return RadarLightSelection(isAuto = true, mode = updatedMode)
    }

    private fun applyDebouncedModeStep(targetMode: RadarLightMode): RadarLightSelection {
        val gen = selectionGeneration.incrementAndGet()
        synchronized(controllerLock) {
            _controlMode.value = RadarLightControlMode.FIXED_WORKOUT_MODE
            _isAutoMode.value = false
            _preferredMode.value = targetMode
            manualOffOverrideActive = (targetMode == RadarLightMode.OFF)
            pendingAutoTransition = false
            pendingTargetMode = targetMode
            pendingDebounceGen = gen
            _currentMode.value = targetMode
            scheduleDelayedCallback(
                activeHandler, debouncedDispatchRunnable, DEBOUNCE_DELAY_MS, "debounced light mode dispatch"
            )
        }
        SmartRadarLightEngine.isAutomationEnabled = false
        SmartRadarLightEngine.onManualOverride(targetMode)
        RadarStateRepository.updateLightState { it.copy(isAutoMode = false, lightMode = targetMode) }
        return RadarLightSelection(isAuto = false, mode = targetMode)
    }

    private fun flushDebouncedDispatch() {
        val target: RadarLightMode?
        val flushAuto: Boolean
        val flushGen: Long
        val workoutCycling: Boolean
        val ctx: Context?
        val brakeActive: Boolean
        synchronized(controllerLock) {
            target = pendingTargetMode
            flushAuto = pendingAutoTransition
            flushGen = pendingDebounceGen
            pendingTargetMode = null
            pendingAutoTransition = false
            pendingDebounceGen = 0L
            workoutCycling = isWorkoutActive && isCyclingSession
            ctx = appContext
            brakeActive = isBrakeActive
        }

        if (flushAuto) {
            persistSelectionAsync(flushGen, isAuto = true, mode = null)
            SmartRadarLightEngine.resumeAutomation()
            if (workoutCycling && ctx != null) {
                SmartRadarLightEngine.start(ctx)
            }
            RadarStateRepository.updateLightState { it.copy(isAutoMode = true, lightMode = _currentMode.value) }
            syncHardwareThreatFlashPolicy()
            return
        }

        val manualTarget = target ?: return
        val targetMode = resolveStvzoMode(manualTarget)
        persistSelectionAsync(flushGen, isAuto = false, mode = targetMode)
        if (brakeActive) return
        val device = synchronized(controllerLock) { activeRadarDevice }
        if (device != null && _isLightControlAvailable.value) {
            device.setLightMode(targetMode)
        }
        syncHardwareThreatFlashPolicy()
    }

    @VisibleForTesting
    fun flushDebounce() {
        flushDebouncedDispatch()
    }

    @VisibleForTesting
    internal fun setPersistenceScopeForTesting(scope: CoroutineScope) {
        persistenceScope = scope
    }

    private fun persistSelectionAsync(gen: Long, isAuto: Boolean, mode: RadarLightMode?) {
        val rawCtx = synchronized(controllerLock) { appContext } ?: runCatching {
            com.atrainingtracker.trainingtracker.TrainingApplication.getAppContext()
        }.getOrNull() ?: return
        val ctx = runCatching { rawCtx.applicationContext ?: rawCtx }.getOrNull() ?: return
        if (!TuningPreferencesDataStore.hasInitializedInstance()) {
            val filesDir = runCatching { ctx.filesDir }.getOrNull() ?: return
            if (filesDir.javaClass != java.io.File::class.java || filesDir.path.isNullOrEmpty()) return
        }
        synchronized(controllerLock) {
            if (selectionGeneration.get() != gen) return
            pendingPersistedAutoMode = isAuto
            pendingPersistedGeneration = gen
        }
        persistenceScope.launch {
            persistenceMutex.withLock {
                if (selectionGeneration.get() != gen) return@withLock
                try {
                    TuningPreferencesDataStore.getInstance(ctx).updateRadarLightSelection(isAuto, mode)
                } catch (_: Throwable) {
                    // Ignore isolated/mocked context failures
                } finally {
                    synchronized(controllerLock) {
                        if (pendingPersistedGeneration == gen) {
                            pendingPersistedAutoMode = null
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns the list of permitted modes, pruning flashing modes when StVZO hardware is indicated.
     */
    @JvmStatic
    fun getAvailableModes(): List<RadarLightMode> {
        return RadarLightMode.getAvailableModes(_isStvzo.value)
    }

    private data class ActiveLightConfig(
        val controlMode: RadarLightControlMode,
        val defaultMode: RadarLightMode
    ) {
        val isAutoMode: Boolean get() = controlMode == RadarLightControlMode.SMART_AUTOMATION
    }

    private fun resolveActiveConfig(context: Context?, syncEngine: Boolean = true): ActiveLightConfig {
        val ctx = context ?: synchronized(controllerLock) { appContext } ?: runCatching {
            com.atrainingtracker.trainingtracker.TrainingApplication.getAppContext()
        }.getOrNull()
        if (ctx != null && TuningPreferencesDataStore.hasInitializedInstance()) {
            try {
                val cfg = TuningPreferencesDataStore.getInstance(ctx).getTuningConfig()
                SmartBrakeLightDetector.isEnabled = cfg.radarBrakeLightEnabled
                val observedPolicy = RadarHardwareThreatFlashPolicy(
                    inOff = cfg.radarHardwareThreatFlashInOff,
                    inAuto = cfg.radarHardwareThreatFlashInAuto,
                    inFixed = cfg.radarHardwareThreatFlashInFixed
                )
                if (!RadarLightAtomicSaveLatch.shouldIgnoreStalePolicy(observedPolicy)) {
                    synchronized(controllerLock) {
                        _threatFlashInOff.value = observedPolicy.inOff
                        _threatFlashInAuto.value = observedPolicy.inAuto
                        _threatFlashInFixed.value = observedPolicy.inFixed
                    }
                }
                val resolvedDefault = if (cfg.radarLightControlMode == RadarLightControlMode.MANUAL) {
                    RadarLightMode.OFF
                } else {
                    cfg.radarLightDefaultMode
                }
                _controlMode.value = cfg.radarLightControlMode
                _isAutoMode.value = cfg.radarLightAutoMode
                _preferredMode.value = resolvedDefault
                if (syncEngine) {
                    if (cfg.radarLightAutoMode) {
                        SmartRadarLightEngine.clearManualOverrideForExternalAuto()
                    }
                    SmartRadarLightEngine.isAutomationEnabled = cfg.radarLightAutoMode
                }
                return ActiveLightConfig(cfg.radarLightControlMode, resolvedDefault)
            } catch (_: Throwable) {
                // Fallback to headless state flows in isolated JVM tests
            }
        }
        val control = _controlMode.value
        val preferred = _preferredMode.value
        if (syncEngine) {
            val isAuto = (control == RadarLightControlMode.SMART_AUTOMATION)
            if (isAuto) {
                SmartRadarLightEngine.clearManualOverrideForExternalAuto()
            }
            SmartRadarLightEngine.isAutomationEnabled = isAuto
        }
        return ActiveLightConfig(control, preferred)
    }

    private fun activateCyclingWorkout(context: Context?, preserveExistingMode: Boolean) {
        val config = resolveActiveConfig(context)
        if (!preserveExistingMode) {
            synchronized(controllerLock) {
                manualOffOverrideActive = (config.controlMode == RadarLightControlMode.FIXED_WORKOUT_MODE &&
                    config.defaultMode == RadarLightMode.OFF)
            }
            if (config.controlMode == RadarLightControlMode.MANUAL || (!config.isAutoMode && config.defaultMode == RadarLightMode.OFF)) {
                Log.d(TAG, "Radar light control is MANUAL/OFF; skipping automatic mode dispatch")
            } else if (config.isAutoMode) {
                _isAutoMode.value = true
                RadarStateRepository.updateLightState { it.copy(isAutoMode = true) }
            } else {
                _isAutoMode.value = false
                setLightMode(config.defaultMode)
                SmartRadarLightEngine.onManualOverride(config.defaultMode)
                RadarStateRepository.updateLightState { it.copy(isAutoMode = false, lightMode = config.defaultMode) }
            }
        } else if (!config.isAutoMode && config.controlMode != RadarLightControlMode.MANUAL) {
            if (_currentMode.value == RadarLightMode.OFF && config.defaultMode != RadarLightMode.OFF) {
                setLightMode(config.defaultMode)
            }
        }
        val ctx = context?.applicationContext ?: synchronized(controllerLock) { appContext }
        val isLightAvailable = _isLightControlAvailable.value
        if (ctx != null && isLightAvailable && SmartBrakeLightDetector.isEnabled && !SmartBrakeLightDetector.isAutoBypassed) {
            SmartBrakeLightDetector.startListening(ctx)
        }
        if (ctx != null && config.isAutoMode) {
            SmartRadarLightEngine.start(ctx)
        }
        syncHardwareThreatFlashPolicy()
    }

    /**
     * Workout start hook (REQ-CON-031.4, REQ-CON-034, REQ-CON-035.7, REQ-CON-065.2).
     */
    @JvmStatic
    @JvmOverloads
    fun onWorkoutStarted(context: Context? = null, isCycling: Boolean = true) {
        synchronized(controllerLock) {
            isWorkoutSessionOpen = true
            isWorkoutActive = true
            isCyclingSession = isCycling
            if (context != null) {
                appContext = context.applicationContext
            }
            if (!isCycling) {
                Log.d(TAG, "Non-cycling workout started; skipping radar light and brake detection")
                return
            }
        }
        activateCyclingWorkout(context, preserveExistingMode = false)
    }

    /**
     * Workout pause hook: stops IMU and ambient light listening, clears pending brake holds,
     * and reverts from active brake light to pre-brake mode outside [controllerLock].
     * Preserves [isWorkoutSessionOpen], [isCyclingSession], and [appContext] across pauses.
     */
    @JvmStatic
    fun onWorkoutPaused() {
        val modeToRestore: RadarLightMode?
        val flushedTarget: RadarLightMode?
        val flushedAuto: Boolean
        val flushedGen: Long
        val wasCycling: Boolean
        val ctx: Context?
        synchronized(controllerLock) {
            wasCycling = isCyclingSession
            ctx = appContext
            isWorkoutActive = false
            modeToRestore = if (isBrakeActive) preBrakeMode else null
            isBrakeActive = false
            brakeEpoch++
            brakeHoldUntilRealtimeMs = 0L
            flushedTarget = pendingTargetMode
            flushedAuto = pendingAutoTransition
            flushedGen = pendingDebounceGen
            pendingTargetMode = null
            pendingAutoTransition = false
            pendingDebounceGen = 0L
            removeScheduledCallbacks(activeHandler, brakeHoldRunnable, debouncedDispatchRunnable)
        }
        when {
            flushedAuto -> {
                persistSelectionAsync(flushedGen, isAuto = true, mode = null)
                SmartRadarLightEngine.resumeAutomation()
                if (wasCycling && ctx != null) SmartRadarLightEngine.start(ctx)
                RadarStateRepository.updateLightState { it.copy(isAutoMode = true, lightMode = _currentMode.value) }
                syncHardwareThreatFlashPolicy()
            }
            flushedTarget != null -> {
                val targetMode = resolveStvzoMode(flushedTarget)
                persistSelectionAsync(flushedGen, isAuto = false, mode = targetMode)
                setLightMode(targetMode)
                syncHardwareThreatFlashPolicy()
            }
            modeToRestore != null -> setLightMode(modeToRestore)
        }
        SmartBrakeLightDetector.stopListening()
        SmartRadarLightEngine.onWorkoutPaused()
    }

    /**
     * Workout resume hook: re-evaluates live [BANALService] cycling state when [isCycling] is `null`,
     * resumes IMU and ambient light listening, and preserves current active light mode (`REQ-CON-065.2`).
     */
    @JvmStatic
    @JvmOverloads
    fun onWorkoutResumed(context: Context? = null, isCycling: Boolean? = null) {
        val cycling = isCycling ?: resolveCyclingForResume(synchronized(controllerLock) { isCyclingSession })
        synchronized(controllerLock) {
            isWorkoutSessionOpen = true
            isWorkoutActive = true
            isCyclingSession = cycling
            if (context != null) {
                appContext = context.applicationContext
            }
        }
        if (!cycling) {
            Log.d(TAG, "Non-cycling workout resumed; skipping radar light and brake detection")
            return
        }
        activateCyclingWorkout(context, preserveExistingMode = true)
    }

    /**
     * Synchronizes cycling session state when active sport or connected sensors change mid-workout
     * (`REQ-CON-065.2`). No-op outside an open workout (`!isWorkoutSessionOpen`).
     * Never registers sensors while paused, and on `BIKE -> RUN` demotion clears brake hold and turns
     * tail light OFF (unless `MANUAL`) while preserving [isWorkoutSessionOpen]/[isWorkoutActive]/[appContext]
     * for subsequent `RUN -> BIKE` brick transitions.
     */
    @JvmStatic
    @JvmOverloads
    fun onActiveSportTypeChanged(context: Context?, isCycling: Boolean, isPaused: Boolean = false) {
        val promote: Boolean
        val demote: Boolean
        val ctx: Context?
        synchronized(controllerLock) {
            if (!isWorkoutSessionOpen) return
            if (context != null) {
                appContext = context.applicationContext
            }
            val wasCycling = isCyclingSession
            val effectivelyPaused = isPaused || !isWorkoutActive
            isCyclingSession = isCycling
            if (wasCycling == isCycling) return
            ctx = appContext
            if (!isCycling) {
                isBrakeActive = false
                brakeEpoch++
                brakeHoldUntilRealtimeMs = 0L
                preBrakeMode = RadarLightMode.OFF
                pendingTargetMode = null
                pendingAutoTransition = false
                pendingDebounceGen = 0L
                removeScheduledCallbacks(activeHandler, brakeHoldRunnable, debouncedDispatchRunnable)
                demote = true
                promote = false
            } else {
                demote = false
                promote = !effectivelyPaused
            }
        }
        if (demote) {
            SmartBrakeLightDetector.stopListening()
            SmartBrakeLightDetector.resetMotionState()
            SmartRadarLightEngine.stop()
            val config = resolveActiveConfig(context ?: ctx, syncEngine = false)
            if (config.controlMode != RadarLightControlMode.MANUAL) {
                setLightMode(RadarLightMode.OFF)
            }
        } else if (promote) {
            activateCyclingWorkout(context ?: ctx, preserveExistingMode = false)
        }
    }

    /**
     * Workout finish/stop hook: cancels pending holds, stops sensor listening,
     * and reverts tail light to OFF unless control mode is [RadarLightControlMode.MANUAL].
     */
    @JvmStatic
    @JvmOverloads
    fun onWorkoutStopped(context: Context? = null) {
        synchronized(controllerLock) {
            isWorkoutSessionOpen = false
            isWorkoutActive = false
            isCyclingSession = false
            isBrakeActive = false
            manualOffOverrideActive = false
            brakeEpoch++
            brakeHoldUntilRealtimeMs = 0L
            preBrakeMode = RadarLightMode.OFF
            pendingTargetMode = null
            pendingAutoTransition = false
            pendingDebounceGen = 0L
            removeScheduledCallbacks(activeHandler, brakeHoldRunnable, debouncedDispatchRunnable)
        }
        SmartBrakeLightDetector.stopListening()
        SmartBrakeLightDetector.resetMotionState()
        SmartRadarLightEngine.stop()
        val config = resolveActiveConfig(context, syncEngine = false)
        if (config.controlMode != RadarLightControlMode.MANUAL) {
            setLightMode(RadarLightMode.OFF)
            val device = synchronized(controllerLock) { activeRadarDevice }
            device?.disconnectLight()
        }
        synchronized(controllerLock) {
            appContext = null
        }
    }

    /**
     * Triggers priority deceleration brake light or schedules 2.0s post-brake hold (REQ-CON-035.3, REQ-CON-035.4, REQ-CON-056.4).
     *
     * Dispatches [setLightMode] strictly OUTSIDE [controllerLock] with a monotonic [brakeEpoch] guard
     * so concurrent [onWorkoutPaused]/[onWorkoutStopped] transitions cannot be overwritten.
     */
    @JvmStatic
    @JvmOverloads
    fun triggerBrakeLight(
        active: Boolean,
        brakeMode: RadarLightMode = RadarLightMode.DAY_FLASH,
        nowMs: Long = safeElapsedRealtime()
    ): Boolean {
        val targetBrakeMode: RadarLightMode
        val expectedEpoch: Long
        synchronized(controllerLock) {
            if (_hasHardwareBrakeSensor.value) {
                Log.d(TAG, "Hardware brake sensor present; software trigger bypassed")
                return false
            }

            if (active) {
                removeScheduledCallbacks(activeHandler, brakeHoldRunnable)

                if (!isBrakeActive) {
                    preBrakeMode = _currentMode.value
                    isBrakeActive = true
                }
                brakeHoldUntilRealtimeMs = nowMs + POST_BRAKE_HOLD_DURATION_MS
                expectedEpoch = ++brakeEpoch

                val isDarkEnvironment = SmartRadarLightEngine.isTunnelActive ||
                    (SmartRadarLightEngine.currentSolarProfile == SolarElevationCalculator.SolarProfile.DUSK_NIGHT) ||
                    (preBrakeMode == RadarLightMode.NIGHT_FLASH)

                targetBrakeMode = if (_isStvzo.value || isDarkEnvironment) {
                    RadarLightMode.SOLID
                } else {
                    brakeMode
                }
            } else {
                if (isBrakeActive) {
                    brakeHoldUntilRealtimeMs = nowMs + POST_BRAKE_HOLD_DURATION_MS
                    scheduleDelayedCallback(
                        activeHandler, brakeHoldRunnable, POST_BRAKE_HOLD_DURATION_MS, "post-brake hold restore"
                    )
                }
                return true
            }
        }

        // Dispatch strictly outside controllerLock, verifying no concurrent pause/stop/unregister invalidated this brake epoch
        val stillValid = synchronized(controllerLock) { isBrakeActive && brakeEpoch == expectedEpoch }
        if (!stillValid) return false
        return setLightMode(targetBrakeMode)
    }

    /**
     * Evaluates whether post-brake hold window has expired and restores pre-brake operating mode (REQ-CON-035.3, REQ-CON-056.4).
     * Dispatches mode restoration and [SmartRadarLightEngine.evaluateAndDispatch] strictly outside [controllerLock].
     */
    @JvmStatic
    @JvmOverloads
    fun checkAndRestorePreBrakeMode(nowMs: Long = safeElapsedRealtime()): Boolean {
        val modeToRestore: RadarLightMode = synchronized(controllerLock) {
            if (!isBrakeActive) return false
            if (nowMs < brakeHoldUntilRealtimeMs) return false
            isBrakeActive = false
            brakeEpoch++
            preBrakeMode
        }
        return if (SmartRadarLightEngine.isAutomationEnabled && !SmartRadarLightEngine.isManualOverridden) {
            Log.i(TAG, "Post-brake 2.0s hold expired; immediately evaluating automatic mode")
            SmartRadarLightEngine.evaluateAndDispatchInternal(nowMs, forceImmediate = true)
        } else {
            val restored = setLightMode(modeToRestore)
            Log.i(TAG, "Post-brake 2.0s hold expired; restored pre-brake mode: $modeToRestore")
            restored
        }
    }

    /**
     * Checks if a device model string indicates a Garmin Varia RearVue 820 unit with onboard hardware brake sensor (REQ-CON-035.5).
     */
    @JvmStatic
    fun isRearVue820Model(model: String?): Boolean {
        if (model == null) return false
        val upper = model.uppercase(Locale.US)
        return upper.contains("010-03180") ||
            upper.contains("REARVUE 820") ||
            upper.contains("REARVUE820")
    }

    /**
     * Resets controller state for unit test isolation.
     */
    @JvmStatic
    fun reset() {
        synchronized(controllerLock) {
            activeRadarDevice = null; isWorkoutSessionOpen = false; isWorkoutActive = false
            isCyclingSession = false; appContext = null
            _isLightControlAvailable.value = false; _isStvzo.value = false; _hasHardwareBrakeSensor.value = false
            _isAutoBypassed.value = false; _supportsHardwareThreatFlash.value = false
            _threatFlashInOff.value = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF
            _threatFlashInAuto.value = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO
            _threatFlashInFixed.value = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED
            lastSyncedThreatFlash = null; lastSyncedThreatFlashDevice = null
            _controlMode.value = TuningPreferencesDefaults.RADAR_LIGHT_CONTROL_MODE
            _isAutoMode.value = TuningPreferencesDefaults.RADAR_LIGHT_AUTO_MODE
            _preferredMode.value = TuningPreferencesDefaults.RADAR_LIGHT_DEFAULT_MODE
            _currentMode.value = RadarLightMode.OFF; isBrakeActive = false; preBrakeMode = RadarLightMode.OFF
            manualOffOverrideActive = false
            brakeHoldUntilRealtimeMs = 0L; brakeEpoch++
            pendingTargetMode = null; pendingAutoTransition = false; pendingDebounceGen = 0L
            pendingPersistedAutoMode = null; pendingPersistedGeneration = 0L
            RadarLightAtomicSaveLatch.resetLocked()
            persistenceScope.coroutineContext.cancelChildren()
            defaultPersistenceScope.coroutineContext.cancelChildren()
            persistenceScope = defaultPersistenceScope; selectionGeneration.set(0L)
            removeScheduledCallbacks(activeHandler, brakeHoldRunnable, debouncedDispatchRunnable)
            handlerOverride = null
        }
        SmartBrakeLightDetector.stopListening()
        SmartBrakeLightDetector.reset()
        SmartRadarLightEngine.reset()
        RadarStateRepository.updateLightState {
            RadarLightState(
                lightMode = RadarLightMode.OFF,
                isLightControlSupported = false,
                isAutoMode = TuningPreferencesDefaults.RADAR_LIGHT_AUTO_MODE
            )
        }
    }
}

private fun syncBrakeDetectorForRegistration(
    hasHardwareBrakeSensor: Boolean,
    lightSupported: Boolean,
    workoutCycling: Boolean,
    ctx: Context?
) {
    SmartBrakeLightDetector.isAutoBypassed = hasHardwareBrakeSensor
    if (hasHardwareBrakeSensor || !lightSupported) {
        SmartBrakeLightDetector.stopListening()
    } else if (workoutCycling && SmartBrakeLightDetector.isEnabled && ctx != null) {
        SmartBrakeLightDetector.startListening(ctx)
    }
}

private fun removeScheduledCallbacks(handler: Handler?, vararg runnables: Runnable) {
    val h = handler ?: return
    for (runnable in runnables) h.removeCallbacks(runnable)
}

private fun scheduleDelayedCallback(
    handler: Handler?,
    runnable: Runnable,
    delayMs: Long,
    label: String
): Boolean {
    if (handler == null) {
        if (Build.VERSION.SDK_INT != 0) {
            Log.w("RadarLightController", "Main looper handler unavailable; skipped $label")
        }
        return false
    }
    handler.removeCallbacks(runnable)
    val posted = handler.postDelayed(runnable, delayMs)
    if (!posted) {
        Log.w("RadarLightController", "Handler.postDelayed returned false for $label (delayMs=$delayMs)")
    }
    return posted
}

private const val NANOS_PER_MS = 1_000_000L

private fun hasConnectedRadarDevice(hasActiveDevice: Boolean): Boolean =
    hasActiveDevice ||
        RadarStateRepository.getThreatState(RadarSource.BLE).connectionState == RadarConnectionState.CONNECTED ||
        RadarStateRepository.getThreatState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED

private fun resolveCyclingForResume(fallbackCyclingSession: Boolean): Boolean {
    val liveSport = runCatching { BANALService.getActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
    val authSport = runCatching { BANALService.getAuthoritativeActiveBSportType() }.getOrDefault(BSportType.UNKNOWN)
    val locked = runCatching { BANALService.isActiveUserSportLocked() }.getOrDefault(false)
    return when {
        liveSport == BSportType.BIKE -> true
        liveSport == BSportType.RUN || liveSport == BSportType.CONFLICT -> false
        authSport == BSportType.CONFLICT || authSport == BSportType.RUN -> false
        locked -> false
        else -> fallbackCyclingSession
    }
}

@Suppress("TooGenericExceptionCaught")
private fun safeElapsedRealtime(): Long = try {
    SystemClock.elapsedRealtime()
} catch (_: Throwable) {
    System.nanoTime() / NANOS_PER_MS
}
