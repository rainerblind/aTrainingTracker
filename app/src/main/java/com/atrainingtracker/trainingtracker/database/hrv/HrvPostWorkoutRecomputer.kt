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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatNormalization
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.devices.hrv.DfaCalculator
import com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat
import com.atrainingtracker.banalservice.devices.hrv.HrvRmssdCalculator
import com.atrainingtracker.banalservice.devices.hrv.HrvRollingEngine
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityAnalyzer
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesHrRrBackfillHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.physiology.HrvDurabilityCalculator
import com.atrainingtracker.trainingtracker.physiology.HrvDurabilityStatus
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.math.sqrt

/**
 * Centered-window post-workout HRV recomputation engine (REQ-PER-034.3).
 *
 * Re-evaluates post-workout HRV metrics over persisted raw beat intervals using
 * non-causal bidirectional filtering:
 * - Centered DFA alpha 1 over 120s window (t ± 60s) with artifact gate suppression.
 * - Centered bias-free rMSSD over 60s window (t ± 30s).
 * - Eliminates the ~60s phase lag of live causal trailing filters.
 * - Updates `WorkoutSamples.db` trackpoint columns and `WorkoutSummaries.db` session extrema.
 */
object HrvPostWorkoutRecomputer {

    private const val TAG = "HrvPostWorkoutRecomp"
    const val WINDOW_DFA_HALF_MS = 60000L   // ±60s = 120s centered window
    const val WINDOW_RMSSD_HALF_MS = 30000L // ±30s = 60s centered window
    const val MIN_ARTIFACT_GATE_THRESHOLD_PERCENT = 3.0
    const val MAX_ARTIFACT_GATE_THRESHOLD_PERCENT = 5.0
    const val ARTIFACT_GATE_THRESHOLD_PERCENT = 5.0
    const val MIN_DFA_BEATS = 32
    const val MIN_RMSSD_PAIRS = HrvRmssdCalculator.POST_WORKOUT_MIN_VALID_PAIRS

    suspend fun recomputeWorkout(
        context: Context,
        workoutId: Long,
        artifactGateThresholdPercent: Double? = null
    ): Boolean = withContext(Dispatchers.IO) {
        @Suppress("TooGenericExceptionCaught")
        try {
            val effectiveGateThreshold = resolveEffectiveArtifactGateThreshold(context, artifactGateThresholdPercent)
            val summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
            val baseFileName = summariesDbManager.getBaseFileName(workoutId) ?: return@withContext false

            val rrRepository = WorkoutRrRepository.getInstance(context)
            val intervals = rrRepository.getIntervalsForWorkout(workoutId)
            if (intervals.isEmpty() || intervals.size < 10) {
                return@withContext false
            }

            // Convert to RrBeatEvents
            val beats = intervals.map { interval ->
                RrBeatEvent(
                    beatTimestampMs = interval.beatTimestampMs,
                    rrMs = interval.rrMs.toDouble(),
                    rawCounter = interval.beatIndex,
                    protocol = ProtocolType.BLE,
                    gapBeats = interval.gapBeats,
                    artifactFlag = interval.artifactFlag
                )
            }

            // Normalize chronological timestamp order before running centered artifact filter (REQ-TRK-085.3)
            val orderedBeats = RrBeatNormalization.sortAndNormalizeChronologically(beats)

            // Run post-hoc bidirectional centered artifact filter
            val artifactFilter = RrArtifactFilter()
            val filterResult = artifactFilter.filterBidirectionalBeats(orderedBeats)

            // Persist changed per-beat artifact/gap flags into WorkoutRr.db in an isolated transaction (REQ-HRV-048.2)
            if (filterResult.inputArtifactFlags.size == orderedBeats.size &&
                filterResult.inputGapBeats.size == orderedBeats.size
            ) {
                val flagUpdates = ArrayList<BeatQualityFlagUpdate>()
                for (i in orderedBeats.indices) {
                    val beat = orderedBeats[i]
                    val newFlag = filterResult.inputArtifactFlags[i]
                    val newGap = filterResult.inputGapBeats[i]
                    if (newFlag != beat.artifactFlag || newGap != beat.gapBeats) {
                        flagUpdates.add(
                            BeatQualityFlagUpdate(
                                beatIndex = beat.rawCounter,
                                artifactFlag = newFlag,
                                gapBeats = newGap
                            )
                        )
                    }
                }
                if (flagUpdates.isNotEmpty()) {
                    rrRepository.updateBeatQualityFlags(workoutId, flagUpdates)
                }
            }

            val filteredBeats = filterResult.beats
            val sortedBeats = filteredBeats.sortedBy { it.beatTimestampMs }
            val totalBeats = sortedBeats.size

            val samplesDbManager = WorkoutSamplesDatabaseManager.getInstance(context)
            val samplesDb = samplesDbManager.database
            val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

            val sampleRows = mutableListOf<SampleTimeRow>()
            try {
                samplesDb.query(
                    tableName,
                    arrayOf(WorkoutSamplesDbHelper.C_ID, WorkoutSamplesDbHelper.TIME),
                    null, null, null, null,
                    "${WorkoutSamplesDbHelper.C_ID} ASC"
                ).use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.C_ID)
                    val timeCol = cursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME)
                    var prevTs = 0L
                    while (cursor.moveToNext()) {
                        val rowId = cursor.getLong(idCol)
                        val timeStr = cursor.getString(timeCol)
                        val parsedTs = parseTimestampMs(timeStr)
                            ?: (if (prevTs > 0) prevTs + 1000L else sortedBeats.first().beatTimestampMs)
                        prevTs = parsedTs
                        sampleRows.add(SampleTimeRow(rowId, parsedTs))
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Table $tableName not available or query failed: ${e.message}")
                return@withContext false
            }

            if (sampleRows.isEmpty()) return@withContext false

            val rmssdValues = mutableListOf<Double>()
            val dfaValues = mutableListOf<Double>()

            val hasDfaCol = samplesDbManager.ensureColumnExists(
                samplesDb, tableName, SensorType.HRV_DFA_A1.name, "real", null
            )
            val hasRmssdCol = samplesDbManager.ensureColumnExists(
                samplesDb, tableName, SensorType.HRV_RMSSD.name, "real", null
            )
            val hasArtifactCol = samplesDbManager.ensureColumnExists(
                samplesDb, tableName, SensorType.HRV_ARTIFACT_RATE.name, "real", null
            )
            val hasSdnnCol = samplesDbManager.ensureColumnExists(
                samplesDb, tableName, SensorType.HRV_SDNN.name, "real", null
            )

            val existingCols = SqliteSchemaUtils.getTableColumnNames(samplesDb, tableName)
            val targetHrvCols = buildList {
                if (hasDfaCol && existingCols.contains(SensorType.HRV_DFA_A1.name)) {
                    add(HrvColumnBinding(SensorType.HRV_DFA_A1.name, HrvMetricKind.DFA_A1))
                }
                if (hasRmssdCol && existingCols.contains(SensorType.HRV_RMSSD.name)) {
                    add(HrvColumnBinding(SensorType.HRV_RMSSD.name, HrvMetricKind.RMSSD))
                }
                if (hasArtifactCol && existingCols.contains(SensorType.HRV_ARTIFACT_RATE.name)) {
                    add(HrvColumnBinding(SensorType.HRV_ARTIFACT_RATE.name, HrvMetricKind.ARTIFACT_RATE))
                }
                if (hasSdnnCol && existingCols.contains(SensorType.HRV_SDNN.name)) {
                    add(HrvColumnBinding(SensorType.HRV_SDNN.name, HrvMetricKind.SDNN))
                }
                addAll(resolveTargetH10PerDeviceHrvColumns(context, tableName, existingCols))
                addAll(resolveTargetVirtualHrvMetricsColumns(context, existingCols))
            }.distinctBy { it.columnName }
            if (targetHrvCols.isEmpty()) {
                Log.w(TAG, "No writable HRV columns available on $tableName; skipping sample UPDATE")
                return@withContext false
            }
            val setClause = targetHrvCols.joinToString(", ") {
                "${WorkoutSamplesHrRrBackfillHelper.quoteSqlIdentifier(it.columnName)} = ?"
            }
            val updateSql = "UPDATE $tableName SET $setClause WHERE ${WorkoutSamplesDbHelper.C_ID} = ?"

            samplesDb.inTransaction {
                samplesDb.compileStatement(updateSql).use { stmt ->
                    var dfaLeft = 0
                    var dfaRight = 0
                    var rmssdLeft = 0
                    var rmssdRight = 0

                    var lastGridTimeMs: Long? = null
                    var cachedDfaAlpha1: Double? = null
                    var cachedRmssd: Double? = null
                    var cachedArtifactRate: Double = 0.0
                    var cachedSdnn: Double? = null

                    for (row in sampleRows) {
                        val t = row.timestampMs

                        // Evaluate metrics on 5s grid (REQ-PER-034.3, REQ-SET-141.3)
                        val prevGrid = lastGridTimeMs
                        val shouldEvaluate = (prevGrid == null || (t - prevGrid >= 5000L))
                        if (shouldEvaluate) {
                            lastGridTimeMs = t

                            // 1. Artifact rate, DFA alpha 1 & centered 120s SDNN in window [t - 60s, t + 60s]
                            val dfaMinTs = t - WINDOW_DFA_HALF_MS
                            val dfaMaxTs = t + WINDOW_DFA_HALF_MS

                            if (dfaLeft > 0 && dfaLeft <= totalBeats && (dfaLeft == totalBeats || sortedBeats[dfaLeft].beatTimestampMs > dfaMinTs)) {
                                if (dfaMinTs < sortedBeats[dfaLeft - 1].beatTimestampMs) {
                                    dfaLeft = 0
                                    dfaRight = 0
                                }
                            }
                            while (dfaLeft < totalBeats && sortedBeats[dfaLeft].beatTimestampMs < dfaMinTs) {
                                dfaLeft++
                            }
                            if (dfaRight < dfaLeft) {
                                dfaRight = dfaLeft
                            }
                            while (dfaRight < totalBeats && sortedBeats[dfaRight].beatTimestampMs <= dfaMaxTs) {
                                dfaRight++
                            }

                            val dfaBeats = sortedBeats.subList(dfaLeft, dfaRight)
                            val artifactCount = dfaBeats.count { it.isArtifact }
                            cachedArtifactRate = if (dfaBeats.isNotEmpty()) {
                                (artifactCount.toDouble() / dfaBeats.size) * 100.0
                            } else 0.0

                            cachedDfaAlpha1 = if (cachedArtifactRate <= effectiveGateThreshold && dfaBeats.size >= MIN_DFA_BEATS) {
                                val nnIntervals = dfaBeats.map { it.correctedRrMs }.toDoubleArray()
                                val calculated = DfaCalculator.computeDfaAlpha1(nnIntervals)
                                if (calculated.isFinite() && calculated > 0.0) calculated else null
                            } else null

                            cachedSdnn = computeCenteredWindowSdnn(dfaBeats, cachedArtifactRate, effectiveGateThreshold)

                            // 2. Bias-free rMSSD in centered window [t - 30s, t + 30s]
                            val rmssdMinTs = t - WINDOW_RMSSD_HALF_MS
                            val rmssdMaxTs = t + WINDOW_RMSSD_HALF_MS

                            if (rmssdLeft > 0 && rmssdLeft <= totalBeats && (rmssdLeft == totalBeats || sortedBeats[rmssdLeft].beatTimestampMs > rmssdMinTs)) {
                                if (rmssdMinTs < sortedBeats[rmssdLeft - 1].beatTimestampMs) {
                                    rmssdLeft = 0
                                    rmssdRight = 0
                                }
                            }
                            while (rmssdLeft < totalBeats && sortedBeats[rmssdLeft].beatTimestampMs < rmssdMinTs) {
                                rmssdLeft++
                            }
                            if (rmssdRight < rmssdLeft) {
                                rmssdRight = rmssdLeft
                            }
                            while (rmssdRight < totalBeats && sortedBeats[rmssdRight].beatTimestampMs <= rmssdMaxTs) {
                                rmssdRight++
                            }

                            val rmssdBeats = sortedBeats.subList(rmssdLeft, rmssdRight)
                            cachedRmssd = computeBiasFreeRmssd(rmssdBeats)
                        }

                        // Step-latch values to intermediate 1-Hz trackpoint rows
                        val dfaAlpha1 = cachedDfaAlpha1
                        val rmssd = cachedRmssd
                        val artifactRate = cachedArtifactRate
                        val sdnn = cachedSdnn

                        if (dfaAlpha1 != null) dfaValues.add(dfaAlpha1)
                        if (rmssd != null) rmssdValues.add(rmssd)

                        for (idx in targetHrvCols.indices) {
                            val bindValue: Double? = when (targetHrvCols[idx].kind) {
                                HrvMetricKind.DFA_A1 -> dfaAlpha1
                                HrvMetricKind.RMSSD -> rmssd
                                HrvMetricKind.ARTIFACT_RATE -> artifactRate
                                HrvMetricKind.SDNN -> sdnn
                            }
                            if (bindValue != null) {
                                stmt.bindDouble(idx + 1, bindValue)
                            } else {
                                stmt.bindNull(idx + 1)
                            }
                        }
                        stmt.bindLong(targetHrvCols.size + 1, row.rowId)
                        stmt.executeUpdateDelete()
                    }
                }
            }

            // 3. Update session extrema in WorkoutSummaries.db
            val sessionSdnn = computeSessionSdnn(sortedBeats, effectiveGateThreshold)
            summariesDbManager.database.inTransaction { summariesDb ->
                if (rmssdValues.isNotEmpty()) {
                    val minRmssd = rmssdValues.minOrNull() ?: 0.0
                    val maxRmssd = rmssdValues.maxOrNull() ?: 0.0
                    val avgRmssd = rmssdValues.average()
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_RMSSD, ExtremaType.MIN, minRmssd, null)
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_RMSSD, ExtremaType.MAX, maxRmssd, null)
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_RMSSD, ExtremaType.AVG, avgRmssd, null)
                }
                if (dfaValues.isNotEmpty()) {
                    val minDfa = dfaValues.minOrNull() ?: 0.0
                    val maxDfa = dfaValues.maxOrNull() ?: 0.0
                    val avgDfa = dfaValues.average()
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_DFA_A1, ExtremaType.MIN, minDfa, null)
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_DFA_A1, ExtremaType.MAX, maxDfa, null)
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_DFA_A1, ExtremaType.AVG, avgDfa, null)
                }
                if (sessionSdnn != null) {
                    summariesDbManager.updateExtremaValue(summariesDb, workoutId, SensorType.HRV_SDNN, ExtremaType.AVG, sessionSdnn, null)
                }
            }

            // 3b. Upsert HRV AccumulatedSensors types conditionally based on actually computed outputs (REQ-TRK-084.4)
            try {
                val hrvAccumulated = mutableSetOf(SensorType.HRV_ARTIFACT_RATE)
                if (rmssdValues.isNotEmpty()) {
                    hrvAccumulated.add(SensorType.HRV_RMSSD)
                }
                if (dfaValues.isNotEmpty()) {
                    hrvAccumulated.add(SensorType.HRV_DFA_A1)
                }
                if (sessionSdnn != null) {
                    hrvAccumulated.add(SensorType.HRV_SDNN)
                }
                summariesDbManager.saveAccumulatedSensorTypes(workoutId, hrvAccumulated)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Could not upsert HRV accumulated sensor types for workout $workoutId: ${e.message}")
            }

            // 4. Compute and persist Autonomic Durability & Drift (REQ-PER-038, ATT-4970)
            try {
                val repoPort = HrvPostWorkoutRepositoryRegistry.resolveOrNull(context)
                val trackPoints = repoPort?.getBestOrTelemetryTrackPoints(workoutId).orEmpty()
                if (trackPoints.isNotEmpty()) {
                    val durability = HrvDurabilityCalculator.calculateDurability(trackPoints)
                    if (durability.status == HrvDurabilityStatus.VALID) {
                        summariesDbManager.database.inTransaction { db ->
                            durability.freshBaselineMean?.let {
                                summariesDbManager.updateExtremaValue(
                                    db, workoutId, SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_FRESH_BASELINE, it, null
                                )
                            }
                            durability.lateMean?.let {
                                summariesDbManager.updateExtremaValue(
                                    db, workoutId, SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_LATE_MEAN, it, null
                                )
                            }
                            durability.durabilityDriftPct?.let {
                                summariesDbManager.updateExtremaValue(
                                    db, workoutId, SensorType.HRV_DFA_A1, ExtremaType.DFA_A1_DRIFT_PCT, it, null
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Autonomic durability calculation skipped or failed: ${e.message}")
            }

            try {
                HrvPostWorkoutRepositoryRegistry.resolveOrNull(context)?.refreshWorkout(workoutId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Could not refresh WorkoutRepository after HRV recomputation: ${e.message}")
            }

            Log.i(TAG, "Recomputed centered HRV streams for workout $workoutId ($baseFileName): ${dfaValues.size} DFA, ${rmssdValues.size} rMSSD samples")
            return@withContext true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error recomputing centered HRV streams for workout $workoutId: ${e.message}", e)
            return@withContext false
        }
    }

    /**
     * Resolves and clamps the effective artifact suppression threshold to `[3.0, 5.0]` (`REQ-HRV-048.4`).
     */
    private fun resolveEffectiveArtifactGateThreshold(context: Context, overridePercent: Double?): Double {
        val raw = overridePercent ?: try {
            if (TuningPreferencesDataStore.hasInitializedInstance()) {
                TuningPreferencesDataStore.getInstance(context).getTuningConfig().hrvArtifactGateThresholdPercent.toDouble()
            } else {
                ARTIFACT_GATE_THRESHOLD_PERCENT
            }
        } catch (_: Exception) {
            ARTIFACT_GATE_THRESHOLD_PERCENT
        }
        return clampArtifactGateThreshold(raw)
    }

    private fun clampArtifactGateThreshold(thresholdPercent: Double): Double {
        return if (thresholdPercent.isFinite()) {
            thresholdPercent.coerceIn(MIN_ARTIFACT_GATE_THRESHOLD_PERCENT, MAX_ARTIFACT_GATE_THRESHOLD_PERCENT)
        } else {
            ARTIFACT_GATE_THRESHOLD_PERCENT
        }
    }

    /**
     * Computes unbiased whole-session SDNN across valid non-artifact beats pursuant to REQ-PER-034.3
     * and REQ-HRV-048.4. Requires at least 2 valid beats and overall artifact rate <= clamped gate threshold.
     */
    @JvmStatic
    @JvmOverloads
    fun computeSessionSdnn(
        beats: List<FilteredRrBeat>,
        artifactGateThresholdPercent: Double = ARTIFACT_GATE_THRESHOLD_PERCENT
    ): Double? {
        if (beats.isEmpty()) return null
        val effectiveGate = clampArtifactGateThreshold(artifactGateThresholdPercent)
        val artifactCount = beats.count { it.isArtifact }
        val artifactRate = (artifactCount.toDouble() / beats.size) * 100.0
        if (artifactRate > effectiveGate) {
            return null
        }
        val validBeats = beats.filter { !it.isArtifact }
        if (validBeats.size < 2) {
            return null
        }
        val mean = validBeats.map { it.correctedRrMs }.average()
        var sumSquaredDiffs = 0.0
        for (beat in validBeats) {
            val diff = beat.correctedRrMs - mean
            sumSquaredDiffs += diff * diff
        }
        val sdnn = sqrt(sumSquaredDiffs / (validBeats.size - 1).toDouble())
        return if (sdnn.isFinite() && !sdnn.isNaN()) sdnn else null
    }

    /**
     * Evaluates bias-free rMSSD from successive valid (non-artifact) beat intervals (`REQ-MIG-061.2`).
     */
    fun computeBiasFreeRmssd(beats: List<FilteredRrBeat>): Double? {
        return HrvRmssdCalculator.computeBiasFreeRmssd(beats, MIN_RMSSD_PAIRS)
    }

    /**
     * Evaluates signal quality over a collection of workout RR beats pursuant to REQ-TRK-067.6.
     */
    @JvmStatic
    fun analyzeSignalQuality(beats: List<FilteredRrBeat>): HrvSignalQualityResult {
        return HrvSignalQualityAnalyzer.analyzeBeats(beats)
    }

    private val FMT_DB_SPACE: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern("yyyy-MM-dd HH:mm:ss")
        .optionalStart()
        .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
        .optionalEnd()
        .toFormatter(Locale.US)
    private val FMT_ISO_LOCAL: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    private val FMT_COMPACT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss", Locale.US)

    /**
     * Parses a persisted sample timestamp into UTC epoch milliseconds using static immutable
     * `java.time` formatters with zero per-sample `SimpleDateFormat` allocations (`REQ-MIG-058.2`).
     */
    internal fun parseTimestampMs(timeStr: String?): Long? {
        val trimmed = timeStr?.trim()
        if (trimmed.isNullOrEmpty()) return null
        return when (trimmed.getOrNull(10)) {
            ' ' -> parseLocalUtc(trimmed, FMT_DB_SPACE)
            'T' -> parseIsoTimestampMs(trimmed)
            '_' -> parseLocalUtc(trimmed, FMT_COMPACT)
            else -> parseLocalUtc(trimmed, FMT_DB_SPACE)
                ?: parseIsoTimestampMs(trimmed)
                ?: parseLocalUtc(trimmed, FMT_COMPACT)
        }
    }

    private fun parseIsoTimestampMs(trimmed: String): Long? {
        val last = trimmed.last()
        val hasExplicitOffset = last == 'Z' || last == 'z' ||
            trimmed.indexOf('+', startIndex = 11) >= 0 ||
            trimmed.indexOf('-', startIndex = 11) >= 0
        if (hasExplicitOffset) {
            try {
                return OffsetDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            } catch (_: Exception) {
            }
        }
        return parseLocalUtc(trimmed, FMT_ISO_LOCAL)
    }

    private fun parseLocalUtc(trimmed: String, formatter: DateTimeFormatter): Long? {
        return try {
            LocalDateTime.parse(trimmed, formatter).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Computes centered 120s unbiased sample SDNN (`N - 1`) over valid non-artifact beats
     * (`>= HrvRollingEngine.MIN_SDNN_VALID_BEATS`, gated by [effectiveGateThreshold]) (`REQ-SET-141.3`).
     */
    internal fun computeCenteredWindowSdnn(
        beats: List<FilteredRrBeat>,
        artifactRatePercent: Double,
        effectiveGateThreshold: Double
    ): Double? {
        val validBeats = if (beats.isEmpty() || artifactRatePercent > effectiveGateThreshold) {
            emptyList()
        } else {
            beats.filter { !it.isArtifact }
        }
        if (validBeats.size < HrvRollingEngine.MIN_SDNN_VALID_BEATS) return null
        val mean = validBeats.sumOf { it.correctedRrMs } / validBeats.size.toDouble()
        var sumSq = 0.0
        for (beat in validBeats) {
            val diff = beat.correctedRrMs - mean
            sumSq += diff * diff
        }
        val sdnn = sqrt(sumSq / (validBeats.size - 1).toDouble())
        return if (sdnn.isFinite() && !sdnn.isNaN()) sdnn else null
    }

    private val HRV_COLUMN_PREFIXES = listOf(
        "${SensorType.HRV_DFA_A1.name} (" to HrvMetricKind.DFA_A1,
        "${SensorType.HRV_RMSSD.name} (" to HrvMetricKind.RMSSD,
        "${SensorType.HRV_ARTIFACT_RATE.name} (" to HrvMetricKind.ARTIFACT_RATE,
        "${SensorType.HRV_SDNN.name} (" to HrvMetricKind.SDNN
    )

    private fun parsePerDeviceHrvColumn(col: String): Pair<String, HrvColumnBinding>? {
        if (!col.endsWith(")")) return null
        return HRV_COLUMN_PREFIXES.firstNotNullOfOrNull { (prefix, kind) ->
            if (!col.startsWith(prefix, ignoreCase = true)) {
                null
            } else {
                col.substring(prefix.length, col.length - 1)
                    .takeIf { it.isNotBlank() }
                    ?.let { devName -> devName to HrvColumnBinding(col, kind) }
            }
        }
    }

    private fun collectPerDeviceHrvColumns(
        existingCols: Set<String>
    ): Map<String, Pair<String, MutableList<HrvColumnBinding>>> {
        val perDeviceByKey = LinkedHashMap<String, Pair<String, MutableList<HrvColumnBinding>>>()
        for (col in existingCols) {
            val (devName, binding) = parsePerDeviceHrvColumn(col) ?: continue
            val key = devName.lowercase(Locale.ROOT)
            val entry = perDeviceByKey.getOrPut(key) { devName to mutableListOf() }
            entry.second.add(binding)
        }
        return perDeviceByKey
    }

    internal fun isCanonicalVirtualHrvMetricsName(deviceName: String): Boolean {
        val normalized = deviceName.trim().lowercase(Locale.ROOT)
        return normalized == "hrv metrics" ||
            normalized == DeviceType.HRV_METRICS.name.lowercase(Locale.ROOT) ||
            normalized == "hrv-metrics"
    }

    /**
     * Resolves existing virtual composite `HRV_* (<HRV metrics>)` columns in `PRAGMA table_info`
     * without fabricating absent columns (`REQ-PER-034.3`, `ATT-10834`).
     *
     * Matches canonical [HRVMetricsDevice] names (`"HRV metrics"`, `DeviceType.HRV_METRICS`) and any
     * [DevicesDatabaseManager] entry typed [DeviceType.HRV_METRICS], while respecting physical
     * [DeviceType.HRM] overrides when explicitly registered in `Devices.db`.
     */
    @Suppress("TooGenericExceptionCaught")
    internal fun resolveTargetVirtualHrvMetricsColumns(
        context: Context,
        existingCols: Set<String>
    ): List<HrvColumnBinding> {
        val perDeviceByKey = collectPerDeviceHrvColumns(existingCols)
        if (perDeviceByKey.isEmpty()) return emptyList()

        val devicesDb = try {
            DevicesDatabaseManager.getInstance(context)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }
        val cachedDevices = try {
            devicesDb?.allDevicesForCache
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }

        val resolved = mutableListOf<HrvColumnBinding>()
        for ((_, devPair) in perDeviceByKey) {
            val (colDev, bindings) = devPair
            val dbMatches = cachedDevices?.filter { (it.name ?: "").equals(colDev, ignoreCase = true) }
            val isVirtualHrvMetrics = if (!dbMatches.isNullOrEmpty()) {
                dbMatches.any { it.type == DeviceType.HRV_METRICS }
            } else {
                isCanonicalVirtualHrvMetricsName(colDev)
            }
            if (isVirtualHrvMetrics) {
                resolved.addAll(bindings)
            }
        }
        return resolved
    }

    /**
     * Resolves existing per-device Polar H10 `HRV_* (<deviceName>)` columns in `PRAGMA table_info`
     * without fabricating absent columns (`REQ-SET-141.3`).
     *
     * Authoritatively trusts [DevicesDatabaseManager] + [PolarOfflineGattCoordinator.isPolarH10Device]
     * whenever `<colDev>` exists in `Devices.db` (excluding non-H10 devices without falling back to
     * `isPolarH10Name`), and requires `matchingH10DeviceNames.size == 1` in the workout table.
     */
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "TooGenericExceptionCaught")
    internal fun resolveTargetH10PerDeviceHrvColumns(
        context: Context,
        tableName: String,
        existingCols: Set<String>
    ): List<HrvColumnBinding> {
        val perDeviceByKey = collectPerDeviceHrvColumns(existingCols)
        if (perDeviceByKey.isEmpty()) return emptyList()

        val devicesDb = try {
            DevicesDatabaseManager.getInstance(context)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }
        val cachedDevices = try {
            devicesDb?.allDevicesForCache
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }

        val matchingH10Entries = mutableListOf<Pair<String, List<HrvColumnBinding>>>()
        for ((_, devPair) in perDeviceByKey) {
            val (colDev, bindings) = devPair
            val dbMatches = cachedDevices?.filter { (it.name ?: "").equals(colDev, ignoreCase = true) }
            val isH10 = if (devicesDb != null && !dbMatches.isNullOrEmpty()) {
                dbMatches.any { dev ->
                    dev.type == DeviceType.HRM && dev.protocol == Protocol.BLUETOOTH_LE &&
                        PolarOfflineGattCoordinator.isPolarH10Device(
                            context, dev.name ?: "", macAddress = devicesDb.getBluetoothMACAddress(dev.id)
                        )
                }
            } else {
                PolarOfflineGattCoordinator.isPolarH10Name(colDev)
            }
            if (isH10) matchingH10Entries.add(colDev to bindings)
        }

        return if (matchingH10Entries.size > 1) {
            val names = matchingH10Entries.map { it.first }
            Log.w(TAG, "Multiple Polar H10 HRV column sets ($names) in $tableName; updating composite HRV_* only.")
            emptyList()
        } else {
            matchingH10Entries.singleOrNull()?.second.orEmpty()
        }
    }

    internal enum class HrvMetricKind { DFA_A1, RMSSD, ARTIFACT_RATE, SDNN }
    internal data class HrvColumnBinding(val columnName: String, val kind: HrvMetricKind)
    private data class SampleTimeRow(val rowId: Long, val timestampMs: Long)
}
