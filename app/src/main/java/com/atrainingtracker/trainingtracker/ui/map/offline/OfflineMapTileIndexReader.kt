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

private object MapsforgeTileIndexHeaderDecoder {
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

private fun readFullyChannel(channel: FileChannel, offset: Long, target: ByteBuffer): Boolean {
    if (offset < 0L) return false
    var pos = offset
    var eof = false
    while (target.hasRemaining() && !eof) {
        val read = channel.read(target, pos)
        if (read < 0) eof = true else pos += read.toLong()
    }
    return !eof
}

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

private fun readUnsignedBigEndianLong(buf: ByteArray, offset: Int, byteCount: Int): Long {
    var value = 0L
    for (i in 0 until byteCount) {
        value = (value shl READER_BITS_PER_BYTE) or (buf[offset + i].toLong() and READER_LONG_BYTE_MASK)
    }
    return value
}

private class MapsforgeBinaryReader(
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
