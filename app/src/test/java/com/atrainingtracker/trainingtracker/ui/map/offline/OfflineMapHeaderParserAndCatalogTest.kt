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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Locale

/**
 * Pure-JVM verification suite for [OfflineMapHeaderParser], [OfflineMapCatalog], and
 * [OfflineMapStorage] filename sanitization (`REQ-MAP-072.1`, `REQ-MAP-072.2`, `TST-MAP-075.1`).
 */
class OfflineMapHeaderParserAndCatalogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun headerParser_parsesValidMapsforgeV5HeaderAccurately() {
        val creationDateMs = 1764028800000L
        val payload = buildSyntheticMapsforgeHeader(
            version = 5,
            creationDateMs = creationDateMs,
            minLat = 43.72,
            minLon = 7.40,
            maxLat = 43.76,
            maxLon = 7.45
        )
        val file = File(tempFolder.root, "monaco.map").apply { writeBytes(payload) }

        val parsed = OfflineMapHeaderParser.parse(file)
        assertNotNull("Valid Mapsforge v5 header must parse cleanly", parsed)
        assertEquals(5, parsed!!.fileVersion)
        assertEquals(payload.size.toLong(), parsed.fileSizeBytes)
        assertEquals(creationDateMs, parsed.creationDateMs)
        assertEquals(43.72, parsed.boundingBox.minLat, 1e-5)
        assertEquals(7.40, parsed.boundingBox.minLon, 1e-5)
        assertEquals(43.76, parsed.boundingBox.maxLat, 1e-5)
        assertEquals(7.45, parsed.boundingBox.maxLon, 1e-5)
        assertTrue(OfflineMapHeaderParser.isValidMapFile(file))
    }

    @Test
    fun headerParser_rejectsTruncatedFileWhenActualLengthDiffersFromHeaderFileSize() {
        val truncatedPayload = buildSyntheticMapsforgeHeader(
            version = 5,
            fileSizeBytes = 354_495L
        )
        val file = File(tempFolder.root, "truncated_monaco.map").apply { writeBytes(truncatedPayload) }
        assertTrue("Test file must be shorter than header fileSizeBytes", file.length() < 354_495L)
        assertNull(
            "Truncated .map file whose disk length != header fileSizeBytes must be rejected",
            OfflineMapHeaderParser.parse(file)
        )
        assertFalse(OfflineMapHeaderParser.isValidMapFile(file))
    }

    @Test
    fun headerParser_rejectsCorruptTruncatedUnsupportedAndInvertedHeaders() {
        val corrupt = File(tempFolder.root, "not_a_map.map").apply {
            writeBytes("<html><body>404 Not Found</body></html>".repeat(4).toByteArray())
        }
        assertNull(OfflineMapHeaderParser.parse(corrupt))
        assertFalse(OfflineMapHeaderParser.isValidMapFile(corrupt))

        val truncated = File(tempFolder.root, "truncated.map").apply {
            writeBytes(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
        }
        assertNull(OfflineMapHeaderParser.parse(truncated))

        val oldVersion = File(tempFolder.root, "v2.map").apply {
            writeBytes(buildSyntheticMapsforgeHeader(version = 2))
        }
        assertNull("Unsupported Mapsforge v2 must be rejected", OfflineMapHeaderParser.parse(oldVersion))

        val invertedBounds = File(tempFolder.root, "inverted.map").apply {
            writeBytes(buildSyntheticMapsforgeHeader(minLat = 50.0, maxLat = 45.0))
        }
        assertNull("Inverted bounding box must be rejected", OfflineMapHeaderParser.parse(invertedBounds))

        assertNull(OfflineMapHeaderParser.parse(null as File?))
        assertNull(OfflineMapHeaderParser.parse(File(tempFolder.root, "missing.map")))
    }

    @Test
    fun catalog_allRegionsHaveUniqueIdsFileNamesTrustedHttpsUrlsAndValidBounds() {
        assertTrue("Catalog must contain comprehensive regional packs", OfflineMapCatalog.ALL_REGIONS.size >= 30)

        val ids = HashSet<String>()
        val fileNames = HashSet<String>()
        for (region in OfflineMapCatalog.ALL_REGIONS) {
            assertTrue("Duplicate region id: ${region.id}", ids.add(region.id))
            assertTrue("Duplicate fileName: ${region.fileName}", fileNames.add(region.fileName.lowercase()))
            assertTrue(
                "Catalog URL must pass HTTPS allowlist: ${region.downloadUrl}",
                OfflineMapCatalog.isTrustedMapsforgeUrl(region.downloadUrl)
            )
            assertTrue(
                "Invalid bounding box for ${region.id}: ${region.boundingBox}",
                region.boundingBox.isValid()
            )
            assertTrue("Positive size required for ${region.id}", region.approxSizeMb > 0)
        }
    }

    @Test
    fun catalog_urlAllowlistRejectsInsecureDowngradeTraversalAndExternalHosts() {
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeUrl("https://download.mapsforge.org/maps/v5/europe/monaco.map"))
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeUrl("https://download.mapsforge.org/maps/v5/europe/germany/bayern.map"))

        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl("http://download.mapsforge.org/maps/v5/europe/monaco.map"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl("https://evil.example.com/maps/v5/europe/monaco.map"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl("https://download.mapsforge.org/maps/v5/europe/../secret.map"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl("https://download.mapsforge.org/maps/v5/europe/monaco.map?token=1"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl("https://download.mapsforge.org/maps/v5/europe/monaco.zip"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl(""))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeUrl(null))
    }

    @Test
    fun catalog_recommendsRegionsForKnownCoordinatesAndRejectsNullIsland() {
        val munich = OfflineMapCatalog.recommendRegionsForLocation(48.137154, 11.576124)
        assertTrue("Munich must recommend Bayern", munich.any { it.id == "de_bayern" })

        val stuttgart = OfflineMapCatalog.recommendRegionsForLocation(48.7758, 9.1829)
        assertEquals("de_baden_wuerttemberg", stuttgart.first().id)

        val monaco = OfflineMapCatalog.recommendRegionsForLocation(43.7384, 7.4246)
        assertEquals("eu_monaco", monaco.first().id)

        assertTrue("Null island must return empty", OfflineMapCatalog.recommendRegionsForLocation(0.0, 0.0).isEmpty())
        assertTrue("NaN coordinates must return empty", OfflineMapCatalog.recommendRegionsForLocation(Double.NaN, 11.0).isEmpty())

        // Irregular border polygon accuracy (ATT-9863)
        assertEquals("de_sachsen", OfflineMapCatalog.recommendRegionsForLocation(50.223, 12.310).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(50.215, 12.345).first().id)
        assertEquals("eu_france_alsace", OfflineMapCatalog.recommendRegionsForLocation(48.583, 7.748).first().id)
        assertEquals("eu_switzerland", OfflineMapCatalog.recommendRegionsForLocation(47.559, 7.589).first().id)
        assertEquals("eu_austria", OfflineMapCatalog.recommendRegionsForLocation(47.503, 9.747).first().id)

        // Sachsen / Czechia Erzgebirge & Sluknov border accuracy (ATT-10040)
        assertEquals("de_sachsen", OfflineMapCatalog.recommendRegionsForLocation(50.3669, 12.4686).first().id)
        assertEquals("de_sachsen", OfflineMapCatalog.recommendRegionsForLocation(50.3910, 12.5010).first().id)
        assertEquals("de_sachsen", OfflineMapCatalog.recommendRegionsForLocation(50.4192, 12.9708).first().id)
        assertEquals("de_sachsen", OfflineMapCatalog.recommendRegionsForLocation(51.0472, 14.4283).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(50.3890, 12.5120).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(50.3739, 12.5031).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(50.3292, 12.5086).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(50.4097, 12.9244).first().id)
        assertEquals("eu_czech_republic", OfflineMapCatalog.recommendRegionsForLocation(51.0038, 14.4528).first().id)
    }

    @Test
    fun catalog_borderPolygonsHaveZeroInteriorOverlapAcrossCentralEurope() {
        val polygonRegions = OfflineMapCatalog.ALL_REGIONS.filter { it.coveragePolygon.size >= 3 }
        assertTrue(polygonRegions.size >= 8)

        // 1. Validate every individual polygon: bbox containment, positive area, no self-intersection.
        for (region in polygonRegions) {
            val poly = region.coveragePolygon
            assertTrue("Positive area required for ${region.id}", OfflineMapCatalogPolygons.polygonAreaDegSq(poly) > 0.0)
            for (vertex in poly) {
                assertTrue(
                    "Vertex $vertex of ${region.id} must lie within its catalog boundingBox ${region.boundingBox}",
                    region.boundingBox.contains(vertex.lat, vertex.lon)
                )
            }
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[(i + 1) % poly.size]
                for (j in i + 2 until poly.size) {
                    if (i == 0 && j == poly.lastIndex) continue
                    val c = poly[j]
                    val d = poly[(j + 1) % poly.size]
                    assertFalse(
                        "Self-intersection in ${region.id}: $a->$b crosses $c->$d",
                        segmentsProperlyIntersect(a, b, c, d)
                    )
                }
            }
        }

        // 2. Exact pairwise non-crossing & zero-interior-overlap proof across all polygon pairs.
        for (i in polygonRegions.indices) {
            for (j in i + 1 until polygonRegions.size) {
                val regA = polygonRegions[i]
                val regB = polygonRegions[j]
                val polyA = regA.coveragePolygon
                val polyB = regB.coveragePolygon

                for (ea in polyA.indices) {
                    val a1 = polyA[ea]
                    val a2 = polyA[(ea + 1) % polyA.size]
                    for (eb in polyB.indices) {
                        val b1 = polyB[eb]
                        val b2 = polyB[(eb + 1) % polyB.size]
                        assertFalse(
                            "Crossing edges between ${regA.id} ($a1->$a2) and ${regB.id} ($b1->$b2)",
                            segmentsProperlyIntersect(a1, a2, b1, b2)
                        )
                        assertFalse(
                            "Non-identical collinear overlap between ${regA.id} ($a1->$a2) and ${regB.id} ($b1->$b2)",
                            segmentsCollinearPartialOverlap(a1, a2, b1, b2)
                        )
                    }
                }

                assertNoVerticesOrMidpointsStrictlyInside(regA, regB)
                assertNoVerticesOrMidpointsStrictlyInside(regB, regA)
            }
        }

        // 3. Fine-grid interior overlap sweep across Central Europe (0.05-degree step, offset .003).
        for (latStep in 45503..51803 step 50) {
            val lat = latStep / 1000.0
            for (lonStep in 5803..19003 step 50) {
                val lon = lonStep / 1000.0
                val strictlyInsideIds = polygonRegions
                    .filter { region ->
                        region.containsPoint(lat, lon) &&
                            !OfflineMapCatalogPolygons.isPointOnBoundary(lat, lon, region.coveragePolygon)
                    }
                    .map { it.id }
                assertTrue(
                    "Polygons must not overlap strictly in interior at ($lat, $lon), matched=$strictlyInsideIds",
                    strictlyInsideIds.size <= 1
                )
            }
        }
    }

    @Test
    fun catalog_centralEuropeanBorderTownsClassifyOnCorrectSideOfBorders() {
        val polygonRegions = OfflineMapCatalog.ALL_REGIONS.filter { it.coveragePolygon.size >= 3 }
        val expectedTowns = listOf(
            // Sachsen (DE) border towns
            Triple("Bad Brambach (DE/SN)", OfflineRouteGeoPoint(50.2244, 12.3131), "de_sachsen"),
            Triple("Bärendorf (DE/SN)", OfflineRouteGeoPoint(50.1921, 12.2883), "de_sachsen"),
            Triple("Kapellenberg 759m (DE/SN)", OfflineRouteGeoPoint(50.1881, 12.3005), "de_sachsen"),
            Triple("Schönberg (DE/SN)", OfflineRouteGeoPoint(50.1829, 12.3061), "de_sachsen"),
            Triple("Haltepunkt Schönberg (DE/SN)", OfflineRouteGeoPoint(50.1904, 12.3264), "de_sachsen"),
            Triple("Hirschberg 583m (DE/SN)", OfflineRouteGeoPoint(50.1911, 12.3332), "de_sachsen"),
            Triple("Erz_50 green climb bend (DE/SN)", OfflineRouteGeoPoint(50.2027, 12.3268), "de_sachsen"),
            Triple("Deutschneudorf (DE/SN)", OfflineRouteGeoPoint(50.6033, 13.4628), "de_sachsen"),
            Triple("Kurort Seiffen (DE/SN)", OfflineRouteGeoPoint(50.6481, 13.4519), "de_sachsen"),
            Triple("Seifhennersdorf (DE/SN)", OfflineRouteGeoPoint(50.9333, 14.6167), "de_sachsen"),
            Triple("Oybin (DE/SN)", OfflineRouteGeoPoint(50.8425, 14.7428), "de_sachsen"),
            Triple("Jonsdorf (DE/SN)", OfflineRouteGeoPoint(50.8544, 14.7031), "de_sachsen"),
            Triple("Reitzenhain (DE/SN)", OfflineRouteGeoPoint(50.5586, 13.2194), "de_sachsen"),
            Triple("Aschberg (DE/SN)", OfflineRouteGeoPoint(50.3910, 12.5010), "de_sachsen"),
            Triple("Zittau (DE/SN)", OfflineRouteGeoPoint(50.8961, 14.8072), "de_sachsen"),
            // Bayern (DE) border towns
            Triple("Berchtesgaden (DE/BY)", OfflineRouteGeoPoint(47.6309, 13.0019), "de_bayern"),
            Triple("Bayerisch Eisenstein (DE/BY)", OfflineRouteGeoPoint(49.1200, 13.2000), "de_bayern"),
            Triple("Neu-Ulm (DE/BY)", OfflineRouteGeoPoint(48.3944, 10.0086), "de_bayern"),
            Triple("Hof (DE/BY)", OfflineRouteGeoPoint(50.3167, 11.9167), "de_bayern"),
            Triple("Lindau (DE/BY)", OfflineRouteGeoPoint(47.5461, 9.6843), "de_bayern"),
            // Baden-Württemberg (DE) border towns
            Triple("Bad Säckingen (DE/BW)", OfflineRouteGeoPoint(47.5536, 7.9486), "de_baden_wuerttemberg"),
            Triple("Rheinfelden (DE/BW)", OfflineRouteGeoPoint(47.5611, 7.7917), "de_baden_wuerttemberg"),
            Triple("Ulm (DE/BW)", OfflineRouteGeoPoint(48.4011, 9.9876), "de_baden_wuerttemberg"),
            // Czech Republic (CZ) border points
            Triple("Hranice (CZ)", OfflineRouteGeoPoint(50.3056, 12.1764), "eu_czech_republic"),
            Triple("Stráž 718 (CZ)", OfflineRouteGeoPoint(50.2287, 12.2725), "eu_czech_republic"),
            Triple("Elsterquelle (CZ)", OfflineRouteGeoPoint(50.1983, 12.2699), "eu_czech_republic"),
            Triple("Vojtanov (CZ)", OfflineRouteGeoPoint(50.1683, 12.3175), "eu_czech_republic"),
            Triple("Šnecký rybník (CZ)", OfflineRouteGeoPoint(50.1976, 12.3589), "eu_czech_republic"),
            Triple("Plesná (CZ)", OfflineRouteGeoPoint(50.2205, 12.3472), "eu_czech_republic"),
            Triple("Kraslice (CZ)", OfflineRouteGeoPoint(50.3292, 12.5086), "eu_czech_republic"),
            Triple("Bublava (CZ)", OfflineRouteGeoPoint(50.3739, 12.5031), "eu_czech_republic"),
            Triple("Železná Ruda (CZ)", OfflineRouteGeoPoint(49.1375, 13.2353), "eu_czech_republic"),
            Triple("Rumburk (CZ)", OfflineRouteGeoPoint(50.9522, 14.5542), "eu_czech_republic"),
            Triple("Varnsdorf (CZ)", OfflineRouteGeoPoint(50.9133, 14.6189), "eu_czech_republic"),
            // Austria (AT) border towns
            Triple("Braunau am Inn (AT)", OfflineRouteGeoPoint(48.2583, 13.0350), "eu_austria"),
            Triple("Schärding (AT)", OfflineRouteGeoPoint(48.4567, 13.4317), "eu_austria"),
            Triple("Salzburg (AT)", OfflineRouteGeoPoint(47.8095, 13.0550), "eu_austria"),
            // Switzerland (CH) border towns
            Triple("Basel (CH)", OfflineRouteGeoPoint(47.5590, 7.5890), "eu_switzerland"),
            Triple("Rheinfelden (CH)", OfflineRouteGeoPoint(47.5540, 7.7920), "eu_switzerland")
        )

        for ((label, pt, expectedId) in expectedTowns) {
            val matchedPolygonIds = polygonRegions
                .filter { it.containsPoint(pt.lat, pt.lon) }
                .map { it.id }
            assertEquals(
                "$label ($pt) must match strictly [$expectedId], got $matchedPolygonIds",
                listOf(expectedId),
                matchedPolygonIds
            )
            assertEquals(
                "$label ($pt) top catalog recommendation must be $expectedId",
                expectedId,
                OfflineMapCatalog.recommendRegionsForLocation(pt.lat, pt.lon).first().id
            )
        }
    }

    private fun assertNoVerticesOrMidpointsStrictlyInside(
        source: OfflineMapRegion,
        target: OfflineMapRegion
    ) {
        val polySrc = source.coveragePolygon
        val polyDst = target.coveragePolygon
        for (i in polySrc.indices) {
            val v = polySrc[i]
            val vertexStrictlyInside = OfflineMapCatalogPolygons.containsPoint(v.lat, v.lon, polyDst) &&
                !OfflineMapCatalogPolygons.isPointOnBoundary(v.lat, v.lon, polyDst)
            assertFalse(
                "Vertex $v of ${source.id} lies strictly inside ${target.id}",
                vertexStrictlyInside
            )
            val next = polySrc[(i + 1) % polySrc.size]
            val midLat = (v.lat + next.lat) * 0.5
            val midLon = (v.lon + next.lon) * 0.5
            val midStrictlyInside = OfflineMapCatalogPolygons.containsPoint(midLat, midLon, polyDst) &&
                !OfflineMapCatalogPolygons.isPointOnBoundary(midLat, midLon, polyDst)
            assertFalse(
                "Edge midpoint ($midLat, $midLon) of ${source.id} ($v->$next) lies strictly inside ${target.id}",
                midStrictlyInside
            )
        }
    }

    private fun orientation(a: OfflineRouteGeoPoint, b: OfflineRouteGeoPoint, c: OfflineRouteGeoPoint): Double =
        (b.lon - a.lon) * (c.lat - a.lat) - (b.lat - a.lat) * (c.lon - a.lon)

    private fun segmentsProperlyIntersect(
        a: OfflineRouteGeoPoint,
        b: OfflineRouteGeoPoint,
        c: OfflineRouteGeoPoint,
        d: OfflineRouteGeoPoint
    ): Boolean {
        val eps = 1e-9
        val o1 = orientation(a, b, c)
        val o2 = orientation(a, b, d)
        val o3 = orientation(c, d, a)
        val o4 = orientation(c, d, b)
        val abStraddles = (o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)
        val cdStraddles = (o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps)
        return abStraddles && cdStraddles
    }

    private fun segmentsCollinearPartialOverlap(
        a: OfflineRouteGeoPoint,
        b: OfflineRouteGeoPoint,
        c: OfflineRouteGeoPoint,
        d: OfflineRouteGeoPoint
    ): Boolean {
        if ((a == c && b == d) || (a == d && b == c)) return false
        val eps = 1e-9
        if (kotlin.math.abs(orientation(a, b, c)) > eps || kotlin.math.abs(orientation(a, b, d)) > eps) {
            return false
        }
        val useLat = kotlin.math.abs(b.lat - a.lat) >= kotlin.math.abs(b.lon - a.lon)
        val a0 = if (useLat) a.lat else a.lon
        val b0 = if (useLat) b.lat else b.lon
        val c0 = if (useLat) c.lat else c.lon
        val d0 = if (useLat) d.lat else d.lon
        val overlap = minOf(maxOf(a0, b0), maxOf(c0, d0)) - maxOf(minOf(a0, b0), minOf(c0, d0))
        return overlap > 1e-7
    }

    @Test
    fun catalog_filtersBySearchQueryAndContinent() {
        val bayern = OfflineMapCatalog.filterRegions(query = "bayern")
        assertEquals(listOf("de_bayern"), bayern.map { it.id })

        val japan = OfflineMapCatalog.filterRegions(query = "jap", continent = OfflineMapContinent.ASIA)
        assertEquals(listOf("as_japan"), japan.map { it.id })

        val japanInEurope = OfflineMapCatalog.filterRegions(query = "japan", continent = OfflineMapContinent.EUROPE)
        assertTrue(japanInEurope.isEmpty())
    }

    @Test
    fun catalog_verifiedLiveMirrorPathsForSouthAfricaAndNewZealand() {
        val southAfrica = OfflineMapCatalog.findById("af_south_africa")
        assertNotNull(southAfrica)
        assertEquals(
            "https://download.mapsforge.org/maps/v5/africa/south-africa-and-lesotho.map",
            southAfrica!!.downloadUrl
        )
        assertEquals("south-africa-and-lesotho.map", southAfrica.fileName)

        val newZealand = OfflineMapCatalog.findById("oc_new_zealand")
        assertNotNull(newZealand)
        assertEquals(
            "https://download.mapsforge.org/maps/v5/australia-oceania/new-zealand-1.map",
            newZealand!!.downloadUrl
        )
        assertEquals("new-zealand-1.map", newZealand.fileName)
    }

    @Test
    fun storage_sanitizesUntrustedAndPathTraversalFileNames() {
        assertEquals("bayern.map", OfflineMapStorage.sanitizeMapFileName("bayern.map"))
        assertEquals("secret.map", OfflineMapStorage.sanitizeMapFileName("../../etc/secret.map"))
        assertEquals("alps_custom.map", OfflineMapStorage.sanitizeMapFileName("alps custom"))
        assertEquals("offline_map.map", OfflineMapStorage.sanitizeMapFileName("   "))
        assertEquals("offline_map.map", OfflineMapStorage.sanitizeMapFileName("..."))
    }

    @Test
    fun catalog_directoryUrlAllowlistAndUnknownBoundsInvariant() {
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/"))
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/europe/"))
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/asia/china/"))
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/north-america/us/"))

        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("http://download.mapsforge.org/maps/v5/europe/"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://evil.example.com/maps/v5/europe/"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/europe/../"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/europe/?C=N;O=D"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("https://download.mapsforge.org/maps/v5/europe/monaco.map"))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(""))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(null))

        assertFalse("UNKNOWN bounds must be invalid", OfflineMapBounds.UNKNOWN.isValid())
        assertFalse("UNKNOWN bounds must never contain Null Island", OfflineMapBounds.UNKNOWN.contains(0.0, 0.0))
    }

    @Test
    fun catalog_groupsByCountrySortsAlphabeticallyAndPinsUserCountryFirst() {
        val groupsEn = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS,
            continent = OfflineMapContinent.EUROPE,
            locale = Locale.ENGLISH,
            prioritizedCountryIso = "FR"
        )

        // Prioritized user country (France) must appear first
        assertEquals("FR", groupsEn.first().countryIsoCode)
        assertTrue(groupsEn.first().isPrioritizedForUser)
        assertTrue("France must be a collapsible multi-region country group", groupsEn.first().isCollapsibleGroup)

        // Germany's 16 Bundeslaender must collapse into 1 country group (never 16 flat root entries)
        val germanyGroups = groupsEn.filter { it.countryIsoCode == "DE" }
        assertEquals("Germany must appear as exactly 1 collapsible country group", 1, germanyGroups.size)
        assertEquals(16, germanyGroups.first().regions.size)
        assertTrue(germanyGroups.first().isCollapsibleGroup)
        assertEquals("Baden-Württemberg", germanyGroups.first().regions.first().displayName)
        assertEquals("Thüringen", germanyGroups.first().regions.last().displayName)

        // Single-pack countries without remote subfolder stay 1-tap non-collapsible entries
        val austria = groupsEn.first { it.countryIsoCode == "AT" }
        assertFalse("Austria has no sub-regions and should stay 1-tap", austria.isCollapsibleGroup)

        // Remaining countries (after prioritized index 0) must be sorted alphabetically
        val remainingNames = groupsEn.drop(1).map { it.displayCountry }
        val expectedSorted = remainingNames.sortedWith(String.CASE_INSENSITIVE_ORDER)
        assertEquals("Countries after prioritized country must be sorted A-Z", expectedSorted, remainingNames)

        // German locale localizes country display names (Germany -> Deutschland, France -> Frankreich)
        val groupsDe = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS,
            continent = OfflineMapContinent.EUROPE,
            locale = Locale.GERMAN
        )
        assertEquals("Deutschland", groupsDe.first { it.countryIsoCode == "DE" }.displayCountry)
        assertEquals("Frankreich", groupsDe.first { it.countryIsoCode == "FR" }.displayCountry)
    }

    @Test
    fun catalog_recommendsByGpsFirstAndFallsBackToDeviceLocaleWhenGpsUnavailable() {
        // 1. Valid GPS coordinate in Beijing -> LOCATION recommendation for China
        val beijing = OfflineMapCatalog.recommendRegions(
            latitude = 39.9042,
            longitude = 116.4074,
            locale = Locale.GERMANY
        )
        assertEquals(OfflineMapRecommendationSource.LOCATION, beijing.source)
        assertEquals("CN", beijing.prioritizedCountryIso)
        assertTrue(beijing.regions.any { it.id == "as_china_beijing" })

        // 2. GPS unavailable + fr_FR locale -> LOCALE fallback for France (never hardcoded Munich!)
        val frFallback = OfflineMapCatalog.recommendRegions(
            latitude = null,
            longitude = null,
            locale = Locale.FRANCE
        )
        assertEquals(OfflineMapRecommendationSource.LOCALE, frFallback.source)
        assertEquals("FR", frFallback.prioritizedCountryIso)
        assertTrue(frFallback.regions.isNotEmpty())
        assertTrue(frFallback.regions.all { it.countryIsoCode == "FR" })

        // 3. GPS outside static boxes (Antarctica) + ja_JP locale -> LOCALE fallback for Japan
        val jpFallback = OfflineMapCatalog.recommendRegions(
            latitude = -80.0,
            longitude = 0.0,
            locale = Locale.JAPAN
        )
        assertEquals(OfflineMapRecommendationSource.LOCALE, jpFallback.source)
        assertEquals("JP", jpFallback.prioritizedCountryIso)
        assertEquals(listOf("as_japan"), jpFallback.regions.map { it.id })

        // 4. Null Island + zh_CN locale -> LOCALE fallback for China
        val cnFallback = OfflineMapCatalog.recommendRegions(
            latitude = 0.0,
            longitude = 0.0,
            locale = Locale.CHINA
        )
        assertEquals(OfflineMapRecommendationSource.LOCALE, cnFallback.source)
        assertEquals("CN", cnFallback.prioritizedCountryIso)
        assertTrue(cnFallback.regions.any { it.id == "as_china_beijing" })

        // 5. Language-only locale without country tag (Polish "pl") -> LOCALE fallback for Poland
        val plLanguageOnly = OfflineMapCatalog.recommendRegions(
            latitude = null,
            longitude = null,
            locale = Locale.forLanguageTag("pl")
        )
        assertEquals(OfflineMapRecommendationSource.LOCALE, plLanguageOnly.source)
        assertEquals("PL", plLanguageOnly.prioritizedCountryIso)
        assertEquals(listOf("eu_poland"), plLanguageOnly.regions.map { it.id })
    }

    @Test
    fun catalog_liveMapsforgeSlugsAndAfricaCanaryIslandsDoNotAttachEuropeSpainSubfolder() {
        assertEquals("CG", OfflineMapCatalog.resolveCountryIsoForSlug("congo-brazzaville"))
        assertEquals("KM", OfflineMapCatalog.resolveCountryIsoForSlug("comores"))
        assertEquals("WF", OfflineMapCatalog.resolveCountryIsoForSlug("wallis-et-futuna"))
        assertTrue(OfflineMapCatalog.isTerritorialSubRegionSlug("azores"))
        assertTrue(OfflineMapCatalog.isTerritorialSubRegionSlug("canary-islands"))
        assertTrue(OfflineMapCatalog.isTerritorialSubRegionSlug("guernsey-jersey"))
        assertFalse(OfflineMapCatalog.isTerritorialSubRegionSlug("portugal"))

        // Africa filter with africa/canary-islands.map must NOT attach europe/spain/ subfolder
        val canary = OfflineMapRegion(
            id = "dyn_africa_canary_islands",
            displayName = "Canary Islands",
            continent = OfflineMapContinent.AFRICA,
            country = "Spain",
            relativePath = "africa/canary-islands.map",
            fileName = "canary-islands.map",
            approxSizeMb = 62,
            boundingBox = OfflineMapBounds.UNKNOWN,
            countryIsoCode = "ES",
            isFullCountryPack = false
        )
        val africaGroups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS + canary,
            continent = OfflineMapContinent.AFRICA,
            locale = Locale.ENGLISH
        )
        val canaryGroup = africaGroups.first { it.countryIsoCode == "ES" }
        assertNull(
            "Africa continent filter must NOT attach europe/spain/ subfolder to Canary Islands",
            canaryGroup.remoteSubfolderPath
        )
        assertFalse("Canary Islands under Africa stays a 1-tap row", canaryGroup.isCollapsibleGroup)
        assertFalse(canaryGroup.regions.first().isFullCountryPack)
    }

    @Test
    fun catalog_subRegionDisplayNameStripsRedundantCountryPrefix() {
        assertEquals("Alsace", OfflineMapCatalog.findById("eu_france_alsace")!!.subRegionDisplayName())
        assertEquals("California", OfflineMapCatalog.findById("na_us_california")!!.subRegionDisplayName())
        assertEquals("Beijing", OfflineMapCatalog.findById("as_china_beijing")!!.subRegionDisplayName())
        assertEquals("Bayern", OfflineMapCatalog.findById("de_bayern")!!.subRegionDisplayName())
    }

    @Test
    fun catalog_germanyAndEuropeanContourPacksUseTrustedFreizeitkarteHttpsUrlsWhileWorldwideUsesMapsforge() {
        val germanStates = OfflineMapCatalog.ALL_REGIONS.filter { it.countryIsoCode == "DE" }
        assertEquals("All 16 German Bundeslaender must be present", 16, germanStates.size)
        for (state in germanStates) {
            assertEquals(OfflineMapProvider.FREIZEITKARTE, state.provider)
            assertTrue("${state.id} must declare contour lines", state.hasContourLines)
            assertTrue("${state.id} must download .map.zip archive", state.isZipArchive)
            assertTrue(OfflineMapCatalog.isTrustedFreizeitkarteUrl(state.downloadUrl))
            assertTrue(OfflineMapCatalog.isTrustedMapsforgeUrl(state.downloadUrl))
            assertTrue(state.approxExtractedSizeMb >= state.approxSizeMb)
        }

        val andorra = OfflineMapCatalog.findById("eu_andorra")!!
        assertEquals(OfflineMapProvider.FREIZEITKARTE, andorra.provider)
        assertEquals("https://download.freizeitkarte-osm.de/android/latest/freizeitkarte_and.map.zip", andorra.downloadUrl)
        assertEquals("andorra.map", andorra.fileName)

        // Worldwide non-Europe regions remain on official Mapsforge v5
        val california = OfflineMapCatalog.findById("na_us_california")!!
        assertEquals(OfflineMapProvider.MAPSFORGE, california.provider)
        assertFalse(california.hasContourLines)
        assertFalse(california.isZipArchive)

        // Strict HTTPS allowlist checks for Freizeitkarte URLs & directory
        assertTrue(OfflineMapCatalog.isTrustedFreizeitkarteUrl("https://download.freizeitkarte-osm.de/android/latest/freizeitkarte_aut+.map.zip"))
        assertFalse(OfflineMapCatalog.isTrustedFreizeitkarteUrl("http://download.freizeitkarte-osm.de/android/latest/freizeitkarte_aut+.map.zip"))
        assertFalse(OfflineMapCatalog.isTrustedFreizeitkarteUrl("https://download.freizeitkarte-osm.de/android/latest/freizeitkarte-v5.zip"))
        assertFalse(OfflineMapCatalog.isTrustedFreizeitkarteUrl("https://download.freizeitkarte-osm.de/android/latest/../evil.map.zip"))
        assertFalse(OfflineMapCatalog.isTrustedFreizeitkarteUrl("https://download.freizeitkarte-osm.de/android/latest/freizeitkarte_and.map.zip?x=1"))
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(OfflineMapCatalog.FREIZEITKARTE_LATEST_BASE_URL))
        assertFalse(OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl("http://download.freizeitkarte-osm.de/android/latest/"))
    }

    companion object {
        private const val SYNTHETIC_TRAILING_BYTES = 64

        fun buildSyntheticMapsforgeHeader(
            version: Int = 5,
            fileSizeBytes: Long? = null,
            creationDateMs: Long = 1764028800000L,
            minLat: Double = 47.27,
            minLon: Double = 8.97,
            maxLat: Double = 50.56,
            maxLon: Double = 13.84
        ): ByteArray {
            val resolvedFileSize = fileSizeBytes
                ?: (OfflineMapHeaderParser.MIN_HEADER_PREFIX_BYTES + SYNTHETIC_TRAILING_BYTES).toLong()
            val baos = ByteArrayOutputStream()
            DataOutputStream(baos).use { out ->
                out.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                out.writeInt(80) // header size
                out.writeInt(version)
                out.writeLong(resolvedFileSize)
                out.writeLong(creationDateMs)
                out.writeInt((minLat * 1_000_000.0).toInt())
                out.writeInt((minLon * 1_000_000.0).toInt())
                out.writeInt((maxLat * 1_000_000.0).toInt())
                out.writeInt((maxLon * 1_000_000.0).toInt())
                // Extra trailing header/body bytes
                out.write(ByteArray(SYNTHETIC_TRAILING_BYTES))
            }
            return baos.toByteArray()
        }
    }
}
