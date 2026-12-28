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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

internal const val CARD_CONTENT_MARGIN = 72f
internal const val CARD_CONTENT_WIDTH = 936f
internal const val CARD_CORNER_RADIUS = 28f
internal const val CARD_TILE_CORNER_RADIUS = 24f
internal const val CARD_STROKE_HAIRLINE = 2f
internal const val CARD_TILE_VALUE_SIZE = 44f
internal const val CARD_TILE_SUB_MIN_SIZE = 16f
internal const val CARD_HALF_DIVISOR = 2f
internal const val CARD_MONTHS_COUNT = 12
internal const val CARD_HOURS_COUNT = 24
internal const val CARD_RITUAL_PERCENT_MAX = 100

private const val PILL_CORNER_RADIUS = 16f
private const val BAR_TOP_RADIUS = 8f
private const val ARCHETYPE_PILL_TOP_Y = 196f
private const val ARCHETYPE_PILL_HEIGHT = 56f
private const val ARCHETYPE_TEXT_SIZE = 24f
private const val ARCHETYPE_PILL_PAD_X = 24f
private const val HERO_TOP_Y = 282f
private const val HERO_HEIGHT = 286f
private const val HERO_INNER_PAD = 32f
private const val HERO_VALUE_OFFSET = 8f
private const val HERO_LABEL_SIZE = 24f
private const val HERO_VALUE_SIZE = 92f
private const val HERO_VALUE_MIN_SIZE = 52f
private const val EQUATOR_LABEL_SIZE = 24f
private const val EQUATOR_LABEL_MIN_WIDTH = 100f
private const val EQUATOR_BADGE_HEIGHT = 40f
private const val EQUATOR_BADGE_PAD_X = 18f
private const val EQUATOR_ROW_GAP = 16f
private const val PROGRESS_HEIGHT = 18f
private const val PROGRESS_RADIUS = 9f
private const val GRID_TOP_Y = 596f
private const val GRID_GAP = 24f
private const val TILE_HEIGHT = 128f
private const val TILE_PAD_X = 28f
private const val TILE_PAD_Y = 24f
private const val TILE_VALUE_MIN_SIZE = 28f
private const val TILE_SUB_SIZE = 22f
private const val ACCENT_TOP_Y = 898f
private const val ACCENT_HEIGHT = 284f
private const val ACCENT_PAD = 32f
private const val ACCENT_TITLE_SIZE = 24f
private const val ACCENT_SUB_SIZE = 22f
private const val ACCENT_CHART_TOP_GAP = 28f
private const val ACCENT_LABEL_GAP = 14f
private const val ACCENT_STRIP_TOP_GAP = 34f
private const val BAR_GAP = 14f
private const val HOURLY_CELL_GAP = 6f
private const val BAR_MIN_HEIGHT = 8f
private const val MONTH_LABEL_SIZE = 20f
private const val CIRCADIAN_BAR_HEIGHT = 44f
private const val RITUAL_BAR_HEIGHT = 18f
private const val FOOTER_DIVIDER_Y = 1226f
private const val FOOTER_TEXT_Y = 1282f
private const val FOOTER_TEXT_SIZE = 24f
private const val FOOTER_DOT_RADIUS = 6f
private const val FOOTER_DOT_Y_NUDGE = 2f
private const val FOOTER_TEXT_GAP = 16f
private const val TEXT_FIT_STEP = 2f
private const val ELLIPSIS_SUFFIX = "…"

private val TOP_ROUNDED_BAR_RADII = floatArrayOf(
    BAR_TOP_RADIUS,
    BAR_TOP_RADIUS,
    BAR_TOP_RADIUS,
    BAR_TOP_RADIUS,
    0f,
    0f,
    0f,
    0f
)

internal data class CardPalette(
    val bgStart: Int,
    val bgEnd: Int,
    val frameBorder: Int,
    val cardSurface: Int,
    val tileSurface: Int,
    val cardBorder: Int,
    val primaryText: Int,
    val secondaryText: Int,
    val accent: Int,
    val accentContainer: Int,
    val onAccentContainer: Int,
    val progressTrack: Int,
    val circadianAccent: Int,
    val rhythmSecondaryBar: Int,
    val explorerAccent: Int
)

internal data class CardContent(
    val tierLabel: String,
    val sportLabel: String,
    val horizonTitle: String,
    val archetypeTitle: String?,
    val distanceLabel: String,
    val distanceValue: String,
    val equatorLabel: String,
    val equatorBadge: String,
    val equatorFraction: Float,
    val elevationValue: String,
    val everestSub: String,
    val activeHoursValue: String,
    val nonstopDaysSub: String,
    val workoutsValue: String,
    val workoutsLabel: String,
    val fourthTileValue: String,
    val fourthTileLabel: String,
    val rhythmTitle: String,
    val circadianTitle: String,
    val circadianValue: String,
    val ritualExplorerLabel: String,
    val watermark: String,
    val monthLetters: List<String>
)

internal fun drawCardArchetypeBadge(canvas: Canvas, archetypeTitle: String, palette: CardPalette) {
    val textPaint = createCardTextPaint(ARCHETYPE_TEXT_SIZE, palette.onAccentContainer, bold = true)
    val maxTextWidth = CARD_CONTENT_WIDTH - ARCHETYPE_PILL_PAD_X * CARD_HALF_DIVISOR
    val fitted = fitCardText(archetypeTitle, maxTextWidth, textPaint, CARD_TILE_SUB_MIN_SIZE)
    val pillWidth = (textPaint.measureText(fitted) + ARCHETYPE_PILL_PAD_X * CARD_HALF_DIVISOR)
        .coerceAtMost(CARD_CONTENT_WIDTH)
    val rect = RectF(
        CARD_CONTENT_MARGIN,
        ARCHETYPE_PILL_TOP_Y,
        CARD_CONTENT_MARGIN + pillWidth,
        ARCHETYPE_PILL_TOP_Y + ARCHETYPE_PILL_HEIGHT
    )
    drawCardContainer(canvas, rect, PILL_CORNER_RADIUS, palette.accentContainer, palette.accent)
    val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / CARD_HALF_DIVISOR
    canvas.drawText(fitted, rect.left + ARCHETYPE_PILL_PAD_X, baseline, textPaint)
}

internal fun drawCardHeroDistanceBlock(canvas: Canvas, content: CardContent, palette: CardPalette) {
    val rect = RectF(
        CARD_CONTENT_MARGIN,
        HERO_TOP_Y,
        CARD_CONTENT_MARGIN + CARD_CONTENT_WIDTH,
        HERO_TOP_Y + HERO_HEIGHT
    )
    drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

    val innerLeft = rect.left + HERO_INNER_PAD
    val innerRight = rect.right - HERO_INNER_PAD
    val innerWidth = innerRight - innerLeft

    val labelPaint = createCardTextPaint(HERO_LABEL_SIZE, palette.secondaryText, bold = false)
    drawCardFittedText(
        canvas = canvas,
        text = content.distanceLabel,
        x = innerLeft,
        baselineY = rect.top + HERO_INNER_PAD + HERO_LABEL_SIZE,
        maxWidth = innerWidth,
        paint = labelPaint
    )

    val valuePaint = createCardTextPaint(HERO_VALUE_SIZE, palette.primaryText, bold = true)
    drawCardFittedText(
        canvas = canvas,
        text = content.distanceValue,
        x = innerLeft,
        baselineY = rect.top + HERO_INNER_PAD + HERO_LABEL_SIZE + HERO_VALUE_SIZE + HERO_VALUE_OFFSET,
        maxWidth = innerWidth,
        paint = valuePaint,
        minSize = HERO_VALUE_MIN_SIZE
    )

    val barBottom = rect.bottom - HERO_INNER_PAD
    val barTop = barBottom - PROGRESS_HEIGHT
    drawCardEquatorProgressRow(canvas, content, palette, innerLeft, innerRight, barTop)
    drawCardProgressBar(
        canvas,
        innerLeft,
        barTop,
        innerWidth,
        PROGRESS_HEIGHT,
        content.equatorFraction,
        palette
    )
}

private fun drawCardEquatorProgressRow(
    canvas: Canvas,
    content: CardContent,
    palette: CardPalette,
    innerLeft: Float,
    innerRight: Float,
    barTop: Float
) {
    val badgePaint = createCardTextPaint(EQUATOR_LABEL_SIZE, palette.onAccentContainer, bold = true)
    val maxBadgeWidth = CARD_CONTENT_WIDTH / CARD_HALF_DIVISOR
    val badgeText = fitCardText(
        content.equatorBadge,
        maxBadgeWidth - EQUATOR_BADGE_PAD_X * CARD_HALF_DIVISOR,
        badgePaint,
        CARD_TILE_SUB_MIN_SIZE
    )
    val badgeWidth = badgePaint.measureText(badgeText) + EQUATOR_BADGE_PAD_X * CARD_HALF_DIVISOR
    val badgeRect = RectF(
        innerRight - badgeWidth,
        barTop - EQUATOR_BADGE_HEIGHT - EQUATOR_ROW_GAP,
        innerRight,
        barTop - EQUATOR_ROW_GAP
    )
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentContainer }
    canvas.drawRoundRect(badgeRect, PILL_CORNER_RADIUS, PILL_CORNER_RADIUS, fillPaint)
    val badgeBaseline = badgeRect.centerY() - (badgePaint.descent() + badgePaint.ascent()) / CARD_HALF_DIVISOR
    canvas.drawText(badgeText, badgeRect.left + EQUATOR_BADGE_PAD_X, badgeBaseline, badgePaint)

    val eqLabelPaint = createCardTextPaint(EQUATOR_LABEL_SIZE, palette.secondaryText, bold = false)
    val maxLabelWidth = (badgeRect.left - innerLeft - EQUATOR_ROW_GAP).coerceAtLeast(EQUATOR_LABEL_MIN_WIDTH)
    val eqBaseline = badgeRect.centerY() - (eqLabelPaint.descent() + eqLabelPaint.ascent()) / CARD_HALF_DIVISOR
    drawCardFittedText(
        canvas = canvas,
        text = content.equatorLabel,
        x = innerLeft,
        baselineY = eqBaseline,
        maxWidth = maxLabelWidth,
        paint = eqLabelPaint,
        minSize = CARD_TILE_SUB_MIN_SIZE
    )
}

private fun drawCardProgressBar(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    fraction: Float,
    palette: CardPalette
) {
    val trackRect = RectF(left, top, left + width, top + height)
    val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.progressTrack }
    canvas.drawRoundRect(trackRect, PROGRESS_RADIUS, PROGRESS_RADIUS, trackPaint)

    val clamped = fraction.coerceIn(0f, 1f)
    if (clamped > 0f) {
        val fillWidth = (width * clamped).coerceAtLeast(height)
        val fillRect = RectF(left, top, (left + fillWidth).coerceAtMost(left + width), top + height)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        canvas.drawRoundRect(fillRect, PROGRESS_RADIUS, PROGRESS_RADIUS, fillPaint)
    }
}

internal fun drawCardCoreMetricsGrid(canvas: Canvas, content: CardContent, palette: CardPalette) {
    val tileWidth = (CARD_CONTENT_WIDTH - GRID_GAP) / CARD_HALF_DIVISOR
    val leftX = CARD_CONTENT_MARGIN
    val rightX = CARD_CONTENT_MARGIN + tileWidth + GRID_GAP
    val row1Y = GRID_TOP_Y
    val row2Y = GRID_TOP_Y + TILE_HEIGHT + GRID_GAP

    drawCardMetricTile(canvas, leftX, row1Y, tileWidth, content.elevationValue, content.everestSub, palette)
    drawCardMetricTile(canvas, rightX, row1Y, tileWidth, content.activeHoursValue, content.nonstopDaysSub, palette)
    drawCardMetricTile(canvas, leftX, row2Y, tileWidth, content.workoutsValue, content.workoutsLabel, palette)
    drawCardMetricTile(canvas, rightX, row2Y, tileWidth, content.fourthTileValue, content.fourthTileLabel, palette)
}

private fun drawCardMetricTile(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    value: String,
    subtitle: String,
    palette: CardPalette
) {
    val rect = RectF(left, top, left + width, top + TILE_HEIGHT)
    drawCardContainer(canvas, rect, CARD_TILE_CORNER_RADIUS, palette.tileSurface, palette.cardBorder)

    val maxTextWidth = width - TILE_PAD_X * CARD_HALF_DIVISOR
    val valuePaint = createCardTextPaint(CARD_TILE_VALUE_SIZE, palette.primaryText, bold = true)
    drawCardFittedText(
        canvas = canvas,
        text = value,
        x = left + TILE_PAD_X,
        baselineY = top + TILE_PAD_Y + CARD_TILE_VALUE_SIZE,
        maxWidth = maxTextWidth,
        paint = valuePaint,
        minSize = TILE_VALUE_MIN_SIZE
    )

    val subPaint = createCardTextPaint(TILE_SUB_SIZE, palette.secondaryText, bold = false)
    drawCardFittedText(
        canvas = canvas,
        text = subtitle,
        x = left + TILE_PAD_X,
        baselineY = rect.bottom - TILE_PAD_Y,
        maxWidth = maxTextWidth,
        paint = subPaint,
        minSize = CARD_TILE_SUB_MIN_SIZE
    )
}

internal fun drawCardDataAccentSection(
    canvas: Canvas,
    data: SportingJourneyData,
    content: CardContent,
    palette: CardPalette
) {
    val hasMonthly = data.monthlyDistanceKm.size == CARD_MONTHS_COUNT &&
        data.monthlyDistanceKm.any { it > 0.0 }
    val hasCircadian = data.hiddenGems.mostActiveHourStart != null
    val hasRitualSplit = (data.hiddenGems.ritualWorkoutsCount + data.hiddenGems.explorerWorkoutsCount) > 0
    when {
        hasMonthly -> drawCardMonthlyRhythm(canvas, data.monthlyDistanceKm, content, palette)
        hasCircadian || hasRitualSplit -> drawCardCircadianAccent(canvas, data, content, palette)
        else -> Unit
    }
}

private fun drawCardMonthlyRhythm(
    canvas: Canvas,
    monthlyKm: List<Double>,
    content: CardContent,
    palette: CardPalette
) {
    val rect = RectF(
        CARD_CONTENT_MARGIN,
        ACCENT_TOP_Y,
        CARD_CONTENT_MARGIN + CARD_CONTENT_WIDTH,
        ACCENT_TOP_Y + ACCENT_HEIGHT
    )
    drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

    val innerLeft = rect.left + ACCENT_PAD
    val innerWidth = rect.width() - ACCENT_PAD * CARD_HALF_DIVISOR
    val headerPaint = createCardTextPaint(ACCENT_TITLE_SIZE, palette.primaryText, bold = true)
    drawCardFittedText(
        canvas = canvas,
        text = content.rhythmTitle,
        x = innerLeft,
        baselineY = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE,
        maxWidth = innerWidth,
        paint = headerPaint
    )

    val maxVal = monthlyKm.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    val peakIndex = monthlyKm.indices.maxByOrNull { monthlyKm[it] } ?: -1
    val chartTop = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE + ACCENT_CHART_TOP_GAP
    val chartBottom = rect.bottom - ACCENT_PAD - MONTH_LABEL_SIZE - ACCENT_LABEL_GAP
    val maxBarHeight = (chartBottom - chartTop).coerceAtLeast(BAR_MIN_HEIGHT)
    val barWidth = (innerWidth - BAR_GAP * (CARD_MONTHS_COUNT - 1)) / CARD_MONTHS_COUNT
    val labelPaint = createCardTextPaint(MONTH_LABEL_SIZE, palette.secondaryText, bold = false).apply {
        textAlign = Paint.Align.CENTER
    }
    val reusablePath = Path()
    val reusableRect = RectF()
    val reusablePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    monthlyKm.forEachIndexed { index, value ->
        val left = innerLeft + index * (barWidth + BAR_GAP)
        val ratio = (value / maxVal).coerceIn(0.0, 1.0).toFloat()
        val barHeight = if (value > 0.0) {
            (maxBarHeight * ratio).coerceAtLeast(BAR_MIN_HEIGHT)
        } else {
            BAR_MIN_HEIGHT
        }
        val barColor = when {
            value <= 0.0 -> palette.progressTrack
            index == peakIndex -> palette.accent
            else -> palette.rhythmSecondaryBar
        }
        reusableRect.set(left, chartBottom - barHeight, left + barWidth, chartBottom)
        drawCardTopRoundedBar(canvas, reusableRect, barColor, reusablePath, reusablePaint)
        val letter = content.monthLetters.getOrElse(index) { (index + 1).toString() }
        canvas.drawText(letter, left + barWidth / CARD_HALF_DIVISOR, rect.bottom - ACCENT_PAD, labelPaint)
    }
}

private fun drawCardCircadianAccent(
    canvas: Canvas,
    data: SportingJourneyData,
    content: CardContent,
    palette: CardPalette
) {
    val rect = RectF(
        CARD_CONTENT_MARGIN,
        ACCENT_TOP_Y,
        CARD_CONTENT_MARGIN + CARD_CONTENT_WIDTH,
        ACCENT_TOP_Y + ACCENT_HEIGHT
    )
    drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

    val innerLeft = rect.left + ACCENT_PAD
    val innerWidth = rect.width() - ACCENT_PAD * CARD_HALF_DIVISOR
    val titlePaint = createCardTextPaint(ACCENT_TITLE_SIZE, palette.primaryText, bold = true)
    drawCardFittedText(
        canvas = canvas,
        text = content.circadianTitle,
        x = innerLeft,
        baselineY = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE,
        maxWidth = innerWidth,
        paint = titlePaint
    )

    val peakHour = data.hiddenGems.mostActiveHourStart
    if (peakHour != null) {
        val subPaint = createCardTextPaint(ACCENT_SUB_SIZE, palette.circadianAccent, bold = true)
        val subY = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE + ACCENT_SUB_SIZE + ACCENT_LABEL_GAP
        drawCardFittedText(canvas, content.circadianValue, innerLeft, subY, innerWidth, subPaint)
        val stripTop = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE + ACCENT_SUB_SIZE + ACCENT_STRIP_TOP_GAP
        drawCardHourlyStrip(canvas, innerLeft, stripTop, innerWidth, peakHour, palette)
    }

    val totalSplit = data.hiddenGems.ritualWorkoutsCount + data.hiddenGems.explorerWorkoutsCount
    if (totalSplit > 0) {
        val splitLabelPaint = createCardTextPaint(ACCENT_SUB_SIZE, palette.secondaryText, bold = false)
        val labelY = rect.bottom - ACCENT_PAD - RITUAL_BAR_HEIGHT - EQUATOR_ROW_GAP
        drawCardFittedText(canvas, content.ritualExplorerLabel, innerLeft, labelY, innerWidth, splitLabelPaint)
        val barTop = rect.bottom - ACCENT_PAD - RITUAL_BAR_HEIGHT
        val ritualFraction =
            (data.hiddenGems.ritualPercentage.toFloat() / CARD_RITUAL_PERCENT_MAX).coerceIn(0f, 1f)
        drawCardSplitBar(canvas, innerLeft, barTop, innerWidth, RITUAL_BAR_HEIGHT, ritualFraction, palette)
    }
}

private fun drawCardHourlyStrip(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    peakHour: Int,
    palette: CardPalette
) {
    val cellWidth = (width - HOURLY_CELL_GAP * (CARD_HOURS_COUNT - 1)) / CARD_HOURS_COUNT
    val activeHours = setOf(peakHour % CARD_HOURS_COUNT, (peakHour + 1) % CARD_HOURS_COUNT)
    val reusablePath = Path()
    val reusableRect = RectF()
    val reusablePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    for (hour in 0 until CARD_HOURS_COUNT) {
        val cellLeft = left + hour * (cellWidth + HOURLY_CELL_GAP)
        val isPeak = hour in activeHours
        val height = if (isPeak) CIRCADIAN_BAR_HEIGHT else CIRCADIAN_BAR_HEIGHT / CARD_HALF_DIVISOR
        val color = if (isPeak) palette.circadianAccent else palette.progressTrack
        reusableRect.set(
            cellLeft,
            top + (CIRCADIAN_BAR_HEIGHT - height),
            cellLeft + cellWidth,
            top + CIRCADIAN_BAR_HEIGHT
        )
        drawCardTopRoundedBar(canvas, reusableRect, color, reusablePath, reusablePaint)
    }
}

private fun drawCardSplitBar(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    ritualFraction: Float,
    palette: CardPalette
) {
    val fullRect = RectF(left, top, left + width, top + height)
    val explorerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.explorerAccent }
    canvas.drawRoundRect(fullRect, PROGRESS_RADIUS, PROGRESS_RADIUS, explorerPaint)

    if (ritualFraction > 0f) {
        val ritualRect = RectF(left, top, left + width * ritualFraction, top + height)
        val ritualPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        canvas.drawRoundRect(ritualRect, PROGRESS_RADIUS, PROGRESS_RADIUS, ritualPaint)
    }
}

private fun drawCardTopRoundedBar(
    canvas: Canvas,
    rect: RectF,
    color: Int,
    path: Path,
    paint: Paint
) {
    path.reset()
    path.addRoundRect(rect, TOP_ROUNDED_BAR_RADII, Path.Direction.CW)
    paint.color = color
    canvas.drawPath(path, paint)
}

internal fun drawCardFooterWatermark(
    canvas: Canvas,
    cardWidth: Int,
    content: CardContent,
    palette: CardPalette
) {
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.cardBorder
        strokeWidth = CARD_STROKE_HAIRLINE
    }
    canvas.drawLine(
        CARD_CONTENT_MARGIN,
        FOOTER_DIVIDER_Y,
        CARD_CONTENT_MARGIN + CARD_CONTENT_WIDTH,
        FOOTER_DIVIDER_Y,
        dividerPaint
    )

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
    canvas.drawCircle(
        CARD_CONTENT_MARGIN + FOOTER_DOT_RADIUS,
        FOOTER_TEXT_Y - FOOTER_DOT_RADIUS - FOOTER_DOT_Y_NUDGE,
        FOOTER_DOT_RADIUS,
        dotPaint
    )

    val textPaint = createCardTextPaint(FOOTER_TEXT_SIZE, palette.secondaryText, bold = false)
    val textX = CARD_CONTENT_MARGIN + FOOTER_DOT_RADIUS * CARD_HALF_DIVISOR + FOOTER_TEXT_GAP
    val maxWidth = cardWidth - CARD_CONTENT_MARGIN - textX
    drawCardFittedText(canvas, content.watermark, textX, FOOTER_TEXT_Y, maxWidth, textPaint)
}

internal fun drawCardContainer(
    canvas: Canvas,
    rect: RectF,
    radius: Float,
    fillColor: Int,
    borderColor: Int
) {
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = CARD_STROKE_HAIRLINE
        color = borderColor
    }
    canvas.drawRoundRect(rect, radius, radius, fillPaint)
    canvas.drawRoundRect(rect, radius, radius, borderPaint)
}

internal fun createCardTextPaint(sizePx: Float, color: Int, bold: Boolean): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizePx
        this.color = color
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

internal fun drawCardFittedText(
    canvas: Canvas,
    text: String,
    x: Float,
    baselineY: Float,
    maxWidth: Float,
    paint: Paint,
    minSize: Float = CARD_TILE_SUB_MIN_SIZE
) {
    val fitted = fitCardText(text, maxWidth, paint, minSize)
    canvas.drawText(fitted, x, baselineY, paint)
}

internal fun fitCardText(text: String, maxWidth: Float, paint: Paint, minSize: Float): String {
    while (paint.measureText(text) > maxWidth && paint.textSize > minSize) {
        paint.textSize = (paint.textSize - TEXT_FIT_STEP).coerceAtLeast(minSize)
    }
    if (paint.measureText(text) <= maxWidth) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.substring(0, end) + ELLIPSIS_SUFFIX) > maxWidth) {
        end--
    }
    return text.substring(0, end) + ELLIPSIS_SUFFIX
}
