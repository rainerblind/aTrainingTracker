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
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.OnMapReadyCallback

/**
 * Pure lifecycle coordinator for [CleanupMapView] (`REQ-STB-028.1`, `ATT-9827`).
 *
 * `maps-compose:8.6.0` invokes `MapView.onDestroy()` synchronously in `AndroidView.onRelease`
 * before its subcomposition `MapApplier.onClear()` runs `googleMap.clear()`, leaving detached
 * full and Lite-Mode `MapView` instances holding native polylines, tile caches, and Bitmaps
 * until Google Play Services releases them. Tracking the bound [GoogleMap] here guarantees
 * deterministic pre-destroy cleanup and drops late `getMapAsync` callbacks after destruction.
 */
internal class MapViewTeardownCoordinator {
    private var boundMap: GoogleMap? = null

    @Volatile
    var isDestroyed: Boolean = false
        private set

    fun onMapAsyncRequested(
        delegate: (OnMapReadyCallback) -> Unit,
        callback: OnMapReadyCallback,
        clearMap: (GoogleMap) -> Unit = ::clearGoogleMap
    ) {
        if (isDestroyed) return
        delegate(
            OnMapReadyCallback { googleMap ->
                if (isDestroyed) {
                    runCatching { clearMap(googleMap) }
                } else {
                    boundMap = googleMap
                    callback.onMapReady(googleMap)
                }
            }
        )
    }

    fun onDestroy(
        clearMap: (GoogleMap) -> Unit = ::clearGoogleMap,
        onLowMemory: () -> Unit,
        superDestroy: () -> Unit,
        removeAllViews: () -> Unit
    ) {
        if (isDestroyed) return
        isDestroyed = true
        val activeMap = boundMap
        boundMap = null
        if (activeMap != null) {
            runCatching { clearMap(activeMap) }
        }
        runCatching { onLowMemory() }
        runCatching { superDestroy() }
        runCatching { removeAllViews() }
    }

    /**
     * Defense-in-depth wrapper around `MapView.onStart()` (`REQ-STB-029.2`, `ATT-9880`), catching
     * GrapheneOS `gmscompat` or broken Play Services failures at the exact Crashlytics frame.
     */
    @Suppress("TooGenericExceptionCaught")
    fun onStartGuarded(
        superStart: () -> Unit,
        onFailure: (String, Throwable) -> Unit = GoogleMapsAvailabilityGuard::recordFailureAndMarkUnavailable
    ) {
        try {
            superStart()
        } catch (t: Throwable) {
            onFailure("CleanupMapView.onStart", t)
        }
    }

    companion object {
        fun clearGoogleMap(googleMap: GoogleMap) {
            runCatching { googleMap.clear() }
            runCatching { googleMap.mapType = GoogleMap.MAP_TYPE_NONE }
        }
    }
}

/**
 * [MapView] subclass wired into all Compose `GoogleMap(..., mapViewFactory = ::CleanupMapView)`
 * call sites (`REQ-STB-028.1`, `ATT-9827`). Preserves caller [GoogleMapOptions] (including
 * `liteMode(true)` per `REQ-MAP-068.4`) while deterministically clearing overlays and native
 * tile/bitmap backing stores prior to `super.onDestroy()`.
 */
class CleanupMapView(
    context: Context,
    options: GoogleMapOptions
) : MapView(context, options) {

    internal val teardownCoordinator = MapViewTeardownCoordinator()

    override fun getMapAsync(callback: OnMapReadyCallback) {
        teardownCoordinator.onMapAsyncRequested(
            delegate = { wrapped -> super.getMapAsync(wrapped) },
            callback = callback
        )
    }

    override fun onStart() {
        teardownCoordinator.onStartGuarded(superStart = { super.onStart() })
    }

    override fun onDestroy() {
        teardownCoordinator.onDestroy(
            onLowMemory = { super.onLowMemory() },
            superDestroy = { super.onDestroy() },
            removeAllViews = { removeAllViews() }
        )
    }
}
