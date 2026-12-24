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

package com.atrainingtracker.trainingtracker.tracker.model

import android.content.ContentValues
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToLong

/**
 * UI-independent live lap snapshot held inside [LiveWorkoutCardSnapshot] so `tracker.model`
 * remains completely free of `ui.*` and Compose dependencies (`REQ-PRO-143.4`, `ATT-9944`).
 */
data class LiveLapSnapshot(
    val id: Long = 0L,
    val workoutId: Long,
    val lapNr: Long,
    val timeStart: String? = null,
    val timeTotalS: Int,
    val distanceTotalM: Double,
    val speedAverageMps: Double,
    val name: String? = null,
    val description: String? = null
)

/**
 * Lightweight, immutable 1-Hz snapshot of the currently recording workout session
 * (`REQ-PER-047.1`, `REQ-PRO-143.4`).
 *
 * Scalar fields are nullable so that paused or resumed sessions never overwrite persisted
 * summary card values with zeros before an active sample updates that metric.
 */
data class LiveWorkoutCardSnapshot(
    val workoutId: Long,
    val activeTimeSec: Long? = null,
    val totalTimeSec: Long? = null,
    val distanceM: Double? = null,
    val avgSpeedMps: Double? = null,
    val ascentM: Long? = null,
    val descentM: Long? = null,
    val avgHeartRateBpm: Double? = null,
    val avgPowerWatts: Double? = null,
    val avgCadenceRpm: Double? = null,
    val laps: List<LiveLapSnapshot> = emptyList(),
    val isPaused: Boolean = false
)

/**
 * Dedicated O(1) in-memory reactive channel for live active workout card updates (`REQ-PER-047`).
 *
 * Updates strictly in memory at ~1 Hz without touching `WorkoutRepository._allWorkouts`,
 * without SQLite reloads, and without triggering downstream period/profile/location observers
 * (`REQ-STB-020`).
 */
class LiveWorkoutCardStateStore {

    private class RunningAverage(var sum: Double = 0.0, var count: Long = 0L) {
        fun reset() {
            sum = 0.0
            count = 0L
        }

        fun update(
            sample: Double?,
            authoritativeAvg: Double?,
            authoritativeCount: Int?,
            allowZero: Boolean
        ) {
            if (isValidMetric(authoritativeAvg, allowZero)) {
                val effectiveCount = (authoritativeCount ?: 1).coerceAtLeast(1).toLong()
                sum = authoritativeAvg!! * effectiveCount
                count = effectiveCount
            } else if (isValidMetric(sample, allowZero)) {
                sum += sample!!
                count += 1L
            }
        }

        fun currentOrFallback(fallback: Double?): Double? =
            if (count > 0L) sum / count else fallback
    }

    private data class AuthoritativeAverages(
        val hr: Double? = null,
        val hrCount: Int? = null,
        val power: Double? = null,
        val powerCount: Int? = null,
        val cadence: Double? = null,
        val cadenceCount: Int? = null
    )

    private val lock = Any()
    private val _snapshot = MutableStateFlow<LiveWorkoutCardSnapshot?>(null)
    val snapshot: StateFlow<LiveWorkoutCardSnapshot?> = _snapshot.asStateFlow()

    private var activeSessionWorkoutId: Long = -1L
    private var isSessionPaused: Boolean = false

    private val hrAverage = RunningAverage()
    private val powerAverage = RunningAverage()
    private val cadenceAverage = RunningAverage()
    private val sessionLaps: MutableList<LiveLapSnapshot> = mutableListOf()

    /**
     * Arms the live store for [workoutId] when tracking starts or resumes.
     * Clears any stale state belonging to a different workout without flashing zeroed metrics
     * before the first tick arrives.
     */
    fun onSessionStarted(workoutId: Long, isPaused: Boolean) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (activeSessionWorkoutId != workoutId) {
                resetAccumulatorsLocked()
                activeSessionWorkoutId = workoutId
                if (_snapshot.value?.workoutId != workoutId) {
                    _snapshot.value = null
                }
            }
            isSessionPaused = isPaused
            val current = _snapshot.value
            if (current != null && current.workoutId == workoutId && current.isPaused != isPaused) {
                _snapshot.value = current.copy(isPaused = isPaused)
            }
        }
    }

    /**
     * Returns `true` if [workoutId] is currently armed as the active tracking session.
     */
    fun isSessionActiveFor(workoutId: Long): Boolean {
        if (workoutId <= 0L) return false
        return synchronized(lock) { activeSessionWorkoutId == workoutId }
    }

    /**
     * Updates the pause state of an already-emitted live snapshot on `TRACKING <-> PAUSED` edges.
     */
    fun onPauseStateChanged(workoutId: Long, isPaused: Boolean) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (activeSessionWorkoutId != workoutId) return
            isSessionPaused = isPaused
            val current = _snapshot.value
            if (current != null && current.workoutId == workoutId && current.isPaused != isPaused) {
                _snapshot.value = current.copy(isPaused = isPaused)
            }
        }
    }

    /**
     * Updates the in-memory live snapshot in O(1) on each 1-Hz active tracking tick.
     *
     * When [authoritativeAvgHrBpm] / [authoritativeAvgPowerWatts] / [authoritativeAvgCadenceRpm]
     * are supplied (e.g., from periodic `LiveWorkoutSession` extrema flushes), the running
     * accumulators resync to those authoritative counts so resumed sessions remain exact.
     */
    fun onActiveTick(
        workoutId: Long,
        activeTimeSec: Long? = null,
        totalTimeSec: Long? = null,
        distanceM: Double? = null,
        avgSpeedMps: Double? = null,
        ascentM: Long? = null,
        descentM: Long? = null,
        hrSampleBpm: Double? = null,
        powerSampleWatts: Double? = null,
        cadenceSampleRpm: Double? = null,
        authoritativeAvgHrBpm: Double? = null,
        authoritativeAvgHrCount: Int? = null,
        authoritativeAvgPowerWatts: Double? = null,
        authoritativeAvgPowerCount: Int? = null,
        authoritativeAvgCadenceRpm: Double? = null,
        authoritativeAvgCadenceCount: Int? = null,
        requireActiveSession: Boolean = false
    ) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (!ensureActiveSessionLocked(workoutId, requireActiveSession)) return
            isSessionPaused = false

            hrAverage.update(hrSampleBpm, authoritativeAvgHrBpm, authoritativeAvgHrCount, allowZero = false)
            powerAverage.update(
                powerSampleWatts,
                authoritativeAvgPowerWatts,
                authoritativeAvgPowerCount,
                allowZero = true
            )
            cadenceAverage.update(
                cadenceSampleRpm,
                authoritativeAvgCadenceRpm,
                authoritativeAvgCadenceCount,
                allowZero = true
            )

            val prev = _snapshot.value?.takeIf { it.workoutId == workoutId }
            _snapshot.value = LiveWorkoutCardSnapshot(
                workoutId = workoutId,
                activeTimeSec = activeTimeSec ?: prev?.activeTimeSec,
                totalTimeSec = totalTimeSec ?: prev?.totalTimeSec,
                distanceM = distanceM ?: prev?.distanceM,
                avgSpeedMps = avgSpeedMps ?: prev?.avgSpeedMps,
                ascentM = ascentM ?: prev?.ascentM,
                descentM = descentM ?: prev?.descentM,
                avgHeartRateBpm = hrAverage.currentOrFallback(prev?.avgHeartRateBpm),
                avgPowerWatts = powerAverage.currentOrFallback(prev?.avgPowerWatts),
                avgCadenceRpm = cadenceAverage.currentOrFallback(prev?.avgCadenceRpm),
                laps = sessionLaps.toList(),
                isPaused = false
            )
        }
    }

    /**
     * Bridges `WorkoutRepository.recordLiveSample` [ContentValues] and [ExtremaUpdate]
     * payloads into [onActiveTick] strictly when [workoutId] is the active session.
     */
    fun onLiveSamplePersisted(
        workoutId: Long,
        summaryValues: ContentValues,
        samplingValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>
    ) {
        if (!isSessionActiveFor(workoutId)) return
        val averages = extractAuthoritativeAverages(extremaUpdates)

        onActiveTick(
            workoutId = workoutId,
            activeTimeSec = extractLong(summaryValues, WorkoutSummaries.TIME_ACTIVE_s),
            totalTimeSec = extractLong(summaryValues, WorkoutSummaries.TIME_TOTAL_s),
            distanceM = extractDouble(summaryValues, WorkoutSummaries.DISTANCE_TOTAL_m),
            avgSpeedMps = extractDouble(summaryValues, WorkoutSummaries.SPEED_AVERAGE_mps),
            ascentM = extractRoundedLong(summaryValues, WorkoutSummaries.ASCENDING),
            descentM = extractRoundedLong(summaryValues, WorkoutSummaries.DESCENDING),
            hrSampleBpm = extractSensorSample(samplingValues, SensorType.HR),
            powerSampleWatts = extractSensorSample(samplingValues, SensorType.POWER),
            cadenceSampleRpm = extractSensorSample(samplingValues, SensorType.CADENCE),
            authoritativeAvgHrBpm = averages.hr,
            authoritativeAvgHrCount = averages.hrCount,
            authoritativeAvgPowerWatts = averages.power,
            authoritativeAvgPowerCount = averages.powerCount,
            authoritativeAvgCadenceRpm = averages.cadence,
            authoritativeAvgCadenceCount = averages.cadenceCount,
            requireActiveSession = true
        )
    }

    /**
     * Updates total elapsed time on 1-Hz paused ticks without advancing active time or other metrics.
     */
    fun onPausedTick(
        workoutId: Long,
        totalTimeSec: Long,
        requireActiveSession: Boolean = true
    ) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (!ensureActiveSessionLocked(workoutId, requireActiveSession)) return
            isSessionPaused = true
            val prev = _snapshot.value?.takeIf { it.workoutId == workoutId }
            _snapshot.value = (prev ?: LiveWorkoutCardSnapshot(
                workoutId = workoutId,
                laps = sessionLaps.toList(),
                isPaused = true
            )).copy(
                totalTimeSec = totalTimeSec,
                isPaused = true
            )
        }
    }

    /**
     * Synchronizes rewound active time, total time, average speed, and pause state after
     * non-causal auto-pause debounce trim or stray pause-lag rewind (`REQ-TRK-111.1`, `REQ-TRK-111.3`).
     */
    @JvmOverloads
    fun onActiveTimeRewound(
        workoutId: Long,
        activeTimeSec: Long,
        totalTimeSec: Long,
        avgSpeedMps: Double?,
        isPaused: Boolean,
        requireActiveSession: Boolean = true
    ) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (!ensureActiveSessionLocked(workoutId, requireActiveSession)) return
            isSessionPaused = isPaused
            val prev = _snapshot.value?.takeIf { it.workoutId == workoutId }
            val safeActive = activeTimeSec.coerceAtLeast(0L)
            val safeTotal = totalTimeSec.coerceAtLeast(0L)
            val safeAvgSpeed = avgSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
            _snapshot.value = (prev ?: LiveWorkoutCardSnapshot(
                workoutId = workoutId,
                laps = sessionLaps.toList(),
                isPaused = isPaused
            )).copy(
                activeTimeSec = safeActive,
                totalTimeSec = safeTotal,
                avgSpeedMps = safeAvgSpeed,
                isPaused = isPaused
            )
        }
    }

    /**
     * Records a live lap split into the in-memory snapshot for [workoutId], deduplicating by
     * [LiveLapSnapshot.lapNr].
     */
    fun onLapSaved(
        workoutId: Long,
        lap: LiveLapSnapshot,
        requireActiveSession: Boolean = true
    ) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (!ensureActiveSessionLocked(workoutId, requireActiveSession)) return
            val existingIdx = sessionLaps.indexOfFirst { it.lapNr == lap.lapNr }
            if (existingIdx >= 0) {
                sessionLaps[existingIdx] = lap
            } else {
                sessionLaps.add(lap)
                sessionLaps.sortBy { it.lapNr }
            }
            val prev = _snapshot.value?.takeIf { it.workoutId == workoutId }
            _snapshot.value = (prev ?: LiveWorkoutCardSnapshot(
                workoutId = workoutId,
                isPaused = isSessionPaused
            )).copy(laps = sessionLaps.toList())
        }
    }

    /**
     * Clears the active session and resets [snapshot] to `null` when tracking stops or tears down.
     */
    fun clear() {
        synchronized(lock) {
            activeSessionWorkoutId = -1L
            isSessionPaused = false
            resetAccumulatorsLocked()
            _snapshot.value = null
        }
    }

    /**
     * Clears the active session strictly if it corresponds to [workoutId] (e.g., when a workout
     * is marked finished).
     */
    fun clearIfMatches(workoutId: Long) {
        if (workoutId <= 0L) return
        synchronized(lock) {
            if (activeSessionWorkoutId == workoutId || _snapshot.value?.workoutId == workoutId) {
                activeSessionWorkoutId = -1L
                isSessionPaused = false
                resetAccumulatorsLocked()
                _snapshot.value = null
            }
        }
    }

    private fun ensureActiveSessionLocked(workoutId: Long, requireActiveSession: Boolean): Boolean {
        if (requireActiveSession && activeSessionWorkoutId != workoutId) {
            return false
        }
        if (activeSessionWorkoutId != workoutId) {
            resetAccumulatorsLocked()
            activeSessionWorkoutId = workoutId
        }
        return true
    }

    private fun resetAccumulatorsLocked() {
        hrAverage.reset()
        powerAverage.reset()
        cadenceAverage.reset()
        sessionLaps.clear()
    }

    companion object {
        val Default: LiveWorkoutCardStateStore = LiveWorkoutCardStateStore()

        val snapshot: StateFlow<LiveWorkoutCardSnapshot?>
            get() = Default.snapshot

        private val LOCATION_PROVIDER_SUFFIXES = listOf("_gps", "_network", "_google_fused", "_att_fused")

        private fun isValidMetric(value: Double?, allowZero: Boolean): Boolean {
            return value != null && value.isFinite() && if (allowZero) value >= 0.0 else value > 0.0
        }

        private fun extractAuthoritativeAverages(extremaUpdates: List<ExtremaUpdate>): AuthoritativeAverages {
            var authHr: Double? = null
            var authHrCount: Int? = null
            var authPower: Double? = null
            var authPowerCount: Int? = null
            var authCadence: Double? = null
            var authCadenceCount: Int? = null

            for (update in extremaUpdates) {
                if (update.extrema != ExtremaType.AVG) continue
                when (update.type) {
                    SensorType.HR -> {
                        authHr = update.value
                        authHrCount = update.count
                    }
                    SensorType.POWER -> {
                        authPower = update.value
                        authPowerCount = update.count
                    }
                    SensorType.CADENCE -> {
                        authCadence = update.value
                        authCadenceCount = update.count
                    }
                    else -> Unit
                }
            }
            return AuthoritativeAverages(authHr, authHrCount, authPower, authPowerCount, authCadence, authCadenceCount)
        }

        private fun extractLong(values: ContentValues, key: String): Long? {
            val raw = if (values.containsKey(key)) values.get(key) else null
            return when (raw) {
                null -> null
                is Number -> raw.toLong()
                else -> values.getAsLong(key)
            }
        }

        private fun extractRoundedLong(values: ContentValues, key: String): Long? {
            val raw = if (values.containsKey(key)) values.get(key) else null
            return when (raw) {
                null -> null
                is Double -> if (raw.isFinite()) raw.roundToLong() else null
                is Float -> if (raw.isFinite()) raw.toDouble().roundToLong() else null
                is Number -> raw.toLong()
                else -> values.getAsDouble(key)?.takeIf { it.isFinite() }?.roundToLong()
            }
        }

        private fun extractDouble(values: ContentValues, key: String): Double? {
            val raw = if (values.containsKey(key)) values.get(key) else null
            val parsed = when (raw) {
                null -> null
                is Number -> raw.toDouble()
                else -> values.getAsDouble(key)
            }
            return parsed?.takeIf { it.isFinite() }
        }

        private fun extractSensorSample(values: ContentValues, sensorType: SensorType): Double? {
            val canonical = sensorType.name
            val direct = if (values.containsKey(canonical)) extractDouble(values, canonical) else null
            val providerCandidate = direct ?: LOCATION_PROVIDER_SUFFIXES.firstNotNullOfOrNull { suffix ->
                val providerKey = "$canonical$suffix"
                if (values.containsKey(providerKey)) extractDouble(values, providerKey) else null
            }
            val quotedPrefix = "\"$canonical ("
            return providerCandidate ?: values.keySet().firstNotNullOfOrNull { key ->
                if (key.startsWith(quotedPrefix) && key.endsWith(")\"")) extractDouble(values, key) else null
            }
        }
    }
}
