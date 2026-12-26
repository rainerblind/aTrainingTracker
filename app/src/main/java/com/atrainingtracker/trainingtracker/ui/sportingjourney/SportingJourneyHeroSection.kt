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
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val METERS_PER_KM = 1000.0
private const val HERO_CORNER_RADIUS_DP = 16
private const val STAT_CORNER_RADIUS_DP = 12
private const val BADGE_CORNER_RADIUS_DP = 8
private const val PROGRESS_BAR_HEIGHT_DP = 6
private const val PROGRESS_BAR_RADIUS_DP = 3
private const val ARCHETYPE_ICON_CONTAINER_DP = 44
private const val ARCHETYPE_ICON_SIZE_DP = 24
private const val KICKER_LETTER_SPACING_SP = 0.8f

/**
 * Safely reads the active unit preference from [TrainingApplication], defaulting to Metric.
 */
internal fun resolveIsImperial(): Boolean = try {
    TrainingApplication.getUnit() == MyUnits.IMPERIAL
} catch (_: RuntimeException) {
    false
}

internal fun safeDefaultSharedPreferences(context: Context): SharedPreferences? = try {
    PreferenceManager.getDefaultSharedPreferences(context.applicationContext ?: context)
} catch (_: RuntimeException) {
    null
}

/**
 * Resolves Imperial mode from [prefs] when `SP_UNITS` is explicitly persisted (covering Robolectric
 * tests where `TrainingApplication.cSharedPreferences` is null) while honoring
 * [TrainingApplication.setUnitForTesting] when absent (`REQ-SPT-011.3`).
 */
internal fun resolveIsImperialFromPrefs(prefs: SharedPreferences?): Boolean {
    if (prefs != null && prefs.contains(TrainingApplication.SP_UNITS)) {
        val raw = prefs.getString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name)
        return raw == MyUnits.IMPERIAL.name
    }
    return resolveIsImperial()
}

internal fun resolveIsImperialFromContext(context: Context): Boolean =
    resolveIsImperialFromPrefs(safeDefaultSharedPreferences(context))

/**
 * Reactively observes `TrainingApplication.SP_UNITS` in Compose via [DisposableEffect] so
 * standalone SportingJourney composables recompose immediately on Metric/Imperial switches
 * (`REQ-SPT-011.3`, `coding_standards.md` §1.5).
 */
@Composable
internal fun rememberIsImperial(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { safeDefaultSharedPreferences(context) }
    var isImperial by remember(prefs) { mutableStateOf(resolveIsImperialFromPrefs(prefs)) }
    DisposableEffect(prefs) {
        if (prefs == null) return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == TrainingApplication.SP_UNITS || key == null) {
                isImperial = resolveIsImperialFromPrefs(shared)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        isImperial = resolveIsImperialFromPrefs(prefs)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    return isImperial
}

/**
 * Editorial Hero Totals Card displaying tabular distance, Equator progress bar, and 2x2 secondary
 * stat tiles calibrated for Light, Dark, and AMOLED Material 3 themes (REQ-SPT-002, REQ-SPT-005).
 */
@Composable
fun HeroTotalsCard(
    totals: SportingHeroTotals,
    modifier: Modifier = Modifier,
    isImperial: Boolean = rememberIsImperial()
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val distanceText = formatJourneyDistance(
        distanceKm = totals.totalDistanceKm,
        decimals = 1,
        isImperial = isImperial,
        locale = locale
    )
    val elevationText = formatJourneyElevation(totals.totalElevationM, isImperial = isImperial, locale = locale)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_hero_card"),
        shape = RoundedCornerShape(HERO_CORNER_RADIUS_DP.dp),
        border = BorderStroke(1.dp, palette.cardBorder),
        colors = CardDefaults.cardColors(containerColor = palette.heroSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HeroDistanceHeader(distanceText = distanceText)
            EquatorProgressBar(
                equatorPercentage = totals.equatorPercentage,
                palette = palette
            )
            HeroSecondaryStatsGrid(
                totals = totals,
                elevationText = elevationText,
                locale = locale,
                palette = palette
            )
        }
    }
}

@Composable
private fun HeroDistanceHeader(distanceText: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = distanceText,
            style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.sporting_journey_hero_distance_label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EquatorProgressBar(
    equatorPercentage: Double,
    palette: TTColor.SportingJourneyPalette
) {
    val lapProgress = SportingJourneyTierCatalog.calculateEquatorLapProgress(equatorPercentage)
    val fraction = lapProgress.currentLapFraction
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_equator_progress"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        EquatorProgressHeaderRow(
            lapProgress = lapProgress,
            palette = palette
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PROGRESS_BAR_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(PROGRESS_BAR_RADIUS_DP.dp))
                .background(palette.progressTrack)
                .testTag("sporting_journey_equator_bar")
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(current = fraction, range = 0f..1f)
                }
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(PROGRESS_BAR_RADIUS_DP.dp))
                        .background(palette.accent)
                )
            }
        }
        if (lapProgress.isMultiLap) {
            Text(
                text = stringResource(
                    R.string.sporting_journey_equator_next_lap_progress,
                    lapProgress.currentLapPercent,
                    lapProgress.nextLapTarget
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("sporting_journey_equator_next_lap")
            )
        }
    }
}

@Composable
private fun EquatorProgressHeaderRow(
    lapProgress: EquatorLapProgress,
    palette: TTColor.SportingJourneyPalette
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (lapProgress.isMultiLap) {
                stringResource(R.string.sporting_journey_equator_completed_laps, lapProgress.completedLaps)
            } else {
                stringResource(R.string.sporting_journey_equator_progress_label)
            },
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (lapProgress.isMultiLap) FontWeight.Bold else FontWeight.Normal,
            color = if (lapProgress.isMultiLap) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .testTag("sporting_journey_equator_label")
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(BADGE_CORNER_RADIUS_DP.dp),
            color = palette.accentContainer
        ) {
            Text(
                text = stringResource(R.string.sporting_journey_hero_equator_badge, lapProgress.totalPercentage),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = palette.onAccentContainer,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("sporting_journey_equator_badge")
            )
        }
    }
}

@Composable
private fun HeroSecondaryStatsGrid(
    totals: SportingHeroTotals,
    elevationText: String,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryStatTile(
                title = String.format(locale, "%,d", totals.totalWorkouts),
                subtitle = stringResource(R.string.sporting_journey_hero_workouts_label),
                palette = palette,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            SecondaryStatTile(
                title = stringResource(
                    R.string.sporting_journey_unit_hours_fmt,
                    String.format(locale, "%,.0f", totals.totalActiveHours)
                ),
                subtitle = stringResource(R.string.sporting_journey_hero_days_sub, totals.nonstopDays),
                palette = palette,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryStatTile(
                title = elevationText,
                subtitle = stringResource(R.string.sporting_journey_hero_everest_sub, totals.everestMultiplier),
                palette = palette,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            SecondaryStatTile(
                title = String.format(locale, "%,d", totals.favoriteRoutesCount),
                subtitle = stringResource(R.string.sporting_journey_hero_routes_label),
                palette = palette,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun SecondaryStatTile(
    title: String,
    subtitle: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(STAT_CORNER_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Editorial card presenting the deterministically derived [AthleteArchetype] alongside the
 * concrete metric ratios that earned it (REQ-SPT-002, REQ-SPT-005, ATT-9835).
 */
@Composable
fun AthleteArchetypeCard(
    archetype: AthleteArchetype,
    modifier: Modifier = Modifier,
    isImperial: Boolean = rememberIsImperial()
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val visual = resolveArchetypeVisual(archetype.id)
    val evidenceText = formatArchetypeEvidence(archetype, isImperial = isImperial, locale = locale)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_archetype_card"),
        shape = RoundedCornerShape(HERO_CORNER_RADIUS_DP.dp),
        border = BorderStroke(1.dp, palette.cardBorder),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            ArchetypeIconBadge(icon = visual.icon, palette = palette)
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.sporting_journey_archetype_kicker).uppercase(locale),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = KICKER_LETTER_SPACING_SP.sp),
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                Text(
                    text = stringResource(visual.titleRes),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = evidenceText,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(visual.descriptionRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ArchetypeIconBadge(
    icon: ImageVector,
    palette: TTColor.SportingJourneyPalette
) {
    Surface(
        shape = RoundedCornerShape(STAT_CORNER_RADIUS_DP.dp),
        color = palette.accentContainer,
        modifier = Modifier.size(ARCHETYPE_ICON_CONTAINER_DP.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.onAccentContainer,
                modifier = Modifier.size(ARCHETYPE_ICON_SIZE_DP.dp)
            )
        }
    }
}

private data class ArchetypeVisual(
    val icon: ImageVector,
    val titleRes: Int,
    val descriptionRes: Int
)

private fun resolveArchetypeVisual(id: AthleteArchetypeId): ArchetypeVisual = when (id) {
    AthleteArchetypeId.DAWN_CLIMBER -> ArchetypeVisual(
        icon = Icons.Default.Terrain,
        titleRes = R.string.sporting_journey_archetype_dawn_climber_title,
        descriptionRes = R.string.sporting_journey_archetype_dawn_climber_desc
    )
    AthleteArchetypeId.WATT_ENGINE -> ArchetypeVisual(
        icon = Icons.Default.Bolt,
        titleRes = R.string.sporting_journey_archetype_watt_engine_title,
        descriptionRes = R.string.sporting_journey_archetype_watt_engine_desc
    )
    AthleteArchetypeId.ALL_WEATHER_EXPLORER -> ArchetypeVisual(
        icon = Icons.Default.Explore,
        titleRes = R.string.sporting_journey_archetype_all_weather_explorer_title,
        descriptionRes = R.string.sporting_journey_archetype_all_weather_explorer_desc
    )
    AthleteArchetypeId.RITUAL_CENTURION -> ArchetypeVisual(
        icon = Icons.Default.Repeat,
        titleRes = R.string.sporting_journey_archetype_ritual_centurion_title,
        descriptionRes = R.string.sporting_journey_archetype_ritual_centurion_desc
    )
    AthleteArchetypeId.ENDURANCE_VOYAGER -> ArchetypeVisual(
        icon = Icons.Default.Public,
        titleRes = R.string.sporting_journey_archetype_endurance_voyager_title,
        descriptionRes = R.string.sporting_journey_archetype_endurance_voyager_desc
    )
}

@Composable
private fun formatArchetypeEvidence(
    archetype: AthleteArchetype,
    isImperial: Boolean,
    locale: Locale
): String {
    val ev = archetype.evidence
    return when (archetype.id) {
        AthleteArchetypeId.DAWN_CLIMBER -> stringResource(
            R.string.sporting_journey_archetype_dawn_climber_evidence,
            ev.earlyMorningPct,
            formatVerticalRatio(ev.elevationMetersPerKm, isImperial = isImperial, locale = locale)
        )
        AthleteArchetypeId.WATT_ENGINE -> stringResource(
            R.string.sporting_journey_archetype_watt_engine_evidence,
            ev.mechanicalKwh,
            ev.powerTrackedWorkoutsCount
        )
        AthleteArchetypeId.ALL_WEATHER_EXPLORER -> stringResource(
            R.string.sporting_journey_archetype_all_weather_explorer_evidence,
            ev.explorerPct,
            ev.winterPct
        )
        AthleteArchetypeId.RITUAL_CENTURION -> stringResource(
            R.string.sporting_journey_archetype_ritual_centurion_evidence,
            ev.ritualPct,
            formatJourneyDistance(ev.longestWorkoutKm, decimals = 1, isImperial = isImperial, locale = locale)
        )
        AthleteArchetypeId.ENDURANCE_VOYAGER -> stringResource(
            R.string.sporting_journey_archetype_endurance_voyager_evidence,
            String.format(locale, "%,d", ev.totalWorkouts),
            formatJourneyDistance(ev.totalDistanceKm, decimals = 0, isImperial = isImperial, locale = locale),
            formatVerticalRatio(ev.elevationMetersPerKm, isImperial = isImperial, locale = locale)
        )
    }
}

internal fun formatJourneyDistance(
    distanceKm: Double,
    decimals: Int,
    isImperial: Boolean,
    locale: Locale
): String = DistanceFormatter().formatWithPrecision(
    meters = distanceKm * METERS_PER_KM,
    decimals = decimals,
    unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC,
    locale = locale
)

internal fun formatJourneyElevation(
    elevationMeters: Int,
    isImperial: Boolean,
    locale: Locale
): String = AltitudeFormatter().formatWholeWithUnits(
    meters = elevationMeters.toDouble(),
    unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC,
    locale = locale
)

private fun formatVerticalRatio(
    elevationMetersPerKm: Double,
    isImperial: Boolean,
    locale: Locale
): String {
    val safeRatio = if (elevationMetersPerKm.isFinite()) elevationMetersPerKm else 0.0
    return if (isImperial) {
        val feetPerMile = (safeRatio / BANALService.METER_PER_FOOT) *
            (BANALService.METER_PER_MILE / METERS_PER_KM)
        val safeFeetPerMile = if (feetPerMile.isFinite()) feetPerMile else 0.0
        "${String.format(locale, "%.0f", safeFeetPerMile)}\u00A0ft\u2060/\u2060mi"
    } else {
        "${String.format(locale, "%.1f", safeRatio)}\u00A0m\u2060/\u2060km"
    }
}

private const val PREVIEW_HERO_DISTANCE_KM = 20_529.0
private const val PREVIEW_HERO_EQUATOR_PCT = 51.2
private const val PREVIEW_HERO_WORKOUTS = 1777
private const val PREVIEW_HERO_HOURS = 1322.0
private const val PREVIEW_HERO_DAYS = 55.1
private const val PREVIEW_HERO_ELEVATION_M = 285_450
private const val PREVIEW_HERO_EVEREST = 32.3
private const val PREVIEW_HERO_ROUTES = 24
private const val PREVIEW_HERO_EARLY_PCT = 34
private const val PREVIEW_HERO_ELEV_RATIO = 13.9
private const val PREVIEW_HERO_EXPLORER_PCT = 37
private const val PREVIEW_HERO_WINTER_PCT = 31
private const val PREVIEW_HERO_RITUAL_PCT = 63
private const val PREVIEW_HERO_LONGEST_KM = 164.2
private const val PREVIEW_HERO_KWH = 67.6
private const val PREVIEW_HERO_POWER_RIDES = 652

private fun previewHeroTotals(): SportingHeroTotals = SportingHeroTotals(
    totalDistanceKm = PREVIEW_HERO_DISTANCE_KM,
    equatorPercentage = PREVIEW_HERO_EQUATOR_PCT,
    totalWorkouts = PREVIEW_HERO_WORKOUTS,
    totalActiveHours = PREVIEW_HERO_HOURS,
    nonstopDays = PREVIEW_HERO_DAYS,
    totalElevationM = PREVIEW_HERO_ELEVATION_M,
    everestMultiplier = PREVIEW_HERO_EVEREST,
    favoriteRoutesCount = PREVIEW_HERO_ROUTES
)

private fun previewHeroArchetype(): AthleteArchetype = AthleteArchetype(
    id = AthleteArchetypeId.DAWN_CLIMBER,
    evidence = AthleteArchetypeEvidence(
        earlyMorningPct = PREVIEW_HERO_EARLY_PCT,
        elevationMetersPerKm = PREVIEW_HERO_ELEV_RATIO,
        explorerPct = PREVIEW_HERO_EXPLORER_PCT,
        winterPct = PREVIEW_HERO_WINTER_PCT,
        ritualPct = PREVIEW_HERO_RITUAL_PCT,
        longestWorkoutKm = PREVIEW_HERO_LONGEST_KM,
        mechanicalKwh = PREVIEW_HERO_KWH,
        powerTrackedWorkoutsCount = PREVIEW_HERO_POWER_RIDES,
        totalWorkouts = PREVIEW_HERO_WORKOUTS,
        totalDistanceKm = PREVIEW_HERO_DISTANCE_KM
    )
)

@Preview(name = "Hero & Archetype Light", showBackground = true, widthDp = 360)
@Composable
private fun HeroSectionLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroTotalsCard(totals = previewHeroTotals(), isImperial = false)
            AthleteArchetypeCard(archetype = previewHeroArchetype(), isImperial = false)
        }
    }
}

@Preview(name = "Hero & Archetype Dark", showBackground = true, widthDp = 360)
@Composable
private fun HeroSectionDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroTotalsCard(totals = previewHeroTotals(), isImperial = false)
            AthleteArchetypeCard(archetype = previewHeroArchetype(), isImperial = false)
        }
    }
}

@Preview(name = "Hero & Archetype AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun HeroSectionAmoledImperialPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroTotalsCard(totals = previewHeroTotals(), isImperial = true)
            AthleteArchetypeCard(archetype = previewHeroArchetype(), isImperial = true)
        }
    }
}
