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

import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors

private val CLIMB_BADGE_TEXT_SIZE = 10.sp
private val CLIMB_STEM_STROKE = 1.5.dp

internal data class ElevationSegment(
    val dist1: Double,
    val timeSec1: Long,
    val altNorm1: Float,
    val dist2: Double,
    val timeSec2: Long,
    val altNorm2: Float,
    val color: Color
)

/**
 * Precomputed per-climb summit and span metadata cached via `remember(climbs)` so the
 * `ElevationProfile` Canvas draw pass avoids O(n) summit scans per frame (`REQ-UI-2793`).
 */
internal data class CachedClimbDrawData(
    val category: ClimbCategory,
    val summitDistance: Double?,
    val summitAltitude: Double?,
    val startDistance: Double?,
    val endDistance: Double?,
    val bgColor: Color,
    val textColor: Color
)

internal class CachedClimbBadgePaints(
    val badgePaint: Paint,
    val bgPaint: Paint,
    val stemPaint: Paint
)

internal fun precomputeClimbDrawData(climbs: List<Climb>): List<CachedClimbDrawData> {
    if (climbs.isEmpty()) return emptyList()
    return climbs.map { climb ->
        val summitPt = climb.pathPoints.maxByOrNull { it.altitude ?: Double.NEGATIVE_INFINITY }
            ?: climb.pathPoints.lastOrNull()
        val (bgColor, textColor, _) = getClimbCategoryColors(climb.category)
        CachedClimbDrawData(
            category = climb.category,
            summitDistance = summitPt?.distance,
            summitAltitude = summitPt?.altitude,
            startDistance = climb.pathPoints.firstOrNull()?.distance,
            endDistance = climb.pathPoints.lastOrNull()?.distance,
            bgColor = bgColor,
            textColor = textColor
        )
    }
}

internal fun buildClimbBadgePaintCache(density: Density): Map<ClimbCategory, CachedClimbBadgePaints> {
    val badgeTextSizePx = with(density) { CLIMB_BADGE_TEXT_SIZE.toPx() }
    val stemStrokePx = with(density) { CLIMB_STEM_STROKE.toPx() }
    return ClimbCategory.entries.associateWith { category ->
        val (bgColor, textColor, _) = getClimbCategoryColors(category)
        CachedClimbBadgePaints(
            badgePaint = Paint().apply {
                color = textColor.toArgb()
                textSize = badgeTextSizePx
                isAntiAlias = true
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            },
            bgPaint = Paint().apply {
                color = bgColor.toArgb()
                isAntiAlias = true
                style = Paint.Style.FILL
            },
            stemPaint = Paint().apply {
                color = bgColor.toArgb()
                strokeWidth = stemStrokePx
                isAntiAlias = true
            }
        )
    }
}
