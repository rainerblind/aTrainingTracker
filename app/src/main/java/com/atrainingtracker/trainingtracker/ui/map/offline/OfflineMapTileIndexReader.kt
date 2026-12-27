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
    val subTileZoomLevel: Int = baseZoomLevel + SUB_TILE_ZOOM_OFFSET

    /**
     * Maps WGS84 ([lat], [lon]) to the linear sub-file block index `[0, numberOfBlocks)`, or
     * returns `-1L` when outside this sub-file's tile grid.
     */
    fun blockNumberFor(lat: Double, lon: Double): Long {
        if (!lat.isFinite() || !lon.isFinite()) return INVALID_BLOCK_NUMBER
        val zoom = baseZoomLevel.toByte()
        val clampedLon = OfflineMapTileIndexReader.clampMercatorLongitude(lon)
        val clampedLat = OfflineMapTileIndexReader.clampMercatorLatitude(lat)
        val tileX = MercatorProjection.longitudeToTileX(clampedLon, zoom).toLong()
        val tileY = MercatorProjection.latitudeToTileY(clampedLat, zoom).toLong()
        return blockNumberForTile(tileX, tileY)
    }

    /**
     * Maps a `baseZoomLevel` tile ([tileX], [tileY]) to the linear sub-file block index
     * `[0, numberOfBlocks)`, or returns [INVALID_BLOCK_NUMBER] when outside this sub-file's grid.
     */
    fun blockNumberForTile(tileX: Long, tileY: Long): Long {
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
        const val SUB_TILE_ZOOM_OFFSET = 2
    }
}

/**
 * Parsed Mapsforge binary header & detail sub-file index descriptor cached per `.map` file
 * (`REQ-MAP-074.1`, `ATT-9863`, `ATT-10169`).
 */
internal data class OfflineMapTileIndexHeader(
    val fileVersion: Int,
    val fileSizeBytes: Long,
    val isDebugFile: Boolean,
    val boundingBox: OfflineMapBounds,
    val coverageSubFile: OfflineMapSubFileIndex,
    val isBackgroundWayTag: BooleanArray,
    val isNavigableWayTag: BooleanArray
)

/**
 * Pure-JVM Mapsforge v3–v5 binary `.map` tile-index & `z16` `wayTileBitmask` sub-tile reader
 * (`REQ-MAP-074.1`, `ATT-9863`, `ATT-10169`).
 *
 * Verifies whether coordinates inside a `.map` file's coarse header [OfflineMapBounds] actually
 * correspond to navigable road/trail coverage at `baseZoom + 2` (`z16`, `~400 m × 400 m`, 16×
 * finer than `z14` blocks) by ORing Mapsforge's 2-byte big-endian `wayTileBitmask` into two 16-bit
 * masks per block:
 * 1. `navigableMask`: ways tagged with `highway=*`, `railway=*`, `route=*`, `aerialway=*`, or
 *    `ferry=*`.
 * 2. `realFeatureMask`: all non-background ways (`!isBackgroundOnlyWayTag`).
 *
 * A `z16` sub-tile is covered if its `navigableMask` bit is set, OR if its `realFeatureMask` bit is
 * set inside a road-bearing block (`navigableMask != 0`) with at least 2 navigable neighbors in its
 * `3×3` `z16` neighborhood (accepting genuine interior off-road forest clearings like `0xffdf`
 * while rejecting cross-border forest/meadow/powerline bleed-over tiles where `navigableMask == 0`).
 *
 * All disk reads execute inside short-lived `FileChannel.use {}` blocks (zero persistent open file
 * handles) and memoize parsed headers and packed 32-bit block masks in bounded LRU caches keyed by
 * `(canonicalPath, fileSizeBytes, lastModifiedMs)`.
 */
object OfflineMapTileIndexReader {
    private const val BLOCK_DEBUG_SIGNATURE_BYTES = 32
    private const val WAY_DEBUG_SIGNATURE_BYTES = 32
    private const val BYTES_PER_INDEX_ENTRY = 5L
    private const val MIN_LONGITUDE_DEG = -180.0
    private const val MAX_LONGITUDE_DEG = 180.0

    /** Clamps finite WGS84 latitude strictly to Mapsforge's exact Web Mercator limits (`REQ-MAP-087.6`). */
    internal fun clampMercatorLatitude(lat: Double): Double =
        lat.coerceIn(MercatorProjection.LATITUDE_MIN, MercatorProjection.LATITUDE_MAX)

    /** Clamps finite WGS84 longitude strictly to Mapsforge's exact Web Mercator limits (`REQ-MAP-087.6`). */
    internal fun clampMercatorLongitude(lon: Double): Double =
        lon.coerceIn(MIN_LONGITUDE_DEG, MAX_LONGITUDE_DEG)
    private const val INDEX_ENTRY_PAIR_BYTES = 10
    private const val INDEX_ENTRY_SINGLE_BYTES = 5
    private const val BITMASK_INDEX_OFFSET = 0x7FFFFFFFFFL
    private const val WAY_TILE_BITMASK_BYTES = 2
    private const val WAY_TAG_COUNT_MASK = 0x0F

    private const val MAX_BLOCK_INSPECT_BYTES = 65_536
    private const val MAX_CACHED_FILES = 32
    private const val MAX_CACHED_BLOCKS_PER_FILE = 16_384

    private const val SUB_TILE_MASK_16 = 0xFFFF
    private const val REAL_FEATURE_MASK_SHIFT = 16
    private const val EMPTY_BLOCK_MASKS = 0
    private const val FULL_BLOCK_MASKS = (SUB_TILE_MASK_16 shl REAL_FEATURE_MASK_SHIFT) or SUB_TILE_MASK_16
    private const val SUB_TILE_GRID_SHIFT = 2
    private const val SUB_TILE_COORD_MASK = 3L
    private const val SUB_TILE_MAX_COORD = 3
    private const val SUB_TILE_GRID_SIZE = 4
    private const val SUB_TILE_TOP_BIT_INDEX = 15
    private const val MIN_CLEARING_NAVIGABLE_NEIGHBORS = 2

    private const val TAG_CLASS_TRUNCATED = -1
    private const val TAG_CLASS_BACKGROUND = 0
    private const val TAG_CLASS_REAL = 1
    private const val TAG_CLASS_NAVIGABLE = 2
    private const val WAY_STEP_TRUNCATED_DENSE = -1
    private const val WAY_STEP_CORRUPT = -2
    private const val WAY_STEP_CLASS_SHIFT = 16

    private const val CACHE_LOAD_FACTOR = 0.75f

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

    private val NAVIGABLE_WAY_PREFIXES: List<String> = listOf(
        "highway=",
        "railway=",
        "route=",
        "aerialway=",
        "ferry="
    )

    private data class FileCacheKey(
        val path: String,
        val fileSizeBytes: Long,
        val lastModifiedMs: Long
    )

    private class CachedFileEntry(
        val header: OfflineMapTileIndexHeader?
    ) {
        private val blockCache = object : LinkedHashMap<Long, Int>(
            INITIAL_BLOCK_CACHE_CAPACITY,
            CACHE_LOAD_FACTOR,
            true
        ) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Int>?): Boolean =
                size > MAX_CACHED_BLOCKS_PER_FILE
        }

        @Synchronized
        fun getBlockMasks(blockNumber: Long): Int? = blockCache[blockNumber]

        @Synchronized
        fun putBlockMasks(blockNumber: Long, packedMasks: Int) {
            blockCache[blockNumber] = packedMasks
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
     * Returns `true` iff [rawTag] identifies a navigable road, trail, rail, route, aerialway, or
     * ferry way whose 16-bit `wayTileBitmask` populates a block's `navigableMask` (`REQ-MAP-074.1`,
     * `ATT-10169`).
     */
    @JvmStatic
    fun isNavigableWayTag(rawTag: String): Boolean {
        val normalized = rawTag.trim().lowercase(Locale.ROOT)
        return NAVIGABLE_WAY_PREFIXES.any { prefix -> normalized.startsWith(prefix) }
    }

    /**
     * Returns the Mapsforge v3–v5 16-bit `wayTileBitmask` bit for `baseZoom + 2` sub-tile
     * (`subX in 0..3`, `subY in 0..3`), matching `org.mapsforge.map.reader.QueryCalculations`:
     * `(0,0) -> 0x8000` (top-left) through `(3,3) -> 0x0001` (bottom-right).
     */
    @JvmStatic
    fun subTileBitFor(subX: Int, subY: Int): Int =
        1 shl (SUB_TILE_TOP_BIT_INDEX - (subY * SUB_TILE_GRID_SIZE + subX))

    private fun packSubTileMasks(navigableMask: Int, realFeatureMask: Int): Int =
        ((realFeatureMask and SUB_TILE_MASK_16) shl REAL_FEATURE_MASK_SHIFT) or
            (navigableMask and SUB_TILE_MASK_16)

    private fun unpackNavigableMask(packed: Int): Int = packed and SUB_TILE_MASK_16

    private fun unpackRealFeatureMask(packed: Int): Int =
        (packed ushr REAL_FEATURE_MASK_SHIFT) and SUB_TILE_MASK_16

    /**
     * Convenience single-coordinate check returning `true` when [file] has verified `z16`
     * road/trail coverage at ([lat], [lon]), `false` when uncovered or outside the sub-file grid,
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
        val subZoom = subFile.subTileZoomLevel.toByte()
        val pointBlocks = LongArray(points.size)
        val pointTxSub = LongArray(points.size)
        val pointTySub = LongArray(points.size)
        val uncachedBlocks = LinkedHashSet<Long>()
        for (i in points.indices) {
            val pt = points[i]
            val block = if (pt.lat.isFinite() && pt.lon.isFinite() && header.boundingBox.contains(pt.lat, pt.lon)) {
                val txSub = MercatorProjection.longitudeToTileX(clampMercatorLongitude(pt.lon), subZoom).toLong()
                val tySub = MercatorProjection.latitudeToTileY(clampMercatorLatitude(pt.lat), subZoom).toLong()
                pointTxSub[i] = txSub
                pointTySub[i] = tySub
                subFile.blockNumberForTile(txSub ushr SUB_TILE_GRID_SHIFT, tySub ushr SUB_TILE_GRID_SHIFT)
            } else {
                OfflineMapSubFileIndex.INVALID_BLOCK_NUMBER
            }
            pointBlocks[i] = block
            if (block >= 0L && entry.getBlockMasks(block) == null) {
                uncachedBlocks.add(block)
            }
        }

        val primaryOk = uncachedBlocks.isEmpty() || inspectUncachedBlocks(file, entry, header, uncachedBlocks)
        val neighborsOk = primaryOk && run {
            val neighborBlocks = collectNeededNeighborBlocks(entry, subFile, pointBlocks, pointTxSub, pointTySub)
            neighborBlocks.isEmpty() || inspectUncachedBlocks(file, entry, header, neighborBlocks)
        }
        return if (neighborsOk) {
            BooleanArray(points.size) { i ->
                isSubTileCovered(entry, subFile, pointBlocks[i], pointTxSub[i], pointTySub[i])
            }
        } else {
            null
        }
    }

    private fun collectNeededNeighborBlocks(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        pointBlocks: LongArray,
        pointTxSub: LongArray,
        pointTySub: LongArray
    ): Set<Long> {
        val out = LinkedHashSet<Long>()
        for (i in pointBlocks.indices) {
            val block = pointBlocks[i]
            if (block >= 0L) {
                val masks = entry.getBlockMasks(block) ?: EMPTY_BLOCK_MASKS
                if (needsCrossBlockNeighborCheck(masks, pointTxSub[i], pointTySub[i])) {
                    addUncachedNeighborBlocks(entry, subFile, pointTxSub[i], pointTySub[i], out)
                }
            }
        }
        return out
    }

    private fun needsCrossBlockNeighborCheck(masks: Int, txSub: Long, tySub: Long): Boolean {
        val navMask = unpackNavigableMask(masks)
        val subX = (txSub and SUB_TILE_COORD_MASK).toInt()
        val subY = (tySub and SUB_TILE_COORD_MASK).toInt()
        val bit = subTileBitFor(subX, subY)
        val onEdgeX = subX == 0 || subX == SUB_TILE_MAX_COORD
        val onEdgeY = subY == 0 || subY == SUB_TILE_MAX_COORD
        val isClearingCandidate = navMask != 0 &&
            (navMask and bit) == 0 &&
            (unpackRealFeatureMask(masks) and bit) != 0
        return isClearingCandidate && (onEdgeX || onEdgeY)
    }

    private fun addUncachedNeighborBlocks(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        txSub: Long,
        tySub: Long,
        out: MutableSet<Long>
    ) {
        for (dy in -1..1) {
            for (dx in -1..1) {
                val nBlock = resolveUncachedNeighborBlock(entry, subFile, txSub + dx.toLong(), tySub + dy.toLong())
                if (nBlock >= 0L) {
                    out.add(nBlock)
                }
            }
        }
    }

    private fun resolveUncachedNeighborBlock(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        nxSub: Long,
        nySub: Long
    ): Long {
        if (nxSub < 0L || nySub < 0L) return OfflineMapSubFileIndex.INVALID_BLOCK_NUMBER
        val nBlock = subFile.blockNumberForTile(nxSub ushr SUB_TILE_GRID_SHIFT, nySub ushr SUB_TILE_GRID_SHIFT)
        return if (nBlock >= 0L && entry.getBlockMasks(nBlock) == null) {
            nBlock
        } else {
            OfflineMapSubFileIndex.INVALID_BLOCK_NUMBER
        }
    }

    private fun isSubTileCovered(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        blockNumber: Long,
        txSub: Long,
        tySub: Long
    ): Boolean {
        if (blockNumber < 0L) return false
        val masks = entry.getBlockMasks(blockNumber) ?: EMPTY_BLOCK_MASKS
        val navMask = unpackNavigableMask(masks)
        val bit = subTileBitFor((txSub and SUB_TILE_COORD_MASK).toInt(), (tySub and SUB_TILE_COORD_MASK).toInt())
        val directHit = (navMask and bit) != 0
        val clearingCandidate = !directHit && navMask != 0 && (unpackRealFeatureMask(masks) and bit) != 0
        return directHit || (
            clearingCandidate &&
                countNavigable3x3Neighbors(entry, subFile, txSub, tySub) >= MIN_CLEARING_NAVIGABLE_NEIGHBORS
            )
    }

    private fun countNavigable3x3Neighbors(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        txSub: Long,
        tySub: Long
    ): Int {
        var count = 0
        for (dy in -1..1) {
            for (dx in -1..1) {
                if ((dx != 0 || dy != 0) && hasNavigableSubTile(entry, subFile, txSub + dx, tySub + dy)) {
                    count++
                }
            }
        }
        return count
    }

    private fun hasNavigableSubTile(
        entry: CachedFileEntry,
        subFile: OfflineMapSubFileIndex,
        txSub: Long,
        tySub: Long
    ): Boolean {
        if (txSub < 0L || tySub < 0L) return false
        val block = subFile.blockNumberForTile(txSub ushr SUB_TILE_GRID_SHIFT, tySub ushr SUB_TILE_GRID_SHIFT)
        val masks = if (block >= 0L) entry.getBlockMasks(block) ?: EMPTY_BLOCK_MASKS else EMPTY_BLOCK_MASKS
        val bit = subTileBitFor((txSub and SUB_TILE_COORD_MASK).toInt(), (tySub and SUB_TILE_COORD_MASK).toInt())
        return (unpackNavigableMask(masks) and bit) != 0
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
                    val packedMasks = inspectSingleBlock(channel, header, blockNumber, indexBuf)
                    entry.putBlockMasks(blockNumber, packedMasks)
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
    ): Int {
        val subFile = header.coverageSubFile
        val isLastBlock = blockNumber + 1L == subFile.numberOfBlocks
        val bytesToRead = if (isLastBlock) INDEX_ENTRY_SINGLE_BYTES else INDEX_ENTRY_PAIR_BYTES
        val entryPos = subFile.indexStartAddress + blockNumber * BYTES_PER_INDEX_ENTRY

        indexBuf.clear()
        indexBuf.limit(bytesToRead)
        if (!readFullyChannel(channel, entryPos, indexBuf)) return EMPTY_BLOCK_MASKS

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
        return if (validRange) {
            inspectBlockPayload(
                channel = channel,
                header = header,
                blockOffset = subFile.startAddress + currentPointer,
                blockSize = blockSize
            )
        } else {
            EMPTY_BLOCK_MASKS
        }
    }

    private fun inspectBlockPayload(
        channel: FileChannel,
        header: OfflineMapTileIndexHeader,
        blockOffset: Long,
        blockSize: Long
    ): Int {
        val inspectLen = blockSize.coerceAtMost(MAX_BLOCK_INSPECT_BYTES.toLong()).toInt()
        val bytes = ByteArray(inspectLen)
        val loaded = readFullyChannel(channel, blockOffset, ByteBuffer.wrap(bytes))
        val reader = MapsforgeBinaryReader(bytes)
        val headerOk = loaded && (!header.isDebugFile || reader.skip(BLOCK_DEBUG_SIGNATURE_BYTES))
        val counts = if (headerOk) {
            readBlockZoomCounts(reader, header.coverageSubFile.zoomTableRows)
        } else {
            null
        }
        val truncatedBuffer = blockSize > inspectLen.toLong()
        return when {
            counts == null -> EMPTY_BLOCK_MASKS
            counts.first > 0 && counts.second <= 0 -> FULL_BLOCK_MASKS
            counts.second <= 0 -> EMPTY_BLOCK_MASKS
            else -> collectBlockSubTileMasks(reader, header, counts.second, truncatedBuffer)
        }
    }

    private fun readBlockZoomCounts(reader: MapsforgeBinaryReader, rows: Int): Pair<Int, Int>? {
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

    private fun collectBlockSubTileMasks(
        reader: MapsforgeBinaryReader,
        header: OfflineMapTileIndexHeader,
        totalWays: Int,
        truncatedBuffer: Boolean
    ): Int {
        val firstWayOffset = reader.readVbeUInt()
        val canReadWays = firstWayOffset != null && reader.skip(firstWayOffset)
        if (!canReadWays) {
            return if (firstWayOffset != null && truncatedBuffer) FULL_BLOCK_MASKS else EMPTY_BLOCK_MASKS
        }

        var navigableMask = 0
        var realFeatureMask = 0
        var wayIdx = 0
        var stopScanning = false
        var truncatedDense = false
        while (wayIdx < totalWays && !stopScanning) {
            val step = inspectNextWay(reader, header, truncatedBuffer)
            when {
                step == WAY_STEP_TRUNCATED_DENSE -> {
                    truncatedDense = true
                    stopScanning = true
                }
                step == WAY_STEP_CORRUPT -> stopScanning = true
                else -> {
                    val tagClass = step ushr WAY_STEP_CLASS_SHIFT
                    val wayBitmask = step and SUB_TILE_MASK_16
                    if (tagClass == TAG_CLASS_NAVIGABLE) {
                        navigableMask = navigableMask or wayBitmask
                        realFeatureMask = realFeatureMask or wayBitmask
                    } else if (tagClass == TAG_CLASS_REAL) {
                        realFeatureMask = realFeatureMask or wayBitmask
                    }
                    stopScanning = navigableMask == SUB_TILE_MASK_16
                    wayIdx++
                }
            }
        }
        return if (truncatedDense || navigableMask == SUB_TILE_MASK_16) {
            FULL_BLOCK_MASKS
        } else {
            packSubTileMasks(navigableMask, realFeatureMask)
        }
    }

    private fun inspectNextWay(
        reader: MapsforgeBinaryReader,
        header: OfflineMapTileIndexHeader,
        truncatedBuffer: Boolean
    ): Int {
        val debugOk = !header.isDebugFile || reader.skip(WAY_DEBUG_SIGNATURE_BYTES)
        val wayDataSize = if (debugOk) reader.readVbeUInt() else null
        val wayEndLong = if (wayDataSize != null) reader.position.toLong() + wayDataSize.toLong() else -1L
        val minSizeOk = wayDataSize != null && wayDataSize >= WAY_TILE_BITMASK_BYTES + 1
        val wayBitmask = if (minSizeOk) reader.readUShort() else null
        val specialByte = if (wayBitmask != null) reader.readUByte() else null
        val tagClass = if (specialByte != null) {
            classifyWayTags(reader, specialByte and WAY_TAG_COUNT_MASK, header)
        } else {
            TAG_CLASS_TRUNCATED
        }
        return finalizeWayStep(reader, wayDataSize, wayEndLong, wayBitmask, tagClass, truncatedBuffer)
    }

    private fun finalizeWayStep(
        reader: MapsforgeBinaryReader,
        wayDataSize: Int?,
        wayEndLong: Long,
        wayBitmask: Int?,
        tagClass: Int,
        truncatedBuffer: Boolean
    ): Int = when {
        wayDataSize != null && wayDataSize < WAY_TILE_BITMASK_BYTES + 1 -> WAY_STEP_CORRUPT
        tagClass == TAG_CLASS_TRUNCATED || wayBitmask == null ->
            if (truncatedBuffer) WAY_STEP_TRUNCATED_DENSE else WAY_STEP_CORRUPT
        wayEndLong < reader.position.toLong() -> WAY_STEP_CORRUPT
        wayEndLong > reader.limit.toLong() ->
            if (truncatedBuffer) WAY_STEP_TRUNCATED_DENSE else WAY_STEP_CORRUPT
        else -> {
            reader.seek(wayEndLong.toInt())
            (tagClass shl WAY_STEP_CLASS_SHIFT) or (wayBitmask and SUB_TILE_MASK_16)
        }
    }

    private fun classifyWayTags(
        reader: MapsforgeBinaryReader,
        numTags: Int,
        header: OfflineMapTileIndexHeader
    ): Int {
        var result = TAG_CLASS_BACKGROUND
        var valid = true
        var i = 0
        while (i < numTags && valid) {
            val tagId = reader.readVbeUInt()
            if (tagId == null) {
                valid = false
            } else if (tagId in header.isNavigableWayTag.indices && header.isNavigableWayTag[tagId]) {
                result = TAG_CLASS_NAVIGABLE
            } else if (result == TAG_CLASS_BACKGROUND &&
                tagId in header.isBackgroundWayTag.indices &&
                !header.isBackgroundWayTag[tagId]
            ) {
                result = TAG_CLASS_REAL
            }
            i++
        }
        return if (valid) result else TAG_CLASS_TRUNCATED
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
     * Parses the complete Mapsforge v3–v5 binary file header, way-tag classification, and detail
     * sub-file index descriptor from [file].
     */
    internal fun parseHeader(file: File): OfflineMapTileIndexHeader? =
        MapsforgeTileIndexHeaderDecoder.parseHeader(file)

    internal fun selectCoverageSubFile(
        subFiles: List<OfflineMapSubFileIndex>
    ): OfflineMapSubFileIndex? = MapsforgeTileIndexHeaderDecoder.selectCoverageSubFile(subFiles)
}
