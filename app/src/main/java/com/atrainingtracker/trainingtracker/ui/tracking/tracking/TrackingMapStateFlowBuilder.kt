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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.os.Build
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.ui.map.IncrementalLiveTrackSegmentOverlapTracker
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.SegmentDashingCache
import com.atrainingtracker.trainingtracker.ui.map.SegmentOverlapMatcher
import com.atrainingtracker.trainingtracker.ui.map.toMapRoute
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * 3-mode gating tuple for [TrackingMapStateFlowBuilder] (`REQ-STB-028.4`, `ATT-9827`):
 * - `!isUiActive || (!showMap && !showElevationProfile)`: 0 upstream flows active.
 * - `isUiActive && !showMap && showElevationProfile`: active navigated route only (preserves
 *   `SensorGridScreen` `TrackingElevationProfileSection` with 0 segments & 0 1-Hz telemetry).
 * - `isUiActive && showMap`: full map pipeline (segments with O(1) bounds, routes, 1-Hz telemetry).
 */
internal data class MapPipelineGate(
    val showMap: Boolean,
    val showElevationProfile: Boolean,
    val isUiActive: Boolean
)

/**
 * Bundled upstream dependencies for [TrackingMapStateFlowBuilder.buildMapStateFlow].
 */
internal data class TrackingMapStateSources(
    val viewInfoFlow: Flow<TrackingViewInfo?>,
    val isUiActiveFlow: StateFlow<Boolean>,
    val liveSegmentsRepository: LiveSegmentsRepository,
    val activeLiveSegmentsFlow: Flow<List<LiveSegment>>,
    val routesRepository: RoutesRepository,
    val banalServiceRepository: BANALServiceRepository,
    val startMarkerTitleProvider: () -> String,
    val currentStateProvider: () -> TrackingMapState,
    val defaultDispatcher: CoroutineDispatcher? = if (Build.VERSION.SDK_INT == 0) null else Dispatchers.Default
)

/**
 * Extracted map-state flow builder for [TrackingViewModel] keeping `TrackingViewModel.kt <= 1,500`
 * LoC (`REQ-STB-028.4`, `REQ-TRK-079.3`, `REQ-MAP-051.1`, `REQ-MAP-052.1`, `REQ-UI-319`, `ATT-9827`).
 */
internal object TrackingMapStateFlowBuilder {

    private const val MIN_TRACK_POINTS_FOR_OVERLAP = 2

    private data class StaticMapLayerData(
        val mapSegments: List<MapSegment>,
        val routeOverlappingSegmentIds: Set<Long>,
        val activeLiveSegmentIds: Set<Long>,
        val mapRoutes: List<MapRoute>
    )

    private data class LiveTelemetryTuple(
        val currentTrack: List<LatLng>,
        val bSportType: BSportType,
        val userSpeed: Float,
        val userBearing: Float
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun buildMapStateFlow(sources: TrackingMapStateSources): Flow<TrackingMapState> {
        val gateFlow = combine(sources.viewInfoFlow, sources.isUiActiveFlow) { viewInfo, isUiActive ->
            MapPipelineGate(
                showMap = viewInfo?.showMap ?: false,
                showElevationProfile = viewInfo?.showElevationProfile ?: false,
                isUiActive = isUiActive
            )
        }.distinctUntilChanged()

        return gateFlow.flatMapLatest { gate ->
            when {
                !gate.isUiActive -> flowOf(
                    sources.currentStateProvider().copy(
                        showMap = gate.showMap,
                        mapSegments = emptyList(),
                        mapRoutes = emptyList(),
                        activeLiveSegmentIds = emptySet(),
                        mapMarkers = emptyList()
                    )
                )
                !gate.showMap && !gate.showElevationProfile -> flowOf(TrackingMapState(showMap = false))
                !gate.showMap && gate.showElevationProfile -> buildActiveRouteOnlyFlow(sources.routesRepository)
                else -> buildFullMapPipeline(sources)
            }
        }
    }

    private fun buildActiveRouteOnlyFlow(routesRepository: RoutesRepository): Flow<TrackingMapState> =
        combine(
            routesRepository.allRoutes,
            routesRepository.activeNavigatedRouteId
        ) { allRoutes, activeNavigatedRouteId ->
            val activeRoute = activeNavigatedRouteId?.let { targetId ->
                allRoutes
                    .firstOrNull { it.summary.id == targetId }
                    ?.toMapRoute(isActiveNavigation = true)
            }
            TrackingMapState(
                showMap = false,
                mapRoutes = listOfNotNull(activeRoute)
            )
        }.distinctUntilChanged()

    private fun buildFullMapPipeline(sources: TrackingMapStateSources): Flow<TrackingMapState> {
        val staticMapLayerFlow = buildStaticMapLayerFlow(
            liveSegmentsRepository = sources.liveSegmentsRepository,
            activeLiveSegmentsFlow = sources.activeLiveSegmentsFlow,
            routesRepository = sources.routesRepository
        )
        val liveTelemetryFlow = buildLiveTelemetryFlow(sources.banalServiceRepository)
        val liveTrackOverlapTracker = IncrementalLiveTrackSegmentOverlapTracker()
        val segmentDashingCache = SegmentDashingCache()

        val pipeline = combine(staticMapLayerFlow, liveTelemetryFlow) { staticLayers, liveTelemetry ->
            val currentTrack = liveTelemetry.currentTrack
            val liveOverlappingIds = if (currentTrack.size >= MIN_TRACK_POINTS_FOR_OVERLAP) {
                liveTrackOverlapTracker.updateAndGetOverlappingIds(staticLayers.mapSegments, currentTrack)
            } else {
                emptySet()
            }
            val dashedIds = if (liveOverlappingIds.isEmpty()) {
                staticLayers.routeOverlappingSegmentIds
            } else {
                staticLayers.routeOverlappingSegmentIds + liveOverlappingIds
            }
            val resolvedSegments = segmentDashingCache.resolve(staticLayers.mapSegments, dashedIds)
            val markerList = if (currentTrack.isNotEmpty()) {
                listOf(
                    LocationMarker(
                        position = currentTrack.first(),
                        iconResId = R.drawable.start_logo_map,
                        title = sources.startMarkerTitleProvider()
                    )
                )
            } else {
                emptyList()
            }

            TrackingMapState(
                showMap = true,
                zoomFocus = MapZoomFocus.FOLLOW_ME,
                userSpeed = liveTelemetry.userSpeed,
                userBearing = liveTelemetry.userBearing,
                bSportType = liveTelemetry.bSportType,
                currentTrack = currentTrack,
                mapSegments = resolvedSegments,
                mapRoutes = staticLayers.mapRoutes,
                activeLiveSegmentIds = staticLayers.activeLiveSegmentIds,
                mapMarkers = markerList
            )
        }
        return sources.defaultDispatcher?.let { pipeline.flowOn(it) } ?: pipeline
    }

    private fun buildStaticMapLayerFlow(
        liveSegmentsRepository: LiveSegmentsRepository,
        activeLiveSegmentsFlow: Flow<List<LiveSegment>>,
        routesRepository: RoutesRepository
    ): Flow<StaticMapLayerData> {
        val staticMapSegmentsFlow = liveSegmentsRepository.liveSegments
            .map { list -> list.map { it.staticData } }
            .distinctUntilChanged()
            .map { staticList ->
                staticList.map { staticData ->
                    MapSegment(
                        stravaId = staticData.summary.stravaId,
                        name = staticData.summary.name,
                        bSportType = staticData.summary.bSportType,
                        path = staticData.path,
                        minLat = staticData.summary.minLat,
                        minLng = staticData.summary.minLng,
                        maxLat = staticData.summary.maxLat,
                        maxLng = staticData.summary.maxLng,
                        latLngs = staticData.latLngs
                    )
                }
            }

        val activeLiveSegmentIdsFlow = activeLiveSegmentsFlow
            .map { list -> list.map { it.staticData.summary.stravaId }.toSet() }
            .distinctUntilChanged()

        val mapRoutesFlow = combine(
            routesRepository.allRoutes,
            routesRepository.activeNavigatedRouteId
        ) { allRoutes, activeNavigatedRouteId ->
            allRoutes.map { it.toMapRoute(isActiveNavigation = (it.summary.id == activeNavigatedRouteId)) }
        }.distinctUntilChanged()

        return combine(
            staticMapSegmentsFlow,
            activeLiveSegmentIdsFlow,
            mapRoutesFlow
        ) { mapSegments, activeIds, mapRoutes ->
            val routeOverlappingIds = SegmentOverlapMatcher.findOverlappingSegmentIds(
                segments = mapSegments,
                underlyingPolylines = mapRoutes.map { it.latLngs }
            )
            StaticMapLayerData(
                mapSegments = mapSegments,
                routeOverlappingSegmentIds = routeOverlappingIds,
                activeLiveSegmentIds = activeIds,
                mapRoutes = mapRoutes
            )
        }
    }

    private fun buildLiveTelemetryFlow(banalServiceRepository: BANALServiceRepository): Flow<LiveTelemetryTuple> =
        combine(
            banalServiceRepository.currentTrack,
            banalServiceRepository.bSportType,
            banalServiceRepository.currentSpeed,
            banalServiceRepository.currentBearing
        ) { currentTrack, bSportType, speed, bearing ->
            LiveTelemetryTuple(
                currentTrack = currentTrack,
                bSportType = bSportType,
                userSpeed = speed?.toFloat() ?: 0f,
                userBearing = bearing?.toFloat() ?: 0f
            )
        }
}
