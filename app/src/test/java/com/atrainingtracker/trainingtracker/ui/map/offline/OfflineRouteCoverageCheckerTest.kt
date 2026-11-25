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

package com.atrainingtracker.trainingtracker.ui.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit verification suite for [OfflineRouteCoverageChecker] (`REQ-MAP-074.1`,
 * `REQ-MAP-074.2`, `TST-MAP-077.1`, `TST-MAP-077.2`).
 */
class OfflineRouteCoverageCheckerTest {

    private fun installedFromCatalog(regionId: String): InstalledOfflineMap {
        val region = OfflineMapCatalog.findById(regionId)
            ?: error("Unknown catalog region: $regionId")
        return InstalledOfflineMap(
            fileName = region.fileName,
            absolutePath = "/maps/${region.fileName}",
            displayName = region.displayName,
            catalogRegionId = region.id,
            fileSizeBytes = region.approxSizeBytes,
            creationDateMs = 1_750_000_000_000L,
            boundingBox = region.boundingBox
        )
    }

    @Test
    fun fullyCoveredWithinSingleInstalledMap_returns100PercentAndNoMissingRegions() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        // Stuttgart -> Tübingen -> Freiburg (100% inside Baden-Württemberg)
        val route = listOf(
            OfflineRouteGeoPoint(48.7758, 9.1829),
            OfflineRouteGeoPoint(48.5216, 9.0576),
            OfflineRouteGeoPoint(48.2500, 8.4000),
            OfflineRouteGeoPoint(47.9990, 7.8421)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = route,
            installedMaps = listOf(bw)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.isFullyCovered)
        assertFalse(result.needsDownload)
        assertTrue(result.missingRegions.isEmpty())
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun fullyCoveredAcrossUnionOfTwoAdjacentInstalledMaps_returns100Percent() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        val alsace = installedFromCatalog("eu_france_alsace")
        // Freiburg (BW) -> Breisach (border) -> Colmar (Alsace)
        val crossBorderRoute = listOf(
            OfflineRouteGeoPoint(47.9990, 7.8421),
            OfflineRouteGeoPoint(48.0300, 7.5800),
            OfflineRouteGeoPoint(48.0550, 7.4500),
            OfflineRouteGeoPoint(48.0793, 7.3585)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = crossBorderRoute,
            installedMaps = listOf(bw, alsace)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.missingRegions.isEmpty())
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun partialBorderCrossingBlackForestToAlsace_detectsMissingAlsaceRegion() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        // Freiburg (inside BW) -> Colmar (Alsace, outside BW lon < 7.51)
        val crossBorderRoute = listOf(
            OfflineRouteGeoPoint(47.9990, 7.8421),
            OfflineRouteGeoPoint(48.0150, 7.7000),
            OfflineRouteGeoPoint(48.0300, 7.5800),
            OfflineRouteGeoPoint(48.0550, 7.4500),
            OfflineRouteGeoPoint(48.0793, 7.3585)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = crossBorderRoute,
            installedMaps = listOf(bw)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(60, result.coveragePercent)
        assertTrue(result.needsDownload)
        assertFalse(result.isFullyCovered)
        assertEquals(listOf("eu_france_alsace"), result.missingRegions.map { it.id })
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun partialBorderCrossingBavariaToTyrol_detectsMissingAustriaRegion() {
        val bayern = installedFromCatalog("de_bayern")
        // Garmisch (Bayern) -> Innsbruck -> Brenner (Austria, lat < 47.27)
        val alpineRoute = listOf(
            OfflineRouteGeoPoint(47.4917, 11.0955),
            OfflineRouteGeoPoint(47.3500, 11.2000),
            OfflineRouteGeoPoint(47.2692, 11.4041),
            OfflineRouteGeoPoint(47.0033, 11.5050)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = alpineRoute,
            installedMaps = listOf(bayern)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(50, result.coveragePercent)
        assertEquals(listOf("eu_austria"), result.missingRegions.map { it.id })
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun multiRegionGap_usesGreedySetCoverAndExcludesAlreadyInstalledRegion() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        // Route crossing Baden-Württemberg -> Switzerland -> Italy North-East (Dolomites)
        val transAlpRoute = listOf(
            OfflineRouteGeoPoint(48.1000, 8.8000), // BW
            OfflineRouteGeoPoint(46.8000, 9.0000), // Switzerland (west of Italy Nord-Est minLon 9.20)
            OfflineRouteGeoPoint(46.5000, 8.3000), // Switzerland
            OfflineRouteGeoPoint(46.5405, 12.1357), // Cortina d'Ampezzo (Italy North-East)
            OfflineRouteGeoPoint(46.0000, 11.9000)  // Dolomites (Italy North-East)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = transAlpRoute,
            installedMaps = listOf(bw)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(20, result.coveragePercent)
        val missingIds = result.missingRegions.map { it.id }.toSet()
        assertTrue("Expected Switzerland in $missingIds", "eu_switzerland" in missingIds)
        assertTrue("Expected Italy North-East in $missingIds", "eu_italy_nord_est" in missingIds)
        assertFalse("Already installed BW must never be recommended", "de_baden_wuerttemberg" in missingIds)
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun noMapsInstalled_returnsNoMapsInstalledAndMatchesCatalogRegion() {
        val monacoRoute = listOf(
            OfflineRouteGeoPoint(43.7330, 7.4160),
            OfflineRouteGeoPoint(43.7400, 7.4280)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = monacoRoute,
            installedMaps = emptyList()
        )

        assertEquals(OfflineRouteCoverageStatus.NO_MAPS_INSTALLED, result.status)
        assertEquals(0, result.coveragePercent)
        assertTrue(result.needsDownload)
        assertEquals(listOf("eu_monaco"), result.missingRegions.map { it.id })
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun installedMapElsewhere_returnsNotCoveredAndRecommendsTargetRegion() {
        val monaco = installedFromCatalog("eu_monaco")
        val munichRoute = listOf(
            OfflineRouteGeoPoint(48.1351, 11.5820),
            OfflineRouteGeoPoint(48.0000, 11.3500)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = munichRoute,
            installedMaps = listOf(monaco)
        )

        assertEquals(OfflineRouteCoverageStatus.NOT_COVERED, result.status)
        assertEquals(0, result.coveragePercent)
        assertTrue(result.needsDownload)
        assertEquals(listOf("de_bayern"), result.missingRegions.map { it.id })
    }

    @Test
    fun uncataloguedCoordinates_setsHasUnmatchedGapWithEmptyMissingRegions() {
        val antarcticaRoute = listOf(
            OfflineRouteGeoPoint(-77.8419, 166.6863),
            OfflineRouteGeoPoint(-77.9000, 166.7500)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = antarcticaRoute,
            installedMaps = emptyList()
        )

        assertEquals(OfflineRouteCoverageStatus.NO_MAPS_INSTALLED, result.status)
        assertTrue(result.needsDownload)
        assertTrue(result.missingRegions.isEmpty())
        assertTrue(result.hasUnmatchedGap)
    }

    @Test
    fun longDenseRouteWithSingleBorderExcursion_extremaPreservationCatchesGapAndClampsPercent() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        val denseRoute = MutableList(5_000) { idx ->
            val fraction = idx / 4_999.0
            // 4,999 points comfortably inside BW
            OfflineRouteGeoPoint(48.0 + fraction * 0.5, 8.2 + fraction * 0.5)
        }
        // Single excursion across Rhine into Alsace at index 3,333
        denseRoute[3_333] = OfflineRouteGeoPoint(48.0793, 7.3585)

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = denseRoute,
            installedMaps = listOf(bw)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertTrue(
            "Partial coverage must clamp below 100% (was ${result.coveragePercent})",
            result.coveragePercent in 1..99
        )
        assertEquals(listOf("eu_france_alsace"), result.missingRegions.map { it.id })
    }

    @Test
    fun summaryBoundsFallbackWithoutPolyline_evaluatesGridAndDetectsMissingRegion() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        // Bounding box straddling BW (east) and Alsace (west)
        val bounds = OfflineMapBounds(minLat = 47.95, minLon = 7.30, maxLat = 48.15, maxLon = 7.90)

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = emptyList(),
            routeBounds = bounds,
            installedMaps = listOf(bw)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(9, result.totalSampledPoints)
        assertEquals(listOf("eu_france_alsace"), result.missingRegions.map { it.id })
    }

    @Test
    fun emptyOrNullIslandRoute_returnsUnknownWithoutFalseWarning() {
        val nullIslandOnly = listOf(
            OfflineRouteGeoPoint(0.0, 0.0),
            OfflineRouteGeoPoint(Double.NaN, 8.0),
            OfflineRouteGeoPoint(95.0, 10.0)
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = nullIslandOnly,
            installedMaps = emptyList()
        )

        assertEquals(OfflineRouteCoverageStatus.UNKNOWN, result.status)
        assertFalse(result.needsDownload)
        assertFalse(result.isFullyCovered)
        assertTrue(result.missingRegions.isEmpty())
    }

    @Test
    fun shouldEvaluateCoverage_enforcesZeroNaggingForOnlineGoogleMode() {
        assertFalse(
            "Online Google Maps user must never be nagged",
            OfflineRouteCoverageChecker.shouldEvaluateCoverage(
                baseSource = MapBaseSource.GOOGLE,
                isNetworkAvailable = true
            )
        )
        assertTrue(
            "Offline device must check coverage even if Google Maps was previously selected",
            OfflineRouteCoverageChecker.shouldEvaluateCoverage(
                baseSource = MapBaseSource.GOOGLE,
                isNetworkAvailable = false
            )
        )
        assertTrue(
            "OFFLINE_OSM user must check coverage while on Wi-Fi before leaving",
            OfflineRouteCoverageChecker.shouldEvaluateCoverage(
                baseSource = MapBaseSource.OFFLINE_OSM,
                isNetworkAvailable = true
            )
        )
        assertTrue(
            "OFFLINE_OSM user offline must check coverage",
            OfflineRouteCoverageChecker.shouldEvaluateCoverage(
                baseSource = MapBaseSource.OFFLINE_OSM,
                isNetworkAvailable = false
            )
        )
    }
}
