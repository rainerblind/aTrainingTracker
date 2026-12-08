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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.devices

import android.location.Location
import androidx.core.location.LocationCompat
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/**
 * Unit tests for [MslAltitudeResolver] and offline [Egm96GeoidModel] (`REQ-FIL-076.3`, `TST-FIL-076.3`).
 */
class MslAltitudeResolverTest {

    @Before
    fun setUp() {
        MslAltitudeResolver.resetCacheForTest()
        mockkStatic(LocationCompat::class)
    }

    @After
    fun tearDown() {
        MslAltitudeResolver.resetCacheForTest()
        unmockkAll()
    }

    private fun mockLocation(
        lat: Double,
        lon: Double,
        hasAlt: Boolean = true,
        altM: Double = 486.3,
        hasMsl: Boolean = false,
        mslM: Double = 436.5
    ): Location {
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns lat
        every { loc.longitude } returns lon
        every { loc.hasAltitude() } returns hasAlt
        every { loc.altitude } returns altM
        every { LocationCompat.hasMslAltitude(loc) } returns hasMsl
        every { LocationCompat.getMslAltitudeMeters(loc) } returns mslM
        return loc
    }

    @Test
    @Tst("TST-FIL-076.3")
    fun resolveMslAltitude_4TierPrecedenceApi33OfflineEgm96NonMutatingAndNullIslandGuard_tstFil076_3() {
        // 1. Tier 1: Platform MSL checked strictly BEFORE location.hasAltitude() (even when hasAltitude == false)
        val mslOnlyLoc = mockLocation(48.7758, 9.1829, hasAlt = false, altM = 0.0, hasMsl = true, mslM = 436.5)
        assertEquals(
            "Platform MSL must be returned even when hasAltitude() is false",
            436.5,
            MslAltitudeResolver.resolveMslAltitudeMeters(mslOnlyLoc, sdkInt = 35)!!,
            1e-6
        )
        assertNull("Without raw WGS84 altitude, no undulation should be cached", MslAltitudeResolver.cachedGeoidUndulationForTest())

        // 2. Null-Island (0.0, 0.0), missing altitude, and non-finite altitude strictly return null
        val nullIsland = mockLocation(0.0, 0.0, hasAlt = true, altM = 486.3, hasMsl = false)
        assertNull("Null-Island raw WGS84 must return null", MslAltitudeResolver.resolveMslAltitudeMeters(nullIsland, sdkInt = 33))
        val noAlt = mockLocation(48.7758, 9.1829, hasAlt = false, hasMsl = false)
        assertNull("Missing altitude must return null", MslAltitudeResolver.resolveMslAltitudeMeters(noAlt, sdkInt = 33))
        val nanAlt = mockLocation(48.7758, 9.1829, hasAlt = true, altM = Double.NaN, hasMsl = false)
        assertNull("NaN altitude must return null", MslAltitudeResolver.resolveMslAltitudeMeters(nanAlt, sdkInt = 33))

        // 3. API 26-33 (sdkInt = 33) cold start: Tier 3b offline EGM96 prevents blackout & removes +48 m WGS84 bias
        val fusedBwApi33 = mockLocation(48.70, 9.10, hasAlt = true, altM = 486.3, hasMsl = false)
        val api33Msl = MslAltitudeResolver.resolveMslAltitudeMeters(fusedBwApi33, context = null, sdkInt = 33)
        assertNotNull("API 33 must NOT black out altitude (Tier 3b offline EGM96)", api33Msl)
        assertTrue(
            "API 33 Baden-Wuerttemberg WGS84 486.3 m must resolve near ~438 m MSL (was $api33Msl m)",
            api33Msl!! in 436.0..441.0
        )
        verify(exactly = 0) { fusedBwApi33.altitude = any() }

        // 4. Tier 1 platform MSL caches exact regional undulation (N = 484.5 - 436.5 = +48.0 m) for Tier 3a <= 50 km
        val gpsMslFix = mockLocation(48.70, 9.10, hasAlt = true, altM = 484.5, hasMsl = true, mslM = 436.5)
        assertEquals(436.5, MslAltitudeResolver.resolveMslAltitudeMeters(gpsMslFix, sdkInt = 35)!!, 1e-6)
        assertEquals(48.0, MslAltitudeResolver.cachedGeoidUndulationForTest()!!, 1e-6)

        // Co-located Google Fused fix (<= 50 km, hasMsl == false) uses Tier 3a exact cached undulation (+48.0 m)
        val fusedNearby = mockLocation(48.71, 9.11, hasAlt = true, altM = 486.3, hasMsl = false)
        assertEquals(
            "Co-located Google Fused must convert via exact 50 km cached undulation (486.3 - 48.0 = 438.3 m)",
            438.3,
            MslAltitudeResolver.resolveMslAltitudeMeters(fusedNearby, sdkInt = 33)!!,
            1e-6
        )

        // Distant fix (> 50 km, e.g. New York where N ≈ -34 m) must ignore Baden-Wuerttemberg cache & use Tier 3b EGM96
        val nycFix = mockLocation(40.7128, -74.0060, hasAlt = true, altM = 10.0, hasMsl = false)
        val nycMsl = MslAltitudeResolver.resolveMslAltitudeMeters(nycFix, sdkInt = 33)!!
        assertTrue(
            "Distant > 50 km fix in NYC (N ≈ -34 m) must yield ~44 m MSL via EGM96 (was $nycMsl m)",
            nycMsl in 41.0..47.0
        )

        // 5. Tier 2 API 35+ non-mutating converter takes precedence over Tier 3a/3b & refreshes regional cache
        MslAltitudeResolver.api35ConverterOverrideForTest = { loc -> loc.altitude - 48.6 }
        val api35Fused = mockLocation(48.70, 9.10, hasAlt = true, altM = 486.3, hasMsl = false)
        assertEquals(
            "Tier 2 non-mutating converter must take precedence over Tier 3a/3b",
            437.7,
            MslAltitudeResolver.resolveMslAltitudeMeters(api35Fused, sdkInt = 35)!!,
            1e-6
        )
        assertEquals(48.6, MslAltitudeResolver.cachedGeoidUndulationForTest()!!, 1e-6)

        // 6. Global NGA EGM96 benchmark verification across continents + longitude wrap-around
        val benchmarks = listOf(
            Triple(48.7758, 9.1829, 48.55),   // Stuttgart
            Triple(48.1372, 11.5761, 45.53),  // Munich
            Triple(40.7128, -74.0060, -32.76), // New York
            Triple(35.6762, 139.6503, 36.92), // Tokyo
            Triple(7.0, 80.0, -96.74),        // Sri Lanka geoid low
            Triple(-33.8688, 151.2093, 22.42) // Sydney
        )
        for ((lat, lon, exactN) in benchmarks) {
            val approxN = Egm96GeoidModel.undulationMeters(lat, lon)
            assertTrue(
                "EGM96 at ($lat, $lon) expected ~$exactN m ± 4.0 m (was $approxN m)",
                abs(approxN - exactN) <= 4.0
            )
        }
        val wrapNeg = Egm96GeoidModel.undulationMeters(0.0, -180.0)
        val wrapPos = Egm96GeoidModel.undulationMeters(0.0, 180.0)
        assertEquals("EGM96 longitude wrap-around at ±180° must be continuous", wrapNeg, wrapPos, 1e-6)
        assertTrue("Non-finite latitude must return NaN", Egm96GeoidModel.undulationMeters(Double.NaN, 9.0).isNaN())
    }
}
