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

package com.atrainingtracker.trainingtracker.exporter.writer

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.garmin.fit.Sport
import com.garmin.fit.SubSport
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM unit tests for [ExportSportMapper] verifying canonical Golden Cheetah `Sport`/`SubSport`
 * tags and Garmin FIT `Sport`/`SubSport` enums (`REQ-DAT-027`, `REQ-DAT-018`, `ATT-10079`).
 */
class ExportSportMapperTest {

    @Test
    fun builtInBikeMtbGravel_emitCanonicalGcAndFitMappings() {
        val bikeGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.BIKE, "bike", "Ride", "Biking", "Bike", false, false
        )
        assertEquals("Bike", bikeGc.sport)
        assertNull(bikeGc.subSport)
        val bikeFit = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "bike", "Ride", "Biking", "Bike", false, false
        )
        assertEquals(Sport.CYCLING, bikeFit.sport)
        assertEquals(SubSport.GENERIC, bikeFit.subSport)

        val mtbGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.BIKE, "mtb", "MountainBikeRide", "Biking", "MTB", false, false
        )
        assertEquals("Bike", mtbGc.sport)
        assertEquals("Mountain", mtbGc.subSport)
        val mtbFit = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "mtb", "MountainBikeRide", "Biking", "MTB", false, false
        )
        assertEquals(Sport.CYCLING, mtbFit.sport)
        assertEquals(SubSport.MOUNTAIN, mtbFit.subSport)

        val gravelGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", false, false
        )
        assertEquals("Bike", gravelGc.sport)
        assertEquals("Gravel Cycling", gravelGc.subSport)
        val gravelFit = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", false, false
        )
        assertEquals(Sport.CYCLING, gravelFit.sport)
        assertEquals(SubSport.GRAVEL_CYCLING, gravelFit.subSport)
    }

    @Test
    fun builtInRunWalkHike_emitCanonicalGcAndFitMappings() {
        val runGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "run", "Run", "Running", "Run", false, false
        )
        assertEquals("Run", runGc.sport)
        assertNull(runGc.subSport)
        val runFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "run", "Run", "Running", "Run", false, false
        )
        assertEquals(Sport.RUNNING, runFit.sport)
        assertEquals(SubSport.GENERIC, runFit.subSport)

        val walkGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "walk", "Walk", "Walking", "Walk", false, false
        )
        assertEquals("Walk", walkGc.sport)
        assertNull(walkGc.subSport)
        val walkFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "walk", "Walk", "Walking", "Walk", false, false
        )
        assertEquals(Sport.WALKING, walkFit.sport)
        assertEquals(SubSport.GENERIC, walkFit.subSport)

        val hikeGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "hike", "Hike", "Walking", "Hike", false, false
        )
        assertEquals("Walk", hikeGc.sport)
        assertEquals("Hiking", hikeGc.subSport)
        val hikeFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "hike", "Hike", "Walking", "Hike", false, false
        )
        assertEquals(Sport.HIKING, hikeFit.sport)
        assertEquals(SubSport.GENERIC, hikeFit.subSport)
    }

    @Test
    fun indoorPrecedence_andSwimmingPoolMapping_areConsistent() {
        val indoorGravelGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", true, false
        )
        assertEquals("Bike", indoorGravelGc.sport)
        assertEquals("Indoor Cycling", indoorGravelGc.subSport)
        val indoorGravelFit = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", true, false
        )
        assertEquals(Sport.CYCLING, indoorGravelFit.sport)
        assertEquals(SubSport.INDOOR_CYCLING, indoorGravelFit.subSport)

        val indoorRunGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "run", "Run", "Running", "Run", true, false
        )
        assertEquals("Run", indoorRunGc.sport)
        assertEquals("Treadmill", indoorRunGc.subSport)
        val indoorRunFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "run", "Run", "Running", "Run", true, false
        )
        assertEquals(Sport.RUNNING, indoorRunFit.sport)
        assertEquals(SubSport.TREADMILL, indoorRunFit.subSport)

        val indoorWalkGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "walk", "Walk", "Walking", "Walk", true, false
        )
        assertEquals("Walk", indoorWalkGc.sport)
        assertEquals("Indoor Walking", indoorWalkGc.subSport)
        val indoorWalkFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "walk", "Walk", "Walking", "Walk", true, false
        )
        assertEquals(Sport.WALKING, indoorWalkFit.sport)
        assertEquals(SubSport.INDOOR_WALKING, indoorWalkFit.subSport)

        val openWaterSwimGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.UNKNOWN, "swim", "Swim", "Other", "Swimming", false, false
        )
        assertEquals("Swim", openWaterSwimGc.sport)
        assertNull(openWaterSwimGc.subSport)
        val poolSwimGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.UNKNOWN, "swim", "Swim", "Other", "Swimming", false, true
        )
        assertEquals("Swim", poolSwimGc.sport)
        assertEquals("Lap Swimming", poolSwimGc.subSport)
    }

    @Test
    fun caseInsensitiveTrimmedMetadata_andUiTokenFallback_andCustomOtherSafety() {
        val mixedCaseGravel = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "  GRAVEL  ", null, null, null, false, false
        )
        assertEquals(Sport.CYCLING, mixedCaseGravel.sport)
        assertEquals(SubSport.GRAVEL_CYCLING, mixedCaseGravel.subSport)

        val localizedHikeViaStrava = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "walk", "Hike", "Walking", "Bergwanderung", false, false
        )
        assertEquals("Walk", localizedHikeViaStrava.sport)
        assertEquals("Hiking", localizedHikeViaStrava.subSport)

        // Mountain Hike under RUN must resolve to Hike, never Mountain Bike
        val mountainHikeFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "", null, "Walking", "Mountain Hike", false, false
        )
        assertEquals(Sport.HIKING, mountainHikeFit.sport)
        assertEquals(SubSport.GENERIC, mountainHikeFit.subSport)

        // Custom unknown sport preserves non-blank gcName verbatim; blank OTHER emits ""
        val customGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.UNKNOWN, " Rowing ", null, "Other", "Rowing", false, false
        )
        assertEquals("Rowing", customGc.sport)
        assertNull(customGc.subSport)

        val otherGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.UNKNOWN, "", null, "Other", "Other", false, false
        )
        assertEquals("", otherGc.sport)
        assertNull(otherGc.subSport)

        val allNullFit = ExportSportMapper.resolveFitSport(
            null, null, null, null, null, false, false
        )
        assertEquals(Sport.GENERIC, allNullFit.sport)
        assertEquals(SubSport.GENERIC, allNullFit.subSport)
    }

    @Test
    fun nineLocaleAliases_andCompoundTokens_routeDeterministically() {
        data class LocaleCase(
            val label: String,
            val bSport: BSportType,
            val gcName: String?,
            val stravaName: String?,
            val tcxName: String?,
            val uiName: String?,
            val expectedGcSport: String,
            val expectedGcSubSport: String?,
            val expectedFitSport: Sport,
            val expectedFitSubSport: SubSport
        )

        val cases = listOf(
            // Non-English Walks under BSportType.RUN must NOT collapse to Run
            LocaleCase("de_walk_gehen", BSportType.RUN, "Gehen", null, "Gehen", "Spaziergang", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("fr_walk_marche", BSportType.RUN, "marche", null, "Marche", "marche", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("it_walk_camminata", BSportType.RUN, "camminata", null, "Camminata", "camminata", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("es_walk_caminar", BSportType.RUN, "caminar", null, "Caminar", "caminar", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("pt_walk_caminhar", BSportType.RUN, "caminhar", "Walk", "Caminhada", "caminhar", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("pl_walk_spacer", BSportType.RUN, "spacer", null, "Chodzenie", "spacer", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("nl_walk_wandelen", BSportType.RUN, "wandelen", null, "Wandelen", "wandelen", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            LocaleCase("ja_walk", BSportType.RUN, "ウォーク", null, "ウォーキング", "ウォーク", "Walk", null, Sport.WALKING, SubSport.GENERIC),
            // Localized Hikes
            LocaleCase("de_hike_wandern", BSportType.RUN, "wandern", null, "Gehen", "Wandern", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("fr_hike_randonnee", BSportType.RUN, null, null, "Marche", "Randonnée", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("es_hike_senderismo", BSportType.RUN, null, null, "Caminar", "Senderismo", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("it_hike_escursionismo", BSportType.RUN, null, null, "Camminata", "Escursionismo", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("pt_hike_caminhada", BSportType.RUN, "caminhada", null, "Other", "Caminhada", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("pt_hike_trilha", BSportType.RUN, null, null, "Caminhada", "Trilha", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("pl_hike_wedrowka", BSportType.RUN, null, null, "Chodzenie", "Wędrówka", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            LocaleCase("nl_hike_hiken", BSportType.RUN, null, null, "Wandelen", "Hiken", "Walk", "Hiking", Sport.HIKING, SubSport.GENERIC),
            // Localized MTB & Gravel (including VTT, BTT, gravelbike)
            LocaleCase("fr_mtb_vtt", BSportType.BIKE, "vtt", null, "Vélo", "VTT", "Bike", "Mountain", Sport.CYCLING, SubSport.MOUNTAIN),
            LocaleCase("pt_mtb_btt", BSportType.BIKE, "btt", null, "Ciclismo", "BTT", "Bike", "Mountain", Sport.CYCLING, SubSport.MOUNTAIN),
            LocaleCase("ja_mtb", BSportType.BIKE, null, null, "サイクリング", "マウンテンバイク", "Bike", "Mountain", Sport.CYCLING, SubSport.MOUNTAIN),
            LocaleCase("de_gravelbike", BSportType.BIKE, "bike", null, "Radfahren", "Gravelbike", "Bike", "Gravel Cycling", Sport.CYCLING, SubSport.GRAVEL_CYCLING),
            LocaleCase("nl_gravelrit", BSportType.BIKE, null, null, "Fietsen", "Gravelrit", "Bike", "Gravel Cycling", Sport.CYCLING, SubSport.GRAVEL_CYCLING),
            // Localized generic Bike & Run & Swim
            LocaleCase("de_bike_radfahren", BSportType.UNKNOWN, "Radfahren", null, "Radfahren", "Radfahren", "Bike", null, Sport.CYCLING, SubSport.GENERIC),
            LocaleCase("fr_bike_velo", BSportType.UNKNOWN, "vélo", null, "Vélo", "vélo", "Bike", null, Sport.CYCLING, SubSport.GENERIC),
            LocaleCase("pl_bike_rower", BSportType.UNKNOWN, "rower", null, "Kolarstwo", "rower", "Bike", null, Sport.CYCLING, SubSport.GENERIC),
            LocaleCase("nl_bike_fietsen", BSportType.UNKNOWN, "fietsen", null, "Fietsen", "fietsen", "Bike", null, Sport.CYCLING, SubSport.GENERIC),
            LocaleCase("es_bike_bici", BSportType.UNKNOWN, "bici", null, "Ciclismo", "bici", "Bike", null, Sport.CYCLING, SubSport.GENERIC),
            LocaleCase("de_run_laufen", BSportType.RUN, "Laufen", null, "Laufen", "Laufen", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("fr_run_course", BSportType.RUN, "course", null, "Course", "course", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("it_run_corsa", BSportType.RUN, "corsa", null, "Corsa", "corsa", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("pt_run_correr", BSportType.RUN, "correr", null, "Corrida", "correr", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("pl_run_bieg", BSportType.RUN, "bieg", null, "Bieganie", "bieg", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("nl_run_hardlopen", BSportType.RUN, "hardlopen", null, "Hardlopen", "hardlopen", "Run", null, Sport.RUNNING, SubSport.GENERIC),
            LocaleCase("fr_swim_natation", BSportType.UNKNOWN, "natation", null, "Other", "Natation", "Swim", null, Sport.SWIMMING, SubSport.GENERIC)
        )

        cases.forEach { tc ->
            val gc = ExportSportMapper.resolveGoldenCheetahTags(
                tc.bSport, tc.gcName, tc.stravaName, tc.tcxName, tc.uiName, false, false
            )
            assertEquals("${tc.label}: GC Sport mismatch", tc.expectedGcSport, gc.sport)
            assertEquals("${tc.label}: GC SubSport mismatch", tc.expectedGcSubSport, gc.subSport)

            val fit = ExportSportMapper.resolveFitSport(
                tc.bSport, tc.gcName, tc.stravaName, tc.tcxName, tc.uiName, false, false
            )
            assertEquals("${tc.label}: FIT Sport mismatch", tc.expectedFitSport, fit.sport)
            assertEquals("${tc.label}: FIT SubSport mismatch", tc.expectedFitSubSport, fit.subSport)
        }
    }

    @Test
    fun virtualRideAndVirtualRun_inferIndoorPrecedence_withoutTrainerFlagOrIndoorKeyword() {
        val vRideGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.BIKE, "bike", "VirtualRide", "Biking", "Zwift", false, false
        )
        assertEquals("Bike", vRideGc.sport)
        assertEquals("Indoor Cycling", vRideGc.subSport)

        val vRideFit = ExportSportMapper.resolveFitSport(
            BSportType.BIKE, "bike", "VirtualRide", "Biking", "Zwift", false, false
        )
        assertEquals(Sport.CYCLING, vRideFit.sport)
        assertEquals(SubSport.INDOOR_CYCLING, vRideFit.subSport)

        val vRunGc = ExportSportMapper.resolveGoldenCheetahTags(
            BSportType.RUN, "run", "VirtualRun", "Running", "Zwift", false, false
        )
        assertEquals("Run", vRunGc.sport)
        assertEquals("Treadmill", vRunGc.subSport)

        val vRunFit = ExportSportMapper.resolveFitSport(
            BSportType.RUN, "run", "VirtualRun", "Running", "Zwift", false, false
        )
        assertEquals(Sport.RUNNING, vRunFit.sport)
        assertEquals(SubSport.TREADMILL, vRunFit.subSport)

        // Verify SportTypesRepository-backed readSportContext path as well
        val mockContext = mockk<Context>(relaxed = true)
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockRepo.getBSportType(42L) } returns BSportType.BIKE
        every { mockRepo.getGcName(42L) } returns "bike"
        every { mockRepo.getStravaName(42L) } returns "VirtualRide"
        every { mockRepo.getTcxName(42L) } returns "Biking"
        every { mockRepo.getUIName(42L) } returns "Zwift"
        every { mockRepo.isIndoorSportType(42L) } returns false

        val repoRideGc = ExportSportMapper.resolveGoldenCheetahTags(mockContext, mockRepo, 42L, false)
        assertEquals("Bike", repoRideGc.sport)
        assertEquals("Indoor Cycling", repoRideGc.subSport)

        val repoRideFit = ExportSportMapper.resolveFitSport(mockContext, mockRepo, 42L, false)
        assertEquals(Sport.CYCLING, repoRideFit.sport)
        assertEquals(SubSport.INDOOR_CYCLING, repoRideFit.subSport)

        every { mockRepo.getBSportType(43L) } returns BSportType.RUN
        every { mockRepo.getGcName(43L) } returns "run"
        every { mockRepo.getStravaName(43L) } returns "virtualrun"
        every { mockRepo.getTcxName(43L) } returns "Running"
        every { mockRepo.getUIName(43L) } returns "Zwift"
        every { mockRepo.isIndoorSportType(43L) } returns false

        val repoRunGc = ExportSportMapper.resolveGoldenCheetahTags(mockContext, mockRepo, 43L, false)
        assertEquals("Run", repoRunGc.sport)
        assertEquals("Treadmill", repoRunGc.subSport)

        val repoRunFit = ExportSportMapper.resolveFitSport(mockContext, mockRepo, 43L, false)
        assertEquals(Sport.RUNNING, repoRunFit.sport)
        assertEquals(SubSport.TREADMILL, repoRunFit.subSport)
    }

    @Test
    @Tst("TST-SET-144.2")
    fun configuredGcSubSport_overridesOutdoorAndRespectsIndoorSessionPrecedence_andBlankFallback() {
        // Tier 2: Explicit configured gcSubSport overrides outdoor inference across all sport types
        assertEquals(
            GoldenCheetahSportTags("Bike", "Road"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "bike", "Ride", "Biking", "Bike", false, false, "  Road  ")
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Cross Country"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "mtb", "MountainBikeRide", "Biking", "MTB", false, false, "Cross Country")
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Cyclocross"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", false, false, "Cyclocross")
        )
        assertEquals(
            GoldenCheetahSportTags("Run", "Trail"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "run", "Run", "Running", "Run", false, false, "Trail")
        )
        assertEquals(
            GoldenCheetahSportTags("Walk", "Nordic Walking"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "walk", "Walk", "Walking", "Walk", false, false, "Nordic Walking")
        )
        assertEquals(
            GoldenCheetahSportTags("Walk", "Mountaineering"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "hike", "Hike", "Walking", "Hike", false, false, "Mountaineering")
        )
        assertEquals(
            GoldenCheetahSportTags("Swim", "Open Water"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "swim", "Swim", "Other", "Swimming", false, true, "Open Water")
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Virtual Activity"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "bike", "VirtualRide", "Biking", "Zwift", false, false, "Virtual Activity", isIndoorSportType = true)
        )
        assertEquals(
            GoldenCheetahSportTags("Rowing", "Indoor Rowing"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "Rowing", null, "Other", "Rowing", false, false, "Indoor Rowing")
        )
        assertEquals(
            GoldenCheetahSportTags("", "Indoor Rowing"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "", null, "Other", "Other", false, false, "Indoor Rowing")
        )

        // Tier 1: Workout-level indoorTrainerSession wins on indoor-capable disciplines, while Hike/OTHER honor override
        assertEquals(
            GoldenCheetahSportTags("Bike", "Indoor Cycling"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", true, false, "Gravel Cycling")
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Indoor Cycling"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "mtb", "MountainBikeRide", "Biking", "MTB", true, false, "Mountain")
        )
        assertEquals(
            GoldenCheetahSportTags("Run", "Treadmill"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "run", "Run", "Running", "Run", true, false, "Trail")
        )
        assertEquals(
            GoldenCheetahSportTags("Walk", "Indoor Walking"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "walk", "Walk", "Walking", "Walk", true, false, "Nordic Walking")
        )
        assertEquals(
            GoldenCheetahSportTags("Swim", "Lap Swimming"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "swim", "Swim", "Other", "Swimming", true, false, "Open Water")
        )
        assertEquals(
            GoldenCheetahSportTags("Walk", "Mountaineering"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.RUN, "hike", "Hike", "Walking", "Hike", true, false, "Mountaineering")
        )
        assertEquals(
            GoldenCheetahSportTags("", "Indoor Rowing"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "", null, "Other", "Other", true, false, "Indoor Rowing")
        )

        // Tier 3: Blank/whitespace configuredGcSubSport falls back to ATT-10079 canonical defaults
        assertEquals(
            GoldenCheetahSportTags("Bike", "Gravel Cycling"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel", false, false, "   ")
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Indoor Cycling"),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.BIKE, "bike", "Ride", "Biking", "Spinning", false, false, "", isIndoorSportType = true)
        )
        assertEquals(
            GoldenCheetahSportTags("", null),
            ExportSportMapper.resolveGoldenCheetahTags(BSportType.UNKNOWN, "", null, "Other", "Other", false, false, "")
        )

        // Repository-backed path reads getGcSubSport
        val mockContext = mockk<Context>(relaxed = true)
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockRepo.getBSportType(99L) } returns BSportType.BIKE
        every { mockRepo.getGcName(99L) } returns "bike"
        every { mockRepo.getGcSubSport(99L) } returns "Road"
        every { mockRepo.getStravaName(99L) } returns "Ride"
        every { mockRepo.getTcxName(99L) } returns "Biking"
        every { mockRepo.getUIName(99L) } returns "Bike"
        every { mockRepo.isIndoorSportType(99L) } returns false
        assertEquals(
            GoldenCheetahSportTags("Bike", "Road"),
            ExportSportMapper.resolveGoldenCheetahTags(mockContext, mockRepo, 99L, false)
        )
        assertEquals(
            GoldenCheetahSportTags("Bike", "Indoor Cycling"),
            ExportSportMapper.resolveGoldenCheetahTags(mockContext, mockRepo, 99L, true)
        )

        // Recommended presets ordering & uniqueness
        val bikePresets = ExportSportMapper.recommendedGcSubSportsFor(BSportType.BIKE, "bike", "Ride", "Biking", "Bike")
        assertEquals("Road", bikePresets.first())
        assertEquals(bikePresets.size, bikePresets.toSet().size)
        val runPresets = ExportSportMapper.recommendedGcSubSportsFor(BSportType.RUN, "run", "Run", "Running", "Run")
        assertEquals("Trail", runPresets.first())
        val swimPresets = ExportSportMapper.recommendedGcSubSportsFor(BSportType.UNKNOWN, "swim", "Swim", "Other", "Swim")
        assertEquals("Lap Swimming", swimPresets.first())
    }
}
