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

package com.atrainingtracker.trainingtracker.tracker.autopause

import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.NonCausalAutoPauseSampleStore
import com.atrainingtracker.trainingtracker.tracker.LiveWorkoutSession
import com.atrainingtracker.trainingtracker.tracker.SampleClockSynchronizer
import com.atrainingtracker.trainingtracker.tracker.TrackerSessionContext
import com.atrainingtracker.trainingtracker.tracker.WorkoutPauseRecorder
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.google.android.gms.maps.model.LatLng

/**
 * Pure leaf-locked coordinator orchestrating non-causal auto-pause start (retroactive debounce
 * trim, fail-closed `N == 1`, lap-boundary capping, pre-debounce `workout_pauses` anchoring) and
 * non-causal auto-pause end (`RESUME_DEBOUNCE_PENDING` bounded buffering, synchronous
 * `LiveWorkoutSession` replay on `mScheduler`, chronological backfill stamping, and broadcast-race
 * guards) (`REQ-TRK-111.1`–`.4`, `ATT-10895`).
 *
 * Lock discipline: [controllerLock] is strictly a pure in-memory leaf lock — zero SQLite I/O,
 * zero BANALService calls, and zero broadcasts occur while holding it.
 */
@Suppress("TooManyFunctions")
internal class NonCausalAutoPauseController {
    /**
     * Immutable pre-debounce anchor captured on active tracking ticks (or re-anchored at a
     * persisted lap boundary).
     */
    data class PreDebounceAnchor(
        val wallMs: Long,
        val lapNr: Int,
        val activeTimeSec: Int,
        val pauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    )

    /**
     * Buffered 1-Hz moving tick captured during `RESUME_DEBOUNCE_PENDING` (or direct `M == 1`
     * resume confirmation) without mutating `LiveWorkoutSession` or SQLite.
     */
    data class PendingResumeSample(
        val wallMs: Long,
        val lapNr: Int,
        val samplingValues: ContentValues,
        val summaryValues: ContentValues,
        val name2Type: Map<String, SensorValueType>,
        val currentPos: LatLng?,
        val altitudeM: Double?,
        val distanceTotalM: Double,
        val trackedSensorValues: Map<SensorType, Double>,
        val observedSensorTypes: Set<SensorType>
    )

    /**
     * Action plan returned when auto-pause confirms (`N >= 1`).
     */
    data class PauseConfirmPlan(
        val confirmEpisodeGen: Long,
        val effectiveRewindSec: Int,
        val anchorPauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    )

    /**
     * Action plan returned when auto-resume confirms (`M >= 1`).
     */
    data class ResumeBackfillPlan(
        val advanceSec: Int,
        val resumeDebounceStartWallMs: Long,
        val bufferedSamples: List<PendingResumeSample>,
        val fallbackLapTimeSec: Int
    )

    /**
     * Synchronously replayed backfill payload ready for single-transaction FIFO persistence on
     * `mDbExecutor`.
     */
    data class BackfillCommitBatch(
        val rows: List<NonCausalAutoPauseSampleStore.BackfillRow>,
        val lastSummaryValues: ContentValues,
        val extremaUpdates: List<ExtremaUpdate>,
        val streamIncrements: List<StreamIncrement>,
        val finalDistanceTotalM: Double
    )

    /**
     * Action plan for normal `PAUSE_DEBOUNCE_PENDING` ticks indicating whether `mDbExecutor`
     * should capture `debounceStartSampleId` ahead of inserting and mark insertion for the episode.
     */
    data class PauseDebounceTickPlan(
        val captureSampleIdForEpisodeGen: Long = 0L,
        val markInsertedForEpisodeGen: Long = 0L
    )

    /**
     * Result of [handleTickBeforeActiveSample] informing `TrackerService.sampleAndWriteToDb()`
     * whether the tick was fully handled (pause/resume/stray-lag) or should proceed to active
     * sample assembly with optional [debouncePlan].
     */
    data class TickOutcome(
        val handled: Boolean,
        val debouncePlan: PauseDebounceTickPlan?,
        val pauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    )

    /**
     * Minimal host bridge implemented by `TrackerService` (and test doubles) so non-causal tick
     * orchestration executes outside the `TrackerService` monolith (`REQ-TRK-111.4`).
     */
    interface TickHost {
        fun getSafeContext(): Context
        fun getSessionContext(): TrackerSessionContext
        fun getBaseFileName(): String?
        fun getWorkoutId(): Long
        fun isStopping(): Boolean
        fun isRehydrating(): Boolean
        fun getTimeTotalSeconds(): Int
        fun setTimeTotalSeconds(totalSec: Int)
        fun getTimeActiveSeconds(): Int
        fun setTimeActiveSeconds(activeSec: Int)
        fun getDistanceTotalM(): Double
        fun setDistanceTotalM(distanceM: Double)
        fun getLiveSession(): LiveWorkoutSession?
        fun getSensorsToTrack(): Collection<SensorType>
        fun getAutoPauseConfig(): AutoPauseConfig
        fun getAutoPauseManager(): AutoPauseManager
        fun getAutoPauseCoordinator(): AutoPauseBroadcastCoordinator
        fun getPauseRecorder(): WorkoutPauseRecorder
        fun getSampleStore(): NonCausalAutoPauseSampleStore
        fun enqueueAfterInit(task: Runnable, onFailure: (Throwable) -> Unit)
        fun updateWorkoutTotalTime(workoutId: Long, timeTotal: Int)
        fun onPauseStateTick(workoutId: Long, isPaused: Boolean)
        fun sendAutoPauseBroadcast()
        fun sendAutoResumeBroadcast()
        fun onSampleInsertFailure(message: String, ex: Exception?, session: TrackerSessionContext, workoutId: Long)
    }

    private data class EpisodeCapture(
        val episodeGen: Long,
        var startSampleId: Long? = null,
        var hasInsertedRows: Boolean = false
    )

    private val controllerLock = Any()
    private var lastTrackingAnchor: PreDebounceAnchor? = null
    private var lastPausedTickWallMs: Long? = null
    private var lastKnownLapTimeSec: Int = 0

    private var pauseEpisodeGen: Long = 0L
    private var activePauseEpisodeGen: Long = 0L
    private var pauseAnchor: PreDebounceAnchor? = null
    private var minAllowedActiveTimeS: Int = 0
    private var needsPostLapBoundarySampleIdCapture: Boolean = false
    private val capturesByGen: LinkedHashMap<Long, EpisodeCapture> = LinkedHashMap()

    private val pendingResumeSamples: ArrayDeque<PendingResumeSample> = ArrayDeque()
    private var resumeDebounceStartWallMs: Long? = null
    private var resumeBufferLapNr: Int? = null
    private var resumeBufferResetByLap: Boolean = false
    private var resumeGraceRemainingTicks: Int = 0

    /**
     * Executes the complete non-causal auto-pause pre-sample pipeline on `mScheduler`
     * (`REQ-TRK-111.1`–`.4`): captures clock/lap state, evaluates [AutoPauseManager], handles
     * pause confirmation (retroactive trim + rewind + pause open), resume confirmation (sync
     * `LiveWorkoutSession` replay + chronological backfill + pause close + `EXTRA_IS_AUTO_RESUME`),
     * `RESUME_DEBOUNCE_PENDING` buffering, stray pause-lag `-1 s` rewind + summary/card sync,
     * regular paused ticks (with 1-tick resume broadcast grace), and pause-debounce anchor/capture
     * planning for active ticks.
     */
    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun handleTickBeforeActiveSample(
        banalService: BANALServiceComm,
        clockSnapshot: ClockTickSnapshot?,
        host: TickHost
    ): TickOutcome {
        val tickWallMs = clockSnapshot?.tickWallTimeMs ?: System.currentTimeMillis()
        val tickLapTime = syncHostClockSnapshot(banalService, clockSnapshot, host)
        val tickLapNr = resolveLapNr(banalService, clockSnapshot)
        val transition = evaluateAutoPauseTick(
            banalService = banalService,
            config = host.getAutoPauseConfig(),
            autoPauseManager = host.getAutoPauseManager(),
            autoPauseCoordinator = host.getAutoPauseCoordinator(),
            nowMs = tickWallMs
        )
        val isPausedAtTick = if (clockSnapshot != null) !clockSnapshot.activeAtTick else TrainingApplication.isPaused()
        val pauseSnap = WorkoutPauseRecorder.captureTick(banalService, host.getDistanceTotalM(), tickWallMs)

        var handled = false
        if (transition != null && transition.triggerPause) {
            executePauseConfirmed(banalService, transition, tickWallMs, tickLapNr, pauseSnap, host)
            handled = true
        } else if (transition != null && transition.triggerResume) {
            handled = handleResumeTrigger(
                banalService, clockSnapshot, transition, tickWallMs, tickLapTime, isPausedAtTick, pauseSnap, host
            )
        }
        if (!handled) {
            handled = handlePostTriggerPausedStates(
                banalService, clockSnapshot, transition, tickWallMs, isPausedAtTick, pauseSnap, host
            )
        }

        val debouncePlan = if (handled) {
            null
        } else if (transition != null && transition.newState == AutoPauseState.PAUSE_DEBOUNCE_PENDING) {
            onPauseDebouncePendingTick(
                transition.previousState, tickWallMs, tickLapNr, host.getTimeActiveSeconds(), tickLapTime, pauseSnap
            )
        } else {
            onActiveTrackingTick(tickWallMs, tickLapNr, host.getTimeActiveSeconds(), tickLapTime, pauseSnap)
            null
        }
        return TickOutcome(handled = handled, debouncePlan = debouncePlan, pauseSnapshot = pauseSnap)
    }

    private fun syncHostClockSnapshot(
        banalService: BANALServiceComm,
        clockSnapshot: ClockTickSnapshot?,
        host: TickHost
    ): Int {
        var tickLapTime = 0
        if (clockSnapshot != null) {
            host.setTimeTotalSeconds(clockSnapshot.timeTotalSeconds)
            host.setTimeActiveSeconds(clockSnapshot.timeActiveSeconds)
            tickLapTime = clockSnapshot.timeLapSeconds
        } else {
            extractBestInt(banalService, SensorType.TIME_TOTAL)?.let { host.setTimeTotalSeconds(it) }
            extractBestInt(banalService, SensorType.TIME_ACTIVE)?.let { host.setTimeActiveSeconds(it) }
            extractBestInt(banalService, SensorType.TIME_LAP)?.let { tickLapTime = it }
        }
        return tickLapTime
    }

    @Suppress("LongParameterList")
    private fun handleResumeTrigger(
        banalService: BANALServiceComm,
        clockSnapshot: ClockTickSnapshot?,
        transition: AutoPauseTransition,
        tickWallMs: Long,
        tickLapTime: Int,
        isPausedAtTick: Boolean,
        pauseSnap: WorkoutPauseRecorder.TickSnapshot,
        host: TickHost
    ): Boolean {
        val coord = host.getAutoPauseCoordinator()
        if (coord.onAutoResumeTriggered(isPausedAtTick || TrainingApplication.isAutoPaused())) {
            host.sendAutoResumeBroadcast()
        }
        val shouldBackfill =
            transition.confirmedResumeDebounceTicks > 0 && transition.newState == AutoPauseState.TRACKING
        if (shouldBackfill) {
            executeResumeConfirmed(
                banalService, clockSnapshot, transition, tickWallMs, tickLapTime, isPausedAtTick, pauseSnap, host
            )
        } else {
            onNonBackfillResume()
        }
        return shouldBackfill
    }

    @Suppress("LongParameterList")
    private fun handlePostTriggerPausedStates(
        banalService: BANALServiceComm,
        clockSnapshot: ClockTickSnapshot?,
        transition: AutoPauseTransition?,
        tickWallMs: Long,
        isPausedAtTick: Boolean,
        pauseSnap: WorkoutPauseRecorder.TickSnapshot,
        host: TickHost
    ): Boolean {
        return when {
            transition != null && transition.newState == AutoPauseState.RESUME_DEBOUNCE_PENDING -> {
                if (!isPausedAtTick) rewindStrayPauseLagTick(banalService, host)
                val bufferedSample = capturePendingResumeSample(
                    banalService, clockSnapshot, host.getSensorsToTrack(), host.getDistanceTotalM(), tickWallMs
                )
                onResumeDebouncePendingTick(transition.previousState, bufferedSample)
                enqueuePausedTickUpdate(host, host.getTimeTotalSeconds(), pauseSnap, suppressPauseTick = false)
                true
            }
            transition != null && transition.newState == AutoPauseState.AUTO_PAUSED && !isPausedAtTick -> {
                rewindStrayPauseLagTick(banalService, host)
                onAutoPausedTick(tickWallMs)
                enqueuePausedTickUpdate(host, host.getTimeTotalSeconds(), pauseSnap, suppressPauseTick = false)
                true
            }
            isPausedAtTick -> {
                if (transition != null && transition.newState == AutoPauseState.AUTO_PAUSED) {
                    onAutoPausedTick(tickWallMs)
                }
                val currentState = transition?.newState ?: host.getAutoPauseManager().currentState
                val suppressPauseTick = consumeResumeBroadcastGrace(
                    currentState, TrainingApplication.isManualPauseLocked(), isPausedAtTick = true
                )
                enqueuePausedTickUpdate(host, host.getTimeTotalSeconds(), pauseSnap, suppressPauseTick)
                true
            }
            else -> false
        }
    }

    @Suppress("LongParameterList")
    private fun executePauseConfirmed(
        banalService: BANALServiceComm,
        transition: AutoPauseTransition,
        tickWallMs: Long,
        tickLapNr: Int,
        pauseSnap: WorkoutPauseRecorder.TickSnapshot,
        host: TickHost
    ) {
        val plan = onAutoPauseConfirmed(
            transition.previousState, transition.confirmedPauseDebounceTicks,
            tickWallMs, tickLapNr, host.getTimeActiveSeconds(), pauseSnap
        )
        val adj = if (plan.effectiveRewindSec > 0) {
            banalService.adjustClockActiveAndLapTimeSeconds(-plan.effectiveRewindSec)
        } else {
            null
        }
        val postActive = if (adj != null && adj.isNotEmpty()) {
            adj[0]
        } else {
            (host.getTimeActiveSeconds() - plan.effectiveRewindSec).coerceAtLeast(0)
        }
        host.setTimeActiveSeconds(postActive)
        val finalTotal = host.getTimeTotalSeconds()
        val finalDist = host.getDistanceTotalM()
        val speedCount = resolveSpeedStatsCount(host)
        val sampleSession = host.getSessionContext()
        val capturedBase = host.getBaseFileName()
        val coord = host.getAutoPauseCoordinator()
        val pauseGen = if (host.isStopping()) -1L else coord.onPauseBroadcastQueued()
        host.enqueueAfterInit(
            task = Runnable {
                val (base, wid) = resolveSessionBaseAndWorkoutId(host, sampleSession, capturedBase)
                val afterId = consumeTrimAfterSampleId(plan.confirmEpisodeGen)
                host.getSampleStore().trimDebounceSamplesAndSyncSummary(
                    base, wid, afterId, postActive, finalTotal, finalDist, speedCount, isPaused = true
                )
                host.onPauseStateTick(wid, true)
                host.getPauseRecorder().onAutoPauseConfirmed(host.getSafeContext(), wid, plan.anchorPauseSnapshot)
                if (!host.isStopping() && pauseGen >= 0L && coord.tryAcquirePauseBroadcastDispatch(
                        pauseGen, host.getAutoPauseManager().isAutoPaused(), TrainingApplication.isManualPauseLocked()
                    )
                ) {
                    runCatching {
                        host.sendAutoPauseBroadcast()
                    }.onFailure { t ->
                        coord.onPauseBroadcastFailed(pauseGen)
                        safeLogWarn("Failed to dispatch auto-pause broadcast", t)
                    }
                }
            },
            onFailure = { ex ->
                if (pauseGen >= 0L) coord.onPauseBroadcastFailed(pauseGen)
                safeLogWarn("Skipped non-causal auto-pause commit due to init/shutdown failure", ex)
            }
        )
    }

    @Suppress("LongParameterList")
    private fun executeResumeConfirmed(
        banalService: BANALServiceComm,
        clockSnapshot: ClockTickSnapshot?,
        transition: AutoPauseTransition,
        tickWallMs: Long,
        tickLapTime: Int,
        isPausedAtTick: Boolean,
        pauseSnap: WorkoutPauseRecorder.TickSnapshot,
        host: TickHost
    ) {
        val confirming = capturePendingResumeSample(
            banalService, clockSnapshot, host.getSensorsToTrack(), host.getDistanceTotalM(), tickWallMs
        )
        val plan = onAutoResumeConfirmed(
            transition.previousState, transition.confirmedResumeDebounceTicks, confirming, pauseSnap
        )
        val clockDelta = if (!isPausedAtTick) (plan.advanceSec - 1) else plan.advanceSec
        val adj = banalService.adjustClockActiveAndLapTimeSeconds(clockDelta)
        val fallbackLapBase = if (!isPausedAtTick) tickLapTime else plan.fallbackLapTimeSec
        val postActive = if (adj != null && adj.size >= 2) {
            adj[0]
        } else {
            (host.getTimeActiveSeconds() + clockDelta).coerceAtLeast(0)
        }
        val postLap = if (adj != null && adj.size >= 2) {
            adj[1]
        } else {
            (fallbackLapBase + clockDelta).coerceAtLeast(0)
        }
        host.setTimeActiveSeconds(postActive)
        updatePostResumeAnchorTimes(postActive, postLap)
        val batch = replayBufferedSamplesSynchronously(
            activeLiveSession = host.getLiveSession(),
            isRehydrating = host.isRehydrating(),
            buffered = plan.bufferedSamples,
            postActiveSec = postActive,
            postLapSec = postLap,
            fallbackDistanceTotalM = host.getDistanceTotalM()
        )
        host.setDistanceTotalM(batch.finalDistanceTotalM)
        val sampleSession = host.getSessionContext()
        val capturedBase = host.getBaseFileName()
        host.enqueueAfterInit(
            task = Runnable {
                val (base, wid) = resolveSessionBaseAndWorkoutId(host, sampleSession, capturedBase)
                host.getPauseRecorder().onAutoResumeConfirmed(
                    host.getSafeContext(), wid, plan.resumeDebounceStartWallMs
                )
                if (base != null) {
                    for (row in batch.rows) {
                        sampleSession.multisportLapCoordinator.enforceMonotonicLapNr(
                            base, row.samplingValues, batch.lastSummaryValues
                        )
                    }
                    host.getSampleStore().insertBackfilledSamplesAndSyncSummary(
                        base, wid, batch.rows, batch.lastSummaryValues, batch.extremaUpdates, batch.streamIncrements
                    ) { msg, ex -> host.onSampleInsertFailure(msg, ex, sampleSession, wid) }
                }
                host.onPauseStateTick(wid, false)
            },
            onFailure = { ex -> safeLogWarn("Resume backfill skipped due to initialization failure", ex) }
        )
    }

    private fun rewindStrayPauseLagTick(banalService: BANALServiceComm, host: TickHost) {
        val adj = banalService.adjustClockActiveAndLapTimeSeconds(-1)
        val postActive = if (adj != null && adj.isNotEmpty()) {
            adj[0]
        } else {
            (host.getTimeActiveSeconds() - 1).coerceAtLeast(0)
        }
        host.setTimeActiveSeconds(postActive)
        val total = host.getTimeTotalSeconds()
        val dist = host.getDistanceTotalM()
        val speedCount = resolveSpeedStatsCount(host)
        host.enqueueAfterInit(
            task = Runnable {
                host.getSampleStore().syncRewoundSummaryOnly(
                    host.getWorkoutId(), postActive, total, dist, speedCount, isPaused = true
                )
            },
            onFailure = { ex -> safeLogWarn("Stray pause-lag summary sync skipped", ex) }
        )
    }

    private fun enqueuePausedTickUpdate(
        host: TickHost,
        timeTotal: Int,
        pauseSnap: WorkoutPauseRecorder.TickSnapshot,
        suppressPauseTick: Boolean
    ) {
        host.enqueueAfterInit(
            task = Runnable {
                val wid = host.getWorkoutId()
                runCatching {
                    host.updateWorkoutTotalTime(wid, timeTotal)
                }.onFailure { err ->
                    safeLogWarn("Error updating total time during pause", err)
                }
                host.onPauseStateTick(wid, true)
                if (!suppressPauseTick) {
                    host.getPauseRecorder().onTick(host.getSafeContext(), wid, true, pauseSnap)
                }
            },
            onFailure = { ex -> safeLogWarn("Pause tick skipped due to initialization failure", ex) }
        )
    }

    private fun resolveSpeedStatsCount(host: TickHost): Int? {
        val s = host.getLiveSession()
        if (s == null || host.isRehydrating() || s.isExtremaRehydrateDegraded) return null
        return s.getSensorStatsSnapshot(SensorType.SPEED_mps)?.count
    }

    private fun resolveSessionBaseAndWorkoutId(
        host: TickHost,
        sampleSession: TrackerSessionContext,
        capturedBase: String?
    ): Pair<String?, Long> {
        val same = (host.getSessionContext() === sampleSession)
        val base = capturedBase ?: sampleSession.baseFileName ?: (if (same) host.getBaseFileName() else null)
        val hostWid = host.getWorkoutId()
        val wid = if (same && hostWid > 0L) hostWid else sampleSession.createdWorkoutId
        return base to wid
    }

    private fun safeLogWarn(message: String, t: Throwable) {
        try {
            Log.w(TAG, message, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }

    /**
     * Evaluates a 1-Hz auto-pause tick against [autoPauseManager] and [autoPauseCoordinator]
     * (extracted from `TrackerService` to preserve its monolith LoC ratchet).
     */
    fun evaluateAutoPauseTick(
        banalService: BANALServiceComm?,
        config: AutoPauseConfig,
        autoPauseManager: AutoPauseManager,
        autoPauseCoordinator: AutoPauseBroadcastCoordinator,
        nowMs: Long = System.currentTimeMillis()
    ): AutoPauseTransition? {
        if (banalService == null) return null

        val speedData = banalService.getBestSensorData(SensorType.SPEED_mps)
        val speedMps = (speedData?.value as? Number)?.toDouble()
        val packetTimestamp = speedData?.timestamp ?: 0L
        val sportType = banalService.bSportType
        val manualPauseLocked = TrainingApplication.isManualPauseLocked()
        val action = autoPauseCoordinator.reconcileBeforeTick(
            TrainingApplication.isAutoPaused(),
            manualPauseLocked,
            autoPauseManager.isAutoPaused()
        )
        if (action == AutoPauseBroadcastCoordinator.ReconcileAction.SYNC_TO_AUTO_PAUSED) {
            autoPauseManager.setState(AutoPauseState.AUTO_PAUSED)
        } else if (action == AutoPauseBroadcastCoordinator.ReconcileAction.SYNC_MANUAL_RESUME) {
            autoPauseManager.onManualResume(manualPauseLocked)
            onManualResume()
        }
        val hasSpeedSource = (speedData != null)
        val transition = autoPauseManager.evaluateTick(
            speedMps,
            packetTimestamp,
            nowMs,
            sportType,
            config,
            manualPauseLocked,
            hasSpeedSource
        )
        if (transition.newState == AutoPauseState.MANUAL_PAUSED) {
            autoPauseCoordinator.invalidatePendingPause()
            reset()
        }
        return transition
    }

    /**
     * Records a healthy active `TRACKING` tick anchor and clears any aborted pause-debounce state.
     */
    fun onActiveTrackingTick(
        wallMs: Long,
        lapNr: Int,
        activeTimeSec: Int,
        lapTimeSec: Int,
        pauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    ) {
        synchronized(controllerLock) {
            resumeGraceRemainingTicks = 0
            if (activePauseEpisodeGen > 0L) {
                clearActivePauseDebounceLocked()
            }
            lastTrackingAnchor = PreDebounceAnchor(wallMs, lapNr, activeTimeSec.coerceAtLeast(0), pauseSnapshot)
            lastKnownLapTimeSec = lapTimeSec.coerceAtLeast(0)
        }
    }

    /**
     * Records a `PAUSE_DEBOUNCE_PENDING` tick, returning whether `mDbExecutor` must capture
     * `debounceStartSampleId` ahead of inserting this tick and mark row insertion for the episode.
     */
    fun onPauseDebouncePendingTick(
        previousState: AutoPauseState,
        wallMs: Long,
        lapNr: Int,
        activeTimeSec: Int,
        lapTimeSec: Int,
        pauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    ): PauseDebounceTickPlan {
        synchronized(controllerLock) {
            resumeGraceRemainingTicks = 0
            lastKnownLapTimeSec = lapTimeSec.coerceAtLeast(0)
            if (previousState != AutoPauseState.PAUSE_DEBOUNCE_PENDING || activePauseEpisodeGen == 0L) {
                val gen = nextEpisodeGenLocked()
                activePauseEpisodeGen = gen
                val fallbackActive = (activeTimeSec - 1).coerceAtLeast(0)
                pauseAnchor = lastTrackingAnchor ?: PreDebounceAnchor(wallMs, lapNr, fallbackActive, pauseSnapshot)
                minAllowedActiveTimeS = 0
                needsPostLapBoundarySampleIdCapture = false
                putEpisodeCaptureLocked(gen)
                return PauseDebounceTickPlan(captureSampleIdForEpisodeGen = gen, markInsertedForEpisodeGen = gen)
            }
            val currentAnchor = pauseAnchor
            if (currentAnchor != null && lapNr != currentAnchor.lapNr) {
                onLapBoundaryCrossedLocked(lapNr, (activeTimeSec - 1).coerceAtLeast(0), wallMs, pauseSnapshot)
            }
            val gen = activePauseEpisodeGen
            val captureGen = if (needsPostLapBoundarySampleIdCapture) {
                needsPostLapBoundarySampleIdCapture = false
                gen
            } else {
                0L
            }
            return PauseDebounceTickPlan(captureSampleIdForEpisodeGen = captureGen, markInsertedForEpisodeGen = gen)
        }
    }

    /**
     * Records `debounceStartSampleId` captured on `mDbExecutor` ahead of inserting pause-debounce
     * tick 1 for [episodeGen]. Ignored if [episodeGen] was aborted, re-anchored, or reset.
     */
    fun recordDebounceStartSampleId(episodeGen: Long, sampleId: Long?) {
        if (episodeGen <= 0L) return
        synchronized(controllerLock) {
            capturesByGen[episodeGen]?.startSampleId = sampleId
        }
    }

    /**
     * Marks that at least one debounce sample row was inserted into SQLite for [episodeGen].
     */
    fun markDebounceRowInserted(episodeGen: Long) {
        if (episodeGen <= 0L) return
        synchronized(controllerLock) {
            capturesByGen[episodeGen]?.hasInsertedRows = true
        }
    }

    /**
     * Plans non-causal auto-pause confirmation (`N > 1` or direct `N == 1`).
     */
    fun onAutoPauseConfirmed(
        previousState: AutoPauseState,
        confirmedTicks: Int,
        wallMs: Long,
        lapNr: Int,
        currentActiveTimeSec: Int,
        pauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    ): PauseConfirmPlan {
        synchronized(controllerLock) {
            resumeGraceRemainingTicks = 0
            val isDirectSingleTick =
                previousState != AutoPauseState.PAUSE_DEBOUNCE_PENDING || activePauseEpisodeGen == 0L
            if (!isDirectSingleTick) {
                val existingAnchor = pauseAnchor
                if (existingAnchor != null && lapNr != existingAnchor.lapNr) {
                    onLapBoundaryCrossedLocked(
                        lapNr, (currentActiveTimeSec - 1).coerceAtLeast(0), wallMs, pauseSnapshot
                    )
                }
            }
            val confirmEpisodeGen = if (isDirectSingleTick) 0L else activePauseEpisodeGen
            val fallbackActive = (currentActiveTimeSec - confirmedTicks.coerceAtLeast(1)).coerceAtLeast(0)
            val anchor = (if (isDirectSingleTick) lastTrackingAnchor else pauseAnchor)
                ?: PreDebounceAnchor(wallMs, lapNr, fallbackActive, pauseSnapshot)
            val safeCurrentActive = currentActiveTimeSec.coerceAtLeast(0)
            val maxRewindAllowed = (safeCurrentActive - minAllowedActiveTimeS).coerceAtLeast(0)
            val effectiveRewind = minOf(confirmedTicks.coerceAtLeast(1), maxRewindAllowed)

            lastPausedTickWallMs = wallMs
            activePauseEpisodeGen = 0L
            pauseAnchor = null
            minAllowedActiveTimeS = 0
            needsPostLapBoundarySampleIdCapture = false

            return PauseConfirmPlan(
                confirmEpisodeGen = confirmEpisodeGen,
                effectiveRewindSec = effectiveRewind,
                anchorPauseSnapshot = anchor.pauseSnapshot.copy(
                    timestampMs = anchor.wallMs,
                    isAutoPaused = true,
                    isManualPauseLocked = false
                )
            )
        }
    }

    /**
     * Resolves and consumes the fail-closed `afterSampleId` boundary on `mDbExecutor`.
     *
     * Returns a non-null `Long` strictly when [episodeGen] matches a valid non-reset episode whose
     * pre-debounce `MAX(_id)` capture succeeded AND at least one debounce row was inserted.
     * Returns `null` on `N == 1` (`episodeGen == 0L`), capture failure, lap invalidation, or reset.
     */
    fun consumeTrimAfterSampleId(episodeGen: Long): Long? {
        if (episodeGen <= 0L) return null
        return synchronized(controllerLock) {
            val capture = capturesByGen.remove(episodeGen)
            if (capture != null && capture.hasInsertedRows) capture.startSampleId else null
        }
    }

    /**
     * Records a steady `AUTO_PAUSED` tick, clearing any aborted resume-debounce buffer.
     */
    fun onAutoPausedTick(wallMs: Long) {
        synchronized(controllerLock) {
            resumeGraceRemainingTicks = 0
            clearPendingResumeBufferLocked()
            lastPausedTickWallMs = wallMs
        }
    }

    /**
     * Buffers a 1-Hz moving sample during `RESUME_DEBOUNCE_PENDING` (bounded `<= 120` ticks,
     * oldest-evicting) without mutating `LiveWorkoutSession` or SQLite (`REQ-TRK-111.2`).
     */
    fun onResumeDebouncePendingTick(
        previousState: AutoPauseState,
        sample: PendingResumeSample
    ) {
        synchronized(controllerLock) {
            resumeGraceRemainingTicks = 0
            if (previousState != AutoPauseState.RESUME_DEBOUNCE_PENDING || resumeDebounceStartWallMs == null) {
                clearPendingResumeBufferLocked()
                resumeDebounceStartWallMs = lastPausedTickWallMs ?: (sample.wallMs - DEFAULT_TICK_MS)
                resumeBufferLapNr = sample.lapNr
            } else if (resumeBufferLapNr != null && sample.lapNr != resumeBufferLapNr) {
                clearPendingResumeBufferLocked()
                resumeDebounceStartWallMs = sample.wallMs
                resumeBufferLapNr = sample.lapNr
                resumeBufferResetByLap = true
            }
            appendPendingResumeSampleLocked(sample)
        }
    }

    /**
     * Plans non-causal auto-resume confirmation (`M >= 1`), draining the bounded resume buffer,
     * arming the 1-tick resume broadcast grace window, and updating [lastTrackingAnchor] to the
     * confirming tick for immediate back-to-back resume->pause handoff (`REQ-TRK-111.2`).
     */
    fun onAutoResumeConfirmed(
        previousState: AutoPauseState,
        confirmedResumeTicks: Int,
        confirmingSample: PendingResumeSample,
        confirmingPauseSnapshot: WorkoutPauseRecorder.TickSnapshot
    ): ResumeBackfillPlan {
        synchronized(controllerLock) {
            val resumeStartMs = if (previousState == AutoPauseState.RESUME_DEBOUNCE_PENDING) {
                if (resumeBufferLapNr != null && confirmingSample.lapNr != resumeBufferLapNr) {
                    clearPendingResumeBufferLocked()
                    resumeDebounceStartWallMs = confirmingSample.wallMs
                    resumeBufferLapNr = confirmingSample.lapNr
                    resumeBufferResetByLap = true
                }
                resumeDebounceStartWallMs ?: lastPausedTickWallMs
                    ?: (confirmingSample.wallMs - confirmedResumeTicks.coerceAtLeast(1) * DEFAULT_TICK_MS)
            } else {
                clearPendingResumeBufferLocked()
                lastPausedTickWallMs ?: (confirmingSample.wallMs - DEFAULT_TICK_MS)
            }
            appendPendingResumeSampleLocked(confirmingSample)
            val drained = pendingResumeSamples.toList()
            val advanceSec = if (resumeBufferResetByLap) {
                drained.size.coerceAtLeast(1)
            } else {
                confirmedResumeTicks.coerceAtLeast(drained.size).coerceAtLeast(1)
            }
            val fallbackLap = lastKnownLapTimeSec
            clearPendingResumeBufferLocked()
            resumeGraceRemainingTicks = 1
            lastTrackingAnchor = PreDebounceAnchor(
                wallMs = confirmingSample.wallMs,
                lapNr = confirmingSample.lapNr,
                activeTimeSec = 0,
                pauseSnapshot = confirmingPauseSnapshot
            )
            return ResumeBackfillPlan(
                advanceSec = advanceSec,
                resumeDebounceStartWallMs = resumeStartMs,
                bufferedSamples = drained,
                fallbackLapTimeSec = fallbackLap
            )
        }
    }

    /**
     * Updates the anchor's post-advance active & lap times immediately after `ClockDevice` advances
     * on auto-resume confirmation.
     */
    fun updatePostResumeAnchorTimes(postActiveSec: Int, postLapSec: Int) {
        synchronized(controllerLock) {
            lastKnownLapTimeSec = postLapSec.coerceAtLeast(0)
            lastTrackingAnchor = lastTrackingAnchor?.copy(activeTimeSec = postActiveSec.coerceAtLeast(0))
        }
    }

    /**
     * Handles non-backfill resume transitions (e.g. disabled sport or `SENSOR_LOST`), discarding
     * any pending resume buffer and arming the 1-tick resume broadcast grace window.
     */
    fun onNonBackfillResume() {
        synchronized(controllerLock) {
            clearPendingResumeBufferLocked()
            resumeGraceRemainingTicks = 1
        }
    }

    /**
     * Consumes the 1-tick resume broadcast grace window to suppress phantom 1-second `AUTO` pauses
     * in `WorkoutPauseRecorder.onTick` while `REQUEST_RESUME_FROM_PAUSED` propagates to Main Looper.
     */
    fun consumeResumeBroadcastGrace(
        autoPauseState: AutoPauseState,
        manualPauseLocked: Boolean,
        isPausedAtTick: Boolean
    ): Boolean {
        synchronized(controllerLock) {
            if (resumeGraceRemainingTicks <= 0) return false
            return if (autoPauseState == AutoPauseState.TRACKING && !manualPauseLocked && isPausedAtTick) {
                resumeGraceRemainingTicks--
                true
            } else {
                if (!isPausedAtTick || manualPauseLocked) {
                    resumeGraceRemainingTicks = 0
                }
                false
            }
        }
    }

    /**
     * Handles a persisted manual lap (`LAP_SUMMARY`) or multisport transition boundary crossed
     * during pending debounce (`REQ-TRK-111.1`, `REQ-TRK-111.2`).
     *
     * - During `PAUSE_DEBOUNCE_PENDING`: caps/re-anchors retroactive trim & clock rewind at
     *   [boundaryActiveTimeS] so closed laps are never truncated or deleted.
     * - During `RESUME_DEBOUNCE_PENDING`: clears pre-lap buffered resume samples so backfilled
     *   rows cannot cross a persisted lap boundary.
     */
    @JvmOverloads
    fun onLapBoundaryCrossed(
        newLapNr: Int,
        boundaryActiveTimeS: Int,
        boundaryWallMs: Long,
        boundarySnapshot: WorkoutPauseRecorder.TickSnapshot? = null
    ) {
        synchronized(controllerLock) {
            onLapBoundaryCrossedLocked(newLapNr, boundaryActiveTimeS, boundaryWallMs, boundarySnapshot)
        }
    }

    /**
     * Discards ONLY pending pause/resume debounce state on explicit manual resume (`!isAutoResume`),
     * preserving a healthy [lastTrackingAnchor] (`REQ-TRK-111.4`).
     */
    fun onManualResume() {
        synchronized(controllerLock) {
            clearActivePauseDebounceLocked()
            capturesByGen.clear()
            clearPendingResumeBufferLocked()
            resumeGraceRemainingTicks = 0
        }
    }

    /**
     * Clears all pending non-causal state on manual pause, manual stop, `onDestroy`, or new
     * session start (`0` retroactive deletions, `0` buffered backfills; `REQ-TRK-111.4`).
     */
    fun reset() {
        synchronized(controllerLock) {
            lastTrackingAnchor = null
            lastPausedTickWallMs = null
            lastKnownLapTimeSec = 0
            clearActivePauseDebounceLocked()
            capturesByGen.clear()
            clearPendingResumeBufferLocked()
            resumeGraceRemainingTicks = 0
        }
    }

    /**
     * Returns current buffered resume sample count (for unit tests and diagnostics).
     */
    fun pendingResumeCount(): Int = synchronized(controllerLock) { pendingResumeSamples.size }

    /**
     * Returns whether a healthy pre-debounce tracking anchor is currently retained (for tests).
     */
    fun hasLastTrackingAnchor(): Boolean = synchronized(controllerLock) { lastTrackingAnchor != null }

    /**
     * Returns the current minimum allowed active-time floor imposed by a mid-debounce lap boundary.
     */
    fun currentMinAllowedActiveTimeSec(): Int = synchronized(controllerLock) { minAllowedActiveTimeS }

    private fun onLapBoundaryCrossedLocked(
        newLapNr: Int,
        boundaryActiveTimeS: Int,
        boundaryWallMs: Long,
        boundarySnapshot: WorkoutPauseRecorder.TickSnapshot?
    ) {
        val safeBoundaryActive = boundaryActiveTimeS.coerceAtLeast(0)
        lastKnownLapTimeSec = 0
        if (activePauseEpisodeGen > 0L) {
            capturesByGen.remove(activePauseEpisodeGen)
            val nextGen = nextEpisodeGenLocked()
            activePauseEpisodeGen = nextGen
            putEpisodeCaptureLocked(nextGen)
            minAllowedActiveTimeS = maxOf(minAllowedActiveTimeS, safeBoundaryActive)
            val baseSnap = boundarySnapshot ?: pauseAnchor?.pauseSnapshot ?: lastTrackingAnchor?.pauseSnapshot
            if (baseSnap != null) {
                pauseAnchor = PreDebounceAnchor(
                    wallMs = boundaryWallMs,
                    lapNr = newLapNr,
                    activeTimeSec = minAllowedActiveTimeS,
                    pauseSnapshot = baseSnap.copy(timestampMs = boundaryWallMs)
                )
            }
            needsPostLapBoundarySampleIdCapture = true
        }
        if (pendingResumeSamples.isNotEmpty() || resumeDebounceStartWallMs != null) {
            clearPendingResumeBufferLocked()
            resumeDebounceStartWallMs = boundaryWallMs
            resumeBufferLapNr = newLapNr
            resumeBufferResetByLap = true
        }
    }

    private fun appendPendingResumeSampleLocked(sample: PendingResumeSample) {
        pendingResumeSamples.addLast(sample)
        while (pendingResumeSamples.size > MAX_PENDING_RESUME_SAMPLES) {
            pendingResumeSamples.removeFirst()
        }
    }

    private fun clearActivePauseDebounceLocked() {
        if (activePauseEpisodeGen > 0L) {
            capturesByGen.remove(activePauseEpisodeGen)
        }
        activePauseEpisodeGen = 0L
        pauseAnchor = null
        minAllowedActiveTimeS = 0
        needsPostLapBoundarySampleIdCapture = false
    }

    private fun clearPendingResumeBufferLocked() {
        pendingResumeSamples.clear()
        resumeDebounceStartWallMs = null
        resumeBufferLapNr = null
        resumeBufferResetByLap = false
    }

    private fun nextEpisodeGenLocked(): Long {
        pauseEpisodeGen += 1L
        return pauseEpisodeGen
    }

    private fun putEpisodeCaptureLocked(gen: Long) {
        capturesByGen[gen] = EpisodeCapture(gen)
        while (capturesByGen.size > MAX_RETAINED_EPISODE_CAPTURES) {
            val oldestKey = capturesByGen.keys.firstOrNull() ?: break
            capturesByGen.remove(oldestKey)
        }
    }

    private class SensorIngestionAcc(
        var distanceTotalM: Double,
        var lapNr: Int,
        var canonicalExplicitVr: Double? = null,
        var canonicalVoCm: Double? = null,
        var canonicalStepLengthM: Double? = null
    )

    companion object {
        private const val TAG = "NonCausalAutoPause"
        const val MAX_PENDING_RESUME_SAMPLES = 120
        private const val MAX_RETAINED_EPISODE_CAPTURES = 8
        private const val DEFAULT_TICK_MS = 1_000L
        private val LOCATION_PROVIDER_DEVICES = setOf("gps", "network", "google_fused", "att_fused")

        @JvmStatic
        fun resolveLapNr(banalService: BANALServiceComm?, clockSnapshot: ClockTickSnapshot?): Int {
            if (clockSnapshot != null) return clockSnapshot.lapNr
            return extractBestInt(banalService, SensorType.LAP_NR) ?: BANALService.INIT_LAP_NR
        }

        private fun extractBestInt(banalService: BANALServiceComm?, sensorType: SensorType): Int? {
            if (banalService == null) return null
            val data = banalService.getBestSensorData(sensorType)
            return (data?.value as? Number)?.toInt()
        }

        /**
         * Captures a 1-Hz [PendingResumeSample] from [banalService] and [clockSnapshot] without
         * mutating [LiveWorkoutSession] or SQLite (`REQ-TRK-111.2`).
         */
        @JvmStatic
        fun capturePendingResumeSample(
            banalService: BANALServiceComm,
            clockSnapshot: ClockTickSnapshot?,
            sensorsToTrack: Collection<SensorType>,
            fallbackDistanceM: Double,
            nowMs: Long = System.currentTimeMillis()
        ): PendingResumeSample {
            val samplingValues = ContentValues()
            val summaryValues = ContentValues()
            val name2Type = HashMap<String, SensorValueType>()
            val observedTypes = LinkedHashSet<SensorType>()
            val trackedValues = collectTrackedValues(banalService, sensorsToTrack)
            val currentPos = extractCurrentLatLng(banalService, sensorsToTrack)
            val altitudeM = extractBestDouble(banalService, SensorType.ALTITUDE)
            val acc = SensorIngestionAcc(
                distanceTotalM = fallbackDistanceM.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                lapNr = clockSnapshot?.lapNr ?: BANALService.INIT_LAP_NR
            )
            val allSensorData = banalService.allSensorData
            if (allSensorData != null) {
                ingestAllSensorData(allSensorData, samplingValues, summaryValues, name2Type, observedTypes, acc)
            }
            applyDerivedVerticalRatioIfNeeded(acc, samplingValues, name2Type, observedTypes)

            val captureWallMs = clockSnapshot?.tickWallTimeMs ?: nowMs
            if (clockSnapshot != null || !allSensorData.isNullOrEmpty()) {
                SampleClockSynchronizer.applyToSample(clockSnapshot, samplingValues, summaryValues, captureWallMs)
            }
            return PendingResumeSample(
                wallMs = captureWallMs,
                lapNr = acc.lapNr,
                samplingValues = samplingValues,
                summaryValues = summaryValues,
                name2Type = name2Type,
                currentPos = currentPos,
                altitudeM = altitudeM,
                distanceTotalM = acc.distanceTotalM,
                trackedSensorValues = trackedValues,
                observedSensorTypes = observedTypes
            )
        }

        private fun collectTrackedValues(
            banalService: BANALServiceComm,
            sensorsToTrack: Collection<SensorType>
        ): LinkedHashMap<SensorType, Double> {
            val trackedValues = LinkedHashMap<SensorType, Double>()
            for (sensorType in sensorsToTrack) {
                val resolved = resolveTrackedValue(banalService, sensorType)
                if (resolved != null && resolved.isFinite()) {
                    trackedValues[sensorType] = resolved
                }
            }
            return trackedValues
        }

        @Suppress("LongParameterList")
        private fun ingestAllSensorData(
            allSensorData: List<SensorData<*>?>,
            samplingValues: ContentValues,
            summaryValues: ContentValues,
            name2Type: MutableMap<String, SensorValueType>,
            observedTypes: MutableSet<SensorType>,
            acc: SensorIngestionAcc
        ) {
            val canonicalTypes = HashSet<SensorType>()
            for (data in allSensorData) {
                if (data != null && data.value != null && data.deviceName == null) {
                    canonicalTypes.add(data.sensorType)
                }
            }
            for (raw in allSensorData) {
                if (raw != null && raw.value != null) {
                    ingestSingleSensorData(
                        raw, canonicalTypes, samplingValues, summaryValues, name2Type, observedTypes, acc
                    )
                }
            }
        }

        @Suppress("LongParameterList")
        private fun ingestSingleSensorData(
            sensorData: SensorData<*>,
            canonicalTypes: MutableSet<SensorType>,
            samplingValues: ContentValues,
            summaryValues: ContentValues,
            name2Type: MutableMap<String, SensorValueType>,
            observedTypes: MutableSet<SensorType>,
            acc: SensorIngestionAcc
        ) {
            val rawNum = sensorData.value as? Number
            val sensorType = sensorData.sensorType
            if (sensorType != SensorType.SENSORS && sensorType != SensorType.ACCUMULATED_SENSORS) {
                observedTypes.add(sensorType)
            }
            val deviceName = sensorData.deviceName
            val columnName = resolveSampleColumnName(sensorType, deviceName)
            if (deviceName == null && rawNum != null) {
                recordCanonicalRunningDynamics(sensorType, rawNum.toDouble(), acc)
            }
            val valueType = sensorType.sensorValueType
            name2Type[columnName] = valueType
            putSamplingValue(samplingValues, columnName, valueType, rawNum, sensorData.stringValue)
            val isCanonical = deviceName == null || !canonicalTypes.contains(sensorType)
            if (isCanonical && rawNum != null) {
                recordCanonicalSummaryField(sensorType, rawNum, summaryValues, acc)
                canonicalTypes.add(sensorType)
            }
        }

        private fun recordCanonicalRunningDynamics(
            sensorType: SensorType,
            value: Double,
            acc: SensorIngestionAcc
        ) {
            when (sensorType) {
                SensorType.VERTICAL_RATIO -> acc.canonicalExplicitVr = value
                SensorType.VERTICAL_OSCILLATION -> acc.canonicalVoCm = value
                SensorType.STEP_LENGTH -> acc.canonicalStepLengthM = value
                else -> Unit
            }
        }

        private fun putSamplingValue(
            samplingValues: ContentValues,
            columnName: String,
            valueType: SensorValueType,
            rawNum: Number?,
            stringValue: String?
        ) {
            when (valueType) {
                SensorValueType.INTEGER -> if (rawNum != null) samplingValues.put(columnName, rawNum.toInt())
                SensorValueType.DOUBLE -> if (rawNum != null) samplingValues.put(columnName, rawNum.toDouble())
                else -> samplingValues.put(columnName, stringValue)
            }
        }

        private fun recordCanonicalSummaryField(
            sensorType: SensorType,
            rawNum: Number,
            summaryValues: ContentValues,
            acc: SensorIngestionAcc
        ) {
            when (sensorType) {
                SensorType.TIME_TOTAL -> summaryValues.put(WorkoutSummaries.TIME_TOTAL_s, rawNum.toInt())
                SensorType.TIME_ACTIVE -> summaryValues.put(WorkoutSummaries.TIME_ACTIVE_s, rawNum.toInt())
                SensorType.DISTANCE_m -> {
                    acc.distanceTotalM = rawNum.toDouble()
                    summaryValues.put(WorkoutSummaries.DISTANCE_TOTAL_m, acc.distanceTotalM)
                }
                SensorType.CALORIES -> summaryValues.put(WorkoutSummaries.CALORIES, rawNum.toInt())
                SensorType.LAP_NR -> {
                    acc.lapNr = rawNum.toInt()
                    summaryValues.put(WorkoutSummaries.LAPS, acc.lapNr)
                }
                SensorType.ASCENT -> summaryValues.put(WorkoutSummaries.ASCENDING, rawNum.toDouble())
                SensorType.DESCENT -> summaryValues.put(WorkoutSummaries.DESCENDING, rawNum.toDouble())
                else -> Unit
            }
        }

        private fun applyDerivedVerticalRatioIfNeeded(
            acc: SensorIngestionAcc,
            samplingValues: ContentValues,
            name2Type: MutableMap<String, SensorValueType>,
            observedTypes: MutableSet<SensorType>
        ) {
            if (!RunningDynamicsMath.isValidVerticalRatioPct(acc.canonicalExplicitVr)) {
                val derivedVr = RunningDynamicsMath.deriveVerticalRatioPct(acc.canonicalVoCm, acc.canonicalStepLengthM)
                if (derivedVr != null) {
                    samplingValues.put(SensorType.VERTICAL_RATIO.name, derivedVr)
                    name2Type[SensorType.VERTICAL_RATIO.name] = SensorValueType.DOUBLE
                    observedTypes.add(SensorType.VERTICAL_RATIO)
                }
            }
        }

        /**
         * Synchronously replays [buffered] resume ticks into [activeLiveSession] on `mScheduler`
         * (strictly ahead of tick `t + 1`), stamps each buffered row with eviction-safe monotonic
         * `TIME_ACTIVE` / `TIME_LAP` derived from `buffered.size`, and recomputes authoritative
         * `WorkoutSummaries.TIME_ACTIVE_s` & `SPEED_AVERAGE_mps` (+ `SPEED_mps` `AVG` extrema)
         * from [postActiveSec] (`REQ-TRK-111.2`).
         */
        @JvmStatic
        @Suppress("LongParameterList")
        fun replayBufferedSamplesSynchronously(
            activeLiveSession: LiveWorkoutSession?,
            isRehydrating: Boolean,
            buffered: List<PendingResumeSample>,
            postActiveSec: Int,
            postLapSec: Int,
            fallbackDistanceTotalM: Double
        ): BackfillCommitBatch {
            val safePostActive = postActiveSec.coerceAtLeast(0)
            val safePostLap = postLapSec.coerceAtLeast(0)
            val rows = ArrayList<NonCausalAutoPauseSampleStore.BackfillRow>(buffered.size)
            val extremaUpdates = ArrayList<ExtremaUpdate>()
            val streamIncrements = ArrayList<StreamIncrement>()
            val suppressExtrema = activeLiveSession?.isExtremaRehydrateDegraded == true
            val count = buffered.size

            for ((idx, sample) in buffered.withIndex()) {
                val rowActive = (safePostActive - count + 1 + idx).coerceAtLeast(0)
                val rowLap = (safePostLap - count + 1 + idx).coerceAtLeast(0)
                val rowValues = ContentValues(sample.samplingValues).apply {
                    put(SensorType.TIME_ACTIVE.name, rowActive)
                    put(SensorType.TIME_LAP.name, rowLap)
                }
                rows.add(NonCausalAutoPauseSampleStore.BackfillRow(rowValues, sample.name2Type))

                if (activeLiveSession != null && !isRehydrating) {
                    for (obs in sample.observedSensorTypes) {
                        activeLiveSession.recordObservedSensorType(obs)
                    }
                    val isLast = (idx == count - 1)
                    replaySingleSampleToLiveSession(
                        activeLiveSession, sample, suppressExtrema, isLast, extremaUpdates, streamIncrements
                    )
                }
            }

            val lastSample = buffered.last()
            val lastSummaryValues = ContentValues(lastSample.summaryValues)
            lastSummaryValues.put(WorkoutSummaries.TIME_ACTIVE_s, safePostActive)
            val finalDist = lastSummaryValues.getAsDouble(WorkoutSummaries.DISTANCE_TOTAL_m)
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?: lastSample.distanceTotalM.takeIf { it.isFinite() && it >= 0.0 }
                ?: fallbackDistanceTotalM.coerceAtLeast(0.0)
            val avgSpeed = NonCausalAutoPauseSampleStore.computeAuthoritativeAvgSpeed(finalDist, safePostActive)
            lastSummaryValues.put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeed)

            if (activeLiveSession != null && !isRehydrating && !suppressExtrema) {
                val speedStats = activeLiveSession.getSensorStatsSnapshot(SensorType.SPEED_mps)
                extremaUpdates.add(
                    ExtremaUpdate(SensorType.SPEED_mps, ExtremaType.AVG, avgSpeed, null, speedStats?.count)
                )
            }

            return BackfillCommitBatch(
                rows = rows,
                lastSummaryValues = lastSummaryValues,
                extremaUpdates = extremaUpdates,
                streamIncrements = streamIncrements,
                finalDistanceTotalM = finalDist
            )
        }

        @Suppress("LongParameterList")
        private fun replaySingleSampleToLiveSession(
            activeLiveSession: LiveWorkoutSession,
            sample: PendingResumeSample,
            suppressExtrema: Boolean,
            includeNonSpeedAvg: Boolean,
            extremaOut: MutableList<ExtremaUpdate>,
            streamsOut: MutableList<StreamIncrement>
        ) {
            for ((sensorType, rawVal) in sample.trackedSensorValues) {
                val effectiveVal = resolveEffectiveTrackedValue(
                    activeLiveSession, sensorType, rawVal, sample.currentPos
                )
                val changed = activeLiveSession.addSample(sensorType, effectiveVal, sample.currentPos)
                activeLiveSession.addLapRunningDynamicsSample(sensorType, effectiveVal)
                if (changed != 0 && !suppressExtrema) {
                    appendExtremaUpdates(activeLiveSession, sensorType, changed, includeNonSpeedAvg, extremaOut)
                }
            }
            val rawInc = activeLiveSession.recordStreamPoint(sample.currentPos, sample.altitudeM, sample.distanceTotalM)
            if (rawInc != null && !activeLiveSession.isAnyStreamRehydrateDegraded) {
                streamsOut.add(rawInc)
            }
        }

        private fun resolveEffectiveTrackedValue(
            activeLiveSession: LiveWorkoutSession,
            sensorType: SensorType,
            rawVal: Double,
            currentPos: LatLng?
        ): Double {
            val startPos = activeLiveSession.startLatLng
            return if (sensorType == SensorType.LINE_DISTANCE_m && currentPos != null && startPos != null) {
                WorkoutClusterEngine.distanceBetween(startPos, currentPos).toDouble()
            } else {
                rawVal
            }
        }

        private fun appendExtremaUpdates(
            activeLiveSession: LiveWorkoutSession,
            sensorType: SensorType,
            changed: Int,
            includeNonSpeedAvg: Boolean,
            extremaOut: MutableList<ExtremaUpdate>
        ) {
            val stats = activeLiveSession.getSensorStatsSnapshot(sensorType) ?: return
            if ((changed and LiveWorkoutSession.RunningStats.CHANGED_MIN) != 0) {
                extremaOut.add(ExtremaUpdate(sensorType, ExtremaType.MIN, stats.min, stats.minPos))
            }
            if ((changed and LiveWorkoutSession.RunningStats.CHANGED_MAX) != 0) {
                extremaOut.add(ExtremaUpdate(sensorType, ExtremaType.MAX, stats.max, stats.maxPos))
            }
            val shouldWriteAvg =
                (changed and LiveWorkoutSession.RunningStats.CHANGED_AVG) != 0 &&
                    sensorType != SensorType.SPEED_mps && includeNonSpeedAvg
            if (shouldWriteAvg) {
                extremaOut.add(ExtremaUpdate(sensorType, ExtremaType.AVG, stats.average, null, stats.count))
            }
        }

        private fun extractCurrentLatLng(
            banalService: BANALServiceComm,
            sensorsToTrack: Collection<SensorType>
        ): LatLng? {
            val trackCoords =
                sensorsToTrack.contains(SensorType.LATITUDE) && sensorsToTrack.contains(SensorType.LONGITUDE)
            val lat = if (trackCoords) extractBestDouble(banalService, SensorType.LATITUDE) else null
            val lon = if (lat != null) extractBestDouble(banalService, SensorType.LONGITUDE) else null
            return if (lat != null && lon != null) LatLng(lat, lon) else null
        }

        private fun resolveTrackedValue(banalService: BANALServiceComm, sensorType: SensorType): Double? {
            val best = extractBestDouble(banalService, sensorType)
            return when (sensorType) {
                SensorType.VERTICAL_RATIO -> RunningDynamicsMath.resolveVerticalRatioPct(
                    best,
                    extractBestDouble(banalService, SensorType.VERTICAL_OSCILLATION),
                    extractBestDouble(banalService, SensorType.STEP_LENGTH)
                )
                SensorType.PEDAL_POWER_BALANCE -> best?.takeIf {
                    com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
                        .isValidActiveBalanceSample(it, extractBestDouble(banalService, SensorType.POWER), true)
                }
                else -> best
            }
        }

        private fun extractBestDouble(banalService: BANALServiceComm, sensorType: SensorType): Double? {
            val data = banalService.getBestSensorData(sensorType)
            return (data?.value as? Number)?.toDouble()?.takeIf { it.isFinite() }
        }

        private fun resolveSampleColumnName(sensorType: SensorType, deviceName: String?): String {
            return when {
                deviceName == null -> sensorType.name
                deviceName in LOCATION_PROVIDER_DEVICES -> "${sensorType.name}_$deviceName"
                else -> SqliteSchemaUtils.quoteSqlIdentifier("${sensorType.name} ($deviceName)")
            }
        }
    }
}
