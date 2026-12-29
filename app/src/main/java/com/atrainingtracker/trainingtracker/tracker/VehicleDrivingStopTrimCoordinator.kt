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

package com.atrainingtracker.trainingtracker.tracker

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.domain.crop.VehicleDrivingTrimMath
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates one-tap `"Stop & Trim"` handoff between the live car-driving alert UI / notification,
 * `TrackerService` workout stop finalization, and `WorkoutPostProcessingCoordinator` pre-export
 * tail truncation (`REQ-WKO-041.2`, `REQ-WKO-041.3`, `ATT-9837`).
 *
 * Safety invariants:
 * - Pending anchors are keyed by `sessionGeneration` (`ConcurrentHashMap`) so starting session N+1
 *   NEVER silently drops a queued session N Stop & Trim, and session N finalization NEVER wipes
 *   session N+1's armed anchor.
 */
@Suppress("TooGenericExceptionCaught")
object VehicleDrivingStopTrimCoordinator {

    private const val TAG = "VehicleDrivingStopTrim"

    const val ACTION_STOP_AND_TRIM_FROM_ALERT =
        "com.atrainingtracker.trainingtracker.VEHICLE_DRIVING_STOP_AND_TRIM"

    private const val REQ_CODE_STOP_AND_TRIM = 80503

    /** Immutable session-scoped pending tail-trim request. */
    data class PendingTrimRequest(
        val sessionGeneration: Int,
        val anchor: MultisportTelemetryAnchor
    )

    private val activeSessionGeneration = AtomicInteger(0)
    private val pendingTrimByGen = ConcurrentHashMap<Int, MultisportTelemetryAnchor>()

    /** Records new session generation, keeping gen-1 for queued finalization while pruning older orphans. */
    @JvmStatic
    fun onSessionStarted(sessionGeneration: Int) {
        activeSessionGeneration.set(sessionGeneration)
        pendingTrimByGen.remove(sessionGeneration)
        pendingTrimByGen.keys.removeIf { it < sessionGeneration - 1 }
    }

    /** Clears active session pending trim anchor without disturbing a still-finalizing previous session. */
    @JvmStatic
    fun clearPendingTrimAnchor() { pendingTrimByGen.remove(activeSessionGeneration.get()) }

    /** Clears pending anchor strictly for [sessionGeneration]; publishes FallbackUnmodified if dropped unconsumed. */
    @JvmStatic
    @JvmOverloads
    fun clearPendingTrimAnchorForGeneration(sessionGeneration: Int, workoutId: Long = -1L) {
        val dropped = pendingTrimByGen.remove(sessionGeneration)
        if (dropped != null && workoutId > 0L) {
            VehicleDrivingAlertStateRepository.publishTrimFeedback(
                VehicleDrivingTrimFeedback.FallbackUnmodified(workoutId)
            )
        }
    }

    /** Atomically consumes matching-generation anchor; preserves newer generations & reports stale drops. */
    @JvmStatic
    @JvmOverloads
    fun consumePendingTrimAnchor(expectedSessionGeneration: Int, workoutId: Long = -1L): MultisportTelemetryAnchor? {
        val matched = pendingTrimByGen.remove(expectedSessionGeneration)
        if (matched != null) return matched
        if (pendingTrimByGen.keys.removeIf { it < expectedSessionGeneration } && workoutId > 0L) {
            VehicleDrivingAlertStateRepository.publishTrimFeedback(
                VehicleDrivingTrimFeedback.FallbackUnmodified(workoutId)
            )
        }
        return null
    }

    /** Returns the armed pending trim request for [sessionGeneration] (defaults to active session). */
    @VisibleForTesting
    internal fun peekPendingTrimRequest(sessionGeneration: Int = activeSessionGeneration.get()): PendingTrimRequest? =
        pendingTrimByGen[sessionGeneration]?.let { PendingTrimRequest(sessionGeneration, it) }

    /** Arms the one-shot pending trim anchor (when eligible) and dispatches Stop & Trim via alert manager. */
    @JvmStatic
    @JvmOverloads
    fun requestStopAndTrim(
        context: Context,
        event: VehicleDrivingEvent? = VehicleDrivingAlertStateRepository.alertState.value.event
    ) {
        armIfEligible(event)
        VehicleDrivingAlertManager.handleStopAndTrimAction(context)
    }

    /** Arms pending trim directly for [event] under the active session generation. */
    internal fun armIfEligible(event: VehicleDrivingEvent?) {
        val gen = activeSessionGeneration.get()
        if (VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(event) && event != null) {
            pendingTrimByGen[gen] = event.preDriveExitAnchor
        } else {
            pendingTrimByGen.remove(gen)
        }
    }

    /**
     * Attaches either 3 notification actions (`Stop & Trim`, concise `Stop only`, `I'm not driving`)
     * when [event] is trim-eligible, or the existing 2 actions (`Stop Tracking`, `I'm not driving`)
     * when ineligible (`REQ-WKO-041.4`).
     */
    internal fun addNotificationActions(
        builder: NotificationCompat.Builder,
        context: Context,
        event: VehicleDrivingEvent?,
        stopPendingIntent: PendingIntent,
        notDrivingPendingIntent: PendingIntent
    ): NotificationCompat.Builder {
        if (VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(event)) {
            val stopAndTrimPi = PendingIntent.getBroadcast(
                context,
                REQ_CODE_STOP_AND_TRIM,
                Intent(ACTION_STOP_AND_TRIM_FROM_ALERT).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                R.drawable.control_stop,
                context.getString(R.string.vehicle_driving_action_stop_and_trim),
                stopAndTrimPi
            )
            builder.addAction(
                0,
                context.getString(R.string.vehicle_driving_action_stop_only),
                stopPendingIntent
            )
        } else {
            builder.addAction(
                R.drawable.control_stop,
                context.getString(R.string.vehicle_driving_action_stop_tracking),
                stopPendingIntent
            )
        }
        return builder.addAction(
            0,
            context.getString(R.string.vehicle_driving_action_not_driving),
            notDrivingPendingIntent
        )
    }

    /**
     * Executes transactional car-driving tail truncation inside `WorkoutPostProcessingCoordinator`
     * strictly before HRV/ERTS recomputation and export (`REQ-WKO-041.2`, `REQ-WKO-041.3`,
     * `REQ-WKO-041.6`, `ATT-10073`).
     *
     * On crop success, recomputes workout identity, cluster match, Lieblingsorte auto-naming,
     * commute/trainer flags, and milestone evaluation strictly on the trimmed workout geometry.
     * On trim failure or ineligibility, falls back to computing metadata on the unmodified workout
     * when `endWorkout()` deferred Stages 4–6 (`metadataHints.deferredFromEndWorkout`).
     */
    @Suppress("LongParameterList")
    suspend fun executeTailTrim(
        context: Context,
        workoutId: Long,
        anchor: MultisportTelemetryAnchor,
        repository: WorkoutRepository = WorkoutRepository.getInstance(context),
        rrRepository: WorkoutRrRepository = WorkoutRrRepository.getInstance(context),
        metadataHints: PostWorkoutFinalizer.PostTrimMetadataHints = PostWorkoutFinalizer.PostTrimMetadataHints(),
        metadataRecomputer: (Context, Long, PostWorkoutFinalizer.PostTrimMetadataHints, WorkoutRepository) -> Unit =
            { ctx, id, hints, repo ->
                PostWorkoutFinalizer.recomputeMetadataAfterTailTrim(
                    context = ctx,
                    workoutId = id,
                    hints = hints,
                    repository = repo
                )
            }
    ): Boolean {
        return try {
            val samples = repository.getCropSamplePoints(workoutId)
            val endIndex = VehicleDrivingTrimMath.resolveTailTrimEndIndex(samples, anchor)
            if (endIndex == null) {
                safeWarn("Skipping tail trim for workout $workoutId: anchor ineligible for persisted samples")
                if (metadataHints.deferredFromEndWorkout) {
                    recomputeMetadataSafe(context, workoutId, metadataHints, repository, metadataRecomputer)
                }
                VehicleDrivingAlertStateRepository.publishTrimFeedback(
                    VehicleDrivingTrimFeedback.FallbackUnmodified(workoutId)
                )
                return false
            }
            val tailDurationS = VehicleDrivingTrimMath.effectiveDurationSeconds(samples, endIndex, samples.lastIndex)
            val tailDistanceM = (samples.last().distanceTotalM - samples[endIndex].distanceTotalM).coerceAtLeast(0.0)
            val cropResult = repository.cropWorkout(
                workoutId = workoutId,
                startIndex = 0,
                endIndex = endIndex,
                triggerExport = false
            )
            if (cropResult.isSuccess) {
                deleteTrimmedRrIntervalsSafe(rrRepository, workoutId, anchor.timestampMs)
                recomputeMetadataSafe(context, workoutId, metadataHints, repository, metadataRecomputer)
                VehicleDrivingAlertStateRepository.publishTrimFeedback(
                    VehicleDrivingTrimFeedback.Applied(workoutId, tailDurationS, tailDistanceM)
                )
                true
            } else {
                safeWarn("Tail trim failed for workout $workoutId: ${cropResult.exceptionOrNull()?.message}")
                if (metadataHints.deferredFromEndWorkout) {
                    recomputeMetadataSafe(context, workoutId, metadataHints, repository, metadataRecomputer)
                }
                VehicleDrivingAlertStateRepository.publishTrimFeedback(
                    VehicleDrivingTrimFeedback.FallbackUnmodified(workoutId)
                )
                false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            safeWarn("Unexpected error during tail trim for workout $workoutId: ${t.message}")
            if (metadataHints.deferredFromEndWorkout) {
                recomputeMetadataSafe(context, workoutId, metadataHints, repository, metadataRecomputer)
            }
            VehicleDrivingAlertStateRepository.publishTrimFeedback(
                VehicleDrivingTrimFeedback.FallbackUnmodified(workoutId)
            )
            false
        }
    }

    private fun recomputeMetadataSafe(
        context: Context,
        workoutId: Long,
        hints: PostWorkoutFinalizer.PostTrimMetadataHints,
        repository: WorkoutRepository,
        metadataRecomputer: (Context, Long, PostWorkoutFinalizer.PostTrimMetadataHints, WorkoutRepository) -> Unit
    ) {
        try {
            metadataRecomputer(context, workoutId, hints, repository)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            safeWarn("Failed recomputing post-trim metadata for workout $workoutId: ${t.message}")
        }
    }

    private suspend fun deleteTrimmedRrIntervalsSafe(
        rrRepository: WorkoutRrRepository,
        workoutId: Long,
        anchorTimestampMs: Long
    ) {
        if (anchorTimestampMs <= 0L) return
        try {
            rrRepository.deleteIntervalsAfterTimestamp(workoutId, anchorTimestampMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            safeWarn(
                "Failed deleting trimmed RR intervals after $anchorTimestampMs " +
                    "for workout $workoutId: ${t.message}"
            )
        }
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        activeSessionGeneration.set(0)
        pendingTrimByGen.clear()
    }

    private fun safeWarn(msg: String) {
        try {
            Log.w(TAG, msg)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }
}
