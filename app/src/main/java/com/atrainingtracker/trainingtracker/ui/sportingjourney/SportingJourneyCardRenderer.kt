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

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.theme.DarkBackground
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnSurfaceVariant
import com.atrainingtracker.trainingtracker.ui.theme.DarkSurface
import com.atrainingtracker.trainingtracker.ui.theme.LightBackground
import com.atrainingtracker.trainingtracker.ui.theme.LightOnSurface
import com.atrainingtracker.trainingtracker.ui.theme.LightOnSurfaceVariant
import com.atrainingtracker.trainingtracker.ui.theme.LightSurface
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.surfaceContainerLowLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.Month
import java.time.format.TextStyle
import java.util.IllegalFormatException
import java.util.Locale

private const val FRAME_INSET = 28f
private const val FRAME_RADIUS = 36f
private const val CONTENT_MARGIN = 72f
private const val CONTENT_WIDTH = 936f
private const val CARD_CORNER_RADIUS = 28f
private const val TILE_CORNER_RADIUS = 24f
private const val PILL_CORNER_RADIUS = 16f
private const val BAR_TOP_RADIUS = 8f
private const val STROKE_HAIRLINE = 2f
private const val STROKE_RING = 3f
private const val DECOR_RING_RADIUS_OUTER = 250f
private const val DECOR_RING_RADIUS_INNER = 170f
private const val DECOR_RING_ALPHA = 24

private const val HEADER_TOP_Y = 76f
private const val EMBLEM_SIZE = 88
private const val HEADER_TEXT_GAP = 24f
private const val HEADER_KICKER_OFFSET = 4f
private const val KICKER_TEXT_SIZE = 24f
private const val TITLE_TEXT_SIZE = 54f
private const val TITLE_MIN_SIZE = 34f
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
private const val TILE_VALUE_SIZE = 44f
private const val TILE_VALUE_MIN_SIZE = 28f
private const val TILE_SUB_SIZE = 22f
private const val TILE_SUB_MIN_SIZE = 16f

private const val ACCENT_TOP_Y = 898f
private const val ACCENT_HEIGHT = 284f
private const val ACCENT_PAD = 32f
private const val ACCENT_TITLE_SIZE = 24f
private const val ACCENT_SUB_SIZE = 22f
private const val ACCENT_CHART_TOP_GAP = 28f
private const val ACCENT_LABEL_GAP = 14f
private const val ACCENT_STRIP_TOP_GAP = 34f
private const val MONTHS_COUNT = 12
private const val HOURS_COUNT = 24
private const val CIRCADIAN_WINDOW = 2
private const val BAR_GAP = 14f
private const val HOURLY_CELL_GAP = 6f
private const val BAR_MIN_HEIGHT = 8f
private const val MONTH_LABEL_SIZE = 20f
private const val CIRCADIAN_BAR_HEIGHT = 44f
private const val RITUAL_BAR_HEIGHT = 18f
private const val RITUAL_PERCENT_MAX = 100

private const val FOOTER_DIVIDER_Y = 1226f
private const val FOOTER_TEXT_Y = 1282f
private const val FOOTER_TEXT_SIZE = 24f
private const val FOOTER_DOT_RADIUS = 6f
private const val FOOTER_DOT_Y_NUDGE = 2f
private const val FOOTER_TEXT_GAP = 16f
private const val TEXT_FIT_STEP = 2f
private const val HALF_DIVISOR = 2f
private const val ELLIPSIS_SUFFIX = "…"
private const val RHYTHM_SECONDARY_BAR_ALPHA = 0.48f

/**
 * Visual theme options for the rendered Athlete Passport PNG card (`REQ-SPT-006`, `ATT-9842`).
 */
enum class PassportCardTheme {
    DARK_OBSIDIAN,
    CLEAN_LIGHT
}

private data class CardPalette(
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

private data class CardContent(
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

/**
 * Deterministic off-screen Android [Canvas] renderer generating a `1080 × 1350` (4:5 portrait)
 * editorial Athlete Passport PNG bitmap (`REQ-SPT-006`, `ATT-9842`).
 */
object SportingJourneyCardRenderer {

    const val CARD_WIDTH: Int = 1080
    const val CARD_HEIGHT: Int = 1350

    /**
     * Renders the Athlete Passport PNG card off-screen on [Dispatchers.Default], recycling the
     * native buffer immediately if the coroutine is cancelled before returning (`REQ-SPT-010.1`).
     */
    suspend fun renderBitmap(
        context: Context,
        data: SportingJourneyData,
        tier: SupporterTier,
        theme: PassportCardTheme = PassportCardTheme.DARK_OBSIDIAN,
        isImperial: Boolean = resolveIsImperial(),
        locale: Locale = Locale.getDefault()
    ): Bitmap = withContext(Dispatchers.Default) {
        val bitmap = renderBitmapSync(context, data, tier, theme, isImperial, locale)
        if (!isActive) {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            ensureActive()
        }
        bitmap
    }

    /**
     * Synchronous deterministic renderer for direct unit verification and worker threads.
     * Recycles the allocated [Bitmap] if drawing throws before completion (`REQ-SPT-010.1`).
     */
    fun renderBitmapSync(
        context: Context,
        data: SportingJourneyData,
        tier: SupporterTier,
        theme: PassportCardTheme = PassportCardTheme.DARK_OBSIDIAN,
        isImperial: Boolean = resolveIsImperial(),
        locale: Locale = Locale.getDefault()
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        var completed = false
        try {
            val canvas = Canvas(bitmap)
            val palette = resolveCardPalette(theme)
            val content = buildCardContent(context, data, tier, isImperial, locale)

            drawBackground(canvas, palette)
            drawHeader(canvas, context, tier, content, palette, locale)
            drawHeroDistanceBlock(canvas, content, palette)
            drawCoreMetricsGrid(canvas, content, palette)
            drawDataAccentSection(canvas, data, content, palette)
            drawFooterWatermark(canvas, content, palette)
            completed = true
            return bitmap
        } finally {
            if (!completed && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun resolveCardPalette(theme: PassportCardTheme): CardPalette = when (theme) {
        PassportCardTheme.DARK_OBSIDIAN -> {
            val p = TTColor.resolveSportingJourneyPalette(
                darkColorScheme(surface = DarkSurface, background = DarkBackground)
            )
            CardPalette(
                bgStart = TTColor.VaultPassportBgStart.toArgb(),
                bgEnd = TTColor.VaultPassportBgEnd.toArgb(),
                frameBorder = p.cardBorder.toArgb(),
                cardSurface = p.heroSurface.toArgb(),
                tileSurface = p.statSurface.toArgb(),
                cardBorder = p.cardBorder.toArgb(),
                primaryText = TTColor.VaultPassportOnBg.toArgb(),
                secondaryText = DarkOnSurfaceVariant.toArgb(),
                accent = p.accent.toArgb(),
                accentContainer = p.accentContainer.toArgb(),
                onAccentContainer = p.onAccentContainer.toArgb(),
                progressTrack = p.progressTrack.toArgb(),
                circadianAccent = p.circadianAccent.toArgb(),
                rhythmSecondaryBar = p.circadianAccent.copy(alpha = RHYTHM_SECONDARY_BAR_ALPHA).toArgb(),
                explorerAccent = p.explorerAccent.toArgb()
            )
        }
        PassportCardTheme.CLEAN_LIGHT -> {
            val p = TTColor.resolveSportingJourneyPalette(
                lightColorScheme(surface = LightSurface, background = LightBackground)
            )
            CardPalette(
                bgStart = LightSurface.toArgb(),
                bgEnd = surfaceContainerLowLight.toArgb(),
                frameBorder = p.cardBorder.toArgb(),
                cardSurface = p.heroSurface.toArgb(),
                tileSurface = p.statSurface.toArgb(),
                cardBorder = p.cardBorder.toArgb(),
                primaryText = LightOnSurface.toArgb(),
                secondaryText = LightOnSurfaceVariant.toArgb(),
                accent = p.accent.toArgb(),
                accentContainer = p.accentContainer.toArgb(),
                onAccentContainer = p.onAccentContainer.toArgb(),
                progressTrack = p.progressTrack.toArgb(),
                circadianAccent = p.circadianAccent.toArgb(),
                rhythmSecondaryBar = p.circadianAccent.copy(alpha = RHYTHM_SECONDARY_BAR_ALPHA).toArgb(),
                explorerAccent = p.explorerAccent.toArgb()
            )
        }
    }

    private fun drawBackground(canvas: Canvas, palette: CardPalette) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                CARD_WIDTH.toFloat(),
                CARD_HEIGHT.toFloat(),
                palette.bgStart,
                palette.bgEnd,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = STROKE_RING
            color = palette.accent
            alpha = DECOR_RING_ALPHA
        }
        val ringCx = CARD_WIDTH - CONTENT_MARGIN
        val ringCy = HEADER_TOP_Y + EMBLEM_SIZE
        canvas.drawCircle(ringCx, ringCy, DECOR_RING_RADIUS_OUTER, ringPaint)
        canvas.drawCircle(ringCx, ringCy, DECOR_RING_RADIUS_INNER, ringPaint)

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = STROKE_HAIRLINE
            color = palette.frameBorder
        }
        val frameRect = RectF(
            FRAME_INSET,
            FRAME_INSET,
            CARD_WIDTH - FRAME_INSET,
            CARD_HEIGHT - FRAME_INSET
        )
        canvas.drawRoundRect(frameRect, FRAME_RADIUS, FRAME_RADIUS, framePaint)
    }

    private fun drawHeader(
        canvas: Canvas,
        context: Context,
        tier: SupporterTier,
        content: CardContent,
        palette: CardPalette,
        locale: Locale
    ) {
        drawTierEmblem(canvas, context, tier, palette, CONTENT_MARGIN.toInt(), HEADER_TOP_Y.toInt())

        val textX = CONTENT_MARGIN + EMBLEM_SIZE + HEADER_TEXT_GAP
        val maxTextWidth = CARD_WIDTH - CONTENT_MARGIN - textX
        val kicker = "${content.tierLabel.uppercase(locale)}  •  ${content.sportLabel.uppercase(locale)}"
        val kickerPaint = createTextPaint(KICKER_TEXT_SIZE, palette.accent, bold = true)
        drawFittedText(
            canvas = canvas,
            text = kicker,
            x = textX,
            baselineY = HEADER_TOP_Y + KICKER_TEXT_SIZE + HEADER_KICKER_OFFSET,
            maxWidth = maxTextWidth,
            paint = kickerPaint
        )

        val titlePaint = createTextPaint(TITLE_TEXT_SIZE, palette.primaryText, bold = true)
        drawFittedText(
            canvas = canvas,
            text = content.horizonTitle,
            x = textX,
            baselineY = HEADER_TOP_Y + EMBLEM_SIZE - HEADER_KICKER_OFFSET,
            maxWidth = maxTextWidth,
            paint = titlePaint,
            minSize = TITLE_MIN_SIZE
        )

        content.archetypeTitle?.let { archetype ->
            drawArchetypeBadge(canvas, archetype, palette)
        }
    }

    private fun drawTierEmblem(
        canvas: Canvas,
        context: Context,
        tier: SupporterTier,
        palette: CardPalette,
        left: Int,
        top: Int
    ) {
        val drawableRes = resolveSupporterEmblemRes(tier)
        val drawable = drawableRes?.let { resId ->
            try {
                ContextCompat.getDrawable(context, resId)?.mutate()
            } catch (_: Resources.NotFoundException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
        if (drawable != null) {
            drawable.setBounds(left, top, left + EMBLEM_SIZE, top + EMBLEM_SIZE)
            drawable.draw(canvas)
        } else {
            val badgeRect = RectF(
                left.toFloat(),
                top.toFloat(),
                (left + EMBLEM_SIZE).toFloat(),
                (top + EMBLEM_SIZE).toFloat()
            )
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentContainer }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = STROKE_RING
                color = palette.accent
            }
            canvas.drawRoundRect(badgeRect, TILE_CORNER_RADIUS, TILE_CORNER_RADIUS, fillPaint)
            canvas.drawRoundRect(badgeRect, TILE_CORNER_RADIUS, TILE_CORNER_RADIUS, strokePaint)
            val monogramPaint = createTextPaint(TILE_VALUE_SIZE, palette.onAccentContainer, bold = true).apply {
                textAlign = Paint.Align.CENTER
            }
            val cx = badgeRect.centerX()
            val cy = badgeRect.centerY() - (monogramPaint.descent() + monogramPaint.ascent()) / HALF_DIVISOR
            canvas.drawText("aTT", cx, cy, monogramPaint)
        }
    }

    private fun drawArchetypeBadge(canvas: Canvas, archetypeTitle: String, palette: CardPalette) {
        val textPaint = createTextPaint(ARCHETYPE_TEXT_SIZE, palette.onAccentContainer, bold = true)
        val maxTextWidth = CONTENT_WIDTH - ARCHETYPE_PILL_PAD_X * HALF_DIVISOR
        val fitted = fitText(archetypeTitle, maxTextWidth, textPaint, TILE_SUB_MIN_SIZE)
        val pillWidth = (textPaint.measureText(fitted) + ARCHETYPE_PILL_PAD_X * HALF_DIVISOR)
            .coerceAtMost(CONTENT_WIDTH)
        val rect = RectF(
            CONTENT_MARGIN,
            ARCHETYPE_PILL_TOP_Y,
            CONTENT_MARGIN + pillWidth,
            ARCHETYPE_PILL_TOP_Y + ARCHETYPE_PILL_HEIGHT
        )
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentContainer }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = STROKE_HAIRLINE
            color = palette.accent
        }
        canvas.drawRoundRect(rect, PILL_CORNER_RADIUS, PILL_CORNER_RADIUS, fillPaint)
        canvas.drawRoundRect(rect, PILL_CORNER_RADIUS, PILL_CORNER_RADIUS, borderPaint)
        val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / HALF_DIVISOR
        canvas.drawText(fitted, rect.left + ARCHETYPE_PILL_PAD_X, baseline, textPaint)
    }

    private fun drawHeroDistanceBlock(canvas: Canvas, content: CardContent, palette: CardPalette) {
        val rect = RectF(CONTENT_MARGIN, HERO_TOP_Y, CONTENT_MARGIN + CONTENT_WIDTH, HERO_TOP_Y + HERO_HEIGHT)
        drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

        val innerLeft = rect.left + HERO_INNER_PAD
        val innerRight = rect.right - HERO_INNER_PAD
        val innerWidth = innerRight - innerLeft

        val labelPaint = createTextPaint(HERO_LABEL_SIZE, palette.secondaryText, bold = false)
        drawFittedText(
            canvas = canvas,
            text = content.distanceLabel,
            x = innerLeft,
            baselineY = rect.top + HERO_INNER_PAD + HERO_LABEL_SIZE,
            maxWidth = innerWidth,
            paint = labelPaint
        )

        val valuePaint = createTextPaint(HERO_VALUE_SIZE, palette.primaryText, bold = true)
        drawFittedText(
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
        drawEquatorProgressRow(canvas, content, palette, innerLeft, innerRight, barTop)
        drawProgressBar(canvas, innerLeft, barTop, innerWidth, PROGRESS_HEIGHT, content.equatorFraction, palette)
    }

    private fun drawEquatorProgressRow(
        canvas: Canvas,
        content: CardContent,
        palette: CardPalette,
        innerLeft: Float,
        innerRight: Float,
        barTop: Float
    ) {
        val badgePaint = createTextPaint(EQUATOR_LABEL_SIZE, palette.onAccentContainer, bold = true)
        val maxBadgeWidth = CONTENT_WIDTH / HALF_DIVISOR
        val badgeText = fitText(
            content.equatorBadge,
            maxBadgeWidth - EQUATOR_BADGE_PAD_X * HALF_DIVISOR,
            badgePaint,
            TILE_SUB_MIN_SIZE
        )
        val badgeWidth = badgePaint.measureText(badgeText) + EQUATOR_BADGE_PAD_X * HALF_DIVISOR
        val badgeRect = RectF(
            innerRight - badgeWidth,
            barTop - EQUATOR_BADGE_HEIGHT - EQUATOR_ROW_GAP,
            innerRight,
            barTop - EQUATOR_ROW_GAP
        )
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentContainer }
        canvas.drawRoundRect(badgeRect, PILL_CORNER_RADIUS, PILL_CORNER_RADIUS, fillPaint)
        val badgeBaseline = badgeRect.centerY() - (badgePaint.descent() + badgePaint.ascent()) / HALF_DIVISOR
        canvas.drawText(badgeText, badgeRect.left + EQUATOR_BADGE_PAD_X, badgeBaseline, badgePaint)

        val eqLabelPaint = createTextPaint(EQUATOR_LABEL_SIZE, palette.secondaryText, bold = false)
        val maxLabelWidth = (badgeRect.left - innerLeft - EQUATOR_ROW_GAP).coerceAtLeast(EQUATOR_LABEL_MIN_WIDTH)
        val eqBaseline = badgeRect.centerY() - (eqLabelPaint.descent() + eqLabelPaint.ascent()) / HALF_DIVISOR
        drawFittedText(
            canvas = canvas,
            text = content.equatorLabel,
            x = innerLeft,
            baselineY = eqBaseline,
            maxWidth = maxLabelWidth,
            paint = eqLabelPaint,
            minSize = TILE_SUB_MIN_SIZE
        )
    }

    private fun drawProgressBar(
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

    private fun drawCoreMetricsGrid(canvas: Canvas, content: CardContent, palette: CardPalette) {
        val tileWidth = (CONTENT_WIDTH - GRID_GAP) / HALF_DIVISOR
        val leftX = CONTENT_MARGIN
        val rightX = CONTENT_MARGIN + tileWidth + GRID_GAP
        val row1Y = GRID_TOP_Y
        val row2Y = GRID_TOP_Y + TILE_HEIGHT + GRID_GAP

        drawMetricTile(canvas, leftX, row1Y, tileWidth, content.elevationValue, content.everestSub, palette)
        drawMetricTile(canvas, rightX, row1Y, tileWidth, content.activeHoursValue, content.nonstopDaysSub, palette)
        drawMetricTile(canvas, leftX, row2Y, tileWidth, content.workoutsValue, content.workoutsLabel, palette)
        drawMetricTile(canvas, rightX, row2Y, tileWidth, content.fourthTileValue, content.fourthTileLabel, palette)
    }

    private fun drawMetricTile(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        value: String,
        subtitle: String,
        palette: CardPalette
    ) {
        val rect = RectF(left, top, left + width, top + TILE_HEIGHT)
        drawCardContainer(canvas, rect, TILE_CORNER_RADIUS, palette.tileSurface, palette.cardBorder)

        val maxTextWidth = width - TILE_PAD_X * HALF_DIVISOR
        val valuePaint = createTextPaint(TILE_VALUE_SIZE, palette.primaryText, bold = true)
        drawFittedText(
            canvas = canvas,
            text = value,
            x = left + TILE_PAD_X,
            baselineY = top + TILE_PAD_Y + TILE_VALUE_SIZE,
            maxWidth = maxTextWidth,
            paint = valuePaint,
            minSize = TILE_VALUE_MIN_SIZE
        )

        val subPaint = createTextPaint(TILE_SUB_SIZE, palette.secondaryText, bold = false)
        drawFittedText(
            canvas = canvas,
            text = subtitle,
            x = left + TILE_PAD_X,
            baselineY = rect.bottom - TILE_PAD_Y,
            maxWidth = maxTextWidth,
            paint = subPaint,
            minSize = TILE_SUB_MIN_SIZE
        )
    }

    private fun drawDataAccentSection(
        canvas: Canvas,
        data: SportingJourneyData,
        content: CardContent,
        palette: CardPalette
    ) {
        val hasMonthly = data.monthlyDistanceKm.size == MONTHS_COUNT && data.monthlyDistanceKm.any { it > 0.0 }
        val hasCircadian = data.hiddenGems.mostActiveHourStart != null
        val hasRitualSplit = (data.hiddenGems.ritualWorkoutsCount + data.hiddenGems.explorerWorkoutsCount) > 0
        when {
            hasMonthly -> drawMonthlyRhythmCard(canvas, data.monthlyDistanceKm, content, palette)
            hasCircadian || hasRitualSplit -> drawCircadianAccentCard(canvas, data, content, palette)
            else -> Unit
        }
    }

    private fun drawMonthlyRhythmCard(
        canvas: Canvas,
        monthlyKm: List<Double>,
        content: CardContent,
        palette: CardPalette
    ) {
        val rect = RectF(CONTENT_MARGIN, ACCENT_TOP_Y, CONTENT_MARGIN + CONTENT_WIDTH, ACCENT_TOP_Y + ACCENT_HEIGHT)
        drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

        val innerLeft = rect.left + ACCENT_PAD
        val innerWidth = rect.width() - ACCENT_PAD * HALF_DIVISOR
        val headerPaint = createTextPaint(ACCENT_TITLE_SIZE, palette.primaryText, bold = true)
        drawFittedText(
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
        val barWidth = (innerWidth - BAR_GAP * (MONTHS_COUNT - 1)) / MONTHS_COUNT
        val labelPaint = createTextPaint(MONTH_LABEL_SIZE, palette.secondaryText, bold = false).apply {
            textAlign = Paint.Align.CENTER
        }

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
            drawTopRoundedBar(canvas, left, chartBottom - barHeight, left + barWidth, chartBottom, barColor)
            val letter = content.monthLetters.getOrElse(index) { (index + 1).toString() }
            canvas.drawText(letter, left + barWidth / HALF_DIVISOR, rect.bottom - ACCENT_PAD, labelPaint)
        }
    }

    private fun drawCircadianAccentCard(
        canvas: Canvas,
        data: SportingJourneyData,
        content: CardContent,
        palette: CardPalette
    ) {
        val rect = RectF(CONTENT_MARGIN, ACCENT_TOP_Y, CONTENT_MARGIN + CONTENT_WIDTH, ACCENT_TOP_Y + ACCENT_HEIGHT)
        drawCardContainer(canvas, rect, CARD_CORNER_RADIUS, palette.cardSurface, palette.cardBorder)

        val innerLeft = rect.left + ACCENT_PAD
        val innerWidth = rect.width() - ACCENT_PAD * HALF_DIVISOR
        val titlePaint = createTextPaint(ACCENT_TITLE_SIZE, palette.primaryText, bold = true)
        drawFittedText(
            canvas = canvas,
            text = content.circadianTitle,
            x = innerLeft,
            baselineY = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE,
            maxWidth = innerWidth,
            paint = titlePaint
        )

        val peakHour = data.hiddenGems.mostActiveHourStart
        if (peakHour != null) {
            val subPaint = createTextPaint(ACCENT_SUB_SIZE, palette.circadianAccent, bold = true)
            val subY = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE + ACCENT_SUB_SIZE + ACCENT_LABEL_GAP
            drawFittedText(canvas, content.circadianValue, innerLeft, subY, innerWidth, subPaint)
            val stripTop = rect.top + ACCENT_PAD + ACCENT_TITLE_SIZE + ACCENT_SUB_SIZE + ACCENT_STRIP_TOP_GAP
            drawHourlyStrip(canvas, innerLeft, stripTop, innerWidth, peakHour, palette)
        }

        val totalSplit = data.hiddenGems.ritualWorkoutsCount + data.hiddenGems.explorerWorkoutsCount
        if (totalSplit > 0) {
            val splitLabelPaint = createTextPaint(ACCENT_SUB_SIZE, palette.secondaryText, bold = false)
            val labelY = rect.bottom - ACCENT_PAD - RITUAL_BAR_HEIGHT - EQUATOR_ROW_GAP
            drawFittedText(canvas, content.ritualExplorerLabel, innerLeft, labelY, innerWidth, splitLabelPaint)
            val barTop = rect.bottom - ACCENT_PAD - RITUAL_BAR_HEIGHT
            val ritualFraction = (data.hiddenGems.ritualPercentage.toFloat() / RITUAL_PERCENT_MAX).coerceIn(0f, 1f)
            drawSplitBar(canvas, innerLeft, barTop, innerWidth, RITUAL_BAR_HEIGHT, ritualFraction, palette)
        }
    }

    private fun drawHourlyStrip(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        peakHour: Int,
        palette: CardPalette
    ) {
        val cellWidth = (width - HOURLY_CELL_GAP * (HOURS_COUNT - 1)) / HOURS_COUNT
        val activeHours = setOf(peakHour % HOURS_COUNT, (peakHour + 1) % HOURS_COUNT)
        for (hour in 0 until HOURS_COUNT) {
            val cellLeft = left + hour * (cellWidth + HOURLY_CELL_GAP)
            val isPeak = hour in activeHours
            val height = if (isPeak) CIRCADIAN_BAR_HEIGHT else CIRCADIAN_BAR_HEIGHT / HALF_DIVISOR
            val color = if (isPeak) palette.circadianAccent else palette.progressTrack
            drawTopRoundedBar(
                canvas = canvas,
                left = cellLeft,
                top = top + (CIRCADIAN_BAR_HEIGHT - height),
                right = cellLeft + cellWidth,
                bottom = top + CIRCADIAN_BAR_HEIGHT,
                color = color
            )
        }
    }

    private fun drawSplitBar(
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

    /**
     * Draws a bottom-anchored bar with rounded top corners and sharp bottom corners
     * (`docs/design_guidelines.md` §2.7).
     */
    private fun drawTopRoundedBar(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: Int
    ) {
        val radii = floatArrayOf(
            BAR_TOP_RADIUS, BAR_TOP_RADIUS,
            BAR_TOP_RADIUS, BAR_TOP_RADIUS,
            0f, 0f,
            0f, 0f
        )
        val path = Path().apply {
            addRoundRect(RectF(left, top, right, bottom), radii, Path.Direction.CW)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawPath(path, paint)
    }

    private fun drawFooterWatermark(canvas: Canvas, content: CardContent, palette: CardPalette) {
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardBorder
            strokeWidth = STROKE_HAIRLINE
        }
        canvas.drawLine(
            CONTENT_MARGIN,
            FOOTER_DIVIDER_Y,
            CONTENT_MARGIN + CONTENT_WIDTH,
            FOOTER_DIVIDER_Y,
            dividerPaint
        )

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        canvas.drawCircle(
            CONTENT_MARGIN + FOOTER_DOT_RADIUS,
            FOOTER_TEXT_Y - FOOTER_DOT_RADIUS - FOOTER_DOT_Y_NUDGE,
            FOOTER_DOT_RADIUS,
            dotPaint
        )

        val textPaint = createTextPaint(FOOTER_TEXT_SIZE, palette.secondaryText, bold = false)
        val textX = CONTENT_MARGIN + FOOTER_DOT_RADIUS * HALF_DIVISOR + FOOTER_TEXT_GAP
        val maxWidth = CARD_WIDTH - CONTENT_MARGIN - textX
        drawFittedText(canvas, content.watermark, textX, FOOTER_TEXT_Y, maxWidth, textPaint)
    }

    private fun drawCardContainer(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        fillColor: Int,
        borderColor: Int
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = STROKE_HAIRLINE
            color = borderColor
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun createTextPaint(sizePx: Float, color: Int, bold: Boolean): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun drawFittedText(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        maxWidth: Float,
        paint: Paint,
        minSize: Float = TILE_SUB_MIN_SIZE
    ) {
        val fitted = fitText(text, maxWidth, paint, minSize)
        canvas.drawText(fitted, x, baselineY, paint)
    }

    private fun fitText(text: String, maxWidth: Float, paint: Paint, minSize: Float): String {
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

    private fun buildCardContent(
        context: Context,
        data: SportingJourneyData,
        tier: SupporterTier,
        isImperial: Boolean,
        locale: Locale
    ): CardContent {
        val totals = data.heroTotals
        val fourthTile = resolveFourthTile(context, data, locale)
        val peakHour = data.hiddenGems.mostActiveHourStart ?: 0
        val endHour = (peakHour + CIRCADIAN_WINDOW) % HOURS_COUNT
        val monthLetters = (1..MONTHS_COUNT).map { m ->
            Month.of(m).getDisplayName(TextStyle.NARROW, locale).uppercase(locale)
        }
        val lapProgress = SportingJourneyTierCatalog.calculateEquatorLapProgress(totals.equatorPercentage)
        val eqBadge = str1(
            context, R.string.sporting_journey_hero_equator_badge, "%1\$.1f%% of Equator",
            locale, lapProgress.totalPercentage
        )
        val eqLabel = resolveEquatorLabel(context, lapProgress, locale)
        val everestSub = str1(
            context, R.string.sporting_journey_hero_everest_sub, "%1\$.1f× Mt. Everest",
            locale, totals.everestMultiplier
        )
        val daysSub = str1(
            context, R.string.sporting_journey_hero_days_sub, "%1\$.1f days nonstop motion",
            locale, totals.nonstopDays
        )
        val circVal = str2(
            context, R.string.sporting_journey_gem_circadian_val, "Launch Window %1\$02d:00–%2\$02d:00",
            locale, peakHour, endHour
        )
        val ritualVal = str2(
            context, R.string.sporting_journey_gem_explorer_val, "%1\$d%% Ritual / %2\$d%% Explorer",
            locale, data.hiddenGems.ritualPercentage, RITUAL_PERCENT_MAX - data.hiddenGems.ritualPercentage
        )
        return CardContent(
            tierLabel = SportingJourneyShareHelper.resolveLocalizedTierLabel(context, tier, locale),
            sportLabel = resolveSportLabel(context, data.sportFilter),
            horizonTitle = resolveHorizonTitle(context, data.horizon, locale),
            archetypeTitle = data.athleteArchetype?.let { resolveArchetypeTitle(context, it.id) },
            distanceLabel = str(context, R.string.sporting_journey_hero_distance_label, "Total distance recorded"),
            distanceValue = formatJourneyDistance(totals.totalDistanceKm, 1, isImperial, locale),
            equatorLabel = eqLabel,
            equatorBadge = eqBadge,
            equatorFraction = lapProgress.currentLapFraction,
            elevationValue = formatJourneyElevation(totals.totalElevationM, isImperial, locale),
            everestSub = everestSub,
            activeHoursValue = formatActiveHours(context, totals.totalActiveHours, locale),
            nonstopDaysSub = daysSub,
            workoutsValue = String.format(locale, "%,d", totals.totalWorkouts),
            workoutsLabel = str(context, R.string.sporting_journey_hero_workouts_label, "Workouts completed"),
            fourthTileValue = fourthTile.first,
            fourthTileLabel = fourthTile.second,
            rhythmTitle = str(context, R.string.sporting_journey_card_rhythm_title, "12-Month Rhythm"),
            circadianTitle = str(context, R.string.sporting_journey_card_circadian_accent, "Prime Launch Window"),
            circadianValue = circVal,
            ritualExplorerLabel = ritualVal,
            watermark = str(
                context, R.string.sporting_journey_card_watermark, "Recorded 100% offline • aTrainingTracker"
            ),
            monthLetters = monthLetters
        )
    }

    private fun formatActiveHours(
        context: Context,
        totalActiveHours: Double,
        locale: Locale
    ): String = str1(
        context,
        R.string.sporting_journey_unit_hours_fmt,
        "%1\$s h",
        locale,
        String.format(locale, "%,.0f", totalActiveHours)
    )

    private fun resolveEquatorLabel(
        context: Context,
        lapProgress: EquatorLapProgress,
        locale: Locale
    ): String = if (lapProgress.isMultiLap) {
        str3(
            context,
            R.string.sporting_journey_equator_card_multi_lap,
            "%1\$d× Equator · %2\$d%% → %3\$d×",
            locale,
            lapProgress.completedLaps,
            lapProgress.currentLapPercent,
            lapProgress.nextLapTarget
        )
    } else {
        str(context, R.string.sporting_journey_equator_progress_label, "Earth Equator progress")
    }

    private fun resolveFourthTile(
        context: Context,
        data: SportingJourneyData,
        locale: Locale
    ): Pair<String, String> = if (data.achievements.isNotEmpty()) {
        val unlocked = data.achievements.count { it.isUnlocked }
        "$unlocked\u00A0/\u00A0${data.achievements.size}" to
            str(context, R.string.sporting_journey_card_trophies_label, "Trophies unlocked")
    } else {
        String.format(locale, "%,d", data.heroTotals.favoriteRoutesCount) to
            str(context, R.string.sporting_journey_hero_routes_label, "Favorite route clusters")
    }

    private fun resolveHorizonTitle(context: Context, horizon: SportingHorizon, locale: Locale): String =
        when (horizon) {
            is SportingHorizon.AllTime -> str(context, R.string.sporting_journey_horizon_all_time, "All-Time")
            is SportingHorizon.Year -> str1(
                context,
                R.string.sporting_journey_card_year_title,
                "%1\$d Training Review",
                locale,
                horizon.year
            )
        }

    private fun resolveSportLabel(context: Context, filter: SportingSportFilter): String = when (filter) {
        SportingSportFilter.ALL -> str(context, R.string.sporting_journey_sport_all, "All")
        SportingSportFilter.CYCLING -> str(context, R.string.sporting_journey_sport_cycling, "Cycling")
        SportingSportFilter.RUNNING -> str(context, R.string.sporting_journey_sport_running, "Running")
    }

    private fun resolveArchetypeTitle(context: Context, id: AthleteArchetypeId): String = when (id) {
        AthleteArchetypeId.DAWN_CLIMBER ->
            str(context, R.string.sporting_journey_archetype_dawn_climber_title, "Dawn Climber")
        AthleteArchetypeId.WATT_ENGINE ->
            str(context, R.string.sporting_journey_archetype_watt_engine_title, "Watt Engine")
        AthleteArchetypeId.ALL_WEATHER_EXPLORER ->
            str(context, R.string.sporting_journey_archetype_all_weather_explorer_title, "All-Weather Explorer")
        AthleteArchetypeId.RITUAL_CENTURION ->
            str(context, R.string.sporting_journey_archetype_ritual_centurion_title, "Ritual Centurion")
        AthleteArchetypeId.ENDURANCE_VOYAGER ->
            str(context, R.string.sporting_journey_archetype_endurance_voyager_title, "Endurance Voyager")
    }

    private fun str(context: Context, resId: Int, fallback: String): String = try {
        context.getString(resId).takeIf { it.isNotBlank() } ?: fallback
    } catch (_: Resources.NotFoundException) {
        fallback
    } catch (_: RuntimeException) {
        fallback
    }

    private fun formatSafe(locale: Locale, template: String, fallback: String, vararg args: Any): String = try {
        String.format(locale, template, *args)
    } catch (_: IllegalFormatException) {
        try {
            String.format(locale, fallback, *args)
        } catch (_: IllegalFormatException) {
            fallback
        }
    }

    private fun str1(context: Context, resId: Int, fallback: String, locale: Locale, arg1: Any): String =
        formatSafe(locale, str(context, resId, fallback), fallback, arg1)

    private fun str2(context: Context, resId: Int, fallback: String, locale: Locale, arg1: Any, arg2: Any): String =
        formatSafe(locale, str(context, resId, fallback), fallback, arg1, arg2)

    @Suppress("LongParameterList")
    private fun str3(
        context: Context,
        resId: Int,
        fallback: String,
        locale: Locale,
        arg1: Any,
        arg2: Any,
        arg3: Any
    ): String = formatSafe(locale, str(context, resId, fallback), fallback, arg1, arg2, arg3)
}
