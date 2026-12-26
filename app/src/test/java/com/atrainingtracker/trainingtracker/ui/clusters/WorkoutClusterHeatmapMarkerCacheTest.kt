/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit verification for bounded per-type [ClusterMarkerType] [BitmapDescriptor] caching and
 * Google Maps SDK readiness gating shared by `WorkoutClusterHeatmapScreen` and `ClusterOnMapSheet`
 * (`REQ-STB-057.1`, `TST-STB-057.1`, `ATT-10274`).
 */
class WorkoutClusterHeatmapMarkerCacheTest {

    private val mockContext = mockk<Context>(relaxed = true)

    private fun buildMemberMarkers(workoutCount: Int): List<ClusterPeakMarker> = buildList {
        for (i in 1..workoutCount) {
            val id = i.toLong()
            val lat = 48.0 + i * 0.001
            val lng = 11.5 + i * 0.001
            add(ClusterPeakMarker(id, LatLng(lat, lng), R.drawable.control_start, "Start", ClusterMarkerType.START))
            add(ClusterPeakMarker(id, LatLng(lat, lng), R.drawable.control_stop, "End", ClusterMarkerType.END))
            add(ClusterPeakMarker(id, LatLng(lat, lng), R.drawable.ic_distance, "Apex", ClusterMarkerType.DISTANCE))
            add(
                ClusterPeakMarker(
                    id, LatLng(lat, lng), R.drawable.ic_altitude_min, "MinAlt", ClusterMarkerType.ALTITUDE_MIN
                )
            )
            add(
                ClusterPeakMarker(
                    id, LatLng(lat, lng), R.drawable.ic_altitude_max, "MaxAlt", ClusterMarkerType.ALTITUDE_MAX
                )
            )
        }
    }

    @Tst("TST-STB-057.1")
    @Test
    fun resolveClusterMarkerDescriptors_whenNotReady_invokesProviderZeroTimesAndCachesNothing() {
        var providerCalls = 0
        val descriptors = resolveClusterMarkerDescriptors(
            context = mockContext,
            enabledMarkerTypes = ClusterMarkerType.entries.toSet(),
            isGoogleMapsReady = false,
            descriptorProvider = { _, _, _, _ ->
                providerCalls++
                mockk<BitmapDescriptor>()
            }
        )

        assertEquals("Must not invoke createSensorMarker while Maps SDK is not READY", 0, providerCalls)
        assertTrue("Descriptor map must be empty while Maps SDK is unready", descriptors.isEmpty())

        val markers = buildClusterMemberLocationMarkers(
            memberMarkers = buildMemberMarkers(workoutCount = 10),
            enabledMarkerTypes = ClusterMarkerType.entries.toSet(),
            descriptorsByType = descriptors
        )
        assertEquals(50, markers.size)
        assertTrue(markers.all { it.iconDescriptor == null })
    }

    @Tst("TST-STB-057.1")
    @Test
    fun buildClusterMemberLocationMarkers_with50Workouts_cachesAtMost5DescriptorsAndSharesInstances() {
        val memberMarkers = buildMemberMarkers(workoutCount = 50)
        assertEquals(250, memberMarkers.size)

        var providerCalls = 0
        val descriptors = resolveClusterMarkerDescriptors(
            context = mockContext,
            enabledMarkerTypes = ClusterMarkerType.entries.toSet(),
            isGoogleMapsReady = true,
            descriptorProvider = { _, _, _, _ ->
                providerCalls++
                mockk<BitmapDescriptor>()
            }
        )

        assertEquals("Must create exactly 1 BitmapDescriptor per ClusterMarkerType (<= 5)", 5, providerCalls)

        var clickedWorkoutId: Long? = null
        val locationMarkers = buildClusterMemberLocationMarkers(
            memberMarkers = memberMarkers,
            enabledMarkerTypes = ClusterMarkerType.entries.toSet(),
            descriptorsByType = descriptors,
            onSelectWorkout = { clickedWorkoutId = it }
        )

        assertEquals(250, locationMarkers.size)
        assertEquals("Building 250 member markers must not invoke provider again", 5, providerCalls)

        // All 50 markers of each ClusterMarkerType share the exact same BitmapDescriptor instance
        for (type in ClusterMarkerType.entries) {
            val expectedDescriptor = descriptors[type]
            assertNotNull(expectedDescriptor)
            val matching = memberMarkers.zip(locationMarkers).filter { it.first.markerType == type }
            assertEquals(50, matching.size)
            matching.forEach { (_, locMarker) ->
                assertSame(expectedDescriptor, locMarker.iconDescriptor)
            }
        }

        // Click callback routes workoutId cleanly
        assertTrue(locationMarkers.first().onClick())
        assertEquals(1L, clickedWorkoutId)
    }

    @Tst("TST-STB-057.1")
    @Test
    fun resolveClusterMarkerDescriptors_subsetAndWarmingUpToReadyTransition_behavesCorrectly() {
        val enabledSubset = setOf(ClusterMarkerType.START, ClusterMarkerType.ALTITUDE_MAX)
        var providerCalls = 0
        val provider: (Context, Int, Color, Color) -> BitmapDescriptor? = { _, _, _, _ ->
            providerCalls++
            mockk()
        }

        val warmingDescriptors = resolveClusterMarkerDescriptors(
            context = mockContext,
            enabledMarkerTypes = enabledSubset,
            isGoogleMapsReady = false,
            descriptorProvider = provider
        )
        assertEquals(0, providerCalls)
        assertNull(warmingDescriptors[ClusterMarkerType.START])

        val readyDescriptors = resolveClusterMarkerDescriptors(
            context = mockContext,
            enabledMarkerTypes = enabledSubset,
            isGoogleMapsReady = true,
            descriptorProvider = provider
        )
        assertEquals(2, providerCalls)
        assertNotNull(readyDescriptors[ClusterMarkerType.START])
        assertNotNull(readyDescriptors[ClusterMarkerType.ALTITUDE_MAX])
        assertNull(readyDescriptors[ClusterMarkerType.END])

        val markers = buildClusterMemberLocationMarkers(
            memberMarkers = buildMemberMarkers(workoutCount = 10),
            enabledMarkerTypes = enabledSubset,
            descriptorsByType = readyDescriptors
        )
        assertEquals(20, markers.size)
        assertTrue(markers.all { it.iconDescriptor != null })
    }
}
