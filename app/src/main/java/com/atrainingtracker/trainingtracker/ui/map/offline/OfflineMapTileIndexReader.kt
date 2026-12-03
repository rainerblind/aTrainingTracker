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
import java.util.Locale

/**
 * Parsed Mapsforge v3–v5 sub-file descriptor used for O(1) tile-index lookups (`REQ-MAP-074.1`,
 * `ATT-9863`).
 */
internal data class OfflineMapSubFileIndex(
    val baseZoomLevel: Int,
    val zoomLevelMin: Int,
    val zoomLevelMax: Int,
    val startAddress: Long,
    val indexStartAddress: Long,
    val subFileSize: Long,
    val boundaryTileLeft: Long,
    val boundaryTileRight: Long,
    val boundaryTileTop: Long,
    val boundaryTileBottom: Long
) {
    val blocksWidth: Long = (boundaryTileRight - boundaryTileLeft + 1L).coerceAtLeast(0L)
    val blocksHeight: Long = (boundaryTileBottom - boundaryTileTop + 1L).coerceAtLeast(0L)
    val numberOfBlocks: Long = blocksWidth * blocksHeight
    val zoomTableRows: Int = (zoomLevelMax - zoomLevelMin + 1).coerceAtLeast(0)

    /**
     * Maps WGS84 ([lat], [lon]) to the linear sub-file block index `[0, numberOfBlocks)`, or
     * returns `-1L` when outside this sub-file's tile grid.
     */
    fun blockNumberFor(lat: Double, lon: Double): Long {
        val zoom = baseZoomLevel.toByte()
        val tileX = MercatorProjection.longitudeToTileX(lon, zoom).toLong()
        val tileY = MercatorProjection.latitudeToTileY(lat, zoom).toLong()
        val inRange = tileX in boundaryTileLeft..boundaryTileRight &&
            tileY in boundaryTileTop..boundaryTileBottom &&
            numberOfBlocks > 0L
        return if (inRange) {
            (tileY - boundaryTileTop) * blocksWidth + (tileX - boundaryTileLeft)
        } else {
            INVALID_BLOCK_NUMBER
        }
    }

    companion object {
        const val INVALID_BLOCK_NUMBER = -1L
    }
}

/**
 * Parsed Mapsforge binary header & detail sub-file index descriptor cached per `.map` file
 * (`REQ-MAP-074.1`, `ATT-9863`).
 */
internal data class OfflineMapTileIndexHeader(
    val fileVersion: Int,
    val fileSizeBytes: Long,
    val isDebugFile: Boolean,
    val boundingBox: OfflineMapBounds,
    val coverageSubFile: OfflineMapSubFileIndex,
    val isBackgroundWayTag: BooleanArray
)

/**
 * Pure-JVM Mapsforge v3–v5 binary `.map` tile-index & block-content reader (`REQ-MAP-074.1`,
 * `ATT-9863`).
 *
 * Verifies whether coordinates inside a `.map` file's coarse header [OfflineMapBounds] actually
 * correspond to a populated vector tile inside the map's `.poly` clip rather than:
 * 1. A zero-length empty block (`nextBlockPointer == currentBlockPointer`), or
 * 2. A background-only sea/clip-artifact block containing zero POIs and only sea/coastline/
 *    administrative-boundary ways (`natural=sea`, `natural=nosea`, `natural=coastline`,
 *    `natural=background`, `area=yes`, `boundary=*`, `admin_level=*`, `maritime=*`), which
 *    official `download.mapsforge.org/maps/v5/` builds emit for tiles outside the `.poly` border.
 *
 * All disk reads execute inside short-lived `FileChannel.use {}` blocks (zero persistent open file
 * handles) and memoize both parsed headers and per-block verdicts in bounded LRU caches keyed by
 * `(canonicalPath, fileSizeBytes, lastModifiedMs)`.
 */
object OfflineMapTileIndexReader {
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
    private const val BLOCK_DEBUG_SIGNATURE_BYTES = 32
    private const val WAY_DEBUG_SIGNATURE_BYTES = 32
    private const val BYTES_PER_INDEX_ENTRY = 5L
    private const val INDEX_ENTRY_PAIR_BYTES = 10
    private const val INDEX_ENTRY_SINGLE_BYTES = 5
    private const val BITMASK_INDEX_OFFSET = 0x7FFFFFFFFFL
    private const val WAY_TILE_BITMASK_BYTES = 2
    private const val WAY_TAG_COUNT_MASK = 0x0F
    private const val MAX_ZOOM_LEVEL = 22
    private const val MAX_BASE_ZOOM_LEVEL = 20

    private const val MAX_BLOCK_INSPECT_BYTES = 65_536
    private const val MAX_CACHED_FILES = 32
    private const val MAX_CACHED_BLOCKS_PER_FILE = 16_384

    private const val BYTE_MASK = 0xFF
    private const val LONG_BYTE_MASK = 0xFFL
    private const val VBE_CONTINUATION_BIT = 0x80
    private const val VBE_PAYLOAD_MASK = 0x7F
    private const val VBE_FIFTH_BYTE_OVERFLOW_MASK = 0xF8
    private const val VBE_SHIFT_STEP = 7
    private const val VBE_MAX_SHIFT = 28
    private const val BITS_PER_BYTE = 8
    private const val INT_BYTES = 4
    private const val SHORT_BYTES = 2
    private const val LONG_BYTES = 8
    private const val CACHE_LOAD_FACTOR = 0.75f

    private val MAGIC_BYTES: ByteArray =
        OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII)

    private val PREFERRED_BASE_ZOOMS = intArrayOf(14, 13, 15, 12, 16)

    private val BACKGROUND_ONLY_EXACT_TAGS: Set<String> = setOf(
        "natural=sea",
        "natural=nosea",
        "natural=coastline",
        "natural=background",
        "area=yes"
    )

    private val BACKGROUND_ONLY_PREFIXES: List<String> = listOf(
        "boundary=",
        "admin_level=",
        "maritime=",
        "border_type="
    )

    private data class FileCacheKey(
        val path: String,
        val fileSizeBytes: Long,
        val lastModifiedMs: Long
    )

    private class CachedFileEntry(
        val header: OfflineMapTileIndexHeader?
    ) {
        private val blockCache = object : LinkedHashMap<Long, Boolean>(
            INITIAL_BLOCK_CACHE_CAPACITY,
            CACHE_LOAD_FACTOR,
            true
        ) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Boolean>?): Boolean =
                size > MAX_CACHED_BLOCKS_PER_FILE
        }

        @Synchronized
        fun getBlock(blockNumber: Long): Boolean? = blockCache[blockNumber]

        @Synchronized
        fun putBlock(blockNumber: Long, hasData: Boolean) {
            blockCache[blockNumber] = hasData
        }

        private companion object {
            const val INITIAL_BLOCK_CACHE_CAPACITY = 64
        }
    }

    private val fileCacheLock = Any()
    private val fileCache = object : LinkedHashMap<FileCacheKey, CachedFileEntry>(
        MAX_CACHED_FILES,
        CACHE_LOAD_FACTOR,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<FileCacheKey, CachedFileEntry>?
        ): Boolean = size > MAX_CACHED_FILES
    }

    /** Clears all cached headers and block verdicts (invoked on map reload / tests). */
    @JvmStatic
    fun clearCache() {
        synchronized(fileCacheLock) {
            fileCache.clear()
        }
    }

    /**
     * Returns `true` iff [rawTag] is a Mapsforge sea/land-mask or administrative-boundary tag
     * that can appear in blocks outside a regional `.poly` clip without representing real local
     * map geometry (`natural=water`, `landuse=*`, `highway=*`, `natural=wood`, `waterway=*`,
     * `contour*`, etc. all return `false`).
     */
    @JvmStatic
    fun isBackgroundOnlyWayTag(rawTag: String): Boolean {
        val normalized = rawTag.trim().lowercase(Locale.ROOT)
        return normalized in BACKGROUND_ONLY_EXACT_TAGS ||
            BACKGROUND_ONLY_PREFIXES.any { prefix -> normalized.startsWith(prefix) }
    }

    /**
     * Convenience single-coordinate check returning `true` when [file] has real vector data at
     * ([lat], [lon]), `false` when the tile is empty/background-only or outside the sub-file grid,
     * or `null` when [file] is unavailable or lacks a parseable full Mapsforge binary sub-file
     * header (signaling callers to fall back gracefully to header bounds).
     */
    @JvmStatic
    fun hasTileData(file: File?, lat: Double, lon: Double): Boolean? =
        if (file == null) {
            null
        } else {
            evaluatePointsCovered(file, listOf(OfflineRouteGeoPoint(lat, lon)))?.firstOrNull()
        }

    /**
     * Evaluates tile-index coverage in [file] for every coordinate in [points] using at most one
     * short-lived [FileChannel] open for all uncached blocks.
     *
     * Returns `null` when [file] does not exist, cannot be read, or does not contain a complete
     * Mapsforge v3–v5 sub-file table (so synthetic header-only stubs and missing test paths fall
     * back cleanly to header bounding-box checks).
     */
    @JvmStatic
    fun evaluatePointsCovered(
        file: File?,
        points: List<OfflineRouteGeoPoint>
    ): BooleanArray? {
        if (points.isEmpty()) return BooleanArray(0)
        val entry = getOrLoadFileEntry(file)
        val header = entry?.header
        return if (file != null && entry != null && header != null) {
            evaluateWithCachedEntry(file, entry, header, points)
        } else {
            null
        }
    }

    private fun evaluateWithCachedEntry(
        file: File,
        entry: CachedFileEntry,
        header: OfflineMapTileIndexHeader,
        points: List<OfflineRouteGeoPoint>
    ): BooleanArray? {
        val subFile = header.coverageSubFile
        val pointBlocks = LongArray(points.size)
        val uncachedBlocks = LinkedHashSet<Long>()
        for (i in points.indices) {
            val pt = points[i]
            val block = if (header.boundingBox.contains(pt.lat, pt.lon)) {
                subFile.blockNumberFor(pt.lat, pt.lon)
            } else {
                OfflineMapSubFileIndex.INVALID_BLOCK_NUMBER
            }
            pointBlocks[i] = block
            if (block >= 0L && entry.getBlock(block) == null) {
                uncachedBlocks.add(block)
            }
        }

        val readOk = uncachedBlocks.isEmpty() || inspectUncachedBlocks(file, entry, header, uncachedBlocks)
        if (!readOk) return null

        val covered = BooleanArray(points.size)
        for (i in points.indices) {
            val block = pointBlocks[i]
            covered[i] = block >= 0L && entry.getBlock(block) == true
        }
        return covered
    }

    private fun inspectUncachedBlocks(
        file: File,
        entry: CachedFileEntry,
        header: OfflineMapTileIndexHeader,
        uncachedBlocks: Set<Long>
    ): Boolean {
        val sortedBlocks = uncachedBlocks.sorted()
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val channel = raf.channel
                val indexBuf = ByteBuffer.allocate(INDEX_ENTRY_PAIR_BYTES)
                for (blockNumber in sortedBlocks) {
                    val hasData = inspectSingleBlock(channel, header, blockNumber, indexBuf)
                    entry.putBlock(blockNumber, hasData)
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun inspectSingleBlock(
        channel: FileChannel,
        header: OfflineMapTileIndexHeader,
        blockNumber: Long,
        indexBuf: ByteBuffer
    ): Boolean {
        val subFile = header.coverageSubFile
        val isLastBlock = blockNumber + 1L == subFile.numberOfBlocks
        val bytesToRead = if (isLastBlock) INDEX_ENTRY_SINGLE_BYTES else INDEX_ENTRY_PAIR_BYTES
        val entryPos = subFile.indexStartAddress + blockNumber * BYTES_PER_INDEX_ENTRY

        indexBuf.clear()
        indexBuf.limit(bytesToRead)
        if (!readFully(channel, entryPos, indexBuf)) return false

        val raw = indexBuf.array()
        val currentPointer = readUnsignedBigEndianLong(raw, 0, INDEX_ENTRY_SINGLE_BYTES) and BITMASK_INDEX_OFFSET
        val nextPointer = if (isLastBlock) {
            subFile.subFileSize
        } else {
            readUnsignedBigEndianLong(raw, INDEX_ENTRY_SINGLE_BYTES, INDEX_ENTRY_SINGLE_BYTES) and BITMASK_INDEX_OFFSET
        }
        val blockSize = nextPointer - currentPointer
        val validRange = currentPointer >= 1L &&
            blockSize > 0L &&
            nextPointer <= subFile.subFileSize &&
            subFile.startAddress + nextPointer <= header.fileSizeBytes
        return validRange && inspectBlockPayload(
            channel = channel,
            header = header,
            blockOffset = subFile.startAddress + currentPointer,
            blockSize = blockSize
        )
    }

    private fun inspectBlockPayload(
        channel: FileChannel,
        header: OfflineMapTileIndexHeader,
        blockOffset: Long,
        blockSize: Long
    ): Boolean {
        val inspectLen = blockSize.coerceAtMost(MAX_BLOCK_INSPECT_BYTES.toLong()).toInt()
        val bytes = ByteArray(inspectLen)
        val loaded = readFully(channel, blockOffset, ByteBuffer.wrap(bytes))
        val reader = BinaryReader(bytes)
        val headerOk = loaded && (!header.isDebugFile || reader.skip(BLOCK_DEBUG_SIGNATURE_BYTES))
        val counts = if (headerOk) {
            readBlockZoomCounts(reader, header.coverageSubFile.zoomTableRows)
        } else {
            null
        }
        return when {
            counts == null -> false
            counts.first > 0 -> true
            counts.second <= 0 -> false
            else -> hasRealWayInBlock(reader, header, counts.second, blockSize > inspectLen.toLong())
        }
    }

    private fun readBlockZoomCounts(reader: BinaryReader, rows: Int): Pair<Int, Int>? {
        var totalPois = 0
        var totalWays = 0
        var valid = true
        var row = 0
        while (row < rows && valid) {
            val pois = reader.readVbeUInt()
            val ways = if (pois != null) reader.readVbeUInt() else null
            if (pois == null || ways == null) {
                valid = false
            } else {
                totalPois += pois
                totalWays += ways
            }
            row++
        }
        return if (valid) totalPois to totalWays else null
    }

    private fun hasRealWayInBlock(
        reader: BinaryReader,
        header: OfflineMapTileIndexHeader,
        totalWays: Int,
        truncatedBuffer: Boolean
    ): Boolean {
        val firstWayOffset = reader.readVbeUInt()
        val canReadWays = firstWayOffset != null && reader.skip(firstWayOffset)
        if (!canReadWays) {
            return firstWayOffset != null && truncatedBuffer
        }

        var result = false
        var wayIdx = 0
        while (wayIdx < totalWays && !result) {
            when (inspectNextWay(reader, header)) {
                WayInspectStatus.REAL_FEATURE -> result = true
                WayInspectStatus.TRUNCATED -> {
                    result = truncatedBuffer
                    wayIdx = totalWays
                }
                WayInspectStatus.BACKGROUND_ONLY -> wayIdx++
            }
        }
        return result
    }

    private enum class WayInspectStatus {
        REAL_FEATURE,
        BACKGROUND_ONLY,
        TRUNCATED
    }

    private fun inspectNextWay(
        reader: BinaryReader,
        header: OfflineMapTileIndexHeader
    ): WayInspectStatus {
        val debugOk = !header.isDebugFile || reader.skip(WAY_DEBUG_SIGNATURE_BYTES)
        val wayDataSize = if (debugOk) reader.readVbeUInt() else null
        val wayEndLong = if (wayDataSize != null) reader.position.toLong() + wayDataSize.toLong() else -1L
        val headerFieldsOk = wayDataSize != null &&
            wayDataSize >= WAY_TILE_BITMASK_BYTES + 1 &&
            reader.skip(WAY_TILE_BITMASK_BYTES)
        val specialByte = if (headerFieldsOk) reader.readUByte() else null
        val hasRealTag = if (specialByte != null) {
            readWayTagsHasRealFeature(reader, specialByte and WAY_TAG_COUNT_MASK, header.isBackgroundWayTag)
        } else {
            null
        }
        return when {
            hasRealTag == null -> WayInspectStatus.TRUNCATED
            hasRealTag -> WayInspectStatus.REAL_FEATURE
            wayEndLong < reader.position.toLong() || wayEndLong > reader.limit.toLong() -> WayInspectStatus.TRUNCATED
            else -> {
                reader.seek(wayEndLong.toInt())
                WayInspectStatus.BACKGROUND_ONLY
            }
        }
    }

    private fun readWayTagsHasRealFeature(
        reader: BinaryReader,
        numTags: Int,
        isBackgroundWayTag: BooleanArray
    ): Boolean? {
        var foundReal = false
        var valid = true
        var i = 0
        while (i < numTags && valid) {
            val tagId = reader.readVbeUInt()
            if (tagId == null) {
                valid = false
            } else if (tagId in isBackgroundWayTag.indices && !isBackgroundWayTag[tagId]) {
                foundReal = true
            }
            i++
        }
        return if (valid) foundReal else null
    }

    private fun getOrLoadFileEntry(file: File?): CachedFileEntry? {
        val target = file?.takeIf { it.isFile && it.canRead() }
        val size = target?.length() ?: 0L
        if (target == null || size < OfflineMapHeaderParser.MIN_HEADER_PREFIX_BYTES) return null

        val path = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
        val key = FileCacheKey(path, size, target.lastModified())
        val cached = synchronized(fileCacheLock) { fileCache[key] }
        return cached ?: CachedFileEntry(parseHeader(target)).also { loaded ->
            synchronized(fileCacheLock) {
                fileCache[key] = loaded
            }
        }
    }

    /**
     * Parses the complete Mapsforge v3–v5 binary file header, way-tag background classification,
     * and detail sub-file index descriptor from [file].
     */
    internal fun parseHeader(file: File): OfflineMapTileIndexHeader? =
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
        val hasValidMagic = readFully(channel, 0L, ByteBuffer.wrap(prefix)) &&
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
        return if (readFully(channel, headerStart, ByteBuffer.wrap(headerBytes))) {
            decodeHeaderPayload(BinaryReader(headerBytes), actualLength)
        } else {
            null
        }
    }

    private fun decodeHeaderPayload(
        reader: BinaryReader,
        actualLength: Long
    ): OfflineMapTileIndexHeader? {
        val fixed = parseRequiredFixedFields(reader, actualLength)
        val isDebugFile = if (fixed != null) parseOptionalFields(reader) else null
        val poiOk = isDebugFile != null && skipPoiTags(reader)
        val isBackgroundWayTag = if (poiOk) readWayTagBackgroundFlags(reader) else null
        val subFiles = if (fixed != null && isDebugFile != null && isBackgroundWayTag != null) {
            readSubFiles(reader, actualLength, isDebugFile, fixed.bounds)
        } else {
            null
        }
        val coverageSubFile = subFiles?.let(::selectCoverageSubFile)
        val hasCoreFields = fixed != null && isDebugFile != null
        val hasIndexFields = isBackgroundWayTag != null && coverageSubFile != null
        return if (hasCoreFields && hasIndexFields) {
            OfflineMapTileIndexHeader(
                fileVersion = fixed.fileVersion,
                fileSizeBytes = actualLength,
                isDebugFile = isDebugFile,
                boundingBox = fixed.bounds,
                coverageSubFile = coverageSubFile,
                isBackgroundWayTag = isBackgroundWayTag
            )
        } else {
            null
        }
    }

    private data class FixedHeaderFields(
        val fileVersion: Int,
        val bounds: OfflineMapBounds
    )

    private fun parseRequiredFixedFields(
        reader: BinaryReader,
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

    private fun readBoundingBox(reader: BinaryReader): OfflineMapBounds? {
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

    private fun parseOptionalFields(reader: BinaryReader): Boolean? {
        val flags = reader.readUByte() ?: return null
        val isDebug = (flags and FLAG_DEBUG) != 0
        var ok = true
        if ((flags and FLAG_START_POSITION) != 0) {
            ok = reader.skip(START_POSITION_BYTES)
        }
        if (ok && (flags and FLAG_START_ZOOM) != 0) {
            ok = reader.skip(1)
        }
        if (ok && (flags and FLAG_LANGUAGES) != 0) {
            ok = reader.readUtf8String() != null
        }
        if (ok && (flags and FLAG_COMMENT) != 0) {
            ok = reader.readUtf8String() != null
        }
        if (ok && (flags and FLAG_CREATED_BY) != 0) {
            ok = reader.readUtf8String() != null
        }
        return if (ok) isDebug else null
    }

    private fun skipPoiTags(reader: BinaryReader): Boolean {
        val count = reader.readUShort() ?: return false
        var ok = true
        var i = 0
        while (i < count && ok) {
            ok = reader.readUtf8String() != null
            i++
        }
        return ok
    }

    private fun readWayTagBackgroundFlags(reader: BinaryReader): BooleanArray? {
        val count = reader.readUShort() ?: return null
        val flags = BooleanArray(count)
        var ok = true
        var i = 0
        while (i < count && ok) {
            val tag = reader.readUtf8String()
            if (tag == null) {
                ok = false
            } else {
                flags[i] = isBackgroundOnlyWayTag(tag)
            }
            i++
        }
        return if (ok) flags else null
    }

    private fun readSubFiles(
        reader: BinaryReader,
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
            if (sf == null) {
                ok = false
            } else {
                list.add(sf)
            }
            i++
        }
        return if (ok) list else null
    }

    private data class RawSubFileFields(
        val baseZoom: Int,
        val zoomMin: Int,
        val zoomMax: Int,
        val startAddr: Long,
        val subFileSize: Long
    )

    private fun readSingleSubFile(
        reader: BinaryReader,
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
        val validBounds = validStart &&
            raw.subFileSize > 0L &&
            raw.subFileSize <= actualLength - raw.startAddr
        if (!validZoom || !validBounds) return null

        val subFileEnd = raw.startAddr + raw.subFileSize
        val debugHeaderBytes = if (isDebugFile) INDEX_DEBUG_SIGNATURE_BYTES else 0L
        val indexStart = raw.startAddr + debugHeaderBytes
        val zByte = raw.baseZoom.toByte()
        val sf = OfflineMapSubFileIndex(
            baseZoomLevel = raw.baseZoom,
            zoomLevelMin = raw.zoomMin,
            zoomLevelMax = raw.zoomMax,
            startAddress = raw.startAddr,
            indexStartAddress = indexStart,
            subFileSize = raw.subFileSize,
            boundaryTileLeft = MercatorProjection.longitudeToTileX(bounds.minLon, zByte).toLong(),
            boundaryTileRight = MercatorProjection.longitudeToTileX(bounds.maxLon, zByte).toLong(),
            boundaryTileTop = MercatorProjection.latitudeToTileY(bounds.maxLat, zByte).toLong(),
            boundaryTileBottom = MercatorProjection.latitudeToTileY(bounds.minLat, zByte).toLong()
        )
        val maxBlocksFit = if (sf.indexStartAddress <= subFileEnd) {
            (subFileEnd - sf.indexStartAddress) / BYTES_PER_INDEX_ENTRY
        } else {
            0L
        }
        val indexValid = sf.numberOfBlocks in 1L..maxBlocksFit
        return if (indexValid) sf else null
    }

    internal fun selectCoverageSubFile(
        subFiles: List<OfflineMapSubFileIndex>
    ): OfflineMapSubFileIndex? {
        var chosen: OfflineMapSubFileIndex? = null
        var idx = 0
        while (idx < PREFERRED_BASE_ZOOMS.size && chosen == null) {
            val preferred = PREFERRED_BASE_ZOOMS[idx]
            chosen = subFiles.firstOrNull { it.baseZoomLevel == preferred }
            idx++
        }
        return chosen ?: subFiles.maxByOrNull { it.baseZoomLevel }
    }

    private fun readFully(channel: FileChannel, offset: Long, target: ByteBuffer): Boolean {
        if (offset < 0L) return false
        var pos = offset
        var eof = false
        while (target.hasRemaining() && !eof) {
            val read = channel.read(target, pos)
            if (read < 0) {
                eof = true
            } else {
                pos += read.toLong()
            }
        }
        return !eof
    }

    private fun readUnsignedBigEndianLong(buf: ByteArray, offset: Int, byteCount: Int): Long {
        var value = 0L
        for (i in 0 until byteCount) {
            value = (value shl BITS_PER_BYTE) or (buf[offset + i].toLong() and LONG_BYTE_MASK)
        }
        return value
    }

    private class BinaryReader(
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
            if (position < limit) data[position++].toInt() and BYTE_MASK else null

        fun readUShort(): Int? =
            if (position + SHORT_BYTES <= limit) {
                val value = readUnsignedBigEndianLong(data, position, SHORT_BYTES).toInt()
                position += SHORT_BYTES
                value
            } else {
                null
            }

        fun readInt(): Int? =
            if (position + INT_BYTES <= limit) {
                val value = readUnsignedBigEndianLong(data, position, INT_BYTES).toInt()
                position += INT_BYTES
                value
            } else {
                null
            }

        fun readLong(): Long? =
            if (position + LONG_BYTES <= limit) {
                val value = readUnsignedBigEndianLong(data, position, LONG_BYTES)
                position += LONG_BYTES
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
                val b = data[position++].toInt() and BYTE_MASK
                val fifthByteOverflow = shift == VBE_MAX_SHIFT && (b and VBE_FIFTH_BYTE_OVERFLOW_MASK) != 0
                if (fifthByteOverflow) {
                    overflow = true
                } else {
                    value = value or ((b and VBE_PAYLOAD_MASK) shl shift)
                    done = (b and VBE_CONTINUATION_BIT) == 0
                    shift += VBE_SHIFT_STEP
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
}
