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

package com.atrainingtracker.trainingtracker.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Domain contract supplying workout metadata for photo overlay rendering without coupling
 * `helpers/` upward to `ui.aftermath.WorkoutData` (`REQ-ARC-012.2`).
 */
interface PhotoOverlayWorkoutInfo {
    val id: Long
    val workoutName: String
    val sportName: String
    val formattedDate: String
    val mapPolyline: String
    val totalDistance: Double
    val activeTimeSec: Long
    val ascentMeters: Long
    val avgSpeedMps: Double
    val normalizedPowerWatts: Double?
}

/**
 * Projected track geometry holding scaled canvas coordinates, start/end markers, and bounding envelope.
 * (REQ-UI-447 / ATT-30)
 */
data class ProjectedTrack(
    val path: Path,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val bounds: RectF
)

/**
 * Pure 2D point representation for JVM unit testing without android.graphics dependencies.
 */
data class ProjectedPoint(val x: Float, val y: Float)

/**
 * Pure geometric projection envelope for JVM unit testing without android.graphics dependencies.
 */
data class TrackProjectionResult(
    val points: List<ProjectedPoint>,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val boundsLeft: Float,
    val boundsTop: Float,
    val boundsRight: Float,
    val boundsBottom: Float
) {
    val width: Float get() = boundsRight - boundsLeft
    val height: Float get() = boundsBottom - boundsTop
}

/**
 * Pure geometric 2D rectangle envelope for JVM unit testing without android.graphics dependencies.
 */
data class OverlayBoundingRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun toRectF(): RectF = RectF(left, top, right, bottom)
}

/**
 * Geometric layout dimensions for photo overlay composition (REQ-UI-447.3 / ATT-5472).
 */
data class OverlayLayoutDimensions(
    val footerHeight: Int,
    val footerTop: Float,
    val metricValueY: Float,
    val metricLabelY: Float,
    val dateY: Float,
    val titleY: Float,
    val scrimTop: Float,
    val trackRect: OverlayBoundingRect
)

/**
 * Engine for composing Strava/Garmin-style photo snapshots with 2D GPS track silhouette,
 * bottom gradient scrim, key workout metrics, and official branding footer (REQ-UI-447 / ATT-30).
 */
object PhotoTrackOverlayComposer {

    private const val MAX_DIMENSION = 1920
    private const val MIN_COS_LAT = 0.01
    private const val MIN_SPAN_DEG = 1e-7
    private const val REF_WIDTH_PX = 1080f
    private const val BASE_FOOTER_HEIGHT_PX = 125
    private const val MIN_FOOTER_HEIGHT_PX = 100
    private const val GAP_ABOVE_FOOTER_PX = 28f
    private const val METRIC_LABEL_OFFSET_PX = 46f
    private const val DATE_OFFSET_PX = 56f
    private const val TITLE_OFFSET_PX = 42f
    private const val SCRIM_TOP_PADDING_PX = 80f
    private const val TRACK_BASE_STROKE_PX = 8f
    private const val TRACK_MIN_STROKE_PX = 4f
    private const val TRACK_SHADOW_EXTRA_PX = 4f
    private const val TRACK_SHADOW_DX_PX = 2f
    private const val TRACK_SHADOW_DY_PX = 3f
    private const val MARKER_BASE_RADIUS_PX = 7f
    private const val MARKER_MIN_RADIUS_PX = 5f
    private const val MARKER_RIM_EXTRA_PX = 2f
    private const val TEXT_PAD_X_PX = 48f
    private const val METRIC_COLUMN_COUNT = 4f
    private const val TITLE_TEXT_SIZE_PX = 50f
    private const val DATE_TEXT_SIZE_PX = 26f
    private const val LABEL_TEXT_SIZE_PX = 20f
    private const val VALUE_TEXT_SIZE_PX = 38f
    private const val SHADOW_COLOR = 0x88000000.toInt()
    private const val START_DOT_COLOR = 0xFF4CAF50.toInt()
    private const val END_DOT_COLOR = 0xFFFF5722.toInt()
    private const val SCRIM_BOTTOM_COLOR = 0xD9000000.toInt()
    private const val DATE_TEXT_COLOR = 0xCCFFFFFF.toInt()
    private const val LABEL_TEXT_COLOR = 0xB3FFFFFF.toInt()
    private const val DARK_FOOTER_BG_COLOR = 0xAA000000.toInt()

    /**
     * Safely decodes a photo from [Uri] applying [BitmapFactory.Options.inSampleSize]
     * to prevent OutOfMemoryError on high-resolution camera photos.
     */
    fun decodeSampledBitmap(context: Context, uri: Uri, maxDim: Int = MAX_DIMENSION): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }

            if (options.outWidth <= 0 || options.outHeight <= 0) return null

            var sampleSize = 1
            while (options.outWidth / sampleSize > maxDim || options.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }?.let { ensureSoftwareBitmap(it) }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Calculates equirectangular projection of [points] into the specified bounding envelope
     * without android.graphics dependencies (REQ-UI-447.2).
     */
    fun calculateTrackProjection(
        points: List<LatLng>,
        targetLeft: Float,
        targetTop: Float,
        targetRight: Float,
        targetBottom: Float
    ): TrackProjectionResult? {
        if (points.size < 2) return null

        val meanLatRad = Math.toRadians(points.map { it.latitude }.average())
        val cosMeanLat = cos(meanLatRad).coerceAtLeast(MIN_COS_LAT)

        val minLat = points.minOf { it.latitude }
        val maxLat = points.maxOf { it.latitude }
        val minLng = points.minOf { it.longitude }
        val maxLng = points.maxOf { it.longitude }

        val xSpan = ((maxLng - minLng) * cosMeanLat).coerceAtLeast(MIN_SPAN_DEG)
        val ySpan = (maxLat - minLat).coerceAtLeast(MIN_SPAN_DEG)

        val targetWidth = (targetRight - targetLeft).coerceAtLeast(1f)
        val targetHeight = (targetBottom - targetTop).coerceAtLeast(1f)

        val scale = min(
            targetWidth / xSpan.toFloat(),
            targetHeight / ySpan.toFloat()
        )

        val projectedWidth = (xSpan * scale).toFloat()
        val projectedHeight = (ySpan * scale).toFloat()

        val offsetX = targetLeft + (targetWidth - projectedWidth) / 2f
        val offsetY = targetTop + (targetHeight - projectedHeight) / 2f

        val projectedPoints = ArrayList<ProjectedPoint>(points.size)
        points.forEach { pt ->
            val px = offsetX + ((pt.longitude - minLng) * cosMeanLat * scale).toFloat()
            val py = offsetY + ((maxLat - pt.latitude) * scale).toFloat()
            projectedPoints.add(ProjectedPoint(px, py))
        }

        val first = projectedPoints.first()
        val last = projectedPoints.last()

        return TrackProjectionResult(
            points = projectedPoints,
            startX = first.x,
            startY = first.y,
            endX = last.x,
            endY = last.y,
            boundsLeft = offsetX,
            boundsTop = offsetY,
            boundsRight = offsetX + projectedWidth,
            boundsBottom = offsetY + projectedHeight
        )
    }

    /**
     * Projects a list of [LatLng] coordinates into [targetRect] applying cosine-latitude
     * equirectangular scaling (Δx = Δλ · cos(φ_mean), Δy = -Δφ) to preserve geometric
     * aspect ratio across all latitudes without distortion (REQ-UI-447.2).
     */
    fun projectTrack(points: List<LatLng>, targetRect: RectF): ProjectedTrack? {
        val result = calculateTrackProjection(
            points,
            targetRect.left,
            targetRect.top,
            targetRect.right,
            targetRect.bottom
        ) ?: return null

        val path = Path()
        result.points.forEachIndexed { i, pt ->
            if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }

        return ProjectedTrack(
            path = path,
            startX = result.startX,
            startY = result.startY,
            endX = result.endX,
            endY = result.endY,
            bounds = RectF(result.boundsLeft, result.boundsTop, result.boundsRight, result.boundsBottom)
        )
    }

    internal fun calculateTrackRect(width: Int, height: Int): OverlayBoundingRect {
        val isPortrait = height > width
        return if (isPortrait) {
            OverlayBoundingRect(
                left = width * 0.50f,
                top = height * 0.05f,
                right = width * 0.92f,
                bottom = height * 0.25f
            )
        } else {
            OverlayBoundingRect(
                left = width * 0.45f,
                top = height * 0.08f,
                right = width * 0.92f,
                bottom = height * 0.48f
            )
        }
    }

    internal fun calculateLayoutDimensions(width: Int, height: Int): OverlayLayoutDimensions {
        val scaleRef = width.toFloat() / REF_WIDTH_PX
        val footerHeight = (BASE_FOOTER_HEIGHT_PX * scaleRef).roundToInt().coerceAtLeast(MIN_FOOTER_HEIGHT_PX)
        val footerTop = (height - footerHeight).toFloat()

        val gapAboveFooter = GAP_ABOVE_FOOTER_PX * scaleRef
        val metricValueY = footerTop - gapAboveFooter
        val metricLabelY = metricValueY - (METRIC_LABEL_OFFSET_PX * scaleRef)
        val dateY = metricLabelY - (DATE_OFFSET_PX * scaleRef)
        val titleY = dateY - (TITLE_OFFSET_PX * scaleRef)
        val scrimTop = (titleY - (SCRIM_TOP_PADDING_PX * scaleRef)).coerceAtLeast(0f)

        return OverlayLayoutDimensions(
            footerHeight = footerHeight,
            footerTop = footerTop,
            metricValueY = metricValueY,
            metricLabelY = metricLabelY,
            dateY = dateY,
            titleY = titleY,
            scrimTop = scrimTop,
            trackRect = calculateTrackRect(width, height)
        )
    }

    /**
     * Composes the photo with 2D GPS track silhouette, translucent bottom gradient scrim,
     * high-contrast metrics, and official branding footer.
     */
    fun composeOverlay(
        context: Context,
        photo: Bitmap,
        workoutData: PhotoOverlayWorkoutInfo
    ): Bitmap {
        val sPhoto = ensureSoftwareBitmap(photo)
        val width = sPhoto.width
        val height = sPhoto.height

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawBitmap(sPhoto, 0f, 0f, null)

        val scaleRef = width.toFloat() / REF_WIDTH_PX
        val layout = calculateLayoutDimensions(width, height)

        drawTrackOverlay(canvas, workoutData.mapPolyline, layout.trackRect.toRectF(), scaleRef)
        drawBottomScrim(canvas, width, height, layout.scrimTop)
        drawWorkoutMetrics(context, canvas, workoutData, width, layout, scaleRef)

        val darkFooterColors = ShareThemeColors(
            canvasBackground = Color.BLACK,
            footerBackground = DARK_FOOTER_BG_COLOR,
            footerTextColor = Color.WHITE
        )
        drawFooter(context, canvas, width, layout.footerTop, layout.footerHeight, darkFooterColors)

        return result
    }

    private fun drawTrackOverlay(
        canvas: Canvas,
        mapPolyline: String,
        trackRect: RectF,
        scaleRef: Float
    ) {
        val points = runCatching {
            PolyUtil.decode(mapPolyline).filter { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
        }.getOrDefault(emptyList())
        val projected = if (points.size >= 2) projectTrack(points, trackRect) else null
        if (projected == null) return

        val strokeWidth = (TRACK_BASE_STROKE_PX * scaleRef).coerceAtLeast(TRACK_MIN_STROKE_PX)
        val shadowPaint = Paint().apply {
            color = SHADOW_COLOR
            this.strokeWidth = strokeWidth + (TRACK_SHADOW_EXTRA_PX * scaleRef)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
        canvas.save()
        canvas.translate(TRACK_SHADOW_DX_PX * scaleRef, TRACK_SHADOW_DY_PX * scaleRef)
        canvas.drawPath(projected.path, shadowPaint)
        canvas.restore()

        val trackPaint = Paint().apply {
            color = Color.WHITE
            this.strokeWidth = strokeWidth
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
        canvas.drawPath(projected.path, trackPaint)

        drawTrackEndpointMarkers(canvas, projected, scaleRef)
    }

    private fun drawTrackEndpointMarkers(canvas: Canvas, projected: ProjectedTrack, scaleRef: Float) {
        val dotRadius = (MARKER_BASE_RADIUS_PX * scaleRef).coerceAtLeast(MARKER_MIN_RADIUS_PX)
        val rimRadius = dotRadius + (MARKER_RIM_EXTRA_PX * scaleRef)
        val rimPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val startPaint = Paint().apply {
            color = START_DOT_COLOR
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val endPaint = Paint().apply {
            color = END_DOT_COLOR
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        canvas.drawCircle(projected.startX, projected.startY, rimRadius, rimPaint)
        canvas.drawCircle(projected.startX, projected.startY, dotRadius, startPaint)
        canvas.drawCircle(projected.endX, projected.endY, rimRadius, rimPaint)
        canvas.drawCircle(projected.endX, projected.endY, dotRadius, endPaint)
    }

    private fun drawBottomScrim(canvas: Canvas, width: Int, height: Int, scrimTop: Float) {
        val scrimPaint = Paint().apply {
            shader = LinearGradient(
                0f, scrimTop,
                0f, height.toFloat(),
                Color.TRANSPARENT,
                SCRIM_BOTTOM_COLOR,
                Shader.TileMode.CLAMP
            )
            isAntiAlias = true
        }
        canvas.drawRect(0f, scrimTop, width.toFloat(), height.toFloat(), scrimPaint)
    }

    private fun drawWorkoutMetrics(
        context: Context,
        canvas: Canvas,
        workoutData: PhotoOverlayWorkoutInfo,
        width: Int,
        layout: OverlayLayoutDimensions,
        scaleRef: Float
    ) {
        val padX = TEXT_PAD_X_PX * scaleRef
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = TITLE_TEXT_SIZE_PX * scaleRef
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawText(workoutData.workoutName.ifEmpty { workoutData.sportName }, padX, layout.titleY, titlePaint)

        val datePaint = Paint().apply {
            color = DATE_TEXT_COLOR
            textSize = DATE_TEXT_SIZE_PX * scaleRef
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            isAntiAlias = true
        }
        canvas.drawText("${workoutData.formattedDate}  •  ${workoutData.sportName}", padX, layout.dateY, datePaint)

        val colWidth = (width - 2 * padX) / METRIC_COLUMN_COUNT
        val labelPaint = Paint().apply {
            color = LABEL_TEXT_COLOR
            textSize = LABEL_TEXT_SIZE_PX * scaleRef
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            isAntiAlias = true
        }
        val valuePaint = Paint().apply {
            color = Color.WHITE
            textSize = VALUE_TEXT_SIZE_PX * scaleRef
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }

        val statItems = buildStatItems(context, workoutData)
        statItems.forEachIndexed { idx, (label, valText) ->
            val colX = padX + (idx * colWidth)
            canvas.drawText(label, colX, layout.metricLabelY, labelPaint)
            canvas.drawText(valText, colX, layout.metricValueY, valuePaint)
        }
    }

    private fun buildStatItems(
        context: Context,
        workoutData: PhotoOverlayWorkoutInfo
    ): List<Pair<String, String>> {
        val distanceVal = DistanceFormatter().format_with_units(workoutData.totalDistance)
        val durationVal = TimeFormatter().format(workoutData.activeTimeSec)
        val ascentVal = AltitudeFormatter().format_with_units(workoutData.ascentMeters)
        val npWatts = workoutData.normalizedPowerWatts
        val hasPower = npWatts != null && npWatts > 0
        val speedOrPowerVal = if (hasPower) {
            "${npWatts.toInt()} W"
        } else {
            SpeedFormatter().format_with_units(workoutData.avgSpeedMps)
        }
        val speedOrPowerLabel = if (hasPower) {
            context.getString(R.string.normalized_power_short)
        } else {
            context.getString(R.string.speed)
        }
        return listOf(
            context.getString(R.string.distance) to distanceVal,
            context.getString(R.string.time_active) to durationVal,
            context.getString(R.string.ascent) to ascentVal,
            speedOrPowerLabel to speedOrPowerVal
        )
    }

    /**
     * Composes and dispatches the photo overlay snapshot via Android system share sheet.
     */
    suspend fun composeAndShare(
        context: Context,
        photo: Bitmap,
        workoutData: PhotoOverlayWorkoutInfo,
        shareSummaryText: String? = null
    ) = withContext(Dispatchers.Default) {
        val composed = composeOverlay(context, photo, workoutData)
        saveAndShare(context, composed, "workout_photo_${workoutData.id}.png", shareSummaryText)
    }
}
