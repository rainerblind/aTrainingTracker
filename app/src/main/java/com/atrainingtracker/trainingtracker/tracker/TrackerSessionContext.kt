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

import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Per-session mutable recording state container owned by [TrackerService] (`REQ-STB-037.2`, `ATT-9939`).
 *
 * Isolates lap coordination, live ECG RR buffering/flushing, diagnostic error capture, and
 * active remote device attribution across overlapping `stop -> start` sessions so starting a
 * fresh `START_NORMAL` workout NEVER clears or mutates an in-flight finalization session on
 * `mDbExecutor`.
 *
 * Threading:
 * - Published via a single `volatile` field write on the Main Looper (`installSessionContext`).
 * - All internal monitors (`rrFlushLock`, [multisportLapCoordinator], [diagnosticCollector])
 *   are strictly disjoint in-memory leaf locks with zero nesting across any pair.
 */
class TrackerSessionContext private constructor(
    val sessionGeneration: Int,
    val multisportLapCoordinator: MultisportLapCoordinator,
    val liveRrQueue: ConcurrentLinkedQueue<WorkoutRrInterval>,
    val rrBeatIndexCounter: AtomicInteger,
    val lastRrBeatTimestampMs: AtomicLong,
    val lastRrFlushTimeMs: AtomicLong,
    val rrFlushLock: Any,
    val diagnosticCollector: WorkoutRecordingErrorCollector,
    val activeSessionDeviceIds: MutableSet<Long>
) {
    /** Latest submitted asynchronous RR batch flush future for this session. */
    @Volatile
    var pendingRrFlushFuture: Future<*>? = null

    /** Session-scoped base file name captured at `START_NORMAL` / resume (`REQ-STB-037.2`). */
    @Volatile
    var baseFileName: String? = null

    /** Session-scoped workout ID once inserted or resumed (`REQ-STB-037.2`, `REQ-STB-037.4`). */
    @Volatile
    var createdWorkoutId: Long = -1L

    companion object {
        /** Creates a fresh isolated [TrackerSessionContext] bound to [sessionGeneration]. */
        @JvmStatic
        fun create(sessionGeneration: Int): TrackerSessionContext = TrackerSessionContext(
            sessionGeneration = sessionGeneration,
            multisportLapCoordinator = MultisportLapCoordinator(),
            liveRrQueue = ConcurrentLinkedQueue(),
            rrBeatIndexCounter = AtomicInteger(0),
            lastRrBeatTimestampMs = AtomicLong(0L),
            lastRrFlushTimeMs = AtomicLong(0L),
            rrFlushLock = Any(),
            diagnosticCollector = WorkoutRecordingErrorCollector(),
            activeSessionDeviceIds = ConcurrentHashMap.newKeySet()
        )
    }
}
