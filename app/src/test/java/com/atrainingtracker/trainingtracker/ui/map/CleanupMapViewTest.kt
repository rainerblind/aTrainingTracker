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

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.OnMapReadyCallback
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit & Robolectric verification tests for [CleanupMapView] and [MapViewTeardownCoordinator]
 * (`REQ-STB-028.1`, `TST-STB-028.1`, `ATT-9827`).
 */
// Linked test specs: TST-STB-028, TST-STB-028.1
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleanupMapViewTest {

    // Linked test specs: TST-STB-028.1
    @Test
    fun onDestroy_clearsMapSetsMapTypeNoneCallsLowMemorySuperDestroyAndRemoveAllViewsInOrder() {
        val coordinator = MapViewTeardownCoordinator()
        val mockMap = mockk<GoogleMap>(relaxed = true)
        val events = mutableListOf<String>()

        every { mockMap.clear() } answers { events.add("clear") }
        every { mockMap.mapType = GoogleMap.MAP_TYPE_NONE } answers { events.add("mapTypeNone") }

        var deliveredToCaller: GoogleMap? = null
        coordinator.onMapAsyncRequested(
            delegate = { wrapped -> wrapped.onMapReady(mockMap) },
            callback = OnMapReadyCallback { deliveredToCaller = it }
        )
        assertEquals(mockMap, deliveredToCaller)
        assertFalse(coordinator.isDestroyed)

        coordinator.onDestroy(
            onLowMemory = { events.add("onLowMemory") },
            superDestroy = { events.add("superDestroy") },
            removeAllViews = { events.add("removeAllViews") }
        )

        assertTrue(coordinator.isDestroyed)
        assertEquals(
            listOf("clear", "mapTypeNone", "onLowMemory", "superDestroy", "removeAllViews"),
            events
        )

        // Second onDestroy must be strictly idempotent (no double-destroy calls)
        coordinator.onDestroy(
            onLowMemory = { events.add("onLowMemory2") },
            superDestroy = { events.add("superDestroy2") },
            removeAllViews = { events.add("removeAllViews2") }
        )
        assertEquals(5, events.size)
    }

    // Linked test specs: TST-STB-028.1
    @Test
    fun lateGetMapAsyncCallbackAfterDestroy_clearsMapAndDropsCallerCallback() {
        val coordinator = MapViewTeardownCoordinator()
        val mockMap = mockk<GoogleMap>(relaxed = true)
        var capturedDelegateCallback: OnMapReadyCallback? = null
        var callerInvoked = false

        coordinator.onMapAsyncRequested(
            delegate = { wrapped -> capturedDelegateCallback = wrapped },
            callback = OnMapReadyCallback { callerInvoked = true }
        )

        // Destroy BEFORE Play Services delivers the GoogleMap instance
        coordinator.onDestroy(
            onLowMemory = {},
            superDestroy = {},
            removeAllViews = {}
        )

        // Late delivery from Play Services must clear the map and NOT invoke caller
        capturedDelegateCallback!!.onMapReady(mockMap)
        assertFalse("Late callback must be dropped after onDestroy", callerInvoked)
        verify(exactly = 1) { mockMap.clear() }
        verify(exactly = 1) { mockMap.mapType = GoogleMap.MAP_TYPE_NONE }

        // Subsequent getMapAsync call after destroy must not even delegate
        var delegatedAfterDestroy = false
        coordinator.onMapAsyncRequested(
            delegate = { delegatedAfterDestroy = true },
            callback = OnMapReadyCallback { callerInvoked = true }
        )
        assertFalse(delegatedAfterDestroy)
        assertFalse(callerInvoked)
    }

    // Linked test specs: TST-STB-028.1
    @Test
    fun onDestroy_isolatesExceptionsAcrossTeardownSteps() {
        val coordinator = MapViewTeardownCoordinator()
        val mockMap = mockk<GoogleMap>(relaxed = true)
        val events = mutableListOf<String>()

        every { mockMap.clear() } throws RuntimeException("binder dead")
        every { mockMap.mapType = GoogleMap.MAP_TYPE_NONE } answers { events.add("mapTypeNone") }

        coordinator.onMapAsyncRequested(
            delegate = { wrapped -> wrapped.onMapReady(mockMap) },
            callback = OnMapReadyCallback {}
        )

        coordinator.onDestroy(
            onLowMemory = {
                events.add("onLowMemory")
                error("low memory error")
            },
            superDestroy = { events.add("superDestroy") },
            removeAllViews = { events.add("removeAllViews") }
        )

        assertEquals(listOf("mapTypeNone", "onLowMemory", "superDestroy", "removeAllViews"), events)
    }

    // Linked test specs: TST-STB-028.1
    @Test
    fun cleanupMapView_preservesLiteModeOptionsAndMarksDestroyedOnOnDestroy() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val liteOptions = GoogleMapOptions().liteMode(true)
        assertEquals(true, liteOptions.liteMode)

        val mapView = CleanupMapView(context, liteOptions)
        assertFalse(mapView.teardownCoordinator.isDestroyed)
        mapView.onDestroy()
        assertTrue(mapView.teardownCoordinator.isDestroyed)
        // Double onDestroy is safe and idempotent on real CleanupMapView
        mapView.onDestroy()
        assertTrue(mapView.teardownCoordinator.isDestroyed)
    }

    @After
    fun tearDown() {
        GoogleMapsAvailabilityGuard.resetForTesting()
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun onStartGuarded_catchesGrapheneOsNpeAndMarksGoogleMapsUnavailable() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val reportedStages = mutableListOf<String>()
        GoogleMapsAvailabilityGuard.setReadyForTesting(true)
        GoogleMapsAvailabilityGuard.nonFatalReporter = { stage, _ -> reportedStages.add(stage) }

        val coordinator = MapViewTeardownCoordinator()
        coordinator.onStartGuarded(
            superStart = {
                throw NullPointerException("GmsCoreFileServerClientHooks.isInGmsCoreDeDataDirAndShouldCacheFds")
            }
        )

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(context))
        assertEquals(listOf("CleanupMapView.onStart"), reportedStages)
    }
}
