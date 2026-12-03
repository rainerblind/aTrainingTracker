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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MapType

/**
 * Toggleable spatial overlay layers available in the full-screen workout map mode (`REQ-MAP-069.3`).
 */
enum class WorkoutMapSpatialLayer {
    PRIMARY_TRACK,
    SEGMENTS,
    ROUTES,
    MARKERS,
    CLIMBS,
    LAP_HIGHLIGHTS,
    PHOTOS;

    companion object {
        /**
         * Sensible default spatial overlays for fresh installations or unconfigured preferences
         * (`REQ-MAP-069.3`, `REQ-MAP-079.1`).
         * Excludes [CLIMBS] by default (mirroring [GeneralMapLayer.DEFAULT_ENABLED]) to prevent visual clutter
         * until explicitly toggled on by the athlete; includes [PHOTOS] so geotagged or interpolated
         * workout photo thumbnail markers appear in full-screen workout map mode out of the box.
         */
        @JvmField
        val DEFAULT_ENABLED: Set<WorkoutMapSpatialLayer> = setOf(
            PRIMARY_TRACK,
            SEGMENTS,
            ROUTES,
            MARKERS,
            LAP_HIGHLIGHTS,
            PHOTOS
        )
    }
}

/**
 * Mutually exclusive base-map tile styles available in the full-screen workout map mode (`REQ-MAP-069.3`).
 */
enum class WorkoutBaseMapType(val mapType: MapType) {
    NORMAL(MapType.NORMAL),
    TERRAIN(MapType.TERRAIN),
    SATELLITE(MapType.SATELLITE),
    HYBRID(MapType.HYBRID);

    companion object {
        val DEFAULT: WorkoutBaseMapType = TERRAIN

        /**
         * Returns the theme-appropriate default base-map style when no explicit user override is
         * persisted (`REQ-MAP-021`, `REQ-MAP-069.3`): [NORMAL] (with `DarkMapStyle`) in dark/AMOLED
         * mode to prevent bright daytime glare, and [TERRAIN] in light mode.
         */
        fun defaultForTheme(isDark: Boolean): WorkoutBaseMapType =
            if (isDark) NORMAL else TERRAIN
    }
}

/**
 * Persisted configuration for full-screen workout map spatial overlays and base-map type (`REQ-MAP-069.3`).
 *
 * When [baseMapType] is `null` (unset), [effectiveBaseMapType] follows the active theme default
 * ([WorkoutBaseMapType.defaultForTheme]). Once the athlete explicitly selects a base map type,
 * that explicit choice takes precedence in both light and dark modes.
 */
data class WorkoutMapLayerConfig(
    val enabledLayers: Set<WorkoutMapSpatialLayer> = WorkoutMapSpatialLayer.DEFAULT_ENABLED,
    val baseMapType: WorkoutBaseMapType? = null
) {
    /**
     * Resolves the active [WorkoutBaseMapType] respecting explicit persisted selections and
     * falling back to the theme-appropriate default when [baseMapType] is unset (`REQ-MAP-021`).
     */
    fun effectiveBaseMapType(isDark: Boolean): WorkoutBaseMapType =
        baseMapType ?: WorkoutBaseMapType.defaultForTheme(isDark)

    /**
     * Returns true when any spatial layer, base-map type, or technical track differs from defaults,
     * used to highlight the floating Layers action button (`REQ-MAP-069.3`).
     */
    fun hasCustomOverrides(
        enabledTrackTypes: Set<TrackType> = setOf(TrackType.BEST),
        showTechnicalTracks: Boolean = false,
        isDark: Boolean = false
    ): Boolean {
        val hasExtraTechnicalTracks = showTechnicalTracks && enabledTrackTypes.any { it != TrackType.BEST }
        val effectiveBase = effectiveBaseMapType(isDark)
        return enabledLayers != WorkoutMapSpatialLayer.DEFAULT_ENABLED ||
            effectiveBase != WorkoutBaseMapType.defaultForTheme(isDark) ||
            hasExtraTechnicalTracks
    }
}

/**
 * Deterministic resolved layer payload rendered inside full-screen workout map mode (`REQ-MAP-069.3`).
 */
data class ResolvedFullscreenWorkoutMapContent(
    val tracks: List<MapTrack>,
    val segments: List<MapSegment>,
    val routes: List<MapRoute>,
    val markers: List<LocationMarker>,
    val knownLocations: List<KnownLocationItem>,
    val climbs: List<Climb>,
    val lapHighlight: List<LatLng>
)

/**
 * Resolves the optional technical track sources (`GPS`, `FUSED`, `ATT_FUSED`) available for
 * toggling in the full-screen workout map layers sheet (`REQ-MAP-069.3`).
 *
 * Excludes the always-visible recorded/primary track (`TrackType.BEST`, or the first available
 * fallback track when `BEST` is absent) and returns empty when [showTechnicalTracks] is false.
 */
fun resolveOptionalTechnicalTrackTypes(
    availableTrackTypes: Set<TrackType>,
    showTechnicalTracks: Boolean
): List<TrackType> {
    if (!showTechnicalTracks) return emptyList()
    val primaryFallback = if (TrackType.BEST in availableTrackTypes) {
        TrackType.BEST
    } else {
        TrackType.entries.firstOrNull { it in availableTrackTypes }
    }
    return TrackType.entries.filter { type ->
        type != TrackType.BEST && type != primaryFallback && type in availableTrackTypes
    }
}

/**
 * Pure, unit-testable resolver matching Workout Details' spatial overlays (`REQ-MAP-069.3`):
 * - Always renders the recorded/primary workout track (`TrackType.BEST`, or the first available track).
 * - Adds enabled optional technical track sources (`GPS`, `FUSED`, `ATT_FUSED`) when [showTechnicalTracks] is true.
 * - Automatically renders Workout Details overlays (`segments`, `routes`, `markers` + lap start/end markers, `lapHighlight`),
 *   keeping `knownLocations` and `climbs` empty to match `TrackOnMapScreen` 1:1.
 */
fun resolveFullscreenWorkoutMapContent(
    tracks: List<MapTrack>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    lapSegment: List<LatLng>,
    lapStartMarkerTitle: String,
    lapEndMarkerTitle: String,
    enabledTrackTypes: Set<TrackType>,
    showTechnicalTracks: Boolean
): ResolvedFullscreenWorkoutMapContent {
    val primaryTrack = tracks.find { it.type == TrackType.BEST } ?: tracks.firstOrNull()
    val resolvedTracks = buildList {
        if (primaryTrack != null) {
            add(primaryTrack)
        }
        if (showTechnicalTracks) {
            tracks.forEach { track ->
                val alreadyIncluded = primaryTrack != null && track === primaryTrack
                if (!alreadyIncluded && track.type != TrackType.BEST && track.type in enabledTrackTypes) {
                    add(track)
                }
            }
        }
    }

    val showLapHighlight = lapSegment.isNotEmpty()
    val resolvedLapHighlight = if (showLapHighlight) lapSegment else emptyList()

    val resolvedMarkers = buildList {
        // Legacy ic_place photo pins are superseded by toggleable framed photo thumbnail markers
        // in Full-Screen Workout map mode (REQ-MAP-079.1 / ATT-9905).
        addAll(markers.filterNot { it.isPhotoPin })
        if (showLapHighlight) {
            lapSegment.firstOrNull()?.let { startPoint ->
                add(
                    LocationMarker(
                        position = startPoint,
                        iconResId = R.drawable.control_start,
                        title = lapStartMarkerTitle
                    )
                )
            }
            lapSegment.lastOrNull()?.let { endPoint ->
                add(
                    LocationMarker(
                        position = endPoint,
                        iconResId = R.drawable.control_stop,
                        title = lapEndMarkerTitle
                    )
                )
            }
        }
    }

    return ResolvedFullscreenWorkoutMapContent(
        tracks = resolvedTracks,
        segments = segments,
        routes = routes,
        markers = resolvedMarkers,
        knownLocations = emptyList(),
        climbs = emptyList(),
        lapHighlight = resolvedLapHighlight
    )
}
