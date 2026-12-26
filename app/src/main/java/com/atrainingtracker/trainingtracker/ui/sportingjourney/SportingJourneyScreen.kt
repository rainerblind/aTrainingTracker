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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val PREVIEW_DISTANCE_KM = 20_529.0
private const val PREVIEW_EQUATOR_PCT = 51.2
private const val PREVIEW_WORKOUTS = 1777
private const val PREVIEW_HOURS = 1322.0
private const val PREVIEW_DAYS = 55.1
private const val PREVIEW_ELEVATION_M = 285_450
private const val PREVIEW_EVEREST = 32.3
private const val PREVIEW_ROUTES = 24
private const val PREVIEW_CRANKS = 1_408_926L
private const val PREVIEW_CADENCE_RIDES = 679
private const val PREVIEW_HEARTBEATS = 9_980_000L
private const val PREVIEW_HR_WORKOUTS = 1200
private const val PREVIEW_KWH = 67.6
private const val PREVIEW_KJ = 243_207.0
private const val PREVIEW_POWER_RIDES = 652
private const val PREVIEW_EBIKE_KM = 6760.0
private const val PREVIEW_ESPRESSOS = 2704
private const val PREVIEW_CHARGES = 4507
private const val PREVIEW_HOUR = 6
private const val PREVIEW_DOW = 6
private const val PREVIEW_RITUAL_CNT = 1120
private const val PREVIEW_EXPLORER_CNT = 657
private const val PREVIEW_RITUAL_PCT = 63
private const val PREVIEW_EARLY_PCT = 34
private const val PREVIEW_ELEV_PER_KM = 13.9
private const val PREVIEW_WINTER_PCT = 31
private const val PREVIEW_LONGEST_KM = 164.2
private const val PREVIEW_DAYS_SINCE = 4912L
private const val PREVIEW_START_YEAR = 2014
private const val PREVIEW_END_YEAR = 2026
private const val PREVIEW_PERCENT_MAX = 100
private const val PREVIEW_10K_TIME_MS = 2_385_000L
private const val PREVIEW_STREAK_WEEKS = 18
private const val PREVIEW_STREAK_DAYS = 11
private const val PREVIEW_CURR_WEEKS = 6
private const val PREVIEW_CURR_DAYS = 3
private const val PREVIEW_COMMUTE_CNT = 42
private const val PREVIEW_COMMUTE_KM = 630.0
private const val PREVIEW_COMMUTE_CO2 = 100.8
private const val PREVIEW_CLIMB_DIST_M = 12_400.0
private const val PREVIEW_CLIMB_GAIN_M = 1_060.0
private const val PREVIEW_CLIMB_GRADE = 8.5
private const val PREVIEW_COLD_C = -4.2
private const val PREVIEW_HOT_C = 34.8
private const val PREVIEW_RACE_COUNT = 4
private const val PREVIEW_PODIUM_COUNT = 2
private const val PREVIEW_CLIMB_TOTAL = 7
private const val PREVIEW_CLIMB_CAT2 = 4
private const val PREVIEW_WORKOUT_ID_1 = 1L
private const val PREVIEW_WORKOUT_ID_2 = 2L
private const val PREVIEW_WORKOUT_ID_3 = 3L
private const val PREVIEW_WORKOUT_ID_4 = 4L

/**
 * CompositionLocal callback provided by [com.atrainingtracker.trainingtracker.ui.navigation.ATrainingTrackerApp]
 * to navigate directly to the full-screen My Sporting Journey destination (`REQ-SPT-001`, `ATT-9835`).
 */
val LocalOpenSportingJourney = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Full-screen Material 3 editorial destination for "My Sporting Journey" (REQ-SPT-001..005, ATT-9835).
 */
@Composable
fun SportingJourneyScreen(
    onNavigateBack: () -> Unit,
    onNavigateToWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToRacesAndEpics: () -> Unit = {},
    onNavigateToCluster: (Long) -> Unit = {},
    onNavigateToFootprintWorkouts: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onNavigateToWorkout)
    },
    viewModel: SportingJourneyViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val isImperial by viewModel.isImperial.collectAsState()
    val proManager = remember(context) { ProFeatureManager.getInstance(context.applicationContext) }
    val effectiveTier by proManager.effectiveTier.collectAsState()
    var showShareSheet by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            SportingJourneyPhotoThumbnailCache.clear()
        }
    }

    SportingJourneyScreenContent(
        uiState = uiState,
        effectiveTier = effectiveTier,
        onNavigateBack = onNavigateBack,
        onShareClick = { showShareSheet = true },
        onSelectHorizon = viewModel::setHorizon,
        onSelectSport = viewModel::setSportFilter,
        onWorkoutClick = onNavigateToWorkout,
        onNavigateToRacesAndEpics = onNavigateToRacesAndEpics,
        onClusterClick = onNavigateToCluster,
        onFootprintWorkoutsClick = onNavigateToFootprintWorkouts,
        isImperial = isImperial,
        modifier = modifier
    )

    if (showShareSheet) {
        SportingJourneyShareSheet(
            data = uiState,
            tier = effectiveTier,
            isImperial = isImperial,
            onDismissRequest = { showShareSheet = false }
        )
    }
}

/**
 * Stateless presentation body of [SportingJourneyScreen] enabling deterministic Compose UI tests
 * and Light/Dark/AMOLED previews (REQ-SPT-001, REQ-SPT-005, REQ-SPT-007).
 */
@Composable
fun SportingJourneyScreenContent(
    uiState: SportingJourneyData,
    effectiveTier: SupporterTier,
    onNavigateBack: () -> Unit,
    onShareClick: () -> Unit,
    onSelectHorizon: (SportingHorizon) -> Unit,
    onSelectSport: (SportingSportFilter) -> Unit,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToRacesAndEpics: () -> Unit = {},
    onClusterClick: (Long) -> Unit = {},
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onWorkoutClick)
    },
    isImperial: Boolean = rememberIsImperial()
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val canShare = !uiState.isLoading && uiState.heroTotals.totalWorkouts > 0

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("sporting_journey_screen"),
        topBar = {
            SportingJourneyTopBar(
                effectiveTier = effectiveTier,
                canShare = canShare,
                palette = palette,
                onNavigateBack = onNavigateBack,
                onShareClick = onShareClick
            )
        }
    ) { innerPadding ->
        SportingJourneyBodyList(
            uiState = uiState,
            effectiveTier = effectiveTier,
            isImperial = isImperial,
            palette = palette,
            bottomInsetPadding = innerPadding.calculateBottomPadding(),
            onSelectHorizon = onSelectHorizon,
            onSelectSport = onSelectSport,
            onWorkoutClick = onWorkoutClick,
            onNavigateToRacesAndEpics = onNavigateToRacesAndEpics,
            onClusterClick = onClusterClick,
            onFootprintWorkoutsClick = onFootprintWorkoutsClick,
            onShareClick = onShareClick,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportingJourneyTopBar(
    effectiveTier: SupporterTier,
    canShare: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onNavigateBack: () -> Unit,
    onShareClick: () -> Unit
) {
    TopAppBar(
        title = { SportingJourneyTopBarTitle(effectiveTier = effectiveTier, palette = palette) },
        navigationIcon = {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.testTag("sporting_journey_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back)
                )
            }
        },
        actions = {
            IconButton(
                onClick = onShareClick,
                enabled = canShare,
                modifier = Modifier.testTag("sporting_journey_share_action")
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = stringResource(R.string.sporting_journey_share_card)
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Composable
private fun SportingJourneyTopBarTitle(
    effectiveTier: SupporterTier,
    palette: TTColor.SportingJourneyPalette
) {
    val emblemRes = resolveSupporterEmblemRes(effectiveTier)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (emblemRes != null) {
            Icon(
                painter = safePainterResource(emblemRes),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.sporting_journey_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("sporting_journey_top_bar_title")
        )
    }
}

@Composable
private fun SportingJourneyBodyList(
    uiState: SportingJourneyData,
    effectiveTier: SupporterTier,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette,
    bottomInsetPadding: Dp,
    onSelectHorizon: (SportingHorizon) -> Unit,
    onSelectSport: (SportingSportFilter) -> Unit,
    onWorkoutClick: (Long) -> Unit,
    onNavigateToRacesAndEpics: () -> Unit,
    onClusterClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.testTag("sporting_journey_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomInsetPadding + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "subtitle") {
            Text(
                text = resolveJourneySubtitle(uiState),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item(key = "filters") {
            SportingJourneyFilters(
                horizon = uiState.horizon,
                sportFilter = uiState.sportFilter,
                availableYears = uiState.availableYears,
                onSelectHorizon = onSelectHorizon,
                onSelectSport = onSelectSport
            )
        }
        when {
            uiState.isLoading -> item(key = "loading") { JourneyLoadingIndicator(palette = palette) }
            uiState.heroTotals.totalWorkouts == 0 -> item(key = "empty") { JourneyEmptyPlaceholder() }
            else -> sportingJourneyContentItems(
                uiState = uiState,
                effectiveTier = effectiveTier,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick,
                onNavigateToRacesAndEpics = onNavigateToRacesAndEpics,
                onClusterClick = onClusterClick,
                onFootprintWorkoutsClick = onFootprintWorkoutsClick,
                onShareClick = onShareClick
            )
        }
    }
}

private fun LazyListScope.sportingJourneyContentItems(
    uiState: SportingJourneyData,
    effectiveTier: SupporterTier,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    onNavigateToRacesAndEpics: () -> Unit,
    onClusterClick: (Long) -> Unit,
    onShareClick: () -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onWorkoutClick)
    }
) {
    item(key = "hero") { HeroTotalsCard(totals = uiState.heroTotals, isImperial = isImperial) }
    uiState.athleteArchetype?.let { archetype ->
        item(key = "archetype") {
            AthleteArchetypeCard(archetype = archetype, isImperial = isImperial)
        }
    }
    visualChartItems(
        charts = uiState.visualCharts,
        horizon = uiState.horizon,
        isImperial = isImperial,
        onWorkoutClick = onWorkoutClick
    )
    telemetryAndPhysiologyItems(
        uiState = uiState,
        isImperial = isImperial
    )
    personalInsightItems(
        insights = uiState.personalInsights,
        isImperial = isImperial,
        onWorkoutClick = onWorkoutClick,
        onNavigateToRacesAndEpics = onNavigateToRacesAndEpics,
        onClusterClick = onClusterClick,
        onFootprintWorkoutsClick = onFootprintWorkoutsClick
    )
    item(key = "gems") {
        HiddenGemsSection(
            gems = uiState.hiddenGems,
            sportFilter = uiState.sportFilter,
            isImperial = isImperial
        )
    }
    if (uiState.milestones.isNotEmpty()) {
        item(key = "milestones") {
            MilestonesSection(milestones = uiState.milestones, onMilestoneClick = onWorkoutClick)
        }
    }
    if (uiState.achievements.isNotEmpty()) {
        item(key = "achievements") {
            AchievementRoomSection(achievements = uiState.achievements, onWorkoutClick = onWorkoutClick)
        }
    }
    item(key = "passport") {
        AthletePassportShareCard(data = uiState, tier = effectiveTier, onShareClick = onShareClick)
    }
}

private fun LazyListScope.visualChartItems(
    charts: SportingVisualChartsData,
    horizon: SportingHorizon,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit
) {
    if (charts.circadian.hasContent) {
        item(key = "chart_circadian") {
            CircadianClockDialCard(distribution = charts.circadian)
        }
    }
    if (charts.rhythm.hasContent) {
        item(key = "chart_rhythm") {
            TrainingRhythmChartCard(
                series = charts.rhythm,
                horizon = horizon,
                isImperial = isImperial
            )
        }
    }
    charts.elevation?.takeIf { it.hasContent }?.let { elevation ->
        item(key = "chart_elevation") {
            AlpineElevationSilhouetteCard(
                elevation = elevation,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick
            )
        }
    }
}

private fun LazyListScope.telemetryAndPhysiologyItems(
    uiState: SportingJourneyData,
    isImperial: Boolean
) {
    if (uiState.sensorTelemetry.hasContent) {
        item(key = "sensor_telemetry") {
            SportingJourneyTelemetryCard(
                telemetry = uiState.sensorTelemetry,
                isImperial = isImperial
            )
        }
    }
    if (uiState.physiologyEvolution.hasContent) {
        item(key = "physiology_evolution") {
            SportingJourneyPhysiologyCard(
                evolution = uiState.physiologyEvolution,
                horizon = uiState.horizon,
                sportFilter = uiState.sportFilter,
                isImperial = isImperial
            )
        }
    }
}

private fun LazyListScope.personalInsightItems(
    insights: SportingPersonalInsights,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    onNavigateToRacesAndEpics: () -> Unit,
    onClusterClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onWorkoutClick)
    }
) {
    insights.racesAndEpics?.takeIf { it.hasContent }?.let { spotlight ->
        item(key = "races_epics") {
            RacesAndEpicsSpotlightCard(
                spotlight = spotlight,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick,
                onViewAllRacesAndEpics = onNavigateToRacesAndEpics
            )
        }
    }
    insights.streaks?.takeIf { it.hasContent }?.let { streaks ->
        item(key = "streaks") { ConsistencyStreaksCard(streaks = streaks) }
    }
    insights.gearCompanion?.let { gear ->
        item(key = "gear") { GearCompanionCard(gear = gear, isImperial = isImperial) }
    }
    insights.commuteImpact?.takeIf { it.hasContent }?.let { commute ->
        item(key = "commute") { CommuteImpactCard(commute = commute, isImperial = isImperial) }
    }
    insights.climbsSummary?.takeIf { it.hasContent }?.let { climbs ->
        item(key = "climbs") {
            ClimbsConqueredCard(
                climbs = climbs,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick
            )
        }
    }
    insights.temperatureExtremes?.takeIf { it.hasContent }?.let { weather ->
        item(key = "weather") {
            WeatherExtremesCard(
                extremes = weather,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick
            )
        }
    }
    insights.geographicFootprint?.takeIf { it.hasContent }?.let { footprint ->
        item(key = "hometurf") {
            GeographicFootprintCard(
                footprint = footprint,
                isImperial = isImperial,
                onWorkoutClick = onWorkoutClick,
                onClusterClick = onClusterClick,
                onFootprintWorkoutsClick = onFootprintWorkoutsClick
            )
        }
    }
    if (insights.photoMemories.isNotEmpty()) {
        item(key = "photos") {
            PhotoMemoriesStripSection(
                photos = insights.photoMemories,
                onWorkoutClick = onWorkoutClick
            )
        }
    }
}

@Composable
private fun JourneyLoadingIndicator(palette: TTColor.SportingJourneyPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp)
            .testTag("sporting_journey_loading"),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = palette.accent)
    }
}

@Composable
private fun JourneyEmptyPlaceholder() {
    Text(
        text = stringResource(R.string.sporting_journey_no_workouts),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp)
            .testTag("sporting_journey_empty")
    )
}

@Composable
private fun resolveJourneySubtitle(uiState: SportingJourneyData): String = when (val h = uiState.horizon) {
    is SportingHorizon.AllTime -> if (uiState.firstWorkoutDateFormatted != null) {
        stringResource(
            R.string.sporting_journey_subtitle_all_time,
            uiState.firstWorkoutDateFormatted,
            uiState.daysSinceFirstWorkout
        )
    } else {
        stringResource(R.string.sporting_journey_horizon_all_time)
    }
    is SportingHorizon.Year -> stringResource(R.string.sporting_journey_subtitle_year, h.year)
}

internal fun resolveSupporterEmblemRes(tier: SupporterTier): Int? = when (tier) {
    SupporterTier.PIONEER -> R.drawable.ic_supporter_emblem_pioneer
    SupporterTier.BRONZE -> R.drawable.ic_supporter_emblem_bronze
    SupporterTier.SILVER -> R.drawable.ic_supporter_emblem_silver
    SupporterTier.GOLD -> R.drawable.ic_supporter_emblem_gold
    SupporterTier.DIAMOND -> R.drawable.ic_supporter_emblem_diamond
    SupporterTier.OPEN_SOURCE -> R.drawable.ic_supporter_emblem_open_source
    SupporterTier.FREE -> null
}

private fun previewSampleData(): SportingJourneyData = SportingJourneyData(
    horizon = SportingHorizon.AllTime,
    sportFilter = SportingSportFilter.ALL,
    availableYears = (PREVIEW_END_YEAR downTo PREVIEW_START_YEAR).toList(),
    heroTotals = SportingHeroTotals(
        totalDistanceKm = PREVIEW_DISTANCE_KM,
        equatorPercentage = PREVIEW_EQUATOR_PCT,
        totalWorkouts = PREVIEW_WORKOUTS,
        totalActiveHours = PREVIEW_HOURS,
        nonstopDays = PREVIEW_DAYS,
        totalElevationM = PREVIEW_ELEVATION_M,
        everestMultiplier = PREVIEW_EVEREST,
        favoriteRoutesCount = PREVIEW_ROUTES
    ),
    athleteArchetype = AthleteArchetype(
        id = AthleteArchetypeId.DAWN_CLIMBER,
        evidence = AthleteArchetypeEvidence(
            earlyMorningPct = PREVIEW_EARLY_PCT,
            elevationMetersPerKm = PREVIEW_ELEV_PER_KM,
            explorerPct = PREVIEW_PERCENT_MAX - PREVIEW_RITUAL_PCT,
            winterPct = PREVIEW_WINTER_PCT,
            ritualPct = PREVIEW_RITUAL_PCT,
            longestWorkoutKm = PREVIEW_LONGEST_KM,
            mechanicalKwh = PREVIEW_KWH,
            powerTrackedWorkoutsCount = PREVIEW_POWER_RIDES,
            totalWorkouts = PREVIEW_WORKOUTS,
            totalDistanceKm = PREVIEW_DISTANCE_KM
        )
    ),
    hiddenGems = SportingHiddenGems(
        pedalRevolutions = PREVIEW_CRANKS,
        cadenceTrackedRidesCount = PREVIEW_CADENCE_RIDES,
        estimatedHeartbeats = PREVIEW_HEARTBEATS,
        hrTrackedWorkoutsCount = PREVIEW_HR_WORKOUTS,
        mechanicalKwh = PREVIEW_KWH,
        mechanicalKj = PREVIEW_KJ,
        powerTrackedWorkoutsCount = PREVIEW_POWER_RIDES,
        ebikeKmEquivalent = PREVIEW_EBIKE_KM,
        espressosEquivalent = PREVIEW_ESPRESSOS,
        phoneChargesEquivalent = PREVIEW_CHARGES,
        mostActiveHourStart = PREVIEW_HOUR,
        mostActiveDayOfWeek = PREVIEW_DOW,
        ritualWorkoutsCount = PREVIEW_RITUAL_CNT,
        explorerWorkoutsCount = PREVIEW_EXPLORER_CNT,
        ritualPercentage = PREVIEW_RITUAL_PCT,
        recurringRoutesCount = PREVIEW_ROUTES
    ),
    firstWorkoutDateFormatted = "12 May 2014",
    daysSinceFirstWorkout = PREVIEW_DAYS_SINCE,
    visualCharts = SportingVisualChartsData(
        circadian = previewCircadianDistribution(),
        rhythm = previewYearlyRhythmSeries(),
        elevation = previewElevationProfileData()
    ),
    personalInsights = previewPersonalInsights(),
    sensorTelemetry = previewSensorTelemetryData(),
    physiologyEvolution = previewPhysiologyEvolutionData(),
    isLoading = false
)

private fun previewPersonalInsights(): SportingPersonalInsights = SportingPersonalInsights(
    racesAndEpics = SportingRaceAndEpicSpotlight(
        racePrs = listOf(
            SportingRacePr(
                preset = RaceDistancePreset.PRESET_10K,
                officialTimeMs = PREVIEW_10K_TIME_MS,
                eventName = "City 10K",
                dateFormatted = "18 Oct 2025",
                workoutId = PREVIEW_WORKOUT_ID_1
            )
        ),
        totalRacesCount = PREVIEW_RACE_COUNT,
        podiumCount = PREVIEW_PODIUM_COUNT,
        bestPlacement = PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, PREVIEW_PODIUM_COUNT),
        bestPlacementEventName = "City 10K",
        bestPlacementWorkoutId = PREVIEW_WORKOUT_ID_1
    ),
    streaks = SportingConsistencyStreaks(
        longestWeekStreak = PREVIEW_STREAK_WEEKS,
        longestDailyStreak = PREVIEW_STREAK_DAYS,
        currentWeekStreak = PREVIEW_CURR_WEEKS,
        currentDailyStreak = PREVIEW_CURR_DAYS,
        activeDaysCount = PREVIEW_WORKOUTS,
        activeWeeksCount = PREVIEW_STREAK_WEEKS * 2
    ),
    commuteImpact = SportingCommuteImpact(
        commuteCount = PREVIEW_COMMUTE_CNT,
        totalDistanceKm = PREVIEW_COMMUTE_KM,
        co2AvoidedKg = PREVIEW_COMMUTE_CO2
    ),
    climbsSummary = SportingClimbsSummary(
        totalCategorizedClimbs = PREVIEW_CLIMB_TOTAL,
        hcCount = 1,
        cat1Count = PREVIEW_PODIUM_COUNT,
        cat2Count = PREVIEW_CLIMB_CAT2,
        spotlightClimb = SportingClimbSpotlight(
            name = "Col du Galibier",
            category = ClimbCategory.HC,
            distanceMeters = PREVIEW_CLIMB_DIST_M,
            elevationGainMeters = PREVIEW_CLIMB_GAIN_M,
            avgGradePercent = PREVIEW_CLIMB_GRADE,
            workoutId = PREVIEW_WORKOUT_ID_2
        )
    ),
    temperatureExtremes = SportingTemperatureExtremes(
        coldest = SportingTemperatureExtreme(PREVIEW_COLD_C, PREVIEW_WORKOUT_ID_3, "Frosty Ridge", "14 Jan 2026"),
        hottest = SportingTemperatureExtreme(PREVIEW_HOT_C, PREVIEW_WORKOUT_ID_4, "Summer Valley", "29 Jul 2025")
    )
)

@Preview(name = "Sporting Journey Light", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SportingJourneyScreenLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        SportingJourneyScreenContent(
            uiState = previewSampleData(),
            effectiveTier = SupporterTier.GOLD,
            onNavigateBack = {},
            onShareClick = {},
            onSelectHorizon = {},
            onSelectSport = {},
            onWorkoutClick = {}
        )
    }
}

@Preview(name = "Sporting Journey Dark", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SportingJourneyScreenDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        SportingJourneyScreenContent(
            uiState = previewSampleData(),
            effectiveTier = SupporterTier.PIONEER,
            onNavigateBack = {},
            onShareClick = {},
            onSelectHorizon = {},
            onSelectSport = {},
            onWorkoutClick = {}
        )
    }
}

@Preview(name = "Sporting Journey AMOLED", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SportingJourneyScreenAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        SportingJourneyScreenContent(
            uiState = previewSampleData(),
            effectiveTier = SupporterTier.DIAMOND,
            onNavigateBack = {},
            onShareClick = {},
            onSelectHorizon = {},
            onSelectSport = {},
            onWorkoutClick = {}
        )
    }
}

@Preview(name = "Sporting Journey Empty", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun SportingJourneyScreenEmptyPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        SportingJourneyScreenContent(
            uiState = SportingJourneyData(availableYears = listOf(PREVIEW_END_YEAR), isLoading = false),
            effectiveTier = SupporterTier.SILVER,
            onNavigateBack = {},
            onShareClick = {},
            onSelectHorizon = {},
            onSelectSport = {},
            onWorkoutClick = {}
        )
    }
}

@Preview(name = "Sporting Journey Loading", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun SportingJourneyScreenLoadingPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        SportingJourneyScreenContent(
            uiState = SportingJourneyData(isLoading = true),
            effectiveTier = SupporterTier.BRONZE,
            onNavigateBack = {},
            onShareClick = {},
            onSelectHorizon = {},
            onSelectSport = {},
            onWorkoutClick = {}
        )
    }
}
