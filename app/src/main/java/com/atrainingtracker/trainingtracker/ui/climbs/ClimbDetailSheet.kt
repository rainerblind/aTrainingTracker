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

package com.atrainingtracker.trainingtracker.ui.climbs

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.ui.components.core.EntityDetailSheetScaffold
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds

private const val ZERO_AREA_BOUNDS_PAD_DEG = 0.001

/**
 * Computes tight LatLngBounds enclosing the climb path, with zero-area expansion fallback.
 */
fun calculateClimbBounds(climb: Climb): LatLngBounds? {
    val points = if (climb.pathPoints.isNotEmpty()) {
        climb.pathPoints.map { it.latLng }
    } else {
        listOf(climb.startLatLng, climb.endLatLng)
    }
    if (points.isEmpty()) return null
    val builder = LatLngBounds.builder()
    points.forEach { builder.include(it) }
    val bounds = builder.build()
    return if (bounds.northeast.latitude == bounds.southwest.latitude &&
        bounds.northeast.longitude == bounds.southwest.longitude
    ) {
        LatLngBounds(
            LatLng(
                bounds.southwest.latitude - ZERO_AREA_BOUNDS_PAD_DEG,
                bounds.southwest.longitude - ZERO_AREA_BOUNDS_PAD_DEG
            ),
            LatLng(
                bounds.northeast.latitude + ZERO_AREA_BOUNDS_PAD_DEG,
                bounds.northeast.longitude + ZERO_AREA_BOUNDS_PAD_DEG
            )
        )
    } else {
        bounds
    }
}

/**
 * Dedicated Climb Detail Bottom Sheet (REQ-UI-300 / REQ-UI-315 / REQ-UI-333 / ATT-3053).
 */
@Composable
fun ClimbDetailSheet(
    climb: Climb,
    modifier: Modifier = Modifier,
    routeIndex: Int? = null,
    totalRouteClimbs: Int? = null,
    bSportType: BSportType = BSportType.BIKE,
    onDismiss: () -> Unit
) {
    EntityDetailSheetScaffold(
        onDismiss = onDismiss,
        modifier = modifier
    ) {
        ClimbOnMapScreen(
            climb = climb,
            routeIndex = routeIndex,
            totalRouteClimbs = totalRouteClimbs,
            bSportType = bSportType,
            modifier = Modifier.fillMaxSize(),
            useStatusBarsPadding = false
        )
    }
}
