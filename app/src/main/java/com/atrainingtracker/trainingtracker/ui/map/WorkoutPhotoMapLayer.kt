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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.min

/**
 * Deterministic semantics test tags for Full-Screen Workout map photo thumbnail markers,
 * Layers sheet toggle, and multi-photo preview stepping (`REQ-MAP-079`, `TST-MAP-079`).
 */
internal object WorkoutPhotoMapTestTags {
    const val FULLSCREEN_LAYER_ROW = "fullscreen_map_layer_photos"
    const val PREVIEW_PAGER = "workout_photo_preview_pager"
    const val PREVIEW_COUNTER = "workout_photo_preview_counter"
    const val PREVIEW_PREV_BUTTON = "workout_photo_preview_prev"
    const val PREVIEW_NEXT_BUTTON = "workout_photo_preview_next"
}

internal const val WORKOUT_PHOTO_MARKER_Z_INDEX = 48.0f
internal const val DEFAULT_PHOTO_GROUP_RADIUS_METERS = 35.0

private const val MILLIS_PER_SECOND = 1_000L
private const val MAX_DISPLAYED_BADGE_COUNT = 99
private const val MAX_FALLBACK_DECODE_ATTEMPTS = 5
private const val MARKER_ANCHOR_X = 0.5f
private const val MARKER_ANCHOR_Y = 1.0f
private const val DECODE_TARGET_DP = 48f
private const val DECODE_MIN_PX = 96
private const val DECODE_MAX_PX = 192
private const val BYTES_PER_ARGB_PIXEL = 4

/**
 * A workout photo resolved to a valid geographic coordinate on the Full-Screen Workout map
 * (`REQ-MAP-079.2`).
 */
data class ResolvedWorkoutPhotoLocation(
    val photo: WorkoutPhotoEntry,
    val position: LatLng,
    val isInterpolated: Boolean
)

/**
 * One or more co-located workout photos represented by a single framed thumbnail marker
 * (`REQ-MAP-079.3`).
 */
data class WorkoutPhotoMarkerGroup(
    val id: String,
    val position: LatLng,
    val photos: List<WorkoutPhotoEntry>,
    val badgeText: String?
) {
    val primaryPhoto: WorkoutPhotoEntry get() = photos.first()
    val count: Int get() = photos.size
}

/**
 * Selects the best available GPS track for in-memory timestamp interpolation (`REQ-MAP-079.2`).
 */
internal fun resolvePhotoInterpolationTrack(
    tracks: List<MapTrack>,
    activeScrubPath: List<PathPoint>?
): List<PathPoint> {
    val bestTrackPoints = tracks.firstOrNull { it.type == TrackType.BEST }?.path
        ?: tracks.firstOrNull { it.path.isNotEmpty() }?.path
    return when {
        !bestTrackPoints.isNullOrEmpty() && bestTrackPoints.any { it.timeSec > 0L } -> bestTrackPoints
        !activeScrubPath.isNullOrEmpty() -> activeScrubPath
        else -> bestTrackPoints.orEmpty()
    }
}

/**
 * Resolves geographic marker coordinates for each attached [WorkoutPhotoEntry] (`REQ-MAP-079.2`):
 * 1. Persisted `latitude`/`longitude` when valid (rejecting Null-Island `(0.0, 0.0)`, `NaN`, or out-of-range).
 * 2. Linear interpolation along valid GPS [trackPoints] using [WorkoutPhotoEntry.takenAtMs] strictly
 *    within the workout time window `[workoutStartMs, workoutStartMs + effectiveDurationSec * 1000]`.
 * 3. Graceful skip when neither valid coordinates nor an in-workout timestamp / valid GPS track exist.
 */
internal fun resolveWorkoutPhotoLocations(
    photos: List<WorkoutPhotoEntry>,
    trackPoints: List<PathPoint>,
    workoutStartTimeS: Long,
    workoutDurationSec: Long
): List<ResolvedWorkoutPhotoLocation> {
    if (photos.isEmpty()) return emptyList()
    val validTrack = trackPoints.filter { GeoUtils.isValidGpsCoordinate(it.latLng.latitude, it.latLng.longitude) }
    val trackMaxTimeSec = validTrack.maxOfOrNull { it.timeSec } ?: 0L
    val effectiveDurationSec = maxOf(workoutDurationSec.coerceAtLeast(0L), trackMaxTimeSec)
    val cumulativeDistances = if (validTrack.size >= 2) computeCumulativeDistances(validTrack) else null

    return photos.mapNotNull { photo ->
        resolveSinglePhotoLocation(
            photo = photo,
            validTrack = validTrack,
            cumulativeDistances = cumulativeDistances,
            workoutStartTimeS = workoutStartTimeS,
            effectiveDurationSec = effectiveDurationSec
        )
    }
}

private fun resolveSinglePhotoLocation(
    photo: WorkoutPhotoEntry,
    validTrack: List<PathPoint>,
    cumulativeDistances: DoubleArray?,
    workoutStartTimeS: Long,
    effectiveDurationSec: Long
): ResolvedWorkoutPhotoLocation? {
    val lat = photo.latitude
    val lng = photo.longitude
    return if (GeoUtils.isValidGpsCoordinate(lat, lng)) {
        ResolvedWorkoutPhotoLocation(
            photo = photo,
            position = LatLng(lat!!, lng!!),
            isInterpolated = false
        )
    } else {
        interpolatePhotoAlongTrack(
            takenAtMs = photo.takenAtMs,
            validTrack = validTrack,
            cumulativeDistances = cumulativeDistances,
            workoutStartTimeS = workoutStartTimeS,
            effectiveDurationSec = effectiveDurationSec
        )?.let { pos ->
            ResolvedWorkoutPhotoLocation(photo = photo, position = pos, isInterpolated = true)
        }
    }
}

private fun interpolatePhotoAlongTrack(
    takenAtMs: Long?,
    validTrack: List<PathPoint>,
    cumulativeDistances: DoubleArray?,
    workoutStartTimeS: Long,
    effectiveDurationSec: Long
): LatLng? {
    val validInputs = takenAtMs != null && takenAtMs > 0L && workoutStartTimeS > 0L && validTrack.isNotEmpty()
    if (!validInputs) return null

    val workoutStartMs = workoutStartTimeS * MILLIS_PER_SECOND
    val workoutEndMs = workoutStartMs + effectiveDurationSec * MILLIS_PER_SECOND
    val candidate = if (takenAtMs in workoutStartMs..workoutEndMs) {
        val elapsedSec = (takenAtMs - workoutStartMs).toDouble() / MILLIS_PER_SECOND.toDouble()
        val hasTimestamps = validTrack.any { it.timeSec > 0L }
        when {
            validTrack.size == 1 -> validTrack.first().latLng
            hasTimestamps -> interpolateByTrackTimestamp(validTrack, elapsedSec)
            effectiveDurationSec > 0L -> interpolateByTrackProgress(
                validTrack = validTrack,
                cumulativeDistances = cumulativeDistances,
                fraction = (elapsedSec / effectiveDurationSec.toDouble()).coerceIn(0.0, 1.0)
            )
            else -> validTrack.first().latLng
        }
    } else {
        null
    }
    return candidate?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
}

private fun interpolateByTrackTimestamp(
    validTrack: List<PathPoint>,
    elapsedSec: Double
): LatLng {
    val sorted = if (isNonDecreasingTimestamps(validTrack)) validTrack else validTrack.sortedBy { it.timeSec }
    val first = sorted.first()
    val last = sorted.last()
    return when {
        elapsedSec <= first.timeSec.toDouble() -> first.latLng
        elapsedSec >= last.timeSec.toDouble() -> last.latLng
        else -> interpolateWithinSortedTimestamps(sorted, elapsedSec)
    }
}

private fun isNonDecreasingTimestamps(points: List<PathPoint>): Boolean {
    for (i in 1 until points.size) {
        if (points[i].timeSec < points[i - 1].timeSec) return false
    }
    return true
}

private fun interpolateWithinSortedTimestamps(
    sorted: List<PathPoint>,
    elapsedSec: Double
): LatLng {
    var result = sorted.last().latLng
    for (i in 0 until sorted.lastIndex) {
        val p0 = sorted[i]
        val p1 = sorted[i + 1]
        if (elapsedSec in p0.timeSec.toDouble()..p1.timeSec.toDouble()) {
            val span = (p1.timeSec - p0.timeSec).toDouble()
            val fraction = if (span > 0.0) ((elapsedSec - p0.timeSec) / span).coerceIn(0.0, 1.0) else 0.0
            result = lerpLatLng(p0.latLng, p1.latLng, fraction)
            break
        }
    }
    return result
}

private fun interpolateByTrackProgress(
    validTrack: List<PathPoint>,
    cumulativeDistances: DoubleArray?,
    fraction: Double
): LatLng {
    val totalLength = cumulativeDistances?.lastOrNull() ?: 0.0
    return if (cumulativeDistances != null && totalLength > 0.0) {
        interpolateAlongDistances(validTrack, cumulativeDistances, fraction * totalLength)
    } else {
        val scaledIdx = fraction * validTrack.lastIndex.toDouble()
        val low = scaledIdx.toInt().coerceIn(0, validTrack.lastIndex)
        val high = (low + 1).coerceAtMost(validTrack.lastIndex)
        lerpLatLng(validTrack[low].latLng, validTrack[high].latLng, scaledIdx - low)
    }
}

private fun interpolateAlongDistances(
    validTrack: List<PathPoint>,
    cumulativeDistances: DoubleArray,
    targetDist: Double
): LatLng {
    var result = validTrack.last().latLng
    for (i in 0 until validTrack.lastIndex) {
        val d0 = cumulativeDistances[i]
        val d1 = cumulativeDistances[i + 1]
        if (targetDist in d0..d1) {
            val span = d1 - d0
            val localFrac = if (span > 0.0) ((targetDist - d0) / span).coerceIn(0.0, 1.0) else 0.0
            result = lerpLatLng(validTrack[i].latLng, validTrack[i + 1].latLng, localFrac)
            break
        }
    }
    return result
}

private fun computeCumulativeDistances(points: List<PathPoint>): DoubleArray {
    val cum = DoubleArray(points.size)
    var acc = 0.0
    for (i in 1 until points.size) {
        val a = points[i - 1].latLng
        val b = points[i].latLng
        acc += GeoUtils.haversineDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        cum[i] = acc
    }
    return cum
}

private const val PHOTO_MAX_LAT_DEG = 90.0
private const val PHOTO_HALF_CIRCLE_DEG = 180.0
private const val PHOTO_FULL_CIRCLE_DEG = 360.0

internal fun lerpLatLng(a: LatLng, b: LatLng, fraction: Double): LatLng {
    val safeFraction = if (fraction.isFinite()) fraction.coerceIn(0.0, 1.0) else 0.0
    val lat = (a.latitude + (b.latitude - a.latitude) * safeFraction).coerceIn(-PHOTO_MAX_LAT_DEG, PHOTO_MAX_LAT_DEG)
    var dLng = b.longitude - a.longitude
    if (dLng > PHOTO_HALF_CIRCLE_DEG) {
        dLng -= PHOTO_FULL_CIRCLE_DEG
    } else if (dLng < -PHOTO_HALF_CIRCLE_DEG) {
        dLng += PHOTO_FULL_CIRCLE_DEG
    }
    val rawLng = a.longitude + dLng * safeFraction
    val wrappedLng = ((rawLng + PHOTO_HALF_CIRCLE_DEG) % PHOTO_FULL_CIRCLE_DEG + PHOTO_FULL_CIRCLE_DEG) %
        PHOTO_FULL_CIRCLE_DEG - PHOTO_HALF_CIRCLE_DEG
    val lng = if (wrappedLng == -PHOTO_HALF_CIRCLE_DEG && rawLng > 0.0) PHOTO_HALF_CIRCLE_DEG else wrappedLng
    return LatLng(lat, lng)
}

/**
 * Formats the compact count badge for grouped photo markers (`REQ-MAP-079.3`).
 * Returns `null` for single photos, `"2"`..`"99"` for 2..99 photos, and `"99+"` beyond 99.
 */
internal fun formatPhotoGroupBadge(count: Int): String? = when {
    count <= 1 -> null
    count <= MAX_DISPLAYED_BADGE_COUNT -> count.toString()
    else -> "${MAX_DISPLAYED_BADGE_COUNT}+"
}

private class MutablePhotoCluster(initial: ResolvedWorkoutPhotoLocation) {
    val members = mutableListOf(initial)
    private var sumLat = initial.position.latitude
    private var sumSinLng = kotlin.math.sin(Math.toRadians(initial.position.longitude))
    private var sumCosLng = kotlin.math.cos(Math.toRadians(initial.position.longitude))

    val centroidLat: Double get() = (sumLat / members.size.toDouble()).coerceIn(-90.0, 90.0)
    val centroidLng: Double
        get() = if (kotlin.math.hypot(sumSinLng, sumCosLng) < 1e-12) {
            members.first().position.longitude
        } else {
            Math.toDegrees(kotlin.math.atan2(sumSinLng, sumCosLng))
        }

    fun add(item: ResolvedWorkoutPhotoLocation) {
        members.add(item)
        sumLat += item.position.latitude
        val lngRad = Math.toRadians(item.position.longitude)
        sumSinLng += kotlin.math.sin(lngRad)
        sumCosLng += kotlin.math.cos(lngRad)
    }

    fun toGroup(): WorkoutPhotoMarkerGroup {
        val photos = members.map { it.photo }
        val stableId = photos.joinToString(separator = "_") { "${it.id}:${it.filePath.hashCode()}" }
        return WorkoutPhotoMarkerGroup(
            id = stableId,
            position = LatLng(centroidLat, centroidLng),
            photos = photos,
            badgeText = formatPhotoGroupBadge(photos.size)
        )
    }
}

/**
 * Deterministically clusters co-located workout photos within [clusterRadiusMeters] (Haversine)
 * in chronological order (`takenAtMs`, `id`), yielding a single representative marker at the group
 * centroid with a compact count badge when `photos.size > 1` (`REQ-MAP-079.3`).
 */
internal fun groupColocatedWorkoutPhotos(
    resolvedPhotos: List<ResolvedWorkoutPhotoLocation>,
    clusterRadiusMeters: Double = DEFAULT_PHOTO_GROUP_RADIUS_METERS
): List<WorkoutPhotoMarkerGroup> {
    if (resolvedPhotos.isEmpty()) return emptyList()
    val ordered = resolvedPhotos.sortedWith(
        compareBy<ResolvedWorkoutPhotoLocation>(
            { it.photo.takenAtMs ?: Long.MAX_VALUE },
            { it.photo.id },
            { it.photo.filePath }
        )
    )
    val clusters = mutableListOf<MutablePhotoCluster>()
    ordered.forEach { item ->
        val nearest = findNearestClusterWithinRadius(clusters, item.position, clusterRadiusMeters)
        if (nearest != null) {
            nearest.add(item)
        } else {
            clusters.add(MutablePhotoCluster(item))
        }
    }
    return clusters.map { it.toGroup() }
}

private fun findNearestClusterWithinRadius(
    clusters: List<MutablePhotoCluster>,
    position: LatLng,
    radiusMeters: Double
): MutablePhotoCluster? {
    var bestCluster: MutablePhotoCluster? = null
    var bestDistance = Double.MAX_VALUE
    clusters.forEach { cluster ->
        val dist = GeoUtils.haversineDistanceMeters(
            cluster.centroidLat,
            cluster.centroidLng,
            position.latitude,
            position.longitude
        )
        if (dist <= radiusMeters && dist < bestDistance) {
            bestDistance = dist
            bestCluster = cluster
        }
    }
    return bestCluster
}

/**
 * Bounded LRU marker bitmap cache & framed rounded thumbnail renderer for Full-Screen Workout map
 * photo markers (`REQ-MAP-079.4`, `REQ-STB-027.3`).
 *
 * Enforces both an entry cap ([MAX_ENTRIES] = 64) and a tracked byte ceiling ([MAX_CACHE_BYTES] = 4 MiB),
 * decodes source bitmaps strictly off the main thread, and registers [clear] in [MapMemoryTrimHelper].
 */
internal object WorkoutPhotoMarkerIconCache {
    internal const val MAX_ENTRIES = 64
    internal const val MAX_CACHE_BYTES = 4 * 1024 * 1024

    private const val THUMB_SIZE_DP = 44f
    private const val FRAME_PADDING_DP = 3f
    private const val OUTER_CORNER_RADIUS_DP = 10f
    private const val INNER_CORNER_RADIUS_DP = 7f
    private const val OUTLINE_STROKE_DP = 1f
    private const val POINTER_WIDTH_DP = 10f
    private const val POINTER_HEIGHT_DP = 6f
    private const val SHADOW_MARGIN_DP = 3f
    private const val SHADOW_OFFSET_Y_DP = 1.5f
    private const val BADGE_HEIGHT_DP = 18f
    private const val BADGE_HORIZONTAL_PAD_DP = 5f
    private const val BADGE_OVERHANG_DP = 5f
    private const val BADGE_BORDER_DP = 1.5f
    private const val BADGE_TEXT_SIZE_DP = 10.5f
    private const val CAMERA_BODY_WIDTH_RATIO = 0.56f
    private const val CAMERA_BODY_HEIGHT_RATIO = 0.38f
    private const val CAMERA_BODY_CORNER_DP = 2.5f
    private const val CAMERA_PRISM_WIDTH_RATIO = 0.24f
    private const val CAMERA_PRISM_HEIGHT_RATIO = 0.11f
    private const val CAMERA_LENS_RADIUS_RATIO = 0.12f
    private const val CAMERA_LENS_STROKE_DP = 1.6f
    private const val INITIAL_CACHE_CAPACITY = 16
    private const val CACHE_LOAD_FACTOR = 0.75f

    internal data class CacheKey(
        val groupId: String,
        val primaryFilePath: String,
        val badgeText: String?,
        val isDark: Boolean,
        val densityBits: Int
    )

    private data class CacheEntry(
        val descriptor: BitmapDescriptor,
        val byteCount: Int
    )

    internal data class RenderedMarkerBitmap(
        val bitmap: Bitmap,
        val byteCount: Int
    )

    private val cache = LinkedHashMap<CacheKey, CacheEntry>(INITIAL_CACHE_CAPACITY, CACHE_LOAD_FACTOR, true)
    private var trackedBytes: Int = 0

    internal fun buildKey(
        group: WorkoutPhotoMarkerGroup,
        isDark: Boolean,
        density: Float
    ): CacheKey = CacheKey(
        groupId = group.id,
        primaryFilePath = group.primaryPhoto.filePath,
        badgeText = group.badgeText,
        isDark = isDark,
        densityBits = java.lang.Float.floatToRawIntBits(density.coerceAtLeast(1f))
    )

    @Synchronized
    fun getCached(key: CacheKey): BitmapDescriptor? = cache[key]?.descriptor

    @Synchronized
    fun put(
        key: CacheKey,
        descriptor: BitmapDescriptor,
        byteCount: Int,
        maxEntries: Int = MAX_ENTRIES,
        maxCacheBytes: Int = MAX_CACHE_BYTES
    ) {
        val safeBytes = byteCount.coerceAtLeast(1)
        cache.remove(key)?.let { old -> trackedBytes = (trackedBytes - old.byteCount).coerceAtLeast(0) }
        if (safeBytes <= maxCacheBytes && maxEntries > 0) {
            cache[key] = CacheEntry(descriptor = descriptor, byteCount = safeBytes)
            trackedBytes += safeBytes
            evictToBudgetLocked(maxEntries = maxEntries, maxCacheBytes = maxCacheBytes)
        }
    }

    private fun evictToBudgetLocked(maxEntries: Int, maxCacheBytes: Int) {
        val iterator = cache.entries.iterator()
        while ((cache.size > maxEntries || trackedBytes > maxCacheBytes) && iterator.hasNext()) {
            val eldest = iterator.next()
            trackedBytes = (trackedBytes - eldest.value.byteCount).coerceAtLeast(0)
            iterator.remove()
        }
    }

    @Synchronized
    fun clear() {
        cache.clear()
        trackedBytes = 0
    }

    @VisibleForTesting
    @Synchronized
    fun size(): Int = cache.size

    @VisibleForTesting
    @Synchronized
    fun currentBytes(): Int = trackedBytes

    /**
     * Decodes a downsampled representative photo and renders the framed marker bitmap off the main
     * thread (`REQ-MAP-079.4`). Falls back gracefully to subsequent group photos or a framed camera
     * placeholder when source files are deleted or unreadable.
     */
    internal fun renderMarkerBitmapOffMain(
        context: Context,
        group: WorkoutPhotoMarkerGroup,
        isDark: Boolean,
        density: Float
    ): RenderedMarkerBitmap {
        val safeDensity = density.coerceAtLeast(1f)
        val maxDim = (DECODE_TARGET_DP * safeDensity).toInt().coerceIn(DECODE_MIN_PX, DECODE_MAX_PX)
        val decoded = decodeFirstReadablePhoto(context, group.photos, maxDim)
        val markerBitmap = try {
            renderFramedThumbnailBitmap(
                sourceBitmap = decoded,
                badgeText = group.badgeText,
                isDark = isDark,
                density = safeDensity
            )
        } finally {
            decoded?.recycle()
        }
        val estimatedBytes = markerBitmap.allocationByteCount.takeIf { it > 0 }
            ?: (markerBitmap.width * markerBitmap.height * BYTES_PER_ARGB_PIXEL)
        return RenderedMarkerBitmap(bitmap = markerBitmap, byteCount = estimatedBytes)
    }

    private fun decodeFirstReadablePhoto(
        context: Context,
        photos: List<WorkoutPhotoEntry>,
        maxDim: Int
    ): Bitmap? {
        var result: Bitmap? = null
        val candidates = photos.take(MAX_FALLBACK_DECODE_ATTEMPTS)
        for (entry in candidates) {
            val bmp = PhotoTrackOverlayComposer.decodeSampledBitmap(context, entry.uri, maxDim = maxDim)
            if (bmp != null) {
                result = bmp
                break
            }
        }
        return result
    }

    @VisibleForTesting
    internal fun renderFramedThumbnailBitmap(
        sourceBitmap: Bitmap?,
        badgeText: String?,
        isDark: Boolean,
        density: Float
    ): Bitmap {
        val d = density.coerceAtLeast(1f)
        val framePad = FRAME_PADDING_DP * d
        val cardSize = THUMB_SIZE_DP * d + framePad * 2f
        val pointerW = POINTER_WIDTH_DP * d
        val pointerH = POINTER_HEIGHT_DP * d
        val shadowMargin = SHADOW_MARGIN_DP * d
        val badgeMargin = if (badgeText != null) BADGE_OVERHANG_DP * d else 0f

        val leftPad = shadowMargin
        val topPad = shadowMargin + badgeMargin
        val rightPad = shadowMargin + badgeMargin
        val totalWidth = ceil((leftPad + cardSize + rightPad).toDouble()).toInt().coerceAtLeast(1)
        val totalHeight = ceil((topPad + cardSize + pointerH + shadowMargin).toDouble()).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(totalWidth, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cardRect = RectF(leftPad, topPad, leftPad + cardSize, topPad + cardSize)
        val innerRect = RectF(
            cardRect.left + framePad,
            cardRect.top + framePad,
            cardRect.right - framePad,
            cardRect.bottom - framePad
        )
        val outerRadius = OUTER_CORNER_RADIUS_DP * d
        val pointerPath = buildPointerPath(cardRect, pointerW, pointerH)

        drawMarkerFrameAndPointer(canvas, cardRect, pointerPath, outerRadius, isDark, d)
        drawInnerPhotoOrPlaceholder(canvas, innerRect, sourceBitmap, isDark, d)
        if (badgeText != null) {
            drawCountBadge(canvas, cardRect, badgeText, isDark, d)
        }
        return bitmap
    }

    private fun buildPointerPath(cardRect: RectF, pointerW: Float, pointerH: Float): Path {
        val cx = cardRect.centerX()
        val topY = cardRect.bottom - 1f
        return Path().apply {
            moveTo(cx - pointerW / 2f, topY)
            lineTo(cx, cardRect.bottom + pointerH)
            lineTo(cx + pointerW / 2f, topY)
            close()
        }
    }

    private fun drawMarkerFrameAndPointer(
        canvas: Canvas,
        cardRect: RectF,
        pointerPath: Path,
        outerRadius: Float,
        isDark: Boolean,
        density: Float
    ) {
        val shadowOffset = SHADOW_OFFSET_Y_DP * density
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = TTColor.PhotoMarkerShadow.toArgb()
        }
        val shadowCard = RectF(cardRect).apply { offset(0f, shadowOffset) }
        canvas.drawRoundRect(shadowCard, outerRadius, outerRadius, shadowPaint)
        canvas.save()
        canvas.translate(0f, shadowOffset)
        canvas.drawPath(pointerPath, shadowPaint)
        canvas.restore()

        val frameFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (if (isDark) TTColor.PhotoMarkerFrameDark else TTColor.PhotoMarkerFrameLight).toArgb()
        }
        canvas.drawRoundRect(cardRect, outerRadius, outerRadius, frameFillPaint)
        canvas.drawPath(pointerPath, frameFillPaint)

        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = OUTLINE_STROKE_DP * density
            color = (if (isDark) TTColor.PhotoMarkerOutlineDark else TTColor.PhotoMarkerOutlineLight).toArgb()
        }
        canvas.drawRoundRect(cardRect, outerRadius, outerRadius, outlinePaint)
    }

    private fun drawInnerPhotoOrPlaceholder(
        canvas: Canvas,
        innerRect: RectF,
        sourceBitmap: Bitmap?,
        isDark: Boolean,
        density: Float
    ) {
        val innerRadius = INNER_CORNER_RADIUS_DP * density
        val clipPath = Path().apply {
            addRoundRect(innerRect, innerRadius, innerRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)
        if (sourceBitmap != null && sourceBitmap.width > 0 && sourceBitmap.height > 0) {
            val side = min(sourceBitmap.width, sourceBitmap.height)
            val srcLeft = (sourceBitmap.width - side) / 2
            val srcTop = (sourceBitmap.height - side) / 2
            val srcRect = Rect(srcLeft, srcTop, srcLeft + side, srcTop + side)
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(sourceBitmap, srcRect, innerRect, bitmapPaint)
        } else {
            drawCameraPlaceholder(canvas, innerRect, isDark, density)
        }
        canvas.restore()
    }

    private fun drawCameraPlaceholder(
        canvas: Canvas,
        innerRect: RectF,
        isDark: Boolean,
        density: Float
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (if (isDark) TTColor.PhotoMarkerPlaceholderBgDark else TTColor.PhotoMarkerPlaceholderBgLight)
                .toArgb()
        }
        canvas.drawRect(innerRect, bgPaint)

        val glyphColor = (
            if (isDark) TTColor.PhotoMarkerPlaceholderGlyphDark else TTColor.PhotoMarkerPlaceholderGlyphLight
            ).toArgb()
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = glyphColor
        }
        val size = innerRect.width()
        val cx = innerRect.centerX()
        val cy = innerRect.centerY()
        val bodyW = size * CAMERA_BODY_WIDTH_RATIO
        val bodyH = size * CAMERA_BODY_HEIGHT_RATIO
        val bodyRect = RectF(cx - bodyW / 2f, cy - bodyH / 2f + density, cx + bodyW / 2f, cy + bodyH / 2f + density)
        canvas.drawRoundRect(bodyRect, CAMERA_BODY_CORNER_DP * density, CAMERA_BODY_CORNER_DP * density, glyphPaint)

        val prismW = size * CAMERA_PRISM_WIDTH_RATIO
        val prismH = size * CAMERA_PRISM_HEIGHT_RATIO
        val prismRect = RectF(
            cx - prismW / 2f,
            bodyRect.top - prismH + density,
            cx + prismW / 2f,
            bodyRect.top + density
        )
        canvas.drawRoundRect(prismRect, density, density, glyphPaint)

        val lensHolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = CAMERA_LENS_STROKE_DP * density
            color = bgPaint.color
        }
        canvas.drawCircle(cx, bodyRect.centerY(), size * CAMERA_LENS_RADIUS_RATIO, lensHolePaint)
    }

    private fun drawCountBadge(
        canvas: Canvas,
        cardRect: RectF,
        badgeText: String,
        isDark: Boolean,
        density: Float
    ) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (if (isDark) TTColor.PhotoMarkerBadgeTextDark else TTColor.PhotoMarkerBadgeTextLight).toArgb()
            textSize = BADGE_TEXT_SIZE_DP * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val badgeH = BADGE_HEIGHT_DP * density
        val badgeW = (textPaint.measureText(badgeText) + BADGE_HORIZONTAL_PAD_DP * density * 2f)
            .coerceAtLeast(badgeH)
        val overhang = BADGE_OVERHANG_DP * density
        val right = (cardRect.right + overhang).coerceAtMost(canvas.width.toFloat() - density)
        val top = (cardRect.top - overhang).coerceAtLeast(density)
        val badgeRect = RectF(right - badgeW, top, right, top + badgeH)
        val radius = badgeH / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (if (isDark) TTColor.PhotoMarkerBadgeBgDark else TTColor.PhotoMarkerBadgeBgLight).toArgb()
        }
        canvas.drawRoundRect(badgeRect, radius, radius, fillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = BADGE_BORDER_DP * density
            color = (if (isDark) TTColor.PhotoMarkerFrameDark else TTColor.PhotoMarkerFrameLight).toArgb()
        }
        canvas.drawRoundRect(badgeRect, radius, radius, borderPaint)

        val fm = textPaint.fontMetrics
        val baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(badgeText, badgeRect.centerX(), baseline, textPaint)
    }
}

/**
 * Renders framed, rounded mini photo thumbnail markers strictly inside the Full-Screen Workout map
 * (`REQ-MAP-079`). Source photo decoding and bitmap composition run off the main thread on
 * [Dispatchers.IO] and cache through [WorkoutPhotoMarkerIconCache].
 */
@Composable
internal fun WorkoutPhotoMarkerLayer(
    photoGroups: List<WorkoutPhotoMarkerGroup>,
    onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit,
    context: Context
) {
    if (photoGroups.isEmpty()) return
    val isDark = LocalMapStyle.current.isDark
    val density = LocalDensity.current.density.coerceAtLeast(1f)

    photoGroups.forEach { group ->
        key(group.id, group.position.latitude, group.position.longitude) {
            WorkoutPhotoGroupMarker(
                group = group,
                isDark = isDark,
                density = density,
                context = context,
                onPhotoGroupClick = onPhotoGroupClick
            )
        }
    }
}

/**
 * Resolves a cached photo marker [BitmapDescriptor] for the current theme/density key, or renders
 * it off-main-thread on [ioDispatcher], converts via [descriptorFactory], caches it in
 * [WorkoutPhotoMarkerIconCache], and recycles the intermediate rendered [Bitmap] immediately
 * (`REQ-MAP-079.4`, `ATT-9905`).
 */
internal suspend fun resolveOrRenderPhotoMarkerDescriptor(
    context: Context,
    group: WorkoutPhotoMarkerGroup,
    isDark: Boolean,
    density: Float,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    descriptorFactory: (Bitmap) -> BitmapDescriptor? = { bitmap ->
        runCatching { BitmapDescriptorFactory.fromBitmap(bitmap) }.getOrNull()
    }
): BitmapDescriptor? {
    val cacheKey = WorkoutPhotoMarkerIconCache.buildKey(group = group, isDark = isDark, density = density)
    val cached = WorkoutPhotoMarkerIconCache.getCached(cacheKey)
    if (cached != null) return cached

    val rendered = withContext(ioDispatcher) {
        WorkoutPhotoMarkerIconCache.renderMarkerBitmapOffMain(
            context = context,
            group = group,
            isDark = isDark,
            density = density
        )
    }
    val descriptor = try {
        descriptorFactory(rendered.bitmap)
    } finally {
        rendered.bitmap.recycle()
    }
    if (descriptor != null) {
        WorkoutPhotoMarkerIconCache.put(
            key = cacheKey,
            descriptor = descriptor,
            byteCount = rendered.byteCount
        )
    }
    return descriptor
}

@Composable
private fun WorkoutPhotoGroupMarker(
    group: WorkoutPhotoMarkerGroup,
    isDark: Boolean,
    density: Float,
    context: Context,
    onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit
) {
    val contentDesc = if (group.count > 1) {
        stringResource(R.string.workout_map_photo_marker_group_desc, group.count)
    } else {
        group.primaryPhoto.caption?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.workout_map_photo_marker_single_desc)
    }
    val cacheKey = remember(group.id, group.primaryPhoto.filePath, group.badgeText, isDark, density) {
        WorkoutPhotoMarkerIconCache.buildKey(group = group, isDark = isDark, density = density)
    }
    val icon by produceState<BitmapDescriptor?>(
        initialValue = WorkoutPhotoMarkerIconCache.getCached(cacheKey),
        cacheKey,
        context
    ) {
        val resolved = resolveOrRenderPhotoMarkerDescriptor(
            context = context,
            group = group,
            isDark = isDark,
            density = density
        )
        if (resolved != null) {
            value = resolved
        }
    }
    if (icon != null) {
        val markerState = remember(group.id, group.position.latitude, group.position.longitude) {
            MarkerState(position = group.position)
        }
        Marker(
            state = markerState,
            icon = icon,
            contentDescription = contentDesc,
            anchor = Offset(MARKER_ANCHOR_X, MARKER_ANCHOR_Y),
            zIndex = WORKOUT_PHOTO_MARKER_Z_INDEX,
            onClick = {
                onPhotoGroupClick(group)
                true
            }
        )
    }
}
