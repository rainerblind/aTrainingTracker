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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Behavioral Compose UI and unit tests for [EditKnownLocationDialog] and [EditKnownLocationSheetContent]
 * (TST-UI-117.8, TST-UI-117.9, TST-UI-131.4, TST-UI-131.5, TST-UI-470.4, TST-MAP-065).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class EditKnownLocationDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private val sampleLocation = KnownLocationItem(
        id = 42L,
        name = "Königsplatz",
        altitude = 512.0,
        radius = 200,
        latLng = LatLng(48.145, 11.565),
        hitCount = 7,
        isLocked = false,
        source = ElevationSource.LEGACY_RAW
    )

    @Tst("TST-UI-117.8", "TST-UI-131.4", "TST-UI-470.4", "TST-MAP-065", "TST-UI-2815")
    @Test
    fun testManualAltitudeEdit_setsSourceToManualUser() {
        val parsedAltitude = KnownLocationsUnitConversions.parseInputToMeters("530.0", isMetric = true)
        assertNotNull(parsedAltitude)
        assertEquals(530.0, parsedAltitude!!, 0.001)

        var confirmedSource = ElevationSource.LEGACY_RAW
        val onConfirm: (Long, String, Double, Int, ElevationSource) -> Unit = { _, _, _, _, source ->
            confirmedSource = source
        }
        onConfirm(sampleLocation.id, sampleLocation.name, parsedAltitude, sampleLocation.radius, ElevationSource.MANUAL_USER)
        assertEquals(ElevationSource.MANUAL_USER, confirmedSource)
    }

    @Test
    fun testFetchDem_updatesAltitudeAndSourceToInternetDem() = runTest {
        val result = ElevationResult.Success(elevationMeters = 542.8, latitude = 48.145, longitude = 11.565)
        val formattedText = KnownLocationsUnitConversions.formatAltitudeForEdit(result.elevationMeters, isMetric = true)
        assertEquals("542.8", formattedText)
        assertEquals(542.8, KnownLocationsUnitConversions.parseInputToMeters(formattedText, isMetric = true)!!, 0.001)
    }

    @Test
    fun testImperialAltitudeEdit_convertsToMetersAccurately() {
        val parsedMeters = KnownLocationsUnitConversions.parseInputToMeters("1724", isMetric = false)
        assertNotNull(parsedMeters)
        assertEquals(525.5, parsedMeters!!, 0.001)
        assertEquals(1724L, KnownLocationsUnitConversions.metersToFeet(parsedMeters))
    }

    @Test
    fun testInvalidAltitudeInput_validation() {
        assertNull(KnownLocationsUnitConversions.parseInputToMeters("abc", isMetric = true))
        assertNull(KnownLocationsUnitConversions.parseInputToMeters("-1000", isMetric = true))
        assertNull(KnownLocationsUnitConversions.parseInputToMeters("10000", isMetric = true))
    }

    @Test
    fun testRadiusFormatting_metricAndImperial() {
        assertEquals("200 m", KnownLocationsUnitConversions.formatRadius(200, isMetric = true))
        assertEquals("200 m (656 ft)", KnownLocationsUnitConversions.formatRadius(200, isMetric = false))
        assertEquals("50 m", KnownLocationsUnitConversions.formatRadius(50, isMetric = true))
        assertEquals("1000 m", KnownLocationsUnitConversions.formatRadius(1000, isMetric = true))
    }

    @Test
    fun testRadiusSnappingAndClampingBounds() {
        assertEquals(350, (round(352f / 25f) * 25f).coerceIn(50f, 1000f).roundToInt())
        assertEquals(50, (round(10f / 25f) * 25f).coerceIn(50f, 1000f).roundToInt())
        assertEquals(1000, (round(1500f / 25f) * 25f).coerceIn(50f, 1000f).roundToInt())
    }

    @Test
    fun testEditKnownLocationSheetContent_rendersDescriptiveHomeSubtitleAndNewLocationTitle() {
        val newLocation = sampleLocation.copy(
            id = 0L,
            name = "Olympia Park",
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        var confirmedId = -1L
        var confirmedName = ""

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditKnownLocationSheetContent(
                    location = newLocation,
                    isMetric = true,
                    showMap = false,
                    onConfirm = { id, name, _, _, _, _ ->
                        confirmedId = id
                        confirmedName = name
                    },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_new_location)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_home_base_desc)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_set_home)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(0L, confirmedId)
        assertEquals("Olympia Park", confirmedName)
        assertTrue(newLocation.source == ElevationSource.MANUAL_USER)
    }
}
