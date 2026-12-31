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

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.collection.LruCache
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.WorkoutPathTelemetryRowDto
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimelineCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarPassMarkerExtractor
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummaryCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.SampleConsumer
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutExportHeader
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvProtocolType
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvScatterIntensityMode
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvThresholdEstimator
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.ThresholdConfidence
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneSample
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourceSeries
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Cohesive domain collaborator for workout telemetry streams, zone histograms, map markers,
 * radar traffic summaries, cardio-power dynamics backfill, HRV consensus/smoothing, photos,
 * route export, and aggregate stats (`REQ-DAT-057.2`, `.3`, `.5`).
 *
 * Unifies all 6 timestamp-offset sample-scanning loops behind [resolveSampleElapsedSeconds]
 * (fixing the `cursor.position` timestamp drift defect in [getOrComputeCardioPowerDynamics]).
 */
@Suppress("TooManyFunctions")
internal class WorkoutTelemetryStreamService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val samplesDao: WorkoutSamplesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val allWorkoutsFlow: StateFlow<List<WorkoutData>>,
    private val ineligibleCardioPowerWorkoutIds: MutableSet<Long>,
    private val recentHrvThresholdsCache: LruCache<Long, HrvSessionThreshold>,
    private val callbacks: TelemetryStreamCallbacks
) {

    private val summariesManager: WorkoutSummariesDatabaseManager get() = managers.summariesManager()
    private val samplesManager: WorkoutSamplesDatabaseManager get() = managers.samplesManager()
    private val streamSamplesProvider get() = callbacks.streamSamples
    private val getExportHeaderProvider get() = callbacks.getExportHeader
    private val updateWorkoutInMemory get() = callbacks.updateWorkoutInMemory
    private val telemetryPointsProvider get() = callbacks.telemetryPoints

    @Suppress("TooGenericExceptionCaught")
    fun computeRadarTrafficSummaryFromSamples(
        fileBaseName: String,
        totalDistanceM: Double,
        activeTimeSec: Long,
        closePassThresholdM: Float = DEFAULT_CLOSE_PASS_THRESHOLD_M
    ): RadarTrafficSummary? {
        val calculator = RadarTrafficSummaryCalculator(closePassThresholdM)
        try {
            streamSamplesProvider(fileBaseName) { sample -> calculator.accept(sample) }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "computeRadarTrafficSummaryFromSamples failed for $fileBaseName", e)
            return null
        }
        return calculator.finish(totalDistanceM, activeTimeSec)
    }

    @Suppress("TooGenericExceptionCaught")
    fun hasRadarData(workoutId: Long, fileBaseName: String): Boolean {
        if (hasRadarExtrema(workoutId)) return true
        return try {
            samplesDao.hasNonNullRadarSample(fileBaseName, RadarTrafficSummaryCalculator.RADAR_PRESENCE_COLUMNS)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            false
        }
    }

    private fun hasRadarExtrema(workoutId: Long): Boolean {
        if (workoutId <= 0L) return false
        val vehicleCount = summariesManager.getExtremaValue(
            workoutId,
            SensorType.RADAR_VEHICLE_COUNT,
            ExtremaType.MAX
        ) ?: summariesManager.getExtremaValue(
            workoutId,
            SensorType.RADAR_VEHICLE_COUNT,
            ExtremaType.END
        )
        val approachMax = summariesManager.getExtremaValue(
            workoutId,
            SensorType.RADAR_APPROACH_SPEED_mps,
            ExtremaType.MAX
        )
        return RadarTrafficSummaryCalculator.isFiniteNonNegative(vehicleCount) ||
            RadarTrafficSummaryCalculator.isFiniteNonNegative(approachMax)
    }

    fun getRadarTrafficSummary(fileBaseName: String): RadarTrafficSummary? {
        val exportHeader = getExportHeaderProvider(fileBaseName)
        val totalDistanceM = exportHeader?.totalDistance?.toDoubleOrNull() ?: 0.0
        val activeTimeSec = exportHeader?.totalTime?.toLongOrNull() ?: 0L
        val closePassThresholdM = runCatching {
            TuningPreferencesDataStore.getInstance(application).getTuningConfig().radarClosePassThresholdM
        }.getOrDefault(DEFAULT_CLOSE_PASS_THRESHOLD_M)
        return computeRadarTrafficSummaryFromSamples(fileBaseName, totalDistanceM, activeTimeSec, closePassThresholdM)
    }

    suspend fun getWorkoutTrackPoints(
        workoutId: Long,
        trackType: TrackType
    ): List<PathPoint> = withContext(ioDispatcher) {
        val baseFileName = resolveExistingSampleTableBaseName(workoutId) ?: return@withContext emptyList()
        val existingColumns = samplesDao.getTableColumnNames(baseFileName)
        val (latName, lonName) = WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(existingColumns, trackType)
            ?: return@withContext emptyList()

        val points = mutableListOf<PathPoint>()
        var initialEpochSec: Long? = null
        var sampleIndex = 0L
        samplesDao.readTrackTelemetryRows(baseFileName, latName, lonName, existingColumns) {
                timeActiveS, timeTotalS, timeStr, lat, lon, row ->
            val (timeSec, nextAnchor) = resolveSampleElapsedSeconds(
                timeActiveS,
                timeTotalS,
                timeStr,
                sampleIndex,
                initialEpochSec
            )
            initialEpochSec = nextAnchor
            if (lat != null && lon != null) {
                points.add(row.toPathPoint(LatLng(lat, lon), timeSec))
            }
            sampleIndex++
        }
        enrichPointsWithWPrimeBal(points)
    }

    suspend fun getWorkoutTelemetryPoints(workoutId: Long): List<PathPoint> =
        loadTracklessWorkoutTelemetry(workoutId).first

    suspend fun loadTracklessWorkoutTelemetry(
        workoutId: Long
    ): Pair<List<PathPoint>, Map<TelemetryMetricType, List<TelemetrySourceSeries>>> = withContext(ioDispatcher) {
        val baseFileName = resolveExistingSampleTableBaseName(workoutId)
            ?: return@withContext emptyList<PathPoint>() to emptyMap()

        val points = mutableListOf<PathPoint>()
        var overlayAccumulators: List<WorkoutMultiSourceSampleDiscovery.OverlaySeriesAccumulator> = emptyList()
        var initialEpochSec: Long? = null
        var sampleIndex = 0L

        samplesDao.readTracklessTelemetryRows(
            baseFileName = baseFileName,
            resolveOverlayColumns = { availableCols ->
                val overlayColumnsByMetric = WorkoutMultiSourceSampleDiscovery
                    .discoverMultiSourceOverlayColumns(availableCols)
                overlayAccumulators = WorkoutMultiSourceSampleDiscovery
                    .createOverlayAccumulators(overlayColumnsByMetric)
                overlayAccumulators.map { it.columnName }
            },
            onRow = { timeActiveS, timeTotalS, timeStr, row, overlayValues ->
                val (timeSec, nextAnchor) = resolveSampleElapsedSeconds(
                    timeActiveS,
                    timeTotalS,
                    timeStr,
                    sampleIndex,
                    initialEpochSec
                )
                initialEpochSec = nextAnchor
                overlayAccumulators.forEachIndexed { idx, acc ->
                    acc.record(overlayValues.getOrNull(idx), row.distance, timeSec)
                }
                if (row.hasAnyTelemetrySample()) {
                    points.add(row.toPathPoint(LatLng(0.0, 0.0), timeSec))
                }
                sampleIndex++
            }
        )

        val enrichedPoints = enrichPointsWithWPrimeBal(points)
        val finalPoints = decimatePathPoints(enrichedPoints, MAX_TRACKLESS_POINTS)
        finalPoints to WorkoutMultiSourceSampleDiscovery.finalizeOverlaySeries(overlayAccumulators)
    }

    @Suppress("TooGenericExceptionCaught")
    internal fun getWorkoutStartTimeMs(workoutId: Long): Long {
        val dateStr = summariesManager.getString(workoutId, WorkoutSummaries.TIME_START)
        if (dateStr.isNullOrBlank()) return 0L
        return try {
            val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            format.parse(dateStr)?.time ?: 0L
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            0L
        }
    }

    suspend fun getHeartRateZoneDistribution(
        workoutId: Long,
        bSportType: BSportType?
    ): ZoneDistributionData? = withContext(ioDispatcher) {
        val baseFileName = resolveExistingSampleTableBaseName(workoutId) ?: return@withContext null
        val existingColumns = samplesDao.getTableColumnNames(baseFileName)
        if (SensorType.HR.name !in existingColumns) return@withContext null

        val thresholds = resolveHeartRateThresholds(bSportType, getWorkoutStartTimeMs(workoutId))
        val samples = mutableListOf<ZoneSample>()
        var initialEpochSec: Long? = null
        var sampleIndex = 0L
        val hasColumn = samplesDao.readSingleIntMetricRows(baseFileName, SensorType.HR.name, existingColumns) {
                timeActiveS, timeTotalS, timeStr, hr ->
            val (timeSec, nextAnchor) = resolveSampleElapsedSeconds(
                timeActiveS,
                timeTotalS,
                timeStr,
                sampleIndex,
                initialEpochSec
            )
            initialEpochSec = nextAnchor
            if (hr != null && hr > 0) {
                samples.add(ZoneSample(timeActiveSec = timeSec, value = hr))
            }
            sampleIndex++
        }
        if (!hasColumn) null else ZoneDistributionCalculator.calculateHeartRateDistribution(samples, thresholds)
    }

    suspend fun getPowerZoneDistribution(workoutId: Long): ZoneDistributionData? = withContext(ioDispatcher) {
        val baseFileName = resolveExistingSampleTableBaseName(workoutId) ?: return@withContext null
        val existingColumns = samplesDao.getTableColumnNames(baseFileName)
        if (SensorType.POWER.name !in existingColumns) return@withContext null

        val thresholds = resolvePowerThresholds(getWorkoutStartTimeMs(workoutId))
        val samples = mutableListOf<ZoneSample>()
        var initialEpochSec: Long? = null
        var sampleIndex = 0L
        val hasColumn = samplesDao.readSingleIntMetricRows(baseFileName, SensorType.POWER.name, existingColumns) {
                timeActiveS, timeTotalS, timeStr, pwr ->
            val (timeSec, nextAnchor) = resolveSampleElapsedSeconds(
                timeActiveS,
                timeTotalS,
                timeStr,
                sampleIndex,
                initialEpochSec
            )
            initialEpochSec = nextAnchor
            if (pwr != null && pwr >= 0) {
                samples.add(ZoneSample(timeActiveSec = timeSec, value = pwr))
            }
            sampleIndex++
        }
        if (!hasColumn) null else ZoneDistributionCalculator.calculatePowerDistribution(samples, thresholds)
    }

    suspend fun getGradeZoneDistribution(workoutId: Long): ZoneDistributionData? = withContext(ioDispatcher) {
        ZoneDistributionCalculator.calculateGradeDistribution(getWorkoutTrackPoints(workoutId, TrackType.BEST))
    }

    suspend fun loadWorkoutDetailTelemetry(
        workoutId: Long,
        bSportType: BSportType?
    ): WorkoutRepository.WorkoutDetailTelemetry = withContext(ioDispatcher) {
        val baseFileName = resolveExistingSampleTableBaseName(workoutId)
            ?: return@withContext WorkoutRepository.WorkoutDetailTelemetry(emptyMap(), null, null)
        val existingColumns = samplesDao.getTableColumnNames(baseFileName)
        val plan = buildDetailScanPlan(existingColumns)
        if (plan.isEmpty) {
            return@withContext WorkoutRepository.WorkoutDetailTelemetry(emptyMap(), null, null)
        }
        executeDetailScan(workoutId, baseFileName, bSportType, existingColumns, plan)
    }

    private fun buildDetailScanPlan(existingColumns: Set<String>): DetailScanPlan {
        val resolvedTrackColumns = TrackType.entries.mapNotNull { type ->
            WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(existingColumns, type)?.let { type to it }
        }.toMap()
        val hasHr = SensorType.HR.name in existingColumns
        val hasPower = SensorType.POWER.name in existingColumns
        val hasHrv = SensorType.HRV_DFA_A1.name in existingColumns || SensorType.HRV_RMSSD.name in existingColumns
        val hasScalarSensor = hasHr || hasPower || hasHrv ||
            SCALAR_TELEMETRY_COLUMN_NAMES.any { it in existingColumns }
        val hasCarriageMode = SensorType.ACTIVITY_AND_CARRIAGE_MODE.name in existingColumns
        val overlayColumnsByMetric =
            WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(existingColumns)
        return DetailScanPlan(
            resolvedTrackColumns = resolvedTrackColumns,
            hasHr = hasHr,
            hasPower = hasPower,
            hasHrv = hasHrv,
            hasScalarSensor = hasScalarSensor,
            hasCarriageMode = hasCarriageMode,
            overlayColumnsByMetric = overlayColumnsByMetric
        )
    }

    private class DetailScanAccumulators(plan: DetailScanPlan) {
        val availableTrackTypes = plan.resolvedTrackColumns.keys.toList()
        val trackColPairs = availableTrackTypes.map { plan.resolvedTrackColumns.getValue(it) }
        val overlayAccumulators =
            WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(plan.overlayColumnsByMetric)
        val trackPointsMap = availableTrackTypes.associateWith { ArrayList<PathPoint>() }
        val hrSamples = if (plan.hasHr) mutableListOf<ZoneSample>() else null
        val powerSamples = if (plan.hasPower) mutableListOf<ZoneSample>() else null
        val hrvFullSamples = if (plan.hasHrv) ArrayList<PathPoint>() else null
        val carriageAccumulator =
            if (plan.hasCarriageMode) ActivityCarriageTimelineCalculator.Accumulator() else null

        fun recordRow(
            timeSec: Long,
            row: WorkoutPathTelemetryRowDto,
            trackCoords: List<Pair<Double, Double>?>,
            overlayValues: List<Double?>,
            carriageMode: Int?
        ) {
            overlayAccumulators.forEachIndexed { idx, acc ->
                acc.record(overlayValues.getOrNull(idx), row.distance, timeSec)
            }
            carriageAccumulator?.record(timeSec, row.distance, carriageMode)
            if (hrvFullSamples != null && row.hasAnyTelemetrySample()) {
                hrvFullSamples.add(row.toPathPoint(LatLng(0.0, 0.0), timeSec))
            }
            availableTrackTypes.forEachIndexed { idx, type ->
                trackCoords.getOrNull(idx)?.let { (lat, lon) ->
                    trackPointsMap[type]?.add(row.toPathPoint(LatLng(lat, lon), timeSec))
                }
            }
            row.hr?.takeIf { it > 0 }?.let { hrSamples?.add(ZoneSample(timeActiveSec = timeSec, value = it)) }
            row.power?.takeIf { it >= 0 }?.let { powerSamples?.add(ZoneSample(timeActiveSec = timeSec, value = it)) }
        }
    }

    private fun executeDetailScan(
        workoutId: Long,
        baseFileName: String,
        bSportType: BSportType?,
        existingColumns: Set<String>,
        plan: DetailScanPlan
    ): WorkoutRepository.WorkoutDetailTelemetry {
        val workoutStartTimeMs = getWorkoutStartTimeMs(workoutId)
        val hrThresholds = if (plan.hasHr) resolveHeartRateThresholds(bSportType, workoutStartTimeMs) else null
        val powerThresholds = if (plan.hasPower) resolvePowerThresholds(workoutStartTimeMs) else null
        val accumulators = DetailScanAccumulators(plan)
        val projectionSet = buildDetailProjectionSet(existingColumns, plan)

        var initialEpochSec: Long? = null
        var sampleIndex = 0L
        samplesDao.readDetailTelemetryRows(
            baseFileName = baseFileName,
            projectionCols = projectionSet,
            trackColPairs = accumulators.trackColPairs,
            overlayColNames = accumulators.overlayAccumulators.map { it.columnName },
            includeCarriageMode = plan.hasCarriageMode
        ) { timeActiveS, timeTotalS, timeStr, row, trackCoords, overlayValues, carriageMode ->
            val (timeSec, nextAnchor) = resolveSampleElapsedSeconds(
                timeActiveS,
                timeTotalS,
                timeStr,
                sampleIndex,
                initialEpochSec
            )
            initialEpochSec = nextAnchor
            accumulators.recordRow(timeSec, row, trackCoords, overlayValues, carriageMode)
            sampleIndex++
        }
        return assembleDetailTelemetry(existingColumns, accumulators, hrThresholds, powerThresholds)
    }

    private fun assembleDetailTelemetry(
        existingColumns: Set<String>,
        accumulators: DetailScanAccumulators,
        hrThresholds: HeartRateZoneThresholds?,
        powerThresholds: PowerZoneThresholds?
    ): WorkoutRepository.WorkoutDetailTelemetry {
        val enrichedTracks = accumulators.availableTrackTypes.associateWith { type ->
            enrichPointsWithWPrimeBal(accumulators.trackPointsMap[type].orEmpty())
        }
        val elevationPoints = enrichedTracks[TrackType.BEST] ?: enrichedTracks.values.firstOrNull().orEmpty()
        val groupedOverlays =
            WorkoutMultiSourceSampleDiscovery.buildOverlaySeriesByMetric(accumulators.overlayAccumulators)
        val hrvSamples = accumulators.hrvFullSamples
        return WorkoutRepository.WorkoutDetailTelemetry(
            tracks = enrichedTracks,
            hrZoneDistribution = accumulators.hrSamples?.let { s ->
                hrThresholds?.let { t -> ZoneDistributionCalculator.calculateHeartRateDistribution(s, t) }
            },
            powerZoneDistribution = accumulators.powerSamples?.let { s ->
                powerThresholds?.let { t -> ZoneDistributionCalculator.calculatePowerDistribution(s, t) }
            },
            hrThresholds = hrThresholds,
            powerThresholds = powerThresholds,
            gradeZoneDistribution = ZoneDistributionCalculator.calculateGradeDistribution(elevationPoints),
            multiSensorOverlays = WorkoutMultiSourceSampleDiscovery.selectMultiSourceOverlays(groupedOverlays),
            activityCarriageTimeline = accumulators.carriageAccumulator?.build(),
            hrvTelemetryPath = hrvSamples?.let { HrvDurabilityCalculator.sampleUniformHrvTelemetry(it) }.orEmpty(),
            hrvDurabilityResult = hrvSamples?.takeIf { it.isNotEmpty() }
                ?.let { HrvDurabilityCalculator.calculateDurability(it) },
            singleSourceNames = WorkoutMultiSourceSampleDiscovery.resolveSingleSourceNames(
                existingColumns,
                groupedOverlays
            )
        )
    }

    private fun buildDetailProjectionSet(existingColumns: Set<String>, plan: DetailScanPlan): Set<String> {
        val projectionSet = LinkedHashSet<String>()
        for ((latCol, lonCol) in plan.resolvedTrackColumns.values) {
            projectionSet.add(latCol)
            projectionSet.add(lonCol)
        }
        val commonCols = WorkoutSamplesRepositoryDao.commonTelemetryColumns() +
            SensorType.ACTIVITY_AND_CARRIAGE_MODE.name
        for (col in commonCols) {
            if (col in existingColumns) projectionSet.add(col)
        }
        for (sources in plan.overlayColumnsByMetric.values) {
            for ((_, colName) in sources) {
                projectionSet.add(colName)
            }
        }
        return projectionSet
    }

    suspend fun getWorkoutMarkers(workoutData: WorkoutData): List<LocationMarker> = withContext(ioDispatcher) {
        val workoutId = workoutData.id
        val markerList = mutableListOf<LocationMarker>()
        appendPrimarySpatialMarkers(workoutData, markerList)
        for (sensor in EXTREMA_SENSOR_TYPES) {
            if (sensor != SensorType.LINE_DISTANCE_m) {
                addExtremaMarkerIfPresent(workoutId, sensor, ExtremaType.MAX, markerList)
                if (sensor == SensorType.ALTITUDE || sensor == SensorType.TEMPERATURE) {
                    addExtremaMarkerIfPresent(workoutId, sensor, ExtremaType.MIN, markerList)
                }
            }
        }
        appendPhotoMarkers(workoutId, markerList)
        val radarSummary = workoutData.radarTrafficSummary
        val fileBaseName = workoutData.fileBaseName
        if (radarSummary != null && radarSummary.totalVehicles > 0 && !fileBaseName.isNullOrBlank()) {
            RadarPassMarkerExtractor.extract(
                application = application,
                context = application,
                fileBaseName = fileBaseName,
                streamSamples = { baseName, onRecord ->
                    streamSamplesProvider(baseName) { sample -> onRecord(sample) }
                },
                destination = markerList
            )
        }
        markerList
    }

    private fun appendPrimarySpatialMarkers(workoutData: WorkoutData, markerList: MutableList<LocationMarker>) {
        workoutData.startLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val title = if (!workoutData.startLocationName.isNullOrBlank()) {
                "${application.getString(R.string.Start)}: ${workoutData.startLocationName}"
            } else {
                application.getString(R.string.Start)
            }
            markerList.add(LocationMarker(it, R.drawable.control_start, title))
        }
        workoutData.endLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val title = if (!workoutData.endLocationName.isNullOrBlank()) {
                "${application.getString(R.string.Stop)}: ${workoutData.endLocationName}"
            } else {
                application.getString(R.string.Stop)
            }
            markerList.add(LocationMarker(it, R.drawable.control_stop, title))
        }
        workoutData.maxDisplacementLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val title = application.getString(
                if (workoutData.isPointToPoint) R.string.route_apex else R.string.max_line_distance
            )
            markerList.add(LocationMarker(it, R.drawable.ic_distance, title))
        }
    }

    private fun appendPhotoMarkers(workoutId: Long, markerList: MutableList<LocationMarker>) {
        for (photo in getWorkoutPhotos(workoutId)) {
            if (GeoUtils.isValidGpsCoordinate(photo.latitude, photo.longitude)) {
                val title = photo.caption ?: application.getString(R.string.workout_photos_marker_title)
                markerList.add(
                    LocationMarker(
                        position = LatLng(photo.latitude!!, photo.longitude!!),
                        iconResId = R.drawable.ic_place,
                        title = title,
                        isPhotoPin = true
                    )
                )
            }
        }
    }

    private fun addExtremaMarkerIfPresent(
        workoutId: Long,
        sensor: SensorType,
        extremaType: ExtremaType,
        markerList: MutableList<LocationMarker>
    ) {
        var value: Double? = summariesManager.getExtremaValue(workoutId, sensor, extremaType)
        var pos: LatLng? = summariesManager.getExtremaPosition(workoutId, sensor, extremaType)
        if (pos == null) {
            val legacyExtrema = samplesManager.getExtremaPosition(summariesManager, workoutId, sensor, extremaType)
            if (legacyExtrema != null) {
                pos = legacyExtrema.latLng
                value = legacyExtrema.value
            }
        }
        if (value != null && pos != null) {
            val title = application.getString(
                R.string.location_extrema_format,
                extremaType.getDisplayName(application),
                sensor.getFullName(application),
                sensor.myFormatter.format(value),
                application.getString(MyHelper.getShortUnitsId(sensor))
            )
            markerList.add(LocationMarker(pos, getExtremaIcon(sensor, extremaType), title))
        }
    }

    private fun getExtremaIcon(sensor: SensorType, type: ExtremaType): Int = when (sensor) {
        SensorType.ALTITUDE -> if (type == ExtremaType.MAX) R.drawable.ic_altitude_max else R.drawable.ic_altitude_min
        SensorType.TEMPERATURE -> if (type == ExtremaType.MAX) R.drawable.ic_temp_max else R.drawable.ic_temp_min
        SensorType.HR -> R.drawable.ic_heart_rate
        SensorType.POWER -> R.drawable.ic_power
        SensorType.LINE_DISTANCE_m -> R.drawable.ic_distance
        SensorType.SPEED_mps -> R.drawable.ic_speed
        else -> -1
    }

    fun getWorkoutPhotos(workoutId: Long): List<WorkoutPhotoEntry> =
        WorkoutPhotoManager.selfHealPhotos(application, workoutId, summariesManager.getPhotosForWorkout(workoutId))

    fun getWorkoutPhotosForWorkouts(
        workoutIds: Collection<Long>,
        maxPerWorkout: Int
    ): Map<Long, List<WorkoutPhotoEntry>> =
        WorkoutPhotoManager.getPhotosForWorkouts(application, workoutIds, maxPerWorkout)

    suspend fun addWorkoutPhoto(workoutId: Long, sourceUri: Uri, caption: String?): WorkoutPhotoEntry? =
        WorkoutPhotoManager.addPhoto(application, workoutId, sourceUri, caption)

    fun deleteWorkoutPhoto(photoId: Long): Boolean =
        WorkoutPhotoManager.deletePhoto(application, photoId)

    fun saveCardioPowerDynamics(workoutId: Long, record: CardioPowerDynamicsRecord) =
        summariesManager.saveCardioPowerDynamics(workoutId, record)

    fun getCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? =
        summariesManager.getCardioPowerDynamics(workoutId)

    /**
     * Lazily computes and persists 1st-order dynamical Power-HR parameters using unified
     * [resolveSampleElapsedSeconds] so non-1-Hz ISO timestamps parse accurately (`REQ-DAT-057.5`).
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun getOrComputeCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? =
        withContext(ioDispatcher) {
            if (workoutId in ineligibleCardioPowerWorkoutIds) return@withContext null
            summariesManager.getCardioPowerDynamics(workoutId)?.let { return@withContext it }

            val baseFileName = resolveExistingSampleTableBaseName(workoutId)
            if (baseFileName == null) {
                ineligibleCardioPowerWorkoutIds.add(workoutId)
                return@withContext null
            }

            val rows = try {
                val existingColumns = samplesDao.getTableColumnNames(baseFileName)
                if (SensorType.POWER.name !in existingColumns || SensorType.HR.name !in existingColumns) {
                    null
                } else {
                    samplesDao.readCardioPowerSampleRows(baseFileName, existingColumns)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Could not query samples for cardio-power lazy backfill: ${e.message}")
                null
            }
            if (rows == null) {
                ineligibleCardioPowerWorkoutIds.add(workoutId)
                return@withContext null
            }

            val powerSamples = ArrayList<Double?>(rows.size)
            val hrSamples = ArrayList<Double?>(rows.size)
            val timestampsSec = ArrayList<Long>(rows.size)
            var initialEpochSec: Long? = null
            rows.forEachIndexed { idx, row ->
                val (tSec, nextAnchor) = resolveSampleElapsedSeconds(
                    row.timeActiveS,
                    row.timeTotalS,
                    row.timeStr,
                    idx.toLong(),
                    initialEpochSec
                )
                initialEpochSec = nextAnchor
                powerSamples.add(row.power)
                hrSamples.add(row.hr)
                timestampsSec.add(tSec)
            }

            val calculated = PowerHrDynamicsCalculator.calculate(
                powerSamples,
                hrSamples,
                workoutId = workoutId,
                dt = 1.0,
                timestampsSec = timestampsSec
            )
            if (calculated != null) {
                summariesManager.saveCardioPowerDynamics(workoutId, calculated)
                updateWorkoutInMemory(workoutId) { it.copy(cardioPowerDynamics = calculated) }
            } else {
                ineligibleCardioPowerWorkoutIds.add(workoutId)
            }
            calculated
        }

    suspend fun backfillHistoricalCardioPowerDynamics(limit: Int): Int = withContext(ioDispatcher) {
        val candidates = allWorkoutsFlow.value.filter { workout ->
            workout.cardioPowerDynamics == null &&
                workout.id !in ineligibleCardioPowerWorkoutIds &&
                workout.activeTimeSec >= PowerHrDynamicsCalculator.MIN_QUALIFYING_DURATION_SEC
        }
        var processed = 0
        for (workout in candidates) {
            if (processed >= limit) break
            if (getOrComputeCardioPowerDynamics(workout.id) != null) {
                processed++
            }
        }
        processed
    }

    fun getEquipmentStats(equipmentId: Long): WorkoutStatsSummary =
        summariesManager.getEquipmentStats(equipmentId).toWorkoutStatsSummary()

    fun getEquipmentStatsForPeriod(equipmentId: Long, startS: Long, endS: Long): WorkoutStatsSummary =
        summariesManager.getEquipmentStatsForPeriod(equipmentId, startS, endS).toWorkoutStatsSummary()

    fun getSportTypeStats(sportTypeId: Long): WorkoutStatsSummary =
        summariesManager.getSportTypeStats(sportTypeId).toWorkoutStatsSummary()

    fun getSportTypeStatsForPeriod(sportTypeId: Long, startS: Long, endS: Long): WorkoutStatsSummary =
        summariesManager.getSportTypeStatsForPeriod(sportTypeId, startS, endS).toWorkoutStatsSummary()

    suspend fun saveAsRoute(workout: WorkoutData): Long? = withContext(ioDispatcher) {
        val points = getWorkoutTrackPoints(workout.id, TrackType.BEST)
        if (points.isEmpty()) return@withContext null
        val routeSummary = RouteSummary(
            id = 0,
            externalId = workout.fileBaseName ?: "",
            name = workout.workoutName,
            description = workout.description ?: "",
            isSelected = false,
            distance = workout.totalDistance,
            elevationGain = workout.ascentMeters.toDouble(),
            bSportType = workout.bSportType,
            source = RouteSource.WORKOUT
        )
        RoutesRepository.getInstance(application).insertRoute(routeSummary, points)
    }

    suspend fun getRecentHrvSessionThresholds(
        currentWorkoutId: Long,
        referenceTimestampMs: Long,
        windowDays: Int
    ): List<HrvSessionThreshold> = withContext(ioDispatcher) {
        val cutoffS = (referenceTimestampMs - windowDays * MILLIS_PER_DAY) / MILLIS_PER_SECOND
        val refS = referenceTimestampMs / MILLIS_PER_SECOND
        val candidateWorkouts = allWorkoutsFlow.value.filter {
            it.id != currentWorkoutId && it.startTimeS in cutoffS..refS && it.finished
        }
        val results = mutableListOf<HrvSessionThreshold>()
        for (workout in candidateWorkouts) {
            val cached = recentHrvThresholdsCache.get(workout.id)
            if (cached != null) {
                results.add(cached)
            } else {
                estimateHrvSessionThreshold(workout)?.let { session ->
                    recentHrvThresholdsCache.put(workout.id, session)
                    results.add(session)
                }
            }
        }
        results
    }

    private suspend fun estimateHrvSessionThreshold(workout: WorkoutData): HrvSessionThreshold? {
        val points = telemetryPointsProvider(workout.id)
        if (points.isEmpty() || points.none { it.hrvDfaA1 != null }) return null

        var hrvt2Watts: Int? = null
        var powerConfidence = ThresholdConfidence.LOW
        if (points.any { it.power != null && it.power > 0 }) {
            val est = HrvThresholdEstimator.estimateThresholds(
                points = points,
                mode = HrvScatterIntensityMode.POWER,
                protocolType = HrvProtocolType.FREE_WORKOUT
            )
            hrvt2Watts = est.hrvt2.intensity?.roundToInt()
            powerConfidence = est.hrvt2.confidence
        }
        var hrvt1Bpm: Int? = null
        var hrvt2Bpm: Int? = null
        var hrConfidence = ThresholdConfidence.LOW
        if (points.any { it.hr != null && it.hr > 0 }) {
            val estHr = HrvThresholdEstimator.estimateThresholds(
                points = points,
                mode = HrvScatterIntensityMode.HEART_RATE,
                protocolType = HrvProtocolType.FREE_WORKOUT
            )
            hrvt1Bpm = estHr.hrvt1.intensity?.roundToInt()
            hrvt2Bpm = estHr.hrvt2.intensity?.roundToInt()
            hrConfidence = estHr.overallConfidence
        }
        return if (hrvt2Watts != null || (hrvt1Bpm != null && hrvt2Bpm != null)) {
            HrvSessionThreshold(
                workoutId = workout.id,
                timestampEpochMs = workout.startTimeS * MILLIS_PER_SECOND,
                hrvt2Watts = hrvt2Watts,
                confidence = powerConfidence,
                hrvt1Bpm = hrvt1Bpm,
                hrvt2Bpm = hrvt2Bpm,
                hrConfidence = hrConfidence
            )
        } else {
            null
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun isWorkoutHrvSmoothed(workoutId: Long): Boolean = withContext(ioDispatcher) {
        try {
            val intervals = WorkoutRrRepository.getInstance(application).getIntervalsForWorkout(workoutId)
            if (intervals.size < MIN_HRV_INTERVALS_FOR_QUALITY) return@withContext false
            val beats = intervals.map { interval ->
                FilteredRrBeat(
                    beatTimestampMs = interval.beatTimestampMs,
                    rawRrMs = interval.rrMs.toDouble(),
                    correctedRrMs = interval.rrMs.toDouble(),
                    artifactFlag = interval.artifactFlag,
                    isArtifact = interval.artifactFlag != RrBeatEvent.ARTIFACT_NORMAL
                )
            }
            val quality = HrvPostWorkoutRecomputer.analyzeSignalQuality(beats)
            quality.status == HrvSignalQualityStatus.SMOOTHED_STREAM ||
                quality.status == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Error evaluating HRV signal quality for workout $workoutId", e)
            false
        }
    }

    private fun resolveExistingSampleTableBaseName(workoutId: Long): String? {
        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: return null
        return if (samplesManager.existsTable(baseFileName)) baseFileName else null
    }

    private fun resolveHeartRateThresholds(
        bSportType: BSportType?,
        workoutStartTimeMs: Long
    ): HeartRateZoneThresholds {
        val zoneType = if (bSportType == BSportType.BIKE) {
            SettingsDataStore.ZoneType.HR_BIKE
        } else {
            SettingsDataStore.ZoneType.HR_RUN
        }
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
        return HeartRateZoneThresholds(
            bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) },
            bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) },
            bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_3_IDX) },
            bounds.getOrElse(ZONE_3_IDX) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_4_IDX) }
        )
    }

    private fun resolvePowerThresholds(workoutStartTimeMs: Long): PowerZoneThresholds {
        val zoneType = SettingsDataStore.ZoneType.PWR_BIKE
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
        return PowerZoneThresholds(
            bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) },
            bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) },
            bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_3_IDX) },
            bounds.getOrElse(ZONE_3_IDX) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_4_IDX) },
            bounds.getOrElse(ZONE_4_IDX) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_5_IDX) },
            bounds.getOrElse(ZONE_5_IDX) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, ZONE_6_IDX) }
        )
    }

    private fun enrichPointsWithWPrimeBal(points: List<PathPoint>): List<PathPoint> {
        val shouldCompute = points.isNotEmpty() &&
            points.none { it.wPrimeBalKj != null } &&
            points.any { (it.power ?: 0) > 0 }
        val effectiveCp = if (shouldCompute) SettingsDataStoreJavaHelper.getEffectiveCpWatts(application) else null
        val effectiveWPrimeKj = if (shouldCompute) {
            SettingsDataStoreJavaHelper.getEffectiveWPrimeKj(application).toDouble()
        } else {
            0.0
        }
        val summary = if (effectiveCp != null && effectiveCp > 0 && effectiveWPrimeKj > 0.0) {
            PowerPhysiologyCalculator.computeWPrimeBalanceSeries(
                powerSamplesWatts = points.map { it.power?.toDouble() },
                cpWatts = effectiveCp.toDouble(),
                wPrimeKj = effectiveWPrimeKj
            )
        } else {
            null
        }
        return if (summary != null && summary.seriesKj.size == points.size) {
            points.mapIndexed { idx, pt -> pt.copy(wPrimeBalKj = summary.seriesKj[idx]?.toDouble()) }
        } else {
            points
        }
    }

    private data class DetailScanPlan(
        val resolvedTrackColumns: Map<TrackType, Pair<String, String>>,
        val hasHr: Boolean,
        val hasPower: Boolean,
        val hasHrv: Boolean,
        val hasScalarSensor: Boolean,
        val hasCarriageMode: Boolean,
        val overlayColumnsByMetric: Map<TelemetryMetricType, List<Pair<String, String>>>
    ) {
        val isEmpty: Boolean
            get() = resolvedTrackColumns.isEmpty() &&
                !hasScalarSensor &&
                !hasCarriageMode &&
                overlayColumnsByMetric.isEmpty()
    }

    companion object {
        private const val TAG = "WorkoutTelemetryStreamSvc"
        private const val DEFAULT_CLOSE_PASS_THRESHOLD_M = 1.5f
        private const val MAX_TRACKLESS_POINTS = 800
        private const val MILLIS_PER_SECOND = 1000L
        private const val MILLIS_PER_DAY = 24L * 3600L * 1000L
        private const val MIN_HRV_INTERVALS_FOR_QUALITY = 10
        private const val ZONE_3_IDX = 3
        private const val ZONE_4_IDX = 4
        private const val ZONE_5_IDX = 5
        private const val ZONE_6_IDX = 6

        private val EXTREMA_SENSOR_TYPES = arrayOf(
            SensorType.ALTITUDE,
            SensorType.TEMPERATURE,
            SensorType.HR,
            SensorType.POWER,
            SensorType.LINE_DISTANCE_m,
            SensorType.SPEED_mps
        )

        private val SCALAR_TELEMETRY_COLUMN_NAMES = setOf(
            SensorType.CADENCE.name,
            SensorType.SPEED_mps.name,
            SensorType.SLOPE.name,
            SensorType.ALTITUDE.name,
            SensorType.VERTICAL_OSCILLATION.name,
            SensorType.GROUND_CONTACT_TIME.name,
            SensorType.STEP_LENGTH.name,
            SensorType.VERTICAL_RATIO.name,
            SensorType.GROUND_CONTACT_BALANCE.name,
            SensorType.PEDAL_POWER_BALANCE.name,
            SensorType.TEMPERATURE.name
        )

        /**
         * Unified elapsed-seconds resolver shared across all 6 sample-scanning loops (`REQ-DAT-057.5`):
         * prefers `TIME_ACTIVE`, then `TIME_TOTAL`, then ISO `TIME` offset parsed via
         * [WorkoutRepository.parseTimestampOffset], falling back to [sampleIndex] only when all are null.
         */
        internal fun resolveSampleElapsedSeconds(
            timeActiveS: Long?,
            timeTotalS: Long?,
            timeStr: String?,
            sampleIndex: Long,
            initialEpochSec: Long?
        ): Pair<Long, Long?> = when {
            timeActiveS != null -> timeActiveS to initialEpochSec
            timeTotalS != null -> timeTotalS to initialEpochSec
            timeStr != null -> {
                val (offset, anchor) = WorkoutRepository.parseTimestampOffset(timeStr, initialEpochSec)
                (offset ?: sampleIndex) to anchor
            }
            else -> sampleIndex to initialEpochSec
        }

        private fun decimatePathPoints(points: List<PathPoint>, maxPoints: Int): List<PathPoint> {
            if (points.size <= maxPoints) return points
            val step = ceil(points.size.toDouble() / maxPoints).toInt()
            return points.filterIndexed { index, _ ->
                index == 0 || index == points.lastIndex || index % step == 0
            }
        }
    }
}

private fun WorkoutPathTelemetryRowDto.toPathPoint(latLng: LatLng, timeSec: Long): PathPoint = PathPoint(
    distance = distance,
    latLng = latLng,
    altitude = altitude,
    timeSec = timeSec,
    hr = hr,
    power = power,
    speedMps = speedMps,
    slope = slope,
    wPrimeBalKj = wPrimeBalKj,
    hrvDfaA1 = hrvDfaA1,
    hrvRmssd = hrvRmssd,
    hrvArtifactRate = hrvArtifactRate,
    cadence = cadence,
    verticalOscillationCm = verticalOscillationCm,
    groundContactTimeMs = groundContactTimeMs,
    stepLengthM = stepLengthM,
    verticalRatioPct = verticalRatioPct,
    groundContactBalancePct = groundContactBalancePct,
    temperatureC = temperatureC,
    pedalPowerBalancePct = pedalPowerBalancePct
)

private fun WorkoutSummariesDatabaseManager.Stats.toWorkoutStatsSummary(): WorkoutStatsSummary =
    WorkoutStatsSummary(
        totalDistanceM = totalDistanceM,
        totalActiveTimeS = totalActiveTimeS,
        totalAscentM = totalAscentM,
        firstUsage = firstUsage,
        lastUsage = lastUsage,
        count = count
    )
