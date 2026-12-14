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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapThemeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM verification suite for [LiveSportTypeDetector] live sport-type inference hierarchy
 * (`REQ-MAP-082.3`, `TST-MAP-082.3`).
 */
class LiveSportTypeDetectorTest {

    private val defaultTier2 = mapOf(
        BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
        BSportType.RUN to OfflineMapRenderTheme.HIKING_TRAIL,
        BSportType.UNKNOWN to null
    )

    @Test
    @Tst("TST-MAP-082.3")
    fun userSelectedSportLock_winsOverEquipmentAndMovementInference() {
        var resolverInvoked = false
        val result = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = true,
                userSportTypeId = 5L,
                activeRemoteDeviceIds = setOf(101L),
                bSportType = BSportType.BIKE
            ),
            linkedSportResolver = { _, _ ->
                resolverInvoked = true
                6L
            }
        )
        assertEquals(5L, result)
        assertEquals(false, resolverInvoked)
    }

    @Test
    @Tst("TST-MAP-082.3")
    fun uniqueEquipmentSensor_resolvesExactSportTypeWithoutUserLock() {
        // e.g. shared HRM (10L) + MTB power meter (20L) uniquely linked to MTB (5L) -> HIKING_TRAIL
        val result = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = false,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = setOf(10L, 20L),
                bSportType = BSportType.BIKE
            ),
            linkedSportResolver = { ids, bSport ->
                if (20L in ids && bSport == BSportType.BIKE) 5L else null
            }
        )
        assertEquals(5L, result)
    }

    @Test
    @Tst("TST-MAP-082.3")
    fun ambiguousMultiSportSensors_returnNullToDeferToTier2BSportType() {
        val result = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = false,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = setOf(10L),
                bSportType = BSportType.BIKE
            ),
            linkedSportResolver = { _, _ -> null }
        )
        assertNull(result)
    }

    @Test
    @Tst("TST-MAP-082.3")
    fun kinematicMovementOnly_returnsNullSoTier2BSportTypeAppliesWithoutFalseBikeOverride() {
        // Pure movement detection infers BSportType.BIKE without linked equipment.
        // Returning null lets Tier 2 BIKE (CYCLING_GRAVEL) resolve cleanly instead of forcing Tier 1 Bike (MAPSFORGE_BIKER).
        val bikeSportId = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = false,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = emptySet(),
                bSportType = BSportType.BIKE
            ),
            linkedSportResolver = { _, _ -> 3L }
        )
        assertNull(bikeSportId)
        assertEquals(
            OfflineMapRenderTheme.CYCLING_GRAVEL,
            OfflineMapThemeResolver.resolveRenderTheme(
                sportTypeOverride = null,
                bSportType = BSportType.BIKE,
                bSportOverrides = defaultTier2,
                globalFallback = OfflineMapRenderTheme.STANDARD_STREET
            )
        )

        val runSportId = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = false,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = emptySet(),
                bSportType = BSportType.RUN
            ),
            linkedSportResolver = { _, _ -> 2L }
        )
        assertNull(runSportId)
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(
                sportTypeOverride = null,
                bSportType = BSportType.RUN,
                bSportOverrides = defaultTier2,
                globalFallback = OfflineMapRenderTheme.STANDARD_STREET
            )
        )
    }

    @Test
    @Tst("TST-MAP-082.3")
    fun nonPositiveIds_areIgnoredCleanly() {
        val lockedZero = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = true,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = setOf(10L),
                bSportType = BSportType.UNKNOWN
            ),
            linkedSportResolver = { _, _ -> 5L }
        )
        assertNull(lockedZero)

        val negativeResolved = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = false,
                userSportTypeId = 0L,
                activeRemoteDeviceIds = setOf(10L),
                bSportType = BSportType.BIKE
            ),
            linkedSportResolver = { _, _ -> -1L }
        )
        assertNull(negativeResolved)
    }

    @Test
    @Tst("TST-TRK-104.3")
    fun precedence_explicitDetailedVsBaseOnlyRefinementAndTier2Fallback_tstTrk104_3() {
        // 1. Explicit detailed Gravel (6L) overrides connected MTB sensor (5L)
        var resolverCalled = false
        val explicitGravel = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = true,
                userSportTypeId = 6L,
                activeRemoteDeviceIds = setOf(20L),
                bSportType = BSportType.BIKE,
                isExplicitDetailedSelection = true
            ),
            linkedSportResolver = { _, _ ->
                resolverCalled = true
                5L
            }
        )
        assertEquals(6L, explicitGravel)
        assertEquals(false, resolverCalled)

        // 2. Base-only BIKE lock / route allows connected MTB power meter to refine to MTB (5L)
        val baseBikeWithMtbSensor = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = true,
                userSportTypeId = -1L,
                activeRemoteDeviceIds = setOf(20L),
                bSportType = BSportType.BIKE,
                isExplicitDetailedSelection = false
            ),
            linkedSportResolver = { ids, bSport ->
                if (20L in ids && bSport == BSportType.BIKE) 5L else null
            }
        )
        assertEquals(5L, baseBikeWithMtbSensor)

        // 3. Base-only BIKE lock without linked sensors stays null so Tier-2 BIKE (CYCLING_GRAVEL) applies
        val baseBikeSensorless = LiveSportTypeDetector.resolveLiveSportTypeId(
            input = LiveSportTypeDetectionInput(
                isUserSportLocked = true,
                userSportTypeId = -1L,
                activeRemoteDeviceIds = emptySet(),
                bSportType = BSportType.BIKE,
                isExplicitDetailedSelection = false
            ),
            linkedSportResolver = { _, _ -> 3L }
        )
        assertNull(baseBikeSensorless)
        assertEquals(
            OfflineMapRenderTheme.CYCLING_GRAVEL,
            OfflineMapThemeResolver.resolveRenderTheme(
                sportTypeOverride = null,
                bSportType = BSportType.BIKE,
                bSportOverrides = defaultTier2,
                globalFallback = OfflineMapRenderTheme.STANDARD_STREET
            )
        )
    }
}
