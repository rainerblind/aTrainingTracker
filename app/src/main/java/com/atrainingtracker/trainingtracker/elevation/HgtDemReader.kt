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

package com.atrainingtracker.trainingtracker.elevation

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * Pure-JVM random-access reader for standard 1°×1° SRTM / Sonny / Copernicus `.hgt` DEM tiles
 * (`REQ-MAP-080.1`, `ATT-10046`): supports SRTM3 (`1201×1201 × 2 = 2,884,802` B) and SRTM1/Sonny
 * (`3601×3601 × 2 = 25,934,402` B) big-endian signed `Int16` row-major north-to-south files using
 * `O(1)` 4-corner `RandomAccessFile.use {}` reads (`<= 8` B, zero 25 MB buffer, zero FD leaks).
 */
object HgtDemReader {
    const val SRTM3_SAMPLES_PER_SIDE: Int = 1201
    const val SRTM3_FILE_SIZE_BYTES: Long = 1201L * 1201L * 2L
    const val SRTM1_SAMPLES_PER_SIDE: Int = 3601
    const val SRTM1_FILE_SIZE_BYTES: Long = 3601L * 3601L * 2L
    const val VOID_VALUE: Short = Short.MIN_VALUE

    private const val MIN_LATITUDE = -90.0
    private const val MAX_LATITUDE = 90.0
    private const val MIN_LONGITUDE = -180.0
    private const val MAX_LONGITUDE = 180.0
    private const val MIN_LAT_FLOOR = -90
    private const val MAX_LAT_FLOOR = 89
    private const val MIN_LON_FLOOR = -180
    private const val MAX_LON_FLOOR = 179
    private const val BYTES_PER_SAMPLE = 2L
    private const val SINGLE_SAMPLE_BYTES = 2
    private const val PAIR_SAMPLE_BYTES = 4
    private const val CORNER_COUNT = 4
    private const val SRTM1_ARC_SECONDS = 1
    private const val SRTM3_ARC_SECONDS = 3
    private const val BYTE_MASK = 0xFF
    private const val HIGH_BYTE_SHIFT = 8
    private const val MIN_INTERPOLATION_WEIGHT = 1e-9

    /** Supported standard 1°×1° `.hgt` grid resolutions keyed by exact uncompressed byte length. */
    enum class HgtResolution(val samplesPerSide: Int, val fileSizeBytes: Long, val arcSeconds: Int) {
        SRTM1(SRTM1_SAMPLES_PER_SIDE, SRTM1_FILE_SIZE_BYTES, SRTM1_ARC_SECONDS),
        SRTM3(SRTM3_SAMPLES_PER_SIDE, SRTM3_FILE_SIZE_BYTES, SRTM3_ARC_SECONDS);

        companion object {
            @JvmStatic
            fun fromFileSize(sizeBytes: Long): HgtResolution? = when (sizeBytes) {
                SRTM1_FILE_SIZE_BYTES -> SRTM1
                SRTM3_FILE_SIZE_BYTES -> SRTM3
                else -> null
            }
        }
    }

    /** Returns `true` when [latitude] ∈ `[-90, 90]` and [longitude] ∈ `[-180, 180]` are finite. */
    @JvmStatic
    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean {
        val finite = latitude.isFinite() && longitude.isFinite()
        val inBounds = latitude in MIN_LATITUDE..MAX_LATITUDE && longitude in MIN_LONGITUDE..MAX_LONGITUDE
        return finite && inBounds
    }

    /**
     * Resolves the canonical uppercase 1°×1° `.hgt` tile filename using south/west floor semantics
     * (`-0.5° -> S01/W001`, clamping `+90°/+180°` into `N89`/`E179`), or `null` if invalid.
     */
    @JvmStatic
    fun tileNameFor(latitude: Double, longitude: Double): String? {
        if (!isValidCoordinate(latitude, longitude)) return null
        val latFloor = floor(latitude).toInt().coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
        val lonFloor = floor(longitude).toInt().coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
        val latChar = if (latFloor >= 0) 'N' else 'S'
        val lonChar = if (lonFloor >= 0) 'E' else 'W'
        return String.format(Locale.ROOT, "%c%02d%c%03d.hgt", latChar, abs(latFloor), lonChar, abs(lonFloor))
    }

    /** Looks up bilinearly interpolated terrain elevation in meters from [context]'s DEM store. */
    @JvmStatic
    fun readElevation(context: Context?, latitude: Double, longitude: Double): Double? {
        val tileName = tileNameFor(latitude, longitude)
        val file = tileName?.let { OfflineDemStorage.findTileFile(context, it) }
        return file?.let { readElevationFromFile(it, latitude, longitude) }
    }

    /** Pure-JVM lookup resolving a single coordinate from a flat `.hgt` [directory]. */
    @JvmStatic
    fun readElevationFromDirectory(directory: File?, latitude: Double, longitude: Double): Double? {
        val tileName = directory?.let { tileNameFor(latitude, longitude) }
        val file = tileName?.let { OfflineDemStorage.findTileFileInDirectory(directory, it) }
        return file?.let { readElevationFromFile(it, latitude, longitude) }
    }

    /** Reads bilinearly interpolated elevation directly from [file] via `RandomAccessFile.use {}`. */
    @JvmStatic
    fun readElevationFromFile(file: File, latitude: Double, longitude: Double): Double? {
        val resolution = if (isValidCoordinate(latitude, longitude) && file.isFile) {
            HgtResolution.fromFileSize(file.length())
        } else {
            null
        } ?: return null
        val rowBuffer = ByteArray(PAIR_SAMPLE_BYTES)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                readPointFromOpenFile(raf, resolution, latitude, longitude, rowBuffer)
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    /** Batch-resolves [coordinates], opening each covered `.hgt` file strictly once per batch. */
    @JvmStatic
    fun readElevationsBatch(context: Context?, coordinates: List<LatLng>): List<Double?> {
        if (coordinates.isEmpty()) return emptyList()
        val demDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = false)
        return if (demDir == null) {
            List(coordinates.size) { null }
        } else {
            readElevationsBatchFromDirectory(demDir, coordinates)
        }
    }

    /** Pure-JVM tile-grouped batch lookup against [directory]. */
    @JvmStatic
    fun readElevationsBatchFromDirectory(directory: File?, coordinates: List<LatLng>): List<Double?> {
        val results = arrayOfNulls<Double>(coordinates.size)
        if (coordinates.isEmpty() || directory == null) return results.toList()

        val indicesByTile = LinkedHashMap<String, MutableList<Int>>()
        for (i in coordinates.indices) {
            tileNameFor(coordinates[i].latitude, coordinates[i].longitude)?.let { name ->
                indicesByTile.getOrPut(name) { mutableListOf() }.add(i)
            }
        }
        val rowBuffer = ByteArray(PAIR_SAMPLE_BYTES)
        for ((tileName, indices) in indicesByTile) {
            readTileBatch(directory, tileName, coordinates, indices, rowBuffer, results)
        }
        return results.toList()
    }

    private fun readTileBatch(
        directory: File,
        tileName: String,
        coordinates: List<LatLng>,
        indices: List<Int>,
        rowBuffer: ByteArray,
        results: Array<Double?>
    ) {
        val file = OfflineDemStorage.findTileFileInDirectory(directory, tileName)
        val resolution = file?.let { HgtResolution.fromFileSize(it.length()) }
        if (file == null || resolution == null) return
        try {
            RandomAccessFile(file, "r").use { raf ->
                for (idx in indices) {
                    val pt = coordinates[idx]
                    results[idx] = readPointFromOpenFile(raf, resolution, pt.latitude, pt.longitude, rowBuffer)
                }
            }
        } catch (_: IOException) {
            // Leave uncovered indices null for downstream fallback
        } catch (_: SecurityException) {
            // Leave uncovered indices null for downstream fallback
        }
    }

    @Throws(IOException::class)
    private fun readPointFromOpenFile(
        raf: RandomAccessFile,
        resolution: HgtResolution,
        latitude: Double,
        longitude: Double,
        rowBuffer: ByteArray
    ): Double? {
        val latFloor = floor(latitude).toInt().coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
        val lonFloor = floor(longitude).toInt().coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
        val dim = resolution.samplesPerSide
        val maxIdx = dim - 1
        val maxIdxD = maxIdx.toDouble()

        val fracLat = (latitude - latFloor).coerceIn(0.0, 1.0)
        val fracLon = (longitude - lonFloor).coerceIn(0.0, 1.0)
        // Guard against IEEE-754 edge rounding (e.g., 48.0 - 1e-16)
        val rowFloat = ((1.0 - fracLat) * maxIdxD).coerceIn(0.0, maxIdxD)
        val colFloat = (fracLon * maxIdxD).coerceIn(0.0, maxIdxD)

        val r0 = floor(rowFloat).toInt().coerceIn(0, maxIdx)
        val r1 = (r0 + 1).coerceAtMost(maxIdx)
        val c0 = floor(colFloat).toInt().coerceIn(0, maxIdx)
        val c1 = (c0 + 1).coerceAtMost(maxIdx)
        val dr = (rowFloat - r0).coerceIn(0.0, 1.0)
        val dc = (colFloat - c0).coerceIn(0.0, 1.0)

        val readBytes = if (c1 == c0) SINGLE_SAMPLE_BYTES else PAIR_SAMPLE_BYTES
        raf.seek((r0.toLong() * dim + c0) * BYTES_PER_SAMPLE)
        raf.readFully(rowBuffer, 0, readBytes)
        val z00 = decodeBeInt16(rowBuffer, 0)
        val z01 = if (c1 == c0) z00 else decodeBeInt16(rowBuffer, SINGLE_SAMPLE_BYTES)
        val z10: Short
        val z11: Short
        if (r1 == r0) {
            z10 = z00; z11 = z01
        } else {
            raf.seek((r1.toLong() * dim + c0) * BYTES_PER_SAMPLE)
            raf.readFully(rowBuffer, 0, readBytes)
            z10 = decodeBeInt16(rowBuffer, 0)
            z11 = if (c1 == c0) z10 else decodeBeInt16(rowBuffer, SINGLE_SAMPLE_BYTES)
        }
        return interpolateFourCorners(shortArrayOf(z00, z01, z10, z11), dr, dc)
    }

    private fun decodeBeInt16(buf: ByteArray, off: Int): Short =
        (((buf[off].toInt() and BYTE_MASK) shl HIGH_BYTE_SHIFT) or (buf[off + 1].toInt() and BYTE_MASK)).toShort()

    private fun interpolateFourCorners(corners: ShortArray, dr: Double, dc: Double): Double? {
        val weights = doubleArrayOf((1.0 - dr) * (1.0 - dc), (1.0 - dr) * dc, dr * (1.0 - dc), dr * dc)
        var weightedSum = 0.0
        var weightSum = 0.0
        var validSum = 0.0
        var validCount = 0
        for (i in 0 until CORNER_COUNT) {
            if (corners[i] != VOID_VALUE) {
                val v = corners[i].toDouble()
                weightedSum += weights[i] * v
                weightSum += weights[i]
                validSum += v
                validCount++
            }
        }
        val result = when {
            validCount == 0 -> null
            weightSum > MIN_INTERPOLATION_WEIGHT -> weightedSum / weightSum
            else -> validSum / validCount
        }
        return result?.takeIf { it.isFinite() }
    }
}
