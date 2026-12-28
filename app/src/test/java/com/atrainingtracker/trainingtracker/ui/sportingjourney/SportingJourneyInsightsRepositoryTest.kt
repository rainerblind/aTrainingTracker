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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager.KnownLocationsDbHelper
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

/**
 * Cross-database SQLite verification suite for `ATT-9840` (`REQ-SPT-007`, `TST-SPT-009`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SportingJourneyInsightsRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutSummariesDatabaseManager
    private lateinit var repository: SportingJourneyRepository
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllDatabases()
        dbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        repository = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.US },
            todayProvider = { LocalDate.of(2026, 2, 10) }
        )
    }

    @After
    fun tearDown() {
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        resetAllDatabases()
    }

    private fun resetAllDatabases() {
        runCatching { WorkoutSummariesDatabaseManager.getInstance(context).database.close() }
        runCatching { EquipmentDbHelper.resetForTesting(null) }
        runCatching { ClimbsDatabaseManager.resetForTesting() }
        runCatching { WorkoutClusterDatabaseManager.resetForTesting(null) }
        runCatching {
            val knownDb = KnownLocationsDatabaseManager.getInstance(context).database
            knownDb.delete(KnownLocationsDbHelper.TABLE, null, null)
            knownDb.close()
        }
        runCatching { KnownLocationsDatabaseManager.resetHealingDispatchedForTesting() }

        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(EquipmentDbHelper.DB_NAME)
        context.deleteDatabase(ClimbsDbHelper.DATABASE_NAME)
        context.deleteDatabase(WorkoutClusterDatabaseManager.DB_NAME)
        context.deleteDatabase(KnownLocationsDbHelper.DB_NAME)

        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportingJourneyRepository.resetForTesting(null)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testEmptyOptionalInsights_omitsAllAbsentCardsCleanly() = runTest {
        // Basic finished workout with NO races, epics, commutes, equipment, climbs, temps, locations, clusters, photos
        insertWorkout(
            name = "Plain Jog",
            sport = "RUN",
            timeStart = "2026-02-09 08:00:00",
            distanceM = 5_000.0,
            activeS = 1_800L
        )
        // Also insert an out-of-range temperature (-45°C and +70°C) that must be rejected
        insertTempExtrema(workoutId = 1L, extremaType = ExtremaType.MIN, celsius = -45.0)
        insertTempExtrema(workoutId = 1L, extremaType = ExtremaType.MAX, celsius = 70.0)

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val insights = data.personalInsights

        assertNull("Races & Epics must be omitted when empty", insights.racesAndEpics)
        assertNull("Gear companion must be omitted when no equipment linked", insights.gearCompanion)
        assertNull("Commute impact must be omitted when commute count is 0", insights.commuteImpact)
        assertNull("Climbs must be omitted when no categorized climbs exist", insights.climbsSummary)
        assertNull("Out-of-range temperatures must be rejected", insights.temperatureExtremes)
        assertNull("Geographic footprint must be omitted when no coords/locations/clusters exist", insights.geographicFootprint)
        assertTrue("Photo memories must be empty when no photos exist", insights.photoMemories.isEmpty())
        assertNotNull("Streaks present because 1 dated workout exists", insights.streaks)
        assertEquals(1, insights.streaks!!.longestDailyStreak)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testRacesAndEpicsSpotlight_resolvesOfficialPrsStandalonePodiumsAndEpicPhotos() = runTest {
        val run10kSlow = insertWorkout(
            name = "Spring 10K",
            sport = "RUN",
            timeStart = "2025-04-12 09:00:00",
            distanceM = 10_120.0,
            activeS = 2_600L,
            isRace = true
        )
        val run10kFast = insertWorkout(
            name = "Autumn City 10K",
            sport = "RUN",
            timeStart = "2025-10-18 09:00:00",
            distanceM = 10_080.0,
            activeS = 2_410L,
            isRace = true
        )
        val epicRide = insertWorkout(
            name = "Alps Crossing",
            sport = "BIKE",
            timeStart = "2025-07-19 06:30:00",
            distanceM = 185_000.0,
            activeS = 28_800L,
            elevationM = 3_920,
            isEpic = true,
            description = "Unforgettable three-pass summit adventure"
        )
        val epicPhoto = createTempPhotoFile("epic_alps.jpg")
        insertPhoto(epicRide, epicPhoto.absolutePath, takenAtMs = 1_752_906_600_000L)

        // Two 10K official results (2,385,000 ms must beat 2,580,000 ms) + standalone Half Marathon PR
        insertRaceResult(
            workoutId = run10kSlow,
            bSport = "RUN",
            raceDate = "2025-04-12 09:00:00",
            eventName = "Spring 10K",
            category = RaceDistanceCategory.CAT_10K,
            officialTimeMs = 2_580_000L,
            placeOverall = 18,
            totalFinishers = 400
        )
        insertRaceResult(
            workoutId = run10kFast,
            bSport = "RUN",
            raceDate = "2025-10-18 09:00:00",
            eventName = "Autumn City 10K",
            category = RaceDistanceCategory.CAT_10K,
            officialTimeMs = 2_385_000L,
            placeOverall = 2,
            totalFinishers = 520
        )
        insertRaceResult(
            workoutId = null, // standalone official result
            bSport = "RUN",
            raceDate = "2025-09-07 08:00:00",
            eventName = "River Half Marathon",
            category = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialTimeMs = 5_112_000L,
            placeAgeGroup = 3,
            totalAgeGroupFinishers = 85
        )

        val allData = repository.loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.ALL)
        val spotlight = allData.personalInsights.racesAndEpics
        assertNotNull(spotlight)
        assertEquals(3, spotlight!!.totalRacesCount)
        assertEquals(2, spotlight.podiumCount)
        assertEquals(PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, 2), spotlight.bestPlacement)
        assertEquals(run10kFast, spotlight.bestPlacementWorkoutId)
        assertEquals(2, spotlight.racePrs.size)
        assertEquals(RaceDistancePreset.PRESET_10K, spotlight.racePrs[0].preset)
        assertEquals(2_385_000L, spotlight.racePrs[0].officialTimeMs)
        assertEquals(run10kFast, spotlight.racePrs[0].workoutId)
        assertEquals(RaceDistancePreset.PRESET_HALF_MARATHON, spotlight.racePrs[1].preset)
        assertNull("Standalone race PR has null workoutId", spotlight.racePrs[1].workoutId)

        assertEquals(1, spotlight.epicWorkouts.size)
        assertEquals(epicRide, spotlight.epicWorkouts[0].workoutId)
        assertEquals("Unforgettable three-pass summit adventure", spotlight.epicWorkouts[0].storyCallout)
        assertEquals(epicPhoto.absolutePath, spotlight.epicWorkouts[0].photoFilePath)

        // Running filter excludes cycling epic while keeping running races
        val runData = repository.loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.RUNNING)
        val runSpotlight = runData.personalInsights.racesAndEpics!!
        assertEquals(2, runSpotlight.racePrs.size)
        assertTrue(runSpotlight.epicWorkouts.isEmpty())
    }

    @Tst("TST-REV-027.3")
    @Test
    fun testLinkedTriathlonRace_appearsUnderAllAndIsExcludedFromCyclingAndRunning_tstRev027_3() = runTest {
        val bikeWorkoutId = insertWorkout(
            name = "Hamburg Olympic Triathlon",
            sport = "BIKE",
            timeStart = "2025-07-13 07:30:00",
            distanceM = 40_000.0,
            activeS = 3_900L,
            isRace = true
        )
        insertRaceResult(
            workoutId = bikeWorkoutId,
            bSport = "TRIATHLON",
            raceDate = "2025-07-13 07:30:00",
            eventName = "Hamburg Olympic Triathlon",
            category = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialTimeMs = 7_800_000L,
            placeOverall = 2,
            totalFinishers = 180
        )

        val allSpotlight = repository
            .loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.ALL)
            .personalInsights.racesAndEpics
        assertNotNull("Linked Triathlon must appear under ALL sport filter", allSpotlight)
        assertEquals(1, allSpotlight!!.totalRacesCount)
        assertEquals(1, allSpotlight.podiumCount)
        assertEquals(1, allSpotlight.racePrs.size)
        assertEquals(RaceDistancePreset.PRESET_TRI_OLYMPIC, allSpotlight.racePrs.single().preset)
        assertEquals(7_800_000L, allSpotlight.racePrs.single().officialTimeMs)

        val cyclingSpotlight = repository
            .loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.CYCLING)
            .personalInsights.racesAndEpics
        assertNull("Linked Triathlon (workout=BIKE, raceResult=TRIATHLON) must be excluded from CYCLING", cyclingSpotlight)

        val runningSpotlight = repository
            .loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.RUNNING)
            .personalInsights.racesAndEpics
        assertNull("Linked Triathlon must be excluded from RUNNING", runningSpotlight)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testGearCommuteClimbsWeatherHomeTurfAndPhotos_respectHorizonAndSportFilters() = runTest {
        val equipmentDb = EquipmentDbHelper.getInstance(context).writableDatabase
        val bikeId = insertEquipment(equipmentDb, "Canyon Endurace", BSportType.BIKE.name)
        val shoeId = insertEquipment(equipmentDb, "Pegasus Trail", BSportType.RUN.name)

        val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        val favClusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "Isar Valley Loop",
                probableSportId = 1L,
                startLat = 48.13,
                startLng = 11.58,
                endLat = 48.13,
                endLng = 11.58,
                maxDispLat = 48.05,
                maxDispLng = 11.52,
                refDistance = 42_500.0,
                hitCount = 12,
                bSportType = BSportType.BIKE
            )
        )

        KnownLocationsDatabaseManager.getInstance(context).addNewLocation(
            "Home Munich",
            520,
            300,
            48.135,
            11.582,
            ExtremaType.START
        )

        val climbsManager = ClimbsDatabaseManager.getInstance(context)
        climbsManager.insertClimb(
            Climb(
                name = "Col de Sudelfeld",
                startLat = 47.67,
                startLng = 12.01,
                endLat = 47.69,
                endLng = 12.04,
                distanceMeters = 9_200.0,
                elevationGainMeters = 740.0,
                avgGradePercent = 8.0,
                maxGradePercent = 13.0,
                category = ClimbCategory.CAT_1
            )
        )
        climbsManager.insertClimb(
            Climb(
                name = "Short Bump",
                startLat = 47.67,
                startLng = 12.01,
                endLat = 47.675,
                endLng = 12.015,
                distanceMeters = 500.0,
                elevationGainMeters = 25.0,
                avgGradePercent = 5.0,
                maxGradePercent = 6.0,
                category = ClimbCategory.UNCATEGORIZED
            )
        )

        // 2026 cycling workouts (commute + mountain ride with climb & temperatures + photos)
        val w1 = insertWorkout(
            name = "Frosty Commute",
            sport = "BIKE",
            timeStart = "2026-01-15 07:30:00",
            distanceM = 18_000.0,
            activeS = 3_600L,
            equipmentId = bikeId,
            commute = true,
            clusterId = favClusterId,
            bounds = listOf(48.10, 11.50, 48.16, 11.62)
        )
        val w2 = insertWorkout(
            name = "Sudelfeld Summer Ride",
            sport = "BIKE",
            timeStart = "2026-02-09 10:00:00",
            distanceM = 95_000.0,
            activeS = 12_600L,
            elevationM = 1_450,
            equipmentId = bikeId,
            clusterId = favClusterId,
            bounds = listOf(47.65, 11.55, 48.15, 12.08)
        )
        // 2025 running workout (different year & sport)
        val w3 = insertWorkout(
            name = "Park Run",
            sport = "RUN",
            timeStart = "2025-08-03 08:00:00",
            distanceM = 10_000.0,
            activeS = 3_000L,
            equipmentId = shoeId,
            bounds = listOf(0.0, 0.0, 0.0, 0.0) // Null Island rejected!
        )

        insertTempExtrema(w1, ExtremaType.MIN, -3.5)
        insertTempExtrema(w2, ExtremaType.MAX, 33.2)
        val photo1 = createTempPhotoFile("ride_photo.jpg")
        insertPhoto(w2, photo1.absolutePath, takenAtMs = 1_770_631_200_000L)
        insertPhoto(w1, "/nonexistent/deleted_photo.jpg", takenAtMs = 1_768_462_200_000L)

        val data2026Bike = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.CYCLING)
        val insights = data2026Bike.personalInsights

        // Gear companion
        assertNotNull(insights.gearCompanion)
        assertEquals("Canyon Endurace", insights.gearCompanion!!.name)
        assertEquals(2, insights.gearCompanion.workoutCount)
        assertEquals(113.0, insights.gearCompanion.totalDistanceKm, 0.1)

        // Commute & CO2 (18 km * 0.160 = 2.88 kg)
        assertNotNull(insights.commuteImpact)
        assertEquals(1, insights.commuteImpact!!.commuteCount)
        assertEquals(2.88, insights.commuteImpact.co2AvoidedKg, 0.01)

        // Climbs (Cat 1 included, UNCATEGORIZED excluded, linked to w2)
        val climbs = requireNotNull(insights.climbsSummary)
        assertEquals(1, climbs.totalCategorizedClimbs)
        assertEquals(1, climbs.cat1Count)
        val climbSpotlight = requireNotNull(climbs.spotlightClimb)
        assertEquals("Col de Sudelfeld", climbSpotlight.name)
        assertEquals(w2, climbSpotlight.workoutId)

        // Weather extremes
        val weather = requireNotNull(insights.temperatureExtremes)
        val coldest = requireNotNull(weather.coldest)
        val hottest = requireNotNull(weather.hottest)
        assertEquals(-3.5, coldest.tempCelsius, 0.01)
        assertEquals(w1, coldest.workoutId)
        assertEquals(33.2, hottest.tempCelsius, 0.01)
        assertEquals(w2, hottest.workoutId)

        // Geographic footprint & Home Turf
        val footprint = requireNotNull(insights.geographicFootprint)
        assertEquals("Home Munich", footprint.topLocations.first().name)
        assertEquals(2, footprint.topLocations.first().visitCount)
        val favRoute = requireNotNull(footprint.favoriteRoute)
        assertEquals("Isar Valley Loop", favRoute.name)
        assertEquals(2, favRoute.visitCount)
        assertEquals(w2, favRoute.latestWorkoutId)
        assertTrue(footprint.hasRadarData)
        assertEquals(2, footprint.clusters.sumOf { it.workoutCount })
        assertTrue(footprint.maxRadiusKm > 10.0)

        // Photo memories (existing file retained, missing file ignored)
        assertEquals(1, insights.photoMemories.size)
        assertEquals(w2, insights.photoMemories[0].workoutId)
        assertEquals(photo1.absolutePath, insights.photoMemories[0].filePath)

        // 2025 Running filter isolates Pegasus Trail and omits Null-Island footprint & cycling climbs
        val data2025Run = repository.loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.RUNNING)
        val runGear = requireNotNull(data2025Run.personalInsights.gearCompanion)
        assertEquals("Pegasus Trail", runGear.name)
        assertNull(data2025Run.personalInsights.climbsSummary)
        assertNull(data2025Run.personalInsights.geographicFootprint)
        assertEquals(w3, data2025Run.milestones.first().workoutId)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testRaceDateLocalTimezoneAndEmptyStringFallback_underNegativeUtcOffset() = runTest {
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))

            // Standalone New Year's Day date-only RaceResult must remain in 2025 (never shifted to 2024!)
            insertRaceResult(
                workoutId = null,
                bSport = "RUN",
                raceDate = "2025-01-01",
                eventName = "New Year 5K",
                category = RaceDistanceCategory.CAT_5K,
                officialTimeMs = 1_180_000L,
                placeOverall = 1,
                totalFinishers = 150
            )
            // Workout-linked RaceResult with empty race_date = "" must fall back to w.timeStart (2025-06-15)
            val summer10kId = insertWorkout(
                name = "Summer Solstice 10K",
                sport = "RUN",
                timeStart = "2025-06-15 14:00:00",
                distanceM = 10_000.0,
                activeS = 2_450L,
                isRace = true
            )
            insertRaceResult(
                workoutId = summer10kId,
                bSport = "RUN",
                raceDate = "",
                eventName = "Summer Solstice 10K",
                category = RaceDistanceCategory.CAT_10K,
                officialTimeMs = 2_420_000L,
                placeOverall = 3,
                totalFinishers = 300
            )

            val data2025 = repository.loadJourneyData(SportingHorizon.Year(2025), SportingSportFilter.RUNNING)
            val spotlight = requireNotNull(data2025.personalInsights.racesAndEpics)
            assertEquals(2, spotlight.racePrs.size)
            val pr5k = spotlight.racePrs.first { it.preset == RaceDistancePreset.PRESET_5K }
            assertEquals("1 Jan 2025", pr5k.dateFormatted)
            val pr10k = spotlight.racePrs.first { it.preset == RaceDistancePreset.PRESET_10K }
            assertEquals(summer10kId, pr10k.workoutId)
            assertEquals("15 Jun 2025", pr10k.dateFormatted)

            val data2024 = repository.loadJourneyData(SportingHorizon.Year(2024), SportingSportFilter.RUNNING)
            assertNull("2025-01-01 race must never leak into 2024", data2024.personalInsights.racesAndEpics)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarClustering_preservesIsolatedOutlierAmong2500LocalWorkoutsAndNoHomeMedianFallback() {
        // AC1: 2,500 local workouts (<10 km from Munich) + 1 isolated 9,420 km workout in San Francisco
        // plus Null-Island (0.0, 0.0) entries that must be rejected.
        val envelopes = ArrayList<WorkoutSpatialEnvelope>(2_505)
        envelopes.add(
            WorkoutSpatialEnvelope(
                workoutId = 99_999L,
                workoutName = "Golden Gate Ride",
                ascendingM = 620,
                minLat = 37.76,
                minLng = -122.44,
                maxLat = 37.79,
                maxLng = -122.40
            )
        )
        for (i in 1..2_500) {
            val jitterLat = (i % 10) * 0.0005
            val jitterLng = ((i / 10) % 10) * 0.0005
            envelopes.add(
                WorkoutSpatialEnvelope(
                    workoutId = i.toLong(),
                    workoutName = if (i % 3 == 0) "Isar Loop" else "Morning Commute",
                    ascendingM = 120,
                    minLat = 48.130 + jitterLat,
                    minLng = 11.578 + jitterLng,
                    maxLat = 48.140 + jitterLat,
                    maxLng = 11.586 + jitterLng
                )
            )
        }
        envelopes.add(WorkoutSpatialEnvelope(88_888L, "Null Island", 0, 0.0, 0.0, 0.0, 0.0))

        val homeKnownLocations = listOf(
            KnownLocationMeta(
                name = "Home Munich",
                latitude = 48.1351,
                longitude = 11.5820,
                radiusMeters = 300,
                hitCount = 2_500,
                isHome = true
            )
        )

        val homeAnchored = SportingJourneySpatialQueries.buildAdaptiveFootprintClusters(
            envelopes = envelopes,
            knownLocations = homeKnownLocations
        )
        assertTrue(homeAnchored.isHomeAnchor)
        assertEquals("Home Munich", homeAnchored.anchorLabel)
        assertEquals(2_501, homeAnchored.clusters.sumOf { it.workoutCount })
        assertTrue("True max radius must reflect San Francisco (>9,000 km)", homeAnchored.maxRadiusKm > 9_000.0)
        val sfCluster = homeAnchored.clusters.first { it.zone == FootprintDistanceZone.WORLDWIDE }
        assertEquals(1, sfCluster.workoutCount)
        assertEquals("Golden Gate Ride", sfCluster.label)
        assertEquals(99_999L, sfCluster.latestWorkoutId)
        val homeCluster = homeAnchored.clusters.first { it.zone == FootprintDistanceZone.HOME_TURF }
        assertEquals(2_500, homeCluster.workoutCount)
        assertEquals("Morning Commute", homeCluster.label)

        // AC2: Zero isHome locations -> falls back cleanly to outlier-resistant median workout centroid
        val medianFallback = SportingJourneySpatialQueries.buildAdaptiveFootprintClusters(
            envelopes = envelopes,
            knownLocations = emptyList()
        )
        assertTrue(!medianFallback.isHomeAnchor)
        assertNull(medianFallback.anchorLabel)
        assertEquals(2_501, medianFallback.clusters.sumOf { it.workoutCount })
        assertTrue("Median fallback must stay anchored near Munich so SF stays >9,000 km", medianFallback.maxRadiusKm > 9_000.0)
        assertEquals(1, medianFallback.clusters.first { it.zone == FootprintDistanceZone.WORLDWIDE }.workoutCount)

        // AC6: Only Null-Island coordinates -> empty clusters (radar omitted)
        val nullOnly = SportingJourneySpatialQueries.buildAdaptiveFootprintClusters(
            envelopes = listOf(WorkoutSpatialEnvelope(1L, "Indoor", 0, 0.0, 0.0, 0.0, 0.0)),
            knownLocations = homeKnownLocations
        )
        assertTrue(nullOnly.clusters.isEmpty())
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarClustering_capturesExactMemberWorkoutIdsForMultiAndSingleClusters() {
        val homeKnownLocations = listOf(
            KnownLocationMeta(
                name = "Home Munich",
                latitude = 48.1351,
                longitude = 11.5820,
                radiusMeters = 300,
                hitCount = 10,
                isHome = true
            )
        )
        // Ordered newest-first (matching SQLite ORDER BY time_start DESC)
        val envelopes = listOf(
            WorkoutSpatialEnvelope(501L, "Sella Ronda Epic", 2_100, 46.50, 11.82, 46.56, 11.88),
            WorkoutSpatialEnvelope(402L, "Sella Ronda Epic", 2_050, 46.51, 11.83, 46.55, 11.87),
            WorkoutSpatialEnvelope(303L, "Dolomites Loop", 1_900, 46.49, 11.81, 46.54, 11.86),
            WorkoutSpatialEnvelope(999L, "Marin Headlands Solo", 620, 37.76, -122.44, 37.79, -122.40)
        )

        val result = SportingJourneySpatialQueries.buildAdaptiveFootprintClusters(
            envelopes = envelopes,
            knownLocations = homeKnownLocations
        )

        val soloCluster = result.clusters.first { it.zone == FootprintDistanceZone.WORLDWIDE }
        assertEquals(1, soloCluster.workoutCount)
        assertTrue(!soloCluster.isMultiWorkout)
        assertEquals(999L, soloCluster.latestWorkoutId)
        assertEquals(listOf(999L), soloCluster.workoutIds)

        val travelCluster = result.clusters.first { it.zone == FootprintDistanceZone.TRAVEL }
        assertEquals(3, travelCluster.workoutCount)
        assertTrue(travelCluster.isMultiWorkout)
        assertEquals("Sella Ronda Epic", travelCluster.label)
        assertEquals(501L, travelCluster.latestWorkoutId)
        assertEquals(listOf(501L, 402L, 303L), travelCluster.workoutIds)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadarClustering_groupsByLieblingsstreckenAndIsolatesUnlinkedAndOrphanedWorkouts() {
        val homeKnownLocations = listOf(
            KnownLocationMeta(
                name = "Home Munich",
                latitude = 48.1351,
                longitude = 11.5820,
                radiusMeters = 300,
                hitCount = 100,
                isHome = true
            )
        )
        val routeCatalog = mapOf(
            10L to ClusterMeta(id = 10L, name = "#bike2work direkt", refDistanceMeters = 9_600.0),
            20L to ClusterMeta(id = 20L, name = "Isarrunde Classic", refDistanceMeters = 32_000.0),
            30L to ClusterMeta(id = 30L, name = "Starnberger See Loop", refDistanceMeters = 58_000.0),
            40L to ClusterMeta(id = 40L, name = "   ", refDistanceMeters = 5_000.0) // blank name -> treated as unlinked
        )
        // Ordered newest-first (matching ORDER BY time_start DESC)
        val envelopes = listOf(
            // Two distinct Lieblingsstrecken sharing nearly identical Home Turf centroids (< 0.3 km apart)
            WorkoutSpatialEnvelope(101L, "Rainy Commute", 80, 48.135, 11.580, 48.145, 11.590, clusterId = 10L),
            WorkoutSpatialEnvelope(102L, "Morning Ride", 75, 48.136, 11.581, 48.146, 11.591, clusterId = 10L),
            WorkoutSpatialEnvelope(201L, "Evening Spin", 210, 48.135, 11.580, 48.145, 11.590, clusterId = 20L),
            WorkoutSpatialEnvelope(202L, "Sunny Isar", 205, 48.134, 11.579, 48.144, 11.589, clusterId = 20L),
            // Co-located unlinked + orphaned cluster + blank-name cluster workouts at the exact same Home Turf coords
            WorkoutSpatialEnvelope(301L, "Gravel Explore", 90, 48.135, 11.580, 48.145, 11.590, clusterId = -1L),
            WorkoutSpatialEnvelope(302L, "Gravel Explore", 95, 48.136, 11.581, 48.144, 11.589, clusterId = 999L),
            WorkoutSpatialEnvelope(303L, "City Errand", 20, 48.135, 11.580, 48.145, 11.590, clusterId = 40L),
            // Single Lieblingsstrecke straddling the 10 km HOME_TURF/REGION boundary (~8.5 km and ~13.5 km South)
            WorkoutSpatialEnvelope(401L, "Lake Fast", 380, 48.055, 11.578, 48.062, 11.586, clusterId = 30L),
            WorkoutSpatialEnvelope(402L, "Lake Easy", 360, 48.010, 11.578, 48.018, 11.586, clusterId = 30L),
            // Distant unlinked outlier (~9,420 km away)
            WorkoutSpatialEnvelope(901L, "Marin Headlands Solo", 620, 37.76, -122.44, 37.79, -122.40, clusterId = -1L)
        )

        val result = SportingJourneySpatialQueries.buildAdaptiveFootprintClusters(
            envelopes = envelopes,
            knownLocations = homeKnownLocations,
            clusterLookup = { id -> routeCatalog[id] }
        )

        assertEquals("Every valid workout must be accounted for", 10, result.clusters.sumOf { it.workoutCount })
        assertTrue("True max radius must include SF outlier", result.maxRadiusKm > 9_000.0)

        val routeBubbles = result.clusters.filter { it.isRouteCluster }
        val unlinkedBubbles = result.clusters.filter { !it.isRouteCluster }
        assertEquals("3 distinct valid Lieblingsstrecken must remain separate bubbles", 3, routeBubbles.size)
        assertEquals("Unlinked local + SF outlier must form 2 separate unlinked bubbles", 2, unlinkedBubbles.size)

        val bike2work = routeBubbles.first { it.routeClusterId == 10L }
        assertEquals("#bike2work direkt", bike2work.label)
        assertEquals(2, bike2work.workoutCount)
        assertEquals(listOf(101L, 102L), bike2work.workoutIds)
        assertEquals(FootprintClusterSource.ROUTE_CLUSTER, bike2work.source)

        val isarrunde = routeBubbles.first { it.routeClusterId == 20L }
        assertEquals("Isarrunde Classic", isarrunde.label)
        assertEquals(2, isarrunde.workoutCount)
        assertEquals(listOf(201L, 202L), isarrunde.workoutIds)

        val starnberg = routeBubbles.first { it.routeClusterId == 30L }
        assertEquals("Starnberger See Loop", starnberg.label)
        assertEquals("Zone-boundary-spanning Lieblingsstrecke must not split", 2, starnberg.workoutCount)
        assertEquals(listOf(401L, 402L), starnberg.workoutIds)

        val unlinkedLocal = unlinkedBubbles.first { it.zone == FootprintDistanceZone.HOME_TURF }
        assertNull(unlinkedLocal.routeClusterId)
        assertEquals(FootprintClusterSource.UNLINKED, unlinkedLocal.source)
        assertEquals(3, unlinkedLocal.workoutCount)
        assertEquals("Gravel Explore", unlinkedLocal.label)
        assertEquals(listOf(301L, 302L, 303L), unlinkedLocal.workoutIds)

        val unlinkedWorld = unlinkedBubbles.first { it.zone == FootprintDistanceZone.WORLDWIDE }
        assertNull(unlinkedWorld.routeClusterId)
        assertEquals(1, unlinkedWorld.workoutCount)
        assertEquals(listOf(901L), unlinkedWorld.workoutIds)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testBuildGeographicFootprint_readsClusterIdFromSqlAndSeparatesRoutesFromUnlinked() = runTest {
        val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        val commuteClusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "#bike2work",
                probableSportId = 1L,
                startLat = 48.135,
                startLng = 11.582,
                endLat = 48.145,
                endLng = 11.590,
                maxDispLat = 48.145,
                maxDispLng = 11.590,
                refDistance = 9_600.0,
                hitCount = 2,
                bSportType = BSportType.BIKE
            )
        )
        val loopClusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "Isar Evening Loop",
                probableSportId = 1L,
                startLat = 48.135,
                startLng = 11.582,
                endLat = 48.135,
                endLng = 11.582,
                maxDispLat = 48.145,
                maxDispLng = 11.590,
                refDistance = 24_000.0,
                hitCount = 1,
                bSportType = BSportType.BIKE
            )
        )
        KnownLocationsDatabaseManager.getInstance(context).addNewLocation(
            "Home Munich",
            520,
            300,
            48.1351,
            11.5820,
            ExtremaType.START
        )

        val wRoute1 = insertWorkout(
            name = "Commute Mon",
            sport = BSportType.BIKE.name,
            timeStart = "2026-06-10 08:00:00",
            distanceM = 9_600.0,
            activeS = 1_500L,
            clusterId = commuteClusterId,
            bounds = listOf(48.135, 11.580, 48.145, 11.590)
        )
        val wRoute2 = insertWorkout(
            name = "Commute Tue",
            sport = BSportType.BIKE.name,
            timeStart = "2026-06-11 08:00:00",
            distanceM = 9_650.0,
            activeS = 1_480L,
            clusterId = commuteClusterId,
            bounds = listOf(48.135, 11.580, 48.145, 11.590)
        )
        val wLoop = insertWorkout(
            name = "Evening Spin",
            sport = BSportType.BIKE.name,
            timeStart = "2026-06-11 18:00:00",
            distanceM = 24_000.0,
            activeS = 3_600L,
            clusterId = loopClusterId,
            bounds = listOf(48.135, 11.580, 48.145, 11.590)
        )
        val wUnlinked = insertWorkout(
            name = "Exploratory Loop",
            sport = BSportType.BIKE.name,
            timeStart = "2026-06-12 09:00:00",
            distanceM = 12_000.0,
            activeS = 2_100L,
            clusterId = -1L,
            bounds = listOf(48.135, 11.580, 48.145, 11.590)
        )

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val footprint = requireNotNull(data.personalInsights.geographicFootprint)

        assertEquals(2, footprint.routeClusterCount)
        assertEquals(3, footprint.routeClusterWorkoutCount)
        assertEquals(1, footprint.unlinkedClusterCount)
        assertEquals(1, footprint.unlinkedWorkoutCount)

        val commuteBubble = footprint.clusters.first { it.routeClusterId == commuteClusterId }
        assertEquals("#bike2work", commuteBubble.label)
        assertEquals(listOf(wRoute2, wRoute1), commuteBubble.workoutIds)

        val loopBubble = footprint.clusters.first { it.routeClusterId == loopClusterId }
        assertEquals("Isar Evening Loop", loopBubble.label)
        assertEquals(listOf(wLoop), loopBubble.workoutIds)

        val unlinkedBubble = footprint.clusters.first { !it.isRouteCluster }
        assertEquals("Exploratory Loop", unlinkedBubble.label)
        assertEquals(listOf(wUnlinked), unlinkedBubble.workoutIds)
    }

    private fun insertWorkout(
        name: String,
        sport: String,
        timeStart: String,
        distanceM: Double,
        activeS: Long,
        elevationM: Int = 0,
        equipmentId: Long? = null,
        commute: Boolean = false,
        clusterId: Long = -1L,
        isRace: Boolean = false,
        isEpic: Boolean = false,
        description: String? = null,
        bounds: List<Double>? = null
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.B_SPORT, sport)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeS)
            put(WorkoutSummaries.ASCENDING, elevationM)
            put(WorkoutSummaries.COMMUTE, if (commute) 1 else 0)
            put(WorkoutSummaries.CLUSTER_ID, clusterId)
            put(WorkoutSummaries.RACE, if (isRace) 1 else 0)
            put(WorkoutSummaries.EPIC, if (isEpic) 1 else 0)
            put(WorkoutSummaries.FINISHED, 1)
            if (equipmentId != null) put(WorkoutSummaries.EQUIPMENT_ID, equipmentId)
            if (description != null) put(WorkoutSummaries.DESCRIPTION, description)
            if (bounds != null) {
                put(WorkoutSummaries.BOUND_MIN_LAT, bounds[0])
                put(WorkoutSummaries.BOUND_MIN_LNG, bounds[1])
                put(WorkoutSummaries.BOUND_MAX_LAT, bounds[2])
                put(WorkoutSummaries.BOUND_MAX_LNG, bounds[3])
            }
        }
        return dbManager.database.insert(WorkoutSummaries.TABLE, null, cv)
    }

    private fun insertEquipment(db: android.database.sqlite.SQLiteDatabase, name: String, sportType: String): Long {
        val cv = ContentValues().apply {
            put(EquipmentDbHelper.NAME, name)
            put(EquipmentDbHelper.SPORT_TYPE, sportType)
            put(EquipmentDbHelper.FRAME_TYPE, EquipmentDbHelper.ROAD)
            put(EquipmentDbHelper.RETIRED, 0)
        }
        return db.insert(EquipmentDbHelper.EQUIPMENT, null, cv)
    }

    private fun insertRaceResult(
        workoutId: Long?,
        bSport: String,
        raceDate: String,
        eventName: String,
        category: String,
        officialTimeMs: Long,
        placeOverall: Int? = null,
        totalFinishers: Int? = null,
        placeAgeGroup: Int? = null,
        totalAgeGroupFinishers: Int? = null
    ) {
        val cv = ContentValues().apply {
            if (workoutId != null) put(RaceResultsSchema.WORKOUT_ID, workoutId)
            put(RaceResultsSchema.B_SPORT, bSport)
            put(RaceResultsSchema.RACE_DATE, raceDate)
            put(RaceResultsSchema.EVENT_NAME, eventName)
            put(RaceResultsSchema.DISTANCE_CATEGORY, category)
            put(RaceResultsSchema.OFFICIAL_TIME_MS, officialTimeMs)
            if (placeOverall != null) put(RaceResultsSchema.PLACE_OVERALL, placeOverall)
            if (totalFinishers != null) put(RaceResultsSchema.TOTAL_FINISHERS, totalFinishers)
            if (placeAgeGroup != null) put(RaceResultsSchema.PLACE_AGE_GROUP, placeAgeGroup)
            if (totalAgeGroupFinishers != null) {
                put(RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS, totalAgeGroupFinishers)
            }
        }
        dbManager.database.insert(RaceResultsSchema.TABLE, null, cv)
    }

    private fun insertTempExtrema(workoutId: Long, extremaType: ExtremaType, celsius: Double) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, SensorType.TEMPERATURE.name)
            put(WorkoutSummaries.EXTREMA_TYPE, extremaType.name)
            put(WorkoutSummaries.VALUE, celsius)
        }
        dbManager.database.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv)
    }

    private fun insertPhoto(workoutId: Long, filePath: String, takenAtMs: Long) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.PHOTO_FILE_PATH, filePath)
            put(WorkoutSummaries.PHOTO_TAKEN_AT_MS, takenAtMs)
        }
        dbManager.database.insert(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, null, cv)
    }

    private fun createTempPhotoFile(name: String): File {
        val file = File(context.cacheDir, name)
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        tempFiles.add(file)
        return file
    }
}
