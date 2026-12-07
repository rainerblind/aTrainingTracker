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

import com.atrainingtracker.trainingtracker.testing.Tst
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
        // Header-bounds fallback (no backing .map file on disk): 2/4 = 50% inside bayern bbox;
        // Innsbruck & Brenner (lat < 47.27) are uncovered and recommend eu_austria.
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
            wayTags = listOf("route=ferry", "landuse=forest", "highway=track")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    chiemseeLake to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    selbForest to OfflineMapTileIndexReaderTest.SyntheticBlockContent.maskedWays(
                        listOf(
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(1), 0xFFFF),
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(2), 0xFFDF)
                        )
                    )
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

    @Tst("TST-MAP-077.1")
    @Test
    fun att10169_erz44AschbergKraslice_clippedZ16WayBitmasksAndForestBleedOver_reportsPartiallyCovered() {
        // Reproduces Pixel 10 setup: baden-wuerttemberg + bayern + sachsen installed; czech-republic missing.
        // Coverage is determined strictly by Mapsforge 16-bit z16 wayTileBitmask (zero polygon veto):
        // German z16 cells carry highway=track while Czech z16 cells on shared z14 border tiles are blank
        // or carry only landuse=forest + power=minor_line bleed-over (navigableMask == 0x0000).
        val bw = installedFromCatalog("de_baden_wuerttemberg")
        val bayernBounds = OfflineMapBounds(47.16543, 8.875186, 50.66623, 13.94947)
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
                    OfflineRouteGeoPoint(48.137154, 11.576124) to
                        OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(2))),
                    // Official v5 sea-only block in Bayern's NE header overhang over Erzgebirge
                    OfflineRouteGeoPoint(50.3669, 12.4686) to
                        OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0, 1)))
                )
            )
            .writeTo(File(tempFolder.root, "bayern.map"))
        val bayern = OfflineMapRepository.buildInstalledMapModel(bayernFile)
        val sachsenBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)

        val klingenthalDe = OfflineRouteGeoPoint(50.3669, 12.4686) // z14 (8759, 5530)
        val aschbergDe = OfflineRouteGeoPoint(50.3910, 12.5010)    // z14 (8760, 5528)
        // Shared z14 border tile (8761, 5528): German NW corner (0,0 -> 0x8000) has highway, Tri Skalky CZ (1,3 -> 0x0004) blank
        val triSkalkyCz = OfflineRouteGeoPoint(50.3890, 12.5120)   // z14 (8761, 5528), z16 sub=(1,3) bit=0x0004
        // Shared z14 border tile (8761, 5529): German NW corner (0,0 -> 0x8000) has highway, Bublava CZ (0,3 -> 0x0008) blank
        val bublavaCz = OfflineRouteGeoPoint(50.3739, 12.5031)     // z14 (8761, 5529), z16 sub=(0,3) bit=0x0008
        // Bleed-over z14 tile (8761, 5533): landuse=forest + power=minor_line ONLY (navigableMask == 0x0000)
        val krasliceCz = OfflineRouteGeoPoint(50.3292, 12.5086)    // z14 (8761, 5533)

        val sachsenFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = sachsenBounds,
            fileVersion = 5,
            wayTags = listOf("highway=track", "landuse=forest", "power=minor_line")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    klingenthalDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    aschbergDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    triSkalkyCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.maskedWays(
                        listOf(
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(0), 0x8000),
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(1), 0xFFFF)
                        )
                    ),
                    bublavaCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.maskedWays(
                        listOf(
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(0), 0x8000),
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(1), 0xFFFF)
                        )
                    ),
                    krasliceCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.maskedWays(
                        listOf(
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(1), 0xFFFF),
                            OfflineMapTileIndexReaderTest.SyntheticWay(listOf(2), 0xFFFF)
                        )
                    )
                )
            )
            .writeTo(File(tempFolder.root, "sachsen.map"))

        val erz44Route = listOf(klingenthalDe, aschbergDe, triSkalkyCz, bublavaCz, krasliceCz)

        val rawTileVerdicts = OfflineMapTileIndexReader.evaluatePointsCovered(sachsenFile, erz44Route)
        assertNotNull(rawTileVerdicts)
        assertEquals(listOf(true, true, false, false, false), rawTileVerdicts!!.toList())

        val installedSachsen = OfflineMapRepository.buildInstalledMapModel(sachsenFile)
        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = erz44Route,
            installedMaps = listOf(bw, bayern, installedSachsen)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(40, result.coveragePercent)
        assertEquals(2, result.coveredPointCount)
        assertEquals(5, result.totalSampledPoints)
        assertFalse(result.isFullyCovered)
        assertTrue(result.needsDownload)
        assertEquals(listOf("eu_czech_republic"), result.missingRegions.map { it.id })
        assertFalse(result.hasUnmatchedGap)
    }

    @Test
    fun att10040_erz44AschbergKraslice_bothSachsenAndCzechiaInstalled_returnsFullyCovered() {
        val sachsenBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)
        val czechBounds = OfflineMapBounds(48.55, 12.09, 51.06, 18.86)
        val klingenthalDe = OfflineRouteGeoPoint(50.3669, 12.4686)
        val aschbergDe = OfflineRouteGeoPoint(50.3910, 12.5010)
        val triSkalkyCz = OfflineRouteGeoPoint(50.3890, 12.5120)
        val bublavaCz = OfflineRouteGeoPoint(50.3739, 12.5031)
        val krasliceCz = OfflineRouteGeoPoint(50.3292, 12.5086)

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
                    klingenthalDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    aschbergDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                )
            )
            .writeTo(File(tempFolder.root, "sachsen.map"))

        val czechFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = czechBounds,
            fileVersion = 5,
            wayTags = listOf("highway=track")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    triSkalkyCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    bublavaCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    krasliceCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                )
            )
            .writeTo(File(tempFolder.root, "czech-republic.map"))

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(klingenthalDe, aschbergDe, triSkalkyCz, bublavaCz, krasliceCz),
            installedMaps = listOf(
                OfflineMapRepository.buildInstalledMapModel(sachsenFile),
                OfflineMapRepository.buildInstalledMapModel(czechFile)
            )
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.isFullyCovered)
        assertTrue(result.missingRegions.isEmpty())
    }

    @Test
    fun att10040_customSafCrossBorderMap_preservesFullTileIndexCoverageAcrossBorders() {
        val customBounds = OfflineMapBounds(50.00, 12.00, 50.80, 13.50)
        val klingenthalDe = OfflineRouteGeoPoint(50.3669, 12.4686)
        val bublavaCz = OfflineRouteGeoPoint(50.3739, 12.5031)
        val krasliceCz = OfflineRouteGeoPoint(50.3292, 12.5086)

        val customFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = customBounds,
            fileVersion = 5,
            wayTags = listOf("highway=secondary")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    klingenthalDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    bublavaCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                    krasliceCz to OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                )
            )
            .writeTo(File(tempFolder.root, "custom_erzgebirge_openandromaps.map"))

        val installedCustom = OfflineMapRepository.buildInstalledMapModel(customFile)
        assertNull("Custom SAF pack must not match a catalog region", installedCustom.catalogRegionId)

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(klingenthalDe, bublavaCz, krasliceCz),
            installedMaps = listOf(installedCustom)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.isFullyCovered)
        assertTrue(result.missingRegions.isEmpty())
    }

    @Test
    fun att10040_parentFullCountryPack_coversGermanySubRegionsWhileRejectingUninstalledForeignNeighbor() {
        val germanyPack = OfflineMapRegion(
            id = "eu_germany",
            displayName = "Germany",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany.map",
            fileName = "germany.map",
            approxSizeMb = 2500,
            boundingBox = OfflineMapBounds(47.27, 5.87, 55.06, 15.04),
            countryIsoCode = "DE",
            isFullCountryPack = true
        )
        val installedGermany = InstalledOfflineMap(
            fileName = germanyPack.fileName,
            absolutePath = "/maps/${germanyPack.fileName}",
            displayName = germanyPack.displayName,
            catalogRegionId = germanyPack.id,
            fileSizeBytes = germanyPack.approxSizeBytes,
            creationDateMs = 1_750_000_000_000L,
            boundingBox = germanyPack.boundingBox
        )
        val testCatalog = OfflineMapCatalog.ALL_REGIONS + germanyPack

        // 1. Points inside uninstalled de_sachsen + de_bayern remain FULLY_COVERED by parent eu_germany
        val domesticGermanyRoute = listOf(
            OfflineRouteGeoPoint(50.3669, 12.4686), // Klingenthal (Sachsen)
            OfflineRouteGeoPoint(50.4192, 12.9708), // Oberwiesenthal (Sachsen)
            OfflineRouteGeoPoint(50.1710, 12.1330), // Selb (Bayern)
            OfflineRouteGeoPoint(51.5920, 12.5850)  // Bad Düben (Sachsen)
        )
        val domesticResult = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = domesticGermanyRoute,
            installedMaps = listOf(installedGermany),
            catalogRegions = testCatalog
        )
        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, domesticResult.status)
        assertEquals(100, domesticResult.coveragePercent)

        // 2. Crossing from Germany into uncovered foreign z16 cell (Bublava CZ) -> PARTIALLY_COVERED -> eu_czech_republic
        val crossBorderResult = OfflineRouteCoverageChecker.evaluateCoverageInternal(
            routePoints = listOf(
                OfflineRouteGeoPoint(50.3669, 12.4686),
                OfflineRouteGeoPoint(50.3739, 12.5031)
            ),
            installedMaps = listOf(installedGermany),
            catalogRegions = testCatalog,
            tileCoverageEvaluator = { _, pts -> BooleanArray(pts.size) { idx -> idx == 0 } }
        )
        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, crossBorderResult.status)
        assertEquals(50, crossBorderResult.coveragePercent)
        assertEquals(listOf("eu_czech_republic"), crossBorderResult.missingRegions.map { it.id })
    }

    @Test
    fun att10040_interiorAndBorderGermanyTownsWithInstalledSachsen_remainFullyCovered() {
        val sachsen = installedFromCatalog("de_sachsen")
        val interiorSachsenRoute = listOf(
            OfflineRouteGeoPoint(50.3669, 12.4686), // Klingenthal
            OfflineRouteGeoPoint(50.3910, 12.5010), // Aschberg (DE)
            OfflineRouteGeoPoint(50.4192, 12.9708), // Oberwiesenthal
            OfflineRouteGeoPoint(50.4333, 12.7139), // Johanngeorgenstadt
            OfflineRouteGeoPoint(50.5586, 13.2194), // Reitzenhain
            OfflineRouteGeoPoint(50.6481, 13.4519), // Kurort Seiffen
            OfflineRouteGeoPoint(50.7301, 13.7457), // Zinnwald
            OfflineRouteGeoPoint(50.8544, 14.7031), // Jonsdorf
            OfflineRouteGeoPoint(50.8425, 14.7428), // Oybin
            OfflineRouteGeoPoint(50.9709, 14.2739), // Sebnitz
            OfflineRouteGeoPoint(51.0472, 14.4283), // Sohland
            OfflineRouteGeoPoint(50.8961, 14.8072), // Zittau
            OfflineRouteGeoPoint(51.5920, 12.5850)  // Bad Düben
        )

        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = interiorSachsenRoute,
            installedMaps = listOf(sachsen)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertTrue(result.missingRegions.isEmpty())
    }

    @Tst("TST-MAP-077.1")
    @Test
    fun att10169_erz48Erz22FichtelbergErz50WithInstalledSachsenZ16RoadMasks_returnFullyCoveredWithoutPolygonVeto() {
        // Verifies ATT-10169 AC 3: border routes previously falsely vetoed by hand-drawn BORDER_SN_CZ
        // polygons (Erz_48_Bad Elster, Erz_22_Zum_Hirtstein, Erz_33_Auf_den_Fichtelberg,
        // Erz_50_Kapellenberg) return 100% FULLY_COVERED whenever sachsen.map's binary z16
        // navigableMask covers them — even for points falling outside the coarse hand-drawn polygon.
        val sachsenBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)
        val erz48BadElster = listOf(
            OfflineRouteGeoPoint(50.2816, 12.2356), // Bad Elster center
            OfflineRouteGeoPoint(50.2680, 12.2320), // Bad Elster south border trail
            OfflineRouteGeoPoint(50.2580, 12.2360)  // Close to Czech border (previously vetoed)
        )
        val erz22ZumHirtstein = listOf(
            OfflineRouteGeoPoint(50.5356, 13.1955), // Hirtstein summit
            OfflineRouteGeoPoint(50.5280, 13.1850), // Satzung / Hirtstein ridge (previously vetoed to 23%)
            OfflineRouteGeoPoint(50.5420, 13.2100)
        )
        val erz33AufDenFichtelberg = listOf(
            OfflineRouteGeoPoint(50.4294, 12.9542), // Fichtelberg summit (1215 m)
            OfflineRouteGeoPoint(50.4130, 12.9650), // Oberwiesenthal south slope (previously vetoed to 70%)
            OfflineRouteGeoPoint(50.4210, 12.9780)
        )
        val erz50Kapellenberg = listOf(
            OfflineRouteGeoPoint(50.2215, 12.3130), // Bad Brambach
            OfflineRouteGeoPoint(50.1881, 12.3005), // Kapellenberg 759 m
            OfflineRouteGeoPoint(50.1755, 12.3144)  // Schönberg crossing
        )

        val allPoints = erz48BadElster + erz22ZumHirtstein + erz33AufDenFichtelberg + erz50Kapellenberg
        val sachsenFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = sachsenBounds,
            fileVersion = 5,
            wayTags = listOf("highway=track", "highway=secondary")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = allPoints.associateWith {
                    OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                }
            )
            .writeTo(File(tempFolder.root, "sachsen.map"))

        val installedSachsen = OfflineMapRepository.buildInstalledMapModel(sachsenFile)
        val routes = listOf(
            "Erz_48_Bad Elster" to erz48BadElster,
            "Erz_22_Zum_Hirtstein" to erz22ZumHirtstein,
            "Erz_33_Auf_den_Fichtelberg" to erz33AufDenFichtelberg,
            "Erz_50_Kapellenberg" to erz50Kapellenberg
        )
        for ((name, pts) in routes) {
            val result = OfflineRouteCoverageChecker.evaluateCoverage(
                routePoints = pts,
                installedMaps = listOf(installedSachsen)
            )
            assertEquals("$name must be FULLY_COVERED", OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
            assertEquals("$name must be 100%", 100, result.coveragePercent)
            assertTrue("$name must have zero missing regions", result.missingRegions.isEmpty())
        }
    }

    @Tst("TST-MAP-077.2")
    @Test
    fun att10169_rheinfeldenCrossBorderSameZ14Block_clippedZ16MaskRecommendsSwitzerland() {
        // Rheinfelden DE (47.5611, 7.7917 -> z14 (8546,5725) z16 sub=(2,0) bit=0x2000) and
        // Rheinfelden CH (47.5540, 7.7920 -> z14 (8546,5725) z16 sub=(2,2) bit=0x0020) share the
        // exact same z14 block! With baden-wuerttemberg.map carrying highway=* only in the northern
        // German z16 sub-tile (0x2000), Rheinfelden DE is covered and Rheinfelden CH is uncovered,
        // accurately recommending eu_switzerland via OfflineMapCatalogPolygons.
        val bwBounds = OfflineMapBounds(47.43, 7.41, 49.89, 10.61)
        val rheinfeldenDe = OfflineRouteGeoPoint(47.5611, 7.7917)
        val rheinfeldenCh = OfflineRouteGeoPoint(47.5540, 7.7920)

        val bwFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = bwBounds,
            fileVersion = 5,
            wayTags = listOf("highway=residential", "landuse=forest")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    rheinfeldenDe to OfflineMapTileIndexReaderTest.SyntheticBlockContent.maskedWays(
                        listOf(OfflineMapTileIndexReaderTest.SyntheticWay(listOf(0), 0x2000))
                    )
                )
            )
            .writeTo(File(tempFolder.root, "baden-wuerttemberg.map"))

        val installedBw = OfflineMapRepository.buildInstalledMapModel(bwFile)
        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(rheinfeldenDe, rheinfeldenCh),
            installedMaps = listOf(installedBw)
        )

        assertEquals(OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
        assertEquals(50, result.coveragePercent)
        assertEquals(1, result.coveredPointCount)
        assertEquals(listOf("eu_switzerland"), result.missingRegions.map { it.id })
    }

    @Tst("TST-MAP-077.1")
    @Test
    fun att10169_headerlessCorruptMapExcludedAndMemoKeyTracksFileName() {
        val corruptCzechMap = InstalledOfflineMap(
            fileName = "czech-republic.map",
            absolutePath = "/maps/czech-republic.map",
            displayName = "Czech Republic",
            catalogRegionId = "eu_czech_republic",
            fileSizeBytes = 0L,
            creationDateMs = 0L,
            boundingBox = null // Invalid/corrupt header excluded from validMaps
        )

        // 1. Corrupt/headerless map is ignored -> NO_MAPS_INSTALLED
        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = listOf(OfflineRouteGeoPoint(50.3739, 12.5031)),
            installedMaps = listOf(corruptCzechMap)
        )
        assertEquals(OfflineRouteCoverageStatus.NO_MAPS_INSTALLED, result.status)

        // 2. Memoization key incorporates map.fileName so distinct filenames never collide
        val sharedBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)
        val mapA = InstalledOfflineMap(
            fileName = "custom_erzgebirge.map",
            absolutePath = "",
            displayName = "Custom",
            catalogRegionId = null,
            fileSizeBytes = 1024L,
            creationDateMs = 1_750_000_000_000L,
            boundingBox = sharedBounds
        )
        val mapB = mapA.copy(fileName = "sachsen.map")
        val path = listOf(
            PathPoint(0.0, LatLng(50.3669, 12.4686), 600.0),
            PathPoint(5_000.0, LatLng(50.3739, 12.5031), 750.0)
        )

        val evaluated = OfflineRouteCoverageChecker.evaluateRoutePathCached(
            routeId = 44L,
            path = path,
            installedMaps = listOf(mapA)
        )
        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, evaluated.status)
        assertNull(
            "Memo key must incorporate map.fileName",
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 44L,
                path = path,
                installedMaps = listOf(mapB)
            )
        )
    }

    @Test
    fun att10120_erz50BadBrambachKapellenbergLoopWithSachsenOnly_returnsFullyCovered() {
        // Reproduces Pixel 10 follow-up (ATT-10120): sachsen.map installed, czech-republic.map missing.
        // Full 12.92 km German Vogtland loop (Bad Brambach -> Sandteich -> Wanderhütte "Sorglos" ->
        // Eichelteich -> Bärendorf -> Kapellenberg 759m -> Hahnenpfalz 702m -> green climb west of
        // Bukový vrch -> Bad Brambach) plus adjacent German Schönberg / Hirschberg landmarks.
        val sachsenBounds = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)
        val erz50BadBrambachLoop = listOf(
            OfflineRouteGeoPoint(50.2215, 12.3130), // Bad Brambach start/finish (DE)
            OfflineRouteGeoPoint(50.2157, 12.2890), // NW loop above Sandteich (DE)
            OfflineRouteGeoPoint(50.2057, 12.3039), // Hohendorf / Sandteich (DE)
            OfflineRouteGeoPoint(50.2030, 12.2880), // Wanderhütte "Sorglos" (DE)
            OfflineRouteGeoPoint(50.1970, 12.2900), // Eichelteich (DE)
            OfflineRouteGeoPoint(50.1935, 12.2871), // Bärendorf western trail (DE)
            OfflineRouteGeoPoint(50.1921, 12.2883), // Bärendorf (DE)
            OfflineRouteGeoPoint(50.1881, 12.3005), // Kapellenberg 759m (DE)
            OfflineRouteGeoPoint(50.1829, 12.3061), // Schönberg am Kapellenberg (DE)
            OfflineRouteGeoPoint(50.1755, 12.3144), // Schönberg-Vojtanov crossing (DE)
            OfflineRouteGeoPoint(50.1840, 12.3250), // Neuer Tiefer Teich (DE)
            OfflineRouteGeoPoint(50.1904, 12.3264), // Haltepunkt Schönberg (DE)
            OfflineRouteGeoPoint(50.1911, 12.3332), // Naturschutzgebiet Hirschberg 583m (DE)
            OfflineRouteGeoPoint(50.1975, 12.3245), // Green climb south end (DE)
            OfflineRouteGeoPoint(50.2027, 12.3268), // Green climb eastmost bend west of Bukový vrch (DE)
            OfflineRouteGeoPoint(50.2062, 12.3243), // Green climb mid-north (DE)
            OfflineRouteGeoPoint(50.2176, 12.3225)  // Green climb north end SE of Bad Brambach (DE)
        )

        val sachsenFile = OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
            bounds = sachsenBounds,
            fileVersion = 5,
            wayTags = listOf("highway=track", "landuse=forest")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = erz50BadBrambachLoop.associateWith {
                    OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                }
            )
            .writeTo(File(tempFolder.root, "sachsen.map"))

        val installedSachsen = OfflineMapRepository.buildInstalledMapModel(sachsenFile)
        val result = OfflineRouteCoverageChecker.evaluateCoverage(
            routePoints = erz50BadBrambachLoop,
            installedMaps = listOf(installedSachsen)
        )

        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, result.status)
        assertEquals(100, result.coveragePercent)
        assertEquals(erz50BadBrambachLoop.size, result.coveredPointCount)
        assertTrue(result.isFullyCovered)
        assertFalse(result.needsDownload)
        assertTrue("Must not falsely recommend Czech Republic: ${result.missingRegions}", result.missingRegions.isEmpty())
    }

    @Tst("TST-MAP-077.2")
    @Test
    fun att10120_southernVogtlandCzechBorderLandmarks_whenUncoveredRecommendCzechRepublic() {
        val sachsen = installedFromCatalog("de_sachsen")
        val badBrambachDe = OfflineRouteGeoPoint(50.2244, 12.3131)
        val czechLandmarks = listOf(
            "Vojtanov (CZ)" to OfflineRouteGeoPoint(50.1683, 12.3175),
            "Šnecký rybník (CZ)" to OfflineRouteGeoPoint(50.1976, 12.3589),
            "Plesná (CZ)" to OfflineRouteGeoPoint(50.2205, 12.3472),
            "Elsterquelle / Pramen Bílého Halštrova (CZ)" to OfflineRouteGeoPoint(50.1983, 12.2699),
            "Stráž 718 (CZ)" to OfflineRouteGeoPoint(50.2287, 12.2725),
            "Varnsdorf (CZ)" to OfflineRouteGeoPoint(50.9133, 14.6189),
            "Rumburk (CZ)" to OfflineRouteGeoPoint(50.9522, 14.5542)
        )

        for ((label, czPoint) in czechLandmarks) {
            val result = OfflineRouteCoverageChecker.evaluateCoverageInternal(
                routePoints = listOf(badBrambachDe, czPoint),
                installedMaps = listOf(sachsen),
                tileCoverageEvaluator = { _, pts -> BooleanArray(pts.size) { idx -> idx == 0 } }
            )
            assertEquals("$label must yield PARTIALLY_COVERED", OfflineRouteCoverageStatus.PARTIALLY_COVERED, result.status)
            assertEquals("$label must yield 50% coverage", 50, result.coveragePercent)
            assertEquals("$label must recommend eu_czech_republic", listOf("eu_czech_republic"), result.missingRegions.map { it.id })
        }

        // Verify Deutschneudorf & Seifhennersdorf (DE) stay FULLY_COVERED when tile masks cover them
        val extraSaxonBorderTowns = listOf(
            OfflineRouteGeoPoint(50.6033, 13.4628), // Deutschneudorf (DE)
            OfflineRouteGeoPoint(50.9333, 14.6167)  // Seifhennersdorf (DE)
        )
        val deResult = OfflineRouteCoverageChecker.evaluateCoverageInternal(
            routePoints = extraSaxonBorderTowns,
            installedMaps = listOf(sachsen),
            tileCoverageEvaluator = { _, pts -> BooleanArray(pts.size) { true } }
        )
        assertEquals(OfflineRouteCoverageStatus.FULLY_COVERED, deResult.status)
        assertEquals(100, deResult.coveragePercent)
    }
}
