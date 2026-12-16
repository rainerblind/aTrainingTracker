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
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseDurationFormatter
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import kotlinx.coroutines.flow.Flow
import java.text.DateFormat
import java.util.Date
import kotlin.math.ceil

/**
 * Deterministic semantics test tags for Workout Detail map pause markers, callout card, and layer
 * toggle (`REQ-WKO-042.4`, `TST-WKO-042.4`).
 */
internal object WorkoutPauseMapTestTags {
    const val CALLOUT_CARD = "workout_pause_callout_card"
    const val CALLOUT_CLOSE_BUTTON = "workout_pause_callout_close"
    const val INLINE_LAYER_ITEM = "track_layers_item_pauses"
    const val FULLSCREEN_LAYER_ROW = "fullscreen_map_layer_pauses"
}

internal const val WORKOUT_PAUSE_MARKER_Z_INDEX = 45.0f
internal const val WORKOUT_PAUSE_SELECTED_Z_INDEX = 46.0f
private const val MARKER_ANCHOR_CENTER = 0.5f
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val CALLOUT_BORDER_ALPHA = 0.7f
private const val PREVIEW_BASE_TIME_MS = 1_700_000_000_000L
private const val PREVIEW_WORKOUT_ID = 1L
private const val PREVIEW_AUTO_PAUSE_ID = 1L
private const val PREVIEW_MANUAL_PAUSE_ID = 2L
private const val PREVIEW_AUTO_DURATION_MS = 45_000L
private const val PREVIEW_AUTO_DURATION_SEC = 45L
private const val PREVIEW_AUTO_LAT = 48.77
private const val PREVIEW_AUTO_LNG = 9.18
private const val PREVIEW_AUTO_DISTANCE_M = 4_250.0
private const val PREVIEW_MANUAL_START_OFFSET_MS = 1_200_000L
private const val PREVIEW_MANUAL_END_OFFSET_MS = 1_392_000L
private const val PREVIEW_MANUAL_DURATION_SEC = 192L
private const val PREVIEW_MANUAL_LAT = 48.78
private const val PREVIEW_MANUAL_LNG = 9.19
private const val PREVIEW_MANUAL_DISTANCE_M = 12_800.0

/**
 * Resolves the centralized WCAG AA [TTColor] accent for a [WorkoutPauseType] in Light vs Dark/AMOLED.
 */
fun resolvePauseAccentColor(pauseType: WorkoutPauseType, isDarkTheme: Boolean): Color = when (pauseType) {
    WorkoutPauseType.AUTO -> if (isDarkTheme) TTColor.PauseAutoAccentDark else TTColor.PauseAutoAccentLight
    WorkoutPauseType.MANUAL -> if (isDarkTheme) TTColor.PauseManualAccentDark else TTColor.PauseManualAccentLight
    WorkoutPauseType.UNKNOWN -> if (isDarkTheme) TTColor.PauseUnknownAccentDark else TTColor.PauseUnknownAccentLight
}

/**
 * Resolves the semantic Material icon representing a [WorkoutPauseType].
 */
fun resolvePauseTypeIcon(pauseType: WorkoutPauseType): ImageVector = when (pauseType) {
    WorkoutPauseType.AUTO -> Icons.Default.PauseCircleOutline
    WorkoutPauseType.MANUAL -> Icons.Default.Pause
    WorkoutPauseType.UNKNOWN -> Icons.Default.Timer
}

/**
 * Bounded LRU bitmap cache for Workout Detail pause pill markers, registered in
 * [MapMemoryTrimHelper] for memory-pressure eviction (`REQ-STB-027.3`, `REQ-WKO-042.4`).
 */
internal object WorkoutPausePillIconCache {
    private const val MAX_ENTRIES = 96
    private const val PILL_HEIGHT_DP = 24f
    private const val HORIZONTAL_PADDING_DP = 7f
    private const val GLYPH_SIZE_DP = 10f
    private const val GLYPH_TEXT_GAP_DP = 4f
    private const val TEXT_SIZE_DP = 11f
    private const val BORDER_NORMAL_DP = 1.5f
    private const val BORDER_SELECTED_DP = 2.5f
    private const val SHADOW_MARGIN_DP = 2f
    private const val AUTO_RING_STROKE_DP = 1.2f
    private const val AUTO_RING_RADIUS_RATIO = 0.92f
    private const val AUTO_BAR_HEIGHT_RATIO = 0.54f
    private const val MANUAL_BAR_HEIGHT_RATIO = 0.78f
    private const val UNKNOWN_DOT_RADIUS_RATIO = 0.55f
    private const val TWIN_BAR_WIDTH_RATIO = 0.28f
    private const val TWIN_BAR_GAP_RATIO = 0.22f
    private const val TWIN_BAR_MIN_PX = 1.5f

    private data class CacheKey(
        val pauseType: WorkoutPauseType,
        val durationLabel: String,
        val isDark: Boolean,
        val isSelected: Boolean,
        val densityBits: Int
    )

    private val cache = object : LinkedHashMap<CacheKey, BitmapDescriptor>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, BitmapDescriptor>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun clear() {
        cache.clear()
    }

    @VisibleForTesting
    @Synchronized
    fun size(): Int = cache.size

    @Synchronized
    fun getOrCreate(
        context: Context,
        pauseType: WorkoutPauseType,
        durationLabel: String,
        isDark: Boolean,
        isSelected: Boolean,
        descriptorFactory: (Bitmap) -> BitmapDescriptor? = { bmp ->
            runCatching { BitmapDescriptorFactory.fromBitmap(bmp) }.getOrNull()
        }
    ): BitmapDescriptor? {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val key = CacheKey(
            pauseType = pauseType,
            durationLabel = durationLabel,
            isDark = isDark,
            isSelected = isSelected,
            densityBits = java.lang.Float.floatToRawIntBits(density)
        )
        cache[key]?.let { return it }
        val bitmap = renderPillBitmap(density, pauseType, durationLabel, isDark, isSelected)
        val descriptor = try {
            descriptorFactory(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        if (descriptor != null) {
            cache[key] = descriptor
        }
        return descriptor
    }

    @VisibleForTesting
    internal fun renderPillBitmap(
        density: Float,
        pauseType: WorkoutPauseType,
        durationLabel: String,
        isDark: Boolean,
        isSelected: Boolean
    ): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (if (isDark) TTColor.PausePillTextDark else TTColor.PausePillTextLight).toArgb()
            textSize = TEXT_SIZE_DP * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textWidth = textPaint.measureText(durationLabel)
        val padX = HORIZONTAL_PADDING_DP * density
        val glyphSize = GLYPH_SIZE_DP * density
        val gap = GLYPH_TEXT_GAP_DP * density
        val margin = SHADOW_MARGIN_DP * density

        val pillHeight = PILL_HEIGHT_DP * density
        val pillWidth = padX + glyphSize + gap + textWidth + padX
        val bitmapWidth = ceil((pillWidth + margin * 2f).toDouble()).toInt().coerceAtLeast(1)
        val bitmapHeight = ceil((pillHeight + margin * 2f).toDouble()).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(margin, margin, margin + pillWidth, margin + pillHeight)
        val radius = pillHeight / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (if (isDark) TTColor.PausePillSurfaceDark else TTColor.PausePillSurfaceLight).toArgb()
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        val accentArgb = resolvePauseAccentColor(pauseType, isDark).toArgb()
        val strokeWidth = (if (isSelected) BORDER_SELECTED_DP else BORDER_NORMAL_DP) * density
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            color = accentArgb
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val glyphCenterX = margin + padX + glyphSize / 2f
        val centerY = margin + pillHeight / 2f
        drawPauseGlyph(canvas, pauseType, glyphCenterX, centerY, glyphSize, accentArgb, density)

        val fm = textPaint.fontMetrics
        val textBaseline = centerY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(durationLabel, margin + padX + glyphSize + gap, textBaseline, textPaint)
        return bitmap
    }

    private fun drawPauseGlyph(
        canvas: Canvas,
        pauseType: WorkoutPauseType,
        cx: Float,
        cy: Float,
        size: Float,
        accentArgb: Int,
        density: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentArgb
            style = Paint.Style.FILL
        }
        val half = size / 2f
        when (pauseType) {
            WorkoutPauseType.AUTO -> {
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentArgb
                    style = Paint.Style.STROKE
                    strokeWidth = AUTO_RING_STROKE_DP * density
                }
                canvas.drawCircle(cx, cy, half * AUTO_RING_RADIUS_RATIO, ringPaint)
                drawTwinBars(canvas, cx, cy, size * AUTO_BAR_HEIGHT_RATIO, paint)
            }
            WorkoutPauseType.MANUAL -> {
                drawTwinBars(canvas, cx, cy, size * MANUAL_BAR_HEIGHT_RATIO, paint)
            }
            WorkoutPauseType.UNKNOWN -> {
                canvas.drawCircle(cx, cy, half * UNKNOWN_DOT_RADIUS_RATIO, paint)
            }
        }
    }

    private fun drawTwinBars(canvas: Canvas, cx: Float, cy: Float, height: Float, paint: Paint) {
        val barWidth = (height * TWIN_BAR_WIDTH_RATIO).coerceAtLeast(TWIN_BAR_MIN_PX)
        val gap = (height * TWIN_BAR_GAP_RATIO).coerceAtLeast(TWIN_BAR_MIN_PX)
        val top = cy - height / 2f
        val bottom = cy + height / 2f
        canvas.drawRect(cx - gap / 2f - barWidth, top, cx - gap / 2f, bottom, paint)
        canvas.drawRect(cx + gap / 2f, top, cx + gap / 2f + barWidth, bottom, paint)
    }
}

/**
 * Renders compact duration pill markers for mappable [WorkoutPause] items strictly on Workout
 * Detail maps (`REQ-WKO-042.4`). Pauses lacking valid GPS coordinates are silently skipped.
 */
@Composable
internal fun WorkoutPauseMarkerLayer(
    pauses: List<WorkoutPause>,
    selectedPauseId: Long?,
    onPauseClick: (WorkoutPause) -> Unit,
    context: Context
) {
    val isDark = LocalMapStyle.current.isDark
    val mappable = remember(pauses) { pauses.filter { it.hasValidLocation } }
    if (mappable.isEmpty()) return

    mappable.forEach { pause ->
        val lat = pause.latitude ?: return@forEach
        val lng = pause.longitude ?: return@forEach
        val position = LatLng(lat, lng)
        val isSelected = selectedPauseId != null && pause.id == selectedPauseId
        val durationLabel = WorkoutPauseDurationFormatter.formatPillDuration(pause.durationSec)

        key(pause.id, pause.startTimeMs, pause.pauseType) {
            val icon = remember(pause.pauseType, durationLabel, isDark, isSelected, context) {
                WorkoutPausePillIconCache.getOrCreate(
                    context = context,
                    pauseType = pause.pauseType,
                    durationLabel = durationLabel,
                    isDark = isDark,
                    isSelected = isSelected
                )
            }
            val markerState = remember(pause.id, lat, lng) {
                MarkerState(position = position)
            }
            Marker(
                state = markerState,
                icon = icon,
                anchor = Offset(MARKER_ANCHOR_CENTER, MARKER_ANCHOR_CENTER),
                zIndex = if (isSelected) WORKOUT_PAUSE_SELECTED_Z_INDEX else WORKOUT_PAUSE_MARKER_Z_INDEX,
                onClick = {
                    onPauseClick(pause)
                    true // Consume tap so inline map does not jump to fullscreen or open blank InfoWindow
                }
            )
        }
    }
}

/**
 * Compact `100%` opaque detail callout card displayed when tapping a pause marker on the Workout
 * Detail inline or fullscreen map (`REQ-WKO-042.4`, `docs/design_guidelines.md` §5.3 & §5.7).
 */
@Composable
fun WorkoutPauseCalloutCard(
    pause: WorkoutPause,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val accentColor = resolvePauseAccentColor(pause.pauseType, isDark)
    val typeLabel = resolvePauseTypeLabel(pause.pauseType)
    val durationText = remember(pause.durationSec) {
        WorkoutPauseDurationFormatter.formatPillDuration(pause.durationSec)
    }
    val subtitleText = buildPauseCalloutSubtitle(pause)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WorkoutPauseMapTestTags.CALLOUT_CARD),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accentColor.copy(alpha = CALLOUT_BORDER_ALPHA)),
        shadowElevation = 6.dp,
        tonalElevation = 0.dp
    ) {
        WorkoutPauseCalloutContent(
            pauseType = pause.pauseType,
            accentColor = accentColor,
            typeLabel = typeLabel,
            durationText = durationText,
            subtitleText = subtitleText,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun resolvePauseTypeLabel(pauseType: WorkoutPauseType): String = when (pauseType) {
    WorkoutPauseType.AUTO -> stringResource(R.string.workout_pause_type_auto)
    WorkoutPauseType.MANUAL -> stringResource(R.string.workout_pause_type_manual)
    WorkoutPauseType.UNKNOWN -> stringResource(R.string.workout_pause_type_unknown)
}

@Composable
private fun buildPauseCalloutSubtitle(pause: WorkoutPause): String {
    val startTimeFormatted = remember(pause.startTimeMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pause.startTimeMs))
    }
    val startedText = stringResource(R.string.workout_pause_callout_started_at, startTimeFormatted)
    val metricFormatter = LocalMetricFormatter.current
    val distanceText = remember(pause.distanceM, metricFormatter) {
        pause.distanceM?.takeIf { it.isFinite() && it >= 0.0 }?.let { dist ->
            metricFormatter.distance.format_with_units(dist)
        }
    }
    return if (distanceText != null) "$startedText • $distanceText" else startedText
}

@Composable
private fun WorkoutPauseCalloutContent(
    pauseType: WorkoutPauseType,
    accentColor: Color,
    typeLabel: String,
    durationText: String,
    subtitleText: String,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = resolvePauseTypeIcon(pauseType),
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(22.dp)
        )
        WorkoutPauseCalloutTextColumn(
            accentColor = accentColor,
            typeLabel = typeLabel,
            durationText = durationText,
            subtitleText = subtitleText,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(WorkoutPauseMapTestTags.CALLOUT_CLOSE_BUTTON)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.workout_pause_callout_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun WorkoutPauseCalloutTextColumn(
    accentColor: Color,
    typeLabel: String,
    durationText: String,
    subtitleText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = durationText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
        Text(
            text = subtitleText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Loads workout pauses reactively for Workout Detail maps, reloading automatically on in-place
 * workout crops via [cropSignature] and [WorkoutMutationEvent] (`REQ-WKO-042.1`, `REQ-WKO-042.4`).
 */
@Composable
internal fun rememberWorkoutDetailPauses(
    workoutId: Long,
    cropSignature: Any,
    overridePauses: List<WorkoutPause>?,
    mutationEvents: Flow<WorkoutMutationEvent>? = null
): List<WorkoutPause> {
    val context = LocalContext.current
    var mutationTick by remember(workoutId) { mutableIntStateOf(0) }
    LaunchedEffect(workoutId, overridePauses, mutationEvents) {
        if (overridePauses == null) {
            val events = mutationEvents ?: runCatching {
                WorkoutRepository.getInstance(context.applicationContext).workoutMutationEvents
            }.getOrNull()
            events?.collect { event ->
                val matches = (event as? WorkoutMutationEvent.Finalized)?.workoutId == workoutId ||
                    (event as? WorkoutMutationEvent.Deleted)?.workoutId == workoutId
                if (matches) mutationTick++
            }
        }
    }
    val loaded by produceState(
        initialValue = overridePauses ?: emptyList(),
        workoutId, cropSignature, mutationTick, overridePauses
    ) {
        value = overridePauses ?: runCatching {
            WorkoutPauseRepository.getInstance(context.applicationContext).getPausesForWorkout(workoutId).pauses
        }.getOrDefault(emptyList())
    }
    return loaded
}

@Preview(name = "Pause Callout Light", showBackground = true)
@Preview(name = "Pause Callout Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WorkoutPauseCalloutCardPreview() {
    val auto = WorkoutPause(
        id = PREVIEW_AUTO_PAUSE_ID,
        workoutId = PREVIEW_WORKOUT_ID,
        pauseType = WorkoutPauseType.AUTO,
        startTimeMs = PREVIEW_BASE_TIME_MS,
        endTimeMs = PREVIEW_BASE_TIME_MS + PREVIEW_AUTO_DURATION_MS,
        durationSec = PREVIEW_AUTO_DURATION_SEC,
        latitude = PREVIEW_AUTO_LAT,
        longitude = PREVIEW_AUTO_LNG,
        distanceM = PREVIEW_AUTO_DISTANCE_M
    )
    val manual = WorkoutPause(
        id = PREVIEW_MANUAL_PAUSE_ID,
        workoutId = PREVIEW_WORKOUT_ID,
        pauseType = WorkoutPauseType.MANUAL,
        startTimeMs = PREVIEW_BASE_TIME_MS + PREVIEW_MANUAL_START_OFFSET_MS,
        endTimeMs = PREVIEW_BASE_TIME_MS + PREVIEW_MANUAL_END_OFFSET_MS,
        durationSec = PREVIEW_MANUAL_DURATION_SEC,
        latitude = PREVIEW_MANUAL_LAT,
        longitude = PREVIEW_MANUAL_LNG,
        distanceM = PREVIEW_MANUAL_DISTANCE_M
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutPauseCalloutCard(pause = auto, onDismiss = {})
                WorkoutPauseCalloutCard(pause = manual, onDismiss = {})
            }
        }
    }
}
