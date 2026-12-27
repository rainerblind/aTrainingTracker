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
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Compose UI tests for [EditKnownLocationSheetContent] verifying that editing name or
 * radius without changing altitude preserves non-MANUAL_USER provenance (`AC-3`, `REQ-UI-466.1`),
 * whereas editing altitude transitions source to `MANUAL_USER`.
 */
// Linked test specs: TST-UI-466
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class EditKnownLocationSheetComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Tst("TST-UI-466")
    @Test
    fun editNameOnly_preservesInternetDemAndAutoLearnedSources() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var confirmedSource: ElevationSource? = null
        var confirmedName: String? = null

        val demLocation = KnownLocationItem(
            id = 10L,
            name = "L1185, Böblingen",
            altitude = 451.0,
            radius = 200,
            latLng = LatLng(48.68, 9.01),
            hitCount = 0,
            isLocked = false,
            source = ElevationSource.INTERNET_DEM
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EditKnownLocationSheetContent(
                        location = demLocation,
                        isMetric = true,
                        showMap = false,
                        onConfirm = { _, name, _, _, source, _ ->
                            confirmedName = name
                            confirmedSource = source
                        },
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("edit_location_name_input").performTextReplacement("Renamed Spot")
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertEquals("Renamed Spot", confirmedName)
        assertEquals(ElevationSource.INTERNET_DEM, confirmedSource)
    }

    @Tst("TST-UI-466")
    @Test
    fun editNameWithoutAltitude_preservesAutoLearned_whileAltitudeEditSetsManualUser() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var confirmedSource: ElevationSource? = null
        var confirmedAlt: Double? = null

        val autoLocation = KnownLocationItem(
            id = 11L,
            name = "Forest Trail",
            altitude = 512.0,
            radius = 200,
            latLng = LatLng(48.14, 11.56),
            hitCount = 3,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EditKnownLocationSheetContent(
                        location = autoLocation,
                        isMetric = true,
                        showMap = false,
                        onConfirm = { _, _, alt, _, source, _ ->
                            confirmedAlt = alt
                            confirmedSource = source
                        },
                        onDismiss = {}
                    )
                }
            }
        }

        // Edit name first -> still AUTO_LEARNED
        composeTestRule.onNodeWithTag("edit_location_name_input").performTextReplacement("Forest Trail Updated")
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ElevationSource.AUTO_LEARNED, confirmedSource)

        // Now edit altitude -> becomes MANUAL_USER
        confirmedSource = null
        composeTestRule.onNodeWithTag("edit_location_altitude_input").performTextReplacement("612")
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertNotNull(confirmedAlt)
        assertEquals(612.0, confirmedAlt!!, 0.01)
        assertEquals(ElevationSource.MANUAL_USER, confirmedSource)
    }

    @Tst("TST-UI-466")
    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "en-w740dp-h640dp-xxhdpi")
    fun captureVisualEvidence_en360dpLightAndDark_Rule8_5() {
        captureEditSheetEvidence("ATT-10487_edit_location_sheet_en.png")
    }

    @Tst("TST-UI-466")
    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w740dp-h640dp-xxhdpi")
    fun captureVisualEvidence_de360dpLightAndDark_Rule8_5() {
        captureEditSheetEvidence("ATT-10487_edit_location_sheet_de.png")
    }

    private fun captureEditSheetEvidence(fileName: String) {
        val demLocation = KnownLocationItem(
            id = 10L,
            name = "L1185, Böblingen",
            altitude = 451.0,
            radius = 200,
            latLng = LatLng(48.68, 9.01),
            hitCount = 0,
            isLocked = false,
            source = ElevationSource.INTERNET_DEM
        )

        composeTestRule.setContent {
            Row(modifier = Modifier.testTag("att10487_evidence_root")) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(360.dp)
                    ) {
                        EditKnownLocationSheetContent(
                            location = demLocation,
                            isMetric = true,
                            showMap = false,
                            onConfirm = { _, _, _, _, _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp).height(460.dp).background(MaterialTheme.colorScheme.outline))
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(360.dp)
                    ) {
                        EditKnownLocationSheetContent(
                            location = demLocation,
                            isMetric = true,
                            showMap = false,
                            onConfirm = { _, _, _, _, _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("att10487_evidence_root").assertIsDisplayed()
        val bitmap = composeTestRule.onNodeWithTag("att10487_evidence_root")
            .captureToImage()
            .asAndroidBitmap()

        val outDir = resolveScreenshotOutputDir()
        outDir.mkdirs()
        val outFile = File(outDir, fileName)
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(
            "Captured screenshot ${outFile.absolutePath} must exist and be non-empty",
            outFile.exists() && outFile.length() > 1000L
        )
    }

    private fun resolveScreenshotOutputDir(): File {
        val appDir = File("app/build")
        return if (appDir.isDirectory) {
            File("app/build/outputs/att10487_screenshots")
        } else {
            File("build/outputs/att10487_screenshots")
        }
    }

    @Tst("TST-STB-058.2")
    @Test
    fun editKnownLocationSheet_disablesSaveOnNullIsland_keysStateOnIdAndMetric_andShowsLocalizedError() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val nullIslandTemplate = KnownLocationItem(
            id = 0L,
            name = "",
            altitude = 500.0,
            radius = 200,
            latLng = LatLng(0.0, 0.0),
            hitCount = 0,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val existingLoc = KnownLocationItem(
            id = 42L,
            name = "Zuhause",
            altitude = 520.0,
            radius = 200,
            latLng = LatLng(48.137, 11.576),
            hitCount = 12,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        var activeLocation by mutableStateOf(nullIslandTemplate)
        var isMetric by mutableStateOf(true)
        var confirmCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EditKnownLocationSheetContent(
                        location = activeLocation,
                        isMetric = isMetric,
                        showMap = false,
                        onConfirm = { _, _, _, _, _, _ -> confirmCalls++ },
                        onDismiss = {}
                    )
                }
            }
        }

        // Null-Island creation disables Save, displays localized error, and forces interactive map visible
        composeTestRule.onNodeWithTag("edit_location_coordinates_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_location_mini_map").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).assertIsNotEnabled()
        assertEquals(0, confirmCalls)

        // Switching location.id resets form fields cleanly and enables Save
        activeLocation = existingLoc
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_location_coordinates_error").assertDoesNotExist()
        composeTestRule.onNodeWithText("Zuhause").assertIsDisplayed()
        composeTestRule.onNodeWithText("520").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).assertIsEnabled()

        // Toggling isMetric reformats altitudeText reactively (520 m -> 1706 ft)
        isMetric = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1706").assertIsDisplayed()

        // Invalid altitude displays localized error string
        composeTestRule.onNodeWithTag("edit_location_altitude_input").performTextReplacement("not-a-number")
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_location_altitude_error").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.known_location_invalid_altitude_error))
            .assertIsDisplayed()
        assertEquals(0, confirmCalls)

        // resolveFinalKnownLocationName uses selectedLatLng (not stale template coords)
        val fallbackName = resolveFinalKnownLocationName(context, "", LatLng(48.137, 11.576), "")
        assertTrue(fallbackName.contains("48.13700") && fallbackName.contains("11.57600"))
    }

    @Tst("TST-STB-058.2")
    @Test
    fun legacyNullIslandEditMode_keepsSaveEnabledAndAllowsMetadataUpdatesWithoutDeadEnd() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var confirmedName: String? = null
        var confirmedAlt: Double? = null
        val legacyNullIslandFavorite = KnownLocationItem(
            id = 99L,
            name = "Legacy Spot",
            altitude = 400.0,
            radius = 200,
            latLng = LatLng(0.0, 0.0),
            hitCount = 5,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EditKnownLocationSheetContent(
                        location = legacyNullIslandFavorite,
                        isMetric = true,
                        showMap = false,
                        onConfirm = { _, name, alt, _, _, _ ->
                            confirmedName = name
                            confirmedAlt = alt
                        },
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("edit_location_coordinates_error").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).assertIsEnabled()
        composeTestRule.onNodeWithTag("edit_location_name_input").performTextReplacement("Recovered Legacy")
        composeTestRule.onNodeWithTag("edit_location_altitude_input").performTextReplacement("450")
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertEquals("Recovered Legacy", confirmedName)
        assertNotNull(confirmedAlt)
        assertEquals(450.0, confirmedAlt!!, 0.01)
    }

    @Tst("TST-STB-058.2")
    @Test
    fun createModeWithViewModel_updateEditingCoordinatesEnablesSaveAndCreatesLocation() {
        val application: Application = ApplicationProvider.getApplicationContext()
        val repo = mockk<KnownLocationsRepository>(relaxed = true)
        every { repo.locationsFlow } returns MutableStateFlow(emptyList())
        val viewModel = KnownLocationsViewModel(
            application = application,
            repository = repo,
            initialIsMetric = true
        )
        viewModel.openCreateDialog()

        composeTestRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    uiState.selectedLocationForEdit?.let { item ->
                        EditKnownLocationSheetContent(
                            location = item,
                            isMetric = uiState.isMetric,
                            showMap = uiState.showMapInEditDialog,
                            onConfirm = { _, name, alt, radius, source, isHome ->
                                val activeLatLng = viewModel.uiState.value.selectedLocationForEdit?.latLng
                                    ?: item.latLng
                                viewModel.createLocation(name, alt, radius, activeLatLng, source, isHome)
                            },
                            onDismiss = { viewModel.dismissEditDialog() },
                            onLocationSelected = viewModel::updateEditingCoordinates
                        )
                    }
                }
            }
        }

        // Before picking coordinates: Save is disabled and coordinate error + map are displayed
        composeTestRule.onNodeWithTag("edit_location_coordinates_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_location_mini_map").assertIsDisplayed()
        composeTestRule.onNodeWithText(application.getString(R.string.save)).assertIsNotEnabled()

        // Picking a valid coordinate via ViewModel enables Save and persists the picked LatLng
        val picked = LatLng(48.137, 11.576)
        viewModel.updateEditingCoordinates(picked)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_location_coordinates_error").assertDoesNotExist()
        composeTestRule.onNodeWithText(application.getString(R.string.save)).assertIsEnabled()
        composeTestRule.onNodeWithTag("edit_location_name_input").performTextReplacement("Picked Start")
        composeTestRule.onNodeWithText(application.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        coVerify(exactly = 1) {
            repo.addLocation(
                name = "Picked Start",
                altitude = 0.0,
                radius = 200,
                latLng = picked,
                source = ElevationSource.MANUAL_USER,
                isHome = false
            )
        }
    }
}
