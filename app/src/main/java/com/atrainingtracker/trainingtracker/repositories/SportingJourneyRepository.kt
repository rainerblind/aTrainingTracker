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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.AthleteArchetypeInput
import com.atrainingtracker.trainingtracker.ui.sportingjourney.BadgeEvaluationInput
import com.atrainingtracker.trainingtracker.ui.sportingjourney.InsightQueryFilter
import com.atrainingtracker.trainingtracker.ui.sportingjourney.InsightQuerySchema
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingAchievement
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHeroTotals
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHiddenGems
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHorizon
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyBadgeCatalog
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyBadgeQueries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyCalculator
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyChartQueries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyData
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyInsightQueries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneySpatialQueries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyTelemetryQueries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingPersonalInsights
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingPhysiologyEvolution
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingSensorTelemetry
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingSportFilter
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingVisualChartsData
import com.atrainingtracker.trainingtracker.ui.sportingjourney.resolveIsImperialFromContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale

private const val METERS_PER_KM = 1000.0
private const val SECONDS_PER_HOUR = 3600.0

private data class CoreJourneySnapshot(
    val heroRow: HeroTotalsRow,
    val heroTotals: SportingHeroTotals,
    val hiddenGems: SportingHiddenGems,
    val earlyMorningStarts: Int,
    val winterWorkoutsCount: Int,
    val ritualPct: Int,
    val powerWorkoutsCount: Int,
    val lifetimeAnchor: LifetimeAnchor,
    val milestoneBundle: MilestonesBundle,
    val isImperial: Boolean,
    val locale: Locale
)

private data class JourneyAssemblyContext(
    val schema: InsightQuerySchema,
    val filter: InsightQueryFilter,
    val availableYears: List<Int>,
    val core: CoreJourneySnapshot
)

/**
 * Offline repository aggregating athlete retrospective data for "The Trophy Vault" (`REQ-SPT-002`,
 * `REQ-UI-2827.1`). Relocated out of `ui/sportingjourney/` into `repositories/` and decoupled from
 * secondary SQLite databases behind [SportingJourneyDataPorts] (`docs/coding_standards.md` §2.5).
 *
 * Executes strictly on [Dispatchers.IO] with zero schema modifications.
 */
class SportingJourneyRepository internal constructor(
    private val context: Context,
    private val dbManager: WorkoutSummariesDatabaseManager =
        WorkoutSummariesDatabaseManager.getInstance(context),
    private val isImperialProvider: () -> Boolean = { resolveIsImperialFromContext(context) },
    private val localeProvider: () -> Locale = { Locale.getDefault() },
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val photoFileExists: (String) -> Boolean = { path ->
        File(path).let { it.exists() && it.isFile && it.length() > 0L }
    },
    private val dataPorts: SportingJourneyDataPorts = DefaultSportingJourneyDataPorts(context)
) {

    companion object {
        @Volatile
        private var instance: SportingJourneyRepository? = null

        fun getInstance(context: Context): SportingJourneyRepository =
            instance ?: synchronized(this) {
                instance ?: SportingJourneyRepository(context.applicationContext).also {
                    instance = it
                }
            }

        fun resetForTesting(repository: SportingJourneyRepository? = null) {
            synchronized(this) {
                instance = repository
            }
        }
    }

    /**
     * Loads the distinct calendar years available in [WorkoutSummaries] on [Dispatchers.IO].
     */
    suspend fun getAvailableYears(): List<Int> = withContext(Dispatchers.IO) {
        ensureActive()
        val db = openReadableDbOrNull() ?: return@withContext emptyList()
        queryDistinctAvailableYears(db)
    }

    /**
     * Loads complete retrospective journey data for the given [horizon] and [sportFilter]
     * with cooperative `ensureActive()` cancellation checkpoints (`REQ-SPT-002`, `REQ-SPT-010.3`).
     */
    suspend fun loadJourneyData(
        horizon: SportingHorizon = SportingHorizon.AllTime,
        sportFilter: SportingSportFilter = SportingSportFilter.ALL
    ): SportingJourneyData = withContext(Dispatchers.IO) {
        ensureActive()
        val db = openReadableDbOrNull()
            ?: return@withContext SportingJourneyData(horizon = horizon, sportFilter = sportFilter)
        val availableYears = queryDistinctAvailableYears(db)
        ensureActive()
        val filter = buildJourneyFilter(horizon, sportFilter)
        val core = loadCoreSummarySnapshot(db, filter)
        ensureActive()
        assembleJourneyData(
            db = db,
            ctx = JourneyAssemblyContext(
                schema = buildInsightQuerySchema(),
                filter = filter,
                availableYears = availableYears,
                core = core
            )
        )
    }

    private suspend fun loadCoreSummarySnapshot(
        db: SQLiteDatabase,
        filter: InsightQueryFilter
    ): CoreJourneySnapshot {
        val heroRow = queryHeroTotalsRow(db, filter)
        currentCoroutineContext().ensureActive()
        val recurring = queryRecurringClusters(db, filter)
        currentCoroutineContext().ensureActive()
        val heroTotals = buildHeroTotals(heroRow, recurring)
        val extremaTotals = queryConsolidatedHiddenGemsExtrema(db, filter)
        currentCoroutineContext().ensureActive()
        val mostActiveHour = queryMostActiveSlot(db, filter, "%H", "hr_start")
        val mostActiveDow = queryMostActiveSlot(db, filter, "%w", "dow")
        currentCoroutineContext().ensureActive()
        val (earlyMorningStarts, winterWorkoutsCount) = queryChronotypeCounts(db, filter)
        val ritualPct = SportingJourneyCalculator.calculateRitualPercentage(
            recurring.ritualCount,
            heroRow.totalWorkouts
        )
        val hiddenGems = buildHiddenGems(
            heroRow, recurring, extremaTotals, mostActiveHour, mostActiveDow, ritualPct
        )
        val isImperial = isImperialProvider()
        val locale = localeProvider()
        val (lifetimeAnchor, milestoneBundle) = loadLifetimeAndMilestones(
            db, filter, heroRow.firstWorkoutDateStr, isImperial, locale
        )
        return CoreJourneySnapshot(
            heroRow = heroRow,
            heroTotals = heroTotals,
            hiddenGems = hiddenGems,
            earlyMorningStarts = earlyMorningStarts,
            winterWorkoutsCount = winterWorkoutsCount,
            ritualPct = ritualPct,
            powerWorkoutsCount = extremaTotals.powerWorkoutsCount,
            lifetimeAnchor = lifetimeAnchor,
            milestoneBundle = milestoneBundle,
            isImperial = isImperial,
            locale = locale
        )
    }

    private suspend fun loadLifetimeAndMilestones(
        db: SQLiteDatabase,
        filter: InsightQueryFilter,
        firstWorkoutDateStr: String?,
        isImperial: Boolean,
        locale: Locale
    ): Pair<LifetimeAnchor, MilestonesBundle> {
        val dbDateFormat = createUtcDbDateFormat()
        val displayDateFormat = SimpleDateFormat("d MMM yyyy", locale)
        val lifetimeAnchor = queryGlobalLifetimeAnchor(db, firstWorkoutDateStr, dbDateFormat, displayDateFormat)
        currentCoroutineContext().ensureActive()
        val milestoneBundle = queryMilestonesBundle(
            db = db,
            filter = filter,
            config = MilestoneFormatConfig(
                context = context,
                isImperial = isImperial,
                locale = locale,
                dbDateFormat = dbDateFormat,
                displayDateFormat = displayDateFormat,
                fallbackFirstWorkoutDate = lifetimeAnchor.firstWorkoutDateFormatted
            )
        )
        return lifetimeAnchor to milestoneBundle
    }

    private suspend fun assembleJourneyData(
        db: SQLiteDatabase,
        ctx: JourneyAssemblyContext
    ): SportingJourneyData {
        val core = ctx.core
        val distinctActiveDates = SportingJourneyInsightQueries.queryDistinctActiveLocalDates(
            db, ctx.schema, ctx.filter
        )
        currentCoroutineContext().ensureActive()
        val achievements = loadAchievements(db, ctx.filter, core, distinctActiveDates)
        val archetype = buildAthleteArchetype(core)
        val monthlyDistanceKm = queryMonthlyDistanceKm(db, ctx.filter)
        currentCoroutineContext().ensureActive()
        val visualCharts = loadVisualCharts(
            db, ctx.schema, ctx.filter, core.heroTotals.totalElevationM, core.locale
        )
        currentCoroutineContext().ensureActive()
        val personalInsights = loadPersonalInsights(
            db, ctx.schema, ctx.filter, core.heroRow.totalWorkouts, core.locale, distinctActiveDates
        )
        currentCoroutineContext().ensureActive()
        val sensorTelemetry = loadSensorTelemetrySection(
            db, ctx.schema, ctx.filter, core.heroRow.totalWorkouts
        )
        currentCoroutineContext().ensureActive()
        val physiologyEvolution = loadPhysiologyEvolutionSection(
            db, ctx.schema, ctx.filter, core.heroRow.totalWorkouts
        )
        currentCoroutineContext().ensureActive()
        return SportingJourneyData(
            horizon = ctx.filter.horizon,
            sportFilter = ctx.filter.sportFilter,
            availableYears = ctx.availableYears,
            heroTotals = core.heroTotals,
            athleteArchetype = archetype,
            hiddenGems = core.hiddenGems,
            milestones = core.milestoneBundle.milestones,
            achievements = achievements,
            firstWorkoutDateFormatted = core.lifetimeAnchor.firstWorkoutDateFormatted,
            daysSinceFirstWorkout = core.lifetimeAnchor.daysSinceFirst,
            athleteName = null,
            monthlyDistanceKm = monthlyDistanceKm,
            visualCharts = visualCharts,
            personalInsights = personalInsights,
            sensorTelemetry = sensorTelemetry,
            physiologyEvolution = physiologyEvolution,
            isLoading = false
        )
    }

    private fun openReadableDbOrNull(): SQLiteDatabase? {
        val db = runRecoverableSql(null) { dbManager.database } ?: return null
        return if (db.isOpen) db else null
    }

    private fun buildHeroTotals(
        heroRow: HeroTotalsRow,
        recurring: RecurringClustersRow
    ): SportingHeroTotals {
        val totalDistanceKm = heroRow.totalDistanceM / METERS_PER_KM
        val totalActiveHours = heroRow.totalActiveS.toDouble() / SECONDS_PER_HOUR
        return SportingHeroTotals(
            totalDistanceKm = totalDistanceKm,
            equatorPercentage = SportingJourneyCalculator.calculateEquatorPercentage(totalDistanceKm),
            totalWorkouts = heroRow.totalWorkouts,
            totalActiveHours = totalActiveHours,
            nonstopDays = SportingJourneyCalculator.calculateNonstopDays(totalActiveHours),
            totalElevationM = heroRow.totalElevationM,
            everestMultiplier = SportingJourneyCalculator.calculateEverestMultiplier(
                heroRow.totalElevationM.toDouble()
            ),
            favoriteRoutesCount = recurring.recurringRoutesCount
        )
    }

    private fun buildHiddenGems(
        heroRow: HeroTotalsRow,
        recurring: RecurringClustersRow,
        extremaTotals: HiddenGemsExtremaTotals,
        mostActiveHour: Int?,
        mostActiveDow: Int?,
        ritualPct: Int
    ): SportingHiddenGems {
        val mechanicalKwh = SportingJourneyCalculator.calculateKwhFromKj(extremaTotals.totalMechanicalKj)
        return SportingHiddenGems(
            pedalRevolutions = extremaTotals.totalRevolutions,
            cadenceTrackedRidesCount = extremaTotals.cadenceRidesCount,
            estimatedHeartbeats = extremaTotals.totalHeartbeats,
            hrTrackedWorkoutsCount = extremaTotals.hrWorkoutsCount,
            mechanicalKwh = mechanicalKwh,
            mechanicalKj = extremaTotals.totalMechanicalKj,
            powerTrackedWorkoutsCount = extremaTotals.powerWorkoutsCount,
            ebikeKmEquivalent = SportingJourneyCalculator.calculateEbikeKm(mechanicalKwh),
            espressosEquivalent = SportingJourneyCalculator.calculateEspressoCount(mechanicalKwh),
            phoneChargesEquivalent = SportingJourneyCalculator.calculateSmartphoneCharges(mechanicalKwh),
            mostActiveHourStart = mostActiveHour,
            mostActiveDayOfWeek = mostActiveDow,
            ritualWorkoutsCount = recurring.ritualCount,
            explorerWorkoutsCount = (heroRow.totalWorkouts - recurring.ritualCount).coerceAtLeast(0),
            ritualPercentage = ritualPct,
            recurringRoutesCount = recurring.recurringRoutesCount
        )
    }

    private fun buildAthleteArchetype(core: CoreJourneySnapshot) =
        SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = core.heroRow.totalWorkouts,
                totalDistanceKm = core.heroTotals.totalDistanceKm,
                totalElevationM = core.heroTotals.totalElevationM,
                earlyMorningWorkoutsCount = core.earlyMorningStarts,
                winterWorkoutsCount = core.winterWorkoutsCount,
                ritualPercentage = core.ritualPct,
                longestWorkoutKm = core.milestoneBundle.longestWorkoutKm,
                mechanicalKwh = core.hiddenGems.mechanicalKwh,
                powerTrackedWorkoutsCount = core.powerWorkoutsCount
            )
        )

    private suspend fun loadAchievements(
        db: SQLiteDatabase,
        filter: InsightQueryFilter,
        core: CoreJourneySnapshot,
        distinctActiveDates: List<LocalDate>?
    ): List<SportingAchievement> {
        val badgeSchema = buildBadgeQuerySchema()
        val bikeStats = SportingJourneyBadgeQueries.queryBikeBadgeStats(
            db,
            badgeSchema,
            filter.whereSql,
            filter.argsArray,
            filter.sportFilter
        )
        val runStats = SportingJourneyBadgeQueries.queryRunBadgeStats(
            db,
            badgeSchema,
            filter.whereSql,
            filter.argsArray,
            filter.sportFilter
        )
        val longestStreakWeeks = SportingJourneyBadgeQueries.computeLongestActiveWeekStreak(
            distinctActiveDates.orEmpty()
        )
        val raceStats = SportingJourneyBadgeQueries.queryRaceBadgeStats(
            db = db,
            schema = badgeSchema,
            whereSqlJoined = filter.whereSqlJoined,
            whereSql = filter.whereSql,
            argsArray = filter.argsArray,
            horizon = filter.horizon,
            sportFilter = filter.sportFilter
        )
        val epicStats = SportingJourneyBadgeQueries.queryEpicBadgeStats(
            db,
            badgeSchema,
            filter.whereSql,
            filter.argsArray
        )
        currentCoroutineContext().ensureActive()
        return SportingJourneyBadgeCatalog.buildAchievements(
            context = context,
            input = BadgeEvaluationInput(
                sportFilter = filter.sportFilter,
                totalDistanceKm = core.heroTotals.totalDistanceKm,
                totalElevationM = core.heroTotals.totalElevationM,
                everestMultiplier = core.heroTotals.everestMultiplier,
                earlyMorningStarts = core.earlyMorningStarts,
                totalRevolutions = core.hiddenGems.pedalRevolutions,
                daysSinceFirst = core.lifetimeAnchor.daysSinceFirst,
                recurringRoutesCount = core.hiddenGems.recurringRoutesCount,
                ritualCount = core.hiddenGems.ritualWorkoutsCount,
                mechanicalKwh = core.hiddenGems.mechanicalKwh,
                totalMechanicalKj = core.hiddenGems.mechanicalKj,
                bikeStats = bikeStats,
                runStats = runStats,
                longestStreakWeeks = longestStreakWeeks,
                raceStats = raceStats,
                epicStats = epicStats,
                isImperial = core.isImperial,
                locale = core.locale
            )
        )
    }

    private suspend fun loadVisualCharts(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalElevationM: Int,
        locale: Locale
    ): SportingVisualChartsData {
        currentCoroutineContext().ensureActive()
        val circadian = SportingJourneyChartQueries.queryCircadianDistribution(db, schema, filter)
        currentCoroutineContext().ensureActive()
        val rhythm = SportingJourneyChartQueries.queryRhythmSeries(db, schema, filter)
        currentCoroutineContext().ensureActive()
        val highestAlt = if (totalElevationM > 0) {
            SportingJourneyChartQueries.queryHighestAltitudePoint(db, schema, filter, locale)
        } else {
            null
        }
        val elevation = SportingJourneyCalculator.buildElevationProfileData(
            totalElevationM = totalElevationM,
            highestAltitudePoint = highestAlt
        )
        return SportingVisualChartsData(
            circadian = circadian,
            rhythm = rhythm,
            elevation = elevation
        )
    }

    private suspend fun loadPersonalInsights(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int,
        locale: Locale,
        distinctActiveDates: List<LocalDate>?
    ): SportingPersonalInsights {
        currentCoroutineContext().ensureActive()
        val equipmentById = dataPorts.loadEquipmentMeta()
        val clusterMetaById = dataPorts.loadClusterMeta()
        val envelopes = SportingJourneySpatialQueries.queryWorkoutEnvelopes(db, schema, filter)
        currentCoroutineContext().ensureActive()
        val racesAndEpics = SportingJourneyInsightQueries.queryRaceAndEpicSpotlight(
            db, schema, filter, locale, photoFileExists
        )
        currentCoroutineContext().ensureActive()
        val streaks = SportingJourneyInsightQueries.computeConsistencyStreaks(distinctActiveDates, todayProvider())
        val gearCompanion = SportingJourneyInsightQueries.queryGearCompanion(db, schema, filter) {
            equipmentById[it]
        }
        val commuteImpact = SportingJourneyInsightQueries.queryCommuteImpact(db, schema, filter)
        currentCoroutineContext().ensureActive()
        val climbsSummary = SportingJourneySpatialQueries.buildClimbsSummary(
            dataPorts.loadCategorizedClimbsMeta(), envelopes, filter, totalWorkouts
        )
        val temperatureExtremes = SportingJourneyInsightQueries.queryTemperatureExtremes(db, schema, filter, locale)
        currentCoroutineContext().ensureActive()
        val geographicFootprint = SportingJourneySpatialQueries.buildGeographicFootprint(
            db, schema, filter, envelopes, dataPorts.loadKnownLocationsMeta(), { clusterMetaById[it] }, totalWorkouts
        )
        currentCoroutineContext().ensureActive()
        val photoMemories = SportingJourneyInsightQueries.queryPhotoMemories(
            db, schema, filter, locale, photoFileExists
        )
        return SportingPersonalInsights(
            racesAndEpics = racesAndEpics,
            streaks = streaks,
            gearCompanion = gearCompanion,
            commuteImpact = commuteImpact,
            climbsSummary = climbsSummary,
            temperatureExtremes = temperatureExtremes,
            geographicFootprint = geographicFootprint,
            photoMemories = photoMemories
        )
    }

    private suspend fun loadSensorTelemetrySection(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): SportingSensorTelemetry {
        if (totalWorkouts <= 0) return SportingSensorTelemetry()
        currentCoroutineContext().ensureActive()
        val filteredIds = SportingJourneyTelemetryQueries.queryFilteredWorkoutIds(db, schema, filter)
        currentCoroutineContext().ensureActive()
        val deviceMeta = dataPorts.loadDeviceProtocolMeta()
        val activeLinks = dataPorts.loadActiveDeviceLinks(filteredIds)
        currentCoroutineContext().ensureActive()
        return SportingJourneyTelemetryQueries.loadSensorTelemetry(
            db = db,
            schema = schema,
            filter = filter,
            totalWorkouts = totalWorkouts,
            filteredWorkoutIds = filteredIds,
            activeDeviceLinks = activeLinks,
            deviceMetaById = deviceMeta
        )
    }

    private suspend fun loadPhysiologyEvolutionSection(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): SportingPhysiologyEvolution {
        if (totalWorkouts <= 0) return SportingPhysiologyEvolution()
        currentCoroutineContext().ensureActive()
        val hrvSamples = dataPorts.loadHrvReadinessSamples()
        currentCoroutineContext().ensureActive()
        return SportingJourneyTelemetryQueries.loadPhysiologyEvolution(
            db = db,
            schema = schema,
            filter = filter,
            speedAvgCol = WorkoutSummaries.SPEED_AVERAGE_mps,
            totalWorkouts = totalWorkouts,
            hrvSamples = hrvSamples
        )
    }
}
