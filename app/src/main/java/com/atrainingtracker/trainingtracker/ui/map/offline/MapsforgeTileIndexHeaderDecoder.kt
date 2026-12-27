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

import org.mapsforge.core.util.MercatorProjection
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private const val READER_BYTE_MASK = 0xFF
private const val READER_LONG_BYTE_MASK = 0xFFL
private const val READER_VBE_CONTINUATION_BIT = 0x80
private const val READER_VBE_PAYLOAD_MASK = 0x7F
private const val READER_VBE_FIFTH_BYTE_OVERFLOW_MASK = 0xF8
private const val READER_VBE_SHIFT_STEP = 7
private const val READER_VBE_MAX_SHIFT = 28
private const val READER_BITS_PER_BYTE = 8
private const val READER_INT_BYTES = 4
private const val READER_SHORT_BYTES = 2
private const val READER_LONG_BYTES = 8

/**
 * Pure-JVM Mapsforge v3–v5 binary `.map` header & sub-file index decoder backing
 * [OfflineMapTileIndexReader] (`REQ-MAP-074.1`, `REQ-MAP-089.2`, `ATT-9863`, `ATT-10169`).
 */
internal object MapsforgeTileIndexHeaderDecoder {
    private const val MAGIC_BYTES_LENGTH = 20
    private const val HEADER_SIZE_FIELD_BYTES = 4
    private const val MIN_REMAINING_HEADER_BYTES = 70
    private const val MAX_REMAINING_HEADER_BYTES = 1_000_000
    private const val MIN_SUPPORTED_VERSION = 3
    private const val MAX_SUPPORTED_VERSION = 5
    private const val MICRODEGREES_PER_DEGREE = 1_000_000.0
    private const val MERCATOR_PROJECTION = "Mercator"
    private const val FLAG_DEBUG = 0x80
    private const val FLAG_START_POSITION = 0x40
    private const val FLAG_START_ZOOM = 0x20
    private const val FLAG_LANGUAGES = 0x10
    private const val FLAG_COMMENT = 0x08
    private const val FLAG_CREATED_BY = 0x04
    private const val START_POSITION_BYTES = 8
    private const val INDEX_DEBUG_SIGNATURE_BYTES = 16L
    private const val BYTES_PER_INDEX_ENTRY = 5L
    private const val MAX_ZOOM_LEVEL = 22
    private const val MAX_BASE_ZOOM_LEVEL = 20
    private const val INT_BYTES = 4

    private val MAGIC_BYTES: ByteArray =
        OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII)

    private val PREFERRED_BASE_ZOOMS = intArrayOf(14, 13, 15, 12, 16)

    private data class WayTagClassification(
        val isBackgroundWayTag: BooleanArray,
        val isNavigableWayTag: BooleanArray
    )

    private data class FixedHeaderFields(
        val fileVersion: Int,
        val bounds: OfflineMapBounds
    )

    private data class RawSubFileFields(
        val baseZoom: Int,
        val zoomMin: Int,
        val zoomMax: Int,
        val startAddr: Long,
        val subFileSize: Long
    )

    fun parseHeader(file: File): OfflineMapTileIndexHeader? =
        runCatching {
            val actualLength = file.length()
            RandomAccessFile(file, "r").use { raf ->
                parseHeaderFromChannel(raf.channel, actualLength)
            }
        }.getOrNull()

    private fun parseHeaderFromChannel(
        channel: FileChannel,
        actualLength: Long
    ): OfflineMapTileIndexHeader? {
        val prefix = ByteArray(MAGIC_BYTES_LENGTH + HEADER_SIZE_FIELD_BYTES)
        val hasValidMagic = readFullyChannel(channel, 0L, ByteBuffer.wrap(prefix)) &&
            prefix.copyOfRange(0, MAGIC_BYTES_LENGTH).contentEquals(MAGIC_BYTES)
        val remainingHeaderSize = if (hasValidMagic) {
            readUnsignedBigEndianLong(prefix, MAGIC_BYTES_LENGTH, INT_BYTES).toInt()
        } else {
            -1
        }
        val headerStart = (MAGIC_BYTES_LENGTH + HEADER_SIZE_FIELD_BYTES).toLong()
        val validSize = remainingHeaderSize in MIN_REMAINING_HEADER_BYTES..MAX_REMAINING_HEADER_BYTES &&
            headerStart + remainingHeaderSize.toLong() <= actualLength
        if (!validSize) return null

        val headerBytes = ByteArray(remainingHeaderSize)
        return if (readFullyChannel(channel, headerStart, ByteBuffer.wrap(headerBytes))) {
            decodeHeaderPayload(MapsforgeBinaryReader(headerBytes), actualLength)
        } else {
            null
        }
    }

    private fun decodeHeaderPayload(
        reader: MapsforgeBinaryReader,
        actualLength: Long
    ): OfflineMapTileIndexHeader? {
        val fixed = parseRequiredFixedFields(reader, actualLength)
        val isDebugFile = if (fixed != null) parseOptionalFields(reader) else null
        val poiOk = isDebugFile != null && skipPoiTags(reader)
        val wayTagClasses = if (poiOk) readWayTagClassification(reader) else null
        val subFiles = if (fixed != null && isDebugFile != null && wayTagClasses != null) {
            readSubFiles(reader, actualLength, isDebugFile, fixed.bounds)
        } else {
            null
        }
        val coverageSubFile = subFiles?.let(::selectCoverageSubFile)
        val hasCoreFields = fixed != null && isDebugFile != null
        val hasIndexFields = wayTagClasses != null && coverageSubFile != null
        return if (hasCoreFields && hasIndexFields) {
            OfflineMapTileIndexHeader(
                fileVersion = fixed.fileVersion,
                fileSizeBytes = actualLength,
                isDebugFile = isDebugFile,
                boundingBox = fixed.bounds,
                coverageSubFile = coverageSubFile,
                isBackgroundWayTag = wayTagClasses.isBackgroundWayTag,
                isNavigableWayTag = wayTagClasses.isNavigableWayTag
            )
        } else {
            null
        }
    }

    private fun parseRequiredFixedFields(
        reader: MapsforgeBinaryReader,
        actualLength: Long
    ): FixedHeaderFields? {
        val fileVersion = reader.readInt()
        val fileSize = reader.readLong()
        val creationDateMs = reader.readLong()
        val bounds = readBoundingBox(reader)
        val tilePixelSize = reader.readUShort()
        val projection = reader.readUtf8String()

        val validVersion = fileVersion != null && fileVersion in MIN_SUPPORTED_VERSION..MAX_SUPPORTED_VERSION
        val validDate = creationDateMs != null && creationDateMs > 0L
        val validMeta = validVersion && fileSize == actualLength && validDate
        val validTile = tilePixelSize != null && tilePixelSize > 0
        val validMap = bounds?.isValid() == true && validTile && projection == MERCATOR_PROJECTION
        return if (validMeta && validMap) FixedHeaderFields(fileVersion, bounds) else null
    }

    private fun readBoundingBox(reader: MapsforgeBinaryReader): OfflineMapBounds? {
        val minLatMicro = reader.readInt()
        val minLonMicro = reader.readInt()
        val maxLatMicro = reader.readInt()
        val maxLonMicro = reader.readInt()
        val hasMin = minLatMicro != null && minLonMicro != null
        val hasMax = maxLatMicro != null && maxLonMicro != null
        return if (hasMin && hasMax) {
            OfflineMapBounds(
                minLat = minLatMicro / MICRODEGREES_PER_DEGREE,
                minLon = minLonMicro / MICRODEGREES_PER_DEGREE,
                maxLat = maxLatMicro / MICRODEGREES_PER_DEGREE,
                maxLon = maxLonMicro / MICRODEGREES_PER_DEGREE
            )
        } else {
            null
        }
    }

    private fun parseOptionalFields(reader: MapsforgeBinaryReader): Boolean? {
        val flags = reader.readUByte() ?: return null
        val isDebug = (flags and FLAG_DEBUG) != 0
        var ok = true
        if ((flags and FLAG_START_POSITION) != 0) ok = reader.skip(START_POSITION_BYTES)
        if (ok && (flags and FLAG_START_ZOOM) != 0) ok = reader.skip(1)
        if (ok && (flags and FLAG_LANGUAGES) != 0) ok = reader.readUtf8String() != null
        if (ok && (flags and FLAG_COMMENT) != 0) ok = reader.readUtf8String() != null
        if (ok && (flags and FLAG_CREATED_BY) != 0) ok = reader.readUtf8String() != null
        return if (ok) isDebug else null
    }

    private fun skipPoiTags(reader: MapsforgeBinaryReader): Boolean {
        val count = reader.readUShort() ?: return false
        var ok = true
        var i = 0
        while (i < count && ok) {
            ok = reader.readUtf8String() != null
            i++
        }
        return ok
    }

    private fun readWayTagClassification(reader: MapsforgeBinaryReader): WayTagClassification? {
        val count = reader.readUShort() ?: return null
        val backgroundFlags = BooleanArray(count)
        val navigableFlags = BooleanArray(count)
        var ok = true
        var i = 0
        while (i < count && ok) {
            val tag = reader.readUtf8String()
            if (tag == null) {
                ok = false
            } else {
                backgroundFlags[i] = OfflineMapTileIndexReader.isBackgroundOnlyWayTag(tag)
                navigableFlags[i] = OfflineMapTileIndexReader.isNavigableWayTag(tag)
            }
            i++
        }
        return if (ok) WayTagClassification(backgroundFlags, navigableFlags) else null
    }

    private fun readSubFiles(
        reader: MapsforgeBinaryReader,
        actualLength: Long,
        isDebugFile: Boolean,
        bounds: OfflineMapBounds
    ): List<OfflineMapSubFileIndex>? {
        val subFileCount = reader.readUByte()
        if (subFileCount == null || subFileCount < 1) return null

        val list = ArrayList<OfflineMapSubFileIndex>(subFileCount)
        var ok = true
        var i = 0
        while (i < subFileCount && ok) {
            val sf = readSingleSubFile(reader, actualLength, isDebugFile, bounds)
            if (sf == null) ok = false else list.add(sf)
            i++
        }
        return if (ok) list else null
    }

    private fun readSingleSubFile(
        reader: MapsforgeBinaryReader,
        actualLength: Long,
        isDebugFile: Boolean,
        bounds: OfflineMapBounds
    ): OfflineMapSubFileIndex? {
        val baseZoom = reader.readUByte()
        val zoomMin = reader.readUByte()
        val zoomMax = reader.readUByte()
        val startAddr = reader.readLong()
        val subFileSize = reader.readLong()
        val hasZooms = baseZoom != null && zoomMin != null && zoomMax != null
        val hasOffsets = startAddr != null && subFileSize != null
        return if (hasZooms && hasOffsets) {
            buildValidatedSubFile(
                raw = RawSubFileFields(baseZoom, zoomMin, zoomMax, startAddr, subFileSize),
                actualLength = actualLength,
                isDebugFile = isDebugFile,
                bounds = bounds
            )
        } else {
            null
        }
    }

    private fun buildValidatedSubFile(
        raw: RawSubFileFields,
        actualLength: Long,
        isDebugFile: Boolean,
        bounds: OfflineMapBounds
    ): OfflineMapSubFileIndex? {
        val validZoom = raw.baseZoom in 0..MAX_BASE_ZOOM_LEVEL &&
            raw.zoomMin in 0..MAX_ZOOM_LEVEL &&
            raw.zoomMax in raw.zoomMin..MAX_ZOOM_LEVEL
        val validStart = raw.startAddr in MIN_REMAINING_HEADER_BYTES.toLong()..actualLength
        val validBounds = validStart && raw.subFileSize > 0L &&
            raw.subFileSize <= actualLength - raw.startAddr && hasFiniteBounds(bounds)
        return if (!validZoom || !validBounds) {
            null
        } else {
            val subFileEnd = raw.startAddr + raw.subFileSize
            val indexStart = raw.startAddr + if (isDebugFile) INDEX_DEBUG_SIGNATURE_BYTES else 0L
            val zByte = raw.baseZoom.toByte()
            val minLon = OfflineMapTileIndexReader.clampMercatorLongitude(bounds.minLon)
            val maxLon = OfflineMapTileIndexReader.clampMercatorLongitude(bounds.maxLon)
            val maxLat = OfflineMapTileIndexReader.clampMercatorLatitude(bounds.maxLat)
            val minLat = OfflineMapTileIndexReader.clampMercatorLatitude(bounds.minLat)
            val sf = OfflineMapSubFileIndex(
                baseZoomLevel = raw.baseZoom,
                zoomLevelMin = raw.zoomMin,
                zoomLevelMax = raw.zoomMax,
                startAddress = raw.startAddr,
                indexStartAddress = indexStart,
                subFileSize = raw.subFileSize,
                boundaryTileLeft = MercatorProjection.longitudeToTileX(minLon, zByte).toLong(),
                boundaryTileRight = MercatorProjection.longitudeToTileX(maxLon, zByte).toLong(),
                boundaryTileTop = MercatorProjection.latitudeToTileY(maxLat, zByte).toLong(),
                boundaryTileBottom = MercatorProjection.latitudeToTileY(minLat, zByte).toLong()
            )
            val maxBlocksFit = if (sf.indexStartAddress <= subFileEnd) {
                (subFileEnd - sf.indexStartAddress) / BYTES_PER_INDEX_ENTRY
            } else {
                0L
            }
            if (sf.numberOfBlocks in 1L..maxBlocksFit) sf else null
        }
    }

    private fun hasFiniteBounds(bounds: OfflineMapBounds): Boolean =
        bounds.minLat.isFinite() && bounds.maxLat.isFinite() &&
            bounds.minLon.isFinite() && bounds.maxLon.isFinite()

    fun selectCoverageSubFile(subFiles: List<OfflineMapSubFileIndex>): OfflineMapSubFileIndex? {
        var chosen: OfflineMapSubFileIndex? = null
        var idx = 0
        while (idx < PREFERRED_BASE_ZOOMS.size && chosen == null) {
            val preferred = PREFERRED_BASE_ZOOMS[idx]
            chosen = subFiles.firstOrNull { it.baseZoomLevel == preferred }
            idx++
        }
        return chosen ?: subFiles.maxByOrNull { it.baseZoomLevel }
    }
}

internal fun readFullyChannel(channel: FileChannel, offset: Long, target: ByteBuffer): Boolean {
    if (offset < 0L) return false
    var pos = offset
    var eof = false
    while (target.hasRemaining() && !eof) {
        val read = channel.read(target, pos)
        if (read < 0) eof = true else pos += read.toLong()
    }
    return !eof
}

internal fun readUnsignedBigEndianLong(buf: ByteArray, offset: Int, byteCount: Int): Long {
    var value = 0L
    for (i in 0 until byteCount) {
        value = (value shl READER_BITS_PER_BYTE) or (buf[offset + i].toLong() and READER_LONG_BYTE_MASK)
    }
    return value
}

internal class MapsforgeBinaryReader(
    private val data: ByteArray
) {
    var position: Int = 0
        private set
    val limit: Int = data.size

    fun seek(newPos: Int) {
        position = newPos.coerceIn(0, limit)
    }

    fun skip(count: Int): Boolean {
        val ok = count >= 0 && position.toLong() + count.toLong() <= limit.toLong()
        if (ok) {
            position += count
        }
        return ok
    }

    fun readUByte(): Int? =
        if (position < limit) data[position++].toInt() and READER_BYTE_MASK else null

    fun readUShort(): Int? =
        if (position + READER_SHORT_BYTES <= limit) {
            val value = readUnsignedBigEndianLong(data, position, READER_SHORT_BYTES).toInt()
            position += READER_SHORT_BYTES
            value
        } else {
            null
        }

    fun readInt(): Int? =
        if (position + READER_INT_BYTES <= limit) {
            val value = readUnsignedBigEndianLong(data, position, READER_INT_BYTES).toInt()
            position += READER_INT_BYTES
            value
        } else {
            null
        }

    fun readLong(): Long? =
        if (position + READER_LONG_BYTES <= limit) {
            val value = readUnsignedBigEndianLong(data, position, READER_LONG_BYTES)
            position += READER_LONG_BYTES
            value
        } else {
            null
        }

    fun readVbeUInt(): Int? {
        var value = 0
        var shift = 0
        var done = false
        var overflow = false
        while (position < limit && !done && !overflow) {
            val b = data[position++].toInt() and READER_BYTE_MASK
            val fifthByteOverflow = shift == READER_VBE_MAX_SHIFT &&
                (b and READER_VBE_FIFTH_BYTE_OVERFLOW_MASK) != 0
            if (fifthByteOverflow) {
                overflow = true
            } else {
                value = value or ((b and READER_VBE_PAYLOAD_MASK) shl shift)
                done = (b and READER_VBE_CONTINUATION_BIT) == 0
                shift += READER_VBE_SHIFT_STEP
            }
        }
        return if (done && !overflow) value else null
    }

    fun readUtf8String(): String? {
        val length = readVbeUInt()
        val valid = length != null &&
            length >= 0 &&
            position.toLong() + length.toLong() <= limit.toLong()
        return if (valid) {
            val result = String(data, position, length, Charsets.UTF_8)
            position += length
            result
        } else {
            null
        }
    }
}
