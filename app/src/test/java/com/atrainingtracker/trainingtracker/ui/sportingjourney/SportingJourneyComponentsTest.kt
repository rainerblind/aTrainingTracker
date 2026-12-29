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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Star
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit verification for Trophy Gallery 2-column grid geometry, exhaustive typed icon mapping,
 * and conditional gem gating (`REQ-SPT-005.2`, `REQ-SPT-005.3`, `REQ-SPT-005.4`, `TST-SPT-006.2`, `TST-SPT-008`).
 */
class SportingJourneyComponentsTest {

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_evenCountTwoColumns() {
        val badges = (1..8).map {
            SportingAchievement("id_$it", "", "Badge $it", "Sub $it", true, "Story $it", "Text $it")
        }

        assertEquals(2, TROPHY_GRID_COLUMNS)
        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(4, chunks.size)
        chunks.forEach { row ->
            assertEquals(2, row.size)
            assertEquals(0, TROPHY_GRID_COLUMNS - row.size)
        }
    }

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_oddFinalRowPadsWithOneSpacer() {
        val badges = (1..5).map {
            SportingAchievement("id_$it", "", "Badge $it", "Sub $it", true, "Story $it", "Text $it")
        }

        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(3, chunks.size)
        assertEquals(2, chunks[0].size)
        assertEquals(2, chunks[1].size)
        assertEquals(1, chunks[2].size)
        assertEquals(1, TROPHY_GRID_COLUMNS - chunks[2].size)
    }

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_singleItemPadsWithOneSpacer() {
        val badges = listOf(
            SportingAchievement("single", "", "Solo", "Sub", true, "Story", "Text")
        )

        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(1, chunks.size)
        assertEquals(1, chunks[0].size)
        assertEquals(1, TROPHY_GRID_COLUMNS - chunks[0].size)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testBadgeTypeIconMapping_exhaustiveDistinctAndZeroFallbackStars() {
        val resolvedIcons = SportingBadgeType.entries.map { badgeType ->
            val icon = resolveBadgeIcon(badgeType)
            assertNotEquals(
                "Badge $badgeType must use a dedicated icon, never generic fallback Star",
                Icons.Default.Star,
                icon
            )
            icon
        }
        assertEquals(
            "Every SportingBadgeType must resolve to a distinct Material vector icon",
            SportingBadgeType.entries.size,
            resolvedIcons.toSet().size
        )

        // Verify legacy string-ID bug fixes map cleanly to their dedicated icons
        assertEquals(SportingBadgeType.HUMAN_POWER_PLANT, SportingBadgeType.fromId("human_power_plant"))
        assertEquals(SportingBadgeType.HUMAN_POWER_PLANT, SportingBadgeType.fromId("human_powerplant"))
        assertEquals(Icons.Default.Bolt, resolveBadgeIcon(SportingBadgeType.HUMAN_POWER_PLANT))

        assertEquals(SportingBadgeType.HALF_WAY_WORLD, SportingBadgeType.fromId("half_way_world"))
        assertEquals(SportingBadgeType.HALF_WAY_WORLD, SportingBadgeType.fromId("halfway_world"))
        assertEquals(Icons.Default.Public, resolveBadgeIcon(SportingBadgeType.HALF_WAY_WORLD))
    }

    @Tst("TST-SPT-006")
    @Test
    fun testConditionalGemGating_suppressesCranksAndPowerWhenUnavailableOrRunning() {
        val fullGems = SportingHiddenGems(
            pedalRevolutions = 500_000L,
            cadenceTrackedRidesCount = 40,
            mechanicalKwh = 12.5,
            powerTrackedWorkoutsCount = 15
        )
        assertTrue(shouldShowCranksGem(fullGems, SportingSportFilter.ALL))
        assertTrue(shouldShowCranksGem(fullGems, SportingSportFilter.CYCLING))
        assertFalse(shouldShowCranksGem(fullGems, SportingSportFilter.RUNNING))
        assertTrue(shouldShowPowerGem(fullGems))

        val zeroSensorGems = SportingHiddenGems(
            pedalRevolutions = 0L,
            cadenceTrackedRidesCount = 0,
            mechanicalKwh = 0.0,
            powerTrackedWorkoutsCount = 0
        )
        assertFalse(shouldShowCranksGem(zeroSensorGems, SportingSportFilter.ALL))
        assertFalse(shouldShowPowerGem(zeroSensorGems))
    }

    @Tst("TST-SPT-005", "TST-SPT-006")
    @Test
    fun testSportingJourneyNavRouteContract() {
        assertEquals("sporting_journey", NavRoutes.SPORTING_JOURNEY)
        assertEquals("sporting_journey?pushed=true", NavRoutes.sportingJourney(pushed = true))
        assertEquals("sporting_journey", NavRoutes.sportingJourney(pushed = false))
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarMath_logRadiusFlatMapBearingZonesRingScalingAndMagneticSnap() {
        // Logarithmic radius scaling is strictly monotonic across orders of magnitude
        val (metricRings, metricMax) = SportingJourneyPolarRadarMath.computeRadarRingDistancesKm(
            maxDistanceKm = 12_287.0,
            isImperial = false
        )
        assertEquals(listOf(10.0, 100.0, 1_000.0, 10_000.0), metricRings)
        assertTrue(metricMax > 12_287.0)
        val r10 = SportingJourneyPolarRadarMath.calculateLogRadarFraction(10.0, metricMax)
        val r100 = SportingJourneyPolarRadarMath.calculateLogRadarFraction(100.0, metricMax)
        val r1k = SportingJourneyPolarRadarMath.calculateLogRadarFraction(1_000.0, metricMax)
        val r10k = SportingJourneyPolarRadarMath.calculateLogRadarFraction(10_000.0, metricMax)
        assertTrue("Log spacing must be strictly increasing: $r10 < $r100 < $r1k < $r10k", r10 < r100 && r100 < r1k && r1k < r10k)
        assertEquals("10k km", formatRingScaleLabel(10_000.0, isImperial = false, includeUnit = true))
        assertEquals("100", formatRingScaleLabel(100.0, isImperial = false, includeUnit = false))

        // Imperial ring scaling uses miles converted cleanly to km
        val (imperialRings, _) = SportingJourneyPolarRadarMath.computeRadarRingDistancesKm(
            maxDistanceKm = 50.0,
            isImperial = true
        )
        assertEquals(3, imperialRings.size) // 1, 10, 100 mi
        assertEquals("100 mi", formatRingScaleLabel(imperialRings.last(), isImperial = true, includeUnit = true))

        // Flat-map bearing matches world-map directions (Munich -> San Francisco = W/SW, Munich -> Tokyo = E/SE)
        val sfBearing = SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(48.135, 11.582, 37.775, -122.419)
        assertEquals(CompassSector.W, SportingJourneyPolarRadarMath.bearingToCompassSector(sfBearing))
        val tokyoBearing = SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(48.135, 11.582, 35.676, 139.650)
        assertEquals(CompassSector.E, SportingJourneyPolarRadarMath.bearingToCompassSector(tokyoBearing))
        val canaryBearing = SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(48.135, 11.582, 28.292, -16.629)
        assertEquals(CompassSector.SW, SportingJourneyPolarRadarMath.bearingToCompassSector(canaryBearing))

        // Non-finite coordinates return 0.0 immediately (never hang in longitude wrap loop)
        assertEquals(0.0, SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(Double.NaN, 11.5, 48.0, 11.5), 0.0)
        assertEquals(
            0.0,
            SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(48.0, Double.POSITIVE_INFINITY, 48.0, 11.5),
            0.0
        )
        assertEquals(
            0.0,
            SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(48.0, 11.5, 48.0, Double.NEGATIVE_INFINITY),
            0.0
        )

        // Zone classification & empty outer zone hiding
        assertEquals(FootprintDistanceZone.HOME_TURF, SportingJourneyPolarRadarMath.classifyFootprintZone(9.99))
        assertEquals(FootprintDistanceZone.REGION, SportingJourneyPolarRadarMath.classifyFootprintZone(10.0))
        assertEquals(FootprintDistanceZone.TRAVEL, SportingJourneyPolarRadarMath.classifyFootprintZone(250.0))
        assertEquals(FootprintDistanceZone.WORLDWIDE, SportingJourneyPolarRadarMath.classifyFootprintZone(1_000.0))
        assertEquals(
            listOf(FootprintDistanceZone.HOME_TURF, FootprintDistanceZone.REGION),
            SportingJourneyPolarRadarMath.resolveVisibleZones(
                mapOf(FootprintDistanceZone.HOME_TURF to 50, FootprintDistanceZone.REGION to 5)
            )
        )

        // Exact Hamilton apportionment sums to 100 across occupied zones
        val pcts = SportingJourneyPolarRadarMath.computeZonePercentages(
            mapOf(
                FootprintDistanceZone.HOME_TURF to 2_500,
                FootprintDistanceZone.REGION to 150,
                FootprintDistanceZone.TRAVEL to 25,
                FootprintDistanceZone.WORLDWIDE to 1
            )
        )
        assertEquals(100, pcts.values.sum())

        // Magnetic snap & stepper cycling
        val c1 = SportingFootprintCluster(1, 3, 500.0, 90.0, FootprintDistanceZone.TRAVEL, "East Trip", 11L)
        val c2 = SportingFootprintCluster(2, 20, 4.0, 0.0, FootprintDistanceZone.HOME_TURF, "Local Loop", 12L)
        val (c1x, c1y) = SportingJourneyPolarRadarMath.polarToCanvasPosition(500.0, 90.0, 1_080.0, 150f, 150f, 100f)
        val snapped = SportingJourneyPolarRadarMath.findNearestSnappedCluster(
            tapX = c1x + 10f,
            tapY = c1y - 8f,
            candidates = listOf(c1, c2),
            geometry = PolarRadarGeometry(
                centerX = 150f,
                centerY = 150f,
                outerRadiusPx = 100f,
                maxScaleKm = 1_080.0
            ),
            hitTolerancePx = 36f
        )
        assertEquals(c1.id, snapped?.id)
        assertEquals(1, computeSteppedClusterId(listOf(c1, c2), null, 1))
        assertEquals(2, computeSteppedClusterId(listOf(c1, c2), 1, 1))
        assertEquals(1, computeSteppedClusterId(listOf(c1, c2), 2, 1))
        assertEquals(2, computeSteppedClusterId(listOf(c1, c2), 1, -1))
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarSourceAndZoneFilterState_composesAndAvoidsDeadEnds() {
        val routeLocal = SportingFootprintCluster(
            id = 1,
            workoutCount = 200,
            distanceKm = 2.4,
            bearingDeg = 42.0,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "#bike2work direkt",
            latestWorkoutId = 10L,
            routeClusterId = 9L
        )
        val routeRegion = SportingFootprintCluster(
            id = 2,
            workoutCount = 40,
            distanceKm = 48.0,
            bearingDeg = 165.0,
            zone = FootprintDistanceZone.REGION,
            label = "Tegernsee Loop",
            latestWorkoutId = 20L,
            routeClusterId = 12L
        )
        val unlinkedTravel = SportingFootprintCluster(
            id = 3,
            workoutCount = 4,
            distanceKm = 285.0,
            bearingDeg = 195.0,
            zone = FootprintDistanceZone.TRAVEL,
            label = "Sella Ronda Epic",
            latestWorkoutId = 30L,
            routeClusterId = null
        )
        val all = listOf(routeLocal, routeRegion, unlinkedTravel)

        // Filter to Favorite Routes -> selects farthest route (routeRegion)
        val routesOnly = toggleRadarSourceFilter(all, RadarFilterState(), FootprintClusterSource.ROUTE_CLUSTER)
        assertEquals(FootprintClusterSource.ROUTE_CLUSTER, routesOnly.activeSource)
        assertEquals(null, routesOnly.activeZone)
        assertEquals(2, routesOnly.selectedClusterId)

        // Compose with HOME_TURF zone -> narrows strictly to routeLocal
        val routesHome = toggleRadarZoneFilter(all, routesOnly, FootprintDistanceZone.HOME_TURF)
        assertEquals(FootprintClusterSource.ROUTE_CLUSTER, routesHome.activeSource)
        assertEquals(FootprintDistanceZone.HOME_TURF, routesHome.activeZone)
        assertEquals(1, routesHome.selectedClusterId)

        // Switch source to UNLINKED while HOME_TURF (which has 0 unlinked) is active -> clears incompatible zone
        val unlinkedResolved = toggleRadarSourceFilter(all, routesHome, FootprintClusterSource.UNLINKED)
        assertEquals(FootprintClusterSource.UNLINKED, unlinkedResolved.activeSource)
        assertEquals(null, unlinkedResolved.activeZone)
        assertEquals(3, unlinkedResolved.selectedClusterId)

        // Tapping UNLINKED again clears source filter back to All
        val cleared = toggleRadarSourceFilter(all, unlinkedResolved, FootprintClusterSource.UNLINKED)
        assertEquals(null, cleared.activeSource)
        assertEquals(null, cleared.activeZone)
        assertEquals(null, cleared.selectedClusterId)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarBubbleZOrder_activeBubblesAlwaysDrawAboveDimmedColocatedBubbles() {
        val activeLargeRoute = SportingFootprintCluster(
            id = 1,
            workoutCount = 629,
            distanceKm = 2.4,
            bearingDeg = 42.0,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "#bike2work direkt",
            latestWorkoutId = 10L,
            routeClusterId = 9L
        )
        val activeSmallRoute = SportingFootprintCluster(
            id = 2,
            workoutCount = 24,
            distanceKm = 22.0,
            bearingDeg = 80.0,
            zone = FootprintDistanceZone.REGION,
            label = "Isar Valley Classic",
            latestWorkoutId = 20L,
            routeClusterId = 15L
        )
        val dimmedSmallUnlinked = SportingFootprintCluster(
            id = 3,
            workoutCount = 14,
            distanceKm = 2.4,
            bearingDeg = 42.0,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "Westpark Gravel Explore",
            latestWorkoutId = 30L,
            routeClusterId = null
        )
        val dimmedHugeUnlinked = SportingFootprintCluster(
            id = 4,
            workoutCount = 900,
            distanceKm = 2.4,
            bearingDeg = 42.0,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "Legacy Unlinked",
            latestWorkoutId = 40L,
            routeClusterId = null
        )
        val input = listOf(activeSmallRoute, dimmedSmallUnlinked, activeLargeRoute, dimmedHugeUnlinked)

        // With Favorite Routes active: ALL dimmed unlinked bubbles render FIRST (back), active routes LAST (front)
        val routesOrder = sortRadarBubblesBackToFront(input, null, FootprintClusterSource.ROUTE_CLUSTER)
        assertEquals(listOf(4, 3, 1, 2), routesOrder.map { it.id })

        // With Unlinked active: ALL dimmed route bubbles render FIRST (back), active unlinked LAST (front)
        val unlinkedOrder = sortRadarBubblesBackToFront(input, null, FootprintClusterSource.UNLINKED)
        assertEquals(listOf(1, 2, 4, 3), unlinkedOrder.map { it.id })

        // With Region zone active: dimmed HOME_TURF bubbles render behind active REGION route
        val regionOrder = sortRadarBubblesBackToFront(input, FootprintDistanceZone.REGION, null)
        assertEquals(listOf(4, 1, 3, 2), regionOrder.map { it.id })

        // With no filter active: pure workoutCount descending so smaller bubbles remain visible above larger ones
        val unfilteredOrder = sortRadarBubblesBackToFront(input, null, null)
        assertEquals(listOf(4, 1, 2, 3), unfilteredOrder.map { it.id })
    }
}
