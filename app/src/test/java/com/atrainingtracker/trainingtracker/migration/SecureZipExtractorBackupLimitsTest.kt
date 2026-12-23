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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.migration

import android.util.Log
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM verification suite for separated `.attbackup` multi-GB extraction ceilings,
 * dynamic destination usable-space headroom bounding, tight workout `.zip` retention,
 * and preserved Zip-Bomb / sandbox defenses (`REQ-MIG-072`, `TST-MIG-072`, `ATT-10677`).
 */
class SecureZipExtractorBackupLimitsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var originalUsableSpaceProvider: (File) -> Long

    @Before
    fun setUp() {
        originalUsableSpaceProvider = SecureZipExtractor.usableSpaceProvider
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0
    }

    @After
    fun tearDown() {
        SecureZipExtractor.usableSpaceProvider = originalUsableSpaceProvider
        unmockkAll()
    }

    private fun createZip(file: File, entries: List<Pair<String, ByteArray>>) {
        file.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(file))).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    /**
     * Builds a deterministic ~4:1 compressible SQLite-like payload (32-byte mixed random/zero pages)
     * exceeding MIN_BYTES_FOR_RATIO_CHECK (10 MiB) without allocating multi-GB RAM.
     */
    private fun writeRealisticTwelveMiBBackup(archiveFile: File): Long {
        val pageSize = 4096
        val totalPages = 3072 // 12 MiB
        val rng = Random(10677L)
        val page = ByteArray(pageSize)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(archiveFile))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSamples.db"))
            repeat(totalPages) {
                page.fill(0)
                // ~25% pseudo-random bytes per 4 KiB page -> ~3.5x-4.5x realistic SQLite deflate ratio
                val randomSlice = ByteArray(1024).also { rng.nextBytes(it) }
                System.arraycopy(randomSlice, 0, page, 0, randomSlice.size)
                zos.write(page)
            }
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            zos.write("valid-summaries-header".toByteArray())
            zos.closeEntry()
        }
        return totalPages.toLong() * pageSize.toLong()
    }

    @Test
    @Tst("TST-MIG-072.1")
    fun separatedBackupVsWorkoutCeilings_acceptRealWorldMultiGbBackupAndRejectWorkoutZip() {
        val giB = 1024L * 1024L * 1024L
        assertEquals(4L * giB, SecureZipExtractor.MAX_BACKUP_SINGLE_FILE_BYTES)
        assertEquals(8L * giB, SecureZipExtractor.MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES)
        assertEquals(512L * 1024L * 1024L, SecureZipExtractor.MAX_SINGLE_FILE_BYTES)
        assertEquals(1L * giB, SecureZipExtractor.MAX_TOTAL_UNCOMPRESSED_BYTES)

        // Exact observed Pixel 10 production .attbackup metrics (ATT-10677 / ATT-8434)
        val observedSamplesBytes = 1_258_962_944L // 1.17 GiB (> 512 MiB)
        val observedTotalBytes = 1_314_237_286L // 1.22 GiB (> 1 GiB)
        val observedCompressedBytes = 318_923_449L // ~304 MiB (~4.12:1 compression ratio)

        val destDir = tempFolder.newFolder("pixel10_dest")
        SecureZipExtractor.usableSpaceProvider = { 64L * giB }
        val backupLimits = SecureZipExtractor.resolveBackupLimits(destDir)
        assertFalse(backupLimits.singleFileStorageBounded)
        assertFalse(backupLimits.totalStorageBounded)

        // Legitimate 1.26 GB WorkoutSamples.db + 1.31 GB total at ~4.12:1 passes under .attbackup defaults
        SecureZipExtractor.validateStreamingLimits(
            singleFileBytes = observedSamplesBytes,
            totalBytesRead = observedTotalBytes,
            entryCompressedDelta = observedCompressedBytes,
            archiveCompressedLength = observedCompressedBytes,
            rawName = "databases/WorkoutSamples.db",
            limits = backupLimits
        )

        // Exact same > 512 MiB payload MUST still be rejected under tight workout .zip defaults
        val workoutLimits = SecureZipExtractor.resolveWorkoutLimits()
        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = observedSamplesBytes,
                totalBytesRead = observedTotalBytes,
                entryCompressedDelta = observedCompressedBytes,
                archiveCompressedLength = observedCompressedBytes,
                rawName = "huge_workout.fit",
                limits = workoutLimits
            )
            fail("Workout .zip limits must reject > 512 MiB single file")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Single file size limit exceeded") == true)
            assertFalse(e.message?.contains("bounded by available storage") == true)
        }

        // End-to-end real ZIP extraction above 10 MiB ratio floor with realistic ~4:1 SQLite compression
        val realArchive = File(tempFolder.root, "realistic_12mib.attbackup")
        val expectedSamplesLen = writeRealisticTwelveMiBBackup(realArchive)
        val extractDest = File(tempFolder.root, "extract_12mib")
        SecureZipExtractor.extractBackupArchive(realArchive, extractDest)
        assertEquals(expectedSamplesLen, File(extractDest, "databases/WorkoutSamples.db").length())
        assertEquals("valid-summaries-header", File(extractDest, "databases/WorkoutSummaries.db").readText())
    }

    @Test
    @Tst("TST-MIG-072.2")
    fun dynamicUsableSpaceHeadroom_clampsBudgetPerLimitPurgesDestAndHandlesProviderFailures() {
        val miB = 1024L * 1024L
        val giB = 1024L * miB
        val destDir = tempFolder.newFolder("space_dest")

        // 1. Unknown/zero usable space falls back safely to configured static ceiling
        assertEquals(8L * giB, SecureZipExtractor.computeEffectiveTotalLimit(8L * giB, 0L))
        assertEquals(8L * giB, SecureZipExtractor.computeEffectiveTotalLimit(8L * giB, -1L))

        // 2. 6 GiB free: total is storage-bounded (~5.94 GiB < 8 GiB), single stays at static 4 GiB!
        SecureZipExtractor.usableSpaceProvider = { 6L * giB }
        val sixGiBLimits = SecureZipExtractor.resolveBackupLimits(destDir)
        assertEquals(6L * giB - 64L * miB, sixGiBLimits.maxTotalUncompressedBytes)
        assertEquals(4L * giB, sixGiBLimits.maxSingleFileBytes)
        assertTrue("Total cap must be flagged storage-bounded", sixGiBLimits.totalStorageBounded)
        assertFalse("4 GiB single cap is NOT clamped on 6 GiB free", sixGiBLimits.singleFileStorageBounded)

        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = 4L * giB + 1L,
                totalBytesRead = 4L * giB + 1L,
                entryCompressedDelta = 1L * giB,
                archiveCompressedLength = 1L * giB,
                rawName = "databases/WorkoutSamples.db",
                limits = sixGiBLimits
            )
            fail("4 GiB + 1 B single file must fail")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Single file size limit exceeded") == true)
            assertFalse(
                "Single-file violation on 6 GiB free must NOT claim storage-bounded",
                e.message?.contains("bounded by available storage") == true
            )
        }

        // 3. 1 GiB free vs 1.26 GB Pixel 10 DB: both total and single clamp to 960 MiB & reject
        SecureZipExtractor.usableSpaceProvider = { 1L * giB }
        val oneGiBLimits = SecureZipExtractor.resolveBackupLimits(destDir)
        assertEquals(1L * giB - 64L * miB, oneGiBLimits.maxTotalUncompressedBytes)
        assertEquals(1L * giB - 64L * miB, oneGiBLimits.maxSingleFileBytes)
        assertTrue(oneGiBLimits.totalStorageBounded)
        assertTrue(oneGiBLimits.singleFileStorageBounded)
        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = 1_258_962_944L,
                totalBytesRead = 1_258_962_944L,
                entryCompressedDelta = 318_923_449L,
                archiveCompressedLength = 318_923_449L,
                rawName = "databases/WorkoutSamples.db",
                limits = oneGiBLimits
            )
            fail("1.26 GB entry on 1 GiB free storage must be rejected")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("bounded by available storage") == true)
        }

        // 4. Real ZIP extraction on non-existent destDir creates dir before querying usableSpace & purges on cap hit
        val smallArchive = File(tempFolder.root, "small_storage_test.attbackup")
        createZip(smallArchive, listOf("databases/WorkoutSamples.db" to ByteArray(16 * 1024) { 0x5A }))
        val uncreatedDest = File(tempFolder.root, "fresh_nonexistent_stage")
        assertFalse(uncreatedDest.exists())
        var queriedDirExisted = false
        SecureZipExtractor.usableSpaceProvider = { dir ->
            queriedDirExisted = dir.exists() && dir.isDirectory
            8L * 1024L // 8 KiB free -> 10% headroom = 819 B -> budget ~7.2 KiB < 16 KiB payload
        }
        try {
            SecureZipExtractor.extractBackupArchive(smallArchive, uncreatedDest)
            fail("Must reject extraction exceeding available storage headroom")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("bounded by available storage") == true)
        }
        assertTrue("destDir must be created before usableSpaceProvider query", queriedDirExisted)
        assertFalse("destDir must be purged on storage-headroom rejection", uncreatedDest.exists())

        // 5. Unexpected exception inside usableSpaceProvider still purges destDir
        val providerFailDest = File(tempFolder.root, "provider_fail_stage")
        SecureZipExtractor.usableSpaceProvider = { throw IllegalStateException("Simulated StatFs failure") }
        try {
            SecureZipExtractor.extractBackupArchive(smallArchive, providerFailDest)
            fail("Must propagate usableSpaceProvider failure")
        } catch (e: IllegalStateException) {
            assertTrue(e.message?.contains("Simulated StatFs failure") == true)
        }
        assertFalse("destDir must be purged even when usableSpaceProvider throws", providerFailDest.exists())
    }

    @Test
    @Tst("TST-MIG-072.3")
    fun raisedBackupLimits_preserveAllZipBombCeilingEntryCountAndSandboxDefenses() {
        val giB = 1024L * 1024L * 1024L
        val destDir = tempFolder.newFolder("sec_dest")
        SecureZipExtractor.usableSpaceProvider = { 64L * giB }
        val limits = SecureZipExtractor.resolveBackupLimits(destDir)

        // 1. > 4 GiB single file rejected
        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = 4L * giB + 1L,
                totalBytesRead = 4L * giB + 1L,
                entryCompressedDelta = 1L * giB,
                archiveCompressedLength = 1L * giB,
                rawName = "databases/WorkoutSamples.db",
                limits = limits
            )
            fail("Must reject > 4 GiB single file")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Single file size limit exceeded") == true)
        }

        // 2. > 8 GiB total uncompressed rejected across multiple <= 4 GiB entries
        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = 2L * giB,
                totalBytesRead = 8L * giB + 1L,
                entryCompressedDelta = 512L * 1024L * 1024L,
                archiveCompressedLength = 2L * giB,
                rawName = "databases/WorkoutRr.db",
                limits = limits
            )
            fail("Must reject > 8 GiB total uncompressed size")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Total uncompressed archive size limit exceeded") == true)
        }

        // 3. 1.26 GB entry with > 100.0:1 ratio bomb rejected
        try {
            SecureZipExtractor.validateStreamingLimits(
                singleFileBytes = 1_258_962_944L,
                totalBytesRead = 1_258_962_944L,
                entryCompressedDelta = 10_000_000L, // ~125.9:1 > 100.0:1
                archiveCompressedLength = 10_000_000L,
                rawName = "databases/WorkoutSamples.db",
                limits = limits
            )
            fail("Must reject > 100.0:1 compression ratio")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("compression ratio", ignoreCase = true) == true)
        }

        // 4. Real ZIP custom single-file, total-byte, and entry-count caps purge destDir
        val multiEntryZip = File(tempFolder.root, "multi_entry.attbackup")
        createZip(
            multiEntryZip,
            listOf(
                "databases/a.db" to ByteArray(4096) { 0x11 },
                "databases/b.db" to ByteArray(4096) { 0x22 },
                "databases/c.db" to ByteArray(4096) { 0x33 }
            )
        )

        val singleCapDest = File(tempFolder.root, "single_cap_dest")
        try {
            SecureZipExtractor.extractBackupArchive(
                backupFile = multiEntryZip,
                destDir = singleCapDest,
                maxSingleFileBytes = 2048L
            )
            fail("Must reject entry exceeding custom maxSingleFileBytes")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Single file size limit exceeded") == true)
        }
        assertFalse(singleCapDest.exists())

        val totalCapDest = File(tempFolder.root, "total_cap_dest")
        try {
            SecureZipExtractor.extractBackupArchive(
                backupFile = multiEntryZip,
                destDir = totalCapDest,
                maxSingleFileBytes = 8192L,
                maxTotalUncompressedBytes = 10_000L
            )
            fail("Must reject archive exceeding custom maxTotalUncompressedBytes")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Total uncompressed archive size limit exceeded") == true)
        }
        assertFalse(totalCapDest.exists())

        val entryCapDest = File(tempFolder.root, "entry_cap_dest")
        try {
            SecureZipExtractor.extractBackupArchive(
                backupFile = multiEntryZip,
                destDir = entryCapDest,
                maxEntryCount = 2
            )
            fail("Must reject archive exceeding maxEntryCount")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("Archive entry limit exceeded") == true)
        }
        assertFalse(entryCapDest.exists())

        // 5. Real 11 MiB zero-filled ~1000:1 Zip-Bomb rejected with destDir purge under default backup limits
        val bombZip = File(tempFolder.root, "zero_bomb_11mib.attbackup")
        val oneMiB = ByteArray(1024 * 1024)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(bombZip))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSamples.db"))
            repeat(11) { zos.write(oneMiB) }
            zos.closeEntry()
        }
        val bombDest = File(tempFolder.root, "bomb_dest")
        try {
            SecureZipExtractor.extractBackupArchive(bombZip, bombDest)
            fail("Must reject 11 MiB ~1000:1 Zip-Bomb")
        } catch (e: SecurityException) {
            assertTrue(e.message?.contains("compression ratio", ignoreCase = true) == true)
        }
        assertFalse("Destination must be purged after Zip-Bomb rejection", bombDest.exists())
    }
}
