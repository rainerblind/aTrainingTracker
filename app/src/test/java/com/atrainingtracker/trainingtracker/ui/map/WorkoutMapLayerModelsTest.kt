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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MapType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Direct behavioral unit test suite for `WorkoutMapLayerModels.kt` covering
 * [WorkoutMapSpatialLayer], [WorkoutBaseMapType], [WorkoutMapLayerConfig],
 * [resolveOptionalTechnicalTrackTypes], and [resolveFullscreenWorkoutMapContent]
 * (`REQ-MAP-069.3`, `REQ-MAP-079.1`, `REQ-UI-2824.4`).
 */
class WorkoutMapLayerModelsTest {

    private fun samplePath(latOffset: Double = 0.0): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.10 + latOffset, 11.50), 500.0),
        PathPoint(250.0, LatLng(48.11 + latOffset, 11.51), 520.0)
    )

    @Test
    @Tst("TST-UI-2824.4")
    fun testWorkoutMapSpatialLayerAndBaseMapTypeDefaults() {
        assertEquals(
            setOf(
                WorkoutMapSpatialLayer.PRIMARY_TRACK,
                WorkoutMapSpatialLayer.SEGMENTS,
                WorkoutMapSpatialLayer.ROUTES,
                WorkoutMapSpatialLayer.MARKERS,
                WorkoutMapSpatialLayer.LAP_HIGHLIGHTS,
                WorkoutMapSpatialLayer.PHOTOS
            ),
            WorkoutMapSpatialLayer.DEFAULT_ENABLED
        )
        assertFalse("CLIMBS must be disabled by default", WorkoutMapSpatialLayer.CLIMBS in WorkoutMapSpatialLayer.DEFAULT_ENABLED)

        assertEquals(WorkoutBaseMapType.TERRAIN, WorkoutBaseMapType.DEFAULT)
        assertEquals(WorkoutBaseMapType.TERRAIN, WorkoutBaseMapType.defaultForTheme(isDark = false))
        assertEquals(WorkoutBaseMapType.NORMAL, WorkoutBaseMapType.defaultForTheme(isDark = true))

        assertEquals(MapType.NORMAL, WorkoutBaseMapType.NORMAL.mapType)
        assertEquals(MapType.TERRAIN, WorkoutBaseMapType.TERRAIN.mapType)
        assertEquals(MapType.SATELLITE, WorkoutBaseMapType.SATELLITE.mapType)
        assertEquals(MapType.HYBRID, WorkoutBaseMapType.HYBRID.mapType)
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testWorkoutMapLayerConfig_effectiveBaseMapAndCustomOverrides() {
        val defaultCfg = WorkoutMapLayerConfig()
        assertEquals(WorkoutBaseMapType.TERRAIN, defaultCfg.effectiveBaseMapType(isDark = false))
        assertEquals(WorkoutBaseMapType.NORMAL, defaultCfg.effectiveBaseMapType(isDark = true))
        assertFalse(defaultCfg.hasCustomOverrides(isDark = false))
        assertFalse(defaultCfg.hasCustomOverrides(isDark = true))

        // Extra technical tracks only count as custom override when showTechnicalTracks == true
        assertFalse(
            defaultCfg.hasCustomOverrides(
                enabledTrackTypes = setOf(TrackType.BEST, TrackType.GPS),
                showTechnicalTracks = false,
                isDark = false
            )
        )
        assertTrue(
            defaultCfg.hasCustomOverrides(
                enabledTrackTypes = setOf(TrackType.BEST, TrackType.GPS),
                showTechnicalTracks = true,
                isDark = false
            )
        )

        // Explicit baseMapType matching theme default is NOT a custom override; differing one IS
        val explicitNormal = WorkoutMapLayerConfig(baseMapType = WorkoutBaseMapType.NORMAL)
        assertTrue(explicitNormal.hasCustomOverrides(isDark = false))
        assertFalse(explicitNormal.hasCustomOverrides(isDark = true))

        val climbsEnabled = WorkoutMapLayerConfig(
            enabledLayers = WorkoutMapSpatialLayer.DEFAULT_ENABLED + WorkoutMapSpatialLayer.CLIMBS
        )
        assertTrue(climbsEnabled.hasCustomOverrides(isDark = false))
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testResolveOptionalTechnicalTrackTypes_handlesVisibilityAndFallbackPrimary() {
        assertTrue(
            resolveOptionalTechnicalTrackTypes(
                availableTrackTypes = setOf(TrackType.BEST, TrackType.GPS, TrackType.FUSED),
                showTechnicalTracks = false
            ).isEmpty()
        )
        assertEquals(
            listOf(TrackType.GPS, TrackType.ATT_FUSED),
            resolveOptionalTechnicalTrackTypes(
                availableTrackTypes = setOf(TrackType.BEST, TrackType.GPS, TrackType.ATT_FUSED),
                showTechnicalTracks = true
            )
        )
        // Without BEST, first available TrackType entry becomes primary fallback and is excluded
        assertEquals(
            listOf(TrackType.FUSED, TrackType.ATT_FUSED),
            resolveOptionalTechnicalTrackTypes(
                availableTrackTypes = setOf(TrackType.GPS, TrackType.FUSED, TrackType.ATT_FUSED),
                showTechnicalTracks = true
            )
        )
        assertTrue(
            resolveOptionalTechnicalTrackTypes(
                availableTrackTypes = emptySet(),
                showTechnicalTracks = true
            ).isEmpty()
        )
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testResolveFullscreenWorkoutMapContent_filtersPhotoPinsResolvesTracksAndAppendsLapMarkers() {
        val bestTrack = MapTrack(1L, TrackType.BEST, BSportType.BIKE, samplePath(0.0))
        val gpsTrack = MapTrack(2L, TrackType.GPS, BSportType.BIKE, samplePath(0.01))
        val fusedTrack = MapTrack(3L, TrackType.FUSED, BSportType.BIKE, samplePath(0.02))

        val normalMarker = LocationMarker(LatLng(48.10, 11.50), R.drawable.ic_altitude_max, "Peak")
        val legacyPhotoPin = LocationMarker(LatLng(48.105, 11.505), R.drawable.ic_place, "Photo", isPhotoPin = true)
        val lapSegment = listOf(LatLng(48.101, 11.501), LatLng(48.109, 11.509))

        // With showTechnicalTracks = true and GPS enabled, BEST + GPS are included (FUSED excluded)
        val resolvedWithLap = resolveFullscreenWorkoutMapContent(
            tracks = listOf(gpsTrack, bestTrack, fusedTrack),
            segments = emptyList(),
            routes = emptyList(),
            markers = listOf(normalMarker, legacyPhotoPin),
            lapSegment = lapSegment,
            lapStartMarkerTitle = "Lap Start",
            lapEndMarkerTitle = "Lap End",
            enabledTrackTypes = setOf(TrackType.BEST, TrackType.GPS),
            showTechnicalTracks = true
        )
        assertEquals(2, resolvedWithLap.tracks.size)
        assertSame(bestTrack, resolvedWithLap.tracks[0])
        assertSame(gpsTrack, resolvedWithLap.tracks[1])
        assertTrue(resolvedWithLap.knownLocations.isEmpty())
        assertTrue(resolvedWithLap.climbs.isEmpty())
        assertEquals(lapSegment, resolvedWithLap.lapHighlight)

        // Legacy photo pins are stripped; Peak + Lap Start + Lap End remain
        assertEquals(3, resolvedWithLap.markers.size)
        assertEquals("Peak", resolvedWithLap.markers[0].title)
        assertEquals("Lap Start", resolvedWithLap.markers[1].title)
        assertEquals(R.drawable.control_start, resolvedWithLap.markers[1].iconResId)
        assertEquals("Lap End", resolvedWithLap.markers[2].title)
        assertEquals(R.drawable.control_stop, resolvedWithLap.markers[2].iconResId)

        // When showTechnicalTracks = false and lapSegment is empty, only primary track & non-photo markers remain
        val resolvedFallback = resolveFullscreenWorkoutMapContent(
            tracks = listOf(gpsTrack, fusedTrack),
            segments = emptyList(),
            routes = emptyList(),
            markers = listOf(normalMarker, legacyPhotoPin),
            lapSegment = emptyList(),
            lapStartMarkerTitle = "Lap Start",
            lapEndMarkerTitle = "Lap End",
            enabledTrackTypes = setOf(TrackType.GPS, TrackType.FUSED),
            showTechnicalTracks = false
        )
        assertEquals(listOf(gpsTrack), resolvedFallback.tracks)
        assertTrue(resolvedFallback.lapHighlight.isEmpty())
        assertEquals(listOf(normalMarker), resolvedFallback.markers)
    }
}
