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

package com.atrainingtracker.trainingtracker.audio.radar

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.RadarThreatState
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Audio preview simulation scenarios for settings testing (REQ-TRK-065.5).
 */
enum class RadarAudioPreviewType {
    CENTERED,
    PASSING,
    SLOW,
    FAST,
    LANE_CHANGE
}

/**
 * State-transition alert manager coordinating radar acoustic chimes and haptic feedback (REQ-TRK-063.1, REQ-TRK-064).
 *
 * Observes [RadarStateRepository.radarState] flow in [com.atrainingtracker.trainingtracker.tracker.TrackerService]
 * to deliver reliable alerts during active tracking including screen-off and background execution.
 *
 * Coordinates 1-tap audio snooze, peloton light mode audio sync, and smart urban congestion suppression (REQ-TRK-064).
 *
 * Manages transient background audio ducking ([AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK], REQ-TRK-063.4)
 * and temporary hardware speaker volume boost with guaranteed auto-restore (REQ-TRK-063.3).
 */
class RadarAlertManager @JvmOverloads constructor(
    private val context: Context,
    private val tuningDataStore: TuningPreferencesDataStore? = null,
    audioSynthesizer: RadarAudioSynthesizer? = null,
    audioManager: AudioManager? = null,
    vibrator: Vibrator? = null,
    handler: Handler? = null,
    private val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val timeProvider: () -> Long = DEFAULT_TIME_PROVIDER
) : AutoCloseable {

    companion object {
        private const val TAG = "RadarAlertManager"

        /**
         * Canonical monotonic time provider using [SystemClock.elapsedRealtime] with JVM test fallback (REQ-TRK-063.1).
         */
        @Suppress("TooGenericExceptionCaught")
        val DEFAULT_TIME_PROVIDER: () -> Long = {
            try {
                SystemClock.elapsedRealtime()
            } catch (_: Throwable) {
                System.nanoTime() / 1_000_000L
            }
        }

        const val CHIME_DURATION_MS: Long = 350L
        const val DEBOUNCE_COOLDOWN_MS: Long = 800L
        const val URBAN_CONGESTION_DURATION_MS: Long = 30_000L
        const val URBAN_CLEAR_DURATION_MS: Long = 20_000L
        const val URBAN_SPEED_THRESHOLD_MPS: Float = 5.0f
        const val LANE_CHANGE_COOLDOWN_MS: Long = 3000L

        @Volatile
        @JvmStatic
        var activeInstance: RadarAlertManager? = null
            internal set

        private val previewLock = Any()
        private var previewGeneration: Long = 0L

        @Volatile
        private var previewSynthesizer: RadarAudioSynthesizer? = null

        @Volatile
        private var previewAudioController: RadarAudioFocusBoostController? = null

        @VisibleForTesting
        internal var previewSynthesizerFactory: (Context, AudioManager?) -> RadarAudioSynthesizer =
            { ctx, am -> RadarAudioSynthesizer(ctx, am) }

        @VisibleForTesting
        internal var previewAudioManagerProvider: (Context) -> AudioManager? =
            { ctx -> ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

        @VisibleForTesting
        internal var previewHandlerProvider: () -> Handler? = { createMainHandlerOrNull() }

        @VisibleForTesting
        internal fun resetPreviewTestHooks() {
            releasePreviewSynthesizer()
            previewSynthesizerFactory = { ctx, am -> RadarAudioSynthesizer(ctx, am) }
            previewAudioManagerProvider = { ctx -> ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
            previewHandlerProvider = { createMainHandlerOrNull() }
        }

        @Suppress("TooGenericExceptionCaught")
        private fun createMainHandlerOrNull(): Handler? = try {
            Handler(Looper.getMainLooper())
        } catch (_: Throwable) {
            null
        }

        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun releasePreviewSynthesizer() {
            val synthToClose: RadarAudioSynthesizer?
            val controllerToRestore: RadarAudioFocusBoostController?
            synchronized(previewLock) {
                previewGeneration++
                synthToClose = previewSynthesizer
                previewSynthesizer = null
                controllerToRestore = previewAudioController
                previewAudioController = null
            }
            try {
                controllerToRestore?.cancelAndRestore(bumpEpoch = true)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to restore preview audio state", t)
            }
            try {
                synthToClose?.close()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to release preview synthesizer", t)
            }
        }

        @JvmStatic
        fun toggleRadarAudioSnooze() = RadarSnoozeController.toggleRadarAudioSnooze()

        fun snooze(mode: RadarAudioSnoozeMode) = RadarSnoozeController.snooze(mode)

        fun resumeAudio() = RadarSnoozeController.resumeAudio()

        /**
         * Standalone preview playback for Radar Settings UI (REQ-TRK-065.5).
         *
         * Normalizes [context] to `applicationContext` (preventing Activity leaks), constructs
         * cached preview resources outside [previewLock] guarded by [previewGeneration], and
         * applies transient audio focus + speaker volume boost/restore parity when [activeInstance] is null.
         */
        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun playAudioPreview(context: Context, type: RadarAudioPreviewType, config: TuningConfig) {
            val instance = activeInstance
            if (instance != null) {
                instance.playPreview(type)
            } else {
                playStandalonePreview(context, type, config)
            }
        }

        @Suppress("TooGenericExceptionCaught")
        private fun playStandalonePreview(context: Context, type: RadarAudioPreviewType, config: TuningConfig) {
            try {
                val appContext = context.applicationContext ?: context
                val resolved = acquirePreviewResources(appContext) ?: return
                val (synth, controller, previewEpoch) = resolved
                val vol = (config.radarAlertVolume / 100f).coerceIn(0.1f, 1.0f)
                val route = config.radarAudioRoute
                val hasHeadphones = synth.isHeadphonesOrBluetoothConnected()
                val isSpeaker = route == RadarAudioRoute.FORCE_SPEAKER ||
                    (route == RadarAudioRoute.SYSTEM_DEFAULT && !hasHeadphones)
                val prepared = controller.prepareAndScheduleRestore(
                    expectedEpoch = previewEpoch,
                    audioAttributes = synth.audioAttributes,
                    shouldBoostSpeaker = config.radarSpeakerBoost && isSpeaker,
                    volumePercent = config.radarAlertVolume
                )
                if (prepared) {
                    dispatchPreviewTone(synth, type, vol, route, config.radarTrafficOrientation, hasHeadphones)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Audio preview playback failed", t)
            }
        }

        private fun acquirePreviewResources(
            appContext: Context
        ): Triple<RadarAudioSynthesizer, RadarAudioFocusBoostController, Long>? {
            val initial = synchronized(previewLock) {
                val synth = previewSynthesizer
                val ctrl = previewAudioController
                if (synth != null && ctrl != null) return Triple(synth, ctrl, ctrl.currentEpoch())
                Triple(previewGeneration, synth, ctrl)
            }
            val (gen, existingSynth, existingCtrl) = initial
            // Synthesize off-lock so releasePreviewSynthesizer() on Main onDispose never blocks.
            val am = previewAudioManagerProvider(appContext)
            val createdSynth = existingSynth ?: previewSynthesizerFactory(appContext, am)
            val createdCtrl = existingCtrl ?: RadarAudioFocusBoostController(am, previewHandlerProvider())
            var staleNewSynth: RadarAudioSynthesizer? = null
            val installed = synchronized(previewLock) {
                if (previewGeneration != gen) {
                    if (existingSynth == null) staleNewSynth = createdSynth
                    null
                } else {
                    val finalSynth = previewSynthesizer ?: createdSynth.also { previewSynthesizer = it }
                    if (existingSynth == null && finalSynth !== createdSynth) staleNewSynth = createdSynth
                    val finalCtrl = previewAudioController ?: createdCtrl.also { previewAudioController = it }
                    Triple(finalSynth, finalCtrl, finalCtrl.currentEpoch())
                }
            }
            staleNewSynth?.let { runCatching { it.close() } }
            return installed
        }

        private fun dispatchPreviewTone(
            synth: RadarAudioSynthesizer,
            type: RadarAudioPreviewType,
            vol: Float,
            route: RadarAudioRoute,
            orientation: RadarTrafficOrientation,
            hasHeadphones: Boolean
        ) {
            when (type) {
                RadarAudioPreviewType.CENTERED -> synth.playApproach(vol, route)
                RadarAudioPreviewType.PASSING -> {
                    val offset = if (orientation == RadarTrafficOrientation.RIGHT_HAND) -2.0f else 2.0f
                    val (leftGain, rightGain) = RadarSpatialAudioMath.computeStereoGains(
                        offset, orientation, true, route, hasHeadphones
                    )
                    synth.playApproach(vol, route, leftGain, rightGain, 1.0f)
                }
                RadarAudioPreviewType.SLOW -> {
                    val pitch = RadarSpatialAudioMath.computeSpeedPitch(3.0f, true)
                    synth.playApproach(vol, route, 1.0f, 1.0f, pitch)
                }
                RadarAudioPreviewType.FAST -> {
                    val pitch = RadarSpatialAudioMath.computeSpeedPitch(28.0f, true)
                    synth.playApproach(vol, route, 1.0f, 1.0f, pitch)
                }
                RadarAudioPreviewType.LANE_CHANGE -> {
                    val offset = if (orientation == RadarTrafficOrientation.RIGHT_HAND) -2.0f else 2.0f
                    val (leftGain, rightGain) = RadarSpatialAudioMath.computeStereoGains(
                        offset, orientation, true, route, hasHeadphones
                    )
                    synth.playLaneChangeTick(vol * 0.7f, route, leftGain, rightGain)
                }
            }
        }
    }

    private val stateLock = Any()

    @Volatile
    private var isReleased = false

    private val actualDataStore: TuningPreferencesDataStore? by lazy {
        tuningDataStore ?: try {
            TuningPreferencesDataStore.getInstance(context)
        } catch (_: Throwable) {
            null
        }
    }

    @Volatile
    private var cachedConfig: TuningPreferencesConfigSnapshot = loadConfigSnapshot()

    private var configJob: Job? = null

    init {
        actualDataStore?.let { store ->
            configJob = coroutineScope.launch {
                try {
                    store.tuningConfigFlow.collect { cfg ->
                        cachedConfig = mapConfigSnapshot(cfg)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Error collecting tuningConfigFlow", t)
                }
            }
        }
    }

    private val audioManager: AudioManager? = audioManager
        ?: (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)

    private val vibrator: Vibrator? = vibrator
        ?: (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    private val synthesizer: RadarAudioSynthesizer = audioSynthesizer
        ?: RadarAudioSynthesizer(context, this.audioManager)

    private val handler: Handler? = handler ?: createMainHandlerOrNull()

    private val audioFocusBoostController = RadarAudioFocusBoostController(
        audioManager = this.audioManager,
        handler = this.handler,
        chimeDurationMs = CHIME_DURATION_MS
    )

    private var observationJob: Job? = null
    private var lightObservationJob: Job? = null

    // State tracking (protected strictly by leaf stateLock)
    private var lastThreatLevel: ThreatLevel = ThreatLevel.NONE
    private var lastConnectionState: RadarConnectionState = RadarConnectionState.DISCONNECTED
    private var lastAlertTimestampMs: Long = 0L

    // Urban congestion tracking state (REQ-TRK-064.5)
    private var isUrbanSuppressionActive: Boolean = false
    private var urbanCongestionStartTimeMs: Long? = null
    private var urbanClearStartTimeMs: Long? = null

    // Spatial target tracking state (REQ-TRK-065.3, REQ-TRK-105.2/.3)
    data class LaneTrackState(
        var previousOffsetMeters: Float?,
        var lastTickTimestampMs: Long = 0L,
        var hasTriggeredTick: Boolean = false,
        var wasInRiderLane: Boolean = false
    )
    private val laneTrackStates = mutableMapOf<Int, LaneTrackState>()

    @VisibleForTesting
    internal fun isStateLockHeld(): Boolean = Thread.holdsLock(stateLock)

    @VisibleForTesting
    internal fun laneTrackStateCount(): Int = synchronized(stateLock) { laneTrackStates.size }

    @VisibleForTesting
    internal fun isConfigJobCancelled(): Boolean = synchronized(stateLock) { configJob?.isCancelled == true }

    /**
     * Starts observing orthogonal [RadarStateRepository.threatState] and [RadarStateRepository.lightState]
     * streams (zero [RadarStateRepository.snoozeState] wakeups, REQ-CON-056.3).
     */
    fun start() {
        synchronized(stateLock) {
            if (isReleased || observationJob?.isActive == true) return
            activeInstance = this
            observationJob = coroutineScope.launch {
                RadarStateRepository.threatState.collectLatest { state ->
                    onThreatStateUpdated(state)
                }
            }
            lightObservationJob = coroutineScope.launch {
                RadarStateRepository.lightState
                    .map { it.lightMode }
                    .distinctUntilChanged()
                    .collectLatest { mode ->
                        onLightModeUpdated(mode)
                    }
            }
        }
    }

    /**
     * Stops state observation without destroying synthesized audio tracks.
     * Enforces depth-1 locking: releases [stateLock] before cancelling jobs and restoring audio.
     */
    fun stop() {
        val obsJob: Job?
        val lightJob: Job?
        synchronized(stateLock) {
            if (activeInstance === this) activeInstance = null
            obsJob = observationJob
            observationJob = null
            lightJob = lightObservationJob
            lightObservationJob = null
            laneTrackStates.clear()
        }
        obsJob?.cancel()
        lightJob?.cancel()
        audioFocusBoostController.cancelAndRestore(bumpEpoch = true)
    }

    /** Activates 1-tap temporary audio snooze (REQ-TRK-064.1). */
    fun snooze(mode: RadarAudioSnoozeMode) = RadarSnoozeController.snooze(mode)

    /** Resumes normal audio alerts, clearing any active snooze (REQ-TRK-064.3). */
    fun resumeAudio() = RadarSnoozeController.resumeAudio()

    /** Handlebar / remote shifter button toggle: alternates between 15m snooze and resume (REQ-TRK-064.3). */
    fun toggleSnooze() = RadarSnoozeController.toggleRadarAudioSnooze()

    /** Executes interactive audio preview for settings configuration (REQ-TRK-065.5). */
    fun playPreview(type: RadarAudioPreviewType) {
        val (config, epoch) = synchronized(stateLock) {
            if (isReleased) return
            Pair(getCurrentConfig(), audioFocusBoostController.currentEpoch())
        }
        val hasHeadphones = synthesizer.isHeadphonesOrBluetoothConnected()
        playChime(config, epoch, hasHeadphones) { vol, route ->
            dispatchPreviewTone(synthesizer, type, vol, route, config.trafficOrientation, hasHeadphones)
        }
    }

    /**
     * Handles distinct tail-light mode changes from [RadarStateRepository.lightState] (REQ-CON-056.3, REQ-TRK-064.4).
     */
    fun onLightModeUpdated(lightMode: RadarLightMode) {
        val config = synchronized(stateLock) {
            if (isReleased) return
            getCurrentConfig()
        }
        val isPelotonLight = RadarLightController.currentMode.value == RadarLightMode.PELOTON ||
            lightMode == RadarLightMode.PELOTON
        RadarSnoozeController.setPelotonSyncActive(config.pelotonAudioSync && isPelotonLight)
        RadarSnoozeController.onLightModeChanged(lightMode)
    }

    /**
     * Evaluates orthogonal [RadarThreatState] transitions without subscribing to snooze ticks (REQ-CON-056.3).
     */
    fun onThreatStateUpdated(state: RadarThreatState) {
        evaluateThreatAndLight(
            currentThreat = state.overallThreatLevel,
            currentConn = state.connectionState,
            targets = state.targets,
            lightMode = RadarStateRepository.lightState.value.lightMode,
            notifyCombinedState = null
        )
    }

    /**
     * Evaluates state transitions and fires debounced alerts.
     */
    fun onRadarStateUpdated(state: RadarState) {
        evaluateThreatAndLight(
            currentThreat = state.overallThreatLevel,
            currentConn = state.connectionState,
            targets = state.targets,
            lightMode = state.lightMode,
            notifyCombinedState = state
        )
    }

    private fun evaluateThreatAndLight(
        currentThreat: ThreatLevel,
        currentConn: RadarConnectionState,
        targets: List<RadarTarget>,
        lightMode: RadarLightMode,
        notifyCombinedState: RadarState?
    ) {
        // Phase 0 (stateLock, pure in-memory): snapshot config, epoch, and update urban congestion timers.
        val phase0 = synchronized(stateLock) {
            if (isReleased) return
            val now = timeProvider()
            val config = getCurrentConfig()
            val epoch = audioFocusBoostController.currentEpoch()
            val isPelotonLight = RadarLightController.currentMode.value == RadarLightMode.PELOTON ||
                lightMode == RadarLightMode.PELOTON
            val pelotonSuppressed = config.pelotonAudioSync && isPelotonLight
            val urbanMuteDelta = updateUrbanCongestionLocked(now, targets, config.smartUrbanMute)
            Phase0Snapshot(now, config, epoch, pelotonSuppressed, urbanMuteDelta)
        }

        try {
            // Phase 1 (unlocked): synchronize RadarSnoozeController & read suppression flags.
            RadarSnoozeController.setPelotonSyncActive(phase0.pelotonSuppressed)
            phase0.urbanMuteDelta?.let { RadarSnoozeController.setUrbanMuteActive(it) }
            val routineSuppressed = isRoutineAlertSuppressed()
            val fastSuppressed = isFastThreatAlertSuppressed()

            // Phase 2 (stateLock, pure in-memory): update lane states & evaluate alert transitions.
            val phase2 = synchronized(stateLock) {
                if (isReleased || audioFocusBoostController.currentEpoch() != phase0.epoch) {
                    null
                } else {
                    evaluateTransitionsLocked(
                        now = phase0.now,
                        config = phase0.config,
                        currentThreat = currentThreat,
                        currentConn = currentConn,
                        targets = targets,
                        routineSuppressed = routineSuppressed
                    )
                }
            }

            // Phase 3 (unlocked, epoch-guarded): dispatch haptic & audio IPC outside stateLock.
            if (phase2 != null) {
                dispatchPhase3Alerts(phase0, phase2, routineSuppressed, fastSuppressed)
            }
        } finally {
            if (notifyCombinedState != null) {
                RadarSnoozeController.onRadarStateUpdated(notifyCombinedState)
            } else {
                RadarSnoozeController.onThreatLevelChanged(currentThreat)
            }
        }
    }

    private fun dispatchPhase3Alerts(
        phase0: Phase0Snapshot,
        phase2: Phase2Decision,
        routineSuppressed: Boolean,
        fastSuppressed: Boolean
    ) {
        for (tick in phase2.pendingLaneTicks) {
            if (isReleased || audioFocusBoostController.currentEpoch() != phase0.epoch) return
            triggerLaneChangeTick(tick.first, tick.second, phase0.config, phase0.epoch)
        }
        when (val alert = phase2.pendingAlert) {
            is PendingAlert.Disconnect -> triggerDisconnectAlert(phase0.config, phase0.epoch)
            is PendingAlert.FastThreat ->
                triggerFastThreatAlert(alert.target, phase0.config, fastSuppressed, phase0.epoch)
            is PendingAlert.Approach ->
                triggerApproachAlert(alert.target, phase0.config, routineSuppressed, phase0.epoch)
            is PendingAlert.AllClear -> triggerAllClearAlert(phase0.config, routineSuppressed, phase0.epoch)
            null -> Unit
        }
    }

    private fun updateUrbanCongestionLocked(
        now: Long,
        targets: List<RadarTarget>,
        smartUrbanMute: Boolean
    ): Boolean? = when {
        smartUrbanMute -> evaluateSmartUrbanMuteLocked(now, targets)
        isUrbanSuppressionActive -> resetUrbanSuppressionLocked()
        else -> null
    }

    private fun evaluateSmartUrbanMuteLocked(now: Long, targets: List<RadarTarget>): Boolean? {
        val slowCount = targets.count { it.approachSpeedMps < URBAN_SPEED_THRESHOLD_MPS }
        val inCongestion = slowCount >= 3 || (targets.size >= 3 && slowCount >= 2 && urbanCongestionStartTimeMs != null)
        return if (inCongestion) {
            handleUrbanCongestedFrameLocked(now)
        } else {
            handleUrbanClearFrameLocked(now)
        }
    }

    private fun handleUrbanCongestedFrameLocked(now: Long): Boolean? {
        urbanClearStartTimeMs = null
        val start = urbanCongestionStartTimeMs
        var delta: Boolean? = null
        if (start == null) {
            urbanCongestionStartTimeMs = now
        } else if (now - start >= URBAN_CONGESTION_DURATION_MS && !isUrbanSuppressionActive) {
            isUrbanSuppressionActive = true
            delta = true
        }
        return delta
    }

    private fun handleUrbanClearFrameLocked(now: Long): Boolean? {
        urbanCongestionStartTimeMs = null
        if (!isUrbanSuppressionActive) return null
        val clearStart = urbanClearStartTimeMs
        var delta: Boolean? = null
        if (clearStart == null) {
            urbanClearStartTimeMs = now
        } else if (now - clearStart >= URBAN_CLEAR_DURATION_MS) {
            isUrbanSuppressionActive = false
            urbanClearStartTimeMs = null
            delta = false
        }
        return delta
    }

    private fun resetUrbanSuppressionLocked(): Boolean {
        isUrbanSuppressionActive = false
        urbanCongestionStartTimeMs = null
        urbanClearStartTimeMs = null
        return false
    }

    private fun evaluateTransitionsLocked(
        now: Long,
        config: TuningPreferencesConfigSnapshot,
        currentThreat: ThreatLevel,
        currentConn: RadarConnectionState,
        targets: List<RadarTarget>,
        routineSuppressed: Boolean
    ): Phase2Decision {
        val pendingLaneTicks = collectLaneChangeTicksLocked(now, config, targets, routineSuppressed)
        val pendingAlert = evaluateThreatTransitionLocked(now, currentThreat, currentConn, targets)
        return Phase2Decision(pendingLaneTicks, pendingAlert)
    }

    private fun collectLaneChangeTicksLocked(
        now: Long,
        config: TuningPreferencesConfigSnapshot,
        targets: List<RadarTarget>,
        routineSuppressed: Boolean
    ): List<Pair<Float, LaneState>> {
        laneTrackStates.keys.retainAll(targets.map { it.targetId }.toSet())
        val pendingLaneTicks = mutableListOf<Pair<Float, LaneState>>()
        val canEmit = config.laneChangeTickEnabled &&
            !routineSuppressed &&
            config.alertMode != RadarAudioAlertMode.MUTED
        for (target in targets) {
            val offset = target.lateralOffsetMeters?.takeIf { it.isFinite() } ?: continue
            val inRiderLane = isTargetInRiderLane(target.laneState, offset)
            val trackState = laneTrackStates.getOrPut(target.targetId) {
                LaneTrackState(previousOffsetMeters = offset, wasInRiderLane = inRiderLane)
            }
            if (canEmit) {
                evaluateTargetLaneTickLocked(
                    now = now,
                    orientation = config.trafficOrientation,
                    laneState = target.laneState,
                    offset = offset,
                    trackState = trackState
                )?.let { pendingLaneTicks.add(it) }
            } else if (inRiderLane) {
                trackState.wasInRiderLane = true
            }
            trackState.previousOffsetMeters = offset
        }
        return pendingLaneTicks
    }

    private fun evaluateTargetLaneTickLocked(
        now: Long,
        orientation: RadarTrafficOrientation,
        laneState: LaneState,
        offset: Float,
        trackState: LaneTrackState
    ): Pair<Float, LaneState>? {
        var tick: Pair<Float, LaneState>? = null
        if (isTargetInRiderLane(laneState, offset)) {
            trackState.wasInRiderLane = true
            trackState.hasTriggeredTick = false
        } else {
            val cooldownReady = !trackState.hasTriggeredTick &&
                (now - trackState.lastTickTimestampMs >= LANE_CHANGE_COOLDOWN_MS)
            val prior = if (trackState.wasInRiderLane) 0.0f else trackState.previousOffsetMeters
            if (cooldownReady && RadarSpatialAudioMath.isLaneChangeToSafePassing(prior, offset, orientation)) {
                trackState.hasTriggeredTick = true
                trackState.wasInRiderLane = false
                trackState.lastTickTimestampMs = now
                tick = Pair(offset, laneState)
            }
        }
        return tick
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    private fun evaluateThreatTransitionLocked(
        now: Long,
        currentThreat: ThreatLevel,
        currentConn: RadarConnectionState,
        targets: List<RadarTarget>
    ): PendingAlert? {
        val primaryTarget = targets
            .filter { it.threatLevel != ThreatLevel.NONE }
            .minByOrNull { it.rangeMeters }
            ?: targets.minByOrNull { it.rangeMeters }

        // 1. Disconnect warning transition (CONNECTED -> DISCONNECTED_ERROR)
        if (lastConnectionState == RadarConnectionState.CONNECTED &&
            currentConn == RadarConnectionState.DISCONNECTED_ERROR
        ) {
            lastConnectionState = currentConn
            lastThreatLevel = currentThreat
            lastAlertTimestampMs = now
            return PendingAlert.Disconnect
        }
        lastConnectionState = currentConn

        if (currentThreat == lastThreatLevel) return null

        // 2. High-speed escalation (ANY -> FAST_APPROACHING) bypasses routine debouncing (REQ-TRK-063.1, ATT-6705)
        if (currentThreat == ThreatLevel.FAST_APPROACHING && lastThreatLevel != ThreatLevel.FAST_APPROACHING) {
            lastAlertTimestampMs = now
            lastThreatLevel = currentThreat
            val fastTarget = targets
                .filter { it.threatLevel == ThreatLevel.FAST_APPROACHING }
                .maxByOrNull { it.approachSpeedMps }
                ?: primaryTarget
            return PendingAlert.FastThreat(fastTarget)
        }

        // Hysteresis / debouncing: suppressed frames must NEVER advance lastThreatLevel (REQ-TRK-063.1, ATT-6705)
        if (now - lastAlertTimestampMs < DEBOUNCE_COOLDOWN_MS) return null

        // 3. Initial approach alert (NONE -> APPROACHING)
        if (lastThreatLevel == ThreatLevel.NONE && currentThreat == ThreatLevel.APPROACHING) {
            lastAlertTimestampMs = now
            lastThreatLevel = currentThreat
            return PendingAlert.Approach(primaryTarget)
        }

        // 4. All-clear transition (APPROACHING/FAST -> NONE)
        if ((lastThreatLevel == ThreatLevel.APPROACHING || lastThreatLevel == ThreatLevel.FAST_APPROACHING) &&
            currentThreat == ThreatLevel.NONE
        ) {
            lastAlertTimestampMs = now
            lastThreatLevel = currentThreat
            return PendingAlert.AllClear
        }

        lastThreatLevel = currentThreat
        return null
    }

    private fun isRoutineAlertSuppressed(): Boolean = RadarSnoozeController.isRoutineAlertSuppressed()

    private fun isFastThreatAlertSuppressed(): Boolean = RadarSnoozeController.isFastThreatAlertSuppressed()

    private fun getCurrentConfig(): TuningPreferencesConfigSnapshot = cachedConfig

    private fun loadConfigSnapshot(): TuningPreferencesConfigSnapshot =
        actualDataStore?.let { mapConfigSnapshot(it.getTuningConfig()) } ?: defaultConfigSnapshot()

    private fun mapConfigSnapshot(cfg: TuningConfig) = TuningPreferencesConfigSnapshot(
        alertMode = cfg.radarAudioAlertMode,
        volumePercent = cfg.radarAlertVolume,
        speakerBoost = cfg.radarSpeakerBoost,
        route = cfg.radarAudioRoute,
        haptics = cfg.radarHapticAlert,
        pelotonAudioSync = cfg.radarPelotonAudioSync,
        smartUrbanMute = cfg.radarSmartUrbanMute,
        spatialAudioEnabled = cfg.radarSpatialAudioEnabled,
        speedPitchModulation = cfg.radarSpeedPitchModulation,
        trafficOrientation = cfg.radarTrafficOrientation,
        laneChangeTickEnabled = cfg.radarLaneChangeTickEnabled
    )

    private fun defaultConfigSnapshot() = mapConfigSnapshot(TuningConfig())

    private fun isTargetInRiderLane(laneState: LaneState, offsetMeters: Float): Boolean {
        val inUnknownLane = laneState == LaneState.UNKNOWN &&
            kotlin.math.abs(offsetMeters) < RadarSpatialAudioMath.IN_LANE_THRESHOLD_METERS
        return laneState == LaneState.IN_RIDER_LANE || inUnknownLane
    }

    private fun triggerApproachAlert(
        primaryTarget: RadarTarget?,
        config: TuningPreferencesConfigSnapshot,
        routineSuppressed: Boolean,
        epoch: Long
    ) {
        if (config.haptics) vibrateIfEpochMatches(VibrationPattern.APPROACH, epoch)
        if (routineSuppressed) return
        val playApproach = config.alertMode == RadarAudioAlertMode.ALL_ALERTS ||
            config.alertMode == RadarAudioAlertMode.APPROACH_AND_FAST
        if (playApproach) {
            playSpatialThreatChime(
                target = primaryTarget,
                config = config,
                epoch = epoch,
                playPlain = { vol, route -> synthesizer.playApproach(vol, route) },
                playSpatial = { vol, route, l, r, p -> synthesizer.playApproach(vol, route, l, r, p) }
            )
        }
    }

    private fun triggerFastThreatAlert(
        fastTarget: RadarTarget?,
        config: TuningPreferencesConfigSnapshot,
        fastSuppressed: Boolean,
        epoch: Long
    ) {
        if (config.haptics) vibrateIfEpochMatches(VibrationPattern.FAST_THREAT, epoch)
        if (fastSuppressed) return
        if (config.alertMode != RadarAudioAlertMode.MUTED) {
            playSpatialThreatChime(
                target = fastTarget,
                config = config,
                epoch = epoch,
                playPlain = { vol, route -> synthesizer.playFastThreat(vol, route) },
                playSpatial = { vol, route, l, r, p -> synthesizer.playFastThreat(vol, route, l, r, p) }
            )
        }
    }

    private fun playSpatialThreatChime(
        target: RadarTarget?,
        config: TuningPreferencesConfigSnapshot,
        epoch: Long,
        playPlain: (Float, RadarAudioRoute) -> Unit,
        playSpatial: (Float, RadarAudioRoute, Float, Float, Float) -> Unit
    ) {
        val hasHeadphones = synthesizer.isHeadphonesOrBluetoothConnected()
        val (leftGain, rightGain) = RadarSpatialAudioMath.computeStereoGains(
            target?.lateralOffsetMeters,
            config.trafficOrientation,
            config.spatialAudioEnabled,
            config.route,
            hasHeadphones,
            target?.laneState
        )
        val pitch = RadarSpatialAudioMath.computeSpeedPitch(target?.approachSpeedMps, config.speedPitchModulation)
        playChime(config, epoch, hasHeadphones) { vol, route ->
            if (leftGain == 1.0f && rightGain == 1.0f && pitch == 1.0f) {
                playPlain(vol, route)
            } else {
                playSpatial(vol, route, leftGain, rightGain, pitch)
            }
        }
    }

    private fun triggerLaneChangeTick(
        lateralOffsetMeters: Float?,
        laneState: LaneState?,
        config: TuningPreferencesConfigSnapshot,
        epoch: Long
    ) {
        val hasHeadphones = synthesizer.isHeadphonesOrBluetoothConnected()
        val (leftGain, rightGain) = RadarSpatialAudioMath.computeStereoGains(
            lateralOffsetMeters,
            config.trafficOrientation,
            config.spatialAudioEnabled,
            config.route,
            hasHeadphones,
            laneState
        )
        playChime(config, epoch, hasHeadphones) { vol, route ->
            synthesizer.playLaneChangeTick(vol * 0.7f, route, leftGain, rightGain)
        }
    }

    private fun triggerAllClearAlert(config: TuningPreferencesConfigSnapshot, routineSuppressed: Boolean, epoch: Long) {
        if (config.haptics) vibrateIfEpochMatches(VibrationPattern.ALL_CLEAR, epoch)
        if (routineSuppressed || config.alertMode != RadarAudioAlertMode.ALL_ALERTS) return
        playChime(config, epoch, synthesizer.isHeadphonesOrBluetoothConnected()) { vol, route ->
            synthesizer.playAllClear(vol, route)
        }
    }

    private fun triggerDisconnectAlert(config: TuningPreferencesConfigSnapshot, epoch: Long) {
        if (config.haptics) vibrateIfEpochMatches(VibrationPattern.DISCONNECT, epoch)
        if (config.alertMode == RadarAudioAlertMode.MUTED) return
        playChime(config, epoch, synthesizer.isHeadphonesOrBluetoothConnected()) { vol, route ->
            synthesizer.playDisconnect(vol, route)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun playChime(
        config: TuningPreferencesConfigSnapshot,
        expectedEpoch: Long,
        hasHeadphones: Boolean,
        chimeAction: (Float, RadarAudioRoute) -> Unit
    ) {
        try {
            if (isReleased) return
            val isSpeaker = config.route == RadarAudioRoute.FORCE_SPEAKER ||
                (config.route == RadarAudioRoute.SYSTEM_DEFAULT && !hasHeadphones)
            val prepared = audioFocusBoostController.prepareAndScheduleRestore(
                expectedEpoch = expectedEpoch,
                audioAttributes = synthesizer.audioAttributes,
                shouldBoostSpeaker = config.speakerBoost && isSpeaker,
                volumePercent = config.volumePercent
            )
            if (!prepared || isReleased) return

            val normalizedVolume = (config.volumePercent / 100.0f).coerceIn(0.1f, 1.0f)
            chimeAction(normalizedVolume, config.route)
        } catch (t: Throwable) {
            Log.w(TAG, "Error playing radar alert chime", t)
        }
    }

    private fun vibrateIfEpochMatches(pattern: VibrationPattern, expectedEpoch: Long) {
        if (isReleased || audioFocusBoostController.currentEpoch() != expectedEpoch) return
        vibrate(pattern)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun vibrate(pattern: VibrationPattern) {
        val vib = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (pattern) {
                    VibrationPattern.APPROACH -> VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE)
                    VibrationPattern.FAST_THREAT -> VibrationEffect.createWaveform(
                        longArrayOf(0L, 80L, 50L, 80L, 50L, 100L),
                        intArrayOf(0, 255, 0, 255, 0, 255),
                        -1
                    )
                    VibrationPattern.ALL_CLEAR -> VibrationEffect.createOneShot(60L, 100)
                    VibrationPattern.DISCONNECT ->
                        VibrationEffect.createOneShot(350L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vib.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                when (pattern) {
                    VibrationPattern.APPROACH -> vib.vibrate(120L)
                    VibrationPattern.FAST_THREAT -> vib.vibrate(longArrayOf(0L, 80L, 50L, 80L, 50L, 100L), -1)
                    VibrationPattern.ALL_CLEAR -> vib.vibrate(60L)
                    VibrationPattern.DISCONNECT -> vib.vibrate(350L)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Vibration failed", t)
        }
    }

    override fun close() {
        release()
    }

    /**
     * Releases all coroutines, restores boosted audio state, and closes native tracks.
     * Enforces depth-1 locking: releases [stateLock] prior to audio teardown and synthesizer close.
     */
    fun release() {
        val obsJob: Job?
        val lightJob: Job?
        val cfgJob: Job?
        synchronized(stateLock) {
            if (isReleased) return
            isReleased = true
            if (activeInstance === this) activeInstance = null
            obsJob = observationJob
            observationJob = null
            lightJob = lightObservationJob
            lightObservationJob = null
            cfgJob = configJob
            configJob = null
            laneTrackStates.clear()
        }
        obsJob?.cancel()
        lightJob?.cancel()
        cfgJob?.cancel()
        audioFocusBoostController.cancelAndRestore(bumpEpoch = true)
        synthesizer.close()
        coroutineScope.cancel()
    }

    private data class Phase0Snapshot(
        val now: Long,
        val config: TuningPreferencesConfigSnapshot,
        val epoch: Long,
        val pelotonSuppressed: Boolean,
        val urbanMuteDelta: Boolean?
    )

    private data class Phase2Decision(
        val pendingLaneTicks: List<Pair<Float, LaneState>>,
        val pendingAlert: PendingAlert?
    )

    private sealed interface PendingAlert {
        data object Disconnect : PendingAlert
        data class FastThreat(val target: RadarTarget?) : PendingAlert
        data class Approach(val target: RadarTarget?) : PendingAlert
        data object AllClear : PendingAlert
    }

    private enum class VibrationPattern { APPROACH, FAST_THREAT, ALL_CLEAR, DISCONNECT }

    private data class TuningPreferencesConfigSnapshot(
        val alertMode: RadarAudioAlertMode,
        val volumePercent: Int,
        val speakerBoost: Boolean,
        val route: RadarAudioRoute,
        val haptics: Boolean,
        val pelotonAudioSync: Boolean,
        val smartUrbanMute: Boolean,
        val spatialAudioEnabled: Boolean,
        val speedPitchModulation: Boolean,
        val trafficOrientation: RadarTrafficOrientation,
        val laneChangeTickEnabled: Boolean
    )
}
