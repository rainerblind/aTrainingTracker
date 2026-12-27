/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Direct behavioral unit tests for [ElevationProfileDrawHelpers.kt] covering
 * [precomputeClimbDrawData] and [buildClimbBadgePaintCache]
 * (REQ-UI-2793, REQ-UI-2823.4, TST-UI-2823.4).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ElevationProfileDrawHelpersTest {

    @Test
    @Tst("TST-UI-2823.4")
    fun testPrecomputeClimbDrawData_emptyAndMultiClimbSummitResolution() {
        assertTrue(precomputeClimbDrawData(emptyList()).isEmpty())

        val climbWithPeak = Climb(
            id = 10L,
            name = "Alpe",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.05,
            endLng = 11.05,
            distanceMeters = 1200.0,
            elevationGainMeters = 180.0,
            avgGradePercent = 9.0,
            maxGradePercent = 14.0,
            category = ClimbCategory.CAT_1,
            pathPoints = listOf(
                PathPoint(distance = 200.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
                PathPoint(distance = 900.0, latLng = LatLng(48.03, 11.03), altitude = 680.0),
                PathPoint(distance = 1400.0, latLng = LatLng(48.05, 11.05), altitude = 665.0)
            )
        )
        val climbNullAltitudes = Climb(
            id = 11L,
            name = "Unknown Alt",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.02,
            endLng = 11.02,
            distanceMeters = 500.0,
            elevationGainMeters = 40.0,
            avgGradePercent = 8.0,
            maxGradePercent = 10.0,
            category = ClimbCategory.UNCATEGORIZED,
            pathPoints = listOf(
                PathPoint(distance = 100.0, latLng = LatLng(48.0, 11.0), altitude = null),
                PathPoint(distance = 600.0, latLng = LatLng(48.02, 11.02), altitude = null)
            )
        )

        val result = precomputeClimbDrawData(listOf(climbWithPeak, climbNullAltitudes))
        assertEquals(2, result.size)

        val first = result[0]
        val (expectedBg1, expectedText1, _) = getClimbCategoryColors(ClimbCategory.CAT_1)
        assertEquals(ClimbCategory.CAT_1, first.category)
        assertEquals(900.0, first.summitDistance!!, 0.001)
        assertEquals(680.0, first.summitAltitude!!, 0.001)
        assertEquals(200.0, first.startDistance!!, 0.001)
        assertEquals(1400.0, first.endDistance!!, 0.001)
        assertEquals(expectedBg1, first.bgColor)
        assertEquals(expectedText1, first.textColor)

        val second = result[1]
        assertEquals(ClimbCategory.UNCATEGORIZED, second.category)
        assertEquals(100.0, second.summitDistance!!, 0.001)
        assertNull(second.summitAltitude)
        assertEquals(100.0, second.startDistance!!, 0.001)
        assertEquals(600.0, second.endDistance!!, 0.001)
    }

    @Test
    @Tst("TST-UI-2823.4")
    fun testBuildClimbBadgePaintCache_configuresPaintsForAllCategoriesAndDensity() {
        val density2x = Density(density = 2.0f, fontScale = 1.5f)
        val cache = buildClimbBadgePaintCache(density2x)

        assertEquals(ClimbCategory.entries.size, cache.size)
        for (category in ClimbCategory.entries) {
            val paints = cache[category]!!
            val (bgColor, textColor, _) = getClimbCategoryColors(category)

            assertEquals(textColor.toArgb(), paints.badgePaint.color)
            assertEquals(10f * 2.0f * 1.5f, paints.badgePaint.textSize, 0.01f)
            assertTrue(paints.badgePaint.isAntiAlias)
            assertTrue(paints.badgePaint.isFakeBoldText)
            assertEquals(Paint.Align.CENTER, paints.badgePaint.textAlign)

            assertEquals(bgColor.toArgb(), paints.bgPaint.color)
            assertEquals(Paint.Style.FILL, paints.bgPaint.style)
            assertTrue(paints.bgPaint.isAntiAlias)

            assertEquals(bgColor.toArgb(), paints.stemPaint.color)
            assertEquals(1.5f * 2.0f, paints.stemPaint.strokeWidth, 0.01f)
            assertTrue(paints.stemPaint.isAntiAlias)
        }
    }

    @Test
    @Tst("TST-UI-2823.4")
    fun testPrecomputeClimbDrawData_handlesEmptyPathPointsAndPeakEdgeCases() {
        val emptyPathClimb = Climb(
            id = 20L,
            name = "Empty Points Climb",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.01,
            distanceMeters = 500.0,
            elevationGainMeters = 50.0,
            avgGradePercent = 10.0,
            maxGradePercent = 12.0,
            category = ClimbCategory.CAT_2,
            pathPoints = emptyList()
        )
        val singlePointClimb = Climb(
            id = 21L,
            name = "Single Point Climb",
            startLat = 48.1,
            startLng = 11.1,
            endLat = 48.1,
            endLng = 11.1,
            distanceMeters = 0.0,
            elevationGainMeters = 0.0,
            avgGradePercent = 0.0,
            maxGradePercent = 0.0,
            category = ClimbCategory.HC,
            pathPoints = listOf(PathPoint(distance = 350.0, latLng = LatLng(48.1, 11.1), altitude = 920.0))
        )
        val mixedNullPeakClimb = Climb(
            id = 22L,
            name = "Mixed Null Climb",
            startLat = 48.2,
            startLng = 11.2,
            endLat = 48.3,
            endLng = 11.3,
            distanceMeters = 800.0,
            elevationGainMeters = 70.0,
            avgGradePercent = 8.5,
            maxGradePercent = 11.0,
            category = ClimbCategory.CAT_3,
            pathPoints = listOf(
                PathPoint(distance = 500.0, latLng = LatLng(48.2, 11.2), altitude = null),
                PathPoint(distance = 700.0, latLng = LatLng(48.25, 11.25), altitude = 640.0),
                PathPoint(distance = 1300.0, latLng = LatLng(48.3, 11.3), altitude = 610.0)
            )
        )

        val result = precomputeClimbDrawData(listOf(emptyPathClimb, singlePointClimb, mixedNullPeakClimb))
        assertEquals(3, result.size)

        val empty = result[0]
        val (expectedEmptyBg, expectedEmptyText, _) = getClimbCategoryColors(ClimbCategory.CAT_2)
        assertEquals(ClimbCategory.CAT_2, empty.category)
        assertNull(empty.summitDistance)
        assertNull(empty.summitAltitude)
        assertNull(empty.startDistance)
        assertNull(empty.endDistance)
        assertEquals(expectedEmptyBg, empty.bgColor)
        assertEquals(expectedEmptyText, empty.textColor)

        val single = result[1]
        assertEquals(350.0, single.summitDistance!!, 0.001)
        assertEquals(920.0, single.summitAltitude!!, 0.001)
        assertEquals(350.0, single.startDistance!!, 0.001)
        assertEquals(350.0, single.endDistance!!, 0.001)

        val mixed = result[2]
        assertEquals(700.0, mixed.summitDistance!!, 0.001)
        assertEquals(640.0, mixed.summitAltitude!!, 0.001)
        assertEquals(500.0, mixed.startDistance!!, 0.001)
        assertEquals(1300.0, mixed.endDistance!!, 0.001)
    }
}
