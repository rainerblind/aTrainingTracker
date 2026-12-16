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
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.segments.SegmentHelper
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import java.util.Collections

private const val MAX_SENSOR_MARKER_CACHE_SIZE = 64
private const val COMPACT_DOT_ANTIALIAS_PADDING_DP = 1f
private const val MAX_DENSIFIED_SEGMENT_POINTS = 500
private const val MAX_DENSIFIED_TOTAL_POINTS = 50_000
private const val MIN_DEGREE_METERS_EPSILON = 1e-6

private fun safePositiveDensity(context: Context): Float {
    val d = context.resources.displayMetrics.density
    return if (d.isFinite() && d > 0f) d else 1f
}

private data class SensorMarkerCacheKey(
    val iconResId: Int,
    val pinColorArgb: Int,
    val iconColorArgb: Int,
    val densityBits: Int
)

private data class CompactDotMarkerCacheKey(
    val fillColorArgb: Int,
    val ringColorArgb: Int,
    val diameterBits: Int,
    val ringWidthBits: Int,
    val densityBits: Int
)

private val sensorMarkerCache: MutableMap<SensorMarkerCacheKey, BitmapDescriptor> =
    Collections.synchronizedMap(
        object : LinkedHashMap<SensorMarkerCacheKey, BitmapDescriptor>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<SensorMarkerCacheKey, BitmapDescriptor>?
            ): Boolean = size > MAX_SENSOR_MARKER_CACHE_SIZE
        }
    )

private val compactDotMarkerCache: MutableMap<CompactDotMarkerCacheKey, BitmapDescriptor> =
    Collections.synchronizedMap(
        object : LinkedHashMap<CompactDotMarkerCacheKey, BitmapDescriptor>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<CompactDotMarkerCacheKey, BitmapDescriptor>?
            ): Boolean = size > MAX_SENSOR_MARKER_CACHE_SIZE
        }
    )

@VisibleForTesting
internal fun clearSensorMarkerCache() {
    sensorMarkerCache.clear()
    compactDotMarkerCache.clear()
}

/** Renders the teardrop sensor pin + icon directly into a [Bitmap] (`REQ-MAP-078.4`). */
fun createSensorMarkerBitmap(
    context: Context,
    @DrawableRes iconResId: Int,
    pinColor: Color,
    iconColor: Color = Color.White
): Bitmap {
    val density = safePositiveDensity(context)
    val size = (36 * density).toInt().coerceAtLeast(1).coerceAtLeast(1)
    val iconSize = (18 * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    ContextCompat.getDrawable(context, R.drawable.ic_map_pin_base)?.mutate()?.apply {
        setTint(pinColor.toArgb())
        setBounds(0, 0, size, size)
        draw(canvas)
    }
    ContextCompat.getDrawable(context, iconResId)?.mutate()?.apply {
        setTint(iconColor.toArgb())
        val left = (size - iconSize) / 2
        val top = (size - iconSize) / 3
        setBounds(left, top, left + iconSize, top + iconSize)
        draw(canvas)
    }
    return bitmap
}

fun createSensorMarker(
    context: Context,
    @DrawableRes iconResId: Int,
    pinColor: Color,
    iconColor: Color = Color.White
): BitmapDescriptor? {
    val density = context.resources.displayMetrics.density
    val cacheKey = SensorMarkerCacheKey(
        iconResId, pinColor.toArgb(), iconColor.toArgb(), java.lang.Float.floatToRawIntBits(density)
    )
    sensorMarkerCache[cacheKey]?.let { return it }
    return saveBitmapDescriptorFactoryFromBitmap(createSensorMarkerBitmap(context, iconResId, pinColor, iconColor))
        ?.also { sensorMarkerCache[cacheKey] = it }
}

/**
 * Renders a compact circular endpoint dot with a contrasting ring into an Android [Bitmap]
 * for centered `(0.5f, 0.5f)` map preview markers (`REQ-MAP-083.4`).
 */
fun createCompactDotMarkerBitmap(
    context: Context,
    fillColor: Color,
    ringColor: Color,
    diameterDp: Float = PREVIEW_COMPACT_DOT_DIAMETER_DP,
    ringWidthDp: Float = PREVIEW_COMPACT_DOT_RING_WIDTH_DP
): Bitmap {
    val density = context.resources.displayMetrics.density
    val fillRadiusPx = (diameterDp / HALF_DIVISOR) * density
    val outerRadiusPx = fillRadiusPx + ringWidthDp * density
    val padPx = COMPACT_DOT_ANTIALIAS_PADDING_DP * density
    val sizePx = kotlin.math.ceil((outerRadiusPx + padPx) * HALF_DIVISOR).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = sizePx / HALF_DIVISOR

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ringColor.toArgb()
    }
    canvas.drawCircle(center, center, outerRadiusPx, ringPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor.toArgb()
    }
    canvas.drawCircle(center, center, fillRadiusPx, fillPaint)
    return bitmap
}

/**
 * Cached Google Maps [BitmapDescriptor] for compact circular Start/End preview dots (`REQ-MAP-083.4`).
 */
fun createCompactDotMarker(
    context: Context,
    fillColor: Color,
    ringColor: Color,
    diameterDp: Float = PREVIEW_COMPACT_DOT_DIAMETER_DP,
    ringWidthDp: Float = PREVIEW_COMPACT_DOT_RING_WIDTH_DP
): BitmapDescriptor? {
    val density = context.resources.displayMetrics.density
    val cacheKey = CompactDotMarkerCacheKey(
        fillColorArgb = fillColor.toArgb(),
        ringColorArgb = ringColor.toArgb(),
        diameterBits = java.lang.Float.floatToRawIntBits(diameterDp),
        ringWidthBits = java.lang.Float.floatToRawIntBits(ringWidthDp),
        densityBits = java.lang.Float.floatToRawIntBits(density)
    )
    compactDotMarkerCache[cacheKey]?.let { return it }
    return saveBitmapDescriptorFactoryFromBitmap(
        createCompactDotMarkerBitmap(context, fillColor, ringColor, diameterDp, ringWidthDp)
    )?.also { compactDotMarkerCache[cacheKey] = it }
}

/**
 * Creates a custom Google Maps marker with a theme-colored pin base and a white heart glyph.
 * Used for Lieblingsorte (known start locations) map visualization (REQ-UI-166).
 */
@Deprecated("Use createCenteredHeartGlyphMarker for concentric geofence alignment (REQ-MAP-063)")
fun createHeartPinMarker(
    context: Context,
    pinColor: Color,
    heartColor: Color = Color.White
): BitmapDescriptor? {
    val density = safePositiveDensity(context)
    val size = (36 * density).toInt().coerceAtLeast(1)

    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    // Draw white circle backing for the heart cutout
    val headRadius = size * 0.30f
    val headCenterX = size * 0.5f
    val headCenterY = size * 0.38f
    val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = heartColor.toArgb()
        style = Paint.Style.FILL
    }
    canvas.drawCircle(headCenterX, headCenterY, headRadius, heartPaint)

    // Draw pin with heart cutout tinted with pinColor
    val pinDrawable = ContextCompat.getDrawable(context, R.drawable.my_locations)?.mutate()
    pinDrawable?.let {
        it.setTint(pinColor.toArgb())
        it.setBounds(0, 0, size, size)
        it.draw(canvas)
    }

    return saveBitmapDescriptorFactoryFromBitmap(bitmap)
}

/**
 * Canonical Material Design Favorite vector icon path specification (24x24 coordinate grid).
 * Matches Icons.Default.Favorite / Icons.Filled.Favorite (REQ-UI-470.2).
 */
const val CANONICAL_MATERIAL_HEART_PATH_DATA =
    "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"

/**
 * Builds an android.graphics.Path following the canonical Material Design Favorite heart geometry,
 * centered at ([centerX], [centerY]) and scaled by [scale] (REQ-UI-470.2).
 */
fun buildCanonicalMaterialHeartPath(
    centerX: Float,
    centerY: Float,
    scale: Float
): Path {
    val path = Path()
    fun x(v: Float) = centerX + (v - 12f) * scale
    fun y(v: Float) = centerY + (v - 12.175f) * scale

    path.moveTo(x(12f), y(21.35f))
    path.lineTo(x(10.55f), y(20.03f))
    path.cubicTo(
        x(5.4f), y(15.36f),
        x(2f), y(12.28f),
        x(2f), y(8.5f)
    )
    path.cubicTo(
        x(2f), y(5.42f),
        x(4.42f), y(3f),
        x(7.5f), y(3f)
    )
    path.cubicTo(
        x(9.24f), y(3f),
        x(10.91f), y(3.81f),
        x(12f), y(5.09f)
    )
    path.cubicTo(
        x(13.09f), y(3.81f),
        x(14.76f), y(3f),
        x(16.5f), y(3f)
    )
    path.cubicTo(
        x(19.58f), y(3f),
        x(22f), y(5.42f),
        x(22f), y(8.5f)
    )
    path.cubicTo(
        x(22f), y(12.28f),
        x(18.6f), y(15.36f),
        x(13.45f), y(20.04f)
    )
    path.lineTo(x(12f), y(21.35f))
    path.close()
    return path
}

private const val HEART_GLYPH_PADDING_DP = 3f
private const val HEART_VIEWPORT_SCALE = 22f
private const val HEART_HALO_STROKE_DP = 3f
private const val HALF_DIVISOR = 2f

/**
 * Renders the compact, semi-transparent centered heart glyph with an opaque white halo as an
 * Android [Bitmap], shared by Google Maps markers and zero-OpenGL `OfflineOsmPreviewCanvas`
 * (`REQ-UI-470.2`, `REQ-MAP-078.7`).
 */
fun createCenteredHeartGlyphBitmap(
    context: Context,
    heartColor: Color,
    outlineColor: Color = Color.White,
    alpha: Float = 0.8f,
    sizeDp: Int = 16
): Bitmap {
    val density = context.resources.displayMetrics.density
    val glyphSize = (sizeDp * density).toInt().coerceAtLeast(1)
    val padding = (HEART_GLYPH_PADDING_DP * density).toInt()
    val totalSize = glyphSize + (padding * 2)

    val bitmap = Bitmap.createBitmap(totalSize, totalSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val centerX = totalSize / HALF_DIVISOR
    val centerY = totalSize / HALF_DIVISOR
    val scale = glyphSize / HEART_VIEWPORT_SCALE
    val path = buildCanonicalMaterialHeartPath(centerX, centerY, scale)

    // Opaque white halo outline to cleanly isolate marker from geofence stroke (ATT-6211)
    val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = HEART_HALO_STROKE_DP * density
        color = outlineColor.toArgb() // 100% opaque white halo barrier
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(path, outlinePaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = heartColor.copy(alpha = alpha).toArgb()
    }
    canvas.drawPath(path, fillPaint)
    return bitmap
}

/**
 * Creates a compact, semi-transparent centered heart glyph marker with an opaque white halo (REQ-UI-470.2).
 * Used for KnownLocation thumbnail maps to center inside the geofence circle without standing pin occlusion.
 *
 * Geometry is constructed from canonical Material Favorite icon coordinates scaled and centered concentrically.
 * The white halo outline is drawn fully opaque (alpha = 1.0f) to isolate the marker from geofence circle strokes.
 */
fun createCenteredHeartGlyphMarker(
    context: Context,
    heartColor: Color,
    outlineColor: Color = Color.White,
    alpha: Float = 0.8f,
    sizeDp: Int = 16
): BitmapDescriptor? = saveBitmapDescriptorFactoryFromBitmap(
    createCenteredHeartGlyphBitmap(
        context = context,
        heartColor = heartColor,
        outlineColor = outlineColor,
        alpha = alpha,
        sizeDp = sizeDp
    )
)

/**
 * Resolves semantic category color for waypoint badge rendering (REQ-MAP-033).
 */
fun resolveWaypointCategoryColor(type: WaypointType): Int {
    return when (type) {
        WaypointType.POI_SUMMIT -> 0xFFE65100.toInt()     // Deep Amber / Orange
        WaypointType.POI_WATER -> 0xFF0288D1.toInt()      // Azure Blue
        WaypointType.POI_BENCH -> 0xFF2E7D32.toInt()      // Forest Green
        WaypointType.POI_SHELTER -> 0xFF00695C.toInt()    // Pine Teal
        WaypointType.POI_FOOD -> 0xFFEF6C00.toInt()       // Coral Orange
        WaypointType.POI_VIEWPOINT -> 0xFF6A1B9A.toInt()  // Royal Purple
        WaypointType.POI_DANGER -> 0xFFD32F2F.toInt()     // Warning Red
        WaypointType.POI_FIRST_AID -> 0xFFC62828.toInt()   // Crimson
        WaypointType.TURN_LEFT,
        WaypointType.TURN_RIGHT,
        WaypointType.TURN_STRAIGHT -> 0xFF1565C0.toInt()  // Cobalt Blue
        WaypointType.GENERIC -> 0xFF546E7A.toInt()        // Slate
    }
}

/**
 * Default diameter for route waypoint badge markers in dp (REQ-MAP-037).
 * Reduced from 32 dp to 22 dp to optimize map glanceability and prevent polyline track occlusion.
 */
const val DEFAULT_WAYPOINT_MARKER_SIZE_DP = 22

/**
 * Creates a high-contrast circular badge marker with category-specific vibrant tinting,
 * a crisp white halo ring, an outer dark contrast hairline, and a centered white glyph (REQ-MAP-033, REQ-MAP-037).
 *
 * Geometry and strokes scale proportionally with [sizeDp], with hairline clamping to guarantee
 * crisp antialiased rendering across all screen densities.
 */
/**
 * Renders a circular route waypoint badge directly into an Android [Bitmap] without touching
 * `BitmapDescriptorFactory` (shared by Google Maps `createWaypointBadgeMarker` and zero-OpenGL
 * `OfflineOsmPreviewCanvas`, `REQ-MAP-078.4`).
 */
fun createWaypointBadgeBitmap(
    context: Context,
    type: WaypointType,
    sizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP
): Bitmap {
    val density = context.resources.displayMetrics.density
    val sizePx = (sizeDp * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val center = sizePx / 2f
    val scale = sizeDp / 32f

    // 1. Outer subtle dark contrast hairline / shadow stroke (scaled, min 0.75 dp)
    val darkStrokeWidth = (1f * density * scale).coerceAtLeast(0.75f * density)
    val darkStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = darkStrokeWidth
        color = 0x33000000
    }
    val outerRadius = center - (darkStrokeWidth / 2f)
    canvas.drawCircle(center, center, outerRadius, darkStrokePaint)

    // 2. Inner crisp white halo ring (scaled, min 1.25 dp)
    val haloStrokeWidth = (2f * density * scale).coerceAtLeast(1.25f * density)
    val whiteHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = haloStrokeWidth
        color = android.graphics.Color.WHITE
    }
    val haloRadius = outerRadius - (darkStrokeWidth / 2f) - (haloStrokeWidth / 2f)
    canvas.drawCircle(center, center, haloRadius, whiteHaloPaint)

    // 3. Category vibrant filled disc
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = resolveWaypointCategoryColor(type)
    }
    val fillRadius = (haloRadius - (haloStrokeWidth / 2f)).coerceAtLeast(1f)
    canvas.drawCircle(center, center, fillRadius, fillPaint)

    // 4. Centered white Maki glyph
    val iconSizePx = (sizePx * 0.55f).toInt().coerceAtLeast(1)
    val drawable = ContextCompat.getDrawable(context, type.iconResId)?.mutate()
    drawable?.let {
        it.setTint(android.graphics.Color.WHITE)
        val left = (sizePx - iconSizePx) / 2
        val top = (sizePx - iconSizePx) / 2
        it.setBounds(left, top, left + iconSizePx, top + iconSizePx)
        it.draw(canvas)
    }

    return bitmap
}

fun createWaypointBadgeMarker(
    context: Context,
    type: WaypointType,
    sizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP
): BitmapDescriptor? =
    saveBitmapDescriptorFactoryFromBitmap(createWaypointBadgeBitmap(context, type, sizeDp))

fun bitmapDescriptorFromVectorInternal(context: Context, resId: Int, sizeDp: Int, tint: Color?): BitmapDescriptor? {
    val drawable = ContextCompat.getDrawable(context, resId)?.mutate() ?: return null
    tint?.let { drawable.setTint(it.toArgb()) }
    val px = (sizeDp * safePositiveDensity(context)).toInt().coerceAtLeast(1)
    drawable.setBounds(0, 0, px, px)
    val bm = createBitmap(px, px, Bitmap.Config.ARGB_8888)
    drawable.draw(Canvas(bm))
    return saveBitmapDescriptorFactoryFromBitmap(bm)
}

fun vectorToBitmap(
    context: Context,
    @DrawableRes resId: Int,
    sizeDp: Int,
    mirror: Boolean = false,
    tint: Color,
): BitmapDescriptor? {
    if (resId == -1) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(tint.toArgb(), hsv)
        return runCatching { BitmapDescriptorFactory.defaultMarker(hsv[0]) }.getOrNull()
    }

    val drawable = ContextCompat.getDrawable(context, resId)?.mutate()
        ?: return runCatching { BitmapDescriptorFactory.defaultMarker() }.getOrNull()

    val density = safePositiveDensity(context)
    val sizePx = (sizeDp * density).toInt().coerceAtLeast(1)

    val bitmap = createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    if (mirror) {
        canvas.scale(-1f, 1f, sizePx / 2f, sizePx / 2f)
    }

    drawable.setBounds(0, 0, sizePx, sizePx)
    drawable.draw(canvas)

    return saveBitmapDescriptorFactoryFromBitmap(bitmap)
}

fun createTextMarkerBitmap(
    context: Context,
    text: String,
    emoji: String,
    textSizeIn: Float,
    @DrawableRes iconResId: Int
): BitmapDescriptor? {
    val density = safePositiveDensity(context)
    val safeTextSizeIn = if (textSizeIn.isFinite() && textSizeIn > 0f) textSizeIn else 12f
    val scaledTextSize = safeTextSizeIn * density

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = scaledTextSize
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    val iconSize = (scaledTextSize * 1.2f).toInt().coerceAtLeast(1)
    val iconBitmap = iconResId.let { res ->
        ContextCompat.getDrawable(context, res)?.let { drawable ->
            val bm = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            drawable.setBounds(0, 0, iconSize, iconSize)
            drawable.draw(canvas)
            bm
        }
    }

    val fullText = "$text $emoji"
    val textWidth = paint.measureText(fullText)
    val iconPadding = if (iconBitmap != null) 3f * density else 0f
    val totalWidth = (iconSize.toFloat() + iconPadding + textWidth + 4f).toInt().coerceAtLeast(1)

    val fontMetrics = paint.fontMetrics
    val height = (fontMetrics.bottom - fontMetrics.top + 0.5f).toInt().coerceAtLeast(1)
    val baseline = -fontMetrics.top

    val resultImage = Bitmap.createBitmap(totalWidth, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(resultImage)

    val shadowPaint = Paint(paint).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = android.graphics.Color.WHITE
    }

    val textX = if (iconBitmap != null) iconSize + iconPadding else 0f
    canvas.drawText(fullText, textX, baseline, shadowPaint)

    iconBitmap?.let {
        try {
            val glowPaint = Paint().apply {
                colorFilter = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(it, 2f, (height - iconSize) / 2f, glowPaint)
            canvas.drawBitmap(it, 0f, (height - iconSize) / 2f, null)
        } finally {
            // REQ-STB-027.1: Recycle intermediate icon bitmap after compositing onto resultImage
            // (never recycle resultImage, which is handed asynchronously to BitmapDescriptorFactory).
            it.recycle()
        }
    }

    canvas.drawText(fullText, textX, baseline, paint)

    return saveBitmapDescriptorFactoryFromBitmap(resultImage)
}

private const val ORTHO_HALF_LENGTH_METERS = 10
private const val ORTHO_MIN_LENGTH_EPSILON = 1e-9
private const val MAP_MAX_LAT_DEG = 90.0

private fun LatLng.hasFiniteCoords(): Boolean = latitude.isFinite() && longitude.isFinite()

fun calculateOrthogonalLine(point: LatLng, nextPoint: LatLng): List<LatLng> {
    val validInputs = point.hasFiniteCoords() && nextPoint.hasFiniteCoords()
    val latDegM = if (validInputs) SegmentHelper.LatitudeDegreeInMeters(point) else Double.NaN
    val lonDegM = if (validInputs) SegmentHelper.LongitudeDegreeInMeters(point) else Double.NaN
    val hasValidScale = latDegM.isFinite() && lonDegM.isFinite() &&
        latDegM > MIN_DEGREE_METERS_EPSILON && lonDegM > MIN_DEGREE_METERS_EPSILON
    val deltaLatM = if (hasValidScale) (nextPoint.latitude - point.latitude) * latDegM else 0.0
    val deltaLonM = if (hasValidScale) (nextPoint.longitude - point.longitude) * lonDegM else 0.0
    val length = Math.sqrt(deltaLatM * deltaLatM + deltaLonM * deltaLonM)
    if (!hasValidScale || !length.isFinite() || length <= ORTHO_MIN_LENGTH_EPSILON) return emptyList()

    val scaledDeltaLat = ORTHO_HALF_LENGTH_METERS * deltaLatM / length
    val scaledDeltaLon = ORTHO_HALF_LENGTH_METERS * deltaLonM / length
    val p1 = LatLng(
        (point.latitude + scaledDeltaLon / latDegM).coerceIn(-MAP_MAX_LAT_DEG, MAP_MAX_LAT_DEG),
        point.longitude - scaledDeltaLat / lonDegM
    )
    val p2 = LatLng(
        (point.latitude - scaledDeltaLon / latDegM).coerceIn(-MAP_MAX_LAT_DEG, MAP_MAX_LAT_DEG),
        point.longitude + scaledDeltaLat / lonDegM
    )
    return if (p1.hasFiniteCoords() && p2.hasFiniteCoords()) listOf(p1, p2) else emptyList()
}

fun calculateBearing(start: LatLng, end: LatLng): Double {
    val lat1 = Math.toRadians(start.latitude)
    val lon1 = Math.toRadians(start.longitude)
    val lat2 = Math.toRadians(end.latitude)
    val lon2 = Math.toRadians(end.longitude)
    val dLon = lon2 - lon1
    val y = Math.sin(dLon) * Math.cos(lat2)
    val x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon)
    return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0
}

fun saveBitmapDescriptorFactoryFromBitmap(bm: Bitmap): BitmapDescriptor? {
    try {
        return BitmapDescriptorFactory.fromBitmap(bm)
    } catch (e: Exception) {
        return null
    }
}

/**
 * Adds intermediate points to a path if the distance between consecutive points
 * exceeds [maxDistanceMeters]. This improves heatmap quality for sparse data by
 * ensuring consistent density along a vector.
 *
 * @param path The list of coordinates to densify.
 * @param maxDistanceMeters The maximum gap allowed between points.
 * @return A new list of coordinates with interpolated intermediate points.
 */
fun densifyPath(path: List<LatLng>, maxDistanceMeters: Double): List<LatLng> {
    if (path.isEmpty() || !maxDistanceMeters.isFinite() || maxDistanceMeters <= 0.0) {
        return path.take(MAX_DENSIFIED_TOTAL_POINTS)
    }
    val result = mutableListOf<LatLng>()
    var i = 0
    while (i < path.size - 1 && result.size < MAX_DENSIFIED_TOTAL_POINTS - 1) {
        val start = path[i]
        val end = path[i + 1]
        if (start.hasFiniteCoords()) {
            result.add(start)
            if (end.hasFiniteCoords()) appendDensifiedSegment(result, start, end, maxDistanceMeters)
        }
        i++
    }
    val last = path.last()
    if (last.hasFiniteCoords() && result.size < MAX_DENSIFIED_TOTAL_POINTS) {
        result.add(last)
    }
    return result
}

private fun appendDensifiedSegment(
    result: MutableList<LatLng>, start: LatLng, end: LatLng, maxDistanceMeters: Double
) {
    val distance = com.google.maps.android.SphericalUtil.computeDistanceBetween(start, end)
    if (!distance.isFinite() || distance <= maxDistanceMeters) return
    val remainingBudget = (MAX_DENSIFIED_TOTAL_POINTS - 1 - result.size).coerceAtLeast(0)
    val rawSegments = distance / maxDistanceMeters
    val numSegments = if (rawSegments.isFinite()) {
        rawSegments.toLong().coerceAtMost(MAX_DENSIFIED_SEGMENT_POINTS.toLong()).toInt()
            .coerceAtMost(remainingBudget)
    } else 0
    for (j in 1..numSegments) {
        val fraction = j.toDouble() / (numSegments + 1)
        result.add(com.google.maps.android.SphericalUtil.interpolate(start, end, fraction))
    }
}

/**
 * Creates a configured heatmap provider using the project's standard sequential gradient.
 *
 * Implementation:
 * 1. **Budget Enforcement**: Calculates a thinning factor if the total point count exceeds [maxPoints].
 * 2. **Densification**: If the budget allows, it adds intermediate points to low-frequency paths
 *    to prevent the "dotted line" effect on maps.
 * 3. **Mathematical Safety**: Validates intensity and gradient thresholds to prevent [IllegalArgumentException].
 *
 * @param allPaths The source coordinates for the heatmap.
 * @param radius The blur radius of each point in pixels.
 * @param densifyInterval The distance in meters used for path interpolation.
 * @param maxPoints The technical memory budget for this provider.
 * @param weight The individual weight of each point (affects "thickness").
 */
@Deprecated(
    message = "Replaced by PolylineHeatmapTileProvider for true line-density rendering without Gaussian KDE speed bias (ATT-4480 / REQ-MAP-056).",
    replaceWith = ReplaceWith("PolylineHeatmapTileProvider(allPaths, opacity)")
)
fun createHeatmapProvider(
    allPaths: List<List<LatLng>>,
    opacity: Double = 0.8,
    radius: Int = 10,
    densifyInterval: Double = 5.0,
    maxPoints: Int = 10000,
    weight: Double = 1.0,
    startIntensity: Float = 0.55f,
    maxIntensity: Double? = null
): com.google.maps.android.heatmaps.HeatmapTileProvider? {
    if (allPaths.isEmpty()) return null

    // 1. Calculate raw point count to determine global sampling step (ATT-504)
    val rawPointCount = allPaths.sumOf { it.size }
    
    // ATT-504 Fix: Calculate a global sampling step across all paths so every path in allPaths
    // is uniformly sampled rather than breaking early and truncating workouts.
    val samplingStep = if (rawPointCount > maxPoints) {
        Math.ceil(rawPointCount.toDouble() / (maxPoints * 0.9)).toInt().coerceAtLeast(1)
    } else 1

    // 2. Collect points with uniform path sampling (ATT-504)
    val allPoints = ArrayList<com.google.maps.android.heatmaps.WeightedLatLng>()

    for (path in allPaths) {
        if (path.isEmpty()) continue
        
        val processedPath = if (samplingStep > 1) {
            path.filterIndexed { index, _ -> index % samplingStep == 0 }
        } else {
            densifyPath(path, densifyInterval)
        }

        for (point in processedPath) {
            if (allPoints.size < maxPoints) {
                allPoints.add(com.google.maps.android.heatmaps.WeightedLatLng(point, weight))
            }
        }
    }

    if (allPoints.isEmpty()) return null

    // Modern sequential Blue gradient with ultra-light translucent alpha channels (ATT-504 & ATT-500 Fix)
    // Light Cyan -> Light Blue -> Light Deep Indigo
    // Ensures the heatmap acts as a thin, subtle density indicator that never bloats or dominates terrain.
    val colors = intArrayOf(
        0x3300E5FF,          // Low density: Soft Light Cyan (20% opacity)
        0x4D0000FF,          // Medium: Soft Light Blue (30% opacity)
        0x66311B92           // High density: Soft Light Indigo (40% opacity)
    )
    
    // Dynamically calculate intermediate points based on the provided startIntensity
    val midPoint = (startIntensity + 1.0f) / 2f
    val startPoints = floatArrayOf(startIntensity.coerceIn(0.01f, 0.9f), midPoint, 1.0f)
    val gradient = com.google.maps.android.heatmaps.Gradient(colors, startPoints)

    val builder = com.google.maps.android.heatmaps.HeatmapTileProvider.Builder()
        .weightedData(allPoints)
        .opacity(opacity)
        .radius(radius)
        .gradient(gradient)
    
    // ATT-342: Support manual max intensity for visual sharpening
    maxIntensity?.let { builder.maxIntensity(it) }

    return builder.build()
}
