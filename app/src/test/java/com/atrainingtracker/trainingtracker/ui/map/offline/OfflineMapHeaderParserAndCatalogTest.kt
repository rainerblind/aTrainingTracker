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
        assertEquals("imported_map.map", OfflineMapStorage.sanitizeMapFileName("   "))
        assertEquals("imported_map.map", OfflineMapStorage.sanitizeMapFileName("..."))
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
