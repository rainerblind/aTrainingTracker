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

package com.atrainingtracker.trainingtracker.repositories

import android.content.ContentValues
import android.content.Context
import android.database.SQLException
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.SampleWriteFailureCallback
import com.atrainingtracker.trainingtracker.database.WorkoutSampleRawRow
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesRepositoryDao
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.tracker.model.ResumedWorkoutState
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.PowerSpeedHrSamples
import com.atrainingtracker.trainingtracker.ui.aftermath.SampleConsumer
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDuplicateMetadata
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutExportHeader
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSampleRecord
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSummaryUpdateData
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

/**
 * Cohesive domain collaborator handling live tracking sample ingestion, session creation/resumption,
 * import/export bridge queries, swim recalculation, and summary writes (`REQ-DAT-057.2`, `.3`).
 *
 * Delegates all raw SQLite/Cursor operations to [WorkoutSummariesRepositoryDao] and
 * [WorkoutSamplesRepositoryDao] with an injected [ioDispatcher].
 */
@Suppress("TooManyFunctions")
internal class WorkoutLiveIngestionService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val summariesDao: WorkoutSummariesRepositoryDao,
    private val samplesDao: WorkoutSamplesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val getLapsProvider: (Long) -> List<LapData>,
    private val hasRadarDataProvider: (Long, String) -> Boolean,
    private val queryWorkoutByIdProvider: (Long) -> WorkoutData?,
    private val reloadWorkoutProvider: suspend (Long) -> Unit
) {

    private val summariesManager: WorkoutSummariesDatabaseManager get() = managers.summariesManager()
    private val samplesManager: WorkoutSamplesDatabaseManager get() = managers.samplesManager()
    private val lapsDatabaseManager: LapsDatabaseManager get() = managers.lapsDatabaseManager()
    private val exportManager: ExportManager get() = managers.exportManager()

    fun warmUp() = summariesDao.warmUp()

    fun createNewTrackedWorkout(
        baseFileName: String,
        sportTypeId: Long,
        bSportType: BSportType,
        isTrainer: Boolean
    ): Long {
        val values = ContentValues().apply {
            put(WorkoutSummaries.GOAL, "")
            put(WorkoutSummaries.METHOD, "")
            put(WorkoutSummaries.GC_DATA, MySensorManager.EMPTY_GC_DATA)
            put(WorkoutSummaries.SPORT_ID, sportTypeId)
            put(WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummaries.WORKOUT_NAME, baseFileName)
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.SOURCE, WorkoutSource.TRACKED.name)
            put(WorkoutSummaries.FINISHED, 0)
            put(WorkoutSummaries.TRAINER, if (isTrainer) 1 else 0)
        }
        return insertWorkoutSummary(values)
    }

    fun updateWorkoutSportAndGcData(
        workoutId: Long,
        sportTypeId: Long,
        bSportType: BSportType,
        gcData: String?
    ) {
        val values = ContentValues().apply {
            put(WorkoutSummaries.SPORT_ID, sportTypeId)
            put(WorkoutSummaries.B_SPORT, bSportType.name)
            if (gcData != null) {
                put(WorkoutSummaries.GC_DATA, gcData)
            }
        }
        updateWorkoutSummary(workoutId, values)
    }

    fun updateWorkoutTotalTime(workoutId: Long, timeTotalS: Int) {
        val values = ContentValues().apply {
            put(WorkoutSummaries.TIME_TOTAL_s, timeTotalS)
        }
        updateWorkoutSummary(workoutId, values)
        LiveWorkoutCardStateStore.Default.onPausedTick(workoutId, timeTotalS.toLong())
    }

    fun updateWorkoutAuxiliaryMetadata(
        workoutId: Long,
        gcData: String?,
        sportTypeId: Long?,
        bSportType: BSportType?
    ) {
        val values = ContentValues()
        if (gcData != null) {
            values.put(WorkoutSummaries.GC_DATA, gcData)
        }
        if (sportTypeId != null && sportTypeId > 0L) {
            values.put(WorkoutSummaries.SPORT_ID, sportTypeId)
        }
        if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            values.put(WorkoutSummaries.B_SPORT, bSportType.name)
        }
        if (values.size() > 0) {
            updateWorkoutSummary(workoutId, values)
        }
    }

    fun markWorkoutFinishedBlocking(workoutId: Long): Boolean {
        runCatching { WorkoutPauseRepository.getInstance(application).closeOpenPausesForWorkout(workoutId) }
        val finished = summariesManager.setWorkoutFinished(workoutId)
        if (finished) {
            LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)
            ProFeatureManager.notifyWorkoutPersisted(application)
        }
        return finished
    }

    fun getResumedWorkoutState(): ResumedWorkoutState? {
        val row = summariesDao.queryResumedWorkoutRow() ?: return null
        val (timeLap, distanceLap) = resolveActiveLapCounters(
            row.workoutId,
            row.laps,
            row.timeActiveS,
            row.distanceTotalM
        )
        val lastAltitude = MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(
            samplesManager,
            row.baseFileName
        )
        return ResumedWorkoutState(
            row.baseFileName,
            row.workoutId,
            row.timeTotalS,
            row.timeActiveS,
            row.calories,
            row.laps,
            row.distanceTotalM,
            row.ascent,
            row.descent,
            timeLap,
            distanceLap,
            lastAltitude
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveActiveLapCounters(
        workoutId: Long,
        laps: Int,
        timeActive: Int,
        distanceTotal: Double
    ): Pair<Int, Double> {
        if (laps <= 1) return timeActive to distanceTotal
        return try {
            val completed = getLapsProvider(workoutId)
            if (completed.isEmpty()) {
                timeActive to distanceTotal
            } else {
                maxOf(0, timeActive - completed.sumOf { it.timeTotalS }) to
                    maxOf(0.0, distanceTotal - completed.sumOf { it.distanceTotalM })
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to compute active lap metrics for workout $workoutId", t)
            timeActive to distanceTotal
        }
    }

    @Suppress("LongParameterList")
    fun recordLiveSample(
        baseFileName: String,
        workoutId: Long,
        samplingValues: ContentValues,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrement: StreamIncrement?,
        name2Type: Map<String, SensorValueType>?,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Boolean {
        val callback = onSampleFailure?.let { cb ->
            SampleWriteFailureCallback { msg, ex -> cb.onFailure(msg, ex) }
        }
        val result = samplesDao.recordLiveSampleTransaction(
            summariesDao = summariesDao,
            summariesManager = summariesManager,
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = samplingValues,
            summaryValues = summaryValues,
            extremaUpdates = extremaUpdates,
            streamIncrement = streamIncrement,
            name2Type = name2Type,
            onFailure = callback
        )
        if (result.summariesCommitted) {
            LiveWorkoutCardStateStore.Default.onLiveSamplePersisted(
                workoutId,
                summaryValues,
                samplingValues,
                extremaUpdates
            )
        }
        return result.sampleInserted
    }

    fun handleMissingColumns(
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        insertException: SQLException?,
        baseFileName: String,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Boolean {
        val callback = onSampleFailure?.let { cb ->
            SampleWriteFailureCallback { msg, ex -> cb.onFailure(msg, ex) }
        }
        return samplesDao.handleMissingColumns(
            tableName = tableName,
            values = values,
            name2Type = name2Type,
            insertException = insertException,
            baseFileName = baseFileName,
            onFailure = callback
        )
    }

    fun getUploadToStravaStatus(workoutId: Long): Int = summariesDao.getUploadToStravaStatus(workoutId)

    fun streamSamples(fileBaseName: String, consumer: SampleConsumer) {
        samplesDao.streamSampleRows(fileBaseName) { row ->
            consumer.accept(row.toWorkoutSampleRecord())
        }
    }

    fun streamSamplesWhile(fileBaseName: String, consumer: AbortableSampleConsumer) {
        samplesDao.streamSampleRowsWhile(fileBaseName) { row ->
            consumer.accept(row.toWorkoutSampleRecord())
        }
    }

    fun streamRawSampleTable(fileBaseName: String, consumer: RawSampleTableConsumer) {
        samplesDao.streamRawSampleTable(fileBaseName, consumer)
    }

    fun getWorkoutExportHeader(fileBaseName: String): WorkoutExportHeader? {
        val row = summariesDao.queryExportHeaderRow(fileBaseName) ?: return null
        val eqName = row.equipmentId?.takeIf { it > 0L }?.let { eqId ->
            runCatching { EquipmentDbHelper.getInstance(application).getEquipmentNameFromId(eqId) }.getOrNull()
        }
        val power = resolveExportHeaderPowerMetrics(row.workoutId)
        return WorkoutExportHeader(
            workoutId = row.workoutId,
            fileBaseName = row.fileBaseName,
            startTime = row.startTime,
            totalTime = row.totalTime,
            data = row.data,
            goal = row.goal,
            method = row.method,
            totalDistance = row.totalDistance,
            description = row.description,
            workoutName = row.workoutName,
            sportTypeId = row.sportTypeId,
            indoorTrainerSession = row.indoorTrainerSession,
            calories = row.calories,
            totalAscent = row.totalAscent,
            totalDescent = row.totalDescent,
            avgSpeedMps = row.avgSpeedMps,
            rpe = row.rpe,
            feel = row.feel,
            commute = row.commute,
            race = row.race,
            epic = row.epic,
            equipmentId = row.equipmentId,
            equipmentName = eqName,
            normalizedPower = power.normalizedPower,
            intensityFactor = power.intensityFactor,
            tss = power.tss,
            workKj = power.workKj
        )
    }

    private data class ExportHeaderPowerMetrics(
        val normalizedPower: Double? = null,
        val intensityFactor: Double? = null,
        val tss: Double? = null,
        val workKj: Double? = null
    )

    private fun resolveExportHeaderPowerMetrics(wId: Long): ExportHeaderPowerMetrics {
        if (wId <= 0L) return ExportHeaderPowerMetrics()
        return ExportHeaderPowerMetrics(
            normalizedPower = firstExtrema(wId, SensorType.NORMALIZED_POWER, ExtremaType.END, ExtremaType.AVG),
            intensityFactor = firstExtrema(wId, SensorType.INTENSITY_FACTOR, ExtremaType.END, ExtremaType.AVG),
            tss = firstExtrema(wId, SensorType.TSS, ExtremaType.END, ExtremaType.AVG, ExtremaType.MAX),
            workKj = firstExtrema(wId, SensorType.WORK_KJ, ExtremaType.END, ExtremaType.AVG, ExtremaType.MAX)
        )
    }

    private fun firstExtrema(workoutId: Long, sensor: SensorType, vararg types: ExtremaType): Double? =
        types.firstNotNullOfOrNull { type -> summariesManager.getExtremaValue(workoutId, sensor, type) }

    @Suppress("TooGenericExceptionCaught")
    fun getWorkoutSummaryUpdateData(fileBaseName: String): WorkoutSummaryUpdateData? {
        val row = summariesDao.querySummaryUpdateRow(fileBaseName) ?: return null
        val bSportType = try {
            BSportType.valueOf(row.bSportString)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            SportTypesRepository.getInstance(application).getBSportType(row.sportId)
        }
        return WorkoutSummaryUpdateData(
            sportId = row.sportId,
            workoutName = row.workoutName,
            description = row.description,
            trainer = row.trainer,
            commute = row.commute,
            race = row.race,
            bSportString = row.bSportString,
            bSportType = bSportType,
            equipmentId = row.equipmentId
        )
    }

    @Suppress("TooGenericExceptionCaught")
    fun getWorkoutDuplicateCheckMetadata(fileBaseName: String): WorkoutDuplicateMetadata {
        val row = summariesDao.queryDuplicateCheckRow(fileBaseName)
            ?: return WorkoutDuplicateMetadata(null, null, null, null)
        val startEpochSeconds = row.timeStartStr?.let { raw ->
            try {
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                fmt.parse(raw)?.time?.div(MILLIS_PER_SECOND)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                null
            }
        }
        val bSportType = row.bSportStr?.let { runCatching { BSportType.valueOf(it) }.getOrNull() }
            ?: SportTypesRepository.getInstance(application).getBSportType(row.sportId)
        val duration = row.totalTimeS?.takeIf { it > 0L } ?: row.activeTimeS
        return WorkoutDuplicateMetadata(
            timeStartStr = row.timeStartStr,
            startEpochSeconds = startEpochSeconds,
            bSportType = bSportType,
            durationSeconds = duration
        )
    }

    fun isWorkoutExisting(fileBaseName: String, timeStart: String?, bSportType: BSportType?): Boolean =
        summariesDao.isWorkoutExisting(fileBaseName, timeStart, bSportType)

    fun getWorkoutIdByBaseFileName(fileBaseName: String): Long =
        summariesDao.getWorkoutIdByBaseFileName(fileBaseName)

    fun insertWorkoutSummary(values: ContentValues): Long {
        val rowId = summariesDao.insertWorkoutSummary(values)
        val rawSource = values.getAsString(WorkoutSummaries.SOURCE)
        val isNativeTrackedSource = rawSource.isNullOrBlank() || rawSource.trim() == WorkoutSource.TRACKED.name
        if (rowId > 0L && isNativeTrackedSource) {
            ProFeatureManager.notifyWorkoutPersisted(application)
        }
        return rowId
    }

    @Suppress("LongParameterList")
    fun insertImportedWorkout(
        fileBaseName: String,
        workoutName: String,
        timeStart: String,
        sportId: Long,
        bSportType: BSportType,
        equipmentId: Long,
        workoutNotes: String?,
        goal: String?,
        isCommute: Boolean,
        source: String,
        uploadToStrava: Boolean,
        rpe: Int?,
        feel: Int?,
        method: String?,
        isTrainer: Boolean,
        isRace: Boolean,
        isEpic: Boolean
    ): Long {
        val summaryValues = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
            put(WorkoutSummaries.WORKOUT_NAME, workoutName)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.SPORT_ID, sportId)
            put(WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummaries.EQUIPMENT_ID, if (equipmentId > 0L) equipmentId else -1L)
            if (!workoutNotes.isNullOrBlank()) put(WorkoutSummaries.DESCRIPTION, workoutNotes.trim())
            if (!goal.isNullOrBlank()) put(WorkoutSummaries.GOAL, goal.trim())
            if (!method.isNullOrBlank()) put(WorkoutSummaries.METHOD, method.trim())
            if (isCommute) put(WorkoutSummaries.COMMUTE, 1)
            if (isTrainer) put(WorkoutSummaries.TRAINER, 1)
            if (isRace) put(WorkoutSummaries.RACE, 1)
            if (isEpic) put(WorkoutSummaries.EPIC, 1)
            if (rpe != null) put(WorkoutSummaries.RPE, rpe)
            if (feel != null) put(WorkoutSummaries.FEEL, feel)
            put(WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummaries.SOURCE, source)
            put(WorkoutSummaries.UPLOAD_TO_STRAVA, if (uploadToStrava) 1 else 0)
        }
        return summariesDao.insertWorkoutSummary(summaryValues)
    }

    @Suppress("LongParameterList")
    fun updateImportedWorkoutStats(
        workoutId: Long,
        totalDistance: Double,
        activeTime: Int,
        totalTime: Int,
        avgSpeed: Double,
        calories: Int?,
        workoutNotes: String?,
        workoutName: String?,
        bSportType: BSportType,
        lapCount: Int,
        gcData: String,
        ascending: Int?,
        descending: Int?,
        polyline: String,
        altitudeStream: String?,
        distanceStream: String?,
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?
    ): Int {
        val values = ContentValues().apply {
            put(WorkoutSummaries.DISTANCE_TOTAL_m, totalDistance)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeTime)
            put(WorkoutSummaries.TIME_TOTAL_s, totalTime)
            put(WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummaries.LAPS, lapCount)
            put(WorkoutSummaries.GC_DATA, gcData)
            put(WorkoutSummaries.MAP_POLYLINE, polyline)
            put("extremumValuesCalculated", 1)
            if (activeTime > 0) put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeed)
            calories?.takeIf { it > 0 }?.let { put(WorkoutSummaries.CALORIES, it) }
            workoutNotes?.takeIf { it.isNotBlank() }?.let { put(WorkoutSummaries.DESCRIPTION, it.trim()) }
            workoutName?.takeIf { it.isNotBlank() }?.let { put(WorkoutSummaries.WORKOUT_NAME, it.trim()) }
            ascending?.let { put(WorkoutSummaries.ASCENDING, it) }
            descending?.let { put(WorkoutSummaries.DESCENDING, it) }
            altitudeStream?.takeIf { it.isNotBlank() }?.let { put(WorkoutSummaries.ALTITUDE_STREAM, it) }
            distanceStream?.takeIf { it.isNotBlank() }?.let { put(WorkoutSummaries.DISTANCE_STREAM, it) }
            putBoundingBoxIfPresent(minLat, minLng, maxLat, maxLng)
        }
        return updateWorkoutSummary(workoutId, values)
    }

    private fun ContentValues.putBoundingBoxIfPresent(
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?
    ) {
        val hasMin = minLat != null && minLng != null
        val hasMax = maxLat != null && maxLng != null
        if (hasMin && hasMax) {
            put(WorkoutSummaries.BOUND_MIN_LAT, minLat)
            put(WorkoutSummaries.BOUND_MIN_LNG, minLng)
            put(WorkoutSummaries.BOUND_MAX_LAT, maxLat)
            put(WorkoutSummaries.BOUND_MAX_LNG, maxLng)
        }
    }

    fun updateWorkoutSummary(workoutId: Long, values: ContentValues): Int =
        summariesDao.updateWorkoutSummaryById(workoutId, values)

    fun updateWorkoutSummary(fileBaseName: String, values: ContentValues): Int =
        summariesDao.updateWorkoutSummaryByFileBaseName(fileBaseName, values)

    fun enrichWorkoutFromStrava(
        fileBaseName: String,
        workoutName: String?,
        equipmentId: Long?,
        sportId: Long?
    ) {
        val values = ContentValues()
        if (workoutName != null) values.put(WorkoutSummaries.WORKOUT_NAME, workoutName)
        if (equipmentId != null && equipmentId > 0L) values.put(WorkoutSummaries.EQUIPMENT_ID, equipmentId)
        if (sportId != null && sportId > 0L) values.put(WorkoutSummaries.SPORT_ID, sportId)
        if (values.size() > 0) {
            updateWorkoutSummary(fileBaseName, values)
        }
    }

    fun insertWorkoutSamplesBatch(
        baseFileName: String,
        sensorTypes: List<SensorType>,
        bufferedSamples: List<ContentValues>
    ) = samplesDao.insertWorkoutSamplesBatch(baseFileName, sensorTypes, bufferedSamples)

    fun calculateAndSaveExtrema(
        workoutId: Long,
        baseFileName: String,
        minAltPos: LatLng?,
        maxAltPos: LatLng?
    ) {
        val sensorsToCalculate = mutableListOf(
            SensorType.HR,
            SensorType.CADENCE,
            SensorType.POWER,
            SensorType.SPEED_mps,
            SensorType.ALTITUDE,
            SensorType.TEMPERATURE,
            SensorType.VERTICAL_OSCILLATION,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.GROUND_CONTACT_BALANCE,
            SensorType.STEP_LENGTH,
            SensorType.VERTICAL_RATIO,
            SensorType.PEDAL_POWER_BALANCE
        )
        if (hasRadarDataProvider(workoutId, baseFileName)) {
            sensorsToCalculate.addAll(RADAR_EXTREMA_SENSORS)
        }
        val extremaTypes = listOf(ExtremaType.MIN, ExtremaType.MAX, ExtremaType.AVG)
        sensorsToCalculate.forEach { sensor ->
            extremaTypes.forEach { type ->
                val value = samplesManager.calcExtremaValue(summariesManager, baseFileName, type, sensor)
                if (value != null && !value.isNaN()) {
                    val pos = resolveAltitudeExtremaPos(sensor, type, minAltPos, maxAltPos)
                    summariesManager.updateExtremaValue(workoutId, sensor, type, value, pos)
                }
            }
        }
    }

    private fun resolveAltitudeExtremaPos(
        sensor: SensorType,
        type: ExtremaType,
        minAltPos: LatLng?,
        maxAltPos: LatLng?
    ): LatLng? = if (sensor == SensorType.ALTITUDE) {
        when (type) {
            ExtremaType.MIN -> minAltPos
            ExtremaType.MAX -> maxAltPos
            else -> null
        }
    } else {
        null
    }

    fun updateSpatialExtrema(
        workoutId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        maxDisp: Double
    ) {
        summariesManager.updateExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.START, start.latitude, start)
        summariesManager.updateExtremaValue(workoutId, SensorType.LONGITUDE, ExtremaType.START, start.longitude, start)
        summariesManager.updateExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.END, end.latitude, end)
        summariesManager.updateExtremaValue(workoutId, SensorType.LONGITUDE, ExtremaType.END, end.longitude, end)
        summariesManager.updateExtremaValue(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex)
    }

    fun getPowerSpeedHrSamples(baseFileName: String): PowerSpeedHrSamples {
        val rawRows = samplesDao.readPowerSpeedHrRows(baseFileName)
        if (rawRows.isEmpty()) {
            return PowerSpeedHrSamples(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }
        val powerSamples = ArrayList<Double?>(rawRows.size)
        val speedSamples = ArrayList<Double?>(rawRows.size)
        val hrSamples = ArrayList<Double?>(rawRows.size)
        val timestampsSec = ArrayList<Long?>(rawRows.size)
        val positions = ArrayList<LatLng?>(rawRows.size)
        var anchorEpochSec: Long? = null
        for (row in rawRows) {
            val (relSec, nextAnchor) = WorkoutRepository.parseTimestampOffset(row.timeStr, anchorEpochSec)
            anchorEpochSec = nextAnchor
            timestampsSec.add(relSec)
            powerSamples.add(row.power)
            speedSamples.add(row.speed)
            hrSamples.add(row.hr)
            positions.add(toValidLatLng(row.lat, row.lon))
        }
        return PowerSpeedHrSamples(powerSamples, speedSamples, hrSamples, timestampsSec, positions)
    }

    private fun toValidLatLng(lat: Double?, lon: Double?): LatLng? {
        val validLat = lat?.takeIf { it.isFinite() }
        val validLon = lon?.takeIf { it.isFinite() }
        if (validLat == null || validLon == null) return null
        val isZeroIsland = kotlin.math.abs(validLat) < NULL_ISLAND_EPSILON &&
            kotlin.math.abs(validLon) < NULL_ISLAND_EPSILON
        return if (isZeroIsland) null else LatLng(validLat, validLon)
    }

    @Suppress("TooGenericExceptionCaught")
    fun executeCompensatoryImportCleanup(baseFileName: String, workoutId: Long) {
        try {
            samplesManager.deleteWorkout(baseFileName)
        } catch (t: Throwable) {
            Log.e(TAG, "Compensatory cleanup failed to delete samples table for $baseFileName", t)
        }
        try {
            if (workoutId > 0L) {
                summariesManager.deleteWorkout(workoutId)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Compensatory cleanup failed to delete summary row for $workoutId", t)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun recalculateSwimWorkout(
        workoutId: Long,
        poolLengthMeters: Double,
        lengthCount: Int
    ): Boolean = withContext(ioDispatcher) {
        val baseFileName = summariesManager.getString(workoutId, WorkoutSummaries.FILE_BASE_NAME)
            ?: return@withContext false
        val activeTimeSec = summariesManager.getLong(workoutId, WorkoutSummaries.TIME_ACTIVE_s) ?: 0L
        val startTimeStr = summariesManager.getString(workoutId, WorkoutSummaries.TIME_START)
        val sportId = summariesManager.getLong(workoutId, WorkoutSummaries.SPORT_ID) ?: 0L
        val bSportName = summariesManager.getString(workoutId, WorkoutSummaries.B_SPORT) ?: BSportType.UNKNOWN.name

        val startTimeMs = resolveSwimStartTimeMs(startTimeStr, activeTimeSec)
        val totalDurationMs = maxOf(MILLIS_PER_SECOND, activeTimeSec * MILLIS_PER_SECOND)
        val safeLengthCount = maxOf(1, lengthCount)
        val totalDistanceM = safeLengthCount * poolLengthMeters
        val avgSpeedMps = totalDistanceM / (totalDurationMs / MILLIS_PER_SECOND.toDouble())

        samplesManager.patchSwimKinematicsUniform(
            baseFileName,
            startTimeMs,
            totalDurationMs,
            safeLengthCount,
            poolLengthMeters
        )
        rebuildSwimLaps(workoutId, startTimeMs, totalDurationMs, safeLengthCount, poolLengthMeters)
        summariesManager.updateSwimMetrics(
            workoutId,
            sportId,
            bSportName,
            totalDistanceM,
            safeLengthCount,
            avgSpeedMps
        )
        try {
            exportManager.invalidateWorkoutExport(baseFileName)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Non-fatal export cache invalidation exception after swim recalculate: ${e.message}")
        }
        reloadWorkoutProvider(workoutId)
        true
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveSwimStartTimeMs(startTimeStr: String?, activeTimeSec: Long): Long {
        if (startTimeStr.isNullOrEmpty()) {
            return System.currentTimeMillis() - (activeTimeSec * MILLIS_PER_SECOND)
        }
        return try {
            LocalDateTime.parse(startTimeStr.replace(" ", "T"))
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            System.currentTimeMillis() - (activeTimeSec * MILLIS_PER_SECOND)
        }
    }

    private fun rebuildSwimLaps(
        workoutId: Long,
        startTimeMs: Long,
        totalDurationMs: Long,
        safeLengthCount: Int,
        poolLengthMeters: Double
    ) {
        lapsDatabaseManager.deleteWorkout(workoutId)
        val intervalDurMs = maxOf(MIN_SWIM_LAP_MS, totalDurationMs / safeLengthCount)
        var prevLapMs = startTimeMs
        for (i in 0 until safeLengthCount) {
            val lapNr = (i + 1).toLong()
            val lapEndMs = if (i == safeLengthCount - 1) {
                startTimeMs + totalDurationMs
            } else {
                startTimeMs + (i + 1) * intervalDurMs
            }
            val lapDurSec = maxOf(1, ((lapEndMs - prevLapMs) / MILLIS_PER_SECOND).toInt())
            val lapSpeedMps = poolLengthMeters / lapDurSec
            lapsDatabaseManager.saveLap(workoutId, lapNr, lapDurSec, poolLengthMeters, lapSpeedMps)
            prevLapMs = lapEndMs
        }
    }

    suspend fun loadFreshWorkoutForExport(workoutId: Long): WorkoutData? = withContext(ioDispatcher) {
        queryWorkoutByIdProvider(workoutId)
    }

    companion object {
        private const val TAG = "WorkoutLiveIngestionSvc"
        private const val MILLIS_PER_SECOND = 1000L
        private const val MIN_SWIM_LAP_MS = 500L
        private const val NULL_ISLAND_EPSILON = 1e-5

        private val RADAR_EXTREMA_SENSORS = listOf(
            SensorType.RADAR_THREAT_COUNT,
            SensorType.RADAR_VEHICLE_COUNT,
            SensorType.RADAR_APPROACH_SPEED_mps,
            SensorType.RADAR_PASSING_DISTANCE_m,
            SensorType.RADAR_LARGE_VEHICLE_COUNT
        )
    }
}

private fun WorkoutSampleRawRow.toWorkoutSampleRecord(): WorkoutSampleRecord = WorkoutSampleRecord(
    time = time,
    lapNr = lapNr,
    latitude = latitude,
    longitude = longitude,
    altitude = altitude,
    distanceM = distanceM,
    speedMps = speedMps,
    hr = hr,
    cadence = cadence,
    power = power,
    temperature = temperature,
    radarThreatCount = radarThreatCount,
    radarClosestDistanceM = radarClosestDistanceM,
    radarApproachSpeedMps = radarApproachSpeedMps,
    radarVehicleCount = radarVehicleCount,
    radarPassingDistanceM = radarPassingDistanceM,
    radarLargeVehicleCount = radarLargeVehicleCount,
    pedalPowerBalance = pedalPowerBalance,
    torqueEffectivenessL = torqueEffectivenessL,
    torqueEffectivenessR = torqueEffectivenessR,
    pedalSmoothnessL = pedalSmoothnessL,
    pedalSmoothnessR = pedalSmoothnessR,
    pedalSmoothnessCombined = pedalSmoothnessCombined,
    verticalOscillationCm = verticalOscillationCm,
    groundContactTimeMs = groundContactTimeMs,
    groundContactBalancePct = groundContactBalancePct,
    stepLengthM = stepLengthM,
    verticalRatioPct = verticalRatioPct,
    timeTotalS = timeTotalS,
    torque = torque
)
