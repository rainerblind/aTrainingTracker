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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Pure-JVM verification suite for [OfflineMapPartialDownloadStore] (`.part.meta` JSON persistence,
 * RFC 9110 `Content-Range` & `416` parsing, weak-ETag rejection, and validator matching —
 * `REQ-MAP-072.5`, `TST-MAP-075.5a`, `ATT-9770`).
 */
class OfflineMapPartialDownloadStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun partialMeta_jsonRoundtripPreservesQuotedEtagAndHandlesCorruptFiles() {
        val mapsDir = tempFolder.newFolder("maps_meta")
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "baden-wuerttemberg.map")
        val original = OfflineMapPartialMeta(
            url = "https://download.mapsforge.org/maps/v5/europe/germany/baden-wuerttemberg.map",
            etag = "\"568bf-65b29b1aa3210\"",
            lastModified = "Thu, 10 Sep 2026 23:54:52 GMT",
            totalBytes = 445_644_800L
        )

        assertTrue(OfflineMapPartialDownloadStore.writeMeta(metaFile, original))
        val parsed = OfflineMapPartialDownloadStore.readMeta(metaFile)
        assertEquals(original, parsed)

        // Corrupt JSON must return null safely
        metaFile.writeText("{corrupt-json", Charsets.UTF_8)
        assertNull(OfflineMapPartialDownloadStore.readMeta(metaFile))

        // Missing file must return null
        metaFile.delete()
        assertNull(OfflineMapPartialDownloadStore.readMeta(metaFile))
    }

    @Test
    fun contentRangeParser_validatesStrictBoundsAndUnsatisfiableTotal() {
        val valid = OfflineMapPartialDownloadStore.parseContentRange("bytes 0-63/354495")
        assertNotNull(valid)
        assertEquals(ParsedContentRange(0L, 63L, 354495L), valid)

        val mid = OfflineMapPartialDownloadStore.parseContentRange("BYTES 1024-2047/4096")
        assertEquals(ParsedContentRange(1024L, 2047L, 4096L), mid)

        // Invalid / wildcard / inverted bounds must be rejected
        assertNull(OfflineMapPartialDownloadStore.parseContentRange("bytes 0-63/*"))
        assertNull(OfflineMapPartialDownloadStore.parseContentRange("bytes 100-50/200"))
        assertNull(OfflineMapPartialDownloadStore.parseContentRange("bytes 0-200/200"))
        assertNull(OfflineMapPartialDownloadStore.parseContentRange("items 0-10/20"))
        assertNull(OfflineMapPartialDownloadStore.parseContentRange(null))

        // HTTP 416 Content-Range: bytes */<total>
        assertEquals(354495L, OfflineMapPartialDownloadStore.parseUnsatisfiableTotal("bytes */354495"))
        assertEquals(-1L, OfflineMapPartialDownloadStore.parseUnsatisfiableTotal("bytes */0"))
        assertEquals(-1L, OfflineMapPartialDownloadStore.parseUnsatisfiableTotal("bytes 0-10/20"))
        assertEquals(-1L, OfflineMapPartialDownloadStore.parseUnsatisfiableTotal(null))
    }

    @Test
    fun validatorSelectionAndMatching_rejectsWeakEtagsAndFallsBackToLastModified() {
        val strongMeta = OfflineMapPartialMeta(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            etag = "\"568bf-65b29b1aa3210\"",
            lastModified = "Thu, 10 Sep 2026 23:54:52 GMT",
            totalBytes = 354495L
        )
        assertEquals("\"568bf-65b29b1aa3210\"", OfflineMapPartialDownloadStore.selectIfRangeValidator(strongMeta))
        assertTrue(
            OfflineMapPartialDownloadStore.isMatchingValidator(
                strongMeta,
                responseEtag = "\"568bf-65b29b1aa3210\"",
                responseLastModified = null
            )
        )
        assertFalse(
            OfflineMapPartialDownloadStore.isMatchingValidator(
                strongMeta,
                responseEtag = "\"different-etag\"",
                responseLastModified = "Thu, 10 Sep 2026 23:54:52 GMT"
            )
        )
        assertFalse(
            OfflineMapPartialDownloadStore.isMatchingValidator(
                strongMeta,
                responseEtag = "W/\"568bf-65b29b1aa3210\"",
                responseLastModified = "Thu, 10 Sep 2026 23:54:52 GMT"
            )
        )

        // Weak ETag (W/ and lowercase w/) must be rejected; falls back to Last-Modified
        val weakWithDate = strongMeta.copy(etag = "W/\"weak-tag\"")
        assertEquals("Thu, 10 Sep 2026 23:54:52 GMT", OfflineMapPartialDownloadStore.selectIfRangeValidator(weakWithDate))

        val lowerWeakOnly = strongMeta.copy(etag = "w/\"weak-tag\"", lastModified = null)
        assertNull(OfflineMapPartialDownloadStore.selectIfRangeValidator(lowerWeakOnly))

        // Last-Modified fallback matching when no strong ETag stored
        val dateOnlyMeta = strongMeta.copy(etag = null)
        assertEquals("Thu, 10 Sep 2026 23:54:52 GMT", OfflineMapPartialDownloadStore.selectIfRangeValidator(dateOnlyMeta))
        assertTrue(
            OfflineMapPartialDownloadStore.isMatchingValidator(
                dateOnlyMeta,
                responseEtag = null,
                responseLastModified = "Thu, 10 Sep 2026 23:54:52 GMT"
            )
        )
        assertFalse(
            OfflineMapPartialDownloadStore.isMatchingValidator(
                dateOnlyMeta,
                responseEtag = null,
                responseLastModified = "Fri, 11 Sep 2026 00:00:00 GMT"
            )
        )
    }

    @Test
    fun deletePartialArtifacts_removesBothPartAndMetaInsideMapsDirOnly() {
        val mapsDir = tempFolder.newFolder("maps_cleanup")
        val part = OfflineMapPartialDownloadStore.partFileFor(mapsDir, "monaco.map").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val meta = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "monaco.map").apply { writeText("{}") }
        val outside = File(mapsDir.parentFile, "escape.map.part").apply { writeBytes(byteArrayOf(9)) }

        OfflineMapPartialDownloadStore.deletePartialArtifacts(mapsDir, "monaco.map")
        assertFalse(part.exists())
        assertFalse(meta.exists())

        OfflineMapPartialDownloadStore.deletePartialArtifacts(mapsDir, "../escape.map")
        assertTrue("Path traversal must never touch parent directory", outside.exists())
        outside.delete()
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun writeMetaInternal_preservesExistingMetaOnFallbackFailureAndRecoversOnBakSwap_tstMap087_3() {
        val dir = tempFolder.newFolder("meta_safe_replace")
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(dir, "germany.map")
        val metaA = OfflineMapPartialMeta(
            url = "https://download.mapsforge.org/maps/v5/europe/germany.map",
            etag = "\"etag-a\"",
            lastModified = null,
            totalBytes = 100L
        )
        val metaB = metaA.copy(etag = "\"etag-b\"", totalBytes = 200L)
        assertTrue(OfflineMapPartialDownloadStore.writeMeta(metaFile, metaA))

        // 1. Direct rename fails AND replacement rename fails after moving to .bak -> restores metaA & cleans .tmp
        val failResult = OfflineMapPartialDownloadStore.writeMetaInternal(metaFile, metaB) { src, dst ->
            if (src.name.endsWith(".tmp")) false else src.renameTo(dst)
        }
        assertFalse(failResult)
        assertEquals(metaA, OfflineMapPartialDownloadStore.readMeta(metaFile))
        assertFalse(File(dir, "${metaFile.name}.tmp").exists())
        assertFalse(File(dir, "${metaFile.name}.bak").exists())

        // 2. Direct overwrite rename fails, but reversible .bak swap succeeds -> updates to metaB & cleans temps
        var firstOverwriteAttempt = true
        val swapResult = OfflineMapPartialDownloadStore.writeMetaInternal(metaFile, metaB) { src, dst ->
            if (firstOverwriteAttempt && src.name.endsWith(".tmp") && dst == metaFile) {
                firstOverwriteAttempt = false
                false
            } else {
                src.renameTo(dst)
            }
        }
        assertTrue(swapResult)
        assertEquals(metaB, OfflineMapPartialDownloadStore.readMeta(metaFile))
        assertFalse(File(dir, "${metaFile.name}.tmp").exists())
        assertFalse(File(dir, "${metaFile.name}.bak").exists())
    }
}
