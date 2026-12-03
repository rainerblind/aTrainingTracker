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

import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Pure-JVM unit verification suite for [OfflineRouteCoverageChecker] (`REQ-MAP-074.1`,
 * `REQ-MAP-074.2`, `TST-MAP-077.1`, `TST-MAP-077.2`, `ATT-9863`).
 */
class OfflineRouteCoverageCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        OfflineMapTileIndexReader.clearCache()
        OfflineRouteCoverageChecker.clearCache()
    }

    @After
    fun tearDown() {
        OfflineMapTileIndexReader.clearCache()
        OfflineRouteCoverageChecker.clearCache()
    }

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

    @Test
    fun att9863_bayernBboxWithEmptyNeTiles_erz50AndErz49AreNotCoveredAndRecommendSachsenAndCzechia() {
        // Exact Pixel 10 bayern.map header bounding box from PO defect report (ATT-9863)
        val bayernBounds = OfflineMapBounds(47.16543, 8.875186, 50.66623, 13.94947)
        val munich = OfflineRouteGeoPoint(48.137154, 11.576124)
        val selb = OfflineRouteGeoPoint(50.1710, 12.1330)
        // Erz_50_Zum_Kapellenberg (Bad Brambach / Hohendorf / Fleißen) inside bayern.map bbox NE corner
        val erz50Route = listOf(
            OfflineRouteGeoPoint(50.2230, 12.3100), // Bad Brambach (Sachsen)
            OfflineRouteGeoPoint(50.2050, 12.3180), // Hohendorf (Sachsen)
            OfflineRouteGeoPoint(50.1930, 12.2990), // Bärendorf (Sachsen)
            OfflineRouteGeoPoint(50.2150, 12.3450)  // Fleißen / Plesná (Czech Republic)
        )

        val bayernFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = bayernBounds,
            fileVersion = 5,
            wayTags = listOf("natural=sea", "area=yes", "highway=secondary")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    munich to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(2))),
                    selb to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(2))),
                    // Official v5 sea-only background block in NE corner outside bayern.poly
                    erz50Route[0] to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0, 1)))
                )
            )
            .writeTo(File(tempFolder.root, "bayern.map"))

        val installedBayern = OfflineMapRepository.buildInstalledMapModel(bayernFile)
        assertTrue(
            "Sanity check: Erz_50 coordinates lie inside bayern.map's coarse header rectangle",
            erz50Route.all { installedBayern.boundingBox!!.contains(it.lat, it.lon) }
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = erz50Route,
            installedMaps = listOf(installedBayern)
        )

        assertEquals(OfflineRouteCoverageStatus.NOT_COVERED, result.status)
        assertEquals(0, result.coveragePercent)
        assertFalse("Erz_50 must NEVER be falsely marked FULLY_COVERED", result.isFullyCovered)
        assertTrue(result.needsDownload)
        val missingIds = result.missingRegions.map { it.id }
        assertEquals(listOf("de_sachsen", "eu_czech_republic"), missingIds)
        assertFalse("Thüringen must NOT be mis-recommended for Vogtland", "de_thueringen" in missingIds)
        assertFalse("Already installed Bayern must never be recommended", "de_bayern" in missingIds)

        // Crossing from Bavaria (Selb, populated) into Erz_50 (Bad Brambach, empty) -> PARTIALLY_COVERED
        val crossBorder = listOf(selb, OfflineRouteGeoPoint(50.2230, 12.3100))
        val partialResult = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = crossBorder,
            installedMaps = listOf(installedBayern)
        )
        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, partialResult.status)
        assertEquals(50, partialResult.coveragePercent)
        assertEquals(listOf("de_sachsen"), partialResult.missingRegions.map { it.id })
    }

    @Test
    fun att9863_badenWuerttembergBboxWithEmptyWesternTiles_alsaceAndBaselRecommendAccurateRegions() {
        val bwBounds = OfflineMapBounds(47.43, 7.41, 49.89, 10.61)
        val freiburg = OfflineRouteGeoPoint(47.9990, 7.8421)
        val strasbourg = OfflineRouteGeoPoint(48.5830, 7.7480)
        val basel = OfflineRouteGeoPoint(47.5590, 7.5890)

        val bwFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = bwBounds,
            fileVersion = 5,
            wayTags = listOf("natural=sea", "natural=nosea", "area=yes", "highway=primary")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    freiburg to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(3))),
                    strasbourg to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0, 2), listOf(1)))
                )
            )
            .writeTo(File(tempFolder.root, "baden-wuerttemberg.map"))

        val installedBw = OfflineMapRepository.buildInstalledMapModel(bwFile)
        val bwBox = installedBw.boundingBox!!
        assertTrue(bwBox.contains(strasbourg.lat, strasbourg.lon))
        assertTrue(bwBox.contains(basel.lat, basel.lon))

        // 1. Alsace route (Strasbourg inside BW header bbox, empty western tile) -> NOT_COVERED -> France — Alsace
        val alsaceOnly = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(strasbourg),
            installedMaps = listOf(installedBw)
        )
        assertEquals(OfflineRouteCoverageStatus.NOT_COVERED, alsaceOnly.status)
        assertEquals(listOf("eu_france_alsace"), alsaceOnly.missingRegions.map { it.id })

        // 2. Freiburg -> Strasbourg cross-border -> PARTIALLY_COVERED (50%) -> France — Alsace
        val crossRhine = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(freiburg, strasbourg),
            installedMaps = listOf(installedBw)
        )
        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, crossRhine.status)
        assertEquals(50, crossRhine.coveragePercent)
        assertEquals(listOf("eu_france_alsace"), crossRhine.missingRegions.map { it.id })

        // 3. Basel (inside BW & Alsace header bboxes) -> Switzerland, NOT Alsace
        val baselResult = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(basel),
            installedMaps = listOf(installedBw)
        )
        assertEquals(OfflineRouteCoverageStatus.NOT_COVERED, baselResult.status)
        assertEquals(listOf("eu_switzerland"), baselResult.missingRegions.map { it.id })
    }

    @Test
    fun att9863_lakeConstanceBregenz_recommendsAustriaNotSwitzerland() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        val bayern = installedFromCatalog("de_bayern")
        // Bregenz (Austria) lies outside BW/Bayern polygons when tile-index reports uncovered
        val bregenz = OfflineRouteGeoPoint(47.5030, 9.7470)

        val result = OfflineRouteCoverageChecker.evaluateCoverageInternal(
            routePoints = listOf(bregenz),
            installedMaps = listOf(bw, bayern),
            tileCoverageEvaluator = { _, pts -> BooleanArray(pts.size) { false } }
        )

        assertEquals(OfflineRouteCoverageStatus.NOT_COVERED, result.status)
        assertEquals(listOf("eu_austria"), result.missingRegions.map { it.id })
    }

    @Test
    fun att9863_genuineSparseRuralLakeAndMultiFileBorderCrossing_returnFullyCovered() {
        val bayernBounds = OfflineMapBounds(47.16543, 8.875186, 50.66623, 13.94947)
        val sachsenBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)

        val chiemseeLake = OfflineRouteGeoPoint(47.8800, 12.4500)
        val selbForest = OfflineRouteGeoPoint(50.1710, 12.1330)
        val badBrambach = OfflineRouteGeoPoint(50.2230, 12.3100)

        val bayernFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = bayernBounds,
            fileVersion = 5,
            wayTags = listOf("natural=water", "landuse=forest")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    chiemseeLake to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    selbForest to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(1)))
                )
            )
            .writeTo(File(tempFolder.root, "bayern_full.map"))

        val sachsenFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = sachsenBounds,
            fileVersion = 5,
            wayTags = listOf("highway=track")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    badBrambach to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                )
            )
            .writeTo(File(tempFolder.root, "sachsen.map"))

        val installedBayern = OfflineMapRepository.buildInstalledMapModel(bayernFile)
        val installedSachsen = OfflineMapRepository.buildInstalledMapModel(sachsenFile)

        // Multi-file border crossing (Chiemsee lake + Selb forest in Bayern + Bad Brambach in Sachsen)
        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(chiemseeLake, selbForest, badBrambach),
            installedMaps = listOf(installedBayern, installedSachsen)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.isFullyCovered)
        assertFalse(result.needsDownload)
        assertTrue(result.missingRegions.isEmpty())
    }

    @Test
    fun att9863_routeCoverageMemoizationCache_hitsAndInvalidatesOnClearOrMapChange() {
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        val path = listOf(
            PathPoint(0.0, LatLng(48.7758, 9.1829), 250.0),
            PathPoint(10_000.0, LatLng(48.5216, 9.0576), 340.0)
        )

        assertNull(
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 7L,
                path = path,
                installedMaps = listOf(bw)
            )
        )

        val evaluated = OfflineRouteCoverageChecker.evaluateRoutePathCached(
            routeId = 7L,
            path = path,
            installedMaps = listOf(bw)
        )
        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, evaluated.status)

        val cached = OfflineRouteCoverageChecker.getCachedRouteCoverage(
            routeId = 7L,
            path = path,
            installedMaps = listOf(bw)
        )
        assertNotNull(cached)
        assertEquals(evaluated, cached)

        // Different installed map set must miss cache
        assertNull(
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 7L,
                path = path,
                installedMaps = emptyList()
            )
        )

        // Clearing cache invalidates entry
        OfflineRouteCoverageChecker.clearCache()
        assertNull(
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 7L,
                path = path,
                installedMaps = listOf(bw)
            )
        )
    }
}
