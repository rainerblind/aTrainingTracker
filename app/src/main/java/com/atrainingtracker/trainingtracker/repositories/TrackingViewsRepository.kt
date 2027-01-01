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
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.DeviceIdAndNameLists
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingTabTitleResolver
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Singleton repository acting as the single source of truth for all tracking cockpit view
 * configurations (`REQ-DAT-058`). Encapsulates persistence strictly behind typed
 * [TrackingViewsDatabaseManager] and [DevicesDatabaseManager] methods with zero raw SQLite/Cursor
 * access, retains only application-scoped context, injects coroutine dispatchers, and broadcasts
 * configuration mutations atomically.
 */
@Suppress("TooManyFunctions")
class TrackingViewsRepository @VisibleForTesting internal constructor(
    context: Context,
    private val viewsDbManager: TrackingViewsDatabaseManager =
        TrackingViewsDatabaseManager.getInstance(context.applicationContext ?: context),
    private val devicesDbManager: DevicesDatabaseManager =
        DevicesDatabaseManager.getInstance(context.applicationContext ?: context),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main
) {
    @VisibleForTesting internal val appContext: Context = context.applicationContext ?: context

    // Atomic signal StateFlow; CAS updates trigger reactive reloads for active view collectors.
    @VisibleForTesting internal val configUpdateTrigger = MutableStateFlow(0)

    /**
     * Retrieves the [ActivityType] associated with a specific view definition.
     */
    suspend fun getActivityTypeForView(tabViewId: Long): ActivityType =
        withContext(ioDispatcher) {
            viewsDbManager.getActivityTypeForTab(tabViewId)
        }

    // --- Tracking Views ---

    /**
     * Provides a reactive flow of [TrackingViewInfo] for a specific tab ID.
     */
    fun getTrackingViewInfoFlow(tabViewId: Long): Flow<TrackingViewInfo?> =
        configUpdateTrigger.map {
            viewsDbManager.getTrackingView(tabViewId)?.toTrackingViewInfo(appContext)
        }.flowOn(ioDispatcher)

    /**
     * Provides a reactive flow emitting the ordered list of tracking views for [activityType].
     */
    fun getTrackingViewsFlow(activityType: ActivityType): Flow<List<TrackingViewInfo>> =
        configUpdateTrigger.map {
            viewsDbManager.getTrackingViews(activityType).map { it.toTrackingViewInfo(appContext) }
        }.flowOn(ioDispatcher)

    /**
     * Provides a reactive flow of sensor tile configurations for [tabViewId], resolving all pinned
     * device names in at most one batch query (`REQ-DAT-058.4`).
     */
    fun getSensorFieldConfigsForView(tabViewId: Long): Flow<List<SensorFieldConfig>> =
        configUpdateTrigger.map {
            fetchSensorFieldConfigs(tabViewId)
        }.flowOn(ioDispatcher)

    private fun fetchSensorFieldConfigs(tabViewId: Long): List<SensorFieldConfig> {
        val records = viewsDbManager.getSensorFieldRecordsForView(tabViewId)
        if (records.isEmpty()) return emptyList()
        val hasPinnedDevices = records.any { it.sourceDeviceId() > 0L }
        val deviceNames: Map<Long, String> = if (hasPinnedDevices) {
            devicesDbManager.getAllDeviceNames()
        } else {
            emptyMap()
        }
        return records.map { record ->
            val deviceName = if (record.sourceDeviceId() > 0L) {
                deviceNames[record.sourceDeviceId()]
            } else {
                null
            }
            record.toSensorFieldConfig(deviceName)
        }
    }

    /**
     * Provides a reactive flow of a single [SensorFieldConfig] by primary key.
     */
    fun getSensorFieldConfig(sensorFieldId: Long): Flow<SensorFieldConfig?> =
        configUpdateTrigger.map {
            val record = viewsDbManager.getSensorFieldRecord(sensorFieldId) ?: return@map null
            val deviceName = if (record.sourceDeviceId() > 0L) {
                devicesDbManager.getAllDeviceNames()[record.sourceDeviceId()]
            } else {
                null
            }
            record.toSensorFieldConfig(deviceName)
        }.flowOn(ioDispatcher)

    suspend fun getDeviceLists(sensorType: SensorType): DeviceIdAndNameLists? =
        withContext(ioDispatcher) {
            val raw = devicesDbManager.getDeviceIdAndNameLists(sensorType) ?: return@withContext null
            DeviceIdAndNameLists(raw.deviceIds, raw.names)
        }

    fun requestNewLap() {
        appContext.sendBroadcast(
            Intent(TrainingApplication.REQUEST_NEW_LAP)
                .setPackage(appContext.packageName)
        )
    }

    // --- Configuring Sensor Fields ---

    /**
     * Executes a view-configuration database mutation on [ioDispatcher] and atomically increments
     * [configUpdateTrigger] on [mainDispatcher] to notify UI collectors (`REQ-DAT-047.3`, `REQ-DAT-058.3`).
     */
    private suspend fun <T> mutateViewConfig(block: () -> T): T {
        val result = withContext(ioDispatcher) {
            block()
        }
        withContext(mainDispatcher) {
            configUpdateTrigger.update { it + 1 }
        }
        return result
    }

    /**
     * Resolves the persisted device ID for sensor field updates/inserts (`REQ-DAT-058.4`):
     * prefers an explicit positive [newSourceDeviceId], and otherwise looks up a non-blank
     * [newSourceDeviceName] against [DevicesDatabaseManager.getAllDeviceNames].
     */
    private fun resolveSourceDeviceId(
        newSourceDeviceId: Long?,
        newSourceDeviceName: String?
    ): Long? = when {
        newSourceDeviceId != null && newSourceDeviceId > 0L -> newSourceDeviceId
        else -> {
            val normalizedName = newSourceDeviceName?.trim()?.takeIf { it.isNotEmpty() }
            if (normalizedName == null) {
                null
            } else {
                val deviceNames = devicesDbManager.getAllDeviceNames()
                val resolvedId = deviceNames.entries.firstOrNull { (_, name) -> name == normalizedName }?.key
                    ?: deviceNames.entries.firstOrNull { (_, name) ->
                        name.equals(normalizedName, ignoreCase = true)
                    }?.key
                if (resolvedId == null) {
                    Log.w(
                        TAG,
                        "Unable to resolve source device ID for device name '$normalizedName'; persisting Best Sensor"
                    )
                }
                resolvedId
            }
        }
    }

    /**
     * Updates the configuration of a specific sensor field in the database.
     */
    suspend fun updateSensorFieldConfig(
        sensorFieldId: Long,
        newSensorType: SensorType,
        newViewSize: ViewSize,
        newSourceDeviceId: Long?,
        newSourceDeviceName: String?,
        newFilterType: FilterType,
        newFilterConstant: Double,
        showValue: Boolean = true,
        showBar: Boolean = false,
        colWeight: Float = 1.0f,
        showGraph: Boolean = false,
        graphHorizonSeconds: Int = DEFAULT_GRAPH_HORIZON_SECONDS,
        graphColor: String = DEFAULT_GRAPH_COLOR
    ) = mutateViewConfig {
        val resolvedDeviceId = resolveSourceDeviceId(newSourceDeviceId, newSourceDeviceName)
        viewsDbManager.updateSensorView(
            sensorFieldId,
            newSensorType,
            newViewSize,
            resolvedDeviceId,
            newFilterType,
            newFilterConstant,
            showValue,
            showBar,
            colWeight,
            showGraph,
            graphHorizonSeconds,
            graphColor
        )
    }

    @Suppress("LongParameterList")
    suspend fun insertSensorFieldConfig(
        tabViewId: Long,
        rowNr: Int,
        colNr: Int,
        newSensorType: SensorType,
        newViewSize: ViewSize,
        newSourceDeviceId: Long?,
        newSourceDeviceName: String?,
        newFilterType: FilterType,
        newFilterConstant: Double,
        showValue: Boolean = true,
        showBar: Boolean = false,
        colWeight: Float = 1.0f,
        showGraph: Boolean = false,
        graphHorizonSeconds: Int = DEFAULT_GRAPH_HORIZON_SECONDS,
        graphColor: String = DEFAULT_GRAPH_COLOR
    ) {
        Log.i(TAG, "insertSensorFieldConfig: $tabViewId, $rowNr, $colNr")
        mutateViewConfig {
            val resolvedDeviceId = resolveSourceDeviceId(newSourceDeviceId, newSourceDeviceName)
            viewsDbManager.insertSensorFieldAt(
                tabViewId,
                rowNr,
                colNr,
                newSensorType,
                newViewSize,
                resolvedDeviceId,
                newFilterType,
                newFilterConstant,
                showValue,
                showBar,
                colWeight,
                showGraph,
                graphHorizonSeconds,
                graphColor
            )
        }
    }

    suspend fun updateColWeight(sensorFieldId: Long, colWeight: Float) = mutateViewConfig {
        viewsDbManager.updateColWeight(sensorFieldId, colWeight)
    }

    suspend fun updateRowSplit(tabViewId: Long, rowNr: Int, leftWeight: Float, rightWeight: Float) =
        mutateViewConfig {
            viewsDbManager.updateRowSplit(tabViewId, rowNr, leftWeight, rightWeight)
        }

    suspend fun deleteSensorField(sensorFieldId: Long) = mutateViewConfig {
        viewsDbManager.deleteSensorField(sensorFieldId)
    }

    suspend fun swapSensorFields(fieldIdA: Long, fieldIdB: Long) = mutateViewConfig {
        viewsDbManager.swapSensorFields(fieldIdA, fieldIdB)
    }

    suspend fun moveSensorField(sensorFieldId: Long, targetRow: Int, targetCol: Int) = mutateViewConfig {
        viewsDbManager.moveSensorField(sensorFieldId, targetRow, targetCol)
    }

    // --- Configure Tabs ---

    suspend fun updateTabName(tabViewId: Long, name: String) = mutateViewConfig {
        viewsDbManager.updateNameOfTabView(tabViewId, name)
    }

    suspend fun updateShowMap(tabViewId: Long, showMap: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowMap(tabViewId, showMap)
    }

    suspend fun updateShowLapButton(tabViewId: Long, showLapButton: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowLapButton(tabViewId, showLapButton)
    }

    suspend fun updateShowLiveSegments(tabViewId: Long, showLiveSegments: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowLiveSegments(tabViewId, showLiveSegments)
    }

    suspend fun updateShowElevationProfile(tabViewId: Long, showElevationProfile: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowElevationProfile(tabViewId, showElevationProfile)
    }

    suspend fun updateShowLiveClimbs(tabViewId: Long, showLiveClimbs: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowLiveClimbs(tabViewId, showLiveClimbs)
    }

    suspend fun updateShowNavigationHints(tabViewId: Long, showNavigationHints: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowNavigationHints(tabViewId, showNavigationHints)
    }

    suspend fun updateShowBikeBell(tabViewId: Long, showBikeBell: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowBikeBell(tabViewId, showBikeBell)
    }

    suspend fun updateShowMmpCurve(tabViewId: Long, showMmpCurve: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowMmpCurve(tabViewId, showMmpCurve)
    }

    suspend fun updateShowRadarLight(tabViewId: Long, showRadarLight: Boolean) = mutateViewConfig {
        viewsDbManager.updateShowRadarLight(tabViewId, showRadarLight)
    }

    suspend fun updateElevationProfileScope(tabViewId: Long, scope: ElevationProfileScope) = mutateViewConfig {
        viewsDbManager.updateElevationProfileScope(tabViewId, scope.dbValue)
    }

    suspend fun updateElevationProfileLookahead(tabViewId: Long, lookaheadMeters: Int) = mutateViewConfig {
        viewsDbManager.updateElevationProfileLookahead(tabViewId, lookaheadMeters)
    }

    suspend fun addEmptyTabView(tabViewId: Long, addAfter: Boolean) = mutateViewConfig {
        viewsDbManager.addEmptyTabView(tabViewId, addAfter)
    }

    suspend fun deleteTab(tabViewId: Long) = mutateViewConfig {
        viewsDbManager.deleteTabView(tabViewId)
    }

    suspend fun moveTabView(tabViewId: Long, moveLeft: Boolean): Int = mutateViewConfig {
        viewsDbManager.moveTabView(tabViewId, moveLeft)
    }

    /**
     * Deep-copies the specified tab to the given target [ActivityType] profiles.
     *
     * @return List of newly created view IDs.
     */
    suspend fun copyTabView(sourceViewId: Long, targetTypes: List<ActivityType>): List<Long> = mutateViewConfig {
        viewsDbManager.copyTabViewToActivityTypes(sourceViewId, targetTypes)
    }

    // --- Section Dividers (REQ-UI-411) ---

    fun getSectionDividersFlow(tabViewId: Long): Flow<List<SectionDividerInfo>> =
        configUpdateTrigger.map {
            viewsDbManager.getSectionDividers(tabViewId).map {
                SectionDividerInfo(
                    id = it.id(),
                    viewId = it.viewId(),
                    rowNr = it.rowNr(),
                    title = it.title()
                )
            }
        }.flowOn(ioDispatcher)

    suspend fun setSectionDivider(viewId: Long, rowNr: Int, title: String?) = mutateViewConfig {
        viewsDbManager.setSectionDivider(viewId, rowNr, title)
    }

    suspend fun deleteSectionDivider(viewId: Long, rowNr: Int) = mutateViewConfig {
        viewsDbManager.deleteSectionDivider(viewId, rowNr)
    }

    /**
     * Retrieves all filter configurations for views (`REQ-UI-507.5`, `REQ-ARC-009.1`),
     * automatically including all 8 instantaneous MMP sensor filters whenever any view has
     * `showMmpCurve == true` (`REQ-TRK-058.7`, `ATT-9719`).
     */
    fun getAllFilterData(): List<FilterData> {
        val baseFilters = viewsDbManager.getAllFilterData(devicesDbManager)
        return MmpSensorFilterHelper.appendMmpFiltersIfNeeded(
            baseFilters,
            viewsDbManager.hasAnyViewWithMmpCurve()
        )
    }

    companion object {
        private const val TAG = "TrackingViewsRepo"
        private const val DEFAULT_GRAPH_HORIZON_SECONDS = 300

        const val DEFAULT_GRAPH_COLOR: String =
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR

        @JvmStatic
        fun isBarSupported(sensorType: SensorType?, sportType: BSportType?): Boolean =
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(sensorType, sportType)

        @JvmStatic
        @JvmOverloads
        @Suppress("UnusedParameter")
        fun isGraphSupported(sensorType: SensorType?, sportType: BSportType? = null): Boolean =
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.isGraphSupported(sensorType)

        private fun TrackingViewsDatabaseManager.TrackingViewRecord.toTrackingViewInfo(
            context: Context
        ): TrackingViewInfo = TrackingViewInfo(
            tabViewId = tabViewId(),
            name = TrackingTabTitleResolver.resolveTitle(context, rawName()),
            showMap = showMap(),
            showLapButton = showLapButton(),
            showLiveSegments = showLiveSegments(),
            showElevationProfile = showElevationProfile(),
            showLiveClimbs = showLiveClimbs(),
            showNavigationHints = showNavigationHints(),
            elevationProfileScope = ElevationProfileScope.fromDbValue(elevationProfileScopeDbValue()),
            elevationProfileLookahead = elevationProfileLookahead(),
            showBikeBell = showBikeBell(),
            showMmpCurve = showMmpCurve(),
            showRadarLight = showRadarLight()
        )

        private fun TrackingViewsDatabaseManager.SensorFieldRecord.toSensorFieldConfig(
            sourceDeviceName: String?
        ): SensorFieldConfig = SensorFieldConfig(
            sensorFieldId = sensorFieldId(),
            rowNr = rowNr(),
            colNr = colNr(),
            viewSize = viewSize(),
            sensorType = sensorType(),
            filterType = filterType(),
            filterConstant = filterConstant(),
            sourceDeviceId = sourceDeviceId(),
            sourceDeviceName = sourceDeviceName,
            showValue = showValue(),
            showBar = showBar(),
            showGraph = showGraph(),
            graphHorizonSeconds = graphHorizonSeconds(),
            colWeight = colWeight(),
            graphColor = graphColor()
        )

        @Volatile
        private var INSTANCE: TrackingViewsRepository? = null

        @JvmStatic
        fun getInstance(context: Context): TrackingViewsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TrackingViewsRepository(context.applicationContext ?: context).also {
                    INSTANCE = it
                }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: TrackingViewsRepository? = null) {
            synchronized(this) {
                INSTANCE = newInstance
            }
        }
    }
}
