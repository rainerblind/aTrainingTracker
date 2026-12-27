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

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.abs

/**
 * Geographic WGS84 bounding box in decimal degrees (`REQ-MAP-072.1`, `REQ-MAP-072.2`).
 *
 * Shared across `OfflineMapHeaderParser`, `OfflineMapCatalog`, and future pre-ride route coverage
 * verification (`ATT-8172`).
 */
data class OfflineMapBounds(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double
) {
    /** Returns `true` when coordinates are finite, within WGS84 limits, and non-inverted. */
    fun isValid(): Boolean =
        minLat.isFinite() && maxLat.isFinite() &&
            minLon.isFinite() && maxLon.isFinite() &&
            minLat in MIN_LAT..MAX_LAT && maxLat in MIN_LAT..MAX_LAT &&
            minLon in MIN_LON..MAX_LON && maxLon in MIN_LON..MAX_LON &&
            minLat <= maxLat && minLon <= maxLon

    /** Returns `true` if ([lat], [lon]) lies inside or on the border of this bounding box. */
    fun contains(lat: Double, lon: Double): Boolean =
        lat in minLat..maxLat && lon in minLon..maxLon

    /** Returns `true` if this bounding box overlaps [other]. */
    fun intersects(other: OfflineMapBounds): Boolean =
        minLat <= other.maxLat && maxLat >= other.minLat &&
            minLon <= other.maxLon && maxLon >= other.minLon

    /** Approximate degree-squared area for prioritizing narrower regional matches first. */
    fun areaDegSq(): Double = abs(maxLat - minLat) * abs(maxLon - minLon)

    companion object {
        private const val MIN_LAT = -90.0
        private const val MAX_LAT = 90.0
        private const val MIN_LON = -180.0
        private const val MAX_LON = 180.0

        /**
         * Sentinel bounding box for dynamically discovered remote catalog regions whose `.map`
         * header has not been downloaded yet. Always yields [isValid] == `false` so it never
         * matches `(0.0, 0.0)` or route coverage checks.
         */
        val UNKNOWN = OfflineMapBounds(
            minLat = Double.NaN,
            minLon = Double.NaN,
            maxLat = Double.NaN,
            maxLon = Double.NaN
        )
    }
}

/**
 * Parsed metadata extracted from a valid Mapsforge v3–v5 binary `.map` file header (`REQ-MAP-072.1`).
 */
data class OfflineMapHeaderMetadata(
    val fileVersion: Int,
    val fileSizeBytes: Long,
    val creationDateMs: Long,
    val boundingBox: OfflineMapBounds
)

/**
 * Pure-JVM Mapsforge binary `.map` header validator & metadata parser (`REQ-MAP-072.1`).
 *
 * Parses the fixed 60-byte Mapsforge binary prefix (20-byte ASCII magic `"mapsforge binary OSM"`,
 * 4-byte header size, 4-byte version `>= 3`, 8-byte file size, 8-byte creation epoch ms, and
 * 16-byte microdegree bounding box) without touching `AndroidGraphicFactory` or native graphics.
 */
object OfflineMapHeaderParser {
    const val MAGIC_STRING = "mapsforge binary OSM"
    const val MIN_SUPPORTED_VERSION = 3
    const val MAX_SUPPORTED_VERSION = 10
    const val MIN_HEADER_PREFIX_BYTES = 60
    private const val HEADER_SIZE_FIELD_BYTES = 4
    private const val MICRODEGREES_PER_DEGREE = 1_000_000.0
    private val MAGIC_BYTES: ByteArray = MAGIC_STRING.toByteArray(Charsets.US_ASCII)

    /**
     * Validates and parses the Mapsforge binary header from [file], enforcing exact file-length
     * integrity (`file.length() == header.fileSizeBytes`) to reject truncated `.map` files.
     * Returns `null` if [file] is missing, unreadable, truncated, or lacks a valid Mapsforge header.
     */
    @JvmStatic
    fun parse(file: File?): OfflineMapHeaderMetadata? {
        val target = file?.takeIf { it.isFile && it.canRead() }
        val actualLength = target?.length() ?: 0L
        val parsed = if (target != null && actualLength >= MIN_HEADER_PREFIX_BYTES) {
            runCatching {
                BufferedInputStream(FileInputStream(target), MIN_HEADER_PREFIX_BYTES).use { stream ->
                    parse(stream)
                }
            }.getOrNull()
        } else {
            null
        }
        return parsed?.takeIf { actualLength == it.fileSizeBytes }
    }

    /**
     * Validates and parses the Mapsforge binary header from [inputStream].
     * Returns `null` for any invalid, truncated, or corrupt payload without throwing.
     */
    @JvmStatic
    fun parse(inputStream: InputStream): OfflineMapHeaderMetadata? = runCatching {
        val data = DataInputStream(inputStream)
        val magic = ByteArray(MAGIC_BYTES.size)
        data.readFully(magic)
        val headerSize = data.readInt()
        val fileVersion = data.readInt()
        val fileSize = data.readLong()
        val creationDateMs = data.readLong()
        val bounds = OfflineMapBounds(
            minLat = data.readInt() / MICRODEGREES_PER_DEGREE,
            minLon = data.readInt() / MICRODEGREES_PER_DEGREE,
            maxLat = data.readInt() / MICRODEGREES_PER_DEGREE,
            maxLon = data.readInt() / MICRODEGREES_PER_DEGREE
        )
        val minHeaderSize = MIN_HEADER_PREFIX_BYTES - MAGIC_BYTES.size - HEADER_SIZE_FIELD_BYTES
        val validHeader = magic.contentEquals(MAGIC_BYTES) &&
            headerSize >= minHeaderSize &&
            fileVersion in MIN_SUPPORTED_VERSION..MAX_SUPPORTED_VERSION
        val validMeta = fileSize >= MIN_HEADER_PREFIX_BYTES && creationDateMs > 0L && bounds.isValid()
        if (validHeader && validMeta) {
            OfflineMapHeaderMetadata(
                fileVersion = fileVersion,
                fileSizeBytes = fileSize,
                creationDateMs = creationDateMs,
                boundingBox = bounds
            )
        } else {
            null
        }
    }.getOrNull()

    /** Convenience predicate returning `true` iff [file] has a valid Mapsforge binary header. */
    @JvmStatic
    fun isValidMapFile(file: File?): Boolean = parse(file) != null
}
