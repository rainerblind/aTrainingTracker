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

package com.atrainingtracker.trainingtracker

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.atrainingtracker.util.safeEnumValueOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodMarkerType
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterCriteria
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterMarkerType
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterFilterCriteria
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.PhotoThumbnailSize
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartKind
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapLayerConfig
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapSpatialLayer
import com.atrainingtracker.trainingtracker.ui.routes.RouteFilterCriteria
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.SegmentFilterCriteria
import com.atrainingtracker.util.safeEnumValueOfOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.backingUserPreferencesDataStore by preferencesDataStore(name = "user_preferences")

typealias WorkoutListCardPreferences = WorkoutCardSectionPreferences

/**
 * Resolves a persisted [ZoneCardDisplayMode] string with legacy `"FIVE_ZONES"` migration
 * and downgrade-safe fallback to [defaultMode] (REQ-UI-388).
 */
internal fun parseZoneCardDisplayMode(
    rawMode: String?,
    defaultMode: ZoneCardDisplayMode
): ZoneCardDisplayMode {
    if (rawMode == null) return defaultMode
    if (rawMode == "FIVE_ZONES") return ZoneCardDisplayMode.COLUMNS
    return safeEnumValueOf(rawMode, defaultMode)
}

/**
 * Resolves a persisted [PhotoThumbnailSize] string with downgrade-safe fallback to [defaultSize] (REQ-UI-414.6).
 */
internal fun parsePhotoThumbnailSize(
    rawSize: String?,
    defaultSize: PhotoThumbnailSize = PhotoThumbnailSize.MEDIUM
): PhotoThumbnailSize {
    if (rawSize == null) return defaultSize
    return safeEnumValueOf(rawSize, defaultSize)
}

/**
 * Configurable section visibility preferences for detailed workout journal cards (REQ-UI-210 / ATT-1714 / REQ-UI-229 / REQ-UI-240 / REQ-UI-388 / REQ-UI-414.6).
 */
data class WorkoutCardSectionPreferences(
    val showRpeAndFeel: Boolean = false,
    val showDetails: Boolean = true,
    val showDescription: Boolean = true,
    val showExtrema: Boolean = true,
    val showLaps: Boolean = false,
    val showStrava: Boolean = true,
    val showMapPreview: Boolean = true,
    val showElevationProfile: Boolean = false,
    val showTelemetryCharts: Boolean = false,
    val showZoneAnalysis: Boolean = true,
    val showGradeDistribution: Boolean = false,
    val showHrv: Boolean = false,
    val showExportStatus: Boolean = true,
    val showPhotos: Boolean = true,
    val showPhotoAddButton: Boolean = true,
    val photoThumbnailSize: PhotoThumbnailSize = PhotoThumbnailSize.MEDIUM,
    val lapDisplayMode: LapDisplayMode = LapDisplayMode.VISUALIZER_ONLY,
    val zoneCardDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.STACKED_BAR
)

/**
 * Configurable section visibility preferences for the full-screen Workout Details screen (REQ-UI-240 / ATT-2030 / REQ-UI-388 / REQ-UI-414.6).
 */
data class WorkoutDetailPreferences(
    val showDescription: Boolean = true,
    val showExtrema: Boolean = true,
    val showLaps: Boolean = true,
    val showStrava: Boolean = true,
    val showMap: Boolean = true,
    val showElevationProfile: Boolean = true,
    val showTelemetryCharts: Boolean = true,
    val showZoneAnalysis: Boolean = true,
    val showGradeDistribution: Boolean = true,
    val showExportStatus: Boolean = true,
    val showPhotos: Boolean = true,
    val showPhotoAddButton: Boolean = true,
    val photoThumbnailSize: PhotoThumbnailSize = PhotoThumbnailSize.MEDIUM,
    val zoneCardDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.HISTOGRAM
)

/**
 * Configurable field visibility preferences for the Edit Workout dialog (REQ-UI-211 / ATT-1713).
 */
data class EditWorkoutFieldPreferences(
    val showCluster: Boolean = true,
    val showCommuteTrainer: Boolean = true,
    val showRace: Boolean = true,
    val showStravaUpload: Boolean = true,
    val showDescription: Boolean = true,
    val showGoal: Boolean = true,
    val showMethod: Boolean = true
)

class MyPreferenceManager private constructor(
    context: Context,
    internal val dataStore: DataStore<Preferences> = (context.applicationContext ?: context).backingUserPreferencesDataStore,
    private val appScope: CoroutineScope = sharedAppScope
) {
    companion object {
        private val sharedAppScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var INSTANCE: MyPreferenceManager? = null

        @JvmStatic
        fun getInstance(context: Context): MyPreferenceManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MyPreferenceManager(context.applicationContext ?: context).also {
                    INSTANCE = it
                }
            }
        }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            dataStore: DataStore<Preferences> = (context.applicationContext ?: context).backingUserPreferencesDataStore,
            appScope: CoroutineScope = sharedAppScope
        ): MyPreferenceManager {
            val appContext = context.applicationContext ?: context
            return MyPreferenceManager(appContext, dataStore, appScope)
        }

        @VisibleForTesting
        fun setInstanceForTesting(instance: MyPreferenceManager?) {
            synchronized(this) {
                INSTANCE = instance
            }
        }
        val IS_COMPACT_VIEW = booleanPreferencesKey("is_compact_view")
        val ENABLED_PERIOD_MARKER_TYPES = stringSetPreferencesKey("enabled_period_marker_types")
        val ENABLED_CLUSTER_MARKER_TYPES = stringSetPreferencesKey("enabled_cluster_marker_types")
        val ENABLED_TRACK_TYPES = stringSetPreferencesKey("enabled_track_types")
        val HIDDEN_TELEMETRY_CHARTS = stringSetPreferencesKey("hidden_telemetry_charts")
        val TELEMETRY_CHARTS_ORDER = stringPreferencesKey("telemetry_charts_order")
        val WORKOUT_FILTER_CRITERIA_JSON = stringPreferencesKey("workout_filter_criteria_json")
        val ROUTE_FILTER_CRITERIA_JSON = stringPreferencesKey("route_filter_criteria_json")
        val SEGMENT_FILTER_CRITERIA_JSON = stringPreferencesKey("segment_filter_criteria_json")
        val CLUSTER_FILTER_CRITERIA_JSON = stringPreferencesKey("cluster_filter_criteria_json")

        val WORKOUT_CARD_SHOW_RPE_AND_FEEL = booleanPreferencesKey("workout_card_show_rpe_and_feel")
        val WORKOUT_CARD_SHOW_DETAILS = booleanPreferencesKey("workout_card_show_details")
        val WORKOUT_CARD_SHOW_DESCRIPTION = booleanPreferencesKey("workout_card_show_description")
        val WORKOUT_CARD_SHOW_EXTREMA = booleanPreferencesKey("workout_card_show_extrema")
        val WORKOUT_CARD_SHOW_LAPS = booleanPreferencesKey("workout_card_show_laps")
        val WORKOUT_CARD_SHOW_STRAVA = booleanPreferencesKey("workout_card_show_strava")
        val WORKOUT_CARD_SHOW_MAP = booleanPreferencesKey("workout_card_show_map")
        val WORKOUT_CARD_SHOW_ELEVATION = booleanPreferencesKey("workout_card_show_elevation")
        val WORKOUT_CARD_SHOW_CHARTS = booleanPreferencesKey("workout_card_show_charts")
        val WORKOUT_CARD_SHOW_ZONES = booleanPreferencesKey("workout_card_show_zones")
        val WORKOUT_CARD_SHOW_GRADE_DISTRIBUTION = booleanPreferencesKey("workout_card_show_grade_distribution")
        val WORKOUT_CARD_SHOW_HRV = booleanPreferencesKey("workout_card_show_hrv")
        val WORKOUT_CARD_SHOW_EXPORT_STATUS = booleanPreferencesKey("workout_card_show_export_status")
        val WORKOUT_CARD_SHOW_PHOTOS = booleanPreferencesKey("workout_card_show_photos")
        val WORKOUT_CARD_SHOW_PHOTO_ADD_BUTTON = booleanPreferencesKey("workout_card_show_photo_add_button")
        val WORKOUT_CARD_PHOTO_THUMBNAIL_SIZE = stringPreferencesKey("workout_card_photo_thumbnail_size")
        val WORKOUT_CARD_LAP_DISPLAY_MODE = stringPreferencesKey("workout_card_lap_display_mode")
        val WORKOUT_CARD_ZONE_DISPLAY_MODE = stringPreferencesKey("workout_card_zone_display_mode")

        val WORKOUT_DETAIL_SHOW_DESCRIPTION = booleanPreferencesKey("workout_detail_show_description")
        val WORKOUT_DETAIL_SHOW_EXTREMA = booleanPreferencesKey("workout_detail_show_extrema")
        val WORKOUT_DETAIL_SHOW_LAPS = booleanPreferencesKey("workout_detail_show_laps")
        val WORKOUT_DETAIL_SHOW_STRAVA = booleanPreferencesKey("workout_detail_show_strava")
        val WORKOUT_DETAIL_SHOW_MAP = booleanPreferencesKey("workout_detail_show_map")
        val WORKOUT_DETAIL_SHOW_ELEVATION = booleanPreferencesKey("workout_detail_show_elevation")
        val WORKOUT_DETAIL_SHOW_CHARTS = booleanPreferencesKey("workout_detail_show_charts")
        val WORKOUT_DETAIL_SHOW_ZONES = booleanPreferencesKey("workout_detail_show_zones")
        val WORKOUT_DETAIL_SHOW_GRADE_DISTRIBUTION = booleanPreferencesKey("workout_detail_show_grade_distribution")
        val WORKOUT_DETAIL_SHOW_EXPORT_STATUS = booleanPreferencesKey("workout_detail_show_export_status")
        val WORKOUT_DETAIL_SHOW_PHOTOS = booleanPreferencesKey("workout_detail_show_photos")
        val WORKOUT_DETAIL_SHOW_PHOTO_ADD_BUTTON = booleanPreferencesKey("workout_detail_show_photo_add_button")
        val WORKOUT_DETAIL_PHOTO_THUMBNAIL_SIZE = stringPreferencesKey("workout_detail_photo_thumbnail_size")
        val WORKOUT_DETAIL_ZONE_DISPLAY_MODE = stringPreferencesKey("workout_detail_zone_display_mode")
        val WORKOUT_SECTIONS_ORDER = stringPreferencesKey("workout_sections_order")
        val WORKOUT_DETAIL_TABS_CONFIG = stringPreferencesKey("pref_key_workout_detail_tabs_config")
        val FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS = stringSetPreferencesKey("fullscreen_workout_map_enabled_layers")
        val FULLSCREEN_WORKOUT_MAP_BASE_TYPE = stringPreferencesKey("fullscreen_workout_map_base_type")
        val WORKOUT_MAP_SHOW_PAUSES = booleanPreferencesKey("workout_map_show_pauses")

        val EDIT_WORKOUT_SHOW_CLUSTER = booleanPreferencesKey("edit_workout_show_cluster")
        val EDIT_WORKOUT_SHOW_COMMUTE_TRAINER = booleanPreferencesKey("edit_workout_show_commute_trainer")
        val EDIT_WORKOUT_SHOW_RACE = booleanPreferencesKey("edit_workout_show_race")
        val EDIT_WORKOUT_SHOW_STRAVA_UPLOAD = booleanPreferencesKey("edit_workout_show_strava_upload")
        val EDIT_WORKOUT_SHOW_DESCRIPTION = booleanPreferencesKey("edit_workout_show_description")
        val EDIT_WORKOUT_SHOW_GOAL = booleanPreferencesKey("edit_workout_show_goal")
        val EDIT_WORKOUT_SHOW_METHOD = booleanPreferencesKey("edit_workout_show_method")
    }

    val workoutCardPreferencesFlow: Flow<WorkoutCardSectionPreferences> = dataStore.data.map { preferences ->
        WorkoutCardSectionPreferences(
            showRpeAndFeel = preferences[WORKOUT_CARD_SHOW_RPE_AND_FEEL] ?: false,
            showDetails = preferences[WORKOUT_CARD_SHOW_DETAILS] ?: true,
            showDescription = preferences[WORKOUT_CARD_SHOW_DESCRIPTION] ?: true,
            showExtrema = preferences[WORKOUT_CARD_SHOW_EXTREMA] ?: true,
            showLaps = preferences[WORKOUT_CARD_SHOW_LAPS] ?: false,
            showStrava = preferences[WORKOUT_CARD_SHOW_STRAVA] ?: true,
            showMapPreview = preferences[WORKOUT_CARD_SHOW_MAP] ?: true,
            showElevationProfile = preferences[WORKOUT_CARD_SHOW_ELEVATION] ?: false,
            showTelemetryCharts = preferences[WORKOUT_CARD_SHOW_CHARTS] ?: false,
            showZoneAnalysis = preferences[WORKOUT_CARD_SHOW_ZONES] ?: true,
            showGradeDistribution = preferences[WORKOUT_CARD_SHOW_GRADE_DISTRIBUTION] ?: false,
            showHrv = preferences[WORKOUT_CARD_SHOW_HRV] ?: false,
            showExportStatus = preferences[WORKOUT_CARD_SHOW_EXPORT_STATUS] ?: true,
            showPhotos = preferences[WORKOUT_CARD_SHOW_PHOTOS] ?: true,
            showPhotoAddButton = preferences[WORKOUT_CARD_SHOW_PHOTO_ADD_BUTTON] ?: true,
            photoThumbnailSize = parsePhotoThumbnailSize(
                preferences[WORKOUT_CARD_PHOTO_THUMBNAIL_SIZE],
                PhotoThumbnailSize.MEDIUM
            ),
            lapDisplayMode = run {
                val rawMode = preferences[WORKOUT_CARD_LAP_DISPLAY_MODE]
                if (rawMode != null && rawMode != "BOTH") safeEnumValueOf(rawMode, LapDisplayMode.VISUALIZER_ONLY) else LapDisplayMode.VISUALIZER_ONLY
            },
            zoneCardDisplayMode = parseZoneCardDisplayMode(
                preferences[WORKOUT_CARD_ZONE_DISPLAY_MODE],
                ZoneCardDisplayMode.STACKED_BAR
            )
        )
    }

    suspend fun setWorkoutCardPreferences(prefs: WorkoutCardSectionPreferences) {
        dataStore.edit { preferences ->
            preferences[WORKOUT_CARD_SHOW_RPE_AND_FEEL] = prefs.showRpeAndFeel
            preferences[WORKOUT_CARD_SHOW_DETAILS] = prefs.showDetails
            preferences[WORKOUT_CARD_SHOW_DESCRIPTION] = prefs.showDescription
            preferences[WORKOUT_CARD_SHOW_EXTREMA] = prefs.showExtrema
            preferences[WORKOUT_CARD_SHOW_LAPS] = prefs.showLaps
            preferences[WORKOUT_CARD_SHOW_STRAVA] = prefs.showStrava
            preferences[WORKOUT_CARD_SHOW_MAP] = prefs.showMapPreview
            preferences[WORKOUT_CARD_SHOW_ELEVATION] = prefs.showElevationProfile
            preferences[WORKOUT_CARD_SHOW_CHARTS] = prefs.showTelemetryCharts
            preferences[WORKOUT_CARD_SHOW_ZONES] = prefs.showZoneAnalysis
            preferences[WORKOUT_CARD_SHOW_GRADE_DISTRIBUTION] = prefs.showGradeDistribution
            preferences[WORKOUT_CARD_SHOW_HRV] = prefs.showHrv
            preferences[WORKOUT_CARD_SHOW_EXPORT_STATUS] = prefs.showExportStatus
            preferences[WORKOUT_CARD_SHOW_PHOTOS] = prefs.showPhotos
            preferences[WORKOUT_CARD_SHOW_PHOTO_ADD_BUTTON] = prefs.showPhotoAddButton
            preferences[WORKOUT_CARD_PHOTO_THUMBNAIL_SIZE] = prefs.photoThumbnailSize.name
            preferences[WORKOUT_CARD_LAP_DISPLAY_MODE] = prefs.lapDisplayMode.name
            preferences[WORKOUT_CARD_ZONE_DISPLAY_MODE] = prefs.zoneCardDisplayMode.name
        }
    }

    val workoutDetailPreferencesFlow: Flow<WorkoutDetailPreferences> = dataStore.data.map { preferences ->
        WorkoutDetailPreferences(
            showDescription = preferences[WORKOUT_DETAIL_SHOW_DESCRIPTION]
                ?: preferences[WORKOUT_CARD_SHOW_DESCRIPTION] ?: true,
            showExtrema = preferences[WORKOUT_DETAIL_SHOW_EXTREMA]
                ?: preferences[WORKOUT_CARD_SHOW_EXTREMA] ?: true,
            showLaps = preferences[WORKOUT_DETAIL_SHOW_LAPS]
                ?: preferences[WORKOUT_CARD_SHOW_LAPS] ?: true,
            showStrava = preferences[WORKOUT_DETAIL_SHOW_STRAVA]
                ?: preferences[WORKOUT_CARD_SHOW_STRAVA] ?: true,
            showMap = preferences[WORKOUT_DETAIL_SHOW_MAP] ?: true,
            showElevationProfile = preferences[WORKOUT_DETAIL_SHOW_ELEVATION] ?: true,
            showTelemetryCharts = preferences[WORKOUT_DETAIL_SHOW_CHARTS] ?: true,
            showZoneAnalysis = preferences[WORKOUT_DETAIL_SHOW_ZONES] ?: true,
            showGradeDistribution = preferences[WORKOUT_DETAIL_SHOW_GRADE_DISTRIBUTION] ?: true,
            showExportStatus = preferences[WORKOUT_DETAIL_SHOW_EXPORT_STATUS]
                ?: preferences[WORKOUT_CARD_SHOW_EXPORT_STATUS] ?: true,
            showPhotos = preferences[WORKOUT_DETAIL_SHOW_PHOTOS]
                ?: preferences[WORKOUT_CARD_SHOW_PHOTOS] ?: true,
            showPhotoAddButton = preferences[WORKOUT_DETAIL_SHOW_PHOTO_ADD_BUTTON]
                ?: preferences[WORKOUT_CARD_SHOW_PHOTO_ADD_BUTTON] ?: true,
            photoThumbnailSize = parsePhotoThumbnailSize(
                preferences[WORKOUT_DETAIL_PHOTO_THUMBNAIL_SIZE]
                    ?: preferences[WORKOUT_CARD_PHOTO_THUMBNAIL_SIZE],
                PhotoThumbnailSize.MEDIUM
            ),
            zoneCardDisplayMode = parseZoneCardDisplayMode(
                preferences[WORKOUT_DETAIL_ZONE_DISPLAY_MODE],
                ZoneCardDisplayMode.HISTOGRAM
            )
        )
    }

    suspend fun setWorkoutDetailPreferences(prefs: WorkoutDetailPreferences) {
        dataStore.edit { preferences ->
            preferences[WORKOUT_DETAIL_SHOW_DESCRIPTION] = prefs.showDescription
            preferences[WORKOUT_DETAIL_SHOW_EXTREMA] = prefs.showExtrema
            preferences[WORKOUT_DETAIL_SHOW_LAPS] = prefs.showLaps
            preferences[WORKOUT_DETAIL_SHOW_STRAVA] = prefs.showStrava
            preferences[WORKOUT_DETAIL_SHOW_MAP] = prefs.showMap
            preferences[WORKOUT_DETAIL_SHOW_ELEVATION] = prefs.showElevationProfile
            preferences[WORKOUT_DETAIL_SHOW_CHARTS] = prefs.showTelemetryCharts
            preferences[WORKOUT_DETAIL_SHOW_ZONES] = prefs.showZoneAnalysis
            preferences[WORKOUT_DETAIL_SHOW_GRADE_DISTRIBUTION] = prefs.showGradeDistribution
            preferences[WORKOUT_DETAIL_SHOW_EXPORT_STATUS] = prefs.showExportStatus
            preferences[WORKOUT_DETAIL_SHOW_PHOTOS] = prefs.showPhotos
            preferences[WORKOUT_DETAIL_SHOW_PHOTO_ADD_BUTTON] = prefs.showPhotoAddButton
            preferences[WORKOUT_DETAIL_PHOTO_THUMBNAIL_SIZE] = prefs.photoThumbnailSize.name
            preferences[WORKOUT_DETAIL_ZONE_DISPLAY_MODE] = prefs.zoneCardDisplayMode.name
        }
    }

    val workoutSectionsOrderFlow: Flow<List<WorkoutSectionType>> = dataStore.data.map { preferences ->
        WorkoutSectionType.fromSerializedString(preferences[WORKOUT_SECTIONS_ORDER])
    }

    suspend fun setWorkoutSectionsOrder(order: List<WorkoutSectionType>) {
        dataStore.edit { preferences ->
            preferences[WORKOUT_SECTIONS_ORDER] = WorkoutSectionType.toSerializedString(order)
        }
    }

    /**
     * Reactive flow of individually configured Workout Detail tabs (`REQ-UI-408.2` / `ATT-3920`).
     */
    val workoutDetailTabsOrderFlow: Flow<List<WorkoutDetailTabConfig>> = dataStore.data.map { preferences ->
        WorkoutDetailTabConfig.deserializeTabs(preferences[WORKOUT_DETAIL_TABS_CONFIG])
    }

    /**
     * Returns the default Workout Detail tabs (`REQ-UI-408.2`).
     */
    fun getWorkoutDetailTabs(): List<WorkoutDetailTabConfig> = WorkoutDetailTabConfig.DEFAULT_TABS

    /**
     * Atomically persists [tabs] to DataStore (`REQ-UI-408.2`).
     */
    suspend fun setWorkoutDetailTabs(tabs: List<WorkoutDetailTabConfig>) {
        dataStore.edit { preferences ->
            preferences[WORKOUT_DETAIL_TABS_CONFIG] = WorkoutDetailTabConfig.serializeTabs(tabs)
        }
    }

    /**
     * Resets Workout Detail tabs to [WorkoutDetailTabConfig.DEFAULT_TABS] (`REQ-UI-408.2`).
     */
    suspend fun resetWorkoutDetailTabs() {
        dataStore.edit { preferences ->
            preferences[WORKOUT_DETAIL_TABS_CONFIG] = WorkoutDetailTabConfig.serializeTabs(WorkoutDetailTabConfig.DEFAULT_TABS)
        }
    }

    val editWorkoutFieldPreferencesFlow: Flow<EditWorkoutFieldPreferences> = dataStore.data.map { preferences ->
        EditWorkoutFieldPreferences(
            showCluster = preferences[EDIT_WORKOUT_SHOW_CLUSTER] ?: true,
            showCommuteTrainer = preferences[EDIT_WORKOUT_SHOW_COMMUTE_TRAINER] ?: true,
            showRace = preferences[EDIT_WORKOUT_SHOW_RACE] ?: true,
            showStravaUpload = preferences[EDIT_WORKOUT_SHOW_STRAVA_UPLOAD] ?: true,
            showDescription = preferences[EDIT_WORKOUT_SHOW_DESCRIPTION] ?: true,
            showGoal = preferences[EDIT_WORKOUT_SHOW_GOAL] ?: true,
            showMethod = preferences[EDIT_WORKOUT_SHOW_METHOD] ?: true
        )
    }

    suspend fun setEditWorkoutFieldPreferences(prefs: EditWorkoutFieldPreferences) {
        dataStore.edit { preferences ->
            preferences[EDIT_WORKOUT_SHOW_CLUSTER] = prefs.showCluster
            preferences[EDIT_WORKOUT_SHOW_COMMUTE_TRAINER] = prefs.showCommuteTrainer
            preferences[EDIT_WORKOUT_SHOW_RACE] = prefs.showRace
            preferences[EDIT_WORKOUT_SHOW_STRAVA_UPLOAD] = prefs.showStravaUpload
            preferences[EDIT_WORKOUT_SHOW_DESCRIPTION] = prefs.showDescription
            preferences[EDIT_WORKOUT_SHOW_GOAL] = prefs.showGoal
            preferences[EDIT_WORKOUT_SHOW_METHOD] = prefs.showMethod
        }
    }

    val isCompactViewFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[IS_COMPACT_VIEW] ?: false // Default to detailed view
    }

    suspend fun setCompactView(isCompact: Boolean) {
        dataStore.edit { preferences ->
            preferences[IS_COMPACT_VIEW] = isCompact
        }
    }

    val enabledPeriodMarkerTypesFlow: Flow<Set<String>> = dataStore.data.map { preferences ->
        preferences[ENABLED_PERIOD_MARKER_TYPES] ?: setOf(
            PeriodMarkerType.ALTITUDE.name,
            PeriodMarkerType.DISTANCE.name
        )
    }

    suspend fun setPeriodMarkerTypeEnabled(type: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[ENABLED_PERIOD_MARKER_TYPES] ?: setOf(
                PeriodMarkerType.ALTITUDE.name,
                PeriodMarkerType.DISTANCE.name
            )
            val updated = if (enabled) current + type else current - type
            preferences[ENABLED_PERIOD_MARKER_TYPES] = updated
        }
    }

    val enabledClusterMarkerTypesFlow: Flow<Set<String>> = dataStore.data.map { preferences ->
        preferences[ENABLED_CLUSTER_MARKER_TYPES] ?: setOf(
            ClusterMarkerType.START.name,
            ClusterMarkerType.END.name,
            ClusterMarkerType.DISTANCE.name,
            ClusterMarkerType.ALTITUDE_MIN.name,
            ClusterMarkerType.ALTITUDE_MAX.name
        )
    }

    suspend fun setClusterMarkerTypeEnabled(type: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[ENABLED_CLUSTER_MARKER_TYPES] ?: setOf(
                ClusterMarkerType.START.name,
                ClusterMarkerType.END.name,
                ClusterMarkerType.DISTANCE.name,
                ClusterMarkerType.ALTITUDE_MIN.name,
                ClusterMarkerType.ALTITUDE_MAX.name
            )
            val updated = if (enabled) current + type else current - type
            preferences[ENABLED_CLUSTER_MARKER_TYPES] = updated
        }
    }

    val enabledTrackTypesFlow: Flow<Set<String>> = dataStore.data.map { preferences ->
        preferences[ENABLED_TRACK_TYPES] ?: setOf(com.atrainingtracker.trainingtracker.ui.map.TrackType.BEST.name)
    }

    suspend fun setTrackTypeEnabled(type: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[ENABLED_TRACK_TYPES] ?: setOf(com.atrainingtracker.trainingtracker.ui.map.TrackType.BEST.name)
            val updated = if (enabled) current + type else current - type
            preferences[ENABLED_TRACK_TYPES] = updated
        }
    }

    /**
     * Persisted spatial overlay visibility and base-map style for the full-screen workout map
     * (`REQ-MAP-069.3`). Uses downgrade-safe enum resolution and sensible defaults when unset.
     */
    val workoutMapLayerConfigFlow: Flow<WorkoutMapLayerConfig> = dataStore.data.map { preferences ->
        val rawLayers = preferences[FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS]
        val enabledLayers = if (rawLayers == null) {
            WorkoutMapSpatialLayer.DEFAULT_ENABLED
        } else {
            rawLayers.mapNotNull { token -> safeEnumValueOfOrNull<WorkoutMapSpatialLayer>(token) }.toSet()
        }
        val baseMapType = preferences[FULLSCREEN_WORKOUT_MAP_BASE_TYPE]
            ?.let { token -> safeEnumValueOfOrNull<WorkoutBaseMapType>(token) }
        WorkoutMapLayerConfig(
            enabledLayers = enabledLayers,
            baseMapType = baseMapType
        )
    }

    /**
     * Toggles a single [WorkoutMapSpatialLayer] in the persisted full-screen workout map configuration (`REQ-MAP-069.3`).
     */
    suspend fun toggleWorkoutMapSpatialLayer(layer: WorkoutMapSpatialLayer) {
        dataStore.edit { preferences ->
            val current = preferences[FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS]
                ?.mapNotNull { token -> safeEnumValueOfOrNull<WorkoutMapSpatialLayer>(token) }
                ?.toSet()
                ?: WorkoutMapSpatialLayer.DEFAULT_ENABLED
            val updated = if (layer in current) current - layer else current + layer
            preferences[FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS] = updated.map { it.name }.toSet()
        }
    }

    /**
     * Explicitly enables or disables a single [WorkoutMapSpatialLayer] (`REQ-MAP-069.3`).
     */
    suspend fun setWorkoutMapSpatialLayerEnabled(layer: WorkoutMapSpatialLayer, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS]
                ?.mapNotNull { token -> safeEnumValueOfOrNull<WorkoutMapSpatialLayer>(token) }
                ?.toSet()
                ?: WorkoutMapSpatialLayer.DEFAULT_ENABLED
            val updated = if (enabled) current + layer else current - layer
            preferences[FULLSCREEN_WORKOUT_MAP_ENABLED_LAYERS] = updated.map { it.name }.toSet()
        }
    }

    /**
     * Persists the selected [WorkoutBaseMapType] for full-screen workout map mode (`REQ-MAP-069.3`).
     */
    suspend fun setWorkoutMapBaseType(baseMapType: WorkoutBaseMapType) {
        dataStore.edit { preferences ->
            preferences[FULLSCREEN_WORKOUT_MAP_BASE_TYPE] = baseMapType.name
        }
    }

    /**
     * Persisted toggle controlling visibility of pause location markers on Workout Detail inline
     * and fullscreen maps (`REQ-WKO-042.4`, `ATT-9895`). Defaults to `true`.
     */
    val showWorkoutMapPausesFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[WORKOUT_MAP_SHOW_PAUSES] ?: true
    }

    /**
     * Persists whether pause location markers are displayed on Workout Detail maps (`REQ-WKO-042.4`).
     */
    suspend fun setShowWorkoutMapPauses(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[WORKOUT_MAP_SHOW_PAUSES] = enabled
        }
    }

    /**
     * Persisted set of individually hidden [TelemetryChartKind]s in Workout Details `CHARTS`
     * (`REQ-PER-044.4`). Defaults to empty so all available charts are visible by default.
     */
    val hiddenTelemetryChartsFlow: Flow<Set<TelemetryChartKind>> = dataStore.data.map { preferences ->
        val raw = preferences[HIDDEN_TELEMETRY_CHARTS].orEmpty()
        raw.mapNotNull { token -> safeEnumValueOfOrNull<TelemetryChartKind>(token) }.toSet()
    }

    /**
     * Reactive set of enabled [TelemetryChartKind]s (`TelemetryChartKind.entries - hidden`).
     */
    val visibleTelemetryChartsFlow: Flow<Set<TelemetryChartKind>> = hiddenTelemetryChartsFlow.map { hidden ->
        TelemetryChartKind.entries.toSet() - hidden
    }

    /**
     * Persists individual chart visibility (`visible == true` clears from [HIDDEN_TELEMETRY_CHARTS];
     * `false` adds it). Unknown enum names from future builds are safely preserved or ignored cleanly.
     */
    suspend fun setTelemetryChartVisible(chartKind: TelemetryChartKind, visible: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[HIDDEN_TELEMETRY_CHARTS].orEmpty()
            val updated = if (visible) current - chartKind.name else current + chartKind.name
            preferences[HIDDEN_TELEMETRY_CHARTS] = updated
        }
    }

    /**
     * Persisted user-defined vertical order of [TelemetryChartKind]s in Workout Details `CHARTS`
     * (`REQ-REV-021.2`). Keyed by enum `.name` for upgrade safety and automatically appends newly
     * introduced future chart kinds in canonical default order. Included automatically in
     * `.attbackup` backups (`BackupManager` / `MigrationEngine` archive `filesDir/datastore`).
     */
    val telemetryChartOrderFlow: Flow<List<TelemetryChartKind>> = dataStore.data.map { preferences ->
        com.atrainingtracker.trainingtracker.ui.map.decodeTelemetryChartOrder(
            preferences[TELEMETRY_CHARTS_ORDER]
        )
    }

    /**
     * Persists a custom vertical ordering of [TelemetryChartKind]s (`REQ-REV-021.2`).
     */
    suspend fun setTelemetryChartOrder(order: List<TelemetryChartKind>) {
        dataStore.edit { preferences ->
            preferences[TELEMETRY_CHARTS_ORDER] =
                com.atrainingtracker.trainingtracker.ui.map.encodeTelemetryChartOrder(order)
        }
    }

    /**
     * Resets the telemetry chart ordering back to the canonical default (`REQ-REV-021.3`).
     */
    suspend fun resetTelemetryChartOrder() {
        dataStore.edit { preferences ->
            preferences.remove(TELEMETRY_CHARTS_ORDER)
        }
    }

    val workoutFilterCriteriaFlow: Flow<WorkoutFilterCriteria> = dataStore.data.map { preferences ->
        WorkoutFilterCriteria.fromJson(preferences[WORKOUT_FILTER_CRITERIA_JSON])
    }

    suspend fun setWorkoutFilterCriteria(criteria: WorkoutFilterCriteria) {
        dataStore.edit { preferences ->
            if (criteria.isEmpty) {
                preferences.remove(WORKOUT_FILTER_CRITERIA_JSON)
            } else {
                preferences[WORKOUT_FILTER_CRITERIA_JSON] = criteria.toJson()
            }
        }
    }

    fun clearWorkoutFilterCriteria() {
        appScope.launch {
            dataStore.edit { preferences ->
                preferences.remove(WORKOUT_FILTER_CRITERIA_JSON)
            }
        }
    }

    val routeFilterCriteriaFlow: Flow<RouteFilterCriteria> = dataStore.data.map { preferences ->
        RouteFilterCriteria.fromJson(preferences[ROUTE_FILTER_CRITERIA_JSON])
    }

    suspend fun setRouteFilterCriteria(criteria: RouteFilterCriteria) {
        dataStore.edit { preferences ->
            if (criteria.isEmpty) {
                preferences.remove(ROUTE_FILTER_CRITERIA_JSON)
            } else {
                preferences[ROUTE_FILTER_CRITERIA_JSON] = criteria.toJson()
            }
        }
    }

    fun clearRouteFilterCriteria() {
        appScope.launch {
            dataStore.edit { preferences ->
                preferences.remove(ROUTE_FILTER_CRITERIA_JSON)
            }
        }
    }

    val segmentFilterCriteriaFlow: Flow<SegmentFilterCriteria> = dataStore.data.map { preferences ->
        SegmentFilterCriteria.fromJson(preferences[SEGMENT_FILTER_CRITERIA_JSON])
    }

    suspend fun setSegmentFilterCriteria(criteria: SegmentFilterCriteria) {
        dataStore.edit { preferences ->
            if (criteria.isEmpty) {
                preferences.remove(SEGMENT_FILTER_CRITERIA_JSON)
            } else {
                preferences[SEGMENT_FILTER_CRITERIA_JSON] = criteria.toJson()
            }
        }
    }

    fun clearSegmentFilterCriteria() {
        appScope.launch {
            dataStore.edit { preferences ->
                preferences.remove(SEGMENT_FILTER_CRITERIA_JSON)
            }
        }
    }

    private val _clusterFilterResetEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /**
     * Emits whenever an external caller invokes [clearClusterFilterCriteria] (e.g., Drawer/Back exit),
     * even if [CLUSTER_FILTER_CRITERIA_JSON] was already absent in DataStore (`REQ-STB-057.5`, `REQ-UI-467.1`).
     */
    val clusterFilterResetEvents: SharedFlow<Unit> = _clusterFilterResetEvents.asSharedFlow()

    val clusterFilterCriteriaFlow: Flow<ClusterFilterCriteria> = dataStore.data.map { preferences ->
        ClusterFilterCriteria.fromJson(preferences[CLUSTER_FILTER_CRITERIA_JSON])
    }

    suspend fun setClusterFilterCriteria(criteria: ClusterFilterCriteria) {
        dataStore.edit { preferences ->
            if (criteria.isEmpty) {
                preferences.remove(CLUSTER_FILTER_CRITERIA_JSON)
            } else {
                preferences[CLUSTER_FILTER_CRITERIA_JSON] = criteria.toJson()
            }
        }
    }

    fun clearClusterFilterCriteria() {
        _clusterFilterResetEvents.tryEmit(Unit)
        appScope.launch {
            dataStore.edit { preferences ->
                preferences.remove(CLUSTER_FILTER_CRITERIA_JSON)
            }
        }
    }
}
