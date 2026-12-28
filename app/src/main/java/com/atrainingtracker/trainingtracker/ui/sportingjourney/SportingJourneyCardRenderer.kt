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
import android.graphics.RectF
import android.graphics.Shader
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
private const val CIRCADIAN_WINDOW = 2
private const val RHYTHM_SECONDARY_BAR_ALPHA = 0.48f

/**
 * Visual theme options for the rendered Athlete Passport PNG card (`REQ-SPT-006`, `ATT-9842`).
 */
enum class PassportCardTheme {
    DARK_OBSIDIAN,
    CLEAN_LIGHT
}

/**
 * Deterministic off-screen Android [Canvas] renderer generating a `1080 × 1350` (4:5 portrait)
 * editorial Athlete Passport PNG bitmap (`REQ-SPT-006`, `ATT-9842`, `REQ-UI-2827.2`).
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
            drawCardHeroDistanceBlock(canvas, content, palette)
            drawCardCoreMetricsGrid(canvas, content, palette)
            drawCardDataAccentSection(canvas, data, content, palette)
            drawCardFooterWatermark(canvas, CARD_WIDTH, content, palette)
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
        val ringCx = CARD_WIDTH - CARD_CONTENT_MARGIN
        val ringCy = HEADER_TOP_Y + EMBLEM_SIZE
        canvas.drawCircle(ringCx, ringCy, DECOR_RING_RADIUS_OUTER, ringPaint)
        canvas.drawCircle(ringCx, ringCy, DECOR_RING_RADIUS_INNER, ringPaint)

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = CARD_STROKE_HAIRLINE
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
        drawTierEmblem(
            canvas,
            context,
            tier,
            palette,
            CARD_CONTENT_MARGIN.toInt(),
            HEADER_TOP_Y.toInt()
        )

        val textX = CARD_CONTENT_MARGIN + EMBLEM_SIZE + HEADER_TEXT_GAP
        val maxTextWidth = CARD_WIDTH - CARD_CONTENT_MARGIN - textX
        val kicker = "${content.tierLabel.uppercase(locale)}  •  ${content.sportLabel.uppercase(locale)}"
        val kickerPaint = createCardTextPaint(KICKER_TEXT_SIZE, palette.accent, bold = true)
        drawCardFittedText(
            canvas = canvas,
            text = kicker,
            x = textX,
            baselineY = HEADER_TOP_Y + KICKER_TEXT_SIZE + HEADER_KICKER_OFFSET,
            maxWidth = maxTextWidth,
            paint = kickerPaint
        )

        val titlePaint = createCardTextPaint(TITLE_TEXT_SIZE, palette.primaryText, bold = true)
        drawCardFittedText(
            canvas = canvas,
            text = content.horizonTitle,
            x = textX,
            baselineY = HEADER_TOP_Y + EMBLEM_SIZE - HEADER_KICKER_OFFSET,
            maxWidth = maxTextWidth,
            paint = titlePaint,
            minSize = TITLE_MIN_SIZE
        )

        content.archetypeTitle?.let { archetype ->
            drawCardArchetypeBadge(canvas, archetype, palette)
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
            canvas.drawRoundRect(badgeRect, CARD_TILE_CORNER_RADIUS, CARD_TILE_CORNER_RADIUS, fillPaint)
            canvas.drawRoundRect(badgeRect, CARD_TILE_CORNER_RADIUS, CARD_TILE_CORNER_RADIUS, strokePaint)
            val monogramPaint =
                createCardTextPaint(CARD_TILE_VALUE_SIZE, palette.onAccentContainer, bold = true).apply {
                    textAlign = Paint.Align.CENTER
                }
            val cx = badgeRect.centerX()
            val cy = badgeRect.centerY() -
                (monogramPaint.descent() + monogramPaint.ascent()) / CARD_HALF_DIVISOR
            canvas.drawText("aTT", cx, cy, monogramPaint)
        }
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
        val lapProgress = SportingJourneyTierCatalog.calculateEquatorLapProgress(totals.equatorPercentage)
        val (circVal, ritualVal) = formatCardInsightStrings(context, data.hiddenGems, locale)
        return CardContent(
            tierLabel = SportingJourneyShareHelper.resolveLocalizedTierLabel(context, tier, locale),
            sportLabel = resolveSportLabel(context, data.sportFilter),
            horizonTitle = resolveHorizonTitle(context, data.horizon, locale),
            archetypeTitle = data.athleteArchetype?.let { resolveArchetypeTitle(context, it.id) },
            distanceLabel = str(context, R.string.sporting_journey_hero_distance_label, "Total distance recorded"),
            distanceValue = formatJourneyDistance(totals.totalDistanceKm, 1, isImperial, locale),
            equatorLabel = resolveEquatorLabel(context, lapProgress, locale),
            equatorBadge = strFmt(
                context, R.string.sporting_journey_hero_equator_badge,
                "%1\$.1f%% of Equator", locale, lapProgress.totalPercentage
            ),
            equatorFraction = lapProgress.currentLapFraction,
            elevationValue = formatJourneyElevation(totals.totalElevationM, isImperial, locale),
            everestSub = strFmt(
                context, R.string.sporting_journey_hero_everest_sub,
                "%1\$.1f× Mt. Everest", locale, totals.everestMultiplier
            ),
            activeHoursValue = formatActiveHours(context, totals.totalActiveHours, locale),
            nonstopDaysSub = strFmt(
                context, R.string.sporting_journey_hero_days_sub,
                "%1\$.1f days nonstop motion", locale, totals.nonstopDays
            ),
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
            monthLetters = (1..CARD_MONTHS_COUNT).map { m ->
                Month.of(m).getDisplayName(TextStyle.NARROW, locale).uppercase(locale)
            }
        )
    }

    private fun formatCardInsightStrings(
        context: Context,
        gems: SportingHiddenGems,
        locale: Locale
    ): Pair<String, String> {
        val peakHour = gems.mostActiveHourStart ?: 0
        val endHour = (peakHour + CIRCADIAN_WINDOW) % CARD_HOURS_COUNT
        val circVal = strFmt(
            context, R.string.sporting_journey_gem_circadian_val,
            "Launch Window %1\$02d:00–%2\$02d:00", locale, peakHour, endHour
        )
        val ritualVal = strFmt(
            context, R.string.sporting_journey_gem_explorer_val,
            "%1\$d%% Ritual / %2\$d%% Explorer", locale,
            gems.ritualPercentage, CARD_RITUAL_PERCENT_MAX - gems.ritualPercentage
        )
        return circVal to ritualVal
    }

    private fun formatActiveHours(
        context: Context,
        totalActiveHours: Double,
        locale: Locale
    ): String = strFmt(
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
        strFmt(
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
            is SportingHorizon.Year -> strFmt(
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

    private fun strFmt(
        context: Context,
        resId: Int,
        fallback: String,
        locale: Locale,
        vararg args: Any
    ): String {
        val template = str(context, resId, fallback)
        return try {
            String.format(locale, template, *args)
        } catch (_: IllegalFormatException) {
            try {
                String.format(locale, fallback, *args)
            } catch (_: IllegalFormatException) {
                fallback
            }
        }
    }
}
