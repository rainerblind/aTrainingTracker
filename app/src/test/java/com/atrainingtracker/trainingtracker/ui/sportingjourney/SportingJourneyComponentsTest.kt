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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Star
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit verification for Trophy Gallery 2-column grid geometry, exhaustive typed icon mapping,
 * and conditional gem gating (`REQ-SPT-005.2`, `REQ-SPT-005.3`, `REQ-SPT-005.4`, `TST-SPT-006.2`, `TST-SPT-008`).
 */
class SportingJourneyComponentsTest {

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_evenCountTwoColumns() {
        val badges = (1..8).map {
            SportingAchievement("id_$it", "", "Badge $it", "Sub $it", true, "Story $it", "Text $it")
        }

        assertEquals(2, TROPHY_GRID_COLUMNS)
        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(4, chunks.size)
        chunks.forEach { row ->
            assertEquals(2, row.size)
            assertEquals(0, TROPHY_GRID_COLUMNS - row.size)
        }
    }

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_oddFinalRowPadsWithOneSpacer() {
        val badges = (1..5).map {
            SportingAchievement("id_$it", "", "Badge $it", "Sub $it", true, "Story $it", "Text $it")
        }

        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(3, chunks.size)
        assertEquals(2, chunks[0].size)
        assertEquals(2, chunks[1].size)
        assertEquals(1, chunks[2].size)
        assertEquals(1, TROPHY_GRID_COLUMNS - chunks[2].size)
    }

    @Tst("TST-SPT-006", "TST-SPT-008")
    @Test
    fun testAchievementGridChunking_singleItemPadsWithOneSpacer() {
        val badges = listOf(
            SportingAchievement("single", "", "Solo", "Sub", true, "Story", "Text")
        )

        val chunks = badges.chunked(TROPHY_GRID_COLUMNS)
        assertEquals(1, chunks.size)
        assertEquals(1, chunks[0].size)
        assertEquals(1, TROPHY_GRID_COLUMNS - chunks[0].size)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testBadgeTypeIconMapping_exhaustiveDistinctAndZeroFallbackStars() {
        val resolvedIcons = SportingBadgeType.entries.map { badgeType ->
            val icon = resolveBadgeIcon(badgeType)
            assertNotEquals(
                "Badge $badgeType must use a dedicated icon, never generic fallback Star",
                Icons.Default.Star,
                icon
            )
            icon
        }
        assertEquals(
            "Every SportingBadgeType must resolve to a distinct Material vector icon",
            SportingBadgeType.entries.size,
            resolvedIcons.toSet().size
        )

        // Verify legacy string-ID bug fixes map cleanly to their dedicated icons
        assertEquals(SportingBadgeType.HUMAN_POWER_PLANT, SportingBadgeType.fromId("human_power_plant"))
        assertEquals(SportingBadgeType.HUMAN_POWER_PLANT, SportingBadgeType.fromId("human_powerplant"))
        assertEquals(Icons.Default.Bolt, resolveBadgeIcon(SportingBadgeType.HUMAN_POWER_PLANT))

        assertEquals(SportingBadgeType.HALF_WAY_WORLD, SportingBadgeType.fromId("half_way_world"))
        assertEquals(SportingBadgeType.HALF_WAY_WORLD, SportingBadgeType.fromId("halfway_world"))
        assertEquals(Icons.Default.Public, resolveBadgeIcon(SportingBadgeType.HALF_WAY_WORLD))
    }

    @Tst("TST-SPT-006")
    @Test
    fun testConditionalGemGating_suppressesCranksAndPowerWhenUnavailableOrRunning() {
        val fullGems = SportingHiddenGems(
            pedalRevolutions = 500_000L,
            cadenceTrackedRidesCount = 40,
            mechanicalKwh = 12.5,
            powerTrackedWorkoutsCount = 15
        )
        assertTrue(shouldShowCranksGem(fullGems, SportingSportFilter.ALL))
        assertTrue(shouldShowCranksGem(fullGems, SportingSportFilter.CYCLING))
        assertFalse(shouldShowCranksGem(fullGems, SportingSportFilter.RUNNING))
        assertTrue(shouldShowPowerGem(fullGems))

        val zeroSensorGems = SportingHiddenGems(
            pedalRevolutions = 0L,
            cadenceTrackedRidesCount = 0,
            mechanicalKwh = 0.0,
            powerTrackedWorkoutsCount = 0
        )
        assertFalse(shouldShowCranksGem(zeroSensorGems, SportingSportFilter.ALL))
        assertFalse(shouldShowPowerGem(zeroSensorGems))
    }

    @Tst("TST-SPT-005", "TST-SPT-006")
    @Test
    fun testSportingJourneyNavRouteContract() {
        assertEquals("sporting_journey", NavRoutes.SPORTING_JOURNEY)
        assertEquals("sporting_journey?pushed=true", NavRoutes.sportingJourney(pushed = true))
        assertEquals("sporting_journey", NavRoutes.sportingJourney(pushed = false))
    }

    @Tst("TST-SPT-009")
    @Test
    fun testNormalizeFootprintPoints_colocatedAndNarrowClustersCenterAtMidpoint() {
        // Identical / co-located points must center at (0.5f, 0.5f), never jam into bottom-left (0f, 1f)
        val colocated = normalizeFootprintPoints(
            listOf(
                SportingFootprintPoint(48.1351, 11.5820),
                SportingFootprintPoint(48.1351, 11.5820),
                SportingFootprintPoint(48.1351, 11.5820)
            )
        )
        assertEquals(3, colocated.size)
        colocated.forEach { (x, y) ->
            assertEquals(0.5f, x, 0.001f)
            assertEquals(0.5f, y, 0.001f)
        }

        // Wide geographic span maps symmetrically to full [0f..1f] bounds (north=0f, south=1f)
        val wide = normalizeFootprintPoints(
            listOf(
                SportingFootprintPoint(48.0, 12.0), // NE -> (1f, 0f)
                SportingFootprintPoint(47.0, 11.0)  // SW -> (0f, 1f)
            )
        )
        assertEquals(1.0f, wide[0].first, 0.001f)
        assertEquals(0.0f, wide[0].second, 0.001f)
        assertEquals(0.0f, wide[1].first, 0.001f)
        assertEquals(1.0f, wide[1].second, 0.001f)
    }
}
